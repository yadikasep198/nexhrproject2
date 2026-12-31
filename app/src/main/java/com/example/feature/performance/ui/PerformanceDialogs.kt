package com.example.feature.performance.ui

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
import com.example.feature.performance.GoalLevel
import com.example.feature.performance.KpiMeasurementMethod
import com.example.feature.performance.PerformanceCycle
import com.example.feature.performance.PerformanceGoal
import com.example.feature.performance.PerformanceKpiAssignment
import com.example.feature.performance.PerformanceTenantSettings
import com.example.feature.performance.TeamEmployeeOption

@Composable
internal fun KpiFormDialog(
  cycles: List<PerformanceCycle>,
  teamEmployees: List<TeamEmployeeOption>,
  activeCycleId: String?,
  onDismiss: () -> Unit,
  onSave: (
    code: String,
    title: String,
    category: String,
    description: String,
    unit: String,
    method: KpiMeasurementMethod,
    weightPct: Double,
    targetVal: Double,
    cycleId: String?,
    assignEmployeeId: String?,
  ) -> Unit,
) {
  var code by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var category by remember { mutableStateOf("OPERATIONAL") }
  var description by remember { mutableStateOf("") }
  var unit by remember { mutableStateOf("%") }
  var method by remember { mutableStateOf(KpiMeasurementMethod.HIGHER_IS_BETTER) }
  var weight by remember { mutableStateOf("25") }
  var target by remember { mutableStateOf("100") }
  var selectedCycleId by remember { mutableStateOf(activeCycleId) }
  var selectedEmpId by remember { mutableStateOf(teamEmployees.firstOrNull()?.id) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat / Perbarui KPI") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode KPI (mis. KPI-SLA-01)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("perf_kpi_code_input"))
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul KPI") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("perf_kpi_title_input"))
        Text("Kategori KPI", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("DELIVERY", "QUALITY", "EFFICIENCY", "GROWTH", "COMPLIANCE", "CUSTOMER", "LEADERSHIP", "OPERATIONAL").forEach { cat ->
            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Deskripsi") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Satuan") }, singleLine = true, modifier = Modifier.weight(1f))
          OutlinedTextField(value = weight, onValueChange = { weight = it }, label = { Text("Bobot (%)") }, singleLine = true, modifier = Modifier.weight(1f))
          OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text("Target") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Text("Metode Pengukuran", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          KpiMeasurementMethod.entries.forEach { m ->
            FilterChip(
              selected = method == m,
              onClick = { method = m },
              label = { Text(m.label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        if (cycles.isNotEmpty()) {
          Text("Siklus Target", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            cycles.forEach { c ->
              FilterChip(
                selected = selectedCycleId == c.id,
                onClick = { selectedCycleId = c.id },
                label = { Text(c.title) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        if (teamEmployees.isNotEmpty()) {
          Text("Tugaskan ke Karyawan", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = selectedEmpId == null, onClick = { selectedEmpId = null }, label = { Text("Template Saja") }, modifier = Modifier.heightIn(min = 48.dp))
            teamEmployees.forEach { e ->
              FilterChip(selected = selectedEmpId == e.id, onClick = { selectedEmpId = e.id }, label = { Text(e.fullName) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            code.trim(),
            title.trim(),
            category.trim(),
            description.trim(),
            unit.trim().ifBlank { "%" },
            method,
            weight.toDoubleOrNull() ?: 20.0,
            target.toDoubleOrNull() ?: 100.0,
            selectedCycleId,
            selectedEmpId,
          )
        },
        enabled = code.isNotBlank() && title.isNotBlank(),
        modifier = Modifier.heightIn(min = 48.dp).testTag("perf_kpi_save_btn"),
      ) { Text("Simpan KPI") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun KpiMeasurementDialog(
  assignment: PerformanceKpiAssignment,
  onDismiss: () -> Unit,
  onSubmit: (actualValue: Double, evidencePath: String?) -> Unit,
) {
  var actualStr by remember { mutableStateOf(assignment.latestActual?.toString() ?: "") }
  var evidenceStr by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Catat Aktual KPI (${assignment.kpiCode})") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${assignment.kpiTitle} • Target: ${assignment.targetValue ?: "-"} ${assignment.measurementUnit}", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
          value = actualStr,
          onValueChange = { actualStr = it },
          label = { Text("Nilai Aktual (${assignment.measurementUnit})") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("perf_kpi_actual_input"),
        )
        OutlinedTextField(
          value = evidenceStr,
          onValueChange = { evidenceStr = it },
          label = { Text("Path Bukti Storage Private (opsional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val valNum = actualStr.toDoubleOrNull()
          if (valNum != null) {
            onSubmit(valNum, evidenceStr.trim().takeIf(String::isNotBlank))
          }
        },
        enabled = actualStr.toDoubleOrNull() != null,
        modifier = Modifier.heightIn(min = 48.dp).testTag("perf_kpi_measure_submit_btn"),
      ) { Text("Hitung & Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun GoalFormDialog(
  activeCycleId: String?,
  teamEmployees: List<TeamEmployeeOption>,
  canAssignOthers: Boolean,
  onDismiss: () -> Unit,
  onSave: (
    level: GoalLevel,
    title: String,
    specific: String,
    measurable: String,
    deadline: String,
    weightPct: Double,
    targetVal: Double,
    ownerEmpId: String?,
  ) -> Unit,
) {
  var level by remember { mutableStateOf(GoalLevel.INDIVIDUAL) }
  var title by remember { mutableStateOf("") }
  var specific by remember { mutableStateOf("") }
  var measurable by remember { mutableStateOf("") }
  var deadline by remember { mutableStateOf("2026-12-31") }
  var weight by remember { mutableStateOf("25") }
  var target by remember { mutableStateOf("100") }
  var ownerId by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Goal SMART") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Level Goal", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          GoalLevel.entries.forEach { lv ->
            FilterChip(selected = level == lv, onClick = { level = lv }, label = { Text(lv.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Goal") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("perf_goal_title_input"))
        OutlinedTextField(value = specific, onValueChange = { specific = it }, label = { Text("Specific (Sasaran Jelas)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = measurable, onValueChange = { measurable = it }, label = { Text("Measurable (Ukuran Sukses)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = deadline, onValueChange = { deadline = it }, label = { Text("Deadline (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = weight, onValueChange = { weight = it }, label = { Text("Bobot (%)") }, singleLine = true, modifier = Modifier.weight(1f))
          OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text("Target") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        if (canAssignOthers && teamEmployees.isNotEmpty()) {
          Text("Pemilik Goal", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = ownerId == null, onClick = { ownerId = null }, label = { Text("Diri Sendiri") }, modifier = Modifier.heightIn(min = 48.dp))
            teamEmployees.forEach { e ->
              FilterChip(selected = ownerId == e.id, onClick = { ownerId = e.id }, label = { Text(e.fullName) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            level,
            title.trim(),
            specific.trim(),
            measurable.trim(),
            deadline.trim(),
            weight.toDoubleOrNull() ?: 25.0,
            target.toDoubleOrNull() ?: 100.0,
            ownerId,
          )
        },
        enabled = title.isNotBlank() && deadline.matches(Regex("""\d{4}-\d{2}-\d{2}""")),
        modifier = Modifier.heightIn(min = 48.dp).testTag("perf_goal_save_btn"),
      ) { Text("Simpan Goal") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun GoalProgressDialog(
  goal: PerformanceGoal,
  onDismiss: () -> Unit,
  onSubmit: (newVal: Double, note: String) -> Unit,
) {
  var valueStr by remember { mutableStateOf(goal.currentValue.toString()) }
  var noteStr by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Perbarui Progres Goal") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${goal.title} (Target: ${goal.targetValue})", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = valueStr, onValueChange = { valueStr = it }, label = { Text("Nilai Capaian Baru") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = noteStr, onValueChange = { noteStr = it }, label = { Text("Catatan Audit Progres (Wajib)") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = { valueStr.toDoubleOrNull()?.let { onSubmit(it, noteStr.trim()) } },
        enabled = valueStr.toDoubleOrNull() != null && noteStr.isNotBlank(),
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Simpan Progres") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun CycleFormDialog(
  onDismiss: () -> Unit,
  onCreate: (code: String, title: String, cycleType: String, startIso: String, endIso: String) -> Unit,
) {
  var code by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var type by remember { mutableStateOf("QUARTERLY") }
  var start by remember { mutableStateOf("2026-10-01") }
  var end by remember { mutableStateOf("2026-12-31") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Siklus Penilaian Kinerja") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode Siklus (mis. Q4-2026)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Nama Siklus") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("MONTHLY", "QUARTERLY", "SEMI_ANNUAL", "ANNUAL").forEach { t ->
            FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("Mulai (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("Selesai (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = { onCreate(code.trim(), title.trim(), type, start.trim(), end.trim()) },
        enabled = code.isNotBlank() && title.isNotBlank() && start.matches(Regex("""\d{4}-\d{2}-\d{2}""")) && end.matches(Regex("""\d{4}-\d{2}-\d{2}""")),
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Buat Siklus") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun PerformanceSettingsDialog(
  initial: PerformanceTenantSettings,
  onDismiss: () -> Unit,
  onSave: (PerformanceTenantSettings) -> Unit,
) {
  var enforce100 by remember { mutableStateOf(initial.enforceKpiWeight100) }
  var peerEnabled by remember { mutableStateOf(initial.peerFeedbackEnabled) }
  var reqSelf by remember { mutableStateOf(initial.requireSelfBeforeManager) }
  var scaleStr by remember { mutableStateOf(initial.scoringScaleMax.toString()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kebijakan Kinerja Perusahaan") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
          Checkbox(checked = enforce100, onCheckedChange = { enforce100 = it })
          Text("Wajibkan total bobot KPI = 100%", style = MaterialTheme.typography.bodyMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
          Checkbox(checked = peerEnabled, onCheckedChange = { peerEnabled = it })
          Text("Izinkan Peer Feedback antar rekan", style = MaterialTheme.typography.bodyMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
          Checkbox(checked = reqSelf, onCheckedChange = { reqSelf = it })
          Text("Self-assessment wajib sebelum penilaian manajer", style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedTextField(value = scaleStr, onValueChange = { scaleStr = it }, label = { Text("Skala Skor Maksimal (mis. 5.0)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            PerformanceTenantSettings(
              enforceKpiWeight100 = enforce100,
              scoringScaleMax = (scaleStr.toDoubleOrNull() ?: 5.0).coerceIn(1.0, 100.0),
              peerFeedbackEnabled = peerEnabled,
              requireSelfBeforeManager = reqSelf,
            ),
          )
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Simpan Kebijakan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}
