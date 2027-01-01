package com.example.feature.relations.ui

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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.relations.ErAnalyticsFilter
import com.example.feature.relations.ErAnalyticsSummary
import com.example.feature.relations.ErCaseItem
import com.example.feature.relations.ErOptionItem
import com.example.feature.relations.ErPolicyLinkItem
import com.example.feature.relations.ErRegulatoryRefItem
import com.example.feature.relations.ErSeverity

@Composable
internal fun RelationsRegulatoryTab(
  cases: List<ErCaseItem>,
  policyLinks: List<ErPolicyLinkItem>,
  regulatoryReferences: List<ErRegulatoryRefItem>,
) {
  val caseLookup = cases.associateBy { it.id }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("relations_regulatory_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          NexStatusBadge(text = "Bukan Nasihat Hukum", style = NexBadgeStyle.Warning)
          Text("Dokumentasi Regulasi & Referensi Kebijakan", style = MaterialTheme.typography.titleSmall)
          Text(
            "Menautkan kasus ke katalog regulasi yang sudah ada (regulatory_references), Peraturan Perusahaan, PKB, dan SOP internal. Keputusan hukum harus melibatkan penasihat hukum/HR resmi.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    item { Text("Tautan Kebijakan Kasus (${policyLinks.size})", style = MaterialTheme.typography.titleMedium) }
    if (policyLinks.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Tautan Kebijakan",
          message = "Tautkan pasal kebijakan atau referensi regulasi melalui menu kasus.",
        )
      }
    } else {
      items(policyLinks, key = { it.id }) { link ->
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(caseLookup[link.caseId]?.caseNumber ?: "Kasus", style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(text = link.sourceType.label, style = NexBadgeStyle.Info)
            }
            Text(link.referenceTitle, style = MaterialTheme.typography.titleSmall)
            if (link.clauseNote.isNotBlank()) Text(link.clauseNote, style = MaterialTheme.typography.bodySmall)
            if (link.sourceUrl.isNotBlank()) {
              Text(link.sourceUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
          }
        }
      }
    }

    item { Text("Katalog Regulasi Tersedia (${regulatoryReferences.size})", style = MaterialTheme.typography.titleMedium) }
    if (regulatoryReferences.isEmpty()) {
      item {
        NexEmptyState(
          title = "Katalog Regulasi Kosong",
          message = "Tambahkan referensi di modul Regulasi terlebih dahulu agar dapat ditautkan ke kasus.",
        )
      }
    } else {
      items(regulatoryReferences, key = { it.id }) { ref ->
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(ref.code, style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(text = "v${ref.version} • ${ref.sourceTier}", style = NexBadgeStyle.Neutral)
            }
            Text(ref.title, style = MaterialTheme.typography.titleSmall)
            Text(
              "Berlaku efektif: ${ref.effectiveDate}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RelationsAnalyticsTab(
  analytics: ErAnalyticsSummary,
  departments: List<ErOptionItem>,
  branches: List<ErOptionItem>,
  activeFilter: ErAnalyticsFilter,
  onApplyFilter: (ErAnalyticsFilter) -> Unit,
  onClearFilters: () -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("relations_analytics_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Filter Analitik Kasus", style = MaterialTheme.typography.titleSmall)
            if (activeFilter.hasActiveFilter) {
              TextButton(
                onClick = onClearFilters,
                modifier = Modifier.heightIn(min = 48.dp).testTag("relations_clear_filter_btn"),
              ) { Text("Reset") }
            }
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ErSeverity.entries.forEach { sev ->
              FilterChip(
                selected = activeFilter.severity == sev,
                onClick = { onApplyFilter(activeFilter.copy(severity = if (activeFilter.severity == sev) null else sev)) },
                label = { Text(sev.label) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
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

    if (analytics.suppressed) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("relations_suppressed_card")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NexStatusBadge(text = "Privasi Kelompok Dilindungi", style = NexBadgeStyle.Warning)
            Text(
              analytics.privacyNotice.ifBlank {
                "Analitik kelompok disembunyikan karena jumlah kasus di bawah ambang minimal (${analytics.minAggregationThreshold})."
              },
              style = MaterialTheme.typography.bodyMedium,
            )
            Text(
              "Ambang k-anonymity aktif: minimal ${analytics.minAggregationThreshold} kasus.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else {
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small)) {
          ErMetricCard("Total Kasus", analytics.totalCases.toString(), "Ambang min ${analytics.minAggregationThreshold}", Modifier.weight(1f).testTag("relations_kpi_total"))
          ErMetricCard("Kasus Aktif", analytics.openCases.toString(), "Sedang ditangani", Modifier.weight(1f).testTag("relations_kpi_open"))
        }
      }
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small)) {
          ErMetricCard("Selesai / Tutup", analytics.closedCases.toString(), "Telah ditutup", Modifier.weight(1f).testTag("relations_kpi_closed"))
          ErMetricCard("Melewati SLA", analytics.overdueCases.toString(), "Perlu eskalasi", Modifier.weight(1f).testTag("relations_kpi_overdue"))
        }
      }
      if (analytics.bySeverity.isNotEmpty()) {
        item {
          NexCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text("Distribusi Urgensi", style = MaterialTheme.typography.titleSmall)
              analytics.bySeverity.forEach { (k, v) ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text(k, style = MaterialTheme.typography.bodySmall)
                  Text("$v kasus", style = MaterialTheme.typography.labelMedium)
                }
              }
            }
          }
        }
      }
      if (analytics.byCategory.isNotEmpty()) {
        item {
          NexCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text("Distribusi Kategori", style = MaterialTheme.typography.titleSmall)
              analytics.byCategory.forEach { (k, v) ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text(k, style = MaterialTheme.typography.bodySmall)
                  Text("$v kasus", style = MaterialTheme.typography.labelMedium)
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
private fun ErMetricCard(title: String, value: String, subtitle: String, modifier: Modifier = Modifier) {
  NexCard(modifier = modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(value, style = MaterialTheme.typography.headlineSmall)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}
