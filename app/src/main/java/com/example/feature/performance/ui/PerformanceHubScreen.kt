package com.example.feature.performance.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.performance.CycleOperation
import com.example.feature.performance.FeedbackCategory
import com.example.feature.performance.FeedbackType
import com.example.feature.performance.GoalLevel
import com.example.feature.performance.KpiMeasurementMethod
import com.example.feature.performance.NexPerformanceRepository
import com.example.feature.performance.NexSharedPerformanceRepositoryRegistry
import com.example.feature.performance.PerformanceGoal
import com.example.feature.performance.PerformanceHubSnapshot
import com.example.feature.performance.PerformanceKpiAssignment
import com.example.feature.performance.PerformanceRoleGuard
import com.example.feature.performance.PerformanceSyncState
import com.example.feature.performance.PerformanceTenantSettings
import com.example.feature.performance.PipOperation
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun PerformanceHubHost(
  actor: AttendanceActorContext,
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexPerformanceRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedPerformanceRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val snapshot by repository.snapshot.collectAsStateWithLifecycle()
  val syncState by repository.syncState.collectAsStateWithLifecycle()
  val realtimeState by repository.realtimeState.collectAsStateWithLifecycle()
  val lastSyncedAt by repository.lastSyncedAtEpochMs.collectAsStateWithLifecycle()
  val isStale by repository.isStale.collectAsStateWithLifecycle()
  val scope = rememberCoroutineScope()

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    repository.attachSuspendTokenProvider(accessTokenProvider)
    repository.loadAll(actor)
  }

  PerformanceHubScreen(
    actor = actor,
    snapshot = snapshot,
    syncState = syncState,
    realtimeState = realtimeState,
    lastSyncedAtEpochMs = lastSyncedAt,
    isStale = isStale,
    onRefresh = { scope.launch { repository.loadAll(actor) } },
    onSaveSettings = { settings -> scope.launch { repository.upsertSettings(actor, settings) } },
    onUpsertKpi = { code, title, cat, desc, unit, method, wt, tgt, cId, empId, archive ->
      scope.launch {
        repository.upsertKpi(actor, code, title, cat, desc, unit, method, wt, tgt, cId, empId, archive)
      }
    },
    onRecordKpiMeasurement = { assignId, actualVal, path ->
      scope.launch { repository.recordKpiMeasurement(actor, assignId, actualVal, path) }
    },
    onUpsertGoal = { level, title, spec, meas, dead, wt, tgt, ownerId ->
      scope.launch { repository.upsertGoal(actor, snapshot.activeCycleId, level, title, spec, meas, dead, wt, tgt, ownerId) }
    },
    onUpdateGoalProgress = { goalId, valNum, note, approveStatus ->
      scope.launch { repository.updateGoalProgress(actor, goalId, valNum, note, approveStatus) }
    },
    onManageCycle = { op, cycleId, code, title, type, start, end, reason ->
      scope.launch { repository.manageCycle(actor, op, cycleId, code, title, type, start, end, reason) }
    },
    onSubmitSelfAssessment = { cId, comments, submit ->
      scope.launch { repository.submitSelfAssessment(actor, cId, comments, submit) }
    },
    onSubmitManagerAssessment = { cId, empId, comments ->
      scope.launch { repository.submitManagerAssessment(actor, cId, empId, comments, submit = true) }
    },
    onCalibrate = { cId, empId, score, reason, approve ->
      scope.launch { repository.calibrateAndFinalize(actor, cId, empId, score, reason, approve) }
    },
    onManagePip = { op, empId, pipId, reason, obj, act ->
      scope.launch { repository.managePip(actor, op, empId, pipId, reason, objectiveTitle = obj, actionTitle = act) }
    },
    onSendFeedback = { recId, type, cat, msg ->
      scope.launch { repository.sendFeedback(actor, recId, type, cat, msg) }
    },
    onAcknowledgeFeedback = { fbId ->
      scope.launch { repository.acknowledgeFeedback(actor, fbId) }
    },
    onUpsertCompetency = { code, title, cat, def ->
      scope.launch { repository.upsertCompetency(actor, code, title, cat, def) }
    },
    onBack = onBack,
  )
}

@Composable
fun PerformanceHubScreen(
  actor: AttendanceActorContext,
  snapshot: PerformanceHubSnapshot,
  syncState: PerformanceSyncState,
  realtimeState: RealtimeConnectionState,
  lastSyncedAtEpochMs: Long?,
  isStale: Boolean,
  onRefresh: () -> Unit,
  onSaveSettings: (PerformanceTenantSettings) -> Unit = {},
  onUpsertKpi: (String, String, String, String, String, KpiMeasurementMethod, Double, Double, String?, String?, Boolean) -> Unit = { _, _, _, _, _, _, _, _, _, _, _ -> },
  onRecordKpiMeasurement: (String, Double, String?) -> Unit = { _, _, _ -> },
  onUpsertGoal: (GoalLevel, String, String, String, String, Double, Double, String?) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onUpdateGoalProgress: (String, Double, String, String?) -> Unit = { _, _, _, _ -> },
  onManageCycle: (CycleOperation, String?, String?, String?, String, String?, String?, String) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onSubmitSelfAssessment: (String, String, Boolean) -> Unit = { _, _, _ -> },
  onSubmitManagerAssessment: (String, String, String) -> Unit = { _, _, _ -> },
  onCalibrate: (String, String, Double, String, Boolean) -> Unit = { _, _, _, _, _ -> },
  onManagePip: (PipOperation, String?, String?, String, String, String) -> Unit = { _, _, _, _, _, _ -> },
  onSendFeedback: (String, FeedbackType, FeedbackCategory, String) -> Unit = { _, _, _, _ -> },
  onAcknowledgeFeedback: (String) -> Unit = {},
  onUpsertCompetency: (String, String, String, String) -> Unit = { _, _, _, _ -> },
  onBack: () -> Unit,
) {
  BackHandler(onBack = onBack)

  val canOpen = PerformanceRoleGuard.canOpenHub(actor)
  val canManageKpis = PerformanceRoleGuard.canManageKpis(actor, snapshot.permissions)
  val canManageCycles = PerformanceRoleGuard.canManageCycles(actor, snapshot.permissions)
  val canAssessTeam = PerformanceRoleGuard.canAssessTeam(actor, snapshot.permissions)
  val canCalibrate = PerformanceRoleGuard.canCalibrateOrApprove(actor, snapshot.permissions)
  val canManagePip = PerformanceRoleGuard.canManagePip(actor, snapshot.permissions)

  val tabs = remember {
    listOf(
      NexTabItem("overview", "Ringkasan"),
      NexTabItem("kpi", "KPI"),
      NexTabItem("goals", "Goal & Kompetensi"),
      NexTabItem("cycles", "Siklus"),
      NexTabItem("assessments", "Penilaian"),
      NexTabItem("pip_feedback", "PIP & Feedback"),
    )
  }
  var selectedTab by remember { mutableStateOf("overview") }
  var showCreateKpiDialog by remember { mutableStateOf(false) }
  var measureTarget by remember { mutableStateOf<PerformanceKpiAssignment?>(null) }
  var showCreateGoalDialog by remember { mutableStateOf(false) }
  var goalProgressTarget by remember { mutableStateOf<PerformanceGoal?>(null) }
  var showCreateCycleDialog by remember { mutableStateOf(false) }
  var showSettingsDialog by remember { mutableStateOf(false) }

  Column(modifier = Modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("perf_back_btn")) {
        Text("Kembali")
      }
      NexTopBar(title = "Kinerja & KPI", onRefreshClick = onRefresh, modifier = Modifier.weight(1f))
    }

    if (!canOpen) {
      NexEmptyState(title = "Akses Dibatasi", message = "Modul Kinerja & KPI hanya tersedia untuk anggota tenant aktif.")
      return@Column
    }

    NexCard(
      modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp),
      contentPadding = PaddingValues(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          NexStatusBadge(
            text = "Realtime: ${realtimeState.label}",
            style = when (realtimeState) {
              RealtimeConnectionState.CONNECTED -> NexBadgeStyle.Success
              RealtimeConnectionState.CONNECTING,
              RealtimeConnectionState.RECONNECTING -> NexBadgeStyle.Warning
              RealtimeConnectionState.ERROR -> NexBadgeStyle.Error
              RealtimeConnectionState.DISCONNECTED -> NexBadgeStyle.Neutral
            },
            modifier = Modifier.testTag("perf_realtime_badge"),
          )
          lastSyncedAtEpochMs?.let { ts ->
            val fmt = remember(ts) { SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).format(Date(ts)) }
            Text("Sync $fmt", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          }
        }
        if (canManageCycles || canManageKpis) {
          OutlinedButton(
            onClick = { showSettingsDialog = true },
            modifier = Modifier.heightIn(min = 48.dp).testTag("perf_settings_btn"),
          ) { Text("Kebijakan") }
        }
      }
    }

    if (isStale) {
      Surface(color = NexColors.WarningContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
        Text(
          "Koneksi Realtime terputus/stale — ketuk segarkan saat online untuk sinkronisasi terbaru.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.Warning,
          modifier = Modifier.padding(8.dp).testTag("perf_stale_banner"),
        )
      }
    }

    when (syncState) {
      PerformanceSyncState.Loading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      is PerformanceSyncState.Error -> {
        Surface(color = NexColors.ErrorContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding, vertical = 4.dp)) {
          Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.Error, modifier = Modifier.padding(10.dp).testTag("perf_error_banner"))
        }
      }
      is PerformanceSyncState.Success -> {
        syncState.message?.let { msg ->
          Surface(color = NexColors.PrimaryContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding, vertical = 4.dp)) {
            Text(msg, style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark, modifier = Modifier.padding(10.dp))
          }
        }
      }
      PerformanceSyncState.Idle -> Unit
    }

    NexTabRow(
      tabs = tabs,
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding).testTag("perf_tabs"),
    )

    when (selectedTab) {
      "overview" -> PerformanceOverviewAndAnalyticsTab(snapshot = snapshot)
      "kpi" -> KpiManagementTab(
        snapshot = snapshot,
        canManageKpis = canManageKpis,
        onOpenCreateKpi = { showCreateKpiDialog = true },
        onRecordActual = { measureTarget = it },
        onArchiveKpi = { code, title, cat -> onUpsertKpi(code, title, cat, "", "%", KpiMeasurementMethod.HIGHER_IS_BETTER, 0.0, 0.0, snapshot.activeCycleId, null, true) },
      )
      "goals" -> GoalsAndCompetenciesTab(
        snapshot = snapshot,
        canApproveGoals = canManageKpis || canAssessTeam,
        canManageCompetencies = canManageKpis || canCalibrate,
        onOpenCreateGoal = { showCreateGoalDialog = true },
        onOpenGoalProgress = { goalProgressTarget = it },
        onApproveGoal = { goalId, ok -> onUpdateGoalProgress(goalId, 0.0, if (ok) "Disetujui" else "Ditolak", if (ok) "APPROVED" else "REJECTED") },
        onUpsertCompetency = onUpsertCompetency,
      )
      "cycles" -> CyclesTab(
        snapshot = snapshot,
        canManageCycles = canManageCycles,
        onOpenCreateCycle = { showCreateCycleDialog = true },
        onManageCycle = { op, cid, reason -> onManageCycle(op, cid, null, null, "ANNUAL", null, null, reason) },
      )
      "assessments" -> AssessmentsAndCalibrationTab(
        snapshot = snapshot,
        canAssessTeam = canAssessTeam,
        canCalibrateOrApprove = canCalibrate,
        onSubmitSelfAssessment = onSubmitSelfAssessment,
        onSubmitManagerAssessment = onSubmitManagerAssessment,
        onCalibrate = onCalibrate,
      )
      "pip_feedback" -> PipAndFeedbackTab(
        snapshot = snapshot,
        showPipSection = canManagePip || snapshot.permissions.canViewPip || snapshot.pips.isNotEmpty(),
        canManagePip = canManagePip,
        onManagePip = onManagePip,
        onSendFeedback = onSendFeedback,
        onAcknowledgeFeedback = onAcknowledgeFeedback,
      )
    }
  }

  if (showCreateKpiDialog) {
    KpiFormDialog(
      cycles = snapshot.cycles,
      teamEmployees = snapshot.teamEmployees,
      activeCycleId = snapshot.activeCycleId,
      onDismiss = { showCreateKpiDialog = false },
      onSave = { code, title, cat, desc, unit, method, wt, tgt, cId, empId ->
        showCreateKpiDialog = false
        onUpsertKpi(code, title, cat, desc, unit, method, wt, tgt, cId, empId, false)
      },
    )
  }
  measureTarget?.let { target ->
    KpiMeasurementDialog(
      assignment = target,
      onDismiss = { measureTarget = null },
      onSubmit = { actualVal, path ->
        measureTarget = null
        onRecordKpiMeasurement(target.id, actualVal, path)
      },
    )
  }
  if (showCreateGoalDialog) {
    GoalFormDialog(
      activeCycleId = snapshot.activeCycleId,
      teamEmployees = snapshot.teamEmployees,
      canAssignOthers = canManageKpis || canAssessTeam,
      onDismiss = { showCreateGoalDialog = false },
      onSave = { lv, title, spec, meas, dead, wt, tgt, ownerId ->
        showCreateGoalDialog = false
        onUpsertGoal(lv, title, spec, meas, dead, wt, tgt, ownerId)
      },
    )
  }
  goalProgressTarget?.let { goal ->
    GoalProgressDialog(
      goal = goal,
      onDismiss = { goalProgressTarget = null },
      onSubmit = { newVal, note ->
        goalProgressTarget = null
        onUpdateGoalProgress(goal.id, newVal, note, null)
      },
    )
  }
  if (showCreateCycleDialog) {
    CycleFormDialog(
      onDismiss = { showCreateCycleDialog = false },
      onCreate = { code, title, type, start, end ->
        showCreateCycleDialog = false
        onManageCycle(CycleOperation.CREATE, null, code, title, type, start, end, "Buat siklus baru")
      },
    )
  }
  if (showSettingsDialog) {
    PerformanceSettingsDialog(
      initial = snapshot.settings,
      onDismiss = { showSettingsDialog = false },
      onSave = { next ->
        showSettingsDialog = false
        onSaveSettings(next)
      },
    )
  }
}
