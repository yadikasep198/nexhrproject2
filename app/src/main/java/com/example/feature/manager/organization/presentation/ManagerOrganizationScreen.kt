package com.example.feature.manager.organization.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.GroupOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexSearchField
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.manager.core.domain.DepartmentMember
import com.example.feature.manager.presentation.ManagerUiState

private val orgTabs =
  listOf(
    NexTabItem("overview", "Ringkasan"),
    NexTabItem("structure", "Struktur"),
    NexTabItem("members", "Anggota"),
  )

@Composable
fun ManagerOrganizationScreen(
  state: ManagerUiState,
  onQueryChange: (String) -> Unit,
  onTeamFilter: (String?) -> Unit,
  onBranchFilter: (String?) -> Unit,
  onLoadMore: () -> Unit,
  onSelectMember: (DepartmentMember) -> Unit,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember { mutableStateOf("overview") }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Organisasi Departemen", onRefreshClick = onRefresh)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
      NexTabRow(
        tabs = orgTabs,
        selectedTabId = selectedTab,
        onSelectTab = { selectedTab = it },
        modifier = Modifier.testTag("manager_org_tabs"),
      )
    }

    Spacer(modifier = Modifier.height(6.dp))

    when (selectedTab) {
      "overview" -> DepartmentOverviewContent(state = state, onOpenMembers = { selectedTab = "members" }, onOpenStructure = { selectedTab = "structure" })
      "structure" -> DepartmentStructureContent(state = state)
      else ->
        DepartmentMembersContent(
          state = state,
          onQueryChange = onQueryChange,
          onTeamFilter = onTeamFilter,
          onBranchFilter = onBranchFilter,
          onLoadMore = onLoadMore,
          onSelectMember = onSelectMember,
        )
    }
  }
}

@Composable
private fun DepartmentOverviewContent(
  state: ManagerUiState,
  onOpenMembers: () -> Unit,
  onOpenStructure: () -> Unit,
) {
  val summary = state.dashboard?.departmentSummary
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (summary != null) {
      item {
        NexCard(contentPadding = PaddingValues(16.dp)) {
          Text(summary.departmentName, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text("Kepala Departemen: ${summary.headName}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Spacer(modifier = Modifier.height(10.dp))
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexStatusBadge("Total: ${summary.totalHeadcount}", NexBadgeStyle.Info)
            NexStatusBadge("Aktif: ${summary.activeEmployees}", NexBadgeStyle.Success)
            NexStatusBadge("Kosong: ${summary.vacantPositions}", NexBadgeStyle.Warning)
          }
        }
      }
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Distribusi per Tim", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(6.dp))
          summary.teamDistribution.forEach { (team, count) ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(team, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              Text("$count orang", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
            }
          }
        }
      }
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Distribusi per Cabang", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(6.dp))
          summary.branchDistribution.forEach { (branch, count) ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(branch, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              Text("$count orang", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
            }
          }
        }
      }
      item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          NexOutlinedButton(text = "Struktur & Posisi", onClick = onOpenStructure, modifier = Modifier.weight(1f))
          NexOutlinedButton(text = "Daftar Anggota", onClick = onOpenMembers, modifier = Modifier.weight(1f))
        }
      }
    }
  }
}

@Composable
private fun DepartmentStructureContent(state: ManagerUiState) {
  val structure = state.structure ?: return
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("manager_structure_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (structure.isReadOnly) {
      item {
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("structure_readonly_banner"),
          backgroundColor = NexColors.InfoContainer,
          borderColor = NexColors.InfoBorder,
          contentPadding = PaddingValues(12.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.Info)
            Text("Struktur hanya-baca: perubahan organisasi memerlukan izin department.manage.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          }
        }
      }
    }
    items(structure.nodes, key = { it.id }) { node ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text(node.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${node.unitType} • Lead: ${node.leadName}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
          Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NexStatusBadge("${node.memberCount} anggota", NexBadgeStyle.Info)
            if (node.vacantCount > 0) NexStatusBadge("${node.vacantCount} kosong", NexBadgeStyle.Warning)
          }
        }
      }
    }
    if (structure.vacantPositions.isNotEmpty()) {
      item {
        NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(14.dp)) {
          Text("Posisi Kosong Saat Ini", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(4.dp))
          structure.vacantPositions.forEach { pos ->
            Text("• $pos", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
      }
    }
  }
}

@Composable
private fun DepartmentMembersContent(
  state: ManagerUiState,
  onQueryChange: (String) -> Unit,
  onTeamFilter: (String?) -> Unit,
  onBranchFilter: (String?) -> Unit,
  onLoadMore: () -> Unit,
  onSelectMember: (DepartmentMember) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("manager_members_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexSearchField(
        query = state.memberQuery,
        onQueryChange = onQueryChange,
        placeholder = "Cari nama, jabatan, atau NIP...",
        modifier = Modifier.testTag("manager_member_search"),
      )
    }
    item {
      Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterPill("Semua Tim", state.memberTeamFilter == null) { onTeamFilter(null) }
        state.availableTeams.forEach { team ->
          FilterPill(team, state.memberTeamFilter == team) { onTeamFilter(team) }
        }
      }
    }
    item {
      Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterPill("Semua Cabang", state.memberBranchFilter == null) { onBranchFilter(null) }
        state.availableBranches.forEach { branch ->
          FilterPill(branch, state.memberBranchFilter == branch) { onBranchFilter(branch) }
        }
      }
    }
    if (state.members.isEmpty()) {
      item {
        NexEmptyState(title = "Anggota Tidak Ditemukan", message = "Tidak ada anggota sesuai filter departemen saat ini.", icon = Icons.Outlined.GroupOff)
      }
    } else {
      items(state.members, key = { it.id }) { member ->
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("mgr_member_${member.id}"),
          contentPadding = PaddingValues(14.dp),
          onClick = { onSelectMember(member) },
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
              modifier = Modifier.size(42.dp).clip(CircleShape).background(NexColors.PrimaryContainer),
              contentAlignment = Alignment.Center,
            ) {
              Text(member.initials, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(member.fullName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              Text("${member.positionName} • ${member.teamName}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              Text("${member.reportingLineLabel} • ${member.branchName}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            }
            NexStatusBadge(if (member.isActive) "Aktif" else "Non-aktif", if (member.isActive) NexBadgeStyle.Success else NexBadgeStyle.Neutral)
          }
        }
      }
      if (state.memberHasMore) {
        item {
          NexOutlinedButton(text = "Muat Lebih Banyak", onClick = onLoadMore, modifier = Modifier.fillMaxWidth())
        }
      }
    }
  }
}

@Composable
fun DepartmentMemberDetailScreen(
  member: DepartmentMember,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("mgr_member_detail_back")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Text("Detail Anggota Departemen", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
    }
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        NexCard(contentPadding = PaddingValues(16.dp)) {
          Text(member.fullName, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text("${member.positionName} • ${member.employmentStatus}", style = MaterialTheme.typography.bodyMedium, color = NexColors.TextSecondary)
          Spacer(modifier = Modifier.height(6.dp))
          Text("NIP: ${member.employeeCode} • ${member.branchName}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          InfoLine("Tim", member.teamName)
          InfoLine("Atasan Langsung", member.managerName)
          InfoLine("Garis Pelaporan", member.reportingLineLabel)
          InfoLine("Email Kerja", member.workEmail)
          InfoLine("Tingkat Kehadiran", member.attendanceRatePercent?.let { "$it%" } ?: "Not Available")
          InfoLine("Progres Target", member.latestGoalProgressPercent?.let { "$it%" } ?: "Not Available")
        }
      }
      item {
        NexCard(backgroundColor = NexColors.SurfaceVariant, contentPadding = PaddingValues(12.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.TextSecondary)
            Text("Gaji pokok, slip gaji, nomor rekening, NIK KTP, dan pajak disembunyikan sesuai kebijakan least privilege Manager.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
      }
    }
  }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
  Surface(
    modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(NexRadius.Pill)).clickable(role = Role.Button, onClick = onClick),
    shape = RoundedCornerShape(NexRadius.Pill),
    color = if (selected) NexColors.PrimaryContainer else NexColors.Surface,
    border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
      color = if (selected) NexColors.PrimaryDark else NexColors.TextSecondary,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
      maxLines = 1,
    )
  }
}

@Composable
private fun InfoLine(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
  }
}
