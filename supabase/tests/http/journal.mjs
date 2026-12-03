import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { localSettings, withCars } from "./fixtures.mjs";

export async function checkJournal(origin, publicKey, serverKey) {
    await withCars(origin, publicKey, serverKey, async ({ a, b, guest, request }) => {
        const api = "/rest/v1/";
        const car = api + "cars?id=eq." + a.car + "&select=license_plate,current_mileage";
        const filter = "?car_id=eq." + a.car;
        const history = api + "car_history" + filter + "&select=id,event_type,mileage,amount_minor&order=event_date.desc,event_type.asc,id.desc";
        const asRows = (auth) => ({ ...auth, Prefer: "return=representation" });
        const total = (auth, expected) => request("POST", api + "rpc/get_car_spending", auth,
            { car_id: a.car, date_from: "2026-11-01", date_to: "2026-11-30" }, expected);
        const reading = { id: randomUUID(), car_id: a.car, mileage: 1400, recorded_on: "2026-11-28" };
        const addMileage = (body, auth = a.auth, expected) =>
            request("POST", api + "rpc/add_mileage_record", auth, body, expected);

        assert.deepEqual(await request("PATCH", car, asRows(a.auth), { license_plate: "ДЕМО" }),
            [{ license_plate: "ДЕМО", current_mileage: 1000 }]);
        const saved = await addMileage(reading);
        assert.equal(saved.record.id, reading.id);
        assert.equal(saved.current_mileage, 1400);
        assert.deepEqual(await addMileage(reading), saved);
        assert.equal((await addMileage({ ...reading, id: randomUUID(), mileage: 1200, recorded_on: "2026-11-26" })).current_mileage, 1400);
        assert.equal((await addMileage({ ...reading, id: randomUUID(), mileage: 1100 }, a.auth, [409])).message, "MILEAGE_OUT_OF_ORDER");
        const readings = api + "mileage_records" + filter + "&select=mileage&order=recorded_on.desc,id.desc";
        assert.deepEqual(await request("GET", readings, a.auth), [{ mileage: 1400 }, { mileage: 1200 }, { mileage: 1000 }]);

        const service = { id: randomUUID(), car_id: a.car, title: "Замена масла", cost_minor: 600000,
            mileage: 1390, performed_on: "2026-11-27" };
        const wash = { id: randomUUID(), car_id: a.car, category: "washing", amount_minor: 80000, spent_on: "2026-11-29" };
        const serviceRow = api + "service_records?id=eq." + service.id;
        const expenseRow = api + "expenses?id=eq." + wash.id;
        await request("POST", api + "service_records", a.auth, service, [201]);
        assert.deepEqual(await request("GET", api + "expenses" + filter, a.auth), []);
        await request("POST", api + "expenses", a.auth, wash, [201]);
        assert.deepEqual(await total(a.auth), {
            service_minor: "600000", expense_minor: "80000", total_minor: "680000", unpriced_services: 0, currency: "RUB",
        });

        for (const path of [car, readings, history, serviceRow, expenseRow]) {
            assert.deepEqual(await request("GET", path, b.auth), []);
            await request("GET", path, guest, undefined, [401, 403]);
        }
        assert.equal((await addMileage(reading, b.auth, [404])).message, "NOT_FOUND");
        await addMileage(reading, guest, [401, 403]);
        assert.equal((await total(b.auth, [404])).message, "NOT_FOUND");
        await total(guest, [401, 403]);
        for (const [path, changes] of [[car, { license_plate: null }], [serviceRow, { cost_minor: 1 }], [expenseRow, { amount_minor: 1 }]]) {
            assert.deepEqual(await request("PATCH", path, asRows(b.auth), changes), []);
        }
        for (const path of [serviceRow, expenseRow]) {
            assert.deepEqual(await request("DELETE", path, asRows(b.auth)), []);
        }
        assert.equal((await total(a.auth)).total_minor, "680000");
        assert.deepEqual(await request("GET", car, a.auth), [{ license_plate: "ДЕМО", current_mileage: 1400 }]);

        await request("PATCH", serviceRow, a.auth, { cost_minor: 610050 }, [204]);
        await request("PATCH", expenseRow, a.auth, { amount_minor: 77525 }, [204]);
        assert.deepEqual(await total(a.auth), {
            service_minor: "610050", expense_minor: "77525", total_minor: "687575", unpriced_services: 0, currency: "RUB",
        });
        const events = await request("GET", history, a.auth);
        assert.equal(events.length, 5);
        assert.deepEqual(events.filter((event) => event.event_type !== "mileage"), [
            { id: wash.id, event_type: "expense", mileage: null, amount_minor: 77525 },
            { id: service.id, event_type: "service", mileage: 1390, amount_minor: 610050 },
        ]);
        await request("DELETE", expenseRow, a.auth, undefined, [204]);
        await request("DELETE", serviceRow, a.auth, undefined, [204]);
        assert.equal((await total(a.auth)).total_minor, "0");
        const remaining = await request("GET", history, a.auth);
        assert.deepEqual(remaining.map((event) => [event.event_type, event.mileage]),
            [["mileage", 1400], ["mileage", 1200], ["mileage", 1000]]);
        assert.deepEqual(await request("PATCH", car, asRows(a.auth), { license_plate: null }),
            [{ license_plate: null, current_mileage: 1400 }]);
    }, { seedDocuments: false });
    console.log("Проверены госномер, пробег, ТО, расходы, история, месячный итог и доступ двух пользователей и гостя.");
}

if (import.meta.main) {
    const local = localSettings();
    await checkJournal(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
}
