import { ApiError, asObject, invalidInput, uuidFormat } from "./http.ts";
import { serverHeaders, supabaseRequest } from "./supabase.ts";

const databaseError = () =>
    new ApiError(503, "DATABASE_UNAVAILABLE", "База данных недоступна.", true);
const storageError = () =>
    new ApiError(503, "STORAGE_UNAVAILABLE", "Хранилище недоступно.", true);
const missing = () => new ApiError(404, "NOT_FOUND", "Фото не найдено.");
const invalid = () =>
    new ApiError(415, "FILE_TYPE_UNSUPPORTED", "Выберите JPEG для обложки.");
const maxSize = 5 * 1024 * 1024;

type Photo = { car_id: string; updated_at: string };
export function coverPath(owner: string, carId: string) {
    return owner + "/" + carId + "/cover.jpg";
}

async function lookup(owner: string, carId: string | null): Promise<Photo[]> {
    const response = await supabaseRequest("/rest/v1/rpc/get_car_photos", {
        method: "POST",
        headers: serverHeaders(),
        body: JSON.stringify({ p_user_id: owner, p_car_id: carId }),
    }, databaseError());
    const rows = await response.json().catch(() => null);
    if (!response.ok || !Array.isArray(rows)) throw databaseError();
    return rows.map((row) => {
        const item = asObject(row);
        if (
            typeof item?.car_id !== "string" || !uuidFormat.test(item.car_id) ||
            typeof item.updated_at !== "string" ||
            !Number.isFinite(Date.parse(item.updated_at))
        ) {
            throw databaseError();
        }
        return { car_id: item.car_id, updated_at: item.updated_at };
    });
}

async function download(path: string, version: string) {
    return await supabaseRequest(
        "/storage/v1/object/authenticated/car-photos/" + path + "?v=" +
            encodeURIComponent(version),
        { headers: serverHeaders() },
        storageError(),
    );
}

// Check the JPEG frame and dimensions without decompressing user input in the worker.
function checkFrame(bytes: Uint8Array) {
    if (
        bytes.length < 16 || bytes[0] !== 0xff || bytes[1] !== 0xd8 ||
        bytes.at(-2) !== 0xff || bytes.at(-1) !== 0xd9
    ) throw invalid();
    const length = (i: number) => bytes[i] * 256 + bytes[i + 1];
    let frame = false;
    for (let i = 2; i < bytes.length - 4;) {
        if (bytes[i++] !== 0xff) throw invalid();
        while (bytes[i] === 0xff) i++;
        const marker = bytes[i++];
        const size = length(i);
        if (size < 2 || i + size >= bytes.length - 2) throw invalid();
        if (marker === 0xc0 || marker === 0xc2) {
            const height = length(i + 3), width = length(i + 5);
            if (
                size < 11 || !height || !width || height > 4096 || width > 4096
            ) throw invalid();
            frame = true;
        }
        if (marker === 0xda) {
            if (!frame || size < 8) throw invalid();
            return;
        }
        i += size;
    }
    throw invalid();
}

async function jpeg(response: Response) {
    if (!response.ok) {
        const problem = asObject(await response.json().catch(() => null));
        if (
            response.status === 404 || problem?.code === "NoSuchKey" ||
            problem?.message === "Object not found"
        ) throw missing();
        throw storageError();
    }
    if (!response.body) throw storageError();
    if (
        response.headers.get("content-type")?.split(";")[0].trim() !==
            "image/jpeg"
    ) {
        await response.body.cancel();
        throw invalid();
    }
    const chunks: Uint8Array[] = [];
    let size = 0;
    try {
        for await (const chunk of response.body) {
            size += chunk.length;
            if (size > maxSize) {
                throw new ApiError(413, "FILE_TOO_LARGE", "Максимум 5 МиБ.");
            }
            chunks.push(chunk);
        }
    } catch (e) {
        throw e instanceof ApiError ? e : storageError();
    }
    const bytes = new Uint8Array(size);
    let offset = 0;
    for (const chunk of chunks) {
        bytes.set(chunk, offset);
        offset += chunk.length;
    }
    checkFrame(bytes);
    return new Response(bytes, {
        headers: {
            "Content-Type": "image/jpeg",
            "Cache-Control": "private, no-store",
            "X-Content-Type-Options": "nosniff",
        },
    });
}

export async function carPhoto(
    owner: string,
    body: Record<string, unknown>,
    find = lookup,
    read = download,
) {
    const fields = Object.keys(body).length;
    if (body.action === "list" && fields === 1) return await find(owner, null);
    if (
        body.action !== "download" || fields !== 2 ||
        typeof body.car_id !== "string" || !uuidFormat.test(body.car_id)
    ) {
        invalidInput("Укажите list или download с UUID автомобиля.");
    }
    const car = body.car_id.toLowerCase();
    const [photo] = await find(owner, car);
    if (!photo || photo.car_id !== car) throw missing();
    return await jpeg(await read(coverPath(owner, car), photo.updated_at));
}
