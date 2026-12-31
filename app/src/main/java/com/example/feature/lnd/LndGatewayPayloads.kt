package com.example.feature.lnd

import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

internal object LndGatewayPayloads {
  fun settingsPayload(settings: LndTenantSettings): JSONObject = JSONObject()
    .put("default_passing_score", settings.defaultPassingScore)
    .put("max_assessment_retakes", settings.maxAssessmentRetakes)
    .put("scoring_scale_max", settings.scoringScaleMax)
    .put("allow_employee_self_enrollment", settings.allowEmployeeSelfEnrollment)
    .put("require_manager_approval", settings.requireManagerApproval)
    .put("default_currency", settings.defaultCurrency)
    .put("industry_compliance_profile", settings.industryComplianceProfile)

  fun trainingNeedPayload(
    operation: String,
    needId: String?,
    sourceScope: LndNeedSourceScope,
    employeeId: String?,
    title: String,
    gapDescription: String,
    justification: String,
    priority: LndNeedPriority,
    isMandatory: Boolean,
    note: String,
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("source_scope", sourceScope.name)
    .put("title", title)
    .put("gap_description", gapDescription)
    .put("justification", justification)
    .put("priority", priority.name)
    .put("is_mandatory_regulation", isMandatory)
    .put("note", note)
    .apply {
      needId?.takeIf(String::isNotBlank)?.let { put("need_id", it) }
      employeeId?.takeIf(String::isNotBlank)?.let { put("employee_id", it) }
    }

  fun catalogCoursePayload(
    courseCode: String,
    title: String,
    description: String,
    categoryName: String,
    deliveryType: LndDeliveryType,
    level: LndTrainingLevel,
    durationHours: Double,
    objective: String,
    isK3Safety: Boolean,
    isMandatoryCompliance: Boolean,
    archive: Boolean,
  ): JSONObject = JSONObject()
    .put("course_code", courseCode)
    .put("title", title)
    .put("description", description)
    .put("category_code", if (isK3Safety) "K3_SAFETY" else "TECHNICAL")
    .put("category_name", categoryName.ifBlank { "Teknis & Kompetensi" })
    .put("delivery_type", deliveryType.name)
    .put("training_level", level.name)
    .put("duration_hours", durationHours)
    .put("learning_objective", objective)
    .put("is_k3_safety", isK3Safety)
    .put("is_mandatory_compliance", isMandatoryCompliance)
    .put("archive", archive)

  fun programSchedulePayload(
    operation: String,
    programId: String?,
    catalogId: String?,
    title: String,
    description: String,
    deliveryType: LndDeliveryType,
    maxCapacity: Int,
    instructorName: String,
    locationName: String,
    locationMode: LndLocationMode,
    sessionDate: String?,
    startTime: String,
    endTime: String,
    reason: String,
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("title", title)
    .put("description", description)
    .put("delivery_type", deliveryType.name)
    .put("max_capacity", maxCapacity)
    .put("instructor_name", instructorName)
    .put("location_name", locationName)
    .put("location_mode", locationMode.name)
    .put("start_time", startTime)
    .put("end_time", endTime)
    .put("reason", reason)
    .apply {
      programId?.takeIf(String::isNotBlank)?.let { put("program_id", it) }
      catalogId?.takeIf(String::isNotBlank)?.let { put("catalog_id", it) }
      sessionDate?.takeIf(String::isNotBlank)?.let { put("session_date", it) }
    }

  fun certificationPayload(
    operation: String,
    certificationId: String?,
    empCertId: String?,
    employeeId: String?,
    certCode: String?,
    title: String,
    origin: LndCertificationOrigin,
    issuerName: String,
    validityMonths: Int,
    certificateNumber: String,
    issueDate: String?,
    expirationDate: String?,
    isMandatory: Boolean,
    reason: String,
  ): JSONObject = JSONObject()
    .put("operation", operation)
    .put("title", title)
    .put("origin", origin.name)
    .put("issuer_name", issuerName)
    .put("validity_months", validityMonths)
    .put("certificate_number", certificateNumber)
    .put("is_mandatory", isMandatory)
    .put("reason", reason)
    .apply {
      certificationId?.takeIf(String::isNotBlank)?.let { put("certification_id", it) }
      empCertId?.takeIf(String::isNotBlank)?.let { put("emp_cert_id", it) }
      employeeId?.takeIf(String::isNotBlank)?.let { put("employee_id", it) }
      certCode?.takeIf(String::isNotBlank)?.let { put("cert_code", it) }
      issueDate?.takeIf(String::isNotBlank)?.let { put("issue_date", it) }
      expirationDate?.takeIf(String::isNotBlank)?.let { put("expiration_date", it) }
    }
}

object NexSharedLndRepositoryRegistry {
  private val repos = ConcurrentHashMap<String, NexLndRepository>()

  fun forTenant(
    tenantId: String,
    suspendAccessTokenProvider: (suspend () -> String?)? = null,
  ): NexLndRepository {
    val repo = repos.getOrPut(tenantId) {
      NexLndRepository(suspendAccessTokenProvider = suspendAccessTokenProvider)
    }
    repo.attachSuspendTokenProvider(suspendAccessTokenProvider)
    return repo
  }
}
