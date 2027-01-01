package com.example.feature.career.ui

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
import com.example.feature.career.CareerEmployeeRef
import com.example.feature.career.CareerPathCategory
import com.example.feature.career.CareerPathItem
import com.example.feature.career.CareerPositionRef
import com.example.feature.career.CareerRequirementType
import com.example.feature.career.CareerTenantSettings

@Composable
internal fun CareerSettingsDialog(
  initial: CareerTenantSettings,
  onDismiss: () -> Unit,
  onSave: (CareerTenantSettings) -> Unit,
) {
  var allowGoal by remember { mutableStateOf(initial.allowEmployeeCareerGoal) }
  var allowMob by remember { mutableStateOf(initial.allowInternalMobilityApply) }
  var reqHrProg by remember { mutableStateOf(initial.requireHrApprovalForProgression) }
  var reqHrTalent by remember { mutableStateOf(initial.requireHrApprovalForTalentPool) }
  var maxNomText by remember { mutableStateOf(initial.maxConcurrentSuccessionNominations.toString()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kebijakan Karier & Suksesi Tenant") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          "Catatan keamanan: Self-approval dikunci NONAKTIF (allow_self_approval = false) pada level database.",
          style = MaterialTheme.typography.bodySmall,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("Karyawan atur tujuan karier", modifier = Modifier.weight(1f))
          Switch(checked = allowGoal, onCheckedChange = { allowGoal = it })
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("Lamar mobilitas internal", modifier = Modifier.weight(1f))
          Switch(checked = allowMob, onCheckedChange = { allowMob = it })
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("Persetujuan HR progres karier", modifier = Modifier.weight(1f))
          Switch(checked = reqHrProg, onCheckedChange = { reqHrProg = it })
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("Persetujuan HR talent pool", modifier = Modifier.weight(1f))
          Switch(checked = reqHrTalent, onCheckedChange = { reqHrTalent = it })
        }
        OutlinedTextField(
          value = maxNomText,
          onValueChange = { maxNomText = it.filter(Char::isDigit) },
          label = { Text("Batas nominasi suksesi per kandidat (1-10)") },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          onSave(
            initial.copy(
              allowEmployeeCareerGoal = allowGoal,
              allowInternalMobilityApply = allowMob,
              requireHrApprovalForProgression = reqHrProg,
              requireHrApprovalForTalentPool = reqHrTalent,
              maxConcurrentSuccessionNominations = (maxNomText.toIntOrNull() ?: 2).coerceIn(1, 10),
            ),
          )
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_settings_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun CareerPathDialog(
  positions: List<CareerPositionRef>,
  onDismiss: () -> Unit,
  onSave: (
    title: String,
    category: CareerPathCategory,
    description: String,
    stageTitle: String,
    requirementTitle: String,
    requirementType: CareerRequirementType,
    minTenureMonths: Int,
    targetPositionId: String?,
  ) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var category by remember { mutableStateOf(CareerPathCategory.SPECIALIST) }
  var desc by remember { mutableStateOf("") }
  var stageTitle by remember { mutableStateOf("") }
  var reqTitle by remember { mutableStateOf("") }
  var reqType by remember { mutableStateOf(CareerRequirementType.COMPETENCY) }
  var tenureText by remember { mutableStateOf("12") }
  var selectedPosId by remember { mutableStateOf<String?>(positions.firstOrNull()?.id) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat / Perbarui Jalur Karier") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Jalur Karier *") }, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          CareerPathCategory.entries.forEach { c ->
            FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Deskripsi Jalur") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = stageTitle, onValueChange = { stageTitle = it }, label = { Text("Tahap Awal (opsional)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = reqTitle, onValueChange = { reqTitle = it }, label = { Text("Syarat Kompetensi / Sertifikasi") }, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          CareerRequirementType.entries.forEach { rt ->
            FilterChip(selected = reqType == rt, onClick = { reqType = rt }, label = { Text(rt.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(
          value = tenureText,
          onValueChange = { tenureText = it.filter(Char::isDigit) },
          label = { Text("Minimal masa kerja tahap (bulan)") },
          modifier = Modifier.fillMaxWidth(),
        )
        if (positions.isNotEmpty()) {
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            positions.take(8).forEach { pos ->
              FilterChip(selected = selectedPosId == pos.id, onClick = { selectedPosId = pos.id }, label = { Text(pos.title) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          if (title.isNotBlank()) {
            onSave(title.trim(), category, desc.trim(), stageTitle.trim(), reqTitle.trim(), reqType, tenureText.toIntOrNull() ?: 12, selectedPosId)
          }
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_path_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun CareerProgressionDialog(
  paths: List<CareerPathItem>,
  positions: List<CareerPositionRef>,
  teamEmployees: List<CareerEmployeeRef>,
  actorEmployeeId: String,
  canManageOthers: Boolean,
  onDismiss: () -> Unit,
  onSave: (employeeId: String?, pathId: String?, posId: String?, goal: String, milestone: String) -> Unit,
) {
  var selectedEmpId by remember { mutableStateOf(actorEmployeeId.takeIf(String::isNotBlank)) }
  var selectedPathId by remember { mutableStateOf<String?>(paths.firstOrNull()?.id) }
  var selectedPosId by remember { mutableStateOf<String?>(positions.firstOrNull()?.id) }
  var goal by remember { mutableStateOf("") }
  var milestone by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Rencana Progres Karier") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (canManageOthers && teamEmployees.isNotEmpty()) {
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            teamEmployees.take(8).forEach { emp ->
              FilterChip(selected = selectedEmpId == emp.id, onClick = { selectedEmpId = emp.id }, label = { Text(emp.fullName) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
        if (paths.isNotEmpty()) {
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            paths.take(8).forEach { p ->
              FilterChip(selected = selectedPathId == p.id, onClick = { selectedPathId = p.id }, label = { Text(p.title) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
        if (positions.isNotEmpty()) {
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            positions.take(8).forEach { pos ->
              FilterChip(selected = selectedPosId == pos.id, onClick = { selectedPosId = pos.id }, label = { Text(pos.title) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
        OutlinedTextField(value = goal, onValueChange = { goal = it }, label = { Text("Tujuan Karier *") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = milestone, onValueChange = { milestone = it }, label = { Text("Milestone Pertama") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { if (goal.isNotBlank()) onSave(selectedEmpId, selectedPathId, selectedPosId, goal.trim(), milestone.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_progression_save_btn"),
      ) { Text("Buat") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun PromotionReadinessDialog(
  positions: List<CareerPositionRef>,
  teamEmployees: List<CareerEmployeeRef>,
  actorEmployeeId: String,
  canManageOthers: Boolean,
  onDismiss: () -> Unit,
  onEvaluate: (employeeId: String?, posId: String?, expScore: Double, managerNote: String) -> Unit,
) {
  var selectedEmpId by remember { mutableStateOf(actorEmployeeId.takeIf(String::isNotBlank)) }
  var selectedPosId by remember { mutableStateOf<String?>(positions.firstOrNull()?.id) }
  var expScoreText by remember { mutableStateOf("80") }
  var note by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Evaluasi Kesiapan Promosi") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          "Skor ditarik dari data aktual Phase 03G (kinerja) & Phase 03H (pelatihan/sertifikat). Hasil hanya rekomendasi pendukung keputusan.",
          style = MaterialTheme.typography.bodySmall,
        )
        if (canManageOthers && teamEmployees.isNotEmpty()) {
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            teamEmployees.take(8).forEach { emp ->
              FilterChip(selected = selectedEmpId == emp.id, onClick = { selectedEmpId = emp.id }, label = { Text(emp.fullName) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
        if (positions.isNotEmpty()) {
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            positions.take(8).forEach { pos ->
              FilterChip(selected = selectedPosId == pos.id, onClick = { selectedPosId = pos.id }, label = { Text(pos.title) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
        OutlinedTextField(value = expScoreText, onValueChange = { expScoreText = it.filter(Char::isDigit) }, label = { Text("Skor Pengalaman Aktual (0-100)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Catatan Rekomendasi") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onEvaluate(selectedEmpId, selectedPosId, (expScoreText.toDoubleOrNull() ?: 75.0).coerceIn(0.0, 100.0), note.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_readiness_submit_btn"),
      ) { Text("Evaluasi") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}
