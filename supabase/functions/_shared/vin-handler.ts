import {
    ApiError,
    authenticatedPost,
    invalidInput,
    uuidFormat,
} from "./http.ts";

export interface DecodedVin {
    vin: string;
    brand: string;
    model: string;
    year: number;
    specifications: {
        body_type: string | null;
        fuel_type: string | null;
        engine_displacement_l: number | null;
        transmission: string | null;
    };
    provider: string;
}

interface Registration {
    id: string;
    license_plate: string | null;
    initial_mileage: number;
    recorded_on: string;
}

export interface CarInput extends Registration {
    vin: string;
}

export interface ManualCarInput extends Registration {
    mode: "manual";
    vin: string | null;
    brand: string;
    model: string;
    year: number;
}

export interface VinServices {
    authenticate(request: Request): Promise<string>;
    decode(userId: string, vin: string): Promise<DecodedVin>;
    save(
        userId: string,
        input: CarInput | ManualCarInput,
        decoded: DecodedVin | null,
    ): Promise<object | null>;
}

function normalizeVin(input: unknown): string {
    const vin = typeof input === "string" ? input.trim() : "";
    if (!/^[A-HJ-NPR-Z0-9]{17}$/i.test(vin)) {
        throw new ApiError(
            400,
            "VIN_INVALID",
            "Введите VIN из 17 допустимых символов.",
        );
    }
    return vin.toUpperCase();
}

function registration(body: Record<string, unknown>): Registration {
    const { id, license_plate, initial_mileage, recorded_on } = body;
    if (typeof id !== "string" || !uuidFormat.test(id)) {
        invalidInput("Укажите UUID автомобиля.");
    }
    if (
        typeof initial_mileage !== "number" ||
        !Number.isInteger(initial_mileage) ||
        initial_mileage < 0 || initial_mileage > 2147483647
    ) invalidInput("Пробег должен быть целым числом от 0 до 2147483647.");
    if (
        typeof recorded_on !== "string" ||
        !/^\d{4}-\d{2}-\d{2}$/.test(recorded_on) ||
        recorded_on.startsWith("0000-")
    ) invalidInput("Укажите дату в формате YYYY-MM-DD.");
    const date = new Date(recorded_on + "T00:00:00Z");
    if (
        !Number.isFinite(date.getTime()) ||
        date.toISOString().slice(0, 10) !== recorded_on
    ) {
        invalidInput("Укажите существующую дату.");
    }
    if (license_plate != null && typeof license_plate !== "string") {
        invalidInput("Госномер должен быть строкой или null.");
    }
    const plate = license_plate?.trim() || null;
    if (plate && ([...plate].length > 32 || /\p{Cc}/u.test(plate))) {
        invalidInput("Укажите госномер до 32 символов в одну строку.");
    }

    return {
        id: id.toLowerCase(),
        license_plate: plate,
        initial_mileage,
        recorded_on,
    };
}

function carName(value: unknown): string {
    const text = typeof value === "string" ? value.trim() : "";
    if (!text || [...text].length > 120 || /\p{Cc}/u.test(text)) {
        invalidInput(
            "Укажите марку и модель от 1 до 120 символов в одну строку.",
        );
    }
    return text;
}

function manualInput(body: Record<string, unknown>): ManualCarInput {
    const { vin, brand, model, year } = body;
    const maxYear = Math.min(2100, new Date().getUTCFullYear() + 1);
    if (
        typeof year !== "number" || !Number.isInteger(year) ||
        year < 1980 || year > maxYear
    ) invalidInput(`Укажите год от 1980 до ${maxYear}.`);
    return {
        ...registration(body),
        mode: "manual",
        vin: vin == null || (typeof vin === "string" && !vin.trim())
            ? null
            : normalizeVin(vin),
        brand: carName(brand),
        model: carName(model),
        year,
    };
}

const createFields = [
    "id",
    "vin",
    "license_plate",
    "initial_mileage",
    "recorded_on",
];
const manualFields = [...createFields, "mode", "brand", "model", "year"];

export function vinHandler(mode: "decode" | "create", services: VinServices) {
    return authenticatedPost(services.authenticate, async (userId, body) => {
        const manual = mode === "create" && body.mode === "manual";
        const keys = mode === "decode"
            ? ["vin"]
            : manual
            ? manualFields
            : createFields;
        if (Object.keys(body).some((key) => !keys.includes(key))) {
            invalidInput("В запросе есть неподдерживаемые поля.");
        }
        if (mode === "decode") {
            return await services.decode(userId, normalizeVin(body.vin));
        }
        let data: object | null;
        if (manual) {
            // A user must explicitly confirm manual entry. Never infer it from a failed decode.
            data = await services.save(userId, manualInput(body), null);
        } else {
            const vin = normalizeVin(body.vin);
            const input = { ...registration(body), vin };
            data = await services.save(userId, input, null) ??
                await services.save(
                    userId,
                    input,
                    await services.decode(userId, vin),
                );
        }
        if (!data) {
            throw new ApiError(
                503,
                "DATABASE_UNAVAILABLE",
                "Не удалось сохранить автомобиль.",
                true,
            );
        }
        return data;
    });
}
