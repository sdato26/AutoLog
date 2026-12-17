import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { localSettings, withCars } from "./fixtures.mjs";

export async function checkJournal(origin, publicKey, serverKey) {
    await withCars(origin, publicKey, serverKey, async ({ a, b, guest, request }) => {
        const api = "/rest/v1/";
        const car = api + "cars?id=eq." + a.car + "&select=id,vin,brand,model,year,status,license_plate,current_mileage";
        const card = { id: a.car, vin: "1HGCM82633A004352", brand: "Honda", model: "Accord", year: 2003,
            status: "active", license_plate: null, current_mileage: 1000 };
        const filter = "?car_id=eq." + a.car;
        const history = api + "car_history" + filter + "&select=id,event_type,mileage,amount_minor&order=event_date.desc,event_type.asc,id.desc";
        const asRows = (auth) => ({ ...auth, Prefer: "return=representation" });
        const total = (auth, expected) => request("POST", api + "rpc/get_car_spending", auth,
            { car_id: a.car, date_from: "2026-11-01", date_to: "2026-11-30" }, expected);
        const [firstId, secondId, latestId] = [randomUUID(), randomUUID(), randomUUID()].sort();
        const reading = { id: firstId, car_id: a.car, mileage: 1400, recorded_on: "2026-11-28" };
        const second = { ...reading, id: secondId, mileage: 1500 };
        const latest = { ...reading, id: latestId, mileage: 1600 };
        const late = { ...reading, id: randomUUID(), mileage: 1200, recorded_on: "2026-11-26" };
        const addMileage = (body, auth = a.auth, expected) =>
            request("POST", api + "rpc/add_mileage_record", auth, body, expected);

        assert.deepEqual(await request("GET", car, a.auth), [card]);
        const withPlate = { ...card, license_plate: "ДЕМО" };
        assert.deepEqual(await request("PATCH", car, asRows(a.auth), { license_plate: withPlate.license_plate }),
            [withPlate]);
        const saved = await addMileage(reading);
        const { created_at, ...storedReading } = saved.record;
        assert.deepEqual(storedReading, reading);
        assert.ok(Number.isFinite(Date.parse(created_at)));
        assert.equal(saved.current_mileage, reading.mileage);
        assert.equal((await addMileage(second)).current_mileage, second.mileage);
        assert.equal((await addMileage(late)).current_mileage, second.mileage);

        const readings = api + "mileage_records" + filter + "&select=id,mileage,recorded_on&order=recorded_on.desc,id.desc";
        const readPage = (after) => {
            const cursor = after
                ? "&or=(recorded_on.lt." + after.recorded_on +
                    ",and(recorded_on.eq." + after.recorded_on + ",id.lt." + after.id + "))"
                : "";
            return request("GET", readings + "&limit=1" + cursor, a.auth);
        };
        const listed = ({ id, mileage, recorded_on }) => ({ id, mileage, recorded_on });
        const pageOne = await readPage();
        assert.deepEqual(pageOne, [listed(second)]);
        // Add a newer same-day entry between pages. It must not move this cursor.
        assert.equal((await addMileage(latest)).current_mileage, latest.mileage);
        const pageTwo = await readPage(pageOne[0]);
        assert.deepEqual(pageTwo, [listed(reading)]);
        assert.deepEqual(await readPage(pageTwo[0]), [listed(late)]);
        assert.deepEqual(await addMileage(reading), { record: saved.record, current_mileage: latest.mileage });
        assert.equal((await addMileage({ ...reading, mileage: 1450 }, a.auth, [409])).message, "IDEMPOTENCY_CONFLICT");
        assert.equal((await addMileage({ ...reading, id: randomUUID(), mileage: 1100 }, a.auth, [409])).message, "MILEAGE_OUT_OF_ORDER");
        const allReadings = await request("GET", readings, a.auth);
        assert.equal(allReadings.length, 5);
        assert.deepEqual(allReadings.slice(0, 4), [latest, second, reading, late].map(listed));
        assert.deepEqual(allReadings.map(row => row.mileage), [1600, 1500, 1400, 1200, 1000]);

        const currentCard = { ...withPlate, current_mileage: latest.mileage };

        const service = { id: randomUUID(), car_id: a.car, title: "Замена масла", cost_minor: null,
            mileage: 1390, performed_on: "2026-11-27" };
        const wash = { id: randomUUID(), car_id: a.car, category: "washing", amount_minor: 80000, spent_on: "2026-11-29" };
        const serviceFields = "select=id,car_id,title,cost_minor,mileage,performed_on";
        const expenseFields = "select=id,car_id,category,amount_minor,spent_on";
        const serviceTable = api + "service_records?" + serviceFields;
        const expenseTable = api + "expenses?" + expenseFields;
        const serviceRow = serviceTable + "&id=eq." + service.id + "&car_id=eq." + a.car;
        const expenseRow = expenseTable + "&id=eq." + wash.id + "&car_id=eq." + a.car;

        assert.deepEqual(await request("POST", serviceTable, asRows(a.auth), service, [201]), [service]);
        assert.deepEqual(await request("GET", api + "expenses" + filter, a.auth), []);
        assert.deepEqual(await request("POST", expenseTable, asRows(a.auth), wash, [201]), [wash]);
        for (const [table, byId, body] of [[serviceTable, serviceRow, service], [expenseTable, expenseRow, wash]]) {
            assert.equal((await request("POST", table, a.auth, body, [409])).code, "23505");
            assert.deepEqual(await request("GET", byId, a.auth), [body]);
        }

        const expenseOnly = {
            service_minor: "0", expense_minor: "80000", total_minor: "80000", unpriced_services: 1, currency: "RUB",
        };
        assert.deepEqual(await total(a.auth), expenseOnly);
        assert.deepEqual(await request("PATCH", serviceRow, asRows(a.auth), { cost_minor: 0 }),
            [{ ...service, cost_minor: 0 }]);
        assert.deepEqual(await total(a.auth), { ...expenseOnly, unpriced_services: 0 });
        const pricedService = { ...service, cost_minor: 600000 };
        assert.deepEqual(await request("PATCH", serviceRow, asRows(a.auth), { cost_minor: pricedService.cost_minor }),
            [pricedService]);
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
        assert.deepEqual(await request("GET", car, a.auth), [currentCard]);

        const changedService = { ...pricedService, cost_minor: 610050 };
        const changedWash = { ...wash, amount_minor: 77525 };
        assert.deepEqual(await request("PATCH", serviceRow, asRows(a.auth), { cost_minor: changedService.cost_minor }),
            [changedService]);
        assert.deepEqual(await request("PATCH", expenseRow, asRows(a.auth), { amount_minor: changedWash.amount_minor }),
            [changedWash]);
        assert.deepEqual(await total(a.auth), {
            service_minor: "610050", expense_minor: "77525", total_minor: "687575", unpriced_services: 0, currency: "RUB",
        });
        const events = await request("GET", history, a.auth);
        assert.equal(events.length, 7);
        assert.deepEqual(events.filter((event) => event.event_type !== "mileage"), [
            { id: wash.id, event_type: "expense", mileage: null, amount_minor: 77525 },
            { id: service.id, event_type: "service", mileage: 1390, amount_minor: 610050 },
        ]);
        assert.deepEqual(await request("DELETE", expenseRow, asRows(a.auth)), [changedWash]);
        assert.deepEqual(await request("DELETE", serviceRow, asRows(a.auth)), [changedService]);
        assert.equal((await total(a.auth)).total_minor, "0");
        const remaining = await request("GET", history, a.auth);
        assert.deepEqual(remaining.map((event) => [event.event_type, event.mileage]),
            [["mileage", 1600], ["mileage", 1500], ["mileage", 1400], ["mileage", 1200], ["mileage", 1000]]);
        assert.deepEqual(await request("PATCH", car, asRows(a.auth), { license_plate: null }),
            [{ ...currentCard, license_plate: null }]);
    }, { seedDocuments: false });
    console.log("Проверены карточка, страницы пробега, повтор записи, журнал, месячный итог и доступ двух пользователей и гостя.");
}

if (import.meta.main) {
    const local = localSettings();
    await checkJournal(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
}
