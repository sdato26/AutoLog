import { ApiError, asObject, uuidFormat } from "./vin-handler.ts";
import type { CarInput, DecodedVin, VinServices } from "./vin-handler.ts";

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
    const url = "https://vpic.nhtsa.dot.gov/api/vehicles/DecodeVinValues/" +
        encodeURIComponent(vin) +
        "?format=json";
    const signal = AbortSignal.timeout(5000);
    const providerError = () =>
        new ApiError(502, "VIN_PROVIDER_ERROR", "VIN-сервис недоступен.", true);
    let response: Response;
    try {
        response = await fetcher(url, { signal, redirect: "error" });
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
        provider: "nhtsa_vpic",
    };
}

function apiKey(map: string, legacy: string): string {
    const raw = Deno.env.get(map);
    if (raw) {
        const key = asObject(JSON.parse(raw))?.default;
        if (typeof key === "string" && key) return key;
    }
    const key = Deno.env.get(legacy);
    if (!key) {
        throw new ApiError(500, "INTERNAL_ERROR", "Supabase не настроен.");
    }
    return key;
}

async function supabaseRequest(
    path: string,
    init: RequestInit,
    failure: ApiError,
): Promise<Response> {
    const base = Deno.env.get("SUPABASE_URL");
    if (!base) {
        throw new ApiError(500, "INTERNAL_ERROR", "Supabase не настроен.");
    }
    try {
        return await fetch(base.replace(/\/$/, "") + path, {
            ...init,
            redirect: "error",
            signal: AbortSignal.timeout(8000),
        });
    } catch {
        throw failure;
    }
}

async function authenticate(request: Request): Promise<string> {
    const unauthorized = new ApiError(
        401,
        "UNAUTHORIZED",
        "Войдите в аккаунт.",
    );
    const unavailable = new ApiError(
        503,
        "AUTH_UNAVAILABLE",
        "Сервис авторизации недоступен.",
        true,
    );
    const authorization = request.headers.get("Authorization");
    if (!authorization || !/^Bearer \S+$/i.test(authorization)) {
        throw unauthorized;
    }
    const response = await supabaseRequest("/auth/v1/user", {
        headers: {
            apikey: apiKey("SUPABASE_PUBLISHABLE_KEYS", "SUPABASE_ANON_KEY"),
            Authorization: authorization,
        },
    }, unavailable);
    if (response.status === 401 || response.status === 403) throw unauthorized;
    if (response.status === 429) {
        throw new ApiError(
            429,
            "RATE_LIMITED",
            "Повторите запрос позже.",
            true,
        );
    }
    if (!response.ok) throw unavailable;
    const user = asObject(
        await response.json().catch(() => {
            throw unavailable;
        }),
    );
    if (
        typeof user?.id !== "string" || !uuidFormat.test(user.id) ||
        user.role !== "authenticated" || user.is_anonymous === true
    ) throw unauthorized;
    return user.id;
}

async function save(
    userId: string,
    input: CarInput,
    decoded: DecodedVin | null,
): Promise<object | null> {
    const key = apiKey("SUPABASE_SECRET_KEYS", "SUPABASE_SERVICE_ROLE_KEY");
    const headers = new Headers({
        apikey: key,
        "Content-Type": "application/json",
    });
    if (!key.startsWith("sb_secret_")) {
        headers.set("Authorization", "Bearer " + key);
    }
    const unavailable = new ApiError(
        503,
        "DATABASE_UNAVAILABLE",
        "База данных недоступна.",
        true,
    );
    const response = await supabaseRequest("/rest/v1/rpc/create_car_from_vin", {
        method: "POST",
        headers,
        body: JSON.stringify({
            p_user_id: userId,
            p_id: input.id,
            p_vin: input.vin,
            p_license_plate: input.license_plate,
            p_initial_mileage: input.initial_mileage,
            p_recorded_on: input.recorded_on,
            p_decoded: decoded,
        }),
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

export function vinServices(): VinServices {
    return { authenticate, decode: decodeVpic, save };
}
