package com.example.feature.attendance.presentation

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import com.example.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.employee.NexAttendanceHistory
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.attendance.domain.AttendanceDayBadgeStatus
import com.example.feature.attendance.domain.AttendanceHistoryItem
import com.example.feature.attendance.domain.AttendanceOverviewStatus
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.employee.presentation.NexUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay

/**
 * Tab 1 — Ringkasan (Primary visual replica of Screenshot 3 "Absensi & Waktu").
 * Clock ticks ONLY while lifecycle is STARTED (no idle background timer).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceOverviewScreen(
  uiState: NexUiState,
  historyState: AttendanceHistoryUiState,
  showAllHistorySheet: Boolean,
  onOpenVerification: (isCheckOut: Boolean) -> Unit,
  onRefreshHistory: () -> Unit,
  onOpenAllHistory: () -> Unit,
  onDismissAllHistory: () -> Unit,
  onOpenExceptionHub: (() -> Unit)? = null,
  onOpenGeofenceVerification: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val lifecycleOwner = LocalLifecycleOwner.current
  val timeFormat =
    remember(uiState.workplace.timezoneId) {
      SimpleDateFormat("HH:mm:ss", Locale.forLanguageTag("id-ID")).apply {
        timeZone = TimeZone.getTimeZone(uiState.workplace.timezoneId)
      }
    }
  var lifecycleAwareClock by remember { mutableStateOf(uiState.liveClockText) }

  LaunchedEffect(lifecycleOwner, timeFormat) {
    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (true) {
        lifecycleAwareClock = timeFormat.format(Date())
        delay(1000L)
      }
    }
  }

  when (historyState) {
    AttendanceHistoryUiState.Loading ->
      NexLoadingState(modifier = modifier.padding(top = 64.dp))

    AttendanceHistoryUiState.Empty ->
      NexEmptyState(
        title = "Belum ada riwayat absensi",
        message = "Riwayat kehadiran 7 hari terakhir akan tampil di sini.",
        actionText = "Muat Ulang",
        onAction = onRefreshHistory,
        modifier = modifier.padding(top = 48.dp),
      )

    is AttendanceHistoryUiState.Error ->
      NexErrorState(
        message = historyState.message,
        onRetry = onRefreshHistory,
        modifier = modifier.padding(top = 48.dp),
      )

    is AttendanceHistoryUiState.Success -> {
      val todayItem = historyState.recentSevenDays.firstOrNull()
      val overviewStatus =
        AttendanceTimeCalculator.resolveOverviewStatus(
          coreStatus = uiState.attendanceStatus,
          todayBadge = todayItem?.status,
          lateMinutes = todayItem?.lateMinutes ?: 0,
        )

      LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
      ) {
        item {
          AttendanceHeroCard(
            uiState = uiState,
            clockText = lifecycleAwareClock,
            overviewStatus = overviewStatus,
            onCheckAction = { onOpenVerification(uiState.attendanceStatus == AttendanceStatus.CHECKED_IN) },
          )
        }

        if (onOpenGeofenceVerification != null) {
          item {
            com.example.core.designsystem.components.button.NexOutlinedButton(
              text = stringResource(R.string.geo_verify_entry_cta),
              leadingIcon = Icons.Rounded.MyLocation,
              onClick = onOpenGeofenceVerification,
              modifier = Modifier.fillMaxWidth(),
              testTag = "attendance_open_geofence_verification_button",
            )
          }
        }

        if (onOpenExceptionHub != null) {
          item {
            com.example.core.designsystem.components.button.NexOutlinedButton(
              text = "Keterlambatan, Pulang Awal & Absen",
              onClick = onOpenExceptionHub,
              modifier = Modifier.fillMaxWidth(),
              testTag = "attendance_open_exceptions_button",
            )
          }
        }

        if (historyState.pendingOperations.isNotEmpty()) {
          item {
            PendingSyncNoticeCard(count = historyState.pendingOperations.size)
          }
        }

        item {
          Spacer(modifier = Modifier.height(2.dp))
          NexSectionHeader(
            title = "Riwayat Absensi 7 Hari Terakhir",
            actionText = "Semua",
            onActionClick = onOpenAllHistory,
          )
        }

        items(historyState.recentSevenDays, key = { it.id }) { record ->
          AttendanceHistoryRow(record = record, uiState = uiState)
        }
      }

      if (showAllHistorySheet) {
        NexBottomSheet(onDismissRequest = onDismissAllHistory) {
          Column(
            modifier =
              Modifier.fillMaxWidth()
                .padding(horizontal = NexSpacing.ScreenPadding)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = "Semua Riwayat Absensi",
              style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            Text(
              text =
                if (historyState.isPreviewData) "Pratinjau lokal • Sinkronisasi penuh aktif setelah Supabase terhubung."
                else "Data riwayat absensi tercatat dari server.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextMuted,
            )
            LazyColumn(
              modifier = Modifier.fillMaxWidth().height(360.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              items(historyState.allHistory, key = { "all_${it.id}" }) { record ->
                AttendanceHistoryRow(record = record, uiState = uiState)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AttendanceHeroCard(
  uiState: NexUiState,
  clockText: String,
  overviewStatus: AttendanceOverviewStatus,
  onCheckAction: () -> Unit,
) {
  val isCheckOut = uiState.attendanceStatus == AttendanceStatus.CHECKED_IN
  val canTapCta =
    uiState.attendanceStatus != AttendanceStatus.CHECKED_OUT &&
      uiState.attendanceStatus != AttendanceStatus.PENDING_VERIFICATION
  val ctaLabel =
    when (uiState.attendanceStatus) {
      AttendanceStatus.NOT_CHECKED_IN -> "Check-in (GPS & Selfie)"
      AttendanceStatus.CHECKED_IN -> "Check-out (GPS & Selfie)"
      AttendanceStatus.PENDING_VERIFICATION -> "Menunggu Validasi Server"
      AttendanceStatus.CHECKED_OUT -> "Absensi Hari Ini Selesai"
    }

  val badgeStyle =
    when (overviewStatus) {
      AttendanceOverviewStatus.BELUM_ABSEN -> NexBadgeStyle.Neutral
      AttendanceOverviewStatus.SEDANG_BEKERJA,
      AttendanceOverviewStatus.SUDAH_CHECK_IN -> NexBadgeStyle.Success
      AttendanceOverviewStatus.SUDAH_CHECK_OUT,
      AttendanceOverviewStatus.CUTI,
      AttendanceOverviewStatus.IZIN -> NexBadgeStyle.Info
      AttendanceOverviewStatus.TERLAMBAT,
      AttendanceOverviewStatus.PENDING_VERIFICATION,
      AttendanceOverviewStatus.PERLU_KOREKSI -> NexBadgeStyle.Warning
      AttendanceOverviewStatus.LIBUR -> NexBadgeStyle.Neutral
    }

  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(NexRadius.Large),
    color = NexColors.PrimaryContainer,
    border = BorderStroke(1.dp, NexColors.PrimaryBorder),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "Waktu Saat Ini (${uiState.workplace.timezoneLabel})",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = NexColors.Primary,
          )
          Text(
            text = clockText,
            style =
              MaterialTheme.typography.displaySmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                letterSpacing = (-0.5).sp,
              ),
            color = NexColors.PrimaryDark,
          )
        }
        NexStatusBadge(text = overviewStatus.label, style = badgeStyle)
      }

      GeofenceMapCanvas(
        branchName = uiState.workplace.name,
        distanceMeters = uiState.gpsDistanceMeters,
        radiusMeters = uiState.workplace.geofenceRadiusMeters,
        isValid = uiState.isGpsValid,
        gpsStatus = uiState.gpsValidationStatus,
        isUsingRealGps = uiState.isUsingRealGps,
      )

      NexPrimaryButton(
        text = ctaLabel,
        onClick = onCheckAction,
        enabled = canTapCta,
        leadingIcon = if (canTapCta) Icons.Outlined.CameraAlt else null,
        modifier = Modifier.fillMaxWidth(),
        testTag = "attendance_check_action_button",
      )
    }
  }
}

@Composable
private fun PendingSyncNoticeCard(count: Int) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    color = NexColors.WarningContainer,
    border = BorderStroke(1.dp, NexColors.WarningBorder),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.CloudOff,
        contentDescription = null,
        tint = NexColors.Warning,
      )
      Text(
        text = "$count transaksi menunggu sinkronisasi server (antrean offline lokal).",
        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
        color = NexColors.Warning,
      )
    }
  }
}

@Composable
private fun AttendanceHistoryRow(record: AttendanceHistoryItem, uiState: NexUiState) {
  val isTodayLive =
    record.status == AttendanceDayBadgeStatus.TODAY &&
      (uiState.attendanceStatus == AttendanceStatus.CHECKED_IN ||
        uiState.attendanceStatus == AttendanceStatus.CHECKED_OUT ||
        uiState.attendanceStatus == AttendanceStatus.PENDING_VERIFICATION)
  val displayedRange =
    if (isTodayLive) {
      "${uiState.checkInTimeLabel} – ${uiState.checkOutTimeLabel}"
    } else record.timeRangeLabel
  val displayedSubtitle =
    if (isTodayLive && uiState.attendanceStatus == AttendanceStatus.PENDING_VERIFICATION) {
      "${record.workplaceName} • Menunggu validasi server"
    } else record.subtitle
  val displayedStatus =
    when {
      isTodayLive && uiState.attendanceStatus == AttendanceStatus.PENDING_VERIFICATION ->
        AttendanceDayBadgeStatus.PENDING_VERIFICATION
      isTodayLive && uiState.attendanceStatus == AttendanceStatus.CHECKED_OUT ->
        AttendanceDayBadgeStatus.PRESENT
      else -> record.status
    }
  NexAttendanceHistory(
    dayShort = record.dayShort,
    dateNumber = record.dateNumber,
    timeRange = displayedRange,
    subtitle = displayedSubtitle,
    statusText = displayedStatus.label,
    statusStyle = badgeStyleFor(displayedStatus),
  )
}

internal fun badgeStyleFor(status: AttendanceDayBadgeStatus): NexBadgeStyle =
  when (status) {
    AttendanceDayBadgeStatus.TODAY,
    AttendanceDayBadgeStatus.OFF -> NexBadgeStyle.Neutral
    AttendanceDayBadgeStatus.PRESENT -> NexBadgeStyle.Success
    AttendanceDayBadgeStatus.LATE,
    AttendanceDayBadgeStatus.PENDING_VERIFICATION,
    AttendanceDayBadgeStatus.NEEDS_CORRECTION -> NexBadgeStyle.Warning
    AttendanceDayBadgeStatus.NATIONAL_HOLIDAY,
    AttendanceDayBadgeStatus.LEAVE,
    AttendanceDayBadgeStatus.PERMIT -> NexBadgeStyle.Info
    AttendanceDayBadgeStatus.ABSENT -> NexBadgeStyle.Error
  }
