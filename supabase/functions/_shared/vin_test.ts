import { decodeLada } from "./lada.ts";
import { deepEqual, equal, rejects } from "node:assert/strict";
import { ApiError } from "./http.ts";
import { vinHandler } from "./vin-handler.ts";
import type { CarInput, VinServices } from "./vin-handler.ts";
import { decodeVpic } from "./vin-services.ts";

const vin = "1HGCM82633A004352";
const owner = "00000000-0000-0000-0000-000000000001";
const input: CarInput = {
    id: "10000000-0000-0000-0000-000000000001",
    vin,
    license_plate: null,
    initial_mileage: 12000,
    recorded_on: "2026-11-09",
};
const record = {
    VIN: vin,
    ErrorCode: "0",
    Make: " HONDA ",
    Model: "Accord",
    ModelYear: "2003",
    DisplacementL: "2.9988",
    TransmissionStyle: "Not Applicable",
};
const provider = (row: object = record) => () =>
    Promise.resolve(Response.json({ Results: [row] }));
const request = (body: object) =>
    new Request("http://localhost", {
        method: "POST",
        body: JSON.stringify(body),
    });

Deno.test("vPIC returns a stable DTO with optional fields", async () => {
    const decoded = await decodeVpic(vin, provider());
    deepEqual(decoded, {
        vin,
        brand: "HONDA",
        model: "Accord",
        year: 2003,
        provider: "nhtsa_vpic",
        specifications: {
            body_type: null,
            fuel_type: null,
            engine_displacement_l: 3,
            transmission: null,
        },
    });
});

Deno.test("vPIC rejects incomplete and unreliable decodes", async () => {
    for (
        const row of [
            { ...record, Model: "" },
            { ...record, ErrorCode: "0,1" },
            { ...record, VIN: "1HGCM82633A004353" },
            { ...record, ModelYear: "2003?" },
        ]
    ) {
        await rejects(decodeVpic(vin, provider(row)), {
            code: "VIN_INCOMPLETE",
            status: 422,
        });
    }
});

Deno.test("vPIC separates rate limiting from network and response failures", async () => {
    await rejects(
        decodeVpic(
            vin,
            () => Promise.resolve(new Response(null, { status: 429 })),
        ),
        { code: "RATE_LIMITED", retryable: true },
    );
    await rejects(
        decodeVpic(vin, () => Promise.reject(new TypeError("offline"))),
        { code: "VIN_PROVIDER_ERROR", retryable: true },
    );
    await rejects(
        decodeVpic(
            vin,
            () => Promise.resolve(new Response("<html>error</html>")),
        ),
        { code: "VIN_PROVIDER_ERROR", retryable: true },
    );
});

function fail(): never {
    throw new Error("Unexpected service call");
}
const base: VinServices = {
    authenticate: () => Promise.resolve(owner),
    decode: fail,
    save: fail,
};

Deno.test("unauthenticated requests do not touch the provider or database", async () => {
    const handler = vinHandler("create", {
        ...base,
        authenticate: () =>
            Promise.reject(new ApiError(401, "UNAUTHORIZED", "Войдите")),
    });
    equal((await handler(request(input))).status, 401);
});

Deno.test("client cannot supply trusted fields or invalid mileage/date", async () => {
    const handler = vinHandler("create", base);
    for (
        const bad of [
            { ...input, user_id: owner },
            { ...input, brand: "Fake" },
            { ...input, vin: "1HGCM82633A00435I" },
            { ...input, initial_mileage: 1.5 },
            { ...input, initial_mileage: 2147483648 },
            { ...input, recorded_on: "2026-02-30" },
            { ...input, license_plate: {} },
        ]
    ) equal((await handler(request(bad))).status, 400);
});

Deno.test("create takes the owner from Auth and the vehicle facts from the provider", async () => {
    const calls: string[] = [];
    const decoded = await decodeVpic(vin, provider());
    const handler = vinHandler("create", {
        ...base,
        decode: (value) => {
            equal(value, vin);
            calls.push("decode");
            return Promise.resolve(decoded);
        },
        save: (userId, car, value) => {
            equal(userId, owner);
            deepEqual(car, input);
            calls.push(value ? "save" : "preflight");
            if (!value) return Promise.resolve(null);
            equal(value, decoded);
            return Promise.resolve({
                car: { id: input.id },
                initial_mileage_record: { mileage: 12000 },
            });
        },
    });
    const response = await handler(
        request({
            ...input,
            vin: " " + vin.toLowerCase() + " ",
            license_plate: "  ",
        }),
    );
    equal(response.status, 200);
    deepEqual(calls, ["preflight", "decode", "save"]);
    equal((await response.json()).data.initial_mileage_record.mileage, 12000);
});

Deno.test("successful replay works without a VIN provider call", async () => {
    const data = {
        car: { id: input.id },
        initial_mileage_record: { mileage: 12000 },
    };
    const handler = vinHandler("create", {
        ...base,
        save: (_userId, _car, decoded) => {
            equal(decoded, null);
            return Promise.resolve(data);
        },
    });
    deepEqual(await (await handler(request(input))).json(), { data });
});

Deno.test("provider failure does not attempt a database write", async () => {
    const handler = vinHandler("create", {
        ...base,
        decode: () =>
            Promise.reject(
                new ApiError(504, "UPSTREAM_TIMEOUT", "Таймаут", true),
            ),
        save: (_userId, _car, decoded) => {
            equal(decoded, null);
            return Promise.resolve(null);
        },
    });
    const response = await handler(request(input));
    equal(response.status, 504);
    equal((await response.json()).error.retryable, true);
});

Deno.test("LADA decodes only listed model codes and modern model years", () => {
    for (
        const [vin, model, year] of [
            ["XTA219040N0000001", "Granta", 2022],
            ["XTA219140V0000001", "Granta", 2027],
            ["XTAGFL150S0000001", "Vesta", 2025],
            ["XTAGFK150T0000001", "Vesta", 2026],
        ] as const
    ) {
        const car = decodeLada(vin);
        deepEqual(
            [car?.vin, car?.brand, car?.model, car?.year, car?.provider],
            [vin, "LADA", model, year, "lada_model_code"],
        );
        deepEqual(Object.values(car!.specifications), [null, null, null, null]);
    }
    for (
        const vin of [
            "XTA219240N0000001",
            "XTAGFK999T0000001",
            "XTB219140V0000001",
            "XTA219140B0000001",
            "XTA219140W0000001",
            "XTA219140V0X00001",
        ]
    ) deepEqual(decodeLada(vin), null);
});
