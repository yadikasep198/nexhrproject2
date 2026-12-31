package com.example.feature.analytics.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.analytics.AnalyticsBootstrapSnapshot
import com.example.feature.analytics.AnalyticsDashboardSnapshot
import com.example.feature.analytics.AnalyticsFilter
import com.example.feature.analytics.AnalyticsRoleGuard
import com.example.feature.analytics.ExportArtifact
import com.example.feature.analytics.ExportFormat
import com.example.feature.analytics.LabeledCount
import com.example.feature.analytics.ReportCategory
import com.example.feature.analytics.ReportDefinition
import com.example.feature.analytics.ReportExecutionResult
import com.example.feature.attendance.core.AttendanceActorContext

@Composable
internal fun MetricKpiCard(
  title: String,
  primaryValue: String,
  subtitle: String,
  badgeText: String? = null,
  badgeStyle: NexBadgeStyle = NexBadgeStyle.Info,
  testTag: String? = null,
) {
  NexCard(
    modifier = Modifier.fillMaxWidth().let { if (testTag != null) it.testTag(testTag) else it },
    contentPadding = PaddingValues(12.dp),
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (badgeText != null) NexStatusBadge(text = badgeText, style = badgeStyle)
      }
      Text(primaryValue, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = NexColors.PrimaryDark)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
    }
  }
}

@Composable
internal fun OverviewAnalyticsTab(snapshot: AnalyticsDashboardSnapshot) {
  val ov = snapshot.overview
  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag("wfa_tab_overview"),
  ) {
    if (!snapshot.hasLoaded) {
      item { NexEmptyState(title = "Menunggu Sinkronisasi", message = "Data workforce overview ditarik langsung dari Supabase PostgreSQL.") }
      return@LazyColumn
    }
    item {
      MetricKpiCard(
        title = "Total Tenaga Kerja (${snapshot.periodStart} s/d ${snapshot.periodEnd})",
        primaryValue = "${ov.activeEmployees} Aktif / ${ov.totalWorkforce} Total",
        subtitle = "Non-aktif/Keluar: ${ov.inactiveEmployees} • Opening: ${ov.openingHeadcount} • Closing: ${ov.closingHeadcount} • Tersedia: ${ov.availableWorkforce}",
        badgeText = "${snapshot.scopeLevel} • ${snapshot.timezoneId}",
        testTag = "wfa_overview_headcount_card",
      )
    }
    item {
      val turnText = if (ov.turnoverSuppressedForPrivacy || ov.turnoverRatePct == null) {
        "Disembunyikan (Privasi Grup Kecil)"
      } else {
        "${ov.turnoverRatePct}%"
      }
      val growthText = ov.workforceGrowthPct?.let { "$it%" } ?: "N/A (Opening = 0)"
      MetricKpiCard(
        title = "Dinamika, Utilisasi & Kapasitas",
        primaryValue = "Utilisasi ${ov.utilizationPct}% • Turnover $turnText",
        subtitle = "Rekrutmen Baru: ${ov.newHires} • Growth: $growthText • Shortage: ${ov.shortageHeadcount} • Surplus: ${ov.surplusHeadcount}",
        badgeText = if (ov.shortageHeadcount > 0) "Shortage Terdeteksi" else "Seimbang",
        badgeStyle = if (ov.shortageHeadcount > 0) NexBadgeStyle.Warning else NexBadgeStyle.Success,
      )
    }
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Distribusi Karyawan Aktif per Departemen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          AnalyticsHorizontalBarChart(items = snapshot.distributionByDepartment, unitLabel = "org")
        }
      }
    }
    if (snapshot.formulas.isNotEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Transparansi Rumus & Sumber Data", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            snapshot.formulas.forEach { f ->
              Text("• ${f.metric}: ${f.formula} (${f.source})", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun AttendanceAnalyticsTab(snapshot: AnalyticsDashboardSnapshot) {
  val att = snapshot.attendance
  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag("wfa_tab_attendance"),
  ) {
    item {
      val rateStr = att.attendanceRatePct?.let { "$it%" } ?: "N/A (0 hari kerja)"
      val lateStr = att.lateRatePct?.let { "$it%" } ?: "N/A"
      MetricKpiCard(
        title = "Tingkat Kehadiran & Keterlambatan",
        primaryValue = "Hadir $rateStr • Terlambat $lateStr",
        subtitle = "Workday Records: ${att.totalWorkdayRecords} • Hadir: ${att.presentCount} • Telat: ${att.lateCount} • Pulang Cepat: ${att.earlyDepartureCount} • Absen: ${att.absentCount}",
        badgeText = "Lembur Disetujui ${att.approvedOvertimeHours} jam (${att.approvedOvertimeRequests} req)",
        badgeStyle = NexBadgeStyle.Info,
      )
    }
    item {
      MetricKpiCard(
        title = "Anomali Check-in/Out & Pemisahan Hari Non-Kerja",
        primaryValue = "Missed In: ${att.missedCheckInCount} • Missed Out: ${att.missedCheckOutCount}",
        subtitle = "Dipisahkan dari hari absen: Cuti (${att.onLeaveDays} hari) • Libur (${att.holidayDays} hari) • Hari Istirahat (${att.restDays} hari)",
        badgeText = "Data Aktual",
        badgeStyle = NexBadgeStyle.Neutral,
      )
    }
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Tren Kehadiran Harian", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          AnalyticsTrendLineChart(points = att.trends)
        }
      }
    }
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Komposisi Status Kerja", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          AnalyticsDonutChart(
            segments = listOf(
              "Hadir Tepat" to (att.presentCount - att.lateCount).coerceAtLeast(0),
              "Terlambat" to att.lateCount,
              "Absen" to att.absentCount,
              "Cuti/Libur" to (att.onLeaveDays + att.holidayDays),
            ),
          )
        }
      }
    }
    if (att.byDepartment.isNotEmpty()) {
      item { Text("Kehadiran per Departemen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
      items(att.byDepartment) { d ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(d.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text("${d.ratePct?.let { "$it%" } ?: "N/A"} (${d.attended}/${d.scheduledWorkdays}) • Telat ${d.lateCount}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          }
        }
      }
    }
  }
}

@Composable
internal fun LeaveAnalyticsTab(snapshot: AnalyticsDashboardSnapshot) {
  val lv = snapshot.leave
  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag("wfa_tab_leave"),
  ) {
    item {
      MetricKpiCard(
        title = "Pengajuan Cuti & Status Approval",
        primaryValue = "${lv.approvedCount} Disetujui (${lv.approvedUnits} unit)",
        subtitle = "Total Req: ${lv.totalRequests} • Pending: ${lv.pendingCount} (${lv.pendingUnitsNotConsumed} unit belum mengurangi saldo) • Ditolak: ${lv.rejectedCount} • Dibatalkan: ${lv.cancelledCount}",
        badgeText = if (lv.medicalMasked) "Detail Medis Dimasking" else "Akses Medis Sah",
        badgeStyle = if (lv.medicalMasked) NexBadgeStyle.Warning else NexBadgeStyle.Success,
      )
    }
    item {
      MetricKpiCard(
        title = "Utilisasi Saldo Cuti (Ledger Final)",
        primaryValue = lv.utilizationPct?.let { "$it%" } ?: "N/A",
        subtitle = "Kredit Saldo: ${lv.ledgerTotalCredited} • Terpakai Final: ${lv.ledgerTotalConsumed} • Reserved Pending: ${lv.ledgerNetReserved}",
        badgeText = "leave_transactions",
        badgeStyle = NexBadgeStyle.Info,
      )
    }
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Cuti Disetujui per Jenis", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          AnalyticsHorizontalBarChart(
            items = lv.byType.map { LabeledCount(it.label, it.approvedUnits.toInt()) },
            unitLabel = "unit",
          )
        }
      }
    }
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Cuti Disetujui per Departemen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          AnalyticsHorizontalBarChart(
            items = lv.byDepartment.map { LabeledCount(it.label, it.approvedCount) },
            unitLabel = "req",
          )
        }
      }
    }
  }
}

@Composable
internal fun SchedulingAndPlanningTab(snapshot: AnalyticsDashboardSnapshot, isPlanning: Boolean) {
  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag(if (isPlanning) "wfa_tab_planning" else "wfa_tab_scheduling"),
  ) {
    if (!isPlanning) {
      val sc = snapshot.scheduling
      item {
        MetricKpiCard(
          title = "Status Penjadwalan (Draft vs Published)",
          primaryValue = "${sc.publishedAssignments} Published",
          subtitle = "Draft: ${sc.draftAssignments} • Menunggu Approval: ${sc.pendingApprovalAssignments} • Dibatalkan: ${sc.cancelledAssignments} • Libur Periode: ${sc.holidayCountInPeriod}",
          badgeText = sc.plannedVsActualRatioPct?.let { "Rasio Aktual $it%" } ?: "Rasio N/A",
          badgeStyle = if (sc.blockingConflicts > 0) NexBadgeStyle.Error else NexBadgeStyle.Success,
        )
      }
      item {
        MetricKpiCard(
          title = "Konflik Jadwal & Dampak Libur",
          primaryValue = "${sc.openConflicts} Konflik Terbuka (${sc.blockingConflicts} Blocking)",
          subtitle = "Hanya jadwal berstatus PUBLISHED yang dihitung terhadap rasio pelaksanaan aktual.",
          badgeText = if (sc.openConflicts > 0) "Perlu Resolusi" else "Bersih",
          badgeStyle = if (sc.openConflicts > 0) NexBadgeStyle.Warning else NexBadgeStyle.Success,
        )
      }
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Distribusi Shift Published", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            AnalyticsHorizontalBarChart(items = sc.shiftDistribution, unitLabel = "jadwal")
          }
        }
      }
    } else {
      val pl = snapshot.planning
      item {
        MetricKpiCard(
          title = "Perbandingan Kebutuhan vs Kapasitas Aktual",
          primaryValue = "Butuh ${pl.requiredHeadcount} vs Tersedia ${pl.availableHeadcount}",
          subtitle = "Terjadwal: ${pl.assignedHeadcount} • Aktif Aktual: ${pl.actualActiveHeadcount} • Net Gap: ${pl.headcountGap} • Utilisasi: ${pl.avgUtilizationPct}%",
          badgeText = "Skenario Aktif: ${pl.activeScenariosCount}",
          badgeStyle = if (pl.shortageCount > 0) NexBadgeStyle.Warning else NexBadgeStyle.Success,
        )
      }
      pl.latestForecast?.let { fc ->
        item {
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Proyeksi Statistik (${fc.horizonMonths} bln)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                NexStatusBadge(text = "Estimasi Statistik (Bukan Aktual)", style = NexBadgeStyle.Info)
              }
              Text("Status: ${fc.status} • Confidence: ${fc.confidenceLevel} • Kelengkapan Data: ${fc.dataCompletenessPct}%", style = MaterialTheme.typography.bodySmall)
              fc.predictedHeadcount?.let { Text("Prediksi Headcount: $it org (${fc.method})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium) }
              Text(fc.missingDataNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
          }
        }
      }
      if (pl.gapByDepartment.isEmpty()) {
        item { NexEmptyState(title = "Belum Ada Gap Departemen", message = "Jalankan perhitungan kapasitas di modul Perencanaan SDM untuk melihat rincian gap departemen.") }
      } else {
        items(pl.gapByDepartment) { row ->
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${row.label} (${row.availableHeadcount}/${row.requiredHeadcount})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
              Text("Gap ${row.headcountGap} • ${row.classification}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun MovementsAndRetentionTab(snapshot: AnalyticsDashboardSnapshot, isRetention: Boolean) {
  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag(if (isRetention) "wfa_tab_retention" else "wfa_tab_movements"),
  ) {
    if (!isRetention) {
      val mv = snapshot.movements
      item {
        MetricKpiCard(
          title = "Pergerakan Karyawan (Periode Terpilih)",
          primaryValue = "Baru: ${mv.newHires} • Promosi: ${mv.promotions} • Demosi: ${mv.demotions}",
          subtitle = "Mutasi Dept: ${mv.departmentTransfers} • Mutasi Cabang: ${mv.branchTransfers} • Ubah Posisi: ${mv.positionChanges} • Ubah Status: ${mv.statusChanges}",
          badgeText = if (mv.privacySuppressed) "Resign/PHK Disembunyikan" else "Akses Sensitif",
          badgeStyle = if (mv.privacySuppressed) NexBadgeStyle.Warning else NexBadgeStyle.Info,
        )
      }
      if (!mv.privacySuppressed && (mv.resignations != null || mv.terminations != null)) {
        item {
          MetricKpiCard(
            title = "Pengunduran Diri & Terminasi",
            primaryValue = "Resign: ${mv.resignations ?: 0} • Terminasi: ${mv.terminations ?: 0}",
            subtitle = "Data sensitif hanya terlihat oleh role yang berwenang dan memenuhi ambang grup minimum.",
            badgeText = "Terlindungi RBAC",
          )
        }
      }
    } else {
      val rt = snapshot.retention
      item {
        val turn = if (rt.privacySuppressed || rt.turnoverRatePct == null) "Disembunyikan (< ${rt.smallGroupMinSize} org)" else "${rt.turnoverRatePct}%"
        val ret = if (rt.privacySuppressed || rt.retentionRatePct == null) "Disembunyikan" else "${rt.retentionRatePct}%"
        val nhRet = rt.newHireRetentionRatePct?.let { "$it%" } ?: "N/A"
        MetricKpiCard(
          title = "Metrik Retensi & Turnover",
          primaryValue = "Turnover $turn • Retensi $ret",
          subtitle = "Retensi Karyawan Baru (${rt.newHireRetentionWindowDays}h): $nhRet • Denominator Rata-rata: ${rt.denominatorAvgHeadcount} (Opening ${rt.openingHeadcount}, Closing ${rt.closingHeadcount})",
          badgeText = if (rt.privacySuppressed) "Small-Group Masking" else "Voluntary ${rt.voluntarySeparations ?: 0} / Invol ${rt.involuntarySeparations ?: 0}",
          badgeStyle = if (rt.privacySuppressed) NexBadgeStyle.Warning else NexBadgeStyle.Success,
        )
      }
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Metodologi Perhitungan Resmi", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(rt.formulaNote, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
      }
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Distribusi Masa Kerja (Tenure)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            AnalyticsHorizontalBarChart(items = rt.tenureDistribution, unitLabel = "org")
          }
        }
      }
    }
  }
}

@Composable
internal fun ReportBuilderTab(
  actor: AttendanceActorContext,
  dashboard: AnalyticsDashboardSnapshot,
  bootstrap: AnalyticsBootstrapSnapshot,
  reportResult: ReportExecutionResult?,
  lastExport: ExportArtifact?,
  onRunReport: (ReportCategory, List<String>, String?) -> Unit,
  onSaveDefinition: (code: String, title: String, category: ReportCategory, fields: List<String>, isShared: Boolean) -> Unit,
  onExportReport: (ReportExecutionResult, ExportFormat) -> Unit,
) {
  val allowedCategories = remember(actor.role, dashboard.permissions.canViewSensitive) {
    AnalyticsRoleGuard.allowedCategories(actor, dashboard.permissions.canViewSensitive)
  }
  var selectedCategory by remember(allowedCategories) { mutableStateOf(allowedCategories.firstOrNull() ?: ReportCategory.WORKFORCE) }
  var selectedFields by remember(selectedCategory) { mutableStateOf(selectedCategory.allowedFields.take(6)) }
  var activeDefId by remember { mutableStateOf<String?>(null) }
  var showSaveDialog by remember { mutableStateOf(false) }

  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag("wfa_tab_builder"),
  ) {
    if (bootstrap.reportDefinitions.isNotEmpty()) {
      item {
        Text("Konfigurasi Tersimpan", style = MaterialTheme.typography.labelMedium, color = NexColors.TextSecondary)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          bootstrap.reportDefinitions.forEach { def: ReportDefinition ->
            FilterChip(
              selected = activeDefId == def.id,
              onClick = {
                activeDefId = def.id
                if (def.category in allowedCategories) {
                  selectedCategory = def.category
                  selectedFields = def.selectedFields.filter { it in def.category.allowedFields }.ifEmpty { def.category.allowedFields.take(5) }
                  onRunReport(def.category, selectedFields, def.id)
                }
              },
              label = { Text(def.title) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
        }
      }
    }
    item {
      Text("1. Pilih Kategori Data (RBAC & Allowlist Terverifikasi)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
      Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        allowedCategories.forEach { cat ->
          FilterChip(
            selected = selectedCategory == cat,
            onClick = {
              activeDefId = null
              selectedCategory = cat
              selectedFields = cat.allowedFields.take(6)
            },
            label = { Text(cat.label) },
            modifier = Modifier.heightIn(min = 48.dp).testTag("wfa_cat_${cat.name}"),
          )
        }
      }
    }
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("2. Pilih Kolom Laporan", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          selectedCategory.allowedFields.forEach { field ->
            val checked = field in selectedFields
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable {
                  selectedFields = if (checked && selectedFields.size > 1) {
                    selectedFields - field
                  } else if (!checked) {
                    selectedFields + field
                  } else selectedFields
                },
            ) {
              Checkbox(
                checked = checked,
                onCheckedChange = { isChecked ->
                  selectedFields = if (!isChecked && selectedFields.size > 1) selectedFields - field else if (isChecked) (selectedFields + field).distinct() else selectedFields
                },
              )
              Text(field, style = MaterialTheme.typography.bodySmall)
            }
          }
        }
      }
    }
    item {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
          onClick = { onRunReport(selectedCategory, selectedFields, activeDefId) },
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("wfa_run_report_btn"),
        ) { Text("Jalankan Laporan") }
        OutlinedButton(
          onClick = { showSaveDialog = true },
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("wfa_save_def_btn"),
        ) { Text("Simpan Konfigurasi") }
      }
    }
    if (reportResult != null) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("Hasil: ${reportResult.category.label} (${reportResult.rowCount} baris)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
              NexStatusBadge(text = "${reportResult.durationMs} ms", style = NexBadgeStyle.Info)
            }
            if (reportResult.medicalMasked) {
              Text("Jenis cuti medis dimasking otomatis oleh server.", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
              ExportFormat.entries.forEach { fmt ->
                OutlinedButton(
                  onClick = { onExportReport(reportResult, fmt) },
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("wfa_export_${fmt.name}_btn"),
                ) { Text(fmt.name) }
              }
            }
            lastExport?.let { art ->
              Text(
                "Ekspor siap: ${art.fileName} (${art.fileSizeBytes} B) • SHA-256: ${art.sha256Hex.take(16)}...",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.PrimaryDark,
              )
            }
          }
        }
      }
      if (reportResult.rows.isEmpty()) {
        item { NexEmptyState(title = "0 Baris Ditemukan", message = "Tidak ada record Supabase yang cocok dengan filter dan scope akses Anda.") }
      } else {
        items(reportResult.rows.take(50)) { row ->
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              reportResult.columns.forEach { col ->
                Text("$col: ${row[col] ?: "-"}", style = MaterialTheme.typography.bodySmall)
              }
            }
          }
        }
      }
    }
  }

  if (showSaveDialog) {
    SaveReportDefinitionDialog(
      category = selectedCategory,
      selectedFields = selectedFields,
      startDate = dashboard.periodStart,
      endDate = dashboard.periodEnd,
      onDismiss = { showSaveDialog = false },
      onSave = { code, title, isShared ->
        showSaveDialog = false
        onSaveDefinition(code, title, selectedCategory, selectedFields, isShared)
      },
    )
  }
}

@Composable
internal fun HistoryAndExportsTab(bootstrap: AnalyticsBootstrapSnapshot) {
  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag("wfa_tab_history"),
  ) {
    item { Text("Riwayat Eksekusi Laporan (${bootstrap.reportRuns.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
    if (bootstrap.reportRuns.isEmpty()) {
      item { NexEmptyState(title = "Belum Ada Riwayat", message = "Jalankan laporan di tab Report Builder untuk mencatat riwayat eksekusi di Supabase.") }
    } else {
      items(bootstrap.reportRuns, key = { it.id }) { run ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(modifier = Modifier.weight(1f)) {
              Text("${run.category} • ${run.rowCount} baris", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
              Text("${run.executedAt} • ${run.durationMs} ms", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
            NexStatusBadge(text = run.status, style = NexBadgeStyle.Success)
          }
        }
      }
    }
    item { Spacer(Modifier.height(8.dp)); Text("Export Center (${bootstrap.exports.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
    if (bootstrap.exports.isEmpty()) {
      item { Text("Belum ada file ekspor tercatat.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary) }
    } else {
      items(bootstrap.exports, key = { it.id }) { exp ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${exp.exportFormat} • ${exp.fileName}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
              NexStatusBadge(text = exp.status, style = NexBadgeStyle.Info)
            }
            Text("${exp.category} • ${exp.rowCount} baris • ${exp.fileSizeBytes} B • ${exp.exportedAt}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            exp.sha256Checksum?.let { Text("SHA-256: ${it.take(24)}...", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark) }
          }
        }
      }
    }
  }
}

@Composable
internal fun InsightsTab(
  dashboard: AnalyticsDashboardSnapshot,
  bootstrap: AnalyticsBootstrapSnapshot,
  onEvaluateInsights: () -> Unit,
) {
  val itemsList = dashboard.insights.ifEmpty { bootstrap.insights }
  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag("wfa_tab_insights"),
  ) {
    item {
      Button(
        onClick = onEvaluateInsights,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wfa_evaluate_insights_btn"),
      ) { Text("Evaluasi Insight Berbasis Data Supabase") }
    }
    if (itemsList.isEmpty()) {
      item {
        NexEmptyState(
          title = "Tidak Ada Alert Aktif",
          message = "Semua metrik berada dalam threshold perusahaan, atau jalankan Evaluasi Insight untuk memeriksa periode aktif.",
        )
      }
    } else {
      items(itemsList, key = { it.id }) { ins ->
        val style = when (ins.severity.uppercase()) {
          "CRITICAL" -> NexBadgeStyle.Error
          "WARNING" -> NexBadgeStyle.Warning
          else -> NexBadgeStyle.Info
        }
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(ins.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
              NexStatusBadge(text = "${ins.severity} • ${ins.sourceModule}", style = style)
            }
            Text(ins.explanation, style = MaterialTheme.typography.bodySmall)
            Text(
              "Aktual: ${ins.metricValue}${ins.unit} (Threshold: ${ins.thresholdValue}${ins.unit}) • Periode: ${ins.periodStart} s/d ${ins.periodEnd} • Sumber: ${ins.dataSource}",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextSecondary,
            )
          }
        }
      }
    }
  }
}
