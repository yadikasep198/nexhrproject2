package com.example.feature.intelligence.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.intelligence.IntelligenceDashboardSnapshot
import java.util.Locale

@Composable
fun IntelligenceOverviewTab(snapshot: IntelligenceDashboardSnapshot) {
  var distDim by remember { mutableStateOf("DEPT") }
  val ov = snapshot.overview
  val mv = snapshot.movements
  val att = snapshot.attendance

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("intelligence_overview_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    if (ov.privacySuppressed || mv.privacySuppressed) {
      item {
        NexCard {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NexStatusBadge(
              text = "Proteksi Anonimitas (<${snapshot.smallGroupMinSize} karyawan)",
              style = NexBadgeStyle.Warning,
            )
            Text(
              "Beberapa angka agregat keluar, turnover, dan retensi disembunyikan karena ukuran kelompok kurang dari ${snapshot.smallGroupMinSize} karyawan aktif.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
          }
        }
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Medium)) {
        IntelligenceKpiTile(
          label = "Karyawan Aktif",
          value = "${ov.totalActive}",
          subtitle = "Awal periode: ${ov.openingHeadcount}",
          modifier = Modifier.weight(1f),
        )
        IntelligenceKpiTile(
          label = "Karyawan Baru",
          value = "+${ov.newHires}",
          subtitle = "Keluar: ${ov.exitsTotal?.toString() ?: "Disembunyikan"}",
          accentColor = NexColors.Secondary,
          modifier = Modifier.weight(1f),
        )
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NexSpacing.Medium)) {
        IntelligenceKpiTile(
          label = "Pertumbuhan Bersih",
          value = if (ov.netGrowth >= 0) "+${ov.netGrowth}" else "${ov.netGrowth}",
          subtitle = ov.netGrowthPct?.let { String.format(Locale.US, "%.1f%% dari awal", it) } ?: "Periode berjalan",
          accentColor = if (ov.netGrowth >= 0) NexColors.Primary else NexColors.Warning,
          modifier = Modifier.weight(1f),
        )
        IntelligenceKpiTile(
          label = "Rasio Kehadiran",
          value = formatPct(att.attendanceRatePct),
          subtitle = "Tepat waktu: ${formatPct(att.punctualityRatePct)}",
          accentColor = NexColors.Primary,
          modifier = Modifier.weight(1f),
        )
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Distribusi Organisasi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            listOf(
              "DEPT" to "Departemen",
              "BRANCH" to "Cabang",
              "TYPE" to "Tipe Kerja",
              "LEVEL" to "Level Jabatan",
              "DIV" to "Divisi",
            ).forEach { (key, title) ->
              FilterChip(
                selected = distDim == key,
                onClick = { distDim = key },
                label = { Text(title) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
          val slices = when (distDim) {
            "BRANCH" -> ov.byBranch
            "TYPE" -> ov.byEmploymentType
            "LEVEL" -> ov.byJobLevel
            "DIV" -> ov.byDivision
            else -> ov.byDepartment
          }.map { it.label to it.count.toDouble() }
          IntelligenceHorizontalBars(items = slices)
        }
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Pergerakan & Retensi Tenaga Kerja", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          IntelligenceMetricRow("Turnover Total", formatPct(mv.turnoverRatePct, mv.privacySuppressed))
          IntelligenceMetricRow("Turnover Sukarela (Resign)", formatPct(mv.voluntaryTurnoverPct, mv.privacySuppressed))
          IntelligenceMetricRow("Turnover Tidak Sukarela", formatPct(mv.involuntaryTurnoverPct, mv.privacySuppressed))
          IntelligenceMetricRow("Retensi Tenaga Kerja", formatPct(mv.retentionRatePct, mv.privacySuppressed), NexColors.Primary)
          IntelligenceMetricRow("Retensi Karyawan Baru (>=90 hari)", formatPct(mv.newHireRetentionPct, mv.privacySuppressed))
          IntelligenceMetricRow("Mobilitas Internal / Promosi", "${mv.internalMobilityCount} mutasi • ${mv.promotionCount} promosi")
          IntelligenceMetricRow("Rata-Rata Masa Kerja", String.format(Locale.US, "%.1f bulan", mv.avgTenureMonths))
          Text(
            "Definisi: Turnover = Total Keluar / Rata-rata Headcount x 100%; Retensi = (Headcount Awal - Keluar) / Awal x 100%.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Tren Bulanan Tenaga Kerja", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          IntelligenceMonthlyTrendChart(points = mv.monthlyTrends)
        }
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Kehadiran, Lembur, Cuti & Jadwal", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          IntelligenceMetricRow("Tingkat Keterlambatan", formatPct(att.lateRatePct))
          IntelligenceMetricRow("Tingkat Ketidakhadiran", formatPct(att.absenceRatePct))
          IntelligenceMetricRow(
            "Lembur Terverifikasi",
            String.format(Locale.US, "%.1f jam (%.1f jam/org)", att.overtimeHoursTotal, att.overtimeHoursPerEmployee),
          )
          IntelligenceMetricRow("Utilisasi Hak Cuti", formatPct(att.leaveUtilizationPct))
          IntelligenceMetricRow("Cakupan Jadwal Terbit", formatPct(att.scheduleCoveragePct))
          if (att.departmentComparison.isNotEmpty()) {
            Text(
              "Perbandingan Kehadiran per Departemen",
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
              color = NexColors.TextPrimary,
            )
            IntelligenceHorizontalBars(
              items = att.departmentComparison.map { it.label to it.attendanceRatePct },
              valueFormatter = { v -> String.format(Locale.US, "%.1f%%", v) },
              accentColor = NexColors.Secondary,
            )
          }
        }
      }
    }
  }
}

@Composable
fun IntelligenceTalentTab(snapshot: IntelligenceDashboardSnapshot) {
  val pf = snapshot.performance
  val tl = snapshot.talent

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("intelligence_talent_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Intelijen Kinerja & KPI", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            NexStatusBadge(text = "Hanya Konsultatif", style = NexBadgeStyle.Info)
          }
          IntelligenceMetricRow("Siklus Penilaian Aktif", "${pf.activeCyclesCount} siklus")
          IntelligenceMetricRow("Penilaian Selesai / Disetujui", "${pf.ratedCount} dinilai (${pf.approvedRatingsCount} disetujui)")
          IntelligenceMetricRow("Tingkat Penyelesaian", formatPct(pf.completionRatePct))
          IntelligenceMetricRow(
            "Rata-Rata Skor Akhir",
            pf.avgFinalScore?.let { String.format(Locale.US, "%.2f", it) } ?: "Disembunyikan / Belum cukup",
          )
          IntelligenceMetricRow("Penugasan KPI Aktif", "${pf.kpiAssignmentsCount}")
          IntelligenceMetricRow("PIP Aktif", pf.activePipCount?.toString() ?: "Disembunyikan (<${snapshot.smallGroupMinSize})")
          if (pf.ratingDistribution.isNotEmpty()) {
            IntelligenceHorizontalBars(
              items = pf.ratingDistribution.map { it.label to it.count.toDouble() },
              accentColor = NexColors.Primary,
            )
          }
        }
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Pembelajaran & Sertifikasi (L&D)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          IntelligenceMetricRow("Peserta Pelatihan", "${tl.lndEnrollmentsTotal} pendaftaran (${tl.lndCompletedTotal} selesai)")
          IntelligenceMetricRow("Tingkat Penyelesaian Pelatihan", formatPct(tl.lndCompletionRatePct), NexColors.Primary)
          IntelligenceMetricRow("Sertifikasi Terverifikasi", "${tl.certificationsVerified}")
          IntelligenceMetricRow(
            "Kedaluwarsa <= 30 Hari",
            "${tl.certificationsExpiring30d}",
            valueColor = if (tl.certificationsExpiring30d > 0) NexColors.Warning else NexColors.TextPrimary,
          )
        }
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Karier, Mobilitas & Suksesi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          IntelligenceMetricRow("Progres Karier Aktif", "${tl.careerActiveProgressions}")
          IntelligenceMetricRow("Lamaran Mobilitas Internal", "${tl.internalMobilityApplications}")
          IntelligenceMetricRow("Rencana Suksesi Disetujui", "${tl.successionApprovedPlans}")
          IntelligenceMetricRow("Kandidat Suksesi Siap", "${tl.successionReadyCandidates}", NexColors.Primary)
        }
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Engagement & Relasi Kerja (Anonim)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (tl.engagementPrivacySuppressed || tl.erPrivacySuppressed) {
              NexStatusBadge(text = "K-Anonymity Aktif", style = NexBadgeStyle.Warning)
            }
          }
          IntelligenceMetricRow("Responden Survei Engagement", "${tl.engagementRespondents}")
          IntelligenceMetricRow(
            "Skor Engagement Rata-Rata",
            if (tl.engagementPrivacySuppressed) "Disembunyikan (<${snapshot.smallGroupMinSize})"
            else tl.engagementScoreAvg?.let { String.format(Locale.US, "%.1f / 100", it) } ?: "Belum ada survei teragregasi",
          )
          IntelligenceMetricRow(
            "Skor eNPS",
            if (tl.engagementPrivacySuppressed) "Disembunyikan"
            else tl.enpsScore?.let { String.format(Locale.US, "%.1f", it) } ?: "Belum tersedia",
          )
          IntelligenceMetricRow(
            "Kasus Hubungan Kerja (Agregat)",
            if (tl.erPrivacySuppressed) "Dibatasi / <${snapshot.smallGroupMinSize} kasus"
            else "${tl.erCasesOpen ?: 0} terbuka dari ${tl.erCasesTotal ?: 0} total",
          )
        }
      }
    }

    item {
      NexCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Tata Kelola & Kepatuhan HR", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          IntelligenceMetricRow(
            "Skor Kepatuhan Regulasi",
            formatPct(tl.complianceScorePct),
            valueColor = if ((tl.complianceScorePct ?: 100.0) < snapshot.settings.complianceRiskPctThreshold) NexColors.Error else NexColors.Primary,
          )
          IntelligenceMetricRow(
            "Kewajiban Terlambat / Non-Patuh",
            "${tl.complianceOverdueCount}",
            valueColor = if (tl.complianceOverdueCount > 0) NexColors.Error else NexColors.TextPrimary,
          )
          IntelligenceMetricRow("CAPA Audit Terbuka", "${tl.complianceOpenCapaCount}")
        }
      }
    }
  }
}
