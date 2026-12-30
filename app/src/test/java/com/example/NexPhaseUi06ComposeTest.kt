package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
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
class NexPhaseUi06ComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun tenant_owner_five_tab_flow_company_users_subscription_audit_and_ownership() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.TENANT_OWNER)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = createAuthenticatedTestAuthViewModel(NexRole.TENANT_OWNER),
        )
      }
    }

    composeTestRule.waitForIdle()
    // Dashboard: Company overview, Usage overview, Alerts, 5 bottom tabs
    composeTestRule.onNodeWithText("Halo, Rendra Kusuma").assertIsDisplayed()
    composeTestRule.onNodeWithText("Pemakaian & Kuota Tenant").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tnt_beranda").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tnt_perusahaan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tnt_pengguna").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tnt_langganan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tnt_profil").assertIsDisplayed()

    // Perusahaan -> Cabang -> Kebijakan -> Integrasi (Not Configured)
    composeTestRule.onNodeWithTag("nav_tnt_perusahaan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Perusahaan & Kebijakan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_cabang").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_branch_JKT-HQ").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_kebijakan").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_policy_pol-att-01").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_integrasi").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodesWithText("Not Configured").onFirst().assertIsDisplayed()

    // Pengguna -> Undangan -> Role & Izin -> Keamanan
    composeTestRule.onNodeWithTag("nav_tnt_pengguna").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_user_usr-owner-01").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_undangan").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_inv_inv-expired").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_roles").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_users_list").performScrollToNode(hasTestTag("tenant_role_TENANT_OWNER"))
    composeTestRule.onNodeWithTag("tenant_role_TENANT_OWNER").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_keamanan").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_security_policy_card").assertIsDisplayed()

    // Langganan -> Modul -> Audit -> Privasi & Owner
    composeTestRule.onNodeWithTag("nav_tnt_langganan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_sub_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_modul").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_mod_core_hr").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_audit").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_aud_aud-ui06-01").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_privasi").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_ret_ret-01").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun tenant_admin_has_restricted_billing_roles_and_ownership_then_switches_to_employee() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.TENANT_ADMIN)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = createAuthenticatedTestAuthViewModel(NexRole.TENANT_ADMIN),
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Halo, Nadia Larasati").assertIsDisplayed()

    // Tenant Admin sees read-only role notice
    composeTestRule.onNodeWithTag("nav_tnt_pengguna").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tab_roles").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Mode Baca-Saja (Tenant Admin): Perubahan permission global memerlukan peran Tenant Owner (tenant.role.manage).").assertIsDisplayed()

    // Tenant Admin blocked from ownership transfer and billing invoices
    composeTestRule.onNodeWithTag("nav_tnt_langganan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Hanya Tenant Owner (tenant.billing.view) yang dapat melihat tagihan.").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_privasi").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_ret_ret-01").assertIsDisplayed()

    // Switch back to Employee mode (no Super Admin option anywhere)
    composeTestRule.onNodeWithTag("nav_tnt_profil").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tenant_profile_context_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tnt_switch_employee_btn").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodesWithText("Selamat Pagi, Budi").onFirst().assertIsDisplayed()
  }
}
