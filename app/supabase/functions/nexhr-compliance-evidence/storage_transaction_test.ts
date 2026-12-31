import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { evidenceStoragePath, persistEvidence } from "./storage_transaction.ts";

Deno.test("evidence storage key is stable and independent of MIME type", () => {
  assertEquals(evidenceStoragePath("11111111-1111-4111-8111-111111111111", "22222222-2222-4222-8222-222222222222"),
    "11111111-1111-4111-8111-111111111111/22222222-2222-4222-8222-222222222222/evidence");
});

Deno.test("normal upload persists metadata without reconciliation lookups", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => { calls.push("upload"); return true; },
    uploadedObjectMatches: async () => { calls.push("object"); return true; },
    insertMetadata: async () => { calls.push("insert"); return true; },
    metadataMatches: async () => { calls.push("metadata"); return true; },
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "uploaded" });
  assertEquals(calls, ["upload", "insert"]);
});

Deno.test("ambiguous upload proceeds only when existing bytes match", async () => {
  const result = await persistEvidence({
    upload: async () => false,
    uploadedObjectMatches: async () => true,
    insertMetadata: async () => true,
    metadataMatches: async () => false,
    removeUploadedObject: async () => {},
  });
  assertEquals(result, { status: "uploaded" });
});

Deno.test("ambiguous upload with different bytes is rejected", async () => {
  const result = await persistEvidence({
    upload: async () => false,
    uploadedObjectMatches: async () => false,
    insertMetadata: async () => true,
    metadataMatches: async () => false,
    removeUploadedObject: async () => {},
  });
  assertEquals(result, { status: "upload_failed" });
});

Deno.test("unverifiable upload is preserved as uncertain", async () => {
  const result = await persistEvidence({
    upload: async () => { throw new Error("network"); },
    uploadedObjectMatches: async () => null,
    insertMetadata: async () => true,
    metadataMatches: async () => false,
    removeUploadedObject: async () => {},
  });
  assertEquals(result, { status: "upload_uncertain" });
});

Deno.test("metadata already committed with matching identity succeeds", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => false,
    uploadedObjectMatches: async () => true,
    insertMetadata: async () => false,
    metadataMatches: async () => true,
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "uploaded" });
  assertEquals(calls, []);
});

Deno.test("metadata conflict or unavailable lookup is uncertain and never deletes object", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => true,
    uploadedObjectMatches: async () => true,
    insertMetadata: async () => false,
    metadataMatches: async () => null,
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "metadata_uncertain" });
  assertEquals(calls, []);
});

Deno.test("confirmed absent metadata triggers cleanup", async () => {
  const calls: string[] = [];
  const result = await persistEvidence({
    upload: async () => true,
    uploadedObjectMatches: async () => true,
    insertMetadata: async () => false,
    metadataMatches: async () => false,
    removeUploadedObject: async () => { calls.push("remove"); },
  });
  assertEquals(result, { status: "metadata_failed", cleanup_failed: false });
  assertEquals(calls, ["remove"]);
});

Deno.test("cleanup failure is surfaced", async () => {
  const result = await persistEvidence({
    upload: async () => true,
    uploadedObjectMatches: async () => true,
    insertMetadata: async () => false,
    metadataMatches: async () => false,
    removeUploadedObject: async () => { throw new Error("storage unavailable"); },
  });
  assertEquals(result, { status: "metadata_failed", cleanup_failed: true });
});
