package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.tenant.governance.data.PreviewGovernanceRepository
import com.example.feature.tenant.users.presentation.TenantGovernancePanel
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase10EComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  private fun ownerContext(): TenantContext =
    TenantContext(
      tenantId = PreviewGovernanceRepository.DEFAULT_PRIMARY_TENANT_ID,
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

  @Test
  fun governance_panel_renders_privileged_ops_roles_admins_policies_and_support_grant_for_owner() {
    val snapshot = runBlocking { PreviewGovernanceRepository().loadSnapshot(ownerContext()).getOrThrow() }

    composeTestRule.setContent {
      NexHRTheme {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
          TenantGovernancePanel(
            snapshot = snapshot,
            canManageRoles = true,
            canManageUsers = true,
            canManageSecurity = true,
            canManagePolicies = true,
            onDuplicateRole = { _, _, _, _ -> },
            onToggleAdminActive = { _, _, _ -> },
            onDecidePrivileged = { _, _, _, _ -> },
            onPublishPolicy = { _, _ -> },
            onRevokeSupportGrant = { _, _ -> },
          )
        }
      }
    }

    composeTestRule.onNodeWithTag("gov_workflow_note_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("gov_priv_priv-001").assertExists()
    composeTestRule.onNodeWithTag("gov_approve_priv-001").assertExists()
    composeTestRule.onNodeWithTag("gov_role_TENANT_OWNER").assertExists()
    composeTestRule.onNodeWithTag("gov_create_role_card").assertExists()
    composeTestRule.onNodeWithTag("gov_admin_mem-ext-auditor-01").assertExists()
    composeTestRule.onNodeWithTag("gov_security_policy_card").assertExists()
    composeTestRule.onNodeWithTag("gov_policy_pol-pay-d1").assertExists()
    composeTestRule.onNodeWithTag("gov_publish_pol-pay-d1").assertExists()
    composeTestRule.onNodeWithTag("gov_support_sup-grant-001").assertExists()
    composeTestRule.onNodeWithTag("gov_revoke_support_sup-grant-001").assertExists()
    composeTestRule.onNodeWithText("Persetujuan Operasi Berisiko Tinggi").assertIsDisplayed()
  }

  @Test
  fun governance_panel_hides_mutation_controls_for_read_only_actor() {
    val snapshot = runBlocking { PreviewGovernanceRepository().loadSnapshot(ownerContext()).getOrThrow() }

    composeTestRule.setContent {
      NexHRTheme {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
          TenantGovernancePanel(
            snapshot = snapshot,
            canManageRoles = false,
            canManageUsers = false,
            canManageSecurity = false,
            canManagePolicies = false,
            onDuplicateRole = { _, _, _, _ -> },
            onToggleAdminActive = { _, _, _ -> },
            onDecidePrivileged = { _, _, _, _ -> },
            onPublishPolicy = { _, _ -> },
            onRevokeSupportGrant = { _, _ -> },
          )
        }
      }
    }

    composeTestRule.onNodeWithTag("gov_approve_priv-001").assertDoesNotExist()
    composeTestRule.onNodeWithTag("gov_create_role_card").assertDoesNotExist()
    composeTestRule.onNodeWithTag("gov_deactivate_mem-ext-auditor-01").assertDoesNotExist()
    composeTestRule.onNodeWithTag("gov_publish_pol-pay-d1").assertDoesNotExist()
    composeTestRule.onNodeWithTag("gov_revoke_support_sup-grant-001").assertDoesNotExist()
  }
}
