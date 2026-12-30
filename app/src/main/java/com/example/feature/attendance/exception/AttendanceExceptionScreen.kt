package com.example.feature.attendance.exception

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.auth.AuthBackendMode
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexSearchField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.attendance.core.AttendanceActorContext

/**
 * NEXHR PHASE 02E — ATTENDANCE EXCEPTION, LATE ARRIVAL, EARLY DEPARTURE & ABSENCE HUB
 * Covers all 9 required UI modules across responsive mobile & tablet constraints.
 */
@Composable
fun AttendanceExceptionHubHost(
  actor: AttendanceActorContext,
  bearerJwt: String? = null,
  onBack: () -> Unit,
  viewModel: AttendanceExceptionViewModel = viewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  LaunchedEffect(actor, bearerJwt) {
    viewModel.bindContext(actor, bearerJwt)
  }
  AttendanceExceptionHubScreen(
    actor = actor,
    state = state,
    onSelectTab = viewModel::selectTab,
    onFilterChange = viewModel::updateFilter,
    onPeriodPresetChange = viewModel::applyPeriodPreset,
    onTriggerReconciliation = { viewModel.triggerReconciliation() },
    onOpenDetail = viewModel::openDetail,
    onCloseDetail = viewModel::closeDetail,
    onOpenForm = viewModel::openClarificationForm,
    onCloseForm = viewModel::closeClarificationForm,
    onFormKindChange = viewModel::onFormKindChange,
    onFormAbsenceCategoryChange = viewModel::onFormAbsenceCategoryChange,
    onFormReasonCategoryChange = viewModel::onFormReasonCategoryChange,
    onFormWorkDateChange = viewModel::onFormWorkDateChange,
    onFormEndDateChange = viewModel::onFormEndDateChange,
    onFormReasonDetailChange = viewModel::onFormReasonDetailChange,
    onFormAttachmentSelected = viewModel::onFormAttachmentSelected,
    onSubmitForm = viewModel::submitClarificationForm,
    onDecideException = { id, decision, reason, hrNote ->
      viewModel.decideException(id, decision, reason, hrNote)
    },
    canApprove = viewModel::canApprove,
    canEditHrNote = viewModel::canEditHrNote,
    onLoadMore = viewModel::loadNextPage,
    onRefresh = viewModel::refresh,
    onBack = onBack,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceExceptionHubScreen(
  actor: AttendanceActorContext,
  state: AttendanceExceptionUiState,
  onSelectTab: (ExceptionHubTab) -> Unit,
  onFilterChange: ((ExceptionFilter) -> ExceptionFilter) -> Unit,
  onPeriodPresetChange: (ExceptionPeriodPreset) -> Unit = {},
  onTriggerReconciliation: () -> Unit = {},
  onOpenDetail: (AttendanceExceptionRecord) -> Unit,
  onCloseDetail: () -> Unit,
  onOpenForm: (AttendanceExceptionRecord?, ClarificationKind) -> Unit,
  onCloseForm: () -> Unit,
  onFormKindChange: (ClarificationKind) -> Unit,
  onFormAbsenceCategoryChange: (AbsenceCategory) -> Unit,
  onFormReasonCategoryChange: (String) -> Unit,
  onFormWorkDateChange: (String) -> Unit,
  onFormEndDateChange: (String) -> Unit,
  onFormReasonDetailChange: (String) -> Unit,
  onFormAttachmentSelected: (String, String, Long, String) -> Unit,
  onSubmitForm: () -> Unit,
  onDecideException: (String, ApprovalDecision, String, String?) -> Unit,
  canApprove: (AttendanceExceptionRecord) -> Boolean,
  canEditHrNote: (AttendanceExceptionRecord) -> Boolean,
  onLoadMore: () -> Unit,
  onRefresh: () -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = {
    when {
      state.showClarificationForm -> onCloseForm()
      state.selectedDetail != null -> onCloseDetail()
      else -> onBack()
    }
  })

  Surface(
    modifier = modifier.fillMaxSize().background(NexColors.Background).statusBarsPadding().navigationBarsPadding(),
    color = NexColors.Background,
  ) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      Column(modifier = Modifier.fillMaxSize().widthIn(max = 720.dp)) {
        TopAppBar(
          title = {
            Column {
              Text(
                text = "Keterlambatan, Pulang Awal & Absen",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${actor.companyName} • ${actor.role.displayName}",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextSecondary,
              )
            }
          },
          navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.testTag("exc_back_button")) {
              Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
            }
          },
          actions = {
            IconButton(onClick = onRefresh, modifier = Modifier.testTag("exc_refresh_button")) {
              Icon(Icons.Outlined.Refresh, contentDescription = "Muat ulang")
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(containerColor = NexColors.Surface),
        )

        Box(
          modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
          NexTabRow(
            tabs = ExceptionHubTab.entries.map { NexTabItem(it.id, it.label) },
            selectedTabId = state.selectedTab.id,
            onSelectTab = { id ->
              ExceptionHubTab.entries.firstOrNull { it.id == id }?.let(onSelectTab)
            },
          )
        }

        if (state.backendMode == AuthBackendMode.BLOCKED_NOT_CONFIGURED) {
          Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("exc_backend_status_banner"),
            shape = RoundedCornerShape(12.dp),
            color = NexColors.WarningContainer,
            border = BorderStroke(1.dp, NexColors.WarningBorder),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(10.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = NexColors.Warning)
              Text(
                text = "Supabase live belum terkonfigurasi. Operasi lokal menggunakan engine aturan Phase 02E tanpa menyimulasikan respons server.",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.Warning,
              )
            }
          }
        }

        if (state.feedbackMessage != null) {
          Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("exc_feedback_banner"),
            shape = RoundedCornerShape(10.dp),
            color = NexColors.PrimaryContainer,
            border = BorderStroke(1.dp, NexColors.PrimaryBorder),
          ) {
            Text(
              text = state.feedbackMessage,
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
              color = NexColors.PrimaryDark,
              modifier = Modifier.padding(10.dp),
            )
          }
        }

        when {
          state.isLoading && state.items.isEmpty() ->
            NexLoadingState(message = "Memuat data pengecualian kehadiran...", modifier = Modifier.padding(top = 48.dp))

          state.errorMessage != null && state.items.isEmpty() ->
            NexErrorState(message = state.errorMessage, onRetry = onRefresh, modifier = Modifier.padding(top = 48.dp))

          else ->
            LazyColumn(
              modifier = Modifier.fillMaxSize().testTag("exc_hub_list"),
              contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              if (state.selectedTab == ExceptionHubTab.DASHBOARD || state.selectedTab == ExceptionHubTab.SUMMARY) {
                item {
                  SummaryMetricsSection(
                    summary = state.summary,
                    showAbsenceBreakdown = state.selectedTab == ExceptionHubTab.SUMMARY,
                  )
                }
              }

              if (state.selectedTab == ExceptionHubTab.DASHBOARD && state.notifications.isNotEmpty()) {
                item {
                  NotificationsSection(notifications = state.notifications.take(3))
                }
              }

              item {
                ActionAndFilterStrip(
                  actor = actor,
                  state = state,
                  onFilterChange = onFilterChange,
                  onPeriodPresetChange = onPeriodPresetChange,
                  onTriggerReconciliation = onTriggerReconciliation,
                  onOpenForm = { kind -> onOpenForm(null, kind) },
                )
              }

              if (state.items.isEmpty()) {
                item {
                  NexEmptyState(
                    title = "Belum ada catatan ${state.selectedTab.label}",
                    message = "Catatan keterlambatan, pulang lebih awal, atau ketidakhadiran dari server & pengajuan baru akan tampil di sini.",
                    icon = Icons.Outlined.EventBusy,
                  )
                }
              } else {
                item {
                  NexSectionHeader(title = "Daftar Catatan (${state.items.size})")
                }
                items(state.items, key = { it.id }) { item ->
                  ExceptionRecordCard(
                    record = item,
                    onClick = { onOpenDetail(item) },
                    onClarify =
                      if (actor.employeeId == item.employeeId && item.status in setOf(
                          ExceptionWorkflowStatus.DETECTED,
                          ExceptionWorkflowStatus.PENDING,
                          ExceptionWorkflowStatus.PENDING_CLARIFICATION,
                        )
                      ) {
                        {
                          val kind = when (item.domain) {
                            ExceptionDomain.LATE_ARRIVAL -> ClarificationKind.LATE_CLARIFICATION
                            ExceptionDomain.EARLY_DEPARTURE -> ClarificationKind.EARLY_POST_EVENT
                            ExceptionDomain.ABSENCE -> ClarificationKind.ABSENCE_CLARIFICATION
                          }
                          onOpenForm(item, kind)
                        }
                      } else null,
                  )
                }
                if (state.hasMorePages) {
                  item {
                    NexOutlinedButton(
                      text = "Muat Lebih Banyak",
                      onClick = onLoadMore,
                      modifier = Modifier.fillMaxWidth(),
                      testTag = "exc_load_more_button",
                    )
                  }
                }
              }
            }
        }
      }
    }
  }

  val detail = state.selectedDetail
  if (detail != null) {
    ExceptionDetailBottomSheet(
      record = detail,
      clarifications = state.detailClarifications,
      approvals = state.detailApprovals,
      documents = state.detailDocuments,
      auditLogs = state.detailAuditLogs,
      canApprove = canApprove(detail),
      canEditHrNote = canEditHrNote(detail),
      canClarify = actor.employeeId == detail.employeeId,
      isSubmitting = state.isSubmitting,
      errorMessage = state.errorMessage,
      onOpenClarify = {
        val kind = when (detail.domain) {
          ExceptionDomain.LATE_ARRIVAL -> ClarificationKind.LATE_CLARIFICATION
          ExceptionDomain.EARLY_DEPARTURE -> ClarificationKind.EARLY_POST_EVENT
          ExceptionDomain.ABSENCE -> ClarificationKind.ABSENCE_CLARIFICATION
        }
        onCloseDetail()
        onOpenForm(detail, kind)
      },
      onDecide = { decision, reason, hrNote ->
        onDecideException(detail.id, decision, reason, hrNote)
      },
      onDismiss = onCloseDetail,
    )
  }

  if (state.showClarificationForm) {
    ClarificationSubmissionSheet(
      state = state,
      onKindChange = onFormKindChange,
      onAbsenceCategoryChange = onFormAbsenceCategoryChange,
      onReasonCategoryChange = onFormReasonCategoryChange,
      onWorkDateChange = onFormWorkDateChange,
      onEndDateChange = onFormEndDateChange,
      onReasonDetailChange = onFormReasonDetailChange,
      onAttachmentSelected = onFormAttachmentSelected,
      onSubmit = onSubmitForm,
      onDismiss = onCloseForm,
    )
  }
}

@Composable
private fun SummaryMetricsSection(summary: ExceptionPeriodSummary, showAbsenceBreakdown: Boolean = false) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("exc_summary_section")) {
    NexSectionHeader(title = "Rekapitulasi & Indikator")
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      SummaryStatCard("Terlambat", "${summary.lateCount} (${summary.totalLateMinutes}m)", Modifier.weight(1f))
      SummaryStatCard("Pulang Awal", "${summary.earlyDepartureCount} (${summary.totalEarlyDepartureMinutes}m)", Modifier.weight(1f))
      SummaryStatCard("Absen", "${summary.absenceCount}", Modifier.weight(1f))
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      SummaryStatCard("Menunggu", "${summary.pendingReviewCount}", Modifier.weight(1f))
      SummaryStatCard("Disetujui", "${summary.approvedOrResolvedCount}", Modifier.weight(1f))
      SummaryStatCard("Ditolak", "${summary.rejectedCount}", Modifier.weight(1f))
    }
    if (showAbsenceBreakdown) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SummaryStatCard("Sakit", "${summary.sickCount}", Modifier.weight(1f))
        SummaryStatCard("Izin", "${summary.personalLeaveCount + summary.emergencyLeaveCount}", Modifier.weight(1f))
        SummaryStatCard("Cuti/Mangkir", "${summary.approvedLeaveCount}/${summary.unexcusedAbsenceCount}", Modifier.weight(1f))
      }
    }
  }
}

@Composable
private fun SummaryStatCard(label: String, value: String, modifier: Modifier = Modifier) {
  NexCard(modifier = modifier, contentPadding = PaddingValues(10.dp)) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1)
    Spacer(modifier = Modifier.height(2.dp))
    Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, maxLines = 1)
  }
}

@Composable
private fun NotificationsSection(notifications: List<ExceptionNotificationEvent>) {
  NexCard(modifier = Modifier.fillMaxWidth().testTag("exc_notifications_card"), contentPadding = PaddingValues(12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = NexColors.Primary)
      Text("Notifikasi Status Terbaru", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
    }
    Spacer(modifier = Modifier.height(6.dp))
    notifications.forEach { n ->
      Text("• ${n.title}: ${n.body}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
    }
  }
}

@Composable
private fun ActionAndFilterStrip(
  actor: AttendanceActorContext,
  state: AttendanceExceptionUiState,
  onFilterChange: ((ExceptionFilter) -> ExceptionFilter) -> Unit,
  onPeriodPresetChange: (ExceptionPeriodPreset) -> Unit,
  onTriggerReconciliation: () -> Unit,
  onOpenForm: (ClarificationKind) -> Unit,
) {
  val filter = state.filter
  val selectedTab = state.selectedTab
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (!actor.employeeId.isNullOrBlank()) {
      val defaultKind = when (selectedTab) {
        ExceptionHubTab.EARLY -> ClarificationKind.EARLY_LEAVE_PERMIT
        ExceptionHubTab.ABSENCE -> ClarificationKind.ABSENCE_CLARIFICATION
        else -> ClarificationKind.LATE_CLARIFICATION
      }
      NexPrimaryButton(
        text = when (defaultKind) {
          ClarificationKind.EARLY_LEAVE_PERMIT -> "Ajukan Izin Pulang Lebih Awal"
          ClarificationKind.ABSENCE_CLARIFICATION -> "Ajukan Izin / Sakit / Klarifikasi Absen"
          else -> "Ajukan Klarifikasi Keterlambatan / Izin"
        },
        onClick = { onOpenForm(defaultKind) },
        leadingIcon = Icons.Outlined.Add,
        modifier = Modifier.fillMaxWidth(),
        testTag = "exc_new_request_button",
      )
      NexOutlinedButton(
        text = "Sinkronkan Deteksi Kehadiran",
        onClick = onTriggerReconciliation,
        modifier = Modifier.fillMaxWidth(),
        testTag = "exc_sync_reconcile_button",
      )
    }

    NexSearchField(
      query = filter.searchQuery,
      onQueryChange = { q -> onFilterChange { it.copy(searchQuery = q) } },
      placeholder = "Cari karyawan, cabang, departemen, alasan...",
      modifier = Modifier.testTag("exc_search_field"),
    )

    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      ExceptionPeriodPreset.entries.forEach { preset ->
        FilterChip(
          selected = state.selectedPeriodPreset == preset,
          onClick = { onPeriodPresetChange(preset) },
          label = { Text(preset.label) },
          modifier = Modifier.minimumInteractiveComponentSize().testTag("exc_period_${preset.id}"),
        )
      }
      FilterChip(
        selected = filter.status == null,
        onClick = { onFilterChange { it.copy(status = null) } },
        label = { Text("Semua Status") },
        modifier = Modifier.minimumInteractiveComponentSize(),
      )
      listOf(
        ExceptionWorkflowStatus.DETECTED,
        ExceptionWorkflowStatus.SUBMITTED,
        ExceptionWorkflowStatus.APPROVED,
        ExceptionWorkflowStatus.REJECTED,
        ExceptionWorkflowStatus.RESOLVED,
      ).forEach { st ->
        FilterChip(
          selected = filter.status == st,
          onClick = { onFilterChange { cur -> cur.copy(status = if (cur.status == st) null else st) } },
          label = { Text(st.label) },
          modifier = Modifier.minimumInteractiveComponentSize().testTag("exc_status_${st.wireName}"),
        )
      }
    }

    if (state.availableBranches.isNotEmpty() || state.availableDepartments.isNotEmpty()) {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        state.availableBranches.forEach { (id, name) ->
          FilterChip(
            selected = filter.branchId == id,
            onClick = { onFilterChange { cur -> cur.copy(branchId = if (cur.branchId == id) null else id) } },
            label = { Text("Cabang: $name") },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("exc_branch_$id"),
          )
        }
        state.availableDepartments.forEach { (id, name) ->
          FilterChip(
            selected = filter.departmentId == id,
            onClick = { onFilterChange { cur -> cur.copy(departmentId = if (cur.departmentId == id) null else id) } },
            label = { Text("Dept: $name") },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("exc_dept_$id"),
          )
        }
      }
    }
  }
}

@Composable
private fun ExceptionRecordCard(
  record: AttendanceExceptionRecord,
  onClick: () -> Unit,
  onClarify: (() -> Unit)?,
) {
  val badgeStyle = when (record.status) {
    ExceptionWorkflowStatus.APPROVED, ExceptionWorkflowStatus.RESOLVED -> NexBadgeStyle.Success
    ExceptionWorkflowStatus.REJECTED -> NexBadgeStyle.Error
    ExceptionWorkflowStatus.SUBMITTED -> NexBadgeStyle.Info
    else -> NexBadgeStyle.Warning
  }
  NexCard(
    modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().clickable(onClick = onClick).testTag("exc_item_${record.id}"),
    contentPadding = PaddingValues(12.dp),
  ) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = "${record.employeeName} • ${record.domain.label}",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text = buildString {
            append(record.workDateIso)
            if (record.shiftLabel.isNotBlank()) append(" • ${record.shiftLabel}")
            if (record.isOvernight) append(" (Lintas Hari)")
          },
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextSecondary,
        )
        if (record.violationMinutes > 0) {
          Text(
            text = "Selisih: ${record.violationMinutes} menit • Jadwal ${record.scheduledTimeLabel} / Aktual ${record.actualTimeLabel}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
        record.absenceCategory?.let {
          Text("Kategori: ${it.label}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        }
        record.lateCategory?.let {
          Text("Kategori: ${it.label}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        }
        if (record.reasonDetail.isNotBlank()) {
          Text(record.reasonDetail, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
      }
      NexStatusBadge(record.status.label, badgeStyle)
    }
    if (onClarify != null) {
      Spacer(modifier = Modifier.height(8.dp))
      NexOutlinedButton(
        text = "Ajukan Klarifikasi",
        onClick = onClarify,
        modifier = Modifier.fillMaxWidth(),
        testTag = "exc_clarify_${record.id}",
      )
    }
  }
}
