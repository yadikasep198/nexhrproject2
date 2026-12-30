package com.example.feature.profile.data

import com.example.feature.profile.domain.BenefitCategory
import com.example.feature.profile.domain.DocumentCategory
import com.example.feature.profile.domain.DocumentStatus
import com.example.feature.profile.domain.EmployeeBenefit
import com.example.feature.profile.domain.EmployeeDirectoryItem
import com.example.feature.profile.domain.EmployeeDocument
import com.example.feature.profile.domain.ProfileSecurityRules

/**
 * Restricted Supabase view DTO (`employee_directory_public_view`).
 * Contains ONLY approved public directory columns — NEVER salary, NIK KTP,
 * private address, bank account, personal documents, or health records.
 */
data class EmployeeDirectoryPublicDto(
  val id: String,
  val tenant_id: String,
  val full_name: String,
  val initials: String,
  val position_name: String,
  val department_id: String,
  val department_name: String,
  val branch_id: String,
  val branch_name: String,
  val work_email: String,
  val work_phone_ext: String,
  val is_active: Boolean = true,
) {
  fun exportedFieldKeys(): Set<String> =
    setOf(
      "id",
      "tenant_id",
      "full_name",
      "initials",
      "position_name",
      "department_id",
      "department_name",
      "branch_id",
      "branch_name",
      "work_email",
      "work_phone_ext",
      "is_active",
    )
}

fun EmployeeDirectoryPublicDto.toDomain(): EmployeeDirectoryItem =
  EmployeeDirectoryItem(
    id = id,
    tenantId = tenant_id,
    fullName = full_name,
    initials = initials,
    position = position_name,
    departmentId = department_id,
    departmentName = department_name,
    branchId = branch_id,
    branchName = branch_name,
    workEmail = work_email,
    workPhoneExt = work_phone_ext,
    isActive = is_active,
  )

data class EmployeeDocumentDto(
  val id: String,
  val tenant_id: String,
  val owner_employee_id: String?,
  val title: String,
  val category: String,
  val issued_date_label: String,
  val expiry_date_label: String?,
  val status: String,
  val file_size_label: String,
  val storage_bucket: String,
  val storage_path: String,
  val is_private: Boolean,
  val reminder_note: String? = null,
)

fun EmployeeDocumentDto.toDomain(): EmployeeDocument =
  EmployeeDocument(
    id = id,
    tenantId = tenant_id,
    ownerEmployeeId = owner_employee_id,
    title = title,
    category = runCatching { DocumentCategory.valueOf(category.uppercase()) }.getOrDefault(DocumentCategory.HR_LETTER),
    issuedDateLabel = issued_date_label,
    expiryDateLabel = expiry_date_label,
    status = runCatching { DocumentStatus.valueOf(status.uppercase()) }.getOrDefault(DocumentStatus.ACTIVE),
    fileSizeLabel = file_size_label,
    storageBucket = storage_bucket,
    storagePath = storage_path,
    isPrivate = is_private,
    reminderNote = reminder_note,
  )

data class EmployeeBenefitDto(
  val id: String,
  val tenant_id: String,
  val employee_id: String,
  val title: String,
  val category: String,
  val provider_name: String,
  val status_label: String,
  val coverage_label: String,
  val membership_number_raw: String?,
  val remaining_balance_label: String?,
  val notes: String,
)

fun EmployeeBenefitDto.toDomain(): EmployeeBenefit =
  EmployeeBenefit(
    id = id,
    tenantId = tenant_id,
    employeeId = employee_id,
    title = title,
    category = runCatching { BenefitCategory.valueOf(category.uppercase()) }.getOrDefault(BenefitCategory.ALLOWANCE),
    providerName = provider_name,
    statusLabel = status_label,
    coverageLabel = coverage_label,
    maskedMembershipNumber = membership_number_raw?.let { ProfileSecurityRules.maskSensitiveIdentifier(it) },
    remainingBalanceLabel = remaining_balance_label,
    notes = notes,
    isLiveProviderSynced = false,
  )
