package com.example.feature.tenant.billing.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * Deterministic decimal billing calculation engine (Phase 10D).
 * STRICTLY uses BigDecimal — ZERO floating-point arithmetic for monetary values.
 * Explicit rounding rule: HALF_UP at 2 decimal places (`HALF_UP_2DP`).
 */
object BillingCalculator {
  const val ROUNDING_RULE_LABEL = "HALF_UP_2DP"
  private const val MONEY_SCALE = 2
  private const val INTERMEDIATE_SCALE = 8
  private val HUNDRED = BigDecimal("100")

  fun money(raw: String): BigDecimal =
    BigDecimal(raw).setScale(MONEY_SCALE, RoundingMode.HALF_UP)

  fun formatIdr(amount: BigDecimal): String {
    val nf = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("id-ID"))
    nf.maximumFractionDigits = 0
    return nf.format(amount.setScale(0, RoundingMode.HALF_UP))
  }

  fun calculate(input: BillingCalculationInput): BillingCalculationResult {
    require(input.activeEmployees >= 0) { "Jumlah karyawan tidak boleh negatif." }
    require(input.activeBranches >= 0) { "Jumlah cabang tidak boleh negatif." }
    require(input.existingCredits >= BigDecimal.ZERO) { "Kredit tidak boleh negatif." }
    require(input.alreadyPaid >= BigDecimal.ZERO) { "Nominal dibayar tidak boleh negatif." }

    val plan = input.planVersion
    val months = BigDecimal(input.interval.monthsCount)
    val lineItems = mutableListOf<BillingLineItem>()

    val baseFull =
      when (input.interval) {
        BillingInterval.MONTHLY -> plan.monthlyBasePrice
        BillingInterval.ANNUAL -> plan.annualBasePrice
      }.setScale(MONEY_SCALE, RoundingMode.HALF_UP)

    val prorationFactor: BigDecimal? =
      if (input.prorationDaysRemaining != null && input.prorationTotalDays != null) {
        require(input.prorationTotalDays > 0) { "Total hari periode prorata harus > 0." }
        require(input.prorationDaysRemaining in 0..input.prorationTotalDays) {
          "Sisa hari prorata harus berada di antara 0 dan ${input.prorationTotalDays}."
        }
        BigDecimal(input.prorationDaysRemaining)
          .divide(BigDecimal(input.prorationTotalDays), INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
      } else {
        null
      }

    val baseAmount =
      if (prorationFactor != null) {
        baseFull.multiply(prorationFactor).setScale(MONEY_SCALE, RoundingMode.HALF_UP)
      } else {
        baseFull
      }

    val baseDesc =
      if (prorationFactor != null) {
        "${plan.planName} v${plan.versionNumber} (${input.interval.label}, prorata ${input.prorationDaysRemaining}/${input.prorationTotalDays} hr)"
      } else {
        "${plan.planName} v${plan.versionNumber} (${input.interval.label})"
      }
    lineItems.add(BillingLineItem(BillingLineItemType.PLAN_BASE, baseDesc, BigDecimal.ONE, baseAmount, baseAmount))

    // Add-ons
    input.addOns.forEach { addOn ->
      val fullPrice =
        when (input.interval) {
          BillingInterval.MONTHLY -> addOn.monthlyPrice
          BillingInterval.ANNUAL -> addOn.annualPrice
        }
      val amount =
        (if (prorationFactor != null) fullPrice.multiply(prorationFactor) else fullPrice)
          .setScale(MONEY_SCALE, RoundingMode.HALF_UP)
      lineItems.add(BillingLineItem(BillingLineItemType.ADDON, addOn.name, BigDecimal.ONE, amount, amount))
    }

    // Employee-count adjustment (only above included limit + addon extra employees)
    val totalEmpLimit = plan.employeeLimit + input.addOns.sumOf { it.extraEmployees }
    val extraEmployees = (input.activeEmployees - totalEmpLimit).coerceAtLeast(0)
    if (extraEmployees > 0 && plan.pricePerEmployeeMonthly > BigDecimal.ZERO) {
      val unitForInterval = plan.pricePerEmployeeMonthly.multiply(months)
      val rawOverage = unitForInterval.multiply(BigDecimal(extraEmployees))
      val overageAmount =
        (if (prorationFactor != null) rawOverage.multiply(prorationFactor) else rawOverage)
          .setScale(MONEY_SCALE, RoundingMode.HALF_UP)
      lineItems.add(
        BillingLineItem(
          BillingLineItemType.SEAT_OVERAGE,
          "Penyesuaian kapasitas ($extraEmployees karyawan di atas kuota $totalEmpLimit)",
          BigDecimal(extraEmployees),
          unitForInterval.setScale(MONEY_SCALE, RoundingMode.HALF_UP),
          overageAmount,
        )
      )
    }

    // Branch-count adjustment (only above included limit + addon extra branches)
    val totalBranchLimit = plan.branchLimit + input.addOns.sumOf { it.extraBranches }
    val extraBranches = (input.activeBranches - totalBranchLimit).coerceAtLeast(0)
    if (extraBranches > 0 && plan.pricePerBranchMonthly > BigDecimal.ZERO) {
      val unitForInterval = plan.pricePerBranchMonthly.multiply(months)
      val rawBranch = unitForInterval.multiply(BigDecimal(extraBranches))
      val branchAmount =
        (if (prorationFactor != null) rawBranch.multiply(prorationFactor) else rawBranch)
          .setScale(MONEY_SCALE, RoundingMode.HALF_UP)
      lineItems.add(
        BillingLineItem(
          BillingLineItemType.BRANCH_OVERAGE,
          "Penyesuaian cabang ($extraBranches cabang di atas kuota $totalBranchLimit)",
          BigDecimal(extraBranches),
          unitForInterval.setScale(MONEY_SCALE, RoundingMode.HALF_UP),
          branchAmount,
        )
      )
    }

    val grossAmount =
      lineItems.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.lineAmount) }
        .setScale(MONEY_SCALE, RoundingMode.HALF_UP)

    // Discounts (capped at grossAmount)
    val discountAmount =
      input.discount?.takeIf { it.isActive }?.let { rule ->
        val raw =
          when (rule.type) {
            DiscountType.PERCENT -> grossAmount.multiply(rule.value).divide(HUNDRED, MONEY_SCALE, RoundingMode.HALF_UP)
            DiscountType.FIXED -> rule.value.setScale(MONEY_SCALE, RoundingMode.HALF_UP)
          }
        raw.min(grossAmount).max(BigDecimal.ZERO)
      } ?: BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.HALF_UP)

    if (discountAmount > BigDecimal.ZERO) {
      lineItems.add(
        BillingLineItem(
          BillingLineItemType.DISCOUNT,
          "Diskon: ${input.discount?.label ?: "Promo"}",
          BigDecimal.ONE,
          discountAmount.negate(),
          discountAmount.negate(),
        )
      )
    }

    val netAfterDiscount = grossAmount.subtract(discountAmount).max(BigDecimal.ZERO)
    val taxMode = input.taxConfig?.taxMode ?: plan.taxMode
    val effectiveRate =
      if (input.taxExempt || input.taxConfig == null) {
        BigDecimal.ZERO
      } else {
        input.taxConfig.ratePercent
      }

    val taxableBase: BigDecimal
    val taxAmount: BigDecimal
    val totalBeforeCredits: BigDecimal

    if (effectiveRate.compareTo(BigDecimal.ZERO) == 0) {
      taxableBase = netAfterDiscount.setScale(MONEY_SCALE, RoundingMode.HALF_UP)
      taxAmount = BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.HALF_UP)
      totalBeforeCredits = taxableBase
    } else if (taxMode == TaxMode.EXCLUSIVE) {
      taxableBase = netAfterDiscount.setScale(MONEY_SCALE, RoundingMode.HALF_UP)
      taxAmount = taxableBase.multiply(effectiveRate).divide(HUNDRED, MONEY_SCALE, RoundingMode.HALF_UP)
      totalBeforeCredits = taxableBase.add(taxAmount).setScale(MONEY_SCALE, RoundingMode.HALF_UP)
    } else {
      // INCLUSIVE: netAfterDiscount already includes tax
      val divisor = BigDecimal.ONE.add(effectiveRate.divide(HUNDRED, INTERMEDIATE_SCALE, RoundingMode.HALF_UP))
      taxableBase = netAfterDiscount.divide(divisor, MONEY_SCALE, RoundingMode.HALF_UP)
      taxAmount = netAfterDiscount.subtract(taxableBase).setScale(MONEY_SCALE, RoundingMode.HALF_UP)
      totalBeforeCredits = netAfterDiscount.setScale(MONEY_SCALE, RoundingMode.HALF_UP)
    }

    val creditsApplied = input.existingCredits.min(totalBeforeCredits).setScale(MONEY_SCALE, RoundingMode.HALF_UP)
    if (creditsApplied > BigDecimal.ZERO) {
      lineItems.add(
        BillingLineItem(
          BillingLineItemType.PRORATION_CREDIT,
          "Kredit / Prorata Diterapkan",
          BigDecimal.ONE,
          creditsApplied.negate(),
          creditsApplied.negate(),
        )
      )
    }

    val amountDue = totalBeforeCredits.subtract(creditsApplied).max(BigDecimal.ZERO).setScale(MONEY_SCALE, RoundingMode.HALF_UP)
    val amountPaid = input.alreadyPaid.setScale(MONEY_SCALE, RoundingMode.HALF_UP)
    val outstandingBalance = amountDue.subtract(amountPaid).max(BigDecimal.ZERO).setScale(MONEY_SCALE, RoundingMode.HALF_UP)

    return BillingCalculationResult(
      currency = plan.currency,
      roundingRule = ROUNDING_RULE_LABEL,
      lineItems = lineItems,
      grossAmount = grossAmount,
      discountAmount = discountAmount,
      taxableBase = taxableBase,
      taxRatePercent = effectiveRate,
      taxMode = taxMode,
      taxAmount = taxAmount,
      creditsApplied = creditsApplied,
      amountDue = amountDue,
      amountPaid = amountPaid,
      outstandingBalance = outstandingBalance,
    )
  }

  /**
   * Computes remaining period proration credit when upgrading mid-cycle.
   */
  fun calculateProrationCredit(
    currentPricePaid: BigDecimal,
    daysRemaining: Int,
    totalPeriodDays: Int,
  ): BigDecimal {
    require(totalPeriodDays > 0) { "Total hari periode harus > 0." }
    require(daysRemaining in 0..totalPeriodDays) { "Sisa hari tidak valid." }
    val factor = BigDecimal(daysRemaining).divide(BigDecimal(totalPeriodDays), INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
    return currentPricePaid.multiply(factor).setScale(MONEY_SCALE, RoundingMode.HALF_UP)
  }
}
