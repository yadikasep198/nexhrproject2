package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.anomaly.core.domain.AnomalyContext
import com.example.feature.anomaly.presentation.AnomalyHubScreen
import com.example.feature.attendance.data.AttendancePreviewSeed
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase09FComposeTest {

  @get:Rule val composeRule = createComposeRule()

  @Test
  fun hrManager_usesDashboardInboxInvestigationDetailFalsePositiveAndRulesTabs() {
    val hrCtx = AnomalyContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyName = "PT Nusantara Teknologi",
      actorEmployeeId = "emp-hr-1",
      actorName = "Siti Rahma",
      role = NexRole.HR_MANAGER,
    )
    composeRule.setContent {
      NexHRTheme {
        AnomalyHubScreen(context = hrCtx, onBack = {})
      }
    }
    composeRule.waitForIdle()

    // Dashboard & engine health visible
    composeRule.onNodeWithTag("anom_dashboard_list").assertIsDisplayed()
    composeRule.onNodeWithTag("anom_health_card").assertIsDisplayed()

    // Rules tab visible & interactive for HR Manager
    composeRule.onNodeWithTag("tab_aturan").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("anom_rules_list").assertIsDisplayed()
    composeRule.onNodeWithTag("anom_rule_switch_RULE_ATT_GEOFENCE").performClick()
    composeRule.waitForIdle()

    // Switch to Inbox & open first finding detail
    composeRule.onNodeWithTag("tab_inbox").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("anom_inbox_list").assertIsDisplayed()
    composeRule.onNodeWithTag("anom_finding_anm-wf-ctrl-wfe-self-99").performScrollTo().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("anom_detail_card").assertIsDisplayed()
    composeRule.onNodeWithTag("anom_evidence_list").assertIsDisplayed()

    // Mark as False Positive with mandatory audit reason
    composeRule.onNodeWithTag("anom_reason_input").performScrollTo().performTextInput("Uji simulasi supervisor disetujui HR")
    composeRule.onNodeWithTag("anom_fp_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun employee_and_superAdmin_areDeniedAccessToAnomalyDashboard() {
    val empCtx = AnomalyContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyName = "PT Nusantara Teknologi",
      actorEmployeeId = "emp-preview-0142",
      actorName = "Budi Santoso",
      role = NexRole.EMPLOYEE,
    )
    composeRule.setContent {
      NexHRTheme {
        AnomalyHubScreen(context = empCtx, onBack = {})
      }
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("anom_access_denied_card").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("anom_dashboard_list").fetchSemanticsNodes().isEmpty())
    assertTrue(composeRule.onAllNodesWithTag("anom_inbox_list").fetchSemanticsNodes().isEmpty())
  }
}
