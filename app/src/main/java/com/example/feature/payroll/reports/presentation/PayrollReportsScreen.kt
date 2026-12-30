package com.example.feature.payroll.reports.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollPermissions
import com.example.feature.payroll.presentation.PayrollUiState

private val reportTabs =
  listOf(
    NexTabItem("laporan", "Laporan"),
    NexTabItem("audit", "Audit"),
    NexTabItem("regulasi", "Regulasi ID"),
  )

@Composable
fun PayrollReportsScreen(
  state: PayrollUiState,
  initialTab: String = "laporan",
  onRequestExport: (String) -> Unit,
  onRefresh: () -> Unit,
  onOpenRegulatoryHub: (() -> Unit)? = null,
  onOpenExplainability: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
  val canExport = state.context.hasPermission(PayrollPermissions.REPORT_EXPORT)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Laporan, Audit & Regulasi", onRefreshClick = onRefresh)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
      NexTabRow(tabs = reportTabs, selectedTabId = selectedTab, onSelectTab = { selectedTab = it }, modifier = Modifier.testTag("payroll_report_tabs"))
    }
    Spacer(modifier = Modifier.height(6.dp))

    when (selectedTab) {
      "laporan" ->
        LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_reports_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          if (onOpenExplainability != null) {
            item {
              NexPrimaryButton(
                text = "Buka Payroll Explainability (Trace & Simulasi)",
                onClick = onOpenExplainability,
                modifier = Modifier.fillMaxWidth(),
                testTag = "pay_open_explainability_btn",
              )
            }
          }
          if (state.accountingLines.isNotEmpty()) {
            item {
              NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(14.dp)) {
                Text("Fondasi Jurnal Akuntansi Payroll (Export Only)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text("Bukan software akuntansi penuh — pemetaan debit/kredit biaya gaji & hutang pajak/BPJS.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                Spacer(modifier = Modifier.height(6.dp))
                state.accountingLines.forEach { l ->
                  Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${l.accountCode} ${l.accountName}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                    Text(
                      if (l.debit.signum() > 0) "D ${PayrollCalculationEngine.formatRupiah(l.debit)}" else "K ${PayrollCalculationEngine.formatRupiah(l.credit)}",
                      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                      color = NexColors.PrimaryDark,
                    )
                  }
                }
              }
            }
          }
          items(state.reports, key = { it.id }) { rep ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(rep.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text(rep.description, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
                NexStatusBadge(rep.category, NexBadgeStyle.Info)
              }
            }
          }
          item {
            NexCard(contentPadding = PaddingValues(14.dp)) {
              Text("Ekspor Server (CSV / XLSX / PDF)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              Spacer(modifier = Modifier.height(6.dp))
              if (canExport) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  NexOutlinedButton(text = "CSV", leadingIcon = Icons.Outlined.Download, onClick = { onRequestExport("CSV") }, modifier = Modifier.weight(1f))
                  NexOutlinedButton(text = "XLSX", leadingIcon = Icons.Outlined.Download, onClick = { onRequestExport("XLSX") }, modifier = Modifier.weight(1f))
                  NexOutlinedButton(text = "PDF", leadingIcon = Icons.Outlined.Download, onClick = { onRequestExport("PDF") }, modifier = Modifier.weight(1f))
                }
              } else {
                Text("Memerlukan izin payroll.report.export (tersedia pada Finance Manager).", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
              }
            }
          }
        }

      "audit" ->
        LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_audit_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          items(state.auditEntries, key = { it.id }) { a ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(a.action, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                NexStatusBadge(a.roleLabel, NexBadgeStyle.Neutral)
              }
              Text("${a.actorName} • ${a.targetObject} • ${a.timestampLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              Text(a.detail, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            }
          }
        }

      else ->
        LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_regulatory_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          item {
            NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
              Text("Inventaris regulasi payroll Indonesia (divergensi/perubahan wajib divalidasi konsultan pajak/hukum sebelum pelaporan resmi). Tanggal verifikasi: 2026-12-27.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
            }
          }
          if (onOpenRegulatoryHub != null) {
            item {
              NexPrimaryButton(
                text = "Buka Regulatory Intelligence (Payroll)",
                onClick = onOpenRegulatoryHub,
                modifier = Modifier.fillMaxWidth(),
                testTag = "pay_open_regulatory_hub_btn",
              )
            }
          }
          items(state.regulatoryEntries, key = { it.id }) { reg ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(reg.code, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text(reg.title, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
                NexStatusBadge(if (reg.isVerifiedForProduction) "Terverifikasi" else "Perlu Verifikasi", if (reg.isVerifiedForProduction) NexBadgeStyle.Success else NexBadgeStyle.Warning)
              }
              Text("${reg.sourceName} • v${reg.version} • Berlaku ${reg.effectiveDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              Text(reg.notes, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
          }
        }
    }
  }
}
