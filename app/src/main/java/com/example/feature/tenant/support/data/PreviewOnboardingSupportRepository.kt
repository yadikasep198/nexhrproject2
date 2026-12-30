package com.example.feature.tenant.support.data

import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.support.domain.ContextualHelpTip
import com.example.feature.tenant.support.domain.CustomerFeedbackItem
import com.example.feature.tenant.support.domain.CustomerOnboardingStage
import com.example.feature.tenant.support.domain.CustomerSuccessProfile
import com.example.feature.tenant.support.domain.DataImportJob
import com.example.feature.tenant.support.domain.FeedbackCategory
import com.example.feature.tenant.support.domain.ImportColumnMapping
import com.example.feature.tenant.support.domain.ImportJobStatus
import com.example.feature.tenant.support.domain.ImportRowStatus
import com.example.feature.tenant.support.domain.ImportSourceFormat
import com.example.feature.tenant.support.domain.IndustryTemplateType
import com.example.feature.tenant.support.domain.KbArticle
import com.example.feature.tenant.support.domain.KbArticleStatus
import com.example.feature.tenant.support.domain.KbCategory
import com.example.feature.tenant.support.domain.MessageVisibility
import com.example.feature.tenant.support.domain.MigrationAuditRecord
import com.example.feature.tenant.support.domain.NotificationDeliveryState
import com.example.feature.tenant.support.domain.OnboardingSupportRepository
import com.example.feature.tenant.support.domain.OnboardingSupportRules
import com.example.feature.tenant.support.domain.OnboardingSupportSnapshot
import com.example.feature.tenant.support.domain.OnboardingTaskPriority
import com.example.feature.tenant.support.domain.OnboardingTaskStatus
import com.example.feature.tenant.support.domain.SetupWizardDraft
import com.example.feature.tenant.support.domain.SupportNotificationChannel
import com.example.feature.tenant.support.domain.SupportNotificationEvent
import com.example.feature.tenant.support.domain.SupportTicket
import com.example.feature.tenant.support.domain.SupportTicketMessage
import com.example.feature.tenant.support.domain.SupportTicketStatus
import com.example.feature.tenant.support.domain.TaskOwnershipType
import com.example.feature.tenant.support.domain.TenantOnboardingTask
import com.example.feature.tenant.support.domain.TicketAuthorSide
import com.example.feature.tenant.support.domain.TicketPriority
import com.example.feature.tenant.support.domain.WizardDraftStatus
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PreviewOnboardingSupportRepository(
  private val primaryTenantId: String = DEFAULT_PRIMARY_TENANT_ID,
) : OnboardingSupportRepository {
  private val mutex = Mutex()
  private val seq = AtomicInteger(100)

  private val completedStagesByTenant = mutableMapOf<String, MutableSet<CustomerOnboardingStage>>()
  private val wizardByTenant = mutableMapOf<String, SetupWizardDraft>()
  private val appliedTemplateByTenant = mutableMapOf<String, String?>()
  private val tasksByTenant = mutableMapOf<String, MutableList<TenantOnboardingTask>>()
  private val existingEmpKeysByTenant = mutableMapOf<String, MutableSet<String>>()
  private val importJobsByTenant = mutableMapOf<String, MutableList<DataImportJob>>()
  private val migrationAuditsByTenant = mutableMapOf<String, MutableList<MigrationAuditRecord>>()
  private val kbArticles = mutableListOf<KbArticle>()
  private val ticketsByTenant = mutableMapOf<String, MutableList<SupportTicket>>()
  private val csProfileByTenant = mutableMapOf<String, CustomerSuccessProfile>()
  private val feedbackByTenant = mutableMapOf<String, MutableList<CustomerFeedbackItem>>()
  private val notificationsByTenant = mutableMapOf<String, MutableList<SupportNotificationEvent>>()

  private val contextualTips =
    listOf(
      ContextualHelpTip("onboarding", "Panduan Setup Bertahap", "Langkah opsional boleh dilewati dan dilanjutkan kapan saja."),
      ContextualHelpTip("import", "Format CSV Karyawan", "Gunakan header employee_code, full_name, email, department, join_date."),
      ContextualHelpTip("payroll", "Setup Payroll", "Tinjau aturan PPh 21 & BPJS dengan konsultan HR/pajak sebelum go-live."),
      ContextualHelpTip("permissions", "Least-Privilege", "Hanya berikan izin sesuai tanggung jawab operasional tiap peran."),
      ContextualHelpTip("billing", "Langganan & Tagihan", "Perubahan paket dan faktur dikelola khusus oleh Tenant Owner."),
    )

  init {
    seedKnowledgeBase()
    seedTenant(primaryTenantId)
    seedTenant(FOREIGN_TENANT_ID)
  }

  private fun seedKnowledgeBase() {
    kbArticles +=
      listOf(
        KbArticle(
          id = "kb-001",
          slug = "mulai-setup-perusahaan",
          category = KbCategory.GETTING_STARTED,
          title = "Panduan Awal Setup Perusahaan (Draft Template)",
          summary = "Langkah ringkas mengisi profil perusahaan, cabang, dan jadwal kerja awal.",
          body = "Lengkapi 16 tahap onboarding sesuai kebutuhan perusahaan. Langkah opsional tidak menghalangi go-live. Catatan: artikel contoh ini bukan dokumentasi resmi terverifikasi.",
          status = KbArticleStatus.PUBLISHED,
          version = 1,
          relatedSlugs = listOf("impor-csv-karyawan"),
          helpfulCount = 4,
        ),
        KbArticle(
          id = "kb-002",
          slug = "impor-csv-karyawan",
          category = KbCategory.EMPLOYEE_MANAGEMENT,
          title = "Migrasi Data Karyawan dengan CSV",
          summary = "Cara memetakan kolom, mendeteksi duplikat, dan mencoba ulang baris gagal.",
          body = "Siapkan berkas CSV berformat UTF-8 dengan kolom employee_code, full_name, email, department, dan join_date (YYYY-MM-DD). Baris tidak valid tetap tercatat pada laporan error dan dapat diimpor ulang tanpa menggandakan data yang sudah masuk.",
          status = KbArticleStatus.PUBLISHED,
          version = 2,
          helpfulCount = 7,
        ),
        KbArticle(
          id = "kb-003",
          slug = "aturan-privasi-tiket",
          category = KbCategory.SECURITY_ADMIN,
          title = "Keamanan Akses Dukungan & Tiket",
          summary = "Catatan internal dukungan selalu terpisah dari balasan pelanggan.",
          body = "Setiap tenant hanya melihat tiket dan balasan pelanggan miliknya sendiri. Akses dukungan sementara oleh admin platform wajib disetujui Tenant Owner dan dapat dicabut kapan saja.",
          status = KbArticleStatus.PUBLISHED,
          version = 1,
          helpfulCount = 5,
        ),
        KbArticle(
          id = "kb-004",
          slug = "draft-konfigurasi-pph21",
          category = KbCategory.PAYROLL,
          title = "Draft Catatan Teknis Rekonsiliasi Payroll",
          summary = "Materi internal belum diterbitkan.",
          body = "Draft internal belum ditinjau tim kepatuhan.",
          status = KbArticleStatus.DRAFT,
          version = 1,
        ),
      )
  }

  private fun seedTenant(tenantId: String) {
    val isPrimary = tenantId == primaryTenantId
    val now = System.currentTimeMillis() / 1000L
    completedStagesByTenant[tenantId] =
      mutableSetOf(
        CustomerOnboardingStage.SUBSCRIPTION_SELECTION,
        CustomerOnboardingStage.COMPANY_REGISTRATION,
        CustomerOnboardingStage.TENANT_PROVISIONING,
        CustomerOnboardingStage.ACCOUNT_VERIFICATION,
        CustomerOnboardingStage.TENANT_OWNER_ACTIVATION,
        CustomerOnboardingStage.COMPANY_PROFILE_SETUP,
      )
    wizardByTenant[tenantId] =
      SetupWizardDraft(
        tenantId = tenantId,
        activeStepIndex = 2,
        companyLegalName = if (isPrimary) "PT NexHR Nusantara" else "PT Tenant Asing Demo",
        branchCodes = if (isPrimary) listOf("JKT-HQ") else listOf("SBY-01"),
        departmentNames = if (isPrimary) listOf("HR & GA", "Keuangan", "Operasional") else listOf("Operasional"),
        workScheduleLabel = "Senin-Jumat 09:00-17:00 WIB",
        policySummary = "Baseline toleransi telat 10 menit (dapat diubah).",
        status = WizardDraftStatus.DRAFT,
        validationErrors = emptyList(),
        revisionNumber = 1,
      )
    existingEmpKeysByTenant[tenantId] =
      mutableSetOf("emp-001", "budi.santoso@nexhr-demo.local", "emp-001|budi.santoso@nexhr-demo.local")
    tasksByTenant[tenantId] =
      mutableListOf(
        TenantOnboardingTask(
          id = "onbt-1-$tenantId",
          tenantId = tenantId,
          stage = CustomerOnboardingStage.BRANCH_LOCATION_SETUP,
          title = "Tambahkan koordinat cabang operasional",
          description = "Pastikan radius absensi sesuai lokasi kantor/proyek.",
          ownership = TaskOwnershipType.CUSTOMER,
          ownerLabel = "Tenant Owner",
          priority = OnboardingTaskPriority.HIGH,
          status = OnboardingTaskStatus.IN_PROGRESS,
          isOptional = false,
          dueDateLabel = "2027-01-05",
        ),
        TenantOnboardingTask(
          id = "onbt-2-$tenantId",
          tenantId = tenantId,
          stage = CustomerOnboardingStage.EMPLOYEE_DATA_MIGRATION,
          title = "Siapkan CSV master karyawan aktif",
          description = "Periksa NIP, email kerja unik, dan tanggal masuk YYYY-MM-DD.",
          ownership = TaskOwnershipType.CUSTOMER,
          ownerLabel = "HR Admin",
          priority = OnboardingTaskPriority.CRITICAL,
          status = OnboardingTaskStatus.OPEN,
          isOptional = false,
          dependsOnTaskId = "onbt-1-$tenantId",
          dueDateLabel = "2027-01-10",
        ),
        TenantOnboardingTask(
          id = "onbt-int-$tenantId",
          tenantId = tenantId,
          stage = CustomerOnboardingStage.INITIAL_VALIDATION,
          title = "Review kesiapan lingkungan tenant (Internal)",
          description = "Hanya terlihat oleh tim Customer Success NexHR.",
          ownership = TaskOwnershipType.NEXHR_INTERNAL,
          ownerLabel = "CSM Internal",
          priority = OnboardingTaskPriority.MEDIUM,
          status = OnboardingTaskStatus.OPEN,
          isOptional = false,
          dueDateLabel = "2027-01-12",
        ),
      )
    importJobsByTenant[tenantId] = mutableListOf()
    migrationAuditsByTenant[tenantId] = mutableListOf()
    feedbackByTenant[tenantId] = mutableListOf()
    notificationsByTenant[tenantId] = mutableListOf()
    csProfileByTenant[tenantId] =
      CustomerSuccessProfile(
        tenantId = tenantId,
        csmOwnerLabel = "Internal CSM (Demo)",
        healthIndicator = "UNKNOWN",
        renewalRiskNote = "Belum ada telemetri penggunaan live.",
        internalNotes = "RAHASIA INTERNAL: Jangan diekspos ke aplikasi tenant.",
      )

    val sla = OnboardingSupportRules.defaultSlaPolicies.first { it.priority == TicketPriority.HIGH }
    ticketsByTenant[tenantId] =
      mutableListOf(
        SupportTicket(
          id = "tkt-101-$tenantId",
          tenantId = tenantId,
          ticketNumber = if (isPrimary) "NX-2026-0101" else "NX-2026-9901",
          category = "IMPORT_MIGRATION",
          subject = "Bantuan pemetaan kolom tanggal masuk CSV",
          description = "Format tanggal di spreadsheet lama kami memakai DD/MM/YYYY.",
          priority = TicketPriority.HIGH,
          status = SupportTicketStatus.WAITING_FOR_CUSTOMER,
          createdByUserId = "usr-owner-01",
          assignedAgentLabel = "Tim Implementasi NexHR",
          createdAtEpochSec = now - 7200L,
          firstRespondedEpochSec = now - 3600L,
          slaTargetSummary = OnboardingSupportRules.formatSlaTargetSummary(sla),
          messages =
            listOf(
              SupportTicketMessage(
                id = "msg-1",
                ticketId = "tkt-101-$tenantId",
                authorName = "Rendra Kusuma",
                authorSide = TicketAuthorSide.CUSTOMER,
                visibility = MessageVisibility.CUSTOMER_VISIBLE,
                body = "Mohon panduan konversi format tanggal sebelum kami impor 200 data karyawan.",
                createdAtLabel = "2026-12-28 08:30 WIB",
              ),
              SupportTicketMessage(
                id = "msg-int-secret",
                ticketId = "tkt-101-$tenantId",
                authorName = "Agen L2 Internal",
                authorSide = TicketAuthorSide.NEXHR_SUPPORT,
                visibility = MessageVisibility.INTERNAL_NOTE,
                body = "INTERNAL_SECRET_NOTE: Perlu tindak lanjut saat migrasi XLSX server selesai.",
                createdAtLabel = "2026-12-28 08:50 WIB",
              ),
              SupportTicketMessage(
                id = "msg-2",
                ticketId = "tkt-101-$tenantId",
                authorName = "Tim Implementasi NexHR",
                authorSide = TicketAuthorSide.NEXHR_SUPPORT,
                visibility = MessageVisibility.CUSTOMER_VISIBLE,
                body = "Silakan ubah kolom join_date ke format YYYY-MM-DD lalu unggah kembali CSV.",
                createdAtLabel = "2026-12-28 09:00 WIB",
              ),
            ),
        )
      )
  }

  private fun appendNotificationDeduplicated(
    tenantId: String,
    eventType: String,
    channel: SupportNotificationChannel,
    title: String,
    body: String,
    idempotencyKey: String,
  ) {
    val list = notificationsByTenant.getOrPut(tenantId) { mutableListOf() }
    if (list.any { it.idempotencyKey == idempotencyKey }) return
    list.add(
      0,
      SupportNotificationEvent(
        id = "ntf-${seq.incrementAndGet()}",
        tenantId = tenantId,
        eventType = eventType,
        channel = channel,
        deliveryState =
          if (channel == SupportNotificationChannel.IN_APP) NotificationDeliveryState.DELIVERED
          else NotificationDeliveryState.PROVIDER_NOT_CONFIGURED,
        title = title,
        body = body,
        idempotencyKey = idempotencyKey,
      ),
    )
  }

  private fun sanitizeTicketForCustomer(t: SupportTicket): SupportTicket =
    t.copy(messages = OnboardingSupportRules.filterMessagesForCustomer(t.messages))

  override suspend fun loadSnapshot(
    context: TenantContext,
    kbQuery: String,
    kbCategory: KbCategory?,
  ): Result<OnboardingSupportSnapshot> =
    mutex.withLock {
      val stages = completedStagesByTenant[context.tenantId].orEmpty().toSet()
      val (pct, next) = OnboardingSupportRules.calculateOnboardingProgress(stages)
      val q = kbQuery.trim()
      val visibleKb =
        kbArticles.filter {
          it.status == KbArticleStatus.PUBLISHED &&
            (kbCategory == null || it.category == kbCategory) &&
            (q.isEmpty() || it.title.contains(q, true) || it.summary.contains(q, true) || it.body.contains(q, true))
        }
      Result.success(
        OnboardingSupportSnapshot(
          tenantId = context.tenantId,
          completedStages = stages,
          completionPercent = pct,
          nextActionStage = next,
          wizardDraft = wizardByTenant[context.tenantId]
            ?: return@withLock Result.failure(NoSuchElementException("Draft wizard tidak ditemukan.")),
          templates = IndustryTemplateType.entries,
          appliedTemplateCode = appliedTemplateByTenant[context.tenantId],
          // Strictly hide NEXHR_INTERNAL tasks from tenant view
          customerTasks = tasksByTenant[context.tenantId].orEmpty().filter { it.ownership == TaskOwnershipType.CUSTOMER },
          importJobs = importJobsByTenant[context.tenantId].orEmpty().toList(),
          migrationAudits = migrationAuditsByTenant[context.tenantId].orEmpty().toList(),
          publishedArticles = visibleKb,
          contextualTips = contextualTips,
          slaPolicies = OnboardingSupportRules.defaultSlaPolicies,
          // Strictly strip INTERNAL_NOTE messages from customer view
          tickets = ticketsByTenant[context.tenantId].orEmpty().map(::sanitizeTicketForCustomer),
          feedbacks = feedbackByTenant[context.tenantId].orEmpty().toList(),
          notifications = notificationsByTenant[context.tenantId].orEmpty().toList(),
        )
      )
    }

  override suspend fun toggleOnboardingStage(
    context: TenantContext,
    stage: CustomerOnboardingStage,
    completed: Boolean,
  ): Result<OnboardingSupportSnapshot> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
        return@withLock Result.failure(SecurityException("Izin tenant.company.manage diperlukan."))
      }
      val set = completedStagesByTenant.getOrPut(context.tenantId) { mutableSetOf() }
      if (completed) set += stage else set -= stage
      appendNotificationDeduplicated(
        context.tenantId,
        "ONBOARDING_STAGE_UPDATED",
        SupportNotificationChannel.IN_APP,
        "Progres onboarding diperbarui",
        "Tahap ${stage.label}: ${if (completed) "Selesai" else "Belum selesai"}.",
        "onb-${stage.name}-$completed",
      )
      // Re-run load outside lock? Inline safe snapshot build while locked:
      val (pct, next) = OnboardingSupportRules.calculateOnboardingProgress(set)
      Result.success(
        OnboardingSupportSnapshot(
          tenantId = context.tenantId,
          completedStages = set.toSet(),
          completionPercent = pct,
          nextActionStage = next,
          wizardDraft = wizardByTenant.getValue(context.tenantId),
          templates = IndustryTemplateType.entries,
          appliedTemplateCode = appliedTemplateByTenant[context.tenantId],
          customerTasks = tasksByTenant[context.tenantId].orEmpty().filter { it.ownership == TaskOwnershipType.CUSTOMER },
          importJobs = importJobsByTenant[context.tenantId].orEmpty().toList(),
          migrationAudits = migrationAuditsByTenant[context.tenantId].orEmpty().toList(),
          publishedArticles = kbArticles.filter { it.status == KbArticleStatus.PUBLISHED },
          contextualTips = contextualTips,
          slaPolicies = OnboardingSupportRules.defaultSlaPolicies,
          tickets = ticketsByTenant[context.tenantId].orEmpty().map(::sanitizeTicketForCustomer),
          feedbacks = feedbackByTenant[context.tenantId].orEmpty().toList(),
          notifications = notificationsByTenant[context.tenantId].orEmpty().toList(),
        )
      )
    }

  override suspend fun saveWizardDraft(context: TenantContext, draft: SetupWizardDraft): Result<SetupWizardDraft> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
        return@withLock Result.failure(SecurityException("Izin tenant.company.manage diperlukan."))
      }
      if (draft.tenantId != context.tenantId) {
        return@withLock Result.failure(SecurityException("Pelanggaran isolasi lintas tenant."))
      }
      val errors = OnboardingSupportRules.validateWizardDraft(draft)
      val saved =
        draft.copy(
          status = if (errors.isEmpty()) WizardDraftStatus.VALIDATED else WizardDraftStatus.DRAFT,
          validationErrors = errors,
          revisionNumber = (wizardByTenant[context.tenantId]?.revisionNumber ?: 0) + 1,
        )
      wizardByTenant[context.tenantId] = saved
      Result.success(saved)
    }

  override suspend fun publishWizardDraft(context: TenantContext, expectedRevision: Int): Result<SetupWizardDraft> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
        return@withLock Result.failure(SecurityException("Izin tenant.company.manage diperlukan."))
      }
      val existing = wizardByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Draft wizard tidak ditemukan."))
      if (existing.revisionNumber != expectedRevision) {
        return@withLock Result.failure(IllegalStateException("Konflik revisi draft wizard (stale state)."))
      }
      val errors = OnboardingSupportRules.validateWizardDraft(existing)
      if (errors.isNotEmpty()) {
        return@withLock Result.failure(IllegalArgumentException("Wizard belum valid: ${errors.joinToString("; ")}"))
      }
      val published = existing.copy(status = WizardDraftStatus.PUBLISHED, validationErrors = emptyList(), revisionNumber = existing.revisionNumber + 1)
      wizardByTenant[context.tenantId] = published
      completedStagesByTenant.getOrPut(context.tenantId) { mutableSetOf() } += CustomerOnboardingStage.ORG_STRUCTURE_SETUP
      Result.success(published)
    }

  override suspend fun applyIndustryTemplateSelective(
    context: TenantContext,
    template: IndustryTemplateType,
    selectedDepartments: List<String>,
  ): Result<List<String>> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
        return@withLock Result.failure(SecurityException("Izin tenant.company.manage diperlukan."))
      }
      val draft = wizardByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Draft wizard tidak ditemukan."))
      val (merged, added) = OnboardingSupportRules.mergeTemplateDepartments(draft.departmentNames, selectedDepartments)
      wizardByTenant[context.tenantId] = draft.copy(departmentNames = merged, revisionNumber = draft.revisionNumber + 1)
      appliedTemplateByTenant[context.tenantId] = template.code
      Result.success(added)
    }

  override suspend fun updateTaskStatus(
    context: TenantContext,
    taskId: String,
    status: OnboardingTaskStatus,
    note: String,
  ): Result<TenantOnboardingTask> =
    mutex.withLock {
      val list = tasksByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Daftar tugas tidak ditemukan."))
      val idx = list.indexOfFirst { it.id == taskId && it.ownership == TaskOwnershipType.CUSTOMER }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Tugas tenant tidak ditemukan."))
      val target = list[idx]
      if (status == OnboardingTaskStatus.COMPLETED && target.dependsOnTaskId != null) {
        val dep = list.firstOrNull { it.id == target.dependsOnTaskId }
        if (dep != null && dep.status !in setOf(OnboardingTaskStatus.COMPLETED, OnboardingTaskStatus.SKIPPED_OPTIONAL)) {
          return@withLock Result.failure(IllegalStateException("Selesaikan tugas prasyarat '${dep.title}' terlebih dahulu."))
        }
      }
      val updated = target.copy(status = status, notes = note.ifBlank { target.notes })
      list[idx] = updated
      Result.success(updated)
    }

  override suspend fun runEmployeeCsvImport(
    context: TenantContext,
    filename: String,
    sourceSystemLabel: String,
    csvContent: String,
    mapping: ImportColumnMapping,
    idempotencyKey: String,
  ): Result<DataImportJob> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.USER_MANAGE)) {
        return@withLock Result.failure(SecurityException("Izin tenant.user.manage diperlukan untuk impor data karyawan."))
      }
      val jobs = importJobsByTenant.getOrPut(context.tenantId) { mutableListOf() }
      jobs.firstOrNull { it.idempotencyKey == idempotencyKey }?.let { return@withLock Result.success(it) }

      val existingKeys = existingEmpKeysByTenant.getOrPut(context.tenantId) { mutableSetOf() }
      val parsed =
        OnboardingSupportRules.parseAndValidateEmployeeCsv(csvContent, mapping, existingKeys)
          .getOrElse { return@withLock Result.failure(it) }

      val finalRows =
        parsed.map { row ->
          if (row.status == ImportRowStatus.VALID) {
            existingKeys += row.dedupKey
            existingKeys += row.employeeCode.lowercase()
            existingKeys += row.email.lowercase()
            row.copy(status = ImportRowStatus.IMPORTED)
          } else {
            row
          }
        }
      val imported = finalRows.count { it.status == ImportRowStatus.IMPORTED }
      val dupes = finalRows.count { it.status == ImportRowStatus.DUPLICATE }
      val errors = finalRows.count { it.status == ImportRowStatus.INVALID }
      val status =
        when {
          imported == 0 && (errors > 0 || dupes > 0) -> ImportJobStatus.FAILED
          errors > 0 -> ImportJobStatus.PARTIAL_FAILURE
          else -> ImportJobStatus.COMPLETED
        }
      val jobId = "imp-${seq.incrementAndGet()}"
      val job =
        DataImportJob(
          id = jobId,
          tenantId = context.tenantId,
          sourceFormat = ImportSourceFormat.CSV,
          sourceFilename = filename,
          sourceSystemLabel = sourceSystemLabel,
          status = status,
          totalRows = finalRows.size,
          importedRows = imported,
          duplicateRows = dupes,
          errorRows = errors,
          records = finalRows,
          idempotencyKey = idempotencyKey,
          createdAtLabel = "2026-12-28 10:15 WIB",
        )
      jobs.add(0, job)
      migrationAuditsByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(
        0,
        MigrationAuditRecord(
          id = "mig-${seq.incrementAndGet()}",
          tenantId = context.tenantId,
          jobId = jobId,
          entityType = "EMPLOYEES",
          sourceLabel = "$sourceSystemLabel ($filename)",
          mappingSummary = "${mapping.employeeCodeColumn}->code, ${mapping.fullNameColumn}->name, ${mapping.emailColumn}->email",
          affectedRows = imported,
          outcome = status.name,
          actorUserId = context.actorUserId,
          createdAtLabel = "2026-12-28 10:15 WIB",
        ),
      )
      appendNotificationDeduplicated(
        context.tenantId,
        if (errors > 0) "IMPORT_PARTIAL_ERROR" else "IMPORT_COMPLETED",
        SupportNotificationChannel.IN_APP,
        "Impor CSV selesai (${job.status.label})",
        "$imported berhasil, $dupes duplikat, $errors gagal.",
        "imp-notif-$idempotencyKey",
      )
      if (imported > 0) {
        completedStagesByTenant.getOrPut(context.tenantId) { mutableSetOf() } += CustomerOnboardingStage.EMPLOYEE_DATA_MIGRATION
      }
      Result.success(job)
    }

  override suspend fun retryFailedImportJob(
    context: TenantContext,
    jobId: String,
    correctedCsvContent: String,
    idempotencyKey: String,
  ): Result<DataImportJob> {
    val parentExists = mutex.withLock { importJobsByTenant[context.tenantId]?.any { it.id == jobId } == true }
    if (!parentExists) return Result.failure(NoSuchElementException("Riwayat impor tidak ditemukan."))
    return runEmployeeCsvImport(
      context = context,
      filename = "retry-$jobId.csv",
      sourceSystemLabel = "Retry dari $jobId",
      csvContent = correctedCsvContent,
      idempotencyKey = idempotencyKey,
    ).map { job ->
      mutex.withLock {
        val list = importJobsByTenant.getOrPut(context.tenantId) { mutableListOf() }
        val idx = list.indexOfFirst { it.id == job.id }
        val linked = job.copy(retryOfJobId = jobId)
        if (idx >= 0) list[idx] = linked
        linked
      }
    }
  }

  override suspend fun submitKbFeedback(context: TenantContext, articleId: String, isHelpful: Boolean): Result<KbArticle> =
    mutex.withLock {
      val idx = kbArticles.indexOfFirst { it.id == articleId && it.status == KbArticleStatus.PUBLISHED }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Artikel terbit tidak ditemukan."))
      val art = kbArticles[idx]
      val updated =
        if (isHelpful) art.copy(helpfulCount = art.helpfulCount + 1)
        else art.copy(notHelpfulCount = art.notHelpfulCount + 1)
      kbArticles[idx] = updated
      Result.success(updated)
    }

  override suspend fun createSupportTicket(
    context: TenantContext,
    category: String,
    subject: String,
    description: String,
    priority: TicketPriority,
    idempotencyKey: String,
  ): Result<SupportTicket> =
    mutex.withLock {
      if (subject.trim().length < 5 || description.trim().length < 10) {
        return@withLock Result.failure(IllegalArgumentException("Subjek (min 5) dan deskripsi (min 10 karakter) wajib diisi."))
      }
      val list = ticketsByTenant.getOrPut(context.tenantId) { mutableListOf() }
      list.firstOrNull { it.ticketNumber.endsWith(idempotencyKey.takeLast(6)) && idempotencyKey.isNotBlank() && it.subject == subject.trim() }
        ?.let { return@withLock Result.success(sanitizeTicketForCustomer(it)) }
      val n = seq.incrementAndGet()
      val sla = OnboardingSupportRules.defaultSlaPolicies.first { it.priority == priority }
      val created =
        SupportTicket(
          id = "tkt-$n",
          tenantId = context.tenantId,
          ticketNumber = "NX-2026-$n",
          category = category,
          subject = subject.trim(),
          description = description.trim(),
          priority = priority,
          status = SupportTicketStatus.OPEN,
          createdByUserId = context.actorUserId,
          createdAtEpochSec = System.currentTimeMillis() / 1000L,
          slaTargetSummary = OnboardingSupportRules.formatSlaTargetSummary(sla),
          messages =
            listOf(
              SupportTicketMessage(
                id = "msg-$n",
                ticketId = "tkt-$n",
                authorName = context.actorName,
                authorSide = TicketAuthorSide.CUSTOMER,
                visibility = MessageVisibility.CUSTOMER_VISIBLE,
                body = description.trim(),
                createdAtLabel = "2026-12-28 10:20 WIB",
              )
            ),
        )
      list.add(0, created)
      appendNotificationDeduplicated(
        context.tenantId,
        "TICKET_CREATED",
        SupportNotificationChannel.IN_APP,
        "Tiket ${created.ticketNumber} dibuat",
        created.subject,
        "tkt-create-$idempotencyKey",
      )
      Result.success(sanitizeTicketForCustomer(created))
    }

  override suspend fun replyToTicketAsCustomer(context: TenantContext, ticketId: String, body: String): Result<SupportTicket> =
    mutex.withLock {
      if (body.trim().length < 2) return@withLock Result.failure(IllegalArgumentException("Balasan tidak boleh kosong."))
      val list = ticketsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Tiket tidak ditemukan."))
      val idx = list.indexOfFirst { it.id == ticketId }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Tiket tidak ditemukan pada tenant ini."))
      val existing = list[idx]
      val nextStatus =
        if (existing.status == SupportTicketStatus.WAITING_FOR_CUSTOMER) SupportTicketStatus.WAITING_FOR_NEXHR
        else existing.status
      val msg =
        SupportTicketMessage(
          id = "msg-${seq.incrementAndGet()}",
          ticketId = ticketId,
          authorName = context.actorName,
          authorSide = TicketAuthorSide.CUSTOMER,
          visibility = MessageVisibility.CUSTOMER_VISIBLE,
          body = body.trim(),
          createdAtLabel = "2026-12-28 10:25 WIB",
        )
      val updated = existing.copy(status = nextStatus, revisionNumber = existing.revisionNumber + 1, messages = existing.messages + msg)
      list[idx] = updated
      Result.success(sanitizeTicketForCustomer(updated))
    }

  override suspend fun transitionTicketAsCustomer(
    context: TenantContext,
    ticketId: String,
    targetStatus: SupportTicketStatus,
    expectedRevision: Int,
    reason: String,
  ): Result<SupportTicket> =
    mutex.withLock {
      val list = ticketsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Tiket tidak ditemukan."))
      val idx = list.indexOfFirst { it.id == ticketId }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Tiket tidak ditemukan pada tenant ini."))
      val existing = list[idx]
      if (existing.revisionNumber != expectedRevision) {
        return@withLock Result.failure(IllegalStateException("Konflik revisi tiket (stale state)."))
      }
      if (!OnboardingSupportRules.isTicketTransitionAllowed(existing.status, targetStatus, isInternalSupportActor = false)) {
        return@withLock Result.failure(SecurityException("Transisi ${existing.status.label} -> ${targetStatus.label} tidak diizinkan untuk pelanggan."))
      }
      val reopened = if (existing.status == SupportTicketStatus.RESOLVED && targetStatus == SupportTicketStatus.OPEN) existing.reopenedCount + 1 else existing.reopenedCount
      val updated = existing.copy(status = targetStatus, reopenedCount = reopened, revisionNumber = existing.revisionNumber + 1)
      list[idx] = updated
      Result.success(sanitizeTicketForCustomer(updated))
    }

  override suspend fun submitCustomerFeedback(
    context: TenantContext,
    category: FeedbackCategory,
    relatedEntityId: String?,
    rating: Int?,
    writtenFeedback: String,
  ): Result<CustomerFeedbackItem> =
    mutex.withLock {
      OnboardingSupportRules.validateFeedback(rating, writtenFeedback).onFailure { return@withLock Result.failure(it) }
      val item =
        CustomerFeedbackItem(
          id = "fb-${seq.incrementAndGet()}",
          tenantId = context.tenantId,
          submittedByUserId = context.actorUserId,
          category = category,
          relatedEntityId = relatedEntityId,
          rating = rating,
          writtenFeedback = writtenFeedback.trim(),
          followUpStatus = "NEW",
          createdAtLabel = "2026-12-28 10:30 WIB",
        )
      feedbackByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(0, item)
      Result.success(item)
    }

  override suspend fun addInternalSupportNote(
    isInternalSupportActor: Boolean,
    tenantId: String,
    ticketId: String,
    noteBody: String,
  ): Result<SupportTicketMessage> =
    mutex.withLock {
      if (!isInternalSupportActor) {
        return@withLock Result.failure(SecurityException("Tenant caller dilarang menambah catatan internal support."))
      }
      val list = ticketsByTenant[tenantId] ?: return@withLock Result.failure(NoSuchElementException("Tiket tidak ditemukan."))
      val idx = list.indexOfFirst { it.id == ticketId }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Tiket tidak ditemukan."))
      val note =
        SupportTicketMessage(
          id = "msg-int-${seq.incrementAndGet()}",
          ticketId = ticketId,
          authorName = "Agen NexHR Internal",
          authorSide = TicketAuthorSide.NEXHR_SUPPORT,
          visibility = MessageVisibility.INTERNAL_NOTE,
          body = noteBody.trim(),
          createdAtLabel = "2026-12-28 10:35 WIB",
        )
      list[idx] = list[idx].copy(messages = list[idx].messages + note)
      Result.success(note)
    }

  override suspend fun publishKbArticle(isInternalSupportActor: Boolean, articleId: String): Result<KbArticle> =
    mutex.withLock {
      if (!isInternalSupportActor) {
        return@withLock Result.failure(SecurityException("Hanya tim platform web yang dapat menerbitkan artikel bantuan."))
      }
      val idx = kbArticles.indexOfFirst { it.id == articleId }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Artikel tidak ditemukan."))
      val updated = kbArticles[idx].copy(status = KbArticleStatus.PUBLISHED, version = kbArticles[idx].version + 1)
      kbArticles[idx] = updated
      Result.success(updated)
    }

  override suspend fun loadInternalCustomerSuccessProfile(
    isInternalSupportActor: Boolean,
    tenantId: String,
  ): Result<CustomerSuccessProfile> =
    mutex.withLock {
      if (!isInternalSupportActor) {
        return@withLock Result.failure(SecurityException("Profil Customer Success internal dilarang untuk pengguna tenant."))
      }
      csProfileByTenant[tenantId]?.let { Result.success(it) }
        ?: Result.failure(NoSuchElementException("Profil CS tidak ditemukan."))
    }

  companion object {
    const val DEFAULT_PRIMARY_TENANT_ID = "tenant-nex-demo"
    const val FOREIGN_TENANT_ID = "tenant-other-999"
  }
}
