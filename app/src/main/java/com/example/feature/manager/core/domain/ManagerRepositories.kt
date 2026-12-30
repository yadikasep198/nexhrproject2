package com.example.feature.manager.core.domain

import com.example.feature.supervisor.core.domain.ApprovalActionType

data class ManagerMemberPageResult(
  val items: List<DepartmentMember>,
  val totalCount: Int,
  val hasMore: Boolean,
  val availableTeams: List<String>,
  val availableBranches: List<String>,
)

interface ManagerRepository {
  suspend fun getDashboard(context: ManagerContext, periodLabel: String): Result<ManagerDashboard>
  suspend fun getStructure(context: ManagerContext): Result<DepartmentStructure>
  suspend fun searchMembers(
    context: ManagerContext,
    query: String,
    teamFilter: String?,
    branchFilter: String?,
    page: Int,
    pageSize: Int,
  ): Result<ManagerMemberPageResult>

  suspend fun getKpis(context: ManagerContext): Result<List<DepartmentKPI>>
  suspend fun getObjectives(context: ManagerContext): Result<List<DepartmentObjective>>
  suspend fun updateObjectiveKeyResult(
    context: ManagerContext,
    objectiveId: String,
    keyResultId: String,
    newValue: Double,
    note: String,
  ): Result<DepartmentObjective>
  suspend fun createObjective(
    context: ManagerContext,
    title: String,
    ownerName: String,
    periodLabel: String,
    alignment: GoalAlignmentLevel,
    indicatorNote: String,
  ): Result<DepartmentObjective>

  suspend fun getReviews(context: ManagerContext): Result<List<PerformanceReview>>
  suspend fun submitManagerReview(
    context: ManagerContext,
    reviewId: String,
    assessmentNote: String,
    feedbackSummary: String,
  ): Result<PerformanceReview>

  suspend fun getWorkforcePlan(context: ManagerContext): Result<WorkforcePlan>
  suspend fun getStaffingGaps(context: ManagerContext): Result<List<StaffingGap>>
  suspend fun getRequisitions(context: ManagerContext): Result<List<HeadcountRequisition>>
  suspend fun createRequisition(
    context: ManagerContext,
    positionTitle: String,
    requestedCount: Int,
    justification: String,
    priority: RequisitionPriority,
    targetFulfillmentDate: String,
  ): Result<HeadcountRequisition>

  suspend fun getMetrics(context: ManagerContext, periodLabel: String): Result<List<DepartmentMetric>>
  suspend fun getForecast(context: ManagerContext): Result<WorkforceForecast>

  suspend fun getApprovals(context: ManagerContext): Result<List<ManagerApproval>>
  suspend fun decideApproval(
    context: ManagerContext,
    approvalId: String,
    action: ApprovalActionType,
    note: String,
  ): Result<ManagerApproval>
}

class GetManagerDashboardUseCase(private val repository: ManagerRepository) {
  suspend operator fun invoke(context: ManagerContext, periodLabel: String): Result<ManagerDashboard> =
    repository.getDashboard(context, periodLabel)
}

class SubmitRequisitionUseCase(private val repository: ManagerRepository) {
  suspend operator fun invoke(
    context: ManagerContext,
    positionTitle: String,
    requestedCount: Int,
    justification: String,
    priority: RequisitionPriority,
    targetDate: String,
  ): Result<HeadcountRequisition> {
    val err = ManagerAnalyticsRules.validateRequisition(positionTitle, requestedCount, justification, targetDate, context)
    if (err != null) return Result.failure(IllegalArgumentException(err))
    return repository.createRequisition(context, positionTitle.trim(), requestedCount, justification.trim(), priority, targetDate.trim())
  }
}

class DecideManagerApprovalUseCase(private val repository: ManagerRepository) {
  suspend operator fun invoke(
    context: ManagerContext,
    approvalId: String,
    action: ApprovalActionType,
    note: String,
  ): Result<ManagerApproval> = repository.decideApproval(context, approvalId, action, note)
}
