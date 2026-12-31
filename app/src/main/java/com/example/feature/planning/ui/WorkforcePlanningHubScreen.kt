package com.example.feature.planning.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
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
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.planning.ForecastStatus
import com.example.feature.planning.GapClassification
import com.example.feature.planning.NexSharedWorkforcePlanningRepositoryRegistry
import com.example.feature.planning.NexWorkforcePlanningRepository
import com.example.feature.planning.PlanningSyncState
import com.example.feature.planning.WorkforceDemandPlan
import com.example.feature.planning.WorkforceDemandRequirementInput
import com.example.feature.planning.WorkforcePlanStatus
import com.example.feature.planning.WorkforcePlanningBootstrapSnapshot
import com.example.feature.planning.WorkforcePlanningRoleGuard
import com.example.feature.planning.WorkforceScenarioType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun WorkforcePlanningHubHost(
  actor: AttendanceActorContext,
  today: AttendanceDate = AttendanceDate(2026, 12, 31),
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexWorkforcePlanningRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedWorkforcePlanningRepositoryRegistry.forTenant(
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

  val startIso = remember(today) { today.toIsoString() }
  val endIso = remember(today) { AttendanceTimeCalculator.addDays(today, 30).toIsoString() }

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    repository.attachSuspendTokenProvider(accessTokenProvider)
    repository.loadBootstrap(actor)
  }

  WorkforcePlanningHubScreen(
    actor = actor,
    defaultStartIso = startIso,
    defaultEndIso = endIso,
    snapshot = snapshot,
    syncState = syncState,
    realtimeState = realtimeState,
    lastSyncedAtEpochMs = lastSyncedAt,
    isStale = isStale,
    onRefresh = { scope.launch { repository.loadBootstrap(actor) } },
    onBack = onBack,
    onCreateDemandPlan = { code, title, basis, s, e, reqs ->
      scope.launch {
        repository.upsertDemandPlan(actor, null, code, title, "", basis, s, e, reqs)
          .onSuccess { repository.loadBootstrap(actor) }
      }
    },
    onTransitionPlan = { planId, status, reason ->
      scope.launch {
        repository.transitionPlanStatus(actor, planId, status, reason)
          .onSuccess { repository.loadBootstrap(actor) }
      }
    },
    onComputeCapacityGap = { planId ->
      scope.launch {
        repository.computeCapacityAndGap(actor, startIso, endIso, planId)
          .onSuccess { repository.loadBootstrap(actor) }
      }
    },
    onRunOptimization = { gapId ->
      scope.launch {
        repository.runOptimization(actor, gapId)
          .onSuccess { repository.loadBootstrap(actor) }
      }
    },
    onUpsertScenario = { code, name, type, s, e, delta, mult, notes ->
      scope.launch {
        repository.upsertScenario(actor, code, name, type, s, e, null, delta, mult, notes)
          .onSuccess { repository.loadBootstrap(actor) }
      }
    },
    onComputeForecast = { horizon ->
      scope.launch {
        repository.computeForecast(actor, horizon)
          .onSuccess { repository.loadBootstrap(actor) }
      }
    },
  )
}

@Composable
fun WorkforcePlanningHubScreen(
  actor: AttendanceActorContext,
  defaultStartIso: String,
  defaultEndIso: String,
  snapshot: WorkforcePlanningBootstrapSnapshot,
  syncState: PlanningSyncState,
  realtimeState: RealtimeConnectionState,
  lastSyncedAtEpochMs: Long?,
  isStale: Boolean,
  onRefresh: () -> Unit,
  onBack: () -> Unit,
  onCreateDemandPlan: (String, String, String, String, String, List<WorkforceDemandRequirementInput>) -> Unit = { _, _, _, _, _, _ -> },
  onTransitionPlan: (String, WorkforcePlanStatus, String) -> Unit = { _, _, _ -> },
  onComputeCapacityGap: (String?) -> Unit = {},
  onRunOptimization: (String) -> Unit = {},
  onUpsertScenario: (String, String, WorkforceScenarioType, String, String, Int, Double, String) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onComputeForecast: (Int) -> Unit = {},
) {
  BackHandler(onBack = onBack)

  val canAccess = WorkforcePlanningRoleGuard.canAccessModule(actor)
  val canManage = snapshot.canManage || WorkforcePlanningRoleGuard.canManagePlans(actor)
  val canApprove = snapshot.canApprove || WorkforcePlanningRoleGuard.canApprovePlans(actor)
  val canPublish = snapshot.canPublish || WorkforcePlanningRoleGuard.canPublishPlans(actor)

  val tabs = remember {
    listOf(
      NexTabItem("overview", "Kapasitas & Gap"),
      NexTabItem("demand", "Kebutuhan"),
      NexTabItem("optimize", "Optimalisasi"),
      NexTabItem("scenario", "Skenario"),
      NexTabItem("forecast", "Proyeksi & Log"),
    )
  }
  var selectedTab by remember { mutableStateOf("overview") }
  var showDemandDialog by remember { mutableStateOf(false) }
  var showScenarioDialog by remember { mutableStateOf(false) }
  var rejectTargetPlan by remember { mutableStateOf<WorkforceDemandPlan?>(null) }

  Column(modifier = Modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("planning_back_btn")) {
        Text("Kembali")
      }
      NexTopBar(title = "Perencanaan SDM", onRefreshClick = onRefresh, modifier = Modifier.weight(1f))
    }

    if (!canAccess) {
      NexEmptyState(
        title = "Akses Dibatasi",
        message = "Modul perencanaan tenaga kerja perusahaan hanya dapat diakses oleh Supervisor, Manager, HR, dan Admin Tenant.",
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
            modifier = Modifier.testTag("planning_realtime_badge"),
          )
          lastSyncedAtEpochMs?.let { ts ->
            val fmt = remember(ts) { SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).format(Date(ts)) }
            Text("Sinkron: $fmt", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
        TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("planning_refresh_btn")) {
          Text("Segarkan")
        }
      }
      if (isStale) {
        Spacer(Modifier.height(6.dp))
        Surface(
          color = NexColors.WarningContainer,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth().testTag("planning_stale_banner"),
        ) {
          Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              "Data mungkin usang (offline/reconnect). Tekan Coba Lagi.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.Warning,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("planning_retry_btn")) {
              Text("Coba Lagi")
            }
          }
        }
      }
      if (syncState is PlanningSyncState.Loading) {
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().testTag("planning_loading"))
      }
      if (syncState is PlanningSyncState.Error) {
        Spacer(Modifier.height(6.dp))
        Surface(
          color = NexColors.ErrorContainer,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth().testTag("planning_error_banner"),
        ) {
          Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.Error, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ulangi") }
          }
        }
      }
      if (syncState is PlanningSyncState.Success && !syncState.message.isNullOrBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
      }
    }

    NexTabRow(
      tabs = tabs,
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding).testTag("planning_tabs"),
    )

    when (selectedTab) {
      "overview" -> LazyColumn(
        contentPadding = PaddingValues(NexSpacing.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        item {
          Button(
            onClick = { onComputeCapacityGap(snapshot.demandPlans.firstOrNull()?.id) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wfp_compute_gap_btn"),
          ) { Text("Hitung Ulang Kapasitas & Gap (Supabase)") }
        }
        val latestCap = snapshot.capacitySnapshots.firstOrNull()
        if (latestCap != null) {
          item {
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Kapasitas Aktual (${latestCap.periodStart} s/d ${latestCap.periodEnd})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("Headcount: Total ${latestCap.totalHeadcount} • Tersedia ${latestCap.availableHeadcount} • Terjadwal ${latestCap.assignedHeadcount} • Cuti Disetujui ${latestCap.onApprovedLeaveHeadcount}", style = MaterialTheme.typography.bodySmall)
                Text("Kapasitas Jam / FTE: ${latestCap.availableHours} jam (${latestCap.fteAvailable} FTE) • Hari kerja ${latestCap.workingDaysCount} (Libur ${latestCap.holidayDaysCount})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
              }
            }
          }
        }
        if (snapshot.gapAnalyses.isEmpty()) {
          item {
            NexEmptyState(
              title = "Belum Ada Analisis Gap",
              message = "Tekan Hitung Ulang Kapasitas & Gap untuk menarik data karyawan aktif, cuti disetujui, shift published, dan hari libur dari Supabase.",
            )
          }
        } else {
          items(snapshot.gapAnalyses, key = { it.id }) { g ->
            val style = when (g.classification) {
              GapClassification.CRITICAL_SHORTAGE -> NexBadgeStyle.Error
              GapClassification.WORKFORCE_SHORTAGE -> NexBadgeStyle.Warning
              GapClassification.BALANCED -> NexBadgeStyle.Success
              GapClassification.WORKFORCE_SURPLUS, GapClassification.CRITICAL_SURPLUS -> NexBadgeStyle.Info
            }
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text("Gap: ${g.headcountGap} org (${g.gapPct}%)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                  NexStatusBadge(text = g.classification.label, style = style)
                }
                Text("Kebutuhan ${g.requiredHeadcount} vs Tersedia ${g.availableHeadcount} • Utilisasi ${g.utilizationPct}%", style = MaterialTheme.typography.bodySmall)
                Text("Rekomendasi: ${g.recommendedAction}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                OutlinedButton(
                  onClick = { onRunOptimization(g.id) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Analisis Optimalisasi") }
              }
            }
          }
        }
      }

      "demand" -> LazyColumn(
        contentPadding = PaddingValues(NexSpacing.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        if (canManage) {
          item {
            Button(
              onClick = { showDemandDialog = true },
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wfp_add_plan_btn"),
            ) { Text("Buat Rencana Kebutuhan") }
          }
        }
        if (snapshot.demandPlans.isEmpty()) {
          item {
            NexEmptyState(
              title = "Belum Ada Rencana Kebutuhan",
              message = "Buat rencana kebutuhan tenaga kerja berversi untuk dibandingkan dengan kapasitas aktual Supabase.",
            )
          }
        } else {
          items(snapshot.demandPlans, key = { it.id }) { p ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text("${p.planCode} v${p.version} — ${p.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                  NexStatusBadge(
                    text = p.status.label,
                    style = when (p.status) {
                      WorkforcePlanStatus.PUBLISHED, WorkforcePlanStatus.APPROVED -> NexBadgeStyle.Success
                      WorkforcePlanStatus.SUBMITTED, WorkforcePlanStatus.UNDER_REVIEW -> NexBadgeStyle.Info
                      WorkforcePlanStatus.REJECTED -> NexBadgeStyle.Error
                      else -> NexBadgeStyle.Warning
                    },
                  )
                }
                Text("${p.periodStart} s/d ${p.periodEnd} • Sumber: ${p.sourceBasis}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                if (p.rejectionReason.isNotBlank()) {
                  Text("Alasan ditolak: ${p.rejectionReason}", style = MaterialTheme.typography.labelSmall, color = NexColors.Error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  if (canManage && (p.status == WorkforcePlanStatus.DRAFT || p.status == WorkforcePlanStatus.REJECTED)) {
                    TextButton(onClick = { onTransitionPlan(p.id, WorkforcePlanStatus.SUBMITTED, "") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ajukan") }
                  }
                  if (canApprove && (p.status == WorkforcePlanStatus.SUBMITTED || p.status == WorkforcePlanStatus.UNDER_REVIEW)) {
                    TextButton(onClick = { onTransitionPlan(p.id, WorkforcePlanStatus.APPROVED, "Disetujui") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Setujui") }
                    TextButton(onClick = { rejectTargetPlan = p }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tolak", color = NexColors.Error) }
                  }
                  if (canPublish && p.status == WorkforcePlanStatus.APPROVED) {
                    TextButton(onClick = { onTransitionPlan(p.id, WorkforcePlanStatus.PUBLISHED, "Publikasi resmi") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Publikasikan") }
                  }
                }
              }
            }
          }
        }
      }

      "optimize" -> LazyColumn(
        contentPadding = PaddingValues(NexSpacing.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        if (snapshot.recommendations.isEmpty()) {
          item {
            NexEmptyState(
              title = "Belum Ada Rekomendasi",
              message = "Jalankan Analisis Optimalisasi dari tab Kapasitas & Gap. Rekomendasi bersifat saran dan tidak pernah mengubah penempatan karyawan secara otomatis.",
            )
          }
        } else {
          items(snapshot.recommendations, key = { it.id }) { rec ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text(rec.recommendationType.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                  NexStatusBadge(text = "Skor ${rec.score} • Wajib Approval", style = NexBadgeStyle.Info)
                }
                Text("Dampak estimasi: ${rec.impactHeadcount} orang", style = MaterialTheme.typography.bodySmall)
                Text(rec.rationale, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
              }
            }
          }
        }
      }

      "scenario" -> LazyColumn(
        contentPadding = PaddingValues(NexSpacing.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        if (canManage) {
          item {
            Button(
              onClick = { showScenarioDialog = true },
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wfp_add_scenario_btn"),
            ) { Text("Buat Skenario Simulasi") }
          }
        }
        if (snapshot.scenarios.isEmpty()) {
          item {
            NexEmptyState(
              title = "Belum Ada Skenario",
              message = "Skenario terisolasi dari data karyawan aktual dan digunakan untuk membandingkan dampak ekspansi, beban kerja, atau kekurangan staf.",
            )
          }
        } else {
          items(snapshot.scenarios, key = { it.id }) { sc ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text("${sc.scenarioCode} — ${sc.name}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                  NexStatusBadge(text = "Simulasi • ${sc.scenarioType.label}", style = NexBadgeStyle.Neutral)
                }
                Text("Baseline ${sc.baselineHeadcount} • Proyeksi Butuh ${sc.projectedRequiredHeadcount} • Tersedia ${sc.projectedAvailableHeadcount} • Gap ${sc.projectedGap}", style = MaterialTheme.typography.bodySmall)
                if (sc.additionalHireEstimate > 0) {
                  Text("Estimasi rekrutmen tambahan: ${sc.additionalHireEstimate} orang", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
                }
              }
            }
          }
        }
      }

      "forecast" -> LazyColumn(
        contentPadding = PaddingValues(NexSpacing.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        item {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { onComputeForecast(3) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("wfp_forecast_3m_btn")) { Text("Proyeksi 3 Bln") }
            OutlinedButton(onClick = { onComputeForecast(6) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Proyeksi 6 Bln") }
          }
        }
        items(snapshot.forecasts, key = { it.id }) { fc ->
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Horizon ${fc.horizonMonths} bulan • ${fc.method}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                NexStatusBadge(
                  text = fc.status.label,
                  style = if (fc.status == ForecastStatus.COMPUTED) NexBadgeStyle.Success else NexBadgeStyle.Warning,
                )
              }
              Text("Histori: ${fc.historyPointsCount} titik • Kelengkapan ${fc.dataCompletenessPct}% • Confidence: ${fc.confidenceLevel}", style = MaterialTheme.typography.bodySmall)
              fc.predictedHeadcount?.let { Text("Estimasi headcount: $it orang", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium) }
              Text(fc.missingDataNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            }
          }
        }
        if (snapshot.events.isNotEmpty()) {
          item { Text("Jejak Audit Terbaru", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp)) }
          items(snapshot.events, key = { it.id }) { ev ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
              Text("${ev.eventType} (${ev.entityType})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
              Text(ev.recordedAt, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            }
          }
        }
      }
    }
  }

  if (showDemandDialog) {
    DemandPlanFormDialog(
      defaultStart = defaultStartIso,
      defaultEnd = defaultEndIso,
      onDismiss = { showDemandDialog = false },
      onSubmit = { code, title, basis, s, e, reqs ->
        showDemandDialog = false
        onCreateDemandPlan(code, title, basis, s, e, reqs)
      },
    )
  }
  if (showScenarioDialog) {
    ScenarioFormDialog(
      defaultStart = defaultStartIso,
      defaultEnd = defaultEndIso,
      onDismiss = { showScenarioDialog = false },
      onSubmit = { code, name, type, s, e, delta, mult, notes ->
        showScenarioDialog = false
        onUpsertScenario(code, name, type, s, e, delta, mult, notes)
      },
    )
  }
  rejectTargetPlan?.let { target ->
    PlanningRejectDialog(
      planCode = target.planCode,
      onDismiss = { rejectTargetPlan = null },
      onConfirmReject = { reason ->
        rejectTargetPlan = null
        onTransitionPlan(target.id, WorkforcePlanStatus.REJECTED, reason)
      },
    )
  }
}
