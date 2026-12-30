package com.example

import com.example.core.auth.AuthBackendException
import com.example.core.auth.AuthBackendMode
import com.example.core.auth.AuthErrorCategory
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreDirectoryState
import com.example.feature.attendance.core.AttendanceCoreEngine
import com.example.feature.attendance.core.AttendanceDailyStatus
import com.example.feature.attendance.core.AttendanceEligibilityReason
import com.example.feature.attendance.core.AttendanceEmploymentStatus
import com.example.feature.attendance.core.AttendancePolicyConfig
import com.example.feature.attendance.core.AttendanceSessionStatus
import com.example.feature.attendance.core.AttendanceShiftSnapshot
import com.example.feature.attendance.core.AttendanceTransactionStatus
import com.example.feature.attendance.core.NexAttendanceCoreRepository
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

/**
 * NEXHR PHASE 02A — ATTENDANCE CORE ENGINE, SECURITY & E2E SCENARIOS (A–F)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexPhase02AAttendanceCoreTest {

  private val engine = AttendanceCoreEngine()
  private val tz = TimeZone.getTimeZone("Asia/Jakarta")

  private fun wibEpoch(year: Int, month1to12: Int, day: Int, hour: Int, minute: Int): Long =
    Calendar.getInstance(tz).apply {
      set(year, month1to12 - 1, day, hour, minute, 0)
      set(Calendar.MILLISECOND, 0)
    }.timeInMillis

  private val morningShift =
    AttendanceShiftSnapshot(
      shiftId = "shift-pagi-01",
      tenantId = "tenant-a",
      shiftName = "Shift Pagi",
      startMinuteOfDay = 8 * 60,
      endMinuteOfDay = 17 * 60,
    )

  private val empA =
    AttendanceActorContext(
      authUserId = "usr-emp-a",
      tenantId = "tenant-a",
      companyName = "PT Alpha Nusantara",
      role = NexRole.EMPLOYEE,
      fullName = "Budi Santoso",
      employeeId = "emp-a-001",
      employeeNumber = "EMP-001",
      jobTitle = "Staf Operasional",
    )

  private val supervisorA =
    AttendanceActorContext(
      authUserId = "usr-sup-a",
      tenantId = "tenant-a",
      companyName = "PT Alpha Nusantara",
      role = NexRole.SUPERVISOR,
      fullName = "Rina Wijaya",
      employeeId = "emp-a-002",
      employeeNumber = "SUP-001",
      jobTitle = "Supervisor Produksi",
      hasTeamReadPermission = true,
    )

  private val nonEmployeeOwnerA =
    AttendanceActorContext(
      authUserId = "usr-owner-a",
      tenantId = "tenant-a",
      companyName = "PT Alpha Nusantara",
      role = NexRole.TENANT_OWNER,
      fullName = "Hendra Pratama",
      employeeId = null, // Explicitly NOT an employee
      hasTeamReadPermission = true,
    )

  private val empB =
    AttendanceActorContext(
      authUserId = "usr-emp-b",
      tenantId = "tenant-b",
      companyName = "PT Beta Logistik",
      role = NexRole.EMPLOYEE,
      fullName = "Dodi Kurniawan",
      employeeId = "emp-b-001",
    )

  // ---- SCENARIO A: Employee check-in -> PRESENT -> check-out -> history + summary + audit ----

  @Test
  fun scenario_a_employee_check_in_present_check_out_duration_and_audit() {
    var dir = AttendanceCoreDirectoryState()
    val inTime = wibEpoch(2026, 12, 29, 8, 5) // Within 15-min tolerance -> PRESENT
    val outTime = wibEpoch(2026, 12, 29, 17, 10)

    val checkIn =
      engine.checkIn(
        state = dir,
        actor = empA,
        assignedShift = morningShift,
        idempotencyKey = "idem-in-1",
        workplaceName = "Kantor Pusat Jakarta",
        serverNowEpochMs = inTime,
      ).getOrThrow()
    dir = checkIn.state
    assertFalse(checkIn.idempotentReplay)
    assertEquals(AttendanceTransactionStatus.CHECKED_IN, checkIn.record.transactionStatus)
    assertEquals(AttendanceDailyStatus.PRESENT, checkIn.record.dailyStatus)
    assertEquals(AttendanceSessionStatus.OPEN, checkIn.record.sessionStatus)
    assertTrue(checkIn.record.isActiveSession)
    assertEquals(0, checkIn.record.lateMinutes)

    // Duplicate check-in with different key rejected
    assertTrue(
      engine.checkIn(dir, empA, morningShift, "idem-in-2", serverNowEpochMs = inTime + 60_000L).isFailure,
    )

    // Check-out closes session & computes duration
    val checkOut =
      engine.checkOut(
        state = dir,
        actor = empA,
        assignedShift = morningShift,
        idempotencyKey = "idem-out-1",
        serverNowEpochMs = outTime,
      ).getOrThrow()
    dir = checkOut.state
    assertEquals(AttendanceTransactionStatus.CHECKED_OUT, checkOut.record.transactionStatus)
    assertEquals(AttendanceSessionStatus.CLOSED, checkOut.record.sessionStatus)
    assertFalse(checkOut.record.isActiveSession)
    assertEquals(545, checkOut.record.workingDurationMinutes)

    // Duplicate check-out rejected
    assertTrue(
      engine.checkOut(dir, empA, morningShift, "idem-out-2", serverNowEpochMs = outTime + 60_000L).isFailure,
    )

    // History, daily summary, events, and audit logs persisted consistently
    val history = engine.getAttendanceHistory(dir, empA).getOrThrow()
    assertEquals(1, history.size)
    assertEquals(2, dir.events.size)
    assertEquals(2, dir.auditLogs.size)
    val summary = dir.summaries["tenant-a::emp-a-001::2026-12-29"]
    assertNotNull(summary)
    assertFalse(summary!!.hasOpenSession)
    assertEquals(545, summary.totalWorkMinutes)
  }

  @Test
  fun late_and_early_departure_and_check_out_without_active_session_enforced() {
    var dir = AttendanceCoreDirectoryState()
    // Check-out without active check-in rejected
    assertTrue(engine.checkOut(dir, empA, morningShift, "idem-no-in", serverNowEpochMs = wibEpoch(2026, 12, 29, 17, 0)).isFailure)

    // Check-in 30m late (> 15m tolerance) -> LATE
    val lateIn = engine.checkIn(dir, empA, morningShift, "idem-late-1", serverNowEpochMs = wibEpoch(2026, 12, 29, 8, 30)).getOrThrow()
    dir = lateIn.state
    assertEquals(AttendanceDailyStatus.LATE, lateIn.record.dailyStatus)
    assertEquals(30, lateIn.record.lateMinutes)

    // Early check-out without lateness -> EARLY_DEPARTURE
    val dir2 = AttendanceCoreDirectoryState()
    val in2 = engine.checkIn(dir2, empA, morningShift, "idem-ok-2", serverNowEpochMs = wibEpoch(2026, 12, 29, 8, 0)).getOrThrow()
    val outEarly = engine.checkOut(in2.state, empA, morningShift, "idem-early-2", serverNowEpochMs = wibEpoch(2026, 12, 29, 15, 30)).getOrThrow()
    assertEquals(AttendanceDailyStatus.EARLY_DEPARTURE, outEarly.record.dailyStatus)
    assertEquals(90, outEarly.record.earlyDepartureMinutes)
  }

  // ---- SCENARIO B: Employee without schedule ----

  @Test
  fun scenario_b_employee_without_schedule_respects_company_policy() {
    val strictPolicy =
      AttendancePolicyConfig(
        policyId = "pol-strict",
        tenantId = "tenant-a",
        requireScheduleForCheckIn = true,
      )
    val strictDir = AttendanceCoreDirectoryState(policiesByTenant = mapOf("tenant-a" to strictPolicy))
    val eligStrict = engine.validateEligibility(strictDir, empA, assignedShift = null, serverNowEpochMs = wibEpoch(2026, 12, 29, 8, 0))
    assertFalse(eligStrict.eligible)
    assertEquals(AttendanceEligibilityReason.NO_SCHEDULE_ASSIGNED, eligStrict.reason)
    assertTrue(engine.checkIn(strictDir, empA, null, "idem-noshift", serverNowEpochMs = wibEpoch(2026, 12, 29, 8, 0)).isFailure)

    // Inactive employee blocked even with valid shift
    val resigned = empA.copy(employmentStatus = AttendanceEmploymentStatus.RESIGNED)
    val eligInactive = engine.validateEligibility(AttendanceCoreDirectoryState(), resigned, morningShift, wibEpoch(2026, 12, 29, 8, 0))
    assertFalse(eligInactive.eligible)
    assertEquals(AttendanceEligibilityReason.EMPLOYEE_INACTIVE, eligInactive.reason)

    // Flexible policy allows check-in without assigned shift
    val flexDir = AttendanceCoreDirectoryState()
    val flexIn = engine.checkIn(flexDir, empA, null, "idem-flex", serverNowEpochMs = wibEpoch(2026, 12, 29, 8, 0))
    assertTrue(flexIn.isSuccess)
  }

  // ---- SCENARIO C: Non-employee Tenant Owner exempt ----

  @Test
  fun scenario_c_non_employee_owner_has_no_personal_attendance_obligation() {
    val dir = AttendanceCoreDirectoryState()
    val today = engine.getTodayAttendance(dir, nonEmployeeOwnerA, morningShift, wibEpoch(2026, 12, 29, 8, 0))
    assertFalse(today.eligibility.eligible)
    assertEquals(AttendanceEligibilityReason.NOT_EMPLOYEE_LINKED, today.eligibility.reason)
    assertNull(today.record)
    assertTrue(engine.checkIn(dir, nonEmployeeOwnerA, morningShift, "idem-owner", serverNowEpochMs = wibEpoch(2026, 12, 29, 8, 0)).isFailure)
  }

  // ---- SCENARIO D & E: Supervisor team access & cross-tenant IDOR denial ----

  @Test
  fun scenario_d_and_e_team_attendance_scope_and_cross_tenant_isolation() {
    var dir = AttendanceCoreDirectoryState()
    val inA = engine.checkIn(dir, empA, morningShift, "idem-a", serverNowEpochMs = wibEpoch(2026, 12, 29, 8, 0)).getOrThrow()
    dir = inA.state
    val inB = engine.checkIn(dir, empB, null, "idem-b", serverNowEpochMs = wibEpoch(2026, 12, 29, 8, 0)).getOrThrow()
    dir = inB.state

    // Supervisor A sees ONLY Tenant A records (never Tenant B)
    val teamA = engine.getTeamAttendance(dir, supervisorA, "2026-12-29").getOrThrow()
    assertEquals(1, teamA.size)
    assertEquals("emp-a-001", teamA.first().employeeId)

    // Plain Employee A cannot view team attendance
    assertTrue(engine.getTeamAttendance(dir, empA, "2026-12-29").isFailure)

    // Cross-tenant IDOR attempt blocked
    assertTrue(engine.getAttendanceDetail(dir, empA, inB.record.recordId).isFailure)
    assertTrue(engine.getAttendanceDetail(dir, supervisorA, inB.record.recordId).isFailure)
    assertTrue(engine.getAttendanceDetail(dir, empA, inA.record.recordId).isSuccess)
  }

  // ---- SCENARIO F: Concurrent duplicate check-in safety + HTTPS contract ----

  @Test
  fun scenario_f_concurrent_check_in_requests_produce_single_transaction() = runBlocking {
    val repo = NexAttendanceCoreRepository(configProvider = { SupabaseConfig("", "") }, engine = engine)
    assertEquals(AuthBackendMode.BLOCKED_NOT_CONFIGURED, repo.mode)

    val now = wibEpoch(2026, 12, 29, 8, 0)
    val results =
      listOf(
        async { repo.checkIn(empA, morningShift, "idem-concurrent-1", serverNowEpochMs = now) },
        async { repo.checkIn(empA, morningShift, "idem-concurrent-2", serverNowEpochMs = now) },
      ).awaitAll()
    assertEquals(1, results.count { it.isSuccess })
    assertEquals(1, results.count { it.isFailure })
    assertEquals(1, repo.snapshotState().records.size)

    // Replaying the winning idempotency key returns idempotent_replay = true
    val winningKey = if (results[0].isSuccess) "idem-concurrent-1" else "idem-concurrent-2"
    val replay = repo.checkIn(empA, morningShift, winningKey, serverNowEpochMs = now + 5000L).getOrThrow()
    assertTrue(replay.idempotentReplay)
    assertEquals(1, repo.snapshotState().records.size)
  }

  @Test
  fun remote_attendance_data_source_sends_anon_bearer_no_client_timestamp_and_maps_errors() = runBlocking {
    var capturedBody = ""
    var capturedAuth = ""
    var capturedUrl = ""
    val liveCfg =
      SupabaseConfig(
        projectUrl = "https://example-project.supabase.co",
        publishableAnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiJ9.publicsig",
      )
    val ds =
      SupabaseAttendanceCoreDataSource(
        configProvider = { liveCfg },
        transport =
          object : AuthHttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, jsonBody: String?): AuthHttpResponse {
              capturedUrl = url
              capturedAuth = headers["Authorization"].orEmpty()
              capturedBody = jsonBody.orEmpty()
              return AuthHttpResponse(200, """{"idempotent_replay":false}""")
            }
          },
      )
    ds.callAction("user-jwt-abc", "check_in", "tenant-a")
    assertTrue(capturedUrl.endsWith("/functions/v1/nexhr-attendance-gateway"))
    assertEquals("Bearer user-jwt-abc", capturedAuth)
    assertFalse(capturedBody.contains("service_role"))
    assertFalse(capturedBody.contains("client_timestamp"))

    // Unconfigured throws BACKEND_NOT_CONFIGURED
    val blocked =
      runCatching {
        SupabaseAttendanceCoreDataSource(configProvider = { SupabaseConfig("", "") })
          .callAction("jwt", "get_today", "tenant-a")
      }.exceptionOrNull() as AuthBackendException
    assertEquals(AuthErrorCategory.BACKEND_NOT_CONFIGURED, blocked.category)
  }

  @Test
  fun holiday_rest_day_leave_and_expired_session_eligibility_checks() {
    val dir = AttendanceCoreDirectoryState()
    val now = wibEpoch(2026, 12, 29, 8, 0)
    assertEquals(AttendanceEligibilityReason.ON_LEAVE, engine.validateEligibility(dir, empA.copy(hasOnLeaveToday = true), morningShift, now).reason)
    assertEquals(AttendanceEligibilityReason.HOLIDAY, engine.validateEligibility(dir, empA, morningShift.copy(isHoliday = true), now).reason)
    assertEquals(AttendanceEligibilityReason.REST_DAY, engine.validateEligibility(dir, empA, morningShift.copy(isRestDay = true), now).reason)
    assertEquals(AttendanceEligibilityReason.SESSION_EXPIRED, engine.validateEligibility(dir, empA.copy(isSessionValid = false), morningShift, now).reason)
  }

  @Test
  fun org_scope_team_attendance_filters_supervisor_dept_branch_and_hr_admin() {
    var dir = AttendanceCoreDirectoryState()
    val empTeam1 = empA.copy(authUserId = "u1", employeeId = "e1", fullName = "Andi", branchId = "br-jkt", departmentId = "dept-prod", teamId = "team-1")
    val empTeam2 = empA.copy(authUserId = "u2", employeeId = "e2", fullName = "Bela", branchId = "br-jkt", departmentId = "dept-prod", teamId = "team-2")
    val empOtherDept = empA.copy(authUserId = "u3", employeeId = "e3", fullName = "Candra", branchId = "br-jkt", departmentId = "dept-fin", teamId = "team-3")
    val empOtherBranch = empA.copy(authUserId = "u4", employeeId = "e4", fullName = "Dewi", branchId = "br-sby", departmentId = "dept-ops", teamId = "team-4")
    val empTenantB = empB.copy(branchId = "br-jkt", departmentId = "dept-prod", teamId = "team-1")

    val t = wibEpoch(2026, 12, 29, 8, 0)
    dir = engine.checkIn(dir, empTeam1, morningShift, "k1", serverNowEpochMs = t).getOrThrow().state
    dir = engine.checkIn(dir, empTeam2, morningShift, "k2", serverNowEpochMs = t).getOrThrow().state
    dir = engine.checkIn(dir, empOtherDept, morningShift, "k3", serverNowEpochMs = t).getOrThrow().state
    dir = engine.checkIn(dir, empOtherBranch, morningShift, "k4", serverNowEpochMs = t).getOrThrow().state
    dir = engine.checkIn(dir, empTenantB, null, "k5", serverNowEpochMs = t).getOrThrow().state

    val supTeam1 = supervisorA.copy(branchId = "br-jkt", departmentId = "dept-prod", teamId = "team-1")
    val deptMgrProd =
      AttendanceActorContext(
        authUserId = "u-dm",
        tenantId = "tenant-a",
        companyName = "PT Alpha Nusantara",
        role = NexRole.DEPARTMENT_MANAGER,
        fullName = "Pak Dept",
        employeeId = "e-dm",
        branchId = "br-jkt",
        departmentId = "dept-prod",
        hasTeamReadPermission = true,
      )
    val branchMgrJkt =
      AttendanceActorContext(
        authUserId = "u-bm",
        tenantId = "tenant-a",
        companyName = "PT Alpha Nusantara",
        role = NexRole.BRANCH_MANAGER,
        fullName = "Bu Branch",
        employeeId = "e-bm",
        branchId = "br-jkt",
        hasTeamReadPermission = true,
      )
    val hrAdmin =
      AttendanceActorContext(
        authUserId = "u-hr",
        tenantId = "tenant-a",
        companyName = "PT Alpha Nusantara",
        role = NexRole.HR_ADMIN,
        fullName = "Bu HR",
        employeeId = "e-hr",
        hasTeamReadPermission = true,
      )

    assertEquals(listOf("e1"), engine.getTeamAttendance(dir, supTeam1, "2026-12-29").getOrThrow().map { it.employeeId })
    assertEquals(setOf("e1", "e2"), engine.getTeamAttendance(dir, deptMgrProd, "2026-12-29").getOrThrow().map { it.employeeId }.toSet())
    assertEquals(setOf("e1", "e2", "e3"), engine.getTeamAttendance(dir, branchMgrJkt, "2026-12-29").getOrThrow().map { it.employeeId }.toSet())
    assertEquals(setOf("e1", "e2", "e3", "e4"), engine.getTeamAttendance(dir, hrAdmin, "2026-12-29").getOrThrow().map { it.employeeId }.toSet())
  }

  @Test
  fun monthly_summary_and_employee_attendance_enforce_self_team_and_tenant_rules() {
    var dir = AttendanceCoreDirectoryState()
    // Day 1: PRESENT (08:00 -> 17:00 = 540m)
    val d1In = wibEpoch(2026, 12, 1, 8, 0)
    val d1Out = wibEpoch(2026, 12, 1, 17, 0)
    dir = engine.checkIn(dir, empA, morningShift, "s-d1-in", serverNowEpochMs = d1In).getOrThrow().state
    dir = engine.checkOut(dir, empA, morningShift, "s-d1-out", serverNowEpochMs = d1Out).getOrThrow().state

    // Day 2: LATE (08:30 -> 17:30 = 540m)
    val d2In = wibEpoch(2026, 12, 2, 8, 30)
    val d2Out = wibEpoch(2026, 12, 2, 17, 30)
    dir = engine.checkIn(dir, empA, morningShift, "s-d2-in", serverNowEpochMs = d2In).getOrThrow().state
    dir = engine.checkOut(dir, empA, morningShift, "s-d2-out", serverNowEpochMs = d2Out).getOrThrow().state

    // Day 3: EARLY_DEPARTURE (08:00 -> 15:00 = 420m)
    val d3In = wibEpoch(2026, 12, 3, 8, 0)
    val d3Out = wibEpoch(2026, 12, 3, 15, 0)
    dir = engine.checkIn(dir, empA, morningShift, "s-d3-in", serverNowEpochMs = d3In).getOrThrow().state
    dir = engine.checkOut(dir, empA, morningShift, "s-d3-out", serverNowEpochMs = d3Out).getOrThrow().state

    val summarySelf = engine.getAttendanceSummary(dir, empA, empA.employeeId!!, 2026, 12).getOrThrow()
    assertEquals(1, summarySelf.presentDays)
    assertEquals(1, summarySelf.lateDays)
    assertEquals(1, summarySelf.earlyDepartureDays)
    assertEquals(1500, summarySelf.totalWorkMinutes)

    // Self & authorized supervisor can read employee records; unrelated peer & cross-tenant blocked
    assertEquals(3, engine.getEmployeeAttendance(dir, empA, empA.employeeId!!).getOrThrow().size)
    assertEquals(3, engine.getEmployeeAttendance(dir, supervisorA, empA.employeeId!!).getOrThrow().size)
    val otherPeer = empA.copy(authUserId = "u-peer", employeeId = "emp-a-999")
    assertTrue(engine.getEmployeeAttendance(dir, otherPeer, empA.employeeId!!).isFailure)
    assertTrue(engine.getAttendanceSummary(dir, otherPeer, empA.employeeId!!, 2026, 12).isFailure)
    assertTrue(engine.getEmployeeAttendance(dir, empB, empA.employeeId!!).isFailure)
    val hrAdminB =
      AttendanceActorContext(
        authUserId = "u-hr-b",
        tenantId = "tenant-b",
        companyName = "PT Beta Logistik",
        role = NexRole.HR_ADMIN,
        fullName = "Bu HR Beta",
        employeeId = "e-hr-b",
        hasTeamReadPermission = true,
      )
    assertTrue(engine.getEmployeeAttendance(dir, hrAdminB, empA.employeeId!!).getOrThrow().isEmpty())
    assertEquals(0, engine.getAttendanceSummary(dir, hrAdminB, empA.employeeId!!, 2026, 12).getOrThrow().totalWorkMinutes)
  }

  @Test
  fun remote_gateway_supports_history_detail_summary_and_employee_attendance_actions() = runBlocking {
    val calledActions = mutableListOf<String>()
    val liveCfg =
      SupabaseConfig(
        projectUrl = "https://example-project.supabase.co",
        publishableAnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiJ9.publicsig",
      )
    val ds =
      SupabaseAttendanceCoreDataSource(
        configProvider = { liveCfg },
        transport =
          object : AuthHttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, jsonBody: String?): AuthHttpResponse {
              val body = jsonBody.orEmpty()
              val match = Regex("\"action\":\"([^\"]+)\"").find(body)?.groupValues?.get(1).orEmpty()
              calledActions += match
              return AuthHttpResponse(200, """{"ok":true}""")
            }
          },
      )
    ds.callAction("jwt", "get_history", "tenant-a")
    ds.callAction("jwt", "get_detail", "tenant-a", org.json.JSONObject().put("record_id", "att-1"))
    ds.callAction("jwt", "get_summary", "tenant-a", org.json.JSONObject().put("year", 2026).put("month", 12))
    ds.callAction("jwt", "get_employee_attendance", "tenant-a", org.json.JSONObject().put("employee_id", "emp-a-001"))
    assertEquals(listOf("get_history", "get_detail", "get_summary", "get_employee_attendance"), calledActions)
  }

  @Test
  fun sql_migration_uses_real_employee_columns_and_enforces_write_denies_and_all_rpcs() {
    val candidates =
      listOf(
        java.io.File("supabase/migrations/20261229_phase02a_attendance_core_engine.sql"),
        java.io.File("app/supabase/migrations/20261229_phase02a_attendance_core_engine.sql"),
      )
    val migration = candidates.firstOrNull { it.exists() }
      ?: error("Missing Phase 02A SQL migration in ${candidates.map { it.path }}")
    val sql = migration.readText()
    assertFalse("Must NOT reference nonexistent v_employee.status column", sql.contains("v_employee.status"))
    assertTrue(sql.contains("v_employee.is_active"))
    assertTrue(sql.contains("v_employee.lifecycle_state"))
    assertTrue(sql.contains("rpc_get_attendance_history"))
    assertTrue(sql.contains("rpc_get_attendance_detail"))
    assertTrue(sql.contains("rpc_get_attendance_summary"))
    assertTrue(sql.contains("rpc_get_employee_attendance"))
    assertTrue(sql.contains("WITH CHECK (false)"))
    assertTrue(sql.contains("att_events_no_direct_write"))
    assertTrue(sql.contains("att_summaries_no_direct_write"))
    assertTrue(sql.contains("att_audit_logs_no_direct_write"))
  }
}
