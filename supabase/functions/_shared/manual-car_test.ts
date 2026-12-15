import { deepEqual, equal } from "node:assert/strict";
import { ApiError } from "./http.ts";
import { vinHandler, type VinServices } from "./vin-handler.ts";
import { creationRpc } from "./vin-services.ts";

const user = "00000000-0000-0000-0000-000000000001";
const car = "e9ffabcd-0000-0000-0000-000000000001";
const form = {
    mode: "manual",
    id: car.toUpperCase(),
    brand: "  Škoda ",
    model: " Kodiaq ",
    year: 2020,
    initial_mileage: 0,
    recorded_on: "2024-02-29",
    license_plate: "  ",
};
const request = (body: object) =>
    new Request("http://test", {
        method: "POST",
        body: JSON.stringify(body),
    });
const fail = (): never => {
    throw new Error("Unexpected service call");
};
const services: VinServices = {
    authenticate: () => Promise.resolve(user),
    decode: fail,
    save: fail,
};

Deno.test("manual input keeps a normalized optional VIN and goes directly to one manual RPC", async () => {
    const cases = [
        [undefined, null],
        [null, null],
        [" \t ", null],
        ["  xw8ld6ns3jh000001 ", "XW8LD6NS3JH000001"],
    ] as const;
    for (const [vin, stored] of cases) {
        const calls: object[] = [];
        const handler = vinHandler("create", {
            ...services,
            save: (owner, input, decoded) => {
                equal(decoded, null);
                calls.push(creationRpc(owner, input, decoded));
                return Promise.resolve({
                    car: { id: car, vin: stored, vin_provider: "manual" },
                });
            },
        });
        const response = await handler(request({ ...form, vin }));
        equal(response.status, 200);
        deepEqual((await response.json()).data.car, {
            id: car,
            vin: stored,
            vin_provider: "manual",
        });
        deepEqual(calls, [{
            name: "create_manual_car",
            args: {
                p_user_id: user,
                p_id: car,
                p_vin: stored,
                p_brand: "Škoda",
                p_model: "Kodiaq",
                p_year: 2020,
                p_license_plate: null,
                p_initial_mileage: 0,
                p_recorded_on: "2024-02-29",
            },
        }]);
    }
});

Deno.test("manual validation rejects unsupported fields, malformed IDs, non-empty invalid VIN and impossible dates", async () => {
    const handler = vinHandler("create", services);
    for (
        const change of [
            { mode: undefined },
            { mode: "auto" },
            { id: "x" },
            { brand: "  " },
            { brand: "A".repeat(121) },
            { model: "bad\nname" },
            { model: 4 },
            { brand: null },
            { model: undefined },
            { model: "К".repeat(121) },
            { year: 1979 },
            { year: "2020" },
            { year: 2018.5 },
            { year: new Date().getUTCFullYear() + 2 },
            { license_plate: "A".repeat(33) },
            { license_plate: "A\u0000B" },
            { initial_mileage: -1 },
            { initial_mileage: 2.5 },
            { initial_mileage: 2147483648 },
            { recorded_on: "2023-02-29" },
            { user_id: user },
            { vin_provider: "nhtsa_vpic" },
            { vin_decoded_at: null },
            { specifications: {} },
            { provider: "manual" },
            { status: "deleting" },
            { current_mileage: 1 },
            { decoded: {} },
        ]
    ) {
        const response = await handler(request({ ...form, ...change }));
        equal(response.status, 400, JSON.stringify(change));
        equal((await response.json()).error.code, "VALIDATION_ERROR");
    }
    for (const vin of ["short", "XW8LD6NS3JH00000I", {}, 123, false]) {
        const response = await handler(request({ ...form, vin }));
        equal(response.status, 400);
        equal((await response.json()).error.code, "VIN_INVALID");
    }
    equal((await vinHandler("decode", services)(request(form))).status, 400);
});

Deno.test("manual entry requires a session and preserves conflicts and unavailable storage errors", async () => {
    const guest = vinHandler("create", {
        ...services,
        authenticate: () =>
            Promise.reject(new ApiError(401, "UNAUTHORIZED", "Auth")),
    });
    equal((await guest(request(form))).status, 401);
    for (
        const code of [
            "VIN_ALREADY_EXISTS",
            "IDEMPOTENCY_CONFLICT",
            "RESOURCE_DELETING",
        ]
    ) {
        const create = vinHandler("create", {
            ...services,
            save: () => Promise.reject(new ApiError(409, code, "Conflict")),
        });
        const result = await create(request(form));
        equal(result.status, 409);
        equal((await result.json()).error.code, code);
    }
    const empty = vinHandler("create", {
        ...services,
        save: () => Promise.resolve(null),
    });
    equal((await empty(request(form))).status, 503);
});

Deno.test("a deleted or conflicting UUID fails VIN preflight without a provider call", async () => {
    const calls: string[] = [];
    const create = vinHandler("create", {
        ...services,
        save: (id, input, decoded) => {
            equal(decoded, null);
            calls.push(creationRpc(id, input, decoded).name);
            return Promise.reject(
                new ApiError(409, "IDEMPOTENCY_CONFLICT", "Conflict"),
            );
        },
    });
    const response = await create(request({
        id: car,
        vin: "LVVDB21B0PD000001",
        initial_mileage: 100,
        recorded_on: form.recorded_on,
    }));
    equal(response.status, 409);
    equal((await response.json()).error.code, "IDEMPOTENCY_CONFLICT");
    deepEqual(calls, ["create_car_from_vin"]);
});

Deno.test("VIN failures never implicitly save a manual car or accept untrusted vehicle details", async () => {
    const vin = "1HGCM82633A004352";
    const automatic = {
        id: car,
        vin,
        initial_mileage: 1,
        recorded_on: form.recorded_on,
    };
    const calls: string[] = [];
    const create = vinHandler("create", {
        ...services,
        decode: () =>
            Promise.reject(
                new ApiError(422, "VIN_INCOMPLETE", "Missing model"),
            ),
        save: (id, input, decoded) => {
            calls.push(creationRpc(id, input, decoded).name);
            return Promise.resolve(null);
        },
    });
    equal((await create(request(automatic))).status, 422);
    equal((await create(request({ ...automatic, brand: "Fake" }))).status, 400);
    equal((await create(request({ ...automatic, vin: null }))).status, 400);
    deepEqual(calls, ["create_car_from_vin"]);
});
