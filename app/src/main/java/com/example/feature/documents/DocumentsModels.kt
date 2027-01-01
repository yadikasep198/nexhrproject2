package com.example.feature.documents

import com.example.core.model.NexRole

enum class DocVerificationStatus(val label: String) {
  PENDING("Menunggu"),
  UNDER_REVIEW("Ditinjau"),
  VERIFIED("Terverifikasi"),
  REJECTED("Ditolak"),
  REQUIRES_REVISION("Perlu Revisi"),
  EXPIRED("Kedaluwarsa"),
  ARCHIVED("Diarsipkan"),
}

enum class ContractCategory(val label: String) {
  PKWT("PKWT"),
  PKWTT("PKWTT"),
  PROBATION("Masa Percobaan"),
  AMENDMENT("Amandemen"),
  ADDENDUM("Addendum"),
  OTHER("Lainnya"),
}

enum class ContractStatus(val label: String) {
  DRAFT("Draf"),
  PENDING_REVIEW("Menunggu Tinjauan"),
  PENDING_APPROVAL("Menunggu Persetujuan"),
  APPROVED("Disetujui"),
  PENDING_SIGNATURE("Menunggu Tanda Tangan"),
  ACTIVE("Aktif"),
  EXPIRING_SOON("Segera Berakhir"),
  EXPIRED("Berakhir"),
  TERMINATED("Diakhiri"),
  SUPERSEDED("Digantikan"),
  ARCHIVED("Diarsipkan"),
}

enum class ContractSignatureStatus(val label: String) {
  NOT_REQUESTED("Belum Diminta"),
  REQUESTED("Diminta"),
  AWAITING_SIGNER("Menunggu Penandatangan"),
  PARTIALLY_SIGNED("Sebagian Ditandatangani"),
  SIGNED_VERIFIED("Terverifikasi"),
  DECLINED("Ditolak"),
  EXPIRED("Kedaluwarsa"),
}

enum class RenewalRecommendation(val label: String) {
  RENEW("Perpanjang"),
  CONVERT_PKWTT("Konversi PKWTT"),
  DO_NOT_RENEW("Tidak Diperpanjang"),
  PENDING_REVIEW("Menunggu Tinjauan"),
}

data class DocOptionItem(val id: String = "", val name: String = "")

data class DocumentTenantSettings(
  val maxFileSizeBytes: Long = 10_485_760L,
  val signedUrlTtlSeconds: Int = 120,
  val defaultReminderDays: List<Int> = listOf(90, 60, 30, 14, 7, 0),
  val legalReviewRequiredForPkwt: Boolean = false,
  val signatureProviderCode: String = "NOT_CONFIGURED",
  val pkwtMaxMonthsAdvisory: Int = 60,
  val autoRenewalBlocked: Boolean = true,
  val autoTerminationBlocked: Boolean = true,
  val autoPayrollCompBlocked: Boolean = true,
)

data class DocumentPermissions(
  val isHrAdmin: Boolean = false,
  val isManager: Boolean = false,
  val canVerifyDocs: Boolean = false,
  val canManageContracts: Boolean = false,
  val canApproveContracts: Boolean = false,
  val canManageRetention: Boolean = false,
  val canViewAnalytics: Boolean = false,
)

data class DocumentCategoryItem(
  val id: String,
  val code: String,
  val name: String,
  val isSensitive: Boolean = true,
  val requiresExpiry: Boolean = false,
  val defaultReminderDays: Int = 30,
  val isMandatoryDefault: Boolean = false,
)

data class EmployeeDocumentItem(
  val id: String,
  val ownerEmployeeId: String? = null,
  val categoryId: String? = null,
  val categoryName: String = "",
  val title: String,
  val documentNumber: String = "",
  val description: String = "",
  val mimeType: String = "application/pdf",
  val originalFilename: String = "",
  val fileSizeBytes: Long = 0L,
  val currentVersionNo: Int = 1,
  val status: String = "ACTIVE",
  val verificationStatus: DocVerificationStatus = DocVerificationStatus.PENDING,
  val issuedDate: String = "",
  val expiryDate: String? = null,
  val legalHold: Boolean = false,
  val legalHoldReason: String = "",
  val tags: List<String> = emptyList(),
)

data class DocumentVerificationItem(
  val id: String,
  val documentId: String,
  val decision: DocVerificationStatus = DocVerificationStatus.UNDER_REVIEW,
  val notes: String = "",
  val createdAt: String = "",
)

data class EmploymentContractItem(
  val id: String,
  val employeeId: String,
  val employeeName: String = "",
  val contractNumber: String,
  val category: ContractCategory = ContractCategory.PKWT,
  val startDate: String = "",
  val endDate: String? = null,
  val status: ContractStatus = ContractStatus.DRAFT,
  val positionTitle: String = "",
  val locationLabel: String = "",
  val termsSummary: String = "",
  val durationMonths: Int? = null,
  val probationEndDate: String? = null,
  val pkwtSequenceNo: Int = 1,
  val signatureStatus: ContractSignatureStatus = ContractSignatureStatus.NOT_REQUESTED,
  val compensationReviewRequired: Boolean = false,
  val legalReviewRequired: Boolean = false,
  val autoRenewalBlocked: Boolean = true,
  val autoTerminationBlocked: Boolean = true,
  val autoPayrollCompBlocked: Boolean = true,
)

data class ContractAmendmentItem(
  val id: String,
  val contractId: String,
  val amendmentNumber: String,
  val reason: String,
  val changedClause: String,
  val previousValue: String = "",
  val newValue: String = "",
  val effectiveDate: String = "",
  val approvalStatus: String = "PENDING_APPROVAL",
)

data class ContractSignatureItem(
  val id: String,
  val contractId: String,
  val providerCode: String = "NOT_CONFIGURED",
  val signatoryName: String,
  val signatoryRole: String = "EMPLOYEE",
  val status: ContractSignatureStatus = ContractSignatureStatus.REQUESTED,
  val isLegallyVerified: Boolean = false,
  val requestedAt: String = "",
  val signedAt: String? = null,
)

data class ContractApprovalItem(
  val id: String,
  val contractId: String,
  val stepRole: String,
  val decision: String,
  val notes: String = "",
  val decidedAt: String = "",
)

data class DocumentTemplateItem(
  val id: String,
  val docType: String,
  val title: String,
  val versionNumber: Int = 1,
  val status: String = "DRAFT",
  val isLegallyApproved: Boolean = false,
  val legalReviewNote: String = "",
)

data class RetentionPolicyItem(
  val id: String,
  val dataCategory: String,
  val retentionMonths: Int = 60,
  val strategy: String = "",
  val legalBasis: String = "",
  val hasLegalHold: Boolean = false,
)

data class DocRegulatoryRefItem(
  val id: String,
  val code: String,
  val title: String,
  val sourceTier: String,
  val effectiveDate: String,
  val version: String,
)

data class DocumentsAnalyticsSummary(
  val totalDocuments: Int = 0,
  val verifiedDocuments: Int = 0,
  val pendingVerification: Int = 0,
  val rejectedDocuments: Int = 0,
  val expiringDocuments: Int = 0,
  val expiredDocuments: Int = 0,
  val activeContracts: Int = 0,
  val activePkwt: Int = 0,
  val activePkwtt: Int = 0,
  val expiringContracts: Int = 0,
  val awaitingApprovalContracts: Int = 0,
  val awaitingSignatureContracts: Int = 0,
)

data class DocumentsFilter(
  val searchQuery: String = "",
  val statusFilter: String = "",
) {
  val hasActiveFilter: Boolean
    get() = searchQuery.isNotBlank() || statusFilter.isNotBlank()
}

data class DocumentsHubSnapshot(
  val syncedAt: String = "",
  val settings: DocumentTenantSettings = DocumentTenantSettings(),
  val permissions: DocumentPermissions = DocumentPermissions(),
  val categories: List<DocumentCategoryItem> = emptyList(),
  val documents: List<EmployeeDocumentItem> = emptyList(),
  val contracts: List<EmploymentContractItem> = emptyList(),
  val amendments: List<ContractAmendmentItem> = emptyList(),
  val signatures: List<ContractSignatureItem> = emptyList(),
  val approvals: List<ContractApprovalItem> = emptyList(),
  val verifications: List<DocumentVerificationItem> = emptyList(),
  val templates: List<DocumentTemplateItem> = emptyList(),
  val retentionPolicies: List<RetentionPolicyItem> = emptyList(),
  val regulatoryReferences: List<DocRegulatoryRefItem> = emptyList(),
  val employees: List<DocOptionItem> = emptyList(),
  val analytics: DocumentsAnalyticsSummary = DocumentsAnalyticsSummary(),
)

sealed interface DocumentsSyncState {
  data object Idle : DocumentsSyncState
  data object Loading : DocumentsSyncState
  data class Success(val syncedAt: String) : DocumentsSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : DocumentsSyncState
}

object DocumentsRoleGuard {
  fun canOpenHub(role: NexRole): Boolean = role != NexRole.PLATFORM_SUPER_ADMIN

  fun effectivePermissions(role: NexRole, server: DocumentPermissions): DocumentPermissions {
    if (role == NexRole.PLATFORM_SUPER_ADMIN) return DocumentPermissions()
    val isHrAdmin = role in setOf(NexRole.HR_ADMIN, NexRole.HR_MANAGER, NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN)
    val isManager = role in setOf(NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER, NexRole.SUPERVISOR)
    return DocumentPermissions(
      isHrAdmin = server.isHrAdmin || isHrAdmin,
      isManager = server.isManager || isManager,
      canVerifyDocs = server.canVerifyDocs || isHrAdmin,
      canManageContracts = server.canManageContracts || isHrAdmin,
      canApproveContracts = server.canApproveContracts || role in setOf(NexRole.HR_ADMIN, NexRole.HR_MANAGER, NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN),
      canManageRetention = server.canManageRetention || isHrAdmin,
      canViewAnalytics = server.canViewAnalytics || isHrAdmin || isManager || role in setOf(NexRole.PAYROLL_ADMIN, NexRole.FINANCE),
    )
  }

  /**
   * Managers never receive sensitive personal HR document records (KTP, KK, NPWP, BPJS, medical).
   * Non-HR callers never receive templates or retention administration lists.
   */
  fun redactSnapshot(role: NexRole, actorEmployeeId: String?, snapshot: DocumentsHubSnapshot): DocumentsHubSnapshot {
    val perms = effectivePermissions(role, snapshot.permissions)
    val safeDocs = when {
      perms.isHrAdmin || perms.canVerifyDocs -> snapshot.documents
      else -> snapshot.documents.filter { it.ownerEmployeeId == null || it.ownerEmployeeId == actorEmployeeId }
    }
    val safeContracts = when {
      perms.isHrAdmin || perms.canManageContracts -> snapshot.contracts
      else -> snapshot.contracts.filter { it.employeeId == actorEmployeeId }
    }
    return snapshot.copy(
      permissions = perms,
      documents = safeDocs,
      contracts = safeContracts,
      templates = if (perms.isHrAdmin) snapshot.templates else emptyList(),
      retentionPolicies = if (perms.isHrAdmin) snapshot.retentionPolicies else emptyList(),
      employees = if (perms.isHrAdmin) snapshot.employees else emptyList(),
    )
  }
}
