package com.example.feature.profile.presentation.organization

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.profile.domain.OrgRelation
import com.example.feature.profile.domain.OrganizationNode

/** Same-tenant Organization Structure showing manager, self, peers, and direct reports. */
@Composable
fun OrganizationStructureScreen(
  nodes: List<OrganizationNode>,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val managers = nodes.filter { it.relation == OrgRelation.MANAGER }
  val selfNodes = nodes.filter { it.relation == OrgRelation.SELF }
  val peers = nodes.filter { it.relation == OrgRelation.PEER }
  val reports = nodes.filter { it.relation == OrgRelation.DIRECT_REPORT }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("org_back_button")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column {
        Text("Struktur Organisasi", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text("Hierarki tim dalam tenant aktif", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("org_structure_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (managers.isNotEmpty()) {
        item { SectionLabel("Atasan Langsung") }
        items(managers, key = { it.id }) { OrgCard(it, highlighted = false, indentDp = 0) }
      }
      if (selfNodes.isNotEmpty()) {
        item { ConnectorLine() }
        item { SectionLabel("Posisi Anda") }
        items(selfNodes, key = { it.id }) { OrgCard(it, highlighted = true, indentDp = 12) }
      }
      if (peers.isNotEmpty()) {
        item { Spacer(modifier = Modifier.height(4.dp)) }
        item { SectionLabel("Rekan Setim (Departemen Sama)") }
        items(peers, key = { it.id }) { OrgCard(it, highlighted = false, indentDp = 12) }
      }
      if (reports.isNotEmpty()) {
        item { ConnectorLine() }
        item { SectionLabel("Bawahan Langsung") }
        items(reports, key = { it.id }) { OrgCard(it, highlighted = false, indentDp = 24) }
      }
      item {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = "Data organisasi dibatasi hanya untuk tenant perusahaan Anda (Supabase RLS).",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }
    }
  }
}

@Composable
private fun SectionLabel(text: String) {
  Text(
    text = text,
    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
    color = NexColors.TextSecondary,
  )
}

@Composable
private fun ConnectorLine() {
  Box(
    modifier = Modifier.padding(start = 26.dp).width(2.dp).height(14.dp).background(NexColors.PrimaryBorder)
  )
}

@Composable
private fun OrgCard(node: OrganizationNode, highlighted: Boolean, indentDp: Int) {
  NexCard(
    modifier = Modifier.fillMaxWidth().padding(start = indentDp.dp),
    backgroundColor = if (highlighted) NexColors.PrimaryContainer else NexColors.Surface,
    borderColor = if (highlighted) NexColors.Primary else NexColors.Border,
    contentPadding = PaddingValues(14.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(
        modifier =
          Modifier.size(42.dp)
            .clip(CircleShape)
            .background(if (highlighted) NexColors.Primary else NexColors.SurfaceVariant),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = node.initials,
          color = if (highlighted) Color.White else NexColors.Primary,
          fontWeight = FontWeight.Bold,
        )
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = node.fullName,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(node.position, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("${node.departmentName} • ${node.branchName}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
      NexStatusBadge(
        text = node.relation.label,
        style = if (highlighted) NexBadgeStyle.SolidSuccess else NexBadgeStyle.Neutral,
      )
    }
  }
}
