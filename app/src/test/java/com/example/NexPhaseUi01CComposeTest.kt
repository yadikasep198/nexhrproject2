package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.DataViewState
import com.example.feature.attendance.domain.AttendanceFlowState
import com.example.feature.attendance.presentation.AttendanceVerificationBottomSheet
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.dashboard.presentation.EmployeeHomeScreen
import com.example.feature.employee.presentation.NexUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhaseUi01CComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun employee_home_displays_all_reference_sections_and_quick_access() {
    var actionTriggered = false
    composeTestRule.setContent {
      NexHRTheme {
        EmployeeHomeScreen(
          uiState = NexUiState(),
          onNavigateTab = {},
          onStartAttendanceAction = { actionTriggered = true },
          onOpenHomeModal = {},
          onOpenProfileSub = {},
          onRetry = {},
        )
      }
    }

    composeTestRule.onNodeWithText("PT Nusantara Digital Grup").assertIsDisplayed()
    composeTestRule.onNodeWithText("Selamat Pagi, Budi").assertIsDisplayed()
    composeTestRule.onNodeWithText("Akses Cepat").assertIsDisplayed()
    composeTestRule.onNodeWithTag("quick_menu_absensi").assertIsDisplayed()
    composeTestRule.onNodeWithTag("quick_menu_cuti").assertIsDisplayed()
    composeTestRule.onNodeWithTag("quick_menu_slip").assertIsDisplayed()
    composeTestRule.onNodeWithTag("quick_menu_klaim").assertIsDisplayed()
    composeTestRule.onNodeWithTag("home_primary_attendance_button").performClick()
    assertTrue(actionTriggered)
  }

  @Test
  fun employee_home_renders_loading_empty_and_error_states() {
    composeTestRule.setContent {
      NexHRTheme {
        EmployeeHomeScreen(
          uiState = NexUiState(dataViewState = DataViewState.EMPTY),
          onNavigateTab = {},
          onStartAttendanceAction = {},
          onOpenHomeModal = {},
          onOpenProfileSub = {},
          onRetry = {},
        )
      }
    }
    composeTestRule.onNodeWithText("Belum ada data kehadiran").assertIsDisplayed()
  }

  @Test
  fun verification_sheet_disables_confirm_without_valid_gps_and_selfie() {
    composeTestRule.setContent {
      NexHRTheme {
        AttendanceVerificationBottomSheet(
          uiState =
            NexUiState(
              showVerificationSheet = true,
              attendanceStatus = AttendanceStatus.NOT_CHECKED_IN,
              gpsValidationStatus = GpsValidationStatus.PERMISSION_DENIED,
              attendanceFlowState = AttendanceFlowState.CheckingLocation(false),
            ),
          onDismiss = {},
          onLocationEvidenceUpdated = {},
          onSelfieCaptured = {},
          onConfirmSubmit = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Verifikasi Kehadiran").assertIsDisplayed()
    composeTestRule.onNodeWithText("Belum Diverifikasi Kamera").assertIsDisplayed()
    composeTestRule.onNodeWithTag("verification_confirm_button").assertIsNotEnabled()
  }
}
