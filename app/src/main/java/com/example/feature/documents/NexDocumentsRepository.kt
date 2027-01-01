package com.example.feature.documents

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.documents.domain.DocumentsRepository
import com.example.feature.documents.domain.SignedDocumentUrlResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * NEXHR PHASE 03L — SUPABASE-FIRST DOCUMENTS & CONTRACT REPOSITORY
 * Fail-closed, tenant-switch cache wipe, safe Realtime status tables only.
 */
class NexDocumentsRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) : DocumentsRepository {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(DocumentsHubSnapshot())
  override val snapshot: StateFlow<DocumentsHubSnapshot> = _snapshot.asStateFlow()

  private val _syncState = MutableStateFlow<DocumentsSyncState>(DocumentsSyncState.Idle)
  override val syncState: StateFlow<DocumentsSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  override val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  override val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var hasLoadedOnce: Boolean = false
  @Volatile private var lastFilter: DocumentsFilter = DocumentsFilter()

  override fun attachSuspendTokenProvider(provider: (suspend () -> String?)?) {
    if (provider != null) suspendAccessTokenProvider = provider
  }

  override fun updateRealtimeState(state: RealtimeConnectionState) {
    _realtimeState.value = state
    if (
      _lastSyncedAtEpochMs.value != null &&
      state in setOf(
        RealtimeConnectionState.RECONNECTING,
        RealtimeConnectionState.ERROR,
        RealtimeConnectionState.DISCONNECTED,
      )
    ) {
      _isStale.value = true
    }
  }

  override fun clearForTenantSwitch(newTenantId: String) {
    guardTenantCache(newTenantId)
  }

  private fun guardTenantCache(tenantId: String) {
    val prev = cachedTenantId
    if (prev != null && prev != tenantId) {
      _snapshot.value = DocumentsHubSnapshot()
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
      lastRealtimeEventKey = null
      hasLoadedOnce = false
      lastFilter = DocumentsFilter()
      _syncState.value = DocumentsSyncState.Idle
    }
    cachedTenantId = tenantId
  }

  private suspend fun resolveBearerJwt(explicit: String?): String? {
    if (!explicit.isNullOrBlank()) return explicit
    val susp = suspendAccessTokenProvider?.invoke()
    if (!susp.isNullOrBlank()) return susp
    return accessTokenProvider?.invoke()?.takeIf(String::isNotBlank)
  }

  private suspend fun invokeGateway(
    actor: AttendanceActorContext,
    action: String,
    extra: JSONObject = JSONObject(),
    bearerJwt: String? = null,
  ): Result<JSONObject> {
    guardTenantCache(actor.tenantId)
    if (!configProvider().isConfigured) {
      val msg = "BLOCKED_NOT_CONFIGURED: Supabase belum dikonfigurasi."
      _syncState.value = DocumentsSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = DocumentsSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(SecurityException(msg))
    }
    return try {
      val res = remoteDataSource.callAction(
        bearerJwt = jwt,
        action = action,
        tenantId = actor.tenantId,
        extra = extra,
      )
      Result.success(res)
    } catch (ce: CancellationException) {
      throw ce
    } catch (t: Throwable) {
      val msg = t.message ?: "Koneksi ke server Dokumen & Kontrak terputus."
      _syncState.value = DocumentsSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  override suspend fun refresh(
    actor: AttendanceActorContext,
    filter: DocumentsFilter,
    bearerJwt: String?,
    forceRefresh: Boolean,
  ): Result<DocumentsHubSnapshot> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    if (!forceRefresh && hasLoadedOnce && filter == lastFilter && !_isStale.value) {
      return@withLock Result.success(_snapshot.value)
    }
    _syncState.value = DocumentsSyncState.Loading
    val res = invokeGateway(actor, "doc_bootstrap", DocumentsGatewayPayloads.filterPayload(filter), bearerJwt)
    return@withLock res.mapCatching { json ->
      val parsed = DocumentsRemoteMapper.parseSnapshot(json)
      _snapshot.value = parsed
      _lastSyncedAtEpochMs.value = clockEpochMs()
      _isStale.value = false
      hasLoadedOnce = true
      lastFilter = filter
      _syncState.value = DocumentsSyncState.Success(parsed.syncedAt)
      parsed
    }
  }

  override suspend fun onRealtimeEvent(
    actor: AttendanceActorContext,
    table: String,
    eventKey: String,
    bearerJwt: String?,
  ) {
    if (table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE && table !in SupabaseRealtimeClient.DOCUMENTS_TABLES) return
    if (!hasLoadedOnce || lastRealtimeEventKey == eventKey) return
    lastRealtimeEventKey = eventKey
    refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
  }

  private suspend fun mutateAndRefresh(actor: AttendanceActorContext, action: String, payload: JSONObject, bearerJwt: String?): Result<Unit> {
    val res = invokeGateway(actor, action, payload, bearerJwt)
    if (res.isFailure) return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Gagal memproses permintaan."))
    return refresh(actor, lastFilter, bearerJwt, forceRefresh = true).map { }
  }

  override suspend fun upsertSettings(actor: AttendanceActorContext, settings: DocumentTenantSettings, bearerJwt: String?) =
    mutateAndRefresh(actor, "doc_upsert_settings", DocumentsGatewayPayloads.settingsPayload(settings), bearerJwt)

  override suspend fun manageCategory(actor: AttendanceActorContext, code: String, name: String, isSensitive: Boolean, requiresExpiry: Boolean, defaultReminderDays: Int, isMandatoryDefault: Boolean, description: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "doc_manage_category", DocumentsGatewayPayloads.categoryPayload(code, name, isSensitive, requiresExpiry, defaultReminderDays, isMandatoryDefault, description), bearerJwt)

  override suspend fun requestUploadUrl(actor: AttendanceActorContext, documentId: String?, ownerEmployeeId: String?, categoryId: String?, title: String, description: String, documentNumber: String, tags: List<String>, expiryDate: String?, filename: String, mimeType: String, sizeBytes: Long, changeReason: String, bearerJwt: String?): Result<SignedDocumentUrlResult> {
    val res = invokeGateway(actor, "doc_upload_url", DocumentsGatewayPayloads.uploadUrlPayload(documentId, ownerEmployeeId, categoryId, title, description, documentNumber, tags, expiryDate, filename, mimeType, sizeBytes, changeReason), bearerJwt)
    return res.mapCatching { j ->
      refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
      SignedDocumentUrlResult(j.optString("document_id"), j.optString("signed_upload_url"), j.optInt("ttl_seconds", 120), j.optInt("version_number", 1))
    }
  }

  override suspend fun requestDownloadUrl(actor: AttendanceActorContext, entityType: String, entityId: String, bearerJwt: String?): Result<SignedDocumentUrlResult> {
    val res = invokeGateway(actor, "doc_download_url", DocumentsGatewayPayloads.downloadUrlPayload(entityType, entityId), bearerJwt)
    return res.mapCatching { j ->
      SignedDocumentUrlResult(j.optString("entity_id", entityId), j.optString("signed_download_url"), j.optInt("ttl_seconds", 120))
    }
  }

  override suspend fun verifyDocument(actor: AttendanceActorContext, documentId: String, decision: DocVerificationStatus, notes: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "doc_verify", DocumentsGatewayPayloads.verifyPayload(documentId, decision, notes), bearerJwt)

  override suspend fun retentionAction(actor: AttendanceActorContext, documentId: String, actionType: String, reason: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "doc_retention_action", DocumentsGatewayPayloads.retentionPayload(documentId, actionType, reason), bearerJwt)

  override suspend fun processExpirationReminders(actor: AttendanceActorContext, bearerJwt: String?): Result<Int> {
    val res = invokeGateway(actor, "doc_process_reminders", JSONObject(), bearerJwt)
    return res.mapCatching { it.optInt("reminders_sent", 0) }
  }

  override suspend fun upsertContract(actor: AttendanceActorContext, contractId: String?, employeeId: String, contractNumber: String, category: ContractCategory, startDate: String, endDate: String?, positionTitle: String, locationLabel: String, termsSummary: String, durationMonths: Int?, probationEndDate: String?, pkwtSequenceNo: Int, regulatoryReferenceId: String?, legalReviewRequired: Boolean, bearerJwt: String?) =
    mutateAndRefresh(actor, "contract_upsert", DocumentsGatewayPayloads.contractUpsertPayload(contractId, employeeId, contractNumber, category, startDate, endDate, positionTitle, locationLabel, termsSummary, durationMonths, probationEndDate, pkwtSequenceNo, regulatoryReferenceId, legalReviewRequired), bearerJwt)

  override suspend fun transitionContract(actor: AttendanceActorContext, contractId: String, targetStatus: ContractStatus, decision: String, stepRole: String, notes: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "contract_transition", DocumentsGatewayPayloads.contractTransitionPayload(contractId, targetStatus, decision, stepRole, notes), bearerJwt)

  override suspend fun createAmendment(actor: AttendanceActorContext, contractId: String, amendmentNumber: String, reason: String, changedClause: String, previousValue: String, newValue: String, effectiveDate: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "contract_amendment", DocumentsGatewayPayloads.amendmentPayload(contractId, amendmentNumber, reason, changedClause, previousValue, newValue, effectiveDate), bearerJwt)

  override suspend fun requestSignature(actor: AttendanceActorContext, contractId: String, signatoryName: String, signatoryRole: String, providerCode: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "contract_request_signature", DocumentsGatewayPayloads.signaturePayload(contractId, signatoryName, signatoryRole, providerCode), bearerJwt)

  override suspend fun recordRenewal(actor: AttendanceActorContext, originalContractId: String, recommendation: RenewalRecommendation, hrNote: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "contract_renewal", DocumentsGatewayPayloads.renewalPayload(originalContractId, recommendation, hrNote), bearerJwt)

  override suspend fun generateFromTemplate(actor: AttendanceActorContext, templateId: String, employeeId: String, documentNumber: String, effectiveDate: String, signatoryName: String, bearerJwt: String?): Result<String> {
    val res = invokeGateway(actor, "doc_generate_from_template", DocumentsGatewayPayloads.generateTemplatePayload(templateId, employeeId, documentNumber, effectiveDate, signatoryName), bearerJwt)
    return res.mapCatching { it.optString("preview", "") }
  }
}
