import { ApiError, asObject, authenticatedPost, invalidInput, uuidFormat } from "../_shared/http.ts";
import { authenticate, supabaseRequest, userHeaders } from "../_shared/supabase.ts";

const failed = new ApiError(503, "EXPORT_UNAVAILABLE", "Не удалось сформировать выгрузку. Повторите позже.", true);
const isoDate = /^\d{4}-\d{2}-\d{2}$/;

function date(value: unknown): string | null {
    if (value === undefined || value === null) return null;
    if (typeof value !== "string" || !isoDate.test(value)) invalidInput("Укажите дату в формате ГГГГ-ММ-ДД.");
    return value;
}

Deno.serve((request: Request) =>
    authenticatedPost(authenticate, async (_userId, body) => {
        const carId = body.car_id;
        if (typeof carId !== "string" || !uuidFormat.test(carId)) invalidInput("Укажите идентификатор машины.");
        const dateFrom = date(body.date_from);
        const dateTo = date(body.date_to);
        const result = await supabaseRequest("/rest/v1/rpc/export_car_history", {
            method: "POST",
            headers: userHeaders(request),
            body: JSON.stringify({ car_id: carId, date_from: dateFrom, date_to: dateTo }),
        }, failed);
        const value: unknown = await result.json().catch(() => { throw failed; });
        if (!result.ok) {
            const code = asObject(value)?.code;
            if (code === "PT400" || code === "22007" || code === "22008") {
                invalidInput("Проверьте даты периода.");
            }
            if (result.status === 401 || code === "PT401") {
                throw new ApiError(401, "UNAUTHORIZED", "Войдите в аккаунт.");
            }
            if (code === "PT404") throw new ApiError(404, "NOT_FOUND", "Машина недоступна.");
            if (code === "PT413") throw new ApiError(413, "EXPORT_TOO_LARGE", "Выберите более короткий период.");
            throw failed;
        }
        if (typeof value !== "string") throw failed;
        return new Response(value, { headers: {
            "Content-Type": "text/csv; charset=utf-8",
            "Content-Disposition": 'attachment; filename="autolog-history.csv"',
            "Cache-Control": "no-store",
            "X-Content-Type-Options": "nosniff",
        } });
    })(request)
);
