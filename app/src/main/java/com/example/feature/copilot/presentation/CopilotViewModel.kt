package com.example.feature.copilot.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.copilot.core.data.PreviewCopilotRepository
import com.example.feature.copilot.core.domain.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CopilotUiState(
  val isLoading: Boolean = false,
  val isGenerating: Boolean = false,
  val bundle: CopilotHubBundle? = null,
  val selectedConversationId: String? = null,
  val lastPrompt: String? = null,
  val accessDeniedMessage: String? = null,
  val errorMessage: String? = null,
  val feedbackMessage: String? = null,
) {
  val activeConversation: AiCopilotConversation?
    get() =
      bundle?.conversations?.firstOrNull { it.id == selectedConversationId }
        ?: bundle?.activeConversation
}

class CopilotViewModel(
  private val repository: CopilotRepository = PreviewCopilotRepository(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(CopilotUiState())
  val uiState: StateFlow<CopilotUiState> = _uiState.asStateFlow()

  private var activeContext: CopilotContext? = null
  private var activeGenerationJob: Job? = null

  fun load(context: CopilotContext) {
    activeContext = context
    refresh()
  }

  fun refresh() {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, accessDeniedMessage = null) }
      repository.loadHub(ctx).fold(
        onSuccess = { b ->
          _uiState.update { st ->
            st.copy(
              isLoading = false,
              bundle = b,
              selectedConversationId = st.selectedConversationId ?: b.activeConversation?.id,
              accessDeniedMessage = null,
            )
          }
        },
        onFailure = { e -> _uiState.update { it.copy(isLoading = false, bundle = null, accessDeniedMessage = e.message) } },
      )
    }
  }

  fun selectConversation(id: String) {
    _uiState.update { it.copy(selectedConversationId = id, errorMessage = null) }
  }

  fun startNewConversation() {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.createConversation(ctx).fold(
        onSuccess = { conv ->
          _uiState.update { it.copy(selectedConversationId = conv.id, errorMessage = null) }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun sendPrompt(prompt: String) {
    val ctx = activeContext ?: return
    if (prompt.isBlank()) return
    activeGenerationJob?.cancel()
    activeGenerationJob =
      viewModelScope.launch {
        _uiState.update { it.copy(isGenerating = true, lastPrompt = prompt, errorMessage = null) }
        repository.sendMessage(ctx, _uiState.value.selectedConversationId, prompt).fold(
          onSuccess = { conv ->
            _uiState.update { it.copy(isGenerating = false, selectedConversationId = conv.id) }
            refresh()
          },
          onFailure = { e ->
            _uiState.update { it.copy(isGenerating = false, errorMessage = e.message) }
          },
        )
      }
  }

  fun stopGeneration() {
    activeGenerationJob?.cancel()
    _uiState.update { it.copy(isGenerating = false, feedbackMessage = "Generasi dihentikan.") }
  }

  fun retryLastPrompt() {
    _uiState.value.lastPrompt?.let { sendPrompt(it) }
  }

  fun submitFeedback(messageId: String, feedback: AiFeedbackType) {
    val ctx = activeContext ?: return
    val convId = _uiState.value.activeConversation?.id ?: return
    viewModelScope.launch {
      repository.submitFeedback(ctx, convId, messageId, feedback).onSuccess {
        _uiState.update { it.copy(feedbackMessage = "Masukan '${feedback.label}' dicatat.") }
        refresh()
      }
    }
  }

  fun clearActiveConversation() {
    val ctx = activeContext ?: return
    val convId = _uiState.value.activeConversation?.id ?: return
    viewModelScope.launch {
      repository.clearConversation(ctx, convId).onSuccess {
        _uiState.update { it.copy(feedbackMessage = "Isi percakapan dibersihkan.") }
        refresh()
      }
    }
  }

  fun deleteActiveConversation() {
    val ctx = activeContext ?: return
    val convId = _uiState.value.activeConversation?.id ?: return
    viewModelScope.launch {
      repository.deleteConversation(ctx, convId).onSuccess {
        _uiState.update { it.copy(selectedConversationId = null, feedbackMessage = "Percakapan dihapus sesuai kebijakan retensi.") }
        refresh()
      }
    }
  }

  fun updateGovernance(aiEnabled: Boolean, retentionDays: Int) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.updateGovernanceSettings(ctx, aiEnabled, retentionDays).fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Kebijakan tata kelola AI tenant diperbarui.") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun notifyMessage(msg: String) {
    _uiState.update { it.copy(feedbackMessage = msg) }
  }

  fun clearFeedback() {
    _uiState.update { it.copy(feedbackMessage = null) }
  }
}
