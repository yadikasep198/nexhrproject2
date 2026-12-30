package com.example.feature.payroll.core.data

import com.example.feature.payroll.core.domain.PayrollCalculationEngine

/**
 * Safe Supabase DTO contracts for UI-05.
 * Never expose raw bank account numbers, raw NPWP/NIK, or service_role keys in general list responses.
 */
data class PayrollProfileSummaryDto(
  val id: String,
  val tenant_id: String,
  val branch_id: String,
  val employee_id: String,
  val employee_code: String,
  val employee_name: String,
  val salary_grade: String,
  val ptkp_code: String,
  val bank_name: String,
  val masked_account_number: String,
  val masked_npwp: String,
  val bank_verified: Boolean,
  val tax_verified: Boolean,
  val bpjs_verified: Boolean,
) {
  fun exportedKeys(): Set<String> =
    setOf(
      "id",
      "tenant_id",
      "branch_id",
      "employee_id",
      "employee_code",
      "employee_name",
      "salary_grade",
      "ptkp_code",
      "bank_name",
      "masked_account_number",
      "masked_npwp",
      "bank_verified",
      "tax_verified",
      "bpjs_verified",
    )

  companion object {
    fun fromRaw(
      id: String,
      tenantId: String,
      branchId: String,
      employeeId: String,
      employeeCode: String,
      employeeName: String,
      salaryGrade: String,
      ptkpCode: String,
      bankName: String,
      rawAccount: String?,
      rawNpwp: String?,
      bankVerified: Boolean,
      taxVerified: Boolean,
      bpjsVerified: Boolean,
    ): PayrollProfileSummaryDto =
      PayrollProfileSummaryDto(
        id = id,
        tenant_id = tenantId,
        branch_id = branchId,
        employee_id = employeeId,
        employee_code = employeeCode,
        employee_name = employeeName,
        salary_grade = salaryGrade,
        ptkp_code = ptkpCode,
        bank_name = bankName,
        masked_account_number = PayrollCalculationEngine.maskBankAccount(rawAccount),
        masked_npwp = PayrollCalculationEngine.maskNpwp(rawNpwp),
        bank_verified = bankVerified,
        tax_verified = taxVerified,
        bpjs_verified = bpjsVerified,
      )
  }
}
