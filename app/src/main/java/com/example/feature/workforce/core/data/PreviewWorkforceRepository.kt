package com.example.feature.workforce.core.data

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.workforce.core.domain.AttendanceEventRecord
import com.example.feature.workforce.core.domain.DataNature
import com.example.feature.workforce.core.domain.EmployeeSkillRecord
import com.example.feature.workforce.core.domain.EmploymentRecordSnapshot
import com.example.feature.workforce.core.domain.ForecastHorizon
import com.example.feature.workforce.core.domain.ForecastMethod
import com.example.feature.workforce.core.domain.HistoricalMetricPoint
import com.example.feature.workforce.core.domain.LaborCostSnapshot
import com.example.feature.workforce.core.domain.OvertimeRecordEntry
import com.example.feature.workforce.core.domain.ReportingGranularity
import com.example.feature.workforce.core.domain.RoleSkillRequirement
import com.example.feature.workforce.core.domain.SkillVerificationType
import com.example.feature.workforce.core.domain.WorkforceAnalyticsEngine
import com.example.feature.workforce.core.domain.WorkforceAuditRecord
import com.example.feature.workforce.core.domain.WorkforceBundle
import com.example.feature.workforce.core.domain.WorkforceCapacityPlan
import com.example.feature.workforce.core.domain.WorkforceContext
import com.example.feature.workforce.core.domain.WorkforcePermissions
import com.example.feature.workforce.core.domain.WorkforceRepository
import com.example.feature.workforce.core.domain.WorkforceScenarioInput
import com.example.feature.workforce.core.domain.WorkforceScenarioResult
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local deterministic preview repository for Phase 09C Workforce Intelligence.
 * Enforces tenant isolation, department/team scope, privacy small-group suppression,
 * and aggregate-only labor cost visibility linked conceptually to Phase 09B snapshots.
 */
class PreviewWorkforceRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
) : WorkforceRepository {

  private val mutex = Mutex()
  private val scenarios = mutableListOf<WorkforceScenarioResult>()
  private val auditLog = mutableListOf<WorkforceAuditRecord>()
  private var scenarioSeq = 1

  private val employmentRecords =
    buildList {
      // Produk & Desain (6 active + 1 duplicate transfer record to test dedupe + 1 resigned)
      repeat(5) { i ->
        add(EmploymentRecordSnapshot(tenantId, "emp-pd-$i", "dept-product-design", "Produk & Desain", "wp-jakarta-hq", "Jakarta HQ", if (i == 4) "PKWT" else "PKWTT", if (i == 0) "Product Lead" else "Product Designer", if (i == 4) BigDecimal("0.5") else BigDecimal("1.0"), "ACTIVE", hireDateIso = "2024-02-01", effectiveDateIso = "2026-06-01", tenureMonths = 20 + i * 6))
      }
      // Transfer duplicate for emp-pd-0 (must NOT double count!)
      add(EmploymentRecordSnapshot(tenantId, "emp-pd-0", "dept-engineering", "Engineering", "wp-jakarta-hq", "Jakarta HQ", "PKWTT", "Engineer", BigDecimal("1.0"), "ACTIVE", hireDateIso = "2024-02-01", effectiveDateIso = "2025-01-01", tenureMonths = 20, hasInternalTransfer = true))
      add(EmploymentRecordSnapshot(tenantId, "emp-pd-leave", "dept-product-design", "Produk & Desain", "wp-jakarta-hq", "Jakarta HQ", "PKWTT", "UX Researcher", BigDecimal("1.0"), "ON_LEAVE", hireDateIso = "2025-03-01", effectiveDateIso = "2026-12-01", tenureMonths = 21))
      add(EmploymentRecordSnapshot(tenantId, "emp-pd-res", "dept-product-design", "Produk & Desain", "wp-jakarta-hq", "Jakarta HQ", "PKWTT", "UI Designer", BigDecimal("1.0"), "RESIGNED", isVoluntarySeparation = true, separationReason = "Kesempatan karier", hireDateIso = "2025-01-01", separationDateIso = "2026-11-30", effectiveDateIso = "2026-11-30", tenureMonths = 22))

      // Engineering (8 active + 1 new hire + 1 resigned)
      repeat(7) { i ->
        add(EmploymentRecordSnapshot(tenantId, "emp-eng-$i", "dept-engineering", "Engineering", "wp-jakarta-hq", "Jakarta HQ", "PKWTT", "Software Engineer", BigDecimal("1.0"), "ACTIVE", hireDateIso = "2023-05-01", effectiveDateIso = "2026-05-01", tenureMonths = 36 + i * 4))
      }
      add(EmploymentRecordSnapshot(tenantId, "emp-eng-new", "dept-engineering", "Engineering", "wp-bandung-hub", "Bandung Hub", "PKWT", "QA Engineer", BigDecimal("1.0"), "ACTIVE", hireDateIso = "2026-12-02", effectiveDateIso = "2026-12-02", tenureMonths = 0))
      add(EmploymentRecordSnapshot(tenantId, "emp-eng-res", "dept-engineering", "Engineering", "wp-jakarta-hq", "Jakarta HQ", "PKWTT", "Backend Engineer", BigDecimal("1.0"), "RESIGNED", isVoluntarySeparation = true, separationReason = "Relokasi", hireDateIso = "2024-06-01", separationDateIso = "2026-12-10", effectiveDateIso = "2026-12-10", tenureMonths = 30))

      // Operasional Bandung (3 active -> < 5 small-group suppression demo!)
      repeat(3) { i ->
        add(EmploymentRecordSnapshot(tenantId, "emp-ops-$i", "dept-operations", "Operasional", "wp-bandung-hub", "Bandung Hub", "PKWT", "Ops Specialist", BigDecimal("1.0"), "ACTIVE", hireDateIso = "2025-08-01", effectiveDateIso = "2026-08-01", tenureMonths = 16))
      }
      add(EmploymentRecordSnapshot(tenantId, "emp-ops-term", "dept-operations", "Operasional", "wp-bandung-hub", "Bandung Hub", "PKWT", "Ops Staff", BigDecimal("1.0"), "TERMINATED", isVoluntarySeparation = false, separationReason = "Akhir masa kontrak", hireDateIso = "2025-11-01", separationDateIso = "2026-11-30", effectiveDateIso = "2026-11-30", tenureMonths = 12))

      // Cross-tenant record (must NEVER leak)
      add(EmploymentRecordSnapshot("tenant-other-999", "emp-other-1", "dept-other", "Other", "wp-other", "Other Branch", "PKWTT", "Other Role", BigDecimal("1.0"), "ACTIVE", hireDateIso = "2025-01-01", effectiveDateIso = "2026-01-01", tenureMonths = 24))
    }

  private val attendanceEvents =
    buildList {
      // Sample December events including overnight, holiday, approved leave, unplanned absence, and missing sync
      listOf("emp-pd-0", "emp-pd-1", "emp-pd-2", "emp-pd-3", "emp-pd-4").forEach { id ->
        add(AttendanceEventRecord(tenantId, id, "dept-product-design", "wp-jakarta-hq", "2026-12-15", "PRESENT"))
        add(AttendanceEventRecord(tenantId, id, "dept-product-design", "wp-jakarta-hq", "2026-12-15", "PRESENT")) // duplicate must dedupe
        add(AttendanceEventRecord(tenantId, id, "dept-product-design", "wp-jakarta-hq", "2026-12-16", if (id == "emp-pd-2") "LATE" else "PRESENT"))
        add(AttendanceEventRecord(tenantId, id, "dept-product-design", "wp-jakarta-hq", "2026-12-17", if (id == "emp-pd-3") "MISSING_SYNC" else "PRESENT"))
      }
      add(AttendanceEventRecord(tenantId, "emp-pd-leave", "dept-product-design", "wp-jakarta-hq", "2026-12-16", "APPROVED_LEAVE"))
      add(AttendanceEventRecord(tenantId, "emp-pd-0", "dept-product-design", "wp-jakarta-hq", "2026-12-25", "HOLIDAY", isScheduledDay = false))

      listOf("emp-eng-0", "emp-eng-1", "emp-eng-2").forEach { id ->
        add(AttendanceEventRecord(tenantId, id, "dept-engineering", "wp-jakarta-hq", "2026-12-16", "PRESENT", isOvernightShift = (id == "emp-eng-2")))
        add(AttendanceEventRecord(tenantId, id, "dept-engineering", "wp-jakarta-hq", "2026-12-17", if (id == "emp-eng-1") "UNPLANNED_ABSENCE" else "PRESENT", wasCorrected = (id == "emp-eng-0")))
      }
      add(AttendanceEventRecord(tenantId, "emp-ops-0", "dept-operations", "wp-bandung-hub", "2026-12-16", "PRESENT", isOvernightShift = true))
      add(AttendanceEventRecord(tenantId, "emp-ops-1", "dept-operations", "wp-bandung-hub", "2026-12-16", "MISSING_SYNC"))
    }

  private val overtimeEntries =
    listOf(
      OvertimeRecordEntry(tenantId, "emp-eng-0", "dept-engineering", "Engineering", "wp-jakarta-hq", "Jakarta HQ", "Teknis", BigDecimal("18"), true, BigDecimal("1850000")),
      OvertimeRecordEntry(tenantId, "emp-eng-1", "dept-engineering", "Engineering", "wp-jakarta-hq", "Jakarta HQ", "Teknis", BigDecimal("6"), true, BigDecimal("620000")),
      OvertimeRecordEntry(tenantId, "emp-eng-2", "dept-engineering", "Engineering", "wp-jakarta-hq", "Jakarta HQ", "Teknis", BigDecimal("12"), false, BigDecimal("1200000")),
      OvertimeRecordEntry(tenantId, "emp-pd-0", "dept-product-design", "Produk & Desain", "wp-jakarta-hq", "Jakarta HQ", "Produk", BigDecimal("5"), true, BigDecimal("540000")),
      OvertimeRecordEntry(tenantId, "emp-ops-0", "dept-operations", "Operasional", "wp-bandung-hub", "Bandung Hub", "Operasional", BigDecimal("10"), true, BigDecimal("760000")),
    )

  private val capacityPlans =
    listOf(
      WorkforceCapacityPlan("cap-pd", "Produk & Desain", "Jakarta HQ", "Q1 2027", BigDecimal("5.50"), BigDecimal("6.50"), BigDecimal("6.00"), BigDecimal("-1.00"), BigDecimal("92.0"), "Asumsi manual berdasarkan roadmap 2 produk baru", true, "Permintaan desain naik 15%"),
      WorkforceCapacityPlan("cap-eng", "Engineering", "Jakarta HQ", "Q1 2027", BigDecimal("8.00"), BigDecimal("9.50"), BigDecimal("9.00"), BigDecimal("-1.50"), BigDecimal("89.0"), "Berdasarkan backlog proyek & rilis kuartal", true, "Kebutuhan dukungan rilis mobile & API"),
      WorkforceCapacityPlan("cap-ops", "Operasional", "Bandung Hub", "Q1 2027", BigDecimal("3.00"), BigDecimal("3.00"), BigDecimal("3.00"), BigDecimal("0.00"), BigDecimal("96.0"), "Shift normal 2 regu", false, "Beban stabil"),
    )

  private val headcountHistory12m =
    listOf(
      HistoricalMetricPoint("Jan 26", BigDecimal("13")),
      HistoricalMetricPoint("Feb 26", BigDecimal("13")),
      HistoricalMetricPoint("Mar 26", BigDecimal("14")),
      HistoricalMetricPoint("Apr 26", BigDecimal("14")),
      HistoricalMetricPoint("Mei 26", BigDecimal("15")),
      HistoricalMetricPoint("Jun 26", BigDecimal("15")),
      HistoricalMetricPoint("Jul 26", BigDecimal("15")),
      HistoricalMetricPoint("Agu 26", BigDecimal("16")),
      HistoricalMetricPoint("Sep 26", BigDecimal("16")),
      HistoricalMetricPoint("Okt 26", BigDecimal("16")),
      HistoricalMetricPoint("Nov 26", BigDecimal("17")),
      HistoricalMetricPoint("Des 26", BigDecimal("17")),
    )

  // Intentionally < 3 periods to verify honest insufficient-data message
  private val shortHistory2m =
    listOf(
      HistoricalMetricPoint("Nov 26", BigDecimal("1.2")),
      HistoricalMetricPoint("Des 26", BigDecimal("1.4")),
    )

  private val skillRequirements =
    listOf(
      RoleSkillRequirement("dept-product-design", "SK_UX_RES", "UX Research", "Produk", 3, 4),
      RoleSkillRequirement("dept-engineering", "SK_KOTLIN", "Kotlin & Compose", "Teknis", 4, 5),
      RoleSkillRequirement("dept-engineering", "SK_SEC", "Keamanan Aplikasi", "Kepatuhan", 3, 3),
    )

  private val skillRecords =
    listOf(
      EmployeeSkillRecord("emp-pd-0", "dept-product-design", "SK_UX_RES", "UX Research", "Produk", 4, SkillVerificationType.MANAGER_ASSESSED),
      EmployeeSkillRecord("emp-pd-1", "dept-product-design", "SK_UX_RES", "UX Research", "Produk", 3, SkillVerificationType.SELF_ASSESSED),
      EmployeeSkillRecord("emp-eng-0", "dept-engineering", "SK_KOTLIN", "Kotlin & Compose", "Teknis", 5, SkillVerificationType.VERIFIED_CERT, "2027-02-15", isExpiringWithin90Days = true),
      EmployeeSkillRecord("emp-eng-1", "dept-engineering", "SK_KOTLIN", "Kotlin & Compose", "Teknis", 4, SkillVerificationType.MANAGER_ASSESSED),
      EmployeeSkillRecord("emp-eng-2", "dept-engineering", "SK_KOTLIN", "Kotlin & Compose", "Teknis", 4, SkillVerificationType.TRAINING_COMPLETED),
      EmployeeSkillRecord("emp-eng-0", "dept-engineering", "SK_SEC", "Keamanan Aplikasi", "Kepatuhan", 4, SkillVerificationType.VERIFIED_CERT, "2027-08-01"),
    )

  init {
    auditLog +=
      WorkforceAuditRecord(
        id = "wfa-1",
        tenantId = tenantId,
        timestampIso = "2026-12-27T08:00:00Z",
        actorName = "Sistem Agregasi",
        roleLabel = "Engine",
        action = "SNAPSHOT_INITIALIZED",
        targetRef = "Des 2026",
        detail = "Metrik workforce agregat disiapkan menggunakan definisi terstandar (tanpa skor risiko individu).",
      )
  }

  private fun scopedEmployment(context: WorkforceContext): List<EmploymentRecordSnapshot> =
    employmentRecords.filter { rec ->
      rec.tenantId == context.tenantId &&
        (!context.isDepartmentScopedOnly || context.departmentId == null || rec.departmentId == context.departmentId)
    }

  private fun scopedAttendance(context: WorkforceContext): List<AttendanceEventRecord> =
    attendanceEvents.filter { ev ->
      ev.tenantId == context.tenantId &&
        (!context.isDepartmentScopedOnly || context.departmentId == null || ev.departmentId == context.departmentId)
    }

  private fun scopedOvertime(context: WorkforceContext): List<OvertimeRecordEntry> =
    overtimeEntries.filter { ot ->
      ot.tenantId == context.tenantId &&
        (!context.isDepartmentScopedOnly || context.departmentId == null || ot.departmentId == context.departmentId)
    }

  override suspend fun loadWorkforceIntelligence(
    context: WorkforceContext,
    granularity: ReportingGranularity,
    horizon: ForecastHorizon,
    forecastMethod: ForecastMethod,
  ): Result<WorkforceBundle> = mutex.withLock {
    if (!context.canAccessModule) {
      return Result.failure(SecurityException("Akses ditolak: Anda tidak memiliki izin melihat analitik workforce perusahaan."))
    }
    val periodLabel = "${granularity.label} • Des 2026"
    val empScope = scopedEmployment(context)
    val hc =
      if (context.hasPermission(WorkforcePermissions.HEADCOUNT_VIEW) || context.hasPermission(WorkforcePermissions.OVERVIEW_VIEW_TEAM)) {
        WorkforceAnalyticsEngine.computeHeadcount(periodLabel, empScope, approvedHeadcount = if (context.isDepartmentScopedOnly) 7 else 20, previousActiveHeadcount = if (context.isDepartmentScopedOnly) 5 else 16, avgVacancyAgingDays = 24)
      } else null

    val turnover =
      if (context.hasPermission(WorkforcePermissions.TURNOVER_VIEW) && hc != null) {
        WorkforceAnalyticsEngine.computeTurnover(periodLabel, empScope, hc.averageHeadcount, context.smallGroupMinThreshold)
      } else null

    val att =
      if (context.hasPermission(WorkforcePermissions.ATTENDANCE_VIEW)) {
        WorkforceAnalyticsEngine.computeAttendanceIntelligence(
          periodLabel = periodLabel,
          events = scopedAttendance(context),
          deptNameById = mapOf("dept-product-design" to "Produk & Desain", "dept-engineering" to "Engineering", "dept-operations" to "Operasional"),
          branchNameById = mapOf("wp-jakarta-hq" to "Jakarta HQ", "wp-bandung-hub" to "Bandung Hub"),
        )
      } else null

    val ot =
      if (context.hasPermission(WorkforcePermissions.OVERTIME_VIEW)) {
        WorkforceAnalyticsEngine.computeOvertimeIntelligence(
          periodLabel = periodLabel,
          entries = scopedOvertime(context),
          activeHeadcount = hc?.activeHeadcount ?: 1,
          includeAuthorizedCost = context.canViewLaborCost,
        )
      } else null

    val caps =
      if (context.hasPermission(WorkforcePermissions.CAPACITY_VIEW)) {
        capacityPlans.filter { !context.isDepartmentScopedOnly || context.departmentId == null || it.unitName.contains("Produk", ignoreCase = true) || context.departmentId == "dept-engineering" && it.unitId == "cap-eng" }
      } else emptyList()

    val forecast =
      if (context.hasPermission(WorkforcePermissions.FORECAST_VIEW)) {
        WorkforceAnalyticsEngine.generateForecast("MET_HC_ACTIVE", "Headcount Aktif", headcountHistory12m, horizon, forecastMethod)
      } else null

    val shortForecast =
      if (context.hasPermission(WorkforcePermissions.FORECAST_VIEW)) {
        WorkforceAnalyticsEngine.generateForecast("MET_NEW_BRANCH", "Proyeksi Cabang Baru", shortHistory2m, horizon, forecastMethod)
      } else null

    val laborCost =
      if (context.canViewLaborCost) {
        val gross = BigDecimal("218500000")
        val empBpjs = BigDecimal("19850000")
        val otCost = overtimeEntries.filter { it.isApproved }.fold(BigDecimal.ZERO) { a, e -> a.add(e.estimatedCostIdr) }
        val allowances = BigDecimal("42000000")
        val bonuses = BigDecimal("14500000")
        val thrPlan = BigDecimal("17500000")
        val recAssume = BigDecimal("8000000")
        val totalEmployer = gross.add(empBpjs).add(otCost)
        val budget = BigDecimal("235000000")
        val activeFte = hc?.fteCount ?: BigDecimal("16.50")
        LaborCostSnapshot(
          periodLabel = periodLabel,
          snapshotRef = "snap-per-2026-12 (Phase 09B)",
          isActualFinalized = false,
          grossPayrollCostIdr = gross,
          employerBpjsCostIdr = empBpjs,
          overtimeCostIdr = otCost,
          allowancesCostIdr = allowances,
          incentivesBonusesCostIdr = bonuses,
          thrPlannedCostIdr = thrPlan,
          recruitmentAssumptionCostIdr = recAssume,
          totalEmployerCostIdr = totalEmployer,
          costPerFteIdr = if (activeFte.signum() > 0) totalEmployer.divide(activeFte, 0, RoundingMode.HALF_UP) else null,
          budgetAmountIdr = budget,
          varianceVsBudgetIdr = totalEmployer.subtract(budget),
          byDepartmentCostIdr = mapOf("Engineering" to BigDecimal("124000000"), "Produk & Desain" to BigDecimal("78360000"), "Operasional" to BigDecimal("39000000")),
          byBranchCostIdr = mapOf("Jakarta HQ" to BigDecimal("202360000"), "Bandung Hub" to BigDecimal("39000000")),
          nature = DataNature.CURRENT_MEASUREMENT,
        )
      } else null

    val gaps =
      if (context.hasPermission(WorkforcePermissions.SKILLS_VIEW)) {
        val reqs = skillRequirements.filter { !context.isDepartmentScopedOnly || context.departmentId == null || it.departmentId == context.departmentId }
        val recs = skillRecords.filter { !context.isDepartmentScopedOnly || context.departmentId == null || it.departmentId == context.departmentId }
        WorkforceAnalyticsEngine.computeSkillGaps(reqs, recs)
      } else emptyList()

    val recs =
      if (context.hasPermission(WorkforcePermissions.RECOMMENDATIONS_VIEW) && ot != null) {
        WorkforceAnalyticsEngine.generateAdvisoryRecommendations(periodLabel, caps, ot, gaps, laborCost)
      } else emptyList()

    val audits = if (context.hasPermission(WorkforcePermissions.AUDIT_VIEW)) auditLog.filter { it.tenantId == context.tenantId } else emptyList()

    return Result.success(
      WorkforceBundle(
        headcount = hc,
        turnover = turnover,
        attendance = att,
        overtime = ot,
        capacities = caps,
        headcountForecast = forecast,
        shortHistoryForecast = shortForecast,
        scenarios = if (context.hasPermission(WorkforcePermissions.SCENARIO_VIEW)) scenarios.filter { it.tenantId == context.tenantId } else emptyList(),
        laborCost = laborCost,
        skillGaps = gaps,
        recommendations = recs,
        auditHistory = audits,
      ),
    )
  }

  override suspend fun saveScenario(
    context: WorkforceContext,
    input: WorkforceScenarioInput,
  ): Result<WorkforceScenarioResult> = mutex.withLock {
    if (!context.canManageScenarios) {
      return Result.failure(SecurityException("Akses ditolak: izin workforce.scenario.manage diperlukan."))
    }
    val empScope = scopedEmployment(context)
    val hc = WorkforceAnalyticsEngine.computeHeadcount("Des 2026", empScope, approvedHeadcount = 20)
    val otHours = scopedOvertime(context).filter { it.isApproved }.fold(BigDecimal.ZERO) { a, e -> a.add(e.hours) }
    val sim =
      WorkforceAnalyticsEngine.simulateScenario(
        scenarioId = "wfs-${scenarioSeq++}",
        input = input,
        ownerName = context.actorName,
        baselineHeadcount = hc.activeHeadcount,
        baselineMonthlyCostIdr = if (context.canViewLaborCost) BigDecimal("241360000") else null,
        baselineOvertimeHours = otHours,
        avgCostPerHeadcountIdr = if (context.canViewLaborCost) BigDecimal("14000000") else null,
        includeCost = context.canViewLaborCost,
        tenantId = context.tenantId,
      )
    scenarios.add(0, sim)
    auditLog.add(
      0,
      WorkforceAuditRecord(
        id = "wfa-${auditLog.size + 1}",
        tenantId = context.tenantId,
        timestampIso = sim.createdAtIso,
        actorName = context.actorName,
        roleLabel = context.role.name,
        action = "SCENARIO_SIMULATED",
        targetRef = sim.scenarioId,
        detail = "Skenario '${sim.scenarioName}' disimpan terpisah (tidak mengubah data karyawan/payroll aktual).",
      ),
    )
    return Result.success(sim)
  }

  override suspend fun requestExportAnalytics(
    context: WorkforceContext,
    format: String,
  ): Result<String> {
    if (!context.canExport) {
      return Result.failure(SecurityException("Akses ditolak: izin workforce.analytics.export diperlukan."))
    }
    return Result.success("BLOCKED: Ekspor analitik ($format) memerlukan server Supabase live.")
  }
}
