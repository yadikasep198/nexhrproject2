package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.core.designsystem.theme.NexHRTheme
import com.example.feature.auth.presentation.UnifiedAuthPortalScreen
import com.example.feature.auth.presentation.UnifiedAuthViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase01BComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun auth_portal_displays_12_state_card_owner_activation_and_honest_blocked_state() {
    composeTestRule.setContent {
      NexHRTheme {
        val vm = UnifiedAuthViewModel()
        UnifiedAuthPortalScreen(
          onBack = {},
          onApplyAuthorizedRoleAndTenant = { _, _, _ -> },
          authViewModel = vm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("iam_auth_state_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Belum Masuk").assertIsDisplayed()
    composeTestRule.onNodeWithText("BLOCKED — Proyek Supabase Live Belum Dikonfigurasi").assertIsDisplayed()

    // Navigate to Daftar & Undangan -> verify owner activation card is present and validates input
    composeTestRule.onNodeWithTag("tab_daftar").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("iam_portal_list").performScrollToNode(hasTestTag("iam_owner_activate_card"))
    composeTestRule.onNodeWithTag("iam_owner_activate_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("iam_owner_act_token").performTextInput("invalid-token-123")
    composeTestRule.onNodeWithTag("iam_owner_act_email").performTextInput("owner@invalid.id")
    composeTestRule.onNodeWithTag("iam_owner_act_name").performTextInput("Test Owner")
    composeTestRule.onNodeWithTag("iam_owner_act_password").performTextInput("Valid#Pass2026!")
    composeTestRule.onNodeWithTag("iam_portal_list").performScrollToNode(hasTestTag("iam_owner_act_submit"))
    composeTestRule.onNodeWithTag("iam_owner_act_submit").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("iam_portal_list").performScrollToNode(hasTestTag("iam_status_banner"))
    composeTestRule.onNodeWithText("Token aktivasi pemilik tidak valid.").assertIsDisplayed()
  }
}
