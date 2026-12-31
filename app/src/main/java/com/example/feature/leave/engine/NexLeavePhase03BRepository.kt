package com.example.feature.leave.engine

import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.attendance.domain.AttendanceDate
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
 * NEXHR PHASE 03B — SUPABASE-FIRST REALTIME LEAVE BALANCE & POLICY REPOSITORY
 *
 * Production invariants (Permanent Global Architecture Rule):
 * - Supabase PostgreSQL is the SINGLE source of truth for all operational data.
 * - Uses ONLY `SUPABASE_ANON_KEY` + user Bearer JWT; NEVER `service_role`.
 * - STRICT FAIL-CLOSED: NEVER fabricates static/local balances or reports writes as succeeded
 *   when Supabase is unconfigured, offline, missing a valid JWT, or returns an error.
 * - Tracks sync timestamp (`lastSyncedAtEpochMs`), stale status (`isStale`), and live Supabase
 *   Realtime connection state (`realtimeState`).
 * - Deduplicates rapid Realtime events and resynchronizes from Supabase on reconnect.
 */
class NexLeavePhase03BRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
  private val mutex = Mutex()

  private val _detail = MutableStateFlow<LeaveBalanceDetailPayload?>(null)
  val detail: StateFlow<LeaveBalanceDetailPayload?> = _detail.asStateFlow()

  private val _overview = MutableStateFlow<LeaveBalanceOverviewPayload?>(null)
  val overview: StateFlow<LeaveBalanceOverviewPayload?> = _overview.asStateFlow()

  private val _reconciliation = MutableStateFlow<LeaveReconciliationResult?>(null)
  val reconciliation: StateFlow<LeaveReconciliationResult?> = _reconciliation.asStateFlow()

  private val _syncState = MutableStateFlow<LeaveSyncState>(LeaveSyncState.Idle)
  val syncState: StateFlow<LeaveSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var lastTokenPresent: Boolean = false

  val connectivity: LeaveBackendConnectivity
    get() {
      val configured = configProvider().isConfigured
      val hasSync = accessTokenProvider?.invoke()?.isNotBlank() == true
      return if (configured && (hasSync || lastTokenPresent || suspendAccessTokenProvider != null)) {
        LeaveBackendConnectivity.CONNECTED
      } else {
        LeaveBackendConnectivity.BLOCKED_NOT_CONFIGURED
      }
    }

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
      _detail.value = null
      _overview.value = null
      _reconciliation.value = null
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
      lastRealtimeEventKey = null
    }
    cachedTenantId = tenantId
  }

  private suspend fun resolveRequiredJwt(operation: String): Result<String> {
    if (!configProvider().isConfigured) {
      val msg = "BLOCKED_NOT_CONFIGURED: Supabase belum dikonfigurasi untuk $operation."
      _isStale.value = _lastSyncedAtEpochMs.value != null
      _syncState.value = LeaveSyncState.Error(msg)
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = suspendAccessTokenProvider?.invoke()?.trim()?.takeIf(String::isNotEmpty)
      ?: accessTokenProvider?.invoke()?.trim()?.takeIf(String::isNotEmpty)
    lastTokenPresent = jwt != null
    if (jwt == null) {
      val msg = "Sesi autentikasi Supabase tidak tersedia untuk $operation."
      _isStale.value = _lastSyncedAtEpochMs.value != null
      _syncState.value = LeaveSyncState.Error(msg)
      return Result.failure(IllegalStateException(msg))
    }
    return Result.success(jwt)
  }

  private suspend fun <T> runRemote(block: suspend () -> T): Result<T> = try {
    Result.success(block())
  } catch (c: CancellationException) {
    throw c
  } catch (e: Exception) {
    Result.failure(e)
  }

  private fun markSyncedNow() {
    _lastSyncedAtEpochMs.value = clockEpochMs()
    _isStale.value = false
  }

  private fun canFetchOverview(actor: AttendanceActorContext): Boolean =
    actor.role in setOf(
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.BRANCH_MANAGER,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.SUPERVISOR,
    ) || actor.hasTeamReadPermission

  /**
   * Handles incoming Supabase Realtime events and reconnect resync triggers.
   * Deduplicates identical consecutive event keys and ALWAYS re-queries authoritative DB state.
   */
  suspend fun onRealtimeEvent(
    table: String,
    eventKey: String,
    actor: AttendanceActorContext,
  ): Result<Unit> {
    if (eventKey.isNotBlank() && eventKey == lastRealtimeEventKey && table != "__reconnected__") {
      return Result.success(Unit)
    }
    lastRealtimeEventKey = eventKey
    if (table == "__reconnected__") {
      _isStale.value = true
    }
    val detailRes = loadBalanceDetail(actor = actor)
    val overviewRes =
      if (canFetchOverview(actor)) loadOverview(actor = actor)
      else Result.success(null)
    return when {
      detailRes.isFailure -> Result.failure(detailRes.exceptionOrNull()!!)
      overviewRes.isFailure -> Result.failure(overviewRes.exceptionOrNull()!!)
      else -> Result.success(Unit)
    }
  }

  suspend fun loadBalanceDetail(
    actor: AttendanceActorContext,
    employeeId: String? = null,
    leaveTypeId: String? = null,
    leaveTypes: List<LeaveTypeConfig> = emptyList(),
    policies: List<LeavePolicyFoundation> = emptyList(),
    today: AttendanceDate = AttendanceDate(2026, 12, 31),
  ): Result<LeaveBalanceDetailPayload> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    val jwt = resolveRequiredJwt("memuat rincian saldo cuti")
      .getOrElse { return@withLock Result.failure(it) }

    _syncState.value = LeaveSyncState.Loading
    val res = runRemote {
      val extra = JSONObject().put("tx_limit", 100)
      if (!employeeId.isNullOrBlank()) extra.put("employee_id", employeeId)
      if (!leaveTypeId.isNullOrBlank()) extra.put("leave_type_id", leaveTypeId)
      val json = remoteDataSource.callAction(jwt, "get_leave_balance_detail", actor.tenantId, extra)
      LeavePhase03BRemoteMapper.parseBalanceDetail(json, actor.tenantId)
    }
    res.onSuccess { payload ->
      _detail.value = payload
      markSyncedNow()
      _syncState.value = if (payload.transactions.isEmpty() && payload.breakdowns.none { it.hasLedgerData }) {
        LeaveSyncState.Empty
      } else {
        LeaveSyncState.Ready
      }
    }.onFailure { err ->
      _isStale.value = _lastSyncedAtEpochMs.value != null
      _syncState.value = LeaveSyncState.Error(err.message ?: "Gagal memuat rincian saldo cuti dari Supabase.")
    }
    res
  }

  suspend fun loadOverview(
    actor: AttendanceActorContext,
    leaveTypeId: String? = null,
    leaveTypes: List<LeaveTypeConfig> = emptyList(),
    policies: List<LeavePolicyFoundation> = emptyList(),
    today: AttendanceDate = AttendanceDate(2026, 12, 31),
  ): Result<LeaveBalanceOverviewPayload> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    val jwt = resolveRequiredJwt("memuat ringkasan saldo karyawan")
      .getOrElse { return@withLock Result.failure(it) }

    val res = runRemote {
      val extra = JSONObject().put("limit", 150)
      if (!leaveTypeId.isNullOrBlank()) extra.put("leave_type_id", leaveTypeId)
      val json = remoteDataSource.callAction(jwt, "get_hr_leave_balance_overview", actor.tenantId, extra)
      LeavePhase03BRemoteMapper.parseOverview(json, actor.tenantId)
    }
    res.onSuccess { payload ->
      _overview.value = payload
      markSyncedNow()
    }.onFailure {
      _isStale.value = _lastSyncedAtEpochMs.value != null
    }
    res
  }

  suspend fun upsertAccrualRule(
    actor: AttendanceActorContext,
    policies: List<LeavePolicyFoundation>,
    rule: LeaveAccrualRuleConfig,
  ): Result<LeaveAccrualRuleConfig> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    val jwt = resolveRequiredJwt("menyimpan aturan akrual")
      .getOrElse { return@withLock Result.failure(it) }

    return@withLock runRemote {
      val extra = JSONObject()
        .put("leave_policy_id", rule.leavePolicyId)
        .put("accrual_frequency", rule.accrualFrequency.name)
        .put("amount_per_cycle", rule.amountPerCycle)
        .put("max_balance_cap", rule.maxBalanceCap ?: JSONObject.NULL)
        .put("prorate_on_join", rule.prorateOnJoin)
        .put("proration_method", rule.prorationMethod.name)
        .put("carry_over_enabled", rule.carryOverEnabled)
        .put("max_carry_over_units", rule.maxCarryOverUnits)
        .put("carry_over_expiry_months", rule.carryOverExpiryMonths ?: JSONObject.NULL)
        .put("expiration_months", rule.expirationMonths ?: JSONObject.NULL)
        .put("min_service_months", rule.minServiceMonths)
        .put("eligible_employment_statuses", JSONArray(rule.eligibleEmploymentStatuses.toList()))
        .put("eligible_job_level_codes", JSONArray(rule.eligibleJobLevelCodes.toList()))
        .put("effective_from", rule.effectiveFrom.toIsoString())
        .put("effective_to", rule.effectiveTo?.toIsoString() ?: JSONObject.NULL)
        .put("is_active", rule.isActive)
      val json = remoteDataSource.callAction(jwt, "upsert_leave_accrual_rule", actor.tenantId, extra)
      LeavePhase03BRemoteMapper.parseAccrualRule(json.getJSONObject("accrual_rule"), actor.tenantId)
    }.onSuccess { markSyncedNow() }
  }

  suspend fun setPolicyActive(
    actor: AttendanceActorContext,
    policies: List<LeavePolicyFoundation>,
    policyId: String,
    isActive: Boolean,
    reason: String,
  ): Result<Unit> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    val jwt = resolveRequiredJwt("mengubah status kebijakan cuti")
      .getOrElse { return@withLock Result.failure(it) }

    return@withLock runRemote {
      val extra = JSONObject()
        .put("leave_policy_id", policyId)
        .put("is_active", isActive)
        .put("reason", reason.trim())
      remoteDataSource.callAction(jwt, "set_leave_policy_active", actor.tenantId, extra)
      Unit
    }.onSuccess { markSyncedNow() }
  }

  suspend fun grantOpeningBalance(
    actor: AttendanceActorContext,
    leaveTypes: List<LeaveTypeConfig>,
    policies: List<LeavePolicyFoundation>,
    employeeId: String,
    leaveTypeId: String,
    quantity: Double,
    effectiveDate: AttendanceDate,
    expiresAt: AttendanceDate?,
    reason: String,
    idempotencyKey: String,
  ): Result<LeaveLedgerEntry> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    val jwt = resolveRequiredJwt("menetapkan saldo awal cuti")
      .getOrElse { return@withLock Result.failure(it) }

    return@withLock runRemote {
      val extra = JSONObject()
        .put("employee_id", employeeId)
        .put("leave_type_id", leaveTypeId)
        .put("quantity", quantity)
        .put("effective_date", effectiveDate.toIsoString())
        .put("expires_at", expiresAt?.toIsoString() ?: JSONObject.NULL)
        .put("reason", reason.trim())
        .put("idempotency_key", idempotencyKey)
      val json = remoteDataSource.callAction(jwt, "grant_opening_balance", actor.tenantId, extra)
      LeavePhase03BRemoteMapper.parseLedgerEntry(json.getJSONObject("transaction"), actor.tenantId)
    }.onSuccess { markSyncedNow() }
  }

  suspend fun adjustBalance(
    actor: AttendanceActorContext,
    leaveTypes: List<LeaveTypeConfig>,
    policies: List<LeavePolicyFoundation>,
    employeeId: String,
    leaveTypeId: String,
    quantity: Double,
    effectiveDate: AttendanceDate,
    reason: String,
    idempotencyKey: String,
    isReversal: Boolean = false,
    reversesTransactionId: String? = null,
  ): Result<LeaveLedgerEntry> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    val jwt = resolveRequiredJwt("menyesuaikan saldo cuti")
      .getOrElse { return@withLock Result.failure(it) }

    return@withLock runRemote {
      val extra = JSONObject()
        .put("employee_id", employeeId)
        .put("leave_type_id", leaveTypeId)
        .put("quantity", quantity)
        .put("effective_date", effectiveDate.toIsoString())
        .put("reason", reason.trim())
        .put("idempotency_key", idempotencyKey)
        .put("is_reversal", isReversal)
        .put("reverses_transaction_id", reversesTransactionId ?: JSONObject.NULL)
      val json = remoteDataSource.callAction(jwt, "adjust_leave_balance", actor.tenantId, extra)
      LeavePhase03BRemoteMapper.parseLedgerEntry(json.getJSONObject("transaction"), actor.tenantId)
    }.onSuccess { markSyncedNow() }
  }

  suspend fun runAccrual(
    actor: AttendanceActorContext,
    leaveTypes: List<LeaveTypeConfig>,
    policies: List<LeavePolicyFoundation>,
    leaveTypeId: String,
    periodKey: String,
    asOfDate: AttendanceDate,
    idempotencyKey: String,
  ): Result<LeaveAccrualRunRecord> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    val jwt = resolveRequiredJwt("menjalankan akrual cuti")
      .getOrElse { return@withLock Result.failure(it) }

    return@withLock runRemote {
      val extra = JSONObject()
        .put("leave_type_id", leaveTypeId)
        .put("period_key", periodKey)
        .put("as_of_date", asOfDate.toIsoString())
        .put("idempotency_key", idempotencyKey)
      val json = remoteDataSource.callAction(jwt, "run_leave_accrual", actor.tenantId, extra)
      LeavePhase03BRemoteMapper.parseAccrualRun(json.getJSONObject("run"), actor.tenantId)
    }.onSuccess { markSyncedNow() }
  }

  suspend fun runCarryOverAndExpiration(
    actor: AttendanceActorContext,
    leaveTypes: List<LeaveTypeConfig>,
    policies: List<LeavePolicyFoundation>,
    leaveTypeId: String,
    periodKey: String,
    asOfDate: AttendanceDate,
    idempotencyKey: String,
  ): Result<LeaveAccrualRunRecord> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    val jwt = resolveRequiredJwt("menjalankan carry-over dan kedaluwarsa")
      .getOrElse { return@withLock Result.failure(it) }

    return@withLock runRemote {
      val extra = JSONObject()
        .put("leave_type_id", leaveTypeId)
        .put("period_key", periodKey)
        .put("as_of_date", asOfDate.toIsoString())
        .put("idempotency_key", idempotencyKey)
      val json = remoteDataSource.callAction(jwt, "run_leave_carry_over_expiration", actor.tenantId, extra)
      LeavePhase03BRemoteMapper.parseAccrualRun(json.getJSONObject("run"), actor.tenantId)
    }.onSuccess { markSyncedNow() }
  }

  suspend fun reconcileLedger(
    actor: AttendanceActorContext,
    leaveTypes: List<LeaveTypeConfig>,
    employeeId: String? = null,
    leaveTypeId: String? = null,
  ): Result<LeaveReconciliationResult> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    val jwt = resolveRequiredJwt("merekonsiliasi ledger cuti")
      .getOrElse { return@withLock Result.failure(it) }

    return@withLock runRemote {
      val extra = JSONObject()
      if (!employeeId.isNullOrBlank()) extra.put("employee_id", employeeId)
      if (!leaveTypeId.isNullOrBlank()) extra.put("leave_type_id", leaveTypeId)
      val json = remoteDataSource.callAction(jwt, "reconcile_leave_balance_ledger", actor.tenantId, extra)
      LeavePhase03BRemoteMapper.parseReconciliation(json)
    }.onSuccess {
      _reconciliation.value = it
      markSyncedNow()
    }
  }
}

object NexSharedLeaveBalanceRepositoryRegistry {
  private val repositories = ConcurrentHashMap<String, NexLeavePhase03BRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexLeavePhase03BRepository {
    val repo = repositories.getOrPut(tenantId) {
      NexLeavePhase03BRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    if (suspendAccessTokenProvider != null) {
      repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    }
    return repo
  }
}
