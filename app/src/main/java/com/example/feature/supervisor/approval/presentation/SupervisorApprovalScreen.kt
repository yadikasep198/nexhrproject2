package com.example.feature.supervisor.approval.presentation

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
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.overlay.NexConfirmationDialog
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.supervisor.core.domain.ApprovalCategory
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus
import com.example.feature.supervisor.core.domain.ApprovalItem
import com.example.feature.supervisor.core.domain.SupervisorSecurityRules
import com.example.feature.supervisor.presentation.SupervisorUiState

private val approvalTabs =
  listOf(
    NexTabItem("semua", "Semua"),
    NexTabItem("cuti", "Cuti"),
    NexTabItem("lembur", "Lembur"),
    NexTabItem("koreksi", "Koreksi Absensi"),
    NexTabItem("tukar", "Pertukaran Shift"),
  )

private fun tabIdToCategory(tabId: String): ApprovalCategory? =
  when (tabId) {
    "cuti" -> ApprovalCategory.LEAVE
    "lembur" -> ApprovalCategory.OVERTIME
    "koreksi" -> ApprovalCategory.ATTENDANCE_CORRECTION
    "tukar" -> ApprovalCategory.SHIFT_EXCHANGE
    else -> null
  }

private fun categoryToTabId(category: ApprovalCategory?): String =
  when (category) {
    ApprovalCategory.LEAVE -> "cuti"
    ApprovalCategory.OVERTIME -> "lembur"
    ApprovalCategory.ATTENDANCE_CORRECTION -> "koreksi"
    ApprovalCategory.SHIFT_EXCHANGE -> "tukar"
    null -> "semua"
  }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupervisorApprovalScreen(
  state: SupervisorUiState,
  onCategoryFilter: (ApprovalCategory?) -> Unit,
  onSelectApproval: (ApprovalItem?) -> Unit,
  onDecideApproval: (String, ApprovalActionType, String) -> Unit,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var pendingConfirmAction by remember { mutableStateOf<ApprovalActionType?>(null) }
  var decisionNote by remember { mutableStateOf("") }

  val selectedTabId = categoryToTabId(state.approvalCategoryFilter)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Pusat Persetujuan", onRefreshClick = onRefresh)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
      NexTabRow(
        tabs = approvalTabs,
        selectedTabId = selectedTabId,
        onSelectTab = { id -> onCategoryFilter(tabIdToCategory(id)) },
        modifier = Modifier.testTag("supervisor_approval_tabs"),
      )
    }

    Spacer(modifier = Modifier.height(6.dp))

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("supervisor_approval_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (state.approvals.isEmpty()) {
        item {
          NexEmptyState(
            title = "Tidak Ada Pengajuan",
            message = "Semua permintaan pada kategori ini sudah ditangani.",
            icon = Icons.Outlined.FactCheck,
          )
        }
      } else {
        items(state.approvals, key = { it.id }) { item ->
          ApprovalListCard(item = item, onClick = {
            decisionNote = ""
            onSelectApproval(item)
          })
        }
      }
    }
  }

  val detail = state.selectedApproval
  if (detail != null) {
    val validationError =
      SupervisorSecurityRules.validateApprovalAction(detail, ApprovalActionType.APPROVE, state.context)

    NexBottomSheet(onDismissRequest = { onSelectApproval(null) }) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(detail.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${detail.category.label} • ${detail.requesterPosition}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
          }
          NexStatusBadge(detail.status.label, statusBadgeStyle(detail.status))
        }

        HorizontalDivider(color = NexColors.Border)

        DetailRow("Tanggal", detail.dateLabel)
        DetailRow("Durasi / Jam", detail.durationLabel)
        DetailRow("Diajukan", detail.submittedAtLabel)
        DetailRow("Tahap Saat Ini", detail.currentStepLabel)

        NexCard(backgroundColor = NexColors.SurfaceVariant, contentPadding = PaddingValues(12.dp)) {
          Text("Alasan Pengajuan", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          Spacer(modifier = Modifier.height(2.dp))
          Text(detail.reason, style = MaterialTheme.typography.bodyMedium, color = NexColors.TextPrimary)
        }

        if (detail.supportingDocNote != null) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Description, contentDescription = null, tint = NexColors.Info)
            Text(detail.supportingDocNote, style = MaterialTheme.typography.bodySmall, color = NexColors.Info)
          }
        }

        if (detail.steps.isNotEmpty()) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Alur Persetujuan", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            detail.steps.forEach { step ->
              Text(
                text = "${step.stepOrder}. ${step.approverName} (${step.roleLabel}) — ${step.statusLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = NexColors.TextSecondary,
              )
            }
          }
        }

        if (validationError != null) {
          NexCard(
            backgroundColor = NexColors.WarningContainer,
            borderColor = NexColors.WarningBorder,
            contentPadding = PaddingValues(10.dp),
          ) {
            Text(validationError, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          }
          NexSecondaryButton(
            text = "Tutup",
            onClick = { onSelectApproval(null) },
            modifier = Modifier.fillMaxWidth(),
            testTag = "approval_close_button",
          )
        } else {
          OutlinedTextField(
            value = decisionNote,
            onValueChange = { decisionNote = it },
            label = { Text("Catatan keputusan (opsional / alasan penolakan)") },
            modifier = Modifier.fillMaxWidth().testTag("approval_note_input"),
            minLines = 2,
          )
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexOutlinedButton(
              text = "Minta Info",
              onClick = { pendingConfirmAction = ApprovalActionType.REQUEST_INFO },
              modifier = Modifier.weight(1f),
              testTag = "approval_request_info_button",
            )
            NexSecondaryButton(
              text = "Tolak",
              onClick = { pendingConfirmAction = ApprovalActionType.REJECT },
              contentColor = NexColors.Error,
              borderColor = NexColors.ErrorBorder,
              modifier = Modifier.weight(1f),
              testTag = "approval_reject_button",
            )
          }
          NexPrimaryButton(
            text = "Setujui Pengajuan",
            onClick = { pendingConfirmAction = ApprovalActionType.APPROVE },
            modifier = Modifier.fillMaxWidth(),
            testTag = "approval_approve_button",
          )
        }
        Text(
          text = "Validasi akhir, idempotensi, dan pencegahan self-approval wajib dijalankan oleh server Supabase RPC.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
        Spacer(modifier = Modifier.height(6.dp))
      }
    }
  }

  val confirmAction = pendingConfirmAction
  if (confirmAction != null && detail != null) {
    NexConfirmationDialog(
      title = "Konfirmasi ${confirmAction.label}",
      message = "Yakin ingin menjalankan tindakan \"${confirmAction.label}\" untuk pengajuan ${detail.requesterName}?",
      confirmText = confirmAction.label,
      isDestructive = confirmAction == ApprovalActionType.REJECT,
      onDismiss = { pendingConfirmAction = null },
      onConfirm = {
        onDecideApproval(detail.id, confirmAction, decisionNote.trim())
        pendingConfirmAction = null
      },
    )
  }
}

@Composable
private fun ApprovalListCard(item: ApprovalItem, onClick: () -> Unit) {
  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("approval_item_${item.id}"),
    contentPadding = PaddingValues(14.dp),
    onClick = onClick,
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(item.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text("${item.category.label} • ${item.dateLabel} (${item.durationLabel})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Text(item.currentStepLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
        NexStatusBadge(item.status.label, statusBadgeStyle(item.status))
      }
    }
  }
}

@Composable
private fun DetailRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
  }
}

private fun statusBadgeStyle(status: ApprovalDecisionStatus): NexBadgeStyle =
  when (status) {
    ApprovalDecisionStatus.APPROVED -> NexBadgeStyle.Success
    ApprovalDecisionStatus.REJECTED, ApprovalDecisionStatus.CANCELLED -> NexBadgeStyle.Error
    ApprovalDecisionStatus.ACTION_REQUIRED, ApprovalDecisionStatus.PENDING -> NexBadgeStyle.Warning
    ApprovalDecisionStatus.FORWARDED -> NexBadgeStyle.Info
  }
