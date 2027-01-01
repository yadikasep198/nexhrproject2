package com.example.feature.compliance

import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

internal object ComplianceGatewayPayloads {
  fun filterPayload(filter: ComplianceFilter): JSONObject = JSONObject()
    .put("search", filter.searchQuery.trim())
    .put("status_filter", filter.statusFilter.trim().uppercase())

  fun settingsPayload(s: ComplianceTenantSettings): JSONObject = JSONObject()
    .put("default_reminder_days", JSONArray(s.defaultReminderDays))
    .put("auto_escalate_overdue", s.autoEscalateOverdue)
    .put("max_evidence_size_bytes", s.maxEvidenceSizeBytes.coerceIn(1024L, 10_485_760L))
    .put("signed_url_ttl_seconds", s.signedUrlTtlSeconds.coerceIn(30, 120))

  fun obligationPayload(
    obligationId: String?,
    code: String,
    title: String,
    description: String,
    domainCategory: ComplianceDomainCategory,
    legalSourceRef: String,
    scopeType: String,
    departmentId: String?,
    branchId: String?,
    assignedEmployeeId: String?,
    recurrence: ComplianceRecurrence,
    dueDate: String,
    reminderDaysBefore: Int,
    severity: String,
  ): JSONObject = JSONObject()
    .put("code", code.trim().uppercase())
    .put("title", title.trim())
    .put("description", description.trim())
    .put("domain_category", domainCategory.name)
    .put("legal_source_ref", legalSourceRef.trim())
    .put("scope_type", scopeType.trim().uppercase())
    .put("recurrence", recurrence.name)
    .put("due_date", dueDate.trim())
    .put("reminder_days_before", reminderDaysBefore.coerceIn(0, 180))
    .put("severity", severity.trim().uppercase())
    .apply {
      obligationId?.takeIf(String::isNotBlank)?.let { put("obligation_id", it) }
      departmentId?.takeIf(String::isNotBlank)?.let { put("department_id", it) }
      branchId?.takeIf(String::isNotBlank)?.let { put("branch_id", it) }
      assignedEmployeeId?.takeIf(String::isNotBlank)?.let { put("assigned_employee_id", it) }
    }

  fun obligationStatusPayload(obligationId: String, targetStatus: ComplianceObligationStatus, notes: String): JSONObject = JSONObject()
    .put("obligation_id", obligationId)
    .put("target_status", targetStatus.name)
    .put("notes", notes.trim())

  fun evidenceUploadPayload(
    entityType: String,
    entityId: String,
    title: String,
    filename: String,
    mimeType: String,
    sizeBytes: Long,
  ): JSONObject = JSONObject()
    .put("entity_type", entityType.trim().uppercase())
    .put("entity_id", entityId)
    .put("title", title.trim())
    .put("original_filename", filename.trim())
    .put("mime_type", mimeType.trim().lowercase())
    .put("file_size_bytes", sizeBytes)

  fun policyUpsertPayload(
    policyId: String?,
    policyCode: String,
    title: String,
    category: PolicyCategory,
    audienceScope: PolicyAudienceScope,
    departmentId: String?,
    branchId: String?,
    requiresAcknowledgment: Boolean,
    reviewCycleMonths: Int,
    summary: String,
    contentBody: String,
    changeNotes: String,
    effectiveDate: String,
    expirationDate: String?,
  ): JSONObject = JSONObject()
    .put("policy_code", policyCode.trim().uppercase())
    .put("title", title.trim())
    .put("category", category.name)
    .put("audience_scope", audienceScope.name)
    .put("requires_acknowledgment", requiresAcknowledgment)
    .put("review_cycle_months", reviewCycleMonths.coerceIn(1, 60))
    .put("summary", summary.trim())
    .put("content_body", contentBody.trim())
    .put("change_notes", changeNotes.trim())
    .put("effective_date", effectiveDate.trim())
    .apply {
      policyId?.takeIf(String::isNotBlank)?.let { put("policy_id", it) }
      departmentId?.takeIf(String::isNotBlank)?.let { put("department_id", it) }
      branchId?.takeIf(String::isNotBlank)?.let { put("branch_id", it) }
      expirationDate?.takeIf(String::isNotBlank)?.let { put("expiration_date", it) }
    }

  fun regulatoryChangePayload(
    regulationNumber: String,
    title: String,
    issuingInstitution: String,
    category: String,
    publicationDate: String?,
    effectiveDate: String?,
    changeSummary: String,
    affectedProcess: String,
    targetModule: String,
    impactNote: String,
    recommendedAction: String,
    dueDate: String?,
  ): JSONObject = JSONObject()
    .put("regulation_number", regulationNumber.trim())
    .put("title", title.trim())
    .put("issuing_institution", issuingInstitution.trim())
    .put("category", category.trim())
    .put("change_summary", changeSummary.trim())
    .put("affected_process", affectedProcess.trim())
    .put("target_module", targetModule.trim().uppercase())
    .put("impact_note", impactNote.trim())
    .put("recommended_action", recommendedAction.trim())
    .apply {
      publicationDate?.takeIf(String::isNotBlank)?.let { put("publication_date", it) }
      effectiveDate?.takeIf(String::isNotBlank)?.let { put("effective_date", it) }
      dueDate?.takeIf(String::isNotBlank)?.let { put("due_date", it) }
    }

  fun auditUpsertPayload(
    auditId: String?,
    auditCode: String,
    title: String,
    auditType: String,
    scopeSummary: String,
    departmentId: String?,
    branchId: String?,
    scheduledDate: String,
    status: AuditStatus,
    summaryNotes: String,
  ): JSONObject = JSONObject()
    .put("audit_code", auditCode.trim().uppercase())
    .put("title", title.trim())
    .put("audit_type", auditType.trim().uppercase())
    .put("scope_summary", scopeSummary.trim())
    .put("scheduled_date", scheduledDate.trim())
    .put("status", status.name)
    .put("summary_notes", summaryNotes.trim())
    .apply {
      auditId?.takeIf(String::isNotBlank)?.let { put("audit_id", it) }
      departmentId?.takeIf(String::isNotBlank)?.let { put("department_id", it) }
      branchId?.takeIf(String::isNotBlank)?.let { put("branch_id", it) }
    }

  fun findingPayload(
    auditId: String,
    title: String,
    description: String,
    severity: AuditSeverity,
    ownerEmployeeId: String?,
    dueDate: String?,
    capaTitle: String,
    capaActionPlan: String,
  ): JSONObject = JSONObject()
    .put("audit_id", auditId)
    .put("title", title.trim())
    .put("description", description.trim())
    .put("severity", severity.name)
    .put("capa_title", capaTitle.trim())
    .put("capa_action_plan", capaActionPlan.trim())
    .apply {
      ownerEmployeeId?.takeIf(String::isNotBlank)?.let { put("owner_employee_id", it) }
      dueDate?.takeIf(String::isNotBlank)?.let { put("due_date", it) }
    }
}

object NexSharedComplianceRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexComplianceRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexComplianceRepository {
    val repo = repos.getOrPut(tenantId) {
      NexComplianceRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
