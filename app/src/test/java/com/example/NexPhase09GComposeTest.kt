package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.navigation.NexAppRoot
import com.example.feature.employee.presentation.NexViewModel
import com.example.feature.experience.core.data.ExperiencePreviewSeeds
import com.example.feature.experience.core.domain.ExperienceContext
import com.example.feature.experience.presentation.ExperienceHubScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class NexPhase09GComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun employeeExperienceFlow_dailyHome_smartForm_search_notifications_and_documentsWork() {
    val vm = NexViewModel()
    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = vm,
          authViewModel = createAuthenticatedTestAuthViewModel(NexRole.EMPLOYEE),
        )
      }
    }
    composeTestRule.waitForIdle()

    // Scroll to Daily Experience card on Employee Home and open Hub
    composeTestRule.onNodeWithTag("emp_home_lazy_list").performScrollToNode(hasTestTag("emp_daily_experience_summary_card"))
    composeTestRule.onNodeWithTag("emp_open_experience_hub_btn").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("exp_daily_greeting_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("exp_connectivity_banner").assertIsDisplayed()

    // Switch to Self-Service tab -> choose Cuti Sakit -> see conditional medical attachment -> fill & submit
    composeTestRule.onNodeWithTag("exp_tab_layanan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("exp_smart_form_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("exp_opt_leave_type_Cuti_Sakit").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("exp_attach_medical_note_attachment_btn").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("exp_attach_medical_note_attachment_btn").performClick()
    composeTestRule.onNodeWithTag("exp_input_reason").performScrollTo().performTextInput("Demam tinggi dan istirahat dokter")
    composeTestRule.onNodeWithTag("exp_submit_form_btn").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodesWithText("Pengajuan Cuti • Cuti Sakit").onFirst().performScrollTo().assertIsDisplayed()

    // Switch to Cari & SOP -> search with typo tolerance "koreks"
    composeTestRule.onNodeWithTag("exp_tab_cari").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("exp_search_input").performTextInput("koreks")
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("exp_search_res_srch-feat-1").performScrollTo().assertIsDisplayed()

    // Switch to Notifikasi & Dokumen -> verify mandatory notification lock & document checklist
    composeTestRule.onNodeWithTag("exp_tab_notifikasi").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("exp_mandatory_locked_switch").performScrollTo().assertIsDisplayed()

    composeTestRule.onNodeWithTag("exp_tab_dokumen_journey").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("exp_doc_doc-chk-3").performScrollTo().assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun superAdminBlocked_andHrSeesExperienceAnalytics() {
    composeTestRule.setContent {
      NexHRTheme {
        ExperienceHubScreen(
          context = ExperienceContext(
            tenantId = ExperiencePreviewSeeds.TENANT_ID,
            companyName = "PT Nusantara Teknologi",
            actorEmployeeId = "sa-1",
            actorName = "Super Admin",
            role = NexRole.PLATFORM_SUPER_ADMIN,
          ),
          onBack = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("exp_access_denied_card").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun hrManagerSeesTenantExperienceAnalytics() {
    composeTestRule.setContent {
      NexHRTheme {
        ExperienceHubScreen(
          context = ExperienceContext(
            tenantId = ExperiencePreviewSeeds.TENANT_ID,
            companyName = "PT Nusantara Teknologi",
            actorEmployeeId = "hr-1",
            actorName = "Citra HR",
            role = NexRole.HR_MANAGER,
          ),
          initialTab = "dokumen_journey",
          onBack = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("exp_analytics_card").performScrollTo().assertIsDisplayed()
  }
}
