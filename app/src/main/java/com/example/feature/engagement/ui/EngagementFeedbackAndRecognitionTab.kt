package com.example.feature.engagement.ui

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.engagement.EmployeeFeedbackItem
import com.example.feature.engagement.EmployeeRecognitionItem
import com.example.feature.engagement.EngagementPermissions
import com.example.feature.engagement.FeedbackStatus
import com.example.feature.engagement.SurveyPrivacyMode

@Composable
internal fun EngagementFeedbackTab(
  items: List<EmployeeFeedbackItem>,
  permissions: EngagementPermissions,
  onSubmitClick: () -> Unit,
  onTriageClick: (EmployeeFeedbackItem) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("engagement_feedback_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      Button(
        onClick = onSubmitClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("engagement_new_feedback_btn"),
      ) { Text("Kirim Umpan Balik / Saran") }
    }

    if (items.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Umpan Balik",
          message = "Sampaikan saran, masukan budaya kerja, atau kendala secara teridentifikasi, rahasia, maupun anonim.",
        )
      }
    } else {
      items(items, key = { it.id }) { fb ->
        val badgeStyle = when (fb.status) {
          FeedbackStatus.RESOLVED -> NexBadgeStyle.Success
          FeedbackStatus.ACTION_PLANNED -> NexBadgeStyle.Info
          FeedbackStatus.IN_REVIEW -> NexBadgeStyle.Warning
          FeedbackStatus.DECLINED -> NexBadgeStyle.Error
          FeedbackStatus.SUBMITTED -> NexBadgeStyle.Neutral
        }
        NexCard(modifier = Modifier.fillMaxWidth().testTag("engagement_feedback_card_${fb.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(fb.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
              NexStatusBadge(text = fb.status.label, style = badgeStyle)
            }
            Text(
              "${fb.category.label} • ${fb.privacyMode.label} • Oleh: ${if (fb.privacyMode == SurveyPrivacyMode.ANONYMOUS) "Anonim" else fb.employeeName}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(fb.content, style = MaterialTheme.typography.bodyMedium)
            if (fb.resolutionNote.isNotBlank()) {
              Text(
                "Tanggapan HR: ${fb.resolutionNote}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            if (permissions.canManageFeedback && fb.internalHrNotes.isNotBlank()) {
              Text(
                "Catatan Internal HR: ${fb.internalHrNotes}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
              )
            }
            if (permissions.canManageFeedback) {
              OutlinedButton(
                onClick = { onTriageClick(fb) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_triage_fb_${fb.id}"),
              ) { Text("Tindak Lanjut HR") }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun EngagementRecognitionTab(
  recognitions: List<EmployeeRecognitionItem>,
  onSendClick: () -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("engagement_recognition_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      Button(
        onClick = onSendClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("engagement_send_recognition_btn"),
      ) { Text("Kirim Apresiasi Rekan") }
    }
    item {
      Text(
        "Seluruh apresiasi bersifat non-moneter dan tidak terkait perhitungan payroll.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    if (recognitions.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Apresiasi",
          message = "Berikan penghargaan positif untuk kolaborasi, inovasi, atau pencapaian rekan kerja Anda.",
        )
      }
    } else {
      items(recognitions, key = { it.id }) { rec ->
        NexCard(modifier = Modifier.fillMaxWidth().testTag("engagement_recognition_card_${rec.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("${rec.giverName} → ${rec.recipientName}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(text = rec.sourceType.label, style = NexBadgeStyle.Info)
            }
            Text(rec.message, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              NexStatusBadge(text = rec.categoryCode, style = NexBadgeStyle.Success)
              NexStatusBadge(text = rec.visibility.label, style = NexBadgeStyle.Neutral)
            }
          }
        }
      }
    }
  }
}
