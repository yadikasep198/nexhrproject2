package com.example.feature.career

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.career.domain.CareerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * NEXHR PHASE 03I — SUPABASE-FIRST CAREER & SUCCESSION REPOSITORY
 *
 * Production invariants:
 * - Supabase PostgreSQL is the SINGLE source of truth.
 * - STRICT FAIL-CLOSED: zero mock fallback, zero static operational career/talent/succession data.
 * - Tenant-switch cache wipe via guardTenantCache().
 * - hasLoadedOnce guard prevents idle background fetches until Hub is opened.
 */
class NexCareerRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) : CareerRepository {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(CareerHubSnapshot())
  override val snapshot: StateFlow<CareerHubSnapshot> = _snapshot.asStateFlow()

  private val _syncState = MutableStateFlow<CareerSyncState>(CareerSyncState.Idle)
  override val syncState: StateFlow<CareerSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  override val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  override val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var hasLoadedOnce: Boolean = false
  @Volatile private var lastFilter: CareerAnalyticsFilter = CareerAnalyticsFilter()

  override fun attachSuspendTokenProvider(provider: (suspend () -> String?)?) {
    if (provider != null) suspendAccessTokenProvider = provider
  }

  override fun updateRealtimeState(state: RealtimeConnectionState) {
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

  override fun clearForTenantSwitch(newTenantId: String) {
    guardTenantCache(newTenantId)
  }

  private fun guardTenantCache(tenantId: String) {
    val prev = cachedTenantId
    if (prev != null && prev != tenantId) {
      _snapshot.value = CareerHubSnapshot()
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
      lastRealtimeEventKey = null
      hasLoadedOnce = false
      lastFilter = CareerAnalyticsFilter()
      _syncState.value = CareerSyncState.Idle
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
      _syncState.value = CareerSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = CareerSyncState.Error(msg, isBlocked = true)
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
      val msg = t.message ?: "Gagal berkomunikasi dengan server Karier & Suksesi Supabase."
      _syncState.value = CareerSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  override suspend fun loadAll(
    actor: AttendanceActorContext,
    bearerJwt: String?,
    filter: CareerAnalyticsFilter,
  ): Result<CareerHubSnapshot> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    hasLoadedOnce = true
    lastFilter = filter
    _syncState.value = CareerSyncState.Loading
    val res = invokeGateway(actor, "career_bootstrap", CareerGatewayPayloads.filterPayload(filter), bearerJwt)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    val parsed = CareerRemoteMapper.parseBootstrap(res.getOrThrow())
    _snapshot.value = parsed
    _lastSyncedAtEpochMs.value = clockEpochMs()
    _isStale.value = false
    _syncState.value = CareerSyncState.Success()
    Result.success(parsed)
  }

  private suspend fun refreshQuietlyLocked(actor: AttendanceActorContext, successMessage: String) {
    val bootRes = invokeGateway(actor, "career_bootstrap", CareerGatewayPayloads.filterPayload(lastFilter))
    if (bootRes.isSuccess) {
      _snapshot.value = CareerRemoteMapper.parseBootstrap(bootRes.getOrThrow())
      _lastSyncedAtEpochMs.value = clockEpochMs()
      _isStale.value = false
    }
    _syncState.value = CareerSyncState.Success(successMessage)
  }

  override suspend fun onRealtimeEvent(
    table: String,
    eventKey: String,
    actor: AttendanceActorContext,
    filter: CareerAnalyticsFilter,
  ) {
    if (!hasLoadedOnce) return
    if (table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE && eventKey == lastRealtimeEventKey) return
    lastRealtimeEventKey = eventKey
    loadAll(actor, null, filter)
  }

  override suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: CareerTenantSettings,
  ): Result<Unit> = mutex.withLock {
    val res = invokeGateway(actor, "career_upsert_settings", CareerGatewayPayloads.settingsPayload(settings))
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Kebijakan karier & suksesi tenant diperbarui.")
    Result.success(Unit)
  }

  override suspend fun manageCareerPath(
    actor: AttendanceActorContext,
    operation: String,
    pathId: String?,
    pathCode: String?,
    title: String,
    category: CareerPathCategory,
    description: String,
    stageTitle: String,
    requirementTitle: String,
    requirementType: CareerRequirementType,
    minTenureMonths: Int,
    sourcePositionId: String?,
    targetPositionId: String?,
    changeSummary: String,
  ): Result<Unit> = mutex.withLock {
    val payload = CareerGatewayPayloads.pathPayload(
      operation, pathId, pathCode, title, category, description,
      stageTitle, requirementTitle, requirementType, minTenureMonths,
      sourcePositionId, targetPositionId, changeSummary,
    )
    val res = invokeGateway(actor, "career_manage_path", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Jalur karier ($operation) disimpan.")
    Result.success(Unit)
  }

  override suspend fun manageProgression(
    actor: AttendanceActorContext,
    operation: String,
    progressionId: String?,
    employeeId: String?,
    careerPathId: String?,
    targetPositionId: String?,
    careerGoal: String,
    milestoneTitle: String,
    progressPct: Double,
    assessorRating: Double,
    reason: String,
  ): Result<Unit> = mutex.withLock {
    val payload = CareerGatewayPayloads.progressionPayload(
      operation, progressionId, employeeId, careerPathId, targetPositionId,
      careerGoal, milestoneTitle, progressPct, assessorRating, reason,
    )
    val res = invokeGateway(actor, "career_manage_progression", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Progres karier ($operation) diperbarui.")
    Result.success(Unit)
  }

  override suspend fun evaluatePromotionReadiness(
    actor: AttendanceActorContext,
    operation: String,
    assessmentId: String?,
    employeeId: String?,
    targetPositionId: String?,
    experienceScore: Double,
    managerNote: String,
    hrNote: String,
  ): Result<Unit> = mutex.withLock {
    val payload = CareerGatewayPayloads.readinessPayload(
      operation, assessmentId, employeeId, targetPositionId, experienceScore, managerNote, hrNote,
    )
    val res = invokeGateway(actor, "career_evaluate_readiness", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Rekomendasi kesiapan promosi ($operation) diperbarui.")
    Result.success(Unit)
  }

  override suspend fun manageMobility(
    actor: AttendanceActorContext,
    operation: String,
    opportunityId: String?,
    applicationId: String?,
    title: String,
    mobilityType: MobilityType,
    positionId: String?,
    minTenureMonths: Int,
    coverNote: String,
    reason: String,
  ): Result<Unit> = mutex.withLock {
    val payload = CareerGatewayPayloads.mobilityPayload(
      operation, opportunityId, applicationId, title, mobilityType, positionId, minTenureMonths, coverNote, reason,
    )
    val res = invokeGateway(actor, "career_manage_mobility", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Mobilitas internal ($operation) disimpan.")
    Result.success(Unit)
  }

  override suspend fun upsertMobilityPreferences(
    actor: AttendanceActorContext,
    preferredDepartmentId: String?,
    preferredDivisionId: String?,
    preferredBranchId: String?,
    preferredPositionId: String?,
    preferredTrack: CareerPathCategory,
    isOpenToMobility: Boolean,
    careerNotes: String,
  ): Result<Unit> = mutex.withLock {
    val payload = CareerGatewayPayloads.mobilityPreferencesPayload(
      preferredDepartmentId, preferredDivisionId, preferredBranchId, preferredPositionId,
      preferredTrack, isOpenToMobility, careerNotes,
    )
    val res = invokeGateway(actor, "career_manage_mobility_preferences", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Minat karier internal berhasil disimpan.")
    Result.success(Unit)
  }

  override suspend fun reviewMobilityApplication(
    actor: AttendanceActorContext,
    applicationId: String,
    operation: String,
    screeningScore: Double?,
    conflictVerifiedClear: Boolean,
    assessorNotes: String,
    effectiveDate: String?,
    reason: String,
  ): Result<Unit> = mutex.withLock {
    val payload = CareerGatewayPayloads.mobilityReviewPayload(
      applicationId, operation, screeningScore, conflictVerifiedClear, assessorNotes, effectiveDate, reason,
    )
    val res = invokeGateway(actor, "career_review_mobility", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Evaluasi lamaran mobilitas ($operation) disimpan.")
    Result.success(Unit)
  }

  override suspend fun manageTalentPool(
    actor: AttendanceActorContext,
    operation: String,
    poolId: String?,
    memberId: String?,
    employeeId: String?,
    title: String,
    category: TalentPoolCategory,
    description: String,
    potentialScore: Double,
    reason: String,
  ): Result<Unit> = mutex.withLock {
    val payload = CareerGatewayPayloads.talentPoolPayload(
      operation, poolId, memberId, employeeId, title, category, description, potentialScore, reason,
    )
    val res = invokeGateway(actor, "career_manage_talent_pool", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Talent pool ($operation) diperbarui.")
    Result.success(Unit)
  }

  override suspend fun manageCriticalPosition(
    actor: AttendanceActorContext,
    operation: String,
    criticalPositionId: String?,
    positionId: String?,
    impactScore: Double,
    dependencyScore: Double,
    scarcityScore: Double,
    vacancyRiskScore: Double,
    rationale: String,
  ): Result<Unit> = mutex.withLock {
    val payload = CareerGatewayPayloads.criticalPositionPayload(
      operation, criticalPositionId, positionId, impactScore, dependencyScore, scarcityScore, vacancyRiskScore, rationale,
    )
    val res = invokeGateway(actor, "career_manage_critical_position", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Posisi kritis ($operation) diperbarui.")
    Result.success(Unit)
  }

  override suspend fun manageSuccession(
    actor: AttendanceActorContext,
    operation: String,
    planId: String?,
    positionId: String?,
    candidateId: String?,
    candidateEmployeeId: String?,
    title: String,
    horizonLabel: String,
    readinessBand: ReadinessBand,
    perfScore: Double,
    compScore: Double,
    expScore: Double,
    leadershipScore: Double,
    actionType: SuccessionActionType,
    actionTitle: String,
    reason: String,
  ): Result<Unit> = mutex.withLock {
    val payload = CareerGatewayPayloads.successionPayload(
      operation, planId, positionId, candidateId, candidateEmployeeId, title, horizonLabel,
      readinessBand, perfScore, compScore, expScore, leadershipScore, actionType, actionTitle, reason,
    )
    val res = invokeGateway(actor, "career_manage_succession", payload)
    if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)
    refreshQuietlyLocked(actor, "Perencanaan suksesi ($operation) diperbarui.")
    Result.success(Unit)
  }
}
