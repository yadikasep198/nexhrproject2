package com.example.feature.relations

import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

internal object RelationsGatewayPayloads {
  fun filterPayload(filter: ErAnalyticsFilter): JSONObject = JSONObject().apply {
    filter.departmentId?.takeIf(String::isNotBlank)?.let { put("department_id", it) }
    filter.branchId?.takeIf(String::isNotBlank)?.let { put("branch_id", it) }
    filter.severity?.let { put("severity", it.name) }
  }

  fun settingsPayload(s: ErTenantSettings): JSONObject = JSONObject()
    .put("allow_identified_reporting", s.allowIdentifiedReporting)
    .put("allow_confidential_reporting", s.allowConfidentialReporting)
    .put("allow_anonymous_reporting", s.allowAnonymousReporting)
    .put("min_aggregation_threshold", s.minAggregationThreshold.coerceIn(3, 50))
    .put("signed_url_ttl_seconds", s.signedUrlTtlSeconds.coerceIn(30, 120))
    .put("default_sla_days", s.defaultSlaDays.coerceIn(1, 180))

  fun submitCasePayload(
    title: String,
    summary: String,
    categoryCode: String,
    caseType: ErCaseType,
    privacyMode: ErPrivacyMode,
    severity: ErSeverity,
    priority: ErPriority,
    isWhistleblower: Boolean,
    retaliationConcern: Boolean,
    subjectEmployeeId: String?,
  ): JSONObject = JSONObject()
    .put("title", title.trim())
    .put("summary", summary.trim())
    .put("category_code", categoryCode.trim().uppercase())
    .put("case_type", caseType.name)
    .put("privacy_mode", privacyMode.name)
    .put("severity", severity.name)
    .put("priority", priority.name)
    .put("is_whistleblower", isWhistleblower)
    .put("retaliation_concern", retaliationConcern)
    .apply {
      subjectEmployeeId?.takeIf(String::isNotBlank)?.let { put("subject_employee_id", it) }
    }

  fun transitionPayload(caseId: String, targetStatus: ErCaseStatus, decisionSummary: String): JSONObject = JSONObject()
    .put("operation", "TRANSITION")
    .put("case_id", caseId)
    .put("target_status", targetStatus.name)
    .put("decision_summary", decisionSummary.trim())

  fun feedbackPayload(caseId: String, feedback: String): JSONObject = JSONObject()
    .put("operation", "SUBMIT_FEEDBACK")
    .put("case_id", caseId)
    .put("resolution_feedback", feedback.trim())

  fun policyLinkPayload(
    caseId: String,
    regulatoryReferenceId: String?,
    sourceType: ErPolicySourceType,
    referenceTitle: String,
    clauseNote: String,
    sourceUrl: String,
  ): JSONObject = JSONObject()
    .put("operation", "LINK_POLICY")
    .put("case_id", caseId)
    .put("policy_source_type", sourceType.name)
    .put("reference_title", referenceTitle.trim())
    .put("clause_note", clauseNote.trim())
    .put("source_url", sourceUrl.trim())
    .apply {
      regulatoryReferenceId?.takeIf(String::isNotBlank)?.let { put("regulatory_reference_id", it) }
    }

  fun investigationPayload(
    operation: String,
    caseId: String,
    investigationId: String? = null,
    findingId: String? = null,
    scope: String = "",
    allegationSummary: String = "",
    findingSummary: String = "",
    determinationStatus: String = "UNVERIFIED",
    revisionReason: String = "",
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("case_id", caseId)
    .put("scope", scope.trim())
    .put("allegation_summary", allegationSummary.trim())
    .put("finding_summary", findingSummary.trim())
    .put("determination_status", determinationStatus.trim().uppercase())
    .put("revision_reason", revisionReason.trim())
    .apply {
      investigationId?.takeIf(String::isNotBlank)?.let { put("investigation_id", it) }
      findingId?.takeIf(String::isNotBlank)?.let { put("finding_id", it) }
    }

  fun evidenceUploadPayload(
    caseId: String,
    filename: String,
    mimeType: String,
    sizeBytes: Long,
    description: String,
  ): JSONObject = JSONObject()
    .put("case_id", caseId)
    .put("original_filename", filename.trim())
    .put("mime_type", mimeType.trim().lowercase())
    .put("file_size_bytes", sizeBytes)
    .put("description", description.trim())

  fun mediationPayload(
    operation: String,
    caseId: String,
    sessionId: String? = null,
    scheduledAtIso: String = "",
    status: ErMediationStatus = ErMediationStatus.SCHEDULED,
    notes: String = "",
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("case_id", caseId)
    .put("scheduled_at", scheduledAtIso)
    .put("status", status.name)
    .put("notes", notes.trim())
    .apply {
      sessionId?.takeIf(String::isNotBlank)?.let { put("session_id", it) }
    }

  fun disciplinaryPayload(
    operation: String,
    caseId: String,
    disciplinaryCaseId: String? = null,
    employeeId: String? = null,
    allegationSummary: String = "",
    policyReferenceText: String = "",
    findingSummary: String = "",
    recommendationSummary: String = "",
    decisionType: ErDisciplinaryDecisionType = ErDisciplinaryDecisionType.NO_ACTION,
    decisionSummary: String = "",
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("case_id", caseId)
    .put("allegation_summary", allegationSummary.trim())
    .put("policy_reference_text", policyReferenceText.trim())
    .put("finding_summary", findingSummary.trim())
    .put("recommendation_summary", recommendationSummary.trim())
    .put("decision_type", decisionType.name)
    .put("decision_summary", decisionSummary.trim())
    .apply {
      disciplinaryCaseId?.takeIf(String::isNotBlank)?.let { put("disciplinary_case_id", it) }
      employeeId?.takeIf(String::isNotBlank)?.let { put("employee_id", it) }
    }

  fun capaPayload(
    kind: String,
    operation: String,
    caseId: String?,
    actionId: String?,
    title: String,
    description: String,
    status: ErCapaStatus,
    effectivenessNote: String,
  ): JSONObject = JSONObject()
    .put("action_kind", kind.trim().uppercase())
    .put("operation", operation.trim().uppercase())
    .put("title", title.trim())
    .put("description", description.trim())
    .put("status", status.name)
    .put("effectiveness_note", effectivenessNote.trim())
    .apply {
      caseId?.takeIf(String::isNotBlank)?.let { put("case_id", it) }
      actionId?.takeIf(String::isNotBlank)?.let { put("action_id", it) }
    }

  fun messagePayload(caseId: String, messageBody: String, isConfidentialInternal: Boolean): JSONObject = JSONObject()
    .put("case_id", caseId)
    .put("message_body", messageBody.trim())
    .put("is_confidential_internal", isConfidentialInternal)
}

object NexSharedRelationsRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexRelationsRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexRelationsRepository {
    val repo = repos.getOrPut(tenantId) {
      NexRelationsRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
