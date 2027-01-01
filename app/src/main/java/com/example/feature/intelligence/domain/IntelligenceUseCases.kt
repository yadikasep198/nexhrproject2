package com.example.feature.intelligence.domain

import com.example.feature.intelligence.ForecastMethod
import com.example.feature.intelligence.ForecastMetricCode
import com.example.feature.intelligence.InsightActionStatus
import com.example.feature.intelligence.IntelligenceDashboardSnapshot
import com.example.feature.intelligence.IntelligenceFilter
import com.example.feature.intelligence.IntelligenceSettings

class IntelligenceUseCases {
  fun validateFilter(filter: IntelligenceFilter): Result<IntelligenceFilter> = runCatching {
    val start = filter.startDate?.trim()?.takeIf { it.isNotEmpty() }
    val end = filter.endDate?.trim()?.takeIf { it.isNotEmpty() }
    if (start != null && end != null) {
      require(end >= start) { "Tanggal akhir harus lebih besar atau sama dengan tanggal awal." }
    }
    filter.copy(startDate = start, endDate = end)
  }

  fun validateForecastRequest(
    metric: ForecastMetricCode,
    horizonMonths: Int,
    method: ForecastMethod,
  ): Result<Unit> = runCatching {
    require(horizonMonths in setOf(3, 6, 12)) {
      "Horizon proyeksi (${metric.label}, ${method.label}) harus 3, 6, atau 12 bulan."
    }
  }

  fun validateScenarioInput(
    scenarioName: String,
    planningPeriod: String,
    additionalHires: Int,
    attritionDeltaPct: Double,
    overtimeReductionPct: Double,
    salaryChangePct: Double,
  ): Result<Unit> = runCatching {
    require(scenarioName.trim().length >= 3) { "Nama skenario minimal 3 karakter." }
    require(planningPeriod.trim().isNotEmpty()) { "Periode perencanaan wajib diisi." }
    require(additionalHires in -500..2000) { "Perubahan headcount berada di luar batas simulasi." }
    require(attritionDeltaPct in -25.0..50.0) { "Asumsi perubahan attrition harus antara -25% hingga +50%." }
    require(overtimeReductionPct in 0.0..50.0) { "Simulasi pengurangan lembur harus antara 0% hingga 50%." }
    require(salaryChangePct in -30.0..50.0) { "Asumsi perubahan kompensasi harus antara -30% hingga +50%." }
  }

  fun validateDecisionAction(
    targetStatus: InsightActionStatus,
    assignedEmployeeId: String?,
    actionPlan: String,
    resolutionNote: String,
  ): Result<Unit> = runCatching {
    if (targetStatus == InsightActionStatus.ACTION_ASSIGNED) {
      require(!assignedEmployeeId.isNullOrBlank()) { "Pilih penanggung jawab saat menugaskan tindak lanjut." }
      require(actionPlan.trim().length >= 3) { "Rencana tindak lanjut minimal 3 karakter." }
    }
    if (targetStatus == InsightActionStatus.RESOLVED) {
      require(resolutionNote.trim().length >= 5) { "Catatan penyelesaian minimal 5 karakter sebelum menyelesaikan temuan." }
    }
  }

  fun validateSettings(settings: IntelligenceSettings): Result<IntelligenceSettings> = runCatching {
    require(settings.smallGroupMinSize in 3..50) { "Batas privasi k-anonymity harus antara 3 hingga 50 karyawan." }
    require(settings.minForecastHistoryMonths in 3..24) { "Minimum histori proyeksi harus antara 3 hingga 24 bulan." }
    require(settings.attendanceRiskPctThreshold in 50.0..100.0) { "Ambang risiko kehadiran harus antara 50% hingga 100%." }
    require(settings.overtimeRiskHoursThreshold in 5.0..120.0) { "Ambang lembur harus antara 5 hingga 120 jam/karyawan." }
    require(settings.attritionRiskPctThreshold in 1.0..50.0) { "Ambang risiko attrition harus antara 1% hingga 50%." }
    require(settings.complianceRiskPctThreshold in 50.0..100.0) { "Ambang kepatuhan harus antara 50% hingga 100%." }
    settings
  }

  fun formatExportRows(snapshot: IntelligenceDashboardSnapshot, includeCost: Boolean): List<Pair<String, String>> {
    val rows = mutableListOf<Pair<String, String>>()
    rows += "Periode Analisis" to "${snapshot.periodStart} s/d ${snapshot.periodEnd}"
    rows += "Cakupan Akses" to snapshot.scopeLevel
    rows += "Karyawan Aktif" to snapshot.overview.totalActive.toString()
    rows += "Karyawan Baru" to snapshot.overview.newHires.toString()
    rows += "Karyawan Keluar" to (snapshot.overview.exitsTotal?.toString() ?: "Disembunyikan (<${snapshot.smallGroupMinSize})")
    rows += "Pertumbuhan Bersih" to "${snapshot.overview.netGrowth}"
    rows += "Rasio Turnover (%)" to (snapshot.movements.turnoverRatePct?.let { "%.2f%%".format(it) } ?: "Disembunyikan / Belum Cukup")
    rows += "Rasio Retensi (%)" to (snapshot.movements.retentionRatePct?.let { "%.2f%%".format(it) } ?: "Disembunyikan / Belum Cukup")
    rows += "Mobilitas Internal" to "${snapshot.movements.internalMobilityCount}"
    rows += "Promosi" to "${snapshot.movements.promotionCount}"
    rows += "Tingkat Kehadiran (%)" to (snapshot.attendance.attendanceRatePct?.let { "%.2f%%".format(it) } ?: "Belum Ada Data")
    rows += "Total Lembur Terverifikasi (Jam)" to "%.2f".format(snapshot.attendance.overtimeHoursTotal)
    rows += "Utilisasi Cuti (%)" to (snapshot.attendance.leaveUtilizationPct?.let { "%.2f%%".format(it) } ?: "Belum Ada Data")
    rows += "Cakupan Jadwal Terbit (%)" to (snapshot.attendance.scheduleCoveragePct?.let { "%.2f%%".format(it) } ?: "Belum Ada Data")
    rows += "Penyelesaian Penilaian Kinerja (%)" to (snapshot.performance.completionRatePct?.let { "%.2f%%".format(it) } ?: "Belum Ada Data")
    rows += "Penyelesaian Pelatihan L&D (%)" to (snapshot.talent.lndCompletionRatePct?.let { "%.2f%%".format(it) } ?: "Belum Ada Data")
    rows += "Sertifikasi Kedaluwarsa <=30 Hari" to "${snapshot.talent.certificationsExpiring30d}"
    rows += "Skor Engagement (Agregat)" to (snapshot.talent.engagementScoreAvg?.let { "%.2f".format(it) } ?: "Disembunyikan / Belum Ada Data")
    rows += "Skor Kepatuhan HR (%)" to (snapshot.talent.complianceScorePct?.let { "%.1f%%".format(it) } ?: "Belum Ada Data")
    if (includeCost && snapshot.cost.costAccessGranted && !snapshot.cost.privacySuppressed) {
      rows += "Total Biaya Bruto Payroll" to (snapshot.cost.totalGrossSpend?.let { "%.2f".format(it) } ?: "-")
      rows += "Total Biaya BPJS Perusahaan" to (snapshot.cost.totalEmployerBpjs?.let { "%.2f".format(it) } ?: "-")
      rows += "Total Biaya Lembur" to (snapshot.cost.totalOvertimeSpend?.let { "%.2f".format(it) } ?: "-")
      rows += "Rata-Rata Biaya / Karyawan Aktif" to (snapshot.cost.costPerActiveEmployee?.let { "%.2f".format(it) } ?: "-")
    }
    return rows
  }
}
