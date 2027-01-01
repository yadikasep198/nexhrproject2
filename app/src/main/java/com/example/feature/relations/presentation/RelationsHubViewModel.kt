package com.example.feature.relations.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.relations.ErAnalyticsFilter
import com.example.feature.relations.ErCapaStatus
import com.example.feature.relations.ErCaseStatus
import com.example.feature.relations.ErCaseType
import com.example.feature.relations.ErDisciplinaryDecisionType
import com.example.feature.relations.ErHubSnapshot
import com.example.feature.relations.ErMediationStatus
import com.example.feature.relations.ErPolicySourceType
import com.example.feature.relations.ErPriority
import com.example.feature.relations.ErPrivacyMode
import com.example.feature.relations.ErRoleGuard
import com.example.feature.relations.ErSeverity
import com.example.feature.relations.ErSyncState
import com.example.feature.relations.ErTenantSettings
import com.example.feature.relations.domain.RelationsRepository
import com.example.feature.relations.domain.RelationsUseCasesBundle
import com.example.feature.relations.domain.SignedEvidenceUrlResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RelationsHubUiState(
  val snapshot: ErHubSnapshot = ErHubSnapshot(),
  val syncState: ErSyncState = ErSyncState.Idle,
  val realtimeState: RealtimeConnectionState = RealtimeConnectionState.DISCONNECTED,
  val lastSyncedAtEpochMs: Long? = null,
  val isStale: Boolean = false,
  val activeFilter: ErAnalyticsFilter = ErAnalyticsFilter(),
  val activeTenantId: String = "",
)

sealed interface RelationsUiEvent {
  data class Feedback(val message: String, val isError: Boolean = false) : RelationsUiEvent
  data class SignedUrlReady(val result: SignedEvidenceUrlResult, val purpose: String) : RelationsUiEvent
}

class RelationsHubViewModel(
  private val repository: RelationsRepository,
  private val useCases: RelationsUseCasesBundle = RelationsUseCasesBundle(),
) : ViewModel() {
  private val _uiState = MutableStateFlow(RelationsHubUiState())
  val uiState: StateFlow<RelationsHubUiState> = _uiState.asStateFlow()

  private val _events = MutableSharedFlow<RelationsUiEvent>(extraBufferCapacity = 16)
  val events: SharedFlow<RelationsUiEvent> = _events.asSharedFlow()

  @Volatile private var activeActor: AttendanceActorContext? = null

  init {
    viewModelScope.launch {
      repository.snapshot.collect { raw ->
        val role = activeActor?.role
        val redacted = if (role != null) ErRoleGuard.redactSnapshot(role, raw) else raw
        val safeAnalytics = if (redacted.analytics.suppressed) {
          redacted.analytics
        } else {
          useCases.applyKAnonymity(redacted.analytics, redacted.settings.minAggregationThreshold)
        }
        _uiState.update { it.copy(snapshot = redacted.copy(analytics = safeAnalytics)) }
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
      _uiState.value = RelationsHubUiState(activeTenantId = actor.tenantId)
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
        emitError(res.exceptionOrNull()?.message ?: "Gagal memuat data Relasi Karyawan.")
      }
    }
  }

  fun applyFilter(actor: AttendanceActorContext, filter: ErAnalyticsFilter) {
    activeActor = actor
    _uiState.update { it.copy(activeFilter = filter) }
    viewModelScope.launch {
      val res = repository.refresh(actor = actor, filter = filter, forceRefresh = true)
      if (res.isFailure) {
        emitError(res.exceptionOrNull()?.message ?: "Gagal menerapkan filter analitik kasus.")
      }
    }
  }

  fun clearFilters(actor: AttendanceActorContext) {
    applyFilter(actor, ErAnalyticsFilter())
  }

  fun saveSettings(actor: AttendanceActorContext, settings: ErTenantSettings) {
    val valid = useCases.validateSettings(settings)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Pengaturan kebijakan kasus tidak valid.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.upsertSettings(actor, valid.getOrThrow()),
        "Kebijakan Relasi Karyawan berhasil disimpan.",
      )
    }
  }

  fun submitCase(
    actor: AttendanceActorContext,
    title: String,
    summary: String,
    categoryCode: String,
    caseType: ErCaseType,
    privacyMode: ErPrivacyMode,
    severity: ErSeverity,
    priority: ErPriority,
    isWhistleblower: Boolean,
    retaliationConcern: Boolean,
    subjectEmployeeId: String?,
  ) {
    val modeCheck = useCases.validatePrivacyMode(privacyMode, _uiState.value.snapshot.settings)
    if (modeCheck.isFailure) {
      emitError(modeCheck.exceptionOrNull()?.message ?: "Mode privasi tidak diizinkan.")
      return
    }
    if (title.trim().length < 5) {
      emitError("Judul laporan minimal 5 karakter.")
      return
    }
    if (summary.trim().length < 15) {
      emitError("Ringkasan kronologi minimal 15 karakter.")
      return
    }
    viewModelScope.launch {
      val res = repository.submitCase(
        actor, title, summary, categoryCode, caseType, privacyMode, severity, priority,
        isWhistleblower, retaliationConcern, subjectEmployeeId,
      )
      if (res.isSuccess) {
        val caseNo = res.getOrNull().orEmpty()
        val label = if (caseNo.isNotBlank()) "Laporan $caseNo berhasil dikirim." else "Laporan berhasil dikirim."
        _events.tryEmit(RelationsUiEvent.Feedback(label, isError = false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal mengirim laporan kasus.")
      }
    }
  }

  fun transitionCase(
    actor: AttendanceActorContext,
    caseId: String,
    currentStatus: ErCaseStatus,
    targetStatus: ErCaseStatus,
    decisionSummary: String,
  ) {
    val check = useCases.validateTransition(currentStatus, targetStatus)
    if (check.isFailure) {
      emitError(check.exceptionOrNull()?.message ?: "Transisi status kasus tidak diizinkan.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.transitionCase(actor, caseId, targetStatus, decisionSummary),
        "Status kasus berhasil diperbarui ke ${targetStatus.label}.",
      )
    }
  }

  fun submitResolutionFeedback(actor: AttendanceActorContext, caseId: String, feedback: String) {
    if (feedback.trim().length < 5) {
      emitError("Umpan balik penyelesaian minimal 5 karakter.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.submitResolutionFeedback(actor, caseId, feedback),
        "Umpan balik penyelesaian berhasil dikirim.",
      )
    }
  }

  fun linkPolicyReference(
    actor: AttendanceActorContext,
    caseId: String,
    regulatoryReferenceId: String?,
    sourceType: ErPolicySourceType,
    referenceTitle: String,
    clauseNote: String,
    sourceUrl: String,
  ) {
    if (referenceTitle.trim().length < 3) {
      emitError("Judul referensi kebijakan minimal 3 karakter.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.linkPolicyReference(actor, caseId, regulatoryReferenceId, sourceType, referenceTitle, clauseNote, sourceUrl),
        "Referensi kebijakan berhasil ditautkan (bukan nasihat hukum).",
      )
    }
  }

  fun createInvestigation(actor: AttendanceActorContext, caseId: String, scope: String, allegationSummary: String) {
    if (scope.trim().length < 5 || allegationSummary.trim().length < 10) {
      emitError("Ruang lingkup (min 5) dan ringkasan dugaan (min 10 karakter) wajib diisi.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.createInvestigation(actor, caseId, scope, allegationSummary),
        "Investigasi internal berhasil dibuka.",
      )
    }
  }

  fun addFinding(
    actor: AttendanceActorContext,
    caseId: String,
    investigationId: String,
    findingSummary: String,
    determinationStatus: String,
  ) {
    if (findingSummary.trim().length < 10) {
      emitError("Ringkasan temuan minimal 10 karakter.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.addFinding(actor, caseId, investigationId, findingSummary, determinationStatus),
        "Temuan investigasi berhasil dicatat.",
      )
    }
  }

  fun finalizeFinding(actor: AttendanceActorContext, caseId: String, findingId: String) {
    viewModelScope.launch {
      handleResult(
        repository.finalizeFinding(actor, caseId, findingId),
        "Temuan difinalisasi dan dikunci. Perubahan selanjutnya harus berupa revisi.",
      )
    }
  }

  fun reviseFinding(
    actor: AttendanceActorContext,
    caseId: String,
    parentFindingId: String,
    findingSummary: String,
    determinationStatus: String,
    revisionReason: String,
  ) {
    if (findingSummary.trim().length < 10 || revisionReason.trim().length < 5) {
      emitError("Ringkasan revisi (min 10) dan alasan revisi (min 5 karakter) wajib diisi.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.reviseFinding(actor, caseId, parentFindingId, findingSummary, determinationStatus, revisionReason),
        "Revisi temuan berhasil disimpan sebagai versi baru.",
      )
    }
  }

  fun requestEvidenceUploadUrl(
    actor: AttendanceActorContext,
    caseId: String,
    filename: String,
    mimeType: String,
    sizeBytes: Long,
    description: String,
  ) {
    val valid = useCases.validateEvidence(filename, mimeType, sizeBytes)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Metadata file bukti tidak valid.")
      return
    }
    viewModelScope.launch {
      val res = repository.requestEvidenceUploadUrl(actor, caseId, filename, mimeType, sizeBytes, description)
      if (res.isSuccess) {
        val url = res.getOrThrow()
        _events.tryEmit(RelationsUiEvent.SignedUrlReady(url, "UPLOAD"))
        _events.tryEmit(RelationsUiEvent.Feedback("Signed upload URL siap (berlaku ${url.ttlSeconds} detik).", isError = false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal menyiapkan tautan unggah bukti privat.")
      }
    }
  }

  fun requestEvidenceDownloadUrl(actor: AttendanceActorContext, evidenceId: String) {
    viewModelScope.launch {
      val res = repository.requestEvidenceDownloadUrl(actor, evidenceId)
      if (res.isSuccess) {
        val url = res.getOrThrow()
        _events.tryEmit(RelationsUiEvent.SignedUrlReady(url, "DOWNLOAD"))
        _events.tryEmit(RelationsUiEvent.Feedback("Akses bukti tercatat di audit log (TTL ${url.ttlSeconds} detik).", isError = false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal membuat tautan akses bukti.")
      }
    }
  }

  fun createMediation(actor: AttendanceActorContext, caseId: String, scheduledAtIso: String, notes: String) {
    if (scheduledAtIso.trim().length < 10) {
      emitError("Jadwal sesi mediasi (format ISO) wajib diisi.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.createMediation(actor, caseId, scheduledAtIso, notes),
        "Sesi mediasi internal berhasil dijadwalkan.",
      )
    }
  }

  fun updateMediationStatus(
    actor: AttendanceActorContext,
    caseId: String,
    sessionId: String,
    status: ErMediationStatus,
    notes: String,
  ) {
    viewModelScope.launch {
      handleResult(
        repository.updateMediationStatus(actor, caseId, sessionId, status, notes),
        "Status mediasi diperbarui ke ${status.label}.",
      )
    }
  }

  fun createDisciplinaryCase(
    actor: AttendanceActorContext,
    caseId: String,
    employeeId: String,
    allegationSummary: String,
    policyReferenceText: String,
    findingSummary: String,
    recommendationSummary: String,
  ) {
    if (employeeId.isBlank() || allegationSummary.trim().length < 10) {
      emitError("Karyawan terkait dan ringkasan dugaan (min 10 karakter) wajib diisi.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.createDisciplinaryCase(
          actor, caseId, employeeId, allegationSummary, policyReferenceText, findingSummary, recommendationSummary,
        ),
        "Kasus disiplin tercatat (tanpa tindakan otomatis & tanpa dampak payroll otomatis).",
      )
    }
  }

  fun recordDisciplinaryDecision(
    actor: AttendanceActorContext,
    caseId: String,
    disciplinaryCaseId: String,
    decisionType: ErDisciplinaryDecisionType,
    decisionSummary: String,
  ) {
    if (decisionSummary.trim().length < 10) {
      emitError("Ringkasan keputusan administratif minimal 10 karakter.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.recordDisciplinaryDecision(actor, caseId, disciplinaryCaseId, decisionType, decisionSummary),
        "Keputusan administratif disimpan permanen di log disiplin.",
      )
    }
  }

  fun manageCapa(
    actor: AttendanceActorContext,
    kind: String,
    operation: String,
    caseId: String?,
    actionId: String?,
    title: String,
    description: String,
    status: ErCapaStatus,
    effectivenessNote: String,
  ) {
    if (operation.equals("CREATE", ignoreCase = true) && title.trim().length < 5) {
      emitError("Judul tindakan korektif/preventif minimal 5 karakter.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.manageCapa(actor, kind, operation, caseId, actionId, title, description, status, effectivenessNote),
        "Tindakan ${if (kind.equals("PREVENTIVE", ignoreCase = true)) "preventif" else "korektif"} berhasil diperbarui.",
      )
    }
  }

  fun postMessage(
    actor: AttendanceActorContext,
    caseId: String,
    messageBody: String,
    isConfidentialInternal: Boolean,
  ) {
    if (messageBody.trim().length < 3) {
      emitError("Isi pesan minimal 3 karakter.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.postMessage(actor, caseId, messageBody, isConfidentialInternal),
        "Pesan kasus terkirim (pratinjau notifikasi disamarkan).",
      )
    }
  }

  private fun handleResult(result: Result<Unit>, successMessage: String) {
    if (result.isSuccess) {
      _events.tryEmit(RelationsUiEvent.Feedback(successMessage, isError = false))
    } else {
      emitError(result.exceptionOrNull()?.message ?: "Terjadi kesalahan saat memproses permintaan.")
    }
  }

  private fun emitError(message: String) {
    _events.tryEmit(RelationsUiEvent.Feedback(message, isError = true))
  }
}

class RelationsHubViewModelFactory(
  private val repository: RelationsRepository,
  private val useCases: RelationsUseCasesBundle = RelationsUseCasesBundle(),
) : ViewModelProvider.Factory {
  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    if (modelClass.isAssignableFrom(RelationsHubViewModel::class.java)) {
      return RelationsHubViewModel(repository, useCases) as T
    }
    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
  }
}
