package com.example.feature.manager.core.domain

/**
 * Granular Permission-Based Access Control (PBAC) for Manager / Department Head (UI-03).
 * Primary enforcement MUST execute on Supabase RLS & RPC — client checks are defense-in-depth.
 */
object ManagerPermissions {
  const val DEPARTMENT_VIEW = "department.view"
  const val DEPARTMENT_MANAGE = "department.manage"

  const val DEPARTMENT_MEMBERS_VIEW = "department.members.view"
  const val DEPARTMENT_STRUCTURE_VIEW = "department.structure.view"

  const val WORKFORCE_VIEW = "workforce.view"
  const val WORKFORCE_PLANNING_VIEW = "workforce.planning.view"
  const val WORKFORCE_PLANNING_MANAGE = "workforce.planning.manage"
  const val WORKFORCE_FORECAST_VIEW = "workforce.forecast.view"

  const val PERFORMANCE_VIEW = "performance.view"
  const val PERFORMANCE_GOAL_VIEW = "performance.goal.view"
  const val PERFORMANCE_GOAL_MANAGE = "performance.goal.manage"
  const val PERFORMANCE_REVIEW_VIEW = "performance.review.view"
  const val PERFORMANCE_REVIEW_MANAGE = "performance.review.manage"

  const val ANALYTICS_VIEW = "analytics.view"
  const val ANALYTICS_EXPORT = "analytics.export"

  const val ATTENDANCE_DEPARTMENT_VIEW = "attendance.department.view"
  const val LEAVE_DEPARTMENT_VIEW = "leave.department.view"
  const val OVERTIME_DEPARTMENT_VIEW = "overtime.department.view"

  const val APPROVAL_VIEW = "approval.view"
  const val APPROVAL_ACTION = "approval.action"

  const val RECRUITMENT_REQUISITION_VIEW = "recruitment.requisition.view"
  const val RECRUITMENT_REQUISITION_CREATE = "recruitment.requisition.create"
  const val RECRUITMENT_REQUISITION_APPROVE = "recruitment.requisition.approve"

  const val BUDGET_DEPARTMENT_VIEW = "budget.department.view"

  /** Explicitly forbidden unless separately granted by tenant policy (NEVER inherited by Manager). */
  val forbiddenByDefault: Set<String> =
    setOf(
      "payroll.view_salary",
      "payroll.view_payslip",
      "payroll.modify_salary",
      "employee.view_nik",
      "employee.view_bank_account",
      "employee.view_tax",
      "contract.modify",
      "tenant.manage",
      "subscription.manage",
      "department.cross_access",
      "employee.create_active_direct",
    )

  /** Default preview operational permissions (excludes budget, department.manage, and all payroll/PII). */
  val defaultPreviewPermissions: Set<String> =
    setOf(
      DEPARTMENT_VIEW,
      DEPARTMENT_MEMBERS_VIEW,
      DEPARTMENT_STRUCTURE_VIEW,
      WORKFORCE_VIEW,
      WORKFORCE_PLANNING_VIEW,
      WORKFORCE_PLANNING_MANAGE,
      WORKFORCE_FORECAST_VIEW,
      PERFORMANCE_VIEW,
      PERFORMANCE_GOAL_VIEW,
      PERFORMANCE_GOAL_MANAGE,
      PERFORMANCE_REVIEW_VIEW,
      PERFORMANCE_REVIEW_MANAGE,
      ANALYTICS_VIEW,
      ANALYTICS_EXPORT,
      ATTENDANCE_DEPARTMENT_VIEW,
      LEAVE_DEPARTMENT_VIEW,
      OVERTIME_DEPARTMENT_VIEW,
      APPROVAL_VIEW,
      APPROVAL_ACTION,
      RECRUITMENT_REQUISITION_VIEW,
      RECRUITMENT_REQUISITION_CREATE,
      RECRUITMENT_REQUISITION_APPROVE,
    )
}

enum class ManagerScopeLevel(val label: String) {
  SINGLE_DEPARTMENT("Departemen"),
  DEPARTMENT_WITH_SUBUNITS("Departemen & Sub-unit"),
  REPORTING_TREE("Garis Pelaporan"),
}

data class ManagerContext(
  val tenantId: String,
  val managerEmployeeId: String,
  val managerName: String,
  val companyName: String,
  val departmentId: String,
  val departmentName: String,
  val reportPeriodLabel: String = "Q4 2026 (Okt–Des)",
  val scopeLevel: ManagerScopeLevel = ManagerScopeLevel.DEPARTMENT_WITH_SUBUNITS,
  val scopedDepartmentIds: Set<String> = setOf("dept-product-design"),
  val permissions: Set<String> = ManagerPermissions.defaultPreviewPermissions,
  val timezoneLabel: String = "WIB",
  val hasEmployeeRole: Boolean = true,
  val hasSupervisorRole: Boolean = true,
) {
  fun hasPermission(permission: String): Boolean = permission in permissions

  fun isForbidden(permission: String): Boolean =
    permission in ManagerPermissions.forbiddenByDefault && permission !in permissions
}
