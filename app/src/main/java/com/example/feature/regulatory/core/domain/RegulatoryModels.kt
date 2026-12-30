package com.example.feature.regulatory.core.domain

enum class RegulatoryCategory(val label: String) {
  KETENAGAKERJAAN("Ketenagakerjaan"),
  PENGUPAHAN("Pengupahan"),
  PPH_21("PPh 21"),
  BPJS_KESEHATAN("BPJS Kesehatan"),
  BPJS_KETENAGAKERJAAN("BPJS Ketenagakerjaan"),
  THR("THR"),
  CUTI_ISTIRAHAT("Cuti dan istirahat"),
  PKWT_PKWTT("PKWT dan PKWTT"),
  WAKTU_KERJA_LEMBUR("Waktu kerja dan lembur"),
  PHK("Pemutusan hubungan kerja"),
  PERLINDUNGAN_DATA_PRIBADI("Perlindungan data pribadi"),
  PERSELISIHAN_HI("Perselisihan hubungan industrial"),
}

enum class RegulationStatus(val label: String) {
  ACTIVE("Berlaku"),
  AMENDED("Diubah Sebagian"),
  REPLACED("Digantikan"),
  REVOKED("Dicabut"),
  DRAFT("Rancangan"),
}

enum class VerificationStatus(val label: String) {
  PENDING_VERIFICATION("Menunggu Verifikasi"),
  MANUALLY_REVIEWED("Ditinjau Manual"),
  VERIFIED("Terverifikasi"),
  NEEDS_REVERIFICATION("Perlu Verifikasi Ulang"),
}

enum class MonitoringMode(val label: String) {
  MANUAL_ONLY("Monitoring Manual (Otomatis Belum Aktif)"),
  AUTO_BACKEND_NOT_CONFIGURED("Otomatis: Not Configured"),
}

enum class RegulatoryRelationType(val label: String) {
  ORIGINAL("Asli"),
  AMENDS("Mengubah"),
  AMENDED_BY("Diubah oleh"),
  REPLACES("Menggantikan"),
  REPLACED_BY("Digantikan oleh"),
  REVOKES("Mencabut"),
  REVOKED_BY("Dicabut oleh"),
  IMPLEMENTS("Melaksanakan"),
}

enum class ImpactReviewStatus(val label: String) {
  BELUM_DINILAI("Belum Dinilai"),
  PERLU_DITINJAU("Perlu Ditinjau"),
  PERLU_TINDAKAN("Perlu Tindakan"),
  DALAM_PROSES("Dalam Proses"),
  SELESAI_DIVERIFIKASI("Selesai Diverifikasi"),
  TIDAK_RELEVAN("Tidak Relevan"),
}

enum class ActionPriority(val label: String) {
  LOW("Rendah"),
  MEDIUM("Sedang"),
  HIGH("Tinggi"),
  CRITICAL("Kritis"),
}

enum class AnalysisHumanStatus(val label: String) {
  PRELIMINARY_UNVERIFIED("Analisis Awal — Belum Diverifikasi Hukum"),
  REVIEWED_WITH_NOTES("Ditinjau Reviewer Internal"),
  REJECTED("Ditolak / Tidak Akurat"),
}

data class RegulatoryVersionRecord(
  val id: String,
  val sourceId: String,
  val versionLabel: String,
  val summaryOfChange: String,
  val effectiveDateIso: String,
  val expirationOrReplacementDateIso: String? = null,
  val status: RegulationStatus,
  val documentReference: String,
  val recordedAtIso: String,
  val isCurrent: Boolean,
)

data class RegulatoryRelationshipRecord(
  val id: String,
  val sourceId: String,
  val relatedRegulationNumber: String,
  val relationType: RegulatoryRelationType,
  val note: String,
)

/**
 * Global regulatory source record (NOT duplicated per tenant).
 * Never invent official URLs or claim verified status before checking origin & document text.
 */
data class RegulatorySourceRecord(
  val id: String,
  val regulationNumber: String,
  val title: String,
  val issuingInstitution: String,
  val category: RegulatoryCategory,
  val officialSourceUrl: String?,
  val publicationDateIso: String?,
  val effectiveDateIso: String,
  val expirationDateIso: String? = null,
  val currentStatus: RegulationStatus,
  val versionLabel: String,
  val documentReference: String,
  val verificationStatus: VerificationStatus,
  val lastVerifiedAtIso: String?,
  val reviewerName: String?,
  val monitoringMode: MonitoringMode = MonitoringMode.MANUAL_ONLY,
  val affectedModules: Set<String> = emptySet(),
  val versions: List<RegulatoryVersionRecord> = emptyList(),
  val relationships: List<RegulatoryRelationshipRecord> = emptyList(),
  val changeHistory: List<String> = emptyList(),
)

data class RegulatoryChangeEvent(
  val id: String,
  val sourceId: String,
  val regulationNumber: String,
  val changeSummary: String,
  val detectedAtIso: String,
  val detectionSource: String, // e.g., "Input Manual Reviewer"
  val isAutoDetected: Boolean = false,
  val requiresReview: Boolean = true,
)

/**
 * AI-assisted analysis record carrying full traceability & explicit non-certification disclaimer.
 */
data class RegulatoryAnalysisRecord(
  val id: String,
  val sourceId: String,
  val regulationNumber: String,
  val regulationVersion: String,
  val documentReference: String,
  val articleReference: String,
  val summaryPlainLanguage: String,
  val keyProvisions: List<String>,
  val potentialObligationChanges: List<String>,
  val potentiallyAffectedModules: Set<String>,
  val suggestedLegalQuestions: List<String>,
  val analyzedAtIso: String,
  val confidenceLabel: String,
  val limitations: String,
  val humanVerificationStatus: AnalysisHumanStatus = AnalysisHumanStatus.PRELIMINARY_UNVERIFIED,
  val isPreliminaryOnly: Boolean = true,
)

/**
 * Tenant-scoped private company impact assessment (strictly isolated by tenantId).
 */
data class RegulatoryImpactAssessment(
  val id: String,
  val tenantId: String,
  val sourceId: String,
  val regulationNumber: String,
  val category: RegulatoryCategory,
  val affectedBusinessProcess: String,
  val targetModule: String, // "PAYROLL", "HR", "ATTENDANCE", "SUPERVISOR", "TENANT_ADMIN", "MANAGER"
  val currentCompanyPolicyRef: String,
  val potentialDiscrepancy: String,
  val requiredReviewNote: String,
  val recommendedAction: String,
  val responsibleRole: String,
  val dueDateIso: String?,
  val status: ImpactReviewStatus,
  val hasSufficientEvidence: Boolean = false,
  val updatedAtIso: String,
)

data class RegulatoryActionItem(
  val id: String,
  val tenantId: String,
  val sourceId: String,
  val regulationNumber: String,
  val title: String,
  val stageLabel: String, // Publikasi / Analisis AI / Review Hukum / Kebijakan / Approval
  val assignedReviewer: String,
  val priority: ActionPriority,
  val dueDateIso: String,
  val checklist: List<Pair<String, Boolean>>,
  val supportingDocRef: String?,
  val comments: List<RegulatoryReviewComment>,
  val isApproved: Boolean = false,
  val updatedAtIso: String,
)

data class RegulatoryReviewComment(
  val id: String,
  val authorName: String,
  val authorRole: String,
  val body: String,
  val createdAtIso: String,
)

data class RegulatoryNotificationItem(
  val id: String,
  val tenantId: String,
  val title: String,
  val message: String,
  val targetModule: String,
  val createdAtIso: String,
  val isRead: Boolean = false,
)

data class RegulatoryAuditEntry(
  val id: String,
  val tenantId: String?,
  val action: String,
  val targetSummary: String,
  val actorName: String,
  val actorRole: String,
  val timestampIso: String,
)

/** Real counts computed strictly from repository records — ZERO invented compliance percentages. */
data class RegulatoryDashboardMetrics(
  val totalRegistered: Int,
  val verifiedCount: Int,
  val pendingVerificationCount: Int,
  val recentlyChangedCount: Int,
  val requiringReviewCount: Int,
  val openActionsCount: Int,
  val completedReviewsCount: Int,
  val upcomingEffectiveCount: Int,
  val isPreviewData: Boolean = true,
)
