import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { localSettings, withCars } from "./fixtures.mjs";

const local = localSettings();
await withCars(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY, async ({
    a, b, guest, admin, request, erase,
}) => {
    const rules = "/rest/v1/service_reminders";
    const statuses = "/rest/v1/service_reminder_status";
    const ack = "/rest/v1/rpc/ack_service_notification";
    const visits = "/rest/v1/service_records";
    const returning = auth => ({ ...auth, Prefer: "return=representation" });
    const byCar = "?car_id=eq." + a.car;
    const visit = {
        id: randomUUID(), car_id: a.car, title: "ТО", mileage: 1000,
        performed_on: "2026-11-25", cost_minor: 450000,
    };
    const reminder = {
        id: randomUUID(), car_id: a.car, service_record_id: visit.id,
        preset_code: "engine_oil", interval_km: 10000, time_zone: "UTC",
    };
    const row = byCar + "&id=eq." + reminder.id;
    const visible = async () => {
        const result = await request("GET", statuses + row, a.auth);
        assert.equal(result.length, 1);
        return result[0];
    };
    const receipt = (auth, key, expected) => request("POST", ack, auth,
        { reminder_id: reminder.id, notification_key: key }, expected);
    const presets = await request("GET", "/rest/v1/service_reminder_presets?order=code", a.auth);
    assert.equal(presets.length, 11);
    assert.equal(presets.find(p => p.code === "brake_pads").action, "inspect");
    await request("POST", visits, a.auth, visit, [201]);
    const [created] = await request("POST", rules, returning(a.auth), reminder, [201]);
    assert.equal(created.title, "Моторное масло");
    assert.equal(created.interval_months, null);
    assert.equal((await visible()).due_mileage, 11000);
    assert.equal((await visible()).status, "ok");
    assert.equal((await request("POST", rules, a.auth, reminder, [409])).code, "23505");
    const pending = auth => request("GET", statuses + "?notification_pending=eq.true&order=priority.desc,id.asc", auth);
    assert.deepEqual(await pending(a.auth), []);

    const reading = { id: randomUUID(), car_id: a.car, mileage: 10500, recorded_on: "2026-11-26" };
    const add = () => request("POST", "/rest/v1/rpc/add_mileage_record", a.auth, reading);
    await add();
    const soon = await visible();
    assert.equal(soon.remaining_km, 500);
    assert.equal(soon.status, "soon");
    assert.equal(soon.interval_used_percent, 95);
    assert.equal(soon.notification_pending, true);
    assert.deepEqual(await pending(a.auth), [soon]);
    assert.deepEqual(await pending(b.auth), []);
    assert.deepEqual(await request("GET", rules + row, b.auth), []);
    assert.deepEqual(await request("PATCH", rules + row, returning(b.auth), { interval_km: 1 }), []);
    assert.deepEqual(await request("DELETE", rules + row, returning(b.auth)), []);
    assert.equal((await receipt(b.auth, soon.notification_key, [404])).message, "NOT_FOUND");
    await request("GET", statuses, guest, undefined, [401, 403]);
    await receipt(guest, soon.notification_key, [401, 403]);
    assert.equal((await request("PATCH", rules + row, a.auth, { last_notification_key: soon.notification_key }, [403])).code, "42501");

    // Delivery retries can also come from two different consumers of the same account.
    const delivered = await Promise.all([receipt(a.auth, soon.notification_key), receipt(a.auth, soon.notification_key)]);
    assert.deepEqual(delivered, [{ acknowledged: true }, { acknowledged: true }]);
    assert.deepEqual(await pending(a.auth), []);
    await add();
    assert.equal((await visible()).status, "soon");
    assert.equal((await visible()).notification_pending, false);

    const path = "/rest/v1/mileage_records" + byCar + "&id=eq." + reading.id;
    await request("PATCH", path, a.auth, { mileage: 11000 }, [204]);
    const due = await visible();
    assert.equal(due.status, "due");
    assert.equal(due.reason, "mileage");
    assert.equal(due.notification_pending, true);
    assert.notEqual(due.notification_key, soon.notification_key);
    assert.equal((await receipt(a.auth, soon.notification_key, [409])).message, "REMINDER_CHANGED");
    await receipt(a.auth, due.notification_key);
    await request("PATCH", path, a.auth, { mileage: 11055 }, [204]);
    assert.equal((await visible()).status, "overdue");
    assert.equal((await visible()).remaining_km, -55);
    assert.deepEqual(await pending(a.auth), []);
    await request("DELETE", path, a.auth, undefined, [204]);
    assert.equal((await visible()).status, "ok");

    const next = { ...visit, id: randomUUID(), performed_on: "2026-11-27", mileage: 2000 };
    await request("POST", visits, a.auth, next, [201]);
    const previous = rules + row + "&service_record_id=eq." + visit.id;
    const move = () => request("PATCH", previous, returning(a.auth), { service_record_id: next.id });
    assert.equal((await move()).length, 1);
    assert.deepEqual(await move(), []);
    assert.equal((await visible()).due_mileage, 12000);
    assert.equal((await visible()).current_mileage, 1000);
    await request("DELETE", visits + byCar + "&id=eq." + visit.id, a.auth, undefined, [204]);
    assert.equal((await visible()).service_record_id, next.id);
    const oldVisit = { ...visit, id: randomUUID(), performed_on: "2024-01-31" };
    await request("POST", visits, a.auth, oldVisit, [201]);
    await request("POST", rules, a.auth, {
        car_id: a.car, service_record_id: oldVisit.id, title: "Проверка", action: "inspect", interval_months: 1,
    }, [201]);
    const [overdue] = await pending(a.auth);
    assert.equal(overdue.status, "overdue");
    assert.equal(overdue.reason, "date");
    assert.equal(overdue.due_on, "2024-02-29");
    assert.equal(overdue.due_mileage, null);
    await request("PATCH", rules + byCar + "&id=eq." + overdue.id, a.auth, { notifications_enabled: false }, [204]);
    assert.deepEqual(await pending(a.auth), []);
    assert.deepEqual((await request("GET", statuses + byCar + "&order=priority.desc,id.asc", a.auth))
        .map(s => s.status), ["overdue", "ok"]);

    // A single visit can start two independent rules from the same preset.
    const pads = ["Передние тормозные колодки", "Задние тормозные колодки"].map(title => ({
        id: randomUUID(), car_id: a.car, service_record_id: oldVisit.id,
        preset_code: "brake_pads", title, time_zone: "UTC",
    }));
    for (const pad of pads) {
        const [saved] = await request("POST", rules, returning(a.auth), pad, [201]);
        assert.equal(saved.title, pad.title);
        assert.equal(saved.preset_code, "brake_pads");
        assert.equal(saved.action, "inspect");
        assert.equal(saved.interval_km, 10000);
        assert.equal(saved.interval_months, 12);
    }
    const [front, rear] = pads;
    const duplicate = await request("POST", rules, a.auth,
        { ...front, id: randomUUID(), title: " " + front.title + " " }, [409]);
    assert.equal(duplicate.code, "23505");
    const padStatuses = auth => request("GET", statuses + byCar + "&preset_code=eq.brake_pads", auth);
    const before = await padStatuses(a.auth);
    assert.equal(before.length, 2);
    assert.ok(before.every(pad => pad.status === "overdue" && pad.notification_pending));
    assert.notEqual(before[0].notification_key, before[1].notification_key);
    assert.deepEqual(await padStatuses(b.auth), []);

    const checked = {
        id: randomUUID(), car_id: a.car, title: front.title, mileage: 1000,
        performed_on: new Date().toISOString().slice(0, 10),
    };
    await request("POST", visits, a.auth, checked, [201]);
    const frontRule = rules + byCar + "&id=eq." + front.id + "&service_record_id=eq." + oldVisit.id;
    const moved = await request("PATCH", frontRule, returning(a.auth), { service_record_id: checked.id });
    assert.equal(moved.length, 1);
    const after = await padStatuses(a.auth);
    const renewed = after.find(pad => pad.id === front.id);
    assert.equal(renewed.service_record_id, checked.id);
    assert.equal(renewed.remaining_km, 10000);
    assert.equal(renewed.interval_used_percent, 0);
    assert.equal(renewed.status, "ok");
    assert.equal(renewed.notification_pending, false);
    const untouched = after.find(pad => pad.id === rear.id);
    assert.equal(untouched.service_record_id, oldVisit.id);
    assert.equal(untouched.status, "overdue");
    assert.equal(untouched.notification_key, before.find(pad => pad.id === rear.id).notification_key);
    assert.equal(untouched.notification_pending, true);

    await erase(a.auth, a.car);
    assert.deepEqual(await request("GET", statuses + byCar, a.auth), []);
    assert.deepEqual(await request("GET", rules + byCar, admin), []);
    assert.equal((await receipt(a.auth, due.notification_key, [404])).message, "NOT_FOUND");
}, { seedDocuments: false });

console.log("Напоминания проверены через API. Сроки, подсветка, повтор, подтверждение, отдельные ТО передних и задних колодок, два владельца и гость.");
