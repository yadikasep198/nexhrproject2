package com.example.feature.analytics

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext

/**
 * NEXHR PHASE 03F — WORKFORCE ANALYTICS & REPORTING DOMAIN MODELS
 *
 * Strictly Supabase-first: zero hardcoded metrics, zero static chart arrays.
 * API 24+ compatible (ISO YYYY-MM-DD strings & epoch millis; zero java.time.*).
 */

enum class ReportCategory(val label: String, val isSensitive: Boolean, val allowedFields: List<String>) {
  WORKFORCE(
    label = "Tenaga Kerja",
    isSensitive = false,
    allowedFields = listOf("employee_code", "full_name", "department", "branch", "position", "employment_status", "employment_type", "lifecycle_state", "join_date"),
  ),
  ATTENDANCE(
    label = "Kehadiran",
    isSensitive = false,
    allowedFields = listOf("work_date", "employee_code", "full_name", "department", "daily_status", "total_work_minutes", "late_minutes", "early_departure_minutes"),
  ),
  LEAVE(
    label = "Cuti",
    isSensitive = false,
    allowedFields = listOf("request_number", "employee_code", "full_name", "department", "leave_type", "start_date", "end_date", "duration_units", "status"),
  ),
  SCHEDULING(
    label = "Penjadwalan",
    isSensitive = false,
    allowedFields = listOf("scope_type", "shift_name", "status", "effective_from", "effective_to", "timezone_id"),
  ),
  PLANNING(
    label = "Perencanaan SDM",
    isSensitive = false,
    allowedFields = listOf("department", "period_start", "period_end", "required_headcount", "available_headcount", "headcount_gap", "utilization_pct", "classification"),
  ),
  MOVEMENTS(
    label = "Pergerakan Karyawan",
    isSensitive = true,
    allowedFields = listOf("effective_date", "employee_code", "full_name", "movement_type", "from_department", "to_department", "from_branch", "to_branch"),
  ),
  RETENTION(
    label = "Retensi & Turnover",
    isSensitive = true,
    allowedFields = listOf("department", "tenure_band", "headcount"),
  ),
}

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
  CSV("csv", "text/csv", "CSV"),
  XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "XLSX (Excel)"),
  PDF("pdf", "application/pdf", "PDF"),
}

sealed interface AnalyticsSyncState {
  data object Idle : AnalyticsSyncState
  data object Loading : AnalyticsSyncState
  data class Success(val message: String? = null) : AnalyticsSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : AnalyticsSyncState
}

@Immutable
data class AnalyticsFilter(
  val startDate: String? = null,
  val endDate: String? = null,
  val timezoneId: String = "Asia/Jakarta",
  val branchId: String? = null,
  val departmentId: String? = null,
  val divisionId: String? = null,
  val positionId: String? = null,
  val jobLevelId: String? = null,
  val employmentStatus: String? = null,
  val employmentType: String? = null,
)

@Immutable
data class FilterOption(val id: String, val name: String)

@Immutable
data class OrgFilterOptions(
  val branches: List<FilterOption> = emptyList(),
  val departments: List<FilterOption> = emptyList(),
  val divisions: List<FilterOption> = emptyList(),
  val positions: List<FilterOption> = emptyList(),
  val jobLevels: List<FilterOption> = emptyList(),
)

@Immutable
data class LabeledCount(val label: String, val count: Int)

@Immutable
data class AttendanceTrendPoint(
  val dateLabel: String,
  val presentCount: Int,
  val lateCount: Int,
  val absentCount: Int,
  val workdayRecords: Int,
)

@Immutable
data class DeptAttendanceRow(
  val label: String,
  val attended: Int,
  val scheduledWorkdays: Int,
  val lateCount: Int,
  val absentCount: Int,
) {
  val ratePct: Double?
    get() = if (scheduledWorkdays > 0) ((attended.toDouble() / scheduledWorkdays) * 10000).toInt() / 100.0 else null
}

@Immutable
data class LeaveBreakdownRow(
  val label: String,
  val approvedCount: Int,
  val approvedUnits: Double,
)

@Immutable
data class PlanningDeptGapRow(
  val label: String,
  val requiredHeadcount: Int,
  val availableHeadcount: Int,
  val headcountGap: Int,
  val utilizationPct: Double,
  val classification: String,
)

@Immutable
data class ForecastSummary(
  val status: String,
  val method: String,
  val horizonMonths: Int,
  val predictedHeadcount: Double?,
  val dataCompletenessPct: Double,
  val confidenceLevel: String,
  val missingDataNote: String,
  val createdAt: String,
)

@Immutable
data class AnalyticsOverview(
  val totalWorkforce: Int = 0,
  val activeEmployees: Int = 0,
  val inactiveEmployees: Int = 0,
  val newHires: Int = 0,
  val resignedEmployees: Int? = null,
  val terminatedEmployees: Int? = null,
  val turnoverRatePct: Double? = null,
  val turnoverSuppressedForPrivacy: Boolean = false,
  val workforceGrowthPct: Double? = null,
  val openingHeadcount: Int = 0,
  val closingHeadcount: Int = 0,
  val availableWorkforce: Int = 0,
  val utilizationPct: Double = 0.0,
  val shortageHeadcount: Int = 0,
  val surplusHeadcount: Int = 0,
)

@Immutable
data class AttendanceAnalytics(
  val totalWorkdayRecords: Int = 0,
  val presentCount: Int = 0,
  val lateCount: Int = 0,
  val earlyDepartureCount: Int = 0,
  val absentCount: Int = 0,
  val missedCheckInCount: Int = 0,
  val missedCheckOutCount: Int = 0,
  val onLeaveDays: Int = 0,
  val holidayDays: Int = 0,
  val restDays: Int = 0,
  val attendanceRatePct: Double? = null,
  val lateRatePct: Double? = null,
  val approvedOvertimeHours: Double = 0.0,
  val approvedOvertimeRequests: Int = 0,
  val trends: List<AttendanceTrendPoint> = emptyList(),
  val byDepartment: List<DeptAttendanceRow> = emptyList(),
)

@Immutable
data class LeaveAnalytics(
  val totalRequests: Int = 0,
  val approvedCount: Int = 0,
  val pendingCount: Int = 0,
  val rejectedCount: Int = 0,
  val cancelledCount: Int = 0,
  val approvedUnits: Double = 0.0,
  val pendingUnitsNotConsumed: Double = 0.0,
  val ledgerTotalCredited: Double = 0.0,
  val ledgerTotalConsumed: Double = 0.0,
  val ledgerNetReserved: Double = 0.0,
  val utilizationPct: Double? = null,
  val medicalMasked: Boolean = true,
  val byType: List<LeaveBreakdownRow> = emptyList(),
  val byDepartment: List<LeaveBreakdownRow> = emptyList(),
)

@Immutable
data class SchedulingAnalytics(
  val publishedAssignments: Int = 0,
  val draftAssignments: Int = 0,
  val pendingApprovalAssignments: Int = 0,
  val cancelledAssignments: Int = 0,
  val openConflicts: Int = 0,
  val blockingConflicts: Int = 0,
  val holidayCountInPeriod: Int = 0,
  val shiftDistribution: List<LabeledCount> = emptyList(),
  val plannedVsActualRatioPct: Double? = null,
)

@Immutable
data class PlanningAnalytics(
  val requiredHeadcount: Int = 0,
  val availableHeadcount: Int = 0,
  val assignedHeadcount: Int = 0,
  val actualActiveHeadcount: Int = 0,
  val headcountGap: Int = 0,
  val shortageCount: Int = 0,
  val surplusCount: Int = 0,
  val avgUtilizationPct: Double = 0.0,
  val latestForecast: ForecastSummary? = null,
  val activeScenariosCount: Int = 0,
  val gapByDepartment: List<PlanningDeptGapRow> = emptyList(),
)

@Immutable
data class MovementAnalytics(
  val newHires: Int = 0,
  val resignations: Int? = null,
  val terminations: Int? = null,
  val promotions: Int = 0,
  val demotions: Int = 0,
  val departmentTransfers: Int = 0,
  val branchTransfers: Int = 0,
  val positionChanges: Int = 0,
  val statusChanges: Int = 0,
  val privacySuppressed: Boolean = false,
)

@Immutable
data class RetentionAnalytics(
  val turnoverRatePct: Double? = null,
  val retentionRatePct: Double? = null,
  val newHireRetentionRatePct: Double? = null,
  val newHireRetentionWindowDays: Int = 90,
  val numeratorSeparations: Int? = null,
  val voluntarySeparations: Int? = null,
  val involuntarySeparations: Int? = null,
  val denominatorAvgHeadcount: Double = 0.0,
  val openingHeadcount: Int = 0,
  val closingHeadcount: Int = 0,
  val privacySuppressed: Boolean = false,
  val smallGroupMinSize: Int = 5,
  val formulaNote: String = "",
  val tenureDistribution: List<LabeledCount> = emptyList(),
)

@Immutable
data class AnalyticsInsight(
  val id: String,
  val insightCode: String,
  val sourceModule: String,
  val severity: String,
  val title: String,
  val explanation: String,
  val metricKey: String,
  val metricValue: Double,
  val thresholdValue: Double,
  val unit: String,
  val periodStart: String,
  val periodEnd: String,
  val dataSource: String,
  val status: String,
)

@Immutable
data class FormulaInfo(val metric: String, val formula: String, val source: String)

@Immutable
data class AnalyticsPermissions(
  val canViewCompany: Boolean = false,
  val canViewSensitive: Boolean = false,
  val canViewMedical: Boolean = false,
  val canBuildReport: Boolean = false,
  val canExportReport: Boolean = false,
  val canManagePolicy: Boolean = false,
)

@Immutable
data class AnalyticsDashboardSnapshot(
  val periodStart: String = "",
  val periodEnd: String = "",
  val timezoneId: String = "Asia/Jakarta",
  val scopeLevel: String = "TEAM",
  val computedAt: String = "",
  val overview: AnalyticsOverview = AnalyticsOverview(),
  val distributionByDepartment: List<LabeledCount> = emptyList(),
  val attendance: AttendanceAnalytics = AttendanceAnalytics(),
  val leave: LeaveAnalytics = LeaveAnalytics(),
  val scheduling: SchedulingAnalytics = SchedulingAnalytics(),
  val planning: PlanningAnalytics = PlanningAnalytics(),
  val movements: MovementAnalytics = MovementAnalytics(),
  val retention: RetentionAnalytics = RetentionAnalytics(),
  val insights: List<AnalyticsInsight> = emptyList(),
  val filtersMeta: OrgFilterOptions = OrgFilterOptions(),
  val formulas: List<FormulaInfo> = emptyList(),
  val permissions: AnalyticsPermissions = AnalyticsPermissions(),
  val hasLoaded: Boolean = false,
)

@Immutable
data class AnalyticsPreferences(
  val defaultTimezoneId: String = "Asia/Jakarta",
  val minAttendanceRatePct: Double = 90.0,
  val maxLateRatePct: Double = 10.0,
  val maxOvertimeHoursPerEmployee: Double = 40.0,
  val maxLeaveUtilizationPct: Double = 80.0,
  val maxMonthlyTurnoverPct: Double = 5.0,
  val shortageAlertGapPct: Double = -5.0,
  val minShiftCoveragePct: Double = 90.0,
  val smallGroupMinSize: Int = 5,
  val newHireRetentionDays: Int = 90,
)

@Immutable
data class ReportDefinition(
  val id: String,
  val reportCode: String,
  val title: String,
  val description: String = "",
  val category: ReportCategory = ReportCategory.WORKFORCE,
  val selectedFields: List<String> = emptyList(),
  val dateRangeStart: String? = null,
  val dateRangeEnd: String? = null,
  val isShared: Boolean = false,
  val updatedAt: String = "",
)

@Immutable
data class ReportRunRecord(
  val id: String,
  val category: String,
  val rowCount: Int,
  val durationMs: Int,
  val status: String,
  val executedAt: String,
)

@Immutable
data class ReportExportRecord(
  val id: String,
  val category: String,
  val exportFormat: String,
  val fileName: String,
  val rowCount: Int,
  val fileSizeBytes: Long,
  val sha256Checksum: String? = null,
  val status: String,
  val expiresAt: String? = null,
  val exportedAt: String,
)

@Immutable
data class ReportExecutionResult(
  val runId: String = "",
  val category: ReportCategory = ReportCategory.WORKFORCE,
  val columns: List<String> = emptyList(),
  val rows: List<Map<String, String>> = emptyList(),
  val rowCount: Int = 0,
  val durationMs: Int = 0,
  val periodStart: String = "",
  val periodEnd: String = "",
  val medicalMasked: Boolean = true,
  val executedAt: String = "",
)

@Immutable
data class AnalyticsBootstrapSnapshot(
  val preferences: AnalyticsPreferences? = null,
  val reportDefinitions: List<ReportDefinition> = emptyList(),
  val reportRuns: List<ReportRunRecord> = emptyList(),
  val exports: List<ReportExportRecord> = emptyList(),
  val insights: List<AnalyticsInsight> = emptyList(),
)

/**
 * UI-level visibility hint ONLY — all authorization is strictly enforced server-side
 * by Supabase RLS and SECURITY DEFINER RPCs.
 */
object AnalyticsRoleGuard {
  private val companyRoles = setOf(
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_OWNER,
    NexRole.TENANT_ADMIN,
    NexRole.PLATFORM_SUPER_ADMIN,
  )
  private val teamRoles = setOf(
    NexRole.SUPERVISOR,
    NexRole.DEPARTMENT_MANAGER,
    NexRole.BRANCH_MANAGER,
  )

  fun canOpenHub(actor: AttendanceActorContext): Boolean =
    actor.role in companyRoles || actor.role in teamRoles

  fun canManagePolicy(actor: AttendanceActorContext): Boolean =
    actor.role in setOf(NexRole.HR_MANAGER, NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN, NexRole.PLATFORM_SUPER_ADMIN)

  fun allowedCategories(actor: AttendanceActorContext, canViewSensitive: Boolean): List<ReportCategory> =
    if (canViewSensitive || actor.role in companyRoles) {
      ReportCategory.entries
    } else {
      ReportCategory.entries.filterNot { it.isSensitive }
    }
}
