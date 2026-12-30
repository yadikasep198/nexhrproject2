package com.example.feature.manager.core.domain

import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus
import com.example.feature.supervisor.core.domain.ApprovalStepRecord

enum class AlertSeverity(val label: String) {
  INFORMATIONAL("Informasi"),
  WARNING("Peringatan"),
  CRITICAL("Kritis"),
}

enum class ManagerAlertTarget {
  ORGANIZATION,
  PERFORMANCE,
  WORKFORCE,
  APPROVALS,
  ANALYTICS,
}

enum class GoalAlignmentLevel(val label: String) {
  COMPANY("Target Perusahaan"),
  DEPARTMENT("Target Departemen"),
  TEAM("Target Tim"),
  INDIVIDUAL("Target Individu"),
}

enum class GoalHealthStatus(val label: String) {
  ON_TRACK("Sesuai Jalur"),
  AT_RISK("Berisiko"),
  BEHIND("Tertinggal"),
  ACHIEVED("Tercapai"),
  NOT_AVAILABLE("Tidak Tersedia"),
}

enum class ReviewStatus(val label: String) {
  NOT_STARTED("Belum Dimulai"),
  SELF_ASSESSMENT("Penilaian Diri"),
  MANAGER_REVIEW("Tinjauan Manager"),
  PENDING_CALIBRATION("Menunggu Kalibrasi"),
  COMPLETED("Selesai"),
}

enum class RequisitionStatus(val label: String) {
  DRAFT("Draf"),
  PENDING_APPROVAL("Menunggu Persetujuan"),
  APPROVED("Disetujui"),
  IN_RECRUITMENT("Proses Rekrutmen HR"),
  FULFILLED("Terpenuhi"),
  REJECTED("Ditolak"),
}

enum class RequisitionPriority(val label: String) {
  LOW("Rendah"),
  MEDIUM("Sedang"),
  HIGH("Tinggi"),
  CRITICAL("Kritis"),
}

enum class ManagerApprovalCategory(val label: String) {
  REQUISITION("Kebutuhan Tenaga Kerja"),
  DEPARTMENT_TARGET("Target Departemen"),
  PERFORMANCE_REVIEW("Evaluasi Kinerja"),
  CROSS_TEAM_OPERATIONAL("Pengajuan Lintas Tim"),
}

data class ManagerKpiCardModel(
  val id: String,
  val title: String,
  val valueLabel: String,
  val periodLabel: String,
  val metricDefinition: String,
  val trendLabel: String?,
  val isPositiveTrend: Boolean?,
  val isDataAvailable: Boolean = true,
)

data class DepartmentAlert(
  val id: String,
  val title: String,
  val detail: String,
  val severity: AlertSeverity,
  val dataBasis: String,
  val target: ManagerAlertTarget,
)

data class DepartmentSummary(
  val departmentId: String,
  val departmentName: String,
  val headName: String,
  val totalHeadcount: Int,
  val activeEmployees: Int,
  val fteCount: Double?,
  val teamCount: Int,
  val branchCount: Int,
  val vacantPositions: Int,
  val workforceStatusLabel: String,
  val teamDistribution: List<Pair<String, Int>>,
  val branchDistribution: List<Pair<String, Int>>,
)

data class PerformanceOverviewSummary(
  val periodLabel: String,
  val kpiProgressPercent: Int?,
  val okrProgressPercent: Int?,
  val goalsAchievedCount: Int,
  val goalsAtRiskCount: Int,
  val pendingReviewsCount: Int,
  val sourceNote: String,
)

data class WorkforceOverviewSummary(
  val activeHeadcount: Int,
  val plannedHeadcount: Int,
  val staffingGap: Int,
  val openRequisitions: Int,
  val capacityUtilizationPercent: Int?,
  val shortageRiskLabel: String,
)

data class ManagerDashboard(
  val operationalPeriodLabel: String,
  val dataSourceLabel: String,
  val lastUpdatedLabel: String,
  val kpis: List<ManagerKpiCardModel>,
  val departmentSummary: DepartmentSummary,
  val performanceOverview: PerformanceOverviewSummary,
  val workforceOverview: WorkforceOverviewSummary,
  val alerts: List<DepartmentAlert>,
  val pendingDecisions: List<ManagerApproval>,
  val isPreviewData: Boolean = true,
)

data class DepartmentMember(
  val id: String,
  val tenantId: String,
  val departmentId: String,
  val teamId: String,
  val teamName: String,
  val branchId: String,
  val branchName: String,
  val fullName: String,
  val initials: String,
  val employeeCode: String,
  val positionName: String,
  val managerName: String,
  val reportingLineLabel: String,
  val employmentStatus: String,
  val isDirectReport: Boolean,
  val isActive: Boolean,
  val workEmail: String,
  val attendanceRatePercent: Int?,
  val latestGoalProgressPercent: Int?,
)

data class DepartmentUnitNode(
  val id: String,
  val tenantId: String,
  val departmentId: String,
  val parentId: String?,
  val name: String,
  val unitType: String, // "Departemen", "Subdepartemen", "Tim"
  val leadName: String,
  val memberCount: Int,
  val vacantCount: Int,
)

data class DepartmentStructure(
  val departmentId: String,
  val departmentName: String,
  val nodes: List<DepartmentUnitNode>,
  val vacantPositions: List<String>,
  val isReadOnly: Boolean,
)

data class DepartmentKPI(
  val id: String,
  val tenantId: String,
  val departmentId: String,
  val scopeLabel: String, // "Departemen", "Tim", "Individu"
  val name: String,
  val ownerName: String,
  val targetValue: Double,
  val actualValue: Double?,
  val unit: String,
  val periodLabel: String,
  val status: GoalHealthStatus,
  val definition: String,
  val isDataIntegrated: Boolean,
) {
  val progressPercent: Int?
    get() =
      if (actualValue == null || targetValue <= 0.0) null
      else ((actualValue / targetValue) * 100.0).toInt().coerceIn(0, 200)
}

data class KeyResult(
  val id: String,
  val title: String,
  val ownerName: String,
  val targetValue: Double,
  val currentValue: Double,
  val unit: String,
  val lastUpdatedLabel: String,
) {
  val progressPercent: Int
    get() = if (targetValue <= 0.0) 0 else ((currentValue / targetValue) * 100.0).toInt().coerceIn(0, 100)
}

data class GoalAuditEntry(
  val id: String,
  val actorName: String,
  val changeSummary: String,
  val timestampLabel: String,
)

data class DepartmentObjective(
  val id: String,
  val tenantId: String,
  val departmentId: String,
  val title: String,
  val ownerName: String,
  val periodLabel: String,
  val alignment: GoalAlignmentLevel,
  val parentGoalTitle: String?,
  val status: GoalHealthStatus,
  val keyResults: List<KeyResult>,
  val indicatorNote: String,
  val auditHistory: List<GoalAuditEntry> = emptyList(),
  val isDataSourceIntegrated: Boolean = false,
) {
  val progressPercent: Int?
    get() = if (keyResults.isEmpty()) null else keyResults.map { it.progressPercent }.average().toInt()
}

data class PerformanceReview(
  val id: String,
  val tenantId: String,
  val departmentId: String,
  val employeeId: String,
  val employeeName: String,
  val positionName: String,
  val cycleLabel: String,
  val status: ReviewStatus,
  val selfAssessmentNote: String?,
  val managerAssessmentNote: String?,
  val goalAchievementPercent: Int?,
  val feedbackSummary: String?,
  val historyLabel: String,
  val isConfidential: Boolean = true,
  val isInManagerScope: Boolean = true,
)

data class WorkforcePlan(
  val id: String,
  val tenantId: String,
  val departmentId: String,
  val periodLabel: String,
  val currentActiveHeadcount: Int,
  val plannedHeadcount: Int,
  val projectedAttrition: Int,
  val approvedInPipeline: Int,
  val capacityNote: String,
) {
  val staffingGap: Int
    get() = (plannedHeadcount - currentActiveHeadcount - approvedInPipeline + projectedAttrition).coerceAtLeast(0)
}

data class StaffingGap(
  val id: String,
  val roleName: String,
  val teamName: String,
  val requiredCount: Int,
  val filledCount: Int,
  val priority: RequisitionPriority,
  val riskNote: String,
) {
  val gapCount: Int
    get() = (requiredCount - filledCount).coerceAtLeast(0)
}

data class HeadcountRequisition(
  val id: String,
  val tenantId: String,
  val departmentId: String,
  val departmentName: String,
  val positionTitle: String,
  val requestedCount: Int,
  val justification: String,
  val priority: RequisitionPriority,
  val targetFulfillmentDate: String,
  val estimatedMonthlyBudgetIdr: Long?, // NULL unless budget.department.view granted
  val status: RequisitionStatus,
  val createdByName: String,
  val createdAtLabel: String,
  val fulfillmentProgressLabel: String,
)

data class DepartmentMetricPoint(
  val periodLabel: String,
  val value: Double?,
)

data class DepartmentMetric(
  val id: String,
  val title: String,
  val unit: String,
  val periodRangeLabel: String,
  val definition: String,
  val dataSource: String,
  val points: List<DepartmentMetricPoint>,
  val isAvailable: Boolean = true,
)

data class WorkforceForecast(
  val periodLabel: String,
  val currentHeadcount: Int,
  val projectedDemand: Int,
  val projectedAttrition: Int,
  val recommendedHiring: Int,
  val confidenceLabel: String,
  val methodologyNote: String,
)

/**
 * Reuses shared approval status, step history, and workflow engine semantics from UI-02.
 */
data class ManagerApproval(
  val id: String,
  val tenantId: String,
  val departmentId: String,
  val requesterEmployeeId: String,
  val requesterName: String,
  val category: ManagerApprovalCategory,
  val title: String,
  val summary: String,
  val periodOrDateLabel: String,
  val status: ApprovalDecisionStatus,
  val currentStepLabel: String,
  val requiredPermission: String,
  val idempotencyKey: String = "mgr-apr-$id",
  val steps: List<ApprovalStepRecord> = emptyList(),
  val isDelegated: Boolean = false,
  val isPreviewData: Boolean = true,
) {
  val isActionable: Boolean
    get() = status == ApprovalDecisionStatus.PENDING || status == ApprovalDecisionStatus.ACTION_REQUIRED
}
