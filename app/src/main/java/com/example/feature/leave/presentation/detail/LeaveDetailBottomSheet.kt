package com.example.feature.leave.presentation.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.domain.model.LeaveStatus
import com.example.feature.leave.domain.validation.LeaveDomainEngine
import com.example.feature.leave.presentation.components.leaveStatusBadgeStyle

/**
 * Detailed read-only inspection sheet for a leave request.
 * Displays request info, attachments, approval workflow steps, audit trail, rejection notes,
 * and policy-guarded cancel button (Approved requests cannot be deleted directly).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaveDetailBottomSheet(
  request: LeaveRequest,
  onDismiss: () -> Unit,
  onCancelRequest: (requestId: String) -> Unit,
) {
  val canCancel =
    LeaveDomainEngine.canTransitionStatus(
      from = request.status,
      to = LeaveStatus.CANCELLED,
      isSelfApprover = false,
    )

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(max = 560.dp)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = NexSpacing.ScreenPadding)
          .padding(bottom = 26.dp)
          .testTag("leave_detail_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = request.leaveTypeName,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Text(
            text = "${request.requestNumber} • ${request.submittedAtLabel}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
        NexStatusBadge(
          text = request.status.label,
          style = leaveStatusBadgeStyle(request.status),
        )
      }

      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = NexColors.PrimaryContainer,
        border = BorderStroke(1.dp, NexColors.PrimaryBorder),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          DetailRow("Rentang Tanggal", request.dateRangeLabel)
          DetailRow("Durasi (Estimasi)", request.durationLabel)
          if (request.delegateName.isNotBlank()) DetailRow("Pengganti", request.delegateName)
          DetailRow("Penyetuju Utama", request.approverName)
          DetailRow("Status Sinkron", request.syncStatus.label)
        }
      }

      NexCard(contentPadding = PaddingValues(14.dp)) {
        Text(
          text = "Alasan Pengajuan",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = request.reason,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        if (request.additionalNote.isNotBlank()) {
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "Catatan tambahan: ${request.additionalNote}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }

      if (!request.decisionNote.isNullOrBlank()) {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(12.dp),
          color = if (request.status == LeaveStatus.REJECTED) NexColors.ErrorContainer else NexColors.SurfaceVariant,
          border =
            if (request.status == LeaveStatus.REJECTED) BorderStroke(1.dp, NexColors.ErrorBorder)
            else null,
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = if (request.status == LeaveStatus.REJECTED) "Alasan Penolakan" else "Catatan Keputusan",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
              color = if (request.status == LeaveStatus.REJECTED) NexColors.Error else NexColors.TextPrimary,
            )
            Text(
              text = request.decisionNote,
              style = MaterialTheme.typography.bodySmall,
              color = if (request.status == LeaveStatus.REJECTED) NexColors.Error else NexColors.TextSecondary,
            )
          }
        }
      }

      if (request.attachments.isNotEmpty()) {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text(
            text = "Lampiran (${request.attachments.size})",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Spacer(modifier = Modifier.height(6.dp))
          request.attachments.forEach { att ->
            Text(
              text = "• ${att.fileName} (${att.sizeLabel})",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
          }
          Text(
            text = "Akses dokumen produksi menggunakan private bucket + signed URL sementara.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
            modifier = Modifier.padding(top = 4.dp),
          )
        }
      }

      request.approval?.let { approval ->
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text(
            text = "Riwayat Persetujuan (${approval.workflowName})",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Spacer(modifier = Modifier.height(8.dp))
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            approval.steps.forEach { step ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "${step.stepOrder}. ${step.approverName}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = NexColors.TextPrimary,
                  )
                  Text(
                    text = "${step.approverRole} • ${step.departmentScope}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexColors.TextMuted,
                  )
                  step.decidedAtLabel?.let { ts ->
                    Text(text = ts, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                  }
                }
                NexStatusBadge(text = step.status.label, style = leaveStatusBadgeStyle(step.status))
              }
            }
          }
        }
      }

      if (request.auditTrail.isNotEmpty()) {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text(
            text = "Jejak Audit Perubahan",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Spacer(modifier = Modifier.height(6.dp))
          request.auditTrail.forEach { audit ->
            Text(
              text = "• ${audit.fieldName}: ${audit.oldValue} → ${audit.newValue} (${audit.changedBy}, ${audit.changedAtLabel})",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextSecondary,
              modifier = Modifier.padding(bottom = 3.dp),
            )
          }
        }
      }

      if (canCancel) {
        NexOutlinedButton(
          text = "Batalkan Pengajuan",
          onClick = { onCancelRequest(request.id) },
          borderColor = NexColors.Error,
          contentColor = NexColors.Error,
          modifier = Modifier.fillMaxWidth(),
          testTag = "leave_detail_cancel_button",
        )
      } else if (request.status == LeaveStatus.APPROVED) {
        Text(
          text = "Pengajuan yang sudah disetujui tidak dapat dihapus langsung. Hubungi HR atau gunakan alur pembatalan resmi.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }
    }
  }
}

@Composable
private fun DetailRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(text = label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    Text(
      text = value,
      style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
      color = NexColors.TextPrimary,
      textAlign = TextAlign.End,
      modifier = Modifier.padding(start = 12.dp),
    )
  }
}
