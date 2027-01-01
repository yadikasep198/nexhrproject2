package com.example.feature.intelligence.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.intelligence.ForecastMethod
import com.example.feature.intelligence.ForecastMetricCode
import com.example.feature.intelligence.InsightActionStatus
import com.example.feature.intelligence.IntelligenceDashboardSnapshot
import com.example.feature.intelligence.IntelligenceExportArtifact
import com.example.feature.intelligence.IntelligenceExportFormat
import com.example.feature.intelligence.IntelligenceFilter
import com.example.feature.intelligence.IntelligenceRoleGuard
import com.example.feature.intelligence.IntelligenceSettings
import com.example.feature.intelligence.IntelligenceSyncState
import com.example.feature.intelligence.domain.IntelligenceReportExporter
import com.example.feature.intelligence.domain.IntelligenceRepository
import com.example.feature.intelligence.domain.IntelligenceUseCases
import java.io.File
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class IntelligenceHubUiState(
  val snapshot: IntelligenceDashboardSnapshot = IntelligenceDashboardSnapshot(),
  val syncState: IntelligenceSyncState = IntelligenceSyncState.Idle,
  val realtimeState: RealtimeConnectionState = RealtimeConnectionState.DISCONNECTED,
  val lastSyncedAtEpochMs: Long? = null,
  val isStale: Boolean = false,
  val activeFilter: IntelligenceFilter = IntelligenceFilter(),
  val activeTenantId: String = "",
)

sealed interface IntelligenceUiEvent {
  data class Feedback(val message: String, val isError: Boolean = false) : IntelligenceUiEvent
  data class ExportReady(val artifact: IntelligenceExportArtifact) : IntelligenceUiEvent
}

class IntelligenceHubViewModel(
  private val repository: IntelligenceRepository,
  val useCases: IntelligenceUseCases = IntelligenceUseCases(),
  private val exporter: (
    outputDir: File,
    snapshot: IntelligenceDashboardSnapshot,
    companyName: String,
    format: IntelligenceExportFormat,
    includeCost: Boolean,
  ) -> Result<IntelligenceExportArtifact> = { outDir, snap, company, fmt, cost ->
    IntelligenceReportExporter.exportToDirectory(outDir, snap, company, fmt, cost, useCases)
  },
) : ViewModel() {
  private val _uiState = MutableStateFlow(IntelligenceHubUiState())
  val uiState: StateFlow<IntelligenceHubUiState> = _uiState.asStateFlow()

  private val _events = MutableSharedFlow<IntelligenceUiEvent>(extraBufferCapacity = 16)
  val events: SharedFlow<IntelligenceUiEvent> = _events.asSharedFlow()

  @Volatile private var activeActor: AttendanceActorContext? = null

  init {
    viewModelScope.launch {
      repository.snapshot.collect { raw ->
        val actor = activeActor
        val safe = if (actor != null) IntelligenceRoleGuard.redactSnapshotForRole(actor.role, raw) else raw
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
      _uiState.value = IntelligenceHubUiState(activeTenantId = actor.tenantId)
    } else if (prevTenant.isBlank()) {
      _uiState.update { it.copy(activeTenantId = actor.tenantId) }
    }
    activeActor = actor
    if (!IntelligenceRoleGuard.canAccessHub(actor.role)) {
      _events.tryEmit(IntelligenceUiEvent.Feedback("Peran Anda tidak memiliki akses ke Intelijen Tenaga Kerja.", true))
      return
    }
    refresh(actor, force = true)
  }

  fun refresh(actor: AttendanceActorContext, force: Boolean = true) {
    activeActor = actor
    val filter = _uiState.value.activeFilter
    viewModelScope.launch {
      val res = repository.refresh(actor, filter, forceRefresh = force)
      if (res.isFailure) {
        emitError(res.exceptionOrNull()?.message ?: "Gagal memuat dasbor intelijen.")
      }
    }
  }

  fun applyFilter(actor: AttendanceActorContext, filter: IntelligenceFilter) {
    val valid = useCases.validateFilter(filter)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Filter tidak valid.")
      return
    }
    val clean = valid.getOrThrow()
    activeActor = actor
    _uiState.update { it.copy(activeFilter = clean) }
    viewModelScope.launch {
      val res = repository.refresh(actor, clean, forceRefresh = true)
      if (res.isFailure) emitError(res.exceptionOrNull()?.message ?: "Gagal menerapkan filter intelijen.")
    }
  }

  fun refreshMonthlySnapshots(actor: AttendanceActorContext, monthsBack: Int = 6) {
    viewModelScope.launch {
      val res = repository.refreshMonthlySnapshots(actor, monthsBack)
      if (res.isSuccess) {
        _events.tryEmit(IntelligenceUiEvent.Feedback("Sinkronisasi ${res.getOrThrow()} snapshot bulanan selesai.", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal menyinkronkan snapshot bulanan.")
      }
    }
  }

  fun runForecast(
    actor: AttendanceActorContext,
    metricCode: ForecastMetricCode,
    horizonMonths: Int,
    method: ForecastMethod,
    departmentId: String?,
    assumptionNote: String,
  ) {
    val valid = useCases.validateForecastRequest(metricCode, horizonMonths, method)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Parameter proyeksi tidak valid.")
      return
    }
    viewModelScope.launch {
      val res = repository.runForecast(actor, metricCode, horizonMonths, method, departmentId, assumptionNote)
      if (res.isSuccess) {
        val sufficient = res.getOrThrow()
        val msg = if (sufficient) {
          "Proyeksi ${metricCode.label} (${horizonMonths} bulan) berhasil dijalankan."
        } else {
          "Histori bulanan belum mencukupi minimal 3 bulan; status ketidakcukupan data dicatat."
        }
        _events.tryEmit(IntelligenceUiEvent.Feedback(msg, !sufficient))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal menjalankan proyeksi.")
      }
    }
  }

  fun saveScenario(
    actor: AttendanceActorContext,
    scenarioName: String,
    planningPeriod: String,
    departmentId: String?,
    additionalHires: Int,
    attritionDeltaPct: Double,
    overtimeReductionPct: Double,
    salaryChangePct: Double,
    note: String,
  ) {
    val valid = useCases.validateScenarioInput(
      scenarioName, planningPeriod, additionalHires, attritionDeltaPct, overtimeReductionPct, salaryChangePct,
    )
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Input skenario simulasi tidak valid.")
      return
    }
    viewModelScope.launch {
      val res = repository.saveScenario(
        actor, scenarioName, planningPeriod, departmentId,
        additionalHires, attritionDeltaPct, overtimeReductionPct, salaryChangePct, note,
      )
      if (res.isSuccess) {
        _events.tryEmit(IntelligenceUiEvent.Feedback("Skenario simulasi terisolasi berhasil disimpan (non-produksi).", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal menyimpan skenario simulasi.")
      }
    }
  }

  fun evaluateRisks(actor: AttendanceActorContext) {
    viewModelScope.launch {
      val res = repository.evaluateRisks(actor)
      if (res.isSuccess) {
        _events.tryEmit(IntelligenceUiEvent.Feedback("Evaluasi risiko selesai (${res.getOrThrow()} indikator diperbarui).", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal mengevaluasi indikator risiko.")
      }
    }
  }

  fun updateInsightAction(
    actor: AttendanceActorContext,
    insightId: String,
    actionStatus: InsightActionStatus,
    assignedEmployeeId: String?,
    actionPlan: String,
    dueDate: String?,
    followUpNote: String,
    resolutionNote: String,
  ) {
    val valid = useCases.validateDecisionAction(actionStatus, assignedEmployeeId, actionPlan, resolutionNote)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Data tindak lanjut keputusan tidak valid.")
      return
    }
    viewModelScope.launch {
      val res = repository.updateInsightAction(
        actor, insightId, actionStatus, assignedEmployeeId, actionPlan, dueDate, followUpNote, resolutionNote,
      )
      if (res.isSuccess) {
        _events.tryEmit(IntelligenceUiEvent.Feedback("Status tindak lanjut keputusan diperbarui: ${actionStatus.label}.", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal memperbarui tindak lanjut keputusan.")
      }
    }
  }

  fun saveSettings(actor: AttendanceActorContext, settings: IntelligenceSettings) {
    val valid = useCases.validateSettings(settings)
    if (valid.isFailure) {
      emitError(valid.exceptionOrNull()?.message ?: "Pengaturan intelijen tidak valid.")
      return
    }
    viewModelScope.launch {
      val res = repository.upsertSettings(actor, valid.getOrThrow())
      if (res.isSuccess) {
        _events.tryEmit(IntelligenceUiEvent.Feedback("Pengaturan ambang intelijen & privasi berhasil disimpan.", false))
      } else {
        emitError(res.exceptionOrNull()?.message ?: "Gagal menyimpan pengaturan intelijen.")
      }
    }
  }

  fun exportDashboard(
    actor: AttendanceActorContext,
    format: IntelligenceExportFormat,
    outputDir: File,
  ) {
    val snap = _uiState.value.snapshot
    val includeCost = IntelligenceRoleGuard.canViewCostAggregate(actor.role) && snap.cost.costAccessGranted
    viewModelScope.launch {
      val exportRes = exporter(outputDir, snap, actor.companyName, format, includeCost)
      if (exportRes.isFailure) {
        emitError(exportRes.exceptionOrNull()?.message ?: "Gagal mengekspor laporan intelijen.")
        return@launch
      }
      val artifact = exportRes.getOrThrow()
      val auditRes = repository.recordExport(actor, artifact)
      _events.tryEmit(IntelligenceUiEvent.ExportReady(artifact))
      val suffix = if (auditRes.isSuccess) " & tercatat di audit" else " (berkas lokal siap; audit tertunda)"
      _events.tryEmit(
        IntelligenceUiEvent.Feedback(
          "Laporan ${format.label} dibuat: ${artifact.fileName} (${artifact.rowCount} metrik)$suffix.",
          false,
        ),
      )
    }
  }

  private fun emitError(message: String) {
    _events.tryEmit(IntelligenceUiEvent.Feedback(message, true))
  }
}

class IntelligenceHubViewModelFactory(
  private val repository: IntelligenceRepository,
  private val useCases: IntelligenceUseCases = IntelligenceUseCases(),
) : ViewModelProvider.Factory {
  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    if (modelClass.isAssignableFrom(IntelligenceHubViewModel::class.java)) {
      return IntelligenceHubViewModel(repository, useCases) as T
    }
    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
  }
}
