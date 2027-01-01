package com.example.feature.relations.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.feature.relations.ErCaseItem
import com.example.feature.relations.ErDisciplinaryDecisionType
import com.example.feature.relations.ErOptionItem

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateInvestigationDialog(
  cases: List<ErCaseItem>,
  onDismiss: () -> Unit,
  onCreate: (String, String, String) -> Unit,
) {
  var caseId by remember(cases) { mutableStateOf(cases.firstOrNull()?.id.orEmpty()) }
  var scope by remember { mutableStateOf("") }
  var allegation by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buka Investigasi Internal") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          cases.take(4).forEach { c ->
            FilterChip(selected = caseId == c.id, onClick = { caseId = c.id }, label = { Text(c.caseNumber.ifBlank { c.title.take(12) }) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = scope, onValueChange = { scope = it }, label = { Text("Ruang Lingkup") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = allegation, onValueChange = { allegation = it }, label = { Text("Ringkasan Dugaan") }, minLines = 3, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(onClick = { onCreate(caseId, scope, allegation); onDismiss() }, enabled = caseId.isNotBlank() && scope.trim().length >= 5 && allegation.trim().length >= 10, modifier = Modifier.heightIn(min = 48.dp)) { Text("Buat") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FindingDialog(
  isRevision: Boolean,
  onDismiss: () -> Unit,
  onSave: (String, String, String) -> Unit,
) {
  var summary by remember { mutableStateOf("") }
  var determination by remember { mutableStateOf("UNVERIFIED") }
  var reason by remember { mutableStateOf("") }
  val statuses = listOf("UNVERIFIED", "SUBSTANTIATED", "PARTIALLY_SUBSTANTIATED", "UNSUBSTANTIATED")

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (isRevision) "Buat Revisi Temuan" else "Tambah Temuan Investigasi") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          statuses.forEach { st ->
            FilterChip(selected = determination == st, onClick = { determination = st }, label = { Text(st) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = summary, onValueChange = { summary = it }, label = { Text("Ringkasan Temuan") }, minLines = 3, modifier = Modifier.fillMaxWidth())
        if (isRevision) {
          OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Alasan Revisi (Wajib)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(summary, determination, reason); onDismiss() },
        enabled = summary.trim().length >= 10 && (!isRevision || reason.trim().length >= 5),
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UploadEvidenceDialog(
  cases: List<ErCaseItem>,
  onDismiss: () -> Unit,
  onRequestUpload: (String, String, String, Long, String) -> Unit,
) {
  var caseId by remember(cases) { mutableStateOf(cases.firstOrNull()?.id.orEmpty()) }
  var filename by remember { mutableStateOf("bukti_kasus.pdf") }
  var mimeType by remember { mutableStateOf("application/pdf") }
  var sizeStr by remember { mutableStateOf("102400") }
  var desc by remember { mutableStateOf("") }
  val mimes = listOf("application/pdf", "image/png", "image/jpeg", "text/plain")

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Siapkan Unggah Bukti Privat") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Bucket privat er-case-evidence • maks 10 MB • signed upload URL berbatas waktu.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          cases.take(4).forEach { c ->
            FilterChip(selected = caseId == c.id, onClick = { caseId = c.id }, label = { Text(c.caseNumber.ifBlank { c.title.take(12) }) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = filename, onValueChange = { filename = it }, label = { Text("Nama File") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          mimes.forEach { m ->
            FilterChip(selected = mimeType == m, onClick = { mimeType = m }, label = { Text(m.substringAfter('/')) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = sizeStr, onValueChange = { sizeStr = it.filter(Char::isDigit) }, label = { Text("Ukuran (byte, maks 10485760)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Deskripsi Bukti") }, minLines = 2, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = { onRequestUpload(caseId, filename, mimeType, sizeStr.toLongOrNull() ?: 0L, desc); onDismiss() },
        enabled = caseId.isNotBlank() && filename.trim().length >= 3,
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Buat Upload URL") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateMediationDialog(
  cases: List<ErCaseItem>,
  onDismiss: () -> Unit,
  onCreate: (String, String, String) -> Unit,
) {
  var caseId by remember(cases) { mutableStateOf(cases.firstOrNull()?.id.orEmpty()) }
  var scheduledIso by remember { mutableStateOf("2027-01-15T09:00:00Z") }
  var notes by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Jadwalkan Mediasi Internal") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Hanya untuk mediasi internal, bukan pengganti bipartit/tripartit/PHI resmi.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          cases.take(4).forEach { c ->
            FilterChip(selected = caseId == c.id, onClick = { caseId = c.id }, label = { Text(c.caseNumber.ifBlank { c.title.take(12) }) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = scheduledIso, onValueChange = { scheduledIso = it }, label = { Text("Jadwal ISO-8601") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Catatan / Agenda") }, minLines = 2, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(onClick = { onCreate(caseId, scheduledIso, notes); onDismiss() }, enabled = caseId.isNotBlank() && scheduledIso.trim().length >= 10, modifier = Modifier.heightIn(min = 48.dp)) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateDisciplinaryDialog(
  cases: List<ErCaseItem>,
  employees: List<ErOptionItem>,
  onDismiss: () -> Unit,
  onCreate: (String, String, String, String, String, String) -> Unit,
) {
  var caseId by remember(cases) { mutableStateOf(cases.firstOrNull()?.id.orEmpty()) }
  var empId by remember(employees) { mutableStateOf(employees.firstOrNull()?.id.orEmpty()) }
  var allegation by remember { mutableStateOf("") }
  var policyRef by remember { mutableStateOf("") }
  var finding by remember { mutableStateOf("") }
  var recommendation by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Catat Kasus Disiplin (Non-Otomatis)") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tidak ada sanksi atau potongan payroll otomatis.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          cases.take(4).forEach { c -> FilterChip(selected = caseId == c.id, onClick = { caseId = c.id }, label = { Text(c.caseNumber.ifBlank { "Kasus" }) }, modifier = Modifier.heightIn(min = 48.dp)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          employees.take(4).forEach { e -> FilterChip(selected = empId == e.id, onClick = { empId = e.id }, label = { Text(e.name) }, modifier = Modifier.heightIn(min = 48.dp)) }
        }
        OutlinedTextField(value = allegation, onValueChange = { allegation = it }, label = { Text("Dugaan") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = policyRef, onValueChange = { policyRef = it }, label = { Text("Acuan Kebijakan / PP / PKB") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = finding, onValueChange = { finding = it }, label = { Text("Temuan (Terpisah)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = recommendation, onValueChange = { recommendation = it }, label = { Text("Rekomendasi (Terpisah)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(onClick = { onCreate(caseId, empId, allegation, policyRef, finding, recommendation); onDismiss() }, enabled = caseId.isNotBlank() && empId.isNotBlank() && allegation.trim().length >= 10, modifier = Modifier.heightIn(min = 48.dp)) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordDisciplinaryDecisionDialog(
  onDismiss: () -> Unit,
  onSave: (ErDisciplinaryDecisionType, String) -> Unit,
) {
  var decisionType by remember { mutableStateOf(ErDisciplinaryDecisionType.NO_ACTION) }
  var summary by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Keputusan Administratif Disiplin") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          ErDisciplinaryDecisionType.entries.forEach { d ->
            FilterChip(selected = decisionType == d, onClick = { decisionType = d }, label = { Text(d.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = summary, onValueChange = { summary = it }, label = { Text("Ringkasan Keputusan Resmi") }, minLines = 3, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(onClick = { onSave(decisionType, summary); onDismiss() }, enabled = summary.trim().length >= 10, modifier = Modifier.heightIn(min = 48.dp)) { Text("Catat Permanen") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateCapaDialog(
  cases: List<ErCaseItem>,
  onDismiss: () -> Unit,
  onCreate: (String, String?, String, String) -> Unit,
) {
  var kind by remember { mutableStateOf("CORRECTIVE") }
  var caseId by remember { mutableStateOf(cases.firstOrNull()?.id) }
  var title by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tambah Tindakan Korektif / Preventif") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          FilterChip(selected = kind == "CORRECTIVE", onClick = { kind = "CORRECTIVE" }, label = { Text("Korektif") }, modifier = Modifier.heightIn(min = 48.dp))
          FilterChip(selected = kind == "PREVENTIVE", onClick = { kind = "PREVENTIVE" }, label = { Text("Preventif") }, modifier = Modifier.heightIn(min = 48.dp))
        }
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Tindakan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Deskripsi Rencana") }, minLines = 2, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(onClick = { onCreate(kind, caseId, title, description); onDismiss() }, enabled = title.trim().length >= 5, modifier = Modifier.heightIn(min = 48.dp)) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}
