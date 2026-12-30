package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.tenant.support.data.PreviewOnboardingSupportRepository
import com.example.feature.tenant.support.presentation.TenantSupportOnboardingScreen
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase10FComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  private fun ownerContext(): TenantContext =
    TenantContext(
      tenantId = PreviewOnboardingSupportRepository.DEFAULT_PRIMARY_TENANT_ID,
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
  fun support_hub_renders_onboarding_help_center_and_never_exposes_internal_ticket_notes() {
    val snapshot = runBlocking { PreviewOnboardingSupportRepository().loadSnapshot(ownerContext()).getOrThrow() }

    composeTestRule.setContent {
      NexHRTheme {
        TenantSupportOnboardingScreen(
          snapshot = snapshot,
          canManageCompany = true,
          canManageUsers = true,
          onToggleStage = { _, _ -> },
          onApplyTemplate = { _, _ -> },
          onCompleteTask = { _, _ -> },
          onRunCsvImport = { _, _, _ -> },
          onSearchKb = {},
          onKbHelpful = { _, _ -> },
          onCreateTicket = { _, _, _, _ -> },
          onReplyTicket = { _, _ -> },
          onCloseTicket = { _, _ -> },
          onSubmitFeedback = { _, _, _ -> },
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("onb_journey_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Perjalanan Onboarding (16 Tahap)").assertIsDisplayed()
    composeTestRule.onNodeWithText("Bantuan").performClick()
    composeTestRule.onNodeWithTag("kb_article_mulai-setup-perusahaan").assertExists()
    composeTestRule.onNodeWithText("Draft Catatan Teknis Rekonsiliasi Payroll").assertDoesNotExist()

    composeTestRule.onNodeWithText("Tiket").performClick()
    composeTestRule.onNodeWithTag("support_ticket_NX-2026-0101").assertExists()
    composeTestRule.onNodeWithText("INTERNAL_SECRET_NOTE", substring = true).assertDoesNotExist()
  }

  @Test
  fun support_hub_hides_import_and_template_mutations_for_read_only_actor() {
    val snapshot = runBlocking { PreviewOnboardingSupportRepository().loadSnapshot(ownerContext()).getOrThrow() }

    composeTestRule.setContent {
      NexHRTheme {
        TenantSupportOnboardingScreen(
          snapshot = snapshot,
          canManageCompany = false,
          canManageUsers = false,
          onToggleStage = { _, _ -> },
          onApplyTemplate = { _, _ -> },
          onCompleteTask = { _, _ -> },
          onRunCsvImport = { _, _, _ -> },
          onSearchKb = {},
          onKbHelpful = { _, _ -> },
          onCreateTicket = { _, _, _, _ -> },
          onReplyTicket = { _, _ -> },
          onCloseTicket = { _, _ -> },
          onSubmitFeedback = { _, _, _ -> },
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("onb_apply_IND_MANUFACTURING").assertDoesNotExist()
    composeTestRule.onNodeWithText("Impor Data").performClick()
    composeTestRule.onNodeWithTag("csv_run_import_btn").assertDoesNotExist()
  }
}
