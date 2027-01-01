package com.example.feature.engagement.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.engagement.EngagementAnalyticsFilter
import com.example.feature.engagement.EngagementHubSnapshot
import com.example.feature.engagement.EngagementRiskStatus
import com.example.feature.engagement.EngagementRoleGuard
import com.example.feature.engagement.EngagementSyncState
import com.example.feature.engagement.EngagementTenantSettings
import com.example.feature.engagement.FeedbackCategory
import com.example.feature.engagement.PulseFrequency
import com.example.feature.engagement.QuestionType
import com.example.feature.engagement.RecognitionSource
import com.example.feature.engagement.RecognitionVisibility
import com.example.feature.engagement.SurveyAnswerDraft
import com.example.feature.engagement.SurveyLifecycleStatus
import com.example.feature.engagement.SurveyPrivacyMode
import com.example.feature.engagement.SurveyType
import com.example.feature.engagement.domain.EngagementRepository
import com.example.feature.engagement.domain.EngagementUseCasesBundle
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EngagementHubUiState(
  val snapshot: EngagementHubSnapshot = EngagementHubSnapshot(),
  val syncState: EngagementSyncState = EngagementSyncState.Idle,
  val realtimeState: RealtimeConnectionState = RealtimeConnectionState.DISCONNECTED,
  val lastSyncedAtEpochMs: Long? = null,
  val isStale: Boolean = false,
  val activeFilter: EngagementAnalyticsFilter = EngagementAnalyticsFilter(),
  val activeTenantId: String = "",
)

sealed interface EngagementUiEvent {
  data class Feedback(val message: String, val isError: Boolean = false) : EngagementUiEvent
}

class EngagementHubViewModel(
  private val repository: EngagementRepository,
  private val useCases: EngagementUseCasesBundle = EngagementUseCasesBundle(),
) : ViewModel() {
  private val _uiState = MutableStateFlow(EngagementHubUiState())
  val uiState: StateFlow<EngagementHubUiState> = _uiState.asStateFlow()

  private val _events = MutableSharedFlow<EngagementUiEvent>(extraBufferCapacity = 16)
  val events: SharedFlow<EngagementUiEvent> = _events.asSharedFlow()

  @Volatile private var activeActor: AttendanceActorContext? = null

  init {
    viewModelScope.launch {
      repository.snapshot.collect { raw ->
        val role = activeActor?.role
        val safe = if (role != null) EngagementRoleGuard.redactSnapshot(role, raw) else raw
        _uiState.update { it.copy(snapshot = safe) }
      }
    }
    viewModelScope.launch {
      repository.syncState.collect { st -> _uiState.update { it.copy(syncState = st) } }
    }
    viewModelScope.launch {
      repository.realtimeState.collect { rt -> _uiState.update { it.copy(realtimeState = rt) } }
    }
    viewModelScope.launch {
      repository.lastSyncedAtEpochMs.collect { ts -> _uiState.update { it.copy(lastSyncedAtEpochMs = ts) } }
    }
    viewModelScope.launch {
      repository.isStale.collect { stale -> _uiState.update { it.copy(isStale = stale) } }
    }
  }

  fun initialize(
    actor: AttendanceActorContext,
    accessTokenProvider: (suspend () -> String?)? = null,
  ) {
    repository.attachSuspendTokenProvider(accessTokenProvider)
    val prevTenant = _uiState.value.activeTenantId
    if (prevTenant.isNotBlank() && prevTenant != actor.tenantId) {
      repository.clearForTenantSwitch(actor.tenantId)
      _uiState.value = EngagementHubUiState(activeTenantId = actor.tenantId)
    } else if (prevTenant.isBlank()) {
      _uiState.update { it.copy(activeTenantId = actor.tenantId) }
    }
    activeActor = actor
    refresh(actor)
  }

  fun refresh(actor: AttendanceActorContext, force: Boolean = true) {
    activeActor = actor
    val filter = _uiState.value.activeFilter
    viewModelScope.launch {
      val res = repository.refresh(actor = actor, filter = filter, forceRefresh = force)
      if (res.isFailure) {
        emitError(res.exceptionOrNull()?.message ?: "Gagal memuat data engagement.")
      }
    }
  }

  fun applyFilter(actor: AttendanceActorContext, filter: EngagementAnalyticsFilter) {
    activeActor = actor
    _uiState.update { it.copy(activeFilter = filter) }
    viewModelScope.launch {
      val res = repository.refresh(actor = actor, filter = filter, forceRefresh = true)
      if (res.isFailure) {
        emitError(res.exceptionOrNull()?.message ?: "Gagal menerapkan filter analitik.")
      }
    }
  }

  fun clearFilters(actor: AttendanceActorContext) {
    applyFilter(actor, EngagementAnalyticsFilter())
  }

  fun saveSettings(actor: AttendanceActorContext, settings: EngagementTenantSettings) {
    val valid = useCases.validateSettings(settings)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Pengaturan tidak valid.")
      return
    }
    viewModelScope.launch {
      val res = repository.upsertSettings(actor, valid.getOrThrow())
      handleResult(res, "Kebijakan engagement berhasil disimpan.")
    }
  }

  fun createSurvey(
    actor: AttendanceActorContext,
    title: String,
    description: String,
    surveyType: SurveyType,
    privacyMode: SurveyPrivacyMode,
    pulseFrequency: PulseFrequency,
    rotationEnabled: Boolean,
    cycleKey: String?,
  ) {
    if (title.trim().length < 3) {
      emitError("Judul survei minimal 3 karakter.")
      return
    }
    viewModelScope.launch {
      val res = repository.createSurvey(
        actor, title, description, surveyType, privacyMode, pulseFrequency, rotationEnabled, cycleKey,
      )
      handleResult(res, "Survei berhasil dibuat sebagai draf.")
    }
  }

  fun addQuestion(
    actor: AttendanceActorContext,
    surveyId: String,
    questionText: String,
    questionType: QuestionType,
    dimensionId: String?,
    isRequired: Boolean,
    isTemplate: Boolean,
    rotationPoolGroup: String?,
    options: List<String>,
  ) {
    if (questionText.trim().length < 5) {
      emitError("Teks pertanyaan minimal 5 karakter.")
      return
    }
    viewModelScope.launch {
      val res = repository.addSurveyQuestion(
        actor, surveyId, questionText, questionType, dimensionId, isRequired, isTemplate, rotationPoolGroup, options,
      )
      handleResult(res, "Pertanyaan survei berhasil ditambahkan.")
    }
  }

  fun transitionSurvey(
    actor: AttendanceActorContext,
    surveyId: String,
    currentStatus: SurveyLifecycleStatus,
    operation: String,
    cycleKey: String? = null,
  ) {
    val check = useCases.validateTransition(currentStatus, operation)
    if (check.isFailure) {
      emitError(check.exceptionOrNull()?.message ?: "Transisi status tidak valid.")
      return
    }
    viewModelScope.launch {
      val res = repository.transitionSurvey(actor, surveyId, operation, cycleKey)
      val msg = when (operation.uppercase()) {
        "GENERATE_PULSE_CYCLE" -> "Siklus pulse baru berhasil disiapkan."
        "CLONE" -> "Survei berhasil diduplikasi sebagai draf."
        else -> "Status survei berhasil diperbarui."
      }
      handleResult(res, msg)
    }
  }

  fun submitSurvey(
    actor: AttendanceActorContext,
    surveyId: String,
    answers: List<SurveyAnswerDraft>,
  ) {
    if (answers.isEmpty()) {
      emitError("Harap isi minimal satu jawaban survei.")
      return
    }
    viewModelScope.launch {
      val res = repository.submitSurvey(actor, surveyId, answers)
      handleResult(res, "Terima kasih! Respons survei Anda telah direkam.")
    }
  }

  fun submitFeedback(
    actor: AttendanceActorContext,
    category: FeedbackCategory,
    privacyMode: SurveyPrivacyMode,
    title: String,
    content: String,
  ) {
    val check = useCases.validateFeedback(title, content, privacyMode, _uiState.value.snapshot.settings)
    if (check.isFailure) {
      emitError(check.exceptionOrNull()?.message ?: "Umpan balik tidak valid.")
      return
    }
    viewModelScope.launch {
      val res = repository.submitFeedback(actor, category, privacyMode, title, content)
      handleResult(res, "Umpan balik Anda berhasil dikirim.")
    }
  }

  fun triageFeedback(
    actor: AttendanceActorContext,
    feedbackId: String,
    operation: String,
    internalHrNotes: String,
    resolutionNote: String,
  ) {
    viewModelScope.launch {
      val res = repository.triageFeedback(actor, feedbackId, operation, internalHrNotes, resolutionNote)
      handleResult(res, "Status umpan balik berhasil diperbarui.")
    }
  }

  fun sendRecognition(
    actor: AttendanceActorContext,
    recipientEmployeeId: String,
    categoryCode: String,
    sourceType: RecognitionSource,
    visibility: RecognitionVisibility,
    message: String,
  ) {
    val check = useCases.validateRecognition(actor.employeeId, recipientEmployeeId, message)
    if (check.isFailure) {
      emitError(check.exceptionOrNull()?.message ?: "Apresiasi tidak valid.")
      return
    }
    viewModelScope.launch {
      val res = repository.sendRecognition(actor, recipientEmployeeId, categoryCode, sourceType, visibility, message)
      handleResult(res, "Apresiasi non-moneter berhasil dikirim.")
    }
  }

  fun reviewRisk(
    actor: AttendanceActorContext,
    riskId: String,
    status: EngagementRiskStatus,
    reviewNote: String,
  ) {
    viewModelScope.launch {
      val res = repository.reviewRisk(actor, riskId, status, reviewNote)
      handleResult(res, "Tinjauan indikator risiko berhasil disimpan.")
    }
  }

  private fun handleResult(result: Result<Unit>, successMessage: String) {
    if (result.isSuccess) {
      _events.tryEmit(EngagementUiEvent.Feedback(successMessage, isError = false))
    } else {
      emitError(result.exceptionOrNull()?.message ?: "Terjadi kesalahan saat menyimpan data.")
    }
  }

  private fun emitError(message: String) {
    _events.tryEmit(EngagementUiEvent.Feedback(message, isError = true))
  }
}

class EngagementHubViewModelFactory(
  private val repository: EngagementRepository,
  private val useCases: EngagementUseCasesBundle = EngagementUseCasesBundle(),
) : ViewModelProvider.Factory {
  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    if (modelClass.isAssignableFrom(EngagementHubViewModel::class.java)) {
      return EngagementHubViewModel(repository, useCases) as T
    }
    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
  }
}
