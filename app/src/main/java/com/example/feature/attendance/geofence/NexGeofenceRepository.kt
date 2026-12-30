package com.example.feature.attendance.geofence

import com.example.core.auth.AuthBackendMode
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreDirectoryState
import com.example.feature.attendance.core.AttendanceCoreOperationOutcome
import com.example.feature.attendance.core.AttendanceShiftSnapshot
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * NEXHR ENTERPRISE SMART GEOFENCING REPOSITORY
 *
 * Security invariants:
 * - Never sends `is_inside_geofence`, `risk_score`, `client_timestamp`, or `service_role`.
 * - Sends raw GPS coordinates + accuracy + provider + age + multi-sample spread + device mock flag
 *   + optional Play Integrity token ONLY for backend recomputation.
 * - Enforces `EncryptedOfflineGeofenceQueue` strictly honoring `policy.allowOfflineAttendance`.
 * - Reports `BLOCKED_NOT_CONFIGURED` honestly when live Supabase credentials are absent.
 */
class NexGeofenceRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val geofenceEngine: GeofenceCoreEngine = GeofenceCoreEngine(),
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
  val offlineQueue: EncryptedOfflineGeofenceQueue = EncryptedOfflineGeofenceQueue(),
) {
  private val txMutex = Mutex()
  private var geofenceState = GeofenceDirectoryState()
  private var attendanceState = AttendanceCoreDirectoryState()

  val mode: AuthBackendMode
    get() =
      if (configProvider().isConfigured) AuthBackendMode.LIVE_SUPABASE
      else AuthBackendMode.BLOCKED_NOT_CONFIGURED

  fun snapshotGeofenceState(): GeofenceDirectoryState = geofenceState
  fun snapshotAttendanceState(): AttendanceCoreDirectoryState = attendanceState

  fun listWorkLocations(actor: AttendanceActorContext, includeInactive: Boolean = false): Result<List<WorkLocation>> =
    geofenceEngine.listWorkLocations(geofenceState, actor, includeInactive)

  fun detectOverlappingLocations(actor: AttendanceActorContext): Result<List<GeofenceOverlapPair>> =
    geofenceEngine.detectOverlappingLocations(geofenceState, actor)

  fun listVersions(actor: AttendanceActorContext, workLocationId: String? = null): Result<List<GeofenceVersionRecord>> =
    geofenceEngine.listVersions(geofenceState, actor, workLocationId)

  fun listAuditLogs(actor: AttendanceActorContext): Result<List<GeofenceAuditLog>> =
    geofenceEngine.listAuditLogs(geofenceState, actor)

  fun listFraudEvents(actor: AttendanceActorContext, onlyPending: Boolean = false): Result<List<GeofenceFraudEvent>> =
    geofenceEngine.listFraudEvents(geofenceState, actor, onlyPending)

  private fun polygonToJson(points: List<GeoPoint>): JSONArray =
    JSONArray().apply {
      points.forEach { pt ->
        put(JSONObject().put("lat", pt.latitude).put("lng", pt.longitude))
      }
    }

  suspend fun upsertWorkLocation(
    actor: AttendanceActorContext,
    location: WorkLocation,
    bearerJwt: String? = null,
    changeSummary: String? = null,
  ): Result<WorkLocation> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "upsert_work_location",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("location_id", location.id.takeIf { it.isNotBlank() })
                .put("branch_id", location.branchId)
                .put("code", location.code)
                .put("name", location.name)
                .put("location_type", location.type.name)
                .put("geometry_type", location.geometryType.name)
                .put("polygon_coordinates", polygonToJson(location.polygonPoints))
                .put("priority", location.priority)
                .put("nested_parent_id", location.nestedParentLocationId)
                .put("effective_date", location.effectiveDateIso)
                .put("effective_until", location.effectiveUntilIso)
                .put("is_temporary", location.isTemporary)
                .put("allowed_departments", JSONArray(location.allowedDepartments.toList()))
                .put("allowed_employee_groups", JSONArray(location.allowedEmployeeGroups.toList()))
                .put("allowed_shift_ids", JSONArray(location.allowedShiftIds.toList()))
                .put("address", location.address)
                .put("description", location.description)
                .put("latitude", location.latitude)
                .put("longitude", location.longitude)
                .put("geofence_radius_meters", location.geofenceRadiusMeters)
                .put("max_accuracy_meters", location.maxAccuracyMeters)
                .put("timezone_id", location.timezoneId)
                .put("is_active", location.isActive)
                .put("change_summary", changeSummary),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    return@withLock geofenceEngine.upsertWorkLocation(geofenceState, actor, location, changeSummary).map { (next, saved) ->
      geofenceState = next
      saved
    }
  }

  suspend fun setWorkLocationActive(
    actor: AttendanceActorContext,
    locationId: String,
    isActive: Boolean,
    bearerJwt: String? = null,
  ): Result<Unit> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "set_work_location_active",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("location_id", locationId)
                .put("is_active", isActive),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    geofenceEngine.setWorkLocationActive(geofenceState, actor, locationId, isActive).map { next ->
      geofenceState = next
    }
  }

  suspend fun assignEmployeeLocation(
    actor: AttendanceActorContext,
    employeeId: String,
    workLocationId: String,
    isPrimary: Boolean = false,
    bearerJwt: String? = null,
    allowedShiftIds: Set<String> = emptySet(),
    departmentId: String? = null,
    employeeGroup: String? = null,
  ): Result<Unit> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "assign_work_location",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("employee_id", employeeId)
                .put("work_location_id", workLocationId)
                .put("is_primary", isPrimary)
                .put("is_active", true)
                .put("department_id", departmentId)
                .put("employee_group", employeeGroup)
                .put("allowed_shift_ids", JSONArray(allowedShiftIds.toList())),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    return@withLock geofenceEngine.assignEmployeeToLocation(
      state = geofenceState,
      actor = actor,
      employeeId = employeeId,
      workLocationId = workLocationId,
      isPrimary = isPrimary,
      departmentId = departmentId,
      employeeGroup = employeeGroup,
      allowedShiftIds = allowedShiftIds,
    ).map { next ->
      geofenceState = next
    }
  }

  suspend fun upsertPolicy(
    actor: AttendanceActorContext,
    policy: GeofencePolicy,
    bearerJwt: String? = null,
  ): Result<Unit> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "upsert_geofence_policy",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("policy_id", policy.id.takeIf { it.isNotBlank() })
                .put("branch_id", policy.branchId)
                .put("policy_name", policy.policyName)
                .put("require_gps_for_check_in", policy.requireGpsForCheckIn)
                .put("require_gps_for_check_out", policy.requireGpsForCheckOut)
                .put("require_same_location_on_check_out", policy.requireSameLocationOnCheckOut)
                .put("restrict_to_assigned_locations", policy.restrictToAssignedLocations)
                .put("allow_branch_fallback", policy.allowBranchFallback)
                .put("max_accuracy_meters", policy.maxAccuracyMeters)
                .put("max_location_age_seconds", policy.maxLocationAgeSeconds)
                .put("outside_geofence_action", policy.outsideGeofenceAction.name)
                .put("inaccurate_gps_action", policy.inaccurateGpsAction.name)
                .put("unavailable_gps_action", policy.unavailableGpsAction.name)
                .put("spoofing_review_threshold", policy.spoofingReviewThreshold)
                .put("max_travel_speed_kmh", policy.maxTravelSpeedKmh)
                .put("retention_days", policy.retentionDays)
                .put("allow_offline_attendance", policy.allowOfflineAttendance)
                .put("boundary_tolerance_meters", policy.boundaryToleranceMeters)
                .put("hysteresis_meters", policy.hysteresisMeters)
                .put("is_active", policy.isActive),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    geofenceEngine.upsertPolicy(geofenceState, actor, policy).map { geofenceState = it }
  }

  suspend fun evaluateLocation(
    actor: AttendanceActorContext,
    snapshot: LocationSnapshot,
    eventType: LocationEventType = LocationEventType.EVALUATION,
    bearerJwt: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
    shiftId: String? = null,
    workDateIso: String? = null,
    departmentId: String? = null,
    employeeGroup: String? = null,
    preferredLocationId: String? = null,
  ): Result<GeofenceEvaluationResult> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "evaluate_location",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("event_type", eventType.name)
                .put("latitude", snapshot.latitude)
                .put("longitude", snapshot.longitude)
                .put("accuracy_meters", snapshot.accuracyMeters?.toDouble())
                .put("provider", snapshot.provider)
                .put("client_mock_indicator", snapshot.isMockSuspected)
                .put("location_age_seconds", snapshot.ageSeconds)
                .put("sample_count", snapshot.sampleCount)
                .put("sample_spread_meters", snapshot.sampleSpreadMeters?.toDouble())
                .put("device_ref_hash", snapshot.deviceRefHash)
                .put("shift_id", shiftId)
                .put("work_date", workDateIso)
                .put("department_id", departmentId ?: actor.departmentId)
                .put("employee_group", employeeGroup)
                .put("preferred_location_id", preferredLocationId)
                .put("play_integrity_token", snapshot.playIntegrityToken),
          )
        }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
    }
    return Result.success(
      evaluateLocationLocal(
        actor = actor,
        snapshot = snapshot,
        serverNowEpochMs = serverNowEpochMs,
        shiftId = shiftId,
        workDateIso = workDateIso,
        departmentId = departmentId,
        employeeGroup = employeeGroup,
        preferredLocationId = preferredLocationId,
      )
    )
  }

  fun evaluateLocationLocal(
    actor: AttendanceActorContext,
    snapshot: LocationSnapshot,
    serverNowEpochMs: Long = System.currentTimeMillis(),
    shiftId: String? = null,
    workDateIso: String? = null,
    departmentId: String? = null,
    employeeGroup: String? = null,
    preferredLocationId: String? = null,
  ): GeofenceEvaluationResult =
    geofenceEngine.evaluateLocation(
      state = geofenceState,
      actor = if (departmentId != null) actor.copy(departmentId = departmentId) else actor,
      latitude = snapshot.latitude,
      longitude = snapshot.longitude,
      accuracyMeters = snapshot.accuracyMeters,
      locationAgeSeconds = snapshot.ageSeconds,
      provider = snapshot.provider,
      clientMockIndicator = snapshot.isMockSuspected,
      serverNowEpochMs = serverNowEpochMs,
      shiftId = shiftId,
      workDateIso = workDateIso,
      employeeGroup = employeeGroup,
      sampleSpreadMeters = snapshot.sampleSpreadMeters,
      playIntegrityStatus = snapshot.playIntegrityStatus,
      deviceRefHash = snapshot.deviceRefHash,
      preferredLocationId = preferredLocationId,
    )

  suspend fun listLocationEvents(
    actor: AttendanceActorContext,
    targetEmployeeId: String,
    limit: Int = 50,
    bearerJwt: String? = null,
  ): Result<List<AttendanceLocationEvent>> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "list_location_events",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("employee_id", targetEmployeeId)
                .put("limit", limit),
          )
        }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
    }
    return geofenceEngine.listLocationEventsForEmployee(geofenceState, actor, targetEmployeeId)
  }

  suspend fun reviewLocationEvent(
    actor: AttendanceActorContext,
    eventId: String,
    decision: LocationReviewStatus,
    note: String = "",
    bearerJwt: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<AttendanceLocationEvent> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "review_location_event",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("event_id", eventId)
                .put("review_decision", decision.name)
                .put("note", note),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    geofenceEngine.reviewLocationEvent(
      state = geofenceState,
      actor = actor,
      eventId = eventId,
      decision = decision,
      note = note,
      serverNowEpochMs = serverNowEpochMs,
    ).map { (next, updated) ->
      geofenceState = next
      updated
    }
  }

  suspend fun reviewFraudEvent(
    actor: AttendanceActorContext,
    fraudEventId: String,
    decision: LocationReviewStatus,
    note: String = "",
    bearerJwt: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<GeofenceFraudEvent> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "review_geofence_fraud_event",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("fraud_event_id", fraudEventId)
                .put("review_decision", decision.name)
                .put("note", note),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    geofenceEngine.reviewFraudEvent(
      state = geofenceState,
      actor = actor,
      fraudEventId = fraudEventId,
      decision = decision,
      note = note,
      serverNowEpochMs = serverNowEpochMs,
    ).map { (next, updated) ->
      geofenceState = next
      updated
    }
  }

  suspend fun checkInWithLocation(
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    idempotencyKey: String,
    snapshot: LocationSnapshot,
    bearerJwt: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
    selfieEvidenceRef: String? = null,
    preferredLocationId: String? = null,
  ): Result<Pair<AttendanceCoreOperationOutcome, GeofenceEvaluationResult>> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      // Strictly send raw evidence only — never `is_inside_geofence`, `risk_score`, or `client_timestamp`.
      val body =
        JSONObject()
          .put("idempotency_key", idempotencyKey)
          .put("source_surface", "ANDROID")
          .put("latitude", snapshot.latitude)
          .put("longitude", snapshot.longitude)
          .put("accuracy_meters", snapshot.accuracyMeters?.toDouble())
          .put("provider", snapshot.provider)
          .put("client_mock_indicator", snapshot.isMockSuspected)
          .put("location_age_seconds", snapshot.ageSeconds)
          .put("sample_count", snapshot.sampleCount)
          .put("sample_spread_meters", snapshot.sampleSpreadMeters?.toDouble())
          .put("device_ref_hash", snapshot.deviceRefHash)
          .put("selfie_evidence_ref", selfieEvidenceRef)
          .put("preferred_location_id", preferredLocationId)
          .put("play_integrity_token", snapshot.playIntegrityToken)
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "check_in_with_location",
            tenantId = actor.tenantId,
            extra = body,
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    val res =
      geofenceEngine.checkInWithLocation(
        geofenceState = geofenceState,
        attendanceState = attendanceState,
        actor = actor,
        assignedShift = assignedShift,
        idempotencyKey = idempotencyKey,
        snapshot = snapshot,
        sourceSurface = "ANDROID",
        serverNowEpochMs = serverNowEpochMs,
        selfieEvidenceRef = selfieEvidenceRef,
        preferredLocationId = preferredLocationId,
      )
    return@withLock res.fold(
      onSuccess = { (nextGeo, attOutcome, eval) ->
        geofenceState = nextGeo
        attendanceState = attOutcome.state
        Result.success(attOutcome to eval)
      },
      onFailure = { err ->
        if (err is GeofenceRejectedException) {
          geofenceState = err.updatedGeofenceState
        }
        Result.failure(err)
      },
    )
  }

  suspend fun checkOutWithLocation(
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    idempotencyKey: String,
    snapshot: LocationSnapshot,
    bearerJwt: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
    selfieEvidenceRef: String? = null,
    preferredLocationId: String? = null,
  ): Result<Pair<AttendanceCoreOperationOutcome, GeofenceEvaluationResult>> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val body =
        JSONObject()
          .put("idempotency_key", idempotencyKey)
          .put("source_surface", "ANDROID")
          .put("latitude", snapshot.latitude)
          .put("longitude", snapshot.longitude)
          .put("accuracy_meters", snapshot.accuracyMeters?.toDouble())
          .put("provider", snapshot.provider)
          .put("client_mock_indicator", snapshot.isMockSuspected)
          .put("location_age_seconds", snapshot.ageSeconds)
          .put("sample_count", snapshot.sampleCount)
          .put("sample_spread_meters", snapshot.sampleSpreadMeters?.toDouble())
          .put("device_ref_hash", snapshot.deviceRefHash)
          .put("selfie_evidence_ref", selfieEvidenceRef)
          .put("preferred_location_id", preferredLocationId)
          .put("play_integrity_token", snapshot.playIntegrityToken)
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "check_out_with_location",
            tenantId = actor.tenantId,
            extra = body,
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    val res =
      geofenceEngine.checkOutWithLocation(
        geofenceState = geofenceState,
        attendanceState = attendanceState,
        actor = actor,
        assignedShift = assignedShift,
        idempotencyKey = idempotencyKey,
        snapshot = snapshot,
        sourceSurface = "ANDROID",
        serverNowEpochMs = serverNowEpochMs,
        selfieEvidenceRef = selfieEvidenceRef,
        preferredLocationId = preferredLocationId,
      )
    return@withLock res.fold(
      onSuccess = { (nextGeo, attOutcome, eval) ->
        geofenceState = nextGeo
        attendanceState = attOutcome.state
        Result.success(attOutcome to eval)
      },
      onFailure = { Result.failure(it) },
    )
  }

  /**
   * Queues an offline submission encrypted with AES-256-GCM only when allowed by policy.
   * Never marks the submission valid offline.
   */
  suspend fun enqueueOfflineSubmission(
    actor: AttendanceActorContext,
    eventType: LocationEventType,
    snapshot: LocationSnapshot,
    idempotencyKey: String,
    selfieEvidenceRef: String? = null,
  ): Result<EncryptedOfflineGeofenceSubmission> {
    val empId = actor.employeeId ?: return Result.failure(IllegalStateException("employeeId wajib tersedia."))
    val policy = geofenceEngine.resolvePolicy(geofenceState, actor.tenantId, actor.branchId)
    return offlineQueue.enqueue(
      tenantId = actor.tenantId,
      employeeId = empId,
      eventType = eventType,
      snapshot = snapshot,
      policy = policy,
      idempotencyKey = idempotencyKey,
      selfieEvidenceRef = selfieEvidenceRef,
    )
  }

  /**
   * Syncs queued offline submissions when network connectivity returns.
   * Server re-evaluates coordinates and records `serverReceivedAtEpochMs`.
   */
  suspend fun syncPendingOfflineSubmissions(
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    bearerJwt: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): List<EncryptedOfflineGeofenceSubmission> {
    val policy = geofenceEngine.resolvePolicy(geofenceState, actor.tenantId, actor.branchId)
    val pending = offlineQueue.pendingSyncEntries(actor.tenantId)
    val results = mutableListOf<EncryptedOfflineGeofenceSubmission>()
    for (entry in pending) {
      if (entry.employeeId != actor.employeeId) continue
      if (offlineQueue.isExpired(entry, policy.offlineMaxQueueHours, serverNowEpochMs)) {
        offlineQueue.updateStatus(
          id = entry.id,
          tenantId = actor.tenantId,
          status = OfflineSubmissionStatus.REJECTED,
          serverReceivedAtEpochMs = serverNowEpochMs,
          error = "Antrean offline melewati batas retensi ${policy.offlineMaxQueueHours} jam.",
        )?.let { results += it }
        continue
      }
      offlineQueue.updateStatus(entry.id, actor.tenantId, OfflineSubmissionStatus.PENDING_VERIFICATION)
      val payload = offlineQueue.decryptPayload(entry).getOrElse { err ->
        offlineQueue.updateStatus(entry.id, actor.tenantId, OfflineSubmissionStatus.REJECTED, serverNowEpochMs, err.message)?.let {
          results += it
        }
        continue
      }
      val snapshot =
        LocationSnapshot(
          acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
          latitude = payload.latitude,
          longitude = payload.longitude,
          accuracyMeters = payload.accuracyMeters,
          locationTimestampMs = entry.locationCapturedAtEpochMs,
          ageSeconds = ((serverNowEpochMs - entry.locationCapturedAtEpochMs) / 1000L).toInt().coerceAtLeast(0),
          provider = payload.provider,
          isPrecisePermission = true,
          isGpsEnabled = true,
          isMockSuspected = payload.isMockSuspected,
          sampleCount = payload.sampleCount,
          sampleSpreadMeters = payload.sampleSpreadMeters,
          deviceRefHash = payload.deviceRefHash,
        )
      val opResult =
        if (entry.eventType == LocationEventType.CHECK_OUT) {
          checkOutWithLocation(actor, assignedShift, entry.idempotencyKey, snapshot, bearerJwt, serverNowEpochMs, payload.selfieEvidenceRef)
        } else {
          checkInWithLocation(actor, assignedShift, entry.idempotencyKey, snapshot, bearerJwt, serverNowEpochMs, payload.selfieEvidenceRef)
        }
      val updated =
        opResult.fold(
          onSuccess = { (_, eval) ->
            val st = if (eval.requiresReview) OfflineSubmissionStatus.REQUIRES_HR_REVIEW else OfflineSubmissionStatus.VERIFIED
            offlineQueue.updateStatus(entry.id, actor.tenantId, st, serverNowEpochMs)
          },
          onFailure = { err ->
            val st =
              if (err is GeofenceRejectedException && err.evaluation.smartResult == SmartGeofenceResult.LOCATION_UNCERTAIN) {
                OfflineSubmissionStatus.REQUIRES_HR_REVIEW
              } else {
                OfflineSubmissionStatus.REJECTED
              }
            offlineQueue.updateStatus(entry.id, actor.tenantId, st, serverNowEpochMs, err.message)
          },
        )
      if (updated != null) results += updated
    }
    return results
  }
}
