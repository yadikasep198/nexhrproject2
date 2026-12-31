package com.example.feature.leave.engine

import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.domain.model.LeaveTransactionType

/**
 * NEXHR PHASE 03B — LEAVE BALANCE & POLICY ENGINE MODELS
 * Strictly additive extension on top of Phase 03A.
 */

enum class AccrualFrequency(val label: String) {
  NONE("Tidak Ada Akrual"),
  MONTHLY("Bulanan"),
  ANNUAL("Tahunan"),
  ANNIVERSARY("Ulang Tahun Kerja"),
  PER_CYCLE("Per Siklus"),
}

enum class ProrationMethod(val label: String) {
  NONE("Tanpa Prorasi"),
  MONTHLY_JOIN_DATE("Prorasi Bulanan (Join Date)"),
  DAILY_CALENDAR("Prorasi Harian Kalender"),
  FIRST_HALF_CUTOFF("Cutoff Tgl 15"),
}

data class LeaveAccrualRuleConfig(
  val id: String,
  val tenantId: String,
  val leavePolicyId: String,
  val accrualFrequency: AccrualFrequency = AccrualFrequency.ANNUAL,
  val amountPerCycle: Double = 0.0,
  val maxBalanceCap: Double? = null,
  val prorateOnJoin: Boolean = true,
  val prorationMethod: ProrationMethod = ProrationMethod.MONTHLY_JOIN_DATE,
  val carryOverEnabled: Boolean = false,
  val maxCarryOverUnits: Double = 0.0,
  val carryOverExpiryMonths: Int? = null,
  val expirationMonths: Int? = null,
  val minServiceMonths: Int = 0,
  val eligibleEmploymentStatuses: Set<String> = setOf("PKWTT", "PKWT", "PROBATION"),
  val eligibleJobLevelCodes: Set<String> = emptySet(),
  val effectiveFrom: AttendanceDate,
  val effectiveTo: AttendanceDate? = null,
  val isActive: Boolean = true,
  val updatedAtEpochMs: Long = 0L,
)

data class LeavePolicyActivationRecord(
  val id: String,
  val tenantId: String,
  val leavePolicyId: String,
  val policyVersion: Int,
  val previousActive: Boolean?,
  val newActive: Boolean,
  val reason: String,
  val changedByUserId: String,
  val actorRole: String,
  val changedAtEpochMs: Long,
)

/**
 * Immutable append-only ledger entry mirroring `public.leave_transactions`.
 */
data class LeaveLedgerEntry(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val leaveTypeId: String,
  val transactionType: LeaveTransactionType,
  val quantity: Double,
  val effectiveDate: AttendanceDate,
  val referenceId: String? = null,
  val createdBy: String,
  val actorRole: String = "SYSTEM",
  val reason: String,
  val source: String,
  val idempotencyKey: String? = null,
  val policyId: String? = null,
  val policyVersion: Int? = null,
  val expiresAt: AttendanceDate? = null,
  val reversesTransactionId: String? = null,
  val isExpired: Boolean = false,
  val createdAtEpochMs: Long = 0L,
)

/**
 * Audit-ready derived leave balance breakdown matching exact SQL formula:
 * availableBalance = openingBalance + accruedBalance + carryOverBalance
 *                  + adjustmentBalance - usedBalance - pendingReserved - expiredUnits
 */
data class LeaveBalanceBreakdown(
  val tenantId: String,
  val employeeId: String,
  val leaveTypeId: String,
  val leaveTypeCode: String,
  val leaveTypeName: String,
  val unit: String = "DAY",
  val usesBalance: Boolean = true,
  val openingBalance: Double = 0.0,
  val accruedBalance: Double = 0.0,
  val carryOverBalance: Double = 0.0,
  val adjustmentBalance: Double = 0.0,
  val usedBalance: Double = 0.0,
  val pendingReserved: Double = 0.0,
  val expiredUnits: Double = 0.0,
  val availableBalance: Double = 0.0,
  val totalQuota: Double = 0.0,
  val hasLedgerData: Boolean = false,
  val nextExpiryDate: AttendanceDate? = null,
  val activePolicyVersion: Int? = null,
  val legalVerificationStatus: LeaveLegalVerificationStatus = LeaveLegalVerificationStatus.NEEDS_LEGAL_CONFIGURATION,
)

data class LeaveAccrualRunRecord(
  val id: String,
  val tenantId: String,
  val runType: String, // ACCRUAL, CARRY_OVER_EXPIRATION, RECONCILIATION
  val periodKey: String,
  val leaveTypeId: String?,
  val policyId: String?,
  val policyVersion: Int?,
  val status: String, // COMPLETED, PARTIAL, FAILED
  val processedCount: Int,
  val skippedCount: Int,
  val totalUnitsApplied: Double,
  val errorSummary: String = "",
  val idempotencyKey: String,
  val executedByUserId: String,
  val actorRole: String,
  val createdAtEpochMs: Long,
)

data class LeaveReconciliationMismatch(
  val employeeId: String,
  val leaveTypeId: String,
  val viewAvailable: Double,
  val legacyAvailable: Double,
  val drift: Double,
)

data class LeaveReconciliationResult(
  val checkedCount: Int,
  val mismatchCount: Int,
  val isConsistent: Boolean,
  val mismatches: List<LeaveReconciliationMismatch>,
  val checkedAtLabel: String,
)

data class EmployeeBalanceOverviewRow(
  val employeeId: String,
  val employeeName: String,
  val employmentStatus: String,
  val departmentId: String?,
  val jobLevelCode: String?,
  val leaveTypeId: String,
  val leaveTypeCode: String,
  val leaveTypeName: String,
  val openingBalance: Double,
  val accruedBalance: Double,
  val carryOverBalance: Double,
  val adjustmentBalance: Double,
  val usedBalance: Double,
  val pendingReserved: Double,
  val expiredUnits: Double,
  val availableBalance: Double,
)

data class EmployeeEligibilityInfo(
  val employeeId: String,
  val employeeName: String,
  val tenantId: String,
  val employmentStatus: String,
  val lifecycleState: String = "ACTIVE",
  val departmentId: String? = null,
  val managerEmployeeId: String? = null,
  val jobLevelCode: String? = null,
  val joinDate: AttendanceDate? = null,
)

data class LeaveBalanceDetailPayload(
  val employeeId: String,
  val breakdowns: List<LeaveBalanceBreakdown>,
  val transactions: List<LeaveLedgerEntry>,
  val accrualRules: List<LeaveAccrualRuleConfig>,
)

data class LeaveBalanceOverviewPayload(
  val rows: List<EmployeeBalanceOverviewRow>,
  val accrualRuns: List<LeaveAccrualRunRecord>,
  val accrualRules: List<LeaveAccrualRuleConfig>,
  val policyActivationHistory: List<LeavePolicyActivationRecord>,
)

data class LeaveBalancePolicyState(
  val accrualRules: List<LeaveAccrualRuleConfig> = emptyList(),
  val policyActivationHistory: List<LeavePolicyActivationRecord> = emptyList(),
  val policyActiveById: Map<String, Boolean> = emptyMap(),
  val ledgerEntries: List<LeaveLedgerEntry> = emptyList(),
  val accrualRuns: List<LeaveAccrualRunRecord> = emptyList(),
  val employees: List<EmployeeEligibilityInfo> = emptyList(),
)
