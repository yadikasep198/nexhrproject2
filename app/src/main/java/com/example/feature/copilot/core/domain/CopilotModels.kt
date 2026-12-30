package com.example.feature.copilot.core.domain

import com.example.core.model.NexRole

enum class AiProviderType(val label: String) {
  UNCONFIGURED_SERVER_GATEWAY("Gateway Server (Belum Terhubung Provider Eksternal)"),
  GEMINI_SERVER_PROXY("Gemini API via Server Edge Function"),
  OPENAI_COMPATIBLE_SERVER_PROXY("Provider Kompatibel via Server Edge Function"),
}

enum class AiProviderConnectionStatus(val label: String) {
  BLOCKED_NO_CREDENTIALS("BLOCKED — Kredensial & Server Live Belum Tersedia"),
  HEALTHY("Terhubung"),
  DEGRADED("Terbatas / Fallback Aktif"),
}

enum class AiResponseConfidence(val label: String) {
  FACT_GROUNDED("Fakta Terdukung Sumber"),
  PRELIMINARY_INTERPRETATION("Interpretasi Awal (Bukan Keputusan Resmi)"),
  ADVISORY_RECOMMENDATION("Rekomendasi Penasihat"),
  UNVERIFIED_OR_INSUFFICIENT("Belum Terverifikasi / Bukti Tidak Memadai"),
  BLOCKED_SAFETY("Diblokir Kebijakan Keamanan"),
}

enum class AiDocumentClassification(val label: String) {
  PUBLIC_FEATURE_DOC("Dokumentasi Fitur"),
  TENANT_POLICY("Kebijakan Perusahaan"),
  TENANT_SOP("SOP Internal"),
  REGULATORY_KNOWLEDGE("Regulasi Indonesia"),
  WORKFLOW_GUIDE("Panduan Workflow"),
  AUTHORIZED_ANALYTICS("Analitik Teragregasi"),
}

enum class AiFeedbackType(val label: String) {
  HELPFUL("Membantu"),
  NOT_HELPFUL("Kurang Membantu"),
  REPORT_INACCURATE("Laporkan Ketidakakuratan"),
}

enum class AiSafetySeverity {
  LOW,
  MEDIUM,
  HIGH,
  CRITICAL,
}

data class AiCitation(
  val documentId: String,
  val title: String,
  val versionLabel: String,
  val effectiveDateIso: String?,
  val sectionRef: String,
  val verificationStatusLabel: String,
  val internalRoute: String,
  val requiredPermission: String,
  val isVerified: Boolean,
)

data class AiKnowledgeDocument(
  val id: String,
  val tenantId: String?, // null = global verified NexHR documentation or Phase 09A regulation inventory
  val title: String,
  val classification: AiDocumentClassification,
  val versionLabel: String,
  val effectiveDateIso: String,
  val expirationOrReviewDateIso: String?,
  val sectionRef: String,
  val content: String,
  val allowedPermissions: Set<String>,
  val internalRoute: String,
  val verificationStatusLabel: String,
  val isVerified: Boolean = true,
  val isRevoked: Boolean = false,
)

data class AiToolDefinition(
  val name: String,
  val description: String,
  val requiredPermission: String,
  val mutatesData: Boolean = false,
  val requiresUserConfirmation: Boolean = false,
  val allowedParameters: Set<String> = emptySet(),
)

data class AiToolExecutionRecord(
  val id: String,
  val tenantId: String,
  val actorEmployeeId: String,
  val actorRole: NexRole,
  val toolName: String,
  val sanitizedParamsSummary: String,
  val status: String, // ALLOWED, DENIED, VALIDATION_FAILED
  val timestampIso: String,
  val idempotencyKey: String?,
)

data class AiSuggestedNavigation(
  val label: String,
  val targetRoute: String,
  val requiresConfirmation: Boolean = false,
)

data class AiPiiRedactionReport(
  val nikMaskedCount: Int = 0,
  val npwpMaskedCount: Int = 0,
  val bankAccountMaskedCount: Int = 0,
  val phoneMaskedCount: Int = 0,
  val sensitiveFieldsStripped: List<String> = emptyList(),
) {
  val totalMaskedCount: Int
    get() = nikMaskedCount + npwpMaskedCount + bankAccountMaskedCount + phoneMaskedCount
}

data class AiPromptSafetyCheck(
  val isSafe: Boolean,
  val blockedReason: String? = null,
  val detectedCategories: List<String> = emptyList(),
  val severity: AiSafetySeverity = AiSafetySeverity.LOW,
)

data class AiGatewayRequest(
  val tenantId: String,
  val actorEmployeeId: String,
  val actorRole: NexRole,
  val pageContext: CopilotPageContext,
  val sanitizedPrompt: String,
  val minimizedContextSummary: String,
  val retrievedChunksCount: Int,
  val modelName: String,
  val maxTokens: Int,
  val timeoutMs: Long,
)

data class AiGatewayResponse(
  val rawText: String,
  val providerStatus: AiProviderConnectionStatus,
  val providerType: AiProviderType,
  val modelVersion: String,
  val promptTokens: Int,
  val completionTokens: Int,
  val latencyMs: Long,
  val estimatedCostUsd: Double,
  val isGroundedFallback: Boolean = true,
)

data class AiCopilotMessage(
  val id: String,
  val isFromUser: Boolean,
  val content: String,
  val timestampIso: String,
  val dataTimestampIso: String? = null,
  val confidence: AiResponseConfidence? = null,
  val citations: List<AiCitation> = emptyList(),
  val toolsUsed: List<String> = emptyList(),
  val suggestedNavigation: AiSuggestedNavigation? = null,
  val redactionReport: AiPiiRedactionReport? = null,
  val disclaimer: String? = null,
  val limitations: String? = null,
  val providerStatus: AiProviderConnectionStatus? = null,
  val feedback: AiFeedbackType? = null,
  val isError: Boolean = false,
)

data class AiCopilotConversation(
  val id: String,
  val tenantId: String,
  val ownerEmployeeId: String,
  val ownerRole: NexRole,
  val title: String,
  val pageContext: CopilotPageContext,
  val messages: List<AiCopilotMessage>,
  val createdAtIso: String,
  val updatedAtIso: String,
  val retentionDays: Int = 30,
)

data class AiGovernanceSettings(
  val tenantId: String,
  val aiEnabled: Boolean = true,
  val providerType: AiProviderType = AiProviderType.UNCONFIGURED_SERVER_GATEWAY,
  val modelVersion: String = "server-configured-model-pending",
  val apiKeyConfiguredStatus: String = "BLOCKED (Wajib disimpan di Supabase Edge Function Secrets — tidak pernah di APK)",
  val dailyTenantRequestLimit: Int = 500,
  val dailyUserRequestLimit: Int = 40,
  val maxTokensPerRequest: Int = 1200,
  val timeoutMs: Long = 15_000L,
  val conversationRetentionDays: Int = 30,
  val storeMinimalHistoryOnly: Boolean = true,
  val piiMaskingMandatory: Boolean = true,
  val enabledRoles: Set<NexRole> = NexRole.entries.filter { it != NexRole.PLATFORM_SUPER_ADMIN }.toSet(),
  val allowedTools: Set<String> = emptySet(),
  val legalPrivacyReviewStatus: String = "MEMERLUKAN TINJAUAN UU PDP 27/2022 SEBELUM PRODUKSI",
)

data class AiUsageMetrics(
  val tenantId: String,
  val totalRequestsToday: Int,
  val blockedSafetyEventsCount: Int,
  val toolExecutionsCount: Int,
  val totalTokensUsed: Int,
  val avgLatencyMs: Long,
  val estimatedCostUsd: Double,
  val providerConnectionStatus: AiProviderConnectionStatus,
)

data class AiSafetyEvent(
  val id: String,
  val tenantId: String,
  val actorEmployeeId: String,
  val actorRole: NexRole,
  val category: String,
  val severity: AiSafetySeverity,
  val detail: String,
  val timestampIso: String,
)
