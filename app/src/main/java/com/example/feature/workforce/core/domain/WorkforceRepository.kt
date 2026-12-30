package com.example.feature.workforce.core.domain

data class WorkforceBundle(
  val headcount: HeadcountMetrics?,
  val turnover: TurnoverMetrics?,
  val attendance: AttendanceIntelligenceMetrics?,
  val overtime: OvertimeIntelligenceMetrics?,
  val capacities: List<WorkforceCapacityPlan>,
  val headcountForecast: WorkforceForecastResult?,
  val shortHistoryForecast: WorkforceForecastResult?, // Demonstrates honest insufficient-data handling
  val scenarios: List<WorkforceScenarioResult>,
  val laborCost: LaborCostSnapshot?,
  val skillGaps: List<SkillGapSummary>,
  val recommendations: List<WorkforceRecommendation>,
  val auditHistory: List<WorkforceAuditRecord>,
)

interface WorkforceRepository {
  suspend fun loadWorkforceIntelligence(
    context: WorkforceContext,
    granularity: ReportingGranularity = ReportingGranularity.MONTHLY,
    horizon: ForecastHorizon = ForecastHorizon.SIX_MONTHS,
    forecastMethod: ForecastMethod = ForecastMethod.WEIGHTED_MOVING_AVERAGE,
  ): Result<WorkforceBundle>

  suspend fun saveScenario(
    context: WorkforceContext,
    input: WorkforceScenarioInput,
  ): Result<WorkforceScenarioResult>

  suspend fun requestExportAnalytics(
    context: WorkforceContext,
    format: String,
  ): Result<String>
}
