package com.example.feature.workflow.core.domain

import com.example.core.model.NexRole

/**
 * Pure deterministic core engine for NexHR Phase 09D — Universal Workflow Engine.
 *
 * Security & correctness invariants:
 * - Zero arbitrary SQL or code evaluation in condition routing (strict typed fields & operators).
 * - Published versions are immutable; definitions are validated thoroughly before publication.
 * - Missing/inactive approvers fail safely and NEVER silently skip required steps.
 * - Self-approval and maker-checker separation are strictly enforced.
 * - SLA expiry triggers reminders/escalation by default — never unauthorized auto-approve/reject.
 */
object WorkflowEngine {

  /** Validates a workflow version before publication. */
  fun validateVersionForPublish(version: WorkflowVersion): List<WorkflowValidationError> {
    val errors = mutableListOf<WorkflowValidationError>()
    val nodeMap = version.nodes.associateBy { it.id }

    val startNodes = version.nodes.filter { it.type == WorkflowNodeType.START }
    if (startNodes.size != 1) {
      errors += WorkflowValidationError("INVALID_START", "Workflow wajib memiliki tepat 1 node START (ditemukan ${startNodes.size}).")
    }
    if (version.nodes.none { it.type == WorkflowNodeType.END_APPROVED }) {
      errors += WorkflowValidationError("MISSING_END", "Workflow wajib memiliki minimal 1 node END_APPROVED.")
    }

    // Node-level validation: approvers, parallel rules, SLA
    for (node in version.nodes) {
      if (node.type == WorkflowNodeType.APPROVAL) {
        if (node.approverRules.isEmpty()) {
          errors += WorkflowValidationError("MISSING_APPROVER", "Tahap '${node.label}' belum memiliki penyetuju.")
        }
        if (node.approvalMode == ApprovalMode.PARALLEL &&
          node.parallelRule == ParallelCompletionRule.MIN_COUNT &&
          (node.parallelMinCount < 1 || node.parallelMinCount > node.approverRules.size)
        ) {
          errors += WorkflowValidationError(
            "CONFLICTING_PARALLEL_RULE",
            "Tahap paralel '${node.label}' membutuhkan minCount antara 1 dan ${node.approverRules.size}.",
          )
        }
        node.slaPolicy?.let { sla ->
          if (sla.targetDurationHours <= 0) {
            errors += WorkflowValidationError("INVALID_SLA", "SLA tahap '${node.label}' harus > 0 jam.")
          }
        }
      }
      if (node.type == WorkflowNodeType.CONDITION) {
        val out = version.transitions.filter { it.fromNodeId == node.id }
        if (out.isEmpty()) {
          errors += WorkflowValidationError("UNHANDLED_BRANCH", "Node kondisi '${node.label}' tidak memiliki cabang keluar.")
        } else if (out.none { it.isFallbackBranch }) {
          errors += WorkflowValidationError("MISSING_FALLBACK", "Node kondisi '${node.label}' wajib memiliki cabang fallback/default.")
        }
        out.filter { !it.isFallbackBranch }.forEach { tr ->
          val cond = tr.condition
          if (cond == null || cond.expectedValue.isBlank()) {
            errors += WorkflowValidationError("INVALID_CONDITION", "Cabang pada '${node.label}' memiliki kondisi kosong.")
          } else if (cond.field in listOf(ConditionField.LEAVE_DURATION_DAYS, ConditionField.OVERTIME_HOURS, ConditionField.AMOUNT_IDR)) {
            if (cond.operator != ConditionOperator.IN && cond.expectedValue.trim().toDoubleOrNull() == null) {
              errors += WorkflowValidationError("INVALID_CONDITION_TYPE", "Nilai kondisi '${cond.field.label}' harus berupa angka valid.")
            }
          }
        }
      }
    }

    // Validate transition targets exist
    for (tr in version.transitions) {
      if (tr.fromNodeId !in nodeMap || tr.toNodeId !in nodeMap) {
        errors += WorkflowValidationError("BROKEN_TRANSITION", "Transisi '${tr.id}' menunjuk node yang tidak ditemukan.")
      }
    }

    // Reachability check from START
    if (startNodes.size == 1) {
      val adj = version.transitions.groupBy { it.fromNodeId }
      val visited = mutableSetOf<String>()
      val queue = ArrayDeque<String>()
      queue.add(startNodes.first().id)
      while (queue.isNotEmpty()) {
        val curr = queue.removeFirst()
        if (visited.add(curr)) {
          adj[curr].orEmpty().forEach { queue.add(it.toNodeId) }
        }
      }
      val unreachable = version.nodes.filter { it.id !in visited }
      unreachable.forEach { n ->
        errors += WorkflowValidationError("UNREACHABLE_NODE", "Node '${n.label}' tidak terjangkau dari START.")
      }

      // Cycle detection (DFS 3-color)
      val color = mutableMapOf<String, Int>() // 0=white, 1=gray, 2=black
      var hasCycle = false
      fun dfs(u: String) {
        color[u] = 1
        for (edge in adj[u].orEmpty()) {
          val v = edge.toNodeId
          when (color[v] ?: 0) {
            1 -> { hasCycle = true; return }
            0 -> dfs(v)
          }
        }
        color[u] = 2
      }
      for (n in version.nodes) {
        if ((color[n.id] ?: 0) == 0 && !hasCycle) dfs(n.id)
      }
      if (hasCycle) {
        errors += WorkflowValidationError("CIRCULAR_ROUTING", "Terdeteksi perutean melingkar (cycle) dalam alur workflow.")
      }
    }

    return errors
  }

  /** Creates a new mutable DRAFT version derived from a published version (never mutates in place). */
  fun cloneAsNewDraft(
    definition: WorkflowDefinition,
    baseVersion: WorkflowVersion,
    effectiveFromIso: String,
    changeSummary: String,
  ): WorkflowVersion {
    val nextNum = (definition.versions.maxOfOrNull { it.versionNumber } ?: 0) + 1
    return baseVersion.copy(
      id = "${definition.id}-v$nextNum",
      versionNumber = nextNum,
      status = WorkflowVersionStatus.DRAFT,
      effectiveFromIso = effectiveFromIso,
      publishedAtIso = null,
      publishedBy = null,
      changeSummary = changeSummary,
    )
  }

  /** Strict typed condition evaluation without SQL or dynamic code execution. */
  fun evaluateCondition(
    condition: WorkflowCondition,
    attributes: Map<String, String>,
  ): Boolean {
    val rawActual = attributes[condition.field.key]?.trim() ?: return false
    val rawExpected = condition.expectedValue.trim()

    if (condition.operator == ConditionOperator.IN) {
      val allowed = rawExpected.split(",").map { it.trim().lowercase() }.toSet()
      return rawActual.lowercase() in allowed
    }

    val isNumeric =
      condition.field in listOf(ConditionField.LEAVE_DURATION_DAYS, ConditionField.OVERTIME_HOURS, ConditionField.AMOUNT_IDR)
    return if (isNumeric) {
      val actual = rawActual.toDoubleOrNull() ?: return false
      val expected = rawExpected.toDoubleOrNull() ?: return false
      when (condition.operator) {
        ConditionOperator.EQ -> actual == expected
        ConditionOperator.NEQ -> actual != expected
        ConditionOperator.GT -> actual > expected
        ConditionOperator.GTE -> actual >= expected
        ConditionOperator.LT -> actual < expected
        ConditionOperator.LTE -> actual <= expected
        ConditionOperator.IN -> false
      }
    } else {
      when (condition.operator) {
        ConditionOperator.EQ -> rawActual.equals(rawExpected, ignoreCase = true)
        ConditionOperator.NEQ -> !rawActual.equals(rawExpected, ignoreCase = true)
        else -> false
      }
    }
  }

  /** Selects the next node along transitions using conditional routing and explicit fallback. */
  fun selectNextNode(
    version: WorkflowVersion,
    fromNodeId: String,
    attributes: Map<String, String>,
  ): Result<WorkflowNode> {
    val nodeMap = version.nodes.associateBy { it.id }
    val outgoing = version.transitions.filter { it.fromNodeId == fromNodeId }
    if (outgoing.isEmpty()) {
      return Result.failure(IllegalStateException("Tidak ada transisi keluar dari node '$fromNodeId'."))
    }
    val matched = outgoing.firstOrNull { !it.isFallbackBranch && it.condition != null && evaluateCondition(it.condition, attributes) }
      ?: outgoing.firstOrNull { !it.isFallbackBranch && it.condition == null }
      ?: outgoing.firstOrNull { it.isFallbackBranch }
      ?: return Result.failure(IllegalStateException("Tidak ada cabang kondisi yang cocok dari node '$fromNodeId'."))

    val target = nodeMap[matched.toNodeId]
      ?: return Result.failure(IllegalStateException("Target node '${matched.toNodeId}' tidak ditemukan."))
    return Result.success(target)
  }

  /**
   * Resolves dynamic approvers safely against the tenant actor directory.
   * Never silently skips a required approval step if an approver is missing or inactive.
   */
  fun resolveApprovers(
    rules: List<WorkflowApproverRule>,
    requesterId: String,
    departmentId: String,
    directory: List<WorkflowActorDirectoryEntry>,
  ): Result<List<WorkflowActorDirectoryEntry>> {
    if (rules.isEmpty()) {
      return Result.failure(IllegalStateException("Aturan penyetuju kosong; langkah tidak boleh dilewati."))
    }
    val activeDir = directory.filter { it.isActive }
    val requester = directory.firstOrNull { it.employeeId == requesterId }
    val resolved = mutableListOf<WorkflowActorDirectoryEntry>()

    for (rule in rules) {
      val candidate =
        when (rule.source) {
          DynamicApproverSource.DIRECT_SUPERVISOR ->
            requester?.supervisorId?.let { supId -> activeDir.firstOrNull { it.employeeId == supId } }
          DynamicApproverSource.DEPARTMENT_MANAGER, DynamicApproverSource.ORG_RELATIONSHIP ->
            activeDir.firstOrNull { it.role == NexRole.DEPARTMENT_MANAGER && it.departmentId == departmentId }
              ?: activeDir.firstOrNull { it.role == NexRole.BRANCH_MANAGER }
          DynamicApproverSource.HR_ROLE ->
            activeDir.firstOrNull { it.role == (rule.roleCode ?: NexRole.HR_MANAGER) }
              ?: activeDir.firstOrNull { it.role == NexRole.HR_ADMIN }
          DynamicApproverSource.PAYROLL_ROLE ->
            activeDir.firstOrNull { it.role == (rule.roleCode ?: NexRole.FINANCE) }
              ?: activeDir.firstOrNull { it.role == NexRole.PAYROLL_ADMIN }
          DynamicApproverSource.TENANT_ADMIN ->
            activeDir.firstOrNull { it.role == NexRole.TENANT_OWNER }
              ?: activeDir.firstOrNull { it.role == NexRole.TENANT_ADMIN }
          DynamicApproverSource.EXPLICIT_USER ->
            rule.explicitUserId?.let { uid -> activeDir.firstOrNull { it.employeeId == uid } }
        }
      if (candidate == null) {
        return Result.failure(
          IllegalStateException("Penyetuju wajib (${rule.source.label}) tidak ditemukan atau tidak aktif. Langkah tidak dilewati otomatis."),
        )
      }
      if (resolved.none { it.employeeId == candidate.employeeId }) {
        resolved += candidate
      }
    }
    return Result.success(resolved)
  }

  /** Evaluates completion status for sequential or parallel approval tasks. */
  fun evaluateTaskOutcome(
    task: WorkflowTask,
    updatedAssignments: List<WorkflowAssignment>,
    rejectStopsWorkflow: Boolean = true,
  ): WorkflowTaskStatus {
    if (updatedAssignments.any { it.status == WorkflowTaskStatus.REVISION_REQUESTED }) {
      return WorkflowTaskStatus.REVISION_REQUESTED
    }
    val rejectedCount = updatedAssignments.count { it.status == WorkflowTaskStatus.REJECTED }
    val approvedCount = updatedAssignments.count { it.status == WorkflowTaskStatus.APPROVED }
    val total = updatedAssignments.size

    if (task.approvalMode == ApprovalMode.SEQUENTIAL) {
      return when {
        rejectedCount > 0 -> WorkflowTaskStatus.REJECTED
        approvedCount == total && total > 0 -> WorkflowTaskStatus.APPROVED
        else -> WorkflowTaskStatus.PENDING
      }
    }

    // Parallel completion rules
    return when (task.parallelRule) {
      ParallelCompletionRule.ALL_MUST_APPROVE ->
        when {
          rejectedCount > 0 && rejectStopsWorkflow -> WorkflowTaskStatus.REJECTED
          approvedCount == total && total > 0 -> WorkflowTaskStatus.APPROVED
          else -> WorkflowTaskStatus.PENDING
        }
      ParallelCompletionRule.ANY_ONE_APPROVES ->
        when {
          approvedCount >= 1 -> WorkflowTaskStatus.APPROVED
          rejectedCount == total && total > 0 -> WorkflowTaskStatus.REJECTED
          else -> WorkflowTaskStatus.PENDING
        }
      ParallelCompletionRule.MIN_COUNT -> {
        val needed = task.parallelMinCount.coerceIn(1, total.coerceAtLeast(1))
        val remaining = total - approvedCount - rejectedCount
        when {
          approvedCount >= needed -> WorkflowTaskStatus.APPROVED
          approvedCount + remaining < needed -> WorkflowTaskStatus.REJECTED
          else -> WorkflowTaskStatus.PENDING
        }
      }
    }
  }

  /** Validates temporary delegation rules: no self-delegation, no privilege escalation, no cycles. */
  fun validateDelegation(
    candidate: WorkflowDelegation,
    existingActive: List<WorkflowDelegation>,
  ): Result<Unit> {
    if (candidate.delegatorId == candidate.delegateId) {
      return Result.failure(IllegalArgumentException("Delegasi ke diri sendiri tidak diperbolehkan."))
    }
    if (candidate.endDateIso < candidate.startDateIso) {
      return Result.failure(IllegalArgumentException("Tanggal akhir delegasi tidak boleh sebelum tanggal mulai."))
    }
    if (candidate.reason.isBlank()) {
      return Result.failure(IllegalArgumentException("Alasan delegasi wajib diisi."))
    }
    if (candidate.applicableModules.isEmpty()) {
      return Result.failure(IllegalArgumentException("Pilih minimal satu modul workflow untuk delegasi."))
    }
    val delegatorPerms = WorkflowPermissions.permissionsForRole(candidate.delegatorRole)
    if (WorkflowPermissions.ACTION_APPROVE !in delegatorPerms) {
      return Result.failure(SecurityException("Delegator tidak memiliki izin persetujuan untuk didelegasikan."))
    }
    val delegatePerms = WorkflowPermissions.permissionsForRole(candidate.delegateRole)
    if (WorkflowPermissions.ACTION_APPROVE !in delegatePerms) {
      return Result.failure(SecurityException("Penerima delegasi tidak memiliki otorisasi dasar sebagai penyetuju."))
    }

    // Cycle detection across active delegation graph (delegator -> delegate)
    val graph = existingActive.filter { it.isActive && it.tenantId == candidate.tenantId }.groupBy { it.delegatorId }
    val visited = mutableSetOf<String>()
    val stack = ArrayDeque<String>()
    stack.add(candidate.delegateId)
    while (stack.isNotEmpty()) {
      val curr = stack.removeFirst()
      if (curr == candidate.delegatorId) {
        return Result.failure(IllegalStateException("Terdeteksi delegasi melingkar (circular delegation) yang dilarang."))
      }
      if (visited.add(curr)) {
        graph[curr].orEmpty().forEach { stack.add(it.delegateId) }
      }
    }
    return Result.success(Unit)
  }

  /**
   * Computes SLA reminder & escalation status without assuming auto-approval/rejection.
   * Working hours mode skips weekends and provided holiday dates.
   */
  fun computeEffectiveElapsedHours(
    createdEpochHour: Long,
    nowEpochHour: Long,
    policy: WorkflowSlaPolicy,
    holidayHourBuckets: Set<Long> = emptySet(),
  ): Long {
    if (nowEpochHour <= createdEpochHour) return 0L
    if (policy.calendarMode == SlaCalendarMode.CALENDAR_HOURS) {
      return nowEpochHour - createdEpochHour
    }
    var count = 0L
    for (h in createdEpochHour until nowEpochHour) {
      val dayIndex = h / 24L
      val hourOfDay = (h % 24L).toInt()
      val isWeekend = (dayIndex % 7L == 5L) || (dayIndex % 7L == 6L)
      val isWorkHour = hourOfDay in 8 until 17
      if (!isWeekend && isWorkHour && dayIndex !in holidayHourBuckets) {
        count++
      }
    }
    return count
  }

  /** Validates workflow transition authorization, state machine, and self-approval/maker-checker policy. */
  fun validateAction(
    instance: WorkflowInstance,
    task: WorkflowTask?,
    context: WorkflowContext,
    action: WorkflowActionType,
    comment: String,
    expectedRevision: Int,
  ): Result<Unit> {
    if (!context.isOnline) {
      return Result.failure(IllegalStateException("Mode offline: keputusan workflow memerlukan status server terbaru dan tidak dapat difinalisasi."))
    }
    if (instance.tenantId != context.tenantId) {
      return Result.failure(SecurityException("Akses lintas tenant ditolak."))
    }
    if (instance.revisionNumber != expectedRevision) {
      return Result.failure(IllegalStateException("Konflik versi: tugas telah diperbarui pengguna lain. Muat ulang terlebih dahulu."))
    }
    when (action) {
      WorkflowActionType.APPROVE, WorkflowActionType.REJECT, WorkflowActionType.REQUEST_REVISION -> {
        if (instance.status != WorkflowInstanceStatus.PENDING) {
          return Result.failure(IllegalStateException("Tindakan tidak valid: status workflow saat ini '${instance.status.label}'."))
        }
        if (!context.canApprove) {
          return Result.failure(SecurityException("Peran Anda tidak memiliki izin untuk memutus persetujuan."))
        }
        if (task == null || task.status != WorkflowTaskStatus.PENDING && task.status != WorkflowTaskStatus.ESCALATED) {
          return Result.failure(IllegalStateException("Tidak ada tugas aktif yang dapat diproses."))
        }
        val assignment = task.assignments.firstOrNull {
          it.effectiveApproverId == context.actorEmployeeId && it.status == WorkflowTaskStatus.PENDING
        } ?: return Result.failure(SecurityException("Anda bukan penyetuju yang ditugaskan untuk tahap ini."))

        // Self-approval & maker-checker enforcement
        if (instance.requesterEmployeeId == context.actorEmployeeId &&
          (instance.isHighImpactSensitive || task.requireMakerChecker || action == WorkflowActionType.APPROVE)
        ) {
          return Result.failure(SecurityException("Persetujuan atas pengajuan sendiri (self-approval) tidak diizinkan."))
        }
        if (assignment.delegatedFromId == instance.requesterEmployeeId) {
          return Result.failure(SecurityException("Tidak dapat menyetujui atas nama pengaju yang sama (conflict of interest)."))
        }
        if ((action == WorkflowActionType.REJECT || action == WorkflowActionType.REQUEST_REVISION) && comment.trim().length < 5) {
          return Result.failure(IllegalArgumentException("Catatan/alasan minimal 5 karakter wajib diisi untuk tindakan ${action.label}."))
        }
      }
      WorkflowActionType.WITHDRAW -> {
        if (instance.requesterEmployeeId != context.actorEmployeeId) {
          return Result.failure(SecurityException("Hanya pengaju asli yang dapat menarik kembali permintaan ini."))
        }
        if (instance.status != WorkflowInstanceStatus.PENDING && instance.status != WorkflowInstanceStatus.REVISION_REQUESTED) {
          return Result.failure(IllegalStateException("Permintaan dengan status '${instance.status.label}' tidak dapat ditarik kembali."))
        }
      }
      WorkflowActionType.RESUBMIT -> {
        if (instance.requesterEmployeeId != context.actorEmployeeId) {
          return Result.failure(SecurityException("Hanya pengaju asli yang dapat mengajukan ulang permintaan revisi."))
        }
        if (instance.status != WorkflowInstanceStatus.REVISION_REQUESTED) {
          return Result.failure(IllegalStateException("Hanya permintaan berstatus 'Perlu Revisi' yang dapat diajukan ulang."))
        }
      }
      WorkflowActionType.CANCEL -> {
        if (instance.status != WorkflowInstanceStatus.PENDING && instance.status != WorkflowInstanceStatus.REVISION_REQUESTED) {
          return Result.failure(IllegalStateException("Permintaan final tidak dapat dibatalkan."))
        }
        if (instance.requesterEmployeeId != context.actorEmployeeId && !context.canReassign) {
          return Result.failure(SecurityException("Anda tidak berwenang membatalkan workflow ini."))
        }
        if (comment.trim().length < 5) {
          return Result.failure(IllegalArgumentException("Alasan pembatalan wajib diisi minimal 5 karakter."))
        }
      }
      WorkflowActionType.REASSIGN -> {
        if (!context.canReassign) {
          return Result.failure(SecurityException("Izin workflow.task.reassign diperlukan untuk mengalihkan tugas."))
        }
        if (task == null || instance.status != WorkflowInstanceStatus.PENDING) {
          return Result.failure(IllegalStateException("Tidak ada tugas aktif yang dapat dialihkan."))
        }
      }
      WorkflowActionType.DELEGATE -> {
        if (!context.canManageDelegation) {
          return Result.failure(SecurityException("Anda tidak memiliki izin mengelola delegasi."))
        }
      }
    }
    return Result.success(Unit)
  }
}
