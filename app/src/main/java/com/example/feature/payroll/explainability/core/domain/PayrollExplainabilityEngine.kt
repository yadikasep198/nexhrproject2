package com.example.feature.payroll.explainability.core.domain

import com.example.feature.payroll.core.domain.AttendanceSnapshotInput
import com.example.feature.payroll.core.domain.BpjsRuleVersion
import com.example.feature.payroll.core.domain.ComponentCategory
import com.example.feature.payroll.core.domain.EmployeePayrollProfile
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.OvertimeInput
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollPeriod
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.core.domain.ReimbursementClaim
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest

/**
 * Deterministic additional component inputs supported by Phase 09B explainability
 * without modifying existing UI-05 EmployeePayrollProfile signatures.
 */
data class AdditionalComponentInputs(
  val eligibleWorkingDays: Int? = null,
  val positionAllowance: BigDecimal = BigDecimal.ZERO,
  val mealAllowance: BigDecimal = BigDecimal.ZERO,
  val transportAllowance: BigDecimal = BigDecimal.ZERO,
  val incentiveAmount: BigDecimal = BigDecimal.ZERO,
  val bonusAmount: BigDecimal = BigDecimal.ZERO,
  val commissionAmount: BigDecimal = BigDecimal.ZERO,
  val otherTaxableIncome: BigDecimal = BigDecimal.ZERO,
  val otherNonTaxableIncome: BigDecimal = BigDecimal.ZERO,
  val absenceDays: Int = 0,
  val otherAuthorizedDeduction: BigDecimal = BigDecimal.ZERO,
  val otherAuthorizedDeductionLabel: String = "Potongan Resmi Lainnya",
  val includeThrEvaluation: Boolean = false,
  val thrCompanyPolicyRef: String = "POL-THR-2026.1",
  val companyPolicyRef: String = "POL-PAY-2026.1",
  val taxRateAdjustmentPercent: BigDecimal? = null,
)

/**
 * NexHR Phase 09B — Deterministic Payroll Explainability Engine.
 * - Uses BigDecimal exclusively via MonetaryPolicy (NEVER Float/Double).
 * - Every calculation trace links to versioned formulas & Phase 09A regulatory references.
 * - Supports full reproducibility verification via SHA-256 input snapshot hashes.
 */
object PayrollExplainabilityEngine {

  const val ENGINE_VERSION = "NEX-EXPL-2026.1"
  const val FORMULA_VERSION = "FORM-ID-EXPL-1.0"
  const val TAX_REG_REF_ID = "reg-pmk168-2023"
  const val TER_REG_REF_ID = "reg-pp58-2023"
  const val BPJS_REG_REF_ID = "reg-uu24-2011"
  const val OVERTIME_REG_REF_ID = "reg-pp35-2021"
  const val WAGE_REG_REF_ID = "reg-pp36-2021"
  const val THR_REG_REF_ID = "reg-permenaker6-2016"

  private val ONE_HUNDRED = BigDecimal("100")
  private val HOURS_DIVISOR = BigDecimal("173")
  private val TWELVE = BigDecimal("12")
  private val MAX_BIAYA_JABATAN_ANNUAL = BigDecimal("6000000")
  private val BIAYA_JABATAN_RATE = BigDecimal("0.05")
  private val MATERIAL_VARIANCE_PCT = BigDecimal("5")

  /** Versioned component definitions aligned with Indonesian tax & BPJS treatments. */
  val componentCatalog: List<ComponentDefinitionVersion> =
    listOf(
      ComponentDefinitionVersion("BASIC", "v1.0", "Gaji Pokok", ComponentCategory.EARNING, "Bulanan / Prorata Hari Kerja", "FORM_BASIC_PRORATE", FORMULA_VERSION, true, "Objek Pajak PPh 21", true, true, "Masuk Dasar BPJS Kes & TK", WAGE_REG_REF_ID, "POL-PAY-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("ALLOW_POS", "v1.0", "Tunjangan Jabatan", ComponentCategory.EARNING, "Tetap Bulanan", "FORM_FIXED_ALLOWANCE", FORMULA_VERSION, true, "Objek Pajak PPh 21", true, true, "Masuk Dasar BPJS Kes & TK", WAGE_REG_REF_ID, "POL-PAY-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("ALLOW_MEAL", "v1.0", "Tunjangan Makan", ComponentCategory.EARNING, "Tidak Tetap / Kehadiran", "FORM_NON_FIXED_ALLOWANCE", FORMULA_VERSION, true, "Objek Pajak PPh 21", false, false, "Tidak Masuk Dasar Upah Tetap BPJS", WAGE_REG_REF_ID, "POL-PAY-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("ALLOW_TRANS", "v1.0", "Tunjangan Transport", ComponentCategory.EARNING, "Tidak Tetap / Kehadiran", "FORM_NON_FIXED_ALLOWANCE", FORMULA_VERSION, true, "Objek Pajak PPh 21", false, false, "Tidak Masuk Dasar Upah Tetap BPJS", WAGE_REG_REF_ID, "POL-PAY-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("ALLOW_VAR", "v1.0", "Tunjangan Tidak Tetap Lainnya", ComponentCategory.EARNING, "Periode Berjalan", "FORM_NON_FIXED_ALLOWANCE", FORMULA_VERSION, true, "Objek Pajak PPh 21", false, false, "Tidak Masuk Dasar BPJS", WAGE_REG_REF_ID, "POL-PAY-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("OVERTIME", "v1.0", "Upah Lembur (Disetujui)", ComponentCategory.EARNING, "1/173 × Upah Tetap × Pengali Jam", "FORM_OVERTIME_PP35", "PP35-2021-Art31-32-v1", true, "Objek Pajak PPh 21", false, false, "Tidak Masuk Dasar BPJS", OVERTIME_REG_REF_ID, "POL-OT-2026.1", "2021-02-02", false),
      ComponentDefinitionVersion("INCENTIVE", "v1.0", "Insentif Kinerja", ComponentCategory.EARNING, "Nominal Variabel Disetujui", "FORM_VARIABLE_BONUS", FORMULA_VERSION, true, "Objek Pajak PPh 21", false, false, "Tidak Masuk Dasar BPJS", WAGE_REG_REF_ID, "POL-PAY-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("BONUS", "v1.0", "Bonus", ComponentCategory.EARNING, "Nominal Penghargaan / Tahunan", "FORM_VARIABLE_BONUS", FORMULA_VERSION, true, "Objek Pajak PPh 21", false, false, "Tidak Masuk Dasar BPJS", TAX_REG_REF_ID, "POL-PAY-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("COMMISSION", "v1.0", "Komisi", ComponentCategory.EARNING, "Nominal Penjualan / Target", "FORM_VARIABLE_BONUS", FORMULA_VERSION, true, "Objek Pajak PPh 21", false, false, "Tidak Masuk Dasar BPJS", TAX_REG_REF_ID, "POL-PAY-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("REIMB", "v1.0", "Reimbursement Disetujui", ComponentCategory.EARNING, "Klaim Aktual Terverifikasi", "FORM_REIMB_NON_TAX", FORMULA_VERSION, false, "Bukan Objek Pajak (Sesuai Bukti)", false, false, "Tidak Masuk Dasar BPJS", TAX_REG_REF_ID, "POL-REIMB-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("THR", "v1.0", "Tunjangan Hari Raya (THR)", ComponentCategory.EARNING, "Proporsional / 1× Upah Tetap", "FORM_THR_PMK6", "PERMENAKER-6-2016-v1", true, "Objek Pajak PPh 21", false, false, "Tidak Masuk Dasar BPJS", THR_REG_REF_ID, "POL-THR-2026.1", "2016-03-08", false),
      ComponentDefinitionVersion("BPJS_KES_EEE", "v1.0", "Potongan BPJS Kesehatan", ComponentCategory.DEDUCTION, "% Karyawan × Upah Tetap (Plafon)", "FORM_BPJS_KES", "BPJS-ID-2026.1", false, "Bukan Pengurang Bruto TER", true, false, "Program BPJS Kesehatan", BPJS_REG_REF_ID, null, "2026-03-01", false),
      ComponentDefinitionVersion("BPJS_JHT_EEE", "v1.0", "Potongan BPJS TK JHT", ComponentCategory.DEDUCTION, "% Karyawan × Upah Tetap", "FORM_BPJS_JHT", "BPJS-ID-2026.1", false, "Pengurang Rekonsiliasi Tahunan", false, true, "Program BPJS TK JHT", BPJS_REG_REF_ID, null, "2026-03-01", false),
      ComponentDefinitionVersion("BPJS_JP_EEE", "v1.0", "Potongan BPJS TK JP", ComponentCategory.DEDUCTION, "% Karyawan × Upah Tetap (Plafon)", "FORM_BPJS_JP", "BPJS-ID-2026.1", false, "Pengurang Rekonsiliasi Tahunan", false, true, "Program BPJS TK JP", BPJS_REG_REF_ID, null, "2026-03-01", false),
      ComponentDefinitionVersion("UNPAID_LEAVE", "v1.0", "Potongan Cuti Tanpa Gaji", ComponentCategory.DEDUCTION, "Hari Cuti / Hari Jadwal × Upah Tetap", "FORM_UNPAID_LEAVE", FORMULA_VERSION, false, "Mengurangi Bruto Kena Pajak", false, false, "Tidak Mengubah Status Kepesertaan", WAGE_REG_REF_ID, "POL-LEAVE-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("ABSENCE", "v1.0", "Potongan Ketidakhadiran", ComponentCategory.DEDUCTION, "Hari Mangkir / Hari Jadwal × Upah Tetap", "FORM_ABSENCE_DED", FORMULA_VERSION, false, "Mengurangi Bruto Kena Pajak", false, false, "Tidak Mengubah Status Kepesertaan", WAGE_REG_REF_ID, "POL-ATT-2026.1", "2026-01-01", false),
      ComponentDefinitionVersion("LOAN", "v1.0", "Cicilan Pinjaman Karyawan", ComponentCategory.DEDUCTION, "Jadwal Potongan Disetujui", "FORM_LOAN_DED", FORMULA_VERSION, false, "Setelah Pajak", false, false, "Tidak Masuk Dasar BPJS", null, "POL-LOAN-2026.1", "2026-01-01", true),
      ComponentDefinitionVersion("PPH21", "v1.0", "PPh 21", ComponentCategory.DEDUCTION, "TER Bulanan (1–11) / Pasal 17 (Des)", "FORM_PPH21_PMK168", "PP58-2023/PMK168-2023-v1", false, "Kewajiban Pemotongan Pajak", false, false, "Tidak Masuk Dasar BPJS", TAX_REG_REF_ID, null, "2024-01-01", false),
    )

  /**
   * Computes a deterministic SHA-256 hash over canonical inputs, rule versions, and engine version
   * so historical runs can be cryptographically verified for reproducibility.
   */
  fun computeSnapshotHash(
    period: PayrollPeriod,
    profile: EmployeePayrollProfile,
    attendance: AttendanceSnapshotInput?,
    overtimes: List<OvertimeInput>,
    reimbursements: List<ReimbursementClaim>,
    extras: AdditionalComponentInputs,
    bpjsRule: BpjsRuleVersion,
    ytdTaxWithheldBefore: BigDecimal,
  ): String {
    val canonical =
      listOf(
        ENGINE_VERSION,
        FORMULA_VERSION,
        period.id,
        period.taxMonth.toString(),
        profile.employeeId,
        profile.basicSalary.toPlainString(),
        profile.fixedAllowance.toPlainString(),
        profile.variableAllowances.toPlainString(),
        profile.ptkpStatus.code,
        profile.isPermanentEmployee.toString(),
        profile.bpjsKesEnrolled.toString(),
        profile.bpjsTkJhtEnrolled.toString(),
        profile.bpjsTkJpEnrolled.toString(),
        profile.bpjsTkJkkRatePercent.toPlainString(),
        profile.bpjsTkJkmEnrolled.toString(),
        attendance?.workingDaysScheduled?.toString() ?: "null",
        attendance?.presentDays?.toString() ?: "null",
        attendance?.unpaidLeaveDays?.toString() ?: "null",
        overtimes.filter { it.isApproved }.sortedBy { it.id }.joinToString(",") { "${it.id}:${it.dayCategory.name}:${it.hours.toPlainString()}" },
        reimbursements.filter { it.approvalStatus == "APPROVED" && !it.isDuplicateFlagged }.sortedBy { it.id }.joinToString(",") { "${it.id}:${it.amount.toPlainString()}" },
        extras.eligibleWorkingDays?.toString() ?: "full",
        extras.positionAllowance.toPlainString(),
        extras.mealAllowance.toPlainString(),
        extras.transportAllowance.toPlainString(),
        extras.incentiveAmount.toPlainString(),
        extras.bonusAmount.toPlainString(),
        extras.commissionAmount.toPlainString(),
        extras.otherTaxableIncome.toPlainString(),
        extras.otherNonTaxableIncome.toPlainString(),
        extras.absenceDays.toString(),
        extras.otherAuthorizedDeduction.toPlainString(),
        extras.taxRateAdjustmentPercent?.toPlainString() ?: "none",
        bpjsRule.version,
        ytdTaxWithheldBefore.toPlainString(),
      ).joinToString("|")

    val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }

  /** Builds a complete, deterministic, immutable-ready trace bundle for one employee payroll record. */
  fun buildEmployeeTraceBundle(
    period: PayrollPeriod,
    profile: EmployeePayrollProfile,
    attendance: AttendanceSnapshotInput?,
    overtimes: List<OvertimeInput>,
    reimbursements: List<ReimbursementClaim>,
    extras: AdditionalComponentInputs = AdditionalComponentInputs(),
    bpjsRule: BpjsRuleVersion = PayrollCalculationEngine.defaultBpjsRule2026,
    ytdTaxWithheldBefore: BigDecimal = BigDecimal.ZERO,
    runId: String = "run-${period.id}",
    idempotencyKey: String = "idem-${period.id}-${profile.employeeId}",
    calculatedAtIso: String = "2026-12-27T08:00:00Z",
    isFinalizedImmutable: Boolean = period.isLocked || period.status == PayrollStatus.LOCKED || period.status == PayrollStatus.PAID,
    isSimulationOnly: Boolean = false,
    approvalActorName: String? = null,
    approvedAtLabel: String? = null,
    correctionCount: Int = 0,
  ): PayrollTraceBundle {
    val traceStatus =
      when {
        isSimulationOnly -> TraceCalculationStatus.SIMULATION_ONLY
        isFinalizedImmutable -> TraceCalculationStatus.FINALIZED_IMMUTABLE
        period.status == PayrollStatus.PENDING_APPROVAL -> TraceCalculationStatus.PENDING_APPROVAL
        else -> TraceCalculationStatus.CALCULATED
      }

    val snapshotHash =
      computeSnapshotHash(period, profile, attendance, overtimes, reimbursements, extras, bpjsRule, ytdTaxWithheldBefore)

    val traces = mutableListOf<PayrollCalculationTrace>()
    val taxableCashComponents = mutableListOf<Pair<String, BigDecimal>>()
    val nonTaxableComponents = mutableListOf<Pair<String, BigDecimal>>()

    fun addTrace(
      code: String,
      label: String,
      category: ComponentCategory,
      inputs: Map<String, String>,
      inputSource: String,
      formulaId: String,
      formulaVersion: String = FORMULA_VERSION,
      ruleId: String,
      ruleVersion: String,
      regulatoryRefId: String?,
      companyPolicyRef: String?,
      effectiveDateIso: String,
      steps: List<CalculationStepTrace>,
      amount: BigDecimal,
      isTaxable: Boolean,
      taxTreatmentLabel: String,
      bpjsTreatmentLabel: String,
      isEmployerOnly: Boolean = false,
      isRuleVerified: Boolean = false,
    ) {
      val safeAmount = MonetaryPolicy.normalizeNonNegative(amount)
      if (safeAmount.signum() == 0 && code != "BASIC") return
      traces +=
        PayrollCalculationTrace(
          id = "tr-$runId-${profile.employeeId}-$code",
          tenantId = period.tenantId,
          periodId = period.id,
          periodName = period.name,
          runId = runId,
          employeeId = profile.employeeId,
          componentCode = code,
          componentLabel = label,
          componentCategory = category,
          inputValues = inputs,
          inputSource = inputSource,
          formulaId = formulaId,
          formulaVersion = formulaVersion,
          appliedRuleId = ruleId,
          ruleVersion = ruleVersion,
          regulatoryRefId = regulatoryRefId,
          companyPolicyRef = companyPolicyRef,
          effectiveDateIso = effectiveDateIso,
          steps = steps,
          finalAmount = safeAmount,
          calculatedAtIso = calculatedAtIso,
          engineVersion = ENGINE_VERSION,
          status = traceStatus,
          isTaxable = isTaxable,
          taxTreatmentLabel = taxTreatmentLabel,
          bpjsTreatmentLabel = bpjsTreatmentLabel,
          isEmployerContributionOnly = isEmployerOnly,
          isRuleVerifiedForProduction = isRuleVerified,
          isReadOnlyHistorical = isFinalizedImmutable && !isSimulationOnly,
        )
      if (category == ComponentCategory.EARNING && !isEmployerOnly && safeAmount.signum() > 0) {
        if (isTaxable) taxableCashComponents += label to safeAmount
        else nonTaxableComponents += label to safeAmount
      }
    }

    // 1. Basic salary (supports full month & prorated working days)
    val scheduledDays = (attendance?.workingDaysScheduled ?: 22).coerceAtLeast(1)
    val eligibleDays = (extras.eligibleWorkingDays ?: scheduledDays).coerceIn(0, scheduledDays)
    val basicAmount =
      if (eligibleDays < scheduledDays) {
        MonetaryPolicy.normalizeFinal(
          profile.basicSalary
            .multiply(BigDecimal(eligibleDays))
            .divide(BigDecimal(scheduledDays), MonetaryPolicy.INTERMEDIATE_SCALE, MonetaryPolicy.ROUNDING_MODE)
        )
      } else {
        MonetaryPolicy.normalizeFinal(profile.basicSalary)
      }
    addTrace(
      code = "BASIC",
      label = if (eligibleDays < scheduledDays) "Gaji Pokok (Prorata $eligibleDays/$scheduledDays hari)" else "Gaji Pokok",
      category = ComponentCategory.EARNING,
      inputs = mapOf(
        "monthly_basic_salary" to formatPlainIdr(profile.basicSalary),
        "scheduled_working_days" to scheduledDays.toString(),
        "eligible_working_days" to eligibleDays.toString(),
      ),
      inputSource = "salary_profiles & attendance_snapshots",
      formulaId = "FORM_BASIC_PRORATE",
      ruleId = "RULE_WAGE_BASIC",
      ruleVersion = "WAGE-2026.1",
      regulatoryRefId = WAGE_REG_REF_ID,
      companyPolicyRef = extras.companyPolicyRef,
      effectiveDateIso = profile.effectiveDateIso,
      steps =
        if (eligibleDays < scheduledDays) {
          listOf(
            CalculationStepTrace(1, "Dasar gaji pokok bulanan", "Gaji Pokok Bulanan", formatPlainIdr(profile.basicSalary)),
            CalculationStepTrace(2, "Faktor prorata hari kerja", "$eligibleDays / $scheduledDays", BigDecimal(eligibleDays).divide(BigDecimal(scheduledDays), 4, RoundingMode.HALF_UP).toPlainString()),
            CalculationStepTrace(3, "Hasil prorata (HALF_UP)", "${formatPlainIdr(profile.basicSalary)} × $eligibleDays / $scheduledDays", formatPlainIdr(basicAmount)),
          )
        } else {
          listOf(
            CalculationStepTrace(1, "Gaji pokok penuh periode", "Grade ${profile.salaryGrade} • Efektif ${profile.effectiveDateIso}", formatPlainIdr(basicAmount)),
          )
        },
      amount = basicAmount,
      isTaxable = true,
      taxTreatmentLabel = "Objek Pajak PPh 21",
      bpjsTreatmentLabel = "Masuk Dasar BPJS Kes & TK",
    )

    // 2. Fixed & Position Allowance
    val effectiveFixedAllowance =
      if (extras.positionAllowance.signum() > 0) extras.positionAllowance else profile.fixedAllowance
    if (effectiveFixedAllowance.signum() > 0) {
      addTrace(
        code = if (extras.positionAllowance.signum() > 0) "ALLOW_POS" else "ALLOW_FIX",
        label = if (extras.positionAllowance.signum() > 0) "Tunjangan Jabatan (Tetap)" else "Tunjangan Tetap / Jabatan",
        category = ComponentCategory.EARNING,
        inputs = mapOf("fixed_allowance" to formatPlainIdr(effectiveFixedAllowance)),
        inputSource = "salary_profiles",
        formulaId = "FORM_FIXED_ALLOWANCE",
        ruleId = "RULE_ALLOW_FIXED",
        ruleVersion = "WAGE-2026.1",
        regulatoryRefId = WAGE_REG_REF_ID,
        companyPolicyRef = extras.companyPolicyRef,
        effectiveDateIso = profile.effectiveDateIso,
        steps = listOf(CalculationStepTrace(1, "Tunjangan tetap tidak bergantung kehadiran", "Fixed Allowance", formatPlainIdr(effectiveFixedAllowance))),
        amount = effectiveFixedAllowance,
        isTaxable = true,
        taxTreatmentLabel = "Objek Pajak PPh 21",
        bpjsTreatmentLabel = "Masuk Dasar Upah Tetap BPJS & Lembur",
      )
    }

    // 3. Non-fixed Allowances (Meal, Transport, Other Variable)
    val explicitVarTotal = extras.mealAllowance.add(extras.transportAllowance)
    if (extras.mealAllowance.signum() > 0) {
      addTrace(
        code = "ALLOW_MEAL",
        label = "Tunjangan Makan",
        category = ComponentCategory.EARNING,
        inputs = mapOf("meal_allowance" to formatPlainIdr(extras.mealAllowance)),
        inputSource = "salary_components & attendance_snapshots",
        formulaId = "FORM_NON_FIXED_ALLOWANCE",
        ruleId = "RULE_ALLOW_MEAL",
        ruleVersion = "COMP-2026.1",
        regulatoryRefId = WAGE_REG_REF_ID,
        companyPolicyRef = extras.companyPolicyRef,
        effectiveDateIso = profile.effectiveDateIso,
        steps = listOf(CalculationStepTrace(1, "Nominal tunjangan makan periode berjalan", "Meal Allowance", formatPlainIdr(extras.mealAllowance))),
        amount = extras.mealAllowance,
        isTaxable = true,
        taxTreatmentLabel = "Objek Pajak PPh 21",
        bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS (Tidak Tetap)",
      )
    }
    if (extras.transportAllowance.signum() > 0) {
      addTrace(
        code = "ALLOW_TRANS",
        label = "Tunjangan Transport",
        category = ComponentCategory.EARNING,
        inputs = mapOf("transport_allowance" to formatPlainIdr(extras.transportAllowance)),
        inputSource = "salary_components & attendance_snapshots",
        formulaId = "FORM_NON_FIXED_ALLOWANCE",
        ruleId = "RULE_ALLOW_TRANS",
        ruleVersion = "COMP-2026.1",
        regulatoryRefId = WAGE_REG_REF_ID,
        companyPolicyRef = extras.companyPolicyRef,
        effectiveDateIso = profile.effectiveDateIso,
        steps = listOf(CalculationStepTrace(1, "Nominal tunjangan transport periode berjalan", "Transport Allowance", formatPlainIdr(extras.transportAllowance))),
        amount = extras.transportAllowance,
        isTaxable = true,
        taxTreatmentLabel = "Objek Pajak PPh 21",
        bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS (Tidak Tetap)",
      )
    }
    val remainingVar = profile.variableAllowances.subtract(explicitVarTotal).max(BigDecimal.ZERO)
    if (remainingVar.signum() > 0) {
      addTrace(
        code = "ALLOW_VAR",
        label = "Tunjangan Tidak Tetap (Transport/Makan)",
        category = ComponentCategory.EARNING,
        inputs = mapOf("variable_allowances" to formatPlainIdr(remainingVar)),
        inputSource = "salary_profiles",
        formulaId = "FORM_NON_FIXED_ALLOWANCE",
        ruleId = "RULE_ALLOW_VAR",
        ruleVersion = "COMP-2026.1",
        regulatoryRefId = WAGE_REG_REF_ID,
        companyPolicyRef = extras.companyPolicyRef,
        effectiveDateIso = profile.effectiveDateIso,
        steps = listOf(CalculationStepTrace(1, "Tunjangan variabel periode berjalan", "Variable Allowances", formatPlainIdr(remainingVar))),
        amount = remainingVar,
        isTaxable = true,
        taxTreatmentLabel = "Objek Pajak PPh 21",
        bpjsTreatmentLabel = "Tidak Masuk Dasar Upah Tetap BPJS",
      )
    }

    // 4. Approved Overtime (PP 35/2021)
    val approvedOvertimes = overtimes.filter { it.isApproved && it.hours.signum() > 0 }
    val fixedWageBaseForOt = profile.basicSalary.add(effectiveFixedAllowance)
    if (approvedOvertimes.isNotEmpty()) {
      val hourlyRate = fixedWageBaseForOt.divide(HOURS_DIVISOR, MonetaryPolicy.INTERMEDIATE_SCALE, MonetaryPolicy.ROUNDING_MODE)
      var totalMultiplier = BigDecimal.ZERO
      val steps = mutableListOf(
        CalculationStepTrace(1, "Dasar upah sejam (1/173 × upah tetap)", "${formatPlainIdr(fixedWageBaseForOt)} / 173", formatPlainIdr(hourlyRate)),
      )
      approvedOvertimes.forEachIndexed { idx, ot ->
        val mult = computeOvertimeMultiplier(ot.dayCategory, ot.hours)
        totalMultiplier = totalMultiplier.add(mult)
        steps += CalculationStepTrace(idx + 2, "Lembur ${ot.dateIso} (${ot.dayCategory.label})", "${ot.hours.stripTrailingZeros().toPlainString()} jam", "${mult.stripTrailingZeros().toPlainString()}×")
      }
      val otPay = MonetaryPolicy.normalizeFinal(hourlyRate.multiply(totalMultiplier))
      steps += CalculationStepTrace(steps.size + 1, "Total upah lembur (HALF_UP)", "${formatPlainIdr(hourlyRate)} × ${totalMultiplier.stripTrailingZeros().toPlainString()}", formatPlainIdr(otPay))
      addTrace(
        code = "OVERTIME",
        label = "Upah Lembur (Disetujui)",
        category = ComponentCategory.EARNING,
        inputs = mapOf(
          "approved_items" to approvedOvertimes.size.toString(),
          "unapproved_ignored" to overtimes.count { !it.isApproved }.toString(),
          "hourly_base" to formatPlainIdr(hourlyRate),
          "total_multiplier" to totalMultiplier.stripTrailingZeros().toPlainString(),
        ),
        inputSource = "overtime_requests (approved only)",
        formulaId = "FORM_OVERTIME_PP35",
        formulaVersion = PayrollCalculationEngine.OVERTIME_RULE_VERSION,
        ruleId = "RULE_OVERTIME_PP35",
        ruleVersion = PayrollCalculationEngine.OVERTIME_RULE_VERSION,
        regulatoryRefId = OVERTIME_REG_REF_ID,
        companyPolicyRef = "POL-OT-2026.1",
        effectiveDateIso = "2021-02-02",
        steps = steps,
        amount = otPay,
        isTaxable = true,
        taxTreatmentLabel = "Objek Pajak PPh 21",
        bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS",
      )
    }

    // 5. Incentives, Bonuses, Commission & Other Income
    if (extras.incentiveAmount.signum() > 0) {
      addTrace("INCENTIVE", "Insentif", ComponentCategory.EARNING, mapOf("amount" to formatPlainIdr(extras.incentiveAmount)), "performance_incentives", "FORM_VARIABLE_BONUS", ruleId = "RULE_INCENTIVE", ruleVersion = "COMP-2026.1", regulatoryRefId = TAX_REG_REF_ID, companyPolicyRef = extras.companyPolicyRef, effectiveDateIso = period.startDateIso, steps = listOf(CalculationStepTrace(1, "Insentif disetujui periode berjalan", "Incentive", formatPlainIdr(extras.incentiveAmount))), amount = extras.incentiveAmount, isTaxable = true, taxTreatmentLabel = "Objek Pajak PPh 21", bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS")
    }
    if (extras.bonusAmount.signum() > 0) {
      addTrace("BONUS", "Bonus", ComponentCategory.EARNING, mapOf("amount" to formatPlainIdr(extras.bonusAmount)), "payroll_bonus_inputs", "FORM_VARIABLE_BONUS", ruleId = "RULE_BONUS", ruleVersion = "COMP-2026.1", regulatoryRefId = TAX_REG_REF_ID, companyPolicyRef = extras.companyPolicyRef, effectiveDateIso = period.startDateIso, steps = listOf(CalculationStepTrace(1, "Bonus periode berjalan", "Bonus", formatPlainIdr(extras.bonusAmount))), amount = extras.bonusAmount, isTaxable = true, taxTreatmentLabel = "Objek Pajak PPh 21", bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS")
    }
    if (extras.commissionAmount.signum() > 0) {
      addTrace("COMMISSION", "Komisi", ComponentCategory.EARNING, mapOf("amount" to formatPlainIdr(extras.commissionAmount)), "sales_commission_inputs", "FORM_VARIABLE_BONUS", ruleId = "RULE_COMMISSION", ruleVersion = "COMP-2026.1", regulatoryRefId = TAX_REG_REF_ID, companyPolicyRef = extras.companyPolicyRef, effectiveDateIso = period.startDateIso, steps = listOf(CalculationStepTrace(1, "Komisi disetujui periode berjalan", "Commission", formatPlainIdr(extras.commissionAmount))), amount = extras.commissionAmount, isTaxable = true, taxTreatmentLabel = "Objek Pajak PPh 21", bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS")
    }
    if (extras.otherTaxableIncome.signum() > 0) {
      addTrace("OTHER_TAXABLE", "Penghasilan Kena Pajak Lainnya", ComponentCategory.EARNING, mapOf("amount" to formatPlainIdr(extras.otherTaxableIncome)), "manual_approved_inputs", "FORM_OTHER_TAXABLE", ruleId = "RULE_OTHER_TAX", ruleVersion = "COMP-2026.1", regulatoryRefId = TAX_REG_REF_ID, companyPolicyRef = extras.companyPolicyRef, effectiveDateIso = period.startDateIso, steps = listOf(CalculationStepTrace(1, "Penghasilan kena pajak tambahan", "Other Taxable", formatPlainIdr(extras.otherTaxableIncome))), amount = extras.otherTaxableIncome, isTaxable = true, taxTreatmentLabel = "Objek Pajak PPh 21", bpjsTreatmentLabel = "Sesuai Kebijakan Komponen")
    }
    if (extras.otherNonTaxableIncome.signum() > 0) {
      addTrace("OTHER_NON_TAXABLE", "Penghasilan Non-Objek Pajak Lainnya", ComponentCategory.EARNING, mapOf("amount" to formatPlainIdr(extras.otherNonTaxableIncome)), "manual_approved_inputs", "FORM_OTHER_NON_TAX", ruleId = "RULE_OTHER_NON_TAX", ruleVersion = "COMP-2026.1", regulatoryRefId = TAX_REG_REF_ID, companyPolicyRef = extras.companyPolicyRef, effectiveDateIso = period.startDateIso, steps = listOf(CalculationStepTrace(1, "Penghasilan non-objek pajak terpisah", "Other Non-Taxable", formatPlainIdr(extras.otherNonTaxableIncome))), amount = extras.otherNonTaxableIncome, isTaxable = false, taxTreatmentLabel = "Bukan Objek Pajak", bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS")
    }

    // 6. Approved Reimbursements (non-taxable)
    val validReimb = reimbursements.filter { it.approvalStatus == "APPROVED" && !it.isDuplicateFlagged }
    val reimbTotal = validReimb.fold(BigDecimal.ZERO) { acc, r -> acc.add(MonetaryPolicy.normalizeFinal(r.amount)) }
    if (reimbTotal.signum() > 0) {
      addTrace(
        code = "REIMB",
        label = "Reimbursement Disetujui",
        category = ComponentCategory.EARNING,
        inputs = mapOf("approved_claims" to validReimb.size.toString(), "duplicate_excluded" to reimbursements.count { it.isDuplicateFlagged }.toString()),
        inputSource = "reimbursement_requests (approved & non-duplicate)",
        formulaId = "FORM_REIMB_NON_TAX",
        ruleId = "RULE_REIMB_NON_TAX",
        ruleVersion = "COMP-2026.1",
        regulatoryRefId = TAX_REG_REF_ID,
        companyPolicyRef = "POL-REIMB-2026.1",
        effectiveDateIso = period.startDateIso,
        steps = validReimb.mapIndexed { i, r -> CalculationStepTrace(i + 1, "Klaim ${r.category}: ${r.description}", r.submittedDateIso, formatPlainIdr(r.amount)) },
        amount = reimbTotal,
        isTaxable = false,
        taxTreatmentLabel = "Bukan Objek Pajak (Penggantian Biaya Aktual)",
        bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS",
      )
    }

    // 7. BPJS per-program explainability
    val bpjsProfile = profile.copy(fixedAllowance = effectiveFixedAllowance)
    val bpjsPrograms = buildBpjsProgramTraces(bpjsProfile, bpjsRule)
    val bpjsEmpTotal = bpjsPrograms.fold(BigDecimal.ZERO) { acc, p -> acc.add(p.employerAmount) }
    val bpjsEeeTotal = bpjsPrograms.fold(BigDecimal.ZERO) { acc, p -> acc.add(p.employeeAmount) }
    val taxableEmployerPremi =
      bpjsPrograms
        .filter { it.programCode in setOf("BPJS_KES", "BPJS_TK_JKK", "BPJS_TK_JKM") }
        .fold(BigDecimal.ZERO) { acc, p -> acc.add(p.employerAmount) }

    bpjsPrograms.forEach { p ->
      if (p.employeeAmount.signum() > 0) {
        val code = when (p.programCode) {
          "BPJS_KES" -> "BPJS_KES_EEE"
          "BPJS_TK_JHT" -> "BPJS_JHT_EEE"
          "BPJS_TK_JP" -> "BPJS_JP_EEE"
          else -> "${p.programCode}_EEE"
        }
        addTrace(
          code = code,
          label = "Potongan ${p.programName} (${p.employeeRatePercent.stripTrailingZeros().toPlainString()}%)",
          category = ComponentCategory.DEDUCTION,
          inputs = mapOf(
            "contribution_basis" to formatPlainIdr(p.contributionBasis),
            "applied_base" to formatPlainIdr(p.appliedBase),
            "salary_cap" to (p.salaryCap?.let(::formatPlainIdr) ?: "Tanpa plafon"),
            "employee_rate_pct" to "${p.employeeRatePercent.stripTrailingZeros().toPlainString()}%",
          ),
          inputSource = "bpjs_profiles & bpjs_rule_versions",
          formulaId = "FORM_${p.programCode}",
          formulaVersion = p.ruleVersion,
          ruleId = "RULE_${p.programCode}",
          ruleVersion = p.ruleVersion,
          regulatoryRefId = p.regulatoryRefId,
          companyPolicyRef = null,
          effectiveDateIso = p.effectiveDateIso,
          steps = listOf(
            CalculationStepTrace(1, "Dasar upah tetap ${p.programName}", if (p.salaryCap != null) "min(${formatPlainIdr(p.contributionBasis)}, plafon ${formatPlainIdr(p.salaryCap)})" else formatPlainIdr(p.contributionBasis), formatPlainIdr(p.appliedBase)),
            CalculationStepTrace(2, "Iuran karyawan (HALF_UP)", "${formatPlainIdr(p.appliedBase)} × ${p.employeeRatePercent.stripTrailingZeros().toPlainString()}%", formatPlainIdr(p.employeeAmount)),
          ),
          amount = p.employeeAmount,
          isTaxable = false,
          taxTreatmentLabel = if (p.programCode in setOf("BPJS_TK_JHT", "BPJS_TK_JP")) "Pengurang Rekonsiliasi Tahunan Pasal 17" else "Bukan Pengurang Bruto TER",
          bpjsTreatmentLabel = p.programName,
          isRuleVerified = p.isVerifiedForProduction,
        )
      }
      if (p.employerAmount.signum() > 0 && p.programCode in setOf("BPJS_KES", "BPJS_TK_JKK", "BPJS_TK_JKM")) {
        addTrace(
          code = "${p.programCode}_EMP",
          label = "${p.programName} (Ditanggung Perusahaan)",
          category = ComponentCategory.EARNING,
          inputs = mapOf("applied_base" to formatPlainIdr(p.appliedBase), "employer_rate_pct" to "${p.employerRatePercent.stripTrailingZeros().toPlainString()}%"),
          inputSource = "bpjs_profiles & bpjs_rule_versions",
          formulaId = "FORM_${p.programCode}_EMP",
          formulaVersion = p.ruleVersion,
          ruleId = "RULE_${p.programCode}",
          ruleVersion = p.ruleVersion,
          regulatoryRefId = p.regulatoryRefId,
          companyPolicyRef = null,
          effectiveDateIso = p.effectiveDateIso,
          steps = listOf(CalculationStepTrace(1, "Premi pemberi kerja (menambah bruto pajak)", "${formatPlainIdr(p.appliedBase)} × ${p.employerRatePercent.stripTrailingZeros().toPlainString()}%", formatPlainIdr(p.employerAmount))),
          amount = p.employerAmount,
          isTaxable = true,
          taxTreatmentLabel = "Menambah Bruto Pajak (PMK 168/2023)",
          bpjsTreatmentLabel = p.programName,
          isEmployerOnly = true,
          isRuleVerified = p.isVerifiedForProduction,
        )
      }
    }

    // 8. Unpaid Leave & Absence Deductions
    val unpaidDays = attendance?.unpaidLeaveDays ?: 0
    val fixedWage = profile.basicSalary.add(effectiveFixedAllowance)
    val unpaidDeduction =
      if (unpaidDays > 0) {
        MonetaryPolicy.normalizeFinal(fixedWage.multiply(BigDecimal(unpaidDays)).divide(BigDecimal(scheduledDays), MonetaryPolicy.INTERMEDIATE_SCALE, MonetaryPolicy.ROUNDING_MODE))
      } else BigDecimal.ZERO
    if (unpaidDeduction.signum() > 0) {
      addTrace(
        code = "UNPAID_LEAVE",
        label = "Potongan Cuti Tanpa Gaji ($unpaidDays hari)",
        category = ComponentCategory.DEDUCTION,
        inputs = mapOf("unpaid_days" to unpaidDays.toString(), "scheduled_days" to scheduledDays.toString(), "fixed_wage" to formatPlainIdr(fixedWage)),
        inputSource = "leave_requests & attendance_snapshots",
        formulaId = "FORM_UNPAID_LEAVE",
        ruleId = "RULE_UNPAID_LEAVE",
        ruleVersion = "LEAVE-2026.1",
        regulatoryRefId = WAGE_REG_REF_ID,
        companyPolicyRef = "POL-LEAVE-2026.1",
        effectiveDateIso = period.startDateIso,
        steps = listOf(CalculationStepTrace(1, "Prorata potongan hari cuti tanpa gaji", "$unpaidDays / $scheduledDays × ${formatPlainIdr(fixedWage)}", formatPlainIdr(unpaidDeduction))),
        amount = unpaidDeduction,
        isTaxable = false,
        taxTreatmentLabel = "Mengurangi Bruto Kena Pajak",
        bpjsTreatmentLabel = "Tidak Mengubah Iuran BPJS",
      )
    }

    val absenceDeduction =
      if (extras.absenceDays > 0) {
        MonetaryPolicy.normalizeFinal(fixedWage.multiply(BigDecimal(extras.absenceDays)).divide(BigDecimal(scheduledDays), MonetaryPolicy.INTERMEDIATE_SCALE, MonetaryPolicy.ROUNDING_MODE))
      } else BigDecimal.ZERO
    if (absenceDeduction.signum() > 0) {
      addTrace(
        code = "ABSENCE",
        label = "Potongan Ketidakhadiran (${extras.absenceDays} hari)",
        category = ComponentCategory.DEDUCTION,
        inputs = mapOf("absence_days" to extras.absenceDays.toString(), "scheduled_days" to scheduledDays.toString()),
        inputSource = "attendance_snapshots",
        formulaId = "FORM_ABSENCE_DED",
        ruleId = "RULE_ABSENCE_DED",
        ruleVersion = "ATT-2026.1",
        regulatoryRefId = WAGE_REG_REF_ID,
        companyPolicyRef = "POL-ATT-2026.1",
        effectiveDateIso = period.startDateIso,
        steps = listOf(CalculationStepTrace(1, "Prorata potongan mangkir", "${extras.absenceDays} / $scheduledDays × ${formatPlainIdr(fixedWage)}", formatPlainIdr(absenceDeduction))),
        amount = absenceDeduction,
        isTaxable = false,
        taxTreatmentLabel = "Mengurangi Bruto Kena Pajak",
        bpjsTreatmentLabel = "Tidak Mengubah Iuran BPJS",
      )
    }

    // 9. Loan, Advance, Other Authorized Deductions
    if (profile.loanInstallment.signum() > 0) {
      addTrace("LOAN", "Cicilan Pinjaman Karyawan", ComponentCategory.DEDUCTION, mapOf("installment" to formatPlainIdr(profile.loanInstallment)), "employee_loans", "FORM_LOAN_DED", ruleId = "RULE_LOAN_DED", ruleVersion = "LOAN-2026.1", regulatoryRefId = null, companyPolicyRef = "POL-LOAN-2026.1", effectiveDateIso = period.startDateIso, steps = listOf(CalculationStepTrace(1, "Cicilan terjadwal disetujui", "Loan Installment", formatPlainIdr(profile.loanInstallment))), amount = profile.loanInstallment, isTaxable = false, taxTreatmentLabel = "Potongan Setelah Pajak", bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS", isRuleVerified = true)
    }
    if (profile.salaryAdvance.signum() > 0) {
      addTrace("ADVANCE", "Potongan Kasbon / Salary Advance", ComponentCategory.DEDUCTION, mapOf("advance" to formatPlainIdr(profile.salaryAdvance)), "salary_advances", "FORM_ADVANCE_DED", ruleId = "RULE_ADVANCE_DED", ruleVersion = "LOAN-2026.1", regulatoryRefId = null, companyPolicyRef = "POL-LOAN-2026.1", effectiveDateIso = period.startDateIso, steps = listOf(CalculationStepTrace(1, "Pengembalian kasbon periode berjalan", "Salary Advance", formatPlainIdr(profile.salaryAdvance))), amount = profile.salaryAdvance, isTaxable = false, taxTreatmentLabel = "Potongan Setelah Pajak", bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS", isRuleVerified = true)
    }
    if (extras.otherAuthorizedDeduction.signum() > 0) {
      addTrace("OTHER_DED", extras.otherAuthorizedDeductionLabel, ComponentCategory.DEDUCTION, mapOf("amount" to formatPlainIdr(extras.otherAuthorizedDeduction)), "authorized_deductions", "FORM_OTHER_DED", ruleId = "RULE_OTHER_DED", ruleVersion = "COMP-2026.1", regulatoryRefId = null, companyPolicyRef = extras.companyPolicyRef, effectiveDateIso = period.startDateIso, steps = listOf(CalculationStepTrace(1, "Potongan resmi disetujui", extras.otherAuthorizedDeductionLabel, formatPlainIdr(extras.otherAuthorizedDeduction))), amount = extras.otherAuthorizedDeduction, isTaxable = false, taxTreatmentLabel = "Potongan Setelah Pajak", bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS", isRuleVerified = true)
    }

    // 10. Optional THR Explainability (Permenaker 6/2016)
    val thrBreakdown =
      if (extras.includeThrEvaluation) {
        buildThrExplainability(
          employeeId = profile.employeeId,
          employeeName = profile.employeeName,
          monthsOfService = profile.monthsOfService,
          employmentConditionLabel = if (profile.isPermanentEmployee) "PKWTT (Tetap)" else "PKWT (Kontrak)",
          monthlyWageBasis = fixedWage,
          companyPolicyRef = extras.thrCompanyPolicyRef,
        )
      } else null

    // 11. PPh 21 Tax Explainability (TER Months 1–11 vs Pasal 17 Month 12 Reconciliation)
    val taxableCashTotal = taxableCashComponents.fold(BigDecimal.ZERO) { acc, (_, v) -> acc.add(v) }
    val monthlyTaxableGross = taxableCashTotal.add(taxableEmployerPremi).subtract(unpaidDeduction).subtract(absenceDeduction).max(BigDecimal.ZERO)
    val employeeJhtJpMonthly = bpjsPrograms.filter { it.programCode in setOf("BPJS_TK_JHT", "BPJS_TK_JP") }.fold(BigDecimal.ZERO) { acc, p -> acc.add(p.employeeAmount) }

    val taxBreakdown =
      buildTaxExplainability(
        profile = profile,
        period = period,
        taxableCashComponents = taxableCashComponents,
        nonTaxableComponents = nonTaxableComponents,
        employerBpjsTaxablePremi = taxableEmployerPremi,
        unpaidLeaveDeduction = unpaidDeduction.add(absenceDeduction),
        monthlyTaxableGross = monthlyTaxableGross,
        employeeJhtJpMonthly = employeeJhtJpMonthly,
        ytdTaxWithheldBefore = ytdTaxWithheldBefore,
        taxRateAdjustmentPercent = extras.taxRateAdjustmentPercent,
        isSimulated = isSimulationOnly,
      )

    if (taxBreakdown.finalPph21.signum() > 0) {
      val taxSteps = mutableListOf(
        CalculationStepTrace(1, "Total penghasilan tunai kena pajak", "Penjumlahan komponen taxable", formatPlainIdr(taxableCashTotal)),
        CalculationStepTrace(2, "Premi BPJS pemberi kerja kena pajak", "Kes + JKK + JKM", formatPlainIdr(taxableEmployerPremi)),
        CalculationStepTrace(3, "Bruto kena pajak periode", "Kas + Premi - Pot. Cuti/Mangkir", formatPlainIdr(monthlyTaxableGross)),
      )
      if (taxBreakdown.annualGross != null && taxBreakdown.pkpRoundedDown != null && taxBreakdown.annualPasal17Tax != null) {
        taxSteps += CalculationStepTrace(4, "Bruto disetahunkan (rutin 12× + tidak rutin 1×)", "Rutin × 12 + Bonus/Lembur/Insentif/Komisi", formatPlainIdr(taxBreakdown.annualGross))
        taxSteps += CalculationStepTrace(5, "Biaya jabatan (5% maks Rp6.000.000/thn)", "min(5% × bruto/thn, 6.000.000)", formatPlainIdr(taxBreakdown.biayaJabatanAnnual ?: BigDecimal.ZERO))
        taxSteps += CalculationStepTrace(6, "PKP dibulatkan ke bawah kelipatan Rp1.000", "Neto - PTKP ${taxBreakdown.ptkpCode}", formatPlainIdr(taxBreakdown.pkpRoundedDown))
        taxSteps += CalculationStepTrace(7, "PPh 21 tahunan (Pasal 17) - Dipotong Jan–Nov", "${formatPlainIdr(taxBreakdown.annualPasal17Tax)} - ${formatPlainIdr(ytdTaxWithheldBefore)}", formatPlainIdr(taxBreakdown.finalPph21))
      } else {
        taxSteps += CalculationStepTrace(4, "Tarif TER ${taxBreakdown.terCategory.label}", "${taxBreakdown.terRatePercent.stripTrailingZeros().toPlainString()}% × ${formatPlainIdr(monthlyTaxableGross)}", formatPlainIdr(taxBreakdown.finalPph21))
      }

      addTrace(
        code = "PPH21",
        label = "PPh 21 (${taxBreakdown.methodLabel})",
        category = ComponentCategory.DEDUCTION,
        inputs = mapOf(
          "ptkp_status" to taxBreakdown.ptkpCode,
          "ter_category" to taxBreakdown.terCategory.label,
          "ter_rate_pct" to "${taxBreakdown.terRatePercent.stripTrailingZeros().toPlainString()}%",
          "monthly_taxable_gross" to formatPlainIdr(monthlyTaxableGross),
          "tax_month" to period.taxMonth.toString(),
        ),
        inputSource = "tax_profiles & tax_rule_versions",
        formulaId = if (period.taxMonth == 12 && profile.isPermanentEmployee) "FORM_PPH21_PASAL17" else "FORM_PPH21_TER",
        formulaVersion = taxBreakdown.ruleVersion,
        ruleId = taxBreakdown.ruleId,
        ruleVersion = taxBreakdown.ruleVersion,
        regulatoryRefId = taxBreakdown.regulatoryRefId,
        companyPolicyRef = null,
        effectiveDateIso = "2024-01-01",
        steps = taxSteps,
        amount = taxBreakdown.finalPph21,
        isTaxable = false,
        taxTreatmentLabel = if (isSimulationOnly) "Simulasi Pajak (Bukan Kewajiban Final)" else "Pemotongan Pajak PPh 21",
        bpjsTreatmentLabel = "Tidak Masuk Dasar BPJS",
        isRuleVerified = taxBreakdown.isVerifiedForProduction,
      )
    }

    val grossEarnings = traces.filter { it.componentCategory == ComponentCategory.EARNING }.fold(BigDecimal.ZERO) { acc, t -> acc.add(t.finalAmount) }
    val totalDeductions = traces.filter { it.componentCategory == ComponentCategory.DEDUCTION }.fold(BigDecimal.ZERO) { acc, t -> acc.add(t.finalAmount) }
    val netSalary = MonetaryPolicy.normalizeNonNegative(grossEarnings.subtract(totalDeductions))

    return PayrollTraceBundle(
      runId = runId,
      idempotencyKey = idempotencyKey,
      tenantId = period.tenantId,
      periodId = period.id,
      periodName = period.name,
      runStatus = period.status,
      employeeId = profile.employeeId,
      employeeCode = profile.employeeCode,
      employeeName = profile.employeeName,
      departmentName = profile.departmentName,
      engineVersion = ENGINE_VERSION,
      formulaVersion = FORMULA_VERSION,
      calculatedAtIso = calculatedAtIso,
      inputSnapshotHash = snapshotHash,
      isFinalizedImmutable = isFinalizedImmutable && !isSimulationOnly,
      isSimulationOnly = isSimulationOnly,
      grossEarnings = MonetaryPolicy.normalizeFinal(grossEarnings),
      totalDeductions = MonetaryPolicy.normalizeFinal(totalDeductions),
      netSalary = netSalary,
      componentTraces = traces,
      taxBreakdown = taxBreakdown,
      bpjsPrograms = bpjsPrograms,
      thrBreakdown = thrBreakdown,
      approvalActorName = approvalActorName,
      approvedAtLabel = approvedAtLabel,
      correctionCount = correctionCount,
    )
  }

  /** Verifies that recomputing from the same snapshot produces an identical hash & net salary. */
  fun verifyReproducibility(original: PayrollTraceBundle, recomputed: PayrollTraceBundle): Boolean =
    original.inputSnapshotHash == recomputed.inputSnapshotHash &&
      original.netSalary.compareTo(recomputed.netSalary) == 0 &&
      original.grossEarnings.compareTo(recomputed.grossEarnings) == 0 &&
      original.totalDeductions.compareTo(recomputed.totalDeductions) == 0 &&
      original.engineVersion == recomputed.engineVersion

  fun buildBpjsProgramTraces(
    profile: EmployeePayrollProfile,
    rule: BpjsRuleVersion = PayrollCalculationEngine.defaultBpjsRule2026,
  ): List<BpjsProgramTrace> {
    val fixedWage = profile.basicSalary.add(profile.fixedAllowance)
    val kesBase = fixedWage.min(rule.kesSalaryCap)
    val jpBase = fixedWage.min(rule.jpSalaryCap)

    fun pct(base: BigDecimal, rate: BigDecimal): BigDecimal =
      MonetaryPolicy.normalizeFinal(base.multiply(rate).divide(ONE_HUNDRED, MonetaryPolicy.INTERMEDIATE_SCALE, MonetaryPolicy.ROUNDING_MODE))

    return listOf(
      BpjsProgramTrace("BPJS_KES", "BPJS Kesehatan", profile.bpjsKesEnrolled, fixedWage, rule.kesSalaryCap, null, kesBase, rule.kesEmployeePercent, rule.kesEmployerPercent, if (profile.bpjsKesEnrolled) pct(kesBase, rule.kesEmployeePercent) else MonetaryPolicy.ZERO, if (profile.bpjsKesEnrolled) pct(kesBase, rule.kesEmployerPercent) else MonetaryPolicy.ZERO, rule.effectiveDateIso, rule.sourceRegulation, BPJS_REG_REF_ID, rule.version, rule.isVerifiedForProduction),
      BpjsProgramTrace("BPJS_TK_JHT", "BPJS TK JHT", profile.bpjsTkJhtEnrolled, fixedWage, null, null, fixedWage, rule.jhtEmployeePercent, rule.jhtEmployerPercent, if (profile.bpjsTkJhtEnrolled) pct(fixedWage, rule.jhtEmployeePercent) else MonetaryPolicy.ZERO, if (profile.bpjsTkJhtEnrolled) pct(fixedWage, rule.jhtEmployerPercent) else MonetaryPolicy.ZERO, rule.effectiveDateIso, rule.sourceRegulation, BPJS_REG_REF_ID, rule.version, rule.isVerifiedForProduction),
      BpjsProgramTrace("BPJS_TK_JP", "BPJS TK JP", profile.bpjsTkJpEnrolled, fixedWage, rule.jpSalaryCap, null, jpBase, rule.jpEmployeePercent, rule.jpEmployerPercent, if (profile.bpjsTkJpEnrolled) pct(jpBase, rule.jpEmployeePercent) else MonetaryPolicy.ZERO, if (profile.bpjsTkJpEnrolled) pct(jpBase, rule.jpEmployerPercent) else MonetaryPolicy.ZERO, rule.effectiveDateIso, rule.sourceRegulation, BPJS_REG_REF_ID, rule.version, rule.isVerifiedForProduction),
      BpjsProgramTrace("BPJS_TK_JKK", "BPJS TK JKK", profile.bpjsTkJhtEnrolled, fixedWage, null, null, fixedWage, BigDecimal.ZERO, profile.bpjsTkJkkRatePercent, MonetaryPolicy.ZERO, if (profile.bpjsTkJhtEnrolled) pct(fixedWage, profile.bpjsTkJkkRatePercent) else MonetaryPolicy.ZERO, rule.effectiveDateIso, rule.sourceRegulation, BPJS_REG_REF_ID, rule.version, rule.isVerifiedForProduction),
      BpjsProgramTrace("BPJS_TK_JKM", "BPJS TK JKM", profile.bpjsTkJkmEnrolled, fixedWage, null, null, fixedWage, BigDecimal.ZERO, rule.jkmEmployerPercent, MonetaryPolicy.ZERO, if (profile.bpjsTkJkmEnrolled) pct(fixedWage, rule.jkmEmployerPercent) else MonetaryPolicy.ZERO, rule.effectiveDateIso, rule.sourceRegulation, BPJS_REG_REF_ID, rule.version, rule.isVerifiedForProduction),
    )
  }

  fun buildTaxExplainability(
    profile: EmployeePayrollProfile,
    period: PayrollPeriod,
    taxableCashComponents: List<Pair<String, BigDecimal>>,
    nonTaxableComponents: List<Pair<String, BigDecimal>>,
    employerBpjsTaxablePremi: BigDecimal,
    unpaidLeaveDeduction: BigDecimal,
    monthlyTaxableGross: BigDecimal,
    employeeJhtJpMonthly: BigDecimal,
    ytdTaxWithheldBefore: BigDecimal,
    taxRateAdjustmentPercent: BigDecimal? = null,
    isSimulated: Boolean = false,
  ): TaxExplainabilityBreakdown {
    val baseTerRate = PayrollCalculationEngine.lookupTerPercent(profile.ptkpStatus.terCategory, monthlyTaxableGross)
    val effectiveTerRate = (taxRateAdjustmentPercent ?: baseTerRate).max(BigDecimal.ZERO)

    return if (!profile.isPermanentEmployee || period.taxMonth in 1..11) {
      val tax = MonetaryPolicy.normalizeFinal(monthlyTaxableGross.multiply(effectiveTerRate).divide(ONE_HUNDRED, MonetaryPolicy.INTERMEDIATE_SCALE, MonetaryPolicy.ROUNDING_MODE))
      val method = if (!profile.isPermanentEmployee) "Non-Tetap TER ${profile.ptkpStatus.terCategory.label}" else "TER Bulanan ${profile.ptkpStatus.terCategory.label}"
      TaxExplainabilityBreakdown(
        employeeId = profile.employeeId,
        periodId = period.id,
        taxMonth = period.taxMonth,
        methodLabel = method,
        ptkpCode = profile.ptkpStatus.code,
        ptkpAnnualExemption = profile.ptkpStatus.annualExemptionIdr,
        terCategory = profile.ptkpStatus.terCategory,
        terRatePercent = effectiveTerRate,
        taxableCashComponents = taxableCashComponents,
        nonTaxableComponents = nonTaxableComponents,
        employerBpjsTaxablePremi = employerBpjsTaxablePremi,
        unpaidLeaveDeduction = unpaidLeaveDeduction,
        monthlyTaxableGross = monthlyTaxableGross,
        annualGross = null,
        biayaJabatanAnnual = null,
        annualJhtJpEmployee = null,
        netAnnualIncome = null,
        pkpRoundedDown = null,
        annualPasal17Tax = null,
        ytdTaxWithheldBefore = ytdTaxWithheldBefore,
        reconciliationAdjustment = null,
        finalPph21 = tax,
        ruleId = "RULE_PPH21_TER",
        ruleVersion = PayrollCalculationEngine.TAX_RULE_VERSION,
        regulatoryRefId = TER_REG_REF_ID,
        isSimulated = isSimulated,
        isVerifiedForProduction = false,
        notes = "Masa ${period.taxMonth}: Bruto pajak × ${effectiveTerRate.stripTrailingZeros().toPlainString()}%. Wajib validasi konsultan pajak sebelum pelaporan SPT resmi.",
      )
    } else {
      val nonRegularLabels =
        setOf("Upah Lembur (Disetujui)", "Insentif", "Bonus", "Komisi", "Tunjangan Hari Raya (THR)")
      val nonRegularTotal =
        taxableCashComponents
          .filter { (lbl, _) -> lbl in nonRegularLabels }
          .fold(BigDecimal.ZERO) { acc, (_, v) -> acc.add(v) }
      val regularMonthly = monthlyTaxableGross.subtract(nonRegularTotal).max(BigDecimal.ZERO)
      val annualGross = regularMonthly.multiply(TWELVE).add(nonRegularTotal)
      val biayaJabatan = MonetaryPolicy.normalizeFinal(annualGross.multiply(BIAYA_JABATAN_RATE).min(MAX_BIAYA_JABATAN_ANNUAL))
      val annualJhtJp = employeeJhtJpMonthly.multiply(TWELVE)
      val netAnnual = annualGross.subtract(biayaJabatan).subtract(annualJhtJp).max(BigDecimal.ZERO)
      val pkp = MonetaryPolicy.roundPkpDown(netAnnual.subtract(profile.ptkpStatus.annualExemptionIdr).max(BigDecimal.ZERO))
      val annualTax = PayrollCalculationEngine.calculatePasal17AnnualTax(pkp)
      val decTax = MonetaryPolicy.normalizeNonNegative(annualTax.subtract(ytdTaxWithheldBefore))
      TaxExplainabilityBreakdown(
        employeeId = profile.employeeId,
        periodId = period.id,
        taxMonth = period.taxMonth,
        methodLabel = "Rekonsiliasi Pasal 17 (${profile.ptkpStatus.code})",
        ptkpCode = profile.ptkpStatus.code,
        ptkpAnnualExemption = profile.ptkpStatus.annualExemptionIdr,
        terCategory = profile.ptkpStatus.terCategory,
        terRatePercent = effectiveTerRate,
        taxableCashComponents = taxableCashComponents,
        nonTaxableComponents = nonTaxableComponents,
        employerBpjsTaxablePremi = employerBpjsTaxablePremi,
        unpaidLeaveDeduction = unpaidLeaveDeduction,
        monthlyTaxableGross = monthlyTaxableGross,
        annualGross = MonetaryPolicy.normalizeFinal(annualGross),
        biayaJabatanAnnual = biayaJabatan,
        annualJhtJpEmployee = MonetaryPolicy.normalizeFinal(annualJhtJp),
        netAnnualIncome = MonetaryPolicy.normalizeFinal(netAnnual),
        pkpRoundedDown = pkp,
        annualPasal17Tax = annualTax,
        ytdTaxWithheldBefore = MonetaryPolicy.normalizeFinal(ytdTaxWithheldBefore),
        reconciliationAdjustment = decTax,
        finalPph21 = decTax,
        ruleId = "RULE_PPH21_PASAL17",
        ruleVersion = PayrollCalculationEngine.TAX_RULE_VERSION,
        regulatoryRefId = TAX_REG_REF_ID,
        isSimulated = isSimulated,
        isVerifiedForProduction = false,
        notes = "Rekonsiliasi Desember: PKP dibulatkan ke bawah kelipatan Rp1.000, lalu dikurangi PPh 21 yang telah dipotong Jan–Nov.",
      )
    }
  }

  fun buildThrExplainability(
    employeeId: String,
    employeeName: String,
    monthsOfService: Int,
    employmentConditionLabel: String,
    monthlyWageBasis: BigDecimal,
    companyPolicyRef: String = "POL-THR-2026.1",
  ): ThrExplainabilityBreakdown {
    val safeBasis = MonetaryPolicy.normalizeNonNegative(monthlyWageBasis)
    val eligible = monthsOfService >= 1
    val thrAmount =
      when {
        !eligible -> MonetaryPolicy.ZERO
        monthsOfService < 12 -> MonetaryPolicy.normalizeFinal(safeBasis.multiply(BigDecimal(monthsOfService)).divide(TWELVE, MonetaryPolicy.INTERMEDIATE_SCALE, MonetaryPolicy.ROUNDING_MODE))
        else -> safeBasis
      }
    val factorLabel = when {
      !eligible -> "Tidak memenuhi syarat (< 1 bulan)"
      monthsOfService < 12 -> "Proporsional $monthsOfService/12"
      else -> "Penuh (1× upah tetap)"
    }
    val steps = listOf(
      CalculationStepTrace(1, "Evaluasi kelayakan ($employmentConditionLabel)", "Masa kerja = $monthsOfService bulan", if (eligible) "Memenuhi syarat" else "Belum memenuhi syarat"),
      CalculationStepTrace(2, "Dasar upah bulanan THR", "Gaji Pokok + Tunjangan Tetap", formatPlainIdr(safeBasis)),
      CalculationStepTrace(3, "Perhitungan nominal THR ($factorLabel)", if (monthsOfService in 1..11) "$monthsOfService / 12 × ${formatPlainIdr(safeBasis)}" else factorLabel, formatPlainIdr(thrAmount)),
    )
    return ThrExplainabilityBreakdown(
      employeeId = employeeId,
      employeeName = employeeName,
      isEligible = eligible,
      monthsOfService = monthsOfService,
      employmentConditionLabel = employmentConditionLabel,
      applicableWageBasis = safeBasis,
      prorationFactorLabel = factorLabel,
      companyPolicyRef = companyPolicyRef,
      regulatoryRefId = THR_REG_REF_ID,
      ruleVersion = PayrollCalculationEngine.THR_RULE_VERSION,
      thrAmount = thrAmount,
      steps = steps,
      isVerifiedForProduction = false,
    )
  }

  /** Isolated, non-mutating payroll simulation. Never modifies finalized payroll, payslips, or payments. */
  fun simulateScenario(
    simulationId: String,
    scenario: PayrollSimulationScenarioInput,
    period: PayrollPeriod,
    baselineProfile: EmployeePayrollProfile,
    baselineAttendance: AttendanceSnapshotInput?,
    baselineOvertimes: List<OvertimeInput>,
    reimbursements: List<ReimbursementClaim>,
    baselineExtras: AdditionalComponentInputs = AdditionalComponentInputs(),
    bpjsRule: BpjsRuleVersion = PayrollCalculationEngine.defaultBpjsRule2026,
    ytdTaxWithheldBefore: BigDecimal = BigDecimal.ZERO,
    createdAtIso: String = "2026-12-27T08:15:00Z",
  ): PayrollSimulationResult {
    val baseline = buildEmployeeTraceBundle(period, baselineProfile, baselineAttendance, baselineOvertimes, reimbursements, baselineExtras, bpjsRule, ytdTaxWithheldBefore, runId = "base-${period.id}", isSimulationOnly = false)
    val assumptions = mutableListOf<String>()

    val simProfile =
      baselineProfile.copy(
        basicSalary = scenario.basicSalaryOverride ?: baselineProfile.basicSalary,
        fixedAllowance = scenario.fixedAllowanceOverride ?: baselineProfile.fixedAllowance,
        variableAllowances = scenario.variableAllowanceOverride ?: baselineProfile.variableAllowances,
        ptkpStatus = scenario.ptkpOverride ?: baselineProfile.ptkpStatus,
      )
    if (scenario.basicSalaryOverride != null) assumptions += "Gaji pokok disimulasikan: ${formatPlainIdr(scenario.basicSalaryOverride)}"
    if (scenario.fixedAllowanceOverride != null) assumptions += "Tunjangan tetap disimulasikan: ${formatPlainIdr(scenario.fixedAllowanceOverride)}"
    if (scenario.variableAllowanceOverride != null) assumptions += "Tunjangan variabel disimulasikan: ${formatPlainIdr(scenario.variableAllowanceOverride)}"
    if (scenario.ptkpOverride != null) assumptions += "Status PTKP disimulasikan: ${scenario.ptkpOverride.code}"

    val simAttendance =
      if (scenario.unpaidLeaveDaysOverride != null) {
        assumptions += "Cuti tanpa gaji disimulasikan: ${scenario.unpaidLeaveDaysOverride} hari"
        (baselineAttendance ?: AttendanceSnapshotInput(baselineProfile.employeeId, period.id, 22, 22, 0, 0, 0)).copy(unpaidLeaveDays = scenario.unpaidLeaveDaysOverride.coerceAtLeast(0))
      } else baselineAttendance

    val simOvertimes =
      if (scenario.extraOvertimeHours.signum() > 0) {
        assumptions += "Tambahan lembur disimulasikan: ${scenario.extraOvertimeHours.stripTrailingZeros().toPlainString()} jam (${scenario.extraOvertimeCategory.label})"
        baselineOvertimes + OvertimeInput("sim-ot-extra", baselineProfile.employeeId, period.endDateIso, scenario.extraOvertimeCategory, scenario.extraOvertimeHours, isApproved = true)
      } else baselineOvertimes

    val simExtras =
      baselineExtras.copy(
        bonusAmount = scenario.bonusAmountOverride ?: baselineExtras.bonusAmount,
        taxRateAdjustmentPercent = scenario.taxRateAdjustmentPercent,
      )
    if (scenario.bonusAmountOverride != null) assumptions += "Bonus disimulasikan: ${formatPlainIdr(scenario.bonusAmountOverride)}"
    if (scenario.taxRateAdjustmentPercent != null) assumptions += "Tarif pajak TER disimulasikan: ${scenario.taxRateAdjustmentPercent.stripTrailingZeros().toPlainString()}%"
    if (assumptions.isEmpty()) assumptions += "Tidak ada perubahan asumsi (perbandingan baseline)."

    val simBundle =
      buildEmployeeTraceBundle(
        period = period,
        profile = simProfile,
        attendance = simAttendance,
        overtimes = simOvertimes,
        reimbursements = reimbursements,
        extras = simExtras,
        bpjsRule = bpjsRule,
        ytdTaxWithheldBefore = ytdTaxWithheldBefore,
        runId = simulationId,
        idempotencyKey = "sim-$simulationId",
        calculatedAtIso = createdAtIso,
        isFinalizedImmutable = false,
        isSimulationOnly = true,
      )

    val baseBpjsEee = baseline.bpjsPrograms.fold(BigDecimal.ZERO) { a, p -> a.add(p.employeeAmount) }
    val simBpjsEee = simBundle.bpjsPrograms.fold(BigDecimal.ZERO) { a, p -> a.add(p.employeeAmount) }

    return PayrollSimulationResult(
      simulationId = simulationId,
      tenantId = period.tenantId,
      scenarioName = scenario.scenarioName,
      periodId = period.id,
      periodName = period.name,
      employeeId = baselineProfile.employeeId,
      employeeName = baselineProfile.employeeName,
      baselineGross = baseline.grossEarnings,
      baselineDeductions = baseline.totalDeductions,
      baselineNet = baseline.netSalary,
      baselinePph21 = baseline.taxBreakdown.finalPph21,
      baselineBpjsEmployee = baseBpjsEee,
      simulatedGross = simBundle.grossEarnings,
      simulatedDeductions = simBundle.totalDeductions,
      simulatedNet = simBundle.netSalary,
      simulatedPph21 = simBundle.taxBreakdown.finalPph21,
      simulatedBpjsEmployee = simBpjsEee,
      grossDelta = simBundle.grossEarnings.subtract(baseline.grossEarnings),
      netDelta = simBundle.netSalary.subtract(baseline.netSalary),
      pph21Delta = simBundle.taxBreakdown.finalPph21.subtract(baseline.taxBreakdown.finalPph21),
      assumptions = assumptions,
      traceBundle = simBundle,
      createdAtIso = createdAtIso,
    )
  }

  /**
   * Evidence-backed period-to-period variance analysis.
   * Never fabricates a reason; falls back to "Penyebab belum teridentifikasi" when evidence is absent.
   */
  fun analyzeVariance(
    previous: PayrollTraceBundle,
    current: PayrollTraceBundle,
    metadata: PayrollVarianceMetadata = PayrollVarianceMetadata(),
  ): PayrollVarianceReport {
    fun sumCodes(bundle: PayrollTraceBundle, predicate: (PayrollCalculationTrace) -> Boolean): BigDecimal =
      bundle.componentTraces.filter(predicate).fold(BigDecimal.ZERO) { acc, t -> acc.add(t.finalAmount) }

    fun pctDiff(prev: BigDecimal, diff: BigDecimal): BigDecimal? =
      if (prev.signum() == 0) null
      else diff.multiply(ONE_HUNDRED).divide(prev, 2, MonetaryPolicy.ROUNDING_MODE)

    fun reasonsFor(code: String, diff: BigDecimal): Pair<ExplanationStatus, List<String>> {
      if (diff.signum() == 0) return ExplanationStatus.SUPPORTED_BY_DATA to listOf("Tidak ada perubahan nominal.")
      val reasons = mutableListOf<String>()
      if (metadata.isNewEmployee) reasons += "Karyawan baru pada periode ini"
      if (metadata.isResigned) reasons += "Status berhenti kerja (resign)"
      if (metadata.hasSalaryAdjustment && code in setOf("GROSS", "NET", "ALLOWANCE", "TAX", "BPJS")) reasons += "Penyesuaian gaji tercatat"
      if (metadata.hasPromotion && code in setOf("GROSS", "NET", "ALLOWANCE")) reasons += "Promosi jabatan"
      if (metadata.hasPayrollCorrection && code in setOf("GROSS", "NET", "DEDUCTIONS")) reasons += "Koreksi payroll disetujui"

      val prevOt = sumCodes(previous) { it.componentCode == "OVERTIME" }
      val currOt = sumCodes(current) { it.componentCode == "OVERTIME" }
      if (currOt.compareTo(prevOt) != 0 && code in setOf("GROSS", "NET", "OVERTIME", "TAX")) reasons += "Variasi lembur disetujui"

      val prevLeave = sumCodes(previous) { it.componentCode in setOf("UNPAID_LEAVE", "ABSENCE") }
      val currLeave = sumCodes(current) { it.componentCode in setOf("UNPAID_LEAVE", "ABSENCE") }
      if (currLeave.compareTo(prevLeave) != 0 && code in setOf("NET", "DEDUCTIONS", "TAX")) reasons += "Variasi cuti tanpa gaji / kehadiran"

      val prevBonus = sumCodes(previous) { it.componentCode in setOf("BONUS", "INCENTIVE", "COMMISSION") }
      val currBonus = sumCodes(current) { it.componentCode in setOf("BONUS", "INCENTIVE", "COMMISSION") }
      if (currBonus.compareTo(prevBonus) != 0 && code in setOf("GROSS", "NET", "BONUS", "TAX")) reasons += "Perubahan bonus / insentif / komisi"

      val prevReimb = sumCodes(previous) { it.componentCode == "REIMB" }
      val currReimb = sumCodes(current) { it.componentCode == "REIMB" }
      if (currReimb.compareTo(prevReimb) != 0 && code in setOf("GROSS", "NET", "REIMB")) reasons += "Perubahan klaim reimbursement disetujui"

      if (code == "TAX") {
        if (metadata.hasTaxStatusChange || previous.taxBreakdown.ptkpCode != current.taxBreakdown.ptkpCode) reasons += "Perubahan status pajak/PTKP"
        if (previous.taxBreakdown.methodLabel != current.taxBreakdown.methodLabel) reasons += "Perubahan metode (${previous.taxBreakdown.methodLabel} → ${current.taxBreakdown.methodLabel})"
      }
      if (code == "BPJS" && metadata.hasBpjsRuleChange) reasons += "Perubahan aturan BPJS"

      val uniqueReasons = reasons.distinct()
      return if (uniqueReasons.isNotEmpty()) {
        ExplanationStatus.SUPPORTED_BY_DATA to uniqueReasons
      } else {
        ExplanationStatus.UNIDENTIFIED_CAUSE to listOf(ExplanationStatus.UNIDENTIFIED_CAUSE.label)
      }
    }

    fun buildItem(
      code: String,
      label: String,
      prev: BigDecimal,
      curr: BigDecimal,
      contributingCodes: List<String>,
    ): VarianceLineItem {
      val diff = curr.subtract(prev)
      val pct = pctDiff(prev, diff)
      val (status, reasons) = reasonsFor(code, diff)
      val ruleChanges = mutableListOf<String>()
      if (code == "TAX" && previous.taxBreakdown.ruleVersion != current.taxBreakdown.ruleVersion) {
        ruleChanges += "PPh 21: ${previous.taxBreakdown.ruleVersion} → ${current.taxBreakdown.ruleVersion}"
      }
      val prevBpjsVer = previous.bpjsPrograms.firstOrNull()?.ruleVersion
      val currBpjsVer = current.bpjsPrograms.firstOrNull()?.ruleVersion
      if (code == "BPJS" && prevBpjsVer != currBpjsVer && prevBpjsVer != null && currBpjsVer != null) {
        ruleChanges += "BPJS: $prevBpjsVer → $currBpjsVer"
      }
      val sourceChanges = if (diff.signum() != 0 && status == ExplanationStatus.SUPPORTED_BY_DATA) contributingCodes else emptyList()
      return VarianceLineItem(code, label, prev, curr, diff, pct, status, reasons, contributingCodes, ruleChanges, sourceChanges)
    }

    val prevAllow = sumCodes(previous) { it.componentCode.startsWith("ALLOW_") }
    val currAllow = sumCodes(current) { it.componentCode.startsWith("ALLOW_") }
    val prevOt = sumCodes(previous) { it.componentCode == "OVERTIME" }
    val currOt = sumCodes(current) { it.componentCode == "OVERTIME" }
    val prevBpjs = sumCodes(previous) { it.componentCode.startsWith("BPJS_") && it.componentCategory == ComponentCategory.DEDUCTION }
    val currBpjs = sumCodes(current) { it.componentCode.startsWith("BPJS_") && it.componentCategory == ComponentCategory.DEDUCTION }
    val prevBonus = sumCodes(previous) { it.componentCode in setOf("BONUS", "INCENTIVE", "COMMISSION") }
    val currBonus = sumCodes(current) { it.componentCode in setOf("BONUS", "INCENTIVE", "COMMISSION") }
    val prevThr = previous.thrBreakdown?.thrAmount ?: MonetaryPolicy.ZERO
    val currThr = current.thrBreakdown?.thrAmount ?: MonetaryPolicy.ZERO
    val prevReimb = sumCodes(previous) { it.componentCode == "REIMB" }
    val currReimb = sumCodes(current) { it.componentCode == "REIMB" }

    val items = listOf(
      buildItem("GROSS", "Gaji Bruto", previous.grossEarnings, current.grossEarnings, listOf("BASIC", "ALLOW_FIX", "ALLOW_VAR", "OVERTIME", "BONUS", "REIMB")),
      buildItem("NET", "Gaji Bersih (Take Home Pay)", previous.netSalary, current.netSalary, listOf("GROSS", "DEDUCTIONS")),
      buildItem("ALLOWANCE", "Total Tunjangan", prevAllow, currAllow, listOf("ALLOW_FIX", "ALLOW_POS", "ALLOW_MEAL", "ALLOW_TRANS", "ALLOW_VAR")),
      buildItem("DEDUCTIONS", "Total Potongan", previous.totalDeductions, current.totalDeductions, listOf("PPH21", "BPJS_KES_EEE", "BPJS_JHT_EEE", "BPJS_JP_EEE", "UNPAID_LEAVE", "LOAN")),
      buildItem("OVERTIME", "Upah Lembur", prevOt, currOt, listOf("OVERTIME")),
      buildItem("TAX", "PPh 21", previous.taxBreakdown.finalPph21, current.taxBreakdown.finalPph21, listOf("PPH21")),
      buildItem("BPJS", "Iuran BPJS Karyawan", prevBpjs, currBpjs, listOf("BPJS_KES_EEE", "BPJS_JHT_EEE", "BPJS_JP_EEE")),
      buildItem("BONUS", "Bonus / Insentif / Komisi", prevBonus, currBonus, listOf("BONUS", "INCENTIVE", "COMMISSION")),
      buildItem("THR", "THR", prevThr, currThr, listOf("THR")),
      buildItem("REIMB", "Reimbursement", prevReimb, currReimb, listOf("REIMB")),
    )

    val material = items.any { it.percentageDifference != null && it.percentageDifference.abs() >= MATERIAL_VARIANCE_PCT }
    val summary =
      if (material) "Terdeteksi perubahan material (≥ 5%) dibanding ${previous.periodName}."
      else "Perubahan periode berada di bawah ambang material 5%."

    return PayrollVarianceReport(previous.periodName, current.periodName, current.employeeId, items, material, summary)
  }

  /** Contextual Employee "Mengapa nominal ini?" FAQ answers derived strictly from deterministic trace records. */
  fun buildEmployeeFaqExplanations(
    current: PayrollTraceBundle,
    previous: PayrollTraceBundle? = null,
    thrBreakdown: ThrExplainabilityBreakdown? = current.thrBreakdown,
  ): List<EmployeePayslipFaq> {
    val netDiffText =
      if (previous == null) {
        "Belum ada periode pembanding yang tersedia untuk menjelaskan selisih gaji bersih."
      } else {
        val diff = current.netSalary.subtract(previous.netSalary)
        val dir = when {
          diff.signum() > 0 -> "naik"
          diff.signum() < 0 -> "turun"
          else -> "tidak berubah"
        }
        val variance = analyzeVariance(previous, current)
        val netReasons = variance.items.firstOrNull { it.metricCode == "NET" }?.supportedReasons.orEmpty().joinToString(", ")
        "Gaji bersih Anda $dir sebesar ${PayrollCalculationEngine.formatRupiah(diff.abs())} dibanding ${previous.periodName}. Penyebab didukung data: $netReasons."
      }

    val deductions = current.componentTraces.filter { it.componentCategory == ComponentCategory.DEDUCTION }
    val deductionAnswer =
      if (deductions.isEmpty()) "Tidak ada potongan pada periode ini."
      else deductions.joinToString("\n") { "• ${it.componentLabel}: ${PayrollCalculationEngine.formatRupiah(it.finalAmount)} (${it.taxTreatmentLabel})" }

    val otTrace = current.componentTraces.firstOrNull { it.componentCode == "OVERTIME" }
    val otAnswer =
      if (otTrace == null) "Tidak ada lembur yang disetujui pada periode ini."
      else "Total lembur: ${PayrollCalculationEngine.formatRupiah(otTrace.finalAmount)}. Rumus PP 35/2021 (1/173 × upah tetap × pengali jam). Referensi: ${otTrace.ruleVersion}."

    val tax = current.taxBreakdown
    val taxAnswer =
      "Metode: ${tax.methodLabel} (PTKP ${tax.ptkpCode}). Bruto pajak: ${PayrollCalculationEngine.formatRupiah(tax.monthlyTaxableGross)}. PPh 21: ${PayrollCalculationEngine.formatRupiah(tax.finalPph21)}. Aturan: ${tax.ruleVersion} (${tax.regulatoryRefId}). ${tax.notes}"

    val thrAnswer =
      if (thrBreakdown == null) "Data THR belum dihitung untuk periode ini."
      else "Status: ${if (thrBreakdown.isEligible) "Memenuhi syarat" else "Belum memenuhi syarat"} (${thrBreakdown.monthsOfService} bulan masa kerja). ${thrBreakdown.prorationFactorLabel} dari ${PayrollCalculationEngine.formatRupiah(thrBreakdown.applicableWageBasis)} = ${PayrollCalculationEngine.formatRupiah(thrBreakdown.thrAmount)} (${thrBreakdown.ruleVersion})."

    return listOf(
      EmployeePayslipFaq("faq-diff", "Mengapa gaji bulan ini berbeda?", netDiffText, listOf("NET", "GROSS"), isDataComplete = previous != null, dataNote = if (previous == null) "Periode pembanding belum tersedia" else null),
      EmployeePayslipFaq("faq-ded", "Mengapa ada potongan?", deductionAnswer, deductions.map { it.componentCode }),
      EmployeePayslipFaq("faq-ot", "Bagaimana lembur saya dihitung?", otAnswer, listOf("OVERTIME")),
      EmployeePayslipFaq("faq-tax", "Bagaimana PPh 21 saya dihitung?", taxAnswer, listOf("PPH21")),
      EmployeePayslipFaq("faq-thr", "Mengapa THR saya sebesar ini?", thrAnswer, listOf("THR"), isDataComplete = thrBreakdown != null),
    )
  }

  /** Blocks direct edits to finalized immutable payroll snapshots. */
  fun validateTraceEditBlocked(bundle: PayrollTraceBundle): String? =
    if (bundle.isFinalizedImmutable && !bundle.isSimulationOnly) {
      "Jejak kalkulasi historis bersifat permanen (immutable). Ajukan koreksi melalui alur Koreksi Payroll."
    } else null

  /** Validates tenant & role isolation for explainability access. */
  fun validateTraceAccess(
    context: ExplainabilityContext,
    targetTenantId: String,
    targetEmployeeId: String,
  ): String? {
    if (context.tenantId != targetTenantId) {
      return "Akses ditolak: data payroll berada di tenant lain."
    }
    if (!context.canViewEmployeeTrace(targetTenantId, targetEmployeeId)) {
      return "Akses ditolak: Anda hanya berhak melihat penjelasan slip gaji milik Anda sendiri."
    }
    return null
  }

  private fun computeOvertimeMultiplier(dayCategory: OvertimeDayCategory, hours: BigDecimal): BigDecimal =
    when (dayCategory) {
      OvertimeDayCategory.WORKDAY -> {
        val first = hours.min(BigDecimal.ONE)
        val rest = hours.subtract(BigDecimal.ONE).max(BigDecimal.ZERO)
        first.multiply(BigDecimal("1.5")).add(rest.multiply(BigDecimal("2.0")))
      }
      OvertimeDayCategory.REST_DAY_5_DAYS, OvertimeDayCategory.PUBLIC_HOLIDAY -> {
        val t1 = hours.min(BigDecimal("8"))
        val t2 = hours.subtract(BigDecimal("8")).max(BigDecimal.ZERO).min(BigDecimal.ONE)
        val t3 = hours.subtract(BigDecimal("9")).max(BigDecimal.ZERO)
        t1.multiply(BigDecimal("2.0")).add(t2.multiply(BigDecimal("3.0"))).add(t3.multiply(BigDecimal("4.0")))
      }
      OvertimeDayCategory.REST_DAY_6_DAYS -> {
        val t1 = hours.min(BigDecimal("7"))
        val t2 = hours.subtract(BigDecimal("7")).max(BigDecimal.ZERO).min(BigDecimal.ONE)
        val t3 = hours.subtract(BigDecimal("8")).max(BigDecimal.ZERO)
        t1.multiply(BigDecimal("2.0")).add(t2.multiply(BigDecimal("3.0"))).add(t3.multiply(BigDecimal("4.0")))
      }
    }

  private fun formatPlainIdr(amount: BigDecimal): String = PayrollCalculationEngine.formatRupiah(amount)
}
