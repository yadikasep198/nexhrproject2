package com.example.feature.intelligence

import com.example.core.model.NexRole

enum class IntelligenceTab(val id: String, val label: String) {
  RINGKASAN("RINGKASAN", "Ringkasan"),
  TALENTA("TALENTA", "Talenta & Kepatuhan"),
  BIAYA("BIAYA", "Biaya Tenaga Kerja"),
  PROYEKSI("PROYEKSI", "Proyeksi"),
  SKENARIO("SKENARIO", "Skenario"),
  RISIKO("RISIKO", "Risiko & Keputusan");

  companion object {
    fun fromInitialTab(raw: String?): IntelligenceTab {
      return when (raw?.trim()?.lowercase()) {
        "biaya", "cost" -> BIAYA
        "talenta", "talent", "kinerja" -> TALENTA
        "proyeksi", "forecast" -> PROYEKSI
        "skenario", "scenario" -> SKENARIO
        "risiko", "risk", "keputusan" -> RISIKO
        else -> RINGKASAN
      }
    }
  }
}

enum class ForecastMetricCode(val code: String, val label: String, val unit: String) {
  HEADCOUNT("HEADCOUNT", "Jumlah Karyawan Aktif", "orang"),
  TURNOVER_RATE("TURNOVER_RATE", "Rasio Turnover Bulanan", "%"),
  DEMAND_GAP("DEMAND_GAP", "Selisih Kapasitas vs Kebutuhan", "orang");

  companion object {
    fun fromCode(raw: String?): ForecastMetricCode =
      entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: HEADCOUNT
  }
}

enum class ForecastMethod(val code: String, val label: String) {
  LINEAR_TREND("LINEAR_TREND", "Regresi Tren Linear"),
  MOVING_AVERAGE("MOVING_AVERAGE", "Moving Average (3 Bulan)"),
  WEIGHTED_MOVING_AVERAGE("WEIGHTED_MOVING_AVERAGE", "Weighted Moving Average");

  companion object {
    fun fromCode(raw: String?): ForecastMethod =
      entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: LINEAR_TREND
  }
}

enum class InsightActionStatus(val code: String, val label: String) {
  OPEN("OPEN", "Terbuka"),
  ACKNOWLEDGED("ACKNOWLEDGED", "Diakui"),
  ACTION_ASSIGNED("ACTION_ASSIGNED", "Ditugaskan"),
  IN_PROGRESS("IN_PROGRESS", "Dalam Tindak Lanjut"),
  RESOLVED("RESOLVED", "Selesai"),
  DISMISSED("DISMISSED", "Ditutup / Abaikan");

  companion object {
    fun fromCode(raw: String?): InsightActionStatus =
      entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: OPEN
  }
}

enum class IntelligenceExportFormat(val extension: String, val mimeType: String, val label: String) {
  CSV("csv", "text/csv", "CSV"),
  XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel (XLSX)"),
  PDF("pdf", "application/pdf", "PDF"),
}

data class IntelligenceFilter(
  val startDate: String? = null,
  val endDate: String? = null,
  val branchId: String? = null,
  val departmentId: String? = null,
  val divisionId: String? = null,
  val jobLevelId: String? = null,
  val employmentType: String? = null,
)

data class CountSlice(
  val label: String,
  val count: Int,
)

data class MonthlyTrendPoint(
  val periodLabel: String,
  val activeHeadcount: Int,
  val newHires: Int,
  val exitsCount: Int?,
  val internalMovements: Int,
)

data class DeptAttendanceSlice(
  val label: String,
  val presentCount: Int,
  val totalCount: Int,
  val lateCount: Int,
) {
  val attendanceRatePct: Double
    get() = if (totalCount > 0) (presentCount.toDouble() / totalCount.toDouble()) * 100.0 else 0.0
}

data class DeptCostSlice(
  val label: String,
  val itemCount: Int,
  val totalSpend: Double,
)

data class SpendTrendSlice(
  val label: String,
  val spend: Double,
)

data class OverviewSection(
  val totalActive: Int = 0,
  val newHires: Int = 0,
  val exitsTotal: Int? = null,
  val netGrowth: Int = 0,
  val netGrowthPct: Double? = null,
  val openingHeadcount: Int = 0,
  val closingHeadcount: Int = 0,
  val privacySuppressed: Boolean = false,
  val byDepartment: List<CountSlice> = emptyList(),
  val byBranch: List<CountSlice> = emptyList(),
  val byEmploymentType: List<CountSlice> = emptyList(),
  val byJobLevel: List<CountSlice> = emptyList(),
  val byDivision: List<CountSlice> = emptyList(),
)

data class MovementSection(
  val turnoverRatePct: Double? = null,
  val voluntaryTurnoverPct: Double? = null,
  val involuntaryTurnoverPct: Double? = null,
  val retentionRatePct: Double? = null,
  val newHireRetentionPct: Double? = null,
  val internalMobilityCount: Int = 0,
  val promotionCount: Int = 0,
  val promotionRatePct: Double? = null,
  val avgTenureMonths: Double = 0.0,
  val privacySuppressed: Boolean = false,
  val monthlyTrends: List<MonthlyTrendPoint> = emptyList(),
)

data class AttendanceSection(
  val attendanceRatePct: Double? = null,
  val punctualityRatePct: Double? = null,
  val lateRatePct: Double? = null,
  val absenceRatePct: Double? = null,
  val overtimeHoursTotal: Double = 0.0,
  val overtimeHoursPerEmployee: Double = 0.0,
  val leaveUtilizationPct: Double? = null,
  val scheduleCoveragePct: Double? = null,
  val departmentComparison: List<DeptAttendanceSlice> = emptyList(),
)

data class PerformanceSection(
  val activeCyclesCount: Int = 0,
  val ratedCount: Int = 0,
  val approvedRatingsCount: Int = 0,
  val completionRatePct: Double? = null,
  val avgFinalScore: Double? = null,
  val kpiAssignmentsCount: Int = 0,
  val activePipCount: Int? = null,
  val ratingDistribution: List<CountSlice> = emptyList(),
)

data class TalentSection(
  val lndEnrollmentsTotal: Int = 0,
  val lndCompletedTotal: Int = 0,
  val lndCompletionRatePct: Double? = null,
  val certificationsVerified: Int = 0,
  val certificationsExpiring30d: Int = 0,
  val careerActiveProgressions: Int = 0,
  val internalMobilityApplications: Int = 0,
  val successionApprovedPlans: Int = 0,
  val successionReadyCandidates: Int = 0,
  val engagementRespondents: Int = 0,
  val engagementScoreAvg: Double? = null,
  val enpsScore: Double? = null,
  val engagementPrivacySuppressed: Boolean = false,
  val erCasesTotal: Int? = null,
  val erCasesOpen: Int? = null,
  val erPrivacySuppressed: Boolean = false,
  val complianceScorePct: Double? = null,
  val complianceOverdueCount: Int = 0,
  val complianceOpenCapaCount: Int = 0,
)

data class CostSection(
  val costAccessGranted: Boolean = false,
  val restrictedNotice: String = "",
  val payrollRunsIncluded: Int = 0,
  val totalGrossSpend: Double? = null,
  val totalNetSpend: Double? = null,
  val totalEmployerBpjs: Double? = null,
  val totalOvertimeSpend: Double? = null,
  val costPerActiveEmployee: Double? = null,
  val overtimeCostRatioPct: Double? = null,
  val privacySuppressed: Boolean = false,
  val byDepartment: List<DeptCostSlice> = emptyList(),
  val spendTrend: List<SpendTrendSlice> = emptyList(),
)

data class ForecastPoint(
  val stepIndex: Int,
  val targetPeriodLabel: String,
  val predictedValue: Double,
  val lowerBound: Double,
  val upperBound: Double,
)

data class ForecastAssumption(
  val assumptionKey: String,
  val assumptionText: String,
  val isManualEntry: Boolean,
)

data class ForecastRunItem(
  val id: String,
  val metricCode: ForecastMetricCode,
  val horizonMonths: Int,
  val method: ForecastMethod,
  val historyPointsCount: Int,
  val hasSufficientData: Boolean,
  val backtestMae: Double?,
  val baselineMae: Double?,
  val limitations: String,
  val calculatedAt: String,
  val results: List<ForecastPoint> = emptyList(),
  val assumptions: List<ForecastAssumption> = emptyList(),
)

data class ForecastSection(
  val monthlyHistoryPoints: Int = 0,
  val minHistoryRequired: Int = 3,
  val hasSufficientHistory: Boolean = false,
  val runs: List<ForecastRunItem> = emptyList(),
)

data class ScenarioChangeItem(
  val changeType: String,
  val changeValue: Double,
  val note: String,
)

data class ScenarioItem(
  val id: String,
  val scenarioName: String,
  val planningPeriod: String,
  val departmentId: String?,
  val isSimulationOnly: Boolean = true,
  val baselineHeadcount: Int,
  val projectedHeadcount: Int,
  val baselineMonthlyCost: Double?,
  val projectedMonthlyCost: Double?,
  val currencyCode: String = "IDR",
  val createdAt: String,
  val changes: List<ScenarioChangeItem> = emptyList(),
)

data class RiskInsightItem(
  val id: String,
  val insightCode: String,
  val sourceModule: String,
  val severity: String,
  val title: String,
  val explanation: String,
  val metricKey: String,
  val metricValue: Double?,
  val thresholdValue: Double?,
  val unit: String,
  val periodStart: String,
  val periodEnd: String,
  val dataSource: String,
  val status: String,
  val actionStatus: InsightActionStatus,
  val assignedEmployeeId: String?,
  val assignedEmployeeName: String?,
  val actionPlan: String,
  val dueDate: String?,
  val followUpNote: String,
  val resolutionNote: String,
)

data class FilterOption(
  val id: String,
  val name: String,
)

data class IntelligenceFiltersMeta(
  val branches: List<FilterOption> = emptyList(),
  val departments: List<FilterOption> = emptyList(),
  val divisions: List<FilterOption> = emptyList(),
  val jobLevels: List<FilterOption> = emptyList(),
)

data class IntelligencePermissions(
  val canViewDashboard: Boolean = false,
  val canViewCompany: Boolean = false,
  val canViewCostAggregate: Boolean = false,
  val canRunForecast: Boolean = false,
  val canManageScenario: Boolean = false,
  val canManageDecision: Boolean = false,
  val canExport: Boolean = false,
  val canManageSettings: Boolean = false,
)

data class IntelligenceSettings(
  val smallGroupMinSize: Int = 5,
  val minForecastHistoryMonths: Int = 3,
  val attendanceRiskPctThreshold: Double = 90.0,
  val overtimeRiskHoursThreshold: Double = 40.0,
  val attritionRiskPctThreshold: Double = 5.0,
  val complianceRiskPctThreshold: Double = 80.0,
)

data class IntelligenceDashboardSnapshot(
  val periodStart: String = "",
  val periodEnd: String = "",
  val scopeLevel: String = "TEAM",
  val roleCode: String = "",
  val smallGroupMinSize: Int = 5,
  val minForecastHistoryMonths: Int = 3,
  val computedAt: String = "",
  val overview: OverviewSection = OverviewSection(),
  val movements: MovementSection = MovementSection(),
  val attendance: AttendanceSection = AttendanceSection(),
  val performance: PerformanceSection = PerformanceSection(),
  val talent: TalentSection = TalentSection(),
  val cost: CostSection = CostSection(),
  val forecasts: ForecastSection = ForecastSection(),
  val scenarios: List<ScenarioItem> = emptyList(),
  val insights: List<RiskInsightItem> = emptyList(),
  val filtersMeta: IntelligenceFiltersMeta = IntelligenceFiltersMeta(),
  val assigneeOptions: List<FilterOption> = emptyList(),
  val permissions: IntelligencePermissions = IntelligencePermissions(),
  val settings: IntelligenceSettings = IntelligenceSettings(),
)

sealed interface IntelligenceSyncState {
  data object Idle : IntelligenceSyncState
  data object Loading : IntelligenceSyncState
  data class Success(val message: String? = null) : IntelligenceSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : IntelligenceSyncState
}

data class IntelligenceExportArtifact(
  val fileName: String,
  val filePath: String,
  val format: IntelligenceExportFormat,
  val rowCount: Int,
  val fileSizeBytes: Long,
  val sha256Hex: String,
)

object IntelligenceRoleGuard {
  private val allowedHubRoles = setOf(
    NexRole.TENANT_OWNER,
    NexRole.TENANT_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.HR_ADMIN,
    NexRole.FINANCE,
    NexRole.PAYROLL_ADMIN,
    NexRole.DEPARTMENT_MANAGER,
    NexRole.BRANCH_MANAGER,
    NexRole.SUPERVISOR,
  )

  private val authorizedCostRoles = setOf(
    NexRole.TENANT_OWNER,
    NexRole.TENANT_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.FINANCE,
    NexRole.PAYROLL_ADMIN,
  )

  fun canAccessHub(role: NexRole): Boolean = role in allowedHubRoles

  fun canViewCostAggregate(role: NexRole): Boolean = role in authorizedCostRoles

  fun visibleTabsForRole(role: NexRole): List<IntelligenceTab> =
    if (canViewCostAggregate(role)) {
      IntelligenceTab.entries
    } else {
      IntelligenceTab.entries.filterNot { it == IntelligenceTab.BIAYA }
    }

  fun redactSnapshotForRole(
    role: NexRole,
    snapshot: IntelligenceDashboardSnapshot,
  ): IntelligenceDashboardSnapshot {
    if (!canAccessHub(role)) {
      return IntelligenceDashboardSnapshot(
        roleCode = role.name,
        permissions = IntelligencePermissions(),
        cost = CostSection(
          costAccessGranted = false,
          restrictedNotice = "Akses intelijen tenaga kerja hanya untuk manajemen, HR, Finance, dan Payroll.",
        ),
      )
    }
    if (canViewCostAggregate(role)) return snapshot
    return snapshot.copy(
      cost = CostSection(
        costAccessGranted = false,
        restrictedNotice = "Data biaya tenaga kerja agregat hanya tersedia untuk Finance, Payroll, HR Manager, atau Tenant Owner/Admin.",
      ),
      scenarios = snapshot.scenarios.map {
        it.copy(baselineMonthlyCost = null, projectedMonthlyCost = null)
      },
      permissions = snapshot.permissions.copy(canViewCostAggregate = false),
    )
  }
}
