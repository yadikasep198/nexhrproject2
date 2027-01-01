package com.example.feature.engagement.ui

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
import com.example.feature.engagement.EmployeeFeedbackItem
import com.example.feature.engagement.EngagementOptionItem
import com.example.feature.engagement.EngagementTenantSettings
import com.example.feature.engagement.FeedbackCategory
import com.example.feature.engagement.RecognitionCategory
import com.example.feature.engagement.RecognitionSource
import com.example.feature.engagement.RecognitionVisibility
import com.example.feature.engagement.SurveyPrivacyMode

@Composable
internal fun SubmitFeedbackDialog(
  settings: EngagementTenantSettings,
  onDismiss: () -> Unit,
  onSubmit: (FeedbackCategory, SurveyPrivacyMode, String, String) -> Unit,
) {
  var category by remember { mutableStateOf(FeedbackCategory.SUGGESTION) }
  val availableModes = remember(settings) {
    buildList {
      add(SurveyPrivacyMode.IDENTIFIED)
      if (settings.allowConfidentialFeedback) add(SurveyPrivacyMode.CONFIDENTIAL)
      if (settings.allowAnonymousFeedback) add(SurveyPrivacyMode.ANONYMOUS)
    }
  }
  var privacyMode by remember(availableModes) {
    mutableStateOf(
      if (SurveyPrivacyMode.CONFIDENTIAL in availableModes) SurveyPrivacyMode.CONFIDENTIAL
      else availableModes.first(),
    )
  }
  var title by remember { mutableStateOf("") }
  var content by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kirim Umpan Balik / Saran") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text("Mode Privasi", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          availableModes.forEach { m ->
            FilterChip(
              selected = privacyMode == m,
              onClick = { privacyMode = m },
              label = { Text(m.label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        Text("Kategori", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(FeedbackCategory.SUGGESTION, FeedbackCategory.CULTURE, FeedbackCategory.WORKPLACE).forEach { c ->
            FilterChip(
              selected = category == c,
              onClick = { category = c },
              label = { Text(c.label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Judul") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("engagement_feedback_title_input"),
        )
        OutlinedTextField(
          value = content,
          onValueChange = { content = it },
          label = { Text("Detail saran atau kendala") },
          minLines = 3,
          modifier = Modifier.fillMaxWidth().testTag("engagement_feedback_content_input"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(category, privacyMode, title, content)
          onDismiss()
        },
        enabled = title.trim().length >= 3 && content.trim().length >= 10,
        modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_feedback_submit_btn"),
      ) { Text("Kirim") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun TriageFeedbackDialog(
  item: EmployeeFeedbackItem,
  onDismiss: () -> Unit,
  onSave: (String, String, String) -> Unit,
) {
  var statusOp by remember(item) { mutableStateOf("IN_REVIEW") }
  var internalNote by remember(item) { mutableStateOf(item.internalHrNotes) }
  var resolutionNote by remember(item) { mutableStateOf(item.resolutionNote) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tindak Lanjut HR") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(item.title, style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("IN_REVIEW" to "Tinjau", "ACTION_PLANNED" to "Rencana", "RESOLVED" to "Selesai").forEach { (op, lbl) ->
            FilterChip(
              selected = statusOp == op,
              onClick = { statusOp = op },
              label = { Text(lbl) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        OutlinedTextField(
          value = internalNote,
          onValueChange = { internalNote = it },
          label = { Text("Catatan Internal HR (rahasia)") },
          minLines = 2,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = resolutionNote,
          onValueChange = { resolutionNote = it },
          label = { Text("Ringkasan Penyelesaian (terlihat karyawan)") },
          minLines = 2,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(statusOp, internalNote, resolutionNote)
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_triage_save_btn"),
      ) { Text("Perbarui") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun SendRecognitionDialog(
  currentEmployeeId: String?,
  employees: List<EngagementOptionItem>,
  categories: List<RecognitionCategory>,
  canSendAsHr: Boolean,
  onDismiss: () -> Unit,
  onSend: (String, String, RecognitionSource, RecognitionVisibility, String) -> Unit,
) {
  val candidates = remember(employees, currentEmployeeId) {
    employees.filter { it.id.isNotBlank() && it.id != currentEmployeeId }
  }
  var recipientId by remember(candidates) { mutableStateOf(candidates.firstOrNull()?.id.orEmpty()) }
  val categoryCode by remember(categories) { mutableStateOf(categories.firstOrNull()?.code ?: "ACHIEVEMENT") }
  var source by remember { mutableStateOf(RecognitionSource.PEER) }
  var visibility by remember { mutableStateOf(RecognitionVisibility.PUBLIC) }
  var message by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kirim Apresiasi Non-Moneter") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text("Pilih Rekan / Karyawan", style = MaterialTheme.typography.labelMedium)
        candidates.take(6).forEach { emp ->
          FilterChip(
            selected = recipientId == emp.id,
            onClick = { recipientId = emp.id },
            label = { Text(emp.name) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
          )
        }
        Text("Sumber Apresiasi", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          val sources = if (canSendAsHr) RecognitionSource.entries else listOf(RecognitionSource.PEER, RecognitionSource.MANAGER)
          sources.forEach { s ->
            FilterChip(
              selected = source == s,
              onClick = { source = s },
              label = { Text(s.label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        Text("Visibilitas", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          RecognitionVisibility.entries.forEach { v ->
            FilterChip(
              selected = visibility == v,
              onClick = { visibility = v },
              label = { Text(v.label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        OutlinedTextField(
          value = message,
          onValueChange = { message = it },
          label = { Text("Pesan Apresiasi") },
          minLines = 2,
          modifier = Modifier.fillMaxWidth().testTag("engagement_recognition_message_input"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSend(recipientId, categoryCode, source, visibility, message)
          onDismiss()
        },
        enabled = recipientId.isNotBlank() && message.trim().length >= 5,
        modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_recognition_submit_btn"),
      ) { Text("Kirim") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
