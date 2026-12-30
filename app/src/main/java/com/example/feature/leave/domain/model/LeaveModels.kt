package com.example.feature.leave.domain.model

import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.SyncStatus
import kotlin.math.abs
import kotlin.math.roundToInt

/** Measurement unit for leave quotas, ledger entries, and durations. */
enum class LeaveUnit(val shortLabel: String, val fullLabel: String) {
  DAY("hr", "hari kerja"),
  HOUR("jam", "jam"),
}

/** Policy source tier separating Indonesian statutory baseline from company/contract overrides. */
enum class LeavePolicySourceTier(val label: String) {
  STATUTORY_MINIMUM("Ketentuan Hukum Minimum"),
  COMPANY_POLICY("Kebijakan Internal Perusahaan"),
  EMPLOYMENT_CONTRACT("Perjanjian Kerja"),
  TENANT_OVERRIDE("Kebijakan Khusus Tenant"),
}

/**
 * Comprehensive leave request workflow statuses matching UI-01E spec.
 * Displayed cleanly as pill badges without relying on color alone.
 */
enum class LeaveStatus(val label: String) {
  DRAFT("Draft"),
  PENDING("Menunggu"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  CANCELLED("Dibatalkan"),
  NEEDS_REVISION("Perlu Perbaikan"),
  AWAITING_DOCUMENT("Menunggu Dokumen"),
}

/** Ledger transaction types governing immutable balance accounting. */
enum class LeaveTransactionType(val label: String, val affectsPermanentBalance: Boolean) {
  OPENING_BALANCE("Saldo Awal", true),
  ACCRUAL("Akrual", true),
  USAGE("Pemakaian", true),
  REVERSAL("Pembalikan", true),
  CARRY_OVER("Carry Over", true),
  ADJUSTMENT("Penyesuaian", true),
  EXPIRATION("Kedaluwarsa", true),
  RESERVATION("Reservasi Pending", false),
  RESERVATION_RELEASE("Pelepasan Reservasi", false),
}

enum class LeaveTransactionSource(val label: String) {
  SYSTEM_POLICY("Sistem Kebijakan"),
  EMPLOYEE_REQUEST("Pengajuan Karyawan"),
  APPROVAL_ENGINE("Workflow Persetujuan"),
  HR_ADMIN("HR Admin"),
  MIGRATION("Migrasi Saldo"),
}

enum class LeaveCalendarEntryKind(val label: String) {
  APPROVED_LEAVE("Cuti Disetujui"),
  PENDING_LEAVE("Cuti Menunggu"),
  NATIONAL_HOLIDAY("Libur Nasional"),
  COMPANY_HOLIDAY("Libur Perusahaan"),
  WORK_SHIFT("Jadwal Kerja"),
  WEEKEND("Libur Akhir Pekan"),
}

enum class HalfDayPeriod(val label: String) {
  FULL_DAY("Seharian Penuh"),
  MORNING("Setengah Hari (Pagi)"),
  AFTERNOON("Setengah Hari (Siang)"),
}

enum class AttachmentValidationStatus {
  VALID,
  INVALID_FORMAT,
  TOO_LARGE,
}

/**
 * Open, tenant-configurable leave type (NOT a closed enum so custom tenant policies work
 * without Android source-code changes).
 */
data class LeaveType(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val description: String,
  val unit: LeaveUnit = LeaveUnit.DAY,
  val accentColorKey: String = "emerald",
  val isActive: Boolean = true,
  val usesBalance: Boolean = true,
  val allowHalfDay: Boolean = false,
  val allowHourly: Boolean = false,
  val requiresAttachment: Boolean = false,
  val attachmentRequiredAfterDays: Int? = null,
  val showInSummaryGrid: Boolean = true,
  val sortOrder: Int = 0,
  val policy: LeavePolicy? = null,
)

data class LeaveAccrualRule(
  val id: String,
  val frequencyLabel: String, // e.g., "Tahunan", "Bulanan"
  val amountPerCycle: Double,
  val maxBalanceCap: Double? = null,
  val prorateOnJoin: Boolean = true,
)

data class LeaveCarryOverRule(
  val id: String,
  val enabled: Boolean,
  val maxCarryOverUnits: Double,
  val expiryMonthsAfterPeriod: Int,
)

/**
 * Versioned leave policy carrying explicit effective dates and regulatory/company source metadata.
 * UI never hardcodes legal numbers; policy comes from backend/repository configuration.
 */
data class LeavePolicy(
  val id: String,
  val tenantId: String,
  val leaveTypeId: String,
  val version: Int,
  val sourceTier: LeavePolicySourceTier,
  val sourceReference: String, // e.g., "Baseline UU 13/2003 jo. UU 6/2023 (verifikasi hukum diperlukan)"
  val effectiveFrom: AttendanceDate,
  val effectiveTo: AttendanceDate? = null,
  val minTenureMonths: Int = 0,
  val maxConsecutiveDays: Int? = null,
  val minNoticeDays: Int = 0,
  val allowNegativeBalance: Boolean = false,
  val reserveOnSubmit: Boolean = true,
  val allowTeamAbsenceSummary: Boolean = false,
  val accrualRule: LeaveAccrualRule? = null,
  val carryOverRule: LeaveCarryOverRule? = null,
  val maxAttachmentBytes: Long = 5L * 1024L * 1024L,
  val allowedAttachmentExtensions: List<String> = listOf("pdf", "jpg", "jpeg", "png"),
  val complianceNotice: String =
    "Baseline kebijakan bersifat informatif; kepatuhan final wajib diverifikasi tim hukum dan HR perusahaan.",
)

/** Immutable leave ledger entry recording every balance mutation or pending reservation. */
data class LeaveTransaction(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val leaveTypeId: String,
  val transactionType: LeaveTransactionType,
  /** Positive adds balance / reserves; negative consumes / releases depending on type. */
  val quantity: Double,
  val effectiveDate: AttendanceDate,
  val referenceId: String? = null,
  val createdBy: String,
  val createdAtLabel: String,
  val reason: String,
  val source: LeaveTransactionSource,
  val isExpired: Boolean = false,
)

/**
 * Derived leave balance computed strictly from valid [LeaveTransaction] ledger entries.
 * Never mutated directly as a standalone editable field.
 */
data class LeaveBalance(
  val tenantId: String,
  val employeeId: String,
  val leaveTypeId: String,
  val leaveTypeName: String,
  val unit: LeaveUnit,
  val accentColorKey: String,
  val totalQuota: Double,
  val permanentUsed: Double,
  val pendingReserved: Double,
  val expiredUnits: Double,
  val availableBalance: Double,
  val usesBalance: Boolean = true,
) {
  val progressFraction: Float
    get() =
      if (totalQuota > 0.0) (availableBalance / totalQuota).toFloat().coerceIn(0f, 1f)
      else 0f

  fun formatQuantity(value: Double): String {
    val rounded = (value * 100.0).roundToInt() / 100.0
    return if (abs(rounded - rounded.toInt()) < 0.001) rounded.toInt().toString()
    else rounded.toString()
  }

  val displayAvailable: String get() = formatQuantity(availableBalance)
  val displayTotal: String get() = formatQuantity(totalQuota)
}

data class LeaveRequestAttachment(
  val id: String,
  val fileName: String,
  val extension: String,
  val sizeBytes: Long,
  val localUri: String? = null,
  val remoteStoragePath: String? = null,
  val isUploaded: Boolean = false,
) {
  val sizeLabel: String
    get() =
      when {
        sizeBytes >= 1024L * 1024L -> "%.1f MB".format(sizeBytes / (1024.0 * 1024.0))
        sizeBytes >= 1024L -> "${sizeBytes / 1024L} KB"
        else -> "$sizeBytes B"
      }
}

data class LeaveApprovalStep(
  val stepOrder: Int,
  val approverName: String,
  val approverRole: String,
  val departmentScope: String,
  val status: LeaveStatus,
  val deadlineLabel: String? = null,
  val decidedAtLabel: String? = null,
  val delegatedFrom: String? = null,
  val escalated: Boolean = false,
  val note: String? = null,
)

data class LeaveApproval(
  val instanceId: String,
  val workflowName: String,
  val currentStepOrder: Int,
  val overallStatus: LeaveStatus,
  val steps: List<LeaveApprovalStep>,
)

data class LeaveAuditEntry(
  val fieldName: String,
  val oldValue: String,
  val newValue: String,
  val changedBy: String,
  val changedAtLabel: String,
)

data class LeaveRequest(
  val id: String,
  val requestNumber: String,
  val tenantId: String,
  val employeeId: String,
  val leaveTypeId: String,
  val leaveTypeName: String,
  val unit: LeaveUnit = LeaveUnit.DAY,
  val startDate: AttendanceDate,
  val endDate: AttendanceDate,
  val halfDayPeriod: HalfDayPeriod = HalfDayPeriod.FULL_DAY,
  val startTime: AttendanceClockTime? = null,
  val endTime: AttendanceClockTime? = null,
  val durationUnits: Double,
  val workingDaysCount: Int,
  val reason: String,
  val additionalNote: String = "",
  val delegateName: String = "",
  val attachments: List<LeaveRequestAttachment> = emptyList(),
  val status: LeaveStatus,
  val submittedAtLabel: String,
  val approverName: String,
  val approval: LeaveApproval? = null,
  val decisionNote: String? = null,
  val auditTrail: List<LeaveAuditEntry> = emptyList(),
  val idempotencyKey: String,
  val syncStatus: SyncStatus = SyncStatus.SYNCED,
  val isPreviewData: Boolean = true,
) {
  val dateRangeLabel: String
    get() =
      if (startDate == endDate) startDate.toShortIndonesian()
      else "${startDate.day}–${endDate.toShortIndonesian()}"

  val durationLabel: String
    get() {
      val rounded = (durationUnits * 100.0).roundToInt() / 100.0
      val qty =
        if (abs(rounded - rounded.toInt()) < 0.001) rounded.toInt().toString()
        else rounded.toString()
      val suffix =
        if (halfDayPeriod != HalfDayPeriod.FULL_DAY) " (${halfDayPeriod.label})"
        else ""
      return "$qty ${unit.fullLabel}$suffix"
    }
}

data class LeaveCalendarEntry(
  val id: String,
  val date: AttendanceDate,
  val kind: LeaveCalendarEntryKind,
  val title: String,
  val subtitle: String? = null,
  val referenceRequestId: String? = null,
  val isPersonalOnly: Boolean = true,
)

data class TeamAbsenceSummary(
  val date: AttendanceDate,
  val absentCount: Int,
  val note: String, // Intentionally anonymous summary — never reveals other employees' private details
)

data class LeaveEligibility(
  val isEligible: Boolean,
  val reason: String? = null,
)

data class LeaveDurationResult(
  val durationUnits: Double,
  val workingDays: Int,
  val excludedWeekendDays: Int,
  val excludedHolidays: Int,
  val unit: LeaveUnit,
  val isEstimate: Boolean = true,
  val summaryNote: String,
)

data class EmployeeLeaveProfileContext(
  val tenantId: String,
  val employeeId: String,
  val isEmployeeActive: Boolean = true,
  val tenureMonths: Int = 24,
  val canSubmitLeave: Boolean = true,
  val defaultApproverName: String = "Siti Rahmawati",
  val defaultApproverRole: String = "Head of Product Design",
  val defaultDelegateName: String = "Nadya Putri",
)
