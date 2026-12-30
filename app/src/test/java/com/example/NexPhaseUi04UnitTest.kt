package com.example

import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.hr.core.data.HrEmployeeSummaryDto
import com.example.feature.hr.core.data.PreviewHrRepository
import com.example.feature.hr.core.data.toDomain
import com.example.feature.hr.core.domain.ContractStatus
import com.example.feature.hr.core.domain.HrCase
import com.example.feature.hr.core.domain.HrCaseCategory
import com.example.feature.hr.core.domain.HrCaseStatus
import com.example.feature.hr.core.domain.HrContext
import com.example.feature.hr.core.domain.HrDomainRules
import com.example.feature.hr.core.domain.HrPermissions
import com.example.feature.hr.core.domain.OffboardingStatus
import com.example.feature.supervisor.core.domain.ApprovalActionType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhaseUi04UnitTest {

  private val managerCtx =
    HrContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyId = "comp-nusantara-01",
      companyName = "PT Nusantara Digital Grup",
      actorEmployeeId = "emp-hr-mgr-dina",
      actorName = "Dina Aulia",
      activeRole = NexRole.HR_MANAGER,
      isCompanyWideScope = true,
      permissions = HrPermissions.defaultHrManagerPermissions,
    )

  private val adminCtx =
    HrContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyId = "comp-nusantara-01",
      companyName = "PT Nusantara Digital Grup",
      actorEmployeeId = "emp-hr-admin-rina",
      actorName = "Rina Kusuma",
      activeRole = NexRole.HR_ADMIN,
      isCompanyWideScope = false,
      permissions = HrPermissions.defaultHrAdminPermissions,
    )

  @Test
  fun pbac_separates_hr_admin_and_manager_and_denies_payroll_and_super_admin() {
    assertFalse(adminCtx.hasPermission(HrPermissions.CONTRACT_APPROVE))
    assertFalse(adminCtx.hasPermission(HrPermissions.PROCESS_APPROVE))
    assertFalse(adminCtx.hasPermission(HrPermissions.ORG_MANAGE))
    assertFalse(adminCtx.hasPermission(HrPermissions.CASE_VIEW_ALL))
    assertFalse(adminCtx.hasPermission(HrPermissions.ANALYTICS_VIEW))
    assertFalse(adminCtx.hasPermission(HrPermissions.RECRUITMENT_APPROVE))

    assertTrue(managerCtx.hasPermission(HrPermissions.CONTRACT_APPROVE))
    assertTrue(managerCtx.hasPermission(HrPermissions.PROCESS_APPROVE))
    assertTrue(managerCtx.hasPermission(HrPermissions.ORG_MANAGE))
    assertTrue(managerCtx.hasPermission(HrPermissions.CASE_VIEW_ALL))
    assertTrue(managerCtx.hasPermission(HrPermissions.ANALYTICS_VIEW))

    HrPermissions.forbiddenByDefault.forEach { forbidden ->
      assertTrue("HR Admin must forbid $forbidden", adminCtx.isForbidden(forbidden))
      assertTrue("HR Manager must forbid $forbidden", managerCtx.isForbidden(forbidden))
    }
  }

  @Test
  fun uu_pdp_masking_hides_raw_nik_npwp_and_bank_account() {
    assertEquals("3174********0142", HrDomainRules.maskNik("3174012345670142"))
    assertEquals("****", HrDomainRules.maskNik("12345"))
    assertNull(HrDomainRules.maskNik("  "))

    assertEquals("09.***.***.*-000", HrDomainRules.maskNpwp("09.123.456.7-891.000"))
    assertEquals("******9876", HrDomainRules.maskBankAccount("1234569876"))
  }

  @Test
  fun tenant_and_branch_department_scope_isolates_foreign_records() = runTest {
    val repo = PreviewHrRepository()
    val mgrPage = repo.searchEmployees(managerCtx, "", null, null, null, null, null, true, 0, 20).getOrThrow()
    assertTrue(mgrPage.items.none { it.id == "emp-foreign-tenant" })
    assertEquals(5, mgrPage.totalCount)

    assertFalse(HrDomainRules.isWithinHrScope("tenant-other-999", "wp-jakarta-hq", "dept-product-design", managerCtx))
    assertFalse(HrDomainRules.isWithinHrScope(adminCtx.tenantId, "wp-surabaya-unscoped", "dept-product-design", adminCtx))
    assertTrue(HrDomainRules.isWithinHrScope(adminCtx.tenantId, "wp-jakarta-hq", "dept-product-design", adminCtx))
  }

  @Test
  fun employee_creation_validation_blocks_invalid_input_and_missing_permission() {
    val readOnly = adminCtx.copy(permissions = setOf(HrPermissions.EMPLOYEE_VIEW))
    assertNotNull(HrDomainRules.validateNewEmployee("Dewi Lestari", "NXR-2026-099", "HR Staff", "dewi@x.id", readOnly))
    assertNotNull(HrDomainRules.validateNewEmployee("Al", "NXR-2026-099", "HR Staff", "dewi@x.id", adminCtx))
    assertNotNull(HrDomainRules.validateNewEmployee("Dewi Lestari", "NXR", "HR Staff", "dewi@x.id", adminCtx))
    assertNotNull(HrDomainRules.validateNewEmployee("Dewi Lestari", "NXR-2026-099", "H", "dewi@x.id", adminCtx))
    assertNotNull(HrDomainRules.validateNewEmployee("Dewi Lestari", "NXR-2026-099", "HR Staff", "invalid-email", adminCtx))
    assertNull(HrDomainRules.validateNewEmployee("Dewi Lestari", "NXR-2026-099", "HR Staff", "dewi@nusantaradigital.id", adminCtx))
  }

  @Test
  fun contract_and_offboarding_state_machines_enforce_approvals_and_clearance() {
    // HR Admin cannot approve contract directly
    assertNotNull(HrDomainRules.validateContractTransition(ContractStatus.PENDING_APPROVAL, ContractStatus.APPROVED, adminCtx))
    // HR Manager can approve PENDING_APPROVAL -> APPROVED, cannot skip DRAFT -> ACTIVE
    assertNull(HrDomainRules.validateContractTransition(ContractStatus.PENDING_APPROVAL, ContractStatus.APPROVED, managerCtx))
    assertNotNull(HrDomainRules.validateContractTransition(ContractStatus.DRAFT, ContractStatus.ACTIVE, managerCtx))
    assertNotNull(HrDomainRules.validateContractTransition(ContractStatus.EXPIRING_SOON, ContractStatus.ACTIVE, managerCtx))

    // Offboarding cannot complete without all clearance tasks done
    assertNotNull(HrDomainRules.validateOffboardingTransition(OffboardingStatus.WAITING_FOR_CLEARANCE, OffboardingStatus.COMPLETED, allClearanceTasksDone = false))
    assertNull(HrDomainRules.validateOffboardingTransition(OffboardingStatus.WAITING_FOR_CLEARANCE, OffboardingStatus.COMPLETED, allClearanceTasksDone = true))
    assertNotNull(HrDomainRules.validateOffboardingTransition(OffboardingStatus.REQUESTED, OffboardingStatus.COMPLETED, allClearanceTasksDone = true))
  }

  @Test
  fun document_upload_validation_enforces_private_bucket_type_and_size() {
    assertNull(HrDomainRules.validateDocumentUpload("ktp.pdf", 250_000L, "hr-private/t1/emp-1/ktp.pdf", adminCtx))
    assertNotNull(HrDomainRules.validateDocumentUpload("malware.exe", 50_000L, "hr-private/t1/emp-1/m.exe", adminCtx))
    assertNotNull(HrDomainRules.validateDocumentUpload("big.pdf", HrDomainRules.MAX_DOCUMENT_BYTES + 1L, "hr-private/t1/emp-1/big.pdf", adminCtx))
    assertNotNull(HrDomainRules.validateDocumentUpload("ktp.pdf", 100_000L, "https://public.example.com/ktp.pdf", adminCtx))
    assertNotNull(HrDomainRules.validateDocumentUpload("ktp.pdf", 100_000L, "hr-private/public/ktp.pdf", adminCtx))
  }

  @Test
  fun onboarding_completion_blocks_until_mandatory_tasks_are_done() = runTest {
    val repo = PreviewHrRepository()
    // ot-4 is mandatory and initially incomplete
    val failRes = repo.completeOnboarding(adminCtx, "onb-1")
    assertTrue(failRes.isFailure)

    // Complete ot-4 (mandatory) while leaving ot-8 (optional) open
    repo.toggleOnboardingTask(adminCtx, "onb-1", "ot-4").getOrThrow()
    val okRes = repo.completeOnboarding(adminCtx, "onb-1")
    assertTrue(okRes.isSuccess)
  }

  @Test
  fun hr_process_blocks_self_approval_unauthorized_role_and_duplicates() = runTest {
    val repo = PreviewHrRepository()
    // HR Admin lacks PROCESS_APPROVE
    assertTrue(repo.decideProcessRequest(adminCtx, "hrp-2", ApprovalActionType.APPROVE, "OK").isFailure)

    // Self-approval guard: Rina cannot approve her own request even if granted PROCESS_APPROVE
    val adminWithApprove = adminCtx.copy(permissions = adminCtx.permissions + HrPermissions.PROCESS_APPROVE)
    assertTrue(repo.decideProcessRequest(adminWithApprove, "hrp-1", ApprovalActionType.APPROVE, "Self").isFailure)

    // HR Manager approves once, second decision is blocked
    assertTrue(repo.decideProcessRequest(managerCtx, "hrp-1", ApprovalActionType.APPROVE, "OK").isSuccess)
    assertTrue(repo.decideProcessRequest(managerCtx, "hrp-1", ApprovalActionType.REJECT, "Dup").isFailure)
  }

  @Test
  fun hr_cases_enforce_case_level_isolation_and_tenant_boundary() = runTest {
    val repo = PreviewHrRepository()
    val adminCases = repo.getHrCases(adminCtx).getOrThrow()
    assertEquals(listOf("case-assigned-1"), adminCases.map { it.id })

    val managerCases = repo.getHrCases(managerCtx).getOrThrow()
    assertTrue(managerCases.any { it.id == "case-assigned-1" })
    assertTrue(managerCases.any { it.id == "case-unassigned-secret" })
    assertTrue(managerCases.none { it.id == "case-foreign" })

    val foreignCase = HrCase("cf", "tenant-other-999", "b", "d", HrCaseCategory.OTHER, "2026-12-20", "X", managerCtx.actorEmployeeId, "Dina", HrCaseStatus.OPEN, "Secret", null)
    assertFalse(HrDomainRules.canAccessHrCase(foreignCase, managerCtx))
  }

  @Test
  fun document_completeness_formula_and_dto_zero_unmasked_leak() {
    assertNull(HrDomainRules.calculateDocumentCompletenessPercent(2, 0))
    assertEquals(66, HrDomainRules.calculateDocumentCompletenessPercent(2, 3))
    assertEquals(100, HrDomainRules.calculateDocumentCompletenessPercent(5, 3))

    val dto =
      HrEmployeeSummaryDto(
        id = "e1",
        tenant_id = AttendancePreviewSeed.TENANT_ID,
        branch_id = "wp-jakarta-hq",
        department_id = "dept-product-design",
        full_name = "Budi Santoso",
        initials = "BS",
        employee_code = "NXR-001",
        job_title = "Designer",
        department_name = "Produk & Desain",
        branch_name = "Jakarta HQ",
        manager_name = "Siti",
        employment_status = "Aktif",
        employment_type = "PKWTT",
        contract_status = "ACTIVE",
        join_date_iso = "2023-03-01",
        work_email = "budi@x.id",
        work_phone = "+62",
        masked_nik = "3174012345670142",
        masked_npwp = "091234567891000",
      )
    assertTrue(dto.exportedKeys().intersect(HrDomainRules.forbiddenUnmaskedFields).isEmpty())

    val masked = dto.toDomain(includeMaskedSensitive = true)
    assertEquals("3174********0142", masked.maskedNik)
    assertEquals("09.***.***.*-000", masked.maskedNpwp)

    val hidden = dto.toDomain(includeMaskedSensitive = false)
    assertNull(hidden.maskedNik)
    assertNull(hidden.maskedNpwp)
  }
}
