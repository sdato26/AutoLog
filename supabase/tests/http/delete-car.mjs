import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { randomUUID, randomBytes } from "node:crypto";

// Exercise the real Auth, Edge, PostgREST and Storage APIs with disposable data.
export async function checkDeleteCar(origin, publicKey, serverKey) {
    const bucket = "/storage/v1/object/car-documents";
    const pdf = "%PDF-1.4\n%AutoLog deletion fixture\n%%EOF\n";
    const admin = { apikey: serverKey };
    if (!serverKey.startsWith("sb_secret_")) admin.Authorization = "Bearer " + serverKey;
    const guest = { apikey: publicKey };
    const fixtures = [];

    async function request(method, path, headers, body, expected = [200]) {
        const raw = typeof body === "string";
        const response = await fetch(origin + path, {
            method,
            headers: { ...headers, "Content-Type": raw ? "application/pdf" : "application/json" },
            body: raw ? body : JSON.stringify(body),
            redirect: "error",
            signal: AbortSignal.timeout(30000),
        });
        assert.ok(expected.includes(response.status), method + " " + path + " returned " + response.status);
        const text = await response.text();
        return text && response.headers.get("content-type")?.includes("json") ? JSON.parse(text) : text;
    }

    async function fixture() {
        const email = "autolog-delete-" + randomUUID() + "@example.com";
        const password = randomBytes(30).toString("base64url");
        const { id: user } = await request("POST", "/auth/v1/admin/users", admin,
            { email, password, email_confirm: true }, [200, 201]);
        const car = randomUUID(), doc = randomUUID();
        const file = user + "/" + car + "/" + doc + ".pdf";
        const orphan = user + "/" + car + "/" + randomUUID() + ".pdf";
        fixtures.push({ user, car, file, orphan });
        const { access_token } = await request("POST", "/auth/v1/token?grant_type=password", guest, { email, password });
        const auth = { ...guest, Authorization: "Bearer " + access_token };
        const vin = "1HGCM82633A004352";
        await request("POST", "/rest/v1/rpc/create_car_from_vin", admin, {
            p_user_id: user, p_id: car, p_vin: vin, p_license_plate: null, p_initial_mileage: 1000,
            p_recorded_on: "2026-11-25", p_decoded: { vin, brand: "Honda", model: "Accord", year: 2003, provider: "test", specifications: {} },
        });
        await request("POST", "/rest/v1/documents", admin, {
            id: doc, car_id: car, name: "PDF", original_filename: "test.pdf",
            storage_path: file, size_bytes: Buffer.byteLength(pdf), status: "ready",
        }, [201]);
        for (const path of [file, orphan]) await request("POST", bucket + "/" + path, admin, pdf, [200, 201]);
        return { user, car, auth, file, orphan };
    }
    const erase = (auth, car, expected) =>
        request("POST", "/functions/v1/delete-car", auth, { car_id: car }, expected);
    const readFile = (path, expected) =>
        request("GET", "/storage/v1/object/authenticated/car-documents/" + path, admin, undefined, expected);
    const rows = (table, car) =>
        request("GET", "/rest/v1/" + table + "?select=id&" + (table === "cars" ? "id" : "car_id") + "=eq." + car, admin);
    try {
        const a = await fixture(), b = await fixture();
        await request("POST", "/rest/v1/service_records", a.auth, {
            id: randomUUID(), car_id: a.car, title: "Test", performed_on: "2026-11-25", mileage: 1000,
        }, [201]);
        await request("POST", "/rest/v1/expenses", a.auth, {
            id: randomUUID(), car_id: a.car, category: "fuel", amount_minor: 10000, spent_on: "2026-11-25",
        }, [201]);
        assert.equal((await erase(guest, a.car, [401])).error.code, "UNAUTHORIZED");
        assert.equal((await erase(b.auth, a.car, [404])).error.code, "NOT_FOUND");
        assert.equal((await erase(b.auth, randomUUID(), [404])).error.code, "NOT_FOUND");
        assert.equal(await readFile(a.file), pdf);
        for (const credentials of [b.auth, guest]) {
            await request("GET", "/storage/v1/object/authenticated/car-documents/" + a.file,
                credentials, undefined, [400, 401, 403, 404]);
        }

        // Simulate an interruption between removing one object and committing the final SQL cascade.
        const paths = await request("POST", "/rest/v1/rpc/advance_car_deletion", admin, { p_user_id: a.user, p_car_id: a.car });
        assert.deepEqual(paths.sort(), [a.file, a.orphan].sort());
        const [pending] = await request("GET", "/rest/v1/cars?select=status&id=eq." + a.car, a.auth);
        assert.equal(pending.status, "deleting");
        await request("DELETE", bucket, admin, { prefixes: [a.file] });
        await request("POST", "/rest/v1/rpc/add_mileage_record", a.auth,
            { id: randomUUID(), car_id: a.car, mileage: 1001, recorded_on: "2026-11-25" }, [409]);

        const done = { data: { car_id: a.car, deleted: true } };
        for (const result of await Promise.all([erase(a.auth, a.car), erase(a.auth, a.car)])) assert.deepEqual(result, done);
        assert.deepEqual(await erase(a.auth, a.car), done);
        assert.equal((await erase(b.auth, a.car, [404])).error.code, "NOT_FOUND");
        for (const table of ["cars", "mileage_records", "documents", "service_records", "expenses"]) {
            assert.deepEqual(await rows(table, a.car), []);
        }
        for (const path of [a.file, a.orphan]) {
            const missing = await readFile(path, [400, 404]);
            assert.match(JSON.stringify(missing), /not found|NoSuchKey/i);
        }
        assert.deepEqual(await rows("cars", b.car), [{ id: b.car }]);
        assert.equal(await readFile(b.file), pdf);
        assert.equal(await readFile(b.orphan), pdf);
        assert.deepEqual(await erase(b.auth, b.car), { data: { car_id: b.car, deleted: true } });
    } finally {
        const cleanup = await Promise.allSettled(fixtures.map(async (f) => {
            await request("DELETE", bucket, admin, { prefixes: [f.file, f.orphan] });
            await request("DELETE", "/rest/v1/cars?id=eq." + f.car + "&user_id=eq." + f.user, admin, undefined, [204]);
            await request("DELETE", "/auth/v1/admin/users/" + f.user, admin, undefined, [200, 204]);
        }));
        const failures = cleanup.filter((result) => result.status === "rejected");
        if (failures.length) throw new AggregateError(failures.map((result) => result.reason), "Fixture cleanup failed");
    }
    console.log("delete-car: owner, second account, guest, retry, concurrent requests, SQL and Storage cleanup passed");
}

if (import.meta.main) {
    const local = JSON.parse(execFileSync("supabase", ["status", "-o", "json"], { encoding: "utf8" }));
    assert.equal(new URL(local.API_URL).hostname, "127.0.0.1");
    await checkDeleteCar(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
}
