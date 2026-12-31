package com.example.feature.leave.engine

import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.domain.model.LeaveTransactionType
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/**
 * Strict, tenant-isolated JSON mappers for NexHR Phase 03B Leave Balance & Policy Engine
 * Edge Gateway responses. Throws [SecurityException] on any cross-tenant leak.
 */
object LeavePhase03BRemoteMapper {

  private fun assertTenant(obj: JSONObject, expectedTenantId: String) {
    val actual = obj.optString("tenant_id")
    if (actual.isNotBlank() && actual != expectedTenantId) {
      throw SecurityException("Respons saldo/kebijakan cuti mengandung data tenant lain.")
    }
  }

  private fun <T> parseArray(arr: JSONArray?, mapper: (JSONObject) -> T): List<T> {
    if (arr == null) return emptyList()
    val result = mutableListOf<T>()
    for (i in 0 until arr.length()) {
      val obj = arr.optJSONObject(i) ?: continue
      result += mapper(obj)
    }
    return result
  }

  private fun parseStringSet(arr: JSONArray?): Set<String> {
    if (arr == null) return emptySet()
    val out = linkedSetOf<String>()
    for (i in 0 until arr.length()) {
      val s = arr.optString(i).trim()
      if (s.isNotEmpty()) out += s.uppercase()
    }
    return out
  }

  private fun parseEpochMs(raw: String): Long {
    if (raw.isBlank()) return 0L
    val formats = listOf(
      "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
      "yyyy-MM-dd'T'HH:mm:ssXXX",
      "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
      "yyyy-MM-dd'T'HH:mm:ss'Z'",
    )
    for (pattern in formats) {
      runCatching {
        val sdf = SimpleDateFormat(pattern, Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.parse(raw)?.time ?: 0L
      }
    }
    return 0L
  }

  fun parseAccrualRule(json: JSONObject, tenantId: String): LeaveAccrualRuleConfig {
    assertTenant(json, tenantId)
    val freq = runCatching {
      AccrualFrequency.valueOf(json.optString("accrual_frequency", "ANNUAL").uppercase())
    }.getOrDefault(AccrualFrequency.ANNUAL)
    val proration = runCatching {
      ProrationMethod.valueOf(json.optString("proration_method", "MONTHLY_JOIN_DATE").uppercase())
    }.getOrDefault(ProrationMethod.MONTHLY_JOIN_DATE)
    val cap = if (json.isNull("max_balance_cap")) null else json.optDouble("max_balance_cap")
    val coExpiry = if (json.isNull("carry_over_expiry_months")) null else json.optInt("carry_over_expiry_months")
    val expMonths = if (json.isNull("expiration_months")) null else json.optInt("expiration_months")
    val effFrom = AttendanceDate.parseIso(json.optString("effective_from")) ?: AttendanceDate(2026, 1, 1)
    val effTo = if (json.isNull("effective_to")) null else AttendanceDate.parseIso(json.optString("effective_to"))
    return LeaveAccrualRuleConfig(
      id = json.optString("id"),
      tenantId = tenantId,
      leavePolicyId = json.optString("leave_policy_id"),
      accrualFrequency = freq,
      amountPerCycle = json.optDouble("amount_per_cycle", 0.0),
      maxBalanceCap = cap?.takeIf { !it.isNaN() },
      prorateOnJoin = json.optBoolean("prorate_on_join", true),
      prorationMethod = proration,
      carryOverEnabled = json.optBoolean("carry_over_enabled", false),
      maxCarryOverUnits = json.optDouble("max_carry_over_units", 0.0),
      carryOverExpiryMonths = coExpiry?.takeIf { it > 0 },
      expirationMonths = expMonths?.takeIf { it > 0 },
      minServiceMonths = json.optInt("min_service_months", 0),
      eligibleEmploymentStatuses = parseStringSet(json.optJSONArray("eligible_employment_statuses"))
        .ifEmpty { setOf("PKWTT", "PKWT", "PROBATION") },
      eligibleJobLevelCodes = parseStringSet(json.optJSONArray("eligible_job_level_codes")),
      effectiveFrom = effFrom,
      effectiveTo = effTo,
      isActive = json.optBoolean("is_active", true),
      updatedAtEpochMs = parseEpochMs(json.optString("updated_at")),
    )
  }

  fun parseLedgerEntry(json: JSONObject, tenantId: String): LeaveLedgerEntry {
    assertTenant(json, tenantId)
    val txType = runCatching {
      LeaveTransactionType.valueOf(json.optString("transaction_type", "ADJUSTMENT").uppercase())
    }.getOrDefault(LeaveTransactionType.ADJUSTMENT)
    val effDate = AttendanceDate.parseIso(json.optString("effective_date")) ?: AttendanceDate(2026, 1, 1)
    val expiresAt = if (json.isNull("expires_at")) null else AttendanceDate.parseIso(json.optString("expires_at"))
    return LeaveLedgerEntry(
      id = json.optString("id"),
      tenantId = tenantId,
      employeeId = json.optString("employee_id"),
      leaveTypeId = json.optString("leave_type_id"),
      transactionType = txType,
      quantity = json.optDouble("quantity", 0.0),
      effectiveDate = effDate,
      referenceId = json.optString("reference_id").takeIf { it.isNotBlank() && it != "null" },
      createdBy = json.optString("created_by"),
      actorRole = json.optString("actor_role", "SYSTEM"),
      reason = json.optString("reason"),
      source = json.optString("source"),
      idempotencyKey = json.optString("idempotency_key").takeIf { it.isNotBlank() && it != "null" },
      policyId = json.optString("policy_id").takeIf { it.isNotBlank() && it != "null" },
      policyVersion = if (json.isNull("policy_version")) null else json.optInt("policy_version"),
      expiresAt = expiresAt,
      reversesTransactionId = json.optString("reverses_transaction_id").takeIf { it.isNotBlank() && it != "null" },
      isExpired = json.optBoolean("is_expired", false),
      createdAtEpochMs = parseEpochMs(json.optString("created_at")),
    )
  }

  fun parseBreakdown(json: JSONObject, tenantId: String): LeaveBalanceBreakdown {
    assertTenant(json, tenantId)
    val legalStatus = runCatching {
      LeaveLegalVerificationStatus.valueOf(
        json.optString("legal_verification_status", "NEEDS_LEGAL_CONFIGURATION").uppercase(),
      )
    }.getOrDefault(LeaveLegalVerificationStatus.NEEDS_LEGAL_CONFIGURATION)
    return LeaveBalanceBreakdown(
      tenantId = tenantId,
      employeeId = json.optString("employee_id"),
      leaveTypeId = json.optString("leave_type_id"),
      leaveTypeCode = json.optString("leave_type_code"),
      leaveTypeName = json.optString("leave_type_name"),
      unit = json.optString("unit", "DAY"),
      usesBalance = json.optBoolean("uses_balance", true),
      openingBalance = json.optDouble("opening_balance", 0.0),
      accruedBalance = json.optDouble("accrued_balance", 0.0),
      carryOverBalance = json.optDouble("carry_over_balance", 0.0),
      adjustmentBalance = json.optDouble("adjustment_balance", 0.0),
      usedBalance = json.optDouble("used_balance", 0.0),
      pendingReserved = json.optDouble("pending_reserved", 0.0),
      expiredUnits = json.optDouble("expired_units", 0.0),
      availableBalance = json.optDouble("available_balance", 0.0),
      totalQuota = json.optDouble("total_quota", 0.0),
      hasLedgerData = json.optBoolean("has_ledger_data", false),
      nextExpiryDate = if (json.isNull("next_expiry_date")) null else AttendanceDate.parseIso(json.optString("next_expiry_date")),
      activePolicyVersion = if (json.isNull("active_policy_version")) null else json.optInt("active_policy_version"),
      legalVerificationStatus = legalStatus,
    )
  }

  fun parseAccrualRun(json: JSONObject, tenantId: String): LeaveAccrualRunRecord {
    assertTenant(json, tenantId)
    return LeaveAccrualRunRecord(
      id = json.optString("id"),
      tenantId = tenantId,
      runType = json.optString("run_type"),
      periodKey = json.optString("period_key"),
      leaveTypeId = json.optString("leave_type_id").takeIf { it.isNotBlank() && it != "null" },
      policyId = json.optString("policy_id").takeIf { it.isNotBlank() && it != "null" },
      policyVersion = if (json.isNull("policy_version")) null else json.optInt("policy_version"),
      status = json.optString("status", "COMPLETED"),
      processedCount = json.optInt("processed_count", 0),
      skippedCount = json.optInt("skipped_count", 0),
      totalUnitsApplied = json.optDouble("total_units_applied", 0.0),
      errorSummary = json.optString("error_summary"),
      idempotencyKey = json.optString("idempotency_key"),
      executedByUserId = json.optString("executed_by_user_id"),
      actorRole = json.optString("actor_role"),
      createdAtEpochMs = parseEpochMs(json.optString("created_at")),
    )
  }

  fun parseActivationHistory(json: JSONObject, tenantId: String): LeavePolicyActivationRecord {
    assertTenant(json, tenantId)
    return LeavePolicyActivationRecord(
      id = json.optString("id"),
      tenantId = tenantId,
      leavePolicyId = json.optString("leave_policy_id"),
      policyVersion = json.optInt("policy_version", 1),
      previousActive = if (json.isNull("previous_active")) null else json.optBoolean("previous_active"),
      newActive = json.optBoolean("new_active", true),
      reason = json.optString("reason"),
      changedByUserId = json.optString("changed_by_user_id"),
      actorRole = json.optString("actor_role"),
      changedAtEpochMs = parseEpochMs(json.optString("changed_at")),
    )
  }

  fun parseBalanceDetail(json: JSONObject, tenantId: String): LeaveBalanceDetailPayload {
    return LeaveBalanceDetailPayload(
      employeeId = json.optString("employee_id"),
      breakdowns = parseArray(json.optJSONArray("breakdowns")) { parseBreakdown(it, tenantId) },
      transactions = parseArray(json.optJSONArray("transactions")) { parseLedgerEntry(it, tenantId) },
      accrualRules = parseArray(json.optJSONArray("accrual_rules")) { parseAccrualRule(it, tenantId) },
    )
  }

  fun parseOverviewRow(json: JSONObject): EmployeeBalanceOverviewRow =
    EmployeeBalanceOverviewRow(
      employeeId = json.optString("employee_id"),
      employeeName = json.optString("employee_name", "Karyawan"),
      employmentStatus = json.optString("employment_status", "PKWTT"),
      departmentId = json.optString("department_id").takeIf { it.isNotBlank() && it != "null" },
      jobLevelCode = json.optString("job_level_code").takeIf { it.isNotBlank() && it != "null" },
      leaveTypeId = json.optString("leave_type_id"),
      leaveTypeCode = json.optString("leave_type_code"),
      leaveTypeName = json.optString("leave_type_name"),
      openingBalance = json.optDouble("opening_balance", 0.0),
      accruedBalance = json.optDouble("accrued_balance", 0.0),
      carryOverBalance = json.optDouble("carry_over_balance", 0.0),
      adjustmentBalance = json.optDouble("adjustment_balance", 0.0),
      usedBalance = json.optDouble("used_balance", 0.0),
      pendingReserved = json.optDouble("pending_reserved", 0.0),
      expiredUnits = json.optDouble("expired_units", 0.0),
      availableBalance = json.optDouble("available_balance", 0.0),
    )

  fun parseOverview(json: JSONObject, tenantId: String): LeaveBalanceOverviewPayload {
    return LeaveBalanceOverviewPayload(
      rows = parseArray(json.optJSONArray("rows")) { parseOverviewRow(it) },
      accrualRuns = parseArray(json.optJSONArray("accrual_runs")) { parseAccrualRun(it, tenantId) },
      accrualRules = parseArray(json.optJSONArray("accrual_rules")) { parseAccrualRule(it, tenantId) },
      policyActivationHistory = parseArray(json.optJSONArray("policy_activation_history")) {
        parseActivationHistory(it, tenantId)
      },
    )
  }

  fun parseReconciliation(json: JSONObject): LeaveReconciliationResult {
    val mismatches = parseArray(json.optJSONArray("mismatches")) { m ->
      LeaveReconciliationMismatch(
        employeeId = m.optString("employee_id"),
        leaveTypeId = m.optString("leave_type_id"),
        viewAvailable = m.optDouble("view_available", 0.0),
        legacyAvailable = m.optDouble("legacy_available", 0.0),
        drift = m.optDouble("drift", 0.0),
      )
    }
    return LeaveReconciliationResult(
      checkedCount = json.optInt("checked_count", 0),
      mismatchCount = json.optInt("mismatch_count", mismatches.size),
      isConsistent = json.optBoolean("is_consistent", mismatches.isEmpty()),
      mismatches = mismatches,
      checkedAtLabel = json.optString("checked_at", "Baru saja"),
    )
  }
}
