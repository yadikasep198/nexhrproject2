package com.example.feature.hr.organization.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.hr.core.domain.HrPermissions
import com.example.feature.hr.presentation.HrUiState

private val orgTabs =
  listOf(
    NexTabItem("struktur", "Struktur"),
    NexTabItem("analitik", "Analitik"),
    NexTabItem("regulasi", "Regulasi ID"),
  )

@Composable
fun HrOrganizationScreen(
  state: HrUiState,
  initialTab: String = "struktur",
  onRequestExport: (String) -> Unit,
  onRefresh: () -> Unit,
  onOpenRegulatoryHub: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
  var expandedRoot by remember { mutableStateOf(true) }
  val canManageOrg = state.context.hasPermission(HrPermissions.ORG_MANAGE)
  val canExport = state.context.hasPermission(HrPermissions.ANALYTICS_EXPORT)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Organisasi & Kepatuhan", onRefreshClick = onRefresh)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
      NexTabRow(tabs = orgTabs, selectedTabId = selectedTab, onSelectTab = { selectedTab = it }, modifier = Modifier.testTag("hr_org_tabs"))
    }
    Spacer(modifier = Modifier.height(6.dp))

    when (selectedTab) {
      "struktur" ->
        LazyColumn(modifier = Modifier.fillMaxSize().testTag("hr_org_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          if (!canManageOrg) {
            item {
              NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.Info)
                  Text("Mode hanya-baca: perubahan struktur memerlukan izin hr.org.manage.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
                }
              }
            }
          }
          val nodesToShow = if (expandedRoot) state.orgNodes else state.orgNodes.filter { it.parentId == null }
          items(nodesToShow, key = { it.id }) { node ->
            val indent = when (node.unitType) { "Perusahaan" -> 0.dp; "Cabang" -> 12.dp; else -> 24.dp }
            NexCard(
              modifier = Modifier.fillMaxWidth().padding(start = indent),
              contentPadding = PaddingValues(14.dp),
              onClick = { if (node.parentId == null) expandedRoot = !expandedRoot },
            ) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(node.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text("${node.unitType} • Lead: ${node.leadName} • Berlaku ${node.effectiveDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                }
                NexStatusBadge("${node.employeeCount} org", NexBadgeStyle.Info)
              }
            }
          }
        }

      "analitik" ->
        LazyColumn(modifier = Modifier.fillMaxSize().testTag("hr_analytics_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          if (!state.context.hasPermission(HrPermissions.ANALYTICS_VIEW)) {
            item {
              NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(14.dp)) {
                Text("Akses analitik HR dibatasi: izin hr.analytics.view diperlukan (tersedia pada HR Manager).", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
              }
            }
          } else {
            items(state.analyticsReports, key = { it.id }) { rep ->
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text(rep.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  NexStatusBadge(rep.valueLabel, if (rep.isAvailable) NexBadgeStyle.Success else NexBadgeStyle.Neutral)
                }
                Text("${rep.periodLabel} • ${rep.dataSource}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                Text(rep.definition, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
            }
            item {
              NexCard(contentPadding = PaddingValues(14.dp)) {
                Text("Ekspor Laporan HR (Server)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                if (canExport) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexOutlinedButton(text = "CSV", leadingIcon = Icons.Outlined.Download, onClick = { onRequestExport("CSV") }, modifier = Modifier.weight(1f))
                    NexOutlinedButton(text = "XLSX", leadingIcon = Icons.Outlined.Download, onClick = { onRequestExport("XLSX") }, modifier = Modifier.weight(1f))
                    NexOutlinedButton(text = "PDF", leadingIcon = Icons.Outlined.Download, onClick = { onRequestExport("PDF") }, modifier = Modifier.weight(1f))
                  }
                } else {
                  Text("Memerlukan izin hr.analytics.export.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                }
              }
            }
          }
        }

      else ->
        LazyColumn(modifier = Modifier.fillMaxSize().testTag("hr_regulatory_list"), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          item {
            NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
              Text("Fondasi referensi regulasi — bukan nasihat hukum atau jaminan kepatuhan otomatis. Verifikasi versi terbaru sebelum production.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
            }
          }
          if (onOpenRegulatoryHub != null) {
            item {
              NexPrimaryButton(
                text = "Buka Regulatory Intelligence Center",
                onClick = onOpenRegulatoryHub,
                modifier = Modifier.fillMaxWidth(),
                testTag = "hr_open_regulatory_hub_btn",
              )
            }
          }
          items(state.regulatoryReferences, key = { it.id }) { reg ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(reg.code, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text(reg.title, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
                NexStatusBadge(if (reg.isVerifiedForProduction) "Terverifikasi" else "Perlu Verifikasi", if (reg.isVerifiedForProduction) NexBadgeStyle.Success else NexBadgeStyle.Warning)
              }
              Text("${reg.sourceTier} • Versi ${reg.version} • Berlaku ${reg.effectiveDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              Text(reg.checklistNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
          }
        }
    }
  }
}
