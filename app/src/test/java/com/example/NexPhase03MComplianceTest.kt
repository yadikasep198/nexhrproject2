package com.example.feature.compliance

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.core.model.NexRole
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.compliance.domain.ComplianceExportResult
import com.example.feature.compliance.domain.ComplianceReportExporter
import com.example.feature.compliance.domain.ComplianceReportPayload
import com.example.feature.compliance.domain.ComplianceRepository
import com.example.feature.compliance.domain.ComputeComplianceScoreUseCase
import com.example.feature.compliance.domain.ComputeNextRecurrenceDeadlineUseCase
import com.example.feature.compliance.domain.ExportFormat
import com.example.feature.compliance.domain.SignedComplianceUrlResult
import com.example.feature.compliance.domain.ValidateCapaTransitionUseCase
import com.example.feature.compliance.domain.ValidateComplianceSettingsUseCase
import com.example.feature.compliance.domain.ValidateEvidenceUploadUseCase
import com.example.feature.compliance.domain.ValidateObligationTransitionUseCase
import com.example.feature.compliance.presentation.ComplianceHubViewModel
import com.example.feature.compliance.presentation.ComplianceUiEvent
import com.example.feature.compliance.ui.ComplianceHubScreen
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class NexPhase03MComplianceTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  private fun repoRoot(): File {
    var dir = File(System.getProperty("user.dir") ?: ".")
    repeat(5) {
      if (File(dir, "supabase/migrations").exists()) return dir
      dir = dir.parentFile ?: dir
    }
    return File(System.getProperty("user.dir") ?: ".")
  }

  @Test
  fun migration67_enforcesZeroAnon_privateStorage_manualRegulatory_auditSchema_andSafeRealtime() {
    val sqlFile = File(repoRoot(), "supabase/migrations/20270106_phase03m_workforce_compliance_governance_engine.sql")
    assertTrue("Migration #67 file missing", sqlFile.exists())
    val sql = sqlFile.readText()

    val nonCommentSql = sql.lineSequence().map { it.substringBefore("--") }.joinToString("\n")
    assertFalse("Must not contain TO anon", nonCommentSql.contains(Regex("""\bTO\s+anon\b""", RegexOption.IGNORE_CASE)))
    assertFalse("Must not GRANT EXECUTE to anon", nonCommentSql.contains(Regex("""GRANT\s+EXECUTE.*TO\s+anon\b""", RegexOption.IGNORE_CASE)))

    assertTrue(sql.contains("compliance-evidence-private"))
    assertTrue(sql.contains("public = false"))
    assertTrue(sql.contains("10485760"))
    assertTrue(sql.contains("JOIN public.roles r ON r.id = m.role_id"))
    assertTrue(sql.contains("MANUAL_ONLY"))
    assertTrue(sql.contains("trg_cmp_status_history_immutable"))
    assertTrue(sql.contains("trg_cmp_policy_ack_immutable"))
    assertTrue(sql.contains("trg_cmp_policy_version_immutable"))
    assertTrue(sql.contains("APPLICABLE_RATIO_V1"))
    assertTrue(sql.contains("recipient_employee_id"))
    assertTrue(sql.contains("e.auth_user_id"))
    assertTrue(sql.contains("e.is_active = true"))
    assertFalse("audit_logs must use metadata JSONB instead of missing outcome column", sql.contains("audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, outcome"))

    val pubBlock = sql.substringAfter("-- 14. Safe Realtime Publication")
    listOf(
      "compliance_evidence",
      "compliance_notifications",
      "hr_policy_acknowledgments",
      "compliance_audit_findings",
      "compliance_status_history",
    ).forEach { sensitive ->
      assertFalse("Sensitive table $sensitive must NEVER be in Realtime publication", pubBlock.contains(sensitive))
      assertFalse("Sensitive table $sensitive must NEVER be in COMPLIANCE_TABLES", sensitive in SupabaseRealtimeClient.COMPLIANCE_TABLES)
    }

    assertEquals(
      setOf(
        "compliance_obligations",
        "hr_policy_versions",
        "compliance_audits",
        "compliance_corrective_actions",
        "regulatory_impact_assessments",
      ),
      SupabaseRealtimeClient.COMPLIANCE_TABLES,
    )
  }

  @Test
  fun gatewayAndAllSixRoleShells_wirePhase03MEndToEnd() {
    val root = repoRoot()
    val gateway = File(root, "supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "case \"cmp_bootstrap\":",
      "case \"cmp_upsert_settings\":",
      "case \"cmp_upsert_obligation\":",
      "case \"cmp_update_obligation_status\":",
      "case \"cmp_evidence_upload_url\":",
      "case \"cmp_evidence_download_url\":",
      "case \"cmp_upsert_policy\":",
      "case \"cmp_publish_policy\":",
      "case \"cmp_acknowledge_policy\":",
      "case \"cmp_register_regulatory_change\":",
      "case \"cmp_upsert_regulatory_impact\":",
      "case \"cmp_upsert_audit\":",
      "case \"cmp_upsert_finding\":",
      "case \"cmp_transition_capa\":",
      "case \"cmp_process_alerts\":",
      "case \"cmp_export_report\":",
    ).forEach { action -> assertTrue("Gateway missing $action", gateway.contains(action)) }

    val shellChecks = mapOf(
      "src/main/java/com/example/core/navigation/NexAppRoot.kt" to "emp_open_compliance_hub_btn",
      "src/main/java/com/example/feature/hr/presentation/HrAppShell.kt" to "hr_open_compliance_hub_btn",
      "src/main/java/com/example/feature/manager/presentation/ManagerAppShell.kt" to "mgr_open_compliance_hub_btn",
      "src/main/java/com/example/feature/supervisor/presentation/SupervisorAppShell.kt" to "sup_open_compliance_hub_btn",
      "src/main/java/com/example/feature/tenant/presentation/TenantAppShell.kt" to "tnt_open_compliance_hub_btn",
      "src/main/java/com/example/feature/payroll/presentation/PayrollAppShell.kt" to "pay_open_compliance_hub_btn",
    )
    shellChecks.forEach { (rel, tag) ->
      val text = File(root, rel).readText()
      assertTrue("$rel missing tag $tag", text.contains(tag))
      assertTrue("$rel missing ComplianceHubHost", text.contains("ComplianceHubHost"))
    }
  }

  @Test
  fun remoteMapper_treatsJsonNullAsRealNullWithoutLiteralNullStrings() {
    val root = JSONObject().put(
      "obligations",
      JSONArray().put(
        JSONObject()
          .put("id", "ob-1")
          .put("code", "CMP-01")
          .put("title", "Wajib Lapor")
          .put("department_id", JSONObject.NULL)
          .put("branch_id", JSONObject.NULL)
          .put("assigned_employee_id", JSONObject.NULL)
          .put("verified_at", JSONObject.NULL),
      ),
    )
    val parsed = ComplianceRemoteMapper.parseSnapshot(root)
    assertEquals(1, parsed.obligations.size)
    assertNull(parsed.obligations.first().departmentId)
    assertNull(parsed.obligations.first().branchId)
    assertNull(parsed.obligations.first().assignedEmployeeId)
    assertNull(parsed.obligations.first().verifiedAt)
  }

  @Test
  fun domainValidators_enforceScoreFormula_recurrence_dualControl_andStorageLimits() {
    val scoreUseCase = ComputeComplianceScoreUseCase()
    val obligations = listOf(
      ComplianceObligationItem("1", "C1", "PKWT", status = ComplianceObligationStatus.COMPLIANT, dueDate = "2027-02-01"),
      ComplianceObligationItem("2", "C2", "BPJS", status = ComplianceObligationStatus.COMPLIANT, dueDate = "2027-02-05"),
      ComplianceObligationItem("3", "C3", "K3", status = ComplianceObligationStatus.IN_PROGRESS, dueDate = "2027-01-10"),
      ComplianceObligationItem("4", "C4", "Asing", status = ComplianceObligationStatus.NOT_APPLICABLE, dueDate = "2027-01-15"),
    )
    val score = scoreUseCase(obligations, "2027-01-01")
    // 2 compliant out of 3 applicable (NOT_APPLICABLE excluded) = 66.7%
    assertEquals(66.7, score.complianceScorePct, 0.05)
    assertEquals(1, score.upcomingDeadlinesCount)

    val rec = ComputeNextRecurrenceDeadlineUseCase()
    assertEquals("2027-04-01", rec("2027-01-01", ComplianceRecurrence.QUARTERLY))
    assertNull(rec("2027-01-01", ComplianceRecurrence.NONE))

    val evidenceCheck = ValidateEvidenceUploadUseCase()
    assertTrue(evidenceCheck("sk_pkwt.pdf", "application/pdf", 2048L).isSuccess)
    assertTrue(evidenceCheck("../secret.pdf", "application/pdf", 2048L).isFailure)
    assertTrue(evidenceCheck("oversize.pdf", "application/pdf", 10_485_761L).isFailure)
    assertTrue(evidenceCheck("macro.exe", "application/x-msdownload", 2048L).isFailure)

    val obCheck = ValidateObligationTransitionUseCase()
    assertTrue(obCheck(ComplianceObligationStatus.COMPLIANT, "emp-1", "emp-1", true).isFailure)
    assertTrue(obCheck(ComplianceObligationStatus.COMPLIANT, "emp-1", "emp-2", false).isFailure)
    assertTrue(obCheck(ComplianceObligationStatus.COMPLIANT, "emp-1", "emp-2", true).isSuccess)

    val capaCheck = ValidateCapaTransitionUseCase()
    assertTrue(capaCheck(CapaStatus.OPEN, CapaStatus.CLOSED, "emp-1", "emp-2", true).isFailure)
    assertTrue(capaCheck(CapaStatus.PENDING_VERIFICATION, CapaStatus.CLOSED, "emp-1", "emp-1", true).isFailure)
    assertTrue(capaCheck(CapaStatus.PENDING_VERIFICATION, CapaStatus.CLOSED, "emp-1", "emp-2", true).isSuccess)

    val settingsCheck = ValidateComplianceSettingsUseCase()
    assertTrue(settingsCheck(ComplianceTenantSettings(signedUrlTtlSeconds = 300)).isFailure)
    assertTrue(settingsCheck(ComplianceTenantSettings(maxEvidenceSizeBytes = 20_000_000L)).isFailure)
    assertTrue(settingsCheck(ComplianceTenantSettings()).isSuccess)
  }

  @Test
  fun reportExporter_writesValidUtf8CsvAndAndroidPdfDocument() {
    val payload = ComplianceReportPayload(
      reportType = ComplianceReportType.OVERVIEW,
      generatedAt = "2027-01-06T09:00:00Z",
      headers = listOf("Kode", "Kewajiban", "Status"),
      rows = listOf(listOf("CMP-01", "Pelaporan PKWT, \"Triwulan\"", "COMPLIANT")),
    )
    val tmpDir = File(System.getProperty("java.io.tmpdir") ?: "/tmp", "nexhr_cmp_export_${System.nanoTime()}")
    try {
      val csvRes = ComplianceReportExporter.exportToDirectory(tmpDir, payload, "PT Maju Bersama", ExportFormat.CSV)
      assertTrue(csvRes.isSuccess)
      val csvOut = csvRes.getOrThrow()
      val csvText = File(csvOut.absolutePath).readText(Charsets.UTF_8)
      assertTrue(csvText.contains("\"Pelaporan PKWT, \"\"Triwulan\"\"\""))
      assertEquals(1, csvOut.rowCount)

      val pdfRes = ComplianceReportExporter.exportToDirectory(tmpDir, payload, "PT Maju Bersama", ExportFormat.PDF)
      assertTrue(pdfRes.isSuccess)
      val pdfFile = File(pdfRes.getOrThrow().absolutePath)
      assertTrue(pdfFile.exists() && pdfFile.length() > 100L)
      assertEquals("%PDF", pdfFile.readBytes().take(4).toByteArray().toString(Charsets.US_ASCII))
    } finally {
      tmpDir.deleteRecursively()
    }
  }

  @Test
  fun roleGuard_mapsComplianceOfficerToHrManagerAndTenantOwner_andRedactsEmployeeScope() {
    val raw = ComplianceHubSnapshot(
      obligations = listOf(
        ComplianceObligationItem("ob-1", "C-1", "Tugas Budi", assignedEmployeeId = "emp-1"),
        ComplianceObligationItem("ob-2", "C-2", "Tugas Rina", assignedEmployeeId = "emp-2"),
      ),
      policies = listOf(
        HrPolicyVersionItem("p1", "POL-1", "Tata Tertib", versionId = "v1", status = PolicyVersionStatus.PUBLISHED, audienceScope = PolicyAudienceScope.ALL_EMPLOYEES),
        HrPolicyVersionItem("p2", "POL-2", "Draf Internal", versionId = "v2", status = PolicyVersionStatus.DRAFT, audienceScope = PolicyAudienceScope.ALL_EMPLOYEES),
      ),
      regulatoryImpacts = listOf(RegulatoryImpactItem("r1", "s1", "PP 35/2021", "PKWT")),
      audits = listOf(ComplianceAuditItem("a1", "AUD-1", "Audit Q1")),
      evidence = listOf(ComplianceEvidenceItem("ev1", "OBLIGATION", "ob-1", "SK")),
    )

    val officer = ComplianceRoleGuard.redactSnapshot(NexRole.HR_MANAGER, "emp-hr", null, null, raw)
    assertTrue(officer.permissions.isComplianceOfficer)
    assertEquals(2, officer.obligations.size)
    assertEquals(2, officer.policies.size)
    assertEquals(1, officer.audits.size)

    val owner = ComplianceRoleGuard.redactSnapshot(NexRole.TENANT_OWNER, null, null, null, raw)
    assertTrue(owner.permissions.isComplianceOfficer)
    assertTrue(owner.permissions.canPublishPolicies)

    val employee = ComplianceRoleGuard.redactSnapshot(NexRole.EMPLOYEE, "emp-1", null, null, raw)
    assertFalse(employee.permissions.isComplianceOfficer)
    assertEquals(listOf("ob-1"), employee.obligations.map { it.id })
    assertEquals(listOf("p1"), employee.policies.map { it.policyId })
    assertTrue(employee.audits.isEmpty())
    assertTrue(employee.regulatoryImpacts.isEmpty())
    assertTrue(employee.evidence.isEmpty())
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun viewModel_clearsStaleCacheOnTenantSwitch_blocksSelfVerify_andEmitsExportEvent() = runTest {
    val testDispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(testDispatcher)
    val repo = FakeComplianceRepository()
    val tmpDir = File(System.getProperty("java.io.tmpdir") ?: "/tmp", "nexhr_cmp_vm_${System.nanoTime()}")
    val vm = ComplianceHubViewModel(repo)
    val events = mutableListOf<ComplianceUiEvent>()
    val collectJob = launch { vm.events.collect { events += it } }
    advanceUntilIdle()
    try {
      val actorA = AttendanceActorContext(
        authUserId = "u-hr",
        tenantId = "tenant-a",
        companyName = "PT Alpha",
        role = NexRole.HR_MANAGER,
        fullName = "Sari Officer",
        employeeId = "emp-hr",
      )
      vm.initialize(actorA)
      advanceUntilIdle()
      assertEquals("tenant-a", vm.uiState.value.activeTenantId)
      assertEquals(1, vm.uiState.value.snapshot.obligations.size)

      // Self-verification attempt must fail fast before hitting network
      vm.updateObligationStatus(
        actorA,
        ComplianceObligationItem("ob-self", "C-SELF", "Self Task", assignedEmployeeId = "emp-hr"),
        ComplianceObligationStatus.COMPLIANT,
        "Selesai sendiri",
      )
      advanceUntilIdle()
      assertTrue(events.any { it is ComplianceUiEvent.Feedback && it.isError })

      // Authorized export emits ReportExportReady
      vm.exportReport(actorA, ComplianceReportType.OVERVIEW, ExportFormat.CSV, tmpDir)
      advanceUntilIdle()
      val exported = events.filterIsInstance<ComplianceUiEvent.ReportExportReady>().firstOrNull()
      assertTrue(exported != null && exported.export.fileName.endsWith(".csv"))

      // Switch to Tenant B clears cached state cleanly
      val actorB = actorA.copy(tenantId = "tenant-b", companyName = "PT Beta")
      vm.initialize(actorB)
      advanceUntilIdle()
      assertEquals("tenant-b", vm.uiState.value.activeTenantId)
      assertEquals(1, repo.clearCount)
    } finally {
      collectJob.cancel()
      tmpDir.deleteRecursively()
      Dispatchers.resetMain()
    }
  }

  @Test
  fun complianceHubScreen_rendersDashboardScore_obligations_policies_andAuditCapaInBahasaIndonesia() {
    val officer = AttendanceActorContext(
      authUserId = "u-hr",
      tenantId = "tenant-1",
      companyName = "PT Nusantara Jaya",
      role = NexRole.HR_MANAGER,
      fullName = "Dewi Compliance",
      employeeId = "emp-officer",
    )
    val snapshot = ComplianceHubSnapshot(
      permissions = CompliancePermissions(
        isComplianceOfficer = true,
        isHrStaff = true,
        canViewDashboard = true,
        canManageObligations = true,
        canVerifyObligations = true,
        canManagePolicies = true,
        canPublishPolicies = true,
        canManageRegulatory = true,
        canManageAudits = true,
        canManageCapa = true,
        canExportReports = true,
      ),
      obligations = listOf(
        ComplianceObligationItem(
          id = "ob-101",
          code = "CMP-PKWT-01",
          title = "Pelaporan PKWT Triwulan I",
          domainCategory = ComplianceDomainCategory.PKWT_PKWTT,
          legalSourceRef = "PP 35/2021 Pasal 14",
          dueDate = "2027-02-15",
          status = ComplianceObligationStatus.COMPLIANT,
        ),
      ),
      policies = listOf(
        HrPolicyVersionItem(
          policyId = "pol-1",
          policyCode = "POL-K3-01",
          title = "Standar Keselamatan Kerja K3",
          category = PolicyCategory.HEALTH_SAFETY_K3,
          versionId = "ver-1",
          versionNumber = 1,
          contentBody = "Seluruh karyawan wajib mematuhi prosedur K3 di area kerja.",
          effectiveDate = "2027-01-01",
          status = PolicyVersionStatus.PUBLISHED,
          acknowledgedCount = 42,
        ),
      ),
      audits = listOf(
        ComplianceAuditItem("aud-1", "AUD-2027-01", "Audit Kepatuhan BPJS", scheduledDate = "2027-01-20", status = AuditStatus.IN_PROGRESS, findingsCount = 1),
      ),
      capas = listOf(
        ComplianceCapaItem("capa-1", "f-1", "aud-1", title = "Rekonsiliasi Iuran BPJS TK", dueDate = "2027-01-30", status = CapaStatus.IN_PROGRESS),
      ),
      metrics = ComplianceMetricsSummary(
        complianceScorePct = 92.5,
        totalObligations = 12,
        compliantCount = 11,
        openCapaCount = 1,
        departmentScores = listOf(ScopeScoreItem("d1", "Operasional", 6, 6, 100.0)),
      ),
    )

    composeTestRule.setContent {
      MaterialTheme {
        ComplianceHubScreen(
          actor = officer,
          snapshot = snapshot,
          syncState = ComplianceSyncState.Success("2027-01-06T09:00:00Z"),
          realtimeState = RealtimeConnectionState.CONNECTED,
          isStale = false,
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Kepatuhan & Tata Kelola HR").assertIsDisplayed()
    composeTestRule.onNodeWithTag("compliance_score_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("92.5%").assertIsDisplayed()
    composeTestRule.onNodeWithTag("compliance_dashboard_list").performScrollToNode(hasTestTag("compliance_export_card"))
    composeTestRule.onNodeWithTag("compliance_export_csv_btn").assertIsDisplayed()

    composeTestRule.onNodeWithText("Kewajiban").performClick()
    composeTestRule.onNodeWithTag("compliance_obligation_card_ob-101").assertIsDisplayed()

    composeTestRule.onNodeWithText("Kebijakan HR").performClick()
    composeTestRule.onNodeWithTag("compliance_policy_card_ver-1").assertIsDisplayed()

    composeTestRule.onNodeWithText("Audit & CAPA").performClick()
    composeTestRule.onNodeWithTag("compliance_audit_card_aud-1").assertIsDisplayed()
    composeTestRule.onNodeWithTag("compliance_audit_list").performScrollToNode(hasTestTag("compliance_capa_card_capa-1"))
    composeTestRule.onNodeWithTag("compliance_capa_card_capa-1").assertIsDisplayed()
  }

  private class FakeComplianceRepository : ComplianceRepository {
    var clearCount = 0
    private val _snapshot = MutableStateFlow(ComplianceHubSnapshot())
    override val snapshot: StateFlow<ComplianceHubSnapshot> = _snapshot.asStateFlow()
    private val _syncState = MutableStateFlow<ComplianceSyncState>(ComplianceSyncState.Idle)
    override val syncState: StateFlow<ComplianceSyncState> = _syncState.asStateFlow()
    private val _realtimeState = MutableStateFlow(RealtimeConnectionState.CONNECTED)
    override val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()
    private val _lastSynced = MutableStateFlow<Long?>(null)
    override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSynced.asStateFlow()
    private val _isStale = MutableStateFlow(false)
    override val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

    override fun attachSuspendTokenProvider(provider: (suspend () -> String?)?) {}
    override fun updateRealtimeState(state: RealtimeConnectionState) { _realtimeState.value = state }
    override fun clearForTenantSwitch(newTenantId: String) {
      clearCount++
      _snapshot.value = ComplianceHubSnapshot()
    }

    override suspend fun refresh(actor: AttendanceActorContext, filter: ComplianceFilter, bearerJwt: String?, forceRefresh: Boolean): Result<ComplianceHubSnapshot> {
      val s = ComplianceHubSnapshot(
        syncedAt = "2027-01-06T09:00:00Z",
        permissions = CompliancePermissions(isComplianceOfficer = true, isHrStaff = true, canExportReports = true),
        obligations = listOf(ComplianceObligationItem("ob-1", "CMP-01", "Wajib Lapor", assignedEmployeeId = "emp-other")),
      )
      _snapshot.value = s
      _syncState.value = ComplianceSyncState.Success(s.syncedAt)
      return Result.success(s)
    }

    override suspend fun onRealtimeEvent(actor: AttendanceActorContext, table: String, eventKey: String, bearerJwt: String?) {}
    override suspend fun upsertSettings(actor: AttendanceActorContext, settings: ComplianceTenantSettings, bearerJwt: String?) = Result.success(Unit)
    override suspend fun upsertObligation(actor: AttendanceActorContext, obligationId: String?, code: String, title: String, description: String, domainCategory: ComplianceDomainCategory, legalSourceRef: String, scopeType: String, departmentId: String?, branchId: String?, assignedEmployeeId: String?, recurrence: ComplianceRecurrence, dueDate: String, reminderDaysBefore: Int, severity: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun updateObligationStatus(actor: AttendanceActorContext, obligationId: String, targetStatus: ComplianceObligationStatus, notes: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun requestEvidenceUploadUrl(actor: AttendanceActorContext, entityType: String, entityId: String, title: String, filename: String, mimeType: String, sizeBytes: Long, bearerJwt: String?) = Result.success(SignedComplianceUrlResult("ev-1", "https://example.invalid/up", 120))
    override suspend fun requestEvidenceDownloadUrl(actor: AttendanceActorContext, evidenceId: String, bearerJwt: String?) = Result.success(SignedComplianceUrlResult(evidenceId, "https://example.invalid/down", 120))
    override suspend fun upsertPolicy(actor: AttendanceActorContext, policyId: String?, policyCode: String, title: String, category: PolicyCategory, audienceScope: PolicyAudienceScope, departmentId: String?, branchId: String?, requiresAcknowledgment: Boolean, reviewCycleMonths: Int, summary: String, contentBody: String, changeNotes: String, effectiveDate: String, expirationDate: String?, bearerJwt: String?) = Result.success(Unit)
    override suspend fun publishPolicyVersion(actor: AttendanceActorContext, versionId: String, targetStatus: PolicyVersionStatus, bearerJwt: String?) = Result.success(Unit)
    override suspend fun acknowledgePolicyVersion(actor: AttendanceActorContext, versionId: String, note: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun registerRegulatoryChange(actor: AttendanceActorContext, regulationNumber: String, title: String, issuingInstitution: String, category: String, publicationDate: String?, effectiveDate: String?, changeSummary: String, affectedProcess: String, targetModule: String, impactNote: String, recommendedAction: String, dueDate: String?, bearerJwt: String?) = Result.success(Unit)
    override suspend fun updateRegulatoryImpact(actor: AttendanceActorContext, impactId: String, status: String, reviewNote: String, recommendedAction: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun upsertAudit(actor: AttendanceActorContext, auditId: String?, auditCode: String, title: String, auditType: String, scopeSummary: String, departmentId: String?, branchId: String?, scheduledDate: String, status: AuditStatus, summaryNotes: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun createFindingAndCapa(actor: AttendanceActorContext, auditId: String, title: String, description: String, severity: AuditSeverity, ownerEmployeeId: String?, dueDate: String?, capaTitle: String, capaActionPlan: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun transitionCapa(actor: AttendanceActorContext, capaId: String, targetStatus: CapaStatus, notes: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun processAlerts(actor: AttendanceActorContext, bearerJwt: String?) = Result.success(1)
    override suspend fun fetchAuthorizedReport(actor: AttendanceActorContext, reportType: ComplianceReportType, bearerJwt: String?) = Result.success(
      ComplianceReportPayload(reportType, "2027-01-06T09:00:00Z", listOf("Kode", "Judul"), listOf(listOf("CMP-01", "Wajib Lapor"))),
    )
  }
}
