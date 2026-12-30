package com.example.feature.attendance.geofence

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.auth.AuthBackendMode
import com.example.core.location.GeofenceEvaluator
import com.example.core.location.LocationHelper
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceShiftSnapshot
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.dashboard.domain.LocationEvidence
import com.example.feature.dashboard.domain.Workplace
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class GeofenceVerificationUiState(
  val actor: AttendanceActorContext? = null,
  val isCheckOut: Boolean = false,
  val assignedLocations: List<WorkLocation> = emptyList(),
  val selectedLocationId: String? = null,
  val policy: GeofencePolicy = GeofencePolicy(id = "geopol-default", tenantId = ""),
  val snapshot: LocationSnapshot =
    LocationSnapshot(
      acquisitionState = LocationAcquisitionState.SEARCHING,
      message = "Menyiapkan sensor lokasi perangkat...",
    ),
  val evaluation: GeofenceEvaluationResult? = null,
  val isAcquiringLocation: Boolean = false,
  val isSubmitting: Boolean = false,
  val hasAnyLocationPermission: Boolean = false,
  val hasPreciseLocationPermission: Boolean = false,
  val isGpsEnabled: Boolean = false,
  val backendMode: AuthBackendMode = AuthBackendMode.BLOCKED_NOT_CONFIGURED,
  val submitSuccessMessage: String? = null,
  val submitErrorMessage: String? = null,
  val lastEvaluatedAtEpochMs: Long? = null,
  val isAttendanceAlreadyCompleted: Boolean = false,
  val attendanceCompletedReason: String? = null,
) {
  val selectedLocation: WorkLocation?
    get() =
      assignedLocations.firstOrNull { it.id == selectedLocationId }
        ?: evaluation?.matchedLocation
        ?: assignedLocations.firstOrNull()

  val isMockFlagged: Boolean
    get() =
      snapshot.isMockSuspected ||
        evaluation?.riskEvaluation?.signals?.contains(SpoofingRiskSignal.MOCK_LOCATION_FLAG) == true

  val distanceMetersForSelected: Int?
    get() {
      val lat = snapshot.latitude ?: return null
      val lng = snapshot.longitude ?: return null
      val loc = selectedLocation ?: return evaluation?.distanceMeters
      return LocationHelper.haversineMeters(lat, lng, loc.latitude, loc.longitude).toInt()
    }

  val isWithinSelectedRadius: Boolean
    get() {
      val loc = selectedLocation ?: return false
      val dist = distanceMetersForSelected ?: return false
      return dist <= loc.geofenceRadiusMeters
    }

  val canSubmit: Boolean
    get() =
      !isAcquiringLocation &&
        !isSubmitting &&
        !isAttendanceAlreadyCompleted &&
        submitSuccessMessage == null &&
        evaluation?.accepted == true &&
        snapshot.acquisitionState != LocationAcquisitionState.PERMISSION_REQUIRED &&
        snapshot.acquisitionState != LocationAcquisitionState.GPS_DISABLED

  val primaryActionLabel: String
    get() =
      when {
        isAttendanceAlreadyCompleted -> "Absensi Tercatat"
        submitSuccessMessage != null -> if (isCheckOut) "Check-out Tercatat" else "Check-in Tercatat"
        evaluation?.requiresReview == true && evaluation.accepted -> "Kirim untuk Tinjauan"
        isCheckOut -> "Check-out di Lokasi"
        else -> "Check-in di Lokasi"
      }

  fun toLocationEvidence(nowMs: Long = System.currentTimeMillis()): LocationEvidence {
    val target = selectedLocation
    val radius = evaluation?.configuredRadiusMeters ?: target?.geofenceRadiusMeters ?: 100
    val distance = distanceMetersForSelected ?: evaluation?.distanceMeters
    val status =
      when (snapshot.acquisitionState) {
        LocationAcquisitionState.PERMISSION_REQUIRED -> GpsValidationStatus.PERMISSION_DENIED
        LocationAcquisitionState.GPS_DISABLED,
        LocationAcquisitionState.TIMEOUT,
        LocationAcquisitionState.LOCATION_UNAVAILABLE -> GpsValidationStatus.UNAVAILABLE
        LocationAcquisitionState.SEARCHING,
        LocationAcquisitionState.GPS_ACTIVE -> GpsValidationStatus.CHECKING
        LocationAcquisitionState.PRECISE_LOCATION_REQUIRED,
        LocationAcquisitionState.LOW_ACCURACY -> GpsValidationStatus.LOW_ACCURACY
        LocationAcquisitionState.LOCATION_FOUND ->
          when (evaluation?.decision) {
            GeofenceDecision.INSIDE_GEOFENCE -> GpsValidationStatus.GPS_OK
            GeofenceDecision.OUTSIDE_GEOFENCE -> GpsValidationStatus.OUTSIDE_GEOFENCE
            GeofenceDecision.LOCATION_INACCURATE -> GpsValidationStatus.LOW_ACCURACY
            GeofenceDecision.LOCATION_REQUIRES_REVIEW -> GpsValidationStatus.LOW_ACCURACY
            GeofenceDecision.LOCATION_NOT_ALLOWED,
            GeofenceDecision.LOCATION_UNAVAILABLE,
            null -> GpsValidationStatus.UNAVAILABLE
          }
      }
    return LocationEvidence(
      latitude = snapshot.latitude,
      longitude = snapshot.longitude,
      accuracyMeters = snapshot.accuracyMeters,
      deviceTimestampMs = snapshot.locationTimestampMs ?: nowMs,
      provider = snapshot.provider,
      distanceMeters = distance,
      geofenceRadiusMeters = radius,
      isMockLocationSuspected = isMockFlagged,
      validationStatus = status,
      message = evaluation?.reason ?: snapshot.message,
    )
  }
}

class GeofenceVerificationViewModel(
  private val repository: NexGeofenceRepository = NexGeofenceRepository(),
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

  private val _uiState = MutableStateFlow(GeofenceVerificationUiState(backendMode = repository.mode))
  val uiState: StateFlow<GeofenceVerificationUiState> = _uiState.asStateFlow()

  private var assignedShift: AttendanceShiftSnapshot? = null
  private var isConfigured = false

  fun configure(
    actor: AttendanceActorContext,
    fallbackWorkplace: Workplace,
    isCheckOut: Boolean,
    shift: AttendanceShiftSnapshot? = null,
    hasAnyPermission: Boolean,
    hasPrecisePermission: Boolean,
    isGpsEnabled: Boolean,
    isAttendanceAlreadyCompleted: Boolean = false,
    attendanceCompletedReason: String? = null,
  ) {
    assignedShift = shift
    if (isConfigured && _uiState.value.actor?.tenantId == actor.tenantId && _uiState.value.actor?.employeeId == actor.employeeId) {
      _uiState.update {
        val modeChanged =
          it.isCheckOut != isCheckOut || it.isAttendanceAlreadyCompleted != isAttendanceAlreadyCompleted
        it.copy(
          actor = actor,
          isCheckOut = isCheckOut,
          hasAnyLocationPermission = hasAnyPermission,
          hasPreciseLocationPermission = hasPrecisePermission,
          isGpsEnabled = isGpsEnabled,
          backendMode = repository.mode,
          isAttendanceAlreadyCompleted = isAttendanceAlreadyCompleted,
          attendanceCompletedReason = attendanceCompletedReason,
          submitSuccessMessage = if (modeChanged) null else it.submitSuccessMessage,
          submitErrorMessage = if (modeChanged) null else it.submitErrorMessage,
        )
      }
      return
    }
    isConfigured = true

    val existingLocations = repository.listWorkLocations(actor).getOrDefault(emptyList())
    val fallbackLocation =
      WorkLocation(
        id = fallbackWorkplace.id,
        tenantId = actor.tenantId,
        branchId = actor.branchId,
        name = fallbackWorkplace.name,
        type = WorkLocationType.HEAD_OFFICE,
        address = fallbackWorkplace.address,
        latitude = fallbackWorkplace.latitude,
        longitude = fallbackWorkplace.longitude,
        geofenceRadiusMeters = fallbackWorkplace.geofenceRadiusMeters,
        maxAccuracyMeters = fallbackWorkplace.maxAccuracyMeters,
        timezoneId = fallbackWorkplace.timezoneId,
        isActive = true,
      )
    val resolvedLocations = existingLocations.ifEmpty { listOf(fallbackLocation) }
    val initialPolicy =
      repository.snapshotGeofenceState().policies.values
        .firstOrNull { it.tenantId == actor.tenantId && it.isActive }
        ?: GeofencePolicy(
          id = "geopol-default-${actor.tenantId}",
          tenantId = actor.tenantId,
          maxAccuracyMeters = fallbackWorkplace.maxAccuracyMeters,
          maxLocationAgeSeconds = (GeofenceEvaluator.MAX_LOCATION_AGE_MS / 1000L).toInt(),
          restrictToAssignedLocations = existingLocations.isNotEmpty(),
          allowBranchFallback = true,
        )

    // Ensure the repository has the workplace registered for authoritative Haversine checks
    // when running without pre-populated tenant directory rows.
    if (existingLocations.isEmpty()) {
      viewModelScope.launch {
        val adminSeedActor =
          actor.copy(
            role = NexRole.TENANT_ADMIN,
            isSessionValid = true,
          )
        repository.upsertWorkLocation(adminSeedActor, fallbackLocation)
        actor.employeeId?.let { empId ->
          repository.assignEmployeeLocation(adminSeedActor, empId, fallbackLocation.id, isPrimary = true)
        }
        repository.upsertPolicy(adminSeedActor, initialPolicy)
      }
    }

    val initialSnapshot =
      when {
        !hasAnyPermission ->
          LocationSnapshot(
            acquisitionState = LocationAcquisitionState.PERMISSION_REQUIRED,
            isPrecisePermission = false,
            isGpsEnabled = isGpsEnabled,
            message = "Izin lokasi diperlukan untuk memverifikasi keberadaan Anda di radius kerja.",
          )
        !isGpsEnabled ->
          LocationSnapshot(
            acquisitionState = LocationAcquisitionState.GPS_DISABLED,
            isPrecisePermission = hasPrecisePermission,
            isGpsEnabled = false,
            message = "Layanan GPS perangkat tidak aktif. Aktifkan Lokasi di Pengaturan perangkat.",
          )
        else ->
          LocationSnapshot(
            acquisitionState = LocationAcquisitionState.SEARCHING,
            isPrecisePermission = hasPrecisePermission,
            isGpsEnabled = true,
            message = "Memindai sinyal GPS perangkat...",
          )
      }

    val primaryAssignedId =
      actor.employeeId?.let { empId ->
        repository.snapshotGeofenceState().assignments
          .firstOrNull { it.tenantId == actor.tenantId && it.employeeId == empId && it.isActive && it.isPrimary }
          ?.workLocationId
      }
    val initialSelectedId =
      resolvedLocations.firstOrNull { it.id == primaryAssignedId }?.id
        ?: resolvedLocations.firstOrNull { it.id == fallbackWorkplace.id }?.id
        ?: resolvedLocations.firstOrNull()?.id

    _uiState.value =
      GeofenceVerificationUiState(
        actor = actor,
        isCheckOut = isCheckOut,
        assignedLocations = resolvedLocations,
        selectedLocationId = initialSelectedId,
        policy = initialPolicy,
        snapshot = initialSnapshot,
        hasAnyLocationPermission = hasAnyPermission,
        hasPreciseLocationPermission = hasPrecisePermission,
        isGpsEnabled = isGpsEnabled,
        backendMode = repository.mode,
        isAttendanceAlreadyCompleted = isAttendanceAlreadyCompleted,
        attendanceCompletedReason = attendanceCompletedReason,
      )
  }

  fun syncDeviceLocationState(
    hasAnyPermission: Boolean,
    hasPrecisePermission: Boolean,
    isGpsEnabled: Boolean,
  ) {
    _uiState.update { current ->
      val updatedSnapshot =
        when {
          !hasAnyPermission ->
            current.snapshot.copy(
              acquisitionState = LocationAcquisitionState.PERMISSION_REQUIRED,
              isPrecisePermission = false,
              isGpsEnabled = isGpsEnabled,
              message = "Izin lokasi diperlukan untuk memverifikasi keberadaan Anda di radius kerja.",
            )
          !isGpsEnabled ->
            current.snapshot.copy(
              acquisitionState = LocationAcquisitionState.GPS_DISABLED,
              isPrecisePermission = hasPrecisePermission,
              isGpsEnabled = false,
              message = "Layanan GPS perangkat tidak aktif. Aktifkan Lokasi di Pengaturan perangkat.",
            )
          else ->
            current.snapshot.copy(
              isPrecisePermission = hasPrecisePermission,
              isGpsEnabled = true,
            )
        }
      current.copy(
        hasAnyLocationPermission = hasAnyPermission,
        hasPreciseLocationPermission = hasPrecisePermission,
        isGpsEnabled = isGpsEnabled,
        snapshot = updatedSnapshot,
      )
    }
  }

  fun selectLocation(locationId: String, bearerJwt: String? = null) {
    val current = _uiState.value
    if (current.assignedLocations.none { it.id == locationId }) return

    val snap = current.snapshot
    val actor = current.actor
    val canReEvaluate =
      actor != null &&
        snap.latitude != null &&
        snap.longitude != null &&
        snap.acquisitionState != LocationAcquisitionState.PERMISSION_REQUIRED &&
        snap.acquisitionState != LocationAcquisitionState.GPS_DISABLED &&
        snap.acquisitionState != LocationAcquisitionState.TIMEOUT &&
        snap.acquisitionState != LocationAcquisitionState.LOCATION_UNAVAILABLE

    if (!canReEvaluate) {
      _uiState.update {
        it.copy(
          selectedLocationId = locationId,
          submitErrorMessage = null,
        )
      }
      return
    }

    if (repository.mode == AuthBackendMode.LIVE_SUPABASE && !bearerJwt.isNullOrBlank()) {
      _uiState.update {
        it.copy(
          selectedLocationId = locationId,
          submitErrorMessage = null,
        )
      }
      viewModelScope.launch {
        applySnapshotAndEvaluate(
          snapshot = snap,
          bearerJwt = bearerJwt,
          preferredLocationId = locationId,
        )
      }
    } else {
      val nowMs = clockMs()
      val updatedEval =
        repository.evaluateLocationLocal(
          actor = actor!!,
          snapshot = snap,
          serverNowEpochMs = nowMs,
          shiftId = assignedShift?.shiftId,
          preferredLocationId = locationId,
        )
      _uiState.update {
        it.copy(
          selectedLocationId = updatedEval.matchedLocation?.id ?: locationId,
          evaluation = updatedEval,
          lastEvaluatedAtEpochMs = nowMs,
          submitErrorMessage = null,
        )
      }
    }
  }

  fun acquireAndEvaluate(
    hasAnyPermission: Boolean,
    hasPrecisePermission: Boolean,
    isGpsEnabled: Boolean,
    fetcher: suspend (maxAgeMs: Long, maxAccuracyMeters: Int) -> LocationSnapshot,
  ) {
    syncDeviceLocationState(hasAnyPermission, hasPrecisePermission, isGpsEnabled)
    if (!hasAnyPermission || !isGpsEnabled) {
      _uiState.update { it.copy(isAcquiringLocation = false, evaluation = null) }
      return
    }

    val currentPolicy = _uiState.value.policy
    val maxAccuracy = _uiState.value.selectedLocation?.maxAccuracyMeters ?: currentPolicy.maxAccuracyMeters
    val maxAgeMs = currentPolicy.maxLocationAgeSeconds * 1000L

    _uiState.update {
      it.copy(
        isAcquiringLocation = true,
        submitErrorMessage = null,
        snapshot =
          it.snapshot.copy(
            acquisitionState = LocationAcquisitionState.SEARCHING,
            isPrecisePermission = hasPrecisePermission,
            isGpsEnabled = true,
            message = "Mengambil koordinat GPS terkini...",
          ),
      )
    }

    viewModelScope.launch {
      val snapshot = fetcher(maxAgeMs, maxAccuracy)
      applySnapshotAndEvaluate(snapshot)
    }
  }

  suspend fun applySnapshotAndEvaluate(
    snapshot: LocationSnapshot,
    bearerJwt: String? = null,
    preferredLocationId: String? = null,
  ) {
    val state = _uiState.value
    val actor = state.actor
    val nowMs = clockMs()

    if (actor == null ||
      snapshot.acquisitionState == LocationAcquisitionState.PERMISSION_REQUIRED ||
      snapshot.acquisitionState == LocationAcquisitionState.GPS_DISABLED ||
      snapshot.acquisitionState == LocationAcquisitionState.TIMEOUT ||
      snapshot.acquisitionState == LocationAcquisitionState.LOCATION_UNAVAILABLE
    ) {
      _uiState.update {
        it.copy(
          snapshot = snapshot,
          evaluation = null,
          isAcquiringLocation = false,
          hasAnyLocationPermission =
            if (snapshot.acquisitionState == LocationAcquisitionState.PERMISSION_REQUIRED) false
            else it.hasAnyLocationPermission,
          hasPreciseLocationPermission = snapshot.isPrecisePermission,
          isGpsEnabled = snapshot.isGpsEnabled,
          lastEvaluatedAtEpochMs = nowMs,
        )
      }
      return
    }

    // Ensure at least the currently selected fallback workplace is registered in the engine.
    val selected = state.selectedLocation
    if (selected != null && repository.snapshotGeofenceState().locations.none { it.value.tenantId == actor.tenantId }) {
      val adminSeedActor = actor.copy(role = NexRole.TENANT_ADMIN, isSessionValid = true)
      repository.upsertWorkLocation(adminSeedActor, selected)
      actor.employeeId?.let { empId ->
        repository.assignEmployeeLocation(adminSeedActor, empId, selected.id, isPrimary = true)
      }
      repository.upsertPolicy(adminSeedActor, state.policy)
    }

    val evalResult =
      repository.evaluateLocation(
        actor = actor,
        snapshot = snapshot,
        eventType = if (state.isCheckOut) LocationEventType.CHECK_OUT else LocationEventType.CHECK_IN,
        bearerJwt = bearerJwt,
        serverNowEpochMs = nowMs,
        shiftId = assignedShift?.shiftId,
        preferredLocationId = preferredLocationId,
      )

    evalResult.fold(
      onSuccess = { evaluation ->
        _uiState.update {
          it.copy(
            snapshot = snapshot,
            evaluation = evaluation,
            selectedLocationId = evaluation.matchedLocation?.id ?: it.selectedLocationId,
            isAcquiringLocation = false,
            hasAnyLocationPermission = true,
            hasPreciseLocationPermission = snapshot.isPrecisePermission,
            isGpsEnabled = snapshot.isGpsEnabled,
            lastEvaluatedAtEpochMs = nowMs,
            submitErrorMessage = null,
          )
        }
      },
      onFailure = { error ->
        _uiState.update {
          it.copy(
            snapshot = snapshot,
            evaluation = null,
            isAcquiringLocation = false,
            lastEvaluatedAtEpochMs = nowMs,
            submitErrorMessage = error.localizedMessage ?: "Gagal memvalidasi lokasi ke server.",
          )
        }
      },
    )
  }

  fun submitVerifiedLocationAttendance(
    bearerJwt: String? = null,
    onCompleted: (LocationEvidence, GeofenceEvaluationResult) -> Unit = { _, _ -> },
  ) {
    val state = _uiState.value
    val actor = state.actor ?: return
    if (!state.canSubmit) return

    _uiState.update { it.copy(isSubmitting = true, submitErrorMessage = null) }
    val idempotencyKey = "geo-${UUID.randomUUID()}"
    val nowMs = clockMs()

    viewModelScope.launch {
      val result =
        if (state.isCheckOut) {
          repository.checkOutWithLocation(
            actor = actor,
            assignedShift = assignedShift,
            idempotencyKey = idempotencyKey,
            snapshot = state.snapshot,
            bearerJwt = bearerJwt,
            serverNowEpochMs = nowMs,
            preferredLocationId = state.selectedLocationId,
          )
        } else {
          repository.checkInWithLocation(
            actor = actor,
            assignedShift = assignedShift,
            idempotencyKey = idempotencyKey,
            snapshot = state.snapshot,
            bearerJwt = bearerJwt,
            serverNowEpochMs = nowMs,
            preferredLocationId = state.selectedLocationId,
          )
        }

      result.fold(
        onSuccess = { (_, evaluation) ->
          val msg =
            when {
              evaluation.requiresReview ->
                "Lokasi terkirim untuk tinjauan HR/Admin (${evaluation.matchedLocation?.name ?: "Lokasi kerja"})."
              state.isCheckOut ->
                "Check-out terverifikasi di ${evaluation.matchedLocation?.name ?: "Lokasi kerja"} (${evaluation.distanceMeters ?: 0}m)."
              else ->
                "Check-in terverifikasi di ${evaluation.matchedLocation?.name ?: "Lokasi kerja"} (${evaluation.distanceMeters ?: 0}m)."
            }
          _uiState.update {
            it.copy(
              isSubmitting = false,
              evaluation = evaluation,
              submitSuccessMessage = msg,
              submitErrorMessage = null,
            )
          }
          onCompleted(_uiState.value.toLocationEvidence(nowMs), evaluation)
        },
        onFailure = { err ->
          val updatedEval = (err as? GeofenceRejectedException)?.evaluation
          _uiState.update {
            it.copy(
              isSubmitting = false,
              evaluation = updatedEval ?: it.evaluation,
              submitErrorMessage = err.localizedMessage ?: "Absensi lokasi ditolak oleh kebijakan geofence.",
            )
          }
        },
      )
    }
  }

  fun clearSubmissionBanners() {
    _uiState.update { it.copy(submitSuccessMessage = null, submitErrorMessage = null) }
  }

  fun clearError() {
    _uiState.update { it.copy(submitErrorMessage = null) }
  }
}
