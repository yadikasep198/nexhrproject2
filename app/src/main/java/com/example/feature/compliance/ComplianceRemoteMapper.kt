package com.example.feature.compliance

import com.example.feature.compliance.domain.ComplianceReportPayload
import org.json.JSONArray
import org.json.JSONObject

internal object ComplianceRemoteMapper {
  fun parseSnapshot(root: JSONObject): ComplianceHubSnapshot {
    val sj = root.optJSONObject("settings") ?: JSONObject()
    val daysArr = sj.optJSONArray("default_reminder_days")
    val reminderDays = if (daysArr != null) {
      (0 until daysArr.length()).map { daysArr.optInt(it) }
    } else {
      listOf(60, 30, 14, 7, 0)
    }
    val settings = ComplianceTenantSettings(
      defaultReminderDays = reminderDays,
      autoEscalateOverdue = sj.optBoolean("auto_escalate_overdue", true),
      maxEvidenceSizeBytes = sj.optLong("max_evidence_size_bytes", 10_485_760L),
      signedUrlTtlSeconds = sj.optInt("signed_url_ttl_seconds", 120),
      requireDualControlVerification = sj.optBoolean("require_dual_control_verification", true),
      scoreMethodologyVersion = sj.optString("score_methodology_version", "APPLICABLE_RATIO_V1"),
    )

    val pj = root.optJSONObject("permissions") ?: JSONObject()
    val permissions = CompliancePermissions(
      isComplianceOfficer = pj.optBoolean("is_compliance_officer", false),
      isHrStaff = pj.optBoolean("is_hr_staff", false),
      isManager = pj.optBoolean("is_manager", false),
      canViewDashboard = pj.optBoolean("can_view_dashboard", false),
      canManageObligations = pj.optBoolean("can_manage_obligations", false),
      canVerifyObligations = pj.optBoolean("can_verify_obligations", false),
      canManagePolicies = pj.optBoolean("can_manage_policies", false),
      canPublishPolicies = pj.optBoolean("can_publish_policies", false),
      canManageRegulatory = pj.optBoolean("can_manage_regulatory", false),
      canManageAudits = pj.optBoolean("can_manage_audits", false),
      canManageCapa = pj.optBoolean("can_manage_capa", false),
      canExportReports = pj.optBoolean("can_export_reports", false),
    )

    val mj = root.optJSONObject("metrics") ?: JSONObject()
    val metrics = ComplianceMetricsSummary(
      complianceScorePct = mj.optDouble("compliance_score_pct", 0.0),
      totalObligations = mj.optInt("total_obligations", 0),
      compliantCount = mj.optInt("compliant_count", 0),
      nonCompliantCount = mj.optInt("non_compliant_count", 0),
      overdueCount = mj.optInt("overdue_count", 0),
      upcomingDeadlinesCount = mj.optInt("upcoming_deadlines_count", 0),
      openCapaCount = mj.optInt("open_capa_count", 0),
      unreadAlertsCount = mj.optInt("unread_alerts_count", 0),
      departmentScores = mapArray(mj.optJSONArray("department_scores")) { o ->
        ScopeScoreItem(
          scopeId = o.optString("scope_id"),
          scopeName = o.optString("scope_name"),
          total = o.optInt("total"),
          compliant = o.optInt("compliant"),
          scorePct = o.optDouble("score_pct"),
        )
      },
      branchScores = mapArray(mj.optJSONArray("branch_scores")) { o ->
        ScopeScoreItem(
          scopeId = o.optString("scope_id"),
          scopeName = o.optString("scope_name"),
          total = o.optInt("total"),
          compliant = o.optInt("compliant"),
          scorePct = o.optDouble("score_pct"),
        )
      },
    )

    return ComplianceHubSnapshot(
      syncedAt = root.optString("synced_at", ""),
      settings = settings,
      permissions = permissions,
      obligations = mapArray(root.optJSONArray("obligations")) { o ->
        ComplianceObligationItem(
          id = o.optString("id"),
          code = o.optString("code"),
          title = o.optString("title"),
          description = o.optString("description"),
          domainCategory = enumOr(o.optString("domain_category"), ComplianceDomainCategory.OTHER),
          legalSourceRef = o.optString("legal_source_ref"),
          scopeType = o.optString("scope_type", "COMPANY"),
          departmentId = o.optNullableString("department_id"),
          departmentName = o.optNullableString("department_name") ?: "",
          branchId = o.optNullableString("branch_id"),
          branchName = o.optNullableString("branch_name") ?: "",
          assignedEmployeeId = o.optNullableString("assigned_employee_id"),
          assignedEmployeeName = o.optNullableString("assigned_employee_name") ?: "",
          recurrence = enumOr(o.optString("recurrence"), ComplianceRecurrence.NONE),
          dueDate = o.optNullableString("due_date") ?: "",
          reminderDaysBefore = o.optInt("reminder_days_before", 14),
          status = enumOr(o.optString("status"), ComplianceObligationStatus.NOT_STARTED),
          severity = o.optNullableString("severity") ?: "HIGH",
          verificationNotes = o.optNullableString("verification_notes") ?: "",
          verifiedAt = o.optNullableString("verified_at"),
        )
      },
      policies = mapArray(root.optJSONArray("policies")) { o ->
        HrPolicyVersionItem(
          policyId = o.optString("policy_id"),
          policyCode = o.optString("policy_code"),
          title = o.optString("title"),
          category = enumOr(o.optString("category"), PolicyCategory.OTHER),
          audienceScope = enumOr(o.optString("audience_scope"), PolicyAudienceScope.ALL_EMPLOYEES),
          requiresAcknowledgment = o.optBoolean("requires_acknowledgment", true),
          versionId = o.optString("version_id"),
          versionNumber = o.optInt("version_number", 1),
          summary = o.optNullableString("summary") ?: "",
          contentBody = o.optNullableString("content_body") ?: "",
          effectiveDate = o.optNullableString("effective_date") ?: "",
          nextReviewDate = o.optNullableString("next_review_date"),
          status = enumOr(o.optString("status"), PolicyVersionStatus.DRAFT),
          acknowledgedByActor = o.optBoolean("acknowledged_by_actor", false),
          acknowledgedCount = if (o.isNull("acknowledged_count")) null else o.optInt("acknowledged_count"),
        )
      },
      regulatoryImpacts = mapArray(root.optJSONArray("regulatory_impacts")) { o ->
        RegulatoryImpactItem(
          id = o.optString("id"),
          sourceId = o.optString("source_id"),
          regulationNumber = o.optString("regulation_number"),
          title = o.optString("title"),
          issuingInstitution = o.optNullableString("issuing_institution") ?: "",
          effectiveDate = o.optNullableString("effective_date") ?: "",
          monitoringMode = o.optNullableString("monitoring_mode") ?: "MANUAL_ONLY",
          affectedProcess = o.optNullableString("affected_process") ?: "",
          targetModule = o.optNullableString("target_module") ?: "HR",
          recommendedAction = o.optNullableString("recommended_action") ?: "",
          requiredReviewNote = o.optNullableString("required_review_note") ?: "",
          dueDate = o.optNullableString("due_date"),
          status = o.optNullableString("status") ?: "PERLU_DITINJAU",
        )
      },
      audits = mapArray(root.optJSONArray("audits")) { o ->
        ComplianceAuditItem(
          id = o.optString("id"),
          auditCode = o.optString("audit_code"),
          title = o.optString("title"),
          auditType = o.optNullableString("audit_type") ?: "INTERNAL_HR",
          scopeSummary = o.optNullableString("scope_summary") ?: "",
          scheduledDate = o.optNullableString("scheduled_date") ?: "",
          status = enumOr(o.optString("status"), AuditStatus.PLANNED),
          findingsCount = o.optInt("findings_count", 0),
        )
      },
      findings = mapArray(root.optJSONArray("findings")) { o ->
        ComplianceAuditFindingItem(
          id = o.optString("id"),
          auditId = o.optString("audit_id"),
          title = o.optString("title"),
          description = o.optNullableString("description") ?: "",
          severity = enumOr(o.optString("severity"), AuditSeverity.MINOR),
          status = o.optNullableString("status") ?: "OPEN",
          dueDate = o.optNullableString("due_date"),
        )
      },
      capas = mapArray(root.optJSONArray("capas")) { o ->
        ComplianceCapaItem(
          id = o.optString("id"),
          findingId = o.optString("finding_id"),
          auditId = o.optString("audit_id"),
          actionType = o.optNullableString("action_type") ?: "CORRECTIVE",
          title = o.optString("title"),
          actionPlan = o.optNullableString("action_plan") ?: "",
          assignedEmployeeId = o.optNullableString("assigned_employee_id"),
          dueDate = o.optNullableString("due_date") ?: "",
          status = enumOr(o.optString("status"), CapaStatus.OPEN),
          completionNotes = o.optNullableString("completion_notes") ?: "",
        )
      },
      evidence = mapArray(root.optJSONArray("evidence")) { o ->
        ComplianceEvidenceItem(
          id = o.optString("id"),
          entityType = o.optString("entity_type"),
          entityId = o.optString("entity_id"),
          title = o.optString("title"),
          originalFilename = o.optString("original_filename"),
          mimeType = o.optString("mime_type"),
          fileSizeBytes = o.optLong("file_size_bytes"),
        )
      },
      alerts = mapArray(root.optJSONArray("alerts")) { o ->
        ComplianceAlertItem(
          id = o.optString("id"),
          alertType = o.optString("alert_type"),
          severity = o.optString("severity"),
          referenceType = o.optString("reference_type"),
          referenceId = o.optString("reference_id"),
          title = o.optString("title"),
          message = o.optString("message"),
          isRead = o.optBoolean("is_read", false),
          createdAt = o.optString("created_at"),
        )
      },
      departments = mapArray(root.optJSONArray("departments")) { o -> ComplianceOptionItem(o.optString("id"), o.optString("name")) },
      branches = mapArray(root.optJSONArray("branches")) { o -> ComplianceOptionItem(o.optString("id"), o.optString("name")) },
      employees = mapArray(root.optJSONArray("employees")) { o -> ComplianceOptionItem(o.optString("id"), o.optString("name")) },
      metrics = metrics,
    )
  }

  fun parseReportPayload(root: JSONObject, reportType: ComplianceReportType): ComplianceReportPayload {
    val rowsArr = root.optJSONArray("rows") ?: JSONArray()
    val generatedAt = root.optString("generated_at", "")
    val headers = when (reportType) {
      ComplianceReportType.OVERVIEW -> listOf("Kode", "Kewajiban", "Domain", "Status", "Tenggat", "Departemen", "Cabang")
      ComplianceReportType.POLICY_ACK -> listOf("Kode Kebijakan", "Judul", "Versi", "Tanggal Berlaku", "Jumlah Disetujui")
      ComplianceReportType.AUDIT_CAPA -> listOf("Kode Audit", "Audit", "Temuan", "Keparahan", "Status CAPA", "Tenggat")
    }
    val rows = (0 until rowsArr.length()).mapNotNull { idx ->
      val o = rowsArr.optJSONObject(idx) ?: return@mapNotNull null
      when (reportType) {
        ComplianceReportType.OVERVIEW -> listOf(
          o.optString("code"), o.optString("title"), o.optString("domain"),
          o.optString("status"), o.optString("due_date"), o.optString("department"), o.optString("branch"),
        )
        ComplianceReportType.POLICY_ACK -> listOf(
          o.optString("policy_code"), o.optString("title"), "v${o.optInt("version_number", 1)}",
          o.optString("effective_date"), o.optInt("acknowledged_count", 0).toString(),
        )
        ComplianceReportType.AUDIT_CAPA -> listOf(
          o.optString("audit_code"), o.optString("audit_title"), o.optString("finding_title"),
          o.optString("severity"), o.optString("capa_status"), o.optString("due_date"),
        )
      }
    }
    return ComplianceReportPayload(reportType, generatedAt, headers, rows)
  }

  private inline fun <T> mapArray(arr: JSONArray?, mapper: (JSONObject) -> T): List<T> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { idx -> arr.optJSONObject(idx)?.let(mapper) }
  }

  private inline fun <reified E : Enum<E>> enumOr(raw: String, fallback: E): E =
    enumValues<E>().firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: fallback

  private fun JSONObject.optNullableString(key: String): String? =
    if (isNull(key)) null else optString(key, "").trim().ifBlank { null }
}
