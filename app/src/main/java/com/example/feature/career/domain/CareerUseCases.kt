package com.example.feature.career.domain

import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.career.CareerAnalyticsFilter
import com.example.feature.career.CareerHubSnapshot
import com.example.feature.career.CareerPathCategory
import com.example.feature.career.CareerRequirementType
import com.example.feature.career.CareerRoleGuard
import com.example.feature.career.CareerTenantSettings
import com.example.feature.career.MobilityType
import com.example.feature.career.ReadinessBand
import com.example.feature.career.SuccessionActionType
import com.example.feature.career.TalentPoolCategory

/**
 * Consistency check result verifying that dashboard KPI totals match underlying live records.
 */
data class CareerAnalyticsConsistencyReport(
  val isConsistent: Boolean,
  val mismatches: List<String> = emptyList(),
  val derivedCriticalWithoutSuccessors: Int = 0,
  val availableHorizonPeriods: List<String> = emptyList(),
)

class LoadCareerHubUseCase(private val repository: CareerRepository) {
  suspend operator fun invoke(
    actor: AttendanceActorContext,
    filter: CareerAnalyticsFilter = CareerAnalyticsFilter(),
  ): Result<CareerHubSnapshot> {
    if (!CareerRoleGuard.canOpenHub(actor)) {
      return Result.failure(SecurityException("Akses ditolak: pengguna bukan anggota tenant aktif."))
    }
    return repository.loadAll(actor = actor, filter = filter)
  }
}

class ManageCareerPathAndProgressionUseCase(private val repository: CareerRepository) {
  suspend fun saveSettings(actor: AttendanceActorContext, settings: CareerTenantSettings): Result<Unit> {
    if (!CareerRoleGuard.canManagePaths(actor, repository.snapshot.value.permissions) &&
      !CareerRoleGuard.canManageSuccession(actor, repository.snapshot.value.permissions)
    ) {
      return Result.failure(SecurityException("Hanya HR atau admin tenant berwenang yang dapat mengubah kebijakan."))
    }
    if (settings.allowSelfApproval) {
      return Result.failure(IllegalArgumentException("Anti-self-approval wajib aktif pada NexHR."))
    }
    return repository.upsertSettings(actor, settings.copy(maxConcurrentSuccessionNominations = settings.maxConcurrentSuccessionNominations.coerceIn(1, 10)))
  }

  suspend fun managePath(
    actor: AttendanceActorContext,
    operation: String,
    pathId: String? = null,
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
  ): Result<Unit> {
    if (operation == "UPSERT_PATH" && title.isBlank()) {
      return Result.failure(IllegalArgumentException("Judul jalur karier wajib diisi."))
    }
    return repository.manageCareerPath(
      actor = actor,
      operation = operation,
      pathId = pathId,
      title = title.trim(),
      category = category,
      description = description.trim(),
      stageTitle = stageTitle.trim(),
      requirementTitle = requirementTitle.trim(),
      requirementType = requirementType,
      minTenureMonths = minTenureMonths.coerceAtLeast(0),
      sourcePositionId = sourcePositionId,
      targetPositionId = targetPositionId,
      changeSummary = changeSummary.trim(),
    )
  }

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
  ): Result<Unit> {
    if (operation == "CREATE" && careerGoal.isBlank()) {
      return Result.failure(IllegalArgumentException("Target tujuan karier wajib diisi."))
    }
    return repository.manageProgression(
      actor, operation, progressionId, employeeId, careerPathId, targetPositionId,
      careerGoal.trim(), milestoneTitle.trim(), progressPct.coerceIn(0.0, 100.0),
      assessorRating.coerceIn(0.0, 100.0), reason.trim(),
    )
  }
}

class EvaluatePromotionReadinessUseCase(private val repository: CareerRepository) {
  suspend operator fun invoke(
    actor: AttendanceActorContext,
    operation: String,
    assessmentId: String? = null,
    employeeId: String? = null,
    targetPositionId: String? = null,
    experienceScore: Double = 75.0,
    managerNote: String = "",
    hrNote: String = "",
  ): Result<Unit> {
    if (experienceScore !in 0.0..100.0) {
      return Result.failure(IllegalArgumentException("Skor pengalaman harus berada antara 0 sampai 100."))
    }
    return repository.evaluatePromotionReadiness(
      actor, operation, assessmentId, employeeId, targetPositionId,
      experienceScore, managerNote.trim(), hrNote.trim(),
    )
  }
}

class ManageInternalMobilityUseCase(private val repository: CareerRepository) {
  suspend fun manageOpportunityOrApply(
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
  ): Result<Unit> {
    if (operation == "CREATE_OPPORTUNITY" && title.isBlank()) {
      return Result.failure(IllegalArgumentException("Judul peluang mobilitas wajib diisi."))
    }
    return repository.manageMobility(
      actor, operation, opportunityId, applicationId, title.trim(), mobilityType,
      positionId, minTenureMonths.coerceAtLeast(0), coverNote.trim(), reason.trim(),
    )
  }

  suspend fun savePreferences(
    actor: AttendanceActorContext,
    preferredDepartmentId: String?,
    preferredDivisionId: String?,
    preferredBranchId: String?,
    preferredPositionId: String?,
    preferredTrack: CareerPathCategory,
    isOpenToMobility: Boolean,
    careerNotes: String,
  ): Result<Unit> {
    if (actor.employeeId.isNullOrBlank()) {
      return Result.failure(IllegalStateException("Profil karyawan belum tertaut untuk menyimpan minat karier."))
    }
    return repository.upsertMobilityPreferences(
      actor = actor,
      preferredDepartmentId = preferredDepartmentId,
      preferredDivisionId = preferredDivisionId,
      preferredBranchId = preferredBranchId,
      preferredPositionId = preferredPositionId,
      preferredTrack = preferredTrack,
      isOpenToMobility = isOpenToMobility,
      careerNotes = careerNotes.trim(),
    )
  }

  suspend fun reviewApplication(
    actor: AttendanceActorContext,
    applicationId: String,
    operation: String,
    screeningScore: Double?,
    conflictVerifiedClear: Boolean,
    assessorNotes: String,
    effectiveDate: String? = null,
    reason: String = "",
  ): Result<Unit> {
    if (applicationId.isBlank()) {
      return Result.failure(IllegalArgumentException("ID lamaran mobilitas wajib tersedia."))
    }
    val app = repository.snapshot.value.applications.firstOrNull { it.id == applicationId }
    if (app != null && app.employeeId == actor.employeeId) {
      return Result.failure(SecurityException("Anti-self-approval: pelamar tidak boleh mengevaluasi lamarannya sendiri."))
    }
    if (screeningScore != null && screeningScore !in 0.0..100.0) {
      return Result.failure(IllegalArgumentException("Skor evaluasi harus berada antara 0 sampai 100."))
    }
    if (operation == "APPROVE_HR" && !conflictVerifiedClear) {
      return Result.failure(IllegalArgumentException("Konflik kepentingan harus diselesaikan sebelum persetujuan HR."))
    }
    return repository.reviewMobilityApplication(
      actor = actor,
      applicationId = applicationId,
      operation = operation.uppercase(),
      screeningScore = screeningScore,
      conflictVerifiedClear = conflictVerifiedClear,
      assessorNotes = assessorNotes.trim(),
      effectiveDate = effectiveDate?.takeIf(String::isNotBlank),
      reason = reason.trim(),
    )
  }
}

class ManageTalentAndSuccessionUseCase(private val repository: CareerRepository) {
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
  ): Result<Unit> {
    if (operation == "CREATE_POOL" && title.isBlank()) {
      return Result.failure(IllegalArgumentException("Nama talent pool wajib diisi."))
    }
    return repository.manageTalentPool(
      actor, operation, poolId, memberId, employeeId, title.trim(), category,
      description.trim(), potentialScore.coerceIn(0.0, 100.0), reason.trim(),
    )
  }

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
  ): Result<Unit> {
    return repository.manageCriticalPosition(
      actor, operation, criticalPositionId, positionId,
      impactScore.coerceIn(0.0, 100.0), dependencyScore.coerceIn(0.0, 100.0),
      scarcityScore.coerceIn(0.0, 100.0), vacancyRiskScore.coerceIn(0.0, 100.0),
      rationale.trim(),
    )
  }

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
  ): Result<Unit> {
    if (operation == "CREATE_PLAN" && title.isBlank()) {
      return Result.failure(IllegalArgumentException("Judul rencana suksesi wajib diisi."))
    }
    return repository.manageSuccession(
      actor, operation, planId, positionId, candidateId, candidateEmployeeId,
      title.trim(), horizonLabel.trim(), readinessBand,
      perfScore.coerceIn(0.0, 100.0), compScore.coerceIn(0.0, 100.0),
      expScore.coerceIn(0.0, 100.0), leadershipScore.coerceIn(0.0, 100.0),
      actionType, actionTitle.trim(), reason.trim(),
    )
  }
}

class HandleCareerRealtimeUseCase(private val repository: CareerRepository) {
  suspend operator fun invoke(
    table: String,
    eventKey: String,
    actor: AttendanceActorContext,
    filter: CareerAnalyticsFilter = CareerAnalyticsFilter(),
  ) {
    repository.onRealtimeEvent(table = table, eventKey = eventKey, actor = actor, filter = filter)
  }
}

class VerifyCareerAnalyticsConsistencyUseCase {
  operator fun invoke(snapshot: CareerHubSnapshot): CareerAnalyticsConsistencyReport {
    val a = snapshot.analytics
    val mismatches = mutableListOf<String>()

    if (a.activeCareerPaths != snapshot.careerPaths.size) {
      mismatches.add("Jumlah jalur aktif (${a.activeCareerPaths}) berbeda dari daftar (${snapshot.careerPaths.size}).")
    }
    if (a.activeProgressions != snapshot.progressions.size) {
      mismatches.add("Jumlah progres karier (${a.activeProgressions}) berbeda dari daftar (${snapshot.progressions.size}).")
    }
    if (a.openOpportunities != snapshot.opportunities.size) {
      mismatches.add("Jumlah peluang mobilitas (${a.openOpportunities}) berbeda dari daftar (${snapshot.opportunities.size}).")
    }

    val approvedCrit = snapshot.criticalPositions.filter { it.status == "APPROVED" }
    val coveredPosIds = snapshot.successionCandidates
      .filter { it.nominationStatus in setOf("APPROVED", "PENDING_APPROVAL", "NOMINATED") }
      .map { it.positionId }
      .toSet()
    val derivedCovered = approvedCrit.count { it.positionId in coveredPosIds }
    val derivedUncovered = (approvedCrit.size - derivedCovered).coerceAtLeast(0)

    if (a.criticalPositionsTotal > 0 && approvedCrit.isNotEmpty() && a.criticalPositionsTotal != approvedCrit.size) {
      mismatches.add("Total posisi kritis (${a.criticalPositionsTotal}) tidak sinkron dengan data disetujui (${approvedCrit.size}).")
    }

    val readinessSum = a.readinessDistribution.values.sum()
    if (a.readinessDistribution.isNotEmpty() && readinessSum != snapshot.readinessAssessments.size) {
      mismatches.add("Total distribusi kesiapan promosi ($readinessSum) tidak sama dengan jumlah asesmen (${snapshot.readinessAssessments.size}).")
    }

    val periods = snapshot.successionPlans.map { it.horizonLabel }.filter(String::isNotBlank).distinct().sorted()
    return CareerAnalyticsConsistencyReport(
      isConsistent = mismatches.isEmpty(),
      mismatches = mismatches,
      derivedCriticalWithoutSuccessors = if (a.criticalPositionsWithoutSuccessors > 0) a.criticalPositionsWithoutSuccessors else derivedUncovered,
      availableHorizonPeriods = periods,
    )
  }
}

class CareerUseCasesBundle(val repository: CareerRepository) {
  val loadHub = LoadCareerHubUseCase(repository)
  val pathAndProgression = ManageCareerPathAndProgressionUseCase(repository)
  val evaluateReadiness = EvaluatePromotionReadinessUseCase(repository)
  val mobility = ManageInternalMobilityUseCase(repository)
  val talentAndSuccession = ManageTalentAndSuccessionUseCase(repository)
  val realtime = HandleCareerRealtimeUseCase(repository)
  val verifyConsistency = VerifyCareerAnalyticsConsistencyUseCase()
}
