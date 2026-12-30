package com.example.feature.hr.core.data

import com.example.feature.hr.core.domain.ContractStatus
import com.example.feature.hr.core.domain.HrDomainRules
import com.example.feature.hr.core.domain.HrEmployeeSummary

/**
 * Safe Supabase DTO contract for UI-04 Employee Master Data.
 * Masks NIK & NPWP during domain conversion; never exposes salary, payslip, or bank account.
 */
data class HrEmployeeSummaryDto(
  val id: String,
  val tenant_id: String,
  val branch_id: String,
  val department_id: String,
  val full_name: String,
  val initials: String,
  val employee_code: String,
  val job_title: String,
  val department_name: String,
  val branch_name: String,
  val manager_name: String,
  val employment_status: String,
  val employment_type: String,
  val contract_status: String,
  val join_date_iso: String,
  val work_email: String,
  val work_phone: String,
  val probation_end_iso: String? = null,
  val masked_nik: String? = null,
  val masked_npwp: String? = null,
) {
  fun exportedKeys(): Set<String> =
    setOf(
      "id",
      "tenant_id",
      "branch_id",
      "department_id",
      "full_name",
      "initials",
      "employee_code",
      "job_title",
      "department_name",
      "branch_name",
      "manager_name",
      "employment_status",
      "employment_type",
      "contract_status",
      "join_date_iso",
      "work_email",
      "work_phone",
      "probation_end_iso",
      "masked_nik",
      "masked_npwp",
    )
}

fun HrEmployeeSummaryDto.toDomain(includeMaskedSensitive: Boolean): HrEmployeeSummary =
  HrEmployeeSummary(
    id = id,
    tenantId = tenant_id,
    branchId = branch_id,
    departmentId = department_id,
    fullName = full_name,
    initials = initials,
    employeeCode = employee_code,
    jobTitle = job_title,
    departmentName = department_name,
    branchName = branch_name,
    managerName = manager_name,
    employmentStatus = employment_status,
    employmentType = employment_type,
    contractStatus = runCatching { ContractStatus.valueOf(contract_status.uppercase()) }.getOrDefault(ContractStatus.ACTIVE),
    joinDateIso = join_date_iso,
    workEmail = work_email,
    workPhone = work_phone,
    probationEndIso = probation_end_iso,
    maskedNik = if (includeMaskedSensitive) HrDomainRules.maskNik(masked_nik) else null,
    maskedNpwp = if (includeMaskedSensitive) HrDomainRules.maskNpwp(masked_npwp) else null,
  )
