package com.example.feature.career.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.career.CareerHubSnapshot
import java.util.Locale

@Composable
internal fun CareerOverviewTab(snapshot: CareerHubSnapshot) {
  val a = snapshot.analytics
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Ringkasan Pengembangan Karier & Suksesi", style = MaterialTheme.typography.titleMedium)
          Text(
            "Jalur karier aktif: ${a.activeCareerPaths} | Progres aktif: ${a.activeProgressions} | Peluang mobilitas terbuka: ${a.openOpportunities}",
            style = MaterialTheme.typography.bodyMedium,
          )
          Text(
            String.format(
              Locale("id", "ID"),
              "Cakupan suksesi posisi kritis: %.1f%% (%d/%d posisi ter-cover)",
              a.successionCoveragePct,
              a.criticalPositionsCovered,
              a.criticalPositionsTotal,
            ),
            style = MaterialTheme.typography.labelMedium,
            color = NexColors.PrimaryDark,
          )
          Text(
            "Integrasi Lintas Modul: Kinerja 03G (${a.perf03gLinkedCount} asesmen) | Pelatihan L&D 03H (${a.lnd03hLinkedCount} rencana suksesi)",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }
    item {
      Surface(color = NexColors.WarningContainer, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("Tata Kelola Keputusan & Anti-Otomasi Jabatan", style = MaterialTheme.typography.labelLarge, color = NexColors.Warning)
          Text(a.advisoryNotice, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          Text(
            "Seluruh promosi, nominasi talent pool, dan penunjukan suksesi wajib melalui evaluasi dan persetujuan berjenjang.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }
    if (snapshot.auditLogs.isNotEmpty()) {
      item { Text("Jejak Audit Karier & Suksesi Terbaru", style = MaterialTheme.typography.titleSmall) }
      items(snapshot.auditLogs.take(8), key = { it.id }) { log ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${log.entityType} • ${log.actionType}", style = MaterialTheme.typography.labelLarge)
            if (log.reason.isNotBlank()) Text(log.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
      }
    }
  }
}

@Composable
internal fun CareerPathsAndProgressionTab(
  snapshot: CareerHubSnapshot,
  actorEmployeeId: String,
  canManagePaths: Boolean,
  canApproveProgression: Boolean,
  onOpenCreatePath: () -> Unit,
  onPathAction: (operation: String, pathId: String) -> Unit,
  onOpenCreateProgression: () -> Unit,
  onUpdateProgressionPct: (progId: String, pct: Double) -> Unit,
  onReviewProgression: (operation: String, progId: String) -> Unit,
  onOpenEvaluateReadiness: () -> Unit,
  onReviewReadiness: (operation: String, assessmentId: String) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("career_paths_list"),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (snapshot.settings.allowEmployeeCareerGoal || canApproveProgression) {
          Button(
            onClick = onOpenCreateProgression,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("career_new_progression_btn"),
          ) { Text("+ Rencana Karier") }
        }
        Button(
          onClick = onOpenEvaluateReadiness,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("career_eval_readiness_btn"),
        ) { Text("Evaluasi Promosi") }
      }
    }
    if (canManagePaths) {
      item {
        OutlinedButton(
          onClick = onOpenCreatePath,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("career_new_path_btn"),
        ) { Text("+ Jalur Karier Tenant") }
      }
    }

    item { Text("Jalur Karier Tersedia (${snapshot.careerPaths.size})", style = MaterialTheme.typography.titleSmall) }
    if (snapshot.careerPaths.isEmpty()) {
      item { NexEmptyState(title = "Belum Ada Jalur Karier", message = "HR/Admin dapat menyusun jalur karier organisasi per tenant.") }
    } else {
      items(snapshot.careerPaths, key = { it.id }) { path ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${path.pathCode} • ${path.title}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(
                text = "v${path.currentVersion} ${path.status}",
                style = when (path.status) {
                  "ACTIVE" -> NexBadgeStyle.Success
                  "ARCHIVED" -> NexBadgeStyle.Neutral
                  else -> NexBadgeStyle.Warning
                },
              )
            }
            Text("Kategori: ${path.category} | Tahapan: ${path.stagesCount}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            if (path.description.isNotBlank()) Text(path.description, style = MaterialTheme.typography.bodySmall)
            if (canManagePaths && path.status == "DRAFT") {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                  onClick = { onPathAction("ACTIVATE", path.id) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("career_path_activate_${path.id}"),
                ) { Text("Aktifkan Jalur") }
                OutlinedButton(
                  onClick = { onPathAction("ARCHIVE", path.id) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Arsipkan") }
              }
            }
          }
        }
      }
    }

    item { Text("Progres Pengembangan Karier (${snapshot.progressions.size})", style = MaterialTheme.typography.titleSmall) }
    if (snapshot.progressions.isEmpty()) {
      item { NexEmptyState(title = "Belum Ada Rencana Progres", message = "Buat rencana tujuan karier untuk mulai melacak milestone.") }
    } else {
      items(snapshot.progressions, key = { it.id }) { prog ->
        val isSelf = prog.employeeId == actorEmployeeId
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(prog.employeeName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(
                text = prog.status,
                style = when (prog.status) {
                  "APPROVED" -> NexBadgeStyle.Success
                  "REVISION_REQUESTED", "ARCHIVED" -> NexBadgeStyle.Error
                  else -> NexBadgeStyle.Info
                },
              )
            }
            Text("Target: ${prog.targetPositionTitle} (${prog.pathTitle})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Text("${prog.careerGoal} — Progres ${prog.progressPct.toInt()}%", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              if ((isSelf || canApproveProgression) && prog.status in setOf("ACTIVE", "REVISION_REQUESTED")) {
                OutlinedButton(
                  onClick = { onUpdateProgressionPct(prog.id, (prog.progressPct + 25.0).coerceAtMost(100.0)) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("career_prog_step_${prog.id}"),
                ) { Text("+25% Progres") }
              }
              if (canApproveProgression && !isSelf && prog.status in setOf("ACTIVE", "PENDING_REVIEW")) {
                Button(
                  onClick = { onReviewProgression("APPROVE", prog.id) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("career_prog_approve_${prog.id}"),
                ) { Text("Setujui") }
                OutlinedButton(
                  onClick = { onReviewProgression("REQUEST_REVISION", prog.id) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Revisi") }
              }
            }
          }
        }
      }
    }

    item { Text("Kesiapan Promosi — Rekomendasi (${snapshot.readinessAssessments.size})", style = MaterialTheme.typography.titleSmall) }
    items(snapshot.readinessAssessments, key = { it.id }) { ass ->
      val isSelf = ass.employeeId == actorEmployeeId
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${ass.employeeName} -> ${ass.targetPositionTitle}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            NexStatusBadge(
              text = "${ass.readinessScore.toInt()} • ${ass.readinessBand}",
              style = if (ass.readinessScore >= 70) NexBadgeStyle.Success else NexBadgeStyle.Warning,
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NexStatusBadge(text = if (ass.perf03gVerified) "03G Tervalidasi" else "03G Belum Tersedia", style = if (ass.perf03gVerified) NexBadgeStyle.Success else NexBadgeStyle.Warning)
            NexStatusBadge(text = if (ass.lnd03hVerified) "03H Tervalidasi" else "03H Belum Tersedia", style = if (ass.lnd03hVerified) NexBadgeStyle.Success else NexBadgeStyle.Warning)
          }
          if (ass.dependencyNotice.isNotBlank()) {
            Text(ass.dependencyNotice, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          }
          if (canApproveProgression && !isSelf && ass.status in setOf("SUBMITTED", "MANAGER_RECOMMENDED")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = { onReviewReadiness("RECOMMEND", ass.id) },
                modifier = Modifier.heightIn(min = 48.dp),
              ) { Text("Rekomendasikan") }
              Button(
                onClick = { onReviewReadiness("APPROVE", ass.id) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("career_readiness_approve_${ass.id}"),
              ) { Text("Validasi HR") }
            }
          }
        }
      }
    }
  }
}
