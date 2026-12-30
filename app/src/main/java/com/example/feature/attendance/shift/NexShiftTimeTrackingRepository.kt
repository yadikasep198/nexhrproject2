package com.example.feature.attendance.shift

import com.example.core.auth.AuthBackendMode
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * NEXHR PHASE 02D — SHIFT & TIME TRACKING REPOSITORY
 *
 * Uses `nexhr-attendance-gateway` Edge Function when live Supabase credentials are present;
 * reports `BLOCKED_NOT_CONFIGURED` honestly otherwise. Never sends `service_role` or client timestamps.
 */
class NexShiftTimeTrackingRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val engine: ShiftTimeTrackingEngine = ShiftTimeTrackingEngine(),
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
) {
  private val txMutex = Mutex()
  private var state = ScheduleDirectoryState()

  val mode: AuthBackendMode
    get() =
      if (configProvider().isConfigured) AuthBackendMode.LIVE_SUPABASE
      else AuthBackendMode.BLOCKED_NOT_CONFIGURED

  fun snapshotState(): ScheduleDirectoryState = state

  suspend fun upsertShift(
    actor: AttendanceActorContext,
    shift: ShiftDefinition,
    bearerJwt: String? = null,
  ): Result<ShiftDefinition> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val days = JSONArray().apply { shift.applicableDays.sorted().forEach { put(it) } }
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "upsert_shift_definition",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("shift_id", shift.id.takeIf { it.isNotBlank() })
            .put("code", shift.code)
            .put("name", shift.name)
            .put("shift_type", shift.shiftType.name)
            .put("start_time", ShiftDefinition.formatMinute(shift.startMinuteOfDay))
            .put("end_time", ShiftDefinition.formatMinute(shift.endMinuteOfDay))
            .put("break_minutes", shift.breakMinutes)
            .put("deduct_break_from_work", shift.deductBreakFromWork)
            .put("work_duration_target_minutes", shift.workDurationTargetMinutes)
            .put("check_in_tolerance_minutes", shift.checkInToleranceMinutes)
            .put("check_out_tolerance_minutes", shift.checkOutToleranceMinutes)
            .put("grace_period_minutes", shift.gracePeriodMinutes)
            .put("applicable_days", days)
            .put("is_overnight", shift.isOvernight)
            .put("timezone_id", shift.timezoneId)
            .put("effective_date", shift.effectiveDateIso)
            .put("is_active", shift.isActive),
        )
      }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.upsertShift(state, actor, shift).map { next ->
      state = next
      next.shifts[shift.id] ?: shift
    }
  }

  suspend fun listShifts(
    actor: AttendanceActorContext,
    includeInactive: Boolean = false,
    bearerJwt: String? = null,
  ): Result<List<ShiftDefinition>> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "list_shift_definitions",
          tenantId = actor.tenantId,
          extra = JSONObject().put("include_inactive", includeInactive),
        )
      }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
    }
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    return Result.success(
      state.shifts.values
        .filter { it.tenantId == actor.tenantId && (it.isActive || includeInactive) }
        .sortedBy { it.code }
    )
  }

  suspend fun assignSchedule(
    actor: AttendanceActorContext,
    scopeType: ScheduleScopeType,
    scopeTargetId: String,
    shiftId: String,
    effectiveFromIso: String,
    effectiveToIso: String? = null,
    workScheduleId: String? = null,
    reason: String = "",
    bearerJwt: String? = null,
  ): Result<ScheduleAssignmentRecord> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "assign_work_schedule",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("scope_type", scopeType.name)
            .put("scope_target_id", scopeTargetId)
            .put("shift_id", shiftId)
            .put("effective_from", effectiveFromIso)
            .put("effective_to", effectiveToIso)
            .put("work_schedule_id", workScheduleId)
            .put("reason", reason),
        )
      }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.assignSchedule(
      state, actor, scopeType, scopeTargetId, shiftId, effectiveFromIso, effectiveToIso, workScheduleId, reason
    ).map { (next, rec) ->
      state = next
      rec
    }
  }

  suspend fun resolveAssignedShift(
    actor: AttendanceActorContext,
    employeeId: String,
    workDateIso: String,
    bearerJwt: String? = null,
  ): Result<ShiftDefinition?> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "resolve_assigned_shift",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("employee_id", employeeId)
            .put("work_date", workDateIso),
        )
      }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
    }
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    return Result.success(
      engine.resolveAssignedShift(
        state, actor.tenantId, employeeId, workDateIso, actor.teamId, actor.departmentId, actor.branchId
      )
    )
  }

  suspend fun recordBreak(
    actor: AttendanceActorContext,
    attendanceRecordId: String,
    eventType: BreakEventType,
    idempotencyKey: String,
    note: String = "",
    bearerJwt: String? = null,
  ): Result<AttendanceBreakEvent> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "record_attendance_break",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("attendance_record_id", attendanceRecordId)
            .put("event_type", eventType.name)
            .put("idempotency_key", idempotencyKey)
            .put("note", note),
        )
      }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.recordBreakEvent(state, actor, attendanceRecordId, eventType, idempotencyKey, note)
      .map { (next, ev) ->
        state = next
        ev
      }
  }

  suspend fun reconcileTime(
    actor: AttendanceActorContext,
    attendanceRecordId: String,
    workDateIso: String,
    shift: ShiftDefinition?,
    actualCheckInEpochMs: Long?,
    actualCheckOutEpochMs: Long?,
    bearerJwt: String? = null,
  ): Result<TimeTrackingBreakdown> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "reconcile_attendance_time",
          tenantId = actor.tenantId,
          extra = JSONObject().put("attendance_record_id", attendanceRecordId),
        )
      }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
    }
    val empId = actor.employeeId ?: return Result.failure(IllegalStateException("Identitas karyawan diperlukan."))
    return Result.success(
      engine.calculateTimeBreakdown(
        tenantId = actor.tenantId,
        employeeId = empId,
        attendanceRecordId = attendanceRecordId,
        workDateIso = workDateIso,
        shift = shift,
        actualCheckInEpochMs = actualCheckInEpochMs,
        actualCheckOutEpochMs = actualCheckOutEpochMs,
        breakEvents = state.breakEvents,
      )
    )
  }

  suspend fun listScheduleHistory(
    actor: AttendanceActorContext,
    scopeTargetId: String? = null,
    limit: Int = 50,
    bearerJwt: String? = null,
  ): Result<List<ScheduleAssignmentHistoryEntry>> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "list_schedule_history",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("scope_target_id", scopeTargetId)
            .put("limit", limit),
        )
      }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
    }
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    return Result.success(
      state.history
        .filter { it.tenantId == actor.tenantId && (scopeTargetId == null || it.scopeTargetId == scopeTargetId) }
        .take(limit.coerceIn(1, 100))
    )
  }
}
