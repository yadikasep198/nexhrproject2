package com.example.feature.payroll.explainability.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexSnackbar
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.payroll.core.domain.ComponentCategory
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PtkpStatus
import com.example.feature.payroll.explainability.core.domain.AiPayrollExplanationResult
import com.example.feature.payroll.explainability.core.domain.ExplainabilityContext
import com.example.feature.payroll.explainability.core.domain.ExplanationStatus
import com.example.feature.payroll.explainability.core.domain.MonetaryPolicy
import com.example.feature.payroll.explainability.core.domain.PayrollTraceBundle

private val explTabs =
  listOf(
    NexTabItem("trace", "Trace"),
    NexTabItem("simulasi", "Simulasi"),
    NexTabItem("variance", "Variance"),
    NexTabItem("pajak", "Pajak/BPJS/THR"),
    NexTabItem("audit", "Audit"),
  )

@Composable
fun PayrollExplainabilityHubScreen(
  context: ExplainabilityContext,
  onBack: () -> Unit,
  initialEmployeeId: String? = null,
  initialTab: String = "trace",
  viewModel: PayrollExplainabilityViewModel = remember { PayrollExplainabilityViewModel() },
) {
  BackHandler(onBack = onBack)

  LaunchedEffect(context.tenantId, context.actorEmployeeId, context.role, initialEmployeeId) {
    viewModel.loadForContext(context, initialEmployeeId)
  }

  val state by viewModel.uiState.collectAsStateWithLifecycle()
  var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(state.feedbackMessage) {
    state.feedbackMessage?.let {
      snackbarHostState.showSnackbar(it)
      viewModel.clearFeedback()
    }
  }

  Scaffold(
    modifier = Modifier.fillMaxSize().background(NexColors.Surface).statusBarsPadding(),
    containerColor = NexColors.Background,
    snackbarHost = { SnackbarHost(snackbarHostState) { data -> NexSnackbar(data) } },
  ) { innerPadding ->
    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      NexTopBar(
        title = "Payroll Explainability",
        onRefreshClick = { viewModel.loadForContext(context, state.selectedEmployeeId) },
      )
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding),
        horizontalArrangement = Arrangement.Start,
      ) {
        TextButton(onClick = onBack, modifier = Modifier.testTag("expl_back_btn")) {
          Text("<- Kembali", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
        }
      }

      if (state.errorMessage != null) {
        NexCard(
          backgroundColor = NexColors.ErrorContainer,
          borderColor = NexColors.Error,
          modifier = Modifier.fillMaxWidth().padding(NexSpacing.ScreenPadding).testTag("expl_access_denied_card"),
          contentPadding = PaddingValues(16.dp),
        ) {
          Text("Akses Dibatasi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.Error)
          Text(state.errorMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        }
        return@Column
      }

      if (state.employees.size > 1) {
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = NexSpacing.ScreenPadding, vertical = 4.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          state.employees.forEach { (empId, empName) ->
            FilterChip(
              selected = state.selectedEmployeeId == empId,
              onClick = { viewModel.selectEmployee(empId) },
              label = { Text(empName) },
              modifier = Modifier.testTag("expl_emp_$empId"),
            )
          }
        }
      }

      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
        NexTabRow(
          tabs = explTabs,
          selectedTabId = selectedTab,
          onSelectTab = { selectedTab = it },
          modifier = Modifier.testTag("expl_tabs"),
        )
      }
      Spacer(modifier = Modifier.height(6.dp))

      val bundle = state.currentBundle
      when (selectedTab) {
        "trace" -> TraceTab(bundle, context, state.lastAiExplanation, onAskAi = { viewModel.requestAiExplanation() }, onExport = viewModel::requestExport, onRequestCorrection = viewModel::requestCorrection)
        "simulasi" -> SimulationTab(context, state, viewModel)
        "variance" -> VarianceTab(state)
        "pajak" -> TaxBpjsThrTab(bundle)
        else -> AuditTab(state)
      }
    }
  }
}

@Composable
private fun TraceTab(
  bundle: PayrollTraceBundle?,
  context: ExplainabilityContext,
  lastAi: AiPayrollExplanationResult?,
  onAskAi: () -> Unit,
  onExport: (String) -> Unit,
  onRequestCorrection: (String, String) -> Unit,
) {
  var corrReason by remember { mutableStateOf("") }
  if (bundle == null) {
    Column(modifier = Modifier.fillMaxSize().padding(NexSpacing.ScreenPadding)) {
      Text("Memuat jejak kalkulasi deterministik...", style = MaterialTheme.typography.bodyMedium, color = NexColors.TextSecondary)
    }
    return
  }
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("expl_trace_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(backgroundColor = NexColors.PrimaryContainer, borderColor = NexColors.PrimaryBorder, contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("${bundle.employeeName} • ${bundle.periodName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark, modifier = Modifier.weight(1f))
          NexStatusBadge(if (bundle.isFinalizedImmutable) "Final Immutable" else "Draft / Pending", if (bundle.isFinalizedImmutable) NexBadgeStyle.Success else NexBadgeStyle.Warning)
        }
        Text("Gaji Bersih: ${PayrollCalculationEngine.formatRupiah(bundle.netSalary)}", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("Bruto: ${PayrollCalculationEngine.formatRupiah(bundle.grossEarnings)} • Potongan: ${PayrollCalculationEngine.formatRupiah(bundle.totalDeductions)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        Text("Engine: ${bundle.engineVersion} • Snapshot SHA-256: ${bundle.inputSnapshotHash.take(16)}...", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        Text(MonetaryPolicy.SUMMARY_LABEL, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    item {
      NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
        Text("Peringatan Kepatuhan Regulasi", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("Aturan PPh 21, BPJS, Lembur, dan THR terhubung ke referensi Phase 09A yang memerlukan verifikasi hukum resmi sebelum pelaporan pajak/produksi final.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NexOutlinedButton(text = "Tanya AI", onClick = onAskAi, modifier = Modifier.weight(1f).testTag("expl_ask_ai_btn"))
        if (context.canExportTrace()) {
          NexOutlinedButton(text = "Ekspor CSV", onClick = { onExport("CSV") }, modifier = Modifier.weight(1f).testTag("expl_export_btn"))
        }
      }
      if (lastAi != null) {
        Spacer(modifier = Modifier.height(6.dp))
        NexCard(backgroundColor = NexColors.SurfaceVariant, borderColor = NexColors.Border, contentPadding = PaddingValues(12.dp), modifier = Modifier.testTag("expl_ai_result_card")) {
          when (lastAi) {
            is AiPayrollExplanationResult.Blocked -> {
              Text("Status AI Explanation: BLOCKED", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.Error)
              Text(lastAi.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            }
            is AiPayrollExplanationResult.Generated -> {
              Text("Penjelasan Awal AI (Bukan Nominal Resmi)", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
              Text(lastAi.explanationText, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
            }
          }
        }
      }
    }

    items(bundle.componentTraces, key = { it.id }) { trace ->
      NexCard(modifier = Modifier.fillMaxWidth().testTag("trace_card_${trace.componentCode}"), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text(trace.componentLabel, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("Sumber: ${trace.inputSource} • ${trace.formulaId} (${trace.ruleVersion})", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          Text(
            text = "${if (trace.componentCategory == ComponentCategory.DEDUCTION) "-" else ""}${PayrollCalculationEngine.formatRupiah(trace.finalAmount)}",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = if (trace.componentCategory == ComponentCategory.DEDUCTION) NexColors.Error else NexColors.PrimaryDark,
          )
        }
        Spacer(modifier = Modifier.height(6.dp))
        trace.steps.forEach { step ->
          Text("${step.stepOrder}. ${step.description}: ${step.expression} → ${step.intermediateValue}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          NexStatusBadge(if (trace.isTaxable) "Kena Pajak" else "Non-Tax", if (trace.isTaxable) NexBadgeStyle.Warning else NexBadgeStyle.Neutral)
          if (trace.regulatoryRefId != null) NexStatusBadge(trace.regulatoryRefId, NexBadgeStyle.Info)
          if (trace.isReadOnlyHistorical) NexStatusBadge("Immutable", NexBadgeStyle.Success)
        }
        if (trace.bpjsTreatmentLabel.isNotBlank()) {
          Text("BPJS: ${trace.bpjsTreatmentLabel} • Efektif: ${trace.effectiveDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
    }

    if (context.hasPermission("payroll.correction.submit")) {
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Ajukan Koreksi (Tidak Menimpa Snapshot Historis)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(6.dp))
          OutlinedTextField(
            value = corrReason,
            onValueChange = { corrReason = it },
            label = { Text("Alasan koreksi (min. 5 karakter)") },
            modifier = Modifier.fillMaxWidth().testTag("expl_correction_input"),
          )
          Spacer(modifier = Modifier.height(6.dp))
          NexPrimaryButton(
            text = "Kirim Permintaan Koreksi",
            enabled = corrReason.trim().length >= 5,
            onClick = {
              onRequestCorrection(bundle.runId, corrReason)
              corrReason = ""
            },
            modifier = Modifier.fillMaxWidth(),
            testTag = "expl_submit_correction_btn",
          )
        }
      }
    }
  }
}

@Composable
private fun SimulationTab(
  context: ExplainabilityContext,
  state: PayrollExplainabilityUiState,
  viewModel: PayrollExplainabilityViewModel,
) {
  var name by remember { mutableStateOf("Skenario Kenaikan Gaji & Lembur") }
  var basicText by remember { mutableStateOf("") }
  var otText by remember { mutableStateOf("4") }
  var unpaidText by remember { mutableStateOf("") }
  var bonusText by remember { mutableStateOf("2000000") }
  var ptkpOverride by remember { mutableStateOf<PtkpStatus?>(null) }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("expl_simulation_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
        Text("MODE SIMULASI TERISOLASI", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
        Text("Simulasi tidak mengubah payroll final, tidak menerbitkan slip gaji, dan tidak memicu pembayaran.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }

    if (context.canRunSimulation()) {
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Buat Skenario Simulasi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(6.dp))
          OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Skenario") }, modifier = Modifier.fillMaxWidth())
          Spacer(modifier = Modifier.height(6.dp))
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = basicText, onValueChange = { basicText = it }, label = { Text("Gaji Pokok Baru") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = bonusText, onValueChange = { bonusText = it }, label = { Text("Bonus") }, modifier = Modifier.weight(1f))
          }
          Spacer(modifier = Modifier.height(6.dp))
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = otText, onValueChange = { otText = it }, label = { Text("Tambahan Lembur (jam)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = unpaidText, onValueChange = { unpaidText = it }, label = { Text("Cuti Tanpa Gaji (hari)") }, modifier = Modifier.weight(1f))
          }
          Spacer(modifier = Modifier.height(6.dp))
          Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { ptkpOverride = null }) { Text("PTKP Default", color = if (ptkpOverride == null) NexColors.Primary else NexColors.TextMuted) }
            listOf(PtkpStatus.TK0, PtkpStatus.K1, PtkpStatus.K3).forEach { st ->
              TextButton(onClick = { ptkpOverride = st }) { Text(st.code, color = if (ptkpOverride == st) NexColors.Primary else NexColors.TextMuted) }
            }
          }
          NexPrimaryButton(
            text = "Jalankan Simulasi",
            onClick = { viewModel.runSimulation(name, basicText, otText, unpaidText, bonusText, ptkpOverride) },
            modifier = Modifier.fillMaxWidth(),
            testTag = "expl_run_sim_btn",
          )
        }
      }
    } else {
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Izin payroll.simulation.run diperlukan untuk menjalankan simulasi.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
        }
      }
    }

    items(state.simulations, key = { it.simulationId }) { sim ->
      NexCard(modifier = Modifier.fillMaxWidth().testTag("sim_result_${sim.simulationId}"), borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text(sim.scenarioName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge("SIMULASI", NexBadgeStyle.Info)
        }
        Text("${sim.statusLabel} • ${sim.employeeName}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        Spacer(modifier = Modifier.height(6.dp))
        Text("Baseline Net: ${PayrollCalculationEngine.formatRupiah(sim.baselineNet)} → Simulasi Net: ${PayrollCalculationEngine.formatRupiah(sim.simulatedNet)}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
        Text("Selisih Net: ${PayrollCalculationEngine.formatRupiah(sim.netDelta)} • Selisih PPh 21: ${PayrollCalculationEngine.formatRupiah(sim.pph21Delta)}", style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
        Spacer(modifier = Modifier.height(4.dp))
        sim.assumptions.forEach { a ->
          Text("• $a", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        }
      }
    }
  }
}

@Composable
private fun VarianceTab(state: PayrollExplainabilityUiState) {
  val report = state.varianceReport
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("expl_variance_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (report == null) {
      item { Text("Periode pembanding belum tersedia.", style = MaterialTheme.typography.bodyMedium, color = NexColors.TextSecondary) }
      return@LazyColumn
    }
    item {
      NexCard(backgroundColor = if (report.hasMaterialVariance) NexColors.WarningContainer else NexColors.SurfaceVariant, contentPadding = PaddingValues(14.dp)) {
        Text("${report.previousPeriodName} → ${report.currentPeriodName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text(report.summaryNote, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
    items(report.items, key = { it.metricCode }) { item ->
      NexCard(modifier = Modifier.fillMaxWidth().testTag("variance_${item.metricCode}"), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text(item.metricLabel, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge(
            text = if (item.explanationStatus == ExplanationStatus.UNIDENTIFIED_CAUSE) "Belum Teridentifikasi" else "Didukung Data",
            style = if (item.explanationStatus == ExplanationStatus.UNIDENTIFIED_CAUSE) NexBadgeStyle.Warning else NexBadgeStyle.Success,
          )
        }
        Text("${PayrollCalculationEngine.formatRupiah(item.previousAmount)} → ${PayrollCalculationEngine.formatRupiah(item.currentAmount)} (Selisih: ${PayrollCalculationEngine.formatRupiah(item.difference)}${item.percentageDifference?.let { " / ${it.stripTrailingZeros().toPlainString()}%" } ?: ""})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Penyebab: ${item.supportedReasons.joinToString("; ")}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        if (item.relevantRuleChanges.isNotEmpty()) {
          Text("Perubahan Aturan: ${item.relevantRuleChanges.joinToString("; ")}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        }
      }
    }
  }
}

@Composable
private fun TaxBpjsThrTab(bundle: PayrollTraceBundle?) {
  if (bundle == null) return
  val tax = bundle.taxBreakdown
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("expl_tax_bpjs_thr_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("PPh 21 — ${tax.methodLabel}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge(if (tax.isVerifiedForProduction) "Terverifikasi" else "Perlu Verifikasi", if (tax.isVerifiedForProduction) NexBadgeStyle.Success else NexBadgeStyle.Warning)
        }
        Text("PTKP: ${tax.ptkpCode} (${PayrollCalculationEngine.formatRupiah(tax.ptkpAnnualExemption)}/thn) • Kategori ${tax.terCategory.label}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Bruto Kena Pajak: ${PayrollCalculationEngine.formatRupiah(tax.monthlyTaxableGross)} • Premi BPJS Pemberi Kerja: ${PayrollCalculationEngine.formatRupiah(tax.employerBpjsTaxablePremi)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        if (tax.pkpRoundedDown != null && tax.annualPasal17Tax != null) {
          Text("PKP (kelipatan Rp1.000): ${PayrollCalculationEngine.formatRupiah(tax.pkpRoundedDown)} • Pajak Tahunan: ${PayrollCalculationEngine.formatRupiah(tax.annualPasal17Tax)} • Dipotong Jan–Nov: ${PayrollCalculationEngine.formatRupiah(tax.ytdTaxWithheldBefore)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        }
        Text("PPh 21 Periode Ini: ${PayrollCalculationEngine.formatRupiah(tax.finalPph21)} (${tax.ruleVersion} / ${tax.regulatoryRefId})", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
        Text(tax.notes, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    item {
      Text("Rincian BPJS per Program", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.padding(top = 4.dp))
    }
    items(bundle.bpjsPrograms, key = { it.programCode }) { p ->
      NexCard(contentPadding = PaddingValues(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(p.programName, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          NexStatusBadge(if (p.isEnrolled) "Aktif" else "Non-Aktif", if (p.isEnrolled) NexBadgeStyle.Success else NexBadgeStyle.Neutral)
        }
        Text("Dasar: ${PayrollCalculationEngine.formatRupiah(p.appliedBase)}${p.salaryCap?.let { " (Plafon ${PayrollCalculationEngine.formatRupiah(it)})" } ?: " (Tanpa plafon)"}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        Text("Karyawan (${p.employeeRatePercent.stripTrailingZeros().toPlainString()}%): ${PayrollCalculationEngine.formatRupiah(p.employeeAmount)} • Perusahaan (${p.employerRatePercent.stripTrailingZeros().toPlainString()}%): ${PayrollCalculationEngine.formatRupiah(p.employerAmount)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Versi: ${p.ruleVersion} • Efektif ${p.effectiveDateIso} • ${p.regulatoryRefId}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    bundle.thrBreakdown?.let { thr ->
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("THR — ${thr.employeeName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(if (thr.isEligible) "Eligible" else "Tidak Eligible", if (thr.isEligible) NexBadgeStyle.Success else NexBadgeStyle.Warning)
          }
          Text("${thr.employmentConditionLabel} • Masa kerja ${thr.monthsOfService} bulan • ${thr.prorationFactorLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Text("Nominal THR: ${PayrollCalculationEngine.formatRupiah(thr.thrAmount)} (${thr.ruleVersion} / ${thr.regulatoryRefId})", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
          thr.steps.forEach { s ->
            Text("${s.stepOrder}. ${s.description}: ${s.intermediateValue}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
      }
    }
  }
}

@Composable
private fun AuditTab(state: PayrollExplainabilityUiState) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("expl_audit_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (state.auditHistory.isEmpty()) {
      item { Text("Tidak ada histori audit atau izin payroll.audit.view tidak tersedia.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted) }
    }
    items(state.auditHistory, key = { it.id }) { aud ->
      NexCard(contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(aud.action, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          NexStatusBadge(aud.roleLabel, NexBadgeStyle.Neutral)
        }
        Text("${aud.actorName} • ${aud.targetRef} • ${aud.timestampIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        Text(aud.detail, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
  }
}
