import { deepEqual, equal, rejects } from "node:assert/strict";
import { ApiError } from "./http.ts";
import { deleteCar } from "./delete-car.ts";

const owner = "00000000-0000-0000-0000-000000000001";
const car = "10000000-0000-0000-0000-000000000001";
const input = { car_id: car };

Deno.test("delete-car rejects client-supplied object paths and user IDs", async () => {
    for (const body of [{ ...input, path: "another/file" }, { ...input, user_id: owner }, { car_id: "bad" }]) {
        await rejects(deleteCar(owner, body), { code: "VALIDATION_ERROR" });
    }
});

Deno.test("delete-car resumes after a failed Storage batch and checks the folder again", async () => {
    let remaining = ["first.pdf", "second.pdf"];
    let failOnce = true;
    const advance = (userId: string, carId: string) => {
        equal(userId, owner);
        equal(carId, car);
        return Promise.resolve(remaining.slice(0, 1));
    };
    const remove = (paths: string[]) => {
        if (failOnce) {
            failOnce = false;
            throw new ApiError(503, "STORAGE_UNAVAILABLE", "Storage", true);
        }
        remaining = remaining.filter((path) => !paths.includes(path));
        return Promise.resolve();
    };
    await rejects(deleteCar(owner, input, advance, remove), { code: "STORAGE_UNAVAILABLE", retryable: true });
    deepEqual(remaining, ["first.pdf", "second.pdf"]);
    deepEqual(await deleteCar(owner, input, advance, remove), { car_id: car, deleted: true });
    deepEqual(remaining, []);
});

Deno.test("delete-car returns a retryable error if Storage keeps returning the same object", async () => {
    let removals = 0;
    await rejects(deleteCar(owner, input, () => Promise.resolve(["remaining.pdf"]), () => {
        removals++;
        return Promise.resolve();
    }), { code: "DELETION_IN_PROGRESS", retryable: true });
    equal(removals, 5);
});
