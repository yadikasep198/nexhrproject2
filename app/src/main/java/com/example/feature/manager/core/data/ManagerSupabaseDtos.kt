package com.example.feature.manager.core.data

import com.example.feature.manager.core.domain.DepartmentMember
import com.example.feature.manager.core.domain.HeadcountRequisition
import com.example.feature.manager.core.domain.RequisitionPriority
import com.example.feature.manager.core.domain.RequisitionStatus

/**
 * Supabase DTO contracts for UI-03 Manager / Department Head.
 * Explicitly excludes salary, payslip, NIK, bank account, tax/NPWP, and personal documents.
 */
data class DepartmentMemberDto(
  val id: String,
  val tenant_id: String,
  val department_id: String,
  val team_id: String,
  val team_name: String,
  val branch_id: String,
  val branch_name: String,
  val full_name: String,
  val initials: String,
  val employee_code: String,
  val position_name: String,
  val manager_name: String,
  val reporting_line_label: String,
  val employment_status: String,
  val is_direct_report: Boolean,
  val is_active: Boolean,
  val work_email: String,
  val attendance_rate_percent: Int? = null,
  val latest_goal_progress_percent: Int? = null,
) {
  fun exportedKeys(): Set<String> =
    setOf(
      "id",
      "tenant_id",
      "department_id",
      "team_id",
      "team_name",
      "branch_id",
      "branch_name",
      "full_name",
      "initials",
      "employee_code",
      "position_name",
      "manager_name",
      "reporting_line_label",
      "employment_status",
      "is_direct_report",
      "is_active",
      "work_email",
      "attendance_rate_percent",
      "latest_goal_progress_percent",
    )
}

fun DepartmentMemberDto.toDomain(): DepartmentMember =
  DepartmentMember(
    id = id,
    tenantId = tenant_id,
    departmentId = department_id,
    teamId = team_id,
    teamName = team_name,
    branchId = branch_id,
    branchName = branch_name,
    fullName = full_name,
    initials = initials,
    employeeCode = employee_code,
    positionName = position_name,
    managerName = manager_name,
    reportingLineLabel = reporting_line_label,
    employmentStatus = employment_status,
    isDirectReport = is_direct_report,
    isActive = is_active,
    workEmail = work_email,
    attendanceRatePercent = attendance_rate_percent,
    latestGoalProgressPercent = latest_goal_progress_percent,
  )

data class HeadcountRequisitionDto(
  val id: String,
  val tenant_id: String,
  val department_id: String,
  val department_name: String,
  val position_title: String,
  val requested_count: Int,
  val justification: String,
  val priority: String,
  val target_fulfillment_date: String,
  val estimated_monthly_budget_idr: Long? = null,
  val status: String,
  val created_by_name: String,
  val created_at_label: String,
  val fulfillment_progress_label: String,
)

fun HeadcountRequisitionDto.toDomain(includeBudget: Boolean): HeadcountRequisition =
  HeadcountRequisition(
    id = id,
    tenantId = tenant_id,
    departmentId = department_id,
    departmentName = department_name,
    positionTitle = position_title,
    requestedCount = requested_count,
    justification = justification,
    priority = runCatching { RequisitionPriority.valueOf(priority.uppercase()) }.getOrDefault(RequisitionPriority.MEDIUM),
    targetFulfillmentDate = target_fulfillment_date,
    estimatedMonthlyBudgetIdr = if (includeBudget) estimated_monthly_budget_idr else null,
    status = runCatching { RequisitionStatus.valueOf(status.uppercase()) }.getOrDefault(RequisitionStatus.PENDING_APPROVAL),
    createdByName = created_by_name,
    createdAtLabel = created_at_label,
    fulfillmentProgressLabel = fulfillment_progress_label,
  )
