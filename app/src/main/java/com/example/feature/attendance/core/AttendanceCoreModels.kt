package com.example.feature.attendance.core

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole

/**
 * NEXHR PHASE 02A — ATTENDANCE CORE ENGINE DOMAIN MODELS
 *
 * Strictly separates:
 * 1. Transaction Status (`AttendanceTransactionStatus`) — state of the live clock-in/out session.
 * 2. Daily Attendance Status (`AttendanceDailyStatus`) — policy-computed classification for the work day.
 * 3. Eligibility (`AttendanceEligibilityEvaluation`) — whether this account is allowed/obligated to clock in.
 *
 * Note: Uses epoch milliseconds (`Long`) and minutes-of-day (`Int`) for full API 24 compatibility.
 */

enum class AttendanceTransactionStatus(val label: String) {
  NOT_STARTED("Belum Check-in"),
  CHECKED_IN("Sesi Aktif"),
  CHECKED_OUT("Sudah Check-out"),
  PENDING_SYNC("Menunggu Sinkronisasi"),
  NOT_REQUIRED("Tidak Wajib Absensi"),
  BLOCKED("Diblokir Kebijakan"),
}

enum class AttendanceDailyStatus(val label: String) {
  PRESENT("Hadir"),
  LATE("Terlambat"),
  EARLY_DEPARTURE("Pulang Awal"),
  ABSENT("Tidak Hadir"),
  INCOMPLETE("Belum Lengkap"),
  ON_LEAVE("Cuti / Izin"),
  HOLIDAY("Hari Libur"),
  REST_DAY("Hari Istirahat"),
  PENDING_REVIEW("Menunggu Tinjauan"),
}

enum class AttendanceEligibilityReason(val label: String) {
  ELIGIBLE("Memenuhi Syarat Absensi"),
  NOT_EMPLOYEE_LINKED("Akun Non-Karyawan (Tidak Wajib Absensi)"),
  EMPLOYEE_INACTIVE("Status Karyawan Nonaktif"),
  NO_SCHEDULE_ASSIGNED("Belum Ada Jadwal Shift Hari Ini"),
  ON_LEAVE("Sedang Cuti / Izin Resmi"),
  HOLIDAY("Hari Libur Perusahaan / Nasional"),
  REST_DAY("Hari Istirahat / Off"),
  SESSION_EXPIRED("Sesi Autentikasi Berakhir"),
  UNAUTHORIZED("Tidak Memiliki Akses Tenant"),
  TENANT_SUSPENDED("Tenant Sedang Ditangguhkan"),
}

enum class AttendanceEventType(val wireName: String) {
  CHECK_IN("CHECK_IN"),
  CHECK_OUT("CHECK_OUT"),
  POLICY_EVALUATED("POLICY_EVALUATED"),
  CORRECTION_APPLIED("CORRECTION_APPLIED"),
  SESSION_CANCELLED("SESSION_CANCELLED"),
  SYSTEM_FLAG("SYSTEM_FLAG"),
}

enum class AttendanceSessionStatus {
  OPEN,
  CLOSED,
  CANCELLED,
}

enum class AttendanceSyncState(val label: String) {
  SYNCED("Tersinkronisasi"),
  OFFLINE("Offline"),
  PENDING_SYNC("Menunggu Sinkronisasi"),
  ERROR("Gagal Sinkronisasi"),
}

enum class AttendanceEmploymentStatus {
  ACTIVE,
  PROBATION,
  CONTRACT,
  SUSPENDED,
  RESIGNED,
  TERMINATED,
}

@Immutable
data class AttendancePolicyConfig(
  val policyId: String,
  val tenantId: String,
  val policyName: String = "Kebijakan Kehadiran Standar",
  val lateToleranceMinutes: Int = 15,
  val earlyDepartureToleranceMinutes: Int = 0,
  val requireScheduleForCheckIn: Boolean = false,
  val allowFlexibleHours: Boolean = false,
  val minimumWorkMinutes: Int = 480,
  val requireSelfie: Boolean = true,
  val requireLiveGps: Boolean = true,
  val requireAttendanceForNonEmployees: Boolean = false,
  val timezoneId: String = "Asia/Jakarta",
  val isActive: Boolean = true,
)

@Immutable
data class AttendanceShiftSnapshot(
  val shiftId: String,
  val tenantId: String,
  val shiftName: String,
  val startMinuteOfDay: Int,
  val endMinuteOfDay: Int,
  val isRestDay: Boolean = false,
  val isHoliday: Boolean = false,
) {
  val displayRange: String
    get() = "${formatMinute(startMinuteOfDay)}–${formatMinute(endMinuteOfDay)}"

  private fun formatMinute(total: Int): String {
    val norm = ((total % 1440) + 1440) % 1440
    return "%02d:%02d".format(norm / 60, norm % 60)
  }
}

@Immutable
data class AttendanceActorContext(
  val authUserId: String,
  val tenantId: String,
  val companyName: String,
  val tenantStatus: String = "ACTIVE",
  val role: NexRole,
  val fullName: String,
  val employeeId: String? = null,
  val employeeNumber: String? = null,
  val jobTitle: String = "",
  val employmentStatus: AttendanceEmploymentStatus = AttendanceEmploymentStatus.ACTIVE,
  val departmentId: String? = null,
  val branchId: String? = null,
  val teamId: String? = null,
  val isSessionValid: Boolean = true,
  val hasTeamReadPermission: Boolean = false,
  val hasOnLeaveToday: Boolean = false,
)

@Immutable
data class AttendanceCoreRecord(
  val recordId: String,
  val tenantId: String,
  val employeeId: String,
  val employeeName: String,
  val employeeNumber: String? = null,
  val workDateIso: String,
  val shiftId: String? = null,
  val shiftLabel: String = "Jadwal Fleksibel",
  val policyId: String? = null,
  val checkInAtEpochMs: Long? = null,
  val checkOutAtEpochMs: Long? = null,
  val workingDurationMinutes: Int = 0,
  val lateMinutes: Int = 0,
  val earlyDepartureMinutes: Int = 0,
  val transactionStatus: AttendanceTransactionStatus,
  val dailyStatus: AttendanceDailyStatus,
  val sessionStatus: AttendanceSessionStatus = AttendanceSessionStatus.OPEN,
  val isActiveSession: Boolean = false,
  val workplaceName: String = "",
  val sourceSurface: String = "ANDROID",
  val idempotencyKey: String? = null,
  val syncState: AttendanceSyncState = AttendanceSyncState.SYNCED,
  val departmentId: String? = null,
  val branchId: String? = null,
  val teamId: String? = null,
)

@Immutable
data class AttendancePeriodSummary(
  val year: Int,
  val month: Int,
  val employeeId: String,
  val presentDays: Int,
  val lateDays: Int,
  val earlyDepartureDays: Int,
  val absentDays: Int,
  val incompleteDays: Int,
  val onLeaveDays: Int,
  val totalWorkMinutes: Int,
)

@Immutable
data class AttendanceCoreEvent(
  val eventId: String,
  val tenantId: String,
  val recordId: String,
  val employeeId: String,
  val eventType: AttendanceEventType,
  val idempotencyKey: String,
  val serverRecordedAtEpochMs: Long,
  val actorUserId: String,
  val sourceSurface: String = "ANDROID",
)

@Immutable
data class AttendanceDailySummaryRecord(
  val tenantId: String,
  val employeeId: String,
  val workDateIso: String,
  val dailyStatus: AttendanceDailyStatus,
  val firstCheckInAtEpochMs: Long?,
  val lastCheckOutAtEpochMs: Long?,
  val totalWorkMinutes: Int,
  val lateMinutes: Int,
  val earlyDepartureMinutes: Int,
  val hasOpenSession: Boolean,
)

@Immutable
data class AttendanceAuditLogEntry(
  val auditId: String,
  val tenantId: String,
  val recordId: String?,
  val employeeId: String?,
  val actorUserId: String,
  val actionType: String,
  val outcome: String,
  val reason: String,
  val serverRecordedAtEpochMs: Long,
)

@Immutable
data class AttendanceEligibilityEvaluation(
  val eligible: Boolean,
  val reason: AttendanceEligibilityReason,
  val message: String,
  val resolvedWorkDateIso: String,
  val shiftLabel: String = "Tidak Ada Jadwal",
  val policyId: String? = null,
)

@Immutable
data class AttendanceTodaySnapshot(
  val eligibility: AttendanceEligibilityEvaluation,
  val record: AttendanceCoreRecord?,
  val summary: AttendanceDailySummaryRecord?,
  val policy: AttendancePolicyConfig,
  val syncState: AttendanceSyncState = AttendanceSyncState.SYNCED,
)

@Immutable
data class TeamAttendanceMemberItem(
  val employeeId: String,
  val employeeName: String,
  val employeeNumber: String?,
  val jobTitle: String,
  val departmentId: String?,
  val teamId: String?,
  val dailyStatus: AttendanceDailyStatus,
  val transactionStatus: AttendanceTransactionStatus,
  val checkInLabel: String,
  val checkOutLabel: String,
  val durationMinutes: Int,
)

@Immutable
data class AttendanceCoreOperationOutcome(
  val state: AttendanceCoreDirectoryState,
  val record: AttendanceCoreRecord,
  val event: AttendanceCoreEvent,
  val idempotentReplay: Boolean = false,
)

@Immutable
data class AttendanceCoreDirectoryState(
  val policiesByTenant: Map<String, AttendancePolicyConfig> = emptyMap(),
  val records: Map<String, AttendanceCoreRecord> = emptyMap(),
  val eventsByIdempotencyKey: Map<String, AttendanceCoreEvent> = emptyMap(),
  val events: List<AttendanceCoreEvent> = emptyList(),
  val summaries: Map<String, AttendanceDailySummaryRecord> = emptyMap(),
  val auditLogs: List<AttendanceAuditLogEntry> = emptyList(),
)
