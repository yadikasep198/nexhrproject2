package com.example.feature.hr.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.navigation.NexBottomNavigationBar
import com.example.core.designsystem.components.navigation.NexNavDestination
import com.example.core.designsystem.components.overlay.NexSnackbar
import com.example.core.model.NexRole
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.employee.presentation.ProfileSubDestination
import com.example.feature.hr.dashboard.presentation.HrHomeScreen
import com.example.feature.hr.employees.presentation.HrEmployeeDetailScreen
import com.example.feature.hr.employees.presentation.HrEmployeesScreen
import com.example.feature.hr.organization.presentation.HrOrganizationScreen
import com.example.feature.hr.processes.presentation.HrProcessesScreen
import com.example.feature.profile.presentation.EmployeeProfileScreen
import com.example.feature.profile.presentation.ProfileViewModel
import com.example.feature.regulatory.core.domain.RegulatoryContext
import com.example.feature.regulatory.presentation.RegulatoryIntelligenceScreen
import com.example.feature.intelligence.ui.IntelligenceHubHost
import com.example.feature.anomaly.core.domain.AnomalyContext
import com.example.feature.anomaly.presentation.AnomalyHubScreen
import com.example.feature.copilot.core.domain.CopilotContext
import com.example.feature.copilot.core.domain.CopilotPageContext
import com.example.feature.copilot.presentation.CopilotHubScreen
import com.example.feature.experience.core.domain.ExperienceContext
import com.example.feature.experience.core.domain.ExperienceRouteTarget
import com.example.feature.experience.presentation.ExperienceHubScreen
import com.example.feature.workflow.core.domain.WorkflowContext
import com.example.feature.workflow.presentation.WorkflowHubScreen

enum class HrBottomNavTab(
  val route: String,
  val label: String,
  val activeIcon: ImageVector,
  val inactiveIcon: ImageVector,
) {
  BERANDA("hr_beranda", "Beranda", Icons.Rounded.Home, Icons.Outlined.Home),
  KARYAWAN("hr_karyawan", "Karyawan", Icons.Rounded.Group, Icons.Outlined.Group),
  PROSES("hr_proses", "Proses HR", Icons.Rounded.Assignment, Icons.Outlined.Assignment),
  ORGANISASI("hr_organisasi", "Organisasi", Icons.Rounded.AccountTree, Icons.Outlined.AccountTree),
  PROFIL("hr_profil", "Profil", Icons.Rounded.Person, Icons.Outlined.Person),
}

@Composable
fun HrAppShell(
  hrViewModel: HrViewModel,
  profileViewModel: ProfileViewModel,
  nexUiState: NexUiState,
  onSelectProfileTab: (String) -> Unit,
  onOpenProfileSub: (ProfileSubDestination) -> Unit,
  onCloseProfileSub: () -> Unit,
  onSelectRole: (NexRole) -> Unit,
  onOpenUiStatePicker: () -> Unit,
  onOpenServices: (HomeModalDestination) -> Unit,
  onShowEmployeeMessage: (String) -> Unit,
  onSwitchToRole: (NexRole) -> Unit,
  onStartPersonalAttendance: () -> Unit = {},
  onOpenPersonalAttendanceHistory: () -> Unit = {},
  onApplyAuthorizedContext: ((tenantId: String, companyName: String, role: NexRole) -> Unit)? = null,
  onLogout: ((allDevices: Boolean) -> Unit)? = null,
  authViewModel: com.example.feature.auth.presentation.UnifiedAuthViewModel? = null,
) {
  val state by hrViewModel.uiState.collectAsStateWithLifecycle()
  var currentTab by remember { mutableStateOf(HrBottomNavTab.BERANDA) }
  var processInitialTab by remember { mutableStateOf("proses") }
  var orgInitialTab by remember { mutableStateOf("struktur") }
  var showRegulatoryHub by remember { mutableStateOf(false) }
  var showWorkforceHub by remember { mutableStateOf(false) }
  var showWorkflowHub by remember { mutableStateOf(false) }
  var showCopilotHub by remember { mutableStateOf(false) }
  var showAnomalyHub by remember { mutableStateOf(false) }
  var showExperienceHub by remember { mutableStateOf(false) }
  var showExceptionHub by remember { mutableStateOf(false) }
  var showLeaveHub by remember { mutableStateOf(false) }
  var showSchedulingHub by remember { mutableStateOf(false) }
  var showCalendarHub by remember { mutableStateOf(false) }
  var showPlanningHub by remember { mutableStateOf(false) }
  var showAnalyticsHub by remember { mutableStateOf(false) }
  var showPerformanceHub by remember { mutableStateOf(false) }
  var showLndHub by remember { mutableStateOf(false) }
  var showCareerHub by remember { mutableStateOf(false) }
  var showEngagementHub by remember { mutableStateOf(false) }
  var showRelationsHub by remember { mutableStateOf(false) }
  var showDocumentsHub by remember { mutableStateOf(false) }
  var showComplianceHub by remember { mutableStateOf(false) }
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(state.feedbackMessage) {
    val msg = state.feedbackMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      hrViewModel.clearFeedback()
    }
  }

  BackHandler(enabled = state.selectedEmployeeDetail == null && currentTab != HrBottomNavTab.BERANDA) {
    currentTab = HrBottomNavTab.BERANDA
  }

  val pendingCount = state.processRequests.count { it.isActionable }
  val destinations =
    HrBottomNavTab.entries.map { tab ->
      NexNavDestination(
        id = tab.route,
        label = tab.label,
        activeIcon = tab.activeIcon,
        inactiveIcon = tab.inactiveIcon,
        badgeCount = if (tab == HrBottomNavTab.PROSES) pendingCount else 0,
      )
    }

  Scaffold(
    modifier = Modifier.fillMaxSize().background(NexColors.Surface).statusBarsPadding(),
    containerColor = NexColors.Background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) { data -> NexSnackbar(data) } },
    bottomBar = {
      if (state.selectedEmployeeDetail == null) {
        NexBottomNavigationBar(
          destinations = destinations,
          selectedId = currentTab.route,
          onSelect = { id -> HrBottomNavTab.entries.firstOrNull { it.route == id }?.let { currentTab = it } },
        )
      }
    },
  ) { innerPadding ->
    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      val empDetail = state.selectedEmployeeDetail
      if (empDetail != null) {
        HrEmployeeDetailScreen(detail = empDetail, onBack = hrViewModel::closeEmployeeDetail)
      } else {
        Crossfade(targetState = currentTab, label = "nexhr_hr_tab_crossfade") { tab ->
          when (tab) {
            HrBottomNavTab.BERANDA ->
              HrHomeScreen(
                state = state,
                onOpenEmployees = { currentTab = HrBottomNavTab.KARYAWAN },
                onOpenProcessTab = { sub ->
                  processInitialTab = sub
                  currentTab = HrBottomNavTab.PROSES
                },
                onOpenOrgTab = { sub ->
                  orgInitialTab = sub
                  currentTab = HrBottomNavTab.ORGANISASI
                },
                onOpenProfile = { currentTab = HrBottomNavTab.PROFIL },
                personalAttendanceState = nexUiState,
                onStartPersonalAttendance = onStartPersonalAttendance,
                onOpenPersonalAttendanceHistory = onOpenPersonalAttendanceHistory,
              )

            HrBottomNavTab.KARYAWAN ->
              HrEmployeesScreen(
                state = state,
                onQueryChange = hrViewModel::onEmployeeQueryChange,
                onFilterDept = hrViewModel::onFilterDepartment,
                onFilterBranch = hrViewModel::onFilterBranch,
                onFilterStatus = hrViewModel::onFilterStatus,
                onToggleSort = hrViewModel::onToggleSort,
                onOpenEmployee = hrViewModel::openEmployeeDetail,
                onCreateEmployee = hrViewModel::createEmployee,
                onRefresh = hrViewModel::refreshAll,
                onSelectCoreHrEmployee = hrViewModel::selectCoreHrEmployee,
                onTransitionCoreHrLifecycle = hrViewModel::transitionCoreHrLifecycle,
                onExecuteCoreHrTransfer = hrViewModel::executeCoreHrTransfer,
                onLinkCoreHrAuthAccount = hrViewModel::linkCoreHrAuthAccount,
                onRevokeCoreHrAccount = hrViewModel::deactivateOrRevokeCoreHrAccount,
                onUploadCoreHrPrivateDoc = hrViewModel::uploadCoreHrPrivateDocument,
                onVerifyCoreHrDoc = hrViewModel::verifyCoreHrDocument,
                onRunCoreHrBulkImport = hrViewModel::runCoreHrBulkImport,
                onRetryCoreHrFailedImport = hrViewModel::retryCoreHrFailedImport,
                onInitiateCoreHrOffboarding = hrViewModel::initiateCoreHrOffboarding,
                onCompleteCoreHrOffboarding = hrViewModel::completeCoreHrOffboardingAndRevoke,
                onRefreshCoreHrReminders = hrViewModel::refreshCoreHrReminders,
              )

            HrBottomNavTab.PROSES ->
              HrProcessesScreen(
                state = state,
                initialTab = processInitialTab,
                onSelectProcess = hrViewModel::selectProcess,
                onDecideProcess = hrViewModel::decideProcess,
                onTransitionContract = hrViewModel::transitionContract,
                onVerifyDocument = hrViewModel::verifyDocument,
                onToggleOnboardingTask = hrViewModel::toggleOnboardingTask,
                onCompleteOnboarding = hrViewModel::completeOnboarding,
                onToggleOffboardingTask = hrViewModel::toggleOffboardingTask,
                onDecideRequisition = hrViewModel::decideRequisition,
                onRefresh = hrViewModel::refreshAll,
              )

            HrBottomNavTab.ORGANISASI ->
              HrOrganizationScreen(
                state = state,
                initialTab = orgInitialTab,
                onRequestExport = { fmt -> hrViewModel.showFeedback("Ekspor $fmt memerlukan server Supabase live (status: BLOCKED).") },
                onRefresh = hrViewModel::refreshAll,
                onOpenRegulatoryHub = { showRegulatoryHub = true },
              )

            HrBottomNavTab.PROFIL ->
              Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                  color = NexColors.PrimaryContainer,
                  modifier = Modifier.fillMaxWidth().testTag("hr_profile_context_banner"),
                ) {
                  Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                  ) {
                    Text(
                      text = "${state.context.activeRole.displayName} Aktif",
                      style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                      color = NexColors.PrimaryDark,
                    )
                    Text(
                      text = "${state.context.actorName} • ${state.context.permissions.size} izin aktif (No Super Admin)",
                      style = MaterialTheme.typography.labelSmall,
                      color = NexColors.TextSecondary,
                    )
                    Row(
                      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                      horizontalArrangement = Arrangement.spacedBy(4.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      val otherHr = if (state.context.activeRole == NexRole.HR_MANAGER) NexRole.HR_ADMIN else NexRole.HR_MANAGER
                      TextButton(
                        onClick = { onSwitchToRole(otherHr) },
                        modifier = Modifier.testTag("hr_toggle_admin_manager_btn"),
                      ) {
                        Text(if (otherHr == NexRole.HR_ADMIN) "HR Admin" else "HR Mgr", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { onSwitchToRole(NexRole.EMPLOYEE) },
                        modifier = Modifier.testTag("hr_switch_employee_btn"),
                      ) {
                        Text("Karyawan", color = NexColors.Primary, fontWeight = FontWeight.Bold)
                      }
                      TextButton(
                        onClick = { showExperienceHub = true },
                        modifier = Modifier.testTag("hr_open_experience_btn"),
                      ) {
                        Text("Hari Ini & Layanan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showWorkforceHub = true },
                        modifier = Modifier.testTag("hr_open_workforce_hub_btn"),
                      ) {
                        Text("Workforce", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showWorkflowHub = true },
                        modifier = Modifier.testTag("hr_open_workflow_hub_btn"),
                      ) {
                        Text("Workflow", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showCopilotHub = true },
                        modifier = Modifier.testTag("hr_open_copilot_btn"),
                      ) {
                        Text("AI Copilot", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showAnomalyHub = true },
                        modifier = Modifier.testTag("hr_open_anomaly_btn"),
                      ) {
                        Text("Anomali & Audit", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showExceptionHub = true },
                        modifier = Modifier.testTag("hr_open_exceptions_btn"),
                      ) {
                        Text("Terlambat & Absen", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showLeaveHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_leave_hub_btn"),
                      ) {
                        Text("Cuti HR", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showSchedulingHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_scheduling_hub_btn"),
                      ) {
                        Text("Jadwal Kerja", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showCalendarHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_calendar_hub_btn"),
                      ) {
                        Text("Kalender & Libur", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showPlanningHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_planning_hub_btn"),
                      ) {
                        Text("Perencanaan SDM", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showAnalyticsHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_analytics_hub_btn"),
                      ) {
                        Text("Analitik & Laporan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showPerformanceHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_performance_hub_btn"),
                      ) {
                        Text("Kinerja & KPI", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showLndHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_lnd_hub_btn"),
                      ) {
                        Text("Pelatihan & L&D", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showCareerHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_career_hub_btn"),
                      ) {
                        Text("Karier & Suksesi", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showEngagementHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_engagement_hub_btn"),
                      ) {
                        Text("Engagement", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showRelationsHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_relations_hub_btn"),
                      ) {
                        Text("Relasi & Kasus", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showDocumentsHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_documents_hub_btn"),
                      ) {
                        Text("Dokumen", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                      TextButton(
                        onClick = { showComplianceHub = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hr_open_compliance_hub_btn"),
                      ) {
                        Text("Kepatuhan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                      }
                    }
                  }
                }
                EmployeeProfileScreen(
                  nexUiState = nexUiState,
                  profileViewModel = profileViewModel,
                  onSelectTab = onSelectProfileTab,
                  onOpenSub = onOpenProfileSub,
                  onCloseSub = onCloseProfileSub,
                  onSelectRole = onSelectRole,
                  onOpenUiStatePicker = onOpenUiStatePicker,
                  onRefresh = hrViewModel::refreshAll,
                  onOpenServices = onOpenServices,
                  onShowMessage = onShowEmployeeMessage,
                  modifier = Modifier.weight(1f),
                  onApplyAuthorizedContext = onApplyAuthorizedContext,
                  onLogout = onLogout,
                  authViewModel = authViewModel,
                )
              }
          }
        }
      }
    }
  }
  if (showRegulatoryHub) {
    RegulatoryIntelligenceScreen(
      context =
        RegulatoryContext(
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          actorId = state.context.actorEmployeeId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
        ),
      onBack = { showRegulatoryHub = false },
    )
  }
  if (showWorkforceHub) {
    IntelligenceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showWorkforceHub = false },
    )
  }
  if (showWorkflowHub) {
    WorkflowHubScreen(
      context =
        WorkflowContext(
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          actorEmployeeId = state.context.actorEmployeeId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
        ),
      onBack = { showWorkflowHub = false },
    )
  }
  if (showCopilotHub) {
    CopilotHubScreen(
      context =
        CopilotContext(
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          actorEmployeeId = state.context.actorEmployeeId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
          pageContext = CopilotPageContext.HR_PROCESS,
        ),
      onBack = { showCopilotHub = false },
    )
  }
  if (showAnomalyHub) {
    AnomalyHubScreen(
      context =
        AnomalyContext(
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          actorEmployeeId = state.context.actorEmployeeId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
        ),
      initialTab = "inbox",
      onBack = { showAnomalyHub = false },
    )
  }
  if (showExperienceHub) {
    ExperienceHubScreen(
      context =
        ExperienceContext(
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          actorEmployeeId = state.context.actorEmployeeId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
          position = state.context.activeRole.displayName,
        ),
      onNavigateTarget = { target ->
        showExperienceHub = false
        when (target) {
          ExperienceRouteTarget.HR_CONTRACTS -> {
            processInitialTab = "kontrak"
            currentTab = HrBottomNavTab.PROSES
          }
          ExperienceRouteTarget.WORKFLOW_APPROVALS -> showWorkflowHub = true
          ExperienceRouteTarget.LEAVE -> showLeaveHub = true
          ExperienceRouteTarget.ATTENDANCE,
          ExperienceRouteTarget.TEAM_OVERTIME -> currentTab = HrBottomNavTab.KARYAWAN
          ExperienceRouteTarget.PAYSLIP,
          ExperienceRouteTarget.DOCUMENTS ->
            hrViewModel.showFeedback("Gunakan mode Karyawan untuk membuka ${target.label} pribadi.")
          ExperienceRouteTarget.PAYROLL_RUN,
          ExperienceRouteTarget.TENANT_SECURITY ->
            hrViewModel.showFeedback("${target.label} tersedia pada mode peran Payroll atau Tenant Owner.")
          else -> Unit
        }
      },
      onBack = { showExperienceHub = false },
    )
  }
  if (showExceptionHub) {
    com.example.feature.attendance.exception.AttendanceExceptionHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      onBack = { showExceptionHub = false },
    )
  }
  if (showLeaveHub) {
    com.example.feature.leave.presentation.hub.LeaveManagementHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showLeaveHub = false },
    )
  }
  if (showSchedulingHub) {
    com.example.feature.scheduling.ui.WorkforceSchedulingHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showSchedulingHub = false },
    )
  }
  if (showCalendarHub) {
    com.example.feature.calendar.ui.HolidayAvailabilityHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showCalendarHub = false },
    )
  }
  if (showPlanningHub) {
    com.example.feature.planning.ui.WorkforcePlanningHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showPlanningHub = false },
    )
  }
  if (showAnalyticsHub) {
    com.example.feature.analytics.ui.AnalyticsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showAnalyticsHub = false },
    )
  }
  if (showPerformanceHub) {
    com.example.feature.performance.ui.PerformanceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showPerformanceHub = false },
    )
  }
  if (showLndHub) {
    com.example.feature.lnd.ui.LndHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showLndHub = false },
    )
  }
  if (showCareerHub) {
    com.example.feature.career.ui.CareerHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showCareerHub = false },
    )
  }
  if (showEngagementHub) {
    com.example.feature.engagement.ui.EngagementHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showEngagementHub = false },
    )
  }
  if (showRelationsHub) {
    com.example.feature.relations.ui.RelationsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showRelationsHub = false },
    )
  }
  if (showDocumentsHub) {
    com.example.feature.documents.ui.DocumentsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showDocumentsHub = false },
    )
  }
  if (showComplianceHub) {
    com.example.feature.compliance.ui.ComplianceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorEmployeeId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showComplianceHub = false },
    )
  }
}
