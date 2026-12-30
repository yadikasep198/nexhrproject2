package com.example

import com.example.core.location.GeofenceEvaluator
import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.dashboard.domain.Workplace
import com.example.feature.hr.core.data.PreviewHrRepository
import com.example.feature.hr.core.domain.HrContext
import com.example.feature.hr.core.domain.HrPermissions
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
import com.example.feature.payroll.core.domain.ReimbursementClaim
import com.example.feature.payroll.core.domain.TaxMethod
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.tenant.core.data.PreviewTenantRepository
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.workflow.core.data.PreviewWorkflowRepository
import com.example.feature.workflow.core.domain.WorkflowContext
import java.io.File
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * NEXHR PHASE 10A — Post-Audit Remediation Verification Suite.
 * Verifies PPh 21 GROSS_UP/NET/YTD Month-12, paid reimbursement exclusion,
 * payroll double-payment/self-approval guards, mock GPS blocking, HR scope guards,
 * Tenant RBAC & isolation, Workflow actor directory scoping, and SQL/Edge remediation artifacts.
 */
class NexPhase10ARemediationTest {

  private fun basePeriod(taxMonth: Int = 11) =
    PayrollPeriod(
      id = "per-10a",
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyId = "comp-nusantara-01",
      branchId = null,
      branchLabel = "Semua Cabang",
      name = "Periode 10A",
      frequency = PayrollFrequency.MONTHLY,
      startDateIso = "2026-11-01",
      endDateIso = "2026-11-30",
      cutOffDateIso = "2026-11-25",
      paymentDateIso = "2026-11-28",
      taxMonth = taxMonth,
      status = PayrollStatus.CALCULATING,
      isLocked = false,
      updatedAtLabel = "2026-12-27",
    )

  private fun baseProfile(taxMethod: TaxMethod = TaxMethod.GROSS) =
    EmployeePayrollProfile(
      id = "pp-10a",
      tenantId = AttendancePreviewSeed.TENANT_ID,
      branchId = "wp-jakarta-hq",
      departmentId = "dept-product-design",
      employeeId = "emp-10a",
      employeeCode = "NXR-10A",
      employeeName = "Raka Pratama",
      departmentName = "Produk",
      branchName = "Jakarta HQ",
      salaryGrade = "P4",
      salaryStructureName = "Standard",
      salaryType = "Monthly",
      basicSalary = BigDecimal("12000000"),
      fixedAllowance = BigDecimal("2000000"),
      variableAllowances = BigDecimal("1000000"),
      effectiveDateIso = "2026-01-01",
      paymentFrequency = PayrollFrequency.MONTHLY,
      payrollGroup = "HQ",
      isPermanentEmployee = true,
      monthsOfService = 24,
      isActive = true,
      rawNpwp = "091234567891000",
      ptkpStatus = PtkpStatus.TK0,
      taxMethod = taxMethod,
      taxVerified = true,
      bpjsKesEnrolled = true,
      bpjsTkJhtEnrolled = true,
      bpjsTkJpEnrolled = true,
      bpjsTkJkkRatePercent = BigDecimal("0.24"),
      bpjsTkJkmEnrolled = true,
      bpjsVerified = true,
      bankName = "BCA",
      rawAccountNumber = "5270123456",
      accountHolderName = "Raka Pratama",
      bankVerified = true,
    )

  private val fullAttendance =
    AttendanceSnapshotInput(
      employeeId = "emp-10a",
      periodId = "per-10a",
      workingDaysScheduled = 22,
      presentDays = 22,
      unpaidLeaveDays = 0,
      lateMinutesTotal = 0,
      missingPunchCount = 0,
      isDuplicateDetected = false,
    )

  @Test
  fun payroll_grossUp_and_net_methods_handle_pph21_and_net_salary_accurately() {
    val grossProfile = baseProfile(TaxMethod.GROSS)
    val grossUpProfile = baseProfile(TaxMethod.GROSS_UP)
    val netProfile = baseProfile(TaxMethod.NET)

    val (grossBreakdown, _) =
      PayrollCalculationEngine.calculateEmployeePayroll(
        period = basePeriod(11),
        profile = grossProfile,
        attendance = fullAttendance,
        overtimes = emptyList(),
        approvedReimbursements = emptyList(),
      )
    val (grossUpBreakdown, _) =
      PayrollCalculationEngine.calculateEmployeePayroll(
        period = basePeriod(11),
        profile = grossUpProfile,
        attendance = fullAttendance,
        overtimes = emptyList(),
        approvedReimbursements = emptyList(),
      )
    val (netBreakdown, _) =
      PayrollCalculationEngine.calculateEmployeePayroll(
        period = basePeriod(11),
        profile = netProfile,
        attendance = fullAttendance,
        overtimes = emptyList(),
        approvedReimbursements = emptyList(),
      )

    // GROSS deducts PPh 21 from employee net salary
    assertTrue(grossBreakdown.pph21Amount > BigDecimal.ZERO)
    assertTrue(grossBreakdown.netSalary < netBreakdown.netSalary)

    // GROSS_UP adds ALLOW_TAX == PPh 21 so employee net equals untaxed net
    assertTrue(grossUpBreakdown.lines.any { it.code == "ALLOW_TAX" })
    assertEquals(netBreakdown.netSalary, grossUpBreakdown.netSalary)
    assertTrue(grossUpBreakdown.pph21Amount >= grossBreakdown.pph21Amount)

    // NET keeps company-borne PPh 21 out of employee deductions
    assertTrue(netBreakdown.lines.any { it.code == "ALLOW_TAX_NET" && it.isEmployerContributionOnly })
    assertFalse(netBreakdown.lines.any { it.code == "PPH21" && !it.isEmployerContributionOnly })
  }

  @Test
  fun payroll_month12_uses_actual_ytd_taxable_gross_when_provided() {
    val profile = baseProfile(TaxMethod.GROSS)
    val (uniformAnnualTax, _, _) =
      PayrollCalculationEngine.calculatePph21(
        profile = profile,
        monthlyTaxableGross = BigDecimal("15000000"),
        employeeJhtJpMonthly = BigDecimal("350000"),
        taxMonth = 12,
        ytdTaxWithheldBefore = BigDecimal("5000000"),
      )
    val (higherYtdAnnualTax, _, note) =
      PayrollCalculationEngine.calculatePph21(
        profile = profile,
        monthlyTaxableGross = BigDecimal("15000000"),
        employeeJhtJpMonthly = BigDecimal("350000"),
        taxMonth = 12,
        ytdTaxWithheldBefore = BigDecimal("5000000"),
        ytdTaxableGrossBefore = BigDecimal("250000000"), // Higher bonus-heavy YTD Jan-Nov
      )

    assertTrue(higherYtdAnnualTax > uniformAnnualTax)
    assertTrue(note.contains("Rekonsiliasi Akhir"))
  }

  @Test
  fun payroll_excludes_already_paid_reimbursements_from_next_run() {
    val unpaidApproved =
      ReimbursementClaim(
        id = "rmb-unpaid",
        tenantId = AttendancePreviewSeed.TENANT_ID,
        employeeId = "emp-10a",
        employeeName = "Raka Pratama",
        category = "Transport",
        description = "Transport",
        amount = BigDecimal("250000"),
        receiptPathPrivate = null,
        submittedDateIso = "2026-11-10",
        approvalStatus = "APPROVED",
        paymentStatus = "UNPAID",
      )
    val alreadyPaid =
      unpaidApproved.copy(
        id = "rmb-paid",
        amount = BigDecimal("999000"),
        paymentStatus = "PAID",
      )

    val (breakdown, _) =
      PayrollCalculationEngine.calculateEmployeePayroll(
        period = basePeriod(11),
        profile = baseProfile(),
        attendance = fullAttendance,
        overtimes = emptyList(),
        approvedReimbursements = listOf(unpaidApproved, alreadyPaid),
      )

    assertEquals(BigDecimal("250000"), breakdown.reimbursementTotal)
  }

  @Test
  fun payroll_repository_blocks_double_payment_confirmation_and_correction_self_approval() = runTest {
    val repo = PreviewPayrollRepository()
    val financeCtx =
      PayrollContext(
        tenantId = AttendancePreviewSeed.TENANT_ID,
        companyId = "comp-nusantara-01",
        companyName = "PT Nusantara Digital Grup",
        actorEmployeeId = "emp-fin-hendra",
        actorName = "Hendra Pratama",
        activeRole = NexRole.FINANCE,
        persona = PayrollPersona.FINANCE_MANAGER,
        permissions = PayrollPermissions.defaultFinanceManagerPermissions,
      )

    val batches = repo.getPaymentBatches(financeCtx).getOrThrow()
    val batch = batches.first()
    val readyTx = batch.transactions.first { it.status.name == "READY_FOR_PAYMENT" }

    // First manual confirmation marks transaction PAID
    val firstConfirm = repo.confirmManualPayment(financeCtx, batch.id, readyTx.id, "TRF-OK-1001")
    assertTrue(firstConfirm.isSuccess)

    // Double payment confirmation on PAID transaction MUST fail
    val doubleConfirm = repo.confirmManualPayment(financeCtx, batch.id, readyTx.id, "TRF-DUP-9999")
    assertTrue(doubleConfirm.isFailure)

    // Missing transaction ID MUST fail
    val missingTxConfirm = repo.confirmManualPayment(financeCtx, batch.id, "tx-missing", "TRF-MISS-9999")
    assertTrue(missingTxConfirm.isFailure)

    // Maker submitting correction cannot self-approve it
    val adminCtx =
      financeCtx.copy(
        actorEmployeeId = "emp-payroll-maya",
        actorName = "Maya Wijaya",
        activeRole = NexRole.PAYROLL_ADMIN,
        persona = PayrollPersona.PAYROLL_ADMIN,
        permissions = PayrollPermissions.defaultPayrollAdminPermissions + PayrollPermissions.CORRECTION_APPROVE,
      )
    val correction =
      repo.submitCorrection(
        context = adminCtx,
        runId = "run-2026-12",
        employeeId = "emp-preview-0142",
        fieldLabel = "Uang Makan",
        correctedValue = BigDecimal("500000"),
        reason = "Penyesuaian hari hadir lapangan",
      ).getOrThrow()

    val selfApprove = repo.decideCorrection(adminCtx, correction.id, true)
    assertTrue(selfApprove.isFailure)

    // Distinct checker can decide once; second decision MUST fail
    val checkerDecide = repo.decideCorrection(financeCtx, correction.id, true)
    assertTrue(checkerDecide.isSuccess)
    val secondDecide = repo.decideCorrection(financeCtx, correction.id, false)
    assertTrue(secondDecide.isFailure)
  }

  @Test
  fun geofence_evaluator_blocks_mock_location_even_inside_workplace_radius() {
    val hq =
      Workplace(
        id = "wp-jakarta-hq",
        name = "Jakarta HQ",
        address = "Jl. Jend. Sudirman Kav. 52-53",
        latitude = -6.2250,
        longitude = 106.8095,
        geofenceRadiusMeters = 150,
      )
    val evidence =
      GeofenceEvaluator.evaluate(
        latitude = -6.2250,
        longitude = 106.8095,
        accuracyMeters = 8f,
        provider = "fused",
        locationTimestampMs = System.currentTimeMillis(),
        nowMs = System.currentTimeMillis(),
        isMockSuspected = true,
        workplace = hq,
      )
    assertTrue(evidence.isMockLocationSuspected)
    assertEquals(GpsValidationStatus.UNAVAILABLE, evidence.validationStatus)
  }

  @Test
  fun hr_repository_enforces_branch_and_tenant_scope_across_onboarding_offboarding_org_and_process() = runTest {
    val hrRepo = PreviewHrRepository()
    val outOfScopeAdmin =
      HrContext(
        tenantId = AttendancePreviewSeed.TENANT_ID,
        companyId = "comp-nusantara-01",
        companyName = "PT Nusantara Digital Grup",
        actorEmployeeId = "emp-hr-admin-rina",
        actorName = "Rina Kusuma",
        activeRole = NexRole.HR_ADMIN,
        isCompanyWideScope = false,
        scopedBranchIds = setOf("wp-jakarta-hq"), // Branch Bandung ("wp-bandung-hub") out of scope!
        scopedDepartmentIds = emptySet(),
        permissions = HrPermissions.defaultHrManagerPermissions,
      )

    // Fajar ("onb-1", "off-1", "hrp-1") belongs to wp-bandung-hub -> MUST fail for Jakarta-only HR Admin
    assertTrue(hrRepo.toggleOnboardingTask(outOfScopeAdmin, "onb-1", "t-1").isFailure)
    assertTrue(hrRepo.completeOnboarding(outOfScopeAdmin, "onb-1").isFailure)
    assertTrue(hrRepo.toggleOffboardingTask(outOfScopeAdmin, "off-1", "ft-3").isFailure)
    assertTrue(hrRepo.decideProcessRequest(outOfScopeAdmin, "hrp-1", ApprovalActionType.APPROVE, "Test").isFailure)

    // Cross-tenant org node isolation
    val foreignCtx = outOfScopeAdmin.copy(tenantId = "tenant-other-999", isCompanyWideScope = true)
    assertTrue(hrRepo.getOrgNodes(foreignCtx).getOrThrow().isEmpty())
  }

  @Test
  fun tenant_repository_rejects_unauthorized_or_cross_tenant_subscription_and_security_access() = runTest {
    val tenantRepo = PreviewTenantRepository()
    val wrongTenantOwner =
      TenantContext(
        tenantId = "tenant-other-999",
        tenantSlug = "other",
        companyId = "comp-other",
        companyName = "Other Corp",
        actorUserId = "usr-other",
        actorName = "Other User",
        actorEmail = "other@other.local",
        activeRole = NexRole.TENANT_OWNER,
        persona = TenantPersona.TENANT_OWNER,
        permissions = TenantPermissions.defaultTenantOwnerPermissions,
      )
    val noPermsCtx =
      wrongTenantOwner.copy(
        tenantId = "tenant-nex-demo",
        activeRole = NexRole.EMPLOYEE,
        permissions = emptySet(),
      )

    assertTrue(tenantRepo.loadSubscription(wrongTenantOwner).isFailure)
    assertTrue(tenantRepo.loadSecuritySettings(wrongTenantOwner).isFailure)
    assertTrue(tenantRepo.loadActiveSessions(wrongTenantOwner).getOrThrow().isEmpty())
    assertTrue(tenantRepo.loadSecurityEvents(wrongTenantOwner).getOrThrow().isEmpty())
    assertTrue(tenantRepo.loadPrivacyRequests(wrongTenantOwner).getOrThrow().isEmpty())

    assertTrue(tenantRepo.loadSubscription(noPermsCtx).isFailure)
    assertTrue(tenantRepo.loadSecuritySettings(noPermsCtx).isFailure)
    assertTrue(tenantRepo.loadActiveSessions(noPermsCtx).isFailure)
    assertTrue(tenantRepo.loadSecurityEvents(noPermsCtx).isFailure)
    assertTrue(tenantRepo.loadPrivacyRequests(noPermsCtx).isFailure)
  }

  @Test
  fun workflow_repository_scopes_actor_directory_to_tenant() = runTest {
    val wfRepo = PreviewWorkflowRepository(tenantId = AttendancePreviewSeed.TENANT_ID)
    val foreignCtx =
      WorkflowContext(
        tenantId = "tenant-isolated-777",
        companyName = "Foreign Tenant",
        actorEmployeeId = "emp-foreign",
        actorName = "Foreign Actor",
        role = NexRole.HR_MANAGER,
      )
    val bundle = wfRepo.loadHub(foreignCtx).getOrThrow()
    assertTrue(bundle.actorDirectory.isEmpty())
    assertTrue(bundle.instances.isEmpty())
  }

  @Test
  fun phase10a_sql_remediation_and_ai_gateway_contain_all_critical_fixes() {
    val rootCandidates = listOf(File("."), File("app"))
    val migrationFile =
      rootCandidates
        .map { File(it, "supabase/migrations/20261227_phase10a_post_audit_remediation.sql") }
        .firstOrNull { it.exists() }
    assertNotNull("Migration 20261227_phase10a_post_audit_remediation.sql harus ada", migrationFile)
    val sql = migrationFile!!.readText()

    assertTrue(sql.contains("CREATE OR REPLACE FUNCTION public.has_permission"))
    assertTrue(sql.contains("auth_user_id = auth.uid()"))
    assertTrue(sql.contains("REVOKE ALL ON FUNCTION public.ai_purge_expired_conversations"))
    assertTrue(sql.contains("CREATE OR REPLACE FUNCTION public.wf_execute_action"))
    assertTrue(sql.contains("CREATE OR REPLACE FUNCTION public.anom_transition_finding"))
    assertTrue(sql.contains("workflow_nodes"))
    assertTrue(sql.contains("anomaly_events"))
    assertTrue(sql.contains("WITH CHECK"))

    val gatewayFile =
      rootCandidates
        .map { File(it, "supabase/functions/nexhr-ai-gateway/index.ts") }
        .firstOrNull { it.exists() }
    assertNotNull("Edge Function nexhr-ai-gateway/index.ts harus ada", gatewayFile)
    val ts = gatewayFile!!.readText()

    assertTrue(ts.contains("BLOCKED_NO_CREDENTIALS"))
    assertTrue(ts.contains("PLATFORM_SUPER_ADMIN"))
    assertTrue(ts.contains("no active tenant membership"))
    assertTrue(ts.contains("429"))
    assertTrue(ts.contains("MAX_PROMPT_LENGTH"))
    assertTrue(ts.contains("fetch("))
  }
}
