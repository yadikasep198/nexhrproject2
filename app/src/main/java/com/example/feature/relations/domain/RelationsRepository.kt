package com.example.feature.relations.domain

import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.relations.ErAnalyticsFilter
import com.example.feature.relations.ErCapaStatus
import com.example.feature.relations.ErCaseStatus
import com.example.feature.relations.ErCaseType
import com.example.feature.relations.ErDisciplinaryDecisionType
import com.example.feature.relations.ErHubSnapshot
import com.example.feature.relations.ErMediationStatus
import com.example.feature.relations.ErPolicySourceType
import com.example.feature.relations.ErPriority
import com.example.feature.relations.ErPrivacyMode
import com.example.feature.relations.ErSeverity
import com.example.feature.relations.ErSyncState
import com.example.feature.relations.ErTenantSettings
import kotlinx.coroutines.flow.StateFlow

data class SignedEvidenceUrlResult(
  val evidenceId: String,
  val signedUrl: String,
  val ttlSeconds: Int,
)

interface RelationsRepository {
  val snapshot: StateFlow<ErHubSnapshot>
  val syncState: StateFlow<ErSyncState>
  val realtimeState: StateFlow<RealtimeConnectionState>
  val lastSyncedAtEpochMs: StateFlow<Long?>
  val isStale: StateFlow<Boolean>

  fun attachSuspendTokenProvider(provider: (suspend () -> String?)?)
  fun updateRealtimeState(state: RealtimeConnectionState)
  fun clearForTenantSwitch(newTenantId: String)

  suspend fun refresh(
    actor: AttendanceActorContext,
    filter: ErAnalyticsFilter = ErAnalyticsFilter(),
    bearerJwt: String? = null,
    forceRefresh: Boolean = true,
  ): Result<ErHubSnapshot>

  suspend fun onRealtimeEvent(
    actor: AttendanceActorContext,
    table: String,
    eventKey: String,
    bearerJwt: String? = null,
  )

  suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: ErTenantSettings,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun submitCase(
    actor: AttendanceActorContext,
    title: String,
    summary: String,
    categoryCode: String,
    caseType: ErCaseType,
    privacyMode: ErPrivacyMode,
    severity: ErSeverity,
    priority: ErPriority,
    isWhistleblower: Boolean,
    retaliationConcern: Boolean,
    subjectEmployeeId: String?,
    bearerJwt: String? = null,
  ): Result<String>

  suspend fun transitionCase(
    actor: AttendanceActorContext,
    caseId: String,
    targetStatus: ErCaseStatus,
    decisionSummary: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun submitResolutionFeedback(
    actor: AttendanceActorContext,
    caseId: String,
    feedback: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun linkPolicyReference(
    actor: AttendanceActorContext,
    caseId: String,
    regulatoryReferenceId: String?,
    sourceType: ErPolicySourceType,
    referenceTitle: String,
    clauseNote: String,
    sourceUrl: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun createInvestigation(
    actor: AttendanceActorContext,
    caseId: String,
    scope: String,
    allegationSummary: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun addFinding(
    actor: AttendanceActorContext,
    caseId: String,
    investigationId: String,
    findingSummary: String,
    determinationStatus: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun finalizeFinding(
    actor: AttendanceActorContext,
    caseId: String,
    findingId: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun reviseFinding(
    actor: AttendanceActorContext,
    caseId: String,
    parentFindingId: String,
    findingSummary: String,
    determinationStatus: String,
    revisionReason: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun requestEvidenceUploadUrl(
    actor: AttendanceActorContext,
    caseId: String,
    filename: String,
    mimeType: String,
    sizeBytes: Long,
    description: String,
    bearerJwt: String? = null,
  ): Result<SignedEvidenceUrlResult>

  suspend fun requestEvidenceDownloadUrl(
    actor: AttendanceActorContext,
    evidenceId: String,
    bearerJwt: String? = null,
  ): Result<SignedEvidenceUrlResult>

  suspend fun createMediation(
    actor: AttendanceActorContext,
    caseId: String,
    scheduledAtIso: String,
    notes: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun updateMediationStatus(
    actor: AttendanceActorContext,
    caseId: String,
    sessionId: String,
    status: ErMediationStatus,
    notes: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun createDisciplinaryCase(
    actor: AttendanceActorContext,
    caseId: String,
    employeeId: String,
    allegationSummary: String,
    policyReferenceText: String,
    findingSummary: String,
    recommendationSummary: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun recordDisciplinaryDecision(
    actor: AttendanceActorContext,
    caseId: String,
    disciplinaryCaseId: String,
    decisionType: ErDisciplinaryDecisionType,
    decisionSummary: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun manageCapa(
    actor: AttendanceActorContext,
    kind: String,
    operation: String,
    caseId: String?,
    actionId: String?,
    title: String,
    description: String,
    status: ErCapaStatus,
    effectivenessNote: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun postMessage(
    actor: AttendanceActorContext,
    caseId: String,
    messageBody: String,
    isConfidentialInternal: Boolean,
    bearerJwt: String? = null,
  ): Result<Unit>
}
