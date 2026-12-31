package com.example.feature.leave.engine

import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.domain.model.LeaveTransactionType
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * NEXHR PHASE 03B — PURE KOTLIN LEAVE BALANCE & POLICY ENGINE
 *
 * Uses scaled integer basis points (SCALE = 100.0) to eliminate floating-point drift
 * and mirrors `20261231_phase03b_leave_balance_policy_engine.sql` formulas identically.
 * Never mutates or deletes existing [LeaveLedgerEntry] records.
 */
class LeavePhase03BBalanceEngine(
  private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
  companion object {
    private const val SCALE = 100.0

    fun toScaled(value: Double): Long = (value * SCALE).roundToLong()
    fun fromScaled(scaled: Long): Double = scaled / SCALE

    private val POLICY_MANAGE_ROLES = setOf("TENANT_OWNER", "TENANT_ADMIN", "HR_ADMIN", "HR_MANAGER")
    private val BALANCE_MANAGE_ROLES = setOf("TENANT_OWNER", "TENANT_ADMIN", "HR_ADMIN", "HR_MANAGER")
    private val TEAM_VIEW_ROLES = setOf("BRANCH_MANAGER", "DEPARTMENT_MANAGER", "SUPERVISOR")

    fun daysInMonth(year: Int, month: Int): Int =
      when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
        else -> 30
      }

    fun monthsBetween(start: AttendanceDate, end: AttendanceDate): Int {
      var months = (end.year - start.year) * 12 + (end.month - start.month)
      if (end.day < start.day) months -= 1
      return months.coerceAtLeast(0)
    }

    fun addMonths(date: AttendanceDate, months: Int): AttendanceDate {
      val total = (date.year * 12 + (date.month - 1)) + months
      val newYear = total / 12
      val newMonth = (total % 12) + 1
      val newDay = date.day.coerceAtMost(daysInMonth(newYear, newMonth))
      return AttendanceDate(newYear, newMonth, newDay)
    }
  }

  private fun hasPermission(actor: AttendanceActorContext, roleSet: Set<String>): Boolean =
    actor.role.name in roleSet

  /**
   * Computes exact Phase 03B balance breakdown from immutable ledger entries.
   * Formula:
   *   availableBalance = opening + accrued + carryOver + adjustment - used - pendingReserved - expired
   */
  fun calculateBreakdown(
    tenantId: String,
    employeeId: String,
    leaveType: LeaveTypeConfig,
    entries: List<LeaveLedgerEntry>,
    activePolicy: LeavePolicyFoundation? = null,
    today: AttendanceDate? = null,
  ): LeaveBalanceBreakdown {
    val relevant =
      entries.filter {
        it.tenantId == tenantId &&
          it.employeeId == employeeId &&
          it.leaveTypeId == leaveType.id &&
          !it.isExpired
      }

    var opening = 0L
    var accrued = 0L
    var carryOver = 0L
    var adjustment = 0L
    var posAdj = 0L
    var negAdjAbs = 0L
    var usedRaw = 0L
    var reservedRaw = 0L
    var expired = 0L
    var nextExpiry: AttendanceDate? = null

    relevant.forEach { tx ->
      val qty = toScaled(tx.quantity)
      when (tx.transactionType) {
        LeaveTransactionType.OPENING_BALANCE -> opening += qty
        LeaveTransactionType.ACCRUAL -> accrued += qty
        LeaveTransactionType.CARRY_OVER -> carryOver += qty
        LeaveTransactionType.ADJUSTMENT -> {
          adjustment += qty
          if (qty >= 0L) posAdj += qty else negAdjAbs += abs(qty)
        }
        LeaveTransactionType.USAGE -> usedRaw += abs(qty)
        LeaveTransactionType.REVERSAL -> usedRaw -= abs(qty)
        LeaveTransactionType.RESERVATION -> reservedRaw += abs(qty)
        LeaveTransactionType.RESERVATION_RELEASE -> reservedRaw -= abs(qty)
        LeaveTransactionType.EXPIRATION -> expired += abs(qty)
      }
      val exp = tx.expiresAt
      if (exp != null && (today == null || exp >= today)) {
        if (nextExpiry == null || exp < nextExpiry!!) nextExpiry = exp
      }
    }

    val safeUsed = usedRaw.coerceAtLeast(0L)
    val safeReserved = reservedRaw.coerceAtLeast(0L)
    val totalQuota = opening + accrued + carryOver + posAdj
    val available = opening + accrued + carryOver + adjustment - safeUsed - safeReserved - expired

    return LeaveBalanceBreakdown(
      tenantId = tenantId,
      employeeId = employeeId,
      leaveTypeId = leaveType.id,
      leaveTypeCode = leaveType.code,
      leaveTypeName = leaveType.name,
      unit = leaveType.unit.name,
      usesBalance = leaveType.usesBalance,
      openingBalance = fromScaled(opening),
      accruedBalance = fromScaled(accrued),
      carryOverBalance = fromScaled(carryOver),
      adjustmentBalance = fromScaled(adjustment),
      usedBalance = fromScaled(safeUsed),
      pendingReserved = fromScaled(safeReserved),
      expiredUnits = fromScaled(expired),
      availableBalance = fromScaled(available),
      totalQuota = fromScaled(totalQuota),
      hasLedgerData = relevant.isNotEmpty(),
      nextExpiryDate = nextExpiry,
      activePolicyVersion = activePolicy?.version,
      legalVerificationStatus =
        activePolicy?.legalVerificationStatus ?: LeaveLegalVerificationStatus.NEEDS_LEGAL_CONFIGURATION,
    )
  }

  /** Calculates prorated accrual units respecting join date and optional maxBalanceCap. */
  fun calculateProratedAccrual(
    rule: LeaveAccrualRuleConfig,
    asOfDate: AttendanceDate,
    joinDate: AttendanceDate?,
    currentAvailableBalance: Double,
  ): Double {
    if (rule.accrualFrequency == AccrualFrequency.NONE || rule.amountPerCycle <= 0.0) return 0.0
    var amount = rule.amountPerCycle
    if (rule.prorateOnJoin && joinDate != null) {
      when {
        rule.prorationMethod == ProrationMethod.FIRST_HALF_CUTOFF &&
          joinDate.year == asOfDate.year && joinDate.month == asOfDate.month -> {
          amount = if (joinDate.day <= 15) rule.amountPerCycle else rule.amountPerCycle / 2.0
        }
        rule.prorationMethod == ProrationMethod.DAILY_CALENDAR &&
          joinDate.year == asOfDate.year && joinDate.month == asOfDate.month -> {
          val dim = daysInMonth(asOfDate.year, asOfDate.month)
          val remaining = (dim - joinDate.day + 1).coerceAtLeast(0)
          amount = rule.amountPerCycle * (remaining.toDouble() / dim.coerceAtLeast(1).toDouble())
        }
        rule.prorationMethod == ProrationMethod.MONTHLY_JOIN_DATE &&
          rule.accrualFrequency == AccrualFrequency.ANNUAL &&
          joinDate.year == asOfDate.year -> {
          val remainingMonths = (12 - joinDate.month + 1).coerceIn(0, 12)
          amount = rule.amountPerCycle * (remainingMonths.toDouble() / 12.0)
        }
      }
    }
    var scaledAmount = toScaled(amount)
    val cap = rule.maxBalanceCap
    if (cap != null) {
      val room = (toScaled(cap) - toScaled(currentAvailableBalance)).coerceAtLeast(0L)
      scaledAmount = minOf(scaledAmount, room)
    }
    return fromScaled(scaledAmount.coerceAtLeast(0L))
  }

  /** Calculates carry-over and expiration split for year/cycle close. */
  fun calculateCarryOverAndExpiration(
    availableBalance: Double,
    carryOverEnabled: Boolean,
    maxCarryOverUnits: Double,
  ): Pair<Double, Double> {
    val availScaled = toScaled(availableBalance).coerceAtLeast(0L)
    if (availScaled == 0L) return 0.0 to 0.0
    val carryScaled =
      if (carryOverEnabled && maxCarryOverUnits > 0.0) {
        minOf(availScaled, toScaled(maxCarryOverUnits))
      } else {
        0L
      }
    val expireScaled = (availScaled - carryScaled).coerceAtLeast(0L)
    return fromScaled(carryScaled) to fromScaled(expireScaled)
  }

  fun upsertAccrualRule(
    state: LeaveBalancePolicyState,
    actor: AttendanceActorContext,
    policies: List<LeavePolicyFoundation>,
    rule: LeaveAccrualRuleConfig,
  ): Result<Pair<LeaveBalancePolicyState, LeaveAccrualRuleConfig>> {
    if (!hasPermission(actor, POLICY_MANAGE_ROLES)) {
      return Result.failure(SecurityException("Tidak memiliki izin mengelola aturan akrual cuti."))
    }
    if (rule.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas tenant ditolak."))
    }
    val policy = policies.firstOrNull { it.id == rule.leavePolicyId && it.tenantId == actor.tenantId }
      ?: return Result.failure(IllegalArgumentException("Kebijakan cuti tidak ditemukan pada tenant ini."))
    if (rule.amountPerCycle < 0.0) {
      return Result.failure(IllegalArgumentException("Jumlah akrual per siklus tidak boleh negatif."))
    }
    if (rule.maxBalanceCap != null && rule.maxBalanceCap < 0.0) {
      return Result.failure(IllegalArgumentException("Batas maksimum saldo tidak boleh negatif."))
    }
    if (rule.maxCarryOverUnits < 0.0) {
      return Result.failure(IllegalArgumentException("Batas carry-over tidak boleh negatif."))
    }
    if (rule.minServiceMonths < 0) {
      return Result.failure(IllegalArgumentException("Minimum masa kerja tidak boleh negatif."))
    }
    if (rule.effectiveTo != null && rule.effectiveTo < rule.effectiveFrom) {
      return Result.failure(IllegalArgumentException("Tanggal akhir aturan mendahului tanggal berlaku."))
    }

    val existing = state.accrualRules.firstOrNull {
      it.tenantId == actor.tenantId && it.leavePolicyId == policy.id
    }
    val saved = rule.copy(
      id = existing?.id ?: rule.id.ifBlank { UUID.randomUUID().toString() },
      updatedAtEpochMs = clockEpochMs(),
    )
    val nextRules = state.accrualRules.filterNot {
      it.tenantId == actor.tenantId && it.leavePolicyId == policy.id
    } + saved
    return Result.success(state.copy(accrualRules = nextRules) to saved)
  }

  fun setPolicyActive(
    state: LeaveBalancePolicyState,
    actor: AttendanceActorContext,
    policies: List<LeavePolicyFoundation>,
    policyId: String,
    isActive: Boolean,
    reason: String,
  ): Result<Pair<LeaveBalancePolicyState, LeavePolicyActivationRecord>> {
    if (!hasPermission(actor, POLICY_MANAGE_ROLES)) {
      return Result.failure(SecurityException("Tidak memiliki izin mengubah status kebijakan cuti."))
    }
    if (reason.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Alasan perubahan status kebijakan minimal 5 karakter."))
    }
    val policy = policies.firstOrNull { it.id == policyId && it.tenantId == actor.tenantId }
      ?: return Result.failure(IllegalArgumentException("Kebijakan cuti tidak ditemukan pada tenant ini."))
    val prev = state.policyActiveById[policyId] ?: true
    val record = LeavePolicyActivationRecord(
      id = UUID.randomUUID().toString(),
      tenantId = actor.tenantId,
      leavePolicyId = policy.id,
      policyVersion = policy.version,
      previousActive = prev,
      newActive = isActive,
      reason = reason.trim(),
      changedByUserId = actor.authUserId,
      actorRole = actor.role.name,
      changedAtEpochMs = clockEpochMs(),
    )
    return Result.success(
      state.copy(
        policyActiveById = state.policyActiveById + (policy.id to isActive),
        policyActivationHistory = listOf(record) + state.policyActivationHistory,
      ) to record,
    )
  }

  fun grantOpeningBalance(
    state: LeaveBalancePolicyState,
    actor: AttendanceActorContext,
    leaveTypes: List<LeaveTypeConfig>,
    policies: List<LeavePolicyFoundation>,
    employeeId: String,
    leaveTypeId: String,
    quantity: Double,
    effectiveDate: AttendanceDate,
    expiresAt: AttendanceDate?,
    reason: String,
    idempotencyKey: String,
  ): Result<Pair<LeaveBalancePolicyState, LeaveLedgerEntry>> {
    if (!hasPermission(actor, BALANCE_MANAGE_ROLES)) {
      return Result.failure(SecurityException("Tidak memiliki izin menetapkan saldo awal cuti."))
    }
    if (quantity <= 0.0) {
      return Result.failure(IllegalArgumentException("Jumlah saldo awal harus lebih besar dari 0."))
    }
    if (reason.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Alasan pemberian saldo awal minimal 5 karakter."))
    }
    if (idempotencyKey.isBlank()) {
      return Result.failure(IllegalArgumentException("idempotencyKey wajib diisi."))
    }
    if (expiresAt != null && expiresAt < effectiveDate) {
      return Result.failure(IllegalArgumentException("Tanggal kedaluwarsa mendahului tanggal efektif."))
    }
    state.ledgerEntries.firstOrNull {
      it.tenantId == actor.tenantId && it.idempotencyKey == idempotencyKey.trim()
    }?.let { existing ->
      return Result.success(state to existing)
    }
    if (leaveTypes.none { it.id == leaveTypeId && it.tenantId == actor.tenantId }) {
      return Result.failure(IllegalArgumentException("Jenis cuti tidak ditemukan pada tenant ini."))
    }
    val activePolicy = policies
      .filter { it.tenantId == actor.tenantId && it.leaveTypeId == leaveTypeId && (state.policyActiveById[it.id] ?: true) }
      .maxByOrNull { it.version }

    val entry = LeaveLedgerEntry(
      id = UUID.randomUUID().toString(),
      tenantId = actor.tenantId,
      employeeId = employeeId,
      leaveTypeId = leaveTypeId,
      transactionType = LeaveTransactionType.OPENING_BALANCE,
      quantity = fromScaled(toScaled(quantity)),
      effectiveDate = effectiveDate,
      createdBy = actor.authUserId,
      actorRole = actor.role.name,
      reason = reason.trim(),
      source = "HR_OPENING_BALANCE",
      idempotencyKey = idempotencyKey.trim(),
      policyId = activePolicy?.id,
      policyVersion = activePolicy?.version,
      expiresAt = expiresAt,
      createdAtEpochMs = clockEpochMs(),
    )
    return Result.success(state.copy(ledgerEntries = listOf(entry) + state.ledgerEntries) to entry)
  }

  fun adjustBalance(
    state: LeaveBalancePolicyState,
    actor: AttendanceActorContext,
    leaveTypes: List<LeaveTypeConfig>,
    policies: List<LeavePolicyFoundation>,
    employeeId: String,
    leaveTypeId: String,
    quantity: Double,
    effectiveDate: AttendanceDate,
    reason: String,
    idempotencyKey: String,
    isReversal: Boolean = false,
    reversesTransactionId: String? = null,
  ): Result<Pair<LeaveBalancePolicyState, LeaveLedgerEntry>> {
    if (!hasPermission(actor, BALANCE_MANAGE_ROLES)) {
      return Result.failure(SecurityException("Tidak memiliki izin melakukan penyesuaian saldo cuti."))
    }
    if (idempotencyKey.isBlank()) {
      return Result.failure(IllegalArgumentException("idempotencyKey wajib diisi."))
    }
    if (reason.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Alasan penyesuaian minimal 5 karakter."))
    }
    state.ledgerEntries.firstOrNull {
      it.tenantId == actor.tenantId && it.idempotencyKey == idempotencyKey.trim()
    }?.let { existing ->
      return Result.success(state to existing)
    }
    val leaveType = leaveTypes.firstOrNull { it.id == leaveTypeId && it.tenantId == actor.tenantId }
      ?: return Result.failure(IllegalArgumentException("Jenis cuti tidak ditemukan pada tenant ini."))
    val activePolicy = policies
      .filter { it.tenantId == actor.tenantId && it.leaveTypeId == leaveTypeId && (state.policyActiveById[it.id] ?: true) }
      .maxByOrNull { it.version }

    val txType: LeaveTransactionType
    val finalQty: Double
    if (isReversal) {
      val targetId = reversesTransactionId
        ?: return Result.failure(IllegalArgumentException("REVERSAL wajib mereferensikan transaksi asal."))
      val original = state.ledgerEntries.firstOrNull {
        it.id == targetId && it.tenantId == actor.tenantId && it.employeeId == employeeId && it.leaveTypeId == leaveTypeId
      } ?: return Result.failure(IllegalArgumentException("Transaksi asal tidak ditemukan."))
      if (state.ledgerEntries.any { it.tenantId == actor.tenantId && it.reversesTransactionId == targetId }) {
        return Result.failure(IllegalStateException("Transaksi sudah pernah dibalik (double reversal ditolak)."))
      }
      txType = LeaveTransactionType.REVERSAL
      finalQty = abs(original.quantity)
    } else {
      val scaled = toScaled(quantity)
      if (scaled == 0L) return Result.failure(IllegalArgumentException("Nilai penyesuaian tidak boleh 0."))
      txType = LeaveTransactionType.ADJUSTMENT
      finalQty = fromScaled(scaled)
      if (scaled < 0L && activePolicy?.allowNegativeBalance != true) {
        val current = calculateBreakdown(actor.tenantId, employeeId, leaveType, state.ledgerEntries, activePolicy)
        if (toScaled(current.availableBalance) + scaled < 0L) {
          return Result.failure(
            IllegalStateException(
              "Penyesuaian menyebabkan saldo negatif (tersedia: ${current.availableBalance}, penyesuaian: $finalQty).",
            ),
          )
        }
      }
    }

    val entry = LeaveLedgerEntry(
      id = UUID.randomUUID().toString(),
      tenantId = actor.tenantId,
      employeeId = employeeId,
      leaveTypeId = leaveTypeId,
      transactionType = txType,
      quantity = finalQty,
      effectiveDate = effectiveDate,
      referenceId = reversesTransactionId,
      createdBy = actor.authUserId,
      actorRole = actor.role.name,
      reason = reason.trim(),
      source = "HR_MANUAL_ADJUSTMENT",
      idempotencyKey = idempotencyKey.trim(),
      policyId = activePolicy?.id,
      policyVersion = activePolicy?.version,
      reversesTransactionId = reversesTransactionId,
      createdAtEpochMs = clockEpochMs(),
    )
    return Result.success(state.copy(ledgerEntries = listOf(entry) + state.ledgerEntries) to entry)
  }

  fun runAccrualCycle(
    state: LeaveBalancePolicyState,
    actor: AttendanceActorContext,
    leaveTypes: List<LeaveTypeConfig>,
    policies: List<LeavePolicyFoundation>,
    leaveTypeId: String,
    periodKey: String,
    asOfDate: AttendanceDate,
    idempotencyKey: String,
  ): Result<Pair<LeaveBalancePolicyState, LeaveAccrualRunRecord>> {
    if (!hasPermission(actor, BALANCE_MANAGE_ROLES)) {
      return Result.failure(SecurityException("Tidak memiliki izin menjalankan akrual cuti."))
    }
    val normPeriod = periodKey.trim().uppercase()
    val normIdem = idempotencyKey.trim()
    if (normPeriod.isEmpty() || normIdem.isEmpty()) {
      return Result.failure(IllegalArgumentException("periodKey dan idempotencyKey wajib diisi."))
    }
    state.accrualRuns.firstOrNull { it.tenantId == actor.tenantId && it.idempotencyKey == normIdem }?.let {
      return Result.success(state to it)
    }
    val leaveType = leaveTypes.firstOrNull { it.id == leaveTypeId && it.tenantId == actor.tenantId }
      ?: return Result.failure(IllegalArgumentException("Jenis cuti tidak ditemukan."))
    val policy = policies
      .filter {
        it.tenantId == actor.tenantId &&
          it.leaveTypeId == leaveType.id &&
          (state.policyActiveById[it.id] ?: true) &&
          it.effectiveFrom <= asOfDate &&
          (it.effectiveTo == null || it.effectiveTo >= asOfDate)
      }
      .maxByOrNull { it.version }
      ?: return Result.failure(IllegalStateException("Tidak ada kebijakan aktif untuk jenis cuti ini."))
    val rule = state.accrualRules.firstOrNull {
      it.tenantId == actor.tenantId &&
        it.leavePolicyId == policy.id &&
        it.isActive &&
        it.effectiveFrom <= asOfDate &&
        (it.effectiveTo == null || it.effectiveTo >= asOfDate)
    } ?: return Result.failure(IllegalStateException("Aturan akrual aktif belum dikonfigurasi."))

    var processed = 0
    var skipped = 0
    var totalUnits = 0L
    val newEntries = mutableListOf<LeaveLedgerEntry>()
    val existingKeys = state.ledgerEntries.filter { it.tenantId == actor.tenantId }.mapNotNull { it.idempotencyKey }.toMutableSet()

    state.employees
      .filter { it.tenantId == actor.tenantId && it.lifecycleState.uppercase() in setOf("ACTIVE", "PROBATION", "ONBOARDING") }
      .forEach { emp ->
        if (rule.eligibleEmploymentStatuses.isNotEmpty() && emp.employmentStatus.uppercase() !in rule.eligibleEmploymentStatuses) {
          skipped++; return@forEach
        }
        if (rule.eligibleJobLevelCodes.isNotEmpty() && (emp.jobLevelCode == null || emp.jobLevelCode.uppercase() !in rule.eligibleJobLevelCodes)) {
          skipped++; return@forEach
        }
        val minTenure = maxOf(rule.minServiceMonths, policy.minTenureMonths)
        if (emp.joinDate != null && monthsBetween(emp.joinDate, asOfDate) < minTenure) {
          skipped++; return@forEach
        }
        val txIdem = "accrual|${leaveType.id}|${emp.employeeId}|$normPeriod"
        if (txIdem in existingKeys) {
          skipped++; return@forEach
        }
        val currentAvail = calculateBreakdown(
          actor.tenantId,
          emp.employeeId,
          leaveType,
          newEntries + state.ledgerEntries,
          policy,
          asOfDate,
        ).availableBalance
        val units = calculateProratedAccrual(rule, asOfDate, emp.joinDate, currentAvail)
        if (units <= 0.0) {
          skipped++; return@forEach
        }
        val expiresAt = rule.expirationMonths?.let { addMonths(asOfDate, it) }
        newEntries += LeaveLedgerEntry(
          id = UUID.randomUUID().toString(),
          tenantId = actor.tenantId,
          employeeId = emp.employeeId,
          leaveTypeId = leaveType.id,
          transactionType = LeaveTransactionType.ACCRUAL,
          quantity = units,
          effectiveDate = asOfDate,
          createdBy = actor.authUserId,
          actorRole = actor.role.name,
          reason = "Akrual otomatis periode $normPeriod",
          source = "ACCRUAL_ENGINE",
          idempotencyKey = txIdem,
          policyId = policy.id,
          policyVersion = policy.version,
          expiresAt = expiresAt,
          createdAtEpochMs = clockEpochMs(),
        )
        existingKeys += txIdem
        processed++
        totalUnits += toScaled(units)
      }

    val run = LeaveAccrualRunRecord(
      id = UUID.randomUUID().toString(),
      tenantId = actor.tenantId,
      runType = "ACCRUAL",
      periodKey = normPeriod,
      leaveTypeId = leaveType.id,
      policyId = policy.id,
      policyVersion = policy.version,
      status = "COMPLETED",
      processedCount = processed,
      skippedCount = skipped,
      totalUnitsApplied = fromScaled(totalUnits),
      idempotencyKey = normIdem,
      executedByUserId = actor.authUserId,
      actorRole = actor.role.name,
      createdAtEpochMs = clockEpochMs(),
    )
    return Result.success(
      state.copy(
        ledgerEntries = newEntries + state.ledgerEntries,
        accrualRuns = listOf(run) + state.accrualRuns,
      ) to run,
    )
  }

  fun runCarryOverAndExpirationCycle(
    state: LeaveBalancePolicyState,
    actor: AttendanceActorContext,
    leaveTypes: List<LeaveTypeConfig>,
    policies: List<LeavePolicyFoundation>,
    leaveTypeId: String,
    periodKey: String,
    asOfDate: AttendanceDate,
    idempotencyKey: String,
  ): Result<Pair<LeaveBalancePolicyState, LeaveAccrualRunRecord>> {
    if (!hasPermission(actor, BALANCE_MANAGE_ROLES)) {
      return Result.failure(SecurityException("Tidak memiliki izin menjalankan carry-over dan kedaluwarsa."))
    }
    val normPeriod = periodKey.trim().uppercase()
    val normIdem = idempotencyKey.trim()
    state.accrualRuns.firstOrNull { it.tenantId == actor.tenantId && it.idempotencyKey == normIdem }?.let {
      return Result.success(state to it)
    }
    val leaveType = leaveTypes.firstOrNull { it.id == leaveTypeId && it.tenantId == actor.tenantId }
      ?: return Result.failure(IllegalArgumentException("Jenis cuti tidak ditemukan."))
    val policy = policies
      .filter { it.tenantId == actor.tenantId && it.leaveTypeId == leaveType.id && (state.policyActiveById[it.id] ?: true) }
      .maxByOrNull { it.version }
      ?: return Result.failure(IllegalStateException("Kebijakan aktif tidak ditemukan."))
    val rule = state.accrualRules.firstOrNull { it.tenantId == actor.tenantId && it.leavePolicyId == policy.id }
      ?: return Result.failure(IllegalStateException("Aturan carry-over belum dikonfigurasi."))

    var processed = 0
    var skipped = 0
    var totalExpired = 0L
    val newEntries = mutableListOf<LeaveLedgerEntry>()
    val carryExpiry = rule.carryOverExpiryMonths?.let { addMonths(asOfDate, it) }

    state.employees.filter { it.tenantId == actor.tenantId }.forEach { emp ->
      val prefix = "carryexp|${leaveType.id}|${emp.employeeId}|$normPeriod"
      if (state.ledgerEntries.any { it.tenantId == actor.tenantId && it.idempotencyKey?.startsWith(prefix) == true }) {
        skipped++; return@forEach
      }
      val avail = calculateBreakdown(
        actor.tenantId,
        emp.employeeId,
        leaveType,
        state.ledgerEntries,
        policy,
        asOfDate,
      ).availableBalance
      if (avail <= 0.0) {
        skipped++; return@forEach
      }
      val (carry, expire) = calculateCarryOverAndExpiration(avail, rule.carryOverEnabled, rule.maxCarryOverUnits)
      if (expire > 0.0) {
        newEntries += LeaveLedgerEntry(
          id = UUID.randomUUID().toString(),
          tenantId = actor.tenantId,
          employeeId = emp.employeeId,
          leaveTypeId = leaveType.id,
          transactionType = LeaveTransactionType.EXPIRATION,
          quantity = expire,
          effectiveDate = asOfDate,
          createdBy = actor.authUserId,
          actorRole = actor.role.name,
          reason = "Kedaluwarsa sisa cuti periode $normPeriod",
          source = "EXPIRATION_ENGINE",
          idempotencyKey = "$prefix|exp",
          policyId = policy.id,
          policyVersion = policy.version,
          createdAtEpochMs = clockEpochMs(),
        )
        totalExpired += toScaled(expire)
      }
      if (carry > 0.0) {
        newEntries += LeaveLedgerEntry(
          id = UUID.randomUUID().toString(),
          tenantId = actor.tenantId,
          employeeId = emp.employeeId,
          leaveTypeId = leaveType.id,
          transactionType = LeaveTransactionType.EXPIRATION,
          quantity = carry,
          effectiveDate = asOfDate,
          createdBy = actor.authUserId,
          actorRole = actor.role.name,
          reason = "Penutupan pool sebelum carry-over $normPeriod",
          source = "CARRY_OVER_ENGINE",
          idempotencyKey = "$prefix|close",
          policyId = policy.id,
          policyVersion = policy.version,
          createdAtEpochMs = clockEpochMs(),
        )
        newEntries += LeaveLedgerEntry(
          id = UUID.randomUUID().toString(),
          tenantId = actor.tenantId,
          employeeId = emp.employeeId,
          leaveTypeId = leaveType.id,
          transactionType = LeaveTransactionType.CARRY_OVER,
          quantity = carry,
          effectiveDate = asOfDate,
          createdBy = actor.authUserId,
          actorRole = actor.role.name,
          reason = "Carry-over saldo dari periode $normPeriod",
          source = "CARRY_OVER_ENGINE",
          idempotencyKey = "$prefix|carry",
          policyId = policy.id,
          policyVersion = policy.version,
          expiresAt = carryExpiry,
          createdAtEpochMs = clockEpochMs(),
        )
      }
      processed++
    }

    val run = LeaveAccrualRunRecord(
      id = UUID.randomUUID().toString(),
      tenantId = actor.tenantId,
      runType = "CARRY_OVER_EXPIRATION",
      periodKey = normPeriod,
      leaveTypeId = leaveType.id,
      policyId = policy.id,
      policyVersion = policy.version,
      status = "COMPLETED",
      processedCount = processed,
      skippedCount = skipped,
      totalUnitsApplied = fromScaled(totalExpired),
      idempotencyKey = normIdem,
      executedByUserId = actor.authUserId,
      actorRole = actor.role.name,
      createdAtEpochMs = clockEpochMs(),
    )
    return Result.success(
      state.copy(
        ledgerEntries = newEntries + state.ledgerEntries,
        accrualRuns = listOf(run) + state.accrualRuns,
      ) to run,
    )
  }

  /** Reconciles Phase 03B breakdown available balance vs legacy quota/used formula. */
  fun reconcileLedger(
    state: LeaveBalancePolicyState,
    tenantId: String,
    leaveTypes: List<LeaveTypeConfig>,
  ): LeaveReconciliationResult {
    val grouped = state.ledgerEntries.filter { it.tenantId == tenantId && !it.isExpired }
      .groupBy { it.employeeId to it.leaveTypeId }
    val mismatches = mutableListOf<LeaveReconciliationMismatch>()
    grouped.forEach { (key, txs) ->
      val (empId, typeId) = key
      val leaveType = leaveTypes.firstOrNull { it.id == typeId && it.tenantId == tenantId } ?: return@forEach
      val bd = calculateBreakdown(tenantId, empId, leaveType, txs)
      var legacyQuota = 0L
      var legacyUsed = 0L
      var legacyRes = 0L
      var legacyExp = 0L
      txs.forEach { tx ->
        val q = toScaled(tx.quantity)
        when (tx.transactionType) {
          LeaveTransactionType.OPENING_BALANCE,
          LeaveTransactionType.ACCRUAL,
          LeaveTransactionType.CARRY_OVER -> legacyQuota += q
          LeaveTransactionType.ADJUSTMENT -> if (q >= 0L) legacyQuota += q else legacyUsed += abs(q)
          LeaveTransactionType.USAGE -> legacyUsed += abs(q)
          LeaveTransactionType.REVERSAL -> legacyUsed -= abs(q)
          LeaveTransactionType.RESERVATION -> legacyRes += abs(q)
          LeaveTransactionType.RESERVATION_RELEASE -> legacyRes -= abs(q)
          LeaveTransactionType.EXPIRATION -> legacyExp += abs(q)
        }
      }
      val legacyAvail = fromScaled(legacyQuota - legacyUsed.coerceAtLeast(0L) - legacyRes.coerceAtLeast(0L) - legacyExp)
      val drift = bd.availableBalance - legacyAvail
      if (abs(drift) > 0.001) {
        mismatches += LeaveReconciliationMismatch(empId, typeId, bd.availableBalance, legacyAvail, drift)
      }
    }
    return LeaveReconciliationResult(
      checkedCount = grouped.size,
      mismatchCount = mismatches.size,
      isConsistent = mismatches.isEmpty(),
      mismatches = mismatches,
      checkedAtLabel = "Baru saja",
    )
  }

  /** Role-scoped employee overview for Manager (team only) or HR/Admin (all tenant employees). */
  fun resolveOverview(
    state: LeaveBalancePolicyState,
    actor: AttendanceActorContext,
    leaveTypes: List<LeaveTypeConfig>,
    policies: List<LeavePolicyFoundation>,
    today: AttendanceDate,
  ): LeaveBalanceOverviewPayload {
    val canManage = hasPermission(actor, BALANCE_MANAGE_ROLES)
    val canTeam = hasPermission(actor, TEAM_VIEW_ROLES)
    if (!canManage && !canTeam) {
      return LeaveBalanceOverviewPayload(emptyList(), emptyList(), emptyList(), emptyList())
    }
    val visibleEmployees = state.employees.filter { emp ->
      emp.tenantId == actor.tenantId && (
        canManage ||
          emp.managerEmployeeId == actor.employeeId ||
          (actor.departmentId != null && emp.departmentId == actor.departmentId)
      )
    }
    val balanceTypes = leaveTypes.filter { it.tenantId == actor.tenantId && it.usesBalance }
    val rows = buildList {
      visibleEmployees.forEach { emp ->
        balanceTypes.forEach { lt ->
          val activePolicy = policies
            .filter { it.tenantId == actor.tenantId && it.leaveTypeId == lt.id && (state.policyActiveById[it.id] ?: true) }
            .maxByOrNull { it.version }
          val bd = calculateBreakdown(actor.tenantId, emp.employeeId, lt, state.ledgerEntries, activePolicy, today)
          add(
            EmployeeBalanceOverviewRow(
              employeeId = emp.employeeId,
              employeeName = emp.employeeName,
              employmentStatus = emp.employmentStatus,
              departmentId = emp.departmentId,
              jobLevelCode = emp.jobLevelCode,
              leaveTypeId = lt.id,
              leaveTypeCode = lt.code,
              leaveTypeName = lt.name,
              openingBalance = bd.openingBalance,
              accruedBalance = bd.accruedBalance,
              carryOverBalance = bd.carryOverBalance,
              adjustmentBalance = bd.adjustmentBalance,
              usedBalance = bd.usedBalance,
              pendingReserved = bd.pendingReserved,
              expiredUnits = bd.expiredUnits,
              availableBalance = bd.availableBalance,
            ),
          )
        }
      }
    }
    return LeaveBalanceOverviewPayload(
      rows = rows,
      accrualRuns = if (canManage) state.accrualRuns.filter { it.tenantId == actor.tenantId } else emptyList(),
      accrualRules = state.accrualRules.filter { it.tenantId == actor.tenantId },
      policyActivationHistory = if (canManage) state.policyActivationHistory.filter { it.tenantId == actor.tenantId } else emptyList(),
    )
  }
}
