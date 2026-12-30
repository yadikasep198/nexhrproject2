package com.example.feature.workforce.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.workforce.core.data.PreviewWorkforceRepository
import com.example.feature.workforce.core.domain.ForecastHorizon
import com.example.feature.workforce.core.domain.ForecastMethod
import com.example.feature.workforce.core.domain.ReportingGranularity
import com.example.feature.workforce.core.domain.WorkforceBundle
import com.example.feature.workforce.core.domain.WorkforceContext
import com.example.feature.workforce.core.domain.WorkforceRepository
import com.example.feature.workforce.core.domain.WorkforceScenarioInput
import java.math.BigDecimal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WorkforceUiState(
  val isLoading: Boolean = false,
  val granularity: ReportingGranularity = ReportingGranularity.MONTHLY,
  val horizon: ForecastHorizon = ForecastHorizon.SIX_MONTHS,
  val method: ForecastMethod = ForecastMethod.WEIGHTED_MOVING_AVERAGE,
  val bundle: WorkforceBundle? = null,
  val accessDeniedMessage: String? = null,
  val feedbackMessage: String? = null,
)

class WorkforceViewModel(
  private val repository: WorkforceRepository = PreviewWorkforceRepository(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(WorkforceUiState())
  val uiState: StateFlow<WorkforceUiState> = _uiState.asStateFlow()

  private var activeContext: WorkforceContext? = null

  fun load(context: WorkforceContext) {
    activeContext = context
    refresh()
  }

  fun setGranularity(granularity: ReportingGranularity) {
    _uiState.update { it.copy(granularity = granularity) }
    refresh()
  }

  fun setHorizon(horizon: ForecastHorizon) {
    _uiState.update { it.copy(horizon = horizon) }
    refresh()
  }

  fun setMethod(method: ForecastMethod) {
    _uiState.update { it.copy(method = method) }
    refresh()
  }

  fun refresh() {
    val ctx = activeContext ?: return
    val st = _uiState.value
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, accessDeniedMessage = null) }
      repository.loadWorkforceIntelligence(ctx, st.granularity, st.horizon, st.method).fold(
        onSuccess = { b -> _uiState.update { it.copy(isLoading = false, bundle = b, accessDeniedMessage = null) } },
        onFailure = { e -> _uiState.update { it.copy(isLoading = false, bundle = null, accessDeniedMessage = e.message) } },
      )
    }
  }

  fun createScenario(
    name: String,
    additionalHiresText: String,
    overtimeCutText: String,
    salaryPctText: String,
  ) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      val input =
        WorkforceScenarioInput(
          scenarioName = name.ifBlank { "Skenario Ekspansi" },
          planningPeriod = "Q1–Q2 2027",
          additionalHires = additionalHiresText.trim().toIntOrNull() ?: 0,
          overtimeReductionPercent = overtimeCutText.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO,
          salaryAssumptionChangePercent = salaryPctText.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO,
        )
      repository.saveScenario(ctx, input).fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Skenario '${input.scenarioName}' tersimpan terpisah (non-produksi).") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun requestExport(format: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.requestExportAnalytics(ctx, format).fold(
        onSuccess = { msg -> _uiState.update { it.copy(feedbackMessage = msg) } },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun clearFeedback() {
    _uiState.update { it.copy(feedbackMessage = null) }
  }
}
