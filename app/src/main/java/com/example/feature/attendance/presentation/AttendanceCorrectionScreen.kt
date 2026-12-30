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
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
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
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.button.NexTextButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexDropdownField
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.attendance.domain.ApprovalStatus
import com.example.feature.attendance.domain.AttendanceCorrection
import com.example.feature.attendance.domain.AttendanceCorrectionType
import com.example.feature.attendance.domain.AttendanceTimeCalculator

/**
 * Tab 4 — Koreksi Absensi.
 * Client never directly mutates attendance records: requests create an auditable proposal
 * preserving both old (recorded) and new (expected) values for manager/HR review.
 */
@Composable
fun AttendanceCorrectionScreen(
  state: AttendanceCorrectionUiState,
  onToggleForm: (Boolean) -> Unit,
  onDateChange: (String) -> Unit,
  onTypeChange: (AttendanceCorrectionType) -> Unit,
  onExpectedTimeChange: (String) -> Unit,
  onReasonChange: (String) -> Unit,
  onAttachmentNoteChange: (String) -> Unit,
  onSubmit: (saveAsDraft: Boolean) -> Unit,
  onCancelCorrection: (String) -> Unit,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  when {
    state.isLoading && state.corrections.isEmpty() ->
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
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = NexColors.InfoContainer,
            border = BorderStroke(1.dp, NexColors.InfoBorder),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.Top,
            ) {
              Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = NexColors.Info,
              )
              Text(
                text =
                  "Koreksi tidak mengubah riwayat absensi secara langsung. Nilai lama dan nilai baru disimpan sebagai jejak audit untuk tinjauan atasan & HR.",
                style = MaterialTheme.typography.bodySmall,
                color = NexColors.Info,
              )
            }
          }
        }

        item {
          if (!state.showForm) {
            NexPrimaryButton(
              text = "Ajukan Koreksi Absensi",
              onClick = { onToggleForm(true) },
              leadingIcon = Icons.Outlined.Add,
              modifier = Modifier.fillMaxWidth(),
              testTag = "correction_open_form_button",
            )
          } else {
            CorrectionFormCard(
              state = state,
              onDateChange = onDateChange,
              onTypeChange = onTypeChange,
              onExpectedTimeChange = onExpectedTimeChange,
              onReasonChange = onReasonChange,
              onAttachmentNoteChange = onAttachmentNoteChange,
              onSubmit = onSubmit,
              onClose = { onToggleForm(false) },
            )
          }
        }

        item {
          Spacer(modifier = Modifier.height(2.dp))
          NexSectionHeader(title = "Riwayat Pengajuan Koreksi")
        }

        if (state.corrections.isEmpty()) {
          item {
            NexEmptyState(
              title = "Belum ada pengajuan koreksi",
              message = "Semua permintaan koreksi jam masuk/pulang atau lokasi akan tercatat di sini.",
              icon = Icons.Outlined.EditCalendar,
            )
          }
        } else {
          items(state.corrections, key = { it.id }) { correction ->
            CorrectionHistoryCard(
              correction = correction,
              onCancel = { onCancelCorrection(correction.id) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun CorrectionFormCard(
  state: AttendanceCorrectionUiState,
  onDateChange: (String) -> Unit,
  onTypeChange: (AttendanceCorrectionType) -> Unit,
  onExpectedTimeChange: (String) -> Unit,
  onReasonChange: (String) -> Unit,
  onAttachmentNoteChange: (String) -> Unit,
  onSubmit: (saveAsDraft: Boolean) -> Unit,
  onClose: () -> Unit,
) {
  val typeOptions = AttendanceCorrectionType.entries.map { it.label }
  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("correction_form_card"),
    contentPadding = PaddingValues(14.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "Form Koreksi Kehadiran",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      NexTextButton(text = "Tutup", onClick = onClose, testTag = "correction_close_form_button")
    }

    Spacer(modifier = Modifier.height(8.dp))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      NexTextField(
        value = state.dateInput,
        onValueChange = onDateChange,
        label = "Tanggal Absensi (YYYY-MM-DD)",
        placeholder = "2026-12-17",
        modifier = Modifier.testTag("correction_date_input"),
      )

      NexDropdownField(
        label = "Tipe Koreksi",
        selectedOption = state.selectedType.label,
        options = typeOptions,
        onSelectOption = { label ->
          AttendanceCorrectionType.entries.firstOrNull { it.label == label }?.let(onTypeChange)
        },
        modifier = Modifier.testTag("correction_type_dropdown"),
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        NexTextField(
          value = state.recordedTimeInput,
          onValueChange = {},
          label = "Waktu Tercatat",
          readOnly = true,
          enabled = false,
          modifier = Modifier.weight(1f),
        )
        NexTextField(
          value = state.expectedTimeInput,
          onValueChange = onExpectedTimeChange,
          label = "Waktu Seharusnya",
          placeholder = "17:35",
          modifier = Modifier.weight(1f).testTag("correction_expected_time_input"),
        )
      }

      NexTextField(
        value = state.reasonInput,
        onValueChange = onReasonChange,
        label = "Alasan Koreksi",
        placeholder = "Jelaskan penyebab kendala absensi secara jelas...",
        singleLine = false,
        maxLines = 3,
        modifier = Modifier.testTag("correction_reason_input"),
      )

      NexTextField(
        value = state.attachmentNote,
        onValueChange = onAttachmentNoteChange,
        label = "Bukti Pendukung (Opsional)",
        placeholder = "Unggah bukti aktif setelah Supabase Storage terhubung",
        leadingIcon = Icons.Outlined.AttachFile,
      )

      if (state.formError != null) {
        Surface(
          modifier = Modifier.fillMaxWidth().testTag("correction_form_error"),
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
          testTag = "correction_save_draft_button",
        )
        NexPrimaryButton(
          text = "Kirim Koreksi",
          onClick = { onSubmit(false) },
          isLoading = state.isSubmitting,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.weight(1.2f),
          testTag = "correction_submit_button",
        )
      }
    }
  }
}

@Composable
private fun CorrectionHistoryCard(
  correction: AttendanceCorrection,
  onCancel: () -> Unit,
) {
  val canCancel =
    AttendanceTimeCalculator.canTransitionApproval(
      from = correction.status,
      to = ApprovalStatus.CANCELLED,
      isSelfApprover = false,
    )
  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("correction_item_${correction.id}"),
    contentPadding = PaddingValues(14.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = correction.type.label,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text = correction.targetDate.toShortIndonesian(),
          style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
          color = NexColors.PrimaryDark,
        )
      }
      NexStatusBadge(
        text = correction.status.label,
        style = approvalBadgeStyle(correction.status),
      )
    }

    Spacer(modifier = Modifier.height(6.dp))

    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(10.dp),
      color = NexColors.SurfaceVariant,
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text(
          text = "Tercatat: ${correction.recordedTimeLabel}  →  Diajukan: ${correction.expectedTimeLabel}",
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
          color = NexColors.TextPrimary,
        )
        correction.auditTrail.firstOrNull()?.let { audit ->
          Text(
            text = "Jejak audit: ${audit.changedBy} • ${audit.changedAtLabel}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = correction.reason,
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextSecondary,
    )
    if (!correction.rejectionNote.isNullOrBlank()) {
      Text(
        text = "Catatan penolakan: ${correction.rejectionNote}",
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = NexColors.Error,
        modifier = Modifier.padding(top = 4.dp),
      )
    }
    Text(
      text = "Penyetuju: ${correction.approverName} • ${correction.submittedAtLabel}",
      style = MaterialTheme.typography.labelSmall,
      color = NexColors.TextMuted,
      modifier = Modifier.padding(top = 4.dp),
    )

    if (canCancel) {
      Spacer(modifier = Modifier.height(8.dp))
      NexOutlinedButton(
        text = "Batalkan Koreksi",
        onClick = onCancel,
        borderColor = NexColors.BorderStrong,
        contentColor = NexColors.TextSecondary,
        testTag = "correction_cancel_${correction.id}",
      )
    }
  }
}
