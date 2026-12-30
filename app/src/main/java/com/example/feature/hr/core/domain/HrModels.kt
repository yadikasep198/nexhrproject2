package com.example.feature.hr.core.domain

import com.example.feature.manager.core.domain.RequisitionPriority
import com.example.feature.manager.core.domain.RequisitionStatus
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus
import com.example.feature.supervisor.core.domain.ApprovalStepRecord

enum class HrAlertTarget {
  EMPLOYEES,
  CONTRACTS,
  DOCUMENTS,
  ONBOARDING,
  OFFBOARDING,
  PROCESSES,
  ANALYTICS,
}

enum class HrAlertSeverity(val label: String) {
  INFO("Info"),
  WARNING("Peringatan"),
  CRITICAL("Kritis"),
}

data class HrDashboardSummary(
  val totalEmployees: Int,
  val activeEmployees: Int,
  val newHiresCount: Int,
  val inactiveEmployees: Int,
  val expiringContractsCount: Int,
  val expiringDocumentsCount: Int,
  val activeOnboardingCount: Int,
  val activeOffboardingCount: Int,
  val pendingHrRequestsCount: Int,
  val incompleteDataCount: Int,
  val periodLabel: String,
  val sourceLabel: String,
  val isPreviewData: Boolean = true,
)

data class HrAlert(
  val id: String,
  val title: String,
  val detail: String,
  val severity: HrAlertSeverity,
  val target: HrAlertTarget,
)

data class HrActivityItem(
  val id: String,
  val actorName: String,
  val actionLabel: String,
  val objectLabel: String,
  val timestampLabel: String,
)

data class HrDashboard(
  val summary: HrDashboardSummary,
  val alerts: List<HrAlert>,
  val activities: List<HrActivityItem>,
  val lastUpdatedLabel: String,
)

// Employee Master Data (UI-04B)
data class HrEmployeeSummary(
  val id: String,
  val tenantId: String,
  val branchId: String,
  val departmentId: String,
  val fullName: String,
  val initials: String,
  val employeeCode: String,
  val jobTitle: String,
  val departmentName: String,
  val branchName: String,
  val managerName: String,
  val employmentStatus: String, // "Aktif", "Probation", "Nonaktif"
  val employmentType: String, // "PKWTT", "PKWT", "Probation"
  val contractStatus: ContractStatus,
  val joinDateIso: String,
  val workEmail: String,
  val workPhone: String,
  val probationEndIso: String? = null,
  val maskedNik: String? = null,
  val maskedNpwp: String? = null,
  val dataQualityIssues: List<String> = emptyList(),
)

data class EmploymentHistoryEntry(
  val id: String,
  val employeeId: String,
  val changeType: String, // Promosi, Mutasi, Perubahan Status, dll.
  val previousValue: String,
  val newValue: String,
  val effectiveDateIso: String,
  val actorName: String,
  val auditNote: String,
)

data class HrEmployeeDetail(
  val summary: HrEmployeeSummary,
  val history: List<EmploymentHistoryEntry>,
  val contracts: List<EmploymentContract>,
  val documents: List<HrDocumentRecord>,
  val activities: List<HrActivityItem>,
)

// Employment Contracts (UI-04C)
enum class ContractCategory(val label: String) {
  PKWT("PKWT"),
  PKWTT("PKWTT"),
  PROBATION("Probation"),
  OTHER("Perjanjian Lain"),
}

enum class ContractStatus(val label: String) {
  DRAFT("Draft"),
  PENDING_APPROVAL("Pending Approval"),
  APPROVED("Approved"),
  ACTIVE("Active"),
  EXPIRING_SOON("Expiring Soon"),
  EXPIRED("Expired"),
  TERMINATED("Terminated"),
  ARCHIVED("Archived"),
}

data class EmploymentContract(
  val id: String,
  val tenantId: String,
  val branchId: String,
  val departmentId: String,
  val employeeId: String,
  val employeeName: String,
  val contractNumber: String,
  val category: ContractCategory,
  val startDateIso: String,
  val endDateIso: String?,
  val status: ContractStatus,
  val reminderDaysBefore: Int,
  val storagePathPrivate: String?,
  val updatedAtLabel: String,
)

// Employee Documents (UI-04D)
enum class HrDocumentCategory(val label: String) {
  KTP("KTP"),
  KK("KK"),
  NPWP("NPWP"),
  BPJS_KESEHATAN("BPJS Kesehatan"),
  BPJS_KETENAGAKERJAAN("BPJS Ketenagakerjaan"),
  IJAZAH("Ijazah"),
  SERTIFIKAT("Sertifikat"),
  KONTRAK("Kontrak Kerja"),
  SURAT_PENGANGKATAN("Surat Pengangkatan"),
  SURAT_MUTASI("Surat Mutasi"),
  SURAT_PERINGATAN("Surat Peringatan"),
  RESIGN("Dokumen Pengunduran Diri"),
  OTHER("Dokumen Lainnya"),
}

enum class DocumentVerificationStatus(val label: String) {
  PENDING("Menunggu Verifikasi"),
  VERIFIED("Terverifikasi"),
  REJECTED("Ditolak"),
  EXPIRED("Kedaluwarsa"),
}

data class HrDocumentRecord(
  val id: String,
  val tenantId: String,
  val branchId: String,
  val departmentId: String,
  val employeeId: String,
  val employeeName: String,
  val category: HrDocumentCategory,
  val fileName: String,
  val mimeType: String,
  val fileSizeBytes: Long,
  val issueDateIso: String?,
  val expiryDateIso: String?,
  val verificationStatus: DocumentVerificationStatus,
  val rejectionReason: String? = null,
  val revisionNumber: Int = 1,
  val privateBucketPath: String,
)

// Onboarding (UI-04E)
enum class OnboardingStatus(val label: String) {
  NOT_STARTED("Not Started"),
  IN_PROGRESS("In Progress"),
  WAITING("Waiting"),
  COMPLETED("Completed"),
  CANCELLED("Cancelled"),
}

data class OnboardingTask(
  val id: String,
  val stageOrder: Int,
  val title: String,
  val picName: String,
  val dueDateIso: String,
  val isMandatory: Boolean,
  val isCompleted: Boolean,
  val note: String? = null,
)

data class OnboardingProcess(
  val id: String,
  val tenantId: String,
  val branchId: String,
  val departmentId: String,
  val employeeId: String,
  val employeeName: String,
  val positionTitle: String,
  val joinDateIso: String,
  val status: OnboardingStatus,
  val tasks: List<OnboardingTask>,
) {
  val completedCount: Int get() = tasks.count { it.isCompleted }
  val progressPercent: Int get() = if (tasks.isEmpty()) 0 else ((completedCount * 100) / tasks.size)
  val mandatoryCompleted: Boolean get() = tasks.filter { it.isMandatory }.all { it.isCompleted }
}

// Offboarding (UI-04F)
enum class OffboardingStatus(val label: String) {
  REQUESTED("Requested"),
  PENDING_APPROVAL("Pending Approval"),
  APPROVED("Approved"),
  IN_PROGRESS("In Progress"),
  WAITING_FOR_CLEARANCE("Waiting for Clearance"),
  COMPLETED("Completed"),
  REJECTED("Rejected"),
  CANCELLED("Cancelled"),
}

data class OffboardingTask(
  val id: String,
  val category: String, // Asset, Document, Handover, Access, Final Admin
  val title: String,
  val picName: String,
  val isCompleted: Boolean,
)

data class OffboardingProcess(
  val id: String,
  val tenantId: String,
  val branchId: String,
  val departmentId: String,
  val employeeId: String,
  val employeeName: String,
  val lastWorkingDayIso: String,
  val exitReason: String,
  val status: OffboardingStatus,
  val exitInterviewSummaryRestricted: String?,
  val tasks: List<OffboardingTask>,
) {
  val progressPercent: Int
    get() = if (tasks.isEmpty()) 0 else ((tasks.count { it.isCompleted } * 100) / tasks.size)
}

// HR Process Center (UI-04H) — reuses UI-02/UI-03 approval types
enum class HrProcessCategory(val label: String) {
  DATA_CHANGE("Perubahan Data Karyawan"),
  POSITION_CHANGE("Perubahan Jabatan"),
  DEPARTMENT_TRANSFER("Mutasi Departemen"),
  PROMOTION("Promosi"),
  DEMOTION("Demosi"),
  STATUS_CHANGE("Perubahan Status Kerja"),
  CONTRACT_RENEWAL("Perpanjangan Kontrak"),
  EMPLOYMENT_LETTER("Surat Keterangan Kerja"),
  DOCUMENT_VERIFICATION("Verifikasi Dokumen"),
  ONBOARDING("Permintaan Onboarding"),
  OFFBOARDING("Permintaan Offboarding"),
  GENERAL_ADMIN("Administrasi HR Umum"),
}

data class HrProcessRequest(
  val id: String,
  val tenantId: String,
  val branchId: String,
  val departmentId: String,
  val requesterEmployeeId: String,
  val requesterName: String,
  val targetEmployeeName: String,
  val category: HrProcessCategory,
  val description: String,
  val dueDateIso: String,
  val status: ApprovalDecisionStatus,
  val currentStepLabel: String,
  val rejectionReason: String? = null,
  val steps: List<ApprovalStepRecord> = emptyList(),
  val idempotencyKey: String = "hr-proc-$id",
) {
  val isActionable: Boolean
    get() = status == ApprovalDecisionStatus.PENDING || status == ApprovalDecisionStatus.ACTION_REQUIRED
}

// Recruitment Coordination (UI-04I)
data class HrRequisitionItem(
  val id: String,
  val tenantId: String,
  val departmentId: String,
  val departmentName: String,
  val positionTitle: String,
  val headcountRequested: Int,
  val priority: RequisitionPriority,
  val targetHiringDateIso: String,
  val status: RequisitionStatus,
  val candidateSummary: String,
  val approvalHistoryLabel: String,
)

// Employee Relations & HR Cases (UI-04J) — strictly restricted access!
enum class HrCaseCategory(val label: String) {
  GRIEVANCE("Keluhan Karyawan"),
  WORKPLACE_CONCERN("Isu Lingkungan Kerja"),
  POLICY_VIOLATION("Dugaan Pelanggaran Kebijakan"),
  DISCIPLINARY("Administrasi Disiplin"),
  EMPLOYEE_RELATIONS("Hubungan Industrial"),
  OTHER("Kasus HR Lainnya"),
}

enum class HrCaseStatus(val label: String) {
  OPEN("Terbuka"),
  UNDER_REVIEW("Dalam Tinjauan"),
  FOLLOW_UP("Tindak Lanjut"),
  RESOLVED("Selesai"),
  CLOSED("Ditutup"),
}

data class HrCase(
  val id: String,
  val tenantId: String,
  val branchId: String,
  val departmentId: String,
  val category: HrCaseCategory,
  val reportDateIso: String,
  val involvedEmployeeName: String,
  val assignedOfficerEmployeeId: String,
  val assignedOfficerName: String,
  val status: HrCaseStatus,
  val summaryRestricted: String,
  val followUpDateIso: String?,
  val resolutionNote: String? = null,
  val evidenceAttachmentRef: String? = null,
)

// Organization Tree Node (UI-04G)
data class HrOrgNode(
  val id: String,
  val parentId: String?,
  val unitType: String, // Perusahaan, Cabang, Departemen, Subdepartemen
  val name: String,
  val leadName: String,
  val employeeCount: Int,
  val effectiveDateIso: String,
)

// HR Analytics (UI-04K)
data class HrAnalyticsReportItem(
  val id: String,
  val title: String,
  val valueLabel: String,
  val periodLabel: String,
  val definition: String,
  val dataSource: String,
  val isAvailable: Boolean = true,
)

// Indonesian HR Regulatory Intelligence (UI-04L)
data class RegulatoryReference(
  val id: String,
  val code: String,
  val title: String,
  val category: String,
  val sourceTier: String, // "Peraturan Perundang-undangan", "Peraturan Perusahaan", "PKB", "Kebijakan Internal"
  val effectiveDateIso: String,
  val version: String,
  val lastVerifiedDateIso: String?,
  val isVerifiedForProduction: Boolean,
  val checklistNote: String,
)
