package com.example.feature.tenant.governance.domain


enum class AccessScopeDimension(val label: String) {
  PLATFORM_DEFAULT("Platform Default"),
  PLAN_DEFAULT("Default Paket"),
  TENANT("Tenant"),
  BRANCH("Cabang"),
  DEPARTMENT("Departemen"),
  USER_PREF("Preferensi Pengguna"),
}

enum class GovernancePolicyCategory(val label: String) {
  ATTENDANCE("Kehadiran"),
  LEAVE("Cuti"),
  SCHEDULE("Jadwal Kerja"),
  OVERTIME("Lembur"),
  PAYROLL("Payroll"),
  EMPLOYEE_DATA("Data Karyawan"),
  DOCUMENT("Dokumen"),
  APPROVAL_ROUTING("Alur Persetujuan"),
  SECURITY("Keamanan"),
  NOTIFICATIONS("Notifikasi"),
}

enum class GovernancePolicyStatus(val label: String) {
  DRAFT("Draft"),
  PUBLISHED("Dipublikasikan"),
  SUPERSEDED("Digantikan"),
  ARCHIVED("Diarsipkan"),
}

enum class PrivilegedOperationType(val label: String, val defaultRequiredApprovals: Int) {
  PAYROLL_FINALIZATION("Finalisasi Payroll", 2),
  PAYROLL_CORRECTION("Koreksi Payroll", 2),
  EMPLOYEE_BULK_EXPORT("Ekspor Massal Karyawan", 2),
  MASS_EMPLOYEE_UPDATE("Pembaruan Massal Karyawan", 2),
  ROLE_PERMISSION_CHANGE("Perubahan Role & Izin", 2),
  TENANT_SUSPENSION("Penangguhan Tenant", 2),
  OWNERSHIP_TRANSFER("Transfer Kepemilikan", 2),
  SUBSCRIPTION_ADMIN("Administrasi Langganan", 2),
  SECURITY_POLICY_CHANGE("Perubahan Kebijakan Keamanan", 2),
  SENSITIVE_DOCUMENT_ACCESS("Akses Dokumen Sensitif", 1),
  TENANT_CLOSURE("Penutupan Tenant", 2),
}

enum class ApprovalMode(val label: String) {
  SEQUENTIAL("Berurutan"),
  PARALLEL("Paralel"),
}

enum class PrivilegedRequestStatus(val label: String) {
  PENDING("Menunggu Persetujuan"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  EXPIRED("Kedaluwarsa"),
  CANCELED("Dibatalkan"),
}

data class GovernedRole(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val description: String,
  val isSystem: Boolean,
  val isActive: Boolean = true,
  val parentRoleCode: String? = null,
  val scopeLevel: AccessScopeDimension = AccessScopeDimension.TENANT,
  val permissions: Set<String>,
  val assignedUserCount: Int = 0,
  val revisionNumber: Int = 1,
)

data class RolePermissionHistoryEntry(
  val id: String,
  val tenantId: String,
  val roleCode: String,
  val action: String,
  val permissionCode: String?,
  val actorUserId: String,
  val reason: String,
  val correlationId: String,
  val timestampLabel: String,
)

data class AdminAccountGovernance(
  val membershipId: String,
  val userId: String,
  val tenantId: String,
  val fullName: String,
  val email: String,
  val roleCode: String,
  val scopeDimension: AccessScopeDimension,
  val scopeRefLabel: String,
  val isEmployeeLinked: Boolean,
  val isActive: Boolean,
  val statusLabel: String,
  val permissionEpoch: Int,
  val historicalRecordsPreserved: Boolean = true,
)

data class SecurityPolicyConfig(
  val tenantId: String,
  val versionNumber: Int,
  val passwordMinLength: Int,
  val requirePasswordComplexity: Boolean,
  val mfaRequiredForAdmins: Boolean,
  val mfaRequiredForAllUsers: Boolean,
  val sessionTimeoutMinutes: Int,
  val maxConcurrentSessions: Int,
  val maxFailedLoginAttempts: Int,
  val lockoutDurationMinutes: Int,
  val requireReauthForSensitiveOps: Boolean,
  val isPublished: Boolean,
  val revisionNumber: Int,
  val effectiveFrom: String,
  val authBackendStatusNote: String = "Supabase Auth MFA/SSO: Konfigurasi backend live diperlukan (BLOCKED).",
)

data class EnterprisePolicyVersion(
  val id: String,
  val tenantId: String,
  val category: GovernancePolicyCategory,
  val policyKey: String,
  val versionNumber: Int,
  val scopeLevel: AccessScopeDimension,
  val scopeRefId: String?,
  val title: String,
  val summary: String,
  val status: GovernancePolicyStatus,
  val revisionNumber: Int,
  val effectiveFrom: String,
  val authoredByUserId: String,
  val changeReason: String,
)

data class PrivilegedOperationRequest(
  val id: String,
  val tenantId: String,
  val workflowInstanceId: String,
  val operationType: PrivilegedOperationType,
  val targetResourceType: String,
  val targetResourceId: String,
  val requestedByUserId: String,
  val requestedByName: String,
  val justification: String,
  val requiredApprovals: Int,
  val approvalMode: ApprovalMode,
  val approvalsReceived: List<String>,
  val status: PrivilegedRequestStatus,
  val revisionNumber: Int,
  val correlationId: String,
  val expiresAtEpochSec: Long,
  val expiresAtLabel: String,
)

data class SupportAccessGrantRecord(
  val id: String,
  val tenantId: String,
  val platformAdminLabel: String,
  val approvedByOwnerUserId: String,
  val ticketReference: String,
  val scopeSummary: String,
  val reason: String,
  val expiresAtEpochSec: Long,
  val expiresAtLabel: String,
  val revokedAtLabel: String? = null,
) {
  fun isCurrentlyActive(nowEpochSec: Long = System.currentTimeMillis() / 1000L): Boolean =
    revokedAtLabel == null && nowEpochSec < expiresAtEpochSec
}

data class EnterpriseGovernanceSnapshot(
  val tenantId: String,
  val roles: List<GovernedRole>,
  val roleHistory: List<RolePermissionHistoryEntry>,
  val adminAccounts: List<AdminAccountGovernance>,
  val securityPolicy: SecurityPolicyConfig,
  val policyVersions: List<EnterprisePolicyVersion>,
  val privilegedRequests: List<PrivilegedOperationRequest>,
  val supportGrants: List<SupportAccessGrantRecord>,
  val workflowIntegrationNote: String = "Terhubung ke Universal Workflow Engine (Phase 09D) via workflowInstanceId.",
)
