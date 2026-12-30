package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.navigation.NexAppRoot
import com.example.feature.employee.presentation.NexViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class NexPhase01ComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun hr_manager_corehr_workbench_lifecycle_transfer_and_bulk_import_retry_work() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.HR_MANAGER)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = createAuthenticatedTestAuthViewModel(NexRole.HR_MANAGER),
        )
      }
    }
    composeTestRule.waitForIdle()

    // Navigate to Employees and switch to Core HR Lifecycle & Mutasi workbench
    composeTestRule.onNodeWithTag("nav_hr_karyawan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tab_corehr_workbench").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("corehr_tenant_banner").assertIsDisplayed()
    composeTestRule.onNodeWithText("Core HR Engine • PT Nusa Manufaktur Indonesia").assertIsDisplayed()

    // Execute lifecycle transition ACTIVE -> ON_LEAVE
    composeTestRule.onNodeWithTag("corehr_lc_ON_LEAVE").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodesWithText("Cuti").onFirst().assertIsDisplayed()

    // Execute effective-dated transfer (keeps historical assignment)
    composeTestRule.onNodeWithTag("corehr_doc_offboarding_card").performScrollTo()
    composeTestRule.onNodeWithTag("corehr_tr_dept_nmi-dept-02").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("corehr_doc_offboarding_card").performScrollTo()
    composeTestRule.onNodeWithTag("corehr_execute_transfer_btn").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Riwayat Penempatan (2):").performScrollTo().assertIsDisplayed()

    // Run staged CSV import with 1 valid + 1 invalid row, then retry failed row
    composeTestRule.onNodeWithTag("hr_corehr_workbench_list").performScrollToIndex(1)
    composeTestRule.onNodeWithTag("corehr_run_import_btn").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hr_corehr_workbench_list").performScrollToIndex(1)
    composeTestRule.onNodeWithTag("corehr_retry_import_btn").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodesWithText("Berhasil 1/1 • Gagal 0", substring = true).onFirst().performScrollTo().assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun employee_profile_self_service_correction_panel_displays() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.EMPLOYEE)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = createAuthenticatedTestAuthViewModel(NexRole.EMPLOYEE),
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("nav_profil").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tab_kepegawaian").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("profile_self_service_correction_btn").performScrollTo().assertIsDisplayed()
  }
}
