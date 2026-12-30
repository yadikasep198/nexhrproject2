package com.example.feature.attendance.domain

/**
 * Pure Kotlin calendar date (1-indexed month & day) to stay compatible with Android API 24+
 * without requiring core library desugaring.
 */
data class AttendanceDate(
  val year: Int,
  val month: Int,
  val day: Int,
) : Comparable<AttendanceDate> {
  override fun compareTo(other: AttendanceDate): Int =
    compareValuesBy(this, other, AttendanceDate::year, AttendanceDate::month, AttendanceDate::day)

  fun toIsoString(): String = "%04d-%02d-%02d".format(year, month, day)

  fun toShortIndonesian(): String = "$day ${AttendanceTimeCalculator.monthShortId(month)} $year"

  fun toFullIndonesian(): String =
    "${AttendanceTimeCalculator.dayNameId(this)}, $day ${AttendanceTimeCalculator.monthNameId(month)} $year"

  companion object {
    fun parseIso(raw: String): AttendanceDate? {
      val parts = raw.trim().split("-")
      if (parts.size != 3) return null
      val y = parts[0].toIntOrNull() ?: return null
      val m = parts[1].toIntOrNull() ?: return null
      val d = parts[2].toIntOrNull() ?: return null
      if (m !in 1..12) return null
      val maxDay = AttendanceTimeCalculator.daysInMonth(y, m)
      if (d !in 1..maxDay) return null
      return AttendanceDate(y, m, d)
    }
  }
}

/** Pure Kotlin 24-hour clock time (0..23 hour, 0..59 minute). */
data class AttendanceClockTime(
  val hour: Int,
  val minute: Int,
) : Comparable<AttendanceClockTime> {
  init {
    require(hour in 0..23) { "Jam harus di antara 0..23" }
    require(minute in 0..59) { "Menit harus di antara 0..59" }
  }

  fun toMinutesOfDay(): Int = hour * 60 + minute

  fun format(): String = "%02d:%02d".format(hour, minute)

  override fun compareTo(other: AttendanceClockTime): Int =
    toMinutesOfDay().compareTo(other.toMinutesOfDay())

  companion object {
    fun parse(raw: String): AttendanceClockTime? {
      val parts = raw.trim().split(":")
      if (parts.size != 2) return null
      val h = parts[0].toIntOrNull() ?: return null
      val m = parts[1].toIntOrNull() ?: return null
      if (h !in 0..23 || m !in 0..59) return null
      return AttendanceClockTime(h, m)
    }
  }
}

/** High-level status displayed on the Attendance Overview hero badge. */
enum class AttendanceOverviewStatus(val label: String) {
  BELUM_ABSEN("Belum Absen"),
  SUDAH_CHECK_IN("Sudah Check-in"),
  SEDANG_BEKERJA("Sedang Bekerja"),
  SUDAH_CHECK_OUT("Sudah Check-out"),
  TERLAMBAT("Terlambat"),
  IZIN("Izin"),
  CUTI("Cuti"),
  LIBUR("Libur"),
  PENDING_VERIFICATION("Pending Verification"),
  PERLU_KOREKSI("Perlu Koreksi"),
}

/** Status badge displayed on daily attendance history & calendar markers. */
enum class AttendanceDayBadgeStatus(val label: String) {
  TODAY("Hari Ini"),
  PRESENT("Hadir"),
  LATE("Terlambat"),
  PERMIT("Izin"),
  LEAVE("Cuti"),
  OFF("Libur"),
  NATIONAL_HOLIDAY("Libur Nasional"),
  ABSENT("Tidak Hadir"),
  PENDING_VERIFICATION("Pending"),
  NEEDS_CORRECTION("Perlu Koreksi"),
}

enum class ShiftType(val label: String) {
  PAGI("Pagi"),
  SIANG("Siang"),
  MALAM("Malam"),
  FLEKSIBEL("Fleksibel"),
  KHUSUS("Khusus"),
  LINTAS_HARI("Lintas Hari"),
}

enum class SyncStatus(val label: String) {
  SYNCED("Tersinkron"),
  PENDING("Menunggu Sinkron"),
  FAILED("Gagal Sinkron"),
}

enum class ApprovalStatus(val label: String) {
  DRAFT("Draft"),
  SUBMITTED("Diajukan"),
  PENDING_APPROVAL("Menunggu Persetujuan"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  CANCELLED("Dibatalkan"),
}

enum class AttendanceCorrectionType(val label: String) {
  FORGOT_CHECK_IN("Check-in terlupa"),
  FORGOT_CHECK_OUT("Check-out terlupa"),
  WRONG_CHECK_IN_TIME("Jam masuk salah"),
  WRONG_CHECK_OUT_TIME("Jam pulang salah"),
  LOCATION_ISSUE("Lokasi bermasalah"),
  MISSING_RECORD("Data absensi tidak tercatat"),
}

enum class PendingOperationType {
  CHECK_IN,
  CHECK_OUT,
  OVERTIME_SUBMIT,
  CORRECTION_SUBMIT,
}

data class ShiftDefinition(
  val id: String,
  val name: String,
  val type: ShiftType,
  val startTime: AttendanceClockTime,
  val endTime: AttendanceClockTime,
  val breakMinutes: Int = 60,
  val graceLateMinutes: Int = 0,
  val isOvernight: Boolean = endTime.toMinutesOfDay() < startTime.toMinutesOfDay(),
  val timezoneId: String = "Asia/Jakarta",
  val timezoneLabel: String = "WIB",
) {
  val timeRangeLabel: String
    get() =
      if (isOvernight) "${startTime.format()}–${endTime.format()} (+1 hr) $timezoneLabel"
      else "${startTime.format()}–${endTime.format()} $timezoneLabel"
}

data class ShiftAssignment(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val date: AttendanceDate,
  val shift: ShiftDefinition?,
  val workplaceName: String,
  val isOffDay: Boolean = false,
  val isHoliday: Boolean = false,
  val holidayName: String? = null,
  val leaveLabel: String? = null,
  val note: String? = null,
)

data class AttendanceHistoryItem(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val date: AttendanceDate,
  val checkIn: AttendanceClockTime?,
  val checkOut: AttendanceClockTime?,
  val crossesMidnight: Boolean = false,
  val durationMinutes: Int,
  val lateMinutes: Int = 0,
  val workplaceName: String,
  val shiftName: String,
  val status: AttendanceDayBadgeStatus,
  val note: String? = null,
  val syncStatus: SyncStatus = SyncStatus.SYNCED,
  val isPreviewData: Boolean = true,
) {
  val dayShort: String get() = AttendanceTimeCalculator.dayShortId(date)
  val dateNumber: String get() = date.day.toString()

  val timeRangeLabel: String
    get() =
      when {
        checkIn != null && checkOut != null -> {
          val suffix = if (crossesMidnight) " (+1)" else ""
          "${checkIn.format()} – ${checkOut.format()}$suffix"
        }
        checkIn != null -> "${checkIn.format()} – --:--"
        else -> "--:-- – --:--"
      }

  val subtitle: String
    get() {
      val duration = AttendanceTimeCalculator.formatDuration(durationMinutes)
      return when {
        !note.isNullOrBlank() -> note
        status == AttendanceDayBadgeStatus.OFF -> "Akhir pekan • -"
        status == AttendanceDayBadgeStatus.NATIONAL_HOLIDAY -> "Libur nasional • -"
        else -> "$workplaceName • $duration"
      }
    }
}

data class AttendanceCalendarDay(
  val date: AttendanceDate,
  val inCurrentMonth: Boolean,
  val isToday: Boolean,
  val shiftAssignment: ShiftAssignment?,
  val attendanceRecord: AttendanceHistoryItem?,
) {
  val isHoliday: Boolean
    get() = shiftAssignment?.isHoliday == true ||
      attendanceRecord?.status == AttendanceDayBadgeStatus.NATIONAL_HOLIDAY

  val isOffDay: Boolean
    get() = shiftAssignment?.isOffDay == true ||
      attendanceRecord?.status == AttendanceDayBadgeStatus.OFF

  val leaveLabel: String?
    get() = shiftAssignment?.leaveLabel

  val isOvernightShift: Boolean
    get() = shiftAssignment?.shift?.isOvernight == true

  val markerStatus: AttendanceDayBadgeStatus?
    get() =
      when {
        isHoliday -> AttendanceDayBadgeStatus.NATIONAL_HOLIDAY
        attendanceRecord != null -> attendanceRecord.status
        !leaveLabel.isNullOrBlank() -> AttendanceDayBadgeStatus.LEAVE
        isOffDay -> AttendanceDayBadgeStatus.OFF
        else -> null
      }
}

data class ApprovalStepRecord(
  val stepOrder: Int,
  val approverName: String,
  val approverRole: String,
  val status: ApprovalStatus,
  val decidedAtLabel: String? = null,
  val note: String? = null,
)

data class OvertimePolicy(
  val minMinutesPerRequest: Int = 30,
  val maxMinutesPerDay: Int = 240,
  val maxMinutesPerMonth: Int = 2400,
  val allowHolidayOvertime: Boolean = true,
  val requireWorkDone: Boolean = true,
  val policyNotice: String =
    "Estimasi kompensasi lembur dihitung oleh mesin Payroll backend berdasarkan kebijakan tenant dan regulasi ketenagakerjaan.",
)

data class OvertimeRequest(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val date: AttendanceDate,
  val startTime: AttendanceClockTime,
  val endTime: AttendanceClockTime,
  val crossesMidnight: Boolean = false,
  val durationMinutes: Int,
  val reason: String,
  val workDone: String,
  val attachmentName: String? = null,
  val status: ApprovalStatus,
  val submittedAtLabel: String,
  val approverName: String,
  val approvalSteps: List<ApprovalStepRecord> = emptyList(),
  val rejectionNote: String? = null,
  val syncStatus: SyncStatus = SyncStatus.PENDING,
  val isPreviewData: Boolean = true,
)

data class OvertimeSummary(
  val periodLabel: String,
  val totalApprovedMinutes: Int,
  val totalPendingMinutes: Int,
  val pendingCount: Int,
  val approvedCount: Int,
  val rejectedCount: Int,
)

data class AttendanceCorrectionAudit(
  val fieldName: String,
  val oldValue: String,
  val newValue: String,
  val changedBy: String,
  val changedAtLabel: String,
)

data class AttendanceCorrection(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val targetDate: AttendanceDate,
  val type: AttendanceCorrectionType,
  val recordedTimeLabel: String,
  val expectedTimeLabel: String,
  val reason: String,
  val attachmentName: String? = null,
  val status: ApprovalStatus,
  val submittedAtLabel: String,
  val approverName: String,
  val approvalSteps: List<ApprovalStepRecord> = emptyList(),
  val rejectionNote: String? = null,
  val auditTrail: List<AttendanceCorrectionAudit> = emptyList(),
  val syncStatus: SyncStatus = SyncStatus.PENDING,
  val isPreviewData: Boolean = true,
)

data class PendingOperation(
  val idempotencyKey: String,
  val tenantId: String,
  val operationType: PendingOperationType,
  val payloadSummary: String,
  val deviceTimestampMs: Long,
  val serverReceivedAtMs: Long? = null,
  val retryCount: Int = 0,
  val maxRetries: Int = 3,
  val status: SyncStatus = SyncStatus.PENDING,
  val lastError: String? = null,
)
