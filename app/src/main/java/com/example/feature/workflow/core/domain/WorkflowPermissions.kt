package com.example.feature.workflow.core.domain

import com.example.core.model.NexRole

/**
 * Granular PBAC permissions for NexHR Phase 09D — Universal Workflow Engine.
 * Enforces strict least-privilege separation and excludes Platform Super Admin from Android.
 */
object WorkflowPermissions {
  const val VIEW_OWN = "workflow.instance.view_own"
  const val VIEW_TEAM = "workflow.instance.view_team"
  const val VIEW_DEPT = "workflow.instance.view_dept"
  const val VIEW_COMPANY = "workflow.instance.view_company"

  const val ACTION_APPROVE = "workflow.task.approve"
  const val ACTION_REASSIGN = "workflow.task.reassign"
  const val ACTION_WITHDRAW_OWN = "workflow.instance.withdraw_own"

  const val DELEGATION_MANAGE_OWN = "workflow.delegation.manage_own"
  const val DELEGATION_MANAGE_ANY = "workflow.delegation.manage_any"

  const val TEMPLATE_VIEW = "workflow.template.view"
  const val DESIGN_MANAGE = "workflow.definition.manage"
  const val VERSION_PUBLISH = "workflow.version.publish"
  const val POLICY_MANAGE = "workflow.policy.manage"

  const val MONITOR_VIEW = "workflow.monitor.view"
  const val ESCALATION_TRIGGER = "workflow.escalation.trigger"
  const val AUDIT_VIEW = "workflow.audit.view"

  fun permissionsForRole(role: NexRole): Set<String> =
    when (role) {
      NexRole.EMPLOYEE ->
        setOf(VIEW_OWN, ACTION_WITHDRAW_OWN)

      NexRole.SUPERVISOR ->
        setOf(VIEW_OWN, VIEW_TEAM, ACTION_APPROVE, ACTION_WITHDRAW_OWN, DELEGATION_MANAGE_OWN)

      NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER ->
        setOf(
          VIEW_OWN,
          VIEW_TEAM,
          VIEW_DEPT,
          ACTION_APPROVE,
          ACTION_REASSIGN,
          ACTION_WITHDRAW_OWN,
          DELEGATION_MANAGE_OWN,
          TEMPLATE_VIEW,
          MONITOR_VIEW,
        )

      NexRole.HR_ADMIN ->
        setOf(
          VIEW_OWN,
          VIEW_COMPANY,
          ACTION_APPROVE,
          ACTION_REASSIGN,
          ACTION_WITHDRAW_OWN,
          DELEGATION_MANAGE_OWN,
          TEMPLATE_VIEW,
          MONITOR_VIEW,
        )

      NexRole.HR_MANAGER ->
        setOf(
          VIEW_OWN,
          VIEW_COMPANY,
          ACTION_APPROVE,
          ACTION_REASSIGN,
          ACTION_WITHDRAW_OWN,
          DELEGATION_MANAGE_OWN,
          DELEGATION_MANAGE_ANY,
          TEMPLATE_VIEW,
          DESIGN_MANAGE,
          VERSION_PUBLISH,
          MONITOR_VIEW,
          ESCALATION_TRIGGER,
          AUDIT_VIEW,
        )

      NexRole.PAYROLL_ADMIN ->
        setOf(
          VIEW_OWN,
          VIEW_DEPT,
          ACTION_APPROVE,
          ACTION_WITHDRAW_OWN,
          DELEGATION_MANAGE_OWN,
          TEMPLATE_VIEW,
        )

      NexRole.FINANCE ->
        setOf(
          VIEW_OWN,
          VIEW_COMPANY,
          ACTION_APPROVE,
          ACTION_REASSIGN,
          ACTION_WITHDRAW_OWN,
          DELEGATION_MANAGE_OWN,
          TEMPLATE_VIEW,
          MONITOR_VIEW,
          AUDIT_VIEW,
        )

      NexRole.TENANT_ADMIN ->
        setOf(
          VIEW_OWN,
          VIEW_COMPANY,
          ACTION_REASSIGN,
          DELEGATION_MANAGE_ANY,
          TEMPLATE_VIEW,
          DESIGN_MANAGE,
          VERSION_PUBLISH,
          MONITOR_VIEW,
          ESCALATION_TRIGGER,
          AUDIT_VIEW,
        )

      NexRole.TENANT_OWNER ->
        setOf(
          VIEW_OWN,
          VIEW_COMPANY,
          ACTION_APPROVE,
          ACTION_REASSIGN,
          ACTION_WITHDRAW_OWN,
          DELEGATION_MANAGE_OWN,
          DELEGATION_MANAGE_ANY,
          TEMPLATE_VIEW,
          DESIGN_MANAGE,
          VERSION_PUBLISH,
          POLICY_MANAGE,
          MONITOR_VIEW,
          ESCALATION_TRIGGER,
          AUDIT_VIEW,
        )

      NexRole.PLATFORM_SUPER_ADMIN -> emptySet()
    }
}

data class WorkflowContext(
  val tenantId: String,
  val companyName: String,
  val actorEmployeeId: String,
  val actorName: String,
  val role: NexRole,
  val departmentId: String? = null,
  val branchId: String? = null,
  val teamId: String? = null,
  val isOnline: Boolean = true,
  val permissions: Set<String> = WorkflowPermissions.permissionsForRole(role),
) {
  fun hasPermission(code: String): Boolean = code in permissions

  val canAccessModule: Boolean get() = permissions.isNotEmpty()
  val canApprove: Boolean get() = hasPermission(WorkflowPermissions.ACTION_APPROVE)
  val canReassign: Boolean get() = hasPermission(WorkflowPermissions.ACTION_REASSIGN)
  val canManageDelegation: Boolean get() =
    hasPermission(WorkflowPermissions.DELEGATION_MANAGE_OWN) || hasPermission(WorkflowPermissions.DELEGATION_MANAGE_ANY)
  val canViewTemplates: Boolean get() = hasPermission(WorkflowPermissions.TEMPLATE_VIEW)
  val canDesign: Boolean get() = hasPermission(WorkflowPermissions.DESIGN_MANAGE)
  val canPublish: Boolean get() = hasPermission(WorkflowPermissions.VERSION_PUBLISH)
  val canMonitor: Boolean get() = hasPermission(WorkflowPermissions.MONITOR_VIEW)
  val canViewAudit: Boolean get() = hasPermission(WorkflowPermissions.AUDIT_VIEW)

  val scopeLabel: String
    get() =
      when {
        hasPermission(WorkflowPermissions.VIEW_COMPANY) -> "Cakupan: Perusahaan"
        hasPermission(WorkflowPermissions.VIEW_DEPT) -> "Cakupan: Departemen"
        hasPermission(WorkflowPermissions.VIEW_TEAM) -> "Cakupan: Tim Langsung"
        hasPermission(WorkflowPermissions.VIEW_OWN) -> "Cakupan: Pengajuan Saya"
        else -> "Akses Dibatasi"
      }
}
