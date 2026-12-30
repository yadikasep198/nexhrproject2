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
import com.example.core.model.NexRole
import com.example.feature.auth.presentation.UnifiedAuthPortalScreen
import com.example.feature.auth.presentation.UnifiedAuthViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase01AComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun unified_auth_portal_enforces_web_only_super_admin_block_login_and_tenant_switching() {
    var appliedRole: NexRole? = null
    composeTestRule.setContent {
      NexHRTheme {
        val vm = UnifiedAuthViewModel()
        UnifiedAuthPortalScreen(
          onBack = {},
          onApplyAuthorizedRoleAndTenant = { _, _, role -> appliedRole = role },
          authViewModel = vm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("unified_iam_portal").assertIsDisplayed()
    composeTestRule.onNodeWithText("Sandbox Lokal").assertIsDisplayed()

    // 1. Attempt Platform Super Admin login from Android -> MUST BE REJECTED
    composeTestRule.onNodeWithTag("iam_portal_list").performScrollToNode(hasTestTag("iam_fill_super_admin"))
    composeTestRule.onNodeWithTag("iam_fill_super_admin").performClick()
    composeTestRule.onNodeWithTag("iam_login_submit").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("iam_status_banner").assertIsDisplayed()
    composeTestRule.onNodeWithText("Platform Super Admin hanya dapat diakses melalui portal web terpisah — diblokir di Android.").assertIsDisplayed()

    // 2. Log in as multi-tenant user Budi Santoso -> verify active session & switch tenant
    composeTestRule.onNodeWithTag("iam_portal_list").performScrollToNode(hasTestTag("iam_fill_multitenant_user"))
    composeTestRule.onNodeWithTag("iam_fill_multitenant_user").performClick()
    composeTestRule.onNodeWithTag("iam_login_submit").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("iam_active_session_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Budi Santoso").assertIsDisplayed()
    composeTestRule.onNodeWithTag("iam_portal_list").performScrollToNode(hasTestTag("iam_switch_tenant_tenant-ndg-002"))
    composeTestRule.onNodeWithTag("iam_switch_tenant_tenant-ndg-002").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Supervisor • Tim Langsung").assertIsDisplayed()

    composeTestRule.onNodeWithTag("iam_portal_list").performScrollToNode(hasTestTag("iam_apply_shell"))
    composeTestRule.onNodeWithTag("iam_apply_shell").performClick()
    assertEquals(NexRole.SUPERVISOR, appliedRole)
  }

  @Test
  fun unified_auth_portal_supports_company_owner_registration_and_honest_mfa_email_status() {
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

    // Switch to Daftar & Undangan -> register a new Company Owner & provision
    composeTestRule.onNodeWithTag("tab_daftar").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("iam_reg_legal").performTextInput("PT Sinar Harapan Jaya")
    composeTestRule.onNodeWithTag("iam_reg_display").performTextInput("Sinar Harapan")
    composeTestRule.onNodeWithTag("iam_reg_owner").performTextInput("Hendra Gunawan")
    composeTestRule.onNodeWithTag("iam_reg_email").performTextInput("hendra@sinarharapan.id")
    composeTestRule.onNodeWithTag("iam_reg_password").performTextInput("Hendra#Secure2026!")
    composeTestRule.onNodeWithTag("iam_portal_list").performScrollToNode(hasTestTag("iam_reg_submit"))
    composeTestRule.onNodeWithTag("iam_reg_submit").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("iam_portal_list").performScrollToNode(hasTestTag("iam_reg_provision"))
    composeTestRule.onNodeWithTag("iam_reg_provision").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Tenant Sinar Harapan diprovisioning dengan TENANT_OWNER aktif (non-karyawan default).").assertIsDisplayed()

    // Switch to Keamanan & Audit -> verify Web-Only notice, honest MFA/Email readiness & audit entries
    composeTestRule.onNodeWithTag("tab_keamanan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("iam_web_only_notice").assertIsDisplayed()
    composeTestRule.onNodeWithTag("iam_portal_list").performScrollToNode(hasTestTag("iam_mfa_check"))
    composeTestRule.onNodeWithTag("iam_mfa_check").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("NOT_CONFIGURED: Layanan TOTP MFA Supabase Auth belum dikonfigurasi pada proyek live.").assertIsDisplayed()
  }
}
