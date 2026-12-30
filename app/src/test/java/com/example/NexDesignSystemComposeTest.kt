package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexLoadingButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.navigation.NexBottomNavTab
import com.example.core.designsystem.components.navigation.NexBottomNavigation
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.theme.NexHRTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexDesignSystemComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun primary_and_loading_buttons_handle_disabled_and_click_states() {
    var clicks = 0
    composeTestRule.setContent {
      NexHRTheme {
        Column {
          NexPrimaryButton(text = "Simpan", onClick = { clicks++ }, testTag = "btn_enabled")
          NexPrimaryButton(text = "Nonaktif", onClick = { clicks++ }, enabled = false, testTag = "btn_disabled")
          NexLoadingButton(
            text = "Kirim",
            loadingText = "Mengirim...",
            isLoading = true,
            onClick = { clicks++ },
            testTag = "btn_loading",
          )
        }
      }
    }

    composeTestRule.onNodeWithTag("btn_enabled").performClick()
    assertEquals(1, clicks)
    composeTestRule.onNodeWithTag("btn_disabled").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("btn_loading").assertIsNotEnabled()
    composeTestRule.onNodeWithText("Mengirim...").assertIsDisplayed()
  }

  @Test
  fun tab_row_switches_selected_tab_and_renders_badge() {
    var selected by mutableStateOf("ringkasan")
    composeTestRule.setContent {
      NexHRTheme {
        NexTabRow(
          tabs = listOf(NexTabItem("ringkasan", "Ringkasan"), NexTabItem("notif", "Notifikasi", badgeCount = 3)),
          selectedTabId = selected,
          onSelectTab = { selected = it },
        )
      }
    }

    composeTestRule.onNodeWithTag("tab_ringkasan").assertIsSelected()
    composeTestRule.onNodeWithText("3").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_notif").performClick()
    composeTestRule.onNodeWithTag("tab_notif").assertIsSelected()
  }

  @Test
  fun employee_bottom_navigation_shows_5_tabs_badge_and_accessibility() {
    var current by mutableStateOf(NexBottomNavTab.BERANDA)
    composeTestRule.setContent {
      NexHRTheme {
        NexBottomNavigation(
          currentTab = current,
          unreadInboxCount = 3,
          onSelectTab = { current = it },
        )
      }
    }

    composeTestRule.onNodeWithText("Beranda").assertIsDisplayed()
    composeTestRule.onNodeWithText("Absensi").assertIsDisplayed()
    composeTestRule.onNodeWithText("Cuti").assertIsDisplayed()
    composeTestRule.onNodeWithText("Masuk").assertIsDisplayed()
    composeTestRule.onNodeWithText("Profil").assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription("Masuk, 3 belum dibaca").assertIsDisplayed()

    composeTestRule.onNodeWithTag("nav_cuti").performClick()
    assertEquals(NexBottomNavTab.CUTI, current)
  }

  @Test
  fun status_badge_exposes_accessible_semantic_description() {
    composeTestRule.setContent {
      NexHRTheme {
        NexStatusBadge(text = "Hadir", style = NexBadgeStyle.Success, showDot = true)
      }
    }
    composeTestRule.onNodeWithContentDescription("Status: Hadir").assertIsDisplayed()
  }

  @Test
  fun bottom_navigation_renders_without_overflow_on_compact_and_tablet_widths() {
    composeTestRule.setContent {
      NexHRTheme {
        Column {
          NexBottomNavigation(
            currentTab = NexBottomNavTab.BERANDA,
            unreadInboxCount = 5,
            onSelectTab = {},
            modifier = Modifier.width(360.dp),
          )
          NexBottomNavigation(
            currentTab = NexBottomNavTab.PROFIL,
            unreadInboxCount = 5,
            onSelectTab = {},
            modifier = Modifier.width(840.dp),
          )
        }
      }
    }
    composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Beranda"))[0].assertIsDisplayed()
    composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Profil"))[1].assertIsDisplayed()
  }
}
