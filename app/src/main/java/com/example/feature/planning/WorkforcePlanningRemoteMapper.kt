package com.example.feature.planning

import org.json.JSONObject

/**
 * Strict JSON mapper mirroring Phase 03E PostgreSQL RPC payloads.
 */
object WorkforcePlanningRemoteMapper {

  private fun JSONObject.optNullableString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key).takeIf { it.isNotBlank() && it != "null" }
  }

  private fun JSONObject.optNullableDouble(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val v = optDouble(key, Double.NaN)
    return if (v.isNaN()) null else v
  }

  private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
    if (raw.isNullOrBlank()) return fallback
    return runCatching { enumValueOf<T>(raw.trim().uppercase()) }.getOrDefault(fallback)
  }

  fun parsePolicy(json: JSONObject?): WorkforcePlanningPolicy? {
    if (json == null) return null
    return WorkforcePlanningPolicy(
      criticalShortagePct = json.optDouble("critical_shortage_pct", -20.0),
      shortagePct = json.optDouble("shortage_pct", -5.0),
      surplusPct = json.optDouble("surplus_pct", 10.0),
      criticalSurplusPct = json.optDouble("critical_surplus_pct", 25.0),
      defaultHoursPerFte = json.optDouble("default_hours_per_fte", 160.0),
      maxWeeklyHours = json.optDouble("max_weekly_hours", 40.0),
      minRestHours = json.optDouble("min_rest_hours", 11.0),
      minForecastHistoryMonths = json.optInt("min_forecast_history_months", 6),
    )
  }

  fun parseDemandPlan(json: JSONObject): WorkforceDemandPlan = WorkforceDemandPlan(
    id = json.optString("id"),
    tenantId = json.optString("tenant_id"),
    planCode = json.optString("plan_code"),
    title = json.optString("title"),
    description = json.optString("description"),
    sourceBasis = json.optString("source_basis"),
    branchId = json.optNullableString("branch_id"),
    departmentId = json.optNullableString("department_id"),
    periodStart = json.optString("period_start"),
    periodEnd = json.optString("period_end"),
    status = parseEnum(json.optNullableString("status"), WorkforcePlanStatus.DRAFT),
    version = json.optInt("version", 1),
    rejectionReason = json.optString("rejection_reason"),
    updatedAt = json.optString("updated_at"),
  )

  fun parseCapacitySnapshot(json: JSONObject): WorkforceCapacitySnapshot = WorkforceCapacitySnapshot(
    id = json.optString("id"),
    periodStart = json.optString("period_start"),
    periodEnd = json.optString("period_end"),
    totalHeadcount = json.optInt("total_headcount", 0),
    availableHeadcount = json.optInt("available_headcount", 0),
    assignedHeadcount = json.optInt("assigned_headcount", 0),
    unavailableHeadcount = json.optInt("unavailable_headcount", 0),
    onApprovedLeaveHeadcount = json.optInt("on_approved_leave_headcount", 0),
    holidayDaysCount = json.optInt("holiday_days_count", 0),
    workingDaysCount = json.optInt("working_days_count", 0),
    availableHours = json.optDouble("available_hours", 0.0),
    assignedHours = json.optDouble("assigned_hours", 0.0),
    fteAvailable = json.optDouble("fte_available", 0.0),
    utilizationPct = json.optDouble("utilization_pct", 0.0),
    computedAt = json.optString("computed_at"),
  )

  fun parseGapAnalysis(json: JSONObject): WorkforceGapAnalysis = WorkforceGapAnalysis(
    id = json.optString("id"),
    planId = json.optNullableString("plan_id"),
    capacitySnapshotId = json.optString("capacity_snapshot_id"),
    periodStart = json.optString("period_start"),
    periodEnd = json.optString("period_end"),
    requiredHeadcount = json.optInt("required_headcount", 0),
    availableHeadcount = json.optInt("available_headcount", 0),
    assignedHeadcount = json.optInt("assigned_headcount", 0),
    headcountGap = json.optInt("headcount_gap", 0),
    requiredHours = json.optDouble("required_hours", 0.0),
    availableHours = json.optDouble("available_hours", 0.0),
    hoursGap = json.optDouble("hours_gap", 0.0),
    gapPct = json.optDouble("gap_pct", 0.0),
    utilizationPct = json.optDouble("utilization_pct", 0.0),
    classification = parseEnum(json.optNullableString("classification"), GapClassification.BALANCED),
    riskLevel = parseEnum(json.optNullableString("risk_level"), PlanningRiskLevel.LOW),
    recommendedAction = json.optString("recommended_action"),
    computedAt = json.optString("computed_at"),
  )

  fun parseOptimizationRun(json: JSONObject): WorkforceOptimizationRun = WorkforceOptimizationRun(
    id = json.optString("id"),
    planId = json.optNullableString("plan_id"),
    gapAnalysisId = json.optNullableString("gap_analysis_id"),
    objectiveFunction = json.optString("objective_function"),
    scoringMethod = json.optString("scoring_method"),
    autoApplyBlocked = json.optBoolean("auto_apply_blocked", true),
    recommendationCount = json.optInt("recommendation_count", 0),
    status = json.optString("status", "COMPLETED"),
    createdAt = json.optString("created_at"),
  )

  fun parseRecommendation(json: JSONObject): WorkforceOptimizationRecommendation = WorkforceOptimizationRecommendation(
    id = json.optString("id"),
    runId = json.optString("run_id"),
    recommendationType = parseEnum(
      json.optNullableString("recommendation_type"),
      OptimizationRecommendationType.CAPACITY_IMBALANCE,
    ),
    impactHeadcount = json.optInt("impact_headcount", 0),
    score = json.optDouble("score", 0.0),
    rationale = json.optString("rationale"),
    requiresApproval = json.optBoolean("requires_approval", true),
    reviewStatus = json.optString("review_status", "PROPOSED"),
  )

  fun parseScenario(json: JSONObject): WorkforcePlanningScenario = WorkforcePlanningScenario(
    id = json.optString("id"),
    scenarioCode = json.optString("scenario_code"),
    name = json.optString("name"),
    scenarioType = parseEnum(json.optNullableString("scenario_type"), WorkforceScenarioType.EXISTING),
    isScenarioOnly = json.optBoolean("is_scenario_only", true),
    periodStart = json.optString("period_start"),
    periodEnd = json.optString("period_end"),
    baselineHeadcount = json.optInt("baseline_headcount", 0),
    projectedRequiredHeadcount = json.optInt("projected_required_headcount", 0),
    projectedAvailableHeadcount = json.optInt("projected_available_headcount", 0),
    projectedGap = json.optInt("projected_gap", 0),
    additionalHireEstimate = json.optInt("additional_hire_estimate", 0),
    status = json.optString("status", "DRAFT"),
    notes = json.optString("notes"),
  )

  fun parseForecast(json: JSONObject): WorkforceForecast = WorkforceForecast(
    id = json.optString("id"),
    horizonMonths = json.optInt("horizon_months", 3),
    method = json.optString("method", "INSUFFICIENT_HISTORY"),
    historyPointsCount = json.optInt("history_points_count", 0),
    dataCompletenessPct = json.optDouble("data_completeness_pct", 0.0),
    status = parseEnum(json.optNullableString("status"), ForecastStatus.INSUFFICIENT_DATA),
    predictedHeadcount = json.optNullableDouble("predicted_headcount"),
    confidenceLevel = json.optString("confidence_level", "NONE"),
    missingDataNote = json.optString("missing_data_note"),
    createdAt = json.optString("created_at"),
  )

  fun parseApproval(json: JSONObject): WorkforcePlanApproval = WorkforcePlanApproval(
    id = json.optString("id"),
    entityType = json.optString("entity_type"),
    entityId = json.optString("entity_id"),
    decision = json.optString("decision"),
    reason = json.optString("reason"),
    decidedAt = json.optString("decided_at"),
  )

  fun parseEvent(json: JSONObject): WorkforcePlanningEvent = WorkforcePlanningEvent(
    id = json.optString("id"),
    eventType = json.optString("event_type"),
    entityType = json.optString("entity_type"),
    recordedAt = json.optString("recorded_at"),
  )

  fun parseBootstrap(json: JSONObject): WorkforcePlanningBootstrapSnapshot {
    fun <T> mapArray(key: String, mapper: (JSONObject) -> T): List<T> {
      val arr = json.optJSONArray(key) ?: return emptyList()
      return List(arr.length()) { idx -> mapper(arr.getJSONObject(idx)) }
    }
    return WorkforcePlanningBootstrapSnapshot(
      syncedAtIso = json.optString("synced_at"),
      canManage = json.optBoolean("can_manage", false),
      canApprove = json.optBoolean("can_approve", false),
      canPublish = json.optBoolean("can_publish", false),
      policy = parsePolicy(json.optJSONObject("policy")),
      demandPlans = mapArray("demand_plans", ::parseDemandPlan),
      capacitySnapshots = mapArray("capacity_snapshots", ::parseCapacitySnapshot),
      gapAnalyses = mapArray("gap_analyses", ::parseGapAnalysis),
      optimizationRuns = mapArray("optimization_runs", ::parseOptimizationRun),
      recommendations = mapArray("recommendations", ::parseRecommendation),
      scenarios = mapArray("scenarios", ::parseScenario),
      forecasts = mapArray("forecasts", ::parseForecast),
      approvals = mapArray("approvals", ::parseApproval),
      events = mapArray("events", ::parseEvent),
    )
  }
}
