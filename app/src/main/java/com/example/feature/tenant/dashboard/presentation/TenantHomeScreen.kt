package com.example.feature.tenant.dashboard.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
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
import com.example.feature.tenant.core.domain.AlertSeverity
import com.example.feature.tenant.presentation.TenantUiState

@Composable
fun TenantHomeScreen(
  state: TenantUiState,
  onNavigateAlert: (String, String) -> Unit,
  onOpenCompany: (String) -> Unit,
  onOpenUsers: (String) -> Unit,
  onOpenSubscription: (String) -> Unit,
  onOpenProfile: () -> Unit,
  modifier: Modifier = Modifier,
  personalAttendanceState: NexUiState? = null,
  onStartPersonalAttendance: () -> Unit = {},
  onOpenPersonalAttendanceHistory: () -> Unit = {},
  onOpenWorkLocations: (() -> Unit)? = null,
) {
  val ctx = state.context
  val dash = state.dashboard
  val initials = ctx.actorName.split(" ").take(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexEmployeeHeader(
      initials = initials,
      companyName = ctx.companyName,
      subtitle = "${ctx.persona.label} • ${ctx.persona.roleBadge}",
      hasUnreadNotifications = (dash?.alerts?.isNotEmpty() == true),
      onAvatarClick = onOpenProfile,
      onNotificationClick = { onOpenUsers("keamanan") },
    )

    if (dash == null) {
      NexLoadingState(message = "Memuat ringkasan tenant...")
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("tenant_home_list"),
        contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Hero Banner — Company Overview
        item {
          Box(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(NexRadius.Large + 2.dp))
                .background(Brush.linearGradient(listOf(NexColors.Primary, NexColors.PrimaryVariant, NexColors.PrimaryDark)))
                .padding(18.dp),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    text = "Tenant: ${ctx.tenantSlug} • Pratinjau Sintetis",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.88f),
                  )
                  Text(
                    text = "Halo, ${ctx.actorName}",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                  )
                  Text(
                    text = "${dash.company.legalName} • v${dash.company.version}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.9f),
                  )
                }
                NexStatusBadge(dash.subscription.status.label, NexBadgeStyle.Info)
              }
              Text(
                text = "Paket: ${dash.subscription.planName}",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
              )
              Text(
                text = "Supabase Live: BLOCKED • Tidak ada UI Platform Super Admin di Android",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.84f),
              )
            }
          }
        }

        // Company Overview Grid (2x3)
        if (personalAttendanceState != null) {
          item {
            NexPersonalAttendanceCard(
              uiState = personalAttendanceState,
              onPrimaryAction = onStartPersonalAttendance,
              onOpenHistory = onOpenPersonalAttendanceHistory,
              testTagPrefix = "tnt_personal_attendance",
              eligibilityReason =
                if (personalAttendanceState.employee.id.isBlank()) {
                  com.example.feature.attendance.core.AttendanceEligibilityReason.NOT_EMPLOYEE_LINKED
                } else {
                  com.example.feature.attendance.core.AttendanceEligibilityReason.ELIGIBLE
                },
              onManageLocations = onOpenWorkLocations,
            )
          }
        }
        if (onOpenWorkLocations != null) {
          item {
            NexCard(
              modifier = Modifier.fillMaxWidth().testTag("tenant_open_work_locations_card"),
              contentPadding = PaddingValues(12.dp),
              onClick = onOpenWorkLocations,
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    text = "Lokasi Kerja & Geofence",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = NexColors.TextPrimary,
                  )
                  Text(
                    text = "Kelola Kantor Pusat, Pabrik, Cabang, Gudang & radius absensi",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexColors.TextSecondary,
                  )
                }
                NexStatusBadge("Kelola", NexBadgeStyle.Info)
              }
            }
          }
        }
        item {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NexSectionHeader(title = "Ringkasan Perusahaan")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              TenantMetricTile("Pengguna Aktif", "${dash.activeUsersCount}", Modifier.weight(1f)) { onOpenUsers("pengguna") }
              TenantMetricTile("Undangan Pending", "${dash.invitedUsersCount}", Modifier.weight(1f)) { onOpenUsers("undangan") }
              TenantMetricTile("Cabang Aktif", "${dash.activeBranchesCount}", Modifier.weight(1f)) { onOpenCompany("cabang") }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              TenantMetricTile("Modul Aktif", "${dash.enabledModulesCount}/${dash.entitledModulesCount}", Modifier.weight(1f)) { onOpenSubscription("modul") }
              TenantMetricTile("Ditangguhkan", "${dash.suspendedUsersCount}", Modifier.weight(1f)) { onOpenUsers("pengguna") }
              TenantMetricTile("Keamanan", if (dash.securityScoreLabel.startsWith("Baik")) "Baik" else "Perlu Cek", Modifier.weight(1f)) { onOpenUsers("keamanan") }
            }
          }
        }

        // Usage Overview
        item {
          NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_usage_card"), contentPadding = PaddingValues(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
              NexSectionHeader(title = "Pemakaian & Kuota Tenant")
              dash.usageMetrics.forEach { metric ->
                val ratio = if (metric.limit > 0) (metric.used.toFloat() / metric.limit.toFloat()).coerceIn(0f, 1f) else 0f
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(metric.label, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = NexColors.TextPrimary)
                    Text("${metric.used} / ${metric.limit} ${metric.unit} (${metric.utilizationPercent}%)", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
                  }
                  LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                    color = if (ratio > 0.85f) NexColors.Warning else NexColors.Primary,
                    trackColor = NexColors.SurfaceVariant,
                  )
                }
              }
            }
          }
        }

        // Administrative Alerts (clickable!)
        item { NexSectionHeader(title = "Peringatan Administrasi") }
        items(dash.alerts, key = { it.id }) { alert ->
          val (bg, border, badge) =
            when (alert.severity) {
              AlertSeverity.CRITICAL -> Triple(NexColors.ErrorContainer, NexColors.ErrorBorder, NexBadgeStyle.Error)
              AlertSeverity.WARNING -> Triple(NexColors.WarningContainer, NexColors.WarningBorder, NexBadgeStyle.Warning)
              AlertSeverity.INFO -> Triple(NexColors.InfoContainer, NexColors.InfoBorder, NexBadgeStyle.Info)
            }
          NexCard(
            modifier = Modifier.fillMaxWidth().testTag("tenant_alert_${alert.id}"),
            backgroundColor = bg,
            borderColor = border,
            contentPadding = PaddingValues(12.dp),
            onClick = { onNavigateAlert(alert.targetRoute, alert.targetSubTab) },
          ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(alert.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text(alert.message, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text("Ketuk untuk membuka ->", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
              }
              NexStatusBadge(alert.severity.label, badge)
            }
          }
        }

        // Transparent Scope Note
        item {
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp), onClick = onOpenProfile) {
            Text("Batasan Kewenangan & Isolasi Data", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text(
              "Akses terbatas pada tenant ${ctx.tenantId}. Data gaji rinci (payroll.view_salary) tidak diberikan otomatis kepada Tenant Owner/Admin.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun TenantMetricTile(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
  NexCard(modifier = modifier, contentPadding = PaddingValues(10.dp), onClick = onClick) {
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
      Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark, maxLines = 1)
      Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1)
    }
  }
}
