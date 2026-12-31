package com.example.feature.lnd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.lnd.LndAssessmentType
import com.example.feature.lnd.LndAttendanceStatus
import com.example.feature.lnd.LndHubSnapshot
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun LndAttendanceAndAssessmentsTab(
  snapshot: LndHubSnapshot,
  actorEmployeeId: String,
  canOperateTraining: Boolean,
  canVerifyAttendance: Boolean,
  canManageAssessments: Boolean,
  onRecordAttendance: (sessionId: String, employeeId: String, status: LndAttendanceStatus, trainerConfirm: Boolean, hrVerify: Boolean) -> Unit,
  onCreateAssessment: (programId: String, title: String, type: LndAssessmentType) -> Unit,
  onGradeAssessment: (assessmentId: String, employeeId: String, score: Double) -> Unit,
  onApproveAssessmentResult: (assessmentId: String, employeeId: String) -> Unit,
  onSubmitFeedback: (programId: String, overall: Int, trainer: Int, relevance: Int, comments: String) -> Unit,
) {
  var assessmentTitle by remember { mutableStateOf("") }
  var gradeScoreInput by remember { mutableStateOf("85") }
  var feedbackComment by remember { mutableStateOf("") }
  var feedbackRating by remember { mutableStateOf("5") }
  val firstProgramId = snapshot.programs.firstOrNull()?.id
  val firstSessionId = snapshot.schedules.firstOrNull()?.sessionId
  val targetEmpId = snapshot.teamEmployees.firstOrNull()?.id ?: actorEmployeeId

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Surface(color = NexColors.PrimaryContainer, modifier = Modifier.fillMaxWidth()) {
        Text(
          "Isolasi Absensi Pelatihan: Kehadiran sesi pelatihan tercatat pada modul L&D terpisah dan TIDAK mengubah data absensi kerja / payroll harian.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.PrimaryDark,
          modifier = Modifier.padding(10.dp).testTag("lnd_attendance_isolation_banner"),
        )
      }
    }

    if (firstSessionId != null && targetEmpId.isNotBlank()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Check-in / Verifikasi Kehadiran Sesi", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(
                onClick = { onRecordAttendance(firstSessionId, actorEmployeeId.ifBlank { targetEmpId }, LndAttendanceStatus.PRESENT, false, false) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_att_checkin_btn"),
              ) { Text("Catat Hadir Sesi") }
              if (canOperateTraining) {
                OutlinedButton(
                  onClick = { onRecordAttendance(firstSessionId, targetEmpId, LndAttendanceStatus.PRESENT, true, canVerifyAttendance) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_att_verify_btn"),
                ) { Text(if (canVerifyAttendance) "Konfirmasi & Verifikasi HR" else "Konfirmasi Instruktur") }
              }
            }
          }
        }
      }
    }

    item { Text("Rekam Kehadiran Pelatihan (${snapshot.attendance.size})", style = MaterialTheme.typography.titleSmall) }
    items(snapshot.attendance, key = { it.id }) { att ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(att.employeeName, style = MaterialTheme.typography.titleSmall)
            NexStatusBadge(text = att.attendanceStatus, style = if (att.attendanceStatus == "PRESENT") NexBadgeStyle.Success else NexBadgeStyle.Warning)
          }
          Text(
            "Konfirmasi Instruktur: ${if (att.trainerConfirmed) "Ya" else "Belum"} | Verifikasi HR: ${if (att.hrVerified) "Terverifikasi" else "Menunggu"}",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }

    if (canManageAssessments && firstProgramId != null) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Buat Asesmen / Evaluasi Program", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(value = assessmentTitle, onValueChange = { assessmentTitle = it }, label = { Text("Judul Asesmen Post-Training") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(
              onClick = {
                if (assessmentTitle.isNotBlank()) {
                  onCreateAssessment(firstProgramId, assessmentTitle.trim(), LndAssessmentType.POST_TRAINING)
                  assessmentTitle = ""
                }
              },
              modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_create_assessment_btn"),
            ) { Text("Tambah Asesmen") }
          }
        }
      }
    }

    item { Text("Asesmen & Nilai (${snapshot.assessments.size})", style = MaterialTheme.typography.titleSmall) }
    items(snapshot.assessments, key = { it.id }) { ass ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("${ass.programTitle} • ${ass.title} (${ass.assessmentType})", style = MaterialTheme.typography.titleSmall)
          Text(
            "Ambang Lulus: ${ass.passingScore} | Maks Retake: ${ass.maxRetakes} | Skor Anda: ${ass.latestScore?.toString() ?: "-"} (${ass.approvalStatus ?: "Belum dinilai"})",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
          if (canOperateTraining && targetEmpId.isNotBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedTextField(value = gradeScoreInput, onValueChange = { gradeScoreInput = it }, label = { Text("Nilai (0-100)") }, singleLine = true, modifier = Modifier.weight(1f))
              Button(
                onClick = { onGradeAssessment(ass.id, targetEmpId, gradeScoreInput.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 85.0) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_grade_ass_${ass.id}"),
              ) { Text("Nilai") }
            }
          }
        }
      }
    }

    if (snapshot.assessmentResults.isNotEmpty()) {
      item { Text("Persetujuan Hasil Asesmen (${snapshot.assessmentResults.size})", style = MaterialTheme.typography.titleSmall) }
      items(snapshot.assessmentResults, key = { it.id }) { res ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(modifier = Modifier.weight(1f)) {
              Text("${res.employeeName} — ${res.assessmentTitle}", style = MaterialTheme.typography.labelLarge)
              Text("Skor: ${res.finalScore} | Status: ${res.approvalStatus}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            }
            if (canManageAssessments && res.approvalStatus == "PENDING_APPROVAL") {
              Button(
                onClick = { onApproveAssessmentResult(res.assessmentId, res.employeeId) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_approve_res_${res.id}"),
              ) { Text("Setujui") }
            }
          }
        }
      }
    }

    if (firstProgramId != null) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Evaluasi & Umpan Balik Pelatihan", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(value = feedbackRating, onValueChange = { feedbackRating = it }, label = { Text("Rating (1-5)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = feedbackComment, onValueChange = { feedbackComment = it }, label = { Text("Komentar Peserta") }, modifier = Modifier.fillMaxWidth())
            Button(
              onClick = {
                val r = feedbackRating.toIntOrNull()?.coerceIn(1, 5) ?: 5
                onSubmitFeedback(firstProgramId, r, r, r, feedbackComment.trim())
                feedbackComment = ""
              },
              modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_submit_feedback_btn"),
            ) { Text("Kirim Feedback") }
          }
        }
      }
    }
  }
}

@Composable
internal fun LndCertificationsAndIdpTab(
  snapshot: LndHubSnapshot,
  canVerifyCertifications: Boolean,
  canReviewIdp: Boolean,
  onOpenCertDialog: () -> Unit,
  onVerifyOrRevokeCert: (operation: String, empCertId: String, reason: String) -> Unit,
  onOpenIdpDialog: () -> Unit,
  onUpdateIdpProgress: (idpId: String, progressPct: Double) -> Unit,
  onApproveIdp: (idpId: String) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
          onClick = onOpenCertDialog,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("lnd_open_cert_dialog_btn"),
        ) { Text("+ Sertifikasi") }
        OutlinedButton(
          onClick = onOpenIdpDialog,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("lnd_open_idp_dialog_btn"),
        ) { Text("+ Buat IDP") }
      }
    }

    item { Text("Sertifikasi Karyawan (${snapshot.employeeCertifications.size})", style = MaterialTheme.typography.titleSmall) }
    if (snapshot.employeeCertifications.isEmpty()) {
      item { NexEmptyState(title = "Belum Ada Sertifikat", message = "Unggah sertifikat eksternal (menunggu verifikasi HR) atau terbitkan sertifikat internal.") }
    } else {
      items(snapshot.employeeCertifications, key = { it.id }) { ec ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${ec.certTitle} • ${ec.employeeName}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(
                text = ec.verificationStatus,
                style = when (ec.verificationStatus) {
                  "VERIFIED" -> NexBadgeStyle.Success
                  "REVOKED", "REJECTED", "EXPIRED" -> NexBadgeStyle.Error
                  else -> NexBadgeStyle.Warning
                },
              )
            }
            Text(
              "No: ${ec.certificateNumber} | Asal: ${if (ec.origin == "EXTERNAL_INSTITUTION") "Eksternal (${ec.issuerName})" else "Internal"} | Berlaku s/d: ${ec.expirationDate ?: "Seumur Hidup"}",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
            if (canVerifyCertifications) {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ec.verificationStatus == "PENDING_VERIFICATION") {
                  Button(
                    onClick = { onVerifyOrRevokeCert("VERIFY", ec.id, "Dokumen sah terverifikasi HR") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_cert_verify_${ec.id}"),
                  ) { Text("Verifikasi") }
                  OutlinedButton(
                    onClick = { onVerifyOrRevokeCert("REJECT", ec.id, "Dokumen tidak sesuai") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_cert_reject_${ec.id}"),
                  ) { Text("Tolak") }
                } else if (ec.verificationStatus == "VERIFIED") {
                  OutlinedButton(
                    onClick = { onVerifyOrRevokeCert("RENEW", ec.id, "Perpanjangan masa berlaku") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_cert_renew_${ec.id}"),
                  ) { Text("Perpanjang") }
                  OutlinedButton(
                    onClick = { onVerifyOrRevokeCert("REVOKE", ec.id, "Dicabut oleh HR") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_cert_revoke_${ec.id}"),
                  ) { Text("Cabut") }
                }
              }
            }
          }
        }
      }
    }

    item { Text("Individual Development Plan (${snapshot.idps.size})", style = MaterialTheme.typography.titleSmall) }
    items(snapshot.idps, key = { it.id }) { idp ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${idp.planCode} • ${idp.title}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            NexStatusBadge(text = "${idp.progressPct.toInt()}% • ${idp.status}", style = if (idp.status == "COMPLETED" || idp.status == "APPROVED") NexBadgeStyle.Success else NexBadgeStyle.Warning)
          }
          Text("${idp.employeeName} | Periode: ${idp.periodStart} s/d ${idp.periodEnd}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (idp.status != "COMPLETED") {
              OutlinedButton(
                onClick = { onUpdateIdpProgress(idp.id, (idp.progressPct + 25.0).coerceAtMost(100.0)) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_idp_progress_${idp.id}"),
              ) { Text("+25% Progres") }
            }
            if (canReviewIdp && idp.status == "PENDING_REVIEW") {
              Button(
                onClick = { onApproveIdp(idp.id) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_idp_approve_${idp.id}"),
              ) { Text("Setujui IDP") }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun LndBudgetAndAnalyticsTab(
  snapshot: LndHubSnapshot,
  canManageBudget: Boolean,
  onOpenBudgetDialog: () -> Unit,
  onApproveBudget: (budgetId: String) -> Unit,
  onComputeEffectiveness: () -> Unit,
) {
  val fmt = remember { NumberFormat.getNumberInstance(Locale("id", "ID")) }
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canManageBudget) {
          Button(
            onClick = onOpenBudgetDialog,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("lnd_open_budget_btn"),
          ) { Text("+ Anggaran / Biaya") }
        }
        OutlinedButton(
          onClick = onComputeEffectiveness,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("lnd_compute_eff_btn"),
        ) { Text("Hitung Efektivitas") }
      }
    }

    item {
      val a = snapshot.analytics
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("Analitik Efektivitas L&D", style = MaterialTheme.typography.titleSmall)
          Text(
            String.format(
              Locale("id", "ID"),
              "Penyelesaian: %.1f%% | Kehadiran: %.1f%% | Kelulusan: %.1f%%",
              a.completionRatePct,
              a.attendanceRatePct,
              a.passRatePct,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.PrimaryDark,
          )
          if (a.formulaCompletion.isNotBlank()) {
            Text("Formula: ${a.formulaCompletion}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          }
          Text(a.nonCausalNotice, style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
        }
      }
    }

    item { Text("Anggaran Pelatihan (${snapshot.budgets.size})", style = MaterialTheme.typography.titleSmall) }
    if (snapshot.budgets.isEmpty()) {
      item { NexEmptyState(title = "Belum Ada Anggaran L&D", message = "Anggaran & biaya pelatihan dikelola sesuai otorisasi Finance/HR tenant.") }
    } else {
      items(snapshot.budgets, key = { it.id }) { b ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${b.budgetCode} • ${b.title} (${b.fiscalYear})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(text = b.status, style = if (b.status == "APPROVED") NexBadgeStyle.Success else NexBadgeStyle.Warning)
            }
            Text(
              "Alokasi: ${b.currency} ${fmt.format(b.allocatedAmount)} | Terpakai: ${b.currency} ${fmt.format(b.spentAmount)} | Sisa: ${b.currency} ${fmt.format(b.remainingAmount)}",
              style = MaterialTheme.typography.bodySmall,
            )
            if (canManageBudget && b.status == "DRAFT") {
              Button(
                onClick = { onApproveBudget(b.id) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_budget_approve_${b.id}"),
              ) { Text("Setujui Anggaran") }
            }
          }
        }
      }
    }

    if (snapshot.expenses.isNotEmpty()) {
      item { Text("Rincian Biaya Pelatihan (${snapshot.expenses.size})", style = MaterialTheme.typography.titleSmall) }
      items(snapshot.expenses, key = { it.id }) { ex ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${ex.expenseCategory} • ${ex.currency} ${fmt.format(ex.amount)}", style = MaterialTheme.typography.labelLarge)
            Text("Ref: ${ex.sourceReference} | Tanggal: ${ex.expenseDate}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
      }
    }
  }
}
