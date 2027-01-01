package com.example.feature.documents.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.feature.documents.DocOptionItem
import com.example.feature.documents.DocVerificationStatus
import com.example.feature.documents.DocumentCategoryItem
import com.example.feature.documents.DocumentTenantSettings
import com.example.feature.documents.EmployeeDocumentItem

@Composable
internal fun DocumentSettingsDialog(
  initial: DocumentTenantSettings,
  onDismiss: () -> Unit,
  onSave: (DocumentTenantSettings) -> Unit,
) {
  var maxMbText by remember(initial) { mutableStateOf((initial.maxFileSizeBytes / 1_048_576L).coerceIn(1L, 10L).toString()) }
  var ttlText by remember(initial) { mutableStateOf(initial.signedUrlTtlSeconds.coerceIn(30, 120).toString()) }
  var pkwtMonthsText by remember(initial) { mutableStateOf(initial.pkwtMaxMonthsAdvisory.toString()) }
  var legalReviewPkwt by remember(initial) { mutableStateOf(initial.legalReviewRequiredForPkwt) }
  var providerCode by remember(initial) { mutableStateOf(initial.signatureProviderCode) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kebijakan Dokumen & Kontrak") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          "Guardrail tetap aktif: tidak ada perpanjangan otomatis, pemutusan otomatis, atau pemrosesan kompensasi payroll otomatis.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = maxMbText,
          onValueChange = { maxMbText = it.filter(Char::isDigit) },
          label = { Text("Batas ukuran file privat (MB, 1–10)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("doc_settings_max_mb_input"),
        )
        OutlinedTextField(
          value = ttlText,
          onValueChange = { ttlText = it.filter(Char::isDigit) },
          label = { Text("TTL signed URL (detik, 30–120)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("doc_settings_ttl_input"),
        )
        OutlinedTextField(
          value = pkwtMonthsText,
          onValueChange = { pkwtMonthsText = it.filter(Char::isDigit) },
          label = { Text("Ambang durasi advisory PKWT (bulan)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = providerCode,
          onValueChange = { providerCode = it },
          label = { Text("Kode provider tanda tangan digital") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Wajib tinjauan hukum untuk PKWT", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
          Switch(checked = legalReviewPkwt, onCheckedChange = { legalReviewPkwt = it })
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val maxMb = maxMbText.toLongOrNull() ?: 10L
          val ttl = ttlText.toIntOrNull() ?: 120
          val pkwtMonths = pkwtMonthsText.toIntOrNull() ?: 60
          onSave(
            initial.copy(
              maxFileSizeBytes = maxMb * 1_048_576L,
              signedUrlTtlSeconds = ttl,
              pkwtMaxMonthsAdvisory = pkwtMonths,
              legalReviewRequiredForPkwt = legalReviewPkwt,
              signatureProviderCode = providerCode.trim().ifBlank { "NOT_CONFIGURED" },
              autoRenewalBlocked = true,
              autoTerminationBlocked = true,
              autoPayrollCompBlocked = true,
            ),
          )
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("doc_settings_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UploadDocumentDialog(
  existingDoc: EmployeeDocumentItem?,
  categories: List<DocumentCategoryItem>,
  employees: List<DocOptionItem>,
  isHrAdmin: Boolean,
  onDismiss: () -> Unit,
  onSubmit: (
    documentId: String?,
    ownerEmployeeId: String?,
    categoryId: String?,
    title: String,
    description: String,
    documentNumber: String,
    tags: List<String>,
    expiryDate: String?,
    filename: String,
    mimeType: String,
    sizeBytes: Long,
    changeReason: String,
  ) -> Unit,
) {
  var selectedCategoryId by remember(existingDoc) { mutableStateOf(existingDoc?.categoryId ?: categories.firstOrNull()?.id.orEmpty()) }
  var selectedEmployeeId by remember(existingDoc) { mutableStateOf(existingDoc?.ownerEmployeeId.orEmpty()) }
  var title by remember(existingDoc) { mutableStateOf(existingDoc?.title.orEmpty()) }
  var description by remember(existingDoc) { mutableStateOf(existingDoc?.description.orEmpty()) }
  var docNumber by remember(existingDoc) { mutableStateOf(existingDoc?.documentNumber.orEmpty()) }
  var tagsText by remember(existingDoc) { mutableStateOf(existingDoc?.tags?.joinToString(", ").orEmpty()) }
  var expiryDate by remember(existingDoc) { mutableStateOf(existingDoc?.expiryDate.orEmpty()) }
  var filename by remember { mutableStateOf(existingDoc?.originalFilename.orEmpty()) }
  var mimeType by remember { mutableStateOf("application/pdf") }
  var sizeBytesText by remember { mutableStateOf("262144") }
  var changeReason by remember { mutableStateOf(if (existingDoc != null) "Pembaruan versi dokumen" else "Unggahan awal") }

  val mimeOptions = listOf(
    "application/pdf" to "PDF",
    "image/jpeg" to "JPEG",
    "image/png" to "PNG",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "DOCX",
  )

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existingDoc == null) "Unggah Dokumen Privat" else "Versi Baru: v${existingDoc.currentVersionNo + 1}") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          "Metadata file divalidasi di server (maks 10 MB). Mengganti dokumen terverifikasi membuat versi baru berstatus Menunggu.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (existingDoc == null && categories.isNotEmpty()) {
          Text("Kategori", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            categories.take(8).forEach { cat ->
              FilterChip(
                selected = selectedCategoryId == cat.id,
                onClick = { selectedCategoryId = cat.id },
                label = { Text(cat.name) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        if (existingDoc == null && isHrAdmin && employees.isNotEmpty()) {
          Text("Pemilik Dokumen (opsional: kosong = milik sendiri)", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
              selected = selectedEmployeeId.isBlank(),
              onClick = { selectedEmployeeId = "" },
              label = { Text("Diri Sendiri") },
              modifier = Modifier.heightIn(min = 48.dp),
            )
            employees.take(6).forEach { emp ->
              FilterChip(
                selected = selectedEmployeeId == emp.id,
                onClick = { selectedEmployeeId = emp.id },
                label = { Text(emp.name.ifBlank { emp.id.take(8) }) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Judul dokumen") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("doc_upload_title_input"),
        )
        OutlinedTextField(
          value = docNumber,
          onValueChange = { docNumber = it },
          label = { Text("Nomor dokumen (opsional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Deskripsi singkat") },
          maxLines = 2,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = filename,
          onValueChange = { filename = it },
          label = { Text("Nama file (contoh: ktp_budi.pdf)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("doc_upload_filename_input"),
        )
        Text("Tipe File (MIME Allowlist)", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          mimeOptions.forEach { (mime, lbl) ->
            FilterChip(
              selected = mimeType == mime,
              onClick = { mimeType = mime },
              label = { Text(lbl) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        OutlinedTextField(
          value = sizeBytesText,
          onValueChange = { sizeBytesText = it.filter(Char::isDigit) },
          label = { Text("Ukuran file (bytes, maks 10485760)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = expiryDate,
          onValueChange = { expiryDate = it },
          label = { Text("Tanggal kedaluwarsa (YYYY-MM-DD, opsional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = tagsText,
          onValueChange = { tagsText = it },
          label = { Text("Tag (pisahkan koma)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = changeReason,
          onValueChange = { changeReason = it },
          label = { Text("Alasan unggah / revisi") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(
            existingDoc?.id,
            selectedEmployeeId.ifBlank { null },
            selectedCategoryId.ifBlank { null },
            title,
            description,
            docNumber,
            tagsText.split(",").map(String::trim).filter(String::isNotBlank),
            expiryDate.ifBlank { null },
            filename,
            mimeType,
            sizeBytesText.toLongOrNull() ?: 0L,
            changeReason,
          )
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("doc_upload_submit_btn"),
      ) { Text("Siapkan Signed URL") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VerifyDocumentDialog(
  doc: EmployeeDocumentItem,
  onDismiss: () -> Unit,
  onSubmit: (DocVerificationStatus, String) -> Unit,
) {
  var decision by remember { mutableStateOf(DocVerificationStatus.VERIFIED) }
  var notes by remember { mutableStateOf("") }
  val options = listOf(
    DocVerificationStatus.UNDER_REVIEW,
    DocVerificationStatus.VERIFIED,
    DocVerificationStatus.REJECTED,
    DocVerificationStatus.REQUIRES_REVISION,
  )

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Verifikasi: ${doc.title}") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Verifikasi mandiri oleh pemilik dokumen diblokir oleh kebijakan server.", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          options.forEach { st ->
            FilterChip(
              selected = decision == st,
              onClick = { decision = st },
              label = { Text(st.label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        OutlinedTextField(
          value = notes,
          onValueChange = { notes = it },
          label = { Text("Catatan verifikator") },
          maxLines = 3,
          modifier = Modifier.fillMaxWidth().testTag("doc_verify_notes_input"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(decision, notes)
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("doc_verify_submit_btn"),
      ) { Text("Simpan Keputusan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RetentionActionDialog(
  doc: EmployeeDocumentItem,
  onDismiss: () -> Unit,
  onSubmit: (String, String) -> Unit,
) {
  var actionType by remember { mutableStateOf(if (doc.legalHold) "LEGAL_HOLD_RELEASED" else "ARCHIVE") }
  var reason by remember { mutableStateOf("") }
  val actions = listOf(
    "ARCHIVE" to "Arsipkan",
    "RESTORE" to "Pulihkan",
    "LEGAL_HOLD_SET" to "Pasang Legal Hold",
    "LEGAL_HOLD_RELEASED" to "Lepas Legal Hold",
    "SOFT_DELETED" to "Hapus Lunak",
  )

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Retensi / Legal Hold") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          "Dokumen: ${doc.title} • Legal Hold: ${if (doc.legalHold) "AKTIF" else "Tidak"}",
          style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          actions.forEach { (code, lbl) ->
            FilterChip(
              selected = actionType == code,
              onClick = { actionType = code },
              label = { Text(lbl) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        OutlinedTextField(
          value = reason,
          onValueChange = { reason = it },
          label = { Text("Alasan retensi / dasar hukum") },
          maxLines = 3,
          modifier = Modifier.fillMaxWidth().testTag("doc_retention_reason_input"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(actionType, reason)
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("doc_retention_submit_btn"),
      ) { Text("Jalankan Aksi") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
