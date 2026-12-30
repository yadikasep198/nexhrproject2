package com.example.feature.attendance.presentation

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.camera.CameraCaptureController
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexLoadingButton
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.employee.NexVerificationPanel
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.dimension.NexDimensions
import com.example.core.designsystem.shape.NexRadius
import com.example.core.location.AndroidLocationRepository
import com.example.feature.attendance.domain.AttendanceFlowState
import com.example.feature.attendance.domain.AttendanceStateReducer
import com.example.feature.attendance.geofence.AndroidGeofenceNetworkMonitor
import com.example.feature.attendance.geofence.GeofenceGeospatialEngine
import com.example.feature.attendance.selfie.CapturedSelfieResult
import com.example.feature.attendance.selfie.SelfieUploadStatus
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.dashboard.domain.LocationEvidence
import com.example.feature.employee.presentation.NexUiState
import kotlinx.coroutines.launch

/**
 * PHASE UI-01C + 02B + 02C canonical Attendance Verification Bottom Sheet.
 * Honest policy:
 * - Uses real CameraX front camera capture (never dummy/placeholder images).
 * - Displays actual captured photo preview and releases camera hardware while reviewing.
 * - Supports retake before confirmation and cleans up replaced temp cache files.
 * - Never claims face recognition or liveness detection passed unless truly configured & verified.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceVerificationBottomSheet(
  uiState: NexUiState,
  onDismiss: () -> Unit,
  onLocationEvidenceUpdated: (LocationEvidence) -> Unit,
  onSelfieCaptured: (localPath: String) -> Unit,
  onConfirmSubmit: () -> Unit,
  onSelfieCapturedResult: ((CapturedSelfieResult) -> Unit)? = null,
  onRetakeSelfie: (() -> Unit)? = null,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val locationRepo = remember(context) { AndroidLocationRepository(context) }
  val networkMonitor = remember(context) { AndroidGeofenceNetworkMonitor(context) }
  val isOnline by networkMonitor.isOnline.collectAsState()
  DisposableEffect(networkMonitor) {
    networkMonitor.start()
    onDispose { networkMonitor.stop() }
  }

  var hasCameraPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    )
  }
  var hasLocationPermission by remember { mutableStateOf(locationRepo.hasLocationPermission()) }
  var isGpsEnabled by remember { mutableStateOf(locationRepo.isGpsEnabled()) }
  var captureController by remember { mutableStateOf<CameraCaptureController?>(null) }
  var cameraError by remember { mutableStateOf<String?>(null) }
  var isCapturing by remember { mutableStateOf(false) }

  val cameraPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      hasCameraPermission = granted
      cameraError = if (!granted) "Izin kamera ditolak. Selfie diperlukan sesuai kebijakan perusahaan." else null
    }
  val locationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
      hasLocationPermission =
        results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
          results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    }

  LaunchedEffect(hasLocationPermission) {
    isGpsEnabled = locationRepo.isGpsEnabled()
    if (hasLocationPermission) {
      val evidence = locationRepo.getCurrentLocationEvidence(uiState.workplace)
      onLocationEvidenceUpdated(evidence)
    } else {
      onLocationEvidenceUpdated(
        LocationEvidence(
          latitude = null,
          longitude = null,
          accuracyMeters = null,
          deviceTimestampMs = System.currentTimeMillis(),
          provider = null,
          distanceMeters = null,
          geofenceRadiusMeters = uiState.workplace.geofenceRadiusMeters,
          validationStatus = GpsValidationStatus.PERMISSION_DENIED,
          message = "Izin lokasi belum diberikan.",
        )
      )
    }
  }

  val isCheckOut = uiState.verificationIsCheckOut
  val gpsStatus = uiState.gpsValidationStatus
  val gpsBadgeText =
    when {
      uiState.gpsDistanceMeters != null && gpsStatus == GpsValidationStatus.GPS_OK ->
        "GPS OK • ${uiState.gpsDistanceMeters}m"
      uiState.gpsDistanceMeters != null -> "${gpsStatus.label} • ${uiState.gpsDistanceMeters}m"
      else -> gpsStatus.label
    }
  val selfieEvidence = uiState.latestSelfieEvidence
  val selfieCaptured = selfieEvidence?.isCaptured == true
  val capturedBitmap =
    remember(selfieEvidence?.localFilePath) {
      val path = selfieEvidence?.localFilePath ?: return@remember null
      runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
    }
  val canConfirm =
    AttendanceStateReducer.canConfirmSubmission(
      state = uiState.attendanceFlowState,
      requireSelfie = uiState.workplace.requireSelfie,
      hasActiveSubmission = uiState.isSubmittingAttendance,
    ) && uiState.selfieUploadStatus != SelfieUploadStatus.UPLOADING

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp, vertical = 6.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = "Verifikasi Kehadiran",
          style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text =
            if (uiState.isUsingRealGps && hasCameraPermission) {
              "GPS Geofencing & CameraX Aktif • Validasi server menyusul"
            } else {
              "GPS Geofencing & Selfie (Pengenalan wajah belum aktif)"
            },
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextMuted,
        )
      }

      // Employee Identity, Date & Attendance Status header card (Phase 02C)
      Surface(
        modifier = Modifier.fillMaxWidth().testTag("verification_employee_identity_card"),
        shape = RoundedCornerShape(14.dp),
        color = NexColors.Surface,
        border = BorderStroke(1.dp, NexColors.Border),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Badge,
              contentDescription = "Identitas karyawan",
              tint = NexColors.Primary,
              modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
              Text(
                text = "${uiState.employee.fullName} • ${uiState.employee.nip}",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = NexColors.TextPrimary,
              )
              Text(
                text = "${uiState.currentDateHeader} • ${uiState.employee.department}",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextMuted,
              )
            }
          }
          Spacer(Modifier.size(8.dp))
          NexStatusBadge(
            text = uiState.attendanceStatus.label,
            style = if (isCheckOut) NexBadgeStyle.Info else NexBadgeStyle.Warning,
          )
        }
      }

      // Camera preview OR real captured photo preview (releases camera hardware while reviewing!)
      if (selfieCaptured && capturedBitmap != null) {
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .height(NexDimensions.VerificationPreviewHeight)
              .clip(RoundedCornerShape(18.dp))
              .background(NexColors.NavyPreview)
        ) {
          Image(
            bitmap = capturedBitmap,
            contentDescription = "Pratinjau foto selfie yang diambil",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().testTag("verification_selfie_preview_image"),
          )
          Surface(
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
            shape = RoundedCornerShape(NexRadius.Pill),
            color = if (gpsStatus == GpsValidationStatus.GPS_OK) NexColors.Primary else NexColors.Error,
          ) {
            Text(
              text = gpsBadgeText,
              color = Color.White,
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
          Surface(
            modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp),
            shape = RoundedCornerShape(NexRadius.Pill),
            color = NexColors.NavyPreview.copy(alpha = 0.88f),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NexColors.TealGlow, modifier = Modifier.size(14.dp))
              Text(
                text = "Pratinjau siap • Belum diunggah ke server",
                color = NexColors.TealGlow,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              )
            }
          }
        }
      } else if (hasCameraPermission && cameraError == null) {
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .height(NexDimensions.VerificationPreviewHeight)
              .clip(RoundedCornerShape(18.dp))
              .background(NexColors.NavyPreview)
        ) {
          CameraPreviewView(
            modifier = Modifier.fillMaxSize(),
            onReady = { ctrl -> captureController = ctrl },
            onError = { msg -> cameraError = msg },
          )
          Box(
            modifier =
              Modifier.align(Alignment.Center)
                .size(116.dp)
                .clip(CircleShape)
                .border(2.dp, Color.White.copy(alpha = 0.7f), CircleShape)
          )
          Surface(
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
            shape = RoundedCornerShape(NexRadius.Pill),
            color = if (gpsStatus == GpsValidationStatus.GPS_OK) NexColors.Primary else NexColors.Error,
          ) {
            Text(
              text = gpsBadgeText,
              color = Color.White,
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
        }
      } else {
        NexVerificationPanel(
          gpsPillText = gpsBadgeText,
          isGpsValid = gpsStatus == GpsValidationStatus.GPS_OK,
          statusHeadline =
            if (selfieCaptured && capturedBitmap == null) "File Selfie Tidak Dapat Dibaca"
            else if (selfieCaptured) "Selfie Tercatat (Belum Diverifikasi Wajah)"
            else "Belum Diverifikasi Kamera",
          statusCaption =
            cameraError ?: "Aktifkan kamera depan untuk mengambil selfie bukti kehadiran",
        )
      }

      // Camera permission / capture / retake & GPS refresh controls
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!hasCameraPermission) {
          NexOutlinedButton(
            text = "Izin Kamera",
            onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
            leadingIcon = Icons.Rounded.CameraAlt,
            modifier = Modifier.weight(1f),
            testTag = "verification_camera_permission_button",
          )
        } else if (selfieCaptured) {
          NexOutlinedButton(
            text = "Ulang Selfie",
            onClick = {
              CameraCaptureController.deleteTemporarySelfie(context, selfieEvidence?.localFilePath)
              cameraError = null
              onRetakeSelfie?.invoke()
            },
            leadingIcon = Icons.Rounded.Refresh,
            modifier = Modifier.weight(1f),
            testTag = "verification_capture_selfie_button",
          )
        } else {
          NexOutlinedButton(
            text = if (isCapturing) "Memproses..." else "Ambil Selfie",
            onClick = {
              val ctrl = captureController ?: return@NexOutlinedButton
              isCapturing = true
              ctrl.captureSelfieResult(
                context = context,
                previousTempPath = selfieEvidence?.localFilePath,
                onCaptured = { result ->
                  isCapturing = false
                  if (onSelfieCapturedResult != null) {
                    onSelfieCapturedResult(result)
                  } else {
                    onSelfieCaptured(result.localFilePath)
                  }
                },
                onError = { msg ->
                  isCapturing = false
                  cameraError = msg
                },
              )
            },
            enabled = captureController != null && !isCapturing && cameraError == null,
            leadingIcon = Icons.Rounded.CameraAlt,
            modifier = Modifier.weight(1f),
            testTag = "verification_capture_selfie_button",
          )
        }

        NexOutlinedButton(
          text = if (hasLocationPermission) "Cek Ulang GPS" else "Izin GPS",
          onClick = {
            isGpsEnabled = locationRepo.isGpsEnabled()
            if (!hasLocationPermission) {
              locationPermissionLauncher.launch(
                arrayOf(
                  Manifest.permission.ACCESS_FINE_LOCATION,
                  Manifest.permission.ACCESS_COARSE_LOCATION,
                )
              )
            } else {
              scope.launch {
                val evidence = locationRepo.getCurrentLocationEvidence(uiState.workplace)
                onLocationEvidenceUpdated(evidence)
              }
            }
          },
          leadingIcon = Icons.Rounded.MyLocation,
          modifier = Modifier.weight(1f),
          testTag = "verification_gps_refresh_button",
        )
      }

      if (hasLocationPermission && !isGpsEnabled) {
        NexOutlinedButton(
          text = "Pengaturan GPS",
          onClick = {
            runCatching { context.startActivity(locationRepo.createLocationSettingsIntent()) }
          },
          leadingIcon = Icons.Rounded.Settings,
          modifier = Modifier.fillMaxWidth(),
          testTag = "verification_open_gps_settings_button",
        )
      }

      if (uiState.latestLocationEvidence?.isMockLocationSuspected == true) {
        Surface(
          modifier = Modifier.fillMaxWidth().testTag("verification_mock_warning_banner"),
          shape = RoundedCornerShape(14.dp),
          color = NexColors.Warning.copy(alpha = 0.12f),
          border = BorderStroke(1.dp, NexColors.Warning.copy(alpha = 0.4f)),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.WarningAmber,
              contentDescription = "Peringatan lokasi memerlukan tinjauan",
              tint = NexColors.Warning,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = "Indikator lokasi tiruan terdeteksi. Ini bukan bukti otomatis pelanggaran — nonaktifkan aplikasi lokasi palsu lalu pindai ulang, atau ajukan tinjauan HR.",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextPrimary,
            )
          }
        }
      }

      // Location validation card
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = NexColors.Surface,
        border = BorderStroke(1.dp, NexColors.Border),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          val confidenceLabel =
            GeofenceGeospatialEngine.evaluateConfidence(
              hasCoordinates = uiState.latestLocationEvidence?.latitude != null,
              accuracyMeters = uiState.latestLocationEvidence?.accuracyMeters,
              maxAccuracyMeters = uiState.workplace.maxAccuracyMeters,
              highConfidenceAccuracyMeters = 20,
              signedBoundaryMarginMeters =
                uiState.gpsDistanceMeters?.let { (it - uiState.workplace.geofenceRadiusMeters).toDouble() },
              boundaryToleranceMeters = 10,
              sampleSpreadMeters = null,
              maxSampleSpreadMeters = 35,
            ).label
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = uiState.workplace.address,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            Text(
              text = "Waktu: ${uiState.liveClockText.take(5)} ${uiState.workplace.timezoneLabel} • ${uiState.gpsStatusNote}",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextMuted,
            )
            Text(
              text = "Kualitas GPS: $confidenceLabel • Jaringan: ${if (isOnline) "Online" else "Offline (Pending Sync bila diizinkan)"}",
              style = MaterialTheme.typography.labelSmall,
              color = if (isOnline) NexColors.TextSecondary else NexColors.Warning,
              modifier = Modifier.testTag("verification_network_confidence_label"),
            )
          }
          Spacer(Modifier.size(8.dp))
          val badgeStyle =
            when (gpsStatus) {
              GpsValidationStatus.GPS_OK -> NexBadgeStyle.Success
              GpsValidationStatus.CHECKING -> NexBadgeStyle.Info
              GpsValidationStatus.LOW_ACCURACY -> NexBadgeStyle.Warning
              else -> NexBadgeStyle.Error
            }
          NexStatusBadge(
            text = if (gpsStatus == GpsValidationStatus.GPS_OK) "Valid" else "Tidak Valid",
            style = badgeStyle,
          )
        }
      }

      // Upload & Integrity Status + Honest Identity Mode Card (Phase 02C)
      Surface(
        modifier = Modifier.fillMaxWidth().testTag("verification_upload_status_badge"),
        shape = RoundedCornerShape(14.dp),
        color = NexColors.Surface,
        border = BorderStroke(1.dp, NexColors.Border),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Status Bukti Selfie",
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            val upStyle =
              when (uiState.selfieUploadStatus) {
                SelfieUploadStatus.UPLOADED, SelfieUploadStatus.LINKED -> NexBadgeStyle.Success
                SelfieUploadStatus.UPLOAD_FAILED -> NexBadgeStyle.Error
                SelfieUploadStatus.AUTHORIZING, SelfieUploadStatus.UPLOADING -> NexBadgeStyle.Info
                else -> NexBadgeStyle.Warning
              }
            NexStatusBadge(text = uiState.selfieUploadStatus.label, style = upStyle)
          }
          if (selfieEvidence != null && selfieEvidence.fileSizeBytes != null) {
            val kb = (selfieEvidence.fileSizeBytes / 1024L).coerceAtLeast(1L)
            val shortHash = selfieEvidence.sha256Hex?.take(12)?.let { " • SHA256:$it…" }.orEmpty()
            Text(
              text = "JPEG ${kb} KB (${selfieEvidence.widthPx}×${selfieEvidence.heightPx})$shortHash",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextMuted,
            )
          }
          Text(
            text = "Mode verifikasi: Bukti Foto • Pengenalan wajah & liveness otomatis belum dikonfigurasi.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
          if (!uiState.selfieUploadError.isNullOrBlank()) {
            Text(
              text = uiState.selfieUploadError,
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.Error,
            )
          }
        }
      }

      // UU PDP Privacy Notice
      Surface(
        modifier = Modifier.fillMaxWidth().testTag("verification_privacy_notice"),
        shape = RoundedCornerShape(12.dp),
        color = NexColors.Primary.copy(alpha = 0.06f),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(Icons.Rounded.Lock, contentDescription = null, tint = NexColors.Primary, modifier = Modifier.size(16.dp))
          Text(
            text = "Foto disimpan di storage privat perusahaan khusus verifikasi kehadiran (UU PDP), dengan akses terbatas & masa retensi. Tidak menyimpan templat biometrik.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }

      if (!canConfirm && uiState.workplace.requireSelfie) {
        val hint =
          when {
            gpsStatus != GpsValidationStatus.GPS_OK ->
              "Konfirmasi dinonaktifkan sampai lokasi berada dalam radius valid."
            !selfieCaptured ->
              "Konfirmasi dinonaktifkan sampai foto selfie bukti kehadiran diambil."
            uiState.attendanceFlowState is AttendanceFlowState.LocationInvalid ->
              (uiState.attendanceFlowState).evidence.message
            else -> null
          }
        if (hint != null) {
          Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.Warning,
          )
        }
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NexSecondaryButton(
          text = "Batal",
          onClick = onDismiss,
          modifier = Modifier.weight(0.9f),
          testTag = "verification_cancel_button",
        )
        NexLoadingButton(
          text = if (isCheckOut) "Konfirmasi Check-out" else "Konfirmasi Check-in",
          loadingText = "Mengirim...",
          isLoading = uiState.isSubmittingAttendance,
          enabled = canConfirm,
          onClick = onConfirmSubmit,
          modifier = Modifier.weight(1.35f),
          testTag = "verification_confirm_button",
        )
      }
      Spacer(modifier = Modifier.height(10.dp))
    }
  }
}
