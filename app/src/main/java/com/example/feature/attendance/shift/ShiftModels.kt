package com.example.feature.attendance.shift

import androidx.compose.runtime.Immutable
import java.util.Locale

/**
 * NEXHR PHASE 02D — SHIFT ATTENDANCE & TIME TRACKING DOMAIN MODELS
 *
 * Principles:
 * - Zero hardcoded universal shifts — every tenant configures its own shifts & schedules.
 * - API 24 compatible (epoch millis, minutes-of-day, ISO date strings; zero java.time.*).
 * - Strict separation between official work date (timezone-resolved) and UTC event timestamps.
 * - Schedule edits preserve full immutable history and never silently mutate finalized attendance.
 */

enum class ShiftType(val label: String) {
  REGULAR("Reguler"),
  MORNING("Pagi"),
  AFTERNOON("Siang"),
  NIGHT("Malam"),
  ROTATING("Bergilir / Rotasi"),
  FLEXIBLE("Fleksibel"),
  SPLIT("Split Shift"),
  CUSTOM("Kustom"),
}

enum class ScheduleScopeType(val label: String) {
  EMPLOYEE("Karyawan"),
  TEAM("Tim"),
  DEPARTMENT("Departemen"),
  BRANCH("Cabang"),
}

enum class ScheduleExceptionType(val label: String) {
  HOLIDAY("Hari Libur"),
  REST_DAY("Hari Istirahat"),
  SHIFT_SWAP("Tukar Shift"),
  TEMPORARY_SHIFT("Shift Sementara"),
  SPECIAL_HOURS("Jam Khusus"),
}

enum class BreakTrackingStatus(val label: String) {
  NO_BREAK("Belum Istirahat"),
  ON_BREAK("Sedang Istirahat"),
  COMPLETED("Selesai Istirahat"),
  UNRECORDED("Istirahat Belum Tercatat"),
}

enum class BreakEventType {
  START,
  END,
}

@Immutable
data class ShiftDefinition(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val shiftType: ShiftType = ShiftType.REGULAR,
  val startMinuteOfDay: Int,
  val endMinuteOfDay: Int,
  val breakMinutes: Int = 60,
  val deductBreakFromWork: Boolean = true,
  val workDurationTargetMinutes: Int = 480,
  val checkInToleranceMinutes: Int = 15,
  val checkOutToleranceMinutes: Int = 0,
  val gracePeriodMinutes: Int = 5,
  /** ISO day-of-week: 1=Mon .. 7=Sun */
  val applicableDays: Set<Int> = setOf(1, 2, 3, 4, 5),
  val isOvernight: Boolean = endMinuteOfDay <= startMinuteOfDay && shiftType != ShiftType.FLEXIBLE,
  val splitBreakStartMinute: Int? = null,
  val splitBreakEndMinute: Int? = null,
  val timezoneId: String = "Asia/Jakarta",
  val effectiveDateIso: String = "2026-01-01",
  val isActive: Boolean = true,
) {
  val displayRange: String
    get() {
      val start = formatMinute(startMinuteOfDay)
      val end = formatMinute(endMinuteOfDay)
      return if (isOvernight) "$start–$end (+1)" else "$start–$end"
    }

  val timezoneShortLabel: String
    get() =
      when (timezoneId) {
        "Asia/Makassar" -> "WITA"
        "Asia/Jayapura" -> "WIT"
        else -> "WIB"
      }

  val scheduledGrossMinutes: Int
    get() =
      if (shiftType == ShiftType.FLEXIBLE) {
        workDurationTargetMinutes + if (deductBreakFromWork) breakMinutes else 0
      } else if (isOvernight) {
        ((1440 - startMinuteOfDay) + endMinuteOfDay).coerceIn(0, 1440)
      } else {
        (endMinuteOfDay - startMinuteOfDay).coerceAtLeast(0)
      }

  val scheduledNetMinutes: Int
    get() =
      if (shiftType == ShiftType.FLEXIBLE) {
        workDurationTargetMinutes.coerceAtLeast(0)
      } else if (deductBreakFromWork) {
        (scheduledGrossMinutes - breakMinutes).coerceAtLeast(0)
      } else {
        scheduledGrossMinutes
      }

  companion object {
    fun formatMinute(totalMinutes: Int): String {
      val norm = ((totalMinutes % 1440) + 1440) % 1440
      return String.format(Locale.US, "%02d:%02d", norm / 60, norm % 60)
    }
  }
}

@Immutable
data class WorkScheduleTemplate(
  val id: String,
  val tenantId: String,
  val branchId: String? = null,
  val code: String,
  val name: String,
  val defaultShiftId: String,
  val workingDays: Set<Int> = setOf(1, 2, 3, 4, 5),
  val timezoneId: String = "Asia/Jakarta",
  val effectiveFromIso: String = "2026-01-01",
  val effectiveToIso: String? = null,
  val isActive: Boolean = true,
)

@Immutable
data class ScheduleAssignmentRecord(
  val id: String,
  val tenantId: String,
  val scopeType: ScheduleScopeType,
  val scopeTargetId: String,
  val workScheduleId: String? = null,
  val shiftId: String,
  val effectiveFromIso: String,
  val effectiveToIso: String? = null,
  val timezoneId: String = "Asia/Jakarta",
  val isActive: Boolean = true,
  val createdByUserId: String,
  val createdAtEpochMs: Long,
)

@Immutable
data class ScheduleAssignmentHistoryEntry(
  val id: String,
  val tenantId: String,
  val assignmentId: String,
  val action: String,
  val previousShiftId: String? = null,
  val newShiftId: String? = null,
  val scopeType: ScheduleScopeType,
  val scopeTargetId: String,
  val effectiveFromIso: String,
  val effectiveToIso: String? = null,
  val reason: String,
  val actorUserId: String,
  val recordedAtEpochMs: Long,
)

@Immutable
data class ScheduleExceptionRecord(
  val id: String,
  val tenantId: String,
  val employeeId: String? = null,
  val branchId: String? = null,
  val exceptionDateIso: String,
  val exceptionType: ScheduleExceptionType,
  val overrideShiftId: String? = null,
  val note: String = "",
  val isActive: Boolean = true,
  val createdByUserId: String,
)

@Immutable
data class AttendanceBreakEvent(
  val id: String,
  val tenantId: String,
  val attendanceRecordId: String,
  val employeeId: String,
  val eventType: BreakEventType,
  val serverRecordedAtEpochMs: Long,
  val idempotencyKey: String,
  val note: String = "",
)

@Immutable
data class TimeTrackingBreakdown(
  val tenantId: String,
  val employeeId: String,
  val attendanceRecordId: String?,
  val workDateIso: String,
  val timezoneId: String,
  val shiftId: String?,
  val shiftName: String,
  val isOvernightShift: Boolean,
  val scheduledStartEpochMs: Long?,
  val scheduledEndEpochMs: Long?,
  val actualCheckInEpochMs: Long?,
  val actualCheckOutEpochMs: Long?,
  val grossDurationMinutes: Int,
  val scheduledBreakMinutes: Int,
  val actualBreakMinutes: Int,
  val deductedBreakMinutes: Int,
  val netWorkingDurationMinutes: Int,
  val scheduledWorkingMinutes: Int,
  val varianceMinutes: Int,
  val lateMinutes: Int,
  val earlyDepartureMinutes: Int,
  val breakStatus: BreakTrackingStatus,
  val isIncomplete: Boolean,
  val sourceEventIds: List<String> = emptyList(),
)

@Immutable
data class ScheduleDirectoryState(
  val shifts: Map<String, ShiftDefinition> = emptyMap(),
  val schedules: Map<String, WorkScheduleTemplate> = emptyMap(),
  val assignments: List<ScheduleAssignmentRecord> = emptyList(),
  val history: List<ScheduleAssignmentHistoryEntry> = emptyList(),
  val exceptions: List<ScheduleExceptionRecord> = emptyList(),
  val breakEvents: List<AttendanceBreakEvent> = emptyList(),
)
