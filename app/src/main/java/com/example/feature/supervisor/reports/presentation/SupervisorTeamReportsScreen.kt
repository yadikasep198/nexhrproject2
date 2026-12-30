package com.example.feature.supervisor.reports.presentation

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.supervisor.core.domain.SupervisorSecurityRules
import com.example.feature.supervisor.presentation.SupervisorUiState

@Composable
fun SupervisorTeamReportsScreen(
  state: SupervisorUiState,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  val report = state.reportSummary

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("team_reports_back_button")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column {
        Text("Laporan Operasional Tim", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text("Ringkasan non-finansial • Tanpa data gaji / payroll", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    if (report == null) {
      NexLoadingState(message = "Memuat laporan tim...")
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("team_reports_list"),
        contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        item {
          NexCard(contentPadding = PaddingValues(14.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column {
                Text("Periode: ${report.periodLabel}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text("Cakupan: ${report.scopeLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
              NexStatusBadge(if (report.isPreviewData) "Pratinjau" else "Live", NexBadgeStyle.Info)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text("Sumber: ${report.sourceLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }

        item {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ReportMetricCard("Tingkat Kehadiran", "${report.attendanceRatePercent}%", "Target tim >= 90%", Modifier.weight(1f))
            ReportMetricCard("Keterlambatan", "${report.totalLateEvents}x", "Periode berjalan", Modifier.weight(1f))
          }
        }
        item {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ReportMetricCard("Tidak Hadir", "${report.totalAbsenceEvents}", "Melewati batas check-in", Modifier.weight(1f))
            ReportMetricCard("Total Lembur", report.totalOvertimeHoursLabel, "Tanpa nominal rupiah", Modifier.weight(1f))
          }
        }
        item {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ReportMetricCard("Hari Cuti Terpakai", "${report.totalLeaveDaysUsed} hr", "Disetujui dalam tim", Modifier.weight(1f))
            ReportMetricCard("Shift Terjadwal", "${report.scheduledShiftCount}", "Termasuk lintas malam", Modifier.weight(1f))
          }
        }

        if (!SupervisorSecurityRules.canViewPayrollData(state.context)) {
          item {
            NexCard(
              backgroundColor = NexColors.SurfaceVariant,
              contentPadding = PaddingValues(12.dp),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.TextSecondary)
                Text(
                  text = "Data finansial, gaji pokok, slip gaji, NPWP, dan BPJS disembunyikan sesuai prinsip least privilege Supervisor. Ekspor server CSV/PDF menunggu koneksi Supabase live.",
                  style = MaterialTheme.typography.bodySmall,
                  color = NexColors.TextSecondary,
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
private fun ReportMetricCard(
  label: String,
  value: String,
  hint: String,
  modifier: Modifier = Modifier,
) {
  NexCard(modifier = modifier, contentPadding = PaddingValues(14.dp)) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
    Spacer(modifier = Modifier.height(4.dp))
    Text(value, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
    Text(hint, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
  }
}
