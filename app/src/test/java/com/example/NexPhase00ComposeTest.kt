package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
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
class NexPhase00ComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun tenant_owner_opens_org_builder_inspects_demo_then_switches_to_blank_custom_tenant() {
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
    composeTestRule.onNodeWithTag("nav_tnt_perusahaan").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("tab_organisasi").performScrollTo().performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("tenant_org_builder_panel").assertIsDisplayed()
    composeTestRule.onNodeWithText("PT Nusa Manufaktur Indonesia").assertIsDisplayed()
    composeTestRule.onNodeWithText("DEMO SINTETIS").assertIsDisplayed()
    composeTestRule
      .onNodeWithText("Cabang: 2 • Divisi: 2 • Dept: 10 • Jabatan: 20 • Level: 4 • Karyawan: 20")
      .assertIsDisplayed()

    // Collapse/expand org chart root node (Commercial Director Kevin Gunawan)
    composeTestRule
      .onNodeWithTag("tenant_company_list")
      .performScrollToNode(hasTestTag("org_chart_node_nmi-emp-17"))
    composeTestRule.onNodeWithTag("org_chart_node_nmi-emp-17").assertIsDisplayed()

    // Scroll back to top of LazyColumn item 0 and create isolated empty custom tenant
    composeTestRule.onNodeWithTag("tenant_company_list").performScrollToIndex(0)
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("btn_create_blank_tenant").performScrollTo().performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithText("PT Pelanggan Baru").assertIsDisplayed()
    composeTestRule.onNodeWithText("CUSTOM TENANT").assertIsDisplayed()
    composeTestRule
      .onNodeWithText("Cabang: 0 • Divisi: 0 • Dept: 0 • Jabatan: 0 • Level: 0 • Karyawan: 0")
      .assertIsDisplayed()

    // Scroll past the templates card so tpl_chip_RETAIL sits safely above any bottom snackbar overlay
    composeTestRule.onNodeWithTag("org_chart_search_input").performScrollTo()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tpl_chip_RETAIL").performScrollTo().performClick()
    composeTestRule.waitForIdle()

    composeTestRule
      .onNodeWithText("Cabang: 2 • Divisi: 0 • Dept: 3 • Jabatan: 2 • Level: 3 • Karyawan: 0")
      .performScrollTo()
      .assertIsDisplayed()
  }
}
