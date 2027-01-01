package com.example.feature.engagement.domain

import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.engagement.EngagementAnalyticsFilter
import com.example.feature.engagement.EngagementHubSnapshot
import com.example.feature.engagement.EngagementRiskStatus
import com.example.feature.engagement.EngagementSyncState
import com.example.feature.engagement.EngagementTenantSettings
import com.example.feature.engagement.FeedbackCategory
import com.example.feature.engagement.PulseFrequency
import com.example.feature.engagement.QuestionType
import com.example.feature.engagement.RecognitionSource
import com.example.feature.engagement.RecognitionVisibility
import com.example.feature.engagement.SurveyAnswerDraft
import com.example.feature.engagement.SurveyPrivacyMode
import com.example.feature.engagement.SurveyType
import kotlinx.coroutines.flow.StateFlow

interface EngagementRepository {
  val snapshot: StateFlow<EngagementHubSnapshot>
  val syncState: StateFlow<EngagementSyncState>
  val realtimeState: StateFlow<RealtimeConnectionState>
  val lastSyncedAtEpochMs: StateFlow<Long?>
  val isStale: StateFlow<Boolean>

  fun attachSuspendTokenProvider(provider: (suspend () -> String?)?)
  fun updateRealtimeState(state: RealtimeConnectionState)
  fun clearForTenantSwitch(newTenantId: String)

  suspend fun refresh(
    actor: AttendanceActorContext,
    filter: EngagementAnalyticsFilter = EngagementAnalyticsFilter(),
    bearerJwt: String? = null,
    forceRefresh: Boolean = true,
  ): Result<EngagementHubSnapshot>

  suspend fun onRealtimeEvent(
    actor: AttendanceActorContext,
    table: String,
    eventKey: String,
    bearerJwt: String? = null,
  )

  suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: EngagementTenantSettings,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun createSurvey(
    actor: AttendanceActorContext,
    title: String,
    description: String,
    surveyType: SurveyType,
    privacyMode: SurveyPrivacyMode,
    pulseFrequency: PulseFrequency,
    rotationEnabled: Boolean,
    cycleKey: String?,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun addSurveyQuestion(
    actor: AttendanceActorContext,
    surveyId: String,
    questionText: String,
    questionType: QuestionType,
    dimensionId: String?,
    isRequired: Boolean,
    isTemplate: Boolean,
    rotationPoolGroup: String?,
    options: List<String>,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun transitionSurvey(
    actor: AttendanceActorContext,
    surveyId: String,
    operation: String,
    cycleKey: String? = null,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun submitSurvey(
    actor: AttendanceActorContext,
    surveyId: String,
    answers: List<SurveyAnswerDraft>,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun submitFeedback(
    actor: AttendanceActorContext,
    category: FeedbackCategory,
    privacyMode: SurveyPrivacyMode,
    title: String,
    content: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun triageFeedback(
    actor: AttendanceActorContext,
    feedbackId: String,
    operation: String,
    internalHrNotes: String,
    resolutionNote: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun sendRecognition(
    actor: AttendanceActorContext,
    recipientEmployeeId: String,
    categoryCode: String,
    sourceType: RecognitionSource,
    visibility: RecognitionVisibility,
    message: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun reviewRisk(
    actor: AttendanceActorContext,
    riskId: String,
    status: EngagementRiskStatus,
    reviewNote: String,
    bearerJwt: String? = null,
  ): Result<Unit>
}
