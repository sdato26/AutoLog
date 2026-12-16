import { ApiError, asObject } from "./http.ts";
import { decodeLocalVin } from "./local-vin.ts";
import { authenticate, serverHeaders, supabaseRequest } from "./supabase.ts";
import type {
    CarInput,
    DecodedVin,
    ManualCarInput,
    VinServices,
} from "./vin-handler.ts";

function optionalText(value: unknown): string | null {
    const text = typeof value === "string" ? value.trim() : "";
    return text && !/^(not applicable|not available|n\/a)$/i.test(text)
        ? text
        : null;
}

export async function decodeVpic(
    vin: string,
    fetcher: typeof fetch = fetch,
): Promise<DecodedVin> {
    return await decodeProfile(vin, "nhtsa_vpic", fetcher);
}

// Cardog exposes the same DecodeVinValues fields through its documented vPIC profile.
async function decodeProfile(
    vin: string,
    provider: "nhtsa_vpic" | "cardog",
    fetcher: typeof fetch,
    request?: RequestInit,
): Promise<DecodedVin> {
    const url = provider === "nhtsa_vpic"
        ? "https://vpic.nhtsa.dot.gov/api/vehicles/DecodeVinValues/" +
            encodeURIComponent(vin) +
            "?format=json"
        : "https://api.cardog.app/v2/vin/batch?profile=vpic";
    const signal = AbortSignal.timeout(5000);
    const providerError = () =>
        new ApiError(502, "VIN_PROVIDER_ERROR", "VIN-сервис недоступен.", true);
    let response: Response;
    try {
        response = await fetcher(url, {
            ...request,
            signal,
            redirect: "error",
        });
    } catch {
        if (signal.aborted) {
            throw new ApiError(
                504,
                "UPSTREAM_TIMEOUT",
                "VIN-сервис не ответил вовремя.",
                true,
            );
        }
        throw providerError();
    }
    if (response.status === 429) {
        throw new ApiError(
            429,
            "RATE_LIMITED",
            "VIN-сервис просит повторить запрос позже.",
            true,
        );
    }
    if (provider === "cardog" && response.status === 402) {
        throw new ApiError(
            503,
            "VIN_QUOTA_EXHAUSTED",
            "Бесплатный лимит VIN-сервиса исчерпан.",
        );
    }
    if (provider === "cardog" && response.status === 404) {
        throw new ApiError(
            422,
            "VIN_INCOMPLETE",
            "VIN-сервис не нашёл автомобиль.",
        );
    }
    if (!response.ok) throw providerError();

    const payload = asObject(
        await response.json().catch(() => {
            if (signal.aborted) {
                throw new ApiError(
                    504,
                    "UPSTREAM_TIMEOUT",
                    "VIN-сервис не ответил вовремя.",
                    true,
                );
            }
            throw providerError();
        }),
    );
    if (!payload || !Array.isArray(payload.Results)) throw providerError();
    const result = asObject(payload.Results[0]);
    const brand = optionalText(result?.Make);
    const model = optionalText(result?.Model);
    const yearText = optionalText(result?.ModelYear);
    const year = yearText && /^\d{4}$/.test(yearText) ? Number(yearText) : 0;
    if (
        optionalText(result?.VIN) !== vin ||
        optionalText(result?.ErrorCode) !== "0" ||
        !brand || [...brand].length > 120 || !model ||
        [...model].length > 120 ||
        year < 1980 || year > 2100
    ) {
        throw new ApiError(
            422,
            "VIN_INCOMPLETE",
            "VIN-сервис не смог надёжно определить автомобиль.",
        );
    }
    const liters = Number(optionalText(result?.DisplacementL));
    return {
        vin,
        brand,
        model,
        year,
        specifications: {
            body_type: optionalText(result?.BodyClass),
            fuel_type: optionalText(result?.FuelTypePrimary),
            engine_displacement_l: Number.isFinite(liters) && liters > 0
                ? Math.round(liters * 100) / 100
                : null,
            transmission: optionalText(result?.TransmissionStyle),
        },
        provider,
    };
}

export function creationRpc(
    userId: string,
    input: CarInput | ManualCarInput,
    decoded: DecodedVin | null,
) {
    const common = {
        p_user_id: userId,
        p_id: input.id,
        p_vin: input.vin,
        p_license_plate: input.license_plate,
        p_initial_mileage: input.initial_mileage,
        p_recorded_on: input.recorded_on,
    };
    if ("mode" in input) {
        return {
            name: "create_manual_car",
            args: {
                ...common,
                p_brand: input.brand,
                p_model: input.model,
                p_year: input.year,
            },
        };
    }
    return {
        name: "create_car_from_vin",
        args: { ...common, p_decoded: decoded },
    };
}

async function save(
    userId: string,
    input: CarInput | ManualCarInput,
    decoded: DecodedVin | null,
): Promise<object | null> {
    const unavailable = new ApiError(
        503,
        "DATABASE_UNAVAILABLE",
        "База данных недоступна.",
        true,
    );
    const rpc = creationRpc(userId, input, decoded);
    const response = await supabaseRequest("/rest/v1/rpc/" + rpc.name, {
        method: "POST",
        headers: serverHeaders(),
        body: JSON.stringify(rpc.args),
    }, unavailable);
    const data: unknown = await response.json().catch(() => {
        throw unavailable;
    });
    if (response.ok) {
        if (data === null) return null;
        const result = asObject(data);
        if (!result) throw unavailable;
        return result;
    }
    const error = asObject(data);
    if (error?.code === "P0001") {
        switch (error.message) {
            case "VIN_ALREADY_EXISTS":
                throw new ApiError(
                    409,
                    error.message,
                    "Автомобиль с таким VIN уже в гараже.",
                );
            case "IDEMPOTENCY_CONFLICT":
                throw new ApiError(
                    409,
                    error.message,
                    "Этот идентификатор уже использован в другом запросе.",
                );
            case "RESOURCE_DELETING":
                throw new ApiError(409, error.message, "Автомобиль удаляется.");
            case "VIN_INCOMPLETE":
                throw new ApiError(
                    422,
                    error.message,
                    "Характеристики автомобиля не подтверждены.",
                );
            case "VALIDATION_ERROR":
                throw new ApiError(
                    400,
                    error.message,
                    "Проверьте поля автомобиля.",
                );
        }
    }
    throw unavailable;
}

const cardogWindowMs = 15 * 60 * 1000;

async function cardogRequestKey(
    userId: string,
    vin: string,
    timestamp: number,
): Promise<string> {
    const window = Math.floor(timestamp / cardogWindowMs);
    const input =
        `autolog:cardog:vin-batch:vpic:v1:${userId.toLowerCase()}:${vin}:${window}`;
    const digest = await crypto.subtle.digest(
        "SHA-256",
        new TextEncoder().encode(input),
    );
    return Array.from(
        new Uint8Array(digest),
        (byte) => byte.toString(16).padStart(2, "0"),
    ).join("");
}

export async function decodeVehicle(
    userId: string,
    vin: string,
    cardogKey?: string,
    fetcher: typeof fetch = fetch,
    now: () => number = Date.now,
): Promise<DecodedVin> {
    const local = decodeLocalVin(vin);
    if (local) return local;
    try {
        return await decodeVpic(vin, fetcher);
    } catch (error) {
        // Расходуем бесплатную квоту только при неполном ответе для целевого рынка.
        if (
            !(error instanceof ApiError) || error.code !== "VIN_INCOMPLETE" ||
            !cardogKey || !(vin.startsWith("L") || vin.startsWith("XZG"))
        ) throw error;
    }
    return await decodeProfile(vin, "cardog", fetcher, {
        method: "POST",
        headers: {
            "Content-Type": "application/json",
            "x-api-key": cardogKey,
            "Cardog-Version": "2026-10-26",
            "Idempotency-Key": await cardogRequestKey(userId, vin, now()),
        },
        body: JSON.stringify({ vins: [vin] }),
    });
}

export function vinServices(): VinServices {
    return {
        authenticate,
        decode: (userId, vin) =>
            decodeVehicle(userId, vin, Deno.env.get("CARDOG_FREE_API_KEY")),
        save,
    };
}
