package com.example

import com.example.core.model.NexRole
import com.example.feature.hr.core.domain.DocumentVerificationStatus
import com.example.feature.hr.core.domain.HrDocumentCategory
import com.example.feature.hr.corehr.domain.AuthAccountLinkState
import com.example.feature.hr.corehr.domain.CoreHrDocumentItem
import com.example.feature.hr.corehr.domain.CoreHrEmployeeMaster
import com.example.feature.hr.corehr.domain.CoreHrLifecycleEngine
import com.example.feature.hr.corehr.domain.CoreHrLifecycleState
import com.example.feature.hr.corehr.domain.EmployeeProfileSectionType
import com.example.feature.hr.corehr.domain.OffboardingExitType
import com.example.feature.hr.corehr.domain.OrgAssignmentChangeType
import com.example.feature.tenant.orgbuilder.data.PtNusaManufakturDemoSeed
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase01CoreHrLifecycleTest {

  private fun seedDemoPair() =
    PtNusaManufakturDemoSeed.buildDemoOrganization().let { org ->
      org to CoreHrLifecycleEngine.seedFromPhase00Org(org)
    }

  private fun resolveMigrationFile(): File {
    val direct = File("supabase/migrations/20261228_phase01_core_hr_lifecycle.sql")
    return if (direct.exists()) direct else File("app/supabase/migrations/20261228_phase01_core_hr_lifecycle.sql")
  }

  @Test
  fun `master data create, duplicate NIP rejection, seniority calculation, and personal update`() {
    val (org, store) = seedDemoPair()
    val newDraft =
      CoreHrEmployeeMaster(
        id = "nmi-emp-draft-100",
        tenantId = org.tenantId,
        employeeCode = "NMI-100",
        fullLegalName = "Dewi Anggraini",
        workEmail = "dewi.anggraini@nusa-manufaktur-demo.local",
        phoneNumber = "081234567890",
        branchId = "nmi-br-ho",
        departmentId = "nmi-dept-07",
        divisionId = "nmi-div-corp",
        positionId = "nmi-pos-hr-gen",
        jobLevelId = "nmi-lvl-staff",
        managerEmployeeId = "nmi-emp-13",
        hireDateIso = "2024-06-01",
      )

    val created = CoreHrLifecycleEngine.createEmployeeDraft(store, org, "nmi-emp-13", NexRole.HR_MANAGER, newDraft)
    assertTrue(created.isSuccess)
    val s1 = created.getOrThrow()
    assertEquals(21, s1.employees.size)
    assertEquals(CoreHrLifecycleState.DRAFT, s1.employees.first { it.id == "nmi-emp-draft-100" }.lifecycleState)
    assertEquals("2 tahun 6 bulan", CoreHrLifecycleEngine.calculateSeniorityLabel("2024-06-01", "2026-12-28"))

    // Duplicate NIP in same tenant must fail
    val dup = CoreHrLifecycleEngine.createEmployeeDraft(s1, org, "nmi-emp-13", NexRole.HR_MANAGER, newDraft.copy(id = "nmi-emp-draft-101"))
    assertTrue(dup.isFailure)

    // Cross-tenant creation must fail
    val crossTenant = CoreHrLifecycleEngine.createEmployeeDraft(s1, org, "nmi-emp-13", NexRole.HR_MANAGER, newDraft.copy(id = "x", employeeCode = "X-1", tenantId = "other-tenant"))
    assertTrue(crossTenant.isFailure)

    // Permitted personal update succeeds for self
    val updated = CoreHrLifecycleEngine.updatePermittedPersonalFields(s1, "nmi-emp-draft-100", NexRole.EMPLOYEE, "nmi-emp-draft-100", preferredName = "Dewi", phoneNumber = "081299998888")
    assertTrue(updated.isSuccess)
    assertEquals("081299998888", updated.getOrThrow().employees.first { it.id == "nmi-emp-draft-100" }.phoneNumber)
  }

  @Test
  fun `11-state lifecycle transitions, invalid transition rejection, and 14-stage onboarding`() {
    val (org, store) = seedDemoPair()
    val draftEmp =
      CoreHrEmployeeMaster(
        id = "nmi-emp-onb-01",
        tenantId = org.tenantId,
        employeeCode = "NMI-201",
        fullLegalName = "Rendra Pratama",
        workEmail = "rendra@nusa-manufaktur-demo.local",
        phoneNumber = "081200001111",
        emergencyContactName = "Ibu Sari",
        branchId = "nmi-br-fac",
        departmentId = "nmi-dept-01",
        divisionId = "nmi-div-ops",
        positionId = "nmi-pos-prd-op",
        jobLevelId = "nmi-lvl-staff",
        managerEmployeeId = "nmi-emp-01",
      )
    var s = CoreHrLifecycleEngine.createEmployeeDraft(store, org, "nmi-emp-13", NexRole.HR_MANAGER, draftEmp).getOrThrow()

    // Direct DRAFT -> ACTIVE must be rejected
    assertTrue(CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", CoreHrLifecycleState.ACTIVE, "2026-12-28", "Bypass").isFailure)

    // Valid onboarding sequence: DRAFT -> PENDING_REVIEW -> APPROVED -> ACTIVE
    s = CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", CoreHrLifecycleState.PENDING_REVIEW, "2026-12-28", "Verifikasi berkas").getOrThrow()
    s = CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", CoreHrLifecycleState.APPROVED, "2026-12-28", "Disetujui HR Manager").getOrThrow()
    s = CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", CoreHrLifecycleState.ACTIVE, "2026-12-28", "Hari pertama kerja").getOrThrow()

    // Explicit role & account link (creating employee did NOT auto-grant auth/role)
    assertNull(s.employees.first { it.id == "nmi-emp-onb-01" }.linkedApplicationRole)
    assertTrue(CoreHrLifecycleEngine.linkEmployeeAuthAccount(s, "nmi-emp-13", NexRole.TENANT_OWNER, "nmi-emp-onb-01", "auth-x", NexRole.PLATFORM_SUPER_ADMIN).isFailure)
    s = CoreHrLifecycleEngine.linkEmployeeAuthAccount(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", "auth-nmi-201", NexRole.EMPLOYEE).getOrThrow()

    // Upload a doc to complete all 14 stages
    s = CoreHrLifecycleEngine.uploadEmployeeDocument(
      s, "nmi-emp-13", NexRole.HR_MANAGER,
      CoreHrDocumentItem("doc-onb-1", org.tenantId, "nmi-emp-onb-01", HrDocumentCategory.KONTRAK, null, "Kontrak PKWT", "2026-12-28", "2027-12-28", isPrivate = true, privateStoragePath = "${org.tenantId}/nmi-201/kontrak.pdf"),
      fileSizeBytes = 102_400L,
    ).getOrThrow()

    val checklist = CoreHrLifecycleEngine.buildOnboardingChecklist(s, org, "nmi-emp-onb-01").getOrThrow()
    assertEquals(14, checklist.stages.size)
    assertEquals(14, checklist.completedStagesCount)

    // Leave -> Active -> Suspended -> Terminated -> Archived (and ARCHIVED is terminal)
    s = CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", CoreHrLifecycleState.ON_LEAVE, "2026-12-29", "Cuti tahunan").getOrThrow()
    s = CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", CoreHrLifecycleState.ACTIVE, "2027-01-04", "Kembali bekerja").getOrThrow()
    s = CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", CoreHrLifecycleState.SUSPENDED, "2027-01-10", "Investigasi disiplin").getOrThrow()
    s = CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", CoreHrLifecycleState.TERMINATED, "2027-01-20", "Pelanggaran berat").getOrThrow()
    s = CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", CoreHrLifecycleState.ARCHIVED, "2027-01-31", "Arsip pasca terminasi").getOrThrow()
    assertTrue(CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-onb-01", CoreHrLifecycleState.ACTIVE, "2027-02-01", "Re-activate").isFailure)

    // Unauthorized actor cannot transition lifecycle
    assertTrue(CoreHrLifecycleEngine.transitionLifecycle(s, "nmi-emp-02", NexRole.EMPLOYEE, "nmi-emp-02", CoreHrLifecycleState.ON_LEAVE, "2026-12-28", "Self").isFailure)
  }

  @Test
  fun `effective-dated transfers preserve historical records and handle scheduled future moves`() {
    val (org, store) = seedDemoPair()

    // Immediate transfer of Agus (nmi-emp-02) to QC department
    val afterTransfer = CoreHrLifecycleEngine.executeTransfer(
      store = store,
      org = org,
      actorId = "nmi-emp-13",
      actorRole = NexRole.HR_MANAGER,
      employeeId = "nmi-emp-02",
      changeType = OrgAssignmentChangeType.DEPARTMENT_TRANSFER,
      newBranchId = "nmi-br-fac",
      newDepartmentId = "nmi-dept-02",
      newPositionId = "nmi-pos-qc-insp",
      newJobLevelId = "nmi-lvl-staff",
      newManagerEmployeeId = "nmi-emp-03",
      effectiveDateIso = "2026-12-28",
      todayIso = "2026-12-28",
      reason = "Rotasi inspeksi kualitas",
    ).getOrThrow()

    val history = afterTransfer.assignmentHistory.filter { it.employeeId == "nmi-emp-02" }
    assertEquals(2, history.size)
    // Old assignment must remain intact with effectiveToIso set (never overwritten!)
    assertFalse(history[0].isCurrent)
    assertEquals("nmi-dept-01", history[0].departmentId)
    assertEquals("2026-12-28", history[0].effectiveToIso)
    assertTrue(history[1].isCurrent)
    assertEquals("nmi-dept-02", history[1].departmentId)

    // Scheduled future transfer keeps current active assignment until future date
    val withFuture = CoreHrLifecycleEngine.executeTransfer(
      store = afterTransfer,
      org = org,
      actorId = "nmi-emp-13",
      actorRole = NexRole.HR_MANAGER,
      employeeId = "nmi-emp-02",
      changeType = OrgAssignmentChangeType.BRANCH_TRANSFER,
      newBranchId = "nmi-br-ho",
      newDepartmentId = "nmi-dept-07",
      newPositionId = "nmi-pos-hr-gen",
      newJobLevelId = "nmi-lvl-staff",
      newManagerEmployeeId = "nmi-emp-13",
      effectiveDateIso = "2027-02-01",
      todayIso = "2026-12-28",
      reason = "Promosi terjadwal ke HO",
    ).getOrThrow()

    val empNow = withFuture.employees.first { it.id == "nmi-emp-02" }
    assertEquals("nmi-dept-02", empNow.departmentId) // still current until 2027-02-01
    val futureHist = withFuture.assignmentHistory.filter { it.employeeId == "nmi-emp-02" }
    assertEquals(3, futureHist.size)
    assertTrue(futureHist.last().isScheduledFuture)
    assertFalse(futureHist.last().isCurrent)

    // Circular reporting loop rejected (nmi-emp-07 -> nmi-emp-01 when 01 reports to 07)
    val cycleAttempt = CoreHrLifecycleEngine.executeTransfer(
      store = withFuture,
      org = org,
      actorId = "nmi-emp-13",
      actorRole = NexRole.HR_MANAGER,
      employeeId = "nmi-emp-07",
      changeType = OrgAssignmentChangeType.MANAGER_CHANGE,
      newManagerEmployeeId = "nmi-emp-01",
      effectiveDateIso = "2026-12-28",
      reason = "Circular test",
    )
    assertTrue(cycleAttempt.isFailure)
  }

  @Test
  fun `private document upload, HR verification, role-scoped download, and expiry alerts`() {
    val (org, store) = seedDemoPair()

    // Public URL must be rejected
    val publicUrlReject = CoreHrLifecycleEngine.uploadEmployeeDocument(
      store, "nmi-emp-13", NexRole.HR_MANAGER,
      CoreHrDocumentItem("doc-pub", org.tenantId, "nmi-emp-02", HrDocumentCategory.KTP, null, "KTP", "2026-01-01", isPrivate = false, privateStoragePath = "https://cdn.public/ktp.pdf"),
      fileSizeBytes = 1000L,
    )
    assertTrue(publicUrlReject.isFailure)

    val doc = CoreHrDocumentItem("doc-ktp-02", org.tenantId, "nmi-emp-02", HrDocumentCategory.KTP, null, "KTP Agus", "2025-01-01", "2027-01-15", isPrivate = true, privateStoragePath = "${org.tenantId}/nmi-002/ktp.pdf")
    var s = CoreHrLifecycleEngine.uploadEmployeeDocument(store, "nmi-emp-13", NexRole.HR_MANAGER, doc, 220_000L).getOrThrow()
    s = CoreHrLifecycleEngine.verifyEmployeeDocument(s, "nmi-emp-13", NexRole.HR_MANAGER, "doc-ktp-02", approve = true).getOrThrow()
    assertEquals(DocumentVerificationStatus.VERIFIED, s.documents.first { it.id == "doc-ktp-02" }.verificationStatus)

    // Owner and HR can download private doc; Payroll cannot download personal KTP
    assertTrue(CoreHrLifecycleEngine.requestDocumentDownload(s, org.tenantId, "nmi-emp-02", NexRole.EMPLOYEE, "doc-ktp-02").isSuccess)
    assertTrue(CoreHrLifecycleEngine.requestDocumentDownload(s, org.tenantId, "nmi-emp-13", NexRole.HR_MANAGER, "doc-ktp-02").isSuccess)
    assertTrue(CoreHrLifecycleEngine.requestDocumentDownload(s, org.tenantId, "nmi-emp-15", NexRole.PAYROLL_ADMIN, "doc-ktp-02").isFailure)
    assertTrue(CoreHrLifecycleEngine.requestDocumentDownload(s, "other-tenant", "nmi-emp-13", NexRole.HR_MANAGER, "doc-ktp-02").isFailure)

    val expiring = CoreHrLifecycleEngine.findExpiringDocuments(s, "2027-01-31")
    assertEquals(1, expiring.size)
  }

  @Test
  fun `staged csv bulk import handles partial failures and safe retry recovers invalid rows`() {
    val (org, store) = seedDemoPair()
    val csv = """
      employee_code,full_name,email,department,branch,position,job_level,manager_code,join_date
      NMI-301,Sinta Dewi,sinta.dewi@nusa-manufaktur-demo.local,PRD,NMI-FAC,PRD-OP,LVL-STAFF,NMI-001,2026-12-28
      NMI-002,Duplikat Agus,dup.agus@nusa-manufaktur-demo.local,PRD,NMI-FAC,PRD-OP,LVL-STAFF,NMI-001,2026-12-28
      NMI-302,Budi Invalid,not-an-email,PRD,NMI-FAC,PRD-OP,LVL-STAFF,NMI-001,2026-12-28
    """.trimIndent()

    val (afterImport, res1) = CoreHrLifecycleEngine.stageAndImportBulkCsv(store, org, "nmi-emp-13", NexRole.HR_MANAGER, csv).getOrThrow()
    assertEquals(3, res1.totalRows)
    assertEquals(1, res1.importedCount)
    assertEquals(1, res1.duplicateCount)
    assertEquals(2, res1.failedCount)
    assertEquals(21, afterImport.employees.size)

    // Fix ONLY NMI-302 and safely retry failed row without duplicating NMI-301
    val corrected = res1.failedRows.filter { it.employeeCode == "NMI-302" }.map {
      it.copy(workEmail = "budi.valid@nusa-manufaktur-demo.local", errors = emptyList())
    }
    val (afterRetry, res2) = CoreHrLifecycleEngine.retryFailedImportRows(afterImport, org, "nmi-emp-13", NexRole.HR_MANAGER, corrected).getOrThrow()
    assertEquals(1, res2.importedCount)
    assertEquals(0, res2.failedCount)
    assertEquals(22, afterRetry.employees.size)
  }

  @Test
  fun `offboarding clearance and account revocation remain decoupled from employee archival`() {
    val (_, store) = seedDemoPair()
    var s = CoreHrLifecycleEngine.initiateOffboarding(
      store, "nmi-emp-13", NexRole.HR_MANAGER, "nmi-emp-18",
      OffboardingExitType.VOLUNTARY_RESIGNATION, "Melanjutkan studi S2", "2026-12-28", "2027-01-31", 30,
    ).getOrThrow()

    val offId = s.offboardingRecords.first().id
    // Uncompleted clearance blocks completion
    assertTrue(CoreHrLifecycleEngine.completeOffboardingAndRevokeAccess(s, "nmi-emp-13", NexRole.HR_MANAGER, offId).isFailure)

    // Complete clearance checklist
    val cleared = s.offboardingRecords.first().let { rec -> rec.copy(clearanceItems = rec.clearanceItems.map { it.copy(isCompleted = true) }) }
    s = s.copy(offboardingRecords = listOf(cleared))
    s = CoreHrLifecycleEngine.completeOffboardingAndRevokeAccess(s, "nmi-emp-13", NexRole.HR_MANAGER, offId).getOrThrow()

    val emp = s.employees.first { it.id == "nmi-emp-18" }
    assertEquals(AuthAccountLinkState.REVOKED, emp.authAccountStatus)
    assertEquals(CoreHrLifecycleState.RESIGNED, emp.lifecycleState) // Not auto-deleted or forcibly archived!
    assertTrue(s.assignmentHistory.any { it.employeeId == "nmi-emp-18" })
  }

  @Test
  fun `directory pagination, 6-role profile visibility, self-service blocklist, and deduplicated reminders`() {
    val (org, store) = seedDemoPair()

    // Directory tenant isolation & pagination
    assertTrue(CoreHrLifecycleEngine.searchDirectory(store, "other-tenant").isFailure)
    val page0 = CoreHrLifecycleEngine.searchDirectory(store, org.tenantId, departmentId = "nmi-dept-01", page = 0, pageSize = 10).getOrThrow()
    assertEquals(2, page0.size)

    // 6-Role Profile Visibility Checks (no PLATFORM_SUPER_ADMIN in Android)
    assertTrue(CoreHrLifecycleEngine.buildAuthorizedProfileView(store, org.tenantId, "sa", NexRole.PLATFORM_SUPER_ADMIN, "nmi-emp-02").isFailure)
    val empSelf = CoreHrLifecycleEngine.buildAuthorizedProfileView(store, org.tenantId, "nmi-emp-02", NexRole.EMPLOYEE, "nmi-emp-02").getOrThrow()
    assertEquals(EmployeeProfileSectionType.entries.size, empSelf.visibleSections.size)
    // Employee viewing peer outside scope fails
    assertTrue(CoreHrLifecycleEngine.buildAuthorizedProfileView(store, org.tenantId, "nmi-emp-02", NexRole.EMPLOYEE, "nmi-emp-04").isFailure)
    // Supervisor only sees limited operational sections for direct report
    val spvView = CoreHrLifecycleEngine.buildAuthorizedProfileView(store, org.tenantId, "nmi-emp-01", NexRole.SUPERVISOR, "nmi-emp-02", viewerDirectReportIds = setOf("nmi-emp-02")).getOrThrow()
    assertFalse(spvView.canViewPayrollFields)
    assertFalse(EmployeeProfileSectionType.PAYROLL_SUMMARY in spvView.visibleSections)
    // Payroll sees payroll summary but not HR restricted personal fields
    val payView = CoreHrLifecycleEngine.buildAuthorizedProfileView(store, org.tenantId, "nmi-emp-15", NexRole.PAYROLL_ADMIN, "nmi-emp-02").getOrThrow()
    assertTrue(payView.canViewPayrollFields)
    assertNull(payView.addressVisible)

    // Self-service blocklist: prohibited fields blocked, permitted fields queued
    for (blockedField in listOf("employee_code", "employment_status", "payroll_config", "application_role", "permissions", "contract_status", "employment_history")) {
      assertTrue(CoreHrLifecycleEngine.submitSelfServiceCorrection(store, "nmi-emp-02", blockedField, "HACK", "Valid length reason").isFailure)
    }
    assertTrue(CoreHrLifecycleEngine.submitSelfServiceCorrection(store, "nmi-emp-02", "phone_number", "081233445566", "Pergantian nomor aktif").isSuccess)

    // Deduplicated reminders do not duplicate on second run
    val (sRem1, r1) = CoreHrLifecycleEngine.generateDeduplicatedReminders(store)
    assertTrue(r1.isNotEmpty())
    val (_, r2) = CoreHrLifecycleEngine.generateDeduplicatedReminders(sRem1)
    assertEquals(0, r2.size)
  }

  @Test
  fun `phase 01 sql migration enforces 11 states, rls, zero anon, and hardened rpcs`() {
    val sqlFile = resolveMigrationFile()
    assertTrue("Migration 20261228_phase01_core_hr_lifecycle.sql missing", sqlFile.exists())
    val sql = sqlFile.readText()
    val nonCommentSql = sql.lines().filterNot { it.trim().startsWith("--") }.joinToString("\n")

    listOf(
      "DRAFT", "PENDING_REVIEW", "APPROVED", "ACTIVE", "ON_LEAVE", "SUSPENDED",
      "RESIGNATION_SUBMITTED", "NOTICE_PERIOD", "RESIGNED", "TERMINATED", "ARCHIVED",
    ).forEach { state ->
      assertTrue("Missing lifecycle state $state", sql.contains("'$state'"))
    }
    assertFalse("Must have zero TO anon policies in SQL statements", Regex("\\bTO\\s+anon\\b", RegexOption.IGNORE_CASE).containsMatchIn(nonCommentSql))
    assertTrue(sql.contains("public.employee_org_assignments"))
    assertTrue(sql.contains("public.employee_lifecycle_events"))
    assertTrue(sql.contains("public.employee_profile_correction_requests"))
    assertTrue(sql.contains("public.employee_document_versions"))
    assertTrue(sql.contains("public.employee_import_batches"))
    assertTrue(sql.contains("public.employee_import_rows"))
    assertTrue(sql.contains("rpc_transition_employee_lifecycle"))
    assertTrue(sql.contains("rpc_manage_employee_account_link"))
    assertTrue(sql.contains("rpc_transfer_employee_assignment"))
    assertTrue(sql.contains("rpc_request_employee_document_access"))
  }
}
