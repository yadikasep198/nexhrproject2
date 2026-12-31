package com.example.feature.regulatory.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.NexRole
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RegulatoryUiState(
  val isLoading: Boolean = false,
  val context: RegulatoryContext =
    RegulatoryContext(
      tenantId = "",
      companyName = "",
      actorId = "",
      actorName = "",
      role = NexRole.EMPLOYEE,
      permissions = emptySet(),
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

private data class RegulatoryRefreshResults(
  val sources: Result<List<RegulatorySourceRecord>>,
  val changes: Result<List<RegulatoryChangeEvent>>,
  val analyses: Result<List<RegulatoryAnalysisRecord>>,
  val impacts: Result<List<RegulatoryImpactAssessment>>,
  val actions: Result<List<RegulatoryActionItem>>,
  val notifications: Result<List<RegulatoryNotificationItem>>,
  val audits: Result<List<RegulatoryAuditEntry>>,
)

class RegulatoryViewModel(
  private val repository: RegulatoryRepository,
  private val analysisService: RegulatoryAnalysisService = UnavailableBackendAnalysisService(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(RegulatoryUiState())
  val uiState: StateFlow<RegulatoryUiState> = _uiState.asStateFlow()
  private var refreshJob: Job? = null

  fun setContext(context: RegulatoryContext) {
    val previous = _uiState.value.context
    val securityBoundaryChanged =
      previous.tenantId != context.tenantId ||
        previous.actorId != context.actorId ||
        previous.role != context.role ||
        previous.permissions != context.permissions
    if (securityBoundaryChanged) {
      refreshJob?.cancel()
      _uiState.update {
        it.copy(
          context = context,
          isLoading = false,
          metrics = null,
          sources = emptyList(),
          changeEvents = emptyList(),
          analyses = emptyList(),
          impacts = emptyList(),
          actions = emptyList(),
          notifications = emptyList(),
          auditLogs = emptyList(),
          accessDeniedMessage = null,
          feedbackMessage = null,
        )
      }
    } else {
      _uiState.update { it.copy(context = context, accessDeniedMessage = null) }
    }
    refreshAll()
  }

  fun refreshAll() {
    val ctx = _uiState.value.context
    if (!ctx.canAccessInternalHub || ctx.tenantId.isBlank()) {
      refreshJob?.cancel()
      _uiState.update {
        it.copy(
          isLoading = false,
          accessDeniedMessage = "Sesi tenant atau izin Regulatory tidak tersedia. Silakan masuk kembali atau hubungi administrator perusahaan.",
          sources = emptyList(),
          impacts = emptyList(),
          actions = emptyList(),
          analyses = emptyList(),
          changeEvents = emptyList(),
          notifications = emptyList(),
          auditLogs = emptyList(),
          metrics = null,
        )
      }
      return
    }
    refreshJob?.cancel()
    refreshJob = viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, accessDeniedMessage = null) }
      val results = coroutineScope {
        val sources = async { repository.loadSources(ctx, _uiState.value.selectedCategory) }
        val changes = async { repository.loadChangeEvents(ctx) }
        val analyses = async { repository.loadAnalyses(ctx) }
        val impacts = async { repository.loadImpacts(ctx) }
        val actions = async { repository.loadActions(ctx) }
        val notifications = async { repository.loadNotifications(ctx) }
        val audits = async { repository.loadAuditLogs(ctx) }
        RegulatoryRefreshResults(
          sources = sources.await(),
          changes = changes.await(),
          analyses = analyses.await(),
          impacts = impacts.await(),
          actions = actions.await(),
          notifications = notifications.await(),
          audits = audits.await(),
        )
      }
      val sources = results.sources.getOrDefault(emptyList())
      val changes = results.changes.getOrDefault(emptyList())
      val analyses = results.analyses.getOrDefault(emptyList())
      val impacts = results.impacts.getOrDefault(emptyList())
      val actions = results.actions.getOrDefault(emptyList())
      val notifications = results.notifications.getOrDefault(emptyList())
      val audits = results.audits.getOrDefault(emptyList())
      val today = java.time.LocalDate.now().toString()
      val metrics = RegulatoryDashboardMetrics(
        totalRegistered = sources.size,
        verifiedCount = sources.count { it.verificationStatus == VerificationStatus.VERIFIED },
        pendingVerificationCount = sources.count { it.verificationStatus == VerificationStatus.PENDING_VERIFICATION || it.verificationStatus == VerificationStatus.NEEDS_REVERIFICATION },
        recentlyChangedCount = changes.size,
        requiringReviewCount = impacts.count { it.status == ImpactReviewStatus.BELUM_DINILAI || it.status == ImpactReviewStatus.PERLU_DITINJAU },
        openActionsCount = actions.count { !it.isApproved },
        completedReviewsCount = impacts.count { it.status == ImpactReviewStatus.SELESAI_DIVERIFIKASI },
        upcomingEffectiveCount = sources.count { it.effectiveDateIso >= today },
        isPreviewData = false,
      )
      val firstFailure = listOf(results.sources, results.changes, results.analyses, results.impacts, results.actions, results.notifications, results.audits).firstNotNullOfOrNull { it.exceptionOrNull()?.message }
      _uiState.update {
        it.copy(
          isLoading = false,
          metrics = metrics,
          sources = sources,
          changeEvents = changes,
          analyses = analyses,
          impacts = impacts,
          actions = actions,
          notifications = notifications,
          auditLogs = audits,
          feedbackMessage = firstFailure,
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
