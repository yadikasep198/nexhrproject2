package com.example.feature.documents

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
import com.example.feature.documents.domain.DocumentsRepository
import com.example.feature.documents.domain.EvaluatePkwtAdvisoryUseCase
import com.example.feature.documents.domain.SignedDocumentUrlResult
import com.example.feature.documents.domain.ValidateContractTransitionUseCase
import com.example.feature.documents.domain.ValidateDocumentSettingsUseCase
import com.example.feature.documents.domain.ValidateDocumentUploadUseCase
import com.example.feature.documents.domain.ValidateDocumentVerificationUseCase
import com.example.feature.documents.domain.ValidateRetentionActionUseCase
import com.example.feature.documents.presentation.DocumentsHubViewModel
import com.example.feature.documents.presentation.DocumentsUiEvent
import com.example.feature.documents.ui.DocumentsHubScreen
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
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class NexPhase03LDocumentsTest {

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
  fun migration66_enforcesZeroAnon_privateStorage_immutability_safeguards_andSafeRealtime() {
    val sqlFile = File(repoRoot(), "supabase/migrations/20270105_phase03l_employee_documents_contracts_engine.sql")
    assertTrue("Migration #66 file missing", sqlFile.exists())
    val sql = sqlFile.readText()

    val nonCommentSql = sql.lineSequence()
      .map { it.substringBefore("--") }
      .joinToString("\n")
    assertFalse("Must not contain TO anon policies", nonCommentSql.contains(Regex("""\bTO\s+anon\b""", RegexOption.IGNORE_CASE)))
    assertFalse("Must not GRANT EXECUTE to anon", nonCommentSql.contains(Regex("""GRANT\s+EXECUTE.*TO\s+anon\b""", RegexOption.IGNORE_CASE)))

    assertTrue("Private bucket employee-documents-private missing", sql.contains("employee-documents-private"))
    assertTrue("Private bucket must have public = false", sql.contains("public = false"))
    assertTrue("10 MB limit missing", sql.contains("10485760"))
    assertTrue("Caller context must join public.roles", sql.contains("JOIN public.roles r ON r.id = m.role_id"))
    assertTrue("Non-auto renewal guard missing", sql.contains("auto_renewal_blocked"))
    assertTrue("Non-auto termination guard missing", sql.contains("auto_termination_blocked"))
    assertTrue("Non-auto payroll comp guard missing", sql.contains("auto_payroll_comp_blocked"))
    assertTrue("Signature non-legal verification flag missing", sql.contains("is_legally_verified"))
    assertTrue("Verified document immutability trigger missing", sql.contains("trg_doc_ver_verified_immutable"))
    assertTrue("Legal hold deletion guard trigger missing", sql.contains("trg_doc_legal_hold_guard"))
    assertTrue("REVOKE ALL ON FUNCTION missing", sql.contains("REVOKE ALL ON FUNCTION"))
    assertTrue("GRANT EXECUTE ON FUNCTION missing", sql.contains("GRANT EXECUTE ON FUNCTION"))

    val pubBlock = sql.substringAfter("-- 14. Safe Realtime Publication")
    listOf(
      "document_access_audit_logs",
      "document_retention_events",
      "document_expiration_reminders",
      "employment_contract_renewals",
      "employment_document_templates",
    ).forEach { sensitive ->
      assertFalse("Sensitive table $sensitive must NEVER be in Realtime publication", pubBlock.contains(sensitive))
      assertFalse("Sensitive table $sensitive must NEVER be in DOCUMENTS_TABLES", sensitive in SupabaseRealtimeClient.DOCUMENTS_TABLES)
    }

    assertEquals(
      setOf(
        "employee_documents",
        "employee_document_verifications",
        "employment_contracts",
        "employment_contract_approvals",
        "employment_contract_signatures",
        "employment_contract_amendments",
      ),
      SupabaseRealtimeClient.DOCUMENTS_TABLES,
    )
  }

  @Test
  fun gatewayAndAllSixRoleShells_wirePhase03LEndToEnd() {
    val root = repoRoot()
    val gateway = File(root, "supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "case \"doc_bootstrap\":",
      "case \"doc_upsert_settings\":",
      "case \"doc_manage_category\":",
      "case \"doc_upload_url\":",
      "case \"doc_download_url\":",
      "case \"doc_verify\":",
      "case \"doc_retention_action\":",
      "case \"doc_process_reminders\":",
      "case \"contract_upsert\":",
      "case \"contract_transition\":",
      "case \"contract_amendment\":",
      "case \"contract_request_signature\":",
      "case \"contract_renewal\":",
      "case \"doc_generate_from_template\":",
    ).forEach { action ->
      assertTrue("Gateway missing action $action", gateway.contains(action))
    }
    assertTrue("Gateway must use employee-documents-private bucket", gateway.contains("employee-documents-private"))
    assertTrue("Gateway must enforce 10 MB cap", gateway.contains("10485760"))
    assertTrue("Gateway must use 120s signed URL TTL", gateway.contains("ttl_seconds: 120"))

    val shellChecks = listOf(
      "src/main/java/com/example/core/navigation/NexAppRoot.kt" to "emp_open_documents_hub_btn",
      "src/main/java/com/example/feature/hr/presentation/HrAppShell.kt" to "hr_open_documents_hub_btn",
      "src/main/java/com/example/feature/manager/presentation/ManagerAppShell.kt" to "mgr_open_documents_hub_btn",
      "src/main/java/com/example/feature/supervisor/presentation/SupervisorAppShell.kt" to "sup_open_documents_hub_btn",
      "src/main/java/com/example/feature/tenant/presentation/TenantAppShell.kt" to "tnt_open_documents_hub_btn",
      "src/main/java/com/example/feature/payroll/presentation/PayrollAppShell.kt" to "pay_open_documents_hub_btn",
    )
    shellChecks.forEach { (relPath, tag) ->
      val content = File(root, relPath).readText()
      assertTrue("$relPath missing $tag", content.contains(tag))
      assertTrue("$relPath missing DocumentsHubHost", content.contains("DocumentsHubHost"))
    }
    val rootContent = File(root, "src/main/java/com/example/core/navigation/NexAppRoot.kt").readText()
    assertTrue("NexAppRoot must forward DOCUMENTS_TABLES", rootContent.contains("SupabaseRealtimeClient.DOCUMENTS_TABLES"))
  }

  @Test
  fun domainValidators_enforceUploadLimit_selfBlocks_transitions_pkwtAdvisory_andLegalHold() {
    val upload = ValidateDocumentUploadUseCase()
    assertTrue(upload("ktp_budi.pdf", "application/pdf", 256_000L).isSuccess)
    assertTrue(upload("../evil.pdf", "application/pdf", 1024L).isFailure)
    assertTrue(upload("script.exe", "application/x-msdownload", 1024L).isFailure)
    assertTrue(upload("huge.pdf", "application/pdf", 10_485_761L).isFailure)
    assertTrue(upload("empty.pdf", "application/pdf", 0L).isFailure)

    val verify = ValidateDocumentVerificationUseCase()
    assertTrue("Self-verification must be blocked", verify("emp-1", "emp-1").isFailure)
    assertTrue(verify("emp-1", "hr-2").isSuccess)

    val transition = ValidateContractTransitionUseCase()
    assertTrue("Self-approval must be blocked", transition(ContractStatus.PENDING_APPROVAL, ContractStatus.APPROVED, "emp-1", "emp-1", true).isFailure)
    assertTrue("Invalid jump DRAFT -> ACTIVE must be blocked", transition(ContractStatus.DRAFT, ContractStatus.ACTIVE, "emp-1", "hr-2", false).isFailure)
    assertTrue(transition(ContractStatus.DRAFT, ContractStatus.PENDING_APPROVAL, "emp-1", "hr-2", false).isSuccess)
    assertTrue(transition(ContractStatus.PENDING_APPROVAL, ContractStatus.APPROVED, "emp-1", "hr-2", true).isSuccess)
    assertTrue("Archived is terminal", transition(ContractStatus.ARCHIVED, ContractStatus.ACTIVE, "emp-1", "hr-2", false).isFailure)

    val advisory = EvaluatePkwtAdvisoryUseCase()
    val settings = DocumentTenantSettings(pkwtMaxMonthsAdvisory = 60)
    val badPkwt = EmploymentContractItem(
      id = "c-1",
      employeeId = "emp-1",
      contractNumber = "PKWT/2027/01",
      category = ContractCategory.PKWT,
      endDate = null,
      probationEndDate = "2027-03-01",
      durationMonths = 72,
      compensationReviewRequired = true,
    )
    val pkwtWarnings = advisory(badPkwt, settings)
    assertEquals(4, pkwtWarnings.size)

    val badPkwtt = EmploymentContractItem(
      id = "c-2",
      employeeId = "emp-2",
      contractNumber = "PKWTT/2027/01",
      category = ContractCategory.PKWTT,
      endDate = "2029-01-01",
    )
    assertEquals(1, advisory(badPkwtt, settings).size)

    val retention = ValidateRetentionActionUseCase()
    assertTrue("Legal hold must block SOFT_DELETED", retention("SOFT_DELETED", true).isFailure)
    assertTrue(retention("ARCHIVE", true).isSuccess)
    assertTrue(retention("SOFT_DELETED", false).isSuccess)

    val settingsCheck = ValidateDocumentSettingsUseCase()
    assertTrue(settingsCheck(DocumentTenantSettings(signedUrlTtlSeconds = 300)).isFailure)
    assertTrue(settingsCheck(DocumentTenantSettings(maxFileSizeBytes = 20_000_000L)).isFailure)
    val normalized = settingsCheck(
      DocumentTenantSettings(
        maxFileSizeBytes = 10_485_760L,
        signedUrlTtlSeconds = 120,
        autoRenewalBlocked = false,
        autoTerminationBlocked = false,
        autoPayrollCompBlocked = false,
      ),
    ).getOrThrow()
    assertTrue(normalized.autoRenewalBlocked)
    assertTrue(normalized.autoTerminationBlocked)
    assertTrue(normalized.autoPayrollCompBlocked)
  }

  @Test
  fun roleGuard_redactsOtherEmployeesDocsContractsAndAdminLists() {
    val snap = DocumentsHubSnapshot(
      documents = listOf(
        EmployeeDocumentItem(id = "d-own", ownerEmployeeId = "emp-1", title = "KTP Saya"),
        EmployeeDocumentItem(id = "d-other", ownerEmployeeId = "emp-2", title = "NPWP Orang Lain"),
      ),
      contracts = listOf(
        EmploymentContractItem(id = "c-own", employeeId = "emp-1", contractNumber = "PKWT-1"),
        EmploymentContractItem(id = "c-other", employeeId = "emp-2", contractNumber = "PKWT-2"),
      ),
      templates = listOf(DocumentTemplateItem(id = "t-1", docType = "PKWT", title = "Template PKWT")),
      retentionPolicies = listOf(RetentionPolicyItem(id = "r-1", dataCategory = "KTP")),
      employees = listOf(DocOptionItem(id = "emp-1", name = "Budi")),
    )

    val managerSafe = DocumentsRoleGuard.redactSnapshot(NexRole.DEPARTMENT_MANAGER, "emp-1", snap)
    assertEquals(listOf("d-own"), managerSafe.documents.map { it.id })
    assertEquals(listOf("c-own"), managerSafe.contracts.map { it.id })
    assertTrue("Managers must not receive templates", managerSafe.templates.isEmpty())
    assertTrue("Managers must not receive retention admin list", managerSafe.retentionPolicies.isEmpty())
    assertTrue(managerSafe.permissions.canViewAnalytics)

    val employeeSafe = DocumentsRoleGuard.redactSnapshot(NexRole.EMPLOYEE, "emp-1", snap)
    assertEquals(listOf("d-own"), employeeSafe.documents.map { it.id })
    assertEquals(listOf("c-own"), employeeSafe.contracts.map { it.id })
    assertFalse(employeeSafe.permissions.canViewAnalytics)

    val hrSafe = DocumentsRoleGuard.redactSnapshot(NexRole.HR_ADMIN, "hr-1", snap)
    assertEquals(2, hrSafe.documents.size)
    assertEquals(2, hrSafe.contracts.size)
    assertEquals(1, hrSafe.templates.size)
    assertFalse("Platform super admin must be blocked", DocumentsRoleGuard.canOpenHub(NexRole.PLATFORM_SUPER_ADMIN))
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun viewModel_clearsTenantOnSwitch_emitsSignedUrl_andBlocksSelfVerify() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(dispatcher)
    val fakeRepo = FakeDocumentsRepository()
    val vm = DocumentsHubViewModel(fakeRepo)
    val events = mutableListOf<DocumentsUiEvent>()
    val collectJob = launch { vm.events.collect { events.add(it) } }
    advanceUntilIdle()
    try {
      val actorA = AttendanceActorContext(authUserId = "u-1", tenantId = "t-a", companyName = "PT A", fullName = "HR A", role = NexRole.HR_ADMIN, employeeId = "emp-hr")
      val actorB = AttendanceActorContext(authUserId = "u-1", tenantId = "t-b", companyName = "PT B", fullName = "HR B", role = NexRole.HR_ADMIN, employeeId = "emp-hr")
      vm.initialize(actorA)
      advanceUntilIdle()
      assertEquals("t-a", vm.uiState.value.activeTenantId)

      vm.requestDownloadUrl(actorA, "DOCUMENT", "d-1")
      advanceUntilIdle()
      val signedEvt = events.filterIsInstance<DocumentsUiEvent.SignedUrlReady>().firstOrNull()
      assertEquals(120, signedEvt?.result?.ttlSeconds)

      val ownDoc = EmployeeDocumentItem(id = "d-self", ownerEmployeeId = "emp-hr", title = "KTP HR")
      vm.verifyDocument(actorA, ownDoc, DocVerificationStatus.VERIFIED, "ok")
      advanceUntilIdle()
      assertTrue(events.any { it is DocumentsUiEvent.Feedback && it.isError })

      vm.initialize(actorB)
      advanceUntilIdle()
      assertEquals("t-b", fakeRepo.clearedTenantId)
      assertEquals("t-b", vm.uiState.value.activeTenantId)
    } finally {
      collectJob.cancel()
      advanceUntilIdle()
      Dispatchers.resetMain()
    }
  }

  @Test
  fun hubScreen_rendersDocumentsContractsSafeguardsAndAnalyticsInBahasaIndonesia() {
    val actor = AttendanceActorContext(authUserId = "u-hr", tenantId = "t-1", companyName = "PT NexHR Demo", fullName = "Sari HR", role = NexRole.HR_ADMIN, employeeId = "emp-hr")
    val snap = DocumentsHubSnapshot(
      permissions = DocumentPermissions(
        isHrAdmin = true, canVerifyDocs = true, canManageContracts = true,
        canApproveContracts = true, canManageRetention = true, canViewAnalytics = true,
      ),
      documents = listOf(
        EmployeeDocumentItem(
          id = "doc-1",
          ownerEmployeeId = "emp-2",
          categoryName = "KTP",
          title = "KTP Elektronik Budi",
          originalFilename = "ktp_budi.pdf",
          fileSizeBytes = 204_800L,
          verificationStatus = DocVerificationStatus.VERIFIED,
        ),
      ),
      contracts = listOf(
        EmploymentContractItem(
          id = "ctr-1",
          employeeId = "emp-2",
          employeeName = "Budi Santoso",
          contractNumber = "PKWT/2027/001",
          category = ContractCategory.PKWT,
          startDate = "2027-01-01",
          endDate = "2027-12-31",
          status = ContractStatus.ACTIVE,
          positionTitle = "Android Engineer",
          locationLabel = "Jakarta",
        ),
      ),
      analytics = DocumentsAnalyticsSummary(
        totalDocuments = 12,
        verifiedDocuments = 9,
        activeContracts = 7,
        activePkwt = 5,
        activePkwtt = 2,
      ),
    )

    composeTestRule.setContent {
      MaterialTheme {
        DocumentsHubScreen(
          actor = actor,
          snapshot = snap,
          syncState = DocumentsSyncState.Success("2027-01-01T08:00:00Z"),
          realtimeState = RealtimeConnectionState.CONNECTED,
          isStale = false,
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Dokumen & Kontrak Kerja").assertIsDisplayed()
    composeTestRule.onNodeWithTag("documents_upload_btn").assertIsDisplayed()
    composeTestRule.onNodeWithTag("documents_list").performScrollToNode(hasTestTag("documents_card_doc-1"))
    composeTestRule.onNodeWithText("KTP Elektronik Budi").assertIsDisplayed()

    composeTestRule.onNodeWithText("Kontrak").performClick()
    composeTestRule.onNodeWithTag("documents_contracts_list").performScrollToNode(hasTestTag("contract_card_ctr-1"))
    composeTestRule.onNodeWithText("Budi Santoso").assertIsDisplayed()
    composeTestRule.onNodeWithText("No Auto-Renew").assertIsDisplayed()
    composeTestRule.onNodeWithText("Payroll Terisolasi").assertIsDisplayed()

    composeTestRule.onNodeWithText("Analitik").performClick()
    composeTestRule.onNodeWithTag("doc_kpi_total").assertIsDisplayed()
    composeTestRule.onNodeWithTag("documents_analytics_list").performScrollToNode(hasTestTag("contract_kpi_pkwt"))
    composeTestRule.onNodeWithTag("contract_kpi_pkwt").assertIsDisplayed()
    composeTestRule.onNodeWithTag("contract_kpi_pkwtt").assertIsDisplayed()
  }

  private class FakeDocumentsRepository : DocumentsRepository {
    private val _snapshot = MutableStateFlow(DocumentsHubSnapshot())
    override val snapshot: StateFlow<DocumentsHubSnapshot> = _snapshot.asStateFlow()
    private val _syncState = MutableStateFlow<DocumentsSyncState>(DocumentsSyncState.Idle)
    override val syncState: StateFlow<DocumentsSyncState> = _syncState.asStateFlow()
    private val _realtimeState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
    override val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()
    private val _lastSynced = MutableStateFlow<Long?>(null)
    override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSynced.asStateFlow()
    private val _isStale = MutableStateFlow(false)
    override val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

    var clearedTenantId: String? = null

    override fun attachSuspendTokenProvider(provider: (suspend () -> String?)?) {}
    override fun updateRealtimeState(state: RealtimeConnectionState) { _realtimeState.value = state }
    override fun clearForTenantSwitch(newTenantId: String) {
      clearedTenantId = newTenantId
      _snapshot.value = DocumentsHubSnapshot()
    }
    override suspend fun refresh(actor: AttendanceActorContext, filter: DocumentsFilter, bearerJwt: String?, forceRefresh: Boolean) =
      Result.success(_snapshot.value)
    override suspend fun onRealtimeEvent(actor: AttendanceActorContext, table: String, eventKey: String, bearerJwt: String?) {}
    override suspend fun upsertSettings(actor: AttendanceActorContext, settings: DocumentTenantSettings, bearerJwt: String?) = Result.success(Unit)
    override suspend fun manageCategory(actor: AttendanceActorContext, code: String, name: String, isSensitive: Boolean, requiresExpiry: Boolean, defaultReminderDays: Int, isMandatoryDefault: Boolean, description: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun requestUploadUrl(actor: AttendanceActorContext, documentId: String?, ownerEmployeeId: String?, categoryId: String?, title: String, description: String, documentNumber: String, tags: List<String>, expiryDate: String?, filename: String, mimeType: String, sizeBytes: Long, changeReason: String, bearerJwt: String?) =
      Result.success(SignedDocumentUrlResult("d-1", "https://signed.local/upload", 120, 1))
    override suspend fun requestDownloadUrl(actor: AttendanceActorContext, entityType: String, entityId: String, bearerJwt: String?) =
      Result.success(SignedDocumentUrlResult(entityId, "https://signed.local/download", 120, 1))
    override suspend fun verifyDocument(actor: AttendanceActorContext, documentId: String, decision: DocVerificationStatus, notes: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun retentionAction(actor: AttendanceActorContext, documentId: String, actionType: String, reason: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun processExpirationReminders(actor: AttendanceActorContext, bearerJwt: String?) = Result.success(0)
    override suspend fun upsertContract(actor: AttendanceActorContext, contractId: String?, employeeId: String, contractNumber: String, category: ContractCategory, startDate: String, endDate: String?, positionTitle: String, locationLabel: String, termsSummary: String, durationMonths: Int?, probationEndDate: String?, pkwtSequenceNo: Int, regulatoryReferenceId: String?, legalReviewRequired: Boolean, bearerJwt: String?) = Result.success(Unit)
    override suspend fun transitionContract(actor: AttendanceActorContext, contractId: String, targetStatus: ContractStatus, decision: String, stepRole: String, notes: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun createAmendment(actor: AttendanceActorContext, contractId: String, amendmentNumber: String, reason: String, changedClause: String, previousValue: String, newValue: String, effectiveDate: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun requestSignature(actor: AttendanceActorContext, contractId: String, signatoryName: String, signatoryRole: String, providerCode: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun recordRenewal(actor: AttendanceActorContext, originalContractId: String, recommendation: RenewalRecommendation, hrNote: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun generateFromTemplate(actor: AttendanceActorContext, templateId: String, employeeId: String, documentNumber: String, effectiveDate: String, signatoryName: String, bearerJwt: String?) = Result.success("DRAFT PREVIEW")
  }
}
