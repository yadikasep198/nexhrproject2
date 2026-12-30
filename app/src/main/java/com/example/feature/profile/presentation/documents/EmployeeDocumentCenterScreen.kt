package com.example.feature.profile.presentation.documents

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexSearchField
import com.example.core.designsystem.components.input.NexSwitch
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.profile.domain.DocumentCategory
import com.example.feature.profile.domain.DocumentStatus
import com.example.feature.profile.domain.EmployeeDocument
import com.example.feature.profile.presentation.ProfileUiState

@Composable
fun EmployeeDocumentCenterScreen(
  state: ProfileUiState,
  onBack: () -> Unit,
  onQueryChange: (String) -> Unit,
  onSelectCategory: (DocumentCategory?) -> Unit,
  onToggleExpiring: (Boolean) -> Unit,
  onSelectDocument: (EmployeeDocument?) -> Unit,
  onRequestDownload: (EmployeeDocument) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("docs_back_button")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column(modifier = Modifier.weight(1f)) {
        Text("Pusat Dokumen", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text("Dilindungi bucket privat & signed URL Supabase", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("documents_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      item {
        NexSearchField(
          query = state.documentQuery,
          onQueryChange = onQueryChange,
          placeholder = "Cari dokumen atau kategori...",
          modifier = Modifier.testTag("documents_search_field"),
        )
      }

      item {
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          DocCategoryChip(
            label = "Semua",
            selected = state.selectedDocumentCategory == null,
            onClick = { onSelectCategory(null) },
            testTag = "doc_cat_ALL",
          )
          DocumentCategory.entries.forEach { cat ->
            DocCategoryChip(
              label = cat.label,
              selected = state.selectedDocumentCategory == cat,
              onClick = { onSelectCategory(if (state.selectedDocumentCategory == cat) null else cat) },
              testTag = "doc_cat_${cat.name}",
            )
          }
        }
      }

      item {
        NexCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp), modifier = Modifier.fillMaxWidth()) {
          NexSwitch(
            checked = state.onlyExpiringDocuments,
            onCheckedChange = onToggleExpiring,
            label = "Hanya yang segera berakhir / kedaluwarsa",
            modifier = Modifier.testTag("doc_expiring_switch"),
          )
        }
      }

      if (state.documents.isEmpty()) {
        item {
          NexEmptyState(
            title = "Dokumen Tidak Ditemukan",
            message = "Tidak ada dokumen sesuai pencarian atau filter kategori yang dipilih.",
            icon = Icons.Outlined.FolderOpen,
          )
        }
      } else {
        items(state.documents, key = { it.id }) { doc ->
          DocumentRowCard(doc = doc, onClick = { onSelectDocument(doc) })
        }
      }

      item {
        NexCard(
          backgroundColor = NexColors.SurfaceVariant,
          borderColor = NexColors.Border,
          contentPadding = PaddingValues(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "Keamanan Dokumen: Setiap file pribadi (PKWTT, NPWP, BPJS, KTP, Slip Gaji) disimpan pada private storage bucket Supabase dan hanya dapat diakses lewat short-lived signed URL setelah validasi RLS.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }
    }
  }

  val selected = state.selectedDocument
  if (selected != null) {
    DocumentDetailSheet(
      doc = selected,
      onDismiss = { onSelectDocument(null) },
      onRequestDownload = { onRequestDownload(selected) },
    )
  }
}

@Composable
private fun DocCategoryChip(label: String, selected: Boolean, onClick: () -> Unit, testTag: String) {
  Surface(
    modifier =
      Modifier.minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(NexRadius.Pill))
        .clickable(role = Role.Button, onClick = onClick)
        .testTag(testTag),
    shape = RoundedCornerShape(NexRadius.Pill),
    color = if (selected) NexColors.PrimaryContainer else NexColors.Surface,
    border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
  ) {
    Text(
      text = label,
      style =
        MaterialTheme.typography.labelMedium.copy(
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        ),
      color = if (selected) NexColors.PrimaryDark else NexColors.TextSecondary,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      maxLines = 1,
    )
  }
}

@Composable
private fun DocumentRowCard(doc: EmployeeDocument, onClick: () -> Unit) {
  val statusStyle =
    when (doc.status) {
      DocumentStatus.ACTIVE -> NexBadgeStyle.Success
      DocumentStatus.EXPIRING_SOON -> NexBadgeStyle.Warning
      DocumentStatus.EXPIRED -> NexBadgeStyle.Error
      DocumentStatus.ARCHIVED -> NexBadgeStyle.Neutral
    }

  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("doc_item_${doc.id}"),
    contentPadding = PaddingValues(14.dp),
    onClick = onClick,
  ) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Box(
        modifier =
          Modifier.size(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (doc.isPrivate) NexColors.PrimaryContainer else NexColors.SurfaceVariant),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = if (doc.isPrivate) Icons.Outlined.Lock else Icons.Outlined.Description,
          contentDescription = if (doc.isPrivate) "Dokumen privat" else "Dokumen umum perusahaan",
          tint = if (doc.isPrivate) NexColors.Primary else NexColors.TextSecondary,
          modifier = Modifier.size(20.dp),
        )
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
          text = doc.title,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text = "${doc.category.label} • ${doc.fileSizeLabel}",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        Text(
          text =
            if (doc.expiryDateLabel != null) "Terbit: ${doc.issuedDateLabel} • Berlaku s/d ${doc.expiryDateLabel}"
            else "Terbit: ${doc.issuedDateLabel}",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
        if (!doc.reminderNote.isNullOrBlank()) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(top = 2.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.WarningAmber,
              contentDescription = null,
              tint = NexColors.Warning,
              modifier = Modifier.size(14.dp),
            )
            Text(doc.reminderNote, style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
          }
        }
      }
      NexStatusBadge(text = doc.status.label, style = statusStyle)
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentDetailSheet(
  doc: EmployeeDocument,
  onDismiss: () -> Unit,
  onRequestDownload: () -> Unit,
) {
  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .padding(horizontal = NexSpacing.ScreenPadding)
          .padding(bottom = 24.dp)
          .testTag("document_detail_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        NexStatusBadge(doc.category.label, NexBadgeStyle.Info)
        NexStatusBadge(
          text = if (doc.isPrivate) "Privat • Terbatas" else "Kebijakan Umum",
          style = if (doc.isPrivate) NexBadgeStyle.Warning else NexBadgeStyle.Success,
        )
      }
      Text(doc.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
      HorizontalDivider(color = NexColors.Border)
      DetailLine("Status", doc.status.label)
      DetailLine("Tanggal Terbit", doc.issuedDateLabel)
      DetailLine("Masa Berlaku", doc.expiryDateLabel ?: "Tidak terbatas / permanen")
      DetailLine("Ukuran File", doc.fileSizeLabel)
      DetailLine("Bucket Penyimpanan", doc.storageBucket)
      if (!doc.reminderNote.isNullOrBlank()) {
        DetailLine("Pengingat", doc.reminderNote)
      }
      Spacer(modifier = Modifier.height(4.dp))
      NexPrimaryButton(
        text = "Minta Tautan Unduh Aman",
        leadingIcon = Icons.Outlined.Download,
        onClick = onRequestDownload,
        modifier = Modifier.fillMaxWidth(),
        testTag = "document_download_button",
      )
      NexSecondaryButton(text = "Tutup", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
  }
}

@Composable
private fun DetailLine(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
  }
}
