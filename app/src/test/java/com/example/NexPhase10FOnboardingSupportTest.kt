package com.example

import com.example.core.model.NexRole
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.tenant.support.data.PreviewOnboardingSupportRepository
import com.example.feature.tenant.support.domain.CustomerOnboardingStage
import com.example.feature.tenant.support.domain.FeedbackCategory
import com.example.feature.tenant.support.domain.ImportJobStatus
import com.example.feature.tenant.support.domain.ImportRowStatus
import com.example.feature.tenant.support.domain.IndustryTemplateType
import com.example.feature.tenant.support.domain.KbArticleStatus
import com.example.feature.tenant.support.domain.OnboardingSupportRules
import com.example.feature.tenant.support.domain.OnboardingTaskStatus
import com.example.feature.tenant.support.domain.SupportNotificationChannel
import com.example.feature.tenant.support.domain.SupportTicketStatus
import com.example.feature.tenant.support.domain.TaskOwnershipType
import com.example.feature.tenant.support.domain.TicketPriority
import com.example.feature.tenant.support.domain.WizardDraftStatus
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase10FOnboardingSupportTest {

  private fun ownerContext(
    tenantId: String = PreviewOnboardingSupportRepository.DEFAULT_PRIMARY_TENANT_ID,
    userId: String = "usr-owner-01",
  ): TenantContext =
    TenantContext(
      tenantId = tenantId,
      tenantSlug = "nexhr-nusantara",
      companyId = "comp-nex-001",
      companyName = "PT NexHR Nusantara",
      actorUserId = userId,
      actorName = "Rendra Kusuma",
      actorEmail = "rendra.owner@nexhr-demo.local",
      activeRole = NexRole.TENANT_OWNER,
      persona = TenantPersona.TENANT_OWNER,
      permissions = TenantPermissions.defaultTenantOwnerPermissions,
    )

  private fun readOnlyContext(): TenantContext =
    ownerContext(userId = "usr-viewer-01").copy(
      activeRole = NexRole.TENANT_ADMIN,
      persona = TenantPersona.TENANT_ADMIN,
      permissions = setOf(TenantPermissions.DASHBOARD_VIEW, TenantPermissions.COMPANY_VIEW),
    )

  @Test
  fun onboarding_16_stage_journey_persists_progress_and_optional_steps_do_not_block() = runBlocking {
    val repo = PreviewOnboardingSupportRepository()
    val owner = ownerContext()
    val initial = repo.loadSnapshot(owner).getOrThrow()
    assertEquals(16, CustomerOnboardingStage.entries.size)
    assertTrue(initial.completionPercent in 1..99)
    assertNotNull(initial.nextActionStage)

    // Complete all REQUIRED stages only; optional stages stay unchecked
    CustomerOnboardingStage.entries.filterNot { it.isOptional }.forEach { st ->
      repo.toggleOnboardingStage(owner, st, true).getOrThrow()
    }
    val ready = repo.loadSnapshot(owner).getOrThrow()
    assertEquals(100, ready.completionPercent)
    assertEquals(null, ready.nextActionStage)
  }

  @Test
  fun wizard_draft_validates_before_publishing_and_enforces_optimistic_revision() = runBlocking {
    val repo = PreviewOnboardingSupportRepository()
    val owner = ownerContext()
    val base = repo.loadSnapshot(owner).getOrThrow().wizardDraft

    val invalidSaved = repo.saveWizardDraft(owner, base.copy(companyLegalName = "A", branchCodes = listOf("HQ", "hq"))).getOrThrow()
    assertEquals(WizardDraftStatus.DRAFT, invalidSaved.status)
    assertTrue(invalidSaved.validationErrors.size >= 2)
    assertTrue(repo.publishWizardDraft(owner, invalidSaved.revisionNumber).isFailure)

    val validSaved = repo.saveWizardDraft(owner, base.copy(companyLegalName = "PT NexHR Maju", branchCodes = listOf("JKT-HQ", "BDG-01"))).getOrThrow()
    assertEquals(WizardDraftStatus.VALIDATED, validSaved.status)
    // Stale revision rejected
    assertTrue(repo.publishWizardDraft(owner, validSaved.revisionNumber - 1).isFailure)
    val published = repo.publishWizardDraft(owner, validSaved.revisionNumber).getOrThrow()
    assertEquals(WizardDraftStatus.PUBLISHED, published.status)
  }

  @Test
  fun industry_templates_are_optional_selective_duplicate_safe_and_non_legal() = runBlocking {
    val repo = PreviewOnboardingSupportRepository()
    val owner = ownerContext()
    assertEquals(7, IndustryTemplateType.entries.size)
    IndustryTemplateType.entries.forEach { tpl ->
      assertTrue(tpl.legalDisclaimer.contains("Bukan ketentuan hukum terverifikasi"))
    }

    val firstAdded =
      repo.applyIndustryTemplateSelective(owner, IndustryTemplateType.MANUFACTURING, listOf("Produksi", "Operasional", "HSE")).getOrThrow()
    // "Operasional" already exists — only 2 added
    assertEquals(listOf("Produksi", "HSE"), firstAdded)

    // Re-applying same template produces zero duplicates
    val secondAdded =
      repo.applyIndustryTemplateSelective(owner, IndustryTemplateType.MANUFACTURING, listOf("Produksi", "HSE")).getOrThrow()
    assertTrue(secondAdded.isEmpty())
  }

  @Test
  fun onboarding_tasks_separate_customer_from_internal_and_enforce_dependencies() = runBlocking {
    val repo = PreviewOnboardingSupportRepository()
    val owner = ownerContext()
    val snap = repo.loadSnapshot(owner).getOrThrow()

    assertTrue(snap.customerTasks.all { it.ownership == TaskOwnershipType.CUSTOMER })
    assertFalse(snap.customerTasks.any { it.id.startsWith("onbt-int-") })

    // Task 2 depends on Task 1 — completing Task 2 before Task 1 must fail
    val blockedRes = repo.updateTaskStatus(owner, "onbt-2-${owner.tenantId}", OnboardingTaskStatus.COMPLETED)
    assertTrue(blockedRes.isFailure)

    repo.updateTaskStatus(owner, "onbt-1-${owner.tenantId}", OnboardingTaskStatus.COMPLETED).getOrThrow()
    val ok = repo.updateTaskStatus(owner, "onbt-2-${owner.tenantId}", OnboardingTaskStatus.COMPLETED).getOrThrow()
    assertEquals(OnboardingTaskStatus.COMPLETED, ok.status)
  }

  @Test
  fun csv_import_handles_quotes_normalization_duplicates_partial_retry_and_audit() = runBlocking {
    val repo = PreviewOnboardingSupportRepository()
    val owner = ownerContext()
    val csv =
      """
      employee_code,full_name,email,department,join_date
      emp-201,"Andi, Saputra",ANDI.S@NEXHR-DEMO.LOCAL,Operasional,2026-12-01
      emp-001,Budi Santoso,budi.santoso@nexhr-demo.local,HR,2026-01-01
      emp-202,Bad Email,not-an-email,Finance,01-12-2026
      emp-201,Andi Duplicate,andi.s@nexhr-demo.local,Operasional,2026-12-01
      """.trimIndent()

    val job = repo.runEmployeeCsvImport(owner, "master.csv", "Excel Lama", csv, idempotencyKey = "job-key-1").getOrThrow()
    assertEquals(ImportJobStatus.PARTIAL_FAILURE, job.status)
    assertEquals(4, job.totalRows)
    assertEquals(1, job.importedRows)
    assertEquals(2, job.duplicateRows)
    assertEquals(1, job.errorRows)

    // Idempotent replay returns exact same job without re-importing
    val replay = repo.runEmployeeCsvImport(owner, "master.csv", "Excel Lama", csv, idempotencyKey = "job-key-1").getOrThrow()
    assertEquals(job.id, replay.id)

    // Retry corrected failed row + re-include already-imported row (must NOT duplicate!)
    val retryCsv =
      """
      employee_code,full_name,email,department,join_date
      emp-201,Andi Saputra,andi.s@nexhr-demo.local,Operasional,2026-12-01
      emp-202,Fixed User,fixed.u@nexhr-demo.local,Finance,2026-12-01
      """.trimIndent()
    val retryJob = repo.retryFailedImportJob(owner, job.id, retryCsv, "job-retry-1").getOrThrow()
    assertEquals(job.id, retryJob.retryOfJobId)
    assertEquals(1, retryJob.importedRows)
    assertEquals(1, retryJob.duplicateRows)
    assertEquals(0, retryJob.errorRows)
    assertEquals(ImportRowStatus.IMPORTED, retryJob.records.last().status)

    // Migration audit records stored
    val audits = repo.loadSnapshot(owner).getOrThrow().migrationAudits
    assertEquals(2, audits.size)
  }

  @Test
  fun large_csv_batch_import_processes_300_unique_records_safely() = runBlocking {
    val repo = PreviewOnboardingSupportRepository()
    val owner = ownerContext()
    val header = "employee_code,full_name,email,department,join_date"
    val rows = (1..300).map { i -> "EMP-B$i,Karyawan $i,user$i@nexhr-demo.local,Operasional,2026-12-01" }
    val job =
      repo.runEmployeeCsvImport(owner, "batch300.csv", "Bulk Sheet", (listOf(header) + rows).joinToString("\n"), idempotencyKey = "bulk-300")
        .getOrThrow()
    assertEquals(ImportJobStatus.COMPLETED, job.status)
    assertEquals(300, job.importedRows)
    assertEquals(0, job.errorRows)
    assertEquals(0, job.duplicateRows)
  }

  @Test
  fun help_center_hides_drafts_supports_internal_publish_and_feedback() = runBlocking {
    val repo = PreviewOnboardingSupportRepository()
    val owner = ownerContext()
    val initial = repo.loadSnapshot(owner).getOrThrow()
    assertTrue(initial.publishedArticles.all { it.status == KbArticleStatus.PUBLISHED })
    assertFalse(initial.publishedArticles.any { it.slug == "draft-konfigurasi-pph21" })

    // Tenant cannot publish KB article
    assertTrue(repo.publishKbArticle(isInternalSupportActor = false, articleId = "kb-004").isFailure)
    // Internal web support publishes article
    repo.publishKbArticle(isInternalSupportActor = true, articleId = "kb-004").getOrThrow()
    val after = repo.loadSnapshot(owner).getOrThrow()
    assertTrue(after.publishedArticles.any { it.slug == "draft-konfigurasi-pph21" })

    val rated = repo.submitKbFeedback(owner, "kb-001", true).getOrThrow()
    assertEquals(5, rated.helpfulCount)
  }

  @Test
  fun support_tickets_hide_internal_notes_enforce_transitions_and_sla_rules() = runBlocking {
    val repo = PreviewOnboardingSupportRepository()
    val owner = ownerContext()
    val existing = repo.loadSnapshot(owner).getOrThrow().tickets.first()

    // INTERNAL_SECRET_NOTE MUST NEVER appear to tenant caller
    assertFalse(existing.messages.any { it.body.contains("INTERNAL_SECRET_NOTE") })

    // Tenant cannot inject INTERNAL_NOTE
    assertTrue(repo.addInternalSupportNote(isInternalSupportActor = false, owner.tenantId, existing.id, "Forged note").isFailure)

    // Internal note added by support remains hidden from tenant
    repo.addInternalSupportNote(isInternalSupportActor = true, owner.tenantId, existing.id, "PRIVATE_OPS_NOTE").getOrThrow()
    val refreshedTicket = repo.loadSnapshot(owner).getOrThrow().tickets.first()
    assertFalse(refreshedTicket.messages.any { it.body.contains("PRIVATE_OPS_NOTE") })

    // Tenant cannot jump WAITING_FOR_CUSTOMER -> RESOLVED directly
    assertTrue(
      repo.transitionTicketAsCustomer(owner, existing.id, SupportTicketStatus.RESOLVED, refreshedTicket.revisionNumber, "Invalid").isFailure
    )

    // Customer reply moves WAITING_FOR_CUSTOMER -> WAITING_FOR_NEXHR
    val replied = repo.replyToTicketAsCustomer(owner, existing.id, "Sudah saya ubah format tanggal.").getOrThrow()
    assertEquals(SupportTicketStatus.WAITING_FOR_NEXHR, replied.status)

    // SLA assessment marks overdue & escalation accurately
    val slaPolicy = OnboardingSupportRules.defaultSlaPolicies.first { it.priority == TicketPriority.HIGH }
    val assessment = OnboardingSupportRules.evaluateSla(replied, slaPolicy, replied.createdAtEpochSec + 100_000L)
    assertTrue(assessment.isResolutionOverdue)
    assertTrue(assessment.needsEscalation)
  }

  @Test
  fun cs_internal_profile_is_denied_to_tenants_and_cross_tenant_isolation_holds() = runBlocking {
    val repo = PreviewOnboardingSupportRepository()
    val owner = ownerContext()
    val foreign = ownerContext(tenantId = PreviewOnboardingSupportRepository.FOREIGN_TENANT_ID, userId = "usr-foreign-01")
    val viewer = readOnlyContext()

    // Internal CS profile denied for tenant callers
    assertTrue(repo.loadInternalCustomerSuccessProfile(false, owner.tenantId).isFailure)
    assertNotNull(repo.loadInternalCustomerSuccessProfile(true, owner.tenantId).getOrNull())

    // Unauthorized role cannot run CSV import
    assertTrue(
      repo.runEmployeeCsvImport(viewer, "x.csv", "Manual", "employee_code,full_name,email\nE1,A,a@b.co", idempotencyKey = "denied-1").isFailure
    )

    // Cross-tenant reply/close denied
    val primaryTicket = repo.loadSnapshot(owner).getOrThrow().tickets.first()
    assertTrue(repo.replyToTicketAsCustomer(foreign, primaryTicket.id, "Cross tenant probe").isFailure)
    assertTrue(repo.transitionTicketAsCustomer(foreign, primaryTicket.id, SupportTicketStatus.CLOSED, primaryTicket.revisionNumber, "Hijack").isFailure)

    // Feedback validation & notification deduplication
    assertTrue(repo.submitCustomerFeedback(owner, FeedbackCategory.ONBOARDING, null, 9, "Invalid rating").isFailure)
    val fb = repo.submitCustomerFeedback(owner, FeedbackCategory.ONBOARDING, null, 5, "Wizard sangat jelas").getOrThrow()
    assertEquals(5, fb.rating)

    repo.toggleOnboardingStage(owner, CustomerOnboardingStage.WORK_SCHEDULE_CONFIG, true).getOrThrow()
    repo.toggleOnboardingStage(owner, CustomerOnboardingStage.WORK_SCHEDULE_CONFIG, true).getOrThrow()
    val notifCount =
      repo.loadSnapshot(owner).getOrThrow().notifications.count { it.idempotencyKey == "onb-WORK_SCHEDULE_CONFIG-true" }
    assertEquals(1, notifCount)
    assertTrue(
      repo.loadSnapshot(owner).getOrThrow().notifications.all { it.channel == SupportNotificationChannel.IN_APP }
    )
  }

  @Test
  fun phase10f_sql_migration_enforces_rls_internal_privacy_and_hardened_rpcs() {
    val candidates =
      listOf(
        File("supabase/migrations/20261228_phase10f_onboarding_support.sql"),
        File("app/supabase/migrations/20261228_phase10f_onboarding_support.sql"),
      )
    val sqlFile = candidates.firstOrNull { it.exists() }
    assertNotNull("Phase 10F SQL migration must exist", sqlFile)
    val sql = sqlFile!!.readText()

    val requiredTables =
      listOf(
        "tenant_onboarding_journeys",
        "tenant_onboarding_tasks",
        "tenant_setup_wizard_drafts",
        "industry_onboarding_templates",
        "data_import_jobs",
        "data_import_records",
        "migration_audit_records",
        "kb_articles",
        "kb_article_versions",
        "kb_article_feedback",
        "support_sla_policies",
        "support_tickets",
        "support_ticket_messages",
        "support_ticket_assignments",
        "support_escalation_events",
        "customer_success_profiles",
        "customer_success_tasks",
        "customer_feedback",
        "support_notification_events",
      )
    requiredTables.forEach { tbl ->
      assertTrue("Missing table $tbl", sql.contains("CREATE TABLE IF NOT EXISTS public.$tbl"))
    }
    assertTrue(sql.contains("visibility = 'CUSTOMER_VISIBLE'"))
    assertTrue(sql.contains("ownership_type = 'CUSTOMER'"))
    assertTrue(sql.contains("FOR SELECT USING (false)"))
    assertTrue(sql.contains("rpc_transition_support_ticket"))
    assertTrue(sql.contains("rpc_add_ticket_message"))
    assertTrue(sql.contains("rpc_submit_customer_feedback"))
    assertTrue(sql.contains("TO authenticated, service_role"))
    assertFalse(sql.contains("TO anon"))

    val lines = sql.lines()
    lines.forEachIndexed { idx, line ->
      if (line.trimStart().startsWith("CREATE POLICY ")) {
        val prevLine = if (idx > 0) lines[idx - 1].trim() else ""
        assertTrue("Policy at line ${idx + 1} missing DROP POLICY IF EXISTS", prevLine.startsWith("DROP POLICY IF EXISTS "))
      }
    }
  }
}
