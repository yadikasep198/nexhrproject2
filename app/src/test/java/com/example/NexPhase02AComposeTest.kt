package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.core.designsystem.components.employee.NexPersonalAttendanceCard
import com.example.core.designsystem.theme.NexHRTheme
import com.example.feature.attendance.core.AttendanceDailyStatus
import com.example.feature.attendance.core.AttendanceEligibilityReason
import com.example.feature.attendance.core.AttendanceSyncState
import com.example.feature.employee.presentation.NexUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase02AComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun owner_without_employee_link_shows_exemption_and_hides_check_in_button() {
    composeTestRule.setContent {
      NexHRTheme {
        NexPersonalAttendanceCard(
          uiState = NexUiState(),
          onPrimaryAction = {},
          onOpenHistory = {},
          testTagPrefix = "owner_att",
          eligibilityReason = AttendanceEligibilityReason.NOT_EMPLOYEE_LINKED,
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("owner_att_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Akun Non-Karyawan (Tidak Wajib Absensi)").assertIsDisplayed()
    composeTestRule.onNodeWithTag("owner_att_action_button").assertDoesNotExist()
  }

  @Test
  fun attendance_card_shows_daily_status_sync_state_and_retry_on_error() {
    var retried = false
    composeTestRule.setContent {
      NexHRTheme {
        NexPersonalAttendanceCard(
          uiState = NexUiState(),
          onPrimaryAction = {},
          onOpenHistory = {},
          testTagPrefix = "emp_att",
          dailyStatusBadge = AttendanceDailyStatus.LATE,
          syncState = AttendanceSyncState.PENDING_SYNC,
          errorMessage = "Gagal sinkronisasi absensi.",
          onRetry = { retried = true },
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Terlambat • Menunggu Sinkronisasi").assertIsDisplayed()
    composeTestRule.onNodeWithText("Gagal sinkronisasi absensi.").assertIsDisplayed()
    composeTestRule.onNodeWithTag("emp_att_retry_button").performClick()
    assertTrue(retried)
  }

  @Test
  fun attendance_card_shows_company_and_employee_context_for_linked_employee_only() {
    composeTestRule.setContent {
      NexHRTheme {
        NexPersonalAttendanceCard(
          uiState = NexUiState(),
          onPrimaryAction = {},
          onOpenHistory = {},
          testTagPrefix = "ctx_emp",
          companyName = "PT Alpha Nusantara",
          employeeName = "Budi Santoso",
          employeeNumber = "EMP-001",
          jobTitle = "Staf Operasional",
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("ctx_emp_context").assertIsDisplayed()
    composeTestRule.onNodeWithText("PT Alpha Nusantara • Budi Santoso • EMP-001 • Staf Operasional").assertIsDisplayed()
  }

  @Test
  fun non_employee_owner_hides_employee_number_and_job_title_in_context() {
    composeTestRule.setContent {
      NexHRTheme {
        NexPersonalAttendanceCard(
          uiState = NexUiState(),
          onPrimaryAction = {},
          onOpenHistory = {},
          testTagPrefix = "ctx_owner",
          eligibilityReason = AttendanceEligibilityReason.NOT_EMPLOYEE_LINKED,
          companyName = "PT Alpha Nusantara",
          employeeName = "Hendra Pratama",
          employeeNumber = "SHOULD-HIDE",
          jobTitle = "Pemilik",
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("ctx_owner_context").assertIsDisplayed()
    composeTestRule.onNodeWithText("PT Alpha Nusantara").assertIsDisplayed()
    composeTestRule.onNodeWithText("SHOULD-HIDE", substring = true).assertDoesNotExist()
  }
}
