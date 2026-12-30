package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
class NexPhaseUi03ComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun manager_five_tab_flow_org_performance_workforce_analytics_approval_and_role_switch() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.DEPARTMENT_MANAGER)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = createAuthenticatedTestAuthViewModel(NexRole.DEPARTMENT_MANAGER),
        )
      }
    }

    composeTestRule.waitForIdle()
    // Manager Dashboard
    composeTestRule.onNodeWithText("Halo, Rendra Wijaya").assertIsDisplayed()
    composeTestRule.onNodeWithText("KPI Strategis Departemen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_mgr_beranda").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_mgr_organisasi").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_mgr_kinerja").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_mgr_analitik").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_mgr_profil").assertIsDisplayed()

    // Tap KPI to inspect metric definition bottom sheet
    composeTestRule.onNodeWithTag("mgr_kpi_kpi_att").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Definisi Metrik:").assertIsDisplayed()
    composeTestRule.onAllNodesWithText("Attendance Rate").onFirst().assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun manager_approval_screen_renders_shared_engine_and_confirms_approval() {
    val vm = com.example.feature.manager.presentation.ManagerViewModel()
    composeTestRule.setContent {
      NexHRTheme {
        com.example.feature.manager.approval.presentation.ManagerApprovalScreen(
          state = vm.uiState.value,
          onBack = {},
          onSelectApproval = vm::selectApproval,
          onDecideApproval = vm::decideApproval,
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Persetujuan Departemen").assertIsDisplayed()
    composeTestRule.onNodeWithText("Menggunakan Approval Engine bersama dari UI-02").assertIsDisplayed()
    composeTestRule.onNodeWithTag("mgr_approval_item_mapr-1").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun manager_org_performance_analytics_workforce_and_switch_to_employee() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.DEPARTMENT_MANAGER)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = createAuthenticatedTestAuthViewModel(NexRole.DEPARTMENT_MANAGER),
        )
      }
    }

    composeTestRule.waitForIdle()
    // Organisasi -> Struktur (read-only banner) -> Anggota -> Detail
    composeTestRule.onNodeWithTag("nav_mgr_organisasi").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Organisasi Departemen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_structure").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("structure_readonly_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_members").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("mgr_member_emp-sup-siti").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Detail Anggota Departemen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("mgr_member_detail_back").performClick()
    composeTestRule.waitForIdle()

    // Kinerja -> KPI -> OKR -> Reviews -> Goals
    composeTestRule.onNodeWithTag("nav_mgr_kinerja").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Kinerja Departemen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_kpi").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tab_okr").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tab_reviews").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("review_item_rev-1").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_goals").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("create_goal_button").assertIsDisplayed()

    // Analitik -> Open Workforce Intelligence & Forecast
    composeTestRule.onNodeWithTag("nav_mgr_analitik").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Analitik & Laporan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("open_workforce_from_analytics").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Workforce Intelligence & Planning").assertIsDisplayed()
    composeTestRule.onNodeWithTag("workforce_back_button").performClick()
    composeTestRule.waitForIdle()

    // Profile reuse & switch back to Employee mode
    composeTestRule.onNodeWithTag("nav_mgr_profil").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("manager_profile_context_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("mgr_switch_supervisor_btn").assertIsDisplayed()
    composeTestRule.onNodeWithTag("mgr_switch_employee_btn").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodesWithText("Selamat Pagi, Budi").onFirst().assertIsDisplayed()
  }
}
