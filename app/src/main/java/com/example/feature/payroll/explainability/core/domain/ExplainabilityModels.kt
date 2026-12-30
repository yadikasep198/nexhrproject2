package com.example.feature.payroll.explainability.core.domain

import com.example.feature.payroll.core.domain.ComponentCategory
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.core.domain.PtkpStatus
import com.example.feature.payroll.core.domain.TerCategory
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Documented monetary precision & rounding policy applied uniformly across
 * the deterministic NexHR Payroll Explainability Engine.
 */
object MonetaryPolicy {
  const val CURRENCY_CODE = "IDR"
  const val DISPLAY_STORAGE_SCALE = 0
  const val INTERMEDIATE_SCALE = 8
  const val PKP_FLOOR_UNIT = 1000L
  val ROUNDING_MODE: RoundingMode = RoundingMode.HALF_UP
  val PKP_ROUNDING_MODE: RoundingMode = RoundingMode.DOWN
  val MAX_SAFE_AMOUNT: BigDecimal = BigDecimal("999999999999999")
  val ZERO: BigDecimal = BigDecimal.ZERO.setScale(0, ROUNDING_MODE)

  const val SUMMARY_LABEL =
    "IDR • Presisi antara 8 desimal • Pembulatan akhir 0 desimal (HALF_UP) • PKP dibulatkan ke bawah kelipatan Rp1.000"

  fun normalizeFinal(value: BigDecimal): BigDecimal {
    require(value.abs() <= MAX_SAFE_AMOUNT) {
      "Overflow moneter terdeteksi: ${value.toPlainString()} melebihi batas aman IDR."
    }
    return value.setScale(DISPLAY_STORAGE_SCALE, ROUNDING_MODE)
  }

  fun normalizeNonNegative(value: BigDecimal): BigDecimal {
    val normalized = normalizeFinal(value)
    return if (normalized.signum() < 0) ZERO else normalized
  }

  fun roundPkpDown(rawPkp: BigDecimal): BigDecimal {
    if (rawPkp.signum() <= 0) return ZERO
    require(rawPkp <= MAX_SAFE_AMOUNT) {
      "Overflow PKP terdeteksi: ${rawPkp.toPlainString()}"
    }
    val unit = BigDecimal.valueOf(PKP_FLOOR_UNIT)
    return rawPkp.divide(unit, 0, PKP_ROUNDING_MODE).multiply(unit).setScale(0, ROUNDING_MODE)
  }
}

enum class TraceCalculationStatus(val label: String) {
  ESTIMATED("Estimasi"),
  CALCULATED("Dihitung"),
  PENDING_APPROVAL("Menunggu Persetujuan"),
  FINALIZED_IMMUTABLE("Final (Terkunci)"),
  SIMULATION_ONLY("Simulasi (Non-Produksi)"),
  CORRECTED_SUPERSEDED("Digantikan Koreksi"),
}

enum class ExplanationStatus(val label: String) {
  SUPPORTED_BY_DATA("Didukung Data"),
  PARTIAL_DATA("Data Sebagian"),
  UNIDENTIFIED_CAUSE("Penyebab belum teridentifikasi"),
}

data class CalculationStepTrace(
  val stepOrder: Int,
  val description: String,
  val expression: String,
  val intermediateValue: String,
)

data class ComponentDefinitionVersion(
  val componentCode: String,
  val version: String,
  val label: String,
  val category: ComponentCategory,
  val calculationBasis: String,
  val formulaId: String,
  val formulaVersion: String,
  val isTaxable: Boolean,
  val taxTreatmentLabel: String,
  val includedInBpjsKesBase: Boolean,
  val includedInBpjsTkBase: Boolean,
  val bpjsTreatmentLabel: String,
  val regulatoryRefId: String?,
  val companyPolicyRef: String?,
  val effectiveDateIso: String,
  val isRuleVerified: Boolean,
)

data class PayrollCalculationTrace(
  val id: String,
  val tenantId: String,
  val periodId: String,
  val periodName: String,
  val runId: String,
  val employeeId: String,
  val componentCode: String,
  val componentLabel: String,
  val componentCategory: ComponentCategory,
  val inputValues: Map<String, String>,
  val inputSource: String,
  val formulaId: String,
  val formulaVersion: String,
  val appliedRuleId: String,
  val ruleVersion: String,
  val regulatoryRefId: String?,
  val companyPolicyRef: String?,
  val effectiveDateIso: String,
  val steps: List<CalculationStepTrace>,
  val finalAmount: BigDecimal,
  val currencyCode: String = MonetaryPolicy.CURRENCY_CODE,
  val roundingPolicy: String = MonetaryPolicy.SUMMARY_LABEL,
  val calculatedAtIso: String,
  val engineVersion: String,
  val status: TraceCalculationStatus,
  val isTaxable: Boolean,
  val taxTreatmentLabel: String,
  val bpjsTreatmentLabel: String,
  val isEmployerContributionOnly: Boolean = false,
  val isRuleVerifiedForProduction: Boolean = false,
  val isReadOnlyHistorical: Boolean = false,
)

data class TaxExplainabilityBreakdown(
  val employeeId: String,
  val periodId: String,
  val taxMonth: Int,
  val methodLabel: String,
  val ptkpCode: String,
  val ptkpAnnualExemption: BigDecimal,
  val terCategory: TerCategory,
  val terRatePercent: BigDecimal,
  val taxableCashComponents: List<Pair<String, BigDecimal>>,
  val nonTaxableComponents: List<Pair<String, BigDecimal>>,
  val employerBpjsTaxablePremi: BigDecimal,
  val unpaidLeaveDeduction: BigDecimal,
  val monthlyTaxableGross: BigDecimal,
  val annualGross: BigDecimal?,
  val biayaJabatanAnnual: BigDecimal?,
  val annualJhtJpEmployee: BigDecimal?,
  val netAnnualIncome: BigDecimal?,
  val pkpRoundedDown: BigDecimal?,
  val annualPasal17Tax: BigDecimal?,
  val ytdTaxWithheldBefore: BigDecimal,
  val reconciliationAdjustment: BigDecimal?,
  val finalPph21: BigDecimal,
  val ruleId: String,
  val ruleVersion: String,
  val regulatoryRefId: String,
  val isSimulated: Boolean,
  val isVerifiedForProduction: Boolean,
  val notes: String,
)

data class BpjsProgramTrace(
  val programCode: String,
  val programName: String,
  val isEnrolled: Boolean,
  val contributionBasis: BigDecimal,
  val salaryCap: BigDecimal?,
  val salaryFloor: BigDecimal?,
  val appliedBase: BigDecimal,
  val employeeRatePercent: BigDecimal,
  val employerRatePercent: BigDecimal,
  val employeeAmount: BigDecimal,
  val employerAmount: BigDecimal,
  val effectiveDateIso: String,
  val regulatorySource: String,
  val regulatoryRefId: String,
  val ruleVersion: String,
  val isVerifiedForProduction: Boolean,
)

data class ThrExplainabilityBreakdown(
  val employeeId: String,
  val employeeName: String,
  val isEligible: Boolean,
  val monthsOfService: Int,
  val employmentConditionLabel: String,
  val applicableWageBasis: BigDecimal,
  val prorationFactorLabel: String,
  val companyPolicyRef: String?,
  val regulatoryRefId: String,
  val ruleVersion: String,
  val thrAmount: BigDecimal,
  val steps: List<CalculationStepTrace>,
  val isVerifiedForProduction: Boolean,
)

data class PayrollTraceBundle(
  val runId: String,
  val idempotencyKey: String,
  val tenantId: String,
  val periodId: String,
  val periodName: String,
  val runStatus: PayrollStatus,
  val employeeId: String,
  val employeeCode: String,
  val employeeName: String,
  val departmentName: String,
  val currencyCode: String = MonetaryPolicy.CURRENCY_CODE,
  val engineVersion: String,
  val formulaVersion: String,
  val calculatedAtIso: String,
  val inputSnapshotHash: String,
  val isFinalizedImmutable: Boolean,
  val isSimulationOnly: Boolean,
  val grossEarnings: BigDecimal,
  val totalDeductions: BigDecimal,
  val netSalary: BigDecimal,
  val componentTraces: List<PayrollCalculationTrace>,
  val taxBreakdown: TaxExplainabilityBreakdown,
  val bpjsPrograms: List<BpjsProgramTrace>,
  val thrBreakdown: ThrExplainabilityBreakdown?,
  val approvalActorName: String? = null,
  val approvedAtLabel: String? = null,
  val correctionCount: Int = 0,
  val roundingPolicySummary: String = MonetaryPolicy.SUMMARY_LABEL,
)

data class PayrollSimulationScenarioInput(
  val scenarioName: String,
  val employeeId: String,
  val basicSalaryOverride: BigDecimal? = null,
  val fixedAllowanceOverride: BigDecimal? = null,
  val variableAllowanceOverride: BigDecimal? = null,
  val bonusAmountOverride: BigDecimal? = null,
  val extraOvertimeHours: BigDecimal = BigDecimal.ZERO,
  val extraOvertimeCategory: OvertimeDayCategory = OvertimeDayCategory.WORKDAY,
  val unpaidLeaveDaysOverride: Int? = null,
  val ptkpOverride: PtkpStatus? = null,
  val taxRateAdjustmentPercent: BigDecimal? = null,
)

data class PayrollSimulationResult(
  val simulationId: String,
  val tenantId: String = "tenant-nex-demo",
  val scenarioName: String,
  val periodId: String,
  val periodName: String,
  val employeeId: String,
  val employeeName: String,
  val isSimulationOnly: Boolean = true,
  val statusLabel: String = "SIMULASI — BUKAN PAYROLL FINAL",
  val baselineGross: BigDecimal,
  val baselineDeductions: BigDecimal,
  val baselineNet: BigDecimal,
  val baselinePph21: BigDecimal,
  val baselineBpjsEmployee: BigDecimal,
  val simulatedGross: BigDecimal,
  val simulatedDeductions: BigDecimal,
  val simulatedNet: BigDecimal,
  val simulatedPph21: BigDecimal,
  val simulatedBpjsEmployee: BigDecimal,
  val grossDelta: BigDecimal,
  val netDelta: BigDecimal,
  val pph21Delta: BigDecimal,
  val assumptions: List<String>,
  val traceBundle: PayrollTraceBundle,
  val createdAtIso: String,
)

data class VarianceLineItem(
  val metricCode: String,
  val metricLabel: String,
  val previousAmount: BigDecimal,
  val currentAmount: BigDecimal,
  val difference: BigDecimal,
  val percentageDifference: BigDecimal?,
  val explanationStatus: ExplanationStatus,
  val supportedReasons: List<String>,
  val contributingComponentCodes: List<String>,
  val relevantRuleChanges: List<String>,
  val sourceDataChanges: List<String>,
)

data class PayrollVarianceMetadata(
  val isNewEmployee: Boolean = false,
  val isResigned: Boolean = false,
  val hasSalaryAdjustment: Boolean = false,
  val hasPromotion: Boolean = false,
  val hasTaxStatusChange: Boolean = false,
  val hasBpjsRuleChange: Boolean = false,
  val hasPayrollCorrection: Boolean = false,
)

data class PayrollVarianceReport(
  val previousPeriodName: String,
  val currentPeriodName: String,
  val employeeId: String?,
  val items: List<VarianceLineItem>,
  val hasMaterialVariance: Boolean,
  val summaryNote: String,
)

data class EmployeePayslipFaq(
  val id: String,
  val question: String,
  val answer: String,
  val referencedComponentCodes: List<String>,
  val isDataComplete: Boolean = true,
  val dataNote: String? = null,
)

sealed interface AiPayrollExplanationResult {
  data class Blocked(val reason: String) : AiPayrollExplanationResult

  data class Generated(
    val explanationText: String,
    val referencedTraceIds: List<String>,
    val isPreliminary: Boolean = true,
    val dataIncompleteWarning: String? = null,
  ) : AiPayrollExplanationResult
}

data class ExplainabilityAuditRecord(
  val id: String,
  val tenantId: String,
  val timestampIso: String,
  val actorName: String,
  val roleLabel: String,
  val action: String,
  val targetRef: String,
  val detail: String,
)
