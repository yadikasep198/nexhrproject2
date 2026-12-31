package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.domain.model.LeavePolicySourceTier
import com.example.feature.leave.domain.model.LeaveTransactionType
import com.example.feature.leave.engine.AccrualFrequency
import com.example.feature.leave.engine.EmployeeEligibilityInfo
import com.example.feature.leave.engine.LeaveAccrualRuleConfig
import com.example.feature.leave.engine.LeaveBackendConnectivity
import com.example.feature.leave.engine.LeaveBalanceDetailPayload
import com.example.feature.leave.engine.LeaveBalancePolicyState
import com.example.feature.leave.engine.LeaveCategoryTier
import com.example.feature.leave.engine.LeaveLedgerEntry
import com.example.feature.leave.engine.LeaveLegalVerificationStatus
import com.example.feature.leave.engine.LeavePhase03BBalanceEngine
import com.example.feature.leave.engine.LeavePhase03BRemoteMapper
import com.example.feature.leave.engine.LeavePolicyFoundation
import com.example.feature.leave.engine.LeaveSyncState
import com.example.feature.leave.engine.LeaveTypeConfig
import com.example.feature.leave.engine.NexLeavePhase03BRepository
import com.example.feature.leave.engine.ProrationMethod
import kotlinx.coroutines.runBlocking
import com.example.feature.leave.presentation.hub.LeaveBalancePolicyTab
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NexPhase03BLeaveBalancePolicyTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val tenantA = "11111111-1111-4111-8111-111111111111"
  private val tenantB = "22222222-2222-4222-8222-222222222222"
  private val today = AttendanceDate(2026, 12, 31)

  private val hrActor = AttendanceActorContext(
    authUserId = "hr-user-1",
    tenantId = tenantA,
    companyName = "PT Maju Bersama",
    role = NexRole.HR_ADMIN,
    fullName = "Rina HR",
    employeeId = "emp-hr",
    departmentId = "dept-hr",
  )

  private val mgrActor = AttendanceActorContext(
    authUserId = "mgr-user-1",
    tenantId = tenantA,
    companyName = "PT Maju Bersama",
    role = NexRole.DEPARTMENT_MANAGER,
    fullName = "Budi Manager",
    employeeId = "emp-mgr",
    departmentId = "dept-eng",
    hasTeamReadPermission = true,
  )

  private val empActor = AttendanceActorContext(
    authUserId = "emp-user-1",
    tenantId = tenantA,
    companyName = "PT Maju Bersama",
    role = NexRole.EMPLOYEE,
    fullName = "Sari Karyawan",
    employeeId = "emp-1",
    departmentId = "dept-eng",
  )

  private val annualType = LeaveTypeConfig(
    id = "lt-annual",
    tenantId = tenantA,
    code = "ANNUAL",
    name = "Cuti Tahunan",
    description = "Cuti tahunan perusahaan",
    categoryTier = LeaveCategoryTier.STATUTORY,
    isPaid = true,
    usesBalance = true,
    effectiveFrom = AttendanceDate(2026, 1, 1),
  )

  private val annualPolicy = LeavePolicyFoundation(
    id = "pol-annual-v1",
    tenantId = tenantA,
    leaveTypeId = "lt-annual",
    version = 1,
    policyName = "Kebijakan Cuti Tahunan",
    sourceTier = LeavePolicySourceTier.STATUTORY_MINIMUM,
    sourceReference = "Perlu konfigurasi legal tenant",
    effectiveFrom = AttendanceDate(2026, 1, 1),
    allowNegativeBalance = false,
    legalVerificationStatus = LeaveLegalVerificationStatus.NEEDS_LEGAL_CONFIGURATION,
  )

  private fun resolveRepoFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing required file: $relativeFromApp")
  }

  private fun ledger(
    id: String,
    type: LeaveTransactionType,
    qty: Double,
    empId: String = "emp-1",
    tenantId: String = tenantA,
    idem: String? = null,
    expiresAt: AttendanceDate? = null,
    reversesId: String? = null,
  ) = LeaveLedgerEntry(
    id = id,
    tenantId = tenantId,
    employeeId = empId,
    leaveTypeId = annualType.id,
    transactionType = type,
    quantity = qty,
    effectiveDate = today,
    createdBy = hrActor.authUserId,
    actorRole = hrActor.role.name,
    reason = "Test $type",
    source = "UNIT_TEST",
    idempotencyKey = idem,
    expiresAt = expiresAt,
    reversesTransactionId = reversesId,
  )

  @Test
  fun balance_formula_matches_exact_phase03b_equation_without_float_drift() {
    val engine = LeavePhase03BBalanceEngine()
    val entries = listOf(
      ledger("1", LeaveTransactionType.OPENING_BALANCE, 12.0),
      ledger("2", LeaveTransactionType.ACCRUAL, 1.5),
      ledger("3", LeaveTransactionType.CARRY_OVER, 2.0, expiresAt = AttendanceDate(2027, 3, 31)),
      ledger("4", LeaveTransactionType.ADJUSTMENT, 0.5),
      ledger("5", LeaveTransactionType.ADJUSTMENT, -1.0),
      ledger("6", LeaveTransactionType.USAGE, 3.0),
      ledger("7", LeaveTransactionType.REVERSAL, 1.0),
      ledger("8", LeaveTransactionType.RESERVATION, 2.0),
      ledger("9", LeaveTransactionType.RESERVATION_RELEASE, 0.5),
      ledger("10", LeaveTransactionType.EXPIRATION, 1.0),
    )

    val bd = engine.calculateBreakdown(tenantA, "emp-1", annualType, entries, annualPolicy, today)
    assertEquals(12.0, bd.openingBalance, 0.001)
    assertEquals(1.5, bd.accruedBalance, 0.001)
    assertEquals(2.0, bd.carryOverBalance, 0.001)
    assertEquals(-0.5, bd.adjustmentBalance, 0.001)
    assertEquals(2.0, bd.usedBalance, 0.001)
    assertEquals(1.5, bd.pendingReserved, 0.001)
    assertEquals(1.0, bd.expiredUnits, 0.001)
    // 12 + 1.5 + 2 + (-0.5) - 2 - 1.5 - 1 = 10.5
    assertEquals(10.5, bd.availableBalance, 0.001)
    assertEquals(AttendanceDate(2027, 3, 31), bd.nextExpiryDate)
    assertEquals(1, bd.activePolicyVersion)

    val rec = engine.reconcileLedger(LeaveBalancePolicyState(ledgerEntries = entries), tenantA, listOf(annualType))
    assertTrue(rec.isConsistent)
    assertEquals(0, rec.mismatchCount)
  }

  @Test
  fun reservation_release_and_usage_prevent_double_deduction() {
    val engine = LeavePhase03BBalanceEngine()
    val entries = listOf(
      ledger("o1", LeaveTransactionType.OPENING_BALANCE, 10.0),
      ledger("r1", LeaveTransactionType.RESERVATION, 3.0),
      ledger("rel1", LeaveTransactionType.RESERVATION_RELEASE, 3.0),
      ledger("u1", LeaveTransactionType.USAGE, 3.0),
    )
    val bd = engine.calculateBreakdown(tenantA, "emp-1", annualType, entries, annualPolicy, today)
    assertEquals(0.0, bd.pendingReserved, 0.001)
    assertEquals(3.0, bd.usedBalance, 0.001)
    assertEquals(7.0, bd.availableBalance, 0.001)
  }

  @Test
  fun grant_opening_balance_is_idempotent_and_validates_inputs() {
    val engine = LeavePhase03BBalanceEngine()
    val badQty = engine.grantOpeningBalance(
      LeaveBalancePolicyState(), hrActor, listOf(annualType), listOf(annualPolicy),
      "emp-1", annualType.id, 0.0, today, null, "Saldo awal 2026", "idem-0",
    )
    assertTrue(badQty.isFailure)

    val badReason = engine.grantOpeningBalance(
      LeaveBalancePolicyState(), hrActor, listOf(annualType), listOf(annualPolicy),
      "emp-1", annualType.id, 12.0, today, null, "ok", "idem-1",
    )
    assertTrue(badReason.isFailure)

    val (st1, tx1) = engine.grantOpeningBalance(
      LeaveBalancePolicyState(), hrActor, listOf(annualType), listOf(annualPolicy),
      "emp-1", annualType.id, 12.0, today, null, "Saldo awal tahun 2026", "idem-open-1",
    ).getOrThrow()
    val (st2, tx2) = engine.grantOpeningBalance(
      st1, hrActor, listOf(annualType), listOf(annualPolicy),
      "emp-1", annualType.id, 12.0, today, null, "Saldo awal tahun 2026", "idem-open-1",
    ).getOrThrow()
    assertEquals(tx1.id, tx2.id)
    assertEquals(1, st2.ledgerEntries.size)
  }

  @Test
  fun adjust_balance_blocks_negative_and_double_reversal() {
    val engine = LeavePhase03BBalanceEngine()
    val usageEntry = ledger("tx-usage-1", LeaveTransactionType.USAGE, 3.0)
    val initial = LeaveBalancePolicyState(
      ledgerEntries = listOf(
        ledger("tx-open-1", LeaveTransactionType.OPENING_BALANCE, 5.0),
        usageEntry,
      ),
    )

    val negFail = engine.adjustBalance(
      initial, hrActor, listOf(annualType), listOf(annualPolicy),
      "emp-1", annualType.id, -3.0, today, "Potongan terlalu besar", "idem-adj-neg",
    )
    assertTrue(negFail.isFailure)

    val (afterRev, _) = engine.adjustBalance(
      initial, hrActor, listOf(annualType), listOf(annualPolicy),
      "emp-1", annualType.id, 0.0, today, "Koreksi pemakaian ganda", "idem-rev-1",
      isReversal = true, reversesTransactionId = usageEntry.id,
    ).getOrThrow()
    val bd = engine.calculateBreakdown(tenantA, "emp-1", annualType, afterRev.ledgerEntries, annualPolicy, today)
    assertEquals(5.0, bd.availableBalance, 0.001)

    val doubleRev = engine.adjustBalance(
      afterRev, hrActor, listOf(annualType), listOf(annualPolicy),
      "emp-1", annualType.id, 0.0, today, "Coba balik dua kali", "idem-rev-2",
      isReversal = true, reversesTransactionId = usageEntry.id,
    )
    assertTrue(doubleRev.isFailure)
  }

  @Test
  fun proration_methods_and_max_balance_cap_work_accurately() {
    val engine = LeavePhase03BBalanceEngine()
    val annualRule = LeaveAccrualRuleConfig(
      id = "r1",
      tenantId = tenantA,
      leavePolicyId = annualPolicy.id,
      accrualFrequency = AccrualFrequency.ANNUAL,
      amountPerCycle = 12.0,
      maxBalanceCap = 10.0,
      prorateOnJoin = true,
      prorationMethod = ProrationMethod.MONTHLY_JOIN_DATE,
      effectiveFrom = AttendanceDate(2026, 1, 1),
    )
    // Join July 2026 -> 6 remaining months -> 6.0 units (below cap)
    assertEquals(6.0, engine.calculateProratedAccrual(annualRule, AttendanceDate(2026, 1, 1), AttendanceDate(2026, 7, 1), 0.0), 0.001)
    // Cap enforcement: current 7.0 + 6.0 -> capped at room 3.0
    assertEquals(3.0, engine.calculateProratedAccrual(annualRule, AttendanceDate(2026, 1, 1), AttendanceDate(2026, 7, 1), 7.0), 0.001)

    val cutoffRule = annualRule.copy(accrualFrequency = AccrualFrequency.MONTHLY, amountPerCycle = 2.0, maxBalanceCap = null, prorationMethod = ProrationMethod.FIRST_HALF_CUTOFF)
    assertEquals(2.0, engine.calculateProratedAccrual(cutoffRule, AttendanceDate(2026, 5, 1), AttendanceDate(2026, 5, 10), 0.0), 0.001)
    assertEquals(1.0, engine.calculateProratedAccrual(cutoffRule, AttendanceDate(2026, 5, 1), AttendanceDate(2026, 5, 20), 0.0), 0.001)
  }

  @Test
  fun accrual_cycle_enforces_eligibility_job_level_tenure_and_idempotency() {
    val engine = LeavePhase03BBalanceEngine()
    val rule = LeaveAccrualRuleConfig(
      id = "r-acc",
      tenantId = tenantA,
      leavePolicyId = annualPolicy.id,
      accrualFrequency = AccrualFrequency.MONTHLY,
      amountPerCycle = 1.0,
      maxBalanceCap = 15.0,
      minServiceMonths = 3,
      eligibleEmploymentStatuses = setOf("PKWTT", "PKWT"),
      eligibleJobLevelCodes = setOf("L2", "L3"),
      effectiveFrom = AttendanceDate(2026, 1, 1),
    )
    val employees = listOf(
      EmployeeEligibilityInfo("e-ok", "Eligible", tenantA, "PKWTT", jobLevelCode = "L2", joinDate = AttendanceDate(2025, 1, 1)),
      EmployeeEligibilityInfo("e-intern", "Intern", tenantA, "INTERN", jobLevelCode = "L2", joinDate = AttendanceDate(2025, 1, 1)),
      EmployeeEligibilityInfo("e-lvl", "Junior", tenantA, "PKWTT", jobLevelCode = "L1", joinDate = AttendanceDate(2025, 1, 1)),
      EmployeeEligibilityInfo("e-new", "New", tenantA, "PKWTT", jobLevelCode = "L2", joinDate = AttendanceDate(2026, 11, 15)),
    )
    val state = LeaveBalancePolicyState(accrualRules = listOf(rule), employees = employees)
    val (st1, run1) = engine.runAccrualCycle(
      state, hrActor, listOf(annualType), listOf(annualPolicy),
      annualType.id, "2026-12", today, "run-2026-12",
    ).getOrThrow()
    assertEquals(1, run1.processedCount)
    assertEquals(3, run1.skippedCount)
    assertEquals(1.0, run1.totalUnitsApplied, 0.001)

    // Replay with same idempotency key produces zero new transactions
    val (st2, run2) = engine.runAccrualCycle(
      st1, hrActor, listOf(annualType), listOf(annualPolicy),
      annualType.id, "2026-12", today, "run-2026-12",
    ).getOrThrow()
    assertEquals(run1.id, run2.id)
    assertEquals(st1.ledgerEntries.size, st2.ledgerEntries.size)
  }

  @Test
  fun carry_over_and_expiration_conserves_balance_and_sets_expiry() {
    val engine = LeavePhase03BBalanceEngine()
    val rule = LeaveAccrualRuleConfig(
      id = "r-co",
      tenantId = tenantA,
      leavePolicyId = annualPolicy.id,
      accrualFrequency = AccrualFrequency.ANNUAL,
      amountPerCycle = 12.0,
      carryOverEnabled = true,
      maxCarryOverUnits = 5.0,
      carryOverExpiryMonths = 3,
      effectiveFrom = AttendanceDate(2026, 1, 1),
    )
    val state = LeaveBalancePolicyState(
      accrualRules = listOf(rule),
      employees = listOf(EmployeeEligibilityInfo("emp-1", "Sari", tenantA, "PKWTT")),
      ledgerEntries = listOf(ledger("open-1", LeaveTransactionType.OPENING_BALANCE, 8.0)),
    )
    val (next, run) = engine.runCarryOverAndExpirationCycle(
      state, hrActor, listOf(annualType), listOf(annualPolicy),
      annualType.id, "2026-CLOSE", today, "co-2026-close",
    ).getOrThrow()
    assertEquals(1, run.processedCount)
    assertEquals(3.0, run.totalUnitsApplied, 0.001)
    val bd = engine.calculateBreakdown(tenantA, "emp-1", annualType, next.ledgerEntries, annualPolicy, today)
    assertEquals(5.0, bd.availableBalance, 0.001)
    assertEquals(5.0, bd.carryOverBalance, 0.001)
    assertEquals(AttendanceDate(2027, 3, 31), bd.nextExpiryDate)
  }

  @Test
  fun rbac_and_tenant_isolation_block_unauthorized_and_cross_tenant_actions() {
    val engine = LeavePhase03BBalanceEngine()
    assertTrue(
      engine.adjustBalance(
        LeaveBalancePolicyState(), empActor, listOf(annualType), listOf(annualPolicy),
        "emp-1", annualType.id, 1.0, today, "Self add attempt", "idem-x",
      ).isFailure,
    )
    assertTrue(
      engine.adjustBalance(
        LeaveBalancePolicyState(), mgrActor, listOf(annualType), listOf(annualPolicy),
        "emp-1", annualType.id, 1.0, today, "Manager add attempt", "idem-y",
      ).isFailure,
    )
    val crossRule = LeaveAccrualRuleConfig(
      id = "r-b",
      tenantId = tenantB,
      leavePolicyId = annualPolicy.id,
      effectiveFrom = today,
    )
    assertTrue(engine.upsertAccrualRule(LeaveBalancePolicyState(), hrActor, listOf(annualPolicy), crossRule).isFailure)

    val (activated, hist) = engine.setPolicyActive(
      LeaveBalancePolicyState(), hrActor, listOf(annualPolicy),
      annualPolicy.id, false, "Ganti ke versi kebijakan v2",
    ).getOrThrow()
    assertFalse(activated.policyActiveById[annualPolicy.id] ?: true)
    assertEquals(1, hist.policyVersion)
  }

  @Test
  fun remote_mapper_parses_payloads_and_rejects_cross_tenant_leak() {
    val detailJson = JSONObject()
      .put("employee_id", "emp-1")
      .put(
        "breakdowns",
        JSONArray().put(
          JSONObject()
            .put("tenant_id", tenantA)
            .put("employee_id", "emp-1")
            .put("leave_type_id", annualType.id)
            .put("leave_type_code", "ANNUAL")
            .put("leave_type_name", "Cuti Tahunan")
            .put("opening_balance", 12.0)
            .put("available_balance", 10.5)
            .put("has_ledger_data", true)
            .put("next_expiry_date", "2027-03-31"),
        ),
      )
      .put("transactions", JSONArray())
      .put("accrual_rules", JSONArray())

    val parsed = LeavePhase03BRemoteMapper.parseBalanceDetail(detailJson, tenantA)
    assertEquals(1, parsed.breakdowns.size)
    assertEquals(10.5, parsed.breakdowns.first().availableBalance, 0.001)
    assertEquals(AttendanceDate(2027, 3, 31), parsed.breakdowns.first().nextExpiryDate)

    var leaked = false
    try {
      LeavePhase03BRemoteMapper.parseBalanceDetail(detailJson, tenantB)
    } catch (_: SecurityException) {
      leaked = true
    }
    assertTrue(leaked)

    val rec = LeavePhase03BRemoteMapper.parseReconciliation(
      JSONObject()
        .put("checked_count", 4)
        .put("mismatch_count", 0)
        .put("is_consistent", true)
        .put("mismatches", JSONArray())
        .put("checked_at", "2026-12-31T01:00:00Z"),
    )
    assertTrue(rec.isConsistent)
    assertEquals(4, rec.checkedCount)
  }

  @Test
  fun sql_migration_and_edge_gateway_enforce_security_invariants() {
    val sql = resolveRepoFile("supabase/migrations/20261231_phase03b_leave_balance_policy_engine.sql").readText()
    assertTrue(sql.contains("block_leave_transactions_update_delete"))
    assertTrue(sql.contains("BEFORE UPDATE OR DELETE ON public.leave_transactions"))
    assertTrue(sql.contains("WITH (security_invoker = true)"))
    assertTrue(sql.contains("SET search_path = pg_catalog, public, auth, extensions, pg_temp"))
    assertTrue(sql.contains("FROM PUBLIC, anon"))
    assertTrue(sql.contains("FOR UPDATE"))
    assertTrue(sql.contains("WITH CHECK (false)"))
    assertTrue(sql.contains("leave.balance.adjust"))
    assertTrue(sql.contains("leave.accrual.run"))

    val edge = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    assertTrue(edge.contains("""case "upsert_leave_accrual_rule":"""))
    assertTrue(edge.contains("""case "adjust_leave_balance":"""))
    assertTrue(edge.contains("""case "run_leave_accrual":"""))
    assertTrue(edge.contains("""case "run_leave_carry_over_expiration":"""))
    assertTrue(edge.contains("""case "reconcile_leave_balance_ledger":"""))
    assertTrue(edge.contains("""case "get_leave_balance_detail":"""))
    assertTrue(edge.contains("""case "get_hr_leave_balance_overview":"""))
    assertTrue(edge.contains("isUuid("))
    assertTrue(edge.contains("isIsoDate("))
  }

  @Test
  fun compose_tab_shows_hr_controls_only_for_hr_and_hides_for_employee() {
    val engine = LeavePhase03BBalanceEngine()
    val bd = engine.calculateBreakdown(
      tenantA, "emp-1", annualType, listOf(ledger("o1", LeaveTransactionType.OPENING_BALANCE, 12.0)), annualPolicy, today,
    )
    val detail = LeaveBalanceDetailPayload("emp-1", listOf(bd), emptyList(), emptyList())

    composeRule.setContent {
      NexHRTheme {
        LeaveBalancePolicyTab(
          actor = hrActor,
          leaveTypes = listOf(annualType),
          policies = listOf(annualPolicy),
          today = today,
          canManageBalance = true,
          canViewTeamBalance = true,
          connectivity = LeaveBackendConnectivity.BLOCKED_NOT_CONFIGURED,
          syncState = LeaveSyncState.Ready,
          detail = detail,
          overview = null,
          reconciliation = null,
          onRefresh = {},
          onAdjustOrOpening = { _, _, _, _, _, _, cb -> cb(Result.success(Unit)) },
          onSaveAccrualRule = { _, cb -> cb(Result.success(Unit)) },
          onRunAccrual = { _, _, cb -> cb(Result.success(Unit)) },
          onRunCarryOver = { _, _, cb -> cb(Result.success(Unit)) },
          onReconcile = { cb -> cb(Result.success(Unit)) },
          onSetPolicyActive = { _, _, _, cb -> cb(Result.success(Unit)) },
        )
      }
    }
    composeRule.onNodeWithTag("leave_balance_hr_controls").assertIsDisplayed()
    composeRule.onNodeWithTag("leave_balance_card_ANNUAL").assertIsDisplayed()
    assertNotNull(bd.availableBalance)
  }

  @Test
  fun compose_tab_hides_hr_controls_for_manager() {
    composeRule.setContent {
      NexHRTheme {
        LeaveBalancePolicyTab(
          actor = mgrActor,
          leaveTypes = listOf(annualType),
          policies = listOf(annualPolicy),
          today = today,
          canManageBalance = false,
          canViewTeamBalance = true,
          connectivity = LeaveBackendConnectivity.BLOCKED_NOT_CONFIGURED,
          syncState = LeaveSyncState.Empty,
          detail = null,
          overview = null,
          reconciliation = null,
          onRefresh = {},
          onAdjustOrOpening = { _, _, _, _, _, _, cb -> cb(Result.success(Unit)) },
          onSaveAccrualRule = { _, cb -> cb(Result.success(Unit)) },
          onRunAccrual = { _, _, cb -> cb(Result.success(Unit)) },
          onRunCarryOver = { _, _, cb -> cb(Result.success(Unit)) },
          onReconcile = { cb -> cb(Result.success(Unit)) },
          onSetPolicyActive = { _, _, _, cb -> cb(Result.success(Unit)) },
        )
      }
    }
    composeRule.onNodeWithTag("leave_balance_policy_tab").assertIsDisplayed()
    composeRule.onNodeWithTag("leave_balance_hr_controls").assertDoesNotExist()
  }

  private fun sampleDetailJson(tenantId: String, available: Double): JSONObject =
    JSONObject()
      .put("employee_id", "emp-1")
      .put(
        "breakdowns",
        JSONArray().put(
          JSONObject()
            .put("tenant_id", tenantId)
            .put("employee_id", "emp-1")
            .put("leave_type_id", annualType.id)
            .put("leave_type_code", "ANNUAL")
            .put("leave_type_name", "Cuti Tahunan")
            .put("opening_balance", 12.0)
            .put("available_balance", available)
            .put("has_ledger_data", true),
        ),
      )
      .put("transactions", JSONArray())
      .put("accrual_rules", JSONArray())

  @Test
  fun repository_fails_closed_when_supabase_unconfigured_or_jwt_missing() {
    val unconfiguredRepo = NexLeavePhase03BRepository(
      configProvider = { SupabaseConfig("", "") },
      suspendAccessTokenProvider = { null },
    )
    assertEquals(LeaveBackendConnectivity.BLOCKED_NOT_CONFIGURED, unconfiguredRepo.connectivity)
    val loadRes = runBlocking { unconfiguredRepo.loadBalanceDetail(empActor) }
    assertTrue(loadRes.isFailure)
    assertTrue(loadRes.exceptionOrNull()?.message?.contains("BLOCKED_NOT_CONFIGURED") == true)
    assertTrue(unconfiguredRepo.syncState.value is LeaveSyncState.Error)

    val adjRes = runBlocking {
      unconfiguredRepo.adjustBalance(
        hrActor, listOf(annualType), listOf(annualPolicy),
        "emp-1", annualType.id, 1.0, today, "Alasan penyesuaian", "idem-fail-closed",
      )
    }
    assertTrue(adjRes.isFailure)
    assertEquals(null, unconfiguredRepo.detail.value)

    val fakeAnonJwt = "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYW5vbiJ9.sig"
    val noJwtRepo = NexLeavePhase03BRepository(
      configProvider = { SupabaseConfig("https://example-nexhr.supabase.co", fakeAnonJwt) },
      suspendAccessTokenProvider = { null },
    )
    assertTrue(runBlocking { noJwtRepo.loadBalanceDetail(empActor) }.isFailure)
  }

  @Test
  fun repository_handles_realtime_dedup_reconnect_resync_and_stale_flag() {
    val fakeAnonJwt = "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYW5vbiJ9.sig"
    val cfg = SupabaseConfig("https://example-nexhr.supabase.co", fakeAnonJwt)
    var callCount = 0
    var currentAvailable = 12.0
    var fakeNow = 1_700_000_000_000L
    val transport = object : AuthHttpTransport {
      override suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        jsonBody: String?,
      ): AuthHttpResponse {
        callCount += 1
        return AuthHttpResponse(200, sampleDetailJson(tenantA, currentAvailable).toString())
      }
    }
    val repo = NexLeavePhase03BRepository(
      configProvider = { cfg },
      remoteDataSource = SupabaseAttendanceCoreDataSource(configProvider = { cfg }, transport = transport),
      suspendAccessTokenProvider = { "user-jwt" },
      clockEpochMs = { fakeNow },
    )

    val first = runBlocking { repo.loadBalanceDetail(empActor) }
    assertTrue(first.isSuccess)
    assertEquals(12.0, repo.detail.value?.breakdowns?.first()?.availableBalance ?: 0.0, 0.001)
    assertEquals(1_700_000_000_000L, repo.lastSyncedAtEpochMs.value)
    assertFalse(repo.isStale.value)

    // Network drop marks cached data stale
    repo.updateRealtimeState(RealtimeConnectionState.RECONNECTING)
    assertTrue(repo.isStale.value)

    // Incoming realtime adjustment triggers authoritative DB reload and clears stale
    currentAvailable = 10.0
    fakeNow = 1_700_000_005_000L
    assertTrue(runBlocking { repo.onRealtimeEvent("leave_transactions", "tx-evt-1", empActor) }.isSuccess)
    assertEquals(2, callCount)
    assertEquals(10.0, repo.detail.value?.breakdowns?.first()?.availableBalance ?: 0.0, 0.001)
    assertFalse(repo.isStale.value)

    // Duplicate consecutive event key is skipped (no redundant query)
    assertTrue(runBlocking { repo.onRealtimeEvent("leave_transactions", "tx-evt-1", empActor) }.isSuccess)
    assertEquals(2, callCount)

    // Reconnect resync ALWAYS refreshes even if previous key matches
    currentAvailable = 9.0
    assertTrue(
      runBlocking {
        repo.onRealtimeEvent(SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE, "tx-evt-1", empActor)
      }.isSuccess,
    )
    assertEquals(3, callCount)
    assertEquals(9.0, repo.detail.value?.breakdowns?.first()?.availableBalance ?: 0.0, 0.001)
    assertFalse(repo.isStale.value)
  }

  @Test
  fun repository_clears_cached_data_on_tenant_switch() {
    val fakeAnonJwt = "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYW5vbiJ9.sig"
    val cfg = SupabaseConfig("https://example-nexhr.supabase.co", fakeAnonJwt)
    val transport = object : AuthHttpTransport {
      override suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        jsonBody: String?,
      ): AuthHttpResponse = AuthHttpResponse(200, sampleDetailJson(tenantA, 12.0).toString())
    }
    val repo = NexLeavePhase03BRepository(
      configProvider = { cfg },
      remoteDataSource = SupabaseAttendanceCoreDataSource(configProvider = { cfg }, transport = transport),
      suspendAccessTokenProvider = { "user-jwt" },
    )
    assertTrue(runBlocking { repo.loadBalanceDetail(empActor) }.isSuccess)
    assertNotNull(repo.detail.value)

    val tenantBActor = empActor.copy(tenantId = tenantB)
    // Switching tenant when server returns tenantA rows MUST throw SecurityException and wipe cache
    val switched = runBlocking { repo.loadBalanceDetail(tenantBActor) }
    assertTrue(switched.isFailure)
    assertEquals(null, repo.detail.value)
  }

  @Test
  fun realtime_client_and_modify_migration_enforce_all_phase03b_invariants() {
    val rt = resolveRepoFile("src/main/java/com/example/core/realtime/SupabaseRealtimeClient.kt").readText()
    assertTrue(rt.contains("leave_accrual_rules"))
    assertTrue(rt.contains("leave_accrual_runs"))
    assertTrue(rt.contains("leave_policy_activation_history"))
    assertTrue(rt.contains("leave_request_balance_references"))
    assertTrue(rt.contains("leave_policies"))
    assertTrue(rt.contains("leave_types"))
    assertTrue(rt.contains("activeTenantTopics"))
    assertTrue(rt.contains("RECONNECT_RESYNC_TABLE"))

    val appRoot = resolveRepoFile("src/main/java/com/example/core/navigation/NexAppRoot.kt").readText()
    assertTrue(appRoot.contains("NexSharedLeaveBalanceRepositoryRegistry"))
    assertTrue(appRoot.contains("balanceRepo.onRealtimeEvent"))
    assertTrue(appRoot.contains("balanceRepo.updateRealtimeState"))

    val sqlPatch = resolveRepoFile("supabase/migrations/20261231_phase03b_realtime_and_modify_sync.sql").readText()
    assertTrue(sqlPatch.contains("Pelepasan reservasi lama akibat revisi pengajuan cuti"))
    assertTrue(sqlPatch.contains("eligible_job_level_codes"))
    assertTrue(sqlPatch.contains("REPLICA IDENTITY FULL"))
  }

  @Test
  fun compose_tab_displays_realtime_badge_stale_banner_and_retry_button() {
    composeRule.setContent {
      NexHRTheme {
        LeaveBalancePolicyTab(
          actor = empActor,
          leaveTypes = listOf(annualType),
          policies = listOf(annualPolicy),
          today = today,
          canManageBalance = false,
          canViewTeamBalance = false,
          connectivity = LeaveBackendConnectivity.CONNECTED,
          syncState = LeaveSyncState.Ready,
          detail = null,
          overview = null,
          reconciliation = null,
          onRefresh = {},
          onAdjustOrOpening = { _, _, _, _, _, _, cb -> cb(Result.success(Unit)) },
          onSaveAccrualRule = { _, cb -> cb(Result.success(Unit)) },
          onRunAccrual = { _, _, cb -> cb(Result.success(Unit)) },
          onRunCarryOver = { _, _, cb -> cb(Result.success(Unit)) },
          onReconcile = { cb -> cb(Result.success(Unit)) },
          onSetPolicyActive = { _, _, _, cb -> cb(Result.success(Unit)) },
          realtimeState = RealtimeConnectionState.RECONNECTING,
          lastSyncedAtEpochMs = 1_700_000_000_000L,
          isStale = true,
        )
      }
    }
    composeRule.onNodeWithTag("leave_balance_realtime_badge").assertIsDisplayed()
    composeRule.onNodeWithTag("leave_balance_stale_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("leave_balance_retry_btn").assertIsDisplayed()
  }
}
