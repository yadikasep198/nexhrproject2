package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.geofence.GeofenceBoundaryState
import com.example.feature.attendance.geofence.GeofenceDecision
import com.example.feature.attendance.geofence.GeofenceEvaluationResult
import com.example.feature.attendance.geofence.GpsConfidenceLevel
import com.example.feature.attendance.geofence.RiskLevel
import com.example.feature.attendance.geofence.SmartGeofenceResult
import com.example.feature.attendance.geofence.SpoofingRiskEvaluation
import com.example.feature.attendance.overtime.BudgetScopeType
import com.example.feature.attendance.overtime.NexOvertimeRepository
import com.example.feature.attendance.overtime.OvertimeApprovalConfig
import com.example.feature.attendance.overtime.OvertimeBudgetConfig
import com.example.feature.attendance.overtime.OvertimeCalculationEngine
import com.example.feature.attendance.overtime.OvertimeCalculationRule
import com.example.feature.attendance.overtime.OvertimeCalculationStatus
import com.example.feature.attendance.overtime.OvertimeCoreEngine
import com.example.feature.attendance.overtime.OvertimeDashboardScreen
import com.example.feature.attendance.overtime.OvertimeDirectoryState
import com.example.feature.attendance.overtime.OvertimePayrollStatus
import com.example.feature.attendance.overtime.OvertimeRoundingPolicy
import com.example.feature.attendance.overtime.OvertimeStatus
import com.example.feature.attendance.overtime.OvertimeType
import com.example.feature.attendance.overtime.WorkSystemType
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollFrequency
import com.example.feature.payroll.core.domain.PayrollPeriod
import com.example.feature.payroll.core.domain.PayrollStatus
import kotlinx.coroutines.runBlocking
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
import java.io.File
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class NexPhase02FOvertimeManagementTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val tenantA = "tenant-a"
  private val tenantB = "tenant-b"
  private val engine = OvertimeCoreEngine()
  private val baseWage = BigDecimal("8650000") // 8,650,000 / 173 = 50,000/hr exact!

  private val nowMs = 1_781_500_000_000L
  private val oneHourMs = 3_600_000L

  private val empA =
    AttendanceActorContext(
      authUserId = "u-emp-a",
      tenantId = tenantA,
      companyName = "PT NexHR",
      role = NexRole.EMPLOYEE,
      fullName = "Budi Santoso",
      employeeId = "emp-a",
      branchId = "br-jkt",
      departmentId = "dept-ops",
    )
  private val empA2 =
    empA.copy(authUserId = "u-emp-a2", fullName = "Sari Wijaya", employeeId = "emp-a2", departmentId = "dept-hr")
  private val supOps =
    AttendanceActorContext(
      authUserId = "u-sup-ops",
      tenantId = tenantA,
      companyName = "PT NexHR",
      role = NexRole.SUPERVISOR,
      fullName = "Sup Ops",
      employeeId = "emp-sup",
      branchId = "br-jkt",
      departmentId = "dept-ops",
    )
  private val mgrOps =
    AttendanceActorContext(
      authUserId = "u-mgr-ops",
      tenantId = tenantA,
      companyName = "PT NexHR",
      role = NexRole.DEPARTMENT_MANAGER,
      fullName = "Mgr Ops",
      employeeId = "emp-mgr",
      branchId = "br-jkt",
      departmentId = "dept-ops",
    )
  private val mgrOtherDept = mgrOps.copy(authUserId = "u-mgr-fin", employeeId = "emp-mgr-fin", departmentId = "dept-fin")
  private val hrAdmin =
    AttendanceActorContext(
      authUserId = "u-hr-a",
      tenantId = tenantA,
      companyName = "PT NexHR",
      role = NexRole.HR_ADMIN,
      fullName = "HR Admin",
      employeeId = "emp-hr",
    )
  private val payrollAdmin =
    AttendanceActorContext(
      authUserId = "u-pay-a",
      tenantId = tenantA,
      companyName = "PT NexHR",
      role = NexRole.PAYROLL_ADMIN,
      fullName = "Payroll Admin",
      employeeId = "emp-pay",
    )
  private val adminTenantB = hrAdmin.copy(authUserId = "u-hr-b", tenantId = tenantB, companyName = "PT Lain", employeeId = "emp-hr-b")

  private fun baseState(): OvertimeDirectoryState =
    OvertimeDirectoryState(rules = OvertimeCalculationEngine.defaultVerifiedRules(tenantA))

  private fun openPeriod(tenantId: String = tenantA, locked: Boolean = false) =
    PayrollPeriod(
      id = "per-2026-06",
      tenantId = tenantId,
      companyId = tenantId,
      branchId = null,
      branchLabel = "Semua Cabang",
      name = "Juni 2026",
      frequency = PayrollFrequency.MONTHLY,
      startDateIso = "2026-06-01",
      endDateIso = "2026-06-30",
      cutOffDateIso = "2026-06-25",
      paymentDateIso = "2026-06-30",
      taxMonth = 6,
      status = if (locked) PayrollStatus.LOCKED else PayrollStatus.DRAFT,
      isLocked = locked,
      updatedAtLabel = "2026-06-15",
    )

  private fun acceptedGeofence() =
    GeofenceEvaluationResult(
      decision = GeofenceDecision.INSIDE_GEOFENCE,
      accepted = true,
      requiresReview = false,
      reason = "Di dalam lokasi kerja.",
      matchedLocation = null,
      distanceMeters = 5,
      configuredRadiusMeters = 100,
      accuracyMeters = 10f,
      smartResult = SmartGeofenceResult.VERIFIED_INSIDE,
      confidenceLevel = GpsConfidenceLevel.HIGH_CONFIDENCE,
      boundaryState = GeofenceBoundaryState.INSIDE,
      riskEvaluation = SpoofingRiskEvaluation(0, emptyList(), false, "Aman", RiskLevel.LOW_RISK),
      serverRecordedAtEpochMs = nowMs,
    )

  private fun resolveSqlFile(rel: String): File =
    listOf(File(rel), File("app/$rel"), File("../$rel")).firstOrNull { it.exists() } ?: File(rel)

  // 1–2. Request creation, validation & idempotency
  @Test
  fun overtime_request_creation_validation_and_idempotency() {
    val st = baseState()
    assertTrue(engine.submitRequest(st, empA, "2026-06-15", nowMs, nowMs + oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, " ").isFailure)
    assertTrue(engine.submitRequest(st, empA, "2026-06-15", nowMs, nowMs - oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "Invalid").isFailure)

    val (st1, req1) = engine.submitRequest(st, empA, "2026-06-15", nowMs, nowMs + 2 * oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "Closing bulanan", idempotencyKey = "idem-1", baseWageEstimate = baseWage).getOrThrow()
    assertEquals(OvertimeStatus.PENDING_APPROVAL, req1.status)
    assertEquals(120, req1.estimatedMinutes)

    // Idempotent replay returns exact same request
    val (stReplay, reqReplay) = engine.submitRequest(st1, empA, "2026-06-15", nowMs, nowMs + 2 * oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "Closing bulanan", idempotencyKey = "idem-1").getOrThrow()
    assertEquals(req1.id, reqReplay.id)
    assertEquals(st1.requests.size, stReplay.requests.size)

    // Overlapping duplicate with different idempotencyKey blocked
    assertTrue(engine.submitRequest(st1, empA, "2026-06-15", nowMs + oneHourMs, nowMs + 3 * oneHourMs, OvertimeType.UNPLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "Dup", idempotencyKey = "idem-2").isFailure)
  }

  // 3–8. Multi-level sequential approval, rejection, resubmission, cancellation, self-approval & concurrency
  @Test
  fun multi_level_approval_self_block_rejection_resubmit_cancel_and_concurrency() {
    val st0 = baseState()
    val (st1, req) = engine.submitRequest(st0, empA, "2026-06-15", nowMs, nowMs + 3 * oneHourMs, OvertimeType.EMERGENCY, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "Recovery server", serverNowEpochMs = nowMs).getOrThrow()

    // Self-approval strictly denied
    assertTrue(engine.decideRequest(st1, empA, req.id, true, req.version, "Self").isFailure)
    // Out-of-scope department manager denied
    assertTrue(engine.decideRequest(st1, mgrOtherDept, req.id, true, req.version, "Wrong dept").isFailure)
    // Reject without reason denied
    assertTrue(engine.decideRequest(st1, supOps, req.id, false, req.version, " ").isFailure)

    // Level 1: Supervisor approves -> still PENDING_APPROVAL (level 2/3)
    val (st2, r2) = engine.decideRequest(st1, supOps, req.id, true, req.version, "OK sup", serverNowEpochMs = nowMs + 1000).getOrThrow()
    assertEquals(OvertimeStatus.PENDING_APPROVAL, r2.status)
    assertEquals(2, r2.currentApprovalLevel)

    // Concurrent stale version attempt fails!
    assertTrue(engine.decideRequest(st2, mgrOps, req.id, true, req.version, "Stale").isFailure)

    // Level 2: Dept Manager approves -> level 3/3
    val (st3, r3) = engine.decideRequest(st2, mgrOps, req.id, true, r2.version, "OK mgr", serverNowEpochMs = nowMs + 2000).getOrThrow()
    assertEquals(OvertimeStatus.PENDING_APPROVAL, r3.status)
    assertEquals(3, r3.currentApprovalLevel)

    // Level 3: HR rejects with reason -> REJECTED
    val (st4, r4) = engine.decideRequest(st3, hrAdmin, req.id, false, r3.version, "Bukti belum lengkap", serverNowEpochMs = nowMs + 3000).getOrThrow()
    assertEquals(OvertimeStatus.REJECTED, r4.status)

    // Resubmit -> revision 2, level reset to 1
    val (st5, r5) = engine.resubmitRequest(st4, empA, req.id, "Bukti tiket insiden dilampirkan", serverNowEpochMs = nowMs + 4000).getOrThrow()
    assertEquals(OvertimeStatus.PENDING_APPROVAL, r5.status)
    assertEquals(2, r5.revisionNumber)
    assertEquals(1, r5.currentApprovalLevel)

    // Cancel by owner succeeds
    val st6 = engine.cancelRequest(st5, empA, req.id, "Tidak diperlukan lagi", nowMs + 5000).getOrThrow()
    assertEquals(OvertimeStatus.CANCELLED, st6.requests.first().status)
  }

  // 9–12. Role scoping & cross-tenant isolation
  @Test
  fun role_scope_and_tenant_isolation() {
    val st0 = baseState()
    val (st1, _) = engine.submitRequest(st0, empA, "2026-06-15", nowMs, nowMs + oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "Ops task").getOrThrow()
    val (st2, _) = engine.submitRequest(st1, empA2, "2026-06-15", nowMs, nowMs + oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "HR task").getOrThrow()

    assertEquals(1, engine.listVisibleRequests(st2, empA).getOrThrow().size)
    assertEquals(1, engine.listVisibleRequests(st2, mgrOps).getOrThrow().size)
    assertEquals(2, engine.listVisibleRequests(st2, hrAdmin).getOrThrow().size)
    assertTrue(engine.listVisibleRequests(st2, adminTenantB).getOrThrow().isEmpty())
  }

  // 14–19. PP 35/2021 calculations: workday, rest day 5d, rest day 6d, public holiday, overnight, break & overlap
  @Test
  fun pp35_calculations_rounding_reproducibility_and_needs_configuration() {
    val st0 = baseState()
    // Workday 3 hrs: 1h * 1.5 + 2h * 2.0 = 5.5x -> 5.5 * 50,000 = Rp 275,000
    val (_, wdReq) = engine.submitRequest(st0, empA, "2026-06-15", nowMs, nowMs + 3 * oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "WD").getOrThrow()
    val wdRule = OvertimeCalculationEngine.resolveEffectiveRule(st0.rules, tenantA, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "2026-06-15")!!
    val wdCalc = OvertimeCalculationEngine.calculate(wdReq, 180, baseWage, rule = wdRule, isFinal = true, nowEpochMs = nowMs)
    assertEquals(OvertimeCalculationStatus.VERIFIED, wdCalc.calculationStatus)
    assertEquals(PayrollCalculationEngine.roundIdr(BigDecimal("275000")), wdCalc.finalCompensationIdr)

    // Reproducibility check with pinned rule
    val repro = OvertimeCalculationEngine.reproduce(wdReq, wdCalc, wdRule)
    assertEquals(wdCalc.finalCompensationIdr, repro.finalCompensationIdr)
    assertEquals(wdCalc.totalMultiplier, repro.totalMultiplier)

    // Rest day 5-day, 10 hours: 8*2 + 1*3 + 1*4 = 23x * 50,000 = Rp 1,150,000
    val rest5Req = wdReq.copy(overtimeType = OvertimeType.WEEKEND, workdayType = OvertimeDayCategory.REST_DAY_5_DAYS)
    val rest5Rule = OvertimeCalculationEngine.resolveEffectiveRule(st0.rules, tenantA, OvertimeDayCategory.REST_DAY_5_DAYS, WorkSystemType.FIVE_DAY, "2026-06-15")!!
    assertEquals(BigDecimal("1150000"), OvertimeCalculationEngine.calculate(rest5Req, 600, baseWage, rule = rest5Rule, isFinal = true).finalCompensationIdr)

    // Rest day 6-day, 9 hours: 7*2 + 1*3 + 1*4 = 21x * 50,000 = Rp 1,050,000
    val rest6Req = wdReq.copy(overtimeType = OvertimeType.WEEKEND, workdayType = OvertimeDayCategory.REST_DAY_6_DAYS, workSystem = WorkSystemType.SIX_DAY)
    val rest6Rule = OvertimeCalculationEngine.resolveEffectiveRule(st0.rules, tenantA, OvertimeDayCategory.REST_DAY_6_DAYS, WorkSystemType.SIX_DAY, "2026-06-15")!!
    assertEquals(BigDecimal("1050000"), OvertimeCalculationEngine.calculate(rest6Req, 540, baseWage, rule = rest6Rule, isFinal = true).finalCompensationIdr)

    // Rounding FLOOR_15_MIN / NEAREST_15_MIN: 127m is 7m from 120 and 8m from 135 -> 120m; 128m -> 135m
    assertEquals(120, OvertimeCalculationEngine.applyRounding(127, OvertimeRoundingPolicy.FLOOR_15_MIN))
    assertEquals(120, OvertimeCalculationEngine.applyRounding(127, OvertimeRoundingPolicy.NEAREST_15_MIN))
    assertEquals(135, OvertimeCalculationEngine.applyRounding(128, OvertimeRoundingPolicy.NEAREST_15_MIN))
    assertEquals(135, OvertimeCalculationEngine.applyRounding(127, OvertimeRoundingPolicy.CEIL_15_MIN))

    // Unverified custom rule or missing rule (e.g. SIX_DAY + PUBLIC_HOLIDAY) -> NEEDS_CONFIGURATION & null compensation!
    val uncfgReq = wdReq.copy(overtimeType = OvertimeType.PUBLIC_HOLIDAY, workdayType = OvertimeDayCategory.PUBLIC_HOLIDAY, workSystem = WorkSystemType.SIX_DAY)
    val uncfgRule = OvertimeCalculationEngine.resolveEffectiveRule(st0.rules, tenantA, OvertimeDayCategory.PUBLIC_HOLIDAY, WorkSystemType.SIX_DAY, "2026-06-15")
    val uncfgCalc = OvertimeCalculationEngine.calculate(uncfgReq, 180, baseWage, rule = uncfgRule, isFinal = true)
    assertEquals(OvertimeCalculationStatus.NEEDS_CONFIGURATION, uncfgCalc.calculationStatus)
    assertNull("NEEDS CONFIGURATION must never fabricate compensation", uncfgCalc.finalCompensationIdr)
  }

  // 20–24. Geofence enforcement, overnight/break/overlap, limits & budget blocking
  @Test
  fun execution_geofence_overlap_limits_and_budget_enforcement() {
    val cfg = OvertimeApprovalConfig("cfg-1", tenantA, configName = "Single-level HR", approvalLevels = listOf(NexRole.HR_ADMIN))
    val budget = OvertimeBudgetConfig("bud-1", tenantA, BudgetScopeType.DEPARTMENT, departmentId = "dept-ops", periodMonth = "2026-06", budgetAmountIdr = BigDecimal("500000"), maxHoursQuota = BigDecimal("3"), blockOnBudgetExceeded = true)
    val st0 = baseState().copy(approvalConfigs = listOf(cfg), budgets = listOf(budget))

    // Exceeding blocking budget (4h > 3h quota) rejected!
    assertTrue(engine.submitRequest(st0, empA, "2026-06-15", nowMs, nowMs + 4 * oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "Over budget").isFailure)

    // Within budget, requiresGeofence = true
    val (st1, req) = engine.submitRequest(st0, empA, "2026-06-15", nowMs, nowMs + 3 * oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "Deploy malam", requiresGeofence = true).getOrThrow()
    val (st2, r2) = engine.decideRequest(st1, hrAdmin, req.id, true, req.version, "Disetujui").getOrThrow()
    assertEquals(OvertimeStatus.APPROVED, r2.status)

    // Verify without geofence fails!
    assertTrue(engine.recordExecutionAndVerify(st2, hrAdmin, req.id, nowMs, nowMs + 3 * oneHourMs, geofenceResult = null, baseWageReference = baseWage).isFailure)

    // Verify with accepted geofence, 30m break + 30m normal shift overlap -> net 120m (2h)
    val (st3, exec, calc) =
      engine.recordExecutionAndVerify(
        state = st2,
        actor = hrAdmin,
        requestId = req.id,
        actualStartEpochMs = nowMs + 10 * oneHourMs, // crosses midnight WIB
        actualEndEpochMs = nowMs + 13 * oneHourMs,
        breakMinutes = 30,
        normalShiftStartEpochMs = nowMs + 10 * oneHourMs,
        normalShiftEndEpochMs = nowMs + 10 * oneHourMs + 30 * 60_000L,
        attendanceRecordId = "att-001",
        geofenceResult = acceptedGeofence(),
        baseWageReference = baseWage,
      ).getOrThrow()
    assertEquals(120, exec.actualMinutes)
    assertEquals(30, exec.normalOverlapDeductedMinutes)
    assertTrue(exec.geofenceVerified)
    assertTrue(exec.attendanceMatched)
    assertEquals(OvertimeCalculationStatus.VERIFIED, calc.calculationStatus)
    // 2 hours workday: 1*1.5 + 1*2.0 = 3.5 * 50,000 = Rp 175,000
    assertEquals(BigDecimal("175000"), calc.finalCompensationIdr)

    // Payroll export, duplicate guard, locked period guard & post-export adjustment
    assertTrue(engine.exportToPayroll(st3, payrollAdmin, req.id, openPeriod(locked = true)).isFailure)
    val (st4, payRef) = engine.exportToPayroll(st3, payrollAdmin, req.id, openPeriod(), idempotencyKey = "pay-1").getOrThrow()
    assertEquals(OvertimePayrollStatus.EXPORTED, payRef.payrollStatus)
    // Duplicate export with new key rejected!
    assertTrue(engine.exportToPayroll(st4, payrollAdmin, req.id, openPeriod(), idempotencyKey = "pay-2").isFailure)
    // Post-export adjustment creates seq=1 without mutating seq=0
    val (st5, adjRef) = engine.adjustPayrollReference(st4, payrollAdmin, req.id, openPeriod(), BigDecimal("180000"), "Koreksi pembulatan").getOrThrow()
    assertEquals(1, adjRef.adjustmentSeq)
    assertEquals(OvertimePayrollStatus.ADJUSTED, adjRef.payrollStatus)
    assertEquals(2, st5.payrollReferences.size)
  }

  // SQL, RLS & Edge Gateway contract check
  @Test
  fun sql_rls_and_edge_gateway_contract() {
    val sql = resolveSqlFile("supabase/migrations/20261230_phase02f_overtime_management.sql").readText()
    assertTrue(sql.contains("ENABLE ROW LEVEL SECURITY"))
    assertTrue(sql.contains("WITH CHECK (false)"))
    assertTrue(sql.contains("SET search_path = public, auth"))
    assertTrue(sql.contains("FROM PUBLIC, anon"))
    assertTrue(sql.contains("FOR UPDATE"))
    assertTrue(sql.contains("NEEDS_CONFIGURATION"))
    assertTrue(sql.contains("REFERENCES public.payroll_periods(id)"))
    assertFalse("Must never grant execute to anon", sql.contains("GRANT EXECUTE ON FUNCTION") && sql.contains("TO anon"))

    val gw = resolveSqlFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "submit_overtime_request",
      "list_overtime_requests",
      "decide_overtime_request",
      "cancel_overtime_request",
      "record_overtime_execution",
      "verify_calculate_overtime",
      "export_overtime_payroll",
    ).forEach { act ->
      assertTrue("Edge gateway missing $act", gw.contains("case \"$act\":"))
    }
  }

  // Repository smoke test
  @Test
  fun repository_offline_mode_honest_and_submit_approve_flow() = runBlocking {
    val repo = NexOvertimeRepository()
    val req = repo.submitOvertimeRequest(empA, "2026-06-15", nowMs, nowMs + 2 * oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "Repo test", idempotencyKey = "repo-1", baseWageEstimate = baseWage).getOrThrow()
    val decided = repo.decideOvertimeRequest(supOps, req.id, true, req.version, "OK").getOrThrow()
    assertEquals(2, decided.currentApprovalLevel)
    assertNotNull(repo.snapshotState().calculations[req.id])
  }

  // Compose UI end-to-end test: Summary KPIs, Request Sheet, Approve & Rules/Payroll tabs
  @Test
  fun compose_ui_overtime_dashboard_flow() {
    var currentState = baseState()
    val (st1, req) = engine.submitRequest(currentState, empA, "2026-06-15", nowMs, nowMs + 2 * oneHourMs, OvertimeType.PLANNED, OvertimeDayCategory.WORKDAY, WorkSystemType.FIVE_DAY, "Maintenance malam", baseWageEstimate = baseWage).getOrThrow()
    currentState = st1

    var approvedId: String? = null
    composeTestRule.setContent {
      NexHRTheme {
        OvertimeDashboardScreen(
          actor = hrAdmin,
          state = currentState,
          summary = engine.buildDashboardSummary(currentState, hrAdmin),
          visibleRequests = engine.listVisibleRequests(currentState, hrAdmin).getOrThrow(),
          canApprove = true,
          canManageRules = true,
          canExportPayroll = true,
          onSubmitDraft = { Result.success(Unit) },
          onDecide = { id, approve, _, _ ->
            if (approve) approvedId = id
            Result.success(Unit)
          },
          onCancel = { _, _ -> Result.success(Unit) },
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("overtime_summary_tab").assertIsDisplayed()
    composeTestRule.onNodeWithText("Perbandingan Departemen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("overtime_tab_1").performClick()
    composeTestRule.onNodeWithText("Maintenance malam").assertIsDisplayed()
    composeTestRule.onNodeWithTag("overtime_approve_${req.id}").performClick()
    composeTestRule.onNodeWithTag("overtime_decision_comment_input").assertIsDisplayed()
    composeTestRule.onNodeWithTag("overtime_decision_confirm_button").performClick()
    assertEquals(req.id, approvedId)
    composeTestRule.onNodeWithTag("overtime_tab_2").performClick()
    composeTestRule.onNodeWithText("Aturan Kalkulasi Lembur (5)").assertIsDisplayed()
    composeTestRule.onNodeWithTag("overtime_tab_3").performClick()
    composeTestRule.onNodeWithTag("overtime_payroll_tab").assertIsDisplayed()
  }
}
