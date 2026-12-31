package com.example.feature.scheduling

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext

/**
 * NEXHR PHASE 03C — WORKFORCE SCHEDULING ENGINE DOMAIN MODELS
 *
 * Strictly Supabase-first: every entity mirrors authoritative PostgreSQL rows.
 * API 24+ compatible (ISO YYYY-MM-DD strings & epoch millis; zero java.time.*).
 */

enum class SchedulingShiftPattern(val label: String) {
  FIXED("Tetap"),
  ROTATING("Rotasi"),
  FLEXIBLE("Fleksibel"),
  SPLIT("Split"),
  OVERNIGHT("Malam / Lintas Hari"),
}

enum class WorkSchedulePeriod(val label: String) {
  DAILY("Harian"),
  WEEKLY("Mingguan"),
  MONTHLY("Bulanan"),
}

enum class WorkScheduleStatus(val label: String) {
  DRAFT("Draf"),
  PENDING_APPROVAL("Menunggu Persetujuan"),
  APPROVED("Disetujui"),
  PUBLISHED("Dipublikasikan"),
  CANCELLED("Dibatalkan"),
  ARCHIVED("Diarsipkan"),
}

enum class RotationType(val label: String) {
  WEEKLY("Mingguan"),
  MONTHLY("Bulanan"),
  CUSTOM("Kustom"),
}

enum class RotationRunStatus(val label: String) {
  PREVIEW("Pratinjau"),
  PENDING_APPROVAL("Menunggu Persetujuan"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  APPLIED("Diterapkan"),
  CANCELLED("Dibatalkan"),
}

enum class ExchangeStatus(val label: String) {
  PENDING("Menunggu"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  CANCELLED("Dibatalkan"),
}

enum class ConflictSeverity(val label: String) {
  INFO("Info"),
  WARNING("Peringatan"),
  ERROR("Error"),
  BLOCKING("Memblokir"),
}

sealed interface SchedulingSyncState {
  data object Idle : SchedulingSyncState
  data object Loading : SchedulingSyncState
  data class Success(val message: String? = null) : SchedulingSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : SchedulingSyncState
}

@Immutable
data class SchedulingEmployeeRef(
  val id: String,
  val employeeCode: String,
  val fullName: String,
  val branchId: String? = null,
  val departmentId: String? = null,
  val isActive: Boolean = true,
)

@Immutable
data class SchedulingShift(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val shiftType: String = "REGULAR",
  val shiftPattern: SchedulingShiftPattern = SchedulingShiftPattern.FIXED,
  val startTime: String = "08:00",
  val endTime: String = "17:00",
  val breakMinutes: Int = 60,
  val paidBreak: Boolean = false,
  val deductBreakFromWork: Boolean = true,
  val workDurationTargetMinutes: Int = 480,
  val isOvernight: Boolean = false,
  val timezoneId: String = "Asia/Jakarta",
  val effectiveDate: String = "",
  val expirationDate: String? = null,
  val branchId: String? = null,
  val departmentId: String? = null,
  val applicableDays: List<Int> = listOf(1, 2, 3, 4, 5),
  val isActive: Boolean = true,
  val isArchived: Boolean = false,
) {
  val displayRange: String
    get() = "${startTime.take(5)}–${endTime.take(5)}${if (isOvernight) " (+1)" else ""}"
}

@Immutable
data class SchedulingWorkSchedule(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val description: String = "",
  val defaultShiftId: String,
  val schedulePeriod: WorkSchedulePeriod = WorkSchedulePeriod.WEEKLY,
  val scopeType: String = "BRANCH",
  val scopeTargetId: String? = null,
  val branchId: String? = null,
  val departmentId: String? = null,
  val workingDays: List<Int> = listOf(1, 2, 3, 4, 5),
  val timezoneId: String = "Asia/Jakarta",
  val effectiveFrom: String = "",
  val effectiveTo: String? = null,
  val status: WorkScheduleStatus = WorkScheduleStatus.DRAFT,
  val revisionNumber: Int = 1,
  val isRotating: Boolean = false,
  val isFlexible: Boolean = false,
  val isActive: Boolean = true,
  val publishedAt: String? = null,
)

@Immutable
data class SchedulingAssignment(
  val id: String,
  val tenantId: String,
  val scopeType: String,
  val scopeTargetId: String,
  val workScheduleId: String? = null,
  val shiftId: String,
  val effectiveFrom: String,
  val effectiveTo: String? = null,
  val workDate: String? = null,
  val status: WorkScheduleStatus = WorkScheduleStatus.PUBLISHED,
  val sourceType: String = "MANUAL",
  val isActive: Boolean = true,
)

@Immutable
data class SchedulingRotationRule(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val rotationType: RotationType = RotationType.WEEKLY,
  val cycleLengthDays: Int = 7,
  val minRestHours: Int = 11,
  val maxWeeklyHours: Int = 40,
  val legalVerificationStatus: String = "NEEDS_CONFIGURATION",
  val effectiveFrom: String = "",
  val effectiveTo: String? = null,
  val isActive: Boolean = true,
  val patternStepCount: Int = 0,
)

@Immutable
data class SchedulingRotationRun(
  val id: String,
  val tenantId: String,
  val rotationRuleId: String,
  val periodStart: String,
  val periodEnd: String,
  val status: RotationRunStatus = RotationRunStatus.PREVIEW,
  val candidateCount: Int = 0,
  val conflictCount: Int = 0,
  val decisionNote: String = "",
  val createdAt: String = "",
)

@Immutable
data class ShiftExchangeRequest(
  val id: String,
  val tenantId: String,
  val requesterEmployeeId: String,
  val targetEmployeeId: String,
  val requesterDate: String,
  val targetDate: String,
  val requesterShiftId: String,
  val targetShiftId: String,
  val reason: String = "",
  val status: ExchangeStatus = ExchangeStatus.PENDING,
  val decisionNote: String = "",
  val createdAt: String = "",
)

@Immutable
data class ScheduleConflictRecord(
  val id: String,
  val conflictType: String,
  val severity: ConflictSeverity = ConflictSeverity.WARNING,
  val employeeId: String? = null,
  val workScheduleId: String? = null,
  val assignmentId: String? = null,
  val conflictDate: String = "",
  val description: String = "",
  val resolutionSuggestion: String = "",
  val status: String = "OPEN",
  val detectedAt: String = "",
)

@Immutable
data class ScheduleAuditEvent(
  val id: String,
  val eventType: String,
  val entityType: String,
  val entityId: String? = null,
  val affectedEmployeeId: String? = null,
  val recordedAt: String = "",
)

@Immutable
data class PlannedOvertimeSummary(
  val id: String,
  val employeeId: String,
  val workDate: String,
  val estimatedMinutes: Int = 0,
  val approvedMinutes: Int? = null,
  val status: String = "PENDING",
  val overtimeType: String = "PLANNED",
)

@Immutable
data class PublishedScheduleDay(
  val workDate: String,
  val assignmentId: String? = null,
  val sourceType: String? = null,
  val shiftId: String? = null,
  val shiftCode: String? = null,
  val shiftName: String? = null,
  val startTime: String? = null,
  val endTime: String? = null,
  val isOvernight: Boolean = false,
  val hasApprovedLeave: Boolean = false,
  val leaveRequestId: String? = null,
  val plannedOvertimeId: String? = null,
  val plannedOvertimeMinutes: Int = 0,
  val plannedOvertimeStatus: String? = null,
)

@Immutable
data class SchedulingBootstrapSnapshot(
  val syncedAtIso: String = "",
  val canTeam: Boolean = false,
  val canManage: Boolean = false,
  val shifts: List<SchedulingShift> = emptyList(),
  val schedules: List<SchedulingWorkSchedule> = emptyList(),
  val assignments: List<SchedulingAssignment> = emptyList(),
  val rotationRules: List<SchedulingRotationRule> = emptyList(),
  val rotationRuns: List<SchedulingRotationRun> = emptyList(),
  val exchangeRequests: List<ShiftExchangeRequest> = emptyList(),
  val conflicts: List<ScheduleConflictRecord> = emptyList(),
  val events: List<ScheduleAuditEvent> = emptyList(),
  val plannedOvertime: List<PlannedOvertimeSummary> = emptyList(),
  val employees: List<SchedulingEmployeeRef> = emptyList(),
)

/**
 * UI permission hint helper. Authoritative authorization ALWAYS executes on Supabase PostgreSQL.
 */
object SchedulingRoleGuard {
  private val teamRoles = setOf(
    NexRole.SUPERVISOR,
    NexRole.DEPARTMENT_MANAGER,
    NexRole.BRANCH_MANAGER,
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_ADMIN,
    NexRole.TENANT_OWNER,
  )

  private val managerRoles = setOf(
    NexRole.DEPARTMENT_MANAGER,
    NexRole.BRANCH_MANAGER,
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_ADMIN,
    NexRole.TENANT_OWNER,
  )

  fun canViewTeam(actor: AttendanceActorContext): Boolean = actor.role in teamRoles
  fun canManageScheduling(actor: AttendanceActorContext): Boolean = actor.role in managerRoles
  fun canApproveExchange(actor: AttendanceActorContext): Boolean = actor.role in teamRoles
}
