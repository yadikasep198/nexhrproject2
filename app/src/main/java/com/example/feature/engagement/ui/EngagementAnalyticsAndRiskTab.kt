package com.example.feature.engagement.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.engagement.EngagementAnalyticsFilter
import com.example.feature.engagement.EngagementAnalyticsSummary
import com.example.feature.engagement.EngagementOptionItem
import com.example.feature.engagement.EngagementPermissions
import com.example.feature.engagement.EngagementRiskIndicator
import com.example.feature.engagement.EngagementRiskStatus
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EngagementAnalyticsAndRiskTab(
  analytics: EngagementAnalyticsSummary,
  risks: List<EngagementRiskIndicator>,
  permissions: EngagementPermissions,
  departments: List<EngagementOptionItem>,
  divisions: List<EngagementOptionItem>,
  branches: List<EngagementOptionItem>,
  activeFilter: EngagementAnalyticsFilter,
  onApplyFilter: (EngagementAnalyticsFilter) -> Unit,
  onClearFilters: () -> Unit,
  onReviewRisk: (EngagementRiskIndicator, EngagementRiskStatus) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("engagement_analytics_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    if (departments.isNotEmpty() || divisions.isNotEmpty() || branches.isNotEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("Filter Analitik", style = MaterialTheme.typography.titleSmall)
              if (activeFilter.hasActiveFilter) {
                TextButton(
                  onClick = onClearFilters,
                  modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_clear_filter_btn"),
                ) { Text("Reset") }
              }
            }
            if (departments.isNotEmpty()) {
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                departments.take(5).forEach { d ->
                  FilterChip(
                    selected = activeFilter.departmentId == d.id,
                    onClick = {
                      onApplyFilter(activeFilter.copy(departmentId = if (activeFilter.departmentId == d.id) null else d.id))
                    },
                    label = { Text(d.name) },
                    modifier = Modifier.heightIn(min = 48.dp),
                  )
                }
              }
            }
            if (branches.isNotEmpty()) {
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                branches.take(4).forEach { b ->
                  FilterChip(
                    selected = activeFilter.branchId == b.id,
                    onClick = {
                      onApplyFilter(activeFilter.copy(branchId = if (activeFilter.branchId == b.id) null else b.id))
                    },
                    label = { Text(b.name) },
                    modifier = Modifier.heightIn(min = 48.dp),
                  )
                }
              }
            }
          }
        }
      }
    }

    // k-anonymity suppression lock card
    if (analytics.suppressed) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("engagement_suppressed_card")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NexStatusBadge(text = "Privasi Kelompok Dilindungi", style = NexBadgeStyle.Warning)
            Text(
              analytics.privacyNotice.ifBlank {
                "Hasil disembunyikan karena jumlah responden (${analytics.respondentCount}) di bawah ambang minimal (${analytics.minAggregationThreshold})."
              },
              style = MaterialTheme.typography.bodyMedium,
            )
            Text(
              "Partisipasi saat ini: ${analytics.respondentCount} / ${analytics.activeEmployeeCount} karyawan (${formatPct(analytics.participationRatePct)}).",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else {
      // Three STRICTLY separate metric cards: Engagement, Satisfaction, and Standard eNPS
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small),
        ) {
          MetricCard(
            title = "Indeks Engagement",
            value = analytics.engagementScore?.let { formatPct(it) } ?: "—",
            subtitle = "Skala 0–100",
            modifier = Modifier.weight(1f).testTag("engagement_kpi_score"),
          )
          MetricCard(
            title = "Rata-rata Kepuasan",
            value = analytics.satisfactionAvg?.let { formatPct(it) } ?: "—",
            subtitle = "Terpisah dari eNPS",
            modifier = Modifier.weight(1f).testTag("engagement_kpi_satisfaction"),
          )
        }
      }
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small),
        ) {
          MetricCard(
            title = "eNPS Standar",
            value = analytics.enpsScore?.toString() ?: "—",
            subtitle = "Valid: ${analytics.enpsRespondentCount} respons",
            modifier = Modifier.weight(1f).testTag("engagement_kpi_enps"),
          )
          MetricCard(
            title = "Tingkat Partisipasi",
            value = formatPct(analytics.participationRatePct),
            subtitle = "${analytics.respondentCount}/${analytics.activeEmployeeCount} karyawan",
            modifier = Modifier.weight(1f).testTag("engagement_kpi_participation"),
          )
        }
      }

      item {
        EnpsBreakdownBar(analytics = analytics)
      }
    }

    if (permissions.canManageRisks) {
      item {
        Text("Indikator Risiko (Advisory)", style = MaterialTheme.typography.titleMedium)
      }
      if (risks.isEmpty()) {
        item {
          NexEmptyState(
            title = "Tidak Ada Risiko Aktif",
            message = "Sistem belum mendeteksi indikator risiko engagement di bawah ambang kebijakan tenant.",
          )
        }
      } else {
        items(risks, key = { it.id }) { risk ->
          NexCard(modifier = Modifier.fillMaxWidth().testTag("engagement_risk_card_${risk.id}")) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(risk.riskType, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                NexStatusBadge(
                  text = risk.status.label,
                  style = if (risk.status == EngagementRiskStatus.RESOLVED) NexBadgeStyle.Success else NexBadgeStyle.Warning,
                )
              }
              Text(risk.explanation, style = MaterialTheme.typography.bodyMedium)
              Text(
                "Nilai: ${formatNum(risk.metricValue)} | Ambang: ${formatNum(risk.thresholdValue)} • Tanpa tindakan otomatis",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (risk.status == EngagementRiskStatus.OPEN) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  OutlinedButton(
                    onClick = { onReviewRisk(risk, EngagementRiskStatus.ACKNOWLEDGED) },
                    modifier = Modifier.heightIn(min = 48.dp),
                  ) { Text("Akui") }
                  OutlinedButton(
                    onClick = { onReviewRisk(risk, EngagementRiskStatus.FALSE_POSITIVE) },
                    modifier = Modifier.heightIn(min = 48.dp),
                  ) { Text("False Positive") }
                  OutlinedButton(
                    onClick = { onReviewRisk(risk, EngagementRiskStatus.RESOLVED) },
                    modifier = Modifier.heightIn(min = 48.dp),
                  ) { Text("Selesai") }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun MetricCard(title: String, value: String, subtitle: String, modifier: Modifier = Modifier) {
  NexCard(modifier = modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(value, style = MaterialTheme.typography.headlineSmall)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun EnpsBreakdownBar(analytics: EngagementAnalyticsSummary) {
  val promoter = analytics.promoterPct ?: 0.0
  val passive = analytics.passivePct ?: 0.0
  val detractor = analytics.detractorPct ?: 0.0
  NexCard(modifier = Modifier.fillMaxWidth().testTag("engagement_enps_breakdown")) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("Distribusi eNPS (0–6 Detractor • 7–8 Passive • 9–10 Promoter)", style = MaterialTheme.typography.titleSmall)
      if (promoter + passive + detractor <= 0.0) {
        Text("Belum ada respons eNPS valid.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      } else {
        Row(
          modifier = Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp)),
        ) {
          if (detractor > 0) Box(Modifier.weight(detractor.toFloat()).fillMaxSize().background(MaterialTheme.colorScheme.error))
          if (passive > 0) Box(Modifier.weight(passive.toFloat()).fillMaxSize().background(MaterialTheme.colorScheme.secondary))
          if (promoter > 0) Box(Modifier.weight(promoter.toFloat()).fillMaxSize().background(MaterialTheme.colorScheme.primary))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("Detractor ${formatPct(detractor)}", style = MaterialTheme.typography.bodySmall)
          Text("Passive ${formatPct(passive)}", style = MaterialTheme.typography.bodySmall)
          Text("Promoter ${formatPct(promoter)}", style = MaterialTheme.typography.bodySmall)
        }
      }
      if (analytics.privacyNotice.isNotBlank()) {
        Text(
          analytics.privacyNotice,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

private fun formatPct(value: Double): String = String.format(Locale.US, "%.1f%%", value)
private fun formatNum(value: Double): String = String.format(Locale.US, "%.1f", value)
