package com.example.feature.workflow.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.workflow.core.data.PreviewWorkflowRepository
import com.example.feature.workflow.core.domain.*
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WorkflowUiState(
  val isLoading: Boolean = false,
  val bundle: WorkflowHubBundle? = null,
  val moduleFilter: WorkflowModule? = null,
  val statusFilter: WorkflowInstanceStatus? = null,
  val selectedInstanceId: String? = null,
  val accessDeniedMessage: String? = null,
  val feedbackMessage: String? = null,
)

class WorkflowViewModel(
  private val repository: WorkflowRepository = PreviewWorkflowRepository(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(WorkflowUiState())
  val uiState: StateFlow<WorkflowUiState> = _uiState.asStateFlow()

  private var activeContext: WorkflowContext? = null

  fun load(context: WorkflowContext) {
    activeContext = context
    refresh()
  }

  fun setModuleFilter(module: WorkflowModule?) {
    _uiState.update { it.copy(moduleFilter = module) }
    refresh()
  }

  fun setStatusFilter(status: WorkflowInstanceStatus?) {
    _uiState.update { it.copy(statusFilter = status) }
    refresh()
  }

  fun selectInstance(instanceId: String?) {
    _uiState.update { it.copy(selectedInstanceId = instanceId) }
  }

  fun refresh() {
    val ctx = activeContext ?: return
    val st = _uiState.value
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, accessDeniedMessage = null) }
      repository.loadHub(ctx, st.moduleFilter, st.statusFilter).fold(
        onSuccess = { b -> _uiState.update { it.copy(isLoading = false, bundle = b, accessDeniedMessage = null) } },
        onFailure = { e -> _uiState.update { it.copy(isLoading = false, bundle = null, accessDeniedMessage = e.message) } },
      )
    }
  }

  fun performAction(
    instance: WorkflowInstance,
    action: WorkflowActionType,
    comment: String,
    reassignToEmployeeId: String? = null,
  ) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      val key = "act-${instance.id}-${action.name}-${UUID.randomUUID().toString().take(8)}"
      repository.performAction(ctx, instance.id, action, comment, key, instance.revisionNumber, reassignToEmployeeId).fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Tindakan '${action.label}' berhasil dicatat.", selectedInstanceId = it.selectedInstanceId) }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun createDraftVersion(definitionId: String, summary: String, removeApproverForTest: Boolean = false) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.createDraftVersion(ctx, definitionId, "2027-01-01", summary.ifBlank { "Pembaruan alur" }, removeApproverForTest).fold(
        onSuccess = { v ->
          _uiState.update { it.copy(feedbackMessage = "Draf v${v.versionNumber} dibuat (versi terbit tetap immutabel).") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun publishVersion(definitionId: String, versionId: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.publishVersion(ctx, definitionId, versionId).fold(
        onSuccess = { v ->
          _uiState.update { it.copy(feedbackMessage = "Versi v${v.versionNumber} tervalidasi & diterbitkan (immutabel).") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = "Validasi gagal: ${e.message}") } },
      )
    }
  }

  fun createDelegation(delegateId: String, reason: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.createDelegation(ctx, delegateId, "2026-12-27", "2027-01-05", setOf(WorkflowModule.LEAVE, WorkflowModule.OVERTIME), reason).fold(
        onSuccess = { d ->
          _uiState.update { it.copy(feedbackMessage = "Delegasi ke ${d.delegateName} aktif.") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun revokeDelegation(delegationId: String) {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.revokeDelegation(ctx, delegationId, "Dicabut dari aplikasi").fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Delegasi dicabut; tugas pending dikembalikan ke penyetuju asli.") }
          refresh()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun triggerSlaCheck() {
    val ctx = activeContext ?: return
    viewModelScope.launch {
      repository.runSlaEscalationCheck(ctx, simulatedElapsedHours = 30L).fold(
        onSuccess = { evs ->
          _uiState.update { it.copy(feedbackMessage = "Pemeriksaan SLA selesai: ${evs.size} eskalasi baru (tanpa auto-approve/reject).") }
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
