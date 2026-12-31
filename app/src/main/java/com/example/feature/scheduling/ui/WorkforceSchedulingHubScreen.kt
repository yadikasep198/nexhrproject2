package com.example.feature.scheduling.ui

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
import com.example.feature.scheduling.ConflictSeverity
import com.example.feature.scheduling.ExchangeStatus
import com.example.feature.scheduling.NexSchedulingRepository
import com.example.feature.scheduling.NexSharedSchedulingRepositoryRegistry
import com.example.feature.scheduling.PublishedScheduleDay
import com.example.feature.scheduling.RotationRunStatus
import com.example.feature.scheduling.SchedulingBootstrapSnapshot
import com.example.feature.scheduling.SchedulingRoleGuard
import com.example.feature.scheduling.SchedulingSyncState
import com.example.feature.scheduling.WorkScheduleStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun WorkforceSchedulingHubHost(
  actor: AttendanceActorContext,
  today: AttendanceDate = AttendanceDate(2026, 12, 31),
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexSchedulingRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedSchedulingRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val snapshot by repository.snapshot.collectAsStateWithLifecycle()
  val publishedDays by repository.publishedDays.collectAsStateWithLifecycle()
  val syncState by repository.syncState.collectAsStateWithLifecycle()
  val realtimeState by repository.realtimeState.collectAsStateWithLifecycle()
  val lastSyncedAt by repository.lastSyncedAtEpochMs.collectAsStateWithLifecycle()
  val isStale by repository.isStale.collectAsStateWithLifecycle()
  val scope = rememberCoroutineScope()

  val startIso = remember(today) { today.toIsoString() }
  val endIso = remember(today) { AttendanceTimeCalculator.addDays(today, 30).toIsoString() }

  LaunchedEffect(actor.tenantId, accessTokenProvider, startIso, endIso) {
    repository.attachSuspendTokenProvider(accessTokenProvider)
    repository.loadBootstrap(actor, startIso, endIso)
  }

  WorkforceSchedulingHubScreen(
    actor = actor,
    todayIso = startIso,
    endIso = endIso,
    snapshot = snapshot,
    publishedDays = publishedDays,
    syncState = syncState,
    realtimeState = realtimeState,
    lastSyncedAtEpochMs = lastSyncedAt,
    isStale = isStale,
    onRefresh = { scope.launch { repository.loadBootstrap(actor, startIso, endIso) } },
    onBack = onBack,
    onUpsertShift = { code, name, pat, start, end, brk, paid, eff ->
      scope.launch {
        repository.upsertShift(actor, null, code, name, pat, start, end, brk, paid, effectiveDate = eff)
          .onSuccess { repository.loadBootstrap(actor, startIso, endIso) }
      }
    },
    onArchiveShift = { shiftId ->
      scope.launch {
        val target = snapshot.shifts.firstOrNull { it.id == shiftId } ?: return@launch
        repository.upsertShift(
          actor, shiftId, target.code, target.name, target.shiftPattern,
          target.startTime, target.endTime, target.breakMinutes, target.paidBreak,
          effectiveDate = target.effectiveDate.ifBlank { startIso }, archive = true,
        ).onSuccess { repository.loadBootstrap(actor, startIso, endIso) }
      }
    },
    onManageSchedule = { action, id, code, name, defShift, period, effFrom, effTo ->
      scope.launch {
        repository.manageSchedule(actor, action, id, code, name, defShift, period, effectiveFrom = effFrom, effectiveTo = effTo)
          .onSuccess { repository.loadBootstrap(actor, startIso, endIso) }
      }
    },
    onAssignShift = { empIds, shiftId, effFrom, effTo, reason ->
      scope.launch {
        repository.assignShift(actor, "EMPLOYEE", empIds, shiftId, effectiveFrom = effFrom, effectiveTo = effTo, reason = reason)
          .onSuccess { repository.loadBootstrap(actor, startIso, endIso) }
      }
    },
    onDetectConflicts = {
      scope.launch {
        repository.detectConflicts(actor, startIso, endIso)
          .onSuccess { repository.loadBootstrap(actor, startIso, endIso) }
      }
    },
    onUpsertRotationRule = { code, name, type, shiftIds, effFrom ->
      scope.launch {
        repository.upsertRotationRule(actor, code, name, type, shiftIds, effFrom)
          .onSuccess { repository.loadBootstrap(actor, startIso, endIso) }
      }
    },
    onPreviewRotation = { ruleId ->
      scope.launch {
        val empIds = snapshot.employees.filter { it.isActive }.take(10).map { it.id }
        if (empIds.isNotEmpty()) {
          repository.previewRotation(actor, ruleId, empIds, startIso, AttendanceTimeCalculator.addDays(today, 13).toIsoString())
            .onSuccess { repository.loadBootstrap(actor, startIso, endIso) }
        }
      }
    },
    onDecideRotation = { runId, action ->
      scope.launch {
        repository.decideRotation(actor, runId, action)
          .onSuccess { repository.loadBootstrap(actor, startIso, endIso) }
      }
    },
    onSubmitExchange = { tgtEmp, reqDate, tgtDate, reqShift, tgtShift, reason ->
      scope.launch {
        repository.submitExchange(actor, tgtEmp, reqDate, tgtDate, reqShift, tgtShift, reason)
          .onSuccess { repository.loadBootstrap(actor, startIso, endIso) }
      }
    },
    onDecideExchange = { exId, action ->
      scope.launch {
        repository.decideExchange(actor, exId, action)
          .onSuccess { repository.loadBootstrap(actor, startIso, endIso) }
      }
    },
  )
}

@Composable
fun WorkforceSchedulingHubScreen(
  actor: AttendanceActorContext,
  todayIso: String,
  endIso: String,
  snapshot: SchedulingBootstrapSnapshot,
  publishedDays: List<PublishedScheduleDay>,
  syncState: SchedulingSyncState,
  realtimeState: RealtimeConnectionState,
  lastSyncedAtEpochMs: Long?,
  isStale: Boolean,
  onRefresh: () -> Unit,
  onBack: () -> Unit,
  onUpsertShift: (String, String, com.example.feature.scheduling.SchedulingShiftPattern, String, String, Int, Boolean, String) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onArchiveShift: (String) -> Unit = {},
  onManageSchedule: (String, String?, String?, String?, String?, com.example.feature.scheduling.WorkSchedulePeriod, String?, String?) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onAssignShift: (List<String>, String, String, String?, String) -> Unit = { _, _, _, _, _ -> },
  onDetectConflicts: () -> Unit = {},
  onUpsertRotationRule: (String, String, com.example.feature.scheduling.RotationType, List<String>, String) -> Unit = { _, _, _, _, _ -> },
  onPreviewRotation: (String) -> Unit = {},
  onDecideRotation: (String, String) -> Unit = { _, _ -> },
  onSubmitExchange: (String, String, String, String, String, String) -> Unit = { _, _, _, _, _, _ -> },
  onDecideExchange: (String, String) -> Unit = { _, _ -> },
) {
  BackHandler(onBack = onBack)

  val canTeam = snapshot.canTeam || SchedulingRoleGuard.canViewTeam(actor)
  val canManage = snapshot.canManage || SchedulingRoleGuard.canManageScheduling(actor)
  val canApproveEx = snapshot.canTeam || SchedulingRoleGuard.canApproveExchange(actor)

  val tabs = remember(canTeam) {
    buildList {
      add(NexTabItem("mine", "Jadwal Saya"))
      add(NexTabItem("shifts", "Shift"))
      if (canTeam) {
        add(NexTabItem("schedules", "Jadwal"))
        add(NexTabItem("rotation", "Rotasi & Konflik"))
      }
      add(NexTabItem("exchange", "Tukar Shift"))
      add(NexTabItem("overtime", "Lembur & Log"))
    }
  }
  var selectedTab by remember { mutableStateOf("mine") }
  var showShiftDialog by remember { mutableStateOf(false) }
  var showScheduleDialog by remember { mutableStateOf(false) }
  var showAssignDialog by remember { mutableStateOf(false) }
  var showRotationDialog by remember { mutableStateOf(false) }
  var showExchangeDialog by remember { mutableStateOf(false) }

  Column(modifier = Modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("scheduling_back_btn")) {
        Text("Kembali")
      }
      NexTopBar(title = "Penjadwalan Kerja", onRefreshClick = onRefresh, modifier = Modifier.weight(1f))
    }

    // Realtime & sync header card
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
            modifier = Modifier.testTag("scheduling_realtime_badge"),
          )
          lastSyncedAtEpochMs?.let { ts ->
            val fmt = remember(ts) { SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).format(Date(ts)) }
            Text("Sinkron: $fmt", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
        TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("scheduling_refresh_btn")) {
          Text("Segarkan")
        }
      }
      if (isStale) {
        Spacer(Modifier.height(6.dp))
        Surface(
          color = NexColors.WarningContainer,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth().testTag("scheduling_stale_banner"),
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
            TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("scheduling_retry_btn")) {
              Text("Coba Lagi")
            }
          }
        }
      }
      if (syncState is SchedulingSyncState.Loading) {
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().testTag("scheduling_loading"))
      }
      if (syncState is SchedulingSyncState.Error) {
        Spacer(Modifier.height(6.dp))
        Surface(
          color = NexColors.ErrorContainer,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth().testTag("scheduling_error_banner"),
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
    }

    NexTabRow(
      tabs = tabs,
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding).testTag("scheduling_tabs"),
    )

    Spacer(Modifier.height(6.dp))

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      when (selectedTab) {
        "mine" -> {
          if (publishedDays.isEmpty()) {
            item {
              NexEmptyState(
                title = "Belum Ada Jadwal Resmi",
                message = "Hanya jadwal berstatus Dipublikasikan dari Supabase yang tampil di sini ($todayIso s.d. $endIso).",
              )
            }
          } else {
            items(publishedDays, key = { it.workDate }) { day ->
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(day.workDate, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                    Text(
                      if (day.shiftCode != null) "${day.shiftCode} · ${day.shiftName.orEmpty()} (${day.startTime?.take(5).orEmpty()}–${day.endTime?.take(5).orEmpty()}${if (day.isOvernight) " +1" else ""})"
                      else "Tidak ada shift terjadwal",
                      style = MaterialTheme.typography.bodySmall,
                      color = NexColors.TextMuted,
                    )
                  }
                  if (day.hasApprovedLeave) {
                    NexStatusBadge(text = "Cuti Disetujui", style = NexBadgeStyle.Warning)
                  } else if (day.plannedOvertimeMinutes > 0) {
                    NexStatusBadge(text = "OT ${day.plannedOvertimeMinutes}m", style = NexBadgeStyle.Info)
                  } else if (day.sourceType == "EXCHANGE") {
                    NexStatusBadge(text = "Tukar", style = NexBadgeStyle.Success)
                  }
                }
              }
            }
          }
        }

        "shifts" -> {
          if (canManage) {
            item {
              Button(
                onClick = { showShiftDialog = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sched_add_shift_btn"),
              ) { Text("Tambah / Perbarui Shift") }
            }
          }
          if (snapshot.shifts.isEmpty()) {
            item { NexEmptyState(title = "Belum Ada Shift", message = "Konfigurasi shift diambil langsung dari Supabase.") }
          } else {
            items(snapshot.shifts, key = { it.id }) { s ->
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text("${s.code} · ${s.name}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text("${s.shiftPattern.label} · ${s.displayRange} · Istirahat ${s.breakMinutes}m${if (s.paidBreak) " (dibayar)" else ""}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                  }
                  NexStatusBadge(
                    text = if (s.isArchived) "Arsip" else if (s.isActive) "Aktif" else "Nonaktif",
                    style = if (s.isArchived) NexBadgeStyle.Neutral else if (s.isActive) NexBadgeStyle.Success else NexBadgeStyle.Warning,
                  )
                }
                if (canManage && !s.isArchived) {
                  Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { onArchiveShift(s.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Arsipkan") }
                  }
                }
              }
            }
          }
        }

        "schedules" -> {
          if (canManage) {
            item {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { showScheduleDialog = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sched_add_schedule_btn")) {
                  Text("Buat Jadwal")
                }
                OutlinedButton(onClick = { showAssignDialog = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sched_assign_btn")) {
                  Text("Tetapkan Shift")
                }
              }
            }
          }
          if (snapshot.schedules.isEmpty()) {
            item { NexEmptyState(title = "Belum Ada Jadwal Kerja", message = "Jadwal kerja tenant akan tampil setelah dibuat di Supabase.") }
          } else {
            items(snapshot.schedules, key = { it.id }) { ws ->
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text("${ws.code} · ${ws.name} (v${ws.revisionNumber})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text("${ws.schedulePeriod.label} · ${ws.effectiveFrom}${ws.effectiveTo?.let { " s.d. $it" } ?: ""}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                  }
                  NexStatusBadge(
                    text = ws.status.label,
                    style = when (ws.status) {
                      WorkScheduleStatus.PUBLISHED -> NexBadgeStyle.Success
                      WorkScheduleStatus.PENDING_APPROVAL -> NexBadgeStyle.Warning
                      WorkScheduleStatus.CANCELLED -> NexBadgeStyle.Error
                      else -> NexBadgeStyle.Neutral
                    },
                  )
                }
                if (canManage) {
                  Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ws.status == WorkScheduleStatus.DRAFT) {
                      TextButton(onClick = { onManageSchedule("SUBMIT", ws.id, null, null, null, ws.schedulePeriod, null, null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ajukan") }
                      TextButton(onClick = { onManageSchedule("PUBLISH", ws.id, null, null, null, ws.schedulePeriod, null, null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Publikasikan") }
                    }
                    if (ws.status == WorkScheduleStatus.PENDING_APPROVAL) {
                      TextButton(onClick = { onManageSchedule("APPROVE", ws.id, null, null, null, ws.schedulePeriod, null, null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Setujui") }
                    }
                    if (ws.status == WorkScheduleStatus.APPROVED) {
                      TextButton(onClick = { onManageSchedule("PUBLISH", ws.id, null, null, null, ws.schedulePeriod, null, null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Publikasikan") }
                    }
                    if (ws.status == WorkScheduleStatus.PUBLISHED) {
                      TextButton(onClick = { onManageSchedule("UNPUBLISH", ws.id, null, null, null, ws.schedulePeriod, null, null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tarik Draf") }
                    }
                  }
                }
              }
            }
          }
        }

        "rotation" -> {
          item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              if (canManage) {
                Button(onClick = { showRotationDialog = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sched_add_rotation_btn")) {
                  Text("Aturan Rotasi")
                }
              }
              OutlinedButton(onClick = onDetectConflicts, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sched_scan_conflicts_btn")) {
                Text("Pindai Konflik")
              }
            }
          }
          if (snapshot.rotationRules.isNotEmpty()) {
            items(snapshot.rotationRules, key = { "rule-${it.id}" }) { r ->
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text("${r.code} · ${r.name}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text("${r.rotationType.label} · ${r.patternStepCount} langkah · Istirahat ≥${r.minRestHours}j · Maks ${r.maxWeeklyHours}j/mgg", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                  }
                  if (canManage) {
                    TextButton(onClick = { onPreviewRotation(r.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Pratinjau") }
                  }
                }
              }
            }
          }
          if (snapshot.rotationRuns.isNotEmpty()) {
            items(snapshot.rotationRuns, key = { "run-${it.id}" }) { run ->
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text("Run ${run.periodStart} s.d. ${run.periodEnd}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text("${run.candidateCount} kandidat · ${run.conflictCount} konflik", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                  }
                  NexStatusBadge(
                    text = run.status.label,
                    style = when (run.status) {
                      RotationRunStatus.APPLIED -> NexBadgeStyle.Success
                      RotationRunStatus.PENDING_APPROVAL -> NexBadgeStyle.Warning
                      RotationRunStatus.REJECTED -> NexBadgeStyle.Error
                      else -> NexBadgeStyle.Neutral
                    },
                  )
                }
                if (canManage && run.status in setOf(RotationRunStatus.PREVIEW, RotationRunStatus.PENDING_APPROVAL)) {
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (run.status == RotationRunStatus.PREVIEW) {
                      TextButton(onClick = { onDecideRotation(run.id, "SUBMIT") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ajukan") }
                    }
                    TextButton(onClick = { onDecideRotation(run.id, "APPROVE_AND_APPLY") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Setujui & Terapkan") }
                    TextButton(onClick = { onDecideRotation(run.id, "REJECT") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tolak") }
                  }
                }
              }
            }
          }
          if (snapshot.conflicts.isEmpty()) {
            item { NexEmptyState(title = "Tidak Ada Konflik Terbuka", message = "Tekan Pindai Konflik untuk memvalidasi jadwal terhadap cuti, lembur, dan overlap di Supabase.") }
          } else {
            items(snapshot.conflicts, key = { "conf-${it.id}" }) { c ->
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text(c.conflictType, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
                  NexStatusBadge(
                    text = c.severity.label,
                    style = when (c.severity) {
                      ConflictSeverity.BLOCKING, ConflictSeverity.ERROR -> NexBadgeStyle.Error
                      ConflictSeverity.WARNING -> NexBadgeStyle.Warning
                      ConflictSeverity.INFO -> NexBadgeStyle.Info
                    },
                  )
                }
                Text("${c.conflictDate} · ${c.description}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
                if (c.resolutionSuggestion.isNotBlank()) {
                  Text("Saran: ${c.resolutionSuggestion}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                }
              }
            }
          }
        }

        "exchange" -> {
          item {
            Button(
              onClick = { showExchangeDialog = true },
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sched_new_exchange_btn"),
            ) { Text("Ajukan Tukar Shift") }
          }
          if (snapshot.exchangeRequests.isEmpty()) {
            item { NexEmptyState(title = "Belum Ada Tukar Shift", message = "Pengajuan tukar shift dieksekusi secara atomik untuk kedua karyawan.") }
          } else {
            items(snapshot.exchangeRequests, key = { it.id }) { ex ->
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text("${ex.requesterDate} ↔ ${ex.targetDate}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text(ex.reason.ifBlank { "Tanpa catatan" }, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                  }
                  NexStatusBadge(
                    text = ex.status.label,
                    style = when (ex.status) {
                      ExchangeStatus.APPROVED -> NexBadgeStyle.Success
                      ExchangeStatus.PENDING -> NexBadgeStyle.Warning
                      ExchangeStatus.REJECTED -> NexBadgeStyle.Error
                      ExchangeStatus.CANCELLED -> NexBadgeStyle.Neutral
                    },
                  )
                }
                if (ex.status == ExchangeStatus.PENDING) {
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canApproveEx) {
                      TextButton(onClick = { onDecideExchange(ex.id, "APPROVE") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Setujui (Atomik)") }
                      TextButton(onClick = { onDecideExchange(ex.id, "REJECT") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tolak") }
                    }
                    if (ex.requesterEmployeeId == actor.employeeId) {
                      TextButton(onClick = { onDecideExchange(ex.id, "CANCEL") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batalkan") }
                    }
                  }
                }
              }
            }
          }
        }

        "overtime" -> {
          item {
            Text(
              "Lembur Terjadwal (terpisah dari lembur aktual absensi)",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
          }
          if (snapshot.plannedOvertime.isEmpty()) {
            item { NexEmptyState(title = "Tidak Ada Lembur Terjadwal", message = "Data lembur terhubung ke tabel overtime_requests Phase 02F.") }
          } else {
            items(snapshot.plannedOvertime, key = { "ot-${it.id}" }) { ot ->
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text("${ot.workDate} · Rencana ${ot.estimatedMinutes}m", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                  NexStatusBadge(text = ot.status, style = NexBadgeStyle.Info)
                }
              }
            }
          }
          item {
            Spacer(Modifier.height(6.dp))
            Text(
              "Riwayat Event Jadwal (Immutable)",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
          }
          items(snapshot.events, key = { "ev-${it.id}" }) { ev ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
              Text("${ev.eventType} · ${ev.entityType}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
              Text(ev.recordedAt, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            }
          }
        }
      }
    }
  }

  if (showShiftDialog) {
    ShiftEditorDialog(
      initialDate = todayIso,
      onDismiss = { showShiftDialog = false },
      onSubmit = { code, name, pat, start, end, brk, paid, eff ->
        showShiftDialog = false
        onUpsertShift(code, name, pat, start, end, brk, paid, eff)
      },
    )
  }
  if (showScheduleDialog) {
    WorkScheduleEditorDialog(
      shifts = snapshot.shifts,
      initialDate = todayIso,
      onDismiss = { showScheduleDialog = false },
      onSubmit = { code, name, defShift, period, effFrom, effTo ->
        showScheduleDialog = false
        onManageSchedule("UPSERT", null, code, name, defShift, period, effFrom, effTo)
      },
    )
  }
  if (showAssignDialog) {
    ShiftAssignmentDialog(
      employees = snapshot.employees,
      shifts = snapshot.shifts,
      initialDate = todayIso,
      onDismiss = { showAssignDialog = false },
      onSubmit = { empIds, shiftId, effFrom, effTo, reason ->
        showAssignDialog = false
        onAssignShift(empIds, shiftId, effFrom, effTo, reason)
      },
    )
  }
  if (showRotationDialog) {
    RotationRuleDialog(
      shifts = snapshot.shifts,
      initialDate = todayIso,
      onDismiss = { showRotationDialog = false },
      onSubmit = { code, name, type, shiftIds, effFrom ->
        showRotationDialog = false
        onUpsertRotationRule(code, name, type, shiftIds, effFrom)
      },
    )
  }
  if (showExchangeDialog) {
    ShiftExchangeDialog(
      selfEmployeeId = actor.employeeId.orEmpty(),
      employees = snapshot.employees,
      shifts = snapshot.shifts,
      initialDate = todayIso,
      onDismiss = { showExchangeDialog = false },
      onSubmit = { tgtEmp, reqDate, tgtDate, reqShift, tgtShift, reason ->
        showExchangeDialog = false
        onSubmitExchange(tgtEmp, reqDate, tgtDate, reqShift, tgtShift, reason)
      },
    )
  }
}
