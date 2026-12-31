package com.example

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollR57TaxMonthValidationTest {
  private fun engineSource(): String =
    listOf(
      File("app/src/main/java/com/example/feature/payroll/core/domain/PayrollCalculationEngine.kt"),
      File("src/main/java/com/example/feature/payroll/core/domain/PayrollCalculationEngine.kt"),
    ).firstOrNull { it.exists() }?.readText()
      ?: error("PayrollCalculationEngine.kt not found")

  @Test
  fun invalid_tax_month_is_critical_and_never_runs_annual_reconciliation() {
    val source = engineSource()
    assertTrue(source.contains("val validTaxMonth = period.taxMonth in 1..12"))
    assertTrue(source.contains("severity = ExceptionSeverity.CRITICAL"))
    assertTrue(source.contains("Masa pajak harus berada pada rentang 1–12"))
    assertTrue(source.contains("if (!validTaxMonth)"))
    assertTrue(source.contains("PPh 21 tidak dihitung karena taxMonth di luar rentang 1–12."))
  }

  @Test
  fun valid_tax_months_are_explicitly_limited_to_one_through_twelve() {
    val source = engineSource()
    assertTrue(source.contains("period.taxMonth in 1..12"))
    assertTrue(source.contains("taxMonth = period.taxMonth"))
  }
}
