package com.example.feature.planning

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import java.util.UUID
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
 * NEXHR PHASE 03E — SUPABASE-FIRST REALTIME WORKFORCE PLANNING REPOSITORY
 *
 * Production invariants:
 * - Supabase PostgreSQL is the SINGLE source of truth.
 * - STRICT FAIL-CLOSED: zero dummy metrics, zero static forecasts, zero offline mock fallback.
 * - Clears cached state immediately on tenant switch.
 * - Deduplicates rapid Realtime events and performs full resync on reconnect.
 */
class NexWorkforcePlanningRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(WorkforcePlanningBootstrapSnapshot())
  val snapshot: StateFlow<WorkforcePlanningBootstrapSnapshot> = _snapshot.asStateFlow()

  private val _syncState = MutableStateFlow<PlanningSyncState>(PlanningSyncState.Idle)
  val syncState: StateFlow<PlanningSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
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
      _snapshot.value = WorkforcePlanningBootstrapSnapshot()
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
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
      _syncState.value = PlanningSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = PlanningSyncState.Error(msg, isBlocked = true)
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
      val msg = t.message ?: "Gagal menghubungi server perencanaan tenaga kerja Supabase."
      _syncState.value = PlanningSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  suspend fun loadBootstrap(
    actor: AttendanceActorContext,
    bearerJwt: String? = null,
  ): Result<WorkforcePlanningBootstrapSnapshot> = mutex.withLock {
    hasLoadedOnce = true
    _syncState.value = PlanningSyncState.Loading
    val res = invokeGateway(actor, "wfp_bootstrap", bearerJwt = bearerJwt)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val parsed = WorkforcePlanningRemoteMapper.parseBootstrap(res.getOrThrow())
    _snapshot.value = parsed
    _lastSyncedAtEpochMs.value = clockEpochMs()
    _isStale.value = false
    _syncState.value = PlanningSyncState.Success()
    Result.success(parsed)
  }

  suspend fun onRealtimeEvent(
    table: String,
    eventKey: String,
    actor: AttendanceActorContext,
  ) {
    if (!hasLoadedOnce) return
    if (table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE && eventKey == lastRealtimeEventKey) {
      return
    }
    lastRealtimeEventKey = eventKey
    loadBootstrap(actor)
  }

  suspend fun upsertPolicy(
    actor: AttendanceActorContext,
    policy: WorkforcePlanningPolicy,
  ): Result<WorkforcePlanningPolicy> = mutex.withLock {
    val payload = JSONObject()
      .put("critical_shortage_pct", policy.criticalShortagePct)
      .put("shortage_pct", policy.shortagePct)
      .put("surplus_pct", policy.surplusPct)
      .put("critical_surplus_pct", policy.criticalSurplusPct)
      .put("default_hours_per_fte", policy.defaultHoursPerFte)
      .put("max_weekly_hours", policy.maxWeeklyHours)
      .put("min_rest_hours", policy.minRestHours)
      .put("min_forecast_history_months", policy.minForecastHistoryMonths)
    val res = invokeGateway(actor, "wfp_upsert_policy", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val parsed = WorkforcePlanningRemoteMapper.parsePolicy(res.getOrThrow().optJSONObject("policy")) ?: policy
    _syncState.value = PlanningSyncState.Success("Kebijakan threshold perencanaan diperbarui.")
    Result.success(parsed)
  }

  suspend fun upsertDemandPlan(
    actor: AttendanceActorContext,
    planId: String? = null,
    planCode: String,
    title: String,
    description: String = "",
    sourceBasis: String = "Operasional Tenant",
    periodStart: String,
    periodEnd: String,
    requirements: List<WorkforceDemandRequirementInput>,
  ): Result<WorkforceDemandPlan> = mutex.withLock {
    val reqArr = JSONArray().apply {
      requirements.forEach { req ->
        put(
          JSONObject()
            .put("role_label", req.roleLabel)
            .put("required_headcount", req.requiredHeadcount)
            .put("required_hours", req.requiredHours)
            .put("priority", req.priority)
            .put("workload_basis", req.workloadBasis),
        )
      }
    }
    val payload = JSONObject()
      .put("plan_id", planId)
      .put("plan_code", planCode)
      .put("title", title)
      .put("description", description)
      .put("source_basis", sourceBasis)
      .put("period_start", periodStart)
      .put("period_end", periodEnd)
      .put("requirements", reqArr)
      .put("idempotency_key", UUID.randomUUID().toString())
    val res = invokeGateway(actor, "wfp_upsert_demand_plan", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val plan = WorkforcePlanningRemoteMapper.parseDemandPlan(res.getOrThrow().optJSONObject("plan") ?: res.getOrThrow())
    _syncState.value = PlanningSyncState.Success("Rencana ${plan.planCode} v${plan.version} tersimpan (${plan.status.label}).")
    Result.success(plan)
  }

  suspend fun transitionPlanStatus(
    actor: AttendanceActorContext,
    planId: String,
    targetStatus: WorkforcePlanStatus,
    reason: String = "",
  ): Result<WorkforceDemandPlan> = mutex.withLock {
    val payload = JSONObject()
      .put("plan_id", planId)
      .put("target_status", targetStatus.name)
      .put("reason", reason)
    val res = invokeGateway(actor, "wfp_transition_plan_status", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val plan = WorkforcePlanningRemoteMapper.parseDemandPlan(res.getOrThrow().optJSONObject("plan") ?: res.getOrThrow())
    _syncState.value = PlanningSyncState.Success("Status rencana ${plan.planCode}: ${plan.status.label}.")
    Result.success(plan)
  }

  suspend fun computeCapacityAndGap(
    actor: AttendanceActorContext,
    periodStart: String,
    periodEnd: String,
    planId: String? = null,
    branchId: String? = null,
    departmentId: String? = null,
  ): Result<Pair<WorkforceCapacitySnapshot, WorkforceGapAnalysis>> = mutex.withLock {
    val payload = JSONObject()
      .put("period_start", periodStart)
      .put("period_end", periodEnd)
      .put("plan_id", planId)
      .put("branch_id", branchId)
      .put("department_id", departmentId)
    val res = invokeGateway(actor, "wfp_compute_capacity_gap", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val root = res.getOrThrow()
    val cap = WorkforcePlanningRemoteMapper.parseCapacitySnapshot(root.getJSONObject("capacity"))
    val gap = WorkforcePlanningRemoteMapper.parseGapAnalysis(root.getJSONObject("gap"))
    _syncState.value = PlanningSyncState.Success("Kapasitas dihitung: ${gap.classification.label} (gap ${gap.headcountGap} orang).")
    Result.success(cap to gap)
  }

  suspend fun runOptimization(
    actor: AttendanceActorContext,
    gapAnalysisId: String,
  ): Result<WorkforceOptimizationRun> = mutex.withLock {
    val payload = JSONObject().put("gap_analysis_id", gapAnalysisId)
    val res = invokeGateway(actor, "wfp_run_optimization", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val run = WorkforcePlanningRemoteMapper.parseOptimizationRun(res.getOrThrow().optJSONObject("run") ?: res.getOrThrow())
    _syncState.value = PlanningSyncState.Success("Optimalisasi selesai (${run.recommendationCount} rekomendasi; wajib persetujuan HR).")
    Result.success(run)
  }

  suspend fun upsertScenario(
    actor: AttendanceActorContext,
    scenarioCode: String,
    name: String,
    scenarioType: WorkforceScenarioType,
    periodStart: String,
    periodEnd: String,
    basePlanId: String? = null,
    headcountDelta: Int = 0,
    workloadMultiplier: Double = 1.0,
    notes: String = "",
  ): Result<WorkforcePlanningScenario> = mutex.withLock {
    val payload = JSONObject()
      .put("scenario_code", scenarioCode)
      .put("name", name)
      .put("scenario_type", scenarioType.name)
      .put("period_start", periodStart)
      .put("period_end", periodEnd)
      .put("base_plan_id", basePlanId)
      .put("headcount_delta", headcountDelta)
      .put("workload_multiplier", workloadMultiplier)
      .put("notes", notes)
    val res = invokeGateway(actor, "wfp_upsert_scenario", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val sc = WorkforcePlanningRemoteMapper.parseScenario(res.getOrThrow().optJSONObject("scenario") ?: res.getOrThrow())
    _syncState.value = PlanningSyncState.Success("Skenario ${sc.scenarioCode} tersimpan (isolasi simulasi).")
    Result.success(sc)
  }

  suspend fun computeForecast(
    actor: AttendanceActorContext,
    horizonMonths: Int = 3,
    departmentId: String? = null,
  ): Result<WorkforceForecast> = mutex.withLock {
    val payload = JSONObject()
      .put("horizon_months", horizonMonths)
      .put("department_id", departmentId)
    val res = invokeGateway(actor, "wfp_compute_forecast", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val fc = WorkforcePlanningRemoteMapper.parseForecast(res.getOrThrow().optJSONObject("forecast") ?: res.getOrThrow())
    _syncState.value = PlanningSyncState.Success("Status proyeksi: ${fc.status.label}.")
    Result.success(fc)
  }
}

object NexSharedWorkforcePlanningRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexWorkforcePlanningRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexWorkforcePlanningRepository {
    val repo = repos.getOrPut(tenantId) {
      NexWorkforcePlanningRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
