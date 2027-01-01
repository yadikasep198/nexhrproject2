package com.example.feature.engagement

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.engagement.domain.EngagementRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * NEXHR PHASE 03J — SUPABASE-FIRST EMPLOYEE ENGAGEMENT & EXPERIENCE REPOSITORY
 *
 * Production invariants:
 * - Supabase PostgreSQL is the SINGLE source of truth.
 * - STRICT FAIL-CLOSED: zero mock fallback, zero static operational engagement data.
 * - Tenant-switch cache wipe via guardTenantCache().
 * - Realtime refreshes ONLY on safe non-anonymous tables (ENGAGEMENT_TABLES).
 */
class NexEngagementRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  private val accessTokenProvider: (() -> String?)? = null,
  @Volatile private var suspendAccessTokenProvider: (suspend () -> String?)? = null,
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) : EngagementRepository {
  private val mutex = Mutex()

  private val _snapshot = MutableStateFlow(EngagementHubSnapshot())
  override val snapshot: StateFlow<EngagementHubSnapshot> = _snapshot.asStateFlow()

  private val _syncState = MutableStateFlow<EngagementSyncState>(EngagementSyncState.Idle)
  override val syncState: StateFlow<EngagementSyncState> = _syncState.asStateFlow()

  private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  override val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()

  private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
  override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

  private val _isStale = MutableStateFlow(false)
  override val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

  @Volatile private var cachedTenantId: String? = null
  @Volatile private var lastRealtimeEventKey: String? = null
  @Volatile private var hasLoadedOnce: Boolean = false
  @Volatile private var lastFilter: EngagementAnalyticsFilter = EngagementAnalyticsFilter()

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
      _snapshot.value = EngagementHubSnapshot()
      _lastSyncedAtEpochMs.value = null
      _isStale.value = false
      lastRealtimeEventKey = null
      hasLoadedOnce = false
      lastFilter = EngagementAnalyticsFilter()
      _syncState.value = EngagementSyncState.Idle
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
      _syncState.value = EngagementSyncState.Error(msg, isBlocked = true)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      return Result.failure(IllegalStateException(msg))
    }
    val jwt = resolveBearerJwt(bearerJwt)
    if (jwt.isNullOrBlank()) {
      val msg = "Sesi autentikasi tidak tersedia. Silakan login ulang."
      _syncState.value = EngagementSyncState.Error(msg, isBlocked = true)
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
      val msg = t.message ?: "Koneksi ke server Engagement terputus."
      _syncState.value = EngagementSyncState.Error(msg)
      if (_lastSyncedAtEpochMs.value != null) _isStale.value = true
      Result.failure(t)
    }
  }

  override suspend fun refresh(
    actor: AttendanceActorContext,
    filter: EngagementAnalyticsFilter,
    bearerJwt: String?,
    forceRefresh: Boolean,
  ): Result<EngagementHubSnapshot> = mutex.withLock {
    guardTenantCache(actor.tenantId)
    if (!forceRefresh && hasLoadedOnce && filter == lastFilter && !_isStale.value) {
      return@withLock Result.success(_snapshot.value)
    }
    _syncState.value = EngagementSyncState.Loading
    val res = invokeGateway(
      actor = actor,
      action = "engagement_bootstrap",
      extra = EngagementGatewayPayloads.filterPayload(filter),
      bearerJwt = bearerJwt,
    )
    return@withLock res.mapCatching { json ->
      val parsed = EngagementRemoteMapper.parseSnapshot(json)
      _snapshot.value = parsed
      _lastSyncedAtEpochMs.value = clockEpochMs()
      _isStale.value = false
      hasLoadedOnce = true
      lastFilter = filter
      _syncState.value = EngagementSyncState.Success(parsed.syncedAt)
      parsed
    }
  }

  override suspend fun onRealtimeEvent(
    actor: AttendanceActorContext,
    table: String,
    eventKey: String,
    bearerJwt: String?,
  ) {
    if (table !in SupabaseRealtimeClient.ENGAGEMENT_TABLES) return
    if (!hasLoadedOnce) return
    if (lastRealtimeEventKey == eventKey) return
    lastRealtimeEventKey = eventKey
    refresh(actor = actor, filter = lastFilter, bearerJwt = bearerJwt, forceRefresh = true)
  }

  private suspend fun mutateAndRefresh(
    actor: AttendanceActorContext,
    action: String,
    payload: JSONObject,
    bearerJwt: String?,
  ): Result<Unit> {
    val res = invokeGateway(actor, action, payload, bearerJwt)
    if (res.isFailure) return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Gagal memperbarui data."))
    return refresh(actor = actor, filter = lastFilter, bearerJwt = bearerJwt, forceRefresh = true).map { }
  }

  override suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: EngagementTenantSettings,
    bearerJwt: String?,
  ): Result<Unit> = mutateAndRefresh(
    actor = actor,
    action = "engagement_upsert_settings",
    payload = EngagementGatewayPayloads.settingsPayload(settings),
    bearerJwt = bearerJwt,
  )

  override suspend fun createSurvey(
    actor: AttendanceActorContext,
    title: String,
    description: String,
    surveyType: SurveyType,
    privacyMode: SurveyPrivacyMode,
    pulseFrequency: PulseFrequency,
    rotationEnabled: Boolean,
    cycleKey: String?,
    bearerJwt: String?,
  ): Result<Unit> = mutateAndRefresh(
    actor = actor,
    action = "engagement_manage_survey",
    payload = EngagementGatewayPayloads.createSurveyPayload(
      title, description, surveyType, privacyMode, pulseFrequency, rotationEnabled, cycleKey,
    ),
    bearerJwt = bearerJwt,
  )

  override suspend fun addSurveyQuestion(
    actor: AttendanceActorContext,
    surveyId: String,
    questionText: String,
    questionType: QuestionType,
    dimensionId: String?,
    isRequired: Boolean,
    isTemplate: Boolean,
    rotationPoolGroup: String?,
    options: List<String>,
    bearerJwt: String?,
  ): Result<Unit> = mutateAndRefresh(
    actor = actor,
    action = "engagement_manage_survey",
    payload = EngagementGatewayPayloads.addQuestionPayload(
      surveyId, questionText, questionType, dimensionId, isRequired, isTemplate, rotationPoolGroup, options,
    ),
    bearerJwt = bearerJwt,
  )

  override suspend fun transitionSurvey(
    actor: AttendanceActorContext,
    surveyId: String,
    operation: String,
    cycleKey: String?,
    bearerJwt: String?,
  ): Result<Unit> = mutateAndRefresh(
    actor = actor,
    action = "engagement_manage_survey",
    payload = EngagementGatewayPayloads.transitionSurveyPayload(surveyId, operation, cycleKey),
    bearerJwt = bearerJwt,
  )

  override suspend fun submitSurvey(
    actor: AttendanceActorContext,
    surveyId: String,
    answers: List<SurveyAnswerDraft>,
    bearerJwt: String?,
  ): Result<Unit> = mutateAndRefresh(
    actor = actor,
    action = "engagement_submit_survey",
    payload = EngagementGatewayPayloads.submitSurveyPayload(surveyId, answers),
    bearerJwt = bearerJwt,
  )

  override suspend fun submitFeedback(
    actor: AttendanceActorContext,
    category: FeedbackCategory,
    privacyMode: SurveyPrivacyMode,
    title: String,
    content: String,
    bearerJwt: String?,
  ): Result<Unit> = mutateAndRefresh(
    actor = actor,
    action = "engagement_manage_feedback",
    payload = EngagementGatewayPayloads.submitFeedbackPayload(category, privacyMode, title, content),
    bearerJwt = bearerJwt,
  )

  override suspend fun triageFeedback(
    actor: AttendanceActorContext,
    feedbackId: String,
    operation: String,
    internalHrNotes: String,
    resolutionNote: String,
    bearerJwt: String?,
  ): Result<Unit> = mutateAndRefresh(
    actor = actor,
    action = "engagement_manage_feedback",
    payload = EngagementGatewayPayloads.triageFeedbackPayload(feedbackId, operation, internalHrNotes, resolutionNote),
    bearerJwt = bearerJwt,
  )

  override suspend fun sendRecognition(
    actor: AttendanceActorContext,
    recipientEmployeeId: String,
    categoryCode: String,
    sourceType: RecognitionSource,
    visibility: RecognitionVisibility,
    message: String,
    bearerJwt: String?,
  ): Result<Unit> = mutateAndRefresh(
    actor = actor,
    action = "engagement_manage_recognition",
    payload = EngagementGatewayPayloads.sendRecognitionPayload(
      recipientEmployeeId, categoryCode, sourceType, visibility, message,
    ),
    bearerJwt = bearerJwt,
  )

  override suspend fun reviewRisk(
    actor: AttendanceActorContext,
    riskId: String,
    status: EngagementRiskStatus,
    reviewNote: String,
    bearerJwt: String?,
  ): Result<Unit> = mutateAndRefresh(
    actor = actor,
    action = "engagement_review_risk",
    payload = EngagementGatewayPayloads.reviewRiskPayload(riskId, status, reviewNote),
    bearerJwt = bearerJwt,
  )
}
