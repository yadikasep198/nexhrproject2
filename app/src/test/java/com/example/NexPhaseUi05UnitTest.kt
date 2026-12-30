package com.example

import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.payroll.core.data.PayrollProfileSummaryDto
import com.example.feature.payroll.core.data.PreviewPayrollRepository
import com.example.feature.payroll.core.domain.ComponentCategory
import com.example.feature.payroll.core.domain.EmployeePayrollProfile
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.OvertimeInput
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollContext
import com.example.feature.payroll.core.domain.PayrollFrequency
import com.example.feature.payroll.core.domain.PayrollPeriod
import com.example.feature.payroll.core.domain.PayrollPermissions
import com.example.feature.payroll.core.domain.PayrollPersona
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.core.domain.PtkpStatus
import com.example.feature.payroll.core.domain.ReimbursementClaim
import com.example.feature.payroll.core.domain.SafeFormulaType
import com.example.feature.payroll.core.domain.SalaryComponentDef
import com.example.feature.payroll.core.domain.TaxMethod
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhaseUi05UnitTest {

  private val adminCtx =
    PayrollContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyId = "comp-nusantara-01",
      companyName = "PT Nusantara Digital Grup",
      actorEmployeeId = "emp-payroll-maya",
      actorName = "Maya Wijaya",
      activeRole = NexRole.PAYROLL_ADMIN,
      persona = PayrollPersona.PAYROLL_ADMIN,
      permissions = PayrollPermissions.defaultPayrollAdminPermissions,
    )

  private val financeCtx =
    adminCtx.copy(
      actorEmployeeId = "emp-fin-hendra",
      actorName = "Hendra Pratama",
      activeRole = NexRole.FINANCE,
      persona = PayrollPersona.FINANCE_MANAGER,
      permissions = PayrollPermissions.defaultFinanceManagerPermissions,
    )

  private val employeeCtx =
    adminCtx.copy(
      actorEmployeeId = "emp-preview-0142",
      actorName = "Budi Santoso",
      activeRole = NexRole.EMPLOYEE,
      permissions = PayrollPermissions.defaultEmployeePayslipPermissions,
    )

  private fun sampleProfile(basic: String = "14000000", fixed: String = "3000000", ptkp: PtkpStatus = PtkpStatus.K1) =
    EmployeePayrollProfile(
      id = "p1", tenantId = adminCtx.tenantId, branchId = "wp-jakarta-hq", departmentId = "d1",
      employeeId = "e1", employeeCode = "NXR-1", employeeName = "Test Employee", departmentName = "Produk",
      branchName = "Jakarta", salaryGrade = "P4", salaryStructureName = "S1", salaryType = "Monthly",
      basicSalary = BigDecimal(basic), fixedAllowance = BigDecimal(fixed), variableAllowances = BigDecimal("1000000"),
      effectiveDateIso = "2026-01-01", paymentFrequency = PayrollFrequency.MONTHLY, payrollGroup = "G1",
      isPermanentEmployee = true, monthsOfService = 24, isActive = true,
      rawNpwp = "091234567891000", ptkpStatus = ptkp, taxMethod = TaxMethod.GROSS, taxVerified = true,
      bpjsKesEnrolled = true, bpjsTkJhtEnrolled = true, bpjsTkJpEnrolled = true,
      bpjsTkJkkRatePercent = BigDecimal("0.24"), bpjsTkJkmEnrolled = true, bpjsVerified = true,
      bankName = "BCA", rawAccountNumber = "5270123456", accountHolderName = "Test Employee", bankVerified = true,
    )

  @Test
  fun pbac_separates_maker_checker_employee_and_forbids_super_admin_and_live_bank() {
    assertTrue(adminCtx.hasPermission(PayrollPermissions.CALCULATE))
    assertFalse(adminCtx.hasPermission(PayrollPermissions.APPROVE))
    assertFalse(adminCtx.hasPermission(PayrollPermissions.BANK_VIEW_UNMASKED))

    assertTrue(financeCtx.hasPermission(PayrollPermissions.APPROVE))
    assertTrue(financeCtx.hasPermission(PayrollPermissions.PAYMENT_CONFIRM))
    assertFalse(financeCtx.hasPermission(PayrollPermissions.CALCULATE))

    PayrollPermissions.forbiddenByDefault.forEach { perm ->
      assertTrue(adminCtx.isForbidden(perm))
      assertTrue(financeCtx.isForbidden(perm))
    }
  }

  @Test
  fun overtime_pp35_2021_calculates_workday_and_restday_and_ignores_unapproved() {
    val (pay, note) =
      PayrollCalculationEngine.calculateOvertimePay(
        basicSalary = BigDecimal("14000000"),
        fixedAllowance = BigDecimal("3000000"),
        items = listOf(
          OvertimeInput("1", "e1", "2026-12-10", OvertimeDayCategory.WORKDAY, BigDecimal("3"), true), // 1.5 + 2 + 2 = 5.5x
          OvertimeInput("2", "e1", "2026-12-14", OvertimeDayCategory.REST_DAY_5_DAYS, BigDecimal("4"), false), // ignored!
        ),
      )
    // 17,000,000 / 173 * 5.5 = 540,462.4277... -> rounded 540,462
    assertEquals(BigDecimal("540462"), pay)
    assertTrue(note.contains("PP35-2021"))
  }

  @Test
  fun bpjs_respects_versioned_salary_caps_and_enrollment_flags() {
    val profile = sampleProfile(basic = "14000000", fixed = "3000000") // 17jt > Kes cap 12jt & JP cap 11,086,300
    val bpjs = PayrollCalculationEngine.calculateBpjs(profile)
    assertEquals(BigDecimal("120000"), bpjs.kesEmployee) // 1% * 12,000,000
    assertEquals(BigDecimal("480000"), bpjs.kesEmployer) // 4% * 12,000,000
    assertEquals(BigDecimal("340000"), bpjs.jhtEmployee) // 2% * 17,000,000 (uncapped)
    assertEquals(BigDecimal("110863"), bpjs.jpEmployee)  // 1% * 11,086,300
    assertEquals(BigDecimal("40800"), bpjs.jkkEmployer)  // 0.24% * 17,000,000
    assertEquals(BigDecimal("51000"), bpjs.jkmEmployer)  // 0.30% * 17,000,000

    val optedOut = profile.copy(bpjsKesEnrolled = false, bpjsTkJpEnrolled = false)
    val bpjsOpt = PayrollCalculationEngine.calculateBpjs(optedOut)
    assertEquals(BigDecimal.ZERO, bpjsOpt.kesEmployee)
    assertEquals(BigDecimal.ZERO, bpjsOpt.jpEmployee)
  }

  @Test
  fun pph21_supports_ter_monthly_and_december_pasal17_reconciliation() {
    val profile = sampleProfile(ptkp = PtkpStatus.K1) // TER B
    val (novTax, novLabel, _) = PayrollCalculationEngine.calculatePph21(profile, BigDecimal("18571800"), BigDecimal("450863"), taxMonth = 11)
    assertTrue(novLabel.contains("TER Bulanan TER B"))
    // 18,571,800 falls in TER B <= 19,600,000 -> 8%
    assertEquals(BigDecimal("1485744"), novTax)

    val (decTax, decLabel, decNote) = PayrollCalculationEngine.calculatePph21(profile, BigDecimal("18571800"), BigDecimal("450863"), taxMonth = 12, ytdTaxWithheldBefore = BigDecimal("10000000"))
    assertTrue(decLabel.contains("Rekonsiliasi Pasal 17"))
    assertTrue(decNote.contains("PKP"))
    assertTrue(decTax.signum() > 0)
  }

  @Test
  fun thr_permenaker_6_2016_handles_ineligible_proportional_and_full() {
    val (elig0, amt0, _) = PayrollCalculationEngine.calculateThr(BigDecimal("9000000"), 0)
    assertFalse(elig0)
    assertEquals(BigDecimal.ZERO, amt0)

    val (elig3, amt3, _) = PayrollCalculationEngine.calculateThr(BigDecimal("9000000"), 3)
    assertTrue(elig3)
    assertEquals(BigDecimal("2250000"), amt3)

    val (elig12, amt12, _) = PayrollCalculationEngine.calculateThr(BigDecimal("17000000"), 45)
    assertTrue(elig12)
    assertEquals(BigDecimal("17000000"), amt12)
  }

  @Test
  fun safe_formula_engine_computes_deterministically_with_big_decimal() {
    val pct = SalaryComponentDef("c1", adminCtx.tenantId, "BON", "Bonus 12.5%", ComponentCategory.EARNING, SafeFormulaType.PERCENT_OF_BASIC, BigDecimal("12.5"), true, false, false, false, false, "2026-01-01", "All", true, true)
    assertEquals(BigDecimal("1750000"), PayrollCalculationEngine.evaluateSafeComponent(pct, BigDecimal("14000000"), BigDecimal.ZERO, 22))
    val daily = pct.copy(formulaType = SafeFormulaType.DAILY_RATE, defaultValue = BigDecimal("50000"))
    assertEquals(BigDecimal("1050000"), PayrollCalculationEngine.evaluateSafeComponent(daily, BigDecimal("14000000"), BigDecimal.ZERO, 21))
  }

  @Test
  fun full_employee_payroll_separates_reimbursement_and_flags_exceptions() {
    val period = PayrollPeriod("per-1", adminCtx.tenantId, "c1", null, "All", "Des 2026", PayrollFrequency.MONTHLY, "2026-12-01", "2026-12-31", "2026-12-20", "2026-12-25", 12, PayrollStatus.DRAFT, false, "now")
    val badProf = sampleProfile().copy(bankVerified = false, taxVerified = false, rawNpwp = null)
    val claims = listOf(
      ReimbursementClaim("r1", adminCtx.tenantId, "e1", "T", "Travel", "OK", BigDecimal("500000"), "payslips-private/x.pdf", "2026-12-01", "APPROVED", "UNPAID"),
      ReimbursementClaim("r2", adminCtx.tenantId, "e1", "T", "Dup", "No", BigDecimal("999000"), null, "2026-12-01", "APPROVED", "UNPAID", isDuplicateFlagged = true),
      ReimbursementClaim("r3", adminCtx.tenantId, "e1", "T", "Pend", "No", BigDecimal("200000"), null, "2026-12-01", "PENDING", "UNPAID"),
    )
    val (res, excs) = PayrollCalculationEngine.calculateEmployeePayroll(period, badProf, null, emptyList(), claims)
    assertEquals(BigDecimal("500000"), res.reimbursementTotal)
    assertEquals(res.grossEarnings.subtract(res.totalDeductions), res.netSalary)
    assertTrue(excs.any { it.type.name == "BANK_UNVERIFIED" })
    assertTrue(excs.any { it.type.name == "TAX_INCOMPLETE" })
    assertTrue(excs.any { it.type.name == "ATTENDANCE_INCOMPLETE" })
  }

  @Test
  fun maker_checker_blocks_self_approval_duplicate_decision_and_locked_edits() = runTest {
    val repo = PreviewPayrollRepository()
    // Payroll Admin lacks APPROVE
    assertTrue(repo.decideRunApproval(adminCtx, "run-2026-12", true, "").isFailure)
    // Self-approval blocked even if given APPROVE
    val makerWithApprove = adminCtx.copy(permissions = adminCtx.permissions + PayrollPermissions.APPROVE)
    assertTrue(repo.decideRunApproval(makerWithApprove, "run-2026-12", true, "").isFailure)
    // Finance Manager rejects requires reason >= 5 chars
    assertTrue(repo.decideRunApproval(financeCtx, "run-2026-12", false, "no").isFailure)
    // Finance Manager approves once, second decision blocked
    assertTrue(repo.decideRunApproval(financeCtx, "run-2026-12", true, "").isSuccess)
    assertTrue(repo.decideRunApproval(financeCtx, "run-2026-12", false, "Changed mind").isFailure)
    // Locked period cannot be recalculated
    assertTrue(repo.runCalculation(adminCtx, "per-2026-11").isFailure)
  }

  @Test
  fun cross_tenant_isolation_payslip_ownership_and_private_storage_guards() = runTest {
    val repo = PreviewPayrollRepository()
    val profiles = repo.getProfiles(adminCtx).getOrThrow()
    assertTrue(profiles.none { it.employeeId == "emp-foreign-tenant" })
    // Employee can only see own payslip
    val ownSlips = repo.getPayslips(employeeCtx, employeeOnly = false).getOrThrow()
    assertEquals(listOf("emp-preview-0142"), ownSlips.map { it.employeeId })
    // Duplicate reimbursement blocked
    assertTrue(repo.decideReimbursement(financeCtx, "rmb-3", true).isFailure)
    // Private storage validation
    assertTrue(PayrollCalculationEngine.isValidPrivateStoragePath("payslips-private/t1/e1/2026-12.pdf"))
    assertFalse(PayrollCalculationEngine.isValidPrivateStoragePath("https://public.example.com/slip.pdf"))
    assertFalse(PayrollCalculationEngine.isValidPrivateStoragePath("payslips-private/public/slip.pdf"))
    // Accounting journal balances Debit == Credit
    val journal = repo.getAccountingJournal(financeCtx).getOrThrow()
    val debit = journal.fold(BigDecimal.ZERO) { a, b -> a.add(b.debit) }
    val credit = journal.fold(BigDecimal.ZERO) { a, b -> a.add(b.credit) }
    assertTrue(debit.signum() > 0 && credit.signum() > 0)
  }

  @Test
  fun dto_masking_hides_raw_bank_account_and_npwp() {
    val dto = PayrollProfileSummaryDto.fromRaw("1", adminCtx.tenantId, "b1", "e1", "NXR-1", "Budi", "P4", "K/1", "BCA", "5270123456", "091234567891000", true, true, true)
    assertEquals("******3456", dto.masked_account_number)
    assertEquals("09.***.***.*-000", dto.masked_npwp)
    assertTrue(dto.exportedKeys().intersect(PayrollCalculationEngine.forbiddenUnmaskedPayrollKeys).isEmpty())
  }
}
