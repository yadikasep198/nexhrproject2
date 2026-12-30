package com.example.feature.attendance.shift

import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.geofence.ALLOWED_INDONESIA_TIMEZONES
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * NEXHR PHASE 02D — SHIFT, SCHEDULE ASSIGNMENT & TIME TRACKING ENGINE
 *
 * Guarantees:
 * - Zero hardcoded company shifts; tenant-isolated CRUD & effective-dated assignments.
 * - Overnight shift safe (single workDate anchored to shift start date; zero negative durations).
 * - Server UTC timestamps authoritative; timezone resolution restricted to WIB/WITA/WIT.
 * - Supports multiple break events, break deduction policies & unrecorded break detection.
 * - Incomplete sessions never fabricate check-out times.
 * - Schedule mutations append immutable history and NEVER overwrite finalized attendance.
 */
class ShiftTimeTrackingEngine(
  private val serverClockMs: () -> Long = { System.currentTimeMillis() },
) {

  private val shiftManagers =
    setOf(NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN, NexRole.HR_ADMIN, NexRole.HR_MANAGER)
  private val scheduleAssigners =
    setOf(
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.BRANCH_MANAGER,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.SUPERVISOR,
    )

  fun upsertShift(
    state: ScheduleDirectoryState,
    actor: AttendanceActorContext,
    shift: ShiftDefinition,
  ): Result<ScheduleDirectoryState> {
    if (!actor.isSessionValid || actor.role !in shiftManagers) {
      return Result.failure(SecurityException("Akses ditolak: izin pengelolaan shift diperlukan."))
    }
    if (shift.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    if (shift.code.isBlank() || shift.name.isBlank()) {
      return Result.failure(IllegalArgumentException("Kode dan nama shift wajib diisi."))
    }
    if (shift.timezoneId !in ALLOWED_INDONESIA_TIMEZONES) {
      return Result.failure(IllegalArgumentException("Timezone harus Asia/Jakarta, Asia/Makassar, atau Asia/Jayapura."))
    }
    if (shift.startMinuteOfDay !in 0..1439 || shift.endMinuteOfDay !in 0..1439) {
      return Result.failure(IllegalArgumentException("Waktu mulai/selesai shift tidak valid."))
    }
    if (shift.breakMinutes !in 0..240) {
      return Result.failure(IllegalArgumentException("Durasi istirahat harus antara 0 dan 240 menit."))
    }
    if (shift.workDurationTargetMinutes !in 0..1440) {
      return Result.failure(IllegalArgumentException("Target durasi kerja harus antara 0 dan 1440 menit."))
    }
    val duplicateCode = state.shifts.values.any {
      it.tenantId == shift.tenantId &&
        it.id != shift.id &&
        it.code.equals(shift.code.trim(), ignoreCase = true)
    }
    if (duplicateCode) {
      return Result.failure(IllegalStateException("Kode shift '${shift.code}' sudah digunakan pada tenant ini."))
    }
    val normalized = shift.copy(
      code = shift.code.trim().uppercase(Locale.US),
      name = shift.name.trim(),
      isOvernight = shift.isOvernight || (shift.endMinuteOfDay <= shift.startMinuteOfDay && shift.shiftType != ShiftType.FLEXIBLE),
    )
    return Result.success(state.copy(shifts = state.shifts + (normalized.id to normalized)))
  }

  fun setShiftActive(
    state: ScheduleDirectoryState,
    actor: AttendanceActorContext,
    shiftId: String,
    active: Boolean,
  ): Result<ScheduleDirectoryState> {
    if (!actor.isSessionValid || actor.role !in shiftManagers) {
      return Result.failure(SecurityException("Akses ditolak: izin pengelolaan shift diperlukan."))
    }
    val existing = state.shifts[shiftId]
      ?: return Result.failure(IllegalArgumentException("Shift tidak ditemukan."))
    if (existing.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    return Result.success(state.copy(shifts = state.shifts + (shiftId to existing.copy(isActive = active))))
  }

  fun upsertScheduleTemplate(
    state: ScheduleDirectoryState,
    actor: AttendanceActorContext,
    schedule: WorkScheduleTemplate,
  ): Result<ScheduleDirectoryState> {
    if (!actor.isSessionValid || actor.role !in shiftManagers) {
      return Result.failure(SecurityException("Akses ditolak: izin pengelolaan jadwal kerja diperlukan."))
    }
    if (schedule.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    val refShift = state.shifts[schedule.defaultShiftId]
      ?: return Result.failure(IllegalArgumentException("Shift referensi tidak ditemukan."))
    if (refShift.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Shift referensi milik tenant lain."))
    }
    if (schedule.effectiveToIso != null && schedule.effectiveToIso < schedule.effectiveFromIso) {
      return Result.failure(IllegalArgumentException("Tanggal akhir jadwal tidak boleh mendahului tanggal efektif."))
    }
    return Result.success(state.copy(schedules = state.schedules + (schedule.id to schedule)))
  }

  fun assignSchedule(
    state: ScheduleDirectoryState,
    actor: AttendanceActorContext,
    scopeType: ScheduleScopeType,
    scopeTargetId: String,
    shiftId: String,
    effectiveFromIso: String,
    effectiveToIso: String? = null,
    workScheduleId: String? = null,
    reason: String = "",
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<ScheduleDirectoryState, ScheduleAssignmentRecord>> {
    if (!actor.isSessionValid || actor.role !in scheduleAssigners) {
      return Result.failure(SecurityException("Akses ditolak: izin penetapan jadwal diperlukan."))
    }
    if (effectiveToIso != null && effectiveToIso < effectiveFromIso) {
      return Result.failure(IllegalArgumentException("Tanggal akhir tidak boleh mendahului tanggal efektif."))
    }
    val shift = state.shifts[shiftId]
      ?: return Result.failure(IllegalArgumentException("Shift tidak ditemukan."))
    if (shift.tenantId != actor.tenantId || !shift.isActive) {
      return Result.failure(IllegalStateException("Shift harus aktif dan berada dalam tenant yang sama."))
    }
    // Non-tenant-wide roles cannot assign tenant-wide branches outside their own scope
    if (actor.role == NexRole.BRANCH_MANAGER && scopeType == ScheduleScopeType.BRANCH && scopeTargetId != actor.branchId) {
      return Result.failure(SecurityException("Branch Manager hanya dapat menetapkan jadwal cabangnya sendiri."))
    }
    if (actor.role == NexRole.DEPARTMENT_MANAGER && scopeType == ScheduleScopeType.DEPARTMENT && scopeTargetId != actor.departmentId) {
      return Result.failure(SecurityException("Department Manager hanya dapat menetapkan jadwal departemennya sendiri."))
    }

    val prevDayIso = shiftIsoDate(effectiveFromIso, -1)
    var previousShiftId: String? = null
    var action = "ASSIGNED"

    val updatedAssignments =
      state.assignments.map { existing ->
        if (existing.tenantId == actor.tenantId &&
          existing.scopeType == scopeType &&
          existing.scopeTargetId == scopeTargetId &&
          existing.isActive &&
          (existing.effectiveToIso == null || existing.effectiveToIso >= effectiveFromIso)
        ) {
          previousShiftId = existing.shiftId
          action = "REPLACED"
          if (existing.effectiveFromIso < effectiveFromIso) {
            existing.copy(effectiveToIso = prevDayIso)
          } else {
            existing.copy(isActive = false)
          }
        } else {
          existing
        }
      }

    val created = ScheduleAssignmentRecord(
      id = "sassign-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      scopeType = scopeType,
      scopeTargetId = scopeTargetId,
      workScheduleId = workScheduleId,
      shiftId = shiftId,
      effectiveFromIso = effectiveFromIso,
      effectiveToIso = effectiveToIso,
      timezoneId = shift.timezoneId,
      isActive = true,
      createdByUserId = actor.authUserId,
      createdAtEpochMs = serverNowEpochMs,
    )
    val hist = ScheduleAssignmentHistoryEntry(
      id = "shist-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      assignmentId = created.id,
      action = action,
      previousShiftId = previousShiftId,
      newShiftId = shiftId,
      scopeType = scopeType,
      scopeTargetId = scopeTargetId,
      effectiveFromIso = effectiveFromIso,
      effectiveToIso = effectiveToIso,
      reason = reason.trim(),
      actorUserId = actor.authUserId,
      recordedAtEpochMs = serverNowEpochMs,
    )
    val nextState = state.copy(
      assignments = updatedAssignments + created,
      history = listOf(hist) + state.history,
    )
    return Result.success(nextState to created)
  }

  fun assignBulkEmployees(
    state: ScheduleDirectoryState,
    actor: AttendanceActorContext,
    employeeIds: List<String>,
    shiftId: String,
    effectiveFromIso: String,
    effectiveToIso: String? = null,
    reason: String = "Penetapan jadwal massal",
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<ScheduleDirectoryState> {
    if (employeeIds.isEmpty()) return Result.failure(IllegalArgumentException("Daftar karyawan kosong."))
    var current = state
    for (empId in employeeIds.distinct()) {
      current = assignSchedule(
        state = current,
        actor = actor,
        scopeType = ScheduleScopeType.EMPLOYEE,
        scopeTargetId = empId,
        shiftId = shiftId,
        effectiveFromIso = effectiveFromIso,
        effectiveToIso = effectiveToIso,
        reason = reason,
        serverNowEpochMs = serverNowEpochMs,
      ).getOrElse { return Result.failure(it) }.first
    }
    return Result.success(current)
  }

  fun upsertException(
    state: ScheduleDirectoryState,
    actor: AttendanceActorContext,
    exception: ScheduleExceptionRecord,
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<ScheduleDirectoryState> {
    if (!actor.isSessionValid || actor.role !in shiftManagers) {
      return Result.failure(SecurityException("Akses ditolak: izin pengecualian jadwal diperlukan."))
    }
    if (exception.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    val hist = ScheduleAssignmentHistoryEntry(
      id = "shist-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      assignmentId = exception.id,
      action = "EXCEPTION_CREATED",
      newShiftId = exception.overrideShiftId,
      scopeType = if (exception.employeeId != null) ScheduleScopeType.EMPLOYEE else ScheduleScopeType.BRANCH,
      scopeTargetId = exception.employeeId ?: exception.branchId ?: actor.tenantId,
      effectiveFromIso = exception.exceptionDateIso,
      reason = exception.note.ifBlank { exception.exceptionType.label },
      actorUserId = actor.authUserId,
      recordedAtEpochMs = serverNowEpochMs,
    )
    return Result.success(
      state.copy(
        exceptions = state.exceptions + exception,
        history = listOf(hist) + state.history,
      )
    )
  }

  /**
   * Priority resolution: Exception -> Employee -> Team -> Department -> Branch.
   * Returns null for HOLIDAY / REST_DAY exceptions or when no effective assignment exists.
   */
  fun resolveAssignedShift(
    state: ScheduleDirectoryState,
    tenantId: String,
    employeeId: String,
    workDateIso: String,
    teamId: String? = null,
    departmentId: String? = null,
    branchId: String? = null,
  ): ShiftDefinition? {
    val exc =
      state.exceptions
        .filter { it.tenantId == tenantId && it.isActive && it.exceptionDateIso == workDateIso }
        .filter {
          it.employeeId == employeeId ||
            (it.employeeId == null && it.branchId != null && it.branchId == branchId) ||
            (it.employeeId == null && it.branchId == null)
        }
        .sortedWith(
          compareByDescending<ScheduleExceptionRecord> { it.employeeId != null }
            .thenByDescending { it.branchId != null }
        )
        .firstOrNull()

    if (exc != null) {
      if (exc.exceptionType in setOf(ScheduleExceptionType.HOLIDAY, ScheduleExceptionType.REST_DAY)) {
        return null
      }
      exc.overrideShiftId?.let { id -> state.shifts[id]?.takeIf { it.tenantId == tenantId } }?.let { return it }
    }

    val candidates =
      state.assignments.filter { a ->
        a.tenantId == tenantId &&
          a.isActive &&
          a.effectiveFromIso <= workDateIso &&
          (a.effectiveToIso == null || a.effectiveToIso >= workDateIso) &&
          when (a.scopeType) {
            ScheduleScopeType.EMPLOYEE -> a.scopeTargetId == employeeId
            ScheduleScopeType.TEAM -> teamId != null && a.scopeTargetId == teamId
            ScheduleScopeType.DEPARTMENT -> departmentId != null && a.scopeTargetId == departmentId
            ScheduleScopeType.BRANCH -> branchId != null && a.scopeTargetId == branchId
          }
      }

    val winner =
      candidates
        .sortedWith(
          compareBy<ScheduleAssignmentRecord> {
            when (it.scopeType) {
              ScheduleScopeType.EMPLOYEE -> 1
              ScheduleScopeType.TEAM -> 2
              ScheduleScopeType.DEPARTMENT -> 3
              ScheduleScopeType.BRANCH -> 4
            }
          }.thenByDescending { it.effectiveFromIso }
        )
        .firstOrNull() ?: return null

    return state.shifts[winner.shiftId]?.takeIf { it.tenantId == tenantId }
  }

  fun recordBreakEvent(
    state: ScheduleDirectoryState,
    actor: AttendanceActorContext,
    attendanceRecordId: String,
    eventType: BreakEventType,
    idempotencyKey: String,
    note: String = "",
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<ScheduleDirectoryState, AttendanceBreakEvent>> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    val empId = actor.employeeId?.takeIf { it.isNotBlank() }
      ?: return Result.failure(IllegalStateException("Akun non-karyawan tidak memiliki sesi istirahat absensi."))
    if (idempotencyKey.isBlank()) return Result.failure(IllegalArgumentException("idempotency_key wajib diisi."))

    val existing = state.breakEvents.firstOrNull {
      it.tenantId == actor.tenantId && it.idempotencyKey == idempotencyKey
    }
    if (existing != null) return Result.success(state to existing)

    val ev = AttendanceBreakEvent(
      id = "brk-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      attendanceRecordId = attendanceRecordId,
      employeeId = empId,
      eventType = eventType,
      serverRecordedAtEpochMs = serverNowEpochMs,
      idempotencyKey = idempotencyKey,
      note = note.trim(),
    )
    return Result.success(state.copy(breakEvents = state.breakEvents + ev) to ev)
  }

  /**
   * Computes timezone-correct, overnight-safe working duration breakdown.
   * Never fabricates check-out time when session is incomplete.
   */
  fun calculateTimeBreakdown(
    tenantId: String,
    employeeId: String,
    attendanceRecordId: String?,
    workDateIso: String,
    shift: ShiftDefinition?,
    actualCheckInEpochMs: Long?,
    actualCheckOutEpochMs: Long?,
    breakEvents: List<AttendanceBreakEvent> = emptyList(),
    sourceEventIds: List<String> = emptyList(),
  ): TimeTrackingBreakdown {
    val tzId = shift?.timezoneId?.takeIf { it in ALLOWED_INDONESIA_TIMEZONES } ?: "Asia/Jakarta"
    val isOvernight = shift?.isOvernight == true
    val schedStartMs = shift?.let { dateTimeToEpochMs(workDateIso, it.startMinuteOfDay, tzId) }
    val schedEndMs = shift?.let {
      val endDate = if (it.isOvernight) shiftIsoDate(workDateIso, 1) else workDateIso
      dateTimeToEpochMs(endDate, it.endMinuteOfDay, tzId)
    }

    val pairedBreaks =
      breakEvents
        .filter { it.tenantId == tenantId && (attendanceRecordId == null || it.attendanceRecordId == attendanceRecordId) }
        .sortedBy { it.serverRecordedAtEpochMs }

    var actualBreakMinutes = 0
    var openStartMs: Long? = null
    var breakStatus = BreakTrackingStatus.NO_BREAK
    for (ev in pairedBreaks) {
      if (ev.eventType == BreakEventType.START) {
        openStartMs = ev.serverRecordedAtEpochMs
        breakStatus = BreakTrackingStatus.ON_BREAK
      } else if (ev.eventType == BreakEventType.END && openStartMs != null) {
        actualBreakMinutes += ((ev.serverRecordedAtEpochMs - openStartMs) / 60_000L).toInt().coerceAtLeast(0)
        openStartMs = null
        breakStatus = BreakTrackingStatus.COMPLETED
      }
    }

    val scheduledBreak = shift?.breakMinutes ?: 0
    val deductBreak = shift?.deductBreakFromWork ?: true
    val scheduledWork = shift?.scheduledNetMinutes ?: 0

    // If policy deducts break and shift ended without recorded breaks, flag UNRECORDED (do NOT silently guess actual break)
    if (breakStatus == BreakTrackingStatus.NO_BREAK && deductBreak && scheduledBreak > 0 && actualCheckOutEpochMs != null) {
      breakStatus = BreakTrackingStatus.UNRECORDED
    }

    val isIncomplete = actualCheckInEpochMs != null && actualCheckOutEpochMs == null
    val grossMinutes =
      if (actualCheckInEpochMs != null && actualCheckOutEpochMs != null && actualCheckOutEpochMs >= actualCheckInEpochMs) {
        ((actualCheckOutEpochMs - actualCheckInEpochMs) / 60_000L).toInt().coerceAtLeast(0)
      } else {
        0
      }

    val deductedBreak = if (deductBreak) actualBreakMinutes else 0
    val netMinutes = if (isIncomplete || actualCheckInEpochMs == null) 0 else (grossMinutes - deductedBreak).coerceAtLeast(0)
    val variance = if (actualCheckOutEpochMs != null) netMinutes - scheduledWork else 0

    val lateMinutes =
      if (shift != null && shift.shiftType != ShiftType.FLEXIBLE && actualCheckInEpochMs != null && schedStartMs != null) {
        val delta = ((actualCheckInEpochMs - schedStartMs) / 60_000L).toInt()
        val allowed = shift.checkInToleranceMinutes + shift.gracePeriodMinutes
        if (delta > allowed) delta else 0
      } else {
        0
      }

    val earlyDepartureMinutes =
      if (shift != null && shift.shiftType != ShiftType.FLEXIBLE && actualCheckOutEpochMs != null && schedEndMs != null) {
        val delta = ((schedEndMs - actualCheckOutEpochMs) / 60_000L).toInt()
        if (delta > shift.checkOutToleranceMinutes) delta else 0
      } else {
        0
      }

    return TimeTrackingBreakdown(
      tenantId = tenantId,
      employeeId = employeeId,
      attendanceRecordId = attendanceRecordId,
      workDateIso = workDateIso,
      timezoneId = tzId,
      shiftId = shift?.id,
      shiftName = shift?.name ?: "Jadwal Fleksibel",
      isOvernightShift = isOvernight,
      scheduledStartEpochMs = schedStartMs,
      scheduledEndEpochMs = schedEndMs,
      actualCheckInEpochMs = actualCheckInEpochMs,
      actualCheckOutEpochMs = actualCheckOutEpochMs,
      grossDurationMinutes = grossMinutes,
      scheduledBreakMinutes = scheduledBreak,
      actualBreakMinutes = actualBreakMinutes,
      deductedBreakMinutes = deductedBreak,
      netWorkingDurationMinutes = netMinutes,
      scheduledWorkingMinutes = scheduledWork,
      varianceMinutes = variance,
      lateMinutes = lateMinutes,
      earlyDepartureMinutes = earlyDepartureMinutes,
      breakStatus = breakStatus,
      isIncomplete = isIncomplete,
      sourceEventIds = sourceEventIds,
    )
  }

  /**
   * Resolves the official work date in the company/shift timezone from a UTC timestamp.
   * For overnight shifts checked out in early morning hours (before end + buffer), anchors back to shift start date.
   */
  fun resolveOfficialWorkDateIso(
    utcEpochMs: Long,
    timezoneId: String,
    activeOvernightStartDateIso: String? = null,
  ): String {
    if (!activeOvernightStartDateIso.isNullOrBlank()) return activeOvernightStartDateIso
    val safeTz = if (timezoneId in ALLOWED_INDONESIA_TIMEZONES) timezoneId else "Asia/Jakarta"
    val cal = Calendar.getInstance(TimeZone.getTimeZone(safeTz)).apply { timeInMillis = utcEpochMs }
    return String.format(
      Locale.US,
      "%04d-%02d-%02d",
      cal.get(Calendar.YEAR),
      cal.get(Calendar.MONTH) + 1,
      cal.get(Calendar.DAY_OF_MONTH),
    )
  }

  fun dateTimeToEpochMs(isoDate: String, minuteOfDay: Int, timezoneId: String): Long {
    val parts = isoDate.split("-").map { it.toInt() }
    val safeTz = if (timezoneId in ALLOWED_INDONESIA_TIMEZONES) timezoneId else "Asia/Jakarta"
    return Calendar.getInstance(TimeZone.getTimeZone(safeTz)).apply {
      clear()
      set(Calendar.YEAR, parts[0])
      set(Calendar.MONTH, parts[1] - 1)
      set(Calendar.DAY_OF_MONTH, parts[2])
      set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
      set(Calendar.MINUTE, minuteOfDay % 60)
      set(Calendar.SECOND, 0)
      set(Calendar.MILLISECOND, 0)
    }.timeInMillis
  }

  fun shiftIsoDate(isoDate: String, deltaDays: Int): String {
    val parts = isoDate.split("-").map { it.toInt() }
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
      clear()
      set(Calendar.YEAR, parts[0])
      set(Calendar.MONTH, parts[1] - 1)
      set(Calendar.DAY_OF_MONTH, parts[2])
      add(Calendar.DAY_OF_MONTH, deltaDays)
    }
    return String.format(
      Locale.US,
      "%04d-%02d-%02d",
      cal.get(Calendar.YEAR),
      cal.get(Calendar.MONTH) + 1,
      cal.get(Calendar.DAY_OF_MONTH),
    )
  }

  fun formatDurationMinutes(minutes: Int): String {
    val safe = minutes.coerceAtLeast(0)
    return "${safe / 60}j ${safe % 60}m"
  }
}
