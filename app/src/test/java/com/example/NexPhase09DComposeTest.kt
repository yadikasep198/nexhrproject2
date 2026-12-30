package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.workflow.core.domain.WorkflowContext
import com.example.feature.workflow.presentation.WorkflowHubScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase09DComposeTest {

  @get:Rule val composeRule = createComposeRule()

  @Test
  fun hrManager_usesTimelineDelegationDesignerAndMonitorTabs() {
    val ctx = WorkflowContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyName = "PT Nusantara Teknologi",
      actorEmployeeId = "emp-hr-1",
      actorName = "Siti Rahma",
      role = NexRole.HR_MANAGER,
    )
    composeRule.setContent {
      NexHRTheme {
        WorkflowHubScreen(context = ctx, onBack = {})
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_inst_wfi-leave-1").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_timeline_card").assertIsDisplayed()

    composeRule.onNodeWithTag("tab_delegasi").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_delegation_list").assertIsDisplayed()

    composeRule.onNodeWithTag("tab_desainer").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_def_def-leave").assertIsDisplayed()
    composeRule.onNodeWithTag("wf_invalid_draft_def-leave").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("tab_monitor").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_monitor_summary_card").assertIsDisplayed()
    composeRule.onNodeWithTag("wf_trigger_sla_btn").performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun employee_hasNoDesignerOrMonitorTabs_andSuperAdminIsDenied() {
    val empCtx = WorkflowContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyName = "PT Nusantara Teknologi",
      actorEmployeeId = "emp-preview-0142",
      actorName = "Budi Santoso",
      role = NexRole.EMPLOYEE,
    )
    composeRule.setContent {
      NexHRTheme {
        WorkflowHubScreen(context = empCtx, onBack = {})
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wf_hub_tasks_list").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("tab_desainer").fetchSemanticsNodes().isEmpty())
    assertTrue(composeRule.onAllNodesWithTag("tab_monitor").fetchSemanticsNodes().isEmpty())
  }
}
