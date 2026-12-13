import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { readFile } from "node:fs/promises";
import { localSettings, requestFor, withCars } from "./fixtures.mjs";

const honda = { vin: "1HGCM82633A004352", brand: "Honda", model: "Accord", year: 2003, provider: "nhtsa_vpic" };
const lada = { vin: "XTA219040T0000001", brand: "Lada", model: "Granta", year: 2026, provider: "lada_model_code" };
const order = new URL("../../../output/pdf/demo-service-order.pdf", import.meta.url);

export async function checkGarage(origin, publicKey, email, password) {
    const request = requestFor(origin);
    const session = await request("POST", "/auth/v1/token?grant_type=password", { apikey: publicKey }, { email, password });
    const auth = { apikey: publicKey, Authorization: "Bearer " + session.access_token };
    try {
        await verifyGarage(request, { user: session.user.id, auth }, honda);
    } finally {
        await request("POST", "/auth/v1/logout?scope=local", auth, undefined, [200, 204]);
    }
}

export async function checkLocalGarage(origin, publicKey, serverKey) {
    const url = new URL(origin);
    assert.ok(url.protocol === "http:" && url.hostname === "127.0.0.1",
        "Автоматические аккаунты создаются только в локальном Supabase");
    await withCars(origin, publicKey, serverKey, ({ a, b, guest, request, readFile: readStorageFile }) =>
        verifyGarage(request, a, lada, { secondUser: b, guest, readStorageFile }), { seedDocuments: false });
}

async function verifyGarage(request, { user, auth }, vehicle, observers) {
    const { vin, brand, model, year, provider } = vehicle;
    const pdf = await readFile(order);
    const car = randomUUID();
    const documentId = randomUUID();
    const document = { document_id: documentId };
    const post = (path, body, statuses) => request("POST", path, auth, body, statuses);
    const edge = (name, body, statuses) => post("/functions/v1/" + name, body, statuses);
    const list = (table, query) => request("GET", "/rest/v1/" + table + "?" + query, auth);
    const deleteCar = (statuses) => edge("delete-car", { car_id: car }, statuses);
    let cleanupNeeded = false;
    try {
        const { data: preview } = await edge("decode-vin", { vin });
        assert.equal(preview.vin, vin);
        assert.equal(preview.brand.toUpperCase(), brand.toUpperCase());
        assert.equal(preview.model.toUpperCase(), model.toUpperCase());
        assert.equal(preview.year, year);
        assert.equal(preview.provider, provider);
        console.log(`VIN распознан: ${brand} ${model} (${year}).`);

        const form = { id: car, vin, initial_mileage: 125000, recorded_on: "2026-11-01" };
        // The server may commit before a response arrives. Only this run's UUID is ever cleaned up.
        cleanupNeeded = true;
        const { data: saved } = await edge("create-car", form);
        assert.equal(saved.car.id, car);
        assert.equal(saved.car.user_id, user);
        assert.equal(saved.car.vin_provider, provider);
        assert.equal(saved.initial_mileage_record.mileage, form.initial_mileage);
        assert.deepEqual((await edge("create-car", form)).data, saved);

        const reading = { id: randomUUID(), car_id: car, mileage: 125400, recorded_on: "2026-11-15" };
        const savedReading = await post("/rest/v1/rpc/add_mileage_record", reading);
        assert.equal(savedReading.current_mileage, reading.mileage);
        // Повторяем исходный запрос, как если бы первый ответ потерялся.
        assert.deepEqual(await post("/rest/v1/rpc/add_mileage_record", reading), savedReading);
        const filter = "car_id=eq." + car;
        assert.deepEqual(await list("mileage_records", filter + "&select=mileage&order=recorded_on.desc,id.desc"),
            [{ mileage: 125400 }, { mileage: 125000 }]);

        const service = { id: randomUUID(), car_id: car, title: "Замена масла и фильтра", mileage: 125400,
            performed_on: "2026-11-15", cost_minor: 450000 };
        const expense = { id: randomUUID(), car_id: car, category: "parking", spent_on: "2026-11-16", amount_minor: 15000 };
        await post("/rest/v1/service_records", service, [201]);
        assert.deepEqual(await list("expenses", filter + "&select=id"), []);
        await post("/rest/v1/expenses", expense, [201]);
        assert.deepEqual(await list("service_records", filter + "&select=title,cost_minor,currency"),
            [{ title: service.title, cost_minor: 450000, currency: "RUB" }]);
        assert.deepEqual(await list("expenses", filter + "&select=category,amount_minor,currency"),
            [{ category: "parking", amount_minor: 15000, currency: "RUB" }]);
        assert.deepEqual(await list("cars", "id=eq." + car + "&select=vin,current_mileage"),
            [{ vin, current_mileage: reading.mileage }]);
        const spending = (date_from, date_to) => post("/rest/v1/rpc/get_car_spending", { car_id: car, date_from, date_to });
        assert.deepEqual(await spending("2026-11-01", "2026-11-30"), {
            service_minor: "450000", expense_minor: "15000", total_minor: "465000", unpriced_services: 0, currency: "RUB",
        });
        assert.equal((await spending(expense.spent_on, expense.spent_on)).total_minor, "15000");
        const historyQuery = filter + "&select=event_type,event_date,id&order=event_date.desc,event_type.asc,id.desc&limit=2";
        const firstPage = await list("car_history", historyQuery);
        assert.deepEqual(firstPage, [
            { event_type: "expense", event_date: expense.spent_on, id: expense.id },
            { event_type: "mileage", event_date: reading.recorded_on, id: reading.id },
        ]);
        const { event_date: date, event_type: type, id } = firstPage.at(-1);
        const after = `(event_date.lt.${date},and(event_date.eq.${date},event_type.gt.${type}),` +
            `and(event_date.eq.${date},event_type.eq.${type},id.lt.${id}))`;
        assert.deepEqual(await list("car_history", historyQuery + "&or=" + after), [
            { event_type: "service", event_date: service.performed_on, id: service.id },
            { event_type: "mileage", event_date: form.recorded_on, id: saved.initial_mileage_record.id },
        ]);
        console.log("Два показания пробега, ТО на 4 500 ₽ и парковка на 150 ₽ сохранены.");

        const slot = await post("/rest/v1/rpc/begin_document_upload", { id: documentId, car_id: car,
            name: "Заказ-наряд", original_filename: "demo-service-order.pdf", size_bytes: pdf.length });
        assert.equal(slot.bucket, "car-documents");
        assert.equal(slot.storage_path, `${user}/${car}/${documentId}.pdf`);
        assert.equal(slot.document.id, documentId);
        assert.equal(slot.document.status, "uploading");
        await post("/storage/v1/object/" + slot.bucket + "/" + slot.storage_path, pdf, [200, 201]);
        assert.equal((await edge("complete-document-upload", document)).data.status, "ready");
        assert.deepEqual(await list("documents", filter + "&status=eq.ready&select=id"), [{ id: documentId }]);
        assert.deepEqual(await edge("download-document", document), pdf);
        console.log("Заказ-наряд открыт из карточки. Скачанный PDF совпадает с исходным.");

        if (observers) {
            const { secondUser, guest } = observers;
            assert.deepEqual(await request("GET", "/rest/v1/cars?select=id&id=eq." + secondUser.car, secondUser.auth),
                [{ id: secondUser.car }]);
            for (const path of [
                "/rest/v1/cars?select=id&id=eq." + car,
                "/rest/v1/car_history?select=id&" + filter,
                "/rest/v1/documents?select=id&" + filter,
            ]) {
                assert.deepEqual(await request("GET", path, secondUser.auth), []);
                await request("GET", path, guest, undefined, [401, 403]);
            }
            const download = "/functions/v1/download-document";
            assert.equal((await request("POST", download, secondUser.auth, document, [404])).error.code, "NOT_FOUND");
            assert.equal((await request("POST", download, guest, document, [401])).error.code, "UNAUTHORIZED");
            console.log("Второй аккаунт и гость не получили доступ к машине, истории и PDF.");

            // Только локально. Повтор create-car после удаления исходного показания
            // возвращает снимок на момент создания, но не воскрешает строку в истории.
            const initial = saved.initial_mileage_record;
            const url = `/rest/v1/mileage_records?${filter}&id=eq.${initial.id}&select=id,mileage`;
            const rows = { ...auth, Prefer: "return=representation" };
            const corrected = { id: initial.id, mileage: 124900 };
            assert.deepEqual(await request("PATCH", url, rows, { mileage: corrected.mileage }), [corrected]);
            assert.deepEqual((await edge("create-car", form)).data.initial_mileage_record, initial);
            assert.deepEqual(await request("DELETE", url, rows), [corrected]);
            const replay = (await edge("create-car", form)).data;
            assert.deepEqual(replay.initial_mileage_record, initial);
            assert.equal(replay.car.current_mileage, reading.mileage);
            assert.deepEqual(await list("mileage_records", filter + "&select=id"), [{ id: reading.id }]);
            console.log("После правки и удаления первого показания повтор создания сохранил актуальный пробег.");
        }

        const receipt = { data: { car_id: car, deleted: true } };
        assert.deepEqual(await deleteCar(), receipt);
        assert.deepEqual(await deleteCar(), receipt);
        cleanupNeeded = false;
        assert.deepEqual(await list("cars", "id=eq." + car + "&select=id"), []);
        assert.deepEqual(await list("car_history", historyQuery), []);
        assert.equal((await edge("download-document", document, [404])).error.code, "NOT_FOUND");
        if (observers) {
            assert.deepEqual(await list("documents", filter + "&select=id"), []);
            const missing = await observers.readStorageFile(slot.storage_path, [400, 404]);
            assert.match(JSON.stringify(missing), /not found|NoSuchKey/i);
            console.log("Проверили Storage напрямую. Заказ-наряд удалён физически.");
        }
        console.log("Машина удалена. Карточка и PDF больше недоступны.");
    } finally {
        if (cleanupNeeded) {
            console.log("Очистка демонстрационной машины " + car);
            await deleteCar([200, 404]);
        }
    }
}

if (import.meta.main && process.argv.includes("--local")) {
    const local = localSettings();
    await checkLocalGarage(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
} else if (import.meta.main) {
    const { SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY, AUTOLOG_DEMO_EMAIL, AUTOLOG_DEMO_PASSWORD } = process.env;
    assert.ok(SUPABASE_URL && SUPABASE_PUBLISHABLE_KEY && AUTOLOG_DEMO_EMAIL && AUTOLOG_DEMO_PASSWORD,
        "Заполните настройки тестового аккаунта в .env.demo по инструкции docs/demo.md");
    const url = new URL(SUPABASE_URL);
    assert.ok(url.protocol === "https:" || (url.protocol === "http:" && ["localhost", "127.0.0.1"].includes(url.hostname)),
        "Для удалённого стенда требуется HTTPS");
    await checkGarage(url.origin, SUPABASE_PUBLISHABLE_KEY, AUTOLOG_DEMO_EMAIL, AUTOLOG_DEMO_PASSWORD);
}
