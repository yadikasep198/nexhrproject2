package com.example.feature.leave.engine

import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.domain.model.LeaveTransaction
import com.example.feature.leave.domain.model.LeaveTransactionSource
import com.example.feature.leave.domain.model.LeaveTransactionType
import com.example.feature.leave.domain.model.LeaveType
import com.example.feature.leave.domain.validation.LeaveDomainEngine
import java.util.UUID

/**
 * NEXHR PHASE 03A — LEAVE BALANCE INTEGRATION CONTRACT FOR PHASE 03B
 *
 * Explicitly avoids creating a second independent balance ledger.
 * Reads authoritative UI-01E [LeaveTransaction] entries via [LeaveDomainEngine.calculateBalanceFromLedger]
 * and records duplicate-proof reservation/consumption/release references inside [LeaveBalanceIntegrationRef].
 */
data class BalanceReservationResult(
  val reference: LeaveBalanceIntegrationRef,
  val appendedTransactions: List<LeaveTransaction>,
)

interface LeaveBalanceServiceContract {
  fun getAvailableBalance(
    state: LeaveEngineState,
    leaveType: LeaveTypeConfig,
    employeeId: String,
  ): Double?

  fun getBalanceSummarySnapshot(
    state: LeaveEngineState,
    leaveType: LeaveTypeConfig,
    employeeId: String,
  ): LeaveBalanceSummarySnapshot

  fun reserveOnSubmit(
    state: LeaveEngineState,
    request: LeaveManagedRequest,
    leaveType: LeaveTypeConfig,
    policy: LeavePolicyFoundation?,
    actorUserId: String,
    today: AttendanceDate,
  ): Result<BalanceReservationResult>

  fun confirmOnFinalApproval(
    state: LeaveEngineState,
    request: LeaveManagedRequest,
    actorUserId: String,
    today: AttendanceDate,
  ): Result<BalanceReservationResult?>

  fun releaseOnRejectOrCancel(
    state: LeaveEngineState,
    request: LeaveManagedRequest,
    actorUserId: String,
    today: AttendanceDate,
    reason: String,
  ): Result<BalanceReservationResult?>
}

class LedgerBalanceContractAdapter : LeaveBalanceServiceContract {

  override fun getAvailableBalance(
    state: LeaveEngineState,
    leaveType: LeaveTypeConfig,
    employeeId: String,
  ): Double? = getBalanceSummarySnapshot(state, leaveType, employeeId).availableBalance

  override fun getBalanceSummarySnapshot(
    state: LeaveEngineState,
    leaveType: LeaveTypeConfig,
    employeeId: String,
  ): LeaveBalanceSummarySnapshot {
    if (!leaveType.usesBalance) {
      return LeaveBalanceSummarySnapshot(
        leaveTypeId = leaveType.id,
        leaveTypeCode = leaveType.code,
        leaveTypeName = leaveType.name,
        usesBalance = false,
        totalQuota = null,
        permanentUsed = null,
        pendingReserved = null,
        availableBalance = null,
        hasLedgerData = false,
      )
    }
    val bridgeType =
      LeaveType(
        id = leaveType.id,
        tenantId = leaveType.tenantId,
        code = leaveType.code,
        name = leaveType.name,
        description = leaveType.description,
        unit = leaveType.unit,
        usesBalance = leaveType.usesBalance,
      )
    val hasLedgerRows =
      state.legacyTransactions.any {
        it.tenantId == leaveType.tenantId &&
          it.employeeId == employeeId &&
          it.leaveTypeId == leaveType.id &&
          !it.isExpired
      }
    if (!hasLedgerRows) {
      return LeaveBalanceSummarySnapshot(
        leaveTypeId = leaveType.id,
        leaveTypeCode = leaveType.code,
        leaveTypeName = leaveType.name,
        usesBalance = true,
        totalQuota = null,
        permanentUsed = null,
        pendingReserved = null,
        availableBalance = null,
        hasLedgerData = false,
      )
    }
    val summary =
      LeaveDomainEngine.calculateBalanceFromLedger(
        leaveType = bridgeType,
        tenantId = leaveType.tenantId,
        employeeId = employeeId,
        transactions = state.legacyTransactions,
      )
    return LeaveBalanceSummarySnapshot(
      leaveTypeId = leaveType.id,
      leaveTypeCode = leaveType.code,
      leaveTypeName = leaveType.name,
      usesBalance = true,
      totalQuota = summary.totalQuota,
      permanentUsed = summary.permanentUsed,
      pendingReserved = summary.pendingReserved,
      availableBalance = summary.availableBalance,
      hasLedgerData = true,
    )
  }

  override fun reserveOnSubmit(
    state: LeaveEngineState,
    request: LeaveManagedRequest,
    leaveType: LeaveTypeConfig,
    policy: LeavePolicyFoundation?,
    actorUserId: String,
    today: AttendanceDate,
  ): Result<BalanceReservationResult> = runCatching {
    val existing = state.balanceRefs[request.id]
    if (existing != null && existing.contractStatus != LeaveBalanceContractStatus.RELEASED) {
      return@runCatching BalanceReservationResult(existing, emptyList())
    }
    if (!leaveType.usesBalance) {
      val ref =
        LeaveBalanceIntegrationRef(
          id = existing?.id ?: "bref-${UUID.randomUUID()}",
          tenantId = request.tenantId,
          leaveRequestId = request.id,
          employeeId = request.employeeId,
          leaveTypeId = leaveType.id,
          contractStatus = LeaveBalanceContractStatus.NOT_REQUIRED,
          idempotencyKey = "${request.idempotencyKey}-bal",
        )
      return@runCatching BalanceReservationResult(ref, emptyList())
    }

    val available = getAvailableBalance(state, leaveType, request.employeeId)
    val allowNegative = policy?.allowNegativeBalance == true
    if (available == null && !allowNegative) {
      // No ledger rows yet — surface honest contract status instead of fabricating balance
      val ref =
        LeaveBalanceIntegrationRef(
          id = "bref-${UUID.randomUUID()}",
          tenantId = request.tenantId,
          leaveRequestId = request.id,
          employeeId = request.employeeId,
          leaveTypeId = leaveType.id,
          reservedUnits = 0.0,
          contractStatus = LeaveBalanceContractStatus.NEEDS_BALANCE_ENGINE,
          idempotencyKey = "${request.idempotencyKey}-bal",
        )
      return@runCatching BalanceReservationResult(ref, emptyList())
    }
    if (available != null && !allowNegative && request.durationUnits > available + 0.0001) {
      error("Saldo ${leaveType.name} tidak mencukupi (tersedia: $available, dibutuhkan: ${request.durationUnits}).")
    }

    val shouldReserve = policy?.reserveOnSubmit ?: true
    val tx =
      if (shouldReserve) {
        LeaveTransaction(
          id = "ltx-${UUID.randomUUID()}",
          tenantId = request.tenantId,
          employeeId = request.employeeId,
          leaveTypeId = leaveType.id,
          transactionType = LeaveTransactionType.RESERVATION,
          quantity = request.durationUnits,
          effectiveDate = request.startDate,
          referenceId = request.id,
          createdBy = actorUserId,
          createdAtLabel = today.toIsoString(),
          reason = "Reservasi pengajuan cuti ${request.requestNumber}",
          source = LeaveTransactionSource.EMPLOYEE_REQUEST,
        )
      } else {
        null
      }

    val ref =
      LeaveBalanceIntegrationRef(
        id = "bref-${UUID.randomUUID()}",
        tenantId = request.tenantId,
        leaveRequestId = request.id,
        employeeId = request.employeeId,
        leaveTypeId = leaveType.id,
        linkedTransactionId = tx?.id,
        reservedUnits = if (tx != null) request.durationUnits else 0.0,
        contractStatus = if (tx != null) LeaveBalanceContractStatus.RESERVED else LeaveBalanceContractStatus.NEEDS_BALANCE_ENGINE,
        idempotencyKey = "${request.idempotencyKey}-bal",
      )
    BalanceReservationResult(ref, listOfNotNull(tx))
  }

  override fun confirmOnFinalApproval(
    state: LeaveEngineState,
    request: LeaveManagedRequest,
    actorUserId: String,
    today: AttendanceDate,
  ): Result<BalanceReservationResult?> = runCatching {
    val existing = state.balanceRefs[request.id] ?: return@runCatching null
    if (existing.contractStatus == LeaveBalanceContractStatus.CONSUMED) {
      return@runCatching BalanceReservationResult(existing, emptyList()) // duplicate-proof
    }
    if (existing.contractStatus != LeaveBalanceContractStatus.RESERVED) {
      return@runCatching BalanceReservationResult(existing, emptyList())
    }
    val releaseTx =
      LeaveTransaction(
        id = "ltx-${UUID.randomUUID()}",
        tenantId = request.tenantId,
        employeeId = request.employeeId,
        leaveTypeId = request.leaveTypeId,
        transactionType = LeaveTransactionType.RESERVATION_RELEASE,
        quantity = existing.reservedUnits,
        effectiveDate = request.startDate,
        referenceId = request.id,
        createdBy = actorUserId,
        createdAtLabel = today.toIsoString(),
        reason = "Konversi reservasi ke pemakaian ${request.requestNumber}",
        source = LeaveTransactionSource.APPROVAL_ENGINE,
      )
    val usageTx =
      LeaveTransaction(
        id = "ltx-${UUID.randomUUID()}",
        tenantId = request.tenantId,
        employeeId = request.employeeId,
        leaveTypeId = request.leaveTypeId,
        transactionType = LeaveTransactionType.USAGE,
        quantity = existing.reservedUnits,
        effectiveDate = request.startDate,
        referenceId = request.id,
        createdBy = actorUserId,
        createdAtLabel = today.toIsoString(),
        reason = "Pemakaian cuti disetujui ${request.requestNumber}",
        source = LeaveTransactionSource.APPROVAL_ENGINE,
      )
    val updated =
      existing.copy(
        consumedUnits = existing.reservedUnits,
        reservedUnits = 0.0,
        contractStatus = LeaveBalanceContractStatus.CONSUMED,
      )
    BalanceReservationResult(updated, listOf(releaseTx, usageTx))
  }

  override fun releaseOnRejectOrCancel(
    state: LeaveEngineState,
    request: LeaveManagedRequest,
    actorUserId: String,
    today: AttendanceDate,
    reason: String,
  ): Result<BalanceReservationResult?> = runCatching {
    val existing = state.balanceRefs[request.id] ?: return@runCatching null
    when (existing.contractStatus) {
      LeaveBalanceContractStatus.RELEASED,
      LeaveBalanceContractStatus.NOT_REQUIRED,
      LeaveBalanceContractStatus.NEEDS_BALANCE_ENGINE -> BalanceReservationResult(existing, emptyList())
      LeaveBalanceContractStatus.RESERVED -> {
        val tx =
          LeaveTransaction(
            id = "ltx-${UUID.randomUUID()}",
            tenantId = request.tenantId,
            employeeId = request.employeeId,
            leaveTypeId = request.leaveTypeId,
            transactionType = LeaveTransactionType.RESERVATION_RELEASE,
            quantity = existing.reservedUnits,
            effectiveDate = request.startDate,
            referenceId = request.id,
            createdBy = actorUserId,
            createdAtLabel = today.toIsoString(),
            reason = reason,
            source = LeaveTransactionSource.APPROVAL_ENGINE,
          )
        BalanceReservationResult(
          existing.copy(
            releasedUnits = existing.reservedUnits,
            reservedUnits = 0.0,
            contractStatus = LeaveBalanceContractStatus.RELEASED,
          ),
          listOf(tx),
        )
      }
      LeaveBalanceContractStatus.CONSUMED -> {
        val tx =
          LeaveTransaction(
            id = "ltx-${UUID.randomUUID()}",
            tenantId = request.tenantId,
            employeeId = request.employeeId,
            leaveTypeId = request.leaveTypeId,
            transactionType = LeaveTransactionType.REVERSAL,
            quantity = existing.consumedUnits,
            effectiveDate = request.startDate,
            referenceId = request.id,
            createdBy = actorUserId,
            createdAtLabel = today.toIsoString(),
            reason = reason,
            source = LeaveTransactionSource.APPROVAL_ENGINE,
          )
        BalanceReservationResult(
          existing.copy(
            releasedUnits = existing.consumedUnits,
            consumedUnits = 0.0,
            contractStatus = LeaveBalanceContractStatus.RELEASED,
          ),
          listOf(tx),
        )
      }
    }
  }
}
