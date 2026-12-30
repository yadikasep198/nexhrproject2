package com.example.feature.tenant.billing.domain

import java.math.BigDecimal

enum class BillingInterval(val label: String, val monthsCount: Int) {
  MONTHLY("Bulanan", 1),
  ANNUAL("Tahunan", 12),
}

enum class SubscriptionLifecycleState(val label: String) {
  DRAFT("Draf"),
  PENDING("Menunggu Pembayaran"),
  TRIALING("Trial"),
  ACTIVE("Aktif"),
  PAST_DUE("Menunggak"),
  PAYMENT_RETRY("Percobaan Ulang Pembayaran"),
  GRACE_PERIOD("Masa Tenggang"),
  SUSPENDED("Ditangguhkan"),
  CANCEL_AT_PERIOD_END("Berhenti di Akhir Periode"),
  CANCELED("Dibatalkan"),
  EXPIRED("Kedaluwarsa"),
}

enum class SubscriptionActorClass(val label: String) {
  TENANT_OWNER("Tenant Owner"),
  TENANT_ADMIN("Tenant Admin"),
  SYSTEM_BILLING_SERVER("Sistem / Billing Server"),
  PLATFORM_SUPER_ADMIN_WEB("Platform Super Admin (Web)"),
}

enum class TaxMode(val label: String) {
  EXCLUSIVE("Eksklusif Pajak (PPN ditambahkan)"),
  INCLUSIVE("Inklusif Pajak (PPN sudah termasuk)"),
}

enum class DiscountType(val label: String) {
  PERCENT("Persentase"),
  FIXED("Nominal Tetap"),
}

enum class PlanChangeMode(val label: String) {
  IMMEDIATE_UPGRADE("Upgrade Langsung (Prorata)"),
  SCHEDULED_UPGRADE("Upgrade Terjadwal"),
  IMMEDIATE_DOWNGRADE("Downgrade Langsung"),
  END_OF_PERIOD_DOWNGRADE("Downgrade di Akhir Periode"),
}

enum class InvoiceLifecycleStatus(val label: String) {
  DRAFT("Draf"),
  ISSUED("Terbit (Immutable)"),
  PAID("Lunas"),
  OVERDUE("Jatuh Tempo"),
  VOID("Dibatalkan (Audit)"),
}

enum class BillingLineItemType(val label: String) {
  PLAN_BASE("Paket Dasar"),
  ADDON("Add-on"),
  SEAT_OVERAGE("Penyesuaian Karyawan"),
  BRANCH_OVERAGE("Penyesuaian Cabang"),
  PRORATION_CREDIT("Prorata / Kredit Sisa Periode"),
  DISCOUNT("Diskon"),
  ADJUSTMENT("Penyesuaian Tagihan"),
}

enum class PaymentTxStatus(val label: String) {
  PENDING("Menunggu"),
  SUCCEEDED("Berhasil"),
  FAILED("Gagal"),
  REFUNDED("Dikembalikan"),
}

enum class ReconciliationStatus(val label: String) {
  UNRECONCILED("Belum Direkonsiliasi"),
  MATCHED("Cocok"),
  MISMATCH("Selisih Nominal"),
  DISPUTED("Dispute"),
}

enum class WebhookProcessingStatus(val label: String) {
  RECEIVED("Diterima"),
  PROCESSED("Diproses"),
  DUPLICATE_IGNORED("Duplikat Diabaikan"),
  REJECTED_SIGNATURE("Signature Ditolak"),
  FAILED("Gagal"),
}

enum class RenewalJobStatus(val label: String) {
  SCHEDULED("Terjadwal"),
  RUNNING("Berjalan"),
  SUCCEEDED("Berhasil"),
  RETRY_PENDING("Menunggu Retry"),
  EXHAUSTED_GRACE("Grace Period Habis"),
  CANCELED("Dibatalkan"),
}

enum class BillingNotificationType(val label: String) {
  INVOICE_ISSUED("Invoice Terbit"),
  PAYMENT_REMINDER("Pengingat Pembayaran"),
  PAYMENT_SUCCEEDED("Pembayaran Berhasil"),
  PAYMENT_FAILED("Pembayaran Gagal"),
  RENEWAL_APPROACHING("Perpanjangan Mendekat"),
  SUBSCRIPTION_RENEWED("Langganan Diperpanjang"),
  PLAN_CHANGED("Paket Berubah"),
  GRACE_PERIOD_STARTED("Masa Tenggang Dimulai"),
  SUBSCRIPTION_SUSPENDED("Langganan Ditangguhkan"),
  CANCELLATION_CONFIRMED("Pembatalan Dikonfirmasi"),
}

data class TaxConfigVersion(
  val code: String,
  val versionNumber: Int,
  val label: String,
  val ratePercent: BigDecimal,
  val taxMode: TaxMode,
  val regulationReference: String,
  val effectiveFrom: String,
  val note: String = "Konfigurasi pajak sintetis — NexHR tidak otomatis menerbitkan e-Faktur legal DJP.",
)

data class PlanAddOn(
  val code: String,
  val name: String,
  val description: String,
  val currency: String,
  val monthlyPrice: BigDecimal,
  val annualPrice: BigDecimal,
  val grantsModuleCode: String? = null,
  val extraEmployees: Int = 0,
  val extraBranches: Int = 0,
  val extraStorageGb: Int = 0,
)

data class ConfigurablePlanVersion(
  val id: String,
  val planCode: String,
  val versionNumber: Int,
  val planName: String,
  val description: String,
  val currency: String,
  val monthlyBasePrice: BigDecimal,
  val annualBasePrice: BigDecimal,
  val pricePerEmployeeMonthly: BigDecimal,
  val pricePerBranchMonthly: BigDecimal,
  val employeeLimit: Int,
  val branchLimit: Int,
  val storageQuotaGb: Int,
  val includedModules: Set<String>,
  val trialDays: Int,
  val isAvailable: Boolean,
  val taxMode: TaxMode,
  val effectiveFrom: String,
)

data class DiscountRule(
  val code: String,
  val label: String,
  val type: DiscountType,
  val value: BigDecimal,
  val isActive: Boolean = true,
)

data class BillingAccount(
  val tenantId: String,
  val legalEntityName: String,
  val billingEmail: String,
  val billingAddress: String,
  val npwpReference: String?,
  val taxExempt: Boolean = false,
  val preferredCurrency: String = "IDR",
  val updatedAtLabel: String,
)

data class BillingLineItem(
  val type: BillingLineItemType,
  val description: String,
  val quantity: BigDecimal,
  val unitPrice: BigDecimal,
  val lineAmount: BigDecimal,
)

data class BillingCalculationInput(
  val planVersion: ConfigurablePlanVersion,
  val interval: BillingInterval,
  val activeEmployees: Int,
  val activeBranches: Int,
  val addOns: List<PlanAddOn> = emptyList(),
  val discount: DiscountRule? = null,
  val taxConfig: TaxConfigVersion? = null,
  val taxExempt: Boolean = false,
  val prorationDaysRemaining: Int? = null,
  val prorationTotalDays: Int? = null,
  val existingCredits: BigDecimal = BigDecimal.ZERO,
  val alreadyPaid: BigDecimal = BigDecimal.ZERO,
)

data class BillingCalculationResult(
  val currency: String,
  val roundingRule: String,
  val lineItems: List<BillingLineItem>,
  val grossAmount: BigDecimal,
  val discountAmount: BigDecimal,
  val taxableBase: BigDecimal,
  val taxRatePercent: BigDecimal,
  val taxMode: TaxMode,
  val taxAmount: BigDecimal,
  val creditsApplied: BigDecimal,
  val amountDue: BigDecimal,
  val amountPaid: BigDecimal,
  val outstandingBalance: BigDecimal,
)

data class BillingQuotation(
  val id: String,
  val tenantId: String,
  val idempotencyKey: String,
  val planVersionId: String,
  val planName: String,
  val interval: BillingInterval,
  val calculation: BillingCalculationResult,
  val createdAtLabel: String,
)

data class SubscriptionRecord(
  val id: String,
  val tenantId: String,
  val planVersionId: String,
  val planCode: String,
  val snapshotPlanName: String,
  val snapshotPlanVersion: Int,
  val snapshotBasePrice: BigDecimal,
  val snapshotCurrency: String,
  val snapshotEmployeeLimit: Int,
  val snapshotBranchLimit: Int,
  val snapshotStorageQuotaGb: Int,
  val snapshotModules: Set<String>,
  val interval: BillingInterval,
  val state: SubscriptionLifecycleState,
  val revisionNumber: Int,
  val periodStartLabel: String,
  val periodEndLabel: String,
  val nextRenewalLabel: String,
  val graceEndsLabel: String? = null,
  val cancelAtPeriodEnd: Boolean = false,
  val pendingPlanCode: String? = null,
  val pendingChangeEffectiveLabel: String? = null,
  val activeAddOns: Set<String> = emptySet(),
  val idempotencyKey: String? = null,
)

data class InvoiceRecord(
  val id: String,
  val tenantId: String,
  val subscriptionId: String,
  val invoiceNumber: String,
  val periodLabel: String,
  val issuedDate: String,
  val dueDate: String,
  val customerSnapshotName: String,
  val customerSnapshotAddress: String,
  val customerNpwpRef: String?,
  val taxInvoiceReference: String?,
  val calculation: BillingCalculationResult,
  val status: InvoiceLifecycleStatus,
  val isFinalizedImmutable: Boolean,
  val pdfStatusNote: String = "PDF Invoice Live: BLOCKED (Supabase Storage belum dikonfigurasi)",
  val idempotencyKey: String? = null,
)

data class CreditNote(
  val id: String,
  val tenantId: String,
  val invoiceId: String,
  val creditNoteNumber: String,
  val reason: String,
  val amount: BigDecimal,
  val currency: String,
  val createdAtLabel: String,
)

data class PaymentTransaction(
  val id: String,
  val tenantId: String,
  val invoiceId: String,
  val providerName: String,
  val externalReference: String,
  val amountPaid: BigDecimal,
  val refundedAmount: BigDecimal = BigDecimal.ZERO,
  val currency: String,
  val status: PaymentTxStatus,
  val reconciliationStatus: ReconciliationStatus,
  val paidAtLabel: String,
)

data class PaymentWebhookEvent(
  val providerName: String,
  val externalEventId: String,
  val tenantId: String,
  val invoiceId: String,
  val amountPaid: BigDecimal,
  val eventType: String,
  val rawPayload: String,
  val signatureHeader: String,
)

data class RenewalJob(
  val id: String,
  val tenantId: String,
  val subscriptionId: String,
  val idempotencyKey: String,
  val scheduledForLabel: String,
  val attemptNumber: Int,
  val maxAttempts: Int,
  val status: RenewalJobStatus,
  val generatedInvoiceId: String? = null,
  val lastError: String? = null,
)

data class BillingNotificationEvent(
  val id: String,
  val tenantId: String,
  val eventKey: String,
  val type: BillingNotificationType,
  val channel: String,
  val deliveryStatus: String,
  val title: String,
  val body: String,
)

data class BillingAuditEvent(
  val id: String,
  val tenantId: String,
  val entityType: String,
  val entityId: String,
  val action: String,
  val actorUserId: String,
  val actorClass: SubscriptionActorClass,
  val reason: String,
  val createdAtLabel: String,
)

data class EntitlementCheckRequest(
  val tenantId: String,
  val moduleCode: String,
  val requestedEmployees: Int = 0,
  val requestedBranches: Int = 0,
  val requestedStorageGb: Int = 0,
)

data class EntitlementCheckResult(
  val allowed: Boolean,
  val subscriptionState: SubscriptionLifecycleState?,
  val planCode: String?,
  val reason: String? = null,
)

data class PlanChangeResult(
  val subscription: SubscriptionRecord,
  val quotation: BillingQuotation,
  val usageWarnings: List<String>,
  val dataDeletedCount: Int = 0,
)

data class TenantBillingSnapshot(
  val tenantId: String,
  val billingAccount: BillingAccount,
  val subscription: SubscriptionRecord,
  val availablePlans: List<ConfigurablePlanVersion>,
  val availableAddOns: List<PlanAddOn>,
  val activeTaxConfig: TaxConfigVersion,
  val invoices: List<InvoiceRecord>,
  val creditNotes: List<CreditNote>,
  val payments: List<PaymentTransaction>,
  val renewalJobs: List<RenewalJob>,
  val notifications: List<BillingNotificationEvent>,
  val auditEvents: List<BillingAuditEvent>,
  val latestCalculation: BillingCalculationResult,
  val activeEmployees: Int,
  val activeBranches: Int,
  val usedStorageGb: Int,
  val paymentGatewayStatus: String = "NOT_CONFIGURED (Provider Eksternal Belum Terhubung • BLOCKED)",
  val taxComplianceNote: String = "Perhitungan pajak bersifat konfigurabel & sintetis • Tidak otomatis menerbitkan e-Faktur legal DJP.",
)
