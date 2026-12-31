package com.example

import com.example.core.auth.AuthBackendMode
import com.example.core.auth.AuthErrorCategory
import com.example.core.auth.AuthReadinessSnapshot
import com.example.core.auth.AuthenticationState
import com.example.core.auth.CompanyRegistrationApprovalStatus
import com.example.core.auth.CompanyRegistrationRequestDto
import com.example.core.auth.CompanyRegistrationResult
import com.example.core.auth.IamPermissionRule
import com.example.core.auth.IamScopeLevel
import com.example.core.auth.InMemoryEncryptedAuthSessionStore
import com.example.core.auth.InMemorySecureSessionStore
import com.example.core.auth.MembershipLifecycleState
import com.example.core.auth.MfaConfigStatus
import com.example.core.auth.NexAuthRepository
import com.example.core.auth.OwnerActivationRequest
import com.example.core.auth.OwnerActivationResult
import com.example.core.auth.Phase01BPermissionCodes
import com.example.core.auth.ServerPermissionCheckResult
import com.example.core.auth.TenantMembershipRecord
import com.example.core.auth.UnifiedAuthSession
import com.example.core.auth.UnifiedIamEngine
import com.example.core.auth.AuthClientSurface
import com.example.core.auth.GoTrueEndpointContract
import com.example.core.auth.SupabaseGoTrueContract
import com.example.core.network.SupabaseConfig
import com.example.core.model.NexRole
import com.example.feature.auth.presentation.UnifiedAuthViewModel

fun buildTestAuthSession(
  role: NexRole = NexRole.EMPLOYEE,
  tenantId: String = "tenant-preview-001",
  tenantName: String = "PT Nusantara Digital Grup",
  tenantStatus: String = "ACTIVE",
  lifecycleState: MembershipLifecycleState = MembershipLifecycleState.ACTIVE,
  authUserId: String = "auth-user-01",
  email: String = "budi.santoso@nexhr.id",
  fullName: String = "Budi Santoso",
  linkedEmployeeId: String? = "emp-preview-0142",
  expiresAtEpochMs: Long = System.currentTimeMillis() + 3_600_000L,
  revokedAtEpochMs: Long? = null,
  surface: AuthClientSurface =
    if (role == NexRole.PLATFORM_SUPER_ADMIN) {
      AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN
    } else {
      AuthClientSurface.ANDROID
    },
  extraMemberships: List<TenantMembershipRecord> = emptyList(),
  permissionEpoch: Int = 1,
): UnifiedAuthSession {
  val scopeLevel =
    when (role) {
      NexRole.PLATFORM_SUPER_ADMIN -> IamScopeLevel.PLATFORM
      NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN, NexRole.HR_ADMIN, NexRole.HR_MANAGER, NexRole.PAYROLL_ADMIN, NexRole.FINANCE ->
        IamScopeLevel.TENANT
      NexRole.BRANCH_MANAGER -> IamScopeLevel.BRANCH
      NexRole.DEPARTMENT_MANAGER -> IamScopeLevel.DEPARTMENT
      NexRole.SUPERVISOR -> IamScopeLevel.TEAM
      NexRole.EMPLOYEE -> IamScopeLevel.OWN_RECORDS
    }
  val primaryMembership =
    TenantMembershipRecord(
      membershipId = "mem-$tenantId-${role.name.lowercase()}",
      tenantId = tenantId,
      tenantName = tenantName,
      tenantStatus = tenantStatus,
      authUserId = authUserId,
      role = role,
      scopeLevel = scopeLevel,
      linkedEmployeeId = linkedEmployeeId,
      lifecycleState = lifecycleState,
      permissionEpoch = permissionEpoch,
      // Test sessions must mirror the server-resolved membership permission codes.
      // Auth now filters role permissions against this authoritative set; leaving it
      // empty correctly produces a permissionless session and blocks dashboard routing.
      permissionCodes = Phase01BPermissionCodes.codesForRole(role),
    )
  val permissions =
    Phase01BPermissionCodes.codesForRole(role).mapNotNull { code ->
      Phase01BPermissionCodes.toResourceActionScope(code)?.let { (res, act) ->
        IamPermissionRule(resource = res, action = act, maxScope = scopeLevel)
      }
    }
  return UnifiedAuthSession(
    sessionId = "sess-${role.name.lowercase()}-$tenantId-$permissionEpoch",
    authUserId = authUserId,
    email = email,
    fullName = fullName,
    surface = surface,
    deviceLabel = "Android Test Device",
    activeTenantId = tenantId,
    activeMembership = primaryMembership,
    availableMemberships = listOf(primaryMembership) + extraMemberships,
    permissions = permissions,
    mfaStatus = MfaConfigStatus.VERIFIED,
    mfaRequiredForActiveRole = false,
    permissionEpoch = permissionEpoch,
    issuedAtEpochMs = System.currentTimeMillis() - 60_000L,
    expiresAtEpochMs = expiresAtEpochMs,
    lastReauthEpochMs = System.currentTimeMillis() - 60_000L,
    revokedAtEpochMs = revokedAtEpochMs,
  )
}

class FakeConfigurableNexAuthRepository(
  var restoreResult: AuthenticationState = AuthenticationState.Unauthenticated(),
  var signInHandler: (String, String, Boolean) -> AuthenticationState = { _, _, _ ->
    AuthenticationState.AuthorizationFailed("Kredensial email atau kata sandi tidak valid.", AuthErrorCategory.INVALID_CREDENTIALS)
  },
  var refreshHandler: () -> AuthenticationState = {
    AuthenticationState.SessionExpired("Sesi kedaluwarsa. Silakan masuk kembali.")
  },
  var switchTenantHandler: (String) -> AuthenticationState = { tid ->
    AuthenticationState.AuthorizationFailed("Tenant $tid tidak ditemukan.")
  },
  var recoveryHandler: (String) -> Result<String> = { email ->
    Result.success("Instruksi pemulihan kata sandi dikirim ke $email.")
  },
  var onLogoutCalled: ((allDevices: Boolean) -> Unit)? = null,
  private val supabaseConfigured: Boolean = true,
  override val mode: AuthBackendMode = AuthBackendMode.LIVE_SUPABASE,
) : NexAuthRepository {
  var restoreCalls: Int = 0
  var signInCalls: Int = 0
  var refreshCalls: Int = 0
  var logoutCalls: Int = 0

  override suspend fun restoreSession(): AuthenticationState {
    restoreCalls++
    return restoreResult
  }

  override suspend fun signIn(email: String, password: String, rememberSession: Boolean): AuthenticationState {
    signInCalls++
    val res = signInHandler(email, password, rememberSession)
    if (res is AuthenticationState.Authenticated) {
      restoreResult = res
    }
    return res
  }

  override suspend fun refreshSession(): AuthenticationState {
    refreshCalls++
    val res = refreshHandler()
    if (res is AuthenticationState.Authenticated) {
      restoreResult = res
    } else if (res is AuthenticationState.SessionExpired || res is AuthenticationState.Unauthenticated) {
      restoreResult = res
    }
    return res
  }

  override suspend fun switchTenant(targetTenantId: String): AuthenticationState =
    switchTenantHandler(targetTenantId)

  override suspend fun submitCompanyRegistration(request: CompanyRegistrationRequestDto): Result<CompanyRegistrationResult> =
    Result.success(
      CompanyRegistrationResult(
        registrationId = "app-reg-1",
        legalName = request.legalName,
        displayName = request.displayName,
        businessEmail = request.businessEmail,
        approvalStatus = CompanyRegistrationApprovalStatus.PENDING_APPROVAL,
        message = "Permohonan pendaftaran dikirim.",
      ),
    )

  override suspend fun activateOwnerAccount(request: OwnerActivationRequest): Result<OwnerActivationResult> =
    Result.success(
      OwnerActivationResult(
        tenantId = "tenant-new-1",
        tenantName = "PT Baru",
        membershipId = "mem-owner-1",
        authUserId = "auth-owner-1",
        role = NexRole.TENANT_OWNER,
        linkedEmployeeId = null,
        tenantStatus = "ACTIVE",
      ),
    )

  override suspend fun requestPasswordRecovery(email: String): Result<String> = recoveryHandler(email)

  override suspend fun updatePasswordAuthenticated(newPassword: String): Result<Unit> = Result.success(Unit)

  override suspend fun acceptInvitation(rawToken: String, email: String, newPassword: String?): Result<String> =
    Result.success("Undangan diterima.")

  override suspend fun checkPermission(tenantId: String, permissionCode: String): Result<ServerPermissionCheckResult> =
    Result.success(
      ServerPermissionCheckResult(
        allowed = true,
        permissionCode = permissionCode,
        tenantId = tenantId,
        scopeLevel = IamScopeLevel.OWN_RECORDS.name,
        reason = "Diizinkan oleh kebijakan uji.",
      ),
    )

  override suspend fun logout(allDevices: Boolean): AuthenticationState {
    logoutCalls++
    onLogoutCalled?.invoke(allDevices)
    restoreResult = AuthenticationState.Unauthenticated("Anda telah keluar dari sesi.")
    return restoreResult
  }

  override suspend fun fetchReadiness(): AuthReadinessSnapshot =
    AuthReadinessSnapshot(
      mode = AuthBackendMode.LIVE_SUPABASE,
      supabaseConfigured = supabaseConfigured,
      smtpConfigured = true,
      totpMfaConfigured = true,
      autoProvisionEnabled = false,
      detail = "Siap uji.",
    )
}

fun createAuthenticatedTestAuthViewModel(
  role: NexRole = NexRole.EMPLOYEE,
  tenantId: String = "tenant-preview-001",
  tenantName: String = "PT Nusantara Digital Grup",
  fullName: String = "Budi Santoso",
  clockMs: () -> Long = { System.currentTimeMillis() },
  liveSupabaseConfigured: Boolean = true,
): UnifiedAuthViewModel {
  val session =
    buildTestAuthSession(
      role = role,
      tenantId = tenantId,
      tenantName = tenantName,
      fullName = fullName,
    )
  val fakeRepo =
    FakeConfigurableNexAuthRepository(
      restoreResult = AuthenticationState.Authenticated(session),
      supabaseConfigured = liveSupabaseConfigured,
      mode = if (liveSupabaseConfigured) AuthBackendMode.LIVE_SUPABASE else AuthBackendMode.BLOCKED_NOT_CONFIGURED,
    )
  val store = InMemoryEncryptedAuthSessionStore()
  store.saveActiveSession(session)
  return UnifiedAuthViewModel(
    engine = UnifiedIamEngine(),
    sessionStore = InMemorySecureSessionStore(),
    clockMs = clockMs,
    authRepository = fakeRepo,
    encryptedSessionStore = store,
    startInInitializingState = true,
    // CI may have real Supabase secrets; tests explicitly keep the preview auth contract offline.
    goTrueContract = SupabaseGoTrueContract.buildContract(
      SupabaseConfig(projectUrl = "", publishableAnonKey = ""),
    ),
  )
}
