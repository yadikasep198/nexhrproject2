package com.example.feature.hr.core.domain

import com.example.core.model.NexRole

/**
 * Granular PBAC permissions separating HR Admin (operational) and HR Manager (oversight/approval).
 * Neither role automatically receives full Payroll or Platform Super Admin privileges.
 */
object HrPermissions {
  // Employee Master Data
  const val EMPLOYEE_VIEW = "hr.employee.view"
  const val EMPLOYEE_CREATE = "hr.employee.create"
  const val EMPLOYEE_UPDATE = "hr.employee.update"
  const val EMPLOYEE_SENSITIVE_VIEW_MASKED = "hr.employee.sensitive.view_masked"
  const val EMPLOYEE_HISTORY_VIEW = "hr.employee.history.view"
  const val EMPLOYEE_EXPORT = "hr.employee.export"

  // Contracts
  const val CONTRACT_VIEW = "hr.contract.view"
  const val CONTRACT_CREATE_DRAFT = "hr.contract.create_draft"
  const val CONTRACT_UPDATE = "hr.contract.update"
  const val CONTRACT_APPROVE = "hr.contract.approve"

  // Documents (private bucket + short-lived signed URLs)
  const val DOCUMENT_VIEW = "hr.document.view"
  const val DOCUMENT_UPLOAD = "hr.document.upload"
  const val DOCUMENT_VERIFY = "hr.document.verify"
  const val DOCUMENT_DOWNLOAD = "hr.document.download"

  // Lifecycle: Onboarding & Offboarding
  const val ONBOARDING_VIEW = "hr.onboarding.view"
  const val ONBOARDING_MANAGE = "hr.onboarding.manage"
  const val OFFBOARDING_VIEW = "hr.offboarding.view"
  const val OFFBOARDING_MANAGE = "hr.offboarding.manage"
  const val OFFBOARDING_APPROVE = "hr.offboarding.approve"

  // Organization
  const val ORG_VIEW = "hr.org.view"
  const val ORG_MANAGE = "hr.org.manage"

  // HR Process Center & Approvals (reuses UI-02/UI-03 engine)
  const val PROCESS_VIEW = "hr.process.view"
  const val PROCESS_SUBMIT = "hr.process.submit"
  const val PROCESS_APPROVE = "hr.process.approve"

  // Recruitment Coordination
  const val RECRUITMENT_VIEW = "hr.recruitment.view"
  const val RECRUITMENT_APPROVE = "hr.recruitment.approve"

  // Employee Relations & HR Cases (case-level restricted!)
  const val CASE_VIEW_ASSIGNED = "hr.case.view_assigned"
  const val CASE_VIEW_ALL = "hr.case.view_all"
  const val CASE_MANAGE = "hr.case.manage"

  // Analytics & Regulatory Intelligence
  const val ANALYTICS_VIEW = "hr.analytics.view"
  const val ANALYTICS_EXPORT = "hr.analytics.export"
  const val REGULATORY_VIEW = "hr.regulatory.view"
  const val REGULATORY_CONFIGURE = "hr.regulatory.configure"

  /** Explicitly forbidden by default for BOTH HR Admin and HR Manager. */
  val forbiddenByDefault: Set<String> =
    setOf(
      "payroll.view_salary",
      "payroll.run",
      "payroll.modify_bank",
      "employee.view_unmasked_nik",
      "employee.view_unmasked_npwp",
      "employee.view_bank_account",
      "employee.delete_hard",
      "tenant.manage",
      "subscription.manage",
      "platform.super_admin",
    )

  /** Operational subset granted to HR Admin by default (NO automatic HR Manager approvals or case_view_all). */
  val defaultHrAdminPermissions: Set<String> =
    setOf(
      EMPLOYEE_VIEW,
      EMPLOYEE_CREATE,
      EMPLOYEE_UPDATE,
      EMPLOYEE_SENSITIVE_VIEW_MASKED,
      EMPLOYEE_HISTORY_VIEW,
      CONTRACT_VIEW,
      CONTRACT_CREATE_DRAFT,
      CONTRACT_UPDATE,
      DOCUMENT_VIEW,
      DOCUMENT_UPLOAD,
      DOCUMENT_VERIFY,
      DOCUMENT_DOWNLOAD,
      ONBOARDING_VIEW,
      ONBOARDING_MANAGE,
      OFFBOARDING_VIEW,
      OFFBOARDING_MANAGE,
      ORG_VIEW,
      PROCESS_VIEW,
      PROCESS_SUBMIT,
      RECRUITMENT_VIEW,
      CASE_VIEW_ASSIGNED,
      REGULATORY_VIEW,
    )

  /** Oversight & approval subset granted to HR Manager (strictly separated from Payroll & Super Admin). */
  val defaultHrManagerPermissions: Set<String> =
    defaultHrAdminPermissions +
      setOf(
        EMPLOYEE_EXPORT,
        CONTRACT_APPROVE,
        OFFBOARDING_APPROVE,
        ORG_MANAGE,
        PROCESS_APPROVE,
        RECRUITMENT_APPROVE,
        CASE_VIEW_ALL,
        CASE_MANAGE,
        ANALYTICS_VIEW,
        ANALYTICS_EXPORT,
        REGULATORY_CONFIGURE,
      )
}

data class HrContext(
  val tenantId: String,
  val companyId: String,
  val companyName: String,
  val actorEmployeeId: String,
  val actorName: String,
  val activeRole: NexRole = NexRole.HR_MANAGER,
  val scopedBranchIds: Set<String> = setOf("wp-jakarta-hq", "wp-bandung-hub"),
  val scopedDepartmentIds: Set<String> = setOf("dept-product-design", "dept-engineering", "dept-hr"),
  val permissions: Set<String> =
    if (activeRole == NexRole.HR_ADMIN) HrPermissions.defaultHrAdminPermissions
    else HrPermissions.defaultHrManagerPermissions,
  val isCompanyWideScope: Boolean = activeRole == NexRole.HR_MANAGER,
  val timezoneLabel: String = "WIB",
) {
  fun hasPermission(permission: String): Boolean = permission in permissions

  fun isForbidden(permission: String): Boolean =
    permission in HrPermissions.forbiddenByDefault && permission !in permissions
}
