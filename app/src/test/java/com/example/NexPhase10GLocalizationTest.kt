package com.example

import com.example.core.localization.BranchLocalizationOverride
import com.example.core.localization.CutiBersamaPolicy
import com.example.core.localization.EmploymentDocType
import com.example.core.localization.HolidayEntryType
import com.example.core.localization.HolidayVerificationStatus
import com.example.core.localization.IndonesianLocalization
import com.example.core.localization.IndonesianTimezone
import com.example.core.localization.SupportedLanguage
import com.example.core.localization.TenantLocalizationConfig
import com.example.core.localization.WorkCalendarEntry
import com.example.feature.payroll.core.domain.EmployeePayrollProfile
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.OvertimeInput
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollFrequency
import com.example.feature.payroll.core.domain.PtkpStatus
import com.example.feature.payroll.core.domain.TaxMethod
import com.example.feature.payroll.core.domain.TerCategory
import java.io.File
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase10GLocalizationTest {

  @Test
  fun currency_and_percent_formatting_respects_indonesian_and_english_conventions() {
    assertEquals("Rp 12.500.000", IndonesianLocalization.formatCurrency(BigDecimal("12500000"), "IDR", SupportedLanguage.INDONESIAN))
    assertEquals("-Rp 750.000", IndonesianLocalization.formatCurrency(BigDecimal("-750000"), "IDR", SupportedLanguage.INDONESIAN))
    assertEquals("Rp 1.250.000.000", IndonesianLocalization.formatCurrency(BigDecimal("1250000000"), "IDR", SupportedLanguage.INDONESIAN))
    assertEquals("USD 1,250.50", IndonesianLocalization.formatCurrency(BigDecimal("1250.5"), "USD", SupportedLanguage.ENGLISH))
    assertEquals("11,50%", IndonesianLocalization.formatPercent(BigDecimal("11.5"), 2, SupportedLanguage.INDONESIAN))
    assertEquals("11.50%", IndonesianLocalization.formatPercent(BigDecimal("11.5"), 2, SupportedLanguage.ENGLISH))
  }

  @Test
  fun utc_conversion_supports_all_three_indonesian_timezones() {
    // 2026-12-28 02:00:00 UTC -> 09:00 WIB, 10:00 WITA, 11:00 WIT
    val utcEpoch = 1798423200L
    val wib = IndonesianLocalization.formatUtcDateTime(utcEpoch, IndonesianTimezone.WIB, SupportedLanguage.INDONESIAN)
    val wita = IndonesianLocalization.formatUtcDateTime(utcEpoch, IndonesianTimezone.WITA, SupportedLanguage.INDONESIAN)
    val wit = IndonesianLocalization.formatUtcDateTime(utcEpoch, IndonesianTimezone.WIT, SupportedLanguage.INDONESIAN)

    assertTrue("Expected 09:00 WIB, got $wib", wib.contains("09:00") && wib.endsWith("WIB"))
    assertTrue("Expected 10:00 WITA, got $wita", wita.contains("10:00") && wita.endsWith("WITA"))
    assertTrue("Expected 11:00 WIT, got $wit", wit.contains("11:00") && wit.endsWith("WIT"))
  }

  @Test
  fun localization_precedence_isolates_branches_and_tenants() {
    val tenantA = TenantLocalizationConfig("tenant-a", SupportedLanguage.INDONESIAN, IndonesianTimezone.WIB, "IDR")
    val branchMakassar = BranchLocalizationOverride("tenant-a", "br-mks", IndonesianTimezone.WITA, setOf(1, 2, 3, 4, 5, 6))
    val foreignBranch = BranchLocalizationOverride("tenant-b", "br-jyp", IndonesianTimezone.WIT, setOf(1, 2, 3, 4))

    val resolvedBranch = IndonesianLocalization.resolve(tenantA, branchMakassar, SupportedLanguage.ENGLISH)
    assertEquals(IndonesianTimezone.WITA, resolvedBranch.timezone)
    assertEquals(SupportedLanguage.ENGLISH, resolvedBranch.language)
    assertEquals(setOf(1, 2, 3, 4, 5, 6), resolvedBranch.weeklyWorkingDays)

    // Foreign tenant branch override MUST be ignored
    val isolated = IndonesianLocalization.resolve(tenantA, foreignBranch)
    assertEquals(IndonesianTimezone.WIB, isolated.timezone)
    assertEquals(SupportedLanguage.INDONESIAN, isolated.language)
  }

  @Test
  fun work_calendar_treats_cuti_bersama_as_optional_and_isolates_branch_holidays() {
    val entries =
      listOf(
        WorkCalendarEntry("h1", null, null, 2026, "2026-08-17", "Hari Kemerdekaan", HolidayEntryType.NATIONAL_HOLIDAY, "SKB (Ref)", HolidayVerificationStatus.PENDING_VERIFICATION),
        WorkCalendarEntry("h2", null, null, 2026, "2026-03-23", "Cuti Bersama", HolidayEntryType.CUTI_BERSAMA, "SKB (Ref)", HolidayVerificationStatus.PENDING_VERIFICATION),
        WorkCalendarEntry("h3", "tenant-a", "br-bali", 2026, "2026-05-01", "Libur Lokal Cabang Bali", HolidayEntryType.BRANCH_HOLIDAY, "Memo Internal"),
      )

    assertTrue(IndonesianLocalization.isHolidayForBranch("2026-08-17", "tenant-a", "br-jkt", CutiBersamaPolicy.TENANT_OPTIONAL, entries))
    // Cuti bersama NOT mandatory under TENANT_OPTIONAL
    assertFalse(IndonesianLocalization.isHolidayForBranch("2026-03-23", "tenant-a", "br-jkt", CutiBersamaPolicy.TENANT_OPTIONAL, entries))
    assertTrue(IndonesianLocalization.isHolidayForBranch("2026-03-23", "tenant-a", "br-jkt", CutiBersamaPolicy.DEDUCT_ANNUAL_LEAVE, entries))
    // Branch-specific holiday applies ONLY to matching tenant & branch
    assertTrue(IndonesianLocalization.isHolidayForBranch("2026-05-01", "tenant-a", "br-bali", CutiBersamaPolicy.TENANT_OPTIONAL, entries))
    assertFalse(IndonesianLocalization.isHolidayForBranch("2026-05-01", "tenant-a", "br-jkt", CutiBersamaPolicy.TENANT_OPTIONAL, entries))
    assertFalse(IndonesianLocalization.isHolidayForBranch("2026-05-01", "tenant-b", "br-bali", CutiBersamaPolicy.TENANT_OPTIONAL, entries))
  }

  @Test
  fun twelve_employment_document_templates_default_to_unapproved_drafts() {
    val templates = IndonesianLocalization.defaultDocumentTemplates("tenant-nex-demo")
    assertEquals(12, EmploymentDocType.entries.size)
    assertEquals(12, templates.size)
    assertTrue(templates.all { !it.isLegallyApproved && it.legalReviewNote.contains("wajib ditinjau") })
  }

  @Test
  fun payroll_pph21_bpjs_thr_and_overtime_produce_deterministic_results() {
    // TER A lookup
    assertEquals(BigDecimal("0.00"), PayrollCalculationEngine.lookupTerPercent(TerCategory.A, BigDecimal("5400000")))
    assertEquals(BigDecimal("2.00"), PayrollCalculationEngine.lookupTerPercent(TerCategory.A, BigDecimal("10000000")))

    // BPJS caps enforced & rule clearly marked not yet legally verified for production
    assertFalse(PayrollCalculationEngine.defaultBpjsRule2026.isVerifiedForProduction)
    val profile =
      EmployeePayrollProfile(
        id = "pp-1",
        tenantId = "tenant-nex-demo",
        branchId = "br-1",
        departmentId = "dept-1",
        employeeId = "emp-syn-1",
        employeeCode = "SYN-001",
        employeeName = "Pegawai Sintetis",
        departmentName = "Operasional",
        branchName = "Jakarta HQ",
        salaryGrade = "G3",
        salaryStructureName = "Struktur Tetap",
        salaryType = "Monthly",
        basicSalary = BigDecimal("15000000"),
        fixedAllowance = BigDecimal("2000000"),
        variableAllowances = BigDecimal.ZERO,
        effectiveDateIso = "2026-01-01",
        paymentFrequency = PayrollFrequency.MONTHLY,
        payrollGroup = "Staff Tetap",
        isPermanentEmployee = true,
        monthsOfService = 24,
        isActive = true,
        rawNpwp = "012345678901234",
        ptkpStatus = PtkpStatus.TK0,
        taxMethod = TaxMethod.GROSS,
        taxVerified = true,
        bpjsKesEnrolled = true,
        bpjsTkJhtEnrolled = true,
        bpjsTkJpEnrolled = true,
        bpjsTkJkkRatePercent = BigDecimal("0.24"),
        bpjsTkJkmEnrolled = true,
        bpjsVerified = true,
        bankName = "Bank Demo",
        rawAccountNumber = "1234567890",
        accountHolderName = "Pegawai Sintetis",
        bankVerified = true,
      )
    val bpjs = PayrollCalculationEngine.calculateBpjs(profile)
    // Kes capped at 12,000,000 -> 1% = 120,000 employee, 4% = 480,000 employer
    assertEquals(BigDecimal("120000"), bpjs.kesEmployee)
    assertEquals(BigDecimal("480000"), bpjs.kesEmployer)

    // THR proration
    val (ineligible, zeroAmt, _) = PayrollCalculationEngine.calculateThr(BigDecimal("6000000"), 0)
    assertFalse(ineligible)
    assertEquals(BigDecimal.ZERO, zeroAmt)
    val (eligibleHalf, halfAmt, _) = PayrollCalculationEngine.calculateThr(BigDecimal("6000000"), 6)
    assertTrue(eligibleHalf)
    assertEquals(BigDecimal("3000000"), halfAmt)
    val (_, fullAmt, _) = PayrollCalculationEngine.calculateThr(BigDecimal("6000000"), 14)
    assertEquals(BigDecimal("6000000"), fullAmt)

    // Overtime ignores unapproved entries
    val (otAmt, _) =
      PayrollCalculationEngine.calculateOvertimePay(
        basicSalary = BigDecimal("17300000"),
        fixedAllowance = BigDecimal.ZERO,
        items =
          listOf(
            OvertimeInput("ot-1", "emp-syn-1", "2026-12-01", OvertimeDayCategory.WORKDAY, BigDecimal("2"), isApproved = true),
            OvertimeInput("ot-2", "emp-syn-1", "2026-12-02", OvertimeDayCategory.WORKDAY, BigDecimal("5"), isApproved = false),
          ),
      )
    // 17,300,000 / 173 = 100,000/hr; 2h workday = 1*1.5 + 1*2.0 = 3.5x -> 350,000
    assertEquals(BigDecimal("350000"), otAmt)
  }

  @Test
  fun payroll_components_screen_masks_bank_and_npwp_and_regulatory_register_is_honest() {
    assertEquals("******7890", PayrollCalculationEngine.maskBankAccount("1234567890"))
    assertEquals("01.***.***.*-234", PayrollCalculationEngine.maskNpwp("012345678901234"))

    val screenCandidates =
      listOf(
        File("src/main/java/com/example/feature/payroll/components/presentation/PayrollComponentsScreen.kt"),
        File("app/src/main/java/com/example/feature/payroll/components/presentation/PayrollComponentsScreen.kt"),
      )
    val screenFile = screenCandidates.firstOrNull { it.exists() }
    assertNotNull(screenFile)
    val src = screenFile!!.readText()
    assertTrue(src.contains("PayrollCalculationEngine.maskBankAccount"))
    assertTrue(src.contains("PayrollCalculationEngine.maskNpwp"))
    assertFalse(src.contains("\${p.rawAccountNumber ?:"))
    assertFalse(src.contains("\${p.rawNpwp ?:"))

    assertTrue(IndonesianLocalization.ruleSourceRegister.size >= 5)
    assertTrue(IndonesianLocalization.ruleSourceRegister.all { !it.isVerifiedForProductionFiling })
    assertTrue(IndonesianLocalization.regulatoryDisclaimer(isAiGenerated = true).contains("BUKAN keputusan hukum"))
  }

  @Test
  fun phase10g_sql_migration_has_tables_triggers_rls_and_hardened_rpc() {
    val candidates =
      listOf(
        File("supabase/migrations/20261228_phase10g_indonesian_readiness.sql"),
        File("app/supabase/migrations/20261228_phase10g_indonesian_readiness.sql"),
      )
    val sqlFile = candidates.firstOrNull { it.exists() }
    assertNotNull(sqlFile)
    val sql = sqlFile!!.readText()

    listOf(
      "tenant_localization_settings",
      "branch_localization_overrides",
      "indonesian_public_holiday_entries",
      "employment_document_templates",
      "generated_employment_documents",
    ).forEach { tbl ->
      assertTrue("Missing table $tbl", sql.contains("CREATE TABLE IF NOT EXISTS public.$tbl"))
    }
    assertTrue(sql.contains("trg_protect_issued_employment_docs"))
    assertTrue(sql.contains("rpc_upsert_tenant_localization"))
    assertTrue(sql.contains("PLATFORM_SUPER_ADMIN"))
    assertTrue(sql.contains("TO authenticated, service_role"))
    assertFalse(sql.contains("TO anon"))

    val lines = sql.lines()
    lines.forEachIndexed { idx, line ->
      if (line.trimStart().startsWith("CREATE POLICY ")) {
        val prev = if (idx > 0) lines[idx - 1].trim() else ""
        assertTrue("Policy at line ${idx + 1} missing DROP POLICY IF EXISTS", prev.startsWith("DROP POLICY IF EXISTS "))
      }
    }
  }
}
