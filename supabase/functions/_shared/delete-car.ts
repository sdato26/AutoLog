import { ApiError, asObject, invalidInput, uuidFormat } from "./http.ts";
import { serverHeaders, supabaseRequest } from "./supabase.ts";

import { documentRpc, removeStoredFiles } from "./documents.ts";
import { coverPath } from "./car-photo.ts";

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

export async function cleanBatch(
    paths: string[], owner: string, carId: string,
    remove = removeStoredFiles, acknowledge = documentRpc,
) {
    const cover = coverPath(owner, carId);
    if (paths.includes(cover)) await remove("car-photos", [cover]);
    // Include orphaned files in the document bucket, even a coincidentally identical key.
    await remove("car-documents", paths);
    await acknowledge("ack_car_document_cleanup", { p_user_id: owner, p_car_id: carId, p_paths: paths });
}

export async function deleteCar(
    owner: string,
    body: Record<string, unknown>,
    advance = nextBatch,
    remove = cleanBatch,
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
        await remove(paths, owner, carId);
    }
    throw new ApiError(503, "DELETION_IN_PROGRESS", "Повторите запрос, чтобы закончить удаление.", true);
}
