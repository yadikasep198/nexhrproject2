package com.example

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.supervisor.core.data.ApprovalItemDto
import com.example.feature.supervisor.core.data.PreviewSupervisorRepository
import com.example.feature.supervisor.core.data.TeamMemberDto
import com.example.feature.supervisor.core.data.toDomain
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.supervisor.core.domain.ApprovalCategory
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus
import com.example.feature.supervisor.core.domain.ApprovalItem
import com.example.feature.supervisor.core.domain.ShiftAssignment
import com.example.feature.supervisor.core.domain.SupervisorContext
import com.example.feature.supervisor.core.domain.SupervisorPermissions
import com.example.feature.supervisor.core.domain.SupervisorSecurityRules
import com.example.feature.supervisor.core.domain.TeamAttendanceState
import com.example.feature.supervisor.core.domain.TeamMember
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhaseUi02UnitTest {

  private val defaultCtx =
    SupervisorContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      supervisorEmployeeId = "emp-supervisor-siti",
      supervisorName = "Siti Rahmawati",
      companyName = "PT Nusantara Digital Grup",
      branchId = "wp-jakarta-hq",
      branchName = "Jakarta HQ",
      departmentId = "dept-product-design",
      departmentName = "Produk & Desain",
    )

  @Test
  fun pbac_blocks_forbidden_payroll_and_tenant_permissions_by_default() {
    assertFalse(SupervisorSecurityRules.canViewPayrollData(defaultCtx))
    SupervisorPermissions.forbiddenByDefault.forEach { perm ->
      assertTrue("Expected $perm forbidden by default", defaultCtx.isForbidden(perm))
      assertFalse("Expected $perm denied", defaultCtx.hasPermission(perm))
    }
    assertTrue(defaultCtx.hasPermission(SupervisorPermissions.TEAM_VIEW))
    assertTrue(defaultCtx.hasPermission(SupervisorPermissions.APPROVAL_ACTION))
  }

  @Test
  fun team_scope_filters_out_other_teams_and_foreign_tenants() {
    val members =
      listOf(
        sampleMember("m1", defaultCtx.tenantId, "team-design-core"),
        sampleMember("m2", defaultCtx.tenantId, "team-finance-99"),
        sampleMember("m3", "tenant-foreign", "team-design-core"),
      )
    val visible = SupervisorSecurityRules.filterMembersInScope(members, defaultCtx)
    assertEquals(listOf("m1"), visible.map { it.id })
  }

  @Test
  fun repository_search_excludes_out_of_scope_and_cross_tenant_seed_records() = runTest {
    val repo = PreviewSupervisorRepository()
    val result = repo.searchTeamMembers(defaultCtx, "", null, null, null, 0, 20).getOrThrow()
    assertTrue(result.items.none { it.id == "emp-other-team" })
    assertTrue(result.items.none { it.id == "emp-foreign-tenant" })
    assertEquals(6, result.totalCount)
  }

  @Test
  fun pre_shift_member_stays_not_checked_in_never_absent_early() {
    val state =
      SupervisorSecurityRules.resolveAttendanceState(
        hasApprovedLeave = false,
        isOffDay = false,
        hasCheckIn = false,
        lateMinutes = 0,
        currentTime = AttendanceClockTime(8, 30),
        shiftStart = AttendanceClockTime(13, 0),
        graceCutoffMinutes = 60,
      )
    assertEquals(TeamAttendanceState.NOT_CHECKED_IN, state)

    val absentAfterCutoff =
      SupervisorSecurityRules.resolveAttendanceState(
        hasApprovedLeave = false,
        isOffDay = false,
        hasCheckIn = false,
        lateMinutes = 0,
        currentTime = AttendanceClockTime(14, 15),
        shiftStart = AttendanceClockTime(13, 0),
        graceCutoffMinutes = 60,
      )
    assertEquals(TeamAttendanceState.ABSENT, absentAfterCutoff)
  }

  @Test
  fun overnight_shift_conflict_and_minimum_rest_rules_work() {
    val existing =
      listOf(
        ShiftAssignment(
          id = "a1",
          tenantId = defaultCtx.tenantId,
          teamId = "team-design-core",
          memberId = "emp-1",
          memberName = "Gilang",
          date = AttendanceDate(2026, 12, 27),
          shiftCode = "SFT-M",
          shiftName = "Malam",
          startTime = AttendanceClockTime(22, 0),
          endTime = AttendanceClockTime(6, 0),
          isOvernight = true,
          branchId = "wp-jakarta-hq",
          branchName = "Jakarta HQ",
        )
      )
    val sameDayConflict = existing.first().copy(id = "a2")
    assertNotNull(SupervisorSecurityRules.validateShiftAssignment(sameDayConflict, existing))

    val insufficientRest =
      existing.first().copy(
        id = "a3",
        date = AttendanceDate(2026, 12, 28),
        startTime = AttendanceClockTime(11, 0), // only 5h after 06:00
        endTime = AttendanceClockTime(19, 0),
        isOvernight = false,
      )
    assertNotNull(SupervisorSecurityRules.validateShiftAssignment(insufficientRest, existing))

    val validNextDay =
      insufficientRest.copy(
        id = "a4",
        startTime = AttendanceClockTime(15, 0), // 9h rest >= 8h
        endTime = AttendanceClockTime(23, 0),
      )
    assertNull(SupervisorSecurityRules.validateShiftAssignment(validNextDay, existing))
  }

  @Test
  fun approval_rules_block_self_approval_duplicate_cross_tenant_and_missing_permission() {
    val selfRequest = sampleApproval("apr-self", defaultCtx.tenantId, "team-design-core", defaultCtx.supervisorEmployeeId)
    assertTrue(
      SupervisorSecurityRules.validateApprovalAction(selfRequest, ApprovalActionType.APPROVE, defaultCtx)
        ?.contains("Self-approval") == true
    )

    val foreignTenant = sampleApproval("apr-ft", "other-tenant", "team-design-core", "emp-1")
    assertNotNull(SupervisorSecurityRules.validateApprovalAction(foreignTenant, ApprovalActionType.APPROVE, defaultCtx))

    val outOfScope = sampleApproval("apr-os", defaultCtx.tenantId, "team-other", "emp-1")
    assertNotNull(SupervisorSecurityRules.validateApprovalAction(outOfScope, ApprovalActionType.APPROVE, defaultCtx))

    val alreadyApproved = sampleApproval("apr-done", defaultCtx.tenantId, "team-design-core", "emp-1", status = ApprovalDecisionStatus.APPROVED)
    assertTrue(
      SupervisorSecurityRules.validateApprovalAction(alreadyApproved, ApprovalActionType.APPROVE, defaultCtx)
        ?.contains("duplikat") == true
    )

    val readOnlyCtx = defaultCtx.copy(permissions = setOf(SupervisorPermissions.APPROVAL_VIEW))
    val valid = sampleApproval("apr-ok", defaultCtx.tenantId, "team-design-core", "emp-1")
    assertNotNull(SupervisorSecurityRules.validateApprovalAction(valid, ApprovalActionType.APPROVE, readOnlyCtx))
  }

  @Test
  fun repository_prevents_duplicate_approval_decision() = runTest {
    val repo = PreviewSupervisorRepository()
    val first = repo.decideApproval(defaultCtx, "apr-leave-1", ApprovalActionType.APPROVE, "OK")
    assertTrue(first.isSuccess)
    assertEquals(ApprovalDecisionStatus.APPROVED, first.getOrThrow().status)

    val second = repo.decideApproval(defaultCtx, "apr-leave-1", ApprovalActionType.REJECT, "Ubah")
    assertTrue(second.isFailure)
  }

  @Test
  fun dto_mappers_never_expose_forbidden_sensitive_keys() {
    val dto =
      TeamMemberDto(
        id = "1",
        tenant_id = defaultCtx.tenantId,
        team_id = "team-design-core",
        branch_id = "wp-jakarta-hq",
        department_id = "dept-1",
        full_name = "Budi Santoso",
        initials = "BS",
        employee_code = "NXR-001",
        position_name = "Designer",
        department_name = "Design",
        branch_name = "Jakarta HQ",
        manager_name = "Siti",
        employment_status = "PKWTT",
        today_shift_name = "Reguler",
        today_shift_time_range = "09:00–17:30",
        attendance_state = "PRESENT",
        work_email = "budi@example.id",
      )
    val leaked = dto.exportedKeys().intersect(SupervisorSecurityRules.forbiddenSupervisorFieldKeys)
    assertTrue("Sensitive keys leaked: $leaked", leaked.isEmpty())
    assertEquals(TeamAttendanceState.PRESENT, dto.toDomain().attendanceState)

    val aprDto =
      ApprovalItemDto(
        id = "a1",
        tenant_id = defaultCtx.tenantId,
        team_id = "team-design-core",
        requester_employee_id = "emp-1",
        requester_name = "Budi",
        requester_initials = "BS",
        requester_position = "Designer",
        category = "OVERTIME",
        title = "Lembur",
        date_label = "27 Des",
        duration_label = "2j",
        reason = "Rilis",
        status = "PENDING",
        submitted_at_label = "27 Des 08:00",
        current_step_label = "1/1",
        required_permission = SupervisorPermissions.OVERTIME_APPROVE,
      )
    val apr = aprDto.toDomain()
    assertEquals(ApprovalCategory.OVERTIME, apr.category)
    assertEquals(ApprovalDecisionStatus.PENDING, apr.status)
    assertFalse(apr.isPreviewData)
  }

  private fun sampleMember(id: String, tenantId: String, teamId: String) =
    TeamMember(id, tenantId, teamId, "wp-1", "dept-1", "Nama $id", "NA", "CODE-$id", "Staff", "Dept", "HQ", "Siti", "PKWTT", "Reguler", "09:00–17:30", TeamAttendanceState.PRESENT, "$id@example.id")

  private fun sampleApproval(
    id: String,
    tenantId: String,
    teamId: String,
    requesterId: String,
    status: ApprovalDecisionStatus = ApprovalDecisionStatus.PENDING,
  ) = ApprovalItem(
    id = id,
    tenantId = tenantId,
    teamId = teamId,
    requesterEmployeeId = requesterId,
    requesterName = "User",
    requesterInitials = "US",
    requesterPosition = "Staff",
    category = ApprovalCategory.LEAVE,
    title = "Cuti",
    dateLabel = "29 Des",
    durationLabel = "1 hr",
    reason = "Keperluan",
    status = status,
    submittedAtLabel = "26 Des",
    currentStepLabel = "1/1",
    requiredPermission = SupervisorPermissions.LEAVE_APPROVE,
  )
}
