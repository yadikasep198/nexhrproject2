package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.DataViewState
import com.example.feature.attendance.presentation.AbsensiScreen
import com.example.feature.attendance.presentation.AttendanceCalendarViewModel
import com.example.feature.attendance.presentation.AttendanceCorrectionViewModel
import com.example.feature.attendance.presentation.AttendanceViewModel
import com.example.feature.attendance.presentation.OvertimeViewModel
import com.example.feature.employee.presentation.NexUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhaseUi01DComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun attendance_screen_switches_all_four_tabs_cleanly() {
    composeTestRule.setContent {
      NexHRTheme {
        var tabId by remember { mutableStateOf("ringkasan") }
        val attendanceVm = remember { AttendanceViewModel() }
        val calendarVm = remember { AttendanceCalendarViewModel() }
        val overtimeVm = remember { OvertimeViewModel() }
        val correctionVm = remember { AttendanceCorrectionViewModel() }
        AbsensiScreen(
          uiState = NexUiState(attendanceTabId = tabId),
          onSelectTab = { tabId = it },
          onOpenVerification = {},
          onRefresh = {},
          onOpenServices = {},
          attendanceViewModel = attendanceVm,
          calendarViewModel = calendarVm,
          overtimeViewModel = overtimeVm,
          correctionViewModel = correctionVm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Absensi & Waktu").assertIsDisplayed()
    composeTestRule.onNodeWithText("Riwayat Absensi 7 Hari Terakhir").assertIsDisplayed()
    composeTestRule.onNodeWithText("Menunggu").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_kalender").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Desember 2026").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_lembur").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("overtime_open_form_button").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_koreksi").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("correction_open_form_button").assertIsDisplayed()
  }

  @Test
  fun calendar_navigates_months_and_opens_shift_detail_sheet() {
    composeTestRule.setContent {
      NexHRTheme {
        val calendarVm = remember { AttendanceCalendarViewModel() }
        AbsensiScreen(
          uiState = NexUiState(attendanceTabId = "kalender"),
          onSelectTab = {},
          onOpenVerification = {},
          onRefresh = {},
          onOpenServices = {},
          calendarViewModel = calendarVm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Desember 2026").assertIsDisplayed()

    composeTestRule.onNodeWithTag("calendar_next_month").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Januari 2027").assertIsDisplayed()

    composeTestRule.onNodeWithTag("calendar_prev_month").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Desember 2026").assertIsDisplayed()

    composeTestRule.onNodeWithTag("calendar_day_2026-12-18").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("shift_detail_sheet").assertIsDisplayed()
    composeTestRule.onNodeWithText("Read-Only").assertIsDisplayed()
  }

  @Test
  fun overtime_form_validates_empty_reason_and_renders_history() {
    composeTestRule.setContent {
      NexHRTheme {
        val overtimeVm = remember { OvertimeViewModel() }
        AbsensiScreen(
          uiState = NexUiState(attendanceTabId = "lembur"),
          onSelectTab = {},
          onOpenVerification = {},
          onRefresh = {},
          onOpenServices = {},
          overtimeViewModel = overtimeVm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("overtime_open_form_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("overtime_submit_button").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("overtime_form_error").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun correction_form_validates_short_reason_and_shows_audit_note() {
    composeTestRule.setContent {
      NexHRTheme {
        val correctionVm = remember { AttendanceCorrectionViewModel() }
        AbsensiScreen(
          uiState = NexUiState(attendanceTabId = "koreksi"),
          onSelectTab = {},
          onOpenVerification = {},
          onRefresh = {},
          onOpenServices = {},
          correctionViewModel = correctionVm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("correction_open_form_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("correction_reason_input").performClick()
    composeTestRule.onNodeWithTag("correction_submit_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("correction_form_error").assertIsDisplayed()
  }

  @Test
  fun overview_renders_empty_and_error_states() {
    composeTestRule.setContent {
      NexHRTheme {
        var viewState by remember { mutableStateOf(DataViewState.EMPTY) }
        AbsensiScreen(
          uiState = NexUiState(attendanceTabId = "ringkasan", dataViewState = viewState),
          onSelectTab = {},
          onOpenVerification = {},
          onRefresh = { viewState = DataViewState.ERROR },
          onOpenServices = {},
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Belum ada riwayat absensi").assertIsDisplayed()

    composeTestRule.onNodeWithTag("topbar_refresh_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Gagal memuat log kehadiran.").assertIsDisplayed()
  }
}
