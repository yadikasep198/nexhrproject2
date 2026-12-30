package com.example.feature.copilot.core.domain

import com.example.core.model.NexRole

/**
 * Granular PBAC permissions for Phase 09E — NexHR AI Copilot.
 * Server-side authorization MUST derive these from the authenticated session,
 * NEVER from prompts or unverified frontend claims.
 */
object CopilotPermissions {
  const val USE = "copilot.use"
  const val HISTORY_MANAGE = "copilot.history.manage"
  const val FEEDBACK_SUBMIT = "copilot.feedback.submit"

  const val CONTEXT_ATTENDANCE = "copilot.context.attendance"
  const val CONTEXT_LEAVE = "copilot.context.leave"
  const val CONTEXT_PAYROLL_OWN = "copilot.context.payroll_own"
  const val CONTEXT_PAYROLL_ALL = "copilot.context.payroll_all"
  const val CONTEXT_TEAM = "copilot.context.team"
  const val CONTEXT_DEPARTMENT = "copilot.context.department"
  const val CONTEXT_HR_POLICY = "copilot.context.hr_policy"
  const val CONTEXT_REGULATORY = "copilot.context.regulatory"
  const val CONTEXT_WORKFLOW = "copilot.context.workflow"
  const val CONTEXT_WORKFORCE = "copilot.context.workforce"
  const val CONTEXT_ANOMALY = "copilot.context.anomaly"
  const val CONTEXT_EXPERIENCE = "copilot.context.experience"

  const val TOOLS_DRAFT = "copilot.tools.draft"
  const val GOVERNANCE_VIEW = "copilot.governance.view"
  const val GOVERNANCE_MANAGE = "copilot.governance.manage"
  const val USAGE_VIEW = "copilot.usage.view"
  const val SAFETY_VIEW = "copilot.safety.view"

  fun permissionsForRole(role: NexRole): Set<String> =
    when (role) {
      NexRole.EMPLOYEE ->
        setOf(
          USE,
          HISTORY_MANAGE,
          FEEDBACK_SUBMIT,
          CONTEXT_ATTENDANCE,
          CONTEXT_LEAVE,
          CONTEXT_PAYROLL_OWN,
          CONTEXT_HR_POLICY,
          CONTEXT_WORKFLOW,
          CONTEXT_EXPERIENCE,
          TOOLS_DRAFT,
        )

      NexRole.SUPERVISOR ->
        setOf(
          USE,
          HISTORY_MANAGE,
          FEEDBACK_SUBMIT,
          CONTEXT_ATTENDANCE,
          CONTEXT_LEAVE,
          CONTEXT_PAYROLL_OWN,
          CONTEXT_TEAM,
          CONTEXT_HR_POLICY,
          CONTEXT_REGULATORY,
          CONTEXT_WORKFLOW,
          CONTEXT_ANOMALY,
          CONTEXT_EXPERIENCE,
          TOOLS_DRAFT,
        )

      NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER ->
        setOf(
          USE,
          HISTORY_MANAGE,
          FEEDBACK_SUBMIT,
          CONTEXT_ATTENDANCE,
          CONTEXT_LEAVE,
          CONTEXT_PAYROLL_OWN,
          CONTEXT_TEAM,
          CONTEXT_DEPARTMENT,
          CONTEXT_HR_POLICY,
          CONTEXT_REGULATORY,
          CONTEXT_WORKFLOW,
          CONTEXT_WORKFORCE,
          CONTEXT_ANOMALY,
          CONTEXT_EXPERIENCE,
          TOOLS_DRAFT,
        )

      NexRole.HR_ADMIN ->
        setOf(
          USE,
          HISTORY_MANAGE,
          FEEDBACK_SUBMIT,
          CONTEXT_ATTENDANCE,
          CONTEXT_LEAVE,
          CONTEXT_TEAM,
          CONTEXT_DEPARTMENT,
          CONTEXT_HR_POLICY,
          CONTEXT_REGULATORY,
          CONTEXT_WORKFLOW,
          CONTEXT_WORKFORCE,
          CONTEXT_ANOMALY,
          CONTEXT_EXPERIENCE,
          TOOLS_DRAFT,
        )

      NexRole.HR_MANAGER ->
        setOf(
          USE,
          HISTORY_MANAGE,
          FEEDBACK_SUBMIT,
          CONTEXT_ATTENDANCE,
          CONTEXT_LEAVE,
          CONTEXT_PAYROLL_OWN,
          CONTEXT_TEAM,
          CONTEXT_DEPARTMENT,
          CONTEXT_HR_POLICY,
          CONTEXT_REGULATORY,
          CONTEXT_WORKFLOW,
          CONTEXT_WORKFORCE,
          CONTEXT_ANOMALY,
          CONTEXT_EXPERIENCE,
          TOOLS_DRAFT,
          GOVERNANCE_VIEW,
          USAGE_VIEW,
          SAFETY_VIEW,
        )

      NexRole.PAYROLL_ADMIN ->
        setOf(
          USE,
          HISTORY_MANAGE,
          FEEDBACK_SUBMIT,
          CONTEXT_PAYROLL_OWN,
          CONTEXT_PAYROLL_ALL,
          CONTEXT_REGULATORY,
          CONTEXT_WORKFLOW,
          CONTEXT_ANOMALY,
          CONTEXT_EXPERIENCE,
          TOOLS_DRAFT,
        )

      NexRole.FINANCE ->
        setOf(
          USE,
          HISTORY_MANAGE,
          FEEDBACK_SUBMIT,
          CONTEXT_PAYROLL_OWN,
          CONTEXT_PAYROLL_ALL,
          CONTEXT_REGULATORY,
          CONTEXT_WORKFLOW,
          CONTEXT_WORKFORCE,
          CONTEXT_ANOMALY,
          CONTEXT_EXPERIENCE,
          GOVERNANCE_VIEW,
          USAGE_VIEW,
        )

      NexRole.TENANT_ADMIN ->
        setOf(
          USE,
          HISTORY_MANAGE,
          FEEDBACK_SUBMIT,
          CONTEXT_HR_POLICY,
          CONTEXT_REGULATORY,
          CONTEXT_WORKFLOW,
          CONTEXT_WORKFORCE,
          CONTEXT_ANOMALY,
          CONTEXT_EXPERIENCE,
          GOVERNANCE_VIEW,
          GOVERNANCE_MANAGE,
          USAGE_VIEW,
          SAFETY_VIEW,
        )

      NexRole.TENANT_OWNER ->
        setOf(
          USE,
          HISTORY_MANAGE,
          FEEDBACK_SUBMIT,
          CONTEXT_ATTENDANCE,
          CONTEXT_LEAVE,
          CONTEXT_PAYROLL_OWN,
          CONTEXT_PAYROLL_ALL,
          CONTEXT_TEAM,
          CONTEXT_DEPARTMENT,
          CONTEXT_HR_POLICY,
          CONTEXT_REGULATORY,
          CONTEXT_WORKFLOW,
          CONTEXT_WORKFORCE,
          CONTEXT_ANOMALY,
          CONTEXT_EXPERIENCE,
          TOOLS_DRAFT,
          GOVERNANCE_VIEW,
          GOVERNANCE_MANAGE,
          USAGE_VIEW,
          SAFETY_VIEW,
        )

      NexRole.PLATFORM_SUPER_ADMIN -> emptySet()
    }
}

enum class CopilotPageContext(val label: String) {
  HOME("Beranda"),
  ATTENDANCE("Absensi & Lembur"),
  LEAVE("Cuti & Izin"),
  PAYSLIP("Slip Gaji Pribadi"),
  PAYROLL("Payroll & Finance"),
  WORKFORCE("Workforce Analytics"),
  REGULATORY("Regulasi Indonesia"),
  WORKFLOW("Universal Workflow"),
  HR_PROCESS("Proses & Dokumen HR"),
  TENANT_ADMIN("Pengaturan Perusahaan"),
}

data class CopilotContext(
  val tenantId: String,
  val companyName: String,
  val actorEmployeeId: String,
  val actorName: String,
  val role: NexRole,
  val departmentId: String? = null,
  val branchId: String? = null,
  val pageContext: CopilotPageContext = CopilotPageContext.HOME,
  val isOnline: Boolean = true,
  val permissions: Set<String> = CopilotPermissions.permissionsForRole(role),
) {
  fun hasPermission(code: String): Boolean = code in permissions

  val canUseCopilot: Boolean get() = hasPermission(CopilotPermissions.USE)
  val canViewGovernance: Boolean get() = hasPermission(CopilotPermissions.GOVERNANCE_VIEW)
  val canManageGovernance: Boolean get() = hasPermission(CopilotPermissions.GOVERNANCE_MANAGE)
  val canViewUsage: Boolean get() = hasPermission(CopilotPermissions.USAGE_VIEW)
  val canViewSafety: Boolean get() = hasPermission(CopilotPermissions.SAFETY_VIEW)
}
