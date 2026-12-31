package com.example.feature.payroll.core.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * Deterministic Indonesian Payroll Calculation Engine.
 * - Uses BigDecimal exclusively (NEVER Float/Double for money).
 * - Versions BPJS, PPh 21, Overtime, and THR rules.
 * - Explains every calculated line item for Payroll Explainability.
 * - Blocks unapproved overtime, duplicate inputs, self-approval, and unsafe formulas.
 */
object PayrollCalculationEngine {

  const val ENGINE_VERSION = "NEX-PAY-2026.1"
  const val FORMULA_VERSION = "FORM-ID-1.0"
  const val TAX_RULE_VERSION = "PP58-2023/PMK168-2023-v1"
  const val OVERTIME_RULE_VERSION = "PP35-2021-Art31-32-v1"
  const val THR_RULE_VERSION = "PERMENAKER-6-2016-v1"

  private val ONE_HUNDRED = BigDecimal("100")
  private val HOURS_DIVISOR = BigDecimal("173")
  private val MAX_BIAYA_JABATAN_ANNUAL = BigDecimal("6000000")
  private val BIAYA_JABATAN_RATE = BigDecimal("0.05")
  private val TWELVE = BigDecimal("12")

  /** Verified baseline config as of 2026-12-27 (requires legal/tax confirmation prior to production). */
  val defaultBpjsRule2026 =
    BpjsRuleVersion(
      version = "BPJS-ID-2026.1",
      effectiveDateIso = "2026-03-01",
      endDateIso = null,
      sourceRegulation = "Perpres BPJS Kesehatan & Penyesuaian Batas Upah JP 2025/2026",
      kesEmployerPercent = BigDecimal("4.00"),
      kesEmployeePercent = BigDecimal("1.00"),
      kesSalaryCap = BigDecimal("12000000"),
      jhtEmployerPercent = BigDecimal("3.70"),
      jhtEmployeePercent = BigDecimal("2.00"),
      jpEmployerPercent = BigDecimal("2.00"),
      jpEmployeePercent = BigDecimal("1.00"),
      jpSalaryCap = BigDecimal("11086300"),
      jkmEmployerPercent = BigDecimal("0.30"),
      jkpInfoCap = BigDecimal("5000000"),
      isVerifiedForProduction = false,
    )

  fun roundIdr(amount: BigDecimal): BigDecimal = amount.setScale(0, RoundingMode.HALF_UP)

  fun formatRupiah(amount: BigDecimal): String {
    val formatter = NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID"))
    val rounded = roundIdr(amount)
    val prefix = if (rounded.signum() < 0) "-Rp " else "Rp "
    return prefix + formatter.format(rounded.abs().toLong())
  }

  /** UU PDP masking helpers for bank account & tax IDs. */
  fun maskBankAccount(raw: String?): String {
    if (raw.isNullOrBlank()) return "-"
    val digits = raw.filter { it.isDigit() }
    return if (digits.length < 4) "****" else "******${digits.takeLast(4)}"
  }

  fun maskNpwp(raw: String?): String {
    if (raw.isNullOrBlank()) return "Belum diisi"
    val digits = raw.filter { it.isDigit() }
    return if (digits.length < 6) "***" else "${digits.take(2)}.***.***.*-${digits.takeLast(3)}"
  }

  /** Safe, allowlisted formula evaluator — never executes arbitrary scripts. */
  fun evaluateSafeComponent(
    def: SalaryComponentDef,
    basicSalary: BigDecimal,
    grossSoFar: BigDecimal,
    presentDays: Int,
  ): BigDecimal =
    when (def.formulaType) {
      SafeFormulaType.FIXED -> roundIdr(def.defaultValue)
      SafeFormulaType.PERCENT_OF_BASIC ->
        roundIdr(basicSalary.multiply(def.defaultValue).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP))
      SafeFormulaType.PERCENT_OF_GROSS ->
        roundIdr(grossSoFar.multiply(def.defaultValue).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP))
      SafeFormulaType.DAILY_RATE ->
        roundIdr(def.defaultValue.multiply(BigDecimal(presentDays.coerceAtLeast(0))))
      SafeFormulaType.HOURLY_OVERTIME -> BigDecimal.ZERO // Handled via calculateOvertimePay
    }

  /**
   * PP 35/2021 Article 31–32 overtime calculation.
   * Hourly basis = (Basic Salary + Fixed Allowance) / 173.
   * Strictly ignores unapproved overtime items!
   */
  fun calculateOvertimePay(
    basicSalary: BigDecimal,
    fixedAllowance: BigDecimal,
    items: List<OvertimeInput>,
  ): Pair<BigDecimal, String> {
    val approved = items.filter { it.isApproved && it.hours.signum() > 0 }
    if (approved.isEmpty()) return BigDecimal.ZERO to "Tidak ada lembur disetujui."

    val wageBase = basicSalary.add(fixedAllowance)
    val hourlyRate = wageBase.divide(HOURS_DIVISOR, 6, RoundingMode.HALF_UP)
    var totalMultiplier = BigDecimal.ZERO
    val notes = mutableListOf<String>()

    approved.forEach { ot ->
      val hrs = ot.hours
      val mult =
        when (ot.dayCategory) {
          OvertimeDayCategory.WORKDAY -> {
            val first = hrs.min(BigDecimal.ONE)
            val rest = (hrs.subtract(BigDecimal.ONE)).max(BigDecimal.ZERO)
            first.multiply(BigDecimal("1.5")).add(rest.multiply(BigDecimal("2.0")))
          }
          OvertimeDayCategory.REST_DAY_5_DAYS, OvertimeDayCategory.PUBLIC_HOLIDAY -> {
            val tier1 = hrs.min(BigDecimal("8"))
            val tier2 = hrs.subtract(BigDecimal("8")).max(BigDecimal.ZERO).min(BigDecimal.ONE)
            val tier3 = hrs.subtract(BigDecimal("9")).max(BigDecimal.ZERO)
            tier1.multiply(BigDecimal("2.0"))
              .add(tier2.multiply(BigDecimal("3.0")))
              .add(tier3.multiply(BigDecimal("4.0")))
          }
          OvertimeDayCategory.REST_DAY_6_DAYS -> {
            val tier1 = hrs.min(BigDecimal("7"))
            val tier2 = hrs.subtract(BigDecimal("7")).max(BigDecimal.ZERO).min(BigDecimal.ONE)
            val tier3 = hrs.subtract(BigDecimal("8")).max(BigDecimal.ZERO)
            tier1.multiply(BigDecimal("2.0"))
              .add(tier2.multiply(BigDecimal("3.0")))
              .add(tier3.multiply(BigDecimal("4.0")))
          }
        }
      totalMultiplier = totalMultiplier.add(mult)
      notes += "${ot.dateIso} (${ot.dayCategory.label}): ${hrs.stripTrailingZeros().toPlainString()}j = ${mult.stripTrailingZeros().toPlainString()}x"
    }

    val amount = roundIdr(hourlyRate.multiply(totalMultiplier))
    return amount to "Dasar 1/173 dari ${formatRupiah(wageBase)}/bln; ${notes.joinToString("; ")} [$OVERTIME_RULE_VERSION]"
  }

  data class BpjsBreakdown(
    val kesEmployer: BigDecimal,
    val kesEmployee: BigDecimal,
    val jhtEmployer: BigDecimal,
    val jhtEmployee: BigDecimal,
    val jpEmployer: BigDecimal,
    val jpEmployee: BigDecimal,
    val jkkEmployer: BigDecimal,
    val jkmEmployer: BigDecimal,
    val employeeTotal: BigDecimal,
    val employerTotal: BigDecimal,
    val taxableEmployerPremi: BigDecimal, // Kes + JKK + JKM per PMK 168/2023
  )

  fun calculateBpjs(
    profile: EmployeePayrollProfile,
    rule: BpjsRuleVersion = defaultBpjsRule2026,
  ): BpjsBreakdown {
    val fixedWage = profile.basicSalary.add(profile.fixedAllowance)
    val kesBase = fixedWage.min(rule.kesSalaryCap)
    val jpBase = fixedWage.min(rule.jpSalaryCap)

    val kesEmp = if (profile.bpjsKesEnrolled) roundIdr(kesBase.multiply(rule.kesEmployerPercent).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)) else BigDecimal.ZERO
    val kesEee = if (profile.bpjsKesEnrolled) roundIdr(kesBase.multiply(rule.kesEmployeePercent).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)) else BigDecimal.ZERO
    val jhtEmp = if (profile.bpjsTkJhtEnrolled) roundIdr(fixedWage.multiply(rule.jhtEmployerPercent).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)) else BigDecimal.ZERO
    val jhtEee = if (profile.bpjsTkJhtEnrolled) roundIdr(fixedWage.multiply(rule.jhtEmployeePercent).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)) else BigDecimal.ZERO
    val jpEmp = if (profile.bpjsTkJpEnrolled) roundIdr(jpBase.multiply(rule.jpEmployerPercent).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)) else BigDecimal.ZERO
    val jpEee = if (profile.bpjsTkJpEnrolled) roundIdr(jpBase.multiply(rule.jpEmployeePercent).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)) else BigDecimal.ZERO
    val jkkEmp = if (profile.bpjsTkJhtEnrolled) roundIdr(fixedWage.multiply(profile.bpjsTkJkkRatePercent).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)) else BigDecimal.ZERO
    val jkmEmp = if (profile.bpjsTkJkmEnrolled) roundIdr(fixedWage.multiply(rule.jkmEmployerPercent).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)) else BigDecimal.ZERO

    val eeeTotal = kesEee.add(jhtEee).add(jpEee)
    val empTotal = kesEmp.add(jhtEmp).add(jpEmp).add(jkkEmp).add(jkmEmp)
    val taxablePremi = kesEmp.add(jkkEmp).add(jkmEmp)
    return BpjsBreakdown(kesEmp, kesEee, jhtEmp, jhtEee, jpEmp, jpEee, jkkEmp, jkmEmp, eeeTotal, empTotal, taxablePremi)
  }

  /**
   * PP 58/2023 TER Monthly brackets (representative verified subset across categories A, B, C).
   * Always cross-check full DJP official table before production filing!
   */
  fun lookupTerPercent(category: TerCategory, monthlyTaxableGross: BigDecimal): BigDecimal {
    val g = monthlyTaxableGross
    return when (category) {
      TerCategory.A ->
        when {
          g <= BigDecimal("5400000") -> BigDecimal("0.00")
          g <= BigDecimal("5650000") -> BigDecimal("0.25")
          g <= BigDecimal("6300000") -> BigDecimal("0.75")
          g <= BigDecimal("7500000") -> BigDecimal("1.25")
          g <= BigDecimal("8550000") -> BigDecimal("1.50")
          g <= BigDecimal("10050000") -> BigDecimal("2.00")
          g <= BigDecimal("11600000") -> BigDecimal("3.00")
          g <= BigDecimal("13700000") -> BigDecimal("5.00")
          g <= BigDecimal("16950000") -> BigDecimal("7.00")
          g <= BigDecimal("21950000") -> BigDecimal("9.00")
          g <= BigDecimal("26450000") -> BigDecimal("11.00")
          g <= BigDecimal("32400000") -> BigDecimal("13.00")
          else -> BigDecimal("15.00")
        }
      TerCategory.B ->
        when {
          g <= BigDecimal("6200000") -> BigDecimal("0.00")
          g <= BigDecimal("6500000") -> BigDecimal("0.25")
          g <= BigDecimal("7450000") -> BigDecimal("0.75")
          g <= BigDecimal("8550000") -> BigDecimal("1.50")
          g <= BigDecimal("10750000") -> BigDecimal("2.00")
          g <= BigDecimal("12600000") -> BigDecimal("4.00")
          g <= BigDecimal("15100000") -> BigDecimal("6.00")
          g <= BigDecimal("19600000") -> BigDecimal("8.00")
          g <= BigDecimal("24100000") -> BigDecimal("10.00")
          g <= BigDecimal("28500000") -> BigDecimal("12.00")
          else -> BigDecimal("14.00")
        }
      TerCategory.C ->
        when {
          g <= BigDecimal("6600000") -> BigDecimal("0.00")
          g <= BigDecimal("7000000") -> BigDecimal("0.25")
          g <= BigDecimal("8350000") -> BigDecimal("1.00")
          g <= BigDecimal("10950000") -> BigDecimal("2.00")
          g <= BigDecimal("14100000") -> BigDecimal("4.00")
          g <= BigDecimal("17100000") -> BigDecimal("6.00")
          g <= BigDecimal("22200000") -> BigDecimal("8.00")
          g <= BigDecimal("27000000") -> BigDecimal("10.00")
          else -> BigDecimal("12.00")
        }
    }
  }

  /** UU HPP Pasal 17 progressive annual tax brackets. */
  fun calculatePasal17AnnualTax(pkp: BigDecimal): BigDecimal {
    if (pkp.signum() <= 0) return BigDecimal.ZERO
    var remaining = pkp
    var tax = BigDecimal.ZERO
    val brackets =
      listOf(
        BigDecimal("60000000") to BigDecimal("0.05"),
        BigDecimal("190000000") to BigDecimal("0.15"),
        BigDecimal("250000000") to BigDecimal("0.25"),
        BigDecimal("4500000000") to BigDecimal("0.30"),
      )
    for ((limit, rate) in brackets) {
      val slice = remaining.min(limit)
      tax = tax.add(slice.multiply(rate))
      remaining = remaining.subtract(slice)
      if (remaining.signum() <= 0) break
    }
    if (remaining.signum() > 0) {
      tax = tax.add(remaining.multiply(BigDecimal("0.35")))
    }
    return roundIdr(tax)
  }

  /**
   * PMK 168/2023 PPh 21 calculation supporting:
   * - Monthly TER (taxMonth 1..11)
   * - Final Period Annual Reconciliation (taxMonth == 12) subtracting YTD withheld
   * - Supports GROSS, GROSS_UP (convergent tax allowance), and NET (company-borne tax)
   */
  fun calculatePph21(
    profile: EmployeePayrollProfile,
    monthlyTaxableGross: BigDecimal,
    employeeJhtJpMonthly: BigDecimal,
    taxMonth: Int,
    ytdTaxWithheldBefore: BigDecimal = BigDecimal.ZERO,
    ytdTaxableGrossBefore: BigDecimal? = null,
  ): Triple<BigDecimal, String, String> {
    val baseResult =
      calculatePph21Raw(
        profile = profile,
        monthlyTaxableGross = monthlyTaxableGross,
        employeeJhtJpMonthly = employeeJhtJpMonthly,
        taxMonth = taxMonth,
        ytdTaxWithheldBefore = ytdTaxWithheldBefore,
        ytdTaxableGrossBefore = ytdTaxableGrossBefore,
      )
    if (profile.taxMethod != TaxMethod.GROSS_UP) {
      val methodSuffix = if (profile.taxMethod == TaxMethod.NET) " [Metode NET]" else ""
      return Triple(baseResult.first, baseResult.second + methodSuffix, baseResult.third)
    }

    // Convergent Gross-Up (Tunjangan Pajak == PPh 21)
    var taxAllowance = baseResult.first
    var finalRes = baseResult
    repeat(25) {
      val candidate =
        calculatePph21Raw(
          profile = profile,
          monthlyTaxableGross = monthlyTaxableGross.add(taxAllowance),
          employeeJhtJpMonthly = employeeJhtJpMonthly,
          taxMonth = taxMonth,
          ytdTaxWithheldBefore = ytdTaxWithheldBefore,
          ytdTaxableGrossBefore = ytdTaxableGrossBefore,
        )
      finalRes = candidate
      if (candidate.first == taxAllowance) {
        return Triple(
          candidate.first,
          "${candidate.second} [Gross-Up]",
          "${candidate.third} • Tunjangan Pajak Gross-Up ${formatRupiah(candidate.first)}",
        )
      }
      taxAllowance = candidate.first
    }
    return Triple(
      finalRes.first,
      "${finalRes.second} [Gross-Up]",
      "${finalRes.third} • Tunjangan Pajak Gross-Up ${formatRupiah(finalRes.first)}",
    )
  }

  private fun calculatePph21Raw(
    profile: EmployeePayrollProfile,
    monthlyTaxableGross: BigDecimal,
    employeeJhtJpMonthly: BigDecimal,
    taxMonth: Int,
    ytdTaxWithheldBefore: BigDecimal,
    ytdTaxableGrossBefore: BigDecimal?,
  ): Triple<BigDecimal, String, String> {
    if (!profile.isPermanentEmployee) {
      val rate = lookupTerPercent(profile.ptkpStatus.terCategory, monthlyTaxableGross)
      val tax = roundIdr(monthlyTaxableGross.multiply(rate).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP))
      return Triple(tax, "Non-Tetap • ${profile.ptkpStatus.terCategory.label} ($rate%)", "Bruto pajak ${formatRupiah(monthlyTaxableGross)} × $rate% [$TAX_RULE_VERSION]")
    }

    if (taxMonth in 1..11) {
      val rate = lookupTerPercent(profile.ptkpStatus.terCategory, monthlyTaxableGross)
      val tax = roundIdr(monthlyTaxableGross.multiply(rate).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP))
      return Triple(
        tax,
        "TER Bulanan ${profile.ptkpStatus.terCategory.label} (${profile.ptkpStatus.code}) • ${rate.stripTrailingZeros().toPlainString()}%",
        "Masa $taxMonth: Bruto pajak ${formatRupiah(monthlyTaxableGross)} × ${rate.stripTrailingZeros().toPlainString()}% (termasuk premi BPJS Kes/JKK/JKM pemberi kerja) [$TAX_RULE_VERSION]",
      )
    }

    // Month 12: Annualized or actual YTD reconciliation (Pasal 17 UU PPh / PMK 168/2023)
    val annualGross =
      if (ytdTaxableGrossBefore != null && ytdTaxableGrossBefore.signum() > 0) {
        ytdTaxableGrossBefore.add(monthlyTaxableGross)
      } else {
        monthlyTaxableGross.multiply(TWELVE)
      }
    val biayaJabatan = annualGross.multiply(BIAYA_JABATAN_RATE).min(MAX_BIAYA_JABATAN_ANNUAL)
    val annualJhtJp = employeeJhtJpMonthly.multiply(TWELVE)
    val netAnnual = annualGross.subtract(biayaJabatan).subtract(annualJhtJp).max(BigDecimal.ZERO)
    val pkpRaw = netAnnual.subtract(profile.ptkpStatus.annualExemptionIdr).max(BigDecimal.ZERO)
    // Round PKP down to nearest 1.000 per UU PPh
    val pkp = pkpRaw.divide(BigDecimal("1000"), 0, RoundingMode.DOWN).multiply(BigDecimal("1000"))
    val annualTax = calculatePasal17AnnualTax(pkp)
    val decTax = annualTax.subtract(ytdTaxWithheldBefore).max(BigDecimal.ZERO)
    val note = "Rekonsiliasi Akhir (Des): Bruto/thn ${formatRupiah(annualGross)} - Biaya Jabatan ${formatRupiah(biayaJabatan)} - JHT/JP ${formatRupiah(annualJhtJp)} - PTKP ${profile.ptkpStatus.code} ${formatRupiah(profile.ptkpStatus.annualExemptionIdr)} = PKP ${formatRupiah(pkp)} → PPh21/thn ${formatRupiah(annualTax)} - Dipotong Jan–Nov ${formatRupiah(ytdTaxWithheldBefore)}"
    return Triple(decTax, "Rekonsiliasi Pasal 17 (${profile.ptkpStatus.code})", note)
  }

  /** Permenaker No. 6 Tahun 2016 THR calculation. */
  fun calculateThr(monthlyWageBasis: BigDecimal, monthsOfService: Int): Triple<Boolean, BigDecimal, String> =
    when {
      monthsOfService < 1 -> Triple(false, BigDecimal.ZERO, "Masa kerja < 1 bulan: belum memenuhi syarat THR [$THR_RULE_VERSION]")
      monthsOfService < 12 -> {
        val thr = roundIdr(monthlyWageBasis.multiply(BigDecimal(monthsOfService)).divide(TWELVE, 6, RoundingMode.HALF_UP))
        Triple(true, thr, "Proporsional: $monthsOfService/12 × ${formatRupiah(monthlyWageBasis)} [$THR_RULE_VERSION]")
      }
      else -> Triple(true, roundIdr(monthlyWageBasis), "Masa kerja ≥ 12 bulan: 1 × ${formatRupiah(monthlyWageBasis)} [$THR_RULE_VERSION]")
    }

  /** Full deterministic employee payroll calculation producing explainability + exceptions. */
  fun calculateEmployeePayroll(
    period: PayrollPeriod,
    profile: EmployeePayrollProfile,
    attendance: AttendanceSnapshotInput?,
    overtimes: List<OvertimeInput>,
    approvedReimbursements: List<ReimbursementClaim>,
    bpjsRule: BpjsRuleVersion = defaultBpjsRule2026,
    ytdTaxWithheldBefore: BigDecimal = BigDecimal.ZERO,
    previousNetSalary: BigDecimal? = null,
    runId: String = "run-calc",
    ytdTaxableGrossBefore: BigDecimal? = null,
  ): Pair<PayrollCalculationBreakdown, List<PayrollExceptionItem>> {
    val exceptions = mutableListOf<PayrollExceptionItem>()
    val lines = mutableListOf<PayrollLineItem>()

    // A statutory period outside 1..12 must never fall through to annual December
    // reconciliation. Keep preview output deterministic but mark it non-approvable.
    val validTaxMonth = period.taxMonth in 1..12
    if (!validTaxMonth) {
      exceptions += PayrollExceptionItem(
        id = "exc-tax-period-${profile.employeeId}",
        runId = runId,
        employeeId = profile.employeeId,
        employeeName = profile.employeeName,
        type = ExceptionType.CALCULATION_ERROR,
        severity = ExceptionSeverity.CRITICAL,
        message = "Masa pajak harus berada pada rentang 1–12. Perhitungan PPh 21 ditahan.",
      )
    }

    // Production fail-closed gate: this engine currently ships a non-production BPJS
    // fallback and a representative (not complete) TER subset. Keep calculations
    // explainable for preview, but emit CRITICAL exceptions so these results cannot
    // be treated as approval-ready payroll.
    val bpjsPeriodCovered = runCatching {
      val periodStart = java.time.LocalDate.parse(period.startDateIso)
      val periodEnd = java.time.LocalDate.parse(period.endDateIso)
      val ruleStart = java.time.LocalDate.parse(bpjsRule.effectiveDateIso)
      val ruleEnd = bpjsRule.endDateIso?.let { java.time.LocalDate.parse(it) }
      periodStart.isAfter(periodEnd).not() &&
        !ruleStart.isAfter(periodStart) &&
        (ruleEnd == null || !ruleEnd.isBefore(periodEnd))
    }.getOrDefault(false)
    if (!bpjsRule.isVerifiedForProduction || !bpjsPeriodCovered) {
      exceptions += PayrollExceptionItem(
        id = "exc-bpjs-rule-${profile.employeeId}",
        runId = runId,
        employeeId = profile.employeeId,
        employeeName = profile.employeeName,
        type = ExceptionType.CALCULATION_ERROR,
        severity = ExceptionSeverity.CRITICAL,
        message = "Versi aturan BPJS belum terverifikasi untuk produksi atau tidak mencakup seluruh periode payroll.",
      )
    }
    exceptions += PayrollExceptionItem(
      id = "exc-tax-rule-${profile.employeeId}",
      runId = runId,
      employeeId = profile.employeeId,
      employeeName = profile.employeeName,
      type = ExceptionType.CALCULATION_ERROR,
      severity = ExceptionSeverity.CRITICAL,
      message = "Engine PPh 21 masih menggunakan subset TER representatif; hasil belum boleh dipakai untuk approval atau pembayaran produksi.",
    )

    if (attendance == null || attendance.missingPunchCount > 0) {
      exceptions += PayrollExceptionItem(
        id = "exc-att-${profile.employeeId}",
        runId = runId,
        employeeId = profile.employeeId,
        employeeName = profile.employeeName,
        type = ExceptionType.ATTENDANCE_INCOMPLETE,
        severity = ExceptionSeverity.WARNING,
        message = if (attendance == null) "Data absensi belum tersedia untuk periode ini." else "${attendance.missingPunchCount} log absensi tidak memiliki pasangan check-in/out.",
      )
    }
    if (attendance?.isDuplicateDetected == true) {
      exceptions += PayrollExceptionItem(
        id = "exc-dup-${profile.employeeId}",
        runId = runId,
        employeeId = profile.employeeId,
        employeeName = profile.employeeName,
        type = ExceptionType.DUPLICATE_INPUT,
        severity = ExceptionSeverity.CRITICAL,
        message = "Terdeteksi duplikasi snapshot absensi — perhitungan harus diverifikasi.",
      )
    }
    val unapprovedOtCount = overtimes.count { !it.isApproved }
    if (unapprovedOtCount > 0) {
      exceptions += PayrollExceptionItem(
        id = "exc-ot-${profile.employeeId}",
        runId = runId,
        employeeId = profile.employeeId,
        employeeName = profile.employeeName,
        type = ExceptionType.OVERTIME_UNAPPROVED,
        severity = ExceptionSeverity.WARNING,
        message = "$unapprovedOtCount pengajuan lembur belum disetujui dan tidak dimasukkan ke nominal final.",
      )
    }
    if (!profile.bankVerified || profile.rawAccountNumber.isNullOrBlank()) {
      exceptions += PayrollExceptionItem(
        id = "exc-bank-${profile.employeeId}",
        runId = runId,
        employeeId = profile.employeeId,
        employeeName = profile.employeeName,
        type = ExceptionType.BANK_UNVERIFIED,
        severity = ExceptionSeverity.CRITICAL,
        message = "Rekening bank ${profile.bankName} belum terverifikasi.",
      )
    }
    if (!profile.taxVerified || profile.rawNpwp.isNullOrBlank()) {
      exceptions += PayrollExceptionItem(
        id = "exc-tax-${profile.employeeId}",
        runId = runId,
        employeeId = profile.employeeId,
        employeeName = profile.employeeName,
        type = ExceptionType.TAX_INCOMPLETE,
        severity = ExceptionSeverity.WARNING,
        message = "Identitas pajak (NPWP/NIK) belum lengkap atau belum diverifikasi.",
      )
    }
    if (!profile.bpjsVerified) {
      exceptions += PayrollExceptionItem(
        id = "exc-bpjs-${profile.employeeId}",
        runId = runId,
        employeeId = profile.employeeId,
        employeeName = profile.employeeName,
        type = ExceptionType.BPJS_INCOMPLETE,
        severity = ExceptionSeverity.WARNING,
        message = "Status kepesertaan BPJS belum tervalidasi.",
      )
    }

    // Earnings
    lines += PayrollLineItem("BASIC", "Gaji Pokok", ComponentCategory.EARNING, roundIdr(profile.basicSalary), true, "Gaji pokok efektif ${profile.effectiveDateIso} (Grade ${profile.salaryGrade})")
    if (profile.fixedAllowance.signum() > 0) {
      lines += PayrollLineItem("ALLOW_FIX", "Tunjangan Tetap / Jabatan", ComponentCategory.EARNING, roundIdr(profile.fixedAllowance), true, "Komponen tetap & masuk dasar upah lembur/BPJS")
    }
    if (profile.variableAllowances.signum() > 0) {
      lines += PayrollLineItem("ALLOW_VAR", "Tunjangan Variabel (Transport/Makan)", ComponentCategory.EARNING, roundIdr(profile.variableAllowances), true, "Tunjangan tidak tetap periode berjalan")
    }

    val (overtimePay, otExplain) = calculateOvertimePay(profile.basicSalary, profile.fixedAllowance, overtimes)
    if (overtimePay.signum() > 0) {
      lines += PayrollLineItem("OVERTIME", "Upah Lembur (Disetujui)", ComponentCategory.EARNING, overtimePay, true, otExplain)
    }

    val validReimb = approvedReimbursements.filter { it.approvalStatus == "APPROVED" && it.paymentStatus != "PAID" && !it.isDuplicateFlagged }
    val reimbTotal = validReimb.fold(BigDecimal.ZERO) { acc, r -> acc.add(roundIdr(r.amount)) }
    if (reimbTotal.signum() > 0) {
      lines += PayrollLineItem("REIMB", "Reimbursement Disetujui (Non-Taxable)", ComponentCategory.EARNING, reimbTotal, false, "${validReimb.size} klaim disetujui — diklasifikasikan terpisah dari gaji kena pajak")
    }

    // Unpaid leave deduction
    val unpaidDays = attendance?.unpaidLeaveDays ?: 0
    val scheduledDays = (attendance?.workingDaysScheduled ?: 22).coerceAtLeast(1)
    val unpaidDeduction =
      if (unpaidDays > 0) {
        roundIdr(profile.basicSalary.add(profile.fixedAllowance).multiply(BigDecimal(unpaidDays)).divide(BigDecimal(scheduledDays), 6, RoundingMode.HALF_UP))
      } else BigDecimal.ZERO

    val baseGrossEarnings = lines.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.amount) }
    val taxableCashEarnings = lines.filter { it.isTaxable }.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.amount) }

    // BPJS
    val bpjs = calculateBpjs(profile, bpjsRule)
    if (bpjs.kesEmployer.signum() > 0) lines += PayrollLineItem("BPJS_KES_EMP", "BPJS Kesehatan (Perusahaan 4%)", ComponentCategory.EARNING, bpjs.kesEmployer, true, "Ditanggung pemberi kerja, menambah bruto pajak (PMK 168/2023)", isEmployerContributionOnly = true)
    if (bpjs.jkkEmployer.signum() > 0) lines += PayrollLineItem("BPJS_JKK_EMP", "BPJS TK JKK (Perusahaan)", ComponentCategory.EARNING, bpjs.jkkEmployer, true, "Tarif risiko ${profile.bpjsTkJkkRatePercent}%, menambah bruto pajak", isEmployerContributionOnly = true)
    if (bpjs.jkmEmployer.signum() > 0) lines += PayrollLineItem("BPJS_JKM_EMP", "BPJS TK JKM (Perusahaan 0.30%)", ComponentCategory.EARNING, bpjs.jkmEmployer, true, "Ditanggung pemberi kerja, menambah bruto pajak", isEmployerContributionOnly = true)

    // Deductions
    if (bpjs.kesEmployee.signum() > 0) lines += PayrollLineItem("BPJS_KES_EEE", "Potongan BPJS Kesehatan (1%)", ComponentCategory.DEDUCTION, bpjs.kesEmployee, false, "1% dari upah tetap (maks ${formatRupiah(bpjsRule.kesSalaryCap)}) [${bpjsRule.version}]")
    if (bpjs.jhtEmployee.signum() > 0) lines += PayrollLineItem("BPJS_JHT_EEE", "Potongan BPJS TK JHT (2%)", ComponentCategory.DEDUCTION, bpjs.jhtEmployee, false, "2% dari upah tetap tanpa plafon [${bpjsRule.version}]")
    if (bpjs.jpEmployee.signum() > 0) lines += PayrollLineItem("BPJS_JP_EEE", "Potongan BPJS TK JP (1%)", ComponentCategory.DEDUCTION, bpjs.jpEmployee, false, "1% dari upah tetap (maks ${formatRupiah(bpjsRule.jpSalaryCap)}) [${bpjsRule.version}]")
    if (unpaidDeduction.signum() > 0) lines += PayrollLineItem("UNPAID_LEAVE", "Potongan Cuti Tanpa Gaji ($unpaidDays hari)", ComponentCategory.DEDUCTION, unpaidDeduction, false, "$unpaidDays/$scheduledDays × upah tetap")
    if (profile.loanInstallment.signum() > 0) lines += PayrollLineItem("LOAN", "Cicilan Pinjaman Karyawan", ComponentCategory.DEDUCTION, roundIdr(profile.loanInstallment), false, "Potongan terjadwal sesuai persetujuan")
    if (profile.salaryAdvance.signum() > 0) lines += PayrollLineItem("ADVANCE", "Potongan Kasbon / Salary Advance", ComponentCategory.DEDUCTION, roundIdr(profile.salaryAdvance), false, "Pengembalian kasbon periode berjalan")

    // PPh 21
    val taxableGross = taxableCashEarnings.add(bpjs.taxableEmployerPremi).subtract(unpaidDeduction).max(BigDecimal.ZERO)
    val (pph21, pphLabel, pphNote) =
      if (!validTaxMonth) {
        Triple(
          BigDecimal.ZERO,
          "Masa pajak tidak valid",
          "PPh 21 tidak dihitung karena taxMonth di luar rentang 1–12.",
        )
      } else {
        calculatePph21(
          profile = profile,
          monthlyTaxableGross = taxableGross,
          employeeJhtJpMonthly = bpjs.jhtEmployee.add(bpjs.jpEmployee),
          taxMonth = period.taxMonth,
          ytdTaxWithheldBefore = ytdTaxWithheldBefore,
          ytdTaxableGrossBefore = ytdTaxableGrossBefore,
        )
      }
    if (pph21.signum() > 0) {
      when (profile.taxMethod) {
        TaxMethod.GROSS_UP -> {
          lines += PayrollLineItem("ALLOW_TAX", "Tunjangan Pajak PPh 21 (Gross-Up)", ComponentCategory.EARNING, pph21, true, "Tunjangan pajak agar gaji bersih tetap utuh sesuai PPh 21 Gross-Up")
          lines += PayrollLineItem("PPH21", "PPh 21 ($pphLabel)", ComponentCategory.DEDUCTION, pph21, false, pphNote)
        }
        TaxMethod.NET -> {
          lines += PayrollLineItem("ALLOW_TAX_NET", "PPh 21 Ditanggung Perusahaan (Metode NET)", ComponentCategory.EARNING, BigDecimal.ZERO, false, "$pphNote • Pajak ${formatRupiah(pph21)} ditanggung pemberi kerja tanpa memotong take-home pay", isEmployerContributionOnly = true)
        }
        TaxMethod.GROSS -> {
          lines += PayrollLineItem("PPH21", "PPh 21 ($pphLabel)", ComponentCategory.DEDUCTION, pph21, false, pphNote)
        }
      }
    }

    val grossEarnings =
      if (profile.taxMethod == TaxMethod.GROSS_UP) baseGrossEarnings.add(pph21)
      else baseGrossEarnings
    val totalDeductions = lines.filter { it.category == ComponentCategory.DEDUCTION }.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.amount) }
    val netSalary = grossEarnings.subtract(totalDeductions).max(BigDecimal.ZERO)

    // Variance check (> 20% swing flags review)
    if (previousNetSalary != null && previousNetSalary.signum() > 0) {
      val diffPct = netSalary.subtract(previousNetSalary).abs().multiply(ONE_HUNDRED).divide(previousNetSalary, 2, RoundingMode.HALF_UP)
      if (diffPct > BigDecimal("20")) {
        exceptions += PayrollExceptionItem(
          id = "exc-var-${profile.employeeId}",
          runId = runId,
          employeeId = profile.employeeId,
          employeeName = profile.employeeName,
          type = ExceptionType.HIGH_VARIANCE,
          severity = ExceptionSeverity.WARNING,
          message = "Variance gaji bersih ${diffPct.stripTrailingZeros().toPlainString()}% dibanding periode sebelumnya.",
        )
      }
    }

    val breakdown =
      PayrollCalculationBreakdown(
        employeeId = profile.employeeId,
        employeeName = profile.employeeName,
        employeeCode = profile.employeeCode,
        branchId = profile.branchId,
        departmentName = profile.departmentName,
        grossEarnings = grossEarnings,
        totalDeductions = totalDeductions,
        netSalary = netSalary,
        overtimePay = overtimePay,
        bpjsEmployeeTotal = bpjs.employeeTotal,
        bpjsEmployerTotal = bpjs.employerTotal,
        pph21Amount = pph21,
        pph21RuleLabel = pphLabel,
        pph21BreakdownNote = pphNote,
        reimbursementTotal = reimbTotal,
        lines = lines,
        previousNetSalary = previousNetSalary,
      )
    return breakdown to exceptions
  }

  /** Strict Payroll status transition guards. */
  private val allowedStatusTransitions: Map<PayrollStatus, Set<PayrollStatus>> =
    mapOf(
      PayrollStatus.DRAFT to setOf(PayrollStatus.CALCULATING),
      PayrollStatus.CALCULATING to setOf(PayrollStatus.VALIDATION_REQUIRED, PayrollStatus.PENDING_APPROVAL),
      PayrollStatus.VALIDATION_REQUIRED to setOf(PayrollStatus.CALCULATING, PayrollStatus.PENDING_APPROVAL),
      PayrollStatus.PENDING_APPROVAL to setOf(PayrollStatus.APPROVED, PayrollStatus.REJECTED),
      PayrollStatus.REJECTED to setOf(PayrollStatus.DRAFT, PayrollStatus.CALCULATING),
      PayrollStatus.APPROVED to setOf(PayrollStatus.LOCKED, PayrollStatus.PROCESSING_PAYMENT),
      PayrollStatus.LOCKED to setOf(PayrollStatus.PROCESSING_PAYMENT),
      PayrollStatus.PROCESSING_PAYMENT to setOf(PayrollStatus.PARTIALLY_PAID, PayrollStatus.PAID),
      PayrollStatus.PARTIALLY_PAID to setOf(PayrollStatus.PAID),
      PayrollStatus.PAID to emptySet(),
    )

  fun validateStatusTransition(current: PayrollStatus, next: PayrollStatus): String? =
    if (next in allowedStatusTransitions[current].orEmpty()) null
    else "Transisi status payroll tidak valid: ${current.label} → ${next.label}."

  /** Maker-checker approval validation preventing self-approval, double approval, and missing permission. */
  fun validateRunApproval(
    run: PayrollRunRecord,
    context: PayrollContext,
    approve: Boolean,
    rejectionReason: String,
    alreadyDecidedRunIds: Set<String> = emptySet(),
  ): String? {
    if (run.tenantId != context.tenantId) return "Akses ditolak: payroll run berada di tenant lain."
    if (!context.hasPermission(PayrollPermissions.APPROVE)) return "Akses ditolak: izin payroll.approve diperlukan."
    if (run.makerEmployeeId == context.actorEmployeeId) return "Self-approval dilarang (maker-checker): pembuat payroll tidak boleh menyetujui payroll yang sama."
    if (run.status != PayrollStatus.PENDING_APPROVAL || run.id in alreadyDecidedRunIds) return "Payroll tidak berada pada status Pending Approval atau sudah diproses sebelumnya."
    if (!approve && rejectionReason.trim().length < 5) return "Alasan penolakan minimal 5 karakter."
    return null
  }

  /** Private bucket validation for payslips & receipts. */
  fun isValidPrivateStoragePath(path: String): Boolean =
    path.isNotBlank() && !path.startsWith("http://") && !path.startsWith("https://") && !path.contains("/public/")

  /** Duplicate payroll period guard. */
  fun hasDuplicatePeriod(existing: List<PayrollPeriod>, candidate: PayrollPeriod): Boolean =
    existing.any {
      it.tenantId == candidate.tenantId &&
        it.branchId == candidate.branchId &&
        it.startDateIso == candidate.startDateIso &&
        it.endDateIso == candidate.endDateIso
    }

  val forbiddenUnmaskedPayrollKeys: Set<String> =
    setOf("raw_account_number", "raw_npwp", "raw_nik", "bank_secret", "service_role_key")
}
