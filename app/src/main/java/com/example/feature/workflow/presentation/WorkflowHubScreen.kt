package com.example.feature.workflow.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexSnackbar
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.workflow.core.domain.*

@Composable
fun WorkflowHubScreen(
  context: WorkflowContext,
  onBack: () -> Unit,
  initialTab: String = "tugas",
  viewModel: WorkflowViewModel = remember { WorkflowViewModel() },
) {
  BackHandler(onBack = onBack)

  LaunchedEffect(context.tenantId, context.actorEmployeeId, context.role) {
    viewModel.load(context)
  }

  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val tabs =
    remember(context.role) {
      buildList {
        add(NexTabItem("tugas", "Tugas & Alur"))
        if (context.canManageDelegation) add(NexTabItem("delegasi", "Delegasi"))
        if (context.canViewTemplates || context.canDesign) add(NexTabItem("desainer", "Desainer"))
        if (context.canMonitor) add(NexTabItem("monitor", "Monitoring"))
      }
    }
  var selectedTab by remember(initialTab, tabs) {
    mutableStateOf(if (tabs.any { it.id == initialTab }) initialTab else tabs.first().id)
  }
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(state.feedbackMessage) {
    state.feedbackMessage?.let {
      snackbarHostState.showSnackbar(it)
      viewModel.clearFeedback()
    }
  }

  Scaffold(
    modifier = Modifier.fillMaxSize().background(NexColors.Surface).statusBarsPadding(),
    containerColor = NexColors.Background,
    snackbarHost = { SnackbarHost(snackbarHostState) { data -> NexSnackbar(data) } },
  ) { innerPadding ->
    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      NexTopBar(title = "Universal Workflow Engine", onRefreshClick = viewModel::refresh)
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(onClick = onBack, modifier = Modifier.testTag("wf_hub_back_btn")) {
          Text("<- Kembali", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
        }
        NexStatusBadge(context.scopeLabel, NexBadgeStyle.Info)
      }

      if (state.accessDeniedMessage != null || !context.canAccessModule) {
        NexCard(
          backgroundColor = NexColors.ErrorContainer,
          borderColor = NexColors.Error,
          modifier = Modifier.fillMaxWidth().padding(NexSpacing.ScreenPadding).testTag("wf_hub_denied_card"),
          contentPadding = PaddingValues(16.dp),
        ) {
          Text("Akses Ditolak", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.Error)
          Text(state.accessDeniedMessage ?: "Peran tidak memiliki izin mengakses Workflow Engine.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        }
        return@Column
      }

      if (!context.isOnline) {
        NexCard(
          backgroundColor = NexColors.WarningContainer,
          borderColor = NexColors.WarningBorder,
          modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding),
          contentPadding = PaddingValues(10.dp),
        ) {
          Text("Mode Offline (Baca-Saja): Keputusan persetujuan dinonaktifkan hingga tersambung ke server.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextPrimary)
        }
        Spacer(Modifier.height(6.dp))
      }

      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
        NexTabRow(tabs = tabs, selectedTabId = selectedTab, onSelectTab = { selectedTab = it }, modifier = Modifier.testTag("wf_hub_tabs"))
      }
      Spacer(Modifier.height(6.dp))

      val bundle = state.bundle
      when (selectedTab) {
        "tugas" -> TasksAndTimelineTab(bundle, context, state, viewModel)
        "delegasi" -> DelegationTab(bundle, context, viewModel)
        "desainer" -> DesignerAndTemplatesTab(bundle, context, viewModel)
        else -> MonitoringTab(bundle, context, viewModel)
      }
    }
  }
}

@Composable
private fun TasksAndTimelineTab(
  bundle: WorkflowHubBundle?,
  context: WorkflowContext,
  state: WorkflowUiState,
  viewModel: WorkflowViewModel,
) {
  var actionNote by remember { mutableStateOf("") }
  val selectedInst = bundle?.instances?.firstOrNull { it.id == state.selectedInstanceId }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("wf_hub_tasks_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        FilterChip(selected = state.statusFilter == null, onClick = { viewModel.setStatusFilter(null) }, label = { Text("Semua") })
        listOf(WorkflowInstanceStatus.PENDING, WorkflowInstanceStatus.REVISION_REQUESTED, WorkflowInstanceStatus.APPROVED, WorkflowInstanceStatus.REJECTED).forEach { st ->
          FilterChip(selected = state.statusFilter == st, onClick = { viewModel.setStatusFilter(st) }, label = { Text(st.label) })
        }
      }
    }

    if (selectedInst != null) {
      item {
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("wf_timeline_card"),
          borderColor = NexColors.Primary,
          contentPadding = PaddingValues(14.dp),
        ) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(selectedInst.businessSummary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
            NexStatusBadge(selectedInst.status.label, statusStyle(selectedInst.status))
          }
          Text("Modul: ${selectedInst.module.label} • Versi Workflow: v${selectedInst.versionNumber} (terkunci)", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          Text("Pengaju: ${selectedInst.requesterName} • ${selectedInst.departmentName} • Rev #${selectedInst.revisionNumber}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          Spacer(Modifier.height(6.dp))
          HorizontalDivider(color = NexColors.Border)
          Spacer(Modifier.height(6.dp))
          Text("Tahapan & Penugasan", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          selectedInst.tasks.forEach { t ->
            Text("• Tahap ${t.stepOrder}: ${t.nodeLabel} (${t.approvalMode.label}) — ${t.status.label}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = if (t.isOverdue) NexColors.Error else NexColors.TextPrimary)
            t.assignments.forEach { a ->
              val delTxt = if (a.delegatedFromId != null) " [delegasi dari ${a.originalApproverName}]" else ""
              Text("   - ${a.effectiveApproverName} (${a.approverRole.displayName})$delTxt: ${a.status.label}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
          }
          Spacer(Modifier.height(6.dp))
          Text("Riwayat Audit Immutabel", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          selectedInst.events.forEach { ev ->
            Text("• ${ev.action} oleh ${ev.actorName}: ${ev.comment ?: "-"}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          Spacer(Modifier.height(8.dp))
          OutlinedTextField(
            value = actionNote,
            onValueChange = { actionNote = it },
            label = { Text("Catatan / Alasan (wajib min 5 karakter untuk Tolak/Revisi)") },
            modifier = Modifier.fillMaxWidth().testTag("wf_action_note_input"),
          )
          Spacer(Modifier.height(8.dp))
          val canActOnTask = context.canApprove && selectedInst.status == WorkflowInstanceStatus.PENDING &&
            selectedInst.tasks.any { t -> (t.status == WorkflowTaskStatus.PENDING || t.status == WorkflowTaskStatus.ESCALATED) && t.assignments.any { it.effectiveApproverId == context.actorEmployeeId && it.status == WorkflowTaskStatus.PENDING } }
          if (canActOnTask) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              NexPrimaryButton("Setujui", { viewModel.performAction(selectedInst, WorkflowActionType.APPROVE, actionNote); actionNote = "" }, Modifier.weight(1f), testTag = "wf_approve_btn")
              NexOutlinedButton("Revisi", { viewModel.performAction(selectedInst, WorkflowActionType.REQUEST_REVISION, actionNote); actionNote = "" }, Modifier.weight(1f).testTag("wf_revise_btn"))
              NexOutlinedButton("Tolak", { viewModel.performAction(selectedInst, WorkflowActionType.REJECT, actionNote); actionNote = "" }, Modifier.weight(1f).testTag("wf_reject_btn"))
            }
          } else if (selectedInst.requesterEmployeeId == context.actorEmployeeId && selectedInst.status == WorkflowInstanceStatus.PENDING) {
            NexOutlinedButton("Tarik Kembali Pengajuan", { viewModel.performAction(selectedInst, WorkflowActionType.WITHDRAW, actionNote.ifBlank { "Ditarik oleh pengaju." }) }, Modifier.fillMaxWidth().testTag("wf_withdraw_btn"))
          } else if (selectedInst.requesterEmployeeId == context.actorEmployeeId && selectedInst.status == WorkflowInstanceStatus.REVISION_REQUESTED) {
            NexPrimaryButton("Ajukan Ulang Revisi", { viewModel.performAction(selectedInst, WorkflowActionType.RESUBMIT, actionNote) }, Modifier.fillMaxWidth(), testTag = "wf_resubmit_btn")
          }
          Spacer(Modifier.height(4.dp))
          NexSecondaryButton("Tutup Detail", { viewModel.selectInstance(null) }, Modifier.fillMaxWidth())
        }
      }
    }

    items(bundle?.instances.orEmpty(), key = { it.id }) { inst ->
      NexCard(
        modifier = Modifier.fillMaxWidth().clickable { viewModel.selectInstance(inst.id) }.testTag("wf_inst_${inst.id}"),
        contentPadding = PaddingValues(14.dp),
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text(inst.businessSummary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge(inst.status.label, statusStyle(inst.status))
        }
        Text("${inst.module.label} • ${inst.requesterName} • v${inst.versionNumber} • ${inst.tasks.size} tahap", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        if (inst.tasks.any { it.isOverdue }) {
          Text("Melewati SLA — dieskalasi (tidak ditolak/disetujui otomatis)", style = MaterialTheme.typography.labelSmall, color = NexColors.Error)
        }
      }
    }
  }
}

@Composable
private fun DelegationTab(bundle: WorkflowHubBundle?, context: WorkflowContext, viewModel: WorkflowViewModel) {
  var reason by remember { mutableStateOf("Cuti sementara") }
  val eligibleDelegates = bundle?.actorDirectory.orEmpty().filter {
    it.employeeId != context.actorEmployeeId && WorkflowPermissions.ACTION_APPROVE in WorkflowPermissions.permissionsForRole(it.role)
  }
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("wf_delegation_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (eligibleDelegates.isNotEmpty()) {
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Buat Delegasi Sementara", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text("Delegasi tidak menambah izin di luar delegator, menolak delegasi diri sendiri, dan memblokir rantai melingkar.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          Spacer(Modifier.height(6.dp))
          OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Alasan Delegasi") }, modifier = Modifier.fillMaxWidth())
          Spacer(Modifier.height(8.dp))
          NexPrimaryButton("Delegasikan ke ${eligibleDelegates.first().name}", { viewModel.createDelegation(eligibleDelegates.first().employeeId, reason) }, Modifier.fillMaxWidth(), testTag = "wf_create_delegation_btn")
        }
      }
    }
    items(bundle?.delegations.orEmpty(), key = { it.id }) { del ->
      NexCard(contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("${del.delegatorName} → ${del.delegateName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          NexStatusBadge(if (del.isActive) "Aktif" else "Dicabut", if (del.isActive) NexBadgeStyle.Success else NexBadgeStyle.Neutral)
        }
        Text("${del.startDateIso} s.d. ${del.endDateIso} • ${del.reason}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Modul: ${del.applicableModules.joinToString { it.label }}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        if (del.isActive) {
          Spacer(Modifier.height(6.dp))
          NexOutlinedButton("Cabut Delegasi", { viewModel.revokeDelegation(del.id) }, Modifier.fillMaxWidth().testTag("wf_revoke_${del.id}"))
        }
      }
    }
  }
}

@Composable
private fun DesignerAndTemplatesTab(bundle: WorkflowHubBundle?, context: WorkflowContext, viewModel: WorkflowViewModel) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("wf_designer_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
        Text("Desainer & Versi Immutabel", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
        Text("Versi yang sudah terbit tidak pernah diubah di tempat. Perubahan membuat draf versi baru dan divalidasi (penyetuju, cabang kondisi, jangkauan, anti-cycle) sebelum diterbitkan.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
    items(bundle?.definitions.orEmpty(), key = { it.id }) { def ->
      NexCard(modifier = Modifier.fillMaxWidth().testTag("wf_def_${def.id}"), contentPadding = PaddingValues(14.dp)) {
        Text(def.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("${def.module.label} • ${def.description}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Spacer(Modifier.height(4.dp))
        def.versions.forEach { v ->
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("v${v.versionNumber} • ${v.status.label} (${v.nodes.size} node)", style = MaterialTheme.typography.labelSmall, color = NexColors.TextPrimary)
            if (v.status == WorkflowVersionStatus.DRAFT && context.canPublish) {
              TextButton(onClick = { viewModel.publishVersion(def.id, v.id) }, modifier = Modifier.testTag("wf_publish_${v.id}")) {
                Text("Terbitkan", color = NexColors.Primary, fontWeight = FontWeight.Bold)
              }
            }
          }
        }
        if (context.canDesign) {
          Spacer(Modifier.height(6.dp))
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexOutlinedButton("Draf Baru", { viewModel.createDraftVersion(def.id, "Pembaruan aturan SLA & rute") }, Modifier.weight(1f).testTag("wf_new_draft_${def.id}"))
            NexOutlinedButton("Uji Invalid", { viewModel.createDraftVersion(def.id, "Uji validasi tanpa penyetuju", removeApproverForTest = true) }, Modifier.weight(1f).testTag("wf_invalid_draft_${def.id}"))
          }
        }
      }
    }
    item {
      Text("Pustaka Template Reusable (${bundle?.templates.orEmpty().size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    }
    items(bundle?.templates.orEmpty(), key = { it.id }) { tpl ->
      NexCard(contentPadding = PaddingValues(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(tpl.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          NexStatusBadge(tpl.recommendedMode.label, NexBadgeStyle.Neutral)
        }
        Text("${tpl.module.label} • ${tpl.defaultStepsSummary} • SLA ${tpl.defaultSlaHours}j", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
      }
    }
  }
}

@Composable
private fun MonitoringTab(bundle: WorkflowHubBundle?, context: WorkflowContext, viewModel: WorkflowViewModel) {
  val m = bundle?.monitoring
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("wf_monitor_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (m != null) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("wf_monitor_summary_card"), contentPadding = PaddingValues(14.dp)) {
          Text("Ringkasan Monitoring Aktual", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text("Total: ${m.totalInstances} • Pending: ${m.pendingCount} • Disetujui: ${m.approvedCount} • Ditolak: ${m.rejectedCount} • Revisi: ${m.revisionCount}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
          Text("Overdue: ${m.overdueTasksCount} • Eskalasi: ${m.escalatedTasksCount} • Pencapaian SLA: ${m.slaAchievementPercent?.let { "${it.toInt()}%" } ?: "-"}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          Text("Volume Modul: ${m.volumeByModule.entries.joinToString { "${it.key.label} (${it.value})" }}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          if (m.bottleneckByNodeLabel.isNotEmpty()) {
            Text("Bottleneck Aktif: ${m.bottleneckByNodeLabel.entries.joinToString { "${it.key} (${it.value})" }}", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
          }
        }
      }
      if (context.hasPermission(WorkflowPermissions.ESCALATION_TRIGGER)) {
        item {
          NexOutlinedButton("Jalankan Cek SLA & Eskalasi (Simulasi 30j)", viewModel::triggerSlaCheck, Modifier.fillMaxWidth().testTag("wf_trigger_sla_btn"))
        }
      }
    }
    items(bundle?.escalations.orEmpty(), key = { it.id }) { esc ->
      NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
        Text("Eskalasi: ${esc.instanceId} → ${esc.escalatedToRole.displayName}", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text(esc.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
  }
}

private fun statusStyle(status: WorkflowInstanceStatus): NexBadgeStyle =
  when (status) {
    WorkflowInstanceStatus.APPROVED -> NexBadgeStyle.Success
    WorkflowInstanceStatus.PENDING -> NexBadgeStyle.Warning
    WorkflowInstanceStatus.REVISION_REQUESTED -> NexBadgeStyle.Info
    WorkflowInstanceStatus.REJECTED -> NexBadgeStyle.Error
    WorkflowInstanceStatus.CANCELLED, WorkflowInstanceStatus.WITHDRAWN -> NexBadgeStyle.Neutral
  }
