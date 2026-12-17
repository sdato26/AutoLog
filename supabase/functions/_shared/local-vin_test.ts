import { deepEqual, equal, rejects } from "node:assert/strict";
import { decodeLocalVin } from "./local-vin.ts";
import { vinHandler, type VinServices } from "./vin-handler.ts";
import { creationRpc, decodeVehicle } from "./vin-services.ts";

const user = "00000000-0000-0000-0000-000000000001";
const unreachable = (): never => {
    throw new Error("No provider or DB call expected");
};

// Synthetic serials and precomputed check digits, not VINs from the garage.
Deno.test("Kodiaq NS and PS model years are decoded without external requests", async () => {
    for (
        const [vin, year] of [
            ["XW8LD6NS3JH000001", 2018],
            ["XW8LJ6NS2KH000002", 2019],
            ["XW8JC6NS0LH000003", 2020],
            ["XW8JC6NS0MH000004", 2021],
            ["XW8LD6NSXNH000003", 2022],
            ["TMBLD7NS9H8000001", 2017],
            ["TMBLM7NS7J8000004", 2018],
            ["TMBLM7NS4P8000003", 2023],
            ["TMBLD7NS9R8000002", 2024],
            ["TMBLN9PS3RT000001", 2024],
            ["TMBLD9PS2ST000001", 2025],
            ["TMBJB7PS9TT000001", 2026],
        ] as const
    ) {
        deepEqual(await decodeVehicle(user, vin, "test", unreachable), {
            vin,
            brand: "Škoda",
            model: "Kodiaq",
            year,
            provider: "skoda_model_code",
            specifications: {
                body_type: null,
                fuel_type: null,
                engine_displacement_l: null,
                transmission: null,
            },
        });
    }
});

Deno.test("Monjaro KX11 is limited to the known plant and years with a valid check digit", async () => {
    for (
        const [vin, year] of [
            ["LB37852D3NS000001", 2022],
            ["LB37852D1PS000002", 2023],
            ["LB37852DXRS000003", 2024],
            ["LB37852D4SS000004", 2025],
            ["LB37852D4TS000005", 2026],
        ] as const
    ) {
        const car = await decodeVehicle(user, vin, "test", unreachable);
        equal(car.brand, "Geely");
        equal(car.model, "Monjaro");
        equal(car.year, year);
        equal(car.provider, "geely_model_code");
    }
});

Deno.test("unrecognized Jolion and Monjaro codes and ambiguous Chery keep the provider fallback", async () => {
    for (
        const vin of [
            "LB37852D0RS000003",
            "LB37852D4MS000006",
            "LB37852D4VS000007",
            "LB37852D5RX000008",
            "LB37852B2RS000009",
            "LVVDB21B0PD000001",
            "XZGEE04A0MA000001",
            "XZGEE04A8LA000001",
            "XZGEE04A5VA000007",
            "XZGEE04A4RB000001",
            "XZGEE05A2RA000003",
            "XZGJE04A8NA000002",
        ]
    ) {
        const hosts: string[] = [];
        await rejects(
            decodeVehicle(user, vin, "test", (url) => {
                hosts.push(new URL(String(url)).hostname);
                return Promise.resolve(Response.json({ Results: [] }));
            }),
            { code: "VIN_INCOMPLETE" },
        );
        deepEqual(hosts, ["vpic.nhtsa.dot.gov", "api.cardog.app"]);
    }
});

Deno.test("known Jolion XZG series skip vPIC and Cardog", async () => {
    for (
        const [vin, year] of [
            ["XZGEE04A6MA000001", 2021],
            ["XZGFE04A0NA000002", 2022],
            ["XZGEE04A4PA000003", 2023],
            ["XZGFE04A7RA000004", 2024],
            ["XZGEE04A7SA000005", 2025],
            ["XZGFE04A1TA000006", 2026],
        ] as const
    ) {
        const car = await decodeVehicle(user, vin, "test", unreachable);
        equal(car.brand, "HAVAL");
        equal(car.model, "Jolion");
        equal(car.year, year);
        equal(car.provider, "haval_model_code");
    }
});

Deno.test("unrecognized years, types, assembly plants and wrong checksums still pass through vPIC", async () => {
    const calls: string[] = [];
    const fallback: typeof fetch = (url) => {
        calls.push(String(url));
        return Promise.resolve(Response.json({ Results: [] }));
    };
    for (
        const vin of [
            "XW8LD6NS0JH000001",
            "XW8LD6NS3JH000002",
            "XW8LD6NU4NH000001",
            "XW8LD6NS2PH000001",
            "XW8LD6NS0HH000001",
            "XW8LD6NS6N8000001",
            "TMBLJ6NS6S8000001",
            "TMBLJ6NS4N3000001",
            "TMBLN9PS0PT000003",
            "TMBLN9PS2S8000001",
            "TMBLN9PS4VT000003",
            "XYZLD6NS3JH000001",
        ]
    ) {
        equal(decodeLocalVin(vin), null);
        await rejects(decodeVehicle(user, vin, "test", fallback), {
            code: "VIN_INCOMPLETE",
        });
        deepEqual(calls.splice(0), [
            "https://vpic.nhtsa.dot.gov/api/vehicles/DecodeVinValues/" + vin +
            "?format=json",
        ]);
    }
});

Deno.test("Kodiaq preview and save take the same server data and retain the VIN replay path", async () => {
    const vin = "XW8LD6NS3JH000001";
    const request = (body: object) =>
        new Request("http://test", {
            method: "POST",
            body: JSON.stringify(body),
        });
    let saves = 0;
    let decoded = 0;
    let saved: object | null = null;
    const services: VinServices = {
        authenticate: () => Promise.resolve(user),
        decode: (id, value) => {
            decoded++;
            return decodeVehicle(id, value, "test", unreachable);
        },
        save: (id, input, result) => {
            equal(creationRpc(id, input, result).name, "create_car_from_vin");
            if (result) {
                saves++;
                saved = { car: { ...result, id: input.id } };
            }
            return Promise.resolve(saved);
        },
    };
    const preview = vinHandler("decode", services);
    const create = vinHandler("create", services);
    const form = {
        id: "10000000-0000-0000-0000-000000000001",
        vin,
        recorded_on: "2025-01-01",
        initial_mileage: 123,
    };
    const display = await preview(
        request({ vin: " " + vin.toLowerCase() + " " }),
    );
    equal(display.status, 200);
    const data = (await display.json()).data;
    equal(data.provider, "skoda_model_code");
    for (let i = 0; i < 2; i++) {
        const response = await create(request(form));
        equal(response.status, 200);
        deepEqual((await response.json()).data.car, { ...data, id: form.id });
    }
    equal(saves, 1);
    equal(decoded, 2);
});
