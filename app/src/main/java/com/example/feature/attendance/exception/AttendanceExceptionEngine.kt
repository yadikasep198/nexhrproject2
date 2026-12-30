package com.example.feature.attendance.exception

import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreRecord
import com.example.feature.attendance.core.AttendancePolicyConfig
import com.example.feature.attendance.core.AttendanceSessionStatus
import com.example.feature.attendance.shift.ScheduleExceptionRecord
import com.example.feature.attendance.shift.ScheduleExceptionType
import com.example.feature.attendance.shift.ShiftDefinition
import com.example.feature.attendance.shift.ShiftTimeTrackingEngine
import com.example.feature.attendance.shift.ShiftType
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * NEXHR PHASE 02E — LATE ARRIVAL, EARLY DEPARTURE & ABSENCE MANAGEMENT ENGINE
 *
 * Enforces every business & security rule deterministically:
 * 1. Uses `Asia/Jakarta` default (supports company/branch WIB/WITA/WIT).
 * 2. Computes lateness & early departure strictly from actual assigned ShiftDefinition + tolerances.
 * 3. Holidays & non-working days NEVER auto-generate Unexcused Absence.
 * 4. Overnight shifts resolve end date across midnight accurately.
 * 5. Flexible shifts follow policy configuration without false late/early penalties.
 * 6. Approved leaves (integrated via `leave_requests`) & pre-approved permits are never violations.
 * 7. Incomplete attendance sessions (check-in without check-out) NEVER auto-conclude early/absent.
 * 8. Strict tenant isolation, RBAC scope enforcement, anti-self-approval, audit trail & notifications.
 * 9. Idempotent sync & review prevent duplicate records across retries.
 */
class AttendanceExceptionEngine(
  private val serverClockMs: () -> Long = { System.currentTimeMillis() },
  private val shiftEngine: ShiftTimeTrackingEngine = ShiftTimeTrackingEngine(serverClockMs),
) {

  private val approverRoles = setOf(
    NexRole.SUPERVISOR,
    NexRole.DEPARTMENT_MANAGER,
    NexRole.BRANCH_MANAGER,
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_OWNER,
    NexRole.TENANT_ADMIN,
    NexRole.PLATFORM_SUPER_ADMIN,
  )

  private val hrNoteRoles = setOf(
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_OWNER,
    NexRole.TENANT_ADMIN,
    NexRole.PLATFORM_SUPER_ADMIN,
  )

  private val tenantWideViewRoles = setOf(
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_OWNER,
    NexRole.TENANT_ADMIN,
    NexRole.PLATFORM_SUPER_ADMIN,
  )

  private val allowedDocMimes = setOf("image/jpeg", "image/png", "image/webp", "application/pdf")
  private val maxDocBytes = 5_242_880L

  fun canViewRecord(actor: AttendanceActorContext, record: AttendanceExceptionRecord): Boolean {
    if (!actor.isSessionValid || actor.tenantId != record.tenantId) return false
    if (actor.employeeId != null && actor.employeeId == record.employeeId) return true
    return when (actor.role) {
      in tenantWideViewRoles -> true
      NexRole.BRANCH_MANAGER -> actor.branchId != null && actor.branchId == record.branchId
      NexRole.DEPARTMENT_MANAGER, NexRole.SUPERVISOR ->
        actor.departmentId != null && actor.departmentId == record.departmentId
      else -> false
    }
  }

  fun canApproveRecord(actor: AttendanceActorContext, record: AttendanceExceptionRecord): Boolean {
    if (!actor.isSessionValid || actor.tenantId != record.tenantId) return false
    if (actor.role !in approverRoles) return false
    // Prevent self-approval abuse
    if (actor.employeeId != null && actor.employeeId == record.employeeId) return false
    return when (actor.role) {
      in tenantWideViewRoles -> true
      NexRole.BRANCH_MANAGER -> actor.branchId != null && actor.branchId == record.branchId
      NexRole.DEPARTMENT_MANAGER, NexRole.SUPERVISOR ->
        actor.departmentId != null && actor.departmentId == record.departmentId
      else -> false
    }
  }

  fun canEditHrNote(actor: AttendanceActorContext, record: AttendanceExceptionRecord): Boolean =
    actor.isSessionValid && actor.tenantId == record.tenantId && actor.role in hrNoteRoles

  /**
   * Idempotently detects Late Arrival, Early Departure, or Absence for an employee on `workDateIso`
   * using real schedule, holidays, existing approved leave_requests, and attendance records.
   */
  fun detectAndSyncForEmployeeDay(
    state: ExceptionDirectoryState,
    actor: AttendanceActorContext,
    targetEmployeeId: String,
    targetEmployeeName: String,
    targetEmployeeNumber: String? = null,
    targetBranchId: String? = null,
    targetBranchName: String = "",
    targetDepartmentId: String? = null,
    targetDepartmentName: String = "",
    workDateIso: String,
    shift: ShiftDefinition?,
    policy: AttendancePolicyConfig,
    attendanceRecord: AttendanceCoreRecord?,
    holidaysIso: Set<String> = emptySet(),
    scheduleExceptions: List<ScheduleExceptionRecord> = emptyList(),
    approvedLeaveRequestId: String? = null,
    preApprovedEarlyPermit: Boolean = false,
    allowPostEventEarlyReason: Boolean = true,
    idempotencySeed: String = "sync",
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<ExceptionDirectoryState> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    if (actor.tenantId.isBlank()) return Result.failure(SecurityException("Tenant tidak valid."))
    if (actor.employeeId != targetEmployeeId && actor.role !in approverRoles) {
      return Result.failure(SecurityException("Tidak diizinkan melakukan sinkronisasi exception karyawan lain."))
    }

    val tzId = shift?.timezoneId ?: policy.timezoneId.ifBlank { "Asia/Jakarta" }
    var current = state

    // 1. Existing approved leave integrates cleanly as APPROVED_LEAVE (RESOLVED, never violation)
    if (!approvedLeaveRequestId.isNullOrBlank()) {
      val dedupKey = "${actor.tenantId}::$targetEmployeeId::${ExceptionDomain.ABSENCE.name}::$workDateIso"
      if (current.exceptions.values.none { dedupKeyOf(it) == dedupKey }) {
        val rec = AttendanceExceptionRecord(
          id = "exc-${UUID.randomUUID()}",
          tenantId = actor.tenantId,
          employeeId = targetEmployeeId,
          employeeName = targetEmployeeName,
          employeeNumber = targetEmployeeNumber,
          branchId = targetBranchId,
          branchName = targetBranchName,
          departmentId = targetDepartmentId,
          departmentName = targetDepartmentName,
          attendanceRecordId = attendanceRecord?.recordId,
          domain = ExceptionDomain.ABSENCE,
          workDateIso = workDateIso,
          timezoneId = tzId,
          status = ExceptionWorkflowStatus.RESOLVED,
          violationMinutes = 0,
          isViolation = false,
          absenceCategory = AbsenceCategory.APPROVED_LEAVE,
          linkedLeaveRequestId = approvedLeaveRequestId,
          reasonDetail = "Terintegrasi otomatis dengan cuti resmi yang telah disetujui.",
          idempotencyKey = "$idempotencySeed:leave:$dedupKey",
          resolvedAtEpochMs = serverNowEpochMs,
          createdAtEpochMs = serverNowEpochMs,
          updatedAtEpochMs = serverNowEpochMs,
        )
        current = appendRecordWithAudit(
          state = current,
          record = rec,
          actorUserId = actor.authUserId,
          action = "LEAVE_INTEGRATED_RESOLVED",
          notifyTitle = null,
          notifyBody = null,
          serverNowEpochMs = serverNowEpochMs,
        )
      }
      return Result.success(current)
    }

    // 2. Holidays & non-working days are NEVER automatically treated as Unexcused Absence
    val isDayHolidayOrRest =
      workDateIso in holidaysIso ||
        scheduleExceptions.any {
          it.tenantId == actor.tenantId &&
            it.isActive &&
            it.exceptionDateIso == workDateIso &&
            it.exceptionType in setOf(ScheduleExceptionType.HOLIDAY, ScheduleExceptionType.REST_DAY) &&
            (it.employeeId == targetEmployeeId || (it.employeeId == null && (it.branchId == null || it.branchId == targetBranchId)))
        }
    val isoDow = resolveIsoDayOfWeek(workDateIso, tzId)
    val isNonWorkingDay = shift != null && isoDow !in shift.applicableDays
    if (isDayHolidayOrRest || isNonWorkingDay) {
      return Result.success(current)
    }

    // 3. No valid attendance record on an active working day -> UNEXCUSED_ABSENCE
    //    (Never mark UNEXCUSED_ABSENCE if employee already has a LATE_ARRIVAL/EARLY_DEPARTURE record on that date)
    val activeRecord = attendanceRecord?.takeIf { it.sessionStatus != AttendanceSessionStatus.CANCELLED }
    if (activeRecord == null) {
      val hasAttendanceExceptionAlready =
        current.exceptions.values.any {
          it.tenantId == actor.tenantId &&
            it.employeeId == targetEmployeeId &&
            it.workDateIso == workDateIso &&
            it.domain != ExceptionDomain.ABSENCE
        }
      if (hasAttendanceExceptionAlready) return Result.success(current)
      val dedupKey = "${actor.tenantId}::$targetEmployeeId::${ExceptionDomain.ABSENCE.name}::$workDateIso"
      if (current.exceptions.values.none { dedupKeyOf(it) == dedupKey }) {
        val rec = AttendanceExceptionRecord(
          id = "exc-${UUID.randomUUID()}",
          tenantId = actor.tenantId,
          employeeId = targetEmployeeId,
          employeeName = targetEmployeeName,
          employeeNumber = targetEmployeeNumber,
          branchId = targetBranchId,
          branchName = targetBranchName,
          departmentId = targetDepartmentId,
          departmentName = targetDepartmentName,
          domain = ExceptionDomain.ABSENCE,
          workDateIso = workDateIso,
          timezoneId = tzId,
          status = ExceptionWorkflowStatus.DETECTED,
          violationMinutes = 0,
          isViolation = true,
          shiftId = shift?.id,
          shiftLabel = shift?.name ?: "",
          absenceCategory = AbsenceCategory.UNEXCUSED_ABSENCE,
          idempotencyKey = "$idempotencySeed:abs:$dedupKey",
          createdAtEpochMs = serverNowEpochMs,
          updatedAtEpochMs = serverNowEpochMs,
        )
        current = appendRecordWithAudit(
          state = current,
          record = rec,
          actorUserId = actor.authUserId,
          action = "ABSENCE_DETECTED",
          notifyTitle = "Ketidakhadiran Terdeteksi",
          notifyBody = "Tidak ada catatan check-in pada $workDateIso. Ajukan klarifikasi jika izin atau sakit.",
          serverNowEpochMs = serverNowEpochMs,
        )
      }
      return Result.success(current)
    }

    // 4. Evaluate Late Arrival & Early Departure against actual schedule (skip violation checks for FLEXIBLE)
    if (shift != null && shift.shiftType != ShiftType.FLEXIBLE && activeRecord.checkInAtEpochMs != null) {
      val schedStartMs = shiftEngine.dateTimeToEpochMs(workDateIso, shift.startMinuteOfDay, tzId)
      val endDate = if (shift.isOvernight) shiftEngine.shiftIsoDate(workDateIso, 1) else workDateIso
      val schedEndMs = shiftEngine.dateTimeToEpochMs(endDate, shift.endMinuteOfDay, tzId)

      val rawLateMinutes = ((activeRecord.checkInAtEpochMs - schedStartMs) / 60_000L).toInt().coerceAtLeast(0)
      val allowedLateThreshold = shift.checkInToleranceMinutes + shift.gracePeriodMinutes

      if (rawLateMinutes > allowedLateThreshold) {
        val dedupKey = "${actor.tenantId}::$targetEmployeeId::${ExceptionDomain.LATE_ARRIVAL.name}::$workDateIso"
        if (current.exceptions.values.none { dedupKeyOf(it) == dedupKey }) {
          val category = when {
            rawLateMinutes <= 15 -> LateCategory.MINOR
            rawLateMinutes <= 60 -> LateCategory.MODERATE
            else -> LateCategory.SEVERE
          }
          val rec = AttendanceExceptionRecord(
            id = "exc-${UUID.randomUUID()}",
            tenantId = actor.tenantId,
            employeeId = targetEmployeeId,
            employeeName = targetEmployeeName,
            employeeNumber = targetEmployeeNumber,
            branchId = targetBranchId,
            branchName = targetBranchName,
            departmentId = targetDepartmentId,
            departmentName = targetDepartmentName,
            attendanceRecordId = activeRecord.recordId,
            domain = ExceptionDomain.LATE_ARRIVAL,
            workDateIso = workDateIso,
            timezoneId = tzId,
            status = ExceptionWorkflowStatus.DETECTED,
            violationMinutes = rawLateMinutes,
            isViolation = true,
            shiftId = shift.id,
            shiftLabel = "${shift.name} (${shift.displayRange})",
            isOvernight = shift.isOvernight,
            lateCategory = category,
            scheduledTimeLabel = formatHHmm(schedStartMs, tzId),
            actualTimeLabel = formatHHmm(activeRecord.checkInAtEpochMs, tzId),
            idempotencyKey = "$idempotencySeed:late:$dedupKey",
            createdAtEpochMs = serverNowEpochMs,
            updatedAtEpochMs = serverNowEpochMs,
          )
          current = appendRecordWithAudit(
            state = current,
            record = rec,
            actorUserId = actor.authUserId,
            action = "LATE_ARRIVAL_DETECTED",
            notifyTitle = "Keterlambatan Terdeteksi",
            notifyBody = "Terlambat $rawLateMinutes menit pada $workDateIso (${category.label}).",
            serverNowEpochMs = serverNowEpochMs,
          )
        }
      }

      // Incomplete attendance (missing check-out) NEVER auto-generates Early Departure or Absence
      if (activeRecord.checkOutAtEpochMs != null) {
        val rawEarlyMinutes = ((schedEndMs - activeRecord.checkOutAtEpochMs) / 60_000L).toInt().coerceAtLeast(0)
        if (rawEarlyMinutes > shift.checkOutToleranceMinutes) {
          val dedupKey = "${actor.tenantId}::$targetEmployeeId::${ExceptionDomain.EARLY_DEPARTURE.name}::$workDateIso"
          if (current.exceptions.values.none { dedupKeyOf(it) == dedupKey }) {
            val status = if (preApprovedEarlyPermit) ExceptionWorkflowStatus.APPROVED else ExceptionWorkflowStatus.DETECTED
            val rec = AttendanceExceptionRecord(
              id = "exc-${UUID.randomUUID()}",
              tenantId = actor.tenantId,
              employeeId = targetEmployeeId,
              employeeName = targetEmployeeName,
              employeeNumber = targetEmployeeNumber,
              branchId = targetBranchId,
              branchName = targetBranchName,
              departmentId = targetDepartmentId,
              departmentName = targetDepartmentName,
              attendanceRecordId = activeRecord.recordId,
              domain = ExceptionDomain.EARLY_DEPARTURE,
              workDateIso = workDateIso,
              timezoneId = tzId,
              status = status,
              violationMinutes = rawEarlyMinutes,
              isViolation = !preApprovedEarlyPermit,
              shiftId = shift.id,
              shiftLabel = "${shift.name} (${shift.displayRange})",
              isOvernight = shift.isOvernight,
              isPreApprovedPermit = preApprovedEarlyPermit,
              allowPostEventReason = allowPostEventEarlyReason,
              scheduledTimeLabel = formatHHmm(schedEndMs, tzId),
              actualTimeLabel = formatHHmm(activeRecord.checkOutAtEpochMs, tzId),
              idempotencyKey = "$idempotencySeed:early:$dedupKey",
              resolvedAtEpochMs = if (preApprovedEarlyPermit) serverNowEpochMs else null,
              createdAtEpochMs = serverNowEpochMs,
              updatedAtEpochMs = serverNowEpochMs,
            )
            current = appendRecordWithAudit(
              state = current,
              record = rec,
              actorUserId = actor.authUserId,
              action = if (preApprovedEarlyPermit) "EARLY_DEPARTURE_PRE_APPROVED" else "EARLY_DEPARTURE_DETECTED",
              notifyTitle = if (preApprovedEarlyPermit) null else "Pulang Lebih Awal Terdeteksi",
              notifyBody = if (preApprovedEarlyPermit) null else "Pulang lebih awal $rawEarlyMinutes menit pada $workDateIso.",
              serverNowEpochMs = serverNowEpochMs,
            )
          }
        }
      }
    }

    return Result.success(current)
  }

  /**
   * Employee submits clarification, pre-approved early departure permit, post-event explanation,
   * or absence request/clarification (Sick, Personal Leave, Emergency Leave, Other).
   */
  fun submitClarification(
    state: ExceptionDirectoryState,
    actor: AttendanceActorContext,
    exceptionId: String? = null,
    requestKind: ClarificationKind,
    absenceCategory: AbsenceCategory = AbsenceCategory.PERSONAL_LEAVE,
    reasonCategory: String = "KENDALA_TRANSPORTASI",
    reasonDetail: String,
    workDateIso: String,
    endDateIso: String = workDateIso,
    shiftLabel: String = "",
    idempotencyKey: String,
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<ExceptionDirectoryState, AttendanceExceptionRecord>> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    val empId = actor.employeeId?.takeIf { it.isNotBlank() }
      ?: return Result.failure(IllegalStateException("Akun non-karyawan tidak dapat mengajukan klarifikasi pribadi."))
    if (idempotencyKey.isBlank()) return Result.failure(IllegalArgumentException("idempotencyKey wajib diisi."))
    if (reasonDetail.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Alasan klarifikasi minimal 5 karakter."))
    }
    if (endDateIso < workDateIso) {
      return Result.failure(IllegalArgumentException("Tanggal akhir tidak boleh sebelum tanggal mulai."))
    }

    val existingClarif = state.clarifications.firstOrNull {
      it.tenantId == actor.tenantId && it.idempotencyKey == idempotencyKey
    }
    if (existingClarif != null) {
      val existingRec = state.exceptions[existingClarif.exceptionRecordId]
      if (existingRec != null) return Result.success(state to existingRec)
    }

    val domain = when (requestKind) {
      ClarificationKind.LATE_CLARIFICATION -> ExceptionDomain.LATE_ARRIVAL
      ClarificationKind.EARLY_LEAVE_PERMIT, ClarificationKind.EARLY_POST_EVENT -> ExceptionDomain.EARLY_DEPARTURE
      ClarificationKind.ABSENCE_CLARIFICATION -> ExceptionDomain.ABSENCE
    }

    val targetRecord = if (exceptionId != null) {
      val found = state.exceptions[exceptionId]
        ?: return Result.failure(IllegalArgumentException("Data exception tidak ditemukan."))
      if (found.tenantId != actor.tenantId || found.employeeId != empId) {
        return Result.failure(SecurityException("Tidak diizinkan mengklarifikasi data milik karyawan lain."))
      }
      if (found.domain == ExceptionDomain.EARLY_DEPARTURE &&
        requestKind == ClarificationKind.EARLY_POST_EVENT &&
        !found.allowPostEventReason
      ) {
        return Result.failure(IllegalStateException("Kebijakan perusahaan mewajibkan izin pulang lebih awal sebelum jam pulang."))
      }
      found
    } else {
      val dedupKey = "${actor.tenantId}::$empId::${domain.name}::$workDateIso"
      state.exceptions.values.firstOrNull { dedupKeyOf(it) == dedupKey }
        ?: AttendanceExceptionRecord(
          id = "exc-${UUID.randomUUID()}",
          tenantId = actor.tenantId,
          employeeId = empId,
          employeeName = actor.fullName,
          employeeNumber = actor.employeeNumber,
          branchId = actor.branchId,
          departmentId = actor.departmentId,
          domain = domain,
          workDateIso = workDateIso,
          endDateIso = endDateIso,
          status = ExceptionWorkflowStatus.SUBMITTED,
          violationMinutes = 0,
          isViolation = requestKind != ClarificationKind.EARLY_LEAVE_PERMIT,
          shiftLabel = shiftLabel,
          isPreApprovedPermit = requestKind == ClarificationKind.EARLY_LEAVE_PERMIT,
          absenceCategory = if (domain == ExceptionDomain.ABSENCE) absenceCategory else null,
          reasonCategory = reasonCategory.trim(),
          reasonDetail = reasonDetail.trim(),
          idempotencyKey = idempotencyKey,
          createdAtEpochMs = serverNowEpochMs,
          updatedAtEpochMs = serverNowEpochMs,
        )
    }

    val prevStatus = targetRecord.status
    val updatedRec = targetRecord.copy(
      status = ExceptionWorkflowStatus.SUBMITTED,
      endDateIso = if (endDateIso > targetRecord.endDateIso) endDateIso else targetRecord.endDateIso,
      absenceCategory = if (domain == ExceptionDomain.ABSENCE) absenceCategory else targetRecord.absenceCategory,
      isPreApprovedPermit = targetRecord.isPreApprovedPermit || requestKind == ClarificationKind.EARLY_LEAVE_PERMIT,
      reasonCategory = reasonCategory.trim(),
      reasonDetail = reasonDetail.trim(),
      updatedAtEpochMs = serverNowEpochMs,
    )

    val clarif = ClarificationRequestRecord(
      id = "clr-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      exceptionRecordId = updatedRec.id,
      employeeId = empId,
      requestKind = requestKind,
      reasonCategory = reasonCategory.trim(),
      reasonDetail = reasonDetail.trim(),
      status = "SUBMITTED",
      idempotencyKey = idempotencyKey,
      createdAtEpochMs = serverNowEpochMs,
    )

    val audit = ExceptionAuditEntry(
      id = "aud-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      exceptionRecordId = updatedRec.id,
      employeeId = empId,
      actorUserId = actor.authUserId,
      action = "CLARIFICATION_SUBMITTED",
      previousState = prevStatus.wireName,
      newState = ExceptionWorkflowStatus.SUBMITTED.wireName,
      reason = reasonDetail.trim(),
      recordedAtEpochMs = serverNowEpochMs,
    )

    val notif = ExceptionNotificationEvent(
      id = "ntf-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      recipientEmployeeId = empId,
      recipientRoleHint = "SUPERVISOR_HR",
      title = "Pengajuan ${requestKind.label}",
      body = "${actor.fullName} mengajukan ${requestKind.label} untuk tanggal $workDateIso.",
      exceptionRecordId = updatedRec.id,
      createdAtEpochMs = serverNowEpochMs,
    )

    val nextState = state.copy(
      exceptions = state.exceptions + (updatedRec.id to updatedRec),
      clarifications = listOf(clarif) + state.clarifications,
      auditLogs = listOf(audit) + state.auditLogs,
      notifications = listOf(notif) + state.notifications,
    )
    return Result.success(nextState to updatedRec)
  }

  /**
   * Authorized Supervisor / Manager / HR reviews, approves, rejects, resolves, or attaches HR note.
   */
  fun reviewException(
    state: ExceptionDirectoryState,
    actor: AttendanceActorContext,
    exceptionId: String,
    decision: ApprovalDecision,
    reason: String = "",
    hrNote: String? = null,
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<ExceptionDirectoryState, AttendanceExceptionRecord>> {
    val existing = state.exceptions[exceptionId]
      ?: return Result.failure(IllegalArgumentException("Data exception tidak ditemukan."))
    if (existing.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }

    if (decision == ApprovalDecision.HR_NOTE_ADDED) {
      if (!canEditHrNote(actor, existing)) {
        return Result.failure(SecurityException("Hanya HR atau Admin perusahaan yang dapat menambah catatan HR."))
      }
      if (hrNote.isNullOrBlank()) {
        return Result.failure(IllegalArgumentException("Catatan HR wajib diisi."))
      }
    } else {
      if (!canApproveRecord(actor, existing)) {
        return Result.failure(SecurityException("Anda tidak memiliki izin persetujuan untuk cakupan karyawan ini."))
      }
      if (decision == ApprovalDecision.REJECTED && reason.trim().length < 3) {
        return Result.failure(IllegalArgumentException("Alasan penolakan wajib diisi minimal 3 karakter."))
      }
    }

    val newStatus = when (decision) {
      ApprovalDecision.APPROVED -> ExceptionWorkflowStatus.APPROVED
      ApprovalDecision.REJECTED -> ExceptionWorkflowStatus.REJECTED
      ApprovalDecision.RESOLVED -> ExceptionWorkflowStatus.RESOLVED
      ApprovalDecision.CLARIFICATION_REQUESTED ->
        if (existing.domain == ExceptionDomain.EARLY_DEPARTURE) ExceptionWorkflowStatus.PENDING
        else ExceptionWorkflowStatus.PENDING_CLARIFICATION
      ApprovalDecision.HR_NOTE_ADDED -> existing.status
    }

    val updated = existing.copy(
      status = newStatus,
      isViolation = if (decision in setOf(ApprovalDecision.APPROVED, ApprovalDecision.RESOLVED)) false else existing.isViolation,
      lateCategory = if (existing.domain == ExceptionDomain.LATE_ARRIVAL && decision in setOf(ApprovalDecision.APPROVED, ApprovalDecision.RESOLVED)) {
        LateCategory.EXCUSED
      } else {
        existing.lateCategory
      },
      rejectionReason = if (decision == ApprovalDecision.REJECTED) reason.trim() else existing.rejectionReason,
      hrNote = hrNote?.trim()?.takeIf { it.isNotEmpty() } ?: existing.hrNote,
      resolvedByUserId = if (decision in setOf(ApprovalDecision.APPROVED, ApprovalDecision.REJECTED, ApprovalDecision.RESOLVED)) actor.authUserId else existing.resolvedByUserId,
      resolvedAtEpochMs = if (decision in setOf(ApprovalDecision.APPROVED, ApprovalDecision.REJECTED, ApprovalDecision.RESOLVED)) serverNowEpochMs else existing.resolvedAtEpochMs,
      updatedAtEpochMs = serverNowEpochMs,
    )

    val approval = ExceptionApprovalEntry(
      id = "apr-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      exceptionRecordId = existing.id,
      employeeId = existing.employeeId,
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      decision = decision,
      previousStatus = existing.status,
      newStatus = newStatus,
      reason = reason.trim().ifBlank { hrNote.orEmpty().trim() },
      decidedAtEpochMs = serverNowEpochMs,
    )

    val audit = ExceptionAuditEntry(
      id = "aud-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      exceptionRecordId = existing.id,
      employeeId = existing.employeeId,
      actorUserId = actor.authUserId,
      action = "EXCEPTION_${decision.wireName}",
      previousState = existing.status.wireName,
      newState = newStatus.wireName,
      reason = approval.reason,
      recordedAtEpochMs = serverNowEpochMs,
    )

    val notif = ExceptionNotificationEvent(
      id = "ntf-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      recipientEmployeeId = existing.employeeId,
      recipientRoleHint = "EMPLOYEE",
      title = "Status ${existing.domain.label}: ${newStatus.label}",
      body = "Pengajuan tanggal ${existing.workDateIso} telah ${decision.label.lowercase(Locale.US)}. ${approval.reason}".trim(),
      exceptionRecordId = existing.id,
      createdAtEpochMs = serverNowEpochMs,
    )

    val updatedClarifs = state.clarifications.map { c ->
      if (c.exceptionRecordId == existing.id && c.status == "SUBMITTED" && decision in setOf(ApprovalDecision.APPROVED, ApprovalDecision.REJECTED)) {
        c.copy(status = decision.wireName, reviewerUserId = actor.authUserId, reviewerNote = reason.trim())
      } else {
        c
      }
    }

    val nextState = state.copy(
      exceptions = state.exceptions + (updated.id to updated),
      clarifications = updatedClarifs,
      approvals = listOf(approval) + state.approvals,
      auditLogs = listOf(audit) + state.auditLogs,
      notifications = listOf(notif) + state.notifications,
    )
    return Result.success(nextState to updated)
  }

  /**
   * Authorizes private supporting document attachment (max 5 MB, JPG/PNG/WEBP/PDF, strict tenant & ownership check).
   */
  fun attachSupportingDocument(
    state: ExceptionDirectoryState,
    actor: AttendanceActorContext,
    exceptionId: String,
    fileName: String,
    mimeType: String,
    fileSizeBytes: Long,
    sha256Hex: String,
    idempotencyKey: String,
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<ExceptionDirectoryState, ExceptionDocumentRecord>> {
    val existing = state.exceptions[exceptionId]
      ?: return Result.failure(IllegalArgumentException("Data exception tidak ditemukan."))
    if (!actor.isSessionValid || actor.tenantId != existing.tenantId) {
      return Result.failure(SecurityException("Akses lampiran lintas-tenant ditolak."))
    }
    val isOwner = actor.employeeId != null && actor.employeeId == existing.employeeId
    if (!isOwner && !canApproveRecord(actor, existing)) {
      return Result.failure(SecurityException("Tidak memiliki izin mengunggah lampiran untuk exception ini."))
    }
    if (mimeType !in allowedDocMimes) {
      return Result.failure(IllegalArgumentException("Tipe lampiran harus JPG, PNG, WebP, atau PDF."))
    }
    if (fileSizeBytes !in 1L..maxDocBytes) {
      return Result.failure(IllegalArgumentException("Ukuran lampiran maksimal 5 MB."))
    }
    if (!Regex("^[0-9a-fA-F]{64}$").matches(sha256Hex)) {
      return Result.failure(IllegalArgumentException("Checksum SHA-256 tidak valid."))
    }
    val dup = state.documents.firstOrNull { it.tenantId == actor.tenantId && it.idempotencyKey == idempotencyKey }
    if (dup != null) return Result.success(state to dup)

    val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "lampiran.pdf" }
    val path = "${actor.tenantId}/${existing.employeeId}/${existing.id}/${UUID.randomUUID()}_$safeName"
    val doc = ExceptionDocumentRecord(
      id = "doc-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      exceptionRecordId = existing.id,
      employeeId = existing.employeeId,
      storageObjectPath = path,
      fileName = safeName,
      mimeType = mimeType,
      fileSizeBytes = fileSizeBytes,
      sha256Hex = sha256Hex.lowercase(Locale.US),
      status = ExceptionDocumentStatus.UPLOADED,
      uploadedByUserId = actor.authUserId,
      idempotencyKey = idempotencyKey,
      createdAtEpochMs = serverNowEpochMs,
    )
    val audit = ExceptionAuditEntry(
      id = "aud-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      exceptionRecordId = existing.id,
      employeeId = existing.employeeId,
      actorUserId = actor.authUserId,
      action = "DOCUMENT_ATTACHED",
      previousState = existing.status.wireName,
      newState = existing.status.wireName,
      reason = safeName,
      recordedAtEpochMs = serverNowEpochMs,
    )
    val nextState = state.copy(
      documents = listOf(doc) + state.documents,
      auditLogs = listOf(audit) + state.auditLogs,
    )
    return Result.success(nextState to doc)
  }

  fun filterExceptions(
    state: ExceptionDirectoryState,
    actor: AttendanceActorContext,
    filter: ExceptionFilter,
  ): List<AttendanceExceptionRecord> =
    state.exceptions.values
      .asSequence()
      .filter { canViewRecord(actor, it) }
      .filter { filter.domain == null || it.domain == filter.domain }
      .filter { filter.status == null || it.status == filter.status }
      .filter { filter.branchId.isNullOrBlank() || it.branchId == filter.branchId }
      .filter { filter.departmentId.isNullOrBlank() || it.departmentId == filter.departmentId }
      .filter { filter.employeeId.isNullOrBlank() || it.employeeId == filter.employeeId }
      .filter { filter.fromDateIso.isNullOrBlank() || it.workDateIso >= filter.fromDateIso }
      .filter { filter.toDateIso.isNullOrBlank() || it.workDateIso <= filter.toDateIso }
      .filter {
        val q = filter.searchQuery.trim()
        q.isEmpty() ||
          it.employeeName.contains(q, ignoreCase = true) ||
          it.reasonDetail.contains(q, ignoreCase = true) ||
          (it.employeeNumber?.contains(q, ignoreCase = true) == true) ||
          it.departmentName.contains(q, ignoreCase = true) ||
          it.branchName.contains(q, ignoreCase = true)
      }
      .sortedWith(compareByDescending<AttendanceExceptionRecord> { it.workDateIso }.thenByDescending { it.updatedAtEpochMs })
      .toList()

  fun computeSummary(records: List<AttendanceExceptionRecord>): ExceptionPeriodSummary {
    val late = records.filter { it.domain == ExceptionDomain.LATE_ARRIVAL && it.isViolation }
    val early = records.filter { it.domain == ExceptionDomain.EARLY_DEPARTURE && it.isViolation }
    val abs = records.filter { it.domain == ExceptionDomain.ABSENCE }
    return ExceptionPeriodSummary(
      totalExceptions = records.size,
      lateCount = late.size,
      earlyDepartureCount = early.size,
      absenceCount = abs.count { it.isViolation },
      pendingReviewCount = records.count {
        it.status in setOf(
          ExceptionWorkflowStatus.DETECTED,
          ExceptionWorkflowStatus.PENDING,
          ExceptionWorkflowStatus.PENDING_CLARIFICATION,
          ExceptionWorkflowStatus.SUBMITTED,
        )
      },
      approvedOrResolvedCount = records.count {
        it.status in setOf(ExceptionWorkflowStatus.APPROVED, ExceptionWorkflowStatus.RESOLVED)
      },
      rejectedCount = records.count { it.status == ExceptionWorkflowStatus.REJECTED },
      totalLateMinutes = late.sumOf { it.violationMinutes },
      totalEarlyDepartureMinutes = early.sumOf { it.violationMinutes },
      sickCount = abs.count { it.absenceCategory == AbsenceCategory.SICK },
      personalLeaveCount = abs.count { it.absenceCategory == AbsenceCategory.PERSONAL_LEAVE },
      emergencyLeaveCount = abs.count { it.absenceCategory == AbsenceCategory.EMERGENCY_LEAVE },
      approvedLeaveCount = abs.count { it.absenceCategory == AbsenceCategory.APPROVED_LEAVE },
      unexcusedAbsenceCount = abs.count { it.absenceCategory == AbsenceCategory.UNEXCUSED_ABSENCE && it.isViolation },
    )
  }

  private fun appendRecordWithAudit(
    state: ExceptionDirectoryState,
    record: AttendanceExceptionRecord,
    actorUserId: String,
    action: String,
    notifyTitle: String?,
    notifyBody: String?,
    serverNowEpochMs: Long,
  ): ExceptionDirectoryState {
    val audit = ExceptionAuditEntry(
      id = "aud-${UUID.randomUUID()}",
      tenantId = record.tenantId,
      exceptionRecordId = record.id,
      employeeId = record.employeeId,
      actorUserId = actorUserId,
      action = action,
      previousState = "NONE",
      newState = record.status.wireName,
      reason = record.reasonDetail,
      recordedAtEpochMs = serverNowEpochMs,
    )
    val notifs =
      if (notifyTitle != null && notifyBody != null) {
        listOf(
          ExceptionNotificationEvent(
            id = "ntf-${UUID.randomUUID()}",
            tenantId = record.tenantId,
            recipientEmployeeId = record.employeeId,
            recipientRoleHint = "EMPLOYEE",
            title = notifyTitle,
            body = notifyBody,
            exceptionRecordId = record.id,
            createdAtEpochMs = serverNowEpochMs,
          )
        ) + state.notifications
      } else {
        state.notifications
      }
    return state.copy(
      exceptions = state.exceptions + (record.id to record),
      auditLogs = listOf(audit) + state.auditLogs,
      notifications = notifs,
    )
  }

  private fun dedupKeyOf(r: AttendanceExceptionRecord): String =
    "${r.tenantId}::${r.employeeId}::${r.domain.name}::${r.workDateIso}"

  private fun resolveIsoDayOfWeek(isoDate: String, timezoneId: String): Int {
    val parts = isoDate.split("-").map { it.toInt() }
    val cal = Calendar.getInstance(TimeZone.getTimeZone(timezoneId)).apply {
      clear()
      set(Calendar.YEAR, parts[0])
      set(Calendar.MONTH, parts[1] - 1)
      set(Calendar.DAY_OF_MONTH, parts[2])
    }
    return when (cal.get(Calendar.DAY_OF_WEEK)) {
      Calendar.MONDAY -> 1
      Calendar.TUESDAY -> 2
      Calendar.WEDNESDAY -> 3
      Calendar.THURSDAY -> 4
      Calendar.FRIDAY -> 5
      Calendar.SATURDAY -> 6
      else -> 7
    }
  }

  private fun formatHHmm(epochMs: Long, timezoneId: String): String {
    val cal = Calendar.getInstance(TimeZone.getTimeZone(timezoneId)).apply { timeInMillis = epochMs }
    return String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
  }
}
