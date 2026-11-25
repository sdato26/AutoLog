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

export function asObject(value: unknown): Record<string, unknown> | null {
    return value !== null && typeof value === "object" && !Array.isArray(value)
        ? value as Record<string, unknown>
        : null;
}

export const uuidFormat =
    /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function invalidInput(message: string): never {
    throw new ApiError(400, "VALIDATION_ERROR", message);
}

export function authenticatedPost(
    authenticate: (request: Request) => Promise<string>,
    run: (userId: string, body: Record<string, unknown>) => Promise<unknown>,
) {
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
            const userId = await authenticate(request);
            const body = asObject(await request.json().catch(() => null));
            if (!body) invalidInput("Ожидается объект JSON.");
            const data = await run(userId, body);
            if (data instanceof Response) return data;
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
