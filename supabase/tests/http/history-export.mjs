import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { localSettings, withCars } from "./fixtures.mjs";

async function checkHistoryExport(origin, publicKey, serverKey) {
    await withCars(origin, publicKey, serverKey, async ({ a, b, guest, request }) => {
        const path = "/functions/v1/export-car-history";
        const service = {
            id: randomUUID(), car_id: a.car, title: 'ТО; "фильтр"', description: " \t=1+1\nКириллица",
            performed_on: "2026-11-26", mileage: 1000, cost_minor: 450050,
        };
        await request("POST", "/rest/v1/service_records", a.auth, service, [201]);
        await request("POST", "/rest/v1/expenses", a.auth,
            { car_id: a.car, spent_on: "2026-11-26", category: "parking", amount_minor: 15025 }, [201]);
        const older = Array.from({ length: 505 }, () =>
            ({ car_id: a.car, spent_on: "2026-11-25", category: "other", amount_minor: 1 }));
        await request("POST", "/rest/v1/expenses", a.auth, older, [201]);

        async function download(body) {
            const response = await fetch(origin + path, {
                method: "POST",
                headers: { "Content-Type": "application/json", ...a.auth },
                body: JSON.stringify({ car_id: a.car, ...body }),
                redirect: "error", signal: AbortSignal.timeout(30000),
            });
            assert.equal(response.status, 200, await response.clone().text());
            assert.match(response.headers.get("content-type"), /^text\/csv; charset=utf-8$/i);
            assert.equal(response.headers.get("content-disposition"), 'attachment; filename="autolog-history.csv"');
            assert.equal(response.headers.get("cache-control"), "no-store");
            const bytes = new Uint8Array(await response.arrayBuffer());
            assert.deepEqual([...bytes.slice(0, 3)], [0xef, 0xbb, 0xbf]);
            return new TextDecoder().decode(bytes);
        }

        const header = "date;type;mileage_km;title;description;category;amount;currency\r\n";
        const expected = header +
            "2026-11-26;expense;;;;parking;150,25;RUB\r\n" +
            "2026-11-26;service;1000;" + '"ТО; ""фильтр""";"' + "' \t=1+1\nКириллица" + '";;4500,50;RUB\r\n';
        assert.equal(await download({ date_from: "2026-11-26", date_to: "2026-11-26" }), expected);
        assert.equal(await download({ date_to: "2026-11-24" }), header);
        const whole = await download({});
        assert.equal(whole.split("\r\n").length - 2, 508);
        assert.equal((whole.match(/;other;0,01;RUB\r\n/g) ?? []).length, 505);
        assert.match(whole, /2026-11-25;mileage;1000;;;;;\r\n$/);
        assert.equal((await request("POST", path, b.auth, { car_id: a.car }, [404])).error.code, "NOT_FOUND");
        assert.equal((await request("POST", path, a.auth, { car_id: randomUUID() }, [404])).error.code, "NOT_FOUND");
        assert.equal((await request("POST", path, guest, { car_id: a.car }, [401])).error.code, "UNAUTHORIZED");
        for (const body of [
            { car_id: null },
            { car_id: a.car, date_from: "2026-02-31" },
            { car_id: a.car, date_from: "2026-11-27", date_to: "2026-11-26" },
        ]) assert.equal((await request("POST", path, a.auth, body, [400])).error.code, "VALIDATION_ERROR");
        const rpc = "/rest/v1/rpc/export_car_history";
        await request("POST", rpc, guest, { car_id: a.car }, [401, 403]);
        assert.equal((await request("POST", rpc, b.auth, { car_id: a.car }, [404])).message, "NOT_FOUND");
    }, { seedDocuments: false });
    console.log("CSV: 508 rows, date boundaries, Russian text, quoting, formula safety, empty export and permissions passed.");
}

const local = localSettings();
await checkHistoryExport(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
