package com.example.feature.inbox.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.inbox.domain.Announcement
import com.example.feature.inbox.domain.NotificationItem
import com.example.feature.inbox.domain.NotificationTarget

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationDetailBottomSheet(
  item: NotificationItem,
  onDismiss: () -> Unit,
  onOpenTarget: () -> Unit,
  onArchive: () -> Unit,
) {
  val actionLabel = targetActionLabel(item.target)

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = NexSpacing.ScreenPadding)
          .padding(bottom = 24.dp)
          .testTag("notification_detail_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        NexStatusBadge(text = item.category.label, style = NexBadgeStyle.Info)
        NexStatusBadge(
          text = item.status.label,
          style = if (item.isUnread) NexBadgeStyle.Warning else NexBadgeStyle.Success,
        )
      }

      Text(
        text = item.title,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.Schedule,
          contentDescription = null,
          tint = NexColors.TextMuted,
          modifier = Modifier.size(16.dp),
        )
        Text(
          text = item.timestampLabel,
          style = MaterialTheme.typography.labelMedium,
          color = NexColors.TextMuted,
        )
      }

      HorizontalDivider(color = NexColors.Border)

      Text(
        text = item.body,
        style = MaterialTheme.typography.bodyMedium,
        color = NexColors.TextSecondary,
      )

      if (item.isPreviewData) {
        NexCard(
          backgroundColor = NexColors.SurfaceVariant,
          borderColor = NexColors.Border,
          contentPadding = PaddingValues(12.dp),
        ) {
          Text(
            text = "Data pratinjau lokal • Status baca dan arsip akan disinkronkan melalui Supabase saat backend aktif.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }

      if (actionLabel != null) {
        NexPrimaryButton(
          text = actionLabel,
          leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
          onClick = onOpenTarget,
          modifier = Modifier.fillMaxWidth(),
          testTag = "notification_open_target_button",
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (item.canDeleteFromView) {
          NexOutlinedButton(
            text = "Arsipkan",
            leadingIcon = Icons.Outlined.Archive,
            onClick = onArchive,
            borderColor = NexColors.BorderStrong,
            contentColor = NexColors.TextSecondary,
            modifier = Modifier.weight(1f),
            testTag = "notification_archive_button",
          )
        }
        NexSecondaryButton(
          text = "Tutup",
          onClick = onDismiss,
          modifier = Modifier.weight(1f),
          testTag = "notification_close_button",
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnouncementDetailBottomSheet(
  announcement: Announcement,
  onDismiss: () -> Unit,
  onAcknowledge: () -> Unit,
) {
  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = NexSpacing.ScreenPadding)
          .padding(bottom = 24.dp)
          .testTag("announcement_detail_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        NexStatusBadge(text = announcement.audience.scope.label, style = NexBadgeStyle.Info)
        if (announcement.mustRead) {
          NexStatusBadge(
            text = if (announcement.isAcknowledged) "Sudah Dibaca" else "Wajib Dibaca",
            style = if (announcement.isAcknowledged) NexBadgeStyle.Success else NexBadgeStyle.Warning,
          )
        }
      }

      Text(
        text = announcement.title,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )

      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = "Oleh ${announcement.authorName} (${announcement.authorRole})",
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
          color = NexColors.TextSecondary,
        )
        Text(
          text = "Diterbitkan: ${announcement.publishedAtLabel} • Berlaku: ${announcement.validPeriodLabel}",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
        Text(
          text = "Audiens: ${announcement.audience.targetLabel}",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }

      HorizontalDivider(color = NexColors.Border)

      Text(
        text = announcement.fullContent,
        style = MaterialTheme.typography.bodyMedium,
        color = NexColors.TextPrimary,
      )

      if (announcement.attachments.isNotEmpty()) {
        Text(
          text = "Lampiran",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        announcement.attachments.forEach { att ->
          NexCard(
            backgroundColor = NexColors.SurfaceVariant,
            borderColor = NexColors.Border,
            contentPadding = PaddingValues(12.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Box(
                modifier =
                  Modifier.size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NexColors.PrimaryContainer),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = if (att.isPrivate) Icons.Outlined.Lock else Icons.Outlined.AttachFile,
                  contentDescription = null,
                  tint = NexColors.Primary,
                  modifier = Modifier.size(18.dp),
                )
              }
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = att.fileName,
                  style = MaterialTheme.typography.labelLarge,
                  color = NexColors.TextPrimary,
                )
                Text(
                  text = "${att.sizeLabel} • Memerlukan signed URL Supabase Storage",
                  style = MaterialTheme.typography.labelSmall,
                  color = NexColors.TextMuted,
                )
              }
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(2.dp))

      if (announcement.mustRead && !announcement.isAcknowledged) {
        NexPrimaryButton(
          text = "Tandai Sudah Dibaca",
          leadingIcon = Icons.Outlined.CheckCircle,
          onClick = onAcknowledge,
          modifier = Modifier.fillMaxWidth(),
          testTag = "announcement_acknowledge_button",
        )
      }

      NexSecondaryButton(
        text = "Tutup",
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth(),
        testTag = "announcement_close_button",
      )
    }
  }
}

private fun targetActionLabel(target: NotificationTarget): String? =
  when (target) {
    NotificationTarget.Payslip -> "Lihat Slip Gaji"
    is NotificationTarget.LeaveDetail -> "Buka Modul Cuti"
    NotificationTarget.AttendanceOverview -> "Buka Absensi & Waktu"
    NotificationTarget.OvertimeTab -> "Lihat Riwayat Lembur"
    NotificationTarget.CorrectionTab -> "Lihat Koreksi Absensi"
    is NotificationTarget.DocumentCenter -> "Buka Pusat Dokumen"
    NotificationTarget.Profile -> "Buka Profil Saya"
    is NotificationTarget.AnnouncementDetail -> "Lihat Pengumuman"
    NotificationTarget.OkrModal -> "Buka OKR & Performa"
    NotificationTarget.Benefits -> "Lihat Tunjangan & Benefit"
    NotificationTarget.None -> null
  }
