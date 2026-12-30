package com.example.feature.experience.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.experience.core.data.PreviewExperienceRepository
import com.example.feature.experience.core.domain.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExperienceUiState(
  val isLoading: Boolean = true,
  val accessDeniedMessage: String? = null,
  val bundle: ExperienceHubBundle? = null,
  val selectedTabId: String = "hari_ini",
  val activeCategory: SelfServiceCategory = SelfServiceCategory.LEAVE_REQUEST,
  val formValues: Map<String, String> = emptyMap(),
  val attachmentName: String? = null,
  val formErrors: Map<String, String> = emptyMap(),
  val searchQuery: String = "",
  val searchCategory: SearchScopeCategory = SearchScopeCategory.ALL,
  val searchResults: List<SearchResultItem> = emptyList(),
  val searchPerformed: Boolean = false,
  val isOfflineSimulated: Boolean = false,
  val feedbackMessage: String? = null,
)

class ExperienceViewModel(
  private val repository: ExperienceRepository = PreviewExperienceRepository(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(ExperienceUiState())
  val uiState: StateFlow<ExperienceUiState> = _uiState.asStateFlow()

  private var currentContext: ExperienceContext? = null

  fun init(context: ExperienceContext, initialTab: String = "hari_ini") {
    currentContext = context.copy(isOnline = !(_uiState.value.isOfflineSimulated))
    _uiState.update { it.copy(selectedTabId = initialTab) }
    load()
  }

  fun selectTab(tabId: String) {
    _uiState.update { it.copy(selectedTabId = tabId) }
    if (tabId == "cari" && !_uiState.value.searchPerformed) {
      runSearch(_uiState.value.searchQuery)
    }
  }

  fun refresh() = load()

  private fun load() {
    val ctx = currentContext ?: return
    val effectiveCtx = ctx.copy(isOnline = !_uiState.value.isOfflineSimulated)
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, accessDeniedMessage = null) }
      repository.loadHub(effectiveCtx).fold(
        onSuccess = { b ->
          val schema = b.formSchemas.firstOrNull { it.category == _uiState.value.activeCategory }
          val prefill =
            if (_uiState.value.formValues.isEmpty() && schema != null) {
              ExperienceEngine.resolveSafePrefill(schema, effectiveCtx, consentForSensitivePrefill = false)
            } else {
              _uiState.value.formValues
            }
          _uiState.update {
            it.copy(
              isLoading = false,
              bundle = b,
              formValues = prefill,
              accessDeniedMessage = null,
            )
          }
          if (_uiState.value.selectedTabId == "cari") {
            runSearch(_uiState.value.searchQuery)
          }
        },
        onFailure = { e ->
          _uiState.update { it.copy(isLoading = false, accessDeniedMessage = e.message) }
        },
      )
    }
  }

  fun toggleOfflineSimulation() {
    val nextOffline = !_uiState.value.isOfflineSimulated
    _uiState.update {
      it.copy(
        isOfflineSimulated = nextOffline,
        feedbackMessage = if (nextOffline) "Mode Offline aktif (menampilkan data cache)." else "Kembali ke mode Online.",
      )
    }
    load()
  }

  fun syncQueue() {
    val ctx = currentContext?.copy(isOnline = !_uiState.value.isOfflineSimulated) ?: return
    viewModelScope.launch {
      repository.syncOfflineQueue(ctx).fold(
        onSuccess = { state ->
          _uiState.update { it.copy(feedbackMessage = "Sinkronisasi selesai: ${state.lastSyncedLabel}") }
          load()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun toggleTask(taskId: String) {
    val ctx = currentContext ?: return
    viewModelScope.launch {
      repository.toggleTaskCompleted(ctx, taskId).fold(
        onSuccess = { load() },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun selectFormCategory(cat: SelfServiceCategory) {
    val ctx = currentContext ?: return
    val schema = _uiState.value.bundle?.formSchemas?.firstOrNull { it.category == cat }
    val draft = _uiState.value.bundle?.drafts?.firstOrNull { it.category == cat }
    val values = draft?.values ?: schema?.let { ExperienceEngine.resolveSafePrefill(it, ctx, false) } ?: emptyMap()
    _uiState.update {
      it.copy(
        activeCategory = cat,
        formValues = values,
        attachmentName = draft?.attachmentName,
        formErrors = emptyMap(),
      )
    }
  }

  fun updateFormField(key: String, value: String) {
    _uiState.update { s ->
      val nextValues = s.formValues.toMutableMap().apply { put(key, value) }
      val nextErrors = s.formErrors.toMutableMap().apply { remove(key) }
      s.copy(formValues = nextValues, formErrors = nextErrors)
    }
  }

  fun attachFile(fileName: String) {
    _uiState.update { s ->
      val nextErrors = s.formErrors.toMutableMap()
      nextErrors.keys.filter { it.contains("attachment") }.forEach { nextErrors.remove(it) }
      s.copy(attachmentName = fileName, formErrors = nextErrors)
    }
  }

  fun saveDraft() {
    val ctx = currentContext ?: return
    viewModelScope.launch {
      repository.saveFormDraft(ctx, _uiState.value.activeCategory, _uiState.value.formValues, _uiState.value.attachmentName).fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Draf tersimpan lokal untuk dilanjutkan kapan saja.") }
          load()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun submitForm() {
    val ctx = currentContext?.copy(isOnline = !_uiState.value.isOfflineSimulated) ?: return
    val cat = _uiState.value.activeCategory
    val schema = _uiState.value.bundle?.formSchemas?.firstOrNull { it.category == cat } ?: return
    val errors = ExperienceEngine.validateFormValues(schema, _uiState.value.formValues, _uiState.value.attachmentName)
    if (errors.isNotEmpty()) {
      _uiState.update { it.copy(formErrors = errors, feedbackMessage = "Periksa kolom yang ditandai sebelum mengirim.") }
      return
    }
    viewModelScope.launch {
      repository.submitSelfServiceForm(ctx, cat, _uiState.value.formValues, _uiState.value.attachmentName).fold(
        onSuccess = { sub ->
          _uiState.update {
            it.copy(
              formValues = ExperienceEngine.resolveSafePrefill(schema, ctx, false),
              attachmentName = null,
              formErrors = emptyMap(),
              feedbackMessage = "Terkirim (${sub.status.label}): ${sub.title}",
            )
          }
          load()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun cancelSubmission(submissionId: String) {
    val ctx = currentContext ?: return
    viewModelScope.launch {
      repository.cancelSubmission(ctx, submissionId).fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Pengajuan berhasil dibatalkan.") }
          load()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun updateSearchQuery(query: String) {
    _uiState.update { it.copy(searchQuery = query) }
    runSearch(query)
  }

  fun selectSearchCategory(cat: SearchScopeCategory) {
    _uiState.update { it.copy(searchCategory = cat) }
    runSearch(_uiState.value.searchQuery)
  }

  private fun runSearch(query: String) {
    val ctx = currentContext ?: return
    viewModelScope.launch {
      repository.search(ctx, query, _uiState.value.searchCategory).fold(
        onSuccess = { results ->
          _uiState.update { it.copy(searchResults = results, searchPerformed = true) }
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun updateNotificationPref(updated: SmartNotificationPreference) {
    val ctx = currentContext ?: return
    viewModelScope.launch {
      repository.updateNotificationPreference(ctx, updated).fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Preferensi pengingat diperbarui (notifikasi wajib kebijakan tetap aktif).") }
          load()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun markReminderRead(id: String) {
    val ctx = currentContext ?: return
    viewModelScope.launch {
      repository.markReminderRead(ctx, id).onSuccess { load() }
    }
  }

  fun recordDocumentAccess(docId: String, action: String) {
    val ctx = currentContext ?: return
    viewModelScope.launch {
      repository.logDocumentAccess(ctx, docId, action).fold(
        onSuccess = {
          _uiState.update { it.copy(feedbackMessage = "Akses dokumen privat tercatat dalam audit trail.") }
          load()
        },
        onFailure = { e -> _uiState.update { it.copy(feedbackMessage = e.message) } },
      )
    }
  }

  fun toggleJourneyMilestone(id: String) {
    val ctx = currentContext ?: return
    viewModelScope.launch {
      repository.toggleJourneyMilestone(ctx, id).onSuccess { load() }
    }
  }

  fun clearFeedback() {
    _uiState.update { it.copy(feedbackMessage = null) }
  }
}
