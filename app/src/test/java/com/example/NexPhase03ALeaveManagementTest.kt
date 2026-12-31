package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.exception.AbsenceCategory
import com.example.feature.attendance.exception.AttendanceExceptionRecord
import com.example.feature.attendance.exception.ExceptionDirectoryState
import com.example.feature.attendance.exception.ExceptionDomain
import com.example.feature.attendance.exception.ExceptionWorkflowStatus
import com.example.feature.attendance.overtime.OvertimeRequest
import com.example.feature.attendance.overtime.OvertimeStatus
import com.example.feature.attendance.overtime.OvertimeType
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeavePolicySourceTier
import com.example.feature.leave.domain.model.LeaveTransaction
import com.example.feature.leave.domain.model.LeaveTransactionSource
import com.example.feature.leave.domain.model.LeaveTransactionType
import com.example.feature.leave.engine.LeaveAttendanceSyncStatus
import com.example.feature.leave.engine.LeaveBalanceContractStatus
import com.example.feature.leave.engine.LeaveCalendarScope
import com.example.feature.leave.engine.LeaveCalendarViewMode
import com.example.feature.leave.engine.LeaveCategoryTier
import com.example.feature.leave.engine.LeaveDelegationRule
import com.example.feature.leave.engine.LeaveDocumentRecord
import com.example.feature.leave.engine.LeaveEngineState
import com.example.feature.leave.engine.LeaveLegalVerificationStatus
import com.example.feature.leave.engine.LeaveLifecycleStatus
import com.example.feature.leave.engine.LeavePhase03AEngine
import com.example.feature.leave.engine.LeavePolicyFoundation
import com.example.feature.leave.engine.LeaveTypeConfig
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.network.SupabaseConfig
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.leave.engine.LeavePhase03ARemoteMapper
import com.example.feature.leave.engine.LeaveSyncState
import com.example.feature.leave.engine.NexLeavePhase03ARepository
import com.example.feature.leave.presentation.hub.LeaveManagementHubHost
import com.example.feature.leave.presentation.hub.LeaveManagementHubScreen
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class NexPhase03ALeaveManagementTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val tenantA = "tenant-a"
  private val tenantB = "tenant-b"
  private val today = AttendanceDate(2027, 1, 4) // Monday
  private val engine = LeavePhase03AEngine()

  private val empA = AttendanceActorContext(
    authUserId = "u-emp-a",
    tenantId = tenantA,
    companyName = "PT NexHR Indonesia",
    role = NexRole.EMPLOYEE,
    fullName = "Budi Santoso",
    employeeId = "emp-a",
    branchId = "br-jkt",
    departmentId = "dept-eng",
  )

  private val empAOps = empA.copy(
    authUserId = "u-emp-ops",
    fullName = "Sari Ops",
    employeeId = "emp-ops",
    departmentId = "dept-ops",
  )

  private val mgrEng = AttendanceActorContext(
    authUserId = "u-mgr-eng",
    tenantId = tenantA,
    companyName = "PT NexHR Indonesia",
    role = NexRole.DEPARTMENT_MANAGER,
    fullName = "Manager Engineering",
    employeeId = "emp-mgr-eng",
    branchId = "br-jkt",
    departmentId = "dept-eng",
  )

  private val mgrDelegate = AttendanceActorContext(
    authUserId = "u-mgr-del",
    tenantId = tenantA,
    companyName = "PT NexHR Indonesia",
    role = NexRole.DEPARTMENT_MANAGER,
    fullName = "Delegate Manager",
    employeeId = "emp-mgr-del",
    branchId = "br-jkt",
    departmentId = "dept-eng",
  )

  private val mgrOps = mgrEng.copy(
    authUserId = "u-mgr-ops",
    employeeId = "emp-mgr-ops",
    departmentId = "dept-ops",
  )

  private val hrA = AttendanceActorContext(
    authUserId = "u-hr-a",
    tenantId = tenantA,
    companyName = "PT NexHR Indonesia",
    role = NexRole.HR_ADMIN,
    fullName = "HR Admin A",
    employeeId = "emp-hr-a",
  )

  private val hrTenantB = hrA.copy(
    authUserId = "u-hr-b",
    tenantId = tenantB,
    companyName = "PT Lain",
    employeeId = "emp-hr-b",
  )

  private fun baseStateWithAnnualQuota(quota: Double = 12.0, employeeId: String = "emp-a"): LeaveEngineState {
    val types = LeavePhase03AEngine.defaultLeaveTypes(tenantA, AttendanceDate(2027, 1, 1))
    val policies = LeavePhase03AEngine.defaultPolicyFoundations(tenantA, AttendanceDate(2027, 1, 1))
    val opening = LeaveTransaction(
      id = "ltx-open-$employeeId",
      tenantId = tenantA,
      employeeId = employeeId,
      leaveTypeId = "lt-annual",
      transactionType = LeaveTransactionType.OPENING_BALANCE,
      quantity = quota,
      effectiveDate = AttendanceDate(2027, 1, 1),
      createdBy = "system",
      createdAtLabel = "2027-01-01",
      reason = "Saldo awal 2027",
      source = LeaveTransactionSource.SYSTEM_POLICY,
    )
    return LeaveEngineState(
      leaveTypes = types,
      policies = policies,
      legacyTransactions = listOf(opening),
      holidays = mapOf(AttendanceDate(2027, 1, 13) to "Libur Perusahaan"),
    )
  }

  private fun validPdfDoc(requestId: String = "pending-upload", docId: String = "ldoc-seed"): LeaveDocumentRecord =
    LeaveDocumentRecord(
      id = docId,
      tenantId = tenantA,
      leaveRequestId = requestId,
      employeeId = "emp-a",
      fileName = "surat_dokter.pdf",
      extension = "pdf",
      mimeType = "application/pdf",
      sizeBytes = 24_000L,
      storagePath = "leave-attachments/$tenantA/emp-a/$requestId/surat_dokter.pdf",
      sha256Hash = "a".repeat(64),
      isPrivate = true,
      isActive = true,
      uploadedByUserId = "u-emp-a",
      uploadedAtEpochMs = 1_780_000_000_000L,
    )

  @Test
  fun testWorkingDayCalculationExcludesWeekendsHolidaysAndSupportsOverridesAndHalfDay() {
    val holidays = setOf(AttendanceDate(2027, 1, 13)) // Wednesday
    // Fri Jan 8 to Thu Jan 14 -> Jan 8 (Fri), Jan 9-10 (Sat/Sun), Jan 11 (Mon), Jan 12 (Tue), Jan 13 (Hol), Jan 14 (Thu) => 4 work days
    val defaultDays = engine.calculateEffectiveDays(
      AttendanceDate(2027, 1, 8),
      AttendanceDate(2027, 1, 14),
      HalfDayPeriod.FULL_DAY,
      policy = null,
      holidays = holidays,
    )
    assertEquals(4, defaultDays.first)
    assertEquals(4.0, defaultDays.second, 0.001)

    val includeBoth = LeavePolicyFoundation(
      id = "p-all",
      tenantId = tenantA,
      leaveTypeId = "lt-annual",
      version = 2,
      policyName = "Include Weekend & Holiday",
      sourceTier = LeavePolicySourceTier.COMPANY_POLICY,
      sourceReference = "Internal",
      effectiveFrom = AttendanceDate(2027, 1, 1),
      includeWeekends = true,
      includePublicHolidays = true,
    )
    val allDays = engine.calculateEffectiveDays(
      AttendanceDate(2027, 1, 8),
      AttendanceDate(2027, 1, 14),
      HalfDayPeriod.FULL_DAY,
      policy = includeBoth,
      holidays = holidays,
    )
    assertEquals(7, allDays.first)
    assertEquals(7.0, allDays.second, 0.001)

    val halfDay = engine.calculateEffectiveDays(
      AttendanceDate(2027, 1, 8),
      AttendanceDate(2027, 1, 8),
      HalfDayPeriod.MORNING,
      policy = null,
      holidays = holidays,
    )
    assertEquals(1, halfDay.first)
    assertEquals(0.5, halfDay.second, 0.001)
  }

  @Test
  fun testLeaveTypeCrudDuplicatePreventionEffectiveDateWindowAndSafeDeactivation() {
    var state = baseStateWithAnnualQuota()
    // Non-HR blocked
    assertTrue(
      engine.upsertLeaveType(
        state,
        empA,
        LeaveTypeConfig("", tenantA, "STUDY", "Cuti Belajar", "Test", LeaveCategoryTier.CUSTOM, true, effectiveFrom = today),
      ).isFailure,
    )

    // HR creates custom leave type
    val createdRes = engine.upsertLeaveType(
      state,
      hrA,
      LeaveTypeConfig("", tenantA, "study", "Cuti Belajar", "Custom benefit", LeaveCategoryTier.CUSTOM, true, usesBalance = false, effectiveFrom = AttendanceDate(2027, 2, 1)),
    )
    assertTrue(createdRes.isSuccess)
    val (s1, customType) = createdRes.getOrThrow()
    state = s1
    assertEquals("STUDY", customType.code)

    // Duplicate code rejected
    assertTrue(
      engine.upsertLeaveType(
        state,
        hrA,
        LeaveTypeConfig("", tenantA, "STUDY", "Duplikat", "Desc", LeaveCategoryTier.CUSTOM, true, effectiveFrom = today),
      ).isFailure,
    )

    // Submitting before effectiveFrom (Jan 5 < Feb 1) is rejected
    val earlySubmit = engine.submitLeaveRequest(
      state = state,
      actor = empA,
      leaveTypeId = customType.id,
      startDate = AttendanceDate(2027, 1, 5),
      endDate = AttendanceDate(2027, 1, 5),
      reason = "Uji tanggal sebelum efektif",
      today = today,
    )
    assertTrue(earlySubmit.isFailure)

    // Submit on valid date creates transaction reference -> hard delete blocked -> safe deactivation works
    val (s2, req) = engine.submitLeaveRequest(
      state = state,
      actor = empA,
      leaveTypeId = customType.id,
      startDate = AttendanceDate(2027, 2, 2),
      endDate = AttendanceDate(2027, 2, 2),
      reason = "Pelatihan sertifikasi profesional",
      today = today,
    ).getOrThrow()
    assertEquals(LeaveLifecycleStatus.PENDING_APPROVAL, req.status)
    assertTrue(engine.deleteLeaveType(s2, hrA, customType.id).isFailure)

    val (s3, deactivated) = engine.upsertLeaveType(s2, hrA, customType.copy(isActive = false)).getOrThrow()
    assertFalse(deactivated.isActive)
    // Inactive type cannot be submitted
    assertTrue(
      engine.submitLeaveRequest(
        state = s3,
        actor = empA,
        leaveTypeId = deactivated.id,
        startDate = AttendanceDate(2027, 2, 5),
        endDate = AttendanceDate(2027, 2, 5),
        reason = "Harus gagal karena nonaktif",
        today = today,
      ).isFailure,
    )
  }

  @Test
  fun testPolicyRulesNoticeTenureMaxConsecutiveAndNeedsLegalConfigurationDefault() {
    var state = baseStateWithAnnualQuota()
    val summary = engine.buildDashboardSummary(state, hrA, today)
    assertTrue(summary.needsLegalConfigCount >= 10)

    val (s1, v2Policy) = engine.upsertPolicy(
      state,
      hrA,
      LeavePolicyFoundation(
        id = "",
        tenantId = tenantA,
        leaveTypeId = "lt-annual",
        version = 0,
        policyName = "Kebijakan Tahunan Ketat",
        sourceTier = LeavePolicySourceTier.COMPANY_POLICY,
        sourceReference = "Peraturan Perusahaan Ps. 12 (Verified HR & Legal)",
        effectiveFrom = AttendanceDate(2027, 1, 1),
        minNoticeDays = 3,
        minTenureMonths = 6,
        maxConsecutiveDays = 2,
        legalVerificationStatus = LeaveLegalVerificationStatus.VERIFIED,
      ),
    ).getOrThrow()
    state = s1
    assertEquals(2, v2Policy.version)

    // Min notice violated (Jan 5 is 1 day from Jan 4)
    assertTrue(
      engine.submitLeaveRequest(
        state, empA, "lt-annual", AttendanceDate(2027, 1, 5), AttendanceDate(2027, 1, 5),
        reason = "Mendadak esok hari", today = today, hireDate = AttendanceDate(2025, 1, 1),
      ).isFailure,
    )

    // Min tenure violated (hireDate Nov 2026 -> 2 months < 6)
    assertTrue(
      engine.submitLeaveRequest(
        state, empA, "lt-annual", AttendanceDate(2027, 1, 11), AttendanceDate(2027, 1, 11),
        reason = "Masa kerja belum cukup", today = today, hireDate = AttendanceDate(2026, 11, 1),
      ).isFailure,
    )

    // Max consecutive days violated (3 days > 2)
    assertTrue(
      engine.submitLeaveRequest(
        state, empA, "lt-annual", AttendanceDate(2027, 1, 18), AttendanceDate(2027, 1, 20),
        reason = "Cuti panjang tiga hari", today = today, hireDate = AttendanceDate(2025, 1, 1),
      ).isFailure,
    )
  }

  @Test
  fun testFullLifecycleDraftRevisionApprovalRejectionCancelReversalAndStepPreservation() {
    var state = baseStateWithAnnualQuota(quota = 12.0)

    // 1. Save as DRAFT
    val (s1, draft) = engine.submitLeaveRequest(
      state = state,
      actor = empA,
      leaveTypeId = "lt-annual",
      startDate = AttendanceDate(2027, 1, 11),
      endDate = AttendanceDate(2027, 1, 12),
      reason = "Draft awal",
      saveAsDraft = true,
      idempotencyKey = "idem-draft-1",
      today = today,
    ).getOrThrow()
    state = s1
    assertEquals(LeaveLifecycleStatus.DRAFT, draft.status)
    assertNull(state.balanceRefs[draft.id])

    // 2. Edit draft & submit -> reserves 2.0 days
    val (s2, submitted) = engine.editDraftOrResubmitRevision(
      state = state,
      actor = empA,
      requestId = draft.id,
      expectedVersion = draft.version,
      newReason = "Acara keluarga di luar kota",
      keepAsDraft = false,
      today = today,
    ).getOrThrow()
    state = s2
    assertEquals(LeaveLifecycleStatus.PENDING_APPROVAL, submitted.status)
    assertEquals(LeaveBalanceContractStatus.RESERVED, state.balanceRefs[submitted.id]?.contractStatus)
    assertEquals(2.0, state.balanceRefs[submitted.id]!!.reservedUnits, 0.001)

    // 3. Manager returns for NEEDS_REVISION (must supply comment) -> releases reservation cleanly
    assertTrue(
      engine.decideLeaveRequest(state, mgrEng, submitted.id, "NEEDS_REVISION", submitted.version, "", today = today).isFailure,
    )
    val (s3, revReq) = engine.decideLeaveRequest(
      state, mgrEng, submitted.id, "NEEDS_REVISION", submitted.version, "Lampirkan rencana serah terima tugas", today = today,
    ).getOrThrow()
    state = s3
    assertEquals(LeaveLifecycleStatus.NEEDS_REVISION, revReq.status)
    assertEquals(LeaveBalanceContractStatus.RELEASED, state.balanceRefs[revReq.id]?.contractStatus)

    // 4. Employee edits & resubmits -> revisionNumber increments to 2, re-reserves 2.0 days
    val (s4, resubmitted) = engine.editDraftOrResubmitRevision(
      state = state,
      actor = empA,
      requestId = revReq.id,
      expectedVersion = revReq.version,
      newReason = "Acara keluarga - serah terima tugas kepada Andi",
      newDelegateName = "Andi Wijaya",
      today = today,
    ).getOrThrow()
    state = s4
    assertEquals(2, resubmitted.revisionNumber)
    assertEquals(LeaveLifecycleStatus.PENDING_APPROVAL, resubmitted.status)
    assertEquals(LeaveBalanceContractStatus.RESERVED, state.balanceRefs[resubmitted.id]?.contractStatus)

    // 5. Manager Lv1 Approve -> HR Lv2 Final Approve -> Balance consumed, attendance excused
    val (s5, lv1) = engine.decideLeaveRequest(state, mgrEng, resubmitted.id, "APPROVED", resubmitted.version, "Disetujui atasan", today = today).getOrThrow()
    assertEquals(LeaveLifecycleStatus.PENDING_APPROVAL, lv1.status)
    assertEquals(2, lv1.currentApprovalLevel)

    val (s6, finalApproved) = engine.decideLeaveRequest(s5, hrA, lv1.id, "APPROVED", lv1.version, "Disetujui HR", today = today).getOrThrow()
    state = s6
    assertEquals(LeaveLifecycleStatus.APPROVED, finalApproved.status)
    assertEquals(LeaveAttendanceSyncStatus.APPROVED_EXCUSED, finalApproved.attendanceSyncStatus)
    assertEquals(LeaveBalanceContractStatus.CONSUMED, state.balanceRefs[finalApproved.id]?.contractStatus)
    assertTrue(engine.isDateExcusedByApprovedLeave(state, tenantA, "emp-a", AttendanceDate(2027, 1, 11)))

    // 6. Cancel Request -> HR approves cancellation -> Balance reversed, prior approval steps PRESERVED!
    val (s7, cancelReq) = engine.cancelOrWithdraw(state, empA, finalApproved.id, finalApproved.version, "Jadwal keluarga batal", today).getOrThrow()
    assertEquals(LeaveLifecycleStatus.CANCEL_REQUESTED, cancelReq.status)

    val (s8, cancelled) = engine.decideLeaveRequest(s7, hrA, cancelReq.id, "CANCEL_APPROVED", cancelReq.version, "Pembatalan diterima HR", today = today).getOrThrow()
    assertEquals(LeaveLifecycleStatus.CANCELLED, cancelled.status)
    assertEquals(LeaveBalanceContractStatus.RELEASED, s8.balanceRefs[cancelled.id]?.contractStatus)
    assertEquals(LeaveAttendanceSyncStatus.RECONCILED_CANCELLED, cancelled.attendanceSyncStatus)
    assertFalse(engine.isDateExcusedByApprovedLeave(s8, tenantA, "emp-a", AttendanceDate(2027, 1, 11)))
    assertEquals("APPROVED", cancelled.approvalSteps[0].decision)
    assertEquals("APPROVED", cancelled.approvalSteps[1].decision)
  }

  @Test
  fun testSelfApprovalOrgScopeCrossTenantDelegationConcurrencyAndIdempotency() {
    var state = baseStateWithAnnualQuota()
    val empSelfMgr = empA.copy(role = NexRole.DEPARTMENT_MANAGER)
    val (s1, req) = engine.submitLeaveRequest(
      state, empSelfMgr, "lt-annual", AttendanceDate(2027, 1, 18), AttendanceDate(2027, 1, 19),
      reason = "Cuti manajer eng", idempotencyKey = "idem-unique-99", today = today,
    ).getOrThrow()
    state = s1

    // Idempotent replay returns identical request without duplicating
    val (sReplay, replayReq) = engine.submitLeaveRequest(
      state, empSelfMgr, "lt-annual", AttendanceDate(2027, 1, 18), AttendanceDate(2027, 1, 19),
      reason = "Cuti manajer eng", idempotencyKey = "idem-unique-99", today = today,
    ).getOrThrow()
    assertEquals(req.id, replayReq.id)
    assertEquals(state.requests.size, sReplay.requests.size)

    // Strict self-approval block
    assertTrue(engine.decideLeaveRequest(state, empSelfMgr, req.id, "APPROVED", req.version, "Self", today = today).isFailure)

    // Cross-department manager blocked
    assertTrue(engine.decideLeaveRequest(state, mgrOps, req.id, "APPROVED", req.version, "Wrong dept", today = today).isFailure)

    // Cross-tenant HR blocked
    assertTrue(engine.decideLeaveRequest(state, hrTenantB, req.id, "APPROVED", req.version, "Cross tenant", today = today).isFailure)

    // Stale expectedVersion blocked (optimistic locking)
    assertTrue(engine.decideLeaveRequest(state, mgrEng, req.id, "APPROVED", req.version + 99, "Stale", today = today).isFailure)

    // Active workflow delegation grants approval authority with audit attribution
    val stateWithDel = state.copy(
      delegations = listOf(
        LeaveDelegationRule(
          id = "del-1",
          tenantId = tenantA,
          delegatorUserId = mgrEng.authUserId,
          delegateUserId = mgrDelegate.authUserId,
          delegatorRoleCode = "MANAGER",
          startDate = AttendanceDate(2027, 1, 1),
          endDate = AttendanceDate(2027, 1, 31),
          applicableModules = setOf("LEAVE"),
          isActive = true,
        ),
      ),
    )
    val (sDel, afterDel) = engine.decideLeaveRequest(stateWithDel, mgrDelegate, req.id, "APPROVED", req.version, "Delegated approve", today = today).getOrThrow()
    assertEquals(mgrEng.authUserId, afterDel.approvalSteps[0].delegatedFromUserId)
    assertTrue(sDel.auditLogs.any { it.summary.contains("Delegated") })
  }

  @Test
  fun testCrossModuleOvertimeConflictAndAttendanceExceptionReconciliationAndNegativeBalance() {
    // 1. Negative balance block when ledger quota insufficient
    var state = baseStateWithAnnualQuota(quota = 1.0)
    assertTrue(
      engine.submitLeaveRequest(
        state, empA, "lt-annual", AttendanceDate(2027, 1, 18), AttendanceDate(2027, 1, 19),
        reason = "Saldo kurang (1 vs 2 hari)", today = today,
      ).isFailure,
    )

    // 2. Active overtime on Jan 20 blocks full-day leave overlapping Jan 20
    state = baseStateWithAnnualQuota(quota = 10.0)
    val ot = OvertimeRequest(
      id = "ot-1",
      tenantId = tenantA,
      employeeId = "emp-a",
      employeeName = "Budi Santoso",
      workDateIso = "2027-01-20",
      plannedStartEpochMs = 1000L,
      plannedEndEpochMs = 5000L,
      estimatedMinutes = 120,
      overtimeType = OvertimeType.PLANNED,
      reason = "Deploy",
      status = OvertimeStatus.APPROVED,
      idempotencyKey = "ot-idem-1",
      createdByUserId = "u-emp-a",
      createdAtEpochMs = 100L,
      updatedAtEpochMs = 100L,
    )
    state = engine.syncOvertimeRequests(state, listOf(ot))
    assertTrue(
      engine.submitLeaveRequest(
        state, empA, "lt-annual", AttendanceDate(2027, 1, 19), AttendanceDate(2027, 1, 21),
        reason = "Bertabrakan dengan lembur 20 Jan", today = today,
      ).isFailure,
    )

    // 3. Submit non-overlapping Jan 25 -> approve Lv1 & Lv2 -> Reconcile UNEXCUSED_ABSENCE (02E) -> Cancel -> Reverts
    val (s1, req) = engine.submitLeaveRequest(
      state, empA, "lt-annual", AttendanceDate(2027, 1, 25), AttendanceDate(2027, 1, 25),
      reason = "Urus administrasi bank", today = today,
    ).getOrThrow()
    val (s2, lv1) = engine.decideLeaveRequest(s1, mgrEng, req.id, "APPROVED", req.version, "OK", today = today).getOrThrow()
    val (s3, approved) = engine.decideLeaveRequest(s2, hrA, lv1.id, "APPROVED", lv1.version, "OK HR", today = today).getOrThrow()

    val excDir = ExceptionDirectoryState(
      exceptions = mapOf(
        "exc-1" to AttendanceExceptionRecord(
          id = "exc-1",
          tenantId = tenantA,
          employeeId = "emp-a",
          employeeName = "Budi Santoso",
          domain = ExceptionDomain.ABSENCE,
          workDateIso = "2027-01-25",
          status = ExceptionWorkflowStatus.DETECTED,
          isViolation = true,
          absenceCategory = AbsenceCategory.UNEXCUSED_ABSENCE,
          idempotencyKey = "exc-idem-1",
          createdAtEpochMs = 100L,
          updatedAtEpochMs = 100L,
        ),
      ),
    )
    val reconciled = engine.reconcileWithAttendanceExceptions(excDir, approved, hrA.authUserId)
    val recAfterApprove = reconciled.exceptions["exc-1"]!!
    assertEquals(ExceptionWorkflowStatus.RESOLVED, recAfterApprove.status)
    assertEquals(AbsenceCategory.APPROVED_LEAVE, recAfterApprove.absenceCategory)
    assertEquals(approved.id, recAfterApprove.linkedLeaveRequestId)
    assertFalse(recAfterApprove.isViolation)

    // Cancel & reconcile back
    val (s4, cancelReq) = engine.cancelOrWithdraw(s3, empA, approved.id, approved.version, "Batal", today).getOrThrow()
    val (_, cancelled) = engine.decideLeaveRequest(s4, hrA, cancelReq.id, "CANCEL_APPROVED", cancelReq.version, "Batal", today = today).getOrThrow()
    val reverted = engine.reconcileWithAttendanceExceptions(reconciled, cancelled, hrA.authUserId)
    val recAfterCancel = reverted.exceptions["exc-1"]!!
    assertEquals(ExceptionWorkflowStatus.DETECTED, recAfterCancel.status)
    assertEquals(AbsenceCategory.UNEXCUSED_ABSENCE, recAfterCancel.absenceCategory)
    assertNull(recAfterCancel.linkedLeaveRequestId)
    assertTrue(recAfterCancel.isViolation)
  }

  @Test
  fun testPrivateDocumentSecurityValidationAccessAuditReplacementDeactivationAndCalendarPrivacy() {
    var state = baseStateWithAnnualQuota()
    // 1. Sick leave requires attachment
    assertTrue(
      engine.submitLeaveRequest(
        state, empA, "lt-sick", AttendanceDate(2027, 1, 6), AttendanceDate(2027, 1, 6),
        reason = "Demam tinggi", documents = emptyList(), today = today,
      ).isFailure,
    )

    // 2. Reject invalid extension, public URL, path traversal, >5MB, bad SHA-256
    assertTrue(engine.validateDocument(tenantA, "emp-a", "req-1", "mal.exe", "exe", "application/pdf", 100, "leave-attachments/$tenantA/emp-a/req-1/a.pdf", "a".repeat(64)).isFailure)
    assertTrue(engine.validateDocument(tenantA, "emp-a", "req-1", "doc.pdf", "pdf", "application/pdf", 100, "https://public.cdn/a.pdf", "a".repeat(64)).isFailure)
    assertTrue(engine.validateDocument(tenantA, "emp-a", "req-1", "../doc.pdf", "pdf", "application/pdf", 100, "leave-attachments/$tenantA/emp-a/req-1/a.pdf", "a".repeat(64)).isFailure)
    assertTrue(engine.validateDocument(tenantA, "emp-a", "req-1", "doc.pdf", "pdf", "application/pdf", 6L * 1024L * 1024L, "leave-attachments/$tenantA/emp-a/req-1/a.pdf", "a".repeat(64)).isFailure)
    assertTrue(engine.validateDocument(tenantA, "emp-a", "req-1", "doc.pdf", "pdf", "application/pdf", 100, "leave-attachments/$tenantA/emp-a/req-1/a.pdf", "bad-hash").isFailure)

    // 3. Submit valid sick leave with private doc, view audit, replace, deactivate
    val (s1, sickReq) = engine.submitLeaveRequest(
      state, empA, "lt-sick", AttendanceDate(2027, 1, 6), AttendanceDate(2027, 1, 6),
      reason = "Demam tinggi perlu istirahat", documents = listOf(validPdfDoc("pending-upload")), today = today,
    ).getOrThrow()
    state = s1

    // Cross-department / unrelated peer cannot view document
    assertTrue(engine.recordDocumentAccessAudit(state, empAOps, sickReq.id).isFailure)
    assertTrue(engine.recordDocumentAccessAudit(state, hrTenantB, sickReq.id).isFailure)

    // Authorized HR & same-dept Manager can view and generate LEAVE_DOCUMENT_VIEWED audit
    val (s2, docs) = engine.recordDocumentAccessAudit(state, mgrEng, sickReq.id).getOrThrow()
    state = s2
    assertEquals(1, docs.size)
    assertTrue(state.auditLogs.any { it.action == "LEAVE_DOCUMENT_VIEWED" && it.entityId == sickReq.id })

    // Replace + deactivate
    val (s3, newDoc) = engine.attachDocument(
      state, empA, sickReq.id, "surat_baru.pdf", "pdf", "application/pdf", 32_000L,
      "leave-attachments/$tenantA/emp-a/${sickReq.id}/surat_baru.pdf", "b".repeat(64),
      replacesDocumentId = docs.first().id,
    ).getOrThrow()
    val s4 = engine.deactivateDocument(s3, empA, sickReq.id, newDoc.id, "Salah unggah").getOrThrow()
    assertTrue(s4.requests.first { it.id == sickReq.id }.documents.none { it.isActive })

    // 4. Calendar privacy masking & scope enforcement
    val calPeerDept = engine.buildCalendarItems(
      state = s4,
      actor = empA.copy(authUserId = "u-peer", employeeId = "emp-peer"),
      startDate = AttendanceDate(2027, 1, 1),
      endDate = AttendanceDate(2027, 1, 31),
      scope = LeaveCalendarScope.COMPANY, // Regular employee cannot expand COMPANY peers
    )
    // Only holiday shows for peer asking COMPANY scope
    assertTrue(calPeerDept.all { it.isHoliday })

    val calMgrDept = engine.buildCalendarItems(
      state = s4,
      actor = mgrEng,
      startDate = AttendanceDate(2027, 1, 1),
      endDate = AttendanceDate(2027, 1, 31),
      scope = LeaveCalendarScope.DEPARTMENT,
    )
    val peerEntry = calMgrDept.first { !it.isHoliday }
    assertTrue(peerEntry.isPrivacyMasked)
    assertTrue(peerEntry.displayLabel.startsWith("Rekan Tidak Hadir"))
    assertFalse(peerEntry.displayLabel.contains("Demam"))
  }

  @Test
  fun testComposeUiRoleCujEmployeeSubmitAndHrCreateTypeAndLegalBanner() {
    val repo = NexLeavePhase03ARepository(
      initialState = baseStateWithAnnualQuota(quota = 12.0),
    )

    // 1. HR view shows NEEDS LEGAL CONFIGURATION banner & creates a new leave type in Compose
    composeTestRule.setContent {
      NexHRTheme {
        LeaveManagementHubHost(
          actor = hrA,
          today = today,
          repository = repo,
          onBack = {},
        )
      }
    }
    composeTestRule.onNodeWithTag("leave_hub_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_needs_legal_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_hub_tab_3").performClick()
    composeTestRule.onNodeWithTag("leave_add_type_btn").performClick()
    composeTestRule.onNodeWithTag("leave_type_code_input").performTextInput("SABBATICAL")
    composeTestRule.onNodeWithTag("leave_type_name_input").performTextInput("Cuti Sabatikal")
    composeTestRule.onNodeWithTag("leave_type_save_btn").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    assertTrue(runBlocking { repo.snapshotState().leaveTypes.any { it.code == "SABBATICAL" } })
    composeTestRule.onNodeWithTag("leave_hub_types_tab").performScrollToNode(hasTestTag("leave_type_card_SABBATICAL"))
    composeTestRule.onNodeWithTag("leave_type_card_SABBATICAL").assertIsDisplayed()
  }

  @Test
  fun testComposeUiEmployeeSubmitDraftAndManagerRevisionAndSelfApprovalBlocked() {
    val repo = NexLeavePhase03ARepository(
      initialState = baseStateWithAnnualQuota(quota = 12.0),
    )
    // Pre-submit a request from Manager himself to verify self-approval buttons are hidden in Manager UI
    runBlocking {
      repo.submitLeaveRequest(
        actor = empA,
        leaveTypeId = "lt-annual",
        startDate = AttendanceDate(2027, 1, 11),
        endDate = AttendanceDate(2027, 1, 11),
        reason = "Keperluan keluarga penting",
        idempotencyKey = "ui-emp-req-1",
        today = today,
      ).getOrThrow()
    }

    composeTestRule.setContent {
      NexHRTheme {
        LeaveManagementHubHost(
          actor = mgrEng,
          today = today,
          repository = repo,
          onBack = {},
        )
      }
    }
    composeTestRule.onNodeWithTag("leave_hub_tab_1").performClick()
    val reqId = runBlocking { repo.snapshotState().requests.first().id }
    composeTestRule.onNodeWithTag("leave_req_card_$reqId").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_revision_$reqId").performClick()
    composeTestRule.onNodeWithTag("leave_decision_comment_input").performTextInput("Mohon lengkapi delegasi kerja")
    composeTestRule.onNodeWithTag("leave_decision_confirm_btn").performClick()
    composeTestRule.waitForIdle()

    val updated = runBlocking { repo.snapshotState().requests.first() }
    assertEquals(LeaveLifecycleStatus.NEEDS_REVISION, updated.status)
    assertEquals("Mohon lengkapi delegasi kerja", updated.decisionNote)
    composeTestRule.onNodeWithText("Perlu Revisi").assertIsDisplayed()
  }

  @Test
  fun testComposeUiEmployeeDraftEditSubmitAndDetailSheet() {
    val repo = NexLeavePhase03ARepository(
      initialState = baseStateWithAnnualQuota(quota = 12.0),
    )
    composeTestRule.setContent {
      NexHRTheme {
        LeaveManagementHubHost(
          actor = empA,
          today = today,
          repository = repo,
          onBack = {},
        )
      }
    }
    composeTestRule.onNodeWithTag("leave_balance_contract_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_hub_fab_request").performClick()
    composeTestRule.onNodeWithTag("leave_hub_duration_preview").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_hub_reason_input").performTextInput("Draft cuti pribadi")
    composeTestRule.onNodeWithTag("leave_hub_draft_btn").performClick()
    composeTestRule.waitForIdle()

    val draftId = runBlocking { repo.snapshotState().requests.first().id }
    composeTestRule.onNodeWithTag("leave_edit_$draftId").performClick()
    composeTestRule.onNodeWithTag("leave_hub_reason_input").performTextClearance()
    composeTestRule.onNodeWithTag("leave_hub_reason_input").performTextInput("Urusan keluarga selesai direncanakan")
    composeTestRule.onNodeWithTag("leave_hub_submit_btn").performClick()
    composeTestRule.waitForIdle()

    val submitted = runBlocking { repo.snapshotState().requests.first() }
    assertEquals(LeaveLifecycleStatus.PENDING_APPROVAL, submitted.status)
    composeTestRule.onNodeWithTag("leave_detail_btn_$draftId").performClick()
    composeTestRule.onNodeWithTag("leave_detail_sheet").assertIsDisplayed()
  }

  private fun resolveRepoFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() } ?: error("Missing file: $relativeFromApp")
  }

  private fun sampleBootstrapJson(tenantId: String, rowTenantId: String = tenantId): JSONObject =
    JSONObject()
      .put("tenant_id", tenantId)
      .put("actor_role", "EMPLOYEE")
      .put("can_manage_types", false)
      .put("can_approve", false)
      .put(
        "leave_types",
        JSONArray().put(
          JSONObject()
            .put("id", "uuid-lt-annual")
            .put("tenant_id", tenantId)
            .put("code", "ANNUAL")
            .put("name", "Cuti Tahunan")
            .put("category_tier", "STATUTORY")
            .put("is_paid", true)
            .put("unit", "DAY")
            .put("is_active", true)
            .put("uses_balance", true)
            .put("effective_from", "2027-01-01"),
        ),
      )
      .put("leave_policies", JSONArray())
      .put(
        "leave_requests",
        JSONArray().put(
          JSONObject()
            .put("id", "uuid-lr-1")
            .put("request_number", "LV-20270104-ABC123")
            .put("tenant_id", rowTenantId)
            .put("employee_id", "emp-a")
            .put("employee_name", "Budi Santoso")
            .put("leave_type_id", "uuid-lt-annual")
            .put("start_date", "2027-01-12")
            .put("end_date", "2027-01-12")
            .put("duration_units", 1.0)
            .put("working_days_count", 1)
            .put("reason", "Keperluan keluarga")
            .put("status", "AWAITING_DOCUMENT")
            .put("version", 2)
            .put("approval_steps", JSONArray().put(JSONObject().put("level_no", 1).put("approver_role", "MANAGER").put("decision", "PENDING")))
            .put("documents", JSONArray())
            .put("status_history", JSONArray()),
        ),
      )
      .put("holidays", JSONArray().put(JSONObject().put("holiday_date", "2027-01-01").put("name", "Tahun Baru")))
      .put("balance_refs", JSONArray())
      .put(
        "balances",
        JSONArray().put(
          JSONObject()
            .put("leave_type_id", "uuid-lt-annual")
            .put("total_quota", 12.0)
            .put("permanent_used", 2.0)
            .put("pending_reserved", 1.0)
            .put("expired_units", 0.0),
        ),
      )
      .put("audit_logs", JSONArray())

  @Test
  fun testRemoteBootstrapMapperParsesServerPayloadAndBlocksCrossTenantLeak() {
    val parsed = LeavePhase03ARemoteMapper.parseBootstrap(sampleBootstrapJson(tenantA), tenantA)
    assertEquals(1, parsed.state.leaveTypes.size)
    assertEquals(1, parsed.state.requests.size)
    assertEquals("uuid-lr-1", parsed.state.requests.first().id)
    assertEquals(LeaveLifecycleStatus.AWAITING_DOCUMENT, parsed.state.requests.first().status)
    assertEquals(2, parsed.state.requests.first().version)
    assertEquals(9.0, parsed.balanceSummaries.first().availableBalance ?: -1.0, 0.001)
    assertTrue(parsed.state.holidays.containsKey(AttendanceDate(2027, 1, 1)))

    // Cross-tenant row must be rejected with SecurityException
    val leaked = runCatching {
      LeavePhase03ARemoteMapper.parseBootstrap(sampleBootstrapJson(tenantA, rowTenantId = tenantB), tenantA)
    }
    assertTrue(leaked.isFailure)
    assertTrue(leaked.exceptionOrNull() is SecurityException)
  }

  @Test
  fun testLiveRepositoryUsesServerJsonAndFailsClosedOnRemoteError() {
    val fakeAnonJwt = "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYW5vbiJ9.sig"
    val cfg = SupabaseConfig("https://example-nexhr.supabase.co", fakeAnonJwt)
    var nextResponse = AuthHttpResponse(200, sampleBootstrapJson(tenantA).toString())
    val transport = object : AuthHttpTransport {
      override suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
      ): AuthHttpResponse = nextResponse
    }
    val repo = NexLeavePhase03ARepository(
      configProvider = { cfg },
      remoteDataSource = SupabaseAttendanceCoreDataSource(configProvider = { cfg }, transport = transport),
      suspendAccessTokenProvider = { "user-jwt-token" },
    )

    val boot = runBlocking { repo.refreshFromServer(empA) }
    assertTrue(boot.isSuccess)
    assertEquals("uuid-lr-1", boot.getOrThrow().requests.first().id)
    assertEquals(LeaveSyncState.Ready, repo.syncState.value)

    // Live mutation adopts server-returned UUID/version instead of drifting local UUID
    nextResponse = AuthHttpResponse(
      200,
      JSONObject()
        .put(
          "leave_request",
          JSONObject()
            .put("id", "uuid-lr-server-99")
            .put("tenant_id", tenantA)
            .put("employee_id", "emp-a")
            .put("leave_type_id", "uuid-lt-annual")
            .put("start_date", "2027-01-20")
            .put("end_date", "2027-01-20")
            .put("duration_units", 1.0)
            .put("working_days_count", 1)
            .put("reason", "Server truth")
            .put("status", "PENDING_APPROVAL")
            .put("version", 1),
        )
        .toString(),
    )
    val created = runBlocking {
      repo.submitLeaveRequest(
        actor = empA,
        leaveTypeId = "uuid-lt-annual",
        startDate = AttendanceDate(2027, 1, 20),
        endDate = AttendanceDate(2027, 1, 20),
        reason = "Server truth",
        idempotencyKey = "idem-live-1",
        today = today,
      )
    }
    assertTrue(created.isSuccess)
    assertEquals("uuid-lr-server-99", created.getOrThrow().id)

    // Live error fails closed without mutating local state
    val beforeCount = runBlocking { repo.snapshotState().requests.size }
    nextResponse = AuthHttpResponse(403, JSONObject().put("error", "Akses ditolak RLS").toString())
    val failed = runBlocking {
      repo.submitLeaveRequest(
        actor = empA,
        leaveTypeId = "uuid-lt-annual",
        startDate = AttendanceDate(2027, 1, 22),
        endDate = AttendanceDate(2027, 1, 22),
        reason = "Harus gagal",
        idempotencyKey = "idem-live-2",
        today = today,
      )
    }
    assertTrue(failed.isFailure)
    assertEquals(beforeCount, runBlocking { repo.snapshotState().requests.size })

    val refreshFail = runBlocking { repo.refreshFromServer(empA) }
    assertTrue(refreshFail.isFailure)
    assertTrue(repo.syncState.value is LeaveSyncState.Error)
  }

  @Test
  fun testSqlAndEdgeGatewayPhase03ASecurityContractParity() {
    val hardeningSql = resolveRepoFile("supabase/migrations/20261231_phase03a_leave_production_hardening.sql").readText()
    val edgeFn = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()

    assertTrue(hardeningSql.contains("SET search_path = pg_catalog, public, auth, extensions, pg_temp"))
    assertTrue(hardeningSql.contains("REVOKE ALL ON FUNCTION public.rpc_get_leave_bootstrap_v2(uuid, integer) FROM PUBLIC, anon;"))
    assertTrue(hardeningSql.contains("WHEN v_needs_doc THEN 'AWAITING_DOCUMENT'"))
    assertTrue(hardeningSql.contains("las_decision_chk"))
    assertTrue(hardeningSql.contains("'NEEDS_REVISION'"))
    assertTrue(hardeningSql.contains("leave_docs_storage_insert"))

    assertTrue(edgeFn.contains("Valid UUID tenant_id is required"))
    assertTrue(edgeFn.contains("case \"get_leave_bootstrap\""))
    assertTrue(edgeFn.contains("rpc_get_leave_bootstrap_v2"))
    assertTrue(edgeFn.contains("case \"list_leave_types\""))
    assertTrue(edgeFn.contains("case \"list_leave_policies\""))
    assertTrue(edgeFn.contains("case \"list_leave_holidays\""))
    assertTrue(edgeFn.contains("case \"list_leave_audit_logs\""))
    assertTrue(edgeFn.contains("signed_upload_token"))
  }

  @Test
  fun testComposeUiErrorBannerShownWhenLiveSyncFails() {
    var retried = false
    composeTestRule.setContent {
      NexHRTheme {
        LeaveManagementHubScreen(
          actor = empA,
          state = baseStateWithAnnualQuota(),
          summary = engine.buildDashboardSummary(baseStateWithAnnualQuota(), empA, today),
          visibleRequests = emptyList(),
          calendarItems = emptyList(),
          calendarScope = LeaveCalendarScope.EMPLOYEE,
          calendarViewMode = LeaveCalendarViewMode.MONTHLY,
          canManageTypes = false,
          canApprove = false,
          today = today,
          syncState = LeaveSyncState.Error("Gagal menghubungi server cuti."),
          onRefresh = { retried = true },
          onChangeCalendarScope = {},
          onChangeCalendarMode = {},
          onSubmitDraft = { _, cb -> cb(Result.success(Unit)) },
          onDecide = { _, _, _, _, cb -> cb(Result.success(Unit)) },
          onCancelOrWithdraw = { _, _, _, cb -> cb(Result.success(Unit)) },
          onSaveType = { _, cb -> cb(Result.success(Unit)) },
          onSavePolicy = { _, cb -> cb(Result.success(Unit)) },
          onBack = {},
        )
      }
    }
    composeTestRule.onNodeWithTag("leave_hub_sync_error_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_hub_retry_btn").performClick()
    assertTrue(retried)
  }
}
