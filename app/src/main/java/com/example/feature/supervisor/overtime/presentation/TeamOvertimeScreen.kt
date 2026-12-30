package com.example.feature.supervisor.overtime.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus
import com.example.feature.supervisor.presentation.SupervisorUiState

@Composable
fun TeamOvertimeScreen(
  state: SupervisorUiState,
  onBack: () -> Unit,
  onOpenOvertimeApprovals: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("team_overtime_back_button")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column {
        Text("Lembur Tim", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text("Tinjauan operasional • Tanpa perhitungan nominal gaji", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("team_overtime_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      item {
        NexCard(
          backgroundColor = NexColors.InfoContainer,
          borderColor = NexColors.InfoBorder,
          contentPadding = PaddingValues(12.dp),
        ) {
          Text(
            text = "Kompensasi lembur tidak dihitung di aplikasi klien. Nominal final diproses oleh Payroll Engine di server sesuai kebijakan lembur perusahaan.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextPrimary,
          )
        }
      }

      if (state.overtimeRequests.isEmpty()) {
        item {
          NexEmptyState(
            title = "Belum Ada Pengajuan Lembur",
            message = "Tidak ada permintaan lembur anggota tim saat ini.",
            icon = Icons.Outlined.Schedule,
          )
        }
      } else {
        items(state.overtimeRequests, key = { it.id }) { req ->
          NexCard(modifier = Modifier.fillMaxWidth().testTag("overtime_item_${req.id}"), contentPadding = PaddingValues(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(req.employeeName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text("${req.dateLabel} • Durasi ${req.durationLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
                NexStatusBadge(
                  text = req.status.label,
                  style =
                    when (req.status) {
                      ApprovalDecisionStatus.APPROVED -> NexBadgeStyle.Success
                      ApprovalDecisionStatus.REJECTED, ApprovalDecisionStatus.CANCELLED -> NexBadgeStyle.Error
                      else -> NexBadgeStyle.Warning
                    },
                )
              }
              Text(req.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
              if (req.status == ApprovalDecisionStatus.PENDING || req.status == ApprovalDecisionStatus.ACTION_REQUIRED) {
                NexOutlinedButton(
                  text = "Tinjau di Pusat Persetujuan",
                  onClick = onOpenOvertimeApprovals,
                  modifier = Modifier.fillMaxWidth(),
                  testTag = "overtime_review_${req.id}",
                )
              }
            }
          }
        }
      }
    }
  }
}
