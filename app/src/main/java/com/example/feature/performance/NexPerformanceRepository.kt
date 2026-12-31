package com.example.feature.performance

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * NEXHR PHASE 03G — SUPABASE-FIRST PERFORMANCE & KPI REPOSITORY
 *
 * Production invariants:
 * - Supabase PostgreSQL is the SINGLE source of truth.
 * - STRICT FAIL-CLOSED: zero mock fallback, zero static operational scores.
 * - Clears cached state immediately on tenant switch.
 * - hasLoadedOnce guard prevents idle background fetches until opened.
 * - Re-syncs cleanly on Realtime table updates or WebSocket reconnect.
 */
class NexPerformanceRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(PerformanceHubSnapshot())
  val snapshot: StateFlow<PerformanceHubSnapshot> = _snapshot.asStateFlow()

  private val _syncState = MutableStateFlow<PerformanceSyncState>(PerformanceSyncState.Idle)
  val syncState: StateFlow<PerformanceSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var selectedCycleId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var hasLoadedOnce: Boolean = false

  fun attachSuspendTokenProvider(provider: (suspend () -> String?)?) {
    if (provider != null) suspendAccessTokenProvider = provider
  }

  fun updateRealtimeState(state: RealtimeConnectionState) {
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

  private fun guardTenantCache(tenantId: String) {
    val prev = cachedTenantId
    if (prev != null && prev != tenantId) {
      _snapshot.value = PerformanceHubSnapshot()
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
      selectedCycleId = null
      lastRealtimeEventKey = null
      hasLoadedOnce = false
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
      _syncState.value = PerformanceSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = PerformanceSyncState.Error(msg, isBlocked = true)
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
      val msg = t.message ?: "Gagal berkomunikasi dengan server kinerja Supabase."
      _syncState.value = PerformanceSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  suspend fun loadAll(
    actor: AttendanceActorContext,
    cycleId: String? = selectedCycleId,
    bearerJwt: String? = null,
  ): Result<PerformanceHubSnapshot> = mutex.withLock {
    hasLoadedOnce = true
    selectedCycleId = cycleId
    _syncState.value = PerformanceSyncState.Loading
    val payload = JSONObject().apply {
      cycleId?.takeIf(String::isNotBlank)?.let { put("cycle_id", it) }
    }
    val res = invokeGateway(actor, "perf_bootstrap", payload, bearerJwt)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val parsed = PerformanceRemoteMapper.parseBootstrap(res.getOrThrow())
    _snapshot.value = parsed
    _lastSyncedAtEpochMs.value = clockEpochMs()
    _isStale.value = false
    _syncState.value = PerformanceSyncState.Success()
    Result.success(parsed)
  }

  private suspend fun refreshQuietlyLocked(actor: AttendanceActorContext, successMessage: String) {
    val payload = JSONObject().apply {
      selectedCycleId?.takeIf(String::isNotBlank)?.let { put("cycle_id", it) }
    }
    val bootRes = invokeGateway(actor, "perf_bootstrap", payload)
    if (bootRes.isSuccess) {
      _snapshot.value = PerformanceRemoteMapper.parseBootstrap(bootRes.getOrThrow())
      _lastSyncedAtEpochMs.value = clockEpochMs()
      _isStale.value = false
    }
    _syncState.value = PerformanceSyncState.Success(successMessage)
  }

  suspend fun onRealtimeEvent(
    table: String,
    eventKey: String,
    actor: AttendanceActorContext,
  ) {
    if (!hasLoadedOnce) return
    if (table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE && eventKey == lastRealtimeEventKey) return
    lastRealtimeEventKey = eventKey
    loadAll(actor, selectedCycleId)
  }

  suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: PerformanceTenantSettings,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("enforce_kpi_weight_100", settings.enforceKpiWeight100)
      .put("scoring_scale_max", settings.scoringScaleMax)
      .put("peer_feedback_enabled", settings.peerFeedbackEnabled)
      .put("require_self_before_manager", settings.requireSelfBeforeManager)
    val res = invokeGateway(actor, "perf_upsert_settings", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Kebijakan kinerja tenant diperbarui.")
    Result.success(Unit)
  }

  suspend fun upsertKpi(
    actor: AttendanceActorContext,
    kpiCode: String,
    title: String,
    category: String,
    description: String,
    unit: String,
    method: KpiMeasurementMethod,
    weightPct: Double,
    targetValue: Double,
    cycleId: String?,
    assignEmployeeId: String?,
    archive: Boolean = false,
  ): Result<Boolean> = mutex.withLock {
    val payload = JSONObject()
      .put("kpi_code", kpiCode)
      .put("title", title)
      .put("category", category)
      .put("description", description)
      .put("measurement_unit", unit)
      .put("measurement_method", method.name)
      .put("formula_expression", if (method == KpiMeasurementMethod.CUSTOM_FORMULA) "CAPPED_120_PCT" else "ACTUAL_DIV_TARGET")
      .put("weight_pct", weightPct)
      .put("target_value", targetValue)
      .put("archive", archive)
      .apply {
        cycleId?.takeIf(String::isNotBlank)?.let { put("cycle_id", it) }
        assignEmployeeId?.takeIf(String::isNotBlank)?.let { put("assign_employee_id", it) }
      }
    val res = invokeGateway(actor, "perf_upsert_kpi", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val balanced = res.getOrThrow().optBoolean("weight_balanced_100", true)
    val msg = if (balanced) "KPI $kpiCode disimpan ke Supabase." else "KPI $kpiCode disimpan. Perhatian: total bobot KPI belum 100%."
    refreshQuietlyLocked(actor, msg)
    Result.success(balanced)
  }

  suspend fun recordKpiMeasurement(
    actor: AttendanceActorContext,
    assignmentId: String,
    actualValue: Double,
    evidenceStoragePath: String? = null,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("kpi_assignment_id", assignmentId)
      .put("actual_value", actualValue)
      .apply {
        evidenceStoragePath?.takeIf(String::isNotBlank)?.let { put("evidence_storage_path", it) }
      }
    val res = invokeGateway(actor, "perf_record_kpi_measurement", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Skor KPI berhasil dihitung & disimpan oleh server.")
    Result.success(Unit)
  }

  suspend fun upsertGoal(
    actor: AttendanceActorContext,
    cycleId: String?,
    level: GoalLevel,
    title: String,
    specificDesc: String,
    measurableMetric: String,
    deadlineIso: String,
    weightPct: Double,
    targetValue: Double,
    ownerEmployeeId: String?,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("goal_level", level.name)
      .put("title", title)
      .put("specific_desc", specificDesc)
      .put("measurable_metric", measurableMetric)
      .put("time_bound_deadline", deadlineIso)
      .put("weight_pct", weightPct)
      .put("target_value", targetValue)
      .apply {
        cycleId?.takeIf(String::isNotBlank)?.let { put("cycle_id", it) }
        ownerEmployeeId?.takeIf(String::isNotBlank)?.let { put("owner_employee_id", it) }
      }
    val res = invokeGateway(actor, "perf_upsert_goal", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Goal SMART berhasil disimpan.")
    Result.success(Unit)
  }

  suspend fun updateGoalProgress(
    actor: AttendanceActorContext,
    goalId: String,
    newValue: Double,
    note: String,
    approveStatus: String? = null,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("goal_id", goalId)
      .put("new_value", newValue)
      .put("note", note)
      .apply {
        approveStatus?.takeIf(String::isNotBlank)?.let { put("approve_status", it) }
      }
    val res = invokeGateway(actor, "perf_update_goal_progress", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, if (approveStatus != null) "Status goal diperbarui." else "Progres goal diperbarui dengan jejak audit.")
    Result.success(Unit)
  }

  suspend fun manageCycle(
    actor: AttendanceActorContext,
    operation: CycleOperation,
    cycleId: String? = null,
    cycleCode: String? = null,
    title: String? = null,
    cycleType: String = "ANNUAL",
    periodStart: String? = null,
    periodEnd: String? = null,
    reason: String = "",
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("operation", operation.name)
      .put("cycle_type", cycleType)
      .put("reason", reason)
      .apply {
        cycleId?.takeIf(String::isNotBlank)?.let { put("cycle_id", it) }
        cycleCode?.takeIf(String::isNotBlank)?.let { put("cycle_code", it) }
        title?.takeIf(String::isNotBlank)?.let { put("title", it) }
        periodStart?.takeIf(String::isNotBlank)?.let { put("period_start", it) }
        periodEnd?.takeIf(String::isNotBlank)?.let { put("period_end", it) }
      }
    val res = invokeGateway(actor, "perf_manage_cycle", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Operasi siklus (${operation.label}) berhasil dijalankan.")
    Result.success(Unit)
  }

  suspend fun submitSelfAssessment(
    actor: AttendanceActorContext,
    cycleId: String,
    comments: String,
    submit: Boolean,
    competencyRatings: List<Pair<String, Double>> = emptyList(),
  ): Result<Unit> = mutex.withLock {
    val compArr = JSONArray().apply {
      competencyRatings.forEach { (id, rating) ->
        put(JSONObject().put("competency_id", id).put("rating", rating))
      }
    }
    val payload = JSONObject()
      .put("cycle_id", cycleId)
      .put("comments", comments)
      .put("submit", submit)
      .put("competency_ratings", compArr)
    val res = invokeGateway(actor, "perf_submit_self_assessment", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, if (submit) "Self-assessment berhasil disubmit." else "Draft self-assessment tersimpan.")
    Result.success(Unit)
  }

  suspend fun submitManagerAssessment(
    actor: AttendanceActorContext,
    cycleId: String,
    employeeId: String,
    comments: String,
    submit: Boolean = true,
    competencyRatings: List<Pair<String, Double>> = emptyList(),
  ): Result<Unit> = mutex.withLock {
    val compArr = JSONArray().apply {
      competencyRatings.forEach { (id, rating) ->
        put(JSONObject().put("competency_id", id).put("rating", rating))
      }
    }
    val payload = JSONObject()
      .put("cycle_id", cycleId)
      .put("employee_id", employeeId)
      .put("manager_comments", comments)
      .put("submit", submit)
      .put("competency_ratings", compArr)
    val res = invokeGateway(actor, "perf_submit_manager_assessment", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Penilaian atasan berhasil disimpan & diverifikasi server.")
    Result.success(Unit)
  }

  suspend fun calibrateAndFinalize(
    actor: AttendanceActorContext,
    cycleId: String,
    employeeId: String,
    calibratedScore: Double,
    reason: String,
    approveFinal: Boolean,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("cycle_id", cycleId)
      .put("employee_id", employeeId)
      .put("calibrated_score", calibratedScore)
      .put("reason", reason)
      .put("approve_final", approveFinal)
    val res = invokeGateway(actor, "perf_calibrate_and_finalize", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Kalibrasi tercatat (skor manajer asli tetap terjaga).")
    Result.success(Unit)
  }

  suspend fun managePip(
    actor: AttendanceActorContext,
    operation: PipOperation,
    employeeId: String? = null,
    pipId: String? = null,
    reason: String = "",
    startDate: String? = null,
    endDate: String? = null,
    objectiveTitle: String = "",
    actionTitle: String = "",
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("operation", operation.name)
      .put("reason", reason)
      .put("objective_title", objectiveTitle)
      .put("action_title", actionTitle)
      .apply {
        employeeId?.takeIf(String::isNotBlank)?.let { put("employee_id", it) }
        pipId?.takeIf(String::isNotBlank)?.let { put("pip_id", it) }
        startDate?.takeIf(String::isNotBlank)?.let { put("start_date", it) }
        endDate?.takeIf(String::isNotBlank)?.let { put("end_date", it) }
      }
    val res = invokeGateway(actor, "perf_manage_pip", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "PIP diperbarui (Auto-PHK diblokir secara sistem).")
    Result.success(Unit)
  }

  suspend fun sendFeedback(
    actor: AttendanceActorContext,
    recipientEmployeeId: String,
    feedbackType: FeedbackType,
    category: FeedbackCategory,
    message: String,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("operation", "SEND")
      .put("recipient_employee_id", recipientEmployeeId)
      .put("feedback_type", feedbackType.name)
      .put("category", category.name)
      .put("message", message)
    val res = invokeGateway(actor, "perf_send_or_ack_feedback", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Feedback berhasil dikirim.")
    Result.success(Unit)
  }

  suspend fun acknowledgeFeedback(
    actor: AttendanceActorContext,
    feedbackId: String,
    note: String = "Diterima dan dipahami",
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("operation", "ACKNOWLEDGE")
      .put("feedback_id", feedbackId)
      .put("ack_note", note)
    val res = invokeGateway(actor, "perf_send_or_ack_feedback", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Feedback telah dikonfirmasi.")
    Result.success(Unit)
  }

  suspend fun upsertCompetency(
    actor: AttendanceActorContext,
    code: String,
    title: String,
    category: String,
    definition: String,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("competency_code", code)
      .put("title", title)
      .put("category", category)
      .put("definition", definition)
    val res = invokeGateway(actor, "perf_upsert_competency", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Kompetensi $code tersimpan.")
    Result.success(Unit)
  }
}

object NexSharedPerformanceRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexPerformanceRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexPerformanceRepository {
    val repo = repos.getOrPut(tenantId) {
      NexPerformanceRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
