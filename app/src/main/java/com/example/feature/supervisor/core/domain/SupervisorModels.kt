package com.example.feature.supervisor.core.domain

import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate

enum class TeamAttendanceState(val label: String) {
  PRESENT("Hadir"),
  LATE("Terlambat"),
  LEAVE_OR_PERMIT("Izin / Cuti"),
  NOT_CHECKED_IN("Belum Check-in"),
  ABSENT("Tidak Hadir"),
  OFF("Libur"),
}

enum class VerificationIntegrityStatus(val label: String) {
  VERIFIED("Terverifikasi"),
  PENDING_REVIEW("Perlu Tinjauan"),
  ANOMALY_FLAGGED("Anomali Terdeteksi"),
  UNVERIFIED("Belum Diverifikasi"),
}

data class TeamMember(
  val id: String,
  val tenantId: String,
  val teamId: String,
  val branchId: String,
  val departmentId: String,
  val fullName: String,
  val initials: String,
  val employeeCode: String,
  val position: String,
  val departmentName: String,
  val branchName: String,
  val managerName: String,
  val employmentStatus: String,
  val todayShiftName: String,
  val todayShiftTimeRange: String,
  val attendanceState: TeamAttendanceState,
  val workEmail: String,
  val isDirectReport: Boolean = true,
  val isActive: Boolean = true,
)

data class TeamAttendanceSummary(
  val operationalDateLabel: String,
  val sourceLabel: String,
  val totalMembers: Int,
  val presentCount: Int,
  val lateCount: Int,
  val leaveOrPermitCount: Int,
  val notCheckedInCount: Int,
  val absentCount: Int,
)

data class TeamAttendanceItem(
  val id: String,
  val tenantId: String,
  val teamId: String,
  val memberId: String,
  val memberName: String,
  val initials: String,
  val position: String,
  val shiftName: String,
  val shiftStart: AttendanceClockTime,
  val shiftEnd: AttendanceClockTime,
  val isOvernightShift: Boolean,
  val checkInLabel: String?,
  val checkOutLabel: String?,
  val lateMinutes: Int,
  val state: TeamAttendanceState,
  val workplaceName: String,
  val geofenceLabel: String,
  val verificationStatus: VerificationIntegrityStatus,
  val anomalyNote: String? = null,
)

data class AttentionAlert(
  val id: String,
  val title: String,
  val subtitle: String,
  val severityLabel: String,
  val targetCategory: SupervisorAttentionTarget,
)

enum class SupervisorAttentionTarget {
  APPROVAL_LEAVE,
  APPROVAL_OVERTIME,
  APPROVAL_CORRECTION,
  APPROVAL_EXCHANGE,
  TEAM_ATTENDANCE,
  SCHEDULE_ROSTER,
}

data class WeeklyTeamSummary(
  val periodLabel: String,
  val sourceLabel: String,
  val attendanceRatePercent: Int,
  val lateIncidents: Int,
  val overtimeHoursLabel: String,
  val absenceCount: Int,
)

data class SupervisorDashboard(
  val operationalDateLabel: String,
  val summary: TeamAttendanceSummary,
  val alerts: List<AttentionAlert>,
  val todaySchedulePreview: List<TeamSchedule>,
  val weeklySummary: WeeklyTeamSummary,
  val pendingApprovalCount: Int,
  val isPreviewData: Boolean = true,
)

data class TeamSchedule(
  val id: String,
  val tenantId: String,
  val teamId: String,
  val memberId: String?,
  val memberName: String,
  val date: AttendanceDate,
  val shiftCode: String,
  val shiftName: String,
  val startTime: AttendanceClockTime,
  val endTime: AttendanceClockTime,
  val isOvernight: Boolean,
  val breakMinutes: Int,
  val branchId: String,
  val branchName: String,
  val statusLabel: String,
  val hasConflict: Boolean = false,
  val isVacant: Boolean = false,
) {
  val timeRangeLabel: String
    get() = "${startTime.format()}–${endTime.format()}${if (isOvernight) " (+1)" else ""}"
}

data class ShiftAssignment(
  val id: String,
  val tenantId: String,
  val teamId: String,
  val memberId: String,
  val memberName: String,
  val date: AttendanceDate,
  val shiftCode: String,
  val shiftName: String,
  val startTime: AttendanceClockTime,
  val endTime: AttendanceClockTime,
  val isOvernight: Boolean,
  val branchId: String,
  val branchName: String,
)

enum class ApprovalCategory(val label: String) {
  LEAVE("Cuti"),
  OVERTIME("Lembur"),
  ATTENDANCE_CORRECTION("Koreksi Absensi"),
  SHIFT_EXCHANGE("Pertukaran Shift"),
}

enum class ApprovalDecisionStatus(val label: String) {
  PENDING("Menunggu"),
  ACTION_REQUIRED("Memerlukan Tindakan"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  CANCELLED("Dibatalkan"),
  FORWARDED("Diteruskan"),
}

enum class ApprovalActionType(val label: String) {
  APPROVE("Setujui"),
  REJECT("Tolak"),
  REQUEST_INFO("Minta Info"),
}

data class ApprovalStepRecord(
  val stepOrder: Int,
  val approverName: String,
  val roleLabel: String,
  val statusLabel: String,
  val note: String? = null,
)

data class ApprovalItem(
  val id: String,
  val tenantId: String,
  val teamId: String,
  val requesterEmployeeId: String,
  val requesterName: String,
  val requesterInitials: String,
  val requesterPosition: String,
  val category: ApprovalCategory,
  val title: String,
  val dateLabel: String,
  val durationLabel: String,
  val reason: String,
  val status: ApprovalDecisionStatus,
  val submittedAtLabel: String,
  val currentStepLabel: String,
  val requiredPermission: String,
  val supportingDocNote: String? = null,
  val idempotencyKey: String = "apr-$id",
  val steps: List<ApprovalStepRecord> = emptyList(),
  val isDelegated: Boolean = false,
  val isEscalated: Boolean = false,
  val isPreviewData: Boolean = true,
) {
  val isActionable: Boolean
    get() = status == ApprovalDecisionStatus.PENDING || status == ApprovalDecisionStatus.ACTION_REQUIRED
}

data class OvertimeRequest(
  val id: String,
  val tenantId: String,
  val teamId: String,
  val employeeId: String,
  val employeeName: String,
  val dateLabel: String,
  val durationLabel: String,
  val reason: String,
  val status: ApprovalDecisionStatus,
  val submittedAtLabel: String,
)

data class AttendanceCorrection(
  val id: String,
  val tenantId: String,
  val teamId: String,
  val employeeId: String,
  val employeeName: String,
  val dateLabel: String,
  val correctionType: String,
  val expectedTimeLabel: String,
  val reason: String,
  val status: ApprovalDecisionStatus,
)

data class ShiftExchangeRequest(
  val id: String,
  val tenantId: String,
  val teamId: String,
  val requesterId: String,
  val requesterName: String,
  val targetEmployeeName: String,
  val originalShiftLabel: String,
  val requestedShiftLabel: String,
  val dateLabel: String,
  val status: ApprovalDecisionStatus,
)

data class TeamReportSummary(
  val periodLabel: String,
  val scopeLabel: String,
  val sourceLabel: String,
  val attendanceRatePercent: Int,
  val totalLateEvents: Int,
  val totalAbsenceEvents: Int,
  val totalOvertimeHoursLabel: String,
  val totalLeaveDaysUsed: Int,
  val scheduledShiftCount: Int,
  val isPreviewData: Boolean = true,
)
