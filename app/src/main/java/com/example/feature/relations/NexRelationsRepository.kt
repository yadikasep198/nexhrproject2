package com.example.feature.relations

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.relations.domain.RelationsRepository
import com.example.feature.relations.domain.SignedEvidenceUrlResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * NEXHR PHASE 03K — SUPABASE-FIRST EMPLOYEE RELATIONS REPOSITORY
 *
 * Production invariants:
 * - Supabase PostgreSQL & private Storage (`er-case-evidence`) are single source of truth.
 * - STRICT FAIL-CLOSED: zero mock fallback.
 * - Tenant-switch cache wipe via guardTenantCache().
 * - Realtime refreshes ONLY on safe metadata tables (RELATIONS_TABLES).
 */
class NexRelationsRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) : RelationsRepository {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(ErHubSnapshot())
  override val snapshot: StateFlow<ErHubSnapshot> = _snapshot.asStateFlow()

  private val _syncState = MutableStateFlow<ErSyncState>(ErSyncState.Idle)
  override val syncState: StateFlow<ErSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  override val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  override val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var hasLoadedOnce: Boolean = false
  @Volatile private var lastFilter: ErAnalyticsFilter = ErAnalyticsFilter()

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
      _snapshot.value = ErHubSnapshot()
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
      lastRealtimeEventKey = null
      hasLoadedOnce = false
      lastFilter = ErAnalyticsFilter()
      _syncState.value = ErSyncState.Idle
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
      _syncState.value = ErSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = ErSyncState.Error(msg, isBlocked = true)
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
      val msg = t.message ?: "Koneksi ke server Relasi Karyawan terputus."
      _syncState.value = ErSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  override suspend fun refresh(
    actor: AttendanceActorContext,
    filter: ErAnalyticsFilter,
    bearerJwt: String?,
    forceRefresh: Boolean,
  ): Result<ErHubSnapshot> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    if (!forceRefresh && hasLoadedOnce && filter == lastFilter && !_isStale.value) {
      return@withLock Result.success(_snapshot.value)
    }
    _syncState.value = ErSyncState.Loading
    val res = invokeGateway(actor, "er_bootstrap", RelationsGatewayPayloads.filterPayload(filter), bearerJwt)
    return@withLock res.mapCatching { json ->
      val parsed = RelationsRemoteMapper.parseSnapshot(json)
      _snapshot.value = parsed
      _lastSyncedAtEpochMs.value = clockEpochMs()
      _isStale.value = false
      hasLoadedOnce = true
      lastFilter = filter
      _syncState.value = ErSyncState.Success(parsed.syncedAt)
      parsed
    }
  }

  override suspend fun onRealtimeEvent(
    actor: AttendanceActorContext,
    table: String,
    eventKey: String,
    bearerJwt: String?,
  ) {
    if (table !in SupabaseRealtimeClient.RELATIONS_TABLES) return
    if (!hasLoadedOnce || lastRealtimeEventKey == eventKey) return
    lastRealtimeEventKey = eventKey
    refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
  }

  private suspend fun mutateAndRefresh(
    actor: AttendanceActorContext,
    action: String,
    payload: JSONObject,
    bearerJwt: String?,
  ): Result<Unit> {
    val res = invokeGateway(actor, action, payload, bearerJwt)
    if (res.isFailure) return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Gagal memproses aksi."))
    return refresh(actor, lastFilter, bearerJwt, forceRefresh = true).map { }
  }

  override suspend fun upsertSettings(actor: AttendanceActorContext, settings: ErTenantSettings, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_upsert_settings", RelationsGatewayPayloads.settingsPayload(settings), bearerJwt)

  override suspend fun submitCase(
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
    bearerJwt: String?,
  ): Result<String> {
    val res = invokeGateway(
      actor,
      "er_submit_case",
      RelationsGatewayPayloads.submitCasePayload(
        title, summary, categoryCode, caseType, privacyMode, severity, priority, isWhistleblower, retaliationConcern, subjectEmployeeId,
      ),
      bearerJwt,
    )
    if (res.isFailure) return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Gagal mengirim laporan."))
    val caseNo = res.getOrThrow().optString("case_number", "")
    refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
    return Result.success(caseNo)
  }

  override suspend fun transitionCase(actor: AttendanceActorContext, caseId: String, targetStatus: ErCaseStatus, decisionSummary: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_case", RelationsGatewayPayloads.transitionPayload(caseId, targetStatus, decisionSummary), bearerJwt)

  override suspend fun submitResolutionFeedback(actor: AttendanceActorContext, caseId: String, feedback: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_case", RelationsGatewayPayloads.feedbackPayload(caseId, feedback), bearerJwt)

  override suspend fun linkPolicyReference(actor: AttendanceActorContext, caseId: String, regulatoryReferenceId: String?, sourceType: ErPolicySourceType, referenceTitle: String, clauseNote: String, sourceUrl: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_case", RelationsGatewayPayloads.policyLinkPayload(caseId, regulatoryReferenceId, sourceType, referenceTitle, clauseNote, sourceUrl), bearerJwt)

  override suspend fun createInvestigation(actor: AttendanceActorContext, caseId: String, scope: String, allegationSummary: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_investigation", RelationsGatewayPayloads.investigationPayload("CREATE", caseId, scope = scope, allegationSummary = allegationSummary), bearerJwt)

  override suspend fun addFinding(actor: AttendanceActorContext, caseId: String, investigationId: String, findingSummary: String, determinationStatus: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_investigation", RelationsGatewayPayloads.investigationPayload("ADD_FINDING", caseId, investigationId = investigationId, findingSummary = findingSummary, determinationStatus = determinationStatus), bearerJwt)

  override suspend fun finalizeFinding(actor: AttendanceActorContext, caseId: String, findingId: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_investigation", RelationsGatewayPayloads.investigationPayload("FINALIZE_FINDING", caseId, findingId = findingId), bearerJwt)

  override suspend fun reviseFinding(actor: AttendanceActorContext, caseId: String, parentFindingId: String, findingSummary: String, determinationStatus: String, revisionReason: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_investigation", RelationsGatewayPayloads.investigationPayload("REVISE_FINDING", caseId, findingId = parentFindingId, findingSummary = findingSummary, determinationStatus = determinationStatus, revisionReason = revisionReason), bearerJwt)

  override suspend fun requestEvidenceUploadUrl(actor: AttendanceActorContext, caseId: String, filename: String, mimeType: String, sizeBytes: Long, description: String, bearerJwt: String?): Result<SignedEvidenceUrlResult> {
    val res = invokeGateway(actor, "er_evidence_upload_url", RelationsGatewayPayloads.evidenceUploadPayload(caseId, filename, mimeType, sizeBytes, description), bearerJwt)
    return res.mapCatching { j ->
      refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
      SignedEvidenceUrlResult(j.optString("evidence_id"), j.optString("signed_upload_url"), j.optInt("ttl_seconds", 120))
    }
  }

  override suspend fun requestEvidenceDownloadUrl(actor: AttendanceActorContext, evidenceId: String, bearerJwt: String?): Result<SignedEvidenceUrlResult> {
    val res = invokeGateway(actor, "er_evidence_download_url", JSONObject().put("evidence_id", evidenceId), bearerJwt)
    return res.mapCatching { j ->
      SignedEvidenceUrlResult(j.optString("evidence_id", evidenceId), j.optString("signed_download_url"), j.optInt("ttl_seconds", 120))
    }
  }

  override suspend fun createMediation(actor: AttendanceActorContext, caseId: String, scheduledAtIso: String, notes: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_mediation", RelationsGatewayPayloads.mediationPayload("CREATE", caseId, scheduledAtIso = scheduledAtIso, notes = notes), bearerJwt)

  override suspend fun updateMediationStatus(actor: AttendanceActorContext, caseId: String, sessionId: String, status: ErMediationStatus, notes: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_mediation", RelationsGatewayPayloads.mediationPayload("UPDATE_STATUS", caseId, sessionId = sessionId, status = status, notes = notes), bearerJwt)

  override suspend fun createDisciplinaryCase(actor: AttendanceActorContext, caseId: String, employeeId: String, allegationSummary: String, policyReferenceText: String, findingSummary: String, recommendationSummary: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_disciplinary", RelationsGatewayPayloads.disciplinaryPayload("CREATE", caseId, employeeId = employeeId, allegationSummary = allegationSummary, policyReferenceText = policyReferenceText, findingSummary = findingSummary, recommendationSummary = recommendationSummary), bearerJwt)

  override suspend fun recordDisciplinaryDecision(actor: AttendanceActorContext, caseId: String, disciplinaryCaseId: String, decisionType: ErDisciplinaryDecisionType, decisionSummary: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_disciplinary", RelationsGatewayPayloads.disciplinaryPayload("RECORD_DECISION", caseId, disciplinaryCaseId = disciplinaryCaseId, decisionType = decisionType, decisionSummary = decisionSummary), bearerJwt)

  override suspend fun manageCapa(actor: AttendanceActorContext, kind: String, operation: String, caseId: String?, actionId: String?, title: String, description: String, status: ErCapaStatus, effectivenessNote: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_manage_capa", RelationsGatewayPayloads.capaPayload(kind, operation, caseId, actionId, title, description, status, effectivenessNote), bearerJwt)

  override suspend fun postMessage(actor: AttendanceActorContext, caseId: String, messageBody: String, isConfidentialInternal: Boolean, bearerJwt: String?) =
    mutateAndRefresh(actor, "er_post_message", RelationsGatewayPayloads.messagePayload(caseId, messageBody, isConfidentialInternal), bearerJwt)
}
