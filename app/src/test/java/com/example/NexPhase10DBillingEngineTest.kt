package com.example

import com.example.core.model.NexRole
import com.example.feature.tenant.billing.data.PreviewBillingRepository
import com.example.feature.tenant.billing.domain.BillingCalculationInput
import com.example.feature.tenant.billing.domain.BillingCalculator
import com.example.feature.tenant.billing.domain.BillingInterval
import com.example.feature.tenant.billing.domain.ConfigurablePlanVersion
import com.example.feature.tenant.billing.domain.DiscountRule
import com.example.feature.tenant.billing.domain.DiscountType
import com.example.feature.tenant.billing.domain.EntitlementCheckRequest
import com.example.feature.tenant.billing.domain.InvoiceLifecycleStatus
import com.example.feature.tenant.billing.domain.PaymentInitiationRequest
import com.example.feature.tenant.billing.domain.PaymentWebhookEvent
import com.example.feature.tenant.billing.domain.PlanAddOn
import com.example.feature.tenant.billing.domain.PlanChangeMode
import com.example.feature.tenant.billing.domain.RenewalJobStatus
import com.example.feature.tenant.billing.domain.SubscriptionActorClass
import com.example.feature.tenant.billing.domain.SubscriptionLifecycleState
import com.example.feature.tenant.billing.domain.SubscriptionStateMachine
import com.example.feature.tenant.billing.domain.SubscriptionTransitionCommand
import com.example.feature.tenant.billing.domain.TaxConfigVersion
import com.example.feature.tenant.billing.domain.TaxMode
import com.example.feature.tenant.billing.domain.UnconfiguredPaymentProvider
import com.example.feature.tenant.billing.domain.WebhookProcessingStatus
import com.example.feature.tenant.billing.domain.WebhookSignatureVerifier
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleState
import java.io.File
import java.math.BigDecimal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase10DBillingEngineTest {

  private fun ownerContext(tenantId: String = PreviewBillingRepository.DEFAULT_PRIMARY_TENANT_ID) =
    TenantContext(
      tenantId = tenantId,
      tenantSlug = "nexhr-nusantara",
      companyId = "comp-nex-001",
      companyName = "PT NexHR Nusantara",
      actorUserId = "usr-owner-01",
      actorName = "Rendra Kusuma",
      actorEmail = "rendra.owner@nexhr-demo.local",
      activeRole = NexRole.TENANT_OWNER,
      persona = TenantPersona.TENANT_OWNER,
      permissions = TenantPermissions.defaultTenantOwnerPermissions,
    )

  private fun adminContext() =
    TenantContext(
      tenantId = PreviewBillingRepository.DEFAULT_PRIMARY_TENANT_ID,
      tenantSlug = "nexhr-nusantara",
      companyId = "comp-nex-001",
      companyName = "PT NexHR Nusantara",
      actorUserId = "usr-admin-01",
      actorName = "Nadia Larasati",
      actorEmail = "nadia.admin@nexhr-demo.local",
      activeRole = NexRole.TENANT_ADMIN,
      persona = TenantPersona.TENANT_ADMIN,
      permissions = TenantPermissions.defaultTenantAdminPermissions,
    )

  private fun samplePlan(taxMode: TaxMode = TaxMode.EXCLUSIVE) =
    ConfigurablePlanVersion(
      id = "pv-test-1",
      planCode = "growth",
      versionNumber = 1,
      planName = "Growth",
      description = "Test plan",
      currency = "IDR",
      monthlyBasePrice = BillingCalculator.money("1000000"),
      annualBasePrice = BillingCalculator.money("10000000"),
      pricePerEmployeeMonthly = BillingCalculator.money("20000"),
      pricePerBranchMonthly = BillingCalculator.money("200000"),
      employeeLimit = 50,
      branchLimit = 2,
      storageQuotaGb = 50,
      includedModules = setOf("core_hr", "attendance", "leave"),
      trialDays = 14,
      isAvailable = true,
      taxMode = taxMode,
      effectiveFrom = "2026-01-01",
    )

  @Test
  fun plan_creation_is_platform_admin_only_and_preserves_historical_snapshots() = runBlocking {
    val repo = PreviewBillingRepository()
    val owner = ownerContext()
    val before = repo.loadBillingSnapshot(owner).getOrThrow().subscription
    assertEquals(BigDecimal("45000000.00"), before.snapshotBasePrice)
    assertEquals(1, before.snapshotPlanVersion)

    // Tenant Owner cannot modify platform plan catalog
    val denied =
      repo.createOrUpdatePlanVersion(
        SubscriptionActorClass.TENANT_OWNER,
        samplePlan().copy(planCode = "professional", annualBasePrice = BillingCalculator.money("999")),
      )
    assertTrue(denied.isFailure)

    // Web Super Admin creates v2 with new price
    val v2 =
      repo.createOrUpdatePlanVersion(
        SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB,
        samplePlan().copy(planCode = "professional", annualBasePrice = BillingCalculator.money("60000000")),
      ).getOrThrow()
    assertEquals(2, v2.versionNumber)

    // Existing historical subscription preserves v1 terms!
    val after = repo.loadBillingSnapshot(owner).getOrThrow().subscription
    assertEquals(1, after.snapshotPlanVersion)
    assertEquals(BigDecimal("45000000.00"), after.snapshotBasePrice)
  }

  @Test
  fun deterministic_decimal_calculations_exclusive_tax_addons_overage_discount_and_credits() {
    val tax = TaxConfigVersion("PPN11", 1, "PPN 11%", BigDecimal("11.0000"), TaxMode.EXCLUSIVE, "Ref", "2026-01-01")
    val addOn = PlanAddOn("ai", "AI", "AI Addon", "IDR", BillingCalculator.money("500000"), BillingCalculator.money("5000000"))
    val discount = DiscountRule("DISC10", "10%", DiscountType.PERCENT, BigDecimal("10"))

    // Base 1,000,000 + AddOn 500,000 + 5 extra emp * 20,000 (100,000) + 1 extra branch * 200,000 (200,000) = 1,800,000 gross
    // Discount 10% = 180,000 -> DPP = 1,620,000
    // Tax 11% = 178,200 -> Total before credit = 1,798,200
    // Credit 200,000 -> Amount due = 1,598,200; Paid 598,200 -> Outstanding = 1,000,000
    val res =
      BillingCalculator.calculate(
        BillingCalculationInput(
          planVersion = samplePlan(TaxMode.EXCLUSIVE),
          interval = BillingInterval.MONTHLY,
          activeEmployees = 55,
          activeBranches = 3,
          addOns = listOf(addOn),
          discount = discount,
          taxConfig = tax,
          existingCredits = BillingCalculator.money("200000"),
          alreadyPaid = BillingCalculator.money("598200"),
        )
      )
    assertEquals(BillingCalculator.money("1800000"), res.grossAmount)
    assertEquals(BillingCalculator.money("180000"), res.discountAmount)
    assertEquals(BillingCalculator.money("1620000"), res.taxableBase)
    assertEquals(BillingCalculator.money("178200"), res.taxAmount)
    assertEquals(BillingCalculator.money("200000"), res.creditsApplied)
    assertEquals(BillingCalculator.money("1598200"), res.amountDue)
    assertEquals(BillingCalculator.money("1000000"), res.outstandingBalance)
    assertEquals("HALF_UP_2DP", res.roundingRule)
  }

  @Test
  fun inclusive_tax_and_proration_calculations_are_exact_without_floating_point_drift() {
    val tax = TaxConfigVersion("PPN11", 1, "PPN 11%", BigDecimal("11.0000"), TaxMode.INCLUSIVE, "Ref", "2026-01-01")
    val res =
      BillingCalculator.calculate(
        BillingCalculationInput(
          planVersion = samplePlan(TaxMode.INCLUSIVE),
          interval = BillingInterval.MONTHLY,
          activeEmployees = 10,
          activeBranches = 1,
          taxConfig = tax,
          prorationDaysRemaining = 15,
          prorationTotalDays = 30,
        )
      )
    // Prorated 500,000 inclusive of 11% PPN -> DPP = 450,450.45, Tax = 49,549.55, Due = 500,000.00
    assertEquals(BillingCalculator.money("500000.00"), res.grossAmount)
    assertEquals(BillingCalculator.money("450450.45"), res.taxableBase)
    assertEquals(BillingCalculator.money("49549.55"), res.taxAmount)
    assertEquals(BillingCalculator.money("500000.00"), res.amountDue)
  }

  @Test
  fun duplicate_subscription_purchase_prevented_and_paid_cannot_activate_from_client() = runBlocking {
    val repo = PreviewBillingRepository()
    val owner = ownerContext()
    val quote = repo.quoteSubscription(owner, "enterprise", BillingInterval.MONTHLY, "qt-key-ent-01", promoCode = "NEXLAUNCH10").getOrThrow()

    val sub1 = repo.createSubscriptionOrderIdempotent(owner, quote.id, "ord-key-ent-01", activateTrialIfEligible = false).getOrThrow()
    val sub2 = repo.createSubscriptionOrderIdempotent(owner, quote.id, "ord-key-ent-01", activateTrialIfEligible = false).getOrThrow()
    assertEquals(sub1.id, sub2.id)
    assertEquals(SubscriptionLifecycleState.PENDING, sub1.state)

    // Client claim cannot activate paid subscription
    val spoof =
      repo.transitionSubscription(
        owner,
        SubscriptionTransitionCommand(
          subscriptionId = sub1.id,
          targetState = SubscriptionLifecycleState.ACTIVE,
          expectedRevision = sub1.revisionNumber,
          actorClass = SubscriptionActorClass.TENANT_OWNER,
          actorUserId = owner.actorUserId,
          reason = "Saya sudah bayar katanya",
          serverPaymentConfirmed = false,
        ),
      )
    assertTrue(spoof.isFailure)

    // Server payment confirmation activates subscription
    val activated =
      repo.transitionSubscription(
        owner,
        SubscriptionTransitionCommand(
          subscriptionId = sub1.id,
          targetState = SubscriptionLifecycleState.ACTIVE,
          expectedRevision = sub1.revisionNumber,
          actorClass = SubscriptionActorClass.SYSTEM_BILLING_SERVER,
          actorUserId = "sys-webhook",
          reason = "Webhook payment settlement terverifikasi",
          serverPaymentConfirmed = true,
        ),
      ).getOrThrow()
    assertEquals(SubscriptionLifecycleState.ACTIVE, activated.state)
  }

  @Test
  fun billing_failure_never_maps_to_immediate_tenant_closure() {
    assertEquals(TenantLifecycleState.PAYMENT_RESTRICTED, SubscriptionStateMachine.recommendedTenantLifecycleState(SubscriptionLifecycleState.PAST_DUE))
    assertEquals(TenantLifecycleState.PAYMENT_RESTRICTED, SubscriptionStateMachine.recommendedTenantLifecycleState(SubscriptionLifecycleState.PAYMENT_RETRY))
    assertEquals(TenantLifecycleState.PAYMENT_RESTRICTED, SubscriptionStateMachine.recommendedTenantLifecycleState(SubscriptionLifecycleState.GRACE_PERIOD))
    assertEquals(TenantLifecycleState.SUSPENDED, SubscriptionStateMachine.recommendedTenantLifecycleState(SubscriptionLifecycleState.SUSPENDED))
    assertNotEquals(TenantLifecycleState.CLOSED, SubscriptionStateMachine.recommendedTenantLifecycleState(SubscriptionLifecycleState.SUSPENDED))
  }

  @Test
  fun invoices_are_idempotent_immutable_and_adjusted_via_credit_notes_only() = runBlocking {
    val repo = PreviewBillingRepository()
    val owner = ownerContext()
    val calc = repo.loadBillingSnapshot(owner).getOrThrow().latestCalculation

    val inv1 = repo.issueInvoiceIdempotent(owner, "inv-idem-2027-02", "Feb 2027", calc, "2027-02-15").getOrThrow()
    val inv2 = repo.issueInvoiceIdempotent(owner, "inv-idem-2027-02", "Feb 2027", calc, "2027-02-15").getOrThrow()
    assertEquals(inv1.id, inv2.id)
    assertEquals(inv1.invoiceNumber, inv2.invoiceNumber)
    assertTrue(inv1.isFinalizedImmutable)

    // Mutating finalized invoice rejected
    assertTrue(repo.updateFinalizedInvoiceAttempt(owner, inv1.id, BillingCalculator.money("100")).isFailure)

    // Owner cannot issue credit note; server/web admin can
    assertTrue(repo.issueCreditNote(owner, SubscriptionActorClass.TENANT_OWNER, inv1.id, BillingCalculator.money("100000"), "Koreksi mandiri").isFailure)
    val cn = repo.issueCreditNote(owner, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB, inv1.id, BillingCalculator.money("500000"), "Penyesuaian SLA downtime").getOrThrow()
    assertTrue(cn.creditNoteNumber.startsWith("CN/NEX/"))
  }

  @Test
  fun webhook_signature_verification_replay_guard_reconciliation_and_unconfigured_provider() = runBlocking {
    val provider = UnconfiguredPaymentProvider()
    assertFalse(provider.isConfigured)
    assertTrue(provider.initiatePayment(PaymentInitiationRequest("t1", "i1", "k1", BillingCalculator.money("1000"), "IDR")).isFailure)

    val repo = PreviewBillingRepository()
    val owner = ownerContext()
    val openInv = repo.loadBillingSnapshot(owner).getOrThrow().invoices.first { it.status == InvoiceLifecycleStatus.ISSUED }
    val secret = "sandbox_webhook_secret_123"
    val raw = """{"event":"payment.paid","invoice":"${openInv.id}","amount":"${openInv.calculation.outstandingBalance}"}"""
    val validSig = WebhookSignatureVerifier.computeHmacSha256Hex(raw, secret)

    // Bad signature rejected
    val bad =
      repo.processPaymentWebhook(
        PaymentWebhookEvent("sandbox_gw", "evt-bad-01", owner.tenantId, openInv.id, openInv.calculation.outstandingBalance, "payment.paid", raw, "deadbeef"),
        secret,
      )
    assertTrue(bad.isFailure)

    // Valid webhook processed
    val ok =
      repo.processPaymentWebhook(
        PaymentWebhookEvent("sandbox_gw", "evt-ok-01", owner.tenantId, openInv.id, openInv.calculation.outstandingBalance, "payment.paid", raw, validSig),
        secret,
      ).getOrThrow()
    assertEquals(WebhookProcessingStatus.PROCESSED, ok)

    // Duplicate event safely ignored
    val dup =
      repo.processPaymentWebhook(
        PaymentWebhookEvent("sandbox_gw", "evt-ok-01", owner.tenantId, openInv.id, openInv.calculation.outstandingBalance, "payment.paid", raw, validSig),
        secret,
      ).getOrThrow()
    assertEquals(WebhookProcessingStatus.DUPLICATE_IGNORED, dup)

    val refreshedInv = repo.loadBillingSnapshot(owner).getOrThrow().invoices.first { it.id == openInv.id }
    assertEquals(InvoiceLifecycleStatus.PAID, refreshedInv.status)
    assertEquals(BillingCalculator.money("0"), refreshedInv.calculation.outstandingBalance)
  }

  @Test
  fun renewal_retries_exhaust_into_grace_period_and_cancel_stops_renewal() = runBlocking {
    val repo = PreviewBillingRepository()
    val owner = ownerContext()

    val r1 = repo.scheduleOrRunRenewalJob(owner, "rnw-2027-01", simulatePaymentFailure = true).getOrThrow()
    assertEquals(RenewalJobStatus.RETRY_PENDING, r1.status)
    assertEquals(SubscriptionLifecycleState.PAYMENT_RETRY, repo.loadBillingSnapshot(owner).getOrThrow().subscription.state)

    val r2 = repo.scheduleOrRunRenewalJob(owner, "rnw-2027-01", simulatePaymentFailure = true).getOrThrow()
    assertEquals(RenewalJobStatus.RETRY_PENDING, r2.status)

    val r3 = repo.scheduleOrRunRenewalJob(owner, "rnw-2027-01", simulatePaymentFailure = true).getOrThrow()
    assertEquals(RenewalJobStatus.EXHAUSTED_GRACE, r3.status)
    assertEquals(SubscriptionLifecycleState.GRACE_PERIOD, repo.loadBillingSnapshot(owner).getOrThrow().subscription.state)

    // Fresh repo: cancellation stops renewal
    val repo2 = PreviewBillingRepository()
    val cancelled = repo2.requestCancellationAtPeriodEnd(owner, "Berhenti perpanjangan tahun depan").getOrThrow()
    assertTrue(cancelled.cancelAtPeriodEnd)
    val stoppedJob = repo2.scheduleOrRunRenewalJob(owner, "rnw-cancel-01", simulatePaymentFailure = false).getOrThrow()
    assertEquals(RenewalJobStatus.CANCELED, stoppedJob.status)
  }

  @Test
  fun upgrade_downgrade_preserves_employee_data_and_warns_when_usage_exceeds_limit() = runBlocking {
    val repo = PreviewBillingRepository()
    val owner = ownerContext()

    // Immediate upgrade without server confirmation blocked
    assertTrue(repo.changeSubscriptionPlan(owner, "enterprise", PlanChangeMode.IMMEDIATE_UPGRADE, serverConfirmed = false).isFailure)

    // Downgrade to starter (limit 50) while tenant has 158 employees -> warns, deletes 0 data
    val downgrade = repo.changeSubscriptionPlan(owner, "starter", PlanChangeMode.END_OF_PERIOD_DOWNGRADE).getOrThrow()
    assertEquals(0, downgrade.dataDeletedCount)
    assertTrue(downgrade.usageWarnings.isNotEmpty())
    assertEquals("starter", downgrade.subscription.pendingPlanCode)

    // Scheduled upgrade with server-confirmed immediate path works with proration credit
    val upgrade = repo.changeSubscriptionPlan(owner, "enterprise", PlanChangeMode.IMMEDIATE_UPGRADE, daysRemainingInPeriod = 15, totalDaysInPeriod = 30, serverConfirmed = true).getOrThrow()
    assertEquals("enterprise", upgrade.subscription.planCode)
    assertTrue(upgrade.quotation.calculation.creditsApplied > BigDecimal.ZERO)
  }

  @Test
  fun centralized_entitlements_tenant_isolation_and_rbac_enforced() = runBlocking {
    val repo = PreviewBillingRepository()
    val owner = ownerContext()
    val admin = adminContext()

    // Admin blocked from billing snapshot & billing profile edits
    assertTrue(repo.loadBillingSnapshot(admin).isFailure)
    assertTrue(repo.updateBillingProfile(admin, "PT Baru", "a@b.co", "Alamat Valid 1", null).isFailure)

    // Entitlement checks (Professional has payroll, NOT ai_copilot; limit 200 emp, 10 br, 100 GB)
    assertTrue(repo.checkEntitlement(owner, EntitlementCheckRequest(owner.tenantId, "payroll", 158, 3, 24)).getOrThrow().allowed)
    assertFalse(repo.checkEntitlement(owner, EntitlementCheckRequest(owner.tenantId, "ai_copilot", 158, 3, 24)).getOrThrow().allowed)
    assertFalse(repo.checkEntitlement(owner, EntitlementCheckRequest(owner.tenantId, "payroll", 250, 3, 24)).getOrThrow().allowed)

    // Admin without tenant.subscription.manage cannot cancel or transition subscription
    val activeSub = repo.loadBillingSnapshot(owner).getOrThrow().subscription
    assertTrue(
      repo.transitionSubscription(
        admin,
        SubscriptionTransitionCommand(
          subscriptionId = activeSub.id,
          targetState = SubscriptionLifecycleState.CANCEL_AT_PERIOD_END,
          expectedRevision = activeSub.revisionNumber,
          actorClass = SubscriptionActorClass.TENANT_OWNER,
          actorUserId = admin.actorUserId,
          reason = "Admin mencoba batalkan langganan",
        ),
      ).isFailure
    )

    // Cross-tenant isolation
    assertTrue(repo.checkEntitlement(owner, EntitlementCheckRequest(PreviewBillingRepository.FOREIGN_TENANT_ID, "core_hr")).isFailure)
    val snap = repo.loadBillingSnapshot(owner).getOrThrow()
    assertTrue(snap.invoices.none { it.tenantId == PreviewBillingRepository.FOREIGN_TENANT_ID })
  }

  @Test
  fun migration_sql_defines_all_11_states_tables_immutability_rls_and_rpcs() {
    val sqlFile = File("supabase/migrations/20261228_phase10d_subscription_billing.sql")
    assertTrue("Migration not found: ${sqlFile.absolutePath}", sqlFile.exists())
    val sql = sqlFile.readText()

    SubscriptionLifecycleState.entries.forEach { st ->
      assertTrue("Missing subscription state ${st.name}", sql.contains("'${st.name}'"))
    }
    listOf(
      "subscription_plan_versions",
      "subscription_addons",
      "billing_tax_configs",
      "billing_accounts",
      "billing_discounts",
      "billing_quotations",
      "invoice_line_items",
      "credit_notes",
      "payment_events",
      "billing_renewal_jobs",
      "billing_audit_events",
      "billing_notifications",
    ).forEach { tbl ->
      assertTrue("Missing table $tbl", sql.contains("CREATE TABLE IF NOT EXISTS public.$tbl"))
    }
    assertTrue(sql.contains("trg_protect_finalized_invoices"))
    assertTrue(sql.contains("trg_protect_finalized_line_items"))
    assertTrue(sql.contains("BEFORE INSERT OR UPDATE OR DELETE ON public.invoice_line_items"))
    assertTrue(sql.contains("UPDATE public.subscriptions SET status = 'TRIALING' WHERE status = 'TRIAL'"))
    assertTrue(sql.contains("tenant.subscription.manage"))
    assertTrue(sql.contains("ENABLE ROW LEVEL SECURITY"))
    assertTrue(sql.contains("rpc_finalize_invoice_number"))
    assertTrue(sql.contains("rpc_check_tenant_entitlement"))
    assertTrue(sql.contains("rpc_transition_subscription_lifecycle"))
    assertTrue(sql.contains("rpc_process_payment_webhook"))
    assertTrue(sql.contains("TO service_role"))
  }
}
