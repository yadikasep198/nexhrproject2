#!/usr/bin/env node
/**
 * NexHR — Development-Only Supabase Auth Test Account Provisioner & Verifier
 *
 * Strictly blocked in PRODUCTION.
 * Creates/updates 4 isolated development test accounts via Supabase Auth Admin API
 * with cryptographically random generated passwords (never hardcoded, never written to APK),
 * links RBAC roles & organizational scopes in `PT Nusa Manufaktur Indonesia`,
 * and verifies live GoTrue sign-in + nexhr-auth-gateway RBAC & tenant isolation.
 *
 * Required server-side env vars (NEVER put SUPABASE_SERVICE_ROLE_KEY in root .env / Android):
 *   APP_ENVIRONMENT=DEVELOPMENT   (or LOCAL_DEV / STAGING; PRODUCTION is unconditionally rejected)
 *   SUPABASE_URL=https://<dev-project-ref>.supabase.co
 *   SUPABASE_ANON_KEY=<dev-publishable-anon-key>
 *   SUPABASE_SERVICE_ROLE_KEY=<dev-service-role-key>
 */

import crypto from "node:crypto";
import { pathToFileURL } from "node:url";

export const DEV_TENANT_ID = "11111111-1111-4111-8111-000000000001";
export const DEV_TENANT_NAME = "PT Nusa Manufaktur Indonesia";
export const ISOLATED_OTHER_TENANT_ID = "99999999-9999-4999-8999-000000000009";
export const DEV_BRANCH_HO_ID = "33333333-3333-4333-8333-000000000001";
export const DEV_BRANCH_FAC_ID = "33333333-3333-4333-8333-000000000002";
export const DEV_DEPT_PPIC_ID = "44444444-4444-4444-8444-000000000004";
export const DEV_DEPT_HRGA_ID = "44444444-4444-4444-8444-000000000007";
export const DEV_DEPT_PRD_ID = "44444444-4444-4444-8444-000000000001";

export const DEV_EMP_HR_ID = "77777777-7777-4777-8777-000000000013"; // NMI-013 Dina Permatasari (HRGA)
export const DEV_EMP_MGR_ID = "77777777-7777-4777-8777-000000000007"; // NMI-007 Siti Nurhaliza (PPIC Manager)
export const DEV_EMP_STAFF_ID = "77777777-7777-4777-8777-000000000002"; // NMI-002 Agus Pratama (PRD Operator)

const ALLOWED_DEV_ENVIRONMENTS = new Set(["LOCAL_DEV", "DEVELOPMENT", "DEV", "STAGING"]);

export const DEV_ACCOUNT_SPECS = [
  {
    key: "super_admin",
    displayRole: "Super Admin",
    roleCode: "PLATFORM_SUPER_ADMIN",
    scopeType: "PLATFORM",
    email: "dev.superadmin@nexhr-dev.local",
    fullName: "Dev Platform Super Admin",
    tenantId: null,
    tenantLabel: "Platform (Web Only — No Tenant)",
    employeeId: null,
    departmentId: null,
    branchId: null,
    allowedSurface: "WEB_SUPER_ADMIN",
  },
  {
    key: "hr_admin",
    displayRole: "HR Admin",
    roleCode: "HR_ADMIN",
    scopeType: "TENANT",
    email: "dev.hradmin@nusa-manufaktur-demo.local",
    fullName: "Dina Permatasari (Dev HR Admin)",
    tenantId: DEV_TENANT_ID,
    tenantLabel: `${DEV_TENANT_NAME} (${DEV_TENANT_ID})`,
    employeeId: DEV_EMP_HR_ID,
    departmentId: DEV_DEPT_HRGA_ID,
    branchId: DEV_BRANCH_HO_ID,
    allowedSurface: "ANDROID",
  },
  {
    key: "manager",
    displayRole: "Manager",
    roleCode: "DEPARTMENT_MANAGER",
    scopeType: "DEPARTMENT",
    email: "dev.manager@nusa-manufaktur-demo.local",
    fullName: "Siti Nurhaliza (Dev PPIC Manager)",
    tenantId: DEV_TENANT_ID,
    tenantLabel: `${DEV_TENANT_NAME} (${DEV_TENANT_ID})`,
    employeeId: DEV_EMP_MGR_ID,
    departmentId: DEV_DEPT_PPIC_ID,
    branchId: DEV_BRANCH_FAC_ID,
    allowedSurface: "ANDROID",
  },
  {
    key: "employee",
    displayRole: "Employee",
    roleCode: "EMPLOYEE",
    scopeType: "OWN_RECORDS",
    email: "dev.employee@nusa-manufaktur-demo.local",
    fullName: "Agus Pratama (Dev Employee)",
    tenantId: DEV_TENANT_ID,
    tenantLabel: `${DEV_TENANT_NAME} (${DEV_TENANT_ID})`,
    employeeId: DEV_EMP_STAFF_ID,
    departmentId: DEV_DEPT_PRD_ID,
    branchId: DEV_BRANCH_FAC_ID,
    allowedSurface: "ANDROID",
  },
];

export function generateCompliantPassword(length = 20) {
  if (length < 16) throw new Error("Dev password length must be at least 16 chars.");
  const upper = "ABCDEFGHJKLMNPQRSTUVWXYZ";
  const lower = "abcdefghijkmnopqrstuvwxyz";
  const digits = "23456789";
  const symbols = "!@#$%^&*-_+=";
  const all = upper + lower + digits + symbols;

  const chars = [
    upper[crypto.randomInt(upper.length)],
    lower[crypto.randomInt(lower.length)],
    digits[crypto.randomInt(digits.length)],
    symbols[crypto.randomInt(symbols.length)],
  ];
  while (chars.length < length) {
    chars.push(all[crypto.randomInt(all.length)]);
  }
  for (let i = chars.length - 1; i > 0; i--) {
    const j = crypto.randomInt(i + 1);
    [chars[i], chars[j]] = [chars[j], chars[i]];
  }
  return chars.join("");
}

export function assertSafeDevEnvironment(env = process.env) {
  const appEnv = (env.APP_ENVIRONMENT ?? "").trim().toUpperCase();
  if (!appEnv || appEnv === "PRODUCTION" || appEnv === "PROD") {
    throw new Error(
      `PRODUCTION_BLOCKED: Refusing to create dev test accounts when APP_ENVIRONMENT="${appEnv || "UNSET"}". Explicitly set APP_ENVIRONMENT=DEVELOPMENT or STAGING.`,
    );
  }
  if (!ALLOWED_DEV_ENVIRONMENTS.has(appEnv)) {
    throw new Error(`UNSUPPORTED_ENV: APP_ENVIRONMENT="${appEnv}" is not an allowed development environment.`);
  }
  if ((env.NODE_ENV ?? "").trim().toLowerCase() === "production" && env.ALLOW_DEV_SEED_IN_STAGING !== "true") {
    throw new Error("PRODUCTION_BLOCKED: NODE_ENV=production rejected without explicit staging guard.");
  }

  const supabaseUrl = (env.SUPABASE_URL ?? "").trim().replace(/\/+$/, "");
  const anonKey = (env.SUPABASE_ANON_KEY ?? "").trim();
  const serviceRoleKey = (env.SUPABASE_SERVICE_ROLE_KEY ?? "").trim();

  if (
    !supabaseUrl ||
    !supabaseUrl.startsWith("https://") ||
    supabaseUrl.includes("YOUR_PROJECT_REF") ||
    supabaseUrl.includes("YOUR_STAGING_PROJECT_REF")
  ) {
    throw new Error("CONFIG_MISSING: Valid HTTPS SUPABASE_URL pointing to a development/staging project is required.");
  }
  if (/\bprod\b|production/i.test(supabaseUrl)) {
    throw new Error("PRODUCTION_BLOCKED: SUPABASE_URL appears to reference a production project.");
  }
  if (!anonKey || anonKey.includes("YOUR_")) {
    throw new Error("CONFIG_MISSING: SUPABASE_ANON_KEY is required.");
  }
  if (!serviceRoleKey || serviceRoleKey.includes("YOUR_")) {
    throw new Error("CONFIG_MISSING: Server-only SUPABASE_SERVICE_ROLE_KEY is required.");
  }

  return { appEnv, supabaseUrl, anonKey, serviceRoleKey };
}

async function httpJson(fetchImpl, url, { method = "GET", headers = {}, body } = {}) {
  const res = await fetchImpl(url, {
    method,
    headers: {
      Accept: "application/json",
      ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
      ...headers,
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = { raw: text };
  }
  return { ok: res.ok, status: res.status, json };
}

async function findAuthUserByEmail(fetchImpl, cfg, email) {
  const headers = {
    apikey: cfg.serviceRoleKey,
    Authorization: `Bearer ${cfg.serviceRoleKey}`,
  };
  let page = 1;
  while (page <= 10) {
    const res = await httpJson(fetchImpl, `${cfg.supabaseUrl}/auth/v1/admin/users?page=${page}&per_page=200`, {
      headers,
    });
    if (!res.ok) {
      throw new Error(`Failed listing Supabase Auth users (HTTP ${res.status})`);
    }
    const users = res.json?.users ?? (Array.isArray(res.json) ? res.json : []);
    const hit = users.find((u) => String(u.email ?? "").toLowerCase() === email.toLowerCase());
    if (hit) return hit;
    if (users.length < 200) break;
    page += 1;
  }
  return null;
}

async function upsertDevAuthUser(fetchImpl, cfg, spec, password) {
  const headers = {
    apikey: cfg.serviceRoleKey,
    Authorization: `Bearer ${cfg.serviceRoleKey}`,
  };
  const existing = await findAuthUserByEmail(fetchImpl, cfg, spec.email);
  const metadata = {
    full_name: spec.fullName,
    dev_test_account: true,
    intended_role: spec.roleCode,
  };
  if (existing) {
    const upd = await httpJson(fetchImpl, `${cfg.supabaseUrl}/auth/v1/admin/users/${existing.id}`, {
      method: "PUT",
      headers,
      body: {
        password,
        email_confirm: true,
        user_metadata: metadata,
        app_metadata: { dev_only: true, environment: cfg.appEnv },
      },
    });
    if (!upd.ok) {
      throw new Error(`Failed updating auth user ${spec.email} (HTTP ${upd.status})`);
    }
    return upd.json?.id ?? upd.json?.user?.id ?? existing.id;
  }

  const created = await httpJson(fetchImpl, `${cfg.supabaseUrl}/auth/v1/admin/users`, {
    method: "POST",
    headers,
    body: {
      email: spec.email,
      password,
      email_confirm: true,
      user_metadata: metadata,
      app_metadata: { dev_only: true, environment: cfg.appEnv },
    },
  });
  if (!created.ok) {
    throw new Error(`Failed creating auth user ${spec.email} (HTTP ${created.status})`);
  }
  return created.json?.id ?? created.json?.user?.id;
}

async function postgrest(fetchImpl, cfg, path, { method = "POST", prefer = "return=representation", body } = {}) {
  const res = await fetchImpl(`${cfg.supabaseUrl}/rest/v1/${path}`, {
    method,
    headers: {
      apikey: cfg.serviceRoleKey,
      Authorization: `Bearer ${cfg.serviceRoleKey}`,
      "Content-Type": "application/json",
      Prefer: prefer,
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = { raw: text };
  }
  if (!res.ok) {
    throw new Error(`PostgREST ${method} ${path} failed (HTTP ${res.status}): ${JSON.stringify(json)}`);
  }
  return json;
}

async function seedRoleAndOrgStructure(fetchImpl, cfg, spec, userId) {
  await postgrest(fetchImpl, cfg, "auth_user_profiles?on_conflict=user_id", {
    prefer: "resolution=merge-duplicates,return=minimal",
    body: {
      user_id: userId,
      email: spec.email,
      full_name: spec.fullName,
      auth_state: "ACTIVE",
      account_lifecycle_status: "ACTIVE",
      email_verified_at: new Date().toISOString(),
      active_tenant_id: spec.tenantId,
    },
  });

  if (spec.roleCode === "PLATFORM_SUPER_ADMIN") {
    await postgrest(fetchImpl, cfg, "platform_super_admins?on_conflict=user_id", {
      prefer: "resolution=merge-duplicates,return=minimal",
      body: {
        user_id: userId,
        platform_role: "PLATFORM_SUPER_ADMIN",
        is_active: true,
        web_only_enforced: true,
        mfa_required: true,
        allowed_surfaces: ["WEB_SUPER_ADMIN"],
      },
    });
    return;
  }

  // Ensure RBAC roles & permissions exist for dev tenant
  await postgrest(fetchImpl, cfg, "rpc/rpc_seed_tenant_rbac_defaults", {
    prefer: "return=minimal",
    body: { p_tenant_id: spec.tenantId },
  });

  const roleRows = await postgrest(
    fetchImpl,
    cfg,
    `roles?tenant_id=eq.${spec.tenantId}&code=eq.${spec.roleCode}&select=id`,
    { method: "GET" },
  );
  if (!Array.isArray(roleRows) || roleRows.length === 0) {
    throw new Error(`Role ${spec.roleCode} not found in tenant ${spec.tenantId}`);
  }
  const roleId = roleRows[0].id;

  const memRows = await postgrest(fetchImpl, cfg, "memberships?on_conflict=tenant_id,user_id,role_id", {
    prefer: "resolution=merge-duplicates,return=representation",
    body: {
      tenant_id: spec.tenantId,
      user_id: userId,
      employee_id: spec.employeeId,
      role_id: roleId,
      is_active: true,
      is_employee_linked: Boolean(spec.employeeId),
      lifecycle_state: "ACTIVE",
      scope_type: spec.scopeType,
    },
  });
  const membershipId = memRows?.[0]?.id;

  if (spec.employeeId) {
    await postgrest(fetchImpl, cfg, `employees?id=eq.${spec.employeeId}&tenant_id=eq.${spec.tenantId}`, {
      method: "PATCH",
      prefer: "return=minimal",
      body: {
        auth_user_id: userId,
        work_email: spec.email,
      },
    });
  }

  if (membershipId && spec.scopeType === "DEPARTMENT" && spec.departmentId) {
    await postgrest(fetchImpl, cfg, "membership_scopes?on_conflict=membership_id,scope_type,scope_ref_id", {
      prefer: "resolution=merge-duplicates,return=minimal",
      body: {
        tenant_id: spec.tenantId,
        membership_id: membershipId,
        scope_type: "DEPARTMENT",
        scope_ref_id: spec.departmentId,
      },
    });
  }
}

async function verifyLoginAndRbac(fetchImpl, cfg, spec, password) {
  // 1. GoTrue Password Sign-In
  const signIn = await httpJson(fetchImpl, `${cfg.supabaseUrl}/auth/v1/token?grant_type=password`, {
    method: "POST",
    headers: { apikey: cfg.anonKey },
    body: { email: spec.email, password },
  });
  const accessToken = signIn.json?.access_token;
  if (!signIn.ok || !accessToken) {
    return { ok: false, detail: `GoTrue login failed (HTTP ${signIn.status})` };
  }

  const gatewayHeaders = {
    apikey: cfg.anonKey,
    Authorization: `Bearer ${accessToken}`,
  };

  if (spec.roleCode === "PLATFORM_SUPER_ADMIN") {
    // Must be BLOCKED on Android and ALLOWED on WEB_SUPER_ADMIN
    const androidCtx = await httpJson(fetchImpl, `${cfg.supabaseUrl}/functions/v1/nexhr-auth-gateway`, {
      method: "POST",
      headers: gatewayHeaders,
      body: { action: "resolve_context", clientSurface: "ANDROID" },
    });
    const webCtx = await httpJson(fetchImpl, `${cfg.supabaseUrl}/functions/v1/nexhr-auth-gateway`, {
      method: "POST",
      headers: gatewayHeaders,
      body: { action: "resolve_context", clientSurface: "WEB_SUPER_ADMIN" },
    });
    const androidBlocked = androidCtx.status === 403;
    const webAllowed = webCtx.ok && webCtx.json?.context?.identity_kind === "PLATFORM_SUPER_ADMIN";
    return {
      ok: androidBlocked && webAllowed,
      detail: `GoTrue OK; Android=${androidBlocked ? "BLOCKED(403)" : "FAIL"}; Web=${webAllowed ? "ALLOWED" : "FAIL"}`,
    };
  }

  // 2. Context Resolution for Tenant User
  const ctxRes = await httpJson(fetchImpl, `${cfg.supabaseUrl}/functions/v1/nexhr-auth-gateway`, {
    method: "POST",
    headers: gatewayHeaders,
    body: {
      action: "resolve_context",
      clientSurface: "ANDROID",
      requestedTenantId: spec.tenantId,
    },
  });
  if (!ctxRes.ok) {
    return { ok: false, detail: `resolve_context failed (HTTP ${ctxRes.status})` };
  }

  // 3. Cross-Tenant Isolation Check (must deny unassigned tenant)
  const crossTenantRes = await httpJson(fetchImpl, `${cfg.supabaseUrl}/functions/v1/nexhr-auth-gateway`, {
    method: "POST",
    headers: gatewayHeaders,
    body: {
      action: "authorize_permission",
      clientSurface: "ANDROID",
      requestedTenantId: ISOLATED_OTHER_TENANT_ID,
      permissionCode: "employee.read.self",
    },
  });

  // 4. Positive Role Permission Check inside assigned dev tenant
  const expectedPerm =
    spec.roleCode === "HR_ADMIN"
      ? "employee.create"
      : spec.roleCode === "DEPARTMENT_MANAGER"
        ? "leave.approve"
        : "attendance.read.self";
  const positivePerm = await httpJson(fetchImpl, `${cfg.supabaseUrl}/functions/v1/nexhr-auth-gateway`, {
    method: "POST",
    headers: gatewayHeaders,
    body: {
      action: "authorize_permission",
      clientSurface: "ANDROID",
      requestedTenantId: spec.tenantId,
      permissionCode: expectedPerm,
      targetDepartmentId: spec.departmentId ?? undefined,
      targetEmployeeId: spec.employeeId ?? undefined,
    },
  });

  // 5. Negative Least-Privilege Check for Employee / Manager
  let leastPrivilegeOk = true;
  if (spec.roleCode !== "HR_ADMIN") {
    const deniedPerm = await httpJson(fetchImpl, `${cfg.supabaseUrl}/functions/v1/nexhr-auth-gateway`, {
      method: "POST",
      headers: gatewayHeaders,
      body: {
        action: "authorize_permission",
        clientSurface: "ANDROID",
        requestedTenantId: spec.tenantId,
        permissionCode: "payroll.manage",
      },
    });
    leastPrivilegeOk = deniedPerm.status === 403 || deniedPerm.json?.allowed === false;
  }

  const tenantIsolated = crossTenantRes.status === 403 || crossTenantRes.json?.allowed === false;
  const rbacOk = positivePerm.ok && positivePerm.json?.allowed === true && leastPrivilegeOk;
  return {
    ok: tenantIsolated && rbacOk,
    detail: `GoTrue OK; RBAC(${expectedPerm})=${rbacOk ? "PASS" : "FAIL"}; CrossTenant=${tenantIsolated ? "DENIED" : "LEAK"}`,
  };
}

export async function provisionAndVerifyDevAccounts({
  env = process.env,
  fetchImpl = globalThis.fetch,
  passwordGenerator = generateCompliantPassword,
} = {}) {
  const cfg = assertSafeDevEnvironment(env);
  const results = [];

  for (const spec of DEV_ACCOUNT_SPECS) {
    const password = passwordGenerator(20);
    const userId = await upsertDevAuthUser(fetchImpl, cfg, spec, password);
    await seedRoleAndOrgStructure(fetchImpl, cfg, spec, userId);
    const verification = await verifyLoginAndRbac(fetchImpl, cfg, spec, password);
    results.push({
      role: spec.displayRole,
      roleCode: spec.roleCode,
      email: spec.email,
      password,
      tenant: spec.tenantLabel,
      loginVerified: verification.ok,
      verificationDetail: verification.detail,
    });
  }

  return results;
}

const isCliEntry = process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;
if (isCliEntry) {
  provisionAndVerifyDevAccounts()
    .then((rows) => {
      console.log("\n=== NexHR Dev-Only Test Account Verification ===");
      console.log("| Role | Email | Password | Tenant | Verification |");
      console.log("|---|---|---|---|---|");
      for (const r of rows) {
        console.log(
          `| ${r.role} (${r.roleCode}) | ${r.email} | ${r.password} | ${r.tenant} | ${r.loginVerified ? "PASS" : "FAIL"}: ${r.verificationDetail} |`,
        );
      }
      if (rows.some((r) => !r.loginVerified)) process.exitCode = 1;
    })
    .catch((err) => {
      console.error(err instanceof Error ? err.message : String(err));
      process.exitCode = 2;
    });
}
