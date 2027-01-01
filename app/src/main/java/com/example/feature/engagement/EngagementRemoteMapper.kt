package com.example.feature.engagement

import org.json.JSONArray
import org.json.JSONObject

internal object EngagementRemoteMapper {
  fun parseSnapshot(root: JSONObject): EngagementHubSnapshot {
    val settings = parseSettings(root.optJSONObject("settings"))
    val perms = parsePermissions(root.optJSONObject("permissions"))
    return EngagementHubSnapshot(
      syncedAt = root.optString("synced_at", ""),
      settings = settings,
      permissions = perms,
      surveys = root.optJSONArray("surveys").mapObjects(::parseSurvey),
      feedbackItems = root.optJSONArray("feedback_items").mapObjects(::parseFeedback),
      recognitions = root.optJSONArray("recognitions").mapObjects(::parseRecognition),
      recognitionCategories = root.optJSONArray("recognition_categories").mapObjects { o ->
        RecognitionCategory(
          id = o.optString("id"),
          code = o.optString("code"),
          name = o.optString("name"),
        )
      },
      dimensions = root.optJSONArray("dimensions").mapObjects { o ->
        EngagementDimension(
          id = o.optString("id"),
          code = o.optString("code"),
          name = o.optString("name"),
          description = o.optString("description", ""),
          weight = o.optDouble("weight", 10.0).takeIf(Double::isFinite) ?: 10.0,
          displayOrder = o.optInt("display_order", 0),
        )
      },
      riskIndicators = root.optJSONArray("risk_indicators").mapObjects(::parseRisk),
      departments = root.optJSONArray("departments").mapObjects { o ->
        EngagementOptionItem(id = o.optString("id"), name = o.optString("name"))
      },
      divisions = root.optJSONArray("divisions").mapObjects { o ->
        EngagementOptionItem(id = o.optString("id"), name = o.optString("name"))
      },
      branches = root.optJSONArray("branches").mapObjects { o ->
        EngagementOptionItem(id = o.optString("id"), name = o.optString("name"))
      },
      employees = root.optJSONArray("employees").mapObjects { o ->
        EngagementOptionItem(id = o.optString("id"), name = o.optString("full_name"))
      },
      analytics = parseAnalytics(root.optJSONObject("analytics"), settings.minAggregationThreshold),
    )
  }

  private fun parseSettings(o: JSONObject?): EngagementTenantSettings {
    if (o == null) return EngagementTenantSettings()
    return EngagementTenantSettings(
      minAggregationThreshold = o.optInt("min_aggregation_threshold", 5).coerceIn(3, 50),
      allowConfidentialFeedback = o.optBoolean("allow_confidential_feedback", true),
      allowAnonymousFeedback = o.optBoolean("allow_anonymous_feedback", true),
      allowPeerRecognition = o.optBoolean("allow_peer_recognition", true),
      allowManagerRecognition = o.optBoolean("allow_manager_recognition", true),
      allowHrRecognition = o.optBoolean("allow_hr_recognition", true),
      allowPulseQuestionRotation = o.optBoolean("allow_pulse_question_rotation", true),
      engagementRiskThreshold = o.optDouble("engagement_risk_threshold", 55.0).takeIf(Double::isFinite) ?: 55.0,
      enpsRiskThreshold = o.optInt("enps_risk_threshold", -10).coerceIn(-100, 100),
      participationRiskThreshold = o.optDouble("participation_risk_threshold", 50.0).takeIf(Double::isFinite) ?: 50.0,
      noAutoDisciplinaryAction = o.optBoolean("no_auto_disciplinary_action", true),
    )
  }

  private fun parsePermissions(o: JSONObject?): EngagementPermissions {
    if (o == null) return EngagementPermissions()
    return EngagementPermissions(
      canViewTeam = o.optBoolean("can_view_team", false),
      canManageSurveys = o.optBoolean("can_manage_surveys", false),
      canManageFeedback = o.optBoolean("can_manage_feedback", false),
      canManageRecognition = o.optBoolean("can_manage_recognition", false),
      canViewAnalytics = o.optBoolean("can_view_analytics", false),
      canManageRisks = o.optBoolean("can_manage_risks", false),
    )
  }

  private fun parseSurvey(o: JSONObject): EngagementSurvey = EngagementSurvey(
    id = o.optString("id"),
    surveyCode = o.optString("survey_code"),
    title = o.optString("title"),
    description = o.optString("description", ""),
    surveyType = safeEnum(o.optString("survey_type"), SurveyType.ENGAGEMENT),
    privacyMode = safeEnum(o.optString("privacy_mode"), SurveyPrivacyMode.ANONYMOUS),
    status = safeEnum(o.optString("status"), SurveyLifecycleStatus.DRAFT),
    pulseFrequency = safeEnum(o.optString("pulse_frequency"), PulseFrequency.NONE),
    rotationEnabled = o.optBoolean("rotation_enabled", false),
    cycleKey = o.optString("cycle_key", "BASE"),
    startAt = o.optNullableString("start_at"),
    endAt = o.optNullableString("end_at"),
    hasParticipated = o.optBoolean("has_participated", false),
    participantCount = o.optInt("participant_count", 0),
    questions = o.optJSONArray("questions").mapObjects(::parseQuestion),
  )

  private fun parseQuestion(o: JSONObject): SurveyQuestion = SurveyQuestion(
    id = o.optString("id"),
    questionText = o.optString("question_text"),
    questionType = safeEnum(o.optString("question_type"), QuestionType.LIKERT_5),
    isRequired = o.optBoolean("is_required", true),
    dimensionId = o.optNullableString("dimension_id"),
    displayOrder = o.optInt("display_order", 0),
    options = o.optJSONArray("options").mapObjects { opt ->
      SurveyQuestionOption(
        id = opt.optString("id"),
        label = opt.optString("label"),
        numericValue = opt.optNullableDouble("numeric_value"),
      )
    },
  )

  private fun parseFeedback(o: JSONObject): EmployeeFeedbackItem = EmployeeFeedbackItem(
    id = o.optString("id"),
    category = safeEnum(o.optString("category"), FeedbackCategory.GENERAL),
    privacyMode = safeEnum(o.optString("privacy_mode"), SurveyPrivacyMode.CONFIDENTIAL),
    title = o.optString("title"),
    content = o.optString("content"),
    status = safeEnum(o.optString("status"), FeedbackStatus.SUBMITTED),
    resolutionNote = o.optString("resolution_note", ""),
    internalHrNotes = o.optString("internal_hr_notes", ""),
    employeeName = o.optString("employee_name", "Anonim"),
    createdAt = o.optString("created_at", ""),
  )

  private fun parseRecognition(o: JSONObject): EmployeeRecognitionItem = EmployeeRecognitionItem(
    id = o.optString("id"),
    categoryCode = o.optString("category_code", "ACHIEVEMENT"),
    sourceType = safeEnum(o.optString("source_type"), RecognitionSource.PEER),
    visibility = safeEnum(o.optString("visibility"), RecognitionVisibility.PUBLIC),
    message = o.optString("message", ""),
    giverName = o.optString("giver_name", "-"),
    recipientName = o.optString("recipient_name", "-"),
    giverEmployeeId = o.optString("giver_employee_id", ""),
    recipientEmployeeId = o.optString("recipient_employee_id", ""),
    createdAt = o.optString("created_at", ""),
  )

  private fun parseRisk(o: JSONObject): EngagementRiskIndicator = EngagementRiskIndicator(
    id = o.optString("id"),
    riskType = o.optString("risk_type", "LOW_ENGAGEMENT"),
    severity = o.optString("severity", "MEDIUM"),
    metricValue = o.optDouble("metric_value", 0.0).takeIf(Double::isFinite) ?: 0.0,
    thresholdValue = o.optDouble("threshold_value", 0.0).takeIf(Double::isFinite) ?: 0.0,
    explanation = o.optString("explanation", ""),
    status = safeEnum(o.optString("status"), EngagementRiskStatus.OPEN),
    reviewNote = o.optString("review_note", ""),
    autoActionBlocked = o.optBoolean("auto_action_blocked", true),
    createdAt = o.optString("created_at", ""),
  )

  private fun parseAnalytics(o: JSONObject?, defaultThreshold: Int): EngagementAnalyticsSummary {
    if (o == null) return EngagementAnalyticsSummary(minAggregationThreshold = defaultThreshold)
    return EngagementAnalyticsSummary(
      dataKind = o.optString("data_kind", "ACTUAL_LIVE"),
      respondentCount = o.optInt("respondent_count", 0),
      activeEmployeeCount = o.optInt("active_employee_count", 0),
      participationRatePct = o.optDouble("participation_rate_pct", 0.0).takeIf(Double::isFinite) ?: 0.0,
      minAggregationThreshold = o.optInt("min_aggregation_threshold", defaultThreshold).coerceIn(3, 50),
      suppressed = o.optBoolean("suppressed", false),
      engagementScore = o.optNullableDouble("engagement_score"),
      satisfactionAvg = o.optNullableDouble("satisfaction_avg"),
      enpsScore = o.optNullableInt("enps_score"),
      enpsRespondentCount = o.optInt("enps_respondent_count", 0),
      promoterPct = o.optNullableDouble("promoter_pct"),
      passivePct = o.optNullableDouble("passive_pct"),
      detractorPct = o.optNullableDouble("detractor_pct"),
      privacyNotice = o.optString("privacy_notice", ""),
    )
  }

  private inline fun <T> JSONArray?.mapObjects(transform: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) {
      optJSONObject(i)?.let { out.add(transform(it)) }
    }
    return out
  }

  private inline fun <reified E : Enum<E>> safeEnum(raw: String, fallback: E): E =
    enumValues<E>().firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: fallback

  private fun JSONObject.optNullableString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key).takeIf(String::isNotBlank)
  }

  private fun JSONObject.optNullableDouble(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val value = optDouble(key)
    return value.takeIf(Double::isFinite)
  }

  private fun JSONObject.optNullableInt(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    return optInt(key)
  }
}
