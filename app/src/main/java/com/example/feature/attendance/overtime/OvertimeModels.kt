package com.example.feature.attendance.overtime

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import java.math.BigDecimal

/**
 * NEXHR PHASE 02F — OVERTIME MANAGEMENT & COMPENSATION DOMAIN MODELS
 *
 * Principles:
 * - API 24 compatible (epoch millis, ISO date strings; zero java.time.*).
 * - Multi-tenant isolated (every entity carries tenantId).
 * - Reuses existing `OvertimeDayCategory` from `feature.payroll.core.domain` (zero duplication).
 * - Uses `BigDecimal` exclusively for all monetary & multiplier values.
 * - Strictly separates Requested, Approved, Actual, Verified, and Payable durations.
 * - Marks unverified legal rules honestly as `NEEDS_CONFIGURATION` with `finalCompensationIdr = null`.
 */

enum class OvertimeType(val label: String) {
  PLANNED("Terjadwal (Planned)"),
  UNPLANNED("Mendadak (Unplanned)"),
  EMERGENCY("Darurat (Emergency)"),
  WEEKEND("Akhir Pekan (Weekend)"),
  PUBLIC_HOLIDAY("Libur Nasional"),
}

enum class OvertimeStatus(val label: String) {
  DRAFT("Draft"),
  SUBMITTED("Diajukan"),
  PENDING_APPROVAL("Menunggu Persetujuan"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  CANCELLED("Dibatalkan"),
  IN_PROGRESS("Sedang Berlangsung"),
  COMPLETED("Selesai"),
  PENDING_VERIFICATION("Menunggu Verifikasi"),
  VERIFIED("Terverifikasi"),
}

enum class WorkSystemType(val label: String) {
  FIVE_DAY("5 Hari Kerja / Minggu"),
  SIX_DAY("6 Hari Kerja / Minggu"),
  SHIFT_FLEXIBLE("Shift / Fleksibel"),
  CUSTOM("Kustom Perusahaan"),
}

enum class OvertimeRoundingPolicy(val label: String) {
  EXACT_MINUTE("Menit Eksak"),
  FLOOR_15_MIN("Pembulatan Bawah 15 Menit"),
  NEAREST_15_MIN("Pembulatan Terdekat 15 Menit"),
  CEIL_15_MIN("Pembulatan Atas 15 Menit"),
  FLOOR_30_MIN("Pembulatan Bawah 30 Menit"),
}

enum class OvertimeCalculationStatus(val label: String) {
  VERIFIED("Terverifikasi"),
  NEEDS_CONFIGURATION("NEEDS CONFIGURATION"),
}

enum class OvertimePayrollStatus(val label: String) {
  PENDING_PAYROLL("Menunggu Payroll"),
  READY_FOR_PAYROLL("Siap Masuk Payroll"),
  EXPORTED("Diekspor ke Payroll"),
  RECONCILED("Terekonsiliasi"),
  ADJUSTED("Disesuaikan (Adjustment)"),
}

enum class BudgetScopeType(val label: String) {
  COMPANY("Perusahaan"),
  BRANCH("Cabang"),
  DEPARTMENT("Departemen"),
}

enum class OvertimeApprovalDecision(val label: String) {
  SUBMITTED("Diajukan"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  CANCELLED("Dibatalkan"),
  RESUBMITTED("Diajukan Ulang"),
  VERIFIED("Diverifikasi"),
  HR_OVERRIDE("Tindakan HR (Audit)"),
}

enum class OvertimeNotificationType(val label: String) {
  REQUEST_SUBMITTED("Pengajuan Terkirim"),
  APPROVAL_REQUIRED("Perlu Persetujuan"),
  REQUEST_APPROVED("Lembur Disetujui"),
  REQUEST_REJECTED("Lembur Ditolak"),
  REQUEST_CANCELLED("Lembur Dibatalkan"),
  OVERTIME_STARTED("Lembur Dimulai"),
  OVERTIME_COMPLETED("Lembur Selesai"),
  VERIFICATION_REQUIRED("Perlu Verifikasi"),
  LIMIT_WARNING("Peringatan Batas Lembur"),
  PAYROLL_UPDATE("Pembaruan Payroll"),
}

@Immutable
data class OvertimeMultiplierTier(
  val label: String,
  val upToHours: BigDecimal?, // null means unbounded tail tier
  val multiplier: BigDecimal,
)

@Immutable
data class OvertimeCalculationRule(
  val id: String,
  val tenantId: String,
  val ruleCode: String,
  val ruleVersion: String,
  val ruleName: String,
  val effectiveDateIso: String,
  val expirationDateIso: String? = null,
  val workSystem: WorkSystemType,
  val workdayType: OvertimeDayCategory,
  val legalBasis: String,
  val legalVerificationStatus: OvertimeCalculationStatus,
  val hourlyWageDivisor: BigDecimal = BigDecimal("173"),
  val wageComponents: List<String> = listOf("BASIC_SALARY", "FIXED_ALLOWANCE"),
  val tiers: List<OvertimeMultiplierTier> = emptyList(),
  val roundingPolicy: OvertimeRoundingPolicy = OvertimeRoundingPolicy.EXACT_MINUTE,
  val statutoryDailyMaxMinutes: Int = 240, // PP 35/2021 baseline: 4 hours/day
  val statutoryWeeklyMaxMinutes: Int = 1080, // PP 35/2021 baseline: 18 hours/week
  val companyDailyMaxMinutes: Int? = null,
  val companyMonthlyMaxMinutes: Int? = null,
  val requiresApproval: Boolean = true,
  val isActive: Boolean = true,
  val verifiedByUserId: String? = null,
  val verifiedAtEpochMs: Long? = null,
)

@Immutable
data class OvertimeApprovalConfig(
  val id: String,
  val tenantId: String,
  val branchId: String? = null,
  val departmentId: String? = null,
  val configName: String,
  val minMinutesThreshold: Int = 0,
  val approvalLevels: List<NexRole> = listOf(NexRole.SUPERVISOR, NexRole.DEPARTMENT_MANAGER, NexRole.HR_ADMIN),
  val allowDelegation: Boolean = true,
  val isActive: Boolean = true,
  val priority: Int = 0,
)

@Immutable
data class OvertimeBudgetConfig(
  val id: String,
  val tenantId: String,
  val scopeType: BudgetScopeType,
  val branchId: String? = null,
  val departmentId: String? = null,
  val periodMonth: String, // YYYY-MM
  val budgetAmountIdr: BigDecimal,
  val maxHoursQuota: BigDecimal,
  val alertThresholdPercent: Int = 80,
  val blockOnBudgetExceeded: Boolean = false,
  val isActive: Boolean = true,
)

@Immutable
data class OvertimeRequest(
  val id: String,
  val tenantId: String,
  val companyId: String? = null,
  val employeeId: String,
  val employeeName: String,
  val branchId: String? = null,
  val branchName: String = "",
  val departmentId: String? = null,
  val departmentName: String = "",
  val positionTitle: String = "",
  val workDateIso: String,
  val plannedStartEpochMs: Long,
  val plannedEndEpochMs: Long,
  val estimatedMinutes: Int,
  val approvedMinutes: Int? = null,
  val overtimeType: OvertimeType,
  val workdayType: OvertimeDayCategory = OvertimeDayCategory.WORKDAY,
  val workSystem: WorkSystemType = WorkSystemType.FIVE_DAY,
  val reason: String,
  val projectCode: String? = null,
  val shiftId: String? = null,
  val status: OvertimeStatus = OvertimeStatus.PENDING_APPROVAL,
  val currentApprovalLevel: Int = 1,
  val requiredApprovalLevels: List<NexRole> = listOf(NexRole.SUPERVISOR, NexRole.DEPARTMENT_MANAGER, NexRole.HR_ADMIN),
  val lastApproverUserId: String? = null,
  val rejectionReason: String = "",
  val requiresGeofence: Boolean = false,
  val revisionNumber: Int = 1,
  val version: Int = 1,
  val idempotencyKey: String,
  val createdByUserId: String,
  val createdAtEpochMs: Long,
  val updatedAtEpochMs: Long,
)

@Immutable
data class OvertimeExecutionRecord(
  val id: String,
  val tenantId: String,
  val overtimeRequestId: String,
  val employeeId: String,
  val attendanceRecordId: String? = null,
  val shiftId: String? = null,
  val actualStartEpochMs: Long? = null,
  val actualEndEpochMs: Long? = null,
  val breakMinutes: Int = 0,
  val normalOverlapDeductedMinutes: Int = 0,
  val actualMinutes: Int = 0,
  val verifiedMinutes: Int = 0,
  val payableMinutes: Int = 0,
  val crossesMidnight: Boolean = false,
  val isRestDay: Boolean = false,
  val isPublicHoliday: Boolean = false,
  val startLocationEventId: String? = null,
  val endLocationEventId: String? = null,
  val geofenceVerified: Boolean = false,
  val attendanceMatched: Boolean = false,
  val verificationStatus: String = "PENDING_VERIFICATION",
  val correctionReason: String? = null,
  val verifiedByUserId: String? = null,
  val verifiedAtEpochMs: Long? = null,
  val serverRecordedAtEpochMs: Long,
)

@Immutable
data class OvertimeApprovalEntry(
  val id: String,
  val tenantId: String,
  val overtimeRequestId: String,
  val levelNo: Int,
  val approverUserId: String,
  val approverRole: String,
  val delegatedFromUserId: String? = null,
  val decision: OvertimeApprovalDecision,
  val previousStatus: OvertimeStatus,
  val newStatus: OvertimeStatus,
  val comment: String,
  val decidedAtEpochMs: Long,
)

@Immutable
data class OvertimeCalculationStage(
  val stageLabel: String,
  val hours: BigDecimal,
  val multiplier: BigDecimal,
  val amountIdr: BigDecimal,
)

@Immutable
data class OvertimeCalculationResult(
  val id: String,
  val tenantId: String,
  val overtimeRequestId: String,
  val employeeId: String,
  val ruleId: String?,
  val ruleVersion: String,
  val calculationStatus: OvertimeCalculationStatus,
  val workdayClassification: OvertimeDayCategory,
  val workSystem: WorkSystemType,
  val baseWageReference: BigDecimal?,
  val applicableWageComponents: List<String>,
  val hourlyRateIdr: BigDecimal?,
  val rawMinutes: Int,
  val roundedMinutes: Int,
  val overtimeHours: BigDecimal,
  val totalMultiplier: BigDecimal,
  val stages: List<OvertimeCalculationStage>,
  val roundingPolicy: OvertimeRoundingPolicy,
  val finalCompensationIdr: BigDecimal?, // NULL when NEEDS_CONFIGURATION!
  val legalBasisNote: String,
  val isFinal: Boolean,
  val computedAtEpochMs: Long,
)

@Immutable
data class OvertimePayrollReference(
  val id: String,
  val tenantId: String,
  val overtimeRequestId: String,
  val employeeId: String,
  val payrollPeriodId: String,
  val payrollPeriodName: String,
  val calculationResultId: String,
  val adjustmentSeq: Int = 0,
  val payrollStatus: OvertimePayrollStatus,
  val verifiedCompensationIdr: BigDecimal,
  val adjustmentReason: String? = null,
  val idempotencyKey: String,
  val exportedByUserId: String? = null,
  val exportedAtEpochMs: Long? = null,
  val reconciledAtEpochMs: Long? = null,
)

@Immutable
data class OvertimeAuditLog(
  val id: String,
  val tenantId: String,
  val overtimeRequestId: String? = null,
  val action: String,
  val actorUserId: String,
  val actorRole: String,
  val summary: String,
  val createdAtEpochMs: Long,
)

@Immutable
data class OvertimeNotification(
  val id: String,
  val tenantId: String,
  val recipientEmployeeId: String,
  val type: OvertimeNotificationType,
  val title: String,
  val body: String,
  val overtimeRequestId: String? = null,
  val createdAtEpochMs: Long,
  val isRead: Boolean = false,
)

@Immutable
data class OvertimeDirectoryState(
  val requests: List<OvertimeRequest> = emptyList(),
  val executions: Map<String, OvertimeExecutionRecord> = emptyMap(),
  val approvalHistory: List<OvertimeApprovalEntry> = emptyList(),
  val rules: List<OvertimeCalculationRule> = emptyList(),
  val approvalConfigs: List<OvertimeApprovalConfig> = emptyList(),
  val budgets: List<OvertimeBudgetConfig> = emptyList(),
  val calculations: Map<String, OvertimeCalculationResult> = emptyMap(),
  val payrollReferences: List<OvertimePayrollReference> = emptyList(),
  val auditLogs: List<OvertimeAuditLog> = emptyList(),
  val notifications: List<OvertimeNotification> = emptyList(),
)

@Immutable
data class OvertimeBudgetUtilization(
  val budgetId: String,
  val scopeLabel: String,
  val periodMonth: String,
  val budgetAmountIdr: BigDecimal,
  val usedAmountIdr: BigDecimal,
  val usedHours: BigDecimal,
  val maxHoursQuota: BigDecimal,
  val utilizationPercent: Int,
  val isAlertTriggered: Boolean,
  val isExceeded: Boolean,
)

@Immutable
data class OvertimeDashboardSummary(
  val totalRequests: Int,
  val totalHours: BigDecimal,
  val pendingApprovals: Int,
  val approvedCount: Int,
  val rejectedCount: Int,
  val completedOrVerifiedCount: Int,
  val estimatedCompensationIdr: BigDecimal,
  val verifiedCompensationIdr: BigDecimal,
  val needsConfigurationCount: Int,
  val hoursByDepartment: Map<String, BigDecimal>,
  val hoursByBranch: Map<String, BigDecimal>,
  val hoursByMonth: Map<String, BigDecimal>,
  val topEmployees: List<Pair<String, BigDecimal>>,
  val budgetUtilizations: List<OvertimeBudgetUtilization>,
)

@Immutable
data class OvertimeFilter(
  val fromDateIso: String? = null,
  val toDateIso: String? = null,
  val employeeId: String? = null,
  val departmentId: String? = null,
  val branchId: String? = null,
  val positionTitle: String? = null,
  val overtimeType: OvertimeType? = null,
  val status: OvertimeStatus? = null,
  val onlyVerified: Boolean? = null,
)
