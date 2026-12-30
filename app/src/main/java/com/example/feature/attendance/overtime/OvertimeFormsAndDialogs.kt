package com.example.feature.attendance.overtime

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.PayrollCalculationEngine

data class OvertimeRequestDraft(
  val workDateIso: String,
  val startHour: Int,
  val startMinute: Int,
  val endHour: Int,
  val endMinute: Int,
  val overtimeType: OvertimeType,
  val workdayType: OvertimeDayCategory,
  val workSystem: WorkSystemType,
  val reason: String,
  val projectCode: String?,
  val requiresGeofence: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OvertimeRequestSheet(
  errorMessage: String?,
  onDismiss: () -> Unit,
  onSubmit: (OvertimeRequestDraft) -> Unit,
) {
  var workDateIso by remember { mutableStateOf("2026-12-30") }
  var startText by remember { mutableStateOf("17:30") }
  var endText by remember { mutableStateOf("20:30") }
  var selectedType by remember { mutableStateOf(OvertimeType.PLANNED) }
  var selectedDay by remember { mutableStateOf(OvertimeDayCategory.WORKDAY) }
  var selectedSystem by remember { mutableStateOf(WorkSystemType.FIVE_DAY) }
  var reason by remember { mutableStateOf("") }
  var projectCode by remember { mutableStateOf("") }
  var requiresGeofence by remember { mutableStateOf(true) }
  var localError by remember(errorMessage) { mutableStateOf(errorMessage) }

  fun parseTime(input: String): Pair<Int, Int>? {
    val parts = input.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return h to m
  }

  val estMinutes =
    remember(startText, endText) {
      val s = parseTime(startText)
      val e = parseTime(endText)
      if (s == null || e == null) null
      else {
        val sm = s.first * 60 + s.second
        var em = e.first * 60 + e.second
        if (em <= sm) em += 24 * 60 // overnight support preview
        em - sm
      }
    }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = "Ajukan Lembur Baru",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      localError?.takeIf { it.isNotBlank() }?.let { err ->
        Text(
          text = err,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.Error,
          modifier = Modifier.testTag("overtime_form_error"),
        )
      }
      OutlinedTextField(
        value = workDateIso,
        onValueChange = { workDateIso = it },
        label = { Text("Tanggal Kerja (YYYY-MM-DD)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("overtime_date_input"),
      )
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = startText,
          onValueChange = { startText = it },
          label = { Text("Mulai (HH:mm)") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("overtime_start_input"),
        )
        OutlinedTextField(
          value = endText,
          onValueChange = { endText = it },
          label = { Text("Estimasi Selesai") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("overtime_end_input"),
        )
      }
      estMinutes?.let { mins ->
        Text(
          text = "Estimasi durasi: ${mins / 60} jam ${mins % 60} menit" + if ((parseTime(endText)?.let { it.first * 60 + it.second } ?: 0) <= (parseTime(startText)?.let { it.first * 60 + it.second } ?: 0)) " (lintas tengah malam)" else "",
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
          color = NexColors.PrimaryDark,
          modifier = Modifier.testTag("overtime_est_duration_label"),
        )
      }
      Text("Jenis Lembur", style = MaterialTheme.typography.labelMedium, color = NexColors.TextSecondary)
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        OvertimeType.entries.forEach { t ->
          FilterChip(
            selected = selectedType == t,
            onClick = {
              selectedType = t
              selectedDay =
                when (t) {
                  OvertimeType.WEEKEND ->
                    if (selectedSystem == WorkSystemType.SIX_DAY) OvertimeDayCategory.REST_DAY_6_DAYS else OvertimeDayCategory.REST_DAY_5_DAYS
                  OvertimeType.PUBLIC_HOLIDAY -> OvertimeDayCategory.PUBLIC_HOLIDAY
                  else -> OvertimeDayCategory.WORKDAY
                }
            },
            label = { Text(t.label, style = MaterialTheme.typography.labelSmall) },
            modifier = Modifier.heightIn(min = 48.dp),
          )
        }
      }
      Text("Sistem Kerja", style = MaterialTheme.typography.labelMedium, color = NexColors.TextSecondary)
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        WorkSystemType.entries.forEach { ws ->
          FilterChip(
            selected = selectedSystem == ws,
            onClick = { selectedSystem = ws },
            label = { Text(ws.label, style = MaterialTheme.typography.labelSmall) },
            modifier = Modifier.heightIn(min = 48.dp),
          )
        }
      }
      OutlinedTextField(
        value = reason,
        onValueChange = { reason = it },
        label = { Text("Alasan & Rincian Pekerjaan Lembur *") },
        minLines = 2,
        maxLines = 4,
        modifier = Modifier.fillMaxWidth().testTag("overtime_reason_input"),
      )
      OutlinedTextField(
        value = projectCode,
        onValueChange = { projectCode = it },
        label = { Text("Kode Proyek / Pekerjaan (opsional)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("overtime_project_input"),
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Wajibkan Verifikasi Geofence", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Switch(checked = requiresGeofence, onCheckedChange = { requiresGeofence = it })
      }
      Button(
        onClick = {
          val s = parseTime(startText)
          val e = parseTime(endText)
          if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(workDateIso.trim())) {
            localError = "Format tanggal wajib YYYY-MM-DD."
            return@Button
          }
          if (s == null || e == null) {
            localError = "Format jam wajib HH:mm (00:00–23:59)."
            return@Button
          }
          if (reason.trim().isEmpty()) {
            localError = "Alasan lembur wajib diisi."
            return@Button
          }
          onSubmit(
            OvertimeRequestDraft(
              workDateIso = workDateIso.trim(),
              startHour = s.first,
              startMinute = s.second,
              endHour = e.first,
              endMinute = e.second,
              overtimeType = selectedType,
              workdayType = selectedDay,
              workSystem = selectedSystem,
              reason = reason.trim(),
              projectCode = projectCode.trim().takeIf { it.isNotEmpty() },
              requiresGeofence = requiresGeofence,
            ),
          )
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("overtime_submit_button"),
        colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
      ) {
        Text("Kirim Pengajuan Lembur", fontWeight = FontWeight.Bold)
      }
      Spacer(modifier = Modifier.height(14.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OvertimeDecisionDialog(
  request: OvertimeRequest,
  isApprove: Boolean,
  onDismiss: () -> Unit,
  onConfirm: (comment: String) -> Unit,
) {
  var comment by remember { mutableStateOf("") }
  var error by remember { mutableStateOf<String?>(null) }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = if (isApprove) "Setujui Lembur?" else "Tolak Pengajuan Lembur",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      Text(
        text = "${request.employeeName} • ${request.workDateIso} • ${request.estimatedMinutes} menit (Tahap ${request.currentApprovalLevel}/${request.requiredApprovalLevels.size})",
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextSecondary,
      )
      error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = NexColors.Error) }
      OutlinedTextField(
        value = comment,
        onValueChange = { comment = it },
        label = { Text(if (isApprove) "Catatan (opsional)" else "Alasan Penolakan *") },
        minLines = 2,
        modifier = Modifier.fillMaxWidth().testTag("overtime_decision_comment_input"),
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        TextButton(
          onClick = onDismiss,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) {
          Text("Batal")
        }
        Button(
          onClick = {
            if (!isApprove && comment.trim().isEmpty()) {
              error = "Alasan penolakan wajib diisi."
              return@Button
            }
            onConfirm(comment.trim())
          },
          modifier = Modifier.weight(1.4f).heightIn(min = 48.dp).testTag("overtime_decision_confirm_button"),
          colors = ButtonDefaults.buttonColors(containerColor = if (isApprove) NexColors.Primary else NexColors.Error),
        ) {
          Text(if (isApprove) "Konfirmasi Setuju" else "Konfirmasi Tolak")
        }
      }
      Spacer(modifier = Modifier.height(14.dp))
    }
  }
}

@Composable
fun CalculationBreakdownCard(calc: OvertimeCalculationResult, modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier.fillMaxWidth().testTag("overtime_calc_breakdown_${calc.overtimeRequestId}"),
    shape = RoundedCornerShape(12.dp),
    color = NexColors.SurfaceVariant,
    border = BorderStroke(1.dp, if (calc.calculationStatus == OvertimeCalculationStatus.VERIFIED) NexColors.Border else NexColors.WarningBorder),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Rincian Kalkulasi (${calc.ruleVersion})", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        NexStatusBadge(
          text = calc.calculationStatus.label,
          style = if (calc.calculationStatus == OvertimeCalculationStatus.VERIFIED) NexBadgeStyle.Success else NexBadgeStyle.Warning,
        )
      }
      Text(calc.legalBasisNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
      if (calc.calculationStatus == OvertimeCalculationStatus.VERIFIED && calc.finalCompensationIdr != null) {
        calc.stages.forEach { st ->
          Text(
            text = "• ${st.stageLabel}: ${st.hours.stripTrailingZeros().toPlainString()}j × ${st.multiplier.stripTrailingZeros().toPlainString()} = ${PayrollCalculationEngine.formatRupiah(st.amountIdr)}",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextPrimary,
          )
        }
        Text(
          text = "Total Kompensasi: ${PayrollCalculationEngine.formatRupiah(calc.finalCompensationIdr)}",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
          color = NexColors.PrimaryDark,
        )
      } else {
        Text(
          text = "Kompensasi belum dihitung (NEEDS CONFIGURATION). Tidak ada nominal perkiraan palsu yang ditampilkan.",
          style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
          color = NexColors.Warning,
        )
      }
    }
  }
}
