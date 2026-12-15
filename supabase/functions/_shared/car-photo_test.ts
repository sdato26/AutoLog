import { deepEqual, equal, rejects } from "node:assert/strict";
import { carPhoto, coverPath } from "./car-photo.ts";
import { cleanBatch, deleteCar } from "./delete-car.ts";
import { ApiError, authenticatedPost } from "./http.ts";
import { sampleJpeg } from "../../tests/http/photo-fixture.mjs";

const owner = "10000000-0000-0000-0000-000000000001";
const car = "20abcdef-0000-0000-0000-000000000001";
const photo = { car_id: car, updated_at: "2026-12-15T12:00:00Z" };
const input = { action: "download", car_id: car.toUpperCase() };
const path = owner + "/" + car + "/cover.jpg";
const fail = (): never => {
    throw new Error("Unexpected access");
};
const found = () => Promise.resolve([photo]);
const response = (bytes: Uint8Array, mime = "image/jpeg") => () =>
    Promise.resolve(
        new Response(bytes.slice(), { headers: { "Content-Type": mime } }),
    );

Deno.test("car-photo authenticates before reading and rejects paths or owner overrides", async () => {
    const guest = authenticatedPost(
        () => Promise.reject(new ApiError(401, "UNAUTHORIZED", "Auth")),
        fail,
    );
    equal(
        (await guest(
            new Request("http://test", {
                method: "POST",
                body: JSON.stringify(input),
            }),
        )).status,
        401,
    );
    for (
        const body of [
            {},
            { ...input, user_id: owner },
            { ...input, car_id: "bad" },
            { ...input, path },
            { action: "list", car_id: car },
            { action: "sign" },
        ]
    ) {
        await rejects(carPhoto(owner, body, fail, fail), {
            code: "VALIDATION_ERROR",
        });
    }
});

Deno.test("car-photo lists only metadata and downloads the current owner's exact key", async () => {
    deepEqual(
        await carPhoto(owner, { action: "list" }, (id, filter) => {
            equal(id, owner);
            equal(filter, null);
            return found();
        }, fail),
        [photo],
    );
    const jpg = sampleJpeg();
    const result = await carPhoto(owner, input, (id, filter) => {
        equal(id, owner);
        equal(filter, car);
        return found();
    }, (key, version) => {
        equal(key, path);
        equal(version, photo.updated_at);
        return response(jpg)();
    });
    if (!(result instanceof Response)) throw Error("Expected JPEG");
    equal(result.headers.get("cache-control"), "private, no-store");
    equal(result.headers.get("content-type"), "image/jpeg");
    equal(result.headers.get("x-content-type-options"), "nosniff");
    deepEqual(new Uint8Array(await result.arrayBuffer()), jpg);
});

Deno.test("two cars of one owner keep distinct photos even at the same timestamp", async () => {
    const second = "20abcdef-0000-0000-0000-000000000002";
    const photos = [photo, { ...photo, car_id: second }];
    const files = new Map([
        [path, sampleJpeg(1)],
        [owner + "/" + second + "/cover.jpg", sampleJpeg(2)],
    ]);
    const serve = authenticatedPost(
        () => Promise.resolve(owner),
        (id, body) =>
            carPhoto(id, body, (user, filter) => {
                equal(user, owner);
                return Promise.resolve(
                    photos.filter((p) => !filter || p.car_id === filter),
                );
            }, (key) => response(files.get(key) ?? fail())()),
    );
    const request = (body: object) =>
        serve(
            new Request("http://test", {
                method: "POST",
                body: JSON.stringify(body),
            }),
        );
    deepEqual(await (await request({ action: "list" })).json(), {
        data: photos,
    });
    for (const [index, item] of photos.entries()) {
        const result = await request({
            action: "download",
            car_id: item.car_id,
        });
        equal(result.status, 200);
        deepEqual(
            new Uint8Array(await result.arrayBuffer()),
            sampleJpeg(index + 1),
        );
    }
});

Deno.test("car-photo does not fetch unknown, deleted or other cars from Storage", async () => {
    for (const rows of [[], [{ ...photo, car_id: owner }]]) {
        await rejects(
            carPhoto(owner, input, () => Promise.resolve(rows), fail),
            { code: "NOT_FOUND" },
        );
    }
    await rejects(
        carPhoto(
            owner,
            input,
            found,
            () => Promise.resolve(new Response(null, { status: 404 })),
        ),
        { code: "NOT_FOUND" },
    );
});

Deno.test("car-photo rejects false MIME, malformed frames, oversized dimensions and payloads", async () => {
    const jpg = sampleJpeg();
    const huge = jpg.slice();
    huge[76] = 100;
    for (
        const read of [
            response(jpg, "text/html"),
            response(jpg.slice(0, -2)),
            response(huge),
            response(new TextEncoder().encode("not an image")),
            response(jpg.slice(1)),
        ]
    ) {
        await rejects(carPhoto(owner, input, found, read), {
            code: "FILE_TYPE_UNSUPPORTED",
        });
    }
    await rejects(
        carPhoto(owner, input, found, response(new Uint8Array(5242881))),
        { code: "FILE_TOO_LARGE" },
    );
});

Deno.test("delete-car retries photo cleanup via Storage before confirming deletion", async () => {
    const document = owner + "/" + car + "/receipt.pdf";
    const pending = [path, document];
    const calls: string[] = [];
    let blocked = true;
    const clean = (files: string[]) =>
        cleanBatch(files, owner, car, (bucket, keys) => {
            calls.push(bucket);
            if (bucket === "car-photos") {
                deepEqual(keys, [coverPath(owner, car)]);
                if (blocked) {
                    throw new ApiError(
                        503,
                        "STORAGE_UNAVAILABLE",
                        "Retry",
                        true,
                    );
                }
            }
            return Promise.resolve();
        }, () => {
            pending.length = 0;
            return Promise.resolve(null);
        });
    const run = () =>
        deleteCar(
            owner,
            { car_id: car },
            () => Promise.resolve(pending.slice()),
            clean,
        );
    await rejects(run(), { code: "STORAGE_UNAVAILABLE", retryable: true });
    blocked = false;
    deepEqual(await run(), { car_id: car, deleted: true });
    deepEqual(calls, ["car-photos", "car-photos", "car-documents"]);
});
