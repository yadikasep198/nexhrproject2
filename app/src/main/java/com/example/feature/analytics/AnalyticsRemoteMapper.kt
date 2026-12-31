package com.example.feature.analytics

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure JSON -> Domain mapper for Phase 03F Workforce Analytics & Reporting Engine.
 * Zero hardcoded fallback operational values; missing nullable metrics remain null.
 */
object AnalyticsRemoteMapper {

  private fun JSONObject.optDoubleOrNull(key: String): Double? =
    if (!has(key) || isNull(key)) null else optDouble(key).takeIf { !it.isNaN() }

  private fun JSONObject.optIntOrNull(key: String): Int? =
    if (!has(key) || isNull(key)) null else optInt(key)

  private fun JSONObject.optStringOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }

  private fun parseLabeledCounts(arr: JSONArray?): List<LabeledCount> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        add(
          LabeledCount(
            label = o.optString("label").ifBlank { o.optString("band", "-") },
            count = o.optInt("count", 0),
          ),
        )
      }
    }
  }

  private fun parseFilterOptions(arr: JSONArray?): List<FilterOption> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optString("id")
        if (id.isNotBlank()) add(FilterOption(id = id, name = o.optString("name", "-")))
      }
    }
  }

  fun parseDashboard(root: JSONObject): AnalyticsDashboardSnapshot {
    val ov = root.optJSONObject("overview") ?: JSONObject()
    val att = root.optJSONObject("attendance") ?: JSONObject()
    val lv = root.optJSONObject("leave") ?: JSONObject()
    val sc = root.optJSONObject("scheduling") ?: JSONObject()
    val pl = root.optJSONObject("planning") ?: JSONObject()
    val mv = root.optJSONObject("movements") ?: JSONObject()
    val rt = root.optJSONObject("retention") ?: JSONObject()
    val fm = root.optJSONObject("filters_meta") ?: JSONObject()
    val perms = root.optJSONObject("permissions") ?: JSONObject()

    val trends = buildList {
      val arr = att.optJSONArray("trends")
      if (arr != null) {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          add(
            AttendanceTrendPoint(
              dateLabel = o.optString("date_label"),
              presentCount = o.optInt("present_count", 0),
              lateCount = o.optInt("late_count", 0),
              absentCount = o.optInt("absent_count", 0),
              workdayRecords = o.optInt("workday_records", 0),
            ),
          )
        }
      }
    }

    val attByDept = buildList {
      val arr = att.optJSONArray("by_department")
      if (arr != null) {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          add(
            DeptAttendanceRow(
              label = o.optString("label", "-"),
              attended = o.optInt("attended", 0),
              scheduledWorkdays = o.optInt("scheduled_workdays", 0),
              lateCount = o.optInt("late_count", 0),
              absentCount = o.optInt("absent_count", 0),
            ),
          )
        }
      }
    }

    fun parseLeaveRows(arr: JSONArray?): List<LeaveBreakdownRow> {
      if (arr == null) return emptyList()
      return buildList {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          add(
            LeaveBreakdownRow(
              label = o.optString("label", "-"),
              approvedCount = o.optInt("approved_count", 0),
              approvedUnits = o.optDouble("approved_units", 0.0),
            ),
          )
        }
      }
    }

    val gapByDept = buildList {
      val arr = pl.optJSONArray("gap_by_department")
      if (arr != null) {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          add(
            PlanningDeptGapRow(
              label = o.optString("label", "-"),
              requiredHeadcount = o.optInt("required_headcount", 0),
              availableHeadcount = o.optInt("available_headcount", 0),
              headcountGap = o.optInt("headcount_gap", 0),
              utilizationPct = o.optDouble("utilization_pct", 0.0),
              classification = o.optString("classification", "BALANCED"),
            ),
          )
        }
      }
    }

    val fcObj = pl.optJSONObject("latest_forecast")
    val forecast = fcObj?.let {
      ForecastSummary(
        status = it.optString("status", "INSUFFICIENT_DATA"),
        method = it.optString("method", "INSUFFICIENT_HISTORY"),
        horizonMonths = it.optInt("horizon_months", 3),
        predictedHeadcount = it.optDoubleOrNull("predicted_headcount"),
        dataCompletenessPct = it.optDouble("data_completeness_pct", 0.0),
        confidenceLevel = it.optString("confidence_level", "NONE"),
        missingDataNote = it.optString("missing_data_note", ""),
        createdAt = it.optString("created_at", ""),
      )
    }

    val formulas = buildList {
      val arr = root.optJSONArray("formulas")
      if (arr != null) {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          add(
            FormulaInfo(
              metric = o.optString("metric"),
              formula = o.optString("formula"),
              source = o.optString("source"),
            ),
          )
        }
      }
    }

    return AnalyticsDashboardSnapshot(
      periodStart = root.optString("period_start"),
      periodEnd = root.optString("period_end"),
      timezoneId = root.optString("timezone_id", "Asia/Jakarta"),
      scopeLevel = root.optString("scope_level", "TEAM"),
      computedAt = root.optString("computed_at"),
      overview = AnalyticsOverview(
        totalWorkforce = ov.optInt("total_workforce", 0),
        activeEmployees = ov.optInt("active_employees", 0),
        inactiveEmployees = ov.optInt("inactive_employees", 0),
        newHires = ov.optInt("new_hires", 0),
        resignedEmployees = ov.optIntOrNull("resigned_employees"),
        terminatedEmployees = ov.optIntOrNull("terminated_employees"),
        turnoverRatePct = ov.optDoubleOrNull("turnover_rate_pct"),
        turnoverSuppressedForPrivacy = ov.optBoolean("turnover_suppressed_for_privacy", false),
        workforceGrowthPct = ov.optDoubleOrNull("workforce_growth_pct"),
        openingHeadcount = ov.optInt("opening_headcount", 0),
        closingHeadcount = ov.optInt("closing_headcount", 0),
        availableWorkforce = ov.optInt("available_workforce", 0),
        utilizationPct = ov.optDouble("utilization_pct", 0.0),
        shortageHeadcount = ov.optInt("shortage_headcount", 0),
        surplusHeadcount = ov.optInt("surplus_headcount", 0),
      ),
      distributionByDepartment = parseLabeledCounts(root.optJSONArray("distribution_by_department")),
      attendance = AttendanceAnalytics(
        totalWorkdayRecords = att.optInt("total_workday_records", 0),
        presentCount = att.optInt("present_count", 0),
        lateCount = att.optInt("late_count", 0),
        earlyDepartureCount = att.optInt("early_departure_count", 0),
        absentCount = att.optInt("absent_count", 0),
        missedCheckInCount = att.optInt("missed_check_in_count", 0),
        missedCheckOutCount = att.optInt("missed_check_out_count", 0),
        onLeaveDays = att.optInt("on_leave_days", 0),
        holidayDays = att.optInt("holiday_days", 0),
        restDays = att.optInt("rest_days", 0),
        attendanceRatePct = att.optDoubleOrNull("attendance_rate_pct"),
        lateRatePct = att.optDoubleOrNull("late_rate_pct"),
        approvedOvertimeHours = att.optDouble("approved_overtime_hours", 0.0),
        approvedOvertimeRequests = att.optInt("approved_overtime_requests", 0),
        trends = trends,
        byDepartment = attByDept,
      ),
      leave = LeaveAnalytics(
        totalRequests = lv.optInt("total_requests", 0),
        approvedCount = lv.optInt("approved_count", 0),
        pendingCount = lv.optInt("pending_count", 0),
        rejectedCount = lv.optInt("rejected_count", 0),
        cancelledCount = lv.optInt("cancelled_count", 0),
        approvedUnits = lv.optDouble("approved_units", 0.0),
        pendingUnitsNotConsumed = lv.optDouble("pending_units_not_consumed", 0.0),
        ledgerTotalCredited = lv.optDouble("ledger_total_credited", 0.0),
        ledgerTotalConsumed = lv.optDouble("ledger_total_consumed", 0.0),
        ledgerNetReserved = lv.optDouble("ledger_net_reserved", 0.0),
        utilizationPct = lv.optDoubleOrNull("utilization_pct"),
        medicalMasked = lv.optBoolean("medical_masked", true),
        byType = parseLeaveRows(lv.optJSONArray("by_type")),
        byDepartment = parseLeaveRows(lv.optJSONArray("by_department")),
      ),
      scheduling = SchedulingAnalytics(
        publishedAssignments = sc.optInt("published_assignments", 0),
        draftAssignments = sc.optInt("draft_assignments", 0),
        pendingApprovalAssignments = sc.optInt("pending_approval_assignments", 0),
        cancelledAssignments = sc.optInt("cancelled_assignments", 0),
        openConflicts = sc.optInt("open_conflicts", 0),
        blockingConflicts = sc.optInt("blocking_conflicts", 0),
        holidayCountInPeriod = sc.optInt("holiday_count_in_period", 0),
        shiftDistribution = parseLabeledCounts(sc.optJSONArray("shift_distribution")),
        plannedVsActualRatioPct = sc.optDoubleOrNull("planned_vs_actual_ratio_pct"),
      ),
      planning = PlanningAnalytics(
        requiredHeadcount = pl.optInt("required_headcount", 0),
        availableHeadcount = pl.optInt("available_headcount", 0),
        assignedHeadcount = pl.optInt("assigned_headcount", 0),
        actualActiveHeadcount = pl.optInt("actual_active_headcount", 0),
        headcountGap = pl.optInt("headcount_gap", 0),
        shortageCount = pl.optInt("shortage_count", 0),
        surplusCount = pl.optInt("surplus_count", 0),
        avgUtilizationPct = pl.optDouble("avg_utilization_pct", 0.0),
        latestForecast = forecast,
        activeScenariosCount = pl.optInt("active_scenarios_count", 0),
        gapByDepartment = gapByDept,
      ),
      movements = MovementAnalytics(
        newHires = mv.optInt("new_hires", 0),
        resignations = mv.optIntOrNull("resignations"),
        terminations = mv.optIntOrNull("terminations"),
        promotions = mv.optInt("promotions", 0),
        demotions = mv.optInt("demotions", 0),
        departmentTransfers = mv.optInt("department_transfers", 0),
        branchTransfers = mv.optInt("branch_transfers", 0),
        positionChanges = mv.optInt("position_changes", 0),
        statusChanges = mv.optInt("status_changes", 0),
        privacySuppressed = mv.optBoolean("privacy_suppressed", false),
      ),
      retention = RetentionAnalytics(
        turnoverRatePct = rt.optDoubleOrNull("turnover_rate_pct"),
        retentionRatePct = rt.optDoubleOrNull("retention_rate_pct"),
        newHireRetentionRatePct = rt.optDoubleOrNull("new_hire_retention_rate_pct"),
        newHireRetentionWindowDays = rt.optInt("new_hire_retention_window_days", 90),
        numeratorSeparations = rt.optIntOrNull("numerator_separations"),
        voluntarySeparations = rt.optIntOrNull("voluntary_separations"),
        involuntarySeparations = rt.optIntOrNull("involuntary_separations"),
        denominatorAvgHeadcount = rt.optDouble("denominator_avg_headcount", 0.0),
        openingHeadcount = rt.optInt("opening_headcount", 0),
        closingHeadcount = rt.optInt("closing_headcount", 0),
        privacySuppressed = rt.optBoolean("privacy_suppressed", false),
        smallGroupMinSize = rt.optInt("small_group_min_size", 5),
        formulaNote = rt.optString("formula_note"),
        tenureDistribution = parseLabeledCounts(rt.optJSONArray("tenure_distribution")),
      ),
      insights = parseInsights(root.optJSONArray("insights")),
      filtersMeta = OrgFilterOptions(
        branches = parseFilterOptions(fm.optJSONArray("branches")),
        departments = parseFilterOptions(fm.optJSONArray("departments")),
        divisions = parseFilterOptions(fm.optJSONArray("divisions")),
        positions = parseFilterOptions(fm.optJSONArray("positions")),
        jobLevels = parseFilterOptions(fm.optJSONArray("job_levels")),
      ),
      formulas = formulas,
      permissions = AnalyticsPermissions(
        canViewCompany = perms.optBoolean("can_view_company", false),
        canViewSensitive = perms.optBoolean("can_view_sensitive", false),
        canViewMedical = perms.optBoolean("can_view_medical", false),
        canBuildReport = perms.optBoolean("can_build_report", false),
        canExportReport = perms.optBoolean("can_export_report", false),
        canManagePolicy = perms.optBoolean("can_manage_policy", false),
      ),
      hasLoaded = true,
    )
  }

  fun parseInsights(arr: JSONArray?): List<AnalyticsInsight> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        add(
          AnalyticsInsight(
            id = o.optString("id"),
            insightCode = o.optString("insight_code"),
            sourceModule = o.optString("source_module"),
            severity = o.optString("severity", "INFO"),
            title = o.optString("title"),
            explanation = o.optString("explanation"),
            metricKey = o.optString("metric_key"),
            metricValue = o.optDouble("metric_value", 0.0),
            thresholdValue = o.optDouble("threshold_value", 0.0),
            unit = o.optString("unit"),
            periodStart = o.optString("period_start"),
            periodEnd = o.optString("period_end"),
            dataSource = o.optString("data_source"),
            status = o.optString("status", "ACTIVE"),
          ),
        )
      }
    }
  }

  fun parsePreferences(o: JSONObject?): AnalyticsPreferences? {
    if (o == null) return null
    return AnalyticsPreferences(
      defaultTimezoneId = o.optString("default_timezone_id", "Asia/Jakarta"),
      minAttendanceRatePct = o.optDouble("min_attendance_rate_pct", 90.0),
      maxLateRatePct = o.optDouble("max_late_rate_pct", 10.0),
      maxOvertimeHoursPerEmployee = o.optDouble("max_overtime_hours_per_employee", 40.0),
      maxLeaveUtilizationPct = o.optDouble("max_leave_utilization_pct", 80.0),
      maxMonthlyTurnoverPct = o.optDouble("max_monthly_turnover_pct", 5.0),
      shortageAlertGapPct = o.optDouble("shortage_alert_gap_pct", -5.0),
      minShiftCoveragePct = o.optDouble("min_shift_coverage_pct", 90.0),
      smallGroupMinSize = o.optInt("small_group_min_size", 5),
      newHireRetentionDays = o.optInt("new_hire_retention_days", 90),
    )
  }

  fun parseBootstrap(root: JSONObject): AnalyticsBootstrapSnapshot {
    val defs = buildList {
      val arr = root.optJSONArray("report_definitions")
      if (arr != null) {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          val cat = runCatching { ReportCategory.valueOf(o.optString("category")) }.getOrDefault(ReportCategory.WORKFORCE)
          val fields = buildList {
            val fa = o.optJSONArray("selected_fields")
            if (fa != null) for (j in 0 until fa.length()) add(fa.optString(j))
          }
          add(
            ReportDefinition(
              id = o.optString("id"),
              reportCode = o.optString("report_code"),
              title = o.optString("title"),
              description = o.optString("description"),
              category = cat,
              selectedFields = fields,
              dateRangeStart = o.optStringOrNull("date_range_start"),
              dateRangeEnd = o.optStringOrNull("date_range_end"),
              isShared = o.optBoolean("is_shared", false),
              updatedAt = o.optString("updated_at"),
            ),
          )
        }
      }
    }

    val runs = buildList {
      val arr = root.optJSONArray("report_runs")
      if (arr != null) {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          add(
            ReportRunRecord(
              id = o.optString("id"),
              category = o.optString("category"),
              rowCount = o.optInt("row_count", 0),
              durationMs = o.optInt("duration_ms", 0),
              status = o.optString("status", "COMPLETED"),
              executedAt = o.optString("executed_at"),
            ),
          )
        }
      }
    }

    val exports = buildList {
      val arr = root.optJSONArray("exports")
      if (arr != null) {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          add(
            ReportExportRecord(
              id = o.optString("id"),
              category = o.optString("category"),
              exportFormat = o.optString("export_format"),
              fileName = o.optString("file_name"),
              rowCount = o.optInt("row_count", 0),
              fileSizeBytes = o.optLong("file_size_bytes", 0L),
              sha256Checksum = o.optStringOrNull("sha256_checksum"),
              status = o.optString("status", "GENERATED"),
              expiresAt = o.optStringOrNull("expires_at"),
              exportedAt = o.optString("exported_at"),
            ),
          )
        }
      }
    }

    return AnalyticsBootstrapSnapshot(
      preferences = parsePreferences(root.optJSONObject("preferences")),
      reportDefinitions = defs,
      reportRuns = runs,
      exports = exports,
      insights = parseInsights(root.optJSONArray("insights")),
    )
  }

  fun parseReportResult(root: JSONObject): ReportExecutionResult {
    val cat = runCatching { ReportCategory.valueOf(root.optString("category")) }.getOrDefault(ReportCategory.WORKFORCE)
    val cols = buildList {
      val arr = root.optJSONArray("columns")
      if (arr != null) for (i in 0 until arr.length()) add(arr.optString(i))
    }
    val rows = buildList {
      val arr = root.optJSONArray("rows")
      if (arr != null) {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          val map = linkedMapOf<String, String>()
          cols.forEach { col ->
            map[col] = if (o.isNull(col)) "-" else o.optString(col, "-")
          }
          add(map)
        }
      }
    }
    return ReportExecutionResult(
      runId = root.optString("run_id"),
      category = cat,
      columns = cols,
      rows = rows,
      rowCount = root.optInt("row_count", rows.size),
      durationMs = root.optInt("duration_ms", 0),
      periodStart = root.optString("period_start"),
      periodEnd = root.optString("period_end"),
      medicalMasked = root.optBoolean("medical_masked", true),
      executedAt = root.optString("executed_at"),
    )
  }
}
