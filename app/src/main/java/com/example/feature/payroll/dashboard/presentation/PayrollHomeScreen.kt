package com.example.feature.payroll.dashboard.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import com.example.feature.payroll.core.domain.ExceptionSeverity
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.presentation.PayrollUiState

@Composable
fun PayrollHomeScreen(
  state: PayrollUiState,
  onOpenRunsTab: (String) -> Unit,
  onOpenComponentsTab: (String) -> Unit,
  onOpenReportsTab: (String) -> Unit,
  onOpenProfile: () -> Unit,
  modifier: Modifier = Modifier,
  personalAttendanceState: NexUiState? = null,
  onStartPersonalAttendance: () -> Unit = {},
  onOpenPersonalAttendanceHistory: () -> Unit = {},
) {
  val ctx = state.context
  val initials = ctx.actorName.split(" ").take(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")
  val sum = state.summary
  val activeRun = state.runs.firstOrNull()

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexEmployeeHeader(
      initials = initials,
      companyName = ctx.companyName,
      subtitle = "${ctx.persona.label} • ${ctx.persona.roleBadge}",
      hasUnreadNotifications = (sum?.exceptionCount ?: 0) > 0,
      onAvatarClick = onOpenProfile,
      onNotificationClick = { onOpenRunsTab("kalkulasi") },
    )

    if (sum == null) {
      NexLoadingState(message = "Memuat dashboard Payroll & Finance...")
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("payroll_home_list"),
        contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Hero Banner
        item {
          Box(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(NexRadius.Large + 2.dp))
                .background(Brush.linearGradient(listOf(NexColors.Primary, NexColors.PrimaryVariant, NexColors.PrimaryDark)))
                .padding(18.dp),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("Periode Aktif • ${sum.activePeriodName}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.88f))
                  Text("Halo, ${ctx.actorName}", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                  Text("Engine ${PayrollCalculationEngine.ENGINE_VERSION} • Pratinjau Sintetis (Supabase Live: BLOCKED)", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.9f))
                }
                NexStatusBadge(sum.activeRunStatus.label, NexBadgeStyle.Info)
              }
              Text(
                text = "Net Payroll: ${PayrollCalculationEngine.formatRupiah(sum.totalNet)}",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
              )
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
              testTagPrefix = "pay_personal_attendance",
            )
          }
        }
        item {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NexSectionHeader(title = "Ringkasan Payroll & Keuangan")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              PayrollMetricTile("Total Net", compactIdr(sum.totalNet), Modifier.weight(1f)) { onOpenRunsTab("kalkulasi") }
              PayrollMetricTile("Karyawan", "${sum.employeeCount}", Modifier.weight(1f)) { onOpenComponentsTab("profil") }
              PayrollMetricTile("Gross", compactIdr(sum.totalGross), Modifier.weight(1f)) { onOpenRunsTab("kalkulasi") }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              PayrollMetricTile("Potongan", compactIdr(sum.totalDeductions), Modifier.weight(1f)) { onOpenRunsTab("kalkulasi") }
              PayrollMetricTile("Pending Apr.", "${sum.pendingApprovalCount}", Modifier.weight(1f)) { onOpenRunsTab("approval") }
              PayrollMetricTile("Approved", "${sum.approvedCount}", Modifier.weight(1f)) { onOpenRunsTab("approval") }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              PayrollMetricTile("Paid", "${sum.paidCount}", Modifier.weight(1f)) { onOpenRunsTab("pembayaran") }
              PayrollMetricTile("Exception", "${sum.exceptionCount}", Modifier.weight(1f)) { onOpenRunsTab("kalkulasi") }
              PayrollMetricTile("Periode", "${state.periods.size}", Modifier.weight(1f)) { onOpenRunsTab("periode") }
            }
          }
        }

        // 10-Stage Payroll Status Pipeline
        item {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NexSectionHeader(title = "Alur Status Payroll")
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              PayrollStatus.entries.forEach { st ->
                val isCurrent = st == sum.activeRunStatus
                NexStatusBadge(
                  text = st.label,
                  style = if (isCurrent) NexBadgeStyle.Info else NexBadgeStyle.Neutral,
                )
              }
            }
          }
        }

        // Exceptions / Alerts (never hidden!)
        item { NexSectionHeader(title = "Peringatan & Exception Payroll") }
        val exceptions = activeRun?.exceptions.orEmpty()
        if (exceptions.isEmpty()) {
          item {
            NexCard(backgroundColor = NexColors.SuccessContainer, borderColor = NexColors.PrimaryBorder, contentPadding = PaddingValues(12.dp)) {
              Text("Tidak ada exception aktif pada periode berjalan.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
            }
          }
        } else {
          items(exceptions, key = { it.id }) { exc ->
            val (bg, border, badge) =
              when (exc.severity) {
                ExceptionSeverity.CRITICAL -> Triple(NexColors.ErrorContainer, NexColors.ErrorBorder, NexBadgeStyle.Error)
                ExceptionSeverity.WARNING -> Triple(NexColors.WarningContainer, NexColors.WarningBorder, NexBadgeStyle.Warning)
                ExceptionSeverity.INFO -> Triple(NexColors.InfoContainer, NexColors.InfoBorder, NexBadgeStyle.Info)
              }
            NexCard(
              modifier = Modifier.fillMaxWidth().testTag("payroll_exc_${exc.id}"),
              backgroundColor = bg,
              borderColor = border,
              contentPadding = PaddingValues(12.dp),
              onClick = { onOpenRunsTab("kalkulasi") },
            ) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text("${exc.type.label} • ${exc.employeeName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text(exc.message, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
                NexStatusBadge(exc.severity.label, badge)
              }
            }
          }
        }

        // Quick Audit / Compliance note
        item {
          NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp), onClick = { onOpenReportsTab("regulasi") }) {
            Text("Catatan Kepatuhan & Transparansi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text(
              "Pembayaran bank otomatis belum terintegrasi (hanya konfirmasi referensi manual & export file). Aturan BPJS/PPh 21 wajib diverifikasi konsultan pajak sebelum produksi.",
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
private fun PayrollMetricTile(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
  NexCard(modifier = modifier, contentPadding = PaddingValues(10.dp), onClick = onClick) {
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
      Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark, maxLines = 1)
      Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1)
    }
  }
}

private fun compactIdr(value: java.math.BigDecimal): String {
  val d = value.toDouble()
  return when {
    d >= 1_000_000_000 -> String.format(java.util.Locale.US, "Rp %.1fM", d / 1_000_000_000.0)
    d >= 1_000_000 -> String.format(java.util.Locale.US, "Rp %.1fjt", d / 1_000_000.0)
    else -> PayrollCalculationEngine.formatRupiah(value)
  }
}
