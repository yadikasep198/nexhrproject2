package com.example.feature.tenant.support.domain

import com.example.feature.tenant.core.domain.TenantContext

interface OnboardingSupportRepository {
  suspend fun loadSnapshot(
    context: TenantContext,
    kbQuery: String = "",
    kbCategory: KbCategory? = null,
  ): Result<OnboardingSupportSnapshot>

  suspend fun toggleOnboardingStage(
    context: TenantContext,
    stage: CustomerOnboardingStage,
    completed: Boolean,
  ): Result<OnboardingSupportSnapshot>

  suspend fun saveWizardDraft(
    context: TenantContext,
    draft: SetupWizardDraft,
  ): Result<SetupWizardDraft>

  suspend fun publishWizardDraft(
    context: TenantContext,
    expectedRevision: Int,
  ): Result<SetupWizardDraft>

  suspend fun applyIndustryTemplateSelective(
    context: TenantContext,
    template: IndustryTemplateType,
    selectedDepartments: List<String>,
  ): Result<List<String>>

  suspend fun updateTaskStatus(
    context: TenantContext,
    taskId: String,
    status: OnboardingTaskStatus,
    note: String = "",
  ): Result<TenantOnboardingTask>

  suspend fun runEmployeeCsvImport(
    context: TenantContext,
    filename: String,
    sourceSystemLabel: String,
    csvContent: String,
    mapping: ImportColumnMapping = ImportColumnMapping(),
    idempotencyKey: String,
  ): Result<DataImportJob>

  suspend fun retryFailedImportJob(
    context: TenantContext,
    jobId: String,
    correctedCsvContent: String,
    idempotencyKey: String,
  ): Result<DataImportJob>

  suspend fun submitKbFeedback(
    context: TenantContext,
    articleId: String,
    isHelpful: Boolean,
  ): Result<KbArticle>

  suspend fun createSupportTicket(
    context: TenantContext,
    category: String,
    subject: String,
    description: String,
    priority: TicketPriority,
    idempotencyKey: String,
  ): Result<SupportTicket>

  suspend fun replyToTicketAsCustomer(
    context: TenantContext,
    ticketId: String,
    body: String,
  ): Result<SupportTicket>

  suspend fun transitionTicketAsCustomer(
    context: TenantContext,
    ticketId: String,
    targetStatus: SupportTicketStatus,
    expectedRevision: Int,
    reason: String,
  ): Result<SupportTicket>

  suspend fun submitCustomerFeedback(
    context: TenantContext,
    category: FeedbackCategory,
    relatedEntityId: String?,
    rating: Int?,
    writtenFeedback: String,
  ): Result<CustomerFeedbackItem>

  /** Internal NexHR platform method — MUST reject tenant callers. */
  suspend fun addInternalSupportNote(
    isInternalSupportActor: Boolean,
    tenantId: String,
    ticketId: String,
    noteBody: String,
  ): Result<SupportTicketMessage>

  /** Internal NexHR platform method — MUST reject tenant callers. */
  suspend fun publishKbArticle(
    isInternalSupportActor: Boolean,
    articleId: String,
  ): Result<KbArticle>

  /** Internal NexHR platform method — MUST reject tenant callers. */
  suspend fun loadInternalCustomerSuccessProfile(
    isInternalSupportActor: Boolean,
    tenantId: String,
  ): Result<CustomerSuccessProfile>
}
