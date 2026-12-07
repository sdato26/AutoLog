import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { localSettings, withCars } from "./fixtures.mjs";

export async function checkMileageEdits(origin, publicKey, serverKey) {
    await withCars(origin, publicKey, serverKey, async ({ a, b, guest, request }) => {
        const path = "/rest/v1/mileage_records?car_id=eq." + a.car + "&select=id,mileage,recorded_on";
        const initial = (await request("GET", path, a.auth))[0];
        const reading = { id: randomUUID(), car_id: a.car, mileage: 1300, recorded_on: "2026-11-27" };
        const add = () => request("POST", "/rest/v1/rpc/add_mileage_record", a.auth, reading);
        const asRows = auth => ({ ...auth, Prefer: "return=representation" });
        const row = id => path + "&id=eq." + id;
        await add();

        const changes = { mileage: 1200, recorded_on: "2026-11-26" };
        assert.deepEqual(await request("PATCH", row(reading.id), asRows(b.auth), changes), []);
        assert.deepEqual(await request("DELETE", row(reading.id), asRows(b.auth)), []);
        await request("PATCH", row(reading.id), asRows(guest), changes, [401, 403]);
        await request("DELETE", row(reading.id), asRows(guest), undefined, [401, 403]);
        assert.deepEqual(await request("PATCH", row(reading.id), asRows(a.auth), changes),
            [{ id: reading.id, ...changes }]);
        const invalid = await request("PATCH", row(reading.id), asRows(a.auth), { mileage: 950 }, [409]);
        assert.equal(invalid.message, "MILEAGE_OUT_OF_ORDER");

        const attempts = await Promise.all([initial.id, reading.id].map(id =>
            request("DELETE", row(id), asRows(a.auth), undefined, [200, 409])));
        assert.equal(attempts.filter(result => Array.isArray(result) && result.length === 1).length, 1);
        const conflict = attempts.find(result => !Array.isArray(result));
        assert.equal(conflict?.code, "PT409");
        assert.ok(["MILEAGE_BUSY", "MILEAGE_LAST_RECORD"].includes(conflict.message));

        const remaining = await request("GET", path, a.auth);
        assert.equal(remaining.length, 1);
        const car = "/rest/v1/cars?id=eq." + a.car + "&select=current_mileage";
        assert.deepEqual(await request("GET", car, a.auth), [{ current_mileage: remaining[0].mileage }]);
        const last = await request("DELETE", row(remaining[0].id), asRows(a.auth), undefined, [409]);
        assert.equal(last.message, "MILEAGE_LAST_RECORD");
    }, { seedDocuments: false });

    console.log("Проверены PATCH и DELETE пробега, изоляция и параллельное удаление.");
}

if (import.meta.main) {
    const local = localSettings();
    await checkMileageEdits(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
}
