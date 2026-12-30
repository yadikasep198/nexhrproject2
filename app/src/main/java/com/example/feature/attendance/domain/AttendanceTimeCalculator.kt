package com.example.feature.attendance.domain

import com.example.feature.dashboard.domain.AttendanceStatus

/**
 * Pure Kotlin domain calculator & validation rules for Attendance, Shifts, Overtime, Corrections,
 * Approval Transitions, and Offline Sync retry scheduling.
 */
object AttendanceTimeCalculator {

  fun isLeapYear(year: Int): Boolean =
    (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

  fun daysInMonth(year: Int, month: Int): Int =
    when (month) {
      1, 3, 5, 7, 8, 10, 12 -> 31
      4, 6, 9, 11 -> 30
      2 -> if (isLeapYear(year)) 29 else 28
      else -> throw IllegalArgumentException("Bulan tidak valid: $month")
    }

  /** ISO day-of-week: 1 = Senin (Mon) .. 7 = Minggu (Sun) using Sakamoto's algorithm. */
  fun dayOfWeekIso(date: AttendanceDate): Int {
    val offsets = intArrayOf(0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4)
    val y = if (date.month < 3) date.year - 1 else date.year
    val sunZero = (y + y / 4 - y / 100 + y / 400 + offsets[date.month - 1] + date.day) % 7
    return if (sunZero == 0) 7 else sunZero
  }

  fun dayShortId(date: AttendanceDate): String =
    when (dayOfWeekIso(date)) {
      1 -> "Sen"
      2 -> "Sel"
      3 -> "Rab"
      4 -> "Kam"
      5 -> "Jum"
      6 -> "Sab"
      else -> "Min"
    }

  fun dayNameId(date: AttendanceDate): String =
    when (dayOfWeekIso(date)) {
      1 -> "Senin"
      2 -> "Selasa"
      3 -> "Rabu"
      4 -> "Kamis"
      5 -> "Jumat"
      6 -> "Sabtu"
      else -> "Minggu"
    }

  fun monthShortId(month: Int): String =
    when (month) {
      1 -> "Jan"
      2 -> "Feb"
      3 -> "Mar"
      4 -> "Apr"
      5 -> "Mei"
      6 -> "Jun"
      7 -> "Jul"
      8 -> "Agu"
      9 -> "Sep"
      10 -> "Okt"
      11 -> "Nov"
      12 -> "Des"
      else -> "-"
    }

  fun monthNameId(month: Int): String =
    when (month) {
      1 -> "Januari"
      2 -> "Februari"
      3 -> "Maret"
      4 -> "April"
      5 -> "Mei"
      6 -> "Juni"
      7 -> "Juli"
      8 -> "Agustus"
      9 -> "September"
      10 -> "Oktober"
      11 -> "November"
      12 -> "Desember"
      else -> "-"
    }

  fun previousMonth(year: Int, month: Int): Pair<Int, Int> =
    if (month == 1) (year - 1) to 12 else year to (month - 1)

  fun nextMonth(year: Int, month: Int): Pair<Int, Int> =
    if (month == 12) (year + 1) to 1 else year to (month + 1)

  fun addDays(date: AttendanceDate, days: Int): AttendanceDate {
    var y = date.year
    var m = date.month
    var d = date.day + days
    while (d > daysInMonth(y, m)) {
      d -= daysInMonth(y, m)
      val next = nextMonth(y, m)
      y = next.first
      m = next.second
    }
    while (d < 1) {
      val prev = previousMonth(y, m)
      y = prev.first
      m = prev.second
      d += daysInMonth(y, m)
    }
    return AttendanceDate(y, m, d)
  }

  /** Calculates duration in minutes between start and end; adds 24h when crossing midnight. */
  fun calculateDurationMinutes(
    start: AttendanceClockTime,
    end: AttendanceClockTime,
    crossesMidnight: Boolean = false,
  ): Int {
    val startMin = start.toMinutesOfDay()
    val endMin = end.toMinutesOfDay()
    return when {
      crossesMidnight -> (24 * 60 - startMin) + endMin
      endMin >= startMin -> endMin - startMin
      else -> -1
    }
  }

  /** Calculates gross duration for a shift, supporting overnight shifts cleanly. */
  fun calculateShiftGrossMinutes(shift: ShiftDefinition): Int =
    calculateDurationMinutes(shift.startTime, shift.endTime, crossesMidnight = shift.isOvernight)

  /** Calculates net paid/scheduled work minutes after deducting unpaid break. */
  fun calculateShiftNetMinutes(shift: ShiftDefinition): Int =
    (calculateShiftGrossMinutes(shift) - shift.breakMinutes.coerceAtLeast(0)).coerceAtLeast(0)

  fun formatDuration(minutes: Int): String {
    if (minutes <= 0) return "0j 0m"
    val h = minutes / 60
    val m = minutes % 60
    return "${h}j ${m}m"
  }

  fun calculateLateMinutes(checkIn: AttendanceClockTime, shift: ShiftDefinition): Int {
    if (shift.type == ShiftType.FLEKSIBEL) return 0
    val diff =
      if (shift.isOvernight && checkIn.hour < 12 && shift.startTime.hour >= 12) {
        (checkIn.toMinutesOfDay() + 24 * 60) - shift.startTime.toMinutesOfDay()
      } else {
        checkIn.toMinutesOfDay() - shift.startTime.toMinutesOfDay()
      }
    return if (diff > shift.graceLateMinutes) diff else 0
  }

  fun resolveOverviewStatus(
    coreStatus: AttendanceStatus,
    todayBadge: AttendanceDayBadgeStatus? = null,
    lateMinutes: Int = 0,
  ): AttendanceOverviewStatus =
    when (todayBadge) {
      AttendanceDayBadgeStatus.LEAVE -> AttendanceOverviewStatus.CUTI
      AttendanceDayBadgeStatus.PERMIT -> AttendanceOverviewStatus.IZIN
      AttendanceDayBadgeStatus.NATIONAL_HOLIDAY, AttendanceDayBadgeStatus.OFF ->
        AttendanceOverviewStatus.LIBUR
      AttendanceDayBadgeStatus.NEEDS_CORRECTION -> AttendanceOverviewStatus.PERLU_KOREKSI
      AttendanceDayBadgeStatus.PENDING_VERIFICATION -> AttendanceOverviewStatus.PENDING_VERIFICATION
      else ->
        when (coreStatus) {
          AttendanceStatus.NOT_CHECKED_IN -> AttendanceOverviewStatus.BELUM_ABSEN
          AttendanceStatus.CHECKED_IN ->
            if (lateMinutes > 0) AttendanceOverviewStatus.TERLAMBAT
            else AttendanceOverviewStatus.SEDANG_BEKERJA
          AttendanceStatus.PENDING_VERIFICATION -> AttendanceOverviewStatus.PENDING_VERIFICATION
          AttendanceStatus.CHECKED_OUT -> AttendanceOverviewStatus.SUDAH_CHECK_OUT
        }
    }

  /** Builds a Monday-first 6-week (42-cell) or 5-week (35-cell) calendar grid for the target month. */
  fun buildCalendarMonthGrid(
    year: Int,
    month: Int,
    today: AttendanceDate,
    assignments: List<ShiftAssignment>,
    history: List<AttendanceHistoryItem>,
  ): List<AttendanceCalendarDay> {
    val assignmentMap = assignments.associateBy { it.date }
    val historyMap = history.associateBy { it.date }
    val firstOfMonth = AttendanceDate(year, month, 1)
    val leadingDays = dayOfWeekIso(firstOfMonth) - 1
    val daysCount = daysInMonth(year, month)
    val totalCells = if (leadingDays + daysCount > 35) 42 else 35
    val gridStart = addDays(firstOfMonth, -leadingDays)

    return (0 until totalCells).map { offset ->
      val date = addDays(gridStart, offset)
      AttendanceCalendarDay(
        date = date,
        inCurrentMonth = date.year == year && date.month == month,
        isToday = date == today,
        shiftAssignment = assignmentMap[date],
        attendanceRecord = historyMap[date],
      )
    }
  }

  /** Validates an overtime request against time integrity, shift conflict, and tenant policy. */
  fun validateOvertimeRequest(
    date: AttendanceDate?,
    startTimeRaw: String,
    endTimeRaw: String,
    crossesMidnight: Boolean,
    reason: String,
    workDone: String,
    policy: OvertimePolicy,
    shiftOnDate: ShiftAssignment?,
    currentMonthApprovedAndPendingMinutes: Int,
  ): OvertimeValidationResult {
    if (date == null) {
      return OvertimeValidationResult.Invalid("Tanggal lembur wajib diisi (format YYYY-MM-DD).")
    }
    val start = AttendanceClockTime.parse(startTimeRaw)
      ?: return OvertimeValidationResult.Invalid("Jam mulai tidak valid. Gunakan format HH:mm.")
    val end = AttendanceClockTime.parse(endTimeRaw)
      ?: return OvertimeValidationResult.Invalid("Jam selesai tidak valid. Gunakan format HH:mm.")
    val duration = calculateDurationMinutes(start, end, crossesMidnight)
    if (duration <= 0) {
      return OvertimeValidationResult.Invalid(
        "Jam selesai harus setelah jam mulai (aktifkan Lintas Hari bila melewati tengah malam)."
      )
    }
    if (duration < policy.minMinutesPerRequest) {
      return OvertimeValidationResult.Invalid(
        "Durasi lembur minimal ${policy.minMinutesPerRequest} menit."
      )
    }
    if (duration > policy.maxMinutesPerDay) {
      return OvertimeValidationResult.Invalid(
        "Durasi lembur melebihi batas kebijakan harian (${formatDuration(policy.maxMinutesPerDay)})."
      )
    }
    if (policy.maxMinutesPerMonth > 0 &&
      currentMonthApprovedAndPendingMinutes + duration > policy.maxMinutesPerMonth
    ) {
      return OvertimeValidationResult.Invalid(
        "Total lembur periode ini melebihi batas kebijakan (${formatDuration(policy.maxMinutesPerMonth)})."
      )
    }
    if (!policy.allowHolidayOvertime && shiftOnDate?.isHoliday == true) {
      return OvertimeValidationResult.Invalid(
        "Kebijakan perusahaan tidak mengizinkan lembur pada hari libur nasional."
      )
    }
    // Check overlap with regular shift window (if any and not holiday/off day).
    val shift = shiftOnDate?.shift
    if (shift != null && !shiftOnDate.isOffDay && !shiftOnDate.isHoliday && shift.type != ShiftType.FLEKSIBEL) {
      val shiftStart = shift.startTime.toMinutesOfDay()
      val shiftEnd = shiftStart + calculateShiftGrossMinutes(shift)
      val otStart =
        if (shift.isOvernight && start.hour < 12 && shiftStart >= 12 * 60) {
          start.toMinutesOfDay() + 24 * 60
        } else start.toMinutesOfDay()
      val otEnd = otStart + duration
      val overlaps = otStart < shiftEnd && otEnd > shiftStart
      if (overlaps) {
        return OvertimeValidationResult.Invalid(
          "Jam lembur bentrok dengan jadwal ${shift.name} (${shift.timeRangeLabel})."
        )
      }
    }
    if (reason.trim().length < 5) {
      return OvertimeValidationResult.Invalid("Alasan lembur wajib diisi minimal 5 karakter.")
    }
    if (policy.requireWorkDone && workDone.trim().length < 5) {
      return OvertimeValidationResult.Invalid(
        "Rincian pekerjaan yang diselesaikan wajib diisi minimal 5 karakter."
      )
    }
    return OvertimeValidationResult.Valid(
      date = date,
      startTime = start,
      endTime = end,
      durationMinutes = duration,
    )
  }

  /** Validates an attendance correction request prior to queueing for manager/HR approval. */
  fun validateCorrectionRequest(
    date: AttendanceDate?,
    type: AttendanceCorrectionType,
    expectedTimeRaw: String,
    reason: String,
    existingRecordStatus: AttendanceDayBadgeStatus? = null,
  ): CorrectionValidationResult {
    if (date == null) {
      return CorrectionValidationResult.Invalid("Tanggal absensi wajib diisi (format YYYY-MM-DD).")
    }
    if (existingRecordStatus == AttendanceDayBadgeStatus.NATIONAL_HOLIDAY &&
      type != AttendanceCorrectionType.MISSING_RECORD
    ) {
      return CorrectionValidationResult.Invalid(
        "Tanggal tersebut adalah hari libur nasional. Gunakan tipe 'Data absensi tidak tercatat' bila lembur/piket."
      )
    }
    val requiresClock = type != AttendanceCorrectionType.LOCATION_ISSUE
    val parsedExpected =
      if (requiresClock) {
        AttendanceClockTime.parse(expectedTimeRaw)
          ?: return CorrectionValidationResult.Invalid(
            "Jam seharusnya wajib diisi dengan format HH:mm (contoh 08:55)."
          )
      } else {
        AttendanceClockTime.parse(expectedTimeRaw)
      }
    if (reason.trim().length < 8) {
      return CorrectionValidationResult.Invalid("Alasan koreksi wajib diisi minimal 8 karakter.")
    }
    return CorrectionValidationResult.Valid(
      date = date,
      expectedTimeLabel = parsedExpected?.format() ?: expectedTimeRaw.trim().ifBlank { "Verifikasi lokasi" },
    )
  }

  /** Guards approval workflow transitions and forbids employee self-approval. */
  fun canTransitionApproval(
    from: ApprovalStatus,
    to: ApprovalStatus,
    isSelfApprover: Boolean,
  ): Boolean {
    if (isSelfApprover && (to == ApprovalStatus.APPROVED || to == ApprovalStatus.REJECTED)) {
      return false
    }
    return when (from) {
      ApprovalStatus.DRAFT -> to == ApprovalStatus.SUBMITTED || to == ApprovalStatus.CANCELLED
      ApprovalStatus.SUBMITTED ->
        to == ApprovalStatus.PENDING_APPROVAL ||
          to == ApprovalStatus.APPROVED ||
          to == ApprovalStatus.REJECTED ||
          to == ApprovalStatus.CANCELLED
      ApprovalStatus.PENDING_APPROVAL ->
        to == ApprovalStatus.APPROVED ||
          to == ApprovalStatus.REJECTED ||
          to == ApprovalStatus.CANCELLED
      ApprovalStatus.APPROVED,
      ApprovalStatus.REJECTED,
      ApprovalStatus.CANCELLED -> false
    }
  }

  /** Exponential backoff (30s, 120s, 480s) for retryable offline attendance operations. */
  fun nextRetryBackoffMs(retryCount: Int): Long {
    val clamped = retryCount.coerceIn(0, 5)
    return 30_000L * (1L shl (clamped * 2).coerceAtMost(6))
  }

  fun canRetryOperation(operation: PendingOperation): Boolean =
    operation.status != SyncStatus.SYNCED && operation.retryCount < operation.maxRetries
}

sealed interface OvertimeValidationResult {
  data class Valid(
    val date: AttendanceDate,
    val startTime: AttendanceClockTime,
    val endTime: AttendanceClockTime,
    val durationMinutes: Int,
  ) : OvertimeValidationResult

  data class Invalid(val message: String) : OvertimeValidationResult
}

sealed interface CorrectionValidationResult {
  data class Valid(
    val date: AttendanceDate,
    val expectedTimeLabel: String,
  ) : CorrectionValidationResult

  data class Invalid(val message: String) : CorrectionValidationResult
}
