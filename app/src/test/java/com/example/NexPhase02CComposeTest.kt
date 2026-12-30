package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.core.designsystem.theme.NexHRTheme
import com.example.feature.attendance.domain.AttendanceFlowState
import com.example.feature.attendance.presentation.AttendanceVerificationBottomSheet
import com.example.feature.attendance.selfie.CapturedSelfieResult
import com.example.feature.attendance.selfie.SelfieUploadStatus
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.employee.presentation.NexViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase02CComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun verification_sheet_shows_identity_card_upload_status_honest_mode_and_uupdp_notice() {
    composeTestRule.setContent {
      NexHRTheme {
        AttendanceVerificationBottomSheet(
          uiState =
            NexUiState(
              showVerificationSheet = true,
              attendanceStatus = AttendanceStatus.NOT_CHECKED_IN,
              gpsValidationStatus = GpsValidationStatus.PERMISSION_DENIED,
              attendanceFlowState = AttendanceFlowState.CheckingLocation(false),
              selfieUploadStatus = SelfieUploadStatus.NOT_CAPTURED,
            ),
          onDismiss = {},
          onLocationEvidenceUpdated = {},
          onSelfieCaptured = {},
          onConfirmSubmit = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("verification_employee_identity_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("verification_upload_status_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("verification_privacy_notice").assertIsDisplayed()
    composeTestRule
      .onNodeWithText("Pengenalan wajah & liveness otomatis belum dikonfigurasi", substring = true)
      .assertIsDisplayed()
    composeTestRule
      .onNodeWithText("UU PDP", substring = true)
      .assertIsDisplayed()
    composeTestRule.onNodeWithTag("verification_confirm_button").assertIsNotEnabled()
  }

  @Test
  fun viewmodel_rejects_placeholder_selfie_and_resets_cleanly_on_retake() {
    val vm = NexViewModel()
    vm.startAttendanceVerification()

    // Placeholder selfie must be rejected safely
    vm.onSelfieCaptured("/cache/mock_placeholder_selfie.jpg")
    assertNull(vm.uiState.value.latestSelfieEvidence)
    assertEquals(SelfieUploadStatus.NOT_CAPTURED, vm.uiState.value.selfieUploadStatus)

    // Real captured selfie metadata accepted as local pending upload
    vm.onSelfieCapturedResult(
      CapturedSelfieResult(
        localFilePath = "/cache/nexhr_selfies/selfie_1767000111.jpg",
        mimeType = "image/jpeg",
        fileSizeBytes = 64_000L,
        sha256Hex = "a".repeat(64),
        widthPx = 720,
        heightPx = 960,
        rotationDegrees = 0,
        capturedAtEpochMs = 1_767_000_111_000L,
      )
    )
    assertEquals(SelfieUploadStatus.CAPTURED_LOCAL, vm.uiState.value.selfieUploadStatus)
    assertEquals("a".repeat(64), vm.uiState.value.latestSelfieEvidence?.sha256Hex)

    // Retake resets evidence and upload status back to NOT_CAPTURED
    vm.retakeSelfie()
    assertNull(vm.uiState.value.latestSelfieEvidence)
    assertEquals(SelfieUploadStatus.NOT_CAPTURED, vm.uiState.value.selfieUploadStatus)
  }
}
