package com.example.feature.anomaly.core.domain

import com.example.core.model.NexRole

/**
 * Granular PBAC permissions for Phase 09F — Advanced Anomaly & Risk Intelligence.
 * Frontend filtering is never a security boundary; server RLS & RPC must enforce these
 * independently from authenticated user claims.
 */
object AnomalyPermissions {
  const val DASHBOARD_VIEW = "anomaly.dashboard.view"
  const val OPERATIONAL_SUMMARY_VIEW = "anomaly.summary.operational"
  const val DEPT_AGGREGATE_VIEW = "anomaly.summary.department_aggregate"

  const val FINDINGS_ATTENDANCE_VIEW = "anomaly.findings.attendance.view"
  const val FINDINGS_OVERTIME_VIEW = "anomaly.findings.overtime.view"
  const val FINDINGS_PAYROLL_VIEW = "anomaly.findings.payroll.view"
  const val FINDINGS_WORKFLOW_VIEW = "anomaly.findings.workflow.view"
  const val FINDINGS_ADMIN_VIEW = "anomaly.findings.admin.view"

  const val INVESTIGATION_VIEW_HR = "anomaly.investigation.hr.view"
  const val INVESTIGATION_VIEW_PAYROLL = "anomaly.investigation.payroll.view"
  const val INVESTIGATION_MANAGE = "anomaly.investigation.manage"
  const val INVESTIGATION_ESCALATE = "anomaly.investigation.escalate"
  const val FALSE_POSITIVE_MARK = "anomaly.false_positive.mark"

  const val RULES_VIEW = "anomaly.rules.view"
  const val RULES_TUNE = "anomaly.rules.tune"
  const val RUN_BATCH_DETECT = "anomaly.batch.run"
  const val AUDIT_VIEW = "anomaly.audit.view"

  fun permissionsForRole(role: NexRole): Set<String> =
    when (role) {
      // Employee MUST NOT access anomaly/fraud dashboard or internal investigations
      NexRole.EMPLOYEE -> emptySet()

      // Supervisor: operational team summary only; NO sensitive HR/Payroll investigation access
      NexRole.SUPERVISOR ->
        setOf(
          DASHBOARD_VIEW,
          OPERATIONAL_SUMMARY_VIEW,
          FINDINGS_ATTENDANCE_VIEW,
          FINDINGS_OVERTIME_VIEW,
        )

      // Manager: aggregated department insights only; NO individual sensitive investigation access
      NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER ->
        setOf(
          DASHBOARD_VIEW,
          OPERATIONAL_SUMMARY_VIEW,
          DEPT_AGGREGATE_VIEW,
          FINDINGS_ATTENDANCE_VIEW,
          FINDINGS_OVERTIME_VIEW,
          FINDINGS_WORKFLOW_VIEW,
        )

      // HR Admin: HR operational & attendance/workflow findings within HR scope
      NexRole.HR_ADMIN ->
        setOf(
          DASHBOARD_VIEW,
          OPERATIONAL_SUMMARY_VIEW,
          DEPT_AGGREGATE_VIEW,
          FINDINGS_ATTENDANCE_VIEW,
          FINDINGS_OVERTIME_VIEW,
          FINDINGS_WORKFLOW_VIEW,
          INVESTIGATION_VIEW_HR,
          INVESTIGATION_MANAGE,
          FALSE_POSITIVE_MARK,
          RULES_VIEW,
          AUDIT_VIEW,
        )

      // HR Manager: full HR investigation authority + escalation + rule tuning for HR scope
      NexRole.HR_MANAGER ->
        setOf(
          DASHBOARD_VIEW,
          OPERATIONAL_SUMMARY_VIEW,
          DEPT_AGGREGATE_VIEW,
          FINDINGS_ATTENDANCE_VIEW,
          FINDINGS_OVERTIME_VIEW,
          FINDINGS_WORKFLOW_VIEW,
          INVESTIGATION_VIEW_HR,
          INVESTIGATION_MANAGE,
          INVESTIGATION_ESCALATE,
          FALSE_POSITIVE_MARK,
          RULES_VIEW,
          RULES_TUNE,
          RUN_BATCH_DETECT,
          AUDIT_VIEW,
        )

      // Payroll Admin: payroll anomaly & trace review + mark false positive within payroll scope
      NexRole.PAYROLL_ADMIN ->
        setOf(
          DASHBOARD_VIEW,
          FINDINGS_PAYROLL_VIEW,
          FINDINGS_OVERTIME_VIEW,
          INVESTIGATION_VIEW_PAYROLL,
          INVESTIGATION_MANAGE,
          FALSE_POSITIVE_MARK,
          RULES_VIEW,
          RUN_BATCH_DETECT,
          AUDIT_VIEW,
        )

      // Finance: read & escalate payroll anomalies + calculation trace verification; no silent edit
      NexRole.FINANCE ->
        setOf(
          DASHBOARD_VIEW,
          FINDINGS_PAYROLL_VIEW,
          FINDINGS_WORKFLOW_VIEW,
          INVESTIGATION_VIEW_PAYROLL,
          INVESTIGATION_ESCALATE,
          RULES_VIEW,
          AUDIT_VIEW,
        )

      // Tenant Admin: security/admin anomalies + engine health & governance; no individual sensitive HR case access
      NexRole.TENANT_ADMIN ->
        setOf(
          DASHBOARD_VIEW,
          DEPT_AGGREGATE_VIEW,
          FINDINGS_ADMIN_VIEW,
          FINDINGS_WORKFLOW_VIEW,
          RULES_VIEW,
          RULES_TUNE,
          RUN_BATCH_DETECT,
          AUDIT_VIEW,
        )

      // Tenant Owner: governance, admin/security & aggregate risk visibility + escalation;
      // keeps personal sensitive HR medical/disciplinary separation unless escalated
      NexRole.TENANT_OWNER ->
        setOf(
          DASHBOARD_VIEW,
          OPERATIONAL_SUMMARY_VIEW,
          DEPT_AGGREGATE_VIEW,
          FINDINGS_WORKFLOW_VIEW,
          FINDINGS_ADMIN_VIEW,
          FINDINGS_PAYROLL_VIEW,
          INVESTIGATION_ESCALATE,
          RULES_VIEW,
          RULES_TUNE,
          RUN_BATCH_DETECT,
          AUDIT_VIEW,
        )

      // Platform Super Admin is web-only and excluded from Android
      NexRole.PLATFORM_SUPER_ADMIN -> emptySet()
    }
}

data class AnomalyContext(
  val tenantId: String,
  val companyName: String,
  val actorEmployeeId: String,
  val actorName: String,
  val role: NexRole,
  val departmentId: String? = null,
  val branchId: String? = null,
  val isOnline: Boolean = true,
  val permissions: Set<String> = AnomalyPermissions.permissionsForRole(role),
) {
  fun hasPermission(code: String): Boolean = code in permissions

  val canAccessModule: Boolean
    get() = role != NexRole.EMPLOYEE &&
      role != NexRole.PLATFORM_SUPER_ADMIN &&
      hasPermission(AnomalyPermissions.DASHBOARD_VIEW)

  val canViewIndividualCases: Boolean
    get() = hasPermission(AnomalyPermissions.INVESTIGATION_VIEW_HR) ||
      hasPermission(AnomalyPermissions.INVESTIGATION_VIEW_PAYROLL) ||
      hasPermission(AnomalyPermissions.FINDINGS_ADMIN_VIEW)

  val canManageInvestigations: Boolean
    get() = hasPermission(AnomalyPermissions.INVESTIGATION_MANAGE)

  val canTuneRules: Boolean
    get() = hasPermission(AnomalyPermissions.RULES_TUNE)

  val canRunBatch: Boolean
    get() = hasPermission(AnomalyPermissions.RUN_BATCH_DETECT)
}
