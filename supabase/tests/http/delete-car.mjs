import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { withCars, localSettings } from "./fixtures.mjs";

export async function checkDeleteCar(origin, publicKey, serverKey) {
    await withCars(origin, publicKey, serverKey, async ({ a, b, admin, guest, request, readFile, rows, erase, bucket, pdf }) => {
        await request("POST", "/rest/v1/service_records", a.auth, {
            id: randomUUID(), car_id: a.car, title: "Test", performed_on: "2026-11-25", mileage: 1000,
        }, [201]);
        await request("POST", "/rest/v1/expenses", a.auth, {
            id: randomUUID(), car_id: a.car, category: "fuel", amount_minor: 10000, spent_on: "2026-11-25",
        }, [201]);
        assert.equal((await erase(guest, a.car, [401])).error.code, "UNAUTHORIZED");
        assert.equal((await erase(b.auth, a.car, [404])).error.code, "NOT_FOUND");
        assert.equal((await erase(b.auth, randomUUID(), [404])).error.code, "NOT_FOUND");
        assert.deepEqual(await readFile(a.file), Buffer.from(pdf));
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
        assert.deepEqual(await readFile(b.file), Buffer.from(pdf));
        assert.equal(await readFile(b.orphan), pdf);
        assert.deepEqual(await erase(b.auth, b.car), { data: { car_id: b.car, deleted: true } });
    });
    console.log("delete-car: owner, second account, guest, retry, concurrent requests, SQL and Storage cleanup passed");
}

if (import.meta.main) {
    const local = localSettings();
    await checkDeleteCar(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
}
