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
import com.example.feature.documents.ContractCategory
import com.example.feature.documents.ContractStatus
import com.example.feature.documents.DocOptionItem
import com.example.feature.documents.DocumentTemplateItem
import com.example.feature.documents.EmploymentContractItem
import com.example.feature.documents.RenewalRecommendation

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateContractDialog(
  employees: List<DocOptionItem>,
  defaultLegalReview: Boolean,
  onDismiss: () -> Unit,
  onSubmit: (
    employeeId: String,
    contractNumber: String,
    category: ContractCategory,
    startDate: String,
    endDate: String?,
    positionTitle: String,
    locationLabel: String,
    termsSummary: String,
    durationMonths: Int?,
    probationEndDate: String?,
    pkwtSequenceNo: Int,
    legalReviewRequired: Boolean,
  ) -> Unit,
) {
  var employeeId by remember { mutableStateOf(employees.firstOrNull()?.id.orEmpty()) }
  var contractNumber by remember { mutableStateOf("") }
  var category by remember { mutableStateOf(ContractCategory.PKWT) }
  var startDate by remember { mutableStateOf("2027-01-01") }
  var endDate by remember { mutableStateOf("2027-12-31") }
  var positionTitle by remember { mutableStateOf("") }
  var locationLabel by remember { mutableStateOf("") }
  var termsSummary by remember { mutableStateOf("") }
  var durationMonthsText by remember { mutableStateOf("12") }
  var probationEndDate by remember { mutableStateOf("") }
  var pkwtSequenceText by remember { mutableStateOf("1") }
  var legalReviewRequired by remember { mutableStateOf(defaultLegalReview) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Draf Kontrak Kerja") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (employees.isNotEmpty()) {
          Text("Karyawan", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            employees.take(8).forEach { emp ->
              FilterChip(
                selected = employeeId == emp.id,
                onClick = { employeeId = emp.id },
                label = { Text(emp.name.ifBlank { emp.id.take(8) }) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        Text("Jenis Kontrak", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(ContractCategory.PKWT, ContractCategory.PKWTT, ContractCategory.PROBATION).forEach { cat ->
            FilterChip(
              selected = category == cat,
              onClick = { category = cat },
              label = { Text(cat.label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        OutlinedTextField(
          value = contractNumber,
          onValueChange = { contractNumber = it },
          label = { Text("Nomor kontrak (contoh: PKWT/2027/001)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("contract_number_input"),
        )
        OutlinedTextField(
          value = startDate,
          onValueChange = { startDate = it },
          label = { Text("Tanggal mulai (YYYY-MM-DD)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        if (category != ContractCategory.PKWTT) {
          OutlinedTextField(
            value = endDate,
            onValueChange = { endDate = it },
            label = { Text("Tanggal berakhir (YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = durationMonthsText,
            onValueChange = { durationMonthsText = it.filter(Char::isDigit) },
            label = { Text("Durasi (bulan)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (category == ContractCategory.PKWT) {
            OutlinedTextField(
              value = pkwtSequenceText,
              onValueChange = { pkwtSequenceText = it.filter(Char::isDigit) },
              label = { Text("Urutan PKWT ke-") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
        if (category == ContractCategory.PROBATION || category == ContractCategory.PKWTT) {
          OutlinedTextField(
            value = probationEndDate,
            onValueChange = { probationEndDate = it },
            label = { Text("Akhir masa percobaan (opsional, YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
        OutlinedTextField(
          value = positionTitle,
          onValueChange = { positionTitle = it },
          label = { Text("Jabatan") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = locationLabel,
          onValueChange = { locationLabel = it },
          label = { Text("Lokasi kerja") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = termsSummary,
          onValueChange = { termsSummary = it },
          label = { Text("Ringkasan ketentuan") },
          maxLines = 2,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Wajib tinjauan hukum", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
          Switch(checked = legalReviewRequired, onCheckedChange = { legalReviewRequired = it })
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(
            employeeId,
            contractNumber,
            category,
            startDate,
            if (category == ContractCategory.PKWTT) null else endDate.ifBlank { null },
            positionTitle,
            locationLabel,
            termsSummary,
            if (category == ContractCategory.PKWTT) null else durationMonthsText.toIntOrNull(),
            probationEndDate.ifBlank { null },
            pkwtSequenceText.toIntOrNull() ?: 1,
            legalReviewRequired,
          )
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("contract_create_submit_btn"),
      ) { Text("Simpan Draf") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ContractTransitionDialog(
  contract: EmploymentContractItem,
  onDismiss: () -> Unit,
  onSubmit: (ContractStatus, String, String, String) -> Unit,
) {
  val targets = when (contract.status) {
    ContractStatus.DRAFT -> listOf(ContractStatus.PENDING_REVIEW, ContractStatus.PENDING_APPROVAL, ContractStatus.ARCHIVED)
    ContractStatus.PENDING_REVIEW -> listOf(ContractStatus.PENDING_APPROVAL, ContractStatus.DRAFT, ContractStatus.ARCHIVED)
    ContractStatus.PENDING_APPROVAL -> listOf(ContractStatus.APPROVED, ContractStatus.PENDING_SIGNATURE, ContractStatus.DRAFT)
    ContractStatus.APPROVED -> listOf(ContractStatus.PENDING_SIGNATURE, ContractStatus.ACTIVE, ContractStatus.SUPERSEDED)
    ContractStatus.PENDING_SIGNATURE -> listOf(ContractStatus.ACTIVE, ContractStatus.APPROVED, ContractStatus.DRAFT)
    ContractStatus.ACTIVE -> listOf(ContractStatus.EXPIRING_SOON, ContractStatus.EXPIRED, ContractStatus.TERMINATED, ContractStatus.SUPERSEDED)
    ContractStatus.EXPIRING_SOON -> listOf(ContractStatus.EXPIRED, ContractStatus.SUPERSEDED, ContractStatus.TERMINATED)
    ContractStatus.EXPIRED, ContractStatus.TERMINATED, ContractStatus.SUPERSEDED -> listOf(ContractStatus.ARCHIVED)
    ContractStatus.ARCHIVED -> emptyList()
  }
  var target by remember { mutableStateOf(targets.firstOrNull() ?: contract.status) }
  var decision by remember { mutableStateOf("APPROVED") }
  var stepRole by remember { mutableStateOf("HR_REVIEW") }
  var notes by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Status / Approval: ${contract.contractNumber}") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text("Status saat ini: ${contract.status.label}. Persetujuan sendiri diblokir server.", style = MaterialTheme.typography.bodySmall)
        if (targets.isEmpty()) {
          Text("Kontrak sudah diarsipkan (status final).", style = MaterialTheme.typography.bodySmall)
        } else {
          Text("Target Status", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            targets.forEach { st ->
              FilterChip(
                selected = target == st,
                onClick = { target = st },
                label = { Text(st.label) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
          Text("Peran Approval", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("HR_REVIEW" to "HR", "LEGAL_COMPLIANCE" to "Hukum", "MANAGEMENT_APPROVAL" to "Manajemen").forEach { (code, lbl) ->
              FilterChip(
                selected = stepRole == code,
                onClick = { stepRole = code },
                label = { Text(lbl) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
          Text("Keputusan", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("APPROVED" to "Setujui", "REJECTED" to "Tolak", "RETURNED" to "Kembalikan").forEach { (code, lbl) ->
              FilterChip(
                selected = decision == code,
                onClick = { decision = code },
                label = { Text(lbl) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
          OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            label = { Text("Catatan keputusan") },
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    },
    confirmButton = {
      if (targets.isNotEmpty()) {
        Button(
          onClick = {
            onSubmit(target, decision, stepRole, notes)
            onDismiss()
          },
          modifier = Modifier.heightIn(min = 48.dp).testTag("contract_transition_submit_btn"),
        ) { Text("Proses") }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") }
    },
  )
}

@Composable
internal fun CreateAmendmentDialog(
  contract: EmploymentContractItem,
  onDismiss: () -> Unit,
  onSubmit: (String, String, String, String, String, String) -> Unit,
) {
  var number by remember { mutableStateOf("") }
  var reason by remember { mutableStateOf("") }
  var clause by remember { mutableStateOf("") }
  var prevVal by remember { mutableStateOf("") }
  var newVal by remember { mutableStateOf("") }
  var effectiveDate by remember { mutableStateOf("2027-02-01") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Amandemen: ${contract.contractNumber}") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text("Amandemen disimpan terpisah tanpa mengubah riwayat kontrak induk.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = number, onValueChange = { number = it }, label = { Text("Nomor amandemen") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = clause, onValueChange = { clause = it }, label = { Text("Klausul yang diubah") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Alasan perubahan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = prevVal, onValueChange = { prevVal = it }, label = { Text("Nilai sebelumnya") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = newVal, onValueChange = { newVal = it }, label = { Text("Nilai baru") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = effectiveDate, onValueChange = { effectiveDate = it }, label = { Text("Tanggal efektif (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(number, reason, clause, prevVal, newVal, effectiveDate)
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Simpan Amandemen") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RequestSignatureDialog(
  contract: EmploymentContractItem,
  defaultProvider: String,
  onDismiss: () -> Unit,
  onSubmit: (String, String, String) -> Unit,
) {
  var signatoryName by remember { mutableStateOf(contract.employeeName) }
  var role by remember { mutableStateOf("EMPLOYEE") }
  var provider by remember { mutableStateOf(defaultProvider.ifBlank { "NOT_CONFIGURED" }) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Minta Tanda Tangan Digital") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          "Permintaan dicatat berstatus REQUESTED (is_legally_verified = false). Sistem tidak pernah mensimulasikan tanda tangan sah hukum.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(value = signatoryName, onValueChange = { signatoryName = it }, label = { Text("Nama penandatangan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("EMPLOYEE" to "Karyawan", "EMPLOYER" to "Perusahaan", "WITNESS" to "Saksi").forEach { (code, lbl) ->
            FilterChip(selected = role == code, onClick = { role = code }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = provider, onValueChange = { provider = it }, label = { Text("Provider e-sign") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(signatoryName, role, provider)
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Catat Permintaan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RenewalProposalDialog(
  contract: EmploymentContractItem,
  onDismiss: () -> Unit,
  onSubmit: (RenewalRecommendation, String) -> Unit,
) {
  var rec by remember { mutableStateOf(RenewalRecommendation.PENDING_REVIEW) }
  var note by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Usulan Perpanjangan PKWT") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tidak ada perpanjangan otomatis. Rekomendasi ini harus ditinjau & disetujui HR/Hukum.", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          RenewalRecommendation.entries.forEach { item ->
            FilterChip(selected = rec == item, onClick = { rec = item }, label = { Text(item.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Catatan HR") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(rec, note)
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Simpan Usulan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GenerateTemplateDialog(
  template: DocumentTemplateItem,
  employees: List<DocOptionItem>,
  onDismiss: () -> Unit,
  onSubmit: (String, String, String, String) -> Unit,
) {
  var employeeId by remember { mutableStateOf(employees.firstOrNull()?.id.orEmpty()) }
  var docNumber by remember { mutableStateOf("") }
  var effectiveDate by remember { mutableStateOf("2027-01-01") }
  var signatoryName by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Draf dari: ${template.title}") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text("Dokumen hasil template selalu berstatus DRAFT hingga diverifikasi & disetujui.", style = MaterialTheme.typography.bodySmall)
        if (employees.isNotEmpty()) {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            employees.take(8).forEach { emp ->
              FilterChip(
                selected = employeeId == emp.id,
                onClick = { employeeId = emp.id },
                label = { Text(emp.name.ifBlank { emp.id.take(8) }) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        OutlinedTextField(value = docNumber, onValueChange = { docNumber = it }, label = { Text("Nomor dokumen") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = effectiveDate, onValueChange = { effectiveDate = it }, label = { Text("Tanggal efektif (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = signatoryName, onValueChange = { signatoryName = it }, label = { Text("Nama penandatangan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(employeeId, docNumber, effectiveDate, signatoryName)
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Buat Draf") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
