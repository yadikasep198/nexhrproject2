package com.example.feature.supervisor.core.domain

data class TeamPageResult(
  val items: List<TeamMember>,
  val totalCount: Int,
  val hasMore: Boolean,
  val availableDepartments: List<Pair<String, String>>,
  val availableShifts: List<String>,
)

interface SupervisorRepository {
  suspend fun getDashboard(context: SupervisorContext): Result<SupervisorDashboard>
  suspend fun searchTeamMembers(
    context: SupervisorContext,
    query: String,
    statusFilter: TeamAttendanceState? = null,
    departmentId: String? = null,
    shiftName: String? = null,
    page: Int = 0,
    pageSize: Int = 10,
  ): Result<TeamPageResult>
  suspend fun getTeamAttendance(
    context: SupervisorContext,
    statusFilter: TeamAttendanceState? = null,
  ): Result<List<TeamAttendanceItem>>
  suspend fun getSchedules(context: SupervisorContext, branchFilter: String? = null): Result<List<TeamSchedule>>
  suspend fun assignShift(context: SupervisorContext, assignment: ShiftAssignment): Result<TeamSchedule>
  suspend fun getApprovals(context: SupervisorContext, category: ApprovalCategory? = null): Result<List<ApprovalItem>>
  suspend fun decideApproval(
    context: SupervisorContext,
    approvalId: String,
    action: ApprovalActionType,
    note: String,
  ): Result<ApprovalItem>
  suspend fun getOvertimeRequests(context: SupervisorContext): Result<List<OvertimeRequest>>
  suspend fun getTeamReport(context: SupervisorContext, periodLabel: String): Result<TeamReportSummary>
}
