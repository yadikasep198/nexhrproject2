package com.example.feature.lnd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.feature.lnd.LndBudgetScope
import com.example.feature.lnd.LndCertificationCatalog
import com.example.feature.lnd.LndCertificationOrigin
import com.example.feature.lnd.LndExpenseCategory
import com.example.feature.lnd.LndIdpActivityType
import com.example.feature.lnd.LndTeamEmployee
import com.example.feature.lnd.LndTrainingBudget

@Composable
internal fun LndCertificationDialog(
  catalog: List<LndCertificationCatalog>,
  teamEmployees: List<LndTeamEmployee>,
  canIssueInternal: Boolean,
  onDismiss: () -> Unit,
  onSubmitExternalOrInternal: (
    operation: String,
    certId: String?,
    employeeId: String?,
    certCode: String,
    title: String,
    origin: LndCertificationOrigin,
    issuer: String,
    certNumber: String,
    validityMonths: Int,
  ) -> Unit,
) {
  var createNewCatalog by remember { mutableStateOf(catalog.isEmpty()) }
  var selectedCertId by remember { mutableStateOf(catalog.firstOrNull()?.id) }
  var selectedEmpId by remember { mutableStateOf(teamEmployees.firstOrNull()?.id) }
  var certCode by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var origin by remember {
    mutableStateOf(if (canIssueInternal) LndCertificationOrigin.INTERNAL_COMPANY else LndCertificationOrigin.EXTERNAL_INSTITUTION)
  }
  var issuer by remember { mutableStateOf(if (canIssueInternal) "Internal Perusahaan" else "BNSP / Kemnaker") }
  var certNumber by remember { mutableStateOf("") }
  var validity by remember { mutableStateOf("24") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Sertifikasi Karyawan & Katalog") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canIssueInternal && catalog.isNotEmpty()) {
          Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { createNewCatalog = !createNewCatalog },
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Checkbox(checked = createNewCatalog, onCheckedChange = { createNewCatalog = it })
            Text("Buat jenis sertifikat baru di katalog")
          }
        }
        if (createNewCatalog || catalog.isEmpty()) {
          OutlinedTextField(value = certCode, onValueChange = { certCode = it }, label = { Text("Kode Sertifikat (mis. K3-BNSP-01)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Nama Sertifikasi") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LndCertificationOrigin.entries.forEach { og ->
              FilterChip(selected = origin == og, onClick = { origin = og }, label = { Text(og.label) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
          OutlinedTextField(value = issuer, onValueChange = { issuer = it }, label = { Text("Lembaga Penerbit") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = validity, onValueChange = { validity = it }, label = { Text("Masa Berlaku (Bulan)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        } else {
          Text("Pilih Sertifikat Katalog", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            catalog.forEach { c ->
              FilterChip(
                selected = selectedCertId == c.id,
                onClick = { selectedCertId = c.id },
                label = { Text("${c.certCode} (${if (c.origin == "EXTERNAL_INSTITUTION") "Eksternal" else "Internal"})") },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
          if (teamEmployees.isNotEmpty() && canIssueInternal) {
            Text("Karyawan", style = MaterialTheme.typography.labelMedium)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              teamEmployees.forEach { e ->
                FilterChip(selected = selectedEmpId == e.id, onClick = { selectedEmpId = e.id }, label = { Text(e.fullName) }, modifier = Modifier.heightIn(min = 48.dp))
              }
            }
          }
          OutlinedTextField(value = certNumber, onValueChange = { certNumber = it }, label = { Text("Nomor Sertifikat") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        Text(
          "Catatan: Sertifikat eksternal otomatis berstatus PENDING_VERIFICATION hingga diverifikasi oleh HR.",
          style = MaterialTheme.typography.labelSmall,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (createNewCatalog || catalog.isEmpty()) {
            if (certCode.isNotBlank() && title.isNotBlank()) {
              onSubmitExternalOrInternal("CREATE_CATALOG", null, null, certCode.trim(), title.trim(), origin, issuer.trim(), certNumber.trim(), validity.toIntOrNull() ?: 24)
            }
          } else {
            val cat = catalog.firstOrNull { it.id == selectedCertId }
            val op = if (canIssueInternal && cat?.origin == "INTERNAL_COMPANY") "ISSUE_INTERNAL" else "SUBMIT_EXTERNAL"
            onSubmitExternalOrInternal(op, selectedCertId, selectedEmpId, "", "", origin, issuer.trim(), certNumber.trim(), 24)
          }
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_cert_save_btn"),
      ) { Text("Kirim") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun LndIdpDialog(
  onDismiss: () -> Unit,
  onSave: (title: String, objective: String, activityType: LndIdpActivityType, activityTitle: String) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var objective by remember { mutableStateOf("") }
  var activityType by remember { mutableStateOf(LndIdpActivityType.TRAINING) }
  var activityTitle by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Individual Development Plan (IDP)") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Rencana Pengembangan") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("lnd_idp_title_input"))
        OutlinedTextField(value = objective, onValueChange = { objective = it }, label = { Text("Sasaran Kompetensi") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          LndIdpActivityType.entries.forEach { t ->
            FilterChip(selected = activityType == t, onClick = { activityType = t }, label = { Text(t.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = activityTitle, onValueChange = { activityTitle = it }, label = { Text("Aktivitas Utama") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = { if (title.isNotBlank()) onSave(title.trim(), objective.trim(), activityType, activityTitle.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_idp_save_btn"),
      ) { Text("Buat IDP") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun LndBudgetOrExpenseDialog(
  approvedBudgets: List<LndTrainingBudget>,
  defaultCurrency: String,
  onDismiss: () -> Unit,
  onCreateBudget: (title: String, scope: LndBudgetScope, currency: String, amount: Double) -> Unit,
  onRecordExpense: (budgetId: String, category: LndExpenseCategory, currency: String, amount: Double, ref: String, desc: String) -> Unit,
) {
  var isExpenseMode by remember { mutableStateOf(approvedBudgets.isNotEmpty()) }
  var title by remember { mutableStateOf("") }
  var scope by remember { mutableStateOf(LndBudgetScope.ANNUAL_COMPANY) }
  var selectedBudgetId by remember { mutableStateOf(approvedBudgets.firstOrNull()?.id) }
  var category by remember { mutableStateOf(LndExpenseCategory.TRAINER_FEE) }
  var currency by remember { mutableStateOf(approvedBudgets.firstOrNull()?.currency ?: defaultCurrency) }
  var amount by remember { mutableStateOf("") }
  var ref by remember { mutableStateOf("") }
  var desc by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (isExpenseMode) "Catat Pengeluaran Pelatihan" else "Buat Anggaran L&D") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (approvedBudgets.isNotEmpty()) {
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = !isExpenseMode, onClick = { isExpenseMode = false }, label = { Text("Anggaran Baru") }, modifier = Modifier.heightIn(min = 48.dp))
            FilterChip(selected = isExpenseMode, onClick = { isExpenseMode = true }, label = { Text("Catat Biaya") }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        if (!isExpenseMode) {
          OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Anggaran") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LndBudgetScope.entries.forEach { sc ->
              FilterChip(selected = scope == sc, onClick = { scope = sc }, label = { Text(sc.label) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        } else {
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            approvedBudgets.forEach { b ->
              FilterChip(selected = selectedBudgetId == b.id, onClick = { selectedBudgetId = b.id; currency = b.currency }, label = { Text(b.budgetCode) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LndExpenseCategory.entries.forEach { ec ->
              FilterChip(selected = category == ec, onClick = { category = ec }, label = { Text(ec.label) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
          OutlinedTextField(value = ref, onValueChange = { ref = it }, label = { Text("Referensi Invoice / Bukti (Wajib)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Keterangan Pengeluaran") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        OutlinedTextField(value = currency, onValueChange = { currency = it.uppercase() }, label = { Text("Mata Uang") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Nominal") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val amt = amount.toDoubleOrNull() ?: 0.0
          if (!isExpenseMode && title.isNotBlank() && amt > 0) {
            onCreateBudget(title.trim(), scope, currency.ifBlank { defaultCurrency }, amt)
          } else if (isExpenseMode && selectedBudgetId != null && amt > 0 && ref.isNotBlank()) {
            onRecordExpense(selectedBudgetId!!, category, currency.ifBlank { defaultCurrency }, amt, ref.trim(), desc.trim())
          }
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_budget_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
