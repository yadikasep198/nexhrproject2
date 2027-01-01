package com.example.feature.compliance

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.compliance.domain.ComplianceReportPayload
import com.example.feature.compliance.domain.ComplianceRepository
import com.example.feature.compliance.domain.SignedComplianceUrlResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

class NexComplianceRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) : ComplianceRepository {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(ComplianceHubSnapshot())
  override val snapshot: StateFlow<ComplianceHubSnapshot> = _snapshot.asStateFlow()

  private val _syncState = MutableStateFlow<ComplianceSyncState>(ComplianceSyncState.Idle)
  override val syncState: StateFlow<ComplianceSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  override val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  override val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var hasLoadedOnce: Boolean = false
  @Volatile private var lastFilter: ComplianceFilter = ComplianceFilter()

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
      _snapshot.value = ComplianceHubSnapshot()
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
      lastRealtimeEventKey = null
      hasLoadedOnce = false
      lastFilter = ComplianceFilter()
      _syncState.value = ComplianceSyncState.Idle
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
      _syncState.value = ComplianceSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = ComplianceSyncState.Error(msg, isBlocked = true)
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
      val msg = t.message ?: "Koneksi ke server Kepatuhan HR terputus."
      _syncState.value = ComplianceSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  override suspend fun refresh(
    actor: AttendanceActorContext,
    filter: ComplianceFilter,
    bearerJwt: String?,
    forceRefresh: Boolean,
  ): Result<ComplianceHubSnapshot> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    if (!forceRefresh && hasLoadedOnce && filter == lastFilter && !_isStale.value) {
      return@withLock Result.success(_snapshot.value)
    }
    _syncState.value = ComplianceSyncState.Loading
    val res = invokeGateway(actor, "cmp_bootstrap", ComplianceGatewayPayloads.filterPayload(filter), bearerJwt)
    return@withLock res.mapCatching { json ->
      val parsed = ComplianceRemoteMapper.parseSnapshot(json)
      _snapshot.value = parsed
      _lastSyncedAtEpochMs.value = clockEpochMs()
      _isStale.value = false
      hasLoadedOnce = true
      lastFilter = filter
      _syncState.value = ComplianceSyncState.Success(parsed.syncedAt)
      parsed
    }
  }

  override suspend fun onRealtimeEvent(actor: AttendanceActorContext, table: String, eventKey: String, bearerJwt: String?) {
    if (table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE && table !in SupabaseRealtimeClient.COMPLIANCE_TABLES) return
    if (!hasLoadedOnce || lastRealtimeEventKey == eventKey) return
    lastRealtimeEventKey = eventKey
    refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
  }

  private suspend fun mutateAndRefresh(actor: AttendanceActorContext, action: String, payload: JSONObject, bearerJwt: String?): Result<Unit> {
    val res = invokeGateway(actor, action, payload, bearerJwt)
    if (res.isFailure) return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Gagal memproses permintaan."))
    return refresh(actor, lastFilter, bearerJwt, forceRefresh = true).map { }
  }

  override suspend fun upsertSettings(actor: AttendanceActorContext, settings: ComplianceTenantSettings, bearerJwt: String?) =
    mutateAndRefresh(actor, "cmp_upsert_settings", ComplianceGatewayPayloads.settingsPayload(settings), bearerJwt)

  override suspend fun upsertObligation(
    actor: AttendanceActorContext, obligationId: String?, code: String, title: String, description: String,
    domainCategory: ComplianceDomainCategory, legalSourceRef: String, scopeType: String, departmentId: String?,
    branchId: String?, assignedEmployeeId: String?, recurrence: ComplianceRecurrence, dueDate: String,
    reminderDaysBefore: Int, severity: String, bearerJwt: String?,
  ) = mutateAndRefresh(
    actor,
    "cmp_upsert_obligation",
    ComplianceGatewayPayloads.obligationPayload(
      obligationId, code, title, description, domainCategory, legalSourceRef, scopeType,
      departmentId, branchId, assignedEmployeeId, recurrence, dueDate, reminderDaysBefore, severity,
    ),
    bearerJwt,
  )

  override suspend fun updateObligationStatus(actor: AttendanceActorContext, obligationId: String, targetStatus: ComplianceObligationStatus, notes: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "cmp_update_obligation_status", ComplianceGatewayPayloads.obligationStatusPayload(obligationId, targetStatus, notes), bearerJwt)

  override suspend fun requestEvidenceUploadUrl(actor: AttendanceActorContext, entityType: String, entityId: String, title: String, filename: String, mimeType: String, sizeBytes: Long, bearerJwt: String?): Result<SignedComplianceUrlResult> {
    val res = invokeGateway(actor, "cmp_evidence_upload_url", ComplianceGatewayPayloads.evidenceUploadPayload(entityType, entityId, title, filename, mimeType, sizeBytes), bearerJwt)
    return res.mapCatching { j ->
      refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
      SignedComplianceUrlResult(j.optString("evidence_id"), j.optString("signed_upload_url"), j.optInt("ttl_seconds", 120))
    }
  }

  override suspend fun requestEvidenceDownloadUrl(actor: AttendanceActorContext, evidenceId: String, bearerJwt: String?): Result<SignedComplianceUrlResult> {
    val res = invokeGateway(actor, "cmp_evidence_download_url", JSONObject().put("evidence_id", evidenceId), bearerJwt)
    return res.mapCatching { j ->
      SignedComplianceUrlResult(j.optString("evidence_id", evidenceId), j.optString("signed_download_url"), j.optInt("ttl_seconds", 120))
    }
  }

  override suspend fun upsertPolicy(
    actor: AttendanceActorContext, policyId: String?, policyCode: String, title: String, category: PolicyCategory,
    audienceScope: PolicyAudienceScope, departmentId: String?, branchId: String?, requiresAcknowledgment: Boolean,
    reviewCycleMonths: Int, summary: String, contentBody: String, changeNotes: String, effectiveDate: String,
    expirationDate: String?, bearerJwt: String?,
  ) = mutateAndRefresh(
    actor,
    "cmp_upsert_policy",
    ComplianceGatewayPayloads.policyUpsertPayload(
      policyId, policyCode, title, category, audienceScope, departmentId, branchId,
      requiresAcknowledgment, reviewCycleMonths, summary, contentBody, changeNotes, effectiveDate, expirationDate,
    ),
    bearerJwt,
  )

  override suspend fun publishPolicyVersion(actor: AttendanceActorContext, versionId: String, targetStatus: PolicyVersionStatus, bearerJwt: String?) =
    mutateAndRefresh(actor, "cmp_publish_policy", JSONObject().put("version_id", versionId).put("target_status", targetStatus.name), bearerJwt)

  override suspend fun acknowledgePolicyVersion(actor: AttendanceActorContext, versionId: String, note: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "cmp_acknowledge_policy", JSONObject().put("version_id", versionId).put("note", note.trim()), bearerJwt)

  override suspend fun registerRegulatoryChange(
    actor: AttendanceActorContext, regulationNumber: String, title: String, issuingInstitution: String,
    category: String, publicationDate: String?, effectiveDate: String?, changeSummary: String,
    affectedProcess: String, targetModule: String, impactNote: String, recommendedAction: String,
    dueDate: String?, bearerJwt: String?,
  ) = mutateAndRefresh(
    actor,
    "cmp_register_regulatory_change",
    ComplianceGatewayPayloads.regulatoryChangePayload(
      regulationNumber, title, issuingInstitution, category, publicationDate, effectiveDate,
      changeSummary, affectedProcess, targetModule, impactNote, recommendedAction, dueDate,
    ),
    bearerJwt,
  )

  override suspend fun updateRegulatoryImpact(actor: AttendanceActorContext, impactId: String, status: String, reviewNote: String, recommendedAction: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "cmp_upsert_regulatory_impact", JSONObject().put("impact_id", impactId).put("status", status).put("review_note", reviewNote.trim()).put("recommended_action", recommendedAction.trim()), bearerJwt)

  override suspend fun upsertAudit(
    actor: AttendanceActorContext, auditId: String?, auditCode: String, title: String, auditType: String,
    scopeSummary: String, departmentId: String?, branchId: String?, scheduledDate: String,
    status: AuditStatus, summaryNotes: String, bearerJwt: String?,
  ) = mutateAndRefresh(
    actor,
    "cmp_upsert_audit",
    ComplianceGatewayPayloads.auditUpsertPayload(auditId, auditCode, title, auditType, scopeSummary, departmentId, branchId, scheduledDate, status, summaryNotes),
    bearerJwt,
  )

  override suspend fun createFindingAndCapa(
    actor: AttendanceActorContext, auditId: String, title: String, description: String, severity: AuditSeverity,
    ownerEmployeeId: String?, dueDate: String?, capaTitle: String, capaActionPlan: String, bearerJwt: String?,
  ) = mutateAndRefresh(
    actor,
    "cmp_upsert_finding",
    ComplianceGatewayPayloads.findingPayload(auditId, title, description, severity, ownerEmployeeId, dueDate, capaTitle, capaActionPlan),
    bearerJwt,
  )

  override suspend fun transitionCapa(actor: AttendanceActorContext, capaId: String, targetStatus: CapaStatus, notes: String, bearerJwt: String?) =
    mutateAndRefresh(actor, "cmp_transition_capa", JSONObject().put("capa_id", capaId).put("target_status", targetStatus.name).put("notes", notes.trim()), bearerJwt)

  override suspend fun processAlerts(actor: AttendanceActorContext, bearerJwt: String?): Result<Int> {
    val res = invokeGateway(actor, "cmp_process_alerts", JSONObject(), bearerJwt)
    return res.mapCatching { j ->
      refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
      j.optInt("alerts_created", 0)
    }
  }

  override suspend fun fetchAuthorizedReport(actor: AttendanceActorContext, reportType: ComplianceReportType, bearerJwt: String?): Result<ComplianceReportPayload> {
    val res = invokeGateway(actor, "cmp_export_report", JSONObject().put("report_type", reportType.name), bearerJwt)
    return res.mapCatching { j -> ComplianceRemoteMapper.parseReportPayload(j, reportType) }
  }
}
