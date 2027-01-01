package com.example.feature.compliance.ui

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
import com.example.feature.compliance.AuditStatus
import com.example.feature.compliance.CapaStatus
import com.example.feature.compliance.ComplianceAuditFindingItem
import com.example.feature.compliance.ComplianceAuditItem
import com.example.feature.compliance.ComplianceCapaItem
import com.example.feature.compliance.CompliancePermissions
import com.example.feature.compliance.RegulatoryImpactItem

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComplianceRegulatoryTab(
  impacts: List<RegulatoryImpactItem>,
  permissions: CompliancePermissions,
  onRegisterChangeClick: () -> Unit,
  onUpdateImpactClick: (RegulatoryImpactItem) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("compliance_regulatory_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Manajemen Perubahan Regulasi", style = MaterialTheme.typography.titleSmall)
            NexStatusBadge(text = "INPUT MANUAL", style = NexBadgeStyle.Info)
          }
          Text(
            "Sistem tidak melakukan sinkronisasi feed regulasi otomatis dari instansi pemerintah (MANUAL_ONLY). Setiap perubahan regulasi dicatat dan ditinjau resmi oleh HR / Compliance Officer.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (permissions.canManageRegulatory) {
            Button(
              onClick = onRegisterChangeClick,
              modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_register_reg_btn"),
            ) { Text("Catat Regulasi & Dampak") }
          }
        }
      }
    }

    if (impacts.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Penilaian Dampak Regulasi",
          message = "Catat UU, PP, Permenaker, atau Perda UMP baru secara manual untuk melacak dampaknya ke proses HR.",
        )
      }
    } else {
      items(impacts, key = { it.id }) { imp ->
        val badge = when (imp.status) {
          "SELESAI_DIVERIFIKASI", "TIDAK_RELEVAN" -> NexBadgeStyle.Success
          "DALAM_PROSES" -> NexBadgeStyle.Warning
          else -> NexBadgeStyle.Error
        }
        NexCard(modifier = Modifier.fillMaxWidth().testTag("compliance_impact_card_${imp.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("${imp.regulationNumber} • ${imp.issuingInstitution}", style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(text = imp.status, style = badge)
            }
            Text(imp.title, style = MaterialTheme.typography.titleMedium)
            if (imp.affectedProcess.isNotBlank()) Text("Proses terdampak: ${imp.affectedProcess}", style = MaterialTheme.typography.bodySmall)
            if (imp.recommendedAction.isNotBlank()) Text("Rekomendasi: ${imp.recommendedAction}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              NexStatusBadge(text = "Mode: ${imp.monitoringMode}", style = NexBadgeStyle.Neutral)
              NexStatusBadge(text = "Modul: ${imp.targetModule}", style = NexBadgeStyle.Info)
              if (!imp.dueDate.isNullOrBlank()) NexStatusBadge(text = "Tenggat: ${imp.dueDate}", style = NexBadgeStyle.Warning)
            }
            if (permissions.canManageRegulatory) {
              OutlinedButton(
                onClick = { onUpdateImpactClick(imp) },
                modifier = Modifier.heightIn(min = 48.dp),
              ) { Text("Perbarui Status Tinjauan") }
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComplianceAuditCapaTab(
  audits: List<ComplianceAuditItem>,
  findings: List<ComplianceAuditFindingItem>,
  capas: List<ComplianceCapaItem>,
  permissions: CompliancePermissions,
  onCreateAuditClick: () -> Unit,
  onAddFindingClick: (ComplianceAuditItem) -> Unit,
  onTransitionCapaClick: (ComplianceCapaItem) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("compliance_audit_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Audit Kepatuhan Internal & Tindakan CAPA", style = MaterialTheme.typography.titleSmall)
          Text(
            "Pelaksana CAPA tidak diperbolehkan menutup temuannya sendiri; penutupan final diverifikasi oleh Compliance Officer / HR Manager.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (permissions.canManageAudits) {
            Button(
              onClick = onCreateAuditClick,
              modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_create_audit_btn"),
            ) { Text("Jadwalkan Audit Baru") }
          }
        }
      }
    }

    if (audits.isEmpty() && capas.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Audit atau CAPA",
          message = "Audit internal HR, temuan kepatuhan, dan rencana perbaikan CAPA akan tampil di sini.",
        )
      }
    }

    items(audits, key = { it.id }) { a ->
      val badge = when (a.status) {
        AuditStatus.COMPLETED -> NexBadgeStyle.Success
        AuditStatus.IN_PROGRESS -> NexBadgeStyle.Warning
        AuditStatus.PLANNED -> NexBadgeStyle.Info
        AuditStatus.ARCHIVED -> NexBadgeStyle.Neutral
      }
      val auditFindings = findings.filter { it.auditId == a.id }
      NexCard(modifier = Modifier.fillMaxWidth().testTag("compliance_audit_card_${a.id}")) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${a.auditCode} • ${a.auditType}", style = MaterialTheme.typography.labelMedium)
            NexStatusBadge(text = a.status.label, style = badge)
          }
          Text(a.title, style = MaterialTheme.typography.titleMedium)
          if (a.scopeSummary.isNotBlank()) Text(a.scopeSummary, style = MaterialTheme.typography.bodySmall)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (a.scheduledDate.isNotBlank()) NexStatusBadge(text = "Jadwal: ${a.scheduledDate}", style = NexBadgeStyle.Info)
            NexStatusBadge(text = "Temuan: ${maxOf(a.findingsCount, auditFindings.size)}", style = NexBadgeStyle.Warning)
          }
          auditFindings.forEach { f ->
            Text("• [${f.severity.label}] ${f.title}", style = MaterialTheme.typography.bodySmall)
          }
          if (permissions.canManageAudits) {
            OutlinedButton(
              onClick = { onAddFindingClick(a) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_add_finding_btn_${a.id}"),
            ) { Text("Catat Temuan & CAPA") }
          }
        }
      }
    }

    if (capas.isNotEmpty()) {
      item {
        Text("Daftar Tindakan Perbaikan & Pencegahan (CAPA)", style = MaterialTheme.typography.titleSmall)
      }
      items(capas, key = { it.id }) { capa ->
        val badge = when (capa.status) {
          CapaStatus.CLOSED -> NexBadgeStyle.Success
          CapaStatus.PENDING_VERIFICATION -> NexBadgeStyle.Warning
          CapaStatus.IN_PROGRESS -> NexBadgeStyle.Info
          CapaStatus.OPEN -> NexBadgeStyle.Error
        }
        NexCard(modifier = Modifier.fillMaxWidth().testTag("compliance_capa_card_${capa.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text(capa.actionType, style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(text = capa.status.label, style = badge)
            }
            Text(capa.title, style = MaterialTheme.typography.titleSmall)
            if (capa.actionPlan.isNotBlank()) Text(capa.actionPlan, style = MaterialTheme.typography.bodySmall)
            if (capa.dueDate.isNotBlank()) NexStatusBadge(text = "Tenggat: ${capa.dueDate}", style = NexBadgeStyle.Info)
            if (capa.status != CapaStatus.CLOSED) {
              OutlinedButton(
                onClick = { onTransitionCapaClick(capa) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_transition_capa_btn_${capa.id}"),
              ) { Text("Perbarui Status CAPA") }
            }
          }
        }
      }
    }
  }
}
