package com.example.feature.workforce.core.domain

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Pure deterministic analytics, forecasting, backtesting, and privacy-safe aggregation engine
 * for NexHR Phase 09C — Workforce Intelligence & Predictive Analytics.
 *
 * Strict guarantees:
 * - Zero individual resignation-risk scoring or automated employment decisions.
 * - Small-group suppression prevents re-identification in turnover breakdowns.
 * - Missing attendance sync events are NEVER classified as unplanned absence.
 * - Forecasts return "Data belum cukup untuk proyeksi" when history < 3 periods.
 * - Measured rolling backtesting MAE is compared against a naive persistence baseline.
 */
object WorkforceAnalyticsEngine {

  const val MIN_FORECAST_HISTORY_POINTS = 3
  private val ONE_HUNDRED = BigDecimal("100")

  /** Unified metric dictionary shared consistently across all authorized roles. */
  val metricDictionary: List<MetricDefinition> =
    listOf(
      MetricDefinition("MET_HC_ACTIVE", "Active Headcount", "Jumlah karyawan unik berstatus aktif/cuti pada tanggal efektif.", "COUNT(DISTINCT employee_id WHERE status IN ('ACTIVE','ON_LEAVE'))", "employees", "Distinct Count", "Akhir Periode", "Karyawan aktif & cuti", "Mengecualikan resigned/terminated & duplikasi transfer", "workforce.headcount.view", "Real-time / Snapshot", "Bergantung pada ketepatan tanggal efektif."),
      MetricDefinition("MET_HC_AVG", "Average Headcount", "Rata-rata jumlah karyawan pada awal dan akhir periode.", "(Headcount Awal + Headcount Akhir) / 2", "workforce_headcount_snapshots", "Arithmetic Mean", "Bulanan/Kuartalan/Tahunan", "Seluruh karyawan aktif", "Mengecualikan kontraktor eksternal non-payroll", "workforce.headcount.view", "Snapshot Periode", "Kurang sensitif terhadap lonjakan tengah periode."),
      MetricDefinition("MET_FTE", "Full-Time Equivalent (FTE)", "Kapasitas kerja setara karyawan penuh waktu berdasarkan fraksi jam kerja.", "SUM(fte_fraction) untuk karyawan aktif", "employees", "Sum", "Akhir Periode", "Karyawan aktif", "Tidak sama dengan jumlah orang fisik (headcount)", "workforce.headcount.view", "Real-time / Snapshot", "Perlu pencatatan jam paruh waktu yang akurat."),
      MetricDefinition("MET_TURNOVER", "Turnover Rate", "Persentase karyawan yang keluar dibanding rata-rata headcount periode.", "(Separations / Average Headcount) × 100%", "employees & separations", "Ratio", "Bulanan/Kuartalan/Tahunan", "Karyawan tetap & kontrak dalam scope", "Transfer internal TIDAK dihitung sebagai turnover; grup < 5 disamarkan", "workforce.turnover.view", "Snapshot Periode", "Korelasi bukan bukti penyebab; tidak memprediksi niat individu."),
      MetricDefinition("MET_RETENTION_90", "New-Hire Retention (90 Hari)", "Persentase karyawan baru yang tetap aktif setelah 90 hari kerja.", "(Active New Hires >= 90d / Total Cohort) × 100%", "employees", "Cohort Ratio", "Kuartalan/Tahunan", "Kohort karyawan baru", "Mengecualikan data kohort belum lengkap", "workforce.turnover.view", "Snapshot Periode", "Membutuhkan riwayat minimal 3 bulan."),
      MetricDefinition("MET_ATT_RATE", "Attendance Rate", "Persentase kehadiran pada hari terjadwal yang memiliki data absensi valid.", "(Present + Late) / (Scheduled - Holiday - Approved Leave - Missing Sync) × 100%", "attendance_records", "Ratio", "Bulanan/Kuartalan", "Hari kerja terjadwal valid", "Missing sync DIPISAHKAN dan tidak dihitung mangkir", "workforce.attendance.view", "Harian", "Data perangkat terlambat masuk bucket missing sync."),
      MetricDefinition("MET_OT_CONC", "Overtime Concentration", "Porsi jam lembur yang disetujui pada 20% karyawan dengan jam lembur tertinggi.", "(Top 20% Overtime Hours / Total Approved Hours) × 100%", "overtime_requests", "Share Ratio", "Bulanan", "Karyawan dengan lembur disetujui", "Sinyal investigasi beban kerja, bukan bukti pelanggaran", "workforce.overtime.view", "Harian", "Wajib diverifikasi dengan konteks shift & proyek."),
      MetricDefinition("MET_CAP_GAP", "Capacity Gap (FTE)", "Selisih antara kapasitas FTE tersedia dan kebutuhan FTE yang terdokumentasi.", "Current Available FTE - Required FTE", "workforce_capacity_plans", "Difference", "Periode Rencana", "Unit departemen/cabang", "Asumsi manual ditandai eksplisit", "workforce.capacity.view", "On-demand", "Bergantung pada keakuratan asumsi beban kerja."),
      MetricDefinition("MET_COST_FTE", "Cost per FTE", "Total biaya pemberi kerja agregat dibagi total FTE aktif.", "Total Employer Payroll Cost / Active FTE", "payroll_input_snapshots (Phase 09B)", "Ratio", "Bulanan/Tahunan", "Biaya aktual snapshot final", "Memisahkan biaya perusahaan dari potongan karyawan", "workforce.labor_cost.view_aggregate", "Snapshot Final", "Tidak boleh mencampur biaya proyeksi ke biaya aktual."),
      MetricDefinition("MET_SKILL_GAP", "Skills Gap", "Kekurangan jumlah karyawan yang memenuhi level kompetensi peran.", "MAX(0, Required Headcount - Meeting Headcount)", "employee_skill_records & role_skill_requirements", "Difference", "Berjalan", "Peran dalam scope", "Membedakan self-assessed vs sertifikasi terverifikasi", "workforce.skills.view", "On-demand", "Tidak menyimpulkan keahlian dari perilaku tak terkait."),
    )

  /**
   * Computes headcount & FTE strictly separated, deduplicating by unique employeeId so
   * internal transfers or multiple effective-dated records never inflate headcount.
   */
  fun computeHeadcount(
    periodLabel: String,
    records: List<EmploymentRecordSnapshot>,
    approvedHeadcount: Int,
    previousActiveHeadcount: Int? = null,
    avgVacancyAgingDays: Int = 0,
    updatedAtIso: String = "2026-12-27T08:00:00Z",
  ): HeadcountMetrics {
    // Keep only the latest effective-dated record per unique employeeId
    val latestByEmp =
      records
        .groupBy { it.employeeId }
        .mapValues { (_, list) -> list.maxBy { it.effectiveDateIso } }
        .values

    val activePool = latestByEmp.filter { it.status == "ACTIVE" || it.status == "ON_LEAVE" }
    val activeCount = activePool.size
    val onLeaveCount = latestByEmp.count { it.status == "ON_LEAVE" }
    val resignedCount = latestByEmp.count { it.status == "RESIGNED" }
    val terminatedCount = latestByEmp.count { it.status == "TERMINATED" }
    val newHires = latestByEmp.count { it.hireDateIso.startsWith("2026-12") || it.tenureMonths <= 1 }
    val internalMovements = latestByEmp.count { it.hasInternalTransfer }

    val fteCount =
      activePool.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.fteFraction) }.setScale(2, RoundingMode.HALF_UP)

    val prevCount = previousActiveHeadcount ?: activeCount
    val avgHeadcount =
      BigDecimal(prevCount + activeCount).divide(BigDecimal("2"), 2, RoundingMode.HALF_UP)
    val growthPct =
      if (previousActiveHeadcount != null && previousActiveHeadcount > 0) {
        BigDecimal(activeCount - previousActiveHeadcount)
          .multiply(ONE_HUNDRED)
          .divide(BigDecimal(previousActiveHeadcount), 2, RoundingMode.HALF_UP)
      } else null

    val vacancyCount = (approvedHeadcount - activeCount).coerceAtLeast(0)

    return HeadcountMetrics(
      periodLabel = periodLabel,
      activeHeadcount = activeCount,
      averageHeadcount = avgHeadcount,
      fteCount = fteCount,
      newHires = newHires,
      resignedCount = resignedCount,
      terminatedCount = terminatedCount,
      onLeaveCount = onLeaveCount,
      approvedHeadcount = approvedHeadcount,
      vacancyCount = vacancyCount,
      unfilledPositions = vacancyCount,
      avgVacancyAgingDays = avgVacancyAgingDays,
      growthRatePercent = growthPct,
      internalMovements = internalMovements,
      byDepartment = activePool.groupingBy { it.departmentName }.eachCount(),
      byBranch = activePool.groupingBy { it.branchName }.eachCount(),
      byEmploymentType = activePool.groupingBy { it.employmentType }.eachCount(),
      byPosition = activePool.groupingBy { it.positionTitle }.eachCount(),
      updatedAtIso = updatedAtIso,
    )
  }

  /**
   * Computes turnover & retention with explicit numerator/denominator documentation
   * and small-group privacy suppression (groups < minThreshold hide separation counts).
   */
  fun computeTurnover(
    periodLabel: String,
    records: List<EmploymentRecordSnapshot>,
    averageHeadcount: BigDecimal,
    smallGroupMinThreshold: Int = 5,
    includeSeparationReasons: Boolean = true,
  ): TurnoverMetrics {
    val latestByEmp =
      records.groupBy { it.employeeId }.mapValues { (_, list) -> list.maxBy { it.effectiveDateIso } }.values

    val separations = latestByEmp.filter { it.status == "RESIGNED" || it.status == "TERMINATED" }
    val voluntary = separations.count { it.isVoluntarySeparation == true || it.status == "RESIGNED" }
    val involuntary = separations.count { it.isVoluntarySeparation == false || it.status == "TERMINATED" }

    fun rate(num: Int, den: BigDecimal): BigDecimal? =
      if (den.signum() <= 0) null
      else BigDecimal(num).multiply(ONE_HUNDRED).divide(den, 2, RoundingMode.HALF_UP)

    val overallRate = rate(separations.size, averageHeadcount)
    val volRate = rate(voluntary, averageHeadcount)
    val involRate = rate(involuntary, averageHeadcount)
    val retentionRate = overallRate?.let { ONE_HUNDRED.subtract(it).max(BigDecimal.ZERO) }

    val cohortNewHires = latestByEmp.filter { it.tenureMonths in 0..6 }
    val cohortRetained = cohortNewHires.count { it.status == "ACTIVE" || it.status == "ON_LEAVE" }
    val newHireRetPct =
      if (cohortNewHires.isEmpty()) null
      else BigDecimal(cohortRetained).multiply(ONE_HUNDRED).divide(BigDecimal(cohortNewHires.size), 2, RoundingMode.HALF_UP)

    fun groupTurnover(selector: (EmploymentRecordSnapshot) -> String): List<BreakdownTurnover> =
      latestByEmp.groupBy(selector).map { (name, members) ->
        val sepCount = members.count { it.status == "RESIGNED" || it.status == "TERMINATED" }
        val activeAvg = members.count { it.status == "ACTIVE" || it.status == "ON_LEAVE" }
        val suppress = members.size < smallGroupMinThreshold
        BreakdownTurnover(
          groupName = name,
          separations = if (suppress) null else sepCount,
          averageHeadcount = activeAvg,
          turnoverRatePercent = if (suppress || activeAvg == 0) null else rate(sepCount, BigDecimal(activeAvg)),
          isSuppressedForPrivacy = suppress,
        )
      }.sortedBy { it.groupName }

    val tenureBuckets =
      latestByEmp.filter { it.status == "ACTIVE" || it.status == "ON_LEAVE" }.groupingBy {
        when {
          it.tenureMonths < 12 -> "< 1 thn"
          it.tenureMonths < 36 -> "1–3 thn"
          it.tenureMonths < 60 -> "3–5 thn"
          else -> "≥ 5 thn"
        }
      }.eachCount()

    val reasons =
      if (includeSeparationReasons) {
        separations.mapNotNull { it.separationReason?.takeIf { r -> r.isNotBlank() } }.groupingBy { it }.eachCount()
      } else emptyMap()

    return TurnoverMetrics(
      periodLabel = periodLabel,
      numeratorSeparations = separations.size,
      denominatorAverageHeadcount = averageHeadcount,
      overallTurnoverRatePercent = overallRate,
      voluntaryTurnoverRatePercent = volRate,
      involuntaryTurnoverRatePercent = involRate,
      retentionRatePercent = retentionRate,
      newHireRetention90dPercent = newHireRetPct,
      resignationCount = latestByEmp.count { it.status == "RESIGNED" },
      byDepartment = groupTurnover { it.departmentName },
      byBranch = groupTurnover { it.branchName },
      tenureDistribution = tenureBuckets,
      separationReasons = reasons,
      methodologyNote = "Turnover = (Separations / Average Headcount) × 100%. Transfer internal dikecualikan. Grup < $smallGroupMinThreshold karyawan disamarkan untuk privasi.",
      limitationsNote = "Korelasi antar-unit tidak menunjukkan hubungan sebab-akibat. Tidak ada skor risiko keluar individu.",
    )
  }

  /**
   * Attendance aggregation deduplicating (employeeId, dateIso) events and strictly
   * separating MISSING_SYNC (device/network issues) from UNPLANNED_ABSENCE.
   */
  fun computeAttendanceIntelligence(
    periodLabel: String,
    events: List<AttendanceEventRecord>,
    deptNameById: Map<String, String> = emptyMap(),
    branchNameById: Map<String, String> = emptyMap(),
  ): AttendanceIntelligenceMetrics {
    // Deduplicate per (employeeId, dateIso) to prevent double-counting
    val deduped = events.distinctBy { "${it.employeeId}|${it.dateIso}" }
    val scheduled = deduped.filter { it.isScheduledDay }
    val present = scheduled.count { it.status == "PRESENT" }
    val late = scheduled.count { it.status == "LATE" }
    val leave = scheduled.count { it.status == "APPROVED_LEAVE" }
    val unplanned = scheduled.count { it.status == "UNPLANNED_ABSENCE" }
    val missingSync = scheduled.count { it.status == "MISSING_SYNC" }
    val holiday = deduped.count { it.status == "HOLIDAY" }
    val overnight = scheduled.count { it.isOvernightShift }
    val corrections = scheduled.count { it.wasCorrected }

    // Denominator excludes public holidays, approved leaves, AND missing sync events
    val validExpected = (scheduled.size - holiday - leave - missingSync).coerceAtLeast(0)
    fun pct(num: Int, den: Int): BigDecimal? =
      if (den <= 0) null
      else BigDecimal(num).multiply(ONE_HUNDRED).divide(BigDecimal(den), 2, RoundingMode.HALF_UP)

    val byDeptRate =
      scheduled.groupBy { deptNameById[it.departmentId] ?: it.departmentId }.mapValues { (_, list) ->
        val valid = (list.count { it.status != "HOLIDAY" && it.status != "APPROVED_LEAVE" && it.status != "MISSING_SYNC" })
        pct(list.count { it.status == "PRESENT" || it.status == "LATE" }, valid) ?: BigDecimal.ZERO
      }
    val byBranchRate =
      scheduled.groupBy { branchNameById[it.branchId] ?: it.branchId }.mapValues { (_, list) ->
        val valid = (list.count { it.status != "HOLIDAY" && it.status != "APPROVED_LEAVE" && it.status != "MISSING_SYNC" })
        pct(list.count { it.status == "PRESENT" || it.status == "LATE" }, valid) ?: BigDecimal.ZERO
      }

    return AttendanceIntelligenceMetrics(
      periodLabel = periodLabel,
      totalScheduledEvents = scheduled.size,
      presentCount = present,
      lateCount = late,
      approvedLeaveCount = leave,
      unplannedAbsenceCount = unplanned,
      missingDataSyncCount = missingSync,
      overnightShiftsCount = overnight,
      publicHolidayCount = holiday,
      correctionsCount = corrections,
      attendanceRatePercent = pct(present + late, validExpected),
      lateArrivalRatePercent = pct(late, present + late),
      leaveUtilizationPercent = pct(leave, scheduled.size - holiday),
      scheduleAdherencePercent = pct(present, validExpected),
      shiftCoveragePercent = pct(present + late, validExpected),
      byDepartmentRate = byDeptRate,
      byBranchRate = byBranchRate,
      note = "Keterlambatan sinkronisasi perangkat (missing sync: $missingSync) dipisahkan dan TIDAK dihitung sebagai ketidakhadiran.",
    )
  }

  /** Overtime aggregation honoring cost visibility permission and outputting investigation signals only. */
  fun computeOvertimeIntelligence(
    periodLabel: String,
    entries: List<OvertimeRecordEntry>,
    activeHeadcount: Int,
    includeAuthorizedCost: Boolean,
  ): OvertimeIntelligenceMetrics {
    val approved = entries.filter { it.isApproved }
    val unapproved = entries.filter { !it.isApproved }
    val approvedHours = approved.fold(BigDecimal.ZERO) { a, e -> a.add(e.hours) }
    val unapprovedHours = unapproved.fold(BigDecimal.ZERO) { a, e -> a.add(e.hours) }
    val totalHours = approvedHours.add(unapprovedHours)
    val approvedRatio =
      if (totalHours.signum() > 0) approvedHours.multiply(ONE_HUNDRED).divide(totalHours, 2, RoundingMode.HALF_UP) else null
    val freqPerEmp =
      if (activeHeadcount > 0) BigDecimal(approved.size).divide(BigDecimal(activeHeadcount), 2, RoundingMode.HALF_UP) else null

    val hoursByEmp = approved.groupBy { it.employeeId }.mapValues { (_, list) -> list.fold(BigDecimal.ZERO) { a, e -> a.add(e.hours) } }.values.sortedDescending()
    val topCount = (hoursByEmp.size * 0.2).toInt().coerceAtLeast(if (hoursByEmp.isNotEmpty()) 1 else 0)
    val topHours = hoursByEmp.take(topCount).fold(BigDecimal.ZERO) { a, h -> a.add(h) }
    val concentration =
      if (approvedHours.signum() > 0) topHours.multiply(ONE_HUNDRED).divide(approvedHours, 2, RoundingMode.HALF_UP) else null

    val signals = mutableListOf<String>()
    if (concentration != null && concentration >= BigDecimal("50")) {
      signals += "Konsentrasi lembur tinggi (${concentration.stripTrailingZeros().toPlainString()}% pada kelompok teratas) — sinyal investigasi pemerataan beban kerja."
    }
    if (unapprovedHours > BigDecimal("10")) {
      signals += "Terdapat ${unapprovedHours.stripTrailingZeros().toPlainString()} jam lembur belum disetujui — tinjau antrean persetujuan."
    }

    return OvertimeIntelligenceMetrics(
      periodLabel = periodLabel,
      totalApprovedHours = approvedHours.setScale(2, RoundingMode.HALF_UP),
      totalUnapprovedHours = unapprovedHours.setScale(2, RoundingMode.HALF_UP),
      approvedRatioPercent = approvedRatio,
      frequencyPerEmployee = freqPerEmp,
      overtimeConcentrationTopPercent = concentration,
      authorizedCostIdr = if (includeAuthorizedCost) approved.fold(BigDecimal.ZERO) { a, e -> a.add(e.estimatedCostIdr) }.setScale(0, RoundingMode.HALF_UP) else null,
      byDepartmentHours = approved.groupBy { it.departmentName }.mapValues { (_, l) -> l.fold(BigDecimal.ZERO) { a, e -> a.add(e.hours) }.setScale(2, RoundingMode.HALF_UP) },
      byBranchHours = approved.groupBy { it.branchName }.mapValues { (_, l) -> l.fold(BigDecimal.ZERO) { a, e -> a.add(e.hours) }.setScale(2, RoundingMode.HALF_UP) },
      byJobCategoryHours = approved.groupBy { it.jobCategory }.mapValues { (_, l) -> l.fold(BigDecimal.ZERO) { a, e -> a.add(e.hours) }.setScale(2, RoundingMode.HALF_UP) },
      investigationSignals = signals,
    )
  }

  /**
   * Explainable statistical forecasting engine with rolling 1-step-ahead backtesting
   * compared against a naive persistence baseline (last known value).
   */
  fun generateForecast(
    metricCode: String,
    metricLabel: String,
    history: List<HistoricalMetricPoint>,
    horizon: ForecastHorizon,
    method: ForecastMethod = ForecastMethod.WEIGHTED_MOVING_AVERAGE,
    assumptions: List<String> = emptyList(),
    calculatedAtIso: String = "2026-12-27T08:00:00Z",
  ): WorkforceForecastResult {
    if (history.size < MIN_FORECAST_HISTORY_POINTS) {
      return WorkforceForecastResult(
        metricCode = metricCode,
        metricLabel = metricLabel,
        horizon = horizon,
        historicalPeriodLabel = if (history.isEmpty()) "Tidak ada data" else "${history.first().periodLabel}–${history.last().periodLabel} (${history.size} periode)",
        method = method,
        inputVariables = listOf("Histori $metricLabel"),
        assumptions = assumptions,
        hasSufficientData = false,
        statusMessage = "Data belum cukup untuk proyeksi",
        points = emptyList(),
        backtestMae = null,
        backtestBaselineMae = null,
        beatsNaiveBaseline = null,
        limitations = "Minimal $MIN_FORECAST_HISTORY_POINTS periode historis diperlukan sebelum proyeksi dapat dihitung.",
        calculatedAtIso = calculatedAtIso,
      )
    }

    val values = history.map { it.value.toDouble() }
    fun predictNext(series: List<Double>): Double =
      when (method) {
        ForecastMethod.MOVING_AVERAGE -> {
          val w = series.takeLast(3)
          w.average()
        }
        ForecastMethod.WEIGHTED_MOVING_AVERAGE -> {
          val w = series.takeLast(3)
          if (w.size == 3) (w[0] * 1.0 + w[1] * 2.0 + w[2] * 3.0) / 6.0
          else w.average()
        }
        ForecastMethod.LINEAR_TREND -> {
          val n = series.size.toDouble()
          val xs = series.indices.map { it.toDouble() }
          val xMean = xs.average()
          val yMean = series.average()
          val denom = xs.sumOf { (it - xMean) * (it - xMean) }
          val slope = if (denom == 0.0) 0.0 else xs.indices.sumOf { (xs[it] - xMean) * (series[it] - yMean) } / denom
          val intercept = yMean - slope * xMean
          intercept + slope * n
        }
      }

    // Rolling 1-step-ahead backtest vs naive persistence baseline
    val errors = mutableListOf<Double>()
    val baselineErrors = mutableListOf<Double>()
    if (values.size >= 4) {
      for (idx in 3 until values.size) {
        val train = values.subList(0, idx)
        val actual = values[idx]
        errors += abs(actual - predictNext(train))
        baselineErrors += abs(actual - train.last())
      }
    }
    val modelMae = if (errors.isNotEmpty()) BigDecimal(errors.average()).setScale(2, RoundingMode.HALF_UP) else null
    val baseMae = if (baselineErrors.isNotEmpty()) BigDecimal(baselineErrors.average()).setScale(2, RoundingMode.HALF_UP) else null
    val residualStd = if (errors.isNotEmpty()) sqrt(errors.map { it * it }.average()) else values.last() * 0.05

    val working = values.toMutableList()
    val forecastPoints = mutableListOf<ForecastSeriesPoint>()
    for (step in 1..horizon.months) {
      val pred = predictNext(working).coerceAtLeast(0.0)
      val margin = 1.28 * residualStd * sqrt(step.toDouble())
      forecastPoints +=
        ForecastSeriesPoint(
          step = step,
          periodLabel = "Bln +$step",
          predictedValue = BigDecimal(pred).setScale(2, RoundingMode.HALF_UP),
          lowerBound = BigDecimal((pred - margin).coerceAtLeast(0.0)).setScale(2, RoundingMode.HALF_UP),
          upperBound = BigDecimal(pred + margin).setScale(2, RoundingMode.HALF_UP),
        )
      working += pred
    }

    return WorkforceForecastResult(
      metricCode = metricCode,
      metricLabel = metricLabel,
      horizon = horizon,
      historicalPeriodLabel = "${history.first().periodLabel} s.d. ${history.last().periodLabel} (${history.size} periode)",
      method = method,
      inputVariables = listOf("Histori $metricLabel"),
      assumptions = if (assumptions.isNotEmpty()) assumptions else listOf("Pola historis berlanjut tanpa guncangan eksternal besar"),
      hasSufficientData = true,
      statusMessage = "Proyeksi statistik dihitung (${horizon.label})",
      points = forecastPoints,
      backtestMae = modelMae,
      backtestBaselineMae = baseMae,
      beatsNaiveBaseline = if (modelMae != null && baseMae != null) modelMae <= baseMae else null,
      limitations = "Proyeksi adalah estimasi statistik dengan interval ketidakpastian (~80%), bukan fakta pasti dan tidak menggantikan keputusan manajemen.",
      calculatedAtIso = calculatedAtIso,
    )
  }

  /** Isolated scenario simulation — never mutates production records or approved headcount. */
  fun simulateScenario(
    scenarioId: String,
    input: WorkforceScenarioInput,
    ownerName: String,
    baselineHeadcount: Int,
    baselineMonthlyCostIdr: BigDecimal?,
    baselineOvertimeHours: BigDecimal,
    avgCostPerHeadcountIdr: BigDecimal?,
    includeCost: Boolean,
    createdAtIso: String = "2026-12-27T08:30:00Z",
    tenantId: String = "tenant-nex-demo",
  ): WorkforceScenarioResult {
    val branchExtraHeads = input.newBranchCount.coerceAtLeast(0) * 5
    val totalAdded = input.additionalHires.coerceAtLeast(0) + input.vacanciesFilled.coerceAtLeast(0) + branchExtraHeads
    val projectedHc = (baselineHeadcount + totalAdded).coerceAtLeast(0)

    val demandMult = BigDecimal.ONE.add(input.operationalDemandChangePercent.divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP)).max(BigDecimal.ZERO)
    val otCutMult = BigDecimal.ONE.subtract(input.overtimeReductionPercent.divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP)).max(BigDecimal.ZERO)
    val projectedOt = baselineOvertimeHours.multiply(demandMult).multiply(otCutMult).setScale(2, RoundingMode.HALF_UP)

    val projectedCost: BigDecimal?
    val baseCost: BigDecimal?
    val costDelta: BigDecimal?
    if (includeCost && baselineMonthlyCostIdr != null && avgCostPerHeadcountIdr != null) {
      baseCost = baselineMonthlyCostIdr.setScale(0, RoundingMode.HALF_UP)
      val salaryMult = BigDecimal.ONE.add(input.salaryAssumptionChangePercent.divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP)).max(BigDecimal.ZERO)
      val addedCost = avgCostPerHeadcountIdr.multiply(BigDecimal(totalAdded))
      projectedCost = baseCost.multiply(salaryMult).add(addedCost).setScale(0, RoundingMode.HALF_UP)
      costDelta = projectedCost.subtract(baseCost)
    } else {
      baseCost = null; projectedCost = null; costDelta = null
    }

    val assumptions = mutableListOf<String>()
    if (input.additionalHires > 0) assumptions += "Penambahan karyawan baru: +${input.additionalHires}"
    if (input.vacanciesFilled > 0) assumptions += "Pengisian lowongan: +${input.vacanciesFilled}"
    if (input.newBranchCount > 0) assumptions += "Pembukaan cabang baru: ${input.newBranchCount} (asumsi 5 orang/cabang)"
    if (input.overtimeReductionPercent.signum() != 0) assumptions += "Target efisiensi lembur: -${input.overtimeReductionPercent.stripTrailingZeros().toPlainString()}%"
    if (input.salaryAssumptionChangePercent.signum() != 0) assumptions += "Asumsi penyesuaian upah: ${input.salaryAssumptionChangePercent.stripTrailingZeros().toPlainString()}%"
    if (input.operationalDemandChangePercent.signum() != 0) assumptions += "Perubahan beban operasional: ${input.operationalDemandChangePercent.stripTrailingZeros().toPlainString()}%"
    if (assumptions.isEmpty()) assumptions += "Baseline tanpa perubahan."

    return WorkforceScenarioResult(
      scenarioId = scenarioId,
      tenantId = tenantId,
      scenarioName = input.scenarioName,
      planningPeriod = input.planningPeriod,
      ownerName = ownerName,
      createdAtIso = createdAtIso,
      baselineHeadcount = baselineHeadcount,
      projectedHeadcount = projectedHc,
      headcountDelta = projectedHc - baselineHeadcount,
      baselineMonthlyCostIdr = baseCost,
      projectedMonthlyCostIdr = projectedCost,
      costDeltaIdr = costDelta,
      baselineOvertimeHours = baselineOvertimeHours.setScale(2, RoundingMode.HALF_UP),
      projectedOvertimeHours = projectedOt,
      assumptions = assumptions,
      expectedOutcomeNote = "Estimasi simulasi non-produksi. Wajib persetujuan manajemen sebelum mengubah rencana headcount/anggaran resmi.",
    )
  }

  /** Compares documented employee competencies against role requirements without behavior inference. */
  fun computeSkillGaps(
    requirements: List<RoleSkillRequirement>,
    records: List<EmployeeSkillRecord>,
  ): List<SkillGapSummary> =
    requirements.map { req ->
      val matching = records.filter { it.departmentId == req.departmentId && it.skillCode == req.skillCode }
      val meeting = matching.count { it.proficiencyLevel >= req.requiredLevel }
      val verified = matching.count { it.verificationType == SkillVerificationType.VERIFIED_CERT }
      val selfCount = matching.count { it.verificationType == SkillVerificationType.SELF_ASSESSED }
      val mgrCount = matching.count { it.verificationType == SkillVerificationType.MANAGER_ASSESSED }
      val expiring = matching.count { it.isExpiringWithin90Days }
      SkillGapSummary(
        skillCode = req.skillCode,
        skillName = req.skillName,
        category = req.category,
        requiredLevel = req.requiredLevel,
        requiredHeadcount = req.requiredHeadcount,
        recordedMeetingCount = meeting,
        verifiedCertCount = verified,
        selfAssessedCount = selfCount,
        managerAssessedCount = mgrCount,
        gapHeadcount = (req.requiredHeadcount - meeting).coerceAtLeast(0),
        expiringCertificationsCount = expiring,
      )
    }

  /** Advisory-only recommendation builder backed strictly by observed metrics. */
  fun generateAdvisoryRecommendations(
    periodLabel: String,
    capacities: List<WorkforceCapacityPlan>,
    overtime: OvertimeIntelligenceMetrics,
    skillGaps: List<SkillGapSummary>,
    laborCost: LaborCostSnapshot?,
  ): List<WorkforceRecommendation> {
    val recs = mutableListOf<WorkforceRecommendation>()
    capacities.filter { it.capacityGapFte.signum() < 0 }.forEach { cap ->
      recs += WorkforceRecommendation(
        id = "rec-cap-${cap.unitId}",
        title = "Potensi Kekurangan Kapasitas di ${cap.unitName}",
        evidence = "FTE tersedia ${cap.currentFte.stripTrailingZeros().toPlainString()} vs dibutuhkan ${cap.requiredFte.stripTrailingZeros().toPlainString()} (gap ${cap.capacityGapFte.stripTrailingZeros().toPlainString()} FTE).",
        metricRefs = listOf("MET_CAP_GAP", "MET_FTE"),
        reportingPeriod = periodLabel,
        assumptions = cap.workloadAssumptionNote,
        explanation = "Berdasarkan kebutuhan kapasitas yang terdokumentasi, unit ini berada di bawah target FTE.",
        suggestedAction = "Tinjau ulang distribusi shift atau pertimbangkan pengajuan rekrutmen terukur.",
        responsibleRole = "Department Manager / HR Manager",
        priority = RecommendationPriority.HIGH,
        confidenceAndLimitations = if (cap.isManualAssumption) "Sebagian berbasis asumsi manual; perlu validasi operasional." else "Berbasis data kapasitas tercatat.",
      )
    }
    overtime.investigationSignals.forEachIndexed { idx, sig ->
      recs += WorkforceRecommendation(
        id = "rec-ot-$idx",
        title = "Sinyal Investigasi Jam Lembur",
        evidence = sig,
        metricRefs = listOf("MET_OT_CONC"),
        reportingPeriod = periodLabel,
        assumptions = "Mengacu pada lembur disetujui periode berjalan.",
        explanation = "Pola lembur ini merupakan sinyal peninjauan operasional, bukan bukti pelanggaran.",
        suggestedAction = "Evaluasi pemerataan beban kerja dan jadwal shift tim.",
        responsibleRole = "Supervisor / Manager",
        priority = RecommendationPriority.MEDIUM,
        confidenceAndLimitations = "Perlu verifikasi konteks proyek & musim kerja.",
      )
    }
    skillGaps.filter { it.gapHeadcount > 0 }.forEach { sg ->
      recs += WorkforceRecommendation(
        id = "rec-sk-${sg.skillCode}",
        title = "Kesenjangan Kompetensi: ${sg.skillName}",
        evidence = "Tercatat ${sg.recordedMeetingCount} memenuhi level ${sg.requiredLevel} dari kebutuhan ${sg.requiredHeadcount} orang (gap ${sg.gapHeadcount}).",
        metricRefs = listOf("MET_SKILL_GAP"),
        reportingPeriod = periodLabel,
        assumptions = "Berdasarkan rekaman skill yang sudah tercatat (${sg.selfAssessedCount} mandiri, ${sg.verifiedCertCount} sertifikat).",
        explanation = "Cakupan kompetensi kritis belum memenuhi kebutuhan peran terdokumentasi.",
        suggestedAction = "Jadwalkan pelatihan atau sertifikasi terverifikasi.",
        responsibleRole = "HR Manager / Department Manager",
        priority = if (sg.expiringCertificationsCount > 0) RecommendationPriority.HIGH else RecommendationPriority.MEDIUM,
        confidenceAndLimitations = "Catatan penilaian mandiri perlu verifikasi atasan/sertifikat.",
      )
    }
    if (laborCost?.varianceVsBudgetIdr != null && laborCost.varianceVsBudgetIdr.signum() > 0) {
      recs += WorkforceRecommendation(
        id = "rec-cost-budget",
        title = "Biaya Tenaga Kerja Melebihi Anggaran",
        evidence = "Total biaya pemberi kerja melebihi anggaran sebesar Rp${laborCost.varianceVsBudgetIdr.toPlainString()}.",
        metricRefs = listOf("MET_COST_FTE"),
        reportingPeriod = periodLabel,
        assumptions = "Membandingkan snapshot biaya aktual dengan anggaran periode.",
        explanation = "Pengeluaran agregat aktual melampaui pagu anggaran.",
        suggestedAction = "Tinjau pendorong utama (lembur, tunjangan, insentif) bersama Finance.",
        responsibleRole = "Finance / Tenant Owner",
        priority = RecommendationPriority.HIGH,
        confidenceAndLimitations = "Memerlukan konfirmasi snapshot payroll final.",
      )
    }
    return recs
  }
}
