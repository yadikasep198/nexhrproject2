package com.example

import com.example.core.model.NexRole
import com.example.feature.regulatory.core.data.PreviewRegulatoryRepository
import com.example.feature.regulatory.core.domain.ImpactReviewStatus
import com.example.feature.regulatory.core.domain.MonitoringMode
import com.example.feature.regulatory.core.domain.RegulationStatus
import com.example.feature.regulatory.core.domain.RegulatoryAnalysisRecord
import com.example.feature.regulatory.core.domain.RegulatoryCategory
import com.example.feature.regulatory.core.domain.RegulatoryContext
import com.example.feature.regulatory.core.domain.RegulatoryDomainRules
import com.example.feature.regulatory.core.domain.RegulatoryPermissions
import com.example.feature.regulatory.core.domain.RegulatoryRelationType
import com.example.feature.regulatory.core.domain.RegulatoryVersionRecord
import com.example.feature.regulatory.core.domain.UnavailableBackendAnalysisService
import com.example.feature.regulatory.core.domain.VerificationStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase09AUnitTest {

  private val hrMgrCtx = RegulatoryContext("tenant-nex-demo", "PT NexHR", "u-hr-mgr", "Ratna Dewi", NexRole.HR_MANAGER)
  private val hrAdmCtx = RegulatoryContext("tenant-nex-demo", "PT NexHR", "u-hr-adm", "Dina", NexRole.HR_ADMIN)
  private val payrollCtx = RegulatoryContext("tenant-nex-demo", "PT NexHR", "u-pay", "Maya", NexRole.PAYROLL_ADMIN)
  private val supCtx = RegulatoryContext("tenant-nex-demo", "PT NexHR", "u-sup", "Andi", NexRole.SUPERVISOR)
  private val empCtx = RegulatoryContext("tenant-nex-demo", "PT NexHR", "u-emp", "Budi", NexRole.EMPLOYEE)
  private val ownerCtx = RegulatoryContext("tenant-nex-demo", "PT NexHR", "u-own", "Rendra", NexRole.TENANT_OWNER)

  @Test
  fun effective_date_evaluation_preserves_historical_versions_without_overwriting() {
    val versions =
      listOf(
        RegulatoryVersionRecord("v1", "s1", "v1 (2003)", "Asli", "2003-03-25", "2023-03-31", RegulationStatus.AMENDED, "ref1", "2026-12-27", false),
        RegulatoryVersionRecord("v2", "s1", "v2 (2023)", "Diubah UU 6/2023", "2023-03-31", null, RegulationStatus.ACTIVE, "ref2", "2026-12-27", true),
      )
    assertEquals("v1", RegulatoryDomainRules.evaluateEffectiveVersion(versions, "2019-05-01")?.id)
    assertEquals("v2", RegulatoryDomainRules.evaluateEffectiveVersion(versions, "2026-12-27")?.id)
  }

  @Test
  fun initial_inventory_contains_required_regulations_with_honest_unverified_and_manual_monitoring() = runTest {
    val repo = PreviewRegulatoryRepository()
    val sources = repo.loadSources(hrMgrCtx).getOrThrow()
    assertTrue(sources.size >= 9)
    val uu13 = sources.first { it.id == "reg-uu-13-2003" }
    assertTrue(uu13.relationships.any { it.relationType == RegulatoryRelationType.AMENDED_BY })
    assertEquals(VerificationStatus.PENDING_VERIFICATION, uu13.verificationStatus)
    assertEquals(MonitoringMode.MANUAL_ONLY, uu13.monitoringMode)
    // No fabricated official URLs on unverified seed inventory
    assertTrue(sources.all { it.officialSourceUrl == null })
  }

  @Test
  fun verification_requires_authority_and_official_url_and_writes_audit_log() = runTest {
    val repo = PreviewRegulatoryRepository()
    assertTrue(repo.verifySource(hrAdmCtx, "reg-pp-35-2021", VerificationStatus.MANUALLY_REVIEWED).isFailure)
    assertTrue(repo.verifySource(hrMgrCtx, "reg-pp-35-2021", VerificationStatus.VERIFIED).isFailure) // No URL yet!
    val manualRev = repo.verifySource(hrMgrCtx, "reg-pp-35-2021", VerificationStatus.MANUALLY_REVIEWED).getOrThrow()
    assertEquals(VerificationStatus.MANUALLY_REVIEWED, manualRev.verificationStatus)
    val audits = repo.loadAuditLogs(hrMgrCtx).getOrThrow()
    assertTrue(audits.any { it.action == "SOURCE_VERIFICATION_MANUALLY_REVIEWED" })
  }

  @Test
  fun invalid_or_insecure_source_url_is_rejected() = runTest {
    val repo = PreviewRegulatoryRepository()
    assertTrue(
      repo.registerManualSource(hrMgrCtx, "PER-01", "Judul Uji Valid", "Kemnaker", RegulatoryCategory.KETENAGAKERJAAN, "2026-12-01", "http://insecure.example", "Ref").isFailure
    )
    assertTrue(
      repo.registerManualSource(hrMgrCtx, "PER-02", "Judul Uji Valid", "Kemnaker", RegulatoryCategory.KETENAGAKERJAAN, "invalid-date", null, "Ref").isFailure
    )
  }

  @Test
  fun ai_analysis_provenance_enforces_preliminary_only_and_backend_service_stays_honest_blocked() = runTest {
    val repo = PreviewRegulatoryRepository()
    val anl = repo.loadAnalyses(hrMgrCtx).getOrThrow().first()
    assertTrue(RegulatoryDomainRules.validateAiAnalysisProvenance(anl).isSuccess)
    assertTrue(anl.isPreliminaryOnly)

    val badCertified = RegulatoryAnalysisRecord(
      "bad", "s1", "UU 1", "v1", "doc", "pasal 1", "sum", emptyList(), emptyList(), emptySet(), emptyList(), "now", "high", "none",
      isPreliminaryOnly = false,
    )
    assertTrue(RegulatoryDomainRules.validateAiAnalysisProvenance(badCertified).isFailure)

    val src = repo.loadSources(hrMgrCtx).getOrThrow().first()
    val aiAttempt = UnavailableBackendAnalysisService().requestPreliminaryAnalysis(hrMgrCtx, src)
    assertTrue(aiAttempt.isFailure)
  }

  @Test
  fun tenant_isolation_and_8_role_permission_matrix_block_unauthorized_and_employee_access() = runTest {
    val repo = PreviewRegulatoryRepository()
    // Ordinary Employee blocked from internal registry, impacts, analyses, and actions
    assertFalse(empCtx.canAccessInternalHub)
    assertTrue(repo.loadSources(empCtx).isFailure)
    assertTrue(repo.loadImpacts(empCtx).isFailure)
    assertTrue(repo.loadAnalyses(empCtx).isFailure)
    assertTrue(repo.loadActions(empCtx).isFailure)

    // Payroll sees ONLY payroll-scoped impacts
    val payImpacts = repo.loadImpacts(payrollCtx).getOrThrow()
    assertTrue(payImpacts.all { it.targetModule == "PAYROLL" && it.tenantId == "tenant-nex-demo" })

    // Supervisor sees ONLY operational impacts
    val supImpacts = repo.loadImpacts(supCtx).getOrThrow()
    assertTrue(supImpacts.all { it.targetModule in setOf("SUPERVISOR", "ATTENDANCE") })

    // Cross-tenant record is never leaked to HR Manager or Owner
    val hrImpacts = repo.loadImpacts(hrMgrCtx).getOrThrow()
    assertTrue(hrImpacts.none { it.tenantId == "tenant-other-999" })
    val notifs = repo.loadNotifications(ownerCtx).getOrThrow()
    assertTrue(notifs.none { it.tenantId == "tenant-other-999" })
  }

  @Test
  fun live_regulatory_context_uses_only_server_resolved_membership_permissions() {
    val restrictedHrContext = RegulatoryContext(
      tenantId = "tenant-nex-demo",
      companyName = "PT NexHR",
      actorId = "u-hr",
      actorName = "HR",
      role = NexRole.HR_MANAGER,
      permissions = setOf(RegulatoryPermissions.POLICY_ANNOUNCEMENT_VIEW),
    )
    assertFalse(restrictedHrContext.canAccessInternalHub)
    assertFalse(restrictedHrContext.canVerifySource)
    assertTrue(restrictedHrContext.hasPermission(RegulatoryPermissions.POLICY_ANNOUNCEMENT_VIEW))

    // A missing/empty server permission list must not fall back to role-derived grants.
    val missingPermissionsContext = restrictedHrContext.copy(permissions = emptySet())
    assertFalse(missingPermissionsContext.canAccessInternalHub)
    assertFalse(missingPermissionsContext.canViewConfidentialAssessments)
  }

  @Test
  fun discrepancy_claim_without_sufficient_evidence_is_blocked() = runTest {
    val repo = PreviewRegulatoryRepository()
    val attempt = repo.updateImpactStatus(hrMgrCtx, "imp-att-01", ImpactReviewStatus.PERLU_TINDAKAN)
    assertTrue(attempt.isFailure) // hasSufficientEvidence = false!
    val valid = repo.updateImpactStatus(hrMgrCtx, "imp-pdp-01", ImpactReviewStatus.SELESAI_DIVERIFIKASI).getOrThrow()
    assertEquals(ImpactReviewStatus.SELESAI_DIVERIFIKASI, valid.status)
  }

  @Test
  fun action_center_workflow_tracks_checklist_comments_and_approval() = runTest {
    val repo = PreviewRegulatoryRepository()
    val toggled = repo.toggleActionChecklist(hrMgrCtx, "act-reg-01", 0).getOrThrow()
    assertNotNull(toggled)
    assertTrue(toggled.checklist[0].second)
    val commented = repo.addActionComment(hrMgrCtx, "act-reg-01", "Jadwal review dikonfirmasi.").getOrThrow()
    assertTrue(commented.comments.any { it.body.contains("Jadwal review") })
    // Payroll cannot approve final review
    assertTrue(repo.approveAction(payrollCtx, "act-reg-01").isFailure)
    val approved = repo.approveAction(ownerCtx, "act-reg-01").getOrThrow()
    assertTrue(approved.isApproved)
    assertTrue(hrMgrCtx.hasPermission(RegulatoryPermissions.REVIEW_APPROVE))
  }

  @Test
  fun change_events_explicitly_report_manual_detection() = runTest {
    val repo = PreviewRegulatoryRepository()
    val ev = repo.recordManualChangeEvent(hrMgrCtx, "reg-pp-36-2021", "Update catatan manual aturan pengupahan.").getOrThrow()
    assertFalse(ev.isAutoDetected)
    assertTrue(ev.detectionSource.contains("Manual"))
  }
}
