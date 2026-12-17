import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { finishUploadAfterDelete, localSettings, withCars } from "./fixtures.mjs";
import { sampleJpeg } from "./photo-fixture.mjs";

export async function checkCarPhotos(origin, publicKey, serverKey) {
    await withCars(origin, publicKey, serverKey, async ({ a, b, guest, admin, request, erase, readFile }) => {
        const bucket = "/storage/v1/object/car-photos";
        const aPath = a.user + "/" + a.car + "/cover.jpg", bPath = b.user + "/" + b.car + "/cover.jpg";
        const original = Buffer.from(sampleJpeg()), replacement = Buffer.from(sampleJpeg(2));
        const secondCar = randomUUID(), secondPath = a.user + "/" + secondCar + "/cover.jpg";
        const secondPhoto = Buffer.from(sampleJpeg(3));
        const forbidden = [400, 401, 403, 404];
        const headers = auth => ({ ...auth, "Content-Type": "image/jpeg", "x-upsert": "true", "cache-control": "max-age=0" });
        const upload = (auth, path, bytes, expected = [200, 201]) =>
            request("POST", bucket + "/" + path, headers(auth), bytes, expected);
        const remove = (auth, path, expected) => request("DELETE", bucket, auth, { prefixes: [path] }, expected);
        const edge = (auth, body, expected) => request("POST", "/functions/v1/car-photo", auth, body, expected);
        const list = async auth => (await edge(auth, { action: "list" })).data;
        const download = (auth, car_id, expected) => edge(auth, { action: "download", car_id }, expected);
        const direct = (auth, path, expected) =>
            request("GET", "/storage/v1/object/authenticated/car-photos/" + path, auth, undefined, expected);
        const other = b.user + "/" + a.car + "/cover.jpg", extra = aPath.replace("cover.jpg", "extra.jpg");

        try {
            assert.deepEqual(await list(a.auth), []);
            assert.equal((await download(a.auth, a.car, [404])).error.code, "NOT_FOUND");
            await edge(guest, { action: "list" }, [401]);
            await upload(guest, aPath, original, forbidden);
            await upload(b.auth, other, original, forbidden);
            await upload(a.auth, extra, original, forbidden);
            await request("POST", bucket + "/" + aPath, { ...headers(a.auth), "Content-Type": "image/png" },
                original, [400, 415]);
            await upload(a.auth, aPath, Buffer.alloc(5 * 1024 * 1024 + 1), [400, 413]);
            await upload(a.auth, aPath, original);
            await upload(b.auth, bPath, replacement);
            const first = await list(a.auth);
            assert.deepEqual(first.map(row => row.car_id), [a.car]);
            assert.ok(Number.isFinite(Date.parse(first[0].updated_at)));
            assert.deepEqual((await list(b.auth)).map(row => row.car_id), [b.car]);
            assert.deepEqual(await download(a.auth, a.car), original);
            assert.deepEqual(await direct(admin, aPath), original);
            assert.equal((await download(b.auth, a.car, [404])).error.code, "NOT_FOUND");
            await download(guest, a.car, [401]);
            for (const auth of [a.auth, b.auth, guest]) {
                await direct(auth, aPath, forbidden);
                await request("POST", "/storage/v1/object/sign/car-photos/" + aPath, auth, { expiresIn: 60 }, forbidden);
                await request("POST", "/rest/v1/rpc/get_car_photos", auth, { p_user_id: a.user }, forbidden);
            }
            for (const auth of [b.auth, guest]) {
                await upload(auth, aPath, replacement, forbidden);
                // Batch deletion may report success with zero affected rows under RLS.
                await remove(auth, aPath, [200, 204, ...forbidden]);
                assert.deepEqual(await download(a.auth, a.car), original);
            }

            await upload(a.auth, aPath, replacement);
            assert.deepEqual(await download(a.auth, a.car), replacement);
            assert.notEqual((await list(a.auth))[0].updated_at, first[0].updated_at);

            const vin = "XTA219040T0000001";
            await request("POST", "/rest/v1/rpc/create_car_from_vin", admin, {
                p_user_id: a.user, p_id: secondCar, p_vin: vin, p_license_plate: null, p_initial_mileage: 100,
                p_recorded_on: "2026-11-25",
                p_decoded: { vin, brand: "Lada", model: "Granta", year: 2026, provider: "test", specifications: {} },
            });
            await upload(a.auth, secondPath, secondPhoto);
            assert.deepEqual((await list(a.auth)).map(row => row.car_id).sort(), [a.car, secondCar].sort());
            assert.deepEqual(await download(a.auth, a.car), replacement);
            assert.deepEqual(await download(a.auth, secondCar), secondPhoto);
            await remove(a.auth, aPath);
            assert.deepEqual((await list(a.auth)).map(row => row.car_id), [secondCar]);
            await download(a.auth, a.car, [404]);
            assert.match(JSON.stringify(await direct(admin, aPath, [400, 404])), /not found|NoSuchKey/i);

            // A late upload must not resurrect the photo. The same car also holds two PDFs.
            await upload(a.auth, aPath, original);
            await finishUploadAfterDelete(new URL(bucket + "/" + aPath, origin), headers(a.auth),
                () => erase(a.auth, a.car), "image/jpeg");
            assert.equal((await erase(a.auth, a.car)).data.deleted, true);
            await upload(a.auth, aPath, replacement, forbidden);
            await download(a.auth, a.car, [404]);
            assert.match(JSON.stringify(await direct(admin, aPath, [400, 404])), /not found|NoSuchKey/i);
            for (const path of [a.file, a.orphan]) {
                assert.match(JSON.stringify(await readFile(path, [400, 404])), /not found|NoSuchKey/i);
            }
            assert.deepEqual(await download(b.auth, b.car), replacement);
            assert.deepEqual(await download(a.auth, secondCar), secondPhoto);
            await erase(a.auth, secondCar);
            assert.deepEqual(await list(a.auth), []);
            assert.match(JSON.stringify(await direct(admin, secondPath, [400, 404])), /not found|NoSuchKey/i);
        } finally {
            await request("DELETE", bucket, admin, { prefixes: [aPath, bPath, other, extra, secondPath] });
            await request("DELETE", "/rest/v1/cars?id=eq." + secondCar + "&user_id=eq." + a.user, admin, undefined, [204]);
        }
    });
    console.log("Проверены обложки, замена, доступ двух владельцев и гостя, удаление машины с фото и PDF.");
}

if (import.meta.main) {
    const local = localSettings();
    await checkCarPhotos(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
}
