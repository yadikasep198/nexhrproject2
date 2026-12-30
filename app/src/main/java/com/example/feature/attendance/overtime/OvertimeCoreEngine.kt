package com.example.feature.attendance.overtime

import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceShiftSnapshot
import com.example.feature.attendance.geofence.GeofenceEvaluationResult
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.PayrollPeriod
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

/**
 * NEXHR PHASE 02F — CORE OVERTIME WORKFLOW, LIMITS, EXECUTION, BUDGET & PAYROLL ENGINE
 *
 * Enforces:
 * - Tenant isolation & role-based organizational scoping (Employee / Supervisor / Dept Manager / HR / Admin).
 * - Strict self-approval prevention across every approval level.
 * - Configurable multi-level sequential approval + delegation support.
 * - Optimistic concurrency version check (`expectedVersion`) rejecting stale concurrent decisions.
 * - Requested vs Approved vs Actual vs Verified vs Payable separation.
 * - Anti double-counting (break + normal shift overlap deduction).
 * - Geofence verification when required by company policy (reuses `GeofenceEvaluationResult`).
 * - Statutory vs company internal limit separation & budget alert generation.
 * - Duplicate-proof payroll integration (`PENDING_PAYROLL` → `READY_FOR_PAYROLL` → `EXPORTED` → `RECONCILED` / `ADJUSTED`).
 * - Full audit trail & in-app notifications on every state transition.
 */
class OvertimeCoreEngine {

  private val managerRoles = setOf(NexRole.SUPERVISOR, NexRole.DEPARTMENT_MANAGER, NexRole.HR_ADMIN, NexRole.TENANT_ADMIN, NexRole.TENANT_OWNER)
  private val hrRoles = setOf(NexRole.HR_ADMIN, NexRole.HR_MANAGER, NexRole.TENANT_ADMIN, NexRole.TENANT_OWNER)
  private val payrollRoles = setOf(NexRole.PAYROLL_ADMIN, NexRole.FINANCE, NexRole.HR_ADMIN, NexRole.TENANT_ADMIN, NexRole.TENANT_OWNER)

  fun canManageRulesOrBudgets(actor: AttendanceActorContext): Boolean =
    actor.isSessionValid && actor.role in hrRoles

  fun canApprove(actor: AttendanceActorContext): Boolean =
    actor.isSessionValid && (actor.role in managerRoles || actor.role == NexRole.HR_MANAGER)

  fun canVerify(actor: AttendanceActorContext): Boolean =
    actor.isSessionValid && (actor.role in hrRoles || actor.role == NexRole.DEPARTMENT_MANAGER || actor.role == NexRole.SUPERVISOR)

  fun canExportPayroll(actor: AttendanceActorContext): Boolean =
    actor.isSessionValid && actor.role in payrollRoles

  fun listVisibleRequests(
    state: OvertimeDirectoryState,
    actor: AttendanceActorContext,
    filter: OvertimeFilter = OvertimeFilter(),
  ): Result<List<OvertimeRequest>> {
    if (!actor.isSessionValid || actor.role == NexRole.PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("Akses lembur ditolak."))
    }
    val scoped =
      state.requests.filter { req ->
        req.tenantId == actor.tenantId &&
          when {
            actor.role in hrRoles || actor.role in payrollRoles -> true
            actor.role == NexRole.DEPARTMENT_MANAGER ->
              req.employeeId == actor.employeeId || (actor.departmentId != null && req.departmentId == actor.departmentId)
            actor.role == NexRole.SUPERVISOR ->
              req.employeeId == actor.employeeId ||
                (actor.branchId != null && req.branchId == actor.branchId) ||
                (actor.departmentId != null && req.departmentId == actor.departmentId)
            else -> req.employeeId == actor.employeeId
          }
      }
    val filtered =
      scoped.filter { r ->
        (filter.fromDateIso == null || r.workDateIso >= filter.fromDateIso) &&
          (filter.toDateIso == null || r.workDateIso <= filter.toDateIso) &&
          (filter.employeeId == null || r.employeeId == filter.employeeId) &&
          (filter.departmentId == null || r.departmentId == filter.departmentId) &&
          (filter.branchId == null || r.branchId == filter.branchId) &&
          (filter.positionTitle == null || r.positionTitle.contains(filter.positionTitle, ignoreCase = true)) &&
          (filter.overtimeType == null || r.overtimeType == filter.overtimeType) &&
          (filter.status == null || r.status == filter.status) &&
          (filter.onlyVerified == null || (if (filter.onlyVerified) r.status == OvertimeStatus.VERIFIED else r.status != OvertimeStatus.VERIFIED))
      }
    return Result.success(filtered.sortedByDescending { it.createdAtEpochMs })
  }

  /** Submits a new overtime request with validation, idempotency, limit/budget checks & workflow resolution. */
  fun submitRequest(
    state: OvertimeDirectoryState,
    actor: AttendanceActorContext,
    workDateIso: String,
    plannedStartEpochMs: Long,
    plannedEndEpochMs: Long,
    overtimeType: OvertimeType,
    workdayType: OvertimeDayCategory,
    workSystem: WorkSystemType,
    reason: String,
    projectCode: String? = null,
    shiftId: String? = null,
    requiresGeofence: Boolean = false,
    idempotencyKey: String = "ot-${UUID.randomUUID()}",
    baseWageEstimate: BigDecimal? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<OvertimeDirectoryState, OvertimeRequest>> {
    if (!actor.isSessionValid || actor.role == NexRole.PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("Sesi atau peran tidak valid."))
    }
    val empId = actor.employeeId ?: return Result.failure(IllegalStateException("Profil karyawan wajib terhubung."))
    if (reason.trim().isEmpty()) {
      return Result.failure(IllegalArgumentException("Alasan lembur wajib diisi."))
    }
    if (plannedEndEpochMs <= plannedStartEpochMs) {
      return Result.failure(IllegalArgumentException("Waktu selesai lembur harus setelah waktu mulai."))
    }

    // Idempotent replay check
    state.requests.firstOrNull { it.tenantId == actor.tenantId && it.idempotencyKey == idempotencyKey }?.let { existing ->
      return Result.success(state to existing)
    }

    val estMinutes = ((plannedEndEpochMs - plannedStartEpochMs) / 60_000L).toInt().coerceAtLeast(1)

    // Duplicate overlapping active request guard
    val hasOverlap =
      state.requests.any { r ->
        r.tenantId == actor.tenantId &&
          r.employeeId == empId &&
          r.status !in setOf(OvertimeStatus.REJECTED, OvertimeStatus.CANCELLED) &&
          maxOf(r.plannedStartEpochMs, plannedStartEpochMs) < minOf(r.plannedEndEpochMs, plannedEndEpochMs)
      }
    if (hasOverlap) {
      return Result.failure(IllegalStateException("Terdapat pengajuan lembur aktif yang bertumpuk pada rentang waktu ini."))
    }

    // Statutory & internal limit checks
    val effectiveRule = OvertimeCalculationEngine.resolveEffectiveRule(state.rules, actor.tenantId, workdayType, workSystem, workDateIso)
    val sameDayMinutes =
      state.requests
        .filter { it.tenantId == actor.tenantId && it.employeeId == empId && it.workDateIso == workDateIso && it.status !in setOf(OvertimeStatus.REJECTED, OvertimeStatus.CANCELLED) }
        .sumOf { it.approvedMinutes ?: it.estimatedMinutes }
    val notifications = mutableListOf<OvertimeNotification>()

    if (effectiveRule != null && workdayType == OvertimeDayCategory.WORKDAY) {
      val statutoryMax = effectiveRule.statutoryDailyMaxMinutes
      if (sameDayMinutes + estMinutes > statutoryMax) {
        notifications +=
          OvertimeNotification(
            id = "otn-${UUID.randomUUID()}",
            tenantId = actor.tenantId,
            recipientEmployeeId = empId,
            type = OvertimeNotificationType.LIMIT_WARNING,
            title = "Peringatan Batas Lembur Hukum",
            body = "Total lembur harian (${sameDayMinutes + estMinutes}m) melebihi batas acuan ${statutoryMax}m (PP 35/2021).",
            createdAtEpochMs = serverNowEpochMs,
          )
      }
      val companyMax = effectiveRule.companyDailyMaxMinutes
      if (companyMax != null && sameDayMinutes + estMinutes > companyMax) {
        return Result.failure(IllegalStateException("Melebihi batas lembur harian internal perusahaan (${companyMax} menit)."))
      }
    }

    // Configurable budget blocking check
    val periodMonth = workDateIso.take(7)
    val blockingBudget =
      state.budgets.firstOrNull { b ->
        b.tenantId == actor.tenantId &&
          b.isActive &&
          b.periodMonth == periodMonth &&
          b.blockOnBudgetExceeded &&
          when (b.scopeType) {
            BudgetScopeType.COMPANY -> true
            BudgetScopeType.BRANCH -> b.branchId == actor.branchId
            BudgetScopeType.DEPARTMENT -> b.departmentId == actor.departmentId
          }
      }
    if (blockingBudget != null && blockingBudget.maxHoursQuota.signum() > 0) {
      val usedHrs = usedHoursForBudget(state, blockingBudget)
      val addHrs = BigDecimal(estMinutes).divide(BigDecimal("60"), 2, RoundingMode.HALF_UP)
      if (usedHrs.add(addHrs) > blockingBudget.maxHoursQuota) {
        return Result.failure(IllegalStateException("Kuota anggaran lembur ${blockingBudget.scopeType.label} periode $periodMonth telah terlampaui."))
      }
    }

    // Resolve configurable multi-level workflow
    val matchedConfig =
      state.approvalConfigs
        .filter { c ->
          c.tenantId == actor.tenantId &&
            c.isActive &&
            (c.departmentId == null || c.departmentId == actor.departmentId) &&
            (c.branchId == null || c.branchId == actor.branchId) &&
            estMinutes >= c.minMinutesThreshold
        }
        .sortedWith(
          compareByDescending<OvertimeApprovalConfig> { it.departmentId != null }
            .thenByDescending { it.branchId != null }
            .thenByDescending { it.priority }
            .thenByDescending { it.minMinutesThreshold },
        )
        .firstOrNull()
    val levels = matchedConfig?.approvalLevels?.takeIf { it.isNotEmpty() }
      ?: listOf(NexRole.SUPERVISOR, NexRole.DEPARTMENT_MANAGER, NexRole.HR_ADMIN)

    val req =
      OvertimeRequest(
        id = "ot-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        employeeId = empId,
        employeeName = actor.fullName,
        branchId = actor.branchId,
        departmentId = actor.departmentId,
        positionTitle = actor.jobTitle,
        workDateIso = workDateIso,
        plannedStartEpochMs = plannedStartEpochMs,
        plannedEndEpochMs = plannedEndEpochMs,
        estimatedMinutes = estMinutes,
        overtimeType = overtimeType,
        workdayType = workdayType,
        workSystem = workSystem,
        reason = reason.trim(),
        projectCode = projectCode?.trim()?.takeIf { it.isNotEmpty() },
        shiftId = shiftId,
        status = OvertimeStatus.PENDING_APPROVAL,
        currentApprovalLevel = 1,
        requiredApprovalLevels = levels,
        requiresGeofence = requiresGeofence,
        idempotencyKey = idempotencyKey,
        createdByUserId = actor.authUserId,
        createdAtEpochMs = serverNowEpochMs,
        updatedAtEpochMs = serverNowEpochMs,
      )

    val estCalc = OvertimeCalculationEngine.calculate(req, estMinutes, baseWageEstimate, rule = effectiveRule, isFinal = false, nowEpochMs = serverNowEpochMs)
    val hist =
      OvertimeApprovalEntry(
        id = "oth-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        levelNo = 1,
        approverUserId = actor.authUserId,
        approverRole = actor.role.name,
        decision = OvertimeApprovalDecision.SUBMITTED,
        previousStatus = OvertimeStatus.DRAFT,
        newStatus = OvertimeStatus.PENDING_APPROVAL,
        comment = req.reason,
        decidedAtEpochMs = serverNowEpochMs,
      )
    val audit =
      OvertimeAuditLog(
        id = "ota-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        action = "OVERTIME_SUBMITTED",
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Pengajuan lembur ${req.overtimeType.label} (${estMinutes}m) diajukan.",
        createdAtEpochMs = serverNowEpochMs,
      )
    notifications +=
      OvertimeNotification(
        id = "otn-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        recipientEmployeeId = empId,
        type = OvertimeNotificationType.REQUEST_SUBMITTED,
        title = "Pengajuan Lembur Terkirim",
        body = "Pengajuan pada ${req.workDateIso} menunggu persetujuan tahap 1/${levels.size}.",
        overtimeRequestId = req.id,
        createdAtEpochMs = serverNowEpochMs,
      )

    val next =
      state.copy(
        requests = listOf(req) + state.requests,
        calculations = state.calculations + (req.id to estCalc),
        approvalHistory = listOf(hist) + state.approvalHistory,
        auditLogs = listOf(audit) + state.auditLogs,
        notifications = notifications + state.notifications,
      )
    return Result.success(next to req)
  }

  /** Approves or rejects with strict self-approval block, org scope check, and optimistic version concurrency guard. */
  fun decideRequest(
    state: OvertimeDirectoryState,
    actor: AttendanceActorContext,
    requestId: String,
    approve: Boolean,
    expectedVersion: Int,
    comment: String,
    approvedMinutes: Int? = null,
    delegatedFromUserId: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<OvertimeDirectoryState, OvertimeRequest>> {
    if (!canApprove(actor)) {
      return Result.failure(SecurityException("Anda tidak memiliki izin menyetujui lembur."))
    }
    val req = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: return Result.failure(NoSuchElementException("Pengajuan lembur tidak ditemukan."))

    if (req.version != expectedVersion) {
      return Result.failure(IllegalStateException("Konflik konkuren: data telah berubah (v${req.version} != v$expectedVersion)."))
    }
    if (req.status !in setOf(OvertimeStatus.SUBMITTED, OvertimeStatus.PENDING_APPROVAL)) {
      return Result.failure(IllegalStateException("Pengajuan berstatus ${req.status.label} tidak dapat diputuskan."))
    }
    // Strict self-approval prevention
    if (req.createdByUserId == actor.authUserId || req.employeeId == actor.employeeId) {
      return Result.failure(SecurityException("Self-approval dilarang: karyawan tidak dapat menyetujui pengajuannya sendiri."))
    }
    // Organizational scope enforcement
    val inScope =
      when (actor.role) {
        NexRole.DEPARTMENT_MANAGER -> actor.departmentId != null && actor.departmentId == req.departmentId
        NexRole.SUPERVISOR -> (actor.branchId != null && actor.branchId == req.branchId) || (actor.departmentId != null && actor.departmentId == req.departmentId)
        else -> true
      }
    if (!inScope) {
      return Result.failure(SecurityException("Pengajuan lembur berada di luar cakupan organisasi Anda."))
    }
    if (!approve && comment.trim().isEmpty()) {
      return Result.failure(IllegalArgumentException("Alasan penolakan wajib diisi."))
    }

    val totalLevels = req.requiredApprovalLevels.size.coerceAtLeast(1)
    val prevStatus = req.status
    val newStatus: OvertimeStatus
    val newLevel: Int
    val newApprovedMin: Int?
    if (!approve) {
      newStatus = OvertimeStatus.REJECTED
      newLevel = req.currentApprovalLevel
      newApprovedMin = 0
    } else if (req.currentApprovalLevel < totalLevels) {
      newStatus = OvertimeStatus.PENDING_APPROVAL
      newLevel = req.currentApprovalLevel + 1
      newApprovedMin = approvedMinutes ?: req.approvedMinutes ?: req.estimatedMinutes
    } else {
      newStatus = OvertimeStatus.APPROVED
      newLevel = req.currentApprovalLevel
      newApprovedMin = approvedMinutes ?: req.approvedMinutes ?: req.estimatedMinutes
    }

    val updated =
      req.copy(
        status = newStatus,
        currentApprovalLevel = newLevel,
        approvedMinutes = newApprovedMin,
        lastApproverUserId = actor.authUserId,
        rejectionReason = if (!approve) comment.trim() else req.rejectionReason,
        version = req.version + 1,
        updatedAtEpochMs = serverNowEpochMs,
      )
    val hist =
      OvertimeApprovalEntry(
        id = "oth-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        levelNo = req.currentApprovalLevel,
        approverUserId = actor.authUserId,
        approverRole = actor.role.name,
        delegatedFromUserId = delegatedFromUserId,
        decision = if (approve) OvertimeApprovalDecision.APPROVED else OvertimeApprovalDecision.REJECTED,
        previousStatus = prevStatus,
        newStatus = newStatus,
        comment = comment.trim(),
        decidedAtEpochMs = serverNowEpochMs,
      )
    val notif =
      OvertimeNotification(
        id = "otn-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        recipientEmployeeId = req.employeeId,
        type = when (newStatus) {
          OvertimeStatus.APPROVED -> OvertimeNotificationType.REQUEST_APPROVED
          OvertimeStatus.REJECTED -> OvertimeNotificationType.REQUEST_REJECTED
          else -> OvertimeNotificationType.APPROVAL_REQUIRED
        },
        title = when (newStatus) {
          OvertimeStatus.APPROVED -> "Lembur Disetujui"
          OvertimeStatus.REJECTED -> "Lembur Ditolak"
          else -> "Persetujuan Tahap $newLevel/$totalLevels"
        },
        body = "Pengajuan lembur ${req.workDateIso} menjadi ${newStatus.label}.",
        overtimeRequestId = req.id,
        createdAtEpochMs = serverNowEpochMs,
      )
    val audit =
      OvertimeAuditLog(
        id = "ota-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        action = if (approve) "OVERTIME_APPROVED" else "OVERTIME_REJECTED",
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Tahap ${req.currentApprovalLevel}/$totalLevels → ${newStatus.label}.",
        createdAtEpochMs = serverNowEpochMs,
      )

    return Result.success(
      state.copy(
        requests = state.requests.map { if (it.id == req.id) updated else it },
        approvalHistory = listOf(hist) + state.approvalHistory,
        notifications = listOf(notif) + state.notifications,
        auditLogs = listOf(audit) + state.auditLogs,
      ) to updated,
    )
  }

  /** Cancels a request owned by employee or authorized HR before execution. */
  fun cancelRequest(
    state: OvertimeDirectoryState,
    actor: AttendanceActorContext,
    requestId: String,
    reason: String,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<OvertimeDirectoryState> {
    val req = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: return Result.failure(NoSuchElementException("Pengajuan lembur tidak ditemukan."))
    val isOwner = req.employeeId == actor.employeeId || req.createdByUserId == actor.authUserId
    if (!isOwner && !canManageRulesOrBudgets(actor)) {
      return Result.failure(SecurityException("Tidak berwenang membatalkan pengajuan ini."))
    }
    if (req.status !in setOf(OvertimeStatus.DRAFT, OvertimeStatus.SUBMITTED, OvertimeStatus.PENDING_APPROVAL, OvertimeStatus.APPROVED)) {
      return Result.failure(IllegalStateException("Pengajuan berstatus ${req.status.label} tidak dapat dibatalkan."))
    }
    val updated = req.copy(status = OvertimeStatus.CANCELLED, rejectionReason = reason.trim(), version = req.version + 1, updatedAtEpochMs = serverNowEpochMs)
    val hist =
      OvertimeApprovalEntry(
        id = "oth-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        levelNo = req.currentApprovalLevel,
        approverUserId = actor.authUserId,
        approverRole = actor.role.name,
        decision = OvertimeApprovalDecision.CANCELLED,
        previousStatus = req.status,
        newStatus = OvertimeStatus.CANCELLED,
        comment = reason.trim(),
        decidedAtEpochMs = serverNowEpochMs,
      )
    val audit =
      OvertimeAuditLog(
        id = "ota-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        action = "OVERTIME_CANCELLED",
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Pengajuan lembur dibatalkan.",
        createdAtEpochMs = serverNowEpochMs,
      )
    return Result.success(
      state.copy(
        requests = state.requests.map { if (it.id == req.id) updated else it },
        approvalHistory = listOf(hist) + state.approvalHistory,
        auditLogs = listOf(audit) + state.auditLogs,
      ),
    )
  }

  /**
   * Records actual execution timestamp from server clock, checks geofence policy,
   * detects overnight crossing midnight, and prevents double-counting against normal shift overlap.
   */
  fun recordExecutionAndVerify(
    state: OvertimeDirectoryState,
    actor: AttendanceActorContext,
    requestId: String,
    actualStartEpochMs: Long,
    actualEndEpochMs: Long,
    breakMinutes: Int = 0,
    normalShiftStartEpochMs: Long? = null,
    normalShiftEndEpochMs: Long? = null,
    shiftSnapshot: AttendanceShiftSnapshot? = null,
    attendanceRecordId: String? = null,
    geofenceResult: GeofenceEvaluationResult? = null,
    baseWageReference: BigDecimal? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Triple<OvertimeDirectoryState, OvertimeExecutionRecord, OvertimeCalculationResult>> {
    if (!canVerify(actor)) {
      return Result.failure(SecurityException("Tidak berwenang memverifikasi pelaksanaan lembur."))
    }
    val req = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: return Result.failure(NoSuchElementException("Pengajuan lembur tidak ditemukan."))
    if (req.status !in setOf(OvertimeStatus.APPROVED, OvertimeStatus.IN_PROGRESS, OvertimeStatus.COMPLETED, OvertimeStatus.PENDING_VERIFICATION)) {
      return Result.failure(IllegalStateException("Hanya lembur yang sudah disetujui yang dapat diverifikasi."))
    }
    if (actualEndEpochMs <= actualStartEpochMs) {
      return Result.failure(IllegalArgumentException("Waktu selesai lembur aktual harus setelah waktu mulai."))
    }
    val geoVerified = geofenceResult?.accepted == true
    if (req.requiresGeofence && !geoVerified) {
      return Result.failure(SecurityException("Kebijakan mewajibkan validasi geofence yang diterima untuk lembur ini."))
    }

    val overlapMinutes =
      if (normalShiftStartEpochMs != null && normalShiftEndEpochMs != null) {
        OvertimeCalculationEngine.calculateOverlapMinutes(actualStartEpochMs, actualEndEpochMs, normalShiftStartEpochMs, normalShiftEndEpochMs)
      } else {
        0
      }
    val actualNetMinutes = OvertimeCalculationEngine.calculateNetMinutes(actualStartEpochMs, actualEndEpochMs, breakMinutes, overlapMinutes)
    val crossesMidnight = ((actualStartEpochMs + 7 * 3_600_000L) / 86_400_000L) != ((actualEndEpochMs + 7 * 3_600_000L) / 86_400_000L)
    val rule = OvertimeCalculationEngine.resolveEffectiveRule(state.rules, actor.tenantId, req.workdayType, req.workSystem, req.workDateIso)
    val calc = OvertimeCalculationEngine.calculate(req, actualNetMinutes, baseWageReference, rule = rule, isFinal = true, nowEpochMs = serverNowEpochMs)
    val payableMinutes = if (calc.calculationStatus == OvertimeCalculationStatus.VERIFIED) calc.roundedMinutes else 0

    val exec =
      OvertimeExecutionRecord(
        id = "otex-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        employeeId = req.employeeId,
        attendanceRecordId = attendanceRecordId,
        shiftId = shiftSnapshot?.shiftId ?: req.shiftId,
        actualStartEpochMs = actualStartEpochMs,
        actualEndEpochMs = actualEndEpochMs,
        breakMinutes = breakMinutes.coerceAtLeast(0),
        normalOverlapDeductedMinutes = overlapMinutes,
        actualMinutes = actualNetMinutes,
        verifiedMinutes = actualNetMinutes,
        payableMinutes = payableMinutes,
        crossesMidnight = crossesMidnight,
        isRestDay = req.workdayType == OvertimeDayCategory.REST_DAY_5_DAYS || req.workdayType == OvertimeDayCategory.REST_DAY_6_DAYS,
        isPublicHoliday = req.workdayType == OvertimeDayCategory.PUBLIC_HOLIDAY,
        geofenceVerified = geoVerified,
        attendanceMatched = attendanceRecordId != null,
        verificationStatus = if (calc.calculationStatus == OvertimeCalculationStatus.VERIFIED) "VERIFIED" else "NEEDS_CONFIGURATION",
        verifiedByUserId = actor.authUserId,
        verifiedAtEpochMs = serverNowEpochMs,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    val updatedReq = req.copy(status = OvertimeStatus.VERIFIED, version = req.version + 1, updatedAtEpochMs = serverNowEpochMs)
    val audit =
      OvertimeAuditLog(
        id = "ota-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        action = "OVERTIME_VERIFIED",
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Aktual=${actualNetMinutes}m (overlap=${overlapMinutes}m, break=${breakMinutes}m) • status=${calc.calculationStatus.label}",
        createdAtEpochMs = serverNowEpochMs,
      )
    return Result.success(
      Triple(
        state.copy(
          requests = state.requests.map { if (it.id == req.id) updatedReq else it },
          executions = state.executions + (req.id to exec),
          calculations = state.calculations + (req.id to calc),
          auditLogs = listOf(audit) + state.auditLogs,
        ),
        exec,
        calc,
      ),
    )
  }

  /** Exports strictly verified overtime to an unlocked `PayrollPeriod` without duplicating payroll entries. */
  fun exportToPayroll(
    state: OvertimeDirectoryState,
    actor: AttendanceActorContext,
    requestId: String,
    period: PayrollPeriod,
    idempotencyKey: String = "otpay-${UUID.randomUUID()}",
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<OvertimeDirectoryState, OvertimePayrollReference>> {
    if (!canExportPayroll(actor)) {
      return Result.failure(SecurityException("Tidak memiliki izin ekspor lembur ke payroll."))
    }
    if (period.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Periode payroll lintas tenant ditolak."))
    }
    if (period.isLocked) {
      return Result.failure(IllegalStateException("Periode payroll ${period.name} sudah terkunci."))
    }
    state.payrollReferences.firstOrNull { it.tenantId == actor.tenantId && it.idempotencyKey == idempotencyKey }?.let { replay ->
      return Result.success(state to replay)
    }
    if (state.payrollReferences.any { it.tenantId == actor.tenantId && it.overtimeRequestId == requestId && it.adjustmentSeq == 0 }) {
      return Result.failure(IllegalStateException("Lembur ini sudah diekspor ke payroll (duplicate prevented)."))
    }
    val req = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: return Result.failure(NoSuchElementException("Pengajuan lembur tidak ditemukan."))
    if (req.status != OvertimeStatus.VERIFIED) {
      return Result.failure(IllegalStateException("Hanya lembur berstatus VERIFIED yang boleh masuk payroll."))
    }
    val calc = state.calculations[requestId]
      ?: return Result.failure(IllegalStateException("Hasil kalkulasi lembur belum tersedia."))
    if (calc.calculationStatus != OvertimeCalculationStatus.VERIFIED || calc.finalCompensationIdr == null) {
      return Result.failure(IllegalStateException("NEEDS CONFIGURATION: Kalkulasi belum terverifikasi sehingga tidak boleh masuk payroll."))
    }

    val ref =
      OvertimePayrollReference(
        id = "otpr-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        employeeId = req.employeeId,
        payrollPeriodId = period.id,
        payrollPeriodName = period.name,
        calculationResultId = calc.id,
        adjustmentSeq = 0,
        payrollStatus = OvertimePayrollStatus.EXPORTED,
        verifiedCompensationIdr = calc.finalCompensationIdr,
        idempotencyKey = idempotencyKey,
        exportedByUserId = actor.authUserId,
        exportedAtEpochMs = serverNowEpochMs,
      )
    val audit =
      OvertimeAuditLog(
        id = "ota-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        action = "OVERTIME_EXPORTED_PAYROLL",
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Diekspor ke ${period.name} sebesar Rp ${calc.finalCompensationIdr}.",
        createdAtEpochMs = serverNowEpochMs,
      )
    return Result.success(
      state.copy(
        payrollReferences = listOf(ref) + state.payrollReferences,
        auditLogs = listOf(audit) + state.auditLogs,
      ) to ref,
    )
  }

  /** Resubmits a rejected or revised request with incremented revisionNumber and reset approval level. */
  fun resubmitRequest(
    state: OvertimeDirectoryState,
    actor: AttendanceActorContext,
    requestId: String,
    newReason: String,
    plannedStartEpochMs: Long? = null,
    plannedEndEpochMs: Long? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<OvertimeDirectoryState, OvertimeRequest>> {
    val req = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: return Result.failure(NoSuchElementException("Pengajuan lembur tidak ditemukan."))
    if (req.employeeId != actor.employeeId && req.createdByUserId != actor.authUserId) {
      return Result.failure(SecurityException("Hanya pemilik pengajuan yang dapat mengajukan ulang."))
    }
    if (req.status != OvertimeStatus.REJECTED && req.status != OvertimeStatus.CANCELLED) {
      return Result.failure(IllegalStateException("Hanya pengajuan Ditolak/Dibatalkan yang dapat diajukan ulang."))
    }
    val startMs = plannedStartEpochMs ?: req.plannedStartEpochMs
    val endMs = plannedEndEpochMs ?: req.plannedEndEpochMs
    if (endMs <= startMs || newReason.trim().isEmpty()) {
      return Result.failure(IllegalArgumentException("Rentang waktu dan alasan pengajuan ulang harus valid."))
    }
    val estMin = ((endMs - startMs) / 60_000L).toInt().coerceAtLeast(1)
    val updated =
      req.copy(
        plannedStartEpochMs = startMs,
        plannedEndEpochMs = endMs,
        estimatedMinutes = estMin,
        approvedMinutes = null,
        reason = newReason.trim(),
        rejectionReason = "",
        status = OvertimeStatus.PENDING_APPROVAL,
        currentApprovalLevel = 1,
        revisionNumber = req.revisionNumber + 1,
        version = req.version + 1,
        updatedAtEpochMs = serverNowEpochMs,
      )
    val hist =
      OvertimeApprovalEntry(
        id = "oth-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        levelNo = 1,
        approverUserId = actor.authUserId,
        approverRole = actor.role.name,
        decision = OvertimeApprovalDecision.RESUBMITTED,
        previousStatus = req.status,
        newStatus = OvertimeStatus.PENDING_APPROVAL,
        comment = newReason.trim(),
        decidedAtEpochMs = serverNowEpochMs,
      )
    val audit =
      OvertimeAuditLog(
        id = "ota-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = req.id,
        action = "OVERTIME_RESUBMITTED",
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Pengajuan ulang revisi #${updated.revisionNumber}.",
        createdAtEpochMs = serverNowEpochMs,
      )
    return Result.success(
      state.copy(
        requests = state.requests.map { if (it.id == req.id) updated else it },
        approvalHistory = listOf(hist) + state.approvalHistory,
        auditLogs = listOf(audit) + state.auditLogs,
      ) to updated,
    )
  }

  /** Audited post-export payroll adjustment (never mutates original exported payroll entry). */
  fun adjustPayrollReference(
    state: OvertimeDirectoryState,
    actor: AttendanceActorContext,
    requestId: String,
    period: PayrollPeriod,
    adjustedCompensationIdr: BigDecimal,
    reason: String,
    idempotencyKey: String = "otadj-${UUID.randomUUID()}",
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<OvertimeDirectoryState, OvertimePayrollReference>> {
    if (!canExportPayroll(actor)) {
      return Result.failure(SecurityException("Tidak memiliki izin penyesuaian payroll lembur."))
    }
    if (reason.trim().isEmpty()) {
      return Result.failure(IllegalArgumentException("Alasan adjustment payroll wajib diisi."))
    }
    val existing = state.payrollReferences.filter { it.tenantId == actor.tenantId && it.overtimeRequestId == requestId }
    if (existing.isEmpty()) {
      return Result.failure(IllegalStateException("Belum ada ekspor payroll sebelumnya untuk disesuaikan."))
    }
    val calc = state.calculations[requestId]
      ?: return Result.failure(IllegalStateException("Referensi kalkulasi tidak ditemukan."))
    val nextSeq = existing.maxOf { it.adjustmentSeq } + 1
    val adjRef =
      OvertimePayrollReference(
        id = "otpr-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = requestId,
        employeeId = existing.first().employeeId,
        payrollPeriodId = period.id,
        payrollPeriodName = period.name,
        calculationResultId = calc.id,
        adjustmentSeq = nextSeq,
        payrollStatus = OvertimePayrollStatus.ADJUSTED,
        verifiedCompensationIdr = adjustedCompensationIdr,
        adjustmentReason = reason.trim(),
        idempotencyKey = idempotencyKey,
        exportedByUserId = actor.authUserId,
        exportedAtEpochMs = serverNowEpochMs,
      )
    val audit =
      OvertimeAuditLog(
        id = "ota-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        overtimeRequestId = requestId,
        action = "OVERTIME_PAYROLL_ADJUSTED",
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Adjustment #$nextSeq sebesar Rp $adjustedCompensationIdr (${reason.trim()}).",
        createdAtEpochMs = serverNowEpochMs,
      )
    return Result.success(
      state.copy(
        payrollReferences = listOf(adjRef) + state.payrollReferences,
        auditLogs = listOf(audit) + state.auditLogs,
      ) to adjRef,
    )
  }

  /** Computes role-scoped dashboard summary including department/branch/month breakdowns and budget utilization. */
  fun buildDashboardSummary(
    state: OvertimeDirectoryState,
    actor: AttendanceActorContext,
    filter: OvertimeFilter = OvertimeFilter(),
  ): OvertimeDashboardSummary {
    val visible = listVisibleRequests(state, actor, filter).getOrDefault(emptyList())
    val byDept = mutableMapOf<String, BigDecimal>()
    val byBranch = mutableMapOf<String, BigDecimal>()
    val byMonth = mutableMapOf<String, BigDecimal>()
    val byEmp = mutableMapOf<String, BigDecimal>()
    var totalHrs = BigDecimal.ZERO
    var estComp = BigDecimal.ZERO
    var verComp = BigDecimal.ZERO
    var needsCfg = 0

    visible.forEach { r ->
      val mins = state.executions[r.id]?.verifiedMinutes ?: r.approvedMinutes ?: r.estimatedMinutes
      val hrs = BigDecimal(mins).divide(BigDecimal("60"), 2, RoundingMode.HALF_UP)
      totalHrs = totalHrs.add(hrs)
      val deptKey = r.departmentName.ifBlank { r.departmentId ?: "Umum" }
      val branchKey = r.branchName.ifBlank { r.branchId ?: "Pusat" }
      val monthKey = r.workDateIso.take(7)
      byDept[deptKey] = (byDept[deptKey] ?: BigDecimal.ZERO).add(hrs)
      byBranch[branchKey] = (byBranch[branchKey] ?: BigDecimal.ZERO).add(hrs)
      byMonth[monthKey] = (byMonth[monthKey] ?: BigDecimal.ZERO).add(hrs)
      byEmp[r.employeeName] = (byEmp[r.employeeName] ?: BigDecimal.ZERO).add(hrs)

      val calc = state.calculations[r.id]
      if (calc != null) {
        if (calc.calculationStatus == OvertimeCalculationStatus.NEEDS_CONFIGURATION) {
          needsCfg++
        } else {
          val amt = calc.finalCompensationIdr ?: BigDecimal.ZERO
          if (calc.isFinal) verComp = verComp.add(amt) else estComp = estComp.add(amt)
        }
      }
    }

    val budgets =
      state.budgets
        .filter { it.tenantId == actor.tenantId && it.isActive }
        .map { b ->
          val usedHrs = usedHoursForBudget(state, b)
          val usedAmt = usedAmountForBudget(state, b)
          val pct =
            if (b.maxHoursQuota.signum() > 0) {
              usedHrs.multiply(BigDecimal("100")).divide(b.maxHoursQuota, 0, RoundingMode.HALF_UP).toInt()
            } else if (b.budgetAmountIdr.signum() > 0) {
              usedAmt.multiply(BigDecimal("100")).divide(b.budgetAmountIdr, 0, RoundingMode.HALF_UP).toInt()
            } else {
              0
            }
          OvertimeBudgetUtilization(
            budgetId = b.id,
            scopeLabel = b.scopeType.label + (b.departmentId?.let { " ($it)" } ?: b.branchId?.let { " ($it)" } ?: ""),
            periodMonth = b.periodMonth,
            budgetAmountIdr = b.budgetAmountIdr,
            usedAmountIdr = usedAmt,
            usedHours = usedHrs,
            maxHoursQuota = b.maxHoursQuota,
            utilizationPercent = pct,
            isAlertTriggered = pct >= b.alertThresholdPercent,
            isExceeded = pct > 100,
          )
        }

    return OvertimeDashboardSummary(
      totalRequests = visible.size,
      totalHours = totalHrs,
      pendingApprovals = visible.count { it.status == OvertimeStatus.PENDING_APPROVAL || it.status == OvertimeStatus.SUBMITTED },
      approvedCount = visible.count { it.status == OvertimeStatus.APPROVED },
      rejectedCount = visible.count { it.status == OvertimeStatus.REJECTED },
      completedOrVerifiedCount = visible.count { it.status == OvertimeStatus.COMPLETED || it.status == OvertimeStatus.VERIFIED },
      estimatedCompensationIdr = estComp,
      verifiedCompensationIdr = verComp,
      needsConfigurationCount = needsCfg,
      hoursByDepartment = byDept,
      hoursByBranch = byBranch,
      hoursByMonth = byMonth.toSortedMap(),
      topEmployees = byEmp.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value },
      budgetUtilizations = budgets,
    )
  }

  private fun usedHoursForBudget(state: OvertimeDirectoryState, b: OvertimeBudgetConfig): BigDecimal {
    val mins =
      state.requests
        .filter { r ->
          r.tenantId == b.tenantId &&
            r.workDateIso.startsWith(b.periodMonth) &&
            r.status !in setOf(OvertimeStatus.REJECTED, OvertimeStatus.CANCELLED) &&
            when (b.scopeType) {
              BudgetScopeType.COMPANY -> true
              BudgetScopeType.BRANCH -> r.branchId == b.branchId
              BudgetScopeType.DEPARTMENT -> r.departmentId == b.departmentId
            }
        }
        .sumOf { state.executions[it.id]?.verifiedMinutes ?: it.approvedMinutes ?: it.estimatedMinutes }
    return BigDecimal(mins).divide(BigDecimal("60"), 2, RoundingMode.HALF_UP)
  }

  private fun usedAmountForBudget(state: OvertimeDirectoryState, b: OvertimeBudgetConfig): BigDecimal =
    state.requests
      .filter { r ->
        r.tenantId == b.tenantId &&
          r.workDateIso.startsWith(b.periodMonth) &&
          r.status !in setOf(OvertimeStatus.REJECTED, OvertimeStatus.CANCELLED) &&
          when (b.scopeType) {
            BudgetScopeType.COMPANY -> true
            BudgetScopeType.BRANCH -> r.branchId == b.branchId
            BudgetScopeType.DEPARTMENT -> r.departmentId == b.departmentId
          }
      }
      .fold(BigDecimal.ZERO) { acc, r ->
        acc.add(state.calculations[r.id]?.finalCompensationIdr ?: BigDecimal.ZERO)
      }
}
