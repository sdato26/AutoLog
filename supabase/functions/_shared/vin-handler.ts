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

export interface CarInput {
    id: string;
    vin: string;
    license_plate: string | null;
    initial_mileage: number;
    recorded_on: string;
}

export interface VinServices {
    authenticate(request: Request): Promise<string>;
    decode(userId: string, vin: string): Promise<DecodedVin>;
    save(
        userId: string,
        input: CarInput,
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

function carInput(body: Record<string, unknown>, vin: string): CarInput {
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
    if (plate && [...plate].length > 32) {
        invalidInput("Госномер длиннее 32 символов.");
    }

    return {
        id: id.toLowerCase(),
        vin,
        license_plate: plate,
        initial_mileage,
        recorded_on,
    };
}

export function vinHandler(mode: "decode" | "create", services: VinServices) {
    return authenticatedPost(services.authenticate, async (userId, body) => {
        const keys = mode === "decode" ? ["vin"] : [
            "id",
            "vin",
            "license_plate",
            "initial_mileage",
            "recorded_on",
        ];
        if (Object.keys(body).some((key) => !keys.includes(key))) {
            invalidInput("В запросе есть неподдерживаемые поля.");
        }
        const vin = normalizeVin(body.vin);
        if (mode === "decode") {
            return await services.decode(userId, vin);
        }
        const input = carInput(body, vin);
        const existing = await services.save(userId, input, null);
        const data = existing ??
            await services.save(
                userId,
                input,
                await services.decode(userId, vin),
            );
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
