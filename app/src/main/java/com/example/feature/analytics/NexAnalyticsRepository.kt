package com.example.feature.analytics

import android.content.Context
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
 * NEXHR PHASE 03F — SUPABASE-FIRST REALTIME WORKFORCE ANALYTICS REPOSITORY
 *
 * Production invariants:
 * - Supabase PostgreSQL is the SINGLE source of truth.
 * - STRICT FAIL-CLOSED: zero dummy metrics, zero static chart values, zero mock fallback.
 * - Clears cached state immediately on tenant switch.
 * - hasLoadedOnce guard prevents plain Employees from firing unnecessary Realtime fetches.
 * - Targeted resync on Realtime changes & reconnect resync.
 */
class NexAnalyticsRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
  private val mutex = Mutex()

  private val _dashboard = MutableStateFlow(AnalyticsDashboardSnapshot())
  val dashboard: StateFlow<AnalyticsDashboardSnapshot> = _dashboard.asStateFlow()

  private val _bootstrap = MutableStateFlow(AnalyticsBootstrapSnapshot())
  val bootstrap: StateFlow<AnalyticsBootstrapSnapshot> = _bootstrap.asStateFlow()

  private val _reportResult = MutableStateFlow<ReportExecutionResult?>(null)
  val reportResult: StateFlow<ReportExecutionResult?> = _reportResult.asStateFlow()

  private val _syncState = MutableStateFlow<AnalyticsSyncState>(AnalyticsSyncState.Idle)
  val syncState: StateFlow<AnalyticsSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  private val _activeFilter = MutableStateFlow(AnalyticsFilter())
  val activeFilter: StateFlow<AnalyticsFilter> = _activeFilter.asStateFlow()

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
      _dashboard.value = AnalyticsDashboardSnapshot()
      _bootstrap.value = AnalyticsBootstrapSnapshot()
      _reportResult.value = null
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
      _syncState.value = AnalyticsSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = AnalyticsSyncState.Error(msg, isBlocked = true)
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
      val msg = t.message ?: "Gagal memuat data analitik workforce dari Supabase."
      _syncState.value = AnalyticsSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  suspend fun loadAll(
    actor: AttendanceActorContext,
    filter: AnalyticsFilter = _activeFilter.value,
    bearerJwt: String? = null,
  ): Result<AnalyticsDashboardSnapshot> = mutex.withLock {
    hasLoadedOnce = true
    _activeFilter.value = filter
    _syncState.value = AnalyticsSyncState.Loading

    val dashPayload = JSONObject()
      .put("timezone_id", filter.timezoneId)
      .apply {
        filter.startDate?.let { put("start_date", it) }
        filter.endDate?.let { put("end_date", it) }
        filter.branchId?.let { put("branch_id", it) }
        filter.departmentId?.let { put("department_id", it) }
        filter.divisionId?.let { put("division_id", it) }
        filter.positionId?.let { put("position_id", it) }
        filter.jobLevelId?.let { put("job_level_id", it) }
        filter.employmentStatus?.let { put("employment_status", it) }
        filter.employmentType?.let { put("employment_type", it) }
      }
    val dashRes = invokeGateway(actor, "wfa_dashboard", dashPayload, bearerJwt)
    if (dashRes.isFailure) return@withLock Result.failure(dashRes.exceptionOrNull()!!)

    val bootRes = invokeGateway(actor, "wfa_bootstrap", bearerJwt = bearerJwt)
    if (bootRes.isSuccess) {
      _bootstrap.value = AnalyticsRemoteMapper.parseBootstrap(bootRes.getOrThrow())
    }

    val parsed = AnalyticsRemoteMapper.parseDashboard(dashRes.getOrThrow())
    _dashboard.value = parsed
    _lastSyncedAtEpochMs.value = clockEpochMs()
    _isStale.value = false
    _syncState.value = AnalyticsSyncState.Success()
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
    if (table in SupabaseRealtimeClient.ANALYTICS_TABLES) {
      mutex.withLock {
        val bootRes = invokeGateway(actor, "wfa_bootstrap")
        if (bootRes.isSuccess) {
          _bootstrap.value = AnalyticsRemoteMapper.parseBootstrap(bootRes.getOrThrow())
          _lastSyncedAtEpochMs.value = clockEpochMs()
          _isStale.value = false
        }
      }
    } else {
      loadAll(actor, _activeFilter.value)
    }
  }

  suspend fun evaluateInsights(
    actor: AttendanceActorContext,
    startDate: String? = _activeFilter.value.startDate,
    endDate: String? = _activeFilter.value.endDate,
  ): Result<Int> = mutex.withLock {
    val payload = JSONObject().apply {
      startDate?.let { put("start_date", it) }
      endDate?.let { put("end_date", it) }
    }
    val res = invokeGateway(actor, "wfa_evaluate_insights", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val root = res.getOrThrow()
    val count = root.optInt("generated_count", 0)
    val insights = AnalyticsRemoteMapper.parseInsights(root.optJSONArray("insights"))
    _bootstrap.value = _bootstrap.value.copy(insights = insights)
    _dashboard.value = _dashboard.value.copy(insights = insights)
    _syncState.value = AnalyticsSyncState.Success("Evaluasi insight selesai ($count temuan berbasis data).")
    Result.success(count)
  }

  suspend fun upsertPreferences(
    actor: AttendanceActorContext,
    prefs: AnalyticsPreferences,
  ): Result<AnalyticsPreferences> = mutex.withLock {
    val payload = JSONObject()
      .put("default_timezone_id", prefs.defaultTimezoneId)
      .put("min_attendance_rate_pct", prefs.minAttendanceRatePct)
      .put("max_late_rate_pct", prefs.maxLateRatePct)
      .put("max_overtime_hours_per_employee", prefs.maxOvertimeHoursPerEmployee)
      .put("max_leave_utilization_pct", prefs.maxLeaveUtilizationPct)
      .put("max_monthly_turnover_pct", prefs.maxMonthlyTurnoverPct)
      .put("shortage_alert_gap_pct", prefs.shortageAlertGapPct)
      .put("min_shift_coverage_pct", prefs.minShiftCoveragePct)
      .put("small_group_min_size", prefs.smallGroupMinSize)
      .put("new_hire_retention_days", prefs.newHireRetentionDays)
    val res = invokeGateway(actor, "wfa_upsert_preferences", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val saved = AnalyticsRemoteMapper.parsePreferences(res.getOrThrow().optJSONObject("preferences")) ?: prefs
    _bootstrap.value = _bootstrap.value.copy(preferences = saved)
    _syncState.value = AnalyticsSyncState.Success("Threshold analitik tenant berhasil disimpan.")
    Result.success(saved)
  }

  suspend fun saveReportDefinition(
    actor: AttendanceActorContext,
    code: String,
    title: String,
    category: ReportCategory,
    selectedFields: List<String>,
    startDate: String?,
    endDate: String?,
    isShared: Boolean,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("report_code", code)
      .put("title", title)
      .put("category", category.name)
      .put("selected_fields", JSONArray(selectedFields))
      .put("is_shared", isShared)
      .apply {
        startDate?.let { put("date_range_start", it) }
        endDate?.let { put("date_range_end", it) }
      }
    val res = invokeGateway(actor, "wfa_upsert_report_def", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    _syncState.value = AnalyticsSyncState.Success("Konfigurasi laporan $code tersimpan.")
    Result.success(Unit)
  }

  suspend fun runCustomReport(
    actor: AttendanceActorContext,
    category: ReportCategory,
    selectedFields: List<String>,
    startDate: String?,
    endDate: String?,
    branchId: String? = null,
    departmentId: String? = null,
    reportDefinitionId: String? = null,
    limit: Int = 200,
    offset: Int = 0,
  ): Result<ReportExecutionResult> = mutex.withLock {
    _syncState.value = AnalyticsSyncState.Loading
    val payload = JSONObject()
      .put("category", category.name)
      .put("selected_fields", JSONArray(selectedFields))
      .put("limit", limit)
      .put("offset", offset)
      .apply {
        startDate?.let { put("start_date", it) }
        endDate?.let { put("end_date", it) }
        branchId?.let { put("branch_id", it) }
        departmentId?.let { put("department_id", it) }
        reportDefinitionId?.let { put("report_definition_id", it) }
      }
    val res = invokeGateway(actor, "wfa_run_report", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val parsed = AnalyticsRemoteMapper.parseReportResult(res.getOrThrow())
    _reportResult.value = parsed
    _syncState.value = AnalyticsSyncState.Success("Laporan ${parsed.category.label} dimuat (${parsed.rowCount} baris).")
    Result.success(parsed)
  }

  suspend fun exportCurrentReport(
    context: Context,
    actor: AttendanceActorContext,
    result: ReportExecutionResult,
    format: ExportFormat,
  ): Result<ExportArtifact> = mutex.withLock {
    val artifactRes = AnalyticsExportEngine.writeExportToAppCache(
      context = context,
      result = result,
      format = format,
      companyName = actor.companyName,
    )
    if (artifactRes.isFailure) {
      val msg = artifactRes.exceptionOrNull()?.message ?: "Gagal membuat file ekspor."
      _syncState.value = AnalyticsSyncState.Error(msg)
      return@withLock Result.failure(artifactRes.exceptionOrNull()!!)
    }
    val artifact = artifactRes.getOrThrow()
    val auditPayload = JSONObject()
      .put("category", result.category.name)
      .put("export_format", format.name)
      .put("file_name", artifact.fileName)
      .put("exported_fields", JSONArray(result.columns))
      .put("row_count", artifact.rowCount)
      .put("file_size_bytes", artifact.fileSizeBytes)
      .put("sha256_checksum", artifact.sha256Hex)
      .apply {
        if (result.runId.isNotBlank()) put("report_run_id", result.runId)
      }
    val auditRes = invokeGateway(actor, "wfa_record_export", auditPayload)
    if (auditRes.isSuccess) {
      _syncState.value = AnalyticsSyncState.Success("File ${artifact.fileName} dibuat & tercatat di Export Center.")
    } else {
      _syncState.value = AnalyticsSyncState.Success("File ${artifact.fileName} dibuat (${artifact.fileSizeBytes} B); log audit gagal disinkronkan.")
    }
    Result.success(artifact)
  }
}

object NexSharedAnalyticsRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexAnalyticsRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexAnalyticsRepository {
    val repo = repos.getOrPut(tenantId) {
      NexAnalyticsRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
