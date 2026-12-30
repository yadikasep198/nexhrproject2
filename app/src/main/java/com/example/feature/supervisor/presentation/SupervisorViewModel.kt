package com.example.feature.supervisor.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.supervisor.core.data.PreviewSupervisorRepository
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.supervisor.core.domain.ApprovalCategory
import com.example.feature.supervisor.core.domain.ApprovalItem
import com.example.feature.supervisor.core.domain.OvertimeRequest
import com.example.feature.supervisor.core.domain.ShiftAssignment
import com.example.feature.supervisor.core.domain.SupervisorContext
import com.example.feature.supervisor.core.domain.SupervisorDashboard
import com.example.feature.supervisor.core.domain.SupervisorRepository
import com.example.feature.supervisor.core.domain.TeamAttendanceItem
import com.example.feature.supervisor.core.domain.TeamAttendanceState
import com.example.feature.supervisor.core.domain.TeamMember
import com.example.feature.supervisor.core.domain.TeamReportSummary
import com.example.feature.supervisor.core.domain.TeamSchedule
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class SupervisorUiState(
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
  val context: SupervisorContext =
    SupervisorContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      supervisorEmployeeId = "emp-supervisor-siti",
      supervisorName = "Siti Rahmawati",
      companyName = "PT Nusantara Digital Grup",
      branchId = "wp-jakarta-hq",
      branchName = "Jakarta HQ",
      departmentId = "dept-product-design",
      departmentName = "Produk & Desain",
    ),
  val dashboard: SupervisorDashboard? = null,
  // Team
  val teamMembers: List<TeamMember> = emptyList(),
  val teamTotalCount: Int = 0,
  val teamHasMore: Boolean = false,
  val teamQuery: String = "",
  val teamStatusFilter: TeamAttendanceState? = null,
  val teamShiftFilter: String? = null,
  val teamPage: Int = 0,
  val availableShifts: List<String> = emptyList(),
  val selectedMember: TeamMember? = null,
  // Attendance Monitoring
  val attendanceItems: List<TeamAttendanceItem> = emptyList(),
  val attendanceFilter: TeamAttendanceState? = null,
  val selectedAttendanceItem: TeamAttendanceItem? = null,
  // Schedule & Roster
  val schedules: List<TeamSchedule> = emptyList(),
  val scheduleBranchFilter: String? = null,
  // Approvals
  val approvals: List<ApprovalItem> = emptyList(),
  val approvalCategoryFilter: ApprovalCategory? = null,
  val selectedApproval: ApprovalItem? = null,
  // Overtime & Reports
  val overtimeRequests: List<OvertimeRequest> = emptyList(),
  val reportSummary: TeamReportSummary? = null,
  val feedbackMessage: String? = null,
  val isOfflineCacheBannerVisible: Boolean = true,
  val lastUpdatedLabel: String = "Baru saja • Pratinjau Lokal",
)

class SupervisorViewModel(
  private val repository: SupervisorRepository = PreviewSupervisorRepository(),
  private val initialContext: SupervisorContext = SupervisorUiState().context,
  private val debounceMillis: Long = 200L,
) : ViewModel() {

  private val _uiState = MutableStateFlow(SupervisorUiState(context = initialContext))
  val uiState: StateFlow<SupervisorUiState> = _uiState.asStateFlow()

  private var searchJob: Job? = null

  init {
    refreshAll()
  }

  fun refreshAll() {
    val ctx = _uiState.value.context
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val dashRes = repository.getDashboard(ctx)
      if (dashRes.isFailure) {
        _uiState.update {
          it.copy(isLoading = false, errorMessage = dashRes.exceptionOrNull()?.localizedMessage ?: "Gagal memuat dashboard supervisor.")
        }
        return@launch
      }
      val teamRes = repository.searchTeamMembers(ctx, _uiState.value.teamQuery, _uiState.value.teamStatusFilter, null, _uiState.value.teamShiftFilter, 0, 10).getOrNull()
      val attRes = repository.getTeamAttendance(ctx, _uiState.value.attendanceFilter).getOrDefault(emptyList())
      val schedRes = repository.getSchedules(ctx, _uiState.value.scheduleBranchFilter).getOrDefault(emptyList())
      val aprRes = repository.getApprovals(ctx, _uiState.value.approvalCategoryFilter).getOrDefault(emptyList())
      val otRes = repository.getOvertimeRequests(ctx).getOrDefault(emptyList())
      val repRes = repository.getTeamReport(ctx, "21–27 Des 2026").getOrNull()

      _uiState.update {
        it.copy(
          isLoading = false,
          dashboard = dashRes.getOrNull(),
          teamMembers = teamRes?.items.orEmpty(),
          teamTotalCount = teamRes?.totalCount ?: 0,
          teamHasMore = teamRes?.hasMore ?: false,
          availableShifts = teamRes?.availableShifts.orEmpty(),
          attendanceItems = attRes,
          schedules = schedRes,
          approvals = aprRes,
          overtimeRequests = otRes,
          reportSummary = repRes,
          lastUpdatedLabel = "Baru saja • Pratinjau Lokal",
        )
      }
    }
  }

  // Team search/filter
  fun onTeamQueryChange(query: String) {
    _uiState.update { it.copy(teamQuery = query) }
    searchJob?.cancel()
    searchJob = viewModelScope.launch {
      if (debounceMillis > 0) delay(debounceMillis)
      reloadTeam(0)
    }
  }

  fun onTeamStatusFilter(status: TeamAttendanceState?) {
    _uiState.update { it.copy(teamStatusFilter = status) }
    viewModelScope.launch { reloadTeam(0) }
  }

  fun onTeamShiftFilter(shift: String?) {
    _uiState.update { it.copy(teamShiftFilter = shift) }
    viewModelScope.launch { reloadTeam(0) }
  }

  fun loadMoreTeam() {
    if (!_uiState.value.teamHasMore) return
    viewModelScope.launch { reloadTeam(_uiState.value.teamPage + 1) }
  }

  private suspend fun reloadTeam(page: Int) {
    val s = _uiState.value
    repository.searchTeamMembers(s.context, s.teamQuery, s.teamStatusFilter, null, s.teamShiftFilter, page, 10)
      .onSuccess { res ->
        _uiState.update {
          it.copy(
            teamMembers = res.items,
            teamTotalCount = res.totalCount,
            teamHasMore = res.hasMore,
            teamPage = page,
            availableShifts = res.availableShifts,
          )
        }
      }
  }

  fun selectMember(member: TeamMember?) = _uiState.update { it.copy(selectedMember = member) }

  // Attendance Monitoring
  fun onAttendanceFilter(status: TeamAttendanceState?) {
    _uiState.update { it.copy(attendanceFilter = status) }
    viewModelScope.launch {
      repository.getTeamAttendance(_uiState.value.context, status).onSuccess { list ->
        _uiState.update { it.copy(attendanceItems = list) }
      }
    }
  }

  fun selectAttendanceItem(item: TeamAttendanceItem?) = _uiState.update { it.copy(selectedAttendanceItem = item) }

  // Schedule & Roster
  fun onScheduleBranchFilter(branchId: String?) {
    _uiState.update { it.copy(scheduleBranchFilter = branchId) }
    viewModelScope.launch {
      repository.getSchedules(_uiState.value.context, branchId).onSuccess { list ->
        _uiState.update { it.copy(schedules = list) }
      }
    }
  }

  fun assignShift(assignment: ShiftAssignment, onSuccess: () -> Unit) {
    viewModelScope.launch {
      repository.assignShift(_uiState.value.context, assignment)
        .onSuccess { created ->
          _uiState.update {
            it.copy(
              schedules = listOf(created) + it.schedules,
              feedbackMessage = "Penugasan shift ditambahkan di pratinjau lokal.",
            )
          }
          onSuccess()
        }
        .onFailure { err ->
          _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Gagal menambah penugasan shift.") }
        }
    }
  }

  // Approvals
  fun onApprovalCategoryFilter(category: ApprovalCategory?) {
    _uiState.update { it.copy(approvalCategoryFilter = category) }
    viewModelScope.launch {
      repository.getApprovals(_uiState.value.context, category).onSuccess { list ->
        _uiState.update { it.copy(approvals = list) }
      }
    }
  }

  fun selectApproval(item: ApprovalItem?) = _uiState.update { it.copy(selectedApproval = item) }

  fun decideApproval(approvalId: String, action: ApprovalActionType, note: String) {
    val ctx = _uiState.value.context
    viewModelScope.launch {
      repository.decideApproval(ctx, approvalId, action, note)
        .onSuccess { updated ->
          val dash = repository.getDashboard(ctx).getOrNull()
          val ot = repository.getOvertimeRequests(ctx).getOrDefault(_uiState.value.overtimeRequests)
          _uiState.update { state ->
            state.copy(
              approvals = state.approvals.map { if (it.id == updated.id) updated else it },
              selectedApproval = updated,
              dashboard = dash ?: state.dashboard,
              overtimeRequests = ot,
              feedbackMessage = "Status diubah ke ${updated.status.label} (pratinjau lokal — wajib validasi server saat live).",
            )
          }
        }
        .onFailure { err ->
          _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Tindakan persetujuan ditolak.") }
        }
    }
  }

  fun showFeedback(msg: String) = _uiState.update { it.copy(feedbackMessage = msg) }
  fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null) }
}
