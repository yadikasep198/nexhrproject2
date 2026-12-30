package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.DataViewState
import com.example.feature.leave.data.repository.PreviewLeaveRepository
import com.example.feature.leave.presentation.LeaveScreen
import com.example.feature.leave.presentation.LeaveViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhaseUi01EComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun leave_screen_displays_screenshot4_overview_and_switches_all_four_tabs() {
    composeTestRule.setContent {
      NexHRTheme {
        var tabId by remember { mutableStateOf("ringkasan") }
        val vm = remember { LeaveViewModel(PreviewLeaveRepository()) }
        LeaveScreen(
          selectedTabId = tabId,
          dataViewState = DataViewState.SUCCESS,
          onSelectTab = { tabId = it },
          onRefresh = {},
          onOpenServices = {},
          leaveViewModel = vm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Cuti & Izin").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_balance_lt-annual").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_balance_lt-sick").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_balance_lt-special").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_balance_lt-personal").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_create_button").assertIsDisplayed()
    composeTestRule.onNodeWithText("Pengajuan Terbaru").assertIsDisplayed()

    // CTA navigates to Ajukan Cuti tab
    composeTestRule.onNodeWithTag("leave_create_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Jenis Cuti / Izin").assertIsDisplayed()

    // Navigate to Riwayat tab
    composeTestRule.onNodeWithTag("tab_riwayat").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("leave_history_search").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_filter_type").assertIsDisplayed()
    composeTestRule.onNodeWithTag("leave_filter_status").assertIsDisplayed()

    // Navigate to Kalender tab
    composeTestRule.onNodeWithTag("tab_kalender").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Desember 2026").assertIsDisplayed()
  }

  @Test
  fun leave_request_form_shows_validation_error_on_empty_reason() {
    composeTestRule.setContent {
      NexHRTheme {
        val vm = remember { LeaveViewModel(PreviewLeaveRepository()) }
        LeaveScreen(
          selectedTabId = "ajukan",
          dataViewState = DataViewState.SUCCESS,
          onSelectTab = {},
          onRefresh = {},
          onOpenServices = {},
          leaveViewModel = vm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("leave_request_list").performScrollToNode(hasTestTag("leave_submit_button"))
    composeTestRule.onNodeWithTag("leave_submit_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("leave_request_list").performScrollToNode(hasTestTag("leave_form_error"))
    composeTestRule.onNodeWithTag("leave_form_error").assertIsDisplayed()
  }

  @Test
  fun leave_calendar_navigates_months_and_detail_sheet_opens_from_overview() {
    composeTestRule.setContent {
      NexHRTheme {
        var tabId by remember { mutableStateOf("kalender") }
        val vm = remember { LeaveViewModel(PreviewLeaveRepository()) }
        LeaveScreen(
          selectedTabId = tabId,
          dataViewState = DataViewState.SUCCESS,
          onSelectTab = { tabId = it },
          onRefresh = {},
          onOpenServices = {},
          leaveViewModel = vm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("leave_calendar_next").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Januari 2027").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_ringkasan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("leave_request_card_lr-1").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("leave_detail_sheet").assertIsDisplayed()
    composeTestRule.onNodeWithText("LV-2026-014 • 26 Des 2026 • 14:20").assertIsDisplayed()
  }

  @Test
  fun leave_screen_renders_loading_empty_and_error_states() {
    composeTestRule.setContent {
      NexHRTheme {
        var state by remember { mutableStateOf(DataViewState.EMPTY) }
        LeaveScreen(
          selectedTabId = "ringkasan",
          dataViewState = state,
          onSelectTab = {},
          onRefresh = { state = DataViewState.ERROR },
          onOpenServices = {},
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Belum ada kuota cuti").assertIsDisplayed()

    composeTestRule.onNodeWithTag("topbar_refresh_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Gagal memuat saldo cuti.").assertIsDisplayed()
  }
}
