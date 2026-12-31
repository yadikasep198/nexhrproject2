package com.example.feature.calendar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.feature.calendar.AvailabilityStatus
import com.example.feature.calendar.HolidayBatchImportInput
import com.example.feature.calendar.HolidayCategory
import com.example.feature.calendar.HolidayScopeType
import com.example.feature.calendar.HolidayValidationStatus
import com.example.feature.calendar.WorkweekType

@Composable
fun HolidayFormDialog(
  defaultDate: String,
  onDismiss: () -> Unit,
  onSubmit: (
    date: String,
    name: String,
    description: String,
    category: HolidayCategory,
    scope: HolidayScopeType,
    sourceReference: String,
    status: HolidayValidationStatus,
    partialStart: String?,
    partialEnd: String?,
  ) -> Unit,
) {
  var date by remember { mutableStateOf(defaultDate) }
  var name by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var category by remember { mutableStateOf(HolidayCategory.COMPANY) }
  var scope by remember { mutableStateOf(HolidayScopeType.COMPANY) }
  var sourceRef by remember { mutableStateOf("") }
  var status by remember { mutableStateOf(HolidayValidationStatus.DRAFT) }
  var partialStart by remember { mutableStateOf("12:00") }
  var partialEnd by remember { mutableStateOf("17:00") }

  val needsSource = status in setOf(HolidayValidationStatus.VERIFIED, HolidayValidationStatus.PUBLISHED) &&
    category in setOf(HolidayCategory.NATIONAL, HolidayCategory.JOINT_LEAVE, HolidayCategory.REGIONAL)
  val isPartial = category == HolidayCategory.PARTIAL_CLOSURE
  val canSubmit = date.length == 10 && name.isNotBlank() && (!needsSource || sourceRef.isNotBlank())

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tambah Hari Libur") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = date,
          onValueChange = { date = it.trim() },
          label = { Text("Tanggal (YYYY-MM-DD)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("cal_holiday_date_input"),
        )
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nama Hari Libur") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("cal_holiday_name_input"),
        )
        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Keterangan (opsional)") },
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Kategori", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
          listOf(HolidayCategory.NATIONAL, HolidayCategory.JOINT_LEAVE, HolidayCategory.COMPANY).forEach { cat ->
            FilterChip(
              selected = category == cat,
              onClick = {
                category = cat
                if (cat == HolidayCategory.NATIONAL || cat == HolidayCategory.JOINT_LEAVE) {
                  scope = HolidayScopeType.NATIONAL
                }
              },
              label = { Text(cat.label, maxLines = 1) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
          listOf(HolidayCategory.REGIONAL, HolidayCategory.COMPANY_CLOSURE, HolidayCategory.PARTIAL_CLOSURE).forEach { cat ->
            FilterChip(
              selected = category == cat,
              onClick = { category = cat },
              label = { Text(cat.label, maxLines = 1) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        if (isPartial) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = partialStart,
              onValueChange = { partialStart = it.trim() },
              label = { Text("Mulai (HH:mm)") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = partialEnd,
              onValueChange = { partialEnd = it.trim() },
              label = { Text("Selesai (HH:mm)") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }
        }
        OutlinedTextField(
          value = sourceRef,
          onValueChange = { sourceRef = it },
          label = { Text(if (needsSource) "Sumber Resmi (wajib)*" else "Sumber / Referensi SK") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("cal_holiday_source_input"),
        )
        Text("Status Validasi", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(
            HolidayValidationStatus.DRAFT,
            HolidayValidationStatus.VERIFIED,
            HolidayValidationStatus.PUBLISHED,
          ).forEach { st ->
            FilterChip(
              selected = status == st,
              onClick = { status = st },
              label = { Text(st.label, maxLines = 1) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = canSubmit,
        onClick = {
          onSubmit(
            date,
            name.trim(),
            description.trim(),
            category,
            scope,
            sourceRef.trim(),
            status,
            if (isPartial) partialStart else null,
            if (isPartial) partialEnd else null,
          )
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("cal_holiday_submit_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun HolidayImportDialog(
  onDismiss: () -> Unit,
  onImport: (items: List<HolidayBatchImportInput>, sourceReference: String) -> Unit,
) {
  var sourceRef by remember { mutableStateOf("") }
  var rawLines by remember { mutableStateOf("") }

  val parsedItems = remember(rawLines) {
    rawLines.lineSequence()
      .map { it.trim() }
      .filter { it.isNotBlank() }
      .mapNotNull { line ->
        val parts = line.split(",").map { it.trim() }
        if (parts.size < 2 || parts[0].length != 10 || parts[1].isBlank()) return@mapNotNull null
        val cat = parts.getOrNull(2)?.uppercase()?.let { raw ->
          runCatching { HolidayCategory.valueOf(raw) }.getOrNull()
        } ?: HolidayCategory.NATIONAL
        HolidayBatchImportInput(
          holidayDate = parts[0],
          name = parts[1],
          holidayCategory = cat,
          description = parts.getOrNull(3).orEmpty(),
        )
      }
      .toList()
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Impor Batch Hari Libur") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          "Format per baris: YYYY-MM-DD, Nama Libur, KATEGORI (NATIONAL/JOINT_LEAVE/COMPANY/REGIONAL)",
          style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
          value = sourceRef,
          onValueChange = { sourceRef = it },
          label = { Text("Nomor SK / Sumber Resmi (wajib)*") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("cal_import_source_input"),
        )
        OutlinedTextField(
          value = rawLines,
          onValueChange = { rawLines = it },
          label = { Text("Daftar Hari Libur (CSV baris)") },
          minLines = 4,
          modifier = Modifier.fillMaxWidth().testTag("cal_import_lines_input"),
        )
        Text(
          "Terdeteksi valid: ${parsedItems.size} baris (maks. 100).",
          style = MaterialTheme.typography.labelSmall,
        )
      }
    },
    confirmButton = {
      TextButton(
        enabled = sourceRef.isNotBlank() && parsedItems.isNotEmpty() && parsedItems.size <= 100,
        onClick = { onImport(parsedItems, sourceRef.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("cal_import_submit_btn"),
      ) { Text("Impor (${parsedItems.size})") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun WorkingDayPolicyDialog(
  defaultEffectiveFrom: String,
  onDismiss: () -> Unit,
  onSubmit: (
    code: String,
    name: String,
    workweekType: WorkweekType,
    workingDays: List<Int>,
    weeklyRestDays: List<Int>,
    effectiveFrom: String,
    legalBasis: String,
  ) -> Unit,
) {
  var code by remember { mutableStateOf("") }
  var name by remember { mutableStateOf("") }
  var workweekType by remember { mutableStateOf(WorkweekType.FIVE_DAY) }
  var effectiveFrom by remember { mutableStateOf(defaultEffectiveFrom) }
  var legalBasis by remember { mutableStateOf("") }

  val (workDays, restDays) = when (workweekType) {
    WorkweekType.FIVE_DAY -> listOf(1, 2, 3, 4, 5) to listOf(6, 7)
    WorkweekType.SIX_DAY -> listOf(1, 2, 3, 4, 5, 6) to listOf(7)
    WorkweekType.CUSTOM, WorkweekType.FLEXIBLE -> listOf(1, 2, 3, 4, 5) to listOf(6, 7)
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kebijakan Hari Kerja") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = code,
          onValueChange = { code = it.uppercase() },
          label = { Text("Kode Kebijakan (mis. HO-5HARI)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("cal_wdp_code_input"),
        )
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nama Kebijakan") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("cal_wdp_name_input"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          WorkweekType.entries.forEach { wt ->
            FilterChip(
              selected = workweekType == wt,
              onClick = { workweekType = wt },
              label = { Text(wt.label, maxLines = 1) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        OutlinedTextField(
          value = effectiveFrom,
          onValueChange = { effectiveFrom = it.trim() },
          label = { Text("Efektif Mulai (YYYY-MM-DD)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = legalBasis,
          onValueChange = { legalBasis = it },
          label = { Text("Dasar Kebijakan / Regulasi") },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      TextButton(
        enabled = code.isNotBlank() && name.isNotBlank() && effectiveFrom.length == 10,
        onClick = { onSubmit(code.trim(), name.trim(), workweekType, workDays, restDays, effectiveFrom, legalBasis.trim()) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("cal_wdp_submit_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
fun AvailabilityOverrideDialog(
  defaultDate: String,
  onDismiss: () -> Unit,
  onSubmit: (
    employeeId: String,
    startDate: String,
    endDate: String,
    status: AvailabilityStatus,
    publicLabel: String,
    internalReason: String,
    isSensitive: Boolean,
  ) -> Unit,
) {
  var employeeId by remember { mutableStateOf("") }
  var startDate by remember { mutableStateOf(defaultDate) }
  var endDate by remember { mutableStateOf(defaultDate) }
  var status by remember { mutableStateOf(AvailabilityStatus.TEMPORARY_UNAVAILABILITY) }
  var publicLabel by remember { mutableStateOf("Tidak Tersedia Sementara") }
  var internalReason by remember { mutableStateOf("") }
  var isSensitive by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Override Ketersediaan") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = employeeId,
          onValueChange = { employeeId = it.trim() },
          label = { Text("Employee UUID") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = startDate,
            onValueChange = { startDate = it.trim() },
            label = { Text("Mulai") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = endDate,
            onValueChange = { endDate = it.trim() },
            label = { Text("Selesai") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(
            AvailabilityStatus.TEMPORARY_UNAVAILABILITY,
            AvailabilityStatus.UNAVAILABLE,
            AvailabilityStatus.AVAILABLE,
          ).forEach { st ->
            FilterChip(
              selected = status == st,
              onClick = { status = st },
              label = { Text(st.label, maxLines = 1) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        OutlinedTextField(
          value = publicLabel,
          onValueChange = { publicLabel = it },
          label = { Text("Label Publik (bebas data medis)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = internalReason,
          onValueChange = { internalReason = it },
          label = { Text("Alasan Internal (HR saja)") },
          modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = isSensitive, onCheckedChange = { isSensitive = it })
          Text("Tandai sensitif (disembunyikan dari tim)", style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = employeeId.length >= 32 && startDate.length == 10 && endDate.length == 10 && publicLabel.isNotBlank(),
        onClick = {
          onSubmit(employeeId, startDate, endDate, status, publicLabel.trim(), internalReason.trim(), isSensitive)
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("cal_override_submit_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
