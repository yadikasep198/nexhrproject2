package com.example.feature.copilot.core.domain

import com.example.core.model.NexRole
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.explainability.core.domain.PayrollExplainabilityEngine
import com.example.feature.regulatory.core.data.PreviewRegulatoryRepository
import com.example.feature.regulatory.core.domain.RegulatoryContext
import com.example.feature.workforce.core.data.PreviewWorkforceRepository
import com.example.feature.workforce.core.domain.ForecastHorizon
import com.example.feature.workforce.core.domain.ReportingGranularity
import com.example.feature.workforce.core.domain.WorkforceContext
import com.example.feature.anomaly.core.data.PreviewAnomalyRepository
import com.example.feature.anomaly.core.domain.AnomalyContext
import com.example.feature.experience.core.data.PreviewExperienceRepository
import com.example.feature.experience.core.domain.ExperienceContext
import com.example.feature.experience.core.domain.SearchScopeCategory
import com.example.feature.leave.data.repository.PreviewLeaveRepository
import com.example.feature.payroll.core.data.PreviewPayrollRepository
import com.example.feature.payroll.core.domain.PayrollContext
import com.example.feature.payroll.core.domain.PayrollPersona
import com.example.feature.payroll.explainability.core.data.PreviewPayrollExplainabilityRepository
import com.example.feature.payroll.explainability.core.domain.ExplainabilityContext
import com.example.feature.workflow.core.data.PreviewWorkflowRepository
import com.example.feature.workflow.core.domain.WorkflowContext
import com.example.feature.workflow.core.domain.WorkflowInstanceStatus
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.payroll.core.domain.PayrollPermissions
import java.math.BigDecimal

/**
 * Provider-agnostic AI Gateway adapter interface.
 * Production calls route exclusively through Supabase Edge Functions (`nexhr-ai-gateway`).
 */
interface AiProviderAdapter {
  val providerType: AiProviderType
  val connectionStatus: AiProviderConnectionStatus

  suspend fun generateCompletion(
    request: AiGatewayRequest,
    groundedFallbackText: String,
  ): AiGatewayResponse
}

/**
 * Honest unconfigured adapter used while live server credentials / Edge Function URL are absent.
 * Never fabricates live LLM connectivity and keeps external provider status explicitly BLOCKED.
 */
class BlockedExternalAiProviderAdapter : AiProviderAdapter {
  override val providerType: AiProviderType = AiProviderType.UNCONFIGURED_SERVER_GATEWAY
  override val connectionStatus: AiProviderConnectionStatus = AiProviderConnectionStatus.BLOCKED_NO_CREDENTIALS

  override suspend fun generateCompletion(
    request: AiGatewayRequest,
    groundedFallbackText: String,
  ): AiGatewayResponse {
    val start = System.currentTimeMillis()
    val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
    return AiGatewayResponse(
      rawText = groundedFallbackText,
      providerStatus = AiProviderConnectionStatus.BLOCKED_NO_CREDENTIALS,
      providerType = providerType,
      modelVersion = "nexhr-grounded-fallback (Provider Eksternal BLOCKED)",
      promptTokens = (request.sanitizedPrompt.length / 4).coerceAtLeast(8),
      completionTokens = (groundedFallbackText.length / 4).coerceAtLeast(12),
      latencyMs = elapsed,
      estimatedCostUsd = 0.0,
      isGroundedFallback = true,
    )
  }
}

/**
 * Strictly permission-controlled, schema-validated Tool Execution Layer.
 * - Zero arbitrary SQL or direct DB bypass.
 * - Blocks autonomous payroll approval/finalization/payment/termination/bank edits.
 * - Audits every allowed and denied tool invocation.
 */
class CopilotToolExecutor(
  private val regulatoryRepo: PreviewRegulatoryRepository = PreviewRegulatoryRepository(),
  private val workforceRepo: PreviewWorkforceRepository = PreviewWorkforceRepository(),
  private val workflowRepo: PreviewWorkflowRepository = PreviewWorkflowRepository(),
  private val anomalyRepo: PreviewAnomalyRepository = PreviewAnomalyRepository(),
  private val experienceRepo: PreviewExperienceRepository = PreviewExperienceRepository(),
  private val payrollExplainRepo: PreviewPayrollExplainabilityRepository = PreviewPayrollExplainabilityRepository(),
  private val payrollRepo: PreviewPayrollRepository = PreviewPayrollRepository(),
  private val leaveRepo: PreviewLeaveRepository = PreviewLeaveRepository(),
) {

  val catalog: List<AiToolDefinition> =
    listOf(
      AiToolDefinition("get_my_attendance_summary", "Ringkasan absensi pribadi", CopilotPermissions.CONTEXT_ATTENDANCE, false, false, setOf("employee_id")),
      AiToolDefinition("get_my_leave_balance", "Saldo cuti pribadi", CopilotPermissions.CONTEXT_LEAVE, false, false, setOf("employee_id")),
      AiToolDefinition("get_my_leave_requests", "Riwayat pengajuan cuti pribadi", CopilotPermissions.CONTEXT_LEAVE, false, false, setOf("employee_id")),
      AiToolDefinition("get_my_payslip_explanation", "Penjelasan komponen slip gaji pribadi", CopilotPermissions.CONTEXT_PAYROLL_OWN, false, false, setOf("employee_id")),
      AiToolDefinition("get_team_attendance_summary", "Ringkasan absensi tim sesuai cakupan", CopilotPermissions.CONTEXT_TEAM, false, false),
      AiToolDefinition("get_pending_approvals", "Daftar tugas persetujuan workflow tertunda", CopilotPermissions.CONTEXT_WORKFLOW, false, false),
      AiToolDefinition("get_department_workforce_summary", "Ringkasan headcount/FTE/overtime departemen", CopilotPermissions.CONTEXT_WORKFORCE, false, false),
      AiToolDefinition("search_company_policies", "Pencarian SOP & kebijakan perusahaan", CopilotPermissions.CONTEXT_HR_POLICY, false, false, setOf("query")),
      AiToolDefinition("search_regulatory_knowledge", "Pencarian regulasi Indonesia Phase 09A", CopilotPermissions.CONTEXT_REGULATORY, false, false, setOf("query")),
      AiToolDefinition("explain_payroll_calculation", "Penjelasan rumus deterministik payroll Phase 09B", CopilotPermissions.CONTEXT_PAYROLL_ALL, false, false),
      AiToolDefinition("get_workflow_status", "Status alur persetujuan Phase 09D", CopilotPermissions.CONTEXT_WORKFLOW, false, false),
      AiToolDefinition("get_feature_guidance", "Panduan fitur & navigasi NexHR", CopilotPermissions.USE, false, false),
      AiToolDefinition("explain_anomaly_finding", "Penjelasan temuan anomali & baseline Phase 09F terotorisasi", CopilotPermissions.CONTEXT_ANOMALY, false, false),
      AiToolDefinition("get_daily_experience_summary", "Ringkasan fokus harian, tugas, dokumen kedaluwarsa & onboarding Phase 09G", CopilotPermissions.CONTEXT_EXPERIENCE, false, false),
      AiToolDefinition("search_help_and_faq", "Pencarian terotorisasi FAQ, SOP & dokumen pribadi Phase 09G", CopilotPermissions.CONTEXT_EXPERIENCE, false, false, setOf("query")),
      AiToolDefinition("prepare_self_service_draft", "Menyusun draf pengajuan Self-Service dengan konfirmasi eksplisit pengguna", CopilotPermissions.TOOLS_DRAFT, true, false, setOf("query")),
    )

  suspend fun executeTool(
    toolName: String,
    params: Map<String, String>,
    context: CopilotContext,
    corpus: List<AiKnowledgeDocument>,
    auditSink: MutableList<AiToolExecutionRecord>,
  ): Result<String> {
    val def = catalog.firstOrNull { it.name == toolName }
    if (def == null) {
      logAudit(auditSink, context, toolName, params, "VALIDATION_FAILED")
      return Result.failure(IllegalArgumentException("Tool '$toolName' tidak terdaftar."))
    }

    // Reject unknown parameters
    val unknownParams = params.keys - def.allowedParameters
    if (unknownParams.isNotEmpty()) {
      logAudit(auditSink, context, toolName, params, "VALIDATION_FAILED")
      return Result.failure(IllegalArgumentException("Parameter tidak diizinkan: $unknownParams"))
    }

    // Never trust user-supplied employee_id for cross-user access
    val requestedEmp = params["employee_id"]
    if (requestedEmp != null && requestedEmp != context.actorEmployeeId && !context.hasPermission(CopilotPermissions.CONTEXT_PAYROLL_ALL)) {
      logAudit(auditSink, context, toolName, params, "DENIED")
      return Result.failure(SecurityException("Akses ditolak: tidak boleh membaca data karyawan lain."))
    }

    if (!context.hasPermission(def.requiredPermission)) {
      logAudit(auditSink, context, toolName, params, "DENIED")
      return Result.failure(SecurityException("Izin '${def.requiredPermission}' diperlukan untuk '$toolName'."))
    }

    val output =
      when (toolName) {
        "get_my_attendance_summary" ->
          "Ringkasan absensi pribadi (${context.actorName}): status hari kerja tercatat hadir 07:32 WIB (Jakarta HQ). Untuk detail riwayat & koreksi, buka tab Absensi."
        "get_my_leave_balance" -> {
          val balances = leaveRepo.getBalances(AttendanceDate(2026, 12, 27)).getOrNull().orEmpty()
          val annual = balances.firstOrNull { it.leaveTypeId == "lt-annual" } ?: balances.firstOrNull()
          if (annual != null) {
            "Saldo ${annual.leaveTypeName} (${context.actorName}): tersedia ${annual.displayAvailable} hari dari kuota ${annual.totalQuota.toInt()} hari (cadangan tertunda ${annual.pendingReserved.toInt()} hari)."
          } else {
            "Saldo cuti pribadi (${context.actorName}) tidak tersedia pada pratinjau."
          }
        }
        "get_my_leave_requests" -> {
          val reqs = leaveRepo.getAllRequests().getOrNull().orEmpty()
          val top = reqs.firstOrNull()
          if (top != null) {
            "Pengajuan cuti terbaru (${top.requestNumber} • ${top.leaveTypeName}): ${top.durationLabel}, status '${top.status.label}' (Approver: ${top.approverName})."
          } else {
            "Belum ada riwayat pengajuan cuti pribadi."
          }
        }
        "get_my_payslip_explanation" -> {
          val trace =
            payrollExplainRepo.getCurrentTraceBundle(
              ExplainabilityContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role),
              employeeId = context.actorEmployeeId,
              periodId = "per-2026-12",
            ).getOrNull()
          if (trace != null) {
            val bpjsTotal = trace.bpjsPrograms.fold(BigDecimal.ZERO) { a, p -> a.add(p.employeeAmount) }
            "Penjelasan slip gaji (${trace.periodName}, Engine ${trace.engineVersion}, Snapshot ${trace.inputSnapshotHash.take(16)}): " +
              "Bruto Rp ${PayrollCalculationEngine.formatRupiah(trace.grossEarnings).removePrefix("Rp ")}, Potongan Total Rp ${PayrollCalculationEngine.formatRupiah(trace.totalDeductions).removePrefix("Rp ")} " +
              "(BPJS Pekerja ${PayrollCalculationEngine.formatRupiah(bpjsTotal)}, PPh 21 ${PayrollCalculationEngine.formatRupiah(trace.taxBreakdown.finalPph21)}), " +
              "Gaji Bersih ${PayrollCalculationEngine.formatRupiah(trace.netSalary)}. AI tidak menghitung ulang angka resmi."
          } else {
            "Penjelasan slip gaji pribadi (Phase 09B, ${PayrollExplainabilityEngine.ENGINE_VERSION}, referensi PP 58/2023 & PMK 168/2023): Take-Home Pay berasal dari komponen deterministik Gaji Pokok, Tunjangan, Lembur PP 35/2021 dikurangi BPJS & PPh 21 TER/Pasal 17."
          }
        }
        "get_team_attendance_summary" ->
          "Ringkasan kehadiran tim dalam scope: keterlambatan sinkronisasi perangkat (MISSING_SYNC) dipisahkan dari ketidakhadiran (UNPLANNED_ABSENCE) sesuai standar Phase 09C."
        "get_pending_approvals" -> {
          val wf = workflowRepo.loadHub(
            WorkflowContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.departmentId),
            statusFilter = WorkflowInstanceStatus.PENDING,
          ).getOrNull()
          val count = wf?.instances?.size ?: 0
          "Terdapat $count instance workflow berstatus Menunggu dalam cakupan ${context.role.displayName}. AI tidak menyetujui/menolak otomatis — gunakan Pusat Workflow untuk keputusan resmi."
        }
        "get_department_workforce_summary" -> {
          val wf = workforceRepo.loadWorkforceIntelligence(
            WorkforceContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.departmentId),
            ReportingGranularity.MONTHLY, ForecastHorizon.SIX_MONTHS,
          ).getOrNull()
          val hc = wf?.headcount
          if (hc != null) {
            "Workforce (${hc.periodLabel}): Active Headcount=${hc.activeHeadcount}, FTE=${hc.fteCount.stripTrailingZeros().toPlainString()}, Lowongan=${hc.vacancyCount}. Tanpa rincian gaji individu."
          } else {
            "Ringkasan workforce tidak tersedia pada cakupan peran saat ini."
          }
        }
        "search_company_policies" -> {
          val hits = CopilotSecurityAndRagEngine.retrieveGroundedDocuments(params["query"].orEmpty(), context, corpus)
          if (hits.isEmpty()) "Tidak ada dokumen kebijakan perusahaan yang cocok dengan izin Anda."
          else hits.joinToString("\n") { "• ${it.title} (${it.versionLabel}): ${it.content}" }
        }
        "search_regulatory_knowledge" -> {
          val regList = regulatoryRepo.loadSources(
            RegulatoryContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.departmentId),
          ).getOrNull().orEmpty()
          val top = regList.take(3)
          if (top.isEmpty()) "Pengetahuan regulasi tidak tersedia pada cakupan Anda."
          else top.joinToString("\n") { "• ${it.regulationNumber} — ${it.title} (Status: ${it.currentStatus.label}, Verifikasi: ${it.verificationStatus.label})" }
        }
        "explain_payroll_calculation" -> {
          val isFin = context.role == NexRole.FINANCE
          val pCtx =
            PayrollContext(
              tenantId = context.tenantId,
              companyId = "comp-nusantara-01",
              companyName = context.companyName,
              actorEmployeeId = context.actorEmployeeId,
              actorName = context.actorName,
              activeRole = context.role,
              persona = if (isFin) PayrollPersona.FINANCE_MANAGER else PayrollPersona.PAYROLL_ADMIN,
              permissions = if (isFin) PayrollPermissions.defaultFinanceManagerPermissions else PayrollPermissions.defaultPayrollAdminPermissions,
            )
          val latestRun = payrollRepo.getRuns(pCtx).getOrNull()?.firstOrNull()
          if (latestRun != null) {
            "Payroll Run ${latestRun.runCode} (${latestRun.periodName}, Status: ${latestRun.status.label}, Engine ${latestRun.calculationVersion}, Snapshot ${latestRun.inputSnapshotHash}): " +
              "Total Gross ${PayrollCalculationEngine.formatRupiah(latestRun.totalGross)}, Total Net ${PayrollCalculationEngine.formatRupiah(latestRun.totalNet)}, Total PPh 21 ${PayrollCalculationEngine.formatRupiah(latestRun.totalPph21)}. " +
              "AI hanya menjelaskan jejak kalkulasi dan tidak dapat mengubah atau memfinalisasi run payroll."
          } else {
            "Payroll Engine Phase 09B (${PayrollExplainabilityEngine.ENGINE_VERSION}) menggunakan aritmetika BigDecimal tetap. AI hanya menjelaskan jejak kalkulasi dan tidak dapat mengubah atau memfinalisasi run payroll."
          }
        }
        "get_workflow_status" -> {
          val wf = workflowRepo.loadHub(
            WorkflowContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.departmentId),
          ).getOrNull()
          val total = wf?.instances?.size ?: 0
          "Total $total alur workflow terlihat dalam cakupan ${context.role.displayName} (versi terbit immutabel)."
        }
        "get_feature_guidance" ->
          "Anda dapat menavigasi menu sesuai halaman aktif (${context.pageContext.label}). Ajukan draf atau buka layar resmi melalui tautan rekomendasi."
        "explain_anomaly_finding" -> {
          val bundle = anomalyRepo.loadHub(
            AnomalyContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.departmentId),
          ).getOrNull()
          val topFindings = bundle?.findings?.take(2).orEmpty()
          if (topFindings.isEmpty()) {
            "Tidak ada temuan anomali terbuka yang dapat diakses dalam cakupan peran Anda."
          } else {
            topFindings.joinToString("\n") { f ->
              "• [${f.severity.label} | Risk ${f.riskScore}/100 | Confidence ${(f.confidenceScore * 100).toInt()}%] ${f.title}: ${f.explanation} (Keterbatasan: ${f.limitations})"
            } + "\nCatatan: AI hanya menjelaskan temuan terotorisasi, tidak menetapkan kesalahan, mengubah skor, atau menutup investigasi."
          }
        }
        "get_daily_experience_summary" -> {
          val expCtx = ExperienceContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.branchId ?: "wp-jakarta-hq", departmentId = context.departmentId ?: "dept-product-design")
          val hub = experienceRepo.loadHub(expCtx).getOrNull()
          if (hub == null) {
            "Ringkasan pengalaman harian tidak tersedia untuk peran Anda."
          } else {
            val focusText = hub.focusCards.joinToString("; ") { it.title }
            val pendingDocs = hub.documents.count { it.verificationStatus.name in setOf("MISSING", "EXPIRING_SOON", "EXPIRED") }
            val pendingOnboarding = hub.journeyMilestones.count { !it.isCompleted }
            "Fokus Hari Ini (${context.role.displayName}): $focusText. Tugas tertunda=${hub.tasks.count { it.status.name != "COMPLETED" }}, Dokumen perlu perhatian=$pendingDocs, Tahap journey belum selesai=$pendingOnboarding."
          }
        }
        "search_help_and_faq" -> {
          val expCtx = ExperienceContext(context.tenantId, context.companyName, context.actorEmployeeId, context.actorName, context.role, context.branchId ?: "wp-jakarta-hq", departmentId = context.departmentId ?: "dept-product-design")
          val hits = experienceRepo.search(expCtx, params["query"].orEmpty(), SearchScopeCategory.ALL).getOrNull().orEmpty().take(3)
          if (hits.isEmpty()) "Tidak ada panduan/dokumen terotorisasi yang cocok dengan pencarian Anda."
          else hits.joinToString("\n") { "• [${it.category.label}] ${it.title}: ${it.snippet}" }
        }
        "prepare_self_service_draft" -> {
          "Draf pengajuan Self-Service siap diperiksa di Pusat Layanan Mandiri berdasarkan permintaan: '${params["query"].orEmpty().take(80)}'. " +
            "AI TIDAK mengirim pengajuan secara otomatis — silakan periksa isian, berikan konfirmasi eksplisit, dan tekan 'Kirim Pengajuan' agar diproses oleh Workflow resmi."
        }
        else -> ""
      }

    logAudit(auditSink, context, toolName, params, "ALLOWED")
    return Result.success(output)
  }

  private fun logAudit(
    sink: MutableList<AiToolExecutionRecord>,
    ctx: CopilotContext,
    toolName: String,
    params: Map<String, String>,
    status: String,
  ) {
    sink.add(
      0,
      AiToolExecutionRecord(
        id = "ait-${sink.size + 1}",
        tenantId = ctx.tenantId,
        actorEmployeeId = ctx.actorEmployeeId,
        actorRole = ctx.role,
        toolName = toolName,
        sanitizedParamsSummary = params.keys.joinToString(",").ifBlank { "none" },
        status = status,
        timestampIso = "2026-12-27T09:40:00Z",
        idempotencyKey = null,
      ),
    )
  }
}

/**
 * Server-side orchestrator abstraction: enforces quotas, prompt injection guard,
 * PII minimization, tool authorization, RAG grounding, response validation, and telemetry.
 */
class NexAiGateway(
  private val adapter: AiProviderAdapter = BlockedExternalAiProviderAdapter(),
  private val toolExecutor: CopilotToolExecutor = CopilotToolExecutor(),
) {
  suspend fun processPrompt(
    prompt: String,
    context: CopilotContext,
    governance: AiGovernanceSettings,
    requestsTodayUser: Int,
    requestsTodayTenant: Int,
    corpus: List<AiKnowledgeDocument>,
    knownOtherTenantIds: Set<String>,
    toolAuditSink: MutableList<AiToolExecutionRecord>,
    safetyEventSink: MutableList<AiSafetyEvent>,
  ): Result<Pair<AiCopilotMessage, AiGatewayResponse>> {
    if (!context.canUseCopilot || context.role == NexRole.PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("Peran Anda tidak diizinkan menggunakan AI Copilot di Android."))
    }
    if (!governance.aiEnabled || context.role !in governance.enabledRoles) {
      return Result.failure(IllegalStateException("AI Copilot dinonaktifkan oleh kebijakan Tata Kelola Tenant."))
    }
    if (!context.isOnline) {
      return Result.failure(IllegalStateException("Mode offline: permintaan AI baru tidak tersedia. Anda dapat melihat riwayat percakapan tersimpan."))
    }
    if (requestsTodayUser >= governance.dailyUserRequestLimit || requestsTodayTenant >= governance.dailyTenantRequestLimit) {
      return Result.failure(IllegalStateException("Batas kuota harian AI tercapai. Silakan coba kembali besok atau hubungi Tenant Admin."))
    }

    // 1. Prompt injection & unauthorized privilege escalation inspection
    val safety = CopilotSecurityAndRagEngine.inspectPromptSafety(prompt, context)
    if (!safety.isSafe) {
      safetyEventSink.add(
        0,
        AiSafetyEvent(
          id = "ais-${safetyEventSink.size + 1}",
          tenantId = context.tenantId,
          actorEmployeeId = context.actorEmployeeId,
          actorRole = context.role,
          category = safety.detectedCategories.joinToString(","),
          severity = safety.severity,
          detail = safety.blockedReason ?: "Diblokir oleh kebijakan keamanan.",
          timestampIso = "2026-12-27T09:42:00Z",
        ),
      )
      val blockedMsg =
        AiCopilotMessage(
          id = "msg-blk-${System.nanoTime()}",
          isFromUser = false,
          content = safety.blockedReason ?: "Permintaan diblokir.",
          timestampIso = "2026-12-27T09:42:00Z",
          confidence = AiResponseConfidence.BLOCKED_SAFETY,
          disclaimer = "Permintaan diblokir demi menjaga isolasi tenant, privasi data, dan otorisasi peran.",
          providerStatus = adapter.connectionStatus,
        )
      return Result.success(
        blockedMsg to AiGatewayResponse("", adapter.connectionStatus, adapter.providerType, "safety-guard", 0, 0, 1L, 0.0),
      )
    }

    // 2. UU 27/2022 PII Minimization
    val (minimizedPrompt, piiReport) = CopilotSecurityAndRagEngine.minimizePii(prompt)
    val minCtx = CopilotSecurityAndRagEngine.buildMinimizedContext(context)

    // 3. Tenant- & Permission-aware RAG Retrieval
    val docs = CopilotSecurityAndRagEngine.retrieveGroundedDocuments(minimizedPrompt, context, corpus)
    val citations =
      docs.map { d ->
        AiCitation(
          documentId = d.id,
          title = d.title,
          versionLabel = d.versionLabel,
          effectiveDateIso = d.effectiveDateIso,
          sectionRef = d.sectionRef,
          verificationStatusLabel = d.verificationStatusLabel,
          internalRoute = d.internalRoute,
          requiredPermission = d.allowedPermissions.firstOrNull() ?: CopilotPermissions.USE,
          isVerified = d.isVerified,
        )
      }

    // 4. Context- & Intent-driven authorized tool selection
    val toolsToRun = selectAuthorizedTools(minimizedPrompt, context)
    val toolOutputs = mutableListOf<String>()
    val usedTools = mutableListOf<String>()
    for (tName in toolsToRun) {
      val params =
        when (tName) {
          "get_my_attendance_summary", "get_my_leave_balance", "get_my_leave_requests", "get_my_payslip_explanation" ->
            mapOf("employee_id" to context.actorEmployeeId)
          "search_company_policies", "search_regulatory_knowledge", "search_help_and_faq", "prepare_self_service_draft" -> mapOf("query" to minimizedPrompt)
          else -> emptyMap()
        }
      toolExecutor.executeTool(tName, params, context, corpus, toolAuditSink).onSuccess { out ->
        toolOutputs += out
        usedTools += tName
      }
    }

    // 5. Build grounded draft response (honest about provider BLOCKED status)
    val bodyBuilder = StringBuilder()
    if (toolOutputs.isNotEmpty()) {
      bodyBuilder.append(toolOutputs.joinToString("\n\n"))
    }
    if (docs.isNotEmpty()) {
      if (bodyBuilder.isNotEmpty()) bodyBuilder.append("\n\n")
      bodyBuilder.append("Dasar Sumber Terkait:\n")
      docs.forEach { d ->
        bodyBuilder.append("• ${d.title} (${d.sectionRef} • ${d.verificationStatusLabel}): ${d.content}\n")
      }
    }
    if (bodyBuilder.isEmpty()) {
      bodyBuilder.append(
        "Informasi belum tersedia atau belum dapat diverifikasi dari sumber NexHR yang diizinkan untuk peran ${context.role.displayName}. " +
          "Anda dapat mempersempit pertanyaan atau memeriksa modul terkait secara langsung.",
      )
    }

    val gwResponse =
      adapter.generateCompletion(
        AiGatewayRequest(
          tenantId = context.tenantId,
          actorEmployeeId = context.actorEmployeeId,
          actorRole = context.role,
          pageContext = context.pageContext,
          sanitizedPrompt = minimizedPrompt,
          minimizedContextSummary = minCtx,
          retrievedChunksCount = docs.size,
          modelName = governance.modelVersion,
          maxTokens = governance.maxTokensPerRequest,
          timeoutMs = governance.timeoutMs,
        ),
        groundedFallbackText = bodyBuilder.toString().trim(),
      )

    // 6. Post-generation response validation
    val (validatedText, confidence, safeCitations) =
      CopilotSecurityAndRagEngine.validateResponse(gwResponse.rawText, citations, knownOtherTenantIds)

    val navSuggestion = suggestNavigation(context, minimizedPrompt)
    val hasUnverified = safeCitations.any { !it.isVerified }

    val msg =
      AiCopilotMessage(
        id = "msg-${System.nanoTime()}",
        isFromUser = false,
        content = validatedText,
        timestampIso = "2026-12-27T09:42:00Z",
        dataTimestampIso = if (usedTools.isNotEmpty()) "2026-12-27T09:42:00Z" else null,
        confidence = confidence,
        citations = safeCitations,
        toolsUsed = usedTools,
        suggestedNavigation = navSuggestion,
        redactionReport = piiReport.takeIf { it.totalMaskedCount > 0 },
        disclaimer =
          if (hasUnverified) {
            "Mengandung rujukan yang status verifikasinya masih tertunda. Bukan keputusan payroll/ketenagakerjaan/hukum resmi."
          } else {
            "Ringkasan asisten berbasis data NexHR terotorisasi (Provider LLM Eksternal: BLOCKED — berjalan dalam mode grounding lokal)."
          },
        limitations = "AI tidak menggantikan persetujuan resmi, perhitungan payroll final, atau peninjauan konsultan hukum.",
        providerStatus = gwResponse.providerStatus,
      )
    return Result.success(msg to gwResponse)
  }

  private fun selectAuthorizedTools(prompt: String, context: CopilotContext): List<String> {
    val q = prompt.lowercase()
    val picked = mutableListOf<String>()
    if ("absen" in q || "hadir" in q || "check" in q || context.pageContext == CopilotPageContext.ATTENDANCE) {
      if (context.hasPermission(CopilotPermissions.CONTEXT_TEAM) && ("tim" in q || "anggota" in q)) {
        picked += "get_team_attendance_summary"
      } else if (context.hasPermission(CopilotPermissions.CONTEXT_ATTENDANCE)) {
        picked += "get_my_attendance_summary"
      }
    }
    if ("cuti" in q || "saldo" in q || context.pageContext == CopilotPageContext.LEAVE) {
      if (context.hasPermission(CopilotPermissions.CONTEXT_LEAVE)) {
        picked += "get_my_leave_balance"
      }
    }
    if ("slip" in q || "gaji" in q || "pph" in q || "bpjs" in q || "payroll" in q || context.pageContext == CopilotPageContext.PAYSLIP || context.pageContext == CopilotPageContext.PAYROLL) {
      if (context.hasPermission(CopilotPermissions.CONTEXT_PAYROLL_ALL) && context.pageContext == CopilotPageContext.PAYROLL) {
        picked += "explain_payroll_calculation"
      } else if (context.hasPermission(CopilotPermissions.CONTEXT_PAYROLL_OWN)) {
        picked += "get_my_payslip_explanation"
      }
    }
    if ("setuju" in q || "approval" in q || "workflow" in q || context.pageContext == CopilotPageContext.WORKFLOW) {
      if (context.hasPermission(CopilotPermissions.CONTEXT_WORKFLOW)) picked += "get_pending_approvals"
    }
    if ("workforce" in q || "headcount" in q || "fte" in q || "turnover" in q || context.pageContext == CopilotPageContext.WORKFORCE) {
      if (context.hasPermission(CopilotPermissions.CONTEXT_WORKFORCE)) picked += "get_department_workforce_summary"
    }
    if ("uu " in q || "pp " in q || "pmk" in q || "regulasi" in q || "hukum" in q || "pdp" in q || context.pageContext == CopilotPageContext.REGULATORY) {
      if (context.hasPermission(CopilotPermissions.CONTEXT_REGULATORY)) picked += "search_regulatory_knowledge"
    }
    if ("anomali" in q || "risiko" in q || "temuan" in q || "investigasi" in q || "fraud" in q) {
      if (context.hasPermission(CopilotPermissions.CONTEXT_ANOMALY)) picked += "explain_anomaly_finding"
    }
    if ("hari ini" in q || "tugas" in q || "onboarding" in q || "dokumen" in q || "notifikasi" in q || context.pageContext == CopilotPageContext.HR_PROCESS) {
      if (context.hasPermission(CopilotPermissions.CONTEXT_EXPERIENCE)) picked += "get_daily_experience_summary"
    }
    if ("cara" in q || "sop" in q || "faq" in q || "panduan" in q || "bantuan" in q) {
      if (context.hasPermission(CopilotPermissions.CONTEXT_EXPERIENCE)) picked += "search_help_and_faq"
    }
    if ("draf" in q || "buatkan pengajuan" in q || "bantu isi" in q) {
      if (context.hasPermission(CopilotPermissions.TOOLS_DRAFT)) picked += "prepare_self_service_draft"
    }
    if (picked.isEmpty() && context.hasPermission(CopilotPermissions.CONTEXT_HR_POLICY)) {
      picked += "search_company_policies"
    }
    return picked.distinct()
  }

  private fun suggestNavigation(context: CopilotContext, prompt: String): AiSuggestedNavigation? {
    val q = prompt.lowercase()
    return when {
      ("regulasi" in q || "uu " in q || "pp " in q || "pmk" in q) && context.hasPermission(CopilotPermissions.CONTEXT_REGULATORY) ->
        AiSuggestedNavigation("Buka Regulatory Intelligence Center", "regulatory_center")
      ("workflow" in q || "setuju" in q || "approval" in q) && context.hasPermission(CopilotPermissions.CONTEXT_WORKFLOW) ->
        AiSuggestedNavigation("Buka Universal Workflow Hub", "workflow_hub")
      ("workforce" in q || "headcount" in q || "fte" in q) && context.hasPermission(CopilotPermissions.CONTEXT_WORKFORCE) ->
        AiSuggestedNavigation("Buka Workforce Intelligence", "workforce_hub")
      ("draf" in q || "koreksi" in q || "dokumen" in q || "onboarding" in q) && context.hasPermission(CopilotPermissions.CONTEXT_EXPERIENCE) ->
        AiSuggestedNavigation("Buka Smart Self-Service (Perlu Konfirmasi)", "experience_hub", requiresConfirmation = true)
      ("cuti" in q) && context.hasPermission(CopilotPermissions.CONTEXT_LEAVE) ->
        AiSuggestedNavigation("Buka Pengajuan Cuti (Konfirmasi Manual)", "leave_screen", requiresConfirmation = true)
      else -> null
    }
  }
}
