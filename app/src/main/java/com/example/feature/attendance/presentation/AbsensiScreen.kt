package com.example.feature.attendance.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.model.DataViewState
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.employee.presentation.NexUiState

/**
 * AttendanceScreen ("Absensi & Waktu") matching Screenshot 3 chrome:
 * Top bar + 4 pill tabs (Ringkasan, Kalender & Shift, Lembur, Koreksi).
 */
@Composable
fun AbsensiScreen(
  uiState: NexUiState,
  onSelectTab: (String) -> Unit,
  onOpenVerification: (isCheckOut: Boolean) -> Unit,
  onRefresh: () -> Unit,
  onOpenServices: (HomeModalDestination) -> Unit,
  onShowMessage: (String) -> Unit = {},
  attendanceViewModel: AttendanceViewModel = viewModel(),
  calendarViewModel: AttendanceCalendarViewModel = viewModel(),
  overtimeViewModel: OvertimeViewModel = viewModel(),
  correctionViewModel: AttendanceCorrectionViewModel = viewModel(),
  onOpenExceptionHub: (() -> Unit)? = null,
  onOpenGeofenceVerification: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val historyState by attendanceViewModel.historyState.collectAsStateWithLifecycle()
  val showAllHistory by attendanceViewModel.showAllHistorySheet.collectAsStateWithLifecycle()
  val calendarState by calendarViewModel.uiState.collectAsStateWithLifecycle()
  val overtimeState by overtimeViewModel.uiState.collectAsStateWithLifecycle()
  val correctionState by correctionViewModel.uiState.collectAsStateWithLifecycle()

  LaunchedEffect(overtimeState.feedbackMessage) {
    val msg = overtimeState.feedbackMessage
    if (msg != null) {
      onShowMessage(msg)
      overtimeViewModel.clearFeedback()
      attendanceViewModel.refreshPendingCount()
    }
  }
  LaunchedEffect(correctionState.feedbackMessage) {
    val msg = correctionState.feedbackMessage
    if (msg != null) {
      onShowMessage(msg)
      correctionViewModel.clearFeedback()
      attendanceViewModel.refreshPendingCount()
    }
  }

  val tabs =
    listOf(
      NexTabItem("ringkasan", "Ringkasan"),
      NexTabItem("kalender", "Kalender & Shift"),
      NexTabItem("lembur", "Lembur"),
      NexTabItem("koreksi", "Koreksi"),
    )

  val handleRefresh = {
    onRefresh()
    when (uiState.attendanceTabId) {
      "kalender" -> calendarViewModel.refresh()
      "lembur" -> overtimeViewModel.refresh()
      "koreksi" -> correctionViewModel.refresh()
      else -> attendanceViewModel.refresh()
    }
  }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(
      title = "Absensi & Waktu",
      onRefreshClick = handleRefresh,
      onServicesClick = { onOpenServices(HomeModalDestination.ALL_SERVICES) },
    )
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .background(NexColors.Surface)
          .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
      NexTabRow(
        tabs = tabs,
        selectedTabId = uiState.attendanceTabId,
        onSelectTab = onSelectTab,
      )
    }

    val effectiveHistoryState =
      when (uiState.dataViewState) {
        DataViewState.LOADING -> AttendanceHistoryUiState.Loading
        DataViewState.EMPTY -> AttendanceHistoryUiState.Empty
        DataViewState.ERROR -> AttendanceHistoryUiState.Error("Gagal memuat log kehadiran.")
        DataViewState.SUCCESS -> historyState
      }

    when (uiState.attendanceTabId) {
      "kalender" ->
        AttendanceCalendarScreen(
          state = calendarState,
          onPrevMonth = calendarViewModel::goToPreviousMonth,
          onNextMonth = calendarViewModel::goToNextMonth,
          onSelectDay = { day -> calendarViewModel.selectDay(day, openSheet = true) },
          onDismissSheet = calendarViewModel::dismissDetailSheet,
          onRetry = calendarViewModel::refresh,
        )

      "lembur" ->
        OvertimeScreen(
          state = overtimeState,
          onToggleForm = overtimeViewModel::toggleForm,
          onDateChange = overtimeViewModel::onDateChange,
          onStartTimeChange = overtimeViewModel::onStartTimeChange,
          onEndTimeChange = overtimeViewModel::onEndTimeChange,
          onCrossesMidnightChange = overtimeViewModel::onCrossesMidnightChange,
          onReasonChange = overtimeViewModel::onReasonChange,
          onWorkDoneChange = overtimeViewModel::onWorkDoneChange,
          onAttachmentNoteChange = overtimeViewModel::onAttachmentNoteChange,
          onSubmit = overtimeViewModel::submit,
          onCancelRequest = overtimeViewModel::cancel,
          onRetry = overtimeViewModel::refresh,
        )

      "koreksi" ->
        AttendanceCorrectionScreen(
          state = correctionState,
          onToggleForm = correctionViewModel::toggleForm,
          onDateChange = correctionViewModel::onDateChange,
          onTypeChange = correctionViewModel::onTypeChange,
          onExpectedTimeChange = correctionViewModel::onExpectedTimeChange,
          onReasonChange = correctionViewModel::onReasonChange,
          onAttachmentNoteChange = correctionViewModel::onAttachmentNoteChange,
          onSubmit = correctionViewModel::submit,
          onCancelCorrection = correctionViewModel::cancel,
          onRetry = correctionViewModel::refresh,
        )

      else ->
        AttendanceOverviewScreen(
          uiState = uiState,
          historyState = effectiveHistoryState,
          showAllHistorySheet = showAllHistory,
          onOpenVerification = onOpenVerification,
          onRefreshHistory = {
            onRefresh()
            attendanceViewModel.refresh()
          },
          onOpenAllHistory = attendanceViewModel::openAllHistorySheet,
          onDismissAllHistory = attendanceViewModel::closeAllHistorySheet,
          onOpenExceptionHub = onOpenExceptionHub,
          onOpenGeofenceVerification = onOpenGeofenceVerification,
        )
    }
  }
}
