package com.example.feature.documents.domain

import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.documents.ContractCategory
import com.example.feature.documents.ContractStatus
import com.example.feature.documents.DocVerificationStatus
import com.example.feature.documents.DocumentTenantSettings
import com.example.feature.documents.DocumentsFilter
import com.example.feature.documents.DocumentsHubSnapshot
import com.example.feature.documents.DocumentsSyncState
import com.example.feature.documents.RenewalRecommendation
import kotlinx.coroutines.flow.StateFlow

data class SignedDocumentUrlResult(
  val entityId: String,
  val signedUrl: String,
  val ttlSeconds: Int,
  val versionNumber: Int = 1,
)

interface DocumentsRepository {
  val snapshot: StateFlow<DocumentsHubSnapshot>
  val syncState: StateFlow<DocumentsSyncState>
  val realtimeState: StateFlow<RealtimeConnectionState>
  val lastSyncedAtEpochMs: StateFlow<Long?>
  val isStale: StateFlow<Boolean>

  fun attachSuspendTokenProvider(provider: (suspend () -> String?)?)
  fun updateRealtimeState(state: RealtimeConnectionState)
  fun clearForTenantSwitch(newTenantId: String)

  suspend fun refresh(
    actor: AttendanceActorContext,
    filter: DocumentsFilter = DocumentsFilter(),
    bearerJwt: String? = null,
    forceRefresh: Boolean = true,
  ): Result<DocumentsHubSnapshot>

  suspend fun onRealtimeEvent(
    actor: AttendanceActorContext,
    table: String,
    eventKey: String,
    bearerJwt: String? = null,
  )

  suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: DocumentTenantSettings,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun manageCategory(
    actor: AttendanceActorContext,
    code: String,
    name: String,
    isSensitive: Boolean,
    requiresExpiry: Boolean,
    defaultReminderDays: Int,
    isMandatoryDefault: Boolean,
    description: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun requestUploadUrl(
    actor: AttendanceActorContext,
    documentId: String?,
    ownerEmployeeId: String?,
    categoryId: String?,
    title: String,
    description: String,
    documentNumber: String,
    tags: List<String>,
    expiryDate: String?,
    filename: String,
    mimeType: String,
    sizeBytes: Long,
    changeReason: String,
    bearerJwt: String? = null,
  ): Result<SignedDocumentUrlResult>

  suspend fun requestDownloadUrl(
    actor: AttendanceActorContext,
    entityType: String,
    entityId: String,
    bearerJwt: String? = null,
  ): Result<SignedDocumentUrlResult>

  suspend fun verifyDocument(
    actor: AttendanceActorContext,
    documentId: String,
    decision: DocVerificationStatus,
    notes: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun retentionAction(
    actor: AttendanceActorContext,
    documentId: String,
    actionType: String,
    reason: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun processExpirationReminders(
    actor: AttendanceActorContext,
    bearerJwt: String? = null,
  ): Result<Int>

  suspend fun upsertContract(
    actor: AttendanceActorContext,
    contractId: String?,
    employeeId: String,
    contractNumber: String,
    category: ContractCategory,
    startDate: String,
    endDate: String?,
    positionTitle: String,
    locationLabel: String,
    termsSummary: String,
    durationMonths: Int?,
    probationEndDate: String?,
    pkwtSequenceNo: Int,
    regulatoryReferenceId: String?,
    legalReviewRequired: Boolean,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun transitionContract(
    actor: AttendanceActorContext,
    contractId: String,
    targetStatus: ContractStatus,
    decision: String,
    stepRole: String,
    notes: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun createAmendment(
    actor: AttendanceActorContext,
    contractId: String,
    amendmentNumber: String,
    reason: String,
    changedClause: String,
    previousValue: String,
    newValue: String,
    effectiveDate: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun requestSignature(
    actor: AttendanceActorContext,
    contractId: String,
    signatoryName: String,
    signatoryRole: String,
    providerCode: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun recordRenewal(
    actor: AttendanceActorContext,
    originalContractId: String,
    recommendation: RenewalRecommendation,
    hrNote: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun generateFromTemplate(
    actor: AttendanceActorContext,
    templateId: String,
    employeeId: String,
    documentNumber: String,
    effectiveDate: String,
    signatoryName: String,
    bearerJwt: String? = null,
  ): Result<String>
}
