package com.example.feature.engagement.domain

import com.example.feature.engagement.EngagementAnalyticsSummary
import com.example.feature.engagement.EngagementTenantSettings
import com.example.feature.engagement.SurveyLifecycleStatus
import com.example.feature.engagement.SurveyPrivacyMode
import kotlin.math.roundToInt

data class EnpsComputationResult(
  val validCount: Int,
  val promoters: Int,
  val passives: Int,
  val detractors: Int,
  val enpsScore: Int?,
  val promoterPct: Double?,
  val passivePct: Double?,
  val detractorPct: Double?,
)

/**
 * Standard eNPS computation strictly separating valid 0–10 answers from missing/blank responses.
 * Formula: round(((promoters - detractors) / valid_count) * 100)
 * - 0–6: Detractor
 * - 7–8: Passive
 * - 9–10: Promoter
 * Missing/null/out-of-range answers are ignored and never treated as detractors.
 */
class ComputeStandardEnpsUseCase {
  operator fun invoke(scores: List<Int?>): EnpsComputationResult {
    val valid = scores.filterNotNull().filter { it in 0..10 }
    if (valid.isEmpty()) {
      return EnpsComputationResult(0, 0, 0, 0, null, null, null, null)
    }
    val promoters = valid.count { it in 9..10 }
    val passives = valid.count { it in 7..8 }
    val detractors = valid.count { it in 0..6 }
    val n = valid.size.toDouble()
    val enps = (((promoters - detractors) / n) * 100.0).roundToInt()
    return EnpsComputationResult(
      validCount = valid.size,
      promoters = promoters,
      passives = passives,
      detractors = detractors,
      enpsScore = enps,
      promoterPct = ((promoters / n) * 10000.0).roundToInt() / 100.0,
      passivePct = ((passives / n) * 10000.0).roundToInt() / 100.0,
      detractorPct = ((detractors / n) * 10000.0).roundToInt() / 100.0,
    )
  }
}

/**
 * Computes weighted engagement index on a 0–100 scale across active dimensions.
 */
class ComputeWeightedEngagementUseCase {
  operator fun invoke(dimensionScoresAndWeights: List<Pair<Double, Double>>): Double? {
    val valid = dimensionScoresAndWeights.filter { (score, weight) ->
      score.isFinite() && score in 0.0..100.0 && weight.isFinite() && weight > 0.0
    }
    if (valid.isEmpty()) return null
    val totalWeight = valid.sumOf { it.second }
    if (totalWeight <= 0.0) return null
    val weighted = valid.sumOf { it.first * it.second } / totalWeight
    return (weighted * 100.0).roundToInt() / 100.0
  }
}

/**
 * Enforces tenant k-anonymity aggregation threshold (default 5, minimum 3) before returning group metrics.
 */
class ApplyKAnonymitySuppressionUseCase {
  operator fun invoke(
    raw: EngagementAnalyticsSummary,
    threshold: Int = raw.minAggregationThreshold.coerceIn(3, 50),
  ): EngagementAnalyticsSummary {
    val safeThreshold = threshold.coerceIn(3, 50)
    val shouldSuppress = raw.respondentCount in 1 until safeThreshold
    if (!shouldSuppress) return raw.copy(minAggregationThreshold = safeThreshold, suppressed = false)
    return raw.copy(
      minAggregationThreshold = safeThreshold,
      suppressed = true,
      engagementScore = null,
      satisfactionAvg = null,
      enpsScore = null,
      enpsRespondentCount = 0,
      promoterPct = null,
      passivePct = null,
      detractorPct = null,
      privacyNotice = "Hasil kelompok disembunyikan karena jumlah responden (${raw.respondentCount}) di bawah ambang privasi minimal ($safeThreshold).",
    )
  }
}

/**
 * Validates allowed survey lifecycle transitions to prevent invalid state jumps.
 */
class ValidateSurveyTransitionUseCase {
  operator fun invoke(current: SurveyLifecycleStatus, targetOperation: String): Result<Unit> {
    val op = targetOperation.trim().uppercase()
    val allowed = when (op) {
      "SCHEDULE" -> current == SurveyLifecycleStatus.DRAFT
      "PUBLISH", "ACTIVATE" -> current in setOf(SurveyLifecycleStatus.DRAFT, SurveyLifecycleStatus.SCHEDULED, SurveyLifecycleStatus.PAUSED)
      "PAUSE" -> current == SurveyLifecycleStatus.ACTIVE
      "CLOSE" -> current in setOf(SurveyLifecycleStatus.ACTIVE, SurveyLifecycleStatus.PAUSED)
      "ARCHIVE" -> current in setOf(SurveyLifecycleStatus.CLOSED, SurveyLifecycleStatus.DRAFT)
      "CLONE", "GENERATE_PULSE_CYCLE" -> true
      else -> false
    }
    return if (allowed) {
      Result.success(Unit)
    } else {
      Result.failure(IllegalStateException("Transisi status '$op' tidak valid dari status '${current.label}'."))
    }
  }
}

class ValidateEngagementSettingsUseCase {
  operator fun invoke(settings: EngagementTenantSettings): Result<EngagementTenantSettings> {
    if (settings.minAggregationThreshold !in 3..50) {
      return Result.failure(IllegalArgumentException("Ambang privasi anonim harus antara 3 hingga 50 responden."))
    }
    if (settings.engagementRiskThreshold !in 0.0..100.0) {
      return Result.failure(IllegalArgumentException("Ambang risiko engagement harus antara 0–100."))
    }
    if (settings.enpsRiskThreshold !in -100..100) {
      return Result.failure(IllegalArgumentException("Ambang risiko eNPS harus antara -100 hingga 100."))
    }
    if (settings.participationRiskThreshold !in 0.0..100.0) {
      return Result.failure(IllegalArgumentException("Ambang risiko partisipasi harus antara 0–100."))
    }
    return Result.success(settings.copy(noAutoDisciplinaryAction = true))
  }
}

class ValidateFeedbackSubmissionUseCase {
  operator fun invoke(
    title: String,
    content: String,
    privacyMode: SurveyPrivacyMode,
    settings: EngagementTenantSettings,
  ): Result<Unit> {
    if (title.trim().length < 3) {
      return Result.failure(IllegalArgumentException("Judul umpan balik minimal 3 karakter."))
    }
    if (content.trim().length < 10) {
      return Result.failure(IllegalArgumentException("Isi umpan balik minimal 10 karakter."))
    }
    if (privacyMode == SurveyPrivacyMode.CONFIDENTIAL && !settings.allowConfidentialFeedback) {
      return Result.failure(IllegalStateException("Mode umpan balik rahasia sedang dinonaktifkan oleh perusahaan."))
    }
    if (privacyMode == SurveyPrivacyMode.ANONYMOUS && !settings.allowAnonymousFeedback) {
      return Result.failure(IllegalStateException("Mode umpan balik anonim sedang dinonaktifkan oleh perusahaan."))
    }
    return Result.success(Unit)
  }
}

class ValidateRecognitionUseCase {
  operator fun invoke(
    giverEmployeeId: String?,
    recipientEmployeeId: String,
    message: String,
  ): Result<Unit> {
    if (recipientEmployeeId.isBlank()) {
      return Result.failure(IllegalArgumentException("Pilih penerima apresiasi terlebih dahulu."))
    }
    if (!giverEmployeeId.isNullOrBlank() && giverEmployeeId == recipientEmployeeId) {
      return Result.failure(IllegalArgumentException("Karyawan tidak dapat mengirim apresiasi kepada diri sendiri."))
    }
    if (message.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Pesan apresiasi minimal 5 karakter."))
    }
    return Result.success(Unit)
  }
}

data class EngagementUseCasesBundle(
  val computeEnps: ComputeStandardEnpsUseCase = ComputeStandardEnpsUseCase(),
  val computeWeightedEngagement: ComputeWeightedEngagementUseCase = ComputeWeightedEngagementUseCase(),
  val applyKAnonymity: ApplyKAnonymitySuppressionUseCase = ApplyKAnonymitySuppressionUseCase(),
  val validateTransition: ValidateSurveyTransitionUseCase = ValidateSurveyTransitionUseCase(),
  val validateSettings: ValidateEngagementSettingsUseCase = ValidateEngagementSettingsUseCase(),
  val validateFeedback: ValidateFeedbackSubmissionUseCase = ValidateFeedbackSubmissionUseCase(),
  val validateRecognition: ValidateRecognitionUseCase = ValidateRecognitionUseCase(),
)
