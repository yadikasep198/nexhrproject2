import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { readBoundedJsonObject } from "./request_validation.ts";

Deno.test("accepts a bounded JSON object", async () => {
  const result = await readBoundedJsonObject(new Request("https://example.test", {
    method: "POST", body: JSON.stringify({ tenant_id: "tenant", evidence_id: "evidence" }),
  }));
  assertEquals(result.ok, true);
  if (result.ok) assertEquals(result.value.tenant_id, "tenant");
});

Deno.test("rejects an oversized body while streaming", async () => {
  const result = await readBoundedJsonObject(new Request("https://example.test", {
    method: "POST", body: JSON.stringify({ payload: "x".repeat(128) }),
  }), 32);
  assertEquals(result, { ok: false, reason: "too_large" });
});

Deno.test("rejects malformed JSON", async () => {
  const result = await readBoundedJsonObject(new Request("https://example.test", {
    method: "POST", body: "{invalid",
  }));
  assertEquals(result, { ok: false, reason: "invalid_json" });
});

Deno.test("rejects null, arrays, and primitive JSON payloads", async () => {
  for (const body of ["null", "[]", '"text"', "42"]) {
    const result = await readBoundedJsonObject(new Request("https://example.test", {
      method: "POST", body,
    }));
    assertEquals(result, { ok: false, reason: "invalid_shape" });
  }
});

Deno.test("rejects an empty body", async () => {
  const result = await readBoundedJsonObject(new Request("https://example.test", {
    method: "POST", body: "",
  }));
  assertEquals(result, { ok: false, reason: "empty" });
});
