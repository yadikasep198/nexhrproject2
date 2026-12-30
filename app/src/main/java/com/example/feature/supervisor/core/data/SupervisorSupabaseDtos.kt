package com.example.feature.supervisor.core.data

import com.example.feature.supervisor.core.domain.ApprovalCategory
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus
import com.example.feature.supervisor.core.domain.ApprovalItem
import com.example.feature.supervisor.core.domain.TeamAttendanceState
import com.example.feature.supervisor.core.domain.TeamMember

/**
 * Supabase DTO contracts for UI-02 Supervisor operations.
 * Never include salary, NIK KTP, bank account, or private health records.
 */
data class TeamMemberDto(
  val id: String,
  val tenant_id: String,
  val team_id: String,
  val branch_id: String,
  val department_id: String,
  val full_name: String,
  val initials: String,
  val employee_code: String,
  val position_name: String,
  val department_name: String,
  val branch_name: String,
  val manager_name: String,
  val employment_status: String,
  val today_shift_name: String,
  val today_shift_time_range: String,
  val attendance_state: String,
  val work_email: String,
  val is_direct_report: Boolean = true,
  val is_active: Boolean = true,
) {
  fun exportedKeys(): Set<String> =
    setOf(
      "id",
      "tenant_id",
      "team_id",
      "branch_id",
      "department_id",
      "full_name",
      "initials",
      "employee_code",
      "position_name",
      "department_name",
      "branch_name",
      "manager_name",
      "employment_status",
      "today_shift_name",
      "today_shift_time_range",
      "attendance_state",
      "work_email",
      "is_direct_report",
      "is_active",
    )
}

fun TeamMemberDto.toDomain(): TeamMember =
  TeamMember(
    id = id,
    tenantId = tenant_id,
    teamId = team_id,
    branchId = branch_id,
    departmentId = department_id,
    fullName = full_name,
    initials = initials,
    employeeCode = employee_code,
    position = position_name,
    departmentName = department_name,
    branchName = branch_name,
    managerName = manager_name,
    employmentStatus = employment_status,
    todayShiftName = today_shift_name,
    todayShiftTimeRange = today_shift_time_range,
    attendanceState =
      runCatching { TeamAttendanceState.valueOf(attendance_state.uppercase()) }
        .getOrDefault(TeamAttendanceState.NOT_CHECKED_IN),
    workEmail = work_email,
    isDirectReport = is_direct_report,
    isActive = is_active,
  )

data class ApprovalItemDto(
  val id: String,
  val tenant_id: String,
  val team_id: String,
  val requester_employee_id: String,
  val requester_name: String,
  val requester_initials: String,
  val requester_position: String,
  val category: String,
  val title: String,
  val date_label: String,
  val duration_label: String,
  val reason: String,
  val status: String,
  val submitted_at_label: String,
  val current_step_label: String,
  val required_permission: String,
)

fun ApprovalItemDto.toDomain(): ApprovalItem =
  ApprovalItem(
    id = id,
    tenantId = tenant_id,
    teamId = team_id,
    requesterEmployeeId = requester_employee_id,
    requesterName = requester_name,
    requesterInitials = requester_initials,
    requesterPosition = requester_position,
    category =
      runCatching { ApprovalCategory.valueOf(category.uppercase()) }
        .getOrDefault(ApprovalCategory.LEAVE),
    title = title,
    dateLabel = date_label,
    durationLabel = duration_label,
    reason = reason,
    status =
      runCatching { ApprovalDecisionStatus.valueOf(status.uppercase()) }
        .getOrDefault(ApprovalDecisionStatus.PENDING),
    submittedAtLabel = submitted_at_label,
    currentStepLabel = current_step_label,
    requiredPermission = required_permission,
    isPreviewData = false,
  )
