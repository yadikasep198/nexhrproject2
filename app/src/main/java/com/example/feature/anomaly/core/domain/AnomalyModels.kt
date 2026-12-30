package com.example.feature.anomaly.core.domain

import com.example.core.model.NexRole

enum class AnomalyCategory(val label: String) {
  ATTENDANCE("Absensi & Lokasi"),
  OVERTIME("Overtime / Lembur"),
  PAYROLL("Payroll & Komponen"),
  WORKFLOW("Workflow & Persetujuan"),
  ADMIN_SECURITY("Administratif & Akses"),
  DATA_QUALITY("Kualitas Data"),
}

/**
 * Potential operational, compliance, or financial impact of an anomaly.
 * Distinct from Risk Score (priority) and Confidence (evidence certainty).
 */
enum class AnomalySeverity(val label: String, val weight: Int) {
  INFORMATIONAL("Informasional", 10),
  LOW("Rendah", 25),
  MEDIUM("Sedang", 50),
  HIGH("Tinggi", 75),
  CRITICAL("Kritis", 95),
}

/**
 * Strength of evidence / certainty of detection based on available data quality.
 * Must NEVER be conflated with Severity or Risk Score.
 */
enum class EvidenceConfidenceLevel(val label: String) {
  INSUFFICIENT_DATA("Data Belum Memadai"),
  LOW("Keyakinan Rendah"),
  MODERATE("Keyakinan Sedang"),
  HIGH("Keyakinan Tinggi"),
}

enum class DetectionMethodType(val label: String) {
  RULE_BASED("Berbasis Aturan Terversi"),
  STATISTICAL_MAD("Statistik (MAD / Deviasi Historis)"),
  STATISTICAL_IQR("Statistik (IQR / Rentang Kuartil)"),
  PATTERN_SEQUENCE("Pola & Urutan Kejadian"),
  DUPLICATE_CHECK("Deteksi Duplikasi Idempoten"),
  DATA_QUALITY_GUARD("Validasi Kualitas Data"),
}

enum class InvestigationStatus(val label: String, val isOpen: Boolean) {
  NEW("Baru", true),
  ACKNOWLEDGED("Diterima", true),
  UNDER_REVIEW("Sedang Ditinjau", true),
  AWAITING_INFO("Menunggu Informasi", true),
  ESCALATED("Dieskalasi", true),
  RESOLVED("Selesai Diverifikasi", false),
  FALSE_POSITIVE("False Positive", false),
  CLOSED("Ditutup", false),
}

enum class SensitivityScope(val label: String) {
  OPERATIONAL_AGGREGATE("Ringkasan Operasional / Agregat"),
  HR_INVESTIGATION("Kasus Investigasi HR"),
  PAYROLL_TRACE("Jejak & Anomali Payroll"),
  ADMIN_SECURITY("Keamanan & Konfigurasi Tenant"),
}

data class RawOperationalEvent(
  val eventId: String,
  val tenantId: String,
  val idempotencyKey: String,
  val category: AnomalyCategory,
  val sourceModule: String,
  val sourceRecordId: String,
  val occurredAtIso: String,
  val timezoneOffset: String = "+07:00",
  val actorId: String?,
  val actorLabel: String?,
  val departmentId: String? = null,
  val branchId: String? = null,
  val numericValue: Double? = null,
  val baselineHint: Double? = null,
  val attributes: Map<String, String> = emptyMap(),
)

data class NormalizedOperationalEvent(
  val eventId: String,
  val tenantId: String,
  val idempotencyKey: String,
  val category: AnomalyCategory,
  val sourceModule: String,
  val sourceRecordId: String,
  val utcTimestampIso: String,
  val utcEpochMinutes: Long,
  val actorId: String,
  val actorLabel: String,
  val departmentId: String?,
  val branchId: String?,
  val numericValue: Double?,
  val attributes: Map<String, String>,
  val qualityIssues: List<String> = emptyList(),
) {
  val isEligibleForAnalysis: Boolean get() = qualityIssues.isEmpty()
}

data class DataQualityValidationResult(
  val totalEventsInspected: Int,
  val validEventsCount: Int,
  val duplicateEventsSkipped: Int,
  val incompleteOrMalformedCount: Int,
  val issuesSummary: List<String>,
) {
  val completenessRatio: Double
    get() = if (totalEventsInspected == 0) 1.0 else validEventsCount.toDouble() / totalEventsInspected.toDouble()
}

data class AnomalyRuleConfig(
  val ruleId: String,
  val tenantId: String,
  val version: String,
  val category: AnomalyCategory,
  val title: String,
  val description: String,
  val method: DetectionMethodType,
  val thresholdValue: Double,
  val thresholdUnit: String,
  val isEnabled: Boolean = true,
  val lastUpdatedBy: String = "System Default",
  val lastUpdatedAtIso: String = "2026-12-27T08:00:00Z",
)

data class AnomalyEvidenceRef(
  val id: String,
  val sourceTable: String,
  val sourceRecordId: String,
  val summary: String,
  val capturedAtIso: String,
  val snapshotHash: String? = null,
)

data class AnomalyFinding(
  val id: String,
  val tenantId: String,
  val idempotencyKey: String,
  val category: AnomalyCategory,
  val sensitivityScope: SensitivityScope,
  val title: String,
  val explanation: String,
  val limitations: String,
  val ruleId: String,
  val ruleVersion: String,
  val detectionMethod: DetectionMethodType,
  val detectionTimestampIso: String,
  val severity: AnomalySeverity,
  val riskScore: Int, // 0..100 inspection priority
  val confidenceScore: Double, // 0.0..1.0 evidence certainty
  val confidenceLevel: EvidenceConfidenceLevel,
  val riskFactorBreakdown: List<String>,
  val affectedProcess: String,
  val departmentId: String? = null,
  val branchId: String? = null,
  val subjectRefMasked: String? = null,
  val sourceEventIds: List<String>,
  val evidenceRefs: List<AnomalyEvidenceRef>,
  val status: InvestigationStatus = InvestigationStatus.NEW,
  val assignedToName: String? = null,
  val assignedRole: NexRole? = null,
  val resolutionReason: String? = null,
)

data class InvestigationNote(
  val id: String,
  val findingId: String,
  val tenantId: String,
  val authorEmployeeId: String,
  val authorName: String,
  val authorRole: NexRole,
  val body: String,
  val createdAtIso: String,
)

data class InvestigationStatusChange(
  val id: String,
  val findingId: String,
  val tenantId: String,
  val fromStatus: InvestigationStatus,
  val toStatus: InvestigationStatus,
  val actorEmployeeId: String,
  val actorName: String,
  val actorRole: NexRole,
  val reason: String,
  val changedAtIso: String,
)

data class AnomalyAuditEntry(
  val id: String,
  val tenantId: String,
  val actorEmployeeId: String,
  val actorName: String,
  val actorRole: NexRole,
  val action: String,
  val targetId: String,
  val detail: String,
  val timestampIso: String,
)

data class AnomalyDetectionRun(
  val runId: String,
  val tenantId: String,
  val rulePackVersion: String,
  val startedAtIso: String,
  val durationMs: Long,
  val eventsScanned: Int,
  val duplicatesSkipped: Int,
  val dataQualityFailures: Int,
  val findingsProduced: Int,
  val deadLetterCount: Int,
  val mlModelStatus: String,
  val statusLabel: String,
)

data class AnomalyEvaluationMetrics(
  val tenantId: String,
  val totalReviewedCount: Int,
  val falsePositiveCount: Int,
  val measuredFalsePositiveRatePercent: Double,
  val precisionStatusLabel: String,
  val recallStatusLabel: String,
  val reviewCompletionRatePercent: Double,
  val avgInvestigationHours: Double,
  val ruleCoverageNote: String,
)

data class AnomalyFilterState(
  val category: AnomalyCategory? = null,
  val severity: AnomalySeverity? = null,
  val status: InvestigationStatus? = null,
  val departmentId: String? = null,
  val branchId: String? = null,
  val query: String = "",
)

data class AnomalyDashboardSummary(
  val totalFindings: Int,
  val openFindings: Int,
  val highOrCriticalFindings: Int,
  val dataQualityIssuesCount: Int,
  val byCategory: Map<AnomalyCategory, Int>,
  val byStatus: Map<InvestigationStatus, Int>,
  val latestRun: AnomalyDetectionRun,
  val evaluationMetrics: AnomalyEvaluationMetrics,
  val aggregateDepartmentInsights: Map<String, Int>,
)

data class AnomalyHubBundle(
  val summary: AnomalyDashboardSummary,
  val findings: List<AnomalyFinding>,
  val notesByFinding: Map<String, List<InvestigationNote>>,
  val historyByFinding: Map<String, List<InvestigationStatusChange>>,
  val rules: List<AnomalyRuleConfig>,
  val runs: List<AnomalyDetectionRun>,
  val auditLogs: List<AnomalyAuditEntry>,
  val isAggregateOnlyView: Boolean,
)
