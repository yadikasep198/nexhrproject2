package com.example.feature.career

import org.json.JSONArray
import org.json.JSONObject

internal object CareerRemoteMapper {
  fun parseBootstrap(root: JSONObject): CareerHubSnapshot {
    val sObj = root.optJSONObject("settings") ?: JSONObject()
    val pObj = root.optJSONObject("permissions") ?: JSONObject()
    val aObj = root.optJSONObject("analytics") ?: JSONObject()

    return CareerHubSnapshot(
      syncedAt = root.optString("synced_at", ""),
      settings = CareerTenantSettings(
        allowEmployeeCareerGoal = sObj.optBoolean("allow_employee_career_goal", true),
        allowInternalMobilityApply = sObj.optBoolean("allow_internal_mobility_apply", true),
        allowSelfApproval = sObj.optBoolean("allow_self_approval", false),
        requireHrApprovalForProgression = sObj.optBoolean("require_hr_approval_for_progression", true),
        requireHrApprovalForTalentPool = sObj.optBoolean("require_hr_approval_for_talent_pool", true),
        maxConcurrentSuccessionNominations = sObj.optInt("max_concurrent_succession_nominations", 2),
        readinessFormulaVersion = sObj.optString("readiness_formula_version", "career-readiness-v1"),
      ),
      permissions = CareerPermissions(
        canViewTeam = pObj.optBoolean("can_view_team", false),
        canManagePath = pObj.optBoolean("can_manage_path", false),
        canApproveProgression = pObj.optBoolean("can_approve_progression", false),
        canManageMobility = pObj.optBoolean("can_manage_mobility", false),
        canViewTalent = pObj.optBoolean("can_view_talent", false),
        canManageTalent = pObj.optBoolean("can_manage_talent", false),
        canManageCritical = pObj.optBoolean("can_manage_critical", false),
        canViewSuccession = pObj.optBoolean("can_view_succession", false),
        canManageSuccession = pObj.optBoolean("can_manage_succession", false),
        canViewAnalytics = pObj.optBoolean("can_view_analytics", false),
      ),
      careerPaths = mapObjects(root.optJSONArray("career_paths")) { o ->
        CareerPathItem(
          id = o.optString("id"),
          pathCode = o.optString("path_code"),
          title = o.optString("title"),
          category = o.optString("category", "SPECIALIST"),
          description = o.optString("description", ""),
          currentVersion = o.optInt("current_version", 1),
          status = o.optString("status", "DRAFT"),
          stagesCount = o.optInt("stages_count", 0),
        )
      },
      progressions = mapObjects(root.optJSONArray("progressions")) { o ->
        CareerProgressionItem(
          id = o.optString("id"),
          employeeId = o.optString("employee_id"),
          employeeName = o.optString("employee_name", "-"),
          careerPathId = o.optString("career_path_id").takeIf { it.isNotBlank() && it != "null" },
          pathTitle = o.optString("path_title", "-"),
          targetPositionTitle = o.optString("target_position_title", "-"),
          careerGoal = o.optString("career_goal", ""),
          progressPct = o.optDouble("progress_pct", 0.0),
          status = o.optString("status", "ACTIVE"),
        )
      },
      readinessAssessments = mapObjects(root.optJSONArray("readiness_assessments")) { o ->
        PromotionReadinessItem(
          id = o.optString("id"),
          employeeId = o.optString("employee_id"),
          employeeName = o.optString("employee_name", "-"),
          targetPositionTitle = o.optString("target_position_title", "-"),
          readinessScore = o.optDouble("readiness_score", 0.0),
          readinessBand = o.optString("readiness_band", "DEVELOPMENT_REQUIRED"),
          isEligible = o.optBoolean("is_eligible", false),
          perf03gVerified = o.optBoolean("perf_03g_verified", false),
          lnd03hVerified = o.optBoolean("lnd_03h_verified", false),
          dependencyNotice = o.optString("dependency_notice", ""),
          status = o.optString("status", "SUBMITTED"),
          managerRecommendation = o.optString("manager_recommendation", ""),
        )
      },
      opportunities = mapObjects(root.optJSONArray("opportunities")) { o ->
        MobilityOpportunityItem(
          id = o.optString("id"),
          opportunityCode = o.optString("opportunity_code"),
          title = o.optString("title"),
          mobilityType = o.optString("mobility_type", "DEPARTMENT_TRANSFER"),
          departmentId = o.optString("department_id").takeIf { it.isNotBlank() && it != "null" },
          departmentName = o.optString("department_name", "-"),
          positionId = o.optString("position_id").takeIf { it.isNotBlank() && it != "null" },
          positionTitle = o.optString("position_title", "-"),
          minTenureMonths = o.optInt("min_tenure_months", 6),
          status = o.optString("status", "OPEN"),
          description = o.optString("description", ""),
          requirementsSummary = o.optString("requirements_summary", ""),
          closingDate = o.optString("closing_date").takeIf { it != "null" }.orEmpty(),
        )
      },
      applications = mapObjects(root.optJSONArray("applications")) { o ->
        MobilityApplicationItem(
          id = o.optString("id"),
          opportunityId = o.optString("opportunity_id").takeIf { it.isNotBlank() && it != "null" },
          opportunityTitle = o.optString("opportunity_title", "Permintaan Mobilitas"),
          employeeId = o.optString("employee_id"),
          employeeName = o.optString("employee_name", "-"),
          isEligible = o.optBoolean("is_eligible", true),
          eligibilityNote = o.optString("eligibility_note", ""),
          status = o.optString("status", "SUBMITTED"),
          coverNote = o.optString("cover_note", ""),
          hasConflictOfInterest = o.optBoolean("has_conflict_of_interest", false),
          latestScreeningScore = if (o.has("latest_screening_score") && !o.isNull("latest_screening_score")) {
            o.optDouble("latest_screening_score")
          } else null,
          latestAssessorNotes = o.optString("latest_assessor_notes", ""),
          conflictVerifiedClear = o.optBoolean("conflict_verified_clear", true),
          canReview = o.optBoolean("can_review", false),
        )
      },
      mobilityPreferences = mapObjects(root.optJSONArray("mobility_preferences")) { o ->
        MobilityPreferenceItem(
          id = o.optString("id"),
          employeeId = o.optString("employee_id"),
          employeeName = o.optString("employee_name", "-"),
          preferredDepartmentId = o.optString("preferred_department_id").takeIf { it.isNotBlank() && it != "null" },
          preferredDepartmentName = o.optString("preferred_department_name", "-"),
          preferredDivisionId = o.optString("preferred_division_id").takeIf { it.isNotBlank() && it != "null" },
          preferredBranchId = o.optString("preferred_branch_id").takeIf { it.isNotBlank() && it != "null" },
          preferredPositionId = o.optString("preferred_position_id").takeIf { it.isNotBlank() && it != "null" },
          preferredPositionTitle = o.optString("preferred_position_title", "-"),
          preferredTrack = o.optString("preferred_track", "SPECIALIST"),
          isOpenToMobility = o.optBoolean("is_open_to_mobility", true),
          careerNotes = o.optString("career_notes", ""),
          updatedAt = o.optString("updated_at", ""),
        )
      },
      talentPools = mapObjects(root.optJSONArray("talent_pools")) { o ->
        TalentPoolItem(
          id = o.optString("id"),
          poolCode = o.optString("pool_code"),
          title = o.optString("title"),
          category = o.optString("category", "HIGH_POTENTIAL"),
          description = o.optString("description", ""),
          isActive = o.optBoolean("is_active", true),
        )
      },
      talentMembers = mapObjects(root.optJSONArray("talent_members")) { o ->
        TalentPoolMemberItem(
          id = o.optString("id"),
          talentPoolId = o.optString("talent_pool_id"),
          poolTitle = o.optString("pool_title", "-"),
          poolCategory = o.optString("pool_category", "HIGH_POTENTIAL"),
          employeeId = o.optString("employee_id"),
          employeeName = o.optString("employee_name", "-"),
          potentialLabel = o.optString("potential_label", "PENDING_ASSESSMENT"),
          status = o.optString("status", "NOMINATED"),
          nominationReason = o.optString("nomination_reason", ""),
        )
      },
      criticalPositions = mapObjects(root.optJSONArray("critical_positions")) { o ->
        CriticalPositionItem(
          id = o.optString("id"),
          positionId = o.optString("position_id"),
          positionTitle = o.optString("position_title", "-"),
          departmentName = o.optString("department_name", "-"),
          criticalityScore = o.optDouble("criticality_score", 0.0),
          criticalityTier = o.optString("criticality_tier", "STANDARD"),
          vacancyRiskScore = o.optDouble("vacancy_risk_score", 0.0),
          status = o.optString("status", "PENDING_APPROVAL"),
          rationale = o.optString("rationale", ""),
        )
      },
      successionPlans = mapObjects(root.optJSONArray("succession_plans")) { o ->
        SuccessionPlanItem(
          id = o.optString("id"),
          planCode = o.optString("plan_code"),
          title = o.optString("title"),
          horizonLabel = o.optString("horizon_label", "2026-2028"),
          status = o.optString("status", "IN_REVIEW"),
        )
      },
      successionCandidates = mapObjects(root.optJSONArray("succession_candidates")) { o ->
        SuccessionCandidateItem(
          id = o.optString("id"),
          planPositionId = o.optString("plan_position_id"),
          planId = o.optString("plan_id"),
          positionId = o.optString("position_id"),
          positionTitle = o.optString("position_title", "-"),
          candidateEmployeeId = o.optString("candidate_employee_id"),
          candidateName = o.optString("candidate_name", "-"),
          readinessLevelCode = o.optString("readiness_level_code", "DEVELOPMENT_REQUIRED"),
          readinessScore = o.optDouble("readiness_score", 0.0),
          multiPositionConflictCount = o.optInt("multi_position_conflict_count", 0),
          conflictWarning = o.optString("conflict_warning", ""),
          nominationStatus = o.optString("nomination_status", "NOMINATED"),
        )
      },
      successionDevActions = mapObjects(root.optJSONArray("succession_dev_actions")) { o ->
        SuccessionDevActionItem(
          id = o.optString("id"),
          candidateId = o.optString("candidate_id"),
          actionType = o.optString("action_type", "COMPETENCY_DEVELOPMENT"),
          title = o.optString("title"),
          lndIntegrationStatus = o.optString("lnd_integration_status", "DEPENDENCY_UNAVAILABLE"),
          completionPct = o.optDouble("completion_pct", 0.0),
          status = o.optString("status", "PLANNED"),
        )
      },
      positions = mapObjects(root.optJSONArray("positions")) { o ->
        CareerPositionRef(id = o.optString("id"), title = o.optString("title", "-"))
      },
      departments = mapObjects(root.optJSONArray("departments")) { o ->
        CareerOrgRef(id = o.optString("id"), name = o.optString("name", "-"))
      },
      divisions = mapObjects(root.optJSONArray("divisions")) { o ->
        CareerOrgRef(id = o.optString("id"), name = o.optString("name", "-"))
      },
      branches = mapObjects(root.optJSONArray("branches")) { o ->
        CareerOrgRef(id = o.optString("id"), name = o.optString("name", "-"))
      },
      teamEmployees = mapObjects(root.optJSONArray("team_employees")) { o ->
        CareerEmployeeRef(id = o.optString("id"), fullName = o.optString("full_name", "-"))
      },
      auditLogs = mapObjects(root.optJSONArray("audit_logs")) { o ->
        CareerAuditLogEntry(
          id = o.optString("id"),
          entityType = o.optString("entity_type"),
          actionType = o.optString("action_type"),
          reason = o.optString("reason", ""),
          createdAt = o.optString("created_at", ""),
        )
      },
      analytics = CareerAnalyticsSummary(
        dataKind = aObj.optString("data_kind", "ACTUAL_LIVE"),
        activeCareerPaths = aObj.optInt("active_career_paths", 0),
        activeProgressions = aObj.optInt("active_progressions", 0),
        openOpportunities = aObj.optInt("open_opportunities", 0),
        criticalPositionsTotal = aObj.optInt("critical_positions_total", 0),
        criticalPositionsCovered = aObj.optInt("critical_positions_covered", 0),
        criticalPositionsWithoutSuccessors = aObj.optInt("critical_positions_without_successors", 0),
        successionCoveragePct = aObj.optDouble("succession_coverage_pct", 0.0),
        perf03gLinkedCount = aObj.optInt("perf_03g_linked_count", 0),
        lnd03hLinkedCount = aObj.optInt("lnd_03h_linked_count", 0),
        readinessDistribution = mapIntCounts(aObj.optJSONObject("readiness_distribution")),
        careerTrackDistribution = mapIntCounts(aObj.optJSONObject("career_track_distribution")),
        mobilityStatusDistribution = mapIntCounts(aObj.optJSONObject("mobility_status_distribution")),
        talentPoolDistribution = mapIntCounts(aObj.optJSONObject("talent_pool_distribution")),
        successorReadinessDistribution = mapIntCounts(aObj.optJSONObject("successor_readiness_distribution")),
        advisoryNotice = aObj.optString(
          "advisory_notice",
          "Kesiapan promosi, nominasi talent pool, dan calon penerus bersifat pendukung keputusan dan tidak otomatis mengubah jabatan.",
        ),
      ),
    )
  }

  private fun mapIntCounts(obj: JSONObject?): Map<String, Int> {
    if (obj == null) return emptyMap()
    val out = linkedMapOf<String, Int>()
    val keys = obj.keys()
    while (keys.hasNext()) {
      val k = keys.next()
      out[k] = obj.optInt(k, 0)
    }
    return out
  }

  private inline fun <T> mapObjects(array: JSONArray?, transform: (JSONObject) -> T): List<T> {
    if (array == null) return emptyList()
    return buildList(array.length()) {
      for (i in 0 until array.length()) {
        array.optJSONObject(i)?.let { add(transform(it)) }
      }
    }
  }
}
