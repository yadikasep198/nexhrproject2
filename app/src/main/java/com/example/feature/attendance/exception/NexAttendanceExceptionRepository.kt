package com.example.feature.attendance.exception

import com.example.core.auth.AuthBackendMode
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreRecord
import com.example.feature.attendance.core.AttendancePolicyConfig
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.attendance.shift.ScheduleExceptionRecord
import com.example.feature.attendance.shift.ShiftDefinition
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * NEXHR PHASE 02E — LATE ARRIVAL, EARLY DEPARTURE & ABSENCE REPOSITORY
 *
 * Uses `nexhr-attendance-gateway` Edge Function when live Supabase credentials are configured.
 * Reports `AuthBackendMode.BLOCKED_NOT_CONFIGURED` honestly when credentials are missing.
 */
class NexAttendanceExceptionRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val engine: AttendanceExceptionEngine = AttendanceExceptionEngine(),
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
) {
  private val txMutex = Mutex()
  private var directoryState = ExceptionDirectoryState()

  val mode: AuthBackendMode
    get() =
      if (configProvider().isConfigured) AuthBackendMode.LIVE_SUPABASE
      else AuthBackendMode.BLOCKED_NOT_CONFIGURED

  fun snapshotState(): ExceptionDirectoryState = directoryState

  suspend fun detectAndSync(
    actor: AttendanceActorContext,
    targetEmployeeId: String,
    targetEmployeeName: String,
    targetEmployeeNumber: String? = null,
    targetBranchId: String? = null,
    targetBranchName: String = "",
    targetDepartmentId: String? = null,
    targetDepartmentName: String = "",
    workDateIso: String,
    shift: ShiftDefinition?,
    policy: AttendancePolicyConfig,
    attendanceRecord: AttendanceCoreRecord?,
    holidaysIso: Set<String> = emptySet(),
    scheduleExceptions: List<ScheduleExceptionRecord> = emptyList(),
    approvedLeaveRequestId: String? = null,
    preApprovedEarlyPermit: Boolean = false,
    idempotencySeed: String = "sync",
    bearerJwt: String? = null,
  ): Result<ExceptionDirectoryState> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "detect_attendance_exceptions",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("work_date", workDateIso)
            .put("employee_id", targetEmployeeId)
            .put("idempotency_key", idempotencySeed),
        )
      }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.detectAndSyncForEmployeeDay(
      state = directoryState,
      actor = actor,
      targetEmployeeId = targetEmployeeId,
      targetEmployeeName = targetEmployeeName,
      targetEmployeeNumber = targetEmployeeNumber,
      targetBranchId = targetBranchId,
      targetBranchName = targetBranchName,
      targetDepartmentId = targetDepartmentId,
      targetDepartmentName = targetDepartmentName,
      workDateIso = workDateIso,
      shift = shift,
      policy = policy,
      attendanceRecord = attendanceRecord,
      holidaysIso = holidaysIso,
      scheduleExceptions = scheduleExceptions,
      approvedLeaveRequestId = approvedLeaveRequestId,
      preApprovedEarlyPermit = preApprovedEarlyPermit,
      idempotencySeed = idempotencySeed,
    ).onSuccess { directoryState = it }
  }

  suspend fun listExceptions(
    actor: AttendanceActorContext,
    filter: ExceptionFilter = ExceptionFilter(),
    limit: Int = 30,
    offset: Int = 0,
    bearerJwt: String? = null,
  ): Result<List<AttendanceExceptionRecord>> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "list_attendance_exceptions",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("domain", filter.domain?.wireName)
            .put("status", filter.status?.wireName)
            .put("branch_id", filter.branchId)
            .put("department_id", filter.departmentId)
            .put("employee_id", filter.employeeId)
            .put("from_date", filter.fromDateIso)
            .put("to_date", filter.toDateIso)
            .put("limit", limit)
            .put("offset", offset),
        )
      }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
      val parsed = parseRemoteExceptions(remote.getOrThrow())
      if (parsed.isNotEmpty()) {
        txMutex.withLock {
          directoryState = directoryState.copy(exceptions = directoryState.exceptions + parsed.associateBy { it.id })
        }
      }
      return Result.success(parsed)
    }
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi autentikasi berakhir."))
    val all = engine.filterExceptions(directoryState, actor, filter)
    val safeOffset = offset.coerceAtLeast(0).coerceAtMost(all.size)
    val safeEnd = (safeOffset + limit.coerceIn(1, 100)).coerceAtMost(all.size)
    return Result.success(all.subList(safeOffset, safeEnd))
  }

  suspend fun submitClarification(
    actor: AttendanceActorContext,
    exceptionId: String? = null,
    requestKind: ClarificationKind,
    absenceCategory: AbsenceCategory = AbsenceCategory.PERSONAL_LEAVE,
    reasonCategory: String = "KENDALA_TRANSPORTASI",
    reasonDetail: String,
    workDateIso: String,
    endDateIso: String = workDateIso,
    shiftLabel: String = "",
    idempotencyKey: String,
    bearerJwt: String? = null,
  ): Result<AttendanceExceptionRecord> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "submit_exception_clarification",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("exception_id", exceptionId)
            .put("request_kind", requestKind.wireName)
            .put("absence_category", absenceCategory.wireName)
            .put("reason_category", reasonCategory)
            .put("reason_detail", reasonDetail)
            .put("idempotency_key", idempotencyKey)
            .put("start_date", workDateIso)
            .put("end_date", endDateIso)
            .put("work_date", workDateIso),
        )
      }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.submitClarification(
      state = directoryState,
      actor = actor,
      exceptionId = exceptionId,
      requestKind = requestKind,
      absenceCategory = absenceCategory,
      reasonCategory = reasonCategory,
      reasonDetail = reasonDetail,
      workDateIso = workDateIso,
      endDateIso = endDateIso,
      shiftLabel = shiftLabel,
      idempotencyKey = idempotencyKey,
    ).map { (next, rec) ->
      directoryState = next
      rec
    }
  }

  suspend fun reviewException(
    actor: AttendanceActorContext,
    exceptionId: String,
    decision: ApprovalDecision,
    reason: String = "",
    hrNote: String? = null,
    idempotencyKey: String? = null,
    bearerJwt: String? = null,
  ): Result<AttendanceExceptionRecord> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "review_attendance_exception",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("exception_id", exceptionId)
            .put("decision", decision.wireName)
            .put("reason", reason)
            .put("hr_note", hrNote)
            .put("idempotency_key", idempotencyKey),
        )
      }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.reviewException(
      state = directoryState,
      actor = actor,
      exceptionId = exceptionId,
      decision = decision,
      reason = reason,
      hrNote = hrNote,
    ).map { (next, rec) ->
      directoryState = next
      rec
    }
  }

  suspend fun attachDocument(
    actor: AttendanceActorContext,
    exceptionId: String,
    fileName: String,
    mimeType: String,
    fileSizeBytes: Long,
    sha256Hex: String,
    idempotencyKey: String,
    bearerJwt: String? = null,
  ): Result<ExceptionDocumentRecord> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "authorize_exception_document",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("exception_id", exceptionId)
            .put("file_name", fileName)
            .put("mime_type", mimeType)
            .put("file_size_bytes", fileSizeBytes)
            .put("sha256_hex", sha256Hex)
            .put("idempotency_key", idempotencyKey),
        )
      }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.attachSupportingDocument(
      state = directoryState,
      actor = actor,
      exceptionId = exceptionId,
      fileName = fileName,
      mimeType = mimeType,
      fileSizeBytes = fileSizeBytes,
      sha256Hex = sha256Hex,
      idempotencyKey = idempotencyKey,
    ).map { (next, doc) ->
      directoryState = next
      doc
    }
  }

  suspend fun confirmDocumentUpload(
    actor: AttendanceActorContext,
    documentId: String,
    bearerJwt: String? = null,
  ): Result<Unit> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "confirm_exception_document",
          tenantId = actor.tenantId,
          extra = JSONObject().put("document_id", documentId),
        )
      }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
    }
    txMutex.withLock {
      val updated = directoryState.documents.map { d ->
        if (d.id == documentId && d.tenantId == actor.tenantId) d.copy(status = ExceptionDocumentStatus.UPLOADED) else d
      }
      directoryState = directoryState.copy(documents = updated)
    }
    return Result.success(Unit)
  }

  data class ExceptionDetailBundle(
    val record: AttendanceExceptionRecord,
    val clarifications: List<ClarificationRequestRecord>,
    val approvals: List<ExceptionApprovalEntry>,
    val documents: List<ExceptionDocumentRecord>,
    val auditLogs: List<ExceptionAuditEntry>,
  )

  suspend fun getDetail(
    actor: AttendanceActorContext,
    exceptionId: String,
    bearerJwt: String? = null,
  ): Result<ExceptionDetailBundle> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "get_exception_detail",
          tenantId = actor.tenantId,
          extra = JSONObject().put("exception_id", exceptionId),
        )
      }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
      val root = remote.getOrThrow()
      val excObj = root.optJSONObject("exception")
        ?: return Result.failure(IllegalStateException("Detail exception tidak ditemukan."))
      val base = directoryState.exceptions[exceptionId]
      val parsedRec = parseExceptionObject(excObj, fallback = base)
      val clarifs = parseClarifications(root)
      val approvals = parseApprovals(root)
      val docs = parseDocuments(root)
      val audits = parseAudits(root, parsedRec)
      return Result.success(ExceptionDetailBundle(parsedRec, clarifs, approvals, docs, audits))
    }
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    val rec = directoryState.exceptions[exceptionId]
      ?: return Result.failure(IllegalArgumentException("Data exception tidak ditemukan."))
    if (!engine.canViewRecord(actor, rec)) {
      return Result.failure(SecurityException("Tidak diizinkan melihat detail exception ini."))
    }
    return Result.success(
      ExceptionDetailBundle(
        record = rec,
        clarifications = directoryState.clarifications.filter { it.exceptionRecordId == exceptionId },
        approvals = directoryState.approvals.filter { it.exceptionRecordId == exceptionId },
        documents = directoryState.documents.filter { it.exceptionRecordId == exceptionId },
        auditLogs = directoryState.auditLogs.filter { it.exceptionRecordId == exceptionId },
      )
    )
  }

  suspend fun getSummary(
    actor: AttendanceActorContext,
    filter: ExceptionFilter = ExceptionFilter(),
    bearerJwt: String? = null,
  ): Result<ExceptionPeriodSummary> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote = runCatching {
        remoteDataSource.callAction(
          bearerJwt = bearerJwt,
          action = "get_exception_summary",
          tenantId = actor.tenantId,
          extra = JSONObject()
            .put("branch_id", filter.branchId)
            .put("department_id", filter.departmentId)
            .put("employee_id", filter.employeeId)
            .put("from_date", filter.fromDateIso)
            .put("to_date", filter.toDateIso),
        )
      }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
      val obj = remote.getOrThrow()
      return Result.success(
        ExceptionPeriodSummary(
          totalExceptions = obj.optInt("total_exceptions", 0),
          lateCount = obj.optInt("late_count", 0),
          earlyDepartureCount = obj.optInt("early_departure_count", 0),
          absenceCount = obj.optInt("absence_count", 0),
          pendingReviewCount = obj.optInt("pending_review_count", 0),
          approvedOrResolvedCount = obj.optInt("approved_count", 0),
          rejectedCount = obj.optInt("rejected_count", 0),
          totalLateMinutes = obj.optInt("total_late_minutes", 0),
          totalEarlyDepartureMinutes = obj.optInt("total_early_minutes", 0),
        )
      )
    }
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    val filtered = engine.filterExceptions(directoryState, actor, filter)
    return Result.success(engine.computeSummary(filtered))
  }

  private fun JSONObject.optCleanString(key: String, default: String = ""): String =
    optString(key, default).takeIf { it.isNotBlank() && it != "null" } ?: default

  private fun parseExceptionObject(o: JSONObject, fallback: AttendanceExceptionRecord? = null): AttendanceExceptionRecord {
    val domainStr = o.optCleanString("exception_domain", fallback?.domain?.wireName ?: "LATE_ARRIVAL")
    val domain = ExceptionDomain.entries.firstOrNull { it.wireName == domainStr } ?: ExceptionDomain.LATE_ARRIVAL
    val statusStr = o.optCleanString("status", fallback?.status?.wireName ?: "DETECTED")
    val status = ExceptionWorkflowStatus.entries.firstOrNull { it.wireName == statusStr } ?: ExceptionWorkflowStatus.DETECTED
    val lateCatStr = o.optCleanString("late_category")
    val absCatStr = o.optCleanString("absence_category")
    val workDate = o.optCleanString("work_date", fallback?.workDateIso ?: "")
    return AttendanceExceptionRecord(
      id = o.optCleanString("id", fallback?.id ?: ""),
      tenantId = o.optCleanString("tenant_id", fallback?.tenantId ?: ""),
      employeeId = o.optCleanString("employee_id", fallback?.employeeId ?: ""),
      employeeName = o.optCleanString("employee_name", fallback?.employeeName ?: "Karyawan"),
      employeeNumber = o.optCleanString("employee_code").ifBlank { null } ?: fallback?.employeeNumber,
      branchId = o.optCleanString("branch_id").ifBlank { null } ?: fallback?.branchId,
      branchName = o.optCleanString("branch_name", fallback?.branchName ?: ""),
      departmentId = o.optCleanString("department_id").ifBlank { null } ?: fallback?.departmentId,
      departmentName = o.optCleanString("department_name", fallback?.departmentName ?: ""),
      attendanceRecordId = o.optCleanString("attendance_record_id").ifBlank { null } ?: fallback?.attendanceRecordId,
      domain = domain,
      workDateIso = workDate,
      endDateIso = o.optCleanString("end_date", fallback?.endDateIso ?: workDate),
      timezoneId = o.optCleanString("timezone_id", fallback?.timezoneId ?: "Asia/Jakarta"),
      status = status,
      violationMinutes = o.optInt("violation_minutes", fallback?.violationMinutes ?: 0),
      isViolation = o.optBoolean("is_violation", fallback?.isViolation ?: true),
      shiftLabel = o.optCleanString("shift_label", fallback?.shiftLabel ?: ""),
      isOvernight = o.optBoolean("is_overnight", fallback?.isOvernight ?: false),
      isFlexible = o.optBoolean("is_flexible", fallback?.isFlexible ?: false),
      lateCategory = LateCategory.entries.firstOrNull { it.wireName == lateCatStr } ?: fallback?.lateCategory,
      isPreApprovedPermit = o.optBoolean("is_pre_approved_permit", fallback?.isPreApprovedPermit ?: false),
      allowPostEventReason = o.optBoolean("allow_post_event_reason", fallback?.allowPostEventReason ?: true),
      absenceCategory = AbsenceCategory.entries.firstOrNull { it.wireName == absCatStr } ?: fallback?.absenceCategory,
      linkedLeaveRequestId = o.optCleanString("linked_leave_request_id").ifBlank { null } ?: fallback?.linkedLeaveRequestId,
      reasonCategory = o.optCleanString("reason_category", fallback?.reasonCategory ?: ""),
      reasonDetail = o.optCleanString("reason_detail", fallback?.reasonDetail ?: ""),
      rejectionReason = o.optCleanString("rejection_reason", fallback?.rejectionReason ?: ""),
      hrNote = o.optCleanString("hr_note", fallback?.hrNote ?: ""),
      scheduledTimeLabel = o.optCleanString("scheduled_time_label", fallback?.scheduledTimeLabel ?: "--:--"),
      actualTimeLabel = o.optCleanString("actual_time_label", fallback?.actualTimeLabel ?: "--:--"),
      idempotencyKey = o.optCleanString("id", fallback?.idempotencyKey ?: ""),
      createdAtEpochMs = fallback?.createdAtEpochMs ?: System.currentTimeMillis(),
      updatedAtEpochMs = System.currentTimeMillis(),
    )
  }

  private fun parseRemoteExceptions(root: JSONObject): List<AttendanceExceptionRecord> {
    val arr = root.optJSONArray("items") ?: return emptyList()
    val out = ArrayList<AttendanceExceptionRecord>(arr.length())
    for (i in 0 until arr.length()) {
      val o = arr.optJSONObject(i) ?: continue
      out.add(parseExceptionObject(o))
    }
    return out
  }

  private fun parseClarifications(root: JSONObject): List<ClarificationRequestRecord> {
    val arr = root.optJSONArray("clarifications") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
      val o = arr.optJSONObject(i) ?: return@mapNotNull null
      val kindStr = o.optCleanString("request_kind", "LATE_CLARIFICATION")
      ClarificationRequestRecord(
        id = o.optCleanString("id"),
        tenantId = o.optCleanString("tenant_id"),
        exceptionRecordId = o.optCleanString("exception_record_id"),
        employeeId = o.optCleanString("employee_id"),
        requestKind = ClarificationKind.entries.firstOrNull { it.wireName == kindStr } ?: ClarificationKind.LATE_CLARIFICATION,
        reasonCategory = o.optCleanString("reason_category"),
        reasonDetail = o.optCleanString("reason_detail"),
        status = o.optCleanString("status", "SUBMITTED"),
        reviewerUserId = o.optCleanString("reviewer_user_id").ifBlank { null },
        reviewerNote = o.optCleanString("reviewer_note"),
        idempotencyKey = o.optCleanString("idempotency_key"),
        createdAtEpochMs = System.currentTimeMillis(),
      )
    }
  }

  private fun parseApprovals(root: JSONObject): List<ExceptionApprovalEntry> {
    val arr = root.optJSONArray("approvals") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
      val o = arr.optJSONObject(i) ?: return@mapNotNull null
      val decStr = o.optCleanString("decision", "APPROVED")
      val prevStr = o.optCleanString("previous_status", "SUBMITTED")
      val newStr = o.optCleanString("new_status", "APPROVED")
      ExceptionApprovalEntry(
        id = o.optCleanString("id"),
        tenantId = o.optCleanString("tenant_id"),
        exceptionRecordId = o.optCleanString("exception_record_id"),
        employeeId = o.optCleanString("employee_id"),
        actorUserId = o.optCleanString("actor_user_id"),
        actorRole = o.optCleanString("actor_role"),
        decision = ApprovalDecision.entries.firstOrNull { it.wireName == decStr } ?: ApprovalDecision.APPROVED,
        previousStatus = ExceptionWorkflowStatus.entries.firstOrNull { it.wireName == prevStr } ?: ExceptionWorkflowStatus.SUBMITTED,
        newStatus = ExceptionWorkflowStatus.entries.firstOrNull { it.wireName == newStr } ?: ExceptionWorkflowStatus.APPROVED,
        reason = o.optCleanString("decision_reason"),
        decidedAtEpochMs = System.currentTimeMillis(),
      )
    }
  }

  private fun parseDocuments(root: JSONObject): List<ExceptionDocumentRecord> {
    val arr = root.optJSONArray("documents") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
      val o = arr.optJSONObject(i) ?: return@mapNotNull null
      val stStr = o.optCleanString("upload_status", "AUTHORIZED")
      ExceptionDocumentRecord(
        id = o.optCleanString("id"),
        tenantId = o.optCleanString("tenant_id"),
        exceptionRecordId = o.optCleanString("exception_record_id"),
        employeeId = o.optCleanString("employee_id"),
        bucketId = o.optCleanString("bucket_id", "attendance-exception-docs"),
        storageObjectPath = o.optCleanString("storage_object_path"),
        fileName = o.optCleanString("file_name"),
        mimeType = o.optCleanString("mime_type"),
        fileSizeBytes = o.optLong("file_size_bytes", 0L),
        sha256Hex = o.optCleanString("sha256_hex"),
        status = ExceptionDocumentStatus.entries.firstOrNull { it.name == stStr } ?: ExceptionDocumentStatus.AUTHORIZED,
        uploadedByUserId = o.optCleanString("uploaded_by_user_id"),
        idempotencyKey = o.optCleanString("idempotency_key"),
        createdAtEpochMs = System.currentTimeMillis(),
      )
    }
  }

  private fun parseAudits(root: JSONObject, rec: AttendanceExceptionRecord): List<ExceptionAuditEntry> {
    val arr = root.optJSONArray("audit_logs") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
      val o = arr.optJSONObject(i) ?: return@mapNotNull null
      ExceptionAuditEntry(
        id = o.optCleanString("id"),
        tenantId = rec.tenantId,
        exceptionRecordId = rec.id,
        employeeId = rec.employeeId,
        actorUserId = o.optCleanString("actor_user_id"),
        action = o.optCleanString("action_type"),
        previousState = o.optJSONObject("before_state")?.optCleanString("status") ?: "",
        newState = o.optJSONObject("after_state")?.optCleanString("status") ?: "",
        reason = o.optCleanString("reason"),
        recordedAtEpochMs = System.currentTimeMillis(),
      )
    }
  }
}
