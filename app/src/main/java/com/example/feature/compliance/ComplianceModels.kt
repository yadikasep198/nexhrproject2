package com.example.feature.compliance

import com.example.core.model.NexRole

enum class ComplianceDomainCategory(val label: String) {
  EMPLOYMENT_AGREEMENT("Perjanjian Kerja"),
  PKWT_PKWTT("PKWT & PKWTT"),
  WORKING_HOURS_REST("Jam Kerja & Istirahat"),
  OVERTIME("Lembur"),
  LEAVE_ENTITLEMENT("Cuti & Hak Karyawan"),
  MINIMUM_WAGE("Upah Minimum (UMP/UMK)"),
  THR("Kewajiban THR"),
  BPJS("BPJS Kesehatan & TK"),
  EMPLOYEE_REGISTRATION_DOCS("Registrasi & Dokumen"),
  TERMINATION_SEVERANCE("PHK & Pesangon"),
  K3_SAFETY("Keselamatan Kerja (K3)"),
  MANDATORY_REPORTING("Wajib Lapor Ketenagakerjaan"),
  OTHER("Lainnya"),
}

enum class ComplianceObligationStatus(val label: String) {
  NOT_STARTED("Belum Dimulai"),
  IN_PROGRESS("Sedang Berjalan"),
  PENDING_VERIFICATION("Menunggu Verifikasi"),
  COMPLIANT("Patuh"),
  NON_COMPLIANT("Tidak Patuh"),
  OVERDUE("Terlambat"),
  NOT_APPLICABLE("Tidak Berlaku"),
}

enum class ComplianceRecurrence(val label: String) {
  NONE("Sekali"),
  MONTHLY("Bulanan"),
  QUARTERLY("Triwulanan"),
  SEMI_ANNUAL("Semesteran"),
  ANNUAL("Tahunan"),
}

enum class PolicyCategory(val label: String) {
  EMPLOYMENT_TERMS("Ketentuan Kerja"),
  WORKING_HOURS_OVERTIME("Jam Kerja & Lembur"),
  LEAVE_ABSENCE("Cuti & Ketidakhadiran"),
  COMPENSATION_BENEFITS("Kompensasi & Tunjangan"),
  HEALTH_SAFETY_K3("K3 & Kesehatan Kerja"),
  CODE_OF_CONDUCT("Kode Etik"),
  DATA_PRIVACY_PDP("Privasi Data (UU PDP)"),
  DISCIPLINARY("Disipliner"),
  OTHER("Lainnya"),
}

enum class PolicyAudienceScope(val label: String) {
  ALL_EMPLOYEES("Semua Karyawan"),
  DEPARTMENT("Departemen Tertentu"),
  BRANCH("Cabang Tertentu"),
  MANAGERS_ONLY("Khusus Manajer"),
}

enum class PolicyVersionStatus(val label: String) {
  DRAFT("Draf"),
  PENDING_APPROVAL("Menunggu Persetujuan"),
  PUBLISHED("Terbit"),
  SUPERSEDED("Digantikan"),
  ARCHIVED("Diarsipkan"),
}

enum class AuditSeverity(val label: String) {
  CRITICAL("Kritis"),
  MAJOR("Mayor"),
  MINOR("Minor"),
  OBSERVATION("Observasi"),
}

enum class AuditStatus(val label: String) {
  PLANNED("Direncanakan"),
  IN_PROGRESS("Berjalan"),
  COMPLETED("Selesai"),
  ARCHIVED("Diarsipkan"),
}

enum class CapaStatus(val label: String) {
  OPEN("Terbuka"),
  IN_PROGRESS("Dikerjakan"),
  PENDING_VERIFICATION("Menunggu Verifikasi"),
  CLOSED("Ditutup"),
}

enum class ComplianceReportType(val label: String) {
  OVERVIEW("Ringkasan Kepatuhan Perusahaan"),
  POLICY_ACK("Persetujuan Kebijakan HR"),
  AUDIT_CAPA("Hasil Audit & Progres CAPA"),
}

data class ComplianceOptionItem(val id: String = "", val name: String = "")

data class ComplianceTenantSettings(
  val defaultReminderDays: List<Int> = listOf(60, 30, 14, 7, 0),
  val autoEscalateOverdue: Boolean = true,
  val maxEvidenceSizeBytes: Long = 10_485_760L,
  val signedUrlTtlSeconds: Int = 120,
  val requireDualControlVerification: Boolean = true,
  val scoreMethodologyVersion: String = "APPLICABLE_RATIO_V1",
)

data class CompliancePermissions(
  val isComplianceOfficer: Boolean = false,
  val isHrStaff: Boolean = false,
  val isManager: Boolean = false,
  val canViewDashboard: Boolean = false,
  val canManageObligations: Boolean = false,
  val canVerifyObligations: Boolean = false,
  val canManagePolicies: Boolean = false,
  val canPublishPolicies: Boolean = false,
  val canManageRegulatory: Boolean = false,
  val canManageAudits: Boolean = false,
  val canManageCapa: Boolean = false,
  val canExportReports: Boolean = false,
)

data class ComplianceObligationItem(
  val id: String,
  val code: String,
  val title: String,
  val description: String = "",
  val domainCategory: ComplianceDomainCategory = ComplianceDomainCategory.OTHER,
  val legalSourceRef: String = "",
  val scopeType: String = "COMPANY",
  val departmentId: String? = null,
  val departmentName: String = "",
  val branchId: String? = null,
  val branchName: String = "",
  val assignedEmployeeId: String? = null,
  val assignedEmployeeName: String = "",
  val recurrence: ComplianceRecurrence = ComplianceRecurrence.NONE,
  val dueDate: String = "",
  val reminderDaysBefore: Int = 14,
  val status: ComplianceObligationStatus = ComplianceObligationStatus.NOT_STARTED,
  val severity: String = "HIGH",
  val verificationNotes: String = "",
  val verifiedAt: String? = null,
)

data class HrPolicyVersionItem(
  val policyId: String,
  val policyCode: String,
  val title: String,
  val category: PolicyCategory = PolicyCategory.OTHER,
  val audienceScope: PolicyAudienceScope = PolicyAudienceScope.ALL_EMPLOYEES,
  val requiresAcknowledgment: Boolean = true,
  val versionId: String,
  val versionNumber: Int = 1,
  val summary: String = "",
  val contentBody: String = "",
  val effectiveDate: String = "",
  val nextReviewDate: String? = null,
  val status: PolicyVersionStatus = PolicyVersionStatus.DRAFT,
  val acknowledgedByActor: Boolean = false,
  val acknowledgedCount: Int? = null,
)

data class RegulatoryImpactItem(
  val id: String,
  val sourceId: String,
  val regulationNumber: String,
  val title: String,
  val issuingInstitution: String = "",
  val effectiveDate: String = "",
  val monitoringMode: String = "MANUAL_ONLY",
  val affectedProcess: String = "",
  val targetModule: String = "HR",
  val recommendedAction: String = "",
  val requiredReviewNote: String = "",
  val dueDate: String? = null,
  val status: String = "PERLU_DITINJAU",
)

data class ComplianceAuditItem(
  val id: String,
  val auditCode: String,
  val title: String,
  val auditType: String = "INTERNAL_HR",
  val scopeSummary: String = "",
  val scheduledDate: String = "",
  val status: AuditStatus = AuditStatus.PLANNED,
  val findingsCount: Int = 0,
)

data class ComplianceAuditFindingItem(
  val id: String,
  val auditId: String,
  val title: String,
  val description: String = "",
  val severity: AuditSeverity = AuditSeverity.MINOR,
  val status: String = "OPEN",
  val dueDate: String? = null,
)

data class ComplianceCapaItem(
  val id: String,
  val findingId: String,
  val auditId: String,
  val actionType: String = "CORRECTIVE",
  val title: String,
  val actionPlan: String = "",
  val assignedEmployeeId: String? = null,
  val dueDate: String = "",
  val status: CapaStatus = CapaStatus.OPEN,
  val completionNotes: String = "",
)

data class ComplianceEvidenceItem(
  val id: String,
  val entityType: String,
  val entityId: String,
  val title: String,
  val originalFilename: String = "",
  val mimeType: String = "application/pdf",
  val fileSizeBytes: Long = 0L,
)

data class ComplianceAlertItem(
  val id: String,
  val alertType: String,
  val severity: String = "MEDIUM",
  val referenceType: String = "",
  val referenceId: String = "",
  val title: String,
  val message: String,
  val isRead: Boolean = false,
  val createdAt: String = "",
)

data class ScopeScoreItem(
  val scopeId: String,
  val scopeName: String,
  val total: Int = 0,
  val compliant: Int = 0,
  val scorePct: Double = 0.0,
)

data class ComplianceMetricsSummary(
  val complianceScorePct: Double = 0.0,
  val totalObligations: Int = 0,
  val compliantCount: Int = 0,
  val nonCompliantCount: Int = 0,
  val overdueCount: Int = 0,
  val upcomingDeadlinesCount: Int = 0,
  val openCapaCount: Int = 0,
  val unreadAlertsCount: Int = 0,
  val departmentScores: List<ScopeScoreItem> = emptyList(),
  val branchScores: List<ScopeScoreItem> = emptyList(),
)

data class ComplianceFilter(
  val searchQuery: String = "",
  val statusFilter: String = "",
)

data class ComplianceHubSnapshot(
  val syncedAt: String = "",
  val settings: ComplianceTenantSettings = ComplianceTenantSettings(),
  val permissions: CompliancePermissions = CompliancePermissions(),
  val obligations: List<ComplianceObligationItem> = emptyList(),
  val policies: List<HrPolicyVersionItem> = emptyList(),
  val regulatoryImpacts: List<RegulatoryImpactItem> = emptyList(),
  val audits: List<ComplianceAuditItem> = emptyList(),
  val findings: List<ComplianceAuditFindingItem> = emptyList(),
  val capas: List<ComplianceCapaItem> = emptyList(),
  val evidence: List<ComplianceEvidenceItem> = emptyList(),
  val alerts: List<ComplianceAlertItem> = emptyList(),
  val departments: List<ComplianceOptionItem> = emptyList(),
  val branches: List<ComplianceOptionItem> = emptyList(),
  val employees: List<ComplianceOptionItem> = emptyList(),
  val metrics: ComplianceMetricsSummary = ComplianceMetricsSummary(),
)

sealed interface ComplianceSyncState {
  data object Idle : ComplianceSyncState
  data object Loading : ComplianceSyncState
  data class Success(val syncedAt: String) : ComplianceSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : ComplianceSyncState
}

object ComplianceRoleGuard {
  fun canOpenHub(role: NexRole): Boolean = role != NexRole.PLATFORM_SUPER_ADMIN

  /** Compliance Officer posture maps onto HR_MANAGER, TENANT_OWNER, TENANT_ADMIN + server PBAC grants. */
  fun effectivePermissions(role: NexRole, server: CompliancePermissions): CompliancePermissions {
    if (role == NexRole.PLATFORM_SUPER_ADMIN) return CompliancePermissions()
    val isOfficer = role in setOf(NexRole.HR_MANAGER, NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN)
    val isHr = isOfficer || role == NexRole.HR_ADMIN
    val isManager = role in setOf(NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER, NexRole.SUPERVISOR)
    return CompliancePermissions(
      isComplianceOfficer = server.isComplianceOfficer || isOfficer,
      isHrStaff = server.isHrStaff || isHr,
      isManager = server.isManager || isManager,
      canViewDashboard = server.canViewDashboard || isHr || isManager,
      canManageObligations = server.canManageObligations || isHr,
      canVerifyObligations = server.canVerifyObligations || isOfficer,
      canManagePolicies = server.canManagePolicies || isHr,
      canPublishPolicies = server.canPublishPolicies || isOfficer,
      canManageRegulatory = server.canManageRegulatory || isHr,
      canManageAudits = server.canManageAudits || isOfficer,
      canManageCapa = server.canManageCapa || isHr || role in setOf(NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER),
      canExportReports = server.canExportReports || isHr || role in setOf(NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER, NexRole.FINANCE),
    )
  }

  fun redactSnapshot(
    role: NexRole,
    actorEmployeeId: String?,
    actorDepartmentId: String?,
    actorBranchId: String?,
    snapshot: ComplianceHubSnapshot,
  ): ComplianceHubSnapshot {
    if (role == NexRole.PLATFORM_SUPER_ADMIN) return ComplianceHubSnapshot()
    val perms = effectivePermissions(role, snapshot.permissions)
    val safePolicies = if (perms.isHrStaff) {
      snapshot.policies
    } else {
      snapshot.policies.filter {
        it.status == PolicyVersionStatus.PUBLISHED &&
          (it.audienceScope == PolicyAudienceScope.ALL_EMPLOYEES || (perms.isManager && it.audienceScope == PolicyAudienceScope.MANAGERS_ONLY))
      }
    }
    val safeObligations = when {
      perms.isHrStaff || perms.canManageObligations -> snapshot.obligations
      perms.isManager -> snapshot.obligations.filter {
        it.scopeType == "COMPANY" ||
          (!actorDepartmentId.isNullOrBlank() && it.departmentId == actorDepartmentId) ||
          (!actorBranchId.isNullOrBlank() && it.branchId == actorBranchId) ||
          (!actorEmployeeId.isNullOrBlank() && it.assignedEmployeeId == actorEmployeeId)
      }
      else -> snapshot.obligations.filter { !actorEmployeeId.isNullOrBlank() && it.assignedEmployeeId == actorEmployeeId }
    }
    val safeCapas = when {
      perms.isHrStaff || perms.canManageAudits -> snapshot.capas
      else -> snapshot.capas.filter { !actorEmployeeId.isNullOrBlank() && it.assignedEmployeeId == actorEmployeeId }
    }
    return snapshot.copy(
      permissions = perms,
      obligations = safeObligations,
      policies = safePolicies,
      regulatoryImpacts = if (perms.isHrStaff || perms.canManageRegulatory) snapshot.regulatoryImpacts else emptyList(),
      audits = if (perms.isHrStaff || perms.canManageAudits) snapshot.audits else emptyList(),
      findings = if (perms.isHrStaff || perms.canManageAudits) snapshot.findings else emptyList(),
      capas = safeCapas,
      evidence = if (perms.isHrStaff || perms.isComplianceOfficer) snapshot.evidence else emptyList(),
      departments = if (perms.isHrStaff) snapshot.departments else emptyList(),
      branches = if (perms.isHrStaff) snapshot.branches else emptyList(),
      employees = if (perms.isHrStaff) snapshot.employees else emptyList(),
    )
  }
}
