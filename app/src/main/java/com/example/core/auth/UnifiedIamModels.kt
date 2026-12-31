package com.example.core.auth

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole

/**
 * NEXHR PHASE 01A — UNIFIED AUTHENTICATION, IDENTITY & ACCESS MODELS
 *
 * Strict architectural separation:
 * 1. Authentication Identity: AuthIdentityAccount (Supabase Auth user_id + credential lifecycle)
 * 2. Platform Identity: PlatformIdentityBoundary (Web-Only Platform Super Admin)
 * 3. Tenant Membership: TenantMembershipRecord (user_id <-> tenant_id + application role + scope)
 * 4. Employee Identity: linked employeeId only when membership corresponds to an employee record
 */

enum class AuthClientSurface(val wireName: String, val label: String) {
  ANDROID("ANDROID", "Aplikasi Android Tenant"),
  WEB_TENANT("WEB_TENANT", "Portal Web Tenant"),
  WEB_PLATFORM_SUPER_ADMIN("WEB_SUPER_ADMIN", "Portal Web Platform Super Admin"),
}

enum class AuthIdentityState(val label: String) {
  PENDING_VERIFICATION("Menunggu Verifikasi Email"),
  ACTIVE("Aktif"),
  RECOVERY_REQUIRED("Pemulihan Diperlukan"),
  DISABLED("Dinonaktifkan"),
  SUSPENDED("Ditangguhkan"),
}

enum class MembershipLifecycleState(val label: String) {
  INVITED("Diundang"),
  PENDING_ACCEPTANCE("Menunggu Aktivasi"),
  ACTIVE("Aktif"),
  SUSPENDED("Ditangguhkan"),
  REVOKED("Dicabut"),
}

enum class IamScopeLevel(val rank: Int, val label: String) {
  OWN_RECORDS(1, "Data Pribadi"),
  ASSIGNED_EMPLOYEES(2, "Karyawan Ditugaskan"),
  TEAM(3, "Tim Langsung"),
  DEPARTMENT(4, "Departemen"),
  BRANCH(5, "Cabang"),
  TENANT(6, "Seluruh Perusahaan"),
  PLATFORM(7, "Platform (Web Only)"),
}

enum class IamPermissionAction(val code: String) {
  VIEW("VIEW"),
  CREATE("CREATE"),
  UPDATE("UPDATE"),
  DELETE("DELETE"),
  APPROVE("APPROVE"),
  EXPORT("EXPORT"),
  MANAGE("MANAGE"),
}

enum class IamModuleResource(val code: String, val label: String) {
  DASHBOARD("dashboard", "Dasbor"),
  EMPLOYEE_DIRECTORY("employee_directory", "Direktori Karyawan"),
  EMPLOYEE_PROFILE("employee_profile", "Profil Karyawan"),
  ORGANIZATION("organization", "Struktur Organisasi"),
  ATTENDANCE("attendance", "Kehadiran & Shift"),
  LEAVE("leave", "Cuti & Izin"),
  PAYROLL("payroll", "Penggajian & Slip"),
  FINANCE_REPORTS("finance_reports", "Laporan Keuangan SDM"),
  ROLES_PERMISSIONS("roles_permissions", "Peran & Hak Akses"),
  INVITATIONS("invitations", "Undangan & Akun"),
  TENANT_SETTINGS("tenant_settings", "Kebijakan & Pengaturan Tenant"),
  SECURITY_AUDIT("security_audit", "Keamanan & Log Audit"),
  PLATFORM_OPERATIONS("platform_operations", "Operasional Platform (Web Only)"),
}

@Immutable
data class IamPermissionRule(
  val resource: IamModuleResource,
  val action: IamPermissionAction,
  val maxScope: IamScopeLevel,
) {
  val code: String get() = "${resource.code}.${action.code.lowercase()}"
}

enum class InvitationPurpose(val wireName: String, val label: String) {
  EMPLOYEE_JOIN("EMPLOYEE_JOIN", "Gabung Karyawan"),
  TENANT_ADMIN_JOIN("TENANT_ADMIN_JOIN", "Admin Tenant"),
  OWNER_TRANSFER("OWNER_TRANSFER", "Transfer Pemilik"),
}

enum class InvitationLifecycleStatus(val label: String) {
  PENDING("Menunggu Diterima"),
  ACCEPTED("Sudah Diterima"),
  EXPIRED("Kedaluwarsa"),
  REVOKED("Dicabut"),
  DECLINED("Ditolak"),
}

enum class CompanyRegistrationLifecycleStatus(val label: String) {
  DRAFT("Draf"),
  VERIFICATION_PENDING("Menunggu Verifikasi Email"),
  PROVISIONED("Tenant & Pemilik Aktif"),
  REJECTED("Ditolak"),
}

enum class MfaConfigStatus(val label: String) {
  NOT_CONFIGURED("Belum Dikonfigurasi (Live Supabase TOTP Belum Aktif)"),
  ENROLLMENT_PENDING("Menunggu Pemindaian TOTP"),
  VERIFIED("TOTP Terverifikasi"),
  DISABLED("Nonaktif"),
}

enum class EmailDeliveryReadiness(val label: String) {
  NOT_READY("NOT READY — Gateway SMTP Belum Dikonfigurasi"),
  SANDBOX_ONLY("Sandbox Uji Lokal"),
  LIVE_READY("Siap Kirim Produksi"),
}

enum class AuthEmailTemplateCode(val wireName: String, val title: String, val subject: String) {
  ACCOUNT_VERIFICATION(
    "ACCOUNT_VERIFICATION",
    "Verifikasi Akun",
    "Verifikasi Akun NexHR Anda",
  ),
  EMPLOYEE_INVITATION(
    "EMPLOYEE_INVITATION",
    "Undangan Karyawan",
    "Undangan Bergabung ke Workspace Perusahaan di NexHR",
  ),
  COMPANY_OWNER_ACTIVATION(
    "COMPANY_OWNER_ACTIVATION",
    "Aktivasi Pemilik Perusahaan",
    "Aktivasi Akun Pemilik Perusahaan NexHR",
  ),
  PASSWORD_RECOVERY(
    "PASSWORD_RECOVERY",
    "Pemulihan Kata Sandi",
    "Atur Ulang Kata Sandi Akun NexHR",
  ),
  SECURITY_NOTIFICATION(
    "SECURITY_NOTIFICATION",
    "Notifikasi Keamanan",
    "Pemberitahuan Keamanan Akun NexHR",
  ),
  NEW_DEVICE_LOGIN_ALERT(
    "NEW_DEVICE_LOGIN_ALERT",
    "Peringatan Login Perangkat Baru",
    "Aktivitas Login Perangkat Baru Terdeteksi",
  ),
}

enum class AuthAuditEventType {
  LOGIN_SUCCESS,
  LOGIN_FAILED,
  LOGOUT,
  LOGOUT_ALL,
  PASSWORD_CHANGED,
  PASSWORD_RECOVERY_REQUESTED,
  PASSWORD_RECOVERY_COMPLETED,
  EMAIL_VERIFIED,
  OWNER_REGISTERED,
  TENANT_PROVISIONED,
  INVITATION_CREATED,
  INVITATION_ACCEPTED,
  INVITATION_REVOKED,
  INVITATION_REJECTED,
  ROLE_ASSIGNED,
  ROLE_CHANGED,
  TENANT_SWITCHED,
  MEMBERSHIP_SUSPENDED,
  MEMBERSHIP_REVOKED,
  SESSION_REVOKED,
  MFA_UPDATED,
  PLATFORM_ADMIN_BOUNDARY_BLOCKED,
}

@Immutable
data class AuthIdentityAccount(
  val authUserId: String,
  val email: String,
  val fullName: String,
  val state: AuthIdentityState,
  val emailVerified: Boolean,
  val failedLoginCount: Int = 0,
  val lockedUntilEpochMs: Long? = null,
  val passwordSaltHex: String,
  val passwordDigestHex: String,
  val passwordVersion: Int = 1,
  val isPlatformSuperAdmin: Boolean = false,
  val createdAtEpochMs: Long,
  val updatedAtEpochMs: Long,
) {
  val normalizedEmail: String get() = email.trim().lowercase()
}

@Immutable
data class PlatformIdentityBoundary(
  val userId: String,
  val platformRole: NexRole = NexRole.PLATFORM_SUPER_ADMIN,
  val allowedSurface: AuthClientSurface = AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN,
  val mfaRequired: Boolean = true,
  val mfaStatus: MfaConfigStatus = MfaConfigStatus.NOT_CONFIGURED,
  val isActive: Boolean = true,
)

@Immutable
data class TenantWorkspaceRecord(
  val tenantId: String,
  val companyName: String,
  val status: String = "ACTIVE",
  val timezoneId: String = "Asia/Jakarta",
)

@Immutable
data class TenantMembershipRecord(
  val membershipId: String,
  val tenantId: String,
  val tenantName: String,
  val tenantStatus: String,
  val authUserId: String,
  val role: NexRole,
  val customRoleCode: String? = null,
  val scopeLevel: IamScopeLevel,
  val scopedBranchIds: Set<String> = emptySet(),
  val scopedDepartmentIds: Set<String> = emptySet(),
  val scopedTeamIds: Set<String> = emptySet(),
  val linkedEmployeeId: String? = null,
  val lifecycleState: MembershipLifecycleState = MembershipLifecycleState.ACTIVE,
  val permissionEpoch: Int = 1,
  /** Effective permission codes resolved by the server for this tenant membership. */
  val permissionCodes: Set<String> = emptySet(),
  val expiresAtEpochMs: Long? = null,
  val profileCompletedAtEpochMs: Long? = null,
) {
  val isUsable: Boolean
    get() =
      lifecycleState == MembershipLifecycleState.ACTIVE &&
        role != NexRole.PLATFORM_SUPER_ADMIN &&
        tenantStatus.uppercase() !in setOf("SUSPENDED", "CLOSED", "ARCHIVED")

  fun isExpiredAt(nowEpochMs: Long): Boolean =
    expiresAtEpochMs != null && expiresAtEpochMs <= nowEpochMs

  fun isUsableAt(nowEpochMs: Long): Boolean =
    isUsable && !isExpiredAt(nowEpochMs)
}

@Immutable
data class SecureInvitationRecord(
  val invitationId: String,
  val tenantId: String,
  val tenantName: String,
  val email: String,
  val fullName: String,
  val role: NexRole,
  val purpose: InvitationPurpose,
  val scopeLevel: IamScopeLevel,
  val scopedBranchIds: Set<String> = emptySet(),
  val scopedDepartmentIds: Set<String> = emptySet(),
  val linkedEmployeeId: String? = null,
  val tokenHashSha256: String,
  val status: InvitationLifecycleStatus = InvitationLifecycleStatus.PENDING,
  val expiresAtEpochMs: Long,
  val createdByUserId: String,
  val createdAtEpochMs: Long,
  val acceptedByUserId: String? = null,
  val acceptedAtEpochMs: Long? = null,
  val revokedByUserId: String? = null,
  val revokedAtEpochMs: Long? = null,
  val revokeReason: String? = null,
  val resendCount: Int = 0,
)

@Immutable
data class InvitationPreviewModel(
  val token: String,
  val tenantId: String,
  val companyName: String,
  val companyInitials: String,
  val recipientEmail: String,
  val recipientName: String,
  val roleDisplayName: String,
  val invitedDateLabel: String,
  val invitedByName: String,
  val invitedByDepartment: String,
  val status: InvitationLifecycleStatus,
  val errorMessage: String? = null,
)

@Immutable
data class ActivationProfilePreviewModel(
  val token: String,
  val fullName: String,
  val initials: String,
  val email: String,
  val companyName: String,
  val positionOrRole: String,
  val isTokenValid: Boolean = true,
  val errorMessage: String? = null,
)

@Immutable
data class CompanyOwnerRegistrationApplication(
  val applicationId: String,
  val legalCompanyName: String,
  val displayCompanyName: String,
  val ownerEmail: String,
  val ownerFullName: String,
  val authUserId: String,
  val status: CompanyRegistrationLifecycleStatus,
  val provisionedTenantId: String? = null,
  val assignedOwnerMembershipId: String? = null,
  val rejectionReason: String? = null,
  val createdAtEpochMs: Long,
  val phone: String = "",
  val industry: String = "",
  val address: String = "",
  val contactTitle: String = "Direktur / Pemilik",
  val approvalStatus: CompanyRegistrationApprovalStatus = CompanyRegistrationApprovalStatus.PENDING_APPROVAL,
  val autoProvisionAllowed: Boolean = false,
  val approvedByUserId: String? = null,
  val approvedAtEpochMs: Long? = null,
  val ownerInvitationId: String? = null,
)

@Immutable
data class PasswordRecoveryTokenRecord(
  val recoveryId: String,
  val authUserId: String,
  val tokenHashSha256: String,
  val expiresAtEpochMs: Long,
  val usedAtEpochMs: Long? = null,
)

@Immutable
data class UnifiedAuthSession(
  val sessionId: String,
  val authUserId: String,
  val email: String,
  val fullName: String,
  val surface: AuthClientSurface,
  val deviceLabel: String,
  val activeTenantId: String?,
  val activeMembership: TenantMembershipRecord?,
  val availableMemberships: List<TenantMembershipRecord>,
  val permissions: List<IamPermissionRule>,
  val mfaStatus: MfaConfigStatus,
  val mfaRequiredForActiveRole: Boolean,
  val permissionEpoch: Int,
  val issuedAtEpochMs: Long,
  val expiresAtEpochMs: Long,
  val lastReauthEpochMs: Long,
  val revokedAtEpochMs: Long? = null,
  val revokeReason: String? = null,
) {
  fun isValidAt(nowEpochMs: Long): Boolean =
    revokedAtEpochMs == null && expiresAtEpochMs > nowEpochMs

  fun isRecentlyReauthenticated(nowEpochMs: Long, maxAgeMs: Long = 10 * 60 * 1000L): Boolean =
    isValidAt(nowEpochMs) && (nowEpochMs - lastReauthEpochMs) <= maxAgeMs
}

@Immutable
data class AuthEmailTemplateStatus(
  val template: AuthEmailTemplateCode,
  val readiness: EmailDeliveryReadiness,
  val detail: String,
)

@Immutable
data class AuthSecurityAuditEvent(
  val id: String,
  val tenantId: String?,
  val actorUserId: String?,
  val targetUserId: String?,
  val surface: AuthClientSurface,
  val eventType: AuthAuditEventType,
  val outcome: String,
  val summary: String,
  val timestampEpochMs: Long,
)

/**
 * Authorization matrix matching the 8 NexHR role tiers + legacy role enum aliases cleanly.
 */
object IamPermissionCatalog {

  fun permissionsForRole(role: NexRole): List<IamPermissionRule> =
    when (role) {
      NexRole.PLATFORM_SUPER_ADMIN ->
        listOf(
          IamPermissionRule(IamModuleResource.PLATFORM_OPERATIONS, IamPermissionAction.VIEW, IamScopeLevel.PLATFORM),
          IamPermissionRule(IamModuleResource.PLATFORM_OPERATIONS, IamPermissionAction.MANAGE, IamScopeLevel.PLATFORM),
          IamPermissionRule(IamModuleResource.SECURITY_AUDIT, IamPermissionAction.VIEW, IamScopeLevel.PLATFORM),
        )

      NexRole.TENANT_OWNER ->
        listOf(
          IamPermissionRule(IamModuleResource.DASHBOARD, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.EMPLOYEE_DIRECTORY, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.ORGANIZATION, IamPermissionAction.MANAGE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.ATTENDANCE, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.LEAVE, IamPermissionAction.APPROVE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.PAYROLL, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.FINANCE_REPORTS, IamPermissionAction.EXPORT, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.ROLES_PERMISSIONS, IamPermissionAction.MANAGE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.INVITATIONS, IamPermissionAction.MANAGE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.TENANT_SETTINGS, IamPermissionAction.MANAGE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.SECURITY_AUDIT, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
        )

      NexRole.TENANT_ADMIN ->
        listOf(
          IamPermissionRule(IamModuleResource.DASHBOARD, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.EMPLOYEE_DIRECTORY, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.ORGANIZATION, IamPermissionAction.MANAGE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.ROLES_PERMISSIONS, IamPermissionAction.MANAGE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.INVITATIONS, IamPermissionAction.MANAGE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.TENANT_SETTINGS, IamPermissionAction.MANAGE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.SECURITY_AUDIT, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
        )

      NexRole.HR_ADMIN, NexRole.HR_MANAGER ->
        listOf(
          IamPermissionRule(IamModuleResource.DASHBOARD, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.EMPLOYEE_DIRECTORY, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.CREATE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.UPDATE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.ORGANIZATION, IamPermissionAction.UPDATE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.ATTENDANCE, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.LEAVE, IamPermissionAction.APPROVE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.INVITATIONS, IamPermissionAction.CREATE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.INVITATIONS, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
        )

      NexRole.PAYROLL_ADMIN, NexRole.FINANCE ->
        listOf(
          IamPermissionRule(IamModuleResource.DASHBOARD, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.EMPLOYEE_DIRECTORY, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.ATTENDANCE, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.PAYROLL, IamPermissionAction.CREATE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.PAYROLL, IamPermissionAction.UPDATE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.PAYROLL, IamPermissionAction.APPROVE, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.PAYROLL, IamPermissionAction.EXPORT, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.FINANCE_REPORTS, IamPermissionAction.VIEW, IamScopeLevel.TENANT),
          IamPermissionRule(IamModuleResource.FINANCE_REPORTS, IamPermissionAction.EXPORT, IamScopeLevel.TENANT),
        )

      NexRole.BRANCH_MANAGER ->
        listOf(
          IamPermissionRule(IamModuleResource.DASHBOARD, IamPermissionAction.VIEW, IamScopeLevel.BRANCH),
          IamPermissionRule(IamModuleResource.EMPLOYEE_DIRECTORY, IamPermissionAction.VIEW, IamScopeLevel.BRANCH),
          IamPermissionRule(IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.VIEW, IamScopeLevel.BRANCH),
          IamPermissionRule(IamModuleResource.ATTENDANCE, IamPermissionAction.VIEW, IamScopeLevel.BRANCH),
          IamPermissionRule(IamModuleResource.LEAVE, IamPermissionAction.APPROVE, IamScopeLevel.BRANCH),
        )

      NexRole.DEPARTMENT_MANAGER ->
        listOf(
          IamPermissionRule(IamModuleResource.DASHBOARD, IamPermissionAction.VIEW, IamScopeLevel.DEPARTMENT),
          IamPermissionRule(IamModuleResource.EMPLOYEE_DIRECTORY, IamPermissionAction.VIEW, IamScopeLevel.DEPARTMENT),
          IamPermissionRule(IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.VIEW, IamScopeLevel.DEPARTMENT),
          IamPermissionRule(IamModuleResource.ATTENDANCE, IamPermissionAction.VIEW, IamScopeLevel.DEPARTMENT),
          IamPermissionRule(IamModuleResource.LEAVE, IamPermissionAction.APPROVE, IamScopeLevel.DEPARTMENT),
        )

      NexRole.SUPERVISOR ->
        listOf(
          IamPermissionRule(IamModuleResource.DASHBOARD, IamPermissionAction.VIEW, IamScopeLevel.TEAM),
          IamPermissionRule(IamModuleResource.EMPLOYEE_DIRECTORY, IamPermissionAction.VIEW, IamScopeLevel.TEAM),
          IamPermissionRule(IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.VIEW, IamScopeLevel.TEAM),
          IamPermissionRule(IamModuleResource.ATTENDANCE, IamPermissionAction.VIEW, IamScopeLevel.TEAM),
          IamPermissionRule(IamModuleResource.ATTENDANCE, IamPermissionAction.APPROVE, IamScopeLevel.TEAM),
          IamPermissionRule(IamModuleResource.LEAVE, IamPermissionAction.APPROVE, IamScopeLevel.TEAM),
        )

      NexRole.EMPLOYEE ->
        listOf(
          IamPermissionRule(IamModuleResource.DASHBOARD, IamPermissionAction.VIEW, IamScopeLevel.OWN_RECORDS),
          IamPermissionRule(IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.VIEW, IamScopeLevel.OWN_RECORDS),
          IamPermissionRule(IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.UPDATE, IamScopeLevel.OWN_RECORDS),
          IamPermissionRule(IamModuleResource.ATTENDANCE, IamPermissionAction.CREATE, IamScopeLevel.OWN_RECORDS),
          IamPermissionRule(IamModuleResource.ATTENDANCE, IamPermissionAction.VIEW, IamScopeLevel.OWN_RECORDS),
          IamPermissionRule(IamModuleResource.LEAVE, IamPermissionAction.CREATE, IamScopeLevel.OWN_RECORDS),
          IamPermissionRule(IamModuleResource.LEAVE, IamPermissionAction.VIEW, IamScopeLevel.OWN_RECORDS),
          IamPermissionRule(IamModuleResource.PAYROLL, IamPermissionAction.VIEW, IamScopeLevel.OWN_RECORDS),
        )
    }

  fun requiresMfaInProduction(role: NexRole): Boolean =
    role in setOf(NexRole.PLATFORM_SUPER_ADMIN, NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN)

  fun defaultScopeForRole(role: NexRole): IamScopeLevel =
    when (role) {
      NexRole.PLATFORM_SUPER_ADMIN -> IamScopeLevel.PLATFORM
      NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN, NexRole.HR_ADMIN, NexRole.HR_MANAGER, NexRole.PAYROLL_ADMIN, NexRole.FINANCE ->
        IamScopeLevel.TENANT
      NexRole.BRANCH_MANAGER -> IamScopeLevel.BRANCH
      NexRole.DEPARTMENT_MANAGER -> IamScopeLevel.DEPARTMENT
      NexRole.SUPERVISOR -> IamScopeLevel.TEAM
      NexRole.EMPLOYEE -> IamScopeLevel.OWN_RECORDS
    }
}
