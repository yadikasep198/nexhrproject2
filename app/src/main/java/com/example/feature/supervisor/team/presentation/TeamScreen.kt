package com.example.feature.supervisor.team.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GroupOff
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.supervisor.core.domain.TeamAttendanceState
import com.example.feature.supervisor.core.domain.TeamMember
import com.example.feature.supervisor.presentation.SupervisorUiState

@Composable
fun TeamScreen(
  state: SupervisorUiState,
  onQueryChange: (String) -> Unit,
  onStatusFilter: (TeamAttendanceState?) -> Unit,
  onShiftFilter: (String?) -> Unit,
  onLoadMore: () -> Unit,
  onSelectMember: (TeamMember) -> Unit,
  onOpenAttendanceMonitor: () -> Unit,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Tim Saya", onRefreshClick = onRefresh)

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("supervisor_team_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      item {
        NexOutlinedButton(
          text = "Pantau Kehadiran Tim",
          leadingIcon = Icons.Outlined.Visibility,
          onClick = onOpenAttendanceMonitor,
          modifier = Modifier.fillMaxWidth(),
          testTag = "team_open_attendance_button",
        )
      }

      item {
        NexSearchField(
          query = state.teamQuery,
          onQueryChange = onQueryChange,
          placeholder = "Cari nama, jabatan, atau NIP...",
          modifier = Modifier.testTag("team_search_field"),
        )
      }

      item {
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TeamFilterPill("Semua", state.teamStatusFilter == null, { onStatusFilter(null) }, "team_filter_ALL")
          listOf(
            TeamAttendanceState.PRESENT,
            TeamAttendanceState.LATE,
            TeamAttendanceState.LEAVE_OR_PERMIT,
            TeamAttendanceState.NOT_CHECKED_IN,
            TeamAttendanceState.ABSENT,
          ).forEach { st ->
            TeamFilterPill(
              text = st.label,
              selected = state.teamStatusFilter == st,
              onClick = { onStatusFilter(if (state.teamStatusFilter == st) null else st) },
              testTag = "team_filter_${st.name}",
            )
          }
        }
      }

      if (state.availableShifts.isNotEmpty()) {
        item {
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Shift:", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            TeamFilterPill("Semua", state.teamShiftFilter == null, { onShiftFilter(null) }, "team_shift_ALL")
            state.availableShifts.forEach { shift ->
              TeamFilterPill(shift, state.teamShiftFilter == shift, { onShiftFilter(if (state.teamShiftFilter == shift) null else shift) }, "team_shift_$shift")
            }
          }
        }
      }

      if (state.teamMembers.isEmpty()) {
        item {
          NexEmptyState(
            title = "Anggota Tidak Ditemukan",
            message = "Tidak ada anggota dalam lingkup tim Anda yang cocok dengan filter.",
            icon = Icons.Outlined.GroupOff,
          )
        }
      } else {
        items(state.teamMembers, key = { it.id }) { member ->
          NexCard(
            modifier = Modifier.fillMaxWidth().testTag("team_member_${member.id}"),
            contentPadding = PaddingValues(14.dp),
            onClick = { onSelectMember(member) },
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
              Box(
                modifier = Modifier.size(44.dp).clip(CircleShape).background(NexColors.PrimaryContainer),
                contentAlignment = Alignment.Center,
              ) {
                Text(member.initials, color = NexColors.Primary, fontWeight = FontWeight.Bold)
              }
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(member.fullName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text("${member.position} • ${member.departmentName}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text("${member.todayShiftName} (${member.todayShiftTimeRange})", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
              NexStatusBadge(member.attendanceState.label, teamAttendanceBadgeStyle(member.attendanceState))
            }
          }
        }

        if (state.teamHasMore) {
          item {
            NexOutlinedButton(text = "Muat Lebih Banyak", onClick = onLoadMore, modifier = Modifier.fillMaxWidth())
          }
        }
      }

      item {
        Text(
          text = "Privasi terjaga: gaji, NIK KTP, rekening bank, dokumen pribadi, dan data kesehatan tidak ditampilkan kepada Supervisor tanpa izin khusus.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
          modifier = Modifier.padding(top = 4.dp),
        )
      }
    }
  }
}

@Composable
private fun TeamFilterPill(text: String, selected: Boolean, onClick: () -> Unit, testTag: String) {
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
      style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
      color = if (selected) NexColors.PrimaryDark else NexColors.TextSecondary,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      maxLines = 1,
    )
  }
}

internal fun teamAttendanceBadgeStyle(state: TeamAttendanceState): NexBadgeStyle =
  when (state) {
    TeamAttendanceState.PRESENT -> NexBadgeStyle.Success
    TeamAttendanceState.LATE -> NexBadgeStyle.Warning
    TeamAttendanceState.LEAVE_OR_PERMIT -> NexBadgeStyle.Info
    TeamAttendanceState.NOT_CHECKED_IN, TeamAttendanceState.OFF -> NexBadgeStyle.Neutral
    TeamAttendanceState.ABSENT -> NexBadgeStyle.Error
  }
