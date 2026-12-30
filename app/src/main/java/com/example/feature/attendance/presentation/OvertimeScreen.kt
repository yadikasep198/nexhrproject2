package com.example.feature.attendance.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.MoreTime
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.button.NexTextButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.card.NexSummaryCard
import com.example.core.designsystem.components.input.NexSwitch
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.attendance.domain.ApprovalStatus
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.domain.OvertimeRequest

/**
 * Tab 3 — Lembur (Overtime summary, policy notice, validated request form, and history).
 * Compensation calculation is intentionally NOT performed on client — handled by backend payroll engine.
 */
@Composable
fun OvertimeScreen(
  state: OvertimeUiState,
  onToggleForm: (Boolean) -> Unit,
  onDateChange: (String) -> Unit,
  onStartTimeChange: (String) -> Unit,
  onEndTimeChange: (String) -> Unit,
  onCrossesMidnightChange: (Boolean) -> Unit,
  onReasonChange: (String) -> Unit,
  onWorkDoneChange: (String) -> Unit,
  onAttachmentNoteChange: (String) -> Unit,
  onSubmit: (saveAsDraft: Boolean) -> Unit,
  onCancelRequest: (String) -> Unit,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  when {
    state.isLoading && state.requests.isEmpty() ->
      NexLoadingState(modifier = modifier.padding(top = 64.dp))
    state.errorMessage != null ->
      NexErrorState(
        message = state.errorMessage,
        onRetry = onRetry,
        modifier = modifier.padding(top = 48.dp),
      )
    else -> {
      LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
      ) {
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            NexSummaryCard(
              title = "Disetujui (${state.summary.periodLabel})",
              primaryValue = AttendanceTimeCalculator.formatDuration(state.summary.totalApprovedMinutes),
              subtitle = "${state.summary.approvedCount} pengajuan",
              icon = Icons.Outlined.CheckCircle,
              accentColor = NexColors.Success,
              modifier = Modifier.weight(1f),
            )
            NexSummaryCard(
              title = "Menunggu",
              primaryValue = state.summary.pendingCount.toString(),
              valueSuffix = "pengajuan",
              subtitle = AttendanceTimeCalculator.formatDuration(state.summary.totalPendingMinutes),
              icon = Icons.Outlined.HourglassTop,
              accentColor = NexColors.Warning,
              modifier = Modifier.weight(1f),
            )
          }
        }

        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            NexSummaryCard(
              title = "Ditolak",
              primaryValue = state.summary.rejectedCount.toString(),
              valueSuffix = "pengajuan",
              icon = Icons.Outlined.Close,
              accentColor = NexColors.Error,
              modifier = Modifier.weight(1f),
            )
            NexSummaryCard(
              title = "Batas Harian",
              primaryValue = AttendanceTimeCalculator.formatDuration(state.policy.maxMinutesPerDay),
              subtitle = "Min ${state.policy.minMinutesPerRequest} mnt",
              icon = Icons.Outlined.Schedule,
              accentColor = NexColors.Secondary,
              modifier = Modifier.weight(1f),
            )
          }
        }

        item {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = NexColors.InfoContainer,
            border = BorderStroke(1.dp, NexColors.InfoBorder),
          ) {
            Text(
              text = state.policy.policyNotice,
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.Info,
              modifier = Modifier.padding(12.dp),
            )
          }
        }

        item {
          if (!state.showForm) {
            NexPrimaryButton(
              text = "Ajukan Lembur",
              onClick = { onToggleForm(true) },
              leadingIcon = Icons.Outlined.Add,
              modifier = Modifier.fillMaxWidth(),
              testTag = "overtime_open_form_button",
            )
          } else {
            OvertimeRequestFormCard(
              state = state,
              onDateChange = onDateChange,
              onStartTimeChange = onStartTimeChange,
              onEndTimeChange = onEndTimeChange,
              onCrossesMidnightChange = onCrossesMidnightChange,
              onReasonChange = onReasonChange,
              onWorkDoneChange = onWorkDoneChange,
              onAttachmentNoteChange = onAttachmentNoteChange,
              onSubmit = onSubmit,
              onClose = { onToggleForm(false) },
            )
          }
        }

        item {
          Spacer(modifier = Modifier.height(2.dp))
          NexSectionHeader(title = "Riwayat Pengajuan Lembur")
        }

        if (state.requests.isEmpty()) {
          item {
            NexEmptyState(
              title = "Belum ada pengajuan lembur",
              message = "Pengajuan lembur yang Anda kirim akan muncul beserta status persetujuannya.",
              icon = Icons.Outlined.MoreTime,
            )
          }
        } else {
          items(state.requests, key = { it.id }) { request ->
            OvertimeHistoryCard(
              request = request,
              onCancel = { onCancelRequest(request.id) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun OvertimeRequestFormCard(
  state: OvertimeUiState,
  onDateChange: (String) -> Unit,
  onStartTimeChange: (String) -> Unit,
  onEndTimeChange: (String) -> Unit,
  onCrossesMidnightChange: (Boolean) -> Unit,
  onReasonChange: (String) -> Unit,
  onWorkDoneChange: (String) -> Unit,
  onAttachmentNoteChange: (String) -> Unit,
  onSubmit: (saveAsDraft: Boolean) -> Unit,
  onClose: () -> Unit,
) {
  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("overtime_form_card"),
    contentPadding = PaddingValues(14.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "Form Pengajuan Lembur",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      NexTextButton(text = "Tutup", onClick = onClose, testTag = "overtime_close_form_button")
    }

    Spacer(modifier = Modifier.height(8.dp))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      NexTextField(
        value = state.dateInput,
        onValueChange = onDateChange,
        label = "Tanggal (YYYY-MM-DD)",
        placeholder = "2026-12-27",
        modifier = Modifier.testTag("overtime_date_input"),
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        NexTextField(
          value = state.startTimeInput,
          onValueChange = onStartTimeChange,
          label = "Jam Mulai",
          placeholder = "18:00",
          modifier = Modifier.weight(1f).testTag("overtime_start_input"),
        )
        NexTextField(
          value = state.endTimeInput,
          onValueChange = onEndTimeChange,
          label = "Jam Selesai",
          placeholder = "20:00",
          modifier = Modifier.weight(1f).testTag("overtime_end_input"),
        )
      }

      NexSwitch(
        checked = state.crossesMidnight,
        onCheckedChange = onCrossesMidnightChange,
        label = "Lintas hari (melewati tengah malam)",
        subtitle = "Aktifkan jika jam selesai berada pada hari berikutnya",
      )

      NexTextField(
        value = state.reasonInput,
        onValueChange = onReasonChange,
        label = "Alasan Lembur",
        placeholder = "Jelaskan kebutuhan lembur...",
        singleLine = false,
        maxLines = 3,
        modifier = Modifier.testTag("overtime_reason_input"),
      )

      NexTextField(
        value = state.workDoneInput,
        onValueChange = onWorkDoneChange,
        label = "Pekerjaan yang Diselesaikan",
        placeholder = "Rincian hasil kerja lembur...",
        singleLine = false,
        maxLines = 3,
        modifier = Modifier.testTag("overtime_work_done_input"),
      )

      NexTextField(
        value = state.attachmentNote,
        onValueChange = onAttachmentNoteChange,
        label = "Lampiran Bukti (Opsional)",
        placeholder = "Unggah lampiran aktif saat Supabase Storage terhubung",
        leadingIcon = Icons.Outlined.AttachFile,
      )

      if (state.formError != null) {
        Surface(
          modifier = Modifier.fillMaxWidth().testTag("overtime_form_error"),
          shape = RoundedCornerShape(10.dp),
          color = NexColors.ErrorContainer,
          border = BorderStroke(1.dp, NexColors.ErrorBorder),
        ) {
          Text(
            text = state.formError,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = NexColors.Error,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        NexSecondaryButton(
          text = "Simpan Draft",
          onClick = { onSubmit(true) },
          enabled = !state.isSubmitting,
          modifier = Modifier.weight(1f),
          testTag = "overtime_save_draft_button",
        )
        NexPrimaryButton(
          text = "Ajukan",
          onClick = { onSubmit(false) },
          isLoading = state.isSubmitting,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.weight(1.2f),
          testTag = "overtime_submit_button",
        )
      }
    }
  }
}

@Composable
private fun OvertimeHistoryCard(
  request: OvertimeRequest,
  onCancel: () -> Unit,
) {
  val canCancel =
    AttendanceTimeCalculator.canTransitionApproval(
      from = request.status,
      to = ApprovalStatus.CANCELLED,
      isSelfApprover = false,
    )
  val midnightSuffix = if (request.crossesMidnight) " (+1 hr)" else ""
  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("overtime_item_${request.id}"),
    contentPadding = PaddingValues(14.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = request.date.toShortIndonesian(),
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text =
            "${request.startTime.format()}–${request.endTime.format()}$midnightSuffix • " +
              AttendanceTimeCalculator.formatDuration(request.durationMinutes),
          style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
          color = NexColors.PrimaryDark,
        )
      }
      NexStatusBadge(
        text = request.status.label,
        style = approvalBadgeStyle(request.status),
      )
    }

    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = request.reason,
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextSecondary,
    )
    if (request.workDone.isNotBlank()) {
      Text(
        text = "Output: ${request.workDone}",
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextMuted,
        modifier = Modifier.padding(top = 2.dp),
      )
    }
    Text(
      text = "Penyetuju: ${request.approverName} • ${request.submittedAtLabel}",
      style = MaterialTheme.typography.labelSmall,
      color = NexColors.TextMuted,
      modifier = Modifier.padding(top = 4.dp),
    )
    if (!request.rejectionNote.isNullOrBlank()) {
      Text(
        text = "Catatan penolakan: ${request.rejectionNote}",
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = NexColors.Error,
        modifier = Modifier.padding(top = 4.dp),
      )
    }
    if (canCancel) {
      Spacer(modifier = Modifier.height(8.dp))
      NexOutlinedButton(
        text = "Batalkan Pengajuan",
        onClick = onCancel,
        borderColor = NexColors.BorderStrong,
        contentColor = NexColors.TextSecondary,
        testTag = "overtime_cancel_${request.id}",
      )
    }
  }
}

internal fun approvalBadgeStyle(status: ApprovalStatus): NexBadgeStyle =
  when (status) {
    ApprovalStatus.DRAFT -> NexBadgeStyle.Neutral
    ApprovalStatus.SUBMITTED,
    ApprovalStatus.PENDING_APPROVAL -> NexBadgeStyle.Warning
    ApprovalStatus.APPROVED -> NexBadgeStyle.Success
    ApprovalStatus.REJECTED -> NexBadgeStyle.Error
    ApprovalStatus.CANCELLED -> NexBadgeStyle.Neutral
  }
