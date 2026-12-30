package com.example.feature.attendance.exception

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.input.NexDropdownField
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.spacing.NexSpacing
import java.security.MessageDigest

/**
 * NEXHR PHASE 02E — CLARIFICATION FORM, SUPPORTING DOCUMENT PICKER (ZERO STORAGE PERMISSION),
 * EXCEPTION DETAIL SHEET & ROLE-GATED APPROVAL PANEL.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClarificationSubmissionSheet(
  state: AttendanceExceptionUiState,
  onKindChange: (ClarificationKind) -> Unit,
  onAbsenceCategoryChange: (AbsenceCategory) -> Unit,
  onReasonCategoryChange: (String) -> Unit,
  onWorkDateChange: (String) -> Unit,
  onEndDateChange: (String) -> Unit,
  onReasonDetailChange: (String) -> Unit,
  onAttachmentSelected: (String, String, Long, String) -> Unit,
  onSubmit: () -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val docPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "application/pdf"
        var fileName = "lampiran.pdf"
        var fileSize = 1024L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
          if (c.moveToFirst()) {
            val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
            if (nameIdx >= 0) fileName = c.getString(nameIdx) ?: fileName
            if (sizeIdx >= 0) fileSize = c.getLong(sizeIdx).coerceAtLeast(1L)
          }
        }
        val sha =
          runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            resolver.openInputStream(uri)?.use { stream ->
              val buf = ByteArray(8192)
              var read = stream.read(buf)
              var total = 0L
              while (read > 0) {
                md.update(buf, 0, read)
                total += read
                read = stream.read(buf)
              }
              if (total > 0) fileSize = total
            }
            md.digest().joinToString("") { "%02x".format(it) }
          }.getOrElse { "0".repeat(64) }
        onAttachmentSelected(fileName, mime, fileSize, sha)
      }
    }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = NexSpacing.ScreenPadding)
          .padding(bottom = 24.dp)
          .testTag("exc_clarification_form"),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = "Formulir Klarifikasi / Izin Kehadiran",
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      if (state.errorMessage != null) {
        Text(state.errorMessage, style = MaterialTheme.typography.labelMedium, color = NexColors.Error)
      }
      NexDropdownField(
        label = "Jenis Pengajuan",
        selectedOption = state.formKind.label,
        options = ClarificationKind.entries.map { it.label },
        onSelectOption = { lbl -> ClarificationKind.entries.firstOrNull { it.label == lbl }?.let(onKindChange) },
      )
      if (state.formKind == ClarificationKind.ABSENCE_CLARIFICATION) {
        val selectableAbs = AbsenceCategory.entries.filter { it != AbsenceCategory.APPROVED_LEAVE }
        NexDropdownField(
          label = "Kategori Ketidakhadiran",
          selectedOption = state.formAbsenceCategory.label,
          options = selectableAbs.map { it.label },
          onSelectOption = { lbl -> selectableAbs.firstOrNull { it.label == lbl }?.let(onAbsenceCategoryChange) },
        )
      }
      NexTextField(
        value = state.formWorkDateIso,
        onValueChange = onWorkDateChange,
        label = "Tanggal Mulai (YYYY-MM-DD)",
        placeholder = "2026-12-29",
      )
      if (state.formKind == ClarificationKind.ABSENCE_CLARIFICATION) {
        NexTextField(
          value = state.formEndDateIso,
          onValueChange = onEndDateChange,
          label = "Tanggal Selesai (YYYY-MM-DD)",
          placeholder = "2026-12-29",
        )
      }
      NexDropdownField(
        label = "Kategori Alasan",
        selectedOption = state.formReasonCategory,
        options = listOf("KENDALA_TRANSPORTASI", "SAKIT_MEDIS", "URUSAN_KELUARGA_DARURAT", "TUGAS_LUAR_KANTOR", "LAINNYA"),
        onSelectOption = onReasonCategoryChange,
      )
      NexTextField(
        value = state.formReasonDetail,
        onValueChange = onReasonDetailChange,
        label = "Penjelasan / Kronologi (min. 5 karakter)",
        placeholder = "Jelaskan alasan atau kondisi aktual...",
        singleLine = false,
        maxLines = 4,
      )

      NexOutlinedButton(
        text = state.formAttachmentName?.let { "Lampiran: $it (${state.formAttachmentBytes / 1024} KB)" }
          ?: "Pilih Dokumen Pendukung (PDF/JPG/PNG, maks 5MB)",
        onClick = { docPicker.launch(arrayOf("application/pdf", "image/jpeg", "image/png", "image/webp")) },
        leadingIcon = Icons.Outlined.AttachFile,
        modifier = Modifier.fillMaxWidth(),
        testTag = "exc_pick_document_button",
      )

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NexSecondaryButton(text = "Batal", onClick = onDismiss, modifier = Modifier.weight(1f))
        NexPrimaryButton(
          text = if (state.isSubmitting) "Mengirim..." else "Kirim Pengajuan",
          onClick = onSubmit,
          enabled = !state.isSubmitting && state.formReasonDetail.trim().length >= 5,
          modifier = Modifier.weight(1f),
          testTag = "exc_submit_form_button",
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExceptionDetailBottomSheet(
  record: AttendanceExceptionRecord,
  clarifications: List<ClarificationRequestRecord>,
  approvals: List<ExceptionApprovalEntry>,
  documents: List<ExceptionDocumentRecord>,
  auditLogs: List<ExceptionAuditEntry>,
  canApprove: Boolean,
  canEditHrNote: Boolean,
  canClarify: Boolean,
  isSubmitting: Boolean,
  errorMessage: String?,
  onOpenClarify: () -> Unit,
  onDecide: (ApprovalDecision, String, String?) -> Unit,
  onDismiss: () -> Unit,
) {
  var decisionNote by remember(record.id) { mutableStateOf("") }
  var hrNoteInput by remember(record.id) { mutableStateOf(record.hrNote) }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = NexSpacing.ScreenPadding)
          .padding(bottom = 24.dp)
          .testTag("exc_detail_sheet"),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = "${record.domain.label} • ${record.employeeName}",
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      Text(
        text = "Tanggal: ${record.workDateIso} (${record.timezoneId}) • Status: ${record.status.label}",
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextSecondary,
      )
      if (record.shiftLabel.isNotBlank()) {
        Text(
          text = "Jadwal: ${record.shiftLabel} • Terjadwal ${record.scheduledTimeLabel} / Aktual ${record.actualTimeLabel}",
          style = MaterialTheme.typography.labelMedium,
          color = NexColors.TextPrimary,
        )
      }
      if (record.reasonDetail.isNotBlank()) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = NexColors.SurfaceVariant,
          border = BorderStroke(1.dp, NexColors.Border),
        ) {
          Text(
            text = "Alasan Karyawan: ${record.reasonDetail}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().padding(10.dp),
          )
        }
      }
      if (record.rejectionReason.isNotBlank()) {
        Text("Alasan Penolakan: ${record.rejectionReason}", style = MaterialTheme.typography.bodySmall, color = NexColors.Error)
      }
      if (record.hrNote.isNotBlank()) {
        Text("Catatan HR: ${record.hrNote}", style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
      }
      if (errorMessage != null) {
        Text(errorMessage, style = MaterialTheme.typography.labelMedium, color = NexColors.Error)
      }

      if (canClarify) {
        NexOutlinedButton(
          text = "Kirim / Perbarui Klarifikasi",
          onClick = onOpenClarify,
          modifier = Modifier.fillMaxWidth(),
          testTag = "exc_detail_clarify_button",
        )
      }

      if (canApprove || canEditHrNote) {
        HorizontalDivider(color = NexColors.Border)
        Text("Panel Tinjauan & Otorisasi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        if (canApprove) {
          NexTextField(
            value = decisionNote,
            onValueChange = { decisionNote = it },
            label = "Catatan / Alasan Keputusan (wajib untuk penolakan)",
            placeholder = "Tulis alasan persetujuan atau penolakan...",
          )
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexPrimaryButton(
              text = "Setujui",
              onClick = { onDecide(ApprovalDecision.APPROVED, decisionNote, null) },
              enabled = !isSubmitting,
              modifier = Modifier.weight(1f),
              testTag = "exc_approve_button",
            )
            NexOutlinedButton(
              text = "Tolak",
              onClick = { onDecide(ApprovalDecision.REJECTED, decisionNote, null) },
              enabled = !isSubmitting,
              modifier = Modifier.weight(1f),
              testTag = "exc_reject_button",
            )
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexSecondaryButton(
              text = "Minta Klarifikasi",
              onClick = { onDecide(ApprovalDecision.CLARIFICATION_REQUESTED, decisionNote, null) },
              enabled = !isSubmitting,
              modifier = Modifier.weight(1f),
              testTag = "exc_request_clarif_button",
            )
            NexSecondaryButton(
              text = "Selesai",
              onClick = { onDecide(ApprovalDecision.RESOLVED, decisionNote, null) },
              enabled = !isSubmitting,
              modifier = Modifier.weight(1f),
              testTag = "exc_resolve_button",
            )
          }
        }
        if (canEditHrNote) {
          NexTextField(
            value = hrNoteInput,
            onValueChange = { hrNoteInput = it },
            label = "Catatan Internal HR",
            placeholder = "Tambahkan catatan administrasi HR...",
          )
          NexOutlinedButton(
            text = "Simpan Catatan HR",
            onClick = { onDecide(ApprovalDecision.HR_NOTE_ADDED, "", hrNoteInput) },
            enabled = !isSubmitting && hrNoteInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            testTag = "exc_save_hr_note_button",
          )
        }
      }

      if (documents.isNotEmpty()) {
        HorizontalDivider(color = NexColors.Border)
        Text("Lampiran Dokumen Privat (${documents.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        documents.forEach { d ->
          Text("• ${d.fileName} (${d.mimeType}, ${d.fileSizeBytes / 1024} KB) — ${d.status.label}", style = MaterialTheme.typography.bodySmall)
        }
      }

      if (clarifications.isNotEmpty()) {
        HorizontalDivider(color = NexColors.Border)
        Text("Riwayat Klarifikasi (${clarifications.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        clarifications.forEach { c ->
          Text("• [${c.requestKind.label}] ${c.reasonDetail} (${c.status})", style = MaterialTheme.typography.bodySmall)
        }
      }

      if (approvals.isNotEmpty() || auditLogs.isNotEmpty()) {
        HorizontalDivider(color = NexColors.Border)
        Text("Jejak Persetujuan & Audit", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        approvals.forEach { a ->
          Text("• ${a.decision.label}: ${a.previousStatus.label} → ${a.newStatus.label} ${if (a.reason.isNotBlank()) "(${a.reason})" else ""}", style = MaterialTheme.typography.bodySmall)
        }
        auditLogs.take(5).forEach { log ->
          Text("• [Audit] ${log.action}: ${log.previousState} → ${log.newState}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
      Spacer(modifier = Modifier.height(8.dp))
    }
  }
}
