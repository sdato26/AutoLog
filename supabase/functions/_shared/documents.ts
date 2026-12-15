import { ApiError, asObject, invalidInput, uuidFormat } from "./http.ts";
import { serverHeaders, supabaseRequest } from "./supabase.ts";

const databaseError = () => new ApiError(503, "DATABASE_UNAVAILABLE", "База данных недоступна.", true);
const storageError = () => new ApiError(503, "STORAGE_UNAVAILABLE", "Хранилище недоступно.", true);
const invalidPdf = () => new ApiError(415, "FILE_TYPE_UNSUPPORTED", "Выберите PDF-документ.");
const wrongSize = () => new ApiError(400, "FILE_SIZE_MISMATCH", "Размер файла отличается от заявленного.");

export async function removeStoredFiles(bucket: "car-documents" | "car-photos", paths: string[]) {
    const response = await supabaseRequest("/storage/v1/object/" + bucket, {
        method: "DELETE", headers: serverHeaders(), body: JSON.stringify({ prefixes: paths }),
    }, storageError());
    if (!response.ok) throw storageError();
    await response.body?.cancel();
}

export async function documentRpc(name: string, args: object): Promise<unknown> {
    const response = await supabaseRequest("/rest/v1/rpc/" + name, {
        method: "POST", headers: serverHeaders(), body: JSON.stringify(args),
    }, databaseError());
    if (response.status === 204) return null;
    const data = await response.json().catch(() => { throw databaseError(); });
    if (response.ok) return data;
    switch (asObject(data)?.message) {
        case "NOT_FOUND": throw new ApiError(404, "NOT_FOUND", "Документ не найден.");
        case "RESOURCE_DELETING": throw new ApiError(409, "RESOURCE_DELETING", "Идёт удаление.");
        case "STORAGE_UNAVAILABLE": throw storageError();
        default: throw databaseError();
    }
}

// Check PDF framing and the offset of the last cross-reference table or stream.
// No rendering, extraction or decompression of untrusted page content is needed.
export function checkPdf(bytes: Uint8Array) {
    const decoder = new TextDecoder("latin1");
    if (!/^%PDF-(?:1\.[0-7]|2\.0)[\r\n]/.test(decoder.decode(bytes.subarray(0, 12)))) throw invalidPdf();
    const end = /startxref\s+(\d+)\s+%%EOF\s*$/.exec(decoder.decode(bytes.subarray(-2048)));
    const offset = Number(end?.[1]);
    if (!Number.isSafeInteger(offset) || offset < 9 || offset >= bytes.length) throw invalidPdf();
    const xref = decoder.decode(bytes.subarray(offset, offset + 4096));
    if (/^xref\s+\d+\s+[1-9]\d*\s+\d{10}\s+\d{5}\s+[fn]\b/.test(xref)) return;
    const stream = />>\s*stream(?:\r\n|\n|\r)/.exec(xref);
    if (!stream) throw invalidPdf();
    const dict = xref.slice(0, stream.index);
    if (!/^\d+\s+\d+\s+obj\s*<</.test(dict) || !/\/Type\s*\/XRef\b/.test(dict)) throw invalidPdf();
}

async function storedPdf(path: string) {
    const res = await supabaseRequest("/storage/v1/object/authenticated/car-documents/" + path,
        { headers: serverHeaders() }, storageError());
    if (!res.ok) {
        const error = asObject(await res.json().catch(() => null));
        if (res.status === 404 || error?.error === "not_found" || error?.code === "NoSuchKey" ||
            error?.message === "Object not found") {
            throw new ApiError(409, "UPLOAD_INCOMPLETE", "Сначала загрузите файл.", true);
        }
        throw storageError();
    }
    if (res.headers.get("Content-Type")?.split(";")[0].trim() !== "application/pdf") {
        await res.body?.cancel();
        throw invalidPdf();
    }
    if (!res.body) throw storageError();
    return res.body;
}

async function verifyStoredPdf(path: string, size: number) {
    const reader = (await storedPdf(path)).getReader();
    const bytes = new Uint8Array(size);
    let offset = 0;
    try {
        while (true) {
            const chunk = await reader.read();
            if (chunk.done) break;
            if (offset + chunk.value.length > size) {
                await reader.cancel();
                throw wrongSize();
            }
            bytes.set(chunk.value, offset);
            offset += chunk.value.length;
        }
    } catch (error) {
        throw error instanceof ApiError ? error : storageError();
    } finally {
        reader.releaseLock();
    }
    if (offset !== size) throw wrongSize();
    checkPdf(bytes);
}

export function documentHandler(mode: "complete" | "delete" | "download") {
    return async (owner: string, body: Record<string, unknown>) => {
        if (Object.keys(body).length !== 1 || typeof body.document_id !== "string" || !uuidFormat.test(body.document_id)) {
            invalidInput("Укажите UUID в document_id.");
        }
        const id = body.document_id.toLowerCase();
        const step = (action: string) => documentRpc("document_step", {
            p_user_id: owner, p_document_id: id, p_action: action,
        });
        const result = await step(mode === "delete" ? "delete" : "inspect");
        const deleted = { document_id: id, deleted: true };
        if (result === null && mode === "delete") return deleted;
        const doc = asObject(result);
        if (!doc || doc.id !== id || typeof doc.car_id !== "string" || !uuidFormat.test(doc.car_id) ||
            doc.storage_path !== owner + "/" + doc.car_id + "/" + id + ".pdf") throw databaseError();
        const path = String(doc.storage_path);
        if (mode === "delete") {
            await removeStoredFiles("car-documents", [path]);
            await step("finish_delete");
            return deleted;
        }
        if (mode === "download") {
            if (doc.status !== "ready") throw new ApiError(409, "UPLOAD_INCOMPLETE", "Завершите загрузку.", true);
            return new Response(await storedPdf(path), { headers: {
                "Content-Type": "application/pdf", "Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff",
            } });
        }
        if (doc.status === "ready") return doc;
        if (doc.status !== "uploading" || typeof doc.size_bytes !== "number" ||
            !Number.isSafeInteger(doc.size_bytes) || doc.size_bytes < 1 || doc.size_bytes > 10485760) throw databaseError();
        await verifyStoredPdf(path, doc.size_bytes);
        return await step("complete");
    };
}
