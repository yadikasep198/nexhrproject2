package com.example.feature.regulatory.core.domain

import com.example.core.model.NexRole

/**
 * Granular PBAC permissions for NexHR Phase 09A — Regulatory Intelligence Indonesia.
 * Strictly separates:
 * - Global regulatory knowledge (read-only registry for authorized roles)
 * - Private tenant-specific impact assessments & legal review actions
 * Ordinary Employees NEVER gain access to confidential internal assessments.
 */
object RegulatoryPermissions {
  const val REGISTRY_VIEW = "regulatory.registry.view"
  const val REGISTRY_MANAGE = "regulatory.registry.manage"
  const val SOURCE_VERIFY = "regulatory.source.verify"
  const val CHANGE_REGISTER = "regulatory.change.register"

  const val AI_ANALYSIS_VIEW = "regulatory.analysis.view"
  const val AI_ANALYSIS_REQUEST = "regulatory.analysis.request"

  const val IMPACT_VIEW_ALL = "regulatory.impact.view_all"
  const val IMPACT_VIEW_PAYROLL = "regulatory.impact.view_payroll"
  const val IMPACT_VIEW_DEPT = "regulatory.impact.view_dept"
  const val IMPACT_VIEW_OPERATIONAL = "regulatory.impact.view_operational"
  const val IMPACT_MANAGE = "regulatory.impact.manage"

  const val ACTION_VIEW = "regulatory.action.view"
  const val ACTION_MANAGE = "regulatory.action.manage"
  const val REVIEW_APPROVE = "regulatory.review.approve"

  const val POLICY_ANNOUNCEMENT_VIEW = "regulatory.policy_announcement.view"
  const val AUDIT_VIEW = "regulatory.audit.view"

  fun permissionsForRole(role: NexRole): Set<String> =
    when (role) {
      NexRole.EMPLOYEE -> setOf(POLICY_ANNOUNCEMENT_VIEW)
      NexRole.SUPERVISOR -> setOf(REGISTRY_VIEW, IMPACT_VIEW_OPERATIONAL, POLICY_ANNOUNCEMENT_VIEW)
      NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER -> setOf(REGISTRY_VIEW, IMPACT_VIEW_DEPT, ACTION_VIEW, POLICY_ANNOUNCEMENT_VIEW)
      NexRole.HR_ADMIN ->
        setOf(
          REGISTRY_VIEW,
          CHANGE_REGISTER,
          AI_ANALYSIS_VIEW,
          IMPACT_VIEW_ALL,
          IMPACT_MANAGE,
          ACTION_VIEW,
          ACTION_MANAGE,
          AUDIT_VIEW,
          POLICY_ANNOUNCEMENT_VIEW,
        )
      NexRole.HR_MANAGER ->
        setOf(
          REGISTRY_VIEW,
          REGISTRY_MANAGE,
          SOURCE_VERIFY,
          CHANGE_REGISTER,
          AI_ANALYSIS_VIEW,
          AI_ANALYSIS_REQUEST,
          IMPACT_VIEW_ALL,
          IMPACT_MANAGE,
          ACTION_VIEW,
          ACTION_MANAGE,
          REVIEW_APPROVE,
          AUDIT_VIEW,
          POLICY_ANNOUNCEMENT_VIEW,
        )
      NexRole.PAYROLL_ADMIN, NexRole.FINANCE ->
        setOf(
          REGISTRY_VIEW,
          AI_ANALYSIS_VIEW,
          IMPACT_VIEW_PAYROLL,
          ACTION_VIEW,
          AUDIT_VIEW,
          POLICY_ANNOUNCEMENT_VIEW,
        )
      NexRole.TENANT_ADMIN ->
        setOf(
          REGISTRY_VIEW,
          CHANGE_REGISTER,
          AI_ANALYSIS_VIEW,
          IMPACT_VIEW_ALL,
          ACTION_VIEW,
          ACTION_MANAGE,
          AUDIT_VIEW,
          POLICY_ANNOUNCEMENT_VIEW,
        )
      NexRole.TENANT_OWNER ->
        setOf(
          REGISTRY_VIEW,
          SOURCE_VERIFY,
          AI_ANALYSIS_VIEW,
          IMPACT_VIEW_ALL,
          ACTION_VIEW,
          REVIEW_APPROVE,
          AUDIT_VIEW,
          POLICY_ANNOUNCEMENT_VIEW,
        )
      NexRole.PLATFORM_SUPER_ADMIN -> emptySet() // Web-only separate platform app
    }
}

data class RegulatoryContext(
  val tenantId: String,
  val companyName: String,
  val actorId: String,
  val actorName: String,
  val role: NexRole,
  val departmentId: String? = null,
  val permissions: Set<String> = RegulatoryPermissions.permissionsForRole(role),
) {
  fun hasPermission(code: String): Boolean = code in permissions

  val canAccessInternalHub: Boolean
    get() = hasPermission(RegulatoryPermissions.REGISTRY_VIEW)

  val canVerifySource: Boolean
    get() = hasPermission(RegulatoryPermissions.SOURCE_VERIFY)

  val canViewConfidentialAssessments: Boolean
    get() =
      hasPermission(RegulatoryPermissions.IMPACT_VIEW_ALL) ||
        hasPermission(RegulatoryPermissions.IMPACT_VIEW_PAYROLL) ||
        hasPermission(RegulatoryPermissions.IMPACT_VIEW_DEPT) ||
        hasPermission(RegulatoryPermissions.IMPACT_VIEW_OPERATIONAL)
}
