import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { persistEvidence } from "./storage_transaction.ts";

Deno.test("successful upload and metadata persist without cleanup", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => { calls.push("upload"); return true; },
    insertMetadata: async () => { calls.push("insert"); return true; },
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "uploaded" });
  assertEquals(calls, ["upload", "insert"]);
});

Deno.test("upload failure prevents metadata insert", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => { calls.push("upload"); return false; },
    insertMetadata: async () => { calls.push("insert"); return true; },
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "upload_failed" });
  assertEquals(calls, ["upload"]);
});

Deno.test("metadata failure removes uploaded object", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => true,
    insertMetadata: async () => false,
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "metadata_failed", cleanup_failed: false });
  assertEquals(calls, ["remove"]);
});

Deno.test("metadata exception still attempts object cleanup", async () => {
  let removed = false;
  const result = await persistEvidence({
    upload: async () => true,
    insertMetadata: async () => { throw new Error("db unavailable"); },
    removeUploadedObject: async () => { removed = true; },
  });
  assertEquals(result, { status: "metadata_failed", cleanup_failed: false });
  assertEquals(removed, true);
});

Deno.test("cleanup failure is surfaced for reconciliation", async () => {
  const result = await persistEvidence({
    upload: async () => true,
    insertMetadata: async () => false,
    removeUploadedObject: async () => { throw new Error("storage unavailable"); },
  });
  assertEquals(result, { status: "metadata_failed", cleanup_failed: true });
});

Deno.test("upload exception is handled as upload failure", async () => {
  const result = await persistEvidence({
    upload: async () => { throw new Error("storage unavailable"); },
    insertMetadata: async () => true,
    removeUploadedObject: async () => {},
  });
  assertEquals(result, { status: "upload_failed" });
});
