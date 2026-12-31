import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { hasExactStorageObject, persistEvidence } from "./storage_transaction.ts";

Deno.test("successful upload and metadata persist without lookups", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => { calls.push("upload"); return true; },
    uploadedObjectExists: async () => { calls.push("object_lookup"); return true; },
    insertMetadata: async () => { calls.push("insert"); return true; },
    metadataExists: async () => { calls.push("metadata_lookup"); return true; },
    removeUploadedObject: async () => {},
  });
  assertEquals(result, { status: "uploaded" });
  assertEquals(calls, ["upload", "insert"]);
});

Deno.test("definite upload failure with absent object skips metadata", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => false,
    uploadedObjectExists: async () => { calls.push("object_lookup"); return false; },
    insertMetadata: async () => { calls.push("insert"); return true; },
    metadataExists: async () => false,
    removeUploadedObject: async () => {},
  });
  assertEquals(result, { status: "upload_failed" });
  assertEquals(calls, ["object_lookup"]);
});

Deno.test("ambiguous upload that committed is verified and metadata is inserted", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => { throw new Error("connection lost after storage commit"); },
    uploadedObjectExists: async () => { calls.push("object_lookup"); return true; },
    insertMetadata: async () => { calls.push("insert"); return true; },
    metadataExists: async () => false,
    removeUploadedObject: async () => {},
  });
  assertEquals(result, { status: "uploaded" });
  assertEquals(calls, ["object_lookup", "insert"]);
});

Deno.test("ambiguous upload with unavailable verification is preserved as uncertain", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => false,
    uploadedObjectExists: async () => { calls.push("object_lookup"); return null; },
    insertMetadata: async () => { calls.push("insert"); return true; },
    metadataExists: async () => false,
    removeUploadedObject: async () => {},
  });
  assertEquals(result, { status: "upload_uncertain" });
  assertEquals(calls, ["object_lookup"]);
});

Deno.test("metadata failure with confirmed absent row removes uploaded object", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => true,
    uploadedObjectExists: async () => false,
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
    uploadedObjectExists: async () => false,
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
    uploadedObjectExists: async () => false,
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
    uploadedObjectExists: async () => false,
    insertMetadata: async () => false,
    metadataExists: async () => false,
    removeUploadedObject: async () => { throw new Error("storage unavailable"); },
  });
  assertEquals(result, { status: "metadata_failed", cleanup_failed: true });
});

Deno.test("upload exception and absent object are handled as upload failure", async () => {
  const result = await persistEvidence({
    upload: async () => { throw new Error("storage unavailable"); },
    uploadedObjectExists: async () => false,
    insertMetadata: async () => true,
    metadataExists: async () => false,
    removeUploadedObject: async () => {},
  });
  assertEquals(result, { status: "upload_failed" });
});

Deno.test("storage reconciliation accepts an exact file object", () => {
  assertEquals(hasExactStorageObject([
    { name: "evidence.pdf", id: "object-uuid" },
  ], "evidence.pdf"), true);
});

Deno.test("storage reconciliation rejects a same-named folder entry", () => {
  assertEquals(hasExactStorageObject([
    { name: "evidence.pdf", id: null },
  ], "evidence.pdf"), false);
});

Deno.test("storage reconciliation rejects a different file name", () => {
  assertEquals(hasExactStorageObject([
    { name: "evidence.pdf.backup", id: "object-uuid" },
  ], "evidence.pdf"), false);
});
