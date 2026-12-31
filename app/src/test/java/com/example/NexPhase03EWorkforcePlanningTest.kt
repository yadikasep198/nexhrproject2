package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.planning.ForecastStatus
import com.example.feature.planning.GapClassification
import com.example.feature.planning.NexWorkforcePlanningRepository
import com.example.feature.planning.PlanningSyncState
import com.example.feature.planning.WorkforceDemandRequirementInput
import com.example.feature.planning.WorkforcePlanStatus
import com.example.feature.planning.WorkforcePlanningBootstrapSnapshot
import com.example.feature.planning.WorkforcePlanningPolicy
import com.example.feature.planning.WorkforceScenarioType
import com.example.feature.planning.ui.WorkforcePlanningHubScreen
import java.io.File
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
class NexPhase03EWorkforcePlanningTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  private val liveCfg = SupabaseConfig("https://example.supabase.co", "anon-key-test")
  private val unconfiguredCfg = SupabaseConfig("", "")

  private fun actor(tenantId: String = "tenant-a", role: NexRole = NexRole.HR_MANAGER) =
    AttendanceActorContext(
      authUserId = "user-1",
      tenantId = tenantId,
      companyName = "PT Uji",
      role = role,
      fullName = "Budi Santoso",
      employeeId = "emp-1",
    )

  private fun resolveRepoFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing required file: $relativeFromApp")
  }

  private fun fakeBootstrapJson(tenantId: String = "tenant-a"): JSONObject = JSONObject()
    .put("synced_at", "2026-12-31T09:00:00Z")
    .put("can_manage", true)
    .put("can_approve", true)
    .put("can_publish", true)
    .put("policy", JSONObject()
      .put("critical_shortage_pct", -20.0)
      .put("shortage_pct", -5.0)
      .put("surplus_pct", 10.0)
      .put("critical_surplus_pct", 25.0)
      .put("default_hours_per_fte", 160.0),
    )
    .put("demand_plans", JSONArray().put(
      JSONObject()
        .put("id", "plan-1")
        .put("tenant_id", tenantId)
        .put("plan_code", "Q1-2027-OPS")
        .put("title", "Rencana Operasional Q1")
        .put("period_start", "2027-01-01")
        .put("period_end", "2027-03-31")
        .put("status", "DRAFT")
        .put("version", 1),
    ))
    .put("capacity_snapshots", JSONArray().put(
      JSONObject()
        .put("id", "cap-1")
        .put("period_start", "2027-01-01")
        .put("period_end", "2027-01-31")
        .put("total_headcount", 20)
        .put("available_headcount", 18)
        .put("assigned_headcount", 16)
        .put("on_approved_leave_headcount", 2)
        .put("holiday_days_count", 1)
        .put("working_days_count", 20)
        .put("available_hours", 2880.0)
        .put("fte_available", 18.0),
    ))
    .put("gap_analyses", JSONArray().put(
      JSONObject()
        .put("id", "gap-1")
        .put("plan_id", "plan-1")
        .put("capacity_snapshot_id", "cap-1")
        .put("period_start", "2027-01-01")
        .put("period_end", "2027-01-31")
        .put("required_headcount", 24)
        .put("available_headcount", 18)
        .put("headcount_gap", -6)
        .put("gap_pct", -25.0)
        .put("utilization_pct", 133.33)
        .put("classification", "CRITICAL_SHORTAGE")
        .put("risk_level", "CRITICAL")
        .put("recommended_action", "Redistribusi atau rekrutmen"),
    ))
    .put("optimization_runs", JSONArray())
    .put("recommendations", JSONArray().put(
      JSONObject()
        .put("id", "rec-1")
        .put("run_id", "run-1")
        .put("recommendation_type", "RECRUITMENT_NEEDED")
        .put("impact_headcount", 6)
        .put("score", 82.0)
        .put("rationale", "Kekurangan 6 orang.")
        .put("requires_approval", true),
    ))
    .put("scenarios", JSONArray())
    .put("forecasts", JSONArray().put(
      JSONObject()
        .put("id", "fc-1")
        .put("horizon_months", 3)
        .put("method", "INSUFFICIENT_HISTORY")
        .put("history_points_count", 2)
        .put("data_completeness_pct", 33.33)
        .put("status", "INSUFFICIENT_DATA")
        .put("predicted_headcount", JSONObject.NULL)
        .put("confidence_level", "NONE")
        .put("missing_data_note", "Histori belum mencukupi."),
    ))
    .put("approvals", JSONArray())
    .put("events", JSONArray())

  private fun fakeTransport(
    recorder: MutableList<String>,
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
      recorder.add(action)
      return responder(action, json)
    }
  }

  @Test
  fun repository_fails_closed_when_unconfigured_or_jwt_missing() = runBlocking {
    val unconf = NexWorkforcePlanningRepository(configProvider = { unconfiguredCfg }, accessTokenProvider = { "jwt" })
    assertTrue(unconf.loadBootstrap(actor()).isFailure)
    assertTrue(unconf.syncState.value is PlanningSyncState.Error)
    assertTrue(unconf.snapshot.value.demandPlans.isEmpty())

    val noJwt = NexWorkforcePlanningRepository(configProvider = { liveCfg }, accessTokenProvider = { null })
    assertTrue(noJwt.computeCapacityAndGap(actor(), "2027-01-01", "2027-01-31").isFailure)
    assertTrue(noJwt.syncState.value is PlanningSyncState.Error)
  }

  @Test
  fun repository_loads_bootstrap_and_preserves_insufficient_data_forecast() = runBlocking {
    val calls = mutableListOf<String>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(calls) { action, _ ->
        when (action) {
          "wfp_bootstrap" -> AuthHttpResponse(200, fakeBootstrapJson().toString())
          else -> AuthHttpResponse(400, "{}")
        }
      },
    )
    val repo = NexWorkforcePlanningRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
      clockEpochMs = { 1700000000000L },
    )
    assertTrue(repo.loadBootstrap(actor()).isSuccess)
    assertEquals(listOf("wfp_bootstrap"), calls)
    assertEquals(18, repo.snapshot.value.capacitySnapshots.first().availableHeadcount)
    assertEquals(2, repo.snapshot.value.capacitySnapshots.first().onApprovedLeaveHeadcount)
    assertEquals(GapClassification.CRITICAL_SHORTAGE, repo.snapshot.value.gapAnalyses.first().classification)
    assertTrue(repo.snapshot.value.recommendations.first().requiresApproval)
    assertEquals(ForecastStatus.INSUFFICIENT_DATA, repo.snapshot.value.forecasts.first().status)
    assertNull(repo.snapshot.value.forecasts.first().predictedHeadcount)
    assertFalse(repo.isStale.value)
  }

  @Test
  fun repository_skips_realtime_before_load_deduplicates_and_clears_on_tenant_switch() = runBlocking {
    val calls = mutableListOf<String>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(calls) { _, body ->
        AuthHttpResponse(200, fakeBootstrapJson(body.optString("tenant_id")).toString())
      },
    )
    val repo = NexWorkforcePlanningRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
    )

    // Before first load (e.g. plain Employee session), Realtime event MUST NOT fire fetch
    repo.onRealtimeEvent("workforce_demand_plans", "evt-0", actor("tenant-a"))
    assertEquals(0, calls.size)

    assertTrue(repo.loadBootstrap(actor("tenant-a")).isSuccess)
    assertEquals(1, calls.size)

    repo.updateRealtimeState(RealtimeConnectionState.RECONNECTING)
    assertTrue(repo.isStale.value)

    repo.onRealtimeEvent("workforce_demand_plans", "evt-1", actor("tenant-a"))
    assertEquals(2, calls.size)
    assertFalse(repo.isStale.value)
    repo.onRealtimeEvent("workforce_demand_plans", "evt-1", actor("tenant-a"))
    assertEquals(2, calls.size)

    repo.onRealtimeEvent(SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE, "evt-1", actor("tenant-a"))
    assertEquals(3, calls.size)

    // Tenant switch clears previous tenant snapshot immediately even when new call fails
    val failingDs = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(calls) { _, _ -> AuthHttpResponse(500, """{"error":"boom"}""") },
    )
    val field = NexWorkforcePlanningRepository::class.java.getDeclaredField("remoteDataSource")
    field.isAccessible = true
    field.set(repo, failingDs)
    assertTrue(repo.loadBootstrap(actor("tenant-b")).isFailure)
    assertTrue(repo.snapshot.value.demandPlans.isEmpty())
    assertTrue(repo.snapshot.value.gapAnalyses.isEmpty())
  }

  @Test
  fun repository_routes_all_phase03e_actions_to_edge_gateway() = runBlocking {
    val actions = mutableListOf<String>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(actions) { action, _ ->
        when (action) {
          "wfp_upsert_policy" -> AuthHttpResponse(200, """{"policy":{"critical_shortage_pct":-15}}""")
          "wfp_upsert_demand_plan" -> AuthHttpResponse(200, """{"plan":{"id":"p1","tenant_id":"t","plan_code":"Q1","title":"Q1","period_start":"2027-01-01","period_end":"2027-03-31","status":"DRAFT","version":1}}""")
          "wfp_transition_plan_status" -> AuthHttpResponse(200, """{"plan":{"id":"p1","tenant_id":"t","plan_code":"Q1","title":"Q1","period_start":"2027-01-01","period_end":"2027-03-31","status":"SUBMITTED","version":1}}""")
          "wfp_compute_capacity_gap" -> AuthHttpResponse(200, """{"capacity":{"id":"c1","period_start":"2027-01-01","period_end":"2027-01-31","available_headcount":10},"gap":{"id":"g1","capacity_snapshot_id":"c1","period_start":"2027-01-01","period_end":"2027-01-31","headcount_gap":-2,"classification":"WORKFORCE_SHORTAGE"}}""")
          "wfp_run_optimization" -> AuthHttpResponse(200, """{"run":{"id":"r1","auto_apply_blocked":true,"recommendation_count":1}}""")
          "wfp_upsert_scenario" -> AuthHttpResponse(200, """{"scenario":{"id":"s1","scenario_code":"SC1","name":"Ekspansi","is_scenario_only":true,"period_start":"2027-01-01","period_end":"2027-03-31","projected_gap":-4,"additional_hire_estimate":4}}""")
          "wfp_compute_forecast" -> AuthHttpResponse(200, """{"forecast":{"id":"f1","horizon_months":3,"status":"INSUFFICIENT_DATA","history_points_count":1}}""")
          else -> AuthHttpResponse(404, "{}")
        }
      },
    )
    val repo = NexWorkforcePlanningRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
    )
    val a = actor()
    assertTrue(repo.upsertPolicy(a, WorkforcePlanningPolicy(criticalShortagePct = -15.0)).isSuccess)
    assertTrue(
      repo.upsertDemandPlan(
        a, null, "Q1", "Q1", "", "Ops", "2027-01-01", "2027-03-31",
        listOf(WorkforceDemandRequirementInput("Operator", 12)),
      ).isSuccess,
    )
    assertTrue(repo.transitionPlanStatus(a, "p1", WorkforcePlanStatus.SUBMITTED).isSuccess)
    val (_, gap) = repo.computeCapacityAndGap(a, "2027-01-01", "2027-01-31", "p1").getOrThrow()
    assertEquals(GapClassification.WORKFORCE_SHORTAGE, gap.classification)
    val run = repo.runOptimization(a, "g1").getOrThrow()
    assertTrue(run.autoApplyBlocked)
    val sc = repo.upsertScenario(a, "SC1", "Ekspansi", WorkforceScenarioType.EXPANSION, "2027-01-01", "2027-03-31", null, 0, 1.2).getOrThrow()
    assertTrue(sc.isScenarioOnly)
    val fc = repo.computeForecast(a, 3).getOrThrow()
    assertEquals(ForecastStatus.INSUFFICIENT_DATA, fc.status)
    assertEquals(7, actions.size)
  }

  @Test
  fun sql_migration_and_edge_gateway_enforce_phase03e_invariants() {
    val sql = resolveRepoFile("supabase/migrations/20261231_phase03e_workforce_planning_engine.sql").readText()
    listOf(
      "workforce_planning_policies",
      "workforce_demand_plans",
      "workforce_demand_requirements",
      "workforce_capacity_snapshots",
      "workforce_gap_analyses",
      "workforce_optimization_runs",
      "workforce_optimization_recommendations",
      "workforce_planning_scenarios",
      "workforce_scenario_parameters",
      "workforce_forecasts",
      "workforce_plan_approvals",
      "workforce_plan_revisions",
      "workforce_planning_events",
    ).forEach { tbl ->
      assertTrue("Missing table $tbl", sql.contains("CREATE TABLE IF NOT EXISTS public.$tbl"))
    }
    assertTrue(sql.contains("COUNT(DISTINCT e.id)"))
    assertTrue(sql.contains("lr.status = 'APPROVED'"))
    assertTrue(sql.contains("auto_apply_blocked boolean NOT NULL DEFAULT true CHECK (auto_apply_blocked = true)"))
    assertTrue(sql.contains("requires_approval boolean NOT NULL DEFAULT true CHECK (requires_approval = true)"))
    assertTrue(sql.contains("is_scenario_only boolean NOT NULL DEFAULT true CHECK (is_scenario_only = true)"))
    assertTrue(sql.contains("INSUFFICIENT_DATA"))
    assertTrue(sql.contains("Self-approval tidak diizinkan"))
    assertTrue(sql.contains("FOR UPDATE"))
    assertTrue(sql.contains("public.working_day_policies"))
    assertTrue(sql.contains("REPLICA IDENTITY FULL"))
    assertTrue(sql.contains("ALTER PUBLICATION supabase_realtime ADD TABLE"))
    assertTrue(sql.contains("FROM PUBLIC, anon"))
    assertTrue(sql.contains("search_path = pg_catalog, public, auth, extensions, pg_temp"))
    assertTrue(sql.contains("fn_block_workforce_planning_events_mutation"))

    val edgeFn = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "wfp_bootstrap", "wfp_upsert_policy", "wfp_upsert_demand_plan",
      "wfp_transition_plan_status", "wfp_compute_capacity_gap",
      "wfp_run_optimization", "wfp_upsert_scenario", "wfp_compute_forecast",
    ).forEach { action ->
      assertTrue("Missing gateway action: $action", edgeFn.contains("""case "$action""""))
    }
  }

  @Test
  fun compose_hub_blocks_plain_employee_and_renders_hr_controls() {
    composeTestRule.setContent {
      NexHRTheme {
        WorkforcePlanningHubScreen(
          actor = actor(role = NexRole.EMPLOYEE),
          defaultStartIso = "2026-12-31",
          defaultEndIso = "2027-01-30",
          snapshot = WorkforcePlanningBootstrapSnapshot(),
          syncState = PlanningSyncState.Idle,
          realtimeState = RealtimeConnectionState.DISCONNECTED,
          lastSyncedAtEpochMs = null,
          isStale = false,
          onRefresh = {},
          onBack = {},
        )
      }
    }
    composeTestRule.onNodeWithText("Akses Dibatasi").assertIsDisplayed()
  }

  @Test
  fun compose_hub_displays_hr_realtime_badge_stale_banner_error_banner_and_tabs() {
    composeTestRule.setContent {
      NexHRTheme {
        WorkforcePlanningHubScreen(
          actor = actor(role = NexRole.HR_MANAGER),
          defaultStartIso = "2026-12-31",
          defaultEndIso = "2027-01-30",
          snapshot = WorkforcePlanningBootstrapSnapshot(),
          syncState = PlanningSyncState.Error("BLOCKED_NOT_CONFIGURED: Supabase belum dikonfigurasi."),
          realtimeState = RealtimeConnectionState.RECONNECTING,
          lastSyncedAtEpochMs = 1700000000000L,
          isStale = true,
          onRefresh = {},
          onBack = {},
        )
      }
    }
    composeTestRule.onNodeWithTag("planning_realtime_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("planning_stale_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("planning_retry_btn").assertIsDisplayed()
    composeTestRule.onNodeWithTag("planning_error_banner").assertIsDisplayed()
    composeTestRule.onNodeWithText("Kapasitas & Gap").assertIsDisplayed()
    composeTestRule.onNodeWithText("Kebutuhan").assertIsDisplayed()
    composeTestRule.onNodeWithText("Optimalisasi").assertIsDisplayed()
    composeTestRule.onNodeWithText("Skenario").assertIsDisplayed()
  }
}
