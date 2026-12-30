package com.example

import com.example.core.auth.AuthBackendMode
import com.example.core.auth.AuthClientSurface
import com.example.core.auth.AuthErrorCategory
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.auth.AuthenticationState
import com.example.core.auth.IamModuleResource
import com.example.core.auth.IamPermissionAction
import com.example.core.auth.IamScopeLevel
import com.example.core.auth.InMemoryEncryptedAuthSessionStore
import com.example.core.auth.InvitationPurpose
import com.example.core.auth.MembershipLifecycleState
import com.example.core.auth.NexAuthRouteGuard
import com.example.core.auth.NexDashboardTarget
import com.example.core.auth.NexProtectedRoute
import com.example.core.auth.RouteAuthorizationResult
import com.example.core.auth.SupabaseAuthHttpDataSource
import com.example.core.auth.SupabaseNexAuthRepository
import com.example.core.auth.UnifiedIamDirectoryState
import com.example.core.auth.UnifiedIamEngine
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.feature.tenant.orgbuilder.data.PtNusaManufakturDemoSeed
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies NexHR authentication configuration readiness, fail-closed unconfigured behavior,
 * 4-role dev test account login + RBAC + tenant isolation (Super Admin, HR Admin, Manager, Employee)
 * bound to isolated development tenant `PT Nusa Manufaktur Indonesia`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexPhase01DevAuthAuditVerificationTest {

  private val devTenantId = PtNusaManufakturDemoSeed.DEMO_TENANT_ID
  private val otherTenantId = "99999999-9999-4999-8999-000000000009"
  private val baseNow = 1_767_100_000_000L

  @Test
  fun live_supabase_runtime_config_is_unconfigured_in_default_repo_and_fails_closed() = runBlocking {
    val cfg = SupabaseConfig(projectUrl = "", publishableAnonKey = "")
    assertFalse("Explicitly empty runtime config must remain unconfigured", cfg.isConfigured)

    val repo = SupabaseNexAuthRepository(configProvider = { cfg })
    assertEquals(AuthBackendMode.BLOCKED_NOT_CONFIGURED, repo.mode)

    val restored = repo.restoreSession()
    assertTrue(restored is AuthenticationState.Unauthenticated)
    assertTrue((restored as AuthenticationState.Unauthenticated).message.orEmpty().contains("BLOCKED"))

    val loginAttempt = repo.signIn("dev.employee@nusa-manufaktur-demo.local", "AnyDevPass#12345")
    assertTrue(loginAttempt is AuthenticationState.AuthorizationFailed)
    assertEquals(
      AuthErrorCategory.BACKEND_NOT_CONFIGURED,
      (loginAttempt as AuthenticationState.AuthorizationFailed).category,
    )
  }

  @Test
  fun dev_roles_super_admin_hr_admin_manager_employee_verify_login_rbac_and_tenant_isolation() {
    val engine = UnifiedIamEngine(sessionLifetimeMs = 3_600_000L)
    var dir = UnifiedIamDirectoryState()

    // 1. Register isolated dev tenant Owner to issue invitations in devTenantId
    val regDev =
      engine.submitCompanyOwnerRegistration(
        state = dir,
        legalCompanyName = PtNusaManufakturDemoSeed.DEMO_COMPANY_NAME,
        displayCompanyName = PtNusaManufakturDemoSeed.DEMO_COMPANY_NAME,
        ownerEmail = "dev.owner@nusa-manufaktur-demo.local",
        ownerFullName = "Dev Tenant Owner",
        rawPassword = "DevOwner#Nmi2026!Secure",
        nowEpochMs = baseNow,
      ).getOrThrow()
    dir =
      engine.verifyAndProvisionCompanyOwner(
        state = regDev.first,
        applicationId = regDev.second.applicationId,
        tenantId = devTenantId,
        nowEpochMs = baseNow + 1000L,
      ).getOrThrow().state

    // Secondary isolated tenant (Tenant B) to verify cross-tenant isolation
    val regOther =
      engine.submitCompanyOwnerRegistration(
        state = dir,
        legalCompanyName = "PT Isolasi Dev Tenant B",
        displayCompanyName = "PT Isolasi B",
        ownerEmail = "owner@isolasi-b.local",
        ownerFullName = "Owner Tenant B",
        rawPassword = "DevOther#TenantB2026!",
        nowEpochMs = baseNow + 2000L,
      ).getOrThrow()
    dir =
      engine.verifyAndProvisionCompanyOwner(
        state = regOther.first,
        applicationId = regOther.second.applicationId,
        tenantId = otherTenantId,
        nowEpochMs = baseNow + 3000L,
      ).getOrThrow().state

    // 2. Super Admin (Platform Web-Only)
    dir =
      engine.registerWebPlatformSuperAdmin(
        state = dir,
        userId = "dev-auth-superadmin",
        email = "dev.superadmin@nexhr-dev.local",
        fullName = "Dev Platform Super Admin",
        rawPassword = "DevSuper#Admin2026!Test",
        nowEpochMs = baseNow + 4000L,
      ).getOrThrow()

    val ownerSession =
      engine.loginWithEmailPassword(
        state = dir,
        email = "dev.owner@nusa-manufaktur-demo.local",
        rawPassword = "DevOwner#Nmi2026!Secure",
        surface = AuthClientSurface.ANDROID,
        preferredTenantId = devTenantId,
        nowEpochMs = baseNow + 5000L,
      ).getOrThrow().also { dir = it.state }.session

    // 3. HR Admin in devTenantId
    val hrInv =
      engine.createInvitation(
        state = dir,
        actorSession = ownerSession,
        tenantId = devTenantId,
        recipientEmail = "dev.hradmin@nusa-manufaktur-demo.local",
        fullName = "Dina Permatasari",
        assignedRole = NexRole.HR_ADMIN,
        purpose = InvitationPurpose.TENANT_ADMIN_JOIN,
        linkedEmployeeId = "77777777-7777-4777-8777-000000000013",
        nowEpochMs = baseNow + 6000L,
      ).getOrThrow()
    dir =
      engine.acceptInvitation(
        state = hrInv.state,
        rawToken = hrInv.rawTokenForSecureDelivery,
        claimingEmail = "dev.hradmin@nusa-manufaktur-demo.local",
        newPasswordIfFirstAccount = "DevHr#Nmi2026!Pass",
        nowEpochMs = baseNow + 7000L,
      ).getOrThrow().first

    // 4. Manager (DEPARTMENT_MANAGER scoped to PPIC)
    val mgrInv =
      engine.createInvitation(
        state = dir,
        actorSession = ownerSession,
        tenantId = devTenantId,
        recipientEmail = "dev.manager@nusa-manufaktur-demo.local",
        fullName = "Siti Nurhaliza",
        assignedRole = NexRole.DEPARTMENT_MANAGER,
        purpose = InvitationPurpose.EMPLOYEE_JOIN,
        scopedDepartmentIds = setOf("44444444-4444-4444-8444-000000000004"),
        linkedEmployeeId = "77777777-7777-4777-8777-000000000007",
        nowEpochMs = baseNow + 8000L,
      ).getOrThrow()
    dir =
      engine.acceptInvitation(
        state = mgrInv.state,
        rawToken = mgrInv.rawTokenForSecureDelivery,
        claimingEmail = "dev.manager@nusa-manufaktur-demo.local",
        newPasswordIfFirstAccount = "DevMgr#Nmi2026!Pass",
        nowEpochMs = baseNow + 9000L,
      ).getOrThrow().first

    // 5. Employee (OWN_RECORDS)
    val empInv =
      engine.createInvitation(
        state = dir,
        actorSession = ownerSession,
        tenantId = devTenantId,
        recipientEmail = "dev.employee@nusa-manufaktur-demo.local",
        fullName = "Agus Pratama",
        assignedRole = NexRole.EMPLOYEE,
        purpose = InvitationPurpose.EMPLOYEE_JOIN,
        linkedEmployeeId = "77777777-7777-4777-8777-000000000002",
        nowEpochMs = baseNow + 10_000L,
      ).getOrThrow()
    dir =
      engine.acceptInvitation(
        state = empInv.state,
        rawToken = empInv.rawTokenForSecureDelivery,
        claimingEmail = "dev.employee@nusa-manufaktur-demo.local",
        newPasswordIfFirstAccount = "DevEmp#Nmi2026!Pass",
        nowEpochMs = baseNow + 11_000L,
      ).getOrThrow().first

    val verifyAt = baseNow + 12_000L

    // Verify Super Admin: blocked on ANDROID, allowed on WEB_PLATFORM_SUPER_ADMIN
    val saAndroid =
      engine.loginWithEmailPassword(
        state = dir,
        email = "dev.superadmin@nexhr-dev.local",
        rawPassword = "DevSuper#Admin2026!Test",
        surface = AuthClientSurface.ANDROID,
        nowEpochMs = verifyAt,
      )
    assertTrue(saAndroid.isFailure)
    val saWeb =
      engine.loginWithEmailPassword(
        state = dir,
        email = "dev.superadmin@nexhr-dev.local",
        rawPassword = "DevSuper#Admin2026!Test",
        surface = AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN,
        nowEpochMs = verifyAt,
      ).getOrThrow().also { dir = it.state }.session
    assertTrue(
      engine.authorizeAction(
        session = saWeb,
        targetTenantId = null,
        resource = IamModuleResource.PLATFORM_OPERATIONS,
        action = IamPermissionAction.MANAGE,
        nowEpochMs = verifyAt,
      ).isSuccess,
    )
    assertTrue(
      NexAuthRouteGuard.authorize(AuthenticationState.Authenticated(saWeb), NexProtectedRoute.DASHBOARD_HOME, verifyAt)
        is RouteAuthorizationResult.BlockedPlatformSurface,
    )

    // Verify HR Admin login, RBAC & tenant isolation
    val hrSession =
      engine.loginWithEmailPassword(
        state = dir,
        email = "dev.hradmin@nusa-manufaktur-demo.local",
        rawPassword = "DevHr#Nmi2026!Pass",
        surface = AuthClientSurface.ANDROID,
        nowEpochMs = verifyAt,
      ).getOrThrow().also { dir = it.state }.session
    assertEquals(devTenantId, hrSession.activeTenantId)
    val hrDash = NexAuthRouteGuard.authorize(AuthenticationState.Authenticated(hrSession), NexProtectedRoute.HR_WORKSPACE, verifyAt)
    assertTrue(hrDash is RouteAuthorizationResult.Allowed)
    assertEquals(NexDashboardTarget.HR_DASHBOARD, (hrDash as RouteAuthorizationResult.Allowed).dashboardTarget)
    assertTrue(engine.authorizeAction(hrSession, devTenantId, IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.CREATE, nowEpochMs = verifyAt).isSuccess)
    assertTrue(engine.authorizeAction(hrSession, otherTenantId, IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.VIEW, nowEpochMs = verifyAt).isFailure)
    assertTrue(NexAuthRouteGuard.authorize(AuthenticationState.Authenticated(hrSession), NexProtectedRoute.PAYROLL_WORKSPACE, verifyAt) is RouteAuthorizationResult.AccessDenied)

    // Verify Manager login, department-scoped RBAC & tenant isolation
    val mgrSession =
      engine.loginWithEmailPassword(
        state = dir,
        email = "dev.manager@nusa-manufaktur-demo.local",
        rawPassword = "DevMgr#Nmi2026!Pass",
        surface = AuthClientSurface.ANDROID,
        nowEpochMs = verifyAt,
      ).getOrThrow().also { dir = it.state }.session
    assertEquals(devTenantId, mgrSession.activeTenantId)
    val mgrDash = NexAuthRouteGuard.authorize(AuthenticationState.Authenticated(mgrSession), NexProtectedRoute.MANAGER_WORKSPACE, verifyAt)
    assertTrue(mgrDash is RouteAuthorizationResult.Allowed)
    assertEquals(NexDashboardTarget.MANAGER_DASHBOARD, (mgrDash as RouteAuthorizationResult.Allowed).dashboardTarget)
    assertTrue(
      engine.authorizeAction(
        mgrSession,
        devTenantId,
        IamModuleResource.LEAVE,
        IamPermissionAction.APPROVE,
        targetDepartmentId = "44444444-4444-4444-8444-000000000004",
        nowEpochMs = verifyAt,
      ).isSuccess,
    )
    assertTrue(
      engine.authorizeAction(
        mgrSession,
        devTenantId,
        IamModuleResource.LEAVE,
        IamPermissionAction.APPROVE,
        targetDepartmentId = "44444444-4444-4444-8444-000000000001",
        nowEpochMs = verifyAt,
      ).isFailure,
    )
    assertTrue(engine.authorizeAction(mgrSession, otherTenantId, IamModuleResource.LEAVE, IamPermissionAction.APPROVE, nowEpochMs = verifyAt).isFailure)

    // Verify Employee login, OWN_RECORDS least-privilege RBAC & tenant isolation
    val empSession =
      engine.loginWithEmailPassword(
        state = dir,
        email = "dev.employee@nusa-manufaktur-demo.local",
        rawPassword = "DevEmp#Nmi2026!Pass",
        surface = AuthClientSurface.ANDROID,
        nowEpochMs = verifyAt,
      ).getOrThrow().also { dir = it.state }.session
    assertEquals(devTenantId, empSession.activeTenantId)
    val empDash = NexAuthRouteGuard.authorize(AuthenticationState.Authenticated(empSession), NexProtectedRoute.DASHBOARD_HOME, verifyAt)
    assertTrue(empDash is RouteAuthorizationResult.Allowed)
    assertEquals(NexDashboardTarget.EMPLOYEE_DASHBOARD, (empDash as RouteAuthorizationResult.Allowed).dashboardTarget)
    assertTrue(
      engine.authorizeAction(
        empSession,
        devTenantId,
        IamModuleResource.ATTENDANCE,
        IamPermissionAction.CREATE,
        targetOwnerEmployeeId = "77777777-7777-4777-8777-000000000002",
        nowEpochMs = verifyAt,
      ).isSuccess,
    )
    assertTrue(
      engine.authorizeAction(
        empSession,
        devTenantId,
        IamModuleResource.ATTENDANCE,
        IamPermissionAction.CREATE,
        targetOwnerEmployeeId = "77777777-7777-4777-8777-000000000007",
        nowEpochMs = verifyAt,
      ).isFailure,
    )
    assertTrue(NexAuthRouteGuard.authorize(AuthenticationState.Authenticated(empSession), NexProtectedRoute.HR_WORKSPACE, verifyAt) is RouteAuthorizationResult.AccessDenied)
    assertTrue(NexAuthRouteGuard.authorize(AuthenticationState.Authenticated(empSession), NexProtectedRoute.MANAGER_WORKSPACE, verifyAt) is RouteAuthorizationResult.AccessDenied)
    assertTrue(NexAuthRouteGuard.authorize(AuthenticationState.Authenticated(empSession), NexProtectedRoute.TENANT_ADMIN_CONSOLE, verifyAt) is RouteAuthorizationResult.AccessDenied)
    assertTrue(engine.switchActiveTenant(dir, empSession.sessionId, otherTenantId, verifyAt).isFailure)
  }

  @Test
  fun live_supabase_http_repository_resolves_hr_manager_employee_and_blocks_super_admin_on_android() = runBlocking {
    val devCfg =
      SupabaseConfig(
        projectUrl = "https://dev-nexhr-sandbox.supabase.co",
        publishableAnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiJ9.devsig",
      )
    val roleByEmail =
      mapOf(
        "dev.hradmin@nusa-manufaktur-demo.local" to Pair("HR_ADMIN", IamScopeLevel.TENANT.name),
        "dev.manager@nusa-manufaktur-demo.local" to Pair("DEPARTMENT_MANAGER", IamScopeLevel.DEPARTMENT.name),
        "dev.employee@nusa-manufaktur-demo.local" to Pair("EMPLOYEE", IamScopeLevel.OWN_RECORDS.name),
      )

    val transport =
      object : AuthHttpTransport {
        override suspend fun request(
          method: String,
          url: String,
          headers: Map<String, String>,
          jsonBody: String?,
        ): AuthHttpResponse {
          if (url.endsWith("/auth/v1/token?grant_type=password")) {
            val email = Regex(""""email"\s*:\s*"([^"]+)"""").find(jsonBody.orEmpty())?.groupValues?.get(1).orEmpty()
            return AuthHttpResponse(
              200,
              """{"access_token":"tok-$email","refresh_token":"ref-$email","expires_in":3600,"user":{"id":"uid-$email","email":"$email"}}""",
            )
          }
          if (url.endsWith("/functions/v1/nexhr-auth-gateway")) {
            val bearer = headers["Authorization"].orEmpty().removePrefix("Bearer tok-")
            if (bearer == "dev.superadmin@nexhr-dev.local") {
              return AuthHttpResponse(403, """{"error":"PLATFORM_SUPER_ADMIN is strictly Web-Only"}""")
            }
            val (roleCode, scopeType) = roleByEmail[bearer] ?: ("EMPLOYEE" to "OWN_RECORDS")
            return AuthHttpResponse(
              200,
              """
              {
                "status": "OK",
                "context": {
                  "user_id": "uid-$bearer",
                  "email": "$bearer",
                  "identity_kind": "TENANT_USER",
                  "active_tenant_id": "$devTenantId",
                  "memberships": [{
                    "membership_id": "mem-$roleCode",
                    "tenant_id": "$devTenantId",
                    "tenant_name": "${PtNusaManufakturDemoSeed.DEMO_COMPANY_NAME}",
                    "tenant_status": "ACTIVE",
                    "role_code": "$roleCode",
                    "scope_type": "$scopeType",
                    "lifecycle_state": "${MembershipLifecycleState.ACTIVE.name}",
                    "permission_epoch": 1
                  }]
                }
              }
              """.trimIndent(),
            )
          }
          return AuthHttpResponse(404, "{}")
        }
      }

    val ds = SupabaseAuthHttpDataSource(configProvider = { devCfg }, transport = transport)

    for ((email, pair) in roleByEmail) {
      val repo = SupabaseNexAuthRepository(configProvider = { devCfg }, dataSource = ds, sessionStore = InMemoryEncryptedAuthSessionStore())
      val state = repo.signIn(email, "Generated#20CharDevPwd!")
      assertTrue("Expected Authenticated for $email, got $state", state is AuthenticationState.Authenticated)
      val mem = (state as AuthenticationState.Authenticated).session.activeMembership!!
      assertEquals(devTenantId, mem.tenantId)
      assertEquals(pair.first, mem.role.name)
    }

    val saRepo = SupabaseNexAuthRepository(configProvider = { devCfg }, dataSource = ds, sessionStore = InMemoryEncryptedAuthSessionStore())
    val saState = saRepo.signIn("dev.superadmin@nexhr-dev.local", "Generated#20CharDevPwd!")
    assertTrue(saState is AuthenticationState.AuthorizationFailed)
    assertEquals(
      AuthErrorCategory.PLATFORM_ADMIN_BLOCKED,
      (saState as AuthenticationState.AuthorizationFailed).category,
    )
  }
}
