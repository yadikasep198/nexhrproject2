package com.example.core.localization

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Centralized Indonesian Business Localization, Timezone & Work Calendar engine (Phase 10G).
 * API 24+ safe (uses java.util.TimeZone, java.text.SimpleDateFormat, BigDecimal — no java.time).
 * Distinguishes technical formatting from legal/regulatory verification.
 */
enum class SupportedLanguage(val bcp47Tag: String, val displayLabel: String) {
  INDONESIAN("id-ID", "Bahasa Indonesia"),
  ENGLISH("en-US", "English"),
}

enum class IndonesianTimezone(val tzId: String, val shortLabel: String, val utcOffsetHours: Int) {
  WIB("Asia/Jakarta", "WIB (UTC+7)", 7),
  WITA("Asia/Makassar", "WITA (UTC+8)", 8),
  WIT("Asia/Jayapura", "WIT (UTC+9)", 9),
}

enum class CutiBersamaPolicy(val label: String) {
  TENANT_OPTIONAL("Opsional sesuai kebijakan perusahaan"),
  DEDUCT_ANNUAL_LEAVE("Memotong cuti tahunan (sesuai kebijakan)"),
  PAID_COMPANY_LEAVE("Cuti dibayar perusahaan"),
}

enum class HolidayEntryType(val label: String) {
  NATIONAL_HOLIDAY("Hari Libur Nasional"),
  CUTI_BERSAMA("Cuti Bersama"),
  TENANT_HOLIDAY("Libur Perusahaan"),
  BRANCH_HOLIDAY("Libur Cabang"),
}

enum class HolidayVerificationStatus(val label: String) {
  PENDING_VERIFICATION("Menunggu Verifikasi SKB"),
  MANUALLY_REVIEWED("Ditinjau Manual"),
  VERIFIED("Terverifikasi"),
  NEEDS_REVERIFICATION("Perlu Verifikasi Ulang"),
}

data class WorkCalendarEntry(
  val id: String,
  val tenantId: String?,
  val branchId: String?,
  val year: Int,
  val dateIso: String, // YYYY-MM-DD
  val name: String,
  val type: HolidayEntryType,
  val sourceReference: String,
  val verificationStatus: HolidayVerificationStatus = HolidayVerificationStatus.PENDING_VERIFICATION,
  val version: Int = 1,
)

enum class EmploymentDocType(val label: String) {
  EMPLOYMENT_AGREEMENT("Perjanjian Kerja (PKWT/PKWTT)"),
  CONTRACT_EXTENSION("Perpanjangan Kontrak"),
  STATUS_CHANGE("Perubahan Status Karyawan"),
  JOB_ASSIGNMENT("Surat Penugasan"),
  EMPLOYEE_TRANSFER("Surat Mutasi"),
  WARNING_LETTER("Surat Peringatan (SP)"),
  LEAVE_APPROVAL("Persetujuan Cuti"),
  ATTENDANCE_CORRECTION("Koreksi Absensi"),
  OVERTIME_APPROVAL("Persetujuan Lembur"),
  RESIGNATION_RECORD("Catatan Pengunduran Diri"),
  TERMINATION_RECORD("Catatan Pemutusan Hubungan Kerja"),
  EMPLOYMENT_CERTIFICATE("Surat Keterangan Kerja"),
}

data class EmploymentDocumentTemplate(
  val id: String,
  val tenantId: String,
  val docType: EmploymentDocType,
  val title: String,
  val versionNumber: Int,
  val effectiveDateIso: String,
  val numberFormatPattern: String,
  val isLegallyApproved: Boolean = false,
  val legalReviewNote: String = "Template perusahaan — wajib ditinjau konsultan hukum sebelum penggunaan resmi.",
)

data class TenantLocalizationConfig(
  val tenantId: String,
  val primaryLanguage: SupportedLanguage = SupportedLanguage.INDONESIAN,
  val timezone: IndonesianTimezone = IndonesianTimezone.WIB,
  val currencyCode: String = "IDR",
  val cutiBersamaPolicy: CutiBersamaPolicy = CutiBersamaPolicy.TENANT_OPTIONAL,
  val weeklyWorkingDays: Set<Int> = setOf(1, 2, 3, 4, 5), // Mon=1 .. Sun=7
  val revisionNumber: Int = 1,
)

data class BranchLocalizationOverride(
  val tenantId: String,
  val branchId: String,
  val timezone: IndonesianTimezone? = null,
  val weeklyWorkingDays: Set<Int>? = null,
)

data class ResolvedLocalization(
  val language: SupportedLanguage,
  val timezone: IndonesianTimezone,
  val currencyCode: String,
  val cutiBersamaPolicy: CutiBersamaPolicy,
  val weeklyWorkingDays: Set<Int>,
  val locale: Locale,
)

object IndonesianLocalization {
  val ID_LOCALE: Locale = Locale.forLanguageTag("id-ID")
  val EN_LOCALE: Locale = Locale.forLanguageTag("en-US")

  fun localeFor(language: SupportedLanguage): Locale =
    if (language == SupportedLanguage.ENGLISH) EN_LOCALE else ID_LOCALE

  /**
   * Resolves effective localization using precedence:
   * PLATFORM_DEFAULT < TENANT < BRANCH < USER_PREF (language only).
   */
  fun resolve(
    tenant: TenantLocalizationConfig,
    branchOverride: BranchLocalizationOverride? = null,
    userPreferredLanguage: SupportedLanguage? = null,
  ): ResolvedLocalization {
    val validBranch = branchOverride?.takeIf { it.tenantId == tenant.tenantId }
    val lang = userPreferredLanguage ?: tenant.primaryLanguage
    return ResolvedLocalization(
      language = lang,
      timezone = validBranch?.timezone ?: tenant.timezone,
      currencyCode = tenant.currencyCode.trim().uppercase().ifBlank { "IDR" },
      cutiBersamaPolicy = tenant.cutiBersamaPolicy,
      weeklyWorkingDays = validBranch?.weeklyWorkingDays ?: tenant.weeklyWorkingDays,
      locale = localeFor(lang),
    )
  }

  /** Deterministic IDR/currency formatter using BigDecimal and locale-correct separators. */
  fun formatCurrency(
    amount: BigDecimal,
    currencyCode: String = "IDR",
    language: SupportedLanguage = SupportedLanguage.INDONESIAN,
    scale: Int = if (currencyCode.equals("IDR", ignoreCase = true)) 0 else 2,
  ): String {
    val locale = localeFor(language)
    val symbols = DecimalFormatSymbols(locale)
    val pattern = if (scale == 0) "#,##0" else "#,##0." + "0".repeat(scale)
    val df = DecimalFormat(pattern, symbols).apply {
      isGroupingUsed = true
      roundingMode = RoundingMode.HALF_UP
    }
    val rounded = amount.setScale(scale, RoundingMode.HALF_UP)
    val sign = if (rounded.signum() < 0) "-" else ""
    val prefix = if (currencyCode.equals("IDR", ignoreCase = true)) "Rp " else "${currencyCode.uppercase()} "
    return "$sign$prefix${df.format(rounded.abs())}"
  }

  fun formatPercent(
    value: BigDecimal,
    scale: Int = 2,
    language: SupportedLanguage = SupportedLanguage.INDONESIAN,
  ): String {
    val symbols = DecimalFormatSymbols(localeFor(language))
    val pattern = if (scale == 0) "#,##0" else "#,##0." + "0".repeat(scale)
    val df = DecimalFormat(pattern, symbols).apply { roundingMode = RoundingMode.HALF_UP }
    return "${df.format(value.setScale(scale, RoundingMode.HALF_UP))}%"
  }

  /** Formats UTC epoch seconds into the tenant/branch Indonesian timezone (authoritative server UTC input). */
  fun formatUtcDateTime(
    utcEpochSeconds: Long,
    timezone: IndonesianTimezone,
    language: SupportedLanguage = SupportedLanguage.INDONESIAN,
  ): String {
    val pattern = if (language == SupportedLanguage.INDONESIAN) "dd MMM yyyy HH:mm" else "MMM dd, yyyy HH:mm"
    val sdf = SimpleDateFormat(pattern, localeFor(language))
    sdf.timeZone = TimeZone.getTimeZone(timezone.tzId)
    val shortCode = timezone.name
    return "${sdf.format(Date(utcEpochSeconds * 1000L))} $shortCode"
  }

  fun formatUtcDateOnly(
    utcEpochSeconds: Long,
    timezone: IndonesianTimezone,
    language: SupportedLanguage = SupportedLanguage.INDONESIAN,
  ): String {
    val pattern = if (language == SupportedLanguage.INDONESIAN) "dd MMMM yyyy" else "MMMM dd, yyyy"
    val sdf = SimpleDateFormat(pattern, localeFor(language))
    sdf.timeZone = TimeZone.getTimeZone(timezone.tzId)
    return sdf.format(Date(utcEpochSeconds * 1000L))
  }

  /**
   * Resolves whether a given date counts as a non-working day for a specific tenant/branch.
   * Cuti bersama is NOT treated as mandatory leave unless the tenant explicitly configures it!
   */
  fun isHolidayForBranch(
    dateIso: String,
    tenantId: String,
    branchId: String?,
    cutiBersamaPolicy: CutiBersamaPolicy,
    entries: List<WorkCalendarEntry>,
  ): Boolean {
    val relevant =
      entries.filter {
        it.dateIso == dateIso &&
          (it.tenantId == null || (it.tenantId == tenantId && (it.branchId == null || it.branchId == branchId)))
      }
    return relevant.any { entry ->
      when (entry.type) {
        HolidayEntryType.NATIONAL_HOLIDAY,
        HolidayEntryType.TENANT_HOLIDAY,
        HolidayEntryType.BRANCH_HOLIDAY -> true
        HolidayEntryType.CUTI_BERSAMA -> cutiBersamaPolicy != CutiBersamaPolicy.TENANT_OPTIONAL
      }
    }
  }

  /** Distinguishes authoritative source vs AI/template/draft disclaimers. */
  fun regulatoryDisclaimer(isAiGenerated: Boolean): String =
    if (isAiGenerated) {
      "Ringkasan AI bersifat bantu-tinjau awal dan BUKAN keputusan hukum atau nasihat legal resmi."
    } else {
      "Referensi regulasi harus diverifikasi terhadap naskah resmi pemerintah sebelum implementasi produksi."
    }

  /**
   * Baseline Indonesian tax/labor rule register — explicitly marks verification status
   * without fabricating legal certification.
   */
  data class RegulatorySourceStatus(
    val code: String,
    val title: String,
    val effectiveDate: String,
    val statusNote: String,
    val isVerifiedForProductionFiling: Boolean = false,
  )

  val ruleSourceRegister: List<RegulatorySourceStatus> =
    listOf(
      RegulatorySourceStatus("PP 58/2023 & PMK 168/2023", "PPh 21 TER Bulanan & Rekonsiliasi Pasal 17", "2024-01-01", "Subset tabel TER A/B/C diimplementasikan; wajib verifikasi tabel penuh DJP sebelum e-Bupot produksi.", false),
      RegulatorySourceStatus("Perpres BPJS Kesehatan & Batas Upah JP", "BPJS Kesehatan & Ketenagakerjaan (JHT/JP/JKK/JKM)", "2026-03-01", "Konfigurasi berversi (BPJS-ID-2026.1); plafon JP & JKP perlu konfirmasi legal/BPJS terbaru.", false),
      RegulatorySourceStatus("Permenaker 6/2016", "Tunjangan Hari Raya (THR) Keagamaan", "2016-03-08", "Formula proporsional masa kerja >= 1 bulan; kebijakan tambahan perusahaan dipisahkan.", false),
      RegulatorySourceStatus("PP 35/2021 Pasal 31-32", "Waktu Kerja, Lembur & Istirahat", "2021-02-02", "Dasar upah lembur 1/173 diterapkan & lembur tanpa persetujuan ditolak.", false),
      RegulatorySourceStatus("UU 27/2022 (PDP)", "Pelindungan Data Pribadi", "2024-10-17", "Masking NIK/NPWP/rekening & bucket privat diterapkan; audit hukum independen diperlukan.", false),
    )

  /** Minimal representative preview entries clearly flagged PENDING_VERIFICATION (no indefinite future dates). */
  val sampleCalendarNotice: String =
    "Data kalender nasional dan cuti bersama harus diimpor/diverifikasi setiap tahun berdasarkan SKB resmi 3 Menteri; sistem tidak mengasumsikan tanggal masa depan secara permanen."

  fun defaultTenantLocalization(tenantId: String): TenantLocalizationConfig =
    TenantLocalizationConfig(tenantId = tenantId)

  fun defaultDocumentTemplates(tenantId: String): List<EmploymentDocumentTemplate> =
    EmploymentDocType.entries.mapIndexed { idx, type ->
      EmploymentDocumentTemplate(
        id = "doc-tpl-${idx + 1}-$tenantId",
        tenantId = tenantId,
        docType = type,
        title = type.label,
        versionNumber = 1,
        effectiveDateIso = "2026-01-01",
        numberFormatPattern = "{SEQ}/${type.name.take(4)}/{MM}/{YYYY}",
        isLegallyApproved = false,
      )
    }

  /** Helper formatting Indonesian working-days summary. */
  fun formatWorkingDays(days: Set<Int>): String {
    val labels = mapOf(1 to "Sen", 2 to "Sel", 3 to "Rab", 4 to "Kam", 5 to "Jum", 6 to "Sab", 7 to "Min")
    return days.sorted().mapNotNull { labels[it] }.joinToString(", ")
  }
}
