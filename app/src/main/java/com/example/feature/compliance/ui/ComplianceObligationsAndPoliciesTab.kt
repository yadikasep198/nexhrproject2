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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.compliance.ComplianceEvidenceItem
import com.example.feature.compliance.ComplianceFilter
import com.example.feature.compliance.ComplianceObligationItem
import com.example.feature.compliance.ComplianceObligationStatus
import com.example.feature.compliance.CompliancePermissions
import com.example.feature.compliance.HrPolicyVersionItem
import com.example.feature.compliance.PolicyVersionStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComplianceObligationsTab(
  obligations: List<ComplianceObligationItem>,
  evidence: List<ComplianceEvidenceItem>,
  permissions: CompliancePermissions,
  activeFilter: ComplianceFilter,
  signedUrlTtlSeconds: Int,
  onApplyFilter: (ComplianceFilter) -> Unit,
  onCreateObligationClick: () -> Unit,
  onUpdateStatusClick: (ComplianceObligationItem) -> Unit,
  onUploadEvidenceClick: (ComplianceObligationItem) -> Unit,
  onDownloadEvidenceClick: (ComplianceEvidenceItem) -> Unit,
) {
  var searchText by remember(activeFilter.searchQuery) { mutableStateOf(activeFilter.searchQuery) }
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("compliance_obligations_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Registri Kewajiban Kepatuhan Ketenagakerjaan", style = MaterialTheme.typography.titleSmall)
          Text(
            "Verifikasi akhir (Patuh / Tidak Patuh) menggunakan pemisahan peran (dual-control) — penanggung jawab tidak dapat memverifikasi kewajibannya sendiri.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
              value = searchText,
              onValueChange = { searchText = it },
              label = { Text("Cari kode, kewajiban, atau dasar hukum") },
              singleLine = true,
              modifier = Modifier.weight(1f).testTag("compliance_search_input"),
            )
            OutlinedButton(
              onClick = { onApplyFilter(activeFilter.copy(searchQuery = searchText)) },
              modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Cari") }
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("" to "Semua", "COMPLIANT" to "Patuh", "IN_PROGRESS" to "Berjalan", "PENDING_VERIFICATION" to "Menunggu Verifikasi", "OVERDUE" to "Terlambat", "NON_COMPLIANT" to "Tidak Patuh").forEach { (code, lbl) ->
              FilterChip(
                selected = activeFilter.statusFilter == code,
                onClick = { onApplyFilter(activeFilter.copy(statusFilter = code)) },
                label = { Text(lbl) },
                modifier = Modifier.heightIn(min = 48.dp),
              )
            }
          }
          if (permissions.canManageObligations) {
            Button(
              onClick = onCreateObligationClick,
              modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_create_obligation_btn"),
            ) { Text("Tambah Kewajiban") }
          }
        }
      }
    }

    if (obligations.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Kewajiban Terdaftar",
          message = "Kewajiban kepatuhan perusahaan atau unit kerja yang relevan akan tampil di sini.",
        )
      }
    } else {
      items(obligations, key = { it.id }) { ob ->
        val badge = when (ob.status) {
          ComplianceObligationStatus.COMPLIANT -> NexBadgeStyle.Success
          ComplianceObligationStatus.NON_COMPLIANT, ComplianceObligationStatus.OVERDUE -> NexBadgeStyle.Error
          ComplianceObligationStatus.IN_PROGRESS, ComplianceObligationStatus.PENDING_VERIFICATION -> NexBadgeStyle.Warning
          ComplianceObligationStatus.NOT_STARTED, ComplianceObligationStatus.NOT_APPLICABLE -> NexBadgeStyle.Neutral
        }
        val relatedEvidence = evidence.filter { it.entityType == "OBLIGATION" && it.entityId == ob.id }
        NexCard(modifier = Modifier.fillMaxWidth().testTag("compliance_obligation_card_${ob.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("${ob.code} • ${ob.domainCategory.label}", style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(text = ob.status.label, style = badge)
            }
            Text(ob.title, style = MaterialTheme.typography.titleMedium)
            if (ob.description.isNotBlank()) Text(ob.description, style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              if (ob.dueDate.isNotBlank()) NexStatusBadge(text = "Jatuh tempo: ${ob.dueDate}", style = NexBadgeStyle.Info)
              NexStatusBadge(text = ob.recurrence.label, style = NexBadgeStyle.Neutral)
              NexStatusBadge(text = ob.severity, style = NexBadgeStyle.Warning)
              if (ob.departmentName.isNotBlank()) NexStatusBadge(text = ob.departmentName, style = NexBadgeStyle.Neutral)
            }
            if (ob.legalSourceRef.isNotBlank()) {
              Text("Dasar: ${ob.legalSourceRef}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (relatedEvidence.isNotEmpty()) {
              relatedEvidence.forEach { ev ->
                OutlinedButton(
                  onClick = { onDownloadEvidenceClick(ev) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Unduh Bukti (${signedUrlTtlSeconds}d): ${ev.title}") }
              }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = { onUpdateStatusClick(ob) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_status_btn_${ob.id}"),
              ) { Text("Perbarui / Verifikasi") }
              if (permissions.canManageObligations) {
                OutlinedButton(
                  onClick = { onUploadEvidenceClick(ob) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Unggah Bukti (<=10 MB)") }
              }
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompliancePoliciesTab(
  policies: List<HrPolicyVersionItem>,
  permissions: CompliancePermissions,
  onCreatePolicyClick: () -> Unit,
  onPublishPolicyClick: (HrPolicyVersionItem, PolicyVersionStatus) -> Unit,
  onAcknowledgePolicyClick: (HrPolicyVersionItem) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("compliance_policies_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Kebijakan HR & Tata Kelola Perusahaan", style = MaterialTheme.typography.titleSmall)
          Text(
            "Versi terbit bersifat immutable. Persetujuan karyawan (acknowledgment) tersimpan permanen untuk audit ketenagakerjaan.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (permissions.canManagePolicies) {
            Button(
              onClick = onCreatePolicyClick,
              modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_create_policy_btn"),
            ) { Text("Buat Kebijakan / Versi Baru") }
          }
        }
      }
    }

    if (policies.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Kebijakan Tersedia",
          message = "Kebijakan HR yang diterbitkan untuk ruang lingkup Anda akan muncul di sini.",
        )
      }
    } else {
      items(policies, key = { it.versionId }) { p ->
        val badge = when (p.status) {
          PolicyVersionStatus.PUBLISHED -> NexBadgeStyle.Success
          PolicyVersionStatus.PENDING_APPROVAL -> NexBadgeStyle.Warning
          PolicyVersionStatus.DRAFT -> NexBadgeStyle.Info
          PolicyVersionStatus.SUPERSEDED, PolicyVersionStatus.ARCHIVED -> NexBadgeStyle.Neutral
        }
        NexCard(modifier = Modifier.fillMaxWidth().testTag("compliance_policy_card_${p.versionId}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("${p.policyCode} • v${p.versionNumber} (${p.category.label})", style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(text = p.status.label, style = badge)
            }
            Text(p.title, style = MaterialTheme.typography.titleMedium)
            if (p.summary.isNotBlank()) Text(p.summary, style = MaterialTheme.typography.bodySmall)
            Text(p.contentBody.take(260), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              NexStatusBadge(text = p.audienceScope.label, style = NexBadgeStyle.Neutral)
              if (p.effectiveDate.isNotBlank()) NexStatusBadge(text = "Efektif: ${p.effectiveDate}", style = NexBadgeStyle.Info)
              if (p.acknowledgedCount != null) NexStatusBadge(text = "Disetujui: ${p.acknowledgedCount} karyawan", style = NexBadgeStyle.Success)
              if (p.acknowledgedByActor) NexStatusBadge(text = "Anda Sudah Menyetujui", style = NexBadgeStyle.Success)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              if (p.status == PolicyVersionStatus.PUBLISHED && p.requiresAcknowledgment && !p.acknowledgedByActor) {
                Button(
                  onClick = { onAcknowledgePolicyClick(p) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_ack_policy_btn_${p.versionId}"),
                ) { Text("Setujui Kebijakan") }
              }
              if (permissions.canManagePolicies && p.status == PolicyVersionStatus.DRAFT) {
                OutlinedButton(
                  onClick = { onPublishPolicyClick(p, PolicyVersionStatus.PENDING_APPROVAL) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Ajukan Persetujuan") }
              }
              if (permissions.canPublishPolicies && p.status in setOf(PolicyVersionStatus.DRAFT, PolicyVersionStatus.PENDING_APPROVAL)) {
                OutlinedButton(
                  onClick = { onPublishPolicyClick(p, PolicyVersionStatus.PUBLISHED) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_publish_policy_btn_${p.versionId}"),
                ) { Text("Terbitkan Versi") }
              }
            }
          }
        }
      }
    }
  }
}
