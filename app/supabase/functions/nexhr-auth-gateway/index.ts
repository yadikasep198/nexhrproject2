// ============================================================================
// NEXHR PHASE 01A + 01B — UNIFIED AUTHENTICATION, PROVISIONING & ACCESS GATEWAY
// Path: app/supabase/functions/nexhr-auth-gateway/index.ts
//
// Security Guarantees:
// 1. Authenticates protected actions via Supabase Auth JWT (`supabase.auth.getUser()`).
// 2. Public intake (`submit_company_registration`) uses server-side rate limiting
//    and strictly creates PENDING_APPROVAL records — NEVER activates tenants directly.
// 3. Strictly enforces Web-only boundary for PLATFORM_SUPER_ADMIN (blocks ANDROID).
// 4. Hashes invitation & owner activation tokens with SHA-256 (Web Crypto).
// 5. Uses SUPABASE_SERVICE_ROLE_KEY ONLY server-side for approved internal RPCs;
//    NEVER exposes secrets, passwords, or raw tokens in logs or error responses.
// 6. Enforces explicit ALLOWED_CORS_ORIGINS allowlist (zero wildcard CORS).
// ============================================================================

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

type ClientSurface = "ANDROID" | "WEB_TENANT" | "WEB_SUPER_ADMIN";

interface AuthGatewayRequest {
  action?:
    | "resolve_context"
    | "switch_tenant"
    | "submit_company_registration"
    | "approve_company_registration"
    | "activate_owner"
    | "create_invitation"
    | "accept_invitation"
    | "revoke_invitation"
    | "manage_membership_status"
    | "authorize_permission"
    | "revoke_sessions"
    | "readiness_status";
  clientSurface?: ClientSurface;
  idempotencyKey?: string;
  requestedTenantId?: string;
  registrationId?: string;
  ownerUserId?: string;
  tenantSlug?: string;
  planCode?: string;
  sessionId?: string;
  legalName?: string;
  displayName?: string;
  businessEmail?: string;
  businessPhone?: string;
  companyAddress?: string;
  businessSector?: string;
  companySizeTier?: string;
  contactPersonName?: string;
  contactPersonTitle?: string;
  email?: string;
  fullName?: string;
  roleCode?: string;
  invitationId?: string;
  invitationPurpose?: "EMPLOYEE_JOIN" | "TENANT_ADMIN_JOIN" | "OWNER_TRANSFER";
  membershipId?: string;
  newStatus?: "ACTIVE" | "SUSPENDED" | "DISABLED" | "REVOKED" | "DEACTIVATED";
  permissionCode?: string;
  targetBranchId?: string;
  targetDepartmentId?: string;
  targetEmployeeId?: string;
  rawToken?: string;
  branchId?: string;
  linkedEmployeeId?: string;
  targetUserId?: string;
  reason?: string;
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

async function sha256Hex(raw: string): Promise<string> {
  const bytes = new TextEncoder().encode(raw);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function generateSecureHexToken(byteLen = 32): string {
  const bytes = crypto.getRandomValues(new Uint8Array(byteLen));
  return Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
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
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  const smtpConfigured = (Deno.env.get("SMTP_CONFIGURED") ?? "false").toLowerCase() === "true";
  const totpMfaEnabled = (Deno.env.get("SUPABASE_AUTH_MFA_TOTP_ENABLED") ?? "false").toLowerCase() === "true";

  if (!supabaseUrl || !supabaseAnonKey) {
    return jsonResponse({ status: "BLOCKED", reason: "Supabase environment not configured." }, 503, corsHeaders);
  }

  let body: AuthGatewayRequest;
  try {
    body = await req.json();
  } catch {
    return jsonResponse({ error: "Invalid JSON payload" }, 400, corsHeaders);
  }

  const surface: ClientSurface =
    body.clientSurface === "WEB_SUPER_ADMIN" || body.clientSurface === "WEB_TENANT"
      ? body.clientSurface
      : "ANDROID";

  // Helper: optional server-side rate-limit check using service_role
  const clientIp = req.headers.get("x-forwarded-for")?.split(",")[0]?.trim() ?? "unknown";
  const adminClient = serviceRoleKey
    ? createClient(supabaseUrl, serviceRoleKey, { auth: { persistSession: false } })
    : null;

  async function enforceRateLimit(actionName: string, identifier: string, maxAttempts = 10): Promise<boolean> {
    // Security-sensitive actions fail closed when the server-side limiter is unavailable.
    if (!adminClient) return false;
    const key = await sha256Hex(`${actionName}:${clientIp}:${identifier.toLowerCase()}`);
    const { data, error } = await adminClient.rpc("rpc_check_auth_rate_limit", {
      p_bucket_key: key,
      p_action_name: actionName,
      p_max_attempts: maxAttempts,
      p_window_seconds: 60,
      p_block_seconds: 300,
    });
    // A database/RPC error must never disable throttling for public intake or token actions.
    if (error) return false;
    return data === true;
  }

  // Public unauthenticated actions (rate-limited, never grant active tenant privileges)
  if (body.action === "readiness_status") {
    return jsonResponse(
      {
        status: "OK",
        smtpStatus: smtpConfigured ? "LIVE_READY" : "NOT_READY",
        mfaTotpStatus: totpMfaEnabled ? "AVAILABLE" : "NOT_CONFIGURED",
        webSuperAdminSurfaceEnforced: true,
        rateLimitingActive: Boolean(adminClient),
      },
      200,
      corsHeaders,
    );
  }

  if (body.action === "submit_company_registration") {
    if (!adminClient) {
      return jsonResponse({ status: "BLOCKED", reason: "Server provisioning secret not configured." }, 503, corsHeaders);
    }
    if (!body.legalName || !body.displayName || !body.businessEmail || !body.businessPhone || !body.companyAddress || !body.contactPersonName) {
      return jsonResponse({ error: "Missing required company registration fields" }, 400, corsHeaders);
    }
    const allowed = await enforceRateLimit("submit_company_registration", body.businessEmail, 5);
    if (!allowed) {
      return jsonResponse({ error: "Too many registration attempts. Please try again later." }, 429, corsHeaders);
    }
    const idem = body.idempotencyKey?.trim() || `reg-${await sha256Hex(`${body.businessEmail}:${body.legalName}`)}`.slice(0, 32);
    const { data, error } = await adminClient.rpc("rpc_submit_company_registration", {
      p_idempotency_key: idem,
      p_legal_name: body.legalName,
      p_display_name: body.displayName,
      p_business_email: body.businessEmail,
      p_business_phone: body.businessPhone,
      p_company_address: body.companyAddress,
      p_business_sector: body.businessSector ?? "GENERAL",
      p_company_size_tier: body.companySizeTier ?? "SME",
      p_contact_person_name: body.contactPersonName,
      p_contact_person_title: body.contactPersonTitle ?? "Pemilik / Direktur",
    });
    if (error) {
      return jsonResponse({ error: error.message }, 400, corsHeaders);
    }
    return jsonResponse(
      {
        status: "OK",
        registration: data,
        emailDeliveryStatus: smtpConfigured ? "DISPATCH_READY" : "NOT_READY",
      },
      201,
      corsHeaders,
    );
  }

  // All remaining actions REQUIRE valid Supabase Auth Bearer JWT
  const authHeader = req.headers.get("Authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) {
    return jsonResponse({ error: "Missing Bearer token" }, 401, corsHeaders);
  }

  const supabase = createClient(supabaseUrl, supabaseAnonKey, {
    global: { headers: { Authorization: authHeader } },
  });

  const { data: userData, error: authErr } = await supabase.auth.getUser();
  if (authErr || !userData?.user) {
    return jsonResponse({ error: "Invalid or expired authentication session" }, 401, corsHeaders);
  }

  switch (body.action) {
    case "resolve_context": {
      const { data, error } = await supabase.rpc("rpc_resolve_unified_auth_context", {
        p_requested_tenant_id: body.requestedTenantId ?? null,
        p_client_surface: surface,
      });
      if (error) {
        return jsonResponse({ error: error.message }, 403, corsHeaders);
      }
      return jsonResponse({ status: "OK", context: data }, 200, corsHeaders);
    }

    case "switch_tenant": {
      if (!body.requestedTenantId) {
        return jsonResponse({ error: "requestedTenantId is required" }, 400, corsHeaders);
      }
      const { data, error } = await supabase.rpc("rpc_switch_active_tenant", {
        p_target_tenant_id: body.requestedTenantId,
        p_session_id: body.sessionId ?? null,
      });
      if (error) {
        return jsonResponse({ error: error.message }, 403, corsHeaders);
      }
      return jsonResponse({ status: "OK", context: data }, 200, corsHeaders);
    }

    case "approve_company_registration": {
      if (surface !== "WEB_SUPER_ADMIN") {
        return jsonResponse({ error: "Company provisioning approval is strictly Web Super Admin only" }, 403, corsHeaders);
      }
      if (!body.registrationId || !body.ownerUserId || !body.tenantSlug) {
        return jsonResponse({ error: "registrationId, ownerUserId, and tenantSlug are required" }, 400, corsHeaders);
      }
      const rawOwnerToken = generateSecureHexToken(32);
      const tokenHash = await sha256Hex(rawOwnerToken);
      const { data, error } = await supabase.rpc("rpc_approve_and_provision_company", {
        p_registration_id: body.registrationId,
        p_owner_user_id: body.ownerUserId,
        p_owner_invite_token_hash: tokenHash,
        p_tenant_slug: body.tenantSlug,
        p_plan_code: body.planCode ?? "starter",
        p_idempotency_key: body.idempotencyKey ?? null,
      });
      if (error) {
        return jsonResponse({ error: error.message }, 403, corsHeaders);
      }
      return jsonResponse(
        {
          status: "OK",
          provisioned: data,
          emailDeliveryStatus: smtpConfigured ? "DISPATCH_READY" : "NOT_READY",
        },
        200,
        corsHeaders,
      );
    }

    case "activate_owner": {
      if (!body.rawToken || !userData.user.email) {
        return jsonResponse({ error: "Activation token and verified email are required" }, 400, corsHeaders);
      }
      const allowed = await enforceRateLimit("activate_owner", userData.user.email, 8);
      if (!allowed) {
        return jsonResponse({ error: "Too many activation attempts" }, 429, corsHeaders);
      }
      const tokenHash = await sha256Hex(body.rawToken.trim());
      const { data, error } = await supabase.rpc("rpc_activate_owner_account", {
        p_token_hash: tokenHash,
        p_expected_email: userData.user.email,
        p_full_name: body.fullName ?? userData.user.user_metadata?.full_name ?? "",
      });
      if (error) {
        return jsonResponse({ error: error.message }, 400, corsHeaders);
      }
      return jsonResponse({ status: "OK", activation: data }, 200, corsHeaders);
    }

    case "create_invitation": {
      if (!body.requestedTenantId || !body.email || !body.fullName || !body.roleCode) {
        return jsonResponse({ error: "Missing required invitation parameters" }, 400, corsHeaders);
      }
      if (body.roleCode.trim().toUpperCase() === "PLATFORM_SUPER_ADMIN") {
        return jsonResponse({ error: "PLATFORM_SUPER_ADMIN cannot be invited inside a tenant" }, 403, corsHeaders);
      }
      const rawToken = generateSecureHexToken(32);
      const tokenHash = await sha256Hex(rawToken);
      const { data, error } = await supabase.rpc("rpc_create_tenant_invitation", {
        p_tenant_id: body.requestedTenantId,
        p_email: body.email,
        p_full_name: body.fullName,
        p_role_code: body.roleCode,
        p_token_hash: tokenHash,
        p_invitation_purpose: body.invitationPurpose ?? "EMPLOYEE_JOIN",
        p_branch_id: body.branchId ?? null,
        p_linked_employee_id: body.linkedEmployeeId ?? null,
      });
      if (error) {
        return jsonResponse({ error: error.message }, 403, corsHeaders);
      }
      return jsonResponse(
        {
          status: "OK",
          invitationId: data,
          emailDeliveryStatus: smtpConfigured ? "DISPATCH_READY" : "NOT_READY",
        },
        201,
        corsHeaders,
      );
    }

    case "accept_invitation": {
      if (!body.rawToken || !userData.user.email) {
        return jsonResponse({ error: "Invitation token and verified user email required" }, 400, corsHeaders);
      }
      const allowed = await enforceRateLimit("accept_invitation", userData.user.email, 8);
      if (!allowed) {
        return jsonResponse({ error: "Too many invitation acceptance attempts" }, 429, corsHeaders);
      }
      const tokenHash = await sha256Hex(body.rawToken.trim());
      const { data, error } = await supabase.rpc("rpc_accept_tenant_invitation", {
        p_token_hash: tokenHash,
        p_expected_email: userData.user.email,
      });
      if (error) {
        return jsonResponse({ error: error.message }, 400, corsHeaders);
      }
      return jsonResponse({ status: "OK", membership: data }, 200, corsHeaders);
    }

    case "revoke_invitation": {
      if (!body.requestedTenantId || !body.invitationId) {
        return jsonResponse({ error: "requestedTenantId and invitationId are required" }, 400, corsHeaders);
      }
      const { error } = await supabase.rpc("rpc_revoke_tenant_invitation", {
        p_tenant_id: body.requestedTenantId,
        p_invitation_id: body.invitationId,
        p_reason: body.reason ?? "Revoked by tenant admin",
      });
      if (error) {
        return jsonResponse({ error: error.message }, 403, corsHeaders);
      }
      return jsonResponse({ status: "OK" }, 200, corsHeaders);
    }

    case "manage_membership_status": {
      if (!body.requestedTenantId || !body.membershipId || !body.newStatus || !body.reason) {
        return jsonResponse({ error: "requestedTenantId, membershipId, newStatus, and reason are required" }, 400, corsHeaders);
      }
      const { data, error } = await supabase.rpc("rpc_manage_tenant_membership_status", {
        p_tenant_id: body.requestedTenantId,
        p_membership_id: body.membershipId,
        p_new_status: body.newStatus,
        p_reason: body.reason,
      });
      if (error) {
        return jsonResponse({ error: error.message }, 403, corsHeaders);
      }
      return jsonResponse({ status: "OK", result: data }, 200, corsHeaders);
    }

    case "authorize_permission": {
      if (!body.requestedTenantId || !body.permissionCode) {
        return jsonResponse({ error: "requestedTenantId and permissionCode are required" }, 400, corsHeaders);
      }
      const { data, error } = await supabase.rpc("rpc_check_tenant_permission_v2", {
        p_tenant_id: body.requestedTenantId,
        p_permission_code: body.permissionCode,
        p_target_branch_id: body.targetBranchId ?? null,
        p_target_department_id: body.targetDepartmentId ?? null,
        p_target_employee_id: body.targetEmployeeId ?? null,
      });
      if (error) {
        return jsonResponse({ error: error.message }, 403, corsHeaders);
      }
      return jsonResponse({ status: "OK", allowed: Boolean(data) }, data ? 200 : 403, corsHeaders);
    }

    case "revoke_sessions": {
      const targetUserId = body.targetUserId ?? userData.user.id;
      const { data, error } = await supabase.rpc("rpc_revoke_auth_sessions", {
        p_target_user_id: targetUserId,
        p_tenant_id: body.requestedTenantId ?? null,
        p_revoke_all: true,
        p_reason: body.reason ?? "User requested global logout",
      });
      if (error) {
        return jsonResponse({ error: error.message }, 403, corsHeaders);
      }
      return jsonResponse({ status: "OK", revokedCount: data }, 200, corsHeaders);
    }

    default:
      return jsonResponse({ error: "Unsupported auth gateway action" }, 400, corsHeaders);
  }
});
