package com.example.core.auth

import com.example.core.model.NexRole
import com.example.feature.tenant.orgbuilder.data.PtNusaManufakturDemoSeed
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * NEXHR — DEVELOPMENT-ONLY DUMMY SUPABASE AUTH REPOSITORY
 *
 * Strictly active ONLY when `BuildConfig.DEBUG && !SupabaseRuntimeConfig.isConfigured`.
 * Simulates Supabase GoTrue + `nexhr-auth-gateway` lifecycle locally so every NexHR role
 * can log in, persist encrypted sessions, switch tenants, recover passwords, and verify
 * RBAC/tenant isolation during local Android development without live Supabase credentials.
 */
data class DevDummyAuthAccount(
  val authUserId: String,
  val email: String,
  val password: String,
  val fullName: String,
  val memberships: List<TenantMembershipRecord>,
  val defaultTenantId: String?,
  val isPlatformSuperAdmin: Boolean = false,
  val mfaStatus: MfaConfigStatus = MfaConfigStatus.VERIFIED,
  val roleSummary: String,
)

object DevDummyAuthCatalog {
  const val DEV_TENANT_PRIMARY_ID = PtNusaManufakturDemoSeed.DEMO_TENANT_ID
  const val DEV_TENANT_PRIMARY_NAME = PtNusaManufakturDemoSeed.DEMO_COMPANY_NAME
  const val DEV_TENANT_SECONDARY_ID = "33333333-3333-4333-8333-000000000002"
  const val DEV_TENANT_SECONDARY_NAME = "PT Nusantara Digital Grup"

  val accounts: List<DevDummyAuthAccount> = listOf(
    DevDummyAuthAccount(
      authUserId = "dev-auth-emp-002",
      email = "employee@nexhr.dev",
      password = "Dev!Employee2026",
      fullName = "Agus Pratama",
      defaultTenantId = DEV_TENANT_PRIMARY_ID,
      memberships = listOf(
        membership(
          membershipId = "dev-mem-emp-002",
          tenantId = DEV_TENANT_PRIMARY_ID,
          tenantName = DEV_TENANT_PRIMARY_NAME,
          authUserId = "dev-auth-emp-002",
          role = NexRole.EMPLOYEE,
          scopeLevel = IamScopeLevel.OWN_RECORDS,
          scopedDepartmentIds = setOf("nmi-dept-01"),
          scopedBranchIds = setOf("nmi-br-fac"),
          linkedEmployeeId = "nmi-emp-02",
        ),
      ),
      roleSummary = "Employee (Operator Produksi)",
    ),
    DevDummyAuthAccount(
      authUserId = "dev-auth-spv-001",
      email = "supervisor@nexhr.dev",
      password = "Dev!Supervisor2026",
      fullName = "Bambang Hartono",
      defaultTenantId = DEV_TENANT_PRIMARY_ID,
      memberships = listOf(
        membership(
          membershipId = "dev-mem-spv-001",
          tenantId = DEV_TENANT_PRIMARY_ID,
          tenantName = DEV_TENANT_PRIMARY_NAME,
          authUserId = "dev-auth-spv-001",
          role = NexRole.SUPERVISOR,
          scopeLevel = IamScopeLevel.TEAM,
          scopedDepartmentIds = setOf("nmi-dept-01"),
          scopedBranchIds = setOf("nmi-br-fac"),
          linkedEmployeeId = "nmi-emp-01",
        ),
      ),
      roleSummary = "Supervisor (Production)",
    ),
    DevDummyAuthAccount(
      authUserId = "dev-auth-mgr-007",
      email = "manager@nexhr.dev",
      password = "Dev!Manager2026",
      fullName = "Siti Nurhaliza",
      defaultTenantId = DEV_TENANT_PRIMARY_ID,
      memberships = listOf(
        membership(
          membershipId = "dev-mem-mgr-007",
          tenantId = DEV_TENANT_PRIMARY_ID,
          tenantName = DEV_TENANT_PRIMARY_NAME,
          authUserId = "dev-auth-mgr-007",
          role = NexRole.DEPARTMENT_MANAGER,
          scopeLevel = IamScopeLevel.DEPARTMENT,
          scopedDepartmentIds = setOf("nmi-dept-04"),
          scopedBranchIds = setOf("nmi-br-fac"),
          linkedEmployeeId = "nmi-emp-07",
        ),
      ),
      roleSummary = "Department Manager (PPIC)",
    ),
    DevDummyAuthAccount(
      authUserId = "dev-auth-bmgr-005",
      email = "branch.manager@nexhr.dev",
      password = "Dev!Branch2026",
      fullName = "Hendra Wijaya",
      defaultTenantId = DEV_TENANT_PRIMARY_ID,
      memberships = listOf(
        membership(
          membershipId = "dev-mem-bmgr-005",
          tenantId = DEV_TENANT_PRIMARY_ID,
          tenantName = DEV_TENANT_PRIMARY_NAME,
          authUserId = "dev-auth-bmgr-005",
          role = NexRole.BRANCH_MANAGER,
          scopeLevel = IamScopeLevel.BRANCH,
          scopedBranchIds = setOf("nmi-br-fac"),
          linkedEmployeeId = "nmi-emp-05",
        ),
      ),
      roleSummary = "Branch Manager (Factory Plant)",
    ),
    DevDummyAuthAccount(
      authUserId = "dev-auth-hr-013",
      email = "hr.admin@nexhr.dev",
      password = "Dev!HrAdmin2026",
      fullName = "Dina Permatasari",
      defaultTenantId = DEV_TENANT_PRIMARY_ID,
      memberships = listOf(
        membership(
          membershipId = "dev-mem-hr-013",
          tenantId = DEV_TENANT_PRIMARY_ID,
          tenantName = DEV_TENANT_PRIMARY_NAME,
          authUserId = "dev-auth-hr-013",
          role = NexRole.HR_ADMIN,
          scopeLevel = IamScopeLevel.TENANT,
          scopedDepartmentIds = setOf("nmi-dept-07"),
          scopedBranchIds = setOf("nmi-br-ho"),
          linkedEmployeeId = "nmi-emp-13",
        ),
      ),
      roleSummary = "HR Admin (HR & GA)",
    ),
    DevDummyAuthAccount(
      authUserId = "dev-auth-pay-015",
      email = "payroll@nexhr.dev",
      password = "Dev!Payroll2026",
      fullName = "Lestari Wulandari",
      defaultTenantId = DEV_TENANT_PRIMARY_ID,
      memberships = listOf(
        membership(
          membershipId = "dev-mem-pay-015",
          tenantId = DEV_TENANT_PRIMARY_ID,
          tenantName = DEV_TENANT_PRIMARY_NAME,
          authUserId = "dev-auth-pay-015",
          role = NexRole.PAYROLL_ADMIN,
          scopeLevel = IamScopeLevel.TENANT,
          scopedDepartmentIds = setOf("nmi-dept-08"),
          scopedBranchIds = setOf("nmi-br-ho"),
          linkedEmployeeId = "nmi-emp-15",
        ),
      ),
      roleSummary = "Payroll Admin (Finance & Payroll)",
    ),
    DevDummyAuthAccount(
      authUserId = "dev-auth-fin-016",
      email = "finance@nexhr.dev",
      password = "Dev!Finance2026",
      fullName = "Bagus Santoso",
      defaultTenantId = DEV_TENANT_PRIMARY_ID,
      memberships = listOf(
        membership(
          membershipId = "dev-mem-fin-016",
          tenantId = DEV_TENANT_PRIMARY_ID,
          tenantName = DEV_TENANT_PRIMARY_NAME,
          authUserId = "dev-auth-fin-016",
          role = NexRole.FINANCE,
          scopeLevel = IamScopeLevel.TENANT,
          scopedDepartmentIds = setOf("nmi-dept-08"),
          scopedBranchIds = setOf("nmi-br-ho"),
          linkedEmployeeId = "nmi-emp-16",
        ),
      ),
      roleSummary = "Finance",
    ),
    DevDummyAuthAccount(
      authUserId = "dev-auth-owner-000",
      email = "owner@nexhr.dev",
      password = "Dev!Owner2026",
      fullName = "Rendra Pratama",
      defaultTenantId = DEV_TENANT_PRIMARY_ID,
      memberships = listOf(
        membership(
          membershipId = "dev-mem-owner-000",
          tenantId = DEV_TENANT_PRIMARY_ID,
          tenantName = DEV_TENANT_PRIMARY_NAME,
          authUserId = "dev-auth-owner-000",
          role = NexRole.TENANT_OWNER,
          scopeLevel = IamScopeLevel.TENANT,
          linkedEmployeeId = null,
        ),
      ),
      roleSummary = "Tenant Owner",
    ),
    DevDummyAuthAccount(
      authUserId = "dev-auth-multi-017",
      email = "multitenant@nexhr.dev",
      password = "Dev!MultiTenant2026",
      fullName = "Kevin Gunawan",
      defaultTenantId = null,
      memberships = listOf(
        membership(
          membershipId = "dev-mem-multi-nmi",
          tenantId = DEV_TENANT_PRIMARY_ID,
          tenantName = DEV_TENANT_PRIMARY_NAME,
          authUserId = "dev-auth-multi-017",
          role = NexRole.HR_MANAGER,
          scopeLevel = IamScopeLevel.TENANT,
          linkedEmployeeId = "nmi-emp-17",
        ),
        membership(
          membershipId = "dev-mem-multi-ndg",
          tenantId = DEV_TENANT_SECONDARY_ID,
          tenantName = DEV_TENANT_SECONDARY_NAME,
          authUserId = "dev-auth-multi-017",
          role = NexRole.TENANT_ADMIN,
          scopeLevel = IamScopeLevel.TENANT,
          linkedEmployeeId = null,
        ),
      ),
      roleSummary = "Multi-Tenant (HR Manager & Tenant Admin)",
    ),
    DevDummyAuthAccount(
      authUserId = "dev-auth-superadmin-999",
      email = "superadmin@nexhr.dev",
      password = "Dev!SuperAdmin2026",
      fullName = "Platform Super Admin",
      defaultTenantId = null,
      memberships = emptyList(),
      isPlatformSuperAdmin = true,
      roleSummary = "Platform Super Admin (Web-Only / Diblokir di Android)",
    ),
  )

  private fun membership(
    membershipId: String,
    tenantId: String,
    tenantName: String,
    authUserId: String,
    role: NexRole,
    scopeLevel: IamScopeLevel,
    scopedBranchIds: Set<String> = emptySet(),
    scopedDepartmentIds: Set<String> = emptySet(),
    linkedEmployeeId: String? = null,
  ): TenantMembershipRecord =
    TenantMembershipRecord(
      membershipId = membershipId,
      tenantId = tenantId,
      tenantName = tenantName,
      tenantStatus = "ACTIVE",
      authUserId = authUserId,
      role = role,
      scopeLevel = scopeLevel,
      scopedBranchIds = scopedBranchIds,
      scopedDepartmentIds = scopedDepartmentIds,
      linkedEmployeeId = linkedEmployeeId,
      lifecycleState = MembershipLifecycleState.ACTIVE,
      permissionEpoch = 1,
    )
}

class DevDummySupabaseAuthRepository(
  private val sessionStore: EncryptedAuthSessionStore = InMemoryEncryptedAuthSessionStore(),
  private val clockMs: () -> Long = { System.currentTimeMillis() },
  private val sessionTtlMs: Long = 3_600_000L,
) : NexAuthRepository {

  private val mutex = Mutex()
  private val passwordOverrides = mutableMapOf<String, String>()

  override val mode: AuthBackendMode = AuthBackendMode.TEST_HARNESS

  override suspend fun restoreSession(): AuthenticationState = mutex.withLock {
    if (!sessionStore.isRememberSessionEnabled()) {
      sessionStore.clearAll()
      return@withLock AuthenticationState.Unauthenticated()
    }
    val tokens = sessionStore.loadTokens()
      ?: return@withLock AuthenticationState.Unauthenticated()

    val account = DevDummyAuthCatalog.accounts.firstOrNull { it.authUserId == tokens.userId }
    if (account == null) {
      sessionStore.clearAll()
      return@withLock AuthenticationState.Unauthenticated()
    }

    val now = clockMs()
    val validTokens =
      if (tokens.isExpiredAt(now)) {
        issueDummyTokens(account, now).also { sessionStore.saveTokens(it) }
      } else {
        tokens
      }

    val preferredTenantId = sessionStore.loadActiveSession()?.activeTenantId ?: account.defaultTenantId
    resolveSessionState(account, validTokens, preferredTenantId, now)
  }

  override suspend fun signIn(email: String, password: String): AuthenticationState =
    signIn(email, password, rememberSession = true)

  override suspend fun signIn(email: String, password: String, rememberSession: Boolean): AuthenticationState = mutex.withLock {
    val normalizedEmail = email.trim().lowercase()
    if (normalizedEmail.isBlank() || password.isBlank()) {
      return@withLock AuthenticationState.AuthorizationFailed(
        message = "Email dan kata sandi wajib diisi.",
        category = AuthErrorCategory.VALIDATION_ERROR,
      )
    }

    val account = DevDummyAuthCatalog.accounts.firstOrNull { it.email.lowercase() == normalizedEmail }
    val expectedPassword = account?.let { passwordOverrides[it.authUserId] ?: it.password }
    if (account == null || expectedPassword != password) {
      return@withLock AuthenticationState.AuthorizationFailed(
        message = "Kredensial email atau kata sandi dummy tidak valid.",
        category = AuthErrorCategory.INVALID_CREDENTIALS,
      )
    }

    if (account.isPlatformSuperAdmin) {
      sessionStore.clearAll()
      return@withLock AuthenticationState.AuthorizationFailed(
        message = "Platform Super Admin hanya dapat diakses melalui portal web terpisah — diblokir di Android.",
        category = AuthErrorCategory.PLATFORM_ADMIN_BLOCKED,
      )
    }

    val now = clockMs()
    val tokens = issueDummyTokens(account, now)
    sessionStore.setRememberSession(rememberSession)
    sessionStore.saveTokens(tokens)
    resolveSessionState(account, tokens, account.defaultTenantId, now)
  }

  override suspend fun currentAccessToken(): String? = mutex.withLock {
    val tokens = sessionStore.loadTokens() ?: return@withLock null
    val account = DevDummyAuthCatalog.accounts.firstOrNull { it.authUserId == tokens.userId }
      ?: return@withLock null
    val valid = if (tokens.isExpiredAt(clockMs())) {
      issueDummyTokens(account, clockMs()).also(sessionStore::saveTokens)
    } else tokens
    valid.accessToken.takeIf { it.isNotBlank() }
  }

  override suspend fun refreshSession(): AuthenticationState = mutex.withLock {
    val tokens = sessionStore.loadTokens()
      ?: return@withLock AuthenticationState.SessionExpired("Tidak ada sesi dummy tersimpan untuk diperbarui.")
    val account = DevDummyAuthCatalog.accounts.firstOrNull { it.authUserId == tokens.userId }
    if (account == null) {
      sessionStore.clearAll()
      return@withLock AuthenticationState.SessionExpired("Akun dummy tidak ditemukan.")
    }
    val now = clockMs()
    val refreshed = issueDummyTokens(account, now)
    sessionStore.saveTokens(refreshed)
    val preferredTenantId = sessionStore.loadActiveSession()?.activeTenantId ?: account.defaultTenantId
    resolveSessionState(account, refreshed, preferredTenantId, now)
  }

  override suspend fun switchTenant(targetTenantId: String): AuthenticationState = mutex.withLock {
    val tokens = sessionStore.loadTokens()
      ?: return@withLock AuthenticationState.SessionExpired("Sesi berakhir. Silakan masuk kembali.")
    val account = DevDummyAuthCatalog.accounts.firstOrNull { it.authUserId == tokens.userId }
      ?: return@withLock AuthenticationState.SessionExpired("Akun tidak ditemukan.")
    val targetMembership = account.memberships.firstOrNull { it.tenantId == targetTenantId && it.isUsable }
      ?: return@withLock AuthenticationState.AuthorizationFailed(
        message = "Anda tidak memiliki akses aktif ke tenant $targetTenantId.",
        category = AuthErrorCategory.PERMISSION_DENIED,
      )
    val oldTenantId = sessionStore.loadActiveSession()?.activeTenantId
    sessionStore.evictTenantScopedCache(oldTenantId)
    resolveSessionState(account, tokens, targetMembership.tenantId, clockMs())
  }

  override suspend fun submitCompanyRegistration(request: CompanyRegistrationRequestDto): Result<CompanyRegistrationResult> =
    request.validate().map {
      CompanyRegistrationResult(
        registrationId = "dev-reg-${UUID.randomUUID().toString().take(8)}",
        legalName = request.legalName.trim(),
        displayName = request.displayName.trim(),
        businessEmail = request.businessEmail.trim().lowercase(),
        approvalStatus = CompanyRegistrationApprovalStatus.PENDING_APPROVAL,
        message = "Permohonan pendaftaran perusahaan dicatat pada mode Dummy Auth Dev.",
      )
    }

  override suspend fun activateOwnerAccount(request: OwnerActivationRequest): Result<OwnerActivationResult> =
    Result.failure(
      AuthBackendException(
        AuthErrorCategory.VALIDATION_ERROR,
        "Gunakan akun dummy owner@nexhr.dev untuk menguji role Tenant Owner di mode development.",
      ),
    )

  override suspend fun requestPasswordRecovery(email: String): Result<String> {
    val cleanEmail = email.trim().lowercase()
    if (!cleanEmail.contains("@")) {
      return Result.failure(
        AuthBackendException(AuthErrorCategory.VALIDATION_ERROR, "Masukkan alamat email yang valid."),
      )
    }
    return Result.success(
      "Mode Dev: Jika email $cleanEmail terdaftar pada Dummy Supabase Auth, instruksi pemulihan disimulasikan.",
    )
  }

  override suspend fun updatePasswordAuthenticated(newPassword: String): Result<Unit> = mutex.withLock {
    val tokens = sessionStore.loadTokens()
      ?: return@withLock Result.failure(AuthBackendException(AuthErrorCategory.SESSION_EXPIRED, "Sesi tidak aktif."))
    if (newPassword.length < 8) {
      return@withLock Result.failure(
        AuthBackendException(AuthErrorCategory.VALIDATION_ERROR, "Kata sandi baru minimal 8 karakter."),
      )
    }
    passwordOverrides[tokens.userId] = newPassword
    Result.success(Unit)
  }

  override suspend fun acceptInvitation(rawToken: String, email: String, newPassword: String?): Result<String> =
    Result.failure(
      AuthBackendException(
        AuthErrorCategory.VALIDATION_ERROR,
        "Mode Dev: Gunakan akun dummy per role pada layar masuk untuk pengujian.",
      ),
    )

  override suspend fun checkPermission(tenantId: String, permissionCode: String): Result<ServerPermissionCheckResult> = mutex.withLock {
    val session = sessionStore.loadActiveSession()
      ?: return@withLock Result.failure(AuthBackendException(AuthErrorCategory.SESSION_EXPIRED, "Sesi tidak aktif."))
    val membership = session.activeMembership
    if (membership == null || membership.tenantId != tenantId) {
      return@withLock Result.success(
        ServerPermissionCheckResult(
          allowed = false,
          permissionCode = permissionCode,
          tenantId = tenantId,
          scopeLevel = null,
          reason = "Isolasi tenant: akses ke tenant $tenantId ditolak.",
        ),
      )
    }
    val allowed = permissionCode in Phase01BPermissionCodes.codesForRole(membership.role)
    Result.success(
      ServerPermissionCheckResult(
        allowed = allowed,
        permissionCode = permissionCode,
        tenantId = tenantId,
        scopeLevel = membership.scopeLevel.name,
        reason = if (allowed) "Diizinkan oleh RBAC Dummy Supabase Auth." else "Ditolak: role ${membership.role.displayName} tidak memiliki izin $permissionCode.",
      ),
    )
  }

  override suspend fun logout(allDevices: Boolean): AuthenticationState = mutex.withLock {
    sessionStore.clearAll()
    AuthenticationState.Unauthenticated(
      if (allDevices) "Seluruh sesi dummy di semua perangkat telah dicabut."
      else "Berhasil keluar dari sesi ini.",
    )
  }

  override suspend fun fetchReadiness(): AuthReadinessSnapshot =
    AuthReadinessSnapshot(
      mode = mode,
      supabaseConfigured = false,
      smtpConfigured = false,
      totpMfaConfigured = false,
      autoProvisionEnabled = false,
      detail = "Dummy Supabase Auth (Mode Development Debug) aktif — ${DevDummyAuthCatalog.accounts.size} akun uji tersedia.",
    )

  private fun issueDummyTokens(account: DevDummyAuthAccount, nowMs: Long): AuthTokensBundle {
    val nonce = UUID.randomUUID().toString().take(8)
    return AuthTokensBundle(
      accessToken = "dev-dummy-jwt.${account.authUserId}.$nonce",
      refreshToken = "dev-dummy-ref.${account.authUserId}.$nonce",
      expiresAtEpochMs = nowMs + sessionTtlMs,
      userId = account.authUserId,
      email = account.email,
    )
  }

  private fun resolveSessionState(
    account: DevDummyAuthAccount,
    tokens: AuthTokensBundle,
    preferredTenantId: String?,
    nowMs: Long,
  ): AuthenticationState {
    if (account.isPlatformSuperAdmin) {
      sessionStore.clearAll()
      return AuthenticationState.AuthorizationFailed(
        message = "Platform Super Admin hanya dapat diakses melalui portal web terpisah — diblokir di Android.",
        category = AuthErrorCategory.PLATFORM_ADMIN_BLOCKED,
      )
    }

    val usable = account.memberships.filter { it.isUsableAt(nowMs) }
    if (usable.isEmpty()) {
      sessionStore.clearActiveSession()
      return AuthenticationState.InvitationRequired(
        email = account.email,
        message = "Akun belum terhubung dengan tenant aktif.",
      )
    }

    val chosen =
      if (!preferredTenantId.isNullOrBlank()) {
        usable.firstOrNull { it.tenantId == preferredTenantId }
      } else if (usable.size == 1) {
        usable.first()
      } else {
        null
      }

    if (chosen == null) {
      val selectionSession =
        UnifiedAuthSession(
          sessionId = "dev-sess-${account.authUserId}-$nowMs",
          authUserId = account.authUserId,
          email = account.email,
          fullName = account.fullName,
          surface = AuthClientSurface.ANDROID,
          deviceLabel = "Android Dev Emulator (Dummy Auth)",
          activeTenantId = null,
          activeMembership = null,
          availableMemberships = usable,
          permissions = emptyList(),
          mfaStatus = account.mfaStatus,
          mfaRequiredForActiveRole = false,
          permissionEpoch = 1,
          issuedAtEpochMs = nowMs,
          expiresAtEpochMs = tokens.expiresAtEpochMs,
          lastReauthEpochMs = nowMs,
        )
      sessionStore.saveActiveSession(selectionSession)
      return AuthenticationState.TenantSelectionRequired(selectionSession, usable)
    }

    val session =
      UnifiedAuthSession(
        sessionId = "dev-sess-${account.authUserId}-${chosen.tenantId}-$nowMs",
        authUserId = account.authUserId,
        email = account.email,
        fullName = account.fullName,
        surface = AuthClientSurface.ANDROID,
        deviceLabel = "Android Dev Emulator (Dummy Auth)",
        activeTenantId = chosen.tenantId,
        activeMembership = chosen,
        availableMemberships = usable,
        permissions = IamPermissionCatalog.permissionsForRole(chosen.role),
        mfaStatus = account.mfaStatus,
        mfaRequiredForActiveRole = IamPermissionCatalog.requiresMfaInProduction(chosen.role),
        permissionEpoch = chosen.permissionEpoch,
        issuedAtEpochMs = nowMs,
        expiresAtEpochMs = tokens.expiresAtEpochMs,
        lastReauthEpochMs = nowMs,
      )
    sessionStore.saveActiveSession(session)
    sessionStore.putTenantScopedCache(chosen.tenantId, "session_marker", session.sessionId)
    return AuthenticationState.Authenticated(session)
  }
}
