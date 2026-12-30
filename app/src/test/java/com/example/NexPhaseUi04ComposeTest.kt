package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
class NexPhaseUi04ComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun hr_manager_dashboard_employees_detail_and_processes_tabs_render() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.HR_MANAGER)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = createAuthenticatedTestAuthViewModel(NexRole.HR_MANAGER),
        )
      }
    }

    composeTestRule.waitForIdle()
    // Dashboard with 9 summary tiles & 5 bottom nav destinations
    composeTestRule.onNodeWithText("Halo, Dina Aulia").assertIsDisplayed()
    composeTestRule.onNodeWithText("Ringkasan Administrasi HR").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_hr_beranda").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_hr_karyawan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_hr_proses").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_hr_organisasi").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_hr_profil").assertIsDisplayed()

    // Directory -> Employee Detail (masked NIK/NPWP) -> Kepegawaian tab -> Back
    composeTestRule.onNodeWithTag("nav_hr_karyawan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Data Karyawan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("hr_emp_emp-preview-0142").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("NIK (Masked PDP)").assertIsDisplayed()
    composeTestRule.onNodeWithText("3174********0142").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_kepegawaian").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("PKWTT").assertIsDisplayed()
    composeTestRule.onNodeWithTag("hr_emp_detail_back").performClick()
    composeTestRule.waitForIdle()

    // Processes hub tabs
    composeTestRule.onNodeWithTag("nav_hr_proses").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Proses & Administrasi HR").assertIsDisplayed()
    composeTestRule.onNodeWithTag("hr_proc_hrp-1").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_kontrak").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hr_contract_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_dokumen").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hr_document_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_onboarding").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hr_onboarding_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_offboarding").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hr_offboarding_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_rekrutmen").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hr_recruitment_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_kasus").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hr_case_case-assigned-1").assertIsDisplayed()
    composeTestRule.onNodeWithTag("hr_case_case-unassigned-secret").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun hr_manager_organization_analytics_regulatory_and_switch_to_admin_and_employee() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.HR_MANAGER)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = createAuthenticatedTestAuthViewModel(NexRole.HR_MANAGER),
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_hr_organisasi").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Organisasi & Kepatuhan").assertIsDisplayed()
    composeTestRule.onNodeWithText("PT Nusantara Digital Grup").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_analitik").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Ekspor Laporan HR (Server)").assertIsDisplayed()
    composeTestRule.onAllNodesWithText("Not Available").onFirst().assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_regulasi").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("UU 27 Tahun 2022").assertIsDisplayed()
    composeTestRule.onAllNodesWithText("Perlu Verifikasi").onFirst().assertIsDisplayed()

    // Profile toggle HR Manager -> HR Admin
    composeTestRule.onNodeWithTag("nav_hr_profil").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hr_profile_context_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("hr_toggle_admin_manager_btn").performClick()
    composeTestRule.waitForIdle()

    // Verify HR Admin restricted analytics & read-only org banner
    composeTestRule.onNodeWithTag("nav_hr_organisasi").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tab_struktur").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Mode hanya-baca: perubahan struktur memerlukan izin hr.org.manage.").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_analitik").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Akses analitik HR dibatasi: izin hr.analytics.view diperlukan (tersedia pada HR Manager).").assertIsDisplayed()

    // Verify HR Admin only sees assigned case, NOT unassigned case
    composeTestRule.onNodeWithTag("nav_hr_proses").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tab_kasus").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hr_case_case-assigned-1").assertIsDisplayed()
    composeTestRule.onNodeWithTag("hr_case_case-unassigned-secret").assertDoesNotExist()

    // Switch back to Employee mode
    composeTestRule.onNodeWithTag("nav_hr_profil").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hr_switch_employee_btn").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodesWithText("Selamat Pagi, Budi").onFirst().assertIsDisplayed()
  }
}
