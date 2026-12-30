package com.example.feature.experience.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexSnackbar
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.copilot.core.domain.CopilotContext
import com.example.feature.copilot.core.domain.CopilotPageContext
import com.example.feature.copilot.presentation.CopilotHubScreen
import com.example.feature.experience.core.domain.*

@Composable
fun ExperienceHubScreen(
  context: ExperienceContext,
  initialTab: String = "hari_ini",
  onNavigateTarget: (ExperienceRouteTarget) -> Unit = {},
  onBack: () -> Unit,
  viewModel: ExperienceViewModel = viewModel(),
) {
  BackHandler(onBack = onBack)
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  var showCopilotHub by remember { mutableStateOf(false) }

  LaunchedEffect(context.actorEmployeeId, context.role, context.tenantId, initialTab) {
    viewModel.init(context, initialTab)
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
      NexTopBar(title = "Pengalaman & Layanan Mandiri", onRefreshClick = viewModel::refresh)
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize().testTag("exp_back_btn")) {
          Text("<- Kembali", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
        }
        NexStatusBadge(text = "${context.role.displayName} • ${context.branchName}", style = NexBadgeStyle.Info)
      }

      if (state.accessDeniedMessage != null || !context.canAccessExperience) {
        NexCard(
          backgroundColor = NexColors.ErrorContainer,
          borderColor = NexColors.Error,
          modifier = Modifier.fillMaxWidth().padding(NexSpacing.ScreenPadding).testTag("exp_access_denied_card"),
        ) {
          Text("Akses Ditolak", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.Error)
          Text(
            state.accessDeniedMessage ?: "Peran ${context.role.displayName} tidak diizinkan membuka modul ini di Android.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextPrimary,
          )
        }
        return@Column
      }

      val bundle = state.bundle
      if (state.isLoading || bundle == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          CircularProgressIndicator(color = NexColors.Primary)
        }
        return@Column
      }

      // Connectivity & Cache Honesty Banner + Safe Offline Sync Trigger
      NexCard(
        backgroundColor = if (bundle.connectivity.isOnline) NexColors.SurfaceVariant else NexColors.WarningContainer,
        borderColor = if (bundle.connectivity.isOnline) NexColors.Border else NexColors.Warning,
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding).testTag("exp_connectivity_banner"),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              if (bundle.connectivity.isOnline) "Terhubung • ${bundle.connectivity.lastSyncedLabel}" else "Mode Offline (Data Cache)",
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
              color = NexColors.TextPrimary,
            )
            if (bundle.connectivity.queuedActionsCount > 0) {
              Text("${bundle.connectivity.queuedActionsCount} antrean aman menunggu sinkronisasi server.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (bundle.connectivity.isOnline && bundle.connectivity.queuedActionsCount > 0) {
              TextButton(onClick = viewModel::syncQueue, modifier = Modifier.minimumInteractiveComponentSize().testTag("exp_sync_queue_btn")) {
                Text("Sinkronkan", color = NexColors.PrimaryDark)
              }
            }
            TextButton(onClick = viewModel::toggleOfflineSimulation, modifier = Modifier.minimumInteractiveComponentSize().testTag("exp_toggle_offline_btn")) {
              Text(if (state.isOfflineSimulated) "Set Online" else "Simulasi Offline", color = NexColors.Primary)
            }
          }
        }
      }

      Spacer(Modifier.height(6.dp))
      val tabs =
        listOf(
          "hari_ini" to "Hari Ini",
          "layanan" to "Self-Service",
          "cari" to "Cari & SOP",
          "notifikasi" to "Pengingat",
          "dokumen_journey" to "Dokumen & Siklus",
        )
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = NexSpacing.ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        tabs.forEach { (id, label) ->
          FilterChip(
            selected = state.selectedTabId == id,
            onClick = { viewModel.selectTab(id) },
            label = { Text(label) },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("exp_tab_$id"),
          )
        }
      }

      LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = NexSpacing.ScreenPadding).testTag("exp_hub_lazy_list"),
        contentPadding = PaddingValues(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        when (state.selectedTabId) {
          "hari_ini" -> item {
            DailyExperienceTab(
              context = context,
              bundle = bundle,
              onToggleTask = viewModel::toggleTask,
              onOpenRoute = { target ->
                when (target) {
                  ExperienceRouteTarget.SELF_SERVICE_FORM -> viewModel.selectTab("layanan")
                  ExperienceRouteTarget.HELP_CENTER -> viewModel.selectTab("cari")
                  ExperienceRouteTarget.DOCUMENTS, ExperienceRouteTarget.JOURNEY -> viewModel.selectTab("dokumen_journey")
                  else -> onNavigateTarget(target)
                }
              },
              onOpenCopilot = { showCopilotHub = true },
            )
          }
          "layanan" -> item {
            SelfServiceAndFormsTab(
              state = state,
              bundle = bundle,
              onSelectCategory = viewModel::selectFormCategory,
              onUpdateField = viewModel::updateFormField,
              onAttachFile = viewModel::attachFile,
              onSaveDraft = viewModel::saveDraft,
              onSubmitForm = viewModel::submitForm,
              onCancelSubmission = viewModel::cancelSubmission,
              onOpenCopilotDraft = { showCopilotHub = true },
            )
          }
          "cari" -> item {
            SmartSearchTab(
              state = state,
              bundle = bundle,
              onQueryChange = viewModel::updateSearchQuery,
              onSelectCategory = viewModel::selectSearchCategory,
              onNavigateTarget = { target ->
                when (target) {
                  ExperienceRouteTarget.SELF_SERVICE_FORM -> viewModel.selectTab("layanan")
                  ExperienceRouteTarget.DOCUMENTS -> viewModel.selectTab("dokumen_journey")
                  else -> onNavigateTarget(target)
                }
              },
              onAskCopilot = { showCopilotHub = true },
            )
          }
          "notifikasi" -> item {
            ProactiveNotificationsTab(
              bundle = bundle,
              onUpdatePreference = viewModel::updateNotificationPref,
              onMarkRead = viewModel::markReminderRead,
              onNavigateTarget = { target ->
                when (target) {
                  ExperienceRouteTarget.DOCUMENTS -> viewModel.selectTab("dokumen_journey")
                  else -> onNavigateTarget(target)
                }
              },
            )
          }
          "dokumen_journey" -> item {
            DocumentsAndJourneyTab(
              bundle = bundle,
              onRecordDocumentAccess = viewModel::recordDocumentAccess,
              onToggleMilestone = viewModel::toggleJourneyMilestone,
            )
          }
        }
      }
    }
  }

  if (showCopilotHub) {
    CopilotHubScreen(
      context = CopilotContext(
        tenantId = context.tenantId,
        companyName = context.companyName,
        actorEmployeeId = context.actorEmployeeId,
        actorName = context.actorName,
        role = context.role,
        departmentId = context.departmentId,
        branchId = context.branchId,
        pageContext = CopilotPageContext.HR_PROCESS,
        isOnline = !state.isOfflineSimulated,
      ),
      onBack = { showCopilotHub = false },
    )
  }
}

@Composable
private fun DailyExperienceTab(
  context: ExperienceContext,
  bundle: ExperienceHubBundle,
  onToggleTask: (String) -> Unit,
  onOpenRoute: (ExperienceRouteTarget) -> Unit,
  onOpenCopilot: () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    NexCard(backgroundColor = NexColors.PrimaryContainer, borderColor = NexColors.PrimaryBorder, modifier = Modifier.testTag("exp_daily_greeting_card")) {
      Text("Halo, ${context.actorName}", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
      Text("${context.position} • ${context.employmentStatus} • Jadwal: ${context.workScheduleLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
      Spacer(Modifier.height(6.dp))
      NexOutlinedButton(
        text = "Tanya AI Copilot tentang Hari Ini & Tugas",
        onClick = onOpenCopilot,
        modifier = Modifier.fillMaxWidth().testTag("exp_daily_copilot_btn"),
      )
    }

    Text("Fokus Hari Ini (${bundle.focusCards.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    bundle.focusCards.forEach { card ->
      NexCard(backgroundColor = NexColors.Surface, borderColor = NexColors.Border, modifier = Modifier.fillMaxWidth().testTag("exp_focus_${card.id}")) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text(card.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge(card.badgeLabel, if (card.priority == TaskPriority.URGENT) NexBadgeStyle.Warning else NexBadgeStyle.Info)
        }
        Text(card.subtitle, style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        Text(card.detail, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        TextButton(onClick = { onOpenRoute(card.routeTarget) }, modifier = Modifier.minimumInteractiveComponentSize()) {
          Text("${card.actionLabel} ->", color = NexColors.Primary)
        }
      }
    }

    Text("Pusat Tugas Pribadi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    bundle.tasks.forEach { task ->
      NexCard(backgroundColor = NexColors.SurfaceVariant, borderColor = NexColors.Border, modifier = Modifier.fillMaxWidth().testTag("exp_task_${task.id}")) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text(task.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
            Text("${task.dueLabel} • ${task.priority.label}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            Text(task.description, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
          Checkbox(
            checked = task.status == TaskStatus.COMPLETED,
            onCheckedChange = { onToggleTask(task.id) },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("exp_task_check_${task.id}"),
          )
        }
      }
    }
  }
}
