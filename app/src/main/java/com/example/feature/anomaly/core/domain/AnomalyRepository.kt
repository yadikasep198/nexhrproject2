package com.example.feature.anomaly.core.domain

import com.example.core.model.NexRole

interface AnomalyRepository {
  suspend fun loadHub(
    context: AnomalyContext,
    filter: AnomalyFilterState = AnomalyFilterState(),
  ): Result<AnomalyHubBundle>

  suspend fun runIncrementalDetection(
    context: AnomalyContext,
    rawEvents: List<RawOperationalEvent>,
    idempotencyKey: String,
  ): Result<AnomalyDetectionRun>

  suspend fun assignFinding(
    context: AnomalyContext,
    findingId: String,
    assigneeName: String,
    assigneeRole: NexRole,
    reason: String,
  ): Result<AnomalyFinding>

  suspend fun transitionFindingStatus(
    context: AnomalyContext,
    findingId: String,
    targetStatus: InvestigationStatus,
    reason: String,
  ): Result<AnomalyFinding>

  suspend fun addInvestigationNote(
    context: AnomalyContext,
    findingId: String,
    noteBody: String,
  ): Result<InvestigationNote>

  suspend fun updateRuleConfig(
    context: AnomalyContext,
    ruleId: String,
    newThreshold: Double,
    isEnabled: Boolean,
    auditReason: String,
  ): Result<AnomalyRuleConfig>
}
