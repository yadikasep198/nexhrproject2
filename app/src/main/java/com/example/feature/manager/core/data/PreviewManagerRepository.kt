package com.example.feature.manager.core.data

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.manager.core.domain.AlertSeverity
import com.example.feature.manager.core.domain.DepartmentAlert
import com.example.feature.manager.core.domain.DepartmentKPI
import com.example.feature.manager.core.domain.DepartmentMember
import com.example.feature.manager.core.domain.DepartmentMetric
import com.example.feature.manager.core.domain.DepartmentMetricPoint
import com.example.feature.manager.core.domain.DepartmentObjective
import com.example.feature.manager.core.domain.DepartmentStructure
import com.example.feature.manager.core.domain.DepartmentSummary
import com.example.feature.manager.core.domain.DepartmentUnitNode
import com.example.feature.manager.core.domain.GoalAlignmentLevel
import com.example.feature.manager.core.domain.GoalAuditEntry
import com.example.feature.manager.core.domain.GoalHealthStatus
import com.example.feature.manager.core.domain.HeadcountRequisition
import com.example.feature.manager.core.domain.KeyResult
import com.example.feature.manager.core.domain.ManagerAlertTarget
import com.example.feature.manager.core.domain.ManagerAnalyticsRules
import com.example.feature.manager.core.domain.ManagerApproval
import com.example.feature.manager.core.domain.ManagerApprovalCategory
import com.example.feature.manager.core.domain.ManagerContext
import com.example.feature.manager.core.domain.ManagerDashboard
import com.example.feature.manager.core.domain.ManagerKpiCardModel
import com.example.feature.manager.core.domain.ManagerMemberPageResult
import com.example.feature.manager.core.domain.ManagerPermissions
import com.example.feature.manager.core.domain.ManagerRepository
import com.example.feature.manager.core.domain.PerformanceOverviewSummary
import com.example.feature.manager.core.domain.PerformanceReview
import com.example.feature.manager.core.domain.RequisitionPriority
import com.example.feature.manager.core.domain.RequisitionStatus
import com.example.feature.manager.core.domain.ReviewStatus
import com.example.feature.manager.core.domain.StaffingGap
import com.example.feature.manager.core.domain.WorkforceForecast
import com.example.feature.manager.core.domain.WorkforceOverviewSummary
import com.example.feature.manager.core.domain.WorkforcePlan
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus
import com.example.feature.supervisor.core.domain.ApprovalStepRecord
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Honest local Preview repository for UI-03 Manager / Department Head.
 * Includes out-of-scope department (`dept-finance`), cross-tenant (`tenant-other-999`),
 * and self-approval records specifically to verify isolation & security guards.
 */
class PreviewManagerRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
  private val departmentId: String = "dept-product-design",
) : ManagerRepository {

  private val mutex = Mutex()
  private val processedApprovalIds = mutableSetOf<String>()

  private val allMembers =
    listOf(
      DepartmentMember("emp-sup-siti", tenantId, departmentId, "team-design-core", "Design Core", "wp-jakarta-hq", "Jakarta HQ", "Siti Rahmawati", "SR", "NXR-2021-0041", "Design Supervisor", "Rendra Wijaya", "Langsung", "PKWTT", true, true, "siti.r@nusantaradigital.id", 96, 88),
      DepartmentMember("emp-preview-0142", tenantId, departmentId, "team-design-core", "Design Core", "wp-jakarta-hq", "Jakarta HQ", "Budi Santoso", "BS", "NXR-2023-0142", "Senior Product Designer", "Siti Rahmawati", "Tidak Langsung (via Siti)", "PKWTT", false, true, "budi.santoso@nusantaradigital.id", 95, 84),
      DepartmentMember("emp-0201", tenantId, departmentId, "team-design-core", "Design Core", "wp-jakarta-hq", "Jakarta HQ", "Nadya Putri", "NP", "NXR-2024-0201", "Product Designer", "Siti Rahmawati", "Tidak Langsung (via Siti)", "PKWTT", false, true, "nadya.putri@nusantaradigital.id", 91, 79),
      DepartmentMember("emp-0204", tenantId, departmentId, "team-ux-research", "UX Research", "wp-bandung-hub", "Bandung Hub", "Fajar Nugroho", "FN", "NXR-2024-0204", "UX Researcher Lead", "Rendra Wijaya", "Langsung", "PKWT", true, true, "fajar.nugroho@nusantaradigital.id", 93, 86),
      DepartmentMember("emp-0209", tenantId, departmentId, "team-design-ops", "Design Ops", "wp-jakarta-hq", "Jakarta HQ", "Rama Putra", "RP", "NXR-2025-0209", "UI Engineer", "Rendra Wijaya", "Langsung", "PKWT", true, true, "rama.putra@nusantaradigital.id", 90, 72),
      DepartmentMember("emp-0211", tenantId, departmentId, "team-design-core", "Design Core", "wp-jakarta-hq", "Jakarta HQ", "Larasati Dewi", "LD", "NXR-2025-0211", "Visual Designer", "Siti Rahmawati", "Tidak Langsung (via Siti)", "PKWTT", false, true, "larasati.dewi@nusantaradigital.id", 86, 68),
      DepartmentMember("emp-0215", tenantId, departmentId, "team-design-ops", "Design Ops", "wp-jakarta-hq", "Jakarta HQ", "Gilang Mahendra", "GM", "NXR-2025-0215", "Design Ops Specialist", "Rendra Wijaya", "Langsung", "PKWTT", true, true, "gilang.mahendra@nusantaradigital.id", 94, 81),
      DepartmentMember("emp-0220", tenantId, departmentId, "team-ux-research", "UX Research", "wp-bandung-hub", "Bandung Hub", "Tari Kusuma", "TK", "NXR-2025-0220", "Research Analyst", "Fajar Nugroho", "Tidak Langsung (via Fajar)", "PKWT", false, false, "tari.kusuma@nusantaradigital.id", null, null),
      // Cross-department & cross-tenant records (MUST be filtered out!)
      DepartmentMember("emp-other-dept", tenantId, "dept-finance", "team-fin-core", "Finance Ops", "wp-jakarta-hq", "Jakarta HQ", "Reza Pratama", "RP", "NXR-2022-0088", "Payroll Specialist", "Direktur Keuangan", "Departemen Lain", "PKWTT", false, true, "reza@nusantaradigital.id", 99, 90),
      DepartmentMember("emp-foreign-tenant", "tenant-other-999", departmentId, "team-ext", "External", "wp-ext", "Other", "Akun Tenant Lain", "AT", "EXT-001", "Confidential", "Other", "Tenant Lain", "PKWTT", false, true, "other@other.id", 80, 50),
    )

  private val unitNodes =
    listOf(
      DepartmentUnitNode("u-dept", tenantId, departmentId, null, "Produk & Desain", "Departemen", "Rendra Wijaya", 8, 2),
      DepartmentUnitNode("u-core", tenantId, departmentId, "u-dept", "Design Core", "Subdepartemen", "Siti Rahmawati", 4, 1),
      DepartmentUnitNode("u-uxr", tenantId, departmentId, "u-dept", "UX Research", "Tim", "Fajar Nugroho", 2, 1),
      DepartmentUnitNode("u-ops", tenantId, departmentId, "u-dept", "Design Ops", "Tim", "Rendra Wijaya", 2, 0),
    )

  private val kpis =
    listOf(
      DepartmentKPI("kpi-1", tenantId, departmentId, "Departemen", "Design Delivery On-Time", "Rendra Wijaya", 92.0, 88.0, "%", "Q4 2026", GoalHealthStatus.ON_TRACK, "Persentase sprint design selesai tepat waktu sesuai jadwal rilis.", true),
      DepartmentKPI("kpi-2", tenantId, departmentId, "Tim", "Design System Adoption", "Siti Rahmawati", 90.0, 84.0, "%", "Q4 2026", GoalHealthStatus.ON_TRACK, "Persentase modul aplikasi baru yang memakai token NexHR Design System.", true),
      DepartmentKPI("kpi-3", tenantId, departmentId, "Tim", "UX Usability Score", "Fajar Nugroho", 85.0, 71.0, "skor", "Q4 2026", GoalHealthStatus.AT_RISK, "Rata-rata skor usability test kuartalan pada alur inti.", true),
      DepartmentKPI("kpi-4", tenantId, departmentId, "Departemen", "Otomasi QA Visual", "Rama Putra", 100.0, null, "%", "Q4 2026", GoalHealthStatus.NOT_AVAILABLE, "Integrasi pipeline screenshot CI belum terhubung.", false),
    )

  private val objectives =
    mutableListOf(
      DepartmentObjective(
        id = "obj-1",
        tenantId = tenantId,
        departmentId = departmentId,
        title = "Menyatukan Standar UI Multi-Role NexHR",
        ownerName = "Rendra Wijaya",
        periodLabel = "Q4 2026",
        alignment = GoalAlignmentLevel.DEPARTMENT,
        parentGoalTitle = "Perusahaan: Akselerasi Kesiapan SaaS Enterprise Q4",
        status = GoalHealthStatus.ON_TRACK,
        keyResults =
          listOf(
            KeyResult("kr-1", "Migrasi komponen Design System Employee & Supervisor", "Siti Rahmawati", 100.0, 92.0, "%", "26 Des 2026"),
            KeyResult("kr-2", "Cakupan audit aksesibilitas 48dp touch target", "Rama Putra", 100.0, 85.0, "%", "24 Des 2026"),
          ),
        indicatorNote = "Sumber data: Pelaporan manual sprint pratinjau (belum sinkron otomatis Jira/Git).",
        auditHistory = listOf(GoalAuditEntry("aud-1", "Siti Rahmawati", "Memperbarui KR migrasi dari 80% ke 92%", "26 Des 2026 • 15:10")),
        isDataSourceIntegrated = false,
      ),
      DepartmentObjective(
        id = "obj-2",
        tenantId = tenantId,
        departmentId = departmentId,
        title = "Meningkatkan Kualitas Riset Pengguna Cabang",
        ownerName = "Fajar Nugroho",
        periodLabel = "Q4 2026",
        alignment = GoalAlignmentLevel.TEAM,
        parentGoalTitle = "Departemen: Pengalaman Pengguna Kelas Enterprise",
        status = GoalHealthStatus.AT_RISK,
        keyResults =
          listOf(
            KeyResult("kr-3", "Sesi wawancara pelanggan multi-cabang", "Fajar Nugroho", 20.0, 12.0, "sesi", "22 Des 2026"),
            KeyResult("kr-4", "Dokumentasi temuan prioritas tinggi", "Fajar Nugroho", 10.0, 7.0, "dok", "20 Des 2026"),
          ),
        indicatorNote = "Progress memerlukan validasi koordinator riset.",
        isDataSourceIntegrated = false,
      ),
    )

  private val reviews =
    mutableListOf(
      PerformanceReview("rev-1", tenantId, departmentId, "emp-sup-siti", "Siti Rahmawati", "Design Supervisor", "Siklus Tahunan 2026", ReviewStatus.MANAGER_REVIEW, "Berhasil memimpin rilis UI-01 & UI-02 tepat waktu.", null, 88, null, "2025: Melebihi Ekspektasi"),
      PerformanceReview("rev-2", tenantId, departmentId, "emp-0204", "Fajar Nugroho", "UX Researcher Lead", "Siklus Tahunan 2026", ReviewStatus.SELF_ASSESSMENT, "Sedang merampungkan laporan wawancara Q4.", null, 86, null, "2025: Sesuai Ekspektasi"),
      PerformanceReview("rev-3", tenantId, departmentId, "emp-0209", "Rama Putra", "UI Engineer", "Siklus Tahunan 2026", ReviewStatus.COMPLETED, "Cakupan UI testing meningkat signifikan.", "Konsisten dan teliti dalam eksekusi komponen.", 72, "Perlu penguatan estimasi kapasitas sprint.", "2025: Sesuai Ekspektasi"),
      // Out-of-scope review (must be filtered out)
      PerformanceReview("rev-other-dept", tenantId, "dept-finance", "emp-other-dept", "Reza Pratama", "Payroll Specialist", "Siklus Tahunan 2026", ReviewStatus.COMPLETED, "Rahasia", "Rahasia", 90, "Rahasia", "Rahasia", isInManagerScope = false),
    )

  private val requisitions =
    mutableListOf(
      HeadcountRequisition("req-1", tenantId, departmentId, "Produk & Desain", "Senior UX Researcher", 1, "Menutup celah riset cabang Bandung & Surabaya untuk ekspansi Q1 2027.", RequisitionPriority.HIGH, "2027-02-15", 18000000L, RequisitionStatus.PENDING_APPROVAL, "Rendra Wijaya", "22 Des 2026", "Tahap 1/2 • Menunggu Persetujuan"),
      HeadcountRequisition("req-2", tenantId, departmentId, "Produk & Desain", "Product Designer (Design System)", 1, "Mendukung kebutuhan skalabilitas komponen lintas 11 peran.", RequisitionPriority.MEDIUM, "2027-03-01", 15000000L, RequisitionStatus.IN_RECRUITMENT, "Rendra Wijaya", "10 Des 2026", "Screening HR • 4 kandidat"),
    )

  private val approvals =
    mutableListOf(
      ManagerApproval("mapr-1", tenantId, departmentId, "emp-0204", "Fajar Nugroho", ManagerApprovalCategory.REQUISITION, "Requisition • Senior UX Researcher", "Pengajuan 1 posisi baru untuk tim UX Research (Bandung Hub).", "Target: 15 Feb 2027", ApprovalDecisionStatus.PENDING, "Langkah 1/2 • Tinjauan Manager", ManagerPermissions.RECRUITMENT_REQUISITION_APPROVE, steps = listOf(ApprovalStepRecord(1, "Rendra Wijaya", "Dept Manager", "Menunggu"), ApprovalStepRecord(2, "Dina Aulia", "HR Manager", "Berikutnya"))),
      ManagerApproval("mapr-2", tenantId, departmentId, "emp-sup-siti", "Siti Rahmawati", ManagerApprovalCategory.DEPARTMENT_TARGET, "Penyesuaian Target • Design System Adoption", "Revisi target adopsi kuartal berjalan dari 90% ke 92%.", "Q4 2026", ApprovalDecisionStatus.ACTION_REQUIRED, "Langkah 1/1 • Persetujuan Manager", ManagerPermissions.PERFORMANCE_GOAL_MANAGE),
      ManagerApproval("mapr-3", tenantId, departmentId, "emp-0201", "Nadya Putri", ManagerApprovalCategory.CROSS_TEAM_OPERATIONAL, "Cuti Lintas Tim • Nadya Putri", "Pengajuan cuti 4 hari kerja yang bersinggungan dengan jadwal rilis.", "12–15 Jan 2027", ApprovalDecisionStatus.PENDING, "Langkah 2/2 • Eskalasi Manager", ManagerPermissions.APPROVAL_ACTION),
    )

  override suspend fun getDashboard(context: ManagerContext, periodLabel: String): Result<ManagerDashboard> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.DEPARTMENT_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin department.view diperlukan."))
      }
      val scoped = ManagerAnalyticsRules.filterMembersInScope(allMembers, context)
      val (total, active, fte) = ManagerAnalyticsRules.computeHeadcountBreakdown(scoped)
      val attRate = ManagerAnalyticsRules.calculateAttendanceRatePercent(presentDays = 148, lateDays = 12, scheduledWorkDays = 172)
      val turnover = ManagerAnalyticsRules.calculateTurnoverRatePercent(separations = 1, openingActiveHeadcount = 8, closingActiveHeadcount = active)
      val goalAvg = ManagerAnalyticsRules.calculateGoalAchievementPercent(objectives.filter { it.tenantId == context.tenantId && it.departmentId in context.scopedDepartmentIds })
      val openReqs = requisitions.count { it.tenantId == context.tenantId && it.departmentId in context.scopedDepartmentIds && it.status in listOf(RequisitionStatus.PENDING_APPROVAL, RequisitionStatus.APPROVED, RequisitionStatus.IN_RECRUITMENT) }
      val pendingDecisions = approvals.filter { it.tenantId == context.tenantId && it.departmentId in context.scopedDepartmentIds && it.isActionable }
      val teamDist = scoped.groupBy { it.teamName }.map { it.key to it.value.size }.sortedByDescending { it.second }
      val branchDist = scoped.groupBy { it.branchName }.map { it.key to it.value.size }.sortedByDescending { it.second }

      val kpisList =
        listOf(
          ManagerKpiCardModel("kpi_total", "Total Headcount", "$total", periodLabel, ManagerAnalyticsRules.HEADCOUNT_DEFINITION, "+1 vs Q3", true),
          ManagerKpiCardModel("kpi_active", "Active Employees", "$active", periodLabel, "Karyawan berstatus aktif bekerja (FTE pratinjau: ${"%.1f".format(fte)}).", "1 non-aktif sementara", null),
          ManagerKpiCardModel("kpi_att", "Attendance Rate", attRate?.let { "$it%" } ?: "Not Available", periodLabel, ManagerAnalyticsRules.ATTENDANCE_RATE_DEFINITION, "+1,2% vs Q3", true, attRate != null),
          ManagerKpiCardModel("kpi_turn", "Turnover Rate", turnover?.let { "$it%" } ?: "Not Available", periodLabel, ManagerAnalyticsRules.TURNOVER_RATE_DEFINITION, "Stabil", true, turnover != null),
          ManagerKpiCardModel("kpi_goal", "Goal Achievement", goalAvg?.let { "$it%" } ?: "Not Available", periodLabel, ManagerAnalyticsRules.GOAL_ACHIEVEMENT_DEFINITION, "Sumber manual", null, goalAvg != null),
          ManagerKpiCardModel("kpi_req", "Open Requisitions", "$openReqs", periodLabel, "Jumlah permintaan posisi baru yang sedang diproses atau menunggu persetujuan.", "2 posisi prioritas", false),
        )

      val alerts =
        listOf(
          DepartmentAlert("ma-1", "Skor UX Usability Berisiko", "Realisasi 71/85 pada kuartal berjalan (kurang 14 poin).", AlertSeverity.WARNING, "KPI: kpi-3 (Pratinjau Lokal)", ManagerAlertTarget.PERFORMANCE),
          DepartmentAlert("ma-2", "2 Posisi Kosong Belum Terisi", "1 Senior UX Researcher & 1 Product Designer (Design System).", AlertSeverity.CRITICAL, "Workforce Plan Q4 2026", ManagerAlertTarget.WORKFORCE),
          DepartmentAlert("ma-3", "${pendingDecisions.size} Keputusan Menunggu Manager", "Requisition, target departemen, dan eskalasi lintas tim.", AlertSeverity.INFORMATIONAL, "Approval Engine Bersama", ManagerAlertTarget.APPROVALS),
        )

      val plan = buildPlan(active)
      val capacityPct = ManagerAnalyticsRules.calculateWorkforceCapacityPercent(active, plan.plannedHeadcount)

      Result.success(
        ManagerDashboard(
          operationalPeriodLabel = periodLabel,
          dataSourceLabel = "Pratinjau Lokal (menunggu Supabase live)",
          lastUpdatedLabel = "Diperbarui baru saja • Data Pratinjau",
          kpis = kpisList,
          departmentSummary =
            DepartmentSummary(
              departmentId = context.departmentId,
              departmentName = context.departmentName,
              headName = context.managerName,
              totalHeadcount = total,
              activeEmployees = active,
              fteCount = fte,
              teamCount = teamDist.size,
              branchCount = branchDist.size,
              vacantPositions = 2,
              workforceStatusLabel = "Kapasitas Ketat (${capacityPct ?: 0}%)",
              teamDistribution = teamDist,
              branchDistribution = branchDist,
            ),
          performanceOverview =
            PerformanceOverviewSummary(
              periodLabel = periodLabel,
              kpiProgressPercent = 84,
              okrProgressPercent = goalAvg,
              goalsAchievedCount = objectives.count { it.status == GoalHealthStatus.ACHIEVED },
              goalsAtRiskCount = objectives.count { it.status == GoalHealthStatus.AT_RISK || it.status == GoalHealthStatus.BEHIND },
              pendingReviewsCount = reviews.count { it.tenantId == context.tenantId && it.departmentId in context.scopedDepartmentIds && it.status != ReviewStatus.COMPLETED },
              sourceNote = "Sebagian indikator belum tersinkronisasi otomatis (pratinjau lokal).",
            ),
          workforceOverview =
            WorkforceOverviewSummary(
              activeHeadcount = active,
              plannedHeadcount = plan.plannedHeadcount,
              staffingGap = plan.staffingGap,
              openRequisitions = openReqs,
              capacityUtilizationPercent = capacityPct,
              shortageRiskLabel = if (plan.staffingGap > 0) "Risiko Kekurangan Sedang" else "Terkendali",
            ),
          alerts = alerts,
          pendingDecisions = pendingDecisions,
          isPreviewData = true,
        )
      )
    }

  override suspend fun getStructure(context: ManagerContext): Result<DepartmentStructure> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.DEPARTMENT_STRUCTURE_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin department.structure.view diperlukan."))
      }
      Result.success(
        DepartmentStructure(
          departmentId = context.departmentId,
          departmentName = context.departmentName,
          nodes = unitNodes.filter { it.tenantId == context.tenantId && it.departmentId in context.scopedDepartmentIds },
          vacantPositions = listOf("Senior UX Researcher — Bandung Hub", "Product Designer (Design System) — Jakarta HQ"),
          isReadOnly = !ManagerAnalyticsRules.canManageStructure(context),
        )
      )
    }

  override suspend fun searchMembers(
    context: ManagerContext,
    query: String,
    teamFilter: String?,
    branchFilter: String?,
    page: Int,
    pageSize: Int,
  ): Result<ManagerMemberPageResult> =
    mutex.withLock {
      val scoped = ManagerAnalyticsRules.filterMembersInScope(allMembers, context)
      val teams = scoped.map { it.teamName }.distinct().sorted()
      val branches = scoped.map { it.branchName }.distinct().sorted()
      val q = query.trim().lowercase()
      val filtered =
        scoped.filter { m ->
          (teamFilter == null || m.teamName == teamFilter) &&
            (branchFilter == null || m.branchName == branchFilter) &&
            (q.isEmpty() || m.fullName.lowercase().contains(q) || m.positionName.lowercase().contains(q) || m.employeeCode.lowercase().contains(q))
        }
      val to = ((page + 1) * pageSize).coerceAtMost(filtered.size)
      Result.success(
        ManagerMemberPageResult(
          items = filtered.subList(0, to),
          totalCount = filtered.size,
          hasMore = to < filtered.size,
          availableTeams = teams,
          availableBranches = branches,
        )
      )
    }

  override suspend fun getKpis(context: ManagerContext): Result<List<DepartmentKPI>> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.PERFORMANCE_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin performance.view diperlukan."))
      }
      Result.success(kpis.filter { it.tenantId == context.tenantId && it.departmentId in context.scopedDepartmentIds })
    }

  override suspend fun getObjectives(context: ManagerContext): Result<List<DepartmentObjective>> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.PERFORMANCE_GOAL_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin performance.goal.view diperlukan."))
      }
      Result.success(objectives.filter { it.tenantId == context.tenantId && it.departmentId in context.scopedDepartmentIds })
    }

  override suspend fun updateObjectiveKeyResult(
    context: ManagerContext,
    objectiveId: String,
    keyResultId: String,
    newValue: Double,
    note: String,
  ): Result<DepartmentObjective> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.PERFORMANCE_GOAL_MANAGE)) {
        return Result.failure(SecurityException("Akses ditolak: izin performance.goal.manage diperlukan."))
      }
      val idx = objectives.indexOfFirst { it.id == objectiveId && it.tenantId == context.tenantId && it.departmentId in context.scopedDepartmentIds }
      if (idx < 0) return Result.failure(IllegalArgumentException("Target tidak ditemukan dalam cakupan departemen."))
      val obj = objectives[idx]
      val updatedKrs =
        obj.keyResults.map { kr ->
          if (kr.id == keyResultId) kr.copy(currentValue = newValue.coerceIn(0.0, kr.targetValue), lastUpdatedLabel = "Baru saja (Pratinjau)")
          else kr
        }
      val updated =
        obj.copy(
          keyResults = updatedKrs,
          auditHistory =
            listOf(GoalAuditEntry("aud-${System.currentTimeMillis()}", context.managerName, note.ifBlank { "Pembaruan progress KR ke $newValue" }, "Baru saja")) +
              obj.auditHistory,
        )
      objectives[idx] = updated
      Result.success(updated)
    }

  override suspend fun createObjective(
    context: ManagerContext,
    title: String,
    ownerName: String,
    periodLabel: String,
    alignment: GoalAlignmentLevel,
    indicatorNote: String,
  ): Result<DepartmentObjective> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.PERFORMANCE_GOAL_MANAGE)) {
        return Result.failure(SecurityException("Akses ditolak: izin performance.goal.manage diperlukan."))
      }
      if (title.trim().length < 5) return Result.failure(IllegalArgumentException("Judul objective minimal 5 karakter."))
      val created =
        DepartmentObjective(
          id = "obj-${System.currentTimeMillis()}",
          tenantId = context.tenantId,
          departmentId = context.departmentId,
          title = title.trim(),
          ownerName = ownerName.ifBlank { context.managerName },
          periodLabel = periodLabel,
          alignment = alignment,
          parentGoalTitle = "Departemen: ${context.departmentName}",
          status = GoalHealthStatus.ON_TRACK,
          keyResults = listOf(KeyResult("kr-${System.currentTimeMillis()}", "Indikator utama", ownerName.ifBlank { context.managerName }, 100.0, 0.0, "%", "Baru saja")),
          indicatorNote = indicatorNote.ifBlank { "Menunggu sinkronisasi server Supabase." },
          auditHistory = listOf(GoalAuditEntry("aud-${System.currentTimeMillis()}", context.managerName, "Membuat target baru", "Baru saja")),
          isDataSourceIntegrated = false,
        )
      objectives.add(0, created)
      Result.success(created)
    }

  override suspend fun getReviews(context: ManagerContext): Result<List<PerformanceReview>> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.PERFORMANCE_REVIEW_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin performance.review.view diperlukan."))
      }
      Result.success(reviews.filter { ManagerAnalyticsRules.canAccessConfidentialReview(it, context) })
    }

  override suspend fun submitManagerReview(
    context: ManagerContext,
    reviewId: String,
    assessmentNote: String,
    feedbackSummary: String,
  ): Result<PerformanceReview> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.PERFORMANCE_REVIEW_MANAGE)) {
        return Result.failure(SecurityException("Akses ditolak: izin performance.review.manage diperlukan."))
      }
      val idx = reviews.indexOfFirst { it.id == reviewId && ManagerAnalyticsRules.canAccessConfidentialReview(it, context) }
      if (idx < 0) return Result.failure(SecurityException("Review di luar cakupan departemen."))
      val updated =
        reviews[idx].copy(
          managerAssessmentNote = assessmentNote.trim(),
          feedbackSummary = feedbackSummary.trim(),
          status = ReviewStatus.PENDING_CALIBRATION,
        )
      reviews[idx] = updated
      Result.success(updated)
    }

  override suspend fun getWorkforcePlan(context: ManagerContext): Result<WorkforcePlan> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.WORKFORCE_PLANNING_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin workforce.planning.view diperlukan."))
      }
      val active = ManagerAnalyticsRules.filterMembersInScope(allMembers, context).count { it.isActive }
      Result.success(buildPlan(active))
    }

  override suspend fun getStaffingGaps(context: ManagerContext): Result<List<StaffingGap>> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.WORKFORCE_PLANNING_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin workforce.planning.view diperlukan."))
      }
      Result.success(
        listOf(
          StaffingGap("sg-1", "Senior UX Researcher", "UX Research", 2, 1, RequisitionPriority.HIGH, "Beban riset multi-cabang meningkat 35%."),
          StaffingGap("sg-2", "Product Designer (Design System)", "Design Core", 4, 3, RequisitionPriority.MEDIUM, "Backlog komponen lintas role bertambah."),
          StaffingGap("sg-3", "Design Ops Specialist", "Design Ops", 2, 2, RequisitionPriority.LOW, "Kapasitas seimbang."),
        )
      )
    }

  override suspend fun getRequisitions(context: ManagerContext): Result<List<HeadcountRequisition>> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.RECRUITMENT_REQUISITION_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin recruitment.requisition.view diperlukan."))
      }
      val showBudget = ManagerAnalyticsRules.canViewDepartmentBudget(context)
      Result.success(
        requisitions
          .filter { it.tenantId == context.tenantId && it.departmentId in context.scopedDepartmentIds }
          .map { if (showBudget) it else it.copy(estimatedMonthlyBudgetIdr = null) }
      )
    }

  override suspend fun createRequisition(
    context: ManagerContext,
    positionTitle: String,
    requestedCount: Int,
    justification: String,
    priority: RequisitionPriority,
    targetFulfillmentDate: String,
  ): Result<HeadcountRequisition> =
    mutex.withLock {
      val err = ManagerAnalyticsRules.validateRequisition(positionTitle, requestedCount, justification, targetFulfillmentDate, context)
      if (err != null) return Result.failure(IllegalArgumentException(err))
      val created =
        HeadcountRequisition(
          id = "req-${System.currentTimeMillis()}",
          tenantId = context.tenantId,
          departmentId = context.departmentId,
          departmentName = context.departmentName,
          positionTitle = positionTitle,
          requestedCount = requestedCount,
          justification = justification,
          priority = priority,
          targetFulfillmentDate = targetFulfillmentDate,
          estimatedMonthlyBudgetIdr = null,
          status = RequisitionStatus.PENDING_APPROVAL,
          createdByName = context.managerName,
          createdAtLabel = "Baru saja (Pratinjau)",
          fulfillmentProgressLabel = "Menunggu persetujuan & proses HR (tidak membuat karyawan aktif langsung)",
        )
      requisitions.add(0, created)
      Result.success(created)
    }

  override suspend fun getMetrics(context: ManagerContext, periodLabel: String): Result<List<DepartmentMetric>> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.ANALYTICS_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin analytics.view diperlukan."))
      }
      Result.success(
        listOf(
          DepartmentMetric(
            id = "m_headcount",
            title = "Tren Headcount Departemen",
            unit = "orang",
            periodRangeLabel = "Jul–Des 2026",
            definition = ManagerAnalyticsRules.HEADCOUNT_DEFINITION,
            dataSource = "Pratinjau Lokal (menunggu agregasi Supabase)",
            points = listOf(DepartmentMetricPoint("Jul", 6.0), DepartmentMetricPoint("Agu", 7.0), DepartmentMetricPoint("Sep", 7.0), DepartmentMetricPoint("Okt", 7.0), DepartmentMetricPoint("Nov", 8.0), DepartmentMetricPoint("Des", 8.0)),
          ),
          DepartmentMetric(
            id = "m_attendance",
            title = "Tren Tingkat Kehadiran",
            unit = "%",
            periodRangeLabel = "Jul–Des 2026",
            definition = ManagerAnalyticsRules.ATTENDANCE_RATE_DEFINITION,
            dataSource = "Pratinjau Lokal (attendance_records)",
            points = listOf(DepartmentMetricPoint("Jul", 92.0), DepartmentMetricPoint("Agu", 90.5), DepartmentMetricPoint("Sep", 93.0), DepartmentMetricPoint("Okt", 91.8), DepartmentMetricPoint("Nov", 92.5), DepartmentMetricPoint("Des", 93.0)),
          ),
          DepartmentMetric(
            id = "m_absence",
            title = "Tren Ketidakhadiran & Lembur",
            unit = "jam",
            periodRangeLabel = "Jul–Des 2026",
            definition = "Total jam lembur yang disetujui dalam cakupan departemen per bulan (tanpa nominal gaji).",
            dataSource = "Pratinjau Lokal (overtime_requests)",
            points = listOf(DepartmentMetricPoint("Jul", 18.0), DepartmentMetricPoint("Agu", 24.0), DepartmentMetricPoint("Sep", 21.0), DepartmentMetricPoint("Okt", 28.0), DepartmentMetricPoint("Nov", 26.0), DepartmentMetricPoint("Des", 22.0)),
          ),
          DepartmentMetric(
            id = "m_turnover",
            title = "Tren Turnover",
            unit = "%",
            periodRangeLabel = "Jul–Des 2026",
            definition = ManagerAnalyticsRules.TURNOVER_RATE_DEFINITION,
            dataSource = "Pratinjau Lokal (data pemisahan terbatas)",
            points = listOf(DepartmentMetricPoint("Jul", 0.0), DepartmentMetricPoint("Agu", 0.0), DepartmentMetricPoint("Sep", 0.0), DepartmentMetricPoint("Okt", 0.0), DepartmentMetricPoint("Nov", 13.3), DepartmentMetricPoint("Des", 0.0)),
          ),
          DepartmentMetric(
            id = "m_productivity",
            title = "Indeks Produktivitas",
            unit = "skor",
            periodRangeLabel = "Jul–Des 2026",
            definition = "Integrasi sumber produktivitas (Jira/Linear/Delivery velocity) belum tersedia.",
            dataSource = "Not Available — menunggu integrasi sumber data",
            points = emptyList(),
            isAvailable = false,
          ),
        )
      )
    }

  override suspend fun getForecast(context: ManagerContext): Result<WorkforceForecast> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.WORKFORCE_FORECAST_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin workforce.forecast.view diperlukan."))
      }
      Result.success(
        WorkforceForecast(
          periodLabel = "Q1 2027 (Jan–Mar)",
          currentHeadcount = 7,
          projectedDemand = 10,
          projectedAttrition = 1,
          recommendedHiring = 2,
          confidenceLabel = "Estimasi Pratinjau (Rendah)",
          methodologyNote = "Dihitung dari kebutuhan roadmap Q1 2027 dikurangi pipeline rekrutmen aktif yang telah disetujui.",
        )
      )
    }

  override suspend fun getApprovals(context: ManagerContext): Result<List<ManagerApproval>> =
    mutex.withLock {
      if (!context.hasPermission(ManagerPermissions.APPROVAL_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin approval.view diperlukan."))
      }
      Result.success(approvals.filter { it.tenantId == context.tenantId && it.departmentId in context.scopedDepartmentIds })
    }

  override suspend fun decideApproval(
    context: ManagerContext,
    approvalId: String,
    action: ApprovalActionType,
    note: String,
  ): Result<ManagerApproval> =
    mutex.withLock {
      val idx = approvals.indexOfFirst { it.id == approvalId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Pengajuan tidak ditemukan."))
      val current = approvals[idx]
      val err = ManagerAnalyticsRules.validateManagerApprovalAction(current, action, context, processedApprovalIds)
      if (err != null) return Result.failure(SecurityException(err))

      val nextStatus =
        when (action) {
          ApprovalActionType.APPROVE -> ApprovalDecisionStatus.APPROVED
          ApprovalActionType.REJECT -> ApprovalDecisionStatus.REJECTED
          ApprovalActionType.REQUEST_INFO -> ApprovalDecisionStatus.ACTION_REQUIRED
        }
      val updated = current.copy(status = nextStatus, currentStepLabel = "Selesai • ${nextStatus.label} (Pratinjau)")
      approvals[idx] = updated
      if (action != ApprovalActionType.REQUEST_INFO) processedApprovalIds.add(approvalId)
      Result.success(updated)
    }

  private fun buildPlan(active: Int) =
    WorkforcePlan(
      id = "wp-2026-q4",
      tenantId = tenantId,
      departmentId = departmentId,
      periodLabel = "Q4 2026 – Q1 2027",
      currentActiveHeadcount = active,
      plannedHeadcount = 10,
      projectedAttrition = 1,
      approvedInPipeline = 1,
      capacityNote = "Kapasitas saat ini ketat pada UX Research & Design System. Diperlukan 2 posisi tambahan agar target rilis Q1 2027 terjaga.",
    )
}
