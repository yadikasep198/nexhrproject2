package com.example.feature.calendar

import org.json.JSONArray
import org.json.JSONObject

/**
 * Strict JSON mapper mirroring Phase 03D PostgreSQL RPC payloads.
 */
object CalendarRemoteMapper {

  private fun JSONObject.optNullableString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key).takeIf { it.isNotBlank() && it != "null" }
  }

  private fun parseIntList(arr: JSONArray?): List<Int> {
    if (arr == null) return emptyList()
    return List(arr.length()) { idx -> arr.optInt(idx) }
  }

  private fun parseStringList(arr: JSONArray?): List<String> {
    if (arr == null) return emptyList()
    return List(arr.length()) { idx -> arr.optString(idx) }.filter { it.isNotBlank() }
  }

  private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
    if (raw.isNullOrBlank()) return fallback
    return runCatching { enumValueOf<T>(raw.trim().uppercase()) }.getOrDefault(fallback)
  }

  fun parseHoliday(json: JSONObject): HolidayCalendarEntry = HolidayCalendarEntry(
    id = json.optString("id"),
    tenantId = json.optNullableString("tenant_id"),
    holidayDate = json.optString("holiday_date"),
    calendarYear = json.optInt("calendar_year", json.optString("holiday_date").take(4).toIntOrNull() ?: 2026),
    name = json.optString("name"),
    description = json.optString("description"),
    isNational = json.optBoolean("is_national", false),
    holidayCategory = parseEnum(json.optNullableString("holiday_category"), HolidayCategory.COMPANY),
    scopeType = parseEnum(json.optNullableString("scope_type"), HolidayScopeType.COMPANY),
    branchId = json.optNullableString("branch_id"),
    departmentId = json.optNullableString("department_id"),
    employeeGroupCode = json.optNullableString("employee_group_code"),
    provinceCode = json.optNullableString("province_code"),
    cityName = json.optNullableString("city_name"),
    partialStartTime = json.optNullableString("partial_start_time"),
    partialEndTime = json.optNullableString("partial_end_time"),
    sourceReference = json.optString("source_reference"),
    validationStatus = parseEnum(
      json.optNullableString("validation_status"),
      HolidayValidationStatus.NEEDS_VERIFICATION,
    ),
    version = json.optInt("version", 1),
    effectiveDate = json.optNullableString("effective_date"),
    verifiedAt = json.optNullableString("verified_at"),
    isActive = json.optBoolean("is_active", true),
    isArchived = json.optBoolean("is_archived", false),
  )

  fun parseWorkingDayPolicy(json: JSONObject): WorkingDayPolicy = WorkingDayPolicy(
    id = json.optString("id"),
    tenantId = json.optString("tenant_id"),
    code = json.optString("code"),
    name = json.optString("name"),
    workweekType = parseEnum(json.optNullableString("workweek_type"), WorkweekType.FIVE_DAY),
    scopeType = json.optString("scope_type", "COMPANY"),
    branchId = json.optNullableString("branch_id"),
    departmentId = json.optNullableString("department_id"),
    employeeGroupCode = json.optNullableString("employee_group_code"),
    workingDays = parseIntList(json.optJSONArray("working_days")).ifEmpty { listOf(1, 2, 3, 4, 5) },
    weeklyRestDays = parseIntList(json.optJSONArray("weekly_rest_days")).ifEmpty { listOf(6, 7) },
    specialOperatingDates = parseStringList(json.optJSONArray("special_operating_dates")),
    timezoneId = json.optString("timezone_id", "Asia/Jakarta"),
    legalBasis = json.optString("legal_basis"),
    legalVerificationStatus = json.optString("legal_verification_status", "NEEDS_CONFIGURATION"),
    version = json.optInt("version", 1),
    effectiveFrom = json.optString("effective_from"),
    effectiveTo = json.optNullableString("effective_to"),
    isActive = json.optBoolean("is_active", true),
  )

  fun parseOverride(json: JSONObject): AvailabilityOverride = AvailabilityOverride(
    id = json.optString("id"),
    employeeId = json.optString("employee_id"),
    startDate = json.optString("start_date"),
    endDate = json.optString("end_date"),
    availabilityStatus = parseEnum(
      json.optNullableString("availability_status"),
      AvailabilityStatus.TEMPORARY_UNAVAILABILITY,
    ),
    publicLabel = json.optString("public_label", "Tidak Tersedia Sementara"),
    internalReason = json.optString("internal_reason"),
    isSensitive = json.optBoolean("is_sensitive", false),
  )

  fun parsePublication(json: JSONObject): CalendarPublication = CalendarPublication(
    id = json.optString("id"),
    tenantId = json.optString("tenant_id"),
    calendarYear = json.optInt("calendar_year", 2026),
    scopeType = json.optString("scope_type", "COMPANY"),
    branchId = json.optNullableString("branch_id"),
    departmentId = json.optNullableString("department_id"),
    version = json.optInt("version", 1),
    status = json.optString("status", "DRAFT"),
    holidayCount = json.optInt("holiday_count", 0),
    note = json.optString("note"),
    publishedAt = json.optNullableString("published_at"),
    createdAt = json.optString("created_at"),
  )

  fun parseEvent(json: JSONObject): CalendarAuditEvent = CalendarAuditEvent(
    id = json.optString("id"),
    eventType = json.optString("event_type"),
    entityType = json.optString("entity_type"),
    entityId = json.optNullableString("entity_id"),
    recordedAt = json.optString("recorded_at"),
  )

  fun parseBranch(json: JSONObject): CalendarBranchRef = CalendarBranchRef(
    id = json.optString("id"),
    code = json.optString("code"),
    name = json.optString("name"),
    city = json.optString("city"),
    timezone = json.optString("timezone", "Asia/Jakarta"),
  )

  fun parseAvailabilityDay(json: JSONObject): EmployeeAvailabilityDay = EmployeeAvailabilityDay(
    date = json.optString("date"),
    status = parseEnum(json.optNullableString("status"), AvailabilityStatus.AVAILABLE),
    label = json.optString("label", "Tersedia"),
  )

  fun parseAvailabilityDays(json: JSONObject): List<EmployeeAvailabilityDay> {
    val arr = json.optJSONArray("days") ?: return emptyList()
    return List(arr.length()) { idx -> parseAvailabilityDay(arr.getJSONObject(idx)) }
  }

  fun parseValidationResult(json: JSONObject): AssignmentValidationResult {
    val issuesArr = json.optJSONArray("issues") ?: JSONArray()
    val issues = List(issuesArr.length()) { idx ->
      val o = issuesArr.getJSONObject(idx)
      AssignmentValidationIssue(
        level = parseEnum(o.optNullableString("level"), ConflictLevel.SOFT_WARNING),
        code = o.optString("code"),
        message = o.optString("message"),
      )
    }
    return AssignmentValidationResult(
      employeeId = json.optString("employee_id"),
      targetDate = json.optString("target_date"),
      canAssign = json.optBoolean("can_assign", issues.none { it.level == ConflictLevel.HARD_CONFLICT }),
      issues = issues,
    )
  }

  fun parseImportResult(json: JSONObject): HolidayBatchImportResult = HolidayBatchImportResult(
    imported = json.optInt("imported", 0),
    skipped = json.optInt("skipped", 0),
  )

  fun parseBootstrap(json: JSONObject): CalendarBootstrapSnapshot {
    fun <T> mapArray(key: String, mapper: (JSONObject) -> T): List<T> {
      val arr = json.optJSONArray(key) ?: return emptyList()
      return List(arr.length()) { idx -> mapper(arr.getJSONObject(idx)) }
    }
    return CalendarBootstrapSnapshot(
      syncedAtIso = json.optString("synced_at"),
      canManage = json.optBoolean("can_manage", false),
      canTeam = json.optBoolean("can_team", false),
      holidays = mapArray("holidays", ::parseHoliday),
      workingDayPolicies = mapArray("working_day_policies", ::parseWorkingDayPolicy),
      publications = mapArray("publications", ::parsePublication),
      availabilityOverrides = mapArray("availability_overrides", ::parseOverride),
      events = mapArray("events", ::parseEvent),
      branches = mapArray("branches", ::parseBranch),
      personalAvailability = mapArray("personal_availability", ::parseAvailabilityDay),
    )
  }
}
