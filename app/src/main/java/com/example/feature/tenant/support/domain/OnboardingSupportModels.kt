package com.example.feature.tenant.support.domain

/**
 * 16-stage end-to-end Customer Onboarding Journey (Phase 10F).
 * Extends Phase 10C tenant onboarding without forcing optional steps.
 */
enum class CustomerOnboardingStage(
  val order: Int,
  val label: String,
  val actionHint: String,
  val isOptional: Boolean = false,
) {
  SUBSCRIPTION_SELECTION(1, "Pemilihan Paket Langganan", "Pilih paket sesuai ukuran tim dan modul."),
  COMPANY_REGISTRATION(2, "Registrasi Perusahaan", "Lengkapi data legal dan email bisnis."),
  TENANT_PROVISIONING(3, "Provisi Tenant", "Tenant terisolasi disiapkan di server."),
  ACCOUNT_VERIFICATION(4, "Verifikasi Akun", "Verifikasi email penanggung jawab."),
  TENANT_OWNER_ACTIVATION(5, "Aktivasi Tenant Owner", "Aktifkan akses pemilik utama perusahaan."),
  COMPANY_PROFILE_SETUP(6, "Profil Perusahaan", "Atur nama legal, alamat pusat, dan zona waktu."),
  BRANCH_LOCATION_SETUP(7, "Cabang & Lokasi", "Tambahkan cabang dan radius absensi."),
  ORG_STRUCTURE_SETUP(8, "Struktur Organisasi", "Susun divisi dan departemen perusahaan."),
  POSITION_JOB_LEVEL_SETUP(9, "Jabatan & Level Pekerjaan", "Atur jabatan serta hierarki pelaporan.", isOptional = true),
  WORK_SCHEDULE_CONFIG(10, "Jadwal Kerja", "Tentukan shift dan jam kerja operasional."),
  ATTENDANCE_LEAVE_POLICY(11, "Kebijakan Absensi & Cuti", "Tinjau aturan toleransi telat dan kuota cuti."),
  EMPLOYEE_DATA_MIGRATION(12, "Migrasi Data Karyawan", "Impor CSV karyawan atau input manual."),
  ROLE_PERMISSION_CONFIG(13, "Role & Permission", "Tetapkan hak akses admin sesuai least-privilege."),
  APPROVAL_WORKFLOW_SETUP(14, "Alur Persetujuan", "Konfigurasi alur persetujuan cuti/lembur.", isOptional = true),
  INITIAL_VALIDATION(15, "Validasi Operasional Awal", "Periksa konfigurasi sebelum digunakan seluruh tim."),
  GO_LIVE_READINESS(16, "Kesiapan Go-Live", "Konfirmasi tenant siap beroperasi penuh."),
}

enum class WizardDraftStatus(val label: String) {
  DRAFT("Draft"),
  VALIDATED("Tervalidasi"),
  PUBLISHED("Dipublikasikan"),
}

data class SetupWizardDraft(
  val tenantId: String,
  val activeStepIndex: Int,
  val companyLegalName: String,
  val branchCodes: List<String>,
  val departmentNames: List<String>,
  val workScheduleLabel: String,
  val policySummary: String,
  val status: WizardDraftStatus,
  val validationErrors: List<String>,
  val revisionNumber: Int,
)

enum class IndustryTemplateType(
  val code: String,
  val industryName: String,
  val description: String,
  val suggestedDepartments: List<String>,
  val suggestedRoles: List<String>,
  val policySuggestion: String,
) {
  MANUFACTURING(
    "IND_MANUFACTURING",
    "Manufaktur",
    "Shift pabrik, QC, pemeliharaan, dan logistik.",
    listOf("Produksi", "Quality Control", "Pemeliharaan", "Logistik & Gudang", "HSE", "HR & GA"),
    listOf("PLANT_SUPERVISOR", "SHIFT_LEAD", "HR_ADMIN"),
    "Contoh awal: jadwal 3 shift (bukan ketentuan hukum terverifikasi).",
  ),
  RETAIL(
    "IND_RETAIL",
    "Ritel",
    "Operasional toko, kasir, gudang, dan merchandising.",
    listOf("Operasional Toko", "Merchandising", "Gudang", "Keuangan", "HR"),
    listOf("STORE_MANAGER", "AREA_SUPERVISOR", "HR_ADMIN"),
    "Contoh awal: shift ritel akhir pekan (wajib ditinjau HR/legal perusahaan).",
  ),
  FOOD_BEVERAGE(
    "IND_FNB",
    "Food & Beverage",
    "Dapur, outlet layanan, pengadaan bahan baku.",
    listOf("Operasional Outlet", "Kitchen & Produksi", "Supply Chain", "Keuangan", "HR"),
    listOf("OUTLET_MANAGER", "SHIFT_CAPTAIN", "HR_ADMIN"),
    "Contoh awal: rotasi shift outlet (opsional dan bebas diubah).",
  ),
  CONSTRUCTION(
    "IND_CONSTRUCTION",
    "Konstruksi",
    "Proyek lapangan, engineering, keselamatan kerja.",
    listOf("Manajemen Proyek", "Engineering", "K3 / HSE", "Pengadaan", "Keuangan", "HR"),
    listOf("PROJECT_MANAGER", "SITE_SUPERVISOR", "HR_ADMIN"),
    "Contoh awal: pencatatan absensi multi-lokasi proyek (bebas disesuaikan).",
  ),
  HEALTHCARE(
    "IND_HEALTHCARE",
    "Kesehatan",
    "Layanan medis, keperawatan, administrasi klinik.",
    listOf("Pelayanan Medis", "Keperawatan", "Farmasi", "Rekam Medis", "HR & Kepatuhan"),
    listOf("CLINIC_HEAD", "NURSE_LEAD", "HR_ADMIN"),
    "Contoh awal: jaga shift 24 jam (bukan standar medis resmi).",
  ),
  TECHNOLOGY(
    "IND_TECH",
    "Teknologi",
    "Engineering, produk, desain, dan operasional SaaS.",
    listOf("Engineering", "Product", "Design", "Growth & Sales", "People Ops", "Finance"),
    listOf("TEAM_LEAD", "PEOPLE_OPS", "FINANCE_VIEWER"),
    "Contoh awal: jam kerja fleksibel hybrid (opsional & dapat diedit).",
  ),
  PROFESSIONAL_SERVICES(
    "IND_PRO_SERVICES",
    "Jasa Profesional",
    "Konsultan, akuntansi, hukum, dan manajemen klien.",
    listOf("Delivery & Consulting", "Client Relations", "Risk & Compliance", "Finance", "HR"),
    listOf("PRACTICE_LEAD", "HR_ADMIN", "AUDIT_VIEWER"),
    "Contoh awal: kerja hybrid proyek (bebas disesuaikan perusahaan).",
  );

  val legalDisclaimer: String
    get() = "Template awal opsional & dapat diedit. Bukan ketentuan hukum terverifikasi."
}

enum class TaskOwnershipType(val label: String) {
  CUSTOMER("Milik Perusahaan"),
  NEXHR_INTERNAL("Tim NexHR"),
}

enum class OnboardingTaskPriority(val label: String) {
  LOW("Rendah"),
  MEDIUM("Sedang"),
  HIGH("Tinggi"),
  CRITICAL("Kritis"),
}

enum class OnboardingTaskStatus(val label: String) {
  OPEN("Terbuka"),
  IN_PROGRESS("Dikerjakan"),
  BLOCKED("Tertahan"),
  COMPLETED("Selesai"),
  SKIPPED_OPTIONAL("Dilewati (Opsional)"),
}

data class TenantOnboardingTask(
  val id: String,
  val tenantId: String,
  val stage: CustomerOnboardingStage,
  val title: String,
  val description: String,
  val ownership: TaskOwnershipType,
  val ownerLabel: String,
  val priority: OnboardingTaskPriority,
  val status: OnboardingTaskStatus,
  val isOptional: Boolean,
  val dependsOnTaskId: String? = null,
  val dueDateLabel: String,
  val notes: String = "",
  val evidenceRef: String? = null,
  val reminderEnabled: Boolean = true,
)

enum class ImportSourceFormat(val label: String, val isSupportedInBuild: Boolean) {
  CSV("CSV (RFC-4180)", true),
  XLSX("XLSX (Parser server/library belum terpasang)", false),
}

enum class ImportJobStatus(val label: String) {
  VALIDATED("Tervalidasi"),
  COMPLETED("Selesai"),
  PARTIAL_FAILURE("Gagal Parsial (Siap Retry)"),
  FAILED("Gagal"),
}

enum class ImportRowStatus(val label: String) {
  VALID("Valid"),
  INVALID("Tidak Valid"),
  DUPLICATE("Duplikat"),
  IMPORTED("Diimpor"),
  SKIPPED("Dilewati"),
}

data class ImportColumnMapping(
  val employeeCodeColumn: String = "employee_code",
  val fullNameColumn: String = "full_name",
  val emailColumn: String = "email",
  val departmentColumn: String = "department",
  val joinDateColumn: String = "join_date",
)

data class ImportRowRecord(
  val rowNumber: Int,
  val employeeCode: String,
  val fullName: String,
  val email: String,
  val department: String,
  val joinDate: String,
  val dedupKey: String,
  val status: ImportRowStatus,
  val errors: List<String> = emptyList(),
  val retryCount: Int = 0,
)

data class DataImportJob(
  val id: String,
  val tenantId: String,
  val sourceFormat: ImportSourceFormat,
  val sourceFilename: String,
  val sourceSystemLabel: String,
  val status: ImportJobStatus,
  val totalRows: Int,
  val importedRows: Int,
  val duplicateRows: Int,
  val errorRows: Int,
  val records: List<ImportRowRecord>,
  val retryOfJobId: String? = null,
  val idempotencyKey: String,
  val createdAtLabel: String,
)

data class MigrationAuditRecord(
  val id: String,
  val tenantId: String,
  val jobId: String,
  val entityType: String,
  val sourceLabel: String,
  val mappingSummary: String,
  val affectedRows: Int,
  val outcome: String,
  val actorUserId: String,
  val createdAtLabel: String,
)

enum class KbCategory(val label: String) {
  GETTING_STARTED("Memulai"),
  COMPANY_SETUP("Pengaturan Perusahaan"),
  EMPLOYEE_MANAGEMENT("Manajemen Karyawan"),
  ATTENDANCE("Absensi"),
  LEAVE("Cuti"),
  PAYROLL("Payroll"),
  ORGANIZATION_MANAGEMENT("Struktur Organisasi"),
  SUBSCRIPTION_BILLING("Langganan & Tagihan"),
  SECURITY_ADMIN("Keamanan & Admin"),
  TROUBLESHOOTING("Pemecahan Masalah"),
}

enum class KbArticleStatus(val label: String) {
  DRAFT("Draft"),
  PUBLISHED("Terbit"),
  ARCHIVED("Diarsipkan"),
}

data class KbArticle(
  val id: String,
  val slug: String,
  val category: KbCategory,
  val title: String,
  val summary: String,
  val body: String,
  val status: KbArticleStatus,
  val version: Int,
  val isOfficialVerified: Boolean = false,
  val relatedSlugs: List<String> = emptyList(),
  val helpfulCount: Int = 0,
  val notHelpfulCount: Int = 0,
)

data class ContextualHelpTip(
  val featureKey: String,
  val title: String,
  val message: String,
)

enum class TicketPriority(val label: String) {
  LOW("Rendah"),
  MEDIUM("Sedang"),
  HIGH("Tinggi"),
  URGENT("Mendesak"),
}

enum class SupportTicketStatus(val label: String) {
  OPEN("Terbuka"),
  TRIAGED("Triase"),
  IN_PROGRESS("Diproses"),
  WAITING_FOR_CUSTOMER("Menunggu Perusahaan"),
  WAITING_FOR_NEXHR("Menunggu NexHR"),
  RESOLVED("Selesai"),
  CLOSED("Ditutup"),
}

enum class MessageVisibility {
  CUSTOMER_VISIBLE,
  INTERNAL_NOTE,
}

enum class TicketAuthorSide {
  CUSTOMER,
  NEXHR_SUPPORT,
}

data class SupportTicketMessage(
  val id: String,
  val ticketId: String,
  val authorName: String,
  val authorSide: TicketAuthorSide,
  val visibility: MessageVisibility,
  val body: String,
  val attachmentRefs: List<String> = emptyList(),
  val createdAtLabel: String,
)

data class SlaPolicyConfig(
  val priority: TicketPriority,
  val businessHoursLabel: String,
  val firstResponseTargetMinutes: Int,
  val resolutionTargetMinutes: Int,
  val escalationAfterMinutes: Int,
  val isCommerciallyCommitted: Boolean = false,
)

data class SlaAssessment(
  val responseTargetEpochSec: Long,
  val resolutionTargetEpochSec: Long,
  val isResponseOverdue: Boolean,
  val isResolutionOverdue: Boolean,
  val needsEscalation: Boolean,
  val monitoringNote: String = "Dihitung dari aturan lokal terkonfigurasi; monitoring real-time pg_cron: BLOCKED.",
)

data class SupportTicket(
  val id: String,
  val tenantId: String,
  val ticketNumber: String,
  val category: String,
  val subject: String,
  val description: String,
  val priority: TicketPriority,
  val status: SupportTicketStatus,
  val createdByUserId: String,
  val assignedAgentLabel: String? = null,
  val createdAtEpochSec: Long,
  val firstRespondedEpochSec: Long? = null,
  val resolvedEpochSec: Long? = null,
  val reopenedCount: Int = 0,
  val revisionNumber: Int = 1,
  val slaTargetSummary: String,
  val messages: List<SupportTicketMessage> = emptyList(),
)

data class CustomerSuccessProfile(
  val tenantId: String,
  val csmOwnerLabel: String,
  val healthIndicator: String,
  val renewalRiskNote: String,
  val internalNotes: String,
)

enum class FeedbackCategory(val label: String) {
  SUPPORT_TICKET("Layanan Tiket"),
  KNOWLEDGE_ARTICLE("Artikel Bantuan"),
  ONBOARDING("Onboarding"),
  PRODUCT("Produk"),
  FEATURE_REQUEST("Usulan Fitur"),
}

data class CustomerFeedbackItem(
  val id: String,
  val tenantId: String,
  val submittedByUserId: String,
  val category: FeedbackCategory,
  val relatedEntityId: String? = null,
  val rating: Int?,
  val writtenFeedback: String,
  val followUpStatus: String,
  val createdAtLabel: String,
)

enum class SupportNotificationChannel(val label: String) {
  IN_APP("In-App"),
  EMAIL("Email"),
  PUSH("Push"),
  WHATSAPP("WhatsApp"),
}

enum class NotificationDeliveryState(val label: String) {
  QUEUED("Antrean"),
  DELIVERED("Terkirim"),
  PROVIDER_NOT_CONFIGURED("Provider Belum Terkonfigurasi"),
}

data class SupportNotificationEvent(
  val id: String,
  val tenantId: String,
  val eventType: String,
  val channel: SupportNotificationChannel,
  val deliveryState: NotificationDeliveryState,
  val title: String,
  val body: String,
  val idempotencyKey: String,
)

data class OnboardingSupportSnapshot(
  val tenantId: String,
  val completedStages: Set<CustomerOnboardingStage>,
  val completionPercent: Int,
  val nextActionStage: CustomerOnboardingStage?,
  val wizardDraft: SetupWizardDraft,
  val templates: List<IndustryTemplateType>,
  val appliedTemplateCode: String?,
  val customerTasks: List<TenantOnboardingTask>,
  val importJobs: List<DataImportJob>,
  val migrationAudits: List<MigrationAuditRecord>,
  val publishedArticles: List<KbArticle>,
  val contextualTips: List<ContextualHelpTip>,
  val slaPolicies: List<SlaPolicyConfig>,
  val tickets: List<SupportTicket>,
  val feedbacks: List<CustomerFeedbackItem>,
  val notifications: List<SupportNotificationEvent>,
  val backendStatusNote: String = "Backend live Supabase, Storage lampiran, email/push gateway & pg_cron SLA: BLOCKED.",
)
