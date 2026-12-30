package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.core.designsystem.components.employee.NexPersonalAttendanceCard
import com.example.core.designsystem.theme.NexHRTheme
import com.example.feature.attendance.core.AttendanceEligibilityReason
import com.example.feature.employee.presentation.NexUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase02DComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun compact_attendance_card_shows_shift_name_overnight_indicator_and_break_status() {
    composeTestRule.setContent {
      NexHRTheme {
        NexPersonalAttendanceCard(
          uiState = NexUiState(),
          onPrimaryAction = {},
          onOpenHistory = {},
          compact = true,
          testTagPrefix = "shift_att",
          shiftName = "Malam Produksi",
          breakStatusLabel = "Sedang Istirahat",
          isOvernightShift = true,
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("shift_att_shift_label").assertIsDisplayed()
    composeTestRule.onNodeWithText("Malam Produksi", substring = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("(Lintas Hari)", substring = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag("shift_att_break_status").assertIsDisplayed()
    composeTestRule.onNodeWithText("Istirahat: Sedang Istirahat").assertIsDisplayed()
    composeTestRule.onNodeWithText("Check-in").assertIsDisplayed()
    composeTestRule.onNodeWithText("Check-out").assertIsDisplayed()
    composeTestRule.onNodeWithText("Total Jam").assertIsDisplayed()
  }

  @Test
  fun non_compact_attendance_card_shows_shift_label_and_break_status() {
    composeTestRule.setContent {
      NexHRTheme {
        NexPersonalAttendanceCard(
          uiState = NexUiState(),
          onPrimaryAction = {},
          onOpenHistory = {},
          compact = false,
          testTagPrefix = "hero_shift",
          shiftName = "Reguler Pagi",
          breakStatusLabel = "Selesai Istirahat",
          isOvernightShift = false,
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hero_shift_shift_label").assertIsDisplayed()
    composeTestRule.onNodeWithText("Reguler Pagi", substring = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag("hero_shift_break_status").assertIsDisplayed()
    composeTestRule.onNodeWithText("Istirahat: Selesai Istirahat").assertIsDisplayed()
  }

  @Test
  fun owner_not_employee_linked_exemption_still_hides_shift_actions() {
    composeTestRule.setContent {
      NexHRTheme {
        NexPersonalAttendanceCard(
          uiState = NexUiState(),
          onPrimaryAction = {},
          onOpenHistory = {},
          compact = true,
          testTagPrefix = "owner_shift",
          eligibilityReason = AttendanceEligibilityReason.NOT_EMPLOYEE_LINKED,
          shiftName = "Should Not Show",
          breakStatusLabel = "Should Not Show",
          isOvernightShift = true,
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Akun Non-Karyawan (Tidak Wajib Absensi)").assertIsDisplayed()
    composeTestRule.onNodeWithTag("owner_shift_shift_label").assertDoesNotExist()
    composeTestRule.onNodeWithTag("owner_shift_break_status").assertDoesNotExist()
    composeTestRule.onNodeWithTag("owner_shift_action_button").assertDoesNotExist()
  }
}
