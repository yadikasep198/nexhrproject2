package com.example.feature.calendar

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext

/**
 * NEXHR PHASE 03D — HOLIDAY CALENDAR & WORKFORCE AVAILABILITY DOMAIN MODELS
 *
 * Strictly Supabase-first: zero hardcoded operational holiday rows.
 * API 24+ compatible (ISO YYYY-MM-DD strings & epoch millis; zero java.time.*).
 */

enum class HolidayCategory(val label: String) {
  NATIONAL("Libur Nasional"),
  JOINT_LEAVE("Cuti Bersama"),
  COMPANY("Libur Perusahaan"),
  REGIONAL("Libur Regional"),
  COMPANY_CLOSURE("Penutupan Perusahaan"),
  PARTIAL_CLOSURE("Penutupan Parsial"),
}

enum class HolidayScopeType(val label: String) {
  NATIONAL("Nasional"),
  COMPANY("Perusahaan"),
  BRANCH("Cabang"),
  DEPARTMENT("Departemen"),
  REGIONAL("Regional"),
  EMPLOYEE_GROUP("Grup Karyawan"),
}

enum class HolidayValidationStatus(val label: String) {
  DRAFT("Draf"),
  NEEDS_VERIFICATION("Perlu Verifikasi"),
  VERIFIED("Terverifikasi"),
  PUBLISHED("Dipublikasikan"),
  ARCHIVED("Diarsipkan"),
}

enum class WorkweekType(val label: String) {
  FIVE_DAY("5 Hari Kerja"),
  SIX_DAY("6 Hari Kerja"),
  CUSTOM("Kustom"),
  FLEXIBLE("Fleksibel"),
}

enum class AvailabilityStatus(val label: String) {
  AVAILABLE("Tersedia"),
  SCHEDULED("Terjadwal"),
  ON_LEAVE("Cuti Disetujui"),
  SICK_LEAVE("Cuti Sakit"),
  PUBLIC_HOLIDAY("Libur Resmi"),
  COMPANY_HOLIDAY("Libur Perusahaan"),
  WEEKLY_REST("Istirahat Mingguan"),
  UNAVAILABLE("Tidak Tersedia"),
  TEMPORARY_UNAVAILABILITY("Tidak Tersedia Sementara"),
}

enum class ConflictLevel(val label: String) {
  HARD_CONFLICT("Konflik Keras"),
  SOFT_WARNING("Peringatan"),
}

sealed interface CalendarSyncState {
  data object Idle : CalendarSyncState
  data object Loading : CalendarSyncState
  data class Success(val message: String? = null) : CalendarSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : CalendarSyncState
}

@Immutable
data class HolidayCalendarEntry(
  val id: String,
  val tenantId: String? = null,
  val holidayDate: String,
  val calendarYear: Int,
  val name: String,
  val description: String = "",
  val isNational: Boolean = false,
  val holidayCategory: HolidayCategory = HolidayCategory.COMPANY,
  val scopeType: HolidayScopeType = HolidayScopeType.COMPANY,
  val branchId: String? = null,
  val departmentId: String? = null,
  val employeeGroupCode: String? = null,
  val provinceCode: String? = null,
  val cityName: String? = null,
  val partialStartTime: String? = null,
  val partialEndTime: String? = null,
  val sourceReference: String = "",
  val validationStatus: HolidayValidationStatus = HolidayValidationStatus.NEEDS_VERIFICATION,
  val version: Int = 1,
  val effectiveDate: String? = null,
  val verifiedAt: String? = null,
  val isActive: Boolean = true,
  val isArchived: Boolean = false,
) {
  val isPartialClosure: Boolean get() = holidayCategory == HolidayCategory.PARTIAL_CLOSURE
  val isGlobalNational: Boolean get() = tenantId.isNullOrBlank()
}

@Immutable
data class WorkingDayPolicy(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val workweekType: WorkweekType = WorkweekType.FIVE_DAY,
  val scopeType: String = "COMPANY",
  val branchId: String? = null,
  val departmentId: String? = null,
  val employeeGroupCode: String? = null,
  val workingDays: List<Int> = listOf(1, 2, 3, 4, 5),
  val weeklyRestDays: List<Int> = listOf(6, 7),
  val specialOperatingDates: List<String> = emptyList(),
  val timezoneId: String = "Asia/Jakarta",
  val legalBasis: String = "",
  val legalVerificationStatus: String = "NEEDS_CONFIGURATION",
  val version: Int = 1,
  val effectiveFrom: String = "",
  val effectiveTo: String? = null,
  val isActive: Boolean = true,
)

@Immutable
data class AvailabilityOverride(
  val id: String,
  val employeeId: String,
  val startDate: String,
  val endDate: String,
  val availabilityStatus: AvailabilityStatus = AvailabilityStatus.TEMPORARY_UNAVAILABILITY,
  val publicLabel: String = "Tidak Tersedia Sementara",
  val internalReason: String = "",
  val isSensitive: Boolean = false,
)

@Immutable
data class CalendarPublication(
  val id: String,
  val tenantId: String,
  val calendarYear: Int,
  val scopeType: String = "COMPANY",
  val branchId: String? = null,
  val departmentId: String? = null,
  val version: Int = 1,
  val status: String = "DRAFT",
  val holidayCount: Int = 0,
  val note: String = "",
  val publishedAt: String? = null,
  val createdAt: String = "",
)

@Immutable
data class CalendarAuditEvent(
  val id: String,
  val eventType: String,
  val entityType: String,
  val entityId: String? = null,
  val recordedAt: String = "",
)

@Immutable
data class CalendarBranchRef(
  val id: String,
  val code: String,
  val name: String,
  val city: String = "",
  val timezone: String = "Asia/Jakarta",
)

@Immutable
data class EmployeeAvailabilityDay(
  val date: String,
  val status: AvailabilityStatus = AvailabilityStatus.AVAILABLE,
  val label: String = "Tersedia",
)

@Immutable
data class AssignmentValidationIssue(
  val level: ConflictLevel,
  val code: String,
  val message: String,
)

@Immutable
data class AssignmentValidationResult(
  val employeeId: String,
  val targetDate: String,
  val canAssign: Boolean,
  val issues: List<AssignmentValidationIssue> = emptyList(),
)

@Immutable
data class HolidayBatchImportInput(
  val holidayDate: String,
  val name: String,
  val holidayCategory: HolidayCategory = HolidayCategory.NATIONAL,
  val description: String = "",
)

@Immutable
data class HolidayBatchImportResult(
  val imported: Int,
  val skipped: Int,
)

@Immutable
data class CalendarBootstrapSnapshot(
  val syncedAtIso: String = "",
  val canManage: Boolean = false,
  val canTeam: Boolean = false,
  val holidays: List<HolidayCalendarEntry> = emptyList(),
  val workingDayPolicies: List<WorkingDayPolicy> = emptyList(),
  val publications: List<CalendarPublication> = emptyList(),
  val availabilityOverrides: List<AvailabilityOverride> = emptyList(),
  val events: List<CalendarAuditEvent> = emptyList(),
  val branches: List<CalendarBranchRef> = emptyList(),
  val personalAvailability: List<EmployeeAvailabilityDay> = emptyList(),
)

/**
 * UI permission hint helper. Authoritative authorization ALWAYS executes on Supabase PostgreSQL.
 */
object CalendarRoleGuard {
  private val teamRoles = setOf(
    NexRole.SUPERVISOR,
    NexRole.DEPARTMENT_MANAGER,
    NexRole.BRANCH_MANAGER,
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_ADMIN,
    NexRole.TENANT_OWNER,
  )

  private val manageRoles = setOf(
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_ADMIN,
    NexRole.TENANT_OWNER,
  )

  fun canViewTeam(actor: AttendanceActorContext): Boolean = actor.role in teamRoles
  fun canManageCalendar(actor: AttendanceActorContext): Boolean = actor.role in manageRoles
  fun canPublishCalendar(actor: AttendanceActorContext): Boolean = actor.role in manageRoles
  fun canOverrideAvailability(actor: AttendanceActorContext): Boolean =
    actor.role in manageRoles || actor.role == NexRole.DEPARTMENT_MANAGER || actor.role == NexRole.BRANCH_MANAGER
}

fun formatIsoDayOfWeekLabel(day: Int): String = when (day) {
  1 -> "Sen"
  2 -> "Sel"
  3 -> "Rab"
  4 -> "Kam"
  5 -> "Jum"
  6 -> "Sab"
  7 -> "Min"
  else -> "$day"
}
