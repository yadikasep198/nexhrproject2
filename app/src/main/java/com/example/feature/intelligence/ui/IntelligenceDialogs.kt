package com.example.feature.intelligence.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.feature.intelligence.FilterOption
import com.example.feature.intelligence.ForecastMethod
import com.example.feature.intelligence.ForecastMetricCode
import com.example.feature.intelligence.InsightActionStatus
import com.example.feature.intelligence.IntelligenceFilter
import com.example.feature.intelligence.IntelligenceFiltersMeta
import com.example.feature.intelligence.IntelligenceSettings
import com.example.feature.intelligence.RiskInsightItem

@Composable
fun IntelligenceFilterDialog(
  currentFilter: IntelligenceFilter,
  filtersMeta: IntelligenceFiltersMeta,
  onDismiss: () -> Unit,
  onApply: (IntelligenceFilter) -> Unit,
) {
  var startDate by remember { mutableStateOf(currentFilter.startDate.orEmpty()) }
  var endDate by remember { mutableStateOf(currentFilter.endDate.orEmpty()) }
  var selectedBranchId by remember { mutableStateOf(currentFilter.branchId) }
  var selectedDeptId by remember { mutableStateOf(currentFilter.departmentId) }
  var selectedType by remember { mutableStateOf(currentFilter.employmentType) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Filter Multi-Dimensi") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = startDate,
          onValueChange = { startDate = it },
          label = { Text("Tanggal Mulai (YYYY-MM-DD)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = endDate,
          onValueChange = { endDate = it },
          label = { Text("Tanggal Akhir (YYYY-MM-DD)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        if (filtersMeta.departments.isNotEmpty()) {
          Text("Departemen", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
              selected = selectedDeptId == null,
              onClick = { selectedDeptId = null },
              label = { Text("Semua") },
              modifier = Modifier.heightIn(min = 48.dp),
            )
            filtersMeta.departments.forEach { d ->
              FilterChip(
                selected = selectedDeptId == d.id,
                onClick = { selectedDeptId = d.id },
                label = { Text(d.name) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        if (filtersMeta.branches.isNotEmpty()) {
          Text("Cabang", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
              selected = selectedBranchId == null,
              onClick = { selectedBranchId = null },
              label = { Text("Semua") },
              modifier = Modifier.heightIn(min = 48.dp),
            )
            filtersMeta.branches.forEach { b ->
              FilterChip(
                selected = selectedBranchId == b.id,
                onClick = { selectedBranchId = b.id },
                label = { Text(b.name) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        Text("Tipe Kerja", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(null to "Semua", "FULL_TIME" to "Tetap", "CONTRACT" to "PKWT/Kontrak", "PART_TIME" to "Paruh Waktu").forEach { (k, label) ->
            FilterChip(
              selected = selectedType == k,
              onClick = { selectedType = k },
              label = { Text(label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onApply(
            currentFilter.copy(
              startDate = startDate.trim().ifBlank { null },
              endDate = endDate.trim().ifBlank { null },
              branchId = selectedBranchId,
              departmentId = selectedDeptId,
              employmentType = selectedType,
            ),
          )
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Terapkan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun IntelligenceRunForecastDialog(
  departments: List<FilterOption>,
  onDismiss: () -> Unit,
  onSubmit: (ForecastMetricCode, Int, ForecastMethod, String?, String) -> Unit,
) {
  var metric by remember { mutableStateOf(ForecastMetricCode.HEADCOUNT) }
  var horizon by remember { mutableIntStateOf(6) }
  var method by remember { mutableStateOf(ForecastMethod.LINEAR_TREND) }
  var deptId by remember { mutableStateOf<String?>(null) }
  var assumptionNote by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Jalankan Proyeksi Statistik") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text("Metrik Proyeksi", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          ForecastMetricCode.entries.forEach { m ->
            FilterChip(selected = metric == m, onClick = { metric = m }, label = { Text(m.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Text("Horizon Waktu", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(3, 6, 12).forEach { h ->
            FilterChip(selected = horizon == h, onClick = { horizon = h }, label = { Text("$h Bulan") }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Text("Metode Statistik", style = MaterialTheme.typography.labelMedium)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          ForecastMethod.entries.forEach { m ->
            FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        if (departments.isNotEmpty()) {
          Text("Departemen (Opsional)", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = deptId == null, onClick = { deptId = null }, label = { Text("Seluruh Perusahaan") }, modifier = Modifier.heightIn(min = 48.dp))
            departments.forEach { d ->
              FilterChip(selected = deptId == d.id, onClick = { deptId = d.id }, label = { Text(d.name) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
        OutlinedTextField(
          value = assumptionNote,
          onValueChange = { assumptionNote = it },
          label = { Text("Catatan Asumsi Perencana (Opsional)") },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(metric, horizon, method, deptId, assumptionNote) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("intelligence_confirm_forecast_btn"),
      ) { Text("Hitung Proyeksi") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun IntelligenceCreateScenarioDialog(
  canViewCost: Boolean,
  onDismiss: () -> Unit,
  onSubmit: (String, String, Int, Double, Double, Double, String) -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var period by remember { mutableStateOf("Q3–Q4") }
  var hiresText by remember { mutableStateOf("5") }
  var attritionText by remember { mutableStateOf("0") }
  var otText by remember { mutableStateOf("10") }
  var salaryText by remember { mutableStateOf("0") }
  var note by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Simulasi What-If Terisolasi") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nama Skenario") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("scenario_name_input"),
        )
        OutlinedTextField(
          value = period,
          onValueChange = { period = it },
          label = { Text("Periode Perencanaan") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = hiresText,
          onValueChange = { hiresText = it },
          label = { Text("Tambahan Rekrutmen (orang)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = attritionText,
          onValueChange = { attritionText = it },
          label = { Text("Delta Attrition (%)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = otText,
          onValueChange = { otText = it },
          label = { Text("Efisiensi Lembur (0–50%)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        if (canViewCost) {
          OutlinedTextField(
            value = salaryText,
            onValueChange = { salaryText = it },
            label = { Text("Asumsi Perubahan Kompensasi (%)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
        OutlinedTextField(
          value = note,
          onValueChange = { note = it },
          label = { Text("Catatan Asumsi") },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(
            name,
            period,
            hiresText.toIntOrNull() ?: 0,
            attritionText.toDoubleOrNull() ?: 0.0,
            otText.toDoubleOrNull() ?: 0.0,
            if (canViewCost) salaryText.toDoubleOrNull() ?: 0.0 else 0.0,
            note,
          )
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("scenario_submit_btn"),
      ) { Text("Simpan Simulasi") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun IntelligenceDecisionActionDialog(
  insight: RiskInsightItem,
  assignees: List<FilterOption>,
  onDismiss: () -> Unit,
  onSubmit: (InsightActionStatus, String?, String, String?, String, String) -> Unit,
) {
  var status by remember { mutableStateOf(insight.actionStatus) }
  var assignedId by remember { mutableStateOf(insight.assignedEmployeeId) }
  var actionPlan by remember { mutableStateOf(insight.actionPlan) }
  var dueDate by remember { mutableStateOf(insight.dueDate.orEmpty()) }
  var followUpNote by remember { mutableStateOf(insight.followUpNote) }
  var resolutionNote by remember { mutableStateOf(insight.resolutionNote) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tindak Lanjut Keputusan") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(insight.title, style = MaterialTheme.typography.labelLarge)
        Text("Status Tindak Lanjut", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(
            InsightActionStatus.ACKNOWLEDGED,
            InsightActionStatus.ACTION_ASSIGNED,
            InsightActionStatus.IN_PROGRESS,
            InsightActionStatus.RESOLVED,
            InsightActionStatus.DISMISSED,
          ).forEach { st ->
            FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        if (assignees.isNotEmpty()) {
          Text("Penanggung Jawab", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = assignedId == null, onClick = { assignedId = null }, label = { Text("Belum Ditentukan") }, modifier = Modifier.heightIn(min = 48.dp))
            assignees.forEach { emp ->
              FilterChip(selected = assignedId == emp.id, onClick = { assignedId = emp.id }, label = { Text(emp.name) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
        OutlinedTextField(
          value = actionPlan,
          onValueChange = { actionPlan = it },
          label = { Text("Rencana Tindak Lanjut") },
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = dueDate,
          onValueChange = { dueDate = it },
          label = { Text("Tenggat (YYYY-MM-DD, Opsional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = followUpNote,
          onValueChange = { followUpNote = it },
          label = { Text("Catatan Progres") },
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = resolutionNote,
          onValueChange = { resolutionNote = it },
          label = { Text("Catatan Penyelesaian (Wajib bila Selesai)") },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(status, assignedId, actionPlan, dueDate.trim().ifBlank { null }, followUpNote, resolutionNote) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("decision_submit_btn"),
      ) { Text("Simpan Keputusan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun IntelligenceSettingsDialog(
  current: IntelligenceSettings,
  onDismiss: () -> Unit,
  onSubmit: (IntelligenceSettings) -> Unit,
) {
  var minGroup by remember { mutableStateOf(current.smallGroupMinSize.toString()) }
  var minHistory by remember { mutableStateOf(current.minForecastHistoryMonths.toString()) }
  var attThr by remember { mutableStateOf(current.attendanceRiskPctThreshold.toString()) }
  var otThr by remember { mutableStateOf(current.overtimeRiskHoursThreshold.toString()) }
  var attrThr by remember { mutableStateOf(current.attritionRiskPctThreshold.toString()) }
  var cmpThr by remember { mutableStateOf(current.complianceRiskPctThreshold.toString()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Pengaturan Tata Kelola Intelijen") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = minGroup,
          onValueChange = { minGroup = it },
          label = { Text("Batas Privasi K-Anonymity (min 3–50)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = minHistory,
          onValueChange = { minHistory = it },
          label = { Text("Min. Histori Proyeksi (3–24 bln)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = attThr,
          onValueChange = { attThr = it },
          label = { Text("Ambang Risiko Kehadiran (%)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = otThr,
          onValueChange = { otThr = it },
          label = { Text("Ambang Risiko Lembur (jam/org)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = attrThr,
          onValueChange = { attrThr = it },
          label = { Text("Ambang Risiko Attrition (%)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = cmpThr,
          onValueChange = { cmpThr = it },
          label = { Text("Ambang Risiko Kepatuhan (%)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(
            IntelligenceSettings(
              smallGroupMinSize = minGroup.toIntOrNull() ?: current.smallGroupMinSize,
              minForecastHistoryMonths = minHistory.toIntOrNull() ?: current.minForecastHistoryMonths,
              attendanceRiskPctThreshold = attThr.toDoubleOrNull() ?: current.attendanceRiskPctThreshold,
              overtimeRiskHoursThreshold = otThr.toDoubleOrNull() ?: current.overtimeRiskHoursThreshold,
              attritionRiskPctThreshold = attrThr.toDoubleOrNull() ?: current.attritionRiskPctThreshold,
              complianceRiskPctThreshold = cmpThr.toDoubleOrNull() ?: current.complianceRiskPctThreshold,
            ),
          )
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
