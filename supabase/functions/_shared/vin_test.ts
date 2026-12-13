import { decodeLada } from "./lada.ts";
import { deepEqual, equal, match, rejects } from "node:assert/strict";
import { ApiError } from "./http.ts";
import { vinHandler } from "./vin-handler.ts";
import type { CarInput, VinServices } from "./vin-handler.ts";
import { decodeVehicle, decodeVpic } from "./vin-services.ts";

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
        decode: (userId, value) => {
            equal(userId, owner);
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

Deno.test("LADA covers all 24 model/year pairs locally and rejects unlisted codes", async () => {
    for (
        const [code, model] of [
            ["219040", "Granta"],
            ["219140", "Granta"],
            ["GFL150", "Vesta"],
            ["GFK150", "Vesta"],
        ] as const
    ) {
        for (const [offset, letter] of [..."NPRSTV"].entries()) {
            const vin = `XTA${code}${letter}0000001`;
            const car = await decodeVehicle(owner, vin, "mock-key", fail);
            deepEqual(
                [car.vin, car.brand, car.model, car.year, car.provider],
                [vin, "LADA", model, 2022 + offset, "lada_model_code"],
            );
            deepEqual(Object.values(car.specifications), [
                null,
                null,
                null,
                null,
            ]);
        }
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

const chineseVin = "LNNBBDAT3SD000001";
const unavailableModel = (vin: string) =>
    Response.json({ Results: [{ VIN: vin, ErrorCode: "7", Model: "" }] });

Deno.test("XZG uses Cardog only on incomplete vPIC and rejects a mismatched VIN", async () => {
    const target = "XZGABCDE1T0000001";
    const calls: string[] = [];
    const fetcher: typeof fetch = (input, init) => {
        const host = new URL(String(input)).hostname;
        calls.push(host);
        if (host === "vpic.nhtsa.dot.gov") {
            return Promise.resolve(unavailableModel(target));
        }
        deepEqual(JSON.parse(String(init?.body)), { vins: [target] });
        return provider({ ...record, VIN: chineseVin })();
    };
    await rejects(decodeVehicle(owner, target, "mock-key", fetcher), {
        code: "VIN_INCOMPLETE",
    });
    deepEqual(calls, ["vpic.nhtsa.dot.gov", "api.cardog.app"]);

    const { fetcher: complete } = cardogMock();
    const decoded = await decodeVehicle(owner, target, "mock-key", complete);
    deepEqual([decoded.vin, decoded.provider], [target, "cardog"]);
});

Deno.test("vPIC outages and throttling never spend Cardog quota for L or XZG", async () => {
    for (const vin of [chineseVin, "XZGABCDE1T0000001"]) {
        for (
            const [status, code] of [
                [429, "RATE_LIMITED"],
                [503, "VIN_PROVIDER_ERROR"],
            ] as const
        ) {
            const hosts: string[] = [];
            const fetcher: typeof fetch = (input) => {
                hosts.push(new URL(String(input)).hostname);
                return Promise.resolve(new Response(null, { status }));
            };
            await rejects(decodeVehicle(owner, vin, "mock-key", fetcher), {
                code,
            });
            deepEqual(hosts, ["vpic.nhtsa.dot.gov"]);
        }
    }
});

Deno.test("Cardog receives the key only on its own request and only after an incomplete vPIC result", async () => {
    const hosts: string[] = [];
    const fetcher: typeof fetch = (input, init) => {
        const url = new URL(String(input));
        hosts.push(url.host);
        const headers = new Headers(init?.headers);
        equal(init?.redirect, "error");
        if (url.host === "vpic.nhtsa.dot.gov") {
            equal(url.pathname, "/api/vehicles/DecodeVinValues/" + chineseVin);
            equal(url.search, "?format=json");
            equal(init?.method ?? "GET", "GET");
            equal(headers.has("x-api-key"), false);
            equal(headers.has("Idempotency-Key"), false);
            return Promise.resolve(unavailableModel(chineseVin));
        }
        equal(url.host, "api.cardog.app");
        equal(url.pathname, "/v2/vin/batch");
        equal(url.search, "?profile=vpic");
        equal(init?.method, "POST");
        equal(headers.get("content-type"), "application/json");
        equal(headers.get("x-api-key"), "test-only");
        equal(headers.get("Cardog-Version"), "2026-10-26");
        match(headers.get("Idempotency-Key") ?? "", /^[0-9a-f]{64}$/);
        deepEqual(JSON.parse(String(init?.body)), { vins: [chineseVin] });
        return Promise.resolve(Response.json({
            Results: [{
                VIN: chineseVin,
                Make: "Chery",
                Model: "Tiggo 7",
                ModelYear: "2025",
                ErrorCode: "0",
            }],
        }));
    };
    const car = await decodeVehicle(owner, chineseVin, "test-only", fetcher);
    deepEqual([car.provider, car.brand, car.model, car.year], [
        "cardog",
        "Chery",
        "Tiggo 7",
        2025,
    ]);
    deepEqual(hosts, ["vpic.nhtsa.dot.gov", "api.cardog.app"]);
});

Deno.test("LADA, successful primary decodes, missing keys and unrelated VINs use no Cardog quota", async () => {
    const noNetwork = () => {
        throw new Error("unexpected network call");
    };
    equal(
        (await decodeVehicle(owner, "XTA219040N0000001", "test", noNetwork))
            .model,
        "Granta",
    );
    let requests = 0;
    const fetcher: typeof fetch = (input) => {
        equal(new URL(String(input)).host, "vpic.nhtsa.dot.gov");
        requests++;
        return Promise.resolve(unavailableModel(chineseVin));
    };
    await rejects(decodeVehicle(owner, chineseVin, undefined, fetcher), {
        code: "VIN_INCOMPLETE",
    });
    await rejects(decodeVehicle(owner, vin, "test", fetcher), {
        code: "VIN_INCOMPLETE",
    });
    equal(requests, 2);
    equal(
        (await decodeVehicle(
            owner,
            chineseVin,
            "test",
            provider({ ...record, VIN: chineseVin }),
        )).provider,
        "nhtsa_vpic",
    );
});

Deno.test("Cardog distinguishes missing data, quota, throttling and upstream failures", async () => {
    for (
        const [status, code] of [
            [404, "VIN_INCOMPLETE"],
            [402, "VIN_QUOTA_EXHAUSTED"],
            [429, "RATE_LIMITED"],
            [401, "VIN_PROVIDER_ERROR"],
            [200, "VIN_INCOMPLETE"],
        ] as const
    ) {
        const fetcher: typeof fetch = (input) =>
            Promise.resolve(
                new URL(String(input)).host === "vpic.nhtsa.dot.gov"
                    ? unavailableModel(chineseVin)
                    : status === 200
                    ? unavailableModel(chineseVin)
                    : new Response(null, { status }),
            );
        await rejects(decodeVehicle(owner, chineseVin, "test", fetcher), {
            code,
        });
    }
});

function cardogMock() {
    const keys: string[] = [];
    const billed = new Set<string>();
    const fetcher: typeof fetch = (input, init) => {
        const url = new URL(String(input));
        if (url.hostname === "vpic.nhtsa.dot.gov") {
            return Promise.resolve(
                unavailableModel(url.pathname.split("/").at(-1)!),
            );
        }
        equal(url.href, "https://api.cardog.app/v2/vin/batch?profile=vpic");
        const key = new Headers(init?.headers).get("Idempotency-Key")!;
        match(key, /^[0-9a-f]{64}$/);
        keys.push(key);
        const body = String(init?.body);
        billed.add(key + "/" + body);
        const { vins } = JSON.parse(body);
        return provider({ ...record, VIN: vins[0] })();
    };
    return { keys, billed, fetcher };
}

Deno.test("Cardog preview and create for the same owner and normalized VIN reuse the billing key", async () => {
    const { keys, billed, fetcher } = cardogMock();
    let now = Date.parse("2026-12-05T12:00:00Z");
    const car = { ...input, vin: chineseVin };
    const services: VinServices = {
        ...base,
        decode: (userId, vin) =>
            decodeVehicle(userId, vin, "mock-key", fetcher, () => now),
        save: (userId, payload, decoded) => {
            equal(userId, owner);
            deepEqual(payload, car);
            if (!decoded) return Promise.resolve(null);
            equal(decoded.vin, car.vin);
            equal(decoded.provider, "cardog");
            return Promise.resolve({
                car: { id: car.id },
                initial_mileage_record: {},
            });
        },
    };

    const preview = await vinHandler("decode", services)(request({
        vin: " " + chineseVin.toLowerCase() + " ",
    }));
    equal(preview.status, 200);
    equal((await preview.json()).data.provider, "cardog");
    now = Date.parse("2026-12-05T12:14:59.999Z");
    equal((await vinHandler("create", services)(request(car))).status, 200);
    equal(keys.length, 2);
    equal(keys[0], keys[1]);
    equal(billed.size, 1);
});

Deno.test("Cardog keys separate owners, VINs and adjacent UTC windows", async () => {
    const { keys, fetcher } = cardogMock();
    const before = Date.parse("2026-12-05T12:14:59.999Z");
    const otherOwner = "00000000-0000-0000-0000-000000000002";
    const otherVin = "LNNBBDAT3SD000002";
    for (
        const [userId, vin, time] of [
            [owner, chineseVin, before],
            [otherOwner, chineseVin, before],
            [owner, otherVin, before],
            [owner, chineseVin, before + 1],
        ] as const
    ) {
        await decodeVehicle(userId, vin, "mock-key", fetcher, () => time);
    }
    equal(keys.length, 4);
    equal(new Set(keys).size, 4);
});

Deno.test("Cardog supports create without preview and skips the provider on a saved UUID replay across windows", async () => {
    const { keys, fetcher } = cardogMock();
    const expected = {
        car: { id: input.id },
        initial_mileage_record: { mileage: 12000 },
    };
    let saved: typeof expected | null = null;
    let now = Date.parse("2026-12-05T12:00:00Z");
    const handler = vinHandler("create", {
        ...base,
        decode: (userId, vin) =>
            decodeVehicle(userId, vin, "mock-key", fetcher, () => now),
        save: (_userId, _car, decoded) => {
            if (decoded) saved = expected;
            return Promise.resolve(saved);
        },
    });
    const create = () => handler(request({ ...input, vin: chineseVin }));
    deepEqual(await (await create()).json(), { data: expected });
    now += 15 * 60 * 1000;
    deepEqual(await (await create()).json(), { data: expected });
    equal(keys.length, 1);
});
