package com.example.feature.attendance.data

import com.example.core.database.InMemoryOfflineSyncQueue
import com.example.feature.attendance.domain.ApprovalStatus
import com.example.feature.attendance.domain.ApprovalStepRecord
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceCorrection
import com.example.feature.attendance.domain.AttendanceCorrectionAudit
import com.example.feature.attendance.domain.AttendanceCorrectionRepository
import com.example.feature.attendance.domain.AttendanceCorrectionType
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceDayBadgeStatus
import com.example.feature.attendance.domain.AttendanceHistoryItem
import com.example.feature.attendance.domain.AttendanceHistoryRepository
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.domain.OfflineSyncQueueRepository
import com.example.feature.attendance.domain.OvertimePolicy
import com.example.feature.attendance.domain.OvertimeRepository
import com.example.feature.attendance.domain.OvertimeRequest
import com.example.feature.attendance.domain.PendingOperation
import com.example.feature.attendance.domain.PendingOperationType
import com.example.feature.attendance.domain.ShiftAssignment
import com.example.feature.attendance.domain.ShiftDefinition
import com.example.feature.attendance.domain.ShiftRepository
import com.example.feature.attendance.domain.ShiftType
import com.example.feature.attendance.domain.SyncStatus
import java.util.UUID

/**
 * Shared Preview seed definitions for PHASE UI-01D.
 * Explicitly marked `isPreviewData = true` — NOT live Supabase data.
 */
object AttendancePreviewSeed {
  const val TENANT_ID = "tenant-preview-001"
  const val EMPLOYEE_ID = "emp-preview-0142"
  const val WORKPLACE_NAME = "Jakarta HQ"
  val DEFAULT_TODAY = AttendanceDate(2026, 12, 27)

  val shiftPagi =
    ShiftDefinition(
      id = "shift-regular",
      name = "Shift Reguler Pagi",
      type = ShiftType.PAGI,
      startTime = AttendanceClockTime(9, 0),
      endTime = AttendanceClockTime(17, 30),
      breakMinutes = 60,
      graceLateMinutes = 5,
      isOvernight = false,
      timezoneId = "Asia/Jakarta",
      timezoneLabel = "WIB",
    )

  val shiftSiang =
    ShiftDefinition(
      id = "shift-siang",
      name = "Shift Siang",
      type = ShiftType.SIANG,
      startTime = AttendanceClockTime(13, 0),
      endTime = AttendanceClockTime(21, 0),
      breakMinutes = 45,
      graceLateMinutes = 5,
      isOvernight = false,
      timezoneId = "Asia/Jakarta",
      timezoneLabel = "WIB",
    )

  val shiftMalamOvernight =
    ShiftDefinition(
      id = "shift-malam-overnight",
      name = "Shift Malam (Lintas Hari)",
      type = ShiftType.LINTAS_HARI,
      startTime = AttendanceClockTime(22, 0),
      endTime = AttendanceClockTime(6, 0),
      breakMinutes = 60,
      graceLateMinutes = 10,
      isOvernight = true,
      timezoneId = "Asia/Jakarta",
      timezoneLabel = "WIB",
    )

  val shiftFleksibel =
    ShiftDefinition(
      id = "shift-fleksibel",
      name = "Shift Fleksibel",
      type = ShiftType.FLEKSIBEL,
      startTime = AttendanceClockTime(8, 0),
      endTime = AttendanceClockTime(17, 0),
      breakMinutes = 60,
      graceLateMinutes = 60,
      isOvernight = false,
      timezoneId = "Asia/Jakarta",
      timezoneLabel = "WIB",
    )

  val holidayNames: Map<AttendanceDate, String> =
    mapOf(
      AttendanceDate(2026, 12, 25) to "Hari Natal",
      AttendanceDate(2027, 1, 1) to "Tahun Baru 2027",
      AttendanceDate(2026, 11, 10) to "Hari Pahlawan",
    )

  val initialHistory: List<AttendanceHistoryItem> =
    listOf(
      AttendanceHistoryItem(
        id = "att-2026-12-27",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 27),
        checkIn = null,
        checkOut = null,
        durationMinutes = 0,
        workplaceName = WORKPLACE_NAME,
        shiftName = shiftPagi.name,
        status = AttendanceDayBadgeStatus.TODAY,
        note = "Jakarta HQ • 0j 0m",
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-26",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 26),
        checkIn = null,
        checkOut = null,
        durationMinutes = 0,
        workplaceName = WORKPLACE_NAME,
        shiftName = "Libur Akhir Pekan",
        status = AttendanceDayBadgeStatus.OFF,
        note = "Akhir pekan • -",
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-25",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 25),
        checkIn = null,
        checkOut = null,
        durationMinutes = 0,
        workplaceName = WORKPLACE_NAME,
        shiftName = "Libur Nasional",
        status = AttendanceDayBadgeStatus.NATIONAL_HOLIDAY,
        note = "Hari Natal • -",
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-24",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 24),
        checkIn = AttendanceClockTime(8, 52),
        checkOut = AttendanceClockTime(17, 34),
        durationMinutes = 522,
        workplaceName = WORKPLACE_NAME,
        shiftName = shiftPagi.name,
        status = AttendanceDayBadgeStatus.PRESENT,
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-23",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 23),
        checkIn = AttendanceClockTime(9, 14),
        checkOut = AttendanceClockTime(17, 45),
        durationMinutes = 511,
        lateMinutes = 14,
        workplaceName = WORKPLACE_NAME,
        shiftName = shiftPagi.name,
        status = AttendanceDayBadgeStatus.LATE,
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-22",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 22),
        checkIn = AttendanceClockTime(8, 48),
        checkOut = AttendanceClockTime(17, 32),
        durationMinutes = 524,
        workplaceName = WORKPLACE_NAME,
        shiftName = shiftPagi.name,
        status = AttendanceDayBadgeStatus.PRESENT,
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-21",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 21),
        checkIn = AttendanceClockTime(8, 55),
        checkOut = AttendanceClockTime(17, 36),
        durationMinutes = 521,
        workplaceName = WORKPLACE_NAME,
        shiftName = shiftPagi.name,
        status = AttendanceDayBadgeStatus.PRESENT,
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-18",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 18),
        checkIn = AttendanceClockTime(22, 2),
        checkOut = AttendanceClockTime(6, 5),
        crossesMidnight = true,
        durationMinutes = 483,
        workplaceName = WORKPLACE_NAME,
        shiftName = shiftMalamOvernight.name,
        status = AttendanceDayBadgeStatus.PRESENT,
        note = "Jakarta HQ • Piket rilis • 8j 3m",
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-17",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 17),
        checkIn = AttendanceClockTime(8, 58),
        checkOut = null,
        durationMinutes = 0,
        workplaceName = WORKPLACE_NAME,
        shiftName = shiftPagi.name,
        status = AttendanceDayBadgeStatus.NEEDS_CORRECTION,
        note = "Check-out belum tercatat • Perlu koreksi",
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-16",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 16),
        checkIn = null,
        checkOut = null,
        durationMinutes = 0,
        workplaceName = WORKPLACE_NAME,
        shiftName = shiftPagi.name,
        status = AttendanceDayBadgeStatus.PERMIT,
        note = "Izin pribadi keperluan keluarga",
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-15",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 15),
        checkIn = AttendanceClockTime(8, 51),
        checkOut = AttendanceClockTime(17, 30),
        durationMinutes = 519,
        workplaceName = WORKPLACE_NAME,
        shiftName = shiftPagi.name,
        status = AttendanceDayBadgeStatus.PRESENT,
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      AttendanceHistoryItem(
        id = "att-2026-12-14",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 14),
        checkIn = AttendanceClockTime(9, 10),
        checkOut = AttendanceClockTime(17, 40),
        durationMinutes = 510,
        lateMinutes = 10,
        workplaceName = WORKPLACE_NAME,
        shiftName = shiftPagi.name,
        status = AttendanceDayBadgeStatus.LATE,
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
    )

  fun buildAssignmentsForMonth(year: Int, month: Int): List<ShiftAssignment> {
    val maxDay = AttendanceTimeCalculator.daysInMonth(year, month)
    return (1..maxDay).map { day ->
      val date = AttendanceDate(year, month, day)
      val dow = AttendanceTimeCalculator.dayOfWeekIso(date)
      val holidayName = holidayNames[date]
      val isWeekend = dow == 6 || dow == 7
      val isLeaveRange = year == 2026 && month == 12 && day in 29..31
      val isOvernightSample = year == 2026 && month == 12 && day == 18
      val isSiangSample = year == 2026 && month == 12 && day == 11
      val isFlexSample = year == 2026 && month == 12 && day == 4
      val shift =
        when {
          holidayName != null || isWeekend -> null
          isOvernightSample -> shiftMalamOvernight
          isSiangSample -> shiftSiang
          isFlexSample -> shiftFleksibel
          else -> shiftPagi
        }
      ShiftAssignment(
        id = "sa-${date.toIsoString()}",
        tenantId = TENANT_ID,
        employeeId = EMPLOYEE_ID,
        date = date,
        shift = shift,
        workplaceName = WORKPLACE_NAME,
        isOffDay = isWeekend,
        isHoliday = holidayName != null,
        holidayName = holidayName,
        leaveLabel = if (isLeaveRange) "Cuti Tahunan (Menunggu)" else null,
        note =
          when {
            isOvernightSample -> "Piket pemeliharaan rilis Q4 (lintas hari)"
            isFlexSample -> "Jadwal fleksibel — target 8 jam kerja"
            isLeaveRange -> "Pengajuan cuti tahunan menunggu tinjauan Siti Rahmawati"
            else -> null
          },
      )
    }
  }
}

class PreviewAttendanceHistoryRepository : AttendanceHistoryRepository {
  private val records = AttendancePreviewSeed.initialHistory

  override suspend fun getRecentHistory(limit: Int): Result<List<AttendanceHistoryItem>> =
    Result.success(records.sortedByDescending { it.date }.take(limit))

  override suspend fun getHistoryForMonth(year: Int, month: Int): Result<List<AttendanceHistoryItem>> =
    Result.success(
      records.filter { it.date.year == year && it.date.month == month }.sortedByDescending { it.date }
    )
}

class PreviewShiftRepository : ShiftRepository {
  override suspend fun getShiftAssignmentsForMonth(year: Int, month: Int): Result<List<ShiftAssignment>> =
    Result.success(AttendancePreviewSeed.buildAssignmentsForMonth(year, month))

  override suspend fun getShiftAssignmentForDate(date: AttendanceDate): Result<ShiftAssignment?> =
    Result.success(
      AttendancePreviewSeed.buildAssignmentsForMonth(date.year, date.month).firstOrNull { it.date == date }
    )
}

class PreviewOvertimeRepository(
  private val syncQueue: OfflineSyncQueueRepository = InMemoryOfflineSyncQueue(),
) : OvertimeRepository {
  private val policy = OvertimePolicy()
  private val items =
    mutableListOf(
      OvertimeRequest(
        id = "ot-2026-12-22",
        tenantId = AttendancePreviewSeed.TENANT_ID,
        employeeId = AttendancePreviewSeed.EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 22),
        startTime = AttendanceClockTime(18, 0),
        endTime = AttendanceClockTime(20, 30),
        durationMinutes = 150,
        reason = "Finalisasi desain rilis fitur akhir tahun",
        workDone = "Menyelesaikan revisi alur verifikasi dan handoff Figma ke tim Android.",
        attachmentName = null,
        status = ApprovalStatus.APPROVED,
        submittedAtLabel = "22 Des 2026 • 20:42",
        approverName = "Siti Rahmawati",
        approvalSteps =
          listOf(
            ApprovalStepRecord(
              stepOrder = 1,
              approverName = "Siti Rahmawati",
              approverRole = "Head of Product Design",
              status = ApprovalStatus.APPROVED,
              decidedAtLabel = "23 Des 2026 • 09:15",
              note = "Sesuai target rilis Q4.",
            )
          ),
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      OvertimeRequest(
        id = "ot-2026-12-24",
        tenantId = AttendancePreviewSeed.TENANT_ID,
        employeeId = AttendancePreviewSeed.EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 24),
        startTime = AttendanceClockTime(18, 0),
        endTime = AttendanceClockTime(19, 30),
        durationMinutes = 90,
        reason = "Dukungan QA sebelum libur Natal",
        workDone = "Triase bug tampilan absensi dan dokumentasi acceptance criteria.",
        status = ApprovalStatus.PENDING_APPROVAL,
        submittedAtLabel = "24 Des 2026 • 19:40",
        approverName = "Siti Rahmawati",
        approvalSteps =
          listOf(
            ApprovalStepRecord(
              stepOrder = 1,
              approverName = "Siti Rahmawati",
              approverRole = "Head of Product Design",
              status = ApprovalStatus.PENDING_APPROVAL,
            )
          ),
        syncStatus = SyncStatus.PENDING,
        isPreviewData = true,
      ),
      OvertimeRequest(
        id = "ot-2026-12-12",
        tenantId = AttendancePreviewSeed.TENANT_ID,
        employeeId = AttendancePreviewSeed.EMPLOYEE_ID,
        date = AttendanceDate(2026, 12, 12),
        startTime = AttendanceClockTime(18, 0),
        endTime = AttendanceClockTime(22, 0),
        durationMinutes = 240,
        reason = "Persiapan presentasi produk",
        workDone = "Menyusun deck demo internal.",
        status = ApprovalStatus.REJECTED,
        submittedAtLabel = "12 Des 2026 • 22:10",
        approverName = "Siti Rahmawati",
        rejectionNote = "Dapat dijadwalkan di jam kerja reguler hari Senin.",
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
    )

  override suspend fun getPolicy(): Result<OvertimePolicy> = Result.success(policy)

  override suspend fun getRequests(): Result<List<OvertimeRequest>> =
    Result.success(items.sortedByDescending { it.date })

  override suspend fun submitRequest(
    request: OvertimeRequest,
    saveAsDraft: Boolean,
  ): Result<OvertimeRequest> {
    val targetStatus = if (saveAsDraft) ApprovalStatus.DRAFT else ApprovalStatus.PENDING_APPROVAL
    val saved =
      request.copy(
        id = request.id.ifBlank { "ot-preview-${UUID.randomUUID().toString().take(8)}" },
        status = targetStatus,
        syncStatus = if (saveAsDraft) SyncStatus.SYNCED else SyncStatus.PENDING,
        isPreviewData = true,
        approvalSteps =
          if (saveAsDraft) emptyList()
          else
            listOf(
              ApprovalStepRecord(
                stepOrder = 1,
                approverName = request.approverName,
                approverRole = "Head of Product Design",
                status = ApprovalStatus.PENDING_APPROVAL,
              )
            ),
      )
    if (!saveAsDraft) {
      syncQueue.enqueue(
        PendingOperation(
          idempotencyKey = saved.id,
          tenantId = saved.tenantId,
          operationType = PendingOperationType.OVERTIME_SUBMIT,
          payloadSummary = "Lembur ${saved.date.toShortIndonesian()} (${AttendanceTimeCalculator.formatDuration(saved.durationMinutes)})",
          deviceTimestampMs = System.currentTimeMillis(),
        )
      )
    }
    items.removeAll { it.id == saved.id }
    items.add(0, saved)
    return Result.success(saved)
  }

  override suspend fun cancelRequest(requestId: String): Result<OvertimeRequest> {
    val index = items.indexOfFirst { it.id == requestId }
    if (index < 0) return Result.failure(IllegalArgumentException("Pengajuan lembur tidak ditemukan."))
    val existing = items[index]
    if (!AttendanceTimeCalculator.canTransitionApproval(existing.status, ApprovalStatus.CANCELLED, isSelfApprover = false)) {
      return Result.failure(IllegalStateException("Pengajuan dengan status ${existing.status.label} tidak dapat dibatalkan."))
    }
    val updated = existing.copy(status = ApprovalStatus.CANCELLED, syncStatus = SyncStatus.PENDING)
    items[index] = updated
    return Result.success(updated)
  }
}

class PreviewAttendanceCorrectionRepository(
  private val syncQueue: OfflineSyncQueueRepository = InMemoryOfflineSyncQueue(),
) : AttendanceCorrectionRepository {
  private val items =
    mutableListOf(
      AttendanceCorrection(
        id = "cor-2026-12-17",
        tenantId = AttendancePreviewSeed.TENANT_ID,
        employeeId = AttendancePreviewSeed.EMPLOYEE_ID,
        targetDate = AttendanceDate(2026, 12, 17),
        type = AttendanceCorrectionType.FORGOT_CHECK_OUT,
        recordedTimeLabel = "--:--",
        expectedTimeLabel = "17:38",
        reason = "Ponsel kehabisan baterai saat hendak melakukan check-out di lobi kantor.",
        attachmentName = "bukti_chat_tim.png (pratinjau)",
        status = ApprovalStatus.PENDING_APPROVAL,
        submittedAtLabel = "18 Des 2026 • 08:40",
        approverName = "Siti Rahmawati",
        approvalSteps =
          listOf(
            ApprovalStepRecord(
              stepOrder = 1,
              approverName = "Siti Rahmawati",
              approverRole = "Head of Product Design",
              status = ApprovalStatus.PENDING_APPROVAL,
            ),
            ApprovalStepRecord(
              stepOrder = 2,
              approverName = "Dina Aulia",
              approverRole = "HR Manager",
              status = ApprovalStatus.PENDING_APPROVAL,
            ),
          ),
        auditTrail =
          listOf(
            AttendanceCorrectionAudit(
              fieldName = "check_out_time",
              oldValue = "--:-- (tidak tercatat)",
              newValue = "17:38 (diajukan)",
              changedBy = "Budi Santoso",
              changedAtLabel = "18 Des 2026 • 08:40",
            )
          ),
        syncStatus = SyncStatus.PENDING,
        isPreviewData = true,
      ),
      AttendanceCorrection(
        id = "cor-2026-12-08",
        tenantId = AttendancePreviewSeed.TENANT_ID,
        employeeId = AttendancePreviewSeed.EMPLOYEE_ID,
        targetDate = AttendanceDate(2026, 12, 8),
        type = AttendanceCorrectionType.LOCATION_ISSUE,
        recordedTimeLabel = "08:59 (Di luar radius 142m)",
        expectedTimeLabel = "08:59 (Valid area kantor)",
        reason = "GPS melompat sementara saat berada di basement parkir Menara Sudirman.",
        status = ApprovalStatus.APPROVED,
        submittedAtLabel = "08 Des 2026 • 09:20",
        approverName = "Siti Rahmawati",
        auditTrail =
          listOf(
            AttendanceCorrectionAudit(
              fieldName = "geofence_validation",
              oldValue = "OUTSIDE_GEOFENCE (142m)",
              newValue = "APPROVED_EXCEPTION (HR)",
              changedBy = "Dina Aulia (HR)",
              changedAtLabel = "08 Des 2026 • 14:05",
            )
          ),
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
    )

  override suspend fun getCorrections(): Result<List<AttendanceCorrection>> =
    Result.success(items.sortedByDescending { it.targetDate })

  override suspend fun submitCorrection(
    correction: AttendanceCorrection,
    saveAsDraft: Boolean,
  ): Result<AttendanceCorrection> {
    val targetStatus = if (saveAsDraft) ApprovalStatus.DRAFT else ApprovalStatus.PENDING_APPROVAL
    val id = correction.id.ifBlank { "cor-preview-${UUID.randomUUID().toString().take(8)}" }
    val saved =
      correction.copy(
        id = id,
        status = targetStatus,
        syncStatus = if (saveAsDraft) SyncStatus.SYNCED else SyncStatus.PENDING,
        isPreviewData = true,
        auditTrail =
          listOf(
            AttendanceCorrectionAudit(
              fieldName = correction.type.label,
              oldValue = correction.recordedTimeLabel.ifBlank { "--:--" },
              newValue = "${correction.expectedTimeLabel} (${if (saveAsDraft) "draft" else "diajukan"})",
              changedBy = "Budi Santoso",
              changedAtLabel = correction.submittedAtLabel,
            )
          ),
      )
    if (!saveAsDraft) {
      syncQueue.enqueue(
        PendingOperation(
          idempotencyKey = saved.id,
          tenantId = saved.tenantId,
          operationType = PendingOperationType.CORRECTION_SUBMIT,
          payloadSummary = "Koreksi ${saved.targetDate.toShortIndonesian()} • ${saved.type.label}",
          deviceTimestampMs = System.currentTimeMillis(),
        )
      )
    }
    items.removeAll { it.id == saved.id }
    items.add(0, saved)
    return Result.success(saved)
  }

  override suspend fun cancelCorrection(correctionId: String): Result<AttendanceCorrection> {
    val index = items.indexOfFirst { it.id == correctionId }
    if (index < 0) return Result.failure(IllegalArgumentException("Pengajuan koreksi tidak ditemukan."))
    val existing = items[index]
    if (!AttendanceTimeCalculator.canTransitionApproval(existing.status, ApprovalStatus.CANCELLED, isSelfApprover = false)) {
      return Result.failure(IllegalStateException("Pengajuan dengan status ${existing.status.label} tidak dapat dibatalkan."))
    }
    val updated = existing.copy(status = ApprovalStatus.CANCELLED, syncStatus = SyncStatus.PENDING)
    items[index] = updated
    return Result.success(updated)
  }
}
