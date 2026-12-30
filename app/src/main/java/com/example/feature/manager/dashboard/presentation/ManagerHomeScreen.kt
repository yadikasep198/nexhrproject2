package com.example.feature.manager.dashboard.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.designsystem.components.employee.NexPersonalAttendanceCard
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.manager.core.domain.AlertSeverity
import com.example.feature.manager.core.domain.ManagerAlertTarget
import com.example.feature.manager.core.domain.ManagerKpiCardModel
import com.example.feature.manager.core.domain.ManagerPermissions
import com.example.feature.manager.presentation.ManagerUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerHomeScreen(
  state: ManagerUiState,
  onOpenOrg: () -> Unit,
  onOpenPerformance: () -> Unit,
  onOpenGoals: () -> Unit,
  onOpenWorkforce: () -> Unit,
  onOpenApprovals: () -> Unit,
  onOpenAnalytics: () -> Unit,
  onOpenProfile: () -> Unit,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
  personalAttendanceState: NexUiState? = null,
  onStartPersonalAttendance: () -> Unit = {},
  onOpenPersonalAttendanceHistory: () -> Unit = {},
) {
  val ctx = state.context
  val initials = ctx.managerName.split(" ").take(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")
  var selectedKpi by remember { mutableStateOf<ManagerKpiCardModel?>(null) }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexEmployeeHeader(
      initials = initials,
      companyName = ctx.companyName,
      subtitle = "Dept Manager • ${ctx.departmentName} • ${state.selectedPeriod}",
      hasUnreadNotifications = (state.dashboard?.pendingDecisions?.isNotEmpty() == true),
      onAvatarClick = onOpenProfile,
      onNotificationClick = onOpenApprovals,
    )

    when {
      state.isLoading && state.dashboard == null -> NexLoadingState(message = "Memuat dashboard departemen...")
      state.errorMessage != null && state.dashboard == null -> NexErrorState(message = state.errorMessage, onRetry = onRetry)
      else -> {
        val dash = state.dashboard ?: return@Column
        val dept = dash.departmentSummary
        val perf = dash.performanceOverview
        val wf = dash.workforceOverview

        LazyColumn(
          modifier = Modifier.fillMaxSize().testTag("manager_home_list"),
          contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          // Strategic Hero Header
          if (personalAttendanceState != null) {
            item {
              NexPersonalAttendanceCard(
                uiState = personalAttendanceState,
                onPrimaryAction = onStartPersonalAttendance,
                onOpenHistory = onOpenPersonalAttendanceHistory,
                testTagPrefix = "mgr_personal_attendance",
              )
            }
          }
          item {
            Box(
              modifier =
                Modifier.fillMaxWidth()
                  .clip(RoundedCornerShape(NexRadius.Large + 2.dp))
                  .background(Brush.linearGradient(listOf(NexColors.PrimaryDark, NexColors.PrimaryVariant, NexColors.Primary)))
                  .padding(18.dp)
            ) {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.Top,
                ) {
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(dash.operationalPeriodLabel, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.88f))
                    Text(
                      text = "Halo, ${ctx.managerName}",
                      style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                      color = Color.White,
                    )
                    Text(
                      text = "${dept.departmentName} • ${dept.teamCount} tim • ${dept.branchCount} cabang",
                      style = MaterialTheme.typography.bodySmall,
                      color = Color.White.copy(alpha = 0.9f),
                    )
                  }
                  NexStatusBadge("Manager", NexBadgeStyle.Info)
                }
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = Color.White.copy(alpha = 0.14f),
                  border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                ) {
                  Text(
                    text = "${dash.dataSourceLabel} • Ketuk KPI untuk definisi metrik",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                  )
                }
              }
            }
          }

          // 6 Strategic KPI Cards (2 x 3 grid via rows for crisp 360dp fit)
          item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              NexSectionHeader(title = "KPI Strategis Departemen")
              dash.kpis.chunked(2).forEach { rowItems ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                  rowItems.forEach { kpi ->
                    ManagerKpiTile(
                      kpi = kpi,
                      onClick = { selectedKpi = kpi },
                      modifier = Modifier.weight(1f),
                    )
                  }
                  if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
              }
            }
          }

          // Quick Actions (permission-gated)
          item {
            val actions = buildList {
              if (ctx.hasPermission(ManagerPermissions.DEPARTMENT_MEMBERS_VIEW)) {
                add(NexQuickAccessItem("mgr_team", "Lihat Tim", Icons.Outlined.Group, NexColors.Primary, onOpenOrg))
              }
              if (ctx.hasPermission(ManagerPermissions.PERFORMANCE_REVIEW_VIEW)) {
                add(NexQuickAccessItem("mgr_rev", "Evaluasi", Icons.Outlined.StarOutline, NexColors.Secondary, onOpenPerformance))
              }
              if (ctx.hasPermission(ManagerPermissions.PERFORMANCE_GOAL_VIEW)) {
                add(NexQuickAccessItem("mgr_goal", "Target", Icons.Outlined.Flag, NexColors.Purple, onOpenGoals))
              }
              if (ctx.hasPermission(ManagerPermissions.WORKFORCE_PLANNING_VIEW)) {
                add(NexQuickAccessItem("mgr_wf", "Tenaga", Icons.Outlined.Groups, NexColors.TealAccent, onOpenWorkforce))
              }
              if (ctx.hasPermission(ManagerPermissions.APPROVAL_VIEW)) {
                add(NexQuickAccessItem("mgr_apr", "Approval", Icons.Outlined.FactCheck, NexColors.Warning, onOpenApprovals))
              }
              if (ctx.hasPermission(ManagerPermissions.ANALYTICS_VIEW)) {
                add(NexQuickAccessItem("mgr_rep", "Laporan", Icons.Outlined.Assessment, NexColors.PrimaryDark, onOpenAnalytics))
              }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
              NexSectionHeader(title = "Akses Cepat Manager")
              NexQuickAccessGrid(items = actions, columns = 3)
            }
          }

          // 1. Department Overview
          item {
            NexCard(
              modifier = Modifier.fillMaxWidth().testTag("manager_dept_overview_card"),
              contentPadding = PaddingValues(14.dp),
              onClick = onOpenOrg,
            ) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Department Overview", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                NexStatusBadge(dept.workforceStatusLabel, NexBadgeStyle.Info)
              }
              Spacer(modifier = Modifier.height(6.dp))
              Text("Total ${dept.totalHeadcount} anggota • ${dept.activeEmployees} aktif • ${dept.vacantPositions} posisi kosong", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              Spacer(modifier = Modifier.height(6.dp))
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dept.teamDistribution.take(3).forEach { (team, count) ->
                  NexStatusBadge("$team: $count", NexBadgeStyle.Neutral)
                }
              }
            }
          }

          // 2. Performance Overview
          item {
            NexCard(
              modifier = Modifier.fillMaxWidth().testTag("manager_perf_overview_card"),
              contentPadding = PaddingValues(14.dp),
              onClick = onOpenPerformance,
            ) {
              Text("Performance Overview", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              Spacer(modifier = Modifier.height(8.dp))
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniOverviewMetric("KPI", perf.kpiProgressPercent?.let { "$it%" } ?: "N/A", Modifier.weight(1f))
                MiniOverviewMetric("OKR", perf.okrProgressPercent?.let { "$it%" } ?: "N/A", Modifier.weight(1f))
                MiniOverviewMetric("Berisiko", "${perf.goalsAtRiskCount}", Modifier.weight(1f))
                MiniOverviewMetric("Review", "${perf.pendingReviewsCount}", Modifier.weight(1f))
              }
              Spacer(modifier = Modifier.height(6.dp))
              Text(perf.sourceNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            }
          }

          // 3. Workforce Overview
          item {
            NexCard(
              modifier = Modifier.fillMaxWidth().testTag("manager_workforce_overview_card"),
              contentPadding = PaddingValues(14.dp),
              onClick = onOpenWorkforce,
            ) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Workforce Overview", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                NexStatusBadge(wf.shortageRiskLabel, if (wf.staffingGap > 0) NexBadgeStyle.Warning else NexBadgeStyle.Success)
              }
              Spacer(modifier = Modifier.height(6.dp))
              Text("Aktif ${wf.activeHeadcount}/${wf.plannedHeadcount} terencana • Gap ${wf.staffingGap} posisi • ${wf.openRequisitions} requisition aktif", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              Text("Kapasitas: ${wf.capacityUtilizationPercent?.let { "$it%" } ?: "Not Available"}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            }
          }

          // 4. Operational Alerts (Severity: Informational / Warning / Critical)
          if (dash.alerts.isNotEmpty()) {
            item { NexSectionHeader(title = "Operational Alerts") }
            items(dash.alerts, key = { it.id }) { alert ->
              val (bg, border, badgeStyle) =
                when (alert.severity) {
                  AlertSeverity.CRITICAL -> Triple(NexColors.ErrorContainer, NexColors.ErrorBorder, NexBadgeStyle.Error)
                  AlertSeverity.WARNING -> Triple(NexColors.WarningContainer, NexColors.WarningBorder, NexBadgeStyle.Warning)
                  AlertSeverity.INFORMATIONAL -> Triple(NexColors.InfoContainer, NexColors.InfoBorder, NexBadgeStyle.Info)
                }
              NexCard(
                modifier = Modifier.fillMaxWidth().testTag("mgr_alert_${alert.id}"),
                backgroundColor = bg,
                borderColor = border,
                contentPadding = PaddingValues(12.dp),
                onClick = {
                  when (alert.target) {
                    ManagerAlertTarget.ORGANIZATION -> onOpenOrg()
                    ManagerAlertTarget.PERFORMANCE -> onOpenPerformance()
                    ManagerAlertTarget.WORKFORCE -> onOpenWorkforce()
                    ManagerAlertTarget.APPROVALS -> onOpenApprovals()
                    ManagerAlertTarget.ANALYTICS -> onOpenAnalytics()
                  }
                },
              ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(alert.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                    Text(alert.detail, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                    Text("Basis data: ${alert.dataBasis}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                  }
                  NexStatusBadge(alert.severity.label, badgeStyle)
                }
              }
            }
          }

          // 5. Pending Decisions
          item {
            NexSectionHeader(title = "Pending Decisions", actionText = "Semua", onActionClick = onOpenApprovals)
          }
          items(dash.pendingDecisions.take(3), key = { it.id }) { decision ->
            NexCard(
              modifier = Modifier.fillMaxWidth().testTag("mgr_pending_${decision.id}"),
              contentPadding = PaddingValues(14.dp),
              onClick = onOpenApprovals,
            ) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(decision.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text("${decision.category.label} • ${decision.periodOrDateLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
                NexStatusBadge(decision.status.label, NexBadgeStyle.Warning)
              }
            }
          }
        }
      }
    }
  }

  val kpiDetail = selectedKpi
  if (kpiDetail != null) {
    NexBottomSheet(onDismissRequest = { selectedKpi = null }) {
      Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(kpiDetail.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("${kpiDetail.valueLabel} • Periode ${kpiDetail.periodLabel}", style = MaterialTheme.typography.titleMedium, color = NexColors.PrimaryDark)
        Text("Definisi Metrik:", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text(kpiDetail.metricDefinition, style = MaterialTheme.typography.bodyMedium, color = NexColors.TextSecondary)
        if (kpiDetail.trendLabel != null) {
          NexStatusBadge("Tren: ${kpiDetail.trendLabel}", if (kpiDetail.isPositiveTrend == true) NexBadgeStyle.Success else NexBadgeStyle.Neutral)
        }
        Spacer(modifier = Modifier.height(6.dp))
      }
    }
  }
}

@Composable
private fun ManagerKpiTile(
  kpi: ManagerKpiCardModel,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  NexCard(
    modifier = modifier.clickable(onClick = onClick).testTag("mgr_kpi_${kpi.id}"),
    contentPadding = PaddingValues(12.dp),
  ) {
    Text(kpi.title, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1)
    Spacer(modifier = Modifier.height(4.dp))
    Text(kpi.valueLabel, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
    Text(kpi.trendLabel ?: kpi.periodLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary, maxLines = 1)
  }
}

@Composable
private fun MiniOverviewMetric(label: String, value: String, modifier: Modifier = Modifier) {
  Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
    Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1)
  }
}
