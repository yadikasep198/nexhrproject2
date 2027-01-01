package com.example.feature.career.domain

import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.career.CareerAnalyticsFilter
import com.example.feature.career.CareerHubSnapshot
import com.example.feature.career.CareerPathCategory
import com.example.feature.career.CareerRequirementType
import com.example.feature.career.CareerSyncState
import com.example.feature.career.CareerTenantSettings
import com.example.feature.career.MobilityType
import com.example.feature.career.ReadinessBand
import com.example.feature.career.SuccessionActionType
import com.example.feature.career.TalentPoolCategory
import kotlinx.coroutines.flow.StateFlow

/**
 * NEXHR PHASE 03I — DOMAIN REPOSITORY CONTRACT
 *
 * Keeps Presentation and UseCase layers completely decoupled from Supabase HTTP/JSON plumbing.
 */
interface CareerRepository {
  val snapshot: StateFlow<CareerHubSnapshot>
  val syncState: StateFlow<CareerSyncState>
  val realtimeState: StateFlow<RealtimeConnectionState>
  val lastSyncedAtEpochMs: StateFlow<Long?>
  val isStale: StateFlow<Boolean>

  fun attachSuspendTokenProvider(provider: (suspend () -> String?)?)
  fun updateRealtimeState(state: RealtimeConnectionState)
  fun clearForTenantSwitch(newTenantId: String)

  suspend fun loadAll(
    actor: AttendanceActorContext,
    bearerJwt: String? = null,
    filter: CareerAnalyticsFilter = CareerAnalyticsFilter(),
  ): Result<CareerHubSnapshot>

  suspend fun onRealtimeEvent(
    table: String,
    eventKey: String,
    actor: AttendanceActorContext,
    filter: CareerAnalyticsFilter = CareerAnalyticsFilter(),
  )

  suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: CareerTenantSettings,
  ): Result<Unit>

  suspend fun manageCareerPath(
    actor: AttendanceActorContext,
    operation: String,
    pathId: String? = null,
    pathCode: String? = null,
    title: String = "",
    category: CareerPathCategory = CareerPathCategory.SPECIALIST,
    description: String = "",
    stageTitle: String = "",
    requirementTitle: String = "",
    requirementType: CareerRequirementType = CareerRequirementType.COMPETENCY,
    minTenureMonths: Int = 12,
    sourcePositionId: String? = null,
    targetPositionId: String? = null,
    changeSummary: String = "",
  ): Result<Unit>

  suspend fun manageProgression(
    actor: AttendanceActorContext,
    operation: String,
    progressionId: String? = null,
    employeeId: String? = null,
    careerPathId: String? = null,
    targetPositionId: String? = null,
    careerGoal: String = "",
    milestoneTitle: String = "",
    progressPct: Double = 0.0,
    assessorRating: Double = 0.0,
    reason: String = "",
  ): Result<Unit>

  suspend fun evaluatePromotionReadiness(
    actor: AttendanceActorContext,
    operation: String,
    assessmentId: String? = null,
    employeeId: String? = null,
    targetPositionId: String? = null,
    experienceScore: Double = 75.0,
    managerNote: String = "",
    hrNote: String = "",
  ): Result<Unit>

  suspend fun manageMobility(
    actor: AttendanceActorContext,
    operation: String,
    opportunityId: String? = null,
    applicationId: String? = null,
    title: String = "",
    mobilityType: MobilityType = MobilityType.DEPARTMENT_TRANSFER,
    positionId: String? = null,
    minTenureMonths: Int = 6,
    coverNote: String = "",
    reason: String = "",
  ): Result<Unit>

  suspend fun upsertMobilityPreferences(
    actor: AttendanceActorContext,
    preferredDepartmentId: String? = null,
    preferredDivisionId: String? = null,
    preferredBranchId: String? = null,
    preferredPositionId: String? = null,
    preferredTrack: CareerPathCategory = CareerPathCategory.SPECIALIST,
    isOpenToMobility: Boolean = true,
    careerNotes: String = "",
  ): Result<Unit>

  suspend fun reviewMobilityApplication(
    actor: AttendanceActorContext,
    applicationId: String,
    operation: String,
    screeningScore: Double? = null,
    conflictVerifiedClear: Boolean = true,
    assessorNotes: String = "",
    effectiveDate: String? = null,
    reason: String = "",
  ): Result<Unit>

  suspend fun manageTalentPool(
    actor: AttendanceActorContext,
    operation: String,
    poolId: String? = null,
    memberId: String? = null,
    employeeId: String? = null,
    title: String = "",
    category: TalentPoolCategory = TalentPoolCategory.HIGH_POTENTIAL,
    description: String = "",
    potentialScore: Double = 80.0,
    reason: String = "",
  ): Result<Unit>

  suspend fun manageCriticalPosition(
    actor: AttendanceActorContext,
    operation: String,
    criticalPositionId: String? = null,
    positionId: String? = null,
    impactScore: Double = 80.0,
    dependencyScore: Double = 75.0,
    scarcityScore: Double = 70.0,
    vacancyRiskScore: Double = 65.0,
    rationale: String = "",
  ): Result<Unit>

  suspend fun manageSuccession(
    actor: AttendanceActorContext,
    operation: String,
    planId: String? = null,
    positionId: String? = null,
    candidateId: String? = null,
    candidateEmployeeId: String? = null,
    title: String = "",
    horizonLabel: String = "2026-2028",
    readinessBand: ReadinessBand = ReadinessBand.DEVELOPMENT_REQUIRED,
    perfScore: Double = 75.0,
    compScore: Double = 75.0,
    expScore: Double = 75.0,
    leadershipScore: Double = 75.0,
    actionType: SuccessionActionType = SuccessionActionType.COMPETENCY_DEVELOPMENT,
    actionTitle: String = "",
    reason: String = "",
  ): Result<Unit>
}
