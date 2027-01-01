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
import com.example.feature.career.MobilityApplicationItem
import com.example.feature.career.ReadinessBand

@Composable
internal fun CareerMobilityTab(
  snapshot: CareerHubSnapshot,
  actorEmployeeId: String,
  canManageMobility: Boolean,
  canApproveMobility: Boolean,
  onOpenEditPreferences: () -> Unit,
  onOpenCreateOpportunity: () -> Unit,
  onOpenCreateMobilityRequest: () -> Unit,
  onOpenApplyDialog: (opportunityId: String) -> Unit,
  onOpenReviewDialog: (MobilityApplicationItem) -> Unit,
  onApplicationAction: (operation: String, applicationId: String) -> Unit,
) {
  val myPref = snapshot.mobilityPreferences.firstOrNull { it.employeeId == actorEmployeeId }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("career_mobility_list"),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth().testTag("career_preferences_card"), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Minat Karier Saya", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            NexStatusBadge(
              text = if (myPref?.isOpenToMobility == true) "Terbuka" else if (myPref == null) "Belum Diisi" else "Tidak Aktif",
              style = if (myPref?.isOpenToMobility == true) NexBadgeStyle.Success else NexBadgeStyle.Neutral,
            )
          }
          if (myPref == null) {
            Text(
              "Tentukan departemen, posisi, dan jalur karier pilihan agar HR dapat mencocokkan peluang internal.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
          } else {
            Text(
              "Jalur: ${myPref.preferredTrack} | Dept: ${myPref.preferredDepartmentName} | Posisi: ${myPref.preferredPositionTitle}",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
            if (myPref.careerNotes.isNotBlank()) {
              Text(myPref.careerNotes, style = MaterialTheme.typography.bodySmall)
            }
          }
          OutlinedButton(
            onClick = onOpenEditPreferences,
            modifier = Modifier.heightIn(min = 48.dp).testTag("career_edit_preferences_btn"),
          ) { Text(if (myPref == null) "Atur Minat Karier" else "Ubah Minat Karier") }
        }
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (snapshot.settings.allowInternalMobilityApply) {
          Button(
            onClick = onOpenCreateMobilityRequest,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("career_new_mobility_req_btn"),
          ) { Text("Ajukan Mobilitas") }
        }
        if (canManageMobility) {
          OutlinedButton(
            onClick = onOpenCreateOpportunity,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("career_new_opp_btn"),
          ) { Text("+ Peluang Internal") }
        }
      }
    }
    item { Text("Peluang Mobilitas Terbuka (${snapshot.opportunities.size})", style = MaterialTheme.typography.titleSmall) }
    if (snapshot.opportunities.isEmpty()) {
      item { NexEmptyState(title = "Belum Ada Peluang Mobilitas", message = "HR dapat membuka peluang mutasi, rotasi lintas fungsi, atau promosi internal.") }
    } else {
      items(snapshot.opportunities, key = { it.id }) { opp ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${opp.opportunityCode} • ${opp.title}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(text = opp.status, style = if (opp.status == "OPEN") NexBadgeStyle.Success else NexBadgeStyle.Neutral)
            }
            Text("${opp.mobilityType} | Dept: ${opp.departmentName} | Min. masa kerja: ${opp.minTenureMonths} bln", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            if (opp.description.isNotBlank()) {
              Text(opp.description, style = MaterialTheme.typography.bodySmall)
            }
            if (opp.requirementsSummary.isNotBlank()) {
              Text("Syarat: ${opp.requirementsSummary}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
            if (opp.closingDate.isNotBlank()) {
              Text("Batas akhir: ${opp.closingDate}", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
            }
            if (opp.status == "OPEN" && snapshot.settings.allowInternalMobilityApply) {
              Button(
                onClick = { onOpenApplyDialog(opp.id) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("career_opp_apply_${opp.id}"),
              ) { Text("Lamar Peluang") }
            }
          }
        }
      }
    }

    item { Text("Lamaran & Permintaan Mobilitas (${snapshot.applications.size})", style = MaterialTheme.typography.titleSmall) }
    items(snapshot.applications, key = { it.id }) { app ->
      val isSelf = app.employeeId == actorEmployeeId
      val isTerminal = app.status in setOf("REJECTED", "WITHDRAWN", "COMPLETED", "CANCELLED")
      val allowReview = !isSelf && !isTerminal && (app.canReview || canApproveMobility)
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${app.employeeName} — ${app.opportunityTitle}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            NexStatusBadge(
              text = app.status,
              style = when (app.status) {
                "HR_APPROVED", "SELECTED", "APPROVED", "COMPLETED" -> NexBadgeStyle.Success
                "REJECTED", "WITHDRAWN", "CANCELLED" -> NexBadgeStyle.Error
                "SHORTLISTED", "INTERVIEW", "MANAGER_APPROVED" -> NexBadgeStyle.Warning
                else -> NexBadgeStyle.Info
              },
            )
          }
          Text(app.eligibilityNote, style = MaterialTheme.typography.bodySmall, color = if (app.isEligible) NexColors.TextSecondary else NexColors.Warning)
          app.latestScreeningScore?.let { score ->
            Text("Skor asesmen terakhir: ${score.toInt()}/100", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
          }
          if (app.latestAssessorNotes.isNotBlank()) {
            Text("Catatan evaluator: ${app.latestAssessorNotes}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          }
          if (app.hasConflictOfInterest) {
            Text("Perhatian: potensi konflik kepentingan belum dinyatakan selesai.", style = MaterialTheme.typography.labelSmall, color = NexColors.Error)
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isSelf && app.status in setOf("DRAFT", "SUBMITTED", "UNDER_REVIEW", "ELIGIBLE_SCREENED")) {
              OutlinedButton(
                onClick = { onApplicationAction("WITHDRAW", app.id) },
                modifier = Modifier.heightIn(min = 48.dp),
              ) { Text("Tarik") }
            }
            if (allowReview) {
              Button(
                onClick = { onOpenReviewDialog(app) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("career_mob_review_${app.id}"),
              ) { Text("Evaluasi & Tindak Lanjut") }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun CareerTalentPoolTab(
  snapshot: CareerHubSnapshot,
  actorEmployeeId: String,
  canManageTalent: Boolean,
  onOpenCreatePool: () -> Unit,
  onOpenNominateMember: (poolId: String) -> Unit,
  onMemberAction: (operation: String, memberId: String) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("career_talent_tab_content"),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Surface(color = NexColors.PrimaryContainer, modifier = Modifier.fillMaxWidth()) {
        Text(
          "Akses Terbatas Konfidensial: Status HiPo/Talent Pool hanya muncul lewat nominasi terstruktur, asesmen, dan persetujuan HR.",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.PrimaryDark,
          modifier = Modifier.padding(10.dp),
        )
      }
    }
    if (canManageTalent) {
      item {
        Button(
          onClick = onOpenCreatePool,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("career_new_talent_pool_btn"),
        ) { Text("+ Buat Talent Pool") }
      }
    }
    items(snapshot.talentPools, key = { it.id }) { pool ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${pool.poolCode} • ${pool.title}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            NexStatusBadge(text = pool.category, style = NexBadgeStyle.Info)
          }
          if (pool.description.isNotBlank()) Text(pool.description, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          if (canManageTalent) {
            OutlinedButton(
              onClick = { onOpenNominateMember(pool.id) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("career_nominate_pool_${pool.id}"),
            ) { Text("Nominasikan Kandidat") }
          }
        }
      }
    }
    item { Text("Kandidat & Anggota Talent Pool (${snapshot.talentMembers.size})", style = MaterialTheme.typography.titleSmall) }
    items(snapshot.talentMembers, key = { it.id }) { mem ->
      val isSelf = mem.employeeId == actorEmployeeId
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${mem.employeeName} — ${mem.poolTitle}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            NexStatusBadge(text = mem.status, style = if (mem.status == "APPROVED") NexBadgeStyle.Success else NexBadgeStyle.Warning)
          }
          Text("Label: ${mem.potentialLabel} | Alasan: ${mem.nominationReason}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          if (canManageTalent && !isSelf && mem.status in setOf("NOMINATED", "PENDING_APPROVAL")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              if (mem.status == "NOMINATED") {
                OutlinedButton(onClick = { onMemberAction("ASSESS_MEMBER", mem.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                  Text("Evaluasi")
                }
              }
              Button(
                onClick = { onMemberAction("APPROVE_MEMBER", mem.id) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("career_talent_approve_${mem.id}"),
              ) { Text("Setujui") }
              OutlinedButton(onClick = { onMemberAction("REJECT_MEMBER", mem.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Tolak")
              }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun CareerCriticalAndSuccessionTab(
  snapshot: CareerHubSnapshot,
  actorEmployeeId: String,
  canManageCritical: Boolean,
  canManageSuccession: Boolean,
  onOpenCriticalDialog: () -> Unit,
  onApproveCritical: (cpId: String) -> Unit,
  onOpenSuccessionPlanDialog: () -> Unit,
  onOpenNominateSuccessor: (planId: String) -> Unit,
  onAssessSuccessor: (candId: String, band: ReadinessBand) -> Unit,
  onApproveSuccessor: (op: String, candId: String) -> Unit,
  onOpenAddDevAction: (candId: String) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("career_succession_list"),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (canManageCritical || canManageSuccession) {
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (canManageCritical) {
            OutlinedButton(
              onClick = onOpenCriticalDialog,
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("career_new_critical_btn"),
            ) { Text("+ Posisi Kritis") }
          }
          if (canManageSuccession) {
            Button(
              onClick = onOpenSuccessionPlanDialog,
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("career_new_succession_btn"),
            ) { Text("+ Rencana Suksesi") }
          }
        }
      }
    }

    item { Text("Posisi Kritis Organisasi (${snapshot.criticalPositions.size})", style = MaterialTheme.typography.titleSmall) }
    items(snapshot.criticalPositions, key = { it.id }) { cp ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${cp.positionTitle} (${cp.departmentName})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            NexStatusBadge(text = "${cp.criticalityScore.toInt()} • ${cp.criticalityTier}", style = if (cp.criticalityScore >= 80) NexBadgeStyle.Error else NexBadgeStyle.Warning)
          }
          Text("Risiko kekosongan: ${cp.vacancyRiskScore.toInt()} | Status: ${cp.status}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          if (canManageCritical && cp.status != "APPROVED") {
            Button(onClick = { onApproveCritical(cp.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
              Text("Setujui Posisi Kritis")
            }
          }
        }
      }
    }

    item { Text("Rencana Suksesi (${snapshot.successionPlans.size})", style = MaterialTheme.typography.titleSmall) }
    items(snapshot.successionPlans, key = { it.id }) { sp ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${sp.planCode} • ${sp.title}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            NexStatusBadge(text = "${sp.horizonLabel} • ${sp.status}", style = NexBadgeStyle.Info)
          }
          if (canManageSuccession) {
            OutlinedButton(
              onClick = { onOpenNominateSuccessor(sp.id) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("career_nominate_succ_${sp.id}"),
            ) { Text("Nominasikan Penerus") }
          }
        }
      }
    }

    item { Text("Kandidat Penerus & Kesiapan (${snapshot.successionCandidates.size})", style = MaterialTheme.typography.titleSmall) }
    items(snapshot.successionCandidates, key = { it.id }) { sc ->
      val isSelf = sc.candidateEmployeeId == actorEmployeeId
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${sc.candidateName} -> ${sc.positionTitle}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            NexStatusBadge(text = "${sc.readinessScore.toInt()} • ${sc.nominationStatus}", style = if (sc.nominationStatus == "APPROVED") NexBadgeStyle.Success else NexBadgeStyle.Warning)
          }
          Text("Readiness: ${sc.readinessLevelCode}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          if (sc.conflictWarning.isNotBlank()) {
            Text(sc.conflictWarning, style = MaterialTheme.typography.labelSmall, color = NexColors.Error)
          }
          if (canManageSuccession && !isSelf) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = { onAssessSuccessor(sc.id, ReadinessBand.READY_WITHIN_1_YEAR) },
                modifier = Modifier.heightIn(min = 48.dp),
              ) { Text("Asesmen") }
              Button(
                onClick = { onApproveSuccessor("APPROVE_CANDIDATE", sc.id) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("career_succ_approve_${sc.id}"),
              ) { Text("Setujui") }
              OutlinedButton(
                onClick = { onOpenAddDevAction(sc.id) },
                modifier = Modifier.heightIn(min = 48.dp),
              ) { Text("+ Aksi 03H") }
            }
          }
        }
      }
    }
  }
}
