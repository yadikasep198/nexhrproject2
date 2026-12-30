package com.example.feature.regulatory.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.NexRole
import com.example.feature.regulatory.core.data.PreviewRegulatoryRepository
import com.example.feature.regulatory.core.domain.ImpactReviewStatus
import com.example.feature.regulatory.core.domain.RegulatoryActionItem
import com.example.feature.regulatory.core.domain.RegulatoryAnalysisRecord
import com.example.feature.regulatory.core.domain.RegulatoryAnalysisService
import com.example.feature.regulatory.core.domain.RegulatoryAuditEntry
import com.example.feature.regulatory.core.domain.RegulatoryCategory
import com.example.feature.regulatory.core.domain.RegulatoryChangeEvent
import com.example.feature.regulatory.core.domain.RegulatoryContext
import com.example.feature.regulatory.core.domain.RegulatoryDashboardMetrics
import com.example.feature.regulatory.core.domain.RegulatoryImpactAssessment
import com.example.feature.regulatory.core.domain.RegulatoryNotificationItem
import com.example.feature.regulatory.core.domain.RegulatoryRepository
import com.example.feature.regulatory.core.domain.RegulatorySourceRecord
import com.example.feature.regulatory.core.domain.UnavailableBackendAnalysisService
import com.example.feature.regulatory.core.domain.VerificationStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RegulatoryUiState(
  val isLoading: Boolean = false,
  val context: RegulatoryContext =
    RegulatoryContext(
      tenantId = "tenant-nex-demo",
      companyName = "PT NexHR Nusantara",
      actorId = "usr-hr-01",
      actorName = "Ratna Dewi",
      role = NexRole.HR_MANAGER,
    ),
  val metrics: RegulatoryDashboardMetrics? = null,
  val sources: List<RegulatorySourceRecord> = emptyList(),
  val selectedCategory: RegulatoryCategory? = null,
  val changeEvents: List<RegulatoryChangeEvent> = emptyList(),
  val analyses: List<RegulatoryAnalysisRecord> = emptyList(),
  val impacts: List<RegulatoryImpactAssessment> = emptyList(),
  val actions: List<RegulatoryActionItem> = emptyList(),
  val notifications: List<RegulatoryNotificationItem> = emptyList(),
  val auditLogs: List<RegulatoryAuditEntry> = emptyList(),
  val accessDeniedMessage: String? = null,
  val feedbackMessage: String? = null,
)

class RegulatoryViewModel(
  private val repository: RegulatoryRepository = PreviewRegulatoryRepository(),
  private val analysisService: RegulatoryAnalysisService = UnavailableBackendAnalysisService(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(RegulatoryUiState())
  val uiState: StateFlow<RegulatoryUiState> = _uiState.asStateFlow()

  fun setContext(context: RegulatoryContext) {
    _uiState.update { it.copy(context = context, accessDeniedMessage = null) }
    refreshAll()
  }

  fun refreshAll() {
    val ctx = _uiState.value.context
    if (!ctx.canAccessInternalHub) {
      _uiState.update {
        it.copy(
          isLoading = false,
          accessDeniedMessage = "Penilaian regulasi internal hanya untuk peran berwenang. Karyawan hanya melihat pengumuman kebijakan resmi perusahaan di Kotak Masuk.",
          sources = emptyList(),
          impacts = emptyList(),
          actions = emptyList(),
          analyses = emptyList(),
          metrics = null,
        )
      }
      return
    }
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, accessDeniedMessage = null) }
      val metrics = repository.loadDashboardMetrics(ctx).getOrNull()
      val sources = repository.loadSources(ctx, _uiState.value.selectedCategory).getOrDefault(emptyList())
      val changes = repository.loadChangeEvents(ctx).getOrDefault(emptyList())
      val analyses = repository.loadAnalyses(ctx).getOrDefault(emptyList())
      val impacts = repository.loadImpacts(ctx).getOrDefault(emptyList())
      val actions = repository.loadActions(ctx).getOrDefault(emptyList())
      val notifs = repository.loadNotifications(ctx).getOrDefault(emptyList())
      val audits = repository.loadAuditLogs(ctx).getOrDefault(emptyList())
      _uiState.update {
        it.copy(
          isLoading = false,
          metrics = metrics,
          sources = sources,
          changeEvents = changes,
          analyses = analyses,
          impacts = impacts,
          actions = actions,
          notifications = notifs,
          auditLogs = audits,
        )
      }
    }
  }

  fun registerManualSource(
    number: String,
    title: String,
    institution: String,
    category: RegulatoryCategory,
    effectiveDateIso: String,
    url: String?,
    docRef: String,
  ) {
    viewModelScope.launch {
      repository.registerManualSource(_uiState.value.context, number, title, institution, category, effectiveDateIso, url, docRef)
        .onSuccess {
          showFeedback("Sumber ${it.regulationNumber} didaftarkan manual.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mendaftarkan sumber.") }
    }
  }

  fun verifySource(sourceId: String, targetStatus: VerificationStatus) {
    viewModelScope.launch {
      repository.verifySource(_uiState.value.context, sourceId, targetStatus)
        .onSuccess {
          showFeedback("${it.regulationNumber} ditandai ${it.verificationStatus.label}.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal memverifikasi sumber.") }
    }
  }

  fun requestAiAnalysis(source: RegulatorySourceRecord) {
    viewModelScope.launch {
      analysisService.requestPreliminaryAnalysis(_uiState.value.context, source)
        .onFailure { showFeedback(it.message ?: "Layanan AI server-side belum aktif (BLOCKED).") }
    }
  }

  fun updateImpactStatus(impactId: String, status: ImpactReviewStatus) {
    viewModelScope.launch {
      repository.updateImpactStatus(_uiState.value.context, impactId, status)
        .onSuccess {
          showFeedback("Status dampak diperbarui ke ${it.status.label}.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal memperbarui status dampak.") }
    }
  }

  fun toggleChecklist(actionId: String, index: Int) {
    viewModelScope.launch {
      repository.toggleActionChecklist(_uiState.value.context, actionId, index)
        .onSuccess { refreshAll() }
        .onFailure { showFeedback(it.message ?: "Gagal mengubah checklist.") }
    }
  }

  fun addComment(actionId: String, body: String) {
    viewModelScope.launch {
      repository.addActionComment(_uiState.value.context, actionId, body)
        .onSuccess {
          showFeedback("Komentar review ditambahkan.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal menambahkan komentar.") }
    }
  }

  fun approveAction(actionId: String) {
    viewModelScope.launch {
      repository.approveAction(_uiState.value.context, actionId)
        .onSuccess {
          showFeedback("Aksi ${it.regulationNumber} disetujui internal.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Persetujuan memerlukan izin khusus.") }
    }
  }

  fun showFeedback(msg: String) {
    _uiState.update { it.copy(feedbackMessage = msg) }
  }

  fun clearFeedback() {
    _uiState.update { it.copy(feedbackMessage = null) }
  }
}
