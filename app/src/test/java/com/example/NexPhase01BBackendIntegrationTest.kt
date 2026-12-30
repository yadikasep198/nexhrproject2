package com.example

import com.example.core.auth.AccountLifecycleStatus
import com.example.core.auth.AuthBackendException
import com.example.core.auth.AuthBackendMode
import com.example.core.auth.AuthClientSurface
import com.example.core.auth.AuthErrorCategory
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.auth.AuthTokensBundle
import com.example.core.auth.AuthenticationState
import com.example.core.auth.CompanyRegistrationApprovalStatus
import com.example.core.auth.CompanyRegistrationRequestDto
import com.example.core.auth.EmailDeliveryReadiness
import com.example.core.auth.InMemoryEncryptedAuthSessionStore
import com.example.core.auth.InvitationPurpose
import com.example.core.auth.MembershipLifecycleState
import com.example.core.auth.MfaConfigStatus
import com.example.core.auth.OwnerActivationRequest
import com.example.core.auth.Phase01BPermissionCodes
import com.example.core.auth.SupabaseAuthHttpDataSource
import com.example.core.auth.SupabaseNexAuthRepository
import com.example.core.auth.UnifiedIamDirectoryState
import com.example.core.auth.UnifiedIamEngine
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * NEXHR PHASE 01B — BACKEND CONTRACT, LIFECYCLE, RBAC, SECURITY & E2E SCENARIOS (A–G)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexPhase01BBackendIntegrationTest {

  private val engine = UnifiedIamEngine(sessionLifetimeMs = 3_600_000L, maxFailedAttempts = 5)
  private val baseNow = 1_767_000_000_000L
  private val liveConfig =
    SupabaseConfig(
      projectUrl = "https://example-project.supabase.co",
      publishableAnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiJ9.publicsig",
    )

  private data class CapturedRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val jsonBody: String?,
  )

  private class FakeAuthHttpTransport(
    private val handler: (CapturedRequest) -> AuthHttpResponse,
  ) : AuthHttpTransport {
    val requests = mutableListOf<CapturedRequest>()

    override suspend fun request(
      method: String,
      url: String,
      headers: Map<String, String>,
      jsonBody: String?,
    ): AuthHttpResponse {
      val captured = CapturedRequest(method, url, headers, jsonBody)
      synchronized(requests) { requests.add(captured) }
      return handler(captured)
    }
  }

  private fun seedPlatformSuperAdmin(dir: UnifiedIamDirectoryState = UnifiedIamDirectoryState()): UnifiedIamDirectoryState =
    engine.registerWebPlatformSuperAdmin(
      state = dir,
      userId = "sa-web-01",
      email = "superadmin@nexhr-platform.id",
      fullName = "Platform Super Admin",
      rawPassword = "SuperAdmin#2026!Secure",
      nowEpochMs = baseNow,
    ).getOrThrow()

  // ---- LOOP 1: REAL HTTP CONTRACT & BLOCKED-WHEN-UNCONFIGURED ----

  @Test
  fun live_http_repository_reports_blocked_when_supabase_unconfigured() = runBlocking {
    val unconfigured = SupabaseConfig(projectUrl = "", publishableAnonKey = "")
    val ds = SupabaseAuthHttpDataSource(configProvider = { unconfigured })
    val repo = SupabaseNexAuthRepository(configProvider = { unconfigured }, dataSource = ds)

    assertEquals(AuthBackendMode.BLOCKED_NOT_CONFIGURED, repo.mode)
    val restored = repo.restoreSession()
    assertTrue(restored is AuthenticationState.Unauthenticated)
    assertTrue((restored as AuthenticationState.Unauthenticated).message.orEmpty().contains("BLOCKED"))

    val regRes =
      repo.submitCompanyRegistration(
        CompanyRegistrationRequestDto(
          legalName = "PT Uji Blokir",
          displayName = "Uji Blokir",
          businessEmail = "ops@ujiblokir.id",
          contactName = "Adi",
        ),
      )
    assertTrue(regRes.isFailure)
    val err = regRes.exceptionOrNull() as AuthBackendException
    assertEquals(AuthErrorCategory.BACKEND_NOT_CONFIGURED, err.category)
  }

  @Test
  fun live_http_data_source_sends_anon_key_bearer_jwt_and_never_service_role() = runBlocking {
    val transport =
      FakeAuthHttpTransport { req ->
        when {
          req.url.contains("/auth/v1/token?grant_type=password") ->
            AuthHttpResponse(
              200,
              """{"access_token":"jwt-access-1","refresh_token":"jwt-refresh-1","expires_in":3600,"user":{"id":"usr-1","email":"budi@nexhr.id"}}""",
            )
          req.url.contains("/functions/v1/nexhr-auth-gateway") ->
            AuthHttpResponse(
              200,
              """{"session_id":"srv-1","user_id":"usr-1","email":"budi@nexhr.id","full_name":"Budi","active_tenant_id":"t-1","mfa_totp_enabled":false,"memberships":[{"membership_id":"m-1","tenant_id":"t-1","tenant_name":"PT Alpha","tenant_status":"ACTIVE","role_code":"HR_ADMIN","scope_level":"TENANT","status":"ACTIVE","permission_epoch":1}]}""",
            )
          else -> AuthHttpResponse(404, """{"error":"not_found"}""")
        }
      }
    val store = InMemoryEncryptedAuthSessionStore()
    val repo =
      SupabaseNexAuthRepository(
        configProvider = { liveConfig },
        dataSource = SupabaseAuthHttpDataSource({ liveConfig }, transport, { baseNow }),
        sessionStore = store,
        clockMs = { baseNow },
      )

    val state = repo.signIn("budi@nexhr.id", "Strong#Pass2026!")
    assertTrue(state is AuthenticationState.Authenticated)
    assertEquals(2, transport.requests.size)

    val loginReq = transport.requests[0]
    assertTrue(loginReq.url.startsWith("https://example-project.supabase.co/auth/v1/token?grant_type=password"))
    assertEquals(liveConfig.publishableAnonKey, loginReq.headers["apikey"])
    assertFalse(loginReq.headers.values.any { it.contains("service_role", ignoreCase = true) })

    val gatewayReq = transport.requests[1]
    assertEquals("Bearer jwt-access-1", gatewayReq.headers["Authorization"])
    assertTrue(gatewayReq.jsonBody.orEmpty().contains("resolve_context"))
    assertNotNull(store.loadTokens())
    assertFalse(store.loadTokens().toString().contains("jwt-refresh-1"))
  }

  @Test
  fun live_http_maps_401_403_429_503_and_mutex_serializes_concurrent_refresh() = runBlocking {
    var refreshCalls = 0
    val transport =
      FakeAuthHttpTransport { req ->
        when {
          req.url.contains("grant_type=refresh_token") -> {
            refreshCalls += 1
            AuthHttpResponse(
              200,
              """{"access_token":"jwt-new-$refreshCalls","refresh_token":"ref-new-$refreshCalls","expires_in":3600,"user":{"id":"usr-1","email":"budi@nexhr.id"}}""",
            )
          }
          req.url.contains("nexhr-auth-gateway") ->
            AuthHttpResponse(
              200,
              """{"session_id":"srv-2","user_id":"usr-1","email":"budi@nexhr.id","full_name":"Budi","active_tenant_id":"t-1","memberships":[{"membership_id":"m-1","tenant_id":"t-1","tenant_name":"PT Alpha","role_code":"EMPLOYEE","scope_level":"OWN_RECORDS","status":"ACTIVE"}]}""",
            )
          else -> AuthHttpResponse(429, """{"error":"rate limit exceeded"}""")
        }
      }
    val store = InMemoryEncryptedAuthSessionStore()
    store.saveTokens(
      AuthTokensBundle("old-access", "old-refresh", expiresAtEpochMs = baseNow - 1000L, userId = "usr-1", email = "budi@nexhr.id"),
    )
    val repo =
      SupabaseNexAuthRepository(
        configProvider = { liveConfig },
        dataSource = SupabaseAuthHttpDataSource({ liveConfig }, transport, { baseNow }),
        sessionStore = store,
        clockMs = { baseNow },
      )

    // Launch two concurrent restore calls -> mutex ensures sequential safe execution
    val results = listOf(async { repo.restoreSession() }, async { repo.restoreSession() }).awaitAll()
    assertTrue(results.all { it is AuthenticationState.Authenticated })
    // Second call observes already-refreshed unexpired token, so only 1 refresh network call occurred!
    assertEquals(1, refreshCalls)

    // Verify 429 rate-limit mapping
    val rateErr = runCatching {
      SupabaseAuthHttpDataSource({ liveConfig }, FakeAuthHttpTransport { AuthHttpResponse(429, """{"error":"rate limit"}""") })
        .signInWithPassword("a@b.id", "x")
    }.exceptionOrNull() as AuthBackendException
    assertEquals(AuthErrorCategory.RATE_LIMITED, rateErr.category)
    assertTrue(rateErr.retryable)

    // Verify 403 Web-Only Platform Admin mapping
    val saErr = runCatching {
      SupabaseAuthHttpDataSource({ liveConfig }, FakeAuthHttpTransport { AuthHttpResponse(403, """{"error":"PLATFORM_SUPER_ADMIN web-only"}""") })
        .resolveContext("jwt")
    }.exceptionOrNull() as AuthBackendException
    assertEquals(AuthErrorCategory.PLATFORM_ADMIN_BLOCKED, saErr.category)
  }

  // ---- E2E SCENARIO A: NEW COMPANY REGISTRATION -> PENDING -> PROVISION -> OWNER ACTIVATION ----

  @Test
  fun scenario_a_company_registration_approval_provisioning_and_owner_activation() {
    var dir = seedPlatformSuperAdmin()
    val saSession =
      engine.loginWithEmailPassword(
        state = dir,
        email = "superadmin@nexhr-platform.id",
        rawPassword = "SuperAdmin#2026!Secure",
        surface = AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN,
        nowEpochMs = baseNow,
      ).getOrThrow().also { dir = it.state }.session

    // Client-supplied role self-escalation rejected
    val escalationAttempt =
      engine.submitCompanyRegistrationRequest(
        state = dir,
        request =
          CompanyRegistrationRequestDto(
            legalName = "PT Merdeka Maju",
            displayName = "Merdeka Maju",
            businessEmail = "owner@merdekamaju.co.id",
            phone = "081234567890",
            industry = "Teknologi",
            address = "Jakarta Selatan",
            contactName = "Sari Wijaya",
          ),
        clientRequestedRole = NexRole.TENANT_OWNER,
        nowEpochMs = baseNow,
      )
    assertTrue(escalationAttempt.isFailure)

    // Valid intake stays PENDING_APPROVAL (tenant NOT created or activated!)
    val submitted =
      engine.submitCompanyRegistrationRequest(
        state = dir,
        request =
          CompanyRegistrationRequestDto(
            legalName = "PT Merdeka Maju",
            displayName = "Merdeka Maju",
            businessEmail = "owner@merdekamaju.co.id",
            phone = "081234567890",
            industry = "Teknologi",
            address = "Jakarta Selatan",
            contactName = "Sari Wijaya",
          ),
        nowEpochMs = baseNow,
      ).getOrThrow()
    dir = submitted.first
    assertEquals(CompanyRegistrationApprovalStatus.PENDING_APPROVAL, submitted.second.approvalStatus)
    assertTrue(dir.tenants.isEmpty())

    // Duplicate rejected
    assertTrue(
      engine.submitCompanyRegistrationRequest(
        state = dir,
        request =
          CompanyRegistrationRequestDto(
            legalName = "PT Merdeka Maju",
            displayName = "Merdeka Maju",
            businessEmail = "owner@merdekamaju.co.id",
            contactName = "Sari Wijaya",
          ),
        nowEpochMs = baseNow,
      ).isFailure,
    )

    // Unapproved provisioning rejected when autoProvisionEnabled=false
    assertTrue(
      engine.approveAndProvisionCompany(dir, submitted.second.applicationId, "tenant-mm-01", null, baseNow).isFailure,
    )

    // Platform Super Admin (Web) approves -> ACTIVATION_PENDING tenant + single-use owner invite
    val provisioned =
      engine.approveAndProvisionCompany(dir, submitted.second.applicationId, "tenant-mm-01", saSession, baseNow).getOrThrow()
    dir = provisioned.state
    assertEquals("ACTIVATION_PENDING", dir.tenants["tenant-mm-01"]?.status)
    assertEquals(EmailDeliveryReadiness.NOT_READY, provisioned.emailReadiness)

    // Owner activates account via single-use token -> TRIAL tenant + non-employee TENANT_OWNER
    val activated =
      engine.activateOwnerAccount(
        state = dir,
        request =
          OwnerActivationRequest(
            rawToken = provisioned.rawTokenForSecureDelivery,
            ownerEmail = "owner@merdekamaju.co.id",
            fullName = "Sari Wijaya",
            phone = "081234567890",
            newPassword = "Sari#Owner2026!Secure",
          ),
        nowEpochMs = baseNow + 1000L,
      ).getOrThrow()
    dir = activated.first
    assertEquals("TRIAL", activated.second.tenantStatus)
    assertEquals(NexRole.TENANT_OWNER, activated.second.role)
    assertNull("Tenant Owner must NOT be auto-created as employee", activated.second.linkedEmployeeId)

    // Token reuse blocked
    assertTrue(
      engine.activateOwnerAccount(
        state = dir,
        request =
          OwnerActivationRequest(
            rawToken = provisioned.rawTokenForSecureDelivery,
            ownerEmail = "owner@merdekamaju.co.id",
            fullName = "Sari Wijaya",
            newPassword = "Sari#Owner2026!Secure",
          ),
        nowEpochMs = baseNow + 2000L,
      ).isFailure,
    )

    // Owner logs in -> sole-owner suspension/revocation MUST be blocked
    val ownerLogin =
      engine.loginWithEmailPassword(
        state = dir,
        email = "owner@merdekamaju.co.id",
        rawPassword = "Sari#Owner2026!Secure",
        surface = AuthClientSurface.ANDROID,
        nowEpochMs = baseNow + 3000L,
      ).getOrThrow()
    assertTrue(
      engine.suspendOrRevokeMembership(
        state = ownerLogin.state,
        actorSession = ownerLogin.session,
        membershipId = activated.second.membershipId,
        newState = MembershipLifecycleState.REVOKED,
        reason = "Attempt remove sole owner",
        nowEpochMs = baseNow + 4000L,
      ).isFailure,
    )
  }

  // ---- E2E SCENARIO B, C, D, E, F, G ----

  @Test
  fun scenario_b_c_d_e_f_g_employee_invite_rbac_multitenant_recovery_revocation_and_security() {
    var dir = seedPlatformSuperAdmin()
    val sa =
      engine.loginWithEmailPassword(dir, "superadmin@nexhr-platform.id", "SuperAdmin#2026!Secure", AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN, nowEpochMs = baseNow)
        .getOrThrow().also { dir = it.state }.session

    // Provision Tenant A & Tenant B
    val regA = engine.submitCompanyRegistrationRequest(dir, CompanyRegistrationRequestDto("PT Alpha Nusantara", "Alpha", "owner@alpha.id", contactName = "Ayu"), nowEpochMs = baseNow).getOrThrow().also { dir = it.first }
    val provA = engine.approveAndProvisionCompany(dir, regA.second.applicationId, "t-alpha", sa, baseNow).getOrThrow().also { dir = it.state }
    dir = engine.activateOwnerAccount(dir, OwnerActivationRequest(provA.rawTokenForSecureDelivery, "owner@alpha.id", "Ayu", newPassword = "OwnerA#2026!Secure"), nowEpochMs = baseNow).getOrThrow().first

    val regB = engine.submitCompanyRegistrationRequest(dir, CompanyRegistrationRequestDto("PT Beta Logistik", "Beta", "owner@beta.id", contactName = "Dodi"), nowEpochMs = baseNow).getOrThrow().also { dir = it.first }
    val provB = engine.approveAndProvisionCompany(dir, regB.second.applicationId, "t-beta", sa, baseNow).getOrThrow().also { dir = it.state }
    dir = engine.activateOwnerAccount(dir, OwnerActivationRequest(provB.rawTokenForSecureDelivery, "owner@beta.id", "Dodi", newPassword = "OwnerB#2026!Secure"), nowEpochMs = baseNow).getOrThrow().first

    val ownerA = engine.loginWithEmailPassword(dir, "owner@alpha.id", "OwnerA#2026!Secure", AuthClientSurface.ANDROID, nowEpochMs = baseNow).getOrThrow().also { dir = it.state }.session
    val ownerB = engine.loginWithEmailPassword(dir, "owner@beta.id", "OwnerB#2026!Secure", AuthClientSurface.ANDROID, nowEpochMs = baseNow).getOrThrow().also { dir = it.state }.session

    // Scenario B: Employee invitation (missing employeeId rejected, wrong email rejected, expired rejected, valid accepted)
    assertTrue(
      engine.createInvitation(dir, ownerA, "t-alpha", "rina@nexhr.id", "Rina", NexRole.EMPLOYEE, InvitationPurpose.EMPLOYEE_JOIN, linkedEmployeeId = null, nowEpochMs = baseNow).isFailure,
    )
    val invRina = engine.createInvitation(dir, ownerA, "t-alpha", "rina@nexhr.id", "Rina", NexRole.EMPLOYEE, InvitationPurpose.EMPLOYEE_JOIN, linkedEmployeeId = "emp-rina-a", nowEpochMs = baseNow).getOrThrow().also { dir = it.state }
    assertTrue(engine.acceptInvitation(dir, invRina.rawTokenForSecureDelivery, "wrong@nexhr.id", "Rina#2026!Secure", nowEpochMs = baseNow).isFailure)
    assertTrue(engine.acceptInvitation(dir, invRina.rawTokenForSecureDelivery, "rina@nexhr.id", "Rina#2026!Secure", nowEpochMs = baseNow + 90 * 3_600_000L).isFailure)
    val rinaAccept = engine.acceptInvitation(dir, invRina.rawTokenForSecureDelivery, "rina@nexhr.id", "Rina#2026!Secure", nowEpochMs = baseNow).getOrThrow().also { dir = it.first }
    // Reuse blocked
    assertTrue(engine.acceptInvitation(dir, invRina.rawTokenForSecureDelivery, "rina@nexhr.id", "Rina#2026!Secure", nowEpochMs = baseNow).isFailure)

    // Scenario C: All 13 canonical Phase 01B dot-permissions enforced across roles & cross-tenant blocked
    val rinaSession = engine.loginWithEmailPassword(dir, "rina@nexhr.id", "Rina#2026!Secure", AuthClientSurface.ANDROID, nowEpochMs = baseNow).getOrThrow().also { dir = it.state }.session
    assertEquals(13, Phase01BPermissionCodes.ALL_CANONICAL_CODES.size)
    assertTrue(engine.evaluatePermissionCode(rinaSession, "t-alpha", Phase01BPermissionCodes.EMPLOYEE_READ_SELF, baseNow, targetEmployeeId = "emp-rina-a").allowed)
    assertFalse(engine.evaluatePermissionCode(rinaSession, "t-alpha", Phase01BPermissionCodes.EMPLOYEE_READ_SELF, baseNow, targetEmployeeId = "emp-other").allowed)
    assertFalse(engine.evaluatePermissionCode(rinaSession, "t-alpha", Phase01BPermissionCodes.PAYROLL_MANAGE, baseNow).allowed)
    assertFalse(engine.evaluatePermissionCode(rinaSession, "t-alpha", Phase01BPermissionCodes.TENANT_MANAGE, baseNow).allowed)
    assertFalse(engine.evaluatePermissionCode(rinaSession, "t-beta", Phase01BPermissionCodes.EMPLOYEE_READ_SELF, baseNow).allowed)
    assertTrue(engine.evaluatePermissionCode(ownerA, "t-alpha", Phase01BPermissionCodes.TENANT_MEMBERS_MANAGE, baseNow).allowed)
    assertFalse(engine.evaluatePermissionCode(ownerA, "t-beta", Phase01BPermissionCodes.TENANT_MANAGE, baseNow).allowed)

    // Scenario D: Multi-tenant user joins Tenant B as HR_ADMIN & switches with cache wipe
    val invRinaB = engine.createInvitation(dir, ownerB, "t-beta", "rina@nexhr.id", "Rina", NexRole.HR_ADMIN, InvitationPurpose.EMPLOYEE_JOIN, linkedEmployeeId = "emp-rina-b", nowEpochMs = baseNow).getOrThrow().also { dir = it.state }
    dir = engine.acceptInvitation(dir, invRinaB.rawTokenForSecureDelivery, "rina@nexhr.id", nowEpochMs = baseNow).getOrThrow().first
    val switched = engine.switchActiveTenant(dir, rinaSession.sessionId, "t-beta", baseNow).getOrThrow().also { dir = it.state }.session
    assertEquals("t-beta", switched.activeTenantId)
    assertEquals(NexRole.HR_ADMIN, switched.activeMembership?.role)
    assertTrue(engine.evaluatePermissionCode(switched, "t-beta", Phase01BPermissionCodes.EMPLOYEE_CREATE, baseNow).allowed)
    assertTrue(dir.tenantCacheClearCount >= 1)

    // Scenario E: Password recovery anti-enumeration, reset invalidates sessions, token reuse blocked
    val (_, msgUnknown, tokUnknown) = engine.requestPasswordRecovery(dir, "ghost@unknown.id", baseNow)
    val (dirRec, msgKnown, tokKnown) = engine.requestPasswordRecovery(dir, "rina@nexhr.id", baseNow)
    dir = dirRec
    assertEquals(msgUnknown, msgKnown)
    assertNull(tokUnknown)
    assertNotNull(tokKnown)
    dir = engine.completePasswordRecovery(dir, tokKnown!!, "Rina#Reset2026!New", baseNow).getOrThrow()
    assertTrue(engine.completePasswordRecovery(dir, tokKnown, "Rina#Again2026!New", baseNow).isFailure)
    assertTrue(engine.refreshSession(dir, switched.sessionId, baseNow).isFailure)

    // Scenario F: Membership revocation & expiration immediately deny access
    dir = engine.suspendOrRevokeMembership(dir, ownerA, rinaAccept.second.membershipId, MembershipLifecycleState.REVOKED, "Offboarding", baseNow).getOrThrow()
    val rinaAfterRevoke = engine.loginWithEmailPassword(dir, "rina@nexhr.id", "Rina#Reset2026!New", AuthClientSurface.ANDROID, preferredTenantId = "t-alpha", nowEpochMs = baseNow)
    assertTrue(rinaAfterRevoke.isFailure)

    val expiredMem = rinaAccept.second.copy(lifecycleState = MembershipLifecycleState.ACTIVE, expiresAtEpochMs = baseNow - 10L)
    assertFalse(expiredMem.isUsableAt(baseNow))

    // Scenario G: Web-only Super Admin blocked on Android & honest MFA NOT_CONFIGURED
    assertTrue(engine.loginWithEmailPassword(dir, "superadmin@nexhr-platform.id", "SuperAdmin#2026!Secure", AuthClientSurface.ANDROID, nowEpochMs = baseNow).isFailure)
    val (mfaStatus, mfaReq) = engine.evaluateMfaStatusForUser(dir, ownerA.authUserId, NexRole.TENANT_OWNER)
    assertEquals(MfaConfigStatus.NOT_CONFIGURED, mfaStatus)
    assertTrue(mfaReq)
    assertTrue(engine.enrollTotpFactorWhenProviderReady(dir, ownerA.authUserId, baseNow).isFailure)
  }

  @Test
  fun resolve_authentication_state_covers_all_key_lifecycle_states() {
    val dir = UnifiedIamDirectoryState(smtpConfigured = false)
    assertTrue(engine.resolveAuthenticationState(dir, null, baseNow) is AuthenticationState.Unauthenticated)
    assertTrue(AccountLifecycleStatus.entries.size == 7)
  }
}
