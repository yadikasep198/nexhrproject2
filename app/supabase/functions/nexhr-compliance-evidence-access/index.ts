// NexHR Phase 09A — short-lived tenant compliance evidence access.
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
import { readBoundedJsonObject } from "./request_validation.ts";

const URL = Deno.env.get("SUPABASE_URL") ?? "";
const ANON = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const BUCKET = "tenant-compliance-evidence";
const TTL_SECONDS = 60;
const ORIGINS = (Deno.env.get("ALLOWED_CORS_ORIGINS") ?? "")
  .split(",").map((v) => v.trim()).filter(Boolean);

function validUuid(value: string): boolean {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value);
}
function response(body: unknown, status: number, origin: string | null): Response {
  const allowed = origin && ORIGINS.includes(origin) ? origin : "";
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...(allowed ? { "Access-Control-Allow-Origin": allowed } : {}),
      "Access-Control-Allow-Headers": "authorization, apikey, x-client-info, content-type",
      "Access-Control-Allow-Methods": "POST, OPTIONS",
      "Content-Type": "application/json",
      "Cache-Control": "no-store",
      "Vary": "Origin",
    },
  });
}

async function handleRequest(req: Request): Promise<Response> {
  const origin = req.headers.get("origin");
  if (origin && !ORIGINS.includes(origin)) return response({ error: "Origin is not allowed" }, 403, null);
  if (req.method === "OPTIONS") return new Response("ok", { headers: response({}, 200, origin).headers });
  if (req.method !== "POST") return response({ error: "Method not allowed" }, 405, origin);
  if (!URL || !ANON || !SERVICE) return response({ error: "Evidence access is not configured" }, 503, origin);

  const authHeader = req.headers.get("authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) return response({ error: "Unauthorized" }, 401, origin);
  const jwt = authHeader.slice(7).trim();
  if (!jwt) return response({ error: "Unauthorized" }, 401, origin);

  const userClient = createClient(URL, ANON, {
    global: { headers: { Authorization: `Bearer ${jwt}` } },
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const { data: userData, error: userError } = await userClient.auth.getUser(jwt);
  if (userError || !userData.user) return response({ error: "Invalid or expired session" }, 401, origin);

  const parsed = await readBoundedJsonObject(req);
  if (!parsed.ok) {
    const status = parsed.reason === "too_large" ? 413 : 400;
    return response({ error: parsed.reason === "too_large" ? "Request body is too large" : "Expected a valid JSON object" }, status, origin);
  }
  const tenantId = typeof parsed.value.tenant_id === "string" ? parsed.value.tenant_id.trim() : "";
  const evidenceId = typeof parsed.value.evidence_id === "string" ? parsed.value.evidence_id.trim() : "";
  if (!validUuid(tenantId) || !validUuid(evidenceId)) {
    return response({ error: "Valid tenant_id and evidence_id are required" }, 400, origin);
  }

  const permissionCodes = ["regulatory.impact.view_all", "regulatory.impact.manage"];
  let allowed = false;
  for (const permissionCode of permissionCodes) {
    const { data, error } = await userClient.rpc("rpc_check_tenant_wide_permission", {
      p_tenant_id: tenantId,
      p_permission_code: permissionCode,
    });
    if (!error && data === true) { allowed = true; break; }
  }
  if (!allowed) return response({ error: "Tenant evidence access denied" }, 403, origin);

  const admin = createClient(URL, SERVICE, { auth: { persistSession: false, autoRefreshToken: false } });
  const { data: evidence, error: evidenceError } = await admin
    .from("tenant_compliance_evidence")
    .select("id,tenant_id,storage_bucket,storage_path,mime_type,size_bytes,checksum_sha256,uploaded_at")
    .eq("id", evidenceId)
    .eq("tenant_id", tenantId)
    .eq("storage_bucket", BUCKET)
    .maybeSingle();
  if (evidenceError || !evidence) return response({ error: "Evidence not found" }, 404, origin);

  const { data: signed, error: signedError } = await admin.storage
    .from(BUCKET).createSignedUrl(evidence.storage_path, TTL_SECONDS, { download: true });
  if (signedError || !signed?.signedUrl) return response({ error: "Could not create secure evidence link" }, 502, origin);

  return response({
    evidence_id: evidence.id,
    tenant_id: evidence.tenant_id,
    mime_type: evidence.mime_type,
    size_bytes: evidence.size_bytes,
    checksum_sha256: evidence.checksum_sha256,
    uploaded_at: evidence.uploaded_at,
    signed_url: signed.signedUrl,
    expires_in_seconds: TTL_SECONDS,
  }, 200, origin);
}

Deno.serve((req: Request) =>
  handleRequest(req).catch(() =>
    response({ error: "Evidence access request failed" }, 500, req.headers.get("origin"))
  )
);
