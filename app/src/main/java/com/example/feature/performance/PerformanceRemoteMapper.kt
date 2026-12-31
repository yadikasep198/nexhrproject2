package com.example.feature.performance

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure JSON-to-Domain mapper for Phase 03G Supabase RPC responses.
 * Handles nullable SQL fields safely with zero hardcoded operational records.
 */
object PerformanceRemoteMapper {

  private fun JSONObject.optNonNullString(key: String, fallback: String = ""): String =
    if (!has(key) || isNull(key)) fallback else optString(key, fallback)

  private fun JSONObject.optNullableString(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key, "").takeIf(String::isNotBlank)

  private fun JSONObject.optNullableDouble(key: String): Double? =
    if (!has(key) || isNull(key)) null else optDouble(key).takeUnless(Double::isNaN)

  fun parseBootstrap(root: JSONObject): PerformanceHubSnapshot {
    val settingsJson = root.optJSONObject("settings") ?: JSONObject()
    val settings = PerformanceTenantSettings(
      enforceKpiWeight100 = settingsJson.optBoolean("enforce_kpi_weight_100", true),
      scoringScaleMax = settingsJson.optDouble("scoring_scale_max", 5.0).takeUnless(Double::isNaN) ?: 5.0,
      peerFeedbackEnabled = settingsJson.optBoolean("peer_feedback_enabled", false),
      requireSelfBeforeManager = settingsJson.optBoolean("require_self_before_manager", true),
    )

    val permJson = root.optJSONObject("permissions") ?: JSONObject()
    val permissions = PerformancePermissions(
      canManageKpi = permJson.optBoolean("can_manage_kpi", false),
      canManageCycle = permJson.optBoolean("can_manage_cycle", false),
      canAssessTeam = permJson.optBoolean("can_assess_team", false),
      canCalibrate = permJson.optBoolean("can_calibrate", false),
      canApproveFinal = permJson.optBoolean("can_approve_final", false),
      canManagePip = permJson.optBoolean("can_manage_pip", false),
      canViewPip = permJson.optBoolean("can_view_pip", false),
      canViewAnalytics = permJson.optBoolean("can_view_analytics", false),
      canPeerFeedback = permJson.optBoolean("can_peer_feedback", false),
    )

    val cycles = parseArray(root.optJSONArray("cycles")) { obj ->
      PerformanceCycle(
        id = obj.optNonNullString("id"),
        cycleCode = obj.optNonNullString("cycle_code"),
        title = obj.optNonNullString("title"),
        cycleType = obj.optNonNullString("cycle_type", "ANNUAL"),
        periodStart = obj.optNonNullString("period_start"),
        periodEnd = obj.optNonNullString("period_end"),
        status = obj.optNonNullString("status", "DRAFT"),
        scoringScaleMax = obj.optDouble("scoring_scale_max", 5.0).takeUnless(Double::isNaN) ?: 5.0,
        reopenedCount = obj.optInt("reopened_count", 0),
        reopenReason = obj.optNonNullString("reopen_reason"),
      )
    }

    val kpis = parseArray(root.optJSONArray("kpis")) { obj ->
      PerformanceKpiItem(
        id = obj.optNonNullString("id"),
        kpiCode = obj.optNonNullString("kpi_code"),
        title = obj.optNonNullString("title"),
        category = obj.optNonNullString("category", "OPERATIONAL"),
        description = obj.optNonNullString("description"),
        measurementUnit = obj.optNonNullString("measurement_unit", "%"),
        measurementMethod = obj.optNonNullString("measurement_method", "HIGHER_IS_BETTER"),
        formulaExpression = obj.optNonNullString("formula_expression", "ACTUAL_DIV_TARGET"),
        weightPct = obj.optDouble("weight_pct", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        status = obj.optNonNullString("status", "ACTIVE"),
        cycleId = obj.optNullableString("cycle_id"),
      )
    }

    val assignments = parseArray(root.optJSONArray("kpi_assignments")) { obj ->
      PerformanceKpiAssignment(
        id = obj.optNonNullString("id"),
        kpiId = obj.optNonNullString("kpi_id"),
        kpiCode = obj.optNonNullString("kpi_code"),
        kpiTitle = obj.optNonNullString("kpi_title"),
        category = obj.optNonNullString("category"),
        measurementUnit = obj.optNonNullString("measurement_unit", "%"),
        measurementMethod = obj.optNonNullString("measurement_method", "HIGHER_IS_BETTER"),
        weightPct = obj.optDouble("weight_pct", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        employeeId = obj.optNonNullString("employee_id"),
        employeeName = obj.optNonNullString("employee_name"),
        cycleId = obj.optNullableString("cycle_id"),
        targetValue = obj.optNullableDouble("target_value"),
        latestActual = obj.optNullableDouble("latest_actual"),
        latestScore = obj.optNullableDouble("latest_score"),
        latestWeightedScore = obj.optNullableDouble("latest_weighted_score"),
        rawAchievementPct = obj.optNullableDouble("raw_achievement_pct"),
      )
    }

    val goals = parseArray(root.optJSONArray("goals")) { obj ->
      PerformanceGoal(
        id = obj.optNonNullString("id"),
        cycleId = obj.optNullableString("cycle_id"),
        goalLevel = obj.optNonNullString("goal_level", "INDIVIDUAL"),
        title = obj.optNonNullString("title"),
        specificDesc = obj.optNonNullString("specific_desc"),
        measurableMetric = obj.optNonNullString("measurable_metric"),
        timeBoundDeadline = obj.optNonNullString("time_bound_deadline"),
        weightPct = obj.optDouble("weight_pct", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        targetValue = obj.optDouble("target_value", 100.0).takeUnless(Double::isNaN) ?: 100.0,
        currentValue = obj.optDouble("current_value", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        progressPct = obj.optDouble("progress_pct", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        ownerEmployeeId = obj.optNonNullString("owner_employee_id"),
        ownerName = obj.optNonNullString("owner_name"),
        status = obj.optNonNullString("status", "IN_PROGRESS"),
      )
    }

    val competencies = parseArray(root.optJSONArray("competencies")) { obj ->
      PerformanceCompetency(
        id = obj.optNonNullString("id"),
        competencyCode = obj.optNonNullString("competency_code"),
        title = obj.optNonNullString("title"),
        category = obj.optNonNullString("category", "CORE"),
        definition = obj.optNonNullString("definition"),
        ratingScaleMax = obj.optInt("rating_scale_max", 5),
      )
    }

    val selfAssessments = parseArray(root.optJSONArray("self_assessments")) { obj ->
      SelfAssessmentRecord(
        id = obj.optNonNullString("id"),
        cycleId = obj.optNonNullString("cycle_id"),
        employeeId = obj.optNonNullString("employee_id"),
        employeeName = obj.optNonNullString("employee_name"),
        status = obj.optNonNullString("status", "DRAFT"),
        kpiSummaryScore = obj.optDouble("kpi_summary_score", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        goalAchievementPct = obj.optDouble("goal_achievement_pct", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        competencySelfAvg = obj.optDouble("competency_self_avg", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        comments = obj.optNonNullString("comments"),
        submittedAt = obj.optNullableString("submitted_at"),
      )
    }

    val managerAssessments = parseArray(root.optJSONArray("manager_assessments")) { obj ->
      ManagerAssessmentRecord(
        id = obj.optNonNullString("id"),
        cycleId = obj.optNonNullString("cycle_id"),
        employeeId = obj.optNonNullString("employee_id"),
        employeeName = obj.optNonNullString("employee_name"),
        verifiedManagerEmployeeId = obj.optNonNullString("verified_manager_employee_id"),
        status = obj.optNonNullString("status", "DRAFT"),
        kpiScore = obj.optDouble("kpi_score", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        goalScore = obj.optDouble("goal_score", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        competencyScore = obj.optDouble("competency_score", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        overallScore = obj.optDouble("overall_score", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        managerComments = obj.optNonNullString("manager_comments"),
        submittedAt = obj.optNullableString("submitted_at"),
      )
    }

    val finalRatings = parseArray(root.optJSONArray("final_ratings")) { obj ->
      FinalRatingRecord(
        id = obj.optNonNullString("id"),
        cycleId = obj.optNonNullString("cycle_id"),
        employeeId = obj.optNonNullString("employee_id"),
        employeeName = obj.optNonNullString("employee_name"),
        originalManagerScore = obj.optDouble("original_manager_score", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        finalScore = obj.optDouble("final_score", 0.0).takeUnless(Double::isNaN) ?: 0.0,
        finalRatingBand = obj.optNonNullString("final_rating_band", "MEETS"),
        approvalStatus = obj.optNonNullString("approval_status", "PENDING_APPROVAL"),
        approvedAt = obj.optNullableString("approved_at"),
      )
    }

    val pips = parseArray(root.optJSONArray("pips")) { obj ->
      PipRecord(
        id = obj.optNonNullString("id"),
        employeeId = obj.optNonNullString("employee_id"),
        employeeName = obj.optNonNullString("employee_name"),
        reason = obj.optNonNullString("reason"),
        startDate = obj.optNonNullString("start_date"),
        endDate = obj.optNonNullString("end_date"),
        status = obj.optNonNullString("status", "ACTIVE"),
        extensionCount = obj.optInt("extension_count", 0),
        autoTerminationBlocked = obj.optBoolean("auto_termination_blocked", true),
      )
    }

    val feedbacks = parseArray(root.optJSONArray("feedbacks")) { obj ->
      FeedbackRecord(
        id = obj.optNonNullString("id"),
        recipientEmployeeId = obj.optNonNullString("recipient_employee_id"),
        recipientName = obj.optNonNullString("recipient_name"),
        feedbackType = obj.optNonNullString("feedback_type", "MANAGER"),
        category = obj.optNonNullString("category", "COACHING"),
        message = obj.optNonNullString("message"),
        createdAt = obj.optNonNullString("created_at"),
        acknowledged = obj.optBoolean("acknowledged", false),
      )
    }

    val teamEmployees = parseArray(root.optJSONArray("team_employees")) { obj ->
      TeamEmployeeOption(
        id = obj.optNonNullString("id"),
        fullName = obj.optNonNullString("full_name"),
        departmentId = obj.optNullableString("department_id"),
        branchId = obj.optNullableString("branch_id"),
      )
    }

    val auditLogs = parseArray(root.optJSONArray("audit_logs")) { obj ->
      PerformanceAuditEntry(
        id = obj.optNonNullString("id"),
        entityType = obj.optNonNullString("entity_type"),
        actionType = obj.optNonNullString("action_type"),
        reason = obj.optNonNullString("reason"),
        createdAt = obj.optNonNullString("created_at"),
      )
    }

    val anJson = root.optJSONObject("analytics") ?: JSONObject()
    val analytics = PerformanceAnalyticsSummary(
      totalKpis = anJson.optInt("total_kpis", kpis.size),
      totalGoals = anJson.optInt("total_goals", goals.size),
      completedGoals = anJson.optInt("completed_goals", 0),
      selfSubmittedCount = anJson.optInt("self_submitted_count", 0),
      managerSubmittedCount = anJson.optInt("manager_submitted_count", 0),
      activePipCount = anJson.optInt("active_pip_count", 0),
      avgFinalScore = anJson.optNullableDouble("avg_final_score"),
    )

    return PerformanceHubSnapshot(
      syncedAt = root.optNonNullString("synced_at"),
      activeCycleId = root.optNullableString("active_cycle_id"),
      settings = settings,
      permissions = permissions,
      cycles = cycles,
      kpis = kpis,
      kpiAssignments = assignments,
      goals = goals,
      competencies = competencies,
      selfAssessments = selfAssessments,
      managerAssessments = managerAssessments,
      finalRatings = finalRatings,
      pips = pips,
      feedbacks = feedbacks,
      teamEmployees = teamEmployees,
      auditLogs = auditLogs,
      analytics = analytics,
    )
  }

  private inline fun <T> parseArray(arr: JSONArray?, mapper: (JSONObject) -> T): List<T> {
    if (arr == null || arr.length() == 0) return emptyList()
    return buildList(arr.length()) {
      for (i in 0 until arr.length()) {
        arr.optJSONObject(i)?.let { add(mapper(it)) }
      }
    }
  }
}
