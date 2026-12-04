import { ApiError, asObject, uuidFormat } from "./http.ts";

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

export async function supabaseRequest(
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

export async function authenticate(request: Request): Promise<string> {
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

export function userHeaders(request: Request): Headers {
    const authorization = request.headers.get("Authorization");
    if (!authorization) throw new ApiError(401, "UNAUTHORIZED", "Войдите в аккаунт.");
    return new Headers({
        apikey: apiKey("SUPABASE_PUBLISHABLE_KEYS", "SUPABASE_ANON_KEY"),
        Authorization: authorization,
        "Content-Type": "application/json",
    });
}

export function serverHeaders(): Headers {
    const key = apiKey("SUPABASE_SECRET_KEYS", "SUPABASE_SERVICE_ROLE_KEY");
    const headers = new Headers({
        apikey: key,
        "Content-Type": "application/json",
    });
    if (!key.startsWith("sb_secret_")) {
        headers.set("Authorization", "Bearer " + key);
    }
    return headers;
}
