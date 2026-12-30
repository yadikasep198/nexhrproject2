package com.example.feature.attendance.overtime

import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

/**
 * NEXHR PHASE 02F — MODULAR, AUDITABLE & REPRODUCIBLE OVERTIME CALCULATION ENGINE
 *
 * Legal & Accuracy Guarantees:
 * - Uses `BigDecimal` exclusively (NEVER Float/Double for money).
 * - Aligns with PP 35/2021 Art. 31–32 baseline via configurable, versioned rules effective on `workDateIso`.
 * - NEVER assumes one formula for all workday types or work systems.
 * - NEVER fabricates compensation: if rule is missing, expired, `NEEDS_CONFIGURATION`, or wage base
 *   is missing/non-positive, returns `calculationStatus = NEEDS_CONFIGURATION` and `finalCompensationIdr = null`.
 * - Prevents double counting by subtracting break minutes and normal-shift overlap minutes.
 */
object OvertimeCalculationEngine {

  private val SIXTY = BigDecimal("60")
  private val ONE_SEVENTY_THREE = BigDecimal("173")

  /** Verified PP 35/2021 baseline rule factories (Companies must confirm PKB/PP/regulatory updates). */
  fun defaultVerifiedRules(tenantId: String, effectiveDateIso: String = "2021-02-02"): List<OvertimeCalculationRule> =
    listOf(
      OvertimeCalculationRule(
        id = "rule-pp35-wd-5d",
        tenantId = tenantId,
        ruleCode = "PP35_WORKDAY_5D",
        ruleVersion = PayrollCalculationEngine.OVERTIME_RULE_VERSION,
        ruleName = "PP 35/2021 Hari Kerja Normal (5 Hari)",
        effectiveDateIso = effectiveDateIso,
        workSystem = WorkSystemType.FIVE_DAY,
        workdayType = OvertimeDayCategory.WORKDAY,
        legalBasis = "PP No. 35 Tahun 2021 Pasal 31–32 (Hari Kerja Normal, 1/173 Upah Sebulan)",
        legalVerificationStatus = OvertimeCalculationStatus.VERIFIED,
        hourlyWageDivisor = ONE_SEVENTY_THREE,
        tiers =
          listOf(
            OvertimeMultiplierTier("Jam ke-1", BigDecimal.ONE, BigDecimal("1.5")),
            OvertimeMultiplierTier("Jam ke-2 dst.", null, BigDecimal("2.0")),
          ),
      ),
      OvertimeCalculationRule(
        id = "rule-pp35-wd-6d",
        tenantId = tenantId,
        ruleCode = "PP35_WORKDAY_6D",
        ruleVersion = PayrollCalculationEngine.OVERTIME_RULE_VERSION,
        ruleName = "PP 35/2021 Hari Kerja Normal (6 Hari)",
        effectiveDateIso = effectiveDateIso,
        workSystem = WorkSystemType.SIX_DAY,
        workdayType = OvertimeDayCategory.WORKDAY,
        legalBasis = "PP No. 35 Tahun 2021 Pasal 31–32 (Hari Kerja 6 Hari, 1/173 Upah Sebulan)",
        legalVerificationStatus = OvertimeCalculationStatus.VERIFIED,
        hourlyWageDivisor = ONE_SEVENTY_THREE,
        tiers =
          listOf(
            OvertimeMultiplierTier("Jam ke-1", BigDecimal.ONE, BigDecimal("1.5")),
            OvertimeMultiplierTier("Jam ke-2 dst.", null, BigDecimal("2.0")),
          ),
      ),
      OvertimeCalculationRule(
        id = "rule-pp35-rest-5d",
        tenantId = tenantId,
        ruleCode = "PP35_REST_5D",
        ruleVersion = PayrollCalculationEngine.OVERTIME_RULE_VERSION,
        ruleName = "PP 35/2021 Hari Istirahat Mingguan (5 Hari)",
        effectiveDateIso = effectiveDateIso,
        workSystem = WorkSystemType.FIVE_DAY,
        workdayType = OvertimeDayCategory.REST_DAY_5_DAYS,
        legalBasis = "PP No. 35 Tahun 2021 Pasal 31 ayat (1) huruf b angka 2 (5 Hari Kerja)",
        legalVerificationStatus = OvertimeCalculationStatus.VERIFIED,
        hourlyWageDivisor = ONE_SEVENTY_THREE,
        tiers =
          listOf(
            OvertimeMultiplierTier("Jam ke-1 s.d. ke-8", BigDecimal("8"), BigDecimal("2.0")),
            OvertimeMultiplierTier("Jam ke-9", BigDecimal("1"), BigDecimal("3.0")),
            OvertimeMultiplierTier("Jam ke-10 dst.", null, BigDecimal("4.0")),
          ),
      ),
      OvertimeCalculationRule(
        id = "rule-pp35-rest-6d",
        tenantId = tenantId,
        ruleCode = "PP35_REST_6D",
        ruleVersion = PayrollCalculationEngine.OVERTIME_RULE_VERSION,
        ruleName = "PP 35/2021 Hari Istirahat Mingguan (6 Hari)",
        effectiveDateIso = effectiveDateIso,
        workSystem = WorkSystemType.SIX_DAY,
        workdayType = OvertimeDayCategory.REST_DAY_6_DAYS,
        legalBasis = "PP No. 35 Tahun 2021 Pasal 31 ayat (1) huruf b angka 1 (6 Hari Kerja)",
        legalVerificationStatus = OvertimeCalculationStatus.VERIFIED,
        hourlyWageDivisor = ONE_SEVENTY_THREE,
        tiers =
          listOf(
            OvertimeMultiplierTier("Jam ke-1 s.d. ke-7", BigDecimal("7"), BigDecimal("2.0")),
            OvertimeMultiplierTier("Jam ke-8", BigDecimal("1"), BigDecimal("3.0")),
            OvertimeMultiplierTier("Jam ke-9 dst.", null, BigDecimal("4.0")),
          ),
      ),
      OvertimeCalculationRule(
        id = "rule-pp35-holiday-5d",
        tenantId = tenantId,
        ruleCode = "PP35_HOLIDAY_5D",
        ruleVersion = PayrollCalculationEngine.OVERTIME_RULE_VERSION,
        ruleName = "PP 35/2021 Hari Libur Nasional (5 Hari)",
        effectiveDateIso = effectiveDateIso,
        workSystem = WorkSystemType.FIVE_DAY,
        workdayType = OvertimeDayCategory.PUBLIC_HOLIDAY,
        legalBasis = "PP No. 35 Tahun 2021 Pasal 31 ayat (1) huruf b angka 2 (Hari Libur Resmi)",
        legalVerificationStatus = OvertimeCalculationStatus.VERIFIED,
        hourlyWageDivisor = ONE_SEVENTY_THREE,
        tiers =
          listOf(
            OvertimeMultiplierTier("Jam ke-1 s.d. ke-8", BigDecimal("8"), BigDecimal("2.0")),
            OvertimeMultiplierTier("Jam ke-9", BigDecimal("1"), BigDecimal("3.0")),
            OvertimeMultiplierTier("Jam ke-10 dst.", null, BigDecimal("4.0")),
          ),
      ),
    )

  /** Calculates net overtime minutes safely supporting overnight crossing midnight & anti double-counting. */
  fun calculateNetMinutes(
    startEpochMs: Long,
    endEpochMs: Long,
    breakMinutes: Int = 0,
    normalWorkOverlapMinutes: Int = 0,
  ): Int {
    if (endEpochMs <= startEpochMs) return 0
    val grossMinutes = ((endEpochMs - startEpochMs) / 60_000L).toInt()
    return (grossMinutes - breakMinutes.coerceAtLeast(0) - normalWorkOverlapMinutes.coerceAtLeast(0)).coerceAtLeast(0)
  }

  /** Calculates minute overlap between two [start, end] epoch intervals (normal shift vs overtime). */
  fun calculateOverlapMinutes(
    otStartMs: Long,
    otEndMs: Long,
    shiftStartMs: Long,
    shiftEndMs: Long,
  ): Int {
    val start = maxOf(otStartMs, shiftStartMs)
    val end = minOf(otEndMs, shiftEndMs)
    if (end <= start) return 0
    return ((end - start) / 60_000L).toInt()
  }

  fun applyRounding(rawMinutes: Int, policy: OvertimeRoundingPolicy): Int {
    val m = rawMinutes.coerceAtLeast(0)
    return when (policy) {
      OvertimeRoundingPolicy.EXACT_MINUTE -> m
      OvertimeRoundingPolicy.FLOOR_15_MIN -> (m / 15) * 15
      OvertimeRoundingPolicy.NEAREST_15_MIN -> ((m + 7) / 15) * 15
      OvertimeRoundingPolicy.CEIL_15_MIN -> if (m % 15 == 0) m else ((m / 15) + 1) * 15
      OvertimeRoundingPolicy.FLOOR_30_MIN -> (m / 30) * 30
    }
  }

  fun resolveEffectiveRule(
    rules: List<OvertimeCalculationRule>,
    tenantId: String,
    workdayType: OvertimeDayCategory,
    workSystem: WorkSystemType,
    workDateIso: String,
  ): OvertimeCalculationRule? =
    rules
      .filter { r ->
        r.tenantId == tenantId &&
          r.isActive &&
          r.workdayType == workdayType &&
          r.workSystem == workSystem &&
          r.effectiveDateIso <= workDateIso &&
          (r.expirationDateIso == null || r.expirationDateIso >= workDateIso)
      }
      .maxByOrNull { it.effectiveDateIso }

  /**
   * Reproducible calculation using the exact rule version effective on `request.workDateIso`.
   * Returns `NEEDS_CONFIGURATION` with `finalCompensationIdr = null` when:
   * - No active effective rule exists for the tenant, workday type, work system, and date.
   * - Rule has `legalVerificationStatus == NEEDS_CONFIGURATION` or empty tiers.
   * - `baseWageReference` is null or <= 0.
   */
  fun calculate(
    request: OvertimeRequest,
    minutes: Int,
    baseWageReference: BigDecimal?,
    wageComponents: List<String> = listOf("BASIC_SALARY", "FIXED_ALLOWANCE"),
    rule: OvertimeCalculationRule?,
    isFinal: Boolean,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): OvertimeCalculationResult {
    val safeMin = minutes.coerceAtLeast(0)
    if (
      rule == null ||
      rule.legalVerificationStatus != OvertimeCalculationStatus.VERIFIED ||
      rule.tiers.isEmpty() ||
      baseWageReference == null ||
      baseWageReference.signum() <= 0
    ) {
      val reason =
        when {
          rule == null ->
            "NEEDS CONFIGURATION: Tidak ada aturan lembur aktif yang berlaku pada ${request.workDateIso} untuk ${request.workSystem.label} / ${request.workdayType.label}."
          rule.legalVerificationStatus != OvertimeCalculationStatus.VERIFIED ->
            "NEEDS CONFIGURATION: Aturan ${rule.ruleCode} (${rule.ruleVersion}) belum terverifikasi secara hukum."
          rule.tiers.isEmpty() ->
            "NEEDS CONFIGURATION: Tier multiplier untuk aturan ${rule.ruleCode} belum dikonfigurasi."
          else ->
            "NEEDS CONFIGURATION: Referensi dasar upah (gaji pokok + tunjangan tetap) belum tersedia atau tidak valid."
        }
      return OvertimeCalculationResult(
        id = "otcalc-${UUID.randomUUID()}",
        tenantId = request.tenantId,
        overtimeRequestId = request.id,
        employeeId = request.employeeId,
        ruleId = rule?.id,
        ruleVersion = rule?.ruleVersion ?: "UNCONFIGURED",
        calculationStatus = OvertimeCalculationStatus.NEEDS_CONFIGURATION,
        workdayClassification = request.workdayType,
        workSystem = request.workSystem,
        baseWageReference = baseWageReference,
        applicableWageComponents = rule?.wageComponents ?: wageComponents,
        hourlyRateIdr = null,
        rawMinutes = safeMin,
        roundedMinutes = safeMin,
        overtimeHours = BigDecimal(safeMin).divide(SIXTY, 4, RoundingMode.HALF_UP),
        totalMultiplier = BigDecimal.ZERO,
        stages = emptyList(),
        roundingPolicy = rule?.roundingPolicy ?: OvertimeRoundingPolicy.EXACT_MINUTE,
        finalCompensationIdr = null,
        legalBasisNote = reason,
        isFinal = false,
        computedAtEpochMs = nowEpochMs,
      )
    }

    val roundedMin = applyRounding(safeMin, rule.roundingPolicy)
    val overtimeHours = BigDecimal(roundedMin).divide(SIXTY, 4, RoundingMode.HALF_UP)
    val hourlyRate = baseWageReference.divide(rule.hourlyWageDivisor, 6, RoundingMode.HALF_UP)

    var remaining = overtimeHours
    var totalMultiplier = BigDecimal.ZERO
    val stages = mutableListOf<OvertimeCalculationStage>()

    for (tier in rule.tiers) {
      if (remaining.signum() <= 0) break
      val slice = if (tier.upToHours == null) remaining else remaining.min(tier.upToHours)
      if (slice.signum() <= 0) continue
      val stageMult = slice.multiply(tier.multiplier)
      val stageAmount = PayrollCalculationEngine.roundIdr(hourlyRate.multiply(stageMult))
      totalMultiplier = totalMultiplier.add(stageMult)
      stages += OvertimeCalculationStage(tier.label, slice, tier.multiplier, stageAmount)
      remaining = remaining.subtract(slice)
    }

    val finalAmount = PayrollCalculationEngine.roundIdr(hourlyRate.multiply(totalMultiplier))
    return OvertimeCalculationResult(
      id = "otcalc-${UUID.randomUUID()}",
      tenantId = request.tenantId,
      overtimeRequestId = request.id,
      employeeId = request.employeeId,
      ruleId = rule.id,
      ruleVersion = rule.ruleVersion,
      calculationStatus = OvertimeCalculationStatus.VERIFIED,
      workdayClassification = request.workdayType,
      workSystem = request.workSystem,
      baseWageReference = baseWageReference,
      applicableWageComponents = rule.wageComponents,
      hourlyRateIdr = hourlyRate,
      rawMinutes = safeMin,
      roundedMinutes = roundedMin,
      overtimeHours = overtimeHours,
      totalMultiplier = totalMultiplier.setScale(4, RoundingMode.HALF_UP),
      stages = stages,
      roundingPolicy = rule.roundingPolicy,
      finalCompensationIdr = finalAmount,
      legalBasisNote = "${rule.legalBasis} [${rule.ruleVersion}]",
      isFinal = isFinal,
      computedAtEpochMs = nowEpochMs,
    )
  }

  /** Re-runs calculation using a pinned rule snapshot to prove reproducibility. */
  fun reproduce(
    request: OvertimeRequest,
    previous: OvertimeCalculationResult,
    pinnedRule: OvertimeCalculationRule?,
  ): OvertimeCalculationResult =
    calculate(
      request = request,
      minutes = previous.rawMinutes,
      baseWageReference = previous.baseWageReference,
      wageComponents = previous.applicableWageComponents,
      rule = pinnedRule,
      isFinal = previous.isFinal,
      nowEpochMs = previous.computedAtEpochMs,
    )
}
