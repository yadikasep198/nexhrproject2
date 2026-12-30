package com.example.core.auth

import com.example.core.model.NexRole
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * NEXHR PHASE 01A — AUTHORITATIVE UNIFIED IAM & ACCESS DOMAIN ENGINE
 *
 * Implements:
 * - Password policy & cryptographic SHA-256 salted hashing (zero plaintext password storage)
 * - Cryptographic single-use tokens (SecureRandom + SHA-256 digest only in records)
 * - Trusted Company Owner Registration & Server Provisioning (blocks client-supplied TENANT_OWNER self-escalation)
 * - Employee & Admin Invitation creation, resend, revocation, and atomic acceptance (multi-tenant existing-user join)
 * - Unified Login & Server-Resolved Context (separates Auth Identity, Platform Boundary, Tenant Membership, Employee Identity)
 * - Multi-Tenant Switching with stale tenant cache invalidation hook
 * - Centralized RBAC & Scope authorization evaluator across all 8 role tiers
 * - Password Recovery & Authenticated Password Change with anti-enumeration & session revocation
 * - Web-Only Platform Super Admin boundary enforcement (blocked on ANDROID surface)
 * - Honest MFA (NOT_CONFIGURED when live TOTP factor service absent) & Email Delivery readiness (NOT_READY when SMTP absent)
 *
 * Note: Uses pure epoch milliseconds (`Long`) and SHA-256/SecureRandom for full API 24 compatibility.
 */
object UnifiedIamCrypto {
  private val random = SecureRandom()

  fun generateCryptographicTokenHex(byteLength: Int = 32): String {
    val bytes = ByteArray(byteLength)
    random.nextBytes(bytes)
    return bytes.toHex()
  }

  fun sha256Hex(raw: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
    return digest.toHex()
  }

  fun hashPasswordWithSalt(rawPassword: String, saltHex: String = generateCryptographicTokenHex(16)): Pair<String, String> {
    // Key-stretched SHA-256 iterations (API 24+ safe without storing plaintext credentials)
    var hash = "$saltHex:$rawPassword".toByteArray(Charsets.UTF_8)
    val md = MessageDigest.getInstance("SHA-256")
    repeat(1000) {
      hash = md.digest(hash)
    }
    return saltHex to hash.toHex()
  }

  fun verifyPassword(rawPassword: String, saltHex: String, expectedDigestHex: String): Boolean {
    val (_, candidate) = hashPasswordWithSalt(rawPassword, saltHex)
    return MessageDigest.isEqual(candidate.toByteArray(Charsets.UTF_8), expectedDigestHex.toByteArray(Charsets.UTF_8))
  }

  fun scrubSensitiveTokens(rawMessage: String): String =
    rawMessage
      .replace(Regex("[0-9a-fA-F]{48,}"), "[TOKEN-REDACTED]")
      .replace(Regex("Bearer\\s+[A-Za-z0-9._-]+", RegexOption.IGNORE_CASE), "Bearer [REDACTED]")

  private fun ByteArray.toHex(): String =
    joinToString(separator = "") { b -> "%02x".format(b.toInt() and 0xFF) }
}

data class UnifiedIamDirectoryState(
  val accounts: Map<String, AuthIdentityAccount> = emptyMap(),
  val platformAdmins: Map<String, PlatformIdentityBoundary> = emptyMap(),
  val tenants: Map<String, TenantWorkspaceRecord> = emptyMap(),
  val memberships: Map<String, TenantMembershipRecord> = emptyMap(),
  val invitations: Map<String, SecureInvitationRecord> = emptyMap(),
  val ownerApplications: Map<String, CompanyOwnerRegistrationApplication> = emptyMap(),
  val recoveryTokens: Map<String, PasswordRecoveryTokenRecord> = emptyMap(),
  val sessions: Map<String, UnifiedAuthSession> = emptyMap(),
  val mfaByUser: Map<String, MfaConfigStatus> = emptyMap(),
  val smtpConfigured: Boolean = false,
  val totpProviderConfigured: Boolean = false,
  val autoProvisionEnabled: Boolean = false,
  val tenantCacheClearCount: Int = 0,
  val lastClearedTenantCacheId: String? = null,
  val auditEvents: List<AuthSecurityAuditEvent> = emptyList(),
)

data class ProvisionedOwnerOutcome(
  val state: UnifiedIamDirectoryState,
  val tenant: TenantWorkspaceRecord,
  val ownerAccount: AuthIdentityAccount,
  val ownerMembership: TenantMembershipRecord,
  val application: CompanyOwnerRegistrationApplication,
)

data class InvitationIssuedOutcome(
  val state: UnifiedIamDirectoryState,
  val invitation: SecureInvitationRecord,
  val rawTokenForSecureDelivery: String,
  val emailReadiness: EmailDeliveryReadiness,
)

data class AuthLoginOutcome(
  val state: UnifiedIamDirectoryState,
  val session: UnifiedAuthSession,
)

class UnifiedIamEngine(
  private val sessionLifetimeMs: Long = 60 * 60 * 1000L,
  private val maxFailedAttempts: Int = 5,
  private val lockoutDurationMs: Long = 15 * 60 * 1000L,
) {

  fun validatePasswordPolicy(password: String): Result<Unit> {
    if (password.length < 12) {
      return Result.failure(IllegalArgumentException("Kata sandi minimal 12 karakter."))
    }
    if (!password.any { it.isUpperCase() } ||
      !password.any { it.isLowerCase() } ||
      !password.any { it.isDigit() } ||
      !password.any { !it.isLetterOrDigit() }
    ) {
      return Result.failure(
        IllegalArgumentException("Kata sandi harus memuat huruf besar, huruf kecil, angka, dan simbol."),
      )
    }
    return Result.success(Unit)
  }

  fun emailTemplateStatuses(state: UnifiedIamDirectoryState): List<AuthEmailTemplateStatus> {
    val readiness = if (state.smtpConfigured) EmailDeliveryReadiness.LIVE_READY else EmailDeliveryReadiness.NOT_READY
    val detail =
      if (state.smtpConfigured) {
        "Gateway SMTP terkonfigurasi dan siap mengirim notifikasi autentikasi."
      } else {
        "NOT READY: SMTP / penyedia email produksi belum dikonfigurasi pada project Supabase."
      }
    return AuthEmailTemplateCode.entries.map { tpl ->
      AuthEmailTemplateStatus(template = tpl, readiness = readiness, detail = detail)
    }
  }

  /**
   * Registers a Platform Super Admin strictly on the Web-only boundary.
   * Enforces separation: rejects if user holds any tenant membership.
   */
  fun registerWebPlatformSuperAdmin(
    state: UnifiedIamDirectoryState,
    userId: String,
    email: String,
    fullName: String,
    rawPassword: String,
    nowEpochMs: Long,
  ): Result<UnifiedIamDirectoryState> {
    validatePasswordPolicy(rawPassword).onFailure { return Result.failure(it) }
    val normalized = email.trim().lowercase()
    if (state.accounts.values.any { it.normalizedEmail == normalized }) {
      return Result.failure(IllegalStateException("Email sudah terdaftar pada sistem identitas."))
    }
    if (state.memberships.values.any { it.authUserId == userId }) {
      return Result.failure(SecurityException("Akun tenant tidak boleh merangkap Platform Super Admin."))
    }
    val (salt, digest) = UnifiedIamCrypto.hashPasswordWithSalt(rawPassword)
    val account =
      AuthIdentityAccount(
        authUserId = userId,
        email = normalized,
        fullName = fullName.trim(),
        state = AuthIdentityState.ACTIVE,
        emailVerified = true,
        passwordSaltHex = salt,
        passwordDigestHex = digest,
        isPlatformSuperAdmin = true,
        createdAtEpochMs = nowEpochMs,
        updatedAtEpochMs = nowEpochMs,
      )
    val boundary =
      PlatformIdentityBoundary(
        userId = userId,
        platformRole = NexRole.PLATFORM_SUPER_ADMIN,
        allowedSurface = AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN,
        mfaRequired = true,
        mfaStatus = state.mfaByUser[userId] ?: MfaConfigStatus.NOT_CONFIGURED,
        isActive = true,
      )
    val next =
      state.copy(
        accounts = state.accounts + (userId to account),
        platformAdmins = state.platformAdmins + (userId to boundary),
      )
    return Result.success(
      appendAudit(
        next,
        tenantId = null,
        actorUserId = userId,
        targetUserId = userId,
        surface = AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN,
        eventType = AuthAuditEventType.ROLE_ASSIGNED,
        outcome = "SUCCESS",
        summary = "Identitas Platform Super Admin Web-Only terdaftar.",
        nowEpochMs = nowEpochMs,
      ),
    )
  }

  /**
   * Intake registration for a new Company Owner.
   * Security guarantee: rejects any client-supplied role claim attempting self-escalation
   * (TENANT_OWNER / PLATFORM_SUPER_ADMIN) — role assignment happens strictly during trusted
   * server provisioning.
   */
  fun submitCompanyOwnerRegistration(
    state: UnifiedIamDirectoryState,
    legalCompanyName: String,
    displayCompanyName: String,
    ownerEmail: String,
    ownerFullName: String,
    rawPassword: String,
    clientRequestedRole: NexRole? = null,
    nowEpochMs: Long,
  ): Result<Pair<UnifiedIamDirectoryState, CompanyOwnerRegistrationApplication>> {
    if (clientRequestedRole != null) {
      return Result.failure(
        SecurityException("Penetapan role dari klien ditolak: peran TENANT_OWNER hanya diberikan melalui provisioning server tepercaya."),
      )
    }
    if (legalCompanyName.isBlank() || displayCompanyName.isBlank() || ownerFullName.isBlank()) {
      return Result.failure(IllegalArgumentException("Nama legal, nama perusahaan, dan nama pemilik wajib diisi."))
    }
    val normalized = ownerEmail.trim().lowercase()
    if (!normalized.contains("@") || !normalized.contains(".")) {
      return Result.failure(IllegalArgumentException("Format email bisnis tidak valid."))
    }
    validatePasswordPolicy(rawPassword).onFailure { return Result.failure(it) }
    if (state.accounts.values.any { it.normalizedEmail == normalized }) {
      return Result.failure(IllegalStateException("Email sudah memiliki akun NexHR; masuk lalu gunakan alur multi-tenant."))
    }

    val userId = "auth-owner-${UnifiedIamCrypto.generateCryptographicTokenHex(6)}"
    val appId = "reg-${UnifiedIamCrypto.generateCryptographicTokenHex(6)}"
    val (salt, digest) = UnifiedIamCrypto.hashPasswordWithSalt(rawPassword)
    val account =
      AuthIdentityAccount(
        authUserId = userId,
        email = normalized,
        fullName = ownerFullName.trim(),
        state = AuthIdentityState.PENDING_VERIFICATION,
        emailVerified = false,
        passwordSaltHex = salt,
        passwordDigestHex = digest,
        createdAtEpochMs = nowEpochMs,
        updatedAtEpochMs = nowEpochMs,
      )
    val application =
      CompanyOwnerRegistrationApplication(
        applicationId = appId,
        legalCompanyName = legalCompanyName.trim(),
        displayCompanyName = displayCompanyName.trim(),
        ownerEmail = normalized,
        ownerFullName = ownerFullName.trim(),
        authUserId = userId,
        status = CompanyRegistrationLifecycleStatus.VERIFICATION_PENDING,
        createdAtEpochMs = nowEpochMs,
      )
    val next =
      appendAudit(
        state.copy(
          accounts = state.accounts + (userId to account),
          ownerApplications = state.ownerApplications + (appId to application),
        ),
        tenantId = null,
        actorUserId = userId,
        targetUserId = userId,
        surface = AuthClientSurface.ANDROID,
        eventType = AuthAuditEventType.OWNER_REGISTERED,
        outcome = "SUCCESS",
        summary = "Pendaftaran calon pemilik perusahaan dicatat (menunggu verifikasi & provisioning tepercaya).",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(next to application)
  }

  /**
   * Server-trusted verification + tenant provisioning + primary TENANT_OWNER assignment.
   * Explicitly leaves `linkedEmployeeId = null` so Tenant Owner is NOT auto-created as an employee.
   */
  fun verifyAndProvisionCompanyOwner(
    state: UnifiedIamDirectoryState,
    applicationId: String,
    tenantId: String,
    nowEpochMs: Long,
  ): Result<ProvisionedOwnerOutcome> {
    val application =
      state.ownerApplications[applicationId]
        ?: return Result.failure(IllegalArgumentException("Aplikasi pendaftaran tidak ditemukan."))
    if (application.status == CompanyRegistrationLifecycleStatus.PROVISIONED) {
      return Result.failure(IllegalStateException("Tenant sudah diprovisioning sebelumnya (idempoten)."))
    }
    if (state.tenants.containsKey(tenantId)) {
      return Result.failure(IllegalStateException("ID tenant sudah digunakan."))
    }
    val account =
      state.accounts[application.authUserId]
        ?: return Result.failure(IllegalStateException("Akun auth pemilik tidak ditemukan."))
    if (state.platformAdmins.containsKey(account.authUserId)) {
      return Result.failure(SecurityException("Platform Super Admin tidak dapat menjadi Tenant Owner."))
    }

    val verifiedAccount =
      account.copy(
        state = AuthIdentityState.ACTIVE,
        emailVerified = true,
        updatedAtEpochMs = nowEpochMs,
      )
    val tenant =
      TenantWorkspaceRecord(
        tenantId = tenantId,
        companyName = application.displayCompanyName,
        status = "ACTIVE",
      )
    val membershipId = "mem-owner-$tenantId"
    val ownerMembership =
      TenantMembershipRecord(
        membershipId = membershipId,
        tenantId = tenantId,
        tenantName = tenant.companyName,
        tenantStatus = tenant.status,
        authUserId = verifiedAccount.authUserId,
        role = NexRole.TENANT_OWNER,
        scopeLevel = IamScopeLevel.TENANT,
        linkedEmployeeId = null, // Explicitly NOT auto-created as employee
        lifecycleState = MembershipLifecycleState.ACTIVE,
      )
    val updatedApp =
      application.copy(
        status = CompanyRegistrationLifecycleStatus.PROVISIONED,
        provisionedTenantId = tenantId,
        assignedOwnerMembershipId = membershipId,
      )

    var next =
      state.copy(
        accounts = state.accounts + (verifiedAccount.authUserId to verifiedAccount),
        tenants = state.tenants + (tenantId to tenant),
        memberships = state.memberships + (membershipId to ownerMembership),
        ownerApplications = state.ownerApplications + (applicationId to updatedApp),
      )
    next =
      appendAudit(
        next,
        tenantId = tenantId,
        actorUserId = verifiedAccount.authUserId,
        targetUserId = verifiedAccount.authUserId,
        surface = AuthClientSurface.ANDROID,
        eventType = AuthAuditEventType.EMAIL_VERIFIED,
        outcome = "SUCCESS",
        summary = "Email pemilik perusahaan terverifikasi.",
        nowEpochMs = nowEpochMs,
      )
    next =
      appendAudit(
        next,
        tenantId = tenantId,
        actorUserId = verifiedAccount.authUserId,
        targetUserId = verifiedAccount.authUserId,
        surface = AuthClientSurface.ANDROID,
        eventType = AuthAuditEventType.TENANT_PROVISIONED,
        outcome = "SUCCESS",
        summary = "Tenant baru diprovisioning dengan Pemilik Perusahaan pertama (non-karyawan default).",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(
      ProvisionedOwnerOutcome(
        state = next,
        tenant = tenant,
        ownerAccount = verifiedAccount,
        ownerMembership = ownerMembership,
        application = updatedApp,
      ),
    )
  }

  fun createInvitation(
    state: UnifiedIamDirectoryState,
    actorSession: UnifiedAuthSession,
    tenantId: String,
    recipientEmail: String,
    fullName: String,
    assignedRole: NexRole,
    purpose: InvitationPurpose,
    scopedBranchIds: Set<String> = emptySet(),
    scopedDepartmentIds: Set<String> = emptySet(),
    linkedEmployeeId: String? = null,
    expiresInHours: Long = 72L,
    nowEpochMs: Long,
  ): Result<InvitationIssuedOutcome> {
    if (!actorSession.isValidAt(nowEpochMs)) {
      return Result.failure(SecurityException("Sesi aktor tidak valid atau kedaluwarsa."))
    }
    if (actorSession.surface == AuthClientSurface.ANDROID && assignedRole == NexRole.PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("PLATFORM_SUPER_ADMIN tidak boleh diundang ke tenant."))
    }
    if (assignedRole == NexRole.PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("Peran PLATFORM_SUPER_ADMIN tidak boleh dibuat lewat undangan tenant."))
    }
    if (!authorizeAction(
        session = actorSession,
        targetTenantId = tenantId,
        resource = IamModuleResource.INVITATIONS,
        action = IamPermissionAction.CREATE,
        nowEpochMs = nowEpochMs,
      ).isSuccess
    ) {
      return Result.failure(SecurityException("Aktor tidak memiliki izin membuat undangan untuk tenant ini."))
    }
    val tenant =
      state.tenants[tenantId]
        ?: return Result.failure(IllegalArgumentException("Tenant target tidak ditemukan."))
    val normalizedEmail = recipientEmail.trim().lowercase()
    if (!normalizedEmail.contains("@")) {
      return Result.failure(IllegalArgumentException("Email penerima undangan tidak valid."))
    }
    if (purpose == InvitationPurpose.EMPLOYEE_JOIN && linkedEmployeeId.isNullOrBlank()) {
      return Result.failure(IllegalArgumentException("Undangan karyawan wajib terhubung ke ID karyawan dalam tenant yang sama."))
    }

    val rawToken = UnifiedIamCrypto.generateCryptographicTokenHex(32)
    val tokenHash = UnifiedIamCrypto.sha256Hex(rawToken)
    val inviteId = "inv-${UnifiedIamCrypto.generateCryptographicTokenHex(6)}"
    val invitation =
      SecureInvitationRecord(
        invitationId = inviteId,
        tenantId = tenantId,
        tenantName = tenant.companyName,
        email = normalizedEmail,
        fullName = fullName.trim(),
        role = assignedRole,
        purpose = purpose,
        scopeLevel = IamPermissionCatalog.defaultScopeForRole(assignedRole),
        scopedBranchIds = scopedBranchIds,
        scopedDepartmentIds = scopedDepartmentIds,
        linkedEmployeeId = linkedEmployeeId,
        tokenHashSha256 = tokenHash,
        status = InvitationLifecycleStatus.PENDING,
        expiresAtEpochMs = nowEpochMs + expiresInHours.coerceIn(1L, 168L) * 3_600_000L,
        createdByUserId = actorSession.authUserId,
        createdAtEpochMs = nowEpochMs,
      )
    val next =
      appendAudit(
        state.copy(invitations = state.invitations + (inviteId to invitation)),
        tenantId = tenantId,
        actorUserId = actorSession.authUserId,
        targetUserId = null,
        surface = actorSession.surface,
        eventType = AuthAuditEventType.INVITATION_CREATED,
        outcome = "SUCCESS",
        summary = "Undangan kriptografis dibuat untuk peran ${assignedRole.displayName}.",
        nowEpochMs = nowEpochMs,
      )
    val readiness = if (next.smtpConfigured) EmailDeliveryReadiness.LIVE_READY else EmailDeliveryReadiness.NOT_READY
    return Result.success(InvitationIssuedOutcome(next, invitation, rawToken, readiness))
  }

  fun revokeInvitation(
    state: UnifiedIamDirectoryState,
    actorSession: UnifiedAuthSession,
    tenantId: String,
    invitationId: String,
    reason: String,
    nowEpochMs: Long,
  ): Result<UnifiedIamDirectoryState> {
    if (!authorizeAction(
        session = actorSession,
        targetTenantId = tenantId,
        resource = IamModuleResource.INVITATIONS,
        action = IamPermissionAction.MANAGE,
        nowEpochMs = nowEpochMs,
      ).isSuccess &&
      !authorizeAction(
        session = actorSession,
        targetTenantId = tenantId,
        resource = IamModuleResource.INVITATIONS,
        action = IamPermissionAction.CREATE,
        nowEpochMs = nowEpochMs,
      ).isSuccess
    ) {
      return Result.failure(SecurityException("Tidak memiliki izin mencabut undangan."))
    }
    val inv =
      state.invitations[invitationId]
        ?: return Result.failure(IllegalArgumentException("Undangan tidak ditemukan."))
    if (inv.tenantId != tenantId) {
      return Result.failure(SecurityException("Dilarang mencabut undangan milik tenant lain."))
    }
    if (inv.status != InvitationLifecycleStatus.PENDING) {
      return Result.failure(IllegalStateException("Hanya undangan PENDING yang dapat dicabut."))
    }
    val revoked =
      inv.copy(
        status = InvitationLifecycleStatus.REVOKED,
        revokedByUserId = actorSession.authUserId,
        revokedAtEpochMs = nowEpochMs,
        revokeReason = reason.ifBlank { "Dicabut oleh admin" },
      )
    val next =
      appendAudit(
        state.copy(invitations = state.invitations + (invitationId to revoked)),
        tenantId = tenantId,
        actorUserId = actorSession.authUserId,
        targetUserId = null,
        surface = actorSession.surface,
        eventType = AuthAuditEventType.INVITATION_REVOKED,
        outcome = "SUCCESS",
        summary = "Undangan dicabut: ${revoked.revokeReason}",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(next)
  }

  /**
   * Accepts a single-use cryptographic invitation.
   * - Validates hash match, expiry, revocation, single-use state, email binding, and anti-escalation.
   * - Reuses existing Auth identity when the email already has a NexHR account (multi-tenant join without duplicating Auth user).
   * - Creates a fresh Auth identity if `rawPassword` is supplied for a brand-new user.
   */
  fun acceptInvitation(
    state: UnifiedIamDirectoryState,
    rawToken: String,
    claimingEmail: String,
    newPasswordIfFirstAccount: String? = null,
    expectedTenantIdGuard: String? = null,
    nowEpochMs: Long,
  ): Result<Pair<UnifiedIamDirectoryState, TenantMembershipRecord>> {
    val cleanEmail = claimingEmail.trim().lowercase()
    val digest = UnifiedIamCrypto.sha256Hex(rawToken.trim())
    val invitation =
      state.invitations.values.firstOrNull { it.tokenHashSha256 == digest }
        ?: return Result.failure(SecurityException("Token undangan tidak valid."))

    if (expectedTenantIdGuard != null && invitation.tenantId != expectedTenantIdGuard) {
      return Result.failure(SecurityException("Token undangan bukan untuk tenant target tersebut."))
    }
    if (invitation.status == InvitationLifecycleStatus.ACCEPTED) {
      return Result.failure(SecurityException("Token undangan sudah pernah digunakan (single-use)."))
    }
    if (invitation.status == InvitationLifecycleStatus.REVOKED) {
      return Result.failure(SecurityException("Undangan telah dicabut oleh administrator."))
    }
    if (invitation.status == InvitationLifecycleStatus.EXPIRED || invitation.expiresAtEpochMs <= nowEpochMs) {
      return Result.failure(IllegalStateException("Token undangan sudah kedaluwarsa."))
    }
    if (invitation.email != cleanEmail) {
      return Result.failure(SecurityException("Email akun tidak cocok dengan penerima undangan."))
    }
    if (invitation.role == NexRole.PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("Peran PLATFORM_SUPER_ADMIN tidak diizinkan lewat undangan tenant."))
    }

    val existingAccount = state.accounts.values.firstOrNull { it.normalizedEmail == cleanEmail }
    val resolvedAccount: AuthIdentityAccount
    if (existingAccount != null) {
      if (existingAccount.isPlatformSuperAdmin || state.platformAdmins.containsKey(existingAccount.authUserId)) {
        return Result.failure(SecurityException("Platform Super Admin tidak dapat bergabung ke tenant perusahaan."))
      }
      resolvedAccount =
        existingAccount.copy(
          state = AuthIdentityState.ACTIVE,
          emailVerified = true,
          updatedAtEpochMs = nowEpochMs,
        )
    } else {
      val pw =
        newPasswordIfFirstAccount
          ?: return Result.failure(IllegalArgumentException("Pengguna baru wajib menetapkan kata sandi yang memenuhi kebijakan keamanan."))
      validatePasswordPolicy(pw).onFailure { return Result.failure(it) }
      val (salt, pwDigest) = UnifiedIamCrypto.hashPasswordWithSalt(pw)
      val newUserId = "auth-usr-${UnifiedIamCrypto.generateCryptographicTokenHex(6)}"
      resolvedAccount =
        AuthIdentityAccount(
          authUserId = newUserId,
          email = cleanEmail,
          fullName = invitation.fullName,
          state = AuthIdentityState.ACTIVE,
          emailVerified = true,
          passwordSaltHex = salt,
          passwordDigestHex = pwDigest,
          createdAtEpochMs = nowEpochMs,
          updatedAtEpochMs = nowEpochMs,
        )
    }

    val acceptedInv =
      invitation.copy(
        status = InvitationLifecycleStatus.ACCEPTED,
        acceptedByUserId = resolvedAccount.authUserId,
        acceptedAtEpochMs = nowEpochMs,
      )

    val membershipId = "mem-${invitation.tenantId}-${resolvedAccount.authUserId}"
    val newMembership =
      TenantMembershipRecord(
        membershipId = membershipId,
        tenantId = invitation.tenantId,
        tenantName = invitation.tenantName,
        tenantStatus = state.tenants[invitation.tenantId]?.status ?: "ACTIVE",
        authUserId = resolvedAccount.authUserId,
        role = invitation.role,
        scopeLevel = invitation.scopeLevel,
        scopedBranchIds = invitation.scopedBranchIds,
        scopedDepartmentIds = invitation.scopedDepartmentIds,
        linkedEmployeeId = invitation.linkedEmployeeId,
        lifecycleState = MembershipLifecycleState.ACTIVE,
      )

    val next =
      appendAudit(
        state.copy(
          accounts = state.accounts + (resolvedAccount.authUserId to resolvedAccount),
          invitations = state.invitations + (invitation.invitationId to acceptedInv),
          memberships = state.memberships + (membershipId to newMembership),
        ),
        tenantId = invitation.tenantId,
        actorUserId = resolvedAccount.authUserId,
        targetUserId = resolvedAccount.authUserId,
        surface = AuthClientSurface.ANDROID,
        eventType = AuthAuditEventType.INVITATION_ACCEPTED,
        outcome = "SUCCESS",
        summary =
          if (existingAccount != null) {
            "Pengguna eksisting bergabung ke tenant ${invitation.tenantName} tanpa duplikasi akun Auth."
          } else {
            "Undangan diterima dan akun pengguna baru diaktifkan pada ${invitation.tenantName}."
          },
        nowEpochMs = nowEpochMs,
      )

    return Result.success(next to newMembership)
  }

  /**
   * Unified login across Android and Web surfaces.
   * - Anti-enumeration generic error for invalid credentials.
   * - Tracks brute-force lockout.
   * - Enforces Web-only boundary for Platform Super Admin (never permitted on ANDROID).
   * - Rejects unverified, suspended, or membership-less tenant accounts.
   */
  fun loginWithEmailPassword(
    state: UnifiedIamDirectoryState,
    email: String,
    rawPassword: String,
    surface: AuthClientSurface,
    deviceLabel: String = "Android Handheld",
    preferredTenantId: String? = null,
    nowEpochMs: Long,
  ): Result<AuthLoginOutcome> {
    val cleanEmail = email.trim().lowercase()
    val account = state.accounts.values.firstOrNull { it.normalizedEmail == cleanEmail }
    if (account == null) {
      val audited =
        appendAudit(
          state,
          tenantId = null,
          actorUserId = null,
          targetUserId = null,
          surface = surface,
          eventType = AuthAuditEventType.LOGIN_FAILED,
          outcome = "FAILURE",
          summary = "Percobaan login gagal (kredensial tidak cocok).",
          nowEpochMs = nowEpochMs,
        )
      return Result.failure(AuthenticationFailureException("Email atau kata sandi tidak valid.", audited))
    }

    if (account.lockedUntilEpochMs != null && account.lockedUntilEpochMs > nowEpochMs) {
      return Result.failure(
        AuthenticationFailureException(
          "Akun dikunci sementara karena terlalu banyak percobaan gagal.",
          state,
        ),
      )
    }

    if (!UnifiedIamCrypto.verifyPassword(rawPassword, account.passwordSaltHex, account.passwordDigestHex)) {
      val newFailed = account.failedLoginCount + 1
      val lockUntil = if (newFailed >= maxFailedAttempts) nowEpochMs + lockoutDurationMs else null
      val updatedAcc =
        account.copy(
          failedLoginCount = newFailed,
          lockedUntilEpochMs = lockUntil,
          updatedAtEpochMs = nowEpochMs,
        )
      val audited =
        appendAudit(
          state.copy(accounts = state.accounts + (account.authUserId to updatedAcc)),
          tenantId = null,
          actorUserId = account.authUserId,
          targetUserId = account.authUserId,
          surface = surface,
          eventType = AuthAuditEventType.LOGIN_FAILED,
          outcome = "FAILURE",
          summary = "Percobaan kata sandi gagal ($newFailed/$maxFailedAttempts).",
          nowEpochMs = nowEpochMs,
        )
      return Result.failure(AuthenticationFailureException("Email atau kata sandi tidak valid.", audited))
    }

    if (!account.emailVerified || account.state == AuthIdentityState.PENDING_VERIFICATION) {
      return Result.failure(
        AuthenticationFailureException("Email akun belum terverifikasi. Selesaikan verifikasi email terlebih dahulu.", state),
      )
    }
    if (account.state == AuthIdentityState.DISABLED || account.state == AuthIdentityState.SUSPENDED) {
      return Result.failure(
        AuthenticationFailureException("Akun dinonaktifkan atau ditangguhkan oleh administrator.", state),
      )
    }

    // Strict Web-only Platform Super Admin boundary
    val platformBoundary = state.platformAdmins[account.authUserId]
    if (account.isPlatformSuperAdmin || platformBoundary != null) {
      if (surface != AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN) {
        val blockedState =
          appendAudit(
            state,
            tenantId = null,
            actorUserId = account.authUserId,
            targetUserId = account.authUserId,
            surface = surface,
            eventType = AuthAuditEventType.PLATFORM_ADMIN_BOUNDARY_BLOCKED,
            outcome = "DENIED",
            summary = "Akses Platform Super Admin ditolak pada surface ${surface.wireName}.",
            nowEpochMs = nowEpochMs,
          )
        return Result.failure(
          AuthenticationFailureException(
            "Platform Super Admin hanya dapat diakses melalui portal web terpisah — diblokir di Android.",
            blockedState,
          ),
        )
      }
      val session =
        UnifiedAuthSession(
          sessionId = "sess-${UnifiedIamCrypto.generateCryptographicTokenHex(8)}",
          authUserId = account.authUserId,
          email = account.email,
          fullName = account.fullName,
          surface = surface,
          deviceLabel = deviceLabel,
          activeTenantId = null,
          activeMembership = null,
          availableMemberships = emptyList(),
          permissions = IamPermissionCatalog.permissionsForRole(NexRole.PLATFORM_SUPER_ADMIN),
          mfaStatus = state.mfaByUser[account.authUserId] ?: MfaConfigStatus.NOT_CONFIGURED,
          mfaRequiredForActiveRole = true,
          permissionEpoch = 1,
          issuedAtEpochMs = nowEpochMs,
          expiresAtEpochMs = nowEpochMs + sessionLifetimeMs,
          lastReauthEpochMs = nowEpochMs,
        )
      val next =
        appendAudit(
          state.copy(
            accounts = state.accounts + (account.authUserId to account.copy(failedLoginCount = 0, lockedUntilEpochMs = null)),
            sessions = state.sessions + (session.sessionId to session),
          ),
          tenantId = null,
          actorUserId = account.authUserId,
          targetUserId = account.authUserId,
          surface = surface,
          eventType = AuthAuditEventType.LOGIN_SUCCESS,
          outcome = "SUCCESS",
          summary = "Login Platform Super Admin berhasil melalui portal Web.",
          nowEpochMs = nowEpochMs,
        )
      return Result.success(AuthLoginOutcome(next, session))
    }

    // Tenant user context resolution — strictly from server memberships
    val usableMemberships =
      state.memberships.values.filter { m ->
        m.authUserId == account.authUserId &&
          m.isUsableAt(nowEpochMs) &&
          (state.tenants[m.tenantId]?.status?.uppercase() !in setOf("SUSPENDED", "CLOSED", "ARCHIVED"))
      }
    if (usableMemberships.isEmpty()) {
      return Result.failure(
        AuthenticationFailureException(
          "Tidak ada keanggotaan tenant aktif untuk akun ini (atau keanggotaan ditangguhkan/dicabut).",
          state,
        ),
      )
    }

    val chosenMembership =
      if (preferredTenantId != null) {
        usableMemberships.firstOrNull { it.tenantId == preferredTenantId }
          ?: return Result.failure(
            AuthenticationFailureException("Keanggotaan pada tenant yang dipilih tidak aktif atau tidak sah.", state),
          )
      } else {
        usableMemberships.first()
      }

    val session =
      UnifiedAuthSession(
        sessionId = "sess-${UnifiedIamCrypto.generateCryptographicTokenHex(8)}",
        authUserId = account.authUserId,
        email = account.email,
        fullName = account.fullName,
        surface = surface,
        deviceLabel = deviceLabel,
        activeTenantId = chosenMembership.tenantId,
        activeMembership = chosenMembership,
        availableMemberships = usableMemberships,
        permissions = IamPermissionCatalog.permissionsForRole(chosenMembership.role),
        mfaStatus = state.mfaByUser[account.authUserId] ?: MfaConfigStatus.NOT_CONFIGURED,
        mfaRequiredForActiveRole = IamPermissionCatalog.requiresMfaInProduction(chosenMembership.role),
        permissionEpoch = chosenMembership.permissionEpoch,
        issuedAtEpochMs = nowEpochMs,
        expiresAtEpochMs = nowEpochMs + sessionLifetimeMs,
        lastReauthEpochMs = nowEpochMs,
      )
    val clearedAccount = account.copy(failedLoginCount = 0, lockedUntilEpochMs = null, updatedAtEpochMs = nowEpochMs)
    val next =
      appendAudit(
        state.copy(
          accounts = state.accounts + (account.authUserId to clearedAccount),
          sessions = state.sessions + (session.sessionId to session),
        ),
        tenantId = chosenMembership.tenantId,
        actorUserId = account.authUserId,
        targetUserId = account.authUserId,
        surface = surface,
        eventType = AuthAuditEventType.LOGIN_SUCCESS,
        outcome = "SUCCESS",
        summary = "Login berhasil pada tenant ${chosenMembership.tenantName} sebagai ${chosenMembership.role.displayName}.",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(AuthLoginOutcome(next, session))
  }

  /**
   * Safe Multi-Tenant Switcher:
   * - Validates active, non-suspended, non-revoked membership for `targetTenantId`
   * - Never allows role escalation or switching to Platform Super Admin
   * - Triggers tenant cache clear counter & updates active session context
   */
  fun switchActiveTenant(
    state: UnifiedIamDirectoryState,
    sessionId: String,
    targetTenantId: String,
    nowEpochMs: Long,
  ): Result<AuthLoginOutcome> {
    val session =
      state.sessions[sessionId]
        ?: return Result.failure(SecurityException("Sesi autentikasi tidak ditemukan."))
    if (!session.isValidAt(nowEpochMs)) {
      return Result.failure(SecurityException("Sesi telah berakhir atau dicabut. Silakan login ulang."))
    }
    if (session.surface == AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("Platform Super Admin tidak dapat masuk sebagai anggota tenant."))
    }
    val targetMembership =
      state.memberships.values.firstOrNull { m ->
        m.authUserId == session.authUserId && m.tenantId == targetTenantId
      } ?: return Result.failure(SecurityException("Anda bukan anggota dari tenant target."))

    val tenantStatus = state.tenants[targetTenantId]?.status ?: targetMembership.tenantStatus
    if (!targetMembership.isUsableAt(nowEpochMs) || tenantStatus.uppercase() in setOf("SUSPENDED", "CLOSED", "ARCHIVED")) {
      return Result.failure(SecurityException("Keanggotaan atau status tenant target ditangguhkan/dicabut/kedaluwarsa."))
    }

    val updatedMemberships =
      state.memberships.values.filter { m ->
        m.authUserId == session.authUserId &&
          m.isUsableAt(nowEpochMs) &&
          (state.tenants[m.tenantId]?.status?.uppercase() !in setOf("SUSPENDED", "CLOSED", "ARCHIVED"))
      }

    val updatedSession =
      session.copy(
        activeTenantId = targetMembership.tenantId,
        activeMembership = targetMembership,
        availableMemberships = updatedMemberships,
        permissions = IamPermissionCatalog.permissionsForRole(targetMembership.role),
        mfaRequiredForActiveRole = IamPermissionCatalog.requiresMfaInProduction(targetMembership.role),
        permissionEpoch = targetMembership.permissionEpoch,
      )
    val next =
      appendAudit(
        state.copy(
          sessions = state.sessions + (sessionId to updatedSession),
          tenantCacheClearCount = state.tenantCacheClearCount + 1,
          lastClearedTenantCacheId = session.activeTenantId,
        ),
        tenantId = targetTenantId,
        actorUserId = session.authUserId,
        targetUserId = session.authUserId,
        surface = session.surface,
        eventType = AuthAuditEventType.TENANT_SWITCHED,
        outcome = "SUCCESS",
        summary = "Konteks tenant dialihkan ke ${targetMembership.tenantName} (cache tenant sebelumnya dibersihkan).",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(AuthLoginOutcome(next, updatedSession))
  }

  /**
   * Centralized RBAC + Scope Authorization Evaluator across all 8 roles.
   */
  fun authorizeAction(
    session: UnifiedAuthSession,
    targetTenantId: String?,
    resource: IamModuleResource,
    action: IamPermissionAction,
    targetBranchId: String? = null,
    targetDepartmentId: String? = null,
    targetTeamId: String? = null,
    targetOwnerEmployeeId: String? = null,
    nowEpochMs: Long,
  ): Result<IamScopeLevel> {
    if (!session.isValidAt(nowEpochMs)) {
      return Result.failure(SecurityException("Sesi autentikasi kedaluwarsa atau dicabut."))
    }

    // Platform Super Admin Web-Only check
    if (resource == IamModuleResource.PLATFORM_OPERATIONS) {
      val allowed =
        session.surface == AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN &&
          session.permissions.any { it.resource == resource && it.action == action }
      return if (allowed) Result.success(IamScopeLevel.PLATFORM)
      else Result.failure(SecurityException("Operasi platform hanya diizinkan untuk Platform Super Admin di portal web."))
    }

    val membership =
      session.activeMembership
        ?: return Result.failure(SecurityException("Tidak ada keanggotaan tenant aktif pada sesi ini."))
    if (!membership.isUsable) {
      return Result.failure(SecurityException("Keanggotaan tenant tidak aktif atau ditangguhkan."))
    }
    if (targetTenantId != null && membership.tenantId != targetTenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }

    val matchingRule =
      session.permissions.firstOrNull { rule ->
        rule.resource == resource && (rule.action == action || rule.action == IamPermissionAction.MANAGE)
      } ?: return Result.failure(SecurityException("Peran ${membership.role.displayName} tidak memiliki izin ${resource.code}.${action.code}."))

    val scope =
      if (membership.scopeLevel.rank <= matchingRule.maxScope.rank) membership.scopeLevel else matchingRule.maxScope

    when (scope) {
      IamScopeLevel.PLATFORM -> Unit
      IamScopeLevel.TENANT -> Unit
      IamScopeLevel.BRANCH -> {
        if (targetBranchId != null &&
          membership.scopedBranchIds.isNotEmpty() &&
          targetBranchId !in membership.scopedBranchIds
        ) {
          return Result.failure(SecurityException("Di luar cakupan cabang yang ditugaskan."))
        }
      }
      IamScopeLevel.DEPARTMENT -> {
        if (targetDepartmentId != null &&
          membership.scopedDepartmentIds.isNotEmpty() &&
          targetDepartmentId !in membership.scopedDepartmentIds
        ) {
          return Result.failure(SecurityException("Di luar cakupan departemen yang ditugaskan."))
        }
      }
      IamScopeLevel.TEAM, IamScopeLevel.ASSIGNED_EMPLOYEES -> {
        val inTeam = targetTeamId != null && membership.scopedTeamIds.isNotEmpty() && targetTeamId in membership.scopedTeamIds
        val isOwn = targetOwnerEmployeeId != null && targetOwnerEmployeeId == membership.linkedEmployeeId
        if ((targetTeamId != null && membership.scopedTeamIds.isNotEmpty() && !inTeam) && !isOwn) {
          return Result.failure(SecurityException("Di luar cakupan tim/bawahan langsung."))
        }
      }
      IamScopeLevel.OWN_RECORDS -> {
        if (targetOwnerEmployeeId != null && targetOwnerEmployeeId != membership.linkedEmployeeId) {
          return Result.failure(SecurityException("Karyawan hanya dapat mengakses data miliknya sendiri."))
        }
      }
    }
    return Result.success(scope)
  }

  /**
   * Anti-enumeration password recovery initiation.
   * Returns a generic response message regardless of whether the email exists, and returns
   * the raw recovery token out-of-band ONLY if an active account matched (for server email dispatch).
   */
  fun requestPasswordRecovery(
    state: UnifiedIamDirectoryState,
    email: String,
    nowEpochMs: Long,
  ): Triple<UnifiedIamDirectoryState, String, String?> {
    val cleanEmail = email.trim().lowercase()
    val genericMessage =
      "Jika email terdaftar pada sistem NexHR, tautan pemulihan kata sandi akan disiapkan melalui gateway email resmi."
    val account = state.accounts.values.firstOrNull { it.normalizedEmail == cleanEmail }
      ?: return Triple(state, genericMessage, null)

    val rawToken = UnifiedIamCrypto.generateCryptographicTokenHex(32)
    val tokenHash = UnifiedIamCrypto.sha256Hex(rawToken)
    val recId = "rec-${UnifiedIamCrypto.generateCryptographicTokenHex(6)}"
    val tokenRecord =
      PasswordRecoveryTokenRecord(
        recoveryId = recId,
        authUserId = account.authUserId,
        tokenHashSha256 = tokenHash,
        expiresAtEpochMs = nowEpochMs + 30 * 60 * 1000L,
      )
    val next =
      appendAudit(
        state.copy(recoveryTokens = state.recoveryTokens + (recId to tokenRecord)),
        tenantId = null,
        actorUserId = account.authUserId,
        targetUserId = account.authUserId,
        surface = AuthClientSurface.ANDROID,
        eventType = AuthAuditEventType.PASSWORD_RECOVERY_REQUESTED,
        outcome = "SUCCESS",
        summary = "Permintaan pemulihan kata sandi dicatat (anti-enumerasi aktif).",
        nowEpochMs = nowEpochMs,
      )
    return Triple(next, genericMessage, rawToken)
  }

  fun completePasswordRecovery(
    state: UnifiedIamDirectoryState,
    rawToken: String,
    newPassword: String,
    nowEpochMs: Long,
  ): Result<UnifiedIamDirectoryState> {
    validatePasswordPolicy(newPassword).onFailure { return Result.failure(it) }
    val digest = UnifiedIamCrypto.sha256Hex(rawToken.trim())
    val rec =
      state.recoveryTokens.values.firstOrNull { it.tokenHashSha256 == digest }
        ?: return Result.failure(SecurityException("Token pemulihan kata sandi tidak valid."))
    if (rec.usedAtEpochMs != null) {
      return Result.failure(SecurityException("Token pemulihan sudah pernah digunakan."))
    }
    if (rec.expiresAtEpochMs <= nowEpochMs) {
      return Result.failure(IllegalStateException("Token pemulihan sudah kedaluwarsa."))
    }
    val account =
      state.accounts[rec.authUserId]
        ?: return Result.failure(IllegalStateException("Akun tidak ditemukan."))

    val (salt, pwDigest) = UnifiedIamCrypto.hashPasswordWithSalt(newPassword)
    val updatedAcc =
      account.copy(
        passwordSaltHex = salt,
        passwordDigestHex = pwDigest,
        passwordVersion = account.passwordVersion + 1,
        failedLoginCount = 0,
        lockedUntilEpochMs = null,
        updatedAtEpochMs = nowEpochMs,
      )
    val updatedSessions =
      state.sessions.mapValues { (_, s) ->
        if (s.authUserId == account.authUserId && s.revokedAtEpochMs == null) {
          s.copy(revokedAtEpochMs = nowEpochMs, revokeReason = "Password recovery reset all sessions")
        } else {
          s
        }
      }
    val next =
      appendAudit(
        state.copy(
          accounts = state.accounts + (account.authUserId to updatedAcc),
          recoveryTokens = state.recoveryTokens + (rec.recoveryId to rec.copy(usedAtEpochMs = nowEpochMs)),
          sessions = updatedSessions,
        ),
        tenantId = null,
        actorUserId = account.authUserId,
        targetUserId = account.authUserId,
        surface = AuthClientSurface.ANDROID,
        eventType = AuthAuditEventType.PASSWORD_RECOVERY_COMPLETED,
        outcome = "SUCCESS",
        summary = "Kata sandi diatur ulang dan seluruh sesi aktif sebelumnya dicabut.",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(next)
  }

  fun changePasswordAuthenticated(
    state: UnifiedIamDirectoryState,
    sessionId: String,
    currentPassword: String,
    newPassword: String,
    nowEpochMs: Long,
  ): Result<UnifiedIamDirectoryState> {
    val session = state.sessions[sessionId]
      ?: return Result.failure(SecurityException("Sesi tidak valid."))
    if (!session.isValidAt(nowEpochMs)) {
      return Result.failure(SecurityException("Sesi kedaluwarsa."))
    }
    val account = state.accounts[session.authUserId]
      ?: return Result.failure(IllegalStateException("Akun tidak ditemukan."))
    if (!UnifiedIamCrypto.verifyPassword(currentPassword, account.passwordSaltHex, account.passwordDigestHex)) {
      return Result.failure(SecurityException("Kata sandi saat ini tidak cocok."))
    }
    validatePasswordPolicy(newPassword).onFailure { return Result.failure(it) }
    val (salt, pwDigest) = UnifiedIamCrypto.hashPasswordWithSalt(newPassword)
    val updatedAcc =
      account.copy(
        passwordSaltHex = salt,
        passwordDigestHex = pwDigest,
        passwordVersion = account.passwordVersion + 1,
        updatedAtEpochMs = nowEpochMs,
      )
    val updatedSessions =
      state.sessions.mapValues { (_, s) ->
        if (s.authUserId == account.authUserId && s.sessionId != sessionId && s.revokedAtEpochMs == null) {
          s.copy(revokedAtEpochMs = nowEpochMs, revokeReason = "Password changed")
        } else {
          s
        }
      }
    val next =
      appendAudit(
        state.copy(
          accounts = state.accounts + (account.authUserId to updatedAcc),
          sessions = updatedSessions,
        ),
        tenantId = session.activeTenantId,
        actorUserId = account.authUserId,
        targetUserId = account.authUserId,
        surface = session.surface,
        eventType = AuthAuditEventType.PASSWORD_CHANGED,
        outcome = "SUCCESS",
        summary = "Kata sandi diperbarui; sesi perangkat lain dicabut otomatis.",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(next)
  }

  fun refreshSession(
    state: UnifiedIamDirectoryState,
    sessionId: String,
    nowEpochMs: Long,
  ): Result<AuthLoginOutcome> {
    val session = state.sessions[sessionId]
      ?: return Result.failure(SecurityException("Sesi tidak ditemukan."))
    if (!session.isValidAt(nowEpochMs)) {
      return Result.failure(SecurityException("Sesi sudah berakhir atau dicabut; tidak dapat diperbarui."))
    }
    val activeMembership = session.activeMembership
    if (activeMembership != null) {
      val latestMembership = state.memberships[activeMembership.membershipId]
      if (latestMembership == null || !latestMembership.isUsableAt(nowEpochMs)) {
        val revokedSession = session.copy(revokedAtEpochMs = nowEpochMs, revokeReason = "Membership suspended, revoked, or expired")
        return Result.failure(
          AuthenticationFailureException(
            "Keanggotaan tenant Anda telah ditangguhkan, dicabut, atau kedaluwarsa.",
            state.copy(sessions = state.sessions + (sessionId to revokedSession)),
          ),
        )
      }
    }
    val refreshed = session.copy(expiresAtEpochMs = nowEpochMs + sessionLifetimeMs)
    return Result.success(AuthLoginOutcome(state.copy(sessions = state.sessions + (sessionId to refreshed)), refreshed))
  }

  fun logoutSession(
    state: UnifiedIamDirectoryState,
    sessionId: String,
    revokeAllDevices: Boolean,
    nowEpochMs: Long,
  ): UnifiedIamDirectoryState {
    val target = state.sessions[sessionId] ?: return state
    val updatedSessions =
      state.sessions.mapValues { (_, s) ->
        val matches = if (revokeAllDevices) s.authUserId == target.authUserId else s.sessionId == sessionId
        if (matches && s.revokedAtEpochMs == null) {
          s.copy(
            revokedAtEpochMs = nowEpochMs,
            revokeReason = if (revokeAllDevices) "Logout all devices" else "User logout",
          )
        } else {
          s
        }
      }
    return appendAudit(
      state.copy(
        sessions = updatedSessions,
        tenantCacheClearCount = state.tenantCacheClearCount + 1,
        lastClearedTenantCacheId = target.activeTenantId,
      ),
      tenantId = target.activeTenantId,
      actorUserId = target.authUserId,
      targetUserId = target.authUserId,
      surface = target.surface,
      eventType = if (revokeAllDevices) AuthAuditEventType.LOGOUT_ALL else AuthAuditEventType.LOGOUT,
      outcome = "SUCCESS",
      summary = if (revokeAllDevices) "Keluar dari seluruh perangkat berhasil." else "Logout sesi aktif berhasil.",
      nowEpochMs = nowEpochMs,
    )
  }

  fun suspendOrRevokeMembership(
    state: UnifiedIamDirectoryState,
    actorSession: UnifiedAuthSession,
    membershipId: String,
    newState: MembershipLifecycleState,
    reason: String,
    nowEpochMs: Long,
  ): Result<UnifiedIamDirectoryState> {
    if (newState !in setOf(MembershipLifecycleState.SUSPENDED, MembershipLifecycleState.REVOKED)) {
      return Result.failure(IllegalArgumentException("Gunakan fungsi ini hanya untuk SUSPENDED atau REVOKED."))
    }
    val targetMembership =
      state.memberships[membershipId]
        ?: return Result.failure(IllegalArgumentException("Membership tidak ditemukan."))
    if (!authorizeAction(
        session = actorSession,
        targetTenantId = targetMembership.tenantId,
        resource = IamModuleResource.ROLES_PERMISSIONS,
        action = IamPermissionAction.MANAGE,
        nowEpochMs = nowEpochMs,
      ).isSuccess &&
      !authorizeAction(
        session = actorSession,
        targetTenantId = targetMembership.tenantId,
        resource = IamModuleResource.INVITATIONS,
        action = IamPermissionAction.MANAGE,
        nowEpochMs = nowEpochMs,
      ).isSuccess
    ) {
      return Result.failure(SecurityException("Aktor tidak berwenang mengubah status keanggotaan."))
    }

    // Sole-owner protection: a tenant must retain at least one ACTIVE TENANT_OWNER
    if (targetMembership.role == NexRole.TENANT_OWNER && targetMembership.lifecycleState == MembershipLifecycleState.ACTIVE) {
      val otherActiveOwners =
        state.memberships.values.count { m ->
          m.tenantId == targetMembership.tenantId &&
            m.membershipId != membershipId &&
            m.role == NexRole.TENANT_OWNER &&
            m.isUsableAt(nowEpochMs)
        }
      if (otherActiveOwners == 0) {
        return Result.failure(
          IllegalStateException("Tidak dapat menangguhkan/mencabut pemilik utama terakhir tenant."),
        )
      }
    }

    val updatedMembership =
      targetMembership.copy(
        lifecycleState = newState,
        permissionEpoch = targetMembership.permissionEpoch + 1,
      )
    val revokedSessions =
      state.sessions.mapValues { (_, s) ->
        if (s.authUserId == targetMembership.authUserId &&
          s.activeTenantId == targetMembership.tenantId &&
          s.revokedAtEpochMs == null
        ) {
          s.copy(revokedAtEpochMs = nowEpochMs, revokeReason = reason)
        } else {
          s
        }
      }
    val eventType =
      if (newState == MembershipLifecycleState.SUSPENDED) {
        AuthAuditEventType.MEMBERSHIP_SUSPENDED
      } else {
        AuthAuditEventType.MEMBERSHIP_REVOKED
      }
    val next =
      appendAudit(
        state.copy(
          memberships = state.memberships + (membershipId to updatedMembership),
          sessions = revokedSessions,
        ),
        tenantId = targetMembership.tenantId,
        actorUserId = actorSession.authUserId,
        targetUserId = targetMembership.authUserId,
        surface = actorSession.surface,
        eventType = eventType,
        outcome = "SUCCESS",
        summary = "Keanggotaan ${targetMembership.role.displayName} diubah ke ${newState.label}: $reason",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(next)
  }

  /**
   * Honest MFA readiness evaluator.
   * Never fakes OTP codes or passes MFA when live Supabase Auth TOTP factor enrollment is unconfigured.
   */
  fun evaluateMfaStatusForUser(
    state: UnifiedIamDirectoryState,
    userId: String,
    role: NexRole,
  ): Pair<MfaConfigStatus, Boolean> {
    val required = IamPermissionCatalog.requiresMfaInProduction(role)
    val status =
      if (!state.totpProviderConfigured) {
        MfaConfigStatus.NOT_CONFIGURED
      } else {
        state.mfaByUser[userId] ?: MfaConfigStatus.ENROLLMENT_PENDING
      }
    return status to required
  }

  fun enrollTotpFactorWhenProviderReady(
    state: UnifiedIamDirectoryState,
    userId: String,
    nowEpochMs: Long,
  ): Result<UnifiedIamDirectoryState> {
    if (!state.totpProviderConfigured) {
      return Result.failure(
        IllegalStateException(
          "NOT_CONFIGURED: Layanan TOTP MFA Supabase Auth belum dikonfigurasi pada proyek live.",
        ),
      )
    }
    val next =
      appendAudit(
        state.copy(mfaByUser = state.mfaByUser + (userId to MfaConfigStatus.VERIFIED)),
        tenantId = null,
        actorUserId = userId,
        targetUserId = userId,
        surface = AuthClientSurface.ANDROID,
        eventType = AuthAuditEventType.MFA_UPDATED,
        outcome = "SUCCESS",
        summary = "Faktor TOTP MFA terverifikasi.",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(next)
  }

  /**
   * Phase 01B — Company Registration intake (does NOT auto-activate tenant!).
   * Enforces duplicate detection, strict validation, and server policy `autoProvisionEnabled`.
   */
  fun submitCompanyRegistrationRequest(
    state: UnifiedIamDirectoryState,
    request: CompanyRegistrationRequestDto,
    clientRequestedRole: NexRole? = null,
    nowEpochMs: Long,
  ): Result<Pair<UnifiedIamDirectoryState, CompanyOwnerRegistrationApplication>> {
    if (clientRequestedRole != null) {
      return Result.failure(
        SecurityException("Penetapan role dari klien ditolak: peran hanya ditentukan oleh server."),
      )
    }
    request.validate().onFailure { return Result.failure(it) }
    val cleanEmail = request.businessEmail.trim().lowercase()
    val cleanLegal = request.legalName.trim()
    if (state.ownerApplications.values.any {
        it.legalCompanyName.equals(cleanLegal, ignoreCase = true) || it.ownerEmail == cleanEmail
      } ||
      state.tenants.values.any { it.companyName.equals(request.displayName.trim(), ignoreCase = true) }
    ) {
      return Result.failure(IllegalStateException("Nama perusahaan atau email bisnis sudah terdaftar sebelumnya."))
    }

    val appId = "reg-${UnifiedIamCrypto.generateCryptographicTokenHex(6)}"
    val approvalStatus =
      if (state.autoProvisionEnabled) CompanyRegistrationApprovalStatus.AUTO_APPROVED
      else CompanyRegistrationApprovalStatus.PENDING_APPROVAL
    val app =
      CompanyOwnerRegistrationApplication(
        applicationId = appId,
        legalCompanyName = cleanLegal,
        displayCompanyName = request.displayName.trim(),
        ownerEmail = cleanEmail,
        ownerFullName = request.contactName.trim(),
        authUserId = "pending-$appId",
        status = CompanyRegistrationLifecycleStatus.VERIFICATION_PENDING,
        createdAtEpochMs = nowEpochMs,
        phone = request.phone.trim(),
        industry = request.industry.trim(),
        address = request.address.trim(),
        contactTitle = request.contactTitle.trim(),
        approvalStatus = approvalStatus,
        autoProvisionAllowed = state.autoProvisionEnabled,
      )
    val next =
      appendAudit(
        state.copy(ownerApplications = state.ownerApplications + (appId to app)),
        tenantId = null,
        actorUserId = null,
        targetUserId = null,
        surface = AuthClientSurface.ANDROID,
        eventType = AuthAuditEventType.OWNER_REGISTERED,
        outcome = "SUCCESS",
        summary = "Pendaftaran perusahaan ${app.displayCompanyName} diterima dengan status ${approvalStatus.wireName}.",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(next to app)
  }

  /**
   * Phase 01B — Server-authorized provisioning transaction.
   * Requires a valid WEB_PLATFORM_SUPER_ADMIN session OR explicit server auto-provision policy.
   * Atomically creates tenant (`ACTIVATION_PENDING`), `PENDING_ACCEPTANCE` non-employee TENANT_OWNER,
   * and single-use SHA-256 activation invitation.
   */
  fun approveAndProvisionCompany(
    state: UnifiedIamDirectoryState,
    applicationId: String,
    tenantId: String,
    approverSession: UnifiedAuthSession?,
    nowEpochMs: Long,
  ): Result<InvitationIssuedOutcome> {
    val app = state.ownerApplications[applicationId]
      ?: return Result.failure(IllegalArgumentException("Pendaftaran perusahaan tidak ditemukan."))
    if (app.approvalStatus == CompanyRegistrationApprovalStatus.PROVISIONED ||
      app.approvalStatus == CompanyRegistrationApprovalStatus.ACTIVATED
    ) {
      return Result.failure(IllegalStateException("Pendaftaran sudah diprovisioning (idempoten)."))
    }
    val authorizedBySuperAdmin =
      approverSession != null &&
        approverSession.isValidAt(nowEpochMs) &&
        approverSession.surface == AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN
    if (!authorizedBySuperAdmin && !app.autoProvisionAllowed) {
      return Result.failure(
        SecurityException("Hanya Platform Super Admin (Web) atau kebijakan auto-provision server yang dapat mengaktifkan tenant."),
      )
    }
    if (state.tenants.containsKey(tenantId)) {
      return Result.failure(IllegalStateException("ID tenant sudah digunakan."))
    }

    val tenant =
      TenantWorkspaceRecord(
        tenantId = tenantId,
        companyName = app.displayCompanyName,
        status = "ACTIVATION_PENDING",
      )
    val rawToken = UnifiedIamCrypto.generateCryptographicTokenHex(32)
    val tokenHash = UnifiedIamCrypto.sha256Hex(rawToken)
    val inviteId = "inv-owner-${UnifiedIamCrypto.generateCryptographicTokenHex(6)}"
    val invitation =
      SecureInvitationRecord(
        invitationId = inviteId,
        tenantId = tenantId,
        tenantName = tenant.companyName,
        email = app.ownerEmail,
        fullName = app.ownerFullName,
        role = NexRole.TENANT_OWNER,
        purpose = InvitationPurpose.OWNER_TRANSFER,
        scopeLevel = IamScopeLevel.TENANT,
        linkedEmployeeId = null, // Non-employee by default
        tokenHashSha256 = tokenHash,
        status = InvitationLifecycleStatus.PENDING,
        expiresAtEpochMs = nowEpochMs + 72 * 3_600_000L,
        createdByUserId = approverSession?.authUserId ?: "system-policy",
        createdAtEpochMs = nowEpochMs,
      )
    val updatedApp =
      app.copy(
        provisionedTenantId = tenantId,
        ownerInvitationId = inviteId,
        approvalStatus = CompanyRegistrationApprovalStatus.PROVISIONED,
        approvedByUserId = approverSession?.authUserId ?: "system-policy",
        approvedAtEpochMs = nowEpochMs,
      )
    val next =
      appendAudit(
        state.copy(
          tenants = state.tenants + (tenantId to tenant),
          invitations = state.invitations + (inviteId to invitation),
          ownerApplications = state.ownerApplications + (applicationId to updatedApp),
        ),
        tenantId = tenantId,
        actorUserId = approverSession?.authUserId,
        targetUserId = null,
        surface = approverSession?.surface ?: AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN,
        eventType = AuthAuditEventType.TENANT_PROVISIONED,
        outcome = "SUCCESS",
        summary = "Tenant ${tenant.companyName} diprovisioning (ACTIVATION_PENDING) & undangan aktivasi pemilik diterbitkan.",
        nowEpochMs = nowEpochMs,
      )
    val readiness = if (next.smtpConfigured) EmailDeliveryReadiness.LIVE_READY else EmailDeliveryReadiness.NOT_READY
    return Result.success(InvitationIssuedOutcome(next, invitation, rawToken, readiness))
  }

  /**
   * Phase 01B — Single-use owner account activation + profile completion + TRIAL transition.
   * Explicitly preserves `linkedEmployeeId = null` (Tenant Owner is NOT auto-created as employee).
   */
  fun activateOwnerAccount(
    state: UnifiedIamDirectoryState,
    request: OwnerActivationRequest,
    nowEpochMs: Long,
  ): Result<Pair<UnifiedIamDirectoryState, OwnerActivationResult>> {
    validatePasswordPolicy(request.newPassword).onFailure { return Result.failure(it) }
    val digest = UnifiedIamCrypto.sha256Hex(request.rawToken.trim())
    val cleanEmail = request.ownerEmail.trim().lowercase()
    val inv =
      state.invitations.values.firstOrNull { it.tokenHashSha256 == digest }
        ?: return Result.failure(SecurityException("Token aktivasi pemilik tidak valid."))
    if (inv.role != NexRole.TENANT_OWNER) {
      return Result.failure(SecurityException("Token bukan undangan aktivasi pemilik perusahaan."))
    }
    if (inv.status == InvitationLifecycleStatus.ACCEPTED) {
      return Result.failure(SecurityException("Token aktivasi sudah pernah digunakan (single-use)."))
    }
    if (inv.status == InvitationLifecycleStatus.REVOKED) {
      return Result.failure(SecurityException("Undangan aktivasi telah dicabut."))
    }
    if (inv.expiresAtEpochMs <= nowEpochMs || inv.status == InvitationLifecycleStatus.EXPIRED) {
      return Result.failure(IllegalStateException("Token aktivasi sudah kedaluwarsa."))
    }
    if (inv.email != cleanEmail) {
      return Result.failure(SecurityException("Email tidak cocok dengan undangan aktivasi pemilik."))
    }
    val tenant = state.tenants[inv.tenantId]
      ?: return Result.failure(IllegalStateException("Tenant belum diprovisioning."))

    val existingAcc = state.accounts.values.firstOrNull { it.normalizedEmail == cleanEmail }
    if (existingAcc?.isPlatformSuperAdmin == true) {
      return Result.failure(SecurityException("Platform Super Admin tidak dapat menjadi Tenant Owner."))
    }
    val (salt, pwDigest) = UnifiedIamCrypto.hashPasswordWithSalt(request.newPassword)
    val userId = existingAcc?.authUserId ?: "auth-owner-${UnifiedIamCrypto.generateCryptographicTokenHex(6)}"
    val account =
      AuthIdentityAccount(
        authUserId = userId,
        email = cleanEmail,
        fullName = request.fullName.trim().ifBlank { inv.fullName },
        state = AuthIdentityState.ACTIVE,
        emailVerified = true,
        passwordSaltHex = salt,
        passwordDigestHex = pwDigest,
        createdAtEpochMs = existingAcc?.createdAtEpochMs ?: nowEpochMs,
        updatedAtEpochMs = nowEpochMs,
      )
    val activeTenant = tenant.copy(status = "TRIAL")
    val membershipId = "mem-owner-${tenant.tenantId}-$userId"
    val ownerMembership =
      TenantMembershipRecord(
        membershipId = membershipId,
        tenantId = tenant.tenantId,
        tenantName = tenant.companyName,
        tenantStatus = activeTenant.status,
        authUserId = userId,
        role = NexRole.TENANT_OWNER,
        scopeLevel = IamScopeLevel.TENANT,
        linkedEmployeeId = null, // Explicitly NOT auto-created as employee
        lifecycleState = MembershipLifecycleState.ACTIVE,
        profileCompletedAtEpochMs = nowEpochMs,
      )
    val acceptedInv =
      inv.copy(
        status = InvitationLifecycleStatus.ACCEPTED,
        acceptedByUserId = userId,
        acceptedAtEpochMs = nowEpochMs,
      )
    val updatedApps =
      state.ownerApplications.mapValues { (_, app) ->
        if (app.provisionedTenantId == tenant.tenantId) {
          app.copy(
            authUserId = userId,
            assignedOwnerMembershipId = membershipId,
            status = CompanyRegistrationLifecycleStatus.PROVISIONED,
            approvalStatus = CompanyRegistrationApprovalStatus.ACTIVATED,
          )
        } else {
          app
        }
      }
    val next =
      appendAudit(
        state.copy(
          accounts = state.accounts + (userId to account),
          tenants = state.tenants + (tenant.tenantId to activeTenant),
          memberships = state.memberships + (membershipId to ownerMembership),
          invitations = state.invitations + (inv.invitationId to acceptedInv),
          ownerApplications = updatedApps,
        ),
        tenantId = tenant.tenantId,
        actorUserId = userId,
        targetUserId = userId,
        surface = AuthClientSurface.ANDROID,
        eventType = AuthAuditEventType.INVITATION_ACCEPTED,
        outcome = "SUCCESS",
        summary = "Pemilik perusahaan ${account.fullName} aktif pada ${tenant.companyName} (status tenant TRIAL, non-karyawan).",
        nowEpochMs = nowEpochMs,
      )
    return Result.success(
      next to
        OwnerActivationResult(
          tenantId = tenant.tenantId,
          tenantName = tenant.companyName,
          membershipId = membershipId,
          authUserId = userId,
          role = NexRole.TENANT_OWNER,
          linkedEmployeeId = null,
          tenantStatus = activeTenant.status,
        ),
    )
  }

  /**
   * Phase 01B — Canonical 13 dot-permission evaluator across tenant roles, expiration & isolation.
   */
  fun evaluatePermissionCode(
    session: UnifiedAuthSession,
    targetTenantId: String,
    permissionCode: String,
    nowEpochMs: Long,
    targetEmployeeId: String? = null,
  ): ServerPermissionCheckResult {
    if (!session.isValidAt(nowEpochMs)) {
      return ServerPermissionCheckResult(false, permissionCode, targetTenantId, null, "Sesi berakhir atau dicabut.")
    }
    if (session.surface == AuthClientSurface.ANDROID &&
      session.activeMembership?.role == NexRole.PLATFORM_SUPER_ADMIN
    ) {
      return ServerPermissionCheckResult(false, permissionCode, targetTenantId, null, "Platform Super Admin diblokir di Android.")
    }
    val membership = session.activeMembership
      ?: return ServerPermissionCheckResult(false, permissionCode, targetTenantId, null, "Tidak ada keanggotaan tenant aktif.")
    if (membership.tenantId != targetTenantId) {
      return ServerPermissionCheckResult(false, permissionCode, targetTenantId, null, "Akses lintas-tenant ditolak.")
    }
    if (membership.isExpiredAt(nowEpochMs)) {
      return ServerPermissionCheckResult(false, permissionCode, targetTenantId, null, "Keanggotaan tenant telah kedaluwarsa.")
    }
    if (!membership.isUsableAt(nowEpochMs)) {
      return ServerPermissionCheckResult(false, permissionCode, targetTenantId, null, "Keanggotaan atau tenant tidak aktif.")
    }
    val allowedCodes = Phase01BPermissionCodes.codesForRole(membership.role)
    if (permissionCode !in allowedCodes) {
      return ServerPermissionCheckResult(
        false,
        permissionCode,
        targetTenantId,
        membership.scopeLevel.name,
        "Peran ${membership.role.displayName} tidak memiliki izin $permissionCode.",
      )
    }
    if (permissionCode in setOf(Phase01BPermissionCodes.EMPLOYEE_READ_SELF, Phase01BPermissionCodes.ATTENDANCE_READ_SELF) &&
      targetEmployeeId != null &&
      membership.role == NexRole.EMPLOYEE &&
      membership.linkedEmployeeId != targetEmployeeId
    ) {
      return ServerPermissionCheckResult(
        false,
        permissionCode,
        targetTenantId,
        membership.scopeLevel.name,
        "Karyawan hanya dapat membaca datanya sendiri.",
      )
    }
    return ServerPermissionCheckResult(true, permissionCode, targetTenantId, membership.scopeLevel.name, "Diizinkan.")
  }

  /**
   * Resolves the exact 12-state AuthenticationState for a given directory & session.
   */
  fun resolveAuthenticationState(
    directory: UnifiedIamDirectoryState,
    session: UnifiedAuthSession?,
    nowEpochMs: Long,
  ): AuthenticationState {
    if (session == null) return AuthenticationState.Unauthenticated()
    if (session.revokedAtEpochMs != null) {
      return AuthenticationState.SessionExpired(session.revokeReason ?: "Sesi telah dicabut.")
    }
    if (!session.isValidAt(nowEpochMs)) {
      return AuthenticationState.SessionExpired("Masa berlaku sesi telah berakhir.")
    }
    val account = directory.accounts[session.authUserId]
    if (account != null) {
      if (!account.emailVerified || account.state == AuthIdentityState.PENDING_VERIFICATION) {
        return AuthenticationState.EmailVerificationRequired(
          email = account.email,
          smtpReadiness = if (directory.smtpConfigured) EmailDeliveryReadiness.LIVE_READY else EmailDeliveryReadiness.NOT_READY,
          message = "Verifikasi email diperlukan sebelum mengakses workspace perusahaan.",
        )
      }
      if (account.state == AuthIdentityState.SUSPENDED || account.state == AuthIdentityState.DISABLED) {
        return AuthenticationState.AccountSuspended("Akun ditangguhkan atau dinonaktifkan oleh administrator.")
      }
    }
    val active = session.activeMembership
    if (active != null) {
      val latest = directory.memberships[active.membershipId]
      if (latest == null || latest.lifecycleState == MembershipLifecycleState.REVOKED) {
        return AuthenticationState.MembershipRevoked(active.tenantName, "Keanggotaan Anda telah dicabut.")
      }
      if (latest.lifecycleState == MembershipLifecycleState.SUSPENDED || latest.isExpiredAt(nowEpochMs)) {
        return AuthenticationState.AccountSuspended("Keanggotaan pada ${active.tenantName} ditangguhkan atau kedaluwarsa.")
      }
      return AuthenticationState.Authenticated(session)
    }
    val usable = directory.memberships.values.filter { it.authUserId == session.authUserId && it.isUsableAt(nowEpochMs) }
    return when {
      usable.isEmpty() -> AuthenticationState.InvitationRequired(session.email, "Belum ada keanggotaan tenant aktif.")
      usable.size > 1 -> AuthenticationState.TenantSelectionRequired(session, usable)
      else -> AuthenticationState.Authenticated(session)
    }
  }

  fun inspectInvitationByToken(
    directory: UnifiedIamDirectoryState,
    rawToken: String,
    nowEpochMs: Long,
  ): Result<InvitationPreviewModel> {
    val cleanToken = rawToken.trim()
    if (cleanToken.isBlank()) {
      return Result.failure(IllegalArgumentException("Masukkan token undangan terlebih dahulu."))
    }
    val digest = UnifiedIamCrypto.sha256Hex(cleanToken)
    val inv =
      directory.invitations.values.firstOrNull { it.tokenHashSha256 == digest }
        ?: return Result.failure(SecurityException("Token undangan tidak ditemukan atau tidak valid."))

    val effectiveStatus =
      when {
        inv.status == InvitationLifecycleStatus.PENDING && inv.expiresAtEpochMs <= nowEpochMs ->
          InvitationLifecycleStatus.EXPIRED
        else -> inv.status
      }
    val errorMsg =
      when (effectiveStatus) {
        InvitationLifecycleStatus.EXPIRED ->
          "Token undangan telah kedaluwarsa. Hubungi HR Admin untuk kirim ulang."
        InvitationLifecycleStatus.REVOKED ->
          inv.revokeReason?.let { "Undangan telah dibatalkan: $it" }
            ?: "Undangan telah dibatalkan oleh administrator perusahaan."
        InvitationLifecycleStatus.DECLINED ->
          "Undangan ini sudah Anda tolak."
        else -> null
      }
    val inviterName = directory.accounts[inv.createdByUserId]?.fullName ?: "HR Administrator"
    val initials =
      inv.tenantName
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "NX" }
    val dateFormat = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale("id", "ID"))
    val invitedDateLabel = dateFormat.format(java.util.Date(inv.createdAtEpochMs))

    return Result.success(
      InvitationPreviewModel(
        token = cleanToken,
        tenantId = inv.tenantId,
        companyName = inv.tenantName,
        companyInitials = initials,
        recipientEmail = inv.email,
        recipientName = inv.fullName,
        roleDisplayName = inv.role.displayName,
        invitedDateLabel = invitedDateLabel,
        invitedByName = inviterName,
        invitedByDepartment = "People & HR Operations",
        status = effectiveStatus,
        errorMessage = errorMsg,
      ),
    )
  }

  fun declineInvitationByToken(
    state: UnifiedIamDirectoryState,
    rawToken: String,
    nowEpochMs: Long,
  ): Result<Pair<UnifiedIamDirectoryState, InvitationPreviewModel>> {
    val cleanToken = rawToken.trim()
    val digest = UnifiedIamCrypto.sha256Hex(cleanToken)
    val inv =
      state.invitations.values.firstOrNull { it.tokenHashSha256 == digest }
        ?: return Result.failure(SecurityException("Token undangan tidak valid."))
    if (inv.status != InvitationLifecycleStatus.PENDING || inv.expiresAtEpochMs <= nowEpochMs) {
      return Result.failure(IllegalStateException("Hanya undangan aktif (Menunggu) yang dapat ditolak."))
    }
    val declined = inv.copy(status = InvitationLifecycleStatus.DECLINED)
    val next =
      appendAudit(
        state.copy(invitations = state.invitations + (inv.invitationId to declined)),
        tenantId = inv.tenantId,
        actorUserId = null,
        targetUserId = null,
        surface = AuthClientSurface.ANDROID,
        eventType = AuthAuditEventType.INVITATION_REJECTED,
        outcome = "SUCCESS",
        summary = "Undangan untuk ${inv.email} ditolak oleh penerima.",
        nowEpochMs = nowEpochMs,
      )
    val preview = inspectInvitationByToken(next, cleanToken, nowEpochMs).getOrThrow()
    return Result.success(next to preview)
  }

  fun buildActivationPreviewFromToken(
    directory: UnifiedIamDirectoryState,
    rawToken: String,
    nowEpochMs: Long,
  ): Result<ActivationProfilePreviewModel> {
    val preview = inspectInvitationByToken(directory, rawToken, nowEpochMs).getOrElse {
      return Result.failure(it)
    }
    val initials =
      preview.recipientName
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "NX" }
    val valid = preview.status == InvitationLifecycleStatus.PENDING
    return Result.success(
      ActivationProfilePreviewModel(
        token = preview.token,
        fullName = preview.recipientName,
        initials = initials,
        email = preview.recipientEmail,
        companyName = preview.companyName,
        positionOrRole = preview.roleDisplayName,
        isTokenValid = valid,
        errorMessage = preview.errorMessage,
      ),
    )
  }

  private fun appendAudit(
    state: UnifiedIamDirectoryState,
    tenantId: String?,
    actorUserId: String?,
    targetUserId: String?,
    surface: AuthClientSurface,
    eventType: AuthAuditEventType,
    outcome: String,
    summary: String,
    nowEpochMs: Long,
  ): UnifiedIamDirectoryState {
    val event =
      AuthSecurityAuditEvent(
        id = "aud-${state.auditEvents.size + 1}-${UnifiedIamCrypto.generateCryptographicTokenHex(4)}",
        tenantId = tenantId,
        actorUserId = actorUserId,
        targetUserId = targetUserId,
        surface = surface,
        eventType = eventType,
        outcome = outcome,
        summary = UnifiedIamCrypto.scrubSensitiveTokens(summary),
        timestampEpochMs = nowEpochMs,
      )
    return state.copy(auditEvents = listOf(event) + state.auditEvents)
  }
}

class AuthenticationFailureException(
  message: String,
  val updatedState: UnifiedIamDirectoryState,
) : SecurityException(message)
