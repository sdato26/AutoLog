import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { localSettings, withCars } from "./fixtures.mjs";

export async function checkMileageEdits(origin, publicKey, serverKey) {
    await withCars(origin, publicKey, serverKey, async ({ a, b, guest, request }) => {
        const filter = "?car_id=eq." + a.car;
        const path = "/rest/v1/mileage_records" + filter + "&select=id,mileage,recorded_on";
        const car = "/rest/v1/cars?id=eq." + a.car + "&select=current_mileage";
        const history = "/rest/v1/car_history" + filter + "&event_type=eq.mileage&select=id,event_date,mileage";
        const checkOdometer = async mileage => {
            assert.deepEqual(await request("GET", car, a.auth), [{ current_mileage: mileage }]);
        };
        const initial = (await request("GET", path, a.auth))[0];
        const reading = { id: randomUUID(), car_id: a.car, mileage: 1300, recorded_on: "2026-11-27" };
        const add = (body, expected) => request("POST", "/rest/v1/rpc/add_mileage_record", a.auth, body, expected);
        const asRows = auth => ({ ...auth, Prefer: "return=representation" });
        const row = id => path + "&id=eq." + id;
        await add(reading);

        const changes = { mileage: 1200, recorded_on: "2026-11-26" };
        assert.deepEqual(await request("PATCH", row(reading.id), asRows(b.auth), changes), []);
        assert.deepEqual(await request("DELETE", row(reading.id), asRows(b.auth)), []);
        await request("PATCH", row(reading.id), asRows(guest), changes, [401, 403]);
        await request("DELETE", row(reading.id), asRows(guest), undefined, [401, 403]);
        const move = await request("PATCH", row(reading.id), asRows(a.auth), { car_id: b.car }, [403]);
        assert.equal(move.code, "42501");
        assert.deepEqual(await request("PATCH", row(reading.id), asRows(a.auth), changes),
            [{ id: reading.id, ...changes }]);
        await checkOdometer(changes.mileage);
        assert.equal((await add(reading, [409])).message, "IDEMPOTENCY_CONFLICT");
        const invalid = await request("PATCH", row(reading.id), asRows(a.auth), { mileage: 950 }, [409]);
        assert.equal(invalid.message, "MILEAGE_OUT_OF_ORDER");
        assert.deepEqual(await request("GET", history + "&id=eq." + reading.id, a.auth),
            [{ id: reading.id, event_date: changes.recorded_on, mileage: changes.mileage }]);

        // Exercise removal of the maximum regardless of which request wins the race below.
        const newest = { ...reading, id: randomUUID(), mileage: 1400 };
        await add(newest);
        await checkOdometer(newest.mileage);
        assert.deepEqual(await request("DELETE", row(newest.id), asRows(a.auth)),
            [{ id: newest.id, mileage: newest.mileage, recorded_on: newest.recorded_on }]);
        assert.equal((await add(newest, [409])).message, "IDEMPOTENCY_CONFLICT");
        assert.deepEqual(await request("GET", history + "&id=eq." + newest.id, a.auth), []);
        await checkOdometer(changes.mileage);

        const attempts = await Promise.all([initial.id, reading.id].map(id =>
            request("DELETE", row(id), asRows(a.auth), undefined, [200, 409])));
        assert.equal(attempts.filter(result => Array.isArray(result) && result.length === 1).length, 1);
        const conflict = attempts.find(result => !Array.isArray(result));
        assert.equal(conflict?.code, "PT409");
        assert.ok(["MILEAGE_BUSY", "MILEAGE_LAST_RECORD"].includes(conflict.message));

        const remaining = await request("GET", path, a.auth);
        assert.equal(remaining.length, 1);
        await checkOdometer(remaining[0].mileage);
        const last = await request("DELETE", row(remaining[0].id), asRows(a.auth), undefined, [409]);
        assert.equal(last.message, "MILEAGE_LAST_RECORD");
    }, { seedDocuments: false });

    console.log("Проверены PATCH и DELETE пробега, изоляция и параллельное удаление.");
}

if (import.meta.main) {
    const local = localSettings();
    await checkMileageEdits(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
}
