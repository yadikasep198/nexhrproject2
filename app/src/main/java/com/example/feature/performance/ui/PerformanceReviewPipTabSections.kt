package com.example.feature.performance.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.performance.FeedbackCategory
import com.example.feature.performance.FeedbackType
import com.example.feature.performance.PerformanceHubSnapshot
import com.example.feature.performance.PipOperation

@Composable
internal fun AssessmentsAndCalibrationTab(
  snapshot: PerformanceHubSnapshot,
  canAssessTeam: Boolean,
  canCalibrateOrApprove: Boolean,
  onSubmitSelfAssessment: (cycleId: String, comments: String, submit: Boolean) -> Unit,
  onSubmitManagerAssessment: (cycleId: String, employeeId: String, comments: String) -> Unit,
  onCalibrate: (cycleId: String, employeeId: String, score: Double, reason: String, approveFinal: Boolean) -> Unit,
) {
  val cycleId = snapshot.activeCycleId ?: snapshot.cycles.firstOrNull()?.id
  var selfComments by remember { mutableStateOf("") }
  var selectedEmpId by remember(snapshot.teamEmployees) { mutableStateOf(snapshot.teamEmployees.firstOrNull()?.id ?: "") }
  var mgrComments by remember { mutableStateOf("") }
  var calScoreStr by remember { mutableStateOf("4.0") }
  var calReason by remember { mutableStateOf("") }
  var approveFinal by remember { mutableStateOf(false) }

  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
    modifier = Modifier.fillMaxSize().testTag("perf_tab_assessments"),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Self-Assessment Karyawan", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
          if (cycleId == null) {
            Text("Belum ada siklus aktif untuk mengirim self-assessment.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          } else {
            OutlinedTextField(
              value = selfComments,
              onValueChange = { selfComments = it },
              label = { Text("Refleksi Capaian & Bukti Kerja") },
              modifier = Modifier.fillMaxWidth().testTag("perf_self_comments_input"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = { onSubmitSelfAssessment(cycleId, selfComments.trim(), false) },
                enabled = selfComments.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp).testTag("perf_self_draft_btn"),
              ) { Text("Simpan Draft") }
              Button(
                onClick = { onSubmitSelfAssessment(cycleId, selfComments.trim(), true) },
                enabled = selfComments.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp).testTag("perf_self_submit_btn"),
              ) { Text("Submit Penilaian") }
            }
          }
        }
      }
    }

    if (canAssessTeam) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Penilaian Atasan Langsung (Verified Server)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (cycleId == null || snapshot.teamEmployees.isEmpty()) {
              Text("Tidak ada anggota tim atau siklus aktif yang terverifikasi.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            } else {
              Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                snapshot.teamEmployees.forEach { emp ->
                  FilterChip(
                    selected = selectedEmpId == emp.id,
                    onClick = { selectedEmpId = emp.id },
                    label = { Text(emp.fullName) },
                    modifier = Modifier.heightIn(min = 48.dp),
                  )
                }
              }
              OutlinedTextField(
                value = mgrComments,
                onValueChange = { mgrComments = it },
                label = { Text("Evaluasi & Umpan Balik Manajer") },
                modifier = Modifier.fillMaxWidth().testTag("perf_mgr_comments_input"),
              )
              Button(
                onClick = { onSubmitManagerAssessment(cycleId, selectedEmpId, mgrComments.trim()) },
                enabled = selectedEmpId.isNotBlank() && mgrComments.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp).testTag("perf_mgr_submit_btn"),
              ) { Text("Submit Evaluasi Manajer") }
            }
          }
        }
      }
    }

    if (canCalibrateOrApprove && cycleId != null && snapshot.teamEmployees.isNotEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Kalibrasi & Nilai Akhir (Skor Asli Terjaga)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            OutlinedTextField(value = calScoreStr, onValueChange = { calScoreStr = it }, label = { Text("Skor Hasil Kalibrasi") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = calReason, onValueChange = { calReason = it }, label = { Text("Alasan Kalibrasi (Wajib min 5 huruf)") }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
              Checkbox(checked = approveFinal, onCheckedChange = { approveFinal = it })
              Text("Sekaligus Setujui Nilai Akhir", style = MaterialTheme.typography.bodySmall)
            }
            Button(
              onClick = {
                val score = calScoreStr.toDoubleOrNull()
                if (score != null && selectedEmpId.isNotBlank()) {
                  onCalibrate(cycleId, selectedEmpId, score, calReason.trim(), approveFinal)
                }
              },
              enabled = selectedEmpId.isNotBlank() && calReason.trim().length >= 5 && calScoreStr.toDoubleOrNull() != null,
              modifier = Modifier.heightIn(min = 48.dp).testTag("perf_calibrate_btn"),
            ) { Text("Simpan Kalibrasi") }
          }
        }
      }
    }

    if (snapshot.finalRatings.isNotEmpty()) {
      item { Text("Rekap Nilai Akhir & Kalibrasi", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
      items(snapshot.finalRatings, key = { it.id }) { fr ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("${fr.employeeName} • ${fr.finalRatingBand}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              Text("Skor Manajer Asli: ${fr.originalManagerScore} | Skor Akhir: ${fr.finalScore}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            }
            NexStatusBadge(
              text = fr.approvalStatus,
              style = if (fr.approvalStatus == "APPROVED") NexBadgeStyle.Success else NexBadgeStyle.Warning,
            )
          }
        }
      }
    }
  }
}

@Composable
internal fun PipAndFeedbackTab(
  snapshot: PerformanceHubSnapshot,
  showPipSection: Boolean,
  canManagePip: Boolean,
  onManagePip: (PipOperation, empId: String?, pipId: String?, reason: String, obj: String, action: String) -> Unit,
  onSendFeedback: (recipientId: String, type: FeedbackType, cat: FeedbackCategory, msg: String) -> Unit,
  onAcknowledgeFeedback: (feedbackId: String) -> Unit,
) {
  var pipEmpId by remember(snapshot.teamEmployees) { mutableStateOf(snapshot.teamEmployees.firstOrNull()?.id ?: "") }
  var pipReason by remember { mutableStateOf("") }
  var pipObj by remember { mutableStateOf("") }
  var pipAct by remember { mutableStateOf("") }
  var fbRecipientId by remember(snapshot.teamEmployees) { mutableStateOf(snapshot.teamEmployees.firstOrNull()?.id ?: "") }
  var fbType by remember { mutableStateOf(FeedbackType.MANAGER) }
  var fbCategory by remember { mutableStateOf(FeedbackCategory.COACHING) }
  var fbMsg by remember { mutableStateOf("") }

  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
    modifier = Modifier.fillMaxSize().testTag("perf_tab_pip_feedback"),
  ) {
    if (showPipSection) {
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("Performance Improvement Plan (PIP)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
          NexStatusBadge(text = "Auto-PHK Diblokir", style = NexBadgeStyle.Info)
        }
      }
      if (canManagePip && snapshot.teamEmployees.isNotEmpty()) {
        item {
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                snapshot.teamEmployees.forEach { emp ->
                  FilterChip(selected = pipEmpId == emp.id, onClick = { pipEmpId = emp.id }, label = { Text(emp.fullName) }, modifier = Modifier.heightIn(min = 48.dp))
                }
              }
              OutlinedTextField(value = pipReason, onValueChange = { pipReason = it }, label = { Text("Alasan Terukur PIP (min 10 karakter)") }, modifier = Modifier.fillMaxWidth())
              OutlinedTextField(value = pipObj, onValueChange = { pipObj = it }, label = { Text("Target Perbaikan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
              OutlinedTextField(value = pipAct, onValueChange = { pipAct = it }, label = { Text("Rencana Aksi Coaching") }, singleLine = true, modifier = Modifier.fillMaxWidth())
              Button(
                onClick = { onManagePip(PipOperation.CREATE, pipEmpId, null, pipReason.trim(), pipObj.trim(), pipAct.trim()) },
                enabled = pipEmpId.isNotBlank() && pipReason.trim().length >= 10,
                modifier = Modifier.heightIn(min = 48.dp).testTag("perf_create_pip_btn"),
              ) { Text("Buat PIP Terdokumentasi") }
            }
          }
        }
      }
      if (snapshot.pips.isEmpty()) {
        item { NexEmptyState(title = "Tidak Ada PIP Aktif", message = "Semua rencana peningkatan kinerja dikelola dengan akses ketat & tidak pernah memicu PHK otomatis.") }
      } else {
        items(snapshot.pips, key = { it.id }) { p ->
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(p.employeeName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                NexStatusBadge(text = p.status, style = if (p.status == "COMPLETED_SUCCESS") NexBadgeStyle.Success else NexBadgeStyle.Warning)
              }
              Text("${p.startDate} s/d ${p.endDate} • ${p.reason}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              if (canManagePip && p.status in setOf("ACTIVE", "EXTENDED")) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  OutlinedButton(onClick = { onManagePip(PipOperation.REVIEW, null, p.id, "Tinjauan kemajuan berkala", "", "") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tinjau") }
                  Button(onClick = { onManagePip(PipOperation.COMPLETE, null, p.id, "Target PIP tercapai", "", "") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Selesaikan") }
                }
              }
            }
          }
        }
      }
    }

    item { Text("Umpan Balik Karyawan", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
    if (snapshot.teamEmployees.isNotEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              snapshot.teamEmployees.forEach { e ->
                FilterChip(selected = fbRecipientId == e.id, onClick = { fbRecipientId = e.id }, label = { Text(e.fullName) }, modifier = Modifier.heightIn(min = 48.dp))
              }
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FeedbackType.entries.filter { it != FeedbackType.PEER || snapshot.settings.peerFeedbackEnabled }.forEach { t ->
                FilterChip(selected = fbType == t, onClick = { fbType = t }, label = { Text(t.label) }, modifier = Modifier.heightIn(min = 48.dp))
              }
              FeedbackCategory.entries.forEach { c ->
                FilterChip(selected = fbCategory == c, onClick = { fbCategory = c }, label = { Text(c.label) }, modifier = Modifier.heightIn(min = 48.dp))
              }
            }
            OutlinedTextField(value = fbMsg, onValueChange = { fbMsg = it }, label = { Text("Isi Feedback Konstruktif") }, modifier = Modifier.fillMaxWidth())
            Button(
              onClick = {
                onSendFeedback(fbRecipientId, fbType, fbCategory, fbMsg.trim())
                fbMsg = ""
              },
              enabled = fbRecipientId.isNotBlank() && fbMsg.isNotBlank(),
              modifier = Modifier.heightIn(min = 48.dp).testTag("perf_send_feedback_btn"),
            ) { Text("Kirim Feedback") }
          }
        }
      }
    }
    if (snapshot.feedbacks.isEmpty()) {
      item { NexEmptyState(title = "Belum Ada Feedback", message = "Umpan balik atasan, karyawan, dan rekan kerja akan muncul di sini.") }
    } else {
      items(snapshot.feedbacks, key = { it.id }) { fb ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("[${fb.feedbackType} • ${fb.category}] Untuk ${fb.recipientName}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
              Text(fb.message, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            }
            if (!fb.acknowledged) {
              OutlinedButton(onClick = { onAcknowledgeFeedback(fb.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Konfirmasi") }
            } else {
              NexStatusBadge(text = "Diterima", style = NexBadgeStyle.Success)
            }
          }
        }
      }
    }
  }
}
