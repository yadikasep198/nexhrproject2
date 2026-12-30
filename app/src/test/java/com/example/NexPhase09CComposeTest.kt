package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.workforce.core.domain.WorkforceContext
import com.example.feature.workforce.presentation.WorkforceIntelligenceScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase09CComposeTest {

  @get:Rule val composeRule = createComposeRule()

  @Test
  fun hrManager_navigatesAllWorkforceTabsAndSimulatesScenario() {
    val ctx =
      WorkforceContext(
        tenantId = AttendancePreviewSeed.TENANT_ID,
        companyName = "PT Nusantara Teknologi",
        actorId = "emp-hr-1",
        actorName = "Siti Rahma",
        role = NexRole.HR_MANAGER,
      )
    composeRule.setContent {
      NexHRTheme {
        WorkforceIntelligenceScreen(context = ctx, onBack = {})
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_headcount_card").assertIsDisplayed()
    composeRule.onNodeWithTag("wf_dict_toggle_btn").performScrollTo().performClick()
    composeRule.waitForIdle()

    // Turnover / Attendance tab
    composeRule.onNodeWithTag("tab_turnover").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_turnover_att_list").assertIsDisplayed()

    // Projection tab incl. honest insufficient data card
    composeRule.onNodeWithTag("tab_proyeksi").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_forecast_list").performScrollToNode(hasTestTag("wf_insufficient_data_card"))
    composeRule.onNodeWithTag("wf_insufficient_data_card").assertIsDisplayed()

    // Scenario tab — run isolated simulation
    composeRule.onNodeWithTag("tab_skenario").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_run_scenario_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_scenario_list").performScrollToNode(hasTestTag("wf_sc_card_wfs-1"))
    composeRule.onNodeWithTag("wf_sc_card_wfs-1").assertIsDisplayed()

    // Cost & Skills tab
    composeRule.onNodeWithTag("tab_biaya").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_cost_skills_list").assertIsDisplayed()

    // Recommendations tab
    composeRule.onNodeWithTag("tab_rekomendasi").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_recs_list").assertIsDisplayed()
  }

  @Test
  fun employee_seesAccessDeniedCard() {
    val ctx =
      WorkforceContext(
        tenantId = AttendancePreviewSeed.TENANT_ID,
        companyName = "PT Nusantara Teknologi",
        actorId = "emp-preview-0142",
        actorName = "Budi Santoso",
        role = NexRole.EMPLOYEE,
      )
    composeRule.setContent {
      NexHRTheme {
        WorkforceIntelligenceScreen(context = ctx, onBack = {})
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_access_denied_card").assertIsDisplayed()
  }
}
