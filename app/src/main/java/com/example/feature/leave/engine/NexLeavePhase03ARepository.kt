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
import kotlinx.coroutines.CancellationException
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

sealed class LeaveSyncState {
  data object Idle : LeaveSyncState()
  data object Loading : LeaveSyncState()
  data object Ready : LeaveSyncState()
  data object Empty : LeaveSyncState()
  data class Error(val message: String) : LeaveSyncState()
}

/**
 * Thread-safe repository fronting [LeavePhase03AEngine] and NexHR's `nexhr-attendance-gateway`
 * Phase 03A actions.
 *
 * Production invariants:
 * - Uses ONLY `SUPABASE_ANON_KEY` + user Bearer JWT via [SupabaseAttendanceCoreDataSource]; NEVER `service_role`.
 * - In live Supabase mode, server JSON responses are the single source of truth (no local UUID/version drift).
 * - Fails closed on remote errors: never silently falls back to fake/local mutation results.
 * - Reports honest [LeaveBackendConnectivity.BLOCKED_NOT_CONFIGURED] when live Supabase credentials/JWT are absent.
 */
class NexLeavePhase03ARepository(
  private val engine: LeavePhase03AEngine = LeavePhase03AEngine(),
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  initialState: LeaveEngineState = LeaveEngineState(),
  private val onAttendanceExceptionReconcile: ((LeaveManagedRequest, String) -> Unit)? = null,
) {
  private val mutex = Mutex()
  private val _stateFlow = MutableStateFlow(initialState)
  val stateFlow: StateFlow<LeaveEngineState> = _stateFlow.asStateFlow()

  private val _syncState = MutableStateFlow<LeaveSyncState>(LeaveSyncState.Idle)
  val syncState: StateFlow<LeaveSyncState> = _syncState.asStateFlow()

  private val _remoteBalanceSummaries = MutableStateFlow<List<LeaveBalanceSummarySnapshot>>(emptyList())
  val remoteBalanceSummaries: StateFlow<List<LeaveBalanceSummarySnapshot>> = _remoteBalanceSummaries.asStateFlow()

  @Volatile private var lastKnownTokenPresent: Boolean = false

  val connectivity: LeaveBackendConnectivity
    get() {
      val configured = configProvider().isConfigured
      val hasSyncToken = accessTokenProvider?.invoke()?.isNotBlank() == true
      return if (configured && (hasSyncToken || lastKnownTokenPresent || suspendAccessTokenProvider != null)) {
        LeaveBackendConnectivity.CONNECTED
      } else {
        LeaveBackendConnectivity.BLOCKED_NOT_CONFIGURED
      }
    }

  fun attachSuspendTokenProvider(provider: (suspend () -> String?)?) {
    if (provider != null) {
      suspendAccessTokenProvider = provider
    }
  }

  private suspend fun resolveJwt(): String? {
    val token = suspendAccessTokenProvider?.invoke()?.trim()?.takeIf(String::isNotEmpty)
      ?: accessTokenProvider?.invoke()?.trim()?.takeIf(String::isNotEmpty)
    lastKnownTokenPresent = token != null
    return token
  }

  private suspend fun <T> runRemote(block: suspend () -> T): Result<T> = try {
    Result.success(block())
  } catch (cancelled: CancellationException) {
    throw cancelled
  } catch (error: Exception) {
    Result.failure(error)
  }

  suspend fun snapshotState(): LeaveEngineState = mutex.withLock { _stateFlow.value }

  suspend fun refreshFromServer(actor: AttendanceActorContext, limit: Int = 200): Result<LeaveEngineState> =
    mutex.withLock {
      val jwt = resolveJwt()
      if (!configProvider().isConfigured || jwt == null) {
        _syncState.value = if (_stateFlow.value.requests.none { it.tenantId == actor.tenantId }) {
          LeaveSyncState.Empty
        } else {
          LeaveSyncState.Ready
        }
        return@withLock Result.failure(
          IllegalStateException("Supabase live belum terhubung atau sesi autentikasi tidak tersedia."),
        )
      }
      _syncState.value = LeaveSyncState.Loading
      val res = runRemote {
        val json = remoteDataSource.callAction(
          bearerJwt = jwt,
          action = "get_leave_bootstrap",
          tenantId = actor.tenantId,
          extra = JSONObject().put("limit", limit.coerceIn(1, 200)),
        )
        LeavePhase03ARemoteMapper.parseBootstrap(json, actor.tenantId)
      }
      if (res.isFailure) {
        val msg = res.exceptionOrNull()?.message ?: "Gagal memuat data cuti dari server."
        _syncState.value = LeaveSyncState.Error(msg)
        return@withLock Result.failure(res.exceptionOrNull()!!)
      }
      val payload = res.getOrThrow()
      val cur = _stateFlow.value
      val merged = cur.copy(
        leaveTypes = cur.leaveTypes.filterNot { it.tenantId == actor.tenantId } + payload.state.leaveTypes,
        policies = cur.policies.filterNot { it.tenantId == actor.tenantId } + payload.state.policies,
        requests = cur.requests.filterNot { it.tenantId == actor.tenantId } + payload.state.requests,
        statusHistory = cur.statusHistory.filterNot { it.tenantId == actor.tenantId } + payload.state.statusHistory,
        balanceRefs = cur.balanceRefs.filterValues { it.tenantId != actor.tenantId } + payload.state.balanceRefs,
        holidays = cur.holidays + payload.state.holidays,
        auditLogs = cur.auditLogs.filterNot { it.tenantId == actor.tenantId } + payload.state.auditLogs,
      )
      _stateFlow.value = merged
      _remoteBalanceSummaries.value = payload.balanceSummaries
      _syncState.value = if (payload.state.requests.isEmpty() && payload.state.leaveTypes.isEmpty()) {
        LeaveSyncState.Empty
      } else {
        LeaveSyncState.Ready
      }
      Result.success(merged)
    }

  suspend fun seedTenantDefaultsIfEmpty(
    tenantId: String,
    today: AttendanceDate,
    holidays: Map<AttendanceDate, String> = emptyMap(),
  ): LeaveEngineState = mutex.withLock {
    // Never seed synthetic defaults when live Supabase is configured with an active token provider.
    if (configProvider().isConfigured && (suspendAccessTokenProvider != null || accessTokenProvider != null)) {
      return@withLock _stateFlow.value
    }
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
      val jwt = resolveJwt()
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runRemote {
          val resp = remoteDataSource.callAction(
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
          val row = resp.optJSONObject("leave_type")
            ?: throw IllegalStateException("Server tidak mengembalikan data jenis cuti.")
          LeavePhase03ARemoteMapper.parseLeaveType(row, actor.tenantId)
        }
        return@withLock remoteRes.onSuccess { saved ->
          val cur = _stateFlow.value
          val nextTypes = cur.leaveTypes.filterNot { it.id == saved.id && it.tenantId == actor.tenantId } + saved
          _stateFlow.value = cur.copy(leaveTypes = nextTypes)
        }
      }
      engine.upsertLeaveType(_stateFlow.value, actor, config).map { (next, saved) ->
        _stateFlow.value = next
        saved
      }
    }

  suspend fun upsertPolicy(actor: AttendanceActorContext, policy: LeavePolicyFoundation): Result<LeavePolicyFoundation> =
    mutex.withLock {
      val jwt = resolveJwt()
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runRemote {
          val resp = remoteDataSource.callAction(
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
              .put("entitlement_reference", policy.entitlementReference)
              .put("accrual_reference", policy.accrualReference)
              .put("carry_over_reference", policy.carryOverReference)
              .put("expiration_reference", policy.expirationReference)
              .put("legal_verification_status", policy.legalVerificationStatus.name),
          )
          val row = resp.optJSONObject("leave_policy")
            ?: throw IllegalStateException("Server tidak mengembalikan data kebijakan cuti.")
          LeavePhase03ARemoteMapper.parseLeavePolicy(row, actor.tenantId)
        }
        return@withLock remoteRes.onSuccess { saved ->
          val cur = _stateFlow.value
          _stateFlow.value = cur.copy(policies = cur.policies + saved)
        }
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
      val jwt = resolveJwt()
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runRemote {
          val resp = remoteDataSource.callAction(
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
          val row = resp.optJSONObject("leave_request")
            ?: throw IllegalStateException("Server tidak mengembalikan data pengajuan cuti.")
          val lt = _stateFlow.value.leaveTypes.firstOrNull { it.id == leaveTypeId && it.tenantId == actor.tenantId }
          LeavePhase03ARemoteMapper.parseLeaveRequest(
            json = row,
            tenantId = actor.tenantId,
            fallbackEmployeeName = actor.fullName,
            fallbackTypeCode = lt?.code.orEmpty(),
            fallbackTypeName = lt?.name.orEmpty(),
          )
        }
        return@withLock remoteRes.onSuccess { req ->
          replaceLocalRequest(req)
          if (req.status == LeaveLifecycleStatus.APPROVED) {
            onAttendanceExceptionReconcile?.invoke(req, actor.authUserId)
          }
        }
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
      val jwt = resolveJwt()
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runRemote {
          val resp = remoteDataSource.callAction(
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
          val row = resp.optJSONObject("leave_request")
            ?: throw IllegalStateException("Server tidak mengembalikan data revisi cuti.")
          val prev = _stateFlow.value.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
          LeavePhase03ARemoteMapper.parseLeaveRequest(
            json = row,
            tenantId = actor.tenantId,
            fallbackEmployeeName = prev?.employeeName ?: actor.fullName,
            fallbackTypeCode = prev?.leaveTypeCode.orEmpty(),
            fallbackTypeName = prev?.leaveTypeName.orEmpty(),
          )
        }
        return@withLock remoteRes.onSuccess { req ->
          replaceLocalRequest(req)
          if (req.status == LeaveLifecycleStatus.APPROVED) {
            onAttendanceExceptionReconcile?.invoke(req, actor.authUserId)
          }
        }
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
      val jwt = resolveJwt()
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runRemote {
          val resp = remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "decide_leave_request",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .put("request_id", requestId)
              .put("decision", decision)
              .put("expected_version", expectedVersion)
              .put("comment", comment),
          )
          val row = resp.optJSONObject("leave_request")
            ?: throw IllegalStateException("Server tidak mengembalikan hasil keputusan cuti.")
          val prev = _stateFlow.value.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
          LeavePhase03ARemoteMapper.parseLeaveRequest(
            json = row,
            tenantId = actor.tenantId,
            fallbackEmployeeName = prev?.employeeName.orEmpty(),
            fallbackTypeCode = prev?.leaveTypeCode.orEmpty(),
            fallbackTypeName = prev?.leaveTypeName.orEmpty(),
          )
        }
        return@withLock remoteRes.onSuccess { req ->
          replaceLocalRequest(req)
          if (req.status in setOf(LeaveLifecycleStatus.APPROVED, LeaveLifecycleStatus.CANCELLED)) {
            onAttendanceExceptionReconcile?.invoke(req, actor.authUserId)
          }
        }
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
      val jwt = resolveJwt()
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runRemote {
          val resp = remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "cancel_leave_request_v2",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .put("request_id", requestId)
              .put("expected_version", expectedVersion)
              .put("reason", reason),
          )
          val row = resp.optJSONObject("leave_request")
            ?: throw IllegalStateException("Server tidak mengembalikan hasil pembatalan cuti.")
          val prev = _stateFlow.value.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
          LeavePhase03ARemoteMapper.parseLeaveRequest(
            json = row,
            tenantId = actor.tenantId,
            fallbackEmployeeName = prev?.employeeName.orEmpty(),
            fallbackTypeCode = prev?.leaveTypeCode.orEmpty(),
            fallbackTypeName = prev?.leaveTypeName.orEmpty(),
          )
        }
        return@withLock remoteRes.onSuccess { req -> replaceLocalRequest(req) }
      }
      engine.cancelOrWithdraw(_stateFlow.value, actor, requestId, expectedVersion, reason, today).map { (next, req) ->
        _stateFlow.value = next
        req
      }
    }

  suspend fun authorizeDocumentUpload(
    actor: AttendanceActorContext,
    requestId: String,
    fileName: String,
    extension: String,
    mimeType: String,
    sizeBytes: Long,
    sha256Hash: String,
  ): Result<LeaveUploadAuthorization> = runRemote {
    val jwt = resolveJwt()
      ?: throw IllegalStateException("Sesi autentikasi tidak tersedia untuk mengunggah dokumen.")
    val resp = remoteDataSource.callAction(
      bearerJwt = jwt,
      action = "authorize_leave_document_upload",
      tenantId = actor.tenantId,
      extra = JSONObject()
        .put("leave_request_id", requestId)
        .put("file_name", fileName)
        .put("extension", extension)
        .put("mime_type", mimeType)
        .put("size_bytes", sizeBytes)
        .put("sha256_hash", sha256Hash),
    )
    LeavePhase03ARemoteMapper.parseUploadAuthorization(resp)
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
      val jwt = resolveJwt()
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runRemote {
          val resp = remoteDataSource.callAction(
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
          val row = resp.optJSONObject("document")
            ?: throw IllegalStateException("Server tidak mengembalikan metadata dokumen.")
          val empId = _stateFlow.value.requests.firstOrNull { it.id == requestId }?.employeeId ?: actor.employeeId.orEmpty()
          LeavePhase03ARemoteMapper.parseLeaveDocument(row, actor.tenantId, requestId, empId)
        }
        return@withLock remoteRes.onSuccess { doc ->
          val cur = _stateFlow.value
          val nextReqs = cur.requests.map { req ->
            if (req.id == requestId && req.tenantId == actor.tenantId) {
              val updatedDocs = req.documents.map {
                if (replacesDocumentId != null && it.id == replacesDocumentId) it.copy(isActive = false, replacedByDocumentId = doc.id) else it
              } + doc
              req.copy(documents = updatedDocs)
            } else {
              req
            }
          }
          _stateFlow.value = cur.copy(requests = nextReqs)
        }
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
      val jwt = resolveJwt()
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runRemote {
          remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "deactivate_leave_document",
            tenantId = actor.tenantId,
            extra = JSONObject()
              .put("attachment_id", documentId)
              .put("reason", reason),
          )
        }
        return@withLock remoteRes.map {
          val cur = _stateFlow.value
          val nextReqs = cur.requests.map { req ->
            if (req.id == requestId && req.tenantId == actor.tenantId) {
              req.copy(documents = req.documents.map { if (it.id == documentId) it.copy(isActive = false) else it })
            } else {
              req
            }
          }
          _stateFlow.value = cur.copy(requests = nextReqs)
        }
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
      val jwt = resolveJwt()
      if (configProvider().isConfigured && jwt != null) {
        val remoteRes = runRemote {
          val resp = remoteDataSource.callAction(
            bearerJwt = jwt,
            action = "get_leave_document_urls",
            tenantId = actor.tenantId,
            extra = JSONObject().put("leave_request_id", requestId),
          )
          val docsArr = resp.optJSONArray("documents") ?: JSONArray()
          val empId = _stateFlow.value.requests.firstOrNull { it.id == requestId }?.employeeId ?: actor.employeeId.orEmpty()
          buildList {
            for (i in 0 until docsArr.length()) {
              val obj = docsArr.optJSONObject(i) ?: continue
              add(LeavePhase03ARemoteMapper.parseLeaveDocument(obj, actor.tenantId, requestId, empId))
            }
          }
        }
        return@withLock remoteRes
      }
      engine.recordDocumentAccessAudit(_stateFlow.value, actor, requestId).map { (next, docs) ->
        _stateFlow.value = next
        docs
      }
    }

  private fun replaceLocalRequest(req: LeaveManagedRequest) {
    val cur = _stateFlow.value
    val existingIdx = cur.requests.indexOfFirst { it.id == req.id && it.tenantId == req.tenantId }
    val nextReqs = if (existingIdx >= 0) {
      cur.requests.toMutableList().apply {
        val prev = this[existingIdx]
        this[existingIdx] = req.copy(
          documents = req.documents.ifEmpty { prev.documents },
          approvalSteps = req.approvalSteps.ifEmpty { prev.approvalSteps },
        )
      }
    } else {
      listOf(req) + cur.requests
    }
    _stateFlow.value = cur.copy(requests = nextReqs)
    _syncState.value = LeaveSyncState.Ready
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
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
    today: AttendanceDate = AttendanceDate(2026, 12, 30),
  ): NexLeavePhase03ARepository {
    val safeKey = tenantId.ifBlank { "default-tenant" }
    val repo = repositories.getOrPut(safeKey) {
      NexLeavePhase03ARepository(
        accessTokenProvider = accessTokenProvider,
        suspendAccessTokenProvider = suspendAccessTokenProvider,
        initialState = if (SupabaseRuntimeConfig.current().isConfigured && (accessTokenProvider != null || suspendAccessTokenProvider != null)) {
          LeaveEngineState()
        } else {
          LeaveEngineState(
            leaveTypes = LeavePhase03AEngine.defaultLeaveTypes(safeKey, today),
            policies = LeavePhase03AEngine.defaultPolicyFoundations(safeKey, today),
          )
        },
      )
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
