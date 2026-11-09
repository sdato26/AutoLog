export class ApiError extends Error {
    constructor(
        readonly status: number,
        readonly code: string,
        message: string,
        readonly retryable = false,
    ) {
        super(message);
    }
}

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
    decode(vin: string): Promise<DecodedVin>;
    save(
        userId: string,
        input: CarInput,
        decoded: DecodedVin | null,
    ): Promise<object | null>;
}

export function asObject(value: unknown): Record<string, unknown> | null {
    return value !== null && typeof value === "object" && !Array.isArray(value)
        ? value as Record<string, unknown>
        : null;
}

export const uuidFormat =
    /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function invalidInput(message: string): never {
    throw new ApiError(400, "VALIDATION_ERROR", message);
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
    return async (request: Request): Promise<Response> => {
        const headers = { "Cache-Control": "no-store" };
        try {
            if (request.method !== "POST") {
                return Response.json({
                    error: {
                        code: "METHOD_NOT_ALLOWED",
                        message: "Используйте POST.",
                        retryable: false,
                    },
                }, { status: 405, headers: { ...headers, Allow: "POST" } });
            }
            const userId = await services.authenticate(request);
            const body = asObject(await request.json().catch(() => null));
            if (!body) invalidInput("Ожидается объект JSON.");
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
                return Response.json({ data: await services.decode(vin) }, {
                    headers,
                });
            }
            const input = carInput(body, vin);
            const existing = await services.save(userId, input, null);
            const data = existing ??
                await services.save(userId, input, await services.decode(vin));
            if (!data) {
                throw new ApiError(
                    503,
                    "DATABASE_UNAVAILABLE",
                    "Не удалось сохранить автомобиль.",
                    true,
                );
            }
            return Response.json({ data }, { headers });
        } catch (error) {
            const problem = error instanceof ApiError ? error : new ApiError(
                500,
                "INTERNAL_ERROR",
                "Не удалось выполнить запрос.",
            );
            return Response.json({
                error: {
                    code: problem.code,
                    message: problem.message,
                    retryable: problem.retryable,
                },
            }, { status: problem.status, headers });
        }
    };
}
