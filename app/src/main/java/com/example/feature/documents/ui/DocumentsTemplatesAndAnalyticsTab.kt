package com.example.feature.documents.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import com.example.feature.documents.DocRegulatoryRefItem
import com.example.feature.documents.DocumentTemplateItem
import com.example.feature.documents.DocumentsAnalyticsSummary
import com.example.feature.documents.RetentionPolicyItem

@Composable
internal fun DocumentsTemplatesRetentionTab(
  templates: List<DocumentTemplateItem>,
  retentionPolicies: List<RetentionPolicyItem>,
  regulatoryReferences: List<DocRegulatoryRefItem>,
  onGenerateClick: (DocumentTemplateItem) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("documents_templates_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          NexStatusBadge(text = "UU No. 27/2022 PDP • Draf Non-Legal", style = NexBadgeStyle.Warning)
          Text("Template Dokumen & Retensi", style = MaterialTheme.typography.titleSmall)
          Text(
            "Dokumen dari template selalu berstatus DRAFT hingga disetujui. Penghapusan diblokir jika Legal Hold aktif.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    item { Text("Template Dokumen (${templates.size})", style = MaterialTheme.typography.titleMedium) }
    if (templates.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Template",
          message = "Template dokumen kepegawaian tenant akan muncul di sini.",
        )
      }
    } else {
      items(templates, key = { it.id }) { tpl ->
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("${tpl.docType} • v${tpl.versionNumber}", style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(
                text = if (tpl.isLegallyApproved) "Ditinjau Hukum" else "Perlu Tinjauan",
                style = if (tpl.isLegallyApproved) NexBadgeStyle.Success else NexBadgeStyle.Warning,
              )
            }
            Text(tpl.title, style = MaterialTheme.typography.titleSmall)
            if (tpl.legalReviewNote.isNotBlank()) {
              Text(tpl.legalReviewNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(
              onClick = { onGenerateClick(tpl) },
              modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Buat Draf dari Template") }
          }
        }
      }
    }

    item { Text("Kebijakan Retensi (${retentionPolicies.size})", style = MaterialTheme.typography.titleMedium) }
    if (retentionPolicies.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Kebijakan Retensi",
          message = "Tambahkan kebijakan retensi pada modul Tata Kelola Tenant.",
        )
      }
    } else {
      items(retentionPolicies, key = { it.id }) { rp ->
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text(rp.dataCategory, style = MaterialTheme.typography.titleSmall)
              if (rp.hasLegalHold) NexStatusBadge(text = "LEGAL HOLD", style = NexBadgeStyle.Warning)
            }
            Text("${rp.retentionMonths} bulan • ${rp.strategy}", style = MaterialTheme.typography.bodySmall)
            Text("Dasar: ${rp.legalBasis}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
    }

    item { Text("Referensi Regulasi Ketenagakerjaan (${regulatoryReferences.size})", style = MaterialTheme.typography.titleMedium) }
    items(regulatoryReferences, key = { it.id }) { ref ->
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text("${ref.code} (v${ref.version})", style = MaterialTheme.typography.labelMedium)
          Text(ref.title, style = MaterialTheme.typography.bodySmall)
        }
      }
    }
  }
}

@Composable
internal fun DocumentsAnalyticsTab(analytics: DocumentsAnalyticsSummary) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("documents_analytics_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item { Text("Ringkasan Dokumen", style = MaterialTheme.typography.titleMedium) }
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small)) {
        DocKpiCard("Total Dokumen", analytics.totalDocuments.toString(), Modifier.weight(1f).testTag("doc_kpi_total"))
        DocKpiCard("Terverifikasi", analytics.verifiedDocuments.toString(), Modifier.weight(1f).testTag("doc_kpi_verified"))
      }
    }
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small)) {
        DocKpiCard("Menunggu Verifikasi", analytics.pendingVerification.toString(), Modifier.weight(1f))
        DocKpiCard("Ditolak / Revisi", analytics.rejectedDocuments.toString(), Modifier.weight(1f))
      }
    }
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small)) {
        DocKpiCard("Segera Kedaluwarsa", analytics.expiringDocuments.toString(), Modifier.weight(1f))
        DocKpiCard("Kedaluwarsa", analytics.expiredDocuments.toString(), Modifier.weight(1f))
      }
    }
    item { Text("Ringkasan Kontrak Kerja", style = MaterialTheme.typography.titleMedium) }
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small)) {
        DocKpiCard("Kontrak Aktif", analytics.activeContracts.toString(), Modifier.weight(1f).testTag("contract_kpi_active"))
        DocKpiCard("PKWT Aktif", analytics.activePkwt.toString(), Modifier.weight(1f).testTag("contract_kpi_pkwt"))
      }
    }
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small)) {
        DocKpiCard("PKWTT Aktif", analytics.activePkwtt.toString(), Modifier.weight(1f).testTag("contract_kpi_pkwtt"))
        DocKpiCard("Segera Berakhir", analytics.expiringContracts.toString(), Modifier.weight(1f))
      }
    }
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small)) {
        DocKpiCard("Menunggu Approval", analytics.awaitingApprovalContracts.toString(), Modifier.weight(1f))
        DocKpiCard("Menunggu TTD", analytics.awaitingSignatureContracts.toString(), Modifier.weight(1f))
      }
    }
  }
}

@Composable
private fun DocKpiCard(title: String, value: String, modifier: Modifier = Modifier) {
  NexCard(modifier = modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(value, style = MaterialTheme.typography.headlineSmall)
    }
  }
}
