package com.example.feature.engagement

import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

internal object EngagementGatewayPayloads {
  fun filterPayload(filter: EngagementAnalyticsFilter): JSONObject = JSONObject().apply {
    filter.departmentId?.takeIf(String::isNotBlank)?.let { put("department_id", it) }
    filter.divisionId?.takeIf(String::isNotBlank)?.let { put("division_id", it) }
    filter.branchId?.takeIf(String::isNotBlank)?.let { put("branch_id", it) }
    filter.periodLabel?.takeIf(String::isNotBlank)?.let { put("period_label", it) }
  }

  fun settingsPayload(settings: EngagementTenantSettings): JSONObject = JSONObject()
    .put("min_aggregation_threshold", settings.minAggregationThreshold.coerceIn(3, 50))
    .put("allow_confidential_feedback", settings.allowConfidentialFeedback)
    .put("allow_anonymous_feedback", settings.allowAnonymousFeedback)
    .put("allow_peer_recognition", settings.allowPeerRecognition)
    .put("allow_manager_recognition", settings.allowManagerRecognition)
    .put("allow_hr_recognition", settings.allowHrRecognition)
    .put("allow_pulse_question_rotation", settings.allowPulseQuestionRotation)
    .put("engagement_risk_threshold", settings.engagementRiskThreshold.coerceIn(0.0, 100.0))
    .put("enps_risk_threshold", settings.enpsRiskThreshold.coerceIn(-100, 100))
    .put("participation_risk_threshold", settings.participationRiskThreshold.coerceIn(0.0, 100.0))

  fun createSurveyPayload(
    title: String,
    description: String,
    surveyType: SurveyType,
    privacyMode: SurveyPrivacyMode,
    pulseFrequency: PulseFrequency,
    rotationEnabled: Boolean,
    cycleKey: String?,
  ): JSONObject = JSONObject()
    .put("operation", "CREATE")
    .put("title", title.trim())
    .put("description", description.trim())
    .put("survey_type", surveyType.name)
    .put("privacy_mode", privacyMode.name)
    .put("pulse_frequency", pulseFrequency.name)
    .put("rotation_enabled", rotationEnabled)
    .apply {
      cycleKey?.takeIf(String::isNotBlank)?.let { put("cycle_key", it.trim()) }
    }

  fun addQuestionPayload(
    surveyId: String,
    questionText: String,
    questionType: QuestionType,
    dimensionId: String?,
    isRequired: Boolean,
    isTemplate: Boolean,
    rotationPoolGroup: String?,
    options: List<String>,
  ): JSONObject = JSONObject()
    .put("operation", "ADD_QUESTION")
    .put("survey_id", surveyId)
    .put("question_text", questionText.trim())
    .put("question_type", questionType.name)
    .put("is_required", isRequired)
    .put("is_template", isTemplate)
    .apply {
      dimensionId?.takeIf(String::isNotBlank)?.let { put("dimension_id", it) }
      rotationPoolGroup?.takeIf(String::isNotBlank)?.let { put("rotation_pool_group", it.trim()) }
      if (options.isNotEmpty()) {
        val arr = JSONArray()
        options.map(String::trim).filter(String::isNotBlank).forEachIndexed { idx, label ->
          arr.put(JSONObject().put("label", label).put("numeric_value", idx + 1))
        }
        put("options_json", arr)
      }
    }

  fun transitionSurveyPayload(
    surveyId: String,
    operation: String,
    cycleKey: String? = null,
  ): JSONObject = JSONObject()
    .put("operation", operation.trim().uppercase())
    .put("survey_id", surveyId)
    .apply {
      cycleKey?.takeIf(String::isNotBlank)?.let { put("cycle_key", it.trim()) }
    }

  fun submitSurveyPayload(
    surveyId: String,
    answers: List<SurveyAnswerDraft>,
  ): JSONObject {
    val arr = JSONArray()
    answers.forEach { ans ->
      val obj = JSONObject().put("question_id", ans.questionId)
      ans.answerNumeric?.let { obj.put("answer_numeric", it) }
      ans.answerText?.takeIf(String::isNotBlank)?.let { obj.put("answer_text", it.trim()) }
      ans.answerBoolean?.let { obj.put("answer_boolean", it) }
      if (ans.selectedOptionIds.isNotEmpty()) {
        val opts = JSONArray()
        ans.selectedOptionIds.forEach { opts.put(it) }
        obj.put("selected_option_ids", opts)
      }
      arr.put(obj)
    }
    return JSONObject()
      .put("survey_id", surveyId)
      .put("answers", arr)
  }

  fun submitFeedbackPayload(
    category: FeedbackCategory,
    privacyMode: SurveyPrivacyMode,
    title: String,
    content: String,
  ): JSONObject = JSONObject()
    .put("operation", "SUBMIT")
    .put("category", category.name)
    .put("privacy_mode", privacyMode.name)
    .put("title", title.trim())
    .put("content", content.trim())

  fun triageFeedbackPayload(
    feedbackId: String,
    operation: String,
    internalHrNotes: String,
    resolutionNote: String,
  ): JSONObject = JSONObject()
    .put("operation", operation.trim().uppercase())
    .put("feedback_id", feedbackId)
    .put("internal_hr_notes", internalHrNotes.trim())
    .put("resolution_note", resolutionNote.trim())

  fun sendRecognitionPayload(
    recipientEmployeeId: String,
    categoryCode: String,
    sourceType: RecognitionSource,
    visibility: RecognitionVisibility,
    message: String,
  ): JSONObject = JSONObject()
    .put("operation", "SEND")
    .put("recipient_employee_id", recipientEmployeeId)
    .put("category_code", categoryCode.trim().uppercase())
    .put("source_type", sourceType.name)
    .put("visibility", visibility.name)
    .put("message", message.trim())

  fun reviewRiskPayload(
    riskId: String,
    status: EngagementRiskStatus,
    reviewNote: String,
  ): JSONObject = JSONObject()
    .put("risk_id", riskId)
    .put("operation", status.name)
    .put("review_note", reviewNote.trim())
}

object NexSharedEngagementRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexEngagementRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexEngagementRepository {
    val repo = repos.getOrPut(tenantId) {
      NexEngagementRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
