package com.example.feature.hr.corehr.domain

import com.example.core.model.NexRole
import com.example.feature.hr.core.domain.DocumentVerificationStatus
import com.example.feature.hr.core.domain.HrDocumentCategory

/**
 * Explicit 11-state Employee Lifecycle Machine (Phase 01 Section 4).
 */
enum class CoreHrLifecycleState(val label: String, val countsAsActiveEmployment: Boolean) {
  DRAFT("Draft", false),
  PENDING_REVIEW("Pending Review", false),
  APPROVED("Approved", false),
  ACTIVE("Aktif", true),
  ON_LEAVE("Cuti", true),
  SUSPENDED("Ditangguhkan", false),
  RESIGNATION_SUBMITTED("Pengajuan Resign", true),
  NOTICE_PERIOD("Masa Pemberitahuan", true),
  RESIGNED("Resign", false),
  TERMINATED("Terminasi", false),
  ARCHIVED("Diarsipkan", false),
}

enum class EmploymentCategoryOption(val label: String) {
  PERMANENT("Tetap (Permanent)"),
  PKWTT("PKWTT"),
  PKWT("PKWT (Kontrak Waktu Tertentu)"),
  DAILY_WORKER("Pekerja Harian"),
  PART_TIME("Paruh Waktu (Part-Time)"),
  INTERNSHIP("Magang / Internship"),
  OUTSOURCED("Alih Daya / Outsourced"),
  CUSTOM("Kategori Kustom Tenant"),
}

enum class AuthAccountLinkState(val label: String) {
  UNLINKED("Belum Terhubung"),
  INVITED("Diundang"),
  ACTIVE("Akun Aktif"),
  DEACTIVATED("Akun Dinonaktifkan"),
  REVOKED("Akses Dicabut"),
}

enum class OrgAssignmentChangeType(val label: String) {
  INITIAL("Penempatan Awal"),
  BRANCH_TRANSFER("Mutasi Cabang"),
  DEPARTMENT_TRANSFER("Mutasi Departemen"),
  DIVISION_TRANSFER("Mutasi Divisi"),
  POSITION_CHANGE("Perubahan Jabatan"),
  JOB_LEVEL_CHANGE("Promosi / Perubahan Level"),
  MANAGER_CHANGE("Perubahan Atasan"),
  SCHEDULE_CHANGE("Perubahan Jadwal Kerja"),
  LOCATION_CHANGE("Perubahan Lokasi Kerja"),
}

enum class ProfileCorrectionStatus(val label: String) {
  PENDING_HR("Menunggu Review HR"),
  APPROVED("Disetujui HR"),
  REJECTED("Ditolak"),
}

enum class EmployeeProfileSectionType(val title: String) {
  OVERVIEW("1. Ringkasan (Overview)"),
  PERSONAL_INFO("2. Informasi Pribadi"),
  EMPLOYMENT_INFO("3. Informasi Kepegawaian"),
  ORGANIZATION("4. Organisasi & Pelaporan"),
  WORK_SCHEDULE("5. Jadwal Kerja"),
  DOCUMENTS("6. Dokumen Karyawan"),
  ATTENDANCE_SUMMARY("7. Ringkasan Absensi"),
  LEAVE_SUMMARY("8. Ringkasan Cuti"),
  PAYROLL_SUMMARY("9. Ringkasan Payroll"),
  EMPLOYMENT_HISTORY("10. Riwayat Kepegawaian"),
  ACTIVITY_AUDIT("11. Riwayat Aktivitas & Audit"),
}

data class CoreHrEmployeeMaster(
  val id: String,
  val tenantId: String,
  val employeeCode: String, // NIP / Employee ID
  val fullLegalName: String,
  val preferredName: String = "",
  val photoStoragePath: String? = null,
  val workEmail: String,
  val personalEmail: String? = null,
  val phoneNumber: String = "",
  val dateOfBirthIso: String? = null,
  val placeOfBirth: String? = null,
  val gender: String? = null,
  val maritalStatus: String? = null,
  val nationality: String = "Indonesia",
  val addressRestricted: String? = null,
  val emergencyContactName: String? = null,
  val emergencyContactPhone: String? = null,
  // Employment information
  val employmentStatusLabel: String = "PKWTT",
  val employmentCategory: EmploymentCategoryOption = EmploymentCategoryOption.PKWTT,
  val hireDateIso: String = "2026-01-15",
  val employmentStartDateIso: String = "2026-01-15",
  val contractStartDateIso: String? = "2026-01-15",
  val contractEndDateIso: String? = null,
  val probationPeriodDays: Int? = 90,
  val confirmationDateIso: String? = null,
  val resignationDateIso: String? = null,
  val terminationDateIso: String? = null,
  val terminationReason: String? = null,
  val restrictedHrNotes: String? = null,
  // Organizational assignment (Phase 00 linked)
  val branchId: String,
  val departmentId: String,
  val divisionId: String? = null,
  val teamName: String? = null,
  val positionId: String,
  val jobLevelId: String,
  val managerEmployeeId: String? = null,
  val workLocationName: String? = null,
  val workScheduleCode: String = "REGULER-WIB",
  val employmentGroup: String? = null,
  // Lifecycle & Auth linkage (decoupled from archival)
  val lifecycleState: CoreHrLifecycleState = CoreHrLifecycleState.ACTIVE,
  val authAccountStatus: AuthAccountLinkState = AuthAccountLinkState.UNLINKED,
  val authUserId: String? = null,
  val linkedApplicationRole: NexRole? = null,
  val isSyntheticDemo: Boolean = false,
)

data class OrgAssignmentSnapshot(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val changeType: OrgAssignmentChangeType,
  val branchId: String,
  val departmentId: String,
  val divisionId: String? = null,
  val positionId: String,
  val jobLevelId: String,
  val managerEmployeeId: String? = null,
  val workScheduleCode: String,
  val workLocationName: String? = null,
  val effectiveFromIso: String,
  val effectiveToIso: String? = null,
  val isCurrent: Boolean = true,
  val isScheduledFuture: Boolean = false,
  val reason: String,
  val requesterActorId: String,
  val approverActorId: String,
  val approvedAtIso: String,
)

data class OnboardingStageStatus(
  val stageNumber: Int,
  val title: String,
  val isCompleted: Boolean,
  val detail: String,
)

data class CoreHrOnboardingChecklist(
  val employeeId: String,
  val tenantId: String,
  val stages: List<OnboardingStageStatus>,
  val missingFields: List<String>,
  val verifiedDocCount: Int,
  val requiredDocCount: Int,
  val isApprovedForActivation: Boolean,
) {
  val completedStagesCount: Int get() = stages.count { it.isCompleted }
  val completionPercent: Int get() = if (stages.isEmpty()) 0 else (completedStagesCount * 100) / stages.size
}

data class DocumentVersionEntry(
  val versionNumber: Int,
  val privateBucket: String,
  val privateStoragePath: String,
  val fileSizeBytes: Long,
  val uploadedByActorId: String,
  val uploadedAtIso: String,
)

data class CoreHrDocumentItem(
  val id: String,
  val tenantId: String,
  val ownerEmployeeId: String?,
  val category: HrDocumentCategory,
  val customCategoryLabel: String? = null,
  val title: String,
  val issueDateIso: String,
  val expiryDateIso: String? = null,
  val verificationStatus: DocumentVerificationStatus = DocumentVerificationStatus.PENDING,
  val isPrivate: Boolean = true,
  val privateBucket: String = "employee-docs-private",
  val privateStoragePath: String,
  val versions: List<DocumentVersionEntry> = emptyList(),
  val retentionPolicyNote: String = "Retensi minimum sesuai kebijakan arsip tenant",
)

data class CoreHrProfileCorrectionRequest(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val fieldName: String,
  val requestedValue: String,
  val reason: String,
  val status: ProfileCorrectionStatus = ProfileCorrectionStatus.PENDING_HR,
  val reviewedByActorId: String? = null,
  val reviewNote: String? = null,
  val createdAtIso: String,
)

enum class OffboardingExitType(val label: String) {
  VOLUNTARY_RESIGNATION("Pengunduran Diri (Resign)"),
  EMPLOYER_TERMINATION("Terminasi Perusahaan"),
  CONTRACT_END("Berakhirnya Kontrak (PKWT)"),
}

data class OffboardingClearanceItem(
  val id: String,
  val category: String, // Handover, Asset, Document, Access, Final Payroll
  val title: String,
  val isCompleted: Boolean = false,
)

data class CoreHrOffboardingRecord(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val exitType: OffboardingExitType,
  val reason: String,
  val submittedDateIso: String,
  val finalEmploymentDateIso: String,
  val noticePeriodDays: Int,
  val isApproved: Boolean = false,
  val approvedByActorId: String? = null,
  val clearanceItems: List<OffboardingClearanceItem>,
  val finalPayrollSynced: Boolean = false,
  val accountRevoked: Boolean = false,
  val employeeArchived: Boolean = false,
) {
  val allClearanceCompleted: Boolean get() = clearanceItems.all { it.isCompleted }
}

data class CoreHrStagedImportRow(
  val rowNumber: Int,
  val employeeCode: String,
  val fullName: String,
  val workEmail: String,
  val departmentKey: String,
  val branchKey: String,
  val positionKey: String,
  val jobLevelKey: String,
  val managerCode: String?,
  val joinDateIso: String,
  val rawLine: String,
  val errors: List<String>,
) {
  val isValid: Boolean get() = errors.isEmpty()
}

data class CoreHrBulkImportResult(
  val batchId: String,
  val totalRows: Int,
  val importedCount: Int,
  val duplicateCount: Int,
  val failedCount: Int,
  val failedRows: List<CoreHrStagedImportRow>,
)

data class CoreHrAuditEntry(
  val id: String,
  val tenantId: String,
  val targetEmployeeId: String,
  val actorId: String,
  val actorRole: NexRole,
  val eventType: String,
  val previousSummary: String,
  val newSummary: String,
  val effectiveDateIso: String,
  val reason: String,
  val source: String = "ANDROID_CORE_HR",
)

data class CoreHrAuthorizedProfileView(
  val employeeId: String,
  val tenantId: String,
  val viewerRole: NexRole,
  val visibleSections: List<EmployeeProfileSectionType>,
  val canEditPermittedSelfService: Boolean,
  val canApproveOrMutateHr: Boolean,
  val canViewPayrollFields: Boolean,
  val maskedPhone: String,
  val personalEmailVisible: String?,
  val addressVisible: String?,
)

data class CoreHrNotificationReminder(
  val dedupKey: String,
  val tenantId: String,
  val targetEmployeeId: String,
  val category: String,
  val title: String,
  val body: String,
  val deliveryNote: String = "In-app / Supabase table (push/email/WA eksternal belum terkonfigurasi)",
)

data class CoreHrDomainStoreState(
  val tenantId: String,
  val employees: List<CoreHrEmployeeMaster> = emptyList(),
  val assignmentHistory: List<OrgAssignmentSnapshot> = emptyList(),
  val documents: List<CoreHrDocumentItem> = emptyList(),
  val correctionRequests: List<CoreHrProfileCorrectionRequest> = emptyList(),
  val offboardingRecords: List<CoreHrOffboardingRecord> = emptyList(),
  val auditTrail: List<CoreHrAuditEntry> = emptyList(),
  val sentNotificationKeys: Set<String> = emptySet(),
)
