package com.example.feature.intelligence

import org.json.JSONArray
import org.json.JSONObject

object IntelligenceRemoteMapper {
  private fun optNullableString(obj: JSONObject?, key: String): String? {
    if (obj == null || !obj.has(key) || obj.isNull(key)) return null
    val raw = obj.optString(key, "").trim()
    return if (raw.isEmpty() || raw.equals("null", ignoreCase = true)) null else raw
  }

  private fun optNullableDouble(obj: JSONObject?, key: String): Double? {
    if (obj == null || !obj.has(key) || obj.isNull(key)) return null
    val v = obj.optDouble(key, Double.NaN)
    return if (v.isNaN() || v.isInfinite()) null else v
  }

  private fun optNullableInt(obj: JSONObject?, key: String): Int? {
    if (obj == null || !obj.has(key) || obj.isNull(key)) return null
    val raw = obj.opt(key)
    return when (raw) {
      is Number -> raw.toInt()
      is String -> raw.trim().toIntOrNull()
      else -> null
    }
  }

  private fun parseCountSlices(arr: JSONArray?): List<CountSlice> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { idx ->
      val o = arr.optJSONObject(idx) ?: return@mapNotNull null
      CountSlice(
        label = optNullableString(o, "label") ?: "Lainnya",
        count = o.optInt("count", 0),
      )
    }
  }

  private fun parseFilterOptions(arr: JSONArray?): List<FilterOption> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { idx ->
      val o = arr.optJSONObject(idx) ?: return@mapNotNull null
      val id = optNullableString(o, "id") ?: return@mapNotNull null
      FilterOption(id = id, name = optNullableString(o, "name") ?: id)
    }
  }

  fun parseDashboard(root: JSONObject): IntelligenceDashboardSnapshot {
    val ovJson = root.optJSONObject("overview")
    val overview = OverviewSection(
      totalActive = ovJson?.optInt("total_active", 0) ?: 0,
      newHires = ovJson?.optInt("new_hires", 0) ?: 0,
      exitsTotal = optNullableInt(ovJson, "exits_total"),
      netGrowth = ovJson?.optInt("net_growth", 0) ?: 0,
      netGrowthPct = optNullableDouble(ovJson, "net_growth_pct"),
      openingHeadcount = ovJson?.optInt("opening_headcount", 0) ?: 0,
      closingHeadcount = ovJson?.optInt("closing_headcount", 0) ?: 0,
      privacySuppressed = ovJson?.optBoolean("privacy_suppressed", false) ?: false,
      byDepartment = parseCountSlices(ovJson?.optJSONArray("by_department")),
      byBranch = parseCountSlices(ovJson?.optJSONArray("by_branch")),
      byEmploymentType = parseCountSlices(ovJson?.optJSONArray("by_employment_type")),
      byJobLevel = parseCountSlices(ovJson?.optJSONArray("by_job_level")),
      byDivision = parseCountSlices(ovJson?.optJSONArray("by_division")),
    )

    val mvJson = root.optJSONObject("movements")
    val trendsArr = mvJson?.optJSONArray("monthly_trends")
    val monthlyTrends = if (trendsArr == null) emptyList() else (0 until trendsArr.length()).mapNotNull { i ->
      val o = trendsArr.optJSONObject(i) ?: return@mapNotNull null
      MonthlyTrendPoint(
        periodLabel = optNullableString(o, "period_label") ?: return@mapNotNull null,
        activeHeadcount = o.optInt("active_headcount", 0),
        newHires = o.optInt("new_hires", 0),
        exitsCount = optNullableInt(o, "exits_count"),
        internalMovements = o.optInt("internal_movements", 0),
      )
    }
    val movements = MovementSection(
      turnoverRatePct = optNullableDouble(mvJson, "turnover_rate_pct"),
      voluntaryTurnoverPct = optNullableDouble(mvJson, "voluntary_turnover_pct"),
      involuntaryTurnoverPct = optNullableDouble(mvJson, "involuntary_turnover_pct"),
      retentionRatePct = optNullableDouble(mvJson, "retention_rate_pct"),
      newHireRetentionPct = optNullableDouble(mvJson, "new_hire_retention_pct"),
      internalMobilityCount = mvJson?.optInt("internal_mobility_count", 0) ?: 0,
      promotionCount = mvJson?.optInt("promotion_count", 0) ?: 0,
      promotionRatePct = optNullableDouble(mvJson, "promotion_rate_pct"),
      avgTenureMonths = mvJson?.optDouble("avg_tenure_months", 0.0) ?: 0.0,
      privacySuppressed = mvJson?.optBoolean("privacy_suppressed", false) ?: false,
      monthlyTrends = monthlyTrends,
    )

    val attJson = root.optJSONObject("attendance")
    val deptAttArr = attJson?.optJSONArray("department_comparison")
    val deptAtt = if (deptAttArr == null) emptyList() else (0 until deptAttArr.length()).mapNotNull { i ->
      val o = deptAttArr.optJSONObject(i) ?: return@mapNotNull null
      DeptAttendanceSlice(
        label = optNullableString(o, "label") ?: "Lainnya",
        presentCount = o.optInt("present_cnt", 0),
        totalCount = o.optInt("total_cnt", 0),
        lateCount = o.optInt("late_cnt", 0),
      )
    }
    val attendance = AttendanceSection(
      attendanceRatePct = optNullableDouble(attJson, "attendance_rate_pct"),
      punctualityRatePct = optNullableDouble(attJson, "punctuality_rate_pct"),
      lateRatePct = optNullableDouble(attJson, "late_rate_pct"),
      absenceRatePct = optNullableDouble(attJson, "absence_rate_pct"),
      overtimeHoursTotal = attJson?.optDouble("overtime_hours_total", 0.0) ?: 0.0,
      overtimeHoursPerEmployee = attJson?.optDouble("overtime_hours_per_employee", 0.0) ?: 0.0,
      leaveUtilizationPct = optNullableDouble(attJson, "leave_utilization_pct"),
      scheduleCoveragePct = optNullableDouble(attJson, "schedule_coverage_pct"),
      departmentComparison = deptAtt,
    )

    val perfJson = root.optJSONObject("performance")
    val performance = PerformanceSection(
      activeCyclesCount = perfJson?.optInt("active_cycles_count", 0) ?: 0,
      ratedCount = perfJson?.optInt("rated_count", 0) ?: 0,
      approvedRatingsCount = perfJson?.optInt("approved_ratings_count", 0) ?: 0,
      completionRatePct = optNullableDouble(perfJson, "completion_rate_pct"),
      avgFinalScore = optNullableDouble(perfJson, "avg_final_score"),
      kpiAssignmentsCount = perfJson?.optInt("kpi_assignments_count", 0) ?: 0,
      activePipCount = optNullableInt(perfJson, "active_pip_count"),
      ratingDistribution = parseCountSlices(perfJson?.optJSONArray("rating_distribution")),
    )

    val talJson = root.optJSONObject("talent")
    val talent = TalentSection(
      lndEnrollmentsTotal = talJson?.optInt("lnd_enrollments_total", 0) ?: 0,
      lndCompletedTotal = talJson?.optInt("lnd_completed_total", 0) ?: 0,
      lndCompletionRatePct = optNullableDouble(talJson, "lnd_completion_rate_pct"),
      certificationsVerified = talJson?.optInt("certifications_verified", 0) ?: 0,
      certificationsExpiring30d = talJson?.optInt("certifications_expiring_30d", 0) ?: 0,
      careerActiveProgressions = talJson?.optInt("career_active_progressions", 0) ?: 0,
      internalMobilityApplications = talJson?.optInt("internal_mobility_applications", 0) ?: 0,
      successionApprovedPlans = talJson?.optInt("succession_approved_plans", 0) ?: 0,
      successionReadyCandidates = talJson?.optInt("succession_ready_candidates", 0) ?: 0,
      engagementRespondents = talJson?.optInt("engagement_respondents", 0) ?: 0,
      engagementScoreAvg = optNullableDouble(talJson, "engagement_score_avg"),
      enpsScore = optNullableDouble(talJson, "enps_score"),
      engagementPrivacySuppressed = talJson?.optBoolean("engagement_privacy_suppressed", false) ?: false,
      erCasesTotal = optNullableInt(talJson, "er_cases_total"),
      erCasesOpen = optNullableInt(talJson, "er_cases_open"),
      erPrivacySuppressed = talJson?.optBoolean("er_privacy_suppressed", false) ?: false,
      complianceScorePct = optNullableDouble(talJson, "compliance_score_pct"),
      complianceOverdueCount = talJson?.optInt("compliance_overdue_count", 0) ?: 0,
      complianceOpenCapaCount = talJson?.optInt("compliance_open_capa_count", 0) ?: 0,
    )

    val costJson = root.optJSONObject("cost")
    val deptCostArr = costJson?.optJSONArray("by_department")
    val deptCost = if (deptCostArr == null) emptyList() else (0 until deptCostArr.length()).mapNotNull { i ->
      val o = deptCostArr.optJSONObject(i) ?: return@mapNotNull null
      DeptCostSlice(
        label = optNullableString(o, "label") ?: "Lainnya",
        itemCount = o.optInt("item_count", 0),
        totalSpend = o.optDouble("total_spend", 0.0),
      )
    }
    val spendTrendArr = costJson?.optJSONArray("spend_trend")
    val spendTrend = if (spendTrendArr == null) emptyList() else (0 until spendTrendArr.length()).mapNotNull { i ->
      val o = spendTrendArr.optJSONObject(i) ?: return@mapNotNull null
      SpendTrendSlice(
        label = optNullableString(o, "label") ?: return@mapNotNull null,
        spend = o.optDouble("spend", 0.0),
      )
    }
    val cost = CostSection(
      costAccessGranted = costJson?.optBoolean("cost_access_granted", false) ?: false,
      restrictedNotice = optNullableString(costJson, "restricted_notice") ?: "",
      payrollRunsIncluded = costJson?.optInt("payroll_runs_included", 0) ?: 0,
      totalGrossSpend = optNullableDouble(costJson, "total_gross_spend"),
      totalNetSpend = optNullableDouble(costJson, "total_net_spend"),
      totalEmployerBpjs = optNullableDouble(costJson, "total_employer_bpjs"),
      totalOvertimeSpend = optNullableDouble(costJson, "total_overtime_spend"),
      costPerActiveEmployee = optNullableDouble(costJson, "cost_per_active_employee"),
      overtimeCostRatioPct = optNullableDouble(costJson, "overtime_cost_ratio_pct"),
      privacySuppressed = costJson?.optBoolean("privacy_suppressed", false) ?: false,
      byDepartment = deptCost,
      spendTrend = spendTrend,
    )

    val fcJson = root.optJSONObject("forecasts")
    val runsArr = fcJson?.optJSONArray("runs")
    val forecastRuns = if (runsArr == null) emptyList() else (0 until runsArr.length()).mapNotNull { i ->
      val o = runsArr.optJSONObject(i) ?: return@mapNotNull null
      val ptsArr = o.optJSONArray("results")
      val pts = if (ptsArr == null) emptyList() else (0 until ptsArr.length()).mapNotNull { j ->
        val p = ptsArr.optJSONObject(j) ?: return@mapNotNull null
        ForecastPoint(
          stepIndex = p.optInt("step_index", j + 1),
          targetPeriodLabel = optNullableString(p, "target_period_label") ?: "",
          predictedValue = p.optDouble("predicted_value", 0.0),
          lowerBound = p.optDouble("lower_bound", 0.0),
          upperBound = p.optDouble("upper_bound", 0.0),
        )
      }
      val assArr = o.optJSONArray("assumptions")
      val assumptions = if (assArr == null) emptyList() else (0 until assArr.length()).mapNotNull { j ->
        val a = assArr.optJSONObject(j) ?: return@mapNotNull null
        ForecastAssumption(
          assumptionKey = optNullableString(a, "assumption_key") ?: "",
          assumptionText = optNullableString(a, "assumption_text") ?: "",
          isManualEntry = a.optBoolean("is_manual_entry", false),
        )
      }
      ForecastRunItem(
        id = optNullableString(o, "id") ?: return@mapNotNull null,
        metricCode = ForecastMetricCode.fromCode(optNullableString(o, "metric_code")),
        horizonMonths = o.optInt("horizon_months", 6),
        method = ForecastMethod.fromCode(optNullableString(o, "method")),
        historyPointsCount = o.optInt("history_points_count", 0),
        hasSufficientData = o.optBoolean("has_sufficient_data", false),
        backtestMae = optNullableDouble(o, "backtest_mae"),
        baselineMae = optNullableDouble(o, "baseline_mae"),
        limitations = optNullableString(o, "limitations") ?: "",
        calculatedAt = optNullableString(o, "calculated_at") ?: "",
        results = pts,
        assumptions = assumptions,
      )
    }
    val forecasts = ForecastSection(
      monthlyHistoryPoints = fcJson?.optInt("monthly_history_points", 0) ?: 0,
      minHistoryRequired = fcJson?.optInt("min_history_required", 3) ?: 3,
      hasSufficientHistory = fcJson?.optBoolean("has_sufficient_history", false) ?: false,
      runs = forecastRuns,
    )

    val scArr = root.optJSONArray("scenarios")
    val scenarios = if (scArr == null) emptyList() else (0 until scArr.length()).mapNotNull { i ->
      val o = scArr.optJSONObject(i) ?: return@mapNotNull null
      val chArr = o.optJSONArray("changes")
      val changes = if (chArr == null) emptyList() else (0 until chArr.length()).mapNotNull { j ->
        val c = chArr.optJSONObject(j) ?: return@mapNotNull null
        ScenarioChangeItem(
          changeType = optNullableString(c, "change_type") ?: "",
          changeValue = c.optDouble("change_value", 0.0),
          note = optNullableString(c, "note") ?: "",
        )
      }
      ScenarioItem(
        id = optNullableString(o, "id") ?: return@mapNotNull null,
        scenarioName = optNullableString(o, "scenario_name") ?: "",
        planningPeriod = optNullableString(o, "planning_period") ?: "",
        departmentId = optNullableString(o, "department_id"),
        isSimulationOnly = o.optBoolean("is_simulation_only", true),
        baselineHeadcount = o.optInt("baseline_headcount", 0),
        projectedHeadcount = o.optInt("projected_headcount", 0),
        baselineMonthlyCost = optNullableDouble(o, "baseline_monthly_cost"),
        projectedMonthlyCost = optNullableDouble(o, "projected_monthly_cost"),
        currencyCode = optNullableString(o, "currency_code") ?: "IDR",
        createdAt = optNullableString(o, "created_at") ?: "",
        changes = changes,
      )
    }

    val insArr = root.optJSONArray("insights")
    val insights = if (insArr == null) emptyList() else (0 until insArr.length()).mapNotNull { i ->
      val o = insArr.optJSONObject(i) ?: return@mapNotNull null
      RiskInsightItem(
        id = optNullableString(o, "id") ?: return@mapNotNull null,
        insightCode = optNullableString(o, "insight_code") ?: "",
        sourceModule = optNullableString(o, "source_module") ?: "",
        severity = optNullableString(o, "severity") ?: "INFO",
        title = optNullableString(o, "title") ?: "",
        explanation = optNullableString(o, "explanation") ?: "",
        metricKey = optNullableString(o, "metric_key") ?: "",
        metricValue = optNullableDouble(o, "metric_value"),
        thresholdValue = optNullableDouble(o, "threshold_value"),
        unit = optNullableString(o, "unit") ?: "",
        periodStart = optNullableString(o, "period_start") ?: "",
        periodEnd = optNullableString(o, "period_end") ?: "",
        dataSource = optNullableString(o, "data_source") ?: "",
        status = optNullableString(o, "status") ?: "ACTIVE",
        actionStatus = InsightActionStatus.fromCode(optNullableString(o, "action_status")),
        assignedEmployeeId = optNullableString(o, "assigned_employee_id"),
        assignedEmployeeName = optNullableString(o, "assigned_employee_name"),
        actionPlan = optNullableString(o, "action_plan") ?: "",
        dueDate = optNullableString(o, "due_date"),
        followUpNote = optNullableString(o, "follow_up_note") ?: "",
        resolutionNote = optNullableString(o, "resolution_note") ?: "",
      )
    }

    val fmJson = root.optJSONObject("filters_meta")
    val filtersMeta = IntelligenceFiltersMeta(
      branches = parseFilterOptions(fmJson?.optJSONArray("branches")),
      departments = parseFilterOptions(fmJson?.optJSONArray("departments")),
      divisions = parseFilterOptions(fmJson?.optJSONArray("divisions")),
      jobLevels = parseFilterOptions(fmJson?.optJSONArray("job_levels")),
    )

    val pJson = root.optJSONObject("permissions")
    val permissions = IntelligencePermissions(
      canViewDashboard = pJson?.optBoolean("can_view_dashboard", false) ?: false,
      canViewCompany = pJson?.optBoolean("can_view_company", false) ?: false,
      canViewCostAggregate = pJson?.optBoolean("can_view_cost_aggregate", false) ?: false,
      canRunForecast = pJson?.optBoolean("can_run_forecast", false) ?: false,
      canManageScenario = pJson?.optBoolean("can_manage_scenario", false) ?: false,
      canManageDecision = pJson?.optBoolean("can_manage_decision", false) ?: false,
      canExport = pJson?.optBoolean("can_export", false) ?: false,
      canManageSettings = pJson?.optBoolean("can_manage_settings", false) ?: false,
    )

    val sJson = root.optJSONObject("settings")
    val settings = IntelligenceSettings(
      smallGroupMinSize = sJson?.optInt("small_group_min_size", 5) ?: 5,
      minForecastHistoryMonths = sJson?.optInt("min_forecast_history_months", 3) ?: 3,
      attendanceRiskPctThreshold = sJson?.optDouble("attendance_risk_pct_threshold", 90.0) ?: 90.0,
      overtimeRiskHoursThreshold = sJson?.optDouble("overtime_risk_hours_threshold", 40.0) ?: 40.0,
      attritionRiskPctThreshold = sJson?.optDouble("attrition_risk_pct_threshold", 5.0) ?: 5.0,
      complianceRiskPctThreshold = sJson?.optDouble("compliance_risk_pct_threshold", 80.0) ?: 80.0,
    )

    return IntelligenceDashboardSnapshot(
      periodStart = optNullableString(root, "period_start") ?: "",
      periodEnd = optNullableString(root, "period_end") ?: "",
      scopeLevel = optNullableString(root, "scope_level") ?: "TEAM",
      roleCode = optNullableString(root, "role_code") ?: "",
      smallGroupMinSize = root.optInt("small_group_min_size", 5),
      minForecastHistoryMonths = root.optInt("min_forecast_history_months", 3),
      computedAt = optNullableString(root, "computed_at") ?: "",
      overview = overview,
      movements = movements,
      attendance = attendance,
      performance = performance,
      talent = talent,
      cost = cost,
      forecasts = forecasts,
      scenarios = scenarios,
      insights = insights,
      filtersMeta = filtersMeta,
      assigneeOptions = parseFilterOptions(root.optJSONArray("assignee_options")),
      permissions = permissions,
      settings = settings,
    )
  }
}
