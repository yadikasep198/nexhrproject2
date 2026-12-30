package com.example.feature.leave.domain.validation

import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.leave.domain.model.AttachmentValidationStatus
import com.example.feature.leave.domain.model.EmployeeLeaveProfileContext
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeaveBalance
import com.example.feature.leave.domain.model.LeaveDurationResult
import com.example.feature.leave.domain.model.LeaveEligibility
import com.example.feature.leave.domain.model.LeavePolicy
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.domain.model.LeaveRequestAttachment
import com.example.feature.leave.domain.model.LeaveStatus
import com.example.feature.leave.domain.model.LeaveTransaction
import com.example.feature.leave.domain.model.LeaveTransactionType
import com.example.feature.leave.domain.model.LeaveType
import com.example.feature.leave.domain.model.LeaveUnit
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure Kotlin Leave & Permission domain engine.
 * Handles exact ledger balance arithmetic (scaled integer basis points to avoid float drift),
 * accrual / carry-over / expiration, working-day & holiday duration estimation, attachment checks,
 * full 10-rule submission validation, and workflow approval guards.
 */
object LeaveDomainEngine {

  private const val SCALE = 100.0

  private fun toScaled(value: Double): Long = (value * SCALE).roundToLong()
  private fun fromScaled(scaled: Long): Double = scaled / SCALE

  /**
   * Computes a single [LeaveBalance] strictly from valid [LeaveTransaction] ledger entries.
   * Formula:
   *   totalQuota = OPENING_BALANCE + ACCRUAL + CARRY_OVER + positive ADJUSTMENT
   *   permanentUsed = sum(abs(USAGE)) - sum(REVERSAL) + negative ADJUSTMENT
   *   pendingReserved = sum(RESERVATION) - sum(RESERVATION_RELEASE)  (clamped >= 0)
   *   expiredUnits = sum(abs(EXPIRATION))
   *   availableBalance = totalQuota - permanentUsed - pendingReserved - expiredUnits
   */
  fun calculateBalanceFromLedger(
    leaveType: LeaveType,
    tenantId: String,
    employeeId: String,
    transactions: List<LeaveTransaction>,
  ): LeaveBalance {
    val relevant =
      transactions.filter {
        it.tenantId == tenantId &&
          it.employeeId == employeeId &&
          it.leaveTypeId == leaveType.id &&
          !it.isExpired
      }

    var quotaScaled = 0L
    var usedScaled = 0L
    var reservedScaled = 0L
    var expiredScaled = 0L

    relevant.forEach { tx ->
      val qty = toScaled(tx.quantity)
      when (tx.transactionType) {
        LeaveTransactionType.OPENING_BALANCE,
        LeaveTransactionType.ACCRUAL,
        LeaveTransactionType.CARRY_OVER -> quotaScaled += qty
        LeaveTransactionType.ADJUSTMENT -> {
          if (qty >= 0L) quotaScaled += qty else usedScaled += abs(qty)
        }
        LeaveTransactionType.USAGE -> usedScaled += abs(qty)
        LeaveTransactionType.REVERSAL -> usedScaled -= abs(qty)
        LeaveTransactionType.EXPIRATION -> expiredScaled += abs(qty)
        LeaveTransactionType.RESERVATION -> reservedScaled += abs(qty)
        LeaveTransactionType.RESERVATION_RELEASE -> reservedScaled -= abs(qty)
      }
    }

    val safeUsed = usedScaled.coerceAtLeast(0L)
    val safeReserved = reservedScaled.coerceAtLeast(0L)
    val availableScaled = (quotaScaled - safeUsed - safeReserved - expiredScaled)

    return LeaveBalance(
      tenantId = tenantId,
      employeeId = employeeId,
      leaveTypeId = leaveType.id,
      leaveTypeName = leaveType.name,
      unit = leaveType.unit,
      accentColorKey = leaveType.accentColorKey,
      totalQuota = fromScaled(quotaScaled),
      permanentUsed = fromScaled(safeUsed),
      pendingReserved = fromScaled(safeReserved),
      expiredUnits = fromScaled(expiredScaled),
      availableBalance = fromScaled(availableScaled),
      usesBalance = leaveType.usesBalance,
    )
  }

  /** Computes monthly/cycle accrual respecting optional max balance cap. */
  fun calculateAccrualUnits(currentBalance: Double, amountPerCycle: Double, maxBalanceCap: Double?): Double {
    if (amountPerCycle <= 0.0) return 0.0
    if (maxBalanceCap == null) return fromScaled(toScaled(amountPerCycle))
    val room = (toScaled(maxBalanceCap) - toScaled(currentBalance)).coerceAtLeast(0L)
    return fromScaled(minOf(toScaled(amountPerCycle), room))
  }

  /** Computes carry-over units capped by tenant policy. */
  fun calculateCarryOverUnits(remainingBalance: Double, enabled: Boolean, maxCarryOverUnits: Double): Double {
    if (!enabled || remainingBalance <= 0.0 || maxCarryOverUnits <= 0.0) return 0.0
    return fromScaled(minOf(toScaled(remainingBalance), toScaled(maxCarryOverUnits)))
  }

  /**
   * Estimates leave duration based on working days, weekends, holidays, half-day, or hourly rules.
   * Explicitly marks result as `isEstimate = true` — final authority lives on the server.
   */
  fun calculateDuration(
    leaveType: LeaveType,
    startDate: AttendanceDate,
    endDate: AttendanceDate,
    halfDayPeriod: HalfDayPeriod,
    startTime: AttendanceClockTime? = null,
    endTime: AttendanceClockTime? = null,
    holidayDates: Set<AttendanceDate> = emptySet(),
    shiftOffDays: Set<AttendanceDate> = emptySet(),
  ): LeaveDurationResult {
    if (endDate < startDate) {
      return LeaveDurationResult(
        durationUnits = 0.0,
        workingDays = 0,
        excludedWeekendDays = 0,
        excludedHolidays = 0,
        unit = leaveType.unit,
        isEstimate = true,
        summaryNote = "Tanggal selesai lebih awal dari tanggal mulai.",
      )
    }

    if (leaveType.unit == LeaveUnit.HOUR && leaveType.allowHourly && startTime != null && endTime != null) {
      val minutes = AttendanceTimeCalculator.calculateDurationMinutes(startTime, endTime, crossesMidnight = false)
      val hours = if (minutes > 0) fromScaled(toScaled(minutes / 60.0)) else 0.0
      return LeaveDurationResult(
        durationUnits = hours,
        workingDays = if (hours > 0) 1 else 0,
        excludedWeekendDays = 0,
        excludedHolidays = 0,
        unit = LeaveUnit.HOUR,
        isEstimate = true,
        summaryNote = "Estimasi durasi berbasis jam (perhitungan final dilakukan di server).",
      )
    }

    var workingDays = 0
    var weekendDays = 0
    var holidayCount = 0
    var cursor = startDate
    var guard = 0
    while (cursor <= endDate && guard < 366) {
      val dow = AttendanceTimeCalculator.dayOfWeekIso(cursor)
      val isWeekend = dow == 6 || dow == 7 || cursor in shiftOffDays
      val isHoliday = cursor in holidayDates
      when {
        isHoliday -> holidayCount++
        isWeekend -> weekendDays++
        else -> workingDays++
      }
      cursor = AttendanceTimeCalculator.addDays(cursor, 1)
      guard++
    }

    val units =
      if (startDate == endDate && leaveType.allowHalfDay && halfDayPeriod != HalfDayPeriod.FULL_DAY) {
        if (workingDays > 0) 0.5 else 0.0
      } else {
        workingDays.toDouble()
      }

    val summary =
      buildString {
        append("Estimasi ")
        append(if (units == 0.5) "0.5" else "${workingDays}")
        append(" ${leaveType.unit.fullLabel}")
        if (weekendDays > 0 || holidayCount > 0) {
          append(" (mengecualikan $weekendDays hari akhir pekan/off, $holidayCount hari libur)")
        }
        append(". Perhitungan final dilakukan di server.")
      }

    return LeaveDurationResult(
      durationUnits = units,
      workingDays = workingDays,
      excludedWeekendDays = weekendDays,
      excludedHolidays = holidayCount,
      unit = LeaveUnit.DAY,
      isEstimate = true,
      summaryNote = summary,
    )
  }

  /** Checks employee eligibility against policy tenure and active status. */
  fun checkEligibility(
    context: EmployeeLeaveProfileContext,
    leaveType: LeaveType,
    policy: LeavePolicy?,
  ): LeaveEligibility {
    if (!context.isEmployeeActive) {
      return LeaveEligibility(false, "Akun karyawan tidak aktif. Pengajuan cuti tidak diizinkan.")
    }
    if (!context.canSubmitLeave) {
      return LeaveEligibility(false, "Anda tidak memiliki izin untuk mengajukan cuti.")
    }
    if (!leaveType.isActive) {
      return LeaveEligibility(false, "Jenis cuti '${leaveType.name}' sedang tidak aktif untuk tenant Anda.")
    }
    if (policy != null && context.tenureMonths < policy.minTenureMonths) {
      return LeaveEligibility(
        false,
        "Masa kerja minimal ${policy.minTenureMonths} bulan diperlukan untuk ${leaveType.name} (saat ini ${context.tenureMonths} bulan).",
      )
    }
    return LeaveEligibility(true)
  }

  fun validateAttachment(
    attachment: LeaveRequestAttachment,
    policy: LeavePolicy?,
  ): AttachmentValidationStatus {
    val allowedExt = policy?.allowedAttachmentExtensions ?: listOf("pdf", "jpg", "jpeg", "png")
    val maxBytes = policy?.maxAttachmentBytes ?: (5L * 1024L * 1024L)
    if (attachment.extension.lowercase() !in allowedExt.map { it.lowercase() }) {
      return AttachmentValidationStatus.INVALID_FORMAT
    }
    if (attachment.sizeBytes <= 0L || attachment.sizeBytes > maxBytes) {
      return AttachmentValidationStatus.TOO_LARGE
    }
    return AttachmentValidationStatus.VALID
  }

  fun requestsOverlap(
    startA: AttendanceDate,
    endA: AttendanceDate,
    startB: AttendanceDate,
    endB: AttendanceDate,
  ): Boolean = startA <= endB && endA >= startB

  /** Full 10-rule submission validation prior to enqueueing or sending to server RPC. */
  fun validateLeaveRequest(
    context: EmployeeLeaveProfileContext,
    leaveType: LeaveType?,
    balance: LeaveBalance?,
    startDate: AttendanceDate?,
    endDate: AttendanceDate?,
    halfDayPeriod: HalfDayPeriod,
    startTime: AttendanceClockTime?,
    endTime: AttendanceClockTime?,
    reason: String,
    attachments: List<LeaveRequestAttachment>,
    existingRequests: List<LeaveRequest>,
    holidayDates: Set<AttendanceDate>,
    idempotencyKey: String,
    saveAsDraft: Boolean,
    excludeRequestId: String? = null,
  ): LeaveValidationResult {
    if (leaveType == null) {
      return LeaveValidationResult.Invalid("Pilih jenis cuti atau izin terlebih dahulu.")
    }
    val policy = leaveType.policy
    val eligibility = checkEligibility(context, leaveType, policy)
    if (!eligibility.isEligible) {
      return LeaveValidationResult.Invalid(eligibility.reason ?: "Tidak memenuhi syarat pengajuan.")
    }
    if (startDate == null || endDate == null) {
      return LeaveValidationResult.Invalid("Tanggal mulai dan selesai wajib valid (format YYYY-MM-DD).")
    }
    if (endDate < startDate) {
      return LeaveValidationResult.Invalid("Tanggal selesai tidak boleh lebih awal dari tanggal mulai.")
    }

    val duration =
      calculateDuration(
        leaveType = leaveType,
        startDate = startDate,
        endDate = endDate,
        halfDayPeriod = halfDayPeriod,
        startTime = startTime,
        endTime = endTime,
        holidayDates = holidayDates,
      )
    if (duration.durationUnits <= 0.0) {
      return LeaveValidationResult.Invalid(
        "Rentang tanggal terpilih tidak memiliki hari/jam kerja efektif."
      )
    }
    if (policy?.maxConsecutiveDays != null && duration.workingDays > policy.maxConsecutiveDays) {
      return LeaveValidationResult.Invalid(
        "Durasi melebihi batas maksimal ${policy.maxConsecutiveDays} hari berturut-turut sesuai kebijakan."
      )
    }

    // Duplicate idempotency check
    val duplicateIdem =
      existingRequests.any {
        it.idempotencyKey == idempotencyKey && it.id != excludeRequestId
      }
    if (duplicateIdem) {
      return LeaveValidationResult.Invalid("Pengajuan ganda terdeteksi. Muat ulang riwayat Anda.")
    }

    // Overlapping active requests check
    val conflicting =
      existingRequests.firstOrNull { req ->
        req.id != excludeRequestId &&
          req.status in
            setOf(
              LeaveStatus.PENDING,
              LeaveStatus.APPROVED,
              LeaveStatus.AWAITING_DOCUMENT,
              LeaveStatus.NEEDS_REVISION,
            ) &&
          requestsOverlap(startDate, endDate, req.startDate, req.endDate)
      }
    if (conflicting != null) {
      return LeaveValidationResult.Invalid(
        "Tanggal bertabrakan dengan pengajuan ${conflicting.leaveTypeName} (${conflicting.dateRangeLabel})."
      )
    }

    // Balance check (skip negative block when policy allows or type does not track balance)
    if (leaveType.usesBalance && policy?.allowNegativeBalance != true) {
      val available = balance?.availableBalance ?: 0.0
      if (toScaled(duration.durationUnits) > toScaled(available)) {
        return LeaveValidationResult.Invalid(
          "Saldo ${leaveType.name} tidak mencukupi (tersedia ${balance?.displayAvailable ?: "0"} ${leaveType.unit.shortLabel})."
        )
      }
    }

    // Attachment policy validation
    attachments.forEach { att ->
      when (validateAttachment(att, policy)) {
        AttachmentValidationStatus.INVALID_FORMAT ->
          return LeaveValidationResult.Invalid("Format lampiran '${att.fileName}' tidak didukung.")
        AttachmentValidationStatus.TOO_LARGE ->
          return LeaveValidationResult.Invalid("Ukuran lampiran '${att.fileName}' melebihi batas maksimal.")
        AttachmentValidationStatus.VALID -> Unit
      }
    }

    val requiresDocNow =
      leaveType.requiresAttachment ||
        (leaveType.attachmentRequiredAfterDays != null &&
          duration.workingDays > leaveType.attachmentRequiredAfterDays)
    if (!saveAsDraft && requiresDocNow && attachments.isEmpty()) {
      return LeaveValidationResult.Invalid(
        "Lampiran dokumen wajib dilampirkan untuk ${leaveType.name} (${duration.workingDays} hari)."
      )
    }

    if (!saveAsDraft && reason.trim().length < 5) {
      return LeaveValidationResult.Invalid("Alasan pengajuan wajib diisi minimal 5 karakter.")
    }

    return LeaveValidationResult.Valid(duration = duration)
  }

  /**
   * Guards leave approval workflow state transitions.
   * Employees cannot self-approve/reject, and Approved requests cannot be deleted directly.
   */
  fun canTransitionStatus(
    from: LeaveStatus,
    to: LeaveStatus,
    isSelfApprover: Boolean,
  ): Boolean {
    if (isSelfApprover && (to == LeaveStatus.APPROVED || to == LeaveStatus.REJECTED)) {
      return false
    }
    return when (from) {
      LeaveStatus.DRAFT ->
        to == LeaveStatus.PENDING ||
          to == LeaveStatus.AWAITING_DOCUMENT ||
          to == LeaveStatus.CANCELLED
      LeaveStatus.PENDING, LeaveStatus.AWAITING_DOCUMENT ->
        to == LeaveStatus.APPROVED ||
          to == LeaveStatus.REJECTED ||
          to == LeaveStatus.NEEDS_REVISION ||
          to == LeaveStatus.CANCELLED
      LeaveStatus.NEEDS_REVISION ->
        to == LeaveStatus.PENDING ||
          to == LeaveStatus.DRAFT ||
          to == LeaveStatus.CANCELLED
      LeaveStatus.APPROVED, LeaveStatus.REJECTED, LeaveStatus.CANCELLED -> false
    }
  }
}

sealed interface LeaveValidationResult {
  data class Valid(val duration: LeaveDurationResult) : LeaveValidationResult
  data class Invalid(val message: String) : LeaveValidationResult
}
