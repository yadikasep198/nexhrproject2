package com.example.feature.calendar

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
 * NEXHR PHASE 03D — SUPABASE-FIRST REALTIME HOLIDAY CALENDAR & AVAILABILITY REPOSITORY
 *
 * Production invariants:
 * - Supabase PostgreSQL is the SINGLE source of truth.
 * - STRICT FAIL-CLOSED: zero hardcoded national/company holidays, zero mock/local fallback.
 * - Clears cached state immediately on tenant switch.
 * - Deduplicates rapid Realtime events and performs full resync on reconnect.
 */
class NexCalendarRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(CalendarBootstrapSnapshot())
  val snapshot: StateFlow<CalendarBootstrapSnapshot> = _snapshot.asStateFlow()

  private val _employeeAvailability = MutableStateFlow<List<EmployeeAvailabilityDay>>(emptyList())
  val employeeAvailability: StateFlow<List<EmployeeAvailabilityDay>> = _employeeAvailability.asStateFlow()

  private val _syncState = MutableStateFlow<CalendarSyncState>(CalendarSyncState.Idle)
  val syncState: StateFlow<CalendarSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var lastYear: Int? = null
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
      _snapshot.value = CalendarBootstrapSnapshot()
      _employeeAvailability.value = emptyList()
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
      _syncState.value = CalendarSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = CalendarSyncState.Error(msg, isBlocked = true)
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
      val msg = t.message ?: "Gagal menghubungi server kalender Supabase."
      _syncState.value = CalendarSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  suspend fun loadBootstrap(
    actor: AttendanceActorContext,
    year: Int,
    startDate: String,
    endDate: String,
    bearerJwt: String? = null,
  ): Result<CalendarBootstrapSnapshot> = mutex.withLock {
    lastYear = year
    lastRangeStart = startDate
    lastRangeEnd = endDate
    _syncState.value = CalendarSyncState.Loading
    val res = invokeGateway(
      actor = actor,
      action = "cal_bootstrap",
      extra = JSONObject()
        .put("year", year)
        .put("start_date", startDate)
        .put("end_date", endDate),
      bearerJwt = bearerJwt,
    )
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val parsed = CalendarRemoteMapper.parseBootstrap(res.getOrThrow())
    _snapshot.value = parsed
    _employeeAvailability.value = parsed.personalAvailability
    _lastSyncedAtEpochMs.value = clockEpochMs()
    _isStale.value = false
    _syncState.value = CalendarSyncState.Success()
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
    val year = lastYear ?: return
    val start = lastRangeStart ?: return
    val end = lastRangeEnd ?: return
    loadBootstrap(actor, year, start, end)
  }

  suspend fun upsertHoliday(
    actor: AttendanceActorContext,
    holidayId: String? = null,
    holidayDate: String? = null,
    name: String? = null,
    description: String = "",
    category: HolidayCategory = HolidayCategory.COMPANY,
    scopeType: HolidayScopeType = HolidayScopeType.COMPANY,
    branchId: String? = null,
    departmentId: String? = null,
    employeeGroupCode: String? = null,
    provinceCode: String? = null,
    cityName: String? = null,
    partialStartTime: String? = null,
    partialEndTime: String? = null,
    sourceReference: String = "",
    validationStatus: HolidayValidationStatus = HolidayValidationStatus.DRAFT,
    archive: Boolean = false,
  ): Result<HolidayCalendarEntry> = mutex.withLock {
    val payload = JSONObject()
      .put("holiday_id", holidayId)
      .put("holiday_date", holidayDate)
      .put("name", name)
      .put("description", description)
      .put("holiday_category", category.name)
      .put("scope_type", scopeType.name)
      .put("branch_id", branchId)
      .put("department_id", departmentId)
      .put("employee_group_code", employeeGroupCode)
      .put("province_code", provinceCode)
      .put("city_name", cityName)
      .put("partial_start_time", partialStartTime)
      .put("partial_end_time", partialEndTime)
      .put("source_reference", sourceReference)
      .put("validation_status", validationStatus.name)
      .put("archive", archive)
    val res = invokeGateway(actor, "cal_upsert_holiday", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val holiday = CalendarRemoteMapper.parseHoliday(res.getOrThrow().optJSONObject("holiday") ?: res.getOrThrow())
    _syncState.value = CalendarSyncState.Success(
      if (archive) "Hari libur diarsipkan." else "Hari libur ${holiday.name} tersimpan (${holiday.validationStatus.label})."
    )
    Result.success(holiday)
  }

  suspend fun importHolidaysBatch(
    actor: AttendanceActorContext,
    items: List<HolidayBatchImportInput>,
    sourceReference: String,
  ): Result<HolidayBatchImportResult> = mutex.withLock {
    val arr = JSONArray().apply {
      items.forEach { item ->
        put(
          JSONObject()
            .put("holiday_date", item.holidayDate)
            .put("name", item.name)
            .put("holiday_category", item.holidayCategory.name)
            .put("description", item.description),
        )
      }
    }
    val payload = JSONObject()
      .put("holidays", arr)
      .put("source_reference", sourceReference.trim())
    val res = invokeGateway(actor, "cal_import_holidays", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val parsed = CalendarRemoteMapper.parseImportResult(res.getOrThrow())
    _syncState.value = CalendarSyncState.Success(
      "Impor selesai: ${parsed.imported} ditambahkan, ${parsed.skipped} dilewati."
    )
    Result.success(parsed)
  }

  suspend fun upsertWorkingDayPolicy(
    actor: AttendanceActorContext,
    code: String,
    name: String,
    workweekType: WorkweekType,
    scopeType: String = "COMPANY",
    branchId: String? = null,
    workingDays: List<Int>,
    weeklyRestDays: List<Int>,
    specialOperatingDates: List<String> = emptyList(),
    timezoneId: String = "Asia/Jakarta",
    effectiveFrom: String,
    effectiveTo: String? = null,
    legalBasis: String = "",
  ): Result<WorkingDayPolicy> = mutex.withLock {
    val payload = JSONObject()
      .put("code", code)
      .put("name", name)
      .put("workweek_type", workweekType.name)
      .put("scope_type", scopeType)
      .put("branch_id", branchId)
      .put("working_days", JSONArray(workingDays))
      .put("weekly_rest_days", JSONArray(weeklyRestDays))
      .put("special_operating_dates", JSONArray(specialOperatingDates))
      .put("timezone_id", timezoneId)
      .put("effective_from", effectiveFrom)
      .put("effective_to", effectiveTo)
      .put("legal_basis", legalBasis)
    val res = invokeGateway(actor, "cal_upsert_workday_policy", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val policy = CalendarRemoteMapper.parseWorkingDayPolicy(res.getOrThrow().optJSONObject("policy") ?: res.getOrThrow())
    _syncState.value = CalendarSyncState.Success("Kebijakan hari kerja ${policy.code} v${policy.version} tersimpan.")
    Result.success(policy)
  }

  suspend fun upsertAvailabilityOverride(
    actor: AttendanceActorContext,
    employeeId: String,
    startDate: String,
    endDate: String,
    status: AvailabilityStatus,
    publicLabel: String,
    internalReason: String = "",
    isSensitive: Boolean = false,
  ): Result<AvailabilityOverride> = mutex.withLock {
    val payload = JSONObject()
      .put("employee_id", employeeId)
      .put("start_date", startDate)
      .put("end_date", endDate)
      .put("availability_status", status.name)
      .put("public_label", publicLabel)
      .put("internal_reason", internalReason)
      .put("is_sensitive", isSensitive)
    val res = invokeGateway(actor, "cal_upsert_override", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val ov = CalendarRemoteMapper.parseOverride(res.getOrThrow().optJSONObject("override") ?: res.getOrThrow())
    _syncState.value = CalendarSyncState.Success("Override ketersediaan tersimpan (${ov.publicLabel}).")
    Result.success(ov)
  }

  suspend fun publishCalendar(
    actor: AttendanceActorContext,
    calendarYear: Int,
    scopeType: String = "COMPANY",
    branchId: String? = null,
    note: String = "",
  ): Result<CalendarPublication> = mutex.withLock {
    val payload = JSONObject()
      .put("calendar_year", calendarYear)
      .put("scope_type", scopeType)
      .put("branch_id", branchId)
      .put("note", note)
    val res = invokeGateway(actor, "cal_publish", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val pub = CalendarRemoteMapper.parsePublication(res.getOrThrow().optJSONObject("publication") ?: res.getOrThrow())
    _syncState.value = CalendarSyncState.Success("Kalender $calendarYear v${pub.version} dipublikasikan (${pub.holidayCount} hari libur).")
    Result.success(pub)
  }

  suspend fun computeEmployeeAvailability(
    actor: AttendanceActorContext,
    startDate: String,
    endDate: String,
    employeeId: String? = null,
  ): Result<List<EmployeeAvailabilityDay>> = mutex.withLock {
    val payload = JSONObject()
      .put("start_date", startDate)
      .put("end_date", endDate)
      .put("employee_id", employeeId?.takeIf { it.isNotBlank() })
    val res = invokeGateway(actor, "cal_compute_availability", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val days = CalendarRemoteMapper.parseAvailabilityDays(res.getOrThrow())
    _employeeAvailability.value = days
    Result.success(days)
  }

  suspend fun validateAssignment(
    actor: AttendanceActorContext,
    employeeId: String,
    targetDate: String,
  ): Result<AssignmentValidationResult> = mutex.withLock {
    val payload = JSONObject()
      .put("employee_id", employeeId)
      .put("target_date", targetDate)
    val res = invokeGateway(actor, "cal_validate_assignment", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    Result.success(CalendarRemoteMapper.parseValidationResult(res.getOrThrow()))
  }
}

object NexSharedCalendarRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexCalendarRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexCalendarRepository {
    val repo = repos.getOrPut(tenantId) {
      NexCalendarRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
