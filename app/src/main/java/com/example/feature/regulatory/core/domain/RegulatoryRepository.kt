package com.example.feature.regulatory.core.domain

interface RegulatoryAnalysisService {
  /**
   * Provider-agnostic backend AI analysis trigger.
   * Must NEVER fabricate legal interpretations or mock AI responses on-device.
   */
  suspend fun requestPreliminaryAnalysis(
    context: RegulatoryContext,
    source: RegulatorySourceRecord,
  ): Result<RegulatoryAnalysisRecord>
}

class UnavailableBackendAnalysisService : RegulatoryAnalysisService {
  override suspend fun requestPreliminaryAnalysis(
    context: RegulatoryContext,
    source: RegulatorySourceRecord,
  ): Result<RegulatoryAnalysisRecord> =
    Result.failure(
      UnsupportedOperationException(
        "Layanan analisis AI server-side belum terhubung (status: BLOCKED). Gunakan tinjauan manual reviewer berwenang."
      )
    )
}

interface RegulatoryRepository {
  suspend fun loadDashboardMetrics(context: RegulatoryContext, asOfDateIso: String = "2026-12-27"): Result<RegulatoryDashboardMetrics>
  suspend fun loadSources(context: RegulatoryContext, category: RegulatoryCategory? = null): Result<List<RegulatorySourceRecord>>
  suspend fun registerManualSource(
    context: RegulatoryContext,
    regulationNumber: String,
    title: String,
    institution: String,
    category: RegulatoryCategory,
    effectiveDateIso: String,
    officialSourceUrl: String?,
    documentReference: String,
  ): Result<RegulatorySourceRecord>
  suspend fun verifySource(
    context: RegulatoryContext,
    sourceId: String,
    targetStatus: VerificationStatus,
  ): Result<RegulatorySourceRecord>
  suspend fun recordManualChangeEvent(
    context: RegulatoryContext,
    sourceId: String,
    changeSummary: String,
  ): Result<RegulatoryChangeEvent>
  suspend fun loadChangeEvents(context: RegulatoryContext): Result<List<RegulatoryChangeEvent>>
  suspend fun loadAnalyses(context: RegulatoryContext, sourceId: String? = null): Result<List<RegulatoryAnalysisRecord>>
  suspend fun loadImpacts(context: RegulatoryContext): Result<List<RegulatoryImpactAssessment>>
  suspend fun updateImpactStatus(
    context: RegulatoryContext,
    impactId: String,
    newStatus: ImpactReviewStatus,
  ): Result<RegulatoryImpactAssessment>
  suspend fun loadActions(context: RegulatoryContext): Result<List<RegulatoryActionItem>>
  suspend fun addActionComment(context: RegulatoryContext, actionId: String, body: String): Result<RegulatoryActionItem>
  suspend fun toggleActionChecklist(context: RegulatoryContext, actionId: String, index: Int): Result<RegulatoryActionItem>
  suspend fun approveAction(context: RegulatoryContext, actionId: String): Result<RegulatoryActionItem>
  suspend fun loadNotifications(context: RegulatoryContext): Result<List<RegulatoryNotificationItem>>
  suspend fun loadAuditLogs(context: RegulatoryContext): Result<List<RegulatoryAuditEntry>>
}
