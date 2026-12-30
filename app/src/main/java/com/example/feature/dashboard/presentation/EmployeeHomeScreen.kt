package com.example.feature.dashboard.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.employee.NexAttendanceAction
import com.example.core.designsystem.components.employee.NexEmployeeHeader
import com.example.core.designsystem.components.employee.NexLeaveSummaryCard
import com.example.core.designsystem.components.employee.NexPayrollSummary
import com.example.core.designsystem.components.employee.NexQuickAccessGrid
import com.example.core.designsystem.components.employee.NexQuickAccessItem
import com.example.core.designsystem.components.employee.NexShiftInfo
import com.example.core.designsystem.components.employee.NexWorkStatusCard
import com.example.core.designsystem.components.navigation.NexBottomNavTab
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.model.DataViewState
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.employee.presentation.ProfileSubDestination

/**
 * PHASE UI-01C canonical EmployeeHomeScreen faithful to Screenshot 1.
 * Reads all state from NexUiState (powered by repository + AttendanceFlowState machine).
 */
@Composable
fun EmployeeHomeScreen(
  uiState: NexUiState,
  onNavigateTab: (NexBottomNavTab) -> Unit,
  onStartAttendanceAction: () -> Unit,
  onOpenHomeModal: (HomeModalDestination) -> Unit,
  onOpenProfileSub: (ProfileSubDestination) -> Unit,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
  unreadInboxCount: Int = uiState.unreadInboxCount,
  annualLeaveAvailable: Int? = null,
  annualLeaveTotal: Int? = null,
  onOpenExperienceHub: () -> Unit = {},
  onOpenSmartSearch: () -> Unit = {},
) {
  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexEmployeeHeader(
      initials = uiState.employee.initials,
      companyName = uiState.tenant.companyName,
      subtitle = "${uiState.employee.department} • NIP ${uiState.employee.nip}",
      hasUnreadNotifications = unreadInboxCount > 0,
      onAvatarClick = { onNavigateTab(NexBottomNavTab.PROFIL) },
      onNotificationClick = { onNavigateTab(NexBottomNavTab.MASUK) },
    )

    when (uiState.dataViewState) {
      DataViewState.LOADING -> NexLoadingState(modifier = Modifier.padding(top = 64.dp))
      DataViewState.ERROR ->
        NexErrorState(
          message = "Tidak dapat terhubung ke layanan NexHR. Coba muat ulang tampilan.",
          onRetry = onRetry,
          modifier = Modifier.padding(top = 48.dp),
        )
      DataViewState.EMPTY ->
        NexEmptyState(
          title = "Belum ada data kehadiran",
          message = "Data tenant dan riwayat karyawan belum tersedia pada sesi ini.",
          actionText = "Muat Pratinjau",
          onAction = onRetry,
          modifier = Modifier.padding(top = 48.dp),
        )
      DataViewState.SUCCESS -> {
        val quickItems =
          listOf(
            NexQuickAccessItem("absensi", "Absensi", Icons.Outlined.Schedule, NexColors.Primary) {
              onNavigateTab(NexBottomNavTab.ABSENSI)
            },
            NexQuickAccessItem("cuti", "Cuti", Icons.Outlined.CalendarMonth, NexColors.Secondary) {
              onNavigateTab(NexBottomNavTab.CUTI)
            },
            NexQuickAccessItem("slip", "Slip Gaji", Icons.Outlined.AccountBalanceWallet, NexColors.Warning) {
              onOpenHomeModal(HomeModalDestination.PAYSLIP)
            },
            NexQuickAccessItem("klaim", "Klaim", Icons.Outlined.ReceiptLong, NexColors.Purple) {
              onOpenHomeModal(HomeModalDestination.CLAIMS)
            },
            NexQuickAccessItem("okr", "OKR", Icons.Outlined.TrackChanges, NexColors.TealAccent) {
              onOpenHomeModal(HomeModalDestination.OKR)
            },
            NexQuickAccessItem("belajar", "Belajar", Icons.Outlined.School, NexColors.Rose) {
              onOpenHomeModal(HomeModalDestination.LEARNING)
            },
            NexQuickAccessItem("direktori", "Direktori", Icons.Outlined.Group, NexColors.TextSecondary) {
              onNavigateTab(NexBottomNavTab.PROFIL)
              onOpenProfileSub(ProfileSubDestination.DIRECTORY)
            },
            NexQuickAccessItem("semua", "Semua", Icons.Outlined.GridView, NexColors.Primary) {
              onOpenHomeModal(HomeModalDestination.ALL_SERVICES)
            },
          )

        LazyColumn(
          modifier = Modifier.fillMaxSize().testTag("emp_home_lazy_list"),
          contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
          verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
          item {
            EmployeeHeroCard(
              uiState = uiState,
              onPrimaryAction = onStartAttendanceAction,
              onOpenHistory = { onNavigateTab(NexBottomNavTab.ABSENSI) },
              onOpenUiStatePicker = { onOpenHomeModal(HomeModalDestination.UI_STATE_PICKER) },
            )
          }

          item {
            Column(verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium)) {
              NexSectionHeader(
                title = "Akses Cepat",
                actionText = "Semua Layanan",
                onActionClick = { onOpenHomeModal(HomeModalDestination.ALL_SERVICES) },
              )
              NexQuickAccessGrid(items = quickItems)
            }
          }

          item {
            val annualLeave = uiState.leaveBalances.firstOrNull()
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
            ) {
              NexLeaveSummaryCard(
                availableDays = annualLeaveAvailable ?: annualLeave?.available ?: 7,
                totalDays = annualLeaveTotal ?: annualLeave?.total ?: 12,
                onClick = { onNavigateTab(NexBottomNavTab.CUTI) },
                modifier = Modifier.weight(1f).testTag("summary_leave_card"),
              )
              NexPayrollSummary(
                netAmountFormatted = uiState.payslip.netAmountFormatted,
                periodLabel = uiState.payslip.periodLabel,
                statusLabel = uiState.payslip.statusLabel,
                onClick = { onOpenHomeModal(HomeModalDestination.PAYSLIP) },
                modifier = Modifier.weight(1f).testTag("summary_payslip_card"),
              )
            }
          }

          item {
            Surface(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(12.dp),
              color = NexColors.SurfaceVariant,
              border = BorderStroke(1.dp, NexColors.Border),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "Data Preview • Supabase belum terhubung",
                  style = MaterialTheme.typography.labelSmall,
                  color = NexColors.TextMuted,
                )
                Text(
                  text = uiState.selectedPreviewRole.displayName,
                  style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                  color = NexColors.Primary,
                )
              }
            }
          }

          item {
            Surface(
              modifier = Modifier.fillMaxWidth().testTag("emp_daily_experience_summary_card"),
              shape = RoundedCornerShape(14.dp),
              color = NexColors.PrimaryContainer,
              border = BorderStroke(1.dp, NexColors.PrimaryBorder),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text(
                  text = "Fokus Hari Ini & Layanan Mandiri",
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                  color = NexColors.PrimaryDark,
                )
                Text(
                  text = "Shift ${uiState.shift.displayLabel} • Cek tugas hari ini, formulir pintar, pengingat dokumen, & cari SOP/kebijakan.",
                  style = MaterialTheme.typography.bodySmall,
                  color = NexColors.TextPrimary,
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Surface(
                    modifier =
                      Modifier.weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenExperienceHub)
                        .testTag("emp_open_experience_hub_btn"),
                    shape = RoundedCornerShape(10.dp),
                    color = NexColors.Primary,
                  ) {
                    Text(
                      text = "Buka Hari Ini & Layanan",
                      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                      color = Color.White,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                  }
                  Surface(
                    modifier =
                      Modifier.weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenSmartSearch)
                        .testTag("emp_open_smart_search_btn"),
                    shape = RoundedCornerShape(10.dp),
                    color = NexColors.Surface,
                    border = BorderStroke(1.dp, NexColors.PrimaryBorder),
                  ) {
                    Text(
                      text = "Cari SOP & Bantuan",
                      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                      color = NexColors.PrimaryDark,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun EmployeeHeroCard(
  uiState: NexUiState,
  onPrimaryAction: () -> Unit,
  onOpenHistory: () -> Unit,
  onOpenUiStatePicker: () -> Unit,
) {
  val statusDotColor =
    when (uiState.attendanceStatus) {
      AttendanceStatus.NOT_CHECKED_IN -> NexColors.TextMuted
      AttendanceStatus.CHECKED_IN -> NexColors.SuccessBright
      AttendanceStatus.PENDING_VERIFICATION -> NexColors.Warning
      AttendanceStatus.CHECKED_OUT -> NexColors.Secondary
    }
  val buttonLabel =
    when (uiState.attendanceStatus) {
      AttendanceStatus.NOT_CHECKED_IN -> "Check-in"
      AttendanceStatus.CHECKED_IN -> "Check Out"
      AttendanceStatus.PENDING_VERIFICATION -> "Menunggu Validasi"
      AttendanceStatus.CHECKED_OUT -> "Selesai Kerja"
    }
  val buttonIcon =
    when (uiState.attendanceStatus) {
      AttendanceStatus.CHECKED_IN -> Icons.AutoMirrored.Rounded.ExitToApp
      else -> Icons.AutoMirrored.Rounded.Login
    }

  val gpsLabel =
    when (uiState.gpsValidationStatus) {
      GpsValidationStatus.GPS_OK ->
        "${uiState.workplace.name} • Radius Valid (${uiState.gpsDistanceMeters ?: 0}m)"
      GpsValidationStatus.CHECKING ->
        "${uiState.workplace.name} • Radius ${uiState.workplace.geofenceRadiusMeters}m"
      GpsValidationStatus.LOW_ACCURACY ->
        "${uiState.workplace.name} • Akurasi Rendah"
      GpsValidationStatus.OUTSIDE_GEOFENCE ->
        "${uiState.workplace.name} • Di Luar Area (${uiState.gpsDistanceMeters ?: 0}m)"
      GpsValidationStatus.PERMISSION_DENIED ->
        "${uiState.workplace.name} • Izin Lokasi Diperlukan"
      GpsValidationStatus.UNAVAILABLE ->
        "${uiState.workplace.name} • Lokasi Tidak Tersedia"
    }

  Box(
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(NexRadius.Large + 2.dp))
        .background(
          Brush.linearGradient(
            colors = listOf(NexColors.Primary, NexColors.PrimaryVariant, NexColors.PrimaryDark)
          )
        )
        .drawBehind {
          drawCircle(
            color = Color.White.copy(alpha = 0.06f),
            radius = size.width * 0.42f,
            center = Offset(size.width * 0.92f, size.height * 0.14f),
          )
          drawCircle(
            color = Color.White.copy(alpha = 0.05f),
            radius = size.width * 0.34f,
            center = Offset(size.width * 0.06f, size.height * 0.94f),
          )
        }
        .padding(18.dp)
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
          NexShiftInfo(shiftText = "${uiState.currentDateHeader} • Shift ${uiState.shift.displayLabel}")
          Text(
            text = "Selamat Pagi, ${uiState.employee.firstName}",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
          )
          Text(
            text = "${uiState.liveClockText.take(5)} ${uiState.workplace.timezoneLabel} • ${uiState.employee.position}",
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = Color.White.copy(alpha = 0.92f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        NexWorkStatusCard(label = uiState.attendanceStatus.label, dotColor = statusDotColor)
      }

      // Honest Work Location bar: only displays GPS OK after verified evaluation
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.LocationOn,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = gpsLabel,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Row(
          modifier =
            Modifier.clip(RoundedCornerShape(NexRadius.Pill))
              .background(Color.White.copy(alpha = 0.22f))
              .padding(horizontal = 8.dp, vertical = 3.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(12.dp),
          )
          Text(
            text = uiState.gpsValidationStatus.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
            color = Color.White,
            maxLines = 1,
          )
        }
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HeroMetricCard("Check-in", uiState.checkInTimeLabel, Modifier.weight(1f))
        HeroMetricCard("Check-out", uiState.checkOutTimeLabel, Modifier.weight(1f))
        HeroMetricCard("Total Jam", uiState.totalWorkDurationLabel, Modifier.weight(1f))
      }

      NexAttendanceAction(
        label = buttonLabel,
        icon = buttonIcon,
        onClick = onPrimaryAction,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(8.dp))
              .clickable(onClick = onOpenHistory)
              .padding(vertical = 4.dp, horizontal = 2.dp)
              .testTag("home_history_link"),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Riwayat & Selfie GPS",
            style =
              MaterialTheme.typography.labelMedium.copy(
                textDecoration = TextDecoration.Underline,
                fontWeight = FontWeight.Medium,
              ),
            color = Color.White.copy(alpha = 0.94f),
          )
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(16.dp),
          )
        }

        Surface(
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(NexRadius.Pill))
              .clickable(onClick = onOpenUiStatePicker)
              .testTag("home_ui_state_button"),
          shape = RoundedCornerShape(NexRadius.Pill),
          color = Color.White.copy(alpha = 0.16f),
          border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Tune,
              contentDescription = "Uji UI State",
              tint = Color.White,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = "Uji State",
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              color = Color.White,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun HeroMetricCard(label: String, value: String, modifier: Modifier = Modifier) {
  Column(
    modifier =
      modifier
        .clip(RoundedCornerShape(14.dp))
        .background(Color.White.copy(alpha = 0.12f))
        .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
        .padding(vertical = 10.dp, horizontal = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Text(text = label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
    Text(text = value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Color.White, maxLines = 1)
  }
}
