#!/usr/bin/env node
/**
 * Development-only bulk provisioning for the 20 synthetic NexHR employee records.
 * Never run against production. Service-role key is accepted only from a server-side
 * environment (GitHub Actions secret); never embed it in Android or commit it.
 */
import crypto from "node:crypto";
import { writeFile } from "node:fs/promises";

const TENANT_ID = "11111111-1111-4111-8111-000000000001";
const EXPECTED_PROJECT_REF = "pricdgevhptjhdyiixdj";
const ROLE_CODE = "EMPLOYEE";

function password() {
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%^&*-_+=";
  const required = ["ABCDEFGHJKLMNPQRSTUVWXYZ", "abcdefghijkmnopqrstuvwxyz", "23456789", "!@#$%^&*-_+="];
  const chars = required.map((s) => s[crypto.randomInt(s.length)]);
  while (chars.length < 24) chars.push(alphabet[crypto.randomInt(alphabet.length)]);
  for (let i = chars.length - 1; i > 0; i--) {
    const j = crypto.randomInt(i + 1);
    [chars[i], chars[j]] = [chars[j], chars[i]];
  }
  return chars.join("");
}

const env = process.env;
const url = (env.SUPABASE_URL || "").replace(/\/+$/, "");
const anon = env.SUPABASE_ANON_KEY || "";
const service = env.SUPABASE_SERVICE_ROLE_KEY || "";
if (env.APP_ENVIRONMENT !== "DEVELOPMENT") throw new Error("Blocked: APP_ENVIRONMENT must equal DEVELOPMENT.");
if (new URL(url).hostname !== `${EXPECTED_PROJECT_REF}.supabase.co`) throw new Error("Blocked: Supabase project ref does not match the approved development project.");
if (!anon || !service) throw new Error("Missing Supabase anon or service-role key.");

async function request(path, { method = "GET", body, admin = true, prefer } = {}) {
  const headers = {
    apikey: admin ? service : anon,
    Authorization: `Bearer ${admin ? service : anon}`,
    ...(body === undefined ? {} : { "Content-Type": "application/json" }),
    ...(prefer ? { Prefer: prefer } : {}),
  };
  const res = await fetch(`${url}${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const raw = await res.text();
  let data;
  try { data = raw ? JSON.parse(raw) : null; } catch { data = raw; }
  if (!res.ok) throw new Error(`${method} ${path} failed (HTTP ${res.status})`);
  return data;
}

async function findUser(email) {
  for (let page = 1; page <= 10; page++) {
    const data = await request(`/auth/v1/admin/users?page=${page}&per_page=200`);
    const users = data?.users || [];
    const found = users.find((u) => (u.email || "").toLowerCase() === email.toLowerCase());
    if (found) return found;
    if (users.length < 200) break;
  }
  return null;
}

await request("/rest/v1/rpc/rpc_seed_tenant_rbac_defaults", {
  method: "POST", body: { p_tenant_id: TENANT_ID }, prefer: "return=minimal",
});
const employees = await request(`/rest/v1/employees?tenant_id=eq.${TENANT_ID}&is_active=eq.true&is_synthetic_demo=eq.true&select=id,employee_code,full_name,work_email,department_id,branch_id&order=employee_code.asc`);
if (!Array.isArray(employees) || employees.length !== 20) {
  throw new Error(`Safety stop: expected exactly 20 active synthetic employees; found ${employees?.length ?? "unknown"}.`);
}
const roles = await request(`/rest/v1/roles?tenant_id=eq.${TENANT_ID}&code=eq.${ROLE_CODE}&is_active=eq.true&select=id`);
if (!roles?.[0]?.id) throw new Error("Canonical EMPLOYEE role missing.");

const credentials = [];
for (const employee of employees) {
  if (!employee.work_email || !employee.id) throw new Error(`Missing employee identity fields for ${employee.employee_code || "unknown"}.`);
  const email = employee.work_email.toLowerCase();
  const pass = password();
  const metadata = { full_name: employee.full_name, dev_test_account: true, employee_code: employee.employee_code, intended_role: ROLE_CODE };
  const existing = await findUser(email);
  let user;
  if (existing) {
    user = await request(`/auth/v1/admin/users/${existing.id}`, {
      method: "PUT", body: { password: pass, email_confirm: true, user_metadata: metadata, app_metadata: { dev_only: true, environment: "DEVELOPMENT" } },
    });
  } else {
    user = await request("/auth/v1/admin/users", {
      method: "POST", body: { email, password: pass, email_confirm: true, user_metadata: metadata, app_metadata: { dev_only: true, environment: "DEVELOPMENT" } },
    });
  }
  const userId = user?.id || user?.user?.id || existing?.id;
  if (!userId) throw new Error(`Auth user ID missing for ${employee.employee_code}.`);

  await request("/rest/v1/auth_user_profiles?on_conflict=user_id", {
    method: "POST", prefer: "resolution=merge-duplicates,return=minimal",
    body: { user_id: userId, email, full_name: employee.full_name, auth_state: "ACTIVE", account_lifecycle_status: "ACTIVE", email_verified_at: new Date().toISOString(), active_tenant_id: TENANT_ID },
  });
  const memberships = await request("/rest/v1/memberships?on_conflict=tenant_id,user_id,role_id", {
    method: "POST", prefer: "resolution=merge-duplicates,return=representation",
    body: { tenant_id: TENANT_ID, user_id: userId, employee_id: employee.id, role_id: roles[0].id, is_active: true, is_employee_linked: true, lifecycle_state: "ACTIVE", scope_type: "OWN_RECORDS" },
  });
  if (!Array.isArray(memberships) || !memberships[0]?.id) throw new Error(`Membership not confirmed for ${employee.employee_code}.`);
  await request(`/rest/v1/employees?id=eq.${employee.id}&tenant_id=eq.${TENANT_ID}`, {
    method: "PATCH", prefer: "return=minimal", body: { auth_user_id: userId, work_email: email, auth_account_status: "ACTIVE", account_linked_at: new Date().toISOString() },
  });

  const login = await request("/auth/v1/token?grant_type=password", {
    method: "POST", admin: false, body: { email, password: pass },
  });
  if (!login?.access_token) throw new Error(`Login verification failed for ${employee.employee_code}.`);
  const ctx = await fetch(`${url}/functions/v1/nexhr-auth-gateway`, {
    method: "POST",
    headers: { apikey: anon, Authorization: `Bearer ${login.access_token}`, "Content-Type": "application/json" },
    body: JSON.stringify({ action: "resolve_context", clientSurface: "ANDROID", requestedTenantId: TENANT_ID }),
  });
  let contextPayload;
  try {
    contextPayload = await ctx.json();
  } catch {
    throw new Error(`Auth gateway returned invalid JSON for ${employee.employee_code} (HTTP ${ctx.status}).`);
  }
  if (!ctx.ok || contextPayload?.status !== "OK" || contextPayload?.context == null) {
    throw new Error(`Auth gateway context verification failed for ${employee.employee_code} (HTTP ${ctx.status}, status ${contextPayload?.status || "missing"}).`);
  }
  credentials.push({ employee_code: employee.employee_code, full_name: employee.full_name, email, password: pass, role: ROLE_CODE, user_id: userId, login_verified: true, context_verified: true, tenant_id: TENANT_ID });
}

await writeFile("nexhr-dev-employee-credentials.json", JSON.stringify({
  generated_at: new Date().toISOString(),
  environment: "DEVELOPMENT",
  tenant: "PT Nusa Manufaktur Indonesia",
  notice: "Synthetic development credentials. Rotate before any production use.",
  accounts: credentials,
}, null, 2), { mode: 0o600 });
console.log(`Provisioned and login-verified ${credentials.length} synthetic employee accounts. Credentials are in a short-retention workflow artifact; passwords were not printed.`);
