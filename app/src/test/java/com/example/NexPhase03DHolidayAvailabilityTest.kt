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
import com.example.feature.calendar.AvailabilityStatus
import com.example.feature.calendar.CalendarBootstrapSnapshot
import com.example.feature.calendar.CalendarSyncState
import com.example.feature.calendar.ConflictLevel
import com.example.feature.calendar.HolidayBatchImportInput
import com.example.feature.calendar.HolidayCategory
import com.example.feature.calendar.HolidayScopeType
import com.example.feature.calendar.HolidayValidationStatus
import com.example.feature.calendar.NexCalendarRepository
import com.example.feature.calendar.WorkweekType
import com.example.feature.calendar.ui.HolidayAvailabilityHubScreen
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
class NexPhase03DHolidayAvailabilityTest {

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
    .put("can_team", true)
    .put("holidays", JSONArray().put(
      JSONObject()
        .put("id", "hol-1")
        .put("tenant_id", tenantId)
        .put("holiday_date", "2027-01-01")
        .put("calendar_year", 2027)
        .put("name", "Libur Tahun Baru")
        .put("is_national", true)
        .put("holiday_category", "NATIONAL")
        .put("scope_type", "NATIONAL")
        .put("source_reference", "SKB 3 Menteri (Uji)")
        .put("validation_status", "PUBLISHED")
        .put("version", 1),
    ))
    .put("working_day_policies", JSONArray().put(
      JSONObject()
        .put("id", "wdp-1")
        .put("tenant_id", tenantId)
        .put("code", "HO-5HARI")
        .put("name", "Head Office 5 Hari Kerja")
        .put("workweek_type", "FIVE_DAY")
        .put("working_days", JSONArray(listOf(1, 2, 3, 4, 5)))
        .put("weekly_rest_days", JSONArray(listOf(6, 7)))
        .put("timezone_id", "Asia/Jakarta")
        .put("effective_from", "2026-01-01")
        .put("version", 1),
    ))
    .put("publications", JSONArray().put(
      JSONObject()
        .put("id", "pub-1")
        .put("tenant_id", tenantId)
        .put("calendar_year", 2027)
        .put("scope_type", "COMPANY")
        .put("version", 1)
        .put("status", "PUBLISHED")
        .put("holiday_count", 1),
    ))
    .put("availability_overrides", JSONArray())
    .put("events", JSONArray())
    .put("branches", JSONArray())
    .put("personal_availability", JSONArray().put(
      JSONObject()
        .put("date", "2027-01-01")
        .put("status", "PUBLIC_HOLIDAY")
        .put("label", "Libur Tahun Baru"),
    ).put(
      JSONObject()
        .put("date", "2027-01-02")
        .put("status", "ON_LEAVE")
        .put("label", "Cuti Disetujui"),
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
    val unconfRepo = NexCalendarRepository(
      configProvider = { unconfiguredCfg },
      accessTokenProvider = { "jwt-ok" },
    )
    val r1 = unconfRepo.loadBootstrap(actor(), 2027, "2026-12-31", "2027-01-30")
    assertTrue(r1.isFailure)
    assertTrue(unconfRepo.syncState.value is CalendarSyncState.Error)
    assertTrue(unconfRepo.snapshot.value.holidays.isEmpty())

    val noJwtRepo = NexCalendarRepository(
      configProvider = { liveCfg },
      accessTokenProvider = { null },
    )
    val r2 = noJwtRepo.upsertHoliday(
      actor = actor(),
      holidayDate = "2027-01-01",
      name = "Test",
      category = HolidayCategory.COMPANY,
      scopeType = HolidayScopeType.COMPANY,
    )
    assertTrue(r2.isFailure)
    assertTrue(noJwtRepo.syncState.value is CalendarSyncState.Error)
  }

  @Test
  fun repository_loads_bootstrap_and_availability_from_supabase() = runBlocking {
    val calls = mutableListOf<String>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(calls) { action, _ ->
        when (action) {
          "cal_bootstrap" -> AuthHttpResponse(200, fakeBootstrapJson().toString())
          else -> AuthHttpResponse(400, """{"error":"unexpected"}""")
        }
      },
    )
    val repo = NexCalendarRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
      clockEpochMs = { 1700000000000L },
    )

    val res = repo.loadBootstrap(actor(), 2027, "2026-12-31", "2027-01-30")
    assertTrue(res.isSuccess)
    assertEquals(listOf("cal_bootstrap"), calls)
    assertEquals(1, repo.snapshot.value.holidays.size)
    assertEquals(1, repo.snapshot.value.workingDayPolicies.size)
    assertEquals(1, repo.snapshot.value.publications.size)
    assertEquals(2, repo.employeeAvailability.value.size)
    assertEquals(AvailabilityStatus.PUBLIC_HOLIDAY, repo.employeeAvailability.value.first().status)
    assertEquals(AvailabilityStatus.ON_LEAVE, repo.employeeAvailability.value.last().status)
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
          "cal_bootstrap" -> AuthHttpResponse(200, fakeBootstrapJson(body.optString("tenant_id")).toString())
          else -> AuthHttpResponse(200, "{}")
        }
      },
    )
    val repo = NexCalendarRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
    )

    assertTrue(repo.loadBootstrap(actor("tenant-a"), 2027, "2026-12-31", "2027-01-30").isSuccess)
    assertEquals(1, calls.size)

    repo.updateRealtimeState(RealtimeConnectionState.RECONNECTING)
    assertTrue(repo.isStale.value)

    repo.onRealtimeEvent("holiday_calendars", "evt-1", actor("tenant-a"))
    assertEquals(2, calls.size)
    assertFalse(repo.isStale.value)

    // Duplicate event key is skipped
    repo.onRealtimeEvent("holiday_calendars", "evt-1", actor("tenant-a"))
    assertEquals(2, calls.size)

    // Reconnect resync ALWAYS refreshes even with same event key
    repo.onRealtimeEvent(SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE, "evt-1", actor("tenant-a"))
    assertEquals(3, calls.size)

    // Tenant switch clears cached data immediately even if next call fails
    val failingDs = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(calls) { _, _ -> AuthHttpResponse(500, """{"error":"boom"}""") },
    )
    val switchRepo = NexCalendarRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
    )
    assertTrue(switchRepo.loadBootstrap(actor("tenant-a"), 2027, "2026-12-31", "2027-01-30").isSuccess)
    assertEquals(1, switchRepo.snapshot.value.holidays.size)
    val field = NexCalendarRepository::class.java.getDeclaredField("remoteDataSource")
    field.isAccessible = true
    field.set(switchRepo, failingDs)
    assertTrue(switchRepo.loadBootstrap(actor("tenant-b"), 2027, "2026-12-31", "2027-01-30").isFailure)
    assertTrue(switchRepo.snapshot.value.holidays.isEmpty())
    assertTrue(switchRepo.employeeAvailability.value.isEmpty())
  }

  @Test
  fun repository_routes_all_phase03d_actions_to_edge_gateway() = runBlocking {
    val actions = mutableListOf<String>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(actions) { action, _ ->
        when (action) {
          "cal_upsert_holiday" -> AuthHttpResponse(200, """{"holiday":{"id":"h1","holiday_date":"2027-01-01","calendar_year":2027,"name":"H1","validation_status":"VERIFIED"}}""")
          "cal_import_holidays" -> AuthHttpResponse(200, """{"imported":2,"skipped":0}""")
          "cal_upsert_workday_policy" -> AuthHttpResponse(200, """{"policy":{"id":"w1","tenant_id":"t","code":"HO-5","name":"5 Hari","version":1}}""")
          "cal_upsert_override" -> AuthHttpResponse(200, """{"override":{"id":"o1","employee_id":"e1","start_date":"2027-01-05","end_date":"2027-01-06","availability_status":"TEMPORARY_UNAVAILABILITY","public_label":"Tidak Tersedia Sementara"}}""")
          "cal_publish" -> AuthHttpResponse(200, """{"publication":{"id":"p1","tenant_id":"t","calendar_year":2027,"version":1,"status":"PUBLISHED","holiday_count":2}}""")
          "cal_compute_availability" -> AuthHttpResponse(200, """{"days":[{"date":"2027-01-05","status":"UNAVAILABLE","label":"Tidak Tersedia Sementara"}]}""")
          "cal_validate_assignment" -> AuthHttpResponse(200, """{"employee_id":"e1","target_date":"2027-01-05","can_assign":false,"issues":[{"level":"HARD_CONFLICT","code":"APPROVED_LEAVE","message":"Bentrok cuti."}]}""")
          else -> AuthHttpResponse(404, "{}")
        }
      },
    )
    val repo = NexCalendarRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "valid-jwt" },
    )
    val a = actor()
    assertTrue(
      repo.upsertHoliday(
        actor = a, holidayDate = "2027-01-01", name = "H1",
        category = HolidayCategory.COMPANY, scopeType = HolidayScopeType.COMPANY,
        sourceReference = "SK-01", validationStatus = HolidayValidationStatus.VERIFIED,
      ).isSuccess,
    )
    val imp = repo.importHolidaysBatch(
      actor = a,
      items = listOf(HolidayBatchImportInput("2027-01-01", "A"), HolidayBatchImportInput("2027-05-01", "B")),
      sourceReference = "SKB-2027",
    ).getOrThrow()
    assertEquals(2, imp.imported)
    assertTrue(
      repo.upsertWorkingDayPolicy(
        actor = a, code = "HO-5", name = "5 Hari", workweekType = WorkweekType.FIVE_DAY,
        workingDays = listOf(1, 2, 3, 4, 5), weeklyRestDays = listOf(6, 7), effectiveFrom = "2027-01-01",
      ).isSuccess,
    )
    assertTrue(
      repo.upsertAvailabilityOverride(
        actor = a, employeeId = "e1", startDate = "2027-01-05", endDate = "2027-01-06",
        status = AvailabilityStatus.TEMPORARY_UNAVAILABILITY, publicLabel = "Tidak Tersedia Sementara",
        internalReason = "Rahasia HR", isSensitive = true,
      ).isSuccess,
    )
    assertTrue(repo.publishCalendar(a, 2027, note = "Rilis resmi").isSuccess)
    assertEquals(1, repo.computeEmployeeAvailability(a, "2027-01-05", "2027-01-05", "e1").getOrThrow().size)
    val valRes = repo.validateAssignment(a, "e1", "2027-01-05").getOrThrow()
    assertFalse(valRes.canAssign)
    assertEquals(ConflictLevel.HARD_CONFLICT, valRes.issues.first().level)
    assertEquals(7, actions.size)
  }

  @Test
  fun sql_migration_and_edge_gateway_enforce_phase03d_security_privacy_and_realtime_invariants() {
    val sql = resolveRepoFile("supabase/migrations/20261231_phase03d_holiday_availability_engine.sql").readText()
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.working_day_policies"))
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.employee_availability_overrides"))
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.calendar_publications"))
    assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.calendar_events"))
    assertTrue(sql.contains("fn_block_calendar_events_mutation"))
    assertTrue(sql.contains("calendar.medical.view"))
    assertTrue(sql.contains("SICK_LEAVE"))
    assertTrue(sql.contains("ON_LEAVE"))
    assertTrue(sql.contains("Never place internal_reason in realtime calendar_events payload"))
    assertTrue(sql.contains("HARD_CONFLICT"))
    assertTrue(sql.contains("SOFT_WARNING"))
    assertTrue(sql.contains("REPLICA IDENTITY FULL"))
    assertTrue(sql.contains("ALTER PUBLICATION supabase_realtime ADD TABLE"))
    assertTrue(sql.contains("FROM PUBLIC, anon"))
    assertTrue(sql.contains("search_path = pg_catalog, public, auth, extensions, pg_temp"))
    // Zero top-level hardcoded holiday seed rows: only rpc_upsert_holiday_v2 & rpc_import_holidays_batch_v2 insert
    val insertCount = Regex("""INSERT INTO public\.holiday_calendars\s*\(""").findAll(sql).count()
    assertEquals("Expected exactly 2 RPC inserts into holiday_calendars (no seed rows)", 2, insertCount)

    val edgeFn = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "cal_bootstrap", "cal_upsert_holiday", "cal_import_holidays",
      "cal_upsert_workday_policy", "cal_upsert_override", "cal_publish",
      "cal_compute_availability", "cal_validate_assignment",
    ).forEach { action ->
      assertTrue("Missing gateway action: $action", edgeFn.contains("""case "$action""""))
    }
  }

  @Test
  fun compose_hub_displays_realtime_badge_stale_banner_error_banner_and_tabs() {
    composeTestRule.setContent {
      NexHRTheme {
        HolidayAvailabilityHubScreen(
          actor = actor(role = NexRole.EMPLOYEE),
          year = 2027,
          todayIso = "2026-12-31",
          snapshot = CalendarBootstrapSnapshot(),
          availabilityDays = emptyList(),
          syncState = CalendarSyncState.Error("BLOCKED_NOT_CONFIGURED: Supabase belum dikonfigurasi."),
          realtimeState = RealtimeConnectionState.RECONNECTING,
          lastSyncedAtEpochMs = 1700000000000L,
          isStale = true,
          onRefresh = {},
          onBack = {},
        )
      }
    }
    composeTestRule.onNodeWithTag("calendar_realtime_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("calendar_stale_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("calendar_retry_btn").assertIsDisplayed()
    composeTestRule.onNodeWithTag("calendar_error_banner").assertIsDisplayed()
    composeTestRule.onNodeWithText("Ketersediaan").assertIsDisplayed()
    composeTestRule.onNodeWithText("Hari Libur").assertIsDisplayed()
    composeTestRule.onNodeWithText("Hari Kerja").assertIsDisplayed()
    composeTestRule.onNodeWithText("Publikasi & Log").assertIsDisplayed()
  }
}
