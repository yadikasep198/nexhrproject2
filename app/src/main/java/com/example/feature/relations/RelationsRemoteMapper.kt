package com.example.feature.relations

import org.json.JSONArray
import org.json.JSONObject

internal object RelationsRemoteMapper {
  fun parseSnapshot(root: JSONObject): ErHubSnapshot {
    val settings = parseSettings(root.optJSONObject("settings"))
    val perms = parsePermissions(root.optJSONObject("permissions"))
    return ErHubSnapshot(
      syncedAt = root.optString("synced_at", ""),
      settings = settings,
      permissions = perms,
      cases = root.optJSONArray("cases").mapObjects(::parseCase),
      categories = root.optJSONArray("categories").mapObjects { o ->
        ErCaseCategory(
          id = o.optString("id"),
          code = o.optString("code"),
          name = o.optString("name"),
          defaultSeverity = safeEnum(o.optString("default_severity"), ErSeverity.MEDIUM),
          requiresWhistleblowerProtection = o.optBoolean("requires_whistleblower_protection", false),
        )
      },
      investigations = root.optJSONArray("investigations").mapObjects { o ->
        ErInvestigationItem(
          id = o.optString("id"),
          caseId = o.optString("case_id"),
          scope = o.optString("scope", ""),
          allegationSummary = o.optString("allegation_summary", ""),
          status = o.optString("status", "OPEN"),
          conclusionSummary = o.optString("conclusion_summary", ""),
          createdAt = o.optString("created_at", ""),
        )
      },
      findings = root.optJSONArray("findings").mapObjects { o ->
        ErFindingItem(
          id = o.optString("id"),
          investigationId = o.optString("investigation_id"),
          caseId = o.optString("case_id"),
          parentFindingId = o.optNullableString("parent_finding_id"),
          revisionNo = o.optInt("revision_no", 1),
          findingSummary = o.optString("finding_summary", ""),
          determinationStatus = o.optString("determination_status", "UNVERIFIED"),
          isFinalized = o.optBoolean("is_finalized", false),
          revisionReason = o.optString("revision_reason", ""),
        )
      },
      evidenceItems = root.optJSONArray("evidence_items").mapObjects { o ->
        ErEvidenceItem(
          id = o.optString("id"),
          caseId = o.optString("case_id"),
          originalFilename = o.optString("original_filename", ""),
          description = o.optString("description", ""),
          category = o.optString("category", "SUPPORTING"),
          mimeType = o.optString("mime_type", "application/pdf"),
          fileSizeBytes = o.optLong("file_size_bytes", 0L),
          versionNo = o.optInt("version_no", 1),
          createdAt = o.optString("created_at", ""),
        )
      },
      mediationSessions = root.optJSONArray("mediation_sessions").mapObjects { o ->
        ErMediationItem(
          id = o.optString("id"),
          caseId = o.optString("case_id"),
          scheduledAt = o.optString("scheduled_at", ""),
          status = safeEnum(o.optString("status"), ErMediationStatus.SCHEDULED),
          sessionNotes = o.optString("session_notes", ""),
          isInternalOnly = o.optBoolean("is_internal_only", true),
        )
      },
      disciplinaryCases = root.optJSONArray("disciplinary_cases").mapObjects { o ->
        ErDisciplinaryCaseItem(
          id = o.optString("id"),
          caseId = o.optString("case_id"),
          employeeId = o.optString("employee_id"),
          allegationSummary = o.optString("allegation_summary", ""),
          policyReferenceText = o.optString("policy_reference_text", ""),
          findingSummary = o.optString("finding_summary", ""),
          recommendationSummary = o.optString("recommendation_summary", ""),
          status = o.optString("status", "ALLEGATION_RECORDED"),
          autoActionBlocked = o.optBoolean("auto_action_blocked", true),
          payrollImpactBlocked = o.optBoolean("payroll_impact_blocked", true),
        )
      },
      correctiveActions = root.optJSONArray("corrective_actions").mapObjects { parseCapa(it, "CORRECTIVE") },
      preventiveActions = root.optJSONArray("preventive_actions").mapObjects { parseCapa(it, "PREVENTIVE") },
      policyLinks = root.optJSONArray("policy_links").mapObjects { o ->
        ErPolicyLinkItem(
          id = o.optString("id"),
          caseId = o.optString("case_id"),
          regulatoryReferenceId = o.optNullableString("regulatory_reference_id"),
          sourceType = safeEnum(o.optString("policy_source_type"), ErPolicySourceType.COMPANY_REGULATION),
          referenceTitle = o.optString("reference_title", ""),
          clauseNote = o.optString("clause_note", ""),
          sourceUrl = o.optString("source_url", ""),
          isLegalAdvice = o.optBoolean("is_legal_advice", false),
        )
      },
      regulatoryReferences = root.optJSONArray("regulatory_references").mapObjects { o ->
        ErRegulatoryRefItem(
          id = o.optString("id"),
          code = o.optString("code"),
          title = o.optString("title"),
          sourceTier = o.optString("source_tier", ""),
          effectiveDate = o.optString("effective_date", ""),
          version = o.optString("version", ""),
        )
      },
      communications = root.optJSONArray("communications").mapObjects { o ->
        ErCommunicationItem(
          id = o.optString("id"),
          caseId = o.optString("case_id"),
          senderRoleLabel = o.optString("sender_role_label", "HR"),
          messageBody = o.optString("message_body", ""),
          isConfidentialInternal = o.optBoolean("is_confidential_internal", false),
          createdAt = o.optString("created_at", ""),
        )
      },
      departments = root.optJSONArray("departments").mapObjects { ErOptionItem(it.optString("id"), it.optString("name")) },
      branches = root.optJSONArray("branches").mapObjects { ErOptionItem(it.optString("id"), it.optString("name")) },
      employees = root.optJSONArray("employees").mapObjects { ErOptionItem(it.optString("id"), it.optString("full_name")) },
      analytics = parseAnalytics(root.optJSONObject("analytics"), settings.minAggregationThreshold),
    )
  }

  private fun parseSettings(o: JSONObject?): ErTenantSettings {
    if (o == null) return ErTenantSettings()
    return ErTenantSettings(
      allowIdentifiedReporting = o.optBoolean("allow_identified_reporting", true),
      allowConfidentialReporting = o.optBoolean("allow_confidential_reporting", true),
      allowAnonymousReporting = o.optBoolean("allow_anonymous_reporting", false),
      minAggregationThreshold = o.optInt("min_aggregation_threshold", 5).coerceIn(3, 50),
      signedUrlTtlSeconds = o.optInt("signed_url_ttl_seconds", 120).coerceIn(30, 120),
      defaultSlaDays = o.optInt("default_sla_days", 14).coerceIn(1, 180),
      autoDisciplinaryBlocked = o.optBoolean("auto_disciplinary_blocked", true),
    )
  }

  private fun parsePermissions(o: JSONObject?): ErPermissions {
    if (o == null) return ErPermissions()
    return ErPermissions(
      isHrAdmin = o.optBoolean("is_hr_admin", false),
      canViewConfidentialVault = o.optBoolean("can_view_confidential_vault", false),
      canManageCases = o.optBoolean("can_manage_cases", false),
      canInvestigate = o.optBoolean("can_investigate", false),
      canMediate = o.optBoolean("can_mediate", false),
      canManageDisciplinary = o.optBoolean("can_manage_disciplinary", false),
      canViewAnalytics = o.optBoolean("can_view_analytics", false),
    )
  }

  private fun parseCase(o: JSONObject): ErCaseItem = ErCaseItem(
    id = o.optString("id"),
    caseNumber = o.optString("case_number"),
    categoryCode = o.optString("category_code", "OTHER"),
    caseType = safeEnum(o.optString("case_type"), ErCaseType.COMPLAINT),
    privacyMode = safeEnum(o.optString("privacy_mode"), ErPrivacyMode.CONFIDENTIAL),
    severity = safeEnum(o.optString("severity"), ErSeverity.MEDIUM),
    priority = safeEnum(o.optString("priority"), ErPriority.NORMAL),
    status = safeEnum(o.optString("status"), ErCaseStatus.SUBMITTED),
    workflowStage = o.optString("workflow_stage", "INITIAL_ASSESSMENT"),
    title = o.optString("title"),
    summary = o.optString("summary"),
    isWhistleblower = o.optBoolean("is_whistleblower", false),
    retaliationConcern = o.optBoolean("retaliation_concern", false),
    dueDate = o.optNullableString("due_date"),
    decisionSummary = o.optString("decision_summary", ""),
    resolutionFeedback = o.optString("resolution_feedback", ""),
    reporterDisplay = o.optString("reporter_display", "Dilindungi (Rahasia)"),
    createdAt = o.optString("created_at", ""),
  )

  private fun parseCapa(o: JSONObject, kind: String): ErCapaItem = ErCapaItem(
    id = o.optString("id"),
    caseId = o.optString("case_id"),
    kind = kind,
    title = o.optString("title"),
    description = o.optString("description", ""),
    status = safeEnum(o.optString("status"), ErCapaStatus.OPEN),
    dueDate = o.optNullableString("due_date"),
    effectivenessNote = o.optString("effectiveness_note", ""),
  )

  private fun parseAnalytics(o: JSONObject?, defaultThreshold: Int): ErAnalyticsSummary {
    if (o == null) return ErAnalyticsSummary(minAggregationThreshold = defaultThreshold)
    return ErAnalyticsSummary(
      totalCases = o.optInt("total_cases", 0),
      openCases = o.optInt("open_cases", 0),
      closedCases = o.optInt("closed_cases", 0),
      overdueCases = o.optInt("overdue_cases", 0),
      minAggregationThreshold = o.optInt("min_aggregation_threshold", defaultThreshold).coerceIn(3, 50),
      suppressed = o.optBoolean("suppressed", false),
      bySeverity = o.optJSONObject("by_severity").toIntMap(),
      byCategory = o.optJSONObject("by_category").toIntMap(),
      privacyNotice = o.optString("privacy_notice", ""),
    )
  }

  private fun JSONObject?.toIntMap(): Map<String, Int> {
    if (this == null) return emptyMap()
    val map = LinkedHashMap<String, Int>()
    val it = keys()
    while (it.hasNext()) {
      val k = it.next()
      map[k] = optInt(k, 0)
    }
    return map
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
}
