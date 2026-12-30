package com.example.feature.leave.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.model.DataViewState
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.leave.presentation.calendar.LeaveCalendarScreen
import com.example.feature.leave.presentation.detail.LeaveDetailBottomSheet
import com.example.feature.leave.presentation.history.LeaveHistoryScreen
import com.example.feature.leave.presentation.overview.LeaveOverviewScreen
import com.example.feature.leave.presentation.request.LeaveRequestScreen

/**
 * LeaveScreen ("Cuti & Izin") preserving Screenshot 4 chrome:
 * Top bar + 4 pill tabs (Ringkasan, Ajukan Cuti, Riwayat, Kalender).
 */
@Composable
fun LeaveScreen(
  selectedTabId: String,
  dataViewState: DataViewState,
  onSelectTab: (String) -> Unit,
  onRefresh: () -> Unit,
  onOpenServices: (HomeModalDestination) -> Unit,
  onShowMessage: (String) -> Unit = {},
  leaveViewModel: LeaveViewModel = viewModel(),
  onOpenEnterpriseLeaveHub: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val state by leaveViewModel.uiState.collectAsStateWithLifecycle()

  LaunchedEffect(state.feedbackMessage) {
    val msg = state.feedbackMessage
    if (msg != null) {
      onShowMessage(msg)
      leaveViewModel.clearFeedback()
    }
  }

  val tabs =
    listOf(
      NexTabItem("ringkasan", "Ringkasan"),
      NexTabItem("ajukan", "Ajukan Cuti"),
      NexTabItem("riwayat", "Riwayat"),
      NexTabItem("kalender", "Kalender"),
    )

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(
      title = "Cuti & Izin",
      onRefreshClick = {
        onRefresh()
        leaveViewModel.refreshAll()
      },
      onServicesClick = { onOpenServices(HomeModalDestination.ALL_SERVICES) },
    )
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .background(NexColors.Surface)
          .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
      NexTabRow(tabs = tabs, selectedTabId = selectedTabId, onSelectTab = onSelectTab)
    }
    if (onOpenEnterpriseLeaveHub != null) {
      Box(
        modifier = Modifier.fillMaxWidth().background(NexColors.PrimaryContainer).padding(horizontal = 16.dp),
      ) {
        TextButton(
          onClick = onOpenEnterpriseLeaveHub,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("leave_open_enterprise_hub_btn"),
        ) {
          Text(
            text = "Buka Pusat Cuti Enterprise (Draft, Revisi, Kalender & Dokumen Privat)",
            color = NexColors.PrimaryDark,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }

    when {
      dataViewState == DataViewState.LOADING || (state.isLoading && state.leaveTypes.isEmpty()) ->
        NexLoadingState(modifier = Modifier.padding(top = 64.dp))

      dataViewState == DataViewState.ERROR || state.errorMessage != null ->
        NexErrorState(
          message = state.errorMessage ?: "Gagal memuat saldo cuti.",
          onRetry = {
            onRefresh()
            leaveViewModel.refreshAll()
          },
          modifier = Modifier.padding(top = 48.dp),
        )

      else -> {
        when (selectedTabId) {
          "ajukan" ->
            LeaveRequestScreen(
              leaveTypes = state.leaveTypes,
              balances = state.balances,
              defaultApproverName = state.employeeContext.defaultApproverName,
              defaultApproverRole = state.employeeContext.defaultApproverRole,
              form = state.form,
              onSelectType = leaveViewModel::selectLeaveType,
              onStartDateChange = leaveViewModel::onStartDateChange,
              onEndDateChange = leaveViewModel::onEndDateChange,
              onHalfDayChange = leaveViewModel::onHalfDayChange,
              onStartTimeChange = leaveViewModel::onStartTimeChange,
              onEndTimeChange = leaveViewModel::onEndTimeChange,
              onReasonChange = leaveViewModel::onReasonChange,
              onAdditionalNoteChange = leaveViewModel::onAdditionalNoteChange,
              onDelegateNameChange = leaveViewModel::onDelegateNameChange,
              onAddAttachment = leaveViewModel::addAttachment,
              onRemoveAttachment = leaveViewModel::removeAttachment,
              onSubmit = { saveAsDraft ->
                leaveViewModel.submitRequest(saveAsDraft) {
                  onSelectTab("ringkasan")
                }
              },
            )

          "riwayat" ->
            LeaveHistoryScreen(
              leaveTypes = state.leaveTypes,
              requests = state.filteredHistory,
              filter = state.filter,
              hasMore = state.hasMoreHistory,
              onQueryChange = leaveViewModel::filterByQuery,
              onFilterType = leaveViewModel::filterByType,
              onFilterStatus = leaveViewModel::filterByStatus,
              onLoadMore = leaveViewModel::loadMoreHistory,
              onRequestClick = leaveViewModel::openRequestDetail,
            )

          "kalender" ->
            LeaveCalendarScreen(
              year = state.calendarYear,
              month = state.calendarMonth,
              monthTitle = state.calendarMonthTitle,
              selectedDate = state.selectedCalendarDate,
              entries = state.calendarEntries,
              teamAbsenceSummary = state.teamAbsenceSummary,
              allowTeamSummary =
                state.leaveTypes.any { it.policy?.allowTeamAbsenceSummary == true },
              onPrevMonth = leaveViewModel::goToPreviousMonth,
              onNextMonth = leaveViewModel::goToNextMonth,
              onSelectDate = leaveViewModel::selectCalendarDate,
            )

          else ->
            LeaveOverviewScreen(
              balances = if (dataViewState == DataViewState.EMPTY) emptyList() else state.summaryBalances,
              recentRequests = if (dataViewState == DataViewState.EMPTY) emptyList() else state.recentRequests,
              onCreateRequestClick = { onSelectTab("ajukan") },
              onViewAllClick = { onSelectTab("riwayat") },
              onRequestClick = leaveViewModel::openRequestDetail,
            )
        }
      }
    }
  }

  if (state.showDetailSheet && state.selectedDetailRequest != null) {
    LeaveDetailBottomSheet(
      request = state.selectedDetailRequest!!,
      onDismiss = leaveViewModel::dismissDetailSheet,
      onCancelRequest = { id -> leaveViewModel.cancelRequest(id) },
    )
  }
}
