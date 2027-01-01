package com.example.feature.relations.domain

import com.example.feature.relations.ErAnalyticsSummary
import com.example.feature.relations.ErCaseStatus
import com.example.feature.relations.ErPrivacyMode
import com.example.feature.relations.ErTenantSettings

/**
 * Validates reporting privacy mode against tenant settings.
 * Default policy: CONFIDENTIAL and IDENTIFIED enabled, ANONYMOUS disabled.
 */
class ValidateErPrivacyModeUseCase {
  operator fun invoke(mode: ErPrivacyMode, settings: ErTenantSettings): Result<Unit> = when (mode) {
    ErPrivacyMode.IDENTIFIED -> if (settings.allowIdentifiedReporting) Result.success(Unit)
      else Result.failure(IllegalStateException("Mode laporan teridentifikasi sedang dinonaktifkan."))
    ErPrivacyMode.CONFIDENTIAL -> if (settings.allowConfidentialReporting) Result.success(Unit)
      else Result.failure(IllegalStateException("Mode laporan rahasia sedang dinonaktifkan."))
    ErPrivacyMode.ANONYMOUS -> if (settings.allowAnonymousReporting) Result.success(Unit)
      else Result.failure(IllegalStateException("Mode laporan anonim dinonaktifkan oleh kebijakan tenant. Gunakan mode Rahasia atau Teridentifikasi."))
  }
}

/**
 * Validates allowed case status transitions to prevent invalid state jumps.
 */
class ValidateErCaseTransitionUseCase {
  private val allowed: Map<ErCaseStatus, Set<ErCaseStatus>> = mapOf(
    ErCaseStatus.DRAFT to setOf(ErCaseStatus.SUBMITTED, ErCaseStatus.WITHDRAWN),
    ErCaseStatus.SUBMITTED to setOf(ErCaseStatus.RECEIVED, ErCaseStatus.UNDER_REVIEW, ErCaseStatus.REJECTED, ErCaseStatus.WITHDRAWN),
    ErCaseStatus.RECEIVED to setOf(ErCaseStatus.UNDER_REVIEW, ErCaseStatus.INVESTIGATION, ErCaseStatus.MEDIATION, ErCaseStatus.REJECTED, ErCaseStatus.WITHDRAWN),
    ErCaseStatus.UNDER_REVIEW to setOf(ErCaseStatus.INVESTIGATION, ErCaseStatus.MEDIATION, ErCaseStatus.AWAITING_DECISION, ErCaseStatus.RESOLVED, ErCaseStatus.REJECTED),
    ErCaseStatus.INVESTIGATION to setOf(ErCaseStatus.MEDIATION, ErCaseStatus.AWAITING_DECISION, ErCaseStatus.UNDER_REVIEW, ErCaseStatus.RESOLVED),
    ErCaseStatus.MEDIATION to setOf(ErCaseStatus.INVESTIGATION, ErCaseStatus.AWAITING_DECISION, ErCaseStatus.RESOLVED, ErCaseStatus.UNDER_REVIEW),
    ErCaseStatus.AWAITING_DECISION to setOf(ErCaseStatus.RESOLVED, ErCaseStatus.CLOSED, ErCaseStatus.INVESTIGATION),
    ErCaseStatus.RESOLVED to setOf(ErCaseStatus.CLOSED, ErCaseStatus.UNDER_REVIEW),
    ErCaseStatus.CLOSED to setOf(ErCaseStatus.UNDER_REVIEW),
    ErCaseStatus.REJECTED to setOf(ErCaseStatus.UNDER_REVIEW),
    ErCaseStatus.WITHDRAWN to emptySet(),
  )

  operator fun invoke(current: ErCaseStatus, target: ErCaseStatus): Result<Unit> =
    if (target in allowed[current].orEmpty()) Result.success(Unit)
    else Result.failure(IllegalStateException("Transisi status '${current.label}' ke '${target.label}' tidak diizinkan."))
}

/**
 * Validates private evidence MIME type and file size (<= 10 MB).
 */
class ValidateErEvidenceUploadUseCase {
  private val allowedMimes = setOf(
    "application/pdf", "image/png", "image/jpeg", "image/webp",
    "text/plain", "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "audio/mpeg", "audio/mp4", "audio/wav",
  )

  operator fun invoke(filename: String, mimeType: String, sizeBytes: Long): Result<Unit> {
    if (filename.trim().length < 3) return Result.failure(IllegalArgumentException("Nama file bukti tidak valid."))
    if (mimeType.trim().lowercase() !in allowedMimes) {
      return Result.failure(IllegalArgumentException("Tipe file '$mimeType' tidak diizinkan untuk bukti kasus."))
    }
    if (sizeBytes <= 0L || sizeBytes > 10_485_760L) {
      return Result.failure(IllegalArgumentException("Ukuran file bukti harus antara 1 byte hingga 10 MB."))
    }
    return Result.success(Unit)
  }
}

/**
 * Enforces k-anonymity minimum aggregation threshold (default 5 cases, min 3, max 50).
 */
class ApplyErKAnonymityUseCase {
  operator fun invoke(raw: ErAnalyticsSummary, threshold: Int = raw.minAggregationThreshold): ErAnalyticsSummary {
    val safeThreshold = threshold.coerceIn(3, 50)
    if (raw.totalCases !in 1 until safeThreshold) {
      return raw.copy(minAggregationThreshold = safeThreshold, suppressed = false)
    }
    return raw.copy(
      totalCases = 0,
      openCases = 0,
      closedCases = 0,
      overdueCases = 0,
      minAggregationThreshold = safeThreshold,
      suppressed = true,
      bySeverity = emptyMap(),
      byCategory = emptyMap(),
      privacyNotice = "Analitik kelompok disembunyikan karena jumlah kasus (${raw.totalCases}) di bawah ambang minimal ($safeThreshold).",
    )
  }
}

class ValidateErSettingsUseCase {
  operator fun invoke(settings: ErTenantSettings): Result<ErTenantSettings> {
    if (settings.minAggregationThreshold !in 3..50) {
      return Result.failure(IllegalArgumentException("Ambang k-anonymity harus antara 3 hingga 50 kasus."))
    }
    if (settings.signedUrlTtlSeconds !in 30..120) {
      return Result.failure(IllegalArgumentException("Masa berlaku signed URL bukti harus antara 30–120 detik."))
    }
    if (settings.defaultSlaDays !in 1..180) {
      return Result.failure(IllegalArgumentException("SLA kasus harus antara 1–180 hari."))
    }
    return Result.success(settings.copy(autoDisciplinaryBlocked = true))
  }
}

data class RelationsUseCasesBundle(
  val validatePrivacyMode: ValidateErPrivacyModeUseCase = ValidateErPrivacyModeUseCase(),
  val validateTransition: ValidateErCaseTransitionUseCase = ValidateErCaseTransitionUseCase(),
  val validateEvidence: ValidateErEvidenceUploadUseCase = ValidateErEvidenceUploadUseCase(),
  val applyKAnonymity: ApplyErKAnonymityUseCase = ApplyErKAnonymityUseCase(),
  val validateSettings: ValidateErSettingsUseCase = ValidateErSettingsUseCase(),
)
