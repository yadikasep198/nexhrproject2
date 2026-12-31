// NexHR Phase 09A — tenant-owned compliance evidence upload gateway.
// JWT is verified by the Supabase Edge runtime and again through auth.getUser().
// Service-role access is confined to this function, after tenant permission checks.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
import { evidenceStoragePath, persistEvidence } from "./storage_transaction.ts";

const URL = Deno.env.get("SUPABASE_URL") ?? "";
const ANON = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const BUCKET = "tenant-compliance-evidence";
const MAX_BYTES = 10 * 1024 * 1024;
const ALLOWED = new Set(["application/pdf", "image/jpeg", "image/png", "image/webp"]);
const ORIGINS = (Deno.env.get("ALLOWED_CORS_ORIGINS") ?? "")
  .split(",").map((v) => v.trim()).filter(Boolean);

function headers(origin: string | null): HeadersInit {
  const allowedOrigin = origin && ORIGINS.includes(origin) ? origin : "";
  return {
    ...(allowedOrigin ? { "Access-Control-Allow-Origin": allowedOrigin } : {}),
    "Access-Control-Allow-Headers": "authorization, apikey, x-client-info, content-type",
    "Access-Control-Allow-Methods": "POST, OPTIONS",
    "Content-Type": "application/json",
    "Vary": "Origin",
  };
}
function reply(body: unknown, status: number, origin: string | null): Response {
  return new Response(JSON.stringify(body), { status, headers: headers(origin) });
}
function validUuid(value: string): boolean {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value);
}
function detectMime(bytes: Uint8Array): string | null {
  if (bytes.length >= 5 && new TextDecoder().decode(bytes.slice(0, 5)) === "%PDF-") return "application/pdf";
  if (bytes.length >= 3 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return "image/jpeg";
  if (bytes.length >= 8 && [137,80,78,71,13,10,26,10].every((v,i) => bytes[i] === v)) return "image/png";
  if (bytes.length >= 12 && new TextDecoder().decode(bytes.slice(0,4)) === "RIFF"
      && new TextDecoder().decode(bytes.slice(8,12)) === "WEBP") return "image/webp";
  return null;
}
function extension(mime: string): string {
  return mime === "application/pdf" ? "pdf" : mime === "image/jpeg" ? "jpg" : mime === "image/png" ? "png" : "webp";
}

async function readBoundedBody(req: Request, maxBytes: number): Promise<Uint8Array> {
  const reader = req.body?.getReader();
  if (!reader) throw new Error("empty_request_body");
  const chunks: Uint8Array[] = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel("request_too_large");
        throw new Error("request_too_large");
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }
  const body = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    body.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return body;
}

Deno.serve(async (req: Request) => {
  const origin = req.headers.get("origin");
  if (origin && !ORIGINS.includes(origin)) return reply({ error: "Origin is not allowed" }, 403, null);
  if (req.method === "OPTIONS") return new Response("ok", { headers: headers(origin) });
  if (req.method !== "POST") return reply({ error: "Method not allowed" }, 405, origin);
  if (!URL || !ANON || !SERVICE) return reply({ error: "Evidence gateway is not configured" }, 503, origin);

  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return reply({ error: "Unauthorized" }, 401, origin);
  const jwt = auth.slice(7).trim();
  if (!jwt) return reply({ error: "Unauthorized" }, 401, origin);
  const userClient = createClient(URL, ANON, {
    global: { headers: { Authorization: `Bearer ${jwt}` } },
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const { data: userResult, error: userError } = await userClient.auth.getUser(jwt);
  if (userError || !userResult.user) return reply({ error: "Invalid or expired session" }, 401, origin);

  const declaredLengthHeader = req.headers.get("content-length");
  if (declaredLengthHeader !== null) {
    const declaredLength = Number(declaredLengthHeader);
    if (!Number.isSafeInteger(declaredLength) || declaredLength < 0) {
      return reply({ error: "Invalid content length" }, 400, origin);
    }
    if (declaredLength > MAX_BYTES + 128 * 1024) {
      return reply({ error: "Request exceeds the upload size limit" }, 413, origin);
    }
  }
  let form: FormData;
  try {
    const boundedBody = await readBoundedBody(req, MAX_BYTES + 128 * 1024);
    const boundedRequest = new Request(req.url, { method: "POST", headers: req.headers, body: boundedBody });
    form = await boundedRequest.formData();
  } catch (error) {
    if (error instanceof Error && error.message === "request_too_large") {
      return reply({ error: "Request exceeds the upload size limit" }, 413, origin);
    }
    return reply({ error: "Expected bounded multipart form data" }, 400, origin);
  }
  const tenantId = String(form.get("tenant_id") ?? "").trim();
  const file = form.get("file");
  if (!validUuid(tenantId) || !(file instanceof File)) return reply({ error: "Valid tenant_id and file are required" }, 400, origin);
  if (file.size <= 0 || file.size > MAX_BYTES) return reply({ error: "File size must be between 1 byte and 10 MiB" }, 413, origin);

  const { data: permitted, error: permissionError } = await userClient.rpc("rpc_check_tenant_wide_permission", {
    p_tenant_id: tenantId,
    p_permission_code: "regulatory.impact.manage",
  });
  if (permissionError || permitted !== true) return reply({ error: "Tenant compliance evidence permission denied" }, 403, origin);

  const bytes = new Uint8Array(await file.arrayBuffer());
  const actualMime = detectMime(bytes);
  if (!actualMime || !ALLOWED.has(actualMime) ||
      (file.type && file.type !== "application/octet-stream" && file.type !== actualMime)) {
    return reply({ error: "Unsupported or mismatched file content" }, 415, origin);
  }

  const digest = await crypto.subtle.digest("SHA-256", bytes);
  const checksum = Array.from(new Uint8Array(digest)).map((v) => v.toString(16).padStart(2, "0")).join("");
  const requestedEvidenceId = String(form.get("evidence_id") ?? "").trim();
  if (requestedEvidenceId && !validUuid(requestedEvidenceId)) {
    return reply({ error: "evidence_id must be a valid UUID" }, 400, origin);
  }
  // Clients may retain this UUID and retry after a 503 without creating a second object.
  const evidenceId = requestedEvidenceId || crypto.randomUUID();
  const storagePath = `${tenantId}/${evidenceId}/evidence.${extension(actualMime)}`;
  const admin = createClient(URL, SERVICE, { auth: { persistSession: false, autoRefreshToken: false } });

  const persisted = await persistEvidence({
    upload: async () => {
      const { error } = await admin.storage.from(BUCKET).upload(storagePath, bytes, {
        contentType: actualMime,
        cacheControl: "0",
        upsert: false,
      });
      return !error;
    },
    uploadedObjectMatches: async () => {
      const { data, error } = await admin.storage.from(BUCKET).download(storagePath);
      if (error || !data) return error ? null : false;
      if (data.size !== bytes.byteLength) return false;
      const existingBytes = new Uint8Array(await data.arrayBuffer());
      const existingDigest = await crypto.subtle.digest("SHA-256", existingBytes);
      const existingChecksum = Array.from(new Uint8Array(existingDigest))
        .map((v) => v.toString(16).padStart(2, "0")).join("");
      return existingChecksum === checksum;
    },
    insertMetadata: async () => {
      const { error } = await admin.from("tenant_compliance_evidence").insert({
        id: evidenceId,
        tenant_id: tenantId,
        storage_bucket: BUCKET,
        storage_path: storagePath,
        checksum_sha256: checksum,
        mime_type: actualMime,
        size_bytes: bytes.byteLength,
        uploaded_by_user_id: userResult.user.id,
      });
      return !error;
    },
    metadataMatches: async () => {
      const { data, error } = await admin
        .from("tenant_compliance_evidence")
        .select("id, tenant_id, storage_bucket, storage_path, checksum_sha256, mime_type, size_bytes, uploaded_by_user_id")
        .eq("id", evidenceId)
        .maybeSingle();
      if (error) return null;
      if (!data) return false;
      return data.tenant_id === tenantId && data.storage_bucket === BUCKET &&
        data.storage_path === storagePath && data.checksum_sha256 === checksum &&
        data.mime_type === actualMime && data.size_bytes === bytes.byteLength &&
        data.uploaded_by_user_id === userResult.user.id ? true : null;
    },
    removeUploadedObject: async () => {
      const { error } = await admin.storage.from(BUCKET).remove([storagePath]);
      if (error) throw new Error("evidence_cleanup_failed");
    },
  });
  if (persisted.status === "upload_failed") {
    return reply({ error: "Evidence upload failed" }, 502, origin);
  }
  if (persisted.status === "upload_uncertain") {
    console.error("Compliance evidence Storage state is uncertain", {
      tenant_id: tenantId,
      evidence_id: evidenceId,
    });
    return reply({ error: "Evidence upload status is being reconciled", evidence_id: evidenceId }, 503, origin);
  }
  if (persisted.status === "metadata_uncertain") {
    console.error("Compliance evidence metadata state is uncertain", {
      tenant_id: tenantId,
      evidence_id: evidenceId,
    });
    return reply({ error: "Evidence registration status is being reconciled", evidence_id: evidenceId }, 503, origin);
  }
  if (persisted.status === "metadata_failed") {
    if (persisted.cleanup_failed) {
      console.error("Compliance evidence orphan cleanup failed", {
        tenant_id: tenantId,
        evidence_id: evidenceId,
      });
    }
    return reply({ error: "Evidence registration failed" }, 500, origin);
  }

  return reply({
    evidence_id: evidenceId,
    tenant_id: tenantId,
    checksum_sha256: checksum,
    mime_type: actualMime,
    size_bytes: bytes.byteLength,
    uploaded_at: new Date().toISOString(),
  }, 201, origin);
});
