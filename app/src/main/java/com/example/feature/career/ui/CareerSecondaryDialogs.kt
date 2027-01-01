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
import com.example.feature.career.CareerEmployeeRef
import com.example.feature.career.CareerPositionRef
import com.example.feature.career.MobilityType
import com.example.feature.career.ReadinessBand
import com.example.feature.career.SuccessionActionType
import com.example.feature.career.TalentPoolCategory

@Composable
internal fun MobilityOpportunityDialog(
  positions: List<CareerPositionRef>,
  onDismiss: () -> Unit,
  onSave: (title: String, type: MobilityType, posId: String?, minTenure: Int) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var type by remember { mutableStateOf(MobilityType.DEPARTMENT_TRANSFER) }
  var posId by remember { mutableStateOf<String?>(positions.firstOrNull()?.id) }
  var minTenure by remember { mutableStateOf("6") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buka Peluang Mobilitas Internal") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Peluang *") }, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          MobilityType.entries.forEach { m ->
            FilterChip(selected = type == m, onClick = { type = m }, label = { Text(m.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        if (positions.isNotEmpty()) {
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            positions.take(8).forEach { pos ->
              FilterChip(selected = posId == pos.id, onClick = { posId = pos.id }, label = { Text(pos.title) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
        OutlinedTextField(value = minTenure, onValueChange = { minTenure = it.filter(Char::isDigit) }, label = { Text("Syarat masa kerja (bulan)") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { if (title.isNotBlank()) onSave(title.trim(), type, posId, minTenure.toIntOrNull() ?: 6) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_opp_save_btn"),
      ) { Text("Publikasikan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun MobilityApplyDialog(
  title: String,
  onDismiss: () -> Unit,
  onSubmit: (coverNote: String) -> Unit,
) {
  var note by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Motivasi & Pengalaman Singkat *") }, modifier = Modifier.fillMaxWidth())
    },
    confirmButton = {
      TextButton(
        onClick = { if (note.isNotBlank()) onSubmit(note.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_mob_apply_submit_btn"),
      ) { Text("Kirim") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun TalentPoolDialog(
  onDismiss: () -> Unit,
  onSave: (title: String, cat: TalentPoolCategory, desc: String) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var cat by remember { mutableStateOf(TalentPoolCategory.HIGH_POTENTIAL) }
  var desc by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Talent Pool Konfidensial") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Nama Talent Pool *") }, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          TalentPoolCategory.entries.forEach { c ->
            FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Deskripsi & Kriteria") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { if (title.isNotBlank()) onSave(title.trim(), cat, desc.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_tp_save_btn"),
      ) { Text("Buat") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun TalentNominateDialog(
  employees: List<CareerEmployeeRef>,
  onDismiss: () -> Unit,
  onSubmit: (empId: String, reason: String) -> Unit,
) {
  var empId by remember { mutableStateOf(employees.firstOrNull()?.id.orEmpty()) }
  var reason by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Nominasikan Kandidat Talent Pool") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          employees.take(10).forEach { e ->
            FilterChip(selected = empId == e.id, onClick = { empId = e.id }, label = { Text(e.fullName) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Alasan Nominasi *") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { if (empId.isNotBlank() && reason.isNotBlank()) onSubmit(empId, reason.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_tp_nominate_submit_btn"),
      ) { Text("Nominasikan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun CriticalPositionDialog(
  positions: List<CareerPositionRef>,
  onDismiss: () -> Unit,
  onSave: (posId: String, imp: Double, dep: Double, scar: Double, vac: Double, rationale: String) -> Unit,
) {
  var posId by remember { mutableStateOf(positions.firstOrNull()?.id.orEmpty()) }
  var imp by remember { mutableStateOf("85") }
  var dep by remember { mutableStateOf("80") }
  var scar by remember { mutableStateOf("75") }
  var vac by remember { mutableStateOf("70") }
  var rationale by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Petakan Posisi Kritis") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          positions.take(10).forEach { pos ->
            FilterChip(selected = posId == pos.id, onClick = { posId = pos.id }, label = { Text(pos.title) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = imp, onValueChange = { imp = it.filter(Char::isDigit) }, label = { Text("Dampak Bisnis (0-100)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = dep, onValueChange = { dep = it.filter(Char::isDigit) }, label = { Text("Ketergantungan Operasional (0-100)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = scar, onValueChange = { scar = it.filter(Char::isDigit) }, label = { Text("Kelangkaan Keahlian (0-100)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = vac, onValueChange = { vac = it.filter(Char::isDigit) }, label = { Text("Risiko Kekosongan (0-100)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = rationale, onValueChange = { rationale = it }, label = { Text("Justifikasi Kritikalitas *") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          if (posId.isNotBlank()) {
            onSave(
              posId,
              (imp.toDoubleOrNull() ?: 80.0).coerceIn(0.0, 100.0),
              (dep.toDoubleOrNull() ?: 75.0).coerceIn(0.0, 100.0),
              (scar.toDoubleOrNull() ?: 70.0).coerceIn(0.0, 100.0),
              (vac.toDoubleOrNull() ?: 65.0).coerceIn(0.0, 100.0),
              rationale.trim(),
            )
          }
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_critical_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun SuccessionPlanDialog(
  positions: List<CareerPositionRef>,
  onDismiss: () -> Unit,
  onSave: (title: String, horizon: String, posId: String?) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var horizon by remember { mutableStateOf("2026-2028") }
  var posId by remember { mutableStateOf<String?>(positions.firstOrNull()?.id) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Rencana Suksesi") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Rencana Suksesi *") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = horizon, onValueChange = { horizon = it }, label = { Text("Horizon Perencanaan") }, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          positions.take(8).forEach { pos ->
            FilterChip(selected = posId == pos.id, onClick = { posId = pos.id }, label = { Text(pos.title) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = { if (title.isNotBlank()) onSave(title.trim(), horizon.trim(), posId) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_succ_plan_save_btn"),
      ) { Text("Buat") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun SuccessionNominateDialog(
  positions: List<CareerPositionRef>,
  employees: List<CareerEmployeeRef>,
  onDismiss: () -> Unit,
  onSubmit: (posId: String, empId: String, band: ReadinessBand, reason: String) -> Unit,
) {
  var posId by remember { mutableStateOf(positions.firstOrNull()?.id.orEmpty()) }
  var empId by remember { mutableStateOf(employees.firstOrNull()?.id.orEmpty()) }
  var band by remember { mutableStateOf(ReadinessBand.READY_WITHIN_1_YEAR) }
  var reason by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Nominasikan Calon Penerus") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          positions.take(8).forEach { pos ->
            FilterChip(selected = posId == pos.id, onClick = { posId = pos.id }, label = { Text(pos.title) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          employees.take(8).forEach { emp ->
            FilterChip(selected = empId == emp.id, onClick = { empId = emp.id }, label = { Text(emp.fullName) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          ReadinessBand.entries.forEach { b ->
            FilterChip(selected = band == b, onClick = { band = b }, label = { Text(b.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Catatan Nominasi") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { if (posId.isNotBlank() && empId.isNotBlank()) onSubmit(posId, empId, band, reason.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_succ_nominate_submit_btn"),
      ) { Text("Nominasikan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun SuccessionDevActionDialog(
  onDismiss: () -> Unit,
  onSubmit: (actionType: SuccessionActionType, title: String, reason: String) -> Unit,
) {
  var actionType by remember { mutableStateOf(SuccessionActionType.TRAINING) }
  var title by remember { mutableStateOf("") }
  var reason by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tambah Aksi Pengembangan Suksesi (L&D 03H)") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          SuccessionActionType.entries.forEach { t ->
            FilterChip(selected = actionType == t, onClick = { actionType = t }, label = { Text(t.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Program / Aksi Pengembangan *") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Target Kesenjangan Kompetensi") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { if (title.isNotBlank()) onSubmit(actionType, title.trim(), reason.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_succ_dev_submit_btn"),
      ) { Text("Tambahkan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}
