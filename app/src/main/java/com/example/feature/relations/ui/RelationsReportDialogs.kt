package com.example.feature.relations.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import com.example.feature.relations.ErCaseCategory
import com.example.feature.relations.ErCaseItem
import com.example.feature.relations.ErCaseStatus
import com.example.feature.relations.ErCaseType
import com.example.feature.relations.ErCommunicationItem
import com.example.feature.relations.ErOptionItem
import com.example.feature.relations.ErPolicySourceType
import com.example.feature.relations.ErPriority
import com.example.feature.relations.ErPrivacyMode
import com.example.feature.relations.ErRegulatoryRefItem
import com.example.feature.relations.ErSeverity
import com.example.feature.relations.ErTenantSettings

@Composable
internal fun RelationsSettingsDialog(
  initial: ErTenantSettings,
  onDismiss: () -> Unit,
  onSave: (ErTenantSettings) -> Unit,
) {
  var allowId by remember(initial) { mutableStateOf(initial.allowIdentifiedReporting) }
  var allowConf by remember(initial) { mutableStateOf(initial.allowConfidentialReporting) }
  var allowAnon by remember(initial) { mutableStateOf(initial.allowAnonymousReporting) }
  var kThreshold by remember(initial) { mutableStateOf(initial.minAggregationThreshold.toString()) }
  var ttlSec by remember(initial) { mutableStateOf(initial.signedUrlTtlSeconds.toString()) }
  var slaDays by remember(initial) { mutableStateOf(initial.defaultSlaDays.toString()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kebijakan Relasi Karyawan") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        ToggleRow("Izinkan Laporan Teridentifikasi", allowId) { allowId = it }
        ToggleRow("Izinkan Laporan Rahasia", allowConf) { allowConf = it }
        ToggleRow("Izinkan Laporan Anonim (Opsional)", allowAnon) { allowAnon = it }
        Text(
          "Default tenant: Teridentifikasi & Rahasia aktif, Anonim nonaktif hingga diaktifkan oleh HR/Admin.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = kThreshold,
          onValueChange = { kThreshold = it.filter(Char::isDigit) },
          label = { Text("Ambang k-anonymity (3–50 kasus)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("relations_setting_k_input"),
        )
        OutlinedTextField(
          value = ttlSec,
          onValueChange = { ttlSec = it.filter(Char::isDigit) },
          label = { Text("TTL Signed URL Bukti (30–120 detik)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = slaDays,
          onValueChange = { slaDays = it.filter(Char::isDigit) },
          label = { Text("Target SLA Default (1–180 hari)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            ErTenantSettings(
              allowIdentifiedReporting = allowId,
              allowConfidentialReporting = allowConf,
              allowAnonymousReporting = allowAnon,
              minAggregationThreshold = kThreshold.toIntOrNull() ?: initial.minAggregationThreshold,
              signedUrlTtlSeconds = ttlSec.toIntOrNull() ?: initial.signedUrlTtlSeconds,
              defaultSlaDays = slaDays.toIntOrNull() ?: initial.defaultSlaDays,
              autoDisciplinaryBlocked = true,
            ),
          )
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("relations_settings_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = onChange)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SubmitCaseDialog(
  settings: ErTenantSettings,
  categories: List<ErCaseCategory>,
  employees: List<ErOptionItem>,
  onDismiss: () -> Unit,
  onSubmit: (String, String, String, ErCaseType, ErPrivacyMode, ErSeverity, ErPriority, Boolean, Boolean, String?) -> Unit,
) {
  val allowedModes = remember(settings) {
    buildList {
      if (settings.allowConfidentialReporting) add(ErPrivacyMode.CONFIDENTIAL)
      if (settings.allowIdentifiedReporting) add(ErPrivacyMode.IDENTIFIED)
      if (settings.allowAnonymousReporting) add(ErPrivacyMode.ANONYMOUS)
    }
  }
  var privacyMode by remember(allowedModes) { mutableStateOf(allowedModes.firstOrNull() ?: ErPrivacyMode.CONFIDENTIAL) }
  var categoryCode by remember(categories) { mutableStateOf(categories.firstOrNull()?.code ?: "WORKPLACE_ENVIRONMENT") }
  var caseType by remember { mutableStateOf(ErCaseType.COMPLAINT) }
  var severity by remember { mutableStateOf(ErSeverity.MEDIUM) }
  var priority by remember { mutableStateOf(ErPriority.NORMAL) }
  var title by remember { mutableStateOf("") }
  var summary by remember { mutableStateOf("") }
  var isWhistleblower by remember { mutableStateOf(false) }
  var retaliationConcern by remember { mutableStateOf(false) }
  var subjectEmployeeId by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kirim Laporan / Pengaduan") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text("Mode Privasi", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          allowedModes.forEach { m ->
            FilterChip(
              selected = privacyMode == m,
              onClick = { privacyMode = m },
              label = { Text(m.label) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        Text(privacyMode.notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Jenis & Urgensi", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(ErCaseType.COMPLAINT, ErCaseType.GRIEVANCE, ErCaseType.DISPUTE, ErCaseType.HARASSMENT, ErCaseType.MISCONDUCT).forEach { ct ->
            FilterChip(selected = caseType == ct, onClick = { caseType = ct }, label = { Text(ct.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          ErSeverity.entries.forEach { s ->
            FilterChip(selected = severity == s, onClick = { severity = s }, label = { Text(s.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        if (categories.isNotEmpty()) {
          Text("Kategori", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            categories.take(6).forEach { cat ->
              FilterChip(
                selected = categoryCode == cat.code,
                onClick = { categoryCode = cat.code },
                label = { Text(cat.name) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Judul Laporan") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("relations_case_title_input"),
        )
        OutlinedTextField(
          value = summary,
          onValueChange = { summary = it },
          label = { Text("Kronologi / Ringkasan Kejadian") },
          minLines = 3,
          modifier = Modifier.fillMaxWidth().testTag("relations_case_summary_input"),
        )
        if (employees.isNotEmpty()) {
          Text("Pihak Terkait (Opsional)", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            employees.take(4).forEach { e ->
              FilterChip(
                selected = subjectEmployeeId == e.id,
                onClick = { subjectEmployeeId = if (subjectEmployeeId == e.id) null else e.id },
                label = { Text(e.name) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
          Checkbox(checked = isWhistleblower, onCheckedChange = { isWhistleblower = it })
          Text("Perlindungan whistleblower", style = MaterialTheme.typography.bodySmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
          Checkbox(checked = retaliationConcern, onCheckedChange = { retaliationConcern = it })
          Text("Ada kekhawatiran retaliasi", style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSubmit(title, summary, categoryCode, caseType, privacyMode, severity, priority, isWhistleblower, retaliationConcern, subjectEmployeeId)
          onDismiss()
        },
        enabled = title.trim().length >= 5 && summary.trim().length >= 15 && allowedModes.isNotEmpty(),
        modifier = Modifier.heightIn(min = 48.dp).testTag("relations_case_submit_btn"),
      ) { Text("Kirim") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CaseTransitionDialog(
  item: ErCaseItem,
  onDismiss: () -> Unit,
  onConfirm: (ErCaseStatus, String) -> Unit,
) {
  var target by remember(item) { mutableStateOf(ErCaseStatus.UNDER_REVIEW) }
  var summary by remember { mutableStateOf("") }
  val candidates = remember(item) {
    listOf(
      ErCaseStatus.RECEIVED, ErCaseStatus.UNDER_REVIEW, ErCaseStatus.INVESTIGATION,
      ErCaseStatus.MEDIATION, ErCaseStatus.AWAITING_DECISION, ErCaseStatus.RESOLVED,
      ErCaseStatus.CLOSED, ErCaseStatus.REJECTED,
    ).filter { it != item.status }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Perbarui Status Kasus") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Status saat ini: ${item.status.label}", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          candidates.forEach { st ->
            FilterChip(selected = target == st, onClick = { target = st }, label = { Text(st.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        OutlinedTextField(
          value = summary,
          onValueChange = { summary = it },
          label = { Text("Ringkasan Keputusan / Alasan") },
          minLines = 2,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onConfirm(target, summary)
          onDismiss()
        },
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Simpan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun CaseMessagesDialog(
  item: ErCaseItem,
  messages: List<ErCommunicationItem>,
  canSendInternal: Boolean,
  onDismiss: () -> Unit,
  onSend: (String, Boolean) -> Unit,
) {
  var body by remember { mutableStateOf("") }
  var isInternal by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Komunikasi Kasus") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Pratinjau notifikasi selalu disamarkan demi kerahasiaan.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (messages.isEmpty()) {
          Text("Belum ada pesan.", style = MaterialTheme.typography.bodySmall)
        } else {
          messages.forEach { m ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                "${m.senderRoleLabel}${if (m.isConfidentialInternal) " [Internal]" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(m.messageBody, style = MaterialTheme.typography.bodySmall)
            }
          }
        }
        OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Tulis pesan") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        if (canSendInternal) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
            Checkbox(checked = isInternal, onCheckedChange = { isInternal = it })
            Text("Catatan internal rahasia (HR/Investigator)", style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSend(body, isInternal)
          onDismiss()
        },
        enabled = body.trim().length >= 3,
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Kirim") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LinkPolicyDialog(
  refs: List<ErRegulatoryRefItem>,
  onDismiss: () -> Unit,
  onLink: (String?, ErPolicySourceType, String, String, String) -> Unit,
) {
  var selectedRefId by remember { mutableStateOf<String?>(null) }
  var sourceType by remember { mutableStateOf(ErPolicySourceType.COMPANY_REGULATION) }
  var title by remember { mutableStateOf("") }
  var clauseNote by remember { mutableStateOf("") }
  var sourceUrl by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Tautkan Kebijakan (Bukan Nasihat Hukum)") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          ErPolicySourceType.entries.forEach { st ->
            FilterChip(selected = sourceType == st, onClick = { sourceType = st }, label = { Text(st.label) }, modifier = Modifier.heightIn(min = 48.dp))
          }
        }
        if (refs.isNotEmpty()) {
          Text("Pilih dari Katalog Regulasi (Opsional)", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            refs.take(4).forEach { r ->
              FilterChip(
                selected = selectedRefId == r.id,
                onClick = {
                  selectedRefId = r.id
                  title = "${r.code} — ${r.title}"
                  sourceType = ErPolicySourceType.STATUTORY_REF
                },
                label = { Text(r.code) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
        }
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Referensi") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = clauseNote, onValueChange = { clauseNote = it }, label = { Text("Catatan Pasal / Klausul") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = sourceUrl, onValueChange = { sourceUrl = it }, label = { Text("URL Sumber (Opsional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onLink(selectedRefId, sourceType, title, clauseNote, sourceUrl)
          onDismiss()
        },
        enabled = title.trim().length >= 3,
        modifier = Modifier.heightIn(min = 48.dp),
      ) { Text("Tautkan") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}

@Composable
internal fun FeedbackDialog(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
  var text by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Umpan Balik Penyelesaian") },
    text = {
      OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("Bagaimana proses penyelesaian kasus Anda?") },
        minLines = 3,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Button(onClick = { onSubmit(text); onDismiss() }, enabled = text.trim().length >= 5, modifier = Modifier.heightIn(min = 48.dp)) { Text("Kirim") }
    },
    dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") } },
  )
}
