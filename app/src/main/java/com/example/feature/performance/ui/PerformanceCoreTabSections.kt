package com.example.feature.performance.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.example.feature.performance.CycleOperation
import com.example.feature.performance.PerformanceGoal
import com.example.feature.performance.PerformanceHubSnapshot
import com.example.feature.performance.PerformanceKpiAssignment

@Composable
internal fun PerformanceOverviewAndAnalyticsTab(snapshot: PerformanceHubSnapshot) {
  val an = snapshot.analytics
  val activeCycle = snapshot.cycles.firstOrNull { it.id == snapshot.activeCycleId } ?: snapshot.cycles.firstOrNull()
  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag("perf_tab_overview"),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(activeCycle?.title ?: "Belum Ada Siklus Aktif", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            NexStatusBadge(
              text = activeCycle?.status ?: "KOSONG",
              style = if (activeCycle?.status == "ACTIVE") NexBadgeStyle.Success else NexBadgeStyle.Neutral,
            )
          }
          Text(
            text = activeCycle?.let { "${it.cycleCode} • ${it.periodStart} s/d ${it.periodEnd} • Skala ${it.scoringScaleMax}" }
              ?: "Silakan buat dan aktifkan siklus penilaian kinerja di tab Siklus.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }
    item {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        NexCard(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
          Text("KPI Aktif", style = MaterialTheme.typography.labelMedium, color = NexColors.TextSecondary)
          Text("${an.totalKpis}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = NexColors.PrimaryDark)
          Text("${snapshot.kpiAssignments.size} penugasan", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        }
        NexCard(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
          Text("Goal Selesai", style = MaterialTheme.typography.labelMedium, color = NexColors.TextSecondary)
          Text("${an.completedGoals} / ${an.totalGoals}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = NexColors.PrimaryDark)
          Text("SMART & Terukur", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        }
      }
    }
    item {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        NexCard(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
          Text("Self / Manager", style = MaterialTheme.typography.labelMedium, color = NexColors.TextSecondary)
          Text("${an.selfSubmittedCount} / ${an.managerSubmittedCount}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = NexColors.PrimaryDark)
          Text("Terkirim di siklus", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        }
        NexCard(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
          Text("Rata-rata Skor Akhir", style = MaterialTheme.typography.labelMedium, color = NexColors.TextSecondary)
          Text(an.avgFinalScore?.let { String.format("%.2f", it) } ?: "—", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = NexColors.PrimaryDark)
          Text("PIP Aktif: ${an.activePipCount}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        }
      }
    }
    if (snapshot.auditLogs.isNotEmpty()) {
      item { Text("Jejak Audit Kinerja Terbaru", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
      items(snapshot.auditLogs.take(10), key = { it.id }) { log ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${log.entityType} • ${log.actionType}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(log.createdAt.take(10), style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          }
          if (log.reason.isNotBlank()) {
            Text(log.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
      }
    } else if (an.totalKpis == 0 && an.totalGoals == 0) {
      item {
        NexEmptyState(
          title = "Belum Ada Data Kinerja",
          message = "Data KPI, goal, penilaian, dan analitik berasal langsung dari Supabase PostgreSQL tanpa nilai contoh.",
        )
      }
    }
  }
}

@Composable
internal fun KpiManagementTab(
  snapshot: PerformanceHubSnapshot,
  canManageKpis: Boolean,
  onOpenCreateKpi: () -> Unit,
  onRecordActual: (PerformanceKpiAssignment) -> Unit,
  onArchiveKpi: (code: String, title: String, category: String) -> Unit,
) {
  val totalAssignedWeight = snapshot.kpiAssignments.sumOf { it.weightPct }
  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag("perf_tab_kpi"),
  ) {
    if (canManageKpis) {
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("Penugasan & Skor KPI", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
          Button(onClick = onOpenCreateKpi, modifier = Modifier.heightIn(min = 48.dp).testTag("perf_add_kpi_btn")) {
            Text("+ Tambah KPI")
          }
        }
      }
    }
    if (snapshot.kpiAssignments.isNotEmpty() && snapshot.settings.enforceKpiWeight100) {
      item {
        NexStatusBadge(
          text = "Total Bobot Terlihat: ${String.format("%.1f", totalAssignedWeight)}%",
          style = if (totalAssignedWeight == 100.0) NexBadgeStyle.Success else NexBadgeStyle.Warning,
        )
      }
    }
    if (snapshot.kpiAssignments.isEmpty() && snapshot.kpis.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada KPI",
          message = "Belum ada KPI yang ditugaskan pada siklus atau organisasi ini di Supabase.",
        )
      }
    } else {
      items(snapshot.kpiAssignments, key = { it.id }) { a ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Column(modifier = Modifier.weight(1f)) {
                Text("${a.kpiCode} • ${a.kpiTitle}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("${a.employeeName} • Metode: ${a.measurementMethod} • Bobot ${a.weightPct}%", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
              NexStatusBadge(
                text = a.latestScore?.let { "Skor ${String.format("%.2f", it)}" } ?: "Belum Diukur",
                style = if (a.latestScore != null) NexBadgeStyle.Success else NexBadgeStyle.Neutral,
              )
            }
            val ach = ((a.rawAchievementPct ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
            LinearProgressIndicator(progress = { ach }, modifier = Modifier.fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text(
                text = "Target: ${a.targetValue ?: "-"} ${a.measurementUnit} | Aktual: ${a.latestActual ?: "-"} | Terbobot: ${a.latestWeightedScore ?: "-"}",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextSecondary,
                modifier = Modifier.weight(1f),
              )
              OutlinedButton(
                onClick = { onRecordActual(a) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("perf_kpi_measure_${a.id}"),
              ) { Text("Catat Aktual") }
            }
          }
        }
      }
      if (canManageKpis && snapshot.kpis.isNotEmpty()) {
        item { Text("Katalog KPI Organisasi", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
        items(snapshot.kpis, key = { it.id }) { k ->
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Column(modifier = Modifier.weight(1f)) {
                Text("${k.kpiCode} — ${k.title}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text("${k.category} • ${k.measurementMethod} (${k.weightPct}%)", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
              if (k.status != "ARCHIVED") {
                TextButton(onClick = { onArchiveKpi(k.kpiCode, k.title, k.category) }, modifier = Modifier.heightIn(min = 48.dp)) {
                  Text("Arsipkan", color = NexColors.Error)
                }
              } else {
                NexStatusBadge(text = "ARCHIVED", style = NexBadgeStyle.Neutral)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun GoalsAndCompetenciesTab(
  snapshot: PerformanceHubSnapshot,
  canApproveGoals: Boolean,
  canManageCompetencies: Boolean,
  onOpenCreateGoal: () -> Unit,
  onOpenGoalProgress: (PerformanceGoal) -> Unit,
  onApproveGoal: (goalId: String, approve: Boolean) -> Unit,
  onUpsertCompetency: (code: String, title: String, category: String, definition: String) -> Unit,
) {
  var compCode by remember { mutableStateOf("") }
  var compTitle by remember { mutableStateOf("") }
  var compDef by remember { mutableStateOf("") }

  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag("perf_tab_goals"),
  ) {
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Goal SMART & OKR", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Button(onClick = onOpenCreateGoal, modifier = Modifier.heightIn(min = 48.dp).testTag("perf_add_goal_btn")) {
          Text("+ Goal SMART")
        }
      }
    }
    if (snapshot.goals.isEmpty()) {
      item { NexEmptyState(title = "Belum Ada Goal", message = "Tambahkan goal SMART Individu, Tim, Departemen, atau Organisasi.") }
    } else {
      items(snapshot.goals, key = { it.id }) { g ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("[${g.goalLevel}] ${g.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
              NexStatusBadge(
                text = g.status,
                style = when (g.status) {
                  "COMPLETED", "APPROVED" -> NexBadgeStyle.Success
                  "PENDING_APPROVAL" -> NexBadgeStyle.Warning
                  else -> NexBadgeStyle.Info
                },
              )
            }
            Text("Pemilik: ${g.ownerName} • Target: ${g.targetValue} • Deadline: ${g.timeBoundDeadline} • Bobot ${g.weightPct}%", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            LinearProgressIndicator(progress = { (g.progressPct / 100.0).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(onClick = { onOpenGoalProgress(g) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Update (${String.format("%.0f", g.progressPct)}%)")
              }
              if (canApproveGoals && g.status == "PENDING_APPROVAL") {
                Button(onClick = { onApproveGoal(g.id, true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Setujui") }
                TextButton(onClick = { onApproveGoal(g.id, false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tolak", color = NexColors.Error) }
              }
            }
          }
        }
      }
    }

    item { Text("Library Kompetensi Tenant (${snapshot.competencies.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
    items(snapshot.competencies, key = { it.id }) { c ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
        Text("${c.competencyCode} • ${c.title} (${c.category})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(c.definition.ifBlank { "Skala maksimal: ${c.ratingScaleMax}" }, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
    if (canManageCompetencies) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Tambah / Ubah Kompetensi", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            OutlinedTextField(value = compCode, onValueChange = { compCode = it }, label = { Text("Kode (mis. COMP-LEAD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = compTitle, onValueChange = { compTitle = it }, label = { Text("Nama Kompetensi") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = compDef, onValueChange = { compDef = it }, label = { Text("Definisi Indikator") }, modifier = Modifier.fillMaxWidth())
            Button(
              onClick = {
                onUpsertCompetency(compCode.trim(), compTitle.trim(), "CORE", compDef.trim())
                compCode = ""; compTitle = ""; compDef = ""
              },
              enabled = compCode.isNotBlank() && compTitle.isNotBlank(),
              modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Simpan Kompetensi") }
          }
        }
      }
    }
  }
}

@Composable
internal fun CyclesTab(
  snapshot: PerformanceHubSnapshot,
  canManageCycles: Boolean,
  onOpenCreateCycle: () -> Unit,
  onManageCycle: (CycleOperation, cycleId: String, reason: String) -> Unit,
) {
  var reopenReason by remember { mutableStateOf("") }
  LazyColumn(
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxSize().testTag("perf_tab_cycles"),
  ) {
    if (canManageCycles) {
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("Siklus Penilaian Kinerja", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
          Button(onClick = onOpenCreateCycle, modifier = Modifier.heightIn(min = 48.dp).testTag("perf_add_cycle_btn")) {
            Text("+ Siklus Baru")
          }
        }
      }
      item {
        OutlinedTextField(
          value = reopenReason,
          onValueChange = { reopenReason = it },
          label = { Text("Alasan Reopen Siklus (min 5 karakter bila buka ulang)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
    if (snapshot.cycles.isEmpty()) {
      item { NexEmptyState(title = "Belum Ada Siklus", message = "Buat siklus kinerja agar KPI, self-assessment, dan kalibrasi terikat pada periode resmi.") }
    } else {
      items(snapshot.cycles, key = { it.id }) { c ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("${c.cycleCode} • ${c.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
              NexStatusBadge(
                text = c.status,
                style = when (c.status) {
                  "ACTIVE", "REOPENED" -> NexBadgeStyle.Success
                  "CLOSED" -> NexBadgeStyle.Neutral
                  else -> NexBadgeStyle.Warning
                },
              )
            }
            Text("${c.cycleType} • ${c.periodStart} s/d ${c.periodEnd} • Reopen: ${c.reopenedCount}×", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            if (canManageCycles) {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (c.status == "DRAFT") {
                  Button(onClick = { onManageCycle(CycleOperation.ACTIVATE, c.id, "Aktivasi siklus") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Aktifkan") }
                }
                if (c.status in setOf("DRAFT", "ACTIVE", "REOPENED")) {
                  OutlinedButton(onClick = { onManageCycle(CycleOperation.ASSIGN_PARTICIPANTS, c.id, "Tetapkan peserta aktif") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Peserta") }
                }
                if (c.status in setOf("ACTIVE", "REOPENED")) {
                  TextButton(onClick = { onManageCycle(CycleOperation.CLOSE, c.id, "Tutup siklus") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup", color = NexColors.Error) }
                }
                if (c.status == "CLOSED") {
                  OutlinedButton(
                    onClick = { onManageCycle(CycleOperation.REOPEN, c.id, reopenReason.trim()) },
                    enabled = reopenReason.trim().length >= 5,
                    modifier = Modifier.heightIn(min = 48.dp),
                  ) { Text("Buka Ulang") }
                }
              }
            }
          }
        }
      }
    }
  }
}
