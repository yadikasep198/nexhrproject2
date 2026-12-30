package com.example.feature.attendance.geofence

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.core.auth.AuthBackendMode
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexLoadingButton
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.location.AndroidLocationRepository
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceShiftSnapshot
import com.example.feature.dashboard.domain.LocationEvidence
import com.example.feature.dashboard.domain.Workplace
import java.util.Locale

/**
 * Stateful host connecting Android Location Services (`FusedLocationProviderClient`),
 * foreground-only runtime permissions (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`),
 * and [GeofenceVerificationViewModel] to the stateless [EmployeeGeofenceVerificationContent].
 */
@Composable
fun EmployeeGeofenceVerificationHost(
  actor: AttendanceActorContext,
  workplace: Workplace,
  isCheckOut: Boolean,
  shift: AttendanceShiftSnapshot? = null,
  bearerJwt: String? = null,
  isAttendanceAlreadyCompleted: Boolean = false,
  attendanceCompletedReason: String? = null,
  viewModel: GeofenceVerificationViewModel = viewModel(),
  onAttendanceVerified: (LocationEvidence, GeofenceEvaluationResult) -> Unit = { _, _ -> },
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val locationRepo = remember(context) { AndroidLocationRepository(context) }
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  val triggerGpsRefresh: () -> Unit = {
    val hasAny = locationRepo.hasLocationPermission()
    val hasPrecise = locationRepo.hasPreciseLocationPermission()
    val gpsOn = locationRepo.isGpsEnabled()
    viewModel.acquireAndEvaluate(
      hasAnyPermission = hasAny,
      hasPrecisePermission = hasPrecise,
      isGpsEnabled = gpsOn,
      fetcher = { maxAgeMs, maxAccuracyMeters ->
        locationRepo.acquireMultiSampleLocationSnapshot(
          sampleCount = 3,
          maxAgeMs = maxAgeMs,
          maxAccuracyMeters = maxAccuracyMeters,
        )
      },
    )
  }

  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
      triggerGpsRefresh()
    }

  val settingsLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
      triggerGpsRefresh()
    }

  LaunchedEffect(actor.tenantId, actor.employeeId, isCheckOut, isAttendanceAlreadyCompleted) {
    viewModel.configure(
      actor = actor,
      fallbackWorkplace = workplace,
      isCheckOut = isCheckOut,
      shift = shift,
      hasAnyPermission = locationRepo.hasLocationPermission(),
      hasPrecisePermission = locationRepo.hasPreciseLocationPermission(),
      isGpsEnabled = locationRepo.isGpsEnabled(),
      isAttendanceAlreadyCompleted = isAttendanceAlreadyCompleted,
      attendanceCompletedReason = attendanceCompletedReason,
    )
    if (locationRepo.hasLocationPermission() && locationRepo.isGpsEnabled()) {
      triggerGpsRefresh()
    }
  }

  DisposableEffect(Unit) {
    onDispose { viewModel.clearSubmissionBanners() }
  }

  EmployeeGeofenceVerificationContent(
    uiState = uiState,
    onBack = onBack,
    onRequestLocationPermission = {
      permissionLauncher.launch(
        arrayOf(
          Manifest.permission.ACCESS_FINE_LOCATION,
          Manifest.permission.ACCESS_COARSE_LOCATION,
        )
      )
    },
    onOpenLocationSettings = {
      settingsLauncher.launch(locationRepo.createLocationSettingsIntent())
    },
    onRefreshGps = triggerGpsRefresh,
    onSelectLocation = { locationId -> viewModel.selectLocation(locationId, bearerJwt) },
    onSubmit = {
      viewModel.submitVerifiedLocationAttendance(
        bearerJwt = bearerJwt,
        onCompleted = onAttendanceVerified,
      )
    },
  )
}

/**
 * Pure, testable Jetpack Compose Employee Geofence Attendance Verification screen.
 * Designed for compact mobile screens and gracefully constrained (`widthIn(max = 600.dp)`) on tablets.
 */
@Composable
fun EmployeeGeofenceVerificationContent(
  uiState: GeofenceVerificationUiState,
  onBack: () -> Unit,
  onRequestLocationPermission: () -> Unit,
  onOpenLocationSettings: () -> Unit,
  onRefreshGps: () -> Unit,
  onSelectLocation: (String) -> Unit,
  onSubmit: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  val selected = uiState.selectedLocation
  val snapshot = uiState.snapshot
  val evaluation = uiState.evaluation

  val headerBadge: Pair<String, NexBadgeStyle> =
    when {
      uiState.isAcquiringLocation -> "Memindai" to NexBadgeStyle.Info
      uiState.submitSuccessMessage != null -> "Tercatat" to NexBadgeStyle.Success
      evaluation?.decision == GeofenceDecision.INSIDE_GEOFENCE -> "Siap Absen" to NexBadgeStyle.Success
      evaluation?.decision == GeofenceDecision.LOCATION_REQUIRES_REVIEW -> "Tinjauan" to NexBadgeStyle.Warning
      evaluation?.decision == GeofenceDecision.OUTSIDE_GEOFENCE -> "Di Luar Area" to NexBadgeStyle.Error
      snapshot.acquisitionState == LocationAcquisitionState.PERMISSION_REQUIRED -> "Izin GPS" to NexBadgeStyle.Warning
      snapshot.acquisitionState == LocationAcquisitionState.GPS_DISABLED -> "GPS Mati" to NexBadgeStyle.Warning
      else -> "Menunggu" to NexBadgeStyle.Neutral
    }

  Scaffold(
    modifier = modifier.fillMaxSize().background(NexColors.Surface),
    containerColor = NexColors.Background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    topBar = {
      GeofenceTopBar(
        isCheckOut = uiState.isCheckOut,
        timezoneId = selected?.timezoneId ?: "Asia/Jakarta",
        badgeText = headerBadge.first,
        badgeStyle = headerBadge.second,
        onBack = onBack,
      )
    },
    bottomBar = {
      GeofenceBottomActionBar(
        uiState = uiState,
        onRefreshGps = onRefreshGps,
        onSubmit = onSubmit,
      )
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        GeofenceRadarCanvas(
          locationName = selected?.name ?: "Lokasi Kerja",
          locationTypeLabel = selected?.type?.label ?: "Kantor",
          workplaceLat = selected?.latitude,
          workplaceLng = selected?.longitude,
          employeeLat = snapshot.latitude,
          employeeLng = snapshot.longitude,
          distanceMeters = uiState.distanceMetersForSelected ?: evaluation?.distanceMeters,
          radiusMeters = selected?.geofenceRadiusMeters ?: evaluation?.configuredRadiusMeters ?: 100,
          accuracyMeters = snapshot.accuracyMeters,
          acquisitionState = snapshot.acquisitionState,
          decision = evaluation?.decision,
          isAcquiring = uiState.isAcquiringLocation,
          geometryType = selected?.geometryType ?: GeofenceGeometryType.CIRCLE,
          polygonPoints = selected?.polygonPoints.orEmpty(),
          confidenceLevel = evaluation?.confidenceLevel ?: snapshot.confidenceLevel,
        )

        RadiusValidationCard(uiState = uiState)

        if (uiState.assignedLocations.size > 1) {
          LocationSelectorRow(
            locations = uiState.assignedLocations,
            selectedId = selected?.id,
            onSelectLocation = onSelectLocation,
          )
        }

        AnimatedVisibility(
          visible = uiState.isAttendanceAlreadyCompleted,
          enter = fadeIn() + expandVertically(),
          exit = fadeOut() + shrinkVertically(),
        ) {
          StatusCalloutCard(
            icon = Icons.Rounded.CheckCircle,
            title = "Absensi Hari Ini Sudah Tercatat",
            message =
              uiState.attendanceCompletedReason
                ?: "Sesi absensi hari ini sudah tercatat atau menunggu tinjauan HR.",
            containerColor = NexColors.PrimaryContainer,
            borderColor = NexColors.PrimaryBorder,
            accentColor = NexColors.PrimaryDark,
            testTag = "geofence_already_completed_banner",
          )
        }

        // Guided permission / GPS disabled / timeout callout
        GuidedAcquisitionBanner(
          state = snapshot.acquisitionState,
          message = evaluation?.reason ?: snapshot.message,
          isAcquiring = uiState.isAcquiringLocation,
          onRequestPermission = onRequestLocationPermission,
          onOpenSettings = onOpenLocationSettings,
          onRetry = onRefreshGps,
        )

        // Non-accusatory mock-location warning
        AnimatedVisibility(
          visible = uiState.isMockFlagged,
          enter = fadeIn() + expandVertically(),
          exit = fadeOut() + shrinkVertically(),
        ) {
          StatusCalloutCard(
            icon = Icons.Rounded.WarningAmber,
            title = stringResource(R.string.geo_verify_mock_title),
            message = stringResource(R.string.geo_verify_mock_desc),
            containerColor = NexColors.WarningContainer,
            borderColor = NexColors.WarningBorder,
            accentColor = NexColors.Warning,
            testTag = "geofence_mock_warning_banner",
          )
        }

        // Submit success banner
        AnimatedVisibility(
          visible = uiState.submitSuccessMessage != null,
          enter = fadeIn() + expandVertically(),
          exit = fadeOut() + shrinkVertically(),
        ) {
          StatusCalloutCard(
            icon = Icons.Rounded.CheckCircle,
            title = if (uiState.isCheckOut) "Check-out Berhasil" else "Check-in Berhasil",
            message = uiState.submitSuccessMessage.orEmpty(),
            containerColor = NexColors.SuccessContainer,
            borderColor = NexColors.SuccessBorder,
            accentColor = NexColors.Success,
            testTag = "geofence_success_banner",
          )
        }

        // Submit error banner
        AnimatedVisibility(
          visible = uiState.submitErrorMessage != null,
          enter = fadeIn() + expandVertically(),
          exit = fadeOut() + shrinkVertically(),
        ) {
          StatusCalloutCard(
            icon = Icons.Rounded.ErrorOutline,
            title = "Verifikasi Belum Dapat Diproses",
            message = uiState.submitErrorMessage.orEmpty(),
            containerColor = NexColors.ErrorContainer,
            borderColor = NexColors.ErrorBorder,
            accentColor = NexColors.Error,
            testTag = "geofence_error_banner",
          )
        }

        // Telemetry & Policy Verification Card
        TelemetryChecklistCard(uiState = uiState)

        // UU PDP Privacy Notice
        PrivacyNoticeCard(purpose = uiState.policy.privacyPurpose)

        Spacer(modifier = Modifier.height(8.dp))
      }
    }
  }
}

@Composable
private fun GeofenceTopBar(
  isCheckOut: Boolean,
  timezoneId: String,
  badgeText: String,
  badgeStyle: NexBadgeStyle,
  onBack: () -> Unit,
) {
  val tzShort =
    when (timezoneId) {
      "Asia/Makassar" -> "WITA"
      "Asia/Jayapura" -> "WIT"
      else -> "WIB"
    }
  Surface(
    color = NexColors.Surface,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().statusBarsPadding(),
  ) {
    Column {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(
          onClick = onBack,
          modifier = Modifier.testTag("geofence_back_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = stringResource(R.string.geo_verify_back),
            tint = NexColors.TextPrimary,
          )
        }
        Column(
          modifier = Modifier.weight(1f).padding(end = 8.dp),
          verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
          Text(
            text = stringResource(R.string.geo_verify_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text =
              "${stringResource(if (isCheckOut) R.string.geo_verify_checkout_subtitle else R.string.geo_verify_checkin_subtitle)} • $tzShort",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        NexStatusBadge(
          text = badgeText,
          style = badgeStyle,
          modifier = Modifier.padding(end = 8.dp),
        )
      }
      HorizontalDivider(color = NexColors.Border, thickness = 1.dp)
    }
  }
}

@Composable
private fun LocationSelectorRow(
  locations: List<WorkLocation>,
  selectedId: String?,
  onSelectLocation: (String) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    locations.forEach { loc ->
      val isSelected = loc.id == selectedId
      FilterChip(
        selected = isSelected,
        onClick = { onSelectLocation(loc.id) },
        label = {
          Text(
            text = loc.name,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
          )
        },
        leadingIcon = {
          Icon(
            imageVector = Icons.Rounded.LocationOn,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
        },
        colors =
          FilterChipDefaults.filterChipColors(
            selectedContainerColor = NexColors.PrimaryContainer,
            selectedLabelColor = NexColors.PrimaryDark,
            selectedLeadingIconColor = NexColors.Primary,
          ),
        border =
          FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = isSelected,
            borderColor = NexColors.Border,
            selectedBorderColor = NexColors.Primary,
          ),
        modifier = Modifier.heightIn(min = 48.dp).testTag("geofence_location_chip_${loc.id}"),
      )
    }
  }
}

@Composable
private fun GuidedAcquisitionBanner(
  state: LocationAcquisitionState,
  message: String,
  isAcquiring: Boolean,
  onRequestPermission: () -> Unit,
  onOpenSettings: () -> Unit,
  onRetry: () -> Unit,
) {
  if (isAcquiring || state == LocationAcquisitionState.LOCATION_FOUND) return

  val config =
    when (state) {
      LocationAcquisitionState.PERMISSION_REQUIRED ->
        GuidedBannerConfig(
          icon = Icons.Rounded.GpsOff,
          title = "Izin Lokasi Belum Diberikan",
          description = message.ifBlank { "Izinkan akses lokasi saat aplikasi digunakan untuk verifikasi radius kerja." },
          actionLabel = stringResource(R.string.geo_verify_allow_location),
          actionIcon = Icons.Rounded.MyLocation,
          onAction = onRequestPermission,
          testTag = "geofence_permission_cta",
        )
      LocationAcquisitionState.PRECISE_LOCATION_REQUIRED ->
        GuidedBannerConfig(
          icon = Icons.Rounded.Radar,
          title = "Aktifkan Lokasi Presisi",
          description = message.ifBlank { "Izin lokasi perkiraan kurang akurat untuk memvalidasi geofence." },
          actionLabel = stringResource(R.string.geo_verify_enable_precise),
          actionIcon = Icons.Rounded.MyLocation,
          onAction = onRequestPermission,
          testTag = "geofence_precise_cta",
        )
      LocationAcquisitionState.GPS_DISABLED ->
        GuidedBannerConfig(
          icon = Icons.Rounded.Settings,
          title = "Layanan GPS Tidak Aktif",
          description = message.ifBlank { "Nyalakan layanan lokasi pada pengaturan perangkat lalu coba lagi." },
          actionLabel = stringResource(R.string.geo_verify_open_settings),
          actionIcon = Icons.Rounded.Settings,
          onAction = onOpenSettings,
          testTag = "geofence_settings_cta",
        )
      LocationAcquisitionState.TIMEOUT,
      LocationAcquisitionState.LOCATION_UNAVAILABLE,
      LocationAcquisitionState.LOW_ACCURACY ->
        GuidedBannerConfig(
          icon = Icons.Rounded.WarningAmber,
          title = state.label,
          description = message.ifBlank { "Pindah ke area terbuka dan muat ulang sinyal GPS perangkat." },
          actionLabel = "Coba Lagi",
          actionIcon = Icons.Rounded.Refresh,
          onAction = onRetry,
          testTag = "geofence_retry_banner_cta",
        )
      else -> return
    }

  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(NexRadius.Medium),
    color = NexColors.WarningContainer,
    border = BorderStroke(1.dp, NexColors.WarningBorder),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = config.icon,
          contentDescription = null,
          tint = NexColors.Warning,
          modifier = Modifier.size(20.dp).padding(top = 2.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = config.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Text(
            text = config.description,
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
      NexPrimaryButton(
        text = config.actionLabel,
        onClick = config.onAction,
        leadingIcon = config.actionIcon,
        containerColor = NexColors.Warning,
        modifier = Modifier.fillMaxWidth(),
        testTag = config.testTag,
      )
    }
  }
}

private data class GuidedBannerConfig(
  val icon: ImageVector,
  val title: String,
  val description: String,
  val actionLabel: String,
  val actionIcon: ImageVector,
  val onAction: () -> Unit,
  val testTag: String,
)

@Composable
private fun RadiusValidationCard(uiState: GeofenceVerificationUiState) {
  val selected = uiState.selectedLocation
  val eval = uiState.evaluation
  val radius = (selected?.geofenceRadiusMeters ?: eval?.configuredRadiusMeters ?: 100).coerceAtLeast(1)
  val distance = uiState.distanceMetersForSelected ?: eval?.distanceMeters
  val isInside =
    when {
      eval?.decision == GeofenceDecision.INSIDE_GEOFENCE -> true
      eval?.decision == GeofenceDecision.OUTSIDE_GEOFENCE -> false
      distance != null -> distance <= radius
      else -> false
    }
  val isWarning =
    eval?.decision == GeofenceDecision.LOCATION_INACCURATE ||
      eval?.decision == GeofenceDecision.LOCATION_REQUIRES_REVIEW ||
      eval?.confidenceLevel == GpsConfidenceLevel.LOCATION_UNCERTAIN

  val barColor =
    when {
      distance == null -> NexColors.TextMuted
      isWarning -> NexColors.Warning
      isInside -> NexColors.Primary
      else -> NexColors.Error
    }
  val progressFraction =
    if (distance == null) 0f
    else (distance.toFloat() / radius.toFloat()).coerceIn(0.04f, 1f)

  val marginText =
    when {
      uiState.isAcquiringLocation -> "Memindai posisi GPS terhadap radius ${radius}m..."
      distance == null -> "Menunggu koordinat GPS untuk memvalidasi radius ${radius}m."
      isWarning -> eval?.reason ?: "Sinyal atau batas radius memerlukan verifikasi tambahan."
      distance <= radius -> "Di dalam batas radius (sisa margin ${radius - distance}m ke tepi)."
      else -> "Melebihi batas radius +${distance - radius}m. Dekati area ${selected?.name ?: "kerja"}."
    }

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("geofence_radius_validation_card"),
    shape = RoundedCornerShape(NexRadius.Medium),
    color = NexColors.Surface,
    border = BorderStroke(1.dp, NexColors.Border),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Validasi Radius Geofence",
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text = if (distance != null) "${distance}m / ${radius}m" else "Maks ${radius}m",
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
          color = barColor,
        )
      }
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(NexRadius.Pill))
            .background(NexColors.SurfaceVariant)
      ) {
        Box(
          modifier =
            Modifier.fillMaxWidth(progressFraction)
              .height(8.dp)
              .clip(RoundedCornerShape(NexRadius.Pill))
              .background(barColor)
        )
      }
      Text(
        text = marginText,
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextSecondary,
      )
    }
  }
}

@Composable
private fun TelemetryChecklistCard(uiState: GeofenceVerificationUiState) {
  val selected = uiState.selectedLocation
  val snapshot = uiState.snapshot
  val eval = uiState.evaluation
  val distance = uiState.distanceMetersForSelected ?: eval?.distanceMeters
  val radius = selected?.geofenceRadiusMeters ?: eval?.configuredRadiusMeters ?: 100
  val maxAcc = selected?.maxAccuracyMeters ?: uiState.policy.maxAccuracyMeters
  val accuracy = snapshot.accuracyMeters
  val coordsText =
    if (snapshot.latitude != null && snapshot.longitude != null) {
      String.format(Locale.US, "%.6f, %.6f", snapshot.latitude, snapshot.longitude)
    } else {
      "Belum tersedia"
    }
  val ageText =
    snapshot.ageSeconds?.let { sec ->
      val provider = snapshot.provider?.uppercase(Locale.US) ?: "GPS"
      val sourceSuffix = if (snapshot.isFromLastKnown) " • cache terbaru" else ""
      "${sec}d lalu • $provider$sourceSuffix"
    } ?: "Menunggu pembacaan sinyal"

  val distanceTone =
    when {
      distance == null -> NexColors.TextMuted
      distance <= radius -> NexColors.Success
      else -> NexColors.Error
    }
  val accuracyTone =
    when {
      accuracy == null -> NexColors.TextMuted
      accuracy <= maxAcc -> NexColors.Success
      else -> NexColors.Warning
    }

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("geofence_telemetry_card"),
    shape = RoundedCornerShape(NexRadius.Large),
    color = NexColors.Surface,
    border = BorderStroke(1.dp, NexColors.Border),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Rincian Verifikasi Sinyal",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text = eval?.decision?.label ?: snapshot.acquisitionState.label,
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
          color = distanceTone,
        )
      }

      HorizontalDivider(color = NexColors.Border, thickness = 1.dp)

      TelemetryRow(
        icon = Icons.Rounded.LocationOn,
        label = "Lokasi Kerja",
        value = selected?.name ?: "Belum ditetapkan",
        detail = selected?.address?.ifBlank { "Radius geofence ${radius}m" } ?: "Radius ${radius}m",
        tint = NexColors.Primary,
      )

      TelemetryRow(
        icon = Icons.Rounded.Straighten,
        label = "Jarak ke Titik Kerja",
        value = if (distance != null) "${distance} meter" else "—",
        detail = "Batas maksimum radius: ${radius}m",
        tint = distanceTone,
      )

      TelemetryRow(
        icon = Icons.Rounded.Radar,
        label = "Akurasi Sensor GPS",
        value = if (accuracy != null) "±${accuracy.toInt()} meter" else "—",
        detail = "Toleransi maksimum: ±${maxAcc}m",
        tint = accuracyTone,
      )

      TelemetryRow(
        icon = Icons.Rounded.Schedule,
        label = "Kesegaran & Koordinat",
        value = ageText,
        detail = "$coordsText • ${snapshot.sampleCount} sampel${snapshot.sampleSpreadMeters?.let { " (spread ±${it.toInt()}m)" } ?: ""}",
        tint = NexColors.Secondary,
      )

      val risk = eval?.riskEvaluation
      TelemetryRow(
        icon = Icons.Rounded.WarningAmber,
        label = "Status Validasi & Risiko",
        value = "${eval?.smartResult?.label ?: snapshot.acquisitionState.label}",
        detail =
          "Confidence: ${(eval?.confidenceLevel ?: snapshot.confidenceLevel).label} • Risiko: ${risk?.riskLevel?.label ?: "LOW RISK"}" +
            (eval?.overlapResolutionReason?.let { " • $it" } ?: ""),
        tint =
          when (risk?.riskLevel) {
            RiskLevel.CRITICAL_RISK, RiskLevel.HIGH_RISK -> NexColors.Error
            RiskLevel.MEDIUM_RISK -> NexColors.Warning
            else -> NexColors.Primary
          },
      )

      val isLive = uiState.backendMode == AuthBackendMode.LIVE_SUPABASE
      TelemetryRow(
        icon = if (isLive) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
        label = "Validasi Kebijakan Server",
        value = if (isLive) "Supabase Aktif" else "Mode Evaluasi Lokal",
        detail =
          if (isLive) "Jarak & risiko dihitung ulang oleh server."
          else "Server Supabase belum terhubung • evaluasi menggunakan mesin aturan lokal.",
        tint = if (isLive) NexColors.Success else NexColors.TextMuted,
      )
    }
  }
}

@Composable
private fun TelemetryRow(
  icon: ImageVector,
  label: String,
  value: String,
  detail: String,
  tint: Color,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.Top,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Box(
      modifier =
        Modifier.size(36.dp)
          .clip(CircleShape)
          .background(tint.copy(alpha = 0.12f)),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(18.dp),
      )
    }
    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextMuted,
      )
      Text(
        text = value,
        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
        color = NexColors.TextPrimary,
      )
      Text(
        text = detail,
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextSecondary,
      )
    }
  }
}

@Composable
private fun StatusCalloutCard(
  icon: ImageVector,
  title: String,
  message: String,
  containerColor: Color,
  borderColor: Color,
  accentColor: Color,
  testTag: String,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag(testTag),
    shape = RoundedCornerShape(NexRadius.Medium),
    color = containerColor,
    border = BorderStroke(1.dp, borderColor),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalAlignment = Alignment.Top,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = accentColor,
        modifier = Modifier.size(20.dp).padding(top = 1.dp),
      )
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = accentColor,
        )
        Text(
          text = message,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextPrimary,
        )
      }
    }
  }
}

@Composable
private fun PrivacyNoticeCard(purpose: String) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(NexRadius.Medium),
    color = NexColors.PrimaryContainer,
    border = BorderStroke(1.dp, NexColors.PrimaryBorder),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalAlignment = Alignment.Top,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.Lock,
        contentDescription = null,
        tint = NexColors.PrimaryDark,
        modifier = Modifier.size(18.dp).padding(top = 2.dp),
      )
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = stringResource(R.string.geo_verify_privacy_title),
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
          color = NexColors.PrimaryDark,
        )
        Text(
          text = purpose.ifBlank { stringResource(R.string.geo_verify_privacy_desc) },
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
      }
    }
  }
}

@Composable
private fun GeofenceBottomActionBar(
  uiState: GeofenceVerificationUiState,
  onRefreshGps: () -> Unit,
  onSubmit: () -> Unit,
) {
  Surface(
    color = NexColors.Surface,
    shadowElevation = 8.dp,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
      HorizontalDivider(color = NexColors.Border, thickness = 1.dp)
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .padding(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        NexOutlinedButton(
          text = stringResource(R.string.geo_verify_retry_gps),
          onClick = onRefreshGps,
          enabled = !uiState.isAcquiringLocation && !uiState.isSubmitting,
          leadingIcon = Icons.Rounded.Refresh,
          modifier = Modifier.weight(0.9f),
          testTag = "geofence_refresh_button",
        )
        NexLoadingButton(
          text = uiState.primaryActionLabel,
          loadingText = "Mengirim...",
          isLoading = uiState.isSubmitting,
          enabled = uiState.canSubmit,
          onClick = onSubmit,
          modifier = Modifier.weight(1.25f),
          testTag = "geofence_submit_button",
        )
      }
    }
  }
}
