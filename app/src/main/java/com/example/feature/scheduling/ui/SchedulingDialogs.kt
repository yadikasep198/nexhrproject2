package com.example.feature.scheduling.ui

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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.feature.scheduling.RotationType
import com.example.feature.scheduling.SchedulingEmployeeRef
import com.example.feature.scheduling.SchedulingShift
import com.example.feature.scheduling.SchedulingShiftPattern
import com.example.feature.scheduling.WorkSchedulePeriod

@Composable
internal fun ShiftEditorDialog(
  initialDate: String,
  onDismiss: () -> Unit,
  onSubmit: (
    code: String,
    name: String,
    pattern: SchedulingShiftPattern,
    startTime: String,
    endTime: String,
    breakMinutes: Int,
    paidBreak: Boolean,
    effectiveDate: String,
  ) -> Unit,
) {
  var code by remember { mutableStateOf("") }
  var name by remember { mutableStateOf("") }
  var pattern by remember { mutableStateOf(SchedulingShiftPattern.FIXED) }
  var startTime by remember { mutableStateOf("08:00") }
  var endTime by remember { mutableStateOf("17:00") }
  var breakMinText by remember { mutableStateOf("60") }
  var paidBreak by remember { mutableStateOf(false) }
  var effectiveDate by remember { mutableStateOf(initialDate) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Konfigurasi Shift") },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = code,
          onValueChange = { code = it },
          label = { Text("Kode Shift") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("sched_shift_code_input"),
        )
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nama Shift") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("sched_shift_name_input"),
        )
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          SchedulingShiftPattern.entries.forEach { p ->
            FilterChip(
              selected = pattern == p,
              onClick = { pattern = p },
              label = { Text(p.label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = startTime,
            onValueChange = { startTime = it },
            label = { Text("Mulai (HH:mm)") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = endTime,
            onValueChange = { endTime = it },
            label = { Text("Selesai (HH:mm)") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }
        OutlinedTextField(
          value = breakMinText,
          onValueChange = { breakMinText = it },
          label = { Text("Istirahat (menit)") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = paidBreak, onCheckedChange = { paidBreak = it })
          Text("Istirahat Dibayar (Paid Break)", style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(
          value = effectiveDate,
          onValueChange = { effectiveDate = it },
          label = { Text("Tanggal Efektif (YYYY-MM-DD)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          onSubmit(
            code.trim(),
            name.trim(),
            pattern,
            startTime.trim(),
            endTime.trim(),
            breakMinText.toIntOrNull() ?: 60,
            paidBreak,
            effectiveDate.trim(),
          )
        },
        enabled = code.isNotBlank() && name.isNotBlank(),
        modifier = Modifier.heightIn(min = 48.dp).testTag("sched_shift_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun WorkScheduleEditorDialog(
  shifts: List<SchedulingShift>,
  initialDate: String,
  onDismiss: () -> Unit,
  onSubmit: (
    code: String,
    name: String,
    defaultShiftId: String,
    period: WorkSchedulePeriod,
    effectiveFrom: String,
    effectiveTo: String?,
  ) -> Unit,
) {
  var code by remember { mutableStateOf("") }
  var name by remember { mutableStateOf("") }
  var selectedShiftId by remember { mutableStateOf(shifts.firstOrNull()?.id.orEmpty()) }
  var period by remember { mutableStateOf(WorkSchedulePeriod.WEEKLY) }
  var effectiveFrom by remember { mutableStateOf(initialDate) }
  var effectiveTo by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Jadwal Kerja (Draf)") },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode Jadwal") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Jadwal") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Periode:", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          WorkSchedulePeriod.entries.forEach { p ->
            FilterChip(selected = period == p, onClick = { period = p }, label = { Text(p.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Text("Shift Default:", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          shifts.filter { !it.isArchived }.forEach { s ->
            FilterChip(selected = selectedShiftId == s.id, onClick = { selectedShiftId = s.id }, label = { Text(s.code) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = effectiveFrom, onValueChange = { effectiveFrom = it }, label = { Text("Mulai (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = effectiveTo, onValueChange = { effectiveTo = it }, label = { Text("Selesai (opsional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onSubmit(code.trim(), name.trim(), selectedShiftId, period, effectiveFrom.trim(), effectiveTo.trim().ifBlank { null }) },
        enabled = code.isNotBlank() && name.isNotBlank() && selectedShiftId.isNotBlank(),
        modifier = Modifier.heightIn(min = 48.dp).testTag("sched_create_schedule_confirm_btn"),
      ) { Text("Simpan Draf") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun ShiftAssignmentDialog(
  employees: List<SchedulingEmployeeRef>,
  shifts: List<SchedulingShift>,
  initialDate: String,
  onDismiss: () -> Unit,
  onSubmit: (employeeIds: List<String>, shiftId: String, effectiveFrom: String, effectiveTo: String?, reason: String) -> Unit,
) {
  val selectedEmployees = remember { mutableStateListOf<String>() }
  var selectedShiftId by remember { mutableStateOf(shifts.firstOrNull { it.isActive && !it.isArchived }?.id.orEmpty()) }
  var effectiveFrom by remember { mutableStateOf(initialDate) }
  var effectiveTo by remember { mutableStateOf("") }
  var reason by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tetapkan Shift Karyawan") },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text("Pilih Shift:", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          shifts.filter { it.isActive && !it.isArchived }.forEach { s ->
            FilterChip(selected = selectedShiftId == s.id, onClick = { selectedShiftId = s.id }, label = { Text("${s.code} (${s.displayRange})") }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Text("Pilih Karyawan (multi/bulk):", style = MaterialTheme.typography.labelMedium)
        employees.take(20).forEach { emp ->
          val checked = emp.id in selectedEmployees
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
              checked = checked,
              onCheckedChange = { if (it) selectedEmployees.add(emp.id) else selectedEmployees.remove(emp.id) },
            )
            Text("${emp.fullName} (${emp.employeeCode})", style = MaterialTheme.typography.bodySmall)
          }
        }
        OutlinedTextField(value = effectiveFrom, onValueChange = { effectiveFrom = it }, label = { Text("Mulai (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = effectiveTo, onValueChange = { effectiveTo = it }, label = { Text("Selesai (opsional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Alasan") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onSubmit(selectedEmployees.toList(), selectedShiftId, effectiveFrom.trim(), effectiveTo.trim().ifBlank { null }, reason.trim()) },
        enabled = selectedEmployees.isNotEmpty() && selectedShiftId.isNotBlank(),
        modifier = Modifier.heightIn(min = 48.dp).testTag("sched_assign_confirm_btn"),
      ) { Text("Tetapkan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun RotationRuleDialog(
  shifts: List<SchedulingShift>,
  initialDate: String,
  onDismiss: () -> Unit,
  onSubmit: (code: String, name: String, type: RotationType, shiftIds: List<String>, effectiveFrom: String) -> Unit,
) {
  var code by remember { mutableStateOf("") }
  var name by remember { mutableStateOf("") }
  var type by remember { mutableStateOf(RotationType.WEEKLY) }
  val chosenShifts = remember { mutableStateListOf<String>() }
  var effectiveFrom by remember { mutableStateOf(initialDate) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Aturan Rotasi Shift") },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode Aturan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Aturan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          RotationType.entries.forEach { t ->
            FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Text("Urutan Shift (klik untuk menambah):", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          shifts.filter { it.isActive && !it.isArchived }.forEach { s ->
            FilterChip(
              selected = false,
              onClick = { chosenShifts.add(s.id) },
              label = { Text("+ ${s.code}") },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        if (chosenShifts.isNotEmpty()) {
          Text("Pola saat ini: ${chosenShifts.size} langkah", style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(value = effectiveFrom, onValueChange = { effectiveFrom = it }, label = { Text("Mulai (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onSubmit(code.trim(), name.trim(), type, chosenShifts.toList(), effectiveFrom.trim()) },
        enabled = code.isNotBlank() && name.isNotBlank() && chosenShifts.isNotEmpty(),
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun ShiftExchangeDialog(
  selfEmployeeId: String,
  employees: List<SchedulingEmployeeRef>,
  shifts: List<SchedulingShift>,
  initialDate: String,
  onDismiss: () -> Unit,
  onSubmit: (
    targetEmployeeId: String,
    reqDate: String,
    tgtDate: String,
    reqShiftId: String,
    tgtShiftId: String,
    reason: String,
  ) -> Unit,
) {
  val peers = remember(employees, selfEmployeeId) { employees.filter { it.id != selfEmployeeId && it.isActive } }
  var targetEmpId by remember { mutableStateOf(peers.firstOrNull()?.id.orEmpty()) }
  var reqDate by remember { mutableStateOf(initialDate) }
  var tgtDate by remember { mutableStateOf(initialDate) }
  var reqShiftId by remember { mutableStateOf(shifts.firstOrNull { it.isActive }?.id.orEmpty()) }
  var tgtShiftId by remember { mutableStateOf(shifts.firstOrNull { it.isActive }?.id.orEmpty()) }
  var reason by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Ajukan Tukar Shift") },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text("Rekan Kerja:", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          peers.take(15).forEach { p ->
            FilterChip(selected = targetEmpId == p.id, onClick = { targetEmpId = p.id }, label = { Text(p.fullName) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = reqDate, onValueChange = { reqDate = it }, label = { Text("Tanggal Anda (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = tgtDate, onValueChange = { tgtDate = it }, label = { Text("Tanggal Rekan (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Shift Anda:", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          shifts.filter { it.isActive }.forEach { s ->
            FilterChip(selected = reqShiftId == s.id, onClick = { reqShiftId = s.id }, label = { Text(s.code) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        Text("Shift Rekan:", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          shifts.filter { it.isActive }.forEach { s ->
            FilterChip(selected = tgtShiftId == s.id, onClick = { tgtShiftId = s.id }, label = { Text(s.code) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Alasan Pertukaran") }, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onSubmit(targetEmpId, reqDate.trim(), tgtDate.trim(), reqShiftId, tgtShiftId, reason.trim()) },
        enabled = targetEmpId.isNotBlank() && reqShiftId.isNotBlank() && tgtShiftId.isNotBlank() && reason.isNotBlank(),
        modifier = Modifier.heightIn(min = 48.dp).testTag("sched_exchange_confirm_btn"),
      ) { Text("Kirim") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
