package com.example.feature.copilot.core.domain

data class CopilotHubBundle(
  val activeConversation: AiCopilotConversation?,
  val conversations: List<AiCopilotConversation>,
  val suggestedPrompts: List<String>,
  val visibleDocuments: List<AiKnowledgeDocument>,
  val governance: AiGovernanceSettings?,
  val usageMetrics: AiUsageMetrics?,
  val safetyEvents: List<AiSafetyEvent>,
  val toolLogs: List<AiToolExecutionRecord>,
)

interface CopilotRepository {
  suspend fun loadHub(context: CopilotContext): Result<CopilotHubBundle>

  suspend fun createConversation(
    context: CopilotContext,
    title: String? = null,
  ): Result<AiCopilotConversation>

  suspend fun sendMessage(
    context: CopilotContext,
    conversationId: String?,
    prompt: String,
  ): Result<AiCopilotConversation>

  suspend fun submitFeedback(
    context: CopilotContext,
    conversationId: String,
    messageId: String,
    feedback: AiFeedbackType,
  ): Result<Unit>

  suspend fun clearConversation(
    context: CopilotContext,
    conversationId: String,
  ): Result<Unit>

  suspend fun deleteConversation(
    context: CopilotContext,
    conversationId: String,
  ): Result<Unit>

  suspend fun updateGovernanceSettings(
    context: CopilotContext,
    aiEnabled: Boolean,
    retentionDays: Int,
  ): Result<AiGovernanceSettings>
}
