package com.example.feature.intelligence

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.intelligence.domain.IntelligenceRepository
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

class NexIntelligenceRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) : IntelligenceRepository {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(IntelligenceDashboardSnapshot())
  override val snapshot: StateFlow<IntelligenceDashboardSnapshot> = _snapshot.asStateFlow()

  private val _syncState = MutableStateFlow<IntelligenceSyncState>(IntelligenceSyncState.Idle)
  override val syncState: StateFlow<IntelligenceSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  override val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  override val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var hasLoadedOnce: Boolean = false
  @Volatile private var lastFilter: IntelligenceFilter = IntelligenceFilter()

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
      _snapshot.value = IntelligenceDashboardSnapshot()
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
      lastRealtimeEventKey = null
      hasLoadedOnce = false
      lastFilter = IntelligenceFilter()
      _syncState.value = IntelligenceSyncState.Idle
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
      _syncState.value = IntelligenceSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = IntelligenceSyncState.Error(msg, isBlocked = true)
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
      val msg = t.message ?: "Gagal menghubungi server Intelijen Tenaga Kerja."
      _syncState.value = IntelligenceSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  override suspend fun refresh(
    actor: AttendanceActorContext,
    filter: IntelligenceFilter,
    bearerJwt: String?,
    forceRefresh: Boolean,
  ): Result<IntelligenceDashboardSnapshot> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    if (!forceRefresh && hasLoadedOnce && filter == lastFilter && !_isStale.value) {
      return@withLock Result.success(_snapshot.value)
    }
    _syncState.value = IntelligenceSyncState.Loading
    val res = invokeGateway(actor, "int_dashboard", IntelligenceGatewayPayloads.dashboardPayload(filter), bearerJwt)
    return@withLock res.mapCatching { json ->
      val parsed = IntelligenceRemoteMapper.parseDashboard(json)
      _snapshot.value = parsed
      _lastSyncedAtEpochMs.value = clockEpochMs()
      _isStale.value = false
      hasLoadedOnce = true
      lastFilter = filter
      _syncState.value = IntelligenceSyncState.Success()
      parsed
    }
  }

  override suspend fun onRealtimeEvent(
    actor: AttendanceActorContext,
    table: String,
    eventKey: String,
    bearerJwt: String?,
  ) {
    val relevant = table == SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE ||
      table in SupabaseRealtimeClient.INTELLIGENCE_TABLES ||
      table in SupabaseRealtimeClient.ANALYTICS_SOURCE_TABLES
    if (!relevant || !hasLoadedOnce || lastRealtimeEventKey == eventKey) return
    lastRealtimeEventKey = eventKey
    refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
  }

  override suspend fun refreshMonthlySnapshots(
    actor: AttendanceActorContext,
    monthsBack: Int,
    bearerJwt: String?,
  ): Result<Int> {
    val res = invokeGateway(actor, "int_refresh_snapshots", IntelligenceGatewayPayloads.refreshSnapshotsPayload(monthsBack), bearerJwt)
    return res.mapCatching { j ->
      val count = j.optInt("snapshots_upserted", 0)
      refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
      count
    }
  }

  override suspend fun runForecast(
    actor: AttendanceActorContext,
    metricCode: ForecastMetricCode,
    horizonMonths: Int,
    method: ForecastMethod,
    departmentId: String?,
    assumptionNote: String,
    bearerJwt: String?,
  ): Result<Boolean> {
    val res = invokeGateway(
      actor,
      "int_run_forecast",
      IntelligenceGatewayPayloads.runForecastPayload(metricCode, horizonMonths, method, departmentId, assumptionNote),
      bearerJwt,
    )
    return res.mapCatching { j ->
      val sufficient = j.optBoolean("has_sufficient_data", false)
      refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
      sufficient
    }
  }

  override suspend fun saveScenario(
    actor: AttendanceActorContext,
    scenarioName: String,
    planningPeriod: String,
    departmentId: String?,
    additionalHires: Int,
    attritionDeltaPct: Double,
    overtimeReductionPct: Double,
    salaryChangePct: Double,
    note: String,
    bearerJwt: String?,
  ): Result<Unit> {
    val res = invokeGateway(
      actor,
      "int_save_scenario",
      IntelligenceGatewayPayloads.saveScenarioPayload(
        scenarioName, planningPeriod, departmentId, additionalHires,
        attritionDeltaPct, overtimeReductionPct, salaryChangePct, note,
      ),
      bearerJwt,
    )
    return res.mapCatching {
      refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
      Unit
    }
  }

  override suspend fun evaluateRisks(actor: AttendanceActorContext, bearerJwt: String?): Result<Int> {
    val res = invokeGateway(actor, "int_evaluate_risks", JSONObject(), bearerJwt)
    return res.mapCatching { j ->
      val count = j.optInt("evaluated_count", 0)
      refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
      count
    }
  }

  override suspend fun updateInsightAction(
    actor: AttendanceActorContext,
    insightId: String,
    actionStatus: InsightActionStatus,
    assignedEmployeeId: String?,
    actionPlan: String,
    dueDate: String?,
    followUpNote: String,
    resolutionNote: String,
    bearerJwt: String?,
  ): Result<Unit> {
    val res = invokeGateway(
      actor,
      "int_update_insight_action",
      IntelligenceGatewayPayloads.updateInsightActionPayload(
        insightId, actionStatus, assignedEmployeeId, actionPlan, dueDate, followUpNote, resolutionNote,
      ),
      bearerJwt,
    )
    return res.mapCatching {
      refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
      Unit
    }
  }

  override suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: IntelligenceSettings,
    bearerJwt: String?,
  ): Result<Unit> {
    val res = invokeGateway(
      actor,
      "int_upsert_settings",
      IntelligenceGatewayPayloads.settingsPayload(settings),
      bearerJwt,
    )
    return res.mapCatching {
      refresh(actor, lastFilter, bearerJwt, forceRefresh = true)
      Unit
    }
  }

  override suspend fun recordExport(
    actor: AttendanceActorContext,
    artifact: IntelligenceExportArtifact,
    bearerJwt: String?,
  ): Result<Unit> {
    val res = invokeGateway(
      actor,
      "int_record_export",
      IntelligenceGatewayPayloads.recordExportPayload(artifact),
      bearerJwt,
    )
    return res.map { Unit }
  }
}

object NexSharedIntelligenceRepositoryRegistry {
  private val byTenant = ConcurrentHashMap<String, NexIntelligenceRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexIntelligenceRepository {
    val key = tenantId.ifBlank { "default" }
    val repo = byTenant.computeIfAbsent(key) {
      NexIntelligenceRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
