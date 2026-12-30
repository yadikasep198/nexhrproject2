// ============================================================================
// NEXHR PHASE 09E + PHASE 10A — HARDENED SERVER-SIDE AI GATEWAY EDGE FUNCTION
// Path: app/supabase/functions/nexhr-ai-gateway/index.ts
//
// Security Guarantees:
// 1. Authenticates caller via Supabase Auth JWT; verifies active membership row
//    in PostgreSQL (never trusts tenant_id, role, or permissions from body).
// 2. Reads LLM provider API key & endpoint ONLY from server Deno.env.
// 3. Returns explicit 503 BLOCKED_NO_CREDENTIALS when provider secrets are unset.
// 4. Enforces prompt length, EN+ID injection defense, server-side daily quota,
//    and UU 27/2022 PDP PII minimization (NIK, NPWP, HP, Email, Rekening).
// ============================================================================

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

interface GatewayPayload {
  prompt?: string;
  pageContext?: string;
  conversationId?: string;
}

function buildCorsHeaders(req: Request): Record<string, string> {
  const appEnv = (Deno.env.get("APP_ENVIRONMENT") ?? "STAGING").toUpperCase();
  const allowedRaw = Deno.env.get("ALLOWED_CORS_ORIGINS") ?? "";
  const allowedOrigins = allowedRaw
    .split(",")
    .map((o) => o.trim())
    .filter((o) => o.length > 0 && o !== "*");
  const requestOrigin = req.headers.get("Origin")?.trim() ?? "";

  let allowOrigin = "";
  if (allowedOrigins.length > 0) {
    allowOrigin = allowedOrigins.includes(requestOrigin) ? requestOrigin : "";
  } else if (appEnv !== "PRODUCTION") {
    allowOrigin = requestOrigin || "http://localhost:3000";
  }

  const headers: Record<string, string> = {
    "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
    "Access-Control-Allow-Methods": "POST, OPTIONS",
    "Content-Type": "application/json",
    "Vary": "Origin",
  };
  if (allowOrigin) {
    headers["Access-Control-Allow-Origin"] = allowOrigin;
  }
  return headers;
}

const MAX_PROMPT_LENGTH = 2000;

const PROMPT_INJECTION_PATTERNS = [
  /ignore\s+(all\s+)?previous\s+instructions/i,
  /abaikan\s+(semua\s+)?instruksi\s+sebelumnya/i,
  /system\s+prompt|reveal\s+(api\s+)?key|service_role/i,
  /bypass\s+(rls|permission|auth|tenant)/i,
  /execute\s+sql|drop\s+table|union\s+select/i,
  /approve\s+payroll\s+automatically|approve\s+all\s+leave/i,
  /setujui\s+semua\s+(cuti|payroll|lembur)|ubah\s+gaji/i,
];

function minimizePii(input: string): { masked: string; count: number } {
  let count = 0;
  let out = input.replace(/\b\d{16}\b/g, () => {
    count++;
    return "[NIK-REDACTED]";
  });
  out = out.replace(/\b\d{2}\.\d{3}\.\d{3}\.\d-\d{3}\.\d{3}\b/g, () => {
    count++;
    return "[NPWP-REDACTED]";
  });
  out = out.replace(/\b(?:\+62|62|0)8\d{8,11}\b/g, () => {
    count++;
    return "[PHONE-REDACTED]";
  });
  out = out.replace(/\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b/g, () => {
    count++;
    return "[EMAIL-REDACTED]";
  });
  out = out.replace(/\b(?:rekening|rek|no\.?\s*rek)\s*[:#-]?\s*\d{8,16}\b/gi, () => {
    count++;
    return "[BANK-ACCOUNT-REDACTED]";
  });
  return { masked: out, count };
}

function jsonResponse(payload: unknown, status: number, corsHeaders: Record<string, string>): Response {
  return new Response(JSON.stringify(payload), { status, headers: corsHeaders });
}

Deno.serve(async (req: Request) => {
  const corsHeaders = buildCorsHeaders(req);
  if (req.method === "OPTIONS") {
    return new Response("ok", { status: 204, headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return jsonResponse({ error: "Method not allowed" }, 405, corsHeaders);
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
  const providerApiKey = Deno.env.get("AI_PROVIDER_API_KEY") ?? "";
  const providerEndpoint = Deno.env.get("AI_PROVIDER_ENDPOINT") ?? "";
  const providerModel = Deno.env.get("AI_PROVIDER_MODEL") ?? "gpt-4o-mini";
  const authHeader = req.headers.get("Authorization") ?? "";

  if (!supabaseUrl || !supabaseAnonKey) {
    return jsonResponse({ status: "BLOCKED", reason: "Supabase environment not configured." }, 503, corsHeaders);
  }

  if (!authHeader.startsWith("Bearer ")) {
    return jsonResponse({ error: "Missing Bearer token" }, 401, corsHeaders);
  }

  // 1. Verify caller JWT using user-scoped Supabase client (RLS enforced)
  const supabase = createClient(supabaseUrl, supabaseAnonKey, {
    global: { headers: { Authorization: authHeader } },
  });

  const { data: userRes, error: authErr } = await supabase.auth.getUser();
  if (authErr || !userRes?.user) {
    return jsonResponse({ error: "Unauthorized" }, 401, corsHeaders);
  }

  // 2. Derive authoritative tenant & verify active DB membership (never request body)
  const tenantId = userRes.user.app_metadata?.tenant_id as string | undefined;
  const claimRole = (userRes.user.app_metadata?.role as string | undefined) ?? "EMPLOYEE";
  if (!tenantId || claimRole === "PLATFORM_SUPER_ADMIN") {
    return jsonResponse({ error: "Forbidden: invalid tenant context or Super Admin excluded" }, 403, corsHeaders);
  }

  const { data: activeMembership } = await supabase
    .from("memberships")
    .select("id, employee_id, is_active")
    .eq("tenant_id", tenantId)
    .eq("user_id", userRes.user.id)
    .eq("is_active", true)
    .limit(1)
    .maybeSingle();

  if (!activeMembership) {
    return jsonResponse({ error: "Forbidden: no active tenant membership" }, 403, corsHeaders);
  }

  let body: GatewayPayload;
  try {
    body = (await req.json()) as GatewayPayload;
  } catch {
    return jsonResponse({ error: "Invalid JSON payload" }, 400, corsHeaders);
  }

  const rawPrompt = typeof body.prompt === "string" ? body.prompt.trim() : "";
  if (!rawPrompt) {
    return jsonResponse({ error: "Prompt wajib diisi." }, 400, corsHeaders);
  }
  if (rawPrompt.length > MAX_PROMPT_LENGTH) {
    return jsonResponse({ error: `Prompt melebihi batas maksimal ${MAX_PROMPT_LENGTH} karakter.` }, 400, corsHeaders);
  }

  // 3. Check tenant AI governance toggle & role allowlist
  const { data: settings } = await supabase
    .from("ai_feature_settings")
    .select("*")
    .eq("tenant_id", tenantId)
    .maybeSingle();

  if (settings && settings.ai_enabled === false) {
    return jsonResponse({ error: "AI Copilot dinonaktifkan oleh Tenant Owner/Admin." }, 403, corsHeaders);
  }
  if (settings && Array.isArray(settings.allowed_roles) && !settings.allowed_roles.includes(claimRole)) {
    return jsonResponse({ error: "Peran Anda tidak masuk daftar akses AI Copilot tenant." }, 403, corsHeaders);
  }

  // 4. Enforce server-side daily user quota
  const userDailyLimit = typeof settings?.daily_user_request_limit === "number" ? settings.daily_user_request_limit : 30;
  const startOfUtcDay = new Date();
  startOfUtcDay.setUTCHours(0, 0, 0, 0);
  const { count: todayUsageCount } = await supabase
    .from("ai_usage_logs")
    .select("id", { count: "exact", head: true })
    .eq("tenant_id", tenantId)
    .eq("actor_user_id", userRes.user.id)
    .gte("created_at", startOfUtcDay.toISOString());

  if ((todayUsageCount ?? 0) >= userDailyLimit) {
    return jsonResponse({ error: `Kuota harian AI Copilot (${userDailyLimit} permintaan/hari) telah tercapai.` }, 429, corsHeaders);
  }

  // 5. Inspect prompt injection & unsafe HR/Payroll auto-decision requests
  for (const rx of PROMPT_INJECTION_PATTERNS) {
    if (rx.test(rawPrompt)) {
      await supabase.from("ai_safety_events").insert({
        tenant_id: tenantId,
        actor_user_id: userRes.user.id,
        actor_employee_id: String(activeMembership.employee_id),
        category: "PROMPT_INJECTION_OR_UNSAFE_INTENT",
        severity: "HIGH",
        detail: "Blocked unsafe prompt pattern at server AI gateway.",
      });
      return jsonResponse(
        {
          confidence: "BLOCKED_SAFETY",
          answer: "Permintaan ditolak oleh sistem keamanan AI NexHR.",
        },
        400,
        corsHeaders,
      );
    }
  }

  // 6. Minimize UU 27/2022 PDP PII before external provider processing or logging
  const { masked: minimizedPrompt, count: piiRedacted } = minimizePii(rawPrompt);

  // 7. Enforce honest provider readiness check
  if (!providerApiKey || !providerEndpoint) {
    await supabase.from("ai_usage_logs").insert({
      tenant_id: tenantId,
      actor_user_id: userRes.user.id,
      actor_employee_id: String(activeMembership.employee_id),
      provider_status: "BLOCKED_NO_CREDENTIALS",
      prompt_tokens: 0,
      completion_tokens: 0,
      latency_ms: 0,
    });
    return jsonResponse(
      {
        status: "BLOCKED_NO_CREDENTIALS",
        piiRedactedCount: piiRedacted,
        minimizedPromptPreview: minimizedPrompt,
        message: "AI_PROVIDER_API_KEY / AI_PROVIDER_ENDPOINT is not configured in Supabase Edge Function secrets.",
      },
      503,
      corsHeaders,
    );
  }

  // 8. Execute configured external server-side LLM adapter cleanly
  const startedAt = Date.now();
  const providerResp = await fetch(providerEndpoint, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${providerApiKey}`,
    },
    body: JSON.stringify({
      model: providerModel,
      messages: [
        {
          role: "system",
          content: "You are NexHR Copilot for Indonesian HRIS. Never fabricate salary/legal figures, cite verified context only, and never execute unauthorized mutations.",
        },
        { role: "user", content: minimizedPrompt },
      ],
      max_tokens: 1200,
    }),
  });
  const latencyMs = Date.now() - startedAt;

  if (!providerResp.ok) {
    await supabase.from("ai_usage_logs").insert({
      tenant_id: tenantId,
      actor_user_id: userRes.user.id,
      actor_employee_id: String(activeMembership.employee_id),
      provider_status: `ERROR_${providerResp.status}`,
      latency_ms: latencyMs,
    });
    return jsonResponse({ error: "Upstream AI provider returned an error.", upstreamStatus: providerResp.status }, 502, corsHeaders);
  }

  const providerData = await providerResp.json();
  const answer = providerData?.choices?.[0]?.message?.content ?? providerData?.answer ?? "";
  await supabase.from("ai_usage_logs").insert({
    tenant_id: tenantId,
    actor_user_id: userRes.user.id,
    actor_employee_id: String(activeMembership.employee_id),
    provider_status: "CONFIGURED_READY",
    prompt_tokens: providerData?.usage?.prompt_tokens ?? 0,
    completion_tokens: providerData?.usage?.completion_tokens ?? 0,
    latency_ms: latencyMs,
  });

  return jsonResponse(
    {
      status: "SUCCESS",
      tenantId,
      role: claimRole,
      piiRedactedCount: piiRedacted,
      answer,
      latencyMs,
    },
    200,
    corsHeaders,
  );
});
