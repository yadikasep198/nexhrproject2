package com.example.feature.workforce.presentation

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
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.workforce.core.domain.ForecastHorizon
import com.example.feature.workforce.core.domain.ForecastMethod
import com.example.feature.workforce.core.domain.RecommendationPriority
import com.example.feature.workforce.core.domain.ReportingGranularity
import com.example.feature.workforce.core.domain.WorkforceAnalyticsEngine
import com.example.feature.workforce.core.domain.WorkforceBundle
import com.example.feature.workforce.core.domain.WorkforceContext

private val wfTabs =
  listOf(
    NexTabItem("ringkasan", "Ringkasan"),
    NexTabItem("turnover", "Turnover/Hadir"),
    NexTabItem("proyeksi", "Proyeksi"),
    NexTabItem("skenario", "Skenario"),
    NexTabItem("biaya", "Biaya & Skill"),
    NexTabItem("rekomendasi", "Rekomendasi"),
  )

@Composable
fun WorkforceIntelligenceScreen(
  context: WorkforceContext,
  onBack: () -> Unit,
  initialTab: String = "ringkasan",
  viewModel: WorkforceViewModel = remember { WorkforceViewModel() },
) {
  BackHandler(onBack = onBack)

  LaunchedEffect(context.tenantId, context.actorId, context.role, context.departmentId) {
    viewModel.load(context)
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
      NexTopBar(title = "Workforce Intelligence", onRefreshClick = viewModel::refresh)
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(onClick = onBack, modifier = Modifier.testTag("wf_back_btn")) {
          Text("<- Kembali", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
        }
        NexStatusBadge(context.scopeLabel, NexBadgeStyle.Info)
      }

      if (state.accessDeniedMessage != null || !context.canAccessModule) {
        NexCard(
          backgroundColor = NexColors.ErrorContainer,
          borderColor = NexColors.Error,
          modifier = Modifier.fillMaxWidth().padding(NexSpacing.ScreenPadding).testTag("wf_access_denied_card"),
          contentPadding = PaddingValues(16.dp),
        ) {
          Text("Akses Ditolak", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.Error)
          Text(
            state.accessDeniedMessage ?: "Karyawan tidak memiliki akses ke analitik workforce perusahaan.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextPrimary,
          )
        }
        return@Column
      }

      // Period selector
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = NexSpacing.ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        listOf(ReportingGranularity.MONTHLY, ReportingGranularity.QUARTERLY, ReportingGranularity.ANNUAL).forEach { gran ->
          FilterChip(
            selected = state.granularity == gran,
            onClick = { viewModel.setGranularity(gran) },
            label = { Text(gran.label) },
            modifier = Modifier.testTag("wf_gran_${gran.name}"),
          )
        }
      }

      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
        NexTabRow(
          tabs = wfTabs,
          selectedTabId = selectedTab,
          onSelectTab = { selectedTab = it },
          modifier = Modifier.testTag("wf_tabs"),
        )
      }
      Spacer(modifier = Modifier.height(6.dp))

      val bundle = state.bundle
      when (selectedTab) {
        "ringkasan" -> OverviewTab(bundle, context, onExport = viewModel::requestExport)
        "turnover" -> TurnoverAttendanceTab(bundle)
        "proyeksi" -> CapacityForecastTab(bundle, state, viewModel)
        "skenario" -> ScenarioTab(bundle, context, viewModel)
        "biaya" -> CostSkillsTab(bundle, context)
        else -> RecommendationsTab(bundle)
      }
    }
  }
}

@Composable
private fun OverviewTab(bundle: WorkforceBundle?, context: WorkforceContext, onExport: (String) -> Unit) {
  var showDictionary by remember { mutableStateOf(false) }
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("wf_overview_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
        Text("Prinsip Transparansi & Privasi", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
        Text("Data aktual, estimasi statistik, proyeksi, dan rekomendasi selalu diberi label terpisah. Tidak ada skor risiko keluar individu atau keputusan ketenagakerjaan otomatis.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
    bundle?.headcount?.let { hc ->
      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("wf_headcount_card"), contentPadding = PaddingValues(14.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Ringkasan Headcount & FTE", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(hc.nature.label, NexBadgeStyle.Success)
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text("Active Headcount: ${hc.activeHeadcount} • Average: ${hc.averageHeadcount.stripTrailingZeros().toPlainString()} • FTE: ${hc.fteCount.stripTrailingZeros().toPlainString()}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
          Text("Disetujui: ${hc.approvedHeadcount} • Lowongan: ${hc.vacancyCount} (rata-rata usia ${hc.avgVacancyAgingDays} hari)", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Text("Baru: ${hc.newHires} • Resign: ${hc.resignedCount} • Terminasi: ${hc.terminatedCount} • Cuti: ${hc.onLeaveCount} • Mutasi internal: ${hc.internalMovements}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          Text("Departemen: ${hc.byDepartment.entries.joinToString { "${it.key} (${it.value})" }}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          Text("Cabang: ${hc.byBranch.entries.joinToString { "${it.key} (${it.value})" }}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        }
      }
    }
    if (context.canExport) {
      item {
        NexOutlinedButton(text = "Ekspor Ringkasan CSV (Server)", onClick = { onExport("CSV") }, modifier = Modifier.fillMaxWidth().testTag("wf_export_btn"))
      }
    }
    item {
      NexOutlinedButton(text = if (showDictionary) "Sembunyikan Kamus Metrik" else "Lihat Kamus Metrik Formal (${WorkforceAnalyticsEngine.metricDictionary.size})", onClick = { showDictionary = !showDictionary }, modifier = Modifier.fillMaxWidth().testTag("wf_dict_toggle_btn"))
    }
    if (showDictionary) {
      items(WorkforceAnalyticsEngine.metricDictionary, key = { it.id }) { m ->
        NexCard(contentPadding = PaddingValues(12.dp)) {
          Text("${m.displayName} (${m.id})", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text(m.businessDefinition, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Text("Rumus: ${m.formula} • Sumber: ${m.dataSource}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          Text("Batasan: ${m.limitations}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
    }
  }
}

@Composable
private fun TurnoverAttendanceTab(bundle: WorkforceBundle?) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("wf_turnover_att_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    bundle?.turnover?.let { to ->
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Turnover & Retensi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(to.nature.label, NexBadgeStyle.Neutral)
          }
          Text("Overall: ${to.overallTurnoverRatePercent ?: "-"}% • Voluntary: ${to.voluntaryTurnoverRatePercent ?: "-"}% • Involuntary: ${to.involuntaryTurnoverRatePercent ?: "-"}%", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
          Text("Jumlah resign: ${to.resignationCount} • Pembilang: ${to.numeratorSeparations} / Penyebut (avg): ${to.denominatorAverageHeadcount}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          Text("Retensi: ${to.retentionRatePercent ?: "-"}% • Retensi Karyawan Baru: ${to.newHireRetention90dPercent ?: "-"}%", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Spacer(modifier = Modifier.height(4.dp))
          to.byDepartment.forEach { g ->
            val valTxt = if (g.isSuppressedForPrivacy) "Disamarkan (< 5 orang)" else "${g.turnoverRatePercent ?: "-"}% (${g.separations} keluar)"
            Text("• ${g.groupName}: $valTxt", style = MaterialTheme.typography.labelSmall, color = if (g.isSuppressedForPrivacy) NexColors.Warning else NexColors.TextSecondary)
          }
          Text(to.methodologyNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
    }
    bundle?.attendance?.let { att ->
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Intelijen Kehadiran", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text("Tingkat Kehadiran: ${att.attendanceRatePercent ?: "-"}% • Terlambat: ${att.lateArrivalRatePercent ?: "-"}% • Cakupan Shift: ${att.shiftCoveragePercent ?: "-"}%", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
          Text("Hadir: ${att.presentCount} • Telat: ${att.lateCount} • Cuti Disetujui: ${att.approvedLeaveCount} • Mangkir: ${att.unplannedAbsenceCount} • Missing Sync: ${att.missingDataSyncCount}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          Text("Shift Malam: ${att.overnightShiftsCount} • Libur Nasional: ${att.publicHolidayCount} • Koreksi: ${att.correctionsCount}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          Text(att.note, style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        }
      }
    }
    bundle?.overtime?.let { ot ->
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Intelijen Lembur", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text("Disetujui: ${ot.totalApprovedHours.stripTrailingZeros().toPlainString()} jam • Belum Disetujui: ${ot.totalUnapprovedHours.stripTrailingZeros().toPlainString()} jam", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
          Text("Rasio disetujui: ${ot.approvedRatioPercent ?: "-"}% • Konsentrasi teratas: ${ot.overtimeConcentrationTopPercent ?: "-"}%", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          if (ot.authorizedCostIdr != null) {
            Text("Estimasi Biaya Lembur (Agregat): ${PayrollCalculationEngine.formatRupiah(ot.authorizedCostIdr)}", style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
          } else {
            Text("Biaya lembur disembunyikan (memerlukan izin biaya agregat).", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          ot.investigationSignals.forEach { s ->
            Text("• $s", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
          }
        }
      }
    }
  }
}

@Composable
private fun CapacityForecastTab(bundle: WorkforceBundle?, state: WorkforceUiState, viewModel: WorkforceViewModel) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("wf_forecast_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (bundle?.capacities.orEmpty().isNotEmpty()) {
      item { Text("Perencanaan Kapasitas (FTE)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary) }
      items(bundle!!.capacities, key = { it.unitId }) { cap ->
        NexCard(contentPadding = PaddingValues(12.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${cap.unitName} (${cap.branchName})", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(if (cap.isManualAssumption) "Asumsi Manual" else "Tercatat", if (cap.isManualAssumption) NexBadgeStyle.Warning else NexBadgeStyle.Success)
          }
          Text("FTE Saat Ini: ${cap.currentFte} • Dibutuhkan: ${cap.requiredFte} • Gap: ${cap.capacityGapFte} • Shift: ${cap.shiftCoveragePercent}%", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Text(cap.workloadAssumptionNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ForecastHorizon.entries.forEach { h ->
          FilterChip(selected = state.horizon == h, onClick = { viewModel.setHorizon(h) }, label = { Text(h.label) })
        }
      }
      Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ForecastMethod.entries.forEach { m ->
          FilterChip(selected = state.method == m, onClick = { viewModel.setMethod(m) }, label = { Text(m.label) })
        }
      }
    }

    bundle?.headcountForecast?.let { fc ->
      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("wf_forecast_card"), borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(14.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Proyeksi: ${fc.metricLabel}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(fc.nature.label, NexBadgeStyle.Info)
          }
          Text("${fc.method.label} • Histori: ${fc.historicalPeriodLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          if (fc.backtestMae != null && fc.backtestBaselineMae != null) {
            Text("Backtest MAE: ${fc.backtestMae} vs Naive Baseline MAE: ${fc.backtestBaselineMae} (${if (fc.beatsNaiveBaseline == true) "Lebih baik/setara" else "Baseline lebih akurat"})", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
          }
          Spacer(modifier = Modifier.height(4.dp))
          fc.points.forEach { pt ->
            Text("• ${pt.periodLabel}: ${pt.predictedValue} (interval ${pt.lowerBound} – ${pt.upperBound})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
          Text(fc.limitations, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
    }

    bundle?.shortHistoryForecast?.let { sf ->
      item {
        NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, modifier = Modifier.fillMaxWidth().testTag("wf_insufficient_data_card"), contentPadding = PaddingValues(12.dp)) {
          Text("${sf.metricLabel}: ${sf.statusMessage}", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text(sf.limitations, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        }
      }
    }
  }
}

@Composable
private fun ScenarioTab(bundle: WorkforceBundle?, context: WorkforceContext, viewModel: WorkforceViewModel) {
  var name by remember { mutableStateOf("Ekspansi Tim Q1 2027") }
  var hires by remember { mutableStateOf("3") }
  var otCut by remember { mutableStateOf("15") }
  var salaryPct by remember { mutableStateOf("5") }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("wf_scenario_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (context.canManageScenarios) {
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Simulasi Skenario Workforce (Non-Produksi)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(6.dp))
          OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Skenario") }, modifier = Modifier.fillMaxWidth())
          Spacer(modifier = Modifier.height(6.dp))
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = hires, onValueChange = { hires = it }, label = { Text("+Rekrutmen") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = otCut, onValueChange = { otCut = it }, label = { Text("-Lembur (%)") }, modifier = Modifier.weight(1f))
            if (context.canViewLaborCost) {
              OutlinedTextField(value = salaryPct, onValueChange = { salaryPct = it }, label = { Text("Upah (%)") }, modifier = Modifier.weight(1f))
            }
          }
          Spacer(modifier = Modifier.height(8.dp))
          NexPrimaryButton(
            text = "Simpan Simulasi Skenario",
            onClick = { viewModel.createScenario(name, hires, otCut, if (context.canViewLaborCost) salaryPct else "0") },
            modifier = Modifier.fillMaxWidth(),
            testTag = "wf_run_scenario_btn",
          )
        }
      }
    } else {
      item {
        NexCard(contentPadding = PaddingValues(12.dp)) {
          Text("Izin workforce.scenario.manage diperlukan untuk membuat simulasi baru.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
        }
      }
    }

    items(bundle?.scenarios.orEmpty(), key = { it.scenarioId }) { sc ->
      NexCard(modifier = Modifier.fillMaxWidth().testTag("wf_sc_card_${sc.scenarioId}"), borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(sc.scenarioName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          NexStatusBadge("SIMULASI", NexBadgeStyle.Info)
        }
        Text("Headcount: ${sc.baselineHeadcount} → ${sc.projectedHeadcount} (+${sc.headcountDelta}) • Lembur: ${sc.baselineOvertimeHours}j → ${sc.projectedOvertimeHours}j", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        if (sc.projectedMonthlyCostIdr != null && sc.costDeltaIdr != null) {
          Text("Estimasi Biaya: ${PayrollCalculationEngine.formatRupiah(sc.projectedMonthlyCostIdr)} (Δ ${PayrollCalculationEngine.formatRupiah(sc.costDeltaIdr)})", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
        }
        Text(sc.expectedOutcomeNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }
  }
}

@Composable
private fun CostSkillsTab(bundle: WorkforceBundle?, context: WorkforceContext) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("wf_cost_skills_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (context.canViewLaborCost && bundle?.laborCost != null) {
      val lc = bundle.laborCost
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Biaya Tenaga Kerja Agregat", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(if (lc.isActualFinalized) "Aktual Final" else "Snapshot Pending", if (lc.isActualFinalized) NexBadgeStyle.Success else NexBadgeStyle.Warning)
          }
          Text("Total Biaya Pemberi Kerja: ${PayrollCalculationEngine.formatRupiah(lc.totalEmployerCostIdr)}", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
          Text("Gaji Bruto: ${PayrollCalculationEngine.formatRupiah(lc.grossPayrollCostIdr)} • BPJS Perusahaan: ${PayrollCalculationEngine.formatRupiah(lc.employerBpjsCostIdr)} • Lembur: ${PayrollCalculationEngine.formatRupiah(lc.overtimeCostIdr)}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          Text("Cost/FTE: ${lc.costPerFteIdr?.let(PayrollCalculationEngine::formatRupiah) ?: "-"} • Anggaran: ${lc.budgetAmountIdr?.let(PayrollCalculationEngine::formatRupiah) ?: "-"} • Selisih: ${lc.varianceVsBudgetIdr?.let(PayrollCalculationEngine::formatRupiah) ?: "-"}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          Text("Ref Snapshot: ${lc.snapshotRef} (terpisah dari gaji individu)", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
    } else {
      item {
        NexCard(contentPadding = PaddingValues(12.dp)) {
          Text("Ringkasan biaya tenaga kerja tidak ditampilkan karena izin agregat biaya belum diberikan.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
        }
      }
    }

    if (bundle?.skillGaps.orEmpty().isNotEmpty()) {
      item { Text("Kesenjangan Kompetensi & Sertifikasi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary) }
      items(bundle!!.skillGaps, key = { it.skillCode }) { sg ->
        NexCard(contentPadding = PaddingValues(12.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${sg.skillName} (Level ${sg.requiredLevel})", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(if (sg.gapHeadcount > 0) "Gap ${sg.gapHeadcount}" else "Terpenuhi", if (sg.gapHeadcount > 0) NexBadgeStyle.Warning else NexBadgeStyle.Success)
          }
          Text("Memenuhi: ${sg.recordedMeetingCount}/${sg.requiredHeadcount} • Sertifikat: ${sg.verifiedCertCount} • Penilaian Atasan: ${sg.managerAssessedCount} • Mandiri: ${sg.selfAssessedCount}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          if (sg.expiringCertificationsCount > 0) {
            Text("Peringatan: ${sg.expiringCertificationsCount} sertifikasi akan kedaluwarsa ≤ 90 hari.", style = MaterialTheme.typography.labelSmall, color = NexColors.Error)
          }
        }
      }
    }
  }
}

@Composable
private fun RecommendationsTab(bundle: WorkforceBundle?) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("wf_recs_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
        Text("Rekomendasi Bersifat Penasihat (Advisory Only)", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("Sistem tidak pernah merekrut, memberhentikan, mengubah gaji, atau menyetujui anggaran secara otomatis. Persetujuan manusia wajib.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
    items(bundle?.recommendations.orEmpty(), key = { it.id }) { rec ->
      NexCard(contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(rec.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge(rec.priority.label, if (rec.priority == RecommendationPriority.HIGH) NexBadgeStyle.Error else NexBadgeStyle.Warning)
        }
        Text("Bukti: ${rec.evidence}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Saran: ${rec.suggestedAction} (Penanggung jawab: ${rec.responsibleRole})", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
        Text("Batasan: ${rec.confidenceAndLimitations}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }
  }
}
