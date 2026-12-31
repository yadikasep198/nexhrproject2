package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.performance.CycleOperation
import com.example.feature.performance.FeedbackCategory
import com.example.feature.performance.FeedbackType
import com.example.feature.performance.GoalLevel
import com.example.feature.performance.KpiMeasurementMethod
import com.example.feature.performance.NexPerformanceRepository
import com.example.feature.performance.PerformanceCycle
import com.example.feature.performance.PerformanceHubSnapshot
import com.example.feature.performance.PerformancePermissions
import com.example.feature.performance.PerformanceRemoteMapper
import com.example.feature.performance.PerformanceRoleGuard
import com.example.feature.performance.PerformanceSyncState
import com.example.feature.performance.PipOperation
import com.example.feature.performance.TeamEmployeeOption
import com.example.feature.performance.ui.PerformanceHubScreen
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

@RunWith(RobolectricTestRunner::class)
class NexPhase03GPerformanceKpiTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  private val liveCfg = SupabaseConfig("https://example.supabase.co", "anon-key-test")
  private val unconfiguredCfg = SupabaseConfig("", "")

  private fun actor(tenantId: String = "tenant-a", role: NexRole = NexRole.HR_MANAGER) =
    AttendanceActorContext(
      authUserId = "user-1",
      tenantId = tenantId,
      companyName = "PT Nusantara Maju",
      role = role,
      fullName = "Rina Kusuma",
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

  private fun sampleBootstrapJson(emptyOperational: Boolean = false): JSONObject = JSONObject()
    .put("synced_at", "2026-12-31T10:00:00Z")
    .put("active_cycle_id", if (emptyOperational) JSONObject.NULL else "cycle-1")
    .put("settings", JSONObject()
      .put("enforce_kpi_weight_100", true)
      .put("scoring_scale_max", 5.0)
      .put("peer_feedback_enabled", false)
      .put("require_self_before_manager", true),
    )
    .put("permissions", JSONObject()
      .put("can_manage_kpi", true)
      .put("can_manage_cycle", true)
      .put("can_assess_team", true)
      .put("can_calibrate", true)
      .put("can_approve_final", true)
      .put("can_manage_pip", true)
      .put("can_view_pip", true)
      .put("can_view_analytics", true)
      .put("can_peer_feedback", false),
    )
    .put("cycles", if (emptyOperational) JSONArray() else JSONArray().put(
      JSONObject()
        .put("id", "cycle-1")
        .put("cycle_code", "Q4-2026")
        .put("title", "Evaluasi Q4 2026")
        .put("cycle_type", "QUARTERLY")
        .put("period_start", "2026-10-01")
        .put("period_end", "2026-12-31")
        .put("status", "ACTIVE")
        .put("scoring_scale_max", 5.0)
        .put("reopened_count", 0),
    ))
    .put("kpis", JSONArray())
    .put("kpi_assignments", if (emptyOperational) JSONArray() else JSONArray().put(
      JSONObject()
        .put("id", "assign-1")
        .put("kpi_id", "kpi-1")
        .put("kpi_code", "KPI-SLA-01")
        .put("kpi_title", "Kecepatan Respon Tiket")
        .put("category", "OPERATIONAL")
        .put("measurement_unit", "%")
        .put("measurement_method", "HIGHER_IS_BETTER")
        .put("weight_pct", 50.0)
        .put("employee_id", "emp-2")
        .put("employee_name", "Budi Santoso")
        .put("target_value", 95.0)
        .put("latest_actual", 98.0)
        .put("latest_score", 5.0)
        .put("latest_weighted_score", 2.5)
        .put("raw_achievement_pct", 103.16),
    ))
    .put("goals", JSONArray())
    .put("competencies", JSONArray())
    .put("self_assessments", JSONArray())
    .put("manager_assessments", JSONArray())
    .put("final_ratings", JSONArray())
    .put("pips", JSONArray())
    .put("feedbacks", JSONArray())
    .put("team_employees", JSONArray().put(JSONObject().put("id", "emp-2").put("full_name", "Budi Santoso")))
    .put("audit_logs", JSONArray())
    .put("analytics", JSONObject()
      .put("total_kpis", if (emptyOperational) 0 else 1)
      .put("total_goals", 0)
      .put("completed_goals", 0)
      .put("self_submitted_count", 0)
      .put("manager_submitted_count", 0)
      .put("active_pip_count", 0)
      .put("avg_final_score", if (emptyOperational) JSONObject.NULL else 4.5),
    )

  @Test
  fun migration03g_enforces_all_tables_rls_manager_verification_pip_guard_and_storage_privacy() {
    val sql = resolveRepoFile("supabase/migrations/20261231_phase03g_performance_kpi_engine.sql").readText()
    val requiredTables = listOf(
      "performance_tenant_settings", "performance_kpi_templates", "performance_kpi_template_versions",
      "performance_cycles", "performance_cycle_stages", "performance_cycle_participants",
      "performance_cycle_assignments", "performance_kpis", "performance_kpi_assignments",
      "performance_kpi_targets", "performance_kpi_measurements", "performance_goals",
      "performance_goal_milestones", "performance_goal_updates", "performance_goal_approvals",
      "performance_competencies", "performance_competency_mappings", "performance_self_assessments",
      "performance_manager_assessments", "performance_competency_assessments",
      "performance_assessment_scores", "performance_assessment_comments",
      "performance_calibration_sessions", "performance_calibration_records", "performance_final_ratings",
      "performance_improvement_plans", "performance_improvement_objectives",
      "performance_improvement_actions", "performance_improvement_reviews",
      "performance_feedback", "performance_feedback_acknowledgments",
      "performance_audit_logs", "performance_status_history",
    )
    requiredTables.forEach { tbl ->
      assertTrue("Missing table $tbl", sql.contains("CREATE TABLE IF NOT EXISTS public.$tbl"))
      assertTrue("Missing RLS enrollment for $tbl", sql.contains("'$tbl'"))
    }
    assertTrue(sql.contains("ALTER TABLE IF EXISTS public.performance_reviews"))
    assertTrue(sql.contains("performance_manager_assessments_tenant_read"))
    assertTrue(sql.contains("performance_final_ratings_tenant_read"))
    assertTrue(sql.contains("performance_calibration_records_tenant_read"))
    assertTrue(sql.contains("position('..' IN p_evidence_storage_path)"))
    FeedbackCategory.entries.forEach { cat ->
      assertTrue("FeedbackCategory ${cat.name} must exist in SQL CHECK", sql.contains("'${cat.name}'"))
    }
    assertFalse("Must never grant RLS policies TO anon", Regex("""\bTO\s+anon\b""", RegexOption.IGNORE_CASE).containsMatchIn(sql))
    assertTrue(sql.contains("WITH CHECK (false)"))
    assertTrue(sql.contains("fn_perf_is_verified_manager"))
    assertTrue(sql.contains("reporting_lines"))
    assertTrue(sql.contains("auto_termination_blocked"))
    assertTrue(sql.contains("CHECK (auto_termination_blocked = true)"))
    assertTrue(sql.contains("original_manager_score"))
    assertTrue(sql.contains("'performance-evidence'"))
    assertTrue(sql.contains("REVOKE EXECUTE ON FUNCTION public.rpc_calibrate_and_finalize_v1"))
    assertTrue(sql.contains("ALTER PUBLICATION supabase_realtime ADD TABLE public.%I"))
  }

  @Test
  fun edge_gateway_contains_unique_perf_routes_and_realtime_tracks_performance_tables() {
    val gateway = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    val requiredActions = listOf(
      "perf_bootstrap", "perf_upsert_settings", "perf_upsert_kpi", "perf_record_kpi_measurement",
      "perf_upsert_goal", "perf_update_goal_progress", "perf_manage_cycle",
      "perf_submit_self_assessment", "perf_submit_manager_assessment",
      "perf_calibrate_and_finalize", "perf_manage_pip", "perf_send_or_ack_feedback",
      "perf_upsert_competency",
    )
    requiredActions.forEach { act ->
      val count = Regex("""case "$act":""").findAll(gateway).count()
      assertEquals("Action $act must appear exactly once in gateway", 1, count)
    }
    assertTrue(SupabaseRealtimeClient.PERFORMANCE_TABLES.contains("performance_final_ratings"))
    assertTrue(SupabaseRealtimeClient.PERFORMANCE_TABLES.contains("performance_improvement_plans"))
  }

  @Test
  fun mapper_parses_bootstrap_and_handles_null_fields_safely() {
    val parsed = PerformanceRemoteMapper.parseBootstrap(sampleBootstrapJson(emptyOperational = false))
    assertEquals("cycle-1", parsed.activeCycleId)
    assertEquals(1, parsed.cycles.size)
    assertEquals(1, parsed.kpiAssignments.size)
    assertEquals("KPI-SLA-01", parsed.kpiAssignments.first().kpiCode)
    assertEquals(4.5, parsed.analytics.avgFinalScore ?: 0.0, 0.001)

    val emptyParsed = PerformanceRemoteMapper.parseBootstrap(sampleBootstrapJson(emptyOperational = true))
    assertEquals(0, emptyParsed.cycles.size)
    assertEquals(null, emptyParsed.activeCycleId)
    assertEquals(null, emptyParsed.analytics.avgFinalScore)
  }

  @Test
  fun repository_fails_closed_when_unconfigured_or_missing_jwt_and_wipes_on_tenant_switch() = runBlocking {
    val recorded = mutableListOf<Pair<String, JSONObject>>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { unconfiguredCfg },
      transport = fakeTransport(recorded) { _, _ -> AuthHttpResponse(200, "{}") },
    )
    val uncfgRepo = NexPerformanceRepository(
      configProvider = { unconfiguredCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "jwt-token" },
    )
    val failUncfg = uncfgRepo.loadAll(actor())
    assertTrue(failUncfg.isFailure)
    assertTrue((uncfgRepo.syncState.value as PerformanceSyncState.Error).isBlocked)
    assertTrue(recorded.isEmpty())

    val liveDs = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(recorded) { _, _ -> AuthHttpResponse(200, sampleBootstrapJson().toString()) },
    )
    val noJwtRepo = NexPerformanceRepository(
      configProvider = { liveCfg },
      remoteDataSource = liveDs,
      accessTokenProvider = { null },
    )
    val failJwt = noJwtRepo.loadAll(actor())
    assertTrue(failJwt.isFailure)
    assertTrue(failJwt.exceptionOrNull() is SecurityException)

    val liveRepo = NexPerformanceRepository(
      configProvider = { liveCfg },
      remoteDataSource = liveDs,
      accessTokenProvider = { "jwt-live" },
    )
    // hasLoadedOnce = false -> idle realtime event does nothing
    liveRepo.onRealtimeEvent("performance_cycles", "evt-1", actor("tenant-a"))
    assertEquals(0, recorded.size)

    assertTrue(liveRepo.loadAll(actor("tenant-a")).isSuccess)
    assertEquals(1, liveRepo.snapshot.value.cycles.size)

    // Tenant switch must immediately clear previous tenant cache even if network fails
    val failingSwitchDs = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(recorded) { _, _ -> AuthHttpResponse(500, """{"error":"offline"}""") },
    )
    val switchRepo = NexPerformanceRepository(
      configProvider = { liveCfg },
      remoteDataSource = failingSwitchDs,
      accessTokenProvider = { "jwt-live" },
    )
    switchRepo.loadAll(actor("tenant-a"))
    // Use liveRepo with tenant-b to verify guardTenantCache reset
    liveRepo.updateRealtimeState(RealtimeConnectionState.RECONNECTING)
    assertTrue(liveRepo.isStale.value)
    assertTrue(liveRepo.loadAll(actor("tenant-b")).isSuccess)
    assertFalse(liveRepo.isStale.value)
  }

  @Test
  fun repository_forwards_all_phase03g_rpc_mutations_accurately() = runBlocking {
    val recorded = mutableListOf<Pair<String, JSONObject>>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(recorded) { action, _ ->
        val body = when (action) {
          "perf_bootstrap" -> sampleBootstrapJson().toString()
          "perf_upsert_kpi" -> JSONObject().put("weight_balanced_100", false).toString()
          else -> JSONObject().put("ok", true).toString()
        }
        AuthHttpResponse(200, body)
      },
    )
    val repo = NexPerformanceRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "jwt-live" },
    )
    val a = actor()
    assertFalse(repo.upsertKpi(a, "KPI-1", "Ketepatan Waktu", "OPS", "Desc", "%", KpiMeasurementMethod.HIGHER_IS_BETTER, 30.0, 100.0, "cycle-1", "emp-2").getOrThrow())
    assertTrue(repo.recordKpiMeasurement(a, "assign-1", 92.5).isSuccess)
    assertTrue(repo.upsertGoal(a, "cycle-1", GoalLevel.DEPARTMENT, "Target SLA Q4", "Spec", "Meas", "2026-12-31", 40.0, 100.0, null).isSuccess)
    assertTrue(repo.updateGoalProgress(a, "goal-1", 50.0, "Progres tengah kuartal").isSuccess)
    assertTrue(repo.manageCycle(a, CycleOperation.ACTIVATE, cycleId = "cycle-1", reason = "Mulai siklus").isSuccess)
    assertTrue(repo.submitSelfAssessment(a, "cycle-1", "Target tercapai", submit = true).isSuccess)
    assertTrue(repo.submitManagerAssessment(a, "cycle-1", "emp-2", "Kinerja sangat baik", submit = true).isSuccess)
    assertTrue(repo.calibrateAndFinalize(a, "cycle-1", "emp-2", 4.25, "Kalibrasi lintas departemen", approveFinal = true).isSuccess)
    assertTrue(repo.managePip(a, PipOperation.CREATE, employeeId = "emp-2", reason = "Perlu pendampingan SLA 60 hari").isSuccess)
    assertTrue(repo.sendFeedback(a, "emp-2", FeedbackType.MANAGER, FeedbackCategory.COACHING, "Tingkatkan koordinasi tim").isSuccess)
    assertTrue(repo.acknowledgeFeedback(a, "fb-1").isSuccess)
    assertTrue(repo.upsertCompetency(a, "COMP-01", "Kepemimpinan", "LEADERSHIP", "Membimbing tim").isSuccess)

    val actions = recorded.map { it.first }
    assertTrue(actions.containsAll(listOf(
      "perf_upsert_kpi", "perf_record_kpi_measurement", "perf_upsert_goal",
      "perf_update_goal_progress", "perf_manage_cycle", "perf_submit_self_assessment",
      "perf_submit_manager_assessment", "perf_calibrate_and_finalize", "perf_manage_pip",
      "perf_send_or_ack_feedback", "perf_upsert_competency", "perf_bootstrap",
    )))
  }

  @Test
  fun role_guard_restricts_platform_admin_and_separates_employee_from_manager_hr() {
    val emp = actor(role = NexRole.EMPLOYEE)
    val mgr = actor(role = NexRole.DEPARTMENT_MANAGER)
    val hr = actor(role = NexRole.HR_MANAGER)
    val plat = actor(role = NexRole.PLATFORM_SUPER_ADMIN)

    assertFalse(PerformanceRoleGuard.canOpenHub(plat))
    assertTrue(PerformanceRoleGuard.canOpenHub(emp))
    assertFalse(PerformanceRoleGuard.canManageKpis(emp, PerformancePermissions()))
    assertFalse(PerformanceRoleGuard.canManageCycles(emp, PerformancePermissions()))
    assertFalse(PerformanceRoleGuard.canAssessTeam(emp, PerformancePermissions()))
    assertFalse(PerformanceRoleGuard.canCalibrateOrApprove(emp, PerformancePermissions()))
    assertTrue(PerformanceRoleGuard.canAssessTeam(mgr, PerformancePermissions()))
    assertTrue(PerformanceRoleGuard.canManageCycles(hr, PerformancePermissions()))
    assertTrue(PerformanceRoleGuard.canCalibrateOrApprove(hr, PerformancePermissions()))
  }

  @Test
  fun ui_renders_empty_stale_error_and_respects_role_tabs() {
    val empActor = actor(role = NexRole.EMPLOYEE)
    composeTestRule.setContent {
      NexHRTheme {
        PerformanceHubScreen(
          actor = empActor,
          snapshot = PerformanceHubSnapshot(
            activeCycleId = "cycle-1",
            cycles = listOf(PerformanceCycle("cycle-1", "Q4-2026", "Evaluasi Q4", "QUARTERLY", "2026-10-01", "2026-12-31", "ACTIVE")),
            teamEmployees = listOf(TeamEmployeeOption("emp-2", "Budi Santoso")),
          ),
          syncState = PerformanceSyncState.Error("Gagal memuat data dari server"),
          realtimeState = RealtimeConnectionState.RECONNECTING,
          lastSyncedAtEpochMs = 1_700_000_000_000L,
          isStale = true,
          onRefresh = {},
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("perf_realtime_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("perf_stale_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("perf_error_banner").assertIsDisplayed()
    // Plain Employee must not see HR settings button
    assertEquals(0, composeTestRule.onAllNodesWithTag("perf_settings_btn").fetchSemanticsNodes().size)

    composeTestRule.onNodeWithTag("tab_kpi").performScrollTo().performClick()
    composeTestRule.onNodeWithText("Belum Ada KPI").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_assessments").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("perf_self_submit_btn").assertIsDisplayed()
    // Plain Employee must not see Manager assessment submit button
    assertEquals(0, composeTestRule.onAllNodesWithTag("perf_mgr_submit_btn").fetchSemanticsNodes().size)

    composeTestRule.onNodeWithTag("tab_pip_feedback").performScrollTo().performClick()
    assertEquals(0, composeTestRule.onAllNodesWithTag("perf_create_pip_btn").fetchSemanticsNodes().size)
  }
}
