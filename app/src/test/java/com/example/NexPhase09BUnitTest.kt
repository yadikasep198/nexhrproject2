package com.example

import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.payroll.core.domain.AttendanceSnapshotInput
import com.example.feature.payroll.core.domain.EmployeePayrollProfile
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.OvertimeInput
import com.example.feature.payroll.core.domain.PayrollFrequency
import com.example.feature.payroll.core.domain.PayrollPeriod
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.core.domain.PtkpStatus
import com.example.feature.payroll.core.domain.ReimbursementClaim
import com.example.feature.payroll.core.domain.TaxMethod
import com.example.feature.payroll.explainability.core.data.PreviewPayrollExplainabilityRepository
import com.example.feature.payroll.explainability.core.domain.AdditionalComponentInputs
import com.example.feature.payroll.explainability.core.domain.AiPayrollExplanationResult
import com.example.feature.payroll.explainability.core.domain.ExplainabilityContext
import com.example.feature.payroll.explainability.core.domain.ExplainabilityPermissions
import com.example.feature.payroll.explainability.core.domain.ExplanationStatus
import com.example.feature.payroll.explainability.core.domain.MonetaryPolicy
import com.example.feature.payroll.explainability.core.domain.PayrollExplainabilityEngine
import com.example.feature.payroll.explainability.core.domain.PayrollSimulationScenarioInput
import com.example.feature.payroll.explainability.core.domain.UnavailablePayrollAiExplanationService
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase09BUnitTest {

  private val tenantId = AttendancePreviewSeed.TENANT_ID

  private fun samplePeriod(id: String = "per-2026-12", month: Int = 12, locked: Boolean = false) =
    PayrollPeriod(id, tenantId, "comp-1", null, "Semua", "Periode $id", PayrollFrequency.MONTHLY, "2026-$month-01", "2026-$month-28", "2026-$month-20", "2026-$month-25", month, if (locked) PayrollStatus.LOCKED else PayrollStatus.PENDING_APPROVAL, locked, "now")

  private fun sampleProfile(
    empId: String = "emp-1",
    basic: BigDecimal = BigDecimal("6000000"),
    fixed: BigDecimal = BigDecimal("1000000"),
    months: Int = 18,
    bpjsKes: Boolean = true,
  ) = EmployeePayrollProfile(
    id = "pp-$empId",
    tenantId = tenantId,
    branchId = "wp-1",
    departmentId = "dept-1",
    employeeId = empId,
    employeeCode = "EMP-01",
    employeeName = "Test Employee",
    departmentName = "Engineering",
    branchName = "HQ",
    salaryGrade = "P3",
    salaryStructureName = "Std",
    salaryType = "Monthly",
    basicSalary = basic,
    fixedAllowance = fixed,
    variableAllowances = BigDecimal.ZERO,
    effectiveDateIso = "2026-01-01",
    paymentFrequency = PayrollFrequency.MONTHLY,
    payrollGroup = "Staff",
    isPermanentEmployee = true,
    monthsOfService = months,
    isActive = true,
    rawNpwp = "091234567891000",
    ptkpStatus = PtkpStatus.TK0,
    taxMethod = TaxMethod.GROSS,
    taxVerified = true,
    bpjsKesEnrolled = bpjsKes,
    bpjsTkJhtEnrolled = true,
    bpjsTkJpEnrolled = true,
    bpjsTkJkkRatePercent = BigDecimal("0.24"),
    bpjsTkJkmEnrolled = true,
    bpjsVerified = true,
    bankName = "BCA",
    rawAccountNumber = "1234567890",
    accountHolderName = "Test",
    bankVerified = true,
  )

  @Test
  fun monetaryPolicy_roundingBoundariesAndOverflowGuard() {
    assertEquals(BigDecimal("101"), MonetaryPolicy.normalizeFinal(BigDecimal("100.50")))
    assertEquals(BigDecimal("100"), MonetaryPolicy.normalizeFinal(BigDecimal("100.49")))
    assertEquals(BigDecimal("0"), MonetaryPolicy.normalizeNonNegative(BigDecimal("-500")))
    assertEquals(BigDecimal("12345000"), MonetaryPolicy.roundPkpDown(BigDecimal("12345999")))
    assertEquals(BigDecimal("0"), MonetaryPolicy.roundPkpDown(BigDecimal("-100")))
    var threw = false
    try {
      MonetaryPolicy.normalizeFinal(BigDecimal("999999999999999999"))
    } catch (_: IllegalArgumentException) {
      threw = true
    }
    assertTrue("Expected overflow guard exception", threw)
  }

  @Test
  fun componentTraces_prorationOvertimeAndNonTaxReimbursement() {
    val period = samplePeriod(month = 11, locked = true)
    val profile = sampleProfile(basic = BigDecimal("6000000"), fixed = BigDecimal("0"))
    val att = AttendanceSnapshotInput("emp-1", period.id, 22, 20, 0, 0, 0)
    val ots = listOf(
      OvertimeInput("ot-1", "emp-1", "2026-11-10", OvertimeDayCategory.WORKDAY, BigDecimal("2"), true),
      OvertimeInput("ot-2", "emp-1", "2026-11-11", OvertimeDayCategory.WORKDAY, BigDecimal("5"), false), // ignored
    )
    val reimbs = listOf(ReimbursementClaim("r-1", tenantId, "emp-1", "Test", "Transport", "Dinas", BigDecimal("250000"), "private/r1.pdf", "2026-11-12", "APPROVED", "INCLUDED_IN_PAYROLL"))
    val extras = AdditionalComponentInputs(eligibleWorkingDays = 20, mealAllowance = BigDecimal("300000"), bonusAmount = BigDecimal("500000"))

    val bundle = PayrollExplainabilityEngine.buildEmployeeTraceBundle(period, profile, att, ots, reimbs, extras)
    val basicTrace = bundle.componentTraces.first { it.componentCode == "BASIC" }
    // 6,000,000 * 20 / 22 = 5,454,545.45 -> 5,454,545
    assertEquals(BigDecimal("5454545"), basicTrace.finalAmount)
    assertTrue(basicTrace.isReadOnlyHistorical)
    assertNotNull(PayrollExplainabilityEngine.validateTraceEditBlocked(bundle))

    val otTrace = bundle.componentTraces.first { it.componentCode == "OVERTIME" }
    assertEquals("1", otTrace.inputValues["approved_items"])
    assertEquals("1", otTrace.inputValues["unapproved_ignored"])

    val reimbTrace = bundle.componentTraces.first { it.componentCode == "REIMB" }
    assertFalse(reimbTrace.isTaxable)
    assertEquals(BigDecimal("250000"), reimbTrace.finalAmount)
    assertEquals(BigDecimal("300000"), bundle.componentTraces.first { it.componentCode == "ALLOW_MEAL" }.finalAmount)
    assertEquals(BigDecimal("500000"), bundle.componentTraces.first { it.componentCode == "BONUS" }.finalAmount)
  }

  @Test
  fun taxExplainability_terAndYearEndReconciliationAndYearTransition() {
    val profile = sampleProfile(basic = BigDecimal("14000000"), fixed = BigDecimal("3000000"))
    val novBundle = PayrollExplainabilityEngine.buildEmployeeTraceBundle(samplePeriod("per-2026-11", 11), profile, null, emptyList(), emptyList())
    assertTrue(novBundle.taxBreakdown.methodLabel.contains("TER"))
    assertNull(novBundle.taxBreakdown.annualGross)

    val decBundle = PayrollExplainabilityEngine.buildEmployeeTraceBundle(samplePeriod("per-2026-12", 12), profile, null, emptyList(), emptyList(), ytdTaxWithheldBefore = BigDecimal("10000000"))
    assertTrue(decBundle.taxBreakdown.methodLabel.contains("Pasal 17"))
    assertNotNull(decBundle.taxBreakdown.pkpRoundedDown)
    assertEquals(BigDecimal.ZERO, decBundle.taxBreakdown.pkpRoundedDown!!.remainder(BigDecimal("1000")))

    // Year transition: Jan 2027 resets to TER monthly
    val janBundle = PayrollExplainabilityEngine.buildEmployeeTraceBundle(samplePeriod("per-2027-01", 1), profile, null, emptyList(), emptyList())
    assertTrue(janBundle.taxBreakdown.methodLabel.contains("TER"))
    assertEquals(1, janBundle.taxBreakdown.taxMonth)
  }

  @Test
  fun bpjsAndThrExplainability_capsEnrollmentAndEligibility() {
    val highEarner = sampleProfile(basic = BigDecimal("15000000"), fixed = BigDecimal("5000000"), bpjsKes = false)
    val bpjs = PayrollExplainabilityEngine.buildBpjsProgramTraces(highEarner)
    val kes = bpjs.first { it.programCode == "BPJS_KES" }
    val jp = bpjs.first { it.programCode == "BPJS_TK_JP" }
    assertFalse(kes.isEnrolled)
    assertEquals(BigDecimal("0"), kes.employeeAmount)
    assertEquals(BigDecimal("11086300"), jp.appliedBase)

    assertFalse(PayrollExplainabilityEngine.buildThrExplainability("e1", "A", 0, "PKWT", BigDecimal("6000000")).isEligible)
    assertEquals(BigDecimal("3000000"), PayrollExplainabilityEngine.buildThrExplainability("e1", "A", 6, "PKWT", BigDecimal("6000000")).thrAmount)
    assertEquals(BigDecimal("6000000"), PayrollExplainabilityEngine.buildThrExplainability("e1", "A", 12, "PKWTT", BigDecimal("6000000")).thrAmount)
  }

  @Test
  fun reproducibility_identicalSnapshotHashAndNetSalary() {
    val period = samplePeriod("per-2026-11", 11, locked = true)
    val profile = sampleProfile()
    val b1 = PayrollExplainabilityEngine.buildEmployeeTraceBundle(period, profile, null, emptyList(), emptyList())
    val b2 = PayrollExplainabilityEngine.buildEmployeeTraceBundle(period, profile, null, emptyList(), emptyList())
    assertTrue(PayrollExplainabilityEngine.verifyReproducibility(b1, b2))
    val b3 = PayrollExplainabilityEngine.buildEmployeeTraceBundle(period, profile.copy(basicSalary = BigDecimal("6500000")), null, emptyList(), emptyList())
    assertFalse(PayrollExplainabilityEngine.verifyReproducibility(b1, b3))
  }

  @Test
  fun simulation_isIsolatedFromFinalizedPayroll() {
    val period = samplePeriod("per-2026-12", 12, locked = true)
    val profile = sampleProfile(basic = BigDecimal("10000000"), fixed = BigDecimal("2000000"))
    val baseline = PayrollExplainabilityEngine.buildEmployeeTraceBundle(period, profile, null, emptyList(), emptyList())
    val sim = PayrollExplainabilityEngine.simulateScenario(
      simulationId = "sim-1",
      scenario = PayrollSimulationScenarioInput("Bonus & Lembur", profile.employeeId, bonusAmountOverride = BigDecimal("2000000"), extraOvertimeHours = BigDecimal("3")),
      period = period,
      baselineProfile = profile,
      baselineAttendance = null,
      baselineOvertimes = emptyList(),
      reimbursements = emptyList(),
    )
    assertTrue(sim.isSimulationOnly)
    assertTrue(sim.traceBundle.isSimulationOnly)
    assertTrue(sim.netDelta.signum() > 0)
    assertEquals(baseline.netSalary, sim.baselineNet)
    assertTrue(baseline.isFinalizedImmutable)
  }

  @Test
  fun varianceAnalysis_unidentifiedCauseFallbackWhenNoEvidence() {
    val p1 = samplePeriod("per-1", 10, locked = true)
    val p2 = samplePeriod("per-2", 11, locked = true)
    val baseProfile = sampleProfile(basic = BigDecimal("8000000"), fixed = BigDecimal("0"))
    val b1 = PayrollExplainabilityEngine.buildEmployeeTraceBundle(p1, baseProfile, null, emptyList(), emptyList())
    // Changed basic salary WITHOUT setting hasSalaryAdjustment metadata -> honest fallback required
    val b2 = PayrollExplainabilityEngine.buildEmployeeTraceBundle(p2, baseProfile.copy(basicSalary = BigDecimal("9000000")), null, emptyList(), emptyList())
    val report = PayrollExplainabilityEngine.analyzeVariance(b1, b2)
    val grossItem = report.items.first { it.metricCode == "GROSS" }
    assertEquals(ExplanationStatus.UNIDENTIFIED_CAUSE, grossItem.explanationStatus)
    assertTrue(grossItem.supportedReasons.contains("Penyebab belum teridentifikasi"))
  }

  @Test
  fun integration_idempotencyCorrectionAndHonestAiBlocked() = runTest {
    val repo = PreviewPayrollExplainabilityRepository(tenantId)
    val payrollCtx = ExplainabilityContext(tenantId, "PT Nusantara", "emp-pay-1", "Hendra", NexRole.PAYROLL_ADMIN)

    val s1 = repo.submitIdempotentSnapshot(payrollCtx, "emp-preview-0142", "per-2026-12", "idem-key-1").getOrThrow()
    val s2 = repo.submitIdempotentSnapshot(payrollCtx, "emp-preview-0142", "per-2026-12", "idem-key-1").getOrThrow()
    assertEquals(s1.inputSnapshotHash, s2.inputSnapshotHash)
    assertEquals(s1.idempotencyKey, s2.idempotencyKey)

    val corrMsg = repo.submitTraceCorrectionRequest(payrollCtx, s1.runId, "Koreksi lembur disetujui terlambat").getOrThrow()
    assertTrue(corrMsg.contains("tetap utuh"))

    val ai = UnavailablePayrollAiExplanationService()
    val aiRes = ai.explainTraceBundle(payrollCtx, s1, "Kenapa turun?")
    assertTrue(aiRes is AiPayrollExplanationResult.Blocked)
  }

  @Test
  fun security_tenantIsolationAndRolePermissionMatrix() = runTest {
    val repo = PreviewPayrollExplainabilityRepository(tenantId)
    val empCtx = ExplainabilityContext(tenantId, "PT Nusantara", "emp-preview-0142", "Budi", NexRole.EMPLOYEE)
    val otherTenantCtx = ExplainabilityContext("tenant-other-999", "PT Lain", "emp-other-999", "X", NexRole.PAYROLL_ADMIN)
    val supCtx = ExplainabilityContext(tenantId, "PT Nusantara", "emp-sup-siti", "Siti", NexRole.SUPERVISOR)
    val financeCtx = ExplainabilityContext(tenantId, "PT Nusantara", "emp-fin-1", "Rina", NexRole.FINANCE)
    val adminCtx = ExplainabilityContext(tenantId, "PT Nusantara", "emp-pay-1", "Hendra", NexRole.PAYROLL_ADMIN)

    // Employee can view own, blocked from Siti's trace
    assertTrue(repo.getCurrentTraceBundle(empCtx, "emp-preview-0142").isSuccess)
    assertTrue(repo.getCurrentTraceBundle(empCtx, "emp-sup-siti").isFailure)

    // Cross-tenant strictly blocked
    assertTrue(repo.getCurrentTraceBundle(otherTenantCtx, "emp-preview-0142").isFailure)

    // Supervisor has NO team salary trace access
    assertTrue(repo.getCurrentTraceBundle(supCtx, "emp-preview-0142").isFailure)

    // Export restricted to FINANCE; rule management restricted to PAYROLL_ADMIN
    assertFalse(adminCtx.canExportTrace())
    assertTrue(repo.requestExportTrace(adminCtx, "CSV").isFailure)
    assertTrue(financeCtx.canExportTrace())
    assertTrue(repo.requestExportTrace(financeCtx, "CSV").getOrThrow().contains("BLOCKED"))
    assertTrue(adminCtx.canManageRules())
    assertFalse(financeCtx.canManageRules())
    assertTrue(ExplainabilityPermissions.permissionsForRole(NexRole.PLATFORM_SUPER_ADMIN).isEmpty())
  }
}
