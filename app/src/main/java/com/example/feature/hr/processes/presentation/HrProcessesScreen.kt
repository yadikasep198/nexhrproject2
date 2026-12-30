package com.example.feature.hr.processes.presentation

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
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.hr.core.domain.ContractStatus
import com.example.feature.hr.core.domain.DocumentVerificationStatus
import com.example.feature.hr.core.domain.HrDomainRules
import com.example.feature.hr.core.domain.HrPermissions
import com.example.feature.hr.core.domain.HrProcessRequest
import com.example.feature.hr.core.domain.OnboardingStatus
import com.example.feature.hr.presentation.HrUiState
import com.example.feature.manager.core.domain.RequisitionStatus
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus

private val processTabs =
  listOf(
    NexTabItem("proses", "Proses"),
    NexTabItem("kontrak", "Kontrak"),
    NexTabItem("dokumen", "Dokumen"),
    NexTabItem("onboarding", "Onboarding"),
    NexTabItem("offboarding", "Offboarding"),
    NexTabItem("rekrutmen", "Rekrutmen"),
    NexTabItem("kasus", "Kasus HR"),
  )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HrProcessesScreen(
  state: HrUiState,
  initialTab: String = "proses",
  onSelectProcess: (HrProcessRequest?) -> Unit,
  onDecideProcess: (String, ApprovalActionType, String) -> Unit,
  onTransitionContract: (String, ContractStatus) -> Unit,
  onVerifyDocument: (String, Boolean, String?) -> Unit,
  onToggleOnboardingTask: (String, String) -> Unit,
  onCompleteOnboarding: (String) -> Unit,
  onToggleOffboardingTask: (String, String) -> Unit,
  onDecideRequisition: (String, Boolean) -> Unit,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
  var pendingConfirm by remember { mutableStateOf<ApprovalActionType?>(null) }
  var decisionNote by remember { mutableStateOf("") }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Proses & Administrasi HR", onRefreshClick = onRefresh)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
      NexTabRow(tabs = processTabs, selectedTabId = selectedTab, onSelectTab = { selectedTab = it }, modifier = Modifier.testTag("hr_process_tabs"))
    }
    Spacer(modifier = Modifier.height(6.dp))

    when (selectedTab) {
      "proses" -> ProcessList(state, onSelectProcess)
      "kontrak" -> ContractList(state, onTransitionContract)
      "dokumen" -> DocumentList(state, onVerifyDocument)
      "onboarding" -> OnboardingList(state, onToggleOnboardingTask, onCompleteOnboarding)
      "offboarding" -> OffboardingList(state, onToggleOffboardingTask)
      "rekrutmen" -> RequisitionList(state, onDecideRequisition)
      else -> HrCasesList(state)
    }
  }

  val detail = state.selectedProcess
  if (detail != null) {
    val err = HrDomainRules.validateHrProcessAction(detail, ApprovalActionType.APPROVE, state.context)
    NexBottomSheet(onDismissRequest = { onSelectProcess(null) }) {
      Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(detail.category.label, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("${detail.targetEmployeeName} • Pengaju: ${detail.requesterName}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
        Text(detail.description, style = MaterialTheme.typography.bodyMedium, color = NexColors.TextSecondary)
        detail.steps.forEach { s ->
          Text("${s.stepOrder}. ${s.approverName} (${s.roleLabel}) — ${s.statusLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
        if (err != null) {
          NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(10.dp)) {
            Text(err, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          }
          NexSecondaryButton(text = "Tutup", onClick = { onSelectProcess(null) }, modifier = Modifier.fillMaxWidth())
        } else {
          OutlinedTextField(value = decisionNote, onValueChange = { decisionNote = it }, label = { Text("Catatan keputusan / alasan") }, modifier = Modifier.fillMaxWidth())
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexSecondaryButton(text = "Tolak", onClick = { pendingConfirm = ApprovalActionType.REJECT }, contentColor = NexColors.Error, borderColor = NexColors.ErrorBorder, modifier = Modifier.weight(1f))
            NexPrimaryButton(text = "Setujui", onClick = { pendingConfirm = ApprovalActionType.APPROVE }, modifier = Modifier.weight(1f), testTag = "hr_proc_approve_btn")
          }
        }
      }
    }
  }

  val action = pendingConfirm
  if (action != null && detail != null) {
    NexConfirmationDialog(
      title = "Konfirmasi ${action.label}",
      message = "Proses \"${action.label}\" untuk ${detail.category.label} (${detail.targetEmployeeName})?",
      confirmText = action.label,
      isDestructive = action == ApprovalActionType.REJECT,
      onDismiss = { pendingConfirm = null },
      onConfirm = {
        onDecideProcess(detail.id, action, decisionNote.trim())
        pendingConfirm = null
      },
    )
  }
}

@Composable
private fun ProcessList(state: HrUiState, onSelect: (HrProcessRequest) -> Unit) {
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("hr_process_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    items(state.processRequests, key = { it.id }) { req ->
      NexCard(modifier = Modifier.fillMaxWidth().testTag("hr_proc_${req.id}"), contentPadding = PaddingValues(14.dp), onClick = { onSelect(req) }) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${req.category.label} • ${req.targetEmployeeName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text(req.description, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Text(req.currentStepLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          NexStatusBadge(req.status.label, if (req.status == ApprovalDecisionStatus.APPROVED) NexBadgeStyle.Success else NexBadgeStyle.Warning)
        }
      }
    }
  }
}

@Composable
private fun ContractList(state: HrUiState, onTransition: (String, ContractStatus) -> Unit) {
  val canApprove = state.context.hasPermission(HrPermissions.CONTRACT_APPROVE)
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("hr_contract_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    items(state.contracts, key = { it.id }) { ctr ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${ctr.employeeName} • ${ctr.category.label}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${ctr.contractNumber} • ${ctr.startDateIso}${ctr.endDateIso?.let { " s/d $it" } ?: " (Tetap)"}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Text("Reminder: H-${ctr.reminderDaysBefore} • Private bucket", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          NexStatusBadge(ctr.status.label, if (ctr.status == ContractStatus.EXPIRING_SOON) NexBadgeStyle.Error else NexBadgeStyle.Info)
        }
        if (ctr.status == ContractStatus.PENDING_APPROVAL && canApprove) {
          Spacer(modifier = Modifier.height(6.dp))
          NexPrimaryButton(text = "Setujui Kontrak", onClick = { onTransition(ctr.id, ContractStatus.APPROVED) }, modifier = Modifier.fillMaxWidth())
        }
      }
    }
  }
}

@Composable
private fun DocumentList(state: HrUiState, onVerify: (String, Boolean, String?) -> Unit) {
  val canVerify = state.context.hasPermission(HrPermissions.DOCUMENT_VERIFY)
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("hr_document_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item {
      NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
        Text("Dokumen disimpan pada private Supabase Storage bucket dengan signed URL berbatas waktu (tidak pernah public URL).", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
      }
    }
    items(state.documents, key = { it.id }) { doc ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${doc.category.label} • ${doc.employeeName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${doc.fileName} (Rev ${doc.revisionNumber})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Text("Path privat: ${doc.privateBucketPath}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          NexStatusBadge(doc.verificationStatus.label, if (doc.verificationStatus == DocumentVerificationStatus.VERIFIED) NexBadgeStyle.Success else NexBadgeStyle.Warning)
        }
        if (canVerify && doc.verificationStatus == DocumentVerificationStatus.PENDING) {
          Spacer(modifier = Modifier.height(6.dp))
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexOutlinedButton(text = "Tolak", onClick = { onVerify(doc.id, false, "Kualitas pindai kurang jelas") }, modifier = Modifier.weight(1f))
            NexPrimaryButton(text = "Verifikasi", onClick = { onVerify(doc.id, true, null) }, modifier = Modifier.weight(1f))
          }
        }
      }
    }
  }
}

@Composable
private fun OnboardingList(state: HrUiState, onToggle: (String, String) -> Unit, onComplete: (String) -> Unit) {
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("hr_onboarding_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    items(state.onboardings, key = { it.id }) { proc ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${proc.employeeName} (${proc.positionTitle})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("Progres: ${proc.completedCount}/${proc.tasks.size} (${proc.progressPercent}%)", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          NexStatusBadge(proc.status.label, if (proc.status == OnboardingStatus.COMPLETED) NexBadgeStyle.Success else NexBadgeStyle.Info)
        }
        Spacer(modifier = Modifier.height(6.dp))
        proc.tasks.forEach { task ->
          Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = task.isCompleted, onCheckedChange = { onToggle(proc.id, task.id) })
            Column(modifier = Modifier.weight(1f)) {
              Text("${task.stageOrder}. ${task.title}${if (task.isMandatory) " *" else ""}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
              Text("PIC: ${task.picName} • Jatuh tempo: ${task.dueDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            }
          }
        }
        if (proc.status != OnboardingStatus.COMPLETED) {
          NexOutlinedButton(text = "Tandai Selesai (Wajib *) ", onClick = { onComplete(proc.id) }, modifier = Modifier.fillMaxWidth())
        }
      }
    }
  }
}

@Composable
private fun OffboardingList(state: HrUiState, onToggle: (String, String) -> Unit) {
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("hr_offboarding_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    items(state.offboardings, key = { it.id }) { proc ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text(proc.employeeName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("Hari terakhir: ${proc.lastWorkingDayIso} • ${proc.exitReason}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
          NexStatusBadge("${proc.progressPercent}%", NexBadgeStyle.Warning)
        }
        proc.tasks.forEach { task ->
          Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = task.isCompleted, onCheckedChange = { onToggle(proc.id, task.id) })
            Text("[${task.category}] ${task.title} (${task.picName})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          }
        }
        if (proc.exitInterviewSummaryRestricted != null) {
          Text("Exit interview (terbatas): ${proc.exitInterviewSummaryRestricted}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        }
        Text("Data karyawan tidak dihapus saat offboarding demi audit trail & kewajiban retensi.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }
  }
}

@Composable
private fun RequisitionList(state: HrUiState, onDecide: (String, Boolean) -> Unit) {
  val canApprove = state.context.hasPermission(HrPermissions.RECRUITMENT_APPROVE)
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("hr_recruitment_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    items(state.requisitions, key = { it.id }) { req ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${req.positionTitle} (${req.headcountRequested})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${req.departmentName} • Target ${req.targetHiringDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          NexStatusBadge(req.status.label, NexBadgeStyle.Info)
        }
        Text(req.candidateSummary, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        if (canApprove && req.status == RequisitionStatus.PENDING_APPROVAL) {
          Spacer(modifier = Modifier.height(6.dp))
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexOutlinedButton(text = "Tolak", onClick = { onDecide(req.id, false) }, modifier = Modifier.weight(1f))
            NexPrimaryButton(text = "Setujui ke Rekrutmen", onClick = { onDecide(req.id, true) }, modifier = Modifier.weight(1f))
          }
        }
      }
    }
  }
}

@Composable
private fun HrCasesList(state: HrUiState) {
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("hr_cases_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item {
      NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.Warning)
          Text("Akses kasus dibatasi per penugasan (case-level permission). Laporan bukan bukti pelanggaran atau keputusan hukum otomatis.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        }
      }
    }
    items(state.hrCases, key = { it.id }) { c ->
      NexCard(modifier = Modifier.fillMaxWidth().testTag("hr_case_${c.id}"), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${c.category.label} • ${c.id}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("Terlibat: ${c.involvedEmployeeName} • PIC: ${c.assignedOfficerName}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          NexStatusBadge(c.status.label, NexBadgeStyle.Warning)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(c.summaryRestricted, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
  }
}
