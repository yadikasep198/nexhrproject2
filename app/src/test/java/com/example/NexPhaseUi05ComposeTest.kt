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
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class NexPhaseUi05ComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun payroll_admin_five_tab_flow_explainability_components_reports_and_switch_personas() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.PAYROLL_ADMIN)
    val authVm = createAuthenticatedTestAuthViewModel(
      role = NexRole.PAYROLL_ADMIN,
      fullName = "Maya Wijaya",
      liveSupabaseConfigured = false,
    )
    assertFalse(authVm.uiState.value.isLiveSupabaseConfigured)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = authVm,
        )
      }
    }

    composeTestRule.waitForIdle()
    // Dashboard with 9 summary tiles, pipeline, and exceptions
    composeTestRule.onNodeWithText("Halo, Maya Wijaya").assertIsDisplayed()
    composeTestRule.onNodeWithText("Ringkasan Payroll & Keuangan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_pay_beranda").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_pay_payroll").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_pay_komponen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_pay_laporan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_pay_profil").assertIsDisplayed()

    // Payroll -> Kalkulasi -> open Payroll Explainability sheet
    composeTestRule.onNodeWithTag("nav_pay_payroll").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Proses & Pembayaran Payroll").assertIsDisplayed()
    composeTestRule.onNodeWithTag("payroll_res_emp-preview-0142").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Payroll Explainability — Budi Santoso").assertIsDisplayed()
    composeTestRule.onNodeWithText("Tutup").performClick()
    composeTestRule.waitForIdle()

    // Payroll -> Approval (Admin cannot approve!)
    composeTestRule.onNodeWithTag("tab_approval").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Persetujuan memerlukan peran Finance Manager / Payroll Approver (payroll.approve).").assertIsDisplayed()

    // Payroll -> Pembayaran (honest manual mode)
    composeTestRule.onNodeWithTag("tab_pembayaran").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("payroll_payment_list").assertIsDisplayed()

    // Komponen -> Profil Gaji -> THR & Klaim -> Koreksi
    composeTestRule.onNodeWithTag("nav_pay_komponen").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("payroll_components_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_profil").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("payroll_prof_emp-preview-0142").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_thr").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("THR Keagamaan (Permenaker 6/2016)").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_koreksi").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("payroll_corrections_list").assertIsDisplayed()

    // Laporan -> Audit -> Regulasi ID
    composeTestRule.onNodeWithTag("nav_pay_laporan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("payroll_reports_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_audit").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("payroll_audit_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_regulasi").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("PP 58 Tahun 2023").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun finance_manager_can_see_approve_button_and_accounting_journal_then_switch_to_employee() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.FINANCE)
    val authVm = createAuthenticatedTestAuthViewModel(
      role = NexRole.FINANCE,
      fullName = "Hendra Pratama",
      liveSupabaseConfigured = false,
    )
    assertFalse(authVm.uiState.value.isLiveSupabaseConfigured)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = authVm,
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Halo, Hendra Pratama").assertIsDisplayed()

    // Finance Manager sees Setujui & Kunci button on Pending Approval run
    composeTestRule.onNodeWithTag("nav_pay_payroll").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tab_approval").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("payroll_approve_run_run-2026-12").assertIsDisplayed()

    // Finance Manager sees Accounting Journal allocation preview
    composeTestRule.onNodeWithTag("nav_pay_laporan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Fondasi Jurnal Akuntansi Payroll (Export Only)").assertIsDisplayed()

    // Switch back to Employee mode
    composeTestRule.onNodeWithTag("nav_pay_profil").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("payroll_profile_context_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("pay_switch_employee_btn").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    // Role switching returns to the Employee dashboard. Assert its stable root
    // component rather than a greeting that is not part of this dashboard layout.
    composeTestRule.onNodeWithTag("emp_home_lazy_list").assertIsDisplayed()
  }
}
