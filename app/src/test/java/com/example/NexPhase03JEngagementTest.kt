package com.example.feature.engagement

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.material3.MaterialTheme
import com.example.core.model.NexRole
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.engagement.domain.ApplyKAnonymitySuppressionUseCase
import com.example.feature.engagement.domain.ComputeStandardEnpsUseCase
import com.example.feature.engagement.domain.ComputeWeightedEngagementUseCase
import com.example.feature.engagement.domain.EngagementRepository
import com.example.feature.engagement.domain.ValidateEngagementSettingsUseCase
import com.example.feature.engagement.domain.ValidateFeedbackSubmissionUseCase
import com.example.feature.engagement.domain.ValidateRecognitionUseCase
import com.example.feature.engagement.domain.ValidateSurveyTransitionUseCase
import com.example.feature.engagement.presentation.EngagementHubViewModel
import com.example.feature.engagement.presentation.EngagementUiEvent
import com.example.feature.engagement.ui.EngagementHubScreen
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
@Config(sdk = [36])
class NexPhase03JEngagementTest {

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
  fun migration64_enforcesZeroAnon_anonymousDecoupling_andSafeRealtime() {
    val sqlFile = File(repoRoot(), "supabase/migrations/20270103_phase03j_employee_engagement_engine.sql")
    assertTrue("Migration #64 file missing", sqlFile.exists())
    val sql = sqlFile.readText()

    // Zero anon policies / grants
    assertFalse("Must not create TO anon policies", sql.contains(Regex("""TO\s+anon\b""", RegexOption.IGNORE_CASE)))
    assertFalse("Must not GRANT EXECUTE to anon", sql.contains(Regex("""GRANT\s+EXECUTE.*TO\s+anon\b""", RegexOption.IGNORE_CASE)))

    // Anonymous barrier: NULL employee_id & created_by + date-only submitted_date
    assertTrue(sql.contains("employee_id IS NULL AND created_by IS NULL"))
    assertTrue(sql.contains("CURRENT_DATE"))
    assertTrue(sql.contains("min_aggregation_threshold integer NOT NULL DEFAULT 5"))
    assertTrue(sql.contains("no_auto_disciplinary_action = true"))
    assertTrue(sql.contains("NULLIF(trim(COALESCE(p_period_label, '')), '') IS NULL OR resp.cycle_key = trim(p_period_label)"))

    // Safe Realtime: NEVER enroll responses, answers, or participation
    val pubBlock = sql.substringAfter("CREATE TABLE").substringAfter("supabase_realtime")
    assertFalse(pubBlock.contains("engagement_survey_responses"))
    assertFalse(pubBlock.contains("engagement_survey_answers"))
    assertFalse(pubBlock.contains("engagement_survey_participation"))

    assertEquals(
      setOf(
        "engagement_surveys",
        "employee_feedback",
        "employee_recognition",
        "engagement_risk_indicators",
        "recognition_categories",
      ),
      SupabaseRealtimeClient.ENGAGEMENT_TABLES,
    )
    assertFalse("responses must never be in Realtime set", "engagement_survey_responses" in SupabaseRealtimeClient.ENGAGEMENT_TABLES)
  }

  @Test
  fun gatewayAndAllSixRoleShells_wirePhase03JEndToEnd() {
    val root = repoRoot()
    val gateway = File(root, "supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "case \"engagement_bootstrap\":",
      "case \"engagement_upsert_settings\":",
      "case \"engagement_manage_survey\":",
      "case \"engagement_submit_survey\":",
      "case \"engagement_manage_feedback\":",
      "case \"engagement_manage_recognition\":",
      "case \"engagement_review_risk\":",
    ).forEach { action ->
      assertTrue("Gateway missing $action", gateway.contains(action))
    }

    val shells = listOf(
      "src/main/java/com/example/core/navigation/NexAppRoot.kt" to "emp_open_engagement_hub_btn",
      "src/main/java/com/example/feature/hr/presentation/HrAppShell.kt" to "hr_open_engagement_hub_btn",
      "src/main/java/com/example/feature/manager/presentation/ManagerAppShell.kt" to "mgr_open_engagement_hub_btn",
      "src/main/java/com/example/feature/supervisor/presentation/SupervisorAppShell.kt" to "sup_open_engagement_hub_btn",
      "src/main/java/com/example/feature/tenant/presentation/TenantAppShell.kt" to "tnt_open_engagement_hub_btn",
      "src/main/java/com/example/feature/payroll/presentation/PayrollAppShell.kt" to "pay_open_engagement_hub_btn",
    )
    shells.forEach { (relPath, tag) ->
      val content = File(root, relPath).readText()
      assertTrue("$relPath missing EngagementHubHost", content.contains("EngagementHubHost"))
      assertTrue("$relPath missing $tag", content.contains(tag))
    }
  }

  @Test
  fun standardEnps_ignoresMissingResponses_andMatchesFormula() {
    val useCase = ComputeStandardEnpsUseCase()
    // 2 promoters (9,10), 1 passive (8), 1 detractor (4), 2 missing/null, 1 invalid (15)
    // Valid = 4 -> (2 - 1) / 4 * 100 = +25
    val result = useCase(listOf(10, 9, 8, 4, null, null, 15))
    assertEquals(4, result.validCount)
    assertEquals(2, result.promoters)
    assertEquals(1, result.passives)
    assertEquals(1, result.detractors)
    assertEquals(25, result.enpsScore)
    assertEquals(50.0, result.promoterPct)
    assertEquals(25.0, result.passivePct)
    assertEquals(25.0, result.detractorPct)

    // All missing -> null eNPS (NOT -100!)
    val empty = useCase(listOf(null, null))
    assertEquals(0, empty.validCount)
    assertNull(empty.enpsScore)
  }

  @Test
  fun weightedEngagement_andKAnonymitySuppression_workAccurately() {
    val weighted = ComputeWeightedEngagementUseCase()
    // (80*2 + 60*1) / 3 = 73.33
    assertEquals(73.33, weighted(listOf(80.0 to 2.0, 60.0 to 1.0)))

    val kAnon = ApplyKAnonymitySuppressionUseCase()
    val rawLow = EngagementAnalyticsSummary(
      respondentCount = 4,
      activeEmployeeCount = 10,
      minAggregationThreshold = 5,
      engagementScore = 72.0,
      satisfactionAvg = 75.0,
      enpsScore = 20,
      enpsRespondentCount = 4,
    )
    val suppressed = kAnon(rawLow, threshold = 5)
    assertTrue(suppressed.suppressed)
    assertNull(suppressed.engagementScore)
    assertNull(suppressed.satisfactionAvg)
    assertNull(suppressed.enpsScore)
    assertEquals(0, suppressed.enpsRespondentCount)

    val visible = kAnon(rawLow.copy(respondentCount = 5), threshold = 5)
    assertFalse(visible.suppressed)
    assertEquals(72.0, visible.engagementScore)
    assertEquals(20, visible.enpsScore)
  }

  @Test
  fun validators_enforceLifecycle_privacy_andAntiSelfRecognition() {
    val transition = ValidateSurveyTransitionUseCase()
    assertTrue(transition(SurveyLifecycleStatus.DRAFT, "PUBLISH").isSuccess)
    assertTrue(transition(SurveyLifecycleStatus.ACTIVE, "PAUSE").isSuccess)
    assertTrue(transition(SurveyLifecycleStatus.ACTIVE, "GENERATE_PULSE_CYCLE").isSuccess)
    assertTrue(transition(SurveyLifecycleStatus.CLOSED, "PUBLISH").isFailure)
    assertTrue(transition(SurveyLifecycleStatus.DRAFT, "PAUSE").isFailure)

    val settingsVal = ValidateEngagementSettingsUseCase()
    assertTrue(settingsVal(EngagementTenantSettings(minAggregationThreshold = 2)).isFailure)
    assertTrue(settingsVal(EngagementTenantSettings(minAggregationThreshold = 5)).isSuccess)

    val fbVal = ValidateFeedbackSubmissionUseCase()
    val noAnonSettings = EngagementTenantSettings(allowAnonymousFeedback = false)
    assertTrue(fbVal("Judul Valid", "Isi saran cukup panjang untuk tes.", SurveyPrivacyMode.ANONYMOUS, noAnonSettings).isFailure)
    assertTrue(fbVal("Judul Valid", "Isi saran cukup panjang untuk tes.", SurveyPrivacyMode.CONFIDENTIAL, noAnonSettings).isSuccess)

    val recVal = ValidateRecognitionUseCase()
    assertTrue(recVal("emp-1", "emp-1", "Terima kasih!").isFailure)
    assertTrue(recVal("emp-1", "emp-2", "Terima kasih atas bantuan proyek.").isSuccess)
  }

  @Test
  fun roleGuard_redactsInternalNotes_risks_andAnalyticsForEmployee() {
    val full = EngagementHubSnapshot(
      feedbackItems = listOf(
        EmployeeFeedbackItem(
          id = "fb-1",
          title = "Ruang Kerja",
          content = "Perlu tambahan pencahayaan.",
          internalHrNotes = "RAHASIA_HR_123",
          privacyMode = SurveyPrivacyMode.CONFIDENTIAL,
        ),
      ),
      riskIndicators = listOf(
        EngagementRiskIndicator(
          id = "rk-1",
          riskType = "LOW_ENPS",
          severity = "HIGH",
          metricValue = -20.0,
          thresholdValue = -10.0,
          explanation = "eNPS turun",
        ),
      ),
      analytics = EngagementAnalyticsSummary(
        respondentCount = 12,
        engagementScore = 76.5,
        satisfactionAvg = 79.0,
        enpsScore = 15,
      ),
    )

    val redacted = EngagementRoleGuard.redactSnapshot(NexRole.EMPLOYEE, full)
    assertEquals("", redacted.feedbackItems.first().internalHrNotes)
    assertTrue(redacted.riskIndicators.isEmpty())
    assertTrue(redacted.analytics.suppressed)
    assertNull(redacted.analytics.engagementScore)
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun viewModel_clearsCacheOnTenantSwitch_andEmitsValidationErrors() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(dispatcher)
    val store = androidx.lifecycle.ViewModelStore()
    try {
      val repo = FakeEngagementRepository()
      val vm = androidx.lifecycle.ViewModelProvider(
        store,
        com.example.feature.engagement.presentation.EngagementHubViewModelFactory(repo),
      )[EngagementHubViewModel::class.java]
      val actorA = AttendanceActorContext(
        authUserId = "u1",
        tenantId = "tenant-a",
        companyName = "PT A",
        role = NexRole.HR_MANAGER,
        fullName = "Admin A",
        employeeId = "e1",
      )
      val actorB = AttendanceActorContext(
        authUserId = "u2",
        tenantId = "tenant-b",
        companyName = "PT B",
        role = NexRole.HR_MANAGER,
        fullName = "Admin B",
        employeeId = "e2",
      )

      vm.initialize(actorA)
      advanceUntilIdle()
      assertEquals("tenant-a", vm.uiState.value.activeTenantId)
      assertEquals(1, repo.refreshCount)

      vm.initialize(actorB)
      advanceUntilIdle()
      assertEquals("tenant-b", vm.uiState.value.activeTenantId)
      assertEquals("tenant-b", repo.lastClearedTenant)

      val collectedEvents = mutableListOf<EngagementUiEvent>()
      val collectJob = launch {
        vm.events.collect { collectedEvents.add(it) }
      }
      advanceUntilIdle()
      vm.sendRecognition(actorB, "e2", "ACHIEVEMENT", RecognitionSource.PEER, RecognitionVisibility.PUBLIC, "Hebat sekali!")
      advanceUntilIdle()
      val ev = collectedEvents.first() as EngagementUiEvent.Feedback
      assertTrue(ev.isError)
      collectJob.cancel()
      store.clear()
      advanceUntilIdle()
    } finally {
      store.clear()
      Dispatchers.resetMain()
    }
  }

  @Test
  fun composeUi_hrAnalytics_showsSuppressedCard_andSeparateKpis() {
    val hrActor = AttendanceActorContext(
      authUserId = "u1",
      tenantId = "t1",
      companyName = "PT NexHR",
      role = NexRole.HR_MANAGER,
      fullName = "Sari HR",
      employeeId = "e1",
    )
    val suppressedSnap = EngagementHubSnapshot(
      permissions = EngagementPermissions(canViewAnalytics = true, canManageSurveys = true, canManageRisks = true),
      analytics = EngagementAnalyticsSummary(
        respondentCount = 3,
        activeEmployeeCount = 12,
        participationRatePct = 25.0,
        minAggregationThreshold = 5,
        suppressed = true,
        privacyNotice = "Hasil kelompok disembunyikan karena jumlah responden (3) di bawah ambang privasi minimal (5).",
      ),
    )

    composeTestRule.setContent {
      MaterialTheme {
        EngagementHubScreen(
          actor = hrActor,
          snapshot = suppressedSnap,
          syncState = EngagementSyncState.Success("2027-01-01"),
          realtimeState = RealtimeConnectionState.CONNECTED,
          isStale = false,
          activeFilter = EngagementAnalyticsFilter(),
          onRefresh = {},
          onApplyFilter = {},
          onClearFilters = {},
          onSaveSettings = {},
          onCreateSurvey = { _, _, _, _, _, _, _ -> },
          onAddQuestion = { _, _, _, _, _, _, _, _ -> },
          onTransitionSurvey = { _, _ -> },
          onSubmitSurvey = { _, _ -> },
          onSubmitFeedback = { _, _, _, _ -> },
          onTriageFeedback = { _, _, _, _ -> },
          onSendRecognition = { _, _, _, _, _ -> },
          onReviewRisk = { _, _ -> },
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Analitik").performClick()
    composeTestRule.onNodeWithTag("engagement_suppressed_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Privasi Kelompok Dilindungi").assertIsDisplayed()
  }

  @Test
  fun composeUi_hrAnalytics_displaysSeparateEngagementSatisfactionEnpsCards() {
    val hrActor = AttendanceActorContext(
      authUserId = "u1",
      tenantId = "t1",
      companyName = "PT NexHR",
      role = NexRole.HR_MANAGER,
      fullName = "Sari HR",
      employeeId = "e1",
    )
    val snap = EngagementHubSnapshot(
      permissions = EngagementPermissions(canViewAnalytics = true, canManageSurveys = true, canManageRisks = true),
      analytics = EngagementAnalyticsSummary(
        respondentCount = 10,
        activeEmployeeCount = 12,
        participationRatePct = 83.3,
        minAggregationThreshold = 5,
        suppressed = false,
        engagementScore = 78.5,
        satisfactionAvg = 82.0,
        enpsScore = 30,
        enpsRespondentCount = 10,
        promoterPct = 50.0,
        passivePct = 30.0,
        detractorPct = 20.0,
      ),
    )

    composeTestRule.setContent {
      MaterialTheme {
        EngagementHubScreen(
          actor = hrActor,
          snapshot = snap,
          syncState = EngagementSyncState.Success("2027-01-01"),
          realtimeState = RealtimeConnectionState.CONNECTED,
          isStale = false,
          activeFilter = EngagementAnalyticsFilter(),
          onRefresh = {},
          onApplyFilter = {},
          onClearFilters = {},
          onSaveSettings = {},
          onCreateSurvey = { _, _, _, _, _, _, _ -> },
          onAddQuestion = { _, _, _, _, _, _, _, _ -> },
          onTransitionSurvey = { _, _ -> },
          onSubmitSurvey = { _, _ -> },
          onSubmitFeedback = { _, _, _, _ -> },
          onTriageFeedback = { _, _, _, _ -> },
          onSendRecognition = { _, _, _, _, _ -> },
          onReviewRisk = { _, _ -> },
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Analitik").performClick()
    composeTestRule.onNodeWithTag("engagement_kpi_score").assertIsDisplayed()
    composeTestRule.onNodeWithTag("engagement_kpi_satisfaction").assertIsDisplayed()
    composeTestRule.onNodeWithTag("engagement_kpi_enps").assertIsDisplayed()
    composeTestRule.onNodeWithTag("engagement_analytics_list")
      .performScrollToNode(hasTestTag("engagement_enps_breakdown"))
    composeTestRule.onNodeWithTag("engagement_enps_breakdown").assertIsDisplayed()
  }

  private class FakeEngagementRepository : EngagementRepository {
    private val _snapshot = MutableStateFlow(EngagementHubSnapshot())
    override val snapshot: StateFlow<EngagementHubSnapshot> = _snapshot.asStateFlow()
    private val _syncState = MutableStateFlow<EngagementSyncState>(EngagementSyncState.Idle)
    override val syncState: StateFlow<EngagementSyncState> = _syncState.asStateFlow()
    private val _realtimeState = MutableStateFlow(RealtimeConnectionState.CONNECTED)
    override val realtimeState: StateFlow<RealtimeConnectionState> = _realtimeState.asStateFlow()
    private val _lastSynced = MutableStateFlow<Long?>(null)
    override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSynced.asStateFlow()
    private val _isStale = MutableStateFlow(false)
    override val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

    var refreshCount = 0
    var lastClearedTenant: String? = null

    override fun attachSuspendTokenProvider(provider: (suspend () -> String?)?) {}
    override fun updateRealtimeState(state: RealtimeConnectionState) { _realtimeState.value = state }
    override fun clearForTenantSwitch(newTenantId: String) { lastClearedTenant = newTenantId; _snapshot.value = EngagementHubSnapshot() }
    override suspend fun refresh(actor: AttendanceActorContext, filter: EngagementAnalyticsFilter, bearerJwt: String?, forceRefresh: Boolean): Result<EngagementHubSnapshot> {
      refreshCount++
      return Result.success(_snapshot.value)
    }
    override suspend fun onRealtimeEvent(actor: AttendanceActorContext, table: String, eventKey: String, bearerJwt: String?) {}
    override suspend fun upsertSettings(actor: AttendanceActorContext, settings: EngagementTenantSettings, bearerJwt: String?) = Result.success(Unit)
    override suspend fun createSurvey(actor: AttendanceActorContext, title: String, description: String, surveyType: SurveyType, privacyMode: SurveyPrivacyMode, pulseFrequency: PulseFrequency, rotationEnabled: Boolean, cycleKey: String?, bearerJwt: String?) = Result.success(Unit)
    override suspend fun addSurveyQuestion(actor: AttendanceActorContext, surveyId: String, questionText: String, questionType: QuestionType, dimensionId: String?, isRequired: Boolean, isTemplate: Boolean, rotationPoolGroup: String?, options: List<String>, bearerJwt: String?) = Result.success(Unit)
    override suspend fun transitionSurvey(actor: AttendanceActorContext, surveyId: String, operation: String, cycleKey: String?, bearerJwt: String?) = Result.success(Unit)
    override suspend fun submitSurvey(actor: AttendanceActorContext, surveyId: String, answers: List<SurveyAnswerDraft>, bearerJwt: String?) = Result.success(Unit)
    override suspend fun submitFeedback(actor: AttendanceActorContext, category: FeedbackCategory, privacyMode: SurveyPrivacyMode, title: String, content: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun triageFeedback(actor: AttendanceActorContext, feedbackId: String, operation: String, internalHrNotes: String, resolutionNote: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun sendRecognition(actor: AttendanceActorContext, recipientEmployeeId: String, categoryCode: String, sourceType: RecognitionSource, visibility: RecognitionVisibility, message: String, bearerJwt: String?) = Result.success(Unit)
    override suspend fun reviewRisk(actor: AttendanceActorContext, riskId: String, status: EngagementRiskStatus, reviewNote: String, bearerJwt: String?) = Result.success(Unit)
  }
}
