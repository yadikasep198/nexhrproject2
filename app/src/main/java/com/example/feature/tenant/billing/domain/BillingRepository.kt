package com.example.feature.tenant.billing.domain

import com.example.feature.tenant.core.domain.TenantContext
import java.math.BigDecimal

interface BillingRepository {
  suspend fun loadBillingSnapshot(context: TenantContext): Result<TenantBillingSnapshot>

  suspend fun createOrUpdatePlanVersion(
    actorClass: SubscriptionActorClass,
    plan: ConfigurablePlanVersion,
  ): Result<ConfigurablePlanVersion>

  suspend fun quoteSubscription(
    context: TenantContext,
    planCode: String,
    interval: BillingInterval,
    idempotencyKey: String,
    addOnCodes: Set<String> = emptySet(),
    promoCode: String? = null,
    prorationDaysRemaining: Int? = null,
    prorationTotalDays: Int? = null,
    existingCredits: BigDecimal = BigDecimal.ZERO,
  ): Result<BillingQuotation>

  suspend fun createSubscriptionOrderIdempotent(
    context: TenantContext,
    quotationId: String,
    idempotencyKey: String,
    activateTrialIfEligible: Boolean = false,
  ): Result<SubscriptionRecord>

  suspend fun transitionSubscription(
    context: TenantContext,
    command: SubscriptionTransitionCommand,
  ): Result<SubscriptionRecord>

  suspend fun issueInvoiceIdempotent(
    context: TenantContext,
    idempotencyKey: String,
    periodLabel: String,
    calculation: BillingCalculationResult,
    dueDateLabel: String,
  ): Result<InvoiceRecord>

  suspend fun updateFinalizedInvoiceAttempt(
    context: TenantContext,
    invoiceId: String,
    newGrossAmount: BigDecimal,
  ): Result<InvoiceRecord>

  suspend fun issueCreditNote(
    context: TenantContext,
    actorClass: SubscriptionActorClass,
    invoiceId: String,
    amount: BigDecimal,
    reason: String,
  ): Result<CreditNote>

  suspend fun processPaymentWebhook(
    event: PaymentWebhookEvent,
    webhookSecret: String,
  ): Result<WebhookProcessingStatus>

  suspend fun scheduleOrRunRenewalJob(
    context: TenantContext,
    idempotencyKey: String,
    simulatePaymentFailure: Boolean = false,
  ): Result<RenewalJob>

  suspend fun changeSubscriptionPlan(
    context: TenantContext,
    targetPlanCode: String,
    mode: PlanChangeMode,
    daysRemainingInPeriod: Int = 15,
    totalDaysInPeriod: Int = 30,
    serverConfirmed: Boolean = false,
  ): Result<PlanChangeResult>

  suspend fun requestCancellationAtPeriodEnd(
    context: TenantContext,
    reason: String,
  ): Result<SubscriptionRecord>

  suspend fun updateBillingProfile(
    context: TenantContext,
    legalEntityName: String,
    billingEmail: String,
    billingAddress: String,
    npwpReference: String?,
  ): Result<BillingAccount>

  suspend fun checkEntitlement(
    context: TenantContext,
    request: EntitlementCheckRequest,
  ): Result<EntitlementCheckResult>
}
