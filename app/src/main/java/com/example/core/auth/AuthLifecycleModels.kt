package com.example.core.auth

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole

/**
 * NEXHR PHASE 01B — AUTHENTICATION LIFECYCLE, 12-STATE SEALED MODEL & CANONICAL PERMISSIONS
 *
 * Strictly enforces:
 * - Zero plaintext passwords stored anywhere in DTOs, sessions, or tokens.
 * - Explicit separation between LIVE_SUPABASE, BLOCKED_NOT_CONFIGURED, and TEST_HARNESS modes.
 * - Exact 12-state AuthenticationState representation for Android UI & ViewModel.
 * - Exact 13 canonical Phase 01B dot-permission codes matching PostgreSQL `public.permissions`.
 */

enum class AuthBackendMode(val label: String) {
  LIVE_SUPABASE("Supabase Auth Live (HTTPS)"),
  BLOCKED_NOT_CONFIGURED("BLOCKED — Proyek Supabase Live Belum Dikonfigurasi"),
  TEST_HARNESS("Sandbox Harness Lokal (Pengujian)"),
}

enum class AccountLifecycleStatus(val wireName: String, val label: String) {
  PENDING_INVITATION("PENDING_INVITATION", "Menunggu Undangan"),
  PENDING_VERIFICATION("PENDING_VERIFICATION", "Menunggu Verifikasi Email"),
  ACTIVE("ACTIVE", "Aktif"),
  SUSPENDED("SUSPENDED", "Ditangguhkan"),
  DISABLED("DISABLED", "Dinonaktifkan"),
  REVOKED("REVOKED", "Dicabut"),
  DEACTIVATED("DEACTIVATED", "Dideaktivasi"),
}

enum class CompanyRegistrationApprovalStatus(val wireName: String, val label: String) {
  PENDING_APPROVAL("PENDING_APPROVAL", "Menunggu Persetujuan Platform"),
  AUTO_APPROVED("AUTO_APPROVED", "Disetujui Kebijakan Server"),
  PROVISIONED("PROVISIONED", "Tenant Diprovisioning (Aktivasi Owner Tertunda)"),
  ACTIVATED("ACTIVATED", "Tenant & Pemilik Aktif"),
  REJECTED("REJECTED", "Ditolak"),
}

enum class AuthErrorCategory {
  INVALID_CREDENTIALS,
  EMAIL_NOT_VERIFIED,
  ACCOUNT_SUSPENDED,
  MEMBERSHIP_REVOKED,
  SESSION_EXPIRED,
  RATE_LIMITED,
  PERMISSION_DENIED,
  NETWORK_ERROR,
  BACKEND_NOT_CONFIGURED,
  VALIDATION_ERROR,
  CONFLICT,
  PLATFORM_ADMIN_BLOCKED,
}

class AuthBackendException(
  val category: AuthErrorCategory,
  override val message: String,
  val httpStatus: Int? = null,
  val retryable: Boolean = false,
  override val cause: Throwable? = null,
) : Exception(UnifiedIamCrypto.scrubSensitiveTokens(message), cause)

/**
 * Complete 12-state AuthenticationState for NexHR Phase 01B.
 */
sealed interface AuthenticationState {
  val statusTitle: String

  data object Initializing : AuthenticationState {
    override val statusTitle: String = "Memeriksa Sesi Autentikasi..."
  }

  data class Unauthenticated(val message: String? = null) : AuthenticationState {
    override val statusTitle: String = "Belum Masuk"
  }

  data class Authenticating(val operationLabel: String = "Memverifikasi kredensial...") : AuthenticationState {
    override val statusTitle: String = operationLabel
  }

  data class Authenticated(val session: UnifiedAuthSession) : AuthenticationState {
    override val statusTitle: String = "Terautentikasi (${session.activeMembership?.role?.displayName ?: "Tanpa Tenant"})"
  }

  data class EmailVerificationRequired(
    val email: String,
    val smtpReadiness: EmailDeliveryReadiness,
    val message: String,
  ) : AuthenticationState {
    override val statusTitle: String = "Verifikasi Email Diperlukan"
  }

  data class TenantSelectionRequired(
    val session: UnifiedAuthSession,
    val memberships: List<TenantMembershipRecord>,
  ) : AuthenticationState {
    override val statusTitle: String = "Pilih Perusahaan Aktif"
  }

  data class InvitationRequired(
    val email: String,
    val message: String,
  ) : AuthenticationState {
    override val statusTitle: String = "Undangan Perusahaan Diperlukan"
  }

  data class AccountSuspended(
    val reason: String,
  ) : AuthenticationState {
    override val statusTitle: String = "Akun Ditangguhkan"
  }

  data class MembershipRevoked(
    val tenantName: String?,
    val reason: String,
  ) : AuthenticationState {
    override val statusTitle: String = "Keanggotaan Dicabut"
  }

  data class SessionExpired(
    val reason: String,
  ) : AuthenticationState {
    override val statusTitle: String = "Sesi Berakhir"
  }

  data class NetworkError(
    val message: String,
    val retryable: Boolean = true,
  ) : AuthenticationState {
    override val statusTitle: String = "Gangguan Koneksi Jaringan"
  }

  data class AuthorizationFailed(
    val message: String,
    val category: AuthErrorCategory = AuthErrorCategory.PERMISSION_DENIED,
  ) : AuthenticationState {
    override val statusTitle: String = "Akses Ditolak"
  }
}

@Immutable
data class AuthTokensBundle(
  val accessToken: String,
  val refreshToken: String,
  val tokenType: String = "bearer",
  val expiresAtEpochMs: Long,
  val userId: String,
  val email: String,
) {
  fun isExpiredAt(nowEpochMs: Long, skewMs: Long = 30_000L): Boolean =
    expiresAtEpochMs <= (nowEpochMs + skewMs)

  override fun toString(): String =
    "AuthTokensBundle(userId=$userId, email=$email, expiresAtEpochMs=$expiresAtEpochMs, tokens=[REDACTED])"
}

@Immutable
data class CompanyRegistrationRequestDto(
  val legalName: String,
  val displayName: String,
  val businessEmail: String,
  val phone: String = "",
  val industry: String = "",
  val address: String = "",
  val contactName: String,
  val contactTitle: String = "Direktur / Pemilik",
  val registrationSource: String = "ANDROID_SELF_SERVICE",
) {
  fun validate(): Result<Unit> {
    if (legalName.trim().length < 3) {
      return Result.failure(IllegalArgumentException("Nama legal badan hukum minimal 3 karakter."))
    }
    if (displayName.trim().length < 2) {
      return Result.failure(IllegalArgumentException("Nama tampilan perusahaan minimal 2 karakter."))
    }
    if (contactName.trim().length < 2) {
      return Result.failure(IllegalArgumentException("Nama penanggung jawab wajib diisi."))
    }
    val emailClean = businessEmail.trim().lowercase()
    if (!Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(emailClean)) {
      return Result.failure(IllegalArgumentException("Format email bisnis tidak valid."))
    }
    val phoneDigits = phone.filter { it.isDigit() }
    if (phone.isNotBlank() && phoneDigits.length < 8) {
      return Result.failure(IllegalArgumentException("Nomor telepon bisnis minimal 8 digit angka."))
    }
    return Result.success(Unit)
  }
}

@Immutable
data class CompanyRegistrationResult(
  val registrationId: String,
  val legalName: String,
  val displayName: String,
  val businessEmail: String,
  val approvalStatus: CompanyRegistrationApprovalStatus,
  val message: String,
  val autoProvisionAllowed: Boolean = false,
  val provisionedTenantId: String? = null,
)

@Immutable
data class OwnerActivationRequest(
  val rawToken: String,
  val ownerEmail: String,
  val fullName: String,
  val phone: String = "",
  val newPassword: String,
)

@Immutable
data class OwnerActivationResult(
  val tenantId: String,
  val tenantName: String,
  val membershipId: String,
  val authUserId: String,
  val role: NexRole,
  val linkedEmployeeId: String?,
  val tenantStatus: String,
)

@Immutable
data class MembershipStatusUpdateResult(
  val membershipId: String,
  val newStatus: AccountLifecycleStatus,
  val permissionEpoch: Int,
  val revokedSessionsCount: Int,
)

@Immutable
data class ServerPermissionCheckResult(
  val allowed: Boolean,
  val permissionCode: String,
  val tenantId: String?,
  val scopeLevel: String?,
  val reason: String,
)

@Immutable
data class AuthReadinessSnapshot(
  val mode: AuthBackendMode,
  val supabaseConfigured: Boolean,
  val smtpConfigured: Boolean,
  val totpMfaConfigured: Boolean,
  val autoProvisionEnabled: Boolean,
  val detail: String,
)

/**
 * Exact 13 canonical Phase 01B dot-permission codes matching PostgreSQL `public.permissions`.
 * Note: Android never grants `PLATFORM_SUPER_ADMIN` permissions.
 */
object Phase01BPermissionCodes {
  const val EMPLOYEE_READ_SELF = "employee.read.self"
  const val EMPLOYEE_READ_TEAM = "employee.read.team"
  const val EMPLOYEE_CREATE = "employee.create"
  const val EMPLOYEE_UPDATE = "employee.update"
  const val EMPLOYEE_INVITE = "employee.invite"
  const val ORGANIZATION_MANAGE = "organization.manage"
  const val ATTENDANCE_READ_SELF = "attendance.read.self"
  const val ATTENDANCE_READ_TEAM = "attendance.read.team"
  const val LEAVE_APPROVE = "leave.approve"
  const val PAYROLL_READ = "payroll.read"
  const val PAYROLL_MANAGE = "payroll.manage"
  const val TENANT_MANAGE = "tenant.manage"
  const val TENANT_MEMBERS_MANAGE = "tenant.members.manage"

  val ALL_CANONICAL_CODES: List<String> = listOf(
    EMPLOYEE_READ_SELF,
    EMPLOYEE_READ_TEAM,
    EMPLOYEE_CREATE,
    EMPLOYEE_UPDATE,
    EMPLOYEE_INVITE,
    ORGANIZATION_MANAGE,
    ATTENDANCE_READ_SELF,
    ATTENDANCE_READ_TEAM,
    LEAVE_APPROVE,
    PAYROLL_READ,
    PAYROLL_MANAGE,
    TENANT_MANAGE,
    TENANT_MEMBERS_MANAGE,
  )

  fun codesForRole(role: NexRole): Set<String> =
    when (role) {
      NexRole.PLATFORM_SUPER_ADMIN -> emptySet() // Strictly Web-Only; never assigned on Android tenant surface
      NexRole.TENANT_OWNER -> setOf(
        EMPLOYEE_READ_SELF,
        EMPLOYEE_READ_TEAM,
        EMPLOYEE_CREATE,
        EMPLOYEE_UPDATE,
        EMPLOYEE_INVITE,
        ORGANIZATION_MANAGE,
        ATTENDANCE_READ_SELF,
        ATTENDANCE_READ_TEAM,
        LEAVE_APPROVE,
        PAYROLL_READ,
        TENANT_MANAGE,
        TENANT_MEMBERS_MANAGE,
      )
      NexRole.TENANT_ADMIN -> setOf(
        EMPLOYEE_READ_SELF,
        EMPLOYEE_READ_TEAM,
        EMPLOYEE_INVITE,
        ORGANIZATION_MANAGE,
        ATTENDANCE_READ_SELF,
        ATTENDANCE_READ_TEAM,
        TENANT_MANAGE,
        TENANT_MEMBERS_MANAGE,
      )
      NexRole.HR_ADMIN, NexRole.HR_MANAGER -> setOf(
        EMPLOYEE_READ_SELF,
        EMPLOYEE_READ_TEAM,
        EMPLOYEE_CREATE,
        EMPLOYEE_UPDATE,
        EMPLOYEE_INVITE,
        ORGANIZATION_MANAGE,
        ATTENDANCE_READ_SELF,
        ATTENDANCE_READ_TEAM,
        LEAVE_APPROVE,
      )
      NexRole.PAYROLL_ADMIN, NexRole.FINANCE -> setOf(
        EMPLOYEE_READ_SELF,
        EMPLOYEE_READ_TEAM,
        ATTENDANCE_READ_SELF,
        ATTENDANCE_READ_TEAM,
        PAYROLL_READ,
        PAYROLL_MANAGE,
      )
      NexRole.BRANCH_MANAGER, NexRole.DEPARTMENT_MANAGER -> setOf(
        EMPLOYEE_READ_SELF,
        EMPLOYEE_READ_TEAM,
        ATTENDANCE_READ_SELF,
        ATTENDANCE_READ_TEAM,
        LEAVE_APPROVE,
      )
      NexRole.SUPERVISOR -> setOf(
        EMPLOYEE_READ_SELF,
        EMPLOYEE_READ_TEAM,
        ATTENDANCE_READ_SELF,
        ATTENDANCE_READ_TEAM,
        LEAVE_APPROVE,
      )
      NexRole.EMPLOYEE -> setOf(
        EMPLOYEE_READ_SELF,
        ATTENDANCE_READ_SELF,
      )
    }

  fun toResourceActionScope(code: String): Pair<IamModuleResource, IamPermissionAction>? =
    when (code) {
      EMPLOYEE_READ_SELF, EMPLOYEE_READ_TEAM -> IamModuleResource.EMPLOYEE_PROFILE to IamPermissionAction.VIEW
      EMPLOYEE_CREATE -> IamModuleResource.EMPLOYEE_PROFILE to IamPermissionAction.CREATE
      EMPLOYEE_UPDATE -> IamModuleResource.EMPLOYEE_PROFILE to IamPermissionAction.UPDATE
      EMPLOYEE_INVITE -> IamModuleResource.INVITATIONS to IamPermissionAction.CREATE
      ORGANIZATION_MANAGE -> IamModuleResource.ORGANIZATION to IamPermissionAction.MANAGE
      ATTENDANCE_READ_SELF, ATTENDANCE_READ_TEAM -> IamModuleResource.ATTENDANCE to IamPermissionAction.VIEW
      LEAVE_APPROVE -> IamModuleResource.LEAVE to IamPermissionAction.APPROVE
      PAYROLL_READ -> IamModuleResource.PAYROLL to IamPermissionAction.VIEW
      PAYROLL_MANAGE -> IamModuleResource.PAYROLL to IamPermissionAction.MANAGE
      TENANT_MANAGE -> IamModuleResource.TENANT_SETTINGS to IamPermissionAction.MANAGE
      TENANT_MEMBERS_MANAGE -> IamModuleResource.ROLES_PERMISSIONS to IamPermissionAction.MANAGE
      else -> null
    }
}
