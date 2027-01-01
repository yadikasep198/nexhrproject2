package com.example.feature.manager.presentation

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
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Groups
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
import com.example.feature.manager.analytics.presentation.ManagerAnalyticsScreen
import com.example.feature.manager.approval.presentation.ManagerApprovalScreen
import com.example.feature.manager.dashboard.presentation.ManagerHomeScreen
import com.example.feature.manager.organization.presentation.DepartmentMemberDetailScreen
import com.example.feature.manager.organization.presentation.ManagerOrganizationScreen
import com.example.feature.manager.performance.presentation.ManagerPerformanceScreen
import com.example.feature.manager.workforce.presentation.ManagerWorkforceScreen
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

enum class ManagerBottomNavTab(
  val route: String,
  val label: String,
  val activeIcon: ImageVector,
  val inactiveIcon: ImageVector,
) {
  BERANDA("mgr_beranda", "Beranda", Icons.Rounded.Home, Icons.Outlined.Home),
  ORGANISASI("mgr_organisasi", "Organisasi", Icons.Rounded.Groups, Icons.Outlined.Groups),
  KINERJA("mgr_kinerja", "Kinerja", Icons.Rounded.Flag, Icons.Outlined.Flag),
  ANALITIK("mgr_analitik", "Analitik", Icons.Rounded.Assessment, Icons.Outlined.Assessment),
  PROFIL("mgr_profil", "Profil", Icons.Rounded.Person, Icons.Outlined.Person),
}

private enum class ManagerSubScreen {
  NONE,
  MEMBER_DETAIL,
  WORKFORCE,
  APPROVALS,
}

@Composable
fun ManagerAppShell(
  managerViewModel: ManagerViewModel,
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
  val activeManagerRole =
    if (nexUiState.selectedPreviewRole == NexRole.BRANCH_MANAGER) {
      NexRole.BRANCH_MANAGER
    } else {
      NexRole.DEPARTMENT_MANAGER
    }
  val state by managerViewModel.uiState.collectAsStateWithLifecycle()
  var currentTab by remember { mutableStateOf(ManagerBottomNavTab.BERANDA) }
  var subScreen by remember { mutableStateOf(ManagerSubScreen.NONE) }
  var performanceInitialTab by remember { mutableStateOf("overview") }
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
      managerViewModel.clearFeedback()
    }
  }

  BackHandler(enabled = subScreen == ManagerSubScreen.NONE && currentTab != ManagerBottomNavTab.BERANDA) {
    currentTab = ManagerBottomNavTab.BERANDA
  }

  val pendingCount = state.approvals.count { it.isActionable }
  val destinations =
    ManagerBottomNavTab.entries.map { tab ->
      NexNavDestination(
        id = tab.route,
        label = tab.label,
        activeIcon = tab.activeIcon,
        inactiveIcon = tab.inactiveIcon,
        badgeCount = if (tab == ManagerBottomNavTab.BERANDA) pendingCount else 0,
      )
    }

  Scaffold(
    modifier = Modifier.fillMaxSize().background(NexColors.Surface).statusBarsPadding(),
    containerColor = NexColors.Background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) { data -> NexSnackbar(data) } },
    bottomBar = {
      if (subScreen == ManagerSubScreen.NONE) {
        NexBottomNavigationBar(
          destinations = destinations,
          selectedId = currentTab.route,
          onSelect = { id ->
            ManagerBottomNavTab.entries.firstOrNull { it.route == id }?.let { currentTab = it }
          },
        )
      }
    },
  ) { innerPadding ->
    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      when (subScreen) {
        ManagerSubScreen.MEMBER_DETAIL -> {
          val member = state.selectedMember
          if (member != null) {
            DepartmentMemberDetailScreen(
              member = member,
              onBack = {
                managerViewModel.selectMember(null)
                subScreen = ManagerSubScreen.NONE
              },
            )
          } else {
            subScreen = ManagerSubScreen.NONE
          }
        }

        ManagerSubScreen.WORKFORCE ->
          ManagerWorkforceScreen(
            state = state,
            onBack = { subScreen = ManagerSubScreen.NONE },
            onCreateRequisition = managerViewModel::createRequisition,
          )

        ManagerSubScreen.APPROVALS ->
          ManagerApprovalScreen(
            state = state,
            onBack = { subScreen = ManagerSubScreen.NONE },
            onSelectApproval = managerViewModel::selectApproval,
            onDecideApproval = managerViewModel::decideApproval,
          )

        ManagerSubScreen.NONE ->
          Crossfade(targetState = currentTab, label = "nexhr_manager_tab_crossfade") { tab ->
            when (tab) {
              ManagerBottomNavTab.BERANDA ->
                ManagerHomeScreen(
                  state = state,
                  onOpenOrg = { currentTab = ManagerBottomNavTab.ORGANISASI },
                  onOpenPerformance = {
                    performanceInitialTab = "reviews"
                    currentTab = ManagerBottomNavTab.KINERJA
                  },
                  onOpenGoals = {
                    performanceInitialTab = "goals"
                    currentTab = ManagerBottomNavTab.KINERJA
                  },
                  onOpenWorkforce = { subScreen = ManagerSubScreen.WORKFORCE },
                  onOpenApprovals = { subScreen = ManagerSubScreen.APPROVALS },
                  onOpenAnalytics = { currentTab = ManagerBottomNavTab.ANALITIK },
                  onOpenProfile = { currentTab = ManagerBottomNavTab.PROFIL },
                  onRetry = managerViewModel::refreshAll,
                  personalAttendanceState = nexUiState,
                  onStartPersonalAttendance = onStartPersonalAttendance,
                  onOpenPersonalAttendanceHistory = onOpenPersonalAttendanceHistory,
                )

              ManagerBottomNavTab.ORGANISASI ->
                ManagerOrganizationScreen(
                  state = state,
                  onQueryChange = managerViewModel::onMemberQueryChange,
                  onTeamFilter = managerViewModel::onMemberTeamFilter,
                  onBranchFilter = managerViewModel::onMemberBranchFilter,
                  onLoadMore = managerViewModel::loadMoreMembers,
                  onSelectMember = { member ->
                    managerViewModel.selectMember(member)
                    subScreen = ManagerSubScreen.MEMBER_DETAIL
                  },
                  onRefresh = managerViewModel::refreshAll,
                )

              ManagerBottomNavTab.KINERJA ->
                ManagerPerformanceScreen(
                  state = state,
                  initialTab = performanceInitialTab,
                  onUpdateKeyResult = managerViewModel::updateKeyResult,
                  onCreateObjective = managerViewModel::createObjective,
                  onSubmitReview = managerViewModel::submitManagerReview,
                  onSelectObjective = managerViewModel::selectObjective,
                  onSelectReview = managerViewModel::selectReview,
                  onRefresh = managerViewModel::refreshAll,
                )

              ManagerBottomNavTab.ANALITIK ->
                ManagerAnalyticsScreen(
                  state = state,
                  onSelectPeriod = managerViewModel::onSelectPeriod,
                  onTeamFilter = managerViewModel::onAnalyticsTeamFilter,
                  onBranchFilter = managerViewModel::onAnalyticsBranchFilter,
                  onOpenWorkforceIntelligence = { subScreen = ManagerSubScreen.WORKFORCE },
                  onRequestExport = { format ->
                    managerViewModel.showFeedback("Ekspor $format memerlukan server Supabase live (status: BLOCKED).")
                  },
                  onRefresh = managerViewModel::refreshAll,
                )

              ManagerBottomNavTab.PROFIL ->
                Column(modifier = Modifier.fillMaxSize()) {
                  Surface(
                    color = NexColors.PrimaryContainer,
                    modifier = Modifier.fillMaxWidth().testTag("manager_profile_context_banner"),
                  ) {
                    Column(
                      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                      Text(
                        text =
                          if (activeManagerRole == NexRole.BRANCH_MANAGER) {
                            "Mode Branch Manager Aktif"
                          } else {
                            "Mode Manager Aktif"
                          },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = NexColors.PrimaryDark,
                      )
                      Text(
                        text = "${state.context.managerName} • ${state.context.departmentName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = NexColors.TextSecondary,
                      )
                      Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        if (state.context.hasSupervisorRole) {
                          TextButton(
                            onClick = { onSwitchToRole(NexRole.SUPERVISOR) },
                            modifier = Modifier.testTag("mgr_switch_supervisor_btn"),
                          ) {
                            Text("Supervisor", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                          }
                        }
                        if (state.context.hasEmployeeRole) {
                          TextButton(
                            onClick = { onSwitchToRole(NexRole.EMPLOYEE) },
                            modifier = Modifier.testTag("mgr_switch_employee_btn"),
                          ) {
                            Text("Karyawan", color = NexColors.Primary, fontWeight = FontWeight.Bold)
                          }
                        }
                        TextButton(
                          onClick = { showExperienceHub = true },
                          modifier = Modifier.testTag("mgr_open_experience_btn"),
                        ) {
                          Text("Hari Ini & Layanan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showAnomalyHub = true },
                          modifier = Modifier.testTag("mgr_open_anomaly_btn"),
                        ) {
                          Text("Anomali Unit", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showRegulatoryHub = true },
                          modifier = Modifier.testTag("mgr_open_regulatory_hub_btn"),
                        ) {
                          Text("Regulasi", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showWorkforceHub = true },
                          modifier = Modifier.testTag("mgr_open_workforce_hub_btn"),
                        ) {
                          Text("Workforce AI", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showWorkflowHub = true },
                          modifier = Modifier.testTag("mgr_open_workflow_hub_btn"),
                        ) {
                          Text("Workflow", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showCopilotHub = true },
                          modifier = Modifier.testTag("mgr_open_copilot_btn"),
                        ) {
                          Text("AI Copilot", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showExceptionHub = true },
                          modifier = Modifier.testTag("mgr_open_exceptions_btn"),
                        ) {
                          Text("Terlambat & Absen", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showLeaveHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_leave_hub_btn"),
                        ) {
                          Text("Cuti Tim", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showSchedulingHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_scheduling_hub_btn"),
                        ) {
                          Text("Jadwal Tim", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showCalendarHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_calendar_hub_btn"),
                        ) {
                          Text("Kalender & Libur", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showPlanningHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_planning_hub_btn"),
                        ) {
                          Text("Perencanaan SDM", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showAnalyticsHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_analytics_hub_btn"),
                        ) {
                          Text("Analitik & Laporan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showPerformanceHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_performance_hub_btn"),
                        ) {
                          Text("Kinerja & KPI", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showLndHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_lnd_hub_btn"),
                        ) {
                          Text("Pelatihan & L&D", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showCareerHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_career_hub_btn"),
                        ) {
                          Text("Karier & Suksesi", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showEngagementHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_engagement_hub_btn"),
                        ) {
                          Text("Engagement", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showRelationsHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_relations_hub_btn"),
                        ) {
                          Text("Relasi & Kasus", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showDocumentsHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_documents_hub_btn"),
                        ) {
                          Text("Dokumen", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                          onClick = { showComplianceHub = true },
                          modifier = Modifier.heightIn(min = 48.dp).testTag("mgr_open_compliance_hub_btn"),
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
                    onRefresh = managerViewModel::refreshAll,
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
          actorId = state.context.managerEmployeeId,
          actorName = state.context.managerName,
          role = NexRole.DEPARTMENT_MANAGER,
          departmentId = state.context.departmentId,
        ),
      onBack = { showRegulatoryHub = false },
    )
  }
  if (showWorkforceHub) {
    IntelligenceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = NexRole.DEPARTMENT_MANAGER,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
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
          actorEmployeeId = state.context.managerEmployeeId,
          actorName = state.context.managerName,
          role = NexRole.DEPARTMENT_MANAGER,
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
          actorEmployeeId = state.context.managerEmployeeId,
          actorName = state.context.managerName,
          role = NexRole.DEPARTMENT_MANAGER,
          departmentId = state.context.departmentId,
          pageContext = CopilotPageContext.WORKFORCE,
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
          actorEmployeeId = state.context.managerEmployeeId,
          actorName = state.context.managerName,
          role = NexRole.DEPARTMENT_MANAGER,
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
          actorEmployeeId = state.context.managerEmployeeId,
          actorName = state.context.managerName,
          role = NexRole.DEPARTMENT_MANAGER,
          departmentId = state.context.departmentId,
          departmentName = state.context.departmentName,
          position = "Department Manager",
        ),
      onNavigateTarget = { target ->
        showExperienceHub = false
        when (target) {
          ExperienceRouteTarget.WORKFLOW_APPROVALS -> showWorkflowHub = true
          ExperienceRouteTarget.TEAM_OVERTIME -> subScreen = ManagerSubScreen.APPROVALS
          ExperienceRouteTarget.LEAVE -> showLeaveHub = true
          ExperienceRouteTarget.ATTENDANCE -> currentTab = ManagerBottomNavTab.ORGANISASI
          ExperienceRouteTarget.PAYSLIP,
          ExperienceRouteTarget.DOCUMENTS ->
            managerViewModel.showFeedback("Beralih ke mode Karyawan untuk membuka ${target.label} pribadi.")
          ExperienceRouteTarget.HR_CONTRACTS,
          ExperienceRouteTarget.PAYROLL_RUN,
          ExperienceRouteTarget.TENANT_SECURITY ->
            managerViewModel.showFeedback("${target.label} dikelola oleh peran administratif terkait.")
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
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      onBack = { showExceptionHub = false },
    )
  }
  if (showLeaveHub) {
    com.example.feature.leave.presentation.hub.LeaveManagementHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showLeaveHub = false },
    )
  }
  if (showSchedulingHub) {
    com.example.feature.scheduling.ui.WorkforceSchedulingHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showSchedulingHub = false },
    )
  }
  if (showCalendarHub) {
    com.example.feature.calendar.ui.HolidayAvailabilityHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showCalendarHub = false },
    )
  }
  if (showPlanningHub) {
    com.example.feature.planning.ui.WorkforcePlanningHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showPlanningHub = false },
    )
  }
  if (showAnalyticsHub) {
    com.example.feature.analytics.ui.AnalyticsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showAnalyticsHub = false },
    )
  }
  if (showPerformanceHub) {
    com.example.feature.performance.ui.PerformanceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showPerformanceHub = false },
    )
  }
  if (showLndHub) {
    com.example.feature.lnd.ui.LndHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showLndHub = false },
    )
  }
  if (showCareerHub) {
    com.example.feature.career.ui.CareerHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showCareerHub = false },
    )
  }
  if (showEngagementHub) {
    com.example.feature.engagement.ui.EngagementHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showEngagementHub = false },
    )
  }
  if (showRelationsHub) {
    com.example.feature.relations.ui.RelationsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showRelationsHub = false },
    )
  }
  if (showDocumentsHub) {
    com.example.feature.documents.ui.DocumentsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showDocumentsHub = false },
    )
  }
  if (showComplianceHub) {
    com.example.feature.compliance.ui.ComplianceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.managerEmployeeId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = activeManagerRole,
          fullName = state.context.managerName,
          employeeId = state.context.managerEmployeeId,
          departmentId = state.context.departmentId,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showComplianceHub = false },
    )
  }
}
