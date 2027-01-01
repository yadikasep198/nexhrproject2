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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.core.designsystem.color.NexColors
import com.example.feature.career.CareerOrgRef
import com.example.feature.career.CareerPathCategory
import com.example.feature.career.CareerPositionRef
import com.example.feature.career.MobilityApplicationItem
import com.example.feature.career.MobilityPreferenceItem

@Composable
internal fun MobilityPreferencesDialog(
  initial: MobilityPreferenceItem?,
  departments: List<CareerOrgRef>,
  divisions: List<CareerOrgRef>,
  branches: List<CareerOrgRef>,
  positions: List<CareerPositionRef>,
  onDismiss: () -> Unit,
  onSave: (
    deptId: String?,
    divId: String?,
    branchId: String?,
    posId: String?,
    track: CareerPathCategory,
    isOpen: Boolean,
    notes: String,
  ) -> Unit,
) {
  var selectedDeptId by remember { mutableStateOf(initial?.preferredDepartmentId) }
  var selectedDivId by remember { mutableStateOf(initial?.preferredDivisionId) }
  var selectedBranchId by remember { mutableStateOf(initial?.preferredBranchId) }
  var selectedPosId by remember { mutableStateOf(initial?.preferredPositionId) }
  var selectedTrack by remember {
    mutableStateOf(
      CareerPathCategory.entries.firstOrNull { it.name == initial?.preferredTrack } ?: CareerPathCategory.SPECIALIST,
    )
  }
  var isOpen by remember { mutableStateOf(initial?.isOpenToMobility ?: true) }
  var notes by remember { mutableStateOf(initial?.careerNotes.orEmpty()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Minat Karier Internal") },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Terbuka untuk peluang internal", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
          Switch(checked = isOpen, onCheckedChange = { isOpen = it }, modifier = Modifier.testTag("career_pref_open_switch"))
        }

        Text("Jalur Karier Pilihan", style = MaterialTheme.typography.labelLarge)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          CareerPathCategory.entries.forEach { cat ->
            FilterChip(
              selected = selectedTrack == cat,
              onClick = { selectedTrack = cat },
              label = { Text(cat.label) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("career_pref_track_${cat.name}"),
            )
          }
        }

        if (departments.isNotEmpty()) {
          Text("Departemen Tujuan", style = MaterialTheme.typography.labelLarge)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
              selected = selectedDeptId == null,
              onClick = { selectedDeptId = null },
              label = { Text("Semua") },
              modifier = Modifier.heightIn(min = 48.dp),
            )
            departments.forEach { d ->
              FilterChip(
                selected = selectedDeptId == d.id,
                onClick = { selectedDeptId = d.id },
                label = { Text(d.name) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }

        if (divisions.isNotEmpty()) {
          Text("Divisi Pilihan", style = MaterialTheme.typography.labelLarge)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
              selected = selectedDivId == null,
              onClick = { selectedDivId = null },
              label = { Text("Semua") },
              modifier = Modifier.heightIn(min = 48.dp),
            )
            divisions.forEach { dv ->
              FilterChip(
                selected = selectedDivId == dv.id,
                onClick = { selectedDivId = dv.id },
                label = { Text(dv.name) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }

        if (branches.isNotEmpty()) {
          Text("Cabang Pilihan", style = MaterialTheme.typography.labelLarge)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
              selected = selectedBranchId == null,
              onClick = { selectedBranchId = null },
              label = { Text("Semua") },
              modifier = Modifier.heightIn(min = 48.dp),
            )
            branches.forEach { br ->
              FilterChip(
                selected = selectedBranchId == br.id,
                onClick = { selectedBranchId = br.id },
                label = { Text(br.name) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }

        if (positions.isNotEmpty()) {
          Text("Posisi Target", style = MaterialTheme.typography.labelLarge)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
              selected = selectedPosId == null,
              onClick = { selectedPosId = null },
              label = { Text("Fleksibel") },
              modifier = Modifier.heightIn(min = 48.dp),
            )
            positions.forEach { p ->
              FilterChip(
                selected = selectedPosId == p.id,
                onClick = { selectedPosId = p.id },
                label = { Text(p.title) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }

        OutlinedTextField(
          value = notes,
          onValueChange = { notes = it },
          label = { Text("Catatan & Aspirasi Karier") },
          modifier = Modifier.fillMaxWidth().testTag("career_pref_notes_input"),
          minLines = 2,
          maxLines = 4,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(selectedDeptId, selectedDivId, selectedBranchId, selectedPosId, selectedTrack, isOpen, notes) },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_pref_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun MobilityReviewDialog(
  application: MobilityApplicationItem,
  canHrFinalize: Boolean,
  onDismiss: () -> Unit,
  onSubmitReview: (
    operation: String,
    screeningScore: Double?,
    conflictClear: Boolean,
    assessorNotes: String,
    effectiveDate: String?,
  ) -> Unit,
) {
  var scoreText by remember { mutableStateOf(application.latestScreeningScore?.toInt()?.toString().orEmpty()) }
  var notes by remember { mutableStateOf(application.latestAssessorNotes) }
  var conflictClear by remember { mutableStateOf(application.conflictVerifiedClear) }
  var effectiveDate by remember { mutableStateOf("") }
  var validationError by remember { mutableStateOf<String?>(null) }

  val stages = remember(canHrFinalize) {
    buildList {
      add("UNDER_REVIEW" to "Tinjau")
      add("SHORTLIST" to "Shortlist")
      add("INTERVIEW" to "Interview")
      add(if (canHrFinalize) "APPROVE_HR" to "Setujui HR" else "APPROVE_MANAGER" to "Rekomendasi Manajer")
      if (canHrFinalize) add("COMPLETE" to "Selesai")
      add("REJECT" to "Tolak")
    }
  }
  var selectedOp by remember { mutableStateOf("UNDER_REVIEW") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Evaluasi Lamaran Mobilitas") },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          "${application.employeeName} — ${application.opportunityTitle}",
          style = MaterialTheme.typography.titleSmall,
        )
        Text("Status saat ini: ${application.status}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)

        Text("Tahap Keputusan", style = MaterialTheme.typography.labelLarge)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          stages.forEach { (op, label) ->
            FilterChip(
              selected = selectedOp == op,
              onClick = { selectedOp = op },
              label = { Text(label) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("career_review_op_$op"),
            )
          }
        }

        OutlinedTextField(
          value = scoreText,
          onValueChange = { scoreText = it.filter { ch -> ch.isDigit() || ch == '.' } },
          label = { Text("Skor Asesmen (0–100)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("career_review_score_input"),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Bebas konflik kepentingan", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
          Switch(checked = conflictClear, onCheckedChange = { conflictClear = it }, modifier = Modifier.testTag("career_review_conflict_switch"))
        }

        OutlinedTextField(
          value = notes,
          onValueChange = { notes = it },
          label = { Text("Catatan Evaluator") },
          minLines = 2,
          maxLines = 4,
          modifier = Modifier.fillMaxWidth().testTag("career_review_notes_input"),
        )

        if (canHrFinalize) {
          OutlinedTextField(
            value = effectiveDate,
            onValueChange = { effectiveDate = it },
            label = { Text("Tanggal Efektif (opsional, YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }

        Text(
          "Catatan: persetujuan mobilitas bersifat pendukung keputusan dan tidak otomatis mengubah jabatan resmi tanpa alur transfer/promosi.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextSecondary,
        )

        validationError?.let {
          Text(it, style = MaterialTheme.typography.bodySmall, color = NexColors.Error)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val parsedScore = scoreText.takeIf(String::isNotBlank)?.toDoubleOrNull()
          if (scoreText.isNotBlank() && (parsedScore == null || parsedScore !in 0.0..100.0)) {
            validationError = "Skor harus berupa angka antara 0 sampai 100."
            return@Button
          }
          if (selectedOp == "APPROVE_HR" && !conflictClear) {
            validationError = "Selesaikan konflik kepentingan sebelum persetujuan HR."
            return@Button
          }
          validationError = null
          onSubmitReview(selectedOp, parsedScore, conflictClear, notes, effectiveDate.takeIf(String::isNotBlank))
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("career_review_submit_btn"),
      ) { Text("Kirim Evaluasi") }
    },
    dismissButton = {
      OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
