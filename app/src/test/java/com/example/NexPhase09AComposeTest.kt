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
import com.example.feature.regulatory.core.data.PreviewRegulatoryRepository
import com.example.feature.regulatory.core.domain.RegulatoryContext
import com.example.feature.regulatory.presentation.RegulatoryViewModel
import com.example.feature.regulatory.presentation.RegulatoryIntelligenceScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class NexPhase09AComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun hr_manager_regulatory_intelligence_five_tab_flow_and_honest_disclaimers() {
    val ctx = RegulatoryContext("tenant-nex-demo", "PT NexHR Nusantara", "u-hr-mgr", "Ratna Dewi", NexRole.HR_MANAGER)
    composeTestRule.setContent {
      NexHRTheme {
        RegulatoryIntelligenceScreen(context = ctx, viewModel = RegulatoryViewModel(repository = PreviewRegulatoryRepository()))
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Regulatory Intelligence ID").assertIsDisplayed()
    composeTestRule.onNodeWithText("Metrik Riil Registri & Tinjauan").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_registri").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("reg_src_reg-uu-13-2003").assertIsDisplayed()
    composeTestRule.onAllNodesWithText("Menunggu Verifikasi").onFirst().assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_dampak").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("reg_imp_imp-pay-01").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_aksi").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("reg_anl_anl-01").assertIsDisplayed()
    composeTestRule.onNodeWithText("Analisis Awal — Belum Diverifikasi Hukum").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_riwayat").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Perubahan Terdeteksi & Audit Log").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun employee_is_blocked_from_internal_regulatory_assessments() {
    val empCtx = RegulatoryContext("tenant-nex-demo", "PT NexHR Nusantara", "u-emp", "Budi Santoso", NexRole.EMPLOYEE)
    composeTestRule.setContent {
      NexHRTheme {
        RegulatoryIntelligenceScreen(context = empCtx, viewModel = RegulatoryViewModel(repository = PreviewRegulatoryRepository()))
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("reg_access_denied_card").assertIsDisplayed()
  }
}
