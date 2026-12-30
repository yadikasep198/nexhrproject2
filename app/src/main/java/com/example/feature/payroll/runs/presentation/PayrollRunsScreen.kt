package com.example.feature.payroll.runs.presentation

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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Lock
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
import com.example.feature.payroll.core.domain.ComponentCategory
import com.example.feature.payroll.core.domain.PaymentBatchStatus
import com.example.feature.payroll.core.domain.PayrollCalculationBreakdown
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollFrequency
import com.example.feature.payroll.core.domain.PayrollPermissions
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.presentation.PayrollUiState

private val runTabs =
  listOf(
    NexTabItem("periode", "Periode"),
    NexTabItem("kalkulasi", "Kalkulasi"),
    NexTabItem("approval", "Approval"),
    NexTabItem("pembayaran", "Pembayaran"),
  )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PayrollRunsScreen(
  state: PayrollUiState,
  initialTab: String = "kalkulasi",
  onCreatePeriod: (String, PayrollFrequency, String, String, String, String, Int, () -> Unit) -> Unit,
  onRunCalculation: (String) -> Unit,
  onSubmitForApproval: (String) -> Unit,
  onDecideApproval: (String, Boolean, String) -> Unit,
  onSelectBreakdown: (PayrollCalculationBreakdown?) -> Unit,
  onConfirmPayment: (String, String, String) -> Unit,
  onRetryPayment: (String, String) -> Unit,
  onOpenExplainability: ((String) -> Unit)? = null,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
  var showCreatePeriod by remember { mutableStateOf(false) }
  var approveDialogRunId by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
  var rejectionReason by remember { mutableStateOf("") }
  var confirmTx by remember { mutableStateOf<Pair<String, String>?>(null) }
  var paymentRef by remember { mutableStateOf("TRF-202612-") }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Proses & Pembayaran Payroll", onRefreshClick = onRefresh)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
      NexTabRow(tabs = runTabs, selectedTabId = selectedTab, onSelectTab = { selectedTab = it }, modifier = Modifier.testTag("payroll_run_tabs"))
    }
    Spacer(modifier = Modifier.height(6.dp))

    when (selectedTab) {
      "periode" -> PeriodsTab(state, onOpenCreate = { showCreatePeriod = true }, onRunCalculation = onRunCalculation)
      "kalkulasi" -> CalculationTab(state, onSelectBreakdown = onSelectBreakdown, onSubmit = onSubmitForApproval)
      "approval" -> ApprovalTab(state, onDecide = { id, approve -> approveDialogRunId = id to approve })
      else -> PaymentTab(state, onConfirm = { b, t -> confirmTx = b to t }, onRetry = onRetryPayment)
    }
  }

  // Employee Payroll Explainability Sheet
  val detail = state.selectedEmployeeBreakdown
  if (detail != null) {
    NexBottomSheet(onDismissRequest = { onSelectBreakdown(null) }) {
      Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Payroll Explainability — ${detail.employeeName}", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("${detail.employeeCode} • ${detail.departmentName}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        NexCard(backgroundColor = NexColors.PrimaryContainer, borderColor = NexColors.PrimaryBorder, contentPadding = PaddingValues(12.dp)) {
          Text("Gaji Bersih: ${PayrollCalculationEngine.formatRupiah(detail.netSalary)}", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
          Text("Bruto: ${PayrollCalculationEngine.formatRupiah(detail.grossEarnings)} • Potongan: ${PayrollCalculationEngine.formatRupiah(detail.totalDeductions)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        }
        detail.lines.forEach { line ->
          NexCard(contentPadding = PaddingValues(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(line.label, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
              Text(
                text = "${if (line.category == ComponentCategory.DEDUCTION) "-" else ""}${PayrollCalculationEngine.formatRupiah(line.amount)}",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                color = if (line.category == ComponentCategory.DEDUCTION) NexColors.Error else NexColors.PrimaryDark,
              )
            }
            Text(line.explanation, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
        if (onOpenExplainability != null) {
          NexPrimaryButton(
            text = "Buka Trace, Simulasi & Variance",
            onClick = {
              onSelectBreakdown(null)
              onOpenExplainability(detail.employeeId)
            },
            modifier = Modifier.fillMaxWidth(),
            testTag = "pay_open_explainability_sheet_btn",
          )
        }
        NexSecondaryButton(text = "Tutup", onClick = { onSelectBreakdown(null) }, modifier = Modifier.fillMaxWidth())
      }
    }
  }

  // Create Period Bottom Sheet
  if (showCreatePeriod) {
    var name by remember { mutableStateOf("Januari 2027") }
    var start by remember { mutableStateOf("2027-01-01") }
    var end by remember { mutableStateOf("2027-01-31") }
    NexBottomSheet(onDismissRequest = { showCreatePeriod = false }) {
      Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Buat Periode Payroll Baru", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Periode") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("Tanggal Mulai (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("Tanggal Selesai (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          NexSecondaryButton(text = "Batal", onClick = { showCreatePeriod = false }, modifier = Modifier.weight(1f))
          NexPrimaryButton(
            text = "Simpan",
            enabled = name.trim().length >= 3,
            onClick = { onCreatePeriod(name, PayrollFrequency.MONTHLY, start, end, start.take(8) + "20", end.take(8) + "25", 1) { showCreatePeriod = false } },
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }

  // Approval / Rejection Confirmation Dialog
  val pending = approveDialogRunId
  if (pending != null) {
    val (runId, approve) = pending
    if (approve) {
      NexConfirmationDialog(
        title = "Setujui & Kunci Payroll",
        message = "Tindakan maker-checker ini akan mengunci hasil payroll run secara permanen. Perubahan setelah ini wajib melalui alur koreksi.",
        confirmText = "Setujui & Kunci",
        onDismiss = { approveDialogRunId = null },
        onConfirm = {
          onDecideApproval(runId, true, "")
          approveDialogRunId = null
        },
      )
    } else {
      NexBottomSheet(onDismissRequest = { approveDialogRunId = null }) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Tolak Payroll Run", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.Error)
          OutlinedTextField(value = rejectionReason, onValueChange = { rejectionReason = it }, label = { Text("Alasan penolakan (min. 5 karakter)") }, modifier = Modifier.fillMaxWidth())
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexSecondaryButton(text = "Batal", onClick = { approveDialogRunId = null }, modifier = Modifier.weight(1f))
            NexPrimaryButton(
              text = "Kirim Penolakan",
              enabled = rejectionReason.trim().length >= 5,
              onClick = {
                onDecideApproval(runId, false, rejectionReason)
                rejectionReason = ""
                approveDialogRunId = null
              },
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }
  }

  // Manual Payment Confirmation Sheet
  val payTarget = confirmTx
  if (payTarget != null) {
    val (bId, tId) = payTarget
    NexBottomSheet(onDismissRequest = { confirmTx = null }) {
      Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Konfirmasi Pembayaran Manual", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("NexHR belum terhubung ke live bank transfer API. Catat nomor referensi bukti transfer bank.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        OutlinedTextField(value = paymentRef, onValueChange = { paymentRef = it }, label = { Text("Nomor Referensi Bank") }, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          NexSecondaryButton(text = "Batal", onClick = { confirmTx = null }, modifier = Modifier.weight(1f))
          NexPrimaryButton(text = "Konfirmasi Paid", onClick = { onConfirmPayment(bId, tId, paymentRef); confirmTx = null }, modifier = Modifier.weight(1f))
        }
      }
    }
  }
}

@Composable
private fun PeriodsTab(state: PayrollUiState, onOpenCreate: () -> Unit, onRunCalculation: (String) -> Unit) {
  val canManage = state.context.hasPermission(PayrollPermissions.PERIOD_MANAGE)
  val canCalc = state.context.hasPermission(PayrollPermissions.CALCULATE)
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_periods_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (canManage) {
      item { NexPrimaryButton(text = "Buat Periode Payroll", leadingIcon = Icons.Outlined.Add, onClick = onOpenCreate, modifier = Modifier.fillMaxWidth(), testTag = "payroll_add_period_btn") }
    }
    items(state.periods, key = { it.id }) { p ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${p.frequency.label} • ${p.startDateIso} s/d ${p.endDateIso} • Cut-off ${p.cutOffDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            Text("Bayar: ${p.paymentDateIso} • Masa Pajak #${p.taxMonth}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
          NexStatusBadge(p.status.label, if (p.isLocked) NexBadgeStyle.Neutral else NexBadgeStyle.Info)
        }
        if (canCalc && !p.isLocked) {
          Spacer(modifier = Modifier.height(6.dp))
          NexOutlinedButton(text = "Hitung / Simulasi Ulang", onClick = { onRunCalculation(p.id) }, modifier = Modifier.fillMaxWidth())
        }
      }
    }
  }
}

@Composable
private fun CalculationTab(state: PayrollUiState, onSelectBreakdown: (PayrollCalculationBreakdown) -> Unit, onSubmit: (String) -> Unit) {
  val activeRun = state.runs.firstOrNull()
  val canSubmit = state.context.hasPermission(PayrollPermissions.RUN_SUBMIT)
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_calc_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (activeRun != null) {
      item {
        NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
          Text("${activeRun.runCode} • ${activeRun.calculationVersion} • ${activeRun.taxRuleVersion}", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text("Snapshot: ${activeRun.inputSnapshotHash} • ${activeRun.exceptions.size} exception ditemukan", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          if (canSubmit && activeRun.status == PayrollStatus.VALIDATION_REQUIRED) {
            Spacer(modifier = Modifier.height(6.dp))
            NexPrimaryButton(text = "Kirim ke Pending Approval", onClick = { onSubmit(activeRun.id) }, modifier = Modifier.fillMaxWidth())
          }
        }
      }
      items(activeRun.employeeResults, key = { it.employeeId }) { res ->
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("payroll_res_${res.employeeId}"),
          contentPadding = PaddingValues(14.dp),
          onClick = { onSelectBreakdown(res) },
        ) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
              Text(res.employeeName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              Text("${res.employeeCode} • ${res.departmentName}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              Text("Bruto: ${PayrollCalculationEngine.formatRupiah(res.grossEarnings)} • Pot: ${PayrollCalculationEngine.formatRupiah(res.totalDeductions)}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
            Column(horizontalAlignment = Alignment.End) {
              Text(PayrollCalculationEngine.formatRupiah(res.netSalary), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
              Text("Lihat Rincian", style = MaterialTheme.typography.labelSmall, color = NexColors.Primary)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ApprovalTab(state: PayrollUiState, onDecide: (String, Boolean) -> Unit) {
  val canApprove = state.context.hasPermission(PayrollPermissions.APPROVE)
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_approval_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    items(state.runs, key = { it.id }) { run ->
      val isMaker = run.makerEmployeeId == state.context.actorEmployeeId
      NexCard(modifier = Modifier.fillMaxWidth().testTag("payroll_run_${run.id}"), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${run.periodName} (${run.runCode})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("Maker: ${run.makerName} • Net: ${PayrollCalculationEngine.formatRupiah(run.totalNet)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Text("BPJS: ${PayrollCalculationEngine.formatRupiah(run.totalBpjsEmployee.add(run.totalBpjsEmployer))} • PPh 21: ${PayrollCalculationEngine.formatRupiah(run.totalPph21)}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          NexStatusBadge(run.status.label, if (run.status == PayrollStatus.LOCKED) NexBadgeStyle.Success else NexBadgeStyle.Warning)
        }
        if (run.status == PayrollStatus.LOCKED) {
          Spacer(modifier = Modifier.height(6.dp))
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.PrimaryDark)
            Text("Terkunci • Disetujui oleh ${run.checkerName ?: "-"}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
          }
        } else if (run.status == PayrollStatus.PENDING_APPROVAL) {
          Spacer(modifier = Modifier.height(8.dp))
          if (!canApprove) {
            Text("Persetujuan memerlukan peran Finance Manager / Payroll Approver (payroll.approve).", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          } else if (isMaker) {
            Text("Self-approval dilarang: pembuat payroll tidak boleh menyetujui run ini.", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
          } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              NexSecondaryButton(text = "Tolak", onClick = { onDecide(run.id, false) }, contentColor = NexColors.Error, borderColor = NexColors.ErrorBorder, modifier = Modifier.weight(1f))
              NexPrimaryButton(text = "Setujui & Kunci", onClick = { onDecide(run.id, true) }, modifier = Modifier.weight(1f), testTag = "payroll_approve_run_${run.id}")
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PaymentTab(state: PayrollUiState, onConfirm: (String, String) -> Unit, onRetry: (String, String) -> Unit) {
  val canConfirm = state.context.hasPermission(PayrollPermissions.PAYMENT_CONFIRM)
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_payment_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item {
      NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
        Text("Mode Persiapan & Konfirmasi Manual: tidak melakukan transfer bank otomatis karena integrasi bank API belum dikonfigurasi.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
      }
    }
    items(state.paymentBatches, key = { it.id }) { batch ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(batch.batchCode, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          NexStatusBadge(batch.status.label, if (batch.status == PaymentBatchStatus.PAID) NexBadgeStyle.Success else NexBadgeStyle.Warning)
        }
        Text("Total: ${PayrollCalculationEngine.formatRupiah(batch.totalAmount)} • ${batch.paymentDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        Spacer(modifier = Modifier.height(6.dp))
        batch.transactions.forEach { tx ->
          NexCard(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), contentPadding = PaddingValues(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Column(modifier = Modifier.weight(1f)) {
                Text("${tx.employeeName} (${tx.bankName} ${tx.maskedAccount})", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
                Text(PayrollCalculationEngine.formatRupiah(tx.amount) + (tx.paymentReference?.let { " • Ref: $it" } ?: ""), style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
                if (tx.failureReason != null) Text("Gagal: ${tx.failureReason}", style = MaterialTheme.typography.labelSmall, color = NexColors.Error)
              }
              NexStatusBadge(tx.status.label, if (tx.status == PaymentBatchStatus.PAID) NexBadgeStyle.Success else if (tx.status == PaymentBatchStatus.FAILED) NexBadgeStyle.Error else NexBadgeStyle.Info)
            }
            if (tx.status == PaymentBatchStatus.FAILED) {
              NexOutlinedButton(text = "Jadwalkan Retry", onClick = { onRetry(batch.id, tx.id) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            } else if (canConfirm && tx.status == PaymentBatchStatus.READY_FOR_PAYMENT) {
              NexPrimaryButton(text = "Konfirmasi Bayar Manual", onClick = { onConfirm(batch.id, tx.id) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
          }
        }
      }
    }
  }
}
