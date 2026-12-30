package com.example.feature.tenant.billing.data

import com.example.feature.tenant.billing.domain.BillingAccount
import com.example.feature.tenant.billing.domain.BillingAuditEvent
import com.example.feature.tenant.billing.domain.BillingCalculationInput
import com.example.feature.tenant.billing.domain.BillingCalculationResult
import com.example.feature.tenant.billing.domain.BillingCalculator
import com.example.feature.tenant.billing.domain.BillingInterval
import com.example.feature.tenant.billing.domain.BillingNotificationEvent
import com.example.feature.tenant.billing.domain.BillingNotificationType
import com.example.feature.tenant.billing.domain.BillingQuotation
import com.example.feature.tenant.billing.domain.BillingRepository
import com.example.feature.tenant.billing.domain.ConfigurablePlanVersion
import com.example.feature.tenant.billing.domain.CreditNote
import com.example.feature.tenant.billing.domain.DiscountRule
import com.example.feature.tenant.billing.domain.DiscountType
import com.example.feature.tenant.billing.domain.EntitlementCheckRequest
import com.example.feature.tenant.billing.domain.EntitlementCheckResult
import com.example.feature.tenant.billing.domain.InvoiceLifecycleStatus
import com.example.feature.tenant.billing.domain.InvoiceRecord
import com.example.feature.tenant.billing.domain.PaymentTransaction
import com.example.feature.tenant.billing.domain.PaymentTxStatus
import com.example.feature.tenant.billing.domain.PaymentWebhookEvent
import com.example.feature.tenant.billing.domain.PlanAddOn
import com.example.feature.tenant.billing.domain.PlanChangeMode
import com.example.feature.tenant.billing.domain.PlanChangeResult
import com.example.feature.tenant.billing.domain.ReconciliationStatus
import com.example.feature.tenant.billing.domain.RenewalJob
import com.example.feature.tenant.billing.domain.RenewalJobStatus
import com.example.feature.tenant.billing.domain.SubscriptionActorClass
import com.example.feature.tenant.billing.domain.SubscriptionLifecycleState
import com.example.feature.tenant.billing.domain.SubscriptionRecord
import com.example.feature.tenant.billing.domain.SubscriptionStateMachine
import com.example.feature.tenant.billing.domain.SubscriptionTransitionCommand
import com.example.feature.tenant.billing.domain.TaxConfigVersion
import com.example.feature.tenant.billing.domain.TaxMode
import com.example.feature.tenant.billing.domain.TenantBillingSnapshot
import com.example.feature.tenant.billing.domain.WebhookProcessingStatus
import com.example.feature.tenant.billing.domain.WebhookSignatureVerifier
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicInteger

/**
 * Thread-safe, tenant-isolated in-memory Billing Engine repository (Phase 10D).
 * Uses deterministic BigDecimal calculations, versioned plans/taxes, immutable finalized invoices,
 * HMAC-SHA256 webhook verification with replay guard, renewal retry jobs, and centralized
 * entitlement checks matching `20261228_phase10d_subscription_billing.sql`.
 */
class PreviewBillingRepository(
  private val primaryTenantId: String = DEFAULT_PRIMARY_TENANT_ID,
) : BillingRepository {

  private val mutex = Mutex()
  private val idSeq = AtomicInteger(500)
  private val invoiceSeq = AtomicInteger(1)

  private val planVersions = mutableListOf<ConfigurablePlanVersion>()
  private val addOns = mutableListOf<PlanAddOn>()
  private val discounts = mutableMapOf<String, DiscountRule>()
  private var activeTaxConfig =
    TaxConfigVersion(
      code = "PPN_ID_SYNTHETIC",
      versionNumber = 1,
      label = "PPN 11% (Referensi Konfigurasi)",
      ratePercent = BigDecimal("11.0000"),
      taxMode = TaxMode.EXCLUSIVE,
      regulationReference = "Konfigurasi tenant/server — verifikasi tarif berlaku sebelum produksi",
      effectiveFrom = "2026-01-01",
    )

  private val billingAccounts = mutableMapOf<String, BillingAccount>()
  private val subscriptionsByTenant = mutableMapOf<String, SubscriptionRecord>()
  private val subscriptionsByIdempotency = mutableMapOf<String, SubscriptionRecord>()
  private val quotationsById = mutableMapOf<String, BillingQuotation>()
  private val quotationsByKey = mutableMapOf<String, BillingQuotation>()
  private val invoicesByTenant = mutableMapOf<String, MutableList<InvoiceRecord>>()
  private val invoicesByKey = mutableMapOf<String, InvoiceRecord>()
  private val creditNotesByTenant = mutableMapOf<String, MutableList<CreditNote>>()
  private val paymentsByTenant = mutableMapOf<String, MutableList<PaymentTransaction>>()
  private val processedWebhookEvents = mutableSetOf<String>()
  private val renewalJobsByTenant = mutableMapOf<String, MutableList<RenewalJob>>()
  private val renewalJobsByKey = mutableMapOf<String, RenewalJob>()
  private val notificationsByTenant = mutableMapOf<String, MutableList<BillingNotificationEvent>>()
  private val notificationKeys = mutableSetOf<String>()
  private val auditByTenant = mutableMapOf<String, MutableList<BillingAuditEvent>>()
  private val usageByTenant = mutableMapOf<String, Triple<Int, Int, Int>>() // employees, branches, storageGb

  init {
    seedCatalog()
    seedPrimaryTenant()
    seedForeignTenant()
  }

  private fun seedCatalog() {
    planVersions.addAll(
      listOf(
        ConfigurablePlanVersion(
          id = "pv-starter-1",
          planCode = "starter",
          versionNumber = 1,
          planName = "Starter",
          description = "Esensial HRIS untuk tim berkembang.",
          currency = "IDR",
          monthlyBasePrice = BillingCalculator.money("1500000"),
          annualBasePrice = BillingCalculator.money("15000000"),
          pricePerEmployeeMonthly = BillingCalculator.money("25000"),
          pricePerBranchMonthly = BillingCalculator.money("250000"),
          employeeLimit = 50,
          branchLimit = 2,
          storageQuotaGb = 20,
          includedModules = setOf("core_hr", "attendance", "leave"),
          trialDays = 14,
          isAvailable = true,
          taxMode = TaxMode.EXCLUSIVE,
          effectiveFrom = "2026-01-01",
        ),
        ConfigurablePlanVersion(
          id = "pv-pro-1",
          planCode = "professional",
          versionNumber = 1,
          planName = "Professional",
          description = "HRIS terintegrasi dengan Payroll, OKR, dan persetujuan lanjutan.",
          currency = "IDR",
          monthlyBasePrice = BillingCalculator.money("4500000"),
          annualBasePrice = BillingCalculator.money("45000000"),
          pricePerEmployeeMonthly = BillingCalculator.money("20000"),
          pricePerBranchMonthly = BillingCalculator.money("200000"),
          employeeLimit = 200,
          branchLimit = 10,
          storageQuotaGb = 100,
          includedModules = setOf("core_hr", "attendance", "leave", "performance", "payroll"),
          trialDays = 14,
          isAvailable = true,
          taxMode = TaxMode.EXCLUSIVE,
          effectiveFrom = "2026-01-01",
        ),
        ConfigurablePlanVersion(
          id = "pv-ent-1",
          planCode = "enterprise",
          versionNumber = 1,
          planName = "Enterprise",
          description = "Kapasitas penuh dengan Analitik Prediktif & AI Copilot.",
          currency = "IDR",
          monthlyBasePrice = BillingCalculator.money("12000000"),
          annualBasePrice = BillingCalculator.money("120000000"),
          pricePerEmployeeMonthly = BillingCalculator.money("15000"),
          pricePerBranchMonthly = BillingCalculator.money("150000"),
          employeeLimit = 1000,
          branchLimit = 50,
          storageQuotaGb = 1000,
          includedModules = setOf("core_hr", "attendance", "leave", "performance", "payroll", "analytics", "ai_copilot"),
          trialDays = 0,
          isAvailable = true,
          taxMode = TaxMode.EXCLUSIVE,
          effectiveFrom = "2026-01-01",
        ),
      )
    )

    addOns.addAll(
      listOf(
        PlanAddOn(
          code = "addon_ai_copilot",
          name = "Add-on AI Copilot",
          description = "Akses asisten HR kontekstual tanpa naik ke Enterprise.",
          currency = "IDR",
          monthlyPrice = BillingCalculator.money("750000"),
          annualPrice = BillingCalculator.money("7500000"),
          grantsModuleCode = "ai_copilot",
        ),
        PlanAddOn(
          code = "addon_extra_seats_50",
          name = "Tambahan 50 Kuota Karyawan",
          description = "Menambah kapasitas karyawan aktif tanpa mengubah paket dasar.",
          currency = "IDR",
          monthlyPrice = BillingCalculator.money("600000"),
          annualPrice = BillingCalculator.money("6000000"),
          extraEmployees = 50,
        ),
      )
    )

    discounts["NEXLAUNCH10"] = DiscountRule("NEXLAUNCH10", "Promo Peluncuran 10%", DiscountType.PERCENT, BigDecimal("10"))
    discounts["HEMAT500K"] = DiscountRule("HEMAT500K", "Potongan Tetap Rp500.000", DiscountType.FIXED, BillingCalculator.money("500000"))
  }

  private fun seedPrimaryTenant() {
    val proPlan = planVersions.first { it.planCode == "professional" }
    billingAccounts[primaryTenantId] =
      BillingAccount(
        tenantId = primaryTenantId,
        legalEntityName = "PT NexHR Nusantara Teknologi",
        billingEmail = "finance@nexhr-demo.local",
        billingAddress = "Jl. Jend. Sudirman Kav. 52-53, Jakarta Selatan",
        npwpReference = "01.234.567.8-012.000",
        taxExempt = false,
        preferredCurrency = "IDR",
        updatedAtLabel = "2026-12-20 10:00 WIB",
      )
    subscriptionsByTenant[primaryTenantId] =
      SubscriptionRecord(
        id = "sub-nex-001",
        tenantId = primaryTenantId,
        planVersionId = proPlan.id,
        planCode = proPlan.planCode,
        snapshotPlanName = proPlan.planName,
        snapshotPlanVersion = proPlan.versionNumber,
        snapshotBasePrice = proPlan.annualBasePrice,
        snapshotCurrency = proPlan.currency,
        snapshotEmployeeLimit = proPlan.employeeLimit,
        snapshotBranchLimit = proPlan.branchLimit,
        snapshotStorageQuotaGb = proPlan.storageQuotaGb,
        snapshotModules = proPlan.includedModules,
        interval = BillingInterval.ANNUAL,
        state = SubscriptionLifecycleState.ACTIVE,
        revisionNumber = 2,
        periodStartLabel = "2026-01-01",
        periodEndLabel = "2026-12-31",
        nextRenewalLabel = "2027-01-01",
      )
    usageByTenant[primaryTenantId] = Triple(158, 3, 24)

    val paidCalc =
      BillingCalculator.calculate(
        BillingCalculationInput(
          planVersion = proPlan,
          interval = BillingInterval.ANNUAL,
          activeEmployees = 158,
          activeBranches = 3,
          taxConfig = activeTaxConfig,
          alreadyPaid = BillingCalculator.money("49950000"),
        )
      )
    val openCalc =
      BillingCalculator.calculate(
        BillingCalculationInput(
          planVersion = proPlan,
          interval = BillingInterval.ANNUAL,
          activeEmployees = 158,
          activeBranches = 3,
          taxConfig = activeTaxConfig,
        )
      )
    invoicesByTenant[primaryTenantId] =
      mutableListOf(
        InvoiceRecord(
          id = "inv-seed-2027-01",
          tenantId = primaryTenantId,
          subscriptionId = "sub-nex-001",
          invoiceNumber = "INV/NEX/2026/12/00002",
          periodLabel = "Januari–Desember 2027 (Draft Preview)",
          issuedDate = "2026-12-20",
          dueDate = "2027-01-05",
          customerSnapshotName = "PT NexHR Nusantara Teknologi",
          customerSnapshotAddress = "Jl. Jend. Sudirman Kav. 52-53, Jakarta Selatan",
          customerNpwpRef = "01.234.567.8-012.000",
          taxInvoiceReference = null,
          calculation = openCalc,
          status = InvoiceLifecycleStatus.ISSUED,
          isFinalizedImmutable = true,
        ),
        InvoiceRecord(
          id = "inv-seed-2026-01",
          tenantId = primaryTenantId,
          subscriptionId = "sub-nex-001",
          invoiceNumber = "INV/NEX/2026/01/00001",
          periodLabel = "Januari–Desember 2026",
          issuedDate = "2026-01-01",
          dueDate = "2026-01-15",
          customerSnapshotName = "PT NexHR Nusantara Teknologi",
          customerSnapshotAddress = "Jl. Jend. Sudirman Kav. 52-53, Jakarta Selatan",
          customerNpwpRef = "01.234.567.8-012.000",
          taxInvoiceReference = null,
          calculation = paidCalc,
          status = InvoiceLifecycleStatus.PAID,
          isFinalizedImmutable = true,
        ),
      )
    paymentsByTenant[primaryTenantId] =
      mutableListOf(
        PaymentTransaction(
          id = "pay-seed-01",
          tenantId = primaryTenantId,
          invoiceId = "inv-seed-2026-01",
          providerName = "synthetic_preview",
          externalReference = "SYNTH-2026-0001",
          amountPaid = BillingCalculator.money("49950000"),
          currency = "IDR",
          status = PaymentTxStatus.SUCCEEDED,
          reconciliationStatus = ReconciliationStatus.MATCHED,
          paidAtLabel = "2026-01-10 14:22 WIB",
        )
      )
    auditByTenant[primaryTenantId] =
      mutableListOf(
        BillingAuditEvent(
          id = "baud-seed-01",
          tenantId = primaryTenantId,
          entityType = "subscriptions",
          entityId = "sub-nex-001",
          action = "SUBSCRIPTION_ACTIVE",
          actorUserId = "sys-billing",
          actorClass = SubscriptionActorClass.SYSTEM_BILLING_SERVER,
          reason = "Langganan tahunan Professional v1 aktif (data sintetis preview)",
          createdAtLabel = "2026-01-10 14:22 WIB",
        )
      )
  }

  private fun seedForeignTenant() {
    val foreignId = FOREIGN_TENANT_ID
    val starter = planVersions.first { it.planCode == "starter" }
    billingAccounts[foreignId] =
      BillingAccount(
        tenantId = foreignId,
        legalEntityName = "PT Rahasia Tenant Lain",
        billingEmail = "billing@other.local",
        billingAddress = "Surabaya",
        npwpReference = "99.999.999.9-999.000",
        updatedAtLabel = "2026-12-01",
      )
    subscriptionsByTenant[foreignId] =
      SubscriptionRecord(
        id = "sub-foreign-999",
        tenantId = foreignId,
        planVersionId = starter.id,
        planCode = starter.planCode,
        snapshotPlanName = starter.planName,
        snapshotPlanVersion = starter.versionNumber,
        snapshotBasePrice = starter.monthlyBasePrice,
        snapshotCurrency = starter.currency,
        snapshotEmployeeLimit = starter.employeeLimit,
        snapshotBranchLimit = starter.branchLimit,
        snapshotStorageQuotaGb = starter.storageQuotaGb,
        snapshotModules = starter.includedModules,
        interval = BillingInterval.MONTHLY,
        state = SubscriptionLifecycleState.PAST_DUE,
        revisionNumber = 1,
        periodStartLabel = "2026-11-01",
        periodEndLabel = "2026-11-30",
        nextRenewalLabel = "2026-12-01",
      )
    usageByTenant[foreignId] = Triple(20, 1, 5)
    invoicesByTenant[foreignId] =
      mutableListOf(
        InvoiceRecord(
          id = "inv-foreign-999",
          tenantId = foreignId,
          subscriptionId = "sub-foreign-999",
          invoiceNumber = "INV/NEX/2026/11/99999",
          periodLabel = "November 2026 (Terisolasi)",
          issuedDate = "2026-11-01",
          dueDate = "2026-11-15",
          customerSnapshotName = "PT Rahasia Tenant Lain",
          customerSnapshotAddress = "Surabaya",
          customerNpwpRef = "99.999.999.9-999.000",
          taxInvoiceReference = null,
          calculation =
            BillingCalculator.calculate(
              BillingCalculationInput(starter, BillingInterval.MONTHLY, 20, 1, taxConfig = activeTaxConfig)
            ),
          status = InvoiceLifecycleStatus.OVERDUE,
          isFinalizedImmutable = true,
        )
      )
  }

  private fun latestPlanVersion(planCode: String): ConfigurablePlanVersion? =
    planVersions.filter { it.planCode == planCode && it.isAvailable }.maxByOrNull { it.versionNumber }

  private fun recordNotification(
    tenantId: String,
    eventKey: String,
    type: BillingNotificationType,
    title: String,
    body: String,
  ) {
    val composite = "$tenantId|$eventKey"
    if (!notificationKeys.add(composite)) return // deduplicated!
    notificationsByTenant.getOrPut(tenantId) { mutableListOf() }.add(
      0,
      BillingNotificationEvent(
        id = "bntf-${idSeq.incrementAndGet()}",
        tenantId = tenantId,
        eventKey = eventKey,
        type = type,
        channel = "IN_APP",
        deliveryStatus = "RECORDED_IN_APP (Email/Push: BLOCKED)",
        title = title,
        body = body,
      ),
    )
  }

  private fun recordAudit(
    tenantId: String,
    entityType: String,
    entityId: String,
    action: String,
    actorId: String,
    actorClass: SubscriptionActorClass,
    reason: String,
  ) {
    auditByTenant.getOrPut(tenantId) { mutableListOf() }.add(
      0,
      BillingAuditEvent(
        id = "baud-${idSeq.incrementAndGet()}",
        tenantId = tenantId,
        entityType = entityType,
        entityId = entityId,
        action = action,
        actorUserId = actorId,
        actorClass = actorClass,
        reason = reason,
        createdAtLabel = "2026-12-28 09:00 WIB",
      ),
    )
  }

  override suspend fun loadBillingSnapshot(context: TenantContext): Result<TenantBillingSnapshot> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.BILLING_VIEW)) {
        return@withLock Result.failure(
          SecurityException("Akses billing dibatasi khusus Tenant Owner (tenant.billing.view).")
        )
      }
      val sub = subscriptionsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Langganan tenant tidak ditemukan."))
      val account = billingAccounts[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Profil penagihan tenant tidak ditemukan."))
      val (emp, br, storage) = usageByTenant[context.tenantId] ?: Triple(0, 0, 0)
      val snapPlan =
        planVersions.firstOrNull { it.id == sub.planVersionId }
          ?: latestPlanVersion(sub.planCode)!!
      val latestCalc =
        BillingCalculator.calculate(
          BillingCalculationInput(
            planVersion = snapPlan,
            interval = sub.interval,
            activeEmployees = emp,
            activeBranches = br,
            addOns = addOns.filter { it.code in sub.activeAddOns },
            taxConfig = activeTaxConfig,
            taxExempt = account.taxExempt,
          )
        )
      Result.success(
        TenantBillingSnapshot(
          tenantId = context.tenantId,
          billingAccount = account,
          subscription = sub,
          availablePlans = planVersions.groupBy { it.planCode }.mapNotNull { (_, list) -> list.maxByOrNull { it.versionNumber } },
          availableAddOns = addOns.toList(),
          activeTaxConfig = activeTaxConfig,
          invoices = invoicesByTenant[context.tenantId].orEmpty().toList(),
          creditNotes = creditNotesByTenant[context.tenantId].orEmpty().toList(),
          payments = paymentsByTenant[context.tenantId].orEmpty().toList(),
          renewalJobs = renewalJobsByTenant[context.tenantId].orEmpty().toList(),
          notifications = notificationsByTenant[context.tenantId].orEmpty().toList(),
          auditEvents = auditByTenant[context.tenantId].orEmpty().toList(),
          latestCalculation = latestCalc,
          activeEmployees = emp,
          activeBranches = br,
          usedStorageGb = storage,
        )
      )
    }

  override suspend fun createOrUpdatePlanVersion(
    actorClass: SubscriptionActorClass,
    plan: ConfigurablePlanVersion,
  ): Result<ConfigurablePlanVersion> =
    mutex.withLock {
      if (actorClass != SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB) {
        return@withLock Result.failure(
          SecurityException("Konfigurasi paket dan harga hanya dapat diubah oleh Platform Super Admin (Web).")
        )
      }
      val nextVer = (planVersions.filter { it.planCode == plan.planCode }.maxOfOrNull { it.versionNumber } ?: 0) + 1
      val stored = plan.copy(id = "pv-${plan.planCode}-$nextVer", versionNumber = nextVer)
      planVersions.add(stored)
      // Historical subscriptions keep their immutable snapshotPlanVersion & snapshotBasePrice!
      Result.success(stored)
    }

  override suspend fun quoteSubscription(
    context: TenantContext,
    planCode: String,
    interval: BillingInterval,
    idempotencyKey: String,
    addOnCodes: Set<String>,
    promoCode: String?,
    prorationDaysRemaining: Int?,
    prorationTotalDays: Int?,
    existingCredits: BigDecimal,
  ): Result<BillingQuotation> =
    mutex.withLock {
      if (idempotencyKey.trim().length < 8) {
        return@withLock Result.failure(IllegalArgumentException("Idempotency key kuotasi tidak valid."))
      }
      quotationsByKey["${context.tenantId}|$idempotencyKey"]?.let {
        return@withLock Result.success(it)
      }
      val plan = latestPlanVersion(planCode)
        ?: return@withLock Result.failure(NoSuchElementException("Paket $planCode tidak tersedia."))
      val (emp, br, _) = usageByTenant[context.tenantId] ?: Triple(0, 0, 0)
      val account = billingAccounts[context.tenantId]
      val discount = promoCode?.uppercase()?.let { discounts[it] }
      if (promoCode != null && discount == null) {
        return@withLock Result.failure(IllegalArgumentException("Kode promo '$promoCode' tidak ditemukan atau tidak aktif."))
      }
      val calc =
        BillingCalculator.calculate(
          BillingCalculationInput(
            planVersion = plan,
            interval = interval,
            activeEmployees = emp,
            activeBranches = br,
            addOns = addOns.filter { it.code in addOnCodes },
            discount = discount,
            taxConfig = activeTaxConfig,
            taxExempt = account?.taxExempt == true,
            prorationDaysRemaining = prorationDaysRemaining,
            prorationTotalDays = prorationTotalDays,
            existingCredits = existingCredits,
          )
        )
      val quote =
        BillingQuotation(
          id = "qt-${idSeq.incrementAndGet()}",
          tenantId = context.tenantId,
          idempotencyKey = idempotencyKey,
          planVersionId = plan.id,
          planName = plan.planName,
          interval = interval,
          calculation = calc,
          createdAtLabel = "2026-12-28 09:05 WIB",
        )
      quotationsById[quote.id] = quote
      quotationsByKey["${context.tenantId}|$idempotencyKey"] = quote
      Result.success(quote)
    }

  override suspend fun createSubscriptionOrderIdempotent(
    context: TenantContext,
    quotationId: String,
    idempotencyKey: String,
    activateTrialIfEligible: Boolean,
  ): Result<SubscriptionRecord> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.SUBSCRIPTION_MANAGE)) {
        return@withLock Result.failure(SecurityException("Tidak memiliki izin membuat pesanan langganan."))
      }
      val composite = "${context.tenantId}|$idempotencyKey"
      subscriptionsByIdempotency[composite]?.let {
        return@withLock Result.success(it) // idempotent replay, zero duplicate!
      }
      val quote = quotationsById[quotationId]
        ?: return@withLock Result.failure(NoSuchElementException("Kuotasi tidak ditemukan."))
      if (quote.tenantId != context.tenantId) {
        return@withLock Result.failure(SecurityException("Kuotasi lintas tenant ditolak."))
      }
      val plan = planVersions.first { it.id == quote.planVersionId }
      val initialState =
        if (activateTrialIfEligible && plan.trialDays > 0) SubscriptionLifecycleState.TRIALING
        else SubscriptionLifecycleState.PENDING
      val basePrice =
        if (quote.interval == BillingInterval.MONTHLY) plan.monthlyBasePrice else plan.annualBasePrice
      val sub =
        SubscriptionRecord(
          id = "sub-${idSeq.incrementAndGet()}",
          tenantId = context.tenantId,
          planVersionId = plan.id,
          planCode = plan.planCode,
          snapshotPlanName = plan.planName,
          snapshotPlanVersion = plan.versionNumber,
          snapshotBasePrice = basePrice,
          snapshotCurrency = plan.currency,
          snapshotEmployeeLimit = plan.employeeLimit,
          snapshotBranchLimit = plan.branchLimit,
          snapshotStorageQuotaGb = plan.storageQuotaGb,
          snapshotModules = plan.includedModules,
          interval = quote.interval,
          state = initialState,
          revisionNumber = 1,
          periodStartLabel = "2026-12-28",
          periodEndLabel = if (initialState == SubscriptionLifecycleState.TRIALING) "2027-01-11" else "2027-01-27",
          nextRenewalLabel = if (initialState == SubscriptionLifecycleState.TRIALING) "2027-01-11" else "2027-01-28",
          idempotencyKey = idempotencyKey,
        )
      subscriptionsByTenant[context.tenantId] = sub
      subscriptionsByIdempotency[composite] = sub
      recordAudit(
        context.tenantId,
        "subscriptions",
        sub.id,
        "SUBSCRIPTION_${initialState.name}",
        context.actorUserId,
        SubscriptionActorClass.TENANT_OWNER,
        "Order langganan dibuat dari kuotasi ${quote.id} (tidak langsung ACTIVE tanpa konfirmasi pembayaran server)",
      )
      Result.success(sub)
    }

  override suspend fun transitionSubscription(
    context: TenantContext,
    command: SubscriptionTransitionCommand,
  ): Result<SubscriptionRecord> =
    mutex.withLock {
      val current = subscriptionsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Langganan tidak ditemukan."))
      if (current.id != command.subscriptionId) {
        return@withLock Result.failure(SecurityException("Pelanggaran isolasi lintas tenant pada langganan."))
      }
      if (command.actorClass == SubscriptionActorClass.TENANT_OWNER &&
        !context.hasPermission(TenantPermissions.SUBSCRIPTION_MANAGE)
      ) {
        return@withLock Result.failure(
          SecurityException("Izin tenant.subscription.manage diperlukan untuk mengubah status langganan.")
        )
      }
      val validation = SubscriptionStateMachine.validateTransition(current.state, current.revisionNumber, command)
      if (validation.isFailure) return@withLock Result.failure(validation.exceptionOrNull()!!)

      val updated =
        current.copy(
          state = command.targetState,
          revisionNumber = current.revisionNumber + 1,
          cancelAtPeriodEnd = command.targetState == SubscriptionLifecycleState.CANCEL_AT_PERIOD_END,
          graceEndsLabel = if (command.targetState == SubscriptionLifecycleState.GRACE_PERIOD) "2027-01-14" else current.graceEndsLabel,
        )
      subscriptionsByTenant[context.tenantId] = updated
      recordAudit(
        context.tenantId,
        "subscriptions",
        updated.id,
        "SUBSCRIPTION_${command.targetState.name}",
        command.actorUserId,
        command.actorClass,
        command.reason,
      )
      when (command.targetState) {
        SubscriptionLifecycleState.GRACE_PERIOD ->
          recordNotification(context.tenantId, "grace-${updated.id}-v${updated.revisionNumber}", BillingNotificationType.GRACE_PERIOD_STARTED, "Masa Tenggang Dimulai", "Segera selesaikan pembayaran sebelum layanan ditangguhkan.")
        SubscriptionLifecycleState.SUSPENDED ->
          recordNotification(context.tenantId, "susp-${updated.id}-v${updated.revisionNumber}", BillingNotificationType.SUBSCRIPTION_SUSPENDED, "Langganan Ditangguhkan", "Operasional terbatas. Data historis tetap utuh.")
        SubscriptionLifecycleState.CANCEL_AT_PERIOD_END ->
          recordNotification(context.tenantId, "cancel-${updated.id}-v${updated.revisionNumber}", BillingNotificationType.CANCELLATION_CONFIRMED, "Pembatalan Diakhir Periode", "Langganan tetap berjalan sampai ${updated.periodEndLabel}.")
        else -> Unit
      }
      Result.success(updated)
    }

  override suspend fun issueInvoiceIdempotent(
    context: TenantContext,
    idempotencyKey: String,
    periodLabel: String,
    calculation: BillingCalculationResult,
    dueDateLabel: String,
  ): Result<InvoiceRecord> =
    mutex.withLock {
      val composite = "${context.tenantId}|$idempotencyKey"
      invoicesByKey[composite]?.let { return@withLock Result.success(it) }
      val sub = subscriptionsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Langganan tidak ditemukan."))
      val account = billingAccounts[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Akun penagihan tidak ditemukan."))
      val invNum = "INV/NEX/2026/12/${invoiceSeq.incrementAndGet().toString().padStart(5, '0')}"
      val invoice =
        InvoiceRecord(
          id = "inv-${idSeq.incrementAndGet()}",
          tenantId = context.tenantId,
          subscriptionId = sub.id,
          invoiceNumber = invNum,
          periodLabel = periodLabel,
          issuedDate = "2026-12-28",
          dueDate = dueDateLabel,
          customerSnapshotName = account.legalEntityName,
          customerSnapshotAddress = account.billingAddress,
          customerNpwpRef = account.npwpReference,
          taxInvoiceReference = null,
          calculation = calculation,
          status = InvoiceLifecycleStatus.ISSUED,
          isFinalizedImmutable = true,
          idempotencyKey = idempotencyKey,
        )
      invoicesByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(0, invoice)
      invoicesByKey[composite] = invoice
      recordNotification(
        context.tenantId,
        "inv-issued-$invNum",
        BillingNotificationType.INVOICE_ISSUED,
        "Invoice $invNum Terbit",
        "Total tagihan ${BillingCalculator.formatIdr(calculation.amountDue)} jatuh tempo $dueDateLabel.",
      )
      Result.success(invoice)
    }

  override suspend fun updateFinalizedInvoiceAttempt(
    context: TenantContext,
    invoiceId: String,
    newGrossAmount: BigDecimal,
  ): Result<InvoiceRecord> =
    mutex.withLock {
      val inv = invoicesByTenant[context.tenantId]?.firstOrNull { it.id == invoiceId }
        ?: return@withLock Result.failure(NoSuchElementException("Invoice tidak ditemukan."))
      if (inv.isFinalizedImmutable) {
        return@withLock Result.failure(
          IllegalStateException("Invoice final (${inv.invoiceNumber}) bersifat immutable. Gunakan Credit Note untuk koreksi.")
        )
      }
      Result.success(inv)
    }

  override suspend fun issueCreditNote(
    context: TenantContext,
    actorClass: SubscriptionActorClass,
    invoiceId: String,
    amount: BigDecimal,
    reason: String,
  ): Result<CreditNote> =
    mutex.withLock {
      if (actorClass != SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB &&
        actorClass != SubscriptionActorClass.SYSTEM_BILLING_SERVER
      ) {
        return@withLock Result.failure(SecurityException("Penerbitan Credit Note memerlukan otoritas server/Platform Super Admin."))
      }
      val inv = invoicesByTenant[context.tenantId]?.firstOrNull { it.id == invoiceId }
        ?: return@withLock Result.failure(NoSuchElementException("Invoice tidak ditemukan pada tenant ini."))
      if (amount <= BigDecimal.ZERO || amount > inv.calculation.amountDue) {
        return@withLock Result.failure(IllegalArgumentException("Nominal Credit Note harus > 0 dan <= total invoice."))
      }
      if (reason.trim().length < 8) {
        return@withLock Result.failure(IllegalArgumentException("Alasan Credit Note minimal 8 karakter."))
      }
      val cn =
        CreditNote(
          id = "cn-${idSeq.incrementAndGet()}",
          tenantId = context.tenantId,
          invoiceId = inv.id,
          creditNoteNumber = "CN/NEX/2026/12/${idSeq.get().toString().padStart(5, '0')}",
          reason = reason.trim(),
          amount = amount.setScale(2, java.math.RoundingMode.HALF_UP),
          currency = inv.calculation.currency,
          createdAtLabel = "2026-12-28 09:20 WIB",
        )
      creditNotesByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(0, cn)
      recordAudit(context.tenantId, "credit_notes", cn.id, "CREDIT_NOTE_ISSUED", context.actorUserId, actorClass, reason)
      Result.success(cn)
    }

  override suspend fun processPaymentWebhook(
    event: PaymentWebhookEvent,
    webhookSecret: String,
  ): Result<WebhookProcessingStatus> =
    mutex.withLock {
      if (!WebhookSignatureVerifier.verify(event.rawPayload, event.signatureHeader, webhookSecret)) {
        return@withLock Result.failure(SecurityException("Signature webhook HMAC-SHA256 tidak valid (REJECTED_SIGNATURE)."))
      }
      val eventComposite = "${event.providerName}|${event.externalEventId}"
      if (eventComposite in processedWebhookEvents) {
        return@withLock Result.success(WebhookProcessingStatus.DUPLICATE_IGNORED)
      }
      val list = invoicesByTenant[event.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Tenant invoice tidak ditemukan."))
      val idx = list.indexOfFirst { it.id == event.invoiceId }
      if (idx == -1) {
        return@withLock Result.failure(NoSuchElementException("Invoice tidak ditemukan untuk tenant tersebut."))
      }

      val inv = list[idx]
      val paidAmount = event.amountPaid.setScale(2, java.math.RoundingMode.HALF_UP)
      val matched = paidAmount.compareTo(inv.calculation.outstandingBalance) == 0
      val tx =
        PaymentTransaction(
          id = "pay-${idSeq.incrementAndGet()}",
          tenantId = event.tenantId,
          invoiceId = inv.id,
          providerName = event.providerName,
          externalReference = event.externalEventId,
          amountPaid = paidAmount,
          currency = inv.calculation.currency,
          status = PaymentTxStatus.SUCCEEDED,
          reconciliationStatus = if (matched) ReconciliationStatus.MATCHED else ReconciliationStatus.MISMATCH,
          paidAtLabel = "2026-12-28 09:25 WIB",
        )
      paymentsByTenant.getOrPut(event.tenantId) { mutableListOf() }.add(0, tx)

      val newPaid = inv.calculation.amountPaid.add(paidAmount)
      val newOutstanding = inv.calculation.amountDue.subtract(newPaid).max(BigDecimal.ZERO)
      val newStatus = if (newOutstanding.compareTo(BigDecimal.ZERO) == 0) InvoiceLifecycleStatus.PAID else inv.status
      list[idx] =
        inv.copy(
          calculation = inv.calculation.copy(amountPaid = newPaid, outstandingBalance = newOutstanding),
          status = newStatus,
        )
      processedWebhookEvents.add(eventComposite)

      if (newStatus == InvoiceLifecycleStatus.PAID) {
        subscriptionsByTenant[event.tenantId]?.let { sub ->
          if (sub.state in setOf(SubscriptionLifecycleState.PENDING, SubscriptionLifecycleState.PAST_DUE, SubscriptionLifecycleState.PAYMENT_RETRY, SubscriptionLifecycleState.GRACE_PERIOD)) {
            subscriptionsByTenant[event.tenantId] = sub.copy(state = SubscriptionLifecycleState.ACTIVE, revisionNumber = sub.revisionNumber + 1)
          }
        }
      }
      recordNotification(
        event.tenantId,
        "pay-ok-${event.externalEventId}",
        BillingNotificationType.PAYMENT_SUCCEEDED,
        "Pembayaran Diterima",
        "Referensi ${event.externalEventId} (${BillingCalculator.formatIdr(paidAmount)}) status ${tx.reconciliationStatus.label}.",
      )
      Result.success(WebhookProcessingStatus.PROCESSED)
    }

  override suspend fun scheduleOrRunRenewalJob(
    context: TenantContext,
    idempotencyKey: String,
    simulatePaymentFailure: Boolean,
  ): Result<RenewalJob> =
    mutex.withLock {
      val composite = "${context.tenantId}|$idempotencyKey"
      val existing = renewalJobsByKey[composite]
      if (existing != null && existing.status == RenewalJobStatus.SUCCEEDED) {
        return@withLock Result.success(existing)
      }
      val sub = subscriptionsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Langganan tidak ditemukan."))
      if (sub.cancelAtPeriodEnd) {
        val canceledJob =
          RenewalJob(
            id = existing?.id ?: "rnw-${idSeq.incrementAndGet()}",
            tenantId = context.tenantId,
            subscriptionId = sub.id,
            idempotencyKey = idempotencyKey,
            scheduledForLabel = sub.nextRenewalLabel,
            attemptNumber = existing?.attemptNumber ?: 1,
            maxAttempts = 3,
            status = RenewalJobStatus.CANCELED,
            lastError = "Dibatalkan karena cancel_at_period_end aktif.",
          )
        renewalJobsByKey[composite] = canceledJob
        renewalJobsByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(0, canceledJob)
        return@withLock Result.success(canceledJob)
      }

      val attempt = (existing?.attemptNumber ?: 0) + 1
      val status =
        when {
          !simulatePaymentFailure -> RenewalJobStatus.SUCCEEDED
          attempt >= 3 -> RenewalJobStatus.EXHAUSTED_GRACE
          else -> RenewalJobStatus.RETRY_PENDING
        }

      val job =
        RenewalJob(
          id = existing?.id ?: "rnw-${idSeq.incrementAndGet()}",
          tenantId = context.tenantId,
          subscriptionId = sub.id,
          idempotencyKey = idempotencyKey,
          scheduledForLabel = sub.nextRenewalLabel,
          attemptNumber = attempt,
          maxAttempts = 3,
          status = status,
          lastError = if (simulatePaymentFailure) "Percobaan pembayaran gagal (#$attempt)." else null,
        )
      renewalJobsByKey[composite] = job
      renewalJobsByTenant.getOrPut(context.tenantId) { mutableListOf() }.apply {
        removeAll { it.id == job.id }
        add(0, job)
      }

      when (status) {
        RenewalJobStatus.RETRY_PENDING -> {
          subscriptionsByTenant[context.tenantId] = sub.copy(state = SubscriptionLifecycleState.PAYMENT_RETRY, revisionNumber = sub.revisionNumber + 1)
          recordNotification(context.tenantId, "rnw-fail-${job.id}-$attempt", BillingNotificationType.PAYMENT_FAILED, "Perpanjangan Gagal", "Percobaan #$attempt gagal; retry terjadwal.")
        }
        RenewalJobStatus.EXHAUSTED_GRACE -> {
          subscriptionsByTenant[context.tenantId] = sub.copy(state = SubscriptionLifecycleState.GRACE_PERIOD, revisionNumber = sub.revisionNumber + 1, graceEndsLabel = "2027-01-14")
          recordNotification(context.tenantId, "rnw-grace-${job.id}", BillingNotificationType.GRACE_PERIOD_STARTED, "Masa Tenggang Dimulai", "Percobaan retry habis; tenant tetap mempertahankan seluruh data.")
        }
        RenewalJobStatus.SUCCEEDED -> {
          recordNotification(context.tenantId, "rnw-ok-${job.id}", BillingNotificationType.SUBSCRIPTION_RENEWED, "Langganan Diperpanjang", "Perpanjangan terjadwal berhasil dicatat.")
        }
        else -> Unit
      }
      Result.success(job)
    }

  override suspend fun changeSubscriptionPlan(
    context: TenantContext,
    targetPlanCode: String,
    mode: PlanChangeMode,
    daysRemainingInPeriod: Int,
    totalDaysInPeriod: Int,
    serverConfirmed: Boolean,
  ): Result<PlanChangeResult> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.SUBSCRIPTION_MANAGE)) {
        return@withLock Result.failure(SecurityException("Hanya Tenant Owner yang dapat mengubah paket langganan."))
      }
      val sub = subscriptionsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Langganan tidak ditemukan."))
      val target = latestPlanVersion(targetPlanCode)
        ?: return@withLock Result.failure(NoSuchElementException("Paket $targetPlanCode tidak ditemukan."))
      if (sub.planCode == target.planCode) {
        return@withLock Result.failure(IllegalArgumentException("Tenant sudah berada pada paket ${target.planName}."))
      }

      val (emp, br, storage) = usageByTenant[context.tenantId] ?: Triple(0, 0, 0)
      val warnings = mutableListOf<String>()
      if (emp > target.employeeLimit) {
        warnings.add("Penggunaan karyawan ($emp) melebihi batas ${target.planName} (${target.employeeLimit}). Data karyawan TIDAK dihapus.")
      }
      if (br > target.branchLimit) {
        warnings.add("Penggunaan cabang ($br) melebihi batas ${target.planName} (${target.branchLimit}). Data cabang TIDAK dihapus.")
      }
      if (storage > target.storageQuotaGb) {
        warnings.add("Penggunaan penyimpanan ($storage GB) melebihi kuota (${target.storageQuotaGb} GB).")
      }

      val isUpgrade = target.employeeLimit > sub.snapshotEmployeeLimit
      if (isUpgrade && mode == PlanChangeMode.IMMEDIATE_UPGRADE && !serverConfirmed) {
        return@withLock Result.failure(
          IllegalStateException("Upgrade langsung ke ${target.planName} memerlukan konfirmasi pembayaran server (payment gateway belum aktif).")
        )
      }

      val credit =
        if (isUpgrade && mode == PlanChangeMode.IMMEDIATE_UPGRADE) {
          BillingCalculator.calculateProrationCredit(sub.snapshotBasePrice, daysRemainingInPeriod, totalDaysInPeriod)
        } else BigDecimal.ZERO

      val calc =
        BillingCalculator.calculate(
          BillingCalculationInput(
            planVersion = target,
            interval = sub.interval,
            activeEmployees = emp,
            activeBranches = br,
            taxConfig = activeTaxConfig,
            taxExempt = billingAccounts[context.tenantId]?.taxExempt == true,
            prorationDaysRemaining = if (mode == PlanChangeMode.IMMEDIATE_UPGRADE) daysRemainingInPeriod else null,
            prorationTotalDays = if (mode == PlanChangeMode.IMMEDIATE_UPGRADE) totalDaysInPeriod else null,
            existingCredits = credit,
          )
        )
      val quote =
        BillingQuotation(
          id = "qt-chg-${idSeq.incrementAndGet()}",
          tenantId = context.tenantId,
          idempotencyKey = "chg-${sub.id}-${target.planCode}-${idSeq.get()}",
          planVersionId = target.id,
          planName = target.planName,
          interval = sub.interval,
          calculation = calc,
          createdAtLabel = "2026-12-28 09:30 WIB",
        )

      val updatedSub =
        when (mode) {
          PlanChangeMode.IMMEDIATE_UPGRADE,
          PlanChangeMode.IMMEDIATE_DOWNGRADE ->
            sub.copy(
              planVersionId = target.id,
              planCode = target.planCode,
              snapshotPlanName = target.planName,
              snapshotPlanVersion = target.versionNumber,
              snapshotBasePrice = if (sub.interval == BillingInterval.MONTHLY) target.monthlyBasePrice else target.annualBasePrice,
              snapshotEmployeeLimit = target.employeeLimit,
              snapshotBranchLimit = target.branchLimit,
              snapshotStorageQuotaGb = target.storageQuotaGb,
              snapshotModules = target.includedModules,
              revisionNumber = sub.revisionNumber + 1,
              pendingPlanCode = null,
              pendingChangeEffectiveLabel = null,
            )
          PlanChangeMode.SCHEDULED_UPGRADE,
          PlanChangeMode.END_OF_PERIOD_DOWNGRADE ->
            sub.copy(
              pendingPlanCode = target.planCode,
              pendingChangeEffectiveLabel = sub.nextRenewalLabel,
              revisionNumber = sub.revisionNumber + 1,
            )
        }
      subscriptionsByTenant[context.tenantId] = updatedSub
      recordAudit(
        context.tenantId,
        "subscriptions",
        sub.id,
        "PLAN_CHANGE_${mode.name}",
        context.actorUserId,
        SubscriptionActorClass.TENANT_OWNER,
        "Perubahan paket ${sub.planCode} -> ${target.planCode} (${mode.label}); dataDeletedCount=0",
      )
      recordNotification(
        context.tenantId,
        "planchg-${sub.id}-v${updatedSub.revisionNumber}",
        BillingNotificationType.PLAN_CHANGED,
        "Perubahan Paket ${target.planName}",
        "Mode: ${mode.label}. Tidak ada data karyawan yang dihapus.",
      )
      Result.success(PlanChangeResult(updatedSub, quote, warnings, dataDeletedCount = 0))
    }

  override suspend fun requestCancellationAtPeriodEnd(
    context: TenantContext,
    reason: String,
  ): Result<SubscriptionRecord> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.SUBSCRIPTION_MANAGE)) {
        return@withLock Result.failure(SecurityException("Hanya Tenant Owner yang dapat membatalkan langganan."))
      }
      val sub = subscriptionsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Langganan tidak ditemukan."))
      val cmd =
        SubscriptionTransitionCommand(
          subscriptionId = sub.id,
          targetState = SubscriptionLifecycleState.CANCEL_AT_PERIOD_END,
          expectedRevision = sub.revisionNumber,
          actorClass = SubscriptionActorClass.TENANT_OWNER,
          actorUserId = context.actorUserId,
          reason = reason,
        )
      val validation = SubscriptionStateMachine.validateTransition(sub.state, sub.revisionNumber, cmd)
      if (validation.isFailure) return@withLock Result.failure(validation.exceptionOrNull()!!)
      val updated = sub.copy(state = SubscriptionLifecycleState.CANCEL_AT_PERIOD_END, cancelAtPeriodEnd = true, revisionNumber = sub.revisionNumber + 1)
      subscriptionsByTenant[context.tenantId] = updated
      recordNotification(context.tenantId, "cancel-req-${updated.id}-v${updated.revisionNumber}", BillingNotificationType.CANCELLATION_CONFIRMED, "Pembatalan Akhir Periode", "Akses aktif hingga ${updated.periodEndLabel}.")
      Result.success(updated)
    }

  override suspend fun updateBillingProfile(
    context: TenantContext,
    legalEntityName: String,
    billingEmail: String,
    billingAddress: String,
    npwpReference: String?,
  ): Result<BillingAccount> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.BILLING_MANAGE)) {
        return@withLock Result.failure(SecurityException("Hanya Tenant Owner yang berwenang memperbarui profil penagihan."))
      }
      if (legalEntityName.trim().length < 3 || !billingEmail.contains("@") || billingAddress.trim().length < 6) {
        return@withLock Result.failure(IllegalArgumentException("Nama badan hukum, email tagihan, dan alamat penagihan wajib valid."))
      }
      val current = billingAccounts[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Profil penagihan tidak ditemukan."))
      val updated =
        current.copy(
          legalEntityName = legalEntityName.trim(),
          billingEmail = billingEmail.trim(),
          billingAddress = billingAddress.trim(),
          npwpReference = npwpReference?.trim()?.takeIf { it.isNotEmpty() },
          updatedAtLabel = "2026-12-28 09:40 WIB",
        )
      billingAccounts[context.tenantId] = updated
      recordAudit(context.tenantId, "billing_accounts", context.tenantId, "BILLING_PROFILE_UPDATED", context.actorUserId, SubscriptionActorClass.TENANT_OWNER, "Profil penagihan diperbarui")
      Result.success(updated)
    }

  override suspend fun checkEntitlement(
    context: TenantContext,
    request: EntitlementCheckRequest,
  ): Result<EntitlementCheckResult> =
    mutex.withLock {
      if (request.tenantId != context.tenantId) {
        return@withLock Result.failure(SecurityException("Pelanggaran isolasi lintas tenant pada pengecekan entitlement."))
      }
      val sub = subscriptionsByTenant[request.tenantId]
        ?: return@withLock Result.success(EntitlementCheckResult(false, null, null, "Tidak ada langganan ditemukan."))
      if (sub.state !in SubscriptionStateMachine.operationalStates) {
        return@withLock Result.success(
          EntitlementCheckResult(false, sub.state, sub.planCode, "Status langganan ${sub.state.label} memblokir akses.")
        )
      }
      val addOnModules = addOns.filter { it.code in sub.activeAddOns }.mapNotNull { it.grantsModuleCode }.toSet()
      val entitledModules = sub.snapshotModules + addOnModules
      if (request.moduleCode !in entitledModules) {
        return@withLock Result.success(
          EntitlementCheckResult(false, sub.state, sub.planCode, "Modul '${request.moduleCode}' tidak termasuk paket ${sub.snapshotPlanName}.")
        )
      }
      val extraEmp = addOns.filter { it.code in sub.activeAddOns }.sumOf { it.extraEmployees }
      if (request.requestedEmployees > sub.snapshotEmployeeLimit + extraEmp) {
        return@withLock Result.success(
          EntitlementCheckResult(false, sub.state, sub.planCode, "Batas karyawan (${sub.snapshotEmployeeLimit + extraEmp}) terlampaui.")
        )
      }
      if (request.requestedBranches > sub.snapshotBranchLimit) {
        return@withLock Result.success(
          EntitlementCheckResult(false, sub.state, sub.planCode, "Batas cabang (${sub.snapshotBranchLimit}) terlampaui.")
        )
      }
      if (request.requestedStorageGb > sub.snapshotStorageQuotaGb) {
        return@withLock Result.success(
          EntitlementCheckResult(false, sub.state, sub.planCode, "Kuota penyimpanan (${sub.snapshotStorageQuotaGb} GB) terlampaui.")
        )
      }
      Result.success(EntitlementCheckResult(true, sub.state, sub.planCode))
    }

  companion object {
    const val DEFAULT_PRIMARY_TENANT_ID = "tenant-nex-demo"
    const val FOREIGN_TENANT_ID = "tenant-other-999"
  }
}
