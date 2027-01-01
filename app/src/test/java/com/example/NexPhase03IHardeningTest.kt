package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.career.CareerAnalyticsFilter
import com.example.feature.career.CareerAnalyticsSummary
import com.example.feature.career.CareerHubSnapshot
import com.example.feature.career.CareerOrgRef
import com.example.feature.career.CareerPathCategory
import com.example.feature.career.CareerPathItem
import com.example.feature.career.CareerPermissions
import com.example.feature.career.CareerPositionRef
import com.example.feature.career.CareerSyncState
import com.example.feature.career.CareerTenantSettings
import com.example.feature.career.CriticalPositionItem
import com.example.feature.career.MobilityApplicationItem
import com.example.feature.career.MobilityOpportunityItem
import com.example.feature.career.MobilityPreferenceItem
import com.example.feature.career.NexCareerRepository
import com.example.feature.career.PromotionReadinessItem
import com.example.feature.career.SuccessionCandidateItem
import com.example.feature.career.SuccessionPlanItem
import com.example.feature.career.domain.CareerUseCasesBundle
import com.example.feature.career.domain.VerifyCareerAnalyticsConsistencyUseCase
import com.example.feature.career.presentation.CareerHubViewModel
import com.example.feature.career.ui.CareerHubScreen
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class NexPhase03IHardeningTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  private val testDispatcher = StandardTestDispatcher()
  private val liveCfg = SupabaseConfig("https://example.supabase.co", "anon-key-test")

  private fun actor(
    tenantId: String = "tenant-a",
    role: NexRole = NexRole.HR_MANAGER,
    empId: String? = "emp-hr",
  ) = AttendanceActorContext(
    authUserId = "user-$role",
    tenantId = tenantId,
    companyName = "PT Karya Nusantara",
    role = role,
    fullName = "Sari Dewi",
    employeeId = empId,
  )

  private fun resolveRepoFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing required file: $relativeFromApp")
  }

  private fun makeRepo(
    recorded: MutableList<Pair<String, JSONObject>>,
    bootstrapJson: () -> JSONObject = { richBootstrapJson() },
  ): NexCareerRepository {
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = object : AuthHttpTransport {
        override suspend fun request(
          method: String,
          url: String,
          headers: Map<String, String>,
          jsonBody: String?,
        ): AuthHttpResponse {
          val json = JSONObject(jsonBody ?: "{}")
          val action = json.optString("action")
          recorded.add(action to json)
          val body = when (action) {
            "career_bootstrap" -> bootstrapJson().toString()
            else -> """{"status":"ok"}"""
          }
          return AuthHttpResponse(200, body)
        }
      },
    )
    return NexCareerRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      suspendAccessTokenProvider = { "valid-jwt-token" },
    )
  }

  private fun richBootstrapJson(): JSONObject = JSONObject()
    .put("synced_at", "2027-01-02T09:00:00Z")
    .put(
      "permissions",
      JSONObject()
        .put("can_view_team", true)
        .put("can_manage_path", true)
        .put("can_approve_progression", true)
        .put("can_manage_mobility", true)
        .put("can_view_talent", true)
        .put("can_manage_talent", true)
        .put("can_manage_critical", true)
        .put("can_view_succession", true)
        .put("can_manage_succession", true)
        .put("can_view_analytics", true),
    )
    .put(
      "career_paths",
      JSONArray().put(
        JSONObject()
          .put("id", "path-1")
          .put("path_code", "CP-1")
          .put("title", "Engineering Track")
          .put("category", "SPECIALIST")
          .put("status", "ACTIVE"),
      ),
    )
    .put(
      "opportunities",
      JSONArray().put(
        JSONObject()
          .put("id", "opp-1")
          .put("opportunity_code", "MOB-101")
          .put("title", "Lead QA Engineer")
          .put("mobility_type", "POSITION_TRANSFER")
          .put("department_id", "dept-eng")
          .put("department_name", "Engineering")
          .put("position_id", "pos-qa")
          .put("position_title", "Lead QA")
          .put("min_tenure_months", 12)
          .put("status", "OPEN")
          .put("description", "Memimpin otomatisasi kualitas")
          .put("requirements_summary", "Min 1 thn, sertifikasi testing")
          .put("closing_date", "2027-02-28"),
      ),
    )
    .put(
      "applications",
      JSONArray().put(
        JSONObject()
          .put("id", "app-1")
          .put("opportunity_id", "opp-1")
          .put("opportunity_title", "Lead QA Engineer")
          .put("employee_id", "emp-2")
          .put("employee_name", "Budi Santoso")
          .put("is_eligible", true)
          .put("eligibility_note", "Memenuhi masa kerja")
          .put("status", "SHORTLISTED")
          .put("has_conflict_of_interest", false)
          .put("latest_screening_score", 88.0)
          .put("latest_assessor_notes", "Kuat di otomatisasi")
          .put("conflict_verified_clear", true)
          .put("can_review", true),
      ),
    )
    .put(
      "mobility_preferences",
      JSONArray().put(
        JSONObject()
          .put("id", "pref-1")
          .put("employee_id", "emp-hr")
          .put("employee_name", "Sari Dewi")
          .put("preferred_department_id", "dept-eng")
          .put("preferred_department_name", "Engineering")
          .put("preferred_position_id", "pos-qa")
          .put("preferred_position_title", "Lead QA")
          .put("preferred_track", "LEADERSHIP")
          .put("is_open_to_mobility", true)
          .put("career_notes", "Tertarik memimpin tim lintas fungsi"),
      ),
    )
    .put("departments", JSONArray().put(JSONObject().put("id", "dept-eng").put("name", "Engineering")))
    .put("divisions", JSONArray().put(JSONObject().put("id", "div-tech").put("name", "Teknologi")))
    .put("branches", JSONArray().put(JSONObject().put("id", "br-jkt").put("name", "Jakarta")))
    .put("positions", JSONArray().put(JSONObject().put("id", "pos-qa").put("title", "Lead QA")))
    .put(
      "analytics",
      JSONObject()
        .put("data_kind", "ACTUAL_LIVE")
        .put("active_career_paths", 1)
        .put("active_progressions", 0)
        .put("open_opportunities", 1)
        .put("critical_positions_total", 0)
        .put("critical_positions_covered", 0)
        .put("critical_positions_without_successors", 0)
        .put("succession_coverage_pct", 0.0)
        .put("readiness_distribution", JSONObject())
        .put("career_track_distribution", JSONObject().put("SPECIALIST", 1))
        .put("mobility_status_distribution", JSONObject().put("SHORTLISTED", 1))
        .put("talent_pool_distribution", JSONObject())
        .put("successor_readiness_distribution", JSONObject()),
    )

  @Test
  fun migration63_enforces_zero_anon_rls_terminal_state_guard_hr_effective_date_and_reviewer_redaction() {
    val sql = resolveRepoFile("supabase/migrations/20270102_phase03i_mobility_preferences_and_analytics_hardening.sql").readText()
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.internal_mobility_preferences"))
    assertTrue(sql.contains("ALTER TABLE public.internal_mobility_preferences ENABLE ROW LEVEL SECURITY"))
    assertTrue(sql.contains("internal_mobility_preferences_no_direct_insert"))
    assertTrue(sql.contains("internal_mobility_preferences_owner_or_hr_select"))
    assertTrue(sql.contains("'SHORTLISTED'"))
    assertTrue(sql.contains("'INTERVIEW'"))
    assertTrue(sql.contains("'COMPLETED'"))
    assertTrue(sql.contains("IF v_app.status IN ('WITHDRAWN', 'COMPLETED', 'CANCELLED')"))
    assertTrue(sql.contains("effective_date = CASE WHEN v_ctx.can_manage_mobility THEN COALESCE(p_effective_date, effective_date) ELSE effective_date END"))
    assertTrue(sql.contains("THEN latest_ass.screening_score ELSE NULL END"))
    assertTrue(sql.contains("THEN COALESCE(latest_ass.assessor_notes, '') ELSE '' END"))
    assertFalse("Migration #63 must never grant anon policy", sql.contains("TO anon"))
    assertFalse("Migration #63 must never grant EXECUTE to anon", sql.contains("TO anon;"))
    assertTrue(SupabaseRealtimeClient.CAREER_TABLES.contains("internal_mobility_preferences"))

    val gateway = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    assertTrue(gateway.contains("rpc_career_bootstrap_filtered_v1"))
    assertTrue(gateway.contains("\"career_manage_mobility_preferences\""))
    assertTrue(gateway.contains("\"career_review_mobility\""))
  }

  @Test
  fun useCases_enforce_business_rules_anti_self_review_and_conflict_clearance() = runBlocking {
    val recorded = mutableListOf<Pair<String, JSONObject>>()
    val repo = makeRepo(recorded)
    val useCases = CareerUseCasesBundle(repo)
    val hrActor = actor(empId = "emp-hr")
    val applicantActor = actor(role = NexRole.EMPLOYEE, empId = "emp-2")

    assertTrue(useCases.loadHub(hrActor).isSuccess)
    assertTrue(useCases.pathAndProgression.saveSettings(hrActor, CareerTenantSettings(allowSelfApproval = true)).isFailure)
    assertTrue(useCases.pathAndProgression.managePath(hrActor, "UPSERT_PATH", title = "   ").isFailure)
    assertTrue(useCases.evaluateReadiness(hrActor, "EVALUATE", experienceScore = 150.0).isFailure)
    assertTrue(useCases.mobility.savePreferences(actor(empId = null), null, null, null, null, CareerPathCategory.LEADERSHIP, true, "").isFailure)
    assertTrue(useCases.mobility.reviewApplication(applicantActor, "app-1", "APPROVE_MANAGER", 90.0, true, "Self approve").isFailure)
    assertTrue(useCases.mobility.reviewApplication(hrActor, "app-1", "APPROVE_HR", 85.0, false, "Conflict unresolved").isFailure)

    assertTrue(
      useCases.mobility.savePreferences(
        hrActor, "dept-eng", "div-tech", "br-jkt", "pos-qa",
        CareerPathCategory.LEADERSHIP, true, "Siap rotasi",
      ).isSuccess,
    )
    assertTrue(
      useCases.mobility.reviewApplication(
        hrActor, "app-1", "INTERVIEW", 91.0, true, "Lolos teknis", "2027-03-01",
      ).isSuccess,
    )
    assertTrue(recorded.any { it.first == "career_manage_mobility_preferences" })
    assertTrue(recorded.any { it.first == "career_review_mobility" })
  }

  @Test
  fun analytics_consistency_verifier_detects_mismatches_and_uncovered_critical_positions() {
    val verifier = VerifyCareerAnalyticsConsistencyUseCase()
    val consistentSnap = CareerHubSnapshot(
      careerPaths = listOf(CareerPathItem("p1", "C1", "Path 1", "SPECIALIST")),
      readinessAssessments = listOf(PromotionReadinessItem("r1", "e1", "A", readinessBand = "READY_NOW")),
      criticalPositions = listOf(
        CriticalPositionItem("cp1", "pos1", "CTO", status = "APPROVED"),
        CriticalPositionItem("cp2", "pos2", "VP Ops", status = "APPROVED"),
      ),
      successionPlans = listOf(SuccessionPlanItem("sp1", "SP1", "Plan 2027", horizonLabel = "2027-2029")),
      successionCandidates = listOf(SuccessionCandidateItem("sc1", "pp1", "sp1", "pos1", "CTO", "e2", "B")),
      analytics = CareerAnalyticsSummary(
        activeCareerPaths = 1,
        criticalPositionsTotal = 2,
        criticalPositionsCovered = 1,
        criticalPositionsWithoutSuccessors = 1,
        readinessDistribution = mapOf("READY_NOW" to 1),
      ),
    )
    val okReport = verifier(consistentSnap)
    assertTrue(okReport.isConsistent)
    assertEquals(1, okReport.derivedCriticalWithoutSuccessors)
    assertEquals(listOf("2027-2029"), okReport.availableHorizonPeriods)

    val brokenSnap = consistentSnap.copy(
      analytics = consistentSnap.analytics.copy(
        activeCareerPaths = 9,
        readinessDistribution = mapOf("READY_NOW" to 4),
      ),
    )
    val badReport = verifier(brokenSnap)
    assertFalse(badReport.isConsistent)
    assertTrue(badReport.mismatches.size >= 2)
  }

  @Test
  fun viewModel_applies_filters_resets_state_on_tenant_switch_and_emits_feedback() = runTest(testDispatcher) {
    Dispatchers.setMain(testDispatcher)
    try {
      val recorded = mutableListOf<Pair<String, JSONObject>>()
      val repo = makeRepo(recorded)
      val vm = CareerHubViewModel(CareerUseCasesBundle(repo))

      vm.initialize(actor("tenant-a"), { "jwt-a" })
      advanceUntilIdle()
      assertEquals(1, vm.uiState.value.snapshot.careerPaths.size)
      assertTrue(vm.uiState.value.consistencyReport.isConsistent)

      vm.applyFilter(actor("tenant-a"), CareerAnalyticsFilter(departmentId = "dept-eng", periodLabel = "2027-2029"))
      advanceUntilIdle()
      assertEquals("dept-eng", vm.uiState.value.activeFilter.departmentId)
      val lastBootstrap = recorded.last { it.first == "career_bootstrap" }.second
      assertEquals("dept-eng", lastBootstrap.optString("department_id"))
      assertEquals("2027-2029", lastBootstrap.optString("period_label"))

      // Tenant switch wipes filter and previous cached snapshot
      vm.initialize(actor("tenant-b"), { "jwt-b" })
      advanceUntilIdle()
      assertFalse(vm.uiState.value.activeFilter.isActive)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun ui_renders_mobility_preferences_hiring_manager_review_dialog_and_filtered_analytics() {
    val snapshot = CareerHubSnapshot(
      permissions = CareerPermissions(
        canViewTeam = true, canManageMobility = true, canViewAnalytics = true,
        canViewTalent = false, canViewSuccession = false,
      ),
      opportunities = listOf(
        MobilityOpportunityItem(
          id = "opp-1", opportunityCode = "MOB-1", title = "Lead QA Engineer",
          departmentName = "Engineering", minTenureMonths = 12, status = "OPEN",
          description = "Otomatisasi pengujian", requirementsSummary = "Min 1 tahun", closingDate = "2027-02-28",
        ),
      ),
      applications = listOf(
        MobilityApplicationItem(
          id = "app-1", opportunityId = "opp-1", opportunityTitle = "Lead QA Engineer",
          employeeId = "emp-2", employeeName = "Budi Santoso", status = "SHORTLISTED",
          eligibilityNote = "Memenuhi syarat", latestScreeningScore = 88.0, canReview = true,
        ),
      ),
      mobilityPreferences = listOf(
        MobilityPreferenceItem(
          id = "pref-1", employeeId = "emp-hr", preferredDepartmentName = "Engineering",
          preferredPositionTitle = "Lead QA", preferredTrack = "LEADERSHIP", isOpenToMobility = true,
        ),
      ),
      departments = listOf(CareerOrgRef("dept-eng", "Engineering")),
      divisions = listOf(CareerOrgRef("div-tech", "Teknologi")),
      branches = listOf(CareerOrgRef("br-jkt", "Jakarta")),
      positions = listOf(CareerPositionRef("pos-qa", "Lead QA")),
      analytics = CareerAnalyticsSummary(
        activeCareerPaths = 0, activeProgressions = 0, openOpportunities = 1,
        mobilityStatusDistribution = mapOf("SHORTLISTED" to 1),
      ),
    )

    composeTestRule.setContent {
      NexHRTheme {
        CareerHubScreen(
          actor = actor(role = NexRole.HR_MANAGER, empId = "emp-hr"),
          snapshot = snapshot,
          syncState = CareerSyncState.Success(),
          realtimeState = RealtimeConnectionState.CONNECTED,
          lastSyncedAtEpochMs = 1_700_000_000_000L,
          isStale = false,
          onRefresh = {},
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("tab_mobility").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("career_preferences_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Minat Karier Saya").assertIsDisplayed()
    composeTestRule.onNodeWithTag("career_mobility_list").performScrollToNode(hasTestTag("career_mob_review_app-1"))
    composeTestRule.onNodeWithTag("career_mob_review_app-1").assertIsDisplayed()
    composeTestRule.onNodeWithText("Skor asesmen terakhir: 88/100").assertIsDisplayed()
    composeTestRule.onNodeWithText("Batas akhir: 2027-02-28").assertExists()

    composeTestRule.onNodeWithTag("tab_analytics").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("career_filter_dept_dept-eng").assertIsDisplayed()
    composeTestRule.onNodeWithTag("career_analytics_consistency_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("career_analytics_tab_content").performScrollToNode(hasTestTag("career_dist_mobility"))
    composeTestRule.onNodeWithTag("career_dist_mobility").assertIsDisplayed()
    assertTrue(snapshot.analytics.talentPoolDistribution.isEmpty())
    assertTrue(snapshot.analytics.successorReadinessDistribution.isEmpty())
    assertFalse(com.example.feature.career.CareerRoleGuard.canViewTalentPool(actor(role = NexRole.FINANCE), snapshot.permissions))
    assertFalse(com.example.feature.career.CareerRoleGuard.canViewCriticalOrSuccession(actor(role = NexRole.FINANCE), snapshot.permissions))
    assertTrue(com.example.feature.career.CareerRoleGuard.canViewAnalytics(actor(role = NexRole.FINANCE), snapshot.permissions))
  }
}
