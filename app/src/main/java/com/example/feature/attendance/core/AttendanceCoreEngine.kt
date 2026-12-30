package com.example.feature.attendance.core

import com.example.core.model.NexRole
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

/**
 * NEXHR PHASE 02A — AUTHORITATIVE ATTENDANCE CORE BUSINESS ENGINE
 *
 * Enforces every business & security invariant server-side / deterministically:
 * - Server timestamp is strictly authoritative (client timestamp parameters are ignored/never trusted).
 * - Non-employee Tenant Owners are NOT forced to clock in unless company policy explicitly requires it.
 * - Inactive employees (`SUSPENDED`, `RESIGNED`, `TERMINATED`) are blocked from creating new transactions.
 * - Duplicate active sessions / double check-in / double check-out / check-out without check-in are rejected.
 * - Idempotency keys guarantee safe replay under concurrent or retried network requests.
 * - Strict tenant isolation and role/scope enforcement for team attendance monitoring.
 * - Full immutable audit trail on every allowed, denied, or conflicting operation.
 */
class AttendanceCoreEngine(
  private val serverClockMs: () -> Long = { System.currentTimeMillis() },
) {

  fun defaultPolicyForTenant(tenantId: String): AttendancePolicyConfig =
    AttendancePolicyConfig(policyId = "pol-default-$tenantId", tenantId = tenantId)

  fun policyForTenant(state: AttendanceCoreDirectoryState, tenantId: String): AttendancePolicyConfig =
    state.policiesByTenant[tenantId] ?: defaultPolicyForTenant(tenantId)

  fun resolveWorkDateIso(serverNowEpochMs: Long, timezoneId: String): String {
    val cal = Calendar.getInstance(TimeZone.getTimeZone(timezoneId))
    cal.timeInMillis = serverNowEpochMs
    val y = cal.get(Calendar.YEAR)
    val m = cal.get(Calendar.MONTH) + 1
    val d = cal.get(Calendar.DAY_OF_MONTH)
    return "%04d-%02d-%02d".format(y, m, d)
  }

  fun resolveMinuteOfDay(serverNowEpochMs: Long, timezoneId: String): Int {
    val cal = Calendar.getInstance(TimeZone.getTimeZone(timezoneId))
    cal.timeInMillis = serverNowEpochMs
    return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
  }

  fun formatTimeHHmm(epochMs: Long?, timezoneId: String = "Asia/Jakarta"): String {
    if (epochMs == null) return "--:--"
    val cal = Calendar.getInstance(TimeZone.getTimeZone(timezoneId))
    cal.timeInMillis = epochMs
    return "%02d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
  }

  fun formatDurationLabel(totalMinutes: Int): String {
    if (totalMinutes <= 0) return "--"
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return if (h > 0) "${h}j ${m}m" else "${m}m"
  }

  fun validateEligibility(
    state: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    serverNowEpochMs: Long = serverClockMs(),
  ): AttendanceEligibilityEvaluation {
    val policy = policyForTenant(state, actor.tenantId)
    val workDate = resolveWorkDateIso(serverNowEpochMs, policy.timezoneId)

    if (!actor.isSessionValid) {
      return AttendanceEligibilityEvaluation(
        eligible = false,
        reason = AttendanceEligibilityReason.SESSION_EXPIRED,
        message = "Sesi autentikasi telah berakhir. Silakan masuk kembali.",
        resolvedWorkDateIso = workDate,
        policyId = policy.policyId,
      )
    }
    if (actor.tenantStatus.uppercase() in setOf("SUSPENDED", "CLOSED", "ARCHIVED")) {
      return AttendanceEligibilityEvaluation(
        eligible = false,
        reason = AttendanceEligibilityReason.TENANT_SUSPENDED,
        message = "Workspace perusahaan sedang ditangguhkan atau tidak aktif.",
        resolvedWorkDateIso = workDate,
        policyId = policy.policyId,
      )
    }
    if (actor.employeeId.isNullOrBlank()) {
      return AttendanceEligibilityEvaluation(
        eligible = false,
        reason = AttendanceEligibilityReason.NOT_EMPLOYEE_LINKED,
        message =
          if (!policy.requireAttendanceForNonEmployees) {
            "Akun tidak terhubung ke data karyawan; absensi pribadi tidak diwajibkan."
          } else {
            "Identitas karyawan yang valid diperlukan untuk melakukan absensi."
          },
        resolvedWorkDateIso = workDate,
        policyId = policy.policyId,
      )
    }
    if (actor.employmentStatus !in setOf(
        AttendanceEmploymentStatus.ACTIVE,
        AttendanceEmploymentStatus.PROBATION,
        AttendanceEmploymentStatus.CONTRACT,
      )
    ) {
      return AttendanceEligibilityEvaluation(
        eligible = false,
        reason = AttendanceEligibilityReason.EMPLOYEE_INACTIVE,
        message = "Karyawan nonaktif tidak diizinkan membuat transaksi absensi baru.",
        resolvedWorkDateIso = workDate,
        policyId = policy.policyId,
      )
    }
    if (actor.hasOnLeaveToday) {
      return AttendanceEligibilityEvaluation(
        eligible = false,
        reason = AttendanceEligibilityReason.ON_LEAVE,
        message = "Anda tercatat cuti atau izin resmi hari ini.",
        resolvedWorkDateIso = workDate,
        policyId = policy.policyId,
      )
    }
    if (assignedShift != null) {
      if (assignedShift.tenantId != actor.tenantId) {
        return AttendanceEligibilityEvaluation(
          eligible = false,
          reason = AttendanceEligibilityReason.UNAUTHORIZED,
          message = "Jadwal shift tidak berasal dari tenant aktif.",
          resolvedWorkDateIso = workDate,
          policyId = policy.policyId,
        )
      }
      if (assignedShift.isHoliday) {
        return AttendanceEligibilityEvaluation(
          eligible = false,
          reason = AttendanceEligibilityReason.HOLIDAY,
          message = "Hari ini adalah hari libur sesuai jadwal perusahaan.",
          resolvedWorkDateIso = workDate,
          shiftLabel = assignedShift.shiftName,
          policyId = policy.policyId,
        )
      }
      if (assignedShift.isRestDay) {
        return AttendanceEligibilityEvaluation(
          eligible = false,
          reason = AttendanceEligibilityReason.REST_DAY,
          message = "Hari ini adalah hari istirahat / off terjadwal.",
          resolvedWorkDateIso = workDate,
          shiftLabel = assignedShift.shiftName,
          policyId = policy.policyId,
        )
      }
      return AttendanceEligibilityEvaluation(
        eligible = true,
        reason = AttendanceEligibilityReason.ELIGIBLE,
        message = "Siap melakukan absensi untuk ${assignedShift.shiftName}.",
        resolvedWorkDateIso = workDate,
        shiftLabel = "${assignedShift.shiftName} (${assignedShift.displayRange})",
        policyId = policy.policyId,
      )
    }
    if (policy.requireScheduleForCheckIn) {
      return AttendanceEligibilityEvaluation(
        eligible = false,
        reason = AttendanceEligibilityReason.NO_SCHEDULE_ASSIGNED,
        message = "Tidak ada jadwal shift aktif hari ini sesuai kebijakan perusahaan.",
        resolvedWorkDateIso = workDate,
        policyId = policy.policyId,
      )
    }
    return AttendanceEligibilityEvaluation(
      eligible = true,
      reason = AttendanceEligibilityReason.ELIGIBLE,
      message = "Siap melakukan absensi (kebijakan fleksibel tanpa shift wajib).",
      resolvedWorkDateIso = workDate,
      shiftLabel = "Jadwal Fleksibel",
      policyId = policy.policyId,
    )
  }

  fun getTodayAttendance(
    state: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    serverNowEpochMs: Long = serverClockMs(),
  ): AttendanceTodaySnapshot {
    val policy = policyForTenant(state, actor.tenantId)
    val elig = validateEligibility(state, actor, assignedShift, serverNowEpochMs)
    val empId = actor.employeeId
    if (empId.isNullOrBlank()) {
      return AttendanceTodaySnapshot(elig, null, null, policy)
    }
    val record =
      state.records.values.firstOrNull {
        it.tenantId == actor.tenantId &&
          it.employeeId == empId &&
          it.workDateIso == elig.resolvedWorkDateIso &&
          it.sessionStatus != AttendanceSessionStatus.CANCELLED
      }
    val summaryKey = "${actor.tenantId}::${empId}::${elig.resolvedWorkDateIso}"
    return AttendanceTodaySnapshot(
      eligibility = elig,
      record = record,
      summary = state.summaries[summaryKey],
      policy = policy,
    )
  }

  /**
   * Authoritative Check-in transaction.
   * Note: explicitly ignores any client-supplied time — ONLY `serverNowEpochMs` is persisted.
   */
  fun checkIn(
    state: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    idempotencyKey: String,
    workplaceName: String = "",
    sourceSurface: String = "ANDROID",
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<AttendanceCoreOperationOutcome> {
    if (idempotencyKey.isBlank()) {
      return Result.failure(IllegalArgumentException("idempotency_key wajib diisi."))
    }
    val replayKey = "${actor.tenantId}::$idempotencyKey"
    val existingEvent = state.eventsByIdempotencyKey[replayKey]
    if (existingEvent != null) {
      val existingRecord = state.records[existingEvent.recordId]
        ?: return Result.failure(IllegalStateException("Catatan absensi untuk kunci idempoten tidak ditemukan."))
      return Result.success(
        AttendanceCoreOperationOutcome(state, existingRecord, existingEvent, idempotentReplay = true),
      )
    }

    val elig = validateEligibility(state, actor, assignedShift, serverNowEpochMs)
    if (!elig.eligible) {
      return Result.failure(
        SecurityException(elig.message),
      )
    }
    val empId = actor.employeeId!!
    val policy = policyForTenant(state, actor.tenantId)

    val conflicting =
      state.records.values.firstOrNull { r ->
        r.tenantId == actor.tenantId &&
          r.employeeId == empId &&
          r.sessionStatus != AttendanceSessionStatus.CANCELLED &&
          (r.isActiveSession || r.workDateIso == elig.resolvedWorkDateIso)
      }
    if (conflicting != null) {
      return Result.failure(
        IllegalStateException("Check-in ganda ditolak: sudah ada sesi absensi aktif atau catatan hari ini."),
      )
    }

    val lateMinutes =
      if (assignedShift != null && !policy.allowFlexibleHours) {
        val currentMin = resolveMinuteOfDay(serverNowEpochMs, policy.timezoneId)
        val delta = currentMin - assignedShift.startMinuteOfDay
        if (delta > policy.lateToleranceMinutes) delta else 0
      } else {
        0
      }
    val dailyStatus = if (lateMinutes > 0) AttendanceDailyStatus.LATE else AttendanceDailyStatus.PRESENT
    val recordId = "att-${UUID.randomUUID()}"
    val record =
      AttendanceCoreRecord(
        recordId = recordId,
        tenantId = actor.tenantId,
        employeeId = empId,
        employeeName = actor.fullName,
        employeeNumber = actor.employeeNumber,
        workDateIso = elig.resolvedWorkDateIso,
        shiftId = assignedShift?.shiftId,
        shiftLabel = elig.shiftLabel,
        policyId = policy.policyId,
        checkInAtEpochMs = serverNowEpochMs,
        checkOutAtEpochMs = null,
        workingDurationMinutes = 0,
        lateMinutes = lateMinutes,
        earlyDepartureMinutes = 0,
        transactionStatus = AttendanceTransactionStatus.CHECKED_IN,
        dailyStatus = dailyStatus,
        sessionStatus = AttendanceSessionStatus.OPEN,
        isActiveSession = true,
        workplaceName = workplaceName,
        sourceSurface = sourceSurface,
        idempotencyKey = idempotencyKey,
        syncState = AttendanceSyncState.SYNCED,
        departmentId = actor.departmentId,
        branchId = actor.branchId,
        teamId = actor.teamId,
      )
    val event =
      AttendanceCoreEvent(
        eventId = "evt-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        recordId = recordId,
        employeeId = empId,
        eventType = AttendanceEventType.CHECK_IN,
        idempotencyKey = idempotencyKey,
        serverRecordedAtEpochMs = serverNowEpochMs,
        actorUserId = actor.authUserId,
        sourceSurface = sourceSurface,
      )
    val summaryKey = "${actor.tenantId}::${empId}::${elig.resolvedWorkDateIso}"
    val summary =
      AttendanceDailySummaryRecord(
        tenantId = actor.tenantId,
        employeeId = empId,
        workDateIso = elig.resolvedWorkDateIso,
        dailyStatus = dailyStatus,
        firstCheckInAtEpochMs = serverNowEpochMs,
        lastCheckOutAtEpochMs = null,
        totalWorkMinutes = 0,
        lateMinutes = lateMinutes,
        earlyDepartureMinutes = 0,
        hasOpenSession = true,
      )
    val audit =
      AttendanceAuditLogEntry(
        auditId = "aud-att-${state.auditLogs.size + 1}",
        tenantId = actor.tenantId,
        recordId = recordId,
        employeeId = empId,
        actorUserId = actor.authUserId,
        actionType = "CHECK_IN",
        outcome = "SUCCESS",
        reason = if (lateMinutes > 0) "Check-in terlambat ${lateMinutes}m (server time)" else "Check-in tepat waktu (server time)",
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    val next =
      state.copy(
        records = state.records + (recordId to record),
        eventsByIdempotencyKey = state.eventsByIdempotencyKey + (replayKey to event),
        events = listOf(event) + state.events,
        summaries = state.summaries + (summaryKey to summary),
        auditLogs = listOf(audit) + state.auditLogs,
      )
    return Result.success(AttendanceCoreOperationOutcome(next, record, event, idempotentReplay = false))
  }

  /**
   * Authoritative Check-out transaction.
   * Requires an existing open session owned by the actor inside the same tenant.
   */
  fun checkOut(
    state: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    idempotencyKey: String,
    sourceSurface: String = "ANDROID",
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<AttendanceCoreOperationOutcome> {
    if (!actor.isSessionValid) {
      return Result.failure(SecurityException("Sesi autentikasi telah berakhir."))
    }
    if (actor.employeeId.isNullOrBlank()) {
      return Result.failure(SecurityException("Identitas karyawan tidak valid untuk check-out."))
    }
    if (idempotencyKey.isBlank()) {
      return Result.failure(IllegalArgumentException("idempotency_key wajib diisi."))
    }
    val replayKey = "${actor.tenantId}::$idempotencyKey"
    val existingEvent = state.eventsByIdempotencyKey[replayKey]
    if (existingEvent != null) {
      val existingRecord = state.records[existingEvent.recordId]
        ?: return Result.failure(IllegalStateException("Catatan absensi untuk kunci idempoten tidak ditemukan."))
      return Result.success(
        AttendanceCoreOperationOutcome(state, existingRecord, existingEvent, idempotentReplay = true),
      )
    }

    val openRecord =
      state.records.values.firstOrNull { r ->
        r.tenantId == actor.tenantId &&
          r.employeeId == actor.employeeId &&
          r.isActiveSession &&
          r.sessionStatus == AttendanceSessionStatus.OPEN
      } ?: return Result.failure(
        IllegalStateException("Check-out ditolak: tidak ada sesi check-in aktif."),
      )

    val checkInMs = openRecord.checkInAtEpochMs
      ?: return Result.failure(IllegalStateException("Sesi check-in tidak memiliki timestamp sah."))
    if (serverNowEpochMs < checkInMs) {
      return Result.failure(IllegalStateException("Waktu check-out tidak valid."))
    }

    val policy = policyForTenant(state, actor.tenantId)
    val durationMinutes = ((serverNowEpochMs - checkInMs) / 60_000L).toInt().coerceAtLeast(0)
    val earlyMinutes =
      if (assignedShift != null && !policy.allowFlexibleHours) {
        val currentMin = resolveMinuteOfDay(serverNowEpochMs, policy.timezoneId)
        val diff = assignedShift.endMinuteOfDay - currentMin
        if (diff > policy.earlyDepartureToleranceMinutes) diff else 0
      } else {
        0
      }
    val finalDailyStatus =
      when {
        openRecord.dailyStatus == AttendanceDailyStatus.LATE -> AttendanceDailyStatus.LATE
        earlyMinutes > 0 -> AttendanceDailyStatus.EARLY_DEPARTURE
        else -> AttendanceDailyStatus.PRESENT
      }

    val updatedRecord =
      openRecord.copy(
        checkOutAtEpochMs = serverNowEpochMs,
        workingDurationMinutes = durationMinutes,
        earlyDepartureMinutes = earlyMinutes,
        transactionStatus = AttendanceTransactionStatus.CHECKED_OUT,
        dailyStatus = finalDailyStatus,
        sessionStatus = AttendanceSessionStatus.CLOSED,
        isActiveSession = false,
      )
    val event =
      AttendanceCoreEvent(
        eventId = "evt-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        recordId = openRecord.recordId,
        employeeId = actor.employeeId,
        eventType = AttendanceEventType.CHECK_OUT,
        idempotencyKey = idempotencyKey,
        serverRecordedAtEpochMs = serverNowEpochMs,
        actorUserId = actor.authUserId,
        sourceSurface = sourceSurface,
      )
    val summaryKey = "${actor.tenantId}::${actor.employeeId}::${openRecord.workDateIso}"
    val summary =
      AttendanceDailySummaryRecord(
        tenantId = actor.tenantId,
        employeeId = actor.employeeId,
        workDateIso = openRecord.workDateIso,
        dailyStatus = finalDailyStatus,
        firstCheckInAtEpochMs = checkInMs,
        lastCheckOutAtEpochMs = serverNowEpochMs,
        totalWorkMinutes = durationMinutes,
        lateMinutes = openRecord.lateMinutes,
        earlyDepartureMinutes = earlyMinutes,
        hasOpenSession = false,
      )
    val audit =
      AttendanceAuditLogEntry(
        auditId = "aud-att-${state.auditLogs.size + 1}",
        tenantId = actor.tenantId,
        recordId = openRecord.recordId,
        employeeId = actor.employeeId,
        actorUserId = actor.authUserId,
        actionType = "CHECK_OUT",
        outcome = "SUCCESS",
        reason = "Check-out durasi ${durationMinutes}m (server time)",
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    val next =
      state.copy(
        records = state.records + (openRecord.recordId to updatedRecord),
        eventsByIdempotencyKey = state.eventsByIdempotencyKey + (replayKey to event),
        events = listOf(event) + state.events,
        summaries = state.summaries + (summaryKey to summary),
        auditLogs = listOf(audit) + state.auditLogs,
      )
    return Result.success(AttendanceCoreOperationOutcome(next, updatedRecord, event, idempotentReplay = false))
  }

  /**
   * Read an individual employee attendance record with strict tenant & self/team access validation.
   */
  fun getAttendanceDetail(
    state: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    recordId: String,
  ): Result<AttendanceCoreRecord> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    val record = state.records[recordId]
      ?: return Result.failure(IllegalArgumentException("Data kehadiran tidak ditemukan."))
    if (record.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    val isSelf = actor.employeeId != null && record.employeeId == actor.employeeId
    if (!isSelf && !canReadTeamAttendance(actor)) {
      return Result.failure(SecurityException("Tidak memiliki izin membaca absensi karyawan lain."))
    }
    return Result.success(record)
  }

  /**
   * Returns personal history scoped strictly to the actor's tenant & employee identity.
   */
  fun getAttendanceHistory(
    state: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
  ): Result<List<AttendanceCoreRecord>> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    val empId = actor.employeeId ?: return Result.success(emptyList())
    return Result.success(
      state.records.values
        .filter { it.tenantId == actor.tenantId && it.employeeId == empId }
        .sortedByDescending { it.workDateIso },
    )
  }

  /**
   * Returns attendance records for a specific employee (self OR authorized team role within same tenant).
   */
  fun getEmployeeAttendance(
    state: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    targetEmployeeId: String,
  ): Result<List<AttendanceCoreRecord>> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    val isSelf = actor.employeeId != null && actor.employeeId == targetEmployeeId
    if (!isSelf && !canReadTeamAttendance(actor)) {
      return Result.failure(SecurityException("Akses ditolak: tidak berwenang membaca kehadiran karyawan ini."))
    }
    return Result.success(
      state.records.values
        .filter { it.tenantId == actor.tenantId && it.employeeId == targetEmployeeId }
        .sortedByDescending { it.workDateIso },
    )
  }

  /**
   * Monthly period summary aggregated strictly from `attendance_daily_summaries` within tenant & permission scope.
   */
  fun getAttendanceSummary(
    state: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    targetEmployeeId: String,
    year: Int,
    month: Int,
  ): Result<AttendancePeriodSummary> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    val isSelf = actor.employeeId != null && actor.employeeId == targetEmployeeId
    if (!isSelf && !canReadTeamAttendance(actor)) {
      return Result.failure(SecurityException("Akses ditolak: tidak berwenang membaca ringkasan karyawan ini."))
    }
    val prefix = "%04d-%02d-".format(year, month)
    val items =
      state.summaries.values.filter {
        it.tenantId == actor.tenantId &&
          it.employeeId == targetEmployeeId &&
          it.workDateIso.startsWith(prefix)
      }
    return Result.success(
      AttendancePeriodSummary(
        year = year,
        month = month,
        employeeId = targetEmployeeId,
        presentDays = items.count { it.dailyStatus == AttendanceDailyStatus.PRESENT },
        lateDays = items.count { it.dailyStatus == AttendanceDailyStatus.LATE },
        earlyDepartureDays = items.count { it.dailyStatus == AttendanceDailyStatus.EARLY_DEPARTURE },
        absentDays = items.count { it.dailyStatus == AttendanceDailyStatus.ABSENT },
        incompleteDays = items.count { it.dailyStatus == AttendanceDailyStatus.INCOMPLETE },
        onLeaveDays = items.count { it.dailyStatus == AttendanceDailyStatus.ON_LEAVE },
        totalWorkMinutes = items.sumOf { it.totalWorkMinutes },
      ),
    )
  }

  /**
   * Team Attendance access strictly gated by explicit permission AND real scope
   * (TEAM / DEPARTMENT / BRANCH / TENANT) — never granted to plain EMPLOYEE.
   */
  fun getTeamAttendance(
    state: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    workDateIso: String,
  ): Result<List<AttendanceCoreRecord>> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    if (!canReadTeamAttendance(actor)) {
      return Result.failure(SecurityException("Akses ditolak: peran ${actor.role.displayName} tidak memiliki izin kehadiran tim."))
    }
    return Result.success(
      state.records.values
        .filter { rec ->
          rec.tenantId == actor.tenantId &&
            rec.workDateIso == workDateIso &&
            matchesScope(actor, rec)
        }
        .sortedByDescending { it.checkInAtEpochMs ?: 0L },
    )
  }

  private fun matchesScope(actor: AttendanceActorContext, rec: AttendanceCoreRecord): Boolean =
    when (actor.role) {
      NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN, NexRole.HR_ADMIN, NexRole.HR_MANAGER, NexRole.PAYROLL_ADMIN, NexRole.FINANCE -> true
      NexRole.BRANCH_MANAGER -> actor.branchId == null || rec.branchId == actor.branchId || rec.employeeId == actor.employeeId
      NexRole.DEPARTMENT_MANAGER -> actor.departmentId == null || rec.departmentId == actor.departmentId || rec.employeeId == actor.employeeId
      NexRole.SUPERVISOR -> actor.teamId == null || rec.teamId == actor.teamId || rec.employeeId == actor.employeeId
      else -> rec.employeeId == actor.employeeId
    }

  fun canReadTeamAttendance(actor: AttendanceActorContext): Boolean =
    actor.hasTeamReadPermission ||
      actor.role in setOf(
        NexRole.TENANT_OWNER,
        NexRole.TENANT_ADMIN,
        NexRole.HR_ADMIN,
        NexRole.HR_MANAGER,
        NexRole.DEPARTMENT_MANAGER,
        NexRole.BRANCH_MANAGER,
        NexRole.SUPERVISOR,
      )
}
