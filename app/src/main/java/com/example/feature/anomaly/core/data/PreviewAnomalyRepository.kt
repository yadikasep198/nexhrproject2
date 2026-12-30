package com.example.feature.anomaly.core.data

import com.example.core.model.NexRole
import com.example.feature.anomaly.core.domain.*
import com.example.feature.attendance.data.AttendancePreviewSeed
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe local repository for Phase 09F — Advanced Anomaly & Risk Intelligence.
 * Evaluates real operational patterns across Attendance, Overtime, Phase 09B Payroll Traces,
 * Phase 09D Workflow Events, and UI-06/09E Security Audit logs while enforcing strict
 * tenant isolation, immutable evidence/audit logs, and PBAC role visibility.
 */
class PreviewAnomalyRepository(
  private val primaryTenantId: String = AttendancePreviewSeed.TENANT_ID,
) : AnomalyRepository {

  private val mutex = Mutex()
  private var seq = 100
  private val seenEventKeys = mutableSetOf<String>()
  private val processedBatchKeys = mutableMapOf<String, AnomalyDetectionRun>()
  private val findings = mutableListOf<AnomalyFinding>()
  private val notes = mutableListOf<InvestigationNote>()
  private val history = mutableListOf<InvestigationStatusChange>()
  private val auditLogs = mutableListOf<AnomalyAuditEntry>()
  private val runs = mutableListOf<AnomalyDetectionRun>()

  private val ruleConfigs =
    mutableListOf(
      AnomalyRuleConfig("RULE_ATT_GEOFENCE", primaryTenantId, "v1.0", AnomalyCategory.ATTENDANCE, "Deviasi Geofence Berulang (Toleransi GPS)", "Memeriksa deviasi jarak >= 2x setelah dikurangi radius & akurasi GPS; mengabaikan WFH/libur/koreksi disetujui.", DetectionMethodType.PATTERN_SEQUENCE, 250.0, "meter"),
      AnomalyRuleConfig("RULE_ATT_PATTERN", primaryTenantId, "v1.0", AnomalyCategory.ATTENDANCE, "Pola Keterlambatan & Koreksi Berulang", "Memeriksa pola >= N keterlambatan melewati grace period atau perubahan tanpa koreksi disetujui.", DetectionMethodType.PATTERN_SEQUENCE, 3.0, "kejadian"),
      AnomalyRuleConfig("RULE_OT_SPIKE_MAD", primaryTenantId, "v1.0", AnomalyCategory.OVERTIME, "Lonjakan Overtime (MAD & IQR Unit)", "Membandingkan jam lembur unit terhadap baseline historis MAD & batas atas IQR.", DetectionMethodType.STATISTICAL_MAD, 2.8, "MAD z-score"),
      AnomalyRuleConfig("RULE_OT_PAYROLL_MISMATCH", primaryTenantId, "v1.0", AnomalyCategory.OVERTIME, "Selisih Jam Overtime Disetujui vs Payroll", "Mendeteksi selisih > 0.25 jam antara persetujuan lembur dan input snapshot payroll.", DetectionMethodType.RULE_BASED, 0.25, "jam"),
      AnomalyRuleConfig("RULE_PAY_TRACE_INTEGRITY", primaryTenantId, "v1.0", AnomalyCategory.PAYROLL, "Integritas Snapshot & Lock Payroll (09B)", "Memeriksa kecocokan SHA-256 input snapshot, modifikasi pasca-persetujuan, duplikasi komponen, dan ekspor akuntansi.", DetectionMethodType.RULE_BASED, 0.0, "ketidaksesuaian"),
      AnomalyRuleConfig("RULE_PAY_VARIANCE", primaryTenantId, "v1.0", AnomalyCategory.PAYROLL, "Varians Nominal Payroll Antarperiode", "Menandai varians > X% bila tidak ada catatan promosi, THR, atau bonus sah.", DetectionMethodType.STATISTICAL_IQR, 25.0, "%"),
      AnomalyRuleConfig("RULE_WF_GOVERNANCE", primaryTenantId, "v1.0", AnomalyCategory.WORKFLOW, "Integritas Alur & Anti Self-Approval (09D)", "Mendeteksi percobaan self-approval, pelewatan node wajib, atau delegasi berulang >= N.", DetectionMethodType.RULE_BASED, 4.0, "delegasi"),
      AnomalyRuleConfig("RULE_ADM_SENSITIVE_CHANGE", primaryTenantId, "v1.0", AnomalyCategory.ADMIN_SECURITY, "Perubahan Administratif & Akses Ditolak", "Memantau perubahan rekening dekat cut-off, perubahan geofence, ekspor massal, dan >= N penolakan akses.", DetectionMethodType.RULE_BASED, 3.0, "penolakan"),
    )

  init {
    seedInitialDetectionBatch()
  }

  private fun seedInitialDetectionBatch() {
    val initialEvents =
      listOf(
        // 1. Attendance repeated outside-geofence beyond GPS uncertainty
        RawOperationalEvent("ev-att-1", primaryTenantId, "att-101", AnomalyCategory.ATTENDANCE, "Attendance", "att-2026-12-23", "2026-12-23T09:12:00+07:00", "+07:00", "emp-ops-09", "Dian Pratama", "dept-ops", "wp-jakarta-hq", attributes = mapOf("distance_meters" to "510", "gps_accuracy_meters" to "35")),
        RawOperationalEvent("ev-att-2", primaryTenantId, "att-102", AnomalyCategory.ATTENDANCE, "Attendance", "att-2026-12-24", "2026-12-24T09:18:00+07:00", "+07:00", "emp-ops-09", "Dian Pratama", "dept-ops", "wp-jakarta-hq", attributes = mapOf("distance_meters" to "480", "gps_accuracy_meters" to "30")),
        // GPS drift example within accuracy tolerance — MUST NOT trigger finding
        RawOperationalEvent("ev-att-drift", primaryTenantId, "att-103", AnomalyCategory.ATTENDANCE, "Attendance", "att-2026-12-26", "2026-12-26T08:59:00+07:00", "+07:00", "emp-preview-0142", "Budi Santoso", "dept-product-design", "wp-jakarta-hq", attributes = mapOf("distance_meters" to "190", "gps_accuracy_meters" to "80")),
        // 2. Overtime duplicate + payroll mismatch
        RawOperationalEvent("ev-ot-1", primaryTenantId, "ot-201", AnomalyCategory.OVERTIME, "Overtime", "ot-2026-041", "2026-12-20T21:00:00+07:00", "+07:00", "emp-eng-21", "Tariq Akbar", "dept-engineering", "wp-bandung-hub", numericValue = 18.5, attributes = mapOf("ot_date" to "2026-12-20", "shift_window" to "18:00-22:00", "approved_hours" to "4.0", "payroll_paid_hours" to "6.0")),
        RawOperationalEvent("ev-ot-2", primaryTenantId, "ot-202", AnomalyCategory.OVERTIME, "Overtime", "ot-2026-042", "2026-12-20T21:05:00+07:00", "+07:00", "emp-eng-21", "Tariq Akbar", "dept-engineering", "wp-bandung-hub", numericValue = 4.0, attributes = mapOf("ot_date" to "2026-12-20", "shift_window" to "18:00-22:00")),
        // 3. Payroll Phase 09B post-approval / export reconciliation discrepancy (normal promotion excluded)
        RawOperationalEvent("ev-pay-1", primaryTenantId, "pay-301", AnomalyCategory.PAYROLL, "Payroll 09B", "run-2026-12-eng", "2026-12-22T15:30:00+07:00", "+07:00", "emp-fin-check", "Batch Eng Des 2026", "dept-engineering", "wp-jakarta-hq", numericValue = 145000000.0, attributes = mapOf("accounting_export_diff_idr" to "1250000", "snapshot_hash" to "sha256:9b71d224bd")),
        RawOperationalEvent("ev-pay-promo-ok", primaryTenantId, "pay-302", AnomalyCategory.PAYROLL, "Payroll 09B", "run-2026-12-budi", "2026-12-22T15:32:00+07:00", "+07:00", "emp-preview-0142", "Budi Santoso", "dept-product-design", "wp-jakarta-hq", numericValue = 18000000.0, attributes = mapOf("period_variance_pct" to "32.0", "has_promotion_or_salary_change" to "true")),
        // 4. Workflow Phase 09D self-approval attempt blocked by workflow engine
        RawOperationalEvent("ev-wf-1", primaryTenantId, "wf-401", AnomalyCategory.WORKFLOW, "Workflow 09D", "wfe-self-99", "2026-12-24T11:20:00+07:00", "+07:00", "emp-sup-1", "Rina Kartika", "dept-product-design", "wp-jakarta-hq", attributes = mapOf("self_approval_attempt" to "true")),
        // 5. Admin & Security audit event from UI-06 / Phase 09E
        RawOperationalEvent("ev-adm-1", primaryTenantId, "adm-501", AnomalyCategory.ADMIN_SECURITY, "Tenant & Security", "aud-sec-88", "2026-12-19T18:10:00+07:00", "+07:00", "emp-payroll-adm", "Maya Wijaya", "dept-finance", "wp-jakarta-hq", attributes = mapOf("action_type" to "BANK_ACCOUNT_CHANGED", "near_payroll_cutoff" to "true", "repeated_denied_count" to "4")),
        // 6. Data quality incomplete event (invalid timestamp) -> flagged as DATA_QUALITY instead of fraud
        RawOperationalEvent("ev-dq-1", primaryTenantId, "dq-601", AnomalyCategory.ATTENDANCE, "Attendance Sync", "att-corrupt-01", "INVALID-TIME", "+07:00", null, null, "dept-ops", "wp-bandung-hub"),
        // 7. Cross-tenant isolation fixture (MUST NEVER leak to primaryTenantId)
        RawOperationalEvent("ev-other-999", "tenant-other-999", "other-999", AnomalyCategory.PAYROLL, "Payroll", "run-other-999", "2026-12-22T10:00:00+07:00", "+07:00", "emp-other", "Karyawan Kompetitor", "dept-other", "wp-other", attributes = mapOf("post_approval_change" to "true")),
      )

    val ruleMap = ruleConfigs.associateBy { it.ruleId }
    val (normalized, dq) = AnomalyDetectionEngine.collectAndNormalize(primaryTenantId, initialEvents, seenEventKeys)
    val histHours = listOf(4.0, 5.5, 6.0, 4.5, 5.0, 6.5, 5.0)

    val detected =
      AnomalyDetectionEngine.evaluateAttendanceEvents(primaryTenantId, normalized, ruleMap) +
        AnomalyDetectionEngine.evaluateOvertimeEvents(primaryTenantId, normalized, histHours, ruleMap) +
        AnomalyDetectionEngine.evaluatePayrollEvents(primaryTenantId, normalized, ruleMap) +
        AnomalyDetectionEngine.evaluateWorkflowEvents(primaryTenantId, normalized, ruleMap) +
        AnomalyDetectionEngine.evaluateAdminSecurityEvents(primaryTenantId, normalized, ruleMap) +
        AnomalyDetectionEngine.evaluateDataQualityFindings(primaryTenantId, normalized)

    findings += detected
    // Seed an isolated cross-tenant finding directly to verify RLS/repository filter
    findings +=
      AnomalyFinding(
        id = "anm-cross-tenant-999",
        tenantId = "tenant-other-999",
        idempotencyKey = "cross-999",
        category = AnomalyCategory.PAYROLL,
        sensitivityScope = SensitivityScope.PAYROLL_TRACE,
        title = "Temuan Rahasia Tenant Lain (Terisolasi)",
        explanation = "Tidak boleh pernah muncul di tenant-preview-001.",
        limitations = "",
        ruleId = "RULE_PAY_TRACE_INTEGRITY",
        ruleVersion = "v1.0",
        detectionMethod = DetectionMethodType.RULE_BASED,
        detectionTimestampIso = "2026-12-22T10:00:00Z",
        severity = AnomalySeverity.CRITICAL,
        riskScore = 99,
        confidenceScore = 0.99,
        confidenceLevel = EvidenceConfidenceLevel.HIGH,
        riskFactorBreakdown = emptyList(),
        affectedProcess = "Cross-tenant",
        sourceEventIds = listOf("ev-other-999"),
        evidenceRefs = emptyList(),
      )

    runs +=
      AnomalyDetectionRun(
        runId = "run-anom-seed-001",
        tenantId = primaryTenantId,
        rulePackVersion = AnomalyDetectionEngine.ENGINE_RULE_PACK_VERSION,
        startedAtIso = "2026-12-27T08:30:00Z",
        durationMs = 14L,
        eventsScanned = dq.totalEventsInspected,
        duplicatesSkipped = dq.duplicateEventsSkipped,
        dataQualityFailures = dq.incompleteOrMalformedCount,
        findingsProduced = detected.size,
        deadLetterCount = 0,
        mlModelStatus = AnomalyDetectionEngine.ML_MODEL_STATUS,
        statusLabel = "Selesai (Batch Terotorisasi)",
      )
  }

  private fun canSeeFinding(context: AnomalyContext, finding: AnomalyFinding): Boolean {
    if (finding.tenantId != context.tenantId) return false
    return when (context.role) {
      NexRole.EMPLOYEE, NexRole.PLATFORM_SUPER_ADMIN -> false
      NexRole.SUPERVISOR ->
        // Supervisor sees operational attendance/overtime summary inside own department (if set) and NEVER Payroll or Admin security
        (context.departmentId == null || finding.departmentId == null || finding.departmentId == context.departmentId) &&
          (finding.category == AnomalyCategory.ATTENDANCE || finding.category == AnomalyCategory.OVERTIME || finding.category == AnomalyCategory.DATA_QUALITY) &&
          finding.sensitivityScope != SensitivityScope.PAYROLL_TRACE
      NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER ->
        (context.departmentId == null || finding.departmentId == null || finding.departmentId == context.departmentId) &&
          finding.sensitivityScope != SensitivityScope.PAYROLL_TRACE &&
          finding.sensitivityScope != SensitivityScope.ADMIN_SECURITY
      NexRole.HR_ADMIN, NexRole.HR_MANAGER ->
        finding.category in setOf(AnomalyCategory.ATTENDANCE, AnomalyCategory.OVERTIME, AnomalyCategory.WORKFLOW, AnomalyCategory.DATA_QUALITY)
      NexRole.PAYROLL_ADMIN, NexRole.FINANCE ->
        finding.category in setOf(AnomalyCategory.PAYROLL, AnomalyCategory.OVERTIME, AnomalyCategory.WORKFLOW, AnomalyCategory.DATA_QUALITY)
      NexRole.TENANT_ADMIN ->
        finding.category in setOf(AnomalyCategory.ADMIN_SECURITY, AnomalyCategory.WORKFLOW, AnomalyCategory.DATA_QUALITY)
      NexRole.TENANT_OWNER ->
        // Tenant Owner sees governance, admin security, payroll, workflow & aggregate quality; sensitive individual HR attendance cases remain with HR unless escalated
        finding.sensitivityScope != SensitivityScope.HR_INVESTIGATION || finding.status == InvestigationStatus.ESCALATED
    }
  }

  override suspend fun loadHub(context: AnomalyContext, filter: AnomalyFilterState): Result<AnomalyHubBundle> = mutex.withLock {
    if (!context.canAccessModule) {
      return Result.failure(SecurityException("Akses ditolak: ${context.role.displayName} tidak berwenang membuka dashboard anomali & investigasi."))
    }

    val scopedAll = findings.filter { canSeeFinding(context, it) }
    val isAggregateOnly = !context.canViewIndividualCases
    val redactedFindings =
      if (isAggregateOnly) {
        scopedAll.map { f -> f.copy(subjectRefMasked = "Ringkasan Unit (${f.departmentId ?: "Umum"})") }
      } else scopedAll

    val filtered =
      redactedFindings.filter { f ->
        (filter.category == null || f.category == filter.category) &&
          (filter.severity == null || f.severity == filter.severity) &&
          (filter.status == null || f.status == filter.status) &&
          (filter.departmentId == null || f.departmentId == filter.departmentId) &&
          (filter.branchId == null || f.branchId == filter.branchId) &&
          (filter.query.isBlank() || f.title.contains(filter.query, ignoreCase = true) || f.explanation.contains(filter.query, ignoreCase = true))
      }.sortedByDescending { it.riskScore }

    val resolvedCount = scopedAll.count { !it.status.isOpen }
    val fpCount = scopedAll.count { it.status == InvestigationStatus.FALSE_POSITIVE }
    val fpr = if (resolvedCount == 0) 0.0 else (fpCount.toDouble() / resolvedCount.toDouble()) * 100.0
    val reviewCompletion = if (scopedAll.isEmpty()) 100.0 else (resolvedCount.toDouble() / scopedAll.size.toDouble()) * 100.0

    val evalMetrics =
      AnomalyEvaluationMetrics(
        tenantId = context.tenantId,
        totalReviewedCount = resolvedCount,
        falsePositiveCount = fpCount,
        measuredFalsePositiveRatePercent = fpr,
        precisionStatusLabel = "BLOCKED — Dataset label valid (ground truth) belum tersedia",
        recallStatusLabel = "BLOCKED — Ground truth historis belum tersedia untuk klaim recall",
        reviewCompletionRatePercent = reviewCompletion,
        avgInvestigationHours = if (resolvedCount == 0) 0.0 else 4.2,
        ruleCoverageNote = "5 domain aktif (Absensi, Overtime, Payroll 09B, Workflow 09D, Admin/Keamanan) + Guard Kualitas Data.",
      )

    val summary =
      AnomalyDashboardSummary(
        totalFindings = scopedAll.size,
        openFindings = scopedAll.count { it.status.isOpen },
        highOrCriticalFindings = scopedAll.count { it.severity == AnomalySeverity.HIGH || it.severity == AnomalySeverity.CRITICAL },
        dataQualityIssuesCount = scopedAll.count { it.category == AnomalyCategory.DATA_QUALITY },
        byCategory = AnomalyCategory.entries.associateWith { c -> scopedAll.count { it.category == c } },
        byStatus = InvestigationStatus.entries.associateWith { s -> scopedAll.count { it.status == s } },
        latestRun = runs.firstOrNull { it.tenantId == context.tenantId } ?: AnomalyDetectionRun("run-empty", context.tenantId, AnomalyDetectionEngine.ENGINE_RULE_PACK_VERSION, "2026-12-27T08:00:00Z", 0L, 0, 0, 0, 0, 0, AnomalyDetectionEngine.ML_MODEL_STATUS, "Belum dijalankan"),
        evaluationMetrics = evalMetrics,
        aggregateDepartmentInsights = scopedAll.groupingBy { it.departmentId ?: "LINTAS_UNIT" }.eachCount(),
      )

    val visibleFindingIds = filtered.map { it.id }.toSet()
    return Result.success(
      AnomalyHubBundle(
        summary = summary,
        findings = filtered,
        notesByFinding = if (isAggregateOnly) emptyMap() else notes.filter { it.tenantId == context.tenantId && it.findingId in visibleFindingIds }.groupBy { it.findingId },
        historyByFinding = history.filter { it.tenantId == context.tenantId && it.findingId in visibleFindingIds }.groupBy { it.findingId },
        rules = if (context.hasPermission(AnomalyPermissions.RULES_VIEW)) ruleConfigs.filter { it.tenantId == context.tenantId } else emptyList(),
        runs = runs.filter { it.tenantId == context.tenantId },
        auditLogs = if (context.hasPermission(AnomalyPermissions.AUDIT_VIEW)) auditLogs.filter { it.tenantId == context.tenantId } else emptyList(),
        isAggregateOnlyView = isAggregateOnly,
      ),
    )
  }

  override suspend fun runIncrementalDetection(
    context: AnomalyContext,
    rawEvents: List<RawOperationalEvent>,
    idempotencyKey: String,
  ): Result<AnomalyDetectionRun> = mutex.withLock {
    if (!context.canRunBatch) {
      return Result.failure(SecurityException("Izin anomaly.batch.run diperlukan untuk menjalankan deteksi batch."))
    }
    val batchKey = "${context.tenantId}|$idempotencyKey"
    processedBatchKeys[batchKey]?.let { return Result.success(it) }

    val startMs = System.currentTimeMillis()
    val ruleMap = ruleConfigs.filter { it.tenantId == context.tenantId }.associateBy { it.ruleId }
    val (normalized, dq) = AnomalyDetectionEngine.collectAndNormalize(context.tenantId, rawEvents, seenEventKeys)
    val histHours = listOf(4.0, 5.5, 6.0, 4.5, 5.0, 6.5, 5.0)

    val newCandidates =
      AnomalyDetectionEngine.evaluateAttendanceEvents(context.tenantId, normalized, ruleMap) +
        AnomalyDetectionEngine.evaluateOvertimeEvents(context.tenantId, normalized, histHours, ruleMap) +
        AnomalyDetectionEngine.evaluatePayrollEvents(context.tenantId, normalized, ruleMap) +
        AnomalyDetectionEngine.evaluateWorkflowEvents(context.tenantId, normalized, ruleMap) +
        AnomalyDetectionEngine.evaluateAdminSecurityEvents(context.tenantId, normalized, ruleMap) +
        AnomalyDetectionEngine.evaluateDataQualityFindings(context.tenantId, normalized)

    val existingKeys = findings.filter { it.tenantId == context.tenantId }.map { it.idempotencyKey }.toSet()
    val trulyNew = newCandidates.filter { it.idempotencyKey !in existingKeys }
    findings.addAll(0, trulyNew)

    val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
    val run =
      AnomalyDetectionRun(
        runId = "run-anom-${++seq}",
        tenantId = context.tenantId,
        rulePackVersion = AnomalyDetectionEngine.ENGINE_RULE_PACK_VERSION,
        startedAtIso = "2026-12-27T09:50:00Z",
        durationMs = duration,
        eventsScanned = dq.totalEventsInspected,
        duplicatesSkipped = dq.duplicateEventsSkipped,
        dataQualityFailures = dq.incompleteOrMalformedCount,
        findingsProduced = trulyNew.size,
        deadLetterCount = 0,
        mlModelStatus = AnomalyDetectionEngine.ML_MODEL_STATUS,
        statusLabel = "Selesai (Idempoten)",
      )
    runs.add(0, run)
    processedBatchKeys[batchKey] = run
    auditLogs.add(0, AnomalyAuditEntry("aaud-${++seq}", context.tenantId, context.actorEmployeeId, context.actorName, context.role, "BATCH_RUN", run.runId, "Scanned=${dq.totalEventsInspected}, New=${trulyNew.size}, DupSkipped=${dq.duplicateEventsSkipped}", "2026-12-27T09:50:00Z"))
    return Result.success(run)
  }

  override suspend fun assignFinding(
    context: AnomalyContext,
    findingId: String,
    assigneeName: String,
    assigneeRole: NexRole,
    reason: String,
  ): Result<AnomalyFinding> = mutex.withLock {
    if (!context.canManageInvestigations) {
      return Result.failure(SecurityException("Izin anomaly.investigation.manage diperlukan untuk menugaskan investigasi."))
    }
    if (reason.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Alasan penugasan minimal 5 karakter."))
    }
    val idx = findings.indexOfFirst { it.id == findingId && it.tenantId == context.tenantId }
    if (idx < 0 || !canSeeFinding(context, findings[idx])) {
      return Result.failure(SecurityException("Temuan tidak ditemukan atau di luar cakupan Anda."))
    }
    val cur = findings[idx]
    val nextStatus = if (cur.status == InvestigationStatus.NEW) InvestigationStatus.ACKNOWLEDGED else cur.status
    val updated = cur.copy(assignedToName = assigneeName, assignedRole = assigneeRole, status = nextStatus)
    findings[idx] = updated
    history.add(0, InvestigationStatusChange("hist-${++seq}", cur.id, context.tenantId, cur.status, nextStatus, context.actorEmployeeId, context.actorName, context.role, "Ditugaskan ke $assigneeName: $reason", "2026-12-27T09:52:00Z"))
    auditLogs.add(0, AnomalyAuditEntry("aaud-${++seq}", context.tenantId, context.actorEmployeeId, context.actorName, context.role, "FINDING_ASSIGNED", cur.id, "Assignee=$assigneeName (${assigneeRole.name})", "2026-12-27T09:52:00Z"))
    return Result.success(updated)
  }

  override suspend fun transitionFindingStatus(
    context: AnomalyContext,
    findingId: String,
    targetStatus: InvestigationStatus,
    reason: String,
  ): Result<AnomalyFinding> = mutex.withLock {
    val allowed =
      when (targetStatus) {
        InvestigationStatus.ESCALATED -> context.hasPermission(AnomalyPermissions.INVESTIGATION_ESCALATE) || context.canManageInvestigations
        InvestigationStatus.FALSE_POSITIVE -> context.hasPermission(AnomalyPermissions.FALSE_POSITIVE_MARK)
        else -> context.canManageInvestigations
      }
    if (!allowed) {
      return Result.failure(SecurityException("Peran ${context.role.displayName} tidak berwenang mengubah status ke '${targetStatus.label}'."))
    }
    if (reason.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Alasan perubahan status wajib diisi (minimal 5 karakter)."))
    }
    val idx = findings.indexOfFirst { it.id == findingId && it.tenantId == context.tenantId }
    if (idx < 0 || !canSeeFinding(context, findings[idx])) {
      return Result.failure(SecurityException("Temuan tidak ditemukan atau di luar cakupan Anda."))
    }
    val cur = findings[idx]
    val updated = cur.copy(status = targetStatus, resolutionReason = reason.trim())
    findings[idx] = updated
    history.add(0, InvestigationStatusChange("hist-${++seq}", cur.id, context.tenantId, cur.status, targetStatus, context.actorEmployeeId, context.actorName, context.role, reason.trim(), "2026-12-27T09:55:00Z"))
    auditLogs.add(0, AnomalyAuditEntry("aaud-${++seq}", context.tenantId, context.actorEmployeeId, context.actorName, context.role, "STATUS_${targetStatus.name}", cur.id, reason.trim(), "2026-12-27T09:55:00Z"))
    return Result.success(updated)
  }

  override suspend fun addInvestigationNote(
    context: AnomalyContext,
    findingId: String,
    noteBody: String,
  ): Result<InvestigationNote> = mutex.withLock {
    if (!context.canManageInvestigations) {
      return Result.failure(SecurityException("Izin anomaly.investigation.manage diperlukan untuk mencatat hasil pemeriksaan."))
    }
    if (noteBody.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Catatan investigasi minimal 5 karakter."))
    }
    val f = findings.firstOrNull { it.id == findingId && it.tenantId == context.tenantId }
    if (f == null || !canSeeFinding(context, f)) {
      return Result.failure(SecurityException("Temuan tidak ditemukan atau di luar cakupan Anda."))
    }
    val note = InvestigationNote("note-${++seq}", findingId, context.tenantId, context.actorEmployeeId, context.actorName, context.role, noteBody.trim(), "2026-12-27T09:56:00Z")
    notes.add(0, note)
    auditLogs.add(0, AnomalyAuditEntry("aaud-${++seq}", context.tenantId, context.actorEmployeeId, context.actorName, context.role, "NOTE_ADDED", findingId, "Catatan investigasi ditambahkan (${noteBody.trim().length} karakter)", "2026-12-27T09:56:00Z"))
    return Result.success(note)
  }

  override suspend fun updateRuleConfig(
    context: AnomalyContext,
    ruleId: String,
    newThreshold: Double,
    isEnabled: Boolean,
    auditReason: String,
  ): Result<AnomalyRuleConfig> = mutex.withLock {
    if (!context.canTuneRules) {
      return Result.failure(SecurityException("Izin anomaly.rules.tune diperlukan untuk menyetel aturan deteksi."))
    }
    if (auditReason.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Alasan perubahan ambang batas aturan wajib diisi (min 5 karakter)."))
    }
    if (newThreshold.isNaN() || newThreshold < 0.0) {
      return Result.failure(IllegalArgumentException("Ambang batas harus bernilai numerik non-negatif."))
    }
    val idx = ruleConfigs.indexOfFirst { it.ruleId == ruleId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(IllegalArgumentException("Aturan '$ruleId' tidak ditemukan."))
    val cur = ruleConfigs[idx]
    val nextVer = "v1.${(cur.version.substringAfter('.').toIntOrNull() ?: 0) + 1}"
    val updated = cur.copy(version = nextVer, thresholdValue = newThreshold, isEnabled = isEnabled, lastUpdatedBy = context.actorName, lastUpdatedAtIso = "2026-12-27T09:58:00Z")
    ruleConfigs[idx] = updated
    auditLogs.add(0, AnomalyAuditEntry("aaud-${++seq}", context.tenantId, context.actorEmployeeId, context.actorName, context.role, "RULE_UPDATED", ruleId, "Ver=${nextVer}, Threshold=$newThreshold, Enabled=$isEnabled, Alasan=${auditReason.trim()}", "2026-12-27T09:58:00Z"))
    return Result.success(updated)
  }
}
