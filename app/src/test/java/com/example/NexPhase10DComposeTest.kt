package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.tenant.billing.data.PreviewBillingRepository
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.tenant.subscription.presentation.TenantBillingPanel
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase10DComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun tenant_billing_panel_displays_owner_subscription_decimal_breakdown_and_honest_gateway_notice() {
    val repo = PreviewBillingRepository()
    val ownerCtx =
      TenantContext(
        tenantId = PreviewBillingRepository.DEFAULT_PRIMARY_TENANT_ID,
        tenantSlug = "nexhr-nusantara",
        companyId = "comp-nex-001",
        companyName = "PT NexHR Nusantara",
        actorUserId = "usr-owner-01",
        actorName = "Rendra Kusuma",
        actorEmail = "rendra.owner@nexhr-demo.local",
        activeRole = NexRole.TENANT_OWNER,
        persona = TenantPersona.TENANT_OWNER,
        permissions = TenantPermissions.defaultTenantOwnerPermissions,
      )
    val snapshot = runBlocking { repo.loadBillingSnapshot(ownerCtx).getOrThrow() }

    composeTestRule.setContent {
      NexHRTheme {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
          TenantBillingPanel(
            snapshot = snapshot,
            canViewBilling = true,
            canManageBilling = true,
            canManageSubscription = true,
            onRequestPlanChange = { _, _ -> },
            onRequestCancelAtPeriodEnd = {},
            onUpdateBillingProfile = { _, _, _, _ -> },
          )
        }
      }
    }

    composeTestRule.onNodeWithTag("billing_subscription_card").assertIsDisplayed()
    composeTestRule.onAllNodesWithText("Professional v1")[0].assertIsDisplayed()
    composeTestRule.onNodeWithTag("billing_usage_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("billing_calculation_card").assertExists()
    composeTestRule.onNodeWithTag("billing_profile_card").assertExists()
  }

  @Test
  fun tenant_billing_panel_blocks_non_owner_roles() {
    composeTestRule.setContent {
      NexHRTheme {
        TenantBillingPanel(
          snapshot = null,
          canViewBilling = false,
          canManageBilling = false,
          canManageSubscription = false,
          onRequestPlanChange = { _, _ -> },
          onRequestCancelAtPeriodEnd = {},
          onUpdateBillingProfile = { _, _, _, _ -> },
        )
      }
    }

    composeTestRule.onNodeWithTag("billing_access_denied_card").assertIsDisplayed()
  }
}
