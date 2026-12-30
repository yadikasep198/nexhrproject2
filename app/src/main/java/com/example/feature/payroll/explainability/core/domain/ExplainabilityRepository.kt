package com.example.feature.payroll.explainability.core.domain

/**
 * AI-assisted explanation interface.
 * Strict rule: AI may explain verified calculation traces ONLY — NEVER calculate,
 * mutate, approve, or initiate payments.
 */
interface PayrollAiExplanationService {
  suspend fun explainTraceBundle(
    context: ExplainabilityContext,
    bundle: PayrollTraceBundle,
    userQuestion: String,
  ): AiPayrollExplanationResult
}

/** Honest unavailable service when no live AI explanation backend is configured. */
class UnavailablePayrollAiExplanationService : PayrollAiExplanationService {
  override suspend fun explainTraceBundle(
    context: ExplainabilityContext,
    bundle: PayrollTraceBundle,
    userQuestion: String,
  ): AiPayrollExplanationResult {
    if (!context.hasPermission(ExplainabilityPermissions.AI_EXPLAIN_REQUEST)) {
      return AiPayrollExplanationResult.Blocked("Akses ditolak: izin payroll.ai_explain.request diperlukan.")
    }
    return AiPayrollExplanationResult.Blocked(
      "BLOCKED: Layanan AI explanation backend belum dikonfigurasi. Gunakan jejak kalkulasi deterministik di bawah ini sebagai sumber kebenaran resmi."
    )
  }
}

interface PayrollExplainabilityRepository {
  suspend fun getEmployeesInScope(context: ExplainabilityContext): Result<List<Pair<String, String>>>

  suspend fun getCurrentTraceBundle(
    context: ExplainabilityContext,
    employeeId: String,
    periodId: String = "per-2026-12",
  ): Result<PayrollTraceBundle>

  suspend fun getPreviousTraceBundle(
    context: ExplainabilityContext,
    employeeId: String,
  ): Result<PayrollTraceBundle?>

  suspend fun getVarianceReport(
    context: ExplainabilityContext,
    employeeId: String,
  ): Result<PayrollVarianceReport>

  suspend fun getEmployeeFaqs(
    context: ExplainabilityContext,
    employeeId: String,
  ): Result<List<EmployeePayslipFaq>>

  suspend fun runIsolatedSimulation(
    context: ExplainabilityContext,
    scenario: PayrollSimulationScenarioInput,
  ): Result<PayrollSimulationResult>

  suspend fun getSimulations(context: ExplainabilityContext): Result<List<PayrollSimulationResult>>

  suspend fun submitTraceCorrectionRequest(
    context: ExplainabilityContext,
    traceId: String,
    reason: String,
  ): Result<String>

  suspend fun getAuditHistory(context: ExplainabilityContext): Result<List<ExplainabilityAuditRecord>>

  suspend fun submitIdempotentSnapshot(
    context: ExplainabilityContext,
    employeeId: String,
    periodId: String,
    idempotencyKey: String,
  ): Result<PayrollTraceBundle>

  suspend fun requestExportTrace(
    context: ExplainabilityContext,
    format: String,
  ): Result<String>
}
