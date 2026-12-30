package com.example.feature.experience.core.domain

interface ExperienceRepository {
  suspend fun loadHub(context: ExperienceContext, localHour24: Int = 9): Result<ExperienceHubBundle>

  suspend fun toggleTaskCompleted(context: ExperienceContext, taskId: String): Result<PersonalTaskItem>

  suspend fun saveFormDraft(
    context: ExperienceContext,
    category: SelfServiceCategory,
    values: Map<String, String>,
    attachmentName: String?,
  ): Result<FormDraft>

  suspend fun submitSelfServiceForm(
    context: ExperienceContext,
    category: SelfServiceCategory,
    values: Map<String, String>,
    attachmentName: String?,
  ): Result<SelfServiceSubmission>

  suspend fun cancelSubmission(context: ExperienceContext, submissionId: String): Result<SelfServiceSubmission>

  suspend fun search(
    context: ExperienceContext,
    query: String,
    category: SearchScopeCategory,
    page: Int = 0,
  ): Result<List<SearchResultItem>>

  suspend fun updateNotificationPreference(
    context: ExperienceContext,
    updated: SmartNotificationPreference,
  ): Result<SmartNotificationPreference>

  suspend fun markReminderRead(context: ExperienceContext, reminderId: String): Result<ProactiveReminderItem>

  suspend fun retryFailedReminder(context: ExperienceContext, reminderId: String): Result<ProactiveReminderItem>

  suspend fun logDocumentAccess(
    context: ExperienceContext,
    documentId: String,
    action: String,
  ): Result<DocumentAccessAudit>

  suspend fun toggleJourneyMilestone(context: ExperienceContext, milestoneId: String): Result<JourneyMilestoneItem>

  suspend fun syncOfflineQueue(context: ExperienceContext): Result<ConnectivitySyncState>
}
