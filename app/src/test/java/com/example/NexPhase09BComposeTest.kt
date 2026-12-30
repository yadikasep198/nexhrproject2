package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.payroll.explainability.core.domain.ExplainabilityContext
import com.example.feature.payroll.explainability.presentation.EmployeePayslipIntelligenceSection
import com.example.feature.payroll.explainability.presentation.PayrollExplainabilityHubScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase09BComposeTest {

  @get:Rule val composeRule = createComposeRule()

  @Test
  fun payrollExplainabilityHub_traceSimulationAndVarianceTabsRender() {
    val ctx =
      ExplainabilityContext(
        tenantId = AttendancePreviewSeed.TENANT_ID,
        companyName = "PT Nusantara Teknologi",
        actorEmployeeId = "emp-pay-1",
        actorName = "Hendra Pratama",
        role = NexRole.PAYROLL_ADMIN,
      )
    composeRule.setContent {
      NexHRTheme {
        PayrollExplainabilityHubScreen(context = ctx, onBack = {})
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("expl_trace_list").performScrollToNode(hasTestTag("trace_card_BASIC"))
    composeRule.onNodeWithTag("trace_card_BASIC").assertIsDisplayed()

    // Switch to Simulasi tab and execute an isolated simulation
    composeRule.onNodeWithTag("tab_simulasi").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("expl_run_sim_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("expl_simulation_list").performScrollToNode(hasTestTag("sim_result_sim-2026-1"))
    composeRule.onNodeWithTag("sim_result_sim-2026-1").assertIsDisplayed()

    // Switch to Variance tab
    composeRule.onNodeWithTag("tab_variance").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("variance_GROSS").assertIsDisplayed()

    // Switch to Pajak/BPJS/THR tab
    composeRule.onNodeWithTag("tab_pajak").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Rincian BPJS per Program").assertIsDisplayed()
  }

  @Test
  fun employeePayslipIntelligence_expandsContextualFaq() {
    composeRule.setContent {
      NexHRTheme {
        EmployeePayslipIntelligenceSection(
          employeeId = "emp-preview-0142",
          employeeName = "Budi Santoso",
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("employee_payslip_intelligence").assertIsDisplayed()
    composeRule.onNodeWithTag("payslip_faq_faq-tax").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Bagaimana PPh 21 saya dihitung?").assertIsDisplayed()
  }
}
