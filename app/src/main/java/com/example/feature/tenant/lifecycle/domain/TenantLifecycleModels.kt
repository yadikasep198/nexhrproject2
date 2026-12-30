package com.example.feature.tenant.lifecycle.domain

/**
 * Explicit 11-state SaaS Tenant Lifecycle State Machine (Phase 10C).
 * Required by current model: REGISTRATION_PENDING, VERIFICATION_PENDING,
 *   ACTIVATION_PENDING, TRIAL, ACTIVE, PAYMENT_RESTRICTED, SUSPENDED,
 *   CLOSURE_PENDING, CLOSED.
 * Optional / extended: REACTIVATION_PENDING, ARCHIVED.
 */
enum class TenantLifecycleState(val label: String, val isRequiredByModel: Boolean) {
  REGISTRATION_PENDING("Menunggu Registrasi", true),
  VERIFICATION_PENDING("Menunggu Verifikasi", true),
  ACTIVATION_PENDING("Menunggu Aktivasi", true),
  ACTIVE("Aktif", true),
  TRIAL("Trial", true),
  PAYMENT_RESTRICTED("Pembatasan Pembayaran", true),
  SUSPENDED("Ditangguhkan", true),
  REACTIVATION_PENDING("Menunggu Reaktivasi", false),
  CLOSURE_PENDING("Menunggu Penutupan", true),
  CLOSED("Ditutup", true),
  ARCHIVED("Diarsipkan", false),
}

enum class LifecycleActorClass(val label: String) {
  PUBLIC_APPLICANT("Pendaftar Perusahaan"),
  TENANT_OWNER("Tenant Owner"),
  TENANT_ADMIN("Tenant Admin"),
  PLATFORM_SUPER_ADMIN_WEB("Platform Super Admin (Web)"),
  SYSTEM_BILLING_SERVER("Sistem / Billing Server"),
}

enum class SuspensionReason(val label: String) {
  PAYMENT_RESTRICTION("Pembatasan Pembayaran / Langganan"),
  SECURITY_INCIDENT("Insiden Keamanan"),
  ADMINISTRATIVE_REQUEST("Permintaan Administratif"),
  CONTRACT_TERMINATION("Pengakhiran Kontrak"),
  POLICY_VIOLATION("Pelanggaran Kebijakan"),
}

enum class TenantCapability(val label: String) {
  READ_HISTORICAL_DATA("Baca Riwayat Data"),
  DATA_EXPORT("Ekspor Data"),
  EMPLOYEE_ATTENDANCE("Absensi Karyawan"),
  LEAVE_REQUESTS("Pengajuan Cuti"),
  PAYROLL_PROCESSING("Proses Payroll"),
  USER_INVITATION("Undang Pengguna"),
  CONFIGURATION_EDIT("Ubah Konfigurasi"),
  BILLING_MANAGEMENT("Kelola Pembayaran / Langganan"),
  SECURITY_AUDIT_VIEW("Lihat Log Keamanan & Audit"),
}

enum class RegistrationStatus(val label: String) {
  REGISTRATION_PENDING("Registrasi Diterima"),
  VERIFICATION_PENDING("Menunggu Verifikasi Email"),
  VERIFIED("Terverifikasi"),
  PROVISIONED("Tenant Telah Diprovisikan"),
  REJECTED("Ditolak"),
  EXPIRED("Kedaluwarsa"),
}

data class CompanyRegistrationRequest(
  val idempotencyKey: String,
  val legalName: String,
  val displayName: String,
  val businessEmail: String,
  val businessPhone: String,
  val companyAddress: String,
  val businessSector: String,
  val companySizeTier: String,
  val contactPersonName: String,
  val contactPersonTitle: String,
  val npwpOptional: String? = null,
  val metadata: Map<String, String> = emptyMap(),
)

data class CompanyRegistrationRecord(
  val id: String,
  val idempotencyKey: String,
  val legalName: String,
  val displayName: String,
  val normalizedLegalName: String,
  val businessEmail: String,
  val normalizedEmail: String,
  val businessPhone: String,
  val companyAddress: String,
  val businessSector: String,
  val companySizeTier: String,
  val contactPersonName: String,
  val contactPersonTitle: String,
  val status: RegistrationStatus,
  val provisionedTenantId: String? = null,
  val nextStepNote: String,
  val createdAtLabel: String,
)

enum class ProvisioningStatus(val label: String) {
  PENDING("Menunggu"),
  IN_PROGRESS("Berjalan"),
  PARTIAL_FAILURE("Gagal Parsial — Siap Retry"),
  COMPLETED("Selesai"),
  FAILED("Gagal"),
}

data class TenantProvisioningJob(
  val jobId: String,
  val idempotencyKey: String,
  val registrationId: String?,
  val tenantId: String?,
  val ownerUserId: String,
  val status: ProvisioningStatus,
  val completedSteps: Set<String>,
  val attemptCount: Int,
  val lastError: String? = null,
  val isIdempotentReplay: Boolean = false,
)

enum class OnboardingStepCode(val label: String, val isOptional: Boolean = false) {
  COMPANY_PROFILE("Profil & Identitas Perusahaan"),
  BRANCHES_LOCATIONS("Cabang & Lokasi Geofence"),
  ORG_STRUCTURE("Struktur Organisasi"),
  DEPARTMENTS_DIVISIONS("Departemen & Divisi"),
  POSITIONS_LEVELS("Jabatan & Level Pekerjaan"),
  WORK_SCHEDULES("Jadwal & Shift Kerja"),
  COMPANY_POLICIES("Kebijakan Perusahaan"),
  EMPLOYEE_RECORDS("Data Karyawan Awal"),
  ROLES_PERMISSIONS("Role & Matriks Permission"),
  OPERATIONAL_READINESS("Kesiapan Operasional Awal"),
}

data class OnboardingStepItem(
  val code: OnboardingStepCode,
  val isCompleted: Boolean,
  val templateCode: String? = null,
  val note: String? = null,
  val updatedAtLabel: String,
)

data class OnboardingProgressSummary(
  val tenantId: String,
  val steps: List<OnboardingStepItem>,
  val appliedTemplateCode: String?,
  val completedCount: Int,
  val totalCount: Int,
  val completionPercent: Int,
  val nextIncompleteStep: OnboardingStepCode?,
)

data class IndustryTemplate(
  val code: String,
  val name: String,
  val sector: String,
  val suggestedDepartments: List<String>,
  val note: String = "Opsional & dapat diubah bebas oleh administrator tenant.",
)

enum class RecoveryRequestStatus(val label: String) {
  PENDING_VERIFICATION("Menunggu Verifikasi"),
  UNDER_REVIEW("Ditinjau Web Admin"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  COMPLETED("Selesai"),
}

data class OwnerRecoveryRequest(
  val id: String,
  val tenantId: String,
  val requestedByEmail: String,
  val reason: String,
  val evidenceRef: String?,
  val status: RecoveryRequestStatus,
  val createdAtLabel: String,
)

enum class ClosureRequestStatus(val label: String) {
  REQUESTED("Diajukan"),
  APPROVED("Disetujui"),
  CONFIRMED_GRACE_PERIOD("Masa Tenggang 30 Hari"),
  CLOSED("Ditutup"),
  ARCHIVED("Diarsipkan"),
  CANCELLED("Dibatalkan"),
}

data class TenantClosureRequest(
  val id: String,
  val tenantId: String,
  val requestedByUserId: String,
  val reason: String,
  val status: ClosureRequestStatus,
  val hasActiveLegalHold: Boolean,
  val gracePeriodDays: Int,
  val graceEndsAtLabel: String?,
  val retentionNote: String,
  val createdAtLabel: String,
)

enum class TenantExportCategory(val label: String) {
  COMPANY_PROFILE("Profil Perusahaan"),
  EMPLOYEES("Data Karyawan"),
  ORG_STRUCTURE("Struktur Organisasi"),
  ATTENDANCE("Riwayat Absensi"),
  LEAVE("Riwayat Cuti"),
  PAYROLL("Catatan Payroll"),
  DOCUMENTS("Dokumen & Lampiran"),
  WORKFLOW_HISTORY("Riwayat Workflow"),
  AUDIT_HISTORY("Log Audit"),
}

enum class TenantExportJobStatus(val label: String) {
  QUEUED("Dalam Antrean"),
  PROCESSING("Diproses"),
  READY("Siap (URL Live: BLOCKED)"),
  FAILED("Gagal"),
  EXPIRED("Kedaluwarsa"),
}

data class TenantExportJob(
  val id: String,
  val tenantId: String,
  val requestedByUserId: String,
  val category: TenantExportCategory,
  val status: TenantExportJobStatus,
  val privateStoragePath: String?,
  val sha256Checksum: String?,
  val rowCount: Int,
  val expiresAtLabel: String?,
  val errorMessage: String? = null,
  val createdAtLabel: String,
)

data class TenantLifecycleEvent(
  val id: String,
  val tenantId: String,
  val fromState: TenantLifecycleState,
  val toState: TenantLifecycleState,
  val actorUserId: String,
  val actorClass: LifecycleActorClass,
  val suspensionReason: SuspensionReason? = null,
  val reason: String,
  val revisionNumber: Int,
  val idempotencyKey: String? = null,
  val createdAtLabel: String,
)

data class TenantOwnerLink(
  val userId: String,
  val isPrimary: Boolean,
  val isEmployeeProfileLinked: Boolean = false,
  val requiresAttendanceObligation: Boolean = false,
)

data class TenantLifecycleSnapshot(
  val tenantId: String,
  val currentState: TenantLifecycleState,
  val revisionNumber: Int,
  val activeSuspensionReason: SuspensionReason?,
  val restrictedCapabilities: Set<TenantCapability>,
  val primaryOwner: TenantOwnerLink,
  val onboarding: OnboardingProgressSummary,
  val events: List<TenantLifecycleEvent>,
  val closureRequests: List<TenantClosureRequest>,
  val recoveryRequests: List<OwnerRecoveryRequest>,
  val exportJobs: List<TenantExportJob>,
  val templates: List<IndustryTemplate>,
  val backendStatusNote: String = "Backend Live Supabase: BLOCKED • Validasi State Machine Lokal Aktif",
)
