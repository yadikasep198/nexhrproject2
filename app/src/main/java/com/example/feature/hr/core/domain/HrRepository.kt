package com.example.feature.hr.core.domain

import com.example.feature.supervisor.core.domain.ApprovalActionType

data class HrEmployeePageResult(
  val items: List<HrEmployeeSummary>,
  val totalCount: Int,
  val hasMore: Boolean,
  val availableDepartments: List<String>,
  val availableBranches: List<String>,
)

interface HrRepository {
  suspend fun getDashboard(context: HrContext): Result<HrDashboard>
  suspend fun searchEmployees(
    context: HrContext,
    query: String,
    departmentFilter: String?,
    branchFilter: String?,
    statusFilter: String?,
    typeFilter: String?,
    contractStatusFilter: ContractStatus?,
    sortByNameAsc: Boolean,
    page: Int,
    pageSize: Int,
  ): Result<HrEmployeePageResult>
  suspend fun getEmployeeDetail(context: HrContext, employeeId: String): Result<HrEmployeeDetail>
  suspend fun createEmployee(
    context: HrContext,
    fullName: String,
    employeeCode: String,
    jobTitle: String,
    departmentName: String,
    branchName: String,
    employmentType: String,
    workEmail: String,
  ): Result<HrEmployeeSummary>

  suspend fun getContracts(context: HrContext): Result<List<EmploymentContract>>
  suspend fun transitionContractStatus(context: HrContext, contractId: String, nextStatus: ContractStatus): Result<EmploymentContract>

  suspend fun getDocuments(context: HrContext): Result<List<HrDocumentRecord>>
  suspend fun verifyDocument(
    context: HrContext,
    documentId: String,
    approve: Boolean,
    rejectionReason: String?,
  ): Result<HrDocumentRecord>

  suspend fun getOnboardings(context: HrContext): Result<List<OnboardingProcess>>
  suspend fun toggleOnboardingTask(context: HrContext, processId: String, taskId: String): Result<OnboardingProcess>
  suspend fun completeOnboarding(context: HrContext, processId: String): Result<OnboardingProcess>

  suspend fun getOffboardings(context: HrContext): Result<List<OffboardingProcess>>
  suspend fun toggleOffboardingTask(context: HrContext, processId: String, taskId: String): Result<OffboardingProcess>

  suspend fun getProcessRequests(context: HrContext): Result<List<HrProcessRequest>>
  suspend fun decideProcessRequest(
    context: HrContext,
    requestId: String,
    action: ApprovalActionType,
    note: String,
  ): Result<HrProcessRequest>

  suspend fun getRequisitions(context: HrContext): Result<List<HrRequisitionItem>>
  suspend fun decideRequisition(context: HrContext, requisitionId: String, approve: Boolean): Result<HrRequisitionItem>

  suspend fun getHrCases(context: HrContext): Result<List<HrCase>>
  suspend fun getOrgNodes(context: HrContext): Result<List<HrOrgNode>>
  suspend fun getAnalyticsReports(context: HrContext): Result<List<HrAnalyticsReportItem>>
  suspend fun getRegulatoryReferences(context: HrContext): Result<List<RegulatoryReference>>
}
