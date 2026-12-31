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
import com.example.feature.scheduling.NexSchedulingRepository
import com.example.feature.scheduling.RotationType
import com.example.feature.scheduling.SchedulingBootstrapSnapshot
import com.example.feature.scheduling.SchedulingShiftPattern
import com.example.feature.scheduling.SchedulingSyncState
import com.example.feature.scheduling.ui.WorkforceSchedulingHubScreen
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
class NexPhase03CWorkforceSchedulingTest {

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
    .put("can_team", true)
    .put("can_manage", true)
    .put("shifts", JSONArray().put(
      JSONObject()
        .put("id", "shift-1")
        .put("tenant_id", tenantId)
        .put("code", "PAGI")
        .put("name", "Shift Pagi")
        .put("shift_pattern", "FIXED")
        .put("start_time", "08:00:00")
        .put("end_time", "17:00:00")
        .put("break_minutes", 60)
        .put("paid_break", false)
        .put("is_active", true)
        .put("is_archived", false),
    ))
    .put("schedules", JSONArray().put(
      JSONObject()
        .put("id", "sched-1")
        .put("tenant_id", tenantId)
        .put("code", "W01")
        .put("name", "Jadwal Minggu 1")
        .put("default_shift_id", "shift-1")
        .put("schedule_period", "WEEKLY")
        .put("status", "PUBLISHED")
        .put("revision_number", 2)
        .put("effective_from", "2026-12-28"),
    ))
    .put("assignments", JSONArray())
    .put("rotation_rules", JSONArray())
    .put("rotation_runs", JSONArray())
    .put("exchange_requests", JSONArray())
    .put("conflicts", JSONArray().put(
      JSONObject()
        .put("id", "conf-1")
        .put("conflict_type", "APPROVED_LEAVE_CONFLICT")
        .put("severity", "ERROR")
        .put("conflict_date", "2026-12-31")
        .put("description", "Bentrok cuti disetujui")
        .put("resolution_suggestion", "Ganti shift dengan pengganti"),
    ))
    .put("events", JSONArray())
    .put("planned_overtime", JSONArray())
    .put("employees", JSONArray().put(
      JSONObject().put("id", "emp-2").put("employee_code", "EMP-02").put("full_name", "Siti Rahma").put("is_active", true),
    ))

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
    val unconfRepo = NexSchedulingRepository(
      configProvider = { unconfiguredCfg },
      accessTokenProvider = { "jwt-ok" },
    )
    val r1 = unconfRepo.loadBootstrap(actor(), "2026-12-31", "2027-01-30")
    assertTrue(r1.isFailure)
    assertTrue(unconfRepo.syncState.value is SchedulingSyncState.Error)
    assertTrue(unconfRepo.snapshot.value.shifts.isEmpty())

    val noJwtRepo = NexSchedulingRepository(
      configProvider = { liveCfg },
      accessTokenProvider = { null },
    )
    val r2 = noJwtRepo.upsertShift(
      actor = actor(),
      code = "PAGI",
      name = "Shift Pagi",
      pattern = SchedulingShiftPattern.FIXED,
      startTime = "08:00",
      endTime = "17:00",
      breakMinutes = 60,
      paidBreak = false,
      effectiveDate = "2026-12-31",
    )
    assertTrue(r2.isFailure)
    assertTrue(noJwtRepo.syncState.value is SchedulingSyncState.Error)
  }

  @Test
  fun repository_loads_bootstrap_and_published_days_from_supabase() = runBlocking {
    val calls = mutableListOf<String>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(calls) { action, _ ->
        when (action) {
          "sched_bootstrap" -> AuthHttpResponse(200, fakeBootstrapJson().toString())
          "sched_resolve_published" -> AuthHttpResponse(
            200,
            JSONObject().put("days", JSONArray().put(
              JSONObject()
                .put("work_date", "2026-12-31")
                .put("shift_code", "PAGI")
                .put("shift_name", "Shift Pagi")
                .put("start_time", "08:00:00")
                .put("end_time", "17:00:00")
                .put("has_approved_leave", false)
                .put("planned_overtime_minutes", 120),
            )).toString(),
          )
          else -> AuthHttpResponse(400, """{"error":"unexpected"}""")
        }
      },
    )
    val repo = NexSchedulingRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
      clockEpochMs = { 1700000000000L },
    )

    val result = repo.loadBootstrap(actor(), "2026-12-31", "2027-01-30")
    assertTrue(result.isSuccess)
    assertEquals(listOf("sched_bootstrap", "sched_resolve_published"), calls)
    assertEquals(1, repo.snapshot.value.shifts.size)
    assertEquals(1, repo.snapshot.value.conflicts.size)
    assertEquals("APPROVED_LEAVE_CONFLICT", repo.snapshot.value.conflicts.first().conflictType)
    assertEquals(1, repo.publishedDays.value.size)
    assertEquals(120, repo.publishedDays.value.first().plannedOvertimeMinutes)
    assertFalse(repo.isStale.value)
    assertEquals(1700000000000L, repo.lastSyncedAtEpochMs.value)
  }

  @Test
  fun repository_handles_realtime_dedup_reconnect_resync_and_tenant_switch() = runBlocking {
    val calls = mutableListOf<String>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(calls) { action, body ->
        when (action) {
          "sched_bootstrap" -> AuthHttpResponse(200, fakeBootstrapJson(body.optString("tenant_id")).toString())
          "sched_resolve_published" -> AuthHttpResponse(200, """{"days":[]}""")
          else -> AuthHttpResponse(200, "{}")
        }
      },
    )
    val repo = NexSchedulingRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
    )

    assertTrue(repo.loadBootstrap(actor("tenant-a"), "2026-12-31", "2027-01-30").isSuccess)
    assertEquals(2, calls.size)

    // Disconnect marks cached data stale
    repo.updateRealtimeState(RealtimeConnectionState.RECONNECTING)
    assertTrue(repo.isStale.value)

    // Duplicate event key is deduplicated
    repo.onRealtimeEvent("work_schedules", "evt-1", actor("tenant-a"))
    assertEquals(4, calls.size)
    assertFalse(repo.isStale.value)
    repo.onRealtimeEvent("work_schedules", "evt-1", actor("tenant-a"))
    assertEquals(4, calls.size)

    // Reconnect resync ALWAYS triggers even with same key
    repo.onRealtimeEvent(SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE, "evt-1", actor("tenant-a"))
    assertEquals(6, calls.size)

    // Tenant switch clears prior tenant cache immediately
    val emptyDs = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(calls) { _, _ -> AuthHttpResponse(500, """{"error":"boom"}""") },
    )
    val switchRepo = NexSchedulingRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
    )
    assertTrue(switchRepo.loadBootstrap(actor("tenant-a"), "2026-12-31", "2027-01-30").isSuccess)
    assertEquals(1, switchRepo.snapshot.value.shifts.size)
    val field = NexSchedulingRepository::class.java.getDeclaredField("remoteDataSource")
    field.isAccessible = true
    field.set(switchRepo, emptyDs)
    assertTrue(switchRepo.loadBootstrap(actor("tenant-b"), "2026-12-31", "2027-01-30").isFailure)
    assertTrue(switchRepo.snapshot.value.shifts.isEmpty())
  }

  @Test
  fun repository_routes_all_phase03c_write_actions_to_edge_gateway() = runBlocking {
    val actions = mutableListOf<String>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(actions) { action, _ ->
        when (action) {
          "sched_upsert_shift" -> AuthHttpResponse(200, """{"shift":{"id":"s1","tenant_id":"t","code":"PAGI","name":"Pagi"}}""")
          "sched_manage_schedule" -> AuthHttpResponse(200, """{"schedule":{"id":"w1","tenant_id":"t","code":"W1","name":"W1","default_shift_id":"s1","status":"DRAFT"}}""")
          "sched_assign_shift" -> AuthHttpResponse(200, """{"assignment_ids":["a1"],"warnings":[]}""")
          "sched_detect_conflicts" -> AuthHttpResponse(200, """{"conflict_count":2}""")
          "sched_upsert_rotation_rule" -> AuthHttpResponse(200, """{"rule":{"id":"r1","tenant_id":"t","code":"R1","name":"R1"}}""")
          "sched_preview_rotation" -> AuthHttpResponse(200, """{"rotation_run":{"id":"rr1","tenant_id":"t","rotation_rule_id":"r1","status":"PREVIEW"}}""")
          "sched_decide_rotation" -> AuthHttpResponse(200, """{"rotation_run":{"id":"rr1","tenant_id":"t","rotation_rule_id":"r1","status":"APPLIED"}}""")
          "sched_submit_exchange" -> AuthHttpResponse(200, """{"exchange":{"id":"ex1","tenant_id":"t","requester_employee_id":"e1","target_employee_id":"e2","requester_shift_id":"s1","target_shift_id":"s2","status":"PENDING"}}""")
          "sched_decide_exchange" -> AuthHttpResponse(200, """{"exchange":{"id":"ex1","tenant_id":"t","requester_employee_id":"e1","target_employee_id":"e2","requester_shift_id":"s1","target_shift_id":"s2","status":"APPROVED"}}""")
          else -> AuthHttpResponse(404, "{}")
        }
      },
    )
    val repo = NexSchedulingRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
    )
    val a = actor()
    assertTrue(repo.upsertShift(a, null, "PAGI", "Pagi", SchedulingShiftPattern.FIXED, "08:00", "17:00", 60, false, effectiveDate = "2026-12-31").isSuccess)
    assertTrue(repo.manageSchedule(a, "UPSERT", code = "W1", name = "W1", defaultShiftId = "s1", effectiveFrom = "2026-12-31").isSuccess)
    assertTrue(repo.assignShift(a, "EMPLOYEE", listOf("e1"), "s1", effectiveFrom = "2026-12-31").isSuccess)
    assertEquals(2, repo.detectConflicts(a, "2026-12-31", "2027-01-07").getOrThrow())
    assertTrue(repo.upsertRotationRule(a, "R1", "R1", RotationType.WEEKLY, listOf("s1"), "2026-12-31").isSuccess)
    assertTrue(repo.previewRotation(a, "r1", listOf("e1"), "2026-12-31", "2027-01-07").isSuccess)
    assertTrue(repo.decideRotation(a, "rr1", "APPROVE_AND_APPLY").isSuccess)
    assertTrue(repo.submitExchange(a, "e2", "2026-12-31", "2027-01-01", "s1", "s2", "Keperluan keluarga").isSuccess)
    assertTrue(repo.decideExchange(a, "ex1", "APPROVE").isSuccess)
    assertEquals(9, actions.size)
  }

  @Test
  fun sql_migration_and_edge_gateway_enforce_all_phase03c_security_and_realtime_invariants() {
    val sql = resolveRepoFile("supabase/migrations/20261231_phase03c_workforce_scheduling_engine.sql").readText()
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.shift_rotation_rules"))
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.shift_rotation_runs"))
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.shift_exchange_requests"))
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.schedule_conflicts"))
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.schedule_approval_steps"))
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.schedule_events"))
    assertTrue(sql.contains("REPLICA IDENTITY FULL"))
    assertTrue(sql.contains("ALTER PUBLICATION supabase_realtime ADD TABLE"))
    assertTrue(sql.contains("sa.status = 'PUBLISHED'"))
    assertTrue(sql.contains("APPROVED_LEAVE_CONFLICT"))
    assertTrue(sql.contains("OVERTIME_CONFLICT"))
    assertTrue(sql.contains("Self-approval tidak diizinkan"))
    assertTrue(sql.contains("ORDER BY id FOR UPDATE"))
    assertTrue(sql.contains("fn_block_schedule_events_mutation"))
    assertTrue(sql.contains("FROM PUBLIC, anon"))
    assertTrue(sql.contains("search_path = pg_catalog, public, auth, extensions, pg_temp"))

    val edgeFn = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "sched_bootstrap", "sched_upsert_shift", "sched_manage_schedule",
      "sched_assign_shift", "sched_detect_conflicts", "sched_upsert_rotation_rule",
      "sched_preview_rotation", "sched_decide_rotation", "sched_submit_exchange",
      "sched_decide_exchange", "sched_resolve_published",
    ).forEach { action ->
      assertTrue("Missing gateway action: $action", edgeFn.contains("""case "$action""""))
    }
  }

  @Test
  fun compose_hub_displays_realtime_badge_stale_banner_and_role_tabs() {
    composeTestRule.setContent {
      NexHRTheme {
        WorkforceSchedulingHubScreen(
          actor = actor(role = NexRole.EMPLOYEE),
          todayIso = "2026-12-31",
          endIso = "2027-01-30",
          snapshot = SchedulingBootstrapSnapshot(),
          publishedDays = emptyList(),
          syncState = SchedulingSyncState.Error("BLOCKED_NOT_CONFIGURED: Supabase belum dikonfigurasi."),
          realtimeState = RealtimeConnectionState.RECONNECTING,
          lastSyncedAtEpochMs = 1700000000000L,
          isStale = true,
          onRefresh = {},
          onBack = {},
        )
      }
    }
    composeTestRule.onNodeWithTag("scheduling_realtime_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("scheduling_stale_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("scheduling_retry_btn").assertIsDisplayed()
    composeTestRule.onNodeWithTag("scheduling_error_banner").assertIsDisplayed()
    composeTestRule.onNodeWithText("Jadwal Saya").assertIsDisplayed()
    composeTestRule.onNodeWithText("Tukar Shift").assertIsDisplayed()
  }
}
