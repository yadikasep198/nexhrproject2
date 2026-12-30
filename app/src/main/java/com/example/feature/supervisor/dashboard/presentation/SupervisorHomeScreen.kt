package com.example.feature.supervisor.dashboard.presentation

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.employee.NexEmployeeHeader
import com.example.core.designsystem.components.employee.NexQuickAccessGrid
import com.example.core.designsystem.components.employee.NexQuickAccessItem
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.designsystem.components.employee.NexPersonalAttendanceCard
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.supervisor.core.domain.SupervisorAttentionTarget
import com.example.feature.supervisor.core.domain.SupervisorPermissions
import com.example.feature.supervisor.presentation.SupervisorUiState

@Composable
fun SupervisorHomeScreen(
  state: SupervisorUiState,
  onOpenTeam: () -> Unit,
  onOpenAttendance: () -> Unit,
  onOpenSchedule: () -> Unit,
  onOpenApprovals: () -> Unit,
  onOpenOvertime: () -> Unit,
  onOpenReports: () -> Unit,
  onOpenAnnouncements: () -> Unit,
  onOpenProfile: () -> Unit,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
  personalAttendanceState: NexUiState? = null,
  onStartPersonalAttendance: () -> Unit = {},
  onOpenPersonalAttendanceHistory: () -> Unit = {},
) {
  val ctx = state.context
  val initials =
    ctx.supervisorName.split(" ").take(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexEmployeeHeader(
      initials = initials,
      companyName = ctx.companyName,
      subtitle = "Supervisor • ${ctx.departmentName} • ${ctx.branchName}",
      hasUnreadNotifications = (state.dashboard?.pendingApprovalCount ?: 0) > 0,
      onAvatarClick = onOpenProfile,
      onNotificationClick = onOpenApprovals,
    )

    when {
      state.isLoading && state.dashboard == null -> NexLoadingState(message = "Memuat dashboard supervisor...")
      state.errorMessage != null && state.dashboard == null ->
        NexErrorState(message = state.errorMessage, onRetry = onRetry)
      else -> {
        val dash = state.dashboard ?: return@Column
        val sum = dash.summary

        LazyColumn(
          modifier = Modifier.fillMaxSize().testTag("supervisor_home_list"),
          contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          // Personal Attendance (shared canonical widget across all 6 roles)
          if (personalAttendanceState != null) {
            item {
              NexPersonalAttendanceCard(
                uiState = personalAttendanceState,
                onPrimaryAction = onStartPersonalAttendance,
                onOpenHistory = onOpenPersonalAttendanceHistory,
                testTagPrefix = "sup_personal_attendance",
              )
            }
          }
          // Operational Hero Banner
          item {
            Box(
              modifier =
                Modifier.fillMaxWidth()
                  .clip(RoundedCornerShape(NexRadius.Large + 2.dp))
                  .background(Brush.linearGradient(listOf(NexColors.Primary, NexColors.PrimaryVariant, NexColors.PrimaryDark)))
                  .padding(18.dp)
            ) {
              Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.Top,
                ) {
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(dash.operationalDateLabel, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.88f))
                    Text(
                      text = "Halo, ${ctx.supervisorName}",
                      style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                      color = Color.White,
                    )
                    Text(
                      text = "Cakupan: ${ctx.scopeType.label} • ${sum.totalMembers} anggota",
                      style = MaterialTheme.typography.bodySmall,
                      color = Color.White.copy(alpha = 0.9f),
                    )
                  }
                  NexStatusBadge("Supervisor", NexBadgeStyle.Info)
                }

                // 6 KPI tiles (2 rows x 3 columns)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  HeroMiniStat("Total", "${sum.totalMembers}", Modifier.weight(1f))
                  HeroMiniStat("Hadir", "${sum.presentCount}", Modifier.weight(1f))
                  HeroMiniStat("Terlambat", "${sum.lateCount}", Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  HeroMiniStat("Izin/Cuti", "${sum.leaveOrPermitCount}", Modifier.weight(1f))
                  HeroMiniStat("Belum Check-in", "${sum.notCheckedInCount}", Modifier.weight(1f))
                  HeroMiniStat("Tidak Hadir", "${sum.absentCount}", Modifier.weight(1f))
                }
              }
            }
          }

          // Quick Actions
          item {
            val actions = buildList {
              add(NexQuickAccessItem("sup_team", "Tim", Icons.Outlined.Group, NexColors.Primary, onOpenTeam))
              add(NexQuickAccessItem("sup_sched", "Jadwal", Icons.Outlined.CalendarMonth, NexColors.Secondary, onOpenSchedule))
              add(NexQuickAccessItem("sup_apr", "Approval", Icons.Outlined.FactCheck, NexColors.Warning, onOpenApprovals))
              add(NexQuickAccessItem("sup_att", "Kehadiran", Icons.Outlined.CheckCircle, NexColors.TealAccent, onOpenAttendance))
              if (ctx.hasPermission(SupervisorPermissions.OVERTIME_VIEW_TEAM)) {
                add(NexQuickAccessItem("sup_ot", "Lembur", Icons.Outlined.Schedule, NexColors.Purple, onOpenOvertime))
              }
              if (ctx.hasPermission(SupervisorPermissions.TEAM_REPORT_VIEW)) {
                add(NexQuickAccessItem("sup_rep", "Laporan", Icons.Outlined.Assessment, NexColors.PrimaryDark, onOpenReports))
              }
              if (ctx.hasPermission(SupervisorPermissions.ANNOUNCEMENT_VIEW)) {
                add(NexQuickAccessItem("sup_ann", "Info", Icons.Outlined.Campaign, NexColors.Rose, onOpenAnnouncements))
              }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
              NexSectionHeader(title = "Akses Cepat Supervisor")
              NexQuickAccessGrid(items = actions, columns = 4)
            }
          }

          // Perlu Perhatian
          if (dash.alerts.isNotEmpty()) {
            item { NexSectionHeader(title = "Perlu Perhatian") }
            items(dash.alerts, key = { it.id }) { alert ->
              NexCard(
                modifier = Modifier.fillMaxWidth().testTag("sup_alert_${alert.id}"),
                backgroundColor = NexColors.WarningContainer,
                borderColor = NexColors.WarningBorder,
                contentPadding = PaddingValues(14.dp),
                onClick = {
                  when (alert.targetCategory) {
                    SupervisorAttentionTarget.TEAM_ATTENDANCE -> onOpenAttendance()
                    SupervisorAttentionTarget.SCHEDULE_ROSTER -> onOpenSchedule()
                    else -> onOpenApprovals()
                  }
                },
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(alert.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                    Text(alert.subtitle, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  }
                  NexStatusBadge(alert.severityLabel, NexBadgeStyle.Warning)
                }
              }
            }
          }

          // Jadwal Hari Ini
          item {
            NexSectionHeader(title = "Jadwal Hari Ini", actionText = "Semua", onActionClick = onOpenSchedule)
          }
          items(dash.todaySchedulePreview, key = { it.id }) { sched ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(sched.memberName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text("${sched.shiftName} • ${sched.timeRangeLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  Text(sched.branchName, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                }
                NexStatusBadge(
                  text = sched.statusLabel,
                  style =
                    when {
                      sched.isVacant -> NexBadgeStyle.Warning
                      sched.statusLabel == "Hadir" -> NexBadgeStyle.Success
                      sched.statusLabel == "Terlambat" -> NexBadgeStyle.Warning
                      else -> NexBadgeStyle.Info
                    },
                )
              }
            }
          }

          // Ringkasan Mingguan
          item {
            val wk = dash.weeklySummary
            NexCard(modifier = Modifier.fillMaxWidth().testTag("supervisor_weekly_card")) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Ringkasan Mingguan", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                NexStatusBadge(wk.periodLabel, NexBadgeStyle.Neutral)
              }
              Spacer(modifier = Modifier.height(10.dp))
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WeeklyMetric("Kehadiran", "${wk.attendanceRatePercent}%", Modifier.weight(1f))
                WeeklyMetric("Terlambat", "${wk.lateIncidents}x", Modifier.weight(1f))
                WeeklyMetric("Lembur", wk.overtimeHoursLabel, Modifier.weight(1f))
                WeeklyMetric("Absen", "${wk.absenceCount}", Modifier.weight(1f))
              }
              Spacer(modifier = Modifier.height(8.dp))
              Text(wk.sourceLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun HeroMiniStat(label: String, value: String, modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(12.dp),
    color = Color.White.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
  ) {
    Column(
      modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
      Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.88f), maxLines = 1)
    }
  }
}

@Composable
private fun WeeklyMetric(label: String, value: String, modifier: Modifier = Modifier) {
  Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
    Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1)
  }
}
