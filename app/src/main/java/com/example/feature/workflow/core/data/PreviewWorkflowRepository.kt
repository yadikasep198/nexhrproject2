package com.example.feature.workflow.core.data

import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.workflow.core.domain.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe local preview repository for NexHR Phase 09D — Universal Workflow Engine.
 * Simulates transactional server-side guarantees (idempotency keys, optimistic revision locking,
 * immutable published versions, delegation revocation rollback, and strict tenant/RBAC checks).
 * Production execution uses Supabase RPC (`wf_execute_action`, `wf_publish_version`) with row locks.
 */
class PreviewWorkflowRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
) : WorkflowRepository {

  private val mutex = Mutex()
  private var seq = 100
  private val idempotencyResults = mutableMapOf<String, WorkflowInstance>()
  private val definitions = mutableListOf<WorkflowDefinition>()
  private val instances = mutableListOf<WorkflowInstance>()
  private val delegations = mutableListOf<WorkflowDelegation>()
  private val escalations = mutableListOf<WorkflowEscalationEvent>()

  private val directory =
    listOf(
      WorkflowActorDirectoryEntry("emp-preview-0142", "Budi Santoso", NexRole.EMPLOYEE, "dept-product-design", supervisorId = "emp-sup-1"),
      WorkflowActorDirectoryEntry("emp-0204", "Fajar Nugroho", NexRole.EMPLOYEE, "dept-product-design", supervisorId = "emp-sup-1"),
      WorkflowActorDirectoryEntry("emp-0209", "Rama Putra", NexRole.EMPLOYEE, "dept-engineering", supervisorId = "emp-mgr-2"),
      WorkflowActorDirectoryEntry("emp-sup-1", "Rina Kartika", NexRole.SUPERVISOR, "dept-product-design", supervisorId = "emp-mgr-1"),
      WorkflowActorDirectoryEntry("emp-sup-siti", "Siti Rahmawati", NexRole.SUPERVISOR, "dept-product-design", supervisorId = "emp-mgr-1"),
      WorkflowActorDirectoryEntry("emp-mgr-1", "Andi Wijaya", NexRole.DEPARTMENT_MANAGER, "dept-product-design"),
      WorkflowActorDirectoryEntry("emp-mgr-2", "Dewi Lestari", NexRole.DEPARTMENT_MANAGER, "dept-engineering"),
      WorkflowActorDirectoryEntry("emp-hr-admin-1", "Nadia Putri", NexRole.HR_ADMIN, "dept-hr"),
      WorkflowActorDirectoryEntry("emp-hr-1", "Siti Rahma", NexRole.HR_MANAGER, "dept-hr"),
      WorkflowActorDirectoryEntry("emp-pay-1", "Hendra Pratama", NexRole.PAYROLL_ADMIN, "dept-finance"),
      WorkflowActorDirectoryEntry("emp-fin-1", "Raka Mahendra", NexRole.FINANCE, "dept-finance"),
      WorkflowActorDirectoryEntry("emp-tnt-admin", "Bagus Saputra", NexRole.TENANT_ADMIN, "dept-exec"),
      WorkflowActorDirectoryEntry("emp-owner-1", "Arief Gunawan", NexRole.TENANT_OWNER, "dept-exec"),
    )

  init {
    seedDefinitions()
    seedInstances()
    seedDelegations()
  }

  private fun seedSimpleDefinition(
    id: String,
    code: String,
    name: String,
    desc: String,
    module: WorkflowModule,
    triggerEvent: String,
    category: String,
    approverLabel: String,
    approverSource: DynamicApproverSource,
    approverRole: NexRole? = null,
    slaHours: Int = 24,
  ) {
    val nodes = listOf(
      WorkflowNode("n-start", "Mulai", WorkflowNodeType.START),
      WorkflowNode("n-apv", approverLabel, WorkflowNodeType.APPROVAL, ApprovalMode.SEQUENTIAL, approverRules = listOf(WorkflowApproverRule("r1", approverSource, approverRole)), slaPolicy = WorkflowSlaPolicy(slaHours, SlaCalendarMode.WORKING_HOURS, escalateToRole = NexRole.TENANT_OWNER)),
      WorkflowNode("n-end-ok", "Selesai Disetujui", WorkflowNodeType.END_APPROVED),
    )
    definitions += WorkflowDefinition(
      id = id, tenantId = tenantId, code = code, name = name, description = desc,
      module = module, triggerEvent = triggerEvent, category = category,
      versions = listOf(WorkflowVersion("$id-v1", id, tenantId, 1, WorkflowVersionStatus.PUBLISHED, "2026-01-01", nodes, listOf(WorkflowTransition("${code}_t1", "n-start", "n-apv"), WorkflowTransition("${code}_t2", "n-apv", "n-end-ok")), "2026-01-01T08:00:00Z", "Siti Rahma", "Definisi standar terintegrasi")),
    )
  }

  private fun seedDefinitions() {
    val leaveNodes = listOf(
      WorkflowNode("n-start", "Mulai", WorkflowNodeType.START),
      WorkflowNode("n-sup", "Persetujuan Supervisor", WorkflowNodeType.APPROVAL, ApprovalMode.SEQUENTIAL, approverRules = listOf(WorkflowApproverRule("r1", DynamicApproverSource.DIRECT_SUPERVISOR)), slaPolicy = WorkflowSlaPolicy(24, SlaCalendarMode.WORKING_HOURS, escalateToRole = NexRole.DEPARTMENT_MANAGER)),
      WorkflowNode("n-cond", "Cek Durasi > 3 Hari", WorkflowNodeType.CONDITION),
      WorkflowNode("n-hr", "Persetujuan HR Manager", WorkflowNodeType.APPROVAL, ApprovalMode.SEQUENTIAL, approverRules = listOf(WorkflowApproverRule("r2", DynamicApproverSource.HR_ROLE, NexRole.HR_MANAGER)), slaPolicy = WorkflowSlaPolicy(24, SlaCalendarMode.WORKING_HOURS, escalateToRole = NexRole.TENANT_OWNER)),
      WorkflowNode("n-end-ok", "Selesai Disetujui", WorkflowNodeType.END_APPROVED),
      WorkflowNode("n-end-rej", "Ditolak", WorkflowNodeType.END_REJECTED),
    )
    val leaveTransitions = listOf(
      WorkflowTransition("t1", "n-start", "n-sup"),
      WorkflowTransition("t2", "n-sup", "n-cond"),
      WorkflowTransition("t3", "n-cond", "n-hr", WorkflowCondition("c1", ConditionField.LEAVE_DURATION_DAYS, ConditionOperator.GT, "3")),
      WorkflowTransition("t4", "n-cond", "n-end-ok", isFallbackBranch = true),
      WorkflowTransition("t5", "n-hr", "n-end-ok"),
    )
    definitions += WorkflowDefinition(
      id = "def-leave", tenantId = tenantId, code = "WF_LEAVE_ANNUAL",
      name = "Persetujuan Cuti Tahunan", description = "Supervisor wajib; lanjut ke HR Manager jika > 3 hari kerja.",
      module = WorkflowModule.LEAVE, triggerEvent = "leave.submitted", category = "ANNUAL_LEAVE",
      versions = listOf(WorkflowVersion("def-leave-v1", "def-leave", tenantId, 1, WorkflowVersionStatus.PUBLISHED, "2026-01-01", leaveNodes, leaveTransitions, "2026-01-01T08:00:00Z", "Siti Rahma", "Versi awal standar")),
    )

    seedSimpleDefinition("def-att-corr", "WF_ATTENDANCE_CORRECTION", "Koreksi Absensi Karyawan", "Verifikasi bukti koreksi kehadiran oleh Supervisor langsung.", WorkflowModule.ATTENDANCE, "attendance.correction_submitted", "ATTENDANCE_CORRECTION", "Persetujuan Supervisor", DynamicApproverSource.DIRECT_SUPERVISOR)
    seedSimpleDefinition("def-overtime", "WF_OVERTIME", "Persetujuan Lembur", "Verifikasi rencana/realisasi lembur oleh Supervisor langsung.", WorkflowModule.OVERTIME, "overtime.submitted", "OVERTIME", "Persetujuan Supervisor", DynamicApproverSource.DIRECT_SUPERVISOR)
    seedSimpleDefinition("def-reimb", "WF_REIMBURSEMENT", "Klaim Reimbursement", "Verifikasi kuitansi & plafon oleh Finance.", WorkflowModule.REIMBURSEMENT, "reimbursement.submitted", "REIMBURSEMENT", "Verifikasi Finance", DynamicApproverSource.PAYROLL_ROLE, NexRole.FINANCE)
    seedSimpleDefinition("def-emp-data", "WF_EMPLOYEE_DATA_CHANGE", "Perubahan Data Karyawan", "Validasi perubahan data administratif oleh HR Manager.", WorkflowModule.EMPLOYEE_DATA, "employee.data_change", "DATA_CHANGE", "Verifikasi HR Manager", DynamicApproverSource.HR_ROLE, NexRole.HR_MANAGER)
    seedSimpleDefinition("def-doc-req", "WF_DOCUMENT_REQUEST", "Permintaan Surat & Dokumen HR", "Penerbitan surat keterangan kerja / dokumen resmi oleh HR.", WorkflowModule.POLICY, "document.requested", "DOCUMENT_REQUEST", "Penerbitan HR Manager", DynamicApproverSource.HR_ROLE, NexRole.HR_MANAGER)
    seedSimpleDefinition("def-onb", "WF_ONBOARDING", "Proses Onboarding Karyawan Baru", "Checklist & verifikasi dokumen onboarding karyawan oleh HR.", WorkflowModule.EMPLOYEE_DATA, "onboarding.started", "ONBOARDING", "Verifikasi HR Manager", DynamicApproverSource.HR_ROLE, NexRole.HR_MANAGER, 72)
    seedSimpleDefinition("def-offb", "WF_OFFBOARDING", "Proses Offboarding Karyawan", "Checklist serah terima aset, akses & penyelesaian akhir oleh HR.", WorkflowModule.EMPLOYEE_DATA, "offboarding.started", "OFFBOARDING", "Verifikasi HR Manager", DynamicApproverSource.HR_ROLE, NexRole.HR_MANAGER, 72)
    seedSimpleDefinition("def-req", "WF_WORKFORCE_REQUISITION", "Permintaan Rekrutmen / Headcount", "Persetujuan kebutuhan tenaga kerja dari Manager ke HR Manager.", WorkflowModule.WORKFORCE, "workforce.requisition_submitted", "WORKFORCE_REQUISITION", "Review HR Manager", DynamicApproverSource.HR_ROLE, NexRole.HR_MANAGER, 48)
    seedSimpleDefinition("def-reg-pol", "WF_REGULATORY_POLICY_CHANGE", "Persetujuan Perubahan Kebijakan Regulasi", "Validasi perubahan kebijakan perusahaan pasca kajian dampak Phase 09A oleh Tenant Owner.", WorkflowModule.POLICY, "regulatory.policy_change_proposed", "REGULATORY_POLICY", "Otorisasi Tenant Owner", DynamicApproverSource.TENANT_ADMIN, NexRole.TENANT_OWNER, 48)
    seedSimpleDefinition("def-pay-corr", "WF_PAYROLL_CORRECTION", "Koreksi Payroll", "Persetujuan Finance atas permintaan koreksi komponen payroll.", WorkflowModule.PAYROLL, "payroll.correction_submitted", "PAYROLL_CORRECTION", "Verifikasi Finance", DynamicApproverSource.PAYROLL_ROLE, NexRole.FINANCE)

    val contractNodes = listOf(
      WorkflowNode("n-start", "Mulai", WorkflowNodeType.START),
      WorkflowNode("n-par", "Review Paralel Manager & HR", WorkflowNodeType.APPROVAL, ApprovalMode.PARALLEL, ParallelCompletionRule.ALL_MUST_APPROVE, approverRules = listOf(WorkflowApproverRule("r1", DynamicApproverSource.DEPARTMENT_MANAGER), WorkflowApproverRule("r2", DynamicApproverSource.HR_ROLE, NexRole.HR_MANAGER)), slaPolicy = WorkflowSlaPolicy(72, SlaCalendarMode.WORKING_HOURS)),
      WorkflowNode("n-end-ok", "Selesai Disetujui", WorkflowNodeType.END_APPROVED),
    )
    definitions += WorkflowDefinition(
      id = "def-contract", tenantId = tenantId, code = "WF_CONTRACT_RENEWAL",
      name = "Perpanjangan Kontrak PKWT", description = "Review paralel Manager & HR Manager (semua wajib setuju).",
      module = WorkflowModule.CONTRACT, triggerEvent = "contract.renewal_requested", category = "CONTRACT_RENEWAL",
      versions = listOf(WorkflowVersion("def-contract-v1", "def-contract", tenantId, 1, WorkflowVersionStatus.PUBLISHED, "2026-01-01", contractNodes, listOf(WorkflowTransition("ct1", "n-start", "n-par"), WorkflowTransition("ct2", "n-par", "n-end-ok")), "2026-01-01T08:00:00Z", "Siti Rahma", "Persetujuan paralel kontrak")),
    )

    val payrollNodes = listOf(
      WorkflowNode("n-start", "Mulai", WorkflowNodeType.START),
      WorkflowNode("n-fin", "Verifikasi Finance (Checker)", WorkflowNodeType.APPROVAL, ApprovalMode.SEQUENTIAL, approverRules = listOf(WorkflowApproverRule("r1", DynamicApproverSource.PAYROLL_ROLE, NexRole.FINANCE)), slaPolicy = WorkflowSlaPolicy(24, SlaCalendarMode.CALENDAR_HOURS, escalateToRole = NexRole.TENANT_OWNER), requireMakerChecker = true),
      WorkflowNode("n-own", "Otorisasi Tenant Owner", WorkflowNodeType.APPROVAL, ApprovalMode.SEQUENTIAL, approverRules = listOf(WorkflowApproverRule("r2", DynamicApproverSource.TENANT_ADMIN, NexRole.TENANT_OWNER)), slaPolicy = WorkflowSlaPolicy(24, SlaCalendarMode.CALENDAR_HOURS), requireMakerChecker = true),
      WorkflowNode("n-end-ok", "Disetujui & Siap Bayar", WorkflowNodeType.END_APPROVED),
    )
    definitions += WorkflowDefinition(
      id = "def-payroll", tenantId = tenantId, code = "WF_PAYROLL_APPROVAL",
      name = "Otorisasi Payroll Bulanan", description = "Maker-checker ketat Finance lalu Tenant Owner.",
      module = WorkflowModule.PAYROLL, triggerEvent = "payroll.run_submitted", category = "PAYROLL_APPROVAL",
      versions = listOf(WorkflowVersion("def-payroll-v1", "def-payroll", tenantId, 1, WorkflowVersionStatus.PUBLISHED, "2026-01-01", payrollNodes, listOf(WorkflowTransition("pt1", "n-start", "n-fin"), WorkflowTransition("pt2", "n-fin", "n-own"), WorkflowTransition("pt3", "n-own", "n-end-ok")), "2026-01-01T08:00:00Z", "Arief Gunawan", "Maker-checker payroll")),
    )
  }

  private fun seedInstances() {
    instances += WorkflowInstance(
      id = "wfi-leave-1", tenantId = tenantId, definitionId = "def-leave", definitionCode = "WF_LEAVE_ANNUAL",
      versionId = "def-leave-v1", versionNumber = 1, module = WorkflowModule.LEAVE,
      businessTransactionId = "lv-2026-088", businessSummary = "Cuti Tahunan 5 hari (2–6 Jan 2027) — Budi Santoso",
      requesterEmployeeId = "emp-preview-0142", requesterName = "Budi Santoso",
      departmentId = "dept-product-design", departmentName = "Produk & Desain", branchId = "wp-jakarta-hq", branchName = "Jakarta HQ",
      status = WorkflowInstanceStatus.PENDING, currentNodeId = "n-sup",
      attributes = mapOf(ConditionField.LEAVE_DURATION_DAYS.key to "5"),
      tasks = listOf(
        WorkflowTask(
          id = "wft-leave-1", instanceId = "wfi-leave-1", nodeId = "n-sup", nodeLabel = "Persetujuan Supervisor",
          stepOrder = 1, approvalMode = ApprovalMode.SEQUENTIAL, parallelRule = ParallelCompletionRule.ALL_MUST_APPROVE, parallelMinCount = 1,
          status = WorkflowTaskStatus.PENDING,
          assignments = listOf(WorkflowAssignment("wfa-1", "wft-leave-1", "emp-sup-1", "Rina Kartika", "emp-sup-1", "Rina Kartika", NexRole.SUPERVISOR)),
          dueAtEpochHours = 24L, slaHours = 24,
        ),
      ),
      events = listOf(
        WorkflowEvent("wfe-1", tenantId, "wfi-leave-1", "2026-12-26T09:00:00Z", "emp-preview-0142", "Budi Santoso", NexRole.EMPLOYEE, "SUBMITTED", "Mulai", "Pengajuan cuti tahunan 5 hari."),
      ),
      createdAtIso = "2026-12-26T09:00:00Z", updatedAtIso = "2026-12-26T09:00:00Z",
    )

    instances += WorkflowInstance(
      id = "wfi-contract-1", tenantId = tenantId, definitionId = "def-contract", definitionCode = "WF_CONTRACT_RENEWAL",
      versionId = "def-contract-v1", versionNumber = 1, module = WorkflowModule.CONTRACT,
      businessTransactionId = "ctr-2026-014", businessSummary = "Perpanjangan PKWT 12 bulan — Budi Santoso",
      requesterEmployeeId = "emp-hr-admin-1", requesterName = "Nadia Putri",
      departmentId = "dept-product-design", departmentName = "Produk & Desain", branchId = "wp-jakarta-hq", branchName = "Jakarta HQ",
      status = WorkflowInstanceStatus.PENDING, currentNodeId = "n-par",
      tasks = listOf(
        WorkflowTask(
          id = "wft-ctr-1", instanceId = "wfi-contract-1", nodeId = "n-par", nodeLabel = "Review Paralel Manager & HR",
          stepOrder = 1, approvalMode = ApprovalMode.PARALLEL, parallelRule = ParallelCompletionRule.ALL_MUST_APPROVE, parallelMinCount = 2,
          status = WorkflowTaskStatus.PENDING,
          assignments = listOf(
            WorkflowAssignment("wfa-c1", "wft-ctr-1", "emp-mgr-1", "Andi Wijaya", "emp-mgr-1", "Andi Wijaya", NexRole.DEPARTMENT_MANAGER),
            WorkflowAssignment("wfa-c2", "wft-ctr-1", "emp-hr-1", "Siti Rahma", "emp-hr-1", "Siti Rahma", NexRole.HR_MANAGER),
          ),
          dueAtEpochHours = 72L, slaHours = 72,
        ),
      ),
      events = listOf(
        WorkflowEvent("wfe-c1", tenantId, "wfi-contract-1", "2026-12-25T10:00:00Z", "emp-hr-admin-1", "Nadia Putri", NexRole.HR_ADMIN, "SUBMITTED", "Mulai", "Draf perpanjangan kontrak diajukan."),
      ),
      createdAtIso = "2026-12-25T10:00:00Z", updatedAtIso = "2026-12-25T10:00:00Z",
    )

    instances += WorkflowInstance(
      id = "wfi-payroll-1", tenantId = tenantId, definitionId = "def-payroll", definitionCode = "WF_PAYROLL_APPROVAL",
      versionId = "def-payroll-v1", versionNumber = 1, module = WorkflowModule.PAYROLL,
      businessTransactionId = "pay-run-2026-12", businessSummary = "Otorisasi Run Payroll Des 2026 (Maker-Checker)",
      requesterEmployeeId = "emp-pay-1", requesterName = "Hendra Pratama",
      departmentId = "dept-finance", departmentName = "Keuangan", branchId = "wp-jakarta-hq", branchName = "Jakarta HQ",
      status = WorkflowInstanceStatus.PENDING, currentNodeId = "n-fin", isHighImpactSensitive = true,
      tasks = listOf(
        WorkflowTask(
          id = "wft-pay-1", instanceId = "wfi-payroll-1", nodeId = "n-fin", nodeLabel = "Verifikasi Finance (Checker)",
          stepOrder = 1, approvalMode = ApprovalMode.SEQUENTIAL, parallelRule = ParallelCompletionRule.ALL_MUST_APPROVE, parallelMinCount = 1,
          status = WorkflowTaskStatus.PENDING, requireMakerChecker = true,
          assignments = listOf(WorkflowAssignment("wfa-p1", "wft-pay-1", "emp-fin-1", "Raka Mahendra", "emp-fin-1", "Raka Mahendra", NexRole.FINANCE)),
          dueAtEpochHours = 24L, slaHours = 24,
        ),
      ),
      events = listOf(
        WorkflowEvent("wfe-p1", tenantId, "wfi-payroll-1", "2026-12-26T16:00:00Z", "emp-pay-1", "Hendra Pratama", NexRole.PAYROLL_ADMIN, "SUBMITTED", "Mulai", "Payroll Desember siap diverifikasi.", isConfidentialRedacted = true),
      ),
      createdAtIso = "2026-12-26T16:00:00Z", updatedAtIso = "2026-12-26T16:00:00Z",
    )

    instances += WorkflowInstance(
      id = "wfi-ot-done", tenantId = tenantId, definitionId = "def-leave", definitionCode = "WF_OVERTIME",
      versionId = "def-leave-v1", versionNumber = 1, module = WorkflowModule.OVERTIME,
      businessTransactionId = "ot-2026-041", businessSummary = "Lembur 3 jam — Rilis Produk (Budi Santoso)",
      requesterEmployeeId = "emp-preview-0142", requesterName = "Budi Santoso",
      departmentId = "dept-product-design", departmentName = "Produk & Desain", branchId = "wp-jakarta-hq", branchName = "Jakarta HQ",
      status = WorkflowInstanceStatus.APPROVED, currentNodeId = null,
      tasks = listOf(
        WorkflowTask(
          id = "wft-ot-1", instanceId = "wfi-ot-done", nodeId = "n-sup", nodeLabel = "Persetujuan Supervisor",
          stepOrder = 1, approvalMode = ApprovalMode.SEQUENTIAL, parallelRule = ParallelCompletionRule.ALL_MUST_APPROVE, parallelMinCount = 1,
          status = WorkflowTaskStatus.APPROVED,
          assignments = listOf(WorkflowAssignment("wfa-ot1", "wft-ot-1", "emp-sup-1", "Rina Kartika", "emp-sup-1", "Rina Kartika", NexRole.SUPERVISOR, status = WorkflowTaskStatus.APPROVED, decidedAtIso = "2026-12-24T13:00:00Z", decisionComment = "Disetujui sesuai jadwal rilis.")),
          dueAtEpochHours = 12L, slaHours = 12,
        ),
      ),
      events = listOf(
        WorkflowEvent("wfe-o1", tenantId, "wfi-ot-done", "2026-12-24T10:00:00Z", "emp-preview-0142", "Budi Santoso", NexRole.EMPLOYEE, "SUBMITTED", "Mulai", "Lembur 3 jam."),
        WorkflowEvent("wfe-o2", tenantId, "wfi-ot-done", "2026-12-24T13:00:00Z", "emp-sup-1", "Rina Kartika", NexRole.SUPERVISOR, "APPROVED", "Persetujuan Supervisor", "Disetujui sesuai jadwal rilis."),
      ),
      createdAtIso = "2026-12-24T10:00:00Z", updatedAtIso = "2026-12-24T13:00:00Z",
    )

    // Cross-tenant record that must NEVER leak
    instances += instances.first().copy(
      id = "wfi-other-tenant", tenantId = "tenant-other-999",
      businessSummary = "RAHASIA TENANT LAIN", requesterName = "Other User",
    )
  }

  private fun seedDelegations() {
    delegations += WorkflowDelegation(
      id = "wfd-seed-1", tenantId = tenantId, delegatorId = "emp-mgr-1", delegatorName = "Andi Wijaya",
      delegatorRole = NexRole.DEPARTMENT_MANAGER, delegateId = "emp-mgr-2", delegateName = "Dewi Lestari",
      delegateRole = NexRole.DEPARTMENT_MANAGER, startDateIso = "2026-12-28", endDateIso = "2027-01-03",
      applicableModules = setOf(WorkflowModule.LEAVE, WorkflowModule.OVERTIME),
      scopeLabel = "Departemen Produk & Desain", reason = "Cuti akhir tahun terjadwal", isActive = true,
    )
  }

  private fun scopedInstances(context: WorkflowContext): List<WorkflowInstance> =
    instances.filter { inst ->
      if (inst.tenantId != context.tenantId) return@filter false
      if (context.hasPermission(WorkflowPermissions.VIEW_COMPANY)) return@filter true
      if (context.hasPermission(WorkflowPermissions.VIEW_DEPT) && (context.departmentId == null || inst.departmentId == context.departmentId)) return@filter true
      if (context.hasPermission(WorkflowPermissions.VIEW_TEAM) && (inst.departmentId == context.departmentId || inst.tasks.any { t -> t.assignments.any { it.effectiveApproverId == context.actorEmployeeId } })) return@filter true
      inst.requesterEmployeeId == context.actorEmployeeId
    }

  private fun buildMonitoring(list: List<WorkflowInstance>): WorkflowMonitoringSummary {
    val overdue = list.sumOf { i -> i.tasks.count { it.isOverdue && (it.status == WorkflowTaskStatus.PENDING || it.status == WorkflowTaskStatus.ESCALATED) } }
    val escalated = list.sumOf { i -> i.tasks.count { it.escalationCount > 0 } }
    val completed = list.filter { it.status == WorkflowInstanceStatus.APPROVED || it.status == WorkflowInstanceStatus.REJECTED }
    val onTime = completed.count { i -> i.tasks.none { it.isOverdue } }
    val bottlenecks = list.flatMap { it.tasks }.filter { it.status == WorkflowTaskStatus.PENDING || it.status == WorkflowTaskStatus.ESCALATED }.groupingBy { it.nodeLabel }.eachCount()
    val workload = list.flatMap { it.tasks }.filter { it.status == WorkflowTaskStatus.PENDING }.flatMap { it.assignments }.filter { it.status == WorkflowTaskStatus.PENDING }.groupingBy { it.effectiveApproverName }.eachCount()

    return WorkflowMonitoringSummary(
      totalInstances = list.size,
      pendingCount = list.count { it.status == WorkflowInstanceStatus.PENDING },
      revisionCount = list.count { it.status == WorkflowInstanceStatus.REVISION_REQUESTED },
      approvedCount = list.count { it.status == WorkflowInstanceStatus.APPROVED },
      rejectedCount = list.count { it.status == WorkflowInstanceStatus.REJECTED },
      cancelledCount = list.count { it.status == WorkflowInstanceStatus.CANCELLED || it.status == WorkflowInstanceStatus.WITHDRAWN },
      overdueTasksCount = overdue,
      escalatedTasksCount = escalated,
      avgCompletionHours = if (completed.isNotEmpty()) 3.0 else null,
      slaAchievementPercent = if (completed.isNotEmpty()) (onTime * 100.0) / completed.size else null,
      volumeByModule = list.groupingBy { it.module }.eachCount(),
      bottleneckByNodeLabel = bottlenecks,
      workloadByApprover = workload,
    )
  }

  override suspend fun loadHub(
    context: WorkflowContext,
    moduleFilter: WorkflowModule?,
    statusFilter: WorkflowInstanceStatus?,
  ): Result<WorkflowHubBundle> = mutex.withLock {
    if (!context.canAccessModule) {
      return Result.failure(SecurityException("Akses ditolak: Anda tidak memiliki izin mengakses Workflow Engine."))
    }
    val allScoped = scopedInstances(context)
    val filtered = allScoped.filter {
      (moduleFilter == null || it.module == moduleFilter) && (statusFilter == null || it.status == statusFilter)
    }
    // Redact sensitive payroll summary for non-Finance/Owner/HR_Manager roles if needed
    val safeInstances = filtered.map { inst ->
      if (inst.isHighImpactSensitive && context.role !in listOf(NexRole.PAYROLL_ADMIN, NexRole.FINANCE, NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN)) {
        inst.copy(businessSummary = "[Transaksi Finansial Sensitif — Akses Terbatas]")
      } else inst
    }
    val safeMonitor = if (context.canMonitor) buildMonitoring(allScoped) else null
    val visibleDefs = if (context.canViewTemplates || context.canDesign) definitions.filter { it.tenantId == context.tenantId } else emptyList()
    val visibleDel = delegations.filter { it.tenantId == context.tenantId && (context.hasPermission(WorkflowPermissions.DELEGATION_MANAGE_ANY) || it.delegatorId == context.actorEmployeeId || it.delegateId == context.actorEmployeeId) }

    return Result.success(
      WorkflowHubBundle(
        instances = safeInstances,
        definitions = visibleDefs,
        templates = if (context.canViewTemplates) WorkflowTemplates.catalog else emptyList(),
        delegations = visibleDel,
        escalations = escalations.filter { it.tenantId == context.tenantId },
        monitoring = safeMonitor,
        actorDirectory = if (context.tenantId == tenantId) directory.filter { it.isActive } else emptyList(),
      ),
    )
  }

  override suspend fun startInstance(
    context: WorkflowContext,
    definitionCode: String,
    businessTransactionId: String,
    businessSummary: String,
    attributes: Map<String, String>,
    idempotencyKey: String,
    isHighImpactSensitive: Boolean,
  ): Result<WorkflowInstance> = mutex.withLock {
    if (!context.canAccessModule) return Result.failure(SecurityException("Akses ditolak."))
    val idemKey = "${context.tenantId}|start|$idempotencyKey"
    idempotencyResults[idemKey]?.let { return Result.success(it) }

    val def = definitions.firstOrNull { it.tenantId == context.tenantId && it.code == definitionCode && it.isActive }
      ?: return Result.failure(IllegalArgumentException("Definisi workflow '$definitionCode' tidak ditemukan atau tidak aktif."))
    val version = def.latestPublishedVersion
      ?: return Result.failure(IllegalStateException("Workflow belum memiliki versi terbit."))
    val startNode = version.nodes.first { it.type == WorkflowNodeType.START }
    val firstNode = WorkflowEngine.selectNextNode(version, startNode.id, attributes).getOrElse { return Result.failure(it) }
    val resolved = WorkflowEngine.resolveApprovers(firstNode.approverRules, context.actorEmployeeId, context.departmentId ?: "dept-product-design", directory)
      .getOrElse { return Result.failure(it) }

    val instId = "wfi-${++seq}"
    val taskId = "wft-$seq"
    val activeDels = delegations.filter { it.tenantId == context.tenantId && it.isActive && def.module in it.applicableModules }
    val assignments = resolved.mapIndexed { idx, actor ->
      val del = if (firstNode.allowDelegation) activeDels.firstOrNull { it.delegatorId == actor.employeeId } else null
      WorkflowAssignment(
        id = "wfa-$seq-$idx", taskId = taskId,
        originalApproverId = actor.employeeId, originalApproverName = actor.name,
        effectiveApproverId = del?.delegateId ?: actor.employeeId,
        effectiveApproverName = del?.delegateName ?: actor.name,
        approverRole = del?.delegateRole ?: actor.role,
        delegatedFromId = del?.delegatorId, delegationId = del?.id,
      )
    }
    val slaHours = firstNode.slaPolicy?.targetDurationHours ?: 24
    val created = WorkflowInstance(
      id = instId, tenantId = context.tenantId, definitionId = def.id, definitionCode = def.code,
      versionId = version.id, versionNumber = version.versionNumber, module = def.module,
      businessTransactionId = businessTransactionId, businessSummary = businessSummary,
      requesterEmployeeId = context.actorEmployeeId, requesterName = context.actorName,
      departmentId = context.departmentId ?: "dept-product-design", departmentName = "Produk & Desain",
      branchId = context.branchId ?: "wp-jakarta-hq", branchName = "Jakarta HQ",
      status = WorkflowInstanceStatus.PENDING, currentNodeId = firstNode.id,
      isHighImpactSensitive = isHighImpactSensitive, attributes = attributes,
      tasks = listOf(WorkflowTask(taskId, instId, firstNode.id, firstNode.label, 1, firstNode.approvalMode, firstNode.parallelRule, firstNode.parallelMinCount, WorkflowTaskStatus.PENDING, assignments, slaHours.toLong(), slaHours, requireMakerChecker = firstNode.requireMakerChecker)),
      events = listOf(WorkflowEvent("wfe-${++seq}", context.tenantId, instId, "2026-12-27T09:00:00Z", context.actorEmployeeId, context.actorName, context.role, "SUBMITTED", "Mulai", businessSummary)),
      createdAtIso = "2026-12-27T09:00:00Z", updatedAtIso = "2026-12-27T09:00:00Z",
    )
    instances.add(0, created)
    idempotencyResults[idemKey] = created
    return Result.success(created)
  }

  override suspend fun performAction(
    context: WorkflowContext,
    instanceId: String,
    action: WorkflowActionType,
    comment: String,
    idempotencyKey: String,
    expectedRevision: Int,
    reassignToEmployeeId: String?,
  ): Result<WorkflowInstance> = mutex.withLock {
    val idemKey = "${context.tenantId}|act|$idempotencyKey"
    idempotencyResults[idemKey]?.let { return Result.success(it) }

    val idx = instances.indexOfFirst { it.id == instanceId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(SecurityException("Workflow tidak ditemukan atau akses lintas tenant ditolak."))
    val inst = instances[idx]
    val activeTaskIdx = inst.tasks.indexOfLast { it.status == WorkflowTaskStatus.PENDING || it.status == WorkflowTaskStatus.ESCALATED }
    val activeTask = if (activeTaskIdx >= 0) inst.tasks[activeTaskIdx] else null

    WorkflowEngine.validateAction(inst, activeTask, context, action, comment, expectedRevision).getOrElse { return Result.failure(it) }

    val now = "2026-12-27T09:15:00Z"
    val updated: WorkflowInstance =
      when (action) {
        WorkflowActionType.APPROVE, WorkflowActionType.REJECT, WorkflowActionType.REQUEST_REVISION -> {
          val t = activeTask!!
          val decisionStatus = when (action) {
            WorkflowActionType.APPROVE -> WorkflowTaskStatus.APPROVED
            WorkflowActionType.REJECT -> WorkflowTaskStatus.REJECTED
            else -> WorkflowTaskStatus.REVISION_REQUESTED
          }
          val delegatedActor = t.assignments.firstOrNull { it.effectiveApproverId == context.actorEmployeeId }?.let { a -> a.delegatedFromId?.let { a.originalApproverName } }
          val newAssignments = t.assignments.map { a ->
            if (a.effectiveApproverId == context.actorEmployeeId && a.status == WorkflowTaskStatus.PENDING) {
              a.copy(status = decisionStatus, decidedAtIso = now, decisionComment = comment.ifBlank { null })
            } else a
          }
          val outcome = WorkflowEngine.evaluateTaskOutcome(t, newAssignments)
          val updatedTask = t.copy(status = outcome, assignments = newAssignments)
          val tasksList = inst.tasks.toMutableList().also { it[activeTaskIdx] = updatedTask }
          var newStatus = inst.status
          var nextNodeId = inst.currentNodeId

          when (outcome) {
            WorkflowTaskStatus.REJECTED -> { newStatus = WorkflowInstanceStatus.REJECTED; nextNodeId = null }
            WorkflowTaskStatus.REVISION_REQUESTED -> { newStatus = WorkflowInstanceStatus.REVISION_REQUESTED }
            WorkflowTaskStatus.APPROVED -> {
              val def = definitions.firstOrNull { it.id == inst.definitionId }
              val pinnedVersion = def?.versions?.firstOrNull { it.id == inst.versionId }
              if (pinnedVersion != null && inst.currentNodeId != null) {
                var cursorNode = WorkflowEngine.selectNextNode(pinnedVersion, inst.currentNodeId, inst.attributes).getOrNull()
                while (cursorNode != null && cursorNode.type == WorkflowNodeType.CONDITION) {
                  cursorNode = WorkflowEngine.selectNextNode(pinnedVersion, cursorNode.id, inst.attributes).getOrNull()
                }
                if (cursorNode == null || cursorNode.type == WorkflowNodeType.END_APPROVED) {
                  newStatus = WorkflowInstanceStatus.APPROVED; nextNodeId = null
                } else {
                  val resolvedNext = WorkflowEngine.resolveApprovers(cursorNode.approverRules, inst.requesterEmployeeId, inst.departmentId, directory).getOrElse { return Result.failure(it) }
                  val nextTaskId = "wft-${++seq}"
                  val nextAssignments = resolvedNext.mapIndexed { i, actor ->
                    WorkflowAssignment("wfa-$seq-$i", nextTaskId, actor.employeeId, actor.name, actor.employeeId, actor.name, actor.role)
                  }
                  tasksList += WorkflowTask(nextTaskId, inst.id, cursorNode.id, cursorNode.label, tasksList.size + 1, cursorNode.approvalMode, cursorNode.parallelRule, cursorNode.parallelMinCount, WorkflowTaskStatus.PENDING, nextAssignments, (cursorNode.slaPolicy?.targetDurationHours ?: 24).toLong(), cursorNode.slaPolicy?.targetDurationHours ?: 24, requireMakerChecker = cursorNode.requireMakerChecker)
                  nextNodeId = cursorNode.id
                }
              } else {
                newStatus = WorkflowInstanceStatus.APPROVED; nextNodeId = null
              }
            }
            else -> Unit
          }

          inst.copy(
            status = newStatus, currentNodeId = nextNodeId, tasks = tasksList,
            events = inst.events + WorkflowEvent("wfe-${++seq}", context.tenantId, inst.id, now, context.actorEmployeeId, context.actorName, context.role, action.name, t.nodeLabel, comment.ifBlank { null }, delegatedActor),
            updatedAtIso = now, revisionNumber = inst.revisionNumber + 1,
          )
        }
        WorkflowActionType.WITHDRAW -> inst.copy(
          status = WorkflowInstanceStatus.WITHDRAWN, currentNodeId = null,
          tasks = inst.tasks.map { if (it.status == WorkflowTaskStatus.PENDING) it.copy(status = WorkflowTaskStatus.CANCELLED) else it },
          events = inst.events + WorkflowEvent("wfe-${++seq}", context.tenantId, inst.id, now, context.actorEmployeeId, context.actorName, context.role, "WITHDRAWN", null, comment.ifBlank { "Ditarik kembali oleh pengaju." }),
          updatedAtIso = now, revisionNumber = inst.revisionNumber + 1,
        )
        WorkflowActionType.CANCEL -> inst.copy(
          status = WorkflowInstanceStatus.CANCELLED, currentNodeId = null,
          tasks = inst.tasks.map { if (it.status == WorkflowTaskStatus.PENDING) it.copy(status = WorkflowTaskStatus.CANCELLED) else it },
          events = inst.events + WorkflowEvent("wfe-${++seq}", context.tenantId, inst.id, now, context.actorEmployeeId, context.actorName, context.role, "CANCELLED", null, comment),
          updatedAtIso = now, revisionNumber = inst.revisionNumber + 1,
        )
        WorkflowActionType.RESUBMIT -> {
          val reopened = inst.tasks.mapIndexed { i, t ->
            if (i == inst.tasks.lastIndex) t.copy(status = WorkflowTaskStatus.PENDING, assignments = t.assignments.map { it.copy(status = WorkflowTaskStatus.PENDING, decidedAtIso = null) })
            else t
          }
          inst.copy(
            status = WorkflowInstanceStatus.PENDING, tasks = reopened,
            events = inst.events + WorkflowEvent("wfe-${++seq}", context.tenantId, inst.id, now, context.actorEmployeeId, context.actorName, context.role, "RESUBMITTED", null, comment.ifBlank { "Diajukan ulang setelah revisi." }),
            updatedAtIso = now, revisionNumber = inst.revisionNumber + 1,
          )
        }
        WorkflowActionType.REASSIGN -> {
          val target = directory.firstOrNull { it.employeeId == reassignToEmployeeId && it.isActive }
            ?: return Result.failure(IllegalArgumentException("Pengguna tujuan pengalihan tidak ditemukan."))
          val t = activeTask ?: return Result.failure(IllegalStateException("Tidak ada task aktif untuk dialihkan."))
          val newAssignments = t.assignments.mapIndexed { i, a ->
            if (i == 0 && a.status == WorkflowTaskStatus.PENDING) a.copy(effectiveApproverId = target.employeeId, effectiveApproverName = target.name, approverRole = target.role)
            else a
          }
          inst.copy(
            tasks = inst.tasks.toMutableList().also { it[activeTaskIdx] = t.copy(assignments = newAssignments) },
            events = inst.events + WorkflowEvent("wfe-${++seq}", context.tenantId, inst.id, now, context.actorEmployeeId, context.actorName, context.role, "REASSIGNED", t.nodeLabel, "Dialihkan ke ${target.name}. $comment"),
            updatedAtIso = now, revisionNumber = inst.revisionNumber + 1,
          )
        }
        WorkflowActionType.DELEGATE -> inst
      }

    instances[idx] = updated
    idempotencyResults[idemKey] = updated
    return Result.success(updated)
  }

  override suspend fun createDraftVersion(
    context: WorkflowContext,
    definitionId: String,
    effectiveFromIso: String,
    changeSummary: String,
    removeApproverForValidationTest: Boolean,
  ): Result<WorkflowVersion> = mutex.withLock {
    if (!context.canDesign) return Result.failure(SecurityException("Izin workflow.definition.manage diperlukan."))
    val idx = definitions.indexOfFirst { it.id == definitionId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(IllegalArgumentException("Definisi tidak ditemukan."))
    val def = definitions[idx]
    val base = def.versions.maxByOrNull { it.versionNumber } ?: return Result.failure(IllegalStateException("Tidak ada versi dasar."))
    var draft = WorkflowEngine.cloneAsNewDraft(def, base, effectiveFromIso, changeSummary)
    if (removeApproverForValidationTest) {
      draft = draft.copy(nodes = draft.nodes.map { if (it.type == WorkflowNodeType.APPROVAL) it.copy(approverRules = emptyList()) else it })
    }
    definitions[idx] = def.copy(versions = def.versions + draft)
    return Result.success(draft)
  }

  override suspend fun publishVersion(
    context: WorkflowContext,
    definitionId: String,
    versionId: String,
  ): Result<WorkflowVersion> = mutex.withLock {
    if (!context.canPublish) return Result.failure(SecurityException("Izin workflow.version.publish diperlukan."))
    val dIdx = definitions.indexOfFirst { it.id == definitionId && it.tenantId == context.tenantId }
    if (dIdx < 0) return Result.failure(IllegalArgumentException("Definisi tidak ditemukan."))
    val def = definitions[dIdx]
    val vIdx = def.versions.indexOfFirst { it.id == versionId }
    if (vIdx < 0) return Result.failure(IllegalArgumentException("Versi tidak ditemukan."))
    val target = def.versions[vIdx]
    if (target.status == WorkflowVersionStatus.PUBLISHED) {
      return Result.failure(IllegalStateException("Versi sudah terbit dan bersifat immutabel."))
    }
    val errors = WorkflowEngine.validateVersionForPublish(target)
    if (errors.isNotEmpty()) {
      return Result.failure(IllegalArgumentException(errors.joinToString(" | ") { "${it.code}: ${it.message}" }))
    }
    val published = target.copy(status = WorkflowVersionStatus.PUBLISHED, publishedAtIso = "2026-12-27T09:20:00Z", publishedBy = context.actorName)
    definitions[dIdx] = def.copy(versions = def.versions.toMutableList().also { it[vIdx] = published })
    return Result.success(published)
  }

  override suspend fun createDelegation(
    context: WorkflowContext,
    delegateId: String,
    startDateIso: String,
    endDateIso: String,
    applicableModules: Set<WorkflowModule>,
    reason: String,
  ): Result<WorkflowDelegation> = mutex.withLock {
    if (!context.canManageDelegation) return Result.failure(SecurityException("Izin delegasi diperlukan."))
    val delegate = directory.firstOrNull { it.employeeId == delegateId && it.isActive }
      ?: return Result.failure(IllegalArgumentException("Penerima delegasi tidak ditemukan."))
    val candidate = WorkflowDelegation(
      id = "wfd-${++seq}", tenantId = context.tenantId,
      delegatorId = context.actorEmployeeId, delegatorName = context.actorName, delegatorRole = context.role,
      delegateId = delegate.employeeId, delegateName = delegate.name, delegateRole = delegate.role,
      startDateIso = startDateIso, endDateIso = endDateIso, applicableModules = applicableModules,
      scopeLabel = context.scopeLabel, reason = reason, isActive = true,
    )
    WorkflowEngine.validateDelegation(candidate, delegations).getOrElse { return Result.failure(it) }
    delegations.add(0, candidate)
    return Result.success(candidate)
  }

  override suspend fun revokeDelegation(
    context: WorkflowContext,
    delegationId: String,
    reason: String,
  ): Result<WorkflowDelegation> = mutex.withLock {
    val idx = delegations.indexOfFirst { it.id == delegationId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(IllegalArgumentException("Delegasi tidak ditemukan."))
    val del = delegations[idx]
    if (del.delegatorId != context.actorEmployeeId && !context.hasPermission(WorkflowPermissions.DELEGATION_MANAGE_ANY)) {
      return Result.failure(SecurityException("Anda tidak berwenang mencabut delegasi ini."))
    }
    val revoked = del.copy(isActive = false, revokedAtIso = "2026-12-27T09:30:00Z", revokedReason = reason)
    delegations[idx] = revoked
    // Explicit revocation policy: revert pending delegated assignments back to original approver
    instances.forEachIndexed { iIdx, inst ->
      if (inst.tenantId == context.tenantId && inst.status == WorkflowInstanceStatus.PENDING) {
        val updatedTasks = inst.tasks.map { t ->
          if (t.status == WorkflowTaskStatus.PENDING) {
            t.copy(assignments = t.assignments.map { a ->
              if (a.delegationId == delegationId && a.status == WorkflowTaskStatus.PENDING) {
                a.copy(effectiveApproverId = a.originalApproverId, effectiveApproverName = a.originalApproverName, delegatedFromId = null, delegationId = null)
              } else a
            })
          } else t
        }
        instances[iIdx] = inst.copy(tasks = updatedTasks)
      }
    }
    return Result.success(revoked)
  }

  override suspend fun runSlaEscalationCheck(
    context: WorkflowContext,
    simulatedElapsedHours: Long,
  ): Result<List<WorkflowEscalationEvent>> = mutex.withLock {
    if (!context.hasPermission(WorkflowPermissions.ESCALATION_TRIGGER)) {
      return Result.failure(SecurityException("Izin workflow.escalation.trigger diperlukan."))
    }
    val createdEvents = mutableListOf<WorkflowEscalationEvent>()
    instances.forEachIndexed { idx, inst ->
      if (inst.tenantId != context.tenantId || inst.status != WorkflowInstanceStatus.PENDING) return@forEachIndexed
      val updatedTasks = inst.tasks.map { t ->
        if (t.status == WorkflowTaskStatus.PENDING && simulatedElapsedHours > t.slaHours) {
          val ev = WorkflowEscalationEvent("wfe-esc-${++seq}", context.tenantId, inst.id, t.id, "2026-12-27T10:00:00Z", NexRole.DEPARTMENT_MANAGER, "Melewati target SLA (${t.slaHours} jam); dieskalasi tanpa auto-approve/reject.", reminderOnly = false)
          createdEvents += ev
          escalations += ev
          t.copy(status = WorkflowTaskStatus.ESCALATED, isOverdue = true, reminderSent = true, escalationCount = t.escalationCount + 1)
        } else t
      }
      if (updatedTasks != inst.tasks) {
        instances[idx] = inst.copy(tasks = updatedTasks, updatedAtIso = "2026-12-27T10:00:00Z")
      }
    }
    return Result.success(createdEvents)
  }
}
