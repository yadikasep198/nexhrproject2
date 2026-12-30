package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.core.designsystem.components.employee.NexPersonalAttendanceCard
import com.example.core.designsystem.theme.NexHRTheme
import com.example.feature.attendance.geofence.GeofenceDecision
import com.example.feature.attendance.geofence.WorkLocation
import com.example.feature.attendance.geofence.WorkLocationsManagementScreen
import com.example.feature.employee.presentation.NexUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase02BComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun attendance_card_displays_geofence_decision_accuracy_and_recovery_actions() {
    var refreshed = false
    var managed = false
    composeTestRule.setContent {
      NexHRTheme {
        NexPersonalAttendanceCard(
          uiState = NexUiState().copy(gpsDistanceMeters = 32),
          onPrimaryAction = {},
          onOpenHistory = {},
          testTagPrefix = "geo_card",
          geofenceDecision = GeofenceDecision.INSIDE_GEOFENCE,
          gpsAccuracyMeters = 12f,
          onRefreshLocation = { refreshed = true },
          onManageLocations = { managed = true },
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("geo_card_gps_label").assertIsDisplayed()
    composeTestRule.onNodeWithText("±12m", substring = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("Dalam Radius Kerja").assertIsDisplayed()
    composeTestRule.onNodeWithTag("geo_card_refresh_gps_button").performClick()
    composeTestRule.onNodeWithTag("geo_card_manage_locations_button").performClick()
    assertTrue(refreshed)
    assertTrue(managed)
  }

  @Test
  fun work_locations_screen_hides_mutations_for_unauthorized_employee() {
    composeTestRule.setContent {
      NexHRTheme {
        WorkLocationsManagementScreen(
          tenantId = "tenant-a",
          companyName = "PT Alpha",
          locations = emptyList(),
          canManage = false,
          privacyNotice = "Lokasi hanya untuk verifikasi absensi.",
          onSaveLocation = { Result.success(Unit) },
          onToggleActive = { _, _ -> },
          onBack = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("location_privacy_notice_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("work_locations_readonly_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("add_work_location_fab").assertDoesNotExist()
  }

  @Test
  fun work_locations_screen_saves_valid_location_for_authorized_admin() {
    var saved: WorkLocation? = null
    composeTestRule.setContent {
      NexHRTheme {
        WorkLocationsManagementScreen(
          tenantId = "tenant-a",
          companyName = "PT Alpha",
          locations = emptyList(),
          canManage = true,
          privacyNotice = "Lokasi hanya untuk verifikasi absensi.",
          onSaveLocation = {
            saved = it
            Result.success(Unit)
          },
          onToggleActive = { _, _ -> },
          onBack = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("add_work_location_fab").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("work_location_name_input").performTextInput("Gudang Cikarang")
    composeTestRule.onNodeWithTag("work_location_lat_input").performTextInput("-6.2889")
    composeTestRule.onNodeWithTag("work_location_lon_input").performTextInput("107.1704")
    composeTestRule.onNodeWithTag("save_work_location_button").performClick()
    composeTestRule.waitForIdle()
    assertEquals("Gudang Cikarang", saved?.name)
    assertEquals("tenant-a", saved?.tenantId)
  }
}
