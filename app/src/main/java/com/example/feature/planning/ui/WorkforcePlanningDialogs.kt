package com.example.feature.planning.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import com.example.feature.planning.WorkforceDemandRequirementInput
import com.example.feature.planning.WorkforceScenarioType

@Composable
fun DemandPlanFormDialog(
  defaultStart: String,
  defaultEnd: String,
  onDismiss: () -> Unit,
  onSubmit: (
    planCode: String,
    title: String,
    sourceBasis: String,
    periodStart: String,
    periodEnd: String,
    requirements: List<WorkforceDemandRequirementInput>,
  ) -> Unit,
) {
  var code by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var sourceBasis by remember { mutableStateOf("") }
  var periodStart by remember { mutableStateOf(defaultStart) }
  var periodEnd by remember { mutableStateOf(defaultEnd) }
  var roleLabel by remember { mutableStateOf("") }
  var requiredHeadcountText by remember { mutableStateOf("1") }

  val headcount = requiredHeadcountText.toIntOrNull() ?: 0
  val canSubmit = code.isNotBlank() && title.isNotBlank() && periodStart.length == 10 && periodEnd.length == 10 && roleLabel.isNotBlank() && headcount >= 1

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Rencana Kebutuhan SDM") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = code,
          onValueChange = { code = it.uppercase() },
          label = { Text("Kode Rencana (mis. Q1-2027-OPS)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("wfp_plan_code_input"),
        )
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Judul Rencana") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("wfp_plan_title_input"),
        )
        OutlinedTextField(
          value = sourceBasis,
          onValueChange = { sourceBasis = it },
          label = { Text("Sumber Kebutuhan / Dasar") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = periodStart,
            onValueChange = { periodStart = it.trim() },
            label = { Text("Mulai") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = periodEnd,
            onValueChange = { periodEnd = it.trim() },
            label = { Text("Selesai") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }
        OutlinedTextField(
          value = roleLabel,
          onValueChange = { roleLabel = it },
          label = { Text("Posisi / Peran Dibutuhkan") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = requiredHeadcountText,
          onValueChange = { requiredHeadcountText = it.filter(Char::isDigit) },
          label = { Text("Jumlah Headcount Dibutuhkan") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      TextButton(
        enabled = canSubmit,
        onClick = {
          onSubmit(
            code.trim(),
            title.trim(),
            sourceBasis.trim().ifBlank { "Operasional Tenant" },
            periodStart,
            periodEnd,
            listOf(
              WorkforceDemandRequirementInput(
                roleLabel = roleLabel.trim(),
                requiredHeadcount = headcount,
                workloadBasis = sourceBasis.trim(),
              ),
            ),
          )
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("wfp_plan_submit_btn"),
      ) { Text("Simpan Draf") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun PlanningRejectDialog(
  planCode: String,
  onDismiss: () -> Unit,
  onConfirmReject: (String) -> Unit,
) {
  var reason by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tolak Rencana $planCode") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Alasan penolakan wajib diisi dan dicatat di jejak audit.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
          value = reason,
          onValueChange = { reason = it },
          label = { Text("Alasan Penolakan*") },
          minLines = 2,
          modifier = Modifier.fillMaxWidth().testTag("wfp_reject_reason_input"),
        )
      }
    },
    confirmButton = {
      TextButton(
        enabled = reason.isNotBlank(),
        onClick = { onConfirmReject(reason.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("wfp_reject_confirm_btn"),
      ) { Text("Tolak") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun ScenarioFormDialog(
  defaultStart: String,
  defaultEnd: String,
  onDismiss: () -> Unit,
  onSubmit: (
    code: String,
    name: String,
    type: WorkforceScenarioType,
    periodStart: String,
    periodEnd: String,
    headcountDelta: Int,
    workloadMultiplier: Double,
    notes: String,
  ) -> Unit,
) {
  var code by remember { mutableStateOf("") }
  var name by remember { mutableStateOf("") }
  var type by remember { mutableStateOf(WorkforceScenarioType.EXPANSION) }
  var deltaText by remember { mutableStateOf("0") }
  var multText by remember { mutableStateOf("1.2") }
  var notes by remember { mutableStateOf("") }

  val delta = deltaText.toIntOrNull() ?: 0
  val mult = multText.toDoubleOrNull()?.coerceAtLeast(0.1) ?: 1.0
  val canSubmit = code.isNotBlank() && name.isNotBlank()

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Simulasi Skenario (Terisolasi)") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          "Skenario tidak mengubah data karyawan atau jadwal aktual.",
          style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
          value = code,
          onValueChange = { code = it.uppercase() },
          label = { Text("Kode Skenario") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("wfp_scenario_code_input"),
        )
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nama Skenario") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          WorkforceScenarioType.entries.forEach { st ->
            FilterChip(
              selected = type == st,
              onClick = { type = st },
              label = { Text(st.label, maxLines = 1) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = deltaText,
            onValueChange = { deltaText = it },
            label = { Text("Delta Orang (+/-)") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = multText,
            onValueChange = { multText = it },
            label = { Text("Pengali Beban (x)") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }
        OutlinedTextField(
          value = notes,
          onValueChange = { notes = it },
          label = { Text("Catatan Asumsi") },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      TextButton(
        enabled = canSubmit,
        onClick = { onSubmit(code.trim(), name.trim(), type, defaultStart, defaultEnd, delta, mult, notes.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("wfp_scenario_submit_btn"),
      ) { Text("Simpan Skenario") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
