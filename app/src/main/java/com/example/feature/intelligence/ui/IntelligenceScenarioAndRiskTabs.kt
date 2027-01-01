package com.example.feature.intelligence.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.feature.intelligence.InsightActionStatus
import com.example.feature.intelligence.IntelligenceDashboardSnapshot
import com.example.feature.intelligence.RiskInsightItem
import java.util.Locale

@Composable
fun IntelligenceScenarioTab(
  snapshot: IntelligenceDashboardSnapshot,
  canManageScenario: Boolean,
  canViewCost: Boolean,
  onOpenCreateScenario: () -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("intelligence_scenario_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          NexStatusBadge(text = "SIMULASI NON-PRODUKSI (TERISOLASI)", style = NexBadgeStyle.Info)
          Text(
            "Semua skenario what-if disimpan terpisah di tabel simulasi dan tidak pernah mengubah data karyawan aktif, jadwal kerja, maupun payroll produksi.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }

    if (canManageScenario) {
      item {
        Button(
          onClick = onOpenCreateScenario,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("intelligence_create_scenario_btn"),
        ) {
          Text("Buat Skenario Simulasi What-If")
        }
      }
    }

    if (snapshot.scenarios.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Skenario Simulasi",
          message = "Buat simulasi perubahan headcount, attrition, atau lembur untuk membandingkan dampaknya terhadap kapasitas dan estimasi biaya.",
          actionText = if (canManageScenario) "Buat Skenario" else null,
          onAction = if (canManageScenario) onOpenCreateScenario else null,
        )
      }
    } else {
      items(snapshot.scenarios, key = { it.id }) { sc ->
        val hcDelta = sc.projectedHeadcount - sc.baselineHeadcount
        NexCard {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Column(modifier = Modifier.weight(1f)) {
                Text(sc.scenarioName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("Periode: ${sc.planningPeriod}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
              NexStatusBadge(
                text = if (sc.isSimulationOnly) "Simulasi" else "Arsip",
                style = NexBadgeStyle.Neutral,
              )
            }
            IntelligenceMetricRow("Baseline Headcount", "${sc.baselineHeadcount} orang")
            IntelligenceMetricRow(
              "Proyeksi Headcount",
              "${sc.projectedHeadcount} orang (${if (hcDelta >= 0) "+$hcDelta" else "$hcDelta"})",
              valueColor = if (hcDelta >= 0) NexColors.Primary else NexColors.Warning,
            )
            if (canViewCost && sc.baselineMonthlyCost != null && sc.projectedMonthlyCost != null) {
              val costDelta = sc.projectedMonthlyCost - sc.baselineMonthlyCost
              IntelligenceMetricRow("Baseline Biaya Bulanan", formatIdr(sc.baselineMonthlyCost))
              IntelligenceMetricRow(
                "Proyeksi Biaya Bulanan",
                "${formatIdr(sc.projectedMonthlyCost)} (${if (costDelta >= 0) "+" else ""}${formatIdr(costDelta)})",
                valueColor = if (costDelta <= 0) NexColors.Primary else NexColors.Warning,
              )
            }
            if (sc.changes.isNotEmpty()) {
              sc.changes.forEach { ch ->
                val label = when (ch.changeType) {
                  "ADDITIONAL_HIRES" -> "Tambahan Rekrutmen"
                  "ATTRITION_DELTA_PCT" -> "Perubahan Attrition (%)"
                  "OVERTIME_REDUCTION_PCT" -> "Efisiensi Lembur (%)"
                  "COMPENSATION_CHANGE_PCT" -> "Penyesuaian Kompensasi (%)"
                  else -> ch.changeType
                }
                Text(
                  "• $label: ${String.format(Locale.US, "%.1f", ch.changeValue)}" +
                    if (ch.note.isNotBlank()) " — ${ch.note}" else "",
                  style = MaterialTheme.typography.labelSmall,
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
fun IntelligenceRiskTab(
  snapshot: IntelligenceDashboardSnapshot,
  canManageDecision: Boolean,
  onEvaluateRisks: () -> Unit,
  onSelectInsightAction: (RiskInsightItem) -> Unit,
) {
  var severityFilter by remember { mutableStateOf("ALL") }
  val filtered = remember(snapshot.insights, severityFilter) {
    if (severityFilter == "ALL") snapshot.insights
    else snapshot.insights.filter { it.severity.equals(severityFilter, ignoreCase = true) }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("intelligence_risk_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canManageDecision || snapshot.permissions.canViewCompany) {
          OutlinedButton(
            onClick = onEvaluateRisks,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("intelligence_evaluate_risks_btn"),
          ) {
            Text("Evaluasi Ulang Indikator Risiko Lintas Modul")
          }
        }
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          listOf("ALL" to "Semua", "CRITICAL" to "Kritis", "WARNING" to "Peringatan", "INFO" to "Info").forEach { (key, label) ->
            FilterChip(
              selected = severityFilter == key,
              onClick = { severityFilter = key },
              label = { Text(label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
      }
    }

    if (filtered.isEmpty()) {
      item {
        NexEmptyState(
          title = "Tidak Ada Temuan Risiko Aktif",
          message = "Seluruh indikator yang dipantau saat ini masih berada dalam ambang kebijakan atau belum dievaluasi.",
          actionText = if (canManageDecision) "Evaluasi Risiko" else null,
          onAction = if (canManageDecision) onEvaluateRisks else null,
        )
      }
    } else {
      items(filtered, key = { it.id }) { item ->
        val sevStyle = when (item.severity.uppercase()) {
          "CRITICAL" -> NexBadgeStyle.Error
          "WARNING" -> NexBadgeStyle.Warning
          else -> NexBadgeStyle.Info
        }
        val actStyle = when (item.actionStatus) {
          InsightActionStatus.RESOLVED -> NexBadgeStyle.Success
          InsightActionStatus.DISMISSED -> NexBadgeStyle.Neutral
          InsightActionStatus.ACTION_ASSIGNED, InsightActionStatus.IN_PROGRESS -> NexBadgeStyle.Info
          else -> NexBadgeStyle.Warning
        }
        NexCard {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              NexStatusBadge(text = "${item.severity} • ${item.sourceModule}", style = sevStyle)
              NexStatusBadge(text = item.actionStatus.label, style = actStyle)
            }
            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(item.explanation, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            IntelligenceMetricRow(
              "Metrik vs Ambang",
              "${item.metricValue?.let { String.format(Locale.US, "%.1f", it) } ?: "-"} ${item.unit} (Ambang: ${item.thresholdValue?.let { String.format(Locale.US, "%.1f", it) } ?: "-"} ${item.unit})",
            )
            Text("Sumber data: ${item.dataSource} (${item.periodStart} s/d ${item.periodEnd})", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            if (!item.assignedEmployeeName.isNullOrBlank()) {
              Text("PIC: ${item.assignedEmployeeName}${item.dueDate?.let { " • Tenggat: $it" } ?: ""}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
            }
            if (item.actionPlan.isNotBlank()) {
              Text("Rencana Tindak Lanjut: ${item.actionPlan}", style = MaterialTheme.typography.bodySmall)
            }
            if (item.followUpNote.isNotBlank()) {
              Text("Catatan Progres: ${item.followUpNote}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
            if (item.resolutionNote.isNotBlank()) {
              Text("Penyelesaian: ${item.resolutionNote}", style = MaterialTheme.typography.labelSmall, color = NexColors.Primary)
            }
            if (canManageDecision) {
              OutlinedButton(
                onClick = { onSelectInsightAction(item) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("intelligence_insight_action_btn_${item.insightCode}"),
              ) {
                Text("Tindak Lanjuti Keputusan")
              }
            }
          }
        }
      }
    }
  }
}
