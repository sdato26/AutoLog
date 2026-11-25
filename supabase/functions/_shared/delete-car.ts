import { ApiError, asObject, invalidInput, uuidFormat } from "./http.ts";
import { serverHeaders, supabaseRequest } from "./supabase.ts";

const storageFailure = () =>
    new ApiError(503, "STORAGE_UNAVAILABLE", "Повторите удаление автомобиля.", true);

async function nextBatch(owner: string, carId: string): Promise<string[]> {
    const failure = new ApiError(503, "DATABASE_UNAVAILABLE", "База данных недоступна.", true);
    const response = await supabaseRequest("/rest/v1/rpc/advance_car_deletion", {
        method: "POST",
        headers: serverHeaders(),
        body: JSON.stringify({ p_user_id: owner, p_car_id: carId }),
    }, failure);
    const data: unknown = await response.json().catch(() => null);
    if (!response.ok) {
        if (response.status === 404 && asObject(data)?.code === "PT404") {
            throw new ApiError(404, "NOT_FOUND", "Автомобиль не найден.");
        }
        throw failure;
    }
    const prefix = owner + "/" + carId + "/";
    if (!Array.isArray(data) || data.some((path) => typeof path !== "string" || !path.startsWith(prefix))) {
        throw failure;
    }
    return data;
}

async function removeFiles(paths: string[]): Promise<void> {
    const failure = storageFailure();
    const response = await supabaseRequest("/storage/v1/object/car-documents", {
        method: "DELETE",
        headers: serverHeaders(),
        body: JSON.stringify({ prefixes: paths }),
    }, failure);
    // The next DB call sees which files actually remain, including after a partial removal.
    if (!response.ok) throw failure;
    await response.body?.cancel();
}

export async function deleteCar(
    owner: string,
    body: Record<string, unknown>,
    advance = nextBatch,
    remove = removeFiles,
) {
    if (Object.keys(body).length !== 1 || typeof body.car_id !== "string" || !uuidFormat.test(body.car_id)) {
        invalidInput("Укажите только UUID автомобиля в car_id.");
    }
    const carId = body.car_id.toLowerCase();
    // Bound one invocation. A retry resumes from Storage's current contents.
    for (let batch = 0; batch <= 5; batch++) {
        const paths = await advance(owner, carId);
        if (paths.length === 0) return { car_id: carId, deleted: true };
        if (batch === 5) break;
        await remove(paths);
    }
    throw new ApiError(503, "DELETION_IN_PROGRESS", "Повторите запрос, чтобы закончить удаление.", true);
}
