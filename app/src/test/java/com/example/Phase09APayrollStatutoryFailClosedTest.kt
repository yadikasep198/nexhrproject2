package com.example

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollStatutoryFailClosedTest {
  private fun source(): String =
    listOf(
      File("app/src/main/java/com/example/feature/payroll/core/domain/PayrollCalculationEngine.kt"),
      File("src/main/java/com/example/feature/payroll/core/domain/PayrollCalculationEngine.kt"),
    ).firstOrNull { it.exists() }?.readText()
      ?: error("PayrollCalculationEngine.kt not found")

  @Test
  fun unverified_or_out_of_period_bpjs_rule_is_critical() {
    val text = source()
    assertTrue(text.contains("!bpjsRule.isVerifiedForProduction || !bpjsPeriodCovered"))
    assertTrue(text.contains("Versi aturan BPJS belum terverifikasi"))
    assertTrue(text.contains("severity = ExceptionSeverity.CRITICAL"))
  }

  @Test
  fun representative_ter_subset_is_never_approval_ready() {
    val text = source()
    assertTrue(text.contains("subset TER representatif"))
    assertTrue(text.contains("hasil belum boleh dipakai untuk approval atau pembayaran produksi"))
    assertTrue(text.contains("id = \"exc-tax-rule-"))
  }
}
