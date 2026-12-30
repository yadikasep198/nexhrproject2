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
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.DataViewState
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.employee.presentation.ProfileSubDestination
import com.example.feature.inbox.presentation.EmployeeInboxScreen
import com.example.feature.inbox.presentation.InboxViewModel
import com.example.feature.profile.presentation.EmployeeProfileScreen
import com.example.feature.profile.presentation.ProfileViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhaseUi01FComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun inbox_displays_screenshot5_notifications_marks_all_read_and_opens_announcement() {
    composeTestRule.setContent {
      NexHRTheme {
        var tabId by remember { mutableStateOf("notifikasi") }
        val vm = remember { InboxViewModel() }
        EmployeeInboxScreen(
          selectedTabId = tabId,
          dataViewState = DataViewState.SUCCESS,
          onSelectTab = { tabId = it },
          onRefresh = {},
          onOpenServices = {},
          onNavigateTarget = {},
          onShowMessage = {},
          inboxViewModel = vm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Kotak Masuk").assertIsDisplayed()
    composeTestRule.onNodeWithText("Slip Gaji Desember 2026 Terbit").assertIsDisplayed()
    composeTestRule.onNodeWithText("Tandai Dibaca").assertIsDisplayed()
    composeTestRule.onNodeWithText("3").assertIsDisplayed()

    // Mark all read
    composeTestRule.onNodeWithTag("tab_trailing_action").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("3").assertDoesNotExist()

    // Switch to Pengumuman tab & open detail sheet
    composeTestRule.onNodeWithTag("tab_pengumuman").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("inbox_ann_ann-1").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("announcement_detail_sheet").assertIsDisplayed()
    composeTestRule.onNodeWithTag("announcement_acknowledge_button").assertIsDisplayed()
  }

  @Test
  fun inbox_supports_loading_empty_and_error_states() {
    var viewState by mutableStateOf(DataViewState.LOADING)
    composeTestRule.setContent {
      NexHRTheme {
        val vm = remember { InboxViewModel() }
        EmployeeInboxScreen(
          selectedTabId = "notifikasi",
          dataViewState = viewState,
          onSelectTab = {},
          onRefresh = {},
          onOpenServices = {},
          onNavigateTarget = {},
          onShowMessage = {},
          inboxViewModel = vm,
        )
      }
    }
    composeTestRule.onNodeWithText("Memuat kotak masuk...").assertIsDisplayed()

    composeTestRule.runOnIdle { viewState = DataViewState.EMPTY }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Tidak Ada Notifikasi").assertIsDisplayed()

    composeTestRule.runOnIdle { viewState = DataViewState.ERROR }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Gagal memuat kotak masuk").assertIsDisplayed()
  }

  @Test
  fun profile_displays_screenshot6_header_tabs_and_navigates_subscreens() {
    composeTestRule.setContent {
      NexHRTheme {
        var nexState by remember { mutableStateOf(NexUiState()) }
        val profileVm = remember { ProfileViewModel(debounceMillis = 0L) }
        EmployeeProfileScreen(
          nexUiState = nexState,
          profileViewModel = profileVm,
          onSelectTab = { nexState = nexState.copy(profileTabId = it) },
          onOpenSub = { nexState = nexState.copy(profileSubDestination = it) },
          onCloseSub = { nexState = nexState.copy(profileSubDestination = ProfileSubDestination.NONE) },
          onSelectRole = {},
          onOpenUiStatePicker = {},
          onRefresh = {},
          onOpenServices = {},
          onShowMessage = {},
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Profil Saya").assertIsDisplayed()
    composeTestRule.onNodeWithText("Budi Santoso").assertIsDisplayed()
    composeTestRule.onNodeWithText("PKWTT").assertIsDisplayed()
    composeTestRule.onNodeWithTag("profile_menu_directory").assertIsDisplayed()
    composeTestRule.onNodeWithTag("profile_menu_org").assertIsDisplayed()
    composeTestRule.onNodeWithTag("profile_menu_docs").assertIsDisplayed()
    composeTestRule.onNodeWithTag("profile_menu_benefits").assertIsDisplayed()
    composeTestRule.onNodeWithTag("profile_menu_settings").assertIsDisplayed()

    // Switch through profile tabs
    composeTestRule.onNodeWithTag("tab_kepegawaian").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("profile_tab_employment").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_darurat").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("profile_tab_emergency").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_aktivitas").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("profile_tab_activity").assertIsDisplayed()

    // Back to Ringkasan and test Directory search
    composeTestRule.onNodeWithTag("tab_ringkasan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("profile_menu_directory").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("directory_search_field").assertIsDisplayed()
    composeTestRule.onNodeWithText("Siti Rahmawati").assertIsDisplayed()
    composeTestRule.onNodeWithTag("directory_back_button").performClick()

    // Open Document Center & filter
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("profile_menu_docs").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Perjanjian Kerja PKWTT").assertIsDisplayed()
    composeTestRule.onNodeWithTag("docs_back_button").performClick()

    // Open Benefits
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("profile_menu_benefits").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("BPJS Kesehatan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("benefits_back_button").performClick()

    // Open Settings & verify logout button exists after scroll
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("profile_menu_settings").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("settings_logout_button"))
    composeTestRule.onNodeWithTag("settings_logout_button").assertIsDisplayed()
  }
}
