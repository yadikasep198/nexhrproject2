package com.example.feature.experience.core.data

import com.example.core.model.NexRole
import com.example.feature.experience.core.domain.*
import com.example.feature.workflow.core.data.PreviewWorkflowRepository
import com.example.feature.workflow.core.domain.ConditionField
import com.example.feature.workflow.core.domain.WorkflowActionType
import com.example.feature.workflow.core.domain.WorkflowContext
import com.example.feature.workflow.core.domain.WorkflowInstanceStatus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PreviewExperienceRepository(
  private val primaryTenantId: String = ExperiencePreviewSeeds.TENANT_ID,
  private val workflowRepo: PreviewWorkflowRepository = PreviewWorkflowRepository(),
) : ExperienceRepository {

  private val mutex = Mutex()
  private var seq = 200
  private val formSchemas = ExperiencePreviewSeeds.buildFormSchemas()
  private val faqs = ExperiencePreviewSeeds.buildFaqs(primaryTenantId)
  private val searchCorpus = ExperiencePreviewSeeds.buildInitialSearchCorpus(primaryTenantId)

  private val tasks =
    mutableListOf(
      PersonalTaskItem("tsk-1", primaryTenantId, "emp-preview-0142", "Check-in Shift Pagi (08:00 WIB)", "Catat kehadiran di Jakarta HQ melalui tombol Check-in Beranda.", "Hari ini, 08:00 WIB", TaskPriority.URGENT, TaskStatus.TODO, ExperienceRouteTarget.ATTENDANCE),
      PersonalTaskItem("tsk-2", primaryTenantId, "emp-preview-0142", "Perbarui NPWP / BPJS Sebelum 14 Jan", "Dokumen administrasi terdeteksi mendekati tanggal tinjau.", "18 hari lagi", TaskPriority.IMPORTANT, TaskStatus.TODO, ExperienceRouteTarget.DOCUMENTS, isMandatoryPolicy = true),
      PersonalTaskItem("tsk-3", primaryTenantId, "emp-preview-0142", "Baca Panduan Slip Gaji TER 09B", "Pahami komponen potongan BPJS dan PPh 21 periode Desember.", "Minggu ini", TaskPriority.ROUTINE, TaskStatus.COMPLETED, ExperienceRouteTarget.PAYSLIP),
    )

  private val drafts = mutableListOf<FormDraft>()
  private val submissions =
    mutableListOf(
      SelfServiceSubmission("sub-seed-1", primaryTenantId, "emp-preview-0142", "Budi Santoso", SelfServiceCategory.LEAVE_REQUEST, "Pengajuan Cuti Tahunan (2 Hari)", "Cuti keluarga akhir tahun • Terhubung Workflow 09D", mapOf("leave_type" to "Cuti Tahunan", "duration_days" to "2"), null, SelfServiceSubmissionStatus.IN_APPROVAL, "wfi-1001", "2026-12-24T09:10:00Z", canCancel = true),
      SelfServiceSubmission("sub-other-999", ExperiencePreviewSeeds.OTHER_TENANT_ID, "emp-other-1", "Karyawan Tenant Lain", SelfServiceCategory.LEAVE_REQUEST, "Cuti Rahasia Tenant Lain", "Terisolasi lintas tenant", emptyMap(), null, SelfServiceSubmissionStatus.SUBMITTED, null, "2026-12-24T09:10:00Z", canCancel = false),
    )
  private val offlineQueuedIds = mutableListOf<String>()
  private val preferencesByEmployee = mutableMapOf<String, SmartNotificationPreference>()
  private val reminders = ExperiencePreviewSeeds.buildSeedNotifications(primaryTenantId).toMutableList()
  private val notificationAudit =
    mutableListOf(
      NotificationAuditRecord("naud-1", primaryTenantId, "rem-2", "DELIVERED_MANDATORY", "Pengingat dokumen wajib kebijakan dikirim tanpa penundaan jam tenang.", "2026-12-27T08:00:00+07:00"),
    )
  private val documents = ExperiencePreviewSeeds.buildDocumentChecklist(primaryTenantId).toMutableList()
  private val documentAudits =
    mutableListOf(
      DocumentAccessAudit("daud-1", primaryTenantId, "doc-chk-2", "emp-preview-0142", "Budi Santoso", "VIEW_METADATA", "2026-12-26T14:20:00Z"),
    )
  private val journeyMilestones = ExperiencePreviewSeeds.buildJourneyMilestones(primaryTenantId).toMutableList()
  private val searchHistoryByUser = mutableMapOf<String, MutableList<String>>()
  private var lastSyncedLabel = "Baru saja (Sinkronisasi pratinjau)"
  private var searchAttempts = 12
  private var searchHits = 11

  private fun prefsFor(context: ExperienceContext): SmartNotificationPreference =
    preferencesByEmployee.getOrPut("${context.tenantId}:${context.actorEmployeeId}") {
      SmartNotificationPreference(tenantId = context.tenantId, employeeId = context.actorEmployeeId)
    }

  override suspend fun loadHub(context: ExperienceContext, localHour24: Int): Result<ExperienceHubBundle> = mutex.withLock {
    if (!context.canAccessExperience) {
      return Result.failure(SecurityException("Akses ditolak: ${context.role.displayName} tidak diizinkan mengakses Employee Experience Android."))
    }

    val workflowHub =
      workflowRepo.loadHub(
        WorkflowContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.departmentId),
        statusFilter = WorkflowInstanceStatus.PENDING,
      ).getOrNull()
    val pendingWfCount = workflowHub?.instances?.size ?: 0

    val mySubmissions = submissions.filter { it.tenantId == context.tenantId && (it.requesterEmployeeId == context.actorEmployeeId || context.canSearchOrgWide) }
    val myDocs = documents.filter { it.tenantId == context.tenantId && (it.ownerEmployeeId == context.actorEmployeeId || context.hasPermission(ExperiencePermissions.DOCUMENTS_HR_AUDIT)) }
    val expiringDocs = myDocs.count { it.verificationStatus == DocumentVerificationStatus.EXPIRING_SOON || it.verificationStatus == DocumentVerificationStatus.EXPIRED }
    val myNotifs =
      reminders.filter { r ->
        r.tenantId == context.tenantId &&
          (context.role in r.targetRoles || r.recipientEmployeeId == context.actorEmployeeId)
      }

    val focusCards =
      ExperienceEngine.buildPersonalizedDailyFocus(
        context = context,
        openSubmissionsCount = mySubmissions.count { it.status == SelfServiceSubmissionStatus.IN_APPROVAL || it.status == SelfServiceSubmissionStatus.SUBMITTED },
        expiringDocsCount = expiringDocs,
        pendingWorkflowApprovals = pendingWfCount,
        unreadAlertsCount = myNotifs.count { !it.isRead },
      )

    val myTasks = tasks.filter { it.tenantId == context.tenantId && (it.ownerEmployeeId == context.actorEmployeeId || context.role != NexRole.EMPLOYEE) }
    val myDrafts = drafts.filter { it.tenantId == context.tenantId && it.ownerEmployeeId == context.actorEmployeeId }
    val analytics =
      if (context.canViewAnalytics) {
        val completedTasks = myTasks.count { it.status == TaskStatus.COMPLETED }
        val taskRate = if (myTasks.isEmpty()) 100.0 else (completedTasks.toDouble() / myTasks.size) * 100.0
        val readNotif = myNotifs.count { it.isRead }
        val notifEngage = if (myNotifs.isEmpty()) 0.0 else (readNotif.toDouble() / myNotifs.size) * 100.0
        ExperienceAnalyticsMetrics(
          tenantId = context.tenantId,
          selfServiceAdoptionPercent = 82.5,
          taskCompletionRatePercent = taskRate,
          formAbandonmentRatePercent = if (myDrafts.isEmpty() && mySubmissions.isEmpty()) 0.0 else (myDrafts.size.toDouble() / (myDrafts.size + mySubmissions.size).coerceAtLeast(1)) * 100.0,
          avgCompletionMinutes = 3.2,
          searchSuccessRatePercent = (searchHits.toDouble() / searchAttempts.coerceAtLeast(1)) * 100.0,
          faqResolutionRatePercent = 76.0,
          notificationEngagementPercent = notifEngage,
          hrTicketCount = mySubmissions.count { it.category == SelfServiceCategory.HR_INQUIRY },
          repeatedSupportCount = 1,
          methodologyNote = "Agregat tingkat tenant tanpa pemantauan individu; dihitung dari status penyelesaian tugas, submit formulir, dan interaksi pencarian.",
        )
      } else null

    Result.success(
      ExperienceHubBundle(
        context = context,
        focusCards = focusCards,
        tasks = myTasks,
        formSchemas = formSchemas,
        drafts = myDrafts,
        submissions = mySubmissions,
        faqs = faqs.filter { it.tenantId == context.tenantId },
        notifications = myNotifs,
        notificationPreference = prefsFor(context),
        notificationAudit = notificationAudit.filter { it.tenantId == context.tenantId },
        documents = myDocs,
        documentAudits = documentAudits.filter { it.tenantId == context.tenantId },
        journeyMilestones = journeyMilestones.filter { it.tenantId == context.tenantId },
        searchHistory = searchHistoryByUser["${context.tenantId}:${context.actorEmployeeId}"].orEmpty(),
        connectivity =
          ConnectivitySyncState(
            isOnline = context.isOnline,
            lastSyncedLabel = if (context.isOnline) lastSyncedLabel else "Mode Offline • Menampilkan data cache terakhir",
            queuedActionsCount = offlineQueuedIds.size,
          ),
        analytics = analytics,
      ),
    )
  }

  override suspend fun toggleTaskCompleted(context: ExperienceContext, taskId: String): Result<PersonalTaskItem> = mutex.withLock {
    if (!context.canAccessExperience) return Result.failure(SecurityException("Akses ditolak."))
    val idx = tasks.indexOfFirst { it.id == taskId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Tugas tidak ditemukan atau lintas tenant."))
    val cur = tasks[idx]
    if (cur.ownerEmployeeId != context.actorEmployeeId && !context.canSearchOrgWide) {
      return Result.failure(SecurityException("Hanya pemilik tugas atau HR berwenang yang dapat mengubah status tugas ini."))
    }
    val nextStatus = if (cur.status == TaskStatus.COMPLETED) TaskStatus.TODO else TaskStatus.COMPLETED
    val updated = cur.copy(status = nextStatus)
    tasks[idx] = updated
    return Result.success(updated)
  }

  override suspend fun saveFormDraft(
    context: ExperienceContext,
    category: SelfServiceCategory,
    values: Map<String, String>,
    attachmentName: String?,
  ): Result<FormDraft> = mutex.withLock {
    if (!context.hasPermission(ExperiencePermissions.SELF_SERVICE_USE)) {
      return Result.failure(SecurityException("Tidak memiliki izin menyimpan draf layanan mandiri."))
    }
    drafts.removeAll { it.tenantId == context.tenantId && it.ownerEmployeeId == context.actorEmployeeId && it.category == category }
    val draft =
      FormDraft(
        draftId = "dft-${++seq}",
        tenantId = context.tenantId,
        ownerEmployeeId = context.actorEmployeeId,
        category = category,
        values = values,
        attachmentName = attachmentName,
        savedAtIso = "2026-12-27T09:15:00Z",
      )
    drafts.add(0, draft)
    return Result.success(draft)
  }

  override suspend fun submitSelfServiceForm(
    context: ExperienceContext,
    category: SelfServiceCategory,
    values: Map<String, String>,
    attachmentName: String?,
  ): Result<SelfServiceSubmission> = mutex.withLock {
    if (!context.hasPermission(ExperiencePermissions.SELF_SERVICE_USE)) {
      return Result.failure(SecurityException("Tidak memiliki izin mengirim formulir."))
    }
    val schema = formSchemas.first { it.category == category }
    val errors = ExperienceEngine.validateFormValues(schema, values, attachmentName)
    if (errors.isNotEmpty()) {
      return Result.failure(IllegalArgumentException(errors.values.first()))
    }
    if (!context.isOnline && !schema.allowsOfflineQueue) {
      return Result.failure(IllegalStateException("${category.label} memerlukan koneksi server untuk validasi & persetujuan Workflow (tidak diizinkan offline)."))
    }

    val status =
      when {
        !context.isOnline && schema.allowsOfflineQueue -> SelfServiceSubmissionStatus.QUEUED_OFFLINE
        category.requiresApprovalWorkflow -> SelfServiceSubmissionStatus.IN_APPROVAL
        else -> SelfServiceSubmissionStatus.SUBMITTED
      }

    val subId = "sub-${++seq}"
    val title = "${category.label} • ${values.values.firstOrNull().orEmpty().ifBlank { context.actorName }}"
    val wfCode =
      when (category) {
        SelfServiceCategory.LEAVE_REQUEST -> "WF_LEAVE_ANNUAL"
        SelfServiceCategory.ATTENDANCE_CORRECTION -> "WF_ATTENDANCE_CORRECTION"
        SelfServiceCategory.OVERTIME_REQUEST -> "WF_OVERTIME"
        SelfServiceCategory.REIMBURSEMENT -> "WF_REIMBURSEMENT"
        SelfServiceCategory.PERSONAL_DATA_CHANGE -> "WF_EMPLOYEE_DATA_CHANGE"
        SelfServiceCategory.DOCUMENT_REQUEST -> "WF_DOCUMENT_REQUEST"
        SelfServiceCategory.HR_INQUIRY -> null
      }
    val startedWorkflowId =
      if (category.requiresApprovalWorkflow && context.isOnline && wfCode != null) {
        val wfAttrs = buildMap {
          putAll(values)
          values["duration_days"]?.let { put(ConditionField.LEAVE_DURATION_DAYS.key, it) }
        }
        workflowRepo.startInstance(
          context = WorkflowContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.departmentId, context.branchId),
          definitionCode = wfCode,
          businessTransactionId = subId,
          businessSummary = title,
          attributes = wfAttrs,
          idempotencyKey = "exp-$subId",
        ).getOrNull()?.id ?: "wfi-$seq"
      } else null

    val sub =
      SelfServiceSubmission(
        id = subId,
        tenantId = context.tenantId,
        requesterEmployeeId = context.actorEmployeeId,
        requesterName = context.actorName,
        category = category,
        title = title,
        summary = values["reason"] ?: "Pengajuan melalui Smart Self-Service",
        fieldValues = values,
        attachmentName = attachmentName,
        status = status,
        workflowInstanceId = startedWorkflowId,
        submittedAtIso = "2026-12-27T09:20:00Z",
        canCancel = true,
      )
    submissions.add(0, sub)
    drafts.removeAll { it.tenantId == context.tenantId && it.ownerEmployeeId == context.actorEmployeeId && it.category == category }
    if (status == SelfServiceSubmissionStatus.QUEUED_OFFLINE) {
      offlineQueuedIds += subId
    }
    return Result.success(sub)
  }

  override suspend fun cancelSubmission(context: ExperienceContext, submissionId: String): Result<SelfServiceSubmission> = mutex.withLock {
    val idx = submissions.indexOfFirst { it.id == submissionId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Pengajuan tidak ditemukan atau lintas tenant."))
    val cur = submissions[idx]
    if (cur.requesterEmployeeId != context.actorEmployeeId && !context.hasPermission(ExperiencePermissions.JOURNEY_HR_MANAGE)) {
      return Result.failure(SecurityException("Hanya pengaju asli atau HR berwenang yang dapat membatalkan pengajuan."))
    }
    if (!cur.canCancel || cur.status == SelfServiceSubmissionStatus.APPROVED || cur.status == SelfServiceSubmissionStatus.CANCELLED) {
      return Result.failure(IllegalStateException("Status ${cur.status.label} tidak dapat dibatalkan."))
    }
    cur.workflowInstanceId?.let { wfId ->
      workflowRepo.performAction(
        context = WorkflowContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.departmentId, context.branchId),
        instanceId = wfId,
        action = WorkflowActionType.WITHDRAW,
        comment = "Dibatalkan melalui Smart Self-Service",
        idempotencyKey = "exp-withdraw-$submissionId",
        expectedRevision = 1,
      )
    }
    val updated = cur.copy(status = SelfServiceSubmissionStatus.CANCELLED, canCancel = false)
    submissions[idx] = updated
    offlineQueuedIds.remove(submissionId)
    return Result.success(updated)
  }

  override suspend fun search(
    context: ExperienceContext,
    query: String,
    category: SearchScopeCategory,
    page: Int,
  ): Result<List<SearchResultItem>> = mutex.withLock {
    if (!context.hasPermission(ExperiencePermissions.SEARCH_USE)) {
      return Result.failure(SecurityException("Akses pencarian ditolak."))
    }
    val dynamicDocsAndSubs =
      submissions.filter { it.tenantId == context.tenantId }.map { s ->
        SearchResultItem(
          id = "srch-${s.id}",
          tenantId = s.tenantId,
          category = SearchScopeCategory.SUBMISSION,
          title = s.title,
          snippet = "${s.summary} (Status: ${s.status.label})",
          highlightedMatch = "",
          relevanceScore = 72,
          routeTarget = ExperienceRouteTarget.SELF_SERVICE_FORM,
          requiredPermission = ExperiencePermissions.SELF_SERVICE_USE,
          ownerEmployeeId = s.requesterEmployeeId,
        )
      }
    val results = ExperienceEngine.searchAuthorized(query, category, context, searchCorpus + dynamicDocsAndSubs, page)
    if (query.trim().length >= 2) {
      searchAttempts++
      if (results.isNotEmpty()) searchHits++
      val hist = searchHistoryByUser.getOrPut("${context.tenantId}:${context.actorEmployeeId}") { mutableListOf() }
      hist.remove(query.trim())
      hist.add(0, query.trim())
      if (hist.size > 6) hist.removeAt(hist.lastIndex)
    }
    return Result.success(results)
  }

  override suspend fun updateNotificationPreference(
    context: ExperienceContext,
    updated: SmartNotificationPreference,
  ): Result<SmartNotificationPreference> = mutex.withLock {
    if (!context.hasPermission(ExperiencePermissions.NOTIFICATIONS_MANAGE)) {
      return Result.failure(SecurityException("Tidak berwenang mengubah preferensi notifikasi."))
    }
    // Mandatory policy notices remain locked even if frontend attempts to set false
    val enforced = updated.copy(
      tenantId = context.tenantId,
      employeeId = context.actorEmployeeId,
      mandatoryComplianceLocked = true,
    )
    preferencesByEmployee["${context.tenantId}:${context.actorEmployeeId}"] = enforced
    notificationAudit.add(
      0,
      NotificationAuditRecord(
        id = "naud-${++seq}",
        tenantId = context.tenantId,
        reminderId = "pref-${context.actorEmployeeId}",
        action = "PREFERENCE_UPDATED",
        detail = "QuietHours=${enforced.quietHoursEnabled} (${enforced.quietHoursStartHour}:00-${enforced.quietHoursEndHour}:00), WajibKebijakan=Terkunci",
        timestampIso = "2026-12-27T09:30:00Z",
      ),
    )
    return Result.success(enforced)
  }

  override suspend fun markReminderRead(context: ExperienceContext, reminderId: String): Result<ProactiveReminderItem> = mutex.withLock {
    val idx = reminders.indexOfFirst { it.id == reminderId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Pengingat tidak ditemukan."))
    val cur = reminders[idx]
    if (cur.recipientEmployeeId != context.actorEmployeeId && context.role !in cur.targetRoles) {
      return Result.failure(SecurityException("Anda tidak berwenang mengubah status pengingat pengguna lain."))
    }
    val updated = cur.copy(isRead = true)
    reminders[idx] = updated
    return Result.success(updated)
  }

  override suspend fun retryFailedReminder(context: ExperienceContext, reminderId: String): Result<ProactiveReminderItem> = mutex.withLock {
    val idx = reminders.indexOfFirst { it.id == reminderId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Pengingat tidak ditemukan."))
    val cur = reminders[idx]
    val updated = cur.copy(deliveryState = DeliveryState.DELIVERED, retryCount = cur.retryCount + 1)
    reminders[idx] = updated
    notificationAudit.add(
      0,
      NotificationAuditRecord("naud-${++seq}", context.tenantId, reminderId, "RETRY_DELIVERED", "Percobaan ulang ke-${updated.retryCount} berhasil.", "2026-12-27T09:35:00Z"),
    )
    return Result.success(updated)
  }

  override suspend fun logDocumentAccess(
    context: ExperienceContext,
    documentId: String,
    action: String,
  ): Result<DocumentAccessAudit> = mutex.withLock {
    val doc = documents.firstOrNull { it.id == documentId && it.tenantId == context.tenantId }
      ?: return Result.failure(NoSuchElementException("Dokumen tidak ditemukan atau lintas tenant."))
    if (doc.ownerEmployeeId != context.actorEmployeeId && !context.hasPermission(ExperiencePermissions.DOCUMENTS_HR_AUDIT)) {
      return Result.failure(SecurityException("Akses ditolak: dokumen pribadi dilindungi kepemilikan private bucket."))
    }
    val audit = DocumentAccessAudit("daud-${++seq}", context.tenantId, documentId, context.actorEmployeeId, context.actorName, action, "2026-12-27T09:40:00Z")
    documentAudits.add(0, audit)
    return Result.success(audit)
  }

  override suspend fun toggleJourneyMilestone(context: ExperienceContext, milestoneId: String): Result<JourneyMilestoneItem> = mutex.withLock {
    val idx = journeyMilestones.indexOfFirst { it.id == milestoneId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Milestone tidak ditemukan."))
    val cur = journeyMilestones[idx]
    if (cur.stage == JourneyStage.OFFBOARDING && !context.hasPermission(ExperiencePermissions.JOURNEY_HR_MANAGE) && cur.employeeId != context.actorEmployeeId) {
      return Result.failure(SecurityException("Akses milestone offboarding dibatasi."))
    }
    val updated = cur.copy(isCompleted = !cur.isCompleted)
    journeyMilestones[idx] = updated
    return Result.success(updated)
  }

  override suspend fun syncOfflineQueue(context: ExperienceContext): Result<ConnectivitySyncState> = mutex.withLock {
    if (!context.isOnline) {
      return Result.failure(IllegalStateException("Tidak dapat sinkronisasi saat perangkat offline."))
    }
    offlineQueuedIds.forEach { qid ->
      val idx = submissions.indexOfFirst { it.id == qid && it.tenantId == context.tenantId }
      if (idx >= 0) {
        val cur = submissions[idx]
        val wfCode =
          when (cur.category) {
            SelfServiceCategory.LEAVE_REQUEST -> "WF_LEAVE_ANNUAL"
            SelfServiceCategory.ATTENDANCE_CORRECTION -> "WF_ATTENDANCE_CORRECTION"
            SelfServiceCategory.OVERTIME_REQUEST -> "WF_OVERTIME"
            SelfServiceCategory.REIMBURSEMENT -> "WF_REIMBURSEMENT"
            SelfServiceCategory.PERSONAL_DATA_CHANGE -> "WF_EMPLOYEE_DATA_CHANGE"
            SelfServiceCategory.DOCUMENT_REQUEST -> "WF_DOCUMENT_REQUEST"
            SelfServiceCategory.HR_INQUIRY -> null
          }
        val wfId =
          if (cur.category.requiresApprovalWorkflow && wfCode != null) {
            workflowRepo.startInstance(
              context = WorkflowContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.departmentId, context.branchId),
              definitionCode = wfCode,
              businessTransactionId = cur.id,
              businessSummary = cur.title,
              attributes = cur.fieldValues,
              idempotencyKey = "exp-sync-${cur.id}",
            ).getOrNull()?.id ?: "wfi-sync-${++seq}"
          } else null
        submissions[idx] = cur.copy(
          status = if (cur.category.requiresApprovalWorkflow) SelfServiceSubmissionStatus.IN_APPROVAL else SelfServiceSubmissionStatus.SUBMITTED,
          workflowInstanceId = wfId,
        )
      }
    }
    offlineQueuedIds.clear()
    lastSyncedLabel = "Baru saja • Semua antrean tersinkron"
    return Result.success(ConnectivitySyncState(isOnline = true, lastSyncedLabel = lastSyncedLabel, queuedActionsCount = 0))
  }
}
