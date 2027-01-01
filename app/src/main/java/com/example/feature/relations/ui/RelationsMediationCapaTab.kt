package com.example.feature.relations.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.relations.ErCapaItem
import com.example.feature.relations.ErCapaStatus
import com.example.feature.relations.ErCaseItem
import com.example.feature.relations.ErDisciplinaryCaseItem
import com.example.feature.relations.ErMediationItem
import com.example.feature.relations.ErMediationStatus
import com.example.feature.relations.ErPermissions

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RelationsMediationCapaTab(
  cases: List<ErCaseItem>,
  mediations: List<ErMediationItem>,
  disciplinaryCases: List<ErDisciplinaryCaseItem>,
  correctiveActions: List<ErCapaItem>,
  preventiveActions: List<ErCapaItem>,
  permissions: ErPermissions,
  onCreateMediationClick: () -> Unit,
  onUpdateMediationStatus: (ErMediationItem, ErMediationStatus) -> Unit,
  onCreateDisciplinaryClick: () -> Unit,
  onRecordDecisionClick: (ErDisciplinaryCaseItem) -> Unit,
  onCreateCapaClick: (String) -> Unit,
  onUpdateCapaStatus: (ErCapaItem, ErCapaStatus) -> Unit,
) {
  val caseLookup = cases.associateBy { it.id }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("relations_mediation_capa_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Mediasi Internal, Disiplin & CAPA", style = MaterialTheme.typography.titleSmall)
          Text(
            "Mediasi bersifat internal (bukan pengganti bipartit/tripartit/PHI resmi). Sistem memblokir sanksi otomatis maupun pemotongan gaji/payroll otomatis.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (permissions.canMediate && cases.isNotEmpty()) {
              Button(
                onClick = onCreateMediationClick,
                modifier = Modifier.heightIn(min = 48.dp).testTag("relations_create_mediation_btn"),
              ) { Text("Jadwalkan Mediasi") }
            }
            if (permissions.canManageDisciplinary && cases.isNotEmpty()) {
              OutlinedButton(
                onClick = onCreateDisciplinaryClick,
                modifier = Modifier.heightIn(min = 48.dp).testTag("relations_create_disciplinary_btn"),
              ) { Text("Catat Kasus Disiplin") }
            }
            if (permissions.canManageCases) {
              OutlinedButton(
                onClick = { onCreateCapaClick("CORRECTIVE") },
                modifier = Modifier.heightIn(min = 48.dp).testTag("relations_create_capa_btn"),
              ) { Text("Tambah CAPA") }
            }
          }
        }
      }
    }

    item { Text("Sesi Mediasi Internal (${mediations.size})", style = MaterialTheme.typography.titleMedium) }
    if (mediations.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Sesi Mediasi",
          message = "Sesi mediasi internal yang terjadwal akan muncul di sini.",
        )
      }
    } else {
      items(mediations, key = { it.id }) { m ->
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(caseLookup[m.caseId]?.caseNumber ?: "Kasus", style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(text = m.status.label, style = NexBadgeStyle.Info)
            }
            Text("Jadwal: ${m.scheduledAt}", style = MaterialTheme.typography.bodyMedium)
            if (m.sessionNotes.isNotBlank()) Text(m.sessionNotes, style = MaterialTheme.typography.bodySmall)
            NexStatusBadge(text = "Internal Saja • Non-PHI", style = NexBadgeStyle.Neutral)
            if (permissions.canMediate && m.status !in setOf(ErMediationStatus.COMPLETED, ErMediationStatus.CANCELLED)) {
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                  onClick = { onUpdateMediationStatus(m, ErMediationStatus.IN_PROGRESS) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Mulai") }
                OutlinedButton(
                  onClick = { onUpdateMediationStatus(m, ErMediationStatus.AGREEMENT_REACHED) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Sepakat") }
                OutlinedButton(
                  onClick = { onUpdateMediationStatus(m, ErMediationStatus.COMPLETED) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Selesai") }
              }
            }
          }
        }
      }
    }

    if (permissions.canManageDisciplinary) {
      item { Text("Administrasi Disiplin (${disciplinaryCases.size})", style = MaterialTheme.typography.titleMedium) }
      if (disciplinaryCases.isEmpty()) {
        item {
          NexEmptyState(
            title = "Belum Ada Kasus Disiplin",
            message = "Dugaan, temuan, rekomendasi, dan keputusan dipisahkan secara tegas tanpa sanksi otomatis.",
          )
        }
      } else {
        items(disciplinaryCases, key = { it.id }) { dc ->
          NexCard(modifier = Modifier.fillMaxWidth().testTag("relations_disciplinary_card_${dc.id}")) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(caseLookup[dc.caseId]?.caseNumber ?: "Kasus", style = MaterialTheme.typography.labelMedium)
                NexStatusBadge(text = dc.status, style = NexBadgeStyle.Warning)
              }
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (dc.autoActionBlocked) NexStatusBadge(text = "Sanksi Otomatis Diblokir", style = NexBadgeStyle.Success)
                if (dc.payrollImpactBlocked) NexStatusBadge(text = "Payroll Terisolasi", style = NexBadgeStyle.Success)
              }
              Text("Dugaan: ${dc.allegationSummary}", style = MaterialTheme.typography.bodySmall)
              if (dc.policyReferenceText.isNotBlank()) Text("Acuan Kebijakan: ${dc.policyReferenceText}", style = MaterialTheme.typography.bodySmall)
              if (dc.findingSummary.isNotBlank()) Text("Temuan: ${dc.findingSummary}", style = MaterialTheme.typography.bodySmall)
              if (dc.recommendationSummary.isNotBlank()) Text("Rekomendasi: ${dc.recommendationSummary}", style = MaterialTheme.typography.bodySmall)
              OutlinedButton(
                onClick = { onRecordDecisionClick(dc) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("relations_record_decision_${dc.id}"),
              ) { Text("Catat Keputusan Administratif") }
            }
          }
        }
      }
    }

    val allCapa = correctiveActions + preventiveActions
    item { Text("Tindakan Korektif & Preventif (${allCapa.size})", style = MaterialTheme.typography.titleMedium) }
    if (allCapa.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada CAPA",
          message = "Tambahkan tindakan korektif atau preventif untuk mencegah terulangnya kasus serupa.",
        )
      }
    } else {
      items(allCapa, key = { "${it.kind}_${it.id}" }) { capa ->
        NexCard(modifier = Modifier.fillMaxWidth().testTag("relations_capa_card_${capa.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              NexStatusBadge(
                text = if (capa.kind == "PREVENTIVE") "PREVENTIF" else "KOREKTIF",
                style = if (capa.kind == "PREVENTIVE") NexBadgeStyle.Info else NexBadgeStyle.Warning,
              )
              NexStatusBadge(
                text = capa.status.label,
                style = if (capa.status == ErCapaStatus.COMPLETED) NexBadgeStyle.Success else NexBadgeStyle.Neutral,
              )
            }
            Text(capa.title, style = MaterialTheme.typography.titleSmall)
            if (capa.description.isNotBlank()) Text(capa.description, style = MaterialTheme.typography.bodySmall)
            if (capa.effectivenessNote.isNotBlank()) {
              Text("Verifikasi efektivitas: ${capa.effectivenessNote}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (permissions.canManageCases && capa.status !in setOf(ErCapaStatus.COMPLETED, ErCapaStatus.CANCELLED)) {
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                  onClick = { onUpdateCapaStatus(capa, ErCapaStatus.IN_PROGRESS) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Berjalan") }
                OutlinedButton(
                  onClick = { onUpdateCapaStatus(capa, ErCapaStatus.PENDING_VERIFICATION) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Verifikasi") }
                OutlinedButton(
                  onClick = { onUpdateCapaStatus(capa, ErCapaStatus.COMPLETED) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Selesai") }
              }
            }
          }
        }
      }
    }
  }
}
