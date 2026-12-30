package com.example.feature.manager.approval.presentation

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.overlay.NexConfirmationDialog
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.manager.core.domain.ManagerAnalyticsRules
import com.example.feature.manager.core.domain.ManagerApproval
import com.example.feature.manager.presentation.ManagerUiState
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerApprovalScreen(
  state: ManagerUiState,
  onBack: () -> Unit,
  onSelectApproval: (ManagerApproval?) -> Unit,
  onDecideApproval: (String, ApprovalActionType, String) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  var confirmAction by remember { mutableStateOf<ApprovalActionType?>(null) }
  var decisionNote by remember { mutableStateOf("") }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("mgr_approval_back")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column {
        Text("Persetujuan Departemen", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text("Menggunakan Approval Engine bersama dari UI-02", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("manager_approval_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (state.approvals.isEmpty()) {
        item {
          NexEmptyState(title = "Tidak Ada Keputusan Tertunda", message = "Semua persetujuan departemen telah selesai.", icon = Icons.Outlined.FactCheck)
        }
      } else {
        items(state.approvals, key = { it.id }) { apr ->
          NexCard(
            modifier = Modifier.fillMaxWidth().testTag("mgr_approval_item_${apr.id}"),
            contentPadding = PaddingValues(14.dp),
            onClick = {
              decisionNote = ""
              onSelectApproval(apr)
            },
          ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
              Column(modifier = Modifier.weight(1f)) {
                Text(apr.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text("${apr.category.label} • ${apr.periodOrDateLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text(apr.currentStepLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
              NexStatusBadge(apr.status.label, mgrStatusBadge(apr.status))
            }
          }
        }
      }
    }
  }

  val detail = state.selectedApproval
  if (detail != null) {
    val err = ManagerAnalyticsRules.validateManagerApprovalAction(detail, ApprovalActionType.APPROVE, state.context)
    NexBottomSheet(onDismissRequest = { onSelectApproval(null) }) {
      Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(detail.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("${detail.category.label} • Pengaju: ${detail.requesterName}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
        HorizontalDivider(color = NexColors.Border)
        Text(detail.summary, style = MaterialTheme.typography.bodyMedium, color = NexColors.TextSecondary)
        detail.steps.forEach { step ->
          Text("${step.stepOrder}. ${step.approverName} (${step.roleLabel}) — ${step.statusLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
        }
        if (err != null) {
          NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(10.dp)) {
            Text(err, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          }
          NexSecondaryButton(text = "Tutup", onClick = { onSelectApproval(null) }, modifier = Modifier.fillMaxWidth(), testTag = "mgr_approval_close")
        } else {
          OutlinedTextField(value = decisionNote, onValueChange = { decisionNote = it }, label = { Text("Catatan keputusan") }, modifier = Modifier.fillMaxWidth())
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexOutlinedButton(text = "Minta Info", onClick = { confirmAction = ApprovalActionType.REQUEST_INFO }, modifier = Modifier.weight(1f))
            NexSecondaryButton(text = "Tolak", onClick = { confirmAction = ApprovalActionType.REJECT }, contentColor = NexColors.Error, borderColor = NexColors.ErrorBorder, modifier = Modifier.weight(1f))
          }
          NexPrimaryButton(text = "Setujui", onClick = { confirmAction = ApprovalActionType.APPROVE }, modifier = Modifier.fillMaxWidth(), testTag = "mgr_approval_approve_btn")
        }
        Spacer(modifier = Modifier.height(6.dp))
      }
    }
  }

  val pending = confirmAction
  if (pending != null && detail != null) {
    NexConfirmationDialog(
      title = "Konfirmasi ${pending.label}",
      message = "Proses \"${pending.label}\" untuk ${detail.title}?",
      confirmText = pending.label,
      isDestructive = pending == ApprovalActionType.REJECT,
      onDismiss = { confirmAction = null },
      onConfirm = {
        onDecideApproval(detail.id, pending, decisionNote.trim())
        confirmAction = null
      },
    )
  }
}

private fun mgrStatusBadge(status: ApprovalDecisionStatus): NexBadgeStyle =
  when (status) {
    ApprovalDecisionStatus.APPROVED -> NexBadgeStyle.Success
    ApprovalDecisionStatus.REJECTED, ApprovalDecisionStatus.CANCELLED -> NexBadgeStyle.Error
    ApprovalDecisionStatus.PENDING, ApprovalDecisionStatus.ACTION_REQUIRED -> NexBadgeStyle.Warning
    ApprovalDecisionStatus.FORWARDED -> NexBadgeStyle.Info
  }
