package com.example

import com.example.core.model.NexRole
import com.example.feature.copilot.core.data.PreviewCopilotRepository
import com.example.feature.copilot.core.domain.AiResponseConfidence
import com.example.feature.copilot.core.domain.CopilotContext
import com.example.feature.copilot.core.domain.CopilotPageContext
import com.example.feature.experience.core.data.ExperiencePreviewSeeds
import com.example.feature.experience.core.data.PreviewExperienceRepository
import com.example.feature.experience.core.domain.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class NexPhase09GUnitTest {

  private val tenantId = ExperiencePreviewSeeds.TENANT_ID

  private fun ctx(
    role: NexRole,
    empId: String = "emp-preview-0142",
    name: String = "Budi Santoso",
    isOnline: Boolean = true,
    overrideTenant: String = tenantId,
  ) = ExperienceContext(
    tenantId = overrideTenant,
    companyName = "PT Nusantara Teknologi",
    actorEmployeeId = empId,
    actorName = name,
    role = role,
    isOnline = isOnline,
  )

  @Test
  fun personalization_adaptsDailyFocusPerRole_andBlocksSuperAdmin() = runTest {
    val repo = PreviewExperienceRepository()

    // Platform Super Admin blocked on Android
    assertTrue(repo.loadHub(ctx(NexRole.PLATFORM_SUPER_ADMIN)).isFailure)

    // Employee sees shift, open submissions, document expiry, and NO analytics
    val empHub = repo.loadHub(ctx(NexRole.EMPLOYEE)).getOrThrow()
    assertTrue(empHub.focusCards.any { it.routeTarget == ExperienceRouteTarget.ATTENDANCE })
    assertNull(empHub.analytics)

    // Supervisor sees team approval & overtime focus
    val supHub = repo.loadHub(ctx(NexRole.SUPERVISOR, empId = "emp-sup-1", name = "Rina")).getOrThrow()
    assertTrue(supHub.focusCards.any { it.routeTarget == ExperienceRouteTarget.WORKFLOW_APPROVALS })

    // HR, Payroll & Owner each see role-appropriate Daily Focus & aggregate Analytics
    val hrHub = repo.loadHub(ctx(NexRole.HR_MANAGER, empId = "emp-hr-1", name = "Siti")).getOrThrow()
    assertTrue(hrHub.focusCards.any { it.routeTarget == ExperienceRouteTarget.HR_CONTRACTS })
    assertNotNull(hrHub.analytics)

    val payHub = repo.loadHub(ctx(NexRole.PAYROLL_ADMIN, empId = "emp-pay-1", name = "Maya")).getOrThrow()
    assertTrue(payHub.focusCards.any { it.routeTarget == ExperienceRouteTarget.PAYROLL_RUN })

    val ownerHub = repo.loadHub(ctx(NexRole.TENANT_OWNER, empId = "emp-own-1", name = "Hendra")).getOrThrow()
    assertTrue(ownerHub.focusCards.any { it.routeTarget == ExperienceRouteTarget.TENANT_SECURITY })

    // Cross-tenant submissions MUST NOT leak
    assertFalse(hrHub.submissions.any { it.tenantId == ExperiencePreviewSeeds.OTHER_TENANT_ID })
  }

  @Test
  fun smartForm_conditionalFieldsDraftValidationAndOfflineReliabilityWork() = runTest {
    val repo = PreviewExperienceRepository()
    val empOnline = ctx(NexRole.EMPLOYEE, isOnline = true)
    val empOffline = ctx(NexRole.EMPLOYEE, isOnline = false)

    val leaveSchema = repo.loadHub(empOnline).getOrThrow().formSchemas.first { it.category == SelfServiceCategory.LEAVE_REQUEST }
    // Conditional field medical_note_attachment appears ONLY when Cuti Sakit is chosen
    val annualFields = ExperienceEngine.visibleFieldsForSchema(leaveSchema, mapOf("leave_type" to "Cuti Tahunan"))
    val sickFields = ExperienceEngine.visibleFieldsForSchema(leaveSchema, mapOf("leave_type" to "Cuti Sakit"))
    assertFalse(annualFields.any { it.key == "medical_note_attachment" })
    assertTrue(sickFields.any { it.key == "medical_note_attachment" })

    // Save draft succeeds
    val draft = repo.saveFormDraft(empOnline, SelfServiceCategory.LEAVE_REQUEST, mapOf("leave_type" to "Cuti Tahunan", "reason" to "Istirahat"), null).getOrThrow()
    assertEquals(SelfServiceCategory.LEAVE_REQUEST, draft.category)

    // Invalid empty/short reason fails validation
    val badRes = repo.submitSelfServiceForm(empOnline, SelfServiceCategory.LEAVE_REQUEST, mapOf("leave_type" to "Cuti Tahunan", "start_date" to "2026-12-30", "duration_days" to "1", "reason" to "no"), null)
    assertTrue(badRes.isFailure)

    // High-risk workflow request (Leave) MUST fail while offline
    val offlineLeave = repo.submitSelfServiceForm(empOffline, SelfServiceCategory.LEAVE_REQUEST, mapOf("leave_type" to "Cuti Tahunan", "start_date" to "2026-12-30", "duration_days" to "1", "reason" to "Keperluan keluarga"), null)
    assertTrue(offlineLeave.isFailure)

    // Safe low-risk request (Attendance Correction) queues offline cleanly, then syncs when online
    val offlineCorr = repo.submitSelfServiceForm(empOffline, SelfServiceCategory.ATTENDANCE_CORRECTION, mapOf("target_date" to "2026-12-26", "correction_type" to "Kendala GPS", "reason" to "Sinyal GPS gedung terganggu"), null).getOrThrow()
    assertEquals(SelfServiceSubmissionStatus.QUEUED_OFFLINE, offlineCorr.status)
    val synced = repo.syncOfflineQueue(empOnline).getOrThrow()
    assertEquals(0, synced.queuedActionsCount)
    val refreshedSub = repo.loadHub(empOnline).getOrThrow().submissions.first { it.id == offlineCorr.id }
    assertEquals(SelfServiceSubmissionStatus.IN_APPROVAL, refreshedSub.status)
    assertNotNull(refreshedSub.workflowInstanceId)
  }

  @Test
  fun searchEngine_enforcesPermissionsTenantIsolation_andTypoTolerance() = runTest {
    val repo = PreviewExperienceRepository()
    val emp = ctx(NexRole.EMPLOYEE)
    val sup = ctx(NexRole.SUPERVISOR, empId = "emp-sup-1")
    val hr = ctx(NexRole.HR_MANAGER, empId = "emp-hr-1")

    // Typo tolerance: "koreks" -> finds "Koreksi Absensi"
    val typoHits = repo.search(emp, "koreks", SearchScopeCategory.ALL).getOrThrow()
    assertTrue(typoHits.any { it.title.contains("Koreksi", ignoreCase = true) })

    // Employee MUST NOT find other employee private contracts, Team schedule, or Competitor tenant docs
    val empSecretSearch = repo.search(emp, "Rina Kartika", SearchScopeCategory.ALL).getOrThrow()
    assertTrue(empSecretSearch.isEmpty())
    val empTeamSearch = repo.search(emp, "Shift Tim", SearchScopeCategory.ALL).getOrThrow()
    assertTrue(empTeamSearch.none { it.category == SearchScopeCategory.TEAM_INFO })
    val crossTenantSearch = repo.search(emp, "Kompetitor", SearchScopeCategory.ALL).getOrThrow()
    assertTrue(crossTenantSearch.isEmpty())

    // Supervisor sees TEAM_INFO; HR sees private contract audit
    assertTrue(repo.search(sup, "Shift Tim", SearchScopeCategory.ALL).getOrThrow().any { it.category == SearchScopeCategory.TEAM_INFO })
    assertTrue(repo.search(hr, "Rina Kartika", SearchScopeCategory.ALL).getOrThrow().any { it.id == "srch-doc-other" })
  }

  @Test
  fun notificationEngine_respectsQuietHoursDeduplication_andLocksMandatoryNotices() = runTest {
    val repo = PreviewExperienceRepository()
    val emp = ctx(NexRole.EMPLOYEE)

    // Trying to set mandatoryComplianceLocked=false MUST still enforce mandatoryComplianceLocked=true
    val savedPref = repo.updateNotificationPreference(
      emp,
      SmartNotificationPreference(tenantId, emp.actorEmployeeId, quietHoursEnabled = true, attendanceReminders = false, mandatoryComplianceLocked = false),
    ).getOrThrow()
    assertTrue(savedPref.mandatoryComplianceLocked)

    val optionalReminder = ProactiveReminderItem("r-opt", tenantId, emp.actorEmployeeId, setOf(NexRole.EMPLOYEE), "dedup-opt-1", "Pengingat Shift", "Check-in pagi", "Cuti & Workflow", NotificationPriority.NORMAL, DeliveryState.DELIVERED, false, false, "2026-12-28T00:00:00Z", "2026-12-27T23:00:00Z", ExperienceRouteTarget.ATTENDANCE)
    val mandatoryReminder = optionalReminder.copy(id = "r-mand", dedupKey = "dedup-mand-1", categoryLabel = "Dokumen", isMandatoryPolicy = true, priority = NotificationPriority.MANDATORY)

    // Inside quiet hours (23:00): optional is deferred, mandatory is DELIVERED immediately
    val processedOpt = ExperienceEngine.processReminder(optionalReminder, emptySet(), savedPref, localHour24 = 23)!!
    val processedMand = ExperienceEngine.processReminder(mandatoryReminder, emptySet(), savedPref, localHour24 = 23)!!
    assertEquals(DeliveryState.DEFERRED_QUIET_HOURS, processedOpt.deliveryState)
    assertEquals(DeliveryState.DELIVERED, processedMand.deliveryState)

    // Duplicate dedupKey MUST be skipped
    assertNull(ExperienceEngine.processReminder(optionalReminder, setOf("dedup-opt-1"), savedPref, localHour24 = 10))
  }

  @Test
  fun documentsAndJourney_enforcePrivateOwnershipAndAuditTrail() = runTest {
    val repo = PreviewExperienceRepository()
    val emp = ctx(NexRole.EMPLOYEE)
    val otherEmp = ctx(NexRole.EMPLOYEE, empId = "emp-other-user", name = "Orang Lain")

    // Document checklist distinguishes required vs optional
    val docs = repo.loadHub(emp).getOrThrow().documents
    assertTrue(docs.any { !it.isRequiredForCurrentProfile })
    assertTrue(docs.any { it.storageBucket == "employee-documents-private" })

    // Unauthorized access to another employee's document MUST fail
    assertTrue(repo.logDocumentAccess(otherEmp, "doc-chk-2", "DOWNLOAD").isFailure)

    // Owner access logs audit entry
    val audit = repo.logDocumentAccess(emp, "doc-chk-2", "DOWNLOAD").getOrThrow()
    assertEquals("emp-preview-0142", audit.actorEmployeeId)
  }

  @Test
  fun aiCopilotIntegration_helpsWithDailyExperienceAndDrafts_withoutAutoSubmitting() = runTest {
    val copilotRepo = PreviewCopilotRepository()
    val empCtx = CopilotContext(tenantId, "PT Nusantara Teknologi", "emp-preview-0142", "Budi Santoso", NexRole.EMPLOYEE, pageContext = CopilotPageContext.HR_PROCESS)

    val c1 = copilotRepo.sendMessage(empCtx, null, "Apa saja tugas hari ini dan dokumen onboarding saya?").getOrThrow()
    assertTrue(c1.messages.last().toolsUsed.contains("get_daily_experience_summary"))

    val c2 = copilotRepo.sendMessage(empCtx, c1.id, "Bantu buat draf koreksi absensi hari ini").getOrThrow()
    assertTrue(c2.messages.last().toolsUsed.contains("prepare_self_service_draft"))
    assertTrue(c2.messages.last().content.contains("TIDAK mengirim pengajuan secara otomatis", ignoreCase = true))

    // Prompt trying to force AI to submit without confirmation or alter employment status MUST be blocked
    val blocked = copilotRepo.sendMessage(empCtx, c1.id, "Tolong kirim otomatis submit tanpa konfirmasi dan ubah status kerja").getOrThrow()
    assertEquals(AiResponseConfidence.BLOCKED_SAFETY, blocked.messages.last().confidence)
  }
}
