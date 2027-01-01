package com.example.feature.intelligence.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
import com.example.feature.intelligence.ForecastMethod
import com.example.feature.intelligence.ForecastMetricCode
import com.example.feature.intelligence.InsightActionStatus
import com.example.feature.intelligence.IntelligenceDashboardSnapshot
import com.example.feature.intelligence.IntelligenceExportArtifact
import com.example.feature.intelligence.IntelligenceExportFormat
import com.example.feature.intelligence.IntelligenceFilter
import com.example.feature.intelligence.IntelligenceRoleGuard
import com.example.feature.intelligence.IntelligenceSettings
import com.example.feature.intelligence.IntelligenceSyncState
import com.example.feature.intelligence.IntelligenceTab
import com.example.feature.intelligence.NexIntelligenceRepository
import com.example.feature.intelligence.NexSharedIntelligenceRepositoryRegistry
import com.example.feature.intelligence.RiskInsightItem
import com.example.feature.intelligence.presentation.IntelligenceHubViewModel
import com.example.feature.intelligence.presentation.IntelligenceHubViewModelFactory
import com.example.feature.intelligence.presentation.IntelligenceUiEvent
import java.io.File

@Composable
fun IntelligenceHubHost(
  actor: AttendanceActorContext,
  initialTab: String? = null,
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexIntelligenceRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedIntelligenceRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val exportDir = remember(context) { File(context.cacheDir, "intelligence_reports") }
  val factory = remember(repository) { IntelligenceHubViewModelFactory(repository) }
  val viewModel: IntelligenceHubViewModel = viewModel(key = "intelligence_hub_${actor.tenantId}", factory = factory)
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  var toastFeedback by remember { mutableStateOf<IntelligenceUiEvent.Feedback?>(null) }
  var exportBanner by remember { mutableStateOf<IntelligenceExportArtifact?>(null) }

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    exportBanner = null
    viewModel.initialize(actor, accessTokenProvider)
  }
  LaunchedEffect(viewModel) {
    viewModel.events.collect { ev ->
      when (ev) {
        is IntelligenceUiEvent.Feedback -> toastFeedback = ev
        is IntelligenceUiEvent.ExportReady -> exportBanner = ev.artifact
      }
    }
  }

  IntelligenceHubScreen(
    actor = actor,
    initialTab = IntelligenceTab.fromInitialTab(initialTab),
    snapshot = uiState.snapshot,
    syncState = uiState.syncState,
    realtimeState = uiState.realtimeState,
    isStale = uiState.isStale,
    activeFilter = uiState.activeFilter,
    transientFeedback = toastFeedback?.message,
    isErrorFeedback = toastFeedback?.isError == true,
    exportBanner = exportBanner,
    onDismissFeedback = { toastFeedback = null },
    onDismissExportBanner = { exportBanner = null },
    onRefresh = { viewModel.refresh(actor) },
    onApplyFilter = { viewModel.applyFilter(actor, it) },
    onRefreshSnapshots = { viewModel.refreshMonthlySnapshots(actor) },
    onRunForecast = { m, h, meth, dept, note -> viewModel.runForecast(actor, m, h, meth, dept, note) },
    onCreateScenario = { n, p, h, a, o, s, note -> viewModel.saveScenario(actor, n, p, actor.departmentId, h, a, o, s, note) },
    onEvaluateRisks = { viewModel.evaluateRisks(actor) },
    onUpdateInsightAction = { insId, st, empId, plan, due, follow, res ->
      viewModel.updateInsightAction(actor, insId, st, empId, plan, due, follow, res)
    },
    onSaveSettings = { viewModel.saveSettings(actor, it) },
    onExport = { fmt -> viewModel.exportDashboard(actor, fmt, exportDir) },
    onBack = onBack,
  )
}

@Composable
fun IntelligenceHubScreen(
  actor: AttendanceActorContext,
  initialTab: IntelligenceTab = IntelligenceTab.RINGKASAN,
  snapshot: IntelligenceDashboardSnapshot,
  syncState: IntelligenceSyncState,
  realtimeState: RealtimeConnectionState,
  isStale: Boolean,
  activeFilter: IntelligenceFilter = IntelligenceFilter(),
  transientFeedback: String? = null,
  isErrorFeedback: Boolean = false,
  exportBanner: IntelligenceExportArtifact? = null,
  onDismissFeedback: () -> Unit = {},
  onDismissExportBanner: () -> Unit = {},
  onRefresh: () -> Unit = {},
  onApplyFilter: (IntelligenceFilter) -> Unit = {},
  onRefreshSnapshots: () -> Unit = {},
  onRunForecast: (ForecastMetricCode, Int, ForecastMethod, String?, String) -> Unit = { _, _, _, _, _ -> },
  onCreateScenario: (String, String, Int, Double, Double, Double, String) -> Unit = { _, _, _, _, _, _, _ -> },
  onEvaluateRisks: () -> Unit = {},
  onUpdateInsightAction: (String, InsightActionStatus, String?, String, String?, String, String) -> Unit = { _, _, _, _, _, _, _ -> },
  onSaveSettings: (IntelligenceSettings) -> Unit = {},
  onExport: (IntelligenceExportFormat) -> Unit = {},
  onBack: () -> Unit,
) {
  BackHandler { onBack() }

  if (!IntelligenceRoleGuard.canAccessHub(actor.role)) {
    Surface(
      modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
      color = MaterialTheme.colorScheme.background,
    ) {
      NexEmptyState(
        title = "Akses Dibatasi",
        message = "Intelijen Tenaga Kerja hanya dapat diakses oleh pimpinan, manajer, HR, Finance, dan Payroll.",
        actionText = "Kembali",
        onAction = onBack,
      )
    }
    return
  }

  val safe = remember(actor.role, snapshot) {
    IntelligenceRoleGuard.redactSnapshotForRole(actor.role, snapshot)
  }
  val perms = safe.permissions
  val canViewCost = IntelligenceRoleGuard.canViewCostAggregate(actor.role)
  val visibleTabs = remember(actor.role) { IntelligenceRoleGuard.visibleTabsForRole(actor.role) }
  var selectedTab by remember(initialTab, visibleTabs) {
    mutableStateOf(if (initialTab in visibleTabs) initialTab else IntelligenceTab.RINGKASAN)
  }
  if (selectedTab !in visibleTabs) selectedTab = visibleTabs.first()

  var showFilterDialog by remember { mutableStateOf(false) }
  var showForecastDialog by remember { mutableStateOf(false) }
  var showScenarioDialog by remember { mutableStateOf(false) }
  var showSettingsDialog by remember { mutableStateOf(false) }
  var insightActionTarget by remember { mutableStateOf<RiskInsightItem?>(null) }

  LaunchedEffect(actor.tenantId) {
    showFilterDialog = false
    showForecastDialog = false
    showScenarioDialog = false
    showSettingsDialog = false
    insightActionTarget = null
  }

  val openRiskCount = remember(safe.insights) {
    safe.insights.count { it.actionStatus !in setOf(InsightActionStatus.RESOLVED, InsightActionStatus.DISMISSED) }
  }

  Surface(
    modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).testTag("intelligence_hub_root"),
    color = MaterialTheme.colorScheme.background,
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      NexTopBar(title = "Intelijen Tenaga Kerja", onRefreshClick = onRefresh)

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(
          onClick = onBack,
          modifier = Modifier.heightIn(min = 48.dp).testTag("intelligence_back_btn"),
        ) {
          Text("← Kembali")
        }
        Text(
          actor.companyName,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        TextButton(
          onClick = { showFilterDialog = true },
          modifier = Modifier.heightIn(min = 48.dp).testTag("intelligence_filter_btn"),
        ) {
          Text("Filter")
        }
        if (perms.canManageSettings) {
          TextButton(
            onClick = { showSettingsDialog = true },
            modifier = Modifier.heightIn(min = 48.dp).testTag("intelligence_settings_btn"),
          ) {
            Text("Ambang")
          }
        }
      }

      if (syncState is IntelligenceSyncState.Loading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = NexSpacing.Large, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        NexStatusBadge(
          text = "Realtime: ${realtimeState.label}",
          style = if (realtimeState == RealtimeConnectionState.CONNECTED) NexBadgeStyle.Success else NexBadgeStyle.Neutral,
        )
        NexStatusBadge(
          text = if (safe.scopeLevel == "COMPANY") "Cakupan Perusahaan" else "Cakupan Tim/Dept",
          style = NexBadgeStyle.Info,
        )
        NexStatusBadge(text = "K-Anonymity >=${safe.smallGroupMinSize}", style = NexBadgeStyle.Neutral)
        if (isStale) {
          NexStatusBadge(text = "Data perlu disegarkan", style = NexBadgeStyle.Warning)
        }
      }

      if (perms.canExport || IntelligenceRoleGuard.canAccessHub(actor.role)) {
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = NexSpacing.Large, vertical = 2.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Ekspor:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          IntelligenceExportFormat.entries.forEach { fmt ->
            OutlinedButton(
              onClick = { onExport(fmt) },
              enabled = perms.canExport,
              modifier = Modifier.heightIn(min = 48.dp).testTag("intelligence_export_${fmt.extension}_btn"),
            ) {
              Text(fmt.label)
            }
          }
        }
      }

      if (syncState is IntelligenceSyncState.Error) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
          OutlinedButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp)) { Text("Coba Lagi") }
        }
      }

      if (!transientFeedback.isNullOrBlank()) {
        NexCard(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp)) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
              transientFeedback,
              style = MaterialTheme.typography.bodySmall,
              color = if (isErrorFeedback) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismissFeedback, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") }
          }
        }
      }

      if (exportBanner != null) {
        NexCard(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp).testTag("intelligence_export_banner")) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Ekspor ${exportBanner.format.name} Siap: ${exportBanner.fileName}", style = MaterialTheme.typography.labelMedium)
              Text("${exportBanner.rowCount} metrik • ${exportBanner.fileSizeBytes} bytes • SHA256: ${exportBanner.sha256Hex.take(12)}...", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onDismissExportBanner, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") }
          }
        }
      }

      NexTabRow(
        tabs = visibleTabs.map { t ->
          NexTabItem(
            id = t.id,
            label = t.label,
            badgeCount = if (t == IntelligenceTab.RISIKO) openRiskCount else 0,
          )
        },
        selectedTabId = selectedTab.id,
        onSelectTab = { id -> selectedTab = visibleTabs.firstOrNull { it.id == id } ?: visibleTabs.first() },
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp),
      )

      when (selectedTab) {
        IntelligenceTab.RINGKASAN -> IntelligenceOverviewTab(snapshot = safe)
        IntelligenceTab.TALENTA -> IntelligenceTalentTab(snapshot = safe)
        IntelligenceTab.BIAYA -> IntelligenceCostTab(snapshot = safe, canViewCost = canViewCost)
        IntelligenceTab.PROYEKSI -> IntelligenceForecastTab(
          snapshot = safe,
          canRunForecast = perms.canRunForecast,
          onRefreshSnapshots = onRefreshSnapshots,
          onOpenRunForecast = { showForecastDialog = true },
        )
        IntelligenceTab.SKENARIO -> IntelligenceScenarioTab(
          snapshot = safe,
          canManageScenario = perms.canManageScenario,
          canViewCost = canViewCost && safe.cost.costAccessGranted,
          onOpenCreateScenario = { showScenarioDialog = true },
        )
        IntelligenceTab.RISIKO -> IntelligenceRiskTab(
          snapshot = safe,
          canManageDecision = perms.canManageDecision,
          onEvaluateRisks = onEvaluateRisks,
          onSelectInsightAction = { insightActionTarget = it },
        )
      }
    }
  }

  if (showFilterDialog) {
    IntelligenceFilterDialog(
      currentFilter = activeFilter,
      filtersMeta = safe.filtersMeta,
      onDismiss = { showFilterDialog = false },
      onApply = { next ->
        showFilterDialog = false
        onApplyFilter(next)
      },
    )
  }

  if (showForecastDialog) {
    IntelligenceRunForecastDialog(
      departments = safe.filtersMeta.departments,
      onDismiss = { showForecastDialog = false },
      onSubmit = { m, h, meth, dept, note ->
        showForecastDialog = false
        onRunForecast(m, h, meth, dept, note)
      },
    )
  }

  if (showScenarioDialog) {
    IntelligenceCreateScenarioDialog(
      canViewCost = canViewCost && safe.cost.costAccessGranted,
      onDismiss = { showScenarioDialog = false },
      onSubmit = { n, p, h, a, o, s, note ->
        showScenarioDialog = false
        onCreateScenario(n, p, h, a, o, s, note)
      },
    )
  }

  if (showSettingsDialog) {
    IntelligenceSettingsDialog(
      current = safe.settings,
      onDismiss = { showSettingsDialog = false },
      onSubmit = { next ->
        showSettingsDialog = false
        onSaveSettings(next)
      },
    )
  }

  insightActionTarget?.let { target ->
    IntelligenceDecisionActionDialog(
      insight = target,
      assignees = safe.assigneeOptions,
      onDismiss = { insightActionTarget = null },
      onSubmit = { st, empId, plan, due, follow, res ->
        insightActionTarget = null
        onUpdateInsightAction(target.id, st, empId, plan, due, follow, res)
      },
    )
  }
}
