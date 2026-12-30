package com.example

import com.example.core.model.NexRole
import com.example.feature.anomaly.core.data.PreviewAnomalyRepository
import com.example.feature.anomaly.core.domain.AnomalyCategory
import com.example.feature.anomaly.core.domain.AnomalyContext
import com.example.feature.anomaly.core.domain.InvestigationStatus
import com.example.feature.anomaly.core.domain.RawOperationalEvent
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.copilot.core.data.PreviewCopilotRepository
import com.example.feature.copilot.core.domain.AiGovernanceSettings
import com.example.feature.copilot.core.domain.CopilotContext
import com.example.feature.copilot.core.domain.CopilotPageContext
import com.example.feature.copilot.core.domain.CopilotToolExecutor
import com.example.feature.copilot.core.domain.NexAiGateway
import com.example.feature.experience.core.data.ExperiencePreviewSeeds
import com.example.feature.experience.core.data.PreviewExperienceRepository
import com.example.feature.experience.core.domain.ExperienceContext
import com.example.feature.experience.core.domain.SelfServiceCategory
import com.example.feature.leave.data.repository.PreviewLeaveRepository
import com.example.feature.payroll.core.data.PreviewPayrollRepository
import com.example.feature.payroll.core.domain.PayrollContext
import com.example.feature.payroll.core.domain.PayrollPermissions
import com.example.feature.payroll.core.domain.PayrollPersona
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.explainability.core.data.PreviewPayrollExplainabilityRepository
import com.example.feature.payroll.explainability.core.domain.ExplainabilityContext
import com.example.feature.payroll.explainability.core.domain.PayrollSimulationScenarioInput
import com.example.feature.regulatory.core.data.PreviewRegulatoryRepository
import com.example.feature.regulatory.core.domain.ImpactReviewStatus
import com.example.feature.regulatory.core.domain.RegulatoryContext
import com.example.feature.regulatory.core.domain.VerificationStatus
import com.example.feature.workflow.core.data.PreviewWorkflowRepository
import com.example.feature.workflow.core.domain.WorkflowActionType
import com.example.feature.workflow.core.domain.WorkflowContext
import com.example.feature.workflow.core.domain.WorkflowInstanceStatus
import com.example.feature.workforce.core.data.PreviewWorkforceRepository
import com.example.feature.workforce.core.domain.ForecastHorizon
import com.example.feature.workforce.core.domain.ReportingGranularity
import com.example.feature.workforce.core.domain.WorkforceContext
import com.example.feature.workforce.core.domain.WorkforceScenarioInput
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase09HEndToEndIntegrationTest {

  private val tenantId = AttendancePreviewSeed.TENANT_ID
  private val otherTenantId = "tenant-other-999"

  @Test
  fun scenario01And02_leaveAndAttendanceCorrection_integrateWithWorkflowAnomalyAndCopilot() = runTest {
    val wfRepo = PreviewWorkflowRepository(tenantId)
    val expRepo = PreviewExperienceRepository(tenantId, wfRepo)
    val leaveRepo = PreviewLeaveRepository(tenantId = tenantId)
    val anomalyRepo = PreviewAnomalyRepository(tenantId)
    val copilotRepo = PreviewCopilotRepository(tenantId)
    val toolExecutor = CopilotToolExecutor(
      workflowRepo = wfRepo,
      anomalyRepo = anomalyRepo,
      experienceRepo = expRepo,
      leaveRepo = leaveRepo,
    )

    val empExpCtx = ExperienceContext(
      tenantId = tenantId,
      companyName = "PT Nusantara Teknologi",
      actorEmployeeId = "emp-preview-0142",
      actorName = "Budi Santoso",
      role = NexRole.EMPLOYEE,
    )
    val supWfCtx = WorkflowContext(
      tenantId = tenantId,
      companyName = "PT Nusantara Teknologi",
      actorEmployeeId = "emp-sup-1",
      actorName = "Rina Kartika",
      role = NexRole.SUPERVISOR,
      departmentId = "dept-product-design",
    )

    // Scenario 01: Check Leave balance -> submit self-service leave -> Supervisor approves Workflow -> AI Copilot reads actual data
    val balancesBefore = leaveRepo.getBalances(AttendanceDate(2026, 12, 27)).getOrThrow()
    assertTrue(balancesBefore.isNotEmpty())
    val leaveSub = expRepo.submitSelfServiceForm(
      context = empExpCtx,
      category = SelfServiceCategory.LEAVE_REQUEST,
      values = mapOf(
        "leave_type" to "Cuti Tahunan",
        "start_date" to "2027-01-05",
        "duration_days" to "2",
        "reason" to "Keperluan keluarga terencana",
      ),
      attachmentName = null,
    ).getOrThrow()
    val wfId = leaveSub.workflowInstanceId
    assertNotNull(wfId)

    val approvedLeaveWf = wfRepo.performAction(
      context = supWfCtx,
      instanceId = wfId!!,
      action = WorkflowActionType.APPROVE,
      comment = "Disetujui sesuai jadwal tim.",
      idempotencyKey = "e2e-sc01-apv",
      expectedRevision = 1,
    ).getOrThrow()
    assertEquals(WorkflowInstanceStatus.APPROVED, approvedLeaveWf.status)
    assertTrue(approvedLeaveWf.events.any { it.action == "APPROVE" && it.actorId == "emp-sup-1" })

    // Copilot answers based on live repo data
    val empCopCtx = CopilotContext(tenantId, "PT Nusantara Teknologi", "emp-preview-0142", "Budi Santoso", NexRole.EMPLOYEE, pageContext = CopilotPageContext.LEAVE)
    val gw = NexAiGateway(toolExecutor = toolExecutor)
    val (msg, _) = gw.processPrompt(
      prompt = "Berapa saldo cuti dan status pengajuan cuti saya?",
      context = empCopCtx,
      governance = AiGovernanceSettings(tenantId),
      requestsTodayUser = 0,
      requestsTodayTenant = 0,
      corpus = copilotRepo.loadHub(empCopCtx).getOrThrow().visibleDocuments,
      knownOtherTenantIds = setOf(otherTenantId),
      toolAuditSink = mutableListOf(),
      safetyEventSink = mutableListOf(),
    ).getOrThrow()
    assertTrue(msg.content.contains("Cuti Tahunan"))
    assertTrue("get_my_leave_balance" in msg.toolsUsed)

    // Scenario 02: Attendance correction via Self-Service -> Supervisor approves -> Anomaly batch evaluates safely
    val corrSub = expRepo.submitSelfServiceForm(
      context = empExpCtx,
      category = SelfServiceCategory.ATTENDANCE_CORRECTION,
      values = mapOf(
        "target_date" to "2026-12-26",
        "correction_type" to "Lupa Check-out",
        "reason" to "Koneksi seluler terputus saat keluar kantor",
      ),
      attachmentName = "bukti_lokasi_kantor.pdf",
    ).getOrThrow()
    assertNotNull(corrSub.workflowInstanceId)
    val approvedCorr = wfRepo.performAction(
      context = supWfCtx,
      instanceId = corrSub.workflowInstanceId!!,
      action = WorkflowActionType.APPROVE,
      comment = "Bukti check-out valid.",
      idempotencyKey = "e2e-sc02-apv",
      expectedRevision = 1,
    ).getOrThrow()
    assertEquals(WorkflowInstanceStatus.APPROVED, approvedCorr.status)

    val hrAnomCtx = AnomalyContext(tenantId, "PT Nusantara Teknologi", "emp-hr-1", "Siti Rahma", NexRole.HR_MANAGER)
    val batch = anomalyRepo.runIncrementalDetection(
      context = hrAnomCtx,
      rawEvents = listOf(
        RawOperationalEvent(
          eventId = "ev-e2e-corr-ok",
          tenantId = tenantId,
          idempotencyKey = "idem-ev-e2e-corr-ok",
          category = AnomalyCategory.ATTENDANCE,
          sourceModule = "Attendance Correction",
          sourceRecordId = corrSub.id,
          occurredAtIso = "2026-12-26T17:45:00+07:00",
          timezoneOffset = "+07:00",
          actorId = "emp-preview-0142",
          actorLabel = "Budi Santoso",
          departmentId = "dept-product-design",
          branchId = "wp-jakarta-hq",
          attributes = mapOf("distance_meters" to "30", "gps_accuracy_meters" to "15"),
        ),
      ),
      idempotencyKey = "e2e-batch-sc02",
    ).getOrThrow()
    assertEquals(0, batch.findingsProduced)
  }

  @Test
  fun scenario03_payrollEndToEnd_traceExplainability_anomalyCheck_workflowMakerChecker_andCopilot() = runTest {
    val payRepo = PreviewPayrollRepository(tenantId)
    val explainRepo = PreviewPayrollExplainabilityRepository(tenantId)
    val wfRepo = PreviewWorkflowRepository(tenantId)
    val copilotRepo = PreviewCopilotRepository(tenantId)
    val toolExecutor = CopilotToolExecutor(payrollExplainRepo = explainRepo, payrollRepo = payRepo, workflowRepo = wfRepo)

    val payAdminCtx = PayrollContext(tenantId, "comp-1", "PT Nusantara Teknologi", "emp-pay-1", "Hendra Pratama", NexRole.PAYROLL_ADMIN, PayrollPersona.PAYROLL_ADMIN, permissions = PayrollPermissions.defaultPayrollAdminPermissions)
    val finCtx = PayrollContext(tenantId, "comp-1", "PT Nusantara Teknologi", "emp-fin-1", "Raka Mahendra", NexRole.FINANCE, PayrollPersona.FINANCE_MANAGER, permissions = PayrollPermissions.defaultFinanceManagerPermissions)

    // Verify maker-checker across Payroll run & Workflow 09D
    val runs = payRepo.getRuns(payAdminCtx).getOrThrow()
    val decRun = runs.first { it.id == "run-2026-12" }
    assertEquals(PayrollStatus.PENDING_APPROVAL, decRun.status)
    assertTrue(payRepo.decideRunApproval(payAdminCtx, decRun.id, true, "").isFailure)
    val lockedRun = payRepo.decideRunApproval(finCtx, decRun.id, true, "").getOrThrow()
    assertEquals(PayrollStatus.LOCKED, lockedRun.status)

    // Explainability trace & Copilot read live trace data
    val budiExpCtx = ExplainabilityContext(tenantId, "PT Nusantara Teknologi", "emp-preview-0142", "Budi Santoso", NexRole.EMPLOYEE)
    val trace = explainRepo.getCurrentTraceBundle(budiExpCtx, "emp-preview-0142", "per-2026-12").getOrThrow()
    assertTrue(trace.netSalary > BigDecimal.ZERO)

    val empCopCtx = CopilotContext(tenantId, "PT Nusantara Teknologi", "emp-preview-0142", "Budi Santoso", NexRole.EMPLOYEE, pageContext = CopilotPageContext.PAYSLIP)
    val gw = NexAiGateway(toolExecutor = toolExecutor)
    val (msg, _) = gw.processPrompt(
      prompt = "Jelaskan komponen slip gaji dan potongan PPh 21 saya bulan Desember",
      context = empCopCtx,
      governance = AiGovernanceSettings(tenantId),
      requestsTodayUser = 0,
      requestsTodayTenant = 0,
      corpus = copilotRepo.loadHub(empCopCtx).getOrThrow().visibleDocuments,
      knownOtherTenantIds = setOf(otherTenantId),
      toolAuditSink = mutableListOf(),
      safetyEventSink = mutableListOf(),
    ).getOrThrow()
    assertTrue(msg.content.contains("Gaji Bersih"))
    assertTrue("get_my_payslip_explanation" in msg.toolsUsed)
  }

  @Test
  fun scenario04And05And06And07_regulatoryWorkflowWorkforceAnomalyAndOnboardingWorkEndToEnd() = runTest {
    val regRepo = PreviewRegulatoryRepository(tenantId)
    val wfRepo = PreviewWorkflowRepository(tenantId)
    val workforceRepo = PreviewWorkforceRepository(tenantId)
    val anomalyRepo = PreviewAnomalyRepository(tenantId)
    val expRepo = PreviewExperienceRepository(tenantId, wfRepo)

    // Scenario 04: Regulatory verification + impact assessment + approval workflow (no auto-payroll override)
    val hrRegCtx = RegulatoryContext(tenantId, "PT Nusantara Teknologi", "emp-hr-1", "Siti Rahma", NexRole.HR_MANAGER)
    // Cannot mark VERIFIED when officialSourceUrl is null; register official link first or mark MANUALLY_REVIEWED
    assertTrue(regRepo.verifySource(hrRegCtx, "reg-mk-168-2023", VerificationStatus.VERIFIED).isFailure)
    val regWithUrl = regRepo.registerManualSource(
      context = hrRegCtx,
      regulationNumber = "Putusan MK 168/PUU-XXI/2023 (Salinan Resmi)",
      title = "Uji Materiil Klaster Ketenagakerjaan UU Cipta Kerja",
      institution = "Mahkamah Konstitusi RI",
      category = com.example.feature.regulatory.core.domain.RegulatoryCategory.KETENAGAKERJAAN,
      effectiveDateIso = "2024-10-31",
      officialSourceUrl = "https://jdih.mkri.id",
      documentReference = "Salinan Putusan Resmi MK",
    ).getOrThrow()
    val verified = regRepo.verifySource(hrRegCtx, regWithUrl.id, VerificationStatus.VERIFIED).getOrThrow()
    assertEquals(VerificationStatus.VERIFIED, verified.verificationStatus)
    val updatedImpact = regRepo.updateImpactStatus(hrRegCtx, "imp-pdp-01", ImpactReviewStatus.PERLU_TINDAKAN).getOrThrow()
    assertEquals(ImpactReviewStatus.PERLU_TINDAKAN, updatedImpact.status)

    val policyWf = wfRepo.startInstance(
      context = WorkflowContext(tenantId, "PT Nusantara Teknologi", "emp-hr-1", "Siti Rahma", NexRole.HR_MANAGER, "dept-hr"),
      definitionCode = "WF_REGULATORY_POLICY_CHANGE",
      businessTransactionId = "pol-chg-mk168",
      businessSummary = "Penyesuaian Kebijakan PKWT Pasca Putusan MK 168/PUU-XXI/2023",
      attributes = mapOf("reg_id" to "reg-mk-168-2023"),
      idempotencyKey = "e2e-sc04-wf",
    ).getOrThrow()
    assertEquals(WorkflowInstanceStatus.PENDING, policyWf.status)
    val ownerWfCtx = WorkflowContext(tenantId, "PT Nusantara Teknologi", "emp-owner-1", "Arief Gunawan", NexRole.TENANT_OWNER, "dept-exec")
    val approvedPolicy = wfRepo.performAction(ownerWfCtx, policyWf.id, WorkflowActionType.APPROVE, "Kebijakan PKWT disetujui setelah review hukum.", "e2e-sc04-owner", 1).getOrThrow()
    assertEquals(WorkflowInstanceStatus.APPROVED, approvedPolicy.status)

    // Scenario 05: Workforce analytics + scenario + workforce requisition workflow
    val mgrCtx = WorkforceContext(tenantId, "PT Nusantara Teknologi", "emp-mgr-1", "Andi Wijaya", NexRole.DEPARTMENT_MANAGER, "dept-product-design")
    val wfBundle = workforceRepo.loadWorkforceIntelligence(mgrCtx, ReportingGranularity.MONTHLY, ForecastHorizon.SIX_MONTHS).getOrThrow()
    assertNotNull(wfBundle.headcountForecast)
    assertTrue(wfBundle.headcountForecast!!.assumptions.isNotEmpty())
    val scen = workforceRepo.saveScenario(mgrCtx, WorkforceScenarioInput("Ekspansi Produk Q1", "Q1 2027", additionalHires = 2)).getOrThrow()
    assertTrue(scen.headcountDelta == 2)
    val reqWf = wfRepo.startInstance(
      context = WorkflowContext(tenantId, "PT Nusantara Teknologi", "emp-mgr-1", "Andi Wijaya", NexRole.DEPARTMENT_MANAGER, "dept-product-design"),
      definitionCode = "WF_WORKFORCE_REQUISITION",
      businessTransactionId = scen.scenarioId,
      businessSummary = "Permintaan Rekrutmen 2 Product Designer (dari skenario ${scen.scenarioName})",
      attributes = mapOf("headcount" to "2"),
      idempotencyKey = "e2e-sc05-req",
    ).getOrThrow()
    val hrWfCtx = WorkflowContext(tenantId, "PT Nusantara Teknologi", "emp-hr-1", "Siti Rahma", NexRole.HR_MANAGER, "dept-hr")
    val approvedReq = wfRepo.performAction(hrWfCtx, reqWf.id, WorkflowActionType.APPROVE, "Kebutuhan headcount disetujui.", "e2e-sc05-hr", 1).getOrThrow()
    assertEquals(WorkflowInstanceStatus.APPROVED, approvedReq.status)

    // Scenario 06: Anomaly investigation -> Finance read-only boundary verified -> Payroll Admin assigns & marks FALSE_POSITIVE with feedback
    val finAnomCtx = AnomalyContext(tenantId, "PT Nusantara Teknologi", "emp-fin-1", "Raka Mahendra", NexRole.FINANCE)
    val payAnomCtx = AnomalyContext(tenantId, "PT Nusantara Teknologi", "emp-pay-1", "Hendra Pratama", NexRole.PAYROLL_ADMIN)
    val anomHub = anomalyRepo.loadHub(payAnomCtx).getOrThrow()
    val targetFinding = anomHub.findings.first()
    assertTrue(anomalyRepo.assignFinding(finAnomCtx, targetFinding.id, "Raka Mahendra", NexRole.FINANCE, "Tidak diizinkan").isFailure)
    anomalyRepo.assignFinding(payAnomCtx, targetFinding.id, "Hendra Pratama", NexRole.PAYROLL_ADMIN, "Investigasi kecocokan jurnal ekspor").getOrThrow()
    val resolved = anomalyRepo.transitionFindingStatus(payAnomCtx, targetFinding.id, InvestigationStatus.FALSE_POSITIVE, "Selisih pembulatan telah dikonfirmasi sah sesuai voucher akuntansi.").getOrThrow()
    assertEquals(InvestigationStatus.FALSE_POSITIVE, resolved.status)
    val refreshedAnom = anomalyRepo.loadHub(finAnomCtx).getOrThrow()
    assertTrue(refreshedAnom.summary.evaluationMetrics.falsePositiveCount >= 1)

    // Scenario 07: Employee Onboarding -> Workflow task + Experience checklist + Document access audit
    val onbWf = wfRepo.startInstance(
      context = hrWfCtx,
      definitionCode = "WF_ONBOARDING",
      businessTransactionId = "onb-emp-0209",
      businessSummary = "Onboarding Karyawan Baru — Rama Putra",
      attributes = mapOf("employee_id" to "emp-0209"),
      idempotencyKey = "e2e-sc07-onb",
    ).getOrThrow()
    assertEquals(WorkflowInstanceStatus.PENDING, onbWf.status)
    val empExpCtx = ExperienceContext(tenantId, "PT Nusantara Teknologi", "emp-preview-0142", "Budi Santoso", NexRole.EMPLOYEE)
    val accessAudit = expRepo.logDocumentAccess(empExpCtx, "doc-chk-2", "ONBOARDING_VERIFY").getOrThrow()
    assertEquals("doc-chk-2", accessAudit.documentId)
    val toggled = expRepo.toggleJourneyMilestone(empExpCtx, "jrn-2").getOrThrow()
    assertTrue(toggled.isCompleted)
  }

  @Test
  fun multiTenantSecurityAudit_fixesVerified_zeroCrossTenantLeaksAndSuperAdminExcluded() = runTest {
    val startNs = System.nanoTime()

    // 1. Workforce scenarios MUST be tenant-isolated
    val wfRepo = PreviewWorkforceRepository(tenantId)
    val hrTenantA = WorkforceContext(tenantId, "Tenant A", "emp-hr-1", "HR A", NexRole.HR_MANAGER)
    val hrTenantB = WorkforceContext(otherTenantId, "Tenant B", "emp-hr-b", "HR B", NexRole.HR_MANAGER)
    wfRepo.saveScenario(hrTenantA, WorkforceScenarioInput("Rahasia A", "Q1 2027", additionalHires = 3)).getOrThrow()
    val bundleB = wfRepo.loadWorkforceIntelligence(hrTenantB, ReportingGranularity.MONTHLY, ForecastHorizon.SIX_MONTHS).getOrThrow()
    assertTrue("Scenario Tenant A tidak boleh terlihat oleh Tenant B", bundleB.scenarios.isEmpty())

    // 2. Payroll Explainability simulations MUST be tenant-isolated
    val expPayRepo = PreviewPayrollExplainabilityRepository(tenantId)
    val payTenantA = ExplainabilityContext(tenantId, "Tenant A", "emp-pay-1", "Pay A", NexRole.PAYROLL_ADMIN)
    val payTenantB = ExplainabilityContext(otherTenantId, "Tenant B", "emp-pay-b", "Pay B", NexRole.PAYROLL_ADMIN)
    expPayRepo.runIsolatedSimulation(payTenantA, PayrollSimulationScenarioInput("Simulasi Rahasia A", "emp-preview-0142", bonusAmountOverride = BigDecimal("5000000"))).getOrThrow()
    val simsForB = expPayRepo.getSimulations(payTenantB).getOrThrow()
    assertTrue("Simulasi Payroll Tenant A tidak boleh terlihat oleh Tenant B", simsForB.isEmpty())

    // 3. PLATFORM_SUPER_ADMIN excluded across ALL Phase 09 modules on Android
    val superAdminReg = RegulatoryContext(tenantId, "Co", "sa", "SA", NexRole.PLATFORM_SUPER_ADMIN)
    val superAdminWf = WorkforceContext(tenantId, "Co", "sa", "SA", NexRole.PLATFORM_SUPER_ADMIN)
    val superAdminFlow = WorkflowContext(tenantId, "Co", "sa", "SA", NexRole.PLATFORM_SUPER_ADMIN)
    val superAdminCopilot = CopilotContext(tenantId, "Co", "sa", "SA", NexRole.PLATFORM_SUPER_ADMIN)
    val superAdminAnom = AnomalyContext(tenantId, "Co", "sa", "SA", NexRole.PLATFORM_SUPER_ADMIN)
    val superAdminExp = ExperienceContext(tenantId, "Co", "sa", "SA", NexRole.PLATFORM_SUPER_ADMIN)

    assertTrue(PreviewRegulatoryRepository(tenantId).loadSources(superAdminReg).isFailure)
    assertTrue(wfRepo.loadWorkforceIntelligence(superAdminWf, ReportingGranularity.MONTHLY, ForecastHorizon.THREE_MONTHS).isFailure)
    assertTrue(PreviewWorkflowRepository(tenantId).loadHub(superAdminFlow).isFailure)
    assertFalse(superAdminCopilot.canUseCopilot)
    assertTrue(PreviewAnomalyRepository(tenantId).loadHub(superAdminAnom).isFailure)
    assertTrue(PreviewExperienceRepository(tenantId).loadHub(superAdminExp).isFailure)

    // 4. Copilot cross-employee param guard
    val empCopCtx = CopilotContext(tenantId, "Co", "emp-preview-0142", "Budi", NexRole.EMPLOYEE)
    val deniedTool = CopilotToolExecutor().executeTool(
      "get_my_payslip_explanation",
      mapOf("employee_id" to "emp-sup-siti"),
      empCopCtx,
      emptyList(),
      mutableListOf(),
    )
    assertTrue(deniedTool.isFailure)

    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
    assertTrue("Local deterministic security audit completed cleanly (${elapsedMs}ms)", elapsedMs >= 0L)
  }
}
