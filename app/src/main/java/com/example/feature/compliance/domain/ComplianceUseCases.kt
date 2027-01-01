package com.example.feature.compliance.domain

import com.example.feature.compliance.CapaStatus
import com.example.feature.compliance.ComplianceMetricsSummary
import com.example.feature.compliance.ComplianceObligationItem
import com.example.feature.compliance.ComplianceObligationStatus
import com.example.feature.compliance.ComplianceRecurrence
import com.example.feature.compliance.ComplianceTenantSettings
import java.time.LocalDate
import kotlin.math.roundToInt

/** Deterministic compliance score calculator matching server APPLICABLE_RATIO_V1 formula. */
class ComputeComplianceScoreUseCase {
  operator fun invoke(
    obligations: List<ComplianceObligationItem>,
    referenceDateIso: String = LocalDate.now().toString(),
  ): ComplianceMetricsSummary {
    val refDate = runCatching { LocalDate.parse(referenceDateIso) }.getOrNull() ?: LocalDate.now()
    val applicable = obligations.filter { it.status != ComplianceObligationStatus.NOT_APPLICABLE }
    val compliant = applicable.count { it.status == ComplianceObligationStatus.COMPLIANT }
    val nonCompliant = applicable.count { it.status == ComplianceObligationStatus.NON_COMPLIANT }
    val overdue = applicable.count {
      it.status == ComplianceObligationStatus.OVERDUE ||
        (it.status != ComplianceObligationStatus.COMPLIANT &&
          runCatching { LocalDate.parse(it.dueDate).isBefore(refDate) }.getOrDefault(false))
    }
    val upcoming = applicable.count {
      it.status != ComplianceObligationStatus.COMPLIANT &&
        runCatching {
          val d = LocalDate.parse(it.dueDate)
          !d.isBefore(refDate) && !d.isAfter(refDate.plusDays(30))
        }.getOrDefault(false)
    }
    val pct = if (applicable.isEmpty()) 0.0 else ((compliant * 1000.0 / applicable.size).roundToInt() / 10.0)
    return ComplianceMetricsSummary(
      complianceScorePct = pct,
      totalObligations = obligations.size,
      compliantCount = compliant,
      nonCompliantCount = nonCompliant,
      overdueCount = overdue,
      upcomingDeadlinesCount = upcoming,
    )
  }
}

/** Calculates next deadline for recurring compliance schedules. */
class ComputeNextRecurrenceDeadlineUseCase {
  operator fun invoke(currentDueDateIso: String, recurrence: ComplianceRecurrence): String? {
    val date = runCatching { LocalDate.parse(currentDueDateIso.trim()) }.getOrNull() ?: return null
    return when (recurrence) {
      ComplianceRecurrence.NONE -> null
      ComplianceRecurrence.MONTHLY -> date.plusMonths(1).toString()
      ComplianceRecurrence.QUARTERLY -> date.plusMonths(3).toString()
      ComplianceRecurrence.SEMI_ANNUAL -> date.plusMonths(6).toString()
      ComplianceRecurrence.ANNUAL -> date.plusYears(1).toString()
    }
  }
}

/** Validates private compliance evidence MIME allowlist, traversal safety, and 10 MB limit. */
class ValidateEvidenceUploadUseCase {
  private val allowedMimes = setOf(
    "application/pdf", "image/png", "image/jpeg", "image/webp",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "text/csv", "text/plain",
  )

  operator fun invoke(filename: String, mimeType: String, sizeBytes: Long, maxBytes: Long = 10_485_760L): Result<Unit> {
    val clean = filename.trim()
    if (clean.length < 3 || clean.contains("..")) {
      return Result.failure(IllegalArgumentException("Nama file bukti tidak valid."))
    }
    if (mimeType.trim().lowercase() !in allowedMimes) {
      return Result.failure(IllegalArgumentException("Tipe file '$mimeType' tidak diizinkan."))
    }
    val cap = maxBytes.coerceIn(1024L, 10_485_760L)
    if (sizeBytes <= 0L || sizeBytes > cap) {
      return Result.failure(IllegalArgumentException("Ukuran bukti harus antara 1 byte hingga 10 MB."))
    }
    return Result.success(Unit)
  }
}

/** Blocks self-verification of compliance obligation final outcome. */
class ValidateObligationTransitionUseCase {
  operator fun invoke(
    targetStatus: ComplianceObligationStatus,
    assignedEmployeeId: String?,
    actorEmployeeId: String?,
    canVerify: Boolean,
  ): Result<Unit> {
    val isFinal = targetStatus in setOf(ComplianceObligationStatus.COMPLIANT, ComplianceObligationStatus.NON_COMPLIANT)
    if (isFinal && !canVerify) {
      return Result.failure(IllegalStateException("Hanya Compliance Officer / HR Manager yang berhak memverifikasi status akhir."))
    }
    if (isFinal && !assignedEmployeeId.isNullOrBlank() && assignedEmployeeId == actorEmployeeId) {
      return Result.failure(IllegalStateException("Penanggung jawab tidak diizinkan memverifikasi kepatuhan kewajibannya sendiri."))
    }
    return Result.success(Unit)
  }
}

/** Validates CAPA state machine and blocks self-closure. */
class ValidateCapaTransitionUseCase {
  private val allowed = mapOf(
    CapaStatus.OPEN to setOf(CapaStatus.IN_PROGRESS, CapaStatus.PENDING_VERIFICATION),
    CapaStatus.IN_PROGRESS to setOf(CapaStatus.PENDING_VERIFICATION, CapaStatus.OPEN),
    CapaStatus.PENDING_VERIFICATION to setOf(CapaStatus.CLOSED, CapaStatus.IN_PROGRESS),
    CapaStatus.CLOSED to emptySet(),
  )

  operator fun invoke(
    current: CapaStatus,
    target: CapaStatus,
    assignedEmployeeId: String?,
    actorEmployeeId: String?,
    canClose: Boolean,
  ): Result<Unit> {
    if (target !in allowed[current].orEmpty()) {
      return Result.failure(IllegalStateException("Transisi CAPA '${current.label}' ke '${target.label}' tidak diizinkan."))
    }
    if (target == CapaStatus.CLOSED) {
      if (!canClose) {
        return Result.failure(IllegalStateException("Hanya Compliance Officer / HR Manager yang dapat menutup CAPA."))
      }
      if (!assignedEmployeeId.isNullOrBlank() && assignedEmployeeId == actorEmployeeId) {
        return Result.failure(IllegalStateException("Pelaksana CAPA tidak diperbolehkan menutup CAPA miliknya sendiri."))
      }
    }
    return Result.success(Unit)
  }
}

class ValidateComplianceSettingsUseCase {
  operator fun invoke(settings: ComplianceTenantSettings): Result<ComplianceTenantSettings> {
    if (settings.maxEvidenceSizeBytes !in 1024L..10_485_760L) {
      return Result.failure(IllegalArgumentException("Batas ukuran bukti harus antara 1 KB hingga 10 MB."))
    }
    if (settings.signedUrlTtlSeconds !in 30..120) {
      return Result.failure(IllegalArgumentException("TTL signed URL harus antara 30–120 detik."))
    }
    return Result.success(settings.copy(requireDualControlVerification = true))
  }
}

data class ComplianceUseCasesBundle(
  val computeScore: ComputeComplianceScoreUseCase = ComputeComplianceScoreUseCase(),
  val nextRecurrence: ComputeNextRecurrenceDeadlineUseCase = ComputeNextRecurrenceDeadlineUseCase(),
  val validateEvidence: ValidateEvidenceUploadUseCase = ValidateEvidenceUploadUseCase(),
  val validateObligationTransition: ValidateObligationTransitionUseCase = ValidateObligationTransitionUseCase(),
  val validateCapaTransition: ValidateCapaTransitionUseCase = ValidateCapaTransitionUseCase(),
  val validateSettings: ValidateComplianceSettingsUseCase = ValidateComplianceSettingsUseCase(),
)
