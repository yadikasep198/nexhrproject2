package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.analytics.AnalyticsBootstrapSnapshot
import com.example.feature.analytics.AnalyticsDashboardSnapshot
import com.example.feature.analytics.AnalyticsFilter
import com.example.feature.analytics.AnalyticsRemoteMapper
import com.example.feature.analytics.AnalyticsRoleGuard
import com.example.feature.analytics.AnalyticsSyncState
import com.example.feature.analytics.ExportFormat
import com.example.feature.analytics.NexAnalyticsRepository
import com.example.feature.analytics.ReportCategory
import com.example.feature.analytics.ReportExecutionResult
import com.example.feature.analytics.AnalyticsExportEngine
import com.example.feature.analytics.ui.AnalyticsHubScreen
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream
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
class NexPhase03FWorkforceAnalyticsTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  private val liveCfg = SupabaseConfig("https://example.supabase.co", "anon-key-test")
  private val unconfiguredCfg = SupabaseConfig("", "")

  private fun actor(tenantId: String = "tenant-a", role: NexRole = NexRole.HR_MANAGER) =
    AttendanceActorContext(
      authUserId = "user-1",
      tenantId = tenantId,
      companyName = "PT Maju Bersama",
      role = role,
      fullName = "Sari Wijaya",
      employeeId = "emp-1",
    )

  private fun resolveRepoFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing required file: $relativeFromApp")
  }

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

  private fun sampleDashboardJson(suppressedTurnover: Boolean = false): JSONObject = JSONObject()
    .put("period_start", "2026-12-01")
    .put("period_end", "2026-12-31")
    .put("timezone_id", "Asia/Jakarta")
    .put("scope_level", "COMPANY")
    .put("computed_at", "2026-12-31T09:00:00Z")
    .put("overview", JSONObject()
      .put("total_workforce", 42)
      .put("active_employees", 38)
      .put("inactive_employees", 4)
      .put("new_hires", 3)
      .put("resigned_employees", if (suppressedTurnover) JSONObject.NULL else 1)
      .put("terminated_employees", if (suppressedTurnover) JSONObject.NULL else 0)
      .put("turnover_rate_pct", if (suppressedTurnover) JSONObject.NULL else 2.63)
      .put("turnover_suppressed_for_privacy", suppressedTurnover)
      .put("workforce_growth_pct", 5.56)
      .put("opening_headcount", 36)
      .put("closing_headcount", 38)
      .put("available_workforce", 35)
      .put("utilization_pct", 91.4)
      .put("shortage_headcount", 2)
      .put("surplus_headcount", 0),
    )
    .put("distribution_by_department", JSONArray().put(JSONObject().put("label", "Operasional").put("count", 20)))
    .put("attendance", JSONObject()
      .put("total_workday_records", 600)
      .put("present_count", 550)
      .put("late_count", 25)
      .put("early_departure_count", 5)
      .put("absent_count", 15)
      .put("missed_check_in_count", 3)
      .put("missed_check_out_count", 4)
      .put("on_leave_days", 20)
      .put("holiday_days", 10)
      .put("rest_days", 120)
      .put("attendance_rate_pct", 91.67)
      .put("late_rate_pct", 4.55)
      .put("approved_overtime_hours", 48.5)
      .put("approved_overtime_requests", 12)
      .put("trends", JSONArray()
        .put(JSONObject().put("date_label", "2026-12-30").put("present_count", 35).put("late_count", 2).put("absent_count", 1).put("workday_records", 36))
        .put(JSONObject().put("date_label", "2026-12-31").put("present_count", 34).put("late_count", 1).put("absent_count", 1).put("workday_records", 35)),
      )
      .put("by_department", JSONArray().put(
        JSONObject().put("label", "Operasional").put("attended", 300).put("scheduled_workdays", 320).put("late_count", 10).put("absent_count", 5),
      )),
    )
    .put("leave", JSONObject()
      .put("total_requests", 18)
      .put("approved_count", 12)
      .put("pending_count", 4)
      .put("rejected_count", 1)
      .put("cancelled_count", 1)
      .put("approved_units", 16.0)
      .put("pending_units_not_consumed", 5.0)
      .put("ledger_total_credited", 400.0)
      .put("ledger_total_consumed", 120.0)
      .put("ledger_net_reserved", 5.0)
      .put("utilization_pct", 30.0)
      .put("medical_masked", true)
      .put("by_type", JSONArray().put(JSONObject().put("label", "Cuti Tahunan").put("approved_count", 10).put("approved_units", 14.0)))
      .put("by_department", JSONArray().put(JSONObject().put("label", "Operasional").put("approved_count", 7).put("approved_units", 9.0))),
    )
    .put("scheduling", JSONObject()
      .put("published_assignments", 180)
      .put("draft_assignments", 14)
      .put("pending_approval_assignments", 6)
      .put("cancelled_assignments", 3)
      .put("open_conflicts", 1)
      .put("blocking_conflicts", 0)
      .put("holiday_count_in_period", 2)
      .put("planned_vs_actual_ratio_pct", 94.4)
      .put("shift_distribution", JSONArray().put(JSONObject().put("label", "Shift Pagi").put("count", 110))),
    )
    .put("planning", JSONObject()
      .put("required_headcount", 40)
      .put("available_headcount", 38)
      .put("assigned_headcount", 36)
      .put("actual_active_headcount", 38)
      .put("headcount_gap", -2)
      .put("shortage_count", 2)
      .put("surplus_count", 0)
      .put("avg_utilization_pct", 95.0)
      .put("active_scenarios_count", 1)
      .put("latest_forecast", JSONObject()
        .put("status", "INSUFFICIENT_DATA")
        .put("method", "INSUFFICIENT_HISTORY")
        .put("horizon_months", 3)
        .put("predicted_headcount", JSONObject.NULL)
        .put("data_completeness_pct", 33.3)
        .put("confidence_level", "NONE")
        .put("missing_data_note", "Histori belum mencukupi untuk proyeksi akurat.")
        .put("created_at", "2026-12-31T08:00:00Z"),
      )
      .put("gap_by_department", JSONArray().put(
        JSONObject().put("label", "Operasional").put("required_headcount", 22).put("available_headcount", 20).put("headcount_gap", -2).put("utilization_pct", 110.0).put("classification", "WORKFORCE_SHORTAGE"),
      )),
    )
    .put("movements", JSONObject()
      .put("new_hires", 3)
      .put("resignations", if (suppressedTurnover) JSONObject.NULL else 1)
      .put("terminations", if (suppressedTurnover) JSONObject.NULL else 0)
      .put("promotions", 2)
      .put("demotions", 0)
      .put("department_transfers", 1)
      .put("branch_transfers", 0)
      .put("position_changes", 2)
      .put("status_changes", 1)
      .put("privacy_suppressed", suppressedTurnover),
    )
    .put("retention", JSONObject()
      .put("turnover_rate_pct", if (suppressedTurnover) JSONObject.NULL else 2.63)
      .put("retention_rate_pct", if (suppressedTurnover) JSONObject.NULL else 97.37)
      .put("new_hire_retention_rate_pct", 100.0)
      .put("new_hire_retention_window_days", 90)
      .put("numerator_separations", if (suppressedTurnover) JSONObject.NULL else 1)
      .put("voluntary_separations", if (suppressedTurnover) JSONObject.NULL else 1)
      .put("involuntary_separations", if (suppressedTurnover) JSONObject.NULL else 0)
      .put("denominator_avg_headcount", 37.0)
      .put("opening_headcount", 36)
      .put("closing_headcount", 38)
      .put("privacy_suppressed", suppressedTurnover)
      .put("small_group_min_size", 5)
      .put("formula_note", "Turnover = (Separations / Avg Headcount) x 100%")
      .put("tenure_distribution", JSONArray().put(JSONObject().put("band", "1-3 tahun").put("count", 18))),
    )
    .put("insights", JSONArray().put(
      JSONObject()
        .put("id", "ins-1")
        .put("insight_code", "ATT_LOW")
        .put("source_module", "ATTENDANCE")
        .put("severity", "WARNING")
        .put("title", "Kehadiran di Bawah Target")
        .put("explanation", "Kehadiran aktual periode ini sedikit di bawah target 92%.")
        .put("metric_key", "attendance_rate_pct")
        .put("metric_value", 91.67)
        .put("threshold_value", 92.0)
        .put("unit", "%")
        .put("period_start", "2026-12-01")
        .put("period_end", "2026-12-31")
        .put("data_source", "attendance_daily_summaries")
        .put("status", "ACTIVE"),
    ))
    .put("filters_meta", JSONObject().put("branches", JSONArray()).put("departments", JSONArray()))
    .put("formulas", JSONArray().put(
      JSONObject().put("metric", "Attendance Rate").put("formula", "Present / Workdays * 100").put("source", "attendance_daily_summaries"),
    ))
    .put("permissions", JSONObject()
      .put("can_view_company", true)
      .put("can_view_sensitive", true)
      .put("can_view_medical", false)
      .put("can_build_report", true)
      .put("can_export_report", true)
      .put("can_manage_policy", true),
    )

  private fun sampleBootstrapJson(): JSONObject = JSONObject()
    .put("preferences", JSONObject().put("default_timezone_id", "Asia/Jakarta").put("small_group_min_size", 5))
    .put("report_definitions", JSONArray())
    .put("report_runs", JSONArray().put(
      JSONObject().put("id", "run-1").put("category", "WORKFORCE").put("row_count", 12).put("duration_ms", 24).put("status", "COMPLETED").put("executed_at", "2026-12-31T08:50:00Z"),
    ))
    .put("exports", JSONArray().put(
      JSONObject().put("id", "exp-1").put("category", "WORKFORCE").put("export_format", "CSV").put("file_name", "nexhr_workforce.csv").put("row_count", 12).put("file_size_bytes", 1024).put("sha256_checksum", "abcdef0123456789").put("status", "GENERATED").put("exported_at", "2026-12-31T08:55:00Z"),
    ))
    .put("insights", JSONArray())

  @Test
  fun migration_59_enforces_rls_zero_anon_immutable_events_and_privacy_masking() {
    val sql = resolveRepoFile("supabase/migrations/20261231_phase03f_workforce_analytics_engine.sql").readText()
    listOf(
      "workforce_analytics_preferences",
      "workforce_analytics_snapshots",
      "workforce_report_definitions",
      "workforce_report_runs",
      "workforce_report_exports",
      "workforce_insights",
      "workforce_analytics_events",
    ).forEach { table ->
      assertTrue("Missing table $table", sql.contains("CREATE TABLE IF NOT EXISTS public.$table"))
      assertTrue("Table $table missing from RLS loop", sql.contains("'$table'"))
    }
    assertTrue(sql.contains("ENABLE ROW LEVEL SECURITY"))
    assertTrue(sql.contains("WITH CHECK (false)"))
    assertFalse("Must never grant policies to anon", sql.contains("TO anon"))
    assertTrue(sql.contains("trg_block_workforce_analytics_events_mutation"))
    assertTrue(sql.contains("fn_wfa_is_medical_leave"))
    assertTrue(sql.contains("REVOKE EXECUTE ON FUNCTION"))
    assertTrue(sql.contains("SET search_path = pg_catalog, public, auth"))
    val runReportBody = sql
      .substringAfter("CREATE OR REPLACE FUNCTION public.rpc_run_custom_report_v1")
      .substringBefore("CREATE OR REPLACE FUNCTION public.rpc_record_report_export_v1")
    assertFalse("Custom report RPC must NEVER execute dynamic SQL", runReportBody.contains("EXECUTE "))
  }

  @Test
  fun edge_gateway_contains_unique_wfa_actions_without_duplicates() {
    val gateway = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "case \"wfa_dashboard\"",
      "case \"wfa_bootstrap\"",
      "case \"wfa_upsert_preferences\"",
      "case \"wfa_evaluate_insights\"",
      "case \"wfa_upsert_report_def\"",
      "case \"wfa_run_report\"",
      "case \"wfa_record_export\"",
    ).forEach { k ->
      val count = Regex(Regex.escape(k)).findAll(gateway).count()
      assertEquals("Expected single case for $k", 1, count)
    }
  }

  @Test
  fun mapper_preserves_privacy_suppression_and_separates_forecast_estimate() {
    val parsed = AnalyticsRemoteMapper.parseDashboard(sampleDashboardJson(suppressedTurnover = true))
    assertTrue(parsed.overview.turnoverSuppressedForPrivacy)
    assertNull(parsed.overview.turnoverRatePct)
    assertNull(parsed.retention.turnoverRatePct)
    assertTrue(parsed.retention.privacySuppressed)
    assertEquals("INSUFFICIENT_DATA", parsed.planning.latestForecast?.status)
    assertNull(parsed.planning.latestForecast?.predictedHeadcount)
  }

  @Test
  fun export_engine_generates_real_csv_xlsx_zip_and_pdf_with_sha256() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    val result = ReportExecutionResult(
      runId = "run-1",
      category = ReportCategory.WORKFORCE,
      columns = listOf("employee_code", "full_name", "department"),
      rows = listOf(
        mapOf("employee_code" to "EMP-01", "full_name" to "=CMD|test", "department" to "Operasional, Shift 1"),
      ),
      rowCount = 1,
      durationMs = 15,
      periodStart = "2026-12-01",
      periodEnd = "2026-12-31",
      medicalMasked = true,
      executedAt = "2026-12-31T09:00:00Z",
    )

    val csvArt = AnalyticsExportEngine.writeExportToAppCache(ctx, result, ExportFormat.CSV, "PT Maju").getOrThrow()
    val csvText = File(csvArt.filePath).readText(Charsets.UTF_8)
    assertTrue("CSV must neutralize formula injection", csvText.contains("'=CMD|test"))
    assertEquals(AnalyticsExportEngine.sha256(File(csvArt.filePath).readBytes()), csvArt.sha256Hex)

    val xlsxArt = AnalyticsExportEngine.writeExportToAppCache(ctx, result, ExportFormat.XLSX, "PT Maju").getOrThrow()
    val entries = mutableSetOf<String>()
    ZipInputStream(ByteArrayInputStream(File(xlsxArt.filePath).readBytes())).use { zip ->
      while (true) {
        val e = zip.nextEntry ?: break
        entries.add(e.name)
      }
    }
    assertTrue(entries.contains("[Content_Types].xml"))
    assertTrue(entries.contains("xl/workbook.xml"))
    assertTrue(entries.contains("xl/worksheets/sheet1.xml"))

    val pdfArt = AnalyticsExportEngine.writeExportToAppCache(ctx, result, ExportFormat.PDF, "PT Maju").getOrThrow()
    val pdfBytes = File(pdfArt.filePath).readBytes()
    assertTrue(pdfBytes.size > 100)
    assertEquals("%PDF", String(pdfBytes.take(4).toByteArray(), Charsets.US_ASCII))
  }

  @Test
  fun repository_fails_closed_when_unconfigured_and_clears_cache_on_tenant_switch() = runBlocking {
    val unconfRepo = NexAnalyticsRepository(
      configProvider = { unconfiguredCfg },
      accessTokenProvider = { "jwt" },
    )
    val failRes = unconfRepo.loadAll(actor("tenant-a"))
    assertTrue(failRes.isFailure)
    assertFalse(unconfRepo.dashboard.value.hasLoaded)
    assertTrue(unconfRepo.syncState.value is AnalyticsSyncState.Error)

    val calls = mutableListOf<String>()
    val transport = fakeTransport(calls) { action, _ ->
      when (action) {
        "wfa_dashboard" -> AuthHttpResponse(200, sampleDashboardJson().toString())
        "wfa_bootstrap" -> AuthHttpResponse(200, sampleBootstrapJson().toString())
        else -> AuthHttpResponse(400, """{"error":"unexpected $action"}""")
      }
    }
    val ds = SupabaseAttendanceCoreDataSource({ liveCfg }, transport)
    val repo = NexAnalyticsRepository(configProvider = { liveCfg }, remoteDataSource = ds, accessTokenProvider = { "jwt" })

    // Pre-load should block Realtime traffic (hasLoadedOnce = false)
    repo.onRealtimeEvent(SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE, "k1", actor("tenant-a"))
    assertEquals(0, calls.size)

    val ok = repo.loadAll(actor("tenant-a"))
    assertTrue(ok.isSuccess)
    assertEquals(38, repo.dashboard.value.overview.activeEmployees)
    assertEquals(listOf("wfa_dashboard", "wfa_bootstrap"), calls)

    // Tenant switch clears previous cached dashboard immediately before reload succeeds
    var failNext = false
    val switchTransport = fakeTransport(calls) { action, _ ->
      if (failNext) AuthHttpResponse(403, """{"error":"forbidden"}""")
      else when (action) {
        "wfa_dashboard" -> AuthHttpResponse(200, sampleDashboardJson().toString())
        "wfa_bootstrap" -> AuthHttpResponse(200, sampleBootstrapJson().toString())
        else -> AuthHttpResponse(400, "{}")
      }
    }
    val dsSwitch = SupabaseAttendanceCoreDataSource({ liveCfg }, switchTransport)
    val repoSwitch = NexAnalyticsRepository(configProvider = { liveCfg }, remoteDataSource = dsSwitch, accessTokenProvider = { "jwt" })
    assertTrue(repoSwitch.loadAll(actor("tenant-a")).isSuccess)
    assertTrue(repoSwitch.dashboard.value.hasLoaded)

    failNext = true
    assertTrue(repoSwitch.loadAll(actor("tenant-b")).isFailure)
    assertFalse("Cached dashboard from tenant-a must be cleared immediately on tenant-b switch", repoSwitch.dashboard.value.hasLoaded)
    assertNull(repoSwitch.lastSyncedAtEpochMs.value)
  }

  @Test
  fun compose_analytics_hub_gates_employee_and_renders_error_or_live_data() {
    var mode by mutableStateOf("employee")
    val dash = AnalyticsRemoteMapper.parseDashboard(sampleDashboardJson())
    val boot = AnalyticsRemoteMapper.parseBootstrap(sampleBootstrapJson())

    composeTestRule.setContent {
      NexHRTheme {
        when (mode) {
          "employee" -> AnalyticsHubScreen(
            actor = actor(role = NexRole.EMPLOYEE),
            defaultStartIso = "2026-12-01",
            defaultEndIso = "2026-12-31",
            dashboard = AnalyticsDashboardSnapshot(),
            bootstrap = AnalyticsBootstrapSnapshot(),
            activeFilter = AnalyticsFilter(),
            reportResult = null,
            lastExport = null,
            syncState = AnalyticsSyncState.Idle,
            realtimeState = RealtimeConnectionState.DISCONNECTED,
            lastSyncedAtEpochMs = null,
            isStale = false,
            onRefresh = {},
            onBack = {},
          )
          "error" -> AnalyticsHubScreen(
            actor = actor(role = NexRole.HR_MANAGER),
            defaultStartIso = "2026-12-01",
            defaultEndIso = "2026-12-31",
            dashboard = AnalyticsDashboardSnapshot(),
            bootstrap = AnalyticsBootstrapSnapshot(),
            activeFilter = AnalyticsFilter(),
            reportResult = null,
            lastExport = null,
            syncState = AnalyticsSyncState.Error("Koneksi Supabase gagal"),
            realtimeState = RealtimeConnectionState.ERROR,
            lastSyncedAtEpochMs = null,
            isStale = true,
            onRefresh = {},
            onBack = {},
          )
          else -> AnalyticsHubScreen(
            actor = actor(role = NexRole.SUPERVISOR),
            defaultStartIso = "2026-12-01",
            defaultEndIso = "2026-12-31",
            dashboard = dash.copy(permissions = dash.permissions.copy(canViewSensitive = false)),
            bootstrap = boot,
            activeFilter = AnalyticsFilter(),
            reportResult = null,
            lastExport = null,
            syncState = AnalyticsSyncState.Success(),
            realtimeState = RealtimeConnectionState.CONNECTED,
            lastSyncedAtEpochMs = 1798700000000L,
            isStale = false,
            onRefresh = {},
            onBack = {},
          )
        }
      }
    }

    composeTestRule.onNodeWithText("Akses Dibatasi").assertIsDisplayed()

    composeTestRule.runOnUiThread { mode = "error" }
    composeTestRule.onNodeWithTag("wfa_error_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("wfa_stale_banner").assertIsDisplayed()

    composeTestRule.runOnUiThread { mode = "live" }
    composeTestRule.onNodeWithTag("wfa_overview_headcount_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_builder").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("wfa_tab_builder").assertIsDisplayed()
    composeTestRule.onNodeWithTag("wfa_cat_WORKFORCE").assertIsDisplayed()
    // Supervisor without canViewSensitive must not see sensitive report categories
    val supAllowed = AnalyticsRoleGuard.allowedCategories(actor(role = NexRole.SUPERVISOR), canViewSensitive = false)
    assertFalse(ReportCategory.MOVEMENTS in supAllowed)
    assertFalse(ReportCategory.RETENTION in supAllowed)
  }
}
