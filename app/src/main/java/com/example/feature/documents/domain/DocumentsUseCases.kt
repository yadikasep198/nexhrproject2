package com.example.feature.documents.domain

import com.example.feature.documents.ContractCategory
import com.example.feature.documents.ContractStatus
import com.example.feature.documents.DocumentTenantSettings
import com.example.feature.documents.EmploymentContractItem

/** Validates private document MIME type and 10 MB size cap. */
class ValidateDocumentUploadUseCase {
  private val allowedMimes = setOf(
    "application/pdf", "image/png", "image/jpeg", "image/webp",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "text/plain",
  )

  operator fun invoke(filename: String, mimeType: String, sizeBytes: Long, maxBytes: Long = 10_485_760L): Result<Unit> {
    val cleanName = filename.trim()
    if (cleanName.length < 3 || cleanName.contains("..")) {
      return Result.failure(IllegalArgumentException("Nama file dokumen tidak valid."))
    }
    if (mimeType.trim().lowercase() !in allowedMimes) {
      return Result.failure(IllegalArgumentException("Tipe file '$mimeType' tidak diizinkan."))
    }
    val cap = maxBytes.coerceIn(1024L, 10_485_760L)
    if (sizeBytes <= 0L || sizeBytes > cap) {
      return Result.failure(IllegalArgumentException("Ukuran file harus antara 1 byte hingga 10 MB."))
    }
    return Result.success(Unit)
  }
}

/** Blocks self-verification of employee documents. */
class ValidateDocumentVerificationUseCase {
  operator fun invoke(ownerEmployeeId: String?, actorEmployeeId: String?): Result<Unit> {
    if (!ownerEmployeeId.isNullOrBlank() && ownerEmployeeId == actorEmployeeId) {
      return Result.failure(IllegalStateException("Karyawan tidak diperbolehkan memverifikasi dokumen miliknya sendiri."))
    }
    return Result.success(Unit)
  }
}

/** Enforces valid contract status transitions and self-approval block. */
class ValidateContractTransitionUseCase {
  private val allowed: Map<ContractStatus, Set<ContractStatus>> = mapOf(
    ContractStatus.DRAFT to setOf(ContractStatus.PENDING_REVIEW, ContractStatus.PENDING_APPROVAL, ContractStatus.ARCHIVED),
    ContractStatus.PENDING_REVIEW to setOf(ContractStatus.PENDING_APPROVAL, ContractStatus.DRAFT, ContractStatus.ARCHIVED),
    ContractStatus.PENDING_APPROVAL to setOf(ContractStatus.APPROVED, ContractStatus.PENDING_SIGNATURE, ContractStatus.DRAFT),
    ContractStatus.APPROVED to setOf(ContractStatus.PENDING_SIGNATURE, ContractStatus.ACTIVE, ContractStatus.SUPERSEDED),
    ContractStatus.PENDING_SIGNATURE to setOf(ContractStatus.ACTIVE, ContractStatus.APPROVED, ContractStatus.DRAFT),
    ContractStatus.ACTIVE to setOf(ContractStatus.EXPIRING_SOON, ContractStatus.EXPIRED, ContractStatus.TERMINATED, ContractStatus.SUPERSEDED),
    ContractStatus.EXPIRING_SOON to setOf(ContractStatus.EXPIRED, ContractStatus.SUPERSEDED, ContractStatus.TERMINATED),
    ContractStatus.EXPIRED to setOf(ContractStatus.ARCHIVED, ContractStatus.SUPERSEDED),
    ContractStatus.TERMINATED to setOf(ContractStatus.ARCHIVED),
    ContractStatus.SUPERSEDED to setOf(ContractStatus.ARCHIVED),
    ContractStatus.ARCHIVED to emptySet(),
  )

  operator fun invoke(
    current: ContractStatus,
    target: ContractStatus,
    contractEmployeeId: String,
    actorEmployeeId: String?,
    isApprovalDecision: Boolean,
  ): Result<Unit> {
    if (isApprovalDecision && contractEmployeeId == actorEmployeeId) {
      return Result.failure(IllegalStateException("Karyawan tidak diperbolehkan menyetujui kontrak miliknya sendiri."))
    }
    if (target !in allowed[current].orEmpty()) {
      return Result.failure(IllegalStateException("Transisi status '${current.label}' ke '${target.label}' tidak diizinkan."))
    }
    return Result.success(Unit)
  }
}

/** Advisory PKWT / PKWTT checks citing configurable regulatory policy (never auto-renews/terminates/pays). */
class EvaluatePkwtAdvisoryUseCase {
  operator fun invoke(contract: EmploymentContractItem, settings: DocumentTenantSettings): List<String> {
    val warnings = mutableListOf<String>()
    if (contract.category == ContractCategory.PKWT) {
      if (contract.endDate.isNullOrBlank()) {
        warnings.add("PKWT wajib memiliki tanggal berakhir.")
      }
      if (!contract.probationEndDate.isNullOrBlank()) {
        warnings.add("Catatan regulasi: PKWT umumnya tidak memuat masa percobaan (perlu tinjauan HR/Hukum).")
      }
      val months = contract.durationMonths ?: 0
      if (months > settings.pkwtMaxMonthsAdvisory) {
        warnings.add("Durasi PKWT ($months bln) melebihi ambang advisory (${settings.pkwtMaxMonthsAdvisory} bln) — tinjau PP 35/2021.")
      }
      if (contract.compensationReviewRequired) {
        warnings.add("Tinjauan kompensasi akhir PKWT diperlukan secara administratif (tidak diproses payroll otomatis).")
      }
    } else if (contract.category == ContractCategory.PKWTT && !contract.endDate.isNullOrBlank()) {
      warnings.add("PKWTT tidak boleh memiliki tanggal berakhir tetap.")
    }
    return warnings
  }
}

/** Blocks deletion while document is under Legal Hold (UU No. 27/2022 PDP). */
class ValidateRetentionActionUseCase {
  operator fun invoke(actionType: String, legalHold: Boolean): Result<Unit> {
    if (legalHold && actionType.equals("SOFT_DELETED", ignoreCase = true)) {
      return Result.failure(IllegalStateException("Penghapusan diblokir karena dokumen sedang dalam status Legal Hold."))
    }
    return Result.success(Unit)
  }
}

class ValidateDocumentSettingsUseCase {
  operator fun invoke(settings: DocumentTenantSettings): Result<DocumentTenantSettings> {
    if (settings.maxFileSizeBytes !in 1024L..10_485_760L) {
      return Result.failure(IllegalArgumentException("Batas ukuran file harus antara 1 KB hingga 10 MB."))
    }
    if (settings.signedUrlTtlSeconds !in 30..120) {
      return Result.failure(IllegalArgumentException("TTL signed URL harus antara 30–120 detik."))
    }
    if (settings.pkwtMaxMonthsAdvisory !in 1..120) {
      return Result.failure(IllegalArgumentException("Ambang durasi advisory PKWT harus antara 1–120 bulan."))
    }
    return Result.success(
      settings.copy(
        autoRenewalBlocked = true,
        autoTerminationBlocked = true,
        autoPayrollCompBlocked = true,
      ),
    )
  }
}

data class DocumentsUseCasesBundle(
  val validateUpload: ValidateDocumentUploadUseCase = ValidateDocumentUploadUseCase(),
  val validateVerification: ValidateDocumentVerificationUseCase = ValidateDocumentVerificationUseCase(),
  val validateContractTransition: ValidateContractTransitionUseCase = ValidateContractTransitionUseCase(),
  val evaluatePkwtAdvisory: EvaluatePkwtAdvisoryUseCase = EvaluatePkwtAdvisoryUseCase(),
  val validateRetention: ValidateRetentionActionUseCase = ValidateRetentionActionUseCase(),
  val validateSettings: ValidateDocumentSettingsUseCase = ValidateDocumentSettingsUseCase(),
)
