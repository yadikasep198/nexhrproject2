package com.example.feature.lnd

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * NEXHR PHASE 03H — SUPABASE-FIRST LEARNING & DEVELOPMENT REPOSITORY
 *
 * Production invariants:
 * - Supabase PostgreSQL is the SINGLE source of truth.
 * - STRICT FAIL-CLOSED: zero mock fallback, zero static operational catalog/enrollments/certs.
 * - Clears cached state immediately on tenant switch.
 * - hasLoadedOnce guard prevents idle background fetches until opened.
 */
class NexLndRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(LndHubSnapshot())
  val snapshot: StateFlow<LndHubSnapshot> = _snapshot.asStateFlow()

  private val _syncState = MutableStateFlow<LndSyncState>(LndSyncState.Idle)
  val syncState: StateFlow<LndSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var hasLoadedOnce: Boolean = false

  fun attachSuspendTokenProvider(provider: (suspend () -> String?)?) {
    if (provider != null) suspendAccessTokenProvider = provider
  }

  fun updateRealtimeState(state: RealtimeConnectionState) {
    _realtimeState.value = state
    if (
      _lastSyncedAtEpochMs.value != null &&
      state in setOf(
        RealtimeConnectionState.RECONNECTING,
        RealtimeConnectionState.ERROR,
        RealtimeConnectionState.DISCONNECTED,
      )
    ) {
      _isStale.value = true
    }
  }

  private fun guardTenantCache(tenantId: String) {
    val prev = cachedTenantId
    if (prev != null && prev != tenantId) {
      _snapshot.value = LndHubSnapshot()
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
      lastRealtimeEventKey = null
      hasLoadedOnce = false
    }
    cachedTenantId = tenantId
  }

  private suspend fun resolveBearerJwt(explicit: String?): String? {
    if (!explicit.isNullOrBlank()) return explicit
    val susp = suspendAccessTokenProvider?.invoke()
    if (!susp.isNullOrBlank()) return susp
    return accessTokenProvider?.invoke()?.takeIf(String::isNotBlank)
  }

  private suspend fun invokeGateway(
    actor: AttendanceActorContext,
    action: String,
    extra: JSONObject = JSONObject(),
    bearerJwt: String? = null,
  ): Result<JSONObject> {
    guardTenantCache(actor.tenantId)
    if (!configProvider().isConfigured) {
      val msg = "BLOCKED_NOT_CONFIGURED: Supabase belum dikonfigurasi."
      _syncState.value = LndSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = LndSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(SecurityException(msg))
    }
    return try {
      val res = remoteDataSource.callAction(
        bearerJwt = jwt,
        action = action,
        tenantId = actor.tenantId,
        extra = extra,
      )
      Result.success(res)
    } catch (ce: CancellationException) {
      throw ce
    } catch (t: Throwable) {
      val msg = t.message ?: "Gagal berkomunikasi dengan server L&D Supabase."
      _syncState.value = LndSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  suspend fun loadAll(
    actor: AttendanceActorContext,
    bearerJwt: String? = null,
  ): Result<LndHubSnapshot> = mutex.withLock {
    hasLoadedOnce = true
    _syncState.value = LndSyncState.Loading
    val res = invokeGateway(actor, "lnd_bootstrap", JSONObject(), bearerJwt)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val parsed = LndRemoteMapper.parseBootstrap(res.getOrThrow())
    _snapshot.value = parsed
    _lastSyncedAtEpochMs.value = clockEpochMs()
    _isStale.value = false
    _syncState.value = LndSyncState.Success()
    Result.success(parsed)
  }

  private suspend fun refreshQuietlyLocked(actor: AttendanceActorContext, successMessage: String) {
    val bootRes = invokeGateway(actor, "lnd_bootstrap", JSONObject())
    if (bootRes.isSuccess) {
      _snapshot.value = LndRemoteMapper.parseBootstrap(bootRes.getOrThrow())
      _lastSyncedAtEpochMs.value = clockEpochMs()
      _isStale.value = false
    }
    _syncState.value = LndSyncState.Success(successMessage)
  }

  suspend fun onRealtimeEvent(
    table: String,
    eventKey: String,
    actor: AttendanceActorContext,
  ) {
    if (!hasLoadedOnce) return
    if (table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE && eventKey == lastRealtimeEventKey) return
    lastRealtimeEventKey = eventKey
    loadAll(actor)
  }

  suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: LndTenantSettings,
  ): Result<Unit> = mutex.withLock {
    val res = invokeGateway(actor, "lnd_upsert_settings", LndGatewayPayloads.settingsPayload(settings))
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Kebijakan L&D tenant diperbarui.")
    Result.success(Unit)
  }

  suspend fun manageTrainingNeed(
    actor: AttendanceActorContext,
    operation: String,
    needId: String? = null,
    sourceScope: LndNeedSourceScope = LndNeedSourceScope.EMPLOYEE,
    employeeId: String? = null,
    title: String = "",
    gapDescription: String = "",
    justification: String = "",
    priority: LndNeedPriority = LndNeedPriority.MEDIUM,
    isMandatory: Boolean = false,
    note: String = "",
  ): Result<Unit> = mutex.withLock {
    val payload = LndGatewayPayloads.trainingNeedPayload(
      operation, needId, sourceScope, employeeId, title, gapDescription, justification, priority, isMandatory, note,
    )
    val res = invokeGateway(actor, "lnd_manage_need", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Kebutuhan pelatihan ($operation) disimpan.")
    Result.success(Unit)
  }

  suspend fun upsertCatalogCourse(
    actor: AttendanceActorContext,
    courseCode: String,
    title: String,
    description: String,
    categoryName: String,
    deliveryType: LndDeliveryType,
    level: LndTrainingLevel,
    durationHours: Double,
    objective: String,
    isK3Safety: Boolean,
    isMandatoryCompliance: Boolean,
    archive: Boolean = false,
  ): Result<Unit> = mutex.withLock {
    val payload = LndGatewayPayloads.catalogCoursePayload(
      courseCode, title, description, categoryName, deliveryType, level, durationHours, objective, isK3Safety, isMandatoryCompliance, archive,
    )
    val res = invokeGateway(actor, "lnd_upsert_catalog", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Katalog kursus $courseCode tersimpan.")
    Result.success(Unit)
  }

  suspend fun manageProgramAndSchedule(
    actor: AttendanceActorContext,
    operation: String,
    programId: String? = null,
    catalogId: String? = null,
    title: String = "",
    description: String = "",
    deliveryType: LndDeliveryType = LndDeliveryType.INTERNAL,
    maxCapacity: Int = 25,
    instructorName: String = "",
    locationName: String = "Ruang Pelatihan Utama",
    locationMode: LndLocationMode = LndLocationMode.ONSITE,
    sessionDate: String? = null,
    startTime: String = "09:00",
    endTime: String = "12:00",
    reason: String = "",
  ): Result<List<String>> = mutex.withLock {
    val payload = LndGatewayPayloads.programSchedulePayload(
      operation, programId, catalogId, title, description, deliveryType, maxCapacity, instructorName, locationName, locationMode, sessionDate, startTime, endTime, reason,
    )
    val res = invokeGateway(actor, "lnd_manage_program_schedule", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val conflictsArr = res.getOrThrow().optJSONArray("conflicts")
    val warnings = buildList {
      if (conflictsArr != null) {
        for (i in 0 until conflictsArr.length()) {
          conflictsArr.optJSONObject(i)?.optString("message")?.takeIf(String::isNotBlank)?.let(::add)
        }
      }
    }
    val msg = if (warnings.isEmpty()) "Program & jadwal ($operation) tersimpan." else "Tersimpan dengan ${warnings.size} catatan jadwal."
    refreshQuietlyLocked(actor, msg)
    Result.success(warnings)
  }

  suspend fun manageEnrollment(
    actor: AttendanceActorContext,
    operation: String,
    programId: String? = null,
    employeeId: String? = null,
    enrollmentId: String? = null,
    note: String = "",
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject().put("operation", operation).put("note", note).apply {
      programId?.takeIf(String::isNotBlank)?.let { put("program_id", it) }
      employeeId?.takeIf(String::isNotBlank)?.let { put("employee_id", it) }
      enrollmentId?.takeIf(String::isNotBlank)?.let { put("enrollment_id", it) }
    }
    val res = invokeGateway(actor, "lnd_manage_enrollment", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Enrollment ($operation) diproses oleh server.")
    Result.success(Unit)
  }

  suspend fun recordTrainingAttendance(
    actor: AttendanceActorContext,
    sessionId: String,
    employeeId: String,
    status: LndAttendanceStatus,
    trainerConfirm: Boolean = false,
    hrVerify: Boolean = false,
    notes: String = "",
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("session_id", sessionId)
      .put("employee_id", employeeId)
      .put("attendance_status", status.name)
      .put("trainer_confirm", trainerConfirm)
      .put("hr_verify", hrVerify)
      .put("notes", notes)
    val res = invokeGateway(actor, "lnd_record_attendance", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Kehadiran sesi pelatihan tercatat (terpisah dari absensi kerja).")
    Result.success(Unit)
  }

  suspend fun manageAssessment(
    actor: AttendanceActorContext,
    operation: String,
    programId: String? = null,
    assessmentId: String? = null,
    employeeId: String? = null,
    assessmentType: LndAssessmentType = LndAssessmentType.POST_TRAINING,
    title: String = "",
    passingScore: Double = 75.0,
    maxRetakes: Int = 2,
    practicalScore: Double? = null,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("operation", operation)
      .put("assessment_type", assessmentType.name)
      .put("title", title)
      .put("passing_score", passingScore)
      .put("max_retakes", maxRetakes)
      .apply {
        programId?.takeIf(String::isNotBlank)?.let { put("program_id", it) }
        assessmentId?.takeIf(String::isNotBlank)?.let { put("assessment_id", it) }
        employeeId?.takeIf(String::isNotBlank)?.let { put("employee_id", it) }
        practicalScore?.let { put("practical_score", it) }
      }
    val res = invokeGateway(actor, "lnd_manage_assessment", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Asesmen pelatihan ($operation) berhasil diproses.")
    Result.success(Unit)
  }

  suspend fun manageCertification(
    actor: AttendanceActorContext,
    operation: String,
    certificationId: String? = null,
    empCertId: String? = null,
    employeeId: String? = null,
    certCode: String? = null,
    title: String = "",
    origin: LndCertificationOrigin = LndCertificationOrigin.INTERNAL_COMPANY,
    issuerName: String = "Internal Perusahaan",
    validityMonths: Int = 24,
    certificateNumber: String = "",
    issueDate: String? = null,
    expirationDate: String? = null,
    isMandatory: Boolean = false,
    reason: String = "",
  ): Result<Unit> = mutex.withLock {
    val payload = LndGatewayPayloads.certificationPayload(
      operation, certificationId, empCertId, employeeId, certCode, title, origin, issuerName, validityMonths, certificateNumber, issueDate, expirationDate, isMandatory, reason,
    )
    val res = invokeGateway(actor, "lnd_manage_certification", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Sertifikasi ($operation) tersimpan di Supabase.")
    Result.success(Unit)
  }

  suspend fun manageIdp(
    actor: AttendanceActorContext,
    operation: String,
    idpId: String? = null,
    employeeId: String? = null,
    title: String = "",
    objectiveTitle: String = "",
    activityType: LndIdpActivityType = LndIdpActivityType.TRAINING,
    activityTitle: String = "",
    progressPct: Double = 0.0,
    note: String = "",
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("operation", operation)
      .put("title", title)
      .put("objective_title", objectiveTitle)
      .put("activity_type", activityType.name)
      .put("activity_title", activityTitle)
      .put("progress_pct", progressPct)
      .put("note", note)
      .apply {
        idpId?.takeIf(String::isNotBlank)?.let { put("idp_id", it) }
        employeeId?.takeIf(String::isNotBlank)?.let { put("employee_id", it) }
      }
    val res = invokeGateway(actor, "lnd_manage_idp", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "IDP ($operation) diperbarui.")
    Result.success(Unit)
  }

  suspend fun manageBudgetAndExpense(
    actor: AttendanceActorContext,
    operation: String,
    budgetId: String? = null,
    title: String = "",
    fiscalYear: Int = 2026,
    scope: LndBudgetScope = LndBudgetScope.ANNUAL_COMPANY,
    currency: String = "IDR",
    amount: Double = 0.0,
    expenseCategory: LndExpenseCategory = LndExpenseCategory.TRAINER_FEE,
    sourceReference: String = "",
    description: String = "",
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("operation", operation)
      .put("title", title)
      .put("fiscal_year", fiscalYear)
      .put("budget_scope", scope.name)
      .put("currency", currency)
      .put("amount", amount)
      .put("expense_category", expenseCategory.name)
      .put("source_reference", sourceReference)
      .put("description", description)
      .apply { budgetId?.takeIf(String::isNotBlank)?.let { put("budget_id", it) } }
    val res = invokeGateway(actor, "lnd_manage_budget_expense", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Anggaran/biaya L&D ($operation) tersimpan.")
    Result.success(Unit)
  }

  suspend fun submitFeedback(
    actor: AttendanceActorContext,
    programId: String,
    overallRating: Int,
    trainerRating: Int,
    relevanceRating: Int,
    comments: String,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject()
      .put("program_id", programId)
      .put("overall_rating", overallRating)
      .put("trainer_rating", trainerRating)
      .put("material_relevance_rating", relevanceRating)
      .put("comments", comments)
    val res = invokeGateway(actor, "lnd_submit_feedback", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Evaluasi pelatihan berhasil dikirim.")
    Result.success(Unit)
  }

  suspend fun computeEffectiveness(
    actor: AttendanceActorContext,
    programId: String? = null,
  ): Result<Unit> = mutex.withLock {
    val payload = JSONObject().apply {
      programId?.takeIf(String::isNotBlank)?.let { put("program_id", it) }
    }
    val res = invokeGateway(actor, "lnd_compute_effectiveness", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Analitik efektivitas L&D diperbarui dari server.")
    Result.success(Unit)
  }
}
