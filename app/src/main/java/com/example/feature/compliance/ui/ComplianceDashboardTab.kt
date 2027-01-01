package com.example.feature.compliance.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.compliance.ComplianceAlertItem
import com.example.feature.compliance.ComplianceMetricsSummary
import com.example.feature.compliance.CompliancePermissions
import com.example.feature.compliance.ComplianceReportType
import com.example.feature.compliance.ComplianceTenantSettings
import com.example.feature.compliance.ScopeScoreItem
import com.example.feature.compliance.domain.ExportFormat
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComplianceDashboardTab(
  metrics: ComplianceMetricsSummary,
  settings: ComplianceTenantSettings,
  permissions: CompliancePermissions,
  alerts: List<ComplianceAlertItem>,
  onProcessAlertsClick: () -> Unit,
  onExportReportClick: (ComplianceReportType, ExportFormat) -> Unit,
) {
  var selectedReportType by remember { mutableStateOf(ComplianceReportType.OVERVIEW) }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("compliance_dashboard_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth().testTag("compliance_score_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Skor Kepatuhan Ketenagakerjaan", style = MaterialTheme.typography.titleMedium)
              Text(
                "Metodologi: ${settings.scoreMethodologyVersion} (Patuh / Total Kewajiban Berlaku)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            NexStatusBadge(
              text = String.format(Locale.US, "%.1f%%", metrics.complianceScorePct),
              style = when {
                metrics.complianceScorePct >= 85.0 -> NexBadgeStyle.Success
                metrics.complianceScorePct >= 60.0 -> NexBadgeStyle.Warning
                else -> NexBadgeStyle.Error
              },
            )
          }
          LinearProgressIndicator(
            progress = { (metrics.complianceScorePct.toFloat() / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
          )
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NexStatusBadge(text = "Total: ${metrics.totalObligations}", style = NexBadgeStyle.Info)
            NexStatusBadge(text = "Patuh: ${metrics.compliantCount}", style = NexBadgeStyle.Success)
            NexStatusBadge(text = "Tidak Patuh: ${metrics.nonCompliantCount}", style = NexBadgeStyle.Error)
            NexStatusBadge(text = "Terlambat: ${metrics.overdueCount}", style = NexBadgeStyle.Error)
            NexStatusBadge(text = "Jatuh Tempo <=30h: ${metrics.upcomingDeadlinesCount}", style = NexBadgeStyle.Warning)
            NexStatusBadge(text = "CAPA Terbuka: ${metrics.openCapaCount}", style = NexBadgeStyle.Warning)
          }
        }
      }
    }

    if (metrics.departmentScores.isNotEmpty() || metrics.branchScores.isNotEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("compliance_scope_breakdown_card")) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Kepatuhan per Departemen & Cabang", style = MaterialTheme.typography.titleSmall)
            if (metrics.departmentScores.isNotEmpty()) {
              Text("Departemen", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
              metrics.departmentScores.forEach { ScopeScoreRow(item = it) }
            }
            if (metrics.branchScores.isNotEmpty()) {
              Text("Cabang / Lokasi", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
              metrics.branchScores.forEach { ScopeScoreRow(item = it) }
            }
          }
        }
      }
    }

    if (permissions.canExportReports) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("compliance_export_card")) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Ekspor Laporan Tata Kelola (Server-Authorized)", style = MaterialTheme.typography.titleSmall)
            Text(
              "Data diambil langsung dari RPC otorisasi server sebelum dibuat ke berkas CSV atau PDF A4.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              ComplianceReportType.entries.forEach { rt ->
                FilterChip(
                  selected = selectedReportType == rt,
                  onClick = { selectedReportType = rt },
                  label = { Text(rt.label) },
                  modifier = Modifier.heightIn(min = 48.dp),
                )
              }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(
                onClick = { onExportReportClick(selectedReportType, ExportFormat.CSV) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_export_csv_btn"),
              ) { Text("Ekspor CSV") }
              OutlinedButton(
                onClick = { onExportReportClick(selectedReportType, ExportFormat.PDF) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_export_pdf_btn"),
              ) { Text("Ekspor PDF") }
            }
          }
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Peringatan Kepatuhan (${metrics.unreadAlertsCount} belum dibaca)", style = MaterialTheme.typography.titleSmall)
        if (permissions.isHrStaff) {
          OutlinedButton(
            onClick = onProcessAlertsClick,
            modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_process_alerts_btn"),
          ) { Text("Proses Peringatan") }
        }
      }
    }

    if (alerts.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Peringatan Aktif",
          message = "Pengingat jatuh tempo, CAPA terlambat, dan peninjauan regulasi akan tampil di sini.",
        )
      }
    } else {
      items(alerts, key = { it.id }) { alert ->
        val badgeStyle = when (alert.severity.uppercase()) {
          "CRITICAL", "HIGH" -> NexBadgeStyle.Error
          "MEDIUM" -> NexBadgeStyle.Warning
          else -> NexBadgeStyle.Info
        }
        NexCard(modifier = Modifier.fillMaxWidth().testTag("compliance_alert_${alert.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text(alert.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(text = alert.severity, style = badgeStyle)
            }
            Text(alert.message, style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    }
  }
}

@Composable
private fun ScopeScoreRow(item: ScopeScoreItem) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text("${item.scopeName} (${item.compliant}/${item.total})", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    NexStatusBadge(
      text = String.format(Locale.US, "%.1f%%", item.scorePct),
      style = if (item.scorePct >= 80.0) NexBadgeStyle.Success else NexBadgeStyle.Warning,
    )
  }
}
