package com.example.feature.supervisor.core.data

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.supervisor.core.domain.ApprovalCategory
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus
import com.example.feature.supervisor.core.domain.ApprovalItem
import com.example.feature.supervisor.core.domain.ApprovalStepRecord
import com.example.feature.supervisor.core.domain.AttentionAlert
import com.example.feature.supervisor.core.domain.OvertimeRequest
import com.example.feature.supervisor.core.domain.ShiftAssignment
import com.example.feature.supervisor.core.domain.SupervisorAttentionTarget
import com.example.feature.supervisor.core.domain.SupervisorContext
import com.example.feature.supervisor.core.domain.SupervisorDashboard
import com.example.feature.supervisor.core.domain.SupervisorPermissions
import com.example.feature.supervisor.core.domain.SupervisorRepository
import com.example.feature.supervisor.core.domain.SupervisorSecurityRules
import com.example.feature.supervisor.core.domain.TeamAttendanceItem
import com.example.feature.supervisor.core.domain.TeamAttendanceState
import com.example.feature.supervisor.core.domain.TeamMember
import com.example.feature.supervisor.core.domain.TeamPageResult
import com.example.feature.supervisor.core.domain.TeamReportSummary
import com.example.feature.supervisor.core.domain.TeamSchedule
import com.example.feature.supervisor.core.domain.VerificationIntegrityStatus
import com.example.feature.supervisor.core.domain.WeeklyTeamSummary
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Honest local Preview repository for UI-02 Supervisor Operations.
 * Includes out-of-scope, cross-tenant, and self-approval seed items specifically to verify
 * that security rules block unauthorized visibility and actions.
 */
class PreviewSupervisorRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
  private val teamId: String = "team-design-core",
) : SupervisorRepository {

  private val mutex = Mutex()
  private val processedApprovalIds = mutableSetOf<String>()
  private val today = AttendanceDate(2026, 12, 27)

  private val allMembers =
    listOf(
      TeamMember("emp-preview-0142", tenantId, teamId, "wp-jakarta-hq", "dept-product-design", "Budi Santoso", "BS", "NXR-2023-0142", "Senior Product Designer", "Produk & Desain", "Jakarta HQ", "Siti Rahmawati", "PKWTT", "Reguler", "09:00–17:30", TeamAttendanceState.PRESENT, "budi.santoso@nusantaradigital.id"),
      TeamMember("emp-0201", tenantId, teamId, "wp-jakarta-hq", "dept-product-design", "Nadya Putri", "NP", "NXR-2024-0201", "Product Designer", "Produk & Desain", "Jakarta HQ", "Siti Rahmawati", "PKWTT", "Reguler", "09:00–17:30", TeamAttendanceState.LATE, "nadya.putri@nusantaradigital.id"),
      TeamMember("emp-0204", tenantId, teamId, "wp-bandung-hub", "dept-product-design", "Fajar Nugroho", "FN", "NXR-2024-0204", "UX Researcher", "Produk & Desain", "Bandung Hub", "Siti Rahmawati", "PKWT", "Reguler", "09:00–17:30", TeamAttendanceState.LEAVE_OR_PERMIT, "fajar.nugroho@nusantaradigital.id"),
      TeamMember("emp-0209", tenantId, teamId, "wp-jakarta-hq", "dept-product-design", "Rama Putra", "RP", "NXR-2025-0209", "UI Engineer", "Produk & Desain", "Jakarta HQ", "Siti Rahmawati", "PKWT", "Shift Siang", "13:00–21:30", TeamAttendanceState.NOT_CHECKED_IN, "rama.putra@nusantaradigital.id"),
      TeamMember("emp-0211", tenantId, teamId, "wp-jakarta-hq", "dept-product-design", "Larasati Dewi", "LD", "NXR-2025-0211", "Visual Designer", "Produk & Desain", "Jakarta HQ", "Siti Rahmawati", "PKWTT", "Reguler", "09:00–17:30", TeamAttendanceState.ABSENT, "larasati.dewi@nusantaradigital.id"),
      TeamMember("emp-0215", tenantId, teamId, "wp-jakarta-hq", "dept-product-design", "Gilang Mahendra", "GM", "NXR-2025-0215", "Design Ops", "Produk & Desain", "Jakarta HQ", "Siti Rahmawati", "PKWTT", "Malam (Ops)", "22:00–06:00", TeamAttendanceState.PRESENT, "gilang.mahendra@nusantaradigital.id"),
      // Out-of-scope team & cross-tenant members (must be filtered out!)
      TeamMember("emp-other-team", tenantId, "team-finance-99", "wp-jakarta-hq", "dept-finance", "Reza Pratama", "RP", "NXR-2022-0088", "Payroll Specialist", "Finance", "Jakarta HQ", "Direktur Keuangan", "PKWTT", "Reguler", "09:00–17:30", TeamAttendanceState.PRESENT, "reza@nusantaradigital.id", isDirectReport = false),
      TeamMember("emp-foreign-tenant", "tenant-other-999", teamId, "wp-other", "dept-other", "Akun Tenant Lain", "AT", "EXT-001", "Confidential", "Other", "Other", "Other", "PKWTT", "Reguler", "09:00–17:30", TeamAttendanceState.PRESENT, "other@other.id", isDirectReport = false),
    )

  private val attendanceItems =
    mutableListOf(
      TeamAttendanceItem("ta-1", tenantId, teamId, "emp-preview-0142", "Budi Santoso", "BS", "Senior Product Designer", "Reguler", AttendanceClockTime(9, 0), AttendanceClockTime(17, 30), false, "08:52", null, 0, TeamAttendanceState.PRESENT, "Jakarta HQ", "Dalam radius (38m)", VerificationIntegrityStatus.VERIFIED),
      TeamAttendanceItem("ta-2", tenantId, teamId, "emp-0201", "Nadya Putri", "NP", "Product Designer", "Reguler", AttendanceClockTime(9, 0), AttendanceClockTime(17, 30), false, "09:24", null, 24, TeamAttendanceState.LATE, "Jakarta HQ", "Dalam radius (62m)", VerificationIntegrityStatus.PENDING_REVIEW, "Terlambat 24 menit dari batas toleransi"),
      TeamAttendanceItem("ta-3", tenantId, teamId, "emp-0204", "Fajar Nugroho", "FN", "UX Researcher", "Reguler", AttendanceClockTime(9, 0), AttendanceClockTime(17, 30), false, null, null, 0, TeamAttendanceState.LEAVE_OR_PERMIT, "Bandung Hub", "Cuti disetujui", VerificationIntegrityStatus.VERIFIED),
      TeamAttendanceItem("ta-4", tenantId, teamId, "emp-0209", "Rama Putra", "RP", "UI Engineer", "Shift Siang", AttendanceClockTime(13, 0), AttendanceClockTime(21, 30), false, null, null, 0, TeamAttendanceState.NOT_CHECKED_IN, "Jakarta HQ", "Shift belum dimulai", VerificationIntegrityStatus.UNVERIFIED),
      TeamAttendanceItem("ta-5", tenantId, teamId, "emp-0211", "Larasati Dewi", "LD", "Visual Designer", "Reguler", AttendanceClockTime(9, 0), AttendanceClockTime(17, 30), false, null, null, 0, TeamAttendanceState.ABSENT, "Jakarta HQ", "Belum ada sinyal GPS", VerificationIntegrityStatus.ANOMALY_FLAGGED, "Belum check-in melebihi batas waktu 1 jam"),
      TeamAttendanceItem("ta-6", tenantId, teamId, "emp-0215", "Gilang Mahendra", "GM", "Design Ops", "Malam (Ops)", AttendanceClockTime(22, 0), AttendanceClockTime(6, 0), true, "21:55", null, 0, TeamAttendanceState.PRESENT, "Jakarta HQ", "Dalam radius (28m)", VerificationIntegrityStatus.VERIFIED),
    )

  private val schedules =
    mutableListOf(
      TeamSchedule("sc-1", tenantId, teamId, "emp-preview-0142", "Budi Santoso", today, "REG", "Shift Reguler", AttendanceClockTime(9, 0), AttendanceClockTime(17, 30), false, 60, "wp-jakarta-hq", "Jakarta HQ", "Hadir"),
      TeamSchedule("sc-2", tenantId, teamId, "emp-0201", "Nadya Putri", today, "REG", "Shift Reguler", AttendanceClockTime(9, 0), AttendanceClockTime(17, 30), false, 60, "wp-jakarta-hq", "Jakarta HQ", "Terlambat"),
      TeamSchedule("sc-3", tenantId, teamId, "emp-0209", "Rama Putra", today, "SFT-S", "Shift Siang", AttendanceClockTime(13, 0), AttendanceClockTime(21, 30), false, 60, "wp-jakarta-hq", "Jakarta HQ", "Belum Check-in"),
      TeamSchedule("sc-4", tenantId, teamId, "emp-0215", "Gilang Mahendra", today, "SFT-M", "Shift Malam (Ops)", AttendanceClockTime(22, 0), AttendanceClockTime(6, 0), true, 60, "wp-jakarta-hq", "Jakarta HQ", "Terjadwal"),
      TeamSchedule("sc-vacant", tenantId, teamId, null, "Belum Ditugaskan", today, "SFT-M", "Shift Dukungan Rilis", AttendanceClockTime(22, 0), AttendanceClockTime(6, 0), true, 60, "wp-bandung-hub", "Bandung Hub", "Kosong", isVacant = true),
    )

  private val approvals =
    mutableListOf(
      ApprovalItem(
        id = "apr-leave-1",
        tenantId = tenantId,
        teamId = teamId,
        requesterEmployeeId = "emp-preview-0142",
        requesterName = "Budi Santoso",
        requesterInitials = "BS",
        requesterPosition = "Senior Product Designer",
        category = ApprovalCategory.LEAVE,
        title = "Cuti Tahunan • Budi Santoso",
        dateLabel = "29–31 Des 2026",
        durationLabel = "3 hari kerja",
        reason = "Libur keluarga akhir tahun. Pekerjaan sudah diserahterimakan ke Nadya Putri.",
        status = ApprovalDecisionStatus.PENDING,
        submittedAtLabel = "26 Des 2026 • 14:22",
        currentStepLabel = "Langkah 1/2 • Tinjauan Supervisor",
        requiredPermission = SupervisorPermissions.LEAVE_APPROVE,
        steps = listOf(ApprovalStepRecord(1, "Siti Rahmawati", "Supervisor", "Menunggu"), ApprovalStepRecord(2, "Dina Aulia", "HR Manager", "Berikutnya")),
      ),
      ApprovalItem(
        id = "apr-ot-1",
        tenantId = tenantId,
        teamId = teamId,
        requesterEmployeeId = "emp-0209",
        requesterName = "Rama Putra",
        requesterInitials = "RP",
        requesterPosition = "UI Engineer",
        category = ApprovalCategory.OVERTIME,
        title = "Lembur Rilis Q4 • Rama Putra",
        dateLabel = "27 Des 2026",
        durationLabel = "2j 30m",
        reason = "Finalisasi QA visual sebelum freeze rilis aplikasi.",
        status = ApprovalDecisionStatus.ACTION_REQUIRED,
        submittedAtLabel = "26 Des 2026 • 18:10",
        currentStepLabel = "Langkah 1/1 • Tinjauan Supervisor",
        requiredPermission = SupervisorPermissions.OVERTIME_APPROVE,
        steps = listOf(ApprovalStepRecord(1, "Siti Rahmawati", "Supervisor", "Memerlukan Tindakan")),
      ),
      ApprovalItem(
        id = "apr-cor-1",
        tenantId = tenantId,
        teamId = teamId,
        requesterEmployeeId = "emp-0201",
        requesterName = "Nadya Putri",
        requesterInitials = "NP",
        requesterPosition = "Product Designer",
        category = ApprovalCategory.ATTENDANCE_CORRECTION,
        title = "Koreksi Check-in • Nadya Putri",
        dateLabel = "24 Des 2026",
        durationLabel = "08:55 WIB",
        reason = "GPS gagal mengunci di area lobby gedung saat masuk pagi.",
        status = ApprovalDecisionStatus.PENDING,
        submittedAtLabel = "24 Des 2026 • 11:05",
        currentStepLabel = "Langkah 1/1 • Verifikasi Bukti",
        requiredPermission = SupervisorPermissions.ATTENDANCE_REVIEW_CORRECTION,
        supportingDocNote = "Tangkapan layar status jaringan (terverifikasi lokal)",
      ),
      ApprovalItem(
        id = "apr-swp-1",
        tenantId = tenantId,
        teamId = teamId,
        requesterEmployeeId = "emp-0215",
        requesterName = "Gilang Mahendra",
        requesterInitials = "GM",
        requesterPosition = "Design Ops",
        category = ApprovalCategory.SHIFT_EXCHANGE,
        title = "Tukar Shift Malam • Gilang ↔ Rama",
        dateLabel = "28 Des 2026",
        durationLabel = "22:00–06:00 (+1)",
        reason = "Agenda pemeriksaan rutin keluarga; Rama sudah menyatakan bersedia.",
        status = ApprovalDecisionStatus.PENDING,
        submittedAtLabel = "26 Des 2026 • 09:40",
        currentStepLabel = "Langkah 1/1 • Persetujuan Supervisor",
        requiredPermission = SupervisorPermissions.SHIFT_APPROVE_EXCHANGE,
      ),
    )

  override suspend fun getDashboard(context: SupervisorContext): Result<SupervisorDashboard> =
    mutex.withLock {
      val scopedAttendance = attendanceItems.filter { it.tenantId == context.tenantId && it.teamId in context.scopedTeamIds }
      val summary = SupervisorSecurityRules.computeAttendanceSummary(scopedAttendance, "Minggu, 27 Des 2026")
      val pendingCount = approvals.count { it.tenantId == context.tenantId && it.teamId in context.scopedTeamIds && it.isActionable }
      val vacantShiftCount = schedules.count { it.tenantId == context.tenantId && it.teamId in context.scopedTeamIds && it.isVacant }
      val alerts = buildList {
        if (pendingCount > 0) add(AttentionAlert("al-1", "$pendingCount pengajuan menunggu keputusan", "Cuti, lembur, koreksi absensi, atau tukar shift.", "Tindakan", SupervisorAttentionTarget.APPROVAL_LEAVE))
        if (summary.absentCount > 0) add(AttentionAlert("al-2", "${summary.absentCount} anggota melewati batas check-in", "Larasati Dewi belum check-in melewati toleransi 60 menit.", "Anomali", SupervisorAttentionTarget.TEAM_ATTENDANCE))
        if (vacantShiftCount > 0 && context.hasPermission(SupervisorPermissions.SHIFT_MANAGE_ROSTER)) {
          add(AttentionAlert("al-3", "$vacantShiftCount shift belum memiliki petugas", "Shift Dukungan Rilis (22:00–06:00) Bandung Hub.", "Roster", SupervisorAttentionTarget.SCHEDULE_ROSTER))
        }
      }
      Result.success(
        SupervisorDashboard(
          operationalDateLabel = "Minggu, 27 Des 2026 • ${context.timezoneLabel}",
          summary = summary,
          alerts = alerts,
          todaySchedulePreview = schedules.filter { it.tenantId == context.tenantId && it.teamId in context.scopedTeamIds }.take(4),
          weeklySummary = WeeklyTeamSummary("21–27 Des 2026", "Pratinjau Lokal • Bukan data payroll final", 91, 3, "6j 30m", 1),
          pendingApprovalCount = pendingCount,
          isPreviewData = true,
        )
      )
    }

  override suspend fun searchTeamMembers(
    context: SupervisorContext,
    query: String,
    statusFilter: TeamAttendanceState?,
    departmentId: String?,
    shiftName: String?,
    page: Int,
    pageSize: Int,
  ): Result<TeamPageResult> =
    mutex.withLock {
      val scoped = SupervisorSecurityRules.filterMembersInScope(allMembers, context)
      val depts = scoped.map { it.departmentId to it.departmentName }.distinct().sortedBy { it.second }
      val shifts = scoped.map { it.todayShiftName }.distinct().sorted()
      val q = query.trim().lowercase()
      val filtered =
        scoped.filter { m ->
          (statusFilter == null || m.attendanceState == statusFilter) &&
            (departmentId == null || m.departmentId == departmentId) &&
            (shiftName == null || m.todayShiftName == shiftName) &&
            (q.isEmpty() || m.fullName.lowercase().contains(q) || m.position.lowercase().contains(q) || m.employeeCode.lowercase().contains(q))
        }
      val to = ((page + 1) * pageSize).coerceAtMost(filtered.size)
      Result.success(
        TeamPageResult(
          items = filtered.subList(0, to),
          totalCount = filtered.size,
          hasMore = to < filtered.size,
          availableDepartments = depts,
          availableShifts = shifts,
        )
      )
    }

  override suspend fun getTeamAttendance(
    context: SupervisorContext,
    statusFilter: TeamAttendanceState?,
  ): Result<List<TeamAttendanceItem>> =
    mutex.withLock {
      if (!context.hasPermission(SupervisorPermissions.ATTENDANCE_VIEW_TEAM)) {
        return Result.failure(SecurityException("Izin attendance.view_team tidak tersedia."))
      }
      Result.success(
        attendanceItems.filter {
          it.tenantId == context.tenantId && it.teamId in context.scopedTeamIds && (statusFilter == null || it.state == statusFilter)
        }
      )
    }

  override suspend fun getSchedules(context: SupervisorContext, branchFilter: String?): Result<List<TeamSchedule>> =
    mutex.withLock {
      if (!context.hasPermission(SupervisorPermissions.SHIFT_VIEW_TEAM)) {
        return Result.failure(SecurityException("Izin shift.view_team tidak tersedia."))
      }
      Result.success(
        schedules.filter {
          it.tenantId == context.tenantId && it.teamId in context.scopedTeamIds && (branchFilter == null || it.branchId == branchFilter)
        }
      )
    }

  override suspend fun assignShift(context: SupervisorContext, assignment: ShiftAssignment): Result<TeamSchedule> =
    mutex.withLock {
      if (!context.hasPermission(SupervisorPermissions.SHIFT_MANAGE_ROSTER)) {
        return Result.failure(SecurityException("Anda tidak memiliki izin shift.manage_roster."))
      }
      val existing =
        schedules.filter { it.memberId != null }.map {
          ShiftAssignment(it.id, it.tenantId, it.teamId, it.memberId.orEmpty(), it.memberName, it.date, it.shiftCode, it.shiftName, it.startTime, it.endTime, it.isOvernight, it.branchId, it.branchName)
        }
      val validationError = SupervisorSecurityRules.validateShiftAssignment(assignment, existing)
      if (validationError != null) return Result.failure(IllegalArgumentException(validationError))
      val created =
        TeamSchedule(
          id = assignment.id,
          tenantId = context.tenantId,
          teamId = assignment.teamId,
          memberId = assignment.memberId,
          memberName = assignment.memberName,
          date = assignment.date,
          shiftCode = assignment.shiftCode,
          shiftName = assignment.shiftName,
          startTime = assignment.startTime,
          endTime = assignment.endTime,
          isOvernight = assignment.isOvernight,
          breakMinutes = 60,
          branchId = assignment.branchId,
          branchName = assignment.branchName,
          statusLabel = "Terjadwal (Pratinjau)",
        )
      schedules.add(0, created)
      Result.success(created)
    }

  override suspend fun getApprovals(context: SupervisorContext, category: ApprovalCategory?): Result<List<ApprovalItem>> =
    mutex.withLock {
      if (!context.hasPermission(SupervisorPermissions.APPROVAL_VIEW)) {
        return Result.failure(SecurityException("Izin approval.view tidak tersedia."))
      }
      Result.success(
        approvals.filter {
          it.tenantId == context.tenantId && it.teamId in context.scopedTeamIds && (category == null || it.category == category)
        }
      )
    }

  override suspend fun decideApproval(
    context: SupervisorContext,
    approvalId: String,
    action: ApprovalActionType,
    note: String,
  ): Result<ApprovalItem> =
    mutex.withLock {
      val idx = approvals.indexOfFirst { it.id == approvalId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Pengajuan tidak ditemukan."))
      val current = approvals[idx]
      val guardError = SupervisorSecurityRules.validateApprovalAction(current, action, context, processedApprovalIds)
      if (guardError != null) return Result.failure(SecurityException(guardError))

      val nextStatus =
        when (action) {
          ApprovalActionType.APPROVE -> ApprovalDecisionStatus.APPROVED
          ApprovalActionType.REJECT -> ApprovalDecisionStatus.REJECTED
          ApprovalActionType.REQUEST_INFO -> ApprovalDecisionStatus.ACTION_REQUIRED
        }
      val updated =
        current.copy(
          status = nextStatus,
          currentStepLabel = "${action.label} oleh ${context.supervisorName} (pratinjau lokal)",
          steps = current.steps + ApprovalStepRecord(current.steps.size + 1, context.supervisorName, "Supervisor", nextStatus.label, note.ifBlank { null }),
        )
      approvals[idx] = updated
      if (action != ApprovalActionType.REQUEST_INFO) processedApprovalIds.add(approvalId)
      Result.success(updated)
    }

  override suspend fun getOvertimeRequests(context: SupervisorContext): Result<List<OvertimeRequest>> =
    mutex.withLock {
      if (!context.hasPermission(SupervisorPermissions.OVERTIME_VIEW_TEAM)) {
        return Result.failure(SecurityException("Izin overtime.view_team tidak tersedia."))
      }
      Result.success(
        approvals.filter { it.category == ApprovalCategory.OVERTIME && it.tenantId == context.tenantId && it.teamId in context.scopedTeamIds }
          .map { OvertimeRequest(it.id, it.tenantId, it.teamId, it.requesterEmployeeId, it.requesterName, it.dateLabel, it.durationLabel, it.reason, it.status, it.submittedAtLabel) }
      )
    }

  override suspend fun getTeamReport(context: SupervisorContext, periodLabel: String): Result<TeamReportSummary> =
    mutex.withLock {
      if (!context.hasPermission(SupervisorPermissions.TEAM_REPORT_VIEW)) {
        return Result.failure(SecurityException("Izin team.report.view tidak tersedia."))
      }
      Result.success(
        TeamReportSummary(
          periodLabel = periodLabel,
          scopeLabel = "${context.scopeType.label} • ${context.departmentName}",
          sourceLabel = "Pratinjau Lokal (tanpa data finansial/gaji)",
          attendanceRatePercent = 91,
          totalLateEvents = 3,
          totalAbsenceEvents = 1,
          totalOvertimeHoursLabel = "6j 30m",
          totalLeaveDaysUsed = 4,
          scheduledShiftCount = schedules.count { !it.isVacant },
          isPreviewData = true,
        )
      )
    }
}
