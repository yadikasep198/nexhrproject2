package com.example.feature.anomaly.presentation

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
import androidx.compose.material3.Switch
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
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexSnackbar
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.model.NexRole
import com.example.feature.anomaly.core.domain.*
import com.example.feature.copilot.core.domain.CopilotContext
import com.example.feature.copilot.core.domain.CopilotPageContext
import com.example.feature.copilot.presentation.CopilotHubScreen
import kotlin.math.roundToInt

@Composable
fun AnomalyHubScreen(
  context: AnomalyContext,
  onBack: () -> Unit,
  initialTab: String = "dashboard",
  viewModel: AnomalyViewModel = remember { AnomalyViewModel() },
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  var showCopilot by remember { mutableStateOf(false) }

  BackHandler {
    if (state.selectedFindingId != null) viewModel.selectFinding(null)
    else onBack()
  }

  LaunchedEffect(context.tenantId, context.actorEmployeeId, context.role) {
    viewModel.load(context)
  }

  val tabs =
    remember(context.role) {
      buildList {
        add(NexTabItem("dashboard", "Dashboard"))
        add(NexTabItem("inbox", "Inbox Anomali"))
        if (context.hasPermission(AnomalyPermissions.RULES_VIEW)) add(NexTabItem("aturan", "Aturan & Kualitas"))
        if (context.hasPermission(AnomalyPermissions.AUDIT_VIEW)) add(NexTabItem("audit", "Audit & Run"))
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
      NexTopBar(title = "Deteksi Anomali & Risiko", onRefreshClick = viewModel::refresh)
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(
          onClick = { if (state.selectedFindingId != null) viewModel.selectFinding(null) else onBack() },
          modifier = Modifier.testTag("anom_back_btn"),
        ) {
          Text(if (state.selectedFindingId != null) "<- Daftar Temuan" else "<- Kembali", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
        }
        NexStatusBadge(
          text = "${context.role.displayName} • ${if (state.bundle?.isAggregateOnlyView == true) "Agregat" else "Investigasi"}",
          style = NexBadgeStyle.Info,
        )
      }

      if (state.accessDeniedMessage != null || !context.canAccessModule) {
        NexCard(
          backgroundColor = NexColors.ErrorContainer,
          borderColor = NexColors.Error,
          modifier = Modifier.fillMaxWidth().padding(NexSpacing.ScreenPadding).testTag("anom_access_denied_card"),
          contentPadding = PaddingValues(16.dp),
        ) {
          Text("Akses Ditolak", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.Error)
          Text(
            state.accessDeniedMessage ?: "Peran ${context.role.displayName} tidak memiliki akses ke dashboard anomali dan investigasi internal.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextPrimary,
          )
        }
        return@Column
      }

      val selected = state.selectedFinding
      if (selected != null) {
        FindingInvestigationDetail(
          context = context,
          finding = selected,
          notes = state.bundle?.notesByFinding?.get(selected.id).orEmpty(),
          history = state.bundle?.historyByFinding?.get(selected.id).orEmpty(),
          viewModel = viewModel,
          onOpenCopilot = { showCopilot = true },
        )
        return@Column
      }

      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
        NexTabRow(tabs = tabs, selectedTabId = selectedTab, onSelectTab = { selectedTab = it }, modifier = Modifier.testTag("anom_tabs"))
      }
      Spacer(Modifier.height(6.dp))

      when (selectedTab) {
        "dashboard" -> AnomalyDashboardTab(context, state.bundle, viewModel) { showCopilot = true }
        "inbox" -> AnomalyInboxTab(state, viewModel)
        "aturan" -> RulesQualityTab(context, state.bundle, viewModel)
        else -> AuditAndRunsTab(state.bundle)
      }
    }
  }

  if (showCopilot) {
    CopilotHubScreen(
      context =
        CopilotContext(
          tenantId = context.tenantId,
          companyName = context.companyName,
          actorEmployeeId = context.actorEmployeeId,
          actorName = context.actorName,
          role = context.role,
          departmentId = context.departmentId,
          pageContext = CopilotPageContext.WORKFORCE,
        ),
      onBack = { showCopilot = false },
    )
  }
}

@Composable
private fun AnomalyDashboardTab(
  context: AnomalyContext,
  bundle: AnomalyHubBundle?,
  viewModel: AnomalyViewModel,
  onOpenCopilot: () -> Unit,
) {
  val sum = bundle?.summary
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("anom_dashboard_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
        Text("Prinsip Deteksi Non-Akusatif & UU PDP 27/2022", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
        Text(
          "Anomali adalah indikasi untuk verifikasi — BUKAN bukti kecurangan. Sistem memisahkan Severity (dampak), Risk Score (prioritas), dan Confidence (kepastian bukti), serta tidak mengambil keputusan otomatis.",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
      }
    }

    if (sum != null) {
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          MetricMiniCard("Total Temuan", "${sum.totalFindings}", Modifier.weight(1f))
          MetricMiniCard("Terbuka", "${sum.openFindings}", Modifier.weight(1f))
          MetricMiniCard("Tinggi/Kritis", "${sum.highOrCriticalFindings}", Modifier.weight(1f))
          MetricMiniCard("Kualitas Data", "${sum.dataQualityIssuesCount}", Modifier.weight(1f))
        }
      }

      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("anom_health_card"), contentPadding = PaddingValues(14.dp)) {
          Text("Kesehatan Engine & Kualitas Evaluasi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text("Run Terakhir: ${sum.latestRun.runId} (${sum.latestRun.durationMs} ms) • Duplikat Dilewati: ${sum.latestRun.duplicatesSkipped}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Text("Status ML: ${sum.latestRun.mlModelStatus}", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
          Text("False Positive Rate Terukur: ${"%.1f".format(sum.evaluationMetrics.measuredFalsePositiveRatePercent)}% (${sum.evaluationMetrics.falsePositiveCount}/${sum.evaluationMetrics.totalReviewedCount} ditinjau)", style = MaterialTheme.typography.labelSmall, color = NexColors.TextPrimary)
          Text("Precision / Recall: ${sum.evaluationMetrics.precisionStatusLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          if (context.canRunBatch) {
            Spacer(Modifier.height(6.dp))
            NexOutlinedButton("Jalankan Batch Incremental", viewModel::runBatchCheck, Modifier.fillMaxWidth(), testTag = "anom_run_batch_btn")
          }
          if (context.role != NexRole.SUPERVISOR) {
            Spacer(Modifier.height(6.dp))
            NexOutlinedButton("Tanya Penjelasan AI Copilot (09E)", onOpenCopilot, Modifier.fillMaxWidth(), testTag = "anom_open_copilot_btn")
          }
        }
      }

      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Distribusi per Kategori", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(Modifier.height(4.dp))
          sum.byCategory.forEach { (cat, count) ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(cat.label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              Text("$count", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AnomalyInboxTab(state: AnomalyUiState, viewModel: AnomalyViewModel) {
  val findings = state.bundle?.findings.orEmpty()
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("anom_inbox_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      OutlinedTextField(
        value = state.filter.query,
        onValueChange = viewModel::updateQuery,
        label = { Text("Cari temuan atau penjelasan...") },
        modifier = Modifier.fillMaxWidth().testTag("anom_search_input"),
      )
    }
    item {
      Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = state.filter.category == null, onClick = { viewModel.updateCategoryFilter(null) }, label = { Text("Semua") })
        AnomalyCategory.entries.forEach { cat ->
          FilterChip(
            selected = state.filter.category == cat,
            onClick = { viewModel.updateCategoryFilter(if (state.filter.category == cat) null else cat) },
            label = { Text(cat.label) },
          )
        }
      }
    }
    if (findings.isEmpty()) {
      item { NexEmptyState("Tidak Ada Temuan", "Belum ada anomali pada filter dan cakupan akses Anda.") }
    } else {
      items(findings, key = { it.id }) { f ->
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("anom_finding_${f.id}"),
          onClick = { viewModel.selectFinding(f.id) },
          contentPadding = PaddingValues(14.dp),
        ) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            NexStatusBadge(f.severity.label, severityBadgeStyle(f.severity))
            NexStatusBadge(f.status.label, if (f.status == InvestigationStatus.FALSE_POSITIVE || !f.status.isOpen) NexBadgeStyle.Neutral else NexBadgeStyle.Warning)
          }
          Spacer(Modifier.height(6.dp))
          Text(f.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text(f.explanation, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Spacer(Modifier.height(4.dp))
          Text(
            "Risk Score: ${f.riskScore}/100 • Confidence: ${(f.confidenceScore * 100).roundToInt()}% (${f.confidenceLevel.label}) • ${f.category.label}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.PrimaryDark,
          )
        }
      }
    }
  }
}

@Composable
private fun FindingInvestigationDetail(
  context: AnomalyContext,
  finding: AnomalyFinding,
  notes: List<InvestigationNote>,
  history: List<InvestigationStatusChange>,
  viewModel: AnomalyViewModel,
  onOpenCopilot: () -> Unit,
) {
  var reasonInput by remember { mutableStateOf("") }
  var noteInput by remember { mutableStateOf("") }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("anom_detail_card"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          NexStatusBadge("Severity: ${finding.severity.label}", severityBadgeStyle(finding.severity))
          NexStatusBadge(finding.status.label, NexBadgeStyle.Info)
        }
        Spacer(Modifier.height(6.dp))
        Text(finding.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("Risk Score (Prioritas): ${finding.riskScore}/100 • Confidence (Bukti): ${(finding.confidenceScore * 100).roundToInt()}% (${finding.confidenceLevel.label})", style = MaterialTheme.typography.labelMedium, color = NexColors.PrimaryDark)
        Spacer(Modifier.height(4.dp))
        Text(finding.explanation, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Text("Keterbatasan: ${finding.limitations}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        Text("Aturan: ${finding.ruleId} (${finding.ruleVersion}) • Metode: ${finding.detectionMethod.label}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        finding.riskFactorBreakdown.forEach { rf ->
          Text("• $rf", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        }
        Spacer(Modifier.height(6.dp))
        NexOutlinedButton("Jelaskan Anomali via AI Copilot", onOpenCopilot, Modifier.fillMaxWidth(), testTag = "anom_explain_copilot_btn")
      }
    }

    item {
      NexCard(modifier = Modifier.fillMaxWidth().testTag("anom_evidence_list"), contentPadding = PaddingValues(14.dp)) {
        Text("Referensi Bukti Immutabel (${finding.evidenceRefs.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        finding.evidenceRefs.forEach { ev ->
          Text("• [${ev.sourceTable}] ${ev.sourceRecordId} — ${ev.summary}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        }
      }
    }

    if (context.canManageInvestigations || context.hasPermission(AnomalyPermissions.FALSE_POSITIVE_MARK) || context.hasPermission(AnomalyPermissions.INVESTIGATION_ESCALATE)) {
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Tindakan Investigasi (Tercatat di Audit Trail)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          OutlinedTextField(
            value = reasonInput,
            onValueChange = { reasonInput = it },
            label = { Text("Alasan perubahan status / penugasan (min 5 karakter)") },
            modifier = Modifier.fillMaxWidth().testTag("anom_reason_input"),
          )
          Spacer(Modifier.height(6.dp))
          Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (context.canManageInvestigations) {
              NexOutlinedButton("Tugaskan Saya", { viewModel.assignFinding(finding.id, context.actorName, context.role, reasonInput) }, testTag = "anom_assign_btn")
              NexOutlinedButton("Tinjau", { viewModel.transitionStatus(finding.id, InvestigationStatus.UNDER_REVIEW, reasonInput) }, testTag = "anom_review_btn")
              NexPrimaryButton("Selesaikan", { viewModel.transitionStatus(finding.id, InvestigationStatus.RESOLVED, reasonInput) }, testTag = "anom_resolve_btn")
            }
            if (context.hasPermission(AnomalyPermissions.FALSE_POSITIVE_MARK)) {
              NexOutlinedButton("Tandai False Positive", { viewModel.transitionStatus(finding.id, InvestigationStatus.FALSE_POSITIVE, reasonInput) }, testTag = "anom_fp_btn")
            }
            if (context.hasPermission(AnomalyPermissions.INVESTIGATION_ESCALATE)) {
              NexOutlinedButton("Eskalasi", { viewModel.transitionStatus(finding.id, InvestigationStatus.ESCALATED, reasonInput) }, testTag = "anom_escalate_btn")
            }
          }
          if (context.canManageInvestigations) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
              value = noteInput,
              onValueChange = { noteInput = it },
              label = { Text("Catatan hasil pemeriksaan...") },
              modifier = Modifier.fillMaxWidth().testTag("anom_note_input"),
            )
            Spacer(Modifier.height(6.dp))
            NexOutlinedButton("Simpan Catatan", {
              viewModel.addNote(finding.id, noteInput)
              noteInput = ""
            }, Modifier.fillMaxWidth(), testTag = "anom_add_note_btn")
          }
        }
      }
    }

    item {
      NexCard(modifier = Modifier.fillMaxWidth().testTag("anom_timeline_list"), contentPadding = PaddingValues(14.dp)) {
        Text("Riwayat & Catatan Investigasi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        if (history.isEmpty() && notes.isEmpty()) {
          Text("Belum ada pembaruan status atau catatan pemeriksaan.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
        }
        history.forEach { h ->
          Text("• ${h.changedAtIso} | ${h.actorName} (${h.authorRoleName()}): ${h.fromStatus.label} -> ${h.toStatus.label} (${h.reason})", style = MaterialTheme.typography.labelSmall, color = NexColors.TextPrimary)
        }
        notes.forEach { n ->
          Text("• Catatan ${n.authorName}: ${n.body}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        }
      }
    }
  }
}

private fun InvestigationStatusChange.authorRoleName(): String = actorRole.displayName

@Composable
private fun RulesQualityTab(context: AnomalyContext, bundle: AnomalyHubBundle?, viewModel: AnomalyViewModel) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("anom_rules_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    items(bundle?.rules.orEmpty(), key = { it.ruleId }) { r ->
      NexCard(modifier = Modifier.fillMaxWidth().testTag("anom_rule_${r.ruleId}"), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${r.ruleId} • ${r.version} • Ambang: ${r.thresholdValue} ${r.thresholdUnit}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
          }
          Switch(
            checked = r.isEnabled,
            onCheckedChange = { if (context.canTuneRules) viewModel.toggleRule(r, "Penyesuaian aturan oleh ${context.actorName}") },
            enabled = context.canTuneRules,
            modifier = Modifier.testTag("anom_rule_switch_${r.ruleId}"),
          )
        }
        Text(r.description, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
  }
}

@Composable
private fun AuditAndRunsTab(bundle: AnomalyHubBundle?) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("anom_audit_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    items(bundle?.runs.orEmpty(), key = { it.runId }) { run ->
      NexCard(contentPadding = PaddingValues(12.dp)) {
        Text("Batch Run ${run.runId} • ${run.statusLabel}", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("Pack: ${run.rulePackVersion} • ${run.durationMs} ms • Event: ${run.eventsScanned} (Dup: ${run.duplicatesSkipped}, DQ Error: ${run.dataQualityFailures})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
    item { HorizontalDivider(color = NexColors.Border) }
    items(bundle?.auditLogs.orEmpty(), key = { it.id }) { a ->
      NexCard(contentPadding = PaddingValues(12.dp)) {
        Text("${a.action} • ${a.targetId}", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
        Text("${a.actorName} (${a.actorRole.displayName}) — ${a.detail}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
      }
    }
  }
}

@Composable
private fun MetricMiniCard(label: String, value: String, modifier: Modifier = Modifier) {
  NexCard(modifier = modifier, contentPadding = PaddingValues(10.dp)) {
    Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
    Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
  }
}

private fun severityBadgeStyle(sev: AnomalySeverity): NexBadgeStyle =
  when (sev) {
    AnomalySeverity.CRITICAL, AnomalySeverity.HIGH -> NexBadgeStyle.Error
    AnomalySeverity.MEDIUM -> NexBadgeStyle.Warning
    AnomalySeverity.LOW -> NexBadgeStyle.Info
    AnomalySeverity.INFORMATIONAL -> NexBadgeStyle.Neutral
  }
