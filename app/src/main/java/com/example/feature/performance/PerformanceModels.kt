package com.example.feature.performance

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext

/**
 * NEXHR PHASE 03G — EMPLOYEE PERFORMANCE & KPI MANAGEMENT DOMAIN MODELS
 *
 * Supabase PostgreSQL is the SINGLE source of truth.
 * Zero hardcoded KPI/Goal/Rating/PIP operational data.
 * API 24+ compatible (ISO YYYY-MM-DD strings & epoch millis; zero java.time.*).
 */

enum class KpiMeasurementMethod(val label: String) {
  HIGHER_IS_BETTER("Lebih Tinggi Lebih Baik"),
  LOWER_IS_BETTER("Lebih Rendah Lebih Baik"),
  TARGET_ACHIEVEMENT("Pencapaian Target Tepat"),
  BINARY("Biner (Tercapai / Tidak)"),
  MILESTONE("Milestone Bertahap"),
  CUSTOM_FORMULA("Formula Kustom Server"),
}

enum class GoalLevel(val label: String) {
  INDIVIDUAL("Individu"),
  TEAM("Tim"),
  DEPARTMENT("Departemen"),
  ORGANIZATIONAL("Perusahaan"),
}

enum class CycleOperation(val label: String) {
  CREATE("Buat Siklus"),
  ACTIVATE("Aktifkan"),
  CLOSE("Tutup Siklus"),
  REOPEN("Buka Kembali (Otorisasi)"),
  ASSIGN_PARTICIPANTS("Tetapkan Peserta"),
}

enum class PipOperation(val label: String) {
  CREATE("Buat PIP"),
  REVIEW("Tinjauan Berkala"),
  EXTEND("Perpanjang PIP"),
  COMPLETE("Selesaikan PIP"),
}

enum class FeedbackType(val label: String) {
  MANAGER("Atasan"),
  EMPLOYEE("Karyawan"),
  PEER("Rekan Kerja"),
}

enum class FeedbackCategory(val label: String) {
  PRAISE("Apresiasi"),
  COACHING("Coaching"),
  CONSTRUCTIVE("Masukan Konstruktif"),
  GOAL_CHECKIN("Check-in Goal"),
}

sealed interface PerformanceSyncState {
  data object Idle : PerformanceSyncState
  data object Loading : PerformanceSyncState
  data class Success(val message: String? = null) : PerformanceSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : PerformanceSyncState
}

@Immutable
data class PerformanceTenantSettings(
  val enforceKpiWeight100: Boolean = true,
  val scoringScaleMax: Double = 5.0,
  val peerFeedbackEnabled: Boolean = false,
  val requireSelfBeforeManager: Boolean = true,
)

@Immutable
data class PerformancePermissions(
  val canManageKpi: Boolean = false,
  val canManageCycle: Boolean = false,
  val canAssessTeam: Boolean = false,
  val canCalibrate: Boolean = false,
  val canApproveFinal: Boolean = false,
  val canManagePip: Boolean = false,
  val canViewPip: Boolean = false,
  val canViewAnalytics: Boolean = false,
  val canPeerFeedback: Boolean = false,
)

@Immutable
data class PerformanceCycle(
  val id: String,
  val cycleCode: String,
  val title: String,
  val cycleType: String,
  val periodStart: String,
  val periodEnd: String,
  val status: String,
  val scoringScaleMax: Double = 5.0,
  val reopenedCount: Int = 0,
  val reopenReason: String = "",
)

@Immutable
data class PerformanceKpiItem(
  val id: String,
  val kpiCode: String,
  val title: String,
  val category: String,
  val description: String,
  val measurementUnit: String,
  val measurementMethod: String,
  val formulaExpression: String,
  val weightPct: Double,
  val status: String,
  val cycleId: String? = null,
)

@Immutable
data class PerformanceKpiAssignment(
  val id: String,
  val kpiId: String,
  val kpiCode: String,
  val kpiTitle: String,
  val category: String,
  val measurementUnit: String,
  val measurementMethod: String,
  val weightPct: Double,
  val employeeId: String,
  val employeeName: String,
  val cycleId: String? = null,
  val targetValue: Double? = null,
  val latestActual: Double? = null,
  val latestScore: Double? = null,
  val latestWeightedScore: Double? = null,
  val rawAchievementPct: Double? = null,
)

@Immutable
data class PerformanceGoal(
  val id: String,
  val cycleId: String? = null,
  val goalLevel: String,
  val title: String,
  val specificDesc: String,
  val measurableMetric: String,
  val timeBoundDeadline: String,
  val weightPct: Double,
  val targetValue: Double,
  val currentValue: Double,
  val progressPct: Double,
  val ownerEmployeeId: String,
  val ownerName: String,
  val status: String,
)

@Immutable
data class PerformanceCompetency(
  val id: String,
  val competencyCode: String,
  val title: String,
  val category: String,
  val definition: String,
  val ratingScaleMax: Int = 5,
)

@Immutable
data class SelfAssessmentRecord(
  val id: String,
  val cycleId: String,
  val employeeId: String,
  val employeeName: String,
  val status: String,
  val kpiSummaryScore: Double,
  val goalAchievementPct: Double,
  val competencySelfAvg: Double,
  val comments: String,
  val submittedAt: String? = null,
)

@Immutable
data class ManagerAssessmentRecord(
  val id: String,
  val cycleId: String,
  val employeeId: String,
  val employeeName: String,
  val verifiedManagerEmployeeId: String,
  val status: String,
  val kpiScore: Double,
  val goalScore: Double,
  val competencyScore: Double,
  val overallScore: Double,
  val managerComments: String,
  val submittedAt: String? = null,
)

@Immutable
data class FinalRatingRecord(
  val id: String,
  val cycleId: String,
  val employeeId: String,
  val employeeName: String,
  val originalManagerScore: Double,
  val finalScore: Double,
  val finalRatingBand: String,
  val approvalStatus: String,
  val approvedAt: String? = null,
)

@Immutable
data class PipRecord(
  val id: String,
  val employeeId: String,
  val employeeName: String,
  val reason: String,
  val startDate: String,
  val endDate: String,
  val status: String,
  val extensionCount: Int = 0,
  val autoTerminationBlocked: Boolean = true,
)

@Immutable
data class FeedbackRecord(
  val id: String,
  val recipientEmployeeId: String,
  val recipientName: String,
  val feedbackType: String,
  val category: String,
  val message: String,
  val createdAt: String,
  val acknowledged: Boolean,
)

@Immutable
data class TeamEmployeeOption(
  val id: String,
  val fullName: String,
  val departmentId: String? = null,
  val branchId: String? = null,
)

@Immutable
data class PerformanceAuditEntry(
  val id: String,
  val entityType: String,
  val actionType: String,
  val reason: String,
  val createdAt: String,
)

@Immutable
data class PerformanceAnalyticsSummary(
  val totalKpis: Int = 0,
  val totalGoals: Int = 0,
  val completedGoals: Int = 0,
  val selfSubmittedCount: Int = 0,
  val managerSubmittedCount: Int = 0,
  val activePipCount: Int = 0,
  val avgFinalScore: Double? = null,
)

@Immutable
data class PerformanceHubSnapshot(
  val syncedAt: String = "",
  val activeCycleId: String? = null,
  val settings: PerformanceTenantSettings = PerformanceTenantSettings(),
  val permissions: PerformancePermissions = PerformancePermissions(),
  val cycles: List<PerformanceCycle> = emptyList(),
  val kpis: List<PerformanceKpiItem> = emptyList(),
  val kpiAssignments: List<PerformanceKpiAssignment> = emptyList(),
  val goals: List<PerformanceGoal> = emptyList(),
  val competencies: List<PerformanceCompetency> = emptyList(),
  val selfAssessments: List<SelfAssessmentRecord> = emptyList(),
  val managerAssessments: List<ManagerAssessmentRecord> = emptyList(),
  val finalRatings: List<FinalRatingRecord> = emptyList(),
  val pips: List<PipRecord> = emptyList(),
  val feedbacks: List<FeedbackRecord> = emptyList(),
  val teamEmployees: List<TeamEmployeeOption> = emptyList(),
  val auditLogs: List<PerformanceAuditEntry> = emptyList(),
  val analytics: PerformanceAnalyticsSummary = PerformanceAnalyticsSummary(),
)

object PerformanceRoleGuard {
  fun canOpenHub(actor: AttendanceActorContext): Boolean =
    actor.tenantId.isNotBlank() && actor.role != NexRole.PLATFORM_SUPER_ADMIN

  fun canManageKpis(actor: AttendanceActorContext, perms: PerformancePermissions): Boolean =
    perms.canManageKpi || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
    )

  fun canManageCycles(actor: AttendanceActorContext, perms: PerformancePermissions): Boolean =
    perms.canManageCycle || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canAssessTeam(actor: AttendanceActorContext, perms: PerformancePermissions): Boolean =
    perms.canAssessTeam || actor.role in setOf(
      NexRole.SUPERVISOR,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canCalibrateOrApprove(actor: AttendanceActorContext, perms: PerformancePermissions): Boolean =
    perms.canCalibrate || perms.canApproveFinal || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canManagePip(actor: AttendanceActorContext, perms: PerformancePermissions): Boolean =
    perms.canManagePip || actor.role in setOf(
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )
}
