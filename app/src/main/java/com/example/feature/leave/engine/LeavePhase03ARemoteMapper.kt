package com.example.feature.leave.engine

import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeavePolicySourceTier
import com.example.feature.leave.domain.model.LeaveUnit
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

data class LeaveBootstrapPayload(
  val state: LeaveEngineState,
  val actorRole: String,
  val canManageTypes: Boolean,
  val canApprove: Boolean,
  val balanceSummaries: List<LeaveBalanceSummarySnapshot>,
)

data class LeaveUploadAuthorization(
  val bucketId: String,
  val storageObjectPath: String,
  val storagePath: String,
  val fileName: String,
  val signedUploadUrl: String,
  val signedUploadToken: String?,
)

/**
 * Strict, tenant-isolated JSON mappers for NexHR Phase 03A live Supabase Edge Gateway responses.
 * Throws [SecurityException] if any returned row violates the active `tenantId`.
 */
object LeavePhase03ARemoteMapper {

  fun parseBootstrap(json: JSONObject, tenantId: String): LeaveBootstrapPayload {
    val returnedTenant = json.optString("tenant_id")
    if (returnedTenant.isNotBlank() && returnedTenant != tenantId) {
      throw SecurityException("Respons cuti mengandung data tenant lain.")
    }
    val types = parseArray(json.optJSONArray("leave_types")) { parseLeaveType(it, tenantId) }
    val typeById = types.associateBy { it.id }
    val policies = parseArray(json.optJSONArray("leave_policies")) { parseLeavePolicy(it, tenantId) }
    val requests = mutableListOf<LeaveManagedRequest>()
    val statusHistory = mutableListOf<LeaveStatusHistoryEntry>()
    val reqArr = json.optJSONArray("leave_requests")
    if (reqArr != null) {
      for (i in 0 until reqArr.length()) {
        val row = reqArr.optJSONObject(i) ?: continue
        assertTenant(row, tenantId)
        val lt = typeById[row.optString("leave_type_id")]
        requests += parseLeaveRequest(
          json = row,
          tenantId = tenantId,
          fallbackTypeCode = lt?.code.orEmpty(),
          fallbackTypeName = lt?.name.orEmpty(),
        )
        val histArr = row.optJSONArray("status_history")
        if (histArr != null) {
          for (j in 0 until histArr.length()) {
            val h = histArr.optJSONObject(j) ?: continue
            assertTenant(h, tenantId)
            statusHistory += parseStatusHistory(h, tenantId)
          }
        }
      }
    }
    val holidays = linkedMapOf<AttendanceDate, String>()
    val holArr = json.optJSONArray("holidays")
    if (holArr != null) {
      for (i in 0 until holArr.length()) {
        val h = holArr.optJSONObject(i) ?: continue
        val date = AttendanceDate.parseIso(h.optString("holiday_date")) ?: continue
        holidays[date] = h.optString("name", "Hari Libur")
      }
    }
    val balanceRefs = parseArray(json.optJSONArray("balance_refs")) { parseBalanceRef(it, tenantId) }
      .associateBy { it.id }
    val auditLogs = parseArray(json.optJSONArray("audit_logs")) { parseAuditLog(it, tenantId) }
    val ledgerByType = parseArray(json.optJSONArray("balances")) { b ->
      val ltId = b.optString("leave_type_id")
      val total = b.optDouble("total_quota", 0.0)
      val used = b.optDouble("permanent_used", 0.0)
      val reserved = b.optDouble("pending_reserved", 0.0)
      val expired = b.optDouble("expired_units", 0.0)
      val avail = (total - used - reserved - expired).coerceAtLeast(0.0)
      Triple(ltId, doubleArrayOf(total, used, reserved), avail)
    }.associateBy { it.first }
    val balanceSummaries = types.filter { it.isActive }.map { lt ->
      val row = ledgerByType[lt.id]
      if (row != null) {
        LeaveBalanceSummarySnapshot(
          leaveTypeId = lt.id,
          leaveTypeCode = lt.code,
          leaveTypeName = lt.name,
          usesBalance = lt.usesBalance,
          totalQuota = row.second[0],
          permanentUsed = row.second[1],
          pendingReserved = row.second[2],
          availableBalance = row.third,
          hasLedgerData = true,
        )
      } else {
        LeaveBalanceSummarySnapshot(
          leaveTypeId = lt.id,
          leaveTypeCode = lt.code,
          leaveTypeName = lt.name,
          usesBalance = lt.usesBalance,
          totalQuota = null,
          permanentUsed = null,
          pendingReserved = null,
          availableBalance = null,
          hasLedgerData = false,
        )
      }
    }
    return LeaveBootstrapPayload(
      state = LeaveEngineState(
        leaveTypes = types,
        policies = policies,
        requests = requests,
        statusHistory = statusHistory,
        balanceRefs = balanceRefs,
        holidays = holidays,
        auditLogs = auditLogs,
      ),
      actorRole = json.optString("actor_role", "EMPLOYEE"),
      canManageTypes = json.optBoolean("can_manage_types", false),
      canApprove = json.optBoolean("can_approve", false),
      balanceSummaries = balanceSummaries,
    )
  }

  fun parseLeaveType(json: JSONObject, tenantId: String): LeaveTypeConfig {
    assertTenant(json, tenantId)
    val statuses = json.optJSONArray("eligible_employment_statuses")?.toStringSet()
      ?.takeIf { it.isNotEmpty() } ?: setOf("PKWTT", "PKWT", "PROBATION")
    return LeaveTypeConfig(
      id = json.optString("id").ifBlank { throw IllegalStateException("ID jenis cuti kosong.") },
      tenantId = tenantId,
      code = json.optString("code"),
      name = json.optString("name"),
      description = json.optString("description"),
      categoryTier = runCatching { LeaveCategoryTier.valueOf(json.optString("category_tier")) }
        .getOrDefault(LeaveCategoryTier.COMPANY_BENEFIT),
      isPaid = json.optBoolean("is_paid", true),
      unit = runCatching { LeaveUnit.valueOf(json.optString("unit")) }.getOrDefault(LeaveUnit.DAY),
      accentColorKey = json.optString("accent_color_key", "emerald"),
      isActive = json.optBoolean("is_active", true),
      usesBalance = json.optBoolean("uses_balance", true),
      allowHalfDay = json.optBoolean("allow_half_day", false),
      requiresAttachment = json.optBoolean("requires_attachment", false),
      attachmentRequiredAfterDays = json.optInt("attachment_required_after_days", -1).takeIf { !json.isNull("attachment_required_after_days") && it >= 0 },
      requiresApproval = json.optBoolean("requires_approval", true),
      eligibleEmploymentStatuses = statuses,
      effectiveFrom = AttendanceDate.parseIso(json.optString("effective_from")) ?: AttendanceDate(2026, 1, 1),
      effectiveTo = json.optStringOrNull("effective_to")?.let(AttendanceDate::parseIso),
      referencedByTransactionsCount = json.optInt("referenced_by_transactions_count", 0),
    )
  }

  fun parseLeavePolicy(json: JSONObject, tenantId: String): LeavePolicyFoundation {
    assertTenant(json, tenantId)
    val statuses = json.optJSONArray("eligible_employment_statuses")?.toStringSet()
      ?.takeIf { it.isNotEmpty() } ?: setOf("PKWTT", "PKWT", "PROBATION")
    val allowedExts = json.optJSONArray("allowed_attachment_extensions")?.toStringSet()
      ?.takeIf { it.isNotEmpty() } ?: setOf("pdf", "jpg", "jpeg", "png")
    return LeavePolicyFoundation(
      id = json.optString("id").ifBlank { throw IllegalStateException("ID kebijakan cuti kosong.") },
      tenantId = tenantId,
      leaveTypeId = json.optString("leave_type_id"),
      version = json.optInt("version", 1).coerceAtLeast(1),
      policyName = json.optString("policy_name", "Kebijakan Cuti Tenant"),
      sourceTier = runCatching { LeavePolicySourceTier.valueOf(json.optString("source_tier")) }
        .getOrDefault(LeavePolicySourceTier.COMPANY_POLICY),
      sourceReference = json.optString("source_reference"),
      effectiveFrom = AttendanceDate.parseIso(json.optString("effective_from")) ?: AttendanceDate(2026, 1, 1),
      effectiveTo = json.optStringOrNull("effective_to")?.let(AttendanceDate::parseIso),
      minTenureMonths = json.optInt("min_tenure_months", 0).coerceAtLeast(0),
      maxConsecutiveDays = json.optInt("max_consecutive_days", -1).takeIf { !json.isNull("max_consecutive_days") && it > 0 },
      minNoticeDays = json.optInt("min_notice_days", 0).coerceAtLeast(0),
      includeWeekends = json.optBoolean("include_weekends", false),
      includePublicHolidays = json.optBoolean("include_public_holidays", false),
      allowHalfDay = json.optBoolean("allow_half_day", false),
      allowNegativeBalance = json.optBoolean("allow_negative_balance", false),
      reserveOnSubmit = json.optBoolean("reserve_on_submit", true),
      requiresAttachment = json.optBoolean("requires_attachment", false),
      requiresApproval = json.optBoolean("requires_approval", true),
      allowPastDateRequests = json.optBoolean("allow_past_date_requests", false),
      maxPastDays = json.optInt("max_past_days", 0).coerceAtLeast(0),
      eligibleEmploymentStatuses = statuses,
      entitlementReference = json.optStringOrNull("entitlement_reference"),
      accrualReference = json.optStringOrNull("accrual_reference"),
      carryOverReference = json.optStringOrNull("carry_over_reference"),
      expirationReference = json.optStringOrNull("expiration_reference"),
      legalVerificationStatus = runCatching {
        LeaveLegalVerificationStatus.valueOf(json.optString("legal_verification_status"))
      }.getOrDefault(LeaveLegalVerificationStatus.NEEDS_LEGAL_CONFIGURATION),
      maxAttachmentBytes = json.optLong("max_attachment_bytes", 5L * 1024L * 1024L),
      allowedAttachmentExtensions = allowedExts,
    )
  }

  fun parseLeaveRequest(
    json: JSONObject,
    tenantId: String,
    fallbackEmployeeName: String = "Karyawan",
    fallbackTypeCode: String = "",
    fallbackTypeName: String = "",
  ): LeaveManagedRequest {
    assertTenant(json, tenantId)
    val id = json.optString("id").ifBlank { throw IllegalStateException("ID pengajuan cuti kosong.") }
    val empId = json.optString("employee_id")
    val startDate = AttendanceDate.parseIso(json.optString("start_date"))
      ?: throw IllegalStateException("Tanggal mulai cuti tidak valid.")
    val endDate = AttendanceDate.parseIso(json.optString("end_date")) ?: startDate
    val status = parseStatus(json.optString("status"))
    val levelsArr = json.optJSONArray("required_approval_levels")
    val levels = if (levelsArr != null && levelsArr.length() > 0) {
      buildList { for (i in 0 until levelsArr.length()) levelsArr.optString(i).takeIf(String::isNotBlank)?.let(::add) }
    } else {
      listOf("MANAGER", "HR_ADMIN")
    }
    val steps = parseArray(json.optJSONArray("approval_steps")) { s ->
      LeaveApprovalStepRecord(
        levelNo = s.optInt("level_no", 1),
        approverRole = s.optString("approver_role"),
        approverUserId = s.optStringOrNull("approver_user_id"),
        delegatedFromUserId = s.optStringOrNull("delegated_from_user_id"),
        decision = s.optString("decision", "PENDING"),
        comment = s.optString("comment"),
        decidedAtEpochMs = s.optStringOrNull("decided_at")?.let(::parseIsoEpochMs),
      )
    }
    val docs = parseArray(json.optJSONArray("documents")) { d ->
      parseLeaveDocument(d, tenantId, id, empId)
    }
    val syncAt = json.optStringOrNull("attendance_synced_at")?.let(::parseIsoEpochMs)
    val syncStatus = when {
      status == LeaveLifecycleStatus.APPROVED && syncAt != null -> LeaveAttendanceSyncStatus.APPROVED_EXCUSED
      status == LeaveLifecycleStatus.CANCELLED && syncAt != null -> LeaveAttendanceSyncStatus.RECONCILED_CANCELLED
      else -> LeaveAttendanceSyncStatus.NOT_APPLICABLE
    }
    return LeaveManagedRequest(
      id = id,
      requestNumber = json.optString("request_number", id),
      tenantId = tenantId,
      employeeId = empId,
      employeeName = json.optString("employee_name").ifBlank { fallbackEmployeeName },
      employmentStatus = json.optString("employment_status", "PKWTT"),
      branchId = json.optStringOrNull("branch_id"),
      departmentId = json.optStringOrNull("department_id"),
      departmentName = json.optString("department_name"),
      leaveTypeId = json.optString("leave_type_id"),
      leaveTypeCode = json.optString("leave_type_code").ifBlank { fallbackTypeCode },
      leaveTypeName = json.optString("leave_type_name").ifBlank { fallbackTypeName },
      startDate = startDate,
      endDate = endDate,
      halfDayPeriod = runCatching { HalfDayPeriod.valueOf(json.optString("half_day_period")) }
        .getOrDefault(HalfDayPeriod.FULL_DAY),
      durationUnits = json.optDouble("duration_units", 0.0),
      workingDaysCount = json.optInt("working_days_count", 0),
      reason = json.optString("reason"),
      additionalNote = json.optString("additional_note"),
      delegateName = json.optString("delegate_name"),
      status = status,
      currentApprovalLevel = json.optInt("current_approval_level", 1).coerceAtLeast(1),
      requiredApprovalLevels = levels,
      approvalSteps = steps,
      decisionNote = json.optString("decision_note"),
      rejectionReason = json.optString("rejection_reason"),
      cancellationReason = json.optString("cancellation_reason"),
      documents = docs,
      balanceRefId = json.optStringOrNull("balance_reservation_ref_id"),
      attendanceSyncStatus = syncStatus,
      attendanceSyncedAtEpochMs = syncAt,
      revisionNumber = json.optInt("revision_number", 1).coerceAtLeast(1),
      version = json.optInt("version", 1).coerceAtLeast(1),
      idempotencyKey = json.optString("idempotency_key", id),
      createdByUserId = json.optString("created_by_user_id"),
      submittedAtEpochMs = json.optStringOrNull("submitted_at")?.let(::parseIsoEpochMs) ?: 0L,
      updatedAtEpochMs = json.optStringOrNull("updated_at")?.let(::parseIsoEpochMs) ?: 0L,
    )
  }

  fun parseLeaveDocument(
    json: JSONObject,
    tenantId: String,
    requestId: String,
    fallbackEmployeeId: String,
  ): LeaveDocumentRecord {
    assertTenant(json, tenantId)
    return LeaveDocumentRecord(
      id = json.optString("id").ifBlank { throw IllegalStateException("ID dokumen cuti kosong.") },
      tenantId = tenantId,
      leaveRequestId = json.optString("leave_request_id").ifBlank { requestId },
      employeeId = fallbackEmployeeId,
      fileName = json.optString("file_name"),
      extension = json.optString("extension"),
      mimeType = json.optString("mime_type", "application/octet-stream"),
      sizeBytes = json.optLong("size_bytes", 0L),
      storagePath = json.optString("storage_path"),
      sha256Hash = json.optString("sha256_hash"),
      isPrivate = json.optBoolean("is_private", true),
      isActive = json.optBoolean("is_active", true),
      replacedByDocumentId = json.optStringOrNull("replaced_by_attachment_id"),
      uploadedByUserId = json.optString("uploaded_by_user_id"),
      uploadedAtEpochMs = json.optStringOrNull("created_at")?.let(::parseIsoEpochMs) ?: 0L,
    )
  }

  fun parseUploadAuthorization(json: JSONObject): LeaveUploadAuthorization =
    LeaveUploadAuthorization(
      bucketId = json.optString("bucket_id", "leave-attachments"),
      storageObjectPath = json.optString("storage_object_path")
        .ifBlank { throw IllegalStateException("Server tidak mengembalikan path penyimpanan privat.") },
      storagePath = json.optString("storage_path")
        .ifBlank { throw IllegalStateException("Server tidak mengembalikan storage_path privat.") },
      fileName = json.optString("file_name"),
      signedUploadUrl = json.optString("signed_upload_url")
        .ifBlank { throw IllegalStateException("Server tidak mengembalikan signed upload URL.") },
      signedUploadToken = json.optStringOrNull("signed_upload_token"),
    )

  private fun parseStatusHistory(json: JSONObject, tenantId: String): LeaveStatusHistoryEntry =
    LeaveStatusHistoryEntry(
      id = json.optString("id"),
      tenantId = tenantId,
      leaveRequestId = json.optString("leave_request_id"),
      previousStatus = json.optStringOrNull("previous_status")?.let(::parseStatus),
      newStatus = parseStatus(json.optString("new_status")),
      actorUserId = json.optString("actor_user_id"),
      actorRole = json.optString("actor_role"),
      comment = json.optString("comment"),
      idempotencyKey = json.optStringOrNull("idempotency_key"),
      transitionedAtEpochMs = json.optStringOrNull("transitioned_at")?.let(::parseIsoEpochMs) ?: 0L,
    )

  private fun parseBalanceRef(json: JSONObject, tenantId: String): LeaveBalanceIntegrationRef {
    assertTenant(json, tenantId)
    return LeaveBalanceIntegrationRef(
      id = json.optString("id"),
      tenantId = tenantId,
      leaveRequestId = json.optString("leave_request_id"),
      employeeId = json.optString("employee_id"),
      leaveTypeId = json.optString("leave_type_id"),
      linkedTransactionId = json.optStringOrNull("leave_transaction_id"),
      reservedUnits = json.optDouble("reserved_units", 0.0),
      consumedUnits = json.optDouble("consumed_units", 0.0),
      releasedUnits = json.optDouble("released_units", 0.0),
      contractStatus = runCatching {
        LeaveBalanceContractStatus.valueOf(json.optString("contract_status"))
      }.getOrDefault(LeaveBalanceContractStatus.NOT_REQUIRED),
      idempotencyKey = json.optString("idempotency_key"),
    )
  }

  private fun parseAuditLog(json: JSONObject, tenantId: String): LeaveAuditLogEntry {
    assertTenant(json, tenantId)
    return LeaveAuditLogEntry(
      id = json.optString("id"),
      tenantId = tenantId,
      entityType = json.optString("entity_type"),
      entityId = json.optStringOrNull("entity_id"),
      action = json.optString("action"),
      actorUserId = json.optString("actor_user_id"),
      actorRole = json.optString("actor_role"),
      summary = json.optString("summary"),
      createdAtEpochMs = json.optStringOrNull("created_at")?.let(::parseIsoEpochMs) ?: 0L,
    )
  }

  private fun parseStatus(raw: String): LeaveLifecycleStatus =
    when (raw.trim().uppercase(Locale.US)) {
      "DRAFT" -> LeaveLifecycleStatus.DRAFT
      "SUBMITTED" -> LeaveLifecycleStatus.SUBMITTED
      "PENDING", "PENDING_APPROVAL" -> LeaveLifecycleStatus.PENDING_APPROVAL
      "AWAITING_DOCUMENT" -> LeaveLifecycleStatus.AWAITING_DOCUMENT
      "NEEDS_REVISION" -> LeaveLifecycleStatus.NEEDS_REVISION
      "APPROVED" -> LeaveLifecycleStatus.APPROVED
      "REJECTED" -> LeaveLifecycleStatus.REJECTED
      "CANCEL_REQUESTED" -> LeaveLifecycleStatus.CANCEL_REQUESTED
      "CANCELLED", "CANCELED" -> LeaveLifecycleStatus.CANCELLED
      "WITHDRAWN" -> LeaveLifecycleStatus.WITHDRAWN
      else -> throw IllegalStateException("Status pengajuan cuti dari server tidak dikenal: $raw")
    }

  private fun assertTenant(json: JSONObject, expectedTenantId: String) {
    val rowTenant = json.optString("tenant_id")
    if (rowTenant.isNotBlank() && rowTenant != expectedTenantId) {
      throw SecurityException("Respons cuti mengandung data tenant lain.")
    }
  }

  private inline fun <T> parseArray(arr: JSONArray?, mapper: (JSONObject) -> T): List<T> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        add(mapper(obj))
      }
    }
  }

  private fun JSONArray.toStringSet(): Set<String> = buildSet {
    for (i in 0 until length()) {
      optString(i).trim().takeIf(String::isNotEmpty)?.let(::add)
    }
  }

  private fun JSONObject.optStringOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }

  private fun parseIsoEpochMs(raw: String): Long? {
    val normalized = raw.replace(Regex("\\.\\d+(?=[+-]\\d{2}:?\\d{2}$|Z$)"), "")
    val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply {
      isLenient = false
      timeZone = TimeZone.getTimeZone("UTC")
    }
    return runCatching { parser.parse(normalized)?.time }.getOrNull()
  }
}
