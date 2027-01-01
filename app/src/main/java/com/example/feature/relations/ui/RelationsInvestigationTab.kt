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
import androidx.compose.material3.Button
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
import com.example.feature.relations.ErCaseItem
import com.example.feature.relations.ErEvidenceItem
import com.example.feature.relations.ErFindingItem
import com.example.feature.relations.ErInvestigationItem
import com.example.feature.relations.ErPermissions

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RelationsInvestigationTab(
  cases: List<ErCaseItem>,
  investigations: List<ErInvestigationItem>,
  findings: List<ErFindingItem>,
  evidenceItems: List<ErEvidenceItem>,
  permissions: ErPermissions,
  signedUrlTtlSeconds: Int,
  onCreateInvestigationClick: () -> Unit,
  onAddFindingClick: (ErInvestigationItem) -> Unit,
  onFinalizeFinding: (ErFindingItem) -> Unit,
  onReviseFindingClick: (ErFindingItem) -> Unit,
  onUploadEvidenceClick: () -> Unit,
  onRequestDownloadUrl: (ErEvidenceItem) -> Unit,
) {
  val caseLookup = cases.associateBy { it.id }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("relations_investigation_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Investigasi Internal & Bukti Privat", style = MaterialTheme.typography.titleSmall)
          Text(
            "Bukti disimpan di bucket privat (maks 10 MB, akses signed URL TTL $signedUrlTtlSeconds detik dan tercatat di audit log). Temuan final terkunci dan hanya dapat diubah melalui revisi baru.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (permissions.canInvestigate && cases.isNotEmpty()) {
              Button(
                onClick = onCreateInvestigationClick,
                modifier = Modifier.heightIn(min = 48.dp).testTag("relations_create_investigation_btn"),
              ) { Text("Buka Investigasi") }
            }
            if (cases.isNotEmpty()) {
              OutlinedButton(
                onClick = onUploadEvidenceClick,
                modifier = Modifier.heightIn(min = 48.dp).testTag("relations_upload_evidence_btn"),
              ) { Text("Siapkan Unggah Bukti") }
            }
          }
        }
      }
    }

    item { Text("Daftar Investigasi (${investigations.size})", style = MaterialTheme.typography.titleMedium) }
    if (investigations.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Investigasi",
          message = "Investigasi yang ditugaskan kepada Anda atau kasus terkait akan muncul di sini.",
        )
      }
    } else {
      items(investigations, key = { it.id }) { inv ->
        val relatedCase = caseLookup[inv.caseId]
        val invFindings = findings.filter { it.investigationId == inv.id }
        NexCard(modifier = Modifier.fillMaxWidth().testTag("relations_investigation_card_${inv.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(relatedCase?.caseNumber ?: "Kasus", style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(text = inv.status, style = NexBadgeStyle.Info)
            }
            Text("Ruang lingkup: ${inv.scope}", style = MaterialTheme.typography.titleSmall)
            Text(inv.allegationSummary, style = MaterialTheme.typography.bodyMedium)
            if (inv.conclusionSummary.isNotBlank()) {
              Text("Kesimpulan: ${inv.conclusionSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (permissions.canInvestigate) {
              OutlinedButton(
                onClick = { onAddFindingClick(inv) },
                modifier = Modifier.heightIn(min = 48.dp),
              ) { Text("Tambah Temuan") }
            }
            if (invFindings.isNotEmpty()) {
              Text("Temuan (${invFindings.size})", style = MaterialTheme.typography.labelMedium)
              invFindings.forEach { f ->
                FindingRow(
                  finding = f,
                  canInvestigate = permissions.canInvestigate,
                  onFinalize = { onFinalizeFinding(f) },
                  onRevise = { onReviseFindingClick(f) },
                )
              }
            }
          }
        }
      }
    }

    item { Text("Bukti Kasus Privat (${evidenceItems.size})", style = MaterialTheme.typography.titleMedium) }
    if (evidenceItems.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Bukti",
          message = "Lampiran bukti disimpan secara privat tanpa URL publik.",
        )
      }
    } else {
      items(evidenceItems, key = { it.id }) { ev ->
        NexCard(modifier = Modifier.fillMaxWidth().testTag("relations_evidence_card_${ev.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(ev.originalFilename, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(text = "v${ev.versionNo}", style = NexBadgeStyle.Neutral)
            }
            Text(
              "${ev.mimeType} • ${formatBytes(ev.fileSizeBytes)} • ${ev.category}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (ev.description.isNotBlank()) {
              Text(ev.description, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(
              onClick = { onRequestDownloadUrl(ev) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("relations_evidence_download_btn_${ev.id}"),
            ) { Text("Minta Signed URL (TTL ${signedUrlTtlSeconds}d)") }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FindingRow(
  finding: ErFindingItem,
  canInvestigate: Boolean,
  onFinalize: () -> Unit,
  onRevise: () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
      NexStatusBadge(text = "Rev ${finding.revisionNo}", style = NexBadgeStyle.Neutral)
      NexStatusBadge(text = finding.determinationStatus, style = NexBadgeStyle.Info)
      if (finding.isFinalized) {
        NexStatusBadge(text = "TERKUNCI (FINAL)", style = NexBadgeStyle.Success)
      }
    }
    Text(finding.findingSummary, style = MaterialTheme.typography.bodySmall)
    if (finding.revisionReason.isNotBlank()) {
      Text(
        "Alasan revisi: ${finding.revisionReason}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (canInvestigate) {
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!finding.isFinalized) {
          OutlinedButton(
            onClick = onFinalize,
            modifier = Modifier.heightIn(min = 48.dp).testTag("relations_finalize_finding_${finding.id}"),
          ) { Text("Finalisasi & Kunci") }
        } else {
          OutlinedButton(
            onClick = onRevise,
            modifier = Modifier.heightIn(min = 48.dp).testTag("relations_revise_finding_${finding.id}"),
          ) { Text("Buat Revisi") }
        }
      }
    }
  }
}

private fun formatBytes(bytes: Long): String = when {
  bytes >= 1_048_576L -> String.format(java.util.Locale.US, "%.2f MB", bytes / 1_048_576.0)
  bytes >= 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
  else -> "$bytes B"
}
