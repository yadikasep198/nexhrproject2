package com.example.feature.profile.domain

import com.example.feature.attendance.domain.SyncStatus

/** Primary employee profile summary displayed on Profil Saya header. */
data class EmployeeProfileData(
  val id: String,
  val tenantId: String,
  val nip: String,
  val fullName: String,
  val initials: String,
  val position: String,
  val employmentStatus: String,
  val departmentId: String,
  val departmentName: String,
  val branchId: String,
  val branchName: String,
  val workEmail: String,
  val workPhone: String,
  val directManagerName: String,
  val joinDateLabel: String,
  val tenureLabel: String,
  val isPreviewData: Boolean = true,
)

data class EmployeeEmployment(
  val companyName: String,
  val employeeCode: String,
  val employmentType: String,
  val contractPeriodLabel: String,
  val departmentName: String,
  val divisionName: String,
  val positionName: String,
  val gradeLevel: String,
  val branchName: String,
  val workScheduleLabel: String,
  val directManagerName: String,
  val joinDateLabel: String,
  val probationEndLabel: String?,
  val maskedTaxId: String,
  val maskedBankAccount: String,
)

data class EmploymentHistoryItem(
  val id: String,
  val effectiveDateLabel: String,
  val title: String,
  val description: String,
  val statusLabel: String,
)

data class EmployeeEmergencyContact(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val fullName: String,
  val relationship: String,
  val phoneNumber: String,
  val alternatePhone: String? = null,
  val city: String,
  val isPrimary: Boolean = true,
  val verificationStatus: String = "Terverifikasi HR",
)

enum class ChangeRequestStatus(val label: String) {
  PENDING_HR("Menunggu Persetujuan HR"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
}

/**
 * Employee updates to emergency contacts are submitted as change requests awaiting HR approval
 * rather than silently overwriting official HR records.
 */
data class EmergencyContactChangeRequest(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val fullName: String,
  val relationship: String,
  val phoneNumber: String,
  val city: String,
  val reason: String,
  val status: ChangeRequestStatus = ChangeRequestStatus.PENDING_HR,
  val submittedAtLabel: String,
  val syncStatus: SyncStatus = SyncStatus.PENDING,
)

data class EmployeeActivity(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val actionTitle: String,
  val description: String,
  val categoryLabel: String,
  val timestampLabel: String,
  val deviceInfoLabel: String,
)

/**
 * Strictly public / approved fields for Employee Directory.
 * MUST NEVER contain: salary, NIK KTP, private home address, bank account,
 * personal documents, or health/medical records.
 */
data class EmployeeDirectoryItem(
  val id: String,
  val tenantId: String,
  val fullName: String,
  val initials: String,
  val position: String,
  val departmentId: String,
  val departmentName: String,
  val branchId: String,
  val branchName: String,
  val workEmail: String,
  val workPhoneExt: String,
  val isActive: Boolean = true,
)

enum class OrgRelation(val label: String) {
  MANAGER("Atasan Langsung"),
  SELF("Anda"),
  PEER("Rekan Setim"),
  DIRECT_REPORT("Bawahan Langsung"),
}

data class OrganizationNode(
  val id: String,
  val tenantId: String,
  val fullName: String,
  val initials: String,
  val position: String,
  val departmentName: String,
  val branchName: String,
  val relation: OrgRelation,
)

enum class DocumentCategory(val label: String, val isSensitive: Boolean) {
  EMPLOYMENT_CONTRACT("Kontrak Kerja", true),
  TAX_NPWP("NPWP & Pajak", true),
  BPJS("BPJS", true),
  IDENTITY_RESTRICTED("Identitas (Terbatas)", true),
  PAYSLIP_REFERENCE("Slip Gaji", true),
  HR_LETTER("Surat HR", true),
  CERTIFICATE("Sertifikat", false),
  COMPANY_POLICY("Kebijakan Perusahaan", false),
}

enum class DocumentStatus(val label: String) {
  ACTIVE("Aktif"),
  EXPIRING_SOON("Segera Berakhir"),
  EXPIRED("Kedaluwarsa"),
  ARCHIVED("Diarsipkan"),
}

data class EmployeeDocument(
  val id: String,
  val tenantId: String,
  val ownerEmployeeId: String?,
  val title: String,
  val category: DocumentCategory,
  val issuedDateLabel: String,
  val expiryDateLabel: String?,
  val status: DocumentStatus,
  val fileSizeLabel: String,
  val storageBucket: String,
  val storagePath: String,
  val isPrivate: Boolean,
  val reminderNote: String? = null,
)

enum class BenefitCategory(val label: String) {
  BPJS_KESEHATAN("BPJS Kesehatan"),
  BPJS_KETENAGAKERJAAN("BPJS Ketenagakerjaan"),
  HEALTH_INSURANCE("Asuransi"),
  ALLOWANCE("Tunjangan"),
  FACILITY("Fasilitas"),
}

data class EmployeeBenefit(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val title: String,
  val category: BenefitCategory,
  val providerName: String,
  val statusLabel: String,
  val coverageLabel: String,
  val maskedMembershipNumber: String?,
  val remainingBalanceLabel: String?,
  val notes: String,
  val isLiveProviderSynced: Boolean = false,
)

data class EmployeeSettings(
  val languageLabel: String = "Bahasa Indonesia",
  val themeModeLabel: String = "Terang (Standar NexHR)",
  val pushNotificationsEnabled: Boolean = true,
  val emailNotificationsEnabled: Boolean = true,
  val payrollAlertsEnabled: Boolean = true,
  val leaveAlertsEnabled: Boolean = true,
  val shiftRemindersEnabled: Boolean = true,
  val biometricLockEnabled: Boolean = false,
  val appVersionLabel: String = "1.0.0-ui01f (Pratinjau)",
)

data class ActiveDeviceSession(
  val id: String,
  val deviceName: String,
  val platformLabel: String,
  val lastActiveLabel: String,
  val locationLabel: String,
  val isCurrentDevice: Boolean,
)

data class ProfilePermissions(
  val canViewOwnProfile: Boolean = true,
  val canSubmitEmergencyContactChange: Boolean = true,
  val canViewDirectory: Boolean = true,
  val canViewOrgStructure: Boolean = true,
  val canViewOwnDocuments: Boolean = true,
  val canViewCompanyPolicies: Boolean = true,
  val canViewBenefits: Boolean = true,
)
