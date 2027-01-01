package com.example.feature.career

import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

internal object CareerGatewayPayloads {
  fun settingsPayload(settings: CareerTenantSettings): JSONObject = JSONObject()
    .put("allow_employee_career_goal", settings.allowEmployeeCareerGoal)
    .put("allow_internal_mobility_apply", settings.allowInternalMobilityApply)
    .put("require_hr_approval_for_progression", settings.requireHrApprovalForProgression)
    .put("require_hr_approval_for_talent_pool", settings.requireHrApprovalForTalentPool)
    .put("max_concurrent_succession_nominations", settings.maxConcurrentSuccessionNominations.coerceIn(1, 10))

  fun pathPayload(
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
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("title", title)
    .put("category", category.name)
    .put("description", description)
    .put("stage_title", stageTitle)
    .put("requirement_title", requirementTitle)
    .put("requirement_type", requirementType.name)
    .put("min_tenure_months", minTenureMonths.coerceAtLeast(0))
    .put("change_summary", changeSummary)
    .apply {
      pathId?.takeIf(String::isNotBlank)?.let { put("path_id", it) }
      pathCode?.takeIf(String::isNotBlank)?.let { put("path_code", it) }
      sourcePositionId?.takeIf(String::isNotBlank)?.let { put("source_position_id", it) }
      targetPositionId?.takeIf(String::isNotBlank)?.let { put("target_position_id", it) }
    }

  fun progressionPayload(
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
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("career_goal", careerGoal)
    .put("milestone_title", milestoneTitle)
    .put("progress_pct", progressPct.coerceIn(0.0, 100.0))
    .put("assessor_rating", assessorRating.coerceIn(0.0, 100.0))
    .put("reason", reason)
    .apply {
      progressionId?.takeIf(String::isNotBlank)?.let { put("progression_id", it) }
      employeeId?.takeIf(String::isNotBlank)?.let { put("employee_id", it) }
      careerPathId?.takeIf(String::isNotBlank)?.let { put("career_path_id", it) }
      targetPositionId?.takeIf(String::isNotBlank)?.let { put("target_position_id", it) }
    }

  fun readinessPayload(
    operation: String,
    assessmentId: String? = null,
    employeeId: String? = null,
    targetPositionId: String? = null,
    experienceScore: Double = 75.0,
    managerNote: String = "",
    hrNote: String = "",
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("experience_score", experienceScore.coerceIn(0.0, 100.0))
    .put("manager_note", managerNote)
    .put("hr_note", hrNote)
    .apply {
      assessmentId?.takeIf(String::isNotBlank)?.let { put("assessment_id", it) }
      employeeId?.takeIf(String::isNotBlank)?.let { put("employee_id", it) }
      targetPositionId?.takeIf(String::isNotBlank)?.let { put("target_position_id", it) }
    }

  fun mobilityPayload(
    operation: String,
    opportunityId: String? = null,
    applicationId: String? = null,
    title: String = "",
    mobilityType: MobilityType = MobilityType.DEPARTMENT_TRANSFER,
    positionId: String? = null,
    minTenureMonths: Int = 6,
    coverNote: String = "",
    reason: String = "",
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("title", title)
    .put("mobility_type", mobilityType.name)
    .put("min_tenure_months", minTenureMonths.coerceAtLeast(0))
    .put("cover_note", coverNote)
    .put("reason", reason)
    .apply {
      opportunityId?.takeIf(String::isNotBlank)?.let { put("opportunity_id", it) }
      applicationId?.takeIf(String::isNotBlank)?.let { put("application_id", it) }
      positionId?.takeIf(String::isNotBlank)?.let { put("position_id", it) }
    }

  fun talentPoolPayload(
    operation: String,
    poolId: String? = null,
    memberId: String? = null,
    employeeId: String? = null,
    title: String = "",
    category: TalentPoolCategory = TalentPoolCategory.HIGH_POTENTIAL,
    description: String = "",
    potentialScore: Double = 80.0,
    reason: String = "",
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("title", title)
    .put("category", category.name)
    .put("description", description)
    .put("potential_score", potentialScore.coerceIn(0.0, 100.0))
    .put("reason", reason)
    .apply {
      poolId?.takeIf(String::isNotBlank)?.let { put("pool_id", it) }
      memberId?.takeIf(String::isNotBlank)?.let { put("member_id", it) }
      employeeId?.takeIf(String::isNotBlank)?.let { put("employee_id", it) }
    }

  fun criticalPositionPayload(
    operation: String,
    criticalPositionId: String? = null,
    positionId: String? = null,
    impactScore: Double = 80.0,
    dependencyScore: Double = 75.0,
    scarcityScore: Double = 70.0,
    vacancyRiskScore: Double = 65.0,
    rationale: String = "",
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("impact_score", impactScore.coerceIn(0.0, 100.0))
    .put("dependency_score", dependencyScore.coerceIn(0.0, 100.0))
    .put("scarcity_score", scarcityScore.coerceIn(0.0, 100.0))
    .put("vacancy_risk_score", vacancyRiskScore.coerceIn(0.0, 100.0))
    .put("rationale", rationale)
    .apply {
      criticalPositionId?.takeIf(String::isNotBlank)?.let { put("critical_position_id", it) }
      positionId?.takeIf(String::isNotBlank)?.let { put("position_id", it) }
    }

  fun successionPayload(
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
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("title", title)
    .put("horizon_label", horizonLabel)
    .put("readiness_level_code", readinessBand.name)
    .put("perf_score", perfScore.coerceIn(0.0, 100.0))
    .put("comp_score", compScore.coerceIn(0.0, 100.0))
    .put("exp_score", expScore.coerceIn(0.0, 100.0))
    .put("leadership_score", leadershipScore.coerceIn(0.0, 100.0))
    .put("action_type", actionType.name)
    .put("action_title", actionTitle)
    .put("reason", reason)
    .apply {
      planId?.takeIf(String::isNotBlank)?.let { put("plan_id", it) }
      positionId?.takeIf(String::isNotBlank)?.let { put("position_id", it) }
      candidateId?.takeIf(String::isNotBlank)?.let { put("candidate_id", it) }
      candidateEmployeeId?.takeIf(String::isNotBlank)?.let { put("candidate_employee_id", it) }
    }

  fun filterPayload(filter: CareerAnalyticsFilter): JSONObject = JSONObject().apply {
    filter.departmentId?.takeIf(String::isNotBlank)?.let { put("department_id", it) }
    filter.divisionId?.takeIf(String::isNotBlank)?.let { put("division_id", it) }
    filter.branchId?.takeIf(String::isNotBlank)?.let { put("branch_id", it) }
    filter.positionId?.takeIf(String::isNotBlank)?.let { put("position_id", it) }
    filter.periodLabel?.takeIf(String::isNotBlank)?.let { put("period_label", it) }
  }

  fun mobilityPreferencesPayload(
    preferredDepartmentId: String?,
    preferredDivisionId: String?,
    preferredBranchId: String?,
    preferredPositionId: String?,
    preferredTrack: CareerPathCategory,
    isOpenToMobility: Boolean,
    careerNotes: String,
  ): JSONObject = JSONObject()
    .put("preferred_track", preferredTrack.name)
    .put("is_open_to_mobility", isOpenToMobility)
    .put("career_notes", careerNotes)
    .apply {
      preferredDepartmentId?.takeIf(String::isNotBlank)?.let { put("preferred_department_id", it) }
      preferredDivisionId?.takeIf(String::isNotBlank)?.let { put("preferred_division_id", it) }
      preferredBranchId?.takeIf(String::isNotBlank)?.let { put("preferred_branch_id", it) }
      preferredPositionId?.takeIf(String::isNotBlank)?.let { put("preferred_position_id", it) }
    }

  fun mobilityReviewPayload(
    applicationId: String,
    operation: String,
    screeningScore: Double?,
    conflictVerifiedClear: Boolean,
    assessorNotes: String,
    effectiveDate: String?,
    reason: String,
  ): JSONObject = JSONObject()
    .put("application_id", applicationId)
    .put("operation", operation)
    .put("conflict_verified_clear", conflictVerifiedClear)
    .put("assessor_notes", assessorNotes)
    .put("reason", reason)
    .apply {
      if (screeningScore != null) put("screening_score", screeningScore.coerceIn(0.0, 100.0))
      effectiveDate?.takeIf(String::isNotBlank)?.let { put("effective_date", it) }
    }
}

object NexSharedCareerRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexCareerRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexCareerRepository {
    val repo = repos.getOrPut(tenantId) {
      NexCareerRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
