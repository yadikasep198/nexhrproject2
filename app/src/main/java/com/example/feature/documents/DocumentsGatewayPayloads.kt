package com.example.feature.documents

import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

internal object DocumentsGatewayPayloads {
  fun filterPayload(filter: DocumentsFilter): JSONObject = JSONObject()
    .put("search", filter.searchQuery.trim())
    .put("status_filter", filter.statusFilter.trim().uppercase())

  fun settingsPayload(s: DocumentTenantSettings): JSONObject = JSONObject()
    .put("max_file_size_bytes", s.maxFileSizeBytes.coerceIn(1024L, 10_485_760L))
    .put("signed_url_ttl_seconds", s.signedUrlTtlSeconds.coerceIn(30, 120))
    .put("default_reminder_days", JSONArray(s.defaultReminderDays))
    .put("legal_review_required_for_pkwt", s.legalReviewRequiredForPkwt)
    .put("signature_provider_code", s.signatureProviderCode.ifBlank { "NOT_CONFIGURED" })
    .put("pkwt_max_months_advisory", s.pkwtMaxMonthsAdvisory.coerceIn(1, 120))

  fun categoryPayload(
    code: String,
    name: String,
    isSensitive: Boolean,
    requiresExpiry: Boolean,
    defaultReminderDays: Int,
    isMandatoryDefault: Boolean,
    description: String,
  ): JSONObject = JSONObject()
    .put("code", code.trim().uppercase())
    .put("name", name.trim())
    .put("is_sensitive", isSensitive)
    .put("requires_expiry", requiresExpiry)
    .put("default_reminder_days", defaultReminderDays)
    .put("is_mandatory_default", isMandatoryDefault)
    .put("description", description.trim())

  fun uploadUrlPayload(
    documentId: String?,
    ownerEmployeeId: String?,
    categoryId: String?,
    title: String,
    description: String,
    documentNumber: String,
    tags: List<String>,
    expiryDate: String?,
    filename: String,
    mimeType: String,
    sizeBytes: Long,
    changeReason: String,
  ): JSONObject = JSONObject()
    .put("title", title.trim())
    .put("description", description.trim())
    .put("document_number", documentNumber.trim())
    .put("tags", JSONArray(tags))
    .put("original_filename", filename.trim())
    .put("mime_type", mimeType.trim().lowercase())
    .put("file_size_bytes", sizeBytes)
    .put("change_reason", changeReason.trim())
    .apply {
      documentId?.takeIf(String::isNotBlank)?.let { put("document_id", it) }
      ownerEmployeeId?.takeIf(String::isNotBlank)?.let { put("owner_employee_id", it) }
      categoryId?.takeIf(String::isNotBlank)?.let { put("category_id", it) }
      expiryDate?.takeIf(String::isNotBlank)?.let { put("expiry_date", it) }
    }

  fun downloadUrlPayload(entityType: String, entityId: String): JSONObject = JSONObject()
    .put("entity_type", entityType.trim().uppercase())
    .put("entity_id", entityId)

  fun verifyPayload(documentId: String, decision: DocVerificationStatus, notes: String): JSONObject = JSONObject()
    .put("document_id", documentId)
    .put("decision", decision.name)
    .put("notes", notes.trim())

  fun retentionPayload(documentId: String, actionType: String, reason: String): JSONObject = JSONObject()
    .put("document_id", documentId)
    .put("action_type", actionType.trim().uppercase())
    .put("reason", reason.trim())

  fun contractUpsertPayload(
    contractId: String?,
    employeeId: String,
    contractNumber: String,
    category: ContractCategory,
    startDate: String,
    endDate: String?,
    positionTitle: String,
    locationLabel: String,
    termsSummary: String,
    durationMonths: Int?,
    probationEndDate: String?,
    pkwtSequenceNo: Int,
    regulatoryReferenceId: String?,
    legalReviewRequired: Boolean,
  ): JSONObject = JSONObject()
    .put("employee_id", employeeId)
    .put("contract_number", contractNumber.trim())
    .put("category", category.name)
    .put("start_date", startDate.trim())
    .put("position_title", positionTitle.trim())
    .put("location_label", locationLabel.trim())
    .put("terms_summary", termsSummary.trim())
    .put("pkwt_sequence_no", pkwtSequenceNo)
    .put("legal_review_required", legalReviewRequired)
    .apply {
      contractId?.takeIf(String::isNotBlank)?.let { put("contract_id", it) }
      endDate?.takeIf(String::isNotBlank)?.let { put("end_date", it) }
      durationMonths?.let { put("duration_months", it) }
      probationEndDate?.takeIf(String::isNotBlank)?.let { put("probation_end_date", it) }
      regulatoryReferenceId?.takeIf(String::isNotBlank)?.let { put("regulatory_reference_id", it) }
    }

  fun contractTransitionPayload(
    contractId: String,
    targetStatus: ContractStatus,
    decision: String,
    stepRole: String,
    notes: String,
  ): JSONObject = JSONObject()
    .put("contract_id", contractId)
    .put("target_status", targetStatus.name)
    .put("decision", decision.trim().uppercase())
    .put("step_role", stepRole.trim().uppercase())
    .put("notes", notes.trim())

  fun amendmentPayload(
    contractId: String,
    amendmentNumber: String,
    reason: String,
    changedClause: String,
    previousValue: String,
    newValue: String,
    effectiveDate: String,
  ): JSONObject = JSONObject()
    .put("contract_id", contractId)
    .put("amendment_number", amendmentNumber.trim())
    .put("reason", reason.trim())
    .put("changed_clause", changedClause.trim())
    .put("previous_value", previousValue.trim())
    .put("new_value", newValue.trim())
    .put("effective_date", effectiveDate.trim())

  fun signaturePayload(
    contractId: String,
    signatoryName: String,
    signatoryRole: String,
    providerCode: String,
  ): JSONObject = JSONObject()
    .put("contract_id", contractId)
    .put("signatory_name", signatoryName.trim())
    .put("signatory_role", signatoryRole.trim().uppercase())
    .put("provider_code", providerCode.ifBlank { "NOT_CONFIGURED" })

  fun renewalPayload(originalContractId: String, recommendation: RenewalRecommendation, hrNote: String): JSONObject = JSONObject()
    .put("original_contract_id", originalContractId)
    .put("recommendation", recommendation.name)
    .put("hr_note", hrNote.trim())

  fun generateTemplatePayload(
    templateId: String,
    employeeId: String,
    documentNumber: String,
    effectiveDate: String,
    signatoryName: String,
  ): JSONObject = JSONObject()
    .put("template_id", templateId)
    .put("employee_id", employeeId)
    .put("document_number", documentNumber.trim())
    .put("effective_date", effectiveDate.trim())
    .put("signatory_name", signatoryName.trim())
}

object NexSharedDocumentsRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexDocumentsRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexDocumentsRepository {
    val repo = repos.getOrPut(tenantId) {
      NexDocumentsRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
