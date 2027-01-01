package com.example.feature.documents.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.documents.ContractCategory
import com.example.feature.documents.ContractStatus
import com.example.feature.documents.DocVerificationStatus
import com.example.feature.documents.DocumentTenantSettings
import com.example.feature.documents.DocumentsFilter
import com.example.feature.documents.DocumentsHubSnapshot
import com.example.feature.documents.DocumentsRoleGuard
import com.example.feature.documents.DocumentsSyncState
import com.example.feature.documents.EmployeeDocumentItem
import com.example.feature.documents.EmploymentContractItem
import com.example.feature.documents.RenewalRecommendation
import com.example.feature.documents.domain.DocumentsRepository
import com.example.feature.documents.domain.DocumentsUseCasesBundle
import com.example.feature.documents.domain.SignedDocumentUrlResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DocumentsHubUiState(
  val snapshot: DocumentsHubSnapshot = DocumentsHubSnapshot(),
  val syncState: DocumentsSyncState = DocumentsSyncState.Idle,
  val realtimeState: RealtimeConnectionState = RealtimeConnectionState.DISCONNECTED,
  val lastSyncedAtEpochMs: Long? = null,
  val isStale: Boolean = false,
  val activeFilter: DocumentsFilter = DocumentsFilter(),
  val activeTenantId: String = "",
)

sealed interface DocumentsUiEvent {
  data class Feedback(val message: String, val isError: Boolean = false) : DocumentsUiEvent
  data class SignedUrlReady(val result: SignedDocumentUrlResult, val purpose: String) : DocumentsUiEvent
  data class TemplatePreviewReady(val previewText: String) : DocumentsUiEvent
}

class DocumentsHubViewModel(
  private val repository: DocumentsRepository,
  val useCases: DocumentsUseCasesBundle = DocumentsUseCasesBundle(),
) : ViewModel() {
  private val _uiState = MutableStateFlow(DocumentsHubUiState())
  val uiState: StateFlow<DocumentsHubUiState> = _uiState.asStateFlow()

  private val _events = MutableSharedFlow<DocumentsUiEvent>(extraBufferCapacity = 16)
  val events: SharedFlow<DocumentsUiEvent> = _events.asSharedFlow()

  @Volatile private var activeActor: AttendanceActorContext? = null

  init {
    viewModelScope.launch {
      repository.snapshot.collect { raw ->
        val actor = activeActor
        val safe = if (actor != null) DocumentsRoleGuard.redactSnapshot(actor.role, actor.employeeId, raw) else raw
        _uiState.update { it.copy(snapshot = safe) }
      }
    }
    viewModelScope.launch { repository.syncState.collect { st -> _uiState.update { it.copy(syncState = st) } } }
    viewModelScope.launch { repository.realtimeState.collect { rt -> _uiState.update { it.copy(realtimeState = rt) } } }
    viewModelScope.launch { repository.lastSyncedAtEpochMs.collect { ts -> _uiState.update { it.copy(lastSyncedAtEpochMs = ts) } } }
    viewModelScope.launch { repository.isStale.collect { stale -> _uiState.update { it.copy(isStale = stale) } } }
  }

  fun initialize(actor: AttendanceActorContext, accessTokenProvider: (suspend () -> String?)? = null) {
    repository.attachSuspendTokenProvider(accessTokenProvider)
    val prevTenant = _uiState.value.activeTenantId
    if (prevTenant.isNotBlank() && prevTenant != actor.tenantId) {
      repository.clearForTenantSwitch(actor.tenantId)
      _uiState.value = DocumentsHubUiState(activeTenantId = actor.tenantId)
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
      val res = repository.refresh(actor, filter, forceRefresh = force)
      if (res.isFailure) emitError(res.exceptionOrNull()?.message ?: "Gagal memuat data Dokumen & Kontrak.")
    }
  }

  fun applyFilter(actor: AttendanceActorContext, filter: DocumentsFilter) {
    activeActor = actor
    _uiState.update { it.copy(activeFilter = filter) }
    viewModelScope.launch {
      val res = repository.refresh(actor, filter, forceRefresh = true)
      if (res.isFailure) emitError(res.exceptionOrNull()?.message ?: "Gagal memfilter dokumen.")
    }
  }

  fun saveSettings(actor: AttendanceActorContext, settings: DocumentTenantSettings) {
    val valid = useCases.validateSettings(settings)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Kebijakan tidak valid.")
      return
    }
    viewModelScope.launch {
      handleResult(repository.upsertSettings(actor, valid.getOrThrow()), "Kebijakan Dokumen & Kontrak berhasil disimpan.")
    }
  }

  fun requestUploadUrl(
    actor: AttendanceActorContext,
    documentId: String?,
    ownerEmployeeId: String?,
    categoryId: String?,
    title: String,
    description: String,
    documentNumber: String,
    tags: List<String>,
    expiryDate: String?,
    filename: String,
    mimeType: String,
    sizeBytes: Long,
    changeReason: String,
  ) {
    val valid = useCases.validateUpload(filename, mimeType, sizeBytes, _uiState.value.snapshot.settings.maxFileSizeBytes)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Metadata file tidak valid.")
      return
    }
    if (title.trim().length < 3) {
      emitError("Judul dokumen minimal 3 karakter.")
      return
    }
    viewModelScope.launch {
      val res = repository.requestUploadUrl(
        actor, documentId, ownerEmployeeId, categoryId, title, description, documentNumber,
        tags, expiryDate, filename, mimeType, sizeBytes, changeReason,
      )
      if (res.isSuccess) {
        val url = res.getOrThrow()
        _events.tryEmit(DocumentsUiEvent.SignedUrlReady(url, "UPLOAD v${url.versionNumber}"))
        _events.tryEmit(DocumentsUiEvent.Feedback("Signed upload URL siap (TTL ${url.ttlSeconds} detik).", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal menyiapkan tautan unggah dokumen.")
      }
    }
  }

  fun requestDownloadUrl(actor: AttendanceActorContext, entityType: String, entityId: String) {
    viewModelScope.launch {
      val res = repository.requestDownloadUrl(actor, entityType, entityId)
      if (res.isSuccess) {
        val url = res.getOrThrow()
        _events.tryEmit(DocumentsUiEvent.SignedUrlReady(url, "DOWNLOAD"))
        _events.tryEmit(DocumentsUiEvent.Feedback("Akses dokumen dicatat di audit log (TTL ${url.ttlSeconds} detik).", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal membuat tautan unduh privat.")
      }
    }
  }

  fun verifyDocument(actor: AttendanceActorContext, doc: EmployeeDocumentItem, decision: DocVerificationStatus, notes: String) {
    val check = useCases.validateVerification(doc.ownerEmployeeId, actor.employeeId)
    if (check.isFailure) {
      emitError(check.exceptionOrNull()?.message ?: "Tidak diizinkan memverifikasi dokumen sendiri.")
      return
    }
    viewModelScope.launch {
      handleResult(repository.verifyDocument(actor, doc.id, decision, notes), "Status verifikasi diperbarui ke ${decision.label}.")
    }
  }

  fun retentionAction(actor: AttendanceActorContext, doc: EmployeeDocumentItem, actionType: String, reason: String) {
    val check = useCases.validateRetention(actionType, doc.legalHold)
    if (check.isFailure) {
      emitError(check.exceptionOrNull()?.message ?: "Aksi retensi diblokir.")
      return
    }
    viewModelScope.launch {
      handleResult(repository.retentionAction(actor, doc.id, actionType, reason), "Status retensi dokumen berhasil diperbarui.")
    }
  }

  fun processReminders(actor: AttendanceActorContext) {
    viewModelScope.launch {
      val res = repository.processExpirationReminders(actor)
      if (res.isSuccess) {
        _events.tryEmit(DocumentsUiEvent.Feedback("Pengingat kedaluwarsa diproses (${res.getOrThrow()} notifikasi baru).", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal memproses pengingat masa berlaku.")
      }
    }
  }

  fun upsertContract(
    actor: AttendanceActorContext,
    contractId: String?,
    employeeId: String,
    contractNumber: String,
    category: ContractCategory,
    startDate: String,
    endDate: String?,
    positionTitle: String,
    locationLabel: String,
    termsSummary: String,
    durationMonths: Int?,
    probationEndDate: String?,
    pkwtSequenceNo: Int,
    regulatoryReferenceId: String?,
    legalReviewRequired: Boolean,
  ) {
    if (employeeId.isBlank() || contractNumber.trim().length < 3) {
      emitError("Karyawan dan nomor kontrak (min 3 karakter) wajib diisi.")
      return
    }
    if (category == ContractCategory.PKWT && endDate.isNullOrBlank()) {
      emitError("Kontrak PKWT wajib memiliki tanggal berakhir.")
      return
    }
    if (category == ContractCategory.PKWTT && !endDate.isNullOrBlank()) {
      emitError("Kontrak PKWTT tidak boleh memiliki tanggal berakhir tetap.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.upsertContract(
          actor, contractId, employeeId, contractNumber, category, startDate, endDate,
          positionTitle, locationLabel, termsSummary, durationMonths, probationEndDate,
          pkwtSequenceNo, regulatoryReferenceId, legalReviewRequired,
        ),
        "Draf kontrak berhasil disimpan.",
      )
    }
  }

  fun transitionContract(
    actor: AttendanceActorContext,
    contract: EmploymentContractItem,
    targetStatus: ContractStatus,
    decision: String,
    stepRole: String,
    notes: String,
  ) {
    val isApproval = decision.equals("APPROVED", ignoreCase = true)
    val check = useCases.validateContractTransition(contract.status, targetStatus, contract.employeeId, actor.employeeId, isApproval)
    if (check.isFailure) {
      emitError(check.exceptionOrNull()?.message ?: "Transisi kontrak tidak diizinkan.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.transitionContract(actor, contract.id, targetStatus, decision, stepRole, notes),
        "Status kontrak diperbarui ke ${targetStatus.label} (tanda tangan tidak disimulasikan).",
      )
    }
  }

  fun createAmendment(
    actor: AttendanceActorContext,
    contractId: String,
    amendmentNumber: String,
    reason: String,
    changedClause: String,
    previousValue: String,
    newValue: String,
    effectiveDate: String,
  ) {
    if (amendmentNumber.trim().length < 3 || changedClause.trim().length < 3) {
      emitError("Nomor amandemen dan klausul yang diubah wajib diisi.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.createAmendment(actor, contractId, amendmentNumber, reason, changedClause, previousValue, newValue, effectiveDate),
        "Amandemen kontrak berhasil dicatat tanpa mengubah kontrak induk.",
      )
    }
  }

  fun requestSignature(actor: AttendanceActorContext, contractId: String, signatoryName: String, signatoryRole: String, providerCode: String) {
    if (signatoryName.trim().length < 3) {
      emitError("Nama penandatangan minimal 3 karakter.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.requestSignature(actor, contractId, signatoryName, signatoryRole, providerCode),
        "Permintaan tanda tangan tercatat (status REQUESTED — belum terverifikasi hukum).",
      )
    }
  }

  fun recordRenewal(actor: AttendanceActorContext, contractId: String, recommendation: RenewalRecommendation, hrNote: String) {
    viewModelScope.launch {
      handleResult(
        repository.recordRenewal(actor, contractId, recommendation, hrNote),
        "Usulan perpanjangan dicatat (tanpa perpanjangan otomatis).",
      )
    }
  }

  fun generateFromTemplate(actor: AttendanceActorContext, templateId: String, employeeId: String, documentNumber: String, effectiveDate: String, signatoryName: String) {
    if (templateId.isBlank() || employeeId.isBlank() || documentNumber.trim().length < 3) {
      emitError("Template, karyawan, dan nomor dokumen wajib dipilih.")
      return
    }
    viewModelScope.launch {
      val res = repository.generateFromTemplate(actor, templateId, employeeId, documentNumber, effectiveDate, signatoryName)
      if (res.isSuccess) {
        _events.tryEmit(DocumentsUiEvent.TemplatePreviewReady(res.getOrThrow()))
        _events.tryEmit(DocumentsUiEvent.Feedback("Draf dokumen berhasil dibuat dari template (status DRAFT).", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal membuat draf dari template.")
      }
    }
  }

  private fun handleResult(result: Result<Unit>, successMessage: String) {
    if (result.isSuccess) _events.tryEmit(DocumentsUiEvent.Feedback(successMessage, false))
    else emitError(result.exceptionOrNull()?.message ?: "Terjadi kesalahan.")
  }

  private fun emitError(message: String) {
    _events.tryEmit(DocumentsUiEvent.Feedback(message, true))
  }
}

class DocumentsHubViewModelFactory(
  private val repository: DocumentsRepository,
  private val useCases: DocumentsUseCasesBundle = DocumentsUseCasesBundle(),
) : ViewModelProvider.Factory {
  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    if (modelClass.isAssignableFrom(DocumentsHubViewModel::class.java)) {
      return DocumentsHubViewModel(repository, useCases) as T
    }
    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
  }
}
