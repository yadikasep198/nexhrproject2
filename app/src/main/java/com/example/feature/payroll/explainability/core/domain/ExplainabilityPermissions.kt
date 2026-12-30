package com.example.feature.payroll.explainability.core.domain

import com.example.core.model.NexRole

/**
 * Granular permissions for NexHR Phase 09B — Payroll Explainability Engine.
 * Strictly follows least-privilege separation:
 * - Employee: own payslip & own explanation ONLY.
 * - Supervisor: NO automatic salary/trace access.
 * - Department/Branch Manager: NO automatic individual salary/trace access (aggregate cost only if explicitly granted).
 * - HR Admin / HR Manager: NO automatic unrestricted financial/salary access.
 * - Payroll & Finance: authorized calculation trace, simulation, variance, and rule inspection.
 * - Tenant Owner / Admin: only explicitly granted governance/audit permissions, no automatic bypass.
 * - Platform Super Admin: excluded from Android (web-only app).
 */
object ExplainabilityPermissions {
  const val PAYSLIP_EXPLAIN_OWN = "payroll.explain.own"
  const val TRACE_VIEW_ALL = "payroll.trace.view_all"
  const val TRACE_EXPORT = "payroll.trace.export"
  const val SIMULATION_RUN = "payroll.simulation.run"
  const val VARIANCE_VIEW = "payroll.variance.view"
  const val VARIANCE_VIEW_AGGREGATE = "payroll.variance.view_aggregate"
  const val RULE_VERSION_VIEW = "payroll.rule_version.view"
  const val RULE_VERSION_MANAGE = "payroll.rule_version.manage"
  const val AI_EXPLAIN_REQUEST = "payroll.ai_explain.request"
  const val CORRECTION_REQUEST = "payroll.correction.submit"
  const val CORRECTION_APPROVE = "payroll.correction.approve"
  const val AUDIT_VIEW = "payroll.audit.view"

  fun permissionsForRole(role: NexRole): Set<String> =
    when (role) {
      NexRole.EMPLOYEE -> setOf(PAYSLIP_EXPLAIN_OWN)
      NexRole.SUPERVISOR -> setOf(PAYSLIP_EXPLAIN_OWN) // Operational only — NO team salary access
      NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER ->
        setOf(PAYSLIP_EXPLAIN_OWN, VARIANCE_VIEW_AGGREGATE) // Aggregate cost summary only if granted
      NexRole.HR_ADMIN ->
        setOf(PAYSLIP_EXPLAIN_OWN, RULE_VERSION_VIEW) // No automatic unrestricted financial access
      NexRole.HR_MANAGER ->
        setOf(PAYSLIP_EXPLAIN_OWN, RULE_VERSION_VIEW, VARIANCE_VIEW_AGGREGATE)
      NexRole.PAYROLL_ADMIN ->
        setOf(
          PAYSLIP_EXPLAIN_OWN,
          TRACE_VIEW_ALL,
          SIMULATION_RUN,
          VARIANCE_VIEW,
          VARIANCE_VIEW_AGGREGATE,
          RULE_VERSION_VIEW,
          RULE_VERSION_MANAGE,
          AI_EXPLAIN_REQUEST,
          CORRECTION_REQUEST,
          AUDIT_VIEW,
        )
      NexRole.FINANCE ->
        setOf(
          PAYSLIP_EXPLAIN_OWN,
          TRACE_VIEW_ALL,
          TRACE_EXPORT,
          SIMULATION_RUN,
          VARIANCE_VIEW,
          VARIANCE_VIEW_AGGREGATE,
          RULE_VERSION_VIEW,
          AI_EXPLAIN_REQUEST,
          CORRECTION_APPROVE,
          AUDIT_VIEW,
        )
      NexRole.TENANT_ADMIN ->
        setOf(
          PAYSLIP_EXPLAIN_OWN,
          RULE_VERSION_VIEW,
          VARIANCE_VIEW_AGGREGATE,
          AUDIT_VIEW,
        )
      NexRole.TENANT_OWNER ->
        setOf(
          PAYSLIP_EXPLAIN_OWN,
          RULE_VERSION_VIEW,
          VARIANCE_VIEW_AGGREGATE,
          AUDIT_VIEW,
        )
      NexRole.PLATFORM_SUPER_ADMIN -> emptySet()
    }
}

data class ExplainabilityContext(
  val tenantId: String,
  val companyName: String,
  val actorEmployeeId: String,
  val actorName: String,
  val role: NexRole,
  val permissions: Set<String> = ExplainabilityPermissions.permissionsForRole(role),
) {
  fun hasPermission(code: String): Boolean = code in permissions

  fun canViewEmployeeTrace(targetTenantId: String, targetEmployeeId: String): Boolean {
    if (tenantId != targetTenantId) return false
    if (hasPermission(ExplainabilityPermissions.TRACE_VIEW_ALL)) return true
    return targetEmployeeId == actorEmployeeId &&
      hasPermission(ExplainabilityPermissions.PAYSLIP_EXPLAIN_OWN)
  }

  fun canExportTrace(): Boolean = hasPermission(ExplainabilityPermissions.TRACE_EXPORT)

  fun canRunSimulation(): Boolean = hasPermission(ExplainabilityPermissions.SIMULATION_RUN)

  fun canManageRules(): Boolean = hasPermission(ExplainabilityPermissions.RULE_VERSION_MANAGE)
}
