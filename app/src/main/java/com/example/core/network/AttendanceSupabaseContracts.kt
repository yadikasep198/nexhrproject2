package com.example.core.network

import com.example.feature.attendance.domain.ApprovalStatus
import com.example.feature.attendance.domain.ApprovalStepRecord
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceCorrection
import com.example.feature.attendance.domain.AttendanceCorrectionAudit
import com.example.feature.attendance.domain.AttendanceCorrectionType
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceDayBadgeStatus
import com.example.feature.attendance.domain.AttendanceHistoryItem
import com.example.feature.attendance.domain.OvertimeRequest
import com.example.feature.attendance.domain.ShiftAssignment
import com.example.feature.attendance.domain.ShiftDefinition
import com.example.feature.attendance.domain.ShiftType
import com.example.feature.attendance.domain.SyncStatus

/**
 * Supabase table DTOs & domain mappers prepared for PHASE UI-02 integration.
 *
 * Security invariants enforced by contract:
 * - Every table row is scoped by `tenant_id` (enforced via Postgres RLS on Supabase).
 * - Never embed a Supabase `service_role` key in the Android app.
 * - Client NEVER directly mutates approved `attendance_records`; corrections & overtime go through
 *   approval requests (`attendance_corrections`, `overtime_requests`) and server-side Edge Functions
 *   which append immutable `audit_logs`.
 * - Compensation / payroll calculation happens exclusively server-side.
 */

// Table: attendance_records
data class AttendanceRecordDto(
  val id: String,
  val tenant_id: String,
  val employee_id: String,
  val work_date: String,
  val check_in_time: String? = null,
  val check_out_time: String? = null,
  val crosses_midnight: Boolean = false,
  val duration_minutes: Int = 0,
  val late_minutes: Int = 0,
  val workplace_name: String,
  val shift_name: String,
  val status: String,
  val note: String? = null,
)

// Table: attendance_locations
data class AttendanceLocationDto(
  val id: String,
  val tenant_id: String,
  val attendance_record_id: String,
  val latitude: Double,
  val longitude: Double,
  val accuracy_meters: Float,
  val distance_from_office_meters: Int,
  val is_mock_suspected: Boolean = false,
  val device_timestamp_ms: Long,
  val server_received_at: String? = null,
)

// Table: attendance_verifications
data class AttendanceVerificationDto(
  val id: String,
  val tenant_id: String,
  val attendance_record_id: String,
  val idempotency_key: String,
  val verification_status: String,
  val selfie_storage_path: String? = null,
  val geofence_valid: Boolean,
  val verified_at: String? = null,
)

// Table: shifts
data class ShiftDto(
  val id: String,
  val tenant_id: String,
  val name: String,
  val shift_type: String,
  val start_time: String,
  val end_time: String,
  val break_minutes: Int = 60,
  val grace_late_minutes: Int = 0,
  val is_overnight: Boolean = false,
  val timezone_id: String = "Asia/Jakarta",
  val timezone_label: String = "WIB",
)

// Table: shift_assignments
data class ShiftAssignmentDto(
  val id: String,
  val tenant_id: String,
  val employee_id: String,
  val assignment_date: String,
  val shift: ShiftDto? = null,
  val workplace_name: String,
  val is_off_day: Boolean = false,
  val is_holiday: Boolean = false,
  val holiday_name: String? = null,
  val leave_label: String? = null,
  val note: String? = null,
)

// Table: overtime_requests
data class OvertimeRequestDto(
  val id: String,
  val tenant_id: String,
  val employee_id: String,
  val overtime_date: String,
  val start_time: String,
  val end_time: String,
  val crosses_midnight: Boolean = false,
  val duration_minutes: Int,
  val reason: String,
  val work_done: String,
  val attachment_path: String? = null,
  val approval_status: String,
  val submitted_at_label: String,
  val approver_name: String,
  val rejection_note: String? = null,
)

// Table: attendance_corrections
data class AttendanceCorrectionDto(
  val id: String,
  val tenant_id: String,
  val employee_id: String,
  val target_date: String,
  val correction_type: String,
  val recorded_time_label: String,
  val expected_time_label: String,
  val reason: String,
  val attachment_path: String? = null,
  val approval_status: String,
  val submitted_at_label: String,
  val approver_name: String,
  val rejection_note: String? = null,
)

// Table: approval_instances
data class ApprovalInstanceDto(
  val id: String,
  val tenant_id: String,
  val entity_type: String,
  val entity_id: String,
  val current_status: String,
  val requested_by_employee_id: String,
)

// Table: approval_steps
data class ApprovalStepDto(
  val id: String,
  val tenant_id: String,
  val approval_instance_id: String,
  val step_order: Int,
  val approver_name: String,
  val approver_role: String,
  val status: String,
  val decided_at_label: String? = null,
  val note: String? = null,
)

// Table: audit_logs
data class AuditLogDto(
  val id: String,
  val tenant_id: String,
  val entity_type: String,
  val entity_id: String,
  val field_name: String,
  val old_value: String,
  val new_value: String,
  val actor_name: String,
  val created_at_label: String,
)

// --- Mappers ---

fun ShiftDto.toDomain(): ShiftDefinition =
  ShiftDefinition(
    id = id,
    name = name,
    type =
      when (shift_type.uppercase()) {
        "PAGI" -> ShiftType.PAGI
        "SIANG" -> ShiftType.SIANG
        "MALAM" -> ShiftType.MALAM
        "FLEKSIBEL" -> ShiftType.FLEKSIBEL
        "LINTAS_HARI" -> ShiftType.LINTAS_HARI
        else -> ShiftType.KHUSUS
      },
    startTime = AttendanceClockTime.parse(start_time) ?: AttendanceClockTime(9, 0),
    endTime = AttendanceClockTime.parse(end_time) ?: AttendanceClockTime(17, 30),
    breakMinutes = break_minutes,
    graceLateMinutes = grace_late_minutes,
    isOvernight = is_overnight,
    timezoneId = timezone_id,
    timezoneLabel = timezone_label,
  )

fun ShiftAssignmentDto.toDomain(): ShiftAssignment? {
  val date = AttendanceDate.parseIso(assignment_date) ?: return null
  return ShiftAssignment(
    id = id,
    tenantId = tenant_id,
    employeeId = employee_id,
    date = date,
    shift = shift?.toDomain(),
    workplaceName = workplace_name,
    isOffDay = is_off_day,
    isHoliday = is_holiday,
    holidayName = holiday_name,
    leaveLabel = leave_label,
    note = note,
  )
}

fun AttendanceRecordDto.toDomain(): AttendanceHistoryItem? {
  val date = AttendanceDate.parseIso(work_date) ?: return null
  val badge =
    when (status.uppercase()) {
      "TODAY" -> AttendanceDayBadgeStatus.TODAY
      "PRESENT" -> AttendanceDayBadgeStatus.PRESENT
      "LATE" -> AttendanceDayBadgeStatus.LATE
      "PERMIT" -> AttendanceDayBadgeStatus.PERMIT
      "LEAVE" -> AttendanceDayBadgeStatus.LEAVE
      "OFF" -> AttendanceDayBadgeStatus.OFF
      "NATIONAL_HOLIDAY" -> AttendanceDayBadgeStatus.NATIONAL_HOLIDAY
      "ABSENT" -> AttendanceDayBadgeStatus.ABSENT
      "PENDING_VERIFICATION" -> AttendanceDayBadgeStatus.PENDING_VERIFICATION
      "NEEDS_CORRECTION" -> AttendanceDayBadgeStatus.NEEDS_CORRECTION
      else -> AttendanceDayBadgeStatus.PRESENT
    }
  return AttendanceHistoryItem(
    id = id,
    tenantId = tenant_id,
    employeeId = employee_id,
    date = date,
    checkIn = check_in_time?.let { AttendanceClockTime.parse(it) },
    checkOut = check_out_time?.let { AttendanceClockTime.parse(it) },
    crossesMidnight = crosses_midnight,
    durationMinutes = duration_minutes,
    lateMinutes = late_minutes,
    workplaceName = workplace_name,
    shiftName = shift_name,
    status = badge,
    note = note,
    syncStatus = SyncStatus.SYNCED,
    isPreviewData = false,
  )
}

private fun parseApprovalStatus(raw: String): ApprovalStatus =
  when (raw.uppercase()) {
    "DRAFT" -> ApprovalStatus.DRAFT
    "SUBMITTED" -> ApprovalStatus.SUBMITTED
    "PENDING_APPROVAL", "PENDING" -> ApprovalStatus.PENDING_APPROVAL
    "APPROVED" -> ApprovalStatus.APPROVED
    "REJECTED" -> ApprovalStatus.REJECTED
    "CANCELLED" -> ApprovalStatus.CANCELLED
    else -> ApprovalStatus.PENDING_APPROVAL
  }

fun ApprovalStepDto.toDomain(): ApprovalStepRecord =
  ApprovalStepRecord(
    stepOrder = step_order,
    approverName = approver_name,
    approverRole = approver_role,
    status = parseApprovalStatus(status),
    decidedAtLabel = decided_at_label,
    note = note,
  )

fun AuditLogDto.toDomain(): AttendanceCorrectionAudit =
  AttendanceCorrectionAudit(
    fieldName = field_name,
    oldValue = old_value,
    newValue = new_value,
    changedBy = actor_name,
    changedAtLabel = created_at_label,
  )

fun OvertimeRequestDto.toDomain(steps: List<ApprovalStepDto> = emptyList()): OvertimeRequest? {
  val date = AttendanceDate.parseIso(overtime_date) ?: return null
  val start = AttendanceClockTime.parse(start_time) ?: return null
  val end = AttendanceClockTime.parse(end_time) ?: return null
  return OvertimeRequest(
    id = id,
    tenantId = tenant_id,
    employeeId = employee_id,
    date = date,
    startTime = start,
    endTime = end,
    crossesMidnight = crosses_midnight,
    durationMinutes = duration_minutes,
    reason = reason,
    workDone = work_done,
    attachmentName = attachment_path,
    status = parseApprovalStatus(approval_status),
    submittedAtLabel = submitted_at_label,
    approverName = approver_name,
    approvalSteps = steps.map { it.toDomain() },
    rejectionNote = rejection_note,
    syncStatus = SyncStatus.SYNCED,
    isPreviewData = false,
  )
}

fun AttendanceCorrectionDto.toDomain(
  steps: List<ApprovalStepDto> = emptyList(),
  audits: List<AuditLogDto> = emptyList(),
): AttendanceCorrection? {
  val date = AttendanceDate.parseIso(target_date) ?: return null
  val cType =
    when (correction_type.uppercase()) {
      "FORGOT_CHECK_IN" -> AttendanceCorrectionType.FORGOT_CHECK_IN
      "FORGOT_CHECK_OUT" -> AttendanceCorrectionType.FORGOT_CHECK_OUT
      "WRONG_CHECK_IN_TIME" -> AttendanceCorrectionType.WRONG_CHECK_IN_TIME
      "WRONG_CHECK_OUT_TIME" -> AttendanceCorrectionType.WRONG_CHECK_OUT_TIME
      "LOCATION_ISSUE" -> AttendanceCorrectionType.LOCATION_ISSUE
      else -> AttendanceCorrectionType.MISSING_RECORD
    }
  return AttendanceCorrection(
    id = id,
    tenantId = tenant_id,
    employeeId = employee_id,
    targetDate = date,
    type = cType,
    recordedTimeLabel = recorded_time_label,
    expectedTimeLabel = expected_time_label,
    reason = reason,
    attachmentName = attachment_path,
    status = parseApprovalStatus(approval_status),
    submittedAtLabel = submitted_at_label,
    approverName = approver_name,
    approvalSteps = steps.map { it.toDomain() },
    rejectionNote = rejection_note,
    auditTrail = audits.map { it.toDomain() },
    syncStatus = SyncStatus.SYNCED,
    isPreviewData = false,
  )
}
