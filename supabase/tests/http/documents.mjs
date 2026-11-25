import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { request as httpRequest } from "node:http";
import { request as httpsRequest } from "node:https";
import { withCars, localSettings } from "./fixtures.mjs";

function samplePdf() {
    let file = "%PDF-1.4\n";
    const objects = ["<< /Type /Catalog /Pages 2 0 R >>", "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 100 100] >>"];
    const offsets = objects.map((object, index) => {
        const offset = file.length;
        file += (index + 1) + " 0 obj\n" + object + "\nendobj\n";
        return offset;
    });
    const xref = file.length;
    return file + "xref\n0 4\n0000000000 65535 f \n" + offsets.map(n => String(n).padStart(10, "0") + " 00000 n \n").join("") +
        "trailer\n<< /Size 4 /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n";
}

// Keep the HTTP body open until deletion has completed, then deliver the remaining bytes.
async function finishUploadAfterDelete(url, auth, erase) {
    const send = url.protocol === "https:" ? httpsRequest : httpRequest;
    const req = send(url, { method: "POST", headers: { ...auth, "Content-Type": "application/pdf", "Content-Length": 131072 } });
    req.setTimeout(30000, () => req.destroy(new Error("Test upload timed out")));
    const response = new Promise((resolve, reject) => {
        req.on("response", res => { res.resume(); resolve(res.statusCode); });
        req.on("error", reject);
    });
    response.catch(() => {}); // A server may reject the stream before the second write.
    try {
        await new Promise((resolve, reject) => req.write(Buffer.alloc(65536), error => error ? reject(error) : resolve()));
        await erase();
        req.end(Buffer.alloc(65536));
        const status = await response;
        assert.ok(status >= 400, "An upload finishing after deletion must be rejected");
    } finally { req.destroy(); }
}

export async function checkDocuments(origin, publicKey, serverKey) {
    await withCars(origin, publicKey, serverKey, async ({ a, b, guest, admin, request, erase, readFile, bucket }) => {
        const pdf = samplePdf();
        const args = (size = pdf.length) => ({ id: randomUUID(), car_id: a.car,
            name: "Заказ-наряд", original_filename: "receipt.pdf", size_bytes: size });
        const begin = (body, auth = a.auth, status) =>
            request("POST", "/rest/v1/rpc/begin_document_upload", auth, body, status);
        const edge = (slug, id, auth = a.auth, status) =>
            request("POST", "/functions/v1/" + slug, auth, { document_id: id }, status);
        const download = (path, auth, status) =>
            request("GET", "/storage/v1/object/authenticated/car-documents/" + path, auth, undefined, status);
        const forbidden = [400, 401, 403, 404];
        const form = args(), reservation = await begin(form);
        const path = a.user + "/" + a.car + "/" + form.id + ".pdf";
        assert.equal(reservation.storage_path, path);
        assert.equal(reservation.document.status, "uploading");
        assert.deepEqual(await begin(form), reservation);
        assert.equal((await begin({ ...form, name: "Иное имя" }, a.auth, [409])).message, "IDEMPOTENCY_CONFLICT");
        await begin(args(10485761), a.auth, [413]);
        await begin(args(), b.auth, [404]);
        await begin(args(), guest, forbidden);
        await edge("complete-document-upload", form.id, guest, [401]);
        await edge("complete-document-upload", form.id, b.auth, [404]);
        assert.equal((await edge("complete-document-upload", form.id, a.auth, [409])).error.code, "UPLOAD_INCOMPLETE");
        await request("POST", "/storage/v1/object/upload/sign/car-documents/" + path, a.auth, {}, forbidden);
        await request("POST", bucket + "/" + path, b.auth, pdf, forbidden);
        await request("POST", bucket + "/" + path, { ...a.auth, "Content-Type": "text/plain" }, pdf, [400, 415]);
        await request("POST", bucket + "/" + path, a.auth, pdf, [200, 201]);
        await download(path, a.auth, forbidden);
        await edge("download-document", form.id, a.auth, [409]);
        assert.equal((await edge("complete-document-upload", form.id)).data.status, "ready");
        assert.equal((await edge("complete-document-upload", form.id)).data.id, form.id);
        await download(path, a.auth, forbidden);
        const opened = await fetch(origin + "/functions/v1/download-document", {
            method: "POST", headers: { ...a.auth, "Content-Type": "application/json" }, body: JSON.stringify({ document_id: form.id }),
        });
        assert.equal(opened.status, 200);
        assert.equal(opened.headers.get("content-type")?.split(";")[0], "application/pdf");
        assert.match(opened.headers.get("cache-control") ?? "", /no-store/);
        assert.equal(await opened.text(), pdf);
        await edge("download-document", form.id, b.auth, [404]);
        await edge("download-document", form.id, guest, [401]);
        await request("POST", "/storage/v1/object/sign/car-documents/" + path, a.auth, { expiresIn: 60 }, forbidden);
        await download(path, b.auth, forbidden);
        await download(path, guest, forbidden);
        await request("POST", bucket + "/" + path, { ...a.auth, "x-upsert": "true" }, pdf, forbidden);
        await edge("delete-document", form.id, b.auth, [404]);
        for (let i=0; i<2; i++) assert.deepEqual((await edge("delete-document", form.id)).data,
            { document_id: form.id, deleted: true });
        await download(path, a.auth, forbidden);
        await edge("download-document", form.id, a.auth, [404]);
        const remaining = await request("POST", "/storage/v1/object/list/car-documents", admin, {
            prefix: a.user + "/" + a.car + "/", limit: 100,
        });
        assert.ok(remaining.every(file => file.name !== form.id + ".pdf"), "Storage still lists the deleted object");
        await begin(form, a.auth, [409]);

        for (const [contents, declared, http, code] of [
            ["plain text", 10, 415, "FILE_TYPE_UNSUPPORTED"],
            [pdf, pdf.length + 1, 400, "FILE_SIZE_MISMATCH"],
        ]) {
            const invalid = args(declared), slot = await begin(invalid);
            await request("POST", bucket + "/" + slot.storage_path, a.auth, contents, [200, 201]);
            assert.equal((await edge("complete-document-upload", invalid.id, a.auth, [http])).error.code, code);
            await download(slot.storage_path, a.auth, forbidden);
            await edge("delete-document", invalid.id);
        }
        for (const wholeCar of [false, true]) {
            const interrupted = args(131072), slot = await begin(interrupted);
            await finishUploadAfterDelete(new URL(bucket + "/" + slot.storage_path, origin), a.auth, () =>
                wholeCar ? erase(a.auth, a.car) : edge("delete-document", interrupted.id));
            const missing = await readFile(slot.storage_path, [400, 404]);
            assert.match(JSON.stringify(missing), /not found|NoSuchKey/i);
        }
    });
    console.log("Documents: reserve, upload, verify, download, delete, replay, access and in-flight cancellation passed");
}
if (import.meta.main) {
    const local = localSettings();
    await checkDocuments(local.API_URL, local.PUBLISHABLE_KEY, local.SECRET_KEY);
}
