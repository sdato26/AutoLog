import { doesNotThrow, throws } from "node:assert/strict";
import { checkPdf } from "./documents.ts";

const encode = (text: string) => new TextEncoder().encode(text);
const header = "%PDF-1.7\n";

Deno.test("PDF framing checks traditional tables and cross-reference streams", () => {
    for (const xref of [
        "xref\n0 1\n0000000000 65535 f \ntrailer\n<< /Size 1 >>",
        "2 0 obj\n<< /Type /XRef /Size 3 /W [1 2 1] /Length 4 >>\nstream\n1234\nendstream\nendobj",
    ]) {
        doesNotThrow(() => checkPdf(encode(header + xref + "\nstartxref\n9\n%%EOF\n")));
    }
});

Deno.test("PDF validation rejects a renamed file, a missing trailer and an invalid cross-reference offset", () => {
    for (const data of ["hello.pdf", "%PDF-1.4\n%%EOF", header + "some text\nstartxref\n9\n%%EOF",
        header + "xref\n0 1\nstartxref\n9999999\n%%EOF", header + "xref\n0 1\nstartxref\n9\n%%EOF"]) {
        throws(() => checkPdf(encode(data)), { code: "FILE_TYPE_UNSUPPORTED" });
    }
});
