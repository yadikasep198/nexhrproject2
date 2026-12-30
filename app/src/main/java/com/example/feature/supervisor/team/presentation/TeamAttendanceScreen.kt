package com.example.feature.supervisor.team.presentation

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.supervisor.core.domain.TeamAttendanceItem
import com.example.feature.supervisor.core.domain.VerificationIntegrityStatus
import com.example.feature.supervisor.presentation.SupervisorUiState

@Composable
fun TeamAttendanceScreen(
  state: SupervisorUiState,
  onBack: () -> Unit,
  onSelectItem: (TeamAttendanceItem?) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("team_att_back_button")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column {
        Text("Monitoring Kehadiran Tim", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text("Hanya-baca • Perubahan wajib melalui alur koreksi resmi", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("team_attendance_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      items(state.attendanceItems, key = { it.id }) { item ->
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("team_att_${item.id}"),
          contentPadding = PaddingValues(14.dp),
          onClick = { onSelectItem(item) },
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(item.memberName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              Text("${item.shiftName}${if (item.isOvernightShift) " (+1)" else ""} • ${item.workplaceName}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              Text("In: ${item.checkInLabel ?: "--:--"} • Out: ${item.checkOutLabel ?: "--:--"} • ${item.geofenceLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            }
            NexStatusBadge(item.state.label, teamAttendanceBadgeStyle(item.state))
          }
          if (!item.anomalyNote.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            NexStatusBadge(item.anomalyNote, NexBadgeStyle.Warning)
          }
        }
      }
    }
  }

  val selected = state.selectedAttendanceItem
  if (selected != null) {
    TeamAttendanceDetailSheet(item = selected, onDismiss = { onSelectItem(null) })
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TeamAttendanceDetailSheet(item: TeamAttendanceItem, onDismiss: () -> Unit) {
  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding).padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(item.memberName, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        NexStatusBadge(
          text = item.verificationStatus.label,
          style =
            when (item.verificationStatus) {
              VerificationIntegrityStatus.VERIFIED -> NexBadgeStyle.Success
              VerificationIntegrityStatus.ANOMALY_FLAGGED -> NexBadgeStyle.Error
              else -> NexBadgeStyle.Warning
            },
        )
      }
      HorizontalDivider(color = NexColors.Border)
      RowLine("Shift", "${item.shiftName} (${item.shiftStart.format()}–${item.shiftEnd.format()}${if (item.isOvernightShift) " +1" else ""})")
      RowLine("Check-in", item.checkInLabel ?: "Belum ada")
      RowLine("Check-out", item.checkOutLabel ?: "Belum ada")
      RowLine("Keterlambatan", if (item.lateMinutes > 0) "${item.lateMinutes} menit" else "Tepat waktu")
      RowLine("Lokasi / Geofence", "${item.workplaceName} • ${item.geofenceLabel}")
      if (!item.anomalyNote.isNullOrBlank()) {
        RowLine("Catatan Anomali", item.anomalyNote)
      }
      Text(
        text = "Supervisor tidak dapat mengubah bukti kehadiran secara langsung. Koreksi wajib melalui pengajuan dengan jejak audit.",
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextMuted,
      )
      NexSecondaryButton(text = "Tutup", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
  }
}

@Composable
private fun RowLine(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
  }
}
