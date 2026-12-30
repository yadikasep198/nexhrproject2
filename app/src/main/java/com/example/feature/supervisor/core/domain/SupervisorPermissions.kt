package com.example.feature.supervisor.core.domain

/**
 * Granular Permission-Based Access Control (PBAC) definitions for Supervisor role (UI-02).
 * Primary enforcement MUST execute on Supabase backend & RLS — UI checks are defense-in-depth.
 */
object SupervisorPermissions {
  const val TEAM_VIEW = "team.view"
  const val TEAM_VIEW_ATTENDANCE = "team.view_attendance"
  const val TEAM_VIEW_SCHEDULE = "team.view_schedule"
  const val TEAM_VIEW_MEMBER_PROFILE = "team.view_member_profile"
  const val TEAM_VIEW_MEMBER_DOCUMENTS = "team.view_member_documents"

  const val ATTENDANCE_VIEW_TEAM = "attendance.view_team"
  const val ATTENDANCE_VIEW_DETAIL = "attendance.view_detail"
  const val ATTENDANCE_REVIEW_ANOMALY = "attendance.review_anomaly"
  const val ATTENDANCE_REVIEW_CORRECTION = "attendance.review_correction"

  const val LEAVE_VIEW_TEAM = "leave.view_team"
  const val LEAVE_REVIEW = "leave.review"
  const val LEAVE_APPROVE = "leave.approve"
  const val LEAVE_REJECT = "leave.reject"

  const val OVERTIME_VIEW_TEAM = "overtime.view_team"
  const val OVERTIME_REVIEW = "overtime.review"
  const val OVERTIME_APPROVE = "overtime.approve"
  const val OVERTIME_REJECT = "overtime.reject"

  const val SHIFT_VIEW_TEAM = "shift.view_team"
  const val SHIFT_MANAGE_ROSTER = "shift.manage_roster"
  const val SHIFT_APPROVE_EXCHANGE = "shift.approve_exchange"

  const val APPROVAL_VIEW = "approval.view"
  const val APPROVAL_ACTION = "approval.action"
  const val APPROVAL_DELEGATE = "approval.delegate"

  const val ANNOUNCEMENT_VIEW = "announcement.view"
  const val TEAM_REPORT_VIEW = "team.report.view"

  /** Explicitly forbidden capabilities that a Supervisor does NOT automatically inherit. */
  val forbiddenByDefault: Set<String> =
    setOf(
      "payroll.view_salary",
      "payroll.view_payslip",
      "payroll.modify_salary",
      "contract.modify",
      "tax.modify",
      "bpjs.modify",
      "tenant.manage",
      "subscription.manage",
      "branch.cross_access",
    )

  /** Default preview operational supervisor permissions (roster edit enabled, docs disabled). */
  val defaultPreviewPermissions: Set<String> =
    setOf(
      TEAM_VIEW,
      TEAM_VIEW_ATTENDANCE,
      TEAM_VIEW_SCHEDULE,
      TEAM_VIEW_MEMBER_PROFILE,
      ATTENDANCE_VIEW_TEAM,
      ATTENDANCE_VIEW_DETAIL,
      ATTENDANCE_REVIEW_ANOMALY,
      ATTENDANCE_REVIEW_CORRECTION,
      LEAVE_VIEW_TEAM,
      LEAVE_REVIEW,
      LEAVE_APPROVE,
      LEAVE_REJECT,
      OVERTIME_VIEW_TEAM,
      OVERTIME_REVIEW,
      OVERTIME_APPROVE,
      OVERTIME_REJECT,
      SHIFT_VIEW_TEAM,
      SHIFT_MANAGE_ROSTER,
      SHIFT_APPROVE_EXCHANGE,
      APPROVAL_VIEW,
      APPROVAL_ACTION,
      ANNOUNCEMENT_VIEW,
      TEAM_REPORT_VIEW,
    )

  val allKnownPermissions: Set<String> =
    defaultPreviewPermissions + setOf(TEAM_VIEW_MEMBER_DOCUMENTS, APPROVAL_DELEGATE)
}

enum class ScopeType(val label: String) {
  DIRECT_TEAM("Tim Langsung"),
  DEPARTMENT("Departemen"),
  BRANCH("Cabang"),
  REPORTING_LINE("Garis Pelaporan"),
}

data class SupervisorContext(
  val tenantId: String,
  val supervisorEmployeeId: String,
  val supervisorName: String,
  val companyName: String,
  val branchId: String,
  val branchName: String,
  val departmentId: String,
  val departmentName: String,
  val scopeType: ScopeType = ScopeType.DIRECT_TEAM,
  val scopedTeamIds: Set<String> = setOf("team-design-core"),
  val permissions: Set<String> = SupervisorPermissions.defaultPreviewPermissions,
  val timezoneLabel: String = "WIB",
  val hasEmployeeRole: Boolean = true,
) {
  fun hasPermission(permission: String): Boolean = permission in permissions
  fun isForbidden(permission: String): Boolean =
    permission in SupervisorPermissions.forbiddenByDefault && permission !in permissions
}
