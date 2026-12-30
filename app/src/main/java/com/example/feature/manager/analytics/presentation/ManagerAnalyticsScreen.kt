package com.example.feature.manager.analytics.presentation

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.manager.core.domain.ManagerAnalyticsRules
import com.example.feature.manager.presentation.ManagerUiState

private val periodOptions = listOf("Q4 2026 (Okt–Des)", "Q3 2026 (Jul–Sep)", "Tahun 2026")

@Composable
fun ManagerAnalyticsScreen(
  state: ManagerUiState,
  onSelectPeriod: (String) -> Unit,
  onTeamFilter: (String?) -> Unit,
  onBranchFilter: (String?) -> Unit,
  onOpenWorkforceIntelligence: () -> Unit,
  onRequestExport: (String) -> Unit,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val canExport = ManagerAnalyticsRules.canExportAnalytics(state.context)
  val dash = state.dashboard

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Analitik & Laporan", onRefreshClick = onRefresh)

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("manager_analytics_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Period, Team & Branch filters
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            periodOptions.forEach { period ->
              ChipFilter(period, state.selectedPeriod == period) { onSelectPeriod(period) }
            }
          }
          Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChipFilter("Semua Tim", state.analyticsTeamFilter == null) { onTeamFilter(null) }
            state.availableTeams.forEach { team ->
              ChipFilter(team, state.analyticsTeamFilter == team) { onTeamFilter(team) }
            }
            state.availableBranches.forEach { branch ->
              ChipFilter(branch, state.analyticsBranchFilter == branch) { onBranchFilter(branch) }
            }
          }
        }
      }

      item {
        NexOutlinedButton(
          text = "Buka Workforce Intelligence & Forecast",
          onClick = onOpenWorkforceIntelligence,
          modifier = Modifier.fillMaxWidth(),
          testTag = "open_workforce_from_analytics",
        )
      }

      // 8 Strategic Report Cards
      item {
        Text("Laporan Departemen (${state.selectedPeriod})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
      }

      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          ReportCard("Headcount", "${dash?.departmentSummary?.activeEmployees ?: 0}/${dash?.departmentSummary?.totalHeadcount ?: 0}", "Aktif / Total", Modifier.weight(1f))
          ReportCard("Attendance", dash?.kpis?.firstOrNull { it.id == "kpi_att" }?.valueLabel ?: "N/A", "Rate periode", Modifier.weight(1f))
        }
      }
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          ReportCard("Absence", "2 hari", "Tanpa keterangan", Modifier.weight(1f))
          ReportCard("Overtime", "22 jam", "Tanpa nominal gaji", Modifier.weight(1f))
        }
      }
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          ReportCard("Leave Util.", "64%", "Cuti terpakai", Modifier.weight(1f))
          ReportCard("Turnover", dash?.kpis?.firstOrNull { it.id == "kpi_turn" }?.valueLabel ?: "N/A", "Tingkat keluar", Modifier.weight(1f))
        }
      }
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          ReportCard("Performance", dash?.performanceOverview?.okrProgressPercent?.let { "$it%" } ?: "N/A", "Rata-rata OKR", Modifier.weight(1f))
          ReportCard("WF Capacity", dash?.workforceOverview?.capacityUtilizationPercent?.let { "$it%" } ?: "N/A", "Utilisasi", Modifier.weight(1f))
        }
      }

      // Export Section (honest server-export gate)
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Ekspor Laporan", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(if (canExport) "Izin Aktif" else "Dibatasi", if (canExport) NexBadgeStyle.Success else NexBadgeStyle.Neutral)
          }
          Spacer(modifier = Modifier.height(6.dp))
          if (canExport) {
            Text("Ekspor CSV / XLSX / PDF dijalankan di server Supabase (menunggu koneksi live) dan otomatis mengecualikan gaji/NIK/rekening.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              NexOutlinedButton(text = "CSV", leadingIcon = Icons.Outlined.Download, onClick = { onRequestExport("CSV") }, modifier = Modifier.weight(1f), testTag = "export_csv_button")
              NexOutlinedButton(text = "PDF", leadingIcon = Icons.Outlined.Download, onClick = { onRequestExport("PDF") }, modifier = Modifier.weight(1f), testTag = "export_pdf_button")
            }
          } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.TextSecondary)
              Text("Ekspor laporan memerlukan izin analytics.export.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ReportCard(title: String, value: String, subtitle: String, modifier: Modifier = Modifier) {
  NexCard(modifier = modifier, contentPadding = PaddingValues(14.dp)) {
    Text(title, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
    Spacer(modifier = Modifier.height(4.dp))
    Text(value, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
  }
}

@Composable
private fun ChipFilter(label: String, selected: Boolean, onClick: () -> Unit) {
  Surface(
    modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(NexRadius.Pill)).clickable(role = Role.Button, onClick = onClick),
    shape = RoundedCornerShape(NexRadius.Pill),
    color = if (selected) NexColors.PrimaryContainer else NexColors.Surface,
    border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
      color = if (selected) NexColors.PrimaryDark else NexColors.TextSecondary,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
      maxLines = 1,
    )
  }
}
