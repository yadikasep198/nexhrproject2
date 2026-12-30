package com.example.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.feature.attendance.geofence.GeofenceGeospatialEngine
import com.example.feature.attendance.geofence.GpsConfidenceLevel
import com.example.feature.attendance.geofence.LocationAcquisitionState
import com.example.feature.attendance.geofence.LocationSample
import com.example.feature.attendance.geofence.LocationSnapshot
import com.example.feature.attendance.geofence.PlayIntegritySignalStatus
import com.example.feature.attendance.geofence.PlayIntegrityVerifier
import com.example.feature.attendance.geofence.UnconfiguredPlayIntegrityVerifier
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.dashboard.domain.LocationEvidence
import com.example.feature.dashboard.domain.LocationRepository
import com.example.feature.dashboard.domain.Workplace
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Pure location evaluation rules extracted for unit testing.
 * Never treats a granted permission alone or stale last-known fix as proof of valid location.
 */
object GeofenceEvaluator {
  const val MAX_LOCATION_AGE_MS = 120_000L
  const val DEFAULT_ACQUISITION_TIMEOUT_MS = 10_000L

  fun isFreshAndAccurateLastKnown(
    locationTimestampMs: Long?,
    accuracyMeters: Float?,
    isMock: Boolean,
    nowMs: Long,
    maxAgeMs: Long = MAX_LOCATION_AGE_MS,
    maxAccuracyMeters: Int = 50,
  ): Boolean {
    if (isMock || locationTimestampMs == null || accuracyMeters == null) return false
    val ageMs = nowMs - locationTimestampMs
    return ageMs in 0..maxAgeMs && accuracyMeters > 0f && accuracyMeters <= maxAccuracyMeters
  }

  /**
   * Computes monotonic location age using `elapsedRealtimeNanos` when available to resist wall-clock rollbacks.
   */
  fun computeEffectiveAgeSeconds(
    wallClockNowMs: Long,
    locationWallClockMs: Long,
    elapsedRealtimeNowNanos: Long? = null,
    locationElapsedRealtimeNanos: Long? = null,
  ): Int {
    val wallAgeSec = ((wallClockNowMs - locationWallClockMs) / 1000L).toInt()
    if (elapsedRealtimeNowNanos != null &&
      locationElapsedRealtimeNanos != null &&
      locationElapsedRealtimeNanos > 0L
    ) {
      val monoAgeSec = ((elapsedRealtimeNowNanos - locationElapsedRealtimeNanos) / 1_000_000_000L).toInt()
      // If wall clock rolled backwards, prefer the larger monotonic age.
      if (monoAgeSec >= 0) return maxOf(wallAgeSec, monoAgeSec)
    }
    return wallAgeSec
  }

  fun evaluate(
    workplace: Workplace,
    latitude: Double?,
    longitude: Double?,
    accuracyMeters: Float?,
    locationTimestampMs: Long?,
    nowMs: Long,
    provider: String?,
    isMockSuspected: Boolean = false,
  ): LocationEvidence {
    if (latitude == null || longitude == null || locationTimestampMs == null) {
      return LocationEvidence(
        latitude = null,
        longitude = null,
        accuracyMeters = null,
        deviceTimestampMs = nowMs,
        provider = provider,
        distanceMeters = null,
        geofenceRadiusMeters = workplace.geofenceRadiusMeters,
        isMockLocationSuspected = false,
        validationStatus = GpsValidationStatus.UNAVAILABLE,
        message = "Lokasi GPS tidak tersedia. Pastikan layanan lokasi aktif.",
      )
    }

    val ageMs = nowMs - locationTimestampMs
    if (ageMs > MAX_LOCATION_AGE_MS || ageMs < -30_000L) {
      return LocationEvidence(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyMeters,
        deviceTimestampMs = locationTimestampMs,
        provider = provider,
        distanceMeters = LocationHelper.haversineMeters(latitude, longitude, workplace.latitude, workplace.longitude).toInt(),
        geofenceRadiusMeters = workplace.geofenceRadiusMeters,
        isMockLocationSuspected = isMockSuspected,
        validationStatus = GpsValidationStatus.UNAVAILABLE,
        message = "Data lokasi sudah kedaluwarsa. Muat ulang posisi GPS.",
      )
    }

    val distance = LocationHelper.haversineMeters(latitude, longitude, workplace.latitude, workplace.longitude).toInt()
    if (accuracyMeters == null || accuracyMeters > workplace.maxAccuracyMeters) {
      return LocationEvidence(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyMeters,
        deviceTimestampMs = locationTimestampMs,
        provider = provider,
        distanceMeters = distance,
        geofenceRadiusMeters = workplace.geofenceRadiusMeters,
        isMockLocationSuspected = isMockSuspected,
        validationStatus = GpsValidationStatus.LOW_ACCURACY,
        message = "Akurasi GPS rendah (±${accuracyMeters?.toInt() ?: 0}m, maks ${workplace.maxAccuracyMeters}m).",
      )
    }

    if (distance > workplace.geofenceRadiusMeters) {
      return LocationEvidence(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyMeters,
        deviceTimestampMs = locationTimestampMs,
        provider = provider,
        distanceMeters = distance,
        geofenceRadiusMeters = workplace.geofenceRadiusMeters,
        isMockLocationSuspected = isMockSuspected,
        validationStatus = GpsValidationStatus.OUTSIDE_GEOFENCE,
        message = "Anda berada di luar radius kerja (${distance}m dari batas ${workplace.geofenceRadiusMeters}m).",
      )
    }

    if (isMockSuspected) {
      return LocationEvidence(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyMeters,
        deviceTimestampMs = locationTimestampMs,
        provider = provider,
        distanceMeters = distance,
        geofenceRadiusMeters = workplace.geofenceRadiusMeters,
        isMockLocationSuspected = true,
        validationStatus = GpsValidationStatus.UNAVAILABLE,
        message = "Indikator lokasi tiruan (Mock GPS) terdeteksi. Nonaktifkan aplikasi lokasi palsu atau minta tinjauan HR.",
      )
    }

    return LocationEvidence(
      latitude = latitude,
      longitude = longitude,
      accuracyMeters = accuracyMeters,
      deviceTimestampMs = locationTimestampMs,
      provider = provider,
      distanceMeters = distance,
      geofenceRadiusMeters = workplace.geofenceRadiusMeters,
      isMockLocationSuspected = false,
      validationStatus = GpsValidationStatus.GPS_OK,
      message = "Dalam radius kerja (${distance}m, akurasi ±${accuracyMeters.toInt()}m)",
    )
  }
}

/**
 * Hardened foreground-only Android GPS service using Google Play Services Location.
 * - Never requests `ACCESS_BACKGROUND_LOCATION`.
 * - Detects coarse vs precise permission, GPS provider availability, timeout, staleness & mock flag.
 * - Prevents overlapping GPS polls via `Mutex.tryLock()` so attendance UI/camera stays responsive.
 * - Accepts last-known location ONLY when fresh, accurate, and non-mock.
 */
class AndroidLocationRepository(private val context: Context) : LocationRepository {

  private val acquisitionMutex = Mutex()

  fun hasPreciseLocationPermission(): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
      PackageManager.PERMISSION_GRANTED

  override fun hasLocationPermission(): Boolean =
    hasPreciseLocationPermission() ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

  fun isGpsEnabled(): Boolean {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
    return runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        lm.isLocationEnabled
      } else {
        lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
          lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
      }
    }.getOrDefault(false)
  }

  fun createLocationSettingsIntent(): Intent =
    Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

  private fun isMockLocation(loc: Location): Boolean {
    val flag =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) loc.isMock
      else @Suppress("DEPRECATION") loc.isFromMockProvider
    val prov = loc.provider?.lowercase().orEmpty()
    val providerHint = prov.contains("mock") || prov.contains("fake") || prov.contains("spoof")
    return flag || providerHint
  }

  private fun computePrivacySafeDeviceRefHash(): String? =
    runCatching {
      @SuppressLint("HardwareIds")
      val raw = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
      GeofenceGeospatialEngine.hashDeviceReference(raw)
    }.getOrNull()

  /**
   * Collects up to [sampleCount] foreground-only GPS samples, rejects spatial outliers,
   * evaluates horizontal stability/confidence, and attaches an optional Play Integrity verdict.
   * Never blocks camera rendering and never fabricates coordinates or accuracy values.
   */
  @SuppressLint("MissingPermission")
  suspend fun acquireMultiSampleLocationSnapshot(
    sampleCount: Int = 3,
    sampleIntervalMs: Long = 650L,
    timeoutPerSampleMs: Long = 4_500L,
    maxAgeMs: Long = GeofenceEvaluator.MAX_LOCATION_AGE_MS,
    maxAccuracyMeters: Int = 50,
    highConfidenceAccuracyMeters: Int = 20,
    playIntegrityVerifier: PlayIntegrityVerifier = UnconfiguredPlayIntegrityVerifier,
  ): LocationSnapshot {
    val targetSamples = sampleCount.coerceIn(1, 5)
    if (targetSamples == 1) {
      return acquireFreshLocationSnapshot(timeoutPerSampleMs, maxAgeMs, maxAccuracyMeters)
    }
    if (!hasLocationPermission()) {
      return LocationSnapshot(
        acquisitionState = LocationAcquisitionState.PERMISSION_REQUIRED,
        isPrecisePermission = false,
        isGpsEnabled = isGpsEnabled(),
        confidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
        message = "Izin lokasi diperlukan untuk memvalidasi kehadiran.",
      )
    }
    val isPrecise = hasPreciseLocationPermission()
    if (!isGpsEnabled()) {
      return LocationSnapshot(
        acquisitionState = LocationAcquisitionState.GPS_DISABLED,
        isPrecisePermission = isPrecise,
        isGpsEnabled = false,
        confidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
        message = "Layanan GPS perangkat tidak aktif. Aktifkan Lokasi di Pengaturan.",
      )
    }

    val samples = mutableListOf<LocationSample>()
    for (i in 0 until targetSamples) {
      val single = acquireFreshLocationSnapshot(timeoutPerSampleMs, maxAgeMs, maxAccuracyMeters)
      val lat = single.latitude
      val lng = single.longitude
      val acc = single.accuracyMeters
      val ts = single.locationTimestampMs
      if (lat != null && lng != null && acc != null && ts != null) {
        samples +=
          LocationSample(
            latitude = lat,
            longitude = lng,
            accuracyMeters = acc,
            timestampMs = ts,
            provider = single.provider,
            speedMetersPerSecond = single.speedMetersPerSecond,
            isMockSuspected = single.isMockSuspected,
            elapsedRealtimeNanos = single.elapsedRealtimeNanos,
          )
      }
      if (i < targetSamples - 1) delay(sampleIntervalMs)
    }

    val aggregated = GeofenceGeospatialEngine.aggregateSamples(samples)
      ?: return acquireFreshLocationSnapshot(timeoutPerSampleMs, maxAgeMs, maxAccuracyMeters)

    val checkNow = System.currentTimeMillis()
    val ageSec =
      GeofenceEvaluator.computeEffectiveAgeSeconds(
        wallClockNowMs = checkNow,
        locationWallClockMs = aggregated.timestampMs,
        elapsedRealtimeNowNanos = SystemClock.elapsedRealtimeNanos(),
        locationElapsedRealtimeNanos = aggregated.elapsedRealtimeNanos,
      )
    val isStaleOrSkewed = ageSec > (maxAgeMs / 1000L).toInt() || ageSec < -30
    val confidence =
      if (isStaleOrSkewed) GpsConfidenceLevel.LOCATION_UNAVAILABLE
      else GeofenceGeospatialEngine.evaluateConfidence(
        hasCoordinates = true,
        accuracyMeters = aggregated.accuracyMeters,
        maxAccuracyMeters = maxAccuracyMeters,
        highConfidenceAccuracyMeters = highConfidenceAccuracyMeters,
        signedBoundaryMarginMeters = null,
        boundaryToleranceMeters = 10,
        sampleSpreadMeters = aggregated.spreadMeters,
        maxSampleSpreadMeters = 35,
      )
    val acqState =
      when {
        isStaleOrSkewed -> LocationAcquisitionState.LOCATION_UNAVAILABLE
        !isPrecise && aggregated.accuracyMeters > maxAccuracyMeters -> LocationAcquisitionState.PRECISE_LOCATION_REQUIRED
        aggregated.accuracyMeters > maxAccuracyMeters -> LocationAcquisitionState.LOW_ACCURACY
        else -> LocationAcquisitionState.LOCATION_FOUND
      }
    val (integrityStatus, integrityToken) =
      runCatching { playIntegrityVerifier.requestIntegritySignal("${checkNow}:${samples.size}") }
        .getOrDefault(PlayIntegritySignalStatus.UNAVAILABLE to null)

    return LocationSnapshot(
      acquisitionState = acqState,
      latitude = aggregated.selectedLat,
      longitude = aggregated.selectedLng,
      accuracyMeters = aggregated.accuracyMeters,
      locationTimestampMs = aggregated.timestampMs,
      ageSeconds = ageSec,
      provider = aggregated.provider,
      isPrecisePermission = isPrecise,
      isGpsEnabled = true,
      isMockSuspected = aggregated.isMockSuspected,
      isFromLastKnown = false,
      speedMetersPerSecond = aggregated.speedMetersPerSecond,
      sampleCount = aggregated.sampleCount,
      sampleSpreadMeters = aggregated.spreadMeters,
      outliersRejected = aggregated.outliersRejected,
      confidenceLevel = confidence,
      playIntegrityStatus = integrityStatus,
      playIntegrityToken = integrityToken,
      deviceRefHash = computePrivacySafeDeviceRefHash(),
      elapsedRealtimeNanos = aggregated.elapsedRealtimeNanos,
      message =
        "${confidence.label} • ±${aggregated.accuracyMeters.toInt()}m (${aggregated.keptSampleCount}/${aggregated.sampleCount} sampel stabil).",
    )
  }

  @SuppressLint("MissingPermission")
  suspend fun acquireFreshLocationSnapshot(
    timeoutMs: Long = GeofenceEvaluator.DEFAULT_ACQUISITION_TIMEOUT_MS,
    maxAgeMs: Long = GeofenceEvaluator.MAX_LOCATION_AGE_MS,
    maxAccuracyMeters: Int = 50,
  ): LocationSnapshot {
    val now = System.currentTimeMillis()
    if (!hasLocationPermission()) {
      return LocationSnapshot(
        acquisitionState = LocationAcquisitionState.PERMISSION_REQUIRED,
        isPrecisePermission = false,
        isGpsEnabled = isGpsEnabled(),
        confidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
        message = "Izin lokasi diperlukan untuk memvalidasi kehadiran.",
      )
    }
    val isPrecise = hasPreciseLocationPermission()
    if (!isGpsEnabled()) {
      return LocationSnapshot(
        acquisitionState = LocationAcquisitionState.GPS_DISABLED,
        isPrecisePermission = isPrecise,
        isGpsEnabled = false,
        confidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
        message = "Layanan GPS perangkat tidak aktif. Aktifkan Lokasi di Pengaturan.",
      )
    }
    if (!acquisitionMutex.tryLock()) {
      return LocationSnapshot(
        acquisitionState = LocationAcquisitionState.SEARCHING,
        isPrecisePermission = isPrecise,
        isGpsEnabled = true,
        message = "Pencarian lokasi sedang berlangsung...",
      )
    }

    try {
      val fusedClient = LocationServices.getFusedLocationProviderClient(context)
      val cts = CancellationTokenSource()
      val freshLocation: Location? =
        withTimeoutOrNull(timeoutMs) {
          suspendCancellableCoroutine<Location?> { cont ->
            cont.invokeOnCancellation { cts.cancel() }
            runCatching {
              val priority =
                if (isPrecise) Priority.PRIORITY_HIGH_ACCURACY
                else Priority.PRIORITY_BALANCED_POWER_ACCURACY
              fusedClient
                .getCurrentLocation(priority, cts.token)
                .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            }.onFailure {
              if (cont.isActive) cont.resume(null)
            }
          }
        } ?: run {
          cts.cancel()
          null
        }

      var fromLastKnown = false
      val chosen: Location? =
        if (freshLocation != null) {
          freshLocation
        } else {
          val cached =
            withTimeoutOrNull(2_000L) {
              suspendCancellableCoroutine<Location?> { cont ->
                runCatching {
                  fusedClient.lastLocation
                    .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                }.onFailure {
                  if (cont.isActive) cont.resume(null)
                }
              }
            }
          if (cached != null &&
            GeofenceEvaluator.isFreshAndAccurateLastKnown(
              locationTimestampMs = cached.time,
              accuracyMeters = if (cached.hasAccuracy()) cached.accuracy else null,
              isMock = isMockLocation(cached),
              nowMs = System.currentTimeMillis(),
              maxAgeMs = maxAgeMs,
              maxAccuracyMeters = maxAccuracyMeters,
            )
          ) {
            fromLastKnown = true
            cached
          } else {
            null
          }
        }

      if (chosen == null) {
        return LocationSnapshot(
          acquisitionState = if (!isPrecise) LocationAcquisitionState.PRECISE_LOCATION_REQUIRED else LocationAcquisitionState.TIMEOUT,
          isPrecisePermission = isPrecise,
          isGpsEnabled = true,
          confidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
          message =
            if (!isPrecise) "Aktifkan izin Lokasi Presisi agar GPS dapat memverifikasi radius kerja."
            else "Waktu pencarian GPS habis atau sinyal tidak tersedia. Coba pindai ulang di area terbuka.",
        )
      }

      val checkNow = System.currentTimeMillis()
      val ageSec =
        GeofenceEvaluator.computeEffectiveAgeSeconds(
          wallClockNowMs = checkNow,
          locationWallClockMs = chosen.time,
          elapsedRealtimeNowNanos = SystemClock.elapsedRealtimeNanos(),
          locationElapsedRealtimeNanos = chosen.elapsedRealtimeNanos,
        )
      val acc = if (chosen.hasAccuracy()) chosen.accuracy else null
      val isMock = isMockLocation(chosen)
      val isStaleOrSkewed = ageSec > (maxAgeMs / 1000L).toInt() || ageSec < -30
      val acqState =
        when {
          isStaleOrSkewed -> LocationAcquisitionState.LOCATION_UNAVAILABLE
          !isPrecise && (acc == null || acc > maxAccuracyMeters) -> LocationAcquisitionState.PRECISE_LOCATION_REQUIRED
          acc == null || acc > maxAccuracyMeters -> LocationAcquisitionState.LOW_ACCURACY
          else -> LocationAcquisitionState.LOCATION_FOUND
        }
      val confidence =
        if (isStaleOrSkewed) GpsConfidenceLevel.LOCATION_UNAVAILABLE
        else GeofenceGeospatialEngine.evaluateConfidence(
          hasCoordinates = true,
          accuracyMeters = acc,
          maxAccuracyMeters = maxAccuracyMeters,
          highConfidenceAccuracyMeters = 20,
          signedBoundaryMarginMeters = null,
          boundaryToleranceMeters = 10,
          sampleSpreadMeters = null,
          maxSampleSpreadMeters = 35,
        )

      return LocationSnapshot(
        acquisitionState = acqState,
        latitude = chosen.latitude,
        longitude = chosen.longitude,
        accuracyMeters = acc,
        locationTimestampMs = chosen.time,
        ageSeconds = ageSec,
        provider = chosen.provider,
        isPrecisePermission = isPrecise,
        isGpsEnabled = true,
        isMockSuspected = isMock,
        isFromLastKnown = fromLastKnown,
        speedMetersPerSecond = if (chosen.hasSpeed()) chosen.speed else null,
        sampleCount = 1,
        confidenceLevel = confidence,
        deviceRefHash = computePrivacySafeDeviceRefHash(),
        elapsedRealtimeNanos = chosen.elapsedRealtimeNanos.takeIf { it > 0L },
        message =
          when (acqState) {
            LocationAcquisitionState.LOCATION_UNAVAILABLE ->
              "Timestamp lokasi tidak wajar atau kedaluwarsa (${ageSec}d). Muat ulang posisi GPS."
            LocationAcquisitionState.PRECISE_LOCATION_REQUIRED ->
              "Akurasi lokasi terbatas (±${acc?.toInt() ?: 0}m). Aktifkan Lokasi Presisi."
            LocationAcquisitionState.LOW_ACCURACY ->
              "Akurasi GPS rendah (±${acc?.toInt() ?: 0}m, maks ${maxAccuracyMeters}m)."
            else ->
              "Lokasi ditemukan (±${acc?.toInt() ?: 0}m)${if (fromLastKnown) " • cache terbaru" else ""}."
          },
      )
    } finally {
      acquisitionMutex.unlock()
    }
  }

  override suspend fun getCurrentLocationEvidence(workplace: Workplace): LocationEvidence {
    val snapshot =
      acquireFreshLocationSnapshot(
        maxAgeMs = GeofenceEvaluator.MAX_LOCATION_AGE_MS,
        maxAccuracyMeters = workplace.maxAccuracyMeters,
      )
    return when (snapshot.acquisitionState) {
      LocationAcquisitionState.PERMISSION_REQUIRED ->
        LocationEvidence(
          latitude = null,
          longitude = null,
          accuracyMeters = null,
          deviceTimestampMs = System.currentTimeMillis(),
          provider = null,
          distanceMeters = null,
          geofenceRadiusMeters = workplace.geofenceRadiusMeters,
          validationStatus = GpsValidationStatus.PERMISSION_DENIED,
          message = snapshot.message,
        )
      LocationAcquisitionState.GPS_DISABLED,
      LocationAcquisitionState.TIMEOUT,
      LocationAcquisitionState.LOCATION_UNAVAILABLE ->
        LocationEvidence(
          latitude = null,
          longitude = null,
          accuracyMeters = null,
          deviceTimestampMs = System.currentTimeMillis(),
          provider = null,
          distanceMeters = null,
          geofenceRadiusMeters = workplace.geofenceRadiusMeters,
          validationStatus = GpsValidationStatus.UNAVAILABLE,
          message = snapshot.message,
        )
      LocationAcquisitionState.GPS_ACTIVE,
      LocationAcquisitionState.SEARCHING ->
        LocationEvidence(
          latitude = null,
          longitude = null,
          accuracyMeters = null,
          deviceTimestampMs = System.currentTimeMillis(),
          provider = null,
          distanceMeters = null,
          geofenceRadiusMeters = workplace.geofenceRadiusMeters,
          validationStatus = GpsValidationStatus.CHECKING,
          message = snapshot.message,
        )
      LocationAcquisitionState.PRECISE_LOCATION_REQUIRED ->
        LocationEvidence(
          latitude = snapshot.latitude,
          longitude = snapshot.longitude,
          accuracyMeters = snapshot.accuracyMeters,
          deviceTimestampMs = snapshot.locationTimestampMs ?: System.currentTimeMillis(),
          provider = snapshot.provider,
          distanceMeters =
            if (snapshot.latitude != null && snapshot.longitude != null) {
              LocationHelper.haversineMeters(snapshot.latitude, snapshot.longitude, workplace.latitude, workplace.longitude).toInt()
            } else null,
          geofenceRadiusMeters = workplace.geofenceRadiusMeters,
          isMockLocationSuspected = snapshot.isMockSuspected,
          validationStatus = GpsValidationStatus.LOW_ACCURACY,
          message = snapshot.message,
        )
      LocationAcquisitionState.LOW_ACCURACY,
      LocationAcquisitionState.LOCATION_FOUND ->
        GeofenceEvaluator.evaluate(
          workplace = workplace,
          latitude = snapshot.latitude,
          longitude = snapshot.longitude,
          accuracyMeters = snapshot.accuracyMeters,
          locationTimestampMs = snapshot.locationTimestampMs,
          nowMs = System.currentTimeMillis(),
          provider = snapshot.provider,
          isMockSuspected = snapshot.isMockSuspected,
        )
    }
  }
}
