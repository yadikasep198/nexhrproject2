package com.example

import com.example.core.auth.AuthBackendMode
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.shift.BreakEventType
import com.example.feature.attendance.shift.BreakTrackingStatus
import com.example.feature.attendance.shift.NexShiftTimeTrackingRepository
import com.example.feature.attendance.shift.ScheduleDirectoryState
import com.example.feature.attendance.shift.ScheduleExceptionRecord
import com.example.feature.attendance.shift.ScheduleExceptionType
import com.example.feature.attendance.shift.ScheduleScopeType
import com.example.feature.attendance.shift.ShiftDefinition
import com.example.feature.attendance.shift.ShiftTimeTrackingEngine
import com.example.feature.attendance.shift.ShiftType
import com.example.feature.attendance.shift.WorkScheduleTemplate
import java.io.File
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexPhase02DShiftTimeTrackingTest {

  private val tenantA = "tenant-alpha"
  private val tenantB = "tenant-beta"
  private val engine = ShiftTimeTrackingEngine(serverClockMs = { 1_767_000_000_000L })

  private fun hrActor(tenantId: String = tenantA, userId: String = "u-hr") =
    AttendanceActorContext(
      authUserId = userId,
      tenantId = tenantId,
      companyName = "PT Alpha",
      role = NexRole.HR_ADMIN,
      fullName = "HR Admin",
      employeeId = "emp-hr",
    )

  private fun employeeActor(
    empId: String = "emp-1",
    branchId: String? = "br-jkt",
    deptId: String? = "dept-ops",
    teamId: String? = "team-a",
  ) =
    AttendanceActorContext(
      authUserId = "u-$empId",
      tenantId = tenantA,
      companyName = "PT Alpha",
      role = NexRole.EMPLOYEE,
      fullName = "Karyawan $empId",
      employeeId = empId,
      branchId = branchId,
      departmentId = deptId,
      teamId = teamId,
    )

  private fun branchManagerActor(branchId: String = "br-jkt") =
    AttendanceActorContext(
      authUserId = "u-bm",
      tenantId = tenantA,
      companyName = "PT Alpha",
      role = NexRole.BRANCH_MANAGER,
      fullName = "Branch Manager",
      employeeId = "emp-bm",
      branchId = branchId,
    )

  private fun deptManagerActor(deptId: String = "dept-ops") =
    AttendanceActorContext(
      authUserId = "u-dm",
      tenantId = tenantA,
      companyName = "PT Alpha",
      role = NexRole.DEPARTMENT_MANAGER,
      fullName = "Dept Manager",
      employeeId = "emp-dm",
      departmentId = deptId,
    )

  private fun regularShift(id: String = "sh-reg", code: String = "REG-08", tz: String = "Asia/Jakarta") =
    ShiftDefinition(
      id = id,
      tenantId = tenantA,
      code = code,
      name = "Reguler Pagi",
      shiftType = ShiftType.REGULAR,
      startMinuteOfDay = 8 * 60,
      endMinuteOfDay = 17 * 60,
      breakMinutes = 60,
      deductBreakFromWork = true,
      checkInToleranceMinutes = 10,
      checkOutToleranceMinutes = 5,
      gracePeriodMinutes = 5,
      timezoneId = tz,
    )

  private fun nightShift(id: String = "sh-night", code: String = "NIGHT-22", tz: String = "Asia/Jakarta") =
    ShiftDefinition(
      id = id,
      tenantId = tenantA,
      code = code,
      name = "Shift Malam",
      shiftType = ShiftType.NIGHT,
      startMinuteOfDay = 22 * 60,
      endMinuteOfDay = 6 * 60,
      breakMinutes = 0,
      deductBreakFromWork = false,
      timezoneId = tz,
    )

  private fun resolveRepoFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing required file: $relativeFromApp")
  }

  // ---- Loop 1: Shift CRUD, Templates, Assignments, History, Exceptions, RBAC ----

  @Test
  fun loop1_shift_crud_duplicate_code_validation_and_deactivate() {
    val hr = hrActor()
    val s1 = engine.upsertShift(ScheduleDirectoryState(), hr, regularShift(code = "reg-08")).getOrThrow()
    assertEquals("REG-08", s1.shifts["sh-reg"]?.code)

    val dup = engine.upsertShift(s1, hr, regularShift(id = "sh-reg-2", code = "REG-08"))
    assertTrue(dup.isFailure)

    val badTz = engine.upsertShift(s1, hr, regularShift(id = "sh-bad", code = "BAD", tz = "America/New_York"))
    assertTrue(badTz.isFailure)

    val badBreak = engine.upsertShift(s1, hr, regularShift(id = "sh-b", code = "BRK").copy(breakMinutes = 300))
    assertTrue(badBreak.isFailure)

    val crossTenant = engine.upsertShift(s1, hr, regularShift(id = "sh-x", code = "XT").copy(tenantId = tenantB))
    assertTrue(crossTenant.isFailure)

    val deactivated = engine.setShiftActive(s1, hr, "sh-reg", false).getOrThrow()
    assertFalse(deactivated.shifts["sh-reg"]!!.isActive)
  }

  @Test
  fun loop1_schedule_template_and_effective_dated_replacement_with_immutable_history() {
    val hr = hrActor()
    var st = engine.upsertShift(ScheduleDirectoryState(), hr, regularShift()).getOrThrow()
    st = engine.upsertShift(st, hr, nightShift()).getOrThrow()

    val tpl = WorkScheduleTemplate(
      id = "ws-1",
      tenantId = tenantA,
      code = "WS-STD",
      name = "Standar Kantor",
      defaultShiftId = "sh-reg",
    )
    st = engine.upsertScheduleTemplate(st, hr, tpl).getOrThrow()
    assertEquals("sh-reg", st.schedules["ws-1"]?.defaultShiftId)

    // Invalid date range rejected
    assertTrue(
      engine.assignSchedule(st, hr, ScheduleScopeType.EMPLOYEE, "emp-1", "sh-reg", "2026-12-10", "2026-12-01").isFailure
    )

    // Initial assignment
    st = engine.assignSchedule(st, hr, ScheduleScopeType.EMPLOYEE, "emp-1", "sh-reg", "2026-12-01", null, "ws-1", "Initial").getOrThrow().first
    assertEquals(1, st.history.size)
    assertEquals("ASSIGNED", st.history.first().action)

    // Replacement effective 2026-12-15 closes previous effectiveTo to 2026-12-14 & logs history
    st = engine.assignSchedule(st, hr, ScheduleScopeType.EMPLOYEE, "emp-1", "sh-night", "2026-12-15", null, null, "Rotasi").getOrThrow().first
    val oldAssign = st.assignments.first { it.shiftId == "sh-reg" }
    assertEquals("2026-12-14", oldAssign.effectiveToIso)
    assertEquals(2, st.history.size)
    assertEquals("REPLACED", st.history.first().action)
    assertEquals("sh-reg", st.history.first().previousShiftId)
    assertEquals("sh-night", st.history.first().newShiftId)

    // Date-accurate lookup
    assertEquals("sh-reg", engine.resolveAssignedShift(st, tenantA, "emp-1", "2026-12-14")?.id)
    assertEquals("sh-night", engine.resolveAssignedShift(st, tenantA, "emp-1", "2026-12-15")?.id)
  }

  @Test
  fun loop1_bulk_assign_resolution_priority_and_exceptions() {
    val hr = hrActor()
    val shBranch = regularShift(id = "sh-br", code = "BR")
    val shDept = regularShift(id = "sh-dept", code = "DEPT")
    val shTeam = regularShift(id = "sh-team", code = "TEAM")
    val shEmp = nightShift(id = "sh-emp", code = "EMP")
    val shTemp = ShiftDefinition(
      id = "sh-tmp",
      tenantId = tenantA,
      code = "TMP",
      name = "Shift Khusus",
      shiftType = ShiftType.AFTERNOON,
      startMinuteOfDay = 13 * 60,
      endMinuteOfDay = 21 * 60,
    )

    var st = ScheduleDirectoryState()
    listOf(shBranch, shDept, shTeam, shEmp, shTemp).forEach { sh ->
      st = engine.upsertShift(st, hr, sh).getOrThrow()
    }
    st = engine.assignSchedule(st, hr, ScheduleScopeType.BRANCH, "br-jkt", "sh-br", "2026-12-01").getOrThrow().first
    assertEquals("sh-br", engine.resolveAssignedShift(st, tenantA, "emp-1", "2026-12-20", "team-a", "dept-ops", "br-jkt")?.id)

    st = engine.assignSchedule(st, hr, ScheduleScopeType.DEPARTMENT, "dept-ops", "sh-dept", "2026-12-01").getOrThrow().first
    assertEquals("sh-dept", engine.resolveAssignedShift(st, tenantA, "emp-1", "2026-12-20", "team-a", "dept-ops", "br-jkt")?.id)

    st = engine.assignSchedule(st, hr, ScheduleScopeType.TEAM, "team-a", "sh-team", "2026-12-01").getOrThrow().first
    assertEquals("sh-team", engine.resolveAssignedShift(st, tenantA, "emp-1", "2026-12-20", "team-a", "dept-ops", "br-jkt")?.id)

    st = engine.assignBulkEmployees(st, hr, listOf("emp-1", "emp-2"), "sh-emp", "2026-12-01").getOrThrow()
    assertEquals("sh-emp", engine.resolveAssignedShift(st, tenantA, "emp-1", "2026-12-20", "team-a", "dept-ops", "br-jkt")?.id)
    assertEquals("sh-emp", engine.resolveAssignedShift(st, tenantA, "emp-2", "2026-12-20", null, null, null)?.id)

    // HOLIDAY exception overrides assignment -> null
    st = engine.upsertException(
      st, hr,
      ScheduleExceptionRecord("ex-hol", tenantA, null, "br-jkt", "2026-12-25", ScheduleExceptionType.HOLIDAY, null, "Natal", true, hr.authUserId),
    ).getOrThrow()
    assertNull(engine.resolveAssignedShift(st, tenantA, "emp-1", "2026-12-25", "team-a", "dept-ops", "br-jkt"))

    // Employee-level TEMPORARY_SHIFT beats branch HOLIDAY exception
    st = engine.upsertException(
      st, hr,
      ScheduleExceptionRecord("ex-emp", tenantA, "emp-1", null, "2026-12-25", ScheduleExceptionType.TEMPORARY_SHIFT, "sh-tmp", "Piket", true, hr.authUserId),
    ).getOrThrow()
    assertEquals("sh-tmp", engine.resolveAssignedShift(st, tenantA, "emp-1", "2026-12-25", "team-a", "dept-ops", "br-jkt")?.id)
  }

  @Test
  fun scenario_f_unauthorized_employee_and_cross_scope_managers_denied() {
    val hr = hrActor()
    val emp = employeeActor()
    val bm = branchManagerActor("br-jkt")
    val dm = deptManagerActor("dept-ops")

    var st = engine.upsertShift(ScheduleDirectoryState(), hr, regularShift()).getOrThrow()

    assertTrue(engine.upsertShift(st, emp, nightShift()).isFailure)
    assertTrue(engine.assignSchedule(st, emp, ScheduleScopeType.EMPLOYEE, "emp-1", "sh-reg", "2026-12-01").isFailure)

    // Branch manager allowed own branch, denied other branch
    assertTrue(engine.assignSchedule(st, bm, ScheduleScopeType.BRANCH, "br-jkt", "sh-reg", "2026-12-01").isSuccess)
    assertTrue(engine.assignSchedule(st, bm, ScheduleScopeType.BRANCH, "br-sby", "sh-reg", "2026-12-01").isFailure)

    // Dept manager allowed own dept, denied other dept
    assertTrue(engine.assignSchedule(st, dm, ScheduleScopeType.DEPARTMENT, "dept-ops", "sh-reg", "2026-12-01").isSuccess)
    assertTrue(engine.assignSchedule(st, dm, ScheduleScopeType.DEPARTMENT, "dept-fin", "sh-reg", "2026-12-01").isFailure)
  }

  // ---- Loop 2: Scenarios A–E, Multi-Break, Timezone, Idempotency ----

  @Test
  fun scenario_a_regular_shift_exact_duration_and_paired_break() {
    val shift = regularShift()
    val emp = employeeActor()
    val inMs = engine.dateTimeToEpochMs("2026-12-21", 8 * 60, "Asia/Jakarta")
    val outMs = engine.dateTimeToEpochMs("2026-12-21", 17 * 60, "Asia/Jakarta")
    val bStart = engine.dateTimeToEpochMs("2026-12-21", 12 * 60, "Asia/Jakarta")
    val bEnd = engine.dateTimeToEpochMs("2026-12-21", 13 * 60, "Asia/Jakarta")

    var st = ScheduleDirectoryState()
    st = engine.recordBreakEvent(st, emp, "rec-1", BreakEventType.START, "brk-s1", serverNowEpochMs = bStart).getOrThrow().first
    st = engine.recordBreakEvent(st, emp, "rec-1", BreakEventType.END, "brk-e1", serverNowEpochMs = bEnd).getOrThrow().first

    val bd = engine.calculateTimeBreakdown(tenantA, emp.employeeId!!, "rec-1", "2026-12-21", shift, inMs, outMs, st.breakEvents)
    assertEquals(540, bd.grossDurationMinutes)
    assertEquals(60, bd.actualBreakMinutes)
    assertEquals(60, bd.deductedBreakMinutes)
    assertEquals(480, bd.netWorkingDurationMinutes)
    assertEquals(480, bd.scheduledWorkingMinutes)
    assertEquals(0, bd.varianceMinutes)
    assertEquals(0, bd.lateMinutes)
    assertEquals(0, bd.earlyDepartureMinutes)
    assertEquals(BreakTrackingStatus.COMPLETED, bd.breakStatus)
    assertFalse(bd.isIncomplete)
    assertEquals("8j 0m", engine.formatDurationMinutes(bd.netWorkingDurationMinutes))
  }

  @Test
  fun scenario_b_overnight_shift_single_work_date_and_zero_negative_duration() {
    val shift = nightShift()
    assertTrue(shift.isOvernight)
    val inMs = engine.dateTimeToEpochMs("2026-12-21", 22 * 60, "Asia/Jakarta")
    val outMs = engine.dateTimeToEpochMs("2026-12-22", 6 * 60, "Asia/Jakarta")

    val officialDate = engine.resolveOfficialWorkDateIso(outMs, "Asia/Jakarta", activeOvernightStartDateIso = "2026-12-21")
    assertEquals("2026-12-21", officialDate)

    val bd = engine.calculateTimeBreakdown(tenantA, "emp-1", "rec-n1", officialDate, shift, inMs, outMs)
    assertTrue(bd.isOvernightShift)
    assertEquals("2026-12-21", bd.workDateIso)
    assertEquals(480, bd.grossDurationMinutes)
    assertEquals(480, bd.netWorkingDurationMinutes)
    assertEquals(0, bd.varianceMinutes)
    assertEquals(0, bd.lateMinutes)
    assertEquals(0, bd.earlyDepartureMinutes)
    assertEquals(BreakTrackingStatus.NO_BREAK, bd.breakStatus)
  }

  @Test
  fun scenario_c_schedule_change_does_not_mutate_past_breakdown() {
    val hr = hrActor()
    val oldShift = regularShift()
    val newShift = nightShift()
    val inMs = engine.dateTimeToEpochMs("2026-12-10", 8 * 60, "Asia/Jakarta")
    val outMs = engine.dateTimeToEpochMs("2026-12-10", 17 * 60, "Asia/Jakarta")
    val pastBreakdown = engine.calculateTimeBreakdown(tenantA, "emp-1", "rec-old", "2026-12-10", oldShift, inMs, outMs)

    var st = engine.upsertShift(ScheduleDirectoryState(), hr, oldShift).getOrThrow()
    st = engine.upsertShift(st, hr, newShift).getOrThrow()
    st = engine.assignSchedule(st, hr, ScheduleScopeType.EMPLOYEE, "emp-1", oldShift.id, "2026-12-01").getOrThrow().first
    st = engine.assignSchedule(st, hr, ScheduleScopeType.EMPLOYEE, "emp-1", newShift.id, "2026-12-15").getOrThrow().first

    // Past date still resolves to oldShift; snapshot breakdown remains immutable
    assertEquals(oldShift.id, engine.resolveAssignedShift(st, tenantA, "emp-1", "2026-12-10")?.id)
    assertEquals(newShift.id, engine.resolveAssignedShift(st, tenantA, "emp-1", "2026-12-15")?.id)
    assertEquals(oldShift.id, pastBreakdown.shiftId)
    assertEquals(540, pastBreakdown.grossDurationMinutes)
  }

  @Test
  fun scenario_d_multi_branch_wib_wita_wit_timezone_conversion() {
    val hr = hrActor()
    val shWib = regularShift("sh-wib", "WIB-08", "Asia/Jakarta")
    val shWita = regularShift("sh-wita", "WITA-08", "Asia/Makassar")
    val shWit = regularShift("sh-wit", "WIT-08", "Asia/Jayapura")

    var st = ScheduleDirectoryState()
    listOf(shWib, shWita, shWit).forEach { st = engine.upsertShift(st, hr, it).getOrThrow() }
    st = engine.assignSchedule(st, hr, ScheduleScopeType.BRANCH, "br-jkt", shWib.id, "2026-12-01").getOrThrow().first
    st = engine.assignSchedule(st, hr, ScheduleScopeType.BRANCH, "br-mks", shWita.id, "2026-12-01").getOrThrow().first
    st = engine.assignSchedule(st, hr, ScheduleScopeType.BRANCH, "br-jyp", shWit.id, "2026-12-01").getOrThrow().first

    val jktStart = engine.dateTimeToEpochMs("2026-12-21", 8 * 60, "Asia/Jakarta")
    val mksStart = engine.dateTimeToEpochMs("2026-12-21", 8 * 60, "Asia/Makassar")
    val jypStart = engine.dateTimeToEpochMs("2026-12-21", 8 * 60, "Asia/Jayapura")

    // Exact 1-hour offsets between Indonesia's three timezones
    assertEquals(60L * 60_000L, jktStart - mksStart)
    assertEquals(60L * 60_000L, mksStart - jypStart)

    assertEquals("WIB", engine.resolveAssignedShift(st, tenantA, "e1", "2026-12-21", branchId = "br-jkt")?.timezoneShortLabel)
    assertEquals("WITA", engine.resolveAssignedShift(st, tenantA, "e2", "2026-12-21", branchId = "br-mks")?.timezoneShortLabel)
    assertEquals("WIT", engine.resolveAssignedShift(st, tenantA, "e3", "2026-12-21", branchId = "br-jyp")?.timezoneShortLabel)

    // 23:30 UTC on 2026-12-20 is already 2026-12-21 in WIB/WITA/WIT
    val lateUtc = engine.dateTimeToEpochMs("2026-12-20", 17 * 60, "Asia/Jakarta")
    assertEquals("2026-12-20", engine.resolveOfficialWorkDateIso(lateUtc, "Asia/Jakarta"))
    val earlyWitUtc = engine.dateTimeToEpochMs("2026-12-21", 0 * 60 + 30, "Asia/Jayapura")
    assertEquals("2026-12-20", engine.resolveOfficialWorkDateIso(earlyWitUtc, "Asia/Jakarta"))
    assertEquals("2026-12-21", engine.resolveOfficialWorkDateIso(earlyWitUtc, "Asia/Jayapura"))
  }

  @Test
  fun scenario_e_incomplete_session_unrecorded_break_flexible_shift_and_idempotency() {
    val emp = employeeActor()
    val shift = regularShift()
    val inMs = engine.dateTimeToEpochMs("2026-12-21", 8 * 60 + 25, "Asia/Jakarta")
    val outMs = engine.dateTimeToEpochMs("2026-12-21", 16 * 60 + 40, "Asia/Jakarta")

    // Incomplete session never fabricates checkout
    val incomplete = engine.calculateTimeBreakdown(tenantA, emp.employeeId!!, "rec-inc", "2026-12-21", shift, inMs, null)
    assertTrue(incomplete.isIncomplete)
    assertNull(incomplete.actualCheckOutEpochMs)
    assertEquals(0, incomplete.netWorkingDurationMinutes)
    assertEquals(25, incomplete.lateMinutes) // > 10+5 tolerance

    // Closed without breaks when policy deducts break -> flagged UNRECORDED
    val unrecorded = engine.calculateTimeBreakdown(tenantA, emp.employeeId!!, "rec-unr", "2026-12-21", shift, inMs, outMs)
    assertEquals(BreakTrackingStatus.UNRECORDED, unrecorded.breakStatus)
    assertEquals(20, unrecorded.earlyDepartureMinutes) // > 5 tolerance

    // Multiple paired breaks + idempotent replay
    var st = ScheduleDirectoryState()
    val e1 = engine.recordBreakEvent(st, emp, "rec-mb", BreakEventType.START, "dup-k1", serverNowEpochMs = inMs + 60 * 60_000L).getOrThrow()
    st = e1.first
    val replay = engine.recordBreakEvent(st, emp, "rec-mb", BreakEventType.START, "dup-k1", serverNowEpochMs = inMs + 65 * 60_000L).getOrThrow()
    assertEquals(e1.second.id, replay.second.id)
    assertEquals(1, replay.first.breakEvents.size)
    st = engine.recordBreakEvent(st, emp, "rec-mb", BreakEventType.END, "k2", serverNowEpochMs = inMs + 80 * 60_000L).getOrThrow().first
    st = engine.recordBreakEvent(st, emp, "rec-mb", BreakEventType.START, "k3", serverNowEpochMs = inMs + 180 * 60_000L).getOrThrow().first
    st = engine.recordBreakEvent(st, emp, "rec-mb", BreakEventType.END, "k4", serverNowEpochMs = inMs + 210 * 60_000L).getOrThrow().first

    val multiBreak = engine.calculateTimeBreakdown(tenantA, emp.employeeId!!, "rec-mb", "2026-12-21", shift, inMs, outMs, st.breakEvents)
    assertEquals(50, multiBreak.actualBreakMinutes)
    assertEquals(50, multiBreak.deductedBreakMinutes)

    // Non-deducted break policy keeps gross as net
    val noDeductShift = shift.copy(deductBreakFromWork = false)
    val noDeduct = engine.calculateTimeBreakdown(tenantA, emp.employeeId!!, "rec-mb", "2026-12-21", noDeductShift, inMs, outMs, st.breakEvents)
    assertEquals(0, noDeduct.deductedBreakMinutes)
    assertEquals(noDeduct.grossDurationMinutes, noDeduct.netWorkingDurationMinutes)

    // Flexible shift ignores late & early departure
    val flexShift = shift.copy(shiftType = ShiftType.FLEXIBLE, workDurationTargetMinutes = 420)
    val flex = engine.calculateTimeBreakdown(tenantA, emp.employeeId!!, "rec-fx", "2026-12-21", flexShift, inMs, outMs)
    assertEquals(0, flex.lateMinutes)
    assertEquals(0, flex.earlyDepartureMinutes)
    assertEquals(420, flex.scheduledWorkingMinutes)
  }

  @Test
  fun repository_reports_blocked_when_unconfigured_and_runs_local_flow() = runBlocking {
    val repo = NexShiftTimeTrackingRepository(configProvider = { SupabaseConfig("", "") })
    assertEquals(AuthBackendMode.BLOCKED_NOT_CONFIGURED, repo.mode)

    val hr = hrActor()
    val emp = employeeActor()
    assertTrue(repo.upsertShift(hr, regularShift()).isSuccess)
    assertEquals(1, repo.listShifts(hr).getOrThrow().size)
    assertTrue(repo.assignSchedule(hr, ScheduleScopeType.EMPLOYEE, emp.employeeId!!, "sh-reg", "2026-12-01").isSuccess)
    assertNotNull(repo.resolveAssignedShift(emp, emp.employeeId!!, "2026-12-21").getOrThrow())
    assertTrue(repo.recordBreak(emp, "rec-1", BreakEventType.START, "rk-1").isSuccess)
    assertTrue(repo.listScheduleHistory(hr).getOrThrow().isNotEmpty())
  }

  // ---- SQL & Edge Gateway Contract Verification (Phases 02A–02D) ----

  @Test
  fun sql_migrations_02a_to_02d_match_live_schema_and_edge_gateway_has_36_actions() {
    val files = listOf(
      "supabase/migrations/20261229_phase02a_attendance_core_engine.sql",
      "supabase/migrations/20261229_phase02b_gps_geofencing_engine.sql",
      "supabase/migrations/20261229_phase02c_selfie_identity_verification.sql",
      "supabase/migrations/20261229_phase02d_shift_time_tracking.sql",
    )
    val badArityRx = Regex("""rpc_check_tenant_permission_v2\s*\(\s*(?:auth\.uid\(\)|v_uid)\s*,""")
    for (rel in files) {
      val sql = resolveRepoFile(rel).readText()
      assertFalse("Must not reference m.auth_user_id in $rel", sql.contains("m.auth_user_id"))
      assertFalse("Must not reference scope_level in $rel", sql.contains("scope_level"))
      assertFalse("Must use 5-arg rpc_check_tenant_permission_v2 without leading uid in $rel", badArityRx.containsMatchIn(sql))
    }

    val sql02d = resolveRepoFile("supabase/migrations/20261229_phase02d_shift_time_tracking.sql").readText()
    assertTrue(sql02d.contains("WITH CHECK (false)"))
    assertTrue(sql02d.contains("FROM PUBLIC, anon"))
    val expectedRpcs = listOf(
      "rpc_upsert_shift_definition",
      "rpc_list_shift_definitions",
      "rpc_upsert_work_schedule",
      "rpc_assign_work_schedule",
      "rpc_resolve_assigned_shift",
      "rpc_upsert_schedule_exception",
      "rpc_record_attendance_break",
      "rpc_reconcile_attendance_time",
      "rpc_list_schedule_history",
    )
    expectedRpcs.forEach { assertTrue("Missing RPC $it", sql02d.contains(it)) }

    val edge = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    val actions = Regex("""case\s+"([a-z0-9_]+)"\s*:""").findAll(edge).map { it.groupValues[1] }.toList()
    assertTrue("Expected at least 36 actions in gateway, found ${actions.size}", actions.size >= 36)
    listOf(
      "upsert_shift_definition",
      "list_shift_definitions",
      "upsert_work_schedule",
      "assign_work_schedule",
      "resolve_assigned_shift",
      "upsert_schedule_exception",
      "record_attendance_break",
      "reconcile_attendance_time",
      "list_schedule_history",
    ).forEach { assertTrue("Missing Edge action $it", it in actions) }
  }
}
