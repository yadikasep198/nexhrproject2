package com.example.feature.leave.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.domain.model.LeaveStatus

fun leaveStatusBadgeStyle(status: LeaveStatus): NexBadgeStyle =
  when (status) {
    LeaveStatus.DRAFT -> NexBadgeStyle.Neutral
    LeaveStatus.PENDING,
    LeaveStatus.AWAITING_DOCUMENT,
    LeaveStatus.NEEDS_REVISION -> NexBadgeStyle.Warning
    LeaveStatus.APPROVED -> NexBadgeStyle.Success
    LeaveStatus.REJECTED -> NexBadgeStyle.Error
    LeaveStatus.CANCELLED -> NexBadgeStyle.Neutral
  }

fun leaveAccentColor(colorKey: String): Color =
  when (colorKey) {
    "blue" -> NexColors.Secondary
    "purple" -> NexColors.Purple
    "amber" -> NexColors.Warning
    "neutral" -> NexColors.TextSecondary
    else -> NexColors.Primary
  }

/**
 * Reusable leave request card matching Screenshot 4 ("Pengajuan Terbaru" rows).
 */
@Composable
fun LeaveRequestSummaryCard(
  request: LeaveRequest,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  showRequestNumber: Boolean = false,
) {
  NexCard(
    modifier = modifier.fillMaxWidth().testTag("leave_request_card_${request.id}"),
    contentPadding = PaddingValues(14.dp),
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = request.leaveTypeName,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        if (showRequestNumber) {
          Text(
            text = "${request.requestNumber} • ${request.submittedAtLabel}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }
      NexStatusBadge(
        text = request.status.label,
        style = leaveStatusBadgeStyle(request.status),
      )
    }
    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = "${request.dateRangeLabel} • ${request.durationLabel}",
      style = MaterialTheme.typography.bodyMedium,
      color = NexColors.TextSecondary,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
      text =
        buildString {
          append("Penyetuju: ${request.approverName}")
          if (request.delegateName.isNotBlank()) {
            append(" • Pengganti: ${request.delegateName}")
          }
        },
      style = MaterialTheme.typography.labelSmall,
      color = NexColors.TextMuted,
    )
    if (!request.decisionNote.isNullOrBlank() && showRequestNumber) {
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = "Catatan: ${request.decisionNote}",
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = if (request.status == LeaveStatus.REJECTED) NexColors.Error else NexColors.TextSecondary,
      )
    }
  }
}
