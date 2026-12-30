package com.example.feature.supervisor.team.presentation

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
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
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.supervisor.core.domain.TeamMember

/** Detail view showing ONLY Supervisor-permitted operational fields (zero PII/payroll leak). */
@Composable
fun EmployeeTeamDetailScreen(
  member: TeamMember,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("team_detail_back_button")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Text("Detail Anggota Tim", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("team_member_detail_screen"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        NexCard(
          backgroundColor = NexColors.PrimaryContainer,
          borderColor = NexColors.PrimaryBorder,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
              modifier = Modifier.size(56.dp).clip(CircleShape).background(NexColors.Primary),
              contentAlignment = Alignment.Center,
            ) {
              Text(member.initials, color = Color.White, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
              Text(member.fullName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              Text(member.position, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              NexStatusBadge(member.attendanceState.label, teamAttendanceBadgeStyle(member.attendanceState))
            }
          }
        }
      }

      item {
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Text("Informasi Operasional", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(8.dp))
          DetailPair("NIP", member.employeeCode)
          DetailPair("Status Kerja", member.employmentStatus)
          DetailPair("Departemen", member.departmentName)
          DetailPair("Cabang", member.branchName)
          DetailPair("Atasan Langsung", member.managerName)
          DetailPair("Email Kantor", member.workEmail)
          DetailPair("Shift Hari Ini", "${member.todayShiftName} (${member.todayShiftTimeRange})", divider = false)
        }
      }

      item {
        NexCard(
          backgroundColor = NexColors.SurfaceVariant,
          borderColor = NexColors.Border,
          contentPadding = PaddingValues(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "Akses Dibatasi: NIK KTP, nomor rekening, gaji, slip gaji, dokumen pribadi, dan data kesehatan disembunyikan sesuai prinsip least privilege.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }
    }
  }
}

@Composable
private fun DetailPair(label: String, value: String, divider: Boolean = true) {
  Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
  }
  if (divider) HorizontalDivider(color = NexColors.Border.copy(alpha = 0.6f))
}
