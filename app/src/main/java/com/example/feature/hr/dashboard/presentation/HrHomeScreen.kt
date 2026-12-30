package com.example.feature.hr.dashboard.presentation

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
import androidx.compose.material3.MaterialTheme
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
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.designsystem.components.employee.NexPersonalAttendanceCard
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.hr.core.domain.HrAlertSeverity
import com.example.feature.hr.core.domain.HrAlertTarget
import com.example.feature.hr.presentation.HrUiState

@Composable
fun HrHomeScreen(
  state: HrUiState,
  onOpenEmployees: () -> Unit,
  onOpenProcessTab: (String) -> Unit,
  onOpenOrgTab: (String) -> Unit,
  onOpenProfile: () -> Unit,
  modifier: Modifier = Modifier,
  personalAttendanceState: NexUiState? = null,
  onStartPersonalAttendance: () -> Unit = {},
  onOpenPersonalAttendanceHistory: () -> Unit = {},
) {
  val ctx = state.context
  val initials = ctx.actorName.split(" ").take(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")
  val dash = state.dashboard

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexEmployeeHeader(
      initials = initials,
      companyName = ctx.companyName,
      subtitle = "${ctx.activeRole.displayName} • ${if (ctx.isCompanyWideScope) "Perusahaan" else "Cabang & Dept Terbatas"}",
      hasUnreadNotifications = (dash?.summary?.pendingHrRequestsCount ?: 0) > 0,
      onAvatarClick = onOpenProfile,
      onNotificationClick = { onOpenProcessTab("proses") },
    )

    if (dash == null) {
      NexLoadingState(message = "Memuat dashboard HR...")
    } else {
      val sum = dash.summary
      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("hr_home_list"),
        contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Hero banner
        item {
          Box(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(NexRadius.Large + 2.dp))
                .background(Brush.linearGradient(listOf(NexColors.Primary, NexColors.PrimaryVariant, NexColors.PrimaryDark)))
                .padding(18.dp)
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(sum.periodLabel, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.88f))
                  Text("Halo, ${ctx.actorName}", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                  Text("${ctx.activeRole.displayName} • ${sum.sourceLabel}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.9f))
                }
                NexStatusBadge(if (ctx.isCompanyWideScope) "HR Manager" else "HR Admin", NexBadgeStyle.Info)
              }
            }
          }
        }

        // 9 Summary Cards (3x3 clean grid)
        if (personalAttendanceState != null) {
          item {
            NexPersonalAttendanceCard(
              uiState = personalAttendanceState,
              onPrimaryAction = onStartPersonalAttendance,
              onOpenHistory = onOpenPersonalAttendanceHistory,
              testTagPrefix = "hr_personal_attendance",
            )
          }
        }
        item {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NexSectionHeader(title = "Ringkasan Administrasi HR")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              SummaryTile("Total", "${sum.totalEmployees}", Modifier.weight(1f), onOpenEmployees)
              SummaryTile("Aktif", "${sum.activeEmployees}", Modifier.weight(1f), onOpenEmployees)
              SummaryTile("Baru", "${sum.newHiresCount}", Modifier.weight(1f), onOpenEmployees)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              SummaryTile("Nonaktif", "${sum.inactiveEmployees}", Modifier.weight(1f), onOpenEmployees)
              SummaryTile("Kontrak Exp.", "${sum.expiringContractsCount}", Modifier.weight(1f)) { onOpenProcessTab("kontrak") }
              SummaryTile("Dok. Exp.", "${sum.expiringDocumentsCount}", Modifier.weight(1f)) { onOpenProcessTab("dokumen") }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              SummaryTile("Onboarding", "${sum.activeOnboardingCount}", Modifier.weight(1f)) { onOpenProcessTab("onboarding") }
              SummaryTile("Offboarding", "${sum.activeOffboardingCount}", Modifier.weight(1f)) { onOpenProcessTab("offboarding") }
              SummaryTile("Pending HR", "${sum.pendingHrRequestsCount}", Modifier.weight(1f)) { onOpenProcessTab("proses") }
            }
          }
        }

        // HR Alerts
        if (dash.alerts.isNotEmpty()) {
          item { NexSectionHeader(title = "Peringatan HR") }
          items(dash.alerts, key = { it.id }) { alert ->
            val (bg, border, badge) =
              when (alert.severity) {
                HrAlertSeverity.CRITICAL -> Triple(NexColors.ErrorContainer, NexColors.ErrorBorder, NexBadgeStyle.Error)
                HrAlertSeverity.WARNING -> Triple(NexColors.WarningContainer, NexColors.WarningBorder, NexBadgeStyle.Warning)
                HrAlertSeverity.INFO -> Triple(NexColors.InfoContainer, NexColors.InfoBorder, NexBadgeStyle.Info)
              }
            NexCard(
              modifier = Modifier.fillMaxWidth().testTag("hr_alert_${alert.id}"),
              backgroundColor = bg,
              borderColor = border,
              contentPadding = PaddingValues(12.dp),
              onClick = {
                when (alert.target) {
                  HrAlertTarget.EMPLOYEES -> onOpenEmployees()
                  HrAlertTarget.CONTRACTS -> onOpenProcessTab("kontrak")
                  HrAlertTarget.DOCUMENTS -> onOpenProcessTab("dokumen")
                  HrAlertTarget.ONBOARDING -> onOpenProcessTab("onboarding")
                  HrAlertTarget.OFFBOARDING -> onOpenProcessTab("offboarding")
                  HrAlertTarget.PROCESSES -> onOpenProcessTab("proses")
                  HrAlertTarget.ANALYTICS -> onOpenOrgTab("analitik")
                }
              },
            ) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(alert.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text(alert.detail, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
                NexStatusBadge(alert.severity.label, badge)
              }
            }
          }
        }

        // Recent Activity
        item { NexSectionHeader(title = "Aktivitas HR Terbaru") }
        items(dash.activities, key = { it.id }) { act ->
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
            Text("${act.actorName} • ${act.actionLabel}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${act.objectLabel} • ${act.timestampLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
      }
    }
  }
}

@Composable
private fun SummaryTile(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
  NexCard(modifier = modifier, contentPadding = PaddingValues(10.dp), onClick = onClick) {
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
      Text(value, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
      Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1)
    }
  }
}
