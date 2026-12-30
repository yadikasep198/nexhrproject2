package com.example.feature.manager.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.manager.core.data.PreviewManagerRepository
import com.example.feature.manager.core.domain.DecideManagerApprovalUseCase
import com.example.feature.manager.core.domain.DepartmentKPI
import com.example.feature.manager.core.domain.DepartmentMember
import com.example.feature.manager.core.domain.DepartmentMetric
import com.example.feature.manager.core.domain.DepartmentObjective
import com.example.feature.manager.core.domain.DepartmentStructure
import com.example.feature.manager.core.domain.GetManagerDashboardUseCase
import com.example.feature.manager.core.domain.GoalAlignmentLevel
import com.example.feature.manager.core.domain.HeadcountRequisition
import com.example.feature.manager.core.domain.ManagerApproval
import com.example.feature.manager.core.domain.ManagerContext
import com.example.feature.manager.core.domain.ManagerDashboard
import com.example.feature.manager.core.domain.ManagerRepository
import com.example.feature.manager.core.domain.PerformanceReview
import com.example.feature.manager.core.domain.RequisitionPriority
import com.example.feature.manager.core.domain.StaffingGap
import com.example.feature.manager.core.domain.SubmitRequisitionUseCase
import com.example.feature.manager.core.domain.WorkforceForecast
import com.example.feature.manager.core.domain.WorkforcePlan
import com.example.feature.supervisor.core.domain.ApprovalActionType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ManagerUiState(
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
  val context: ManagerContext =
    ManagerContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      managerEmployeeId = "emp-mgr-rendra",
      managerName = "Rendra Wijaya",
      companyName = "PT Nusantara Digital Grup",
      departmentId = "dept-product-design",
      departmentName = "Produk & Desain",
    ),
  val selectedPeriod: String = "Q4 2026 (Okt–Des)",
  val dashboard: ManagerDashboard? = null,
  // Organization
  val structure: DepartmentStructure? = null,
  val members: List<DepartmentMember> = emptyList(),
  val memberTotalCount: Int = 0,
  val memberHasMore: Boolean = false,
  val memberQuery: String = "",
  val memberTeamFilter: String? = null,
  val memberBranchFilter: String? = null,
  val memberPage: Int = 0,
  val availableTeams: List<String> = emptyList(),
  val availableBranches: List<String> = emptyList(),
  val selectedMember: DepartmentMember? = null,
  // Performance
  val kpis: List<DepartmentKPI> = emptyList(),
  val objectives: List<DepartmentObjective> = emptyList(),
  val reviews: List<PerformanceReview> = emptyList(),
  val selectedObjective: DepartmentObjective? = null,
  val selectedReview: PerformanceReview? = null,
  // Workforce & Planning
  val workforcePlan: WorkforcePlan? = null,
  val staffingGaps: List<StaffingGap> = emptyList(),
  val requisitions: List<HeadcountRequisition> = emptyList(),
  val metrics: List<DepartmentMetric> = emptyList(),
  val forecast: WorkforceForecast? = null,
  // Analytics filters
  val analyticsTeamFilter: String? = null,
  val analyticsBranchFilter: String? = null,
  val analyticsPositionFilter: String? = null,
  // Shared Approvals
  val approvals: List<ManagerApproval> = emptyList(),
  val selectedApproval: ManagerApproval? = null,
  val feedbackMessage: String? = null,
)

class ManagerViewModel(
  private val repository: ManagerRepository = PreviewManagerRepository(),
  initialContext: ManagerContext = ManagerUiState().context,
  private val debounceMillis: Long = 200L,
) : ViewModel() {

  private val getDashboardUseCase = GetManagerDashboardUseCase(repository)
  private val submitRequisitionUseCase = SubmitRequisitionUseCase(repository)
  private val decideApprovalUseCase = DecideManagerApprovalUseCase(repository)

  private val _uiState = MutableStateFlow(ManagerUiState(context = initialContext))
  val uiState: StateFlow<ManagerUiState> = _uiState.asStateFlow()

  private var searchJob: Job? = null

  init {
    refreshAll()
  }

  fun refreshAll() {
    val ctx = _uiState.value.context
    val period = _uiState.value.selectedPeriod
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val dashRes = getDashboardUseCase(ctx, period)
      if (dashRes.isFailure) {
        _uiState.update {
          it.copy(isLoading = false, errorMessage = dashRes.exceptionOrNull()?.localizedMessage ?: "Gagal memuat dashboard manager.")
        }
        return@launch
      }
      val structRes = repository.getStructure(ctx).getOrNull()
      val memberRes = repository.searchMembers(ctx, _uiState.value.memberQuery, _uiState.value.memberTeamFilter, _uiState.value.memberBranchFilter, 0, 10).getOrNull()
      val kpiRes = repository.getKpis(ctx).getOrDefault(emptyList())
      val objRes = repository.getObjectives(ctx).getOrDefault(emptyList())
      val revRes = repository.getReviews(ctx).getOrDefault(emptyList())
      val planRes = repository.getWorkforcePlan(ctx).getOrNull()
      val gapsRes = repository.getStaffingGaps(ctx).getOrDefault(emptyList())
      val reqRes = repository.getRequisitions(ctx).getOrDefault(emptyList())
      val metricsRes = repository.getMetrics(ctx, period).getOrDefault(emptyList())
      val forecastRes = repository.getForecast(ctx).getOrNull()
      val aprRes = repository.getApprovals(ctx).getOrDefault(emptyList())

      _uiState.update {
        it.copy(
          isLoading = false,
          dashboard = dashRes.getOrNull(),
          structure = structRes,
          members = memberRes?.items.orEmpty(),
          memberTotalCount = memberRes?.totalCount ?: 0,
          memberHasMore = memberRes?.hasMore ?: false,
          availableTeams = memberRes?.availableTeams.orEmpty(),
          availableBranches = memberRes?.availableBranches.orEmpty(),
          kpis = kpiRes,
          objectives = objRes,
          reviews = revRes,
          workforcePlan = planRes,
          staffingGaps = gapsRes,
          requisitions = reqRes,
          metrics = metricsRes,
          forecast = forecastRes,
          approvals = aprRes,
        )
      }
    }
  }

  fun onSelectPeriod(period: String) {
    _uiState.update { it.copy(selectedPeriod = period) }
    refreshAll()
  }

  // Organization member search & filters
  fun onMemberQueryChange(query: String) {
    _uiState.update { it.copy(memberQuery = query) }
    searchJob?.cancel()
    searchJob = viewModelScope.launch {
      if (debounceMillis > 0) delay(debounceMillis)
      reloadMembers(0)
    }
  }

  fun onMemberTeamFilter(team: String?) {
    _uiState.update { it.copy(memberTeamFilter = team) }
    viewModelScope.launch { reloadMembers(0) }
  }

  fun onMemberBranchFilter(branch: String?) {
    _uiState.update { it.copy(memberBranchFilter = branch) }
    viewModelScope.launch { reloadMembers(0) }
  }

  fun loadMoreMembers() {
    if (!_uiState.value.memberHasMore) return
    viewModelScope.launch { reloadMembers(_uiState.value.memberPage + 1) }
  }

  private suspend fun reloadMembers(page: Int) {
    val s = _uiState.value
    repository.searchMembers(s.context, s.memberQuery, s.memberTeamFilter, s.memberBranchFilter, page, 10)
      .onSuccess { res ->
        _uiState.update {
          it.copy(
            members = res.items,
            memberTotalCount = res.totalCount,
            memberHasMore = res.hasMore,
            memberPage = page,
            availableTeams = res.availableTeams,
            availableBranches = res.availableBranches,
          )
        }
      }
  }

  fun selectMember(member: DepartmentMember?) = _uiState.update { it.copy(selectedMember = member) }

  // Performance
  fun selectObjective(obj: DepartmentObjective?) = _uiState.update { it.copy(selectedObjective = obj) }

  fun updateKeyResult(objectiveId: String, krId: String, newValue: Double, note: String) {
    val ctx = _uiState.value.context
    viewModelScope.launch {
      repository.updateObjectiveKeyResult(ctx, objectiveId, krId, newValue, note)
        .onSuccess { updated ->
          _uiState.update { s ->
            s.copy(
              objectives = s.objectives.map { if (it.id == updated.id) updated else it },
              selectedObjective = updated,
              feedbackMessage = "Progress Key Result diperbarui di pratinjau lokal (wajib validasi server saat live).",
            )
          }
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun createObjective(title: String, ownerName: String, alignment: GoalAlignmentLevel, indicatorNote: String, onSuccess: () -> Unit) {
    val ctx = _uiState.value.context
    val period = _uiState.value.selectedPeriod
    viewModelScope.launch {
      repository.createObjective(ctx, title, ownerName, period, alignment, indicatorNote)
        .onSuccess { created ->
          _uiState.update { s ->
            s.copy(
              objectives = listOf(created) + s.objectives,
              feedbackMessage = "Target departemen dibuat (pratinjau lokal — audit trail tercatat saat live).",
            )
          }
          onSuccess()
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun selectReview(review: PerformanceReview?) = _uiState.update { it.copy(selectedReview = review) }

  fun submitManagerReview(reviewId: String, assessmentNote: String, feedbackSummary: String) {
    viewModelScope.launch {
      repository.submitManagerReview(_uiState.value.context, reviewId, assessmentNote, feedbackSummary)
        .onSuccess { updated ->
          _uiState.update { s ->
            s.copy(
              reviews = s.reviews.map { if (it.id == updated.id) updated else it },
              selectedReview = updated,
              feedbackMessage = "Penilaian Manager disimpan (pratinjau lokal — menunggu kalibrasi HR).",
            )
          }
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  // Workforce Planning & Requisition
  fun createRequisition(
    positionTitle: String,
    requestedCount: Int,
    justification: String,
    priority: RequisitionPriority,
    targetDate: String,
    onSuccess: () -> Unit,
  ) {
    viewModelScope.launch {
      submitRequisitionUseCase(_uiState.value.context, positionTitle, requestedCount, justification, priority, targetDate)
        .onSuccess { created ->
          val dash = getDashboardUseCase(_uiState.value.context, _uiState.value.selectedPeriod).getOrNull()
          _uiState.update { s ->
            s.copy(
              requisitions = listOf(created) + s.requisitions,
              dashboard = dash ?: s.dashboard,
              feedbackMessage = "Usulan requisition diajukan (pratinjau lokal — pemenuhan tetap melalui HR).",
            )
          }
          onSuccess()
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  // Analytics Filters
  fun onAnalyticsTeamFilter(team: String?) = _uiState.update { it.copy(analyticsTeamFilter = team) }
  fun onAnalyticsBranchFilter(branch: String?) = _uiState.update { it.copy(analyticsBranchFilter = branch) }
  fun onAnalyticsPositionFilter(pos: String?) = _uiState.update { it.copy(analyticsPositionFilter = pos) }

  // Approvals
  fun selectApproval(approval: ManagerApproval?) = _uiState.update { it.copy(selectedApproval = approval) }

  fun decideApproval(approvalId: String, action: ApprovalActionType, note: String) {
    val ctx = _uiState.value.context
    viewModelScope.launch {
      decideApprovalUseCase(ctx, approvalId, action, note)
        .onSuccess { updated ->
          val dash = getDashboardUseCase(ctx, _uiState.value.selectedPeriod).getOrNull()
          _uiState.update { s ->
            s.copy(
              approvals = s.approvals.map { if (it.id == updated.id) updated else it },
              selectedApproval = updated,
              dashboard = dash ?: s.dashboard,
              feedbackMessage = "Status diubah ke ${updated.status.label} (pratinjau lokal — wajib RPC Supabase saat live).",
            )
          }
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun showFeedback(msg: String) = _uiState.update { it.copy(feedbackMessage = msg) }
  fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null) }
}
