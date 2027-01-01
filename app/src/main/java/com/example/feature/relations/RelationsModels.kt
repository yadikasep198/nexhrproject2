package com.example.feature.relations

import com.example.core.model.NexRole

enum class ErPrivacyMode(val label: String, val notice: String) {
  IDENTIFIED("Teridentifikasi", "Identitas pelapor terlihat oleh pihak kasus yang berwenang."),
  CONFIDENTIAL("Rahasia", "Identitas pelapor disimpan terpisah di brankas rahasia dan dibatasi hanya bagi personel berwenang."),
  ANONYMOUS("Anonim", "Identitas tidak disimpan bersama isi laporan; hindari menulis detail yang dapat mengidentifikasi diri sendiri."),
}

enum class ErCaseType(val label: String) {
  COMPLAINT("Keluhan"),
  GRIEVANCE("Pengaduan"),
  DISPUTE("Perselisihan"),
  INDUSTRIAL_RELATIONS("Hubungan Industrial"),
  MISCONDUCT("Pelanggaran Perilaku"),
  HARASSMENT("Pelecehan"),
  DISCRIMINATION("Diskriminasi"),
  VIOLENCE("Kekerasan di Tempat Kerja"),
  POLICY_VIOLATION("Pelanggaran Kebijakan"),
  OTHER("Lainnya"),
}

enum class ErSeverity(val label: String) {
  LOW("Rendah"),
  MEDIUM("Sedang"),
  HIGH("Tinggi"),
  CRITICAL("Kritis"),
}

enum class ErPriority(val label: String) {
  LOW("Rendah"),
  NORMAL("Normal"),
  HIGH("Tinggi"),
  URGENT("Mendesak"),
}

enum class ErCaseStatus(val label: String) {
  DRAFT("Draf"),
  SUBMITTED("Dikirim"),
  RECEIVED("Diterima"),
  UNDER_REVIEW("Ditinjau"),
  INVESTIGATION("Investigasi"),
  MEDIATION("Mediasi"),
  AWAITING_DECISION("Menunggu Keputusan"),
  RESOLVED("Selesai"),
  CLOSED("Ditutup"),
  REJECTED("Ditolak"),
  WITHDRAWN("Ditarik"),
}

enum class ErMediationStatus(val label: String) {
  SCHEDULED("Dijadwalkan"),
  IN_PROGRESS("Berlangsung"),
  AGREEMENT_REACHED("Tercapai Kesepakatan"),
  UNRESOLVED("Belum Sepakat"),
  CANCELLED("Dibatalkan"),
  COMPLETED("Selesai"),
}

enum class ErCapaStatus(val label: String) {
  OPEN("Terbuka"),
  ASSIGNED("Ditugaskan"),
  IN_PROGRESS("Berjalan"),
  PENDING_VERIFICATION("Menunggu Verifikasi"),
  COMPLETED("Selesai"),
  OVERDUE("Terlambat"),
  CANCELLED("Dibatalkan"),
}

enum class ErDisciplinaryDecisionType(val label: String) {
  NO_ACTION("Tanpa Tindakan"),
  VERBAL_COACHING("Pembinaan Lisan"),
  WRITTEN_WARNING_1("SP 1 (Administratif)"),
  WRITTEN_WARNING_2("SP 2 (Administratif)"),
  WRITTEN_WARNING_3("SP 3 (Administratif)"),
  ESCALATE_ADMINISTRATION("Eskalasi Administrasi Resmi"),
}

enum class ErPolicySourceType(val label: String) {
  STATUTORY_REF("Peraturan Perundang-undangan"),
  COMPANY_REGULATION("Peraturan Perusahaan"),
  PKB("PKB"),
  EMPLOYMENT_CONTRACT("Kontrak Kerja"),
  INTERNAL_SOP("SOP Internal"),
}

data class ErOptionItem(val id: String = "", val name: String = "")

data class ErTenantSettings(
  val allowIdentifiedReporting: Boolean = true,
  val allowConfidentialReporting: Boolean = true,
  val allowAnonymousReporting: Boolean = false,
  val minAggregationThreshold: Int = 5,
  val signedUrlTtlSeconds: Int = 120,
  val defaultSlaDays: Int = 14,
  val autoDisciplinaryBlocked: Boolean = true,
)

data class ErPermissions(
  val isHrAdmin: Boolean = false,
  val canViewConfidentialVault: Boolean = false,
  val canManageCases: Boolean = false,
  val canInvestigate: Boolean = false,
  val canMediate: Boolean = false,
  val canManageDisciplinary: Boolean = false,
  val canViewAnalytics: Boolean = false,
)

data class ErCaseCategory(
  val id: String,
  val code: String,
  val name: String,
  val defaultSeverity: ErSeverity = ErSeverity.MEDIUM,
  val requiresWhistleblowerProtection: Boolean = false,
)

data class ErCaseItem(
  val id: String,
  val caseNumber: String,
  val categoryCode: String,
  val caseType: ErCaseType = ErCaseType.COMPLAINT,
  val privacyMode: ErPrivacyMode = ErPrivacyMode.CONFIDENTIAL,
  val severity: ErSeverity = ErSeverity.MEDIUM,
  val priority: ErPriority = ErPriority.NORMAL,
  val status: ErCaseStatus = ErCaseStatus.SUBMITTED,
  val workflowStage: String = "INITIAL_ASSESSMENT",
  val title: String,
  val summary: String,
  val isWhistleblower: Boolean = false,
  val retaliationConcern: Boolean = false,
  val dueDate: String? = null,
  val decisionSummary: String = "",
  val resolutionFeedback: String = "",
  val reporterDisplay: String = "Dilindungi (Rahasia)",
  val createdAt: String = "",
)

data class ErInvestigationItem(
  val id: String,
  val caseId: String,
  val scope: String,
  val allegationSummary: String,
  val status: String,
  val conclusionSummary: String = "",
  val createdAt: String = "",
)

data class ErFindingItem(
  val id: String,
  val investigationId: String,
  val caseId: String,
  val parentFindingId: String? = null,
  val revisionNo: Int = 1,
  val findingSummary: String,
  val determinationStatus: String = "UNVERIFIED",
  val isFinalized: Boolean = false,
  val revisionReason: String = "",
)

data class ErEvidenceItem(
  val id: String,
  val caseId: String,
  val originalFilename: String,
  val description: String = "",
  val category: String = "SUPPORTING",
  val mimeType: String,
  val fileSizeBytes: Long,
  val versionNo: Int = 1,
  val createdAt: String = "",
)

data class ErMediationItem(
  val id: String,
  val caseId: String,
  val scheduledAt: String,
  val status: ErMediationStatus = ErMediationStatus.SCHEDULED,
  val sessionNotes: String = "",
  val isInternalOnly: Boolean = true,
)

data class ErDisciplinaryCaseItem(
  val id: String,
  val caseId: String,
  val employeeId: String,
  val allegationSummary: String,
  val policyReferenceText: String = "",
  val findingSummary: String = "",
  val recommendationSummary: String = "",
  val status: String = "ALLEGATION_RECORDED",
  val autoActionBlocked: Boolean = true,
  val payrollImpactBlocked: Boolean = true,
)

data class ErCapaItem(
  val id: String,
  val caseId: String,
  val kind: String = "CORRECTIVE",
  val title: String,
  val description: String = "",
  val status: ErCapaStatus = ErCapaStatus.OPEN,
  val dueDate: String? = null,
  val effectivenessNote: String = "",
)

data class ErPolicyLinkItem(
  val id: String,
  val caseId: String,
  val regulatoryReferenceId: String? = null,
  val sourceType: ErPolicySourceType = ErPolicySourceType.COMPANY_REGULATION,
  val referenceTitle: String,
  val clauseNote: String = "",
  val sourceUrl: String = "",
  val isLegalAdvice: Boolean = false,
)

data class ErRegulatoryRefItem(
  val id: String,
  val code: String,
  val title: String,
  val sourceTier: String,
  val effectiveDate: String,
  val version: String,
)

data class ErCommunicationItem(
  val id: String,
  val caseId: String,
  val senderRoleLabel: String,
  val messageBody: String,
  val isConfidentialInternal: Boolean = false,
  val createdAt: String = "",
)

data class ErAnalyticsSummary(
  val totalCases: Int = 0,
  val openCases: Int = 0,
  val closedCases: Int = 0,
  val overdueCases: Int = 0,
  val minAggregationThreshold: Int = 5,
  val suppressed: Boolean = false,
  val bySeverity: Map<String, Int> = emptyMap(),
  val byCategory: Map<String, Int> = emptyMap(),
  val privacyNotice: String = "",
)

data class ErAnalyticsFilter(
  val departmentId: String? = null,
  val branchId: String? = null,
  val severity: ErSeverity? = null,
) {
  val hasActiveFilter: Boolean
    get() = !departmentId.isNullOrBlank() || !branchId.isNullOrBlank() || severity != null
}

data class ErHubSnapshot(
  val syncedAt: String = "",
  val settings: ErTenantSettings = ErTenantSettings(),
  val permissions: ErPermissions = ErPermissions(),
  val cases: List<ErCaseItem> = emptyList(),
  val categories: List<ErCaseCategory> = emptyList(),
  val investigations: List<ErInvestigationItem> = emptyList(),
  val findings: List<ErFindingItem> = emptyList(),
  val evidenceItems: List<ErEvidenceItem> = emptyList(),
  val mediationSessions: List<ErMediationItem> = emptyList(),
  val disciplinaryCases: List<ErDisciplinaryCaseItem> = emptyList(),
  val correctiveActions: List<ErCapaItem> = emptyList(),
  val preventiveActions: List<ErCapaItem> = emptyList(),
  val policyLinks: List<ErPolicyLinkItem> = emptyList(),
  val regulatoryReferences: List<ErRegulatoryRefItem> = emptyList(),
  val communications: List<ErCommunicationItem> = emptyList(),
  val departments: List<ErOptionItem> = emptyList(),
  val branches: List<ErOptionItem> = emptyList(),
  val employees: List<ErOptionItem> = emptyList(),
  val analytics: ErAnalyticsSummary = ErAnalyticsSummary(),
)

sealed interface ErSyncState {
  data object Idle : ErSyncState
  data object Loading : ErSyncState
  data class Success(val syncedAt: String) : ErSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : ErSyncState
}

object ErRoleGuard {
  fun canOpenHub(role: NexRole): Boolean = role != NexRole.PLATFORM_SUPER_ADMIN

  fun effectivePermissions(role: NexRole, server: ErPermissions): ErPermissions {
    if (role == NexRole.PLATFORM_SUPER_ADMIN) return ErPermissions()
    val isHrAdmin = role in setOf(NexRole.HR_ADMIN, NexRole.HR_MANAGER, NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN)
    return ErPermissions(
      isHrAdmin = server.isHrAdmin || isHrAdmin,
      canViewConfidentialVault = server.canViewConfidentialVault || isHrAdmin,
      canManageCases = server.canManageCases || isHrAdmin,
      canInvestigate = server.canInvestigate || isHrAdmin,
      canMediate = server.canMediate || isHrAdmin,
      canManageDisciplinary = server.canManageDisciplinary || isHrAdmin,
      canViewAnalytics = server.canViewAnalytics || isHrAdmin,
    )
  }

  fun redactSnapshot(role: NexRole, snapshot: ErHubSnapshot): ErHubSnapshot {
    val perms = effectivePermissions(role, snapshot.permissions)
    val safeCases = if (perms.canViewConfidentialVault) {
      snapshot.cases
    } else {
      snapshot.cases.map { c ->
        when (c.privacyMode) {
          ErPrivacyMode.ANONYMOUS -> c.copy(reporterDisplay = "Anonim")
          ErPrivacyMode.CONFIDENTIAL -> c.copy(reporterDisplay = "Dilindungi (Rahasia)")
          ErPrivacyMode.IDENTIFIED -> c
        }
      }
    }
    val safeDisciplinary = if (perms.canManageDisciplinary) snapshot.disciplinaryCases else emptyList()
    val safeComms = if (perms.canManageCases || perms.canInvestigate) {
      snapshot.communications
    } else {
      snapshot.communications.filterNot { it.isConfidentialInternal }
    }
    val safeAnalytics = if (perms.canViewAnalytics) {
      snapshot.analytics
    } else {
      ErAnalyticsSummary(
        minAggregationThreshold = snapshot.settings.minAggregationThreshold,
        suppressed = true,
        privacyNotice = "Akses analitik kasus hanya tersedia bagi HR atau personel berwenang.",
      )
    }
    return snapshot.copy(
      permissions = perms,
      cases = safeCases,
      disciplinaryCases = safeDisciplinary,
      communications = safeComms,
      analytics = safeAnalytics,
    )
  }
}
