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
import com.example.feature.relations.ErCaseItem
import com.example.feature.relations.ErCaseStatus
import com.example.feature.relations.ErCommunicationItem
import com.example.feature.relations.ErPermissions
import com.example.feature.relations.ErPrivacyMode
import com.example.feature.relations.ErSeverity
import com.example.feature.relations.ErTenantSettings

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RelationsCasesTab(
  cases: List<ErCaseItem>,
  communications: List<ErCommunicationItem>,
  permissions: ErPermissions,
  settings: ErTenantSettings,
  onSubmitCaseClick: () -> Unit,
  onTransitionClick: (ErCaseItem) -> Unit,
  onFeedbackClick: (ErCaseItem) -> Unit,
  onMessageClick: (ErCaseItem) -> Unit,
  onLinkPolicyClick: (ErCaseItem) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("relations_cases_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Kanal Laporan & Keluhan Karyawan", style = MaterialTheme.typography.titleSmall)
          val activeModes = buildList {
            if (settings.allowIdentifiedReporting) add("Teridentifikasi")
            if (settings.allowConfidentialReporting) add("Rahasia")
            if (settings.allowAnonymousReporting) add("Anonim")
          }.joinToString(" • ").ifBlank { "Tidak ada mode aktif" }
          Text(
            "Mode aktif tenant: $activeModes. Konten sensitif disamarkan pada notifikasi.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Button(
            onClick = onSubmitCaseClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("relations_submit_case_btn"),
          ) { Text("Kirim Laporan Baru") }
        }
      }
    }

    if (cases.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Kasus Terlihat",
          message = "Laporan yang Anda kirim atau kasus yang ditugaskan kepada Anda akan tampil di sini.",
        )
      }
    } else {
      items(cases, key = { it.id }) { item ->
        val caseMessages = communications.filter { it.caseId == item.id }
        CaseCard(
          item = item,
          messageCount = caseMessages.size,
          permissions = permissions,
          onTransitionClick = { onTransitionClick(item) },
          onFeedbackClick = { onFeedbackClick(item) },
          onMessageClick = { onMessageClick(item) },
          onLinkPolicyClick = { onLinkPolicyClick(item) },
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaseCard(
  item: ErCaseItem,
  messageCount: Int,
  permissions: ErPermissions,
  onTransitionClick: () -> Unit,
  onFeedbackClick: () -> Unit,
  onMessageClick: () -> Unit,
  onLinkPolicyClick: () -> Unit,
) {
  val severityStyle = when (item.severity) {
    ErSeverity.CRITICAL, ErSeverity.HIGH -> NexBadgeStyle.Error
    ErSeverity.MEDIUM -> NexBadgeStyle.Warning
    ErSeverity.LOW -> NexBadgeStyle.Info
  }
  val privacyStyle = when (item.privacyMode) {
    ErPrivacyMode.ANONYMOUS -> NexBadgeStyle.Info
    ErPrivacyMode.CONFIDENTIAL -> NexBadgeStyle.Warning
    ErPrivacyMode.IDENTIFIED -> NexBadgeStyle.Neutral
  }
  NexCard(modifier = Modifier.fillMaxWidth().testTag("relations_case_card_${item.id}")) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(item.caseNumber.ifBlank { item.caseType.label }, style = MaterialTheme.typography.labelMedium)
        NexStatusBadge(
          text = item.status.label,
          style = when (item.status) {
            ErCaseStatus.RESOLVED, ErCaseStatus.CLOSED -> NexBadgeStyle.Success
            ErCaseStatus.REJECTED, ErCaseStatus.WITHDRAWN -> NexBadgeStyle.Error
            else -> NexBadgeStyle.Info
          },
        )
      }
      Text(item.title, style = MaterialTheme.typography.titleMedium)
      Text(item.summary, style = MaterialTheme.typography.bodyMedium)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        NexStatusBadge(text = "Privasi: ${item.privacyMode.label}", style = privacyStyle)
        NexStatusBadge(text = "Urgensi: ${item.severity.label}", style = severityStyle)
        if (item.isWhistleblower) {
          NexStatusBadge(text = "Whistleblower", style = NexBadgeStyle.Warning)
        }
        if (item.retaliationConcern) {
          NexStatusBadge(text = "Risiko Retaliasi", style = NexBadgeStyle.Error)
        }
      }
      Text(
        "Pelapor: ${item.reporterDisplay} • Kategori: ${item.categoryCode} • Pesan: $messageCount",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (!item.dueDate.isNullOrBlank()) {
        Text(
          "Target SLA: ${item.dueDate}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (item.decisionSummary.isNotBlank()) {
        Text(
          "Keputusan: ${item.decisionSummary}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      if (item.resolutionFeedback.isNotBlank()) {
        Text(
          "Umpan balik pelapor: ${item.resolutionFeedback}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(
          onClick = onMessageClick,
          modifier = Modifier.heightIn(min = 48.dp).testTag("relations_msg_btn_${item.id}"),
        ) { Text("Komunikasi") }
        if (permissions.canManageCases) {
          OutlinedButton(
            onClick = onTransitionClick,
            modifier = Modifier.heightIn(min = 48.dp).testTag("relations_transition_btn_${item.id}"),
          ) { Text("Ubah Status") }
          OutlinedButton(
            onClick = onLinkPolicyClick,
            modifier = Modifier.heightIn(min = 48.dp),
          ) { Text("Tautkan Kebijakan") }
        }
        if (item.status == ErCaseStatus.RESOLVED || item.status == ErCaseStatus.CLOSED) {
          OutlinedButton(
            onClick = onFeedbackClick,
            modifier = Modifier.heightIn(min = 48.dp),
          ) { Text("Beri Umpan Balik") }
        }
      }
    }
  }
}
