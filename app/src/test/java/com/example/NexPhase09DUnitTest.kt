package com.example

import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.workflow.core.data.PreviewWorkflowRepository
import com.example.feature.workflow.core.domain.*
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class NexPhase09DUnitTest {

  private val tenantId = AttendancePreviewSeed.TENANT_ID

  private fun ctx(
    role: NexRole,
    empId: String = "actor-${role.name.lowercase()}",
    name: String = "Test ${role.displayName}",
    deptId: String? = "dept-product-design",
    overrideTenant: String = tenantId,
    isOnline: Boolean = true,
  ) = WorkflowContext(
    tenantId = overrideTenant,
    companyName = "PT Nusantara Teknologi",
    actorEmployeeId = empId,
    actorName = name,
    role = role,
    departmentId = deptId,
    isOnline = isOnline,
  )

  @Test
  fun designerValidation_catchesMissingApproverCycleUnreachableAndMissingFallback() {
    val badVersion = WorkflowVersion(
      id = "v-bad", definitionId = "def-x", tenantId = tenantId, versionNumber = 1,
      status = WorkflowVersionStatus.DRAFT, effectiveFromIso = "2027-01-01",
      nodes = listOf(
        WorkflowNode("s", "Mulai", WorkflowNodeType.START),
        WorkflowNode("a", "Tahap Tanpa Penyetuju", WorkflowNodeType.APPROVAL, approverRules = emptyList()),
        WorkflowNode("c", "Kondisi", WorkflowNodeType.CONDITION),
        WorkflowNode("u", "Node Terisolasi", WorkflowNodeType.APPROVAL, approverRules = listOf(WorkflowApproverRule("r", DynamicApproverSource.HR_ROLE))),
        WorkflowNode("e", "Selesai", WorkflowNodeType.END_APPROVED),
      ),
      transitions = listOf(
        WorkflowTransition("t1", "s", "a"),
        WorkflowTransition("t2", "a", "c"),
        WorkflowTransition("t3", "c", "a", WorkflowCondition("c1", ConditionField.AMOUNT_IDR, ConditionOperator.GT, "abc")), // cycle + invalid numeric type
      ),
    )

    val codes = WorkflowEngine.validateVersionForPublish(badVersion).map { it.code }.toSet()
    assertTrue("MISSING_APPROVER" in codes)
    assertTrue("UNREACHABLE_NODE" in codes)
    assertTrue("CIRCULAR_ROUTING" in codes)
    assertTrue("MISSING_FALLBACK" in codes)
    assertTrue("INVALID_CONDITION_TYPE" in codes)
  }

  @Test
  fun conditionalRouting_usesStrictTypedFields_andRejectsArbitraryStrings() {
    val condGt = WorkflowCondition("c1", ConditionField.LEAVE_DURATION_DAYS, ConditionOperator.GT, "3")
    assertTrue(WorkflowEngine.evaluateCondition(condGt, mapOf("leave_duration_days" to "5")))
    assertFalse(WorkflowEngine.evaluateCondition(condGt, mapOf("leave_duration_days" to "2")))
    assertFalse(WorkflowEngine.evaluateCondition(condGt, mapOf("leave_duration_days" to "DROP TABLE users")))

    val condIn = WorkflowCondition("c2", ConditionField.DEPARTMENT_ID, ConditionOperator.IN, "dept-eng, dept-pd")
    assertTrue(WorkflowEngine.evaluateCondition(condIn, mapOf("department_id" to "dept-pd")))
    assertFalse(WorkflowEngine.evaluateCondition(condIn, mapOf("department_id" to "dept-ops")))
  }

  @Test
  fun dynamicApproverResolution_neverSilentlySkipsMissingOrInactiveApprover() {
    val dir = listOf(
      WorkflowActorDirectoryEntry("e1", "Budi", NexRole.EMPLOYEE, "d1", supervisorId = "sup-inactive"),
      WorkflowActorDirectoryEntry("sup-inactive", "Ex Sup", NexRole.SUPERVISOR, "d1", isActive = false),
    )
    val res = WorkflowEngine.resolveApprovers(
      rules = listOf(WorkflowApproverRule("r1", DynamicApproverSource.DIRECT_SUPERVISOR)),
      requesterId = "e1", departmentId = "d1", directory = dir,
    )
    assertTrue(res.isFailure)
    assertTrue(res.exceptionOrNull()!!.message!!.contains("tidak dilewati"))
  }

  @Test
  fun parallelCompletion_supportsAllAnyAndMinCountRules() {
    fun mkAssign(id: String, st: WorkflowTaskStatus) =
      WorkflowAssignment(id, "t1", id, id, id, id, NexRole.DEPARTMENT_MANAGER, status = st)

    val allTask = WorkflowTask("t1", "i1", "n1", "Par", 1, ApprovalMode.PARALLEL, ParallelCompletionRule.ALL_MUST_APPROVE, 2, WorkflowTaskStatus.PENDING, emptyList(), 24, 24)
    assertEquals(WorkflowTaskStatus.PENDING, WorkflowEngine.evaluateTaskOutcome(allTask, listOf(mkAssign("a", WorkflowTaskStatus.APPROVED), mkAssign("b", WorkflowTaskStatus.PENDING))))
    assertEquals(WorkflowTaskStatus.REJECTED, WorkflowEngine.evaluateTaskOutcome(allTask, listOf(mkAssign("a", WorkflowTaskStatus.APPROVED), mkAssign("b", WorkflowTaskStatus.REJECTED))))
    assertEquals(WorkflowTaskStatus.APPROVED, WorkflowEngine.evaluateTaskOutcome(allTask, listOf(mkAssign("a", WorkflowTaskStatus.APPROVED), mkAssign("b", WorkflowTaskStatus.APPROVED))))

    val anyTask = allTask.copy(parallelRule = ParallelCompletionRule.ANY_ONE_APPROVES)
    assertEquals(WorkflowTaskStatus.APPROVED, WorkflowEngine.evaluateTaskOutcome(anyTask, listOf(mkAssign("a", WorkflowTaskStatus.APPROVED), mkAssign("b", WorkflowTaskStatus.PENDING))))

    val minTask = allTask.copy(parallelRule = ParallelCompletionRule.MIN_COUNT, parallelMinCount = 2)
    assertEquals(WorkflowTaskStatus.PENDING, WorkflowEngine.evaluateTaskOutcome(minTask, listOf(mkAssign("a", WorkflowTaskStatus.APPROVED), mkAssign("b", WorkflowTaskStatus.PENDING), mkAssign("c", WorkflowTaskStatus.PENDING))))
    assertEquals(WorkflowTaskStatus.APPROVED, WorkflowEngine.evaluateTaskOutcome(minTask, listOf(mkAssign("a", WorkflowTaskStatus.APPROVED), mkAssign("b", WorkflowTaskStatus.APPROVED), mkAssign("c", WorkflowTaskStatus.REJECTED))))
    assertEquals(WorkflowTaskStatus.REJECTED, WorkflowEngine.evaluateTaskOutcome(minTask, listOf(mkAssign("a", WorkflowTaskStatus.APPROVED), mkAssign("b", WorkflowTaskStatus.REJECTED), mkAssign("c", WorkflowTaskStatus.REJECTED))))
  }

  @Test
  fun delegation_preventsSelfCircularAndUnauthorizedDelegation_andRevokesSafely() = runTest {
    val active = listOf(
      WorkflowDelegation("d1", tenantId, "B", "B", NexRole.DEPARTMENT_MANAGER, "C", "C", NexRole.DEPARTMENT_MANAGER, "2026-12-27", "2027-01-05", setOf(WorkflowModule.LEAVE), "Scope", "Cuti"),
      WorkflowDelegation("d2", tenantId, "C", "C", NexRole.DEPARTMENT_MANAGER, "A", "A", NexRole.DEPARTMENT_MANAGER, "2026-12-27", "2027-01-05", setOf(WorkflowModule.LEAVE), "Scope", "Cuti"),
    )
    val cycle = WorkflowDelegation("d3", tenantId, "A", "A", NexRole.DEPARTMENT_MANAGER, "B", "B", NexRole.DEPARTMENT_MANAGER, "2026-12-27", "2027-01-05", setOf(WorkflowModule.LEAVE), "Scope", "Cuti")
    assertTrue(WorkflowEngine.validateDelegation(cycle, active).isFailure)

    val selfDel = cycle.copy(delegateId = "A")
    assertTrue(WorkflowEngine.validateDelegation(selfDel, emptyList()).isFailure)

    val empDel = cycle.copy(delegatorRole = NexRole.EMPLOYEE)
    assertTrue(WorkflowEngine.validateDelegation(empDel, emptyList()).isFailure)

    // Revocation reverts pending delegated task back to original approver
    val repo = PreviewWorkflowRepository()
    val mgrCtx = ctx(NexRole.DEPARTMENT_MANAGER, empId = "emp-sup-1", name = "Rina Kartika")
    val del = repo.createDelegation(mgrCtx, "emp-mgr-2", "2026-12-27", "2027-01-05", setOf(WorkflowModule.LEAVE), "Dinas luar kota").getOrThrow()
    val empCtx = ctx(NexRole.EMPLOYEE, empId = "emp-preview-0142", name = "Budi Santoso")
    val started = repo.startInstance(empCtx, "WF_LEAVE_ANNUAL", "lv-new", "Cuti 2 hari", mapOf("leave_duration_days" to "2"), "idem-del-1").getOrThrow()
    assertEquals("emp-mgr-2", started.tasks.first().assignments.first().effectiveApproverId)

    repo.revokeDelegation(mgrCtx, del.id, "Kembali bekerja").getOrThrow()
    val refreshed = repo.loadHub(empCtx).getOrThrow().instances.first { it.id == started.id }
    assertEquals("emp-sup-1", refreshed.tasks.first().assignments.first().effectiveApproverId)
  }

  @Test
  fun slaWorkingHours_skipsWeekendsAndHolidays_andEscalationDoesNotAutoDecide() = runTest {
    val policy = WorkflowSlaPolicy(targetDurationHours = 9, calendarMode = SlaCalendarMode.WORKING_HOURS)
    // Days 0..6 (day 5 & 6 weekend); skip day 1 as holiday
    val workHours = WorkflowEngine.computeEffectiveElapsedHours(0L, 7L * 24L, policy, holidayHourBuckets = setOf(1L))
    // 4 working days * 9 hours (08..17) = 36 hours
    assertEquals(36L, workHours)

    val repo = PreviewWorkflowRepository()
    val hrCtx = ctx(NexRole.HR_MANAGER, empId = "emp-hr-1", name = "Siti Rahma")
    val esc = repo.runSlaEscalationCheck(hrCtx, simulatedElapsedHours = 30L).getOrThrow()
    assertTrue(esc.isNotEmpty())
    // Ensure overdue instances stay PENDING (never auto-approved or auto-rejected)
    val leaveInst = repo.loadHub(hrCtx).getOrThrow().instances.first { it.id == "wfi-leave-1" }
    assertEquals(WorkflowInstanceStatus.PENDING, leaveInst.status)
    assertEquals(WorkflowTaskStatus.ESCALATED, leaveInst.tasks.first().status)
  }

  @Test
  fun concurrencyIdempotencyAndSecurity_enforcedStrictly() = runTest {
    val repo = PreviewWorkflowRepository()
    val supCtx = ctx(NexRole.SUPERVISOR, empId = "emp-sup-1", name = "Rina Kartika")
    val empCtx = ctx(NexRole.EMPLOYEE, empId = "emp-preview-0142", name = "Budi Santoso")

    // Cross-tenant access denied
    val otherTenant = repo.loadHub(ctx(NexRole.HR_MANAGER, overrideTenant = "tenant-unknown")).getOrThrow()
    assertTrue(otherTenant.instances.isEmpty())

    // Platform Super Admin excluded
    assertTrue(WorkflowPermissions.permissionsForRole(NexRole.PLATFORM_SUPER_ADMIN).isEmpty())

    // Offline action blocked
    assertTrue(repo.performAction(supCtx.copy(isOnline = false), "wfi-leave-1", WorkflowActionType.APPROVE, "OK", "idem-off", 1).isFailure)

    // Self-approval blocked on sensitive payroll run
    val payCtx = ctx(NexRole.FINANCE, empId = "emp-pay-1", name = "Hendra Pratama")
    assertTrue(repo.performAction(payCtx, "wfi-payroll-1", WorkflowActionType.APPROVE, "Approve sendiri", "idem-self", 1).isFailure)

    // Sensitive payroll summary redacted for Supervisor/HR Manager without Finance role
    val hrHub = repo.loadHub(ctx(NexRole.HR_MANAGER, empId = "emp-hr-1", name = "Siti Rahma")).getOrThrow()
    val payInstForHr = hrHub.instances.first { it.id == "wfi-payroll-1" }
    assertTrue(payInstForHr.businessSummary.contains("Akses Terbatas"))

    // Concurrent approval race: exactly 1 succeeds, 1 fails with stale revision
    val d1 = async { repo.performAction(supCtx, "wfi-leave-1", WorkflowActionType.APPROVE, "OK 1", "idem-race-1", 1) }
    val d2 = async { repo.performAction(supCtx, "wfi-leave-1", WorkflowActionType.APPROVE, "OK 2", "idem-race-2", 1) }
    val results = listOf(d1.await(), d2.await())
    assertEquals(1, results.count { it.isSuccess })
    assertEquals(1, results.count { it.isFailure })

    // Conditional progression: leave was 5 days (>3), so after Supervisor approves it MUST advance to HR Manager
    val afterSup = results.first { it.isSuccess }.getOrThrow()
    assertEquals(WorkflowInstanceStatus.PENDING, afterSup.status)
    assertEquals("Persetujuan HR Manager", afterSup.tasks.last().nodeLabel)

    // Idempotent replay returns exact cached result without advancing version
    val replay = repo.performAction(supCtx, "wfi-leave-1", WorkflowActionType.APPROVE, "OK 1", "idem-race-1", 1).getOrThrow()
    assertEquals(afterSup.revisionNumber, replay.revisionNumber)

    // Rejection requires reason >= 5 chars
    val hrCtx = ctx(NexRole.HR_MANAGER, empId = "emp-hr-1", name = "Siti Rahma")
    assertTrue(repo.performAction(hrCtx, "wfi-leave-1", WorkflowActionType.REJECT, "No", "idem-short", afterSup.revisionNumber).isFailure)

    // Version immutability: publishing invalid draft fails; re-publishing v1 fails
    val invalidDraft = repo.createDraftVersion(hrCtx, "def-leave", "2027-01-01", "Invalid", removeApproverForValidationTest = true).getOrThrow()
    assertTrue(repo.publishVersion(hrCtx, "def-leave", invalidDraft.id).isFailure)
    assertTrue(repo.publishVersion(hrCtx, "def-leave", "def-leave-v1").isFailure)

    // Template library contains 13 starter templates
    assertEquals(13, WorkflowTemplates.catalog.size)
  }
}
