package com.example.feature.leave.presentation.hub

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeavePolicySourceTier
import com.example.feature.leave.engine.LeaveBalanceIntegrationRef
import com.example.feature.leave.engine.LeaveBalanceSummarySnapshot
import com.example.feature.leave.engine.LeaveCategoryTier
import com.example.feature.leave.engine.LeaveDocumentRecord
import com.example.feature.leave.engine.LeaveLegalVerificationStatus
import com.example.feature.leave.engine.LeaveLifecycleStatus
import com.example.feature.leave.engine.LeaveManagedRequest
import com.example.feature.leave.engine.LeavePhase03AEngine
import com.example.feature.leave.engine.LeavePolicyFoundation
import com.example.feature.leave.engine.LeaveStatusHistoryEntry
import com.example.feature.leave.engine.LeaveTypeConfig
import java.security.MessageDigest
import java.util.UUID

data class LeaveRequestFormDraft(
  val leaveTypeId: String,
  val startDateIso: String,
  val endDateIso: String,
  val halfDayPeriod: HalfDayPeriod,
  val reason: String,
  val additionalNote: String = "",
  val delegateName: String,
  val saveAsDraft: Boolean,
  val editingRequestId: String? = null,
  val editingVersion: Int? = null,
  val attachments: List<LeaveDocumentRecord> = emptyList(),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaveRequestDraftSheet(
  leaveTypes: List<LeaveTypeConfig>,
  errorMessage: String?,
  onDismiss: () -> Unit,
  onSubmit: (LeaveRequestFormDraft) -> Unit,
  existingRequest: LeaveManagedRequest? = null,
  policies: List<LeavePolicyFoundation> = emptyList(),
  balanceSummaries: List<LeaveBalanceSummarySnapshot> = emptyList(),
  holidays: Set<AttendanceDate> = emptySet(),
  actor: AttendanceActorContext? = null,
  engine: LeavePhase03AEngine = remember { LeavePhase03AEngine() },
) {
  val context = LocalContext.current
  val activeTypes = remember(leaveTypes, existingRequest) {
    val active = leaveTypes.filter { it.isActive }
    if (existingRequest != null && active.none { it.id == existingRequest.leaveTypeId }) {
      val orig = leaveTypes.firstOrNull { it.id == existingRequest.leaveTypeId }
      if (orig != null) active + orig else active
    } else {
      active
    }
  }
  var selectedTypeId by remember(activeTypes, existingRequest) {
    mutableStateOf(existingRequest?.leaveTypeId ?: activeTypes.firstOrNull()?.id.orEmpty())
  }
  var startDateText by remember(existingRequest) {
    mutableStateOf(existingRequest?.startDate?.toIsoString() ?: "2027-01-05")
  }
  var endDateText by remember(existingRequest) {
    mutableStateOf(existingRequest?.endDate?.toIsoString() ?: "2027-01-05")
  }
  var halfDay by remember(existingRequest) {
    mutableStateOf(existingRequest?.halfDayPeriod ?: HalfDayPeriod.FULL_DAY)
  }
  var reason by remember(existingRequest) { mutableStateOf(existingRequest?.reason.orEmpty()) }
  var additionalNote by remember(existingRequest) { mutableStateOf(existingRequest?.additionalNote.orEmpty()) }
  var delegateName by remember(existingRequest) { mutableStateOf(existingRequest?.delegateName.orEmpty()) }
  var attachments by remember(existingRequest) {
    mutableStateOf(existingRequest?.documents?.filter { it.isActive }.orEmpty())
  }
  var localError by remember(errorMessage) { mutableStateOf(errorMessage) }

  val selectedType = activeTypes.firstOrNull { it.id == selectedTypeId }
  val parsedStart = AttendanceDate.parseIso(startDateText.trim())
  val parsedEnd = AttendanceDate.parseIso(endDateText.trim())
  val activePolicy = remember(policies, selectedTypeId, parsedStart) {
    if (parsedStart == null) null
    else policies
      .filter { it.leaveTypeId == selectedTypeId && it.effectiveFrom <= parsedStart && (it.effectiveTo == null || it.effectiveTo >= parsedStart) }
      .maxByOrNull { it.version }
  }
  val effectiveAllowHalfDay = activePolicy?.allowHalfDay ?: (selectedType?.allowHalfDay == true)
  val durationPreview = remember(parsedStart, parsedEnd, halfDay, activePolicy, holidays) {
    if (parsedStart != null && parsedEnd != null && parsedEnd >= parsedStart) {
      engine.calculateEffectiveDays(parsedStart, parsedEnd, halfDay, activePolicy, holidays)
    } else null
  }
  val balanceHint = balanceSummaries.firstOrNull { it.leaveTypeId == selectedTypeId }

  // Zero-permission Storage Access Framework picker (Play Policy compliant)
  val docPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri: Uri? ->
    if (uri != null) {
      readDocumentFromUri(
        context = context,
        uri = uri,
        tenantId = actor?.tenantId ?: existingRequest?.tenantId ?: "default-tenant",
        employeeId = actor?.employeeId ?: existingRequest?.employeeId ?: "emp-self",
        requestId = existingRequest?.id ?: "pending-upload",
        uploaderId = actor?.authUserId ?: existingRequest?.createdByUserId ?: "emp-self",
      ).fold(
        onSuccess = { doc ->
          attachments = attachments + doc
          localError = null
        },
        onFailure = { err ->
          localError = err.message ?: "Berkas tidak memenuhi syarat keamanan dokumen."
        },
      )
    }
  }

  val isRevision = existingRequest?.status == LeaveLifecycleStatus.NEEDS_REVISION
  val isEditingDraft = existingRequest?.status == LeaveLifecycleStatus.DRAFT

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = when {
          isRevision -> "Perbaiki & Kirim Ulang Cuti (Rev #${existingRequest!!.revisionNumber + 1})"
          isEditingDraft -> "Ubah Draft Pengajuan Cuti"
          else -> "Ajukan Cuti Baru"
        },
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )

      if (isRevision && existingRequest!!.decisionNote.isNotBlank()) {
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("leave_revision_feedback_banner"),
          backgroundColor = NexColors.WarningContainer,
          borderColor = NexColors.WarningBorder,
          contentPadding = PaddingValues(10.dp),
        ) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = NexColors.Warning)
            Text(
              text = "Catatan Revisi Peninjau: ${existingRequest.decisionNote}",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextPrimary,
            )
          }
        }
      }

      localError?.takeIf { it.isNotBlank() }?.let { err ->
        Text(
          text = err,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.Error,
          modifier = Modifier.testTag("leave_hub_form_error"),
        )
      }

      Text("Jenis Cuti", style = MaterialTheme.typography.labelMedium, color = NexColors.TextSecondary)
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        activeTypes.forEach { lt ->
          FilterChip(
            selected = selectedTypeId == lt.id,
            onClick = {
              selectedTypeId = lt.id
              if (!lt.allowHalfDay) halfDay = HalfDayPeriod.FULL_DAY
            },
            label = { Text(lt.name, style = MaterialTheme.typography.labelSmall) },
            modifier = Modifier.heightIn(min = 48.dp).testTag("leave_hub_type_chip_${lt.code}"),
          )
        }
      }

      balanceHint?.let { bal ->
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("leave_hub_balance_hint"),
          backgroundColor = NexColors.PrimaryContainer,
          contentPadding = PaddingValues(10.dp),
        ) {
          val text = if (bal.hasLedgerData && bal.availableBalance != null) {
            "Saldo tersedia ${bal.leaveTypeName}: ${bal.availableBalance} hari (terpakai ${bal.permanentUsed ?: 0.0}, reservasi ${bal.pendingReserved ?: 0.0})."
          } else {
            "Kontrak Saldo Phase 03B (${bal.leaveTypeName}): menunggu data kuota dari Balance Engine 03B."
          }
          Text(text, style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        }
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = startDateText,
          onValueChange = { startDateText = it },
          label = { Text("Mulai (YYYY-MM-DD)") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("leave_hub_start_input"),
        )
        OutlinedTextField(
          value = endDateText,
          onValueChange = { endDateText = it },
          label = { Text("Selesai (YYYY-MM-DD)") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("leave_hub_end_input"),
        )
      }

      durationPreview?.let { (workDays, units) ->
        Text(
          text = "Estimasi durasi efektif: $workDays hari kerja ($units unit)",
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
          color = if (workDays > 0) NexColors.PrimaryDark else NexColors.Warning,
          modifier = Modifier.testTag("leave_hub_duration_preview"),
        )
      }

      if (effectiveAllowHalfDay) {
        Text("Durasi Harian", style = MaterialTheme.typography.labelMedium, color = NexColors.TextSecondary)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          HalfDayPeriod.entries.forEach { hp ->
            FilterChip(
              selected = halfDay == hp,
              onClick = { halfDay = hp },
              label = { Text(hp.label, style = MaterialTheme.typography.labelSmall) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("leave_hub_halfday_${hp.name}"),
            )
          }
        }
      }

      OutlinedTextField(
        value = reason,
        onValueChange = { reason = it },
        label = { Text("Alasan Pengajuan Cuti *") },
        minLines = 2,
        modifier = Modifier.fillMaxWidth().testTag("leave_hub_reason_input"),
      )
      OutlinedTextField(
        value = additionalNote,
        onValueChange = { additionalNote = it },
        label = { Text("Catatan Tambahan (opsional)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("leave_hub_note_input"),
      )
      OutlinedTextField(
        value = delegateName,
        onValueChange = { delegateName = it },
        label = { Text("Pengganti Tugas (opsional)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("leave_hub_delegate_input"),
      )

      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val docRequired = (selectedType?.requiresAttachment == true) ||
          (activePolicy?.requiresAttachment == true) ||
          (selectedType?.attachmentRequiredAfterDays != null && (durationPreview?.first ?: 0) > selectedType.attachmentRequiredAfterDays)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = if (docRequired) "Dokumen Pendukung Privat (Wajib)" else "Dokumen Pendukung Privat (Opsional)",
            style = MaterialTheme.typography.labelMedium,
            color = if (docRequired && attachments.isEmpty()) NexColors.Warning else NexColors.TextSecondary,
          )
          OutlinedButton(
            onClick = {
              runCatching { docPickerLauncher.launch(arrayOf("application/pdf", "image/jpeg", "image/png")) }
                .onFailure { localError = "Pemilih berkas sistem tidak tersedia di perangkat ini." }
            },
            modifier = Modifier.heightIn(min = 48.dp).testTag("leave_hub_pick_doc_btn"),
          ) {
            Icon(Icons.Outlined.AttachFile, contentDescription = "Lampirkan berkas privat")
            Text("Pilih Berkas", modifier = Modifier.padding(start = 4.dp))
          }
        }
        attachments.forEach { doc ->
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(doc.fileName, style = MaterialTheme.typography.labelMedium, color = NexColors.TextPrimary)
                Text("${doc.extension.uppercase()} • ${doc.sizeBytes} B • Storage Privat", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
              IconButton(
                onClick = { attachments = attachments.filterNot { it.id == doc.id } },
                modifier = Modifier.testTag("leave_hub_remove_doc_${doc.id}"),
              ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus lampiran ${doc.fileName}", tint = NexColors.Error)
              }
            }
          }
        }
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!isRevision) {
          OutlinedButton(
            onClick = {
              if (AttendanceDate.parseIso(startDateText.trim()) == null || AttendanceDate.parseIso(endDateText.trim()) == null) {
                localError = "Format tanggal wajib YYYY-MM-DD."
                return@OutlinedButton
              }
              onSubmit(
                LeaveRequestFormDraft(
                  leaveTypeId = selectedTypeId,
                  startDateIso = startDateText.trim(),
                  endDateIso = endDateText.trim(),
                  halfDayPeriod = halfDay,
                  reason = reason.trim(),
                  additionalNote = additionalNote.trim(),
                  delegateName = delegateName.trim(),
                  saveAsDraft = true,
                  editingRequestId = existingRequest?.id,
                  editingVersion = existingRequest?.version,
                  attachments = attachments,
                ),
              )
            },
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_hub_draft_btn"),
          ) {
            Text(if (isEditingDraft) "Perbarui Draft" else "Simpan Draft")
          }
        }
        Button(
          onClick = {
            if (AttendanceDate.parseIso(startDateText.trim()) == null || AttendanceDate.parseIso(endDateText.trim()) == null) {
              localError = "Format tanggal wajib YYYY-MM-DD."
              return@Button
            }
            onSubmit(
              LeaveRequestFormDraft(
                leaveTypeId = selectedTypeId,
                startDateIso = startDateText.trim(),
                endDateIso = endDateText.trim(),
                halfDayPeriod = halfDay,
                reason = reason.trim(),
                additionalNote = additionalNote.trim(),
                delegateName = delegateName.trim(),
                saveAsDraft = false,
                editingRequestId = existingRequest?.id,
                editingVersion = existingRequest?.version,
                attachments = attachments,
              ),
            )
          },
          modifier = Modifier.weight(1.2f).heightIn(min = 48.dp).testTag("leave_hub_submit_btn"),
          colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
        ) {
          Text(if (isRevision) "Kirim Revisi" else "Kirim Pengajuan", fontWeight = FontWeight.Bold)
        }
      }
      Spacer(modifier = Modifier.height(14.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaveDecisionSheet(
  request: LeaveManagedRequest,
  decision: String, // APPROVED, REJECTED, NEEDS_REVISION, CANCEL_APPROVED, CANCEL_REJECTED
  onDismiss: () -> Unit,
  onConfirm: (comment: String) -> Unit,
) {
  var comment by remember { mutableStateOf("") }
  var error by remember { mutableStateOf<String?>(null) }
  val requiresComment = decision == "REJECTED" || decision == "NEEDS_REVISION"
  val title = when (decision) {
    "APPROVED" -> "Setujui Pengajuan Cuti?"
    "REJECTED" -> "Tolak Pengajuan Cuti"
    "NEEDS_REVISION" -> "Kembalikan untuk Revisi"
    "CANCEL_APPROVED" -> "Setujui Pembatalan Cuti?"
    else -> "Tolak Pembatalan Cuti?"
  }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
      Text("${request.employeeName} • ${request.leaveTypeName} • ${request.startDate.toIsoString()} s.d. ${request.endDate.toIsoString()}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      error?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = NexColors.Error, modifier = Modifier.testTag("leave_decision_error"))
      }
      OutlinedTextField(
        value = comment,
        onValueChange = { comment = it },
        label = {
          Text(
            when (decision) {
              "REJECTED" -> "Alasan Penolakan *"
              "NEEDS_REVISION" -> "Catatan Revisi untuk Karyawan *"
              else -> "Catatan (opsional)"
            },
          )
        },
        minLines = 2,
        modifier = Modifier.fillMaxWidth().testTag("leave_decision_comment_input"),
      )
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
          Text("Batal")
        }
        Button(
          onClick = {
            if (requiresComment && comment.trim().isEmpty()) {
              error = if (decision == "NEEDS_REVISION") "Catatan revisi wajib diisi." else "Alasan penolakan wajib diisi."
              return@Button
            }
            onConfirm(comment.trim())
          },
          modifier = Modifier.weight(1.4f).heightIn(min = 48.dp).testTag("leave_decision_confirm_btn"),
          colors = ButtonDefaults.buttonColors(
            containerColor = when (decision) {
              "REJECTED" -> NexColors.Error
              "NEEDS_REVISION" -> NexColors.Warning
              else -> NexColors.Primary
            },
          ),
        ) {
          Text("Konfirmasi")
        }
      }
      Spacer(modifier = Modifier.height(14.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaveTypeFormSheet(
  tenantId: String,
  existing: LeaveTypeConfig?,
  effectiveDefault: AttendanceDate,
  onDismiss: () -> Unit,
  onSave: (LeaveTypeConfig) -> Unit,
) {
  var code by remember(existing) { mutableStateOf(existing?.code.orEmpty()) }
  var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
  var description by remember(existing) { mutableStateOf(existing?.description.orEmpty()) }
  var tier by remember(existing) { mutableStateOf(existing?.categoryTier ?: LeaveCategoryTier.CUSTOM) }
  var isPaid by remember(existing) { mutableStateOf(existing?.isPaid ?: true) }
  var usesBalance by remember(existing) { mutableStateOf(existing?.usesBalance ?: false) }
  var allowHalfDay by remember(existing) { mutableStateOf(existing?.allowHalfDay ?: false) }
  var requiresAttachment by remember(existing) { mutableStateOf(existing?.requiresAttachment ?: false) }
  var requiresApproval by remember(existing) { mutableStateOf(existing?.requiresApproval ?: true) }
  var error by remember { mutableStateOf<String?>(null) }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(if (existing == null) "Tambah Jenis Cuti" else "Ubah Jenis Cuti", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
      error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = NexColors.Error) }
      OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode (unik per tenant) *") }, enabled = existing == null, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("leave_type_code_input"))
      OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Jenis Cuti *") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("leave_type_name_input"))
      OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Deskripsi") }, modifier = Modifier.fillMaxWidth())
      Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LeaveCategoryTier.entries.forEach { ct ->
          FilterChip(selected = tier == ct, onClick = { tier = ct }, label = { Text(ct.label, style = MaterialTheme.typography.labelSmall) }, modifier = Modifier.heightIn(min = 48.dp))
        }
      }
      ToggleRow("Cuti Berbayar", isPaid) { isPaid = it }
      ToggleRow("Memotong Saldo Cuti", usesBalance) { usesBalance = it }
      ToggleRow("Izinkan Setengah Hari", allowHalfDay) { allowHalfDay = it }
      ToggleRow("Wajib Dokumen Pendukung", requiresAttachment) { requiresAttachment = it }
      ToggleRow("Wajib Persetujuan Berjenjang", requiresApproval) { requiresApproval = it }
      Button(
        onClick = {
          if (code.trim().isEmpty() || name.trim().isEmpty()) {
            error = "Kode dan nama wajib diisi."
            return@Button
          }
          onSave(
            LeaveTypeConfig(
              id = existing?.id.orEmpty(),
              tenantId = tenantId,
              code = code.trim().uppercase(),
              name = name.trim(),
              description = description.trim(),
              categoryTier = tier,
              isPaid = isPaid,
              isActive = existing?.isActive ?: true,
              usesBalance = usesBalance,
              allowHalfDay = allowHalfDay,
              requiresAttachment = requiresAttachment,
              requiresApproval = requiresApproval,
              effectiveFrom = existing?.effectiveFrom ?: effectiveDefault,
              effectiveTo = existing?.effectiveTo,
              referencedByTransactionsCount = existing?.referencedByTransactionsCount ?: 0,
            ),
          )
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("leave_type_save_btn"),
        colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
      ) {
        Text("Simpan Jenis Cuti", fontWeight = FontWeight.Bold)
      }
      Spacer(modifier = Modifier.height(14.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeavePolicyFormSheet(
  tenantId: String,
  leaveType: LeaveTypeConfig,
  effectiveDefault: AttendanceDate,
  onDismiss: () -> Unit,
  onSave: (LeavePolicyFoundation) -> Unit,
) {
  var policyName by remember { mutableStateOf("Kebijakan ${leaveType.name}") }
  var sourceRef by remember { mutableStateOf("Draft internal — verifikasi Legal/HR diperlukan") }
  var minNoticeText by remember { mutableStateOf("0") }
  var minTenureText by remember { mutableStateOf("0") }
  var maxConsecutiveText by remember { mutableStateOf("") }
  var maxPastText by remember { mutableStateOf("7") }
  var allowPast by remember { mutableStateOf(false) }
  var includeWeekends by remember { mutableStateOf(false) }
  var includeHolidays by remember { mutableStateOf(false) }
  var allowHalfDay by remember { mutableStateOf(leaveType.allowHalfDay) }
  var requiresAttachment by remember { mutableStateOf(leaveType.requiresAttachment) }
  var requiresApproval by remember { mutableStateOf(leaveType.requiresApproval) }
  var allowNegativeBalance by remember { mutableStateOf(false) }
  var verified by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text("Versi Kebijakan Baru: ${leaveType.name}", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
      error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = NexColors.Error) }
      OutlinedTextField(value = policyName, onValueChange = { policyName = it }, label = { Text("Nama Kebijakan *") }, modifier = Modifier.fillMaxWidth().testTag("leave_policy_name_input"))
      OutlinedTextField(value = sourceRef, onValueChange = { sourceRef = it }, label = { Text("Referensi Regulasi / Internal") }, modifier = Modifier.fillMaxWidth())
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = minNoticeText,
          onValueChange = { minNoticeText = it.filter { ch -> ch.isDigit() } },
          label = { Text("Min. Notice (hari)") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("leave_policy_notice_input"),
        )
        OutlinedTextField(
          value = minTenureText,
          onValueChange = { minTenureText = it.filter { ch -> ch.isDigit() } },
          label = { Text("Min. Masa Kerja (bln)") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("leave_policy_tenure_input"),
        )
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = maxConsecutiveText,
          onValueChange = { maxConsecutiveText = it.filter { ch -> ch.isDigit() } },
          label = { Text("Maks. Beruntun (hari)") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("leave_policy_max_consecutive_input"),
        )
        if (allowPast) {
          OutlinedTextField(
            value = maxPastText,
            onValueChange = { maxPastText = it.filter { ch -> ch.isDigit() } },
            label = { Text("Maks. Backdate (hari)") },
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("leave_policy_max_past_input"),
          )
        }
      }
      ToggleRow("Izinkan Pengajuan Tanggal Lampau", allowPast) { allowPast = it }
      ToggleRow("Sertakan Akhir Pekan dalam Hitungan", includeWeekends) { includeWeekends = it }
      ToggleRow("Sertakan Hari Libur Resmi dalam Hitungan", includeHolidays) { includeHolidays = it }
      ToggleRow("Izinkan Cuti Setengah Hari", allowHalfDay) { allowHalfDay = it }
      ToggleRow("Wajib Lampiran Dokumen Privat", requiresAttachment) { requiresAttachment = it }
      ToggleRow("Wajib Persetujuan Atasan/HR", requiresApproval) { requiresApproval = it }
      ToggleRow("Izinkan Saldo Negatif (Overdraft)", allowNegativeBalance) { allowNegativeBalance = it }
      ToggleRow("Sudah Diverifikasi Tim Legal & HR", verified) { verified = it }
      Button(
        onClick = {
          if (policyName.trim().isEmpty()) {
            error = "Nama kebijakan wajib diisi."
            return@Button
          }
          onSave(
            LeavePolicyFoundation(
              id = "",
              tenantId = tenantId,
              leaveTypeId = leaveType.id,
              version = 0,
              policyName = policyName.trim(),
              sourceTier = if (leaveType.categoryTier == LeaveCategoryTier.STATUTORY) LeavePolicySourceTier.STATUTORY_MINIMUM else LeavePolicySourceTier.COMPANY_POLICY,
              sourceReference = sourceRef.trim(),
              effectiveFrom = effectiveDefault,
              minNoticeDays = minNoticeText.toIntOrNull() ?: 0,
              minTenureMonths = minTenureText.toIntOrNull() ?: 0,
              maxConsecutiveDays = maxConsecutiveText.toIntOrNull(),
              includeWeekends = includeWeekends,
              includePublicHolidays = includeHolidays,
              allowHalfDay = allowHalfDay,
              allowNegativeBalance = allowNegativeBalance,
              requiresAttachment = requiresAttachment,
              requiresApproval = requiresApproval,
              allowPastDateRequests = allowPast,
              maxPastDays = if (allowPast) (maxPastText.toIntOrNull() ?: 7) else 0,
              legalVerificationStatus = if (verified) LeaveLegalVerificationStatus.VERIFIED else LeaveLegalVerificationStatus.NEEDS_LEGAL_CONFIGURATION,
            ),
          )
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("leave_policy_save_btn"),
        colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
      ) {
        Text("Simpan Versi Kebijakan", fontWeight = FontWeight.Bold)
      }
      Spacer(modifier = Modifier.height(14.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaveRequestDetailSheet(
  request: LeaveManagedRequest,
  balanceRef: LeaveBalanceIntegrationRef?,
  history: List<LeaveStatusHistoryEntry>,
  canViewDocuments: Boolean,
  canDeactivateOwnOrHrDocs: Boolean,
  onVerifyDocumentAccess: (LeaveManagedRequest, onResult: (Result<List<LeaveDocumentRecord>>) -> Unit) -> Unit,
  onDeactivateDocument: (requestId: String, documentId: String, onResult: (Result<Unit>) -> Unit) -> Unit,
  onDismiss: () -> Unit,
) {
  var docFeedback by remember(request.id) { mutableStateOf<String?>(null) }
  var verifiedDocs by remember(request.id) { mutableStateOf<List<LeaveDocumentRecord>?>(null) }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 12.dp)
        .testTag("leave_detail_sheet"),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "${request.leaveTypeName} • ${request.requestNumber}",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Text(
            text = "${request.employeeName} (${request.departmentName}) • Rev #${request.revisionNumber} • v${request.version}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
        NexStatusBadge(
          text = request.status.label,
          style = when (request.status) {
            LeaveLifecycleStatus.APPROVED -> NexBadgeStyle.Success
            LeaveLifecycleStatus.REJECTED, LeaveLifecycleStatus.CANCELLED, LeaveLifecycleStatus.WITHDRAWN -> NexBadgeStyle.Error
            LeaveLifecycleStatus.PENDING_APPROVAL, LeaveLifecycleStatus.AWAITING_DOCUMENT, LeaveLifecycleStatus.CANCEL_REQUESTED, LeaveLifecycleStatus.NEEDS_REVISION -> NexBadgeStyle.Warning
            else -> NexBadgeStyle.Info
          },
        )
      }

      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "Tanggal: ${request.startDate.toIsoString()} s.d. ${request.endDate.toIsoString()} (${request.halfDayPeriod.label})",
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
          )
          Text(
            text = "Durasi Efektif: ${request.workingDaysCount} hari kerja (${request.durationUnits} unit)",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextSecondary,
          )
          Text(
            text = "Sinkronisasi Absensi (02E): ${request.attendanceSyncStatus.label}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.PrimaryDark,
          )
          balanceRef?.let { ref ->
            Text(
              text = "Saldo Phase 03B: ${ref.contractStatus.label} (res ${ref.reservedUnits}, pakai ${ref.consumedUnits}, lepas ${ref.releasedUnits})",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextSecondary,
            )
          }
          if (request.reason.isNotBlank()) {
            Text("Alasan: ${request.reason}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          }
          if (request.decisionNote.isNotBlank()) {
            Text("Catatan Peninjau: ${request.decisionNote}", style = MaterialTheme.typography.bodySmall, color = NexColors.Warning)
          }
        }
      }

      Text("Jejak Persetujuan Berjenjang", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
      if (request.approvalSteps.isEmpty()) {
        Text("Tidak memerlukan tahap persetujuan berjenjang.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
      } else {
        request.approvalSteps.forEach { step ->
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                  text = "Tahap ${step.levelNo}: ${step.approverRole}",
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                  text = step.decision,
                  style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                  color = when (step.decision) {
                    "APPROVED" -> NexColors.Success
                    "REJECTED" -> NexColors.Error
                    "NEEDS_REVISION" -> NexColors.Warning
                    else -> NexColors.TextMuted
                  },
                )
              }
              if (step.delegatedFromUserId != null) {
                Text("Melalui delegasi wewenang resmi (Workflow 09D)", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
              }
              if (step.comment.isNotBlank()) {
                Text("Catatan: ${step.comment}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
            }
          }
        }
      }

      Text("Dokumen Pendukung Privat", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
      if (!canViewDocuments) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.TextMuted)
          Text("Anda tidak berwenang membuka dokumen medis/privat pengajuan ini.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
        }
      } else {
        val activeDocs = (verifiedDocs ?: request.documents).filter { it.isActive }
        if (activeDocs.isEmpty()) {
          Text("Tidak ada dokumen aktif terlampir.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
        } else {
          OutlinedButton(
            onClick = {
              onVerifyDocumentAccess(request) { res ->
                res.fold(
                  onSuccess = { docs ->
                    verifiedDocs = docs
                    docFeedback = "Akses privat terverifikasi (${docs.size} berkas) & tercatat pada audit log."
                  },
                  onFailure = { docFeedback = it.message },
                )
              }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("leave_detail_verify_docs_btn"),
          ) {
            Icon(Icons.Outlined.VerifiedUser, contentDescription = "Verifikasi akses dokumen privat")
            Text("Verifikasi Akses Privat (${activeDocs.size} Berkas)", modifier = Modifier.padding(start = 6.dp))
          }
          docFeedback?.let { msg ->
            Text(msg, style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark, modifier = Modifier.testTag("leave_detail_doc_feedback"))
          }
          activeDocs.forEach { doc ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(doc.fileName, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                  Text("${doc.mimeType} • ${doc.sizeBytes} B • SHA256:${doc.sha256Hash.take(10)}...", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                }
                if (canDeactivateOwnOrHrDocs) {
                  TextButton(
                    onClick = {
                      onDeactivateDocument(request.id, doc.id) { res ->
                        res.fold(
                          onSuccess = {
                            verifiedDocs = (verifiedDocs ?: request.documents).filterNot { it.id == doc.id }
                            docFeedback = "Dokumen ${doc.fileName} dinonaktifkan secara aman."
                          },
                          onFailure = { docFeedback = it.message },
                        )
                      }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("leave_detail_deactivate_doc_${doc.id}"),
                  ) {
                    Text("Nonaktifkan", color = NexColors.Error)
                  }
                }
              }
            }
          }
        }
      }

      if (history.isNotEmpty()) {
        Text("Riwayat Status", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
        history.forEach { h ->
          Text(
            text = "• ${h.previousStatus?.name ?: "NEW"} -> ${h.newStatus.name} (${h.actorRole}): ${h.comment.ifBlank { "-" }}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextSecondary,
          )
        }
      }

      OutlinedButton(
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("leave_detail_close_btn"),
      ) {
        Text("Tutup")
      }
      Spacer(modifier = Modifier.height(14.dp))
    }
  }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
    Switch(
      checked = checked,
      onCheckedChange = onChange,
      modifier = Modifier.minimumInteractiveComponentSize(),
    )
  }
}

private fun readDocumentFromUri(
  context: Context,
  uri: Uri,
  tenantId: String,
  employeeId: String,
  requestId: String,
  uploaderId: String,
): Result<LeaveDocumentRecord> = runCatching {
  val cr = context.contentResolver
  val mime = cr.getType(uri)?.lowercase() ?: error("Tipe MIME dokumen tidak dapat dikenali.")
  var displayName = "dokumen_${System.currentTimeMillis()}"
  cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
    if (idx >= 0 && cursor.moveToFirst()) {
      displayName = cursor.getString(idx) ?: displayName
    }
  }
  val ext = displayName.substringAfterLast('.', missingDelimiterValue = "").lowercase().ifBlank {
    when (mime) {
      "application/pdf" -> "pdf"
      "image/png" -> "png"
      "image/jpeg" -> "jpg"
      else -> ""
    }
  }
  val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: error("Gagal membaca isi berkas.")
  require(bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024) { "Ukuran dokumen harus antara 1 byte dan 5 MB." }
  val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
  val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
  val path = "leave-attachments/$tenantId/$employeeId/$requestId/${UUID.randomUUID()}_$safeName"
  LeaveDocumentRecord(
    id = "ldoc-${UUID.randomUUID()}",
    tenantId = tenantId,
    leaveRequestId = requestId,
    employeeId = employeeId,
    fileName = safeName,
    extension = ext,
    mimeType = mime,
    sizeBytes = bytes.size.toLong(),
    storagePath = path,
    sha256Hash = digest,
    isPrivate = true,
    isActive = true,
    uploadedByUserId = uploaderId,
    uploadedAtEpochMs = System.currentTimeMillis(),
  )
}
