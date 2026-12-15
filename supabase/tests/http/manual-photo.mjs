import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { localSettings, withCars } from "./fixtures.mjs";
import { sampleJpeg } from "./photo-fixture.mjs";

// Exercise the manual creation and photo flows together on local Supabase.
const local = localSettings();
const url = new URL(local.API_URL);
assert.equal(url.protocol, "http:");
assert.equal(url.hostname, "127.0.0.1");
await withCars(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY, async ({
    a, b, guest, admin, request, erase
}) => {
    const id = randomUUID();
    const input = {
        mode: "manual", id, brand: "Škoda", model: "Kodiaq", year: 2020,
        initial_mileage: 63000, recorded_on: "2026-12-15"
    };
    const path = a.user + "/" + id + "/cover.jpg";
    const bucket = "/storage/v1/object/car-photos";
    const photo = Buffer.from(sampleJpeg(3));
    const create = () => request("POST", "/functions/v1/create-car", a.auth, input);
    const list = async auth => (await request("POST", "/functions/v1/car-photo", auth, {action: "list"})).data;
    const download = (auth, status) => request("POST", "/functions/v1/car-photo", auth,
        {action: "download", car_id: id}, [status]);
    const stored = status => request("GET", "/storage/v1/object/authenticated/car-photos/" + path, admin, undefined, status);
    try {
        const created = (await create()).data;
        assert.equal(created.car.vin, null);
        assert.equal(created.car.vin_provider, "manual");
        assert.equal(created.car.id, id);
        await request("POST", bucket + "/" + path, {
            ...a.auth, "Content-Type": "image/jpeg", "x-upsert": "true", "cache-control": "max-age=0"
        }, photo, [200,201]);
        assert.deepEqual((await list(a.auth)).map(entry => entry.car_id), [id]);
        assert.deepEqual(await list(b.auth), []);
        assert.deepEqual(await download(a.auth, 200), photo);
        assert.equal((await download(b.auth, 404)).error.code, "NOT_FOUND");
        await download(guest, 401);
        assert.deepEqual(await stored([200]), photo);
        await erase(b.auth, id, [404]);
        const replay = (await create()).data;
        assert.equal(replay.initial_mileage_record.id, created.initial_mileage_record.id);
        assert.equal(replay.car.vin, null);
        assert.deepEqual(await download(a.auth, 200), photo);
        assert.equal((await erase(a.auth, id)).data.deleted, true);
        assert.deepEqual(await list(a.auth), []);
        await download(a.auth, 404);
        assert.match(JSON.stringify(await stored([400,404])), /not found|NoSuchKey/i);
        assert.deepEqual(await request("GET", "/rest/v1/mileage_records?car_id=eq." + id, admin), []);
        assert.deepEqual(await request("GET", "/rest/v1/cars?id=eq." + id, admin), []);
    } finally {
        await request("DELETE", bucket, admin, {prefixes:[path]}, [200,204]);
        await request("DELETE", "/rest/v1/cars?id=eq." + id + "&user_id=eq." + a.user, admin, undefined, [204]);
    }
}, { seedDocuments: false });
console.log("Машина без VIN получила обложку. Проверены повтор, изоляция и физическое удаление фото вместе с машиной.");
