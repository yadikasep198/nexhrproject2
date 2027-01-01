package com.example.feature.career

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext

/**
 * NEXHR PHASE 03I — CAREER DEVELOPMENT & SUCCESSION PLANNING DOMAIN MODELS
 *
 * Production invariants:
 * - Supabase PostgreSQL is the SINGLE source of truth.
 * - Zero hardcoded career paths, readiness evaluations, talent pools, or successors.
 * - Confidential gating: Talent Pool & Succession plans are NEVER exposed to general employees.
 * - Promotion readiness & succession nominations are strictly advisory (no auto job/payroll mutation).
 */

enum class CareerPathCategory(val label: String) {
  VERTICAL("Vertikal"),
  HORIZONTAL("Horizontal"),
  SPECIALIST("Spesialis / IC"),
  MANAGERIAL("Manajerial"),
  LEADERSHIP("Kepemimpinan"),
  CROSS_FUNCTIONAL("Lintas Fungsi"),
}

enum class CareerRequirementType(val label: String) {
  COMPETENCY("Kompetensi"),
  TENURE("Masa Kerja"),
  PERFORMANCE("Kinerja (03G)"),
  TRAINING("Pelatihan (03H)"),
  CERTIFICATION("Sertifikasi (03H)"),
  EXPERIENCE("Pengalaman Proyek"),
  ASSESSMENT("Asesmen"),
  CUSTOM("Kustom Tenant"),
}

enum class ReadinessBand(val label: String) {
  READY_NOW("Siap Sekarang (Ready Now)"),
  READY_WITHIN_1_YEAR("Siap <= 1 Tahun"),
  READY_WITHIN_2_YEARS("Siap <= 2 Tahun"),
  DEVELOPMENT_REQUIRED("Perlu Pengembangan"),
  NOT_CURRENTLY_READY("Belum Siap Saat Ini"),
}

enum class MobilityType(val label: String) {
  DEPARTMENT_TRANSFER("Transfer Departemen"),
  POSITION_TRANSFER("Pindah Posisi"),
  CROSS_FUNCTIONAL("Rotasi Lintas Fungsi"),
  STRETCH_ROLE("Penugasan Khusus"),
  PROMOTION_OPENING("Pembukaan Promosi"),
}

enum class TalentPoolCategory(val label: String) {
  EMERGING_TALENT("Emerging Talent"),
  HIGH_POTENTIAL("High Potential (HiPo)"),
  LEADERSHIP_PIPELINE("Leadership Pipeline"),
  SPECIALIST_PIPELINE("Specialist Pipeline"),
  CRITICAL_SKILL_PIPELINE("Critical Skill Pipeline"),
}

enum class SuccessionActionType(val label: String) {
  TRAINING("Pelatihan (L&D 03H)"),
  CERTIFICATION("Sertifikasi (L&D 03H)"),
  MENTORING("Mentoring"),
  COACHING("Coaching"),
  PROJECT_ASSIGNMENT("Proyek Strategis"),
  JOB_ROTATION("Rotasi Jabatan"),
  COMPETENCY_DEVELOPMENT("Pengembangan Kompetensi"),
}

sealed interface CareerSyncState {
  data object Idle : CareerSyncState
  data object Loading : CareerSyncState
  data class Success(val message: String? = null) : CareerSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : CareerSyncState
}

@Immutable
data class CareerTenantSettings(
  val allowEmployeeCareerGoal: Boolean = true,
  val allowInternalMobilityApply: Boolean = true,
  val allowSelfApproval: Boolean = false,
  val requireHrApprovalForProgression: Boolean = true,
  val requireHrApprovalForTalentPool: Boolean = true,
  val maxConcurrentSuccessionNominations: Int = 2,
  val readinessFormulaVersion: String = "career-readiness-v1",
)

@Immutable
data class CareerPermissions(
  val canViewTeam: Boolean = false,
  val canManagePath: Boolean = false,
  val canApproveProgression: Boolean = false,
  val canManageMobility: Boolean = false,
  val canViewTalent: Boolean = false,
  val canManageTalent: Boolean = false,
  val canManageCritical: Boolean = false,
  val canViewSuccession: Boolean = false,
  val canManageSuccession: Boolean = false,
  val canViewAnalytics: Boolean = false,
)

@Immutable
data class CareerPathItem(
  val id: String,
  val pathCode: String,
  val title: String,
  val category: String = "SPECIALIST",
  val description: String = "",
  val currentVersion: Int = 1,
  val status: String = "DRAFT",
  val stagesCount: Int = 0,
)

@Immutable
data class CareerProgressionItem(
  val id: String,
  val employeeId: String,
  val employeeName: String,
  val careerPathId: String? = null,
  val pathTitle: String = "-",
  val targetPositionTitle: String = "-",
  val careerGoal: String = "",
  val progressPct: Double = 0.0,
  val status: String = "ACTIVE",
)

@Immutable
data class PromotionReadinessItem(
  val id: String,
  val employeeId: String,
  val employeeName: String,
  val targetPositionTitle: String = "-",
  val readinessScore: Double = 0.0,
  val readinessBand: String = "DEVELOPMENT_REQUIRED",
  val isEligible: Boolean = false,
  val perf03gVerified: Boolean = false,
  val lnd03hVerified: Boolean = false,
  val dependencyNotice: String = "",
  val status: String = "SUBMITTED",
  val managerRecommendation: String = "",
)

@Immutable
data class MobilityOpportunityItem(
  val id: String,
  val opportunityCode: String,
  val title: String,
  val mobilityType: String = "DEPARTMENT_TRANSFER",
  val departmentId: String? = null,
  val departmentName: String = "-",
  val positionId: String? = null,
  val positionTitle: String = "-",
  val minTenureMonths: Int = 6,
  val status: String = "OPEN",
  val description: String = "",
  val requirementsSummary: String = "",
  val closingDate: String = "",
)

@Immutable
data class MobilityApplicationItem(
  val id: String,
  val opportunityId: String? = null,
  val opportunityTitle: String = "-",
  val employeeId: String,
  val employeeName: String,
  val isEligible: Boolean = true,
  val eligibilityNote: String = "",
  val status: String = "SUBMITTED",
  val coverNote: String = "",
  val hasConflictOfInterest: Boolean = false,
  val latestScreeningScore: Double? = null,
  val latestAssessorNotes: String = "",
  val conflictVerifiedClear: Boolean = true,
  val canReview: Boolean = false,
)

@Immutable
data class MobilityPreferenceItem(
  val id: String = "",
  val employeeId: String = "",
  val employeeName: String = "-",
  val preferredDepartmentId: String? = null,
  val preferredDepartmentName: String = "-",
  val preferredDivisionId: String? = null,
  val preferredBranchId: String? = null,
  val preferredPositionId: String? = null,
  val preferredPositionTitle: String = "-",
  val preferredTrack: String = "SPECIALIST",
  val isOpenToMobility: Boolean = true,
  val careerNotes: String = "",
  val updatedAt: String = "",
)

@Immutable
data class TalentPoolItem(
  val id: String,
  val poolCode: String,
  val title: String,
  val category: String = "HIGH_POTENTIAL",
  val description: String = "",
  val isActive: Boolean = true,
)

@Immutable
data class TalentPoolMemberItem(
  val id: String,
  val talentPoolId: String,
  val poolTitle: String,
  val poolCategory: String,
  val employeeId: String,
  val employeeName: String,
  val potentialLabel: String = "PENDING_ASSESSMENT",
  val status: String = "NOMINATED",
  val nominationReason: String = "",
)

@Immutable
data class CriticalPositionItem(
  val id: String,
  val positionId: String,
  val positionTitle: String,
  val departmentName: String = "-",
  val criticalityScore: Double = 0.0,
  val criticalityTier: String = "STANDARD",
  val vacancyRiskScore: Double = 0.0,
  val status: String = "PENDING_APPROVAL",
  val rationale: String = "",
)

@Immutable
data class SuccessionPlanItem(
  val id: String,
  val planCode: String,
  val title: String,
  val horizonLabel: String = "2026-2028",
  val status: String = "IN_REVIEW",
)

@Immutable
data class SuccessionCandidateItem(
  val id: String,
  val planPositionId: String,
  val planId: String,
  val positionId: String,
  val positionTitle: String,
  val candidateEmployeeId: String,
  val candidateName: String,
  val readinessLevelCode: String = "DEVELOPMENT_REQUIRED",
  val readinessScore: Double = 0.0,
  val multiPositionConflictCount: Int = 0,
  val conflictWarning: String = "",
  val nominationStatus: String = "NOMINATED",
)

@Immutable
data class SuccessionDevActionItem(
  val id: String,
  val candidateId: String,
  val actionType: String = "COMPETENCY_DEVELOPMENT",
  val title: String,
  val lndIntegrationStatus: String = "DEPENDENCY_UNAVAILABLE",
  val completionPct: Double = 0.0,
  val status: String = "PLANNED",
)

@Immutable
data class CareerPositionRef(
  val id: String,
  val title: String,
)

@Immutable
data class CareerEmployeeRef(
  val id: String,
  val fullName: String,
)

@Immutable
data class CareerAuditLogEntry(
  val id: String,
  val entityType: String,
  val actionType: String,
  val reason: String,
  val createdAt: String = "",
)

@Immutable
data class CareerOrgRef(
  val id: String,
  val name: String,
)

@Immutable
data class CareerAnalyticsFilter(
  val departmentId: String? = null,
  val divisionId: String? = null,
  val branchId: String? = null,
  val positionId: String? = null,
  val periodLabel: String? = null,
) {
  val isActive: Boolean
    get() = !departmentId.isNullOrBlank() || !divisionId.isNullOrBlank() ||
      !branchId.isNullOrBlank() || !positionId.isNullOrBlank() || !periodLabel.isNullOrBlank()
}

@Immutable
data class CareerAnalyticsSummary(
  val dataKind: String = "ACTUAL_LIVE",
  val activeCareerPaths: Int = 0,
  val activeProgressions: Int = 0,
  val openOpportunities: Int = 0,
  val criticalPositionsTotal: Int = 0,
  val criticalPositionsCovered: Int = 0,
  val criticalPositionsWithoutSuccessors: Int = 0,
  val successionCoveragePct: Double = 0.0,
  val perf03gLinkedCount: Int = 0,
  val lnd03hLinkedCount: Int = 0,
  val readinessDistribution: Map<String, Int> = emptyMap(),
  val careerTrackDistribution: Map<String, Int> = emptyMap(),
  val mobilityStatusDistribution: Map<String, Int> = emptyMap(),
  val talentPoolDistribution: Map<String, Int> = emptyMap(),
  val successorReadinessDistribution: Map<String, Int> = emptyMap(),
  val advisoryNotice: String =
    "Kesiapan promosi, nominasi talent pool, dan calon penerus bersifat pendukung keputusan dan tidak otomatis mengubah jabatan.",
)

@Immutable
data class CareerHubSnapshot(
  val syncedAt: String = "",
  val settings: CareerTenantSettings = CareerTenantSettings(),
  val permissions: CareerPermissions = CareerPermissions(),
  val careerPaths: List<CareerPathItem> = emptyList(),
  val progressions: List<CareerProgressionItem> = emptyList(),
  val readinessAssessments: List<PromotionReadinessItem> = emptyList(),
  val opportunities: List<MobilityOpportunityItem> = emptyList(),
  val applications: List<MobilityApplicationItem> = emptyList(),
  val mobilityPreferences: List<MobilityPreferenceItem> = emptyList(),
  val talentPools: List<TalentPoolItem> = emptyList(),
  val talentMembers: List<TalentPoolMemberItem> = emptyList(),
  val criticalPositions: List<CriticalPositionItem> = emptyList(),
  val successionPlans: List<SuccessionPlanItem> = emptyList(),
  val successionCandidates: List<SuccessionCandidateItem> = emptyList(),
  val successionDevActions: List<SuccessionDevActionItem> = emptyList(),
  val positions: List<CareerPositionRef> = emptyList(),
  val departments: List<CareerOrgRef> = emptyList(),
  val divisions: List<CareerOrgRef> = emptyList(),
  val branches: List<CareerOrgRef> = emptyList(),
  val teamEmployees: List<CareerEmployeeRef> = emptyList(),
  val auditLogs: List<CareerAuditLogEntry> = emptyList(),
  val analytics: CareerAnalyticsSummary = CareerAnalyticsSummary(),
)

object CareerRoleGuard {
  fun canOpenHub(actor: AttendanceActorContext): Boolean =
    actor.tenantId.isNotBlank() && actor.role != NexRole.PLATFORM_SUPER_ADMIN

  fun canManagePaths(actor: AttendanceActorContext, perms: CareerPermissions): Boolean =
    perms.canManagePath || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canApproveProgression(actor: AttendanceActorContext, perms: CareerPermissions): Boolean =
    perms.canApproveProgression || perms.canViewTeam || actor.role in setOf(
      NexRole.SUPERVISOR,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canManageMobility(actor: AttendanceActorContext, perms: CareerPermissions): Boolean =
    perms.canManageMobility || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canViewTalentPool(actor: AttendanceActorContext, perms: CareerPermissions): Boolean =
    perms.canViewTalent || perms.canManageTalent || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
    )

  fun canManageTalentPool(actor: AttendanceActorContext, perms: CareerPermissions): Boolean =
    perms.canManageTalent || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canViewCriticalOrSuccession(actor: AttendanceActorContext, perms: CareerPermissions): Boolean =
    perms.canViewSuccession || perms.canManageSuccession || perms.canManageCritical || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
    )

  fun canManageSuccession(actor: AttendanceActorContext, perms: CareerPermissions): Boolean =
    perms.canManageSuccession || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canViewAnalytics(actor: AttendanceActorContext, perms: CareerPermissions): Boolean =
    perms.canViewAnalytics || actor.role in setOf(
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
      NexRole.FINANCE,
    )
}
