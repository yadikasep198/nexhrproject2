package com.example.feature.compliance.ui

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.feature.compliance.AuditSeverity
import com.example.feature.compliance.AuditStatus
import com.example.feature.compliance.CapaStatus
import com.example.feature.compliance.ComplianceAuditItem
import com.example.feature.compliance.ComplianceCapaItem
import com.example.feature.compliance.ComplianceDomainCategory
import com.example.feature.compliance.ComplianceObligationItem
import com.example.feature.compliance.ComplianceObligationStatus
import com.example.feature.compliance.ComplianceOptionItem
import com.example.feature.compliance.ComplianceRecurrence
import com.example.feature.compliance.ComplianceTenantSettings
import com.example.feature.compliance.PolicyAudienceScope
import com.example.feature.compliance.PolicyCategory
import com.example.feature.compliance.RegulatoryImpactItem
import java.time.LocalDate

@Composable
internal fun ComplianceSettingsDialog(
  initial: ComplianceTenantSettings,
  onDismiss: () -> Unit,
  onSave: (ComplianceTenantSettings) -> Unit,
) {
  var maxMbText by remember(initial) { mutableStateOf((initial.maxEvidenceSizeBytes / 1_048_576L).coerceIn(1L, 10L).toString()) }
  var ttlText by remember(initial) { mutableStateOf(initial.signedUrlTtlSeconds.coerceIn(30, 120).toString()) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Pengaturan Kepatuhan Tenant") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          "Dual-control verifikasi aktif permanen. Batas penyimpanan bukti privat maks 10 MB dan signed URL maks 120 detik.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = maxMbText,
          onValueChange = { maxMbText = it.filter(Char::isDigit) },
          label = { Text("Batas ukuran bukti (MB, 1–10)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("compliance_settings_mb_input"),
        )
        OutlinedTextField(
          value = ttlText,
          onValueChange = { ttlText = it.filter(Char::isDigit) },
          label = { Text("TTL signed URL (detik, 30–120)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("compliance_settings_ttl_input"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            initial.copy(
              maxEvidenceSizeBytes = (maxMbText.toLongOrNull() ?: 10L) * 1_048_576L,
              signedUrlTtlSeconds = ttlText.toIntOrNull() ?: 120,
              requireDualControlVerification = true,
            ),
          )
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateObligationDialog(
  employees: List<ComplianceOptionItem>,
  onDismiss: () -> Unit,
  onSubmit: (
    code: String,
    title: String,
    description: String,
    domain: ComplianceDomainCategory,
    legalRef: String,
    scopeType: String,
    assignedEmployeeId: String?,
    recurrence: ComplianceRecurrence,
    dueDate: String,
    severity: String,
  ) -> Unit,
) {
  var code by remember { mutableStateOf("CMP-${LocalDate.now().year}-01") }
  var title by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var legalRef by remember { mutableStateOf("UU Cipta Kerja / PP 35/2021") }
  var dueDate by remember { mutableStateOf(LocalDate.now().plusDays(14).toString()) }
  var domain by remember { mutableStateOf(ComplianceDomainCategory.PKWT_PKWTT) }
  var recurrence by remember { mutableStateOf(ComplianceRecurrence.MONTHLY) }
  var assignedId by remember { mutableStateOf<String?>(employees.firstOrNull()?.id) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tambah Kewajiban Kepatuhan") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Kewajiban") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = legalRef, onValueChange = { legalRef = it }, label = { Text("Dasar Hukum / Regulasi") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = dueDate, onValueChange = { dueDate = it }, label = { Text("Jatuh Tempo (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Deskripsi") }, modifier = Modifier.fillMaxWidth())
        Text("Kategori Domain", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          ComplianceDomainCategory.entries.take(6).forEach { cat ->
            FilterChip(selected = domain == cat, onClick = { domain = cat }, label = { Text(cat.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Text("Jadwal Pengulangan", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          ComplianceRecurrence.entries.forEach { rec ->
            FilterChip(selected = recurrence == rec, onClick = { recurrence = rec }, label = { Text(rec.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        if (employees.isNotEmpty()) {
          Text("Penanggung Jawab", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            employees.take(4).forEach { emp ->
              FilterChip(selected = assignedId == emp.id, onClick = { assignedId = emp.id }, label = { Text(emp.name) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(code, title, description, domain, legalRef, "COMPANY", assignedId, recurrence, dueDate, "HIGH")
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdateObligationStatusDialog(
  obligation: ComplianceObligationItem,
  canVerify: Boolean,
  onDismiss: () -> Unit,
  onSubmit: (ComplianceObligationStatus, String) -> Unit,
) {
  var target by remember { mutableStateOf(ComplianceObligationStatus.PENDING_VERIFICATION) }
  var notes by remember { mutableStateOf("") }
  val options = remember(canVerify) {
    if (canVerify) {
      listOf(
        ComplianceObligationStatus.IN_PROGRESS,
        ComplianceObligationStatus.PENDING_VERIFICATION,
        ComplianceObligationStatus.COMPLIANT,
        ComplianceObligationStatus.NON_COMPLIANT,
        ComplianceObligationStatus.NOT_APPLICABLE,
      )
    } else {
      listOf(ComplianceObligationStatus.IN_PROGRESS, ComplianceObligationStatus.PENDING_VERIFICATION)
    }
  }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Perbarui Status: ${obligation.code}") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          options.forEach { st ->
            FilterChip(selected = target == st, onClick = { target = st }, label = { Text(st.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Catatan Kepatuhan / Verifikasi") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(onClick = { onSubmit(target, notes); onDismiss() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun UploadComplianceEvidenceDialog(
  obligation: ComplianceObligationItem,
  onDismiss: () -> Unit,
  onSubmit: (title: String, filename: String, mimeType: String, sizeBytes: Long) -> Unit,
) {
  var title by remember { mutableStateOf("Bukti ${obligation.code}") }
  var filename by remember { mutableStateOf("bukti_${obligation.code.lowercase()}.pdf") }
  var sizeKb by remember { mutableStateOf("256") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Unggah Bukti Kepatuhan") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Bukti") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = filename, onValueChange = { filename = it }, label = { Text("Nama File (.pdf/.png/.xlsx)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = sizeKb, onValueChange = { sizeKb = it.filter(Char::isDigit) }, label = { Text("Ukuran (KB, maks 10240 KB)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val bytes = (sizeKb.toLongOrNull() ?: 256L) * 1024L
          onSubmit(title, filename, "application/pdf", bytes)
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Buat Signed Upload URL") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreatePolicyDialog(
  onDismiss: () -> Unit,
  onSubmit: (code: String, title: String, category: PolicyCategory, scope: PolicyAudienceScope, summary: String, body: String, effectiveDate: String) -> Unit,
) {
  var code by remember { mutableStateOf("POL-${LocalDate.now().year}-01") }
  var title by remember { mutableStateOf("") }
  var summary by remember { mutableStateOf("") }
  var body by remember { mutableStateOf("") }
  var effectiveDate by remember { mutableStateOf(LocalDate.now().toString()) }
  var category by remember { mutableStateOf(PolicyCategory.EMPLOYMENT_TERMS) }
  var scope by remember { mutableStateOf(PolicyAudienceScope.ALL_EMPLOYEES) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Kebijakan HR Baru") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode Kebijakan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Kebijakan") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = effectiveDate, onValueChange = { effectiveDate = it }, label = { Text("Tanggal Efektif (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = summary, onValueChange = { summary = it }, label = { Text("Ringkasan") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Isi Lengkap Kebijakan") }, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          PolicyCategory.entries.take(5).forEach { cat ->
            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          PolicyAudienceScope.entries.forEach { sc ->
            FilterChip(selected = scope == sc, onClick = { scope = sc }, label = { Text(sc.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
      }
    },
    confirmButton = {
      Button(onClick = { onSubmit(code, title, category, scope, summary, body, effectiveDate); onDismiss() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Simpan Draf") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun RegisterRegulatoryChangeDialog(
  onDismiss: () -> Unit,
  onSubmit: (regNum: String, title: String, institution: String, summary: String, process: String, action: String) -> Unit,
) {
  var regNum by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var institution by remember { mutableStateOf("Kemnaker RI") }
  var summary by remember { mutableStateOf("") }
  var process by remember { mutableStateOf("Kontrak PKWT & Lembur") }
  var action by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Catat Perubahan Regulasi (Manual)") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = regNum, onValueChange = { regNum = it }, label = { Text("Nomor Regulasi") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Regulasi") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = institution, onValueChange = { institution = it }, label = { Text("Instansi Penerbit") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = summary, onValueChange = { summary = it }, label = { Text("Ringkasan Perubahan") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = process, onValueChange = { process = it }, label = { Text("Proses HR Terdampak") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = action, onValueChange = { action = it }, label = { Text("Tindakan yang Direkomendasikan") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(onClick = { onSubmit(regNum, title, institution, summary, process, action); onDismiss() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdateRegulatoryImpactDialog(
  impact: RegulatoryImpactItem,
  onDismiss: () -> Unit,
  onSubmit: (status: String, reviewNote: String, recommendedAction: String) -> Unit,
) {
  var status by remember { mutableStateOf(impact.status) }
  var note by remember { mutableStateOf(impact.requiredReviewNote) }
  var action by remember { mutableStateOf(impact.recommendedAction) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tinjau Dampak: ${impact.regulationNumber}") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("PERLU_DITINJAU", "PERLU_TINDAKAN", "DALAM_PROSES", "SELESAI_DIVERIFIKASI", "TIDAK_RELEVAN").forEach { st ->
            FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Catatan Tinjauan") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = action, onValueChange = { action = it }, label = { Text("Rekomendasi Tindak Lanjut") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = { Button(onClick = { onSubmit(status, note, action); onDismiss() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Simpan") } },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun CreateAuditDialog(
  onDismiss: () -> Unit,
  onSubmit: (code: String, title: String, scope: String, date: String) -> Unit,
) {
  var code by remember { mutableStateOf("AUD-${LocalDate.now().year}-01") }
  var title by remember { mutableStateOf("") }
  var scope by remember { mutableStateOf("") }
  var date by remember { mutableStateOf(LocalDate.now().toString()) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Jadwalkan Audit Internal") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode Audit") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Audit") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = scope, onValueChange = { scope = it }, label = { Text("Ruang Lingkup Audit") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Tanggal Jadwal (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = { Button(onClick = { onSubmit(code, title, scope, date); onDismiss() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Simpan") } },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateFindingCapaDialog(
  audit: ComplianceAuditItem,
  onDismiss: () -> Unit,
  onSubmit: (title: String, desc: String, severity: AuditSeverity, capaTitle: String, capaPlan: String) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var desc by remember { mutableStateOf("") }
  var severity by remember { mutableStateOf(AuditSeverity.MAJOR) }
  var capaTitle by remember { mutableStateOf("") }
  var capaPlan by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Temuan & CAPA (${audit.auditCode})") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Temuan") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Deskripsi Temuan") }, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          AuditSeverity.entries.forEach { sev ->
            FilterChip(selected = severity == sev, onClick = { severity = sev }, label = { Text(sev.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = capaTitle, onValueChange = { capaTitle = it }, label = { Text("Judul Tindakan CAPA") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = capaPlan, onValueChange = { capaPlan = it }, label = { Text("Rencana Perbaikan & Pencegahan") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = { Button(onClick = { onSubmit(title, desc, severity, capaTitle, capaPlan); onDismiss() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Simpan") } },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TransitionCapaDialog(
  capa: ComplianceCapaItem,
  canClose: Boolean,
  onDismiss: () -> Unit,
  onSubmit: (CapaStatus, String) -> Unit,
) {
  val choices = remember(capa.status, canClose) {
    when (capa.status) {
      CapaStatus.OPEN -> listOf(CapaStatus.IN_PROGRESS, CapaStatus.PENDING_VERIFICATION)
      CapaStatus.IN_PROGRESS -> listOf(CapaStatus.PENDING_VERIFICATION)
      CapaStatus.PENDING_VERIFICATION -> if (canClose) listOf(CapaStatus.CLOSED, CapaStatus.IN_PROGRESS) else listOf(CapaStatus.IN_PROGRESS)
      CapaStatus.CLOSED -> emptyList()
    }
  }
  var target by remember { mutableStateOf(choices.firstOrNull() ?: CapaStatus.IN_PROGRESS) }
  var notes by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Perbarui Status CAPA") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          choices.forEach { st ->
            FilterChip(selected = target == st, onClick = { target = st }, label = { Text(st.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Catatan Progres / Verifikasi") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = { Button(onClick = { onSubmit(target, notes); onDismiss() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Simpan") } },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}
