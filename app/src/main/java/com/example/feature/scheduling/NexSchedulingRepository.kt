package com.example.feature.scheduling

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
 * NEXHR PHASE 03C — SUPABASE-FIRST REALTIME WORKFORCE SCHEDULING REPOSITORY
 *
 * Production invariants:
 * - Supabase PostgreSQL is the SINGLE source of truth.
 * - STRICT FAIL-CLOSED: zero static/mock/local fallback when unconfigured, offline, or JWT missing.
 * - Tenant-scoped cache guard clears state immediately on tenant switch.
 * - Deduplicates rapid Realtime events and performs full resync on reconnect.
 */
class NexSchedulingRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(SchedulingBootstrapSnapshot())
  val snapshot: StateFlow<SchedulingBootstrapSnapshot> = _snapshot.asStateFlow()

  private val _publishedDays = MutableStateFlow<List<PublishedScheduleDay>>(emptyList())
  val publishedDays: StateFlow<List<PublishedScheduleDay>> = _publishedDays.asStateFlow()

  private val _syncState = MutableStateFlow<SchedulingSyncState>(SchedulingSyncState.Idle)
  val syncState: StateFlow<SchedulingSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var lastRangeStart: String? = null
  @Volatile private var lastRangeEnd: String? = null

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
      _snapshot.value = SchedulingBootstrapSnapshot()
      _publishedDays.value = emptyList()
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
      lastRealtimeEventKey = null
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
      _syncState.value = SchedulingSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = SchedulingSyncState.Error(msg, isBlocked = true)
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
      val msg = t.message ?: "Gagal menghubungi server penjadwalan Supabase."
      _syncState.value = SchedulingSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  suspend fun loadBootstrap(
    actor: AttendanceActorContext,
    startDate: String,
    endDate: String,
    bearerJwt: String? = null,
  ): Result<SchedulingBootstrapSnapshot> = mutex.withLock {
    lastRangeStart = startDate
    lastRangeEnd = endDate
    _syncState.value = SchedulingSyncState.Loading
    val res = invokeGateway(
      actor = actor,
      action = "sched_bootstrap",
      extra = JSONObject().put("start_date", startDate).put("end_date", endDate),
      bearerJwt = bearerJwt,
    )
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val parsed = SchedulingRemoteMapper.parseBootstrap(res.getOrThrow())
    _snapshot.value = parsed
    _lastSyncedAtEpochMs.value = clockEpochMs()
    _isStale.value = false
    _syncState.value = SchedulingSyncState.Success()

    // Also load official published schedule for the actor when employee-linked
    val pubRes = invokeGateway(
      actor = actor,
      action = "sched_resolve_published",
      extra = JSONObject()
        .put("start_date", startDate)
        .put("end_date", endDate)
        .put("employee_id", actor.employeeId?.takeIf { it.isNotBlank() }),
      bearerJwt = bearerJwt,
    )
    if (pubRes.isSuccess) {
      _publishedDays.value = SchedulingRemoteMapper.parsePublishedDays(pubRes.getOrThrow())
    }
    Result.success(parsed)
  }

  suspend fun onRealtimeEvent(
    table: String,
    eventKey: String,
    actor: AttendanceActorContext,
  ) {
    if (table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE && eventKey == lastRealtimeEventKey) {
      return
    }
    lastRealtimeEventKey = eventKey
    val start = lastRangeStart ?: return
    val end = lastRangeEnd ?: return
    loadBootstrap(actor, start, end)
  }

  suspend fun upsertShift(
    actor: AttendanceActorContext,
    shiftId: String? = null,
    code: String,
    name: String,
    pattern: SchedulingShiftPattern,
    startTime: String,
    endTime: String,
    breakMinutes: Int,
    paidBreak: Boolean,
    applicableDays: List<Int> = listOf(1, 2, 3, 4, 5),
    isOvernight: Boolean = false,
    effectiveDate: String,
    expirationDate: String? = null,
    isActive: Boolean = true,
    archive: Boolean = false,
  ): Result<SchedulingShift> = mutex.withLock {
    val payload = JSONObject()
      .put("shift_id", shiftId)
      .put("code", code)
      .put("name", name)
      .put("shift_type", if (pattern == SchedulingShiftPattern.OVERNIGHT) "NIGHT" else pattern.name)
      .put("shift_pattern", pattern.name)
      .put("start_time", startTime)
      .put("end_time", endTime)
      .put("break_minutes", breakMinutes)
      .put("paid_break", paidBreak)
      .put("deduct_break_from_work", !paidBreak)
      .put("applicable_days", JSONArray(applicableDays))
      .put("is_overnight", isOvernight)
      .put("effective_date", effectiveDate)
      .put("expiration_date", expirationDate)
      .put("is_active", isActive)
      .put("archive", archive)
    val res = invokeGateway(actor, "sched_upsert_shift", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val shift = SchedulingRemoteMapper.parseShift(res.getOrThrow().optJSONObject("shift") ?: res.getOrThrow())
    _syncState.value = SchedulingSyncState.Success(
      if (archive) "Shift diarsipkan." else "Shift ${shift.code} tersimpan di Supabase."
    )
    Result.success(shift)
  }

  suspend fun manageSchedule(
    actor: AttendanceActorContext,
    scheduleAction: String,
    scheduleId: String? = null,
    code: String? = null,
    name: String? = null,
    defaultShiftId: String? = null,
    period: WorkSchedulePeriod = WorkSchedulePeriod.WEEKLY,
    scopeType: String = "BRANCH",
    effectiveFrom: String? = null,
    effectiveTo: String? = null,
    comment: String = "",
  ): Result<SchedulingWorkSchedule> = mutex.withLock {
    val payload = JSONObject()
      .put("schedule_action", scheduleAction)
      .put("schedule_id", scheduleId)
      .put("code", code)
      .put("name", name)
      .put("default_shift_id", defaultShiftId)
      .put("schedule_period", period.name)
      .put("scope_type", scopeType)
      .put("effective_from", effectiveFrom)
      .put("effective_to", effectiveTo)
      .put("comment", comment)
    val res = invokeGateway(actor, "sched_manage_schedule", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val sched = SchedulingRemoteMapper.parseSchedule(res.getOrThrow().optJSONObject("schedule") ?: res.getOrThrow())
    _syncState.value = SchedulingSyncState.Success("Status jadwal ${sched.code}: ${sched.status.label}.")
    Result.success(sched)
  }

  suspend fun assignShift(
    actor: AttendanceActorContext,
    scopeType: String = "EMPLOYEE",
    targetIds: List<String>,
    shiftId: String,
    workScheduleId: String? = null,
    effectiveFrom: String,
    effectiveTo: String? = null,
    status: WorkScheduleStatus = WorkScheduleStatus.PUBLISHED,
    replaceOverlapping: Boolean = true,
    reason: String = "",
  ): Result<List<String>> = mutex.withLock {
    val payload = JSONObject()
      .put("scope_type", scopeType)
      .put("target_ids", JSONArray(targetIds))
      .put("shift_id", shiftId)
      .put("work_schedule_id", workScheduleId)
      .put("effective_from", effectiveFrom)
      .put("effective_to", effectiveTo)
      .put("status", status.name)
      .put("replace_overlapping", replaceOverlapping)
      .put("reason", reason)
      .put("idempotency_key", UUID.randomUUID().toString())
    val res = invokeGateway(actor, "sched_assign_shift", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val arr = res.getOrThrow().optJSONArray("assignment_ids") ?: JSONArray()
    val ids = List(arr.length()) { arr.optString(it) }
    val warnCount = res.getOrThrow().optJSONArray("warnings")?.length() ?: 0
    _syncState.value = SchedulingSyncState.Success(
      if (warnCount > 0) "Assignment tersimpan dengan $warnCount peringatan cuti." else "Assignment shift berhasil disimpan."
    )
    Result.success(ids)
  }

  suspend fun detectConflicts(
    actor: AttendanceActorContext,
    startDate: String,
    endDate: String,
    employeeId: String? = null,
  ): Result<Int> = mutex.withLock {
    val payload = JSONObject()
      .put("start_date", startDate)
      .put("end_date", endDate)
      .put("employee_id", employeeId)
      .put("persist", true)
    val res = invokeGateway(actor, "sched_detect_conflicts", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val count = res.getOrThrow().optInt("conflict_count", 0)
    _syncState.value = SchedulingSyncState.Success("Pemindaian selesai: $count konflik terdeteksi.")
    Result.success(count)
  }

  suspend fun upsertRotationRule(
    actor: AttendanceActorContext,
    code: String,
    name: String,
    rotationType: RotationType,
    shiftIds: List<String>,
    effectiveFrom: String,
    minRestHours: Int = 11,
    maxWeeklyHours: Int = 40,
  ): Result<SchedulingRotationRule> = mutex.withLock {
    val steps = JSONArray().apply {
      shiftIds.forEachIndexed { idx, sid ->
        put(JSONObject().put("day_index", idx).put("shift_id", sid))
      }
    }
    val payload = JSONObject()
      .put("code", code)
      .put("name", name)
      .put("rotation_type", rotationType.name)
      .put("cycle_length_days", shiftIds.size.coerceAtLeast(1))
      .put("pattern_steps", steps)
      .put("min_rest_hours", minRestHours)
      .put("max_weekly_hours", maxWeeklyHours)
      .put("effective_from", effectiveFrom)
    val res = invokeGateway(actor, "sched_upsert_rotation_rule", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val rule = SchedulingRemoteMapper.parseRotationRule(res.getOrThrow().optJSONObject("rule") ?: res.getOrThrow())
    _syncState.value = SchedulingSyncState.Success("Aturan rotasi ${rule.code} tersimpan.")
    Result.success(rule)
  }

  suspend fun previewRotation(
    actor: AttendanceActorContext,
    ruleId: String,
    employeeIds: List<String>,
    periodStart: String,
    periodEnd: String,
  ): Result<SchedulingRotationRun> = mutex.withLock {
    val payload = JSONObject()
      .put("rotation_rule_id", ruleId)
      .put("employee_ids", JSONArray(employeeIds))
      .put("period_start", periodStart)
      .put("period_end", periodEnd)
      .put("idempotency_key", UUID.randomUUID().toString())
    val res = invokeGateway(actor, "sched_preview_rotation", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val run = SchedulingRemoteMapper.parseRotationRun(res.getOrThrow().optJSONObject("rotation_run") ?: res.getOrThrow())
    _syncState.value = SchedulingSyncState.Success("Pratinjau rotasi dibuat (${run.conflictCount} konflik).")
    Result.success(run)
  }

  suspend fun decideRotation(
    actor: AttendanceActorContext,
    runId: String,
    action: String,
    comment: String = "",
  ): Result<SchedulingRotationRun> = mutex.withLock {
    val payload = JSONObject()
      .put("run_id", runId)
      .put("rotation_action", action)
      .put("comment", comment)
    val res = invokeGateway(actor, "sched_decide_rotation", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val run = SchedulingRemoteMapper.parseRotationRun(res.getOrThrow().optJSONObject("rotation_run") ?: res.getOrThrow())
    _syncState.value = SchedulingSyncState.Success("Status rotasi: ${run.status.label}.")
    Result.success(run)
  }

  suspend fun submitExchange(
    actor: AttendanceActorContext,
    targetEmployeeId: String,
    requesterDate: String,
    targetDate: String,
    requesterShiftId: String,
    targetShiftId: String,
    reason: String,
  ): Result<ShiftExchangeRequest> = mutex.withLock {
    val payload = JSONObject()
      .put("target_employee_id", targetEmployeeId)
      .put("requester_date", requesterDate)
      .put("target_date", targetDate)
      .put("requester_shift_id", requesterShiftId)
      .put("target_shift_id", targetShiftId)
      .put("reason", reason)
      .put("idempotency_key", UUID.randomUUID().toString())
    val res = invokeGateway(actor, "sched_submit_exchange", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val ex = SchedulingRemoteMapper.parseExchange(res.getOrThrow().optJSONObject("exchange") ?: res.getOrThrow())
    _syncState.value = SchedulingSyncState.Success("Permintaan tukar shift dikirim.")
    Result.success(ex)
  }

  suspend fun decideExchange(
    actor: AttendanceActorContext,
    exchangeId: String,
    action: String,
    comment: String = "",
  ): Result<ShiftExchangeRequest> = mutex.withLock {
    val payload = JSONObject()
      .put("exchange_id", exchangeId)
      .put("exchange_action", action)
      .put("comment", comment)
    val res = invokeGateway(actor, "sched_decide_exchange", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val ex = SchedulingRemoteMapper.parseExchange(res.getOrThrow().optJSONObject("exchange") ?: res.getOrThrow())
    _syncState.value = SchedulingSyncState.Success("Status tukar shift: ${ex.status.label}.")
    Result.success(ex)
  }
}

object NexSharedSchedulingRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexSchedulingRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexSchedulingRepository {
    val repo = repos.getOrPut(tenantId) {
      NexSchedulingRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
