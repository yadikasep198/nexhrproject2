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
import androidx.compose.material3.Checkbox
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
import com.example.feature.engagement.EngagementDimension
import com.example.feature.engagement.EngagementTenantSettings
import com.example.feature.engagement.PulseFrequency
import com.example.feature.engagement.QuestionType
import com.example.feature.engagement.SurveyPrivacyMode
import com.example.feature.engagement.SurveyType

@Composable
internal fun EngagementSettingsDialog(
  initial: EngagementTenantSettings,
  onDismiss: () -> Unit,
  onSave: (EngagementTenantSettings) -> Unit,
) {
  var minThreshold by remember(initial) { mutableStateOf(initial.minAggregationThreshold.toString()) }
  var allowConfidential by remember(initial) { mutableStateOf(initial.allowConfidentialFeedback) }
  var allowAnonymous by remember(initial) { mutableStateOf(initial.allowAnonymousFeedback) }
  var allowPeer by remember(initial) { mutableStateOf(initial.allowPeerRecognition) }
  var allowManager by remember(initial) { mutableStateOf(initial.allowManagerRecognition) }
  var allowHr by remember(initial) { mutableStateOf(initial.allowHrRecognition) }
  var allowRotation by remember(initial) { mutableStateOf(initial.allowPulseQuestionRotation) }
  var engRisk by remember(initial) { mutableStateOf(initial.engagementRiskThreshold.toString()) }
  var enpsRisk by remember(initial) { mutableStateOf(initial.enpsRiskThreshold.toString()) }
  var partRisk by remember(initial) { mutableStateOf(initial.participationRiskThreshold.toString()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kebijakan Engagement & Privasi") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = minThreshold,
          onValueChange = { minThreshold = it.filter(Char::isDigit) },
          label = { Text("Ambang k-anonymity minimal (3–50)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("engagement_settings_threshold_input"),
        )
        SwitchRow("Umpan balik rahasia", allowConfidential) { allowConfidential = it }
        SwitchRow("Umpan balik anonim", allowAnonymous) { allowAnonymous = it }
        SwitchRow("Apresiasi rekan kerja (Peer)", allowPeer) { allowPeer = it }
        SwitchRow("Apresiasi atasan (Manager)", allowManager) { allowManager = it }
        SwitchRow("Apresiasi HR", allowHr) { allowHr = it }
        SwitchRow("Rotasi pertanyaan Pulse", allowRotation) { allowRotation = it }
        OutlinedTextField(
          value = engRisk,
          onValueChange = { engRisk = it },
          label = { Text("Ambang risiko engagement (0–100)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = enpsRisk,
          onValueChange = { enpsRisk = it },
          label = { Text("Ambang risiko eNPS (-100 s.d. 100)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = partRisk,
          onValueChange = { partRisk = it },
          label = { Text("Ambang risiko partisipasi (%)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text(
          "Tindakan disipliner otomatis selalu dinonaktifkan demi keamanan psikologis karyawan.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            initial.copy(
              minAggregationThreshold = (minThreshold.toIntOrNull() ?: 5).coerceIn(3, 50),
              allowConfidentialFeedback = allowConfidential,
              allowAnonymousFeedback = allowAnonymous,
              allowPeerRecognition = allowPeer,
              allowManagerRecognition = allowManager,
              allowHrRecognition = allowHr,
              allowPulseQuestionRotation = allowRotation,
              engagementRiskThreshold = (engRisk.toDoubleOrNull() ?: 55.0).coerceIn(0.0, 100.0),
              enpsRiskThreshold = (enpsRisk.toIntOrNull() ?: -10).coerceIn(-100, 100),
              participationRiskThreshold = (partRisk.toDoubleOrNull() ?: 50.0).coerceIn(0.0, 100.0),
              noAutoDisciplinaryAction = true,
            ),
          )
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_settings_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun CreateSurveyDialog(
  onDismiss: () -> Unit,
  onCreate: (String, String, SurveyType, SurveyPrivacyMode, PulseFrequency, Boolean, String?) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var surveyType by remember { mutableStateOf(SurveyType.PULSE) }
  var privacyMode by remember { mutableStateOf(SurveyPrivacyMode.ANONYMOUS) }
  var frequency by remember { mutableStateOf(PulseFrequency.MONTHLY) }
  var rotationEnabled by remember { mutableStateOf(true) }
  var cycleKey by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Buat Survei Baru") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Judul Survei") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("engagement_create_survey_title"),
        )
        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Deskripsi Singkat") },
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Tipe Survei", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(SurveyType.ENGAGEMENT, SurveyType.PULSE, SurveyType.ENPS).forEach { t ->
            FilterChip(
              selected = surveyType == t,
              onClick = { surveyType = t },
              label = { Text(t.name) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        Text("Mode Privasi", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          SurveyPrivacyMode.entries.forEach { m ->
            FilterChip(
              selected = privacyMode == m,
              onClick = { privacyMode = m },
              label = { Text(m.label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        if (surveyType == SurveyType.PULSE) {
          Text("Frekuensi Pulse", style = MaterialTheme.typography.labelMedium)
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(PulseFrequency.WEEKLY, PulseFrequency.BIWEEKLY, PulseFrequency.MONTHLY).forEach { f ->
              FilterChip(
                selected = frequency == f,
                onClick = { frequency = f },
                label = { Text(f.label) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
          SwitchRow("Aktifkan rotasi pertanyaan", rotationEnabled) { rotationEnabled = it }
        }
        OutlinedTextField(
          value = cycleKey,
          onValueChange = { cycleKey = it },
          label = { Text("Kode Siklus (opsional, mis. 2027-Q1)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onCreate(title, description, surveyType, privacyMode, frequency, rotationEnabled, cycleKey.ifBlank { null })
          onDismiss()
        },
        enabled = title.trim().length >= 3,
        modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_create_survey_submit"),
      ) { Text("Buat Draf") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
internal fun AddQuestionDialog(
  dimensions: List<EngagementDimension>,
  onDismiss: () -> Unit,
  onAdd: (String, QuestionType, String?, Boolean, Boolean, String?, List<String>) -> Unit,
) {
  var text by remember { mutableStateOf("") }
  var qType by remember { mutableStateOf(QuestionType.LIKERT_5) }
  val selectedDimId by remember { mutableStateOf<String?>(dimensions.firstOrNull()?.id) }
  var isRequired by remember { mutableStateOf(true) }
  var isTemplate by remember { mutableStateOf(false) }
  var optionsText by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tambah Pertanyaan") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = text,
          onValueChange = { text = it },
          label = { Text("Teks Pertanyaan") },
          modifier = Modifier.fillMaxWidth().testTag("engagement_add_question_text"),
        )
        Text("Tipe Jawaban", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(QuestionType.LIKERT_5, QuestionType.NPS_0_10, QuestionType.OPEN_TEXT, QuestionType.YES_NO).forEach { t ->
            FilterChip(
              selected = qType == t,
              onClick = { qType = t },
              label = { Text(t.label.take(10)) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        if (qType == QuestionType.SINGLE_CHOICE || qType == QuestionType.MULTI_CHOICE) {
          OutlinedTextField(
            value = optionsText,
            onValueChange = { optionsText = it },
            label = { Text("Opsi (pisahkan koma)") },
            modifier = Modifier.fillMaxWidth(),
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
          Checkbox(checked = isRequired, onCheckedChange = { isRequired = it })
          Text("Wajib diisi")
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
          Checkbox(checked = isTemplate, onCheckedChange = { isTemplate = it })
          Text("Jadikan pertanyaan inti Pulse")
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val opts = optionsText.split(",").map(String::trim).filter(String::isNotBlank)
          onAdd(text, qType, selectedDimId, isRequired, isTemplate, null, opts)
          onDismiss()
        },
        enabled = text.trim().length >= 5,
        modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_add_question_submit"),
      ) { Text("Tambah") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}
