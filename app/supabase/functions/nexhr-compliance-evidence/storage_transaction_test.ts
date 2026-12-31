import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { persistEvidence } from "./storage_transaction.ts";

Deno.test("successful upload and metadata persist without lookup or cleanup", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => { calls.push("upload"); return true; },
    insertMetadata: async () => { calls.push("insert"); return true; },
    metadataExists: async () => { calls.push("lookup"); return true; },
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
    metadataExists: async () => { calls.push("lookup"); return false; },
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "upload_failed" });
  assertEquals(calls, ["upload"]);
});

Deno.test("metadata failure with confirmed absent row removes uploaded object", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => true,
    insertMetadata: async () => false,
    metadataExists: async () => { calls.push("lookup"); return false; },
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "metadata_failed", cleanup_failed: false });
  assertEquals(calls, ["lookup", "remove"]);
});

Deno.test("ambiguous metadata insert with committed row preserves object", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => true,
    insertMetadata: async () => { throw new Error("connection lost after commit"); },
    metadataExists: async () => { calls.push("lookup"); return true; },
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "uploaded" });
  assertEquals(calls, ["lookup"]);
});

Deno.test("metadata lookup failure preserves object and reports uncertain state", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => true,
    insertMetadata: async () => false,
    metadataExists: async () => { calls.push("lookup"); throw new Error("database unavailable"); },
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "metadata_uncertain" });
  assertEquals(calls, ["lookup"]);
});

Deno.test("cleanup failure is surfaced when metadata is confirmed absent", async () => {
  const result = await persistEvidence({
    upload: async () => true,
    insertMetadata: async () => false,
    metadataExists: async () => false,
    removeUploadedObject: async () => { throw new Error("storage unavailable"); },
  });
  assertEquals(result, { status: "metadata_failed", cleanup_failed: true });
});

Deno.test("upload exception is handled as upload failure", async () => {
  const result = await persistEvidence({
    upload: async () => { throw new Error("storage unavailable"); },
    insertMetadata: async () => true,
    metadataExists: async () => true,
    removeUploadedObject: async () => {},
  });
  assertEquals(result, { status: "upload_failed" });
});
