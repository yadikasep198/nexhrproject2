package com.example.feature.payroll.explainability.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.payroll.core.domain.ComponentCategory
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.explainability.core.domain.ExplainabilityContext

/**
 * Contextual "Mengapa nominal ini?" section embedded inside UI-01 Employee Payslip dialog.
 * Strictly isolated to the signed-in employee's own payslip records.
 */
@Composable
fun EmployeePayslipIntelligenceSection(
  employeeId: String = "emp-preview-0142",
  employeeName: String = "Budi Santoso",
  tenantId: String = AttendancePreviewSeed.TENANT_ID,
  companyName: String = "PT Nusantara Teknologi",
  viewModel: PayrollExplainabilityViewModel = remember { PayrollExplainabilityViewModel() },
) {
  val context =
    remember(tenantId, employeeId, employeeName) {
      ExplainabilityContext(
        tenantId = tenantId,
        companyName = companyName,
        actorEmployeeId = employeeId,
        actorName = employeeName,
        role = NexRole.EMPLOYEE,
      )
    }

  LaunchedEffect(context) {
    viewModel.loadForContext(context, initialEmployeeId = employeeId)
  }

  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val bundle = state.currentBundle
  var expandedFaqId by remember { mutableStateOf<String?>(null) }

  if (bundle != null) {
    Column(modifier = Modifier.fillMaxWidth().testTag("employee_payslip_intelligence"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("Rincian Komponen (Jejak Deterministik)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
      NexCard(contentPadding = PaddingValues(12.dp)) {
        bundle.componentTraces.filter { !it.isEmployerContributionOnly }.forEach { tr ->
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(tr.componentLabel, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary, modifier = Modifier.weight(1f))
            Text(
              text = "${if (tr.componentCategory == ComponentCategory.DEDUCTION) "-" else ""}${PayrollCalculationEngine.formatRupiah(tr.finalAmount)}",
              style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
              color = if (tr.componentCategory == ComponentCategory.DEDUCTION) NexColors.Error else NexColors.PrimaryDark,
            )
          }
          Spacer(modifier = Modifier.height(2.dp))
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text("Metode PPh 21: ${bundle.taxBreakdown.methodLabel} • ${bundle.taxBreakdown.ruleVersion}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        Text("Engine ${bundle.engineVersion} • Snapshot ${bundle.inputSnapshotHash.take(12)}...", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }

      if (state.varianceReport != null) {
        val netVar = state.varianceReport?.items?.firstOrNull { it.metricCode == "NET" }
        if (netVar != null) {
          NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("Banding ${state.varianceReport!!.previousPeriodName}", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
              NexStatusBadge(PayrollCalculationEngine.formatRupiah(netVar.difference), NexBadgeStyle.Info)
            }
            Text("Penyebab: ${netVar.supportedReasons.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          }
        }
      }

      Text("Mengapa nominal ini?", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
      state.faqs.forEach { faq ->
        NexCard(
          onClick = { expandedFaqId = if (expandedFaqId == faq.id) null else faq.id },
          modifier = Modifier.fillMaxWidth().testTag("payslip_faq_${faq.id}"),
          contentPadding = PaddingValues(12.dp),
        ) {
          Text(faq.question, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
          if (expandedFaqId == faq.id) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(faq.answer, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
      }

      var showDownloadStatus by remember { mutableStateOf(false) }
      NexOutlinedButton(
        text = "Unduh PDF Slip Gaji (Private Bucket)",
        onClick = { showDownloadStatus = true },
        modifier = Modifier.fillMaxWidth().testTag("employee_download_payslip_btn"),
      )
      if (showDownloadStatus) {
        Text(
          text = "Status: Memerlukan signed URL dari private bucket Supabase (payslips-private) — belum terhubung ke server live.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }
    }
  }
}
