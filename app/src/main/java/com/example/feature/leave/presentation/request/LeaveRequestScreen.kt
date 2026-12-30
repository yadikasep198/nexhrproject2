package com.example.feature.leave.presentation.request

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.dimension.NexDimensions
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeaveBalance
import com.example.feature.leave.domain.model.LeaveRequestAttachment
import com.example.feature.leave.domain.model.LeaveType
import com.example.feature.leave.presentation.LeaveRequestFormState
import java.util.UUID

/**
 * Tab 2 — Ajukan Cuti (Tenant-configurable Leave Type form, half-day/hourly options,
 * automatic working-day duration estimate, zero-permission document picker, approval info,
 * and Draft / Ajukan actions with double-submit guard).
 */
@Composable
fun LeaveRequestScreen(
  leaveTypes: List<LeaveType>,
  balances: List<LeaveBalance>,
  defaultApproverName: String,
  defaultApproverRole: String,
  form: LeaveRequestFormState,
  onSelectType: (String) -> Unit,
  onStartDateChange: (String) -> Unit,
  onEndDateChange: (String) -> Unit,
  onHalfDayChange: (HalfDayPeriod) -> Unit,
  onStartTimeChange: (String) -> Unit,
  onEndTimeChange: (String) -> Unit,
  onReasonChange: (String) -> Unit,
  onAdditionalNoteChange: (String) -> Unit,
  onDelegateNameChange: (String) -> Unit,
  onAddAttachment: (LeaveRequestAttachment) -> Unit,
  onRemoveAttachment: (String) -> Unit,
  onSubmit: (saveAsDraft: Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val selectedType = leaveTypes.firstOrNull { it.id == form.selectedTypeId }
  val selectedBalance = balances.firstOrNull { it.leaveTypeId == form.selectedTypeId }

  val filePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) {
        var displayName = "lampiran.pdf"
        var sizeBytes = 1024L
        runCatching {
          context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
              val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
              val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
              if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
              if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
            }
          }
        }
        val ext = displayName.substringAfterLast('.', "pdf").lowercase()
        onAddAttachment(
          LeaveRequestAttachment(
            id = "att-${UUID.randomUUID().toString().take(8)}",
            fileName = displayName,
            extension = ext,
            sizeBytes = sizeBytes,
            localUri = uri.toString(),
          )
        )
      }
    }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("leave_request_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    item {
      Text(
        text = "Jenis Cuti / Izin",
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      Spacer(modifier = Modifier.height(8.dp))
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        leaveTypes.chunked(2).forEach { pair ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            pair.forEach { type ->
              LeaveTypeChip(
                label = type.name,
                selected = type.id == form.selectedTypeId,
                modifier = Modifier.weight(1f).testTag("leave_type_chip_${type.code}"),
                onClick = { onSelectType(type.id) },
              )
            }
            if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
          }
        }
      }
    }

    if (selectedType != null) {
      item {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(12.dp),
          color = NexColors.PrimaryContainer,
          border = BorderStroke(1.dp, NexColors.PrimaryBorder),
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val balanceText =
              if (selectedType.usesBalance && selectedBalance != null) {
                "Saldo tersedia: ${selectedBalance.displayAvailable} / ${selectedBalance.displayTotal} ${selectedType.unit.shortLabel}" +
                  if (selectedBalance.pendingReserved > 0) " (reservasi pending: ${selectedBalance.formatQuantity(selectedBalance.pendingReserved)})" else ""
              } else {
                "Jenis ini tidak mengurangi saldo cuti tahunan."
              }
            Text(
              text = balanceText,
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
              color = NexColors.PrimaryDark,
            )
            selectedType.policy?.let { policy ->
              Text(
                text = "${policy.sourceTier.label} • ${policy.sourceReference}",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextSecondary,
              )
            }
          }
        }
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NexTextField(
          value = form.startDateInput,
          onValueChange = onStartDateChange,
          label = "Tanggal Mulai",
          placeholder = "YYYY-MM-DD",
          modifier = Modifier.weight(1f).testTag("leave_start_date_input"),
        )
        NexTextField(
          value = form.endDateInput,
          onValueChange = onEndDateChange,
          label = "Tanggal Selesai",
          placeholder = "YYYY-MM-DD",
          modifier = Modifier.weight(1f).testTag("leave_end_date_input"),
        )
      }
    }

    if (selectedType?.allowHalfDay == true && form.startDateInput == form.endDateInput) {
      item {
        Text(
          text = "Opsi Durasi Harian",
          style = MaterialTheme.typography.labelLarge,
          color = NexColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          HalfDayPeriod.entries.forEach { period ->
            LeaveTypeChip(
              label =
                when (period) {
                  HalfDayPeriod.FULL_DAY -> "Penuh"
                  HalfDayPeriod.MORNING -> "Pagi"
                  HalfDayPeriod.AFTERNOON -> "Siang"
                },
              selected = form.halfDayPeriod == period,
              modifier = Modifier.weight(1f),
              onClick = { onHalfDayChange(period) },
            )
          }
        }
      }
    }

    if (selectedType?.allowHourly == true) {
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          NexTextField(
            value = form.startTimeInput,
            onValueChange = onStartTimeChange,
            label = "Jam Mulai",
            placeholder = "09:00",
            modifier = Modifier.weight(1f),
          )
          NexTextField(
            value = form.endTimeInput,
            onValueChange = onEndTimeChange,
            label = "Jam Selesai",
            placeholder = "11:00",
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    form.durationPreview?.let { dur ->
      item {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(12.dp),
          color = NexColors.InfoContainer,
          border = BorderStroke(1.dp, NexColors.InfoBorder),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
          ) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = NexColors.Info)
            Text(
              text = dur.summaryNote,
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.Info,
            )
          }
        }
      }
    }

    item {
      NexTextField(
        value = form.reasonInput,
        onValueChange = onReasonChange,
        label = "Alasan Pengajuan",
        placeholder = "Jelaskan keperluan cuti / izin Anda...",
        singleLine = false,
        maxLines = 3,
        modifier = Modifier.testTag("leave_reason_input"),
      )
    }

    item {
      NexTextField(
        value = form.delegateNameInput,
        onValueChange = onDelegateNameChange,
        label = "Delegasi / Pengganti (Opsional)",
        placeholder = "Nama rekan kerja pengganti",
      )
    }

    item {
      NexTextField(
        value = form.additionalNoteInput,
        onValueChange = onAdditionalNoteChange,
        label = "Catatan Tambahan (Opsional)",
        placeholder = "Informasi serah terima tugas...",
        singleLine = false,
        maxLines = 2,
      )
    }

    // Attachments section
    item {
      NexCard(contentPadding = PaddingValues(14.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text =
                if (selectedType?.requiresAttachment == true) "Lampiran Dokumen (Wajib)"
                else "Lampiran Dokumen (Opsional)",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            Text(
              text = "PDF, JPG, PNG • Maks. 5 MB • Private bucket Supabase",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextMuted,
            )
          }
        }
        Spacer(modifier = Modifier.height(10.dp))

        form.attachments.forEach { att ->
          Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag("leave_attachment_${att.id}"),
            shape = RoundedCornerShape(10.dp),
            color = NexColors.SurfaceVariant,
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = att.fileName,
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                  color = NexColors.TextPrimary,
                )
                Text(
                  text = "${att.sizeLabel} • Belum diunggah ke server",
                  style = MaterialTheme.typography.labelSmall,
                  color = NexColors.TextMuted,
                )
              }
              IconButton(onClick = { onRemoveAttachment(att.id) }) {
                Icon(Icons.Outlined.Close, contentDescription = "Hapus lampiran ${att.fileName}", tint = NexColors.Error)
              }
            }
          }
        }

        NexOutlinedButton(
          text = "Pilih Dokumen",
          onClick = { filePicker.launch(arrayOf("application/pdf", "image/jpeg", "image/png")) },
          leadingIcon = Icons.Outlined.AttachFile,
          modifier = Modifier.fillMaxWidth(),
          testTag = "leave_pick_attachment_button",
        )
      }
    }

    // Approval info
    item {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = NexColors.SurfaceVariant,
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "Alur Persetujuan",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Text(
            text = "Langkah 1: $defaultApproverName ($defaultApproverRole) • Karyawan tidak dapat menyetujui pengajuannya sendiri.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }

    if (form.formError != null) {
      item {
        Surface(
          modifier = Modifier.fillMaxWidth().testTag("leave_form_error"),
          shape = RoundedCornerShape(12.dp),
          color = NexColors.ErrorContainer,
          border = BorderStroke(1.dp, NexColors.ErrorBorder),
        ) {
          Text(
            text = form.formError,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = NexColors.Error,
            modifier = Modifier.padding(12.dp),
          )
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        NexSecondaryButton(
          text = "Simpan Draft",
          onClick = { onSubmit(true) },
          enabled = !form.isSubmitting,
          modifier = Modifier.weight(1f),
          testTag = "leave_save_draft_button",
        )
        NexPrimaryButton(
          text = "Ajukan",
          onClick = { onSubmit(false) },
          isLoading = form.isSubmitting,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.weight(1.2f),
          testTag = "leave_submit_button",
        )
      }
    }
  }
}

@Composable
private fun LeaveTypeChip(
  label: String,
  selected: Boolean,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  Surface(
    modifier =
      modifier
        .heightIn(min = NexDimensions.MinTouchTarget)
        .clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.RadioButton, onClick = onClick),
    shape = RoundedCornerShape(12.dp),
    color = if (selected) NexColors.PrimaryContainer else NexColors.Surface,
    border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
        color = if (selected) NexColors.Primary else NexColors.TextSecondary,
      )
    }
  }
}
