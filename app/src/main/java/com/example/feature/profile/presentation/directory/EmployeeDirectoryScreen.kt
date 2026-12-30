package com.example.feature.profile.presentation.directory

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
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexSearchField
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.profile.domain.EmployeeDirectoryItem
import com.example.feature.profile.presentation.ProfileUiState

/**
 * Employee Directory displaying ONLY approved public fields.
 * Never exposes salary, NIK KTP, private home address, bank account,
 * personal documents, or health records.
 */
@Composable
fun EmployeeDirectoryScreen(
  state: ProfileUiState,
  onBack: () -> Unit,
  onQueryChange: (String) -> Unit,
  onSelectDept: (String?) -> Unit,
  onSelectBranch: (String?) -> Unit,
  onLoadMore: () -> Unit,
  onSelectMember: (EmployeeDirectoryItem?) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("directory_back_button")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column(modifier = Modifier.weight(1f)) {
        Text("Direktori Karyawan", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text(
          "${state.directoryTotalCount} rekan kerja • Data publik internal",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("directory_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      item {
        NexSearchField(
          query = state.directoryQuery,
          onQueryChange = onQueryChange,
          placeholder = "Cari nama, jabatan, atau divisi...",
          modifier = Modifier.testTag("directory_search_field"),
        )
      }

      item {
        FilterChipStrip(
          label = "Departemen",
          options = state.availableDepartments,
          selectedId = state.directoryDeptFilter,
          onSelect = onSelectDept,
          tagPrefix = "dir_dept_",
        )
      }

      item {
        FilterChipStrip(
          label = "Cabang",
          options = state.availableBranches,
          selectedId = state.directoryBranchFilter,
          onSelect = onSelectBranch,
          tagPrefix = "dir_branch_",
        )
      }

      if (state.directoryItems.isEmpty()) {
        item {
          NexEmptyState(
            title = "Karyawan Tidak Ditemukan",
            message = "Coba ubah kata kunci pencarian atau reset filter departemen/cabang.",
            icon = Icons.Outlined.SearchOff,
          )
        }
      } else {
        items(state.directoryItems, key = { it.id }) { member ->
          NexCard(
            modifier = Modifier.fillMaxWidth().testTag("directory_item_${member.id}"),
            contentPadding = PaddingValues(14.dp),
            onClick = { onSelectMember(member) },
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Box(
                modifier = Modifier.size(44.dp).clip(CircleShape).background(NexColors.PrimaryContainer),
                contentAlignment = Alignment.Center,
              ) {
                Text(member.initials, color = NexColors.Primary, fontWeight = FontWeight.Bold)
              }
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = member.fullName,
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                  color = NexColors.TextPrimary,
                )
                Text(
                  text = "${member.position} • ${member.departmentName}",
                  style = MaterialTheme.typography.bodySmall,
                  color = NexColors.TextSecondary,
                )
                Text(
                  text = "${member.branchName} • ${member.workEmail}",
                  style = MaterialTheme.typography.labelSmall,
                  color = NexColors.TextMuted,
                )
              }
            }
          }
        }

        if (state.directoryHasMore) {
          item {
            NexOutlinedButton(
              text = "Muat Lebih Banyak",
              onClick = onLoadMore,
              modifier = Modifier.fillMaxWidth(),
              testTag = "directory_load_more",
            )
          }
        }
      }

      item {
        Text(
          text = "Privasi dilindungi: gaji, NIK KTP, alamat pribadi, rekening bank, dokumen pribadi, dan data kesehatan tidak pernah ditampilkan di direktori.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
          modifier = Modifier.padding(top = 6.dp),
        )
      }
    }
  }

  val selected = state.selectedDirectoryMember
  if (selected != null) {
    EmployeePublicProfileSheet(member = selected, onDismiss = { onSelectMember(null) })
  }
}

@Composable
private fun FilterChipStrip(
  label: String,
  options: List<Pair<String, String>>,
  selectedId: String?,
  onSelect: (String?) -> Unit,
  tagPrefix: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
      color = NexColors.TextMuted,
    )
    FilterChipPill(
      text = "Semua",
      selected = selectedId == null,
      onClick = { onSelect(null) },
      testTag = "${tagPrefix}ALL",
    )
    options.forEach { (id, name) ->
      FilterChipPill(
        text = name,
        selected = selectedId == id,
        onClick = { onSelect(if (selectedId == id) null else id) },
        testTag = "$tagPrefix$id",
      )
    }
  }
}

@Composable
private fun FilterChipPill(text: String, selected: Boolean, onClick: () -> Unit, testTag: String) {
  Surface(
    modifier =
      Modifier.minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(NexRadius.Pill))
        .clickable(role = Role.Button, onClick = onClick)
        .testTag(testTag),
    shape = RoundedCornerShape(NexRadius.Pill),
    color = if (selected) NexColors.PrimaryContainer else NexColors.Surface,
    border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
  ) {
    Text(
      text = text,
      style =
        MaterialTheme.typography.labelMedium.copy(
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        ),
      color = if (selected) NexColors.PrimaryDark else NexColors.TextSecondary,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      maxLines = 1,
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmployeePublicProfileSheet(
  member: EmployeeDirectoryItem,
  onDismiss: () -> Unit,
) {
  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .padding(horizontal = NexSpacing.ScreenPadding)
          .padding(bottom = 24.dp)
          .testTag("directory_public_profile_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Box(
          modifier = Modifier.size(56.dp).clip(CircleShape).background(NexColors.Primary),
          contentAlignment = Alignment.Center,
        ) {
          Text(member.initials, color = Color.White, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Text(member.fullName, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text(member.position, style = MaterialTheme.typography.bodyMedium, color = NexColors.TextSecondary)
          NexStatusBadge("Profil Publik Internal", NexBadgeStyle.Info)
        }
      }

      Spacer(modifier = Modifier.height(2.dp))
      PublicDetailRow(Icons.Outlined.Business, "Departemen", member.departmentName)
      PublicDetailRow(Icons.Outlined.LocationOn, "Cabang / Lokasi", member.branchName)
      PublicDetailRow(Icons.Outlined.Email, "Email Kantor", member.workEmail)
      PublicDetailRow(Icons.Outlined.Call, "Ekstensi Kerja", member.workPhoneExt)

      NexSecondaryButton(text = "Tutup", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
  }
}

@Composable
private fun PublicDetailRow(icon: ImageVector, label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Icon(imageVector = icon, contentDescription = null, tint = NexColors.Primary, modifier = Modifier.size(18.dp))
    Column {
      Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = NexColors.TextPrimary)
    }
  }
}
