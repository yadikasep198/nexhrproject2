package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
import com.example.feature.lnd.LndAssessmentType
import com.example.feature.lnd.LndAttendanceStatus
import com.example.feature.lnd.LndBudgetScope
import com.example.feature.lnd.LndCertificationOrigin
import com.example.feature.lnd.LndDeliveryType
import com.example.feature.lnd.LndExpenseCategory
import com.example.feature.lnd.LndHubSnapshot
import com.example.feature.lnd.LndIdpActivityType
import com.example.feature.lnd.LndLocationMode
import com.example.feature.lnd.LndNeedPriority
import com.example.feature.lnd.LndNeedSourceScope
import com.example.feature.lnd.LndPermissions
import com.example.feature.lnd.LndRemoteMapper
import com.example.feature.lnd.LndRoleGuard
import com.example.feature.lnd.LndSyncState
import com.example.feature.lnd.LndTrainingLevel
import com.example.feature.lnd.NexLndRepository
import com.example.feature.lnd.ui.LndHubScreen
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
@Config(qualifiers = "w411dp-h915dp")
class NexPhase03HLndTest {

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

  private fun sampleBootstrapJson(emptyOperational: Boolean = false): JSONObject = JSONObject()
    .put("synced_at", "2026-12-31T10:00:00Z")
    .put("settings", JSONObject()
      .put("default_passing_score", 75.0)
      .put("max_assessment_retakes", 2)
      .put("scoring_scale_max", 100.0)
      .put("allow_employee_self_enrollment", true)
      .put("require_manager_approval", true)
      .put("default_currency", "IDR")
      .put("industry_compliance_profile", "MANUFAKTUR_K3"),
    )
    .put("permissions", JSONObject()
      .put("is_instructor", false)
      .put("can_view_team", true)
      .put("can_approve_enrollment", true)
      .put("can_manage_catalog", true)
      .put("can_manage_program", true)
      .put("can_trainer_session", true)
      .put("can_verify_attendance", true)
      .put("can_manage_assessment", true)
      .put("can_manage_certification", true)
      .put("can_review_idp", true)
      .put("can_manage_budget", true)
      .put("can_view_analytics", true),
    )
    .put("needs", JSONArray())
    .put("catalog", if (emptyOperational) JSONArray() else JSONArray().put(
      JSONObject()
        .put("id", "cat-1")
        .put("course_code", "K3-01")
        .put("title", "Keselamatan Kerja & Ergonomi")
        .put("delivery_type", "INTERNAL")
        .put("training_level", "BASIC")
        .put("duration_hours", 6.0)
        .put("is_k3_safety", true)
        .put("is_mandatory_compliance", true)
        .put("current_version", 1)
        .put("status", "ACTIVE"),
    ))
    .put("programs", if (emptyOperational) JSONArray() else JSONArray().put(
      JSONObject()
        .put("id", "prog-1")
        .put("program_code", "PRG-K3-01")
        .put("title", "Batch K3 Q2")
        .put("delivery_type", "INTERNAL")
        .put("max_capacity", 20)
        .put("status", "PUBLISHED")
        .put("enrolled_count", 12)
        .put("waitlist_count", 1),
    ))
    .put("schedules", JSONArray())
    .put("enrollments", JSONArray())
    .put("attendance", JSONArray())
    .put("assessments", JSONArray())
    .put("assessment_results", if (emptyOperational) JSONArray() else JSONArray().put(
      JSONObject()
        .put("id", "res-1")
        .put("assessment_id", "ass-1")
        .put("assessment_title", "Ujian Post K3")
        .put("program_id", "prog-1")
        .put("employee_id", "emp-2")
        .put("employee_name", "Budi Santoso")
        .put("final_score", 88.5)
        .put("passed", true)
        .put("approval_status", "PENDING_APPROVAL"),
    ))
    .put("certifications", JSONArray())
    .put("employee_certifications", JSONArray())
    .put("idps", JSONArray())
    .put("budgets", if (emptyOperational) JSONArray() else JSONArray().put(
      JSONObject()
        .put("id", "bdg-1")
        .put("budget_code", "BDG-2026-01")
        .put("title", "Anggaran Pelatihan Tahunan")
        .put("fiscal_year", 2026)
        .put("budget_scope", "ANNUAL_COMPANY")
        .put("currency", "IDR")
        .put("allocated_amount", 50_000_000.0)
        .put("spent_amount", 12_000_000.0)
        .put("status", "APPROVED"),
    ))
    .put("expenses", JSONArray())
    .put("team_employees", JSONArray().put(JSONObject().put("id", "emp-2").put("full_name", "Budi Santoso")))
    .put("audit_logs", JSONArray())
    .put("analytics", JSONObject()
      .put("total_courses", if (emptyOperational) 0 else 1)
      .put("published_programs", if (emptyOperational) 0 else 1)
      .put("total_enrollments", 0)
      .put("verified_certs", 0)
      .put("expiring_certs_30d", 0)
      .put("completion_rate_pct", 80.0)
      .put("attendance_rate_pct", 92.0)
      .put("pass_rate_pct", 85.0),
    )

  @Test
  fun migration03h_enforces_49_tables_zero_anon_isolation_and_enum_parity() {
    val sql = resolveRepoFile("supabase/migrations/20261231_phase03h_learning_development_engine.sql").readText()
    val requiredTables = listOf(
      "lnd_tenant_settings", "lnd_training_categories", "lnd_training_catalog",
      "lnd_training_catalog_versions", "lnd_training_learning_objectives",
      "lnd_training_prerequisites", "lnd_training_materials",
      "lnd_training_needs", "lnd_training_need_sources", "lnd_training_need_assessments",
      "lnd_training_need_priorities", "lnd_training_need_approvals",
      "lnd_training_providers", "lnd_training_instructors", "lnd_training_locations",
      "lnd_training_programs", "lnd_training_program_modules", "lnd_training_program_sessions",
      "lnd_training_schedules", "lnd_training_session_history",
      "lnd_training_enrollments", "lnd_training_enrollment_approvals", "lnd_training_waitlists",
      "lnd_training_participants", "lnd_training_enrollment_history",
      "lnd_training_attendance", "lnd_training_attendance_adjustments",
      "lnd_training_assessments", "lnd_training_questions", "lnd_training_assessment_attempts",
      "lnd_training_assessment_answers", "lnd_training_assessment_results", "lnd_training_feedback",
      "lnd_certifications", "lnd_employee_certifications", "lnd_certification_issuances",
      "lnd_certification_renewals", "lnd_certification_verifications",
      "lnd_development_plans", "lnd_development_goals", "lnd_development_activities",
      "lnd_development_progress", "lnd_development_approvals",
      "lnd_training_budgets", "lnd_training_expenses", "lnd_training_effectiveness",
      "lnd_training_analytics_snapshots", "lnd_audit_logs", "lnd_status_history",
    )
    assertEquals(49, requiredTables.size)
    requiredTables.forEach { tbl ->
      assertTrue("Missing table $tbl", sql.contains("CREATE TABLE IF NOT EXISTS public.$tbl"))
      assertTrue("Missing RLS loop inclusion for $tbl", sql.contains("'$tbl'"))
    }
    assertFalse("Must never grant RLS policies TO anon", Regex("""\bTO\s+anon\b""", RegexOption.IGNORE_CASE).containsMatchIn(sql))
    assertTrue(sql.contains("WITH CHECK (false)"))
    assertTrue(sql.contains("lnd_training_feedback_tenant_read"))
    assertTrue(sql.contains("fn_lnd_is_verified_manager"))
    assertTrue(sql.contains("fn_lnd_is_session_instructor"))
    assertTrue(sql.contains("fn_lnd_detect_schedule_conflicts"))
    assertTrue(sql.contains("ON DELETE SET NULL"))
    assertTrue(sql.contains("'PENDING_VERIFICATION'"))
    assertTrue(sql.contains("'lnd-documents'"))
    assertTrue(sql.contains("REVOKE EXECUTE ON FUNCTION public.rpc_lnd_bootstrap_v1(uuid) FROM PUBLIC, anon"))
    assertTrue(sql.contains("ALTER PUBLICATION supabase_realtime ADD TABLE public.%I"))

    // Verify Kotlin enums match SQL CHECK constraints verbatim
    LndDeliveryType.entries.forEach { assertTrue("Delivery ${it.name}", sql.contains("'${it.name}'")) }
    LndTrainingLevel.entries.forEach { assertTrue("Level ${it.name}", sql.contains("'${it.name}'")) }
    LndNeedSourceScope.entries.forEach { assertTrue("Scope ${it.name}", sql.contains("'${it.name}'")) }
    LndNeedPriority.entries.forEach { assertTrue("Priority ${it.name}", sql.contains("'${it.name}'")) }
    LndLocationMode.entries.forEach { assertTrue("LocMode ${it.name}", sql.contains("'${it.name}'")) }
    LndAttendanceStatus.entries.forEach { assertTrue("Att ${it.name}", sql.contains("'${it.name}'")) }
    LndAssessmentType.entries.forEach { assertTrue("Ass ${it.name}", sql.contains("'${it.name}'")) }
    LndCertificationOrigin.entries.forEach { assertTrue("Origin ${it.name}", sql.contains("'${it.name}'")) }
    LndIdpActivityType.entries.forEach { assertTrue("IDP ${it.name}", sql.contains("'${it.name}'")) }
    LndBudgetScope.entries.forEach { assertTrue("BudgetScope ${it.name}", sql.contains("'${it.name}'")) }
    LndExpenseCategory.entries.forEach { assertTrue("ExpenseCat ${it.name}", sql.contains("'${it.name}'")) }
  }

  @Test
  fun edge_gateway_contains_all_unique_lnd_routes_and_realtime_tracks_lnd_tables() {
    val gateway = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    val requiredActions = listOf(
      "lnd_bootstrap", "lnd_upsert_settings", "lnd_manage_need", "lnd_upsert_catalog",
      "lnd_manage_program_schedule", "lnd_manage_enrollment", "lnd_record_attendance",
      "lnd_manage_assessment", "lnd_manage_certification", "lnd_manage_idp",
      "lnd_manage_budget_expense", "lnd_submit_feedback", "lnd_compute_effectiveness",
    )
    requiredActions.forEach { act ->
      val count = Regex("""case "$act":""").findAll(gateway).count()
      assertEquals("Action $act must appear exactly once in gateway", 1, count)
    }
    assertEquals(14, SupabaseRealtimeClient.LND_TABLES.size)
    assertTrue(SupabaseRealtimeClient.LND_TABLES.contains("lnd_training_enrollments"))
    assertTrue(SupabaseRealtimeClient.LND_TABLES.contains("lnd_employee_certifications"))
  }

  @Test
  fun mapper_parses_bootstrap_assessment_results_and_budget_variance_accurately() {
    val parsed = LndRemoteMapper.parseBootstrap(sampleBootstrapJson(emptyOperational = false))
    assertEquals(1, parsed.catalog.size)
    assertTrue(parsed.catalog.first().isK3Safety)
    assertEquals(1, parsed.programs.size)
    assertEquals(1, parsed.assessmentResults.size)
    assertEquals("PENDING_APPROVAL", parsed.assessmentResults.first().approvalStatus)
    assertEquals(38_000_000.0, parsed.budgets.first().remainingAmount, 0.01)

    val emptyParsed = LndRemoteMapper.parseBootstrap(sampleBootstrapJson(emptyOperational = true))
    assertEquals(0, emptyParsed.catalog.size)
    assertEquals(0, emptyParsed.programs.size)
    assertEquals(0, emptyParsed.budgets.size)
  }

  @Test
  fun repository_fails_closed_when_unconfigured_or_missing_jwt_and_wipes_on_tenant_switch() = runBlocking {
    val recorded = mutableListOf<Pair<String, JSONObject>>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { unconfiguredCfg },
      transport = fakeTransport(recorded) { _, _ -> AuthHttpResponse(200, "{}") },
    )
    val uncfgRepo = NexLndRepository(
      configProvider = { unconfiguredCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "jwt-token" },
    )
    val failUncfg = uncfgRepo.loadAll(actor())
    assertTrue(failUncfg.isFailure)
    assertTrue((uncfgRepo.syncState.value as LndSyncState.Error).isBlocked)
    assertTrue(recorded.isEmpty())

    val liveDs = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(recorded) { _, _ -> AuthHttpResponse(200, sampleBootstrapJson().toString()) },
    )
    val noJwtRepo = NexLndRepository(
      configProvider = { liveCfg },
      remoteDataSource = liveDs,
      accessTokenProvider = { null },
    )
    val failJwt = noJwtRepo.loadAll(actor())
    assertTrue(failJwt.isFailure)
    assertTrue(failJwt.exceptionOrNull() is SecurityException)

    val liveRepo = NexLndRepository(
      configProvider = { liveCfg },
      remoteDataSource = liveDs,
      accessTokenProvider = { "jwt-live" },
    )
    liveRepo.onRealtimeEvent("lnd_training_programs", "evt-1", actor("tenant-a"))
    assertEquals(0, recorded.size)

    assertTrue(liveRepo.loadAll(actor("tenant-a")).isSuccess)
    assertEquals(1, liveRepo.snapshot.value.programs.size)

    liveRepo.updateRealtimeState(RealtimeConnectionState.RECONNECTING)
    assertTrue(liveRepo.isStale.value)
    assertTrue(liveRepo.loadAll(actor("tenant-b")).isSuccess)
    assertFalse(liveRepo.isStale.value)
  }

  @Test
  fun repository_forwards_all_phase03h_rpc_mutations_accurately() = runBlocking {
    val recorded = mutableListOf<Pair<String, JSONObject>>()
    val ds = SupabaseAttendanceCoreDataSource(
      configProvider = { liveCfg },
      transport = fakeTransport(recorded) { action, _ ->
        val body = when (action) {
          "lnd_bootstrap" -> sampleBootstrapJson().toString()
          "lnd_manage_program_schedule" -> JSONObject().put("conflicts", JSONArray()).toString()
          else -> JSONObject().put("ok", true).toString()
        }
        AuthHttpResponse(200, body)
      },
    )
    val repo = NexLndRepository(
      configProvider = { liveCfg },
      remoteDataSource = ds,
      accessTokenProvider = { "jwt-live" },
    )
    val a = actor()
    assertTrue(repo.upsertCatalogCourse(a, "K3-01", "Pelatihan K3", "Desc", "K3", LndDeliveryType.INTERNAL, LndTrainingLevel.BASIC, 4.0, "Aman", true, true).isSuccess)
    assertTrue(repo.manageTrainingNeed(a, "SUBMIT", title = "Butuh K3").isSuccess)
    assertTrue(repo.manageProgramAndSchedule(a, "CREATE_PROGRAM", title = "Batch 1", sessionDate = "2026-06-20").isSuccess)
    assertTrue(repo.manageEnrollment(a, "REQUEST", programId = "prog-1").isSuccess)
    assertTrue(repo.recordTrainingAttendance(a, "sess-1", "emp-2", LndAttendanceStatus.PRESENT, true, true).isSuccess)
    assertTrue(repo.manageAssessment(a, "CREATE_ASSESSMENT", programId = "prog-1", title = "Ujian Akhir").isSuccess)
    assertTrue(repo.manageCertification(a, "SUBMIT_EXTERNAL", certificationId = "cert-1", title = "Ahli K3").isSuccess)
    assertTrue(repo.manageIdp(a, "CREATE", title = "IDP 2026", objectiveTitle = "Leadership").isSuccess)
    assertTrue(repo.manageBudgetAndExpense(a, "UPSERT_BUDGET", title = "Budget L&D", amount = 10_000_000.0).isSuccess)
    assertTrue(repo.submitFeedback(a, "prog-1", 5, 5, 5, "Sangat bermanfaat").isSuccess)
    assertTrue(repo.computeEffectiveness(a).isSuccess)

    val actions = recorded.map { it.first }
    assertTrue(actions.containsAll(listOf(
      "lnd_upsert_catalog", "lnd_manage_need", "lnd_manage_program_schedule",
      "lnd_manage_enrollment", "lnd_record_attendance", "lnd_manage_assessment",
      "lnd_manage_certification", "lnd_manage_idp", "lnd_manage_budget_expense",
      "lnd_submit_feedback", "lnd_compute_effectiveness", "lnd_bootstrap",
    )))
  }

  @Test
  fun role_guard_enforces_least_privilege_across_employee_manager_hr_finance_and_platform() {
    val emp = actor(role = NexRole.EMPLOYEE)
    val sup = actor(role = NexRole.SUPERVISOR)
    val hr = actor(role = NexRole.HR_MANAGER)
    val fin = actor(role = NexRole.FINANCE)
    val plat = actor(role = NexRole.PLATFORM_SUPER_ADMIN)

    assertFalse(LndRoleGuard.canOpenHub(plat))
    assertTrue(LndRoleGuard.canOpenHub(emp))
    assertFalse(LndRoleGuard.canManageCatalogOrProgram(emp, LndPermissions()))
    assertFalse(LndRoleGuard.canApproveNeedsOrEnrollments(emp, LndPermissions()))
    assertFalse(LndRoleGuard.canVerifyCertifications(emp, LndPermissions()))
    assertFalse(LndRoleGuard.canManageBudget(emp, LndPermissions()))
    assertTrue(LndRoleGuard.canApproveNeedsOrEnrollments(sup, LndPermissions()))
    assertTrue(LndRoleGuard.canVerifyCertifications(hr, LndPermissions()))
    assertTrue(LndRoleGuard.canManageBudget(fin, LndPermissions()))
  }

  @Test
  fun ui_renders_banners_isolation_notice_and_role_gated_controls() {
    val empActor = actor(role = NexRole.EMPLOYEE)
    composeTestRule.setContent {
      NexHRTheme {
        LndHubScreen(
          actor = empActor,
          snapshot = LndHubSnapshot(),
          syncState = LndSyncState.Error("Gagal memuat data L&D dari server"),
          realtimeState = RealtimeConnectionState.RECONNECTING,
          lastSyncedAtEpochMs = 1_700_000_000_000L,
          isStale = true,
          onRefresh = {},
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("lnd_realtime_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("lnd_stale_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("lnd_error_banner").assertIsDisplayed()
    // Employee must not see HR settings button
    assertEquals(0, composeTestRule.onAllNodesWithTag("lnd_settings_btn").fetchSemanticsNodes().size)

    composeTestRule.onNodeWithTag("tab_catalog_needs").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("lnd_new_need_btn").assertIsDisplayed()
    assertEquals(0, composeTestRule.onAllNodesWithTag("lnd_new_course_btn").fetchSemanticsNodes().size)

    composeTestRule.onNodeWithTag("tab_operations").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("lnd_attendance_isolation_banner").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_budget").performScrollTo().performClick()
    composeTestRule.onNodeWithText("Analitik Efektivitas L&D").assertIsDisplayed()
    composeTestRule.onNodeWithText("Belum Ada Anggaran L&D").assertIsDisplayed()
    assertEquals(0, composeTestRule.onAllNodesWithTag("lnd_open_budget_btn").fetchSemanticsNodes().size)
  }

  @Test
  fun loop2_hardening_verifies_question_rls_all_role_shells_and_finance_budget_ui() {
    val sql = resolveRepoFile("supabase/migrations/20261231_phase03h_learning_development_engine.sql").readText()
    assertTrue(sql.contains("CREATE POLICY lnd_training_questions_tenant_read"))
    assertTrue(sql.contains("CREATE POLICY lnd_training_assessment_answers_tenant_read"))
    assertTrue(sql.contains("CREATE POLICY lnd_training_participants_tenant_read"))
    assertTrue(sql.contains("CREATE POLICY lnd_training_effectiveness_tenant_read"))
    assertTrue(sql.contains("CREATE POLICY lnd_audit_logs_tenant_read"))
    assertTrue(sql.contains("INSERT INTO public.lnd_training_assessment_answers"))

    val payrollShell = resolveRepoFile("src/main/java/com/example/feature/payroll/presentation/PayrollAppShell.kt").readText()
    assertTrue(payrollShell.contains("pay_open_lnd_hub_btn"))
    assertTrue(payrollShell.contains("LndHubHost"))

    val finActor = actor(role = NexRole.FINANCE)
    composeTestRule.setContent {
      NexHRTheme {
        LndHubScreen(
          actor = finActor,
          snapshot = LndHubSnapshot(),
          syncState = LndSyncState.Success(),
          realtimeState = RealtimeConnectionState.CONNECTED,
          lastSyncedAtEpochMs = 1_700_000_000_000L,
          isStale = false,
          onRefresh = {},
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("tab_budget").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("lnd_open_budget_btn").assertIsDisplayed()
    composeTestRule.onNodeWithTag("lnd_compute_eff_btn").assertIsDisplayed()
  }
}
