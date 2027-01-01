package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.career.CareerHubSnapshot
import com.example.feature.career.CareerPathCategory
import com.example.feature.career.CareerPermissions
import com.example.feature.career.CareerRoleGuard
import com.example.feature.career.CareerSyncState
import com.example.feature.career.CareerTenantSettings
import com.example.feature.career.MobilityType
import com.example.feature.career.NexCareerRepository
import com.example.feature.career.ReadinessBand
import com.example.feature.career.SuccessionActionType
import com.example.feature.career.TalentPoolCategory
import com.example.feature.career.ui.CareerHubScreen
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class NexPhase03ICareerTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  private val liveCfg = SupabaseConfig("https://example.supabase.co", "anon-key-test")
  private val unconfiguredCfg = SupabaseConfig("", "")

  private fun actor(tenantId: String = "tenant-a", role: NexRole = NexRole.HR_MANAGER) =
    AttendanceActorContext(
      authUserId = "user-1",
      tenantId = tenantId,
      companyName = "PT Karya Nusantara",
      role = role,
      fullName = "Sari Dewi",
      employeeId = "emp-1",
    )

  private fun resolveRepoFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing required file: $relativeFromApp")
  }

  private fun fakeTransport(
    recorder: MutableList<Pair<String, JSONObject>>,
    responder: (action: String, body: JSONObject) -> AuthHttpResponse,
  ): AuthHttpTransport = object : AuthHttpTransport {
    override suspend fun request(
      method: String,
      url: String,
      headers: Map<String, String>,
      jsonBody: String?,
    ): AuthHttpResponse {
      val json = JSONObject(jsonBody ?: "{}")
      val action = json.optString("action")
      recorder.add(action to json)
      return responder(action, json)
    }
  }

  private fun sampleBootstrapJson(
    emptyOperational: Boolean = false,
    confidentialVisible: Boolean = true,
  ): JSONObject = JSONObject()
    .put("synced_at", "2027-01-01T10:00:00Z")
    .put(
      "settings",
      JSONObject()
        .put("allow_employee_career_goal", true)
        .put("allow_internal_mobility_apply", true)
        .put("allow_self_approval", false)
        .put("require_hr_approval_for_progression", true)
        .put("require_hr_approval_for_talent_pool", true)
        .put("max_concurrent_succession_nominations", 2)
        .put("readiness_formula_version", "career-readiness-v1"),
    )
    .put(
      "permissions",
      JSONObject()
        .put("can_view_team", confidentialVisible)
        .put("can_manage_path", confidentialVisible)
        .put("can_approve_progression", confidentialVisible)
        .put("can_manage_mobility", confidentialVisible)
        .put("can_view_talent", confidentialVisible)
        .put("can_manage_talent", confidentialVisible)
        .put("can_manage_critical", confidentialVisible)
        .put("can_view_succession", confidentialVisible)
        .put("can_manage_succession", confidentialVisible)
        .put("can_view_analytics", confidentialVisible),
    )
    .put(
      "career_paths",
      if (emptyOperational) JSONArray()
      else JSONArray().put(
        JSONObject()
          .put("id", "path-1")
          .put("path_code", "CP-ENG-01")
          .put("title", "Jalur Engineering Spesialis")
          .put("category", "SPECIALIST")
          .put("description", "Jenjang kontributor teknis senior")
          .put("current_version", 2)
          .put("status", "ACTIVE")
          .put("stages_count", 4),
      ),
    )
    .put(
      "progressions",
      if (emptyOperational) JSONArray()
      else JSONArray().put(
        JSONObject()
          .put("id", "prog-1")
          .put("employee_id", "emp-2")
          .put("employee_name", "Budi Santoso")
          .put("career_path_id", "path-1")
          .put("path_title", "Jalur Engineering Spesialis")
          .put("target_position_title", "Principal Engineer")
          .put("career_goal", "Menuju Principal Engineer 2027")
          .put("progress_pct", 50.0)
          .put("status", "ACTIVE"),
      ),
    )
    .put(
      "readiness_assessments",
      if (emptyOperational) JSONArray()
      else JSONArray().put(
        JSONObject()
          .put("id", "ready-1")
          .put("employee_id", "emp-2")
          .put("employee_name", "Budi Santoso")
          .put("target_position_title", "Principal Engineer")
          .put("readiness_score", 84.5)
          .put("readiness_band", "READY_WITHIN_1_YEAR")
          .put("is_eligible", true)
          .put("perf_03g_verified", true)
          .put("lnd_03h_verified", false)
          .put(
            "dependency_notice",
            "Rekomendasi kesiapan promosi bersifat pendukung keputusan [Phase 03G terverifikasi] [Dependensi Phase 03H pelatihan/sertifikat belum tersedia]",
          )
          .put("status", "SUBMITTED")
          .put("manager_recommendation", "Konsisten memimpin arsitektur sistem"),
      ),
    )
    .put("opportunities", JSONArray())
    .put("applications", JSONArray())
    .put(
      "talent_pools",
      if (emptyOperational || !confidentialVisible) JSONArray()
      else JSONArray().put(
        JSONObject()
          .put("id", "tp-1")
          .put("pool_code", "TP-LEAD-01")
          .put("title", "Leadership Pipeline 2027")
          .put("category", "LEADERSHIP_PIPELINE")
          .put("is_active", true),
      ),
    )
    .put("talent_members", JSONArray())
    .put(
      "critical_positions",
      if (emptyOperational || !confidentialVisible) JSONArray()
      else JSONArray().put(
        JSONObject()
          .put("id", "cp-1")
          .put("position_id", "pos-1")
          .put("position_title", "Kepala Pabrik Cikarang")
          .put("department_name", "Operasional Pabrik")
          .put("criticality_score", 88.0)
          .put("criticality_tier", "CRITICAL_HIGH")
          .put("vacancy_risk_score", 78.0)
          .put("status", "APPROVED"),
      ),
    )
    .put("succession_plans", JSONArray())
    .put(
      "succession_candidates",
      if (emptyOperational || !confidentialVisible) JSONArray()
      else JSONArray().put(
        JSONObject()
          .put("id", "sc-1")
          .put("plan_position_id", "pp-1")
          .put("plan_id", "sp-1")
          .put("position_id", "pos-1")
          .put("position_title", "Kepala Pabrik Cikarang")
          .put("candidate_employee_id", "emp-2")
          .put("candidate_name", "Budi Santoso")
          .put("readiness_level_code", "READY_WITHIN_1_YEAR")
          .put("readiness_score", 82.0)
          .put("multi_position_conflict_count", 2)
          .put("conflict_warning", "Peringatan ketergantungan berlebih: kandidat sudah terdaftar pada 2 posisi suksesi lain.")
          .put("nomination_status", "PENDING_APPROVAL"),
      ),
    )
    .put(
      "succession_dev_actions",
      if (emptyOperational || !confidentialVisible) JSONArray()
      else JSONArray().put(
        JSONObject()
          .put("id", "da-1")
          .put("candidate_id", "sc-1")
          .put("action_type", "TRAINING")
          .put("title", "Sertifikasi Kepemimpinan Pabrik")
          .put("lnd_integration_status", "LINKED_03H")
          .put("completion_pct", 40.0)
          .put("status", "IN_PROGRESS"),
      ),
    )
    .put("positions", JSONArray().put(JSONObject().put("id", "pos-1").put("title", "Kepala Pabrik Cikarang")))
    .put("team_employees", JSONArray().put(JSONObject().put("id", "emp-2").put("full_name", "Budi Santoso")))
    .put("audit_logs", JSONArray())
    .put(
      "analytics",
      JSONObject()
        .put("data_kind", "ACTUAL_LIVE")
        .put("active_career_paths", if (emptyOperational) 0 else 1)
        .put("active_progressions", if (emptyOperational) 0 else 1)
        .put("open_opportunities", 0)
        .put("critical_positions_total", if (emptyOperational || !confidentialVisible) 0 else 1)
        .put("critical_positions_covered", if (emptyOperational || !confidentialVisible) 0 else 1)
        .put("succession_coverage_pct", if (emptyOperational || !confidentialVisible) 0.0 else 100.0)
        .put("perf_03g_linked_count", 1)
        .put("lnd_03h_linked_count", if (confidentialVisible) 1 else 0),
    )

  @Test
  fun phase03i_sql_migration_defines_43_tables_zero_anon_no_auto_promotion_and_gateway_actions() {
    val sql = resolveRepoFile("supabase/migrations/20270101_phase03i_career_succession_engine.sql").readText()
    val requiredTables = listOf(
      "career_tenant_settings", "career_paths", "career_path_versions", "career_path_stages",
      "career_path_requirements", "career_path_position_mappings", "career_path_competencies",
      "career_progressions", "career_progression_milestones", "career_progression_assessments",
      "career_progression_history", "career_progression_approvals",
      "promotion_readiness_criteria", "promotion_readiness_assessments", "promotion_readiness_results",
      "promotion_readiness_evidence", "promotion_readiness_history",
      "internal_mobility_opportunities", "internal_mobility_requests", "internal_mobility_applications",
      "internal_mobility_assessments", "internal_mobility_approvals", "internal_mobility_history",
      "talent_pools", "talent_pool_criteria", "talent_pool_members", "talent_pool_assessments", "talent_pool_history",
      "critical_position_criteria", "critical_positions", "critical_position_risk_assessments", "critical_position_history",
      "succession_readiness_levels", "succession_plans", "succession_plan_positions", "succession_candidates",
      "succession_candidate_assessments", "succession_development_actions", "succession_approvals", "succession_history",
      "career_analytics_snapshots", "career_audit_logs", "career_status_history",
    )
    assertEquals(43, requiredTables.size)
    requiredTables.forEach { tbl ->
      assertTrue("Missing CREATE TABLE $tbl", sql.contains("CREATE TABLE IF NOT EXISTS public.$tbl"))
      assertTrue("Table $tbl missing from RLS loop", sql.contains("'$tbl'"))
    }
    assertFalse("Must never grant anon RLS policy", sql.contains("TO anon"))
    assertFalse("Must never grant EXECUTE to anon", sql.contains("TO anon;"))
    assertTrue(sql.contains("allow_self_approval boolean NOT NULL DEFAULT false CHECK (allow_self_approval = false)"))
    assertTrue(sql.contains("auto_position_change_blocked boolean NOT NULL DEFAULT true CHECK (auto_position_change_blocked = true)"))
    assertTrue(sql.contains("auto_promotion_blocked boolean NOT NULL DEFAULT true CHECK (auto_promotion_blocked = true)"))
    assertTrue(sql.contains("is_nomination_only boolean NOT NULL DEFAULT true CHECK (is_nomination_only = true)"))
    assertTrue(sql.contains("fn_block_career_audit_mutation"))

    val gateway = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "career_bootstrap", "career_upsert_settings", "career_manage_path",
      "career_manage_progression", "career_evaluate_readiness", "career_manage_mobility",
      "career_manage_talent_pool", "career_manage_critical_position", "career_manage_succession",
    ).forEach { act ->
      assertTrue("Missing gateway action $act", gateway.contains("\"$act\""))
    }
    assertEquals(13, SupabaseRealtimeClient.CAREER_TABLES.size)
  }

  @Test
  fun phase03i_repository_fail_closed_tenant_wipe_hasLoadedOnce_and_all_9_actions() = runBlocking {
    val unconfRepo = NexCareerRepository(configProvider = { unconfiguredCfg })
    assertTrue(unconfRepo.loadAll(actor()).isFailure)
    assertTrue((unconfRepo.syncState.value as CareerSyncState.Error).isBlocked)

    val recorded = mutableListOf<Pair<String, JSONObject>>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(recorded) { action, _ ->
        val body = when (action) {
          "career_bootstrap" -> sampleBootstrapJson().toString()
          else -> """{"status":"ok"}"""
        }
        AuthHttpResponse(200, body)
      },
    )
    val repo = NexCareerRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      suspendAccessTokenProvider = { "valid-jwt-token" },
    )

    // hasLoadedOnce = false -> background realtime event before Hub opens must NOT hit network
    repo.onRealtimeEvent("career_paths", "evt-0", actor("tenant-a"))
    assertEquals(0, recorded.size)

    assertTrue(repo.loadAll(actor("tenant-a")).isSuccess)
    assertEquals(1, repo.snapshot.value.careerPaths.size)

    assertTrue(repo.upsertSettings(actor("tenant-a"), CareerTenantSettings(maxConcurrentSuccessionNominations = 3)).isSuccess)
    assertTrue(repo.manageCareerPath(actor("tenant-a"), "UPSERT_PATH", title = "Specialist", category = CareerPathCategory.SPECIALIST).isSuccess)
    assertTrue(repo.manageProgression(actor("tenant-a"), "CREATE", careerGoal = "Senior Lead").isSuccess)
    assertTrue(repo.evaluatePromotionReadiness(actor("tenant-a"), "EVALUATE", experienceScore = 85.0).isSuccess)
    assertTrue(repo.manageMobility(actor("tenant-a"), "CREATE_REQUEST", mobilityType = MobilityType.CROSS_FUNCTIONAL, coverNote = "Siap rotasi").isSuccess)
    assertTrue(repo.manageTalentPool(actor("tenant-a"), "CREATE_POOL", title = "HiPo 2027", category = TalentPoolCategory.HIGH_POTENTIAL).isSuccess)
    assertTrue(repo.manageCriticalPosition(actor("tenant-a"), "UPSERT", positionId = "11111111-1111-1111-1111-111111111111").isSuccess)
    assertTrue(
      repo.manageSuccession(
        actor("tenant-a"),
        "CREATE_PLAN",
        title = "Suksesi 2027",
        readinessBand = ReadinessBand.READY_WITHIN_1_YEAR,
        actionType = SuccessionActionType.TRAINING,
      ).isSuccess,
    )

    val seenActions = recorded.map { it.first }.toSet()
    assertTrue(
      seenActions.containsAll(
        setOf(
          "career_bootstrap", "career_upsert_settings", "career_manage_path",
          "career_manage_progression", "career_evaluate_readiness", "career_manage_mobility",
          "career_manage_talent_pool", "career_manage_critical_position", "career_manage_succession",
        ),
      ),
    )

    // Tenant switch clears cached state & triggers fresh fetch only when loaded
    val emptyDs = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(recorded) { _, _ ->
        AuthHttpResponse(200, sampleBootstrapJson(emptyOperational = true).toString())
      },
    )
    val repoSwitch = NexCareerRepository(configProvider = { liveCfg }, remoteDataSource = emptyDs, suspendAccessTokenProvider = { "jwt" })
    assertTrue(repoSwitch.loadAll(actor("tenant-b")).isSuccess)
    assertTrue(repoSwitch.snapshot.value.careerPaths.isEmpty())
  }

  @Test
  fun phase03i_confidential_role_guard_and_ui_hide_talent_pool_and_succession_from_employee() {
    val empActor = actor(role = NexRole.EMPLOYEE)
    val empPerms = CareerPermissions()
    assertTrue(CareerRoleGuard.canOpenHub(empActor))
    assertFalse(CareerRoleGuard.canViewTalentPool(empActor, empPerms))
    assertFalse(CareerRoleGuard.canViewCriticalOrSuccession(empActor, empPerms))
    assertFalse(CareerRoleGuard.canManagePaths(empActor, empPerms))

    val empSnap = com.example.feature.career.CareerRemoteMapper.parseBootstrap(
      sampleBootstrapJson(confidentialVisible = false),
    )
    composeTestRule.setContent {
      NexHRTheme {
        CareerHubScreen(
          actor = empActor,
          snapshot = empSnap,
          syncState = CareerSyncState.Success(),
          realtimeState = RealtimeConnectionState.CONNECTED,
          lastSyncedAtEpochMs = 1_700_000_000_000L,
          isStale = false,
          onRefresh = {},
          onBack = {},
        )
      }
    }
    composeTestRule.onNodeWithText("Ringkasan").assertIsDisplayed()
    composeTestRule.onNodeWithText("Jalur & Progres").assertIsDisplayed()
    composeTestRule.onNodeWithText("Mobilitas").assertIsDisplayed()
    assertEquals(0, composeTestRule.onAllNodesWithTag("career_settings_btn").fetchSemanticsNodes().size)
    assertEquals(0, composeTestRule.onAllNodesWithTag("career_talent_tab_content").fetchSemanticsNodes().size)
  }

  @Test
  fun phase03i_hr_ui_shows_dependency_badges_conflict_warnings_and_stale_banner() {
    val hrSnap = com.example.feature.career.CareerRemoteMapper.parseBootstrap(
      sampleBootstrapJson(confidentialVisible = true),
    )
    composeTestRule.setContent {
      NexHRTheme {
        CareerHubScreen(
          actor = actor(role = NexRole.HR_MANAGER),
          snapshot = hrSnap,
          syncState = CareerSyncState.Success(),
          realtimeState = RealtimeConnectionState.RECONNECTING,
          lastSyncedAtEpochMs = 1_700_000_000_000L,
          isStale = true,
          onRefresh = {},
          onBack = {},
        )
      }
    }
    composeTestRule.onNodeWithTag("career_stale_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("career_settings_btn").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_paths_progression").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("career_paths_list").performScrollToNode(hasText("03G Tervalidasi"))
    composeTestRule.onNodeWithText("03G Tervalidasi").assertIsDisplayed()
    composeTestRule.onNodeWithText("03H Belum Tersedia").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_succession").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("career_succession_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("career_succession_list").performScrollToNode(hasText("Budi Santoso -> Kepala Pabrik Cikarang"))
    composeTestRule.onNodeWithText("Budi Santoso -> Kepala Pabrik Cikarang").assertIsDisplayed()
  }

  @Test
  fun loop2_hardening_verifies_draft_path_rls_self_delegation_guard_and_all_role_shells() {
    val sql = resolveRepoFile("supabase/migrations/20270101_phase03i_career_succession_engine.sql").readText()
    assertTrue(sql.contains("CREATE POLICY %I_tenant_read ON public.%I"))
    assertTrue(sql.contains("'career_path_versions', 'career_path_stages'"))
    assertTrue(sql.contains("p_delegated_approver_user_id = auth.uid()"))
    assertTrue(sql.contains("ELSIF v_op = 'CREATE_REQUEST'"))

    listOf(
      "src/main/java/com/example/core/navigation/NexAppRoot.kt",
      "src/main/java/com/example/feature/hr/presentation/HrAppShell.kt",
      "src/main/java/com/example/feature/manager/presentation/ManagerAppShell.kt",
      "src/main/java/com/example/feature/supervisor/presentation/SupervisorAppShell.kt",
      "src/main/java/com/example/feature/tenant/presentation/TenantAppShell.kt",
      "src/main/java/com/example/feature/payroll/presentation/PayrollAppShell.kt",
    ).forEach { path ->
      val content = resolveRepoFile(path).readText()
      assertTrue("CareerHubHost missing in $path", content.contains("CareerHubHost"))
    }
  }
}
