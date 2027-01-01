package com.example.feature.supervisor.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.FactCheck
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
import com.example.feature.supervisor.approval.presentation.SupervisorApprovalScreen
import com.example.feature.supervisor.core.domain.ApprovalCategory
import com.example.feature.supervisor.dashboard.presentation.SupervisorHomeScreen
import com.example.feature.supervisor.overtime.presentation.TeamOvertimeScreen
import com.example.feature.supervisor.reports.presentation.SupervisorTeamReportsScreen
import com.example.feature.supervisor.schedule.presentation.SupervisorScheduleScreen
import com.example.feature.supervisor.team.presentation.EmployeeTeamDetailScreen
import com.example.feature.supervisor.team.presentation.TeamAttendanceScreen
import com.example.feature.supervisor.team.presentation.TeamScreen

enum class SupervisorBottomNavTab(
  val route: String,
  val label: String,
  val activeIcon: ImageVector,
  val inactiveIcon: ImageVector,
) {
  BERANDA("sup_beranda", "Beranda", Icons.Rounded.Home, Icons.Outlined.Home),
  TIM("sup_tim", "Tim", Icons.Rounded.Group, Icons.Outlined.Group),
  JADWAL("sup_jadwal", "Jadwal", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth),
  PERSETUJUAN("sup_persetujuan", "Persetujuan", Icons.Rounded.FactCheck, Icons.Outlined.FactCheck),
  PROFIL("sup_profil", "Profil", Icons.Rounded.Person, Icons.Outlined.Person),
}

private enum class SupervisorSubScreen {
  NONE,
  MEMBER_DETAIL,
  TEAM_ATTENDANCE,
  OVERTIME,
  REPORTS,
}

@Composable
fun SupervisorAppShell(
  supervisorViewModel: SupervisorViewModel,
  profileViewModel: ProfileViewModel,
  nexUiState: NexUiState,
  onSelectProfileTab: (String) -> Unit,
  onOpenProfileSub: (ProfileSubDestination) -> Unit,
  onCloseProfileSub: () -> Unit,
  onSelectRole: (NexRole) -> Unit,
  onOpenUiStatePicker: () -> Unit,
  onOpenServices: (HomeModalDestination) -> Unit,
  onShowEmployeeMessage: (String) -> Unit,
  onOpenAnnouncements: () -> Unit,
  onSwitchToEmployeeMode: () -> Unit,
  onStartPersonalAttendance: () -> Unit = {},
  onOpenPersonalAttendanceHistory: () -> Unit = {},
  onApplyAuthorizedContext: ((tenantId: String, companyName: String, role: NexRole) -> Unit)? = null,
  onLogout: ((allDevices: Boolean) -> Unit)? = null,
  authViewModel: com.example.feature.auth.presentation.UnifiedAuthViewModel? = null,
) {
  val state by supervisorViewModel.uiState.collectAsStateWithLifecycle()
  var currentTab by remember { mutableStateOf(SupervisorBottomNavTab.BERANDA) }
  var subScreen by remember { mutableStateOf(SupervisorSubScreen.NONE) }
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
      supervisorViewModel.clearFeedback()
    }
  }

  BackHandler(enabled = subScreen == SupervisorSubScreen.NONE && currentTab != SupervisorBottomNavTab.BERANDA) {
    currentTab = SupervisorBottomNavTab.BERANDA
  }

  val pendingCount = state.dashboard?.pendingApprovalCount ?: state.approvals.count { it.isActionable }
  val destinations =
    SupervisorBottomNavTab.entries.map { tab ->
      NexNavDestination(
        id = tab.route,
        label = tab.label,
        activeIcon = tab.activeIcon,
        inactiveIcon = tab.inactiveIcon,
        badgeCount = if (tab == SupervisorBottomNavTab.PERSETUJUAN) pendingCount else 0,
      )
    }

  Scaffold(
    modifier = Modifier.fillMaxSize().background(NexColors.Surface).statusBarsPadding(),
    containerColor = NexColors.Background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) { data -> NexSnackbar(data) } },
    bottomBar = {
      if (subScreen == SupervisorSubScreen.NONE) {
        NexBottomNavigationBar(
          destinations = destinations,
          selectedId = currentTab.route,
          onSelect = { id ->
            SupervisorBottomNavTab.entries.firstOrNull { it.route == id }?.let {
              currentTab = it
            }
          },
        )
      }
    },
  ) { innerPadding ->
    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      when (subScreen) {
        SupervisorSubScreen.MEMBER_DETAIL -> {
          val member = state.selectedMember
          if (member != null) {
            EmployeeTeamDetailScreen(
              member = member,
              onBack = {
                supervisorViewModel.selectMember(null)
                subScreen = SupervisorSubScreen.NONE
              },
            )
          } else {
            subScreen = SupervisorSubScreen.NONE
          }
        }

        SupervisorSubScreen.TEAM_ATTENDANCE ->
          TeamAttendanceScreen(
            state = state,
            onBack = { subScreen = SupervisorSubScreen.NONE },
            onSelectItem = supervisorViewModel::selectAttendanceItem,
          )

        SupervisorSubScreen.OVERTIME ->
          TeamOvertimeScreen(
            state = state,
            onBack = { subScreen = SupervisorSubScreen.NONE },
            onOpenOvertimeApprovals = {
              supervisorViewModel.onApprovalCategoryFilter(ApprovalCategory.OVERTIME)
              subScreen = SupervisorSubScreen.NONE
              currentTab = SupervisorBottomNavTab.PERSETUJUAN
            },
          )

        SupervisorSubScreen.REPORTS ->
          SupervisorTeamReportsScreen(
            state = state,
            onBack = { subScreen = SupervisorSubScreen.NONE },
          )

        SupervisorSubScreen.NONE ->
          Crossfade(targetState = currentTab, label = "nexhr_supervisor_tab_crossfade") { tab ->
            when (tab) {
              SupervisorBottomNavTab.BERANDA ->
                SupervisorHomeScreen(
                  state = state,
                  onOpenTeam = { currentTab = SupervisorBottomNavTab.TIM },
                  onOpenAttendance = { subScreen = SupervisorSubScreen.TEAM_ATTENDANCE },
                  onOpenSchedule = { currentTab = SupervisorBottomNavTab.JADWAL },
                  onOpenApprovals = {
                    supervisorViewModel.onApprovalCategoryFilter(null)
                    currentTab = SupervisorBottomNavTab.PERSETUJUAN
                  },
                  onOpenOvertime = { subScreen = SupervisorSubScreen.OVERTIME },
                  onOpenReports = { subScreen = SupervisorSubScreen.REPORTS },
                  onOpenAnnouncements = onOpenAnnouncements,
                  onOpenProfile = { currentTab = SupervisorBottomNavTab.PROFIL },
                  onRetry = supervisorViewModel::refreshAll,
                  personalAttendanceState = nexUiState,
                  onStartPersonalAttendance = onStartPersonalAttendance,
                  onOpenPersonalAttendanceHistory = onOpenPersonalAttendanceHistory,
                )

              SupervisorBottomNavTab.TIM ->
                TeamScreen(
                  state = state,
                  onQueryChange = supervisorViewModel::onTeamQueryChange,
                  onStatusFilter = supervisorViewModel::onTeamStatusFilter,
                  onShiftFilter = supervisorViewModel::onTeamShiftFilter,
                  onLoadMore = supervisorViewModel::loadMoreTeam,
                  onSelectMember = { member ->
                    supervisorViewModel.selectMember(member)
                    subScreen = SupervisorSubScreen.MEMBER_DETAIL
                  },
                  onOpenAttendanceMonitor = { subScreen = SupervisorSubScreen.TEAM_ATTENDANCE },
                  onRefresh = supervisorViewModel::refreshAll,
                )

              SupervisorBottomNavTab.JADWAL ->
                SupervisorScheduleScreen(
                  state = state,
                  onBranchFilter = supervisorViewModel::onScheduleBranchFilter,
                  onAssignShift = supervisorViewModel::assignShift,
                  onRefresh = supervisorViewModel::refreshAll,
                )

              SupervisorBottomNavTab.PERSETUJUAN ->
                SupervisorApprovalScreen(
                  state = state,
                  onCategoryFilter = supervisorViewModel::onApprovalCategoryFilter,
                  onSelectApproval = supervisorViewModel::selectApproval,
                  onDecideApproval = supervisorViewModel::decideApproval,
                  onRefresh = supervisorViewModel::refreshAll,
                )

              SupervisorBottomNavTab.PROFIL ->
                Column(modifier = Modifier.fillMaxSize()) {
                  Surface(
                    color = NexColors.PrimaryContainer,
                    modifier = Modifier.fillMaxWidth().testTag("supervisor_profile_context_banner"),
                  ) {
                    Column(
                      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                      Text(
                        text = "Mode Supervisor Aktif",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = NexColors.PrimaryDark,
                      )
                      Text(
                        text = "${state.context.supervisorName} • ${state.context.scopeType.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = NexColors.TextSecondary,
                      )
                      Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        if (state.context.hasEmployeeRole) {
                          TextButton(
                            onClick = onSwitchToEmployeeMode,
                            modifier = Modifier.testTag("switch_to_employee_mode_button"),
                          ) {
                            Text("Mode Karyawan", fontWeight = FontWeight.Bold, color = NexColors.Primary)
                          }
                        }
                        TextButton(
                          onClick = { showExperienceHub = true },
                          modifier = Modifier.testTag("sup_open_experience_btn"),
                        ) {
                          Text("Hari Ini & Layanan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showRegulatoryHub = true },
                          modifier = Modifier.testTag("sup_open_regulatory_hub_btn"),
                        ) {
                          Text("Regulasi", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showWorkforceHub = true },
                          modifier = Modifier.testTag("sup_open_workforce_hub_btn"),
                        ) {
                          Text("Kapasitas Tim", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showWorkflowHub = true },
                          modifier = Modifier.testTag("sup_open_workflow_hub_btn"),
                        ) {
                          Text("Workflow", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showCopilotHub = true },
                          modifier = Modifier.testTag("sup_open_copilot_btn"),
                        ) {
                          Text("AI Copilot", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showAnomalyHub = true },
                          modifier = Modifier.testTag("sup_open_anomaly_btn"),
                        ) {
                          Text("Anomali Tim", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showExceptionHub = true },
                          modifier = Modifier.testTag("sup_open_exceptions_btn"),
                        ) {
                          Text("Terlambat & Absen", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showLeaveHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_leave_hub_btn"),
                        ) {
                          Text("Cuti Tim", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showSchedulingHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_scheduling_hub_btn"),
                        ) {
                          Text("Jadwal Shift", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showCalendarHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_calendar_hub_btn"),
                        ) {
                          Text("Kalender & Libur", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showPlanningHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_planning_hub_btn"),
                        ) {
                          Text("Perencanaan SDM", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showAnalyticsHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_analytics_hub_btn"),
                        ) {
                          Text("Analitik & Laporan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showPerformanceHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_performance_hub_btn"),
                        ) {
                          Text("Kinerja & KPI", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showLndHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_lnd_hub_btn"),
                        ) {
                          Text("Pelatihan & L&D", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showCareerHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_career_hub_btn"),
                        ) {
                          Text("Karier & Suksesi", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showEngagementHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_engagement_hub_btn"),
                        ) {
                          Text("Engagement", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showRelationsHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_relations_hub_btn"),
                        ) {
                          Text("Relasi & Kasus", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showDocumentsHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_documents_hub_btn"),
                        ) {
                          Text("Dokumen", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showComplianceHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("sup_open_compliance_hub_btn"),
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
                    onRefresh = supervisorViewModel::refreshAll,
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
          actorId = state.context.supervisorEmployeeId,
          actorName = state.context.supervisorName,
          role = NexRole.SUPERVISOR,
          departmentId = state.context.departmentId,
        ),
      onBack = { showRegulatoryHub = false },
    )
  }
  if (showWorkforceHub) {
    IntelligenceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
        ),
      initialTab = "ringkasan",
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
          actorEmployeeId = state.context.supervisorEmployeeId,
          actorName = state.context.supervisorName,
          role = NexRole.SUPERVISOR,
          departmentId = state.context.departmentId,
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
          actorEmployeeId = state.context.supervisorEmployeeId,
          actorName = state.context.supervisorName,
          role = NexRole.SUPERVISOR,
          departmentId = state.context.departmentId,
          pageContext = CopilotPageContext.ATTENDANCE,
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
          actorEmployeeId = state.context.supervisorEmployeeId,
          actorName = state.context.supervisorName,
          role = NexRole.SUPERVISOR,
          departmentId = state.context.departmentId,
        ),
      onBack = { showAnomalyHub = false },
    )
  }
  if (showExperienceHub) {
    ExperienceHubScreen(
      context =
        ExperienceContext(
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          actorEmployeeId = state.context.supervisorEmployeeId,
          actorName = state.context.supervisorName,
          role = NexRole.SUPERVISOR,
          departmentId = state.context.departmentId,
          position = "Supervisor Operasional",
        ),
      onNavigateTarget = { target ->
        showExperienceHub = false
        when (target) {
          ExperienceRouteTarget.TEAM_OVERTIME -> subScreen = SupervisorSubScreen.OVERTIME
          ExperienceRouteTarget.ATTENDANCE -> subScreen = SupervisorSubScreen.TEAM_ATTENDANCE
          ExperienceRouteTarget.LEAVE -> showLeaveHub = true
          ExperienceRouteTarget.WORKFLOW_APPROVALS -> showWorkflowHub = true
          ExperienceRouteTarget.PAYSLIP,
          ExperienceRouteTarget.DOCUMENTS ->
            supervisorViewModel.showFeedback("Gunakan Mode Karyawan untuk melihat ${target.label} pribadi.")
          ExperienceRouteTarget.HR_CONTRACTS,
          ExperienceRouteTarget.PAYROLL_RUN,
          ExperienceRouteTarget.TENANT_SECURITY ->
            supervisorViewModel.showFeedback("${target.label} hanya tersedia untuk peran otoritatif terkait.")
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
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      onBack = { showExceptionHub = false },
    )
  }
  if (showLeaveHub) {
    com.example.feature.leave.presentation.hub.LeaveManagementHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showLeaveHub = false },
    )
  }
  if (showSchedulingHub) {
    com.example.feature.scheduling.ui.WorkforceSchedulingHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showSchedulingHub = false },
    )
  }
  if (showCalendarHub) {
    com.example.feature.calendar.ui.HolidayAvailabilityHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showCalendarHub = false },
    )
  }
  if (showPlanningHub) {
    com.example.feature.planning.ui.WorkforcePlanningHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showPlanningHub = false },
    )
  }
  if (showAnalyticsHub) {
    com.example.feature.analytics.ui.AnalyticsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showAnalyticsHub = false },
    )
  }
  if (showPerformanceHub) {
    com.example.feature.performance.ui.PerformanceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showPerformanceHub = false },
    )
  }
  if (showLndHub) {
    com.example.feature.lnd.ui.LndHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showLndHub = false },
    )
  }
  if (showCareerHub) {
    com.example.feature.career.ui.CareerHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showCareerHub = false },
    )
  }
  if (showEngagementHub) {
    com.example.feature.engagement.ui.EngagementHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showEngagementHub = false },
    )
  }
  if (showRelationsHub) {
    com.example.feature.relations.ui.RelationsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showRelationsHub = false },
    )
  }
  if (showDocumentsHub) {
    com.example.feature.documents.ui.DocumentsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showDocumentsHub = false },
    )
  }
  if (showComplianceHub) {
    com.example.feature.compliance.ui.ComplianceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.supervisorEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.SUPERVISOR,
          fullName = state.context.supervisorName,
          employeeId = state.context.supervisorEmployeeId,
          departmentId = state.context.departmentId,
          branchId = state.context.branchId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showComplianceHub = false },
    )
  }
}
