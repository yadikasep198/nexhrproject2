package com.example.feature.leave.engine

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.exception.ExceptionDirectoryState
import com.example.feature.attendance.overtime.OvertimeRequest
import com.example.feature.leave.domain.model.HalfDayPeriod
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

enum class LeaveBackendConnectivity {
  CONNECTED,
  BLOCKED_NOT_CONFIGURED,
}

/**
 * Thread-safe repository fronting [LeavePhase03AEngine] and NexHR's `nexhr-attendance-gateway`
 * Phase 03A actions. Reports honest [LeaveBackendConnectivity.BLOCKED_NOT_CONFIGURED] when live
 * Supabase endpoint/JWT are not configured in this build.
 *
 * Security invariants:
 * - Uses ONLY `SUPABASE_ANON_KEY` + user Bearer JWT via [SupabaseAttendanceCoreDataSource]; NEVER `service_role`.
 * - Enforces tenant isolation, self-approval block, optimistic concurrency, and cross-module attendance/overtime hooks.
 */
class NexLeavePhase03ARepository(
  private val engine: LeavePhase03AEngine = LeavePhase03AEngine(),
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  initialState: LeaveEngineState = LeaveEngineState(),
  private val onAttendanceExceptionReconcile: ((LeaveManagedRequest, String) -> Unit)? = null,
) {
  private val mutex = Mutex()
  private val _stateFlow = MutableStateFlow(initialState)
  val stateFlow: StateFlow<LeaveEngineState> = _stateFlow.asStateFlow()

  val connectivity: LeaveBackendConnectivity
    get() = if (configProvider().isConfigured && accessTokenProvider?.invoke()?.isNotBlank() == true) {
      LeaveBackendConnectivity.CONNECTED
    } else {
      LeaveBackendConnectivity.BLOCKED_NOT_CONFIGURED
    }

  suspend fun snapshotState(): LeaveEngineState = mutex.withLock { _stateFlow.value }

  suspend fun seedTenantDefaultsIfEmpty(
    tenantId: String,
    today: AttendanceDate,
    holidays: Map<AttendanceDate, String> = emptyMap(),
  ): LeaveEngineState = mutex.withLock {
    val cur = _stateFlow.value
    val hasTypes = cur.leaveTypes.any { it.tenantId == tenantId }
    if (!hasTypes) {
      val next = cur.copy(
        leaveTypes = cur.leaveTypes + LeavePhase03AEngine.defaultLeaveTypes(tenantId, today),
        policies = cur.policies + LeavePhase03AEngine.defaultPolicyFoundations(tenantId, today),
        holidays = cur.holidays + holidays,
      )
      _stateFlow.value = next
      next
    } else if (holidays.isNotEmpty()) {
      val next = cur.copy(holidays = cur.holidays + holidays)
      _stateFlow.value = next
      next
    } else {
      cur
    }
  }

  suspend fun syncOvertimeRequests(overtimeRequests: List<OvertimeRequest>): LeaveEngineState =
    mutex.withLock {
      val next = engine.syncOvertimeRequests(_stateFlow.value, overtimeRequests)
      _stateFlow.value = next
      next
    }

  suspend fun upsertLeaveType(actor: AttendanceActorContext, config: LeaveTypeConfig): Result<LeaveTypeConfig> =
    mutex.withLock {
      val jwt = accessTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runCatching {
          remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "upsert_leave_type",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .apply { if (config.id.isNotBlank() && !config.id.startsWith("lt-")) put("id", config.id) }
              .put("code", config.code)
              .put("name", config.name)
              .put("description", config.description)
              .put("category_tier", config.categoryTier.name)
              .put("is_paid", config.isPaid)
              .put("unit", config.unit.name)
              .put("accent_color_key", config.accentColorKey)
              .put("is_active", config.isActive)
              .put("uses_balance", config.usesBalance)
              .put("allow_half_day", config.allowHalfDay)
              .put("requires_attachment", config.requiresAttachment)
              .put("attachment_required_after_days", config.attachmentRequiredAfterDays)
              .put("requires_approval", config.requiresApproval)
              .put("eligible_employment_statuses", JSONArray(config.eligibleEmploymentStatuses.toList()))
              .put("effective_from", config.effectiveFrom.toIsoString())
              .put("effective_to", config.effectiveTo?.toIsoString()),
          )
        }
        if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
      }
      engine.upsertLeaveType(_stateFlow.value, actor, config).map { (next, saved) ->
        _stateFlow.value = next
        saved
      }
    }

  suspend fun upsertPolicy(actor: AttendanceActorContext, policy: LeavePolicyFoundation): Result<LeavePolicyFoundation> =
    mutex.withLock {
      val jwt = accessTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runCatching {
          remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "upsert_leave_policy",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .put("leave_type_id", policy.leaveTypeId)
              .put("policy_name", policy.policyName)
              .put("source_tier", policy.sourceTier.name)
              .put("source_reference", policy.sourceReference)
              .put("effective_from", policy.effectiveFrom.toIsoString())
              .put("effective_to", policy.effectiveTo?.toIsoString())
              .put("min_tenure_months", policy.minTenureMonths)
              .put("max_consecutive_days", policy.maxConsecutiveDays)
              .put("min_notice_days", policy.minNoticeDays)
              .put("include_weekends", policy.includeWeekends)
              .put("include_public_holidays", policy.includePublicHolidays)
              .put("allow_half_day", policy.allowHalfDay)
              .put("allow_negative_balance", policy.allowNegativeBalance)
              .put("reserve_on_submit", policy.reserveOnSubmit)
              .put("requires_attachment", policy.requiresAttachment)
              .put("requires_approval", policy.requiresApproval)
              .put("allow_past_date_requests", policy.allowPastDateRequests)
              .put("max_past_days", policy.maxPastDays)
              .put("legal_verification_status", policy.legalVerificationStatus.name),
          )
        }
        if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
      }
      engine.upsertPolicy(_stateFlow.value, actor, policy).map { (next, saved) ->
        _stateFlow.value = next
        saved
      }
    }

  suspend fun submitLeaveRequest(
    actor: AttendanceActorContext,
    leaveTypeId: String,
    startDate: AttendanceDate,
    endDate: AttendanceDate,
    halfDayPeriod: HalfDayPeriod = HalfDayPeriod.FULL_DAY,
    reason: String,
    additionalNote: String = "",
    delegateName: String = "",
    employmentStatus: String = "PKWTT",
    saveAsDraft: Boolean = false,
    documents: List<LeaveDocumentRecord> = emptyList(),
    idempotencyKey: String,
    today: AttendanceDate,
    hireDate: AttendanceDate? = null,
  ): Result<LeaveManagedRequest> =
    mutex.withLock {
      val jwt = accessTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runCatching {
          remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "submit_leave_request_v2",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .put("leave_type_id", leaveTypeId)
              .put("start_date", startDate.toIsoString())
              .put("end_date", endDate.toIsoString())
              .put("half_day_period", halfDayPeriod.name)
              .put("reason", reason)
              .put("additional_note", additionalNote)
              .put("delegate_name", delegateName)
              .put("save_as_draft", saveAsDraft)
              .put("has_attachment", documents.any { it.isActive })
              .put("idempotency_key", idempotencyKey),
          )
        }
        if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
      }
      engine.submitLeaveRequest(
        state = _stateFlow.value,
        actor = actor,
        leaveTypeId = leaveTypeId,
        startDate = startDate,
        endDate = endDate,
        halfDayPeriod = halfDayPeriod,
        reason = reason,
        additionalNote = additionalNote,
        delegateName = delegateName,
        employmentStatus = employmentStatus,
        saveAsDraft = saveAsDraft,
        documents = documents,
        idempotencyKey = idempotencyKey,
        today = today,
        hireDate = hireDate,
      ).map { (next, req) ->
        _stateFlow.value = next
        if (req.status == LeaveLifecycleStatus.APPROVED) {
          onAttendanceExceptionReconcile?.invoke(req, actor.authUserId)
        }
        req
      }
    }

  suspend fun editDraftOrResubmitRevision(
    actor: AttendanceActorContext,
    requestId: String,
    expectedVersion: Int,
    newLeaveTypeId: String? = null,
    newStartDate: AttendanceDate? = null,
    newEndDate: AttendanceDate? = null,
    newHalfDayPeriod: HalfDayPeriod? = null,
    newReason: String? = null,
    newAdditionalNote: String? = null,
    newDelegateName: String? = null,
    newDocuments: List<LeaveDocumentRecord>? = null,
    keepAsDraft: Boolean = false,
    idempotencyKey: String? = null,
    today: AttendanceDate,
    hireDate: AttendanceDate? = null,
  ): Result<LeaveManagedRequest> =
    mutex.withLock {
      val jwt = accessTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runCatching {
          remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "submit_draft_or_revision_leave_request",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .put("request_id", requestId)
              .put("expected_version", expectedVersion)
              .put("leave_type_id", newLeaveTypeId)
              .put("start_date", newStartDate?.toIsoString())
              .put("end_date", newEndDate?.toIsoString())
              .put("half_day_period", newHalfDayPeriod?.name)
              .put("reason", newReason)
              .put("additional_note", newAdditionalNote)
              .put("delegate_name", newDelegateName)
              .put("keep_as_draft", keepAsDraft)
              .put("idempotency_key", idempotencyKey),
          )
        }
        if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
      }
      engine.editDraftOrResubmitRevision(
        state = _stateFlow.value,
        actor = actor,
        requestId = requestId,
        expectedVersion = expectedVersion,
        newLeaveTypeId = newLeaveTypeId,
        newStartDate = newStartDate,
        newEndDate = newEndDate,
        newHalfDayPeriod = newHalfDayPeriod,
        newReason = newReason,
        newAdditionalNote = newAdditionalNote,
        newDelegateName = newDelegateName,
        newDocuments = newDocuments,
        keepAsDraft = keepAsDraft,
        today = today,
        hireDate = hireDate,
      ).map { (next, req) ->
        _stateFlow.value = next
        if (req.status == LeaveLifecycleStatus.APPROVED) {
          onAttendanceExceptionReconcile?.invoke(req, actor.authUserId)
        }
        req
      }
    }

  suspend fun decideLeaveRequest(
    actor: AttendanceActorContext,
    requestId: String,
    decision: String,
    expectedVersion: Int,
    comment: String = "",
    delegatedFromUserId: String? = null,
    today: AttendanceDate,
  ): Result<LeaveManagedRequest> =
    mutex.withLock {
      val jwt = accessTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runCatching {
          remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "decide_leave_request",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .put("request_id", requestId)
              .put("decision", decision)
              .put("expected_version", expectedVersion)
              .put("comment", comment),
          )
        }
        if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
      }
      engine.decideLeaveRequest(
        state = _stateFlow.value,
        actor = actor,
        requestId = requestId,
        decision = decision,
        expectedVersion = expectedVersion,
        comment = comment,
        delegatedFromUserId = delegatedFromUserId,
        today = today,
      ).map { (next, req) ->
        _stateFlow.value = next
        if (req.status in setOf(LeaveLifecycleStatus.APPROVED, LeaveLifecycleStatus.CANCELLED)) {
          onAttendanceExceptionReconcile?.invoke(req, actor.authUserId)
        }
        req
      }
    }

  suspend fun cancelOrWithdraw(
    actor: AttendanceActorContext,
    requestId: String,
    expectedVersion: Int,
    reason: String,
    today: AttendanceDate,
  ): Result<LeaveManagedRequest> =
    mutex.withLock {
      val jwt = accessTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runCatching {
          remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "cancel_leave_request_v2",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .put("request_id", requestId)
              .put("expected_version", expectedVersion)
              .put("reason", reason),
          )
        }
        if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
      }
      engine.cancelOrWithdraw(_stateFlow.value, actor, requestId, expectedVersion, reason, today).map { (next, req) ->
        _stateFlow.value = next
        req
      }
    }

  suspend fun attachDocument(
    actor: AttendanceActorContext,
    requestId: String,
    fileName: String,
    extension: String,
    mimeType: String,
    sizeBytes: Long,
    storagePath: String,
    sha256Hash: String,
    replacesDocumentId: String? = null,
  ): Result<LeaveDocumentRecord> =
    mutex.withLock {
      val jwt = accessTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runCatching {
          remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "register_leave_document",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .put("leave_request_id", requestId)
              .put("file_name", fileName)
              .put("extension", extension)
              .put("mime_type", mimeType)
              .put("size_bytes", sizeBytes)
              .put("storage_path", storagePath)
              .put("sha256_hash", sha256Hash)
              .put("replaces_attachment_id", replacesDocumentId),
          )
        }
        if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
      }
      engine.attachDocument(
        state = _stateFlow.value,
        actor = actor,
        requestId = requestId,
        fileName = fileName,
        extension = extension,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        storagePath = storagePath,
        sha256Hash = sha256Hash,
        replacesDocumentId = replacesDocumentId,
      ).map { (next, doc) ->
        _stateFlow.value = next
        doc
      }
    }

  suspend fun deactivateDocument(
    actor: AttendanceActorContext,
    requestId: String,
    documentId: String,
    reason: String = "Dinonaktifkan pengguna",
  ): Result<Unit> =
    mutex.withLock {
      val jwt = accessTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runCatching {
          remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "deactivate_leave_document",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .put("attachment_id", documentId)
              .put("reason", reason),
          )
        }
        if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
      }
      engine.deactivateDocument(_stateFlow.value, actor, requestId, documentId, reason).map { next ->
        _stateFlow.value = next
      }
    }

  suspend fun accessPrivateDocuments(
    actor: AttendanceActorContext,
    requestId: String,
  ): Result<List<LeaveDocumentRecord>> =
    mutex.withLock {
      val jwt = accessTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runCatching {
          remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "get_leave_document_urls",
            tenantId = actor.tenantId,
            extra = JSONObject().put("leave_request_id", requestId),
          )
        }
        if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
      }
      engine.recordDocumentAccessAudit(_stateFlow.value, actor, requestId).map { (next, docs) ->
        _stateFlow.value = next
        docs
      }
    }

  fun reconcileExceptionDirectory(
    exceptionDirectoryState: ExceptionDirectoryState,
    request: LeaveManagedRequest,
    actorUserId: String,
  ): ExceptionDirectoryState = engine.reconcileWithAttendanceExceptions(exceptionDirectoryState, request, actorUserId)
}

/**
 * Shared session-scoped Leave Repository registry keyed by `tenantId`, allowing
 * Employee, Supervisor, Manager, HR Admin, and Tenant Owner inside the same tenant
 * session to share consistent Phase 03A state transitions cleanly without creating
 * isolated mock silos per role screen.
 */
object NexSharedLeaveRepositoryRegistry {
  private val repositories = ConcurrentHashMap<String, NexLeavePhase03ARepository>()

  fun forTenant(
    tenantId: String,
    accessTokenProvider: (() -> String?)? = null,
    today: AttendanceDate = AttendanceDate(2026, 12, 30),
  ): NexLeavePhase03ARepository {
    val safeKey = tenantId.ifBlank { "default-tenant" }
    return repositories.getOrPut(safeKey) {
      NexLeavePhase03ARepository(
        accessTokenProvider = accessTokenProvider,
        initialState = LeaveEngineState(
          leaveTypes = LeavePhase03AEngine.defaultLeaveTypes(safeKey, today),
          policies = LeavePhase03AEngine.defaultPolicyFoundations(safeKey, today),
        ),
      )
    }
  }
}
