package com.example

import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.hr.core.data.PreviewHrRepository
import com.example.feature.hr.core.domain.HrContext
import com.example.feature.hr.core.domain.HrPermissions
import com.example.feature.leave.data.repository.PreviewLeaveRepository
import com.example.feature.payroll.core.data.PreviewPayrollRepository
import com.example.feature.payroll.core.domain.AttendanceSnapshotInput
import com.example.feature.payroll.core.domain.EmployeePayrollProfile
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollContext
import com.example.feature.payroll.core.domain.PayrollFrequency
import com.example.feature.payroll.core.domain.PayrollPeriod
import com.example.feature.payroll.core.domain.PayrollPermissions
import com.example.feature.payroll.core.domain.PayrollPersona
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.core.domain.PtkpStatus
import com.example.feature.payroll.core.domain.TaxMethod
import com.example.feature.tenant.core.data.PreviewTenantRepository
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantDomainRules
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import java.math.BigDecimal
import java.util.Base64
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * NEXHR PHASE 07 — Full System Integration, Security & Local Scale Benchmark Suite.
 * Measures REAL JVM elapsed time for synthetic payroll calculation (100..10,000 employees).
 */
class NexPhase07IntegrationAuditTest {

  @Test
  fun supabase_config_rejects_service_role_keys_and_insecure_http() {
    val httpConfig = SupabaseConfig("http://example.supabase.co", "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYW5vbiJ9.sig")
    assertFalse(httpConfig.isConfigured)

    val literalServiceRole = SupabaseConfig("https://example.supabase.co", "sb_service_role_fake_key")
    assertFalse(literalServiceRole.isSafePublishableKey)
    assertFalse(literalServiceRole.isConfigured)

    val payloadJson = """{"iss":"supabase","role":"service_role","exp":9999999999}"""
    val encodedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
    val jwtServiceRole = SupabaseConfig("https://example.supabase.co", "eyJhbGciOiJIUzI1NiJ9.$encodedPayload.sig")
    assertFalse(jwtServiceRole.isSafePublishableKey)
    assertFalse(jwtServiceRole.isConfigured)

    val validAnonPayload = """{"iss":"supabase","role":"anon","exp":9999999999}"""
    val encodedAnon = Base64.getUrlEncoder().withoutPadding().encodeToString(validAnonPayload.toByteArray(Charsets.UTF_8))
    val validConfig = SupabaseConfig("https://example.supabase.co", "eyJhbGciOiJIUzI1NiJ9.$encodedAnon.sig")
    assertTrue(validConfig.isSafePublishableKey)
    assertTrue(validConfig.isConfigured)
  }

  @Test
  fun scenario_d_payroll_isolation_maker_checker_and_employee_self_only() = runTest {
    val repo = PreviewPayrollRepository()
    val makerCtx =
      PayrollContext(
        tenantId = AttendancePreviewSeed.TENANT_ID,
        companyId = "comp-nusantara-01",
        companyName = "PT Nusantara Digital Grup",
        actorEmployeeId = "emp-pay-01",
        actorName = "Maya Wijaya",
        activeRole = NexRole.PAYROLL_ADMIN,
        persona = PayrollPersona.PAYROLL_ADMIN,
        permissions = PayrollPermissions.defaultPayrollAdminPermissions,
      )
    val financeCtx =
      makerCtx.copy(
        actorEmployeeId = "emp-fin-01",
        actorName = "Hendra Pratama",
        activeRole = NexRole.FINANCE,
        persona = PayrollPersona.FINANCE_MANAGER,
        permissions = PayrollPermissions.defaultFinanceManagerPermissions,
      )

    // Maker cannot approve their own payroll run
    val makerApprove = repo.decideRunApproval(makerCtx, "run-2026-12", approve = true, rejectionReason = "")
    assertTrue(makerApprove.isFailure)

    // Finance cannot see cross-tenant records
    val runs = repo.getRuns(financeCtx).getOrThrow()
    assertTrue(runs.none { it.tenantId == "tenant-other-999" })

    // Employee baseline strictly holds PAYSLIP_VIEW_OWN only
    assertEquals(setOf(PayrollPermissions.PAYSLIP_VIEW_OWN), PayrollPermissions.defaultEmployeePayslipPermissions)
  }

  @Test
  fun scenario_e_tenant_isolation_and_owner_admin_boundary() = runTest {
    val tenantRepo = PreviewTenantRepository()
    val ownerCtx =
      TenantContext(
        tenantId = "tenant-nex-demo",
        tenantSlug = "nexhr-nusantara",
        companyId = "comp-nex-001",
        companyName = "PT NexHR Nusantara",
        actorUserId = "usr-owner-01",
        actorName = "Rendra Kusuma",
        actorEmail = "rendra.owner@nexhr-demo.local",
        activeRole = NexRole.TENANT_OWNER,
        persona = TenantPersona.TENANT_OWNER,
        permissions = TenantPermissions.defaultTenantOwnerPermissions,
      )
    val adminCtx =
      ownerCtx.copy(
        actorUserId = "usr-admin-01",
        actorName = "Nadia Larasati",
        activeRole = NexRole.TENANT_ADMIN,
        persona = TenantPersona.TENANT_ADMIN,
        permissions = TenantPermissions.defaultTenantAdminPermissions,
      )

    // Cross-tenant access blocked
    assertTrue(TenantDomainRules.validateTenantAccess(ownerCtx, "tenant-other-999").isFailure)
    // Admin blocked from Owner-only billing & ownership transfer
    assertTrue(tenantRepo.loadInvoices(adminCtx).isFailure)
    assertTrue(tenantRepo.requestOwnershipTransfer(adminCtx, "usr-hr-01", "Unauthorized attempt", true).isFailure)
    // Neither role gets payroll.view_salary or platform.super_admin
    assertFalse(ownerCtx.hasPermission("payroll.view_salary"))
    assertFalse(ownerCtx.hasPermission("platform.super_admin"))
    // Owner can invite valid employee and audit trail logs it
    val inv = tenantRepo.createInvitation(ownerCtx, "Sinta Dewi", "sinta.new@nexhr-demo.local", "EMPLOYEE", "wp-jakarta-hq").getOrThrow()
    val logs = tenantRepo.loadAuditLogs(ownerCtx).getOrThrow()
    assertTrue(logs.any { it.action == "INVITATION_CREATED" && it.targetSummary.contains(inv.email) })
  }

  @Test
  fun scenario_c_hr_restricted_case_and_cross_tenant_isolation() = runTest {
    val hrRepo = PreviewHrRepository()
    val hrAdminCtx =
      HrContext(
        tenantId = AttendancePreviewSeed.TENANT_ID,
        companyId = "comp-nusantara-01",
        companyName = "PT Nusantara Digital Grup",
        actorEmployeeId = "emp-hr-admin-rina",
        actorName = "Rina Kusuma",
        activeRole = NexRole.HR_ADMIN,
        isCompanyWideScope = false,
        permissions = HrPermissions.defaultHrAdminPermissions,
      )
    val casesResult = hrRepo.getHrCases(hrAdminCtx)
    assertTrue(casesResult.isFailure || casesResult.getOrDefault(emptyList()).all { it.tenantId == hrAdminCtx.tenantId })
    val page = hrRepo.searchEmployees(hrAdminCtx, "", null, null, null, null, null, true, 1, 20).getOrThrow()
    assertTrue(page.items.none { it.tenantId == "tenant-other-999" })
  }

  @Test
  fun scenario_b_leave_repository_loads_types_and_balances_cleanly() = runTest {
    val leaveRepo = PreviewLeaveRepository()
    val types = leaveRepo.getLeaveTypes().getOrThrow()
    assertTrue(types.isNotEmpty())
    val requests = leaveRepo.getAllRequests().getOrThrow()
    assertTrue(requests.all { it.tenantId.isNotBlank() })
  }

  @Test
  fun local_jvm_synthetic_payroll_benchmark_100_to_10000_employees() {
    val period =
      PayrollPeriod(
        id = "per-bench",
        tenantId = AttendancePreviewSeed.TENANT_ID,
        companyId = "comp-nusantara-01",
        branchId = null,
        branchLabel = "Semua Cabang",
        name = "Desember 2026 (Bench)",
        frequency = PayrollFrequency.MONTHLY,
        startDateIso = "2026-12-01",
        endDateIso = "2026-12-31",
        cutOffDateIso = "2026-12-25",
        paymentDateIso = "2026-12-28",
        taxMonth = 12,
        status = PayrollStatus.CALCULATING,
        isLocked = false,
        updatedAtLabel = "2026-12-27",
      )
    val profile =
      EmployeePayrollProfile(
        id = "p-bench",
        tenantId = AttendancePreviewSeed.TENANT_ID,
        branchId = "wp-jakarta-hq",
        departmentId = "dept-eng",
        employeeId = "e-bench",
        employeeCode = "NXR-BENCH",
        employeeName = "Benchmark Employee",
        departmentName = "Engineering",
        branchName = "Jakarta HQ",
        salaryGrade = "P4",
        salaryStructureName = "Standard",
        salaryType = "Monthly",
        basicSalary = BigDecimal("14000000"),
        fixedAllowance = BigDecimal("3000000"),
        variableAllowances = BigDecimal("1000000"),
        effectiveDateIso = "2026-01-01",
        paymentFrequency = PayrollFrequency.MONTHLY,
        payrollGroup = "G1",
        isPermanentEmployee = true,
        monthsOfService = 24,
        isActive = true,
        rawNpwp = "091234567891000",
        ptkpStatus = PtkpStatus.K1,
        taxMethod = TaxMethod.GROSS,
        taxVerified = true,
        bpjsKesEnrolled = true,
        bpjsTkJhtEnrolled = true,
        bpjsTkJpEnrolled = true,
        bpjsTkJkkRatePercent = BigDecimal("0.24"),
        bpjsTkJkmEnrolled = true,
        bpjsVerified = true,
        bankName = "BCA",
        rawAccountNumber = "5270123456",
        accountHolderName = "Benchmark Employee",
        bankVerified = true,
      )
    val attendance =
      AttendanceSnapshotInput(
        employeeId = "e-bench",
        periodId = "per-bench",
        workingDaysScheduled = 22,
        presentDays = 22,
        unpaidLeaveDays = 0,
        lateMinutesTotal = 0,
        missingPunchCount = 0,
        isDuplicateDetected = false,
      )

    val sizes = listOf(100, 500, 1000, 5000, 10000)
    val report = StringBuilder("BENCHMARK_LOCAL_JVM: ")
    sizes.forEach { n ->
      val startNs = System.nanoTime()
      var lastNet = BigDecimal.ZERO
      for (i in 0 until n) {
        val (breakdown, _) =
          PayrollCalculationEngine.calculateEmployeePayroll(
            period = period,
            profile = profile,
            attendance = attendance,
            overtimes = emptyList(),
            approvedReimbursements = emptyList(),
          )
        lastNet = breakdown.netSalary
      }
      val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
      assertTrue(lastNet > BigDecimal.ZERO)
      report.append("n=").append(n).append("=").append(String.format(java.util.Locale.US, "%.1fms", elapsedMs)).append("; ")
    }
    println(report.toString())
  }
}
