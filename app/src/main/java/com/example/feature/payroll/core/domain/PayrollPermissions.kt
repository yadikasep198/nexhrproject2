package com.example.feature.payroll.core.domain

import com.example.core.model.NexRole

enum class PayrollPersona(val label: String, val roleBadge: String) {
  PAYROLL_ADMIN("Payroll Admin", "Maker / Kalkulasi"),
  FINANCE_MANAGER("Finance Manager", "Checker / Keuangan"),
  PAYROLL_APPROVER("Payroll Approver", "Otorisasi Akhir"),
}

/**
 * Granular PBAC permissions for NexHR UI-05 Payroll & Finance.
 * Strictly separates Maker (Payroll Admin) and Checker/Approver (Finance Manager / Payroll Approver).
 * HR Admin / HR Manager do NOT automatically receive any salary, tax, or bank permissions.
 */
object PayrollPermissions {
  const val DASHBOARD_VIEW = "payroll.dashboard.view"
  const val PERIOD_VIEW = "payroll.period.view"
  const val PERIOD_MANAGE = "payroll.period.manage"
  const val PERIOD_CLOSE = "payroll.period.close"

  const val PROFILE_VIEW = "payroll.profile.view"
  const val PROFILE_MANAGE = "payroll.profile.manage"
  const val SALARY_VIEW = "payroll.view_salary"
  const val BANK_VIEW_UNMASKED = "payroll.bank.view_unmasked"
  const val TAX_VIEW = "payroll.tax.view"

  const val COMPONENT_VIEW = "payroll.component.view"
  const val COMPONENT_MANAGE = "payroll.component.manage"

  const val CALCULATE = "payroll.calculate"
  const val RUN_SUBMIT = "payroll.run.submit"
  const val APPROVE = "payroll.approve"
  const val LOCK = "payroll.lock"

  const val PAYMENT_VIEW = "payroll.payment.view"
  const val PAYMENT_MANAGE = "payroll.payment.manage"
  const val PAYMENT_CONFIRM = "payroll.payment.confirm"

  const val PAYSLIP_VIEW_OWN = "payroll.payslip.view_own"
  const val PAYSLIP_VIEW_ALL = "payroll.payslip.view_all"

  const val REIMBURSEMENT_VIEW = "payroll.reimbursement.view"
  const val REIMBURSEMENT_APPROVE = "payroll.reimbursement.approve"

  const val CORRECTION_SUBMIT = "payroll.correction.submit"
  const val CORRECTION_APPROVE = "payroll.correction.approve"

  const val REPORT_VIEW = "payroll.report.view"
  const val REPORT_EXPORT = "payroll.report.export"
  const val ACCOUNTING_VIEW = "payroll.accounting.view"
  const val AUDIT_VIEW = "payroll.audit.view"
  const val REGULATORY_VIEW = "payroll.regulatory.view"

  /** Explicitly forbidden by default for ALL Android UI-05 personas. */
  val forbiddenByDefault: Set<String> =
    setOf(
      "platform.super_admin",
      "tenant.manage",
      "subscription.manage",
      "employee.delete_hard",
      "payroll.delete_history",
      "bank.auto_transfer_live",
    )

  /** Maker role: prepares periods, components, profiles, runs calculations, submits for approval (NO approve/lock). */
  val defaultPayrollAdminPermissions: Set<String> =
    setOf(
      DASHBOARD_VIEW,
      PERIOD_VIEW,
      PERIOD_MANAGE,
      PROFILE_VIEW,
      PROFILE_MANAGE,
      SALARY_VIEW,
      TAX_VIEW,
      COMPONENT_VIEW,
      COMPONENT_MANAGE,
      CALCULATE,
      RUN_SUBMIT,
      PAYMENT_VIEW,
      PAYMENT_MANAGE,
      PAYSLIP_VIEW_OWN,
      PAYSLIP_VIEW_ALL,
      REIMBURSEMENT_VIEW,
      CORRECTION_SUBMIT,
      REPORT_VIEW,
      AUDIT_VIEW,
      REGULATORY_VIEW,
    )

  /** Checker / Finance role: reviews payroll cost totals, approves/rejects runs, confirms manual disbursements, accounting reports. */
  val defaultFinanceManagerPermissions: Set<String> =
    setOf(
      DASHBOARD_VIEW,
      PERIOD_VIEW,
      PERIOD_CLOSE,
      PROFILE_VIEW,
      SALARY_VIEW,
      BANK_VIEW_UNMASKED,
      TAX_VIEW,
      COMPONENT_VIEW,
      APPROVE,
      LOCK,
      PAYMENT_VIEW,
      PAYMENT_CONFIRM,
      PAYSLIP_VIEW_OWN,
      REIMBURSEMENT_VIEW,
      REIMBURSEMENT_APPROVE,
      CORRECTION_APPROVE,
      REPORT_VIEW,
      REPORT_EXPORT,
      ACCOUNTING_VIEW,
      AUDIT_VIEW,
      REGULATORY_VIEW,
    )

  /** Dedicated Approver persona: reviews variance/exceptions, approves/rejects, views audit trail (cannot edit/calculate). */
  val defaultPayrollApproverPermissions: Set<String> =
    setOf(
      DASHBOARD_VIEW,
      PERIOD_VIEW,
      SALARY_VIEW,
      COMPONENT_VIEW,
      APPROVE,
      LOCK,
      PAYMENT_VIEW,
      PAYSLIP_VIEW_OWN,
      CORRECTION_APPROVE,
      REPORT_VIEW,
      AUDIT_VIEW,
      REGULATORY_VIEW,
    )

  /** Employee baseline: strictly own payslip only. */
  val defaultEmployeePayslipPermissions: Set<String> = setOf(PAYSLIP_VIEW_OWN)
}

data class PayrollContext(
  val tenantId: String,
  val companyId: String,
  val companyName: String,
  val actorEmployeeId: String,
  val actorName: String,
  val activeRole: NexRole = NexRole.PAYROLL_ADMIN,
  val persona: PayrollPersona = PayrollPersona.PAYROLL_ADMIN,
  val scopedBranchIds: Set<String> = setOf("wp-jakarta-hq", "wp-bandung-hub"),
  val permissions: Set<String> = PayrollPermissions.defaultPayrollAdminPermissions,
  val isCompanyWideScope: Boolean = true,
  val timezoneLabel: String = "WIB",
) {
  fun hasPermission(permission: String): Boolean = permission in permissions

  fun isForbidden(permission: String): Boolean =
    permission in PayrollPermissions.forbiddenByDefault && permission !in permissions

  fun canAccessBranch(tenantId: String, branchId: String): Boolean {
    if (tenantId != this.tenantId) return false
    return isCompanyWideScope || branchId in scopedBranchIds
  }
}
