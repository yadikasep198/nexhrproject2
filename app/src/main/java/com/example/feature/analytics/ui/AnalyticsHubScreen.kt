package com.example.feature.analytics.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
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
import com.example.feature.analytics.AnalyticsBootstrapSnapshot
import com.example.feature.analytics.AnalyticsDashboardSnapshot
import com.example.feature.analytics.AnalyticsFilter
import com.example.feature.analytics.AnalyticsPreferences
import com.example.feature.analytics.AnalyticsRoleGuard
import com.example.feature.analytics.AnalyticsSyncState
import com.example.feature.analytics.ExportArtifact
import com.example.feature.analytics.ExportFormat
import com.example.feature.analytics.NexAnalyticsRepository
import com.example.feature.analytics.NexSharedAnalyticsRepositoryRegistry
import com.example.feature.analytics.ReportCategory
import com.example.feature.analytics.ReportExecutionResult
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun AnalyticsHubHost(
  actor: AttendanceActorContext,
  today: AttendanceDate = AttendanceDate(2026, 12, 31),
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexAnalyticsRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedAnalyticsRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val dashboard by repository.dashboard.collectAsStateWithLifecycle()
  val bootstrap by repository.bootstrap.collectAsStateWithLifecycle()
  val reportResult by repository.reportResult.collectAsStateWithLifecycle()
  val syncState by repository.syncState.collectAsStateWithLifecycle()
  val realtimeState by repository.realtimeState.collectAsStateWithLifecycle()
  val lastSyncedAt by repository.lastSyncedAtEpochMs.collectAsStateWithLifecycle()
  val isStale by repository.isStale.collectAsStateWithLifecycle()
  val activeFilter by repository.activeFilter.collectAsStateWithLifecycle()

  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  var lastExport by remember { mutableStateOf<ExportArtifact?>(null) }

  val defaultStartIso = remember(today) { AttendanceTimeCalculator.addDays(today, -30).toIsoString() }
  val defaultEndIso = remember(today) { today.toIsoString() }

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    repository.attachSuspendTokenProvider(accessTokenProvider)
    val initialFilter = activeFilter.copy(
      startDate = activeFilter.startDate ?: defaultStartIso,
      endDate = activeFilter.endDate ?: defaultEndIso,
    )
    repository.loadAll(actor, initialFilter)
  }

  AnalyticsHubScreen(
    actor = actor,
    defaultStartIso = defaultStartIso,
    defaultEndIso = defaultEndIso,
    dashboard = dashboard,
    bootstrap = bootstrap,
    activeFilter = activeFilter,
    reportResult = reportResult,
    lastExport = lastExport,
    syncState = syncState,
    realtimeState = realtimeState,
    lastSyncedAtEpochMs = lastSyncedAt,
    isStale = isStale,
    onRefresh = { scope.launch { repository.loadAll(actor, activeFilter) } },
    onApplyFilter = { nextFilter -> scope.launch { repository.loadAll(actor, nextFilter) } },
    onSavePreferences = { prefs -> scope.launch { repository.upsertPreferences(actor, prefs) } },
    onEvaluateInsights = { scope.launch { repository.evaluateInsights(actor, activeFilter.startDate, activeFilter.endDate) } },
    onRunReport = { cat, fields, defId ->
      scope.launch {
        repository.runCustomReport(
          actor = actor,
          category = cat,
          selectedFields = fields,
          startDate = activeFilter.startDate ?: defaultStartIso,
          endDate = activeFilter.endDate ?: defaultEndIso,
          branchId = activeFilter.branchId,
          departmentId = activeFilter.departmentId,
          reportDefinitionId = defId,
        )
      }
    },
    onSaveDefinition = { code, title, cat, fields, shared ->
      scope.launch {
        repository.saveReportDefinition(
          actor = actor,
          code = code,
          title = title,
          category = cat,
          selectedFields = fields,
          startDate = activeFilter.startDate ?: defaultStartIso,
          endDate = activeFilter.endDate ?: defaultEndIso,
          isShared = shared,
        ).onSuccess { repository.loadAll(actor, activeFilter) }
      }
    },
    onExportReport = { result, format ->
      scope.launch {
        repository.exportCurrentReport(context, actor, result, format)
          .onSuccess { artifact ->
            lastExport = artifact
            repository.loadAll(actor, activeFilter)
          }
      }
    },
    onBack = onBack,
  )
}

@Composable
fun AnalyticsHubScreen(
  actor: AttendanceActorContext,
  defaultStartIso: String,
  defaultEndIso: String,
  dashboard: AnalyticsDashboardSnapshot,
  bootstrap: AnalyticsBootstrapSnapshot,
  activeFilter: AnalyticsFilter,
  reportResult: ReportExecutionResult?,
  lastExport: ExportArtifact?,
  syncState: AnalyticsSyncState,
  realtimeState: RealtimeConnectionState,
  lastSyncedAtEpochMs: Long?,
  isStale: Boolean,
  onRefresh: () -> Unit,
  onApplyFilter: (AnalyticsFilter) -> Unit = {},
  onSavePreferences: (AnalyticsPreferences) -> Unit = {},
  onEvaluateInsights: () -> Unit = {},
  onRunReport: (ReportCategory, List<String>, String?) -> Unit = { _, _, _ -> },
  onSaveDefinition: (String, String, ReportCategory, List<String>, Boolean) -> Unit = { _, _, _, _, _ -> },
  onExportReport: (ReportExecutionResult, ExportFormat) -> Unit = { _, _ -> },
  onBack: () -> Unit,
) {
  BackHandler(onBack = onBack)

  val canAccess = AnalyticsRoleGuard.canOpenHub(actor)
  val canManagePolicy = dashboard.permissions.canManagePolicy || AnalyticsRoleGuard.canManagePolicy(actor)

  val tabs = remember {
    listOf(
      NexTabItem("overview", "Ringkasan"),
      NexTabItem("attendance", "Kehadiran"),
      NexTabItem("leave", "Cuti"),
      NexTabItem("scheduling", "Jadwal"),
      NexTabItem("planning", "Perencanaan"),
      NexTabItem("movements", "Pergerakan"),
      NexTabItem("retention", "Retensi"),
      NexTabItem("builder", "Laporan"),
      NexTabItem("history", "Riwayat & Ekspor"),
      NexTabItem("insights", "Insights"),
    )
  }
  var selectedTab by remember { mutableStateOf("overview") }
  var showFilterDialog by remember { mutableStateOf(false) }
  var showPrefsDialog by remember { mutableStateOf(false) }

  Column(modifier = Modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("wfa_back_btn")) {
        Text("Kembali")
      }
      NexTopBar(title = "Analitik & Laporan", onRefreshClick = onRefresh, modifier = Modifier.weight(1f))
    }

    if (!canAccess) {
      NexEmptyState(
        title = "Akses Dibatasi",
        message = "Pusat analitik workforce hanya dapat diakses oleh Supervisor, Manager, HR, dan Admin Tenant.",
      )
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
            modifier = Modifier.testTag("wfa_realtime_badge"),
          )
          lastSyncedAtEpochMs?.let { ts ->
            val fmt = remember(ts) { SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).format(Date(ts)) }
            Text("Sinkron: $fmt", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
        TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("wfa_refresh_btn")) {
          Text("Segarkan")
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedButton(
          onClick = { showFilterDialog = true },
          modifier = Modifier.heightIn(min = 48.dp).testTag("wfa_open_filter_btn"),
        ) {
          Text("Filter: ${activeFilter.startDate ?: defaultStartIso} s/d ${activeFilter.endDate ?: defaultEndIso} (${activeFilter.timezoneId.substringAfter('/')})")
        }
        if (canManagePolicy) {
          OutlinedButton(
            onClick = { showPrefsDialog = true },
            modifier = Modifier.heightIn(min = 48.dp).testTag("wfa_open_prefs_btn"),
          ) { Text("Threshold & Privasi") }
        }
      }

      if (isStale) {
        Spacer(Modifier.height(6.dp))
        Surface(
          color = NexColors.WarningContainer,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth().testTag("wfa_stale_banner"),
        ) {
          Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
              "Data mungkin usang (offline/reconnect). Tekan Coba Lagi.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.Warning,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("wfa_retry_btn")) {
              Text("Coba Lagi")
            }
          }
        }
      }
      if (syncState is AnalyticsSyncState.Loading) {
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().testTag("wfa_loading"))
      }
      if (syncState is AnalyticsSyncState.Error) {
        Spacer(Modifier.height(6.dp))
        Surface(
          color = NexColors.ErrorContainer,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth().testTag("wfa_error_banner"),
        ) {
          Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.Error, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ulangi") }
          }
        }
      }
      if (syncState is AnalyticsSyncState.Success && !syncState.message.isNullOrBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
      }
    }

    NexTabRow(
      tabs = tabs,
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding).testTag("wfa_tabs"),
    )

    when (selectedTab) {
      "overview" -> OverviewAnalyticsTab(dashboard)
      "attendance" -> AttendanceAnalyticsTab(dashboard)
      "leave" -> LeaveAnalyticsTab(dashboard)
      "scheduling" -> SchedulingAndPlanningTab(dashboard, isPlanning = false)
      "planning" -> SchedulingAndPlanningTab(dashboard, isPlanning = true)
      "movements" -> MovementsAndRetentionTab(dashboard, isRetention = false)
      "retention" -> MovementsAndRetentionTab(dashboard, isRetention = true)
      "builder" -> ReportBuilderTab(
        actor = actor,
        dashboard = dashboard,
        bootstrap = bootstrap,
        reportResult = reportResult,
        lastExport = lastExport,
        onRunReport = onRunReport,
        onSaveDefinition = onSaveDefinition,
        onExportReport = onExportReport,
      )
      "history" -> HistoryAndExportsTab(bootstrap)
      "insights" -> InsightsTab(dashboard, bootstrap, onEvaluateInsights)
    }
  }

  if (showFilterDialog) {
    AnalyticsFilterDialog(
      currentFilter = activeFilter,
      options = dashboard.filtersMeta,
      defaultStart = defaultStartIso,
      defaultEnd = defaultEndIso,
      onDismiss = { showFilterDialog = false },
      onApply = { next ->
        showFilterDialog = false
        onApplyFilter(next)
      },
    )
  }

  if (showPrefsDialog) {
    AnalyticsPreferencesDialog(
      initial = bootstrap.preferences ?: AnalyticsPreferences(),
      onDismiss = { showPrefsDialog = false },
      onSave = { next ->
        showPrefsDialog = false
        onSavePreferences(next)
      },
    )
  }
}
