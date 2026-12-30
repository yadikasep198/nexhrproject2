package com.example.feature.attendance.overtime

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * NEXHR PHASE 02F — OVERTIME MANAGEMENT DASHBOARD & HUB HOST
 * Supports Employee ("Lembur Saya"), Manager ("Persetujuan Tim"), and HR/Admin ("Dashboard HR")
 * views strictly respecting RBAC, tenant isolation, and NexHR design tokens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OvertimeDashboardScreen(
  actor: AttendanceActorContext,
  state: OvertimeDirectoryState,
  summary: OvertimeDashboardSummary,
  visibleRequests: List<OvertimeRequest>,
  canApprove: Boolean,
  canManageRules: Boolean,
  canExportPayroll: Boolean,
  onSubmitDraft: (OvertimeRequestDraft) -> Result<Unit>,
  onDecide: (requestId: String, approve: Boolean, expectedVersion: Int, comment: String) -> Result<Unit>,
  onCancel: (requestId: String, reason: String) -> Result<Unit>,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  var selectedTab by remember { mutableIntStateOf(0) }
  var selectedStatusFilter by remember { mutableStateOf<OvertimeStatus?>(null) }
  var showRequestSheet by remember { mutableStateOf(false) }
  var requestError by remember { mutableStateOf<String?>(null) }
  var feedbackText by remember { mutableStateOf<String?>(null) }
  var decisionTarget by remember { mutableStateOf<Pair<OvertimeRequest, Boolean>?>(null) }

  val filteredList =
    remember(visibleRequests, selectedStatusFilter) {
      if (selectedStatusFilter == null) visibleRequests else visibleRequests.filter { it.status == selectedStatusFilter }
    }

  Scaffold(
    modifier = modifier.fillMaxSize().testTag("overtime_dashboard_screen"),
    containerColor = NexColors.Background,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = if (canManageRules) "Manajemen Lembur HR" else if (canApprove) "Lembur & Persetujuan Tim" else "Lembur Saya",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            Text(actor.companyName, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("overtime_back_button")) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = NexColors.Surface),
      )
    },
    floatingActionButton = {
      if (actor.employeeId != null) {
        FloatingActionButton(
          onClick = {
            requestError = null
            showRequestSheet = true
          },
          containerColor = NexColors.Primary,
          contentColor = Color.White,
          modifier = Modifier.testTag("overtime_fab_request"),
        ) {
          Icon(Icons.Rounded.Add, contentDescription = "Ajukan Lembur")
        }
      }
    },
  ) { innerPadding ->
    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      val tabs = listOf("Ringkasan", "Pengajuan (${visibleRequests.size})", "Aturan & Budget", "Payroll")
      Row(
        modifier =
          Modifier.fillMaxWidth()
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
            modifier = Modifier.heightIn(min = 48.dp).testTag("overtime_tab_$idx"),
          )
        }
      }

      feedbackText?.let { msg ->
        Surface(
          modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp),
          shape = RoundedCornerShape(10.dp),
          color = NexColors.PrimaryContainer,
        ) {
          Text(msg, style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark, modifier = Modifier.padding(10.dp))
        }
      }

      Crossfade(targetState = selectedTab, label = "overtime_tabs", modifier = Modifier.weight(1f)) { tab ->
        when (tab) {
          0 -> SummaryTab(summary = summary)
          1 ->
            RequestsTab(
              actor = actor,
              requests = filteredList,
              calculations = state.calculations,
              executions = state.executions,
              selectedStatus = selectedStatusFilter,
              onSelectStatus = { selectedStatusFilter = it },
              canApprove = canApprove,
              onApprove = { req -> decisionTarget = req to true },
              onReject = { req -> decisionTarget = req to false },
              onCancel = { req ->
                val res = onCancel(req.id, "Dibatalkan oleh pengguna.")
                feedbackText = if (res.isSuccess) "Pengajuan lembur dibatalkan." else res.exceptionOrNull()?.message
              },
            )
          2 -> RulesAndBudgetsTab(rules = state.rules.filter { it.tenantId == actor.tenantId }, budgets = summary.budgetUtilizations)
          else -> PayrollTab(refs = state.payrollReferences.filter { it.tenantId == actor.tenantId }, canExportPayroll = canExportPayroll)
        }
      }
    }
  }

  if (showRequestSheet) {
    OvertimeRequestSheet(
      errorMessage = requestError,
      onDismiss = { showRequestSheet = false },
      onSubmit = { draft ->
        val res = onSubmitDraft(draft)
        if (res.isSuccess) {
          showRequestSheet = false
          requestError = null
          feedbackText = "Pengajuan lembur berhasil dikirim."
          selectedTab = 1
        } else {
          requestError = res.exceptionOrNull()?.message ?: "Gagal mengirim pengajuan lembur."
        }
      },
    )
  }

  decisionTarget?.let { (req, approve) ->
    OvertimeDecisionDialog(
      request = req,
      isApprove = approve,
      onDismiss = { decisionTarget = null },
      onConfirm = { comment ->
        val res = onDecide(req.id, approve, req.version, comment)
        feedbackText =
          if (res.isSuccess) (if (approve) "Lembur disetujui." else "Lembur ditolak.")
          else res.exceptionOrNull()?.message
        decisionTarget = null
      },
    )
  }
}

@Composable
private fun SummaryTab(summary: OvertimeDashboardSummary) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("overtime_summary_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (summary.needsConfigurationCount > 0) {
      item {
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("overtime_needs_config_banner"),
          backgroundColor = NexColors.WarningContainer,
          borderColor = NexColors.WarningBorder,
          contentPadding = PaddingValues(12.dp),
        ) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = NexColors.Warning)
            Text(
              text = "${summary.needsConfigurationCount} pengajuan berstatus NEEDS CONFIGURATION. Aturan hukum/dasar upah harus diverifikasi sebelum masuk payroll.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextPrimary,
            )
          }
        }
      }
    }
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KpiCard("Total Jam", "${summary.totalHours.stripTrailingZeros().toPlainString()} j", Modifier.weight(1f))
        KpiCard("Menunggu", "${summary.pendingApprovals}", Modifier.weight(1f))
        KpiCard("Terverifikasi", "${summary.completedOrVerifiedCount}", Modifier.weight(1f))
      }
    }
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KpiCard("Estimasi", PayrollCalculationEngine.formatRupiah(summary.estimatedCompensationIdr), Modifier.weight(1f))
        KpiCard("Terverifikasi Rp", PayrollCalculationEngine.formatRupiah(summary.verifiedCompensationIdr), Modifier.weight(1f))
      }
    }
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Perbandingan Departemen", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          if (summary.hoursByDepartment.isEmpty()) {
            Text("Belum ada data jam lembur.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
          } else {
            summary.hoursByDepartment.forEach { (dept, hrs) ->
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(dept, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
                Text("${hrs.stripTrailingZeros().toPlainString()} jam", style = MaterialTheme.typography.labelLarge, color = NexColors.PrimaryDark)
              }
            }
          }
        }
      }
    }
    if (summary.budgetUtilizations.isNotEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Utilisasi Anggaran Lembur", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            summary.budgetUtilizations.forEach { bu ->
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text("${bu.scopeLabel} (${bu.periodMonth})", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
                  Text("${bu.utilizationPercent}%", style = MaterialTheme.typography.labelSmall, color = if (bu.isExceeded) NexColors.Error else if (bu.isAlertTriggered) NexColors.Warning else NexColors.Success)
                }
                LinearProgressIndicator(
                  progress = { (bu.utilizationPercent / 100f).coerceIn(0f, 1f) },
                  modifier = Modifier.fillMaxWidth(),
                  color = if (bu.isExceeded) NexColors.Error else if (bu.isAlertTriggered) NexColors.Warning else NexColors.Primary,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun KpiCard(title: String, value: String, modifier: Modifier = Modifier) {
  NexCard(modifier = modifier, contentPadding = PaddingValues(12.dp)) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(title, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

@Composable
private fun RequestsTab(
  actor: AttendanceActorContext,
  requests: List<OvertimeRequest>,
  calculations: Map<String, OvertimeCalculationResult>,
  executions: Map<String, OvertimeExecutionRecord>,
  selectedStatus: OvertimeStatus?,
  onSelectStatus: (OvertimeStatus?) -> Unit,
  canApprove: Boolean,
  onApprove: (OvertimeRequest) -> Unit,
  onReject: (OvertimeRequest) -> Unit,
  onCancel: (OvertimeRequest) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("overtime_requests_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        FilterChip(
          selected = selectedStatus == null,
          onClick = { onSelectStatus(null) },
          label = { Text("Semua") },
          modifier = Modifier.heightIn(min = 48.dp),
        )
        listOf(OvertimeStatus.PENDING_APPROVAL, OvertimeStatus.APPROVED, OvertimeStatus.VERIFIED, OvertimeStatus.REJECTED, OvertimeStatus.CANCELLED).forEach { st ->
          FilterChip(
            selected = selectedStatus == st,
            onClick = { onSelectStatus(st) },
            label = { Text(st.label) },
            modifier = Modifier.heightIn(min = 48.dp),
          )
        }
      }
    }
    if (requests.isEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("overtime_empty_card"), contentPadding = PaddingValues(16.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Schedule, contentDescription = null, tint = NexColors.TextMuted)
            Text("Belum ada pengajuan lembur yang sesuai filter.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
      }
    } else {
      items(requests, key = { it.id }) { req ->
        val calc = calculations[req.id]
        val exec = executions[req.id]
        val isSelf = req.employeeId == actor.employeeId || req.createdByUserId == actor.authUserId
        NexCard(modifier = Modifier.fillMaxWidth().testTag("overtime_request_card_${req.id}"), contentPadding = PaddingValues(14.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Column(modifier = Modifier.weight(1f)) {
                Text(req.employeeName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text("${req.workDateIso} • ${req.overtimeType.label}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
              NexStatusBadge(
                text = req.status.label,
                style =
                  when (req.status) {
                    OvertimeStatus.APPROVED, OvertimeStatus.VERIFIED -> NexBadgeStyle.Success
                    OvertimeStatus.REJECTED, OvertimeStatus.CANCELLED -> NexBadgeStyle.Error
                    OvertimeStatus.PENDING_APPROVAL, OvertimeStatus.PENDING_VERIFICATION -> NexBadgeStyle.Warning
                    else -> NexBadgeStyle.Info
                  },
              )
            }
            Text(req.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Text(
              text =
                "Diajukan: ${req.estimatedMinutes}m • Disetujui: ${req.approvedMinutes?.let { "${it}m" } ?: "-"} • Aktual: ${exec?.actualMinutes?.let { "${it}m" } ?: "-"} • Dibayar: ${exec?.payableMinutes?.let { "${it}m" } ?: "-"}",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.PrimaryDark,
            )
            calc?.let { CalculationBreakdownCard(it) }
            if (req.status in setOf(OvertimeStatus.SUBMITTED, OvertimeStatus.PENDING_APPROVAL)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canApprove && !isSelf) {
                  OutlinedButton(
                    onClick = { onReject(req) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("overtime_reject_${req.id}"),
                  ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" Tolak")
                  }
                  Button(
                    onClick = { onApprove(req) },
                    colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("overtime_approve_${req.id}"),
                  ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" Setujui")
                  }
                } else if (isSelf) {
                  OutlinedButton(
                    onClick = { onCancel(req) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("overtime_cancel_${req.id}"),
                  ) {
                    Text("Batalkan Pengajuan")
                  }
                }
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
private fun RulesAndBudgetsTab(rules: List<OvertimeCalculationRule>, budgets: List<OvertimeBudgetUtilization>) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("overtime_rules_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Text("Aturan Kalkulasi Lembur (${rules.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    }
    items(rules, key = { it.id }) { rule ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(rule.ruleName, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
            NexStatusBadge(
              text = rule.legalVerificationStatus.label,
              style = if (rule.legalVerificationStatus == OvertimeCalculationStatus.VERIFIED) NexBadgeStyle.Success else NexBadgeStyle.Warning,
            )
          }
          Text("${rule.legalBasis} • Berlaku sejak ${rule.effectiveDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          Text(
            "Batas hukum: ${rule.statutoryDailyMaxMinutes / 60}j/hari, ${rule.statutoryWeeklyMaxMinutes / 60}j/mgg • Batas internal: ${rule.companyDailyMaxMinutes?.let { "${it / 60}j/hari" } ?: "Tidak dibatasi"}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }
    }
    item {
      Spacer(modifier = Modifier.height(6.dp))
      Text("Kontrol Anggaran & Kuota (${budgets.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    }
    if (budgets.isEmpty()) {
      item { Text("Belum ada anggaran lembur yang dikonfigurasi.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted) }
    } else {
      items(budgets, key = { it.budgetId }) { b ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Text("${b.scopeLabel} • ${b.periodMonth} — ${b.usedHours}/${b.maxHoursQuota} jam (${b.utilizationPercent}%)", style = MaterialTheme.typography.bodySmall)
        }
      }
    }
  }
}

@Composable
private fun PayrollTab(refs: List<OvertimePayrollReference>, canExportPayroll: Boolean) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("overtime_payroll_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Surface(shape = RoundedCornerShape(10.dp), color = NexColors.SurfaceVariant, border = BorderStroke(1.dp, NexColors.Border)) {
        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Outlined.Shield, contentDescription = null, tint = NexColors.Primary)
          Text(
            text =
              if (canExportPayroll) "Hanya lembur berstatus VERIFIED dan kalkulasi terverifikasi yang dapat masuk ke Payroll."
              else "Tampilan referensi payroll lembur (read-only sesuai peran).",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }
    if (refs.isEmpty()) {
      item {
        Text("Belum ada item lembur yang diekspor ke periode payroll.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
      }
    } else {
      items(refs, key = { it.id }) { ref ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
              Text(ref.payrollPeriodName, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold))
              Text(PayrollCalculationEngine.formatRupiah(ref.verifiedCompensationIdr), style = MaterialTheme.typography.labelLarge, color = NexColors.PrimaryDark)
            }
            NexStatusBadge(text = ref.payrollStatus.label, style = NexBadgeStyle.Info)
          }
        }
      }
    }
  }
}

/**
 * Self-contained host wiring `OvertimeCoreEngine` directly inside `TenantAppShell`.
 */
@Composable
fun OvertimeHubHost(
  actor: AttendanceActorContext,
  onBack: () -> Unit,
) {
  val engine = remember { OvertimeCoreEngine() }
  var state by remember(actor.tenantId) {
    mutableStateOf(
      OvertimeDirectoryState(
        rules = OvertimeCalculationEngine.defaultVerifiedRules(actor.tenantId),
      ),
    )
  }
  val visible = remember(state, actor) { engine.listVisibleRequests(state, actor).getOrDefault(emptyList()) }
  val summary = remember(state, actor) { engine.buildDashboardSummary(state, actor) }

  OvertimeDashboardScreen(
    actor = actor,
    state = state,
    summary = summary,
    visibleRequests = visible,
    canApprove = engine.canApprove(actor),
    canManageRules = engine.canManageRulesOrBudgets(actor),
    canExportPayroll = engine.canExportPayroll(actor),
    onSubmitDraft = { draft ->
      val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("Asia/Jakarta") }
      val startMs = fmt.parse("${draft.workDateIso} %02d:%02d".format(draft.startHour, draft.startMinute))?.time ?: System.currentTimeMillis()
      var endMs = fmt.parse("${draft.workDateIso} %02d:%02d".format(draft.endHour, draft.endMinute))?.time ?: (startMs + 3_600_000L)
      if (endMs <= startMs) endMs += 86_400_000L
      engine
        .submitRequest(
          state = state,
          actor = actor,
          workDateIso = draft.workDateIso,
          plannedStartEpochMs = startMs,
          plannedEndEpochMs = endMs,
          overtimeType = draft.overtimeType,
          workdayType = draft.workdayType,
          workSystem = draft.workSystem,
          reason = draft.reason,
          projectCode = draft.projectCode,
          requiresGeofence = draft.requiresGeofence,
          baseWageEstimate = null, // Honest: requires live salary profile from Payroll
        )
        .map { (next, _) -> state = next }
    },
    onDecide = { requestId, approve, version, comment ->
      engine
        .decideRequest(state, actor, requestId, approve, version, comment)
        .map { (next, _) -> state = next }
    },
    onCancel = { requestId, reason ->
      engine.cancelRequest(state, actor, requestId, reason).map { state = it }
    },
    onBack = onBack,
  )
}
