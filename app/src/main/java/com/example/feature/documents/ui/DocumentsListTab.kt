package com.example.feature.documents.ui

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.example.feature.documents.DocVerificationStatus
import com.example.feature.documents.DocumentPermissions
import com.example.feature.documents.DocumentsFilter
import com.example.feature.documents.EmployeeDocumentItem
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentsListTab(
  documents: List<EmployeeDocumentItem>,
  permissions: DocumentPermissions,
  activeFilter: DocumentsFilter,
  signedUrlTtlSeconds: Int,
  onApplyFilter: (DocumentsFilter) -> Unit,
  onUploadNewClick: () -> Unit,
  onNewVersionClick: (EmployeeDocumentItem) -> Unit,
  onDownloadClick: (EmployeeDocumentItem) -> Unit,
  onVerifyClick: (EmployeeDocumentItem) -> Unit,
  onRetentionClick: (EmployeeDocumentItem) -> Unit,
  onProcessRemindersClick: () -> Unit,
) {
  var searchText by remember(activeFilter.searchQuery) { mutableStateOf(activeFilter.searchQuery) }
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("documents_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Brankas Dokumen Karyawan", style = MaterialTheme.typography.titleSmall)
          Text(
            "Bucket privat (maks 10 MB, signed URL TTL $signedUrlTtlSeconds detik). Mengganti dokumen terverifikasi membuat versi baru berstatus Menunggu.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
              value = searchText,
              onValueChange = { searchText = it },
              label = { Text("Cari judul / nomor / kategori") },
              singleLine = true,
              modifier = Modifier.weight(1f).testTag("documents_search_input"),
            )
            OutlinedButton(
              onClick = { onApplyFilter(activeFilter.copy(searchQuery = searchText)) },
              modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Cari") }
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("" to "Semua", "PENDING" to "Menunggu", "VERIFIED" to "Terverifikasi", "REJECTED" to "Ditolak", "EXPIRED" to "Kedaluwarsa").forEach { (code, lbl) ->
              FilterChip(
                selected = activeFilter.statusFilter == code,
                onClick = { onApplyFilter(activeFilter.copy(statusFilter = code)) },
                label = { Text(lbl) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = onUploadNewClick,
              modifier = Modifier.heightIn(min = 48.dp).testTag("documents_upload_btn"),
            ) { Text("Unggah Dokumen") }
            if (permissions.isHrAdmin) {
              OutlinedButton(
                onClick = onProcessRemindersClick,
                modifier = Modifier.heightIn(min = 48.dp).testTag("documents_process_reminders_btn"),
              ) { Text("Proses Pengingat") }
            }
          }
        }
      }
    }

    if (documents.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Dokumen",
          message = "Dokumen pribadi atau kebijakan perusahaan yang diizinkan akan tampil di sini.",
        )
      }
    } else {
      items(documents, key = { it.id }) { doc ->
        val verStyle = when (doc.verificationStatus) {
          DocVerificationStatus.VERIFIED -> NexBadgeStyle.Success
          DocVerificationStatus.REJECTED, DocVerificationStatus.EXPIRED -> NexBadgeStyle.Error
          DocVerificationStatus.PENDING, DocVerificationStatus.UNDER_REVIEW, DocVerificationStatus.REQUIRES_REVISION -> NexBadgeStyle.Warning
          DocVerificationStatus.ARCHIVED -> NexBadgeStyle.Neutral
        }
        NexCard(modifier = Modifier.fillMaxWidth().testTag("documents_card_${doc.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text(doc.categoryName.ifBlank { "Dokumen HR" }, style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(text = doc.verificationStatus.label, style = verStyle)
            }
            Text(doc.title, style = MaterialTheme.typography.titleMedium)
            if (doc.description.isNotBlank()) Text(doc.description, style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              NexStatusBadge(text = "v${doc.currentVersionNo}", style = NexBadgeStyle.Info)
              if (doc.legalHold) NexStatusBadge(text = "LEGAL HOLD", style = NexBadgeStyle.Warning)
              if (!doc.expiryDate.isNullOrBlank()) NexStatusBadge(text = "Berlaku s/d ${doc.expiryDate}", style = NexBadgeStyle.Neutral)
              if (doc.status == "ARCHIVED") NexStatusBadge(text = "DIARSIPKAN", style = NexBadgeStyle.Neutral)
            }
            Text(
              "${doc.originalFilename.ifBlank { doc.mimeType }} • ${formatDocBytes(doc.fileSizeBytes)}${if (doc.documentNumber.isNotBlank()) " • No: ${doc.documentNumber}" else ""}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              OutlinedButton(
                onClick = { onDownloadClick(doc) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("documents_download_btn_${doc.id}"),
              ) { Text("Unduh (${signedUrlTtlSeconds}d)") }
              OutlinedButton(
                onClick = { onNewVersionClick(doc) },
                modifier = Modifier.heightIn(min = 48.dp),
              ) { Text("Versi Baru") }
              if (permissions.canVerifyDocs) {
                OutlinedButton(
                  onClick = { onVerifyClick(doc) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("documents_verify_btn_${doc.id}"),
                ) { Text("Verifikasi") }
              }
              if (permissions.canManageRetention) {
                OutlinedButton(
                  onClick = { onRetentionClick(doc) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Retensi / Hold") }
              }
            }
          }
        }
      }
    }
  }
}

private fun formatDocBytes(bytes: Long): String = when {
  bytes >= 1_048_576L -> String.format(Locale.US, "%.2f MB", bytes / 1_048_576.0)
  bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
  else -> "$bytes B"
}
