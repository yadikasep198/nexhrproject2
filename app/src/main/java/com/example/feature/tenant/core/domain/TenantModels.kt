package com.example.feature.tenant.core.domain

enum class TenantUserStatus(val label: String) {
  INVITED("Diundang"),
  INVITATION_EXPIRED("Kedaluwarsa"),
  ACTIVE("Aktif"),
  SUSPENDED("Ditangguhkan"),
  DEACTIVATED("Nonaktif"),
}

enum class InvitationStatus(val label: String) {
  PENDING("Menunggu"),
  ACCEPTED("Diterima"),
  EXPIRED("Kedaluwarsa"),
  REVOKED("Dicabut"),
}

enum class SubscriptionStatus(val label: String) {
  TRIAL("Trial"),
  ACTIVE("Aktif"),
  PAST_DUE("Menunggak"),
  SUSPENDED("Ditangguhkan"),
  CANCELLED("Dibatalkan"),
  EXPIRED("Kedaluwarsa"),
}

enum class InvoiceStatus(val label: String) {
  DRAFT("Draf"),
  ISSUED("Terbit"),
  PAID("Lunas"),
  OVERDUE("Jatuh Tempo"),
  VOID("Batal"),
}

enum class AlertSeverity(val label: String) {
  CRITICAL("Kritis"),
  WARNING("Peringatan"),
  INFO("Info"),
}

enum class IntegrationStatus(val label: String) {
  NOT_CONFIGURED("Not Configured"),
  PENDING_BACKEND("Menunggu Backend"),
  CONFIGURED_INACTIVE("Nonaktif"),
}

enum class PrivacyRequestType(val label: String) {
  EXPORT("Ekspor Data"),
  ARCHIVAL("Pengarsipan"),
  ANONYMIZATION("Anonimisasi"),
  DELETION_REVIEW("Tinjauan Hapus"),
}

enum class PrivacyRequestStatus(val label: String) {
  SUBMITTED("Diajukan"),
  LEGAL_HOLD_BLOCKED("Tertahan Legal Hold"),
  IN_REVIEW("Ditinjau"),
  COMPLETED("Selesai"),
}

enum class TransferStatus(val label: String) {
  DRAFT("Draf"),
  AWAITING_REAUTH("Perlu Verifikasi Ulang"),
  PENDING_BACKEND_RPC("Menunggu RPC Backend"),
  COMPLETED("Selesai"),
  CANCELLED("Dibatalkan"),
}

data class CompanyProfile(
  val id: String,
  val tenantId: String,
  val legalName: String,
  val displayName: String,
  val npwpMasked: String,
  val industry: String,
  val headquartersAddress: String,
  val phone: String,
  val contactEmail: String,
  val timezone: String,
  val currency: String,
  val locale: String,
  val effectiveDate: String,
  val version: Int,
  val isPrimaryEntity: Boolean = true,
)

data class BranchConfig(
  val id: String,
  val tenantId: String,
  val companyId: String,
  val code: String,
  val name: String,
  val address: String,
  val city: String,
  val timezone: String,
  val latitude: Double,
  val longitude: Double,
  val geofenceRadiusMeters: Int,
  val employeeCount: Int,
  val isHeadquarters: Boolean,
  val isActive: Boolean,
  val effectiveDate: String,
)

data class TenantUserRecord(
  val id: String,
  val tenantId: String,
  val employeeCode: String,
  val fullName: String,
  val email: String,
  val departmentName: String,
  val branchId: String,
  val branchName: String,
  val roleCode: String,
  val roleLabel: String,
  val status: TenantUserStatus,
  val mfaEnabled: Boolean,
  val isPrimaryOwner: Boolean = false,
  val lastActiveLabel: String,
)

data class UserInvitation(
  val id: String,
  val tenantId: String,
  val email: String,
  val fullName: String,
  val roleCode: String,
  val roleLabel: String,
  val branchId: String,
  val branchName: String,
  val status: InvitationStatus,
  val expiresAtLabel: String,
  val invitedByName: String,
  val resendCount: Int = 0,
  val isExpiredByClock: Boolean = false,
)

data class TenantRoleDefinition(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val description: String,
  val isSystemDefault: Boolean,
  val assignedUserCount: Int,
  val permissions: Set<String>,
  val scopeSummary: String,
)

data class UsageMetric(
  val id: String,
  val label: String,
  val used: Int,
  val limit: Int,
  val unit: String,
  val targetTab: String,
) {
  val utilizationPercent: Int
    get() = if (limit <= 0) 0 else ((used.toDouble() / limit.toDouble()) * 100.0).toInt().coerceIn(0, 100)
}

data class TenantAlertItem(
  val id: String,
  val title: String,
  val message: String,
  val severity: AlertSeverity,
  val targetRoute: String,
  val targetSubTab: String,
)

data class SubscriptionPlan(
  val code: String,
  val name: String,
  val tierLabel: String,
  val maxEmployees: Int,
  val maxBranches: Int,
  val storageQuotaGb: Int,
  val priceDisplayLabel: String,
  val includedModules: Set<String>,
)

data class SubscriptionSummary(
  val id: String,
  val tenantId: String,
  val planCode: String,
  val planName: String,
  val status: SubscriptionStatus,
  val billingCycleLabel: String,
  val renewalDateLabel: String,
  val trialEndsLabel: String?,
  val entitledModules: Set<String>,
  val activeSeats: Int,
  val maxSeats: Int,
  val paymentGatewayStatus: String,
)

data class BillingInvoice(
  val id: String,
  val tenantId: String,
  val invoiceNumber: String,
  val periodLabel: String,
  val issuedDate: String,
  val dueDate: String,
  val amountDisplayLabel: String,
  val status: InvoiceStatus,
  val paymentNote: String,
)

data class TenantModuleItem(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val description: String,
  val isEntitled: Boolean,
  val isEnabled: Boolean,
  val preservesHistoryOnDisable: Boolean = true,
  val updatedAtLabel: String,
)

data class CompanyPolicyItem(
  val id: String,
  val tenantId: String,
  val category: String,
  val title: String,
  val summary: String,
  val valueLabel: String,
  val version: Int,
  val effectiveDate: String,
  val isActive: Boolean,
)

data class IntegrationItem(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val category: String,
  val status: IntegrationStatus,
  val detailNote: String,
  val lastSyncLabel: String,
)

data class SecuritySettings(
  val tenantId: String,
  val mfaRequiredForAdmins: Boolean,
  val mfaRequiredForAllUsers: Boolean,
  val sessionTimeoutMinutes: Int,
  val maxConcurrentSessions: Int,
  val suspiciousLoginAlerts: Boolean,
  val passwordMinLength: Int,
  val updatedAtLabel: String,
)

data class ActiveSessionItem(
  val id: String,
  val tenantId: String,
  val userName: String,
  val deviceLabel: String,
  val locationLabel: String,
  val lastSeenLabel: String,
  val isCurrentSession: Boolean,
  val isRevoked: Boolean = false,
)

data class SecurityEventItem(
  val id: String,
  val tenantId: String,
  val title: String,
  val detail: String,
  val severity: AlertSeverity,
  val timestampLabel: String,
)

data class TenantAuditLogEntry(
  val id: String,
  val tenantId: String,
  val category: String,
  val action: String,
  val actorName: String,
  val actorRole: String,
  val targetSummary: String,
  val sanitizedMetadata: Map<String, String>,
  val timestampLabel: String,
  val isImmutable: Boolean = true,
)

data class RetentionPolicyItem(
  val id: String,
  val tenantId: String,
  val dataCategory: String,
  val retentionMonths: Int,
  val strategyLabel: String,
  val legalBasis: String,
  val hasLegalHold: Boolean,
  val lastReviewedLabel: String,
)

data class PrivacyRequestItem(
  val id: String,
  val tenantId: String,
  val requestType: PrivacyRequestType,
  val subjectLabel: String,
  val reason: String,
  val status: PrivacyRequestStatus,
  val requestedAtLabel: String,
)

data class OwnershipTransferRequest(
  val id: String,
  val tenantId: String,
  val currentOwnerUserId: String,
  val currentOwnerName: String,
  val targetUserId: String,
  val targetUserName: String,
  val status: TransferStatus,
  val reason: String,
  val requestedAtLabel: String,
)

data class TenantDashboardData(
  val isPreviewData: Boolean,
  val company: CompanyProfile,
  val activeUsersCount: Int,
  val invitedUsersCount: Int,
  val expiredInvitesCount: Int,
  val suspendedUsersCount: Int,
  val activeBranchesCount: Int,
  val enabledModulesCount: Int,
  val entitledModulesCount: Int,
  val securityScoreLabel: String,
  val subscription: SubscriptionSummary,
  val usageMetrics: List<UsageMetric>,
  val alerts: List<TenantAlertItem>,
)
