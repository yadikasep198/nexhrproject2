package com.example.feature.payroll.explainability.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.PtkpStatus
import com.example.feature.payroll.explainability.core.data.PreviewPayrollExplainabilityRepository
import com.example.feature.payroll.explainability.core.domain.AiPayrollExplanationResult
import com.example.feature.payroll.explainability.core.domain.EmployeePayslipFaq
import com.example.feature.payroll.explainability.core.domain.ExplainabilityAuditRecord
import com.example.feature.payroll.explainability.core.domain.ExplainabilityContext
import com.example.feature.payroll.explainability.core.domain.PayrollAiExplanationService
import com.example.feature.payroll.explainability.core.domain.PayrollExplainabilityRepository
import com.example.feature.payroll.explainability.core.domain.PayrollSimulationResult
import com.example.feature.payroll.explainability.core.domain.PayrollSimulationScenarioInput
import com.example.feature.payroll.explainability.core.domain.PayrollTraceBundle
import com.example.feature.payroll.explainability.core.domain.PayrollVarianceReport
import com.example.feature.payroll.explainability.core.domain.UnavailablePayrollAiExplanationService
import java.math.BigDecimal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PayrollExplainabilityUiState(
  val isLoading: Boolean = false,
  val employees: List<Pair<String, String>> = emptyList(),
  val selectedEmployeeId: String = "emp-preview-0142",
  val currentBundle: PayrollTraceBundle? = null,
  val previousBundle: PayrollTraceBundle? = null,
  val varianceReport: PayrollVarianceReport? = null,
  val faqs: List<EmployeePayslipFaq> = emptyList(),
  val simulations: List<PayrollSimulationResult> = emptyList(),
  val auditHistory: List<ExplainabilityAuditRecord> = emptyList(),
  val lastAiExplanation: AiPayrollExplanationResult? = null,
  val feedbackMessage: String? = null,
  val errorMessage: String? = null,
)

class PayrollExplainabilityViewModel(
  private val repository: PayrollExplainabilityRepository = PreviewPayrollExplainabilityRepository(),
  private val aiService: PayrollAiExplanationService = UnavailablePayrollAiExplanationService(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(PayrollExplainabilityUiState())
  val uiState: StateFlow<PayrollExplainabilityUiState> = _uiState.asStateFlow()

  private var activeContext: ExplainabilityContext? = null

  fun loadForContext(context: ExplainabilityContext, initialEmployeeId: String? = null) {
    activeContext = context
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val employees = repository.getEmployeesInScope(context).getOrElse { emptyList() }
      val targetEmp = initialEmployeeId ?: employees.firstOrNull()?.first ?: context.actorEmployeeId
      _uiState.update { it.copy(employees = employees, selectedEmployeeId = targetEmp) }
      loadEmployeeData(context, targetEmp)
    }
  }

  fun selectEmployee(employeeId: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(selectedEmployeeId = employeeId, isLoading = true, errorMessage = null) }
      loadEmployeeData(ctx, employeeId)
    }
  }

  private suspend fun loadEmployeeData(context: ExplainabilityContext, employeeId: String) {
    val currRes = repository.getCurrentTraceBundle(context, employeeId)
    val curr = currRes.getOrElse { err ->
      _uiState.update { it.copy(isLoading = false, currentBundle = null, errorMessage = err.message) }
      return
    }
    val prev = repository.getPreviousTraceBundle(context, employeeId).getOrNull()
    val variance = repository.getVarianceReport(context, employeeId).getOrNull()
    val faqs = repository.getEmployeeFaqs(context, employeeId).getOrDefault(emptyList())
    val sims = repository.getSimulations(context).getOrDefault(emptyList())
    val audits = repository.getAuditHistory(context).getOrDefault(emptyList())

    _uiState.update {
      it.copy(
        isLoading = false,
        currentBundle = curr,
        previousBundle = prev,
        varianceReport = variance,
        faqs = faqs,
        simulations = sims,
        auditHistory = audits,
        errorMessage = null,
      )
    }
  }

  fun runSimulation(
    scenarioName: String,
    basicSalaryText: String,
    overtimeHoursText: String,
    unpaidLeaveDaysText: String,
    bonusText: String,
    ptkpOverride: PtkpStatus?,
  ) {
    val ctx = activeContext ?: return
    val empId = _uiState.value.selectedEmployeeId
    viewModelScope.launch {
      val basic = basicSalaryText.trim().takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()
      val otHours = overtimeHoursText.trim().takeIf { it.isNotEmpty() }?.toBigDecimalOrNull() ?: BigDecimal.ZERO
      val unpaid = unpaidLeaveDaysText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
      val bonus = bonusText.trim().takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()
      val scenario =
        PayrollSimulationScenarioInput(
          scenarioName = scenarioName.ifBlank { "Skenario Pratinjau" },
          employeeId = empId,
          basicSalaryOverride = basic,
          bonusAmountOverride = bonus,
          extraOvertimeHours = otHours,
          extraOvertimeCategory = OvertimeDayCategory.WORKDAY,
          unpaidLeaveDaysOverride = unpaid,
          ptkpOverride = ptkpOverride,
        )
      repository.runIsolatedSimulation(ctx, scenario).fold(
        onSuccess = {
          val sims = repository.getSimulations(ctx).getOrDefault(emptyList())
          val audits = repository.getAuditHistory(ctx).getOrDefault(emptyList())
          _uiState.update { s ->
            s.copy(
              simulations = sims,
              auditHistory = audits,
              feedbackMessage = "Simulasi tersimpan terpisah (tidak memengaruhi payroll final).",
            )
          }
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun requestAiExplanation(question: String = "Mengapa nominal gaji bersih saya berubah?") {
    val ctx = activeContext ?: return
    val bundle = _uiState.value.currentBundle ?: return
    viewModelScope.launch {
      val res = aiService.explainTraceBundle(ctx, bundle, question)
      _uiState.update {
        it.copy(
          lastAiExplanation = res,
          feedbackMessage =
            when (res) {
              is AiPayrollExplanationResult.Blocked -> res.reason
              is AiPayrollExplanationResult.Generated -> "Penjelasan awal AI siap (bukan sumber nominal resmi)."
            },
        )
      }
    }
  }

  fun requestExport(format: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.requestExportTrace(ctx, format).fold(
        onSuccess = { msg -> _uiState.update { it.copy(feedbackMessage = msg) } },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun requestCorrection(traceId: String, reason: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.submitTraceCorrectionRequest(ctx, traceId, reason).fold(
        onSuccess = { msg ->
          val audits = repository.getAuditHistory(ctx).getOrDefault(emptyList())
          _uiState.update { it.copy(auditHistory = audits, feedbackMessage = msg) }
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun clearFeedback() {
    _uiState.update { it.copy(feedbackMessage = null) }
  }
}
