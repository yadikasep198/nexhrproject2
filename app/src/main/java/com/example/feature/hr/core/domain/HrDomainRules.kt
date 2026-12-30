package com.example.feature.hr.core.domain

import com.example.feature.supervisor.core.domain.ApprovalActionType

/**
 * Pure Kotlin HR domain rules, Indonesian PDP data masking, status transition guards,
 * file validation, onboarding/offboarding guards, and case-level security checks.
 */
object HrDomainRules {

  val ALLOWED_DOCUMENT_EXTENSIONS: Set<String> = setOf("pdf", "jpg", "jpeg", "png")
  const val MAX_DOCUMENT_BYTES: Long = 5L * 1024L * 1024L // 5 MB

  /** UU PDP data minimization masking helpers. */
  fun maskNik(rawNik: String?): String? {
    if (rawNik.isNullOrBlank()) return null
    val digits = rawNik.filter { it.isDigit() }
    return if (digits.length < 8) "****" else "${digits.take(4)}********${digits.takeLast(4)}"
  }

  fun maskNpwp(rawNpwp: String?): String? {
    if (rawNpwp.isNullOrBlank()) return null
    val digits = rawNpwp.filter { it.isDigit() }
    return if (digits.length < 6) "***" else "${digits.take(2)}.***.***.*-${digits.takeLast(3)}"
  }

  fun maskBankAccount(rawAccount: String?): String? {
    if (rawAccount.isNullOrBlank()) return null
    val digits = rawAccount.filter { it.isDigit() }
    return if (digits.length < 4) "****" else "******${digits.takeLast(4)}"
  }

  /** Strict scope check combining tenant, branch, and department. */
  fun isWithinHrScope(
    tenantId: String,
    branchId: String,
    departmentId: String,
    context: HrContext,
  ): Boolean {
    if (tenantId != context.tenantId) return false
    if (context.isCompanyWideScope) return true
    return branchId in context.scopedBranchIds && departmentId in context.scopedDepartmentIds
  }

  /** Employee creation validation. */
  fun validateNewEmployee(
    fullName: String,
    employeeCode: String,
    jobTitle: String,
    workEmail: String,
    context: HrContext,
  ): String? {
    if (!context.hasPermission(HrPermissions.EMPLOYEE_CREATE)) {
      return "Akses ditolak: izin hr.employee.create diperlukan."
    }
    if (fullName.trim().length < 3) return "Nama lengkap minimal 3 karakter."
    if (employeeCode.trim().length < 4) return "Employee ID minimal 4 karakter."
    if (jobTitle.trim().length < 2) return "Jabatan wajib diisi."
    if (!workEmail.contains("@") || !workEmail.contains(".")) return "Format email kerja tidak valid."
    return null
  }

  /** Valid contract status transitions — NO automatic renewal or skipping approval. */
  private val allowedContractTransitions: Map<ContractStatus, Set<ContractStatus>> =
    mapOf(
      ContractStatus.DRAFT to setOf(ContractStatus.PENDING_APPROVAL, ContractStatus.ARCHIVED),
      ContractStatus.PENDING_APPROVAL to setOf(ContractStatus.APPROVED, ContractStatus.DRAFT),
      ContractStatus.APPROVED to setOf(ContractStatus.ACTIVE, ContractStatus.ARCHIVED),
      ContractStatus.ACTIVE to setOf(ContractStatus.EXPIRING_SOON, ContractStatus.TERMINATED, ContractStatus.ARCHIVED),
      ContractStatus.EXPIRING_SOON to setOf(ContractStatus.EXPIRED, ContractStatus.TERMINATED, ContractStatus.ARCHIVED),
      ContractStatus.EXPIRED to setOf(ContractStatus.ARCHIVED),
      ContractStatus.TERMINATED to setOf(ContractStatus.ARCHIVED),
      ContractStatus.ARCHIVED to emptySet(),
    )

  fun validateContractTransition(
    current: ContractStatus,
    next: ContractStatus,
    context: HrContext,
  ): String? {
    val requiresApprovalPerm = next == ContractStatus.APPROVED || next == ContractStatus.ACTIVE || next == ContractStatus.TERMINATED
    if (requiresApprovalPerm && !context.hasPermission(HrPermissions.CONTRACT_APPROVE)) {
      return "Akses ditolak: perubahan ke ${next.label} memerlukan izin hr.contract.approve."
    }
    if (!requiresApprovalPerm && !context.hasPermission(HrPermissions.CONTRACT_UPDATE)) {
      return "Akses ditolak: izin hr.contract.update diperlukan."
    }
    val allowed = allowedContractTransitions[current].orEmpty()
    if (next !in allowed) {
      return "Transisi status kontrak tidak valid: ${current.label} → ${next.label}."
    }
    return null
  }

  /** Document upload validation ensuring private storage and safe types/sizes. */
  fun validateDocumentUpload(
    fileName: String,
    fileSizeBytes: Long,
    bucketPath: String,
    context: HrContext,
  ): String? {
    if (!context.hasPermission(HrPermissions.DOCUMENT_UPLOAD)) {
      return "Akses ditolak: izin hr.document.upload diperlukan."
    }
    val ext = fileName.substringAfterLast(".", "").lowercase()
    if (ext !in ALLOWED_DOCUMENT_EXTENSIONS) {
      return "Format file .$ext tidak didukung (hanya PDF, JPG, PNG)."
    }
    if (fileSizeBytes <= 0 || fileSizeBytes > MAX_DOCUMENT_BYTES) {
      return "Ukuran file harus antara 1 byte hingga 5 MB."
    }
    if (bucketPath.startsWith("http://") || bucketPath.startsWith("https://") || bucketPath.contains("/public/")) {
      return "Dokumen pribadi wajib disimpan pada private Supabase Storage bucket (bukan public URL)."
    }
    return null
  }

  /** Onboarding completion guard: cannot complete while any mandatory task is open. */
  fun canCompleteOnboarding(process: OnboardingProcess): Boolean = process.mandatoryCompleted

  /** Offboarding transition guard: never hard-deletes employee record. */
  private val allowedOffboardingTransitions: Map<OffboardingStatus, Set<OffboardingStatus>> =
    mapOf(
      OffboardingStatus.REQUESTED to setOf(OffboardingStatus.PENDING_APPROVAL, OffboardingStatus.CANCELLED),
      OffboardingStatus.PENDING_APPROVAL to setOf(OffboardingStatus.APPROVED, OffboardingStatus.REJECTED),
      OffboardingStatus.APPROVED to setOf(OffboardingStatus.IN_PROGRESS, OffboardingStatus.CANCELLED),
      OffboardingStatus.IN_PROGRESS to setOf(OffboardingStatus.WAITING_FOR_CLEARANCE, OffboardingStatus.COMPLETED),
      OffboardingStatus.WAITING_FOR_CLEARANCE to setOf(OffboardingStatus.COMPLETED),
      OffboardingStatus.COMPLETED to emptySet(),
      OffboardingStatus.REJECTED to emptySet(),
      OffboardingStatus.CANCELLED to emptySet(),
    )

  fun validateOffboardingTransition(
    current: OffboardingStatus,
    next: OffboardingStatus,
    allClearanceTasksDone: Boolean,
  ): String? {
    if (next !in allowedOffboardingTransitions[current].orEmpty()) {
      return "Transisi offboarding tidak valid: ${current.label} → ${next.label}."
    }
    if (next == OffboardingStatus.COMPLETED && !allClearanceTasksDone) {
      return "Offboarding belum dapat diselesaikan: checklist clearance belum lengkap."
    }
    return null
  }

  /** Shared HR process approval eligibility (anti self-approval & duplicate prevention). */
  fun validateHrProcessAction(
    request: HrProcessRequest,
    action: ApprovalActionType,
    context: HrContext,
    alreadyProcessedIds: Set<String> = emptySet(),
  ): String? {
    if (!isWithinHrScope(request.tenantId, request.branchId, request.departmentId, context)) {
      return "Akses ditolak: permintaan di luar cakupan tenant/cabang/departemen."
    }
    if (!context.hasPermission(HrPermissions.PROCESS_APPROVE)) {
      return "Akses ditolak: izin hr.process.approve diperlukan."
    }
    if (request.requesterEmployeeId == context.actorEmployeeId) {
      return "Self-approval dilarang: pengaju tidak dapat memproses permintaannya sendiri."
    }
    if (!request.isActionable || request.id in alreadyProcessedIds) {
      return "Permintaan sudah diproses sebelumnya (tindakan duplikat dicegah)."
    }
    return null
  }

  /** Restricted HR Case access — NOT visible to all HR users automatically! */
  fun canAccessHrCase(hrCase: HrCase, context: HrContext): Boolean {
    if (hrCase.tenantId != context.tenantId) return false
    if (context.hasPermission(HrPermissions.CASE_VIEW_ALL)) return true
    return context.hasPermission(HrPermissions.CASE_VIEW_ASSIGNED) &&
      hrCase.assignedOfficerEmployeeId == context.actorEmployeeId
  }

  /** Document completeness metric returning null ("Not Available") when totalRequired <= 0. */
  fun calculateDocumentCompletenessPercent(verifiedCount: Int, totalRequired: Int): Int? {
    if (totalRequired <= 0 || verifiedCount < 0) return null
    return ((verifiedCount.coerceAtMost(totalRequired) * 100) / totalRequired)
  }

  val forbiddenUnmaskedFields: Set<String> =
    setOf("salary", "base_salary", "payslip", "raw_nik", "nik_ktp", "raw_npwp", "bank_account", "bank_account_number", "tax_secret")
}
