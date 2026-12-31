package com.example.feature.leave.presentation.hub

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.leave.engine.LeaveBalanceSummarySnapshot
import com.example.feature.leave.engine.LeaveBackendConnectivity
import com.example.feature.leave.engine.LeaveCalendarScope
import com.example.feature.leave.engine.LeaveCalendarViewItem
import com.example.feature.leave.engine.LeaveCalendarViewMode
import com.example.feature.leave.engine.LeaveDashboardSummary
import com.example.feature.leave.engine.LeaveDocumentRecord
import com.example.feature.leave.engine.LeaveEngineState
import com.example.feature.leave.engine.LeaveLegalVerificationStatus
import com.example.feature.leave.engine.LeaveLifecycleStatus
import com.example.feature.leave.engine.LeaveManagedRequest
import com.example.feature.leave.engine.LeavePhase03AEngine
import com.example.feature.leave.engine.LeavePolicyFoundation
import com.example.feature.leave.engine.LeaveSyncState
import com.example.feature.leave.engine.LeaveTypeConfig
import com.example.feature.leave.engine.NexLeavePhase03ARepository
import com.example.feature.leave.engine.NexLeavePhase03BRepository
import com.example.feature.leave.engine.NexSharedLeaveBalanceRepositoryRegistry
import com.example.feature.leave.engine.NexSharedLeaveRepositoryRegistry
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * NEXHR PHASE 03A — ROLE-AWARE LEAVE MANAGEMENT HUB
 * Supports Employee, Supervisor, Manager, HR/Admin, and Tenant Owner dashboards with 5 tabs:
 * Ringkasan, Pengajuan, Kalender (privacy-safe + filtered), Jenis & Kebijakan, Audit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaveManagementHubScreen(
  actor: AttendanceActorContext,
  state: LeaveEngineState,
  summary: LeaveDashboardSummary,
  visibleRequests: List<LeaveManagedRequest>,
  calendarItems: List<LeaveCalendarViewItem>,
  calendarScope: LeaveCalendarScope,
  calendarViewMode: LeaveCalendarViewMode,
  canManageTypes: Boolean,
  canApprove: Boolean,
  today: AttendanceDate,
  onChangeCalendarScope: (LeaveCalendarScope) -> Unit,
  onChangeCalendarMode: (LeaveCalendarViewMode) -> Unit,
  onSubmitDraft: (LeaveRequestFormDraft, onResult: (Result<Unit>) -> Unit) -> Unit,
  onDecide: (requestId: String, decision: String, expectedVersion: Int, comment: String, onResult: (Result<Unit>) -> Unit) -> Unit,
  onCancelOrWithdraw: (requestId: String, expectedVersion: Int, reason: String, onResult: (Result<Unit>) -> Unit) -> Unit,
  onSaveType: (LeaveTypeConfig, onResult: (Result<Unit>) -> Unit) -> Unit,
  onSavePolicy: (LeavePolicyFoundation, onResult: (Result<Unit>) -> Unit) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
  connectivity: LeaveBackendConnectivity = LeaveBackendConnectivity.BLOCKED_NOT_CONFIGURED,
  balanceSummaries: List<LeaveBalanceSummarySnapshot> = emptyList(),
  selectedCalendarTypeId: String? = null,
  selectedCalendarDepartmentId: String? = null,
  onChangeCalendarTypeFilter: (String?) -> Unit = {},
  onChangeCalendarDepartmentFilter: (String?) -> Unit = {},
  onVerifyDocumentAccess: (LeaveManagedRequest, onResult: (Result<List<LeaveDocumentRecord>>) -> Unit) -> Unit = { req, onResult ->
    onResult(LeavePhase03AEngine().recordDocumentAccessAudit(state, actor, req.id).map { it.second })
  },
  onDeactivateDocument: (requestId: String, documentId: String, onResult: (Result<Unit>) -> Unit) -> Unit = { _, _, onResult ->
    onResult(Result.success(Unit))
  },
  syncState: LeaveSyncState = LeaveSyncState.Idle,
  onRefresh: (() -> Unit)? = null,
  balancePolicyTabContent: (@Composable () -> Unit)? = null,
) {
  BackHandler(onBack = onBack)
  var selectedTab by remember { mutableIntStateOf(0) }
  var showRequestSheet by remember { mutableStateOf(false) }
  var editingRequest by remember { mutableStateOf<LeaveManagedRequest?>(null) }
  var detailRequestId by remember { mutableStateOf<String?>(null) }
  var formError by remember { mutableStateOf<String?>(null) }
  var feedback by remember { mutableStateOf<String?>(null) }
  var decisionTarget by remember { mutableStateOf<Pair<LeaveManagedRequest, String>?>(null) }
  var editingType by remember { mutableStateOf<Pair<Boolean, LeaveTypeConfig?>?>(null) }
  var policyTypeTarget by remember { mutableStateOf<LeaveTypeConfig?>(null) }
  val engineHelper = remember { LeavePhase03AEngine() }

  Scaffold(
    modifier = modifier.fillMaxSize().testTag("leave_hub_screen"),
    containerColor = NexColors.Background,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = if (canManageTypes) "Manajemen Cuti HR" else if (canApprove) "Cuti & Persetujuan Tim" else "Cuti Saya",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            Text(actor.companyName, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("leave_hub_back_btn")) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
          }
        },
        actions = {
          if (onRefresh != null) {
            IconButton(onClick = onRefresh, modifier = Modifier.testTag("leave_hub_refresh_btn")) {
              Icon(Icons.Rounded.Refresh, contentDescription = "Muat Ulang Data Cuti", tint = NexColors.TextPrimary)
            }
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = NexColors.Surface),
      )
    },
    floatingActionButton = {
      if (actor.employeeId != null) {
        FloatingActionButton(
          onClick = {
            editingRequest = null
            formError = null
            showRequestSheet = true
          },
          containerColor = NexColors.Primary,
          contentColor = Color.White,
          modifier = Modifier.testTag("leave_hub_fab_request"),
        ) {
          Icon(Icons.Rounded.Add, contentDescription = "Ajukan Cuti")
        }
      }
    },
  ) { innerPadding ->
    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      val tabs = listOf("Ringkasan", "Pengajuan (${visibleRequests.size})", "Kalender", "Jenis & Kebijakan", "Audit", "Saldo & Akrual")
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(NexColors.Surface)
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        tabs.forEachIndexed { idx, label ->
          FilterChip(
            selected = selectedTab == idx,
            onClick = { selectedTab = idx },
            label = { Text(label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)) },
            modifier = Modifier.heightIn(min = 48.dp).testTag("leave_hub_tab_$idx"),
          )
        }
      }

      if (syncState is LeaveSyncState.Loading) {
        LinearProgressIndicator(
          modifier = Modifier.fillMaxWidth().testTag("leave_hub_loading_bar"),
          color = NexColors.Primary,
        )
      }
      if (syncState is LeaveSyncState.Error) {
        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp)
            .testTag("leave_hub_sync_error_banner"),
          shape = RoundedCornerShape(10.dp),
          color = NexColors.ErrorContainer,
        ) {
          Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.Error, modifier = Modifier.weight(1f))
            if (onRefresh != null) {
              TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("leave_hub_retry_btn")) {
                Text("Coba Lagi")
              }
            }
          }
        }
      }

      feedback?.let { msg ->
        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp)
            .testTag("leave_hub_feedback_banner"),
          shape = RoundedCornerShape(10.dp),
          color = NexColors.PrimaryContainer,
        ) {
          Text(msg, style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark, modifier = Modifier.padding(10.dp))
        }
      }

      Crossfade(targetState = selectedTab, label = "leave_hub_tabs", modifier = Modifier.weight(1f)) { tab ->
        when (tab) {
          0 -> SummaryTab(summary = summary, connectivity = connectivity, balanceSummaries = balanceSummaries)
          1 -> RequestsTab(
            actor = actor,
            requests = visibleRequests,
            canApprove = canApprove,
            canManageTypes = canManageTypes,
            onEditDraftOrRevision = { req ->
              editingRequest = req
              formError = null
              showRequestSheet = true
            },
            onOpenDetail = { req -> detailRequestId = req.id },
            onDecide = { req, dec -> decisionTarget = req to dec },
            onCancel = { req ->
              onCancelOrWithdraw(req.id, req.version, "Dibatalkan melalui Manajemen Cuti.") { res ->
                feedback = if (res.isSuccess) "Permintaan cuti diperbarui." else res.exceptionOrNull()?.message
              }
            },
          )
          2 -> CalendarTab(
            items = calendarItems,
            scope = calendarScope,
            mode = calendarViewMode,
            canViewCompany = canManageTypes,
            leaveTypes = state.leaveTypes.filter { it.tenantId == actor.tenantId && it.isActive },
            departments = visibleRequests.mapNotNull { it.departmentId }.distinct().sorted(),
            selectedTypeId = selectedCalendarTypeId,
            selectedDepartmentId = selectedCalendarDepartmentId,
            onScopeChange = onChangeCalendarScope,
            onModeChange = onChangeCalendarMode,
            onTypeFilterChange = onChangeCalendarTypeFilter,
            onDepartmentFilterChange = onChangeCalendarDepartmentFilter,
          )
          3 -> TypesAndPoliciesTab(
            types = state.leaveTypes.filter { it.tenantId == actor.tenantId },
            policies = state.policies.filter { it.tenantId == actor.tenantId },
            canManage = canManageTypes,
            onAddType = { editingType = true to null },
            onEditType = { editingType = true to it },
            onToggleActive = { lt ->
              onSaveType(lt.copy(isActive = !lt.isActive)) { res ->
                feedback = if (res.isSuccess) {
                  if (lt.isActive) "Jenis cuti dinonaktifkan aman." else "Jenis cuti diaktifkan."
                } else {
                  res.exceptionOrNull()?.message
                }
              }
            },
            onAddPolicyVersion = { policyTypeTarget = it },
          )
          4 -> AuditTab(state.auditLogs.filter { it.tenantId == actor.tenantId }, state.balanceRefs.values.filter { it.tenantId == actor.tenantId }.size)
          else -> {
            if (balancePolicyTabContent != null) {
              balancePolicyTabContent()
            } else {
              AuditTab(state.auditLogs.filter { it.tenantId == actor.tenantId }, state.balanceRefs.values.filter { it.tenantId == actor.tenantId }.size)
            }
          }
        }
      }
    }
  }

  if (showRequestSheet) {
    LeaveRequestDraftSheet(
      leaveTypes = state.leaveTypes.filter { it.tenantId == actor.tenantId },
      errorMessage = formError,
      onDismiss = {
        showRequestSheet = false
        editingRequest = null
      },
      onSubmit = { draft ->
        onSubmitDraft(draft) { res ->
          if (res.isSuccess) {
            showRequestSheet = false
            editingRequest = null
            formError = null
            feedback = when {
              draft.saveAsDraft -> "Draft cuti tersimpan."
              draft.editingRequestId != null -> "Pengajuan / revisi cuti berhasil dikirim."
              else -> "Pengajuan cuti dikirim."
            }
            selectedTab = 1
          } else {
            formError = res.exceptionOrNull()?.message ?: "Gagal menyimpan pengajuan cuti."
          }
        }
      },
      existingRequest = editingRequest,
      policies = state.policies.filter { it.tenantId == actor.tenantId },
      balanceSummaries = balanceSummaries,
      holidays = state.holidays.keys,
      actor = actor,
      engine = engineHelper,
    )
  }

  detailRequestId?.let { id ->
    val req = state.requests.firstOrNull { it.id == id && it.tenantId == actor.tenantId }
    if (req != null) {
      val isOwner = req.employeeId == actor.employeeId || req.createdByUserId == actor.authUserId
      val canDeactivate = (isOwner && req.status in setOf(LeaveLifecycleStatus.DRAFT, LeaveLifecycleStatus.AWAITING_DOCUMENT, LeaveLifecycleStatus.NEEDS_REVISION, LeaveLifecycleStatus.PENDING_APPROVAL)) || canManageTypes
      LeaveRequestDetailSheet(
        request = req,
        balanceRef = state.balanceRefs[req.id],
        history = state.statusHistory.filter { it.leaveRequestId == req.id && it.tenantId == actor.tenantId },
        canViewDocuments = engineHelper.canViewDocument(actor, req),
        canDeactivateOwnOrHrDocs = canDeactivate,
        onVerifyDocumentAccess = onVerifyDocumentAccess,
        onDeactivateDocument = onDeactivateDocument,
        onDismiss = { detailRequestId = null },
      )
    } else {
      detailRequestId = null
    }
  }

  decisionTarget?.let { (req, dec) ->
    LeaveDecisionSheet(
      request = req,
      decision = dec,
      onDismiss = { decisionTarget = null },
      onConfirm = { comment ->
        onDecide(req.id, dec, req.version, comment) { res ->
          feedback = if (res.isSuccess) "Keputusan cuti berhasil dicatat." else res.exceptionOrNull()?.message
          decisionTarget = null
        }
      },
    )
  }

  editingType?.let { (_, existing) ->
    LeaveTypeFormSheet(
      tenantId = actor.tenantId,
      existing = existing,
      effectiveDefault = today,
      onDismiss = { editingType = null },
      onSave = { cfg ->
        onSaveType(cfg) { res ->
          feedback = if (res.isSuccess) "Jenis cuti berhasil disimpan." else res.exceptionOrNull()?.message
          if (res.isSuccess) editingType = null
        }
      },
    )
  }

  policyTypeTarget?.let { lt ->
    LeavePolicyFormSheet(
      tenantId = actor.tenantId,
      leaveType = lt,
      effectiveDefault = today,
      onDismiss = { policyTypeTarget = null },
      onSave = { pol ->
        onSavePolicy(pol) { res ->
          feedback = if (res.isSuccess) "Versi kebijakan baru berhasil dibuat." else res.exceptionOrNull()?.message
          if (res.isSuccess) policyTypeTarget = null
        }
      },
    )
  }
}

@Composable
private fun SummaryTab(
  summary: LeaveDashboardSummary,
  connectivity: LeaveBackendConnectivity,
  balanceSummaries: List<LeaveBalanceSummarySnapshot>,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("leave_hub_summary_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("leave_connectivity_banner"),
        backgroundColor = if (connectivity == LeaveBackendConnectivity.CONNECTED) NexColors.PrimaryContainer else NexColors.Surface,
        contentPadding = PaddingValues(10.dp),
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = if (connectivity == LeaveBackendConnectivity.CONNECTED) Icons.Outlined.CloudQueue else Icons.Outlined.CloudOff,
            contentDescription = null,
            tint = if (connectivity == LeaveBackendConnectivity.CONNECTED) NexColors.PrimaryDark else NexColors.TextMuted,
          )
          Text(
            text = if (connectivity == LeaveBackendConnectivity.CONNECTED) {
              "Sinkronisasi Server Supabase Cuti: CONNECTED"
            } else {
              "Mode Sesi Lokal / Offline Guard (Supabase live belum terkonfigurasi: BLOCKED)"
            },
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }
    if (summary.needsLegalConfigCount > 0) {
      item {
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("leave_needs_legal_banner"),
          backgroundColor = NexColors.WarningContainer,
          borderColor = NexColors.WarningBorder,
          contentPadding = PaddingValues(12.dp),
        ) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = NexColors.Warning)
            Text("${summary.needsLegalConfigCount} kebijakan berstatus NEEDS LEGAL CONFIGURATION. Wajib verifikasi Legal & HR sebelum produksi.", style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    }
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LeaveKpi("Total", "${summary.totalRequests}", Modifier.weight(1f))
        LeaveKpi("Menunggu", "${summary.pendingCount}", Modifier.weight(1f))
        LeaveKpi("Disetujui", "${summary.approvedCount}", Modifier.weight(1f))
      }
    }
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LeaveKpi("Perlu Revisi", "${summary.needsRevisionCount}", Modifier.weight(1f))
        LeaveKpi("Ditolak", "${summary.rejectedCount}", Modifier.weight(1f))
        LeaveKpi("Batal/Tarik", "${summary.cancelledOrWithdrawnCount}", Modifier.weight(1f))
      }
    }
    if (balanceSummaries.isNotEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("leave_balance_contract_card"), contentPadding = PaddingValues(14.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Integrasi Saldo Phase 03B", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            balanceSummaries.forEach { b ->
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(b.leaveTypeName, style = MaterialTheme.typography.bodySmall)
                Text(
                  text = if (b.hasLedgerData && b.availableBalance != null) "${b.availableBalance} hr tersedia" else "Menunggu 03B",
                  style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                  color = if (b.hasLedgerData) NexColors.PrimaryDark else NexColors.TextMuted,
                )
              }
            }
          }
        }
      }
    }
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("Statistik per Jenis Cuti", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
          if (summary.requestsByType.isEmpty()) Text("Belum ada data pengajuan.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
          else summary.requestsByType.forEach { (type, cnt) ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(type, style = MaterialTheme.typography.bodySmall)
              Text("$cnt", style = MaterialTheme.typography.labelLarge, color = NexColors.PrimaryDark)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun LeaveKpi(title: String, value: String, modifier: Modifier = Modifier) {
  NexCard(modifier = modifier, contentPadding = PaddingValues(12.dp)) {
    Column {
      Text(title, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    }
  }
}

@Composable
private fun RequestsTab(
  actor: AttendanceActorContext,
  requests: List<LeaveManagedRequest>,
  canApprove: Boolean,
  canManageTypes: Boolean,
  onEditDraftOrRevision: (LeaveManagedRequest) -> Unit,
  onOpenDetail: (LeaveManagedRequest) -> Unit,
  onDecide: (LeaveManagedRequest, String) -> Unit,
  onCancel: (LeaveManagedRequest) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("leave_hub_requests_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (requests.isEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.EventBusy, contentDescription = null, tint = NexColors.TextMuted)
            Text("Belum ada pengajuan cuti pada cakupan ini.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
      }
    } else {
      items(requests, key = { it.id }) { req ->
        val isSelf = req.employeeId == actor.employeeId || req.createdByUserId == actor.authUserId
        NexCard(
          modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenDetail(req) }
            .testTag("leave_req_card_${req.id}"),
          contentPadding = PaddingValues(14.dp),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Column(modifier = Modifier.weight(1f)) {
                Text("${req.employeeName} — ${req.leaveTypeName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                Text("${req.requestNumber} • ${req.startDate.toIsoString()} s.d. ${req.endDate.toIsoString()} (${req.durationUnits} hr) • Rev #${req.revisionNumber}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
              NexStatusBadge(
                text = req.status.label,
                style = when (req.status) {
                  LeaveLifecycleStatus.APPROVED -> NexBadgeStyle.Success
                  LeaveLifecycleStatus.REJECTED, LeaveLifecycleStatus.CANCELLED, LeaveLifecycleStatus.WITHDRAWN -> NexBadgeStyle.Error
                  LeaveLifecycleStatus.PENDING_APPROVAL, LeaveLifecycleStatus.AWAITING_DOCUMENT, LeaveLifecycleStatus.CANCEL_REQUESTED, LeaveLifecycleStatus.NEEDS_REVISION -> NexBadgeStyle.Warning
                  else -> NexBadgeStyle.Info
                },
              )
            }
            if (req.reason.isNotBlank()) Text(req.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            if (req.status == LeaveLifecycleStatus.NEEDS_REVISION && req.decisionNote.isNotBlank()) {
              Text("Catatan Revisi: ${req.decisionNote}", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
            }
            Text("Absensi: ${req.attendanceSyncStatus.label} • Tahap ${req.currentApprovalLevel}/${req.requiredApprovalLevels.size}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              if (canApprove && !isSelf && req.status in setOf(LeaveLifecycleStatus.SUBMITTED, LeaveLifecycleStatus.PENDING_APPROVAL)) {
                OutlinedButton(
                  onClick = { onDecide(req, "REJECTED") },
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_reject_${req.id}"),
                ) { Text("Tolak") }
                OutlinedButton(
                  onClick = { onDecide(req, "NEEDS_REVISION") },
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_revision_${req.id}"),
                ) { Text("Revisi") }
                Button(
                  onClick = { onDecide(req, "APPROVED") },
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_approve_${req.id}"),
                  colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
                ) { Text("Setujui") }
              } else if (canManageTypes && req.status == LeaveLifecycleStatus.CANCEL_REQUESTED) {
                OutlinedButton(
                  onClick = { onDecide(req, "CANCEL_REJECTED") },
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_cancel_reject_${req.id}"),
                ) { Text("Tolak Batal") }
                Button(
                  onClick = { onDecide(req, "CANCEL_APPROVED") },
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_cancel_approve_${req.id}"),
                  colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
                ) { Text("Setujui Batal") }
              } else if (isSelf && req.status in setOf(LeaveLifecycleStatus.DRAFT, LeaveLifecycleStatus.AWAITING_DOCUMENT, LeaveLifecycleStatus.NEEDS_REVISION)) {
                Button(
                  onClick = { onEditDraftOrRevision(req) },
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_edit_${req.id}"),
                  colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
                ) {
                  Text(
                    when (req.status) {
                      LeaveLifecycleStatus.NEEDS_REVISION -> "Revisi & Kirim"
                      LeaveLifecycleStatus.AWAITING_DOCUMENT -> "Lengkapi Dokumen"
                      else -> "Ubah / Kirim"
                    },
                  )
                }
                OutlinedButton(
                  onClick = { onCancel(req) },
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_cancel_${req.id}"),
                ) { Text("Tarik") }
              } else if (isSelf && req.status in setOf(LeaveLifecycleStatus.SUBMITTED, LeaveLifecycleStatus.PENDING_APPROVAL, LeaveLifecycleStatus.APPROVED)) {
                OutlinedButton(
                  onClick = { onCancel(req) },
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_cancel_${req.id}"),
                ) {
                  Text(if (req.status == LeaveLifecycleStatus.APPROVED) "Ajukan Pembatalan" else "Tarik Pengajuan")
                }
              }
              TextButton(
                onClick = { onOpenDetail(req) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("leave_detail_btn_${req.id}"),
              ) {
                Text("Detail")
              }
            }
          }
        }
      }
    }
    item { Spacer(modifier = Modifier.height(72.dp)) }
  }
}

@Composable
private fun CalendarTab(
  items: List<LeaveCalendarViewItem>,
  scope: LeaveCalendarScope,
  mode: LeaveCalendarViewMode,
  canViewCompany: Boolean,
  leaveTypes: List<LeaveTypeConfig>,
  departments: List<String>,
  selectedTypeId: String?,
  selectedDepartmentId: String?,
  onScopeChange: (LeaveCalendarScope) -> Unit,
  onModeChange: (LeaveCalendarViewMode) -> Unit,
  onTypeFilterChange: (String?) -> Unit,
  onDepartmentFilterChange: (String?) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("leave_hub_calendar_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    item {
      Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LeaveCalendarViewMode.entries.forEach { m ->
          FilterChip(
            selected = mode == m,
            onClick = { onModeChange(m) },
            label = { Text(m.label) },
            modifier = Modifier.heightIn(min = 48.dp).testTag("leave_cal_mode_${m.name}"),
          )
        }
        LeaveCalendarScope.entries.filter { it != LeaveCalendarScope.COMPANY || canViewCompany }.forEach { sc ->
          FilterChip(
            selected = scope == sc,
            onClick = { onScopeChange(sc) },
            label = { Text(sc.label) },
            modifier = Modifier.heightIn(min = 48.dp).testTag("leave_cal_scope_${sc.name}"),
          )
        }
      }
    }
    if (leaveTypes.isNotEmpty() || departments.isNotEmpty()) {
      item {
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          FilterChip(
            selected = selectedTypeId == null,
            onClick = { onTypeFilterChange(null) },
            label = { Text("Semua Jenis") },
            modifier = Modifier.heightIn(min = 48.dp).testTag("leave_cal_type_ALL"),
          )
          leaveTypes.forEach { lt ->
            FilterChip(
              selected = selectedTypeId == lt.id,
              onClick = { onTypeFilterChange(if (selectedTypeId == lt.id) null else lt.id) },
              label = { Text(lt.name, style = MaterialTheme.typography.labelSmall) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("leave_cal_type_${lt.code}"),
            )
          }
          if (departments.size > 1) {
            departments.forEach { dept ->
              FilterChip(
                selected = selectedDepartmentId == dept,
                onClick = { onDepartmentFilterChange(if (selectedDepartmentId == dept) null else dept) },
                label = { Text("Dept: $dept", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("leave_cal_dept_$dept"),
              )
            }
          }
        }
      }
    }
    item {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.TextMuted)
        Text("Privasi aktif: alasan medis & dokumen rekan kerja disembunyikan otomatis.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }
    if (items.isEmpty()) {
      item { Text("Tidak ada jadwal cuti atau hari libur pada rentang ini.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted) }
    } else {
      items(items, key = { it.id }) { item ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text(item.date.toIsoString(), style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              Text(item.displayLabel, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
            }
            if (item.isHoliday) NexStatusBadge(text = "Libur", style = NexBadgeStyle.Info)
            else if (item.status != null) NexStatusBadge(text = item.status.label, style = if (item.status == LeaveLifecycleStatus.APPROVED) NexBadgeStyle.Success else NexBadgeStyle.Warning)
          }
        }
      }
    }
  }
}

@Composable
private fun TypesAndPoliciesTab(
  types: List<LeaveTypeConfig>,
  policies: List<LeavePolicyFoundation>,
  canManage: Boolean,
  onAddType: () -> Unit,
  onEditType: (LeaveTypeConfig) -> Unit,
  onToggleActive: (LeaveTypeConfig) -> Unit,
  onAddPolicyVersion: (LeaveTypeConfig) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("leave_hub_types_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (canManage) {
      item {
        Button(
          onClick = onAddType,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("leave_add_type_btn"),
          colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
        ) {
          Text("Tambah Jenis Cuti Baru", fontWeight = FontWeight.Bold)
        }
      }
    }
    items(types, key = { it.id }) { lt ->
      val latestPol = policies.filter { it.leaveTypeId == lt.id }.maxByOrNull { it.version }
      NexCard(modifier = Modifier.fillMaxWidth().testTag("leave_type_card_${lt.code}"), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${lt.name} (${lt.code})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
            NexStatusBadge(text = if (lt.isActive) "Aktif" else "Nonaktif", style = if (lt.isActive) NexBadgeStyle.Success else NexBadgeStyle.Error)
          }
          Text("${lt.categoryTier.label} • ${if (lt.isPaid) "Berbayar" else "Tidak Berbayar"} • ${if (lt.usesBalance) "Pakai Saldo" else "Tanpa Saldo"}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          latestPol?.let { pol ->
            Text("Kebijakan v${pol.version}: ${pol.legalVerificationStatus.label}", style = MaterialTheme.typography.labelSmall, color = if (pol.legalVerificationStatus == LeaveLegalVerificationStatus.VERIFIED) NexColors.Success else NexColors.Warning)
          }
          if (canManage) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              OutlinedButton(onClick = { onEditType(lt) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_type_edit_${lt.code}")) { Text("Ubah") }
              OutlinedButton(onClick = { onToggleActive(lt) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_type_toggle_${lt.code}")) { Text(if (lt.isActive) "Nonaktifkan" else "Aktifkan") }
              OutlinedButton(onClick = { onAddPolicyVersion(lt) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_type_policy_${lt.code}")) { Text("+ Versi") }
            }
          }
        }
      }
    }
    item { Spacer(modifier = Modifier.height(72.dp)) }
  }
}

@Composable
private fun AuditTab(logs: List<com.example.feature.leave.engine.LeaveAuditLogEntry>, balanceRefCount: Int) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("leave_hub_audit_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Text("Kontrak Integrasi Saldo Phase 03B aktif: $balanceRefCount referensi transaksi (tidak ada ledger ganda).", style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
      }
    }
    if (logs.isEmpty()) item { Text("Belum ada catatan audit cuti.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted) }
    else items(logs, key = { it.id }) { log ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Text(log.action, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
        Text("${log.summary} (${log.actorRole})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
  }
}

/**
 * Self-contained role-aware host wiring [NexLeavePhase03ARepository] into Employee, Supervisor,
 * Manager, HR, and Tenant Owner shells using shared tenant session state.
 */
@Composable
fun LeaveManagementHubHost(
  actor: AttendanceActorContext,
  today: AttendanceDate = AttendanceDate(2026, 12, 30),
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexLeavePhase03ARepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedLeaveRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
      today = today,
    )
  },
  onBack: () -> Unit,
) {
  val engine = remember { LeavePhase03AEngine() }
  val state by repository.stateFlow.collectAsStateWithLifecycle()
  val syncState by repository.syncState.collectAsStateWithLifecycle()
  val remoteBalances by repository.remoteBalanceSummaries.collectAsStateWithLifecycle()
  val coroutineScope = rememberCoroutineScope()
  var scope by remember { mutableStateOf(LeaveCalendarScope.EMPLOYEE) }
  var mode by remember { mutableStateOf(LeaveCalendarViewMode.MONTHLY) }
  var filterTypeId by remember { mutableStateOf<String?>(null) }
  var filterDeptId by remember { mutableStateOf<String?>(null) }
  val rangeEnd = remember(today, mode) {
    AttendanceTimeCalculator.addDays(today, if (mode == LeaveCalendarViewMode.WEEKLY) 7 else 31)
  }

  val balanceRepo: NexLeavePhase03BRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedLeaveBalanceRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  }
  val balanceDetail by balanceRepo.detail.collectAsStateWithLifecycle()
  val balanceOverview by balanceRepo.overview.collectAsStateWithLifecycle()
  val balanceReconciliation by balanceRepo.reconciliation.collectAsStateWithLifecycle()
  val balanceSyncState by balanceRepo.syncState.collectAsStateWithLifecycle()
  val balanceRealtimeState by balanceRepo.realtimeState.collectAsStateWithLifecycle()
  val balanceLastSyncedAt by balanceRepo.lastSyncedAtEpochMs.collectAsStateWithLifecycle()
  val balanceIsStale by balanceRepo.isStale.collectAsStateWithLifecycle()

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    repository.attachSuspendTokenProvider(accessTokenProvider)
    balanceRepo.attachSuspendTokenProvider(accessTokenProvider)
    if (repository.connectivity == LeaveBackendConnectivity.CONNECTED) {
      repository.refreshFromServer(actor)
    }
    // Strictly Supabase-first: loadBalanceDetail/loadOverview fail closed when unconfigured/offline.
    balanceRepo.loadBalanceDetail(actor = actor)
    if (engine.canManageTypesOrPolicies(actor) || engine.canApprove(actor)) {
      balanceRepo.loadOverview(actor = actor)
    }
  }

  val localBalances = remember(state, actor) { engine.buildBalanceSummaries(state, actor) }
  val canManageBalance = remember(actor) { engine.canManageTypesOrPolicies(actor) }
  val canViewTeamBalance = remember(actor) { engine.canApprove(actor) }
  LeaveManagementHubScreen(
    actor = actor,
    state = state,
    summary = remember(state, actor, today) { engine.buildDashboardSummary(state, actor, today) },
    visibleRequests = remember(state, actor) { engine.listVisibleRequests(state, actor) },
    calendarItems = remember(state, actor, today, rangeEnd, scope, filterTypeId, filterDeptId) {
      engine.buildCalendarItems(
        state = state,
        actor = actor,
        startDate = today,
        endDate = rangeEnd,
        scope = scope,
        filterLeaveTypeId = filterTypeId,
        filterDepartmentId = filterDeptId,
      )
    },
    calendarScope = scope,
    calendarViewMode = mode,
    canManageTypes = engine.canManageTypesOrPolicies(actor),
    canApprove = engine.canApprove(actor),
    today = today,
    connectivity = repository.connectivity,
    syncState = syncState,
    onRefresh = {
      coroutineScope.launch {
        if (repository.connectivity == LeaveBackendConnectivity.CONNECTED) {
          repository.refreshFromServer(actor)
        }
      }
    },
    balanceSummaries = if (remoteBalances.isNotEmpty()) remoteBalances else localBalances,
    selectedCalendarTypeId = filterTypeId,
    selectedCalendarDepartmentId = filterDeptId,
    onChangeCalendarScope = { scope = it },
    onChangeCalendarMode = { mode = it },
    onChangeCalendarTypeFilter = { filterTypeId = it },
    onChangeCalendarDepartmentFilter = { filterDeptId = it },
    onSubmitDraft = { draft, onResult ->
      val start = AttendanceDate.parseIso(draft.startDateIso)
      val end = AttendanceDate.parseIso(draft.endDateIso)
      if (start == null || end == null) {
        onResult(Result.failure(IllegalArgumentException("Tanggal mulai/selesai tidak valid.")))
      } else {
        coroutineScope.launch {
          val res = if (draft.editingRequestId != null && draft.editingVersion != null) {
            repository.editDraftOrResubmitRevision(
              actor = actor,
              requestId = draft.editingRequestId,
              expectedVersion = draft.editingVersion,
              newLeaveTypeId = draft.leaveTypeId,
              newStartDate = start,
              newEndDate = end,
              newHalfDayPeriod = draft.halfDayPeriod,
              newReason = draft.reason,
              newAdditionalNote = draft.additionalNote,
              newDelegateName = draft.delegateName,
              newDocuments = draft.attachments,
              keepAsDraft = draft.saveAsDraft,
              today = today,
            )
          } else {
            repository.submitLeaveRequest(
              actor = actor,
              leaveTypeId = draft.leaveTypeId,
              startDate = start,
              endDate = end,
              halfDayPeriod = draft.halfDayPeriod,
              reason = draft.reason,
              additionalNote = draft.additionalNote,
              delegateName = draft.delegateName,
              saveAsDraft = draft.saveAsDraft,
              documents = draft.attachments,
              idempotencyKey = UUID.randomUUID().toString(),
              today = today,
            )
          }
          onResult(res.map { })
        }
      }
    },
    onDecide = { id, dec, ver, comment, onResult ->
      coroutineScope.launch {
        onResult(repository.decideLeaveRequest(actor, id, dec, ver, comment, today = today).map { })
      }
    },
    onCancelOrWithdraw = { id, ver, reason, onResult ->
      coroutineScope.launch {
        onResult(repository.cancelOrWithdraw(actor, id, ver, reason, today).map { })
      }
    },
    onSaveType = { cfg, onResult ->
      coroutineScope.launch {
        onResult(repository.upsertLeaveType(actor, cfg).map { })
      }
    },
    onSavePolicy = { pol, onResult ->
      coroutineScope.launch {
        onResult(repository.upsertPolicy(actor, pol).map { })
      }
    },
    onVerifyDocumentAccess = { req, onResult ->
      coroutineScope.launch {
        onResult(repository.accessPrivateDocuments(actor, req.id))
      }
    },
    onDeactivateDocument = { reqId, docId, onResult ->
      coroutineScope.launch {
        onResult(repository.deactivateDocument(actor, reqId, docId))
      }
    },
    balancePolicyTabContent = {
      LeaveBalancePolicyTab(
        actor = actor,
        leaveTypes = state.leaveTypes.filter { it.tenantId == actor.tenantId },
        policies = state.policies.filter { it.tenantId == actor.tenantId },
        today = today,
        canManageBalance = canManageBalance,
        canViewTeamBalance = canViewTeamBalance,
        connectivity = balanceRepo.connectivity,
        syncState = balanceSyncState,
        detail = balanceDetail,
        overview = balanceOverview,
        reconciliation = balanceReconciliation,
        realtimeState = balanceRealtimeState,
        lastSyncedAtEpochMs = balanceLastSyncedAt,
        isStale = balanceIsStale,
        onRefresh = {
          coroutineScope.launch {
            balanceRepo.loadBalanceDetail(
              actor = actor,
              leaveTypes = state.leaveTypes,
              policies = state.policies,
              today = today,
            )
            if (canManageBalance || canViewTeamBalance) {
              balanceRepo.loadOverview(
                actor = actor,
                leaveTypes = state.leaveTypes,
                policies = state.policies,
                today = today,
              )
            }
          }
        },
        onAdjustOrOpening = { isOpening, empId, typeId, qty, reason, idem, onResult ->
          coroutineScope.launch {
            val res = if (isOpening) {
              balanceRepo.grantOpeningBalance(
                actor = actor,
                leaveTypes = state.leaveTypes,
                policies = state.policies,
                employeeId = empId,
                leaveTypeId = typeId,
                quantity = qty,
                effectiveDate = today,
                expiresAt = null,
                reason = reason,
                idempotencyKey = idem,
              )
            } else {
              balanceRepo.adjustBalance(
                actor = actor,
                leaveTypes = state.leaveTypes,
                policies = state.policies,
                employeeId = empId,
                leaveTypeId = typeId,
                quantity = qty,
                effectiveDate = today,
                reason = reason,
                idempotencyKey = idem,
              )
            }
            onResult(res.map { })
          }
        },
        onSaveAccrualRule = { rule, onResult ->
          coroutineScope.launch {
            onResult(balanceRepo.upsertAccrualRule(actor, state.policies, rule).map { })
          }
        },
        onRunAccrual = { typeId, periodKey, onResult ->
          coroutineScope.launch {
            onResult(
              balanceRepo.runAccrual(
                actor = actor,
                leaveTypes = state.leaveTypes,
                policies = state.policies,
                leaveTypeId = typeId,
                periodKey = periodKey,
                asOfDate = today,
                idempotencyKey = "ui-accrual-${actor.tenantId}-$typeId-$periodKey",
              ).map { },
            )
          }
        },
        onRunCarryOver = { typeId, periodKey, onResult ->
          coroutineScope.launch {
            onResult(
              balanceRepo.runCarryOverAndExpiration(
                actor = actor,
                leaveTypes = state.leaveTypes,
                policies = state.policies,
                leaveTypeId = typeId,
                periodKey = periodKey,
                asOfDate = today,
                idempotencyKey = "ui-carryexp-${actor.tenantId}-$typeId-$periodKey",
              ).map { },
            )
          }
        },
        onReconcile = { onResult ->
          coroutineScope.launch {
            onResult(balanceRepo.reconcileLedger(actor, state.leaveTypes).map { })
          }
        },
        onSetPolicyActive = { polId, active, reason, onResult ->
          coroutineScope.launch {
            onResult(balanceRepo.setPolicyActive(actor, state.policies, polId, active, reason))
          }
        },
      )
    },
    onBack = onBack,
  )
}
