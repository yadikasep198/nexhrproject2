package com.example.feature.compliance.domain

import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.compliance.AuditStatus
import com.example.feature.compliance.AuditSeverity
import com.example.feature.compliance.CapaStatus
import com.example.feature.compliance.ComplianceDomainCategory
import com.example.feature.compliance.ComplianceFilter
import com.example.feature.compliance.ComplianceHubSnapshot
import com.example.feature.compliance.ComplianceObligationStatus
import com.example.feature.compliance.ComplianceRecurrence
import com.example.feature.compliance.ComplianceReportType
import com.example.feature.compliance.ComplianceSyncState
import com.example.feature.compliance.ComplianceTenantSettings
import com.example.feature.compliance.PolicyAudienceScope
import com.example.feature.compliance.PolicyCategory
import com.example.feature.compliance.PolicyVersionStatus
import kotlinx.coroutines.flow.StateFlow

data class SignedComplianceUrlResult(
  val evidenceId: String,
  val signedUrl: String,
  val ttlSeconds: Int,
)

data class ComplianceReportPayload(
  val reportType: ComplianceReportType,
  val generatedAt: String,
  val headers: List<String>,
  val rows: List<List<String>>,
)

interface ComplianceRepository {
  val snapshot: StateFlow<ComplianceHubSnapshot>
  val syncState: StateFlow<ComplianceSyncState>
  val realtimeState: StateFlow<RealtimeConnectionState>
  val lastSyncedAtEpochMs: StateFlow<Long?>
  val isStale: StateFlow<Boolean>

  fun attachSuspendTokenProvider(provider: (suspend () -> String?)?)
  fun updateRealtimeState(state: RealtimeConnectionState)
  fun clearForTenantSwitch(newTenantId: String)

  suspend fun refresh(
    actor: AttendanceActorContext,
    filter: ComplianceFilter = ComplianceFilter(),
    bearerJwt: String? = null,
    forceRefresh: Boolean = true,
  ): Result<ComplianceHubSnapshot>

  suspend fun onRealtimeEvent(
    actor: AttendanceActorContext,
    table: String,
    eventKey: String,
    bearerJwt: String? = null,
  )

  suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: ComplianceTenantSettings,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun upsertObligation(
    actor: AttendanceActorContext,
    obligationId: String?,
    code: String,
    title: String,
    description: String,
    domainCategory: ComplianceDomainCategory,
    legalSourceRef: String,
    scopeType: String,
    departmentId: String?,
    branchId: String?,
    assignedEmployeeId: String?,
    recurrence: ComplianceRecurrence,
    dueDate: String,
    reminderDaysBefore: Int,
    severity: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun updateObligationStatus(
    actor: AttendanceActorContext,
    obligationId: String,
    targetStatus: ComplianceObligationStatus,
    notes: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun requestEvidenceUploadUrl(
    actor: AttendanceActorContext,
    entityType: String,
    entityId: String,
    title: String,
    filename: String,
    mimeType: String,
    sizeBytes: Long,
    bearerJwt: String? = null,
  ): Result<SignedComplianceUrlResult>

  suspend fun requestEvidenceDownloadUrl(
    actor: AttendanceActorContext,
    evidenceId: String,
    bearerJwt: String? = null,
  ): Result<SignedComplianceUrlResult>

  suspend fun upsertPolicy(
    actor: AttendanceActorContext,
    policyId: String?,
    policyCode: String,
    title: String,
    category: PolicyCategory,
    audienceScope: PolicyAudienceScope,
    departmentId: String?,
    branchId: String?,
    requiresAcknowledgment: Boolean,
    reviewCycleMonths: Int,
    summary: String,
    contentBody: String,
    changeNotes: String,
    effectiveDate: String,
    expirationDate: String?,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun publishPolicyVersion(
    actor: AttendanceActorContext,
    versionId: String,
    targetStatus: PolicyVersionStatus,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun acknowledgePolicyVersion(
    actor: AttendanceActorContext,
    versionId: String,
    note: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun registerRegulatoryChange(
    actor: AttendanceActorContext,
    regulationNumber: String,
    title: String,
    issuingInstitution: String,
    category: String,
    publicationDate: String?,
    effectiveDate: String?,
    changeSummary: String,
    affectedProcess: String,
    targetModule: String,
    impactNote: String,
    recommendedAction: String,
    dueDate: String?,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun updateRegulatoryImpact(
    actor: AttendanceActorContext,
    impactId: String,
    status: String,
    reviewNote: String,
    recommendedAction: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun upsertAudit(
    actor: AttendanceActorContext,
    auditId: String?,
    auditCode: String,
    title: String,
    auditType: String,
    scopeSummary: String,
    departmentId: String?,
    branchId: String?,
    scheduledDate: String,
    status: AuditStatus,
    summaryNotes: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun createFindingAndCapa(
    actor: AttendanceActorContext,
    auditId: String,
    title: String,
    description: String,
    severity: AuditSeverity,
    ownerEmployeeId: String?,
    dueDate: String?,
    capaTitle: String,
    capaActionPlan: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun transitionCapa(
    actor: AttendanceActorContext,
    capaId: String,
    targetStatus: CapaStatus,
    notes: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun processAlerts(
    actor: AttendanceActorContext,
    bearerJwt: String? = null,
  ): Result<Int>

  suspend fun fetchAuthorizedReport(
    actor: AttendanceActorContext,
    reportType: ComplianceReportType,
    bearerJwt: String? = null,
  ): Result<ComplianceReportPayload>
}
