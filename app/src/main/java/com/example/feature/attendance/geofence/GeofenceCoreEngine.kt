package com.example.feature.attendance.geofence

import com.example.core.location.LocationHelper
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreDirectoryState
import com.example.feature.attendance.core.AttendanceCoreEngine
import com.example.feature.attendance.core.AttendanceCoreOperationOutcome
import com.example.feature.attendance.core.AttendanceShiftSnapshot
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * NEXHR ENTERPRISE SMART GEOFENCING & LOCATION INTELLIGENCE ENGINE
 *
 * Upgraded strictly in-place over Phase 02B (no duplicate geofence module).
 * Guarantees:
 * - Supports CIRCLE, POLYGON, and HYBRID geofences with strict polygon geometry validation.
 * - Deterministic overlap & nested geofence selection (priority -> nested child -> primary -> smallest area -> distance).
 * - Multi-signal anti-spoofing risk classification (LOW/MEDIUM/HIGH/CRITICAL) without claiming 100% immunity
 *   or accusing employees automatically; VPN is never treated as spoofing evidence.
 * - Separates GPS uncertainty (accuracy/boundary tolerance/jitter) from fraud detection.
 * - Enforces department, employee group, shift, effective date, active status & tenant isolation.
 * - Platform Owner cannot inspect or mutate tenant location records without explicit tenant-scoped auth.
 * - Records immutable `GeofenceVersionRecord`, `GeofenceAuditLog`, and `GeofenceFraudEvent`.
 * - Reusable across Check-in, Check-out, and Attendance Correction.
 */
class GeofenceCoreEngine(
  private val attendanceEngine: AttendanceCoreEngine = AttendanceCoreEngine(),
  private val serverClockMs: () -> Long = { System.currentTimeMillis() },
) {

  private val mockProviderHints = setOf("mock", "fake", "spoof", "test", "emulator", "gps_emulator")

  fun defaultPolicyForTenant(tenantId: String): GeofencePolicy =
    GeofencePolicy(id = "geopol-default-$tenantId", tenantId = tenantId)

  fun resolvePolicy(
    state: GeofenceDirectoryState,
    tenantId: String,
    branchId: String? = null,
  ): GeofencePolicy {
    val active = state.policies.values.filter { it.tenantId == tenantId && it.isActive }
    if (branchId != null) {
      active.firstOrNull { it.branchId == branchId }?.let { return it }
    }
    return active.firstOrNull { it.branchId == null } ?: defaultPolicyForTenant(tenantId)
  }

  /**
   * Strict RBAC check. Employees and Platform Owner without explicit tenant admin role cannot manage tenant geofences.
   */
  fun canManageWorkLocations(actor: AttendanceActorContext): Boolean =
    actor.isSessionValid &&
      actor.role in setOf(
        NexRole.TENANT_OWNER,
        NexRole.TENANT_ADMIN,
        NexRole.HR_ADMIN,
        NexRole.HR_MANAGER,
      )

  fun canViewSensitiveCoordinates(
    actor: AttendanceActorContext,
    targetEmployeeId: String,
  ): Boolean {
    if (!actor.isSessionValid) return false
    if (actor.role == NexRole.PLATFORM_SUPER_ADMIN) return false
    if (actor.employeeId != null && actor.employeeId == targetEmployeeId) return true
    return actor.role in setOf(
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
    )
  }

  fun listWorkLocations(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    includeInactive: Boolean = false,
  ): Result<List<WorkLocation>> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    if (actor.role == NexRole.PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("Platform Owner tidak memiliki akses otomatis ke data lokasi perusahaan."))
    }
    val allowInactive = includeInactive && canManageWorkLocations(actor)
    return Result.success(
      state.locations.values
        .filter { it.tenantId == actor.tenantId && (it.isActive || allowInactive) }
        .sortedWith(
          compareByDescending<WorkLocation> { it.isActive }
            .thenByDescending { it.priority }
            .thenBy { it.name },
        ),
    )
  }

  fun detectOverlappingLocations(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
  ): Result<List<GeofenceOverlapPair>> {
    val locs = listWorkLocations(state, actor, includeInactive = false).getOrElse { return Result.failure(it) }
    return Result.success(GeofenceGeospatialEngine.detectOverlaps(locs))
  }

  fun listVersions(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    workLocationId: String? = null,
  ): Result<List<GeofenceVersionRecord>> {
    if (!canManageWorkLocations(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin histori versi geofence diperlukan."))
    }
    return Result.success(
      state.versions
        .filter { it.tenantId == actor.tenantId && (workLocationId == null || it.workLocationId == workLocationId) }
        .sortedByDescending { it.createdAtEpochMs },
    )
  }

  fun listAuditLogs(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
  ): Result<List<GeofenceAuditLog>> {
    if (!canManageWorkLocations(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin audit log geofence diperlukan."))
    }
    return Result.success(
      state.auditLogs
        .filter { it.tenantId == actor.tenantId }
        .sortedByDescending { it.createdAtEpochMs },
    )
  }

  fun listFraudEvents(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    onlyPending: Boolean = false,
  ): Result<List<GeofenceFraudEvent>> {
    if (!canManageWorkLocations(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin pemantauan risiko lokasi diperlukan."))
    }
    return Result.success(
      state.fraudEvents
        .filter {
          it.tenantId == actor.tenantId &&
            (!onlyPending || it.reviewStatus == LocationReviewStatus.PENDING_REVIEW)
        }
        .sortedByDescending { it.serverRecordedAtEpochMs },
    )
  }

  fun upsertWorkLocation(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    location: WorkLocation,
    changeSummary: String? = null,
  ): Result<Pair<GeofenceDirectoryState, WorkLocation>> {
    if (!canManageWorkLocations(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin pengelolaan lokasi kerja diperlukan."))
    }
    if (location.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    if (location.name.trim().length < 2) {
      return Result.failure(IllegalArgumentException("Nama lokasi kerja minimal 2 karakter."))
    }
    if (location.latitude !in -90.0..90.0 || location.latitude.isNaN() || location.latitude.isInfinite()) {
      return Result.failure(IllegalArgumentException("Latitude tidak valid (-90 sampai 90)."))
    }
    if (location.longitude !in -180.0..180.0 || location.longitude.isNaN() || location.longitude.isInfinite()) {
      return Result.failure(IllegalArgumentException("Longitude tidak valid (-180 sampai 180)."))
    }
    if (location.geofenceRadiusMeters !in 20..5000) {
      return Result.failure(IllegalArgumentException("Radius geofence harus antara 20 dan 5000 meter."))
    }
    if (location.maxAccuracyMeters !in 5..500) {
      return Result.failure(IllegalArgumentException("Batas akurasi GPS harus antara 5 dan 500 meter."))
    }
    if (location.timezoneId !in ALLOWED_INDONESIA_TIMEZONES) {
      return Result.failure(IllegalArgumentException("Zona waktu harus Asia/Jakarta, Asia/Makassar, atau Asia/Jayapura."))
    }
    if (location.effectiveUntilIso != null && location.effectiveUntilIso < location.effectiveDateIso) {
      return Result.failure(IllegalArgumentException("Tanggal berakhir lokasi tidak boleh sebelum tanggal efektif."))
    }
    if (location.nestedParentLocationId != null) {
      if (location.nestedParentLocationId == location.id) {
        return Result.failure(IllegalArgumentException("Lokasi tidak boleh menjadi induk bagi dirinya sendiri."))
      }
      val parent = state.locations[location.nestedParentLocationId]
      if (parent == null || parent.tenantId != actor.tenantId) {
        return Result.failure(IllegalArgumentException("Lokasi induk (nested parent) tidak ditemukan pada tenant ini."))
      }
      // Guard against multi-hop cycles (e.g. A -> B -> A)
      val visited = mutableSetOf(location.id)
      var cursor: WorkLocation? = parent
      while (cursor != null) {
        if (!visited.add(cursor.id)) {
          return Result.failure(IllegalArgumentException("Hierarki lokasi induk (nested parent) membentuk siklus melingkar."))
        }
        cursor = cursor.nestedParentLocationId?.let { state.locations[it] }
      }
    }

    val normalizedPolygon =
      if (location.geometryType == GeofenceGeometryType.POLYGON ||
        (location.geometryType == GeofenceGeometryType.HYBRID && location.polygonPoints.isNotEmpty())
      ) {
        val polyCheck = GeofenceGeospatialEngine.validatePolygon(location.polygonPoints)
        if (!polyCheck.isValid) {
          return Result.failure(IllegalArgumentException(polyCheck.errorMessage ?: "Poligon geofence tidak valid."))
        }
        polyCheck.normalizedPoints
      } else {
        location.polygonPoints
      }

    val existing = state.locations[location.id]
    if (existing != null && existing.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Lokasi kerja milik tenant lain."))
    }

    val nowMs = serverClockMs()
    val nextVersion = if (existing == null) 1 else existing.version + 1
    val normalized =
      location.copy(
        id = location.id.ifBlank { "loc-${UUID.randomUUID()}" },
        tenantId = actor.tenantId,
        name = location.name.trim(),
        address = location.address.trim(),
        latitude = Math.round(location.latitude * 1_000_000.0) / 1_000_000.0,
        longitude = Math.round(location.longitude * 1_000_000.0) / 1_000_000.0,
        polygonPoints = normalizedPolygon,
        version = nextVersion,
      )

    val summary =
      changeSummary?.trim()?.takeIf { it.isNotEmpty() }
        ?: if (existing == null) {
          "Lokasi baru '${normalized.name}' (${normalized.geometryType.label}, r=${normalized.geofenceRadiusMeters}m) dibuat."
        } else {
          "Lokasi '${normalized.name}' diperbarui ke v$nextVersion (${normalized.geometryType.label}, r=${normalized.geofenceRadiusMeters}m, prioritas=${normalized.priority})."
        }

    val versionRecord =
      GeofenceVersionRecord(
        id = "gver-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        workLocationId = normalized.id,
        version = normalized.version,
        snapshotName = normalized.name,
        geometryType = normalized.geometryType,
        latitude = normalized.latitude,
        longitude = normalized.longitude,
        radiusMeters = normalized.geofenceRadiusMeters,
        polygonPoints = normalized.polygonPoints,
        priority = normalized.priority,
        isActive = normalized.isActive,
        changedByUserId = actor.authUserId,
        changeSummary = summary,
        createdAtEpochMs = nowMs,
      )

    val audit =
      GeofenceAuditLog(
        id = "gaud-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        action = if (existing == null) "LOCATION_CREATED" else "LOCATION_UPDATED",
        entityType = "WORK_LOCATION",
        entityId = normalized.id,
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = summary,
        createdAtEpochMs = nowMs,
      )

    val next =
      state.copy(
        locations = state.locations + (normalized.id to normalized),
        versions = listOf(versionRecord) + state.versions,
        auditLogs = listOf(audit) + state.auditLogs,
      )
    return Result.success(next to normalized)
  }

  fun setWorkLocationActive(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    locationId: String,
    isActive: Boolean,
  ): Result<GeofenceDirectoryState> {
    if (!canManageWorkLocations(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin pengelolaan lokasi kerja diperlukan."))
    }
    val target = state.locations[locationId]
      ?: return Result.failure(IllegalArgumentException("Lokasi kerja tidak ditemukan."))
    if (target.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    val nowMs = serverClockMs()
    val updated = target.copy(isActive = isActive, version = target.version + 1)
    val actionLabel = if (isActive) "diaktifkan" else "dinonaktifkan"
    val versionRecord =
      GeofenceVersionRecord(
        id = "gver-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        workLocationId = updated.id,
        version = updated.version,
        snapshotName = updated.name,
        geometryType = updated.geometryType,
        latitude = updated.latitude,
        longitude = updated.longitude,
        radiusMeters = updated.geofenceRadiusMeters,
        polygonPoints = updated.polygonPoints,
        priority = updated.priority,
        isActive = updated.isActive,
        changedByUserId = actor.authUserId,
        changeSummary = "Lokasi '${target.name}' $actionLabel (v${updated.version}).",
        createdAtEpochMs = nowMs,
      )
    val audit =
      GeofenceAuditLog(
        id = "gaud-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        action = if (isActive) "LOCATION_ACTIVATED" else "LOCATION_DEACTIVATED",
        entityType = "WORK_LOCATION",
        entityId = locationId,
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Lokasi '${target.name}' $actionLabel (v${updated.version}).",
        createdAtEpochMs = nowMs,
      )
    return Result.success(
      state.copy(
        locations = state.locations + (locationId to updated),
        versions = listOf(versionRecord) + state.versions,
        auditLogs = listOf(audit) + state.auditLogs,
      ),
    )
  }

  fun assignEmployeeToLocation(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    employeeId: String,
    workLocationId: String,
    isPrimary: Boolean = false,
    effectiveFromIso: String = "2026-01-01",
    effectiveUntilIso: String? = null,
    employeeGroup: String? = null,
    departmentId: String? = null,
    allowedShiftIds: Set<String> = emptySet(),
  ): Result<GeofenceDirectoryState> {
    if (!canManageWorkLocations(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin penetapan lokasi diperlukan."))
    }
    val loc = state.locations[workLocationId]
      ?: return Result.failure(IllegalArgumentException("Lokasi kerja tidak ditemukan."))
    if (loc.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Tidak dapat menetapkan karyawan ke lokasi tenant lain."))
    }
    val updated =
      state.assignments
        .map {
          if (isPrimary && it.tenantId == actor.tenantId && it.employeeId == employeeId) {
            it.copy(isPrimary = false)
          } else {
            it
          }
        }
        .filterNot { it.tenantId == actor.tenantId && it.employeeId == employeeId && it.workLocationId == workLocationId }
    val assignment =
      EmployeeWorkLocationAssignment(
        tenantId = actor.tenantId,
        employeeId = employeeId,
        workLocationId = workLocationId,
        isPrimary = isPrimary,
        effectiveFromIso = effectiveFromIso,
        effectiveUntilIso = effectiveUntilIso,
        isActive = true,
        employeeGroup = employeeGroup,
        departmentId = departmentId,
        allowedShiftIds = allowedShiftIds,
      )
    val audit =
      GeofenceAuditLog(
        id = "gaud-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        action = "EMPLOYEE_LOCATION_ASSIGNED",
        entityType = "ASSIGNMENT",
        entityId = "$employeeId:$workLocationId",
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Karyawan $employeeId ditetapkan ke '${loc.name}'${if (isPrimary) " (utama)" else ""}.",
        createdAtEpochMs = serverClockMs(),
      )
    return Result.success(state.copy(assignments = updated + assignment, auditLogs = listOf(audit) + state.auditLogs))
  }

  fun upsertPolicy(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    policy: GeofencePolicy,
  ): Result<GeofenceDirectoryState> {
    if (!canManageWorkLocations(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin kebijakan geofence diperlukan."))
    }
    if (policy.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    val audit =
      GeofenceAuditLog(
        id = "gaud-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        action = "POLICY_UPDATED",
        entityType = "GEOFENCE_POLICY",
        entityId = policy.id,
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Kebijakan '${policy.policyName}' diperbarui (maks akurasi ±${policy.maxAccuracyMeters}m, offline=${policy.allowOfflineAttendance}).",
        createdAtEpochMs = serverClockMs(),
      )
    return Result.success(
      state.copy(
        policies = state.policies + (policy.id to policy),
        auditLogs = listOf(audit) + state.auditLogs,
      ),
    )
  }

  fun listLocationEventsForEmployee(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    targetEmployeeId: String,
  ): Result<List<AttendanceLocationEvent>> {
    if (!canViewSensitiveCoordinates(actor, targetEmployeeId)) {
      return Result.failure(SecurityException("Privasi lokasi: Anda tidak berwenang melihat koordinat karyawan ini."))
    }
    return Result.success(
      state.locationEvents
        .filter { it.tenantId == actor.tenantId && it.employeeId == targetEmployeeId }
        .sortedByDescending { it.serverRecordedAtEpochMs },
    )
  }

  fun reviewLocationEvent(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    eventId: String,
    decision: LocationReviewStatus,
    note: String = "",
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<GeofenceDirectoryState, AttendanceLocationEvent>> {
    if (!canManageWorkLocations(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin peninjauan lokasi diperlukan."))
    }
    if (decision != LocationReviewStatus.APPROVED && decision != LocationReviewStatus.REJECTED) {
      return Result.failure(IllegalArgumentException("Keputusan tinjauan harus APPROVED atau REJECTED."))
    }
    val target = state.locationEvents.firstOrNull { it.id == eventId && it.tenantId == actor.tenantId }
      ?: return Result.failure(IllegalArgumentException("Peristiwa lokasi tidak ditemukan pada tenant ini."))
    if (target.reviewStatus != LocationReviewStatus.PENDING_REVIEW) {
      return Result.failure(IllegalStateException("Hanya peristiwa berstatus PENDING_REVIEW yang dapat ditinjau."))
    }
    val updatedEvent =
      target.copy(
        reviewStatus = decision,
        reviewedByUserId = actor.authUserId,
        reviewedAtEpochMs = serverNowEpochMs,
        reviewNote = note.trim().takeIf { it.isNotEmpty() },
      )
    val nextEvents = state.locationEvents.map { if (it.id == eventId && it.tenantId == actor.tenantId) updatedEvent else it }
    val audit =
      GeofenceAuditLog(
        id = "gaud-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        action = "LOCATION_EVENT_REVIEWED",
        entityType = "LOCATION_EVENT",
        entityId = eventId,
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Peristiwa lokasi $eventId ditinjau menjadi ${decision.name}.",
        createdAtEpochMs = serverNowEpochMs,
      )
    return Result.success(
      state.copy(locationEvents = nextEvents, auditLogs = listOf(audit) + state.auditLogs) to updatedEvent,
    )
  }

  fun reviewFraudEvent(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    fraudEventId: String,
    decision: LocationReviewStatus,
    note: String = "",
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<GeofenceDirectoryState, GeofenceFraudEvent>> {
    if (!canManageWorkLocations(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin peninjauan risiko lokasi diperlukan."))
    }
    if (decision != LocationReviewStatus.APPROVED && decision != LocationReviewStatus.REJECTED) {
      return Result.failure(IllegalArgumentException("Keputusan tinjauan risiko harus APPROVED atau REJECTED."))
    }
    val target = state.fraudEvents.firstOrNull { it.id == fraudEventId && it.tenantId == actor.tenantId }
      ?: return Result.failure(IllegalArgumentException("Peristiwa risiko tidak ditemukan pada tenant ini."))
    val updated =
      target.copy(
        reviewStatus = decision,
        reviewedByUserId = actor.authUserId,
        reviewedAtEpochMs = serverNowEpochMs,
        reviewNote = note.trim().takeIf { it.isNotEmpty() },
      )
    val nextFraud = state.fraudEvents.map { if (it.id == fraudEventId && it.tenantId == actor.tenantId) updated else it }
    val audit =
      GeofenceAuditLog(
        id = "gaud-${UUID.randomUUID()}",
        tenantId = actor.tenantId,
        action = "FRAUD_EVENT_REVIEWED",
        entityType = "FRAUD_EVENT",
        entityId = fraudEventId,
        actorUserId = actor.authUserId,
        actorRole = actor.role.name,
        summary = "Event risiko ${target.riskLevel.label} ($fraudEventId) diputuskan ${decision.name}.",
        createdAtEpochMs = serverNowEpochMs,
      )
    return Result.success(
      state.copy(fraudEvents = nextFraud, auditLogs = listOf(audit) + state.auditLogs) to updated,
    )
  }

  /**
   * Multi-signal anti-spoofing risk assessment (server-authoritative; never trusts frontend riskScore).
   * Explicitly separates GPS uncertainty from fraud signals and never treats VPN as spoofing evidence.
   */
  fun evaluateSpoofingRisk(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    policy: GeofencePolicy,
    latitude: Double?,
    longitude: Double?,
    accuracyMeters: Float?,
    clientMockIndicator: Boolean,
    serverNowEpochMs: Long,
    provider: String? = null,
    locationAgeSeconds: Int? = null,
    playIntegrityStatus: PlayIntegritySignalStatus = PlayIntegritySignalStatus.NOT_CONFIGURED,
    deviceRefHash: String? = null,
  ): SpoofingRiskEvaluation {
    val signals = mutableListOf<SpoofingRiskSignal>()
    val evidence = mutableListOf<String>()
    var score = 0

    if (clientMockIndicator) {
      signals += SpoofingRiskSignal.MOCK_LOCATION_FLAG
      score += SpoofingRiskSignal.MOCK_LOCATION_FLAG.weight
      evidence += "Flag lokasi tiruan aktif pada perangkat (perlu tinjauan, bukan bukti tunggal)."
    }

    val provLower = provider?.lowercase().orEmpty()
    if (provLower.isNotBlank() && mockProviderHints.any { provLower.contains(it) }) {
      signals += SpoofingRiskSignal.MOCK_PROVIDER_NAME
      score += SpoofingRiskSignal.MOCK_PROVIDER_NAME.weight
      evidence += "Nama provider '$provider' mengindikasikan sumber simulasi."
    }

    if (playIntegrityStatus == PlayIntegritySignalStatus.FAILED) {
      signals += SpoofingRiskSignal.DEVICE_INTEGRITY_FAILED
      score += SpoofingRiskSignal.DEVICE_INTEGRITY_FAILED.weight
      evidence += "Sinyal Play Integrity gagal verifikasi."
    }

    if (locationAgeSeconds != null && locationAgeSeconds < -30) {
      signals += SpoofingRiskSignal.TIMESTAMP_INCONSISTENCY
      score += SpoofingRiskSignal.TIMESTAMP_INCONSISTENCY.weight
      evidence += "Timestamp lokasi berada ${abs(locationAgeSeconds)}d di masa depan terhadap waktu server."
    }

    if (latitude != null && longitude != null) {
      if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || latitude.isNaN() || longitude.isNaN()) {
        return SpoofingRiskEvaluation(
          riskScore = 100,
          signals = listOf(SpoofingRiskSignal.INVALID_COORDINATE_RANGE),
          requiresReview = true,
          summary = "Koordinat berada di luar rentang geografis valid.",
          riskLevel = RiskLevel.CRITICAL_RISK,
          evidenceDetails = listOf("Lat=$latitude, Lng=$longitude berada di luar rentang WGS-84."),
          employeeId = actor.employeeId,
          deviceRefHash = deviceRefHash,
          evaluatedAtEpochMs = serverNowEpochMs,
        )
      }
      if (accuracyMeters != null && accuracyMeters == 0f) {
        signals += SpoofingRiskSignal.ZERO_REPORTED_ACCURACY
        score += SpoofingRiskSignal.ZERO_REPORTED_ACCURACY.weight
        evidence += "Akurasi GPS tepat 0.0m sangat tidak lazim untuk sensor fisik."
      } else if (accuracyMeters != null && accuracyMeters in 0.01f..1.0f && provLower == "fused") {
        signals += SpoofingRiskSignal.ABNORMAL_HIGH_ACCURACY
        score += SpoofingRiskSignal.ABNORMAL_HIGH_ACCURACY.weight
        evidence += "Akurasi fused terlalu tajam (±${accuracyMeters}m)."
      }

      val empId = actor.employeeId
      if (!empId.isNullOrBlank()) {
        val windowStart = serverNowEpochMs - 24L * 3600L * 1000L
        val recentEmpEvents =
          state.locationEvents.filter {
            it.tenantId == actor.tenantId &&
              it.employeeId == empId &&
              it.serverRecordedAtEpochMs >= windowStart
          }
        val prev = recentEmpEvents.firstOrNull { it.latitude != null && it.longitude != null }
        if (prev != null && prev.latitude != null && prev.longitude != null) {
          val jumpMeters = LocationHelper.haversineMeters(prev.latitude, prev.longitude, latitude, longitude)
          val elapsedSec = ((serverNowEpochMs - prev.serverRecordedAtEpochMs) / 1000.0).coerceAtLeast(1.0)
          val speedKmh = (jumpMeters / 1000.0) / (elapsedSec / 3600.0)
          if (jumpMeters > 500.0 && speedKmh > policy.maxTravelSpeedKmh) {
            signals += SpoofingRiskSignal.IMPOSSIBLE_MOVEMENT_SPEED
            score += SpoofingRiskSignal.IMPOSSIBLE_MOVEMENT_SPEED.weight
            evidence += "Perpindahan ${jumpMeters.roundToInt()}m dalam ${elapsedSec.roundToInt()}d (${speedKmh.roundToInt()} km/j)."
          } else if (jumpMeters > 25_000.0 && elapsedSec < 1800.0) {
            signals += SpoofingRiskSignal.ABNORMAL_DISTANCE_JUMP
            score += SpoofingRiskSignal.ABNORMAL_DISTANCE_JUMP.weight
            evidence += "Lonjakan jarak ${(jumpMeters / 1000.0).roundToInt()} km dalam ${(elapsedSec / 60.0).roundToInt()} menit."
          }
          if (abs(prev.latitude - latitude) < 0.000001 &&
            abs(prev.longitude - longitude) < 0.000001 &&
            elapsedSec > 300.0
          ) {
            signals += SpoofingRiskSignal.IDENTICAL_REPEATED_COORDINATES
            score += SpoofingRiskSignal.IDENTICAL_REPEATED_COORDINATES.weight
            evidence += "Koordinat identik berulang setelah ${elapsedSec.roundToInt()}d."
          }
        }

        // Check repeated suspicious submissions within last 24h
        val suspiciousCount =
          recentEmpEvents.count {
            it.spoofingRiskScore >= policy.spoofingReviewThreshold || it.clientMockIndicator
          }
        if (suspiciousCount >= 2) {
          signals += SpoofingRiskSignal.REPEATED_SUSPICIOUS_SUBMISSIONS
          score += SpoofingRiskSignal.REPEATED_SUSPICIOUS_SUBMISSIONS.weight
          evidence += "Ditemukan $suspiciousCount peristiwa berisiko tinggi sebelumnya dalam 24 jam."
        }
      }
    }

    val clamped = score.coerceIn(0, 100)
    val riskLevel =
      when {
        clamped >= policy.criticalRiskThreshold -> RiskLevel.CRITICAL_RISK
        clamped >= policy.highRiskThreshold -> RiskLevel.HIGH_RISK
        clamped >= policy.mediumRiskThreshold -> RiskLevel.MEDIUM_RISK
        else -> RiskLevel.LOW_RISK
      }
    val requiresReview = clamped >= policy.spoofingReviewThreshold
    val summary =
      when {
        signals.isEmpty() -> "Tidak ditemukan sinyal anomali lokasi (${riskLevel.label})."
        requiresReview -> "Diperlukan tinjauan tambahan (${riskLevel.label}, skor $clamped/100); bukan bukti otomatis pelanggaran."
        else -> "Tercatat sinyal ringan (${riskLevel.label}, skor $clamped/100); masih dalam ambang toleransi."
      }
    return SpoofingRiskEvaluation(
      riskScore = clamped,
      signals = signals,
      requiresReview = requiresReview,
      summary = summary,
      riskLevel = riskLevel,
      evidenceDetails = evidence,
      employeeId = actor.employeeId,
      deviceRefHash = deviceRefHash,
      evaluatedAtEpochMs = serverNowEpochMs,
    )
  }

  /**
   * Resolves all active, date-effective, department/shift/assignment eligible locations for the actor.
   */
  fun allowedLocationsForActor(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    policy: GeofencePolicy,
    workDateIso: String? = null,
    shiftId: String? = null,
    employeeGroup: String? = null,
  ): List<WorkLocation> {
    val allTenant = state.locations.values.filter { it.tenantId == actor.tenantId }
    val activeTenantLocations =
      allTenant.filter { loc ->
        loc.isActive &&
          (workDateIso == null || workDateIso >= loc.effectiveDateIso) &&
          (loc.effectiveUntilIso == null || workDateIso == null || workDateIso <= loc.effectiveUntilIso)
      }
    if (!policy.restrictToAssignedLocations) {
      return activeTenantLocations.filter { loc ->
        val deptOk = loc.allowedDepartments.isEmpty() || (actor.departmentId != null && actor.departmentId in loc.allowedDepartments)
        val shiftOk = loc.allowedShiftIds.isEmpty() || shiftId == null || shiftId in loc.allowedShiftIds
        val groupOk = loc.allowedEmployeeGroups.isEmpty() || (employeeGroup != null && employeeGroup in loc.allowedEmployeeGroups)
        deptOk && shiftOk && groupOk
      }
    }
    val empId = actor.employeeId ?: return emptyList()
    val empAssignments =
      state.assignments.filter { a ->
        a.tenantId == actor.tenantId &&
          a.employeeId == empId &&
          a.isActive &&
          (workDateIso == null || (workDateIso >= a.effectiveFromIso && (a.effectiveUntilIso == null || workDateIso <= a.effectiveUntilIso))) &&
          (shiftId == null || a.allowedShiftIds.isEmpty() || shiftId in a.allowedShiftIds)
      }
    val assignedIds = empAssignments.map { it.workLocationId }.toSet()
    val base =
      when {
        assignedIds.isNotEmpty() -> activeTenantLocations.filter { it.id in assignedIds }
        policy.allowBranchFallback && !actor.branchId.isNullOrBlank() ->
          activeTenantLocations.filter { it.branchId == actor.branchId }
        else -> emptyList()
      }
    return base.filter { loc ->
      val deptOk = loc.allowedDepartments.isEmpty() || (actor.departmentId != null && actor.departmentId in loc.allowedDepartments)
      val shiftOk = loc.allowedShiftIds.isEmpty() || shiftId == null || shiftId in loc.allowedShiftIds
      val groupOk = loc.allowedEmployeeGroups.isEmpty() || (employeeGroup != null && employeeGroup in loc.allowedEmployeeGroups)
      deptOk && shiftOk && groupOk
    }
  }

  /**
   * Authoritative Smart Geofence Evaluation — reusable for Check-in, Check-out, and Attendance Correction.
   * Intentionally accepts NO client-supplied `isInsideGeofence` or `riskScore`.
   */
  fun evaluateLocation(
    state: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    latitude: Double?,
    longitude: Double?,
    accuracyMeters: Float?,
    locationAgeSeconds: Int?,
    provider: String? = null,
    clientMockIndicator: Boolean = false,
    serverNowEpochMs: Long = serverClockMs(),
    shiftId: String? = null,
    workDateIso: String? = null,
    employeeGroup: String? = null,
    sampleSpreadMeters: Float? = null,
    playIntegrityStatus: PlayIntegritySignalStatus = PlayIntegritySignalStatus.NOT_CONFIGURED,
    deviceRefHash: String? = null,
    preferredLocationId: String? = null,
  ): GeofenceEvaluationResult {
    if (!actor.isSessionValid) {
      return GeofenceEvaluationResult(
        decision = GeofenceDecision.LOCATION_NOT_ALLOWED,
        accepted = false,
        requiresReview = false,
        reason = "Sesi autentikasi berakhir.",
        smartResult = SmartGeofenceResult.POLICY_RESTRICTED,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    }
    if (actor.role == NexRole.PLATFORM_SUPER_ADMIN) {
      return GeofenceEvaluationResult(
        decision = GeofenceDecision.LOCATION_NOT_ALLOWED,
        accepted = false,
        requiresReview = false,
        reason = "Platform Owner tidak dapat melakukan absensi atau mengakses geofence tenant tanpa otorisasi eksplisit.",
        smartResult = SmartGeofenceResult.POLICY_RESTRICTED,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    }

    val policy = resolvePolicy(state, actor.tenantId, actor.branchId)
    val risk =
      evaluateSpoofingRisk(
        state = state,
        actor = actor,
        policy = policy,
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyMeters,
        clientMockIndicator = clientMockIndicator,
        serverNowEpochMs = serverNowEpochMs,
        provider = provider,
        locationAgeSeconds = locationAgeSeconds,
        playIntegrityStatus = playIntegrityStatus,
        deviceRefHash = deviceRefHash,
      )

    if (latitude == null || longitude == null) {
      val flag = policy.unavailableGpsAction == GeofencePolicyAction.FLAG_FOR_REVIEW
      return GeofenceEvaluationResult(
        decision = if (flag) GeofenceDecision.LOCATION_REQUIRES_REVIEW else GeofenceDecision.LOCATION_UNAVAILABLE,
        accepted = flag,
        requiresReview = flag,
        reason = "Koordinat GPS tidak tersedia pada perangkat.",
        accuracyMeters = accuracyMeters,
        riskEvaluation = risk,
        smartResult = if (flag) SmartGeofenceResult.REQUIRES_REVIEW else SmartGeofenceResult.LOCATION_UNAVAILABLE,
        confidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
        boundaryState = GeofenceBoundaryState.UNKNOWN,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    }

    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || latitude.isNaN() || longitude.isNaN()) {
      return GeofenceEvaluationResult(
        decision = GeofenceDecision.LOCATION_UNAVAILABLE,
        accepted = false,
        requiresReview = false,
        reason = "Koordinat GPS berada di luar rentang geografis sah.",
        riskEvaluation = risk,
        smartResult = SmartGeofenceResult.LOCATION_UNAVAILABLE,
        confidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    }

    if (locationAgeSeconds != null && (locationAgeSeconds > policy.maxLocationAgeSeconds || locationAgeSeconds < -30)) {
      val reason =
        if (locationAgeSeconds < -30) {
          "Timestamp lokasi tidak wajar (selisih ${abs(locationAgeSeconds)}d di masa depan)."
        } else {
          "Data lokasi sudah kedaluwarsa (${locationAgeSeconds}d, maks ${policy.maxLocationAgeSeconds}d)."
        }
      return GeofenceEvaluationResult(
        decision = GeofenceDecision.LOCATION_UNAVAILABLE,
        accepted = false,
        requiresReview = false,
        reason = reason,
        accuracyMeters = accuracyMeters,
        riskEvaluation = risk,
        smartResult = SmartGeofenceResult.LOCATION_UNAVAILABLE,
        confidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    }

    val serverWorkDate =
      Instant.ofEpochMilli(serverNowEpochMs).atZone(ZoneId.of("Asia/Jakarta")).toLocalDate().toString()
    val effectiveWorkDate = workDateIso ?: serverWorkDate

    // Detect specific eligibility failures so messages are crystal clear
    val allowed =
      allowedLocationsForActor(state, actor, policy, workDateIso, shiftId, employeeGroup)
        .filter { loc -> loc.effectiveUntilIso == null || effectiveWorkDate <= loc.effectiveUntilIso }
    if (allowed.isEmpty()) {
      val tenantLocs = state.locations.values.filter { it.tenantId == actor.tenantId }
      val anyActive = tenantLocs.any { it.isActive }
      val empAssigned =
        actor.employeeId?.let { empId ->
          state.assignments.filter { it.tenantId == actor.tenantId && it.employeeId == empId && it.isActive }
        }.orEmpty()
      val assignedInactive =
        empAssigned.isNotEmpty() && empAssigned.all { a -> tenantLocs.find { it.id == a.workLocationId }?.isActive == false }
      val assignedShiftBlocked =
        shiftId != null &&
          empAssigned.isNotEmpty() &&
          empAssigned.any { a ->
            val loc = tenantLocs.find { it.id == a.workLocationId }
            loc != null && loc.isActive && loc.allowedShiftIds.isNotEmpty() && shiftId !in loc.allowedShiftIds
          }
      val (smart, msg) =
        when {
          !anyActive || assignedInactive -> SmartGeofenceResult.LOCATION_INACTIVE to "Lokasi kerja yang ditetapkan saat ini sedang tidak aktif."
          assignedShiftBlocked -> SmartGeofenceResult.SHIFT_NOT_ELIGIBLE to "Shift '$shiftId' tidak diizinkan pada lokasi kerja yang ditetapkan."
          else -> SmartGeofenceResult.LOCATION_NOT_ASSIGNED to "Tidak ada lokasi kerja aktif yang ditetapkan untuk akun Anda."
        }
      return GeofenceEvaluationResult(
        decision = GeofenceDecision.LOCATION_NOT_ALLOWED,
        accepted = false,
        requiresReview = false,
        reason = msg,
        accuracyMeters = accuracyMeters,
        riskEvaluation = risk,
        smartResult = smart,
        confidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    }

    // Score every eligible location using CIRCLE / POLYGON / HYBRID geometry
    val primaryIds =
      actor.employeeId?.let { empId ->
        state.assignments
          .filter { it.tenantId == actor.tenantId && it.employeeId == empId && it.isActive && it.isPrimary }
          .map { it.workLocationId }
          .toSet()
      }.orEmpty()

    data class ScoredCandidate(
      val loc: WorkLocation,
      val isInside: Boolean,
      val centerDist: Double,
      val signedMargin: Double,
      val isPrimary: Boolean,
      val effectiveArea: Double,
    )

    val scored =
      allowed.map { loc ->
        val (inside, centerDist, signedMargin) = GeofenceGeospatialEngine.evaluateGeometry(latitude, longitude, loc)
        ScoredCandidate(
          loc = loc,
          isInside = inside,
          centerDist = centerDist,
          signedMargin = signedMargin,
          isPrimary = loc.id in primaryIds,
          effectiveArea = GeofenceGeospatialEngine.effectiveAreaSqMeters(loc),
        )
      }

    val insideCandidates = scored.filter { it.isInside }
    val overlapIds = insideCandidates.map { it.loc.id }

    val preferredCandidate =
      preferredLocationId?.let { prefId -> scored.firstOrNull { it.loc.id == prefId } }

    // Deterministic priority: explicit employee selection (if eligible) > inside > priority desc > nested child > primary assignment > smallest area > shortest center distance
    val chosen =
      preferredCandidate
        ?: if (insideCandidates.isNotEmpty()) {
          insideCandidates.sortedWith(
            compareByDescending<ScoredCandidate> { it.loc.priority }
              .thenByDescending { it.loc.nestedParentLocationId != null }
              .thenByDescending { it.isPrimary }
              .thenBy { it.effectiveArea }
              .thenBy { it.centerDist },
          ).first()
        } else {
          scored.minBy { it.signedMargin }
        }

    val overlapReason =
      if (preferredCandidate == null && insideCandidates.size > 1) {
        "Terdapat ${insideCandidates.size} lokasi bertumpuk; '${chosen.loc.name}' dipilih berdasarkan prioritas (${chosen.loc.priority}), hierarki nested, atau penugasan utama."
      } else null

    val distMeters = chosen.centerDist.roundToInt()
    val effectiveMaxAcc = minOf(policy.maxAccuracyMeters, chosen.loc.maxAccuracyMeters)
    val confidence =
      GeofenceGeospatialEngine.evaluateConfidence(
        hasCoordinates = true,
        accuracyMeters = accuracyMeters,
        maxAccuracyMeters = effectiveMaxAcc,
        highConfidenceAccuracyMeters = policy.highConfidenceAccuracyMeters,
        signedBoundaryMarginMeters = chosen.signedMargin,
        boundaryToleranceMeters = policy.boundaryToleranceMeters,
        sampleSpreadMeters = sampleSpreadMeters,
        maxSampleSpreadMeters = policy.maxSampleSpreadMeters,
      )

    val prevBoundary =
      actor.employeeId?.let { state.boundaryStates["${actor.tenantId}:$it:${chosen.loc.id}"] }
        ?: GeofenceBoundaryState.UNKNOWN
    val boundaryState =
      GeofenceGeospatialEngine.stabilizeBoundaryState(
        previousState = prevBoundary,
        signedMarginMeters = chosen.signedMargin,
        hysteresisMeters = policy.hysteresisMeters,
      )

    // 1. Accuracy check (explicitly separated from fraud detection)
    if (accuracyMeters == null || accuracyMeters < 0f || accuracyMeters > effectiveMaxAcc) {
      val flag = policy.inaccurateGpsAction == GeofencePolicyAction.FLAG_FOR_REVIEW
      return GeofenceEvaluationResult(
        decision = if (flag) GeofenceDecision.LOCATION_REQUIRES_REVIEW else GeofenceDecision.LOCATION_INACCURATE,
        accepted = flag,
        requiresReview = flag,
        reason = "Akurasi GPS rendah (±${accuracyMeters?.roundToInt() ?: 0}m, maks ${effectiveMaxAcc}m). Pindai ulang di area terbuka.",
        matchedLocation = chosen.loc,
        distanceMeters = distMeters,
        configuredRadiusMeters = chosen.loc.geofenceRadiusMeters,
        accuracyMeters = accuracyMeters,
        timezoneId = chosen.loc.timezoneId,
        riskEvaluation = risk,
        smartResult = if (flag) SmartGeofenceResult.REQUIRES_REVIEW else SmartGeofenceResult.LOW_GPS_ACCURACY,
        confidenceLevel = GpsConfidenceLevel.LOW_ACCURACY,
        boundaryState = GeofenceBoundaryState.BOUNDARY_UNCERTAIN,
        geofenceVersion = chosen.loc.version,
        overlapCandidateIds = overlapIds,
        overlapResolutionReason = overlapReason,
        isBoundaryUncertain = true,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    }

    // 2. GPS jitter / excessive sample spread OR boundary uncertainty check
    // (explicitly separated from fraud detection)
    val isSpreadUnstable =
      sampleSpreadMeters != null && sampleSpreadMeters > policy.maxSampleSpreadMeters
    val isUncertain =
      isSpreadUnstable ||
        (confidence == GpsConfidenceLevel.LOCATION_UNCERTAIN &&
          abs(chosen.signedMargin) <= maxOf(accuracyMeters.toDouble() * 0.65, policy.boundaryToleranceMeters.toDouble()) &&
          boundaryState == GeofenceBoundaryState.BOUNDARY_UNCERTAIN)
    if (isUncertain) {
      val flag = policy.uncertainBoundaryAction != GeofencePolicyAction.REJECT
      val allowDirect = policy.uncertainBoundaryAction == GeofencePolicyAction.ALLOW && !isSpreadUnstable
      val uncertaintyReason =
        if (isSpreadUnstable) {
          "Sinyal GPS tidak stabil (sebaran sampel ${sampleSpreadMeters.roundToInt()}m, maks ${policy.maxSampleSpreadMeters}m). Tahan posisi lalu pindai ulang."
        } else {
          "Posisi berada di zona batas ${chosen.loc.name} (${distMeters}m ±${accuracyMeters.roundToInt()}m). Bukan indikasi pelanggaran otomatis."
        }
      return GeofenceEvaluationResult(
        decision =
          when {
            allowDirect -> GeofenceDecision.INSIDE_GEOFENCE
            flag -> GeofenceDecision.LOCATION_REQUIRES_REVIEW
            else -> GeofenceDecision.LOCATION_INACCURATE
          },
        accepted = flag,
        requiresReview = flag && !allowDirect,
        reason = uncertaintyReason,
        matchedLocation = chosen.loc,
        distanceMeters = distMeters,
        configuredRadiusMeters = chosen.loc.geofenceRadiusMeters,
        accuracyMeters = accuracyMeters,
        timezoneId = chosen.loc.timezoneId,
        riskEvaluation = risk,
        smartResult = if (allowDirect) SmartGeofenceResult.VERIFIED_INSIDE else SmartGeofenceResult.LOCATION_UNCERTAIN,
        confidenceLevel = GpsConfidenceLevel.LOCATION_UNCERTAIN,
        boundaryState = GeofenceBoundaryState.BOUNDARY_UNCERTAIN,
        geofenceVersion = chosen.loc.version,
        overlapCandidateIds = overlapIds,
        overlapResolutionReason = overlapReason,
        isBoundaryUncertain = true,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    }

    // 3. Outside geofence check (also respects hysteresis stabilization)
    if (!chosen.isInside && boundaryState != GeofenceBoundaryState.INSIDE) {
      val dec =
        when (policy.outsideGeofenceAction) {
          GeofencePolicyAction.FLAG_FOR_REVIEW -> GeofenceDecision.LOCATION_REQUIRES_REVIEW
          GeofencePolicyAction.ALLOW -> GeofenceDecision.INSIDE_GEOFENCE
          GeofencePolicyAction.REJECT -> GeofenceDecision.OUTSIDE_GEOFENCE
        }
      val smart =
        when (policy.outsideGeofenceAction) {
          GeofencePolicyAction.FLAG_FOR_REVIEW -> SmartGeofenceResult.REQUIRES_REVIEW
          GeofencePolicyAction.ALLOW -> SmartGeofenceResult.VERIFIED_INSIDE
          GeofencePolicyAction.REJECT -> SmartGeofenceResult.VERIFIED_OUTSIDE
        }
      val geomText = if (chosen.loc.geometryType == GeofenceGeometryType.POLYGON) "area poligon" else "radius ${chosen.loc.geofenceRadiusMeters}m"
      return GeofenceEvaluationResult(
        decision = dec,
        accepted = dec != GeofenceDecision.OUTSIDE_GEOFENCE,
        requiresReview = dec == GeofenceDecision.LOCATION_REQUIRES_REVIEW,
        reason = "Di luar $geomText ${chosen.loc.name} (${distMeters}m dari titik pusat).",
        matchedLocation = chosen.loc,
        distanceMeters = distMeters,
        configuredRadiusMeters = chosen.loc.geofenceRadiusMeters,
        accuracyMeters = accuracyMeters,
        timezoneId = chosen.loc.timezoneId,
        riskEvaluation = risk,
        smartResult = smart,
        confidenceLevel = confidence,
        boundaryState = GeofenceBoundaryState.OUTSIDE,
        geofenceVersion = chosen.loc.version,
        overlapCandidateIds = overlapIds,
        overlapResolutionReason = overlapReason,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    }

    // 4. Risk classification check (flags HR review without accusing employee)
    if (risk.requiresReview) {
      return GeofenceEvaluationResult(
        decision = GeofenceDecision.LOCATION_REQUIRES_REVIEW,
        accepted = true,
        requiresReview = true,
        reason = "Lokasi dalam area ${chosen.loc.name} namun memerlukan tinjauan HR (${risk.riskLevel.label}, skor ${risk.riskScore}/100).",
        matchedLocation = chosen.loc,
        distanceMeters = distMeters,
        configuredRadiusMeters = chosen.loc.geofenceRadiusMeters,
        accuracyMeters = accuracyMeters,
        timezoneId = chosen.loc.timezoneId,
        riskEvaluation = risk,
        smartResult = SmartGeofenceResult.REQUIRES_REVIEW,
        confidenceLevel = confidence,
        boundaryState = GeofenceBoundaryState.INSIDE,
        geofenceVersion = chosen.loc.version,
        overlapCandidateIds = overlapIds,
        overlapResolutionReason = overlapReason,
        serverRecordedAtEpochMs = serverNowEpochMs,
      )
    }

    return GeofenceEvaluationResult(
      decision = GeofenceDecision.INSIDE_GEOFENCE,
      accepted = true,
      requiresReview = false,
      reason = "Dalam area ${chosen.loc.name} (${distMeters}m, akurasi ±${accuracyMeters.roundToInt()}m, ${confidence.label}).",
      matchedLocation = chosen.loc,
      distanceMeters = distMeters,
      configuredRadiusMeters = chosen.loc.geofenceRadiusMeters,
      accuracyMeters = accuracyMeters,
      timezoneId = chosen.loc.timezoneId,
      riskEvaluation = risk,
      smartResult = SmartGeofenceResult.VERIFIED_INSIDE,
      confidenceLevel = confidence,
      boundaryState = GeofenceBoundaryState.INSIDE,
      geofenceVersion = chosen.loc.version,
      overlapCandidateIds = overlapIds,
      overlapResolutionReason = overlapReason,
      serverRecordedAtEpochMs = serverNowEpochMs,
    )
  }

  /**
   * Reusable validation helper for Attendance Correction requests.
   */
  fun validateForCorrection(
    geofenceState: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    snapshot: LocationSnapshot,
    shiftId: String? = null,
    workDateIso: String? = null,
    serverNowEpochMs: Long = serverClockMs(),
  ): GeofenceEvaluationResult =
    evaluateLocation(
      state = geofenceState,
      actor = actor,
      latitude = snapshot.latitude,
      longitude = snapshot.longitude,
      accuracyMeters = snapshot.accuracyMeters,
      locationAgeSeconds = snapshot.ageSeconds,
      provider = snapshot.provider,
      clientMockIndicator = snapshot.isMockSuspected,
      serverNowEpochMs = serverNowEpochMs,
      shiftId = shiftId,
      workDateIso = workDateIso,
      sampleSpreadMeters = snapshot.sampleSpreadMeters,
      playIntegrityStatus = snapshot.playIntegrityStatus,
      deviceRefHash = snapshot.deviceRefHash,
    )

  /**
   * Atomic Phase 02A + 02B + Enterprise Smart Geofence Check-in.
   */
  fun checkInWithLocation(
    geofenceState: GeofenceDirectoryState,
    attendanceState: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    idempotencyKey: String,
    snapshot: LocationSnapshot,
    sourceSurface: String = "ANDROID",
    serverNowEpochMs: Long = serverClockMs(),
    selfieEvidenceRef: String? = null,
    preferredLocationId: String? = null,
  ): Result<Triple<GeofenceDirectoryState, AttendanceCoreOperationOutcome, GeofenceEvaluationResult>> {
    val policy = resolvePolicy(geofenceState, actor.tenantId, actor.branchId)
    val eval =
      if (policy.requireGpsForCheckIn) {
        evaluateLocation(
          state = geofenceState,
          actor = actor,
          latitude = snapshot.latitude,
          longitude = snapshot.longitude,
          accuracyMeters = snapshot.accuracyMeters,
          locationAgeSeconds = snapshot.ageSeconds,
          provider = snapshot.provider,
          clientMockIndicator = snapshot.isMockSuspected,
          serverNowEpochMs = serverNowEpochMs,
          shiftId = assignedShift?.shiftId,
          sampleSpreadMeters = snapshot.sampleSpreadMeters,
          playIntegrityStatus = snapshot.playIntegrityStatus,
          deviceRefHash = snapshot.deviceRefHash,
          preferredLocationId = preferredLocationId,
        )
      } else {
        GeofenceEvaluationResult(
          decision = GeofenceDecision.INSIDE_GEOFENCE,
          accepted = true,
          requiresReview = false,
          reason = "Validasi GPS check-in tidak diwajibkan kebijakan.",
          smartResult = SmartGeofenceResult.VERIFIED_INSIDE,
          confidenceLevel = snapshot.confidenceLevel,
          serverRecordedAtEpochMs = serverNowEpochMs,
        )
      }

    val empId = actor.employeeId
    if (!eval.accepted) {
      val rejectedState =
        if (!empId.isNullOrBlank()) {
          appendEventAndRisk(
            base = geofenceState,
            actor = actor,
            employeeId = empId,
            attendanceRecordId = null,
            eventType = LocationEventType.CHECK_IN,
            snapshot = snapshot,
            eval = eval,
            reviewStatus = LocationReviewStatus.REJECTED,
            serverNowEpochMs = serverNowEpochMs,
            selfieEvidenceRef = selfieEvidenceRef,
          )
        } else geofenceState
      return Result.failure(GeofenceRejectedException(eval, rejectedState))
    }

    val outcome =
      attendanceEngine.checkIn(
        state = attendanceState,
        actor = actor,
        assignedShift = assignedShift,
        idempotencyKey = idempotencyKey,
        workplaceName = eval.matchedLocation?.name.orEmpty(),
        sourceSurface = sourceSurface,
        serverNowEpochMs = serverNowEpochMs,
      ).getOrElse { return Result.failure(it) }

    val nextGeo =
      appendEventAndRisk(
        base = geofenceState,
        actor = actor,
        employeeId = outcome.record.employeeId,
        attendanceRecordId = outcome.record.recordId,
        eventType = LocationEventType.CHECK_IN,
        snapshot = snapshot,
        eval = eval,
        reviewStatus = if (eval.requiresReview) LocationReviewStatus.PENDING_REVIEW else LocationReviewStatus.NOT_REQUIRED,
        serverNowEpochMs = serverNowEpochMs,
        selfieEvidenceRef = selfieEvidenceRef,
      )
    return Result.success(Triple(nextGeo, outcome, eval))
  }

  /**
   * Policy-aware Check-out with optional `requireSameLocationOnCheckOut`.
   */
  fun checkOutWithLocation(
    geofenceState: GeofenceDirectoryState,
    attendanceState: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    idempotencyKey: String,
    snapshot: LocationSnapshot,
    sourceSurface: String = "ANDROID",
    serverNowEpochMs: Long = serverClockMs(),
    selfieEvidenceRef: String? = null,
    preferredLocationId: String? = null,
  ): Result<Triple<GeofenceDirectoryState, AttendanceCoreOperationOutcome, GeofenceEvaluationResult>> {
    val policy = resolvePolicy(geofenceState, actor.tenantId, actor.branchId)
    val eval =
      if (policy.requireGpsForCheckOut) {
        evaluateLocation(
          state = geofenceState,
          actor = actor,
          latitude = snapshot.latitude,
          longitude = snapshot.longitude,
          accuracyMeters = snapshot.accuracyMeters,
          locationAgeSeconds = snapshot.ageSeconds,
          provider = snapshot.provider,
          clientMockIndicator = snapshot.isMockSuspected,
          serverNowEpochMs = serverNowEpochMs,
          shiftId = assignedShift?.shiftId,
          sampleSpreadMeters = snapshot.sampleSpreadMeters,
          playIntegrityStatus = snapshot.playIntegrityStatus,
          deviceRefHash = snapshot.deviceRefHash,
          preferredLocationId = preferredLocationId,
        )
      } else {
        GeofenceEvaluationResult(
          decision = GeofenceDecision.INSIDE_GEOFENCE,
          accepted = true,
          requiresReview = false,
          reason = "Validasi GPS check-out tidak diwajibkan kebijakan.",
          smartResult = SmartGeofenceResult.VERIFIED_INSIDE,
          confidenceLevel = snapshot.confidenceLevel,
          serverRecordedAtEpochMs = serverNowEpochMs,
        )
      }

    if (!eval.accepted) {
      val empId = actor.employeeId
      val rejectedState =
        if (!empId.isNullOrBlank()) {
          appendEventAndRisk(
            base = geofenceState,
            actor = actor,
            employeeId = empId,
            attendanceRecordId = null,
            eventType = LocationEventType.CHECK_OUT,
            snapshot = snapshot,
            eval = eval,
            reviewStatus = LocationReviewStatus.REJECTED,
            serverNowEpochMs = serverNowEpochMs,
            selfieEvidenceRef = selfieEvidenceRef,
          )
        } else geofenceState
      return Result.failure(GeofenceRejectedException(eval, rejectedState))
    }

    if (policy.requireGpsForCheckOut && policy.requireSameLocationOnCheckOut && !actor.employeeId.isNullOrBlank()) {
      val activeRecord =
        attendanceState.records.values.firstOrNull {
          it.tenantId == actor.tenantId && it.employeeId == actor.employeeId && it.isActiveSession
        }
      val checkInEvent =
        activeRecord?.let { rec ->
          geofenceState.locationEvents.firstOrNull {
            it.tenantId == actor.tenantId && it.attendanceRecordId == rec.recordId && it.eventType == LocationEventType.CHECK_IN
          }
        }
      if (checkInEvent?.workLocationId != null && eval.matchedLocation?.id != checkInEvent.workLocationId) {
        val sameLocDenied =
          eval.copy(
            decision = GeofenceDecision.LOCATION_NOT_ALLOWED,
            accepted = false,
            smartResult = SmartGeofenceResult.POLICY_RESTRICTED,
            reason = "Kebijakan perusahaan mewajibkan check-out di lokasi kerja yang sama dengan check-in (${checkInEvent.workLocationName ?: "lokasi awal"}).",
          )
        return Result.failure(GeofenceRejectedException(sameLocDenied, geofenceState))
      }
    }

    val outcome =
      attendanceEngine.checkOut(
        state = attendanceState,
        actor = actor,
        assignedShift = assignedShift,
        idempotencyKey = idempotencyKey,
        sourceSurface = sourceSurface,
        serverNowEpochMs = serverNowEpochMs,
      ).getOrElse { return Result.failure(it) }

    val nextGeo =
      if (snapshot.latitude != null && snapshot.longitude != null) {
        appendEventAndRisk(
          base = geofenceState,
          actor = actor,
          employeeId = outcome.record.employeeId,
          attendanceRecordId = outcome.record.recordId,
          eventType = LocationEventType.CHECK_OUT,
          snapshot = snapshot,
          eval = eval,
          reviewStatus = if (eval.requiresReview) LocationReviewStatus.PENDING_REVIEW else LocationReviewStatus.NOT_REQUIRED,
          serverNowEpochMs = serverNowEpochMs,
          selfieEvidenceRef = selfieEvidenceRef,
        )
      } else {
        geofenceState
      }

    return Result.success(Triple(nextGeo, outcome, eval))
  }

  private fun appendEventAndRisk(
    base: GeofenceDirectoryState,
    actor: AttendanceActorContext,
    employeeId: String,
    attendanceRecordId: String?,
    eventType: LocationEventType,
    snapshot: LocationSnapshot,
    eval: GeofenceEvaluationResult,
    reviewStatus: LocationReviewStatus,
    serverNowEpochMs: Long,
    selfieEvidenceRef: String?,
  ): GeofenceDirectoryState {
    val eventId = "loc-evt-${UUID.randomUUID()}"
    val ev =
      AttendanceLocationEvent(
        id = eventId,
        tenantId = actor.tenantId,
        attendanceRecordId = attendanceRecordId,
        employeeId = employeeId,
        workLocationId = eval.matchedLocation?.id,
        workLocationName = eval.matchedLocation?.name,
        eventType = eventType,
        latitude = snapshot.latitude,
        longitude = snapshot.longitude,
        accuracyMeters = snapshot.accuracyMeters,
        distanceMeters = eval.distanceMeters?.toDouble(),
        configuredRadiusMeters = eval.configuredRadiusMeters,
        provider = snapshot.provider,
        clientMockIndicator = snapshot.isMockSuspected,
        locationAgeSeconds = snapshot.ageSeconds,
        decision = eval.decision,
        decisionReason = eval.reason,
        spoofingRiskScore = eval.riskEvaluation.riskScore,
        riskSignals = eval.riskEvaluation.signals,
        reviewStatus = reviewStatus,
        timezoneId = eval.timezoneId,
        serverRecordedAtEpochMs = serverNowEpochMs,
        actorUserId = actor.authUserId,
        smartResult = eval.smartResult,
        confidenceLevel = eval.confidenceLevel,
        riskLevel = eval.riskEvaluation.riskLevel,
        geofenceVersion = eval.geofenceVersion,
        geometryType = eval.matchedLocation?.geometryType ?: GeofenceGeometryType.CIRCLE,
        boundaryState = eval.boundaryState,
        sampleCount = snapshot.sampleCount,
        sampleSpreadMeters = snapshot.sampleSpreadMeters,
        deviceRefHash = snapshot.deviceRefHash,
        selfieEvidenceRef = selfieEvidenceRef,
      )
    val nextFraud =
      if (eval.riskEvaluation.riskLevel != RiskLevel.LOW_RISK && eval.riskEvaluation.signals.isNotEmpty()) {
        val fe =
          GeofenceFraudEvent(
            id = "frd-${UUID.randomUUID()}",
            tenantId = actor.tenantId,
            locationEventId = eventId,
            employeeId = employeeId,
            workLocationId = eval.matchedLocation?.id,
            riskScore = eval.riskEvaluation.riskScore,
            riskLevel = eval.riskEvaluation.riskLevel,
            signals = eval.riskEvaluation.signals,
            evidenceDetails = eval.riskEvaluation.evidenceDetails,
            deviceRefHash = snapshot.deviceRefHash,
            reviewStatus = if (eval.riskEvaluation.requiresReview) LocationReviewStatus.PENDING_REVIEW else LocationReviewStatus.NOT_REQUIRED,
            serverRecordedAtEpochMs = serverNowEpochMs,
          )
        listOf(fe) + base.fraudEvents
      } else {
        base.fraudEvents
      }
    val nextBoundary =
      if (eval.matchedLocation != null && eval.boundaryState != GeofenceBoundaryState.UNKNOWN) {
        base.boundaryStates + ("${actor.tenantId}:$employeeId:${eval.matchedLocation.id}" to eval.boundaryState)
      } else {
        base.boundaryStates
      }
    return base.copy(
      locationEvents = listOf(ev) + base.locationEvents,
      fraudEvents = nextFraud,
      boundaryStates = nextBoundary,
    )
  }
}

class GeofenceRejectedException(
  val evaluation: GeofenceEvaluationResult,
  val updatedGeofenceState: GeofenceDirectoryState,
) : IllegalStateException(evaluation.reason)
