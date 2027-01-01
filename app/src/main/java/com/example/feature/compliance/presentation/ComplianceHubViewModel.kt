package com.example.feature.compliance.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.compliance.AuditSeverity
import com.example.feature.compliance.AuditStatus
import com.example.feature.compliance.CapaStatus
import com.example.feature.compliance.ComplianceCapaItem
import com.example.feature.compliance.ComplianceDomainCategory
import com.example.feature.compliance.ComplianceFilter
import com.example.feature.compliance.ComplianceHubSnapshot
import com.example.feature.compliance.ComplianceObligationItem
import com.example.feature.compliance.ComplianceObligationStatus
import com.example.feature.compliance.ComplianceRecurrence
import com.example.feature.compliance.ComplianceReportType
import com.example.feature.compliance.ComplianceRoleGuard
import com.example.feature.compliance.ComplianceSyncState
import com.example.feature.compliance.ComplianceTenantSettings
import com.example.feature.compliance.PolicyAudienceScope
import com.example.feature.compliance.PolicyCategory
import com.example.feature.compliance.PolicyVersionStatus
import com.example.feature.compliance.domain.ComplianceExportResult
import com.example.feature.compliance.domain.ComplianceReportExporter
import com.example.feature.compliance.domain.ComplianceReportPayload
import com.example.feature.compliance.domain.ComplianceRepository
import com.example.feature.compliance.domain.ComplianceUseCasesBundle
import com.example.feature.compliance.domain.ExportFormat
import com.example.feature.compliance.domain.SignedComplianceUrlResult
import java.io.File
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ComplianceHubUiState(
  val snapshot: ComplianceHubSnapshot = ComplianceHubSnapshot(),
  val syncState: ComplianceSyncState = ComplianceSyncState.Idle,
  val realtimeState: RealtimeConnectionState = RealtimeConnectionState.DISCONNECTED,
  val lastSyncedAtEpochMs: Long? = null,
  val isStale: Boolean = false,
  val activeFilter: ComplianceFilter = ComplianceFilter(),
  val activeTenantId: String = "",
)

sealed interface ComplianceUiEvent {
  data class Feedback(val message: String, val isError: Boolean = false) : ComplianceUiEvent
  data class SignedUrlReady(val result: SignedComplianceUrlResult, val purpose: String) : ComplianceUiEvent
  data class ReportExportReady(val export: ComplianceExportResult) : ComplianceUiEvent
}

class ComplianceHubViewModel(
  private val repository: ComplianceRepository,
  val useCases: ComplianceUseCasesBundle = ComplianceUseCasesBundle(),
  private val reportWriter: (ComplianceReportPayload, String, ExportFormat, File) -> Result<ComplianceExportResult> =
    { payload, companyName, format, outDir ->
      ComplianceReportExporter.exportToDirectory(outDir, payload, companyName, format)
    },
) : ViewModel() {
  private val _uiState = MutableStateFlow(ComplianceHubUiState())
  val uiState: StateFlow<ComplianceHubUiState> = _uiState.asStateFlow()

  private val _events = MutableSharedFlow<ComplianceUiEvent>(extraBufferCapacity = 16)
  val events: SharedFlow<ComplianceUiEvent> = _events.asSharedFlow()

  @Volatile private var activeActor: AttendanceActorContext? = null

  init {
    viewModelScope.launch {
      repository.snapshot.collect { raw ->
        val actor = activeActor
        val safe = if (actor != null) {
          ComplianceRoleGuard.redactSnapshot(
            role = actor.role,
            actorEmployeeId = actor.employeeId,
            actorDepartmentId = actor.departmentId,
            actorBranchId = actor.branchId,
            snapshot = raw,
          )
        } else {
          raw
        }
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
      _uiState.value = ComplianceHubUiState(activeTenantId = actor.tenantId)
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
      if (res.isFailure) emitError(res.exceptionOrNull()?.message ?: "Gagal memuat data Kepatuhan HR.")
    }
  }

  fun applyFilter(actor: AttendanceActorContext, filter: ComplianceFilter) {
    activeActor = actor
    _uiState.update { it.copy(activeFilter = filter) }
    viewModelScope.launch {
      val res = repository.refresh(actor, filter, forceRefresh = true)
      if (res.isFailure) emitError(res.exceptionOrNull()?.message ?: "Gagal memfilter kewajiban kepatuhan.")
    }
  }

  fun saveSettings(actor: AttendanceActorContext, settings: ComplianceTenantSettings) {
    val valid = useCases.validateSettings(settings)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Pengaturan kepatuhan tidak valid.")
      return
    }
    viewModelScope.launch {
      handleResult(repository.upsertSettings(actor, valid.getOrThrow()), "Pengaturan Kepatuhan HR berhasil disimpan.")
    }
  }

  fun upsertObligation(
    actor: AttendanceActorContext,
    obligationId: String?,
    code: String,
    title: String,
    description: String,
    domainCategory: ComplianceDomainCategory,
    legalSourceRef: String,
    scopeType: String,
    departmentId: String?,
    branchId: String?,
    assignedEmployeeId: String?,
    recurrence: ComplianceRecurrence,
    dueDate: String,
    reminderDaysBefore: Int,
    severity: String,
  ) {
    if (code.trim().length < 2 || title.trim().length < 3 || dueDate.trim().length < 8) {
      emitError("Kode, judul kewajiban, dan tanggal jatuh tempo wajib diisi.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.upsertObligation(
          actor, obligationId, code, title, description, domainCategory, legalSourceRef,
          scopeType, departmentId, branchId, assignedEmployeeId, recurrence, dueDate,
          reminderDaysBefore, severity,
        ),
        "Kewajiban kepatuhan berhasil disimpan.",
      )
    }
  }

  fun updateObligationStatus(
    actor: AttendanceActorContext,
    obligation: ComplianceObligationItem,
    targetStatus: ComplianceObligationStatus,
    notes: String,
  ) {
    val perms = _uiState.value.snapshot.permissions
    val check = useCases.validateObligationTransition(
      targetStatus = targetStatus,
      assignedEmployeeId = obligation.assignedEmployeeId,
      actorEmployeeId = actor.employeeId,
      canVerify = perms.canVerifyObligations,
    )
    if (check.isFailure) {
      emitError(check.exceptionOrNull()?.message ?: "Perubahan status kewajiban ditolak.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.updateObligationStatus(actor, obligation.id, targetStatus, notes),
        "Status kewajiban diperbarui menjadi ${targetStatus.label}.",
      )
    }
  }

  fun requestEvidenceUploadUrl(
    actor: AttendanceActorContext,
    entityType: String,
    entityId: String,
    title: String,
    filename: String,
    mimeType: String,
    sizeBytes: Long,
  ) {
    val maxBytes = _uiState.value.snapshot.settings.maxEvidenceSizeBytes
    val valid = useCases.validateEvidence(filename, mimeType, sizeBytes, maxBytes)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Metadata bukti kepatuhan tidak valid.")
      return
    }
    if (title.trim().length < 3) {
      emitError("Judul bukti minimal 3 karakter.")
      return
    }
    viewModelScope.launch {
      val res = repository.requestEvidenceUploadUrl(actor, entityType, entityId, title, filename, mimeType, sizeBytes)
      if (res.isSuccess) {
        val url = res.getOrThrow()
        _events.tryEmit(ComplianceUiEvent.SignedUrlReady(url, "UPLOAD BUKTI"))
        _events.tryEmit(ComplianceUiEvent.Feedback("Signed upload URL bukti siap (TTL ${url.ttlSeconds} detik).", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal menyiapkan tautan unggah bukti.")
      }
    }
  }

  fun requestEvidenceDownloadUrl(actor: AttendanceActorContext, evidenceId: String) {
    viewModelScope.launch {
      val res = repository.requestEvidenceDownloadUrl(actor, evidenceId)
      if (res.isSuccess) {
        val url = res.getOrThrow()
        _events.tryEmit(ComplianceUiEvent.SignedUrlReady(url, "UNDUH BUKTI"))
        _events.tryEmit(ComplianceUiEvent.Feedback("Akses bukti dicatat di audit log (TTL ${url.ttlSeconds} detik).", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal membuat tautan unduh bukti privat.")
      }
    }
  }

  fun upsertPolicy(
    actor: AttendanceActorContext,
    policyId: String?,
    policyCode: String,
    title: String,
    category: PolicyCategory,
    audienceScope: PolicyAudienceScope,
    departmentId: String?,
    branchId: String?,
    requiresAcknowledgment: Boolean,
    reviewCycleMonths: Int,
    summary: String,
    contentBody: String,
    changeNotes: String,
    effectiveDate: String,
    expirationDate: String?,
  ) {
    if (policyCode.trim().length < 2 || title.trim().length < 3 || contentBody.trim().length < 10) {
      emitError("Kode, judul, dan isi kebijakan minimal wajib diisi lengkap.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.upsertPolicy(
          actor, policyId, policyCode, title, category, audienceScope, departmentId, branchId,
          requiresAcknowledgment, reviewCycleMonths, summary, contentBody, changeNotes,
          effectiveDate, expirationDate,
        ),
        "Draf versi kebijakan HR berhasil disimpan.",
      )
    }
  }

  fun publishPolicyVersion(actor: AttendanceActorContext, versionId: String, targetStatus: PolicyVersionStatus) {
    viewModelScope.launch {
      handleResult(
        repository.publishPolicyVersion(actor, versionId, targetStatus),
        "Status versi kebijakan diperbarui menjadi ${targetStatus.label}.",
      )
    }
  }

  fun acknowledgePolicyVersion(actor: AttendanceActorContext, versionId: String, note: String = "") {
    viewModelScope.launch {
      handleResult(
        repository.acknowledgePolicyVersion(actor, versionId, note),
        "Persetujuan kebijakan Anda berhasil dicatat (immutable).",
      )
    }
  }

  fun registerRegulatoryChange(
    actor: AttendanceActorContext,
    regulationNumber: String,
    title: String,
    issuingInstitution: String,
    category: String,
    publicationDate: String?,
    effectiveDate: String?,
    changeSummary: String,
    affectedProcess: String,
    targetModule: String,
    impactNote: String,
    recommendedAction: String,
    dueDate: String?,
  ) {
    if (regulationNumber.trim().length < 3 || title.trim().length < 3 || issuingInstitution.trim().length < 2) {
      emitError("Nomor regulasi, judul, dan instansi penerbit wajib diisi.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.registerRegulatoryChange(
          actor, regulationNumber, title, issuingInstitution, category, publicationDate,
          effectiveDate, changeSummary, affectedProcess, targetModule, impactNote,
          recommendedAction, dueDate,
        ),
        "Perubahan regulasi & penilaian dampak dicatat (mode MANUAL_ONLY).",
      )
    }
  }

  fun updateRegulatoryImpact(
    actor: AttendanceActorContext,
    impactId: String,
    status: String,
    reviewNote: String,
    recommendedAction: String,
  ) {
    viewModelScope.launch {
      handleResult(
        repository.updateRegulatoryImpact(actor, impactId, status, reviewNote, recommendedAction),
        "Status tinjauan dampak regulasi diperbarui.",
      )
    }
  }

  fun upsertAudit(
    actor: AttendanceActorContext,
    auditId: String?,
    auditCode: String,
    title: String,
    auditType: String,
    scopeSummary: String,
    departmentId: String?,
    branchId: String?,
    scheduledDate: String,
    status: AuditStatus,
    summaryNotes: String,
  ) {
    if (auditCode.trim().length < 2 || title.trim().length < 3 || scheduledDate.trim().length < 8) {
      emitError("Kode audit, judul audit, dan tanggal jadwal wajib diisi.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.upsertAudit(
          actor, auditId, auditCode, title, auditType, scopeSummary,
          departmentId, branchId, scheduledDate, status, summaryNotes,
        ),
        "Data audit kepatuhan berhasil disimpan.",
      )
    }
  }

  fun createFindingAndCapa(
    actor: AttendanceActorContext,
    auditId: String,
    title: String,
    description: String,
    severity: AuditSeverity,
    ownerEmployeeId: String?,
    dueDate: String?,
    capaTitle: String,
    capaActionPlan: String,
  ) {
    if (title.trim().length < 3 || capaTitle.trim().length < 3) {
      emitError("Judul temuan dan judul tindakan CAPA wajib diisi.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.createFindingAndCapa(
          actor, auditId, title, description, severity, ownerEmployeeId, dueDate, capaTitle, capaActionPlan,
        ),
        "Temuan audit dan rencana CAPA berhasil dicatat.",
      )
    }
  }

  fun transitionCapa(
    actor: AttendanceActorContext,
    capa: ComplianceCapaItem,
    targetStatus: CapaStatus,
    notes: String,
  ) {
    val perms = _uiState.value.snapshot.permissions
    val check = useCases.validateCapaTransition(
      current = capa.status,
      target = targetStatus,
      assignedEmployeeId = capa.assignedEmployeeId,
      actorEmployeeId = actor.employeeId,
      canClose = perms.isComplianceOfficer || perms.canManageAudits,
    )
    if (check.isFailure) {
      emitError(check.exceptionOrNull()?.message ?: "Transisi status CAPA ditolak.")
      return
    }
    viewModelScope.launch {
      handleResult(
        repository.transitionCapa(actor, capa.id, targetStatus, notes),
        "Status CAPA diperbarui ke ${targetStatus.label}.",
      )
    }
  }

  fun processAlerts(actor: AttendanceActorContext) {
    viewModelScope.launch {
      val res = repository.processAlerts(actor)
      if (res.isSuccess) {
        _events.tryEmit(ComplianceUiEvent.Feedback("Peringatan kepatuhan diproses (${res.getOrThrow()} notifikasi baru).", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal memproses peringatan kepatuhan.")
      }
    }
  }

  fun exportReport(
    actor: AttendanceActorContext,
    reportType: ComplianceReportType,
    format: ExportFormat,
    outputDir: File,
  ) {
    viewModelScope.launch {
      val payloadRes = repository.fetchAuthorizedReport(actor, reportType)
      if (payloadRes.isFailure) {
        emitError(payloadRes.exceptionOrNull()?.message ?: "Gagal mengambil data laporan kepatuhan.")
        return@launch
      }
      val exportRes = reportWriter(payloadRes.getOrThrow(), actor.companyName, format, outputDir)
      if (exportRes.isSuccess) {
        val out = exportRes.getOrThrow()
        _events.tryEmit(ComplianceUiEvent.ReportExportReady(out))
        _events.tryEmit(ComplianceUiEvent.Feedback("Laporan ${format.name} dibuat: ${out.fileName} (${out.rowCount} baris).", false))
      } else {
        emitError(exportRes.exceptionOrNull()?.message ?: "Gagal mengekspor berkas laporan.")
      }
    }
  }

  private fun handleResult(result: Result<Unit>, successMessage: String) {
    if (result.isSuccess) _events.tryEmit(ComplianceUiEvent.Feedback(successMessage, false))
    else emitError(result.exceptionOrNull()?.message ?: "Terjadi kesalahan.")
  }

  private fun emitError(message: String) {
    _events.tryEmit(ComplianceUiEvent.Feedback(message, true))
  }
}

class ComplianceHubViewModelFactory(
  private val repository: ComplianceRepository,
  private val useCases: ComplianceUseCasesBundle = ComplianceUseCasesBundle(),
) : ViewModelProvider.Factory {
  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    if (modelClass.isAssignableFrom(ComplianceHubViewModel::class.java)) {
      return ComplianceHubViewModel(repository, useCases) as T
    }
    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
  }
}
