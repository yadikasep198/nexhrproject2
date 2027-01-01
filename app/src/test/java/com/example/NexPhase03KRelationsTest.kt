package com.example.feature.relations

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
import com.example.feature.relations.domain.ApplyErKAnonymityUseCase
import com.example.feature.relations.domain.RelationsRepository
import com.example.feature.relations.domain.SignedEvidenceUrlResult
import com.example.feature.relations.domain.ValidateErCaseTransitionUseCase
import com.example.feature.relations.domain.ValidateErEvidenceUploadUseCase
import com.example.feature.relations.domain.ValidateErPrivacyModeUseCase
import com.example.feature.relations.domain.ValidateErSettingsUseCase
import com.example.feature.relations.presentation.RelationsHubViewModel
import com.example.feature.relations.presentation.RelationsUiEvent
import com.example.feature.relations.ui.RelationsHubScreen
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexPhase03KRelationsTest {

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
  fun migration65_enforcesZeroAnon_privateStorage_immutableFindings_andSafeRealtime() {
    val sqlFile = File(repoRoot(), "supabase/migrations/20270104_phase03k_employee_relations_engine.sql")
    assertTrue("Migration #65 file missing", sqlFile.exists())
    val sql = sqlFile.readText()

    val nonCommentSql = sql.lineSequence()
      .filterNot { it.trimStart().startsWith("--") }
      .joinToString("\n")
    assertFalse("Must not contain TO anon policies", nonCommentSql.contains(Regex("""TO\s+anon\b""", RegexOption.IGNORE_CASE)))
    assertFalse("Must not GRANT EXECUTE to anon", nonCommentSql.contains(Regex("""GRANT\s+EXECUTE.*TO\s+anon\b""", RegexOption.IGNORE_CASE)))
    assertTrue("Default anonymous must be false", sql.contains("allow_anonymous_reporting boolean NOT NULL DEFAULT false"))
    assertTrue("Default k-anonymity must be 5", sql.contains("min_aggregation_threshold integer NOT NULL DEFAULT 5"))
    assertTrue("Vault separation CHECK missing", sql.contains("identified_reporter_employee_id IS NULL AND identified_reporter_user_id IS NULL"))
    assertTrue("Finalized finding lock trigger missing", sql.contains("trg_er_finding_finalized_lock"))
    assertTrue("Private storage bucket missing", sql.contains("'er-case-evidence', 'er-case-evidence', false, 10485760"))
    assertTrue("Non-automatic disciplinary invariant missing", sql.contains("auto_action_blocked boolean NOT NULL DEFAULT true CHECK (auto_action_blocked = true)"))
    assertTrue("Payroll isolation invariant missing", sql.contains("payroll_impact_blocked boolean NOT NULL DEFAULT true CHECK (payroll_impact_blocked = true)"))
    assertTrue("Non-legal-advice invariant missing", sql.contains("is_legal_advice boolean NOT NULL DEFAULT false CHECK (is_legal_advice = false)"))
    assertTrue("Reuses existing regulatory_references table", sql.contains("regulatory_reference_id"))

    val pubBlock = sql.substringAfter("-- 32. Safe Realtime Publication")
    listOf(
      "confidential_report_identities",
      "investigation_findings",
      "investigation_evidence",
      "investigation_interviews",
      "case_communications",
      "disciplinary_cases",
    ).forEach { sensitive ->
      assertFalse("Sensitive table $sensitive must NEVER be in Realtime publication", pubBlock.contains(sensitive))
      assertFalse("Sensitive table $sensitive must NEVER be in RELATIONS_TABLES", sensitive in SupabaseRealtimeClient.RELATIONS_TABLES)
    }

    assertEquals(
      setOf(
        "employee_relations_cases",
        "employee_relations_case_assignments",
        "investigation_tasks",
        "mediation_sessions",
        "corrective_actions",
        "preventive_actions",
      ),
      SupabaseRealtimeClient.RELATIONS_TABLES,
    )
  }

  @Test
  fun gatewayAndAllSixRoleShells_wirePhase03KEndToEnd() {
    val root = repoRoot()
    val gateway = File(root, "supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "case \"er_bootstrap\":",
      "case \"er_upsert_settings\":",
      "case \"er_submit_case\":",
      "case \"er_manage_case\":",
      "case \"er_manage_investigation\":",
      "case \"er_evidence_upload_url\":",
      "case \"er_evidence_download_url\":",
      "case \"er_manage_mediation\":",
      "case \"er_manage_disciplinary\":",
      "case \"er_manage_capa\":",
      "case \"er_post_message\":",
    ).forEach { action ->
      assertTrue("Gateway missing $action", gateway.contains(action))
    }

    val shells = listOf(
      "src/main/java/com/example/core/navigation/NexAppRoot.kt" to "emp_open_relations_hub_btn",
      "src/main/java/com/example/feature/hr/presentation/HrAppShell.kt" to "hr_open_relations_hub_btn",
      "src/main/java/com/example/feature/manager/presentation/ManagerAppShell.kt" to "mgr_open_relations_hub_btn",
      "src/main/java/com/example/feature/supervisor/presentation/SupervisorAppShell.kt" to "sup_open_relations_hub_btn",
      "src/main/java/com/example/feature/tenant/presentation/TenantAppShell.kt" to "tnt_open_relations_hub_btn",
      "src/main/java/com/example/feature/payroll/presentation/PayrollAppShell.kt" to "pay_open_relations_hub_btn",
    )
    shells.forEach { (relPath, tag) ->
      val content = File(root, relPath).readText()
      assertTrue("$relPath missing RelationsHubHost", content.contains("RelationsHubHost"))
      assertTrue("$relPath missing $tag", content.contains(tag))
    }
  }

  @Test
  fun validators_enforceDefaultPrivacy_transitions_evidenceLimits_andKAnonymity() {
    val defaultSettings = ErTenantSettings()
    assertFalse("Anonymous reporting must default to false", defaultSettings.allowAnonymousReporting)
    assertTrue("Confidential reporting must default to true", defaultSettings.allowConfidentialReporting)
    assertTrue("Identified reporting must default to true", defaultSettings.allowIdentifiedReporting)
    assertEquals(5, defaultSettings.minAggregationThreshold)

    val privacyValidator = ValidateErPrivacyModeUseCase()
    assertTrue(privacyValidator(ErPrivacyMode.ANONYMOUS, defaultSettings).isFailure)
    assertTrue(privacyValidator(ErPrivacyMode.CONFIDENTIAL, defaultSettings).isSuccess)
    assertTrue(privacyValidator(ErPrivacyMode.IDENTIFIED, defaultSettings).isSuccess)
    assertTrue(privacyValidator(ErPrivacyMode.ANONYMOUS, defaultSettings.copy(allowAnonymousReporting = true)).isSuccess)

    val transitions = ValidateErCaseTransitionUseCase()
    assertTrue(transitions(ErCaseStatus.SUBMITTED, ErCaseStatus.RECEIVED).isSuccess)
    assertTrue(transitions(ErCaseStatus.UNDER_REVIEW, ErCaseStatus.INVESTIGATION).isSuccess)
    assertTrue(transitions(ErCaseStatus.WITHDRAWN, ErCaseStatus.INVESTIGATION).isFailure)
    assertTrue(transitions(ErCaseStatus.SUBMITTED, ErCaseStatus.CLOSED).isFailure)

    val evidence = ValidateErEvidenceUploadUseCase()
    assertTrue(evidence("kronologi.pdf", "application/pdf", 250_000L).isSuccess)
    assertTrue(evidence("script.exe", "application/x-msdownload", 1024L).isFailure)
    assertTrue(evidence("huge.pdf", "application/pdf", 12_000_000L).isFailure)

    val settingsVal = ValidateErSettingsUseCase()
    assertTrue(settingsVal(ErTenantSettings(minAggregationThreshold = 2)).isFailure)
    assertTrue(settingsVal(ErTenantSettings(signedUrlTtlSeconds = 300)).isFailure)
    assertTrue(settingsVal(ErTenantSettings(minAggregationThreshold = 5, signedUrlTtlSeconds = 120)).isSuccess)

    val kAnon = ApplyErKAnonymityUseCase()
    val rawLow = ErAnalyticsSummary(totalCases = 4, openCases = 3, closedCases = 1, overdueCases = 1, minAggregationThreshold = 5)
    val suppressed = kAnon(rawLow, threshold = 5)
    assertTrue(suppressed.suppressed)
    assertEquals(0, suppressed.totalCases)
    assertTrue(suppressed.bySeverity.isEmpty())

    val visible = kAnon(rawLow.copy(totalCases = 6), threshold = 5)
    assertFalse(visible.suppressed)
    assertEquals(6, visible.totalCases)
  }

  @Test
  fun roleGuard_redactsConfidentialReporter_disciplinary_internalComms_andAnalyticsForEmployee() {
    val full = ErHubSnapshot(
      cases = listOf(
        ErCaseItem(
          id = "c-1",
          caseNumber = "ER-2027-001",
          categoryCode = "WORKPLACE_ENVIRONMENT",
          privacyMode = ErPrivacyMode.CONFIDENTIAL,
          title = "Ventilasi Area Produksi",
          summary = "Ruang produksi kurang ventilasi udara.",
          reporterDisplay = "Budi Santoso (RAW_LEAK)",
        ),
      ),
      disciplinaryCases = listOf(
        ErDisciplinaryCaseItem(id = "dc-1", caseId = "c-1", employeeId = "emp-9", allegationSummary = "Dugaan pelanggaran SOP"),
      ),
      communications = listOf(
        ErCommunicationItem(id = "m-1", caseId = "c-1", senderRoleLabel = "HR", messageBody = "RAHASIA_INTERNAL", isConfidentialInternal = true),
        ErCommunicationItem(id = "m-2", caseId = "c-1", senderRoleLabel = "HR", messageBody = "Laporan diterima.", isConfidentialInternal = false),
      ),
      analytics = ErAnalyticsSummary(totalCases = 12, openCases = 5, closedCases = 7, suppressed = false),
    )

    val redacted = ErRoleGuard.redactSnapshot(NexRole.EMPLOYEE, full)
    assertEquals("Dilindungi (Rahasia)", redacted.cases.first().reporterDisplay)
    assertTrue(redacted.disciplinaryCases.isEmpty())
    assertEquals(1, redacted.communications.size)
    assertEquals("Laporan diterima.", redacted.communications.first().messageBody)
    assertTrue(redacted.analytics.suppressed)
    assertEquals(0, redacted.analytics.totalCases)
    assertFalse(ErRoleGuard.canOpenHub(NexRole.PLATFORM_SUPER_ADMIN))
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun viewModel_clearsCacheOnTenantSwitch_blocksDefaultAnonymous_andEmitsSignedUrl() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(dispatcher)
    val store = androidx.lifecycle.ViewModelStore()
    try {
      val repo = FakeRelationsRepository()
      val vm = androidx.lifecycle.ViewModelProvider(
        store,
        com.example.feature.relations.presentation.RelationsHubViewModelFactory(repo),
      )[RelationsHubViewModel::class.java]

      val collected = mutableListOf<RelationsUiEvent>()
      val collectJob = launch { vm.events.collect { collected.add(it) } }
      advanceUntilIdle()

      val actorA = actorFor("tenant-a", NexRole.HR_ADMIN)
      vm.initialize(actorA)
      advanceUntilIdle()
      assertEquals("tenant-a", vm.uiState.value.activeTenantId)
      assertEquals(1, vm.uiState.value.snapshot.cases.size)

      // Default settings block anonymous reporting
      vm.submitCase(
        actor = actorA,
        title = "Laporan Uji Anonim",
        summary = "Ringkasan kronologi yang cukup panjang untuk validasi.",
        categoryCode = "WORKPLACE_ENVIRONMENT",
        caseType = ErCaseType.COMPLAINT,
        privacyMode = ErPrivacyMode.ANONYMOUS,
        severity = ErSeverity.MEDIUM,
        priority = ErPriority.NORMAL,
        isWhistleblower = false,
        retaliationConcern = false,
        subjectEmployeeId = null,
      )
      advanceUntilIdle()
      assertTrue(
        "Expected validation error for default-disabled ANONYMOUS mode",
        collected.any { it is RelationsUiEvent.Feedback && it.isError && it.message.contains("anonim", ignoreCase = true) },
      )

      // Signed download URL event
      vm.requestEvidenceDownloadUrl(actorA, "ev-1")
      advanceUntilIdle()
      assertTrue(
        "Expected SignedUrlReady event",
        collected.any { it is RelationsUiEvent.SignedUrlReady && it.purpose == "DOWNLOAD" && it.result.ttlSeconds == 120 },
      )

      // Tenant switch wipes stale cache
      val actorB = actorFor("tenant-b", NexRole.HR_ADMIN)
      vm.initialize(actorB)
      advanceUntilIdle()
      assertEquals("tenant-b", repo.lastClearedTenant)
      assertEquals("tenant-b", vm.uiState.value.activeTenantId)

      collectJob.cancel()
      store.clear()
      advanceUntilIdle()
    } finally {
      store.clear()
      Dispatchers.resetMain()
    }
  }

  @Test
  fun ui_hrSeesSuppressedAnalyticsCard_andEmployeeCannotSeeAnalyticsTab() {
    val suppressedSnapshot = ErHubSnapshot(
      settings = ErTenantSettings(allowAnonymousReporting = false, minAggregationThreshold = 5),
      cases = listOf(
        ErCaseItem(
          id = "c-10",
          caseNumber = "ER-2027-010",
          categoryCode = "POLICY_VIOLATION",
          privacyMode = ErPrivacyMode.CONFIDENTIAL,
          severity = ErSeverity.HIGH,
          title = "Laporan Keselamatan Shift Malam",
          summary = "Prosedur pengamanan area gudang perlu dievaluasi.",
          reporterDisplay = "Dilindungi (Rahasia)",
        ),
      ),
      analytics = ErAnalyticsSummary(
        totalCases = 0,
        minAggregationThreshold = 5,
        suppressed = true,
        privacyNotice = "Analitik kelompok disembunyikan karena jumlah kasus (3) di bawah ambang minimal (5).",
      ),
    )

    composeTestRule.setContent {
      MaterialTheme {
        RelationsHubScreen(
          actor = actorFor("tenant-a", NexRole.HR_ADMIN),
          snapshot = suppressedSnapshot,
          syncState = ErSyncState.Success("2027-01-01T08:00:00Z"),
          realtimeState = RealtimeConnectionState.CONNECTED,
          isStale = false,
          activeFilter = ErAnalyticsFilter(),
          onRefresh = {},
          onApplyFilter = {},
          onClearFilters = {},
          onSaveSettings = {},
          onSubmitCase = { _, _, _, _, _, _, _, _, _, _ -> },
          onTransitionCase = { _, _, _ -> },
          onSubmitFeedback = { _, _ -> },
          onLinkPolicy = { _, _, _, _, _, _ -> },
          onCreateInvestigation = { _, _, _ -> },
          onAddFinding = { _, _, _ -> },
          onFinalizeFinding = {},
          onReviseFinding = { _, _, _, _ -> },
          onRequestUploadUrl = { _, _, _, _, _ -> },
          onRequestDownloadUrl = {},
          onCreateMediation = { _, _, _ -> },
          onUpdateMediationStatus = { _, _ -> },
          onCreateDisciplinary = { _, _, _, _, _, _ -> },
          onRecordDecision = { _, _, _ -> },
          onCreateCapa = { _, _, _, _ -> },
          onUpdateCapaStatus = { _, _ -> },
          onPostMessage = { _, _, _ -> },
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Analitik").performClick()
    composeTestRule.onNodeWithTag("relations_analytics_list").performScrollToNode(hasTestTag("relations_suppressed_card"))
    composeTestRule.onNodeWithTag("relations_suppressed_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Privasi Kelompok Dilindungi").assertIsDisplayed()
  }

  private fun actorFor(tenantId: String, role: NexRole): AttendanceActorContext = AttendanceActorContext(
    authUserId = "uid-1",
    tenantId = tenantId,
    companyName = "PT Contoh Nusantara",
    role = role,
    fullName = "Pengguna Uji",
    employeeId = "emp-1",
  )

  private class FakeRelationsRepository : RelationsRepository {
    private val _snapshot = MutableStateFlow(ErHubSnapshot())
    override val snapshot: StateFlow<ErHubSnapshot> = _snapshot.asStateFlow()
    private val _syncState = MutableStateFlow<ErSyncState>(ErSyncState.Idle)
    override val syncState: StateFlow<ErSyncState> = _syncState.asStateFlow()
    private val _realtimeState = MutableStateFlow(RealtimeConnectionState.CONNECTED)
    override val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()
    private val _lastSynced = MutableStateFlow<Long?>(null)
    override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSynced.asStateFlow()
    private val _isStale = MutableStateFlow(false)
    override val isStale: StateFlow<Boolean> = _isStale.asStateFlow()
    var lastClearedTenant: String? = null

    override fun attachSuspendTokenProvider(provider: (suspend () -> String?)?) {}
    override fun updateRealtimeState(state: RealtimeConnectionState) { _realtimeState.value = state }
    override fun clearForTenantSwitch(newTenantId: String) {
      lastClearedTenant = newTenantId
      _snapshot.value = ErHubSnapshot()
    }

    override suspend fun refresh(actor: AttendanceActorContext, filter: ErAnalyticsFilter, bearerJwt: String?, forceRefresh: Boolean): Result<ErHubSnapshot> {
      val data = ErHubSnapshot(
        syncedAt = "2027-01-01T08:00:00Z",
        settings = ErTenantSettings(allowAnonymousReporting = false, minAggregationThreshold = 5),
        cases = listOf(
          ErCaseItem(id = "c-1", caseNumber = "ER-1", categoryCode = "WORKPLACE_ENVIRONMENT", title = "Kasus Uji", summary = "Ringkasan uji lengkap."),
        ),
      )
      _snapshot.value = data
      _syncState.value = ErSyncState.Success(data.syncedAt)
      return Result.success(data)
    }

    override suspend fun onRealtimeEvent(actor: AttendanceActorContext, table: String, eventKey: String, bearerJwt: String?) {}
    override suspend fun upsertSettings(actor: AttendanceActorContext, settings: ErTenantSettings, bearerJwt: String?) = Result.success(Unit)
    override suspend fun submitCase(actor: AttendanceActorContext, title: String, summary: String, categoryCode: String, caseType: ErCaseType, privacyMode: ErPrivacyMode, severity: ErSeverity, priority: ErPriority, isWhistleblower: Boolean, retaliationConcern: Boolean, subjectEmployeeId: String?, bearerJwt: String?) = Result.success("ER-2027-001")
    override suspend fun transitionCase(actor: AttendanceActorContext, caseId: String, targetStatus: ErCaseStatus, decisionSummary: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun submitResolutionFeedback(actor: AttendanceActorContext, caseId: String, feedback: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun linkPolicyReference(actor: AttendanceActorContext, caseId: String, regulatoryReferenceId: String?, sourceType: ErPolicySourceType, referenceTitle: String, clauseNote: String, sourceUrl: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun createInvestigation(actor: AttendanceActorContext, caseId: String, scope: String, allegationSummary: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun addFinding(actor: AttendanceActorContext, caseId: String, investigationId: String, findingSummary: String, determinationStatus: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun finalizeFinding(actor: AttendanceActorContext, caseId: String, findingId: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun reviseFinding(actor: AttendanceActorContext, caseId: String, parentFindingId: String, findingSummary: String, determinationStatus: String, revisionReason: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun requestEvidenceUploadUrl(actor: AttendanceActorContext, caseId: String, filename: String, mimeType: String, sizeBytes: Long, description: String, bearerJwt: String?) = Result.success(SignedEvidenceUrlResult("ev-1", "https://example.invalid/upload", 120))
    override suspend fun requestEvidenceDownloadUrl(actor: AttendanceActorContext, evidenceId: String, bearerJwt: String?) = Result.success(SignedEvidenceUrlResult(evidenceId, "https://example.invalid/download", 120))
    override suspend fun createMediation(actor: AttendanceActorContext, caseId: String, scheduledAtIso: String, notes: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun updateMediationStatus(actor: AttendanceActorContext, caseId: String, sessionId: String, status: ErMediationStatus, notes: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun createDisciplinaryCase(actor: AttendanceActorContext, caseId: String, employeeId: String, allegationSummary: String, policyReferenceText: String, findingSummary: String, recommendationSummary: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun recordDisciplinaryDecision(actor: AttendanceActorContext, caseId: String, disciplinaryCaseId: String, decisionType: ErDisciplinaryDecisionType, decisionSummary: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun manageCapa(actor: AttendanceActorContext, kind: String, operation: String, caseId: String?, actionId: String?, title: String, description: String, status: ErCapaStatus, effectivenessNote: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun postMessage(actor: AttendanceActorContext, caseId: String, messageBody: String, isConfidentialInternal: Boolean, bearerJwt: String?) = Result.success(Unit)
  }
}
