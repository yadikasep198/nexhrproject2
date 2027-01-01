package com.example.feature.intelligence

import org.json.JSONObject

object IntelligenceGatewayPayloads {
  fun dashboardPayload(filter: IntelligenceFilter): JSONObject =
    JSONObject().apply {
      filter.startDate?.takeIf { it.isNotBlank() }?.let { put("start_date", it) }
      filter.endDate?.takeIf { it.isNotBlank() }?.let { put("end_date", it) }
      filter.branchId?.takeIf { it.isNotBlank() }?.let { put("branch_id", it) }
      filter.departmentId?.takeIf { it.isNotBlank() }?.let { put("department_id", it) }
      filter.divisionId?.takeIf { it.isNotBlank() }?.let { put("division_id", it) }
      filter.jobLevelId?.takeIf { it.isNotBlank() }?.let { put("job_level_id", it) }
      filter.employmentType?.takeIf { it.isNotBlank() }?.let { put("employment_type", it) }
    }

  fun refreshSnapshotsPayload(monthsBack: Int): JSONObject =
    JSONObject().put("months_back", monthsBack)

  fun runForecastPayload(
    metricCode: ForecastMetricCode,
    horizonMonths: Int,
    method: ForecastMethod,
    departmentId: String?,
    assumptionNote: String,
  ): JSONObject = JSONObject().apply {
    put("metric_code", metricCode.code)
    put("horizon_months", horizonMonths)
    put("method", method.code)
    departmentId?.takeIf { it.isNotBlank() }?.let { put("department_id", it) }
    put("assumption_note", assumptionNote.trim())
  }

  fun saveScenarioPayload(
    scenarioName: String,
    planningPeriod: String,
    departmentId: String?,
    additionalHires: Int,
    attritionDeltaPct: Double,
    overtimeReductionPct: Double,
    salaryChangePct: Double,
    note: String,
  ): JSONObject = JSONObject().apply {
    put("scenario_name", scenarioName.trim())
    put("planning_period", planningPeriod.trim())
    departmentId?.takeIf { it.isNotBlank() }?.let { put("department_id", it) }
    put("additional_hires", additionalHires)
    put("attrition_delta_pct", attritionDeltaPct)
    put("overtime_reduction_pct", overtimeReductionPct)
    put("salary_change_pct", salaryChangePct)
    put("note", note.trim())
  }

  fun updateInsightActionPayload(
    insightId: String,
    actionStatus: InsightActionStatus,
    assignedEmployeeId: String?,
    actionPlan: String,
    dueDate: String?,
    followUpNote: String,
    resolutionNote: String,
  ): JSONObject = JSONObject().apply {
    put("insight_id", insightId)
    put("action_status", actionStatus.code)
    assignedEmployeeId?.takeIf { it.isNotBlank() }?.let { put("assigned_employee_id", it) }
    put("action_plan", actionPlan.trim())
    dueDate?.takeIf { it.isNotBlank() }?.let { put("due_date", it) }
    put("follow_up_note", followUpNote.trim())
    put("resolution_note", resolutionNote.trim())
  }

  fun settingsPayload(settings: IntelligenceSettings): JSONObject =
    JSONObject()
      .put("small_group_min_size", settings.smallGroupMinSize)
      .put("min_forecast_history_months", settings.minForecastHistoryMonths)
      .put("attendance_risk_pct_threshold", settings.attendanceRiskPctThreshold)
      .put("overtime_risk_hours_threshold", settings.overtimeRiskHoursThreshold)
      .put("attrition_risk_pct_threshold", settings.attritionRiskPctThreshold)
      .put("compliance_risk_pct_threshold", settings.complianceRiskPctThreshold)

  fun recordExportPayload(artifact: IntelligenceExportArtifact): JSONObject =
    JSONObject()
      .put("export_format", artifact.format.name)
      .put("file_name", artifact.fileName)
      .put("row_count", artifact.rowCount)
      .put("file_size_bytes", artifact.fileSizeBytes)
      .put("sha256_checksum", artifact.sha256Hex)
}
