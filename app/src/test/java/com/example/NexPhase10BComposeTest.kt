package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.core.designsystem.components.employee.NexPersonalAttendanceCard
import com.example.core.designsystem.theme.NexHRTheme
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.employee.presentation.NexUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase10BComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun personal_attendance_card_displays_consistent_status_gps_and_actions_across_roles() {
    var actionTapped = false
    var historyTapped = false
    val state =
      NexUiState(
        attendanceStatus = AttendanceStatus.NOT_CHECKED_IN,
        checkInTimeLabel = "--:--",
        checkOutTimeLabel = "--:--",
        totalWorkDurationLabel = "0j 0m",
        gpsValidationStatus = GpsValidationStatus.PERMISSION_DENIED,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexPersonalAttendanceCard(
          uiState = state,
          onPrimaryAction = { actionTapped = true },
          onOpenHistory = { historyTapped = true },
          testTagPrefix = "sup_personal_attendance",
        )
      }
    }

    composeTestRule.onNodeWithTag("sup_personal_attendance_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Belum Check-in").assertIsDisplayed()
    composeTestRule.onNodeWithTag("sup_personal_attendance_action_button").assertIsDisplayed().performClick()
    composeTestRule.onNodeWithTag("sup_personal_attendance_history_button").assertIsDisplayed().performClick()

    assertTrue(actionTapped)
    assertTrue(historyTapped)
  }
}
