import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { randomUUID, randomBytes } from "node:crypto";
import { request as httpRequest } from "node:http";
import { request as httpsRequest } from "node:https";

export function requestFor(origin) {
    return async function request(method, path, headers, body, expected = [200]) {
        const raw = typeof body === "string" || Buffer.isBuffer(body);
        const response = await fetch(origin + path, {
            method,
            headers: { "Content-Type": raw ? "application/pdf" : "application/json", ...headers },
            body: raw ? body : JSON.stringify(body),
            redirect: "error",
            signal: AbortSignal.timeout(30000),
        });
        if (!expected.includes(response.status)) {
            const problem = await response.json().catch(() => null);
            const code = problem?.error?.code ?? problem?.code ?? problem?.error_code;
            throw new Error(method + " " + path + " returned " + response.status + (code ? " (" + code + ")" : ""));
        }
        if (["application/pdf", "image/jpeg"].includes(response.headers.get("content-type")?.split(";")[0])) {
            return Buffer.from(await response.arrayBuffer());
        }
        const text = await response.text();
        return text && response.headers.get("content-type")?.includes("json") ? JSON.parse(text) : text;
    };
}

// Keep the HTTP body open until deletion has completed, then deliver the remaining bytes.
export async function finishUploadAfterDelete(url, auth, erase, contentType = "application/pdf") {
    const send = url.protocol === "https:" ? httpsRequest : httpRequest;
    const req = send(url, { method: "POST", headers: { ...auth, "Content-Type": contentType, "Content-Length": 131072 } });
    req.setTimeout(30000, () => req.destroy(new Error("Test upload timed out")));
    const response = new Promise((resolve, reject) => {
        req.on("response", res => { res.resume(); resolve(res.statusCode); });
        req.on("error", reject);
    });
    response.catch(() => {}); // A server may reject the stream before the second write.
    try {
        await new Promise((resolve, reject) => req.write(Buffer.alloc(65536), error => error ? reject(error) : resolve()));
        await erase();
        req.end(Buffer.alloc(65536));
        const status = await response;
        assert.ok(status >= 400, "An upload finishing after deletion must be rejected");
    } finally { req.destroy(); }
}

// Exercise the real Auth, Edge, PostgREST and Storage APIs with disposable data.
export async function withCars(origin, publicKey, serverKey, run, { seedDocuments = true } = {}) {
    const bucket = "/storage/v1/object/car-documents";
    const pdf = Buffer.from("%PDF-1.4\n%AutoLog deletion fixture\n%%EOF\n");
    const admin = { apikey: serverKey };
    if (!serverKey.startsWith("sb_secret_")) admin.Authorization = "Bearer " + serverKey;
    const guest = { apikey: publicKey };
    const fixtures = [];

    const request = requestFor(origin);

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
        if (seedDocuments) {
            await request("POST", "/rest/v1/documents", admin, {
                id: doc, car_id: car, name: "PDF", original_filename: "test.pdf",
                storage_path: file, size_bytes: Buffer.byteLength(pdf), status: "ready",
            }, [201]);
            for (const path of [file, orphan]) await request("POST", bucket + "/" + path, admin, pdf, [200, 201]);
        }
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
        await run({ origin, a, b, admin, guest, request, readFile, rows, erase, bucket, pdf });
    } finally {
        const cleanup = await Promise.allSettled(fixtures.map(async (f) => {
            if (seedDocuments) {
                const docs = await request("GET", "/rest/v1/documents?select=storage_path&car_id=eq." + f.car, admin);
                const paths = new Set([f.file, f.orphan, ...docs.map((doc) => doc.storage_path)]);
                await request("DELETE", bucket, admin, { prefixes: [...paths] });
            }
            await request("DELETE", "/rest/v1/cars?id=eq." + f.car + "&user_id=eq." + f.user, admin, undefined, [204]);
            await request("DELETE", "/auth/v1/admin/users/" + f.user, admin, undefined, [200, 204]);
        }));
        const failures = cleanup.filter((result) => result.status === "rejected");
        if (failures.length) throw new AggregateError(failures.map((result) => result.reason), "Fixture cleanup failed");
    }
}

export function localSettings() {
    const local = JSON.parse(execFileSync("supabase", ["status", "-o", "json"], { encoding: "utf8" }));
    assert.equal(new URL(local.API_URL).hostname, "127.0.0.1");
    return local;
}
