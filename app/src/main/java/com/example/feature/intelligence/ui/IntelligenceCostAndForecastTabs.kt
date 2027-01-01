package com.example.feature.intelligence.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.intelligence.IntelligenceDashboardSnapshot
import java.util.Locale

@Composable
fun IntelligenceCostTab(
  snapshot: IntelligenceDashboardSnapshot,
  canViewCost: Boolean,
) {
  val cost = snapshot.cost
  if (!canViewCost || !cost.costAccessGranted) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("intelligence_cost_restricted"),
      contentPadding = PaddingValues(NexSpacing.Large),
    ) {
      item {
        NexEmptyState(
          title = "Akses Biaya Tenaga Kerja Dibatasi",
          message = cost.restrictedNotice.ifBlank {
            "Data biaya tenaga kerja agregat hanya dapat diakses oleh Finance, Payroll, HR Manager, atau Tenant Owner/Admin."
          },
          actionText = null,
          onAction = null,
        )
      }
    }
    return
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("intelligence_cost_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          NexStatusBadge(text = "Agregat Terproteksi (Tanpa Slip Gaji Individu)", style = NexBadgeStyle.Info)
          Text(
            "Menampilkan agregasi payroll yang disetujui/dibayar (${cost.payrollRunsIncluded} siklus). Departemen <${snapshot.smallGroupMinSize} penerima disembunyikan otomatis.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Medium)) {
        IntelligenceKpiTile(
          label = "Total Biaya Bruto",
          value = formatIdr(cost.totalGrossSpend),
          subtitle = "Netto: ${formatIdr(cost.totalNetSpend)}",
          modifier = Modifier.weight(1f),
        )
        IntelligenceKpiTile(
          label = "Biaya / Karyawan",
          value = formatIdr(cost.costPerActiveEmployee),
          subtitle = "Termasuk BPJS pemberi kerja",
          accentColor = NexColors.Secondary,
          modifier = Modifier.weight(1f),
        )
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Rincian Biaya Agregat", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          IntelligenceMetricRow("Total BPJS Pemberi Kerja", formatIdr(cost.totalEmployerBpjs))
          IntelligenceMetricRow("Total Biaya Lembur", formatIdr(cost.totalOvertimeSpend))
          IntelligenceMetricRow("Rasio Lembur vs Bruto", formatPct(cost.overtimeCostRatioPct, cost.privacySuppressed))
        }
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Biaya Agregat per Departemen (>=${snapshot.smallGroupMinSize} Karyawan)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          IntelligenceHorizontalBars(
            items = cost.byDepartment.map { "${it.label} (${it.itemCount} org)" to it.totalSpend },
            valueFormatter = { formatIdr(it) },
            accentColor = NexColors.Secondary,
            emptyMessage = "Belum ada departemen yang memenuhi ambang privasi >=${snapshot.smallGroupMinSize} item payroll pada periode ini.",
          )
        }
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Tren Pengeluaran per Periode Payroll", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          IntelligenceHorizontalBars(
            items = cost.spendTrend.map { it.label to it.spend },
            valueFormatter = { formatIdr(it) },
            accentColor = NexColors.Primary,
            emptyMessage = "Belum ada siklus payroll disetujui pada rentang tanggal ini.",
          )
        }
      }
    }
  }
}

@Composable
fun IntelligenceForecastTab(
  snapshot: IntelligenceDashboardSnapshot,
  canRunForecast: Boolean,
  onRefreshSnapshots: () -> Unit,
  onOpenRunForecast: () -> Unit,
) {
  val fc = snapshot.forecasts
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("intelligence_forecast_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    if (canRunForecast) {
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small)) {
          OutlinedButton(
            onClick = onRefreshSnapshots,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("intelligence_sync_snapshots_btn"),
          ) {
            Text("Sinkron Snapshot")
          }
          Button(
            onClick = onOpenRunForecast,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("intelligence_run_forecast_btn"),
          ) {
            Text("Jalankan Proyeksi")
          }
        }
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Kesiapan Data Historis", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            NexStatusBadge(
              text = if (fc.hasSufficientHistory) "Siap (${fc.monthlyHistoryPoints} bln)" else "Data Belum Cukup (${fc.monthlyHistoryPoints}/${fc.minHistoryRequired} bln)",
              style = if (fc.hasSufficientHistory) NexBadgeStyle.Success else NexBadgeStyle.Warning,
            )
          }
          Text(
            if (fc.hasSufficientHistory) {
              "Tersedia ${fc.monthlyHistoryPoints} titik snapshot bulanan nyata. Proyeksi menggunakan regresi tren/moving average dengan rentang ketidakpastian +-1.28 SE."
            } else {
              "Histori bulanan belum mencukupi minimal ${fc.minHistoryRequired} titik snapshot bulanan. Sistem tidak akan mengarang angka proyeksi hingga histori cukup tersedia."
            },
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }

    if (fc.runs.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Eksekusi Proyeksi",
          message = "Sinkronkan snapshot bulanan lalu jalankan proyeksi untuk melihat tren jangka menengah beserta batas ketidakpastian.",
          actionText = if (canRunForecast) "Jalankan Proyeksi" else null,
          onAction = if (canRunForecast) onOpenRunForecast else null,
        )
      }
    } else {
      items(fc.runs, key = { it.id }) { run ->
        NexCard {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  "${run.metricCode.label} • ${run.horizonMonths} Bulan",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(run.method.label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
              NexStatusBadge(
                text = if (run.hasSufficientData) "Selesai" else "Data Tidak Cukup",
                style = if (run.hasSufficientData) NexBadgeStyle.Success else NexBadgeStyle.Warning,
              )
            }

            if (run.hasSufficientData && run.results.isNotEmpty()) {
              IntelligenceForecastBandChart(points = run.results)
              run.backtestMae?.let { mae ->
                IntelligenceMetricRow("Estimasi MAE Historis", String.format(Locale.US, "%.2f %s", mae, run.metricCode.unit))
              }
              val lastPt = run.results.last()
              IntelligenceMetricRow(
                "Proyeksi Bulan Terakhir (${lastPt.targetPeriodLabel})",
                String.format(Locale.US, "%.1f (%.1f – %.1f)", lastPt.predictedValue, lastPt.lowerBound, lastPt.upperBound),
                NexColors.Primary,
              )
            }

            if (run.assumptions.isNotEmpty()) {
              run.assumptions.forEach { ass ->
                Text(
                  "• ${if (ass.isManualEntry) "[Asumsi Manual] " else ""}${ass.assumptionText}",
                  style = MaterialTheme.typography.labelSmall,
                  color = NexColors.TextSecondary,
                )
              }
            }
            if (run.limitations.isNotBlank()) {
              Text(
                "Keterbatasan: ${run.limitations}",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.Warning,
              )
            }
          }
        }
      }
    }
  }
}
