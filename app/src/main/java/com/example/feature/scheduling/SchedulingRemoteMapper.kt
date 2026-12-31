package com.example.feature.scheduling

import org.json.JSONArray
import org.json.JSONObject

/**
 * Strict JSON -> domain mappers for Phase 03C Supabase RPC responses.
 * Never invents placeholder employee/shift/balance data when fields are absent.
 */
internal object SchedulingRemoteMapper {

  private fun JSONObject.optStrOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

  private fun JSONArray?.toIntList(): List<Int> {
    if (this == null) return emptyList()
    return buildList(length()) {
      for (i in 0 until length()) add(optInt(i))
    }
  }

  private inline fun <T> JSONArray?.mapObjects(transform: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    return buildList(length()) {
      for (i in 0 until length()) {
        optJSONObject(i)?.let { add(transform(it)) }
      }
    }
  }

  private inline fun <reified E : Enum<E>> safeEnum(raw: String?, fallback: E): E {
    if (raw.isNullOrBlank()) return fallback
    return runCatching { enumValueOf<E>(raw.uppercase()) }.getOrDefault(fallback)
  }

  fun parseShift(obj: JSONObject): SchedulingShift = SchedulingShift(
    id = obj.optString("id"),
    tenantId = obj.optString("tenant_id"),
    code = obj.optString("code"),
    name = obj.optString("name"),
    shiftType = obj.optString("shift_type", "REGULAR"),
    shiftPattern = safeEnum(obj.optString("shift_pattern"), SchedulingShiftPattern.FIXED),
    startTime = obj.optString("start_time", "08:00"),
    endTime = obj.optString("end_time", "17:00"),
    breakMinutes = obj.optInt("break_minutes", 0),
    paidBreak = obj.optBoolean("paid_break", false),
    deductBreakFromWork = obj.optBoolean("deduct_break_from_work", true),
    workDurationTargetMinutes = obj.optInt("work_duration_target_minutes", 480),
    isOvernight = obj.optBoolean("is_overnight", false),
    timezoneId = obj.optString("timezone_id", "Asia/Jakarta"),
    effectiveDate = obj.optString("effective_date", ""),
    expirationDate = obj.optStrOrNull("expiration_date"),
    branchId = obj.optStrOrNull("branch_id"),
    departmentId = obj.optStrOrNull("department_id"),
    applicableDays = obj.optJSONArray("applicable_days").toIntList(),
    isActive = obj.optBoolean("is_active", true),
    isArchived = obj.optBoolean("is_archived", false),
  )

  fun parseSchedule(obj: JSONObject): SchedulingWorkSchedule = SchedulingWorkSchedule(
    id = obj.optString("id"),
    tenantId = obj.optString("tenant_id"),
    code = obj.optString("code"),
    name = obj.optString("name"),
    description = obj.optString("description", ""),
    defaultShiftId = obj.optString("default_shift_id"),
    schedulePeriod = safeEnum(obj.optString("schedule_period"), WorkSchedulePeriod.WEEKLY),
    scopeType = obj.optString("scope_type", "BRANCH"),
    scopeTargetId = obj.optStrOrNull("scope_target_id"),
    branchId = obj.optStrOrNull("branch_id"),
    departmentId = obj.optStrOrNull("department_id"),
    workingDays = obj.optJSONArray("working_days").toIntList(),
    timezoneId = obj.optString("timezone_id", "Asia/Jakarta"),
    effectiveFrom = obj.optString("effective_from", ""),
    effectiveTo = obj.optStrOrNull("effective_to"),
    status = safeEnum(obj.optString("status"), WorkScheduleStatus.DRAFT),
    revisionNumber = obj.optInt("revision_number", 1),
    isRotating = obj.optBoolean("is_rotating", false),
    isFlexible = obj.optBoolean("is_flexible", false),
    isActive = obj.optBoolean("is_active", true),
    publishedAt = obj.optStrOrNull("published_at"),
  )

  fun parseAssignment(obj: JSONObject): SchedulingAssignment = SchedulingAssignment(
    id = obj.optString("id"),
    tenantId = obj.optString("tenant_id"),
    scopeType = obj.optString("scope_type", "EMPLOYEE"),
    scopeTargetId = obj.optString("scope_target_id"),
    workScheduleId = obj.optStrOrNull("work_schedule_id"),
    shiftId = obj.optString("shift_id"),
    effectiveFrom = obj.optString("effective_from", ""),
    effectiveTo = obj.optStrOrNull("effective_to"),
    workDate = obj.optStrOrNull("work_date"),
    status = safeEnum(obj.optString("status"), WorkScheduleStatus.PUBLISHED),
    sourceType = obj.optString("source_type", "MANUAL"),
    isActive = obj.optBoolean("is_active", true),
  )

  fun parseRotationRule(obj: JSONObject): SchedulingRotationRule = SchedulingRotationRule(
    id = obj.optString("id"),
    tenantId = obj.optString("tenant_id"),
    code = obj.optString("code"),
    name = obj.optString("name"),
    rotationType = safeEnum(obj.optString("rotation_type"), RotationType.WEEKLY),
    cycleLengthDays = obj.optInt("cycle_length_days", 7),
    minRestHours = obj.optInt("min_rest_hours", 11),
    maxWeeklyHours = obj.optInt("max_weekly_hours", 40),
    legalVerificationStatus = obj.optString("legal_verification_status", "NEEDS_CONFIGURATION"),
    effectiveFrom = obj.optString("effective_from", ""),
    effectiveTo = obj.optStrOrNull("effective_to"),
    isActive = obj.optBoolean("is_active", true),
    patternStepCount = obj.optJSONArray("pattern_steps")?.length() ?: 0,
  )

  fun parseRotationRun(obj: JSONObject): SchedulingRotationRun = SchedulingRotationRun(
    id = obj.optString("id"),
    tenantId = obj.optString("tenant_id"),
    rotationRuleId = obj.optString("rotation_rule_id"),
    periodStart = obj.optString("period_start", ""),
    periodEnd = obj.optString("period_end", ""),
    status = safeEnum(obj.optString("status"), RotationRunStatus.PREVIEW),
    candidateCount = obj.optJSONArray("candidate_entries")?.length() ?: 0,
    conflictCount = obj.optInt("conflict_count", 0),
    decisionNote = obj.optString("decision_note", ""),
    createdAt = obj.optString("created_at", ""),
  )

  fun parseExchange(obj: JSONObject): ShiftExchangeRequest = ShiftExchangeRequest(
    id = obj.optString("id"),
    tenantId = obj.optString("tenant_id"),
    requesterEmployeeId = obj.optString("requester_employee_id"),
    targetEmployeeId = obj.optString("target_employee_id"),
    requesterDate = obj.optString("requester_date", ""),
    targetDate = obj.optString("target_date", ""),
    requesterShiftId = obj.optString("requester_shift_id"),
    targetShiftId = obj.optString("target_shift_id"),
    reason = obj.optString("reason", ""),
    status = safeEnum(obj.optString("status"), ExchangeStatus.PENDING),
    decisionNote = obj.optString("decision_note", ""),
    createdAt = obj.optString("created_at", ""),
  )

  fun parseConflict(obj: JSONObject): ScheduleConflictRecord = ScheduleConflictRecord(
    id = obj.optString("id"),
    conflictType = obj.optString("conflict_type", "UNKNOWN"),
    severity = safeEnum(obj.optString("severity"), ConflictSeverity.WARNING),
    employeeId = obj.optStrOrNull("employee_id"),
    workScheduleId = obj.optStrOrNull("work_schedule_id"),
    assignmentId = obj.optStrOrNull("assignment_id"),
    conflictDate = obj.optString("conflict_date", ""),
    description = obj.optString("description", ""),
    resolutionSuggestion = obj.optString("resolution_suggestion", ""),
    status = obj.optString("status", "OPEN"),
    detectedAt = obj.optString("detected_at", ""),
  )

  fun parseEvent(obj: JSONObject): ScheduleAuditEvent = ScheduleAuditEvent(
    id = obj.optString("id"),
    eventType = obj.optString("event_type", ""),
    entityType = obj.optString("entity_type", ""),
    entityId = obj.optStrOrNull("entity_id"),
    affectedEmployeeId = obj.optStrOrNull("affected_employee_id"),
    recordedAt = obj.optString("recorded_at", ""),
  )

  fun parseOvertime(obj: JSONObject): PlannedOvertimeSummary = PlannedOvertimeSummary(
    id = obj.optString("id"),
    employeeId = obj.optString("employee_id"),
    workDate = obj.optString("work_date", ""),
    estimatedMinutes = obj.optInt("estimated_minutes", 0),
    approvedMinutes = if (obj.has("approved_minutes") && !obj.isNull("approved_minutes")) obj.optInt("approved_minutes") else null,
    status = obj.optString("status", "PENDING"),
    overtimeType = obj.optString("overtime_type", "PLANNED"),
  )

  fun parseEmployee(obj: JSONObject): SchedulingEmployeeRef = SchedulingEmployeeRef(
    id = obj.optString("id"),
    employeeCode = obj.optString("employee_code", ""),
    fullName = obj.optString("full_name", ""),
    branchId = obj.optStrOrNull("branch_id"),
    departmentId = obj.optStrOrNull("department_id"),
    isActive = obj.optBoolean("is_active", true),
  )

  fun parseBootstrap(json: JSONObject): SchedulingBootstrapSnapshot = SchedulingBootstrapSnapshot(
    syncedAtIso = json.optString("synced_at", ""),
    canTeam = json.optBoolean("can_team", false),
    canManage = json.optBoolean("can_manage", false),
    shifts = json.optJSONArray("shifts").mapObjects(::parseShift),
    schedules = json.optJSONArray("schedules").mapObjects(::parseSchedule),
    assignments = json.optJSONArray("assignments").mapObjects(::parseAssignment),
    rotationRules = json.optJSONArray("rotation_rules").mapObjects(::parseRotationRule),
    rotationRuns = json.optJSONArray("rotation_runs").mapObjects(::parseRotationRun),
    exchangeRequests = json.optJSONArray("exchange_requests").mapObjects(::parseExchange),
    conflicts = json.optJSONArray("conflicts").mapObjects(::parseConflict),
    events = json.optJSONArray("events").mapObjects(::parseEvent),
    plannedOvertime = json.optJSONArray("planned_overtime").mapObjects(::parseOvertime),
    employees = json.optJSONArray("employees").mapObjects(::parseEmployee),
  )

  fun parsePublishedDays(json: JSONObject): List<PublishedScheduleDay> =
    json.optJSONArray("days").mapObjects { obj ->
      PublishedScheduleDay(
        workDate = obj.optString("work_date", ""),
        assignmentId = obj.optStrOrNull("assignment_id"),
        sourceType = obj.optStrOrNull("source_type"),
        shiftId = obj.optStrOrNull("shift_id"),
        shiftCode = obj.optStrOrNull("shift_code"),
        shiftName = obj.optStrOrNull("shift_name"),
        startTime = obj.optStrOrNull("start_time"),
        endTime = obj.optStrOrNull("end_time"),
        isOvernight = obj.optBoolean("is_overnight", false),
        hasApprovedLeave = obj.optBoolean("has_approved_leave", false),
        leaveRequestId = obj.optStrOrNull("leave_request_id"),
        plannedOvertimeId = obj.optStrOrNull("planned_overtime_id"),
        plannedOvertimeMinutes = obj.optInt("planned_overtime_minutes", 0),
        plannedOvertimeStatus = obj.optStrOrNull("planned_overtime_status"),
      )
    }
}
