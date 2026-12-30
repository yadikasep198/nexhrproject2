package com.example.feature.supervisor.core.domain

import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceTimeCalculator

/**
 * Pure Kotlin Supervisor business, scope, and security rules.
 * Defense-in-depth alongside server-side Supabase RLS & atomic RPC validation.
 */
object SupervisorSecurityRules {

  /** Only members in active tenant and authorized Supervisor scope are visible. */
  fun filterMembersInScope(
    members: List<TeamMember>,
    context: SupervisorContext,
  ): List<TeamMember> {
    if (!context.hasPermission(SupervisorPermissions.TEAM_VIEW)) return emptyList()
    return members.filter { member ->
      member.tenantId == context.tenantId &&
        member.isActive &&
        when (context.scopeType) {
          ScopeType.DIRECT_TEAM -> member.teamId in context.scopedTeamIds
          ScopeType.DEPARTMENT -> member.departmentId == context.departmentId
          ScopeType.BRANCH -> member.branchId == context.branchId
          ScopeType.REPORTING_LINE -> member.isDirectReport || member.teamId in context.scopedTeamIds
        }
    }
  }

  /**
   * Computes operational attendance summary accurately.
   * Pre-shift un-checked-in employees MUST stay NOT_CHECKED_IN — never marked ABSENT early.
   */
  fun resolveAttendanceState(
    hasApprovedLeave: Boolean,
    isOffDay: Boolean,
    hasCheckIn: Boolean,
    lateMinutes: Int,
    currentTime: AttendanceClockTime,
    shiftStart: AttendanceClockTime,
    graceCutoffMinutes: Int = 60,
  ): TeamAttendanceState {
    if (isOffDay) return TeamAttendanceState.OFF
    if (hasApprovedLeave) return TeamAttendanceState.LEAVE_OR_PERMIT
    if (hasCheckIn) return if (lateMinutes > 0) TeamAttendanceState.LATE else TeamAttendanceState.PRESENT
    val passedCutoff = currentTime.toMinutesOfDay() > (shiftStart.toMinutesOfDay() + graceCutoffMinutes)
    return if (passedCutoff) TeamAttendanceState.ABSENT else TeamAttendanceState.NOT_CHECKED_IN
  }

  fun computeAttendanceSummary(
    items: List<TeamAttendanceItem>,
    operationalDateLabel: String,
    sourceLabel: String = "Pratinjau Lokal (menunggu Supabase)",
  ): TeamAttendanceSummary {
    val activeScheduled = items.filter { it.state != TeamAttendanceState.OFF }
    return TeamAttendanceSummary(
      operationalDateLabel = operationalDateLabel,
      sourceLabel = sourceLabel,
      totalMembers = items.size,
      presentCount = activeScheduled.count { it.state == TeamAttendanceState.PRESENT },
      lateCount = activeScheduled.count { it.state == TeamAttendanceState.LATE },
      leaveOrPermitCount = activeScheduled.count { it.state == TeamAttendanceState.LEAVE_OR_PERMIT },
      notCheckedInCount = activeScheduled.count { it.state == TeamAttendanceState.NOT_CHECKED_IN },
      absentCount = activeScheduled.count { it.state == TeamAttendanceState.ABSENT },
    )
  }

  /** Validates shift assignment for conflicts, overnight bounds, and minimum rest hours. */
  fun validateShiftAssignment(
    candidate: ShiftAssignment,
    existingAssignments: List<ShiftAssignment>,
    minRestMinutes: Int = 8 * 60,
  ): String? {
    val sameDay = existingAssignments.filter { it.memberId == candidate.memberId && it.date == candidate.date && it.id != candidate.id }
    if (sameDay.isNotEmpty()) {
      return "Konflik jadwal: ${candidate.memberName} sudah memiliki penugasan shift pada tanggal ${candidate.date.toIsoString()}."
    }
    val duration = AttendanceTimeCalculator.calculateDurationMinutes(candidate.startTime, candidate.endTime, candidate.isOvernight)
    if (duration <= 0 || duration > 16 * 60) {
      return "Durasi shift tidak valid (maksimal 16 jam)."
    }
    // Check previous day's overnight shift ending too close to candidate start
    val prevDay = AttendanceTimeCalculator.addDays(candidate.date, -1)
    val prevOvernight = existingAssignments.firstOrNull { it.memberId == candidate.memberId && it.date == prevDay && it.isOvernight }
    if (prevOvernight != null) {
      val restMinutes = candidate.startTime.toMinutesOfDay() - prevOvernight.endTime.toMinutesOfDay()
      if (restMinutes < minRestMinutes) {
        return "Waktu istirahat kurang dari ${minRestMinutes / 60} jam setelah shift lintas malam sebelumnya."
      }
    }
    return null
  }

  /**
   * Strict approval eligibility check:
   * - Same tenant & within scope
   * - User has `approval.action` + category-specific permission
   * - Prevents self-approval (separation of duties)
   * - Prevents duplicate decisions on already completed requests
   */
  fun validateApprovalAction(
    item: ApprovalItem,
    action: ApprovalActionType,
    context: SupervisorContext,
    alreadyProcessedIds: Set<String> = emptySet(),
  ): String? {
    if (item.tenantId != context.tenantId) return "Akses ditolak: permintaan berasal dari tenant berbeda."
    if (item.teamId !in context.scopedTeamIds) return "Akses ditolak: pengaju di luar cakupan tim Anda."
    if (!context.hasPermission(SupervisorPermissions.APPROVAL_ACTION)) {
      return "Anda tidak memiliki izin approval.action."
    }
    val categoryPermission =
      when (item.category) {
        ApprovalCategory.LEAVE ->
          if (action == ApprovalActionType.REJECT) SupervisorPermissions.LEAVE_REJECT
          else SupervisorPermissions.LEAVE_APPROVE
        ApprovalCategory.OVERTIME ->
          if (action == ApprovalActionType.REJECT) SupervisorPermissions.OVERTIME_REJECT
          else SupervisorPermissions.OVERTIME_APPROVE
        ApprovalCategory.ATTENDANCE_CORRECTION -> SupervisorPermissions.ATTENDANCE_REVIEW_CORRECTION
        ApprovalCategory.SHIFT_EXCHANGE -> SupervisorPermissions.SHIFT_APPROVE_EXCHANGE
      }
    if (!context.hasPermission(categoryPermission)) {
      return "Anda tidak memiliki izin $categoryPermission."
    }
    if (item.requesterEmployeeId == context.supervisorEmployeeId) {
      return "Self-approval dilarang: Supervisor tidak dapat menyetujui atau menolak pengajuan sendiri."
    }
    if (!item.isActionable || item.id in alreadyProcessedIds) {
      return "Pengajuan ini sudah diproses sebelumnya (tindakan duplikat dicegah)."
    }
    return null
  }

  fun canViewPayrollData(context: SupervisorContext): Boolean =
    context.hasPermission("payroll.view_salary") || context.hasPermission("payroll.view_payslip")

  /** Ensures Supervisor directory/detail exports never include sensitive HR/payroll keys. */
  val forbiddenSupervisorFieldKeys: Set<String> =
    setOf("salary", "base_salary", "nik_ktp", "ktp_number", "bank_account", "bank_account_number", "npwp", "medical_record", "health_data", "personal_documents")
}
