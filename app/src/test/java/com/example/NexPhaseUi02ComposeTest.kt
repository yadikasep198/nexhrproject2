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
import com.example.feature.supervisor.core.domain.SupervisorContext
import com.example.feature.supervisor.core.domain.SupervisorPermissions
import com.example.feature.supervisor.overtime.presentation.TeamOvertimeScreen
import com.example.feature.supervisor.presentation.SupervisorViewModel
import com.example.feature.supervisor.reports.presentation.SupervisorTeamReportsScreen
import com.example.feature.supervisor.schedule.presentation.SupervisorScheduleScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class NexPhaseUi02ComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun supervisor_five_tab_flow_dashboard_team_schedule_approval_and_role_switch() {
    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.SUPERVISOR)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          viewModel = nexVm,
          authViewModel = createAuthenticatedTestAuthViewModel(NexRole.SUPERVISOR),
        )
      }
    }

    composeTestRule.waitForIdle()
    // Supervisor Home Dashboard
    composeTestRule.onNodeWithText("Halo, Siti Rahmawati").assertIsDisplayed()
    composeTestRule.onNodeWithText("Perlu Perhatian").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_sup_beranda").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_sup_tim").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_sup_jadwal").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_sup_persetujuan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_sup_profil").assertIsDisplayed()

    // Team list -> Member Detail -> Back
    composeTestRule.onNodeWithTag("nav_sup_tim").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Tim Saya").assertIsDisplayed()
    composeTestRule.onNodeWithTag("team_member_emp-preview-0142").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Budi Santoso").assertIsDisplayed()
    composeTestRule.onNodeWithTag("team_detail_back_button").performClick()
    composeTestRule.waitForIdle()

    // Attendance Monitoring (read-only) -> Back
    composeTestRule.onNodeWithTag("team_open_attendance_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Monitoring Kehadiran Tim").assertIsDisplayed()
    composeTestRule.onNodeWithTag("team_att_back_button").performClick()
    composeTestRule.waitForIdle()

    // Schedule 4 tabs including Roster add button
    composeTestRule.onNodeWithTag("nav_sup_jadwal").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Jadwal & Roster").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_mingguan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tab_roster").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("roster_add_shift_button").assertIsDisplayed()

    // Approval Center 5 tabs -> Detail -> Confirm Approve -> Close Sheet
    composeTestRule.onNodeWithTag("nav_sup_persetujuan").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Pusat Persetujuan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tab_cuti").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("approval_item_apr-leave-1").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("approval_approve_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Konfirmasi Setujui").assertIsDisplayed()
    composeTestRule.onNodeWithText("Setujui").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodesWithText("Disetujui").onFirst().assertIsDisplayed()
    composeTestRule.onNodeWithTag("approval_close_button").performClick()
    composeTestRule.waitForIdle()

    // Profile tab reuses EmployeeProfileScreen with switch back to Employee mode
    composeTestRule.onNodeWithTag("nav_sup_profil").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("supervisor_profile_context_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("switch_to_employee_mode_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Selamat Pagi, Budi").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun schedule_screen_shows_readonly_banner_without_manage_roster_permission() {
    val vm =
      SupervisorViewModel(
        initialContext =
          SupervisorContext(
            tenantId = com.example.feature.attendance.data.AttendancePreviewSeed.TENANT_ID,
            supervisorEmployeeId = "emp-sup-ro",
            supervisorName = "Supervisor ReadOnly",
            companyName = "PT Nusantara Digital Grup",
            branchId = "wp-jakarta-hq",
            branchName = "Jakarta HQ",
            departmentId = "dept-1",
            departmentName = "Operasional",
            permissions = setOf(SupervisorPermissions.SHIFT_VIEW_TEAM),
          )
      )

    composeTestRule.setContent {
      NexHRTheme {
        SupervisorScheduleScreen(
          state = vm.uiState.value,
          onBranchFilter = {},
          onAssignShift = { _, _ -> },
          onRefresh = {},
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("schedule_readonly_banner").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun overtime_and_reports_screens_show_operational_only_notices() {
    val vm = SupervisorViewModel()
    composeTestRule.setContent {
      NexHRTheme {
        TeamOvertimeScreen(
          state = vm.uiState.value,
          onBack = {},
          onOpenOvertimeApprovals = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Lembur Tim").assertIsDisplayed()
    composeTestRule.onNodeWithText("Tinjauan operasional • Tanpa perhitungan nominal gaji").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun reports_screen_hides_payroll_and_shows_operational_kpis() {
    val vm = SupervisorViewModel()
    composeTestRule.setContent {
      NexHRTheme {
        SupervisorTeamReportsScreen(
          state = vm.uiState.value,
          onBack = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Laporan Operasional Tim").assertIsDisplayed()
    composeTestRule.onNodeWithText("Ringkasan non-finansial • Tanpa data gaji / payroll").assertIsDisplayed()
    composeTestRule.onNodeWithText("Tingkat Kehadiran").assertIsDisplayed()
  }
}
