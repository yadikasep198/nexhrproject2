package com.example.feature.analytics.ui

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
import com.example.feature.analytics.AnalyticsFilter
import com.example.feature.analytics.AnalyticsPreferences
import com.example.feature.analytics.OrgFilterOptions
import com.example.feature.analytics.ReportCategory

@Composable
fun AnalyticsFilterDialog(
  currentFilter: AnalyticsFilter,
  options: OrgFilterOptions,
  defaultStart: String,
  defaultEnd: String,
  onDismiss: () -> Unit,
  onApply: (AnalyticsFilter) -> Unit,
) {
  var startDate by remember { mutableStateOf(currentFilter.startDate ?: defaultStart) }
  var endDate by remember { mutableStateOf(currentFilter.endDate ?: defaultEnd) }
  var timezoneId by remember { mutableStateOf(currentFilter.timezoneId) }
  var branchId by remember { mutableStateOf(currentFilter.branchId) }
  var departmentId by remember { mutableStateOf(currentFilter.departmentId) }
  var empStatus by remember { mutableStateOf(currentFilter.employmentStatus ?: "") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Filter Analitik Workforce") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(value = startDate, onValueChange = { startDate = it }, label = { Text("Tanggal Mulai (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = endDate, onValueChange = { endDate = it }, label = { Text("Tanggal Akhir (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Zona Waktu", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("Asia/Jakarta" to "WIB", "Asia/Makassar" to "WITA", "Asia/Jayapura" to "WIT").forEach { (tz, lbl) ->
            FilterChip(
              selected = timezoneId == tz,
              onClick = { timezoneId = tz },
              label = { Text(lbl) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        if (options.branches.isNotEmpty()) {
          Text("Cabang", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = branchId == null, onClick = { branchId = null }, label = { Text("Semua") }, modifier = Modifier.heightIn(min = 48.dp))
            options.branches.forEach { b ->
              FilterChip(selected = branchId == b.id, onClick = { branchId = b.id }, label = { Text(b.name) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
        if (options.departments.isNotEmpty()) {
          Text("Departemen", style = MaterialTheme.typography.labelMedium)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = departmentId == null, onClick = { departmentId = null }, label = { Text("Semua") }, modifier = Modifier.heightIn(min = 48.dp))
            options.departments.forEach { d ->
              FilterChip(selected = departmentId == d.id, onClick = { departmentId = d.id }, label = { Text(d.name) }, modifier = Modifier.heightIn(min = 48.dp))
            }
          }
        }
        OutlinedTextField(value = empStatus, onValueChange = { empStatus = it }, label = { Text("Status Karyawan (PKWTT/PKWT/dll)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onApply(
            currentFilter.copy(
              startDate = startDate.trim().takeIf(String::isNotBlank),
              endDate = endDate.trim().takeIf(String::isNotBlank),
              timezoneId = timezoneId,
              branchId = branchId,
              departmentId = departmentId,
              employmentStatus = empStatus.trim().uppercase().takeIf(String::isNotBlank),
            ),
          )
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("wfa_filter_apply_btn"),
      ) { Text("Terapkan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun AnalyticsPreferencesDialog(
  initial: AnalyticsPreferences,
  onDismiss: () -> Unit,
  onSave: (AnalyticsPreferences) -> Unit,
) {
  var minAtt by remember { mutableStateOf(initial.minAttendanceRatePct.toString()) }
  var maxLate by remember { mutableStateOf(initial.maxLateRatePct.toString()) }
  var maxLeave by remember { mutableStateOf(initial.maxLeaveUtilizationPct.toString()) }
  var maxTurn by remember { mutableStateOf(initial.maxMonthlyTurnoverPct.toString()) }
  var minGroup by remember { mutableStateOf(initial.smallGroupMinSize.toString()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Threshold Alert & Privasi") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = minAtt, onValueChange = { minAtt = it }, label = { Text("Min Attendance Rate (%)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = maxLate, onValueChange = { maxLate = it }, label = { Text("Max Late Rate (%)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = maxLeave, onValueChange = { maxLeave = it }, label = { Text("Max Leave Utilization (%)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = maxTurn, onValueChange = { maxTurn = it }, label = { Text("Max Turnover Bulanan (%)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = minGroup, onValueChange = { minGroup = it }, label = { Text("Min Ukuran Grup Privasi (>=3)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            initial.copy(
              minAttendanceRatePct = minAtt.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: initial.minAttendanceRatePct,
              maxLateRatePct = maxLate.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: initial.maxLateRatePct,
              maxLeaveUtilizationPct = maxLeave.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: initial.maxLeaveUtilizationPct,
              maxMonthlyTurnoverPct = maxTurn.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: initial.maxMonthlyTurnoverPct,
              smallGroupMinSize = (minGroup.toIntOrNull() ?: initial.smallGroupMinSize).coerceAtLeast(3),
            ),
          )
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("wfa_prefs_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun SaveReportDefinitionDialog(
  category: ReportCategory,
  selectedFields: List<String>,
  startDate: String,
  endDate: String,
  onDismiss: () -> Unit,
  onSave: (code: String, title: String, isShared: Boolean) -> Unit,
) {
  var code by remember { mutableStateOf("RPT-${category.name.take(4)}") }
  var title by remember { mutableStateOf("Laporan ${category.label}") }
  var isShared by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Simpan Konfigurasi Laporan") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Kategori: ${category.label} • Kolom: ${selectedFields.size} • $startDate s/d $endDate", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode Laporan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Laporan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = isShared, onCheckedChange = { isShared = it })
          Text("Bagikan dengan tim/tenant sesuai izin")
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { if (code.isNotBlank() && title.isNotBlank()) onSave(code.trim(), title.trim(), isShared) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("wfa_save_def_confirm_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
