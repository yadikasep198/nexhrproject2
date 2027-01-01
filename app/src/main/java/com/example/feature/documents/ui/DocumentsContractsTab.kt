package com.example.feature.documents.ui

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
import com.example.feature.documents.ContractAmendmentItem
import com.example.feature.documents.ContractCategory
import com.example.feature.documents.ContractSignatureItem
import com.example.feature.documents.ContractStatus
import com.example.feature.documents.DocumentPermissions
import com.example.feature.documents.DocumentTenantSettings
import com.example.feature.documents.EmploymentContractItem
import com.example.feature.documents.domain.EvaluatePkwtAdvisoryUseCase

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentsContractsTab(
  contracts: List<EmploymentContractItem>,
  amendments: List<ContractAmendmentItem>,
  signatures: List<ContractSignatureItem>,
  permissions: DocumentPermissions,
  settings: DocumentTenantSettings,
  onCreateContractClick: () -> Unit,
  onTransitionClick: (EmploymentContractItem) -> Unit,
  onAmendmentClick: (EmploymentContractItem) -> Unit,
  onSignatureClick: (EmploymentContractItem) -> Unit,
  onRenewalClick: (EmploymentContractItem) -> Unit,
  onDownloadContractClick: (EmploymentContractItem) -> Unit,
) {
  val pkwtAdvisor = EvaluatePkwtAdvisoryUseCase()
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("documents_contracts_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Manajemen Kontrak Kerja (PKWT & PKWTT)", style = MaterialTheme.typography.titleSmall)
          Text(
            "Sistem tidak memperpanjang otomatis, tidak memutus kontrak otomatis, tidak memproses kompensasi payroll otomatis, dan tidak mensimulasikan tanda tangan digital.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (permissions.canManageContracts) {
            Button(
              onClick = onCreateContractClick,
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("contracts_create_btn"),
            ) { Text("Buat Draf Kontrak Baru") }
          }
        }
      }
    }

    if (contracts.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Kontrak Kerja",
          message = "Kontrak PKWT, PKWTT, atau amandemen yang Anda miliki atau kelola akan tampil di sini.",
        )
      }
    } else {
      items(contracts, key = { it.id }) { c ->
        val warnings = pkwtAdvisor(c, settings)
        val cAmendments = amendments.filter { it.contractId == c.id }
        val cSigs = signatures.filter { it.contractId == c.id }
        NexCard(modifier = Modifier.fillMaxWidth().testTag("contract_card_${c.id}")) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("${c.category.label} • ${c.contractNumber}", style = MaterialTheme.typography.labelMedium)
              NexStatusBadge(
                text = c.status.label,
                style = when (c.status) {
                  ContractStatus.ACTIVE -> NexBadgeStyle.Success
                  ContractStatus.EXPIRED, ContractStatus.TERMINATED -> NexBadgeStyle.Error
                  ContractStatus.PENDING_APPROVAL, ContractStatus.PENDING_SIGNATURE, ContractStatus.EXPIRING_SOON -> NexBadgeStyle.Warning
                  else -> NexBadgeStyle.Info
                },
              )
            }
            Text(c.employeeName.ifBlank { "Karyawan" }, style = MaterialTheme.typography.titleMedium)
            Text(
              "${c.positionTitle.ifBlank { "-" }} • ${c.locationLabel.ifBlank { "-" }}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              "Periode: ${c.startDate} s/d ${c.endDate ?: if (c.category == ContractCategory.PKWTT) "Tidak Terbatas (PKWTT)" else "-"}",
              style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              NexStatusBadge(text = "Tanda Tangan: ${c.signatureStatus.label}", style = NexBadgeStyle.Neutral)
              if (c.autoRenewalBlocked) NexStatusBadge(text = "No Auto-Renew", style = NexBadgeStyle.Success)
              if (c.autoPayrollCompBlocked) NexStatusBadge(text = "Payroll Terisolasi", style = NexBadgeStyle.Success)
            }
            warnings.forEach { w ->
              Text("⚠ $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (cAmendments.isNotEmpty()) {
              Text("Amandemen (${cAmendments.size}): ${cAmendments.first().amendmentNumber} — ${cAmendments.first().changedClause}", style = MaterialTheme.typography.bodySmall)
            }
            if (cSigs.isNotEmpty()) {
              val s = cSigs.first()
              Text(
                "Permintaan TTD: ${s.signatoryName} (${s.providerCode}, terverifikasi hukum: ${if (s.isLegallyVerified) "Ya" else "Belum"})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              OutlinedButton(
                onClick = { onDownloadContractClick(c) },
                modifier = Modifier.heightIn(min = 48.dp),
              ) { Text("Unduh") }
              if (permissions.canManageContracts) {
                OutlinedButton(
                  onClick = { onTransitionClick(c) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("contract_transition_btn_${c.id}"),
                ) { Text("Status / Approve") }
                OutlinedButton(
                  onClick = { onAmendmentClick(c) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Amandemen") }
                OutlinedButton(
                  onClick = { onSignatureClick(c) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Minta TTD") }
                if (c.category == ContractCategory.PKWT) {
                  OutlinedButton(
                    onClick = { onRenewalClick(c) },
                    modifier = Modifier.heightIn(min = 48.dp),
                  ) { Text("Perpanjangan") }
                }
              }
            }
          }
        }
      }
    }
  }
}
