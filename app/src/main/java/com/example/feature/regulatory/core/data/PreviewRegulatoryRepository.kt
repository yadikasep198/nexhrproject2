package com.example.feature.regulatory.core.data

import com.example.feature.regulatory.core.domain.ActionPriority
import com.example.feature.regulatory.core.domain.AnalysisHumanStatus
import com.example.feature.regulatory.core.domain.ImpactReviewStatus
import com.example.feature.regulatory.core.domain.MonitoringMode
import com.example.feature.regulatory.core.domain.RegulationStatus
import com.example.feature.regulatory.core.domain.RegulatoryActionItem
import com.example.feature.regulatory.core.domain.RegulatoryAnalysisRecord
import com.example.feature.regulatory.core.domain.RegulatoryAuditEntry
import com.example.feature.regulatory.core.domain.RegulatoryCategory
import com.example.feature.regulatory.core.domain.RegulatoryChangeEvent
import com.example.feature.regulatory.core.domain.RegulatoryContext
import com.example.feature.regulatory.core.domain.RegulatoryDashboardMetrics
import com.example.feature.regulatory.core.domain.RegulatoryDomainRules
import com.example.feature.regulatory.core.domain.RegulatoryImpactAssessment
import com.example.feature.regulatory.core.domain.RegulatoryNotificationItem
import com.example.feature.regulatory.core.domain.RegulatoryPermissions
import com.example.feature.regulatory.core.domain.RegulatoryRelationType
import com.example.feature.regulatory.core.domain.RegulatoryRelationshipRecord
import com.example.feature.regulatory.core.domain.RegulatoryRepository
import com.example.feature.regulatory.core.domain.RegulatoryReviewComment
import com.example.feature.regulatory.core.domain.RegulatorySourceRecord
import com.example.feature.regulatory.core.domain.RegulatoryVersionRecord
import com.example.feature.regulatory.core.domain.VerificationStatus

/**
 * In-memory preview repository for Phase 09A Regulatory Intelligence Indonesia.
 * - Initial reference inventory uses PENDING_VERIFICATION / null officialSourceUrl
 *   so no official URL or legal compliance verification is ever fabricated.
 * - Monitoring mode is explicitly MANUAL_ONLY (no fake auto-scraping claim).
 * - Global regulatory sources are separated from tenant-scoped impact assessments.
 * - Includes cross-tenant records (`tenant-other-999`) for isolation verification.
 */
class PreviewRegulatoryRepository(
  private val primaryTenantId: String = "tenant-nex-demo",
) : RegulatoryRepository {

  private val sources =
    mutableListOf(
      RegulatorySourceRecord(
        id = "reg-uu-13-2003",
        regulationNumber = "UU 13/2003 jo. UU 6/2023",
        title = "Ketenagakerjaan (sebagaimana diubah dengan UU Cipta Kerja)",
        issuingInstitution = "Pemerintah RI / DPR RI",
        category = RegulatoryCategory.KETENAGAKERJAAN,
        officialSourceUrl = null,
        publicationDateIso = "2003-03-25",
        effectiveDateIso = "2023-03-31",
        currentStatus = RegulationStatus.AMENDED,
        versionLabel = "v2 (Konsolidasi UU 6/2023 — Perlu Verifikasi)",
        documentReference = "Inventaris Referensi Awal (Belum Diunggah)",
        verificationStatus = VerificationStatus.PENDING_VERIFICATION,
        lastVerifiedAtIso = null,
        reviewerName = null,
        monitoringMode = MonitoringMode.MANUAL_ONLY,
        affectedModules = setOf("HR", "ATTENDANCE", "PAYROLL", "SUPERVISOR"),
        versions =
          listOf(
            RegulatoryVersionRecord("ver-uu13-v1", "reg-uu-13-2003", "v1 (Asli 2003)", "Naskah asli UU 13/2003.", "2003-03-25", "2023-03-31", RegulationStatus.AMENDED, "Arsip Referensi v1", "2026-12-27", false),
            RegulatoryVersionRecord("ver-uu13-v2", "reg-uu-13-2003", "v2 (Perubahan UU 6/2023)", "Perubahan sebagian ketentuan ketenagakerjaan melalui UU 6/2023.", "2023-03-31", null, RegulationStatus.ACTIVE, "Arsip Referensi v2", "2026-12-27", true),
          ),
        relationships =
          listOf(
            RegulatoryRelationshipRecord("rel-uu13-1", "reg-uu-13-2003", "UU 6/2023", RegulatoryRelationType.AMENDED_BY, "Sebagian pasal diubah UU 6/2023; cek naskah resmi."),
          ),
        changeHistory = listOf("2003-03-25: Diterbitkan", "2023-03-31: Diubah sebagian oleh UU 6/2023 (menunggu verifikasi manual)"),
      ),
      RegulatorySourceRecord(
        id = "reg-pp-35-2021",
        regulationNumber = "PP 35/2021",
        title = "PKWT, Alih Daya, Waktu Kerja dan Waktu Istirahat, serta PHK",
        issuingInstitution = "Pemerintah RI",
        category = RegulatoryCategory.WAKTU_KERJA_LEMBUR,
        officialSourceUrl = null,
        publicationDateIso = "2021-02-02",
        effectiveDateIso = "2021-02-02",
        currentStatus = RegulationStatus.ACTIVE,
        versionLabel = "v1 (Perlu Verifikasi Turunan)",
        documentReference = "Inventaris Referensi Awal",
        verificationStatus = VerificationStatus.PENDING_VERIFICATION,
        lastVerifiedAtIso = null,
        reviewerName = null,
        affectedModules = setOf("HR", "ATTENDANCE", "SUPERVISOR", "PAYROLL"),
        relationships =
          listOf(
            RegulatoryRelationshipRecord("rel-pp35-1", "reg-pp-35-2021", "UU 13/2003 jo. UU 6/2023", RegulatoryRelationType.IMPLEMENTS, "Aturan pelaksana PKWT, lembur, istirahat, dan PHK."),
          ),
      ),
      RegulatorySourceRecord(
        id = "reg-pp-36-2021",
        regulationNumber = "PP 36/2021 jo. PP 51/2023",
        title = "Pengupahan & Penyesuaian Formula Upah Minimum",
        issuingInstitution = "Pemerintah RI",
        category = RegulatoryCategory.PENGUPAHAN,
        officialSourceUrl = null,
        publicationDateIso = "2023-11-10",
        effectiveDateIso = "2023-11-10",
        currentStatus = RegulationStatus.AMENDED,
        versionLabel = "v2 (PP 51/2023 — Perlu Verifikasi Dampak Putusan MK 168/PUU-XXI/2023)",
        documentReference = "Inventaris Referensi Awal",
        verificationStatus = VerificationStatus.NEEDS_REVERIFICATION,
        lastVerifiedAtIso = null,
        reviewerName = null,
        affectedModules = setOf("PAYROLL", "HR"),
        relationships =
          listOf(
            RegulatoryRelationshipRecord("rel-pp36-1", "reg-pp-36-2021", "Putusan MK 168/PUU-XXI/2023", RegulatoryRelationType.AMENDED_BY, "Perlu pengecekan penyesuaian upah minimum sektoral & komponen penghidupan layak."),
          ),
      ),
      RegulatorySourceRecord(
        id = "reg-mk-168-2023",
        regulationNumber = "Putusan MK 168/PUU-XXI/2023",
        title = "Uji Materiil Klaster Ketenagakerjaan UU 6/2023 (PKWT, Alih Daya, Pengupahan, PHK)",
        issuingInstitution = "Mahkamah Konstitusi RI",
        category = RegulatoryCategory.KETENAGAKERJAAN,
        officialSourceUrl = null,
        publicationDateIso = "2024-10-31",
        effectiveDateIso = "2024-10-31",
        currentStatus = RegulationStatus.ACTIVE,
        versionLabel = "v1 (Menunggu Peninjauan Legal & HR)",
        documentReference = "Inventaris Referensi Awal",
        verificationStatus = VerificationStatus.PENDING_VERIFICATION,
        lastVerifiedAtIso = null,
        reviewerName = null,
        affectedModules = setOf("HR", "PAYROLL", "SUPERVISOR"),
        relationships =
          listOf(
            RegulatoryRelationshipRecord("rel-mk-1", "reg-mk-168-2023", "UU 13/2003 jo. UU 6/2023", RegulatoryRelationType.AMENDS, "Memberikan tafsir konstitusional atas PKWT, TKA, upah minimum, dan pesangon PHK."),
          ),
      ),
      RegulatorySourceRecord(
        id = "reg-uu-27-2022",
        regulationNumber = "UU 27/2022",
        title = "Perlindungan Data Pribadi (PDP) — Berlaku Efektif Penuh 17 Okt 2024",
        issuingInstitution = "Pemerintah RI / DPR RI",
        category = RegulatoryCategory.PERLINDUNGAN_DATA_PRIBADI,
        officialSourceUrl = null,
        publicationDateIso = "2022-10-17",
        effectiveDateIso = "2024-10-17",
        currentStatus = RegulationStatus.ACTIVE,
        versionLabel = "v1 (Efektif Penuh Pasca Masa Transisi 2 Tahun)",
        documentReference = "Inventaris Referensi Awal",
        verificationStatus = VerificationStatus.PENDING_VERIFICATION,
        lastVerifiedAtIso = null,
        reviewerName = null,
        affectedModules = setOf("TENANT_ADMIN", "HR", "PAYROLL"),
      ),
      RegulatorySourceRecord(
        id = "reg-uu-24-2011",
        regulationNumber = "UU 24/2011",
        title = "Badan Penyelenggara Jaminan Sosial (BPJS)",
        issuingInstitution = "Pemerintah RI / DPR RI",
        category = RegulatoryCategory.BPJS_KETENAGAKERJAAN,
        officialSourceUrl = null,
        publicationDateIso = "2011-11-25",
        effectiveDateIso = "2011-11-25",
        currentStatus = RegulationStatus.ACTIVE,
        versionLabel = "v1 (Cek Aturan Tarif & Batas Upah)",
        documentReference = "Inventaris Referensi Awal",
        verificationStatus = VerificationStatus.PENDING_VERIFICATION,
        lastVerifiedAtIso = null,
        reviewerName = null,
        affectedModules = setOf("PAYROLL", "HR"),
      ),
      RegulatorySourceRecord(
        id = "reg-pp-58-2023",
        regulationNumber = "PP 58/2023",
        title = "Tarif Pemotongan PPh Pasal 21 atas Penghasilan Sehubungan dengan Pekerjaan",
        issuingInstitution = "Pemerintah RI",
        category = RegulatoryCategory.PPH_21,
        officialSourceUrl = null,
        publicationDateIso = "2023-12-27",
        effectiveDateIso = "2024-01-01",
        currentStatus = RegulationStatus.ACTIVE,
        versionLabel = "v1 (Verifikasi Implementasi TER)",
        documentReference = "Inventaris Referensi Awal",
        verificationStatus = VerificationStatus.PENDING_VERIFICATION,
        lastVerifiedAtIso = null,
        reviewerName = null,
        affectedModules = setOf("PAYROLL"),
      ),
      RegulatorySourceRecord(
        id = "reg-pmk-168-2023",
        regulationNumber = "PMK 168/2023",
        title = "Petunjuk Pelaksanaan Pemotongan Pajak atas Penghasilan (PPh 21)",
        issuingInstitution = "Kementerian Keuangan RI",
        category = RegulatoryCategory.PPH_21,
        officialSourceUrl = null,
        publicationDateIso = "2023-12-29",
        effectiveDateIso = "2024-01-01",
        currentStatus = RegulationStatus.ACTIVE,
        versionLabel = "v1 (Perlu Verifikasi Tarif & Aturan Baru)",
        documentReference = "Inventaris Referensi Awal",
        verificationStatus = VerificationStatus.PENDING_VERIFICATION,
        lastVerifiedAtIso = null,
        reviewerName = null,
        affectedModules = setOf("PAYROLL"),
        relationships =
          listOf(
            RegulatoryRelationshipRecord("rel-pmk-1", "reg-pmk-168-2023", "PP 58/2023", RegulatoryRelationType.IMPLEMENTS, "Petunjuk pelaksanaan teknis PPh 21."),
          ),
      ),
      RegulatorySourceRecord(
        id = "reg-permenaker-6-2016",
        regulationNumber = "Permenaker 6/2016",
        title = "Tunjangan Hari Raya Keagamaan bagi Pekerja/Buruh di Perusahaan",
        issuingInstitution = "Kementerian Ketenagakerjaan RI",
        category = RegulatoryCategory.THR,
        officialSourceUrl = null,
        publicationDateIso = "2016-03-08",
        effectiveDateIso = "2016-03-08",
        currentStatus = RegulationStatus.ACTIVE,
        versionLabel = "v1 (Perlu Verifikasi SE Tahunan)",
        documentReference = "Inventaris Referensi Awal",
        verificationStatus = VerificationStatus.PENDING_VERIFICATION,
        lastVerifiedAtIso = null,
        reviewerName = null,
        affectedModules = setOf("PAYROLL", "HR"),
      ),
      RegulatorySourceRecord(
        id = "reg-uu-2-2004",
        regulationNumber = "UU 2/2004",
        title = "Penyelesaian Perselisihan Hubungan Industrial",
        issuingInstitution = "Pemerintah RI / DPR RI",
        category = RegulatoryCategory.PERSELISIHAN_HI,
        officialSourceUrl = null,
        publicationDateIso = "2004-01-14",
        effectiveDateIso = "2004-01-14",
        currentStatus = RegulationStatus.ACTIVE,
        versionLabel = "v1 (Perlu Verifikasi Perubahan)",
        documentReference = "Inventaris Referensi Awal",
        verificationStatus = VerificationStatus.PENDING_VERIFICATION,
        lastVerifiedAtIso = null,
        reviewerName = null,
        affectedModules = setOf("HR"),
      ),
    )

  private val changeEvents =
    mutableListOf(
      RegulatoryChangeEvent(
        id = "chg-01",
        sourceId = "reg-pp-36-2021",
        regulationNumber = "PP 36/2021",
        changeSummary = "Perlu peninjauan manual terkait perubahan pengupahan & pembaruan upah minimum berkala.",
        detectedAtIso = "2026-12-27",
        detectionSource = "Input Manual Reviewer (Monitoring Otomatis Belum Aktif)",
        isAutoDetected = false,
        requiresReview = true,
      ),
    )

  private val analyses =
    mutableListOf(
      RegulatoryAnalysisRecord(
        id = "anl-01",
        sourceId = "reg-pp-58-2023",
        regulationNumber = "PP 58/2023",
        regulationVersion = "v1 (Perlu Verifikasi)",
        documentReference = "Inventaris Referensi Awal — Naskah resmi belum diunggah",
        articleReference = "Umum (Menunggu ekstraksi pasal resmi)",
        summaryPlainLanguage = "Struktur catatan awal untuk memetakan kebutuhan review kebijakan PPh 21 pada modul Payroll. Bukan nasihat hukum atau sertifikasi kepatuhan.",
        keyProvisions = listOf("Perlu mencocokkan aturan pemotongan bulanan dan rekonsiliasi akhir tahun pada dokumen resmi."),
        potentialObligationChanges = listOf("Perubahan parameter hanya boleh dilakukan melalui rule versioning bertanggal efektif."),
        potentiallyAffectedModules = setOf("PAYROLL"),
        suggestedLegalQuestions = listOf("Apakah terdapat aturan turunan terbaru setelah PMK 168/2023?", "Bagaimana konsultan pajak menyelaraskan status PTKP karyawan kontrak?"),
        analyzedAtIso = "2026-12-27T08:00:00Z",
        confidenceLabel = "Rendah (Dokumen sumber resmi belum diunggah)",
        limitations = "Catatan awal sintetis — bukan hasil analisis dokumen hukum lengkap dan belum diverifikasi ahli hukum/pajak.",
        humanVerificationStatus = AnalysisHumanStatus.PRELIMINARY_UNVERIFIED,
        isPreliminaryOnly = true,
      ),
    )

  private val impacts =
    mutableListOf(
      RegulatoryImpactAssessment(
        id = "imp-pay-01",
        tenantId = primaryTenantId,
        sourceId = "reg-pp-58-2023",
        regulationNumber = "PP 58/2023",
        category = RegulatoryCategory.PPH_21,
        affectedBusinessProcess = "Kalkulasi & Pemotongan PPh 21 Bulanan",
        targetModule = "PAYROLL",
        currentCompanyPolicyRef = "payroll_settings v2 (Cut-off tgl 25)",
        potentialDiscrepancy = "Belum dapat dipastikan sebelum naskah resmi & tarif konsultan pajak diunggah.",
        requiredReviewNote = "Verifikasi keselarasan rule version NexHR dengan kebijakan pajak terbaru.",
        recommendedAction = "Jadwalkan review bersama konsultan pajak sebelum run produksi.",
        responsibleRole = "Payroll Admin / Finance Manager",
        dueDateIso = "2027-01-15",
        status = ImpactReviewStatus.PERLU_DITINJAU,
        hasSufficientEvidence = false,
        updatedAtIso = "2026-12-27",
      ),
      RegulatoryImpactAssessment(
        id = "imp-att-01",
        tenantId = primaryTenantId,
        sourceId = "reg-pp-35-2021",
        regulationNumber = "PP 35/2021",
        category = RegulatoryCategory.WAKTU_KERJA_LEMBUR,
        affectedBusinessProcess = "Jam Kerja, Istirahat, dan Lembur Tim",
        targetModule = "SUPERVISOR",
        currentCompanyPolicyRef = "attendance_policies v1 (08:30–17:30 WIB)",
        potentialDiscrepancy = "Menunggu verifikasi jam lembur maksimum & kompensasi istirahat shift malam.",
        requiredReviewNote = "Tinjau aturan pengajuan lembur Supervisor & integrasi hitung Payroll.",
        recommendedAction = "Cocokkan kebijakan lembur internal dengan naskah resmi PP 35/2021.",
        responsibleRole = "Supervisor & HR Manager",
        dueDateIso = "2027-01-20",
        status = ImpactReviewStatus.BELUM_DINILAI,
        hasSufficientEvidence = false,
        updatedAtIso = "2026-12-27",
      ),
      RegulatoryImpactAssessment(
        id = "imp-pdp-01",
        tenantId = primaryTenantId,
        sourceId = "reg-uu-27-2022",
        regulationNumber = "UU 27/2022",
        category = RegulatoryCategory.PERLINDUNGAN_DATA_PRIBADI,
        affectedBusinessProcess = "Retensi Dokumen Karyawan & Keamanan Akses",
        targetModule = "TENANT_ADMIN",
        currentCompanyPolicyRef = "retention_policies (Legal Hold aktif)",
        potentialDiscrepancy = "Perlu verifikasi prosedur pemberitahuan insiden & persetujuan data biometrik.",
        requiredReviewNote = "Review kebijakan privasi internal bersama legal/DPO perusahaan.",
        recommendedAction = "Dokumentasikan masa retensi dan mekanisme permintaan hak subjek data.",
        responsibleRole = "Tenant Owner / HR Manager",
        dueDateIso = "2027-01-31",
        status = ImpactReviewStatus.DALAM_PROSES,
        hasSufficientEvidence = true,
        updatedAtIso = "2026-12-27",
      ),
      RegulatoryImpactAssessment(
        id = "imp-other-tenant",
        tenantId = "tenant-other-999",
        sourceId = "reg-uu-27-2022",
        regulationNumber = "UU 27/2022",
        category = RegulatoryCategory.PERLINDUNGAN_DATA_PRIBADI,
        affectedBusinessProcess = "Assessment Rahasia Tenant Lain",
        targetModule = "HR",
        currentCompanyPolicyRef = "Isolated",
        potentialDiscrepancy = "Tidak boleh terlihat oleh tenant-nex-demo",
        requiredReviewNote = "Isolated",
        recommendedAction = "Isolated",
        responsibleRole = "Other Tenant",
        dueDateIso = "2027-02-01",
        status = ImpactReviewStatus.PERLU_DITINJAU,
        hasSufficientEvidence = false,
        updatedAtIso = "2026-12-27",
      ),
    )

  private val actions =
    mutableListOf(
      RegulatoryActionItem(
        id = "act-reg-01",
        tenantId = primaryTenantId,
        sourceId = "reg-pp-58-2023",
        regulationNumber = "PP 58/2023",
        title = "Verifikasi naskah resmi PP 58/2023 & PMK 168/2023 bersama konsultan pajak",
        stageLabel = "Review Hukum / Pajak",
        assignedReviewer = "Maya Wijaya & Ratna Dewi",
        priority = ActionPriority.HIGH,
        dueDateIso = "2027-01-15",
        checklist =
          listOf(
            "Unggah PDF naskah resmi ke Storage privat" to false,
            "Catat URL sumber resmi yang terverifikasi" to false,
            "Tinjau pertanyaan untuk konsultan pajak" to true,
          ),
        supportingDocRef = null,
        comments =
          listOf(
            RegulatoryReviewComment("c1", "Ratna Dewi", "HR_MANAGER", "Menunggu jadwal konfirmasi dari konsultan pajak eksternal.", "2026-12-27"),
          ),
        isApproved = false,
        updatedAtIso = "2026-12-27",
      ),
    )

  private val notifications =
    mutableListOf(
      RegulatoryNotificationItem("rn-1", primaryTenantId, "Inventaris Regulasi Awal Terdaftar", "9 referensi regulasi Indonesia menunggu verifikasi sumber resmi manual.", "HR", "2026-12-27"),
      RegulatoryNotificationItem("rn-2", primaryTenantId, "Review Aturan PPh 21", "Penilaian dampak PP 58/2023 menunggu verifikasi konsultan pajak.", "PAYROLL", "2026-12-27"),
      RegulatoryNotificationItem("rn-other", "tenant-other-999", "Notifikasi Tenant Lain", "Tidak boleh bocor ke tenant-nex-demo.", "HR", "2026-12-27"),
    )

  private val auditLogs =
    mutableListOf(
      RegulatoryAuditEntry("ra-1", null, "INITIAL_REFERENCE_SEEDED", "9 referensi awal regulasi Indonesia (PENDING_VERIFICATION)", "Sistem", "SYSTEM", "2026-12-27T08:00:00Z"),
    )

  private fun appendAudit(context: RegulatoryContext, tenantScoped: Boolean, action: String, target: String) {
    auditLogs.add(
      0,
      RegulatoryAuditEntry(
        id = "ra-${auditLogs.size + 10}",
        tenantId = if (tenantScoped) context.tenantId else null,
        action = action,
        targetSummary = target,
        actorName = context.actorName,
        actorRole = context.role.name,
        timestampIso = "2026-12-27T08:30:00Z",
      ),
    )
  }

  override suspend fun loadDashboardMetrics(context: RegulatoryContext, asOfDateIso: String): Result<RegulatoryDashboardMetrics> {
    if (!context.canAccessInternalHub) {
      return Result.failure(SecurityException("Akses Regulatory Intelligence memerlukan izin regulatory.registry.view."))
    }
    val tenantImpacts = RegulatoryDomainRules.filterImpactsForContext(context, impacts)
    val tenantActions = actions.filter { it.tenantId == context.tenantId }
    return Result.success(
      RegulatoryDashboardMetrics(
        totalRegistered = sources.size,
        verifiedCount = sources.count { it.verificationStatus == VerificationStatus.VERIFIED },
        pendingVerificationCount = sources.count { it.verificationStatus == VerificationStatus.PENDING_VERIFICATION || it.verificationStatus == VerificationStatus.NEEDS_REVERIFICATION },
        recentlyChangedCount = changeEvents.size,
        requiringReviewCount = tenantImpacts.count { it.status == ImpactReviewStatus.PERLU_DITINJAU || it.status == ImpactReviewStatus.PERLU_TINDAKAN },
        openActionsCount = tenantActions.count { !it.isApproved },
        completedReviewsCount = tenantImpacts.count { it.status == ImpactReviewStatus.SELESAI_DIVERIFIKASI },
        upcomingEffectiveCount = sources.count { it.effectiveDateIso > asOfDateIso },
        isPreviewData = true,
      )
    )
  }

  override suspend fun loadSources(context: RegulatoryContext, category: RegulatoryCategory?): Result<List<RegulatorySourceRecord>> {
    if (!context.canAccessInternalHub) {
      return Result.failure(SecurityException("Akses registri regulasi ditolak."))
    }
    val filtered = if (category == null) sources.toList() else sources.filter { it.category == category }
    return Result.success(filtered)
  }

  override suspend fun registerManualSource(
    context: RegulatoryContext,
    regulationNumber: String,
    title: String,
    institution: String,
    category: RegulatoryCategory,
    effectiveDateIso: String,
    officialSourceUrl: String?,
    documentReference: String,
  ): Result<RegulatorySourceRecord> {
    if (!context.hasPermission(RegulatoryPermissions.REGISTRY_MANAGE) && !context.hasPermission(RegulatoryPermissions.CHANGE_REGISTER)) {
      return Result.failure(SecurityException("Tidak memiliki izin mendaftarkan sumber regulasi."))
    }
    RegulatoryDomainRules.validateNewSource(regulationNumber, title, institution, effectiveDateIso, officialSourceUrl)
      .getOrElse { return Result.failure(it) }
    val newRecord =
      RegulatorySourceRecord(
        id = "reg-manual-${sources.size + 1}",
        regulationNumber = regulationNumber.trim(),
        title = title.trim(),
        issuingInstitution = institution.trim(),
        category = category,
        officialSourceUrl = officialSourceUrl?.trim()?.ifBlank { null },
        publicationDateIso = null,
        effectiveDateIso = effectiveDateIso.trim(),
        currentStatus = RegulationStatus.ACTIVE,
        versionLabel = "v1 (Input Manual)",
        documentReference = documentReference.trim().ifBlank { "Menunggu unggahan Storage privat" },
        verificationStatus = VerificationStatus.MANUALLY_REVIEWED,
        lastVerifiedAtIso = null,
        reviewerName = context.actorName,
        monitoringMode = MonitoringMode.MANUAL_ONLY,
        affectedModules = setOf("HR"),
        changeHistory = listOf("$effectiveDateIso: Didaftarkan manual oleh ${context.actorName}"),
      )
    sources.add(0, newRecord)
    appendAudit(context, false, "SOURCE_REGISTERED_MANUAL", "${newRecord.regulationNumber} — ${newRecord.title}")
    notifications.add(0, RegulatoryNotificationItem("rn-${notifications.size + 1}", context.tenantId, "Sumber Regulasi Baru", "${newRecord.regulationNumber} didaftarkan manual (perlu verifikasi).", "HR", "2026-12-27"))
    return Result.success(newRecord)
  }

  override suspend fun verifySource(context: RegulatoryContext, sourceId: String, targetStatus: VerificationStatus): Result<RegulatorySourceRecord> {
    val idx = sources.indexOfFirst { it.id == sourceId }
    if (idx < 0) return Result.failure(NoSuchElementException("Regulasi tidak ditemukan."))
    val existing = sources[idx]
    RegulatoryDomainRules.validateVerification(context, existing, targetStatus).getOrElse { return Result.failure(it) }
    val updated = existing.copy(
      verificationStatus = targetStatus,
      lastVerifiedAtIso = "2026-12-27T08:30:00Z",
      reviewerName = context.actorName,
      changeHistory = existing.changeHistory + "2026-12-27: Status verifikasi -> ${targetStatus.label} oleh ${context.actorName}",
    )
    sources[idx] = updated
    appendAudit(context, false, "SOURCE_VERIFICATION_${targetStatus.name}", updated.regulationNumber)
    return Result.success(updated)
  }

  override suspend fun recordManualChangeEvent(context: RegulatoryContext, sourceId: String, changeSummary: String): Result<RegulatoryChangeEvent> {
    if (!context.hasPermission(RegulatoryPermissions.CHANGE_REGISTER)) {
      return Result.failure(SecurityException("Tidak memiliki izin mencatat perubahan regulasi."))
    }
    val source = sources.firstOrNull { it.id == sourceId } ?: return Result.failure(NoSuchElementException("Regulasi tidak ditemukan."))
    if (changeSummary.trim().length < 5) return Result.failure(IllegalArgumentException("Ringkasan perubahan minimal 5 karakter."))
    val ev =
      RegulatoryChangeEvent(
        id = "chg-${changeEvents.size + 10}",
        sourceId = source.id,
        regulationNumber = source.regulationNumber,
        changeSummary = changeSummary.trim(),
        detectedAtIso = "2026-12-27",
        detectionSource = "Input Manual Reviewer (Monitoring Otomatis Belum Aktif)",
        isAutoDetected = false,
        requiresReview = true,
      )
    changeEvents.add(0, ev)
    appendAudit(context, false, "CHANGE_EVENT_MANUAL", "${source.regulationNumber}: ${ev.changeSummary}")
    return Result.success(ev)
  }

  override suspend fun loadChangeEvents(context: RegulatoryContext): Result<List<RegulatoryChangeEvent>> =
    if (context.canAccessInternalHub) Result.success(changeEvents.toList())
    else Result.failure(SecurityException("Akses ditolak."))

  override suspend fun loadAnalyses(context: RegulatoryContext, sourceId: String?): Result<List<RegulatoryAnalysisRecord>> {
    if (!context.hasPermission(RegulatoryPermissions.AI_ANALYSIS_VIEW)) {
      return Result.failure(SecurityException("Peran ini tidak memiliki izin melihat catatan analisis AI."))
    }
    val filtered = if (sourceId == null) analyses.toList() else analyses.filter { it.sourceId == sourceId }
    return Result.success(filtered)
  }

  override suspend fun loadImpacts(context: RegulatoryContext): Result<List<RegulatoryImpactAssessment>> {
    if (!context.canViewConfidentialAssessments) {
      return Result.failure(SecurityException("Penilaian dampak internal tidak terbuka untuk peran ini."))
    }
    return Result.success(RegulatoryDomainRules.filterImpactsForContext(context, impacts))
  }

  override suspend fun updateImpactStatus(context: RegulatoryContext, impactId: String, newStatus: ImpactReviewStatus): Result<RegulatoryImpactAssessment> {
    if (!context.hasPermission(RegulatoryPermissions.IMPACT_MANAGE)) {
      return Result.failure(SecurityException("Hanya HR Admin / HR Manager yang berwenang mengubah status penilaian dampak."))
    }
    val idx = impacts.indexOfFirst { it.id == impactId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Penilaian dampak tidak ditemukan pada tenant ini."))
    val existing = impacts[idx]
    RegulatoryDomainRules.validateDiscrepancyClaim(existing.hasSufficientEvidence, newStatus).getOrElse { return Result.failure(it) }
    val updated = existing.copy(status = newStatus, updatedAtIso = "2026-12-27")
    impacts[idx] = updated
    appendAudit(context, true, "IMPACT_STATUS_${newStatus.name}", "${updated.regulationNumber} — ${updated.affectedBusinessProcess}")
    return Result.success(updated)
  }

  override suspend fun loadActions(context: RegulatoryContext): Result<List<RegulatoryActionItem>> {
    if (!context.hasPermission(RegulatoryPermissions.ACTION_VIEW)) {
      return Result.failure(SecurityException("Akses Action Center tidak diberikan untuk peran ini."))
    }
    return Result.success(actions.filter { it.tenantId == context.tenantId })
  }

  override suspend fun addActionComment(context: RegulatoryContext, actionId: String, body: String): Result<RegulatoryActionItem> {
    if (!context.hasPermission(RegulatoryPermissions.ACTION_MANAGE)) {
      return Result.failure(SecurityException("Tidak memiliki izin menambahkan komentar review."))
    }
    val idx = actions.indexOfFirst { it.id == actionId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Aksi tidak ditemukan."))
    if (body.trim().isEmpty()) return Result.failure(IllegalArgumentException("Komentar tidak boleh kosong."))
    val existing = actions[idx]
    val comment = RegulatoryReviewComment("c-${existing.comments.size + 1}", context.actorName, context.role.name, body.trim(), "2026-12-27")
    val updated = existing.copy(comments = existing.comments + comment, updatedAtIso = "2026-12-27")
    actions[idx] = updated
    appendAudit(context, true, "ACTION_COMMENT_ADDED", existing.regulationNumber)
    return Result.success(updated)
  }

  override suspend fun toggleActionChecklist(context: RegulatoryContext, actionId: String, index: Int): Result<RegulatoryActionItem> {
    if (!context.hasPermission(RegulatoryPermissions.ACTION_MANAGE)) {
      return Result.failure(SecurityException("Tidak memiliki izin mengubah checklist review."))
    }
    val idx = actions.indexOfFirst { it.id == actionId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Aksi tidak ditemukan."))
    val existing = actions[idx]
    if (index !in existing.checklist.indices) return Result.failure(IndexOutOfBoundsException("Item checklist tidak valid."))
    val updatedList = existing.checklist.toMutableList().also { list ->
      val item = list[index]
      list[index] = item.first to !item.second
    }
    val updated = existing.copy(checklist = updatedList, updatedAtIso = "2026-12-27")
    actions[idx] = updated
    return Result.success(updated)
  }

  override suspend fun approveAction(context: RegulatoryContext, actionId: String): Result<RegulatoryActionItem> {
    if (!context.hasPermission(RegulatoryPermissions.REVIEW_APPROVE)) {
      return Result.failure(SecurityException("Persetujuan akhir memerlukan izin regulatory.review.approve."))
    }
    val idx = actions.indexOfFirst { it.id == actionId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Aksi tidak ditemukan."))
    val existing = actions[idx]
    val updated = existing.copy(isApproved = true, stageLabel = "Disetujui Internal", updatedAtIso = "2026-12-27")
    actions[idx] = updated
    appendAudit(context, true, "ACTION_APPROVED_INTERNAL", existing.regulationNumber)
    return Result.success(updated)
  }

  override suspend fun loadNotifications(context: RegulatoryContext): Result<List<RegulatoryNotificationItem>> =
    Result.success(
      notifications.filter {
        it.tenantId == context.tenantId &&
          (context.hasPermission(RegulatoryPermissions.IMPACT_VIEW_ALL) ||
            (context.hasPermission(RegulatoryPermissions.IMPACT_VIEW_PAYROLL) && it.targetModule == "PAYROLL") ||
            (context.hasPermission(RegulatoryPermissions.IMPACT_VIEW_OPERATIONAL) && it.targetModule in setOf("SUPERVISOR", "ATTENDANCE")))
      }
    )

  override suspend fun loadAuditLogs(context: RegulatoryContext): Result<List<RegulatoryAuditEntry>> {
    if (!context.hasPermission(RegulatoryPermissions.AUDIT_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat audit regulasi."))
    }
    return Result.success(auditLogs.filter { it.tenantId == null || it.tenantId == context.tenantId })
  }
}
