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
import com.example.feature.lnd.LndCatalogCourse
import com.example.feature.lnd.LndDeliveryType
import com.example.feature.lnd.LndLocationMode
import com.example.feature.lnd.LndNeedPriority
import com.example.feature.lnd.LndNeedSourceScope
import com.example.feature.lnd.LndTenantSettings
import com.example.feature.lnd.LndTrainingLevel

@Composable
internal fun LndSettingsDialog(
  initial: LndTenantSettings,
  onDismiss: () -> Unit,
  onSave: (LndTenantSettings) -> Unit,
) {
  var passing by remember(initial) { mutableStateOf(initial.defaultPassingScore.toInt().toString()) }
  var retakes by remember(initial) { mutableStateOf(initial.maxAssessmentRetakes.toString()) }
  var currency by remember(initial) { mutableStateOf(initial.defaultCurrency) }
  var profile by remember(initial) { mutableStateOf(initial.industryComplianceProfile) }
  var selfEnroll by remember(initial) { mutableStateOf(initial.allowEmployeeSelfEnrollment) }
  var mgrApprove by remember(initial) { mutableStateOf(initial.requireManagerApproval) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kebijakan L&D Tenant") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = passing, onValueChange = { passing = it }, label = { Text("Nilai Lulus Default (%)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("lnd_settings_passing_input"))
        OutlinedTextField(value = retakes, onValueChange = { retakes = it }, label = { Text("Maksimal Retake Ujian") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("lnd_settings_retakes_input"))
        OutlinedTextField(value = currency, onValueChange = { currency = it.uppercase() }, label = { Text("Mata Uang Default (IDR / USD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = profile, onValueChange = { profile = it.uppercase() }, label = { Text("Profil Kepatuhan Industri (mis. K3 / F&B / UMUM)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { selfEnroll = !selfEnroll }, verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = selfEnroll, onCheckedChange = { selfEnroll = it })
          Text("Izinkan pendaftaran pelatihan mandiri karyawan")
        }
        Row(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { mgrApprove = !mgrApprove }, verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = mgrApprove, onCheckedChange = { mgrApprove = it })
          Text("Wajib persetujuan atasan langsung / HR")
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            initial.copy(
              defaultPassingScore = passing.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: initial.defaultPassingScore,
              maxAssessmentRetakes = retakes.toIntOrNull()?.coerceIn(0, 10) ?: initial.maxAssessmentRetakes,
              defaultCurrency = currency.ifBlank { "IDR" },
              industryComplianceProfile = profile.ifBlank { "UMUM_INDONESIA" },
              allowEmployeeSelfEnrollment = selfEnroll,
              requireManagerApproval = mgrApprove,
            ),
          )
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_settings_save_btn"),
      ) { Text("Simpan Kebijakan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun LndCatalogDialog(
  onDismiss: () -> Unit,
  onSave: (
    courseCode: String,
    title: String,
    description: String,
    categoryName: String,
    delivery: LndDeliveryType,
    level: LndTrainingLevel,
    durationHours: Double,
    objective: String,
    isK3: Boolean,
    isMandatory: Boolean,
  ) -> Unit,
) {
  var code by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var desc by remember { mutableStateOf("") }
  var category by remember { mutableStateOf("Teknis & K3") }
  var delivery by remember { mutableStateOf(LndDeliveryType.INTERNAL) }
  var level by remember { mutableStateOf(LndTrainingLevel.INTERMEDIATE) }
  var hours by remember { mutableStateOf("4") }
  var objective by remember { mutableStateOf("") }
  var isK3 by remember { mutableStateOf(false) }
  var isMandatory by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tambah / Perbarui Katalog Kursus") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode Kursus (mis. K3-01)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("lnd_cat_code_input"))
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Kursus") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("lnd_cat_title_input"))
        OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Kategori") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = hours, onValueChange = { hours = it }, label = { Text("Durasi (Jam)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Tipe Pelaksanaan", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(LndDeliveryType.INTERNAL, LndDeliveryType.EXTERNAL, LndDeliveryType.ONLINE, LndDeliveryType.HYBRID, LndDeliveryType.WORKSHOP, LndDeliveryType.CERTIFICATION).forEach { dt ->
            FilterChip(selected = delivery == dt, onClick = { delivery = dt }, label = { Text(dt.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Text("Tingkat Pelatihan", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          LndTrainingLevel.entries.forEach { lv ->
            FilterChip(selected = level == lv, onClick = { level = lv }, label = { Text(lv.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = objective, onValueChange = { objective = it }, label = { Text("Tujuan Pembelajaran") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Deskripsi Singkat") }, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { isK3 = !isK3 }, verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = isK3, onCheckedChange = { isK3 = it })
          Text("Pelatihan Keselamatan & K3")
        }
        Row(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { isMandatory = !isMandatory }, verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = isMandatory, onCheckedChange = { isMandatory = it })
          Text("Wajib Kepatuhan Regulasi")
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (code.isNotBlank() && title.isNotBlank()) {
            onSave(code.trim(), title.trim(), desc.trim(), category.trim(), delivery, level, hours.toDoubleOrNull() ?: 4.0, objective.trim(), isK3, isMandatory)
          }
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_cat_save_btn"),
      ) { Text("Simpan Katalog") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun LndTrainingNeedDialog(
  onDismiss: () -> Unit,
  onSubmit: (title: String, scope: LndNeedSourceScope, priority: LndNeedPriority, gap: String, justification: String, isMandatory: Boolean) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var scope by remember { mutableStateOf(LndNeedSourceScope.EMPLOYEE) }
  var priority by remember { mutableStateOf(LndNeedPriority.MEDIUM) }
  var gap by remember { mutableStateOf("") }
  var justification by remember { mutableStateOf("") }
  var mandatory by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Ajukan Kebutuhan Pelatihan (TNA)") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Kebutuhan Pelatihan") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("lnd_need_title_input"))
        Text("Sumber Kebutuhan", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          LndNeedSourceScope.entries.forEach { sc ->
            FilterChip(selected = scope == sc, onClick = { scope = sc }, label = { Text(sc.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Text("Prioritas", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          LndNeedPriority.entries.forEach { pr ->
            FilterChip(selected = priority == pr, onClick = { priority = pr }, label = { Text(pr.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = gap, onValueChange = { gap = it }, label = { Text("Deskripsi Kesenjangan Kompetensi") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = justification, onValueChange = { justification = it }, label = { Text("Justifikasi Operasional / Kepatuhan") }, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { mandatory = !mandatory }, verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = mandatory, onCheckedChange = { mandatory = it })
          Text("Mandatori Kepatuhan / Regulasi")
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { if (title.isNotBlank()) onSubmit(title.trim(), scope, priority, gap.trim(), justification.trim(), mandatory) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_need_submit_btn"),
      ) { Text("Kirim Pengajuan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun LndProgramScheduleDialog(
  catalog: List<LndCatalogCourse>,
  onDismiss: () -> Unit,
  onSave: (
    catalogId: String?,
    title: String,
    delivery: LndDeliveryType,
    capacity: Int,
    instructor: String,
    locationName: String,
    locationMode: LndLocationMode,
    sessionDate: String,
    startTime: String,
    endTime: String,
  ) -> Unit,
) {
  var selectedCatId by remember { mutableStateOf(catalog.firstOrNull()?.id) }
  var title by remember { mutableStateOf(catalog.firstOrNull()?.title ?: "") }
  var delivery by remember { mutableStateOf(LndDeliveryType.INTERNAL) }
  var capacity by remember { mutableStateOf("25") }
  var instructor by remember { mutableStateOf("") }
  var location by remember { mutableStateOf("Ruang Pelatihan Utama") }
  var mode by remember { mutableStateOf(LndLocationMode.ONSITE) }
  var sessionDate by remember { mutableStateOf("2026-06-15") }
  var startTime by remember { mutableStateOf("09:00") }
  var endTime by remember { mutableStateOf("12:00") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Program & Jadwal Sesi") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (catalog.isNotEmpty()) {
          Text("Kursus Katalog", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            catalog.forEach { c ->
              FilterChip(
                selected = selectedCatId == c.id,
                onClick = { selectedCatId = c.id; if (title.isBlank()) title = c.title },
                label = { Text(c.courseCode) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Program Pelatihan") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("lnd_prog_title_input"))
        OutlinedTextField(value = capacity, onValueChange = { capacity = it }, label = { Text("Kapasitas Maksimal Peserta") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = instructor, onValueChange = { instructor = it }, label = { Text("Nama Instruktur / Fasilitator") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("Lokasi / Link Meeting") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          LndLocationMode.entries.forEach { m ->
            FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = sessionDate, onValueChange = { sessionDate = it }, label = { Text("Tanggal Sesi (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = startTime, onValueChange = { startTime = it }, label = { Text("Mulai (HH:mm)") }, singleLine = true, modifier = Modifier.weight(1f))
          OutlinedTextField(value = endTime, onValueChange = { endTime = it }, label = { Text("Selesai (HH:mm)") }, singleLine = true, modifier = Modifier.weight(1f))
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (title.isNotBlank()) {
            onSave(selectedCatId, title.trim(), delivery, (capacity.toIntOrNull() ?: 25).coerceAtLeast(1), instructor.trim(), location.trim(), mode, sessionDate.trim(), startTime.trim(), endTime.trim())
          }
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_prog_save_btn"),
      ) { Text("Buat Program") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
