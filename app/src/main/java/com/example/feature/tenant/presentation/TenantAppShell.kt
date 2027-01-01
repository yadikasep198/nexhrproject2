package com.example.feature.tenant.presentation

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
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.CreditCard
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
import com.example.feature.tenant.company.presentation.TenantCompanyScreen
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.tenant.dashboard.presentation.TenantHomeScreen
import com.example.feature.tenant.subscription.presentation.TenantSubscriptionScreen
import com.example.feature.tenant.support.presentation.TenantSupportOnboardingScreen
import com.example.feature.tenant.users.presentation.TenantUsersScreen

enum class TenantBottomNavTab(
  val route: String,
  val label: String,
  val activeIcon: ImageVector,
  val inactiveIcon: ImageVector,
) {
  BERANDA("tnt_beranda", "Beranda", Icons.Rounded.Home, Icons.Outlined.Home),
  PERUSAHAAN("tnt_perusahaan", "Perusahaan", Icons.Rounded.Business, Icons.Outlined.Business),
  PENGGUNA("tnt_pengguna", "Pengguna", Icons.Rounded.Group, Icons.Outlined.Group),
  LANGGANAN("tnt_langganan", "Langganan", Icons.Rounded.CreditCard, Icons.Outlined.CreditCard),
  PROFIL("tnt_profil", "Profil", Icons.Rounded.Person, Icons.Outlined.Person),
}

@Composable
fun TenantAppShell(
  tenantViewModel: TenantViewModel,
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
  val state by tenantViewModel.uiState.collectAsStateWithLifecycle()
  var currentTab by remember { mutableStateOf(TenantBottomNavTab.BERANDA) }
  var companySubTab by remember { mutableStateOf("profil") }
  var usersSubTab by remember { mutableStateOf("pengguna") }
  var subSubTab by remember { mutableStateOf("paket") }
  var showRegulatoryHub by remember { mutableStateOf(false) }
  var showWorkforceHub by remember { mutableStateOf(false) }
  var showWorkflowHub by remember { mutableStateOf(false) }
  var showCopilotHub by remember { mutableStateOf(false) }
  var showAnomalyHub by remember { mutableStateOf(false) }
  var showExperienceHub by remember { mutableStateOf(false) }
  var showSupportHub by remember { mutableStateOf(false) }
  var showWorkLocationsHub by remember { mutableStateOf(false) }
  var showExceptionHub by remember { mutableStateOf(false) }
  var showOvertimeHub by remember { mutableStateOf(false) }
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
  val geofenceEngine = remember { com.example.feature.attendance.geofence.GeofenceCoreEngine() }
  var geofenceDirectory by remember(state.context.tenantId) {
    mutableStateOf(com.example.feature.attendance.geofence.GeofenceDirectoryState())
  }
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(state.feedbackMessage) {
    val msg = state.feedbackMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      tenantViewModel.clearFeedback()
    }
  }

  BackHandler(enabled = currentTab != TenantBottomNavTab.BERANDA) {
    currentTab = TenantBottomNavTab.BERANDA
  }

  val alertCount = state.dashboard?.alerts?.size ?: 0
  val destinations =
    TenantBottomNavTab.entries.map { tab ->
      NexNavDestination(
        id = tab.route,
        label = tab.label,
        activeIcon = tab.activeIcon,
        inactiveIcon = tab.inactiveIcon,
        badgeCount = if (tab == TenantBottomNavTab.PENGGUNA) (state.dashboard?.expiredInvitesCount ?: 0) else if (tab == TenantBottomNavTab.BERANDA) alertCount else 0,
      )
    }

  Scaffold(
    modifier = Modifier.fillMaxSize().background(NexColors.Surface).statusBarsPadding(),
    containerColor = NexColors.Background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) { data -> NexSnackbar(data) } },
    bottomBar = {
      NexBottomNavigationBar(
        destinations = destinations,
        selectedId = currentTab.route,
        onSelect = { id -> TenantBottomNavTab.entries.firstOrNull { it.route == id }?.let { currentTab = it } },
      )
    },
  ) { innerPadding ->
    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      Crossfade(targetState = currentTab, label = "nexhr_tenant_tab_crossfade") { tab ->
        when (tab) {
          TenantBottomNavTab.BERANDA ->
            TenantHomeScreen(
              state = state,
              onNavigateAlert = { route, sub ->
                when (route) {
                  "perusahaan" -> { companySubTab = sub; currentTab = TenantBottomNavTab.PERUSAHAAN }
                  "pengguna" -> { usersSubTab = sub; currentTab = TenantBottomNavTab.PENGGUNA }
                  "langganan" -> { subSubTab = sub; currentTab = TenantBottomNavTab.LANGGANAN }
                }
              },
              onOpenCompany = { sub -> companySubTab = sub; currentTab = TenantBottomNavTab.PERUSAHAAN },
              onOpenUsers = { sub -> usersSubTab = sub; currentTab = TenantBottomNavTab.PENGGUNA },
              onOpenSubscription = { sub -> subSubTab = sub; currentTab = TenantBottomNavTab.LANGGANAN },
              onOpenProfile = { currentTab = TenantBottomNavTab.PROFIL },
              personalAttendanceState = nexUiState,
              onStartPersonalAttendance = onStartPersonalAttendance,
              onOpenPersonalAttendanceHistory = onOpenPersonalAttendanceHistory,
              onOpenWorkLocations = { showWorkLocationsHub = true },
            )

          TenantBottomNavTab.PERUSAHAAN ->
            TenantCompanyScreen(
              state = state,
              initialSubTab = companySubTab,
              onUpdateCompany = tenantViewModel::updateCompany,
              onSaveBranch = tenantViewModel::saveBranch,
              onUpdatePolicy = tenantViewModel::updatePolicy,
              onRefresh = tenantViewModel::refreshAll,
              onSelectTimezone = { tenantViewModel.updateTenantLocalization(timezone = it) },
              onSelectLanguage = { tenantViewModel.updateTenantLocalization(language = it) },
              onSelectCutiBersama = { tenantViewModel.updateTenantLocalization(cutiBersamaPolicy = it) },
              onLoadDemoOrg = tenantViewModel::loadPtNusaManufakturDemoOrg,
              onCreateBlankCustomOrg = tenantViewModel::createBlankCustomOrg,
              onApplyOptionalOrgTemplate = tenantViewModel::applyOptionalOrgTemplate,
              onAddOrgDepartment = tenantViewModel::addOrgDepartment,
              onAddOrgDivision = tenantViewModel::addOrgDivision,
              onAddOrgJobLevel = tenantViewModel::addOrgJobLevel,
              onAddOrgPosition = tenantViewModel::addOrgPosition,
            )

          TenantBottomNavTab.PENGGUNA ->
            TenantUsersScreen(
              state = state,
              initialSubTab = usersSubTab,
              onInviteUser = tenantViewModel::inviteUser,
              onResendInvite = tenantViewModel::resendInvitation,
              onRevokeInvite = tenantViewModel::revokeInvitation,
              onChangeUserStatus = tenantViewModel::changeUserStatus,
              onUpdateMfaPolicy = tenantViewModel::updateMfaPolicy,
              onRevokeSession = tenantViewModel::revokeSession,
              onRefresh = tenantViewModel::refreshAll,
              onDuplicateGovernanceRole = tenantViewModel::duplicateGovernanceRole,
              onToggleGovernanceAdminActive = tenantViewModel::setGovernanceAdminActive,
              onDecidePrivilegedOperation = tenantViewModel::decidePrivilegedOperation,
              onPublishEnterprisePolicy = tenantViewModel::publishEnterprisePolicy,
              onRevokeSupportAccessGrant = tenantViewModel::revokeSupportAccessGrant,
            )

          TenantBottomNavTab.LANGGANAN ->
            TenantSubscriptionScreen(
              state = state,
              initialSubTab = subSubTab,
              onToggleModule = tenantViewModel::toggleModule,
              onFilterAudit = tenantViewModel::filterAuditCategory,
              onSubmitPrivacyRequest = tenantViewModel::submitPrivacyRequest,
              onRequestOwnershipTransfer = tenantViewModel::requestOwnershipTransfer,
              onRefresh = tenantViewModel::refreshAll,
              onToggleOnboardingStep = tenantViewModel::updateOnboardingStep,
              onApplyIndustryTemplate = tenantViewModel::applyIndustryTemplate,
              onRequestOwnerRecovery = tenantViewModel::requestOwnerRecovery,
              onRequestTenantClosure = tenantViewModel::requestTenantClosure,
              onCancelClosureRequest = tenantViewModel::cancelClosureRequest,
              onCreateExportJob = tenantViewModel::createExportJob,
              onRequestPlanChange = tenantViewModel::requestPlanChange,
              onRequestCancelAtPeriodEnd = tenantViewModel::requestCancelSubscriptionAtPeriodEnd,
              onUpdateBillingProfile = tenantViewModel::updateBillingProfile,
            )

          TenantBottomNavTab.PROFIL ->
            Column(modifier = Modifier.fillMaxSize()) {
              Surface(
                color = NexColors.PrimaryContainer,
                modifier = Modifier.fillMaxWidth().testTag("tenant_profile_context_banner"),
              ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                  Text(
                    text = "${state.context.persona.label} Aktif • ${state.context.actorName} (${state.context.permissions.size} izin, No Super Admin)",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = NexColors.PrimaryDark,
                  )
                  Text(
                    text = "Onboarding & Bantuan lokal siap • Sync live Supabase, email/push & pg_cron SLA: BLOCKED.",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexColors.TextSecondary,
                  )
                  Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    TextButton(onClick = { tenantViewModel.applyPersona(TenantPersona.TENANT_OWNER) }, modifier = Modifier.testTag("tnt_persona_owner")) {
                      Text("Owner", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { tenantViewModel.applyPersona(TenantPersona.TENANT_ADMIN) }, modifier = Modifier.testTag("tnt_persona_admin")) {
                      Text("Admin", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { onSwitchToRole(NexRole.EMPLOYEE) }, modifier = Modifier.testTag("tnt_switch_employee_btn")) {
                      Text("Karyawan", color = NexColors.Primary, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { showExperienceHub = true }, modifier = Modifier.testTag("tnt_open_experience_btn")) {
                      Text("Hari Ini & Layanan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showRegulatoryHub = true }, modifier = Modifier.testTag("tnt_open_regulatory_hub_btn")) {
                      Text("Regulasi ID", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showWorkforceHub = true }, modifier = Modifier.testTag("tnt_open_workforce_hub_btn")) {
                      Text("Workforce", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showWorkflowHub = true }, modifier = Modifier.testTag("tnt_open_workflow_hub_btn")) {
                      Text("Workflow", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showCopilotHub = true }, modifier = Modifier.testTag("tnt_open_copilot_btn")) {
                      Text("AI Copilot", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showAnomalyHub = true }, modifier = Modifier.testTag("tnt_open_anomaly_btn")) {
                      Text("Risiko & Anomali", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showSupportHub = true }, modifier = Modifier.testTag("tnt_open_support_hub_btn")) {
                      Text("Onboarding & Bantuan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showExceptionHub = true }, modifier = Modifier.testTag("tnt_open_exceptions_btn")) {
                      Text("Terlambat & Absen", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showOvertimeHub = true }, modifier = Modifier.testTag("tnt_open_overtime_btn")) {
                      Text("Lembur", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showLeaveHub = true }, modifier = Modifier.testTag("tnt_open_leave_hub_btn")) {
                      Text("Manajemen Cuti", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showSchedulingHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_scheduling_hub_btn")) {
                      Text("Penjadwalan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showCalendarHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_calendar_hub_btn")) {
                      Text("Kalender & Libur", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showPlanningHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_planning_hub_btn")) {
                      Text("Perencanaan SDM", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showAnalyticsHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_analytics_hub_btn")) {
                      Text("Analitik & Laporan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showPerformanceHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_performance_hub_btn")) {
                      Text("Kinerja & KPI", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showLndHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_lnd_hub_btn")) {
                      Text("Pelatihan & L&D", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showCareerHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_career_hub_btn")) {
                      Text("Karier & Suksesi", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showEngagementHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_engagement_hub_btn")) {
                      Text("Engagement", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showRelationsHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_relations_hub_btn")) {
                      Text("Relasi & Kasus", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showDocumentsHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_documents_hub_btn")) {
                      Text("Dokumen", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showComplianceHub = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("tnt_open_compliance_hub_btn")) {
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
                onRefresh = tenantViewModel::refreshAll,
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
  if (showRegulatoryHub) {
    RegulatoryIntelligenceScreen(
      context =
        RegulatoryContext(
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          actorId = state.context.actorUserId,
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
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
          employeeId = state.context.actorUserId,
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
          actorEmployeeId = state.context.actorUserId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
        ),
      initialTab = "desainer",
      onBack = { showWorkflowHub = false },
    )
  }
  if (showCopilotHub) {
    CopilotHubScreen(
      context =
        CopilotContext(
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          actorEmployeeId = state.context.actorUserId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
          pageContext = CopilotPageContext.TENANT_ADMIN,
        ),
      initialTab = "tatakelola",
      onBack = { showCopilotHub = false },
    )
  }
  if (showAnomalyHub) {
    AnomalyHubScreen(
      context =
        AnomalyContext(
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          actorEmployeeId = state.context.actorUserId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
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
          actorEmployeeId = state.context.actorUserId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
          position = state.context.activeRole.displayName,
        ),
      onNavigateTarget = { target ->
        showExperienceHub = false
        when (target) {
          ExperienceRouteTarget.TENANT_SECURITY -> {
            usersSubTab = "keamanan"
            currentTab = TenantBottomNavTab.PENGGUNA
          }
          ExperienceRouteTarget.WORKFLOW_APPROVALS -> showWorkflowHub = true
          ExperienceRouteTarget.ATTENDANCE,
          ExperienceRouteTarget.LEAVE,
          ExperienceRouteTarget.PAYSLIP,
          ExperienceRouteTarget.DOCUMENTS ->
            tenantViewModel.showFeedback("Gunakan mode Karyawan untuk membuka ${target.label} pribadi.")
          ExperienceRouteTarget.TEAM_OVERTIME,
          ExperienceRouteTarget.HR_CONTRACTS,
          ExperienceRouteTarget.PAYROLL_RUN ->
            tenantViewModel.showFeedback("${target.label} tersedia pada mode peran operasional terkait.")
          else -> Unit
        }
      },
      onBack = { showExperienceHub = false },
    )
  }
  if (showSupportHub) {
    TenantSupportOnboardingScreen(
      snapshot = state.supportSnapshot,
      canManageCompany = state.context.hasPermission(TenantPermissions.COMPANY_MANAGE),
      canManageUsers = state.context.hasPermission(TenantPermissions.USER_MANAGE),
      onToggleStage = tenantViewModel::toggleSupportOnboardingStage,
      onApplyTemplate = tenantViewModel::applySupportIndustryTemplate,
      onCompleteTask = tenantViewModel::completeOnboardingTask,
      onRunCsvImport = tenantViewModel::runEmployeeCsvImport,
      onSearchKb = tenantViewModel::searchKnowledgeBase,
      onKbHelpful = tenantViewModel::submitKbHelpful,
      onCreateTicket = tenantViewModel::createSupportTicket,
      onReplyTicket = tenantViewModel::replySupportTicket,
      onCloseTicket = tenantViewModel::closeSupportTicket,
      onSubmitFeedback = tenantViewModel::submitCustomerFeedback,
      onBack = { showSupportHub = false },
    )
  }
  if (showWorkLocationsHub) {
    val actor =
      com.example.feature.attendance.core.AttendanceActorContext(
        authUserId = state.context.actorUserId,
        tenantId = state.context.tenantId,
        companyName = state.context.companyName,
        role = state.context.activeRole,
        fullName = state.context.actorName,
      )
    val policy = geofenceEngine.resolvePolicy(geofenceDirectory, state.context.tenantId)
    val canManage = geofenceEngine.canManageWorkLocations(actor)
    val visibleLocations =
      geofenceEngine.listWorkLocations(geofenceDirectory, actor, includeInactive = canManage)
        .getOrDefault(emptyList())
    val overlaps =
      geofenceEngine.detectOverlappingLocations(geofenceDirectory, actor).getOrDefault(emptyList())
    val fraudEvents =
      geofenceEngine.listFraudEvents(geofenceDirectory, actor).getOrDefault(emptyList())
    val versions =
      geofenceEngine.listVersions(geofenceDirectory, actor).getOrDefault(emptyList())
    val auditLogs =
      geofenceEngine.listAuditLogs(geofenceDirectory, actor).getOrDefault(emptyList())
    val locationEvents =
      geofenceDirectory.locationEvents
        .filter { it.tenantId == state.context.tenantId }
        .sortedByDescending { it.serverRecordedAtEpochMs }
    com.example.feature.attendance.geofence.WorkLocationsManagementScreen(
      tenantId = state.context.tenantId,
      companyName = state.context.companyName,
      locations = visibleLocations,
      canManage = canManage,
      privacyNotice = policy.privacyPurpose,
      onSaveLocation = { candidate ->
        geofenceEngine.upsertWorkLocation(geofenceDirectory, actor, candidate).map { (next, _) ->
          geofenceDirectory = next
        }
      },
      onToggleActive = { id, active ->
        geofenceEngine.setWorkLocationActive(geofenceDirectory, actor, id, active).onSuccess { next ->
          geofenceDirectory = next
        }
      },
      overlaps = overlaps,
      fraudEvents = fraudEvents,
      versions = versions,
      auditLogs = auditLogs,
      locationEvents = locationEvents,
      onReviewFraudEvent = { fraudEventId, decision, note ->
        geofenceEngine
          .reviewFraudEvent(geofenceDirectory, actor, fraudEventId, decision, note)
          .onSuccess { (next, _) -> geofenceDirectory = next }
      },
      onAssignEmployee = { empId, locId, isPrimary, deptId, shifts ->
        geofenceEngine
          .assignEmployeeToLocation(
            state = geofenceDirectory,
            actor = actor,
            employeeId = empId,
            workLocationId = locId,
            isPrimary = isPrimary,
            departmentId = deptId,
            allowedShiftIds = shifts,
          )
          .map { next -> geofenceDirectory = next }
      },
      onBack = { showWorkLocationsHub = false },
    )
  }
  if (showExceptionHub) {
    com.example.feature.attendance.exception.AttendanceExceptionHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      onBack = { showExceptionHub = false },
    )
  }
  if (showOvertimeHub) {
    com.example.feature.attendance.overtime.OvertimeHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      onBack = { showOvertimeHub = false },
    )
  }
  if (showLeaveHub) {
    com.example.feature.leave.presentation.hub.LeaveManagementHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showLeaveHub = false },
    )
  }
  if (showSchedulingHub) {
    com.example.feature.scheduling.ui.WorkforceSchedulingHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showSchedulingHub = false },
    )
  }
  if (showCalendarHub) {
    com.example.feature.calendar.ui.HolidayAvailabilityHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showCalendarHub = false },
    )
  }
  if (showPlanningHub) {
    com.example.feature.planning.ui.WorkforcePlanningHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showPlanningHub = false },
    )
  }
  if (showAnalyticsHub) {
    com.example.feature.analytics.ui.AnalyticsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showAnalyticsHub = false },
    )
  }
  if (showPerformanceHub) {
    com.example.feature.performance.ui.PerformanceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showPerformanceHub = false },
    )
  }
  if (showLndHub) {
    com.example.feature.lnd.ui.LndHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showLndHub = false },
    )
  }
  if (showCareerHub) {
    com.example.feature.career.ui.CareerHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showCareerHub = false },
    )
  }
  if (showEngagementHub) {
    com.example.feature.engagement.ui.EngagementHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showEngagementHub = false },
    )
  }
  if (showRelationsHub) {
    com.example.feature.relations.ui.RelationsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showRelationsHub = false },
    )
  }
  if (showDocumentsHub) {
    com.example.feature.documents.ui.DocumentsHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showDocumentsHub = false },
    )
  }
  if (showComplianceHub) {
    com.example.feature.compliance.ui.ComplianceHubHost(
      actor =
        com.example.feature.attendance.core.AttendanceActorContext(
          authUserId = state.context.actorUserId,
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          role = state.context.activeRole,
          fullName = state.context.actorName,
        ),
      accessTokenProvider = authViewModel?.let { vm -> { vm.currentAccessToken() } },
      onBack = { showComplianceHub = false },
    )
  }
}
