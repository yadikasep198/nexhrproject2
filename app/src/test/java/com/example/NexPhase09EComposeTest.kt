package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.copilot.core.domain.CopilotContext
import com.example.feature.copilot.core.domain.CopilotPageContext
import com.example.feature.copilot.presentation.CopilotHubScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase09EComposeTest {

  @get:Rule val composeRule = createComposeRule()

  @Test
  fun employee_copilotFlowShowsBlockedProviderStatus_masksPii_submitsFeedback_andIsolatesRagSources() {
    val empCtx = CopilotContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyName = "PT Nusantara Teknologi",
      actorEmployeeId = "emp-preview-0142",
      actorName = "Budi Santoso",
      role = NexRole.EMPLOYEE,
      pageContext = CopilotPageContext.PAYSLIP,
    )
    composeRule.setContent {
      NexHRTheme {
        CopilotHubScreen(context = empCtx, onBack = {})
      }
    }
    composeRule.waitForIdle()

    // Honest BLOCKED external provider banner & suggested prompt visible
    composeRule.onNodeWithText("BLOCKED").assertIsDisplayed()
    composeRule.onNodeWithTag("cop_suggest_0").assertIsDisplayed()

    // Employee must NOT see Governance tab
    assertTrue(composeRule.onAllNodesWithTag("tab_tatakelola").fetchSemanticsNodes().isEmpty())

    // Enter prompt containing NIK to verify PII minimization banner + AI reply
    composeRule.onNodeWithTag("cop_prompt_input").performScrollTo().performTextInput("Jelaskan slip gaji saya dengan NIK 3171020304950001")
    composeRule.onNodeWithTag("cop_send_btn").performScrollTo().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("cop_msg_ai").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithText("Perlindungan UU PDP 27/2022: 1 data sensitif disamarkan sebelum diproses.").fetchSemanticsNodes().isNotEmpty())

    // Submit helpful feedback
    composeRule.onNodeWithTag("cop_fb_up").performScrollTo().performClick()
    composeRule.waitForIdle()

    // Verify RAG Sources tab hides cross-tenant document
    composeRule.onNodeWithTag("tab_sumber").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("cop_sources_list").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("cop_doc_doc-other-tenant").fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun tenantOwner_canAccessGovernanceTab_andToggleAiSwitch() {
    val ownerCtx = CopilotContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyName = "PT Nusantara Teknologi",
      actorEmployeeId = "usr-owner-01",
      actorName = "Hendra Wijaya",
      role = NexRole.TENANT_OWNER,
      pageContext = CopilotPageContext.TENANT_ADMIN,
    )
    composeRule.setContent {
      NexHRTheme {
        CopilotHubScreen(context = ownerCtx, onBack = {}, initialTab = "tatakelola")
      }
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("cop_gov_card").assertIsDisplayed()
    composeRule.onNodeWithTag("cop_enable_switch").performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun platformSuperAdmin_seesAccessDeniedCard() {
    val superCtx = CopilotContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyName = "Platform",
      actorEmployeeId = "sa-01",
      actorName = "Super Admin",
      role = NexRole.PLATFORM_SUPER_ADMIN,
    )
    composeRule.setContent {
      NexHRTheme {
        CopilotHubScreen(context = superCtx, onBack = {})
      }
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("cop_access_denied_card").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("cop_chat_list").fetchSemanticsNodes().isEmpty())
  }
}
