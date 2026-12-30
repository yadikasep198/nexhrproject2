package com.example.feature.payroll.components.presentation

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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.payroll.core.domain.ComponentCategory
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollPermissions
import com.example.feature.payroll.core.domain.SafeFormulaType
import com.example.feature.payroll.presentation.PayrollUiState
import java.math.BigDecimal

private val componentTabs =
  listOf(
    NexTabItem("komponen", "Komponen"),
    NexTabItem("profil", "Profil Gaji"),
    NexTabItem("thr", "THR & Klaim"),
    NexTabItem("koreksi", "Koreksi"),
  )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PayrollComponentsScreen(
  state: PayrollUiState,
  initialTab: String = "komponen",
  onToggleComponent: (String) -> Unit,
  onCreateComponent: (String, String, ComponentCategory, SafeFormulaType, BigDecimal, Boolean, Boolean, Boolean, () -> Unit) -> Unit,
  onDecideReimbursement: (String, Boolean) -> Unit,
  onDecideCorrection: (String, Boolean) -> Unit,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
  var showAddComp by remember { mutableStateOf(false) }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Struktur Gaji & Komponen", onRefreshClick = onRefresh)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
      NexTabRow(tabs = componentTabs, selectedTabId = selectedTab, onSelectTab = { selectedTab = it }, modifier = Modifier.testTag("payroll_comp_tabs"))
    }
    Spacer(modifier = Modifier.height(6.dp))

    when (selectedTab) {
      "komponen" -> ComponentsListTab(state, onToggleComponent, onOpenAdd = { showAddComp = true })
      "profil" -> ProfilesTab(state)
      "thr" -> ThrAndReimbursementTab(state, onDecideReimbursement)
      else -> CorrectionsTab(state, onDecideCorrection)
    }
  }

  if (showAddComp) {
    var code by remember { mutableStateOf("ALLOW_MEAL") }
    var name by remember { mutableStateOf("Tunjangan Makan") }
    var amt by remember { mutableStateOf("750000") }
    NexBottomSheet(onDismissRequest = { showAddComp = false }) {
      Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Tambah Komponen Gaji (Formula Aman)", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode Komponen") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Komponen") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = amt, onValueChange = { amt = it }, label = { Text("Nominal Tetap (IDR)") }, modifier = Modifier.fillMaxWidth())
        Text("Catatan: formula arbitrer diblokir; gunakan tipe formula tervalidasi.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          NexSecondaryButton(text = "Batal", onClick = { showAddComp = false }, modifier = Modifier.weight(1f))
          NexPrimaryButton(
            text = "Simpan",
            onClick = {
              val value = amt.filter { it.isDigit() }.toBigDecimalOrNull() ?: BigDecimal.ZERO
              onCreateComponent(code, name, ComponentCategory.EARNING, SafeFormulaType.FIXED, value, true, false, false) { showAddComp = false }
            },
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

@Composable
private fun ComponentsListTab(state: PayrollUiState, onToggle: (String) -> Unit, onOpenAdd: () -> Unit) {
  val canManage = state.context.hasPermission(PayrollPermissions.COMPONENT_MANAGE)
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_components_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (canManage) {
      item { NexPrimaryButton(text = "Tambah Komponen Baru", leadingIcon = Icons.Outlined.Add, onClick = onOpenAdd, modifier = Modifier.fillMaxWidth()) }
    }
    items(state.components, key = { it.id }) { cmp ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${cmp.name} (${cmp.code})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${cmp.category.label} • ${cmp.formulaType.label}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            Text(
              "Pajak: ${if (cmp.isTaxable) "Taxable" else "Non-Taxable"} • BPJS Kes: ${if (cmp.includedInBpjsKesBase) "Ya" else "Tidak"} • TK: ${if (cmp.includedInBpjsTkBase) "Ya" else "Tidak"}",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextSecondary,
            )
          }
          if (canManage) Switch(checked = cmp.isActive, onCheckedChange = { onToggle(cmp.id) })
          else NexStatusBadge(if (cmp.isActive) "Aktif" else "Nonaktif", NexBadgeStyle.Neutral)
        }
      }
    }
  }
}

@Composable
private fun ProfilesTab(state: PayrollUiState) {
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_profiles_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    items(state.profiles, key = { it.id }) { p ->
      NexCard(modifier = Modifier.fillMaxWidth().testTag("payroll_prof_${p.employeeId}"), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("${p.employeeName} (${p.salaryGrade})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          NexStatusBadge(p.ptkpStatus.code, NexBadgeStyle.Info)
        }
        Text("Gaji Pokok: ${PayrollCalculationEngine.formatRupiah(p.basicSalary)} • Tunj. Tetap: ${PayrollCalculationEngine.formatRupiah(p.fixedAllowance)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Bank: ${p.bankName} ${PayrollCalculationEngine.maskBankAccount(p.rawAccountNumber)} (${if (p.bankVerified) "Terverifikasi" else "BELUM VERIFIKASI"})", style = MaterialTheme.typography.labelSmall, color = if (p.bankVerified) NexColors.TextMuted else NexColors.Error)
        Text("NPWP: ${PayrollCalculationEngine.maskNpwp(p.rawNpwp)} • BPJS: ${if (p.bpjsVerified) "Valid" else "Perlu Cek"}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        if (p.changeHistory.isNotEmpty()) {
          Text("Histori: ${p.changeHistory.first().previousValue} → ${p.changeHistory.first().newValue} (${p.changeHistory.first().effectiveDateIso})", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        }
      }
    }
  }
}

@Composable
private fun ThrAndReimbursementTab(state: PayrollUiState, onDecideReimb: (String, Boolean) -> Unit) {
  val canApproveReimb = state.context.hasPermission(PayrollPermissions.REIMBURSEMENT_APPROVE)
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_thr_reimb_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item { Text("THR Keagamaan (Permenaker 6/2016)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary) }
    items(state.thrRecords, key = { it.id }) { thr ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("${thr.employeeName} (${thr.monthsOfService} bln)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text(PayrollCalculationEngine.formatRupiah(thr.thrAmount), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
        }
        Text(thr.formulaExplanation, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }
    item { Text("Reimbursement & Klaim Karyawan", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.padding(top = 8.dp)) }
    items(state.reimbursements, key = { it.id }) { r ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${r.employeeName} • ${r.category}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text(r.description, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            if (r.isDuplicateFlagged) Text("Peringatan: terindikasi kuitansi duplikat!", style = MaterialTheme.typography.labelSmall, color = NexColors.Error)
          }
          NexStatusBadge(r.approvalStatus, if (r.approvalStatus == "APPROVED") NexBadgeStyle.Success else NexBadgeStyle.Warning)
        }
        Text("Nominal: ${PayrollCalculationEngine.formatRupiah(r.amount)} • Status bayar: ${r.paymentStatus}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        if (canApproveReimb && r.approvalStatus == "PENDING") {
          Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexOutlinedButton(text = "Tolak", onClick = { onDecideReimb(r.id, false) }, modifier = Modifier.weight(1f))
            NexPrimaryButton(text = "Setujui", onClick = { onDecideReimb(r.id, true) }, modifier = Modifier.weight(1f))
          }
        }
      }
    }
  }
}

@Composable
private fun CorrectionsTab(state: PayrollUiState, onDecide: (String, Boolean) -> Unit) {
  val canApprove = state.context.hasPermission(PayrollPermissions.CORRECTION_APPROVE)
  LazyColumn(modifier = Modifier.fillMaxSize().testTag("payroll_corrections_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item {
      NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
        Text("Payroll Approved/Locked tidak pernah diedit langsung. Seluruh perubahan wajib melalui permintaan koreksi ber-audit trail.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
      }
    }
    items(state.corrections, key = { it.id }) { c ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("${c.employeeName} • ${c.fieldLabel}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          NexStatusBadge(c.status, NexBadgeStyle.Warning)
        }
        Text("${PayrollCalculationEngine.formatRupiah(c.previousValue)} → ${PayrollCalculationEngine.formatRupiah(c.correctedValue)}", style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
        Text("Alasan: ${c.reason} • Pengaju: ${c.requesterName}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        if (canApprove && c.status == "PENDING_APPROVAL") {
          Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexOutlinedButton(text = "Tolak", onClick = { onDecide(c.id, false) }, modifier = Modifier.weight(1f))
            NexPrimaryButton(text = "Setujui Koreksi", onClick = { onDecide(c.id, true) }, modifier = Modifier.weight(1f))
          }
        }
      }
    }
  }
}
