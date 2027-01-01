package com.example.feature.documents

import org.json.JSONArray
import org.json.JSONObject

internal object DocumentsRemoteMapper {
  fun parseSnapshot(root: JSONObject): DocumentsHubSnapshot = DocumentsHubSnapshot(
    syncedAt = root.optString("synced_at", ""),
    settings = parseSettings(root.optJSONObject("settings")),
    permissions = parsePermissions(root.optJSONObject("permissions")),
    categories = parseArray(root.optJSONArray("categories")) { o ->
      DocumentCategoryItem(
        id = o.optString("id"),
        code = o.optString("code"),
        name = o.optString("name"),
        isSensitive = o.optBoolean("is_sensitive", true),
        requiresExpiry = o.optBoolean("requires_expiry", false),
        defaultReminderDays = o.optInt("default_reminder_days", 30),
        isMandatoryDefault = o.optBoolean("is_mandatory_default", false),
      )
    },
    documents = parseArray(root.optJSONArray("documents")) { o ->
      EmployeeDocumentItem(
        id = o.optString("id"),
        ownerEmployeeId = o.optString("owner_employee_id").takeIf { it.isNotBlank() && it != "null" },
        categoryId = o.optString("category_id").takeIf { it.isNotBlank() && it != "null" },
        categoryName = o.optString("category_name"),
        title = o.optString("title"),
        documentNumber = o.optString("document_number"),
        description = o.optString("description"),
        mimeType = o.optString("mime_type", "application/pdf"),
        originalFilename = o.optString("original_filename"),
        fileSizeBytes = o.optLong("file_size_bytes", 0L),
        currentVersionNo = o.optInt("current_version_no", 1),
        status = o.optString("status", "ACTIVE"),
        verificationStatus = safeEnum(o.optString("verification_status"), DocVerificationStatus.PENDING),
        issuedDate = o.optString("issued_date"),
        expiryDate = o.optString("expiry_date").takeIf { it.isNotBlank() && it != "null" },
        legalHold = o.optBoolean("legal_hold", false),
        legalHoldReason = o.optString("legal_hold_reason"),
        tags = parseStringList(o.optJSONArray("tags")),
      )
    },
    contracts = parseArray(root.optJSONArray("contracts")) { o ->
      EmploymentContractItem(
        id = o.optString("id"),
        employeeId = o.optString("employee_id"),
        employeeName = o.optString("employee_name"),
        contractNumber = o.optString("contract_number"),
        category = safeEnum(o.optString("category"), ContractCategory.PKWT),
        startDate = o.optString("start_date"),
        endDate = o.optString("end_date").takeIf { it.isNotBlank() && it != "null" },
        status = safeEnum(o.optString("status"), ContractStatus.DRAFT),
        positionTitle = o.optString("position_title"),
        locationLabel = o.optString("location_label"),
        termsSummary = o.optString("terms_summary"),
        durationMonths = if (o.isNull("duration_months")) null else o.optInt("duration_months"),
        probationEndDate = o.optString("probation_end_date").takeIf { it.isNotBlank() && it != "null" },
        pkwtSequenceNo = o.optInt("pkwt_sequence_no", 1),
        signatureStatus = safeEnum(o.optString("signature_status"), ContractSignatureStatus.NOT_REQUESTED),
        compensationReviewRequired = o.optBoolean("compensation_review_required", false),
        legalReviewRequired = o.optBoolean("legal_review_required", false),
        autoRenewalBlocked = o.optBoolean("auto_renewal_blocked", true),
        autoTerminationBlocked = o.optBoolean("auto_termination_blocked", true),
        autoPayrollCompBlocked = o.optBoolean("auto_payroll_comp_blocked", true),
      )
    },
    amendments = parseArray(root.optJSONArray("amendments")) { o ->
      ContractAmendmentItem(
        id = o.optString("id"),
        contractId = o.optString("contract_id"),
        amendmentNumber = o.optString("amendment_number"),
        reason = o.optString("reason"),
        changedClause = o.optString("changed_clause"),
        previousValue = o.optString("previous_value"),
        newValue = o.optString("new_value"),
        effectiveDate = o.optString("effective_date"),
        approvalStatus = o.optString("approval_status", "PENDING_APPROVAL"),
      )
    },
    signatures = parseArray(root.optJSONArray("signatures")) { o ->
      ContractSignatureItem(
        id = o.optString("id"),
        contractId = o.optString("contract_id"),
        providerCode = o.optString("provider_code", "NOT_CONFIGURED"),
        signatoryName = o.optString("signatory_name"),
        signatoryRole = o.optString("signatory_role", "EMPLOYEE"),
        status = safeEnum(o.optString("status"), ContractSignatureStatus.REQUESTED),
        isLegallyVerified = o.optBoolean("is_legally_verified", false),
        requestedAt = o.optString("requested_at"),
        signedAt = o.optString("signed_at").takeIf { it.isNotBlank() && it != "null" },
      )
    },
    approvals = parseArray(root.optJSONArray("approvals")) { o ->
      ContractApprovalItem(
        id = o.optString("id"),
        contractId = o.optString("contract_id"),
        stepRole = o.optString("step_role"),
        decision = o.optString("decision"),
        notes = o.optString("notes"),
        decidedAt = o.optString("decided_at"),
      )
    },
    verifications = parseArray(root.optJSONArray("verifications")) { o ->
      DocumentVerificationItem(
        id = o.optString("id"),
        documentId = o.optString("document_id"),
        decision = safeEnum(o.optString("decision"), DocVerificationStatus.UNDER_REVIEW),
        notes = o.optString("notes"),
        createdAt = o.optString("created_at"),
      )
    },
    templates = parseArray(root.optJSONArray("templates")) { o ->
      DocumentTemplateItem(
        id = o.optString("id"),
        docType = o.optString("doc_type"),
        title = o.optString("title"),
        versionNumber = o.optInt("version_number", 1),
        status = o.optString("status", "DRAFT"),
        isLegallyApproved = o.optBoolean("is_legally_approved", false),
        legalReviewNote = o.optString("legal_review_note"),
      )
    },
    retentionPolicies = parseArray(root.optJSONArray("retention_policies")) { o ->
      RetentionPolicyItem(
        id = o.optString("id"),
        dataCategory = o.optString("data_category"),
        retentionMonths = o.optInt("retention_months", 60),
        strategy = o.optString("strategy"),
        legalBasis = o.optString("legal_basis"),
        hasLegalHold = o.optBoolean("has_legal_hold", false),
      )
    },
    regulatoryReferences = parseArray(root.optJSONArray("regulatory_references")) { o ->
      DocRegulatoryRefItem(
        id = o.optString("id"),
        code = o.optString("code"),
        title = o.optString("title"),
        sourceTier = o.optString("source_tier"),
        effectiveDate = o.optString("effective_date"),
        version = o.optString("version"),
      )
    },
    employees = parseArray(root.optJSONArray("employees")) { o ->
      DocOptionItem(id = o.optString("id"), name = o.optString("name"))
    },
    analytics = parseAnalytics(root.optJSONObject("analytics")),
  )

  private fun parseSettings(o: JSONObject?): DocumentTenantSettings {
    if (o == null) return DocumentTenantSettings()
    val daysArr = o.optJSONArray("default_reminder_days")
    val days = if (daysArr != null && daysArr.length() > 0) {
      (0 until daysArr.length()).map { daysArr.optInt(it, 0) }
    } else listOf(90, 60, 30, 14, 7, 0)
    return DocumentTenantSettings(
      maxFileSizeBytes = o.optLong("max_file_size_bytes", 10_485_760L),
      signedUrlTtlSeconds = o.optInt("signed_url_ttl_seconds", 120),
      defaultReminderDays = days,
      legalReviewRequiredForPkwt = o.optBoolean("legal_review_required_for_pkwt", false),
      signatureProviderCode = o.optString("signature_provider_code", "NOT_CONFIGURED"),
      pkwtMaxMonthsAdvisory = o.optInt("pkwt_max_months_advisory", 60),
      autoRenewalBlocked = true,
      autoTerminationBlocked = true,
      autoPayrollCompBlocked = true,
    )
  }

  private fun parsePermissions(o: JSONObject?): DocumentPermissions {
    if (o == null) return DocumentPermissions()
    return DocumentPermissions(
      isHrAdmin = o.optBoolean("is_hr_admin", false),
      isManager = o.optBoolean("is_manager", false),
      canVerifyDocs = o.optBoolean("can_verify_docs", false),
      canManageContracts = o.optBoolean("can_manage_contracts", false),
      canApproveContracts = o.optBoolean("can_approve_contracts", false),
      canManageRetention = o.optBoolean("can_manage_retention", false),
      canViewAnalytics = o.optBoolean("can_view_analytics", false),
    )
  }

  private fun parseAnalytics(o: JSONObject?): DocumentsAnalyticsSummary {
    if (o == null) return DocumentsAnalyticsSummary()
    return DocumentsAnalyticsSummary(
      totalDocuments = o.optInt("total_documents"),
      verifiedDocuments = o.optInt("verified_documents"),
      pendingVerification = o.optInt("pending_verification"),
      rejectedDocuments = o.optInt("rejected_documents"),
      expiringDocuments = o.optInt("expiring_documents"),
      expiredDocuments = o.optInt("expired_documents"),
      activeContracts = o.optInt("active_contracts"),
      activePkwt = o.optInt("active_pkwt"),
      activePkwtt = o.optInt("active_pkwtt"),
      expiringContracts = o.optInt("expiring_contracts"),
      awaitingApprovalContracts = o.optInt("awaiting_approval_contracts"),
      awaitingSignatureContracts = o.optInt("awaiting_signature_contracts"),
    )
  }

  private fun <T> parseArray(arr: JSONArray?, mapper: (JSONObject) -> T): List<T> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { idx -> arr.optJSONObject(idx)?.let(mapper) }
  }

  private fun parseStringList(arr: JSONArray?): List<String> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
  }

  private inline fun <reified E : Enum<E>> safeEnum(raw: String, fallback: E): E =
    enumValues<E>().firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: fallback
}
