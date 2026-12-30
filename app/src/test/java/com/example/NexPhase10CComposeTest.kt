package com.example

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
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
import com.example.feature.tenant.lifecycle.data.PreviewTenantLifecycleRepository
import com.example.feature.tenant.subscription.presentation.TenantLifecyclePanel
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase10CComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun tenant_lifecycle_panel_renders_state_owner_separation_onboarding_and_exports() {
    val repo = PreviewTenantLifecycleRepository()
    val ctx =
      TenantContext(
        tenantId = PreviewTenantLifecycleRepository.DEFAULT_PRIMARY_TENANT_ID,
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
    val snapshot = runBlocking { repo.loadLifecycleSnapshot(ctx).getOrThrow() }

    composeTestRule.setContent {
      NexHRTheme {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
          TenantLifecyclePanel(
            snapshot = snapshot,
            canManageCompany = true,
            canRequestExport = true,
            canExportPayroll = true,
            canManageClosure = true,
            onToggleOnboardingStep = { _, _ -> },
            onApplyTemplate = {},
            onRequestOwnerRecovery = { _, _, _ -> },
            onRequestTenantClosure = { _, _ -> },
            onCancelClosure = { _, _ -> },
            onCreateExportJob = {},
          )
        }
      }
    }

    composeTestRule.onNodeWithTag("lifecycle_state_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Siklus Hidup Tenant").assertIsDisplayed()
    composeTestRule.onNodeWithText("Aktif").assertIsDisplayed()
    composeTestRule.onNodeWithTag("lifecycle_owner_separation_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Pemisahan Owner vs Karyawan Aktif").assertIsDisplayed()
    composeTestRule.onNodeWithTag("lifecycle_onboarding_progress").assertExists()
    composeTestRule.onNodeWithTag("lifecycle_create_export_btn").assertExists()
    composeTestRule.onNodeWithTag("lifecycle_events_list").assertExists()
  }
}
