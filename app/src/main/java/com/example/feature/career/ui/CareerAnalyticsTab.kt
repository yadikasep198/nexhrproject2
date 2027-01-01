package com.example.feature.career.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.career.CareerAnalyticsFilter
import com.example.feature.career.CareerHubSnapshot
import com.example.feature.career.domain.CareerAnalyticsConsistencyReport
import java.util.Locale

@Composable
internal fun CareerAnalyticsTab(
  snapshot: CareerHubSnapshot,
  activeFilter: CareerAnalyticsFilter,
  consistencyReport: CareerAnalyticsConsistencyReport,
  canViewTalent: Boolean,
  canViewSuccession: Boolean,
  onApplyFilter: (CareerAnalyticsFilter) -> Unit,
  onClearFilters: () -> Unit,
) {
  val a = snapshot.analytics
  val uncoveredCount = consistencyReport.derivedCriticalWithoutSuccessors

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("career_analytics_tab_content"),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Filter Analitik", style = MaterialTheme.typography.titleSmall)
            if (activeFilter.isActive) {
              OutlinedButton(
                onClick = onClearFilters,
                modifier = Modifier.heightIn(min = 48.dp).testTag("career_analytics_reset_filter_btn"),
              ) { Text("Reset") }
            }
          }

          if (snapshot.departments.isNotEmpty()) {
            Text("Departemen", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(
                selected = activeFilter.departmentId == null,
                onClick = { onApplyFilter(activeFilter.copy(departmentId = null)) },
                label = { Text("Semua") },
                modifier = Modifier.heightIn(min = 48.dp),
              )
              snapshot.departments.forEach { d ->
                FilterChip(
                  selected = activeFilter.departmentId == d.id,
                  onClick = { onApplyFilter(activeFilter.copy(departmentId = d.id)) },
                  label = { Text(d.name) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("career_filter_dept_${d.id}"),
                )
              }
            }
          }

          if (snapshot.divisions.isNotEmpty()) {
            Text("Divisi", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(
                selected = activeFilter.divisionId == null,
                onClick = { onApplyFilter(activeFilter.copy(divisionId = null)) },
                label = { Text("Semua") },
                modifier = Modifier.heightIn(min = 48.dp),
              )
              snapshot.divisions.forEach { dv ->
                FilterChip(
                  selected = activeFilter.divisionId == dv.id,
                  onClick = { onApplyFilter(activeFilter.copy(divisionId = dv.id)) },
                  label = { Text(dv.name) },
                  modifier = Modifier.heightIn(min = 48.dp),
                )
              }
            }
          }

          if (snapshot.branches.isNotEmpty()) {
            Text("Cabang", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(
                selected = activeFilter.branchId == null,
                onClick = { onApplyFilter(activeFilter.copy(branchId = null)) },
                label = { Text("Semua") },
                modifier = Modifier.heightIn(min = 48.dp),
              )
              snapshot.branches.forEach { br ->
                FilterChip(
                  selected = activeFilter.branchId == br.id,
                  onClick = { onApplyFilter(activeFilter.copy(branchId = br.id)) },
                  label = { Text(br.name) },
                  modifier = Modifier.heightIn(min = 48.dp),
                )
              }
            }
          }

          if (snapshot.positions.isNotEmpty()) {
            Text("Posisi", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(
                selected = activeFilter.positionId == null,
                onClick = { onApplyFilter(activeFilter.copy(positionId = null)) },
                label = { Text("Semua") },
                modifier = Modifier.heightIn(min = 48.dp),
              )
              snapshot.positions.forEach { pos ->
                FilterChip(
                  selected = activeFilter.positionId == pos.id,
                  onClick = { onApplyFilter(activeFilter.copy(positionId = pos.id)) },
                  label = { Text(pos.title) },
                  modifier = Modifier.heightIn(min = 48.dp),
                )
              }
            }
          }

          if (consistencyReport.availableHorizonPeriods.isNotEmpty()) {
            Text("Periode Suksesi", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(
                selected = activeFilter.periodLabel == null,
                onClick = { onApplyFilter(activeFilter.copy(periodLabel = null)) },
                label = { Text("Semua") },
                modifier = Modifier.heightIn(min = 48.dp),
              )
              consistencyReport.availableHorizonPeriods.forEach { per ->
                FilterChip(
                  selected = activeFilter.periodLabel == per,
                  onClick = { onApplyFilter(activeFilter.copy(periodLabel = per)) },
                  label = { Text(per) },
                  modifier = Modifier.heightIn(min = 48.dp),
                )
              }
            }
          }
        }
      }
    }

    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Metrik Karier & Suksesi", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              NexStatusBadge(text = a.dataKind, style = NexBadgeStyle.Info)
              NexStatusBadge(
                text = if (consistencyReport.isConsistent) "Konsisten" else "Perlu Cek",
                style = if (consistencyReport.isConsistent) NexBadgeStyle.Success else NexBadgeStyle.Warning,
                modifier = Modifier.testTag("career_analytics_consistency_badge"),
              )
            }
          }
          Text(
            String.format(
              Locale("id", "ID"),
              "Cakupan Posisi Kritis: %.1f%% (%d dari %d)\nTanpa Penerus: %d posisi\nJalur Aktif: %d | Progres Karier: %d | Peluang Mobilitas: %d\nTerhubung 03G Kinerja: %d | Terhubung 03H L&D: %d",
              a.successionCoveragePct, a.criticalPositionsCovered, a.criticalPositionsTotal,
              uncoveredCount, a.activeCareerPaths, a.activeProgressions, a.openOpportunities,
              a.perf03gLinkedCount, a.lnd03hLinkedCount,
            ),
            style = MaterialTheme.typography.bodyMedium,
          )
          if (!consistencyReport.isConsistent) {
            Surface(color = NexColors.WarningContainer, modifier = Modifier.fillMaxWidth()) {
              Text(
                consistencyReport.mismatches.joinToString("\n"),
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.Warning,
                modifier = Modifier.padding(8.dp),
              )
            }
          }
        }
      }
    }

    item {
      DistributionBreakdownCard(
        title = "Distribusi Kesiapan Promosi",
        distribution = a.readinessDistribution,
        emptyText = "Belum ada evaluasi kesiapan promosi pada filter ini.",
        tag = "career_dist_readiness",
      )
    }

    item {
      DistributionBreakdownCard(
        title = "Distribusi Jalur Karier",
        distribution = a.careerTrackDistribution,
        emptyText = "Belum ada jalur karier aktif pada filter ini.",
        tag = "career_dist_track",
      )
    }

    item {
      DistributionBreakdownCard(
        title = "Status Mobilitas Internal",
        distribution = a.mobilityStatusDistribution,
        emptyText = "Belum ada lamaran mobilitas internal pada filter ini.",
        tag = "career_dist_mobility",
      )
    }

    if (canViewTalent) {
      item {
        DistributionBreakdownCard(
          title = "Distribusi Talent Pool (Konfidensial)",
          distribution = a.talentPoolDistribution,
          emptyText = "Belum ada keanggotaan talent pool pada filter ini.",
          tag = "career_dist_talent",
        )
      }
    }

    if (canViewSuccession) {
      item {
        DistributionBreakdownCard(
          title = "Distribusi Kesiapan Penerus (Konfidensial)",
          distribution = a.successorReadinessDistribution,
          emptyText = "Belum ada kandidat penerus pada filter ini.",
          tag = "career_dist_successor",
        )
      }
    }

    if (canViewSuccession) {
      item {
        Text("Aksi Pengembangan Suksesi (${snapshot.successionDevActions.size})", style = MaterialTheme.typography.titleSmall)
      }
      if (snapshot.successionDevActions.isEmpty()) {
        item {
          NexEmptyState(title = "Belum Ada Aksi Suksesi", message = "Tambahkan aksi pengembangan terhubung ke L&D 03H dari tab Suksesi.")
        }
      } else {
        items(snapshot.successionDevActions, key = { it.id }) { act ->
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Column(modifier = Modifier.weight(1f)) {
                Text("${act.actionType} • ${act.title}", style = MaterialTheme.typography.titleSmall)
                Text("Status L&D 03H: ${act.lndIntegrationStatus}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
              NexStatusBadge(text = act.status, style = if (act.lndIntegrationStatus == "LINKED_03H") NexBadgeStyle.Success else NexBadgeStyle.Warning)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun DistributionBreakdownCard(
  title: String,
  distribution: Map<String, Int>,
  emptyText: String,
  tag: String,
) {
  val total = distribution.values.sum().coerceAtLeast(1)
  NexCard(modifier = Modifier.fillMaxWidth().testTag(tag), contentPadding = PaddingValues(12.dp)) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      if (distribution.isEmpty()) {
        Text(emptyText, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      } else {
        distribution.entries.sortedByDescending { it.value }.forEach { (key, count) ->
          val ratio = (count.toFloat() / total.toFloat()).coerceIn(0f, 1f)
          Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(key, style = MaterialTheme.typography.bodySmall)
              Text("$count", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
            LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
          }
        }
      }
    }
  }
}
