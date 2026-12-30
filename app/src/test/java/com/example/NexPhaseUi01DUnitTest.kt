package com.example

import com.example.core.database.InMemoryOfflineSyncQueue
import com.example.core.network.AttendanceCorrectionDto
import com.example.core.network.AttendanceRecordDto
import com.example.core.network.OvertimeRequestDto
import com.example.core.network.ShiftDto
import com.example.core.network.toDomain
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.domain.ApprovalStatus
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceCorrectionType
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceDayBadgeStatus
import com.example.feature.attendance.domain.AttendanceOverviewStatus
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.domain.CorrectionValidationResult
import com.example.feature.attendance.domain.OvertimePolicy
import com.example.feature.attendance.domain.OvertimeValidationResult
import com.example.feature.attendance.domain.PendingOperation
import com.example.feature.attendance.domain.PendingOperationType
import com.example.feature.attendance.domain.ShiftAssignment
import com.example.feature.attendance.domain.SyncStatus
import com.example.feature.dashboard.domain.AttendanceStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhaseUi01DUnitTest {

  @Test
  fun overnight_shift_duration_and_net_minutes_calculate_across_midnight() {
    val night = AttendancePreviewSeed.shiftMalamOvernight
    assertTrue(night.isOvernight)
    assertEquals(480, AttendanceTimeCalculator.calculateShiftGrossMinutes(night))
    assertEquals(420, AttendanceTimeCalculator.calculateShiftNetMinutes(night))
    assertEquals("7j 0m", AttendanceTimeCalculator.formatDuration(420))
    assertEquals(
      483,
      AttendanceTimeCalculator.calculateDurationMinutes(
        start = AttendanceClockTime(22, 2),
        end = AttendanceClockTime(6, 5),
        crossesMidnight = true,
      ),
    )
  }

  @Test
  fun lateness_respects_grace_period_and_overnight_shift() {
    val pagi = AttendancePreviewSeed.shiftPagi // 09:00, grace 5m
    assertEquals(0, AttendanceTimeCalculator.calculateLateMinutes(AttendanceClockTime(9, 4), pagi))
    assertEquals(14, AttendanceTimeCalculator.calculateLateMinutes(AttendanceClockTime(9, 14), pagi))

    val flex = AttendancePreviewSeed.shiftFleksibel
    assertEquals(0, AttendanceTimeCalculator.calculateLateMinutes(AttendanceClockTime(10, 30), flex))

    val night = AttendancePreviewSeed.shiftMalamOvernight // 22:00, grace 10m
    assertEquals(0, AttendanceTimeCalculator.calculateLateMinutes(AttendanceClockTime(22, 5), night))
    assertEquals(135, AttendanceTimeCalculator.calculateLateMinutes(AttendanceClockTime(0, 15), night))
  }

  @Test
  fun overview_status_resolves_all_domain_states() {
    assertEquals(
      AttendanceOverviewStatus.BELUM_ABSEN,
      AttendanceTimeCalculator.resolveOverviewStatus(AttendanceStatus.NOT_CHECKED_IN),
    )
    assertEquals(
      AttendanceOverviewStatus.SEDANG_BEKERJA,
      AttendanceTimeCalculator.resolveOverviewStatus(AttendanceStatus.CHECKED_IN),
    )
    assertEquals(
      AttendanceOverviewStatus.TERLAMBAT,
      AttendanceTimeCalculator.resolveOverviewStatus(AttendanceStatus.CHECKED_IN, lateMinutes = 12),
    )
    assertEquals(
      AttendanceOverviewStatus.SUDAH_CHECK_OUT,
      AttendanceTimeCalculator.resolveOverviewStatus(AttendanceStatus.CHECKED_OUT),
    )
    assertEquals(
      AttendanceOverviewStatus.CUTI,
      AttendanceTimeCalculator.resolveOverviewStatus(
        AttendanceStatus.NOT_CHECKED_IN,
        todayBadge = AttendanceDayBadgeStatus.LEAVE,
      ),
    )
    assertEquals(
      AttendanceOverviewStatus.IZIN,
      AttendanceTimeCalculator.resolveOverviewStatus(
        AttendanceStatus.NOT_CHECKED_IN,
        todayBadge = AttendanceDayBadgeStatus.PERMIT,
      ),
    )
    assertEquals(
      AttendanceOverviewStatus.LIBUR,
      AttendanceTimeCalculator.resolveOverviewStatus(
        AttendanceStatus.NOT_CHECKED_IN,
        todayBadge = AttendanceDayBadgeStatus.NATIONAL_HOLIDAY,
      ),
    )
    assertEquals(
      AttendanceOverviewStatus.PENDING_VERIFICATION,
      AttendanceTimeCalculator.resolveOverviewStatus(AttendanceStatus.PENDING_VERIFICATION),
    )
    assertEquals(
      AttendanceOverviewStatus.PERLU_KOREKSI,
      AttendanceTimeCalculator.resolveOverviewStatus(
        AttendanceStatus.NOT_CHECKED_IN,
        todayBadge = AttendanceDayBadgeStatus.NEEDS_CORRECTION,
      ),
    )
  }

  @Test
  fun calendar_month_navigation_and_grid_mapping_handle_year_rollover_and_leap_years() {
    assertEquals(2027 to 1, AttendanceTimeCalculator.nextMonth(2026, 12))
    assertEquals(2026 to 12, AttendanceTimeCalculator.previousMonth(2027, 1))
    assertEquals(29, AttendanceTimeCalculator.daysInMonth(2024, 2))
    assertEquals(28, AttendanceTimeCalculator.daysInMonth(2026, 2))

    val assignments = AttendancePreviewSeed.buildAssignmentsForMonth(2026, 12)
    val grid =
      AttendanceTimeCalculator.buildCalendarMonthGrid(
        year = 2026,
        month = 12,
        today = AttendanceDate(2026, 12, 27),
        assignments = assignments,
        history = AttendancePreviewSeed.initialHistory,
      )
    assertTrue(grid.size == 35 || grid.size == 42)
    assertEquals(1, grid.count { it.isToday })
    val christmas = grid.first { it.inCurrentMonth && it.date.day == 25 }
    assertTrue(christmas.isHoliday)
    assertEquals(AttendanceDayBadgeStatus.NATIONAL_HOLIDAY, christmas.markerStatus)
    val overnightDay = grid.first { it.inCurrentMonth && it.date.day == 18 }
    assertTrue(overnightDay.isOvernightShift)
  }

  @Test
  fun overtime_validation_enforces_duration_conflict_and_policy_limits() {
    val policy = OvertimePolicy(minMinutesPerRequest = 30, maxMinutesPerDay = 240, maxMinutesPerMonth = 600)
    val regularShift =
      ShiftAssignment(
        id = "sa-1",
        tenantId = "t1",
        employeeId = "e1",
        date = AttendanceDate(2026, 12, 28),
        shift = AttendancePreviewSeed.shiftPagi,
        workplaceName = "Jakarta HQ",
      )

    // Invalid: end before start without crossesMidnight
    val invOrder =
      AttendanceTimeCalculator.validateOvertimeRequest(
        date = AttendanceDate(2026, 12, 28),
        startTimeRaw = "22:00",
        endTimeRaw = "00:30",
        crossesMidnight = false,
        reason = "Deploy rilis",
        workDone = "Checklist rilis",
        policy = policy,
        shiftOnDate = regularShift,
        currentMonthApprovedAndPendingMinutes = 0,
      )
    assertTrue(invOrder is OvertimeValidationResult.Invalid)

    // Valid: crosses midnight
    val validOvernight =
      AttendanceTimeCalculator.validateOvertimeRequest(
        date = AttendanceDate(2026, 12, 28),
        startTimeRaw = "22:00",
        endTimeRaw = "00:30",
        crossesMidnight = true,
        reason = "Deploy rilis",
        workDone = "Checklist rilis",
        policy = policy,
        shiftOnDate = regularShift,
        currentMonthApprovedAndPendingMinutes = 0,
      )
    assertTrue(validOvernight is OvertimeValidationResult.Valid)
    assertEquals(150, (validOvernight as OvertimeValidationResult.Valid).durationMinutes)

    // Invalid: overlaps shift 09:00-17:30
    val overlap =
      AttendanceTimeCalculator.validateOvertimeRequest(
        date = AttendanceDate(2026, 12, 28),
        startTimeRaw = "16:00",
        endTimeRaw = "18:30",
        crossesMidnight = false,
        reason = "Rapat produk",
        workDone = "Dokumentasi",
        policy = policy,
        shiftOnDate = regularShift,
        currentMonthApprovedAndPendingMinutes = 0,
      )
    assertTrue(overlap is OvertimeValidationResult.Invalid)

    // Invalid: exceeds monthly policy cap
    val monthlyCap =
      AttendanceTimeCalculator.validateOvertimeRequest(
        date = AttendanceDate(2026, 12, 28),
        startTimeRaw = "18:00",
        endTimeRaw = "20:00",
        crossesMidnight = false,
        reason = "Finalisasi QA",
        workDone = "Regression test",
        policy = policy,
        shiftOnDate = regularShift,
        currentMonthApprovedAndPendingMinutes = 540,
      )
    assertTrue(monthlyCap is OvertimeValidationResult.Invalid)
  }

  @Test
  fun correction_validation_and_approval_transition_guards_work() {
    val invalidClock =
      AttendanceTimeCalculator.validateCorrectionRequest(
        date = AttendanceDate(2026, 12, 17),
        type = AttendanceCorrectionType.FORGOT_CHECK_OUT,
        expectedTimeRaw = "25:99",
        reason = "Ponsel kehabisan baterai saat pulang",
      )
    assertTrue(invalidClock is CorrectionValidationResult.Invalid)

    val validLocation =
      AttendanceTimeCalculator.validateCorrectionRequest(
        date = AttendanceDate(2026, 12, 17),
        type = AttendanceCorrectionType.LOCATION_ISSUE,
        expectedTimeRaw = "",
        reason = "GPS melompat di basement parkir kantor",
      )
    assertTrue(validLocation is CorrectionValidationResult.Valid)

    val holidayGuard =
      AttendanceTimeCalculator.validateCorrectionRequest(
        date = AttendanceDate(2026, 12, 25),
        type = AttendanceCorrectionType.WRONG_CHECK_IN_TIME,
        expectedTimeRaw = "09:00",
        reason = "Cek koreksi jam masuk saat libur",
        existingRecordStatus = AttendanceDayBadgeStatus.NATIONAL_HOLIDAY,
      )
    assertTrue(holidayGuard is CorrectionValidationResult.Invalid)

    // Approval workflow guards
    assertFalse(
      AttendanceTimeCalculator.canTransitionApproval(
        from = ApprovalStatus.PENDING_APPROVAL,
        to = ApprovalStatus.APPROVED,
        isSelfApprover = true,
      )
    )
    assertTrue(
      AttendanceTimeCalculator.canTransitionApproval(
        from = ApprovalStatus.PENDING_APPROVAL,
        to = ApprovalStatus.CANCELLED,
        isSelfApprover = true,
      )
    )
    assertFalse(
      AttendanceTimeCalculator.canTransitionApproval(
        from = ApprovalStatus.APPROVED,
        to = ApprovalStatus.CANCELLED,
        isSelfApprover = false,
      )
    )
  }

  @Test
  fun offline_sync_queue_deduplicates_idempotency_and_applies_backoff() = runTest {
    val queue = InMemoryOfflineSyncQueue()
    val op =
      PendingOperation(
        idempotencyKey = "idem-001",
        tenantId = "t1",
        operationType = PendingOperationType.OVERTIME_SUBMIT,
        payloadSummary = "Lembur 27 Des",
        deviceTimestampMs = 1000L,
        maxRetries = 2,
      )
    queue.enqueue(op)
    queue.enqueue(op.copy(payloadSummary = "Duplicate payload"))
    assertEquals(1, queue.getPendingOperations().size)
    assertEquals("Lembur 27 Des", queue.getPendingOperations().first().payloadSummary)

    val failed1 = queue.markFailed("idem-001", "timeout")!!
    assertEquals(SyncStatus.FAILED, failed1.status)
    assertEquals(1, failed1.retryCount)
    assertNotNull(queue.computeNextRetryDelayMs(failed1))

    val failed2 = queue.markFailed("idem-001", "still offline")!!
    assertEquals(2, failed2.retryCount)
    assertNull(queue.computeNextRetryDelayMs(failed2))

    val synced = queue.markSynced("idem-001", serverReceivedAtMs = 9999L)!!
    assertEquals(SyncStatus.SYNCED, synced.status)
    assertEquals(0, queue.getPendingOperations().size)
  }

  @Test
  fun supabase_dto_mappers_preserve_tenant_and_overnight_fields() {
    val shift =
      ShiftDto(
        id = "s-1",
        tenant_id = "t-1",
        name = "Shift Malam",
        shift_type = "LINTAS_HARI",
        start_time = "22:00",
        end_time = "06:00",
        is_overnight = true,
      ).toDomain()
    assertTrue(shift.isOvernight)
    assertEquals("22:00", shift.startTime.format())

    val rec =
      AttendanceRecordDto(
        id = "r-1",
        tenant_id = "t-1",
        employee_id = "e-1",
        work_date = "2026-12-24",
        check_in_time = "08:52",
        check_out_time = "17:34",
        duration_minutes = 522,
        workplace_name = "Jakarta HQ",
        shift_name = "Reguler",
        status = "PRESENT",
      ).toDomain()
    assertNotNull(rec)
    assertEquals(AttendanceDayBadgeStatus.PRESENT, rec!!.status)
    assertFalse(rec.isPreviewData)

    val ot =
      OvertimeRequestDto(
        id = "ot-1",
        tenant_id = "t-1",
        employee_id = "e-1",
        overtime_date = "2026-12-24",
        start_time = "18:00",
        end_time = "20:00",
        duration_minutes = 120,
        reason = "Release",
        work_done = "Testing",
        approval_status = "PENDING_APPROVAL",
        submitted_at_label = "24 Des",
        approver_name = "Siti",
      ).toDomain()
    assertNotNull(ot)
    assertEquals(ApprovalStatus.PENDING_APPROVAL, ot!!.status)

    val cor =
      AttendanceCorrectionDto(
        id = "c-1",
        tenant_id = "t-1",
        employee_id = "e-1",
        target_date = "2026-12-17",
        correction_type = "FORGOT_CHECK_OUT",
        recorded_time_label = "--:--",
        expected_time_label = "17:35",
        reason = "Lupa absen pulang",
        approval_status = "APPROVED",
        submitted_at_label = "18 Des",
        approver_name = "Dina",
      ).toDomain()
    assertNotNull(cor)
    assertEquals(AttendanceCorrectionType.FORGOT_CHECK_OUT, cor!!.type)
    assertEquals(ApprovalStatus.APPROVED, cor.status)
  }
}
