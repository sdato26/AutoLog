import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { withCars, localSettings } from "./fixtures.mjs";

// Only synthetic examples covered by the server's local rules.
export async function checkManualCar(origin, publicKey, serverKey) {
    assert.equal(new URL(origin).hostname, "127.0.0.1");
    await withCars(origin, publicKey, serverKey, async ({ a, b, guest, admin, request, erase }) => {
        const vin = "XW8LD6NS3JH000001";
        const base = { initial_mileage: 23000, recorded_on: "2025-02-01" };
        const manual = { ...base, mode: "manual", brand: " Škoda ", model: " Kodiaq ", year: 2018 };
        const first = { ...manual, id: randomUUID() };
        const second = { ...manual, id: randomUUID(), vin: null };
        const withVin = { ...manual, id: randomUUID(), vin: " " + vin.toLowerCase() + " " };
        const automatic = { ...base, id: randomUUID(), vin };
        const create = (auth, input, expected) => request("POST", "/functions/v1/create-car", auth, input, expected);
        const car = id => "/rest/v1/cars?id=eq." + id;
        const readings = id => "/rest/v1/mileage_records?car_id=eq." + id;
        const denied = [401, 403, 404];
        const ids = [first.id, second.id, withVin.id, automatic.id];

        try {
            assert.equal((await create(guest, first, [401])).error.code, "UNAUTHORIZED");
            for (const invalid of [{ user_id: b.user }, { vin_provider: "skoda_model_code" },
                { specifications: {} }, { year: 1960 }, { brand: "" }, { model: null }]) {
                assert.equal((await create(a.auth, { ...first, ...invalid }, [400])).error.code, "VALIDATION_ERROR");
            }
            assert.equal((await create(a.auth, { ...first, vin: "BAD" }, [400])).error.code, "VIN_INVALID");
            for (const auth of [a.auth, b.auth, guest]) {
                await request("POST", "/rest/v1/rpc/create_manual_car", auth, {
                    p_id: first.id, p_user_id: a.user, p_vin: null, p_license_plate: null,
                    p_brand: "Bad", p_model: "Fake", p_year: 2020,
                    p_recorded_on: base.recorded_on, p_initial_mileage: 1,
                }, denied);
            }
            assert.deepEqual(await request("GET", car(first.id), admin), []);

            const [saved, retry] = await Promise.all([create(a.auth, first), create(a.auth, first)]);
            assert.deepEqual(saved, retry);
            const { car: vehicle, initial_mileage_record: initial } = saved.data;
            assert.equal(vehicle.id, first.id);
            assert.equal(vehicle.user_id, a.user);
            assert.equal(vehicle.vin, null);
            assert.equal(vehicle.brand, "Škoda");
            assert.equal(vehicle.model, "Kodiaq");
            assert.equal(vehicle.vin_provider, "manual");
            assert.equal(vehicle.vin_decoded_at, null);
            assert.deepEqual(vehicle.specifications, {});
            assert.equal(vehicle.current_mileage, base.initial_mileage);
            assert.equal(initial.car_id, first.id);
            assert.equal(initial.mileage, base.initial_mileage);
            assert.deepEqual(await request("GET", readings(first.id) + "&select=id", a.auth), [{ id: initial.id }]);
            assert.deepEqual(await request("GET", car(first.id), b.auth), []);
            assert.deepEqual(await request("GET", readings(first.id), b.auth), []);
            await request("GET", car(first.id), guest, undefined, denied);
            await request("PATCH", car(first.id), a.auth, { vin_provider: "skoda_model_code" }, [403]);
            await erase(b.auth, first.id, [404]);
            assert.equal((await create(b.auth, first, [409])).error.code, "IDEMPOTENCY_CONFLICT");
            assert.equal((await create(a.auth, { ...first, year: 2021 }, [409])).error.code, "IDEMPOTENCY_CONFLICT");
            assert.equal((await create(a.auth, second)).data.car.vin, null);

            // The very same VIN can be entered manually by A and decoded by B.
            const manualResult = (await create(a.auth, withVin)).data.car;
            assert.equal(manualResult.vin, vin);
            assert.equal(manualResult.vin_provider, "manual");
            assert.equal((await create(a.auth, { ...automatic, id: withVin.id }, [409])).error.code, "IDEMPOTENCY_CONFLICT");
            assert.equal((await create(a.auth, automatic, [409])).error.code, "VIN_ALREADY_EXISTS");
            const preview = await request("POST", "/functions/v1/decode-vin", b.auth, { vin });
            assert.equal(preview.data.provider, "skoda_model_code");
            for (const [sample, provider, model, year] of [
                ["XZGEE04A4PA000003", "haval_model_code", "Jolion", 2023],
                ["LB37852DXRS000003", "geely_model_code", "Monjaro", 2024],
            ]) {
                const result = await request("POST", "/functions/v1/decode-vin", b.auth, { vin: sample });
                assert.equal(result.data.provider, provider);
                assert.equal(result.data.model, model);
                assert.equal(result.data.year, year);
            }
            const decoded = await create(b.auth, automatic);
            assert.equal(decoded.data.car.vin_provider, preview.data.provider);
            assert.equal(decoded.data.car.model, "Kodiaq");
            assert.equal(decoded.data.car.year, 2018);
            assert.ok(decoded.data.car.vin_decoded_at);
            assert.equal((await create(b.auth, { ...withVin, id: automatic.id }, [409])).error.code, "IDEMPOTENCY_CONFLICT");
            assert.equal((await create(b.auth, withVin, [409])).error.code, "IDEMPOTENCY_CONFLICT");
            assert.equal((await create(b.auth, { ...withVin, id: randomUUID() }, [409])).error.code, "VIN_ALREADY_EXISTS");

            await request("POST", "/rest/v1/rpc/add_mileage_record", a.auth, {
                id: randomUUID(), car_id: first.id, mileage: 24000, recorded_on: "2025-02-02",
            });
            await request("DELETE", readings(first.id) + "&id=eq." + initial.id, a.auth, undefined, [204]);
            const replay = (await create(a.auth, first)).data;
            assert.deepEqual(replay.initial_mileage_record, initial);
            assert.equal(replay.car.current_mileage, 24000);
            assert.deepEqual(await request("GET", readings(first.id) + "&select=mileage", a.auth), [{ mileage: 24000 }]);
            await erase(a.auth, first.id);
            assert.equal((await create(a.auth, first, [409])).error.code, "IDEMPOTENCY_CONFLICT");
            assert.equal((await create(a.auth, {
                ...base, id: first.id, vin: "LB37852DXRS000003",
            }, [409])).error.code, "IDEMPOTENCY_CONFLICT");
            assert.deepEqual(await request("GET", car(first.id), admin), []);
            assert.deepEqual(await request("GET", readings(first.id), admin), []);
            assert.deepEqual(await create(b.auth, automatic), decoded);
        } finally {
            // These disposable users may have extra cars when an assertion fails.
            await request("DELETE", "/rest/v1/cars?user_id=in.(" + a.user + "," + b.user +
                ")&id=in.(" + ids.join(",") + ")", admin, undefined, [204]);
        }
    }, { seedDocuments: false });
    console.log("Проверены ручной ввод, Kodiaq, повтор, изоляция, исправление истории и удаление.");
}

if (import.meta.main) {
    const local = localSettings();
    await checkManualCar(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
}
