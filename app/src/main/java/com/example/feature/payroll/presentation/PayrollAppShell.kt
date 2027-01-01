package com.example.feature.payroll.presentation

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
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Tune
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
import com.example.feature.payroll.components.presentation.PayrollComponentsScreen
import com.example.feature.payroll.core.domain.PayrollPersona
import com.example.feature.payroll.dashboard.presentation.PayrollHomeScreen
import com.example.feature.payroll.explainability.core.domain.ExplainabilityContext
import com.example.feature.payroll.explainability.presentation.PayrollExplainabilityHubScreen
import com.example.feature.payroll.reports.presentation.PayrollReportsScreen
import com.example.feature.payroll.runs.presentation.PayrollRunsScreen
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
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.lnd.ui.LndHubHost

enum class PayrollBottomNavTab(
  val route: String,
  val label: String,
  val activeIcon: ImageVector,
  val inactiveIcon: ImageVector,
) {
  BERANDA("pay_beranda", "Beranda", Icons.Rounded.Home, Icons.Outlined.Home),
  PAYROLL("pay_payroll", "Payroll", Icons.Rounded.Payments, Icons.Outlined.Payments),
  KOMPONEN("pay_komponen", "Komponen", Icons.Rounded.Tune, Icons.Outlined.Tune),
  LAPORAN("pay_laporan", "Laporan", Icons.Rounded.Assessment, Icons.Outlined.Assessment),
  PROFIL("pay_profil", "Profil", Icons.Rounded.Person, Icons.Outlined.Person),
}

@Composable
fun PayrollAppShell(
  payrollViewModel: PayrollViewModel,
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
  val state by payrollViewModel.uiState.collectAsStateWithLifecycle()
  var currentTab by remember { mutableStateOf(PayrollBottomNavTab.BERANDA) }
  var runInitialTab by remember { mutableStateOf("kalkulasi") }
  var compInitialTab by remember { mutableStateOf("komponen") }
  var repInitialTab by remember { mutableStateOf("laporan") }
  var showRegulatoryHub by remember { mutableStateOf(false) }
  var showExplainabilityHub by remember { mutableStateOf(false) }
  var showWorkforceHub by remember { mutableStateOf(false) }
  var showWorkflowHub by remember { mutableStateOf(false) }
  var showCopilotHub by remember { mutableStateOf(false) }
  var showAnomalyHub by remember { mutableStateOf(false) }
  var showExperienceHub by remember { mutableStateOf(false) }
  var showLndHub by remember { mutableStateOf(false) }
  var showCareerHub by remember { mutableStateOf(false) }
  var showEngagementHub by remember { mutableStateOf(false) }
  var showRelationsHub by remember { mutableStateOf(false) }
  var showDocumentsHub by remember { mutableStateOf(false) }
  var showComplianceHub by remember { mutableStateOf(false) }
  var explainabilityEmployeeId by remember { mutableStateOf<String?>(null) }
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(state.feedbackMessage) {
    val msg = state.feedbackMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      payrollViewModel.clearFeedback()
    }
  }

  BackHandler(enabled = currentTab != PayrollBottomNavTab.BERANDA) {
    currentTab = PayrollBottomNavTab.BERANDA
  }

  val pendingCount = state.summary?.pendingApprovalCount ?: 0
  val destinations =
    PayrollBottomNavTab.entries.map { tab ->
      NexNavDestination(
        id = tab.route,
        label = tab.label,
        activeIcon = tab.activeIcon,
        inactiveIcon = tab.inactiveIcon,
        badgeCount = if (tab == PayrollBottomNavTab.PAYROLL) pendingCount else 0,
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
        onSelect = { id -> PayrollBottomNavTab.entries.firstOrNull { it.route == id }?.let { currentTab = it } },
      )
    },
  ) { innerPadding ->
    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      Crossfade(targetState = currentTab, label = "nexhr_payroll_tab_crossfade") { tab ->
        when (tab) {
          PayrollBottomNavTab.BERANDA ->
            PayrollHomeScreen(
              state = state,
              onOpenRunsTab = { sub -> runInitialTab = sub; currentTab = PayrollBottomNavTab.PAYROLL },
              onOpenComponentsTab = { sub -> compInitialTab = sub; currentTab = PayrollBottomNavTab.KOMPONEN },
              onOpenReportsTab = { sub -> repInitialTab = sub; currentTab = PayrollBottomNavTab.LAPORAN },
              onOpenProfile = { currentTab = PayrollBottomNavTab.PROFIL },
              personalAttendanceState = nexUiState,
              onStartPersonalAttendance = onStartPersonalAttendance,
              onOpenPersonalAttendanceHistory = onOpenPersonalAttendanceHistory,
            )

          PayrollBottomNavTab.PAYROLL ->
            PayrollRunsScreen(
              state = state,
              initialTab = runInitialTab,
              onCreatePeriod = payrollViewModel::createPeriod,
              onRunCalculation = payrollViewModel::runCalculation,
              onSubmitForApproval = payrollViewModel::submitRunForApproval,
              onDecideApproval = payrollViewModel::decideRunApproval,
              onSelectBreakdown = payrollViewModel::selectEmployeeBreakdown,
              onConfirmPayment = payrollViewModel::confirmManualPayment,
              onRetryPayment = payrollViewModel::retryFailedPayment,
              onOpenExplainability = { empId ->
                explainabilityEmployeeId = empId
                showExplainabilityHub = true
              },
              onRefresh = payrollViewModel::refreshAll,
            )

          PayrollBottomNavTab.KOMPONEN ->
            PayrollComponentsScreen(
              state = state,
              initialTab = compInitialTab,
              onToggleComponent = payrollViewModel::toggleComponent,
              onCreateComponent = payrollViewModel::createComponent,
              onDecideReimbursement = payrollViewModel::decideReimbursement,
              onDecideCorrection = payrollViewModel::decideCorrection,
              onRefresh = payrollViewModel::refreshAll,
            )

          PayrollBottomNavTab.LAPORAN ->
            PayrollReportsScreen(
              state = state,
              initialTab = repInitialTab,
              onRequestExport = { fmt -> payrollViewModel.showFeedback("Ekspor $fmt memerlukan server Supabase live (status: BLOCKED).") },
              onRefresh = payrollViewModel::refreshAll,
              onOpenRegulatoryHub = { showRegulatoryHub = true },
              onOpenExplainability = {
                explainabilityEmployeeId = null
                showExplainabilityHub = true
              },
            )

          PayrollBottomNavTab.PROFIL ->
            Column(modifier = Modifier.fillMaxSize()) {
              Surface(
                color = NexColors.PrimaryContainer,
                modifier = Modifier.fillMaxWidth().testTag("payroll_profile_context_banner"),
              ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                  Text(
                    text = "${state.context.persona.label} Aktif • ${state.context.actorName} (${state.context.permissions.size} izin, No Super Admin)",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = NexColors.PrimaryDark,
                  )
                  Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    TextButton(onClick = { payrollViewModel.applyPersona(PayrollPersona.PAYROLL_ADMIN) }, modifier = Modifier.testTag("pay_persona_admin")) {
                      Text("Admin", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { payrollViewModel.applyPersona(PayrollPersona.FINANCE_MANAGER) }, modifier = Modifier.testTag("pay_persona_finance")) {
                      Text("Finance", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { payrollViewModel.applyPersona(PayrollPersona.PAYROLL_APPROVER) }, modifier = Modifier.testTag("pay_persona_approver")) {
                      Text("Approver", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { onSwitchToRole(NexRole.EMPLOYEE) }, modifier = Modifier.testTag("pay_switch_employee_btn")) {
                      Text("Karyawan", color = NexColors.Primary, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { showExperienceHub = true }, modifier = Modifier.testTag("pay_open_experience_btn")) {
                      Text("Hari Ini & Layanan", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showWorkforceHub = true }, modifier = Modifier.testTag("pay_open_workforce_hub_btn")) {
                      Text("Workforce Cost", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showWorkflowHub = true }, modifier = Modifier.testTag("pay_open_workflow_hub_btn")) {
                      Text("Workflow", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showCopilotHub = true }, modifier = Modifier.testTag("pay_open_copilot_btn")) {
                      Text("AI Copilot", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showAnomalyHub = true }, modifier = Modifier.testTag("pay_open_anomaly_btn")) {
                      Text("Anomali Payroll", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(
                      onClick = { showLndHub = true },
                      modifier = Modifier.heightIn(min = 48.dp).testTag("pay_open_lnd_hub_btn"),
                    ) {
                      Text("Anggaran & L&D", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(
                      onClick = { showCareerHub = true },
                      modifier = Modifier.heightIn(min = 48.dp).testTag("pay_open_career_hub_btn"),
                    ) {
                      Text("Analitik Karier", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(
                      onClick = { showEngagementHub = true },
                      modifier = Modifier.heightIn(min = 48.dp).testTag("pay_open_engagement_hub_btn"),
                    ) {
                      Text("Engagement", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(
                      onClick = { showRelationsHub = true },
                      modifier = Modifier.heightIn(min = 48.dp).testTag("pay_open_relations_hub_btn"),
                    ) {
                      Text("Relasi & Kasus", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(
                      onClick = { showDocumentsHub = true },
                      modifier = Modifier.heightIn(min = 48.dp).testTag("pay_open_documents_hub_btn"),
                    ) {
                      Text("Dokumen", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(
                      onClick = { showComplianceHub = true },
                      modifier = Modifier.heightIn(min = 48.dp).testTag("pay_open_compliance_hub_btn"),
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
                onRefresh = payrollViewModel::refreshAll,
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
          actorId = state.context.actorEmployeeId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
        ),
      onBack = { showRegulatoryHub = false },
    )
  }
  if (showExplainabilityHub) {
    PayrollExplainabilityHubScreen(
      context =
        ExplainabilityContext(
          tenantId = state.context.tenantId,
          companyName = state.context.companyName,
          actorEmployeeId = state.context.actorEmployeeId,
          actorName = state.context.actorName,
          role = state.context.activeRole,
        ),
      initialEmployeeId = explainabilityEmployeeId,
      onBack = { showExplainabilityHub = false },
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
      initialTab = "biaya",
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
          pageContext = CopilotPageContext.PAYROLL,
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
          ExperienceRouteTarget.PAYROLL_RUN -> {
            runInitialTab = "kalkulasi"
            currentTab = PayrollBottomNavTab.PAYROLL
          }
          ExperienceRouteTarget.WORKFLOW_APPROVALS -> showWorkflowHub = true
          ExperienceRouteTarget.PAYSLIP -> showExplainabilityHub = true
          ExperienceRouteTarget.ATTENDANCE,
          ExperienceRouteTarget.LEAVE,
          ExperienceRouteTarget.DOCUMENTS ->
            payrollViewModel.showFeedback("Gunakan mode Karyawan untuk membuka ${target.label} pribadi.")
          ExperienceRouteTarget.TEAM_OVERTIME,
          ExperienceRouteTarget.HR_CONTRACTS,
          ExperienceRouteTarget.TENANT_SECURITY ->
            payrollViewModel.showFeedback("${target.label} tersedia pada mode peran operasional terkait.")
          else -> Unit
        }
      },
      onBack = { showExperienceHub = false },
    )
  }
  if (showLndHub) {
    LndHubHost(
      actor = AttendanceActorContext(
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
      actor = AttendanceActorContext(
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
      actor = AttendanceActorContext(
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
      actor = AttendanceActorContext(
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
      actor = AttendanceActorContext(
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
      actor = AttendanceActorContext(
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
