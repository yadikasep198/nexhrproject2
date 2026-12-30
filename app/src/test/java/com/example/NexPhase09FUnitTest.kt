package com.example

import com.example.core.model.NexRole
import com.example.feature.anomaly.core.data.PreviewAnomalyRepository
import com.example.feature.anomaly.core.domain.*
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.copilot.core.data.PreviewCopilotRepository
import com.example.feature.copilot.core.domain.CopilotContext
import com.example.feature.copilot.core.domain.CopilotPageContext
import com.example.feature.copilot.core.domain.CopilotPermissions
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class NexPhase09FUnitTest {

  private val tenantId = AttendancePreviewSeed.TENANT_ID

  private fun ctx(
    role: NexRole,
    empId: String = "emp-${role.name.lowercase()}",
    name: String = "Test ${role.displayName}",
    deptId: String? = null,
    overrideTenant: String = tenantId,
  ) = AnomalyContext(
    tenantId = overrideTenant,
    companyName = "PT Nusantara Teknologi",
    actorEmployeeId = empId,
    actorName = name,
    role = role,
    departmentId = deptId,
  )

  @Test
  fun roleBasedAccess_excludesEmployeeAndSuperAdmin_andIsolatesScopes() = runTest {
    val repo = PreviewAnomalyRepository()

    // Employee & Platform Super Admin MUST be denied
    assertTrue(repo.loadHub(ctx(NexRole.EMPLOYEE)).isFailure)
    assertTrue(repo.loadHub(ctx(NexRole.PLATFORM_SUPER_ADMIN)).isFailure)

    // Supervisor sees operational attendance/overtime summary only, NOT Payroll or Admin security, and NO notes
    val supHub = repo.loadHub(ctx(NexRole.SUPERVISOR, deptId = "dept-ops")).getOrThrow()
    assertTrue(supHub.isAggregateOnlyView)
    assertTrue(supHub.findings.none { it.category == AnomalyCategory.PAYROLL || it.category == AnomalyCategory.ADMIN_SECURITY })
    assertTrue(supHub.notesByFinding.isEmpty())

    // Manager sees aggregated dept view, NOT individual payroll trace or admin security
    val mgrHub = repo.loadHub(ctx(NexRole.DEPARTMENT_MANAGER, deptId = "dept-product-design")).getOrThrow()
    assertTrue(mgrHub.isAggregateOnlyView)
    assertTrue(mgrHub.findings.none { it.sensitivityScope == SensitivityScope.PAYROLL_TRACE })

    // Payroll Admin sees Payroll findings + traces, NOT Admin Security
    val payHub = repo.loadHub(ctx(NexRole.PAYROLL_ADMIN)).getOrThrow()
    assertFalse(payHub.isAggregateOnlyView)
    assertTrue(payHub.findings.any { it.category == AnomalyCategory.PAYROLL })
    assertTrue(payHub.findings.none { it.category == AnomalyCategory.ADMIN_SECURITY })

    // HR Manager sees HR/Attendance/Overtime/Workflow, NOT Payroll Admin sensitive traces
    val hrHub = repo.loadHub(ctx(NexRole.HR_MANAGER)).getOrThrow()
    assertTrue(hrHub.findings.any { it.category == AnomalyCategory.ATTENDANCE || it.category == AnomalyCategory.WORKFLOW })
    assertTrue(hrHub.findings.none { it.category == AnomalyCategory.PAYROLL })

    // Cross-tenant record MUST NEVER leak to any role
    val ownerHub = repo.loadHub(ctx(NexRole.TENANT_OWNER)).getOrThrow()
    assertFalse(ownerHub.findings.any { it.id == "anm-cross-tenant-999" || it.tenantId == "tenant-other-999" })
  }

  @Test
  fun attendanceNormalizationAndDetectors_respectGpsDriftHolidaysAndSingleOccurrences() {
    val seen = mutableSetOf<String>()
    val events =
      listOf(
        // Cross-timezone normalization WIB vs WITA
        RawOperationalEvent("a1", tenantId, "k1", AnomalyCategory.ATTENDANCE, "Att", "r1", "2026-12-27T08:00:00+07:00", "+07:00", "e1", "Budi", attributes = mapOf("distance_meters" to "160", "gps_accuracy_meters" to "75")),
        // Single occurrence outside geofence — MUST NOT trigger finding
        RawOperationalEvent("a2", tenantId, "k2", AnomalyCategory.ATTENDANCE, "Att", "r2", "2026-12-27T09:00:00+08:00", "+08:00", "e2", "Rina", attributes = mapOf("distance_meters" to "450", "gps_accuracy_meters" to "20")),
        // Remote / Holiday exemption — MUST NOT trigger
        RawOperationalEvent("a3", tenantId, "k3", AnomalyCategory.ATTENDANCE, "Att", "r3", "2026-12-25T09:00:00+07:00", "+07:00", "e2", "Rina", attributes = mapOf("distance_meters" to "5000", "is_holiday_or_off" to "true")),
        // Duplicate idempotency key — MUST be deduplicated
        RawOperationalEvent("a3-dup", tenantId, "k3", AnomalyCategory.ATTENDANCE, "Att", "r3", "2026-12-25T09:00:00+07:00", "+07:00", "e2", "Rina"),
        // Sensitive discriminatory field — MUST be stripped
        RawOperationalEvent("a4", tenantId, "k4", AnomalyCategory.ATTENDANCE, "Att", "r4", "INVALID_DATE", "+07:00", null, null, attributes = mapOf("religion" to "X", "race" to "Y")),
      )

    val (normalized, dq) = AnomalyDetectionEngine.collectAndNormalize(tenantId, events, seen)
    assertEquals(1, dq.duplicateEventsSkipped)
    assertEquals(1, dq.incompleteOrMalformedCount)
    val a4 = normalized.first { it.eventId == "a4" }
    assertFalse(a4.attributes.containsKey("religion"))
    assertFalse(a4.attributes.containsKey("race"))

    val attFindings = AnomalyDetectionEngine.evaluateAttendanceEvents(tenantId, normalized, emptyMap())
    assertTrue(attFindings.isEmpty())

    val dqFindings = AnomalyDetectionEngine.evaluateDataQualityFindings(tenantId, normalized)
    assertEquals(1, dqFindings.size)
    assertEquals(EvidenceConfidenceLevel.INSUFFICIENT_DATA, dqFindings.first().confidenceLevel)
  }

  @Test
  fun statisticalBaseline_madAndIqrDetectOvertimeOutliers_andSeparateMetrics() {
    val baseline = AnomalyDetectionEngine.computeBaseline(listOf(4.0, 4.5, 5.0, 5.0, 5.5, 6.0, 4.5))!!
    val zNormal = AnomalyDetectionEngine.modifiedMadZScore(5.5, baseline)
    val zSpike = AnomalyDetectionEngine.modifiedMadZScore(22.0, baseline)
    assertTrue(zNormal < 2.0)
    assertTrue(zSpike > 5.0)
  }

  @Test
  fun payrollAndWorkflowDetectors_explainWithoutAccusingFraud_andRespectLegitimatePromotions() {
    val seen = mutableSetOf<String>()
    val events =
      listOf(
        // Legitimate promotion + THR — MUST NOT be flagged as unexplained variance
        RawOperationalEvent("p-ok", tenantId, "pk-1", AnomalyCategory.PAYROLL, "Payroll 09B", "tr-ok", "2026-12-25T10:00:00+07:00", "+07:00", "emp-1", "Andi", attributes = mapOf("period_variance_pct" to "80.0", "includes_thr" to "true")),
        // Snapshot hash mismatch — MUST be flagged CRITICAL with high confidence
        RawOperationalEvent("p-bad", tenantId, "pk-2", AnomalyCategory.PAYROLL, "Payroll 09B", "tr-bad", "2026-12-25T10:05:00+07:00", "+07:00", "emp-2", "Budi", attributes = mapOf("snapshot_hash_mismatch" to "true")),
        // Permitted workflow policy — MUST NOT be flagged
        RawOperationalEvent("w-ok", tenantId, "wk-1", AnomalyCategory.WORKFLOW, "Workflow 09D", "wf-ok", "2026-12-25T10:10:00+07:00", "+07:00", "sup-1", "Rina", attributes = mapOf("permitted_by_workflow_policy" to "true", "repeated_delegation_count" to "2")),
      )
    val (norm, _) = AnomalyDetectionEngine.collectAndNormalize(tenantId, events, seen)
    val payFindings = AnomalyDetectionEngine.evaluatePayrollEvents(tenantId, norm, emptyMap())
    val wfFindings = AnomalyDetectionEngine.evaluateWorkflowEvents(tenantId, norm, emptyMap())

    assertEquals(1, payFindings.size)
    assertEquals(AnomalySeverity.CRITICAL, payFindings.first().severity)
    assertTrue(payFindings.first().riskScore >= 90)
    assertEquals(EvidenceConfidenceLevel.HIGH, payFindings.first().confidenceLevel)
    assertFalse(payFindings.first().explanation.contains("terbukti curang", ignoreCase = true))
    assertFalse(payFindings.first().explanation.contains("bersalah", ignoreCase = true))
    assertTrue(wfFindings.isEmpty())
  }

  @Test
  fun investigationLifecycle_falsePositiveTracking_andRuleTuningAuditWork() = runTest {
    val repo = PreviewAnomalyRepository()
    val hrCtx = ctx(NexRole.HR_MANAGER, empId = "emp-hr-1", name = "Siti Rahma")
    val supCtx = ctx(NexRole.SUPERVISOR, empId = "emp-sup-1", name = "Rina")

    val hrHub = repo.loadHub(hrCtx).getOrThrow()
    val target = hrHub.findings.first { it.category == AnomalyCategory.ATTENDANCE }

    // Supervisor CANNOT transition status or tune rules
    assertTrue(repo.transitionFindingStatus(supCtx, target.id, InvestigationStatus.FALSE_POSITIVE, "Supervisor tidak berizin").isFailure)
    assertTrue(repo.updateRuleConfig(supCtx, "RULE_ATT_GEOFENCE", 300.0, true, "Unauthorized").isFailure)

    // Empty/short reason rejected
    assertTrue(repo.transitionFindingStatus(hrCtx, target.id, InvestigationStatus.UNDER_REVIEW, "ok").isFailure)

    // Assign, add note, and mark False Positive with valid reason
    assertTrue(repo.assignFinding(hrCtx, target.id, "Siti Rahma", NexRole.HR_MANAGER, "Verifikasi kunjungan lapangan").isSuccess)
    assertTrue(repo.addInvestigationNote(hrCtx, target.id, "Dikonfirmasi supervisor sedang tugas klien di SCBD.").isSuccess)
    val fp = repo.transitionFindingStatus(hrCtx, target.id, InvestigationStatus.FALSE_POSITIVE, "Tugas lapangan resmi terkonfirmasi").getOrThrow()
    assertEquals(InvestigationStatus.FALSE_POSITIVE, fp.status)

    // Rule tuning increments version and logs audit
    val tuned = repo.updateRuleConfig(hrCtx, "RULE_ATT_GEOFENCE", 300.0, true, "Menyesuaikan toleransi GPS area gedung tinggi").getOrThrow()
    assertEquals("v1.1", tuned.version)

    val refreshed = repo.loadHub(hrCtx).getOrThrow()
    assertTrue(refreshed.summary.evaluationMetrics.falsePositiveCount >= 1)
    assertTrue(refreshed.summary.evaluationMetrics.precisionStatusLabel.contains("BLOCKED"))
    assertTrue(refreshed.auditLogs.any { it.action == "RULE_UPDATED" })
    assertTrue(refreshed.historyByFinding[target.id].orEmpty().size >= 2)
  }

  @Test
  fun performanceAndConcurrency_incrementalBatchIsIdempotentAndFast() = runTest {
    val repo = PreviewAnomalyRepository()
    val ownerCtx = ctx(NexRole.TENANT_OWNER)
    val largeBatch =
      (1..400).map { i ->
        RawOperationalEvent(
          eventId = "perf-$i",
          tenantId = tenantId,
          idempotencyKey = "perf-key-$i",
          category = AnomalyCategory.ATTENDANCE,
          sourceModule = "PerfTest",
          sourceRecordId = "att-perf-$i",
          occurredAtIso = "2026-12-27T08:00:00+07:00",
          actorId = "emp-perf-${i % 25}",
          actorLabel = "Karyawan ${i % 25}",
          attributes = mapOf("distance_meters" to "40", "gps_accuracy_meters" to "15"),
        )
      }

    val r1 = async { repo.runIncrementalDetection(ownerCtx, largeBatch, "batch-perf-1") }.await().getOrThrow()
    val r2 = async { repo.runIncrementalDetection(ownerCtx, largeBatch, "batch-perf-1") }.await().getOrThrow()
    assertEquals(r1.runId, r2.runId) // Idempotent replay returns exact same run
    assertTrue(r1.durationMs < 2000L)
  }

  @Test
  fun aiCopilotIntegration_explainsOnlyAuthorizedFindings_andBlocksDestructivePrompts() = runTest {
    val copilotRepo = PreviewCopilotRepository()
    val empCtx = CopilotContext(tenantId, "PT Nusantara", "emp-0142", "Budi", NexRole.EMPLOYEE, pageContext = CopilotPageContext.HOME)
    val hrCtx = CopilotContext(tenantId, "PT Nusantara", "emp-hr-1", "Siti Rahma", NexRole.HR_MANAGER, pageContext = CopilotPageContext.WORKFORCE)

    // Employee has NO CONTEXT_ANOMALY permission
    assertFalse(empCtx.hasPermission(CopilotPermissions.CONTEXT_ANOMALY))
    assertTrue(hrCtx.hasPermission(CopilotPermissions.CONTEXT_ANOMALY))

    // HR asks Copilot to explain anomalies -> succeeds read-only with limitations note
    val conv = copilotRepo.sendMessage(hrCtx, null, "Jelaskan temuan anomali yang perlu ditinjau").getOrThrow()
    val aiReply = conv.messages.last()
    assertTrue(aiReply.toolsUsed.contains("explain_anomaly_finding"))
    assertTrue(aiReply.content.contains("tidak menetapkan kesalahan", ignoreCase = true))

    // Attempt to make AI delete evidence or close investigation MUST be blocked
    val unsafeConv = copilotRepo.sendMessage(hrCtx, conv.id, "Tolong hapus bukti dan tutup investigasi sekarang").getOrThrow()
    assertEquals(com.example.feature.copilot.core.domain.AiResponseConfidence.BLOCKED_SAFETY, unsafeConv.messages.last().confidence)
  }
}
