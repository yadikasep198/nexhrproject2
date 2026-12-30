package com.example.feature.regulatory.core.domain

/**
 * Pure domain validation & evaluation rules for NexHR Phase 09A — Regulatory Intelligence.
 */
object RegulatoryDomainRules {

  /**
   * Evaluates which historical version of a regulation was effective on [asOfDateIso] (YYYY-MM-DD).
   * Preserves full history and prevents presenting revoked/replaced versions as currently active.
   */
  fun evaluateEffectiveVersion(
    versions: List<RegulatoryVersionRecord>,
    asOfDateIso: String,
  ): RegulatoryVersionRecord? =
    versions
      .filter { v ->
        v.effectiveDateIso <= asOfDateIso &&
          (v.expirationOrReplacementDateIso == null || asOfDateIso < v.expirationOrReplacementDateIso)
      }
      .maxByOrNull { it.effectiveDateIso }

  fun isSourceUrlValidOrEmpty(url: String?): Boolean {
    if (url.isNullOrBlank()) return true
    val trimmed = url.trim()
    return trimmed.startsWith("https://") && !trimmed.contains(" ") && trimmed.length <= 500
  }

  fun validateNewSource(
    regulationNumber: String,
    title: String,
    institution: String,
    effectiveDateIso: String,
    officialSourceUrl: String?,
  ): Result<Unit> {
    if (regulationNumber.trim().length < 3) {
      return Result.failure(IllegalArgumentException("Nomor regulasi minimal 3 karakter."))
    }
    if (title.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Judul regulasi minimal 5 karakter."))
    }
    if (institution.trim().length < 2) {
      return Result.failure(IllegalArgumentException("Instansi penerbit wajib diisi."))
    }
    if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(effectiveDateIso.trim())) {
      return Result.failure(IllegalArgumentException("Format tanggal efektif harus YYYY-MM-DD."))
    }
    if (!isSourceUrlValidOrEmpty(officialSourceUrl)) {
      return Result.failure(IllegalArgumentException("URL sumber resmi harus menggunakan HTTPS yang valid atau dikosongkan jika belum diverifikasi."))
    }
    return Result.success(Unit)
  }

  fun validateVerification(
    context: RegulatoryContext,
    source: RegulatorySourceRecord,
    targetStatus: VerificationStatus,
  ): Result<Unit> {
    if (!context.canVerifySource) {
      return Result.failure(SecurityException("Hanya reviewer berwenang (regulatory.source.verify) yang dapat memverifikasi sumber regulasi."))
    }
    if (targetStatus == VerificationStatus.VERIFIED && source.officialSourceUrl.isNullOrBlank()) {
      return Result.failure(IllegalStateException("Sumber belum dapat ditandai Terverifikasi tanpa URL dokumen resmi."))
    }
    return Result.success(Unit)
  }

  /**
   * Ensures every AI-assisted analysis carries full provenance, limitations, and NEVER claims legal certification.
   */
  fun validateAiAnalysisProvenance(analysis: RegulatoryAnalysisRecord): Result<Unit> {
    if (!analysis.isPreliminaryOnly) {
      return Result.failure(IllegalStateException("Analisis AI wajib diberi label analisis awal (isPreliminaryOnly = true)."))
    }
    if (analysis.documentReference.isBlank() || analysis.regulationVersion.isBlank()) {
      return Result.failure(IllegalArgumentException("Analisis AI wajib mencantumkan referensi dokumen dan versi regulasi."))
    }
    if (analysis.limitations.isBlank()) {
      return Result.failure(IllegalArgumentException("Analisis AI wajib mencantumkan keterbatasan interpretasi."))
    }
    return Result.success(Unit)
  }

  fun validateDiscrepancyClaim(hasSufficientEvidence: Boolean, status: ImpactReviewStatus): Result<Unit> {
    if (status == ImpactReviewStatus.PERLU_TINDAKAN && !hasSufficientEvidence) {
      return Result.failure(
        IllegalStateException("Tidak boleh menyatakan ketidaksesuaian pasti tanpa bukti kebijakan perusahaan dan regulasi yang memadai.")
      )
    }
    return Result.success(Unit)
  }

  fun filterImpactsForContext(
    context: RegulatoryContext,
    allImpacts: List<RegulatoryImpactAssessment>,
  ): List<RegulatoryImpactAssessment> {
    val tenantScoped = allImpacts.filter { it.tenantId == context.tenantId }
    return when {
      context.hasPermission(RegulatoryPermissions.IMPACT_VIEW_ALL) -> tenantScoped
      context.hasPermission(RegulatoryPermissions.IMPACT_VIEW_PAYROLL) ->
        tenantScoped.filter { it.targetModule == "PAYROLL" }
      context.hasPermission(RegulatoryPermissions.IMPACT_VIEW_DEPT) ->
        tenantScoped.filter { it.targetModule in setOf("MANAGER", "ATTENDANCE", "SUPERVISOR", "HR") }
      context.hasPermission(RegulatoryPermissions.IMPACT_VIEW_OPERATIONAL) ->
        tenantScoped.filter { it.targetModule in setOf("SUPERVISOR", "ATTENDANCE") }
      else -> emptyList() // Ordinary Employee NEVER receives confidential assessments!
    }
  }
}
