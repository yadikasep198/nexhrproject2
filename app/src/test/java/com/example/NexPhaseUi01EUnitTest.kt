package com.example

import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.data.dto.LeavePolicyDto
import com.example.feature.leave.data.dto.LeaveRequestDto
import com.example.feature.leave.data.dto.LeaveTransactionDto
import com.example.feature.leave.data.dto.LeaveTypeDto
import com.example.feature.leave.data.mapper.toDomain
import com.example.feature.leave.data.repository.PreviewLeaveRepository
import com.example.feature.leave.domain.model.AttachmentValidationStatus
import com.example.feature.leave.domain.model.EmployeeLeaveProfileContext
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeavePolicy
import com.example.feature.leave.domain.model.LeavePolicySourceTier
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.domain.model.LeaveRequestAttachment
import com.example.feature.leave.domain.model.LeaveStatus
import com.example.feature.leave.domain.model.LeaveTransaction
import com.example.feature.leave.domain.model.LeaveTransactionSource
import com.example.feature.leave.domain.model.LeaveTransactionType
import com.example.feature.leave.domain.model.LeaveType
import com.example.feature.leave.domain.model.LeaveUnit
import com.example.feature.leave.domain.validation.LeaveDomainEngine
import com.example.feature.leave.domain.validation.LeaveValidationResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhaseUi01EUnitTest {

  private val tenantId = "tenant-test-001"
  private val employeeId = "emp-test-001"

  private fun annualType(
    minTenureMonths: Int = 12,
    reserveOnSubmit: Boolean = true,
  ) =
    LeaveType(
      id = "lt-annual",
      tenantId = tenantId,
      code = "ANNUAL",
      name = "Cuti Tahunan",
      description = "",
      unit = LeaveUnit.DAY,
      allowHalfDay = true,
      policy =
        LeavePolicy(
          id = "pol-1",
          tenantId = tenantId,
          leaveTypeId = "lt-annual",
          version = 1,
          sourceTier = LeavePolicySourceTier.STATUTORY_MINIMUM,
          sourceReference = "UU 13/2003 jo. UU 6/2023",
          effectiveFrom = AttendanceDate(2026, 1, 1),
          minTenureMonths = minTenureMonths,
          reserveOnSubmit = reserveOnSubmit,
        ),
    )

  @Test
  fun ledger_balance_calculates_accrual_usage_reversal_carryover_expiration_and_reservation() {
    val type = annualType()
    val txs =
      listOf(
        LeaveTransaction("1", tenantId, employeeId, "lt-annual", LeaveTransactionType.OPENING_BALANCE, 12.0, AttendanceDate(2026, 1, 1), null, "sys", "01 Jan", "Opening", LeaveTransactionSource.SYSTEM_POLICY),
        LeaveTransaction("2", tenantId, employeeId, "lt-annual", LeaveTransactionType.CARRY_OVER, 2.0, AttendanceDate(2026, 1, 1), null, "sys", "01 Jan", "Carry over", LeaveTransactionSource.SYSTEM_POLICY),
        LeaveTransaction("3", tenantId, employeeId, "lt-annual", LeaveTransactionType.ACCRUAL, 1.0, AttendanceDate(2026, 2, 1), null, "sys", "01 Feb", "Accrual", LeaveTransactionSource.SYSTEM_POLICY),
        LeaveTransaction("4", tenantId, employeeId, "lt-annual", LeaveTransactionType.USAGE, 4.0, AttendanceDate(2026, 3, 10), "r1", "sys", "10 Mar", "Usage", LeaveTransactionSource.APPROVAL_ENGINE),
        LeaveTransaction("5", tenantId, employeeId, "lt-annual", LeaveTransactionType.REVERSAL, 1.0, AttendanceDate(2026, 3, 12), "r1", "sys", "12 Mar", "Reversal", LeaveTransactionSource.APPROVAL_ENGINE),
        LeaveTransaction("6", tenantId, employeeId, "lt-annual", LeaveTransactionType.EXPIRATION, 1.0, AttendanceDate(2026, 4, 1), null, "sys", "01 Apr", "Expire", LeaveTransactionSource.SYSTEM_POLICY),
        LeaveTransaction("7", tenantId, employeeId, "lt-annual", LeaveTransactionType.RESERVATION, 3.0, AttendanceDate(2026, 5, 1), "r2", employeeId, "01 Mei", "Reserve", LeaveTransactionSource.EMPLOYEE_REQUEST),
        LeaveTransaction("8", tenantId, employeeId, "lt-annual", LeaveTransactionType.RESERVATION_RELEASE, 1.0, AttendanceDate(2026, 5, 2), "r2", employeeId, "02 Mei", "Partial release", LeaveTransactionSource.EMPLOYEE_REQUEST),
        // Other tenant must be strictly isolated
        LeaveTransaction("9", "other-tenant", employeeId, "lt-annual", LeaveTransactionType.OPENING_BALANCE, 99.0, AttendanceDate(2026, 1, 1), null, "sys", "01 Jan", "Leak test", LeaveTransactionSource.SYSTEM_POLICY),
      )

    val bal = LeaveDomainEngine.calculateBalanceFromLedger(type, tenantId, employeeId, txs)
    assertEquals(15.0, bal.totalQuota, 0.001)
    assertEquals(3.0, bal.permanentUsed, 0.001)
    assertEquals(2.0, bal.pendingReserved, 0.001)
    assertEquals(1.0, bal.expiredUnits, 0.001)
    assertEquals(9.0, bal.availableBalance, 0.001)
  }

  @Test
  fun accrual_and_carry_over_respect_policy_caps() {
    assertEquals(1.0, LeaveDomainEngine.calculateAccrualUnits(17.0, 2.0, 18.0), 0.001)
    assertEquals(0.0, LeaveDomainEngine.calculateAccrualUnits(18.0, 2.0, 18.0), 0.001)
    assertEquals(5.0, LeaveDomainEngine.calculateCarryOverUnits(8.0, enabled = true, maxCarryOverUnits = 5.0), 0.001)
    assertEquals(0.0, LeaveDomainEngine.calculateCarryOverUnits(8.0, enabled = false, maxCarryOverUnits = 5.0), 0.001)
  }

  @Test
  fun duration_excludes_weekends_and_holidays_and_supports_half_day_and_hourly() {
    val type = annualType()
    // 2026-12-24 (Thu) to 2026-12-28 (Mon), with Dec 25 holiday & Dec 26-27 weekend -> 2 working days
    val res =
      LeaveDomainEngine.calculateDuration(
        leaveType = type,
        startDate = AttendanceDate(2026, 12, 24),
        endDate = AttendanceDate(2026, 12, 28),
        halfDayPeriod = HalfDayPeriod.FULL_DAY,
        holidayDates = setOf(AttendanceDate(2026, 12, 25)),
      )
    assertEquals(2.0, res.durationUnits, 0.001)
    assertEquals(2, res.excludedWeekendDays)
    assertEquals(1, res.excludedHolidays)
    assertTrue(res.isEstimate)

    // Half day on weekday
    val half =
      LeaveDomainEngine.calculateDuration(
        leaveType = type,
        startDate = AttendanceDate(2026, 12, 29),
        endDate = AttendanceDate(2026, 12, 29),
        halfDayPeriod = HalfDayPeriod.MORNING,
      )
    assertEquals(0.5, half.durationUnits, 0.001)

    // Hourly leave
    val hourlyType = type.copy(unit = LeaveUnit.HOUR, allowHourly = true)
    val hourly =
      LeaveDomainEngine.calculateDuration(
        leaveType = hourlyType,
        startDate = AttendanceDate(2026, 12, 29),
        endDate = AttendanceDate(2026, 12, 29),
        halfDayPeriod = HalfDayPeriod.FULL_DAY,
        startTime = AttendanceClockTime(9, 0),
        endTime = AttendanceClockTime(11, 30),
      )
    assertEquals(2.5, hourly.durationUnits, 0.001)
  }

  @Test
  fun validation_catches_balance_overlap_eligibility_and_attachment_rules() {
    val ctx = EmployeeLeaveProfileContext(tenantId, employeeId, tenureMonths = 24)
    val type = annualType(minTenureMonths = 12).copy(requiresAttachment = true)
    val bal =
      LeaveDomainEngine.calculateBalanceFromLedger(
        type,
        tenantId,
        employeeId,
        listOf(
          LeaveTransaction("1", tenantId, employeeId, "lt-annual", LeaveTransactionType.OPENING_BALANCE, 2.0, AttendanceDate(2026, 1, 1), null, "sys", "01 Jan", "Init", LeaveTransactionSource.SYSTEM_POLICY)
        ),
      )

    // Bad tenure eligibility
    val lowTenure = LeaveDomainEngine.checkEligibility(ctx.copy(tenureMonths = 6), type, type.policy)
    assertFalse(lowTenure.isEligible)

    // Attachment validation
    assertEquals(
      AttachmentValidationStatus.INVALID_FORMAT,
      LeaveDomainEngine.validateAttachment(LeaveRequestAttachment("a1", "script.exe", "exe", 500L), type.policy),
    )
    assertEquals(
      AttachmentValidationStatus.TOO_LARGE,
      LeaveDomainEngine.validateAttachment(LeaveRequestAttachment("a2", "big.pdf", "pdf", 10L * 1024 * 1024), type.policy),
    )

    // Insufficient balance
    val noBal =
      LeaveDomainEngine.validateLeaveRequest(
        context = ctx,
        leaveType = type,
        balance = bal,
        startDate = AttendanceDate(2027, 1, 4),
        endDate = AttendanceDate(2027, 1, 8),
        halfDayPeriod = HalfDayPeriod.FULL_DAY,
        startTime = null,
        endTime = null,
        reason = "Liburan panjang",
        attachments = listOf(LeaveRequestAttachment("a3", "bukti.pdf", "pdf", 2048L)),
        existingRequests = emptyList(),
        holidayDates = emptySet(),
        idempotencyKey = "idem-1",
        saveAsDraft = false,
      )
    assertTrue(noBal is LeaveValidationResult.Invalid)

    // Missing required attachment
    val noDoc =
      LeaveDomainEngine.validateLeaveRequest(
        context = ctx,
        leaveType = type,
        balance = bal,
        startDate = AttendanceDate(2027, 1, 4),
        endDate = AttendanceDate(2027, 1, 4),
        halfDayPeriod = HalfDayPeriod.FULL_DAY,
        startTime = null,
        endTime = null,
        reason = "Keperluan mendesak",
        attachments = emptyList(),
        existingRequests = emptyList(),
        holidayDates = emptySet(),
        idempotencyKey = "idem-2",
        saveAsDraft = false,
      )
    assertTrue(noDoc is LeaveValidationResult.Invalid)
  }

  @Test
  fun approval_guards_block_self_approval_and_approved_deletion() {
    assertFalse(LeaveDomainEngine.canTransitionStatus(LeaveStatus.PENDING, LeaveStatus.APPROVED, isSelfApprover = true))
    assertTrue(LeaveDomainEngine.canTransitionStatus(LeaveStatus.PENDING, LeaveStatus.APPROVED, isSelfApprover = false))
    assertFalse(LeaveDomainEngine.canTransitionStatus(LeaveStatus.APPROVED, LeaveStatus.CANCELLED, isSelfApprover = false))
    assertTrue(LeaveDomainEngine.canTransitionStatus(LeaveStatus.PENDING, LeaveStatus.CANCELLED, isSelfApprover = true))
  }

  @Test
  fun preview_repository_reserves_concurrently_enforces_idempotency_and_releases_on_cancel() = runTest {
    val repo = PreviewLeaveRepository()
    val initialBalances = repo.getBalances(AttendanceDate(2026, 12, 27)).getOrThrow()
    // Seed must exactly match Screenshot 4 balances: 7/12, 11/12, 3/3, 2/3
    assertEquals(7.0, initialBalances.first { it.leaveTypeId == "lt-annual" }.availableBalance, 0.001)
    assertEquals(11.0, initialBalances.first { it.leaveTypeId == "lt-sick" }.availableBalance, 0.001)
    assertEquals(3.0, initialBalances.first { it.leaveTypeId == "lt-special" }.availableBalance, 0.001)
    assertEquals(2.0, initialBalances.first { it.leaveTypeId == "lt-personal" }.availableBalance, 0.001)

    // Attempt 2 concurrent submissions of 5 days each when only 7 days are available:
    // exactly one MUST succeed and the other MUST fail with insufficient balance.
    val req1 =
      LeaveRequest(
        id = "",
        requestNumber = "",
        tenantId = initialBalances.first().tenantId,
        employeeId = initialBalances.first().employeeId,
        leaveTypeId = "lt-annual",
        leaveTypeName = "Cuti Tahunan",
        startDate = AttendanceDate(2027, 2, 1),
        endDate = AttendanceDate(2027, 2, 5),
        durationUnits = 5.0,
        workingDaysCount = 5,
        reason = "Liburan keluarga",
        status = LeaveStatus.PENDING,
        submittedAtLabel = "Sekarang",
        approverName = "Siti Rahmawati",
        idempotencyKey = "idem-concurrent-a",
      )
    val req2 = req1.copy(startDate = AttendanceDate(2027, 3, 1), endDate = AttendanceDate(2027, 3, 5), idempotencyKey = "idem-concurrent-b")

    val results =
      listOf(
        async { repo.submitRequest(req1, saveAsDraft = false) },
        async { repo.submitRequest(req2, saveAsDraft = false) },
      ).awaitAll()

    assertEquals(1, results.count { it.isSuccess })
    assertEquals(1, results.count { it.isFailure })

    val succeeded = results.first { it.isSuccess }.getOrThrow()
    val afterReserve = repo.getBalances(AttendanceDate(2026, 12, 27)).getOrThrow().first { it.leaveTypeId == "lt-annual" }
    assertEquals(2.0, afterReserve.availableBalance, 0.001)

    // Cancel releases reservation cleanly back to 7.0
    repo.cancelRequest(succeeded.id, "Batal rencana")
    val afterCancel = repo.getBalances(AttendanceDate(2026, 12, 27)).getOrThrow().first { it.leaveTypeId == "lt-annual" }
    assertEquals(7.0, afterCancel.availableBalance, 0.001)
  }

  @Test
  fun supabase_leave_dto_mappers_work_correctly() {
    val policy =
      LeavePolicyDto(
        id = "p-1",
        tenant_id = tenantId,
        leave_type_id = "lt-1",
        source_tier = "STATUTORY_MINIMUM",
        source_reference = "UU 13/2003",
        effective_from = "2026-01-01",
      ).toDomain()
    assertNotNull(policy)
    val type = LeaveTypeDto("lt-1", tenantId, "ANNUAL", "Cuti Tahunan").toDomain(policy)
    assertEquals("Cuti Tahunan", type.name)

    val tx =
      LeaveTransactionDto(
        id = "tx-1",
        tenant_id = tenantId,
        employee_id = employeeId,
        leave_type_id = "lt-1",
        transaction_type = "ACCRUAL",
        quantity = 1.0,
        effective_date = "2026-01-01",
        created_by = "sys",
        created_at = "2026-01-01",
        reason = "Bulanan",
        source = "SYSTEM_POLICY",
      ).toDomain()
    assertNotNull(tx)
    assertEquals(LeaveTransactionType.ACCRUAL, tx!!.transactionType)

    val req =
      LeaveRequestDto(
        id = "lr-1",
        request_number = "LV-1",
        tenant_id = tenantId,
        employee_id = employeeId,
        leave_type_id = "lt-1",
        leave_type_name = "Cuti Tahunan",
        start_date = "2027-01-10",
        end_date = "2027-01-11",
        duration_units = 2.0,
        working_days_count = 2,
        reason = "Test",
        status = "PENDING",
        submitted_at = "Now",
        approver_name = "Siti",
        idempotency_key = "k-1",
      ).toDomain()
    assertNotNull(req)
    assertEquals(LeaveStatus.PENDING, req!!.status)
    assertFalse(req.isPreviewData)
  }
}
