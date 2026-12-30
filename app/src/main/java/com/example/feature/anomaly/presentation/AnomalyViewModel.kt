package com.example.feature.anomaly.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.NexRole
import com.example.feature.anomaly.core.data.PreviewAnomalyRepository
import com.example.feature.anomaly.core.domain.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AnomalyUiState(
  val isLoading: Boolean = false,
  val bundle: AnomalyHubBundle? = null,
  val filter: AnomalyFilterState = AnomalyFilterState(),
  val selectedFindingId: String? = null,
  val accessDeniedMessage: String? = null,
  val feedbackMessage: String? = null,
) {
  val selectedFinding: AnomalyFinding?
    get() = bundle?.findings?.firstOrNull { it.id == selectedFindingId }
}

class AnomalyViewModel(
  private val repository: AnomalyRepository = PreviewAnomalyRepository(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(AnomalyUiState())
  val uiState: StateFlow<AnomalyUiState> = _uiState.asStateFlow()
  private var activeContext: AnomalyContext? = null

  fun load(context: AnomalyContext) {
    activeContext = context
    refresh()
  }

  fun refresh() {
    val ctx = activeContext ?: return
    val flt = _uiState.value.filter
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, accessDeniedMessage = null) }
      repository.loadHub(ctx, flt).fold(
        onSuccess = { b -> _uiState.update { it.copy(isLoading = false, bundle = b, accessDeniedMessage = null) } },
        onFailure = { e -> _uiState.update { it.copy(isLoading = false, bundle = null, accessDeniedMessage = e.message) } },
      )
    }
  }

  fun selectFinding(id: String?) {
    _uiState.update { it.copy(selectedFindingId = id) }
  }

  fun updateCategoryFilter(cat: AnomalyCategory?) {
    _uiState.update { it.copy(filter = it.filter.copy(category = cat)) }
    refresh()
  }

  fun updateSeverityFilter(sev: AnomalySeverity?) {
    _uiState.update { it.copy(filter = it.filter.copy(severity = sev)) }
    refresh()
  }

  fun updateStatusFilter(status: InvestigationStatus?) {
    _uiState.update { it.copy(filter = it.filter.copy(status = status)) }
    refresh()
  }

  fun updateQuery(q: String) {
    _uiState.update { it.copy(filter = it.filter.copy(query = q)) }
    refresh()
  }

  fun assignFinding(findingId: String, assigneeName: String, assigneeRole: NexRole, reason: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.assignFinding(ctx, findingId, assigneeName, assigneeRole, reason).fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Temuan ditugaskan ke $assigneeName.") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun transitionStatus(findingId: String, target: InvestigationStatus, reason: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.transitionFindingStatus(ctx, findingId, target, reason).fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Status temuan diperbarui ke ${target.label}.") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun addNote(findingId: String, noteBody: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.addInvestigationNote(ctx, findingId, noteBody).fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Catatan investigasi dicatat ke audit log.") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun toggleRule(rule: AnomalyRuleConfig, auditReason: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.updateRuleConfig(ctx, rule.ruleId, rule.thresholdValue, !rule.isEnabled, auditReason).fold(
        onSuccess = { updated ->
          _uiState.update { it.copy(feedbackMessage = "Aturan ${updated.ruleId} (${updated.version}) diperbarui.") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun runBatchCheck() {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.runIncrementalDetection(ctx, emptyList(), "manual-refresh-${System.currentTimeMillis()}").fold(
        onSuccess = { run ->
          _uiState.update { it.copy(feedbackMessage = "Deteksi incremental selesai dalam ${run.durationMs} ms.") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun clearFeedback() {
    _uiState.update { it.copy(feedbackMessage = null) }
  }
}
