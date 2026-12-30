package com.example.core.designsystem.components.employee

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.LocationOn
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
import com.example.core.designsystem.shape.NexRadius
import com.example.feature.attendance.core.AttendanceDailyStatus
import com.example.feature.attendance.core.AttendanceEligibilityReason
import com.example.feature.attendance.core.AttendanceSyncState
import com.example.feature.attendance.geofence.GeofenceDecision
import com.example.feature.attendance.geofence.LocationAcquisitionState
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.employee.presentation.NexUiState

/**
 * Shared personal attendance widget reused across ALL 6 Android roles
 * (Employee, Supervisor, Manager, HR, Payroll/Finance, Tenant Owner/Admin)
 * matching the approved EmployeeHomeScreen visual baseline.
 *
 * Phase 02A: supports non-employee Owner exemption (`NOT_EMPLOYEE_LINKED`),
 * schedule/policy eligibility gating, separate daily status badge, sync state,
 * and inline error/retry handling.
 */
@Composable
fun NexPersonalAttendanceCard(
  uiState: NexUiState,
  onPrimaryAction: () -> Unit,
  onOpenHistory: () -> Unit,
  modifier: Modifier = Modifier,
  compact: Boolean = true,
  sectionLabel: String = "Absensi Pribadi",
  testTagPrefix: String = "personal_attendance",
  eligibilityReason: AttendanceEligibilityReason = AttendanceEligibilityReason.ELIGIBLE,
  dailyStatusBadge: AttendanceDailyStatus? = null,
  syncState: AttendanceSyncState = AttendanceSyncState.SYNCED,
  errorMessage: String? = null,
  onRetry: (() -> Unit)? = null,
  companyName: String? = null,
  employeeName: String? = null,
  employeeNumber: String? = null,
  jobTitle: String? = null,
  geofenceDecision: GeofenceDecision? = null,
  acquisitionState: LocationAcquisitionState? = null,
  gpsAccuracyMeters: Float? = null,
  onRefreshLocation: (() -> Unit)? = null,
  onManageLocations: (() -> Unit)? = null,
  shiftName: String? = null,
  breakStatusLabel: String? = null,
  isOvernightShift: Boolean = false,
) {
  val shiftDisplayText =
    buildString {
      append("Shift ")
      if (!shiftName.isNullOrBlank()) {
        append(shiftName.trim())
        append(" • ")
      }
      append(uiState.shift.displayLabel)
      if (isOvernightShift) {
        append(" (Lintas Hari)")
      }
    }
  val contextParts =
    if (eligibilityReason == AttendanceEligibilityReason.NOT_EMPLOYEE_LINKED) {
      listOfNotNull(companyName?.takeIf { it.isNotBlank() })
    } else {
      listOfNotNull(
        companyName?.takeIf { it.isNotBlank() },
        employeeName?.takeIf { it.isNotBlank() },
        employeeNumber?.takeIf { it.isNotBlank() },
        jobTitle?.takeIf { it.isNotBlank() },
      )
    }
  val contextSubtitle = contextParts.joinToString(" • ")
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
    if (uiState.attendanceStatus == AttendanceStatus.CHECKED_IN) {
      Icons.AutoMirrored.Rounded.ExitToApp
    } else {
      Icons.AutoMirrored.Rounded.Login
    }

  val accuracySuffix = gpsAccuracyMeters?.let { " • ±${it.toInt()}m" }.orEmpty()
  val gpsLabel =
    if (geofenceDecision != null) {
      val distSuffix = uiState.gpsDistanceMeters?.let { " (${it}m)" }.orEmpty()
      "${uiState.workplace.name} • ${geofenceDecision.label}$distSuffix$accuracySuffix"
    } else if (acquisitionState != null && acquisitionState != LocationAcquisitionState.LOCATION_FOUND) {
      "${uiState.workplace.name} • ${acquisitionState.label}$accuracySuffix"
    } else {
      when (uiState.gpsValidationStatus) {
        GpsValidationStatus.GPS_OK ->
          "${uiState.workplace.name} • Radius Valid (${uiState.gpsDistanceMeters ?: 0}m)$accuracySuffix"
        GpsValidationStatus.CHECKING ->
          "${uiState.workplace.name} • Radius ${uiState.workplace.geofenceRadiusMeters}m"
        GpsValidationStatus.LOW_ACCURACY ->
          "${uiState.workplace.name} • Akurasi Rendah$accuracySuffix"
        GpsValidationStatus.OUTSIDE_GEOFENCE ->
          "${uiState.workplace.name} • Di Luar Area (${uiState.gpsDistanceMeters ?: 0}m)$accuracySuffix"
        GpsValidationStatus.PERMISSION_DENIED ->
          "${uiState.workplace.name} • Izin Lokasi Diperlukan"
        GpsValidationStatus.UNAVAILABLE ->
          "${uiState.workplace.name} • Lokasi Tidak Tersedia"
      }
    }

  val containerModifier =
    if (compact) {
      modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(NexRadius.Large))
        .background(NexColors.Surface)
        .border(1.dp, NexColors.PrimaryBorder, RoundedCornerShape(NexRadius.Large))
        .padding(14.dp)
        .testTag("${testTagPrefix}_card")
    } else {
      modifier
        .fillMaxWidth()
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
        }
        .padding(18.dp)
        .testTag("${testTagPrefix}_card")
    }

  if (compact && eligibilityReason != AttendanceEligibilityReason.ELIGIBLE) {
    Column(
      modifier = containerModifier,
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = sectionLabel,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text = eligibilityReason.label,
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (contextSubtitle.isNotBlank()) {
        Text(
          text = contextSubtitle,
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.testTag("${testTagPrefix}_context"),
        )
      }
      Text(
        text =
          when (eligibilityReason) {
            AttendanceEligibilityReason.NOT_EMPLOYEE_LINKED ->
              "Akun Anda tidak terhubung ke data karyawan sehingga tidak diwajibkan melakukan check-in/check-out pribadi."
            AttendanceEligibilityReason.NO_SCHEDULE_ASSIGNED ->
              "Belum ada jadwal shift aktif hari ini sesuai kebijakan perusahaan."
            AttendanceEligibilityReason.EMPLOYEE_INACTIVE ->
              "Status kepegawaian nonaktif. Transaksi absensi baru diblokir."
            AttendanceEligibilityReason.ON_LEAVE ->
              "Anda sedang dalam periode cuti atau izin resmi hari ini."
            AttendanceEligibilityReason.HOLIDAY ->
              "Hari ini adalah hari libur perusahaan / nasional."
            AttendanceEligibilityReason.REST_DAY ->
              "Hari ini adalah hari istirahat / off terjadwal."
            AttendanceEligibilityReason.SESSION_EXPIRED ->
              "Sesi berakhir. Silakan masuk kembali untuk mengakses absensi."
            AttendanceEligibilityReason.UNAUTHORIZED ->
              "Akses absensi tidak diizinkan pada tenant ini."
            AttendanceEligibilityReason.TENANT_SUSPENDED ->
              "Workspace perusahaan sedang ditangguhkan."
            AttendanceEligibilityReason.ELIGIBLE -> ""
          },
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextSecondary,
      )
      if (onRetry != null && eligibilityReason in setOf(AttendanceEligibilityReason.SESSION_EXPIRED, AttendanceEligibilityReason.NO_SCHEDULE_ASSIGNED)) {
        Surface(
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(10.dp))
              .clickable(onClick = onRetry)
              .testTag("${testTagPrefix}_retry_button"),
          shape = RoundedCornerShape(10.dp),
          color = NexColors.SurfaceVariant,
          border = BorderStroke(1.dp, NexColors.Border),
        ) {
          Text(
            text = "Muat Ulang Status",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = NexColors.PrimaryDark,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
          )
        }
      }
    }
    return
  }

  if (compact) {
    Column(
      modifier = containerModifier,
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (errorMessage != null) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .background(NexColors.ErrorContainer)
              .padding(horizontal = 10.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = errorMessage,
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.Error,
            modifier = Modifier.weight(1f),
          )
          if (onRetry != null) {
            Text(
              text = "Coba Lagi",
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.Error,
              modifier = Modifier.clickable(onClick = onRetry).padding(start = 8.dp).testTag("${testTagPrefix}_retry_button"),
            )
          }
        }
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "$sectionLabel • ${uiState.liveClockText.take(5)} ${uiState.workplace.timezoneLabel}",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (contextSubtitle.isNotBlank()) {
            Text(
              text = contextSubtitle,
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextSecondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag("${testTagPrefix}_context"),
            )
          }
          Text(
            text = shiftDisplayText,
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("${testTagPrefix}_shift_label"),
          )
          if (!breakStatusLabel.isNullOrBlank()) {
            Surface(
              shape = RoundedCornerShape(NexRadius.Pill),
              color = NexColors.PrimaryContainer,
              border = BorderStroke(1.dp, NexColors.PrimaryBorder),
              modifier = Modifier.padding(top = 2.dp).testTag("${testTagPrefix}_break_status"),
            ) {
              Text(
                text = "Istirahat: $breakStatusLabel",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 10.sp),
                color = NexColors.PrimaryDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
              )
            }
          }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
          shape = RoundedCornerShape(NexRadius.Pill),
          color = NexColors.SurfaceVariant,
          border = BorderStroke(1.dp, NexColors.Border),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Box(
              modifier =
                Modifier.size(8.dp)
                  .clip(RoundedCornerShape(NexRadius.Pill))
                  .background(statusDotColor)
            )
            Text(
              text =
                buildString {
                  append(dailyStatusBadge?.label ?: uiState.attendanceStatus.label)
                  if (syncState != AttendanceSyncState.SYNCED) {
                    append(" • ${syncState.label}")
                  }
                },
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
              color = NexColors.TextPrimary,
              maxLines = 1,
            )
          }
        }
      }

      val gpsStatusColor =
        when (geofenceDecision) {
          GeofenceDecision.INSIDE_GEOFENCE -> NexColors.Success
          GeofenceDecision.LOCATION_REQUIRES_REVIEW -> NexColors.Warning
          GeofenceDecision.OUTSIDE_GEOFENCE,
          GeofenceDecision.LOCATION_NOT_ALLOWED -> NexColors.Error
          else -> if (uiState.gpsValidationStatus == GpsValidationStatus.GPS_OK) NexColors.Success else NexColors.TextSecondary
        }
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(NexColors.PrimaryContainer)
            .border(1.dp, NexColors.PrimaryBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.LocationOn,
            contentDescription = "Status lokasi kerja dan GPS",
            tint = NexColors.PrimaryDark,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = gpsLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = NexColors.PrimaryDark,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("${testTagPrefix}_gps_label"),
          )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = gpsStatusColor,
            modifier = Modifier.size(12.dp),
          )
          Text(
            text = geofenceDecision?.label ?: acquisitionState?.label ?: uiState.gpsValidationStatus.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
            color = gpsStatusColor,
            maxLines = 1,
          )
        }
      }

      if (onRefreshLocation != null || onManageLocations != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (onRefreshLocation != null) {
            Surface(
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .clip(RoundedCornerShape(8.dp))
                  .clickable(onClick = onRefreshLocation)
                  .testTag("${testTagPrefix}_refresh_gps_button"),
              shape = RoundedCornerShape(8.dp),
              color = NexColors.SurfaceVariant,
              border = BorderStroke(1.dp, NexColors.Border),
            ) {
              Text(
                text = "Pindai Ulang GPS",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = NexColors.PrimaryDark,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              )
            }
          }
          if (onManageLocations != null) {
            Surface(
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .clip(RoundedCornerShape(8.dp))
                  .clickable(onClick = onManageLocations)
                  .testTag("${testTagPrefix}_manage_locations_button"),
              shape = RoundedCornerShape(8.dp),
              color = NexColors.SurfaceVariant,
              border = BorderStroke(1.dp, NexColors.Border),
            ) {
              Text(
                text = "Kelola Lokasi Kerja",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = NexColors.PrimaryDark,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              )
            }
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        CompactMetricCell("Check-in", uiState.checkInTimeLabel, Modifier.weight(1f))
        CompactMetricCell("Check-out", uiState.checkOutTimeLabel, Modifier.weight(1f))
        CompactMetricCell("Total Jam", uiState.totalWorkDurationLabel, Modifier.weight(1f))
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          modifier =
            Modifier.weight(1f)
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(12.dp))
              .clickable(onClick = onPrimaryAction)
              .testTag("${testTagPrefix}_action_button"),
          shape = RoundedCornerShape(12.dp),
          color = NexColors.Primary,
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = buttonIcon,
              contentDescription = buttonLabel,
              tint = Color.White,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = buttonLabel,
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
              color = Color.White,
              maxLines = 1,
            )
          }
        }
        Surface(
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(12.dp))
              .clickable(onClick = onOpenHistory)
              .testTag("${testTagPrefix}_history_button"),
          shape = RoundedCornerShape(12.dp),
          color = NexColors.SurfaceVariant,
          border = BorderStroke(1.dp, NexColors.Border),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Riwayat",
              style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                textDecoration = TextDecoration.Underline,
              ),
              color = NexColors.PrimaryDark,
              maxLines = 1,
            )
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
              contentDescription = "Buka riwayat absensi pribadi",
              tint = NexColors.PrimaryDark,
              modifier = Modifier.size(16.dp),
            )
          }
        }
      }
    }
  } else {
    Column(modifier = containerModifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Box(modifier = Modifier.testTag("${testTagPrefix}_shift_label")) {
        NexShiftInfo(shiftText = "${uiState.currentDateHeader} • $shiftDisplayText")
      }
      if (!breakStatusLabel.isNullOrBlank()) {
        Text(
          text = "Istirahat: $breakStatusLabel",
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
          color = Color.White.copy(alpha = 0.92f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.testTag("${testTagPrefix}_break_status"),
        )
      }
      if (contextSubtitle.isNotBlank()) {
        Text(
          text = contextSubtitle,
          style = MaterialTheme.typography.labelSmall,
          color = Color.White.copy(alpha = 0.85f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.testTag("${testTagPrefix}_context"),
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "$sectionLabel • ${uiState.liveClockText.take(5)} ${uiState.workplace.timezoneLabel}",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          color = Color.White,
        )
        NexWorkStatusCard(label = uiState.attendanceStatus.label, dotColor = statusDotColor)
      }
      NexAttendanceAction(label = buttonLabel, icon = buttonIcon, onClick = onPrimaryAction)
    }
  }
}

@Composable
private fun CompactMetricCell(label: String, value: String, modifier: Modifier = Modifier) {
  Column(
    modifier =
      modifier
        .clip(RoundedCornerShape(10.dp))
        .background(NexColors.Background)
        .border(1.dp, NexColors.Border, RoundedCornerShape(10.dp))
        .padding(vertical = 8.dp, horizontal = 6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(1.dp),
  ) {
    Text(text = label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1)
    Text(
      text = value,
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
      maxLines = 1,
    )
  }
}
