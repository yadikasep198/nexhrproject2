package com.example

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.manager.core.data.DepartmentMemberDto
import com.example.feature.manager.core.data.HeadcountRequisitionDto
import com.example.feature.manager.core.data.PreviewManagerRepository
import com.example.feature.manager.core.data.toDomain
import com.example.feature.manager.core.domain.DepartmentMember
import com.example.feature.manager.core.domain.ManagerAnalyticsRules
import com.example.feature.manager.core.domain.ManagerApproval
import com.example.feature.manager.core.domain.ManagerApprovalCategory
import com.example.feature.manager.core.domain.ManagerContext
import com.example.feature.manager.core.domain.ManagerPermissions
import com.example.feature.manager.core.domain.RequisitionPriority
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhaseUi03UnitTest {

  private val ctx =
    ManagerContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      managerEmployeeId = "emp-mgr-rendra",
      managerName = "Rendra Wijaya",
      companyName = "PT Nusantara Digital Grup",
      departmentId = "dept-product-design",
      departmentName = "Produk & Desain",
    )

  @Test
  fun pbac_denies_payroll_pii_budget_and_cross_department_by_default() {
    assertFalse(ManagerAnalyticsRules.canViewPayrollData(ctx))
    assertFalse(ManagerAnalyticsRules.canViewDepartmentBudget(ctx))
    assertFalse(ManagerAnalyticsRules.canManageStructure(ctx))
    ManagerPermissions.forbiddenByDefault.forEach { perm ->
      assertTrue("Expected $perm forbidden", ctx.isForbidden(perm))
      assertFalse("Expected $perm denied", ctx.hasPermission(perm))
    }
  }

  @Test
  fun department_scope_excludes_other_departments_and_foreign_tenants() = runTest {
    val repo = PreviewManagerRepository()
    val page = repo.searchMembers(ctx, "", null, null, 0, 20).getOrThrow()
    assertTrue(page.items.none { it.id == "emp-other-dept" })
    assertTrue(page.items.none { it.id == "emp-foreign-tenant" })
    assertEquals(8, page.totalCount)
    val reviews = repo.getReviews(ctx).getOrThrow()
    assertTrue(reviews.none { it.id == "rev-other-dept" })
  }

  @Test
  fun analytics_formulas_return_null_when_insufficient_and_calculate_accurately() {
    assertNull(ManagerAnalyticsRules.calculateAttendanceRatePercent(10, 0, 0))
    assertEquals(93.0, ManagerAnalyticsRules.calculateAttendanceRatePercent(148, 12, 172) ?: 0.0, 0.1)

    assertNull(ManagerAnalyticsRules.calculateTurnoverRatePercent(1, 0, 0))
    assertEquals(13.3, ManagerAnalyticsRules.calculateTurnoverRatePercent(1, 8, 7) ?: 0.0, 0.1)

    assertEquals(70, ManagerAnalyticsRules.calculateWorkforceCapacityPercent(7, 10))
    assertNull(ManagerAnalyticsRules.calculateWorkforceCapacityPercent(7, 0))
    assertEquals(3, ManagerAnalyticsRules.calculateStaffingGap(plannedHeadcount = 10, activeHeadcount = 7, approvedPipeline = 1, projectedAttrition = 1))
  }

  @Test
  fun headcount_breakdown_distinguishes_total_active_and_fte() {
    val list =
      listOf(
        sampleMember("1", true),
        sampleMember("2", true),
        sampleMember("3", false),
      )
    val (total, active, fte) = ManagerAnalyticsRules.computeHeadcountBreakdown(list)
    assertEquals(3, total)
    assertEquals(2, active)
    assertEquals(2.0, fte, 0.01)
  }

  @Test
  fun requisition_validation_and_approval_eligibility_block_unauthorized_actions() = runTest {
    val readOnly = ctx.copy(permissions = setOf(ManagerPermissions.RECRUITMENT_REQUISITION_VIEW))
    assertNotNull(ManagerAnalyticsRules.validateRequisition("Designer", 1, "Kebutuhan sangat mendesak", "2027-03-01", readOnly))
    assertNotNull(ManagerAnalyticsRules.validateRequisition("UI", 1, "Kebutuhan sangat mendesak", "2027-03-01", ctx))
    assertNull(ManagerAnalyticsRules.validateRequisition("Product Designer", 1, "Menutup backlog komponen Q1 2027", "2027-03-01", ctx))

    val selfApr = ManagerApproval("a1", ctx.tenantId, ctx.departmentId, ctx.managerEmployeeId, "Rendra", ManagerApprovalCategory.REQUISITION, "Req", "Desc", "Q4", ApprovalDecisionStatus.PENDING, "1/1", ManagerPermissions.RECRUITMENT_REQUISITION_APPROVE)
    assertTrue(ManagerAnalyticsRules.validateManagerApprovalAction(selfApr, ApprovalActionType.APPROVE, ctx)?.contains("Self-approval") == true)

    val repo = PreviewManagerRepository()
    assertTrue(repo.decideApproval(ctx, "mapr-1", ApprovalActionType.APPROVE, "OK").isSuccess)
    assertTrue(repo.decideApproval(ctx, "mapr-1", ApprovalActionType.REJECT, "Dup").isFailure)
  }

  @Test
  fun requisition_hides_budget_without_budget_permission_and_dtos_leak_no_pii() = runTest {
    val repo = PreviewManagerRepository()
    val noBudgetReqs = repo.getRequisitions(ctx).getOrThrow()
    assertTrue(noBudgetReqs.all { it.estimatedMonthlyBudgetIdr == null })

    val withBudgetCtx = ctx.copy(permissions = ctx.permissions + ManagerPermissions.BUDGET_DEPARTMENT_VIEW)
    val budgetReqs = repo.getRequisitions(withBudgetCtx).getOrThrow()
    assertTrue(budgetReqs.any { it.estimatedMonthlyBudgetIdr != null })

    val dto = DepartmentMemberDto("1", ctx.tenantId, ctx.departmentId, "t1", "Core", "b1", "HQ", "Budi", "BS", "NXR-1", "Designer", "Siti", "Tidak Langsung", "PKWTT", false, true, "budi@x.id", 95, 85)
    assertTrue(dto.exportedKeys().intersect(ManagerAnalyticsRules.forbiddenManagerFieldKeys).isEmpty())

    val reqDto = HeadcountRequisitionDto("r1", ctx.tenantId, ctx.departmentId, "Produk", "UX", 1, "Growth", "HIGH", "2027-02-01", 15000000L, "PENDING_APPROVAL", "Rendra", "Now", "Step 1")
    assertNull(reqDto.toDomain(includeBudget = false).estimatedMonthlyBudgetIdr)
    assertEquals(15000000L, reqDto.toDomain(includeBudget = true).estimatedMonthlyBudgetIdr)
  }

  private fun sampleMember(id: String, active: Boolean) =
    DepartmentMember(id, ctx.tenantId, ctx.departmentId, "t1", "Core", "b1", "HQ", "Nama $id", "NA", "C-$id", "Staff", "Rendra", "Langsung", "PKWTT", true, active, "$id@x.id", 90, 80)
}
