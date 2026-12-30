package com.example.feature.workforce.core.domain

import java.math.BigDecimal

enum class DataNature(val label: String) {
  HISTORICAL_FACT("Fakta Historis"),
  CURRENT_MEASUREMENT("Pengukuran Aktual"),
  STATISTICAL_ESTIMATE("Estimasi Statistik"),
  FORECAST("Proyeksi"),
  RECOMMENDATION("Rekomendasi Penasihat"),
}

enum class ReportingGranularity(val label: String) {
  MONTHLY("Bulanan"),
  QUARTERLY("Kuartalan"),
  ANNUAL("Tahunan"),
  CUSTOM("Rentang Kustom"),
}

enum class ForecastHorizon(val months: Int, val label: String) {
  THREE_MONTHS(3, "3 Bulan"),
  SIX_MONTHS(6, "6 Bulan"),
  TWELVE_MONTHS(12, "12 Bulan"),
}

enum class ForecastMethod(val label: String) {
  MOVING_AVERAGE("Rata-rata Bergerak (MA-3)"),
  WEIGHTED_MOVING_AVERAGE("Rata-rata Bergerak Tertimbang (WMA-3)"),
  LINEAR_TREND("Tren Linear Sederhana"),
}

enum class SkillVerificationType(val label: String) {
  SELF_ASSESSED("Penilaian Mandiri"),
  MANAGER_ASSESSED("Penilaian Atasan"),
  VERIFIED_CERT("Sertifikasi Terverifikasi"),
  TRAINING_COMPLETED("Pelatihan Selesai"),
  UNVERIFIED("Belum Diverifikasi"),
}

enum class RecommendationPriority(val label: String) {
  HIGH("Tinggi"),
  MEDIUM("Sedang"),
  LOW("Rendah"),
}

data class MetricDefinition(
  val id: String,
  val displayName: String,
  val businessDefinition: String,
  val formula: String,
  val dataSource: String,
  val aggregationMethod: String,
  val reportingPeriod: String,
  val applicablePopulation: String,
  val inclusionExclusion: String,
  val accessPermission: String,
  val freshnessLabel: String,
  val limitations: String,
)

data class EmploymentRecordSnapshot(
  val tenantId: String,
  val employeeId: String,
  val departmentId: String,
  val departmentName: String,
  val branchId: String,
  val branchName: String,
  val employmentType: String, // PKWTT, PKWT, Intern
  val positionTitle: String,
  val fteFraction: BigDecimal, // e.g., 1.0 full-time, 0.5 part-time
  val status: String, // ACTIVE, ON_LEAVE, RESIGNED, TERMINATED
  val isVoluntarySeparation: Boolean? = null,
  val separationReason: String? = null,
  val hireDateIso: String,
  val separationDateIso: String? = null,
  val effectiveDateIso: String,
  val tenureMonths: Int,
  val hasInternalTransfer: Boolean = false,
)

data class AttendanceEventRecord(
  val tenantId: String,
  val employeeId: String,
  val departmentId: String,
  val branchId: String,
  val dateIso: String,
  val status: String, // PRESENT, LATE, APPROVED_LEAVE, UNPLANNED_ABSENCE, MISSING_SYNC, HOLIDAY
  val isOvernightShift: Boolean = false,
  val wasCorrected: Boolean = false,
  val isScheduledDay: Boolean = true,
)

data class OvertimeRecordEntry(
  val tenantId: String,
  val employeeId: String,
  val departmentId: String,
  val departmentName: String,
  val branchId: String,
  val branchName: String,
  val jobCategory: String,
  val hours: BigDecimal,
  val isApproved: Boolean,
  val estimatedCostIdr: BigDecimal,
)

data class HeadcountMetrics(
  val periodLabel: String,
  val activeHeadcount: Int,
  val averageHeadcount: BigDecimal,
  val fteCount: BigDecimal,
  val newHires: Int,
  val resignedCount: Int,
  val terminatedCount: Int,
  val onLeaveCount: Int,
  val approvedHeadcount: Int,
  val vacancyCount: Int,
  val unfilledPositions: Int,
  val avgVacancyAgingDays: Int,
  val growthRatePercent: BigDecimal?,
  val internalMovements: Int,
  val byDepartment: Map<String, Int>,
  val byBranch: Map<String, Int>,
  val byEmploymentType: Map<String, Int>,
  val byPosition: Map<String, Int>,
  val nature: DataNature = DataNature.CURRENT_MEASUREMENT,
  val updatedAtIso: String = "2026-12-27T08:00:00Z",
)

data class BreakdownTurnover(
  val groupName: String,
  val separations: Int?,
  val averageHeadcount: Int,
  val turnoverRatePercent: BigDecimal?,
  val isSuppressedForPrivacy: Boolean,
)

data class TurnoverMetrics(
  val periodLabel: String,
  val numeratorSeparations: Int,
  val denominatorAverageHeadcount: BigDecimal,
  val overallTurnoverRatePercent: BigDecimal?,
  val voluntaryTurnoverRatePercent: BigDecimal?,
  val involuntaryTurnoverRatePercent: BigDecimal?,
  val retentionRatePercent: BigDecimal?,
  val newHireRetention90dPercent: BigDecimal?,
  val resignationCount: Int,
  val byDepartment: List<BreakdownTurnover>,
  val byBranch: List<BreakdownTurnover>,
  val tenureDistribution: Map<String, Int>,
  val separationReasons: Map<String, Int>,
  val methodologyNote: String,
  val limitationsNote: String,
  val nature: DataNature = DataNature.HISTORICAL_FACT,
)

data class AttendanceIntelligenceMetrics(
  val periodLabel: String,
  val totalScheduledEvents: Int,
  val presentCount: Int,
  val lateCount: Int,
  val approvedLeaveCount: Int,
  val unplannedAbsenceCount: Int,
  val missingDataSyncCount: Int, // STRICTLY separate from absence!
  val overnightShiftsCount: Int,
  val publicHolidayCount: Int,
  val correctionsCount: Int,
  val attendanceRatePercent: BigDecimal?,
  val lateArrivalRatePercent: BigDecimal?,
  val leaveUtilizationPercent: BigDecimal?,
  val scheduleAdherencePercent: BigDecimal?,
  val shiftCoveragePercent: BigDecimal?,
  val byDepartmentRate: Map<String, BigDecimal>,
  val byBranchRate: Map<String, BigDecimal>,
  val note: String,
)

data class OvertimeIntelligenceMetrics(
  val periodLabel: String,
  val totalApprovedHours: BigDecimal,
  val totalUnapprovedHours: BigDecimal,
  val approvedRatioPercent: BigDecimal?,
  val frequencyPerEmployee: BigDecimal?,
  val overtimeConcentrationTopPercent: BigDecimal?,
  val authorizedCostIdr: BigDecimal?, // NULL if caller lacks LABOR_COST_VIEW_AGGREGATE
  val byDepartmentHours: Map<String, BigDecimal>,
  val byBranchHours: Map<String, BigDecimal>,
  val byJobCategoryHours: Map<String, BigDecimal>,
  val investigationSignals: List<String>, // Investigation cues ONLY, never misconduct proof
)

data class WorkforceCapacityPlan(
  val unitId: String,
  val unitName: String,
  val branchName: String,
  val periodLabel: String,
  val currentFte: BigDecimal,
  val requiredFte: BigDecimal,
  val plannedFte: BigDecimal,
  val capacityGapFte: BigDecimal, // current - required (negative = shortage)
  val shiftCoveragePercent: BigDecimal,
  val workloadAssumptionNote: String,
  val isManualAssumption: Boolean,
  val expectedDemandNote: String,
)

data class HistoricalMetricPoint(
  val periodLabel: String,
  val value: BigDecimal,
)

data class ForecastSeriesPoint(
  val step: Int,
  val periodLabel: String,
  val predictedValue: BigDecimal,
  val lowerBound: BigDecimal,
  val upperBound: BigDecimal,
)

data class WorkforceForecastResult(
  val metricCode: String,
  val metricLabel: String,
  val horizon: ForecastHorizon,
  val historicalPeriodLabel: String,
  val method: ForecastMethod,
  val inputVariables: List<String>,
  val assumptions: List<String>,
  val hasSufficientData: Boolean,
  val statusMessage: String,
  val points: List<ForecastSeriesPoint>,
  val backtestMae: BigDecimal?,
  val backtestBaselineMae: BigDecimal?,
  val beatsNaiveBaseline: Boolean?,
  val limitations: String,
  val calculatedAtIso: String,
  val nature: DataNature = DataNature.FORECAST,
)

data class WorkforceScenarioInput(
  val scenarioName: String,
  val planningPeriod: String,
  val additionalHires: Int = 0,
  val vacanciesFilled: Int = 0,
  val newBranchCount: Int = 0,
  val overtimeReductionPercent: BigDecimal = BigDecimal.ZERO,
  val salaryAssumptionChangePercent: BigDecimal = BigDecimal.ZERO,
  val operationalDemandChangePercent: BigDecimal = BigDecimal.ZERO,
)

data class WorkforceScenarioResult(
  val scenarioId: String,
  val tenantId: String = "tenant-nex-demo",
  val scenarioName: String,
  val planningPeriod: String,
  val ownerName: String,
  val createdAtIso: String,
  val isSimulationOnly: Boolean = true,
  val statusLabel: String = "SIMULASI — BUKAN RENCANA RESMI",
  val baselineHeadcount: Int,
  val projectedHeadcount: Int,
  val headcountDelta: Int,
  val baselineMonthlyCostIdr: BigDecimal?,
  val projectedMonthlyCostIdr: BigDecimal?,
  val costDeltaIdr: BigDecimal?,
  val baselineOvertimeHours: BigDecimal,
  val projectedOvertimeHours: BigDecimal,
  val assumptions: List<String>,
  val expectedOutcomeNote: String,
)

data class LaborCostSnapshot(
  val periodLabel: String,
  val snapshotRef: String,
  val isActualFinalized: Boolean,
  val grossPayrollCostIdr: BigDecimal,
  val employerBpjsCostIdr: BigDecimal,
  val overtimeCostIdr: BigDecimal,
  val allowancesCostIdr: BigDecimal,
  val incentivesBonusesCostIdr: BigDecimal,
  val thrPlannedCostIdr: BigDecimal,
  val recruitmentAssumptionCostIdr: BigDecimal,
  val totalEmployerCostIdr: BigDecimal,
  val costPerFteIdr: BigDecimal?,
  val budgetAmountIdr: BigDecimal?,
  val varianceVsBudgetIdr: BigDecimal?,
  val byDepartmentCostIdr: Map<String, BigDecimal>,
  val byBranchCostIdr: Map<String, BigDecimal>,
  val nature: DataNature,
)

data class EmployeeSkillRecord(
  val employeeId: String,
  val departmentId: String,
  val skillCode: String,
  val skillName: String,
  val category: String,
  val proficiencyLevel: Int, // 1..5
  val verificationType: SkillVerificationType,
  val certExpiresIso: String? = null,
  val isExpiringWithin90Days: Boolean = false,
)

data class RoleSkillRequirement(
  val departmentId: String,
  val skillCode: String,
  val skillName: String,
  val category: String,
  val requiredLevel: Int, // 1..5
  val requiredHeadcount: Int,
)

data class SkillGapSummary(
  val skillCode: String,
  val skillName: String,
  val category: String,
  val requiredLevel: Int,
  val requiredHeadcount: Int,
  val recordedMeetingCount: Int,
  val verifiedCertCount: Int,
  val selfAssessedCount: Int,
  val managerAssessedCount: Int,
  val gapHeadcount: Int,
  val expiringCertificationsCount: Int,
)

data class WorkforceRecommendation(
  val id: String,
  val title: String,
  val evidence: String,
  val metricRefs: List<String>,
  val reportingPeriod: String,
  val assumptions: String,
  val explanation: String,
  val suggestedAction: String,
  val responsibleRole: String,
  val priority: RecommendationPriority,
  val confidenceAndLimitations: String,
  val requiresHumanApproval: Boolean = true,
  val nature: DataNature = DataNature.RECOMMENDATION,
)

data class WorkforceAuditRecord(
  val id: String,
  val tenantId: String,
  val timestampIso: String,
  val actorName: String,
  val roleLabel: String,
  val action: String,
  val targetRef: String,
  val detail: String,
)
