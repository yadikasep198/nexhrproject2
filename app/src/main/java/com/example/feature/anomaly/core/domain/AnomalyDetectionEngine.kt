package com.example.feature.anomaly.core.domain

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Modular Anomaly Detection Engine for NexHR Phase 09F.
 *
 * Implements:
 * A) Event Collection & Idempotency
 * B) Data Normalization (UTC normalization + completeness checks)
 * C) Feature Engineering (Mean, StdDev, Median, MAD, IQR)
 * D) Explainable Rule + Statistical + Duplicate + Pattern Detectors
 * E) Risk Scoring (separating Severity, Risk Score, and Confidence)
 *
 * Guarantees:
 * - Never labels an anomaly as proof of fraud or employee guilt.
 * - Excludes sensitive personal traits (race, religion, health, politics, family status).
 * - Does not train unvalidated ML models on synthetic labels.
 */
object AnomalyDetectionEngine {

  const val ENGINE_RULE_PACK_VERSION = "ANOM-ID-2026.1"
  const val ML_MODEL_STATUS = "NOT_ENABLED_INSUFFICIENT_LABELED_DATASET"

  private val sensitiveDisallowedKeys =
    setOf("race", "religion", "agama", "ras", "political_view", "politik", "health_condition", "kesehatan", "marital_status", "status_keluarga")

  private val isoDateTimeRegex = Regex("^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2})(?::(\\d{2}))?(Z|[+-]\\d{2}:\\d{2})?$")

  /** Parses ISO-8601 string with explicit timezone offset into UTC epoch minutes for fair cross-zone comparison. */
  fun normalizeToUtcEpochMinutes(isoString: String, fallbackOffset: String = "+07:00"): Long? {
    val m = isoDateTimeRegex.matchEntire(isoString.trim()) ?: return null
    val y = m.groupValues[1].toIntOrNull() ?: return null
    val mo = m.groupValues[2].toIntOrNull() ?: return null
    val d = m.groupValues[3].toIntOrNull() ?: return null
    val h = m.groupValues[4].toIntOrNull() ?: return null
    val min = m.groupValues[5].toIntOrNull() ?: return null
    if (mo !in 1..12 || d !in 1..31 || h !in 0..23 || min !in 0..59) return null

    val tz = m.groupValues[7].ifBlank { fallbackOffset }
    val offsetMinutes =
      if (tz == "Z") 0
      else {
        val sign = if (tz.startsWith("-")) -1 else 1
        val parts = tz.drop(1).split(":")
        val oh = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val om = parts.getOrNull(1)?.toIntOrNull() ?: 0
        sign * (oh * 60 + om)
      }

    // Approximate deterministic calendar day calculation (sufficient for relative intervals & ordering on API 24+)
    val days = (y - 1970L) * 365L + ((y - 1969L) / 4L) + ((mo - 1L) * 30L) + (d - 1L)
    return days * 1440L + h * 60L + min - offsetMinutes
  }

  /** Layer A + B: Validates tenant scope, deduplicates idempotently, strips sensitive traits, and flags missing data. */
  fun collectAndNormalize(
    tenantId: String,
    rawEvents: List<RawOperationalEvent>,
    seenIdempotencyKeys: MutableSet<String>,
  ): Pair<List<NormalizedOperationalEvent>, DataQualityValidationResult> {
    val out = mutableListOf<NormalizedOperationalEvent>()
    var dupSkipped = 0
    var incompleteCount = 0
    val issues = mutableListOf<String>()

    for (raw in rawEvents) {
      if (raw.tenantId != tenantId) {
        incompleteCount++
        issues += "Cross-tenant event skipped (${raw.eventId})"
        continue
      }
      val dedupKey = "${raw.tenantId}|${raw.idempotencyKey}"
      if (!seenIdempotencyKeys.add(dedupKey)) {
        dupSkipped++
        continue
      }
      val qualityIssues = mutableListOf<String>()
      if (raw.actorId.isNullOrBlank()) qualityIssues += "Missing actorId"
      val utcMin = normalizeToUtcEpochMinutes(raw.occurredAtIso, raw.timezoneOffset)
      if (utcMin == null) qualityIssues += "Invalid timestamp '${raw.occurredAtIso}'"
      if (raw.numericValue != null && (raw.numericValue.isNaN() || raw.numericValue < 0.0)) {
        qualityIssues += "Invalid numeric value (${raw.numericValue})"
      }
      if (qualityIssues.isNotEmpty()) {
        incompleteCount++
        issues += "${raw.eventId}: ${qualityIssues.joinToString(", ")}"
      }
      val scrubbedAttrs = raw.attributes.filterKeys { it.lowercase() !in sensitiveDisallowedKeys }
      out +=
        NormalizedOperationalEvent(
          eventId = raw.eventId,
          tenantId = raw.tenantId,
          idempotencyKey = raw.idempotencyKey,
          category = raw.category,
          sourceModule = raw.sourceModule,
          sourceRecordId = raw.sourceRecordId,
          utcTimestampIso = raw.occurredAtIso,
          utcEpochMinutes = utcMin ?: 0L,
          actorId = raw.actorId.orEmpty().ifBlank { "UNKNOWN_ACTOR" },
          actorLabel = raw.actorLabel.orEmpty().ifBlank { "Identitas Belum Lengkap" },
          departmentId = raw.departmentId,
          branchId = raw.branchId,
          numericValue = raw.numericValue,
          attributes = scrubbedAttrs,
          qualityIssues = qualityIssues,
        )
    }

    val validCount = out.count { it.isEligibleForAnalysis }
    return out to DataQualityValidationResult(
      totalEventsInspected = rawEvents.size,
      validEventsCount = validCount,
      duplicateEventsSkipped = dupSkipped,
      incompleteOrMalformedCount = incompleteCount,
      issuesSummary = issues.take(10),
    )
  }

  /** Layer C: Computes statistical baseline indicators (Mean, StdDev, Median, MAD, IQR). */
  data class BaselineStats(
    val sampleCount: Int,
    val mean: Double,
    val stdDev: Double,
    val median: Double,
    val mad: Double,
    val iqrUpperFence: Double,
  )

  fun computeBaseline(values: List<Double>): BaselineStats? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    val n = sorted.size
    val mean = sorted.sum() / n
    val variance = if (n > 1) sorted.sumOf { (it - mean).pow(2) } / (n - 1) else 0.0
    val std = sqrt(variance)
    val median = if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
    val absDevs = sorted.map { abs(it - median) }.sorted()
    val mad = if (absDevs.size % 2 == 1) absDevs[absDevs.size / 2] else (absDevs[absDevs.size / 2 - 1] + absDevs[absDevs.size / 2]) / 2.0
    val q1 = sorted[(n * 0.25).toInt().coerceIn(0, n - 1)]
    val q3 = sorted[(n * 0.75).toInt().coerceIn(0, n - 1)]
    val iqr = (q3 - q1).coerceAtLeast(1.0)
    return BaselineStats(n, mean, std, median, mad, q3 + 1.5 * iqr)
  }

  /** Evaluates MAD modified z-score (`0.6745 * (x - median) / mad`). */
  fun modifiedMadZScore(value: Double, stats: BaselineStats): Double {
    if (stats.mad <= 1e-6) return if (abs(value - stats.median) > 1e-6 && stats.stdDev > 1e-6) (value - stats.median) / stats.stdDev else 0.0
    return 0.6745 * (value - stats.median) / stats.mad
  }

  /**
   * Attendance anomaly evaluation respecting shift grace minutes, holidays, approved leaves/corrections,
   * remote work, and GPS uncertainty/drift (GPS drift is NEVER classified as fraud).
   */
  fun evaluateAttendanceEvents(
    tenantId: String,
    events: List<NormalizedOperationalEvent>,
    rules: Map<String, AnomalyRuleConfig>,
  ): List<AnomalyFinding> {
    val findings = mutableListOf<AnomalyFinding>()
    val geoRule = rules["RULE_ATT_GEOFENCE"]
    val timeRule = rules["RULE_ATT_PATTERN"]

    // Group by actor to prevent flagging single isolated occurrences as significant anomalies
    val eligible = events.filter { it.category == AnomalyCategory.ATTENDANCE && it.isEligibleForAnalysis }
    val byActor = eligible.groupBy { it.actorId }

    for ((actorId, actorEvents) in byActor) {
      if (geoRule?.isEnabled != false) {
        val distanceThreshold = geoRule?.thresholdValue ?: 250.0
        val geoDeviations =
          actorEvents.filter { ev ->
            val isRemote = ev.attributes["is_remote"] == "true"
            val isHolidayOrOff = ev.attributes["is_holiday_or_off"] == "true"
            val hasApprovedCorrection = ev.attributes["approved_correction"] == "true"
            val hasApprovedLeave = ev.attributes["approved_leave"] == "true"
            val dist = ev.attributes["distance_meters"]?.toDoubleOrNull() ?: 0.0
            val gpsAccuracy = ev.attributes["gps_accuracy_meters"]?.toDoubleOrNull() ?: 0.0
            // Respect GPS uncertainty & geofence buffer
            val effectiveExcess = dist - gpsAccuracy
            !isRemote && !isHolidayOrOff && !hasApprovedCorrection && !hasApprovedLeave && effectiveExcess > distanceThreshold
          }

        // Require repeated occurrences (>= 2) before raising a reviewable anomaly
        if (geoDeviations.size >= 2) {
          val maxExcess = geoDeviations.maxOf { (it.attributes["distance_meters"]?.toDoubleOrNull() ?: 0.0) - (it.attributes["gps_accuracy_meters"]?.toDoubleOrNull() ?: 0.0) }
          val first = geoDeviations.first()
          findings +=
            buildFinding(
              tenantId = tenantId,
              idempotencyKey = "att-geo-$actorId-${geoDeviations.size}",
              category = AnomalyCategory.ATTENDANCE,
              scope = SensitivityScope.HR_INVESTIGATION,
              title = "Pola Jarak Lokasi Absensi Berulang di Luar Kebijakan Geofence",
              explanation = "Terdeteksi ${geoDeviations.size} catatan absensi dengan jarak efektif melebihi batas geofence + toleransi akurasi GPS (deviasi maks ${maxExcess.roundToInt()} m). Diperlukan verifikasi lapangan/shift; hal ini belum membuktikan adanya pelanggaran.",
              limitations = "Akurasi GPS seluler dan kondisi bangunan dapat memengaruhi koordinat. Memerlukan konfirmasi supervisor atau bukti kerja lapangan.",
              rule = geoRule,
              defaultRuleId = "RULE_ATT_GEOFENCE",
              method = DetectionMethodType.PATTERN_SEQUENCE,
              severity = AnomalySeverity.MEDIUM,
              riskScore = (48 + geoDeviations.size * 8).coerceAtMost(78),
              confidenceScore = 0.72,
              factors = listOf("${geoDeviations.size} kejadian berulang", "Deviasi > ${distanceThreshold.roundToInt()}m setelah dikurangi akurasi GPS", "Bukan shift remote/hari libur/koreksi disetujui"),
              affectedProcess = "Absensi Harian & Geofence",
              departmentId = first.departmentId,
              branchId = first.branchId,
              subjectMasked = "${first.actorLabel} (${actorId.takeLast(4)})",
              events = geoDeviations,
              sourceTable = "attendance_records",
            )
        }
      }

      if (timeRule?.isEnabled != false) {
        val lateThreshold = (timeRule?.thresholdValue ?: 3.0).toInt()
        val repeatedLateOrPostEdit =
          actorEvents.filter { ev ->
            val isHolidayOrOff = ev.attributes["is_holiday_or_off"] == "true"
            val approvedLeave = ev.attributes["approved_leave"] == "true"
            val approvedCorr = ev.attributes["approved_correction"] == "true"
            val lateMin = ev.attributes["late_after_grace_min"]?.toIntOrNull() ?: 0
            val postFactChange = ev.attributes["post_fact_edit"] == "true"
            !isHolidayOrOff && !approvedLeave && ((lateMin > 0 && !approvedCorr) || (postFactChange && !approvedCorr))
          }
        if (repeatedLateOrPostEdit.size >= lateThreshold) {
          val first = repeatedLateOrPostEdit.first()
          findings +=
            buildFinding(
              tenantId = tenantId,
              idempotencyKey = "att-pattern-$actorId-${repeatedLateOrPostEdit.size}",
              category = AnomalyCategory.ATTENDANCE,
              scope = SensitivityScope.OPERATIONAL_AGGREGATE,
              title = "Pola Ketidakkonsistenan Jadwal & Koreksi Absensi Berulang",
              explanation = "Terdapat ${repeatedLateOrPostEdit.size} pola keterlambatan melewati masa tenggang shift atau perubahan waktu absensi tanpa koreksi disetujui. Indikasi operasional ini perlu ditinjau kesesuaian jadwalnya.",
              limitations = "Belum mencakup jadwal ad-hoc di luar sistem apabila penugasan lisan belum dimasukkan oleh supervisor.",
              rule = timeRule,
              defaultRuleId = "RULE_ATT_PATTERN",
              method = DetectionMethodType.PATTERN_SEQUENCE,
              severity = AnomalySeverity.LOW,
              riskScore = 38,
              confidenceScore = 0.68,
              factors = listOf("${repeatedLateOrPostEdit.size} kejadian melewati grace period", "Tidak tercatat hari libur/cuti"),
              affectedProcess = "Kehadiran & Shift",
              departmentId = first.departmentId,
              branchId = first.branchId,
              subjectMasked = "${first.actorLabel} (${actorId.takeLast(4)})",
              events = repeatedLateOrPostEdit,
              sourceTable = "attendance_records",
            )
        }
      }
    }
    return findings
  }

  /** Overtime anomaly detection using MAD/IQR unit baselines, duplicate request checks, and payroll cross-checks. */
  fun evaluateOvertimeEvents(
    tenantId: String,
    events: List<NormalizedOperationalEvent>,
    historicalUnitHours: List<Double>,
    rules: Map<String, AnomalyRuleConfig>,
  ): List<AnomalyFinding> {
    val findings = mutableListOf<AnomalyFinding>()
    val eligible = events.filter { it.category == AnomalyCategory.OVERTIME && it.isEligibleForAnalysis }
    val spikeRule = rules["RULE_OT_SPIKE_MAD"]
    val mismatchRule = rules["RULE_OT_PAYROLL_MISMATCH"]

    // Duplicate overtime request windows per actor + date
    val dupGroups =
      eligible
        .filter { !it.attributes["ot_date"].isNullOrBlank() }
        .groupBy { "${it.actorId}|${it.attributes["ot_date"]}|${it.attributes["shift_window"]}" }
        .filter { (_, g) -> g.size > 1 }

    dupGroups.forEach { (key, group) ->
      val first = group.first()
      findings +=
        buildFinding(
          tenantId = tenantId,
          idempotencyKey = "ot-dup-$key",
          category = AnomalyCategory.OVERTIME,
          scope = SensitivityScope.HR_INVESTIGATION,
          title = "Indikasi Duplikasi Pengajuan Overtime pada Jendela Shift Sama",
          explanation = "Ditemukan ${group.size} pengajuan lembur berbeda pada tanggal dan jendela shift yang sama (${first.attributes["ot_date"]}). Perlu verifikasi supervisor/HR sebelum persetujuan atau penggajian.",
          limitations = "Dapat terjadi bila karyawan mengajukan ulang revisi tanpa membatalkan pengajuan sebelumnya.",
          rule = mismatchRule,
          defaultRuleId = "RULE_OT_DUPLICATE",
          method = DetectionMethodType.DUPLICATE_CHECK,
          severity = AnomalySeverity.MEDIUM,
          riskScore = 64,
          confidenceScore = 0.89,
          factors = listOf("${group.size} pengajuan identik pada tanggal ${first.attributes["ot_date"]}", "Potensi penghitungan ganda jika semua disetujui"),
          affectedProcess = "Pengajuan & Persetujuan Lembur",
          departmentId = first.departmentId,
          branchId = first.branchId,
          subjectMasked = "${first.actorLabel} (${first.actorId.takeLast(4)})",
          events = group,
          sourceTable = "overtime_requests",
        )
    }

    // Statistical spike using historical unit baseline (MAD & IQR)
    val baseline = computeBaseline(historicalUnitHours)
    if (baseline != null && spikeRule?.isEnabled != false) {
      val zThreshold = spikeRule?.thresholdValue ?: 2.8
      eligible.forEach { ev ->
        val hrs = ev.numericValue ?: return@forEach
        val z = modifiedMadZScore(hrs, baseline)
        if (z > zThreshold && hrs > baseline.iqrUpperFence) {
          findings +=
            buildFinding(
              tenantId = tenantId,
              idempotencyKey = "ot-spike-${ev.sourceRecordId}",
              category = AnomalyCategory.OVERTIME,
              scope = SensitivityScope.OPERATIONAL_AGGREGATE,
              title = "Lonjakan Jam Overtime di Atas Baseline Historis Unit",
              explanation = "Nilai overtime periode ini (${hrs} jam) lebih tinggi dibandingkan baseline historis unit (median ${"%.1f".format(baseline.median)} jam, batas atas IQR ${"%.1f".format(baseline.iqrUpperFence)} jam). Temuan didasarkan pada perbandingan periode dan belum membuktikan pelanggaran.",
              limitations = "Bisa disebabkan proyek mendesak, penutupan buku, atau kekurangan personel sementara.",
              rule = spikeRule,
              defaultRuleId = "RULE_OT_SPIKE_MAD",
              method = DetectionMethodType.STATISTICAL_MAD,
              severity = AnomalySeverity.MEDIUM,
              riskScore = 58,
              confidenceScore = if (baseline.sampleCount >= 6) 0.81 else 0.56,
              factors = listOf("MAD z-score = ${"%.2f".format(z)} (> ${"%.1f".format(zThreshold)})", "Di atas IQR upper fence", "Sampel historis n=${baseline.sampleCount}"),
              affectedProcess = "Kapasitas & Biaya Lembur",
              departmentId = ev.departmentId,
              branchId = ev.branchId,
              subjectMasked = ev.departmentId ?: ev.actorLabel,
              events = listOf(ev),
              sourceTable = "overtime_requests",
            )
        }

        // Discrepancy between approved overtime hours and payroll calculation input
        val approvedHrs = ev.attributes["approved_hours"]?.toDoubleOrNull()
        val payrollHrs = ev.attributes["payroll_paid_hours"]?.toDoubleOrNull()
        if (approvedHrs != null && payrollHrs != null && abs(payrollHrs - approvedHrs) > 0.25) {
          findings +=
            buildFinding(
              tenantId = tenantId,
              idempotencyKey = "ot-pay-diff-${ev.sourceRecordId}",
              category = AnomalyCategory.OVERTIME,
              scope = SensitivityScope.PAYROLL_TRACE,
              title = "Selisih Jam Overtime Disetujui vs Input Perhitungan Payroll",
              explanation = "Terdapat perbedaan antara jam overtime yang disetujui (${approvedHrs}j) dengan jam yang masuk ke perhitungan payroll (${payrollHrs}j). Perlu verifikasi rekonsiliasi data sebelum finalisasi.",
              limitations = "Dapat berasal dari pembulatan kebijakan cut-off tanggal atau koreksi manual yang belum tersinkron.",
              rule = mismatchRule,
              defaultRuleId = "RULE_OT_PAYROLL_MISMATCH",
              method = DetectionMethodType.RULE_BASED,
              severity = AnomalySeverity.HIGH,
              riskScore = 82,
              confidenceScore = 0.92,
              factors = listOf("Disetujui: ${approvedHrs}j vs Payroll: ${payrollHrs}j", "Selisih ${"%.2f".format(abs(payrollHrs - approvedHrs))} jam"),
              affectedProcess = "Rekonsiliasi Overtime -> Payroll",
              departmentId = ev.departmentId,
              branchId = ev.branchId,
              subjectMasked = "${ev.actorLabel} (${ev.actorId.takeLast(4)})",
              events = listOf(ev),
              sourceTable = "overtime_requests & payroll_input_snapshots",
            )
        }
      }
    }
    return findings
  }

  /** Payroll anomaly detection integrated with Phase 09B traces, snapshot hashes, and rule versions. */
  fun evaluatePayrollEvents(
    tenantId: String,
    events: List<NormalizedOperationalEvent>,
    rules: Map<String, AnomalyRuleConfig>,
  ): List<AnomalyFinding> {
    val findings = mutableListOf<AnomalyFinding>()
    val eligible = events.filter { it.category == AnomalyCategory.PAYROLL && it.isEligibleForAnalysis }
    val varianceRule = rules["RULE_PAY_VARIANCE"]
    val integrityRule = rules["RULE_PAY_TRACE_INTEGRITY"]

    for (ev in eligible) {
      val hashMismatch = ev.attributes["snapshot_hash_mismatch"] == "true"
      val postApprovalChange = ev.attributes["post_approval_change"] == "true"
      val exportDiff = ev.attributes["accounting_export_diff_idr"]?.toDoubleOrNull() ?: 0.0
      val duplicateComp = ev.attributes["duplicate_component_code"]

      if ((hashMismatch || postApprovalChange) && integrityRule?.isEnabled != false) {
        findings +=
          buildFinding(
            tenantId = tenantId,
            idempotencyKey = "pay-integrity-${ev.sourceRecordId}",
            category = AnomalyCategory.PAYROLL,
            scope = SensitivityScope.PAYROLL_TRACE,
            title = if (postApprovalChange) "Perubahan Nilai Payroll Setelah Status Persetujuan / Kunci Periode" else "Ketidakcocokan Snapshot Hash Jejak Kalkulasi Phase 09B",
            explanation = "Terdeteksi indikasi ketidaksesuaian integritas antara snapshot input Phase 09B dan catatan run payroll saat ini. Perlu pemeriksaan langsung oleh Payroll & Finance Checker; sistem tidak mengubah angka payroll.",
            limitations = "Harus diverifikasi terhadap log koreksi resmi atau revisi tarif pajak akhir tahun (PMK 168/2023).",
            rule = integrityRule,
            defaultRuleId = "RULE_PAY_TRACE_INTEGRITY",
            method = DetectionMethodType.RULE_BASED,
            severity = AnomalySeverity.CRITICAL,
            riskScore = 94,
            confidenceScore = 0.95,
            factors = listOfNotNull(
              if (hashMismatch) "SHA-256 input snapshot tidak identik dengan trace tersimpan" else null,
              if (postApprovalChange) "Terjadi modifikasi nominal setelah persetujuan/lock" else null,
            ),
            affectedProcess = "Integritas Kalkulasi & Kunci Payroll",
            departmentId = ev.departmentId,
            branchId = ev.branchId,
            subjectMasked = ev.sourceRecordId,
            events = listOf(ev),
            sourceTable = "payroll_calculation_traces",
          )
      }

      if (!duplicateComp.isNullOrBlank()) {
        findings +=
          buildFinding(
            tenantId = tenantId,
            idempotencyKey = "pay-dup-$duplicateComp-${ev.sourceRecordId}",
            category = AnomalyCategory.PAYROLL,
            scope = SensitivityScope.PAYROLL_TRACE,
            title = "Duplikasi Komponen Gaji ($duplicateComp) pada Run Payroll",
            explanation = "Komponen '$duplicateComp' tercatat lebih dari satu kali pada snapshot karyawan dalam satu periode. Perlu verifikasi apakah merupakan tunjangan terpisah atau duplikasi input.",
            limitations = "Komponen penyesuaian retroaktif sah dapat muncul terpisah bila tidak dikonsolidasikan.",
            rule = integrityRule,
            defaultRuleId = "RULE_PAY_DUPLICATE_COMP",
            method = DetectionMethodType.DUPLICATE_CHECK,
            severity = AnomalySeverity.HIGH,
            riskScore = 84,
            confidenceScore = 0.91,
            factors = listOf("Kode komponen ganda: $duplicateComp"),
            affectedProcess = "Struktur Komponen Slip Gaji",
            departmentId = ev.departmentId,
            branchId = ev.branchId,
            subjectMasked = "${ev.actorLabel} (${ev.actorId.takeLast(4)})",
            events = listOf(ev),
            sourceTable = "payroll_calculation_traces",
          )
      }

      if (exportDiff > 0.0) {
        findings +=
          buildFinding(
            tenantId = tenantId,
            idempotencyKey = "pay-exp-diff-${ev.sourceRecordId}",
            category = AnomalyCategory.PAYROLL,
            scope = SensitivityScope.PAYROLL_TRACE,
            title = "Selisih Rekonsiliasi Payroll vs Accounting Journal Export",
            explanation = "Nominal total run payroll berbeda sebesar Rp ${exportDiff.roundToInt()} dibandingkan ringkasan ekspor jurnal akuntansi. Perlu rekonsiliasi oleh tim Finance.",
            limitations = "Selisih kecil dapat berasal dari aturan pembulatan per baris akun biaya.",
            rule = integrityRule,
            defaultRuleId = "RULE_PAY_ACCOUNTING_DIFF",
            method = DetectionMethodType.RULE_BASED,
            severity = AnomalySeverity.HIGH,
            riskScore = 86,
            confidenceScore = 0.93,
            factors = listOf("Selisih jurnal Rp ${exportDiff.roundToInt()}"),
            affectedProcess = "Accounting Export & Pembayaran",
            departmentId = ev.departmentId,
            branchId = ev.branchId,
            subjectMasked = ev.sourceRecordId,
            events = listOf(ev),
            sourceTable = "payroll_accounting_lines",
          )
      }

      // Period-over-period variance check respecting documented promotion, THR, or bonus/incentive
      val pctChange = ev.attributes["period_variance_pct"]?.toDoubleOrNull() ?: 0.0
      val hasLegitimateReason =
        ev.attributes["has_promotion_or_salary_change"] == "true" ||
          ev.attributes["includes_thr"] == "true" ||
          ev.attributes["includes_approved_bonus"] == "true"
      val varThreshold = varianceRule?.thresholdValue ?: 25.0
      if (varianceRule?.isEnabled != false && abs(pctChange) > varThreshold && !hasLegitimateReason) {
        findings +=
          buildFinding(
            tenantId = tenantId,
            idempotencyKey = "pay-var-${ev.sourceRecordId}",
            category = AnomalyCategory.PAYROLL,
            scope = SensitivityScope.PAYROLL_TRACE,
            title = "Varians Nominal Payroll Antarperiode Tanpa Catatan Kenaikan/THR/Bonus",
            explanation = "Nominal payroll berubah sebesar ${"%.1f".format(pctChange)}% dibanding periode sebelumnya tanpa penanda promosi, perubahan struktur gaji, THR, atau bonus yang terdokumentasi.",
            limitations = "Perlu pengecekan terhadap lembur sah atau penyesuaian pajak Pasal 17 bulan Desember (PMK 168/2023).",
            rule = varianceRule,
            defaultRuleId = "RULE_PAY_VARIANCE",
            method = DetectionMethodType.STATISTICAL_IQR,
            severity = AnomalySeverity.MEDIUM,
            riskScore = 66,
            confidenceScore = 0.78,
            factors = listOf("Varians ${"%.1f".format(pctChange)}% (> ${varThreshold.roundToInt()}%)", "Tidak ada flag promosi/THR/bonus"),
            affectedProcess = "Review Varians Payroll",
            departmentId = ev.departmentId,
            branchId = ev.branchId,
            subjectMasked = "${ev.actorLabel} (${ev.actorId.takeLast(4)})",
            events = listOf(ev),
            sourceTable = "payroll_variance_reports",
          )
      }
    }
    return findings
  }

  /** Workflow & approval anomaly detection integrated with Phase 09D versions & events. */
  fun evaluateWorkflowEvents(
    tenantId: String,
    events: List<NormalizedOperationalEvent>,
    rules: Map<String, AnomalyRuleConfig>,
  ): List<AnomalyFinding> {
    val findings = mutableListOf<AnomalyFinding>()
    val eligible = events.filter { it.category == AnomalyCategory.WORKFLOW && it.isEligibleForAnalysis }
    val wfRule = rules["RULE_WF_GOVERNANCE"]

    for (ev in eligible) {
      if (wfRule?.isEnabled == false) continue
      val isSelfApprovalAttempt = ev.attributes["self_approval_attempt"] == "true"
      val skippedMandatoryStep = ev.attributes["skipped_mandatory_step"] == "true"
      val repeatedDelegationCount = ev.attributes["repeated_delegation_count"]?.toIntOrNull() ?: 0
      val permittedByPolicy = ev.attributes["permitted_by_workflow_policy"] == "true"

      if (permittedByPolicy && !isSelfApprovalAttempt && !skippedMandatoryStep) continue

      if (isSelfApprovalAttempt || skippedMandatoryStep) {
        findings +=
          buildFinding(
            tenantId = tenantId,
            idempotencyKey = "wf-ctrl-${ev.sourceRecordId}",
            category = AnomalyCategory.WORKFLOW,
            scope = SensitivityScope.HR_INVESTIGATION,
            title = if (isSelfApprovalAttempt) "Percobaan Self-Approval pada Alur Persetujuan Terproteksi" else "Tahapan Persetujuan Wajib Terlewati pada Workflow",
            explanation = "Riwayat event Universal Workflow (Phase 09D) mencatat ${if (isSelfApprovalAttempt) "upaya persetujuan oleh pengaju sendiri" else "transisi yang melewati node persetujuan wajib"}. Sistem memblokir eksekusi otomatis; temuan perlu ditinjau untuk audit pengendalian internal.",
            limitations = "Pastikan apakah terdapat pengalihan hak akses darurat oleh Tenant Owner yang belum terdokumentasi.",
            rule = wfRule,
            defaultRuleId = "RULE_WF_GOVERNANCE",
            method = DetectionMethodType.RULE_BASED,
            severity = AnomalySeverity.HIGH,
            riskScore = 88,
            confidenceScore = 0.94,
            factors = listOf("Diverifikasi terhadap versi workflow terbit immutabel", "Kebijakan maker-checker / anti self-approval"),
            affectedProcess = "Universal Workflow Engine (Phase 09D)",
            departmentId = ev.departmentId,
            branchId = ev.branchId,
            subjectMasked = ev.sourceRecordId,
            events = listOf(ev),
            sourceTable = "workflow_events",
          )
      } else if (repeatedDelegationCount >= (wfRule?.thresholdValue?.toInt() ?: 4)) {
        findings +=
          buildFinding(
            tenantId = tenantId,
            idempotencyKey = "wf-deleg-${ev.sourceRecordId}",
            category = AnomalyCategory.WORKFLOW,
            scope = SensitivityScope.OPERATIONAL_AGGREGATE,
            title = "Pola Delegasi Persetujuan Berulang di Luar Kebiasaan Unit",
            explanation = "Tercatat $repeatedDelegationCount kali delegasi persetujuan berulang ke penerima yang sama dalam jendela waktu pendek. Perlu tinjauan apakah penyetuju utama sedang cuti/tugas atau perlu penyesuaian konfigurasi workflow.",
            limitations = "Delegasi sah saat cuti panjang atau perjalanan dinas adalah hal normal.",
            rule = wfRule,
            defaultRuleId = "RULE_WF_GOVERNANCE",
            method = DetectionMethodType.PATTERN_SEQUENCE,
            severity = AnomalySeverity.LOW,
            riskScore = 42,
            confidenceScore = 0.70,
            factors = listOf("$repeatedDelegationCount delegasi berulang", "Di luar pola rata-rata delegasi unit"),
            affectedProcess = "Delegasi Persetujuan",
            departmentId = ev.departmentId,
            branchId = ev.branchId,
            subjectMasked = ev.sourceRecordId,
            events = listOf(ev),
            sourceTable = "workflow_delegations",
          )
      }
    }
    return findings
  }

  /** Administrative & security anomaly detection from UI-06 audit logs & Phase 09E safety events. */
  fun evaluateAdminSecurityEvents(
    tenantId: String,
    events: List<NormalizedOperationalEvent>,
    rules: Map<String, AnomalyRuleConfig>,
  ): List<AnomalyFinding> {
    val findings = mutableListOf<AnomalyFinding>()
    val eligible = events.filter { it.category == AnomalyCategory.ADMIN_SECURITY && it.isEligibleForAnalysis }
    val adminRule = rules["RULE_ADM_SENSITIVE_CHANGE"]

    for (ev in eligible) {
      if (adminRule?.isEnabled == false) continue
      val actionType = ev.attributes["action_type"].orEmpty()
      val deniedCount = ev.attributes["repeated_denied_count"]?.toIntOrNull() ?: 0
      val nearCutoff = ev.attributes["near_payroll_cutoff"] == "true"

      if (actionType in setOf("BANK_ACCOUNT_CHANGED", "GEOFENCE_DISABLED", "BULK_EXPORT", "ROLE_ESCALATION")) {
        val sev = if (actionType == "BANK_ACCOUNT_CHANGED" && nearCutoff) AnomalySeverity.HIGH else AnomalySeverity.MEDIUM
        val score = if (sev == AnomalySeverity.HIGH) 85 else 62
        findings +=
          buildFinding(
            tenantId = tenantId,
            idempotencyKey = "adm-$actionType-${ev.sourceRecordId}",
            category = AnomalyCategory.ADMIN_SECURITY,
            scope = SensitivityScope.ADMIN_SECURITY,
            title = "Perubahan Administratif Sensitif: $actionType",
            explanation = "Tercatat aktivitas administratif sensitif ($actionType)${if (nearCutoff) " mendekati tanggal cut-off payroll" else ""}. Indikasi ini perlu diverifikasi oleh Tenant Owner/Admin atau penanggung jawab terkait sesuai prinsip maker-checker.",
            limitations = "Perubahan yang didahului tiket permintaan resmi karyawan atau pembaruan cabang adalah aktivitas sah.",
            rule = adminRule,
            defaultRuleId = "RULE_ADM_SENSITIVE_CHANGE",
            method = DetectionMethodType.RULE_BASED,
            severity = sev,
            riskScore = score,
            confidenceScore = 0.88,
            factors = listOfNotNull("Jenis aktivitas: $actionType", if (nearCutoff) "Mendekati cut-off payroll" else null),
            affectedProcess = "Keamanan & Administrasi Tenant",
            departmentId = ev.departmentId,
            branchId = ev.branchId,
            subjectMasked = "${ev.actorLabel} (${ev.actorId.takeLast(4)})",
            events = listOf(ev),
            sourceTable = "audit_logs",
          )
      }

      if (deniedCount >= (adminRule?.thresholdValue?.toInt() ?: 3)) {
        findings +=
          buildFinding(
            tenantId = tenantId,
            idempotencyKey = "adm-denied-${ev.actorId}-${ev.sourceRecordId}",
            category = AnomalyCategory.ADMIN_SECURITY,
            scope = SensitivityScope.ADMIN_SECURITY,
            title = "Percobaan Akses Ditolak Berulang ($deniedCount kali)",
            explanation = "Tercatat $deniedCount percobaan akses atau permintaan keamanan yang ditolak oleh kontrol otorisasi/AI Safety. Perlu verifikasi apakah terjadi kesalahan konfigurasi peran atau percobaan akses tidak sah.",
            limitations = "Dapat terjadi saat pengguna baru berganti peran dan mencoba membuka menu lama.",
            rule = adminRule,
            defaultRuleId = "RULE_ADM_REPEATED_DENIED",
            method = DetectionMethodType.PATTERN_SEQUENCE,
            severity = AnomalySeverity.MEDIUM,
            riskScore = 69,
            confidenceScore = 0.85,
            factors = listOf("$deniedCount penolakan otorisasi tercatat"),
            affectedProcess = "Kontrol Akses & RBAC",
            departmentId = ev.departmentId,
            branchId = ev.branchId,
            subjectMasked = "${ev.actorLabel} (${ev.actorId.takeLast(4)})",
            events = listOf(ev),
            sourceTable = "security_audit_events",
          )
      }
    }
    return findings
  }

  /** Converts incomplete/malformed normalized events into explicit DATA_QUALITY findings instead of false fraud signals. */
  fun evaluateDataQualityFindings(
    tenantId: String,
    normalized: List<NormalizedOperationalEvent>,
  ): List<AnomalyFinding> {
    val bad = normalized.filter { !it.isEligibleForAnalysis }
    if (bad.isEmpty()) return emptyList()
    return listOf(
      buildFinding(
        tenantId = tenantId,
        idempotencyKey = "dq-batch-${bad.size}-${bad.first().eventId}",
        category = AnomalyCategory.DATA_QUALITY,
        scope = SensitivityScope.OPERATIONAL_AGGREGATE,
        title = "Kendala Kualitas Data Sumber (${bad.size} Event Tidak Lengkap)",
        explanation = "Ditemukan ${bad.size} event dengan timestamp tidak valid, nilai negatif, atau identitas aktor kosong. Data tersebut dikecualikan dari deteksi anomali agar tidak menimbulkan kesimpulan yang menyesatkan.",
        limitations = "Perbaiki sinkronisasi data dari modul sumber sebelum menganalisis periode terkait.",
        rule = null,
        defaultRuleId = "RULE_DATA_QUALITY_GUARD",
        method = DetectionMethodType.DATA_QUALITY_GUARD,
        severity = AnomalySeverity.INFORMATIONAL,
        riskScore = 20,
        confidenceScore = 0.96,
        factors = bad.flatMap { it.qualityIssues }.distinct().take(4),
        affectedProcess = "Pipeline Normalisasi & Kualitas Data",
        departmentId = null,
        branchId = null,
        subjectMasked = "${bad.size} record sumber",
        events = bad,
        sourceTable = "anomaly_events",
      ).copy(confidenceLevel = EvidenceConfidenceLevel.INSUFFICIENT_DATA),
    )
  }

  private fun buildFinding(
    tenantId: String,
    idempotencyKey: String,
    category: AnomalyCategory,
    scope: SensitivityScope,
    title: String,
    explanation: String,
    limitations: String,
    rule: AnomalyRuleConfig?,
    defaultRuleId: String,
    method: DetectionMethodType,
    severity: AnomalySeverity,
    riskScore: Int,
    confidenceScore: Double,
    factors: List<String>,
    affectedProcess: String,
    departmentId: String?,
    branchId: String?,
    subjectMasked: String?,
    events: List<NormalizedOperationalEvent>,
    sourceTable: String,
  ): AnomalyFinding {
    val confLevel =
      when {
        confidenceScore >= 0.85 -> EvidenceConfidenceLevel.HIGH
        confidenceScore >= 0.65 -> EvidenceConfidenceLevel.MODERATE
        confidenceScore >= 0.40 -> EvidenceConfidenceLevel.LOW
        else -> EvidenceConfidenceLevel.INSUFFICIENT_DATA
      }
    return AnomalyFinding(
      id = "anm-$idempotencyKey",
      tenantId = tenantId,
      idempotencyKey = idempotencyKey,
      category = category,
      sensitivityScope = scope,
      title = title,
      explanation = explanation,
      limitations = limitations,
      ruleId = rule?.ruleId ?: defaultRuleId,
      ruleVersion = rule?.version ?: "v1.0",
      detectionMethod = rule?.method ?: method,
      detectionTimestampIso = events.firstOrNull()?.utcTimestampIso ?: "2026-12-27T09:00:00Z",
      severity = severity,
      riskScore = riskScore.coerceIn(0, 100),
      confidenceScore = confidenceScore.coerceIn(0.0, 1.0),
      confidenceLevel = confLevel,
      riskFactorBreakdown = factors,
      affectedProcess = affectedProcess,
      departmentId = departmentId,
      branchId = branchId,
      subjectRefMasked = subjectMasked,
      sourceEventIds = events.map { it.eventId },
      evidenceRefs =
        events.mapIndexed { idx, ev ->
          AnomalyEvidenceRef(
            id = "evd-$idempotencyKey-$idx",
            sourceTable = sourceTable,
            sourceRecordId = ev.sourceRecordId,
            summary = "${ev.sourceModule} • ${ev.utcTimestampIso} • actor=${ev.actorId.takeLast(6)}",
            capturedAtIso = ev.utcTimestampIso,
            snapshotHash = ev.attributes["snapshot_hash"],
          )
        },
    )
  }
}
