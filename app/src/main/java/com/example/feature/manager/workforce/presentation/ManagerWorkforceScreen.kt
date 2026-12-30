package com.example.feature.manager.workforce.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.manager.core.domain.DepartmentMetric
import com.example.feature.manager.core.domain.ManagerAnalyticsRules
import com.example.feature.manager.core.domain.ManagerPermissions
import com.example.feature.manager.core.domain.RequisitionPriority
import com.example.feature.manager.presentation.ManagerUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerWorkforceScreen(
  state: ManagerUiState,
  onBack: () -> Unit,
  onCreateRequisition: (String, Int, String, RequisitionPriority, String, () -> Unit) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  var showReqSheet by remember { mutableStateOf(false) }
  val canCreateReq = state.context.hasPermission(ManagerPermissions.RECRUITMENT_REQUISITION_CREATE)
  val showBudget = ManagerAnalyticsRules.canViewDepartmentBudget(state.context)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("workforce_back_button")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column {
        Text("Workforce Intelligence & Planning", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text("Kapasitas, staffing gap, forecast & requisition", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("manager_workforce_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      val plan = state.workforcePlan
      if (plan != null) {
        item {
          NexCard(contentPadding = PaddingValues(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("Workforce Plan (${plan.periodLabel})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              NexStatusBadge("Gap: ${plan.staffingGap}", if (plan.staffingGap > 0) NexBadgeStyle.Warning else NexBadgeStyle.Success)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text("Aktif: ${plan.currentActiveHeadcount} • Rencana: ${plan.plannedHeadcount} • Pipeline: ${plan.approvedInPipeline} • Proyeksi Attrition: ${plan.projectedAttrition}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Spacer(modifier = Modifier.height(4.dp))
            Text(plan.capacityNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
      }

      if (state.forecast != null) {
        val fc = state.forecast
        item {
          NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("Workforce Forecast (${fc.periodLabel})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              NexStatusBadge(fc.confidenceLabel, NexBadgeStyle.Info)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text("Kebutuhan proyeksi: ${fc.projectedDemand} • Rekomendasi rekrutmen: ${fc.recommendedHiring} posisi", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Text(fc.methodologyNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
      }

      if (state.staffingGaps.isNotEmpty()) {
        item { Text("Staffing Gap per Peran", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary) }
        items(state.staffingGaps, key = { it.id }) { gap ->
          NexCard(contentPadding = PaddingValues(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Column(modifier = Modifier.weight(1f)) {
                Text(gap.roleName, style = MaterialTheme.typography.titleSmall, color = NexColors.TextPrimary)
                Text("${gap.teamName} • ${gap.filledCount}/${gap.requiredCount} terisi • ${gap.riskNote}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
              NexStatusBadge(if (gap.gapCount > 0) "Kurang ${gap.gapCount}" else "Terpenuhi", if (gap.gapCount > 0) NexBadgeStyle.Warning else NexBadgeStyle.Success)
            }
          }
        }
      }

      // Trend charts (Compose Canvas)
      item { Text("Grafik Tren Departemen", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary) }
      items(state.metrics, key = { it.id }) { metric ->
        MetricChartCard(metric = metric)
      }

      // Requisitions
      item { Text("Recruitment Requisitions", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary) }
      if (canCreateReq) {
        item {
          NexPrimaryButton(
            text = "Ajukan Requisition Baru",
            leadingIcon = Icons.Outlined.Add,
            onClick = { showReqSheet = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "create_requisition_button",
          )
        }
      }
      items(state.requisitions, key = { it.id }) { req ->
        NexCard(modifier = Modifier.fillMaxWidth().testTag("req_item_${req.id}"), contentPadding = PaddingValues(14.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
              Text("${req.positionTitle} (${req.requestedCount})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              Text("Prioritas ${req.priority.label} • Target ${req.targetFulfillmentDate}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            }
            NexStatusBadge(req.status.label, NexBadgeStyle.Info)
          }
          Spacer(modifier = Modifier.height(4.dp))
          Text(req.justification, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Text(req.fulfillmentProgressLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
          if (showBudget && req.estimatedMonthlyBudgetIdr != null) {
            Text("Estimasi anggaran: Rp ${req.estimatedMonthlyBudgetIdr}/bln", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
      }
    }
  }

  if (showReqSheet && canCreateReq) {
    NexBottomSheet(onDismissRequest = { showReqSheet = false }) {
      CreateRequisitionSheet(
        onCancel = { showReqSheet = false },
        onConfirm = { title, count, reason, target ->
          onCreateRequisition(title, count, reason, RequisitionPriority.HIGH, target) { showReqSheet = false }
        },
      )
    }
  }
}

@Composable
private fun MetricChartCard(metric: DepartmentMetric) {
  NexCard(modifier = Modifier.fillMaxWidth().testTag("metric_chart_${metric.id}"), contentPadding = PaddingValues(14.dp)) {
    Text(metric.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    Text("${metric.periodRangeLabel} • ${metric.dataSource}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
    Spacer(modifier = Modifier.height(8.dp))
    if (!metric.isAvailable || metric.points.isEmpty()) {
      NexStatusBadge("Not Available — Sumber Data Belum Tersedia", NexBadgeStyle.Neutral)
    } else {
      val maxVal = (metric.points.mapNotNull { it.value }.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
      Canvas(modifier = Modifier.fillMaxWidth().height(92.dp)) {
        val barCount = metric.points.size
        val slotW = size.width / barCount
        val barW = slotW * 0.56f
        metric.points.forEachIndexed { idx, pt ->
          val v = pt.value ?: 0.0
          val barH = ((v / maxVal) * (size.height - 8f)).toFloat().coerceAtLeast(4f)
          val x = idx * slotW + (slotW - barW) / 2f
          val y = size.height - barH
          drawRoundRect(
            color = NexColors.Primary,
            topLeft = Offset(x, y),
            size = Size(barW, barH),
            cornerRadius = CornerRadius(6f, 6f),
          )
        }
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        metric.points.forEach { pt ->
          Text(pt.periodLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
    }
    Spacer(modifier = Modifier.height(6.dp))
    Text(metric.definition, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
  }
}

@Composable
private fun CreateRequisitionSheet(
  onCancel: () -> Unit,
  onConfirm: (String, Int, String, String) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var reason by remember { mutableStateOf("") }
  var target by remember { mutableStateOf("2027-04-01") }
  Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("Usulan Kebutuhan Tenaga Kerja", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    Text("Catatan: Pengajuan tidak langsung membuat karyawan aktif. Proses rekrutmen & onboarding dijalankan oleh HR.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Nama Posisi") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Alasan Kebutuhan (min 10 karakter)") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text("Target Pemenuhan (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      NexSecondaryButton(text = "Batal", onClick = onCancel, modifier = Modifier.weight(1f))
      NexPrimaryButton(
        text = "Ajukan",
        enabled = title.trim().length >= 3 && reason.trim().length >= 10,
        onClick = { onConfirm(title, 1, reason, target) },
        modifier = Modifier.weight(1f),
        testTag = "confirm_create_req_button",
      )
    }
  }
}
