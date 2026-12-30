package com.example.feature.experience.core.domain

import com.example.core.model.NexRole

enum class TaskPriority(val label: String, val weight: Int) {
  URGENT("Mendesak", 3),
  IMPORTANT("Penting", 2),
  ROUTINE("Rutin", 1),
}

enum class TaskStatus(val label: String) {
  TODO("Perlu Ditindaklanjuti"),
  IN_PROGRESS("Dalam Proses"),
  COMPLETED("Selesai"),
}

enum class ExperienceRouteTarget(val label: String) {
  ATTENDANCE("Absensi & Shift"),
  LEAVE("Cuti & Izin"),
  PAYSLIP("Slip Gaji"),
  DOCUMENTS("Dokumen Pribadi"),
  WORKFLOW_APPROVALS("Persetujuan Workflow"),
  SELF_SERVICE_FORM("Formulir Layanan Mandiri"),
  HELP_CENTER("Pusat Bantuan HR"),
  JOURNEY("Perjalanan Karyawan"),
  TEAM_OVERTIME("Overtime Tim"),
  HR_CONTRACTS("Tinjauan Kontrak HR"),
  PAYROLL_RUN("Jadwal Payroll"),
  TENANT_SECURITY("Keamanan & Langganan"),
}

data class DailyFocusCard(
  val id: String,
  val tenantId: String,
  val title: String,
  val subtitle: String,
  val detail: String,
  val badgeLabel: String,
  val priority: TaskPriority,
  val actionLabel: String,
  val routeTarget: ExperienceRouteTarget,
  val targetRecordId: String? = null,
)

data class PersonalTaskItem(
  val id: String,
  val tenantId: String,
  val ownerEmployeeId: String,
  val title: String,
  val description: String,
  val dueLabel: String,
  val priority: TaskPriority,
  val status: TaskStatus,
  val routeTarget: ExperienceRouteTarget,
  val isMandatoryPolicy: Boolean = false,
)

enum class SelfServiceCategory(
  val label: String,
  val description: String,
  val requiresApprovalWorkflow: Boolean,
  val isHighRiskAction: Boolean = false,
) {
  LEAVE_REQUEST("Pengajuan Cuti", "Cuti tahunan, sakit, atau izin khusus terhubung ke Workflow 09D.", true),
  ATTENDANCE_CORRECTION("Koreksi Absensi", "Perbaikan jam check-in/out dengan bukti lapangan/WFA.", true),
  PERSONAL_DATA_CHANGE("Perubahan Data Pribadi", "Pengajuan ubah kontak darurat atau alamat domisili.", true),
  OVERTIME_REQUEST("Pengajuan Lembur", "Permintaan kerja lembur sesuai jadwal shift & otorisasi atasan.", true),
  REIMBURSEMENT("Klaim & Reimbursement", "Klaim operasional/medis sesuai plafon kebijakan perusahaan.", true),
  DOCUMENT_REQUEST("Permintaan Dokumen HR", "Surat keterangan kerja, referensi visa, atau salinan kontrak.", true),
  HR_INQUIRY("Pertanyaan & Koreksi ke HR", "Pertanyaan kebijakan, slip gaji 09B, atau koreksi administrasi.", false),
}

enum class FormFieldType {
  TEXT,
  MULTILINE_TEXT,
  DATE,
  NUMBER,
  SELECT,
  ATTACHMENT,
}

data class FormFieldDefinition(
  val key: String,
  val label: String,
  val type: FormFieldType,
  val required: Boolean = true,
  val options: List<String> = emptyList(),
  val helperText: String? = null,
  val prefillValue: String? = null,
  val conditionalOnKey: String? = null,
  val conditionalOnValue: String? = null,
  val sensitivePrefillConsentRequired: Boolean = false,
)

data class DynamicFormSchema(
  val category: SelfServiceCategory,
  val title: String,
  val subtitle: String,
  val fields: List<FormFieldDefinition>,
  val allowsOfflineQueue: Boolean,
)

data class FormDraft(
  val draftId: String,
  val tenantId: String,
  val ownerEmployeeId: String,
  val category: SelfServiceCategory,
  val values: Map<String, String>,
  val attachmentName: String?,
  val savedAtIso: String,
)

enum class SelfServiceSubmissionStatus(val label: String) {
  DRAFT("Draf"),
  QUEUED_OFFLINE("Antre Offline (Menunggu Sinkron)"),
  SUBMITTED("Diajukan"),
  IN_APPROVAL("Menunggu Persetujuan"),
  APPROVED("Disetujui"),
  CANCELLED("Dibatalkan"),
}

data class SelfServiceSubmission(
  val id: String,
  val tenantId: String,
  val requesterEmployeeId: String,
  val requesterName: String,
  val category: SelfServiceCategory,
  val title: String,
  val summary: String,
  val fieldValues: Map<String, String>,
  val attachmentName: String?,
  val status: SelfServiceSubmissionStatus,
  val workflowInstanceId: String?,
  val submittedAtIso: String,
  val canCancel: Boolean = true,
)

data class HrHelpFaqItem(
  val id: String,
  val tenantId: String,
  val categoryLabel: String,
  val question: String,
  val answer: String,
  val policyReference: String,
  val helpfulCount: Int = 0,
)

enum class NotificationPriority(val label: String) {
  LOW("Rendah"),
  NORMAL("Normal"),
  HIGH("Tinggi"),
  MANDATORY("Wajib Kebijakan"),
}

enum class DeliveryState(val label: String) {
  DELIVERED("Terkirim"),
  DEFERRED_QUIET_HOURS("Ditunda (Jam Tenang)"),
  RETRY_PENDING("Menunggu Coba Ulang"),
  EXPIRED("Kedaluwarsa"),
}

data class SmartNotificationPreference(
  val tenantId: String,
  val employeeId: String,
  val quietHoursEnabled: Boolean = true,
  val quietHoursStartHour: Int = 21,
  val quietHoursEndHour: Int = 7,
  val attendanceReminders: Boolean = true,
  val leaveAndWorkflowAlerts: Boolean = true,
  val payrollAlerts: Boolean = true,
  val documentExpiryAlerts: Boolean = true,
  val mandatoryComplianceLocked: Boolean = true,
)

data class ProactiveReminderItem(
  val id: String,
  val tenantId: String,
  val recipientEmployeeId: String,
  val targetRoles: Set<NexRole>,
  val dedupKey: String,
  val title: String,
  val message: String,
  val categoryLabel: String,
  val priority: NotificationPriority,
  val deliveryState: DeliveryState,
  val isRead: Boolean = false,
  val isMandatoryPolicy: Boolean = false,
  val expiresAtIso: String,
  val createdAtIso: String,
  val deepLinkRoute: ExperienceRouteTarget,
  val retryCount: Int = 0,
)

data class NotificationAuditRecord(
  val id: String,
  val tenantId: String,
  val reminderId: String,
  val action: String,
  val detail: String,
  val timestampIso: String,
)

enum class SearchScopeCategory(val label: String) {
  ALL("Semua"),
  APP_FEATURE("Fitur"),
  POLICY_FAQ("Kebijakan & SOP"),
  DOCUMENT("Dokumen"),
  SUBMISSION("Pengajuan"),
  PERSONAL_INFO("Info Pribadi"),
  TEAM_INFO("Info Tim"),
}

data class SearchResultItem(
  val id: String,
  val tenantId: String,
  val category: SearchScopeCategory,
  val title: String,
  val snippet: String,
  val highlightedMatch: String,
  val relevanceScore: Int,
  val routeTarget: ExperienceRouteTarget,
  val requiredPermission: String,
  val ownerEmployeeId: String? = null,
)

enum class DocumentVerificationStatus(val label: String) {
  VERIFIED("Terverifikasi HR"),
  PENDING_REVIEW("Menunggu Verifikasi"),
  MISSING("Belum Diunggah"),
  EXPIRING_SOON("Segera Kedaluwarsa"),
  EXPIRED("Kedaluwarsa"),
}

data class DocumentChecklistEntry(
  val id: String,
  val tenantId: String,
  val ownerEmployeeId: String,
  val title: String,
  val categoryLabel: String,
  val isRequiredForCurrentProfile: Boolean,
  val requirementReason: String,
  val verificationStatus: DocumentVerificationStatus,
  val expiryDateIso: String?,
  val daysUntilExpiry: Int?,
  val versionLabel: String,
  val retentionPolicyLabel: String,
  val storageBucket: String = "employee-documents-private",
)

data class DocumentAccessAudit(
  val id: String,
  val tenantId: String,
  val documentId: String,
  val actorEmployeeId: String,
  val actorName: String,
  val action: String,
  val timestampIso: String,
)

enum class JourneyStage(val label: String) {
  ONBOARDING("Onboarding"),
  DURING_EMPLOYMENT("Masa Kerja Aktif"),
  INTERNAL_MOVEMENT("Mutasi & Perubahan Internal"),
  OFFBOARDING("Offboarding"),
}

data class JourneyMilestoneItem(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val stage: JourneyStage,
  val title: String,
  val description: String,
  val ownerLabel: String,
  val isCompleted: Boolean,
  val routeTarget: ExperienceRouteTarget,
)

data class ConnectivitySyncState(
  val isOnline: Boolean,
  val lastSyncedLabel: String,
  val queuedActionsCount: Int,
  val hasSyncConflict: Boolean = false,
  val conflictNote: String? = null,
)

data class ExperienceAnalyticsMetrics(
  val tenantId: String,
  val selfServiceAdoptionPercent: Double,
  val taskCompletionRatePercent: Double,
  val formAbandonmentRatePercent: Double,
  val avgCompletionMinutes: Double,
  val searchSuccessRatePercent: Double,
  val faqResolutionRatePercent: Double,
  val notificationEngagementPercent: Double,
  val hrTicketCount: Int,
  val repeatedSupportCount: Int,
  val methodologyNote: String,
)

data class ExperienceHubBundle(
  val context: ExperienceContext,
  val focusCards: List<DailyFocusCard>,
  val tasks: List<PersonalTaskItem>,
  val formSchemas: List<DynamicFormSchema>,
  val drafts: List<FormDraft>,
  val submissions: List<SelfServiceSubmission>,
  val faqs: List<HrHelpFaqItem>,
  val notifications: List<ProactiveReminderItem>,
  val notificationPreference: SmartNotificationPreference,
  val notificationAudit: List<NotificationAuditRecord>,
  val documents: List<DocumentChecklistEntry>,
  val documentAudits: List<DocumentAccessAudit>,
  val journeyMilestones: List<JourneyMilestoneItem>,
  val searchHistory: List<String>,
  val connectivity: ConnectivitySyncState,
  val analytics: ExperienceAnalyticsMetrics?,
)
