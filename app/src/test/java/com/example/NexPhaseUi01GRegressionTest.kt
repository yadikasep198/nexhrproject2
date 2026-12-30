package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.example.core.designsystem.components.employee.NexProfileHeader
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.navigation.NexAppRoot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class NexPhaseUi01GRegressionTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun full_five_tab_navigation_and_cross_feature_inbox_badge_sync() {
    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          authViewModel = createAuthenticatedTestAuthViewModel(com.example.core.model.NexRole.EMPLOYEE),
        )
      }
    }

    composeTestRule.waitForIdle()
    // Beranda initial load
    composeTestRule.onNodeWithText("Selamat Pagi, Budi").assertIsDisplayed()

    // Navigate Absensi -> Cuti -> Masuk -> Profil -> Beranda
    composeTestRule.onNodeWithTag("nav_absensi").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Absensi & Waktu").assertIsDisplayed()

    composeTestRule.onNodeWithTag("nav_cuti").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Cuti & Izin").assertIsDisplayed()

    composeTestRule.onNodeWithTag("nav_masuk").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Kotak Masuk").assertIsDisplayed()

    // Bottom nav badge should reflect 3 unread initially; mark all read clears badge
    composeTestRule.onNodeWithContentDescription("Masuk, 3 belum dibaca").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_trailing_action").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithContentDescription("Masuk, 3 belum dibaca").assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription("Masuk").assertIsDisplayed()

    // Navigate to Profil and back to Beranda
    composeTestRule.onNodeWithTag("nav_profil").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Profil Saya").assertIsDisplayed()

    composeTestRule.onNodeWithTag("nav_beranda").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Selamat Pagi, Budi").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w320dp-h640dp-mdpi")
  fun small_screen_and_large_font_scale_keeps_profile_badge_visible() {
    composeTestRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(LocalDensity provides Density(current.density, fontScale = 1.3f)) {
        NexHRTheme {
          NexProfileHeader(
            initials = "BS",
            fullName = "Budi Santoso Wijaya Pratama",
            employmentStatus = "PKWTT",
            position = "Senior Product Designer",
            nipAndLocation = "NIP: NXR-2023-0142 • Jakarta HQ",
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("PKWTT").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w840dp-h900dp-xxhdpi")
  fun expanded_screen_renders_nex_app_root_cleanly() {
    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          authViewModel = createAuthenticatedTestAuthViewModel(com.example.core.model.NexRole.EMPLOYEE),
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Selamat Pagi, Budi").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_beranda").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_profil").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun all_services_modal_opens_and_routes_to_directory() {
    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          authViewModel = createAuthenticatedTestAuthViewModel(com.example.core.model.NexRole.EMPLOYEE),
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("quick_menu_semua").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Semua Layanan NexHR").assertIsDisplayed()
    composeTestRule.onNodeWithTag("home_modal_close_button").assertIsDisplayed()
    composeTestRule.onNodeWithText("Direktori Karyawan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("directory_search_field").assertIsDisplayed()
  }
}
