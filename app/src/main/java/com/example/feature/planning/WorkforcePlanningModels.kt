package com.example.feature.planning

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext

/**
 * NEXHR PHASE 03E — WORKFORCE PLANNING & OPTIMIZATION DOMAIN MODELS
 *
 * Strictly Supabase-first: zero hardcoded headcounts, metrics, or forecast values.
 * API 24+ compatible (ISO YYYY-MM-DD strings & epoch millis; zero java.time.*).
 */

enum class WorkforcePlanStatus(val label: String) {
  DRAFT("Draf"),
  SUBMITTED("Diajukan"),
  UNDER_REVIEW("Ditinjau"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  PUBLISHED("Dipublikasikan"),
  ARCHIVED("Diarsipkan"),
}

enum class GapClassification(val label: String) {
  CRITICAL_SHORTAGE("Kekurangan Kritis"),
  WORKFORCE_SHORTAGE("Kekurangan"),
  BALANCED("Seimbang"),
  WORKFORCE_SURPLUS("Surplus"),
  CRITICAL_SURPLUS("Surplus Kritis"),
}

enum class PlanningRiskLevel(val label: String) {
  LOW("Rendah"),
  MEDIUM("Sedang"),
  HIGH("Tinggi"),
  CRITICAL("Kritis"),
}

enum class WorkforceScenarioType(val label: String) {
  EXISTING("Kondisi Saat Ini"),
  SHORTAGE("Kekurangan Tenaga Kerja"),
  EXPANSION("Ekspansi"),
  REDUCTION("Pengurangan"),
  NEW_BRANCH("Cabang Baru"),
  NEW_DEPARTMENT("Departemen Baru"),
  INCREASED_WORKLOAD("Peningkatan Beban Kerja"),
  SEASONAL("Musiman"),
}

enum class OptimizationRecommendationType(val label: String) {
  REDISTRIBUTE_DEPT("Redistribusi Departemen"),
  REDISTRIBUTE_BRANCH("Redistribusi Cabang"),
  SKILL_MATCH_PLACEMENT("Penempatan Kompetensi"),
  SHIFT_UNDERSTAFFED("Shift Kekurangan Staf"),
  SCHEDULE_CONFLICT_RISK("Risiko Konflik Jadwal"),
  CAPACITY_IMBALANCE("Ketidakseimbangan Kapasitas"),
  RECRUITMENT_NEEDED("Kebutuhan Rekrutmen"),
  UPSKILL_NEEDED("Pengembangan Kompetensi"),
}

enum class ForecastStatus(val label: String) {
  COMPUTED("Dihitung"),
  INSUFFICIENT_DATA("Data Tidak Cukup"),
}

sealed interface PlanningSyncState {
  data object Idle : PlanningSyncState
  data object Loading : PlanningSyncState
  data class Success(val message: String? = null) : PlanningSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : PlanningSyncState
}

@Immutable
data class WorkforcePlanningPolicy(
  val criticalShortagePct: Double = -20.0,
  val shortagePct: Double = -5.0,
  val surplusPct: Double = 10.0,
  val criticalSurplusPct: Double = 25.0,
  val defaultHoursPerFte: Double = 160.0,
  val maxWeeklyHours: Double = 40.0,
  val minRestHours: Double = 11.0,
  val minForecastHistoryMonths: Int = 6,
)

@Immutable
data class WorkforceDemandRequirementInput(
  val roleLabel: String,
  val requiredHeadcount: Int,
  val requiredHours: Double = 0.0,
  val priority: String = "MEDIUM",
  val workloadBasis: String = "",
)

@Immutable
data class WorkforceDemandPlan(
  val id: String,
  val tenantId: String,
  val planCode: String,
  val title: String,
  val description: String = "",
  val sourceBasis: String = "",
  val branchId: String? = null,
  val departmentId: String? = null,
  val periodStart: String,
  val periodEnd: String,
  val status: WorkforcePlanStatus = WorkforcePlanStatus.DRAFT,
  val version: Int = 1,
  val rejectionReason: String = "",
  val updatedAt: String = "",
)

@Immutable
data class WorkforceCapacitySnapshot(
  val id: String,
  val periodStart: String,
  val periodEnd: String,
  val totalHeadcount: Int = 0,
  val availableHeadcount: Int = 0,
  val assignedHeadcount: Int = 0,
  val unavailableHeadcount: Int = 0,
  val onApprovedLeaveHeadcount: Int = 0,
  val holidayDaysCount: Int = 0,
  val workingDaysCount: Int = 0,
  val availableHours: Double = 0.0,
  val assignedHours: Double = 0.0,
  val fteAvailable: Double = 0.0,
  val utilizationPct: Double = 0.0,
  val computedAt: String = "",
)

@Immutable
data class WorkforceGapAnalysis(
  val id: String,
  val planId: String? = null,
  val capacitySnapshotId: String,
  val periodStart: String,
  val periodEnd: String,
  val requiredHeadcount: Int = 0,
  val availableHeadcount: Int = 0,
  val assignedHeadcount: Int = 0,
  val headcountGap: Int = 0,
  val requiredHours: Double = 0.0,
  val availableHours: Double = 0.0,
  val hoursGap: Double = 0.0,
  val gapPct: Double = 0.0,
  val utilizationPct: Double = 0.0,
  val classification: GapClassification = GapClassification.BALANCED,
  val riskLevel: PlanningRiskLevel = PlanningRiskLevel.LOW,
  val recommendedAction: String = "",
  val computedAt: String = "",
)

@Immutable
data class WorkforceOptimizationRun(
  val id: String,
  val planId: String? = null,
  val gapAnalysisId: String? = null,
  val objectiveFunction: String = "",
  val scoringMethod: String = "",
  val autoApplyBlocked: Boolean = true,
  val recommendationCount: Int = 0,
  val status: String = "COMPLETED",
  val createdAt: String = "",
)

@Immutable
data class WorkforceOptimizationRecommendation(
  val id: String,
  val runId: String,
  val recommendationType: OptimizationRecommendationType = OptimizationRecommendationType.CAPACITY_IMBALANCE,
  val impactHeadcount: Int = 0,
  val score: Double = 0.0,
  val rationale: String = "",
  val requiresApproval: Boolean = true,
  val reviewStatus: String = "PROPOSED",
)

@Immutable
data class WorkforcePlanningScenario(
  val id: String,
  val scenarioCode: String,
  val name: String,
  val scenarioType: WorkforceScenarioType = WorkforceScenarioType.EXISTING,
  val isScenarioOnly: Boolean = true,
  val periodStart: String,
  val periodEnd: String,
  val baselineHeadcount: Int = 0,
  val projectedRequiredHeadcount: Int = 0,
  val projectedAvailableHeadcount: Int = 0,
  val projectedGap: Int = 0,
  val additionalHireEstimate: Int = 0,
  val status: String = "DRAFT",
  val notes: String = "",
)

@Immutable
data class WorkforceForecast(
  val id: String,
  val horizonMonths: Int = 3,
  val method: String = "INSUFFICIENT_HISTORY",
  val historyPointsCount: Int = 0,
  val dataCompletenessPct: Double = 0.0,
  val status: ForecastStatus = ForecastStatus.INSUFFICIENT_DATA,
  val predictedHeadcount: Double? = null,
  val confidenceLevel: String = "NONE",
  val missingDataNote: String = "",
  val createdAt: String = "",
)

@Immutable
data class WorkforcePlanApproval(
  val id: String,
  val entityType: String,
  val entityId: String,
  val decision: String,
  val reason: String = "",
  val decidedAt: String = "",
)

@Immutable
data class WorkforcePlanningEvent(
  val id: String,
  val eventType: String,
  val entityType: String,
  val recordedAt: String = "",
)

@Immutable
data class WorkforcePlanningBootstrapSnapshot(
  val syncedAtIso: String = "",
  val canManage: Boolean = false,
  val canApprove: Boolean = false,
  val canPublish: Boolean = false,
  val policy: WorkforcePlanningPolicy? = null,
  val demandPlans: List<WorkforceDemandPlan> = emptyList(),
  val capacitySnapshots: List<WorkforceCapacitySnapshot> = emptyList(),
  val gapAnalyses: List<WorkforceGapAnalysis> = emptyList(),
  val optimizationRuns: List<WorkforceOptimizationRun> = emptyList(),
  val recommendations: List<WorkforceOptimizationRecommendation> = emptyList(),
  val scenarios: List<WorkforcePlanningScenario> = emptyList(),
  val forecasts: List<WorkforceForecast> = emptyList(),
  val approvals: List<WorkforcePlanApproval> = emptyList(),
  val events: List<WorkforcePlanningEvent> = emptyList(),
)

/**
 * UI visibility hint only. Authoritative authorization is ALWAYS enforced on Supabase PostgreSQL.
 */
object WorkforcePlanningRoleGuard {
  private val allowedRoles = setOf(
    NexRole.SUPERVISOR,
    NexRole.DEPARTMENT_MANAGER,
    NexRole.BRANCH_MANAGER,
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_ADMIN,
    NexRole.TENANT_OWNER,
  )

  private val manageRoles = setOf(
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_ADMIN,
    NexRole.TENANT_OWNER,
  )

  fun canAccessModule(actor: AttendanceActorContext): Boolean = actor.role in allowedRoles
  fun canManagePlans(actor: AttendanceActorContext): Boolean =
    actor.role in manageRoles || actor.role == NexRole.DEPARTMENT_MANAGER || actor.role == NexRole.BRANCH_MANAGER
  fun canApprovePlans(actor: AttendanceActorContext): Boolean = actor.role in manageRoles
  fun canPublishPlans(actor: AttendanceActorContext): Boolean = actor.role in manageRoles
}
