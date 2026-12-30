package com.example.feature.workforce.core.domain

import com.example.core.model.NexRole

/**
 * Granular PBAC permissions for NexHR Phase 09C — Workforce Intelligence & Predictive Analytics.
 * Enforces strict least-privilege separation:
 * - Employee: NO access to company-wide workforce intelligence.
 * - Supervisor: operational team patterns only (attendance, overtime, shift coverage, capacity).
 * - Department/Branch Manager: department/branch scoped analytics + aggregate cost (NO individual salary).
 * - HR Admin vs HR Manager: HR Manager receives turnover, forecasting, scenarios, export, and audit.
 * - Payroll & Finance: labor cost aggregates, budget vs actual, cost forecasts & scenarios.
 * - Tenant Owner / Admin: company-wide aggregate indicators without automatic individual payroll bypass.
 * - Platform Super Admin: excluded from Android (web-only app).
 */
object WorkforcePermissions {
  const val OVERVIEW_VIEW_COMPANY = "workforce.overview.view_company"
  const val OVERVIEW_VIEW_DEPT = "workforce.overview.view_dept"
  const val OVERVIEW_VIEW_TEAM = "workforce.overview.view_team"

  const val HEADCOUNT_VIEW = "workforce.headcount.view"
  const val TURNOVER_VIEW = "workforce.turnover.view"
  const val ATTENDANCE_VIEW = "workforce.attendance.view"
  const val OVERTIME_VIEW = "workforce.overtime.view"

  const val CAPACITY_VIEW = "workforce.capacity.view"
  const val CAPACITY_MANAGE = "workforce.capacity.manage"

  const val FORECAST_VIEW = "workforce.forecast.view"
  const val FORECAST_RUN = "workforce.forecast.run"

  const val SCENARIO_VIEW = "workforce.scenario.view"
  const val SCENARIO_MANAGE = "workforce.scenario.manage"

  const val LABOR_COST_VIEW_AGGREGATE = "workforce.labor_cost.view_aggregate"

  const val SKILLS_VIEW = "workforce.skills.view"
  const val SKILLS_MANAGE = "workforce.skills.manage"

  const val RECOMMENDATIONS_VIEW = "workforce.recommendations.view"
  const val EXPORT_ANALYTICS = "workforce.analytics.export"
  const val AUDIT_VIEW = "workforce.audit.view"

  fun permissionsForRole(role: NexRole): Set<String> =
    when (role) {
      NexRole.EMPLOYEE -> emptySet()
      NexRole.SUPERVISOR ->
        setOf(OVERVIEW_VIEW_TEAM, ATTENDANCE_VIEW, OVERTIME_VIEW, CAPACITY_VIEW)
      NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER ->
        setOf(
          OVERVIEW_VIEW_DEPT,
          HEADCOUNT_VIEW,
          TURNOVER_VIEW,
          ATTENDANCE_VIEW,
          OVERTIME_VIEW,
          CAPACITY_VIEW,
          CAPACITY_MANAGE,
          FORECAST_VIEW,
          SCENARIO_VIEW,
          SCENARIO_MANAGE,
          LABOR_COST_VIEW_AGGREGATE,
          SKILLS_VIEW,
          SKILLS_MANAGE,
          RECOMMENDATIONS_VIEW,
        )
      NexRole.HR_ADMIN ->
        setOf(
          OVERVIEW_VIEW_COMPANY,
          HEADCOUNT_VIEW,
          ATTENDANCE_VIEW,
          OVERTIME_VIEW,
          CAPACITY_VIEW,
          SKILLS_VIEW,
          SKILLS_MANAGE,
        )
      NexRole.HR_MANAGER ->
        setOf(
          OVERVIEW_VIEW_COMPANY,
          HEADCOUNT_VIEW,
          TURNOVER_VIEW,
          ATTENDANCE_VIEW,
          OVERTIME_VIEW,
          CAPACITY_VIEW,
          CAPACITY_MANAGE,
          FORECAST_VIEW,
          FORECAST_RUN,
          SCENARIO_VIEW,
          SCENARIO_MANAGE,
          LABOR_COST_VIEW_AGGREGATE,
          SKILLS_VIEW,
          SKILLS_MANAGE,
          RECOMMENDATIONS_VIEW,
          EXPORT_ANALYTICS,
          AUDIT_VIEW,
        )
      NexRole.PAYROLL_ADMIN ->
        setOf(
          HEADCOUNT_VIEW,
          OVERTIME_VIEW,
          FORECAST_VIEW,
          SCENARIO_VIEW,
          LABOR_COST_VIEW_AGGREGATE,
        )
      NexRole.FINANCE ->
        setOf(
          OVERVIEW_VIEW_COMPANY,
          HEADCOUNT_VIEW,
          OVERTIME_VIEW,
          FORECAST_VIEW,
          FORECAST_RUN,
          SCENARIO_VIEW,
          SCENARIO_MANAGE,
          LABOR_COST_VIEW_AGGREGATE,
          RECOMMENDATIONS_VIEW,
          EXPORT_ANALYTICS,
          AUDIT_VIEW,
        )
      NexRole.TENANT_ADMIN ->
        setOf(
          OVERVIEW_VIEW_COMPANY,
          HEADCOUNT_VIEW,
          CAPACITY_VIEW,
          SCENARIO_VIEW,
          LABOR_COST_VIEW_AGGREGATE,
          AUDIT_VIEW,
        )
      NexRole.TENANT_OWNER ->
        setOf(
          OVERVIEW_VIEW_COMPANY,
          HEADCOUNT_VIEW,
          TURNOVER_VIEW,
          CAPACITY_VIEW,
          FORECAST_VIEW,
          SCENARIO_VIEW,
          LABOR_COST_VIEW_AGGREGATE,
          RECOMMENDATIONS_VIEW,
          EXPORT_ANALYTICS,
          AUDIT_VIEW,
        )
      NexRole.PLATFORM_SUPER_ADMIN -> emptySet()
    }
}

data class WorkforceContext(
  val tenantId: String,
  val companyName: String,
  val actorId: String,
  val actorName: String,
  val role: NexRole,
  val departmentId: String? = null,
  val departmentName: String? = null,
  val branchId: String? = null,
  val teamId: String? = null,
  val smallGroupMinThreshold: Int = 5,
  val permissions: Set<String> = WorkforcePermissions.permissionsForRole(role),
) {
  fun hasPermission(code: String): Boolean = code in permissions

  val canAccessModule: Boolean
    get() = permissions.isNotEmpty()

  val scopeLabel: String
    get() =
      when {
        hasPermission(WorkforcePermissions.OVERVIEW_VIEW_COMPANY) -> "Cakupan: Seluruh Perusahaan"
        hasPermission(WorkforcePermissions.OVERVIEW_VIEW_DEPT) -> "Cakupan: Departemen ${departmentName ?: departmentId ?: "-"}"
        hasPermission(WorkforcePermissions.OVERVIEW_VIEW_TEAM) -> "Cakupan: Tim Operasional"
        hasPermission(WorkforcePermissions.LABOR_COST_VIEW_AGGREGATE) -> "Cakupan: Agregat Biaya Payroll"
        else -> "Akses Dibatasi"
      }

  val isDepartmentScopedOnly: Boolean
    get() =
      !hasPermission(WorkforcePermissions.OVERVIEW_VIEW_COMPANY) &&
        hasPermission(WorkforcePermissions.OVERVIEW_VIEW_DEPT)

  val isTeamScopedOnly: Boolean
    get() =
      !hasPermission(WorkforcePermissions.OVERVIEW_VIEW_COMPANY) &&
        !hasPermission(WorkforcePermissions.OVERVIEW_VIEW_DEPT) &&
        hasPermission(WorkforcePermissions.OVERVIEW_VIEW_TEAM)

  val canViewLaborCost: Boolean
    get() = hasPermission(WorkforcePermissions.LABOR_COST_VIEW_AGGREGATE)

  val canRunForecast: Boolean
    get() = hasPermission(WorkforcePermissions.FORECAST_RUN)

  val canManageScenarios: Boolean
    get() = hasPermission(WorkforcePermissions.SCENARIO_MANAGE)

  val canExport: Boolean
    get() = hasPermission(WorkforcePermissions.EXPORT_ANALYTICS)
}
