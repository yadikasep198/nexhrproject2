import test from "node:test";
import assert from "node:assert/strict";
import {
  DEV_ACCOUNT_SPECS,
  DEV_TENANT_ID,
  ISOLATED_OTHER_TENANT_ID,
  assertSafeDevEnvironment,
  generateCompliantPassword,
  provisionAndVerifyDevAccounts,
} from "./provision_dev_test_accounts.mjs";

test("blocks PRODUCTION environment and placeholder URLs unconditionally", () => {
  assert.throws(
    () =>
      assertSafeDevEnvironment({
        APP_ENVIRONMENT: "PRODUCTION",
        SUPABASE_URL: "https://prod-nexhr.supabase.co",
        SUPABASE_ANON_KEY: "anon-key",
        SUPABASE_SERVICE_ROLE_KEY: "service-role",
      }),
    /PRODUCTION_BLOCKED/,
  );

  assert.throws(
    () =>
      assertSafeDevEnvironment({
        APP_ENVIRONMENT: "DEVELOPMENT",
        SUPABASE_URL: "https://YOUR_PROJECT_REF.supabase.co",
        SUPABASE_ANON_KEY: "YOUR_SUPABASE_ANON_KEY",
        SUPABASE_SERVICE_ROLE_KEY: "service-role",
      }),
    /CONFIG_MISSING/,
  );
});

test("generates strong 20-char random passwords meeting NexHR complexity rules", () => {
  const pw1 = generateCompliantPassword(20);
  const pw2 = generateCompliantPassword(20);
  assert.equal(pw1.length, 20);
  assert.notEqual(pw1, pw2);
  assert.match(pw1, /[A-Z]/);
  assert.match(pw1, /[a-z]/);
  assert.match(pw1, /[0-9]/);
  assert.match(pw1, /[^A-Za-z0-9]/);
});

test("provisions 4 dev roles via Auth Admin API and verifies login, RBAC, and tenant isolation", async () => {
  const authUsers = new Map();
  const requests = [];

  const mockFetch = async (url, init = {}) => {
    const u = new URL(url);
    const body = init.body ? JSON.parse(init.body) : null;
    requests.push({ method: init.method ?? "GET", path: u.pathname, body });

    if (u.pathname === "/auth/v1/admin/users" && init.method === "GET") {
      return new Response(JSON.stringify({ users: [...authUsers.values()] }), { status: 200 });
    }
    if (u.pathname === "/auth/v1/admin/users" && init.method === "POST") {
      const id = `uid-${authUsers.size + 1}`;
      authUsers.set(body.email, { id, email: body.email, password: body.password });
      return new Response(JSON.stringify({ id, email: body.email }), { status: 201 });
    }
    if (u.pathname === "/rest/v1/roles") {
      const codeMatch = u.search.match(/code=eq\.([A-Z_]+)/);
      return new Response(JSON.stringify([{ id: `role-${codeMatch?.[1]}` }]), { status: 200 });
    }
    if (u.pathname === "/rest/v1/memberships") {
      return new Response(JSON.stringify([{ id: `mem-${body.user_id}` }]), { status: 201 });
    }
    if (u.pathname.startsWith("/rest/v1/")) {
      return new Response("", { status: 200 });
    }
    if (u.pathname === "/auth/v1/token") {
      const user = authUsers.get(body.email);
      if (!user || user.password !== body.password) {
        return new Response(JSON.stringify({ error: "invalid_grant" }), { status: 400 });
      }
      return new Response(
        JSON.stringify({ access_token: `jwt-${user.id}`, refresh_token: `ref-${user.id}`, user: { id: user.id } }),
        { status: 200 },
      );
    }
    if (u.pathname === "/functions/v1/nexhr-auth-gateway") {
      const authHeader = init.headers?.Authorization ?? "";
      const uid = authHeader.replace("Bearer jwt-", "");
      const specIdx = Number(uid.replace("uid-", "")) - 1;
      const spec = DEV_ACCOUNT_SPECS[specIdx];

      if (body.action === "resolve_context") {
        if (spec.roleCode === "PLATFORM_SUPER_ADMIN" && body.clientSurface !== "WEB_SUPER_ADMIN") {
          return new Response(JSON.stringify({ error: "WEB_SUPER_ADMIN only" }), { status: 403 });
        }
        return new Response(
          JSON.stringify({
            status: "OK",
            context: {
              identity_kind: spec.roleCode === "PLATFORM_SUPER_ADMIN" ? "PLATFORM_SUPER_ADMIN" : "TENANT_USER",
              active_tenant_id: spec.tenantId,
            },
          }),
          { status: 200 },
        );
      }

      if (body.action === "authorize_permission") {
        if (body.requestedTenantId === ISOLATED_OTHER_TENANT_ID || body.requestedTenantId !== DEV_TENANT_ID) {
          return new Response(JSON.stringify({ allowed: false }), { status: 403 });
        }
        const allowed =
          (spec.roleCode === "HR_ADMIN" && body.permissionCode === "employee.create") ||
          (spec.roleCode === "DEPARTMENT_MANAGER" && body.permissionCode === "leave.approve") ||
          (spec.roleCode === "EMPLOYEE" && body.permissionCode === "attendance.read.self");
        return new Response(JSON.stringify({ allowed }), { status: allowed ? 200 : 403 });
      }
    }

    return new Response("Not Found", { status: 404 });
  };

  const results = await provisionAndVerifyDevAccounts({
    env: {
      APP_ENVIRONMENT: "DEVELOPMENT",
      SUPABASE_URL: "https://dev-nexhr-sandbox.supabase.co",
      SUPABASE_ANON_KEY: "anon-dev-key",
      SUPABASE_SERVICE_ROLE_KEY: "service-role-dev-key",
    },
    fetchImpl: mockFetch,
  });

  assert.equal(results.length, 4);
  for (const r of results) {
    assert.equal(r.loginVerified, true, `Expected ${r.role} to verify cleanly: ${r.verificationDetail}`);
    assert.equal(r.password.length, 20);
  }
  assert.ok(requests.some((r) => r.path === "/auth/v1/admin/users" && r.method === "POST"));
  assert.ok(requests.some((r) => r.path === "/rest/v1/platform_super_admins"));
  assert.ok(requests.some((r) => r.path === "/rest/v1/membership_scopes"));
});
