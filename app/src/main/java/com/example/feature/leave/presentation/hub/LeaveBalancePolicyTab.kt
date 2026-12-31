package com.example.feature.leave.presentation.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.engine.AccrualFrequency
import com.example.feature.leave.engine.EmployeeBalanceOverviewRow
import com.example.feature.leave.engine.LeaveAccrualRuleConfig
import com.example.feature.leave.engine.LeaveAccrualRunRecord
import com.example.feature.leave.engine.LeaveBackendConnectivity
import com.example.feature.leave.engine.LeaveBalanceBreakdown
import com.example.feature.leave.engine.LeaveBalanceDetailPayload
import com.example.feature.leave.engine.LeaveBalanceOverviewPayload
import com.example.feature.leave.engine.LeaveLedgerEntry
import com.example.feature.leave.engine.LeaveLegalVerificationStatus
import com.example.feature.leave.engine.LeavePolicyFoundation
import com.example.feature.leave.engine.LeaveReconciliationResult
import com.example.feature.leave.engine.LeaveSyncState
import com.example.feature.leave.engine.LeaveTypeConfig
import com.example.feature.leave.engine.ProrationMethod
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private fun fmtQty(v: Double): String {
  val r = (v * 100.0).roundToInt() / 100.0
  return if (abs(r - r.toInt()) < 0.001) r.toInt().toString() else r.toString()
}

/**
 * NEXHR PHASE 03B — LEAVE BALANCE, ACCRUAL & POLICY TAB
 * Role-aware view rendered inside [LeaveManagementHubScreen]:
 * - Employee: own full breakdown, expiry date, policy version, immutable ledger history.
 * - Manager: scoped team balances (read-only; no adjustment button without permission).
 * - HR / Tenant Admin / Owner: employee matrix, opening balance/adjustment, accrual rule editor,
 *   accrual & carry-over/expiration runners, ledger reconciliation, and run history.
 */
@Composable
fun LeaveBalancePolicyTab(
  actor: AttendanceActorContext,
  leaveTypes: List<LeaveTypeConfig>,
  policies: List<LeavePolicyFoundation>,
  today: AttendanceDate,
  canManageBalance: Boolean,
  canViewTeamBalance: Boolean,
  connectivity: LeaveBackendConnectivity,
  syncState: LeaveSyncState,
  detail: LeaveBalanceDetailPayload?,
  overview: LeaveBalanceOverviewPayload?,
  reconciliation: LeaveReconciliationResult?,
  onRefresh: () -> Unit,
  onAdjustOrOpening: (
    isOpening: Boolean,
    employeeId: String,
    leaveTypeId: String,
    quantity: Double,
    reason: String,
    idempotencyKey: String,
    onResult: (Result<Unit>) -> Unit,
  ) -> Unit,
  onSaveAccrualRule: (LeaveAccrualRuleConfig, (Result<Unit>) -> Unit) -> Unit,
  onRunAccrual: (leaveTypeId: String, periodKey: String, (Result<Unit>) -> Unit) -> Unit,
  onRunCarryOver: (leaveTypeId: String, periodKey: String, (Result<Unit>) -> Unit) -> Unit,
  onReconcile: ((Result<Unit>) -> Unit) -> Unit,
  onSetPolicyActive: (policyId: String, isActive: Boolean, reason: String, (Result<Unit>) -> Unit) -> Unit,
  modifier: Modifier = Modifier,
  realtimeState: RealtimeConnectionState = RealtimeConnectionState.DISCONNECTED,
  lastSyncedAtEpochMs: Long? = null,
  isStale: Boolean = false,
) {
  var showAdjustDialog by remember { mutableStateOf(false) }
  var adjustIsOpening by remember { mutableStateOf(false) }
  var adjustEmployeeId by remember { mutableStateOf(actor.employeeId.orEmpty()) }
  var adjustLeaveTypeId by remember { mutableStateOf(leaveTypes.firstOrNull { it.usesBalance }?.id.orEmpty()) }
  var showRuleDialog by remember { mutableStateOf(false) }
  var actionMessage by remember { mutableStateOf<String?>(null) }
  var actionError by remember { mutableStateOf<String?>(null) }
  val activePeriodKey = remember(today) { "%04d-%02d".format(today.year, today.month) }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("leave_balance_policy_tab"),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Connectivity & Status Header
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              "Engine Saldo & Kebijakan (03B)",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            Text(
              if (connectivity == LeaveBackendConnectivity.CONNECTED) {
                "Sumber data tunggal: Supabase PostgreSQL (ledger immutable)"
              } else {
                "BLOCKED_NOT_CONFIGURED — Supabase belum terhubung (tidak ada data palsu)"
              },
              style = MaterialTheme.typography.bodySmall,
              color = if (connectivity == LeaveBackendConnectivity.CONNECTED) NexColors.PrimaryDark else NexColors.Warning,
            )
            Spacer(Modifier.height(4.dp))
            Row(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              NexStatusBadge(
                text = "Realtime: ${realtimeState.label}",
                style = when (realtimeState) {
                  RealtimeConnectionState.CONNECTED -> NexBadgeStyle.Success
                  RealtimeConnectionState.CONNECTING,
                  RealtimeConnectionState.RECONNECTING -> NexBadgeStyle.Warning
                  RealtimeConnectionState.ERROR -> NexBadgeStyle.Error
                  RealtimeConnectionState.DISCONNECTED -> NexBadgeStyle.Neutral
                },
                modifier = Modifier.testTag("leave_balance_realtime_badge"),
              )
              lastSyncedAtEpochMs?.let { ts ->
                val fmt = remember(ts) { SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).format(Date(ts)) }
                Text("Sinkron: $fmt", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
            }
          }
          TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("leave_balance_refresh_btn")) {
            Text("Segarkan")
          }
        }
        if (isStale) {
          Spacer(Modifier.height(6.dp))
          Surface(
            color = NexColors.WarningContainer,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().testTag("leave_balance_stale_banner"),
          ) {
            Row(
              modifier = Modifier.padding(8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                "Data cache mungkin usang (offline/reconnect). Tekan Coba Lagi untuk rekonsiliasi.",
                style = MaterialTheme.typography.bodySmall,
                color = NexColors.Warning,
                modifier = Modifier.weight(1f),
              )
              TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("leave_balance_retry_btn")) {
                Text("Coba Lagi")
              }
            }
          }
        }
        if (syncState is LeaveSyncState.Loading) {
          Spacer(Modifier.height(6.dp))
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth().testTag("leave_balance_loading"))
        }
        if (syncState is LeaveSyncState.Error) {
          Spacer(Modifier.height(6.dp))
          Surface(
            color = NexColors.ErrorContainer,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().testTag("leave_balance_error_banner"),
          ) {
            Row(
              modifier = Modifier.padding(8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.Error, modifier = Modifier.weight(1f))
              TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Coba Lagi")
              }
            }
          }
        }
        actionMessage?.let { msg ->
          Spacer(Modifier.height(6.dp))
          Surface(color = NexColors.PrimaryContainer, shape = RoundedCornerShape(8.dp)) {
            Text(msg, style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark, modifier = Modifier.padding(8.dp))
          }
        }
        actionError?.let { err ->
          Spacer(Modifier.height(6.dp))
          Surface(color = NexColors.ErrorContainer, shape = RoundedCornerShape(8.dp)) {
            Text(err, style = MaterialTheme.typography.bodySmall, color = NexColors.Error, modifier = Modifier.padding(8.dp))
          }
        }
      }
    }

    // 2. HR / Admin Controls
    if (canManageBalance) {
      item {
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("leave_balance_hr_controls"),
          contentPadding = PaddingValues(12.dp),
        ) {
          Text(
            "Kontrol Operasional HR & Admin",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Spacer(Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = {
                adjustIsOpening = true
                adjustEmployeeId = overview?.rows?.firstOrNull()?.employeeId ?: actor.employeeId.orEmpty()
                adjustLeaveTypeId = leaveTypes.firstOrNull { it.usesBalance }?.id.orEmpty()
                showAdjustDialog = true
              },
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_balance_opening_btn"),
              colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
            ) {
              Text("Saldo Awal", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
              onClick = {
                adjustIsOpening = false
                adjustEmployeeId = overview?.rows?.firstOrNull()?.employeeId ?: actor.employeeId.orEmpty()
                adjustLeaveTypeId = leaveTypes.firstOrNull { it.usesBalance }?.id.orEmpty()
                showAdjustDialog = true
              },
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_balance_adjust_btn"),
            ) {
              Text("Penyesuaian", style = MaterialTheme.typography.labelSmall)
            }
          }
          Spacer(Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = { showRuleDialog = true },
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_accrual_rule_btn"),
            ) {
              Text("Aturan Akrual", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
              onClick = {
                val ltId = leaveTypes.firstOrNull { it.usesBalance }?.id
                if (ltId == null) {
                  actionError = "Belum ada jenis cuti bersaldo."
                } else {
                  actionError = null
                  onRunAccrual(ltId, activePeriodKey) { res ->
                    res.onSuccess {
                      actionMessage = "Akrual periode $activePeriodKey selesai diproses."
                      onRefresh()
                    }.onFailure { actionError = it.message }
                  }
                }
              },
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_run_accrual_btn"),
            ) {
              Text("Jalankan Akrual", style = MaterialTheme.typography.labelSmall)
            }
          }
          Spacer(Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = {
                val ltId = leaveTypes.firstOrNull { it.usesBalance }?.id
                if (ltId == null) {
                  actionError = "Belum ada jenis cuti bersaldo."
                } else {
                  actionError = null
                  onRunCarryOver(ltId, "${today.year}-CLOSE") { res ->
                    res.onSuccess {
                      actionMessage = "Carry-over & kedaluwarsa ${today.year}-CLOSE selesai."
                      onRefresh()
                    }.onFailure { actionError = it.message }
                  }
                }
              },
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_run_carry_over_btn"),
            ) {
              Text("Carry-Over", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
              onClick = {
                actionError = null
                onReconcile { res ->
                  res.onSuccess { actionMessage = "Rekonsiliasi ledger selesai." }
                    .onFailure { actionError = it.message }
                }
              },
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("leave_reconcile_btn"),
            ) {
              Text("Rekonsiliasi", style = MaterialTheme.typography.labelSmall)
            }
          }
          reconciliation?.let { rec ->
            Spacer(Modifier.height(8.dp))
            NexStatusBadge(
              text = if (rec.isConsistent) {
                "Ledger Konsisten (${rec.checkedCount} baris, 0 drift)"
              } else {
                "Drift Ditemukan (${rec.mismatchCount}/${rec.checkedCount})"
              },
              style = if (rec.isConsistent) NexBadgeStyle.Success else NexBadgeStyle.Error,
            )
          }
        }
      }
    }

    // 3. Personal Balance Breakdown Section (Employee + All Roles)
    item {
      Text(
        "Rincian Saldo Pribadi",
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
    }

    val breakdowns = detail?.breakdowns.orEmpty()
    if (breakdowns.isEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
          Text(
            "Belum ada data rincian saldo cuti. Tekan Segarkan untuk memuat dari server.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextMuted,
          )
        }
      }
    } else {
      items(breakdowns, key = { "${it.leaveTypeId}_bd" }) { bd ->
        BalanceBreakdownCard(bd)
      }
    }

    // 4. Policy Version Activation Overview (HR / Admin only)
    if (canManageBalance && policies.isNotEmpty()) {
      item {
        Text(
          "Versi Kebijakan Cuti (Non-Retroaktif)",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
      }
      items(policies.take(8), key = { "${it.id}_pol03b" }) { pol ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                "${pol.policyName} (v${pol.version})",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
              )
              Text(
                "Efektif: ${pol.effectiveFrom.toIsoString()} • Status: ${pol.legalVerificationStatus.label}",
                style = MaterialTheme.typography.bodySmall,
                color = NexColors.TextSecondary,
              )
            }
            TextButton(
              onClick = {
                onSetPolicyActive(pol.id, false, "Penonaktifan versi kebijakan oleh HR") { res ->
                  res.onSuccess { actionMessage = "Status kebijakan v${pol.version} diperbarui." }
                    .onFailure { actionError = it.message }
                }
              },
              modifier = Modifier.heightIn(min = 48.dp).testTag("leave_policy_toggle_${pol.version}"),
            ) {
              Text("Arsipkan", style = MaterialTheme.typography.labelSmall)
            }
          }
        }
      }
    }

    // 5. Team / All Employee Balances (Manager read-only OR HR)
    if (canManageBalance || canViewTeamBalance) {
      item {
        Text(
          if (canManageBalance) "Saldo Karyawan Tenant" else "Saldo Anggota Tim (Read-Only)",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
      }
      val rows = overview?.rows.orEmpty()
      if (rows.isEmpty()) {
        item {
          Text(
            "Belum ada ringkasan saldo karyawan yang tersedia.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextMuted,
          )
        }
      } else {
        items(rows, key = { "${it.employeeId}_${it.leaveTypeId}" }) { row ->
          OverviewEmployeeRowCard(row = row, showAdjust = canManageBalance) {
            adjustIsOpening = false
            adjustEmployeeId = row.employeeId
            adjustLeaveTypeId = row.leaveTypeId
            showAdjustDialog = true
          }
        }
      }
    }

    // 6. Accrual Run History (HR / Admin only)
    val runs = overview?.accrualRuns.orEmpty()
    if (canManageBalance && runs.isNotEmpty()) {
      item {
        Text(
          "Riwayat Siklus Akrual & Carry-Over",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
      }
      items(runs, key = { it.id }) { run ->
        AccrualRunHistoryCard(run)
      }
    }

    // 7. Immutable Ledger History (Employee own / selected)
    item {
      Text(
        "Riwayat Transaksi Ledger (Immutable)",
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
    }
    val txs = detail?.transactions.orEmpty()
    if (txs.isEmpty()) {
      item {
        Text(
          "Belum ada transaksi saldo tercatat pada ledger.",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextMuted,
        )
      }
    } else {
      items(txs, key = { it.id }) { tx ->
        LedgerEntryCard(tx)
      }
    }
  }

  if (showAdjustDialog) {
    BalanceAdjustmentDialog(
      isOpening = adjustIsOpening,
      initialEmployeeId = adjustEmployeeId,
      leaveTypes = leaveTypes.filter { it.usesBalance },
      initialLeaveTypeId = adjustLeaveTypeId,
      onDismiss = { showAdjustDialog = false },
      onSubmit = { empId, typeId, qty, reason ->
        showAdjustDialog = false
        actionError = null
        onAdjustOrOpening(adjustIsOpening, empId, typeId, qty, reason, UUID.randomUUID().toString()) { res ->
          res.onSuccess {
            actionMessage = if (adjustIsOpening) "Saldo awal berhasil ditambahkan." else "Penyesuaian saldo berhasil dicatat."
            onRefresh()
          }.onFailure { actionError = it.message }
        }
      },
    )
  }

  if (showRuleDialog) {
    AccrualRuleDialog(
      tenantId = actor.tenantId,
      policies = policies,
      existingRules = overview?.accrualRules ?: detail?.accrualRules.orEmpty(),
      today = today,
      onDismiss = { showRuleDialog = false },
      onSave = { rule ->
        showRuleDialog = false
        actionError = null
        onSaveAccrualRule(rule) { res ->
          res.onSuccess {
            actionMessage = "Aturan akrual berhasil disimpan."
            onRefresh()
          }.onFailure { actionError = it.message }
        }
      },
    )
  }
}

@Composable
private fun BalanceBreakdownCard(bd: LeaveBalanceBreakdown) {
  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("leave_balance_card_${bd.leaveTypeCode}"),
    contentPadding = PaddingValues(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(bd.leaveTypeName, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
        val verLabel = bd.activePolicyVersion?.let { "Kebijakan v$it" } ?: "Kebijakan belum aktif"
        Text(
          "$verLabel • ${if (bd.legalVerificationStatus == LeaveLegalVerificationStatus.VERIFIED) "Terverifikasi" else "NEEDS LEGAL CONFIGURATION"}",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }
      Text(
        if (bd.usesBalance) "${fmtQty(bd.availableBalance)} ${bd.unit.lowercase()}" else "Non-Saldo",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = if (bd.availableBalance >= 0.0) NexColors.Primary else NexColors.Error,
      )
    }
    if (bd.usesBalance) {
      Spacer(Modifier.height(8.dp))
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Awal: ${fmtQty(bd.openingBalance)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Akrual: ${fmtQty(bd.accruedBalance)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Carry: ${fmtQty(bd.carryOverBalance)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Adjust: ${fmtQty(bd.adjustmentBalance)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Pakai: ${fmtQty(bd.usedBalance)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Hold: ${fmtQty(bd.pendingReserved)}", style = MaterialTheme.typography.bodySmall, color = NexColors.Warning)
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Expired: ${fmtQty(bd.expiredUnits)}", style = MaterialTheme.typography.bodySmall, color = NexColors.Error)
        bd.nextExpiryDate?.let {
          Text("Exp berikutnya: ${it.toIsoString()}", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
        }
      }
    }
  }
}

@Composable
private fun OverviewEmployeeRowCard(
  row: EmployeeBalanceOverviewRow,
  showAdjust: Boolean,
  onAdjustClick: () -> Unit,
) {
  NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          "${row.employeeName} • ${row.leaveTypeName}",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        )
        Text(
          "Tersedia: ${fmtQty(row.availableBalance)} | Hold: ${fmtQty(row.pendingReserved)} | Pakai: ${fmtQty(row.usedBalance)}",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        row.jobLevelCode?.let {
          Text("Level: $it • ${row.employmentStatus}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
      if (showAdjust) {
        TextButton(
          onClick = onAdjustClick,
          modifier = Modifier.heightIn(min = 48.dp).testTag("leave_row_adjust_${row.employeeId}"),
        ) {
          Text("Ubah", style = MaterialTheme.typography.labelSmall)
        }
      }
    }
  }
}

@Composable
private fun AccrualRunHistoryCard(run: LeaveAccrualRunRecord) {
  NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Text("${run.runType} • ${run.periodKey}", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
      NexStatusBadge(
        text = run.status,
        style = if (run.status == "COMPLETED") NexBadgeStyle.Success else NexBadgeStyle.Warning,
      )
    }
    Text(
      "Diproses: ${run.processedCount}, Dilewati: ${run.skippedCount}, Total unit: ${fmtQty(run.totalUnitsApplied)}",
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextSecondary,
    )
    run.policyVersion?.let {
      Text("Versi kebijakan: v$it • Eksekutor: ${run.actorRole}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
    }
  }
}

@Composable
private fun LedgerEntryCard(tx: LeaveLedgerEntry) {
  NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Text(tx.transactionType.name, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
      Text(
        fmtQty(tx.quantity),
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        color = if (tx.quantity >= 0) NexColors.Primary else NexColors.Error,
      )
    }
    Text(tx.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
    Text(
      "${tx.effectiveDate.toIsoString()} • ${tx.source} (${tx.actorRole})${tx.expiresAt?.let { " • Exp: ${it.toIsoString()}" } ?: ""}",
      style = MaterialTheme.typography.labelSmall,
      color = NexColors.TextMuted,
    )
  }
}

@Composable
private fun BalanceAdjustmentDialog(
  isOpening: Boolean,
  initialEmployeeId: String,
  leaveTypes: List<LeaveTypeConfig>,
  initialLeaveTypeId: String,
  onDismiss: () -> Unit,
  onSubmit: (employeeId: String, leaveTypeId: String, quantity: Double, reason: String) -> Unit,
) {
  var employeeId by remember { mutableStateOf(initialEmployeeId) }
  var selectedTypeId by remember { mutableStateOf(initialLeaveTypeId) }
  var qtyText by remember { mutableStateOf(if (isOpening) "12" else "1") }
  var reason by remember { mutableStateOf("") }
  var error by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (isOpening) "Tetapkan Saldo Awal" else "Penyesuaian Saldo (Immutable Ledger)") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = employeeId,
          onValueChange = { employeeId = it },
          label = { Text("Employee ID (UUID)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("leave_adj_emp_input"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          leaveTypes.take(3).forEach { lt ->
            FilterChip(
              selected = selectedTypeId == lt.id,
              onClick = { selectedTypeId = lt.id },
              label = { Text(lt.code, style = MaterialTheme.typography.labelSmall) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
        OutlinedTextField(
          value = qtyText,
          onValueChange = { qtyText = it },
          label = { Text(if (isOpening) "Jumlah (> 0)" else "Delta (+/-)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("leave_adj_qty_input"),
        )
        OutlinedTextField(
          value = reason,
          onValueChange = { reason = it },
          label = { Text("Alasan Wajib (min. 5 karakter)") },
          modifier = Modifier.fillMaxWidth().testTag("leave_adj_reason_input"),
        )
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = NexColors.Error) }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val qty = qtyText.trim().replace(',', '.').toDoubleOrNull()
          when {
            employeeId.isBlank() || selectedTypeId.isBlank() -> error = "Employee ID dan jenis cuti wajib diisi."
            qty == null || (isOpening && qty <= 0.0) || (!isOpening && qty == 0.0) -> error = "Jumlah tidak valid."
            reason.trim().length < 5 -> error = "Alasan wajib minimal 5 karakter."
            else -> onSubmit(employeeId.trim(), selectedTypeId, qty, reason.trim())
          }
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("leave_adj_confirm_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}

@Composable
private fun AccrualRuleDialog(
  tenantId: String,
  policies: List<LeavePolicyFoundation>,
  existingRules: List<LeaveAccrualRuleConfig>,
  today: AttendanceDate,
  onDismiss: () -> Unit,
  onSave: (LeaveAccrualRuleConfig) -> Unit,
) {
  var selectedPolicyId by remember { mutableStateOf(policies.firstOrNull()?.id.orEmpty()) }
  val existing = existingRules.firstOrNull { it.leavePolicyId == selectedPolicyId }
  var freq by remember(selectedPolicyId) { mutableStateOf(existing?.accrualFrequency ?: AccrualFrequency.MONTHLY) }
  var proration by remember(selectedPolicyId) { mutableStateOf(existing?.prorationMethod ?: ProrationMethod.MONTHLY_JOIN_DATE) }
  var amountText by remember(selectedPolicyId) { mutableStateOf(existing?.amountPerCycle?.toString() ?: "1.0") }
  var capText by remember(selectedPolicyId) { mutableStateOf(existing?.maxBalanceCap?.toString().orEmpty()) }
  var carryEnabled by remember(selectedPolicyId) { mutableStateOf(existing?.carryOverEnabled ?: false) }
  var maxCarryText by remember(selectedPolicyId) { mutableStateOf(existing?.maxCarryOverUnits?.toString() ?: "0") }
  var expMonthsText by remember(selectedPolicyId) { mutableStateOf(existing?.expirationMonths?.toString().orEmpty()) }
  var minServiceText by remember(selectedPolicyId) { mutableStateOf(existing?.minServiceMonths?.toString() ?: "0") }
  var error by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Konfigurasi Aturan Akrual & Carry-Over") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (policies.isEmpty()) {
          Text("Belum ada kebijakan cuti. Buat kebijakan terlebih dahulu di tab Jenis & Kebijakan.", style = MaterialTheme.typography.bodySmall)
        } else {
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            policies.take(3).forEach { pol ->
              FilterChip(
                selected = selectedPolicyId == pol.id,
                onClick = { selectedPolicyId = pol.id },
                label = { Text("v${pol.version}", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(AccrualFrequency.MONTHLY, AccrualFrequency.ANNUAL, AccrualFrequency.NONE).forEach { f ->
              FilterChip(
                selected = freq == f,
                onClick = { freq = f },
                label = { Text(f.label, style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
          OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = { Text("Jumlah per Siklus") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("leave_rule_amount_input"),
          )
          OutlinedTextField(
            value = capText,
            onValueChange = { capText = it },
            label = { Text("Batas Maks Saldo (opsional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = carryEnabled, onCheckedChange = { carryEnabled = it })
            Text("Aktifkan Carry-Over", style = MaterialTheme.typography.bodySmall)
          }
          if (carryEnabled) {
            OutlinedTextField(
              value = maxCarryText,
              onValueChange = { maxCarryText = it },
              label = { Text("Maks Carry-Over") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          OutlinedTextField(
            value = expMonthsText,
            onValueChange = { expMonthsText = it },
            label = { Text("Masa Kedaluwarsa (bulan, opsional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = minServiceText,
            onValueChange = { minServiceText = it },
            label = { Text("Minimum Masa Kerja (bulan)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = NexColors.Error) }
        }
      }
    },
    confirmButton = {
      Button(
        enabled = policies.isNotEmpty(),
        onClick = {
          val amount = amountText.trim().replace(',', '.').toDoubleOrNull()
          val cap = capText.trim().takeIf { it.isNotEmpty() }?.replace(',', '.')?.toDoubleOrNull()
          val maxCarry = maxCarryText.trim().replace(',', '.').toDoubleOrNull() ?: 0.0
          val expM = expMonthsText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
          val minSvc = minServiceText.trim().toIntOrNull() ?: 0
          if (amount == null || amount < 0.0) {
            error = "Jumlah akrual tidak valid."
          } else {
            onSave(
              LeaveAccrualRuleConfig(
                id = existing?.id ?: UUID.randomUUID().toString(),
                tenantId = tenantId,
                leavePolicyId = selectedPolicyId,
                accrualFrequency = freq,
                amountPerCycle = amount,
                maxBalanceCap = cap,
                prorateOnJoin = proration != ProrationMethod.NONE,
                prorationMethod = proration,
                carryOverEnabled = carryEnabled,
                maxCarryOverUnits = maxCarry,
                carryOverExpiryMonths = if (carryEnabled) expM else null,
                expirationMonths = expM,
                minServiceMonths = minSvc,
                effectiveFrom = existing?.effectiveFrom ?: today,
                isActive = true,
              ),
            )
          }
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("leave_rule_save_btn"),
      ) { Text("Simpan") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Batal") }
    },
  )
}
