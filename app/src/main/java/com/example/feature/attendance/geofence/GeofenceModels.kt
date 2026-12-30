package com.example.feature.attendance.geofence

import androidx.compose.runtime.Immutable

/**
 * NEXHR ENTERPRISE SMART GEOFENCING & LOCATION INTELLIGENCE — DOMAIN MODELS
 *
 * Backward-compatible additive upgrade over Phase 02B.
 * Strictly tenant-scoped, zero hardcoded company coordinates, API 24 compatible.
 */

enum class WorkLocationType(val label: String) {
  HEAD_OFFICE("Kantor Pusat"),
  FACTORY("Pabrik"),
  BRANCH("Cabang"),
  WAREHOUSE("Gudang"),
  FIELD_SITE("Lokasi Lapangan"),
  PROJECT_SITE("Lokasi Proyek"),
  REMOTE_WORK("Kerja Jarak Jauh"),
  CUSTOM("Lokasi Kustom"),
  OTHER("Lokasi Lainnya"),
}

enum class GeofenceGeometryType(val label: String) {
  CIRCLE("Lingkaran"),
  POLYGON("Poligon"),
  HYBRID("Hibrida (Lingkaran & Poligon)"),
}

enum class GpsConfidenceLevel(val label: String) {
  HIGH_CONFIDENCE("High Confidence"),
  ACCEPTABLE_CONFIDENCE("Acceptable Confidence"),
  LOW_ACCURACY("Low Accuracy"),
  LOCATION_UNCERTAIN("Location Uncertain"),
  LOCATION_UNAVAILABLE("Location Unavailable"),
}

enum class SmartGeofenceResult(val label: String) {
  VERIFIED_INSIDE("Terverifikasi di Dalam Area"),
  VERIFIED_OUTSIDE("Terverifikasi di Luar Area"),
  LOCATION_UNCERTAIN("Posisi Tidak Pasti di Batas"),
  LOW_GPS_ACCURACY("Akurasi GPS Rendah"),
  LOCATION_UNAVAILABLE("Lokasi Tidak Tersedia"),
  LOCATION_NOT_ASSIGNED("Lokasi Tidak Ditetapkan"),
  LOCATION_INACTIVE("Lokasi Tidak Aktif"),
  SHIFT_NOT_ELIGIBLE("Shift Tidak Memenuhi Syarat"),
  POLICY_RESTRICTED("Dibatasi Kebijakan"),
  REQUIRES_REVIEW("Memerlukan Tinjauan HR"),
}

enum class GeofenceDecision(val label: String) {
  INSIDE_GEOFENCE("Dalam Radius Kerja"),
  OUTSIDE_GEOFENCE("Di Luar Radius Kerja"),
  LOCATION_INACCURATE("Akurasi GPS Rendah"),
  LOCATION_UNAVAILABLE("Lokasi Tidak Tersedia"),
  LOCATION_NOT_ALLOWED("Lokasi Tidak Diizinkan"),
  LOCATION_REQUIRES_REVIEW("Perlu Tinjauan Lokasi"),
}

enum class LocationAcquisitionState(val label: String) {
  GPS_ACTIVE("GPS Aktif"),
  GPS_DISABLED("GPS Tidak Aktif"),
  PERMISSION_REQUIRED("Izin Lokasi Diperlukan"),
  PRECISE_LOCATION_REQUIRED("Izin Lokasi Presisi Diperlukan"),
  SEARCHING("Mencari Lokasi..."),
  LOCATION_FOUND("Lokasi Ditemukan"),
  LOW_ACCURACY("Akurasi Lokasi Rendah"),
  LOCATION_UNAVAILABLE("Lokasi Tidak Tersedia"),
  TIMEOUT("Waktu Pencarian GPS Habis"),
}

enum class GeofencePolicyAction {
  REJECT,
  FLAG_FOR_REVIEW,
  ALLOW,
}

enum class RiskLevel(val label: String) {
  LOW_RISK("LOW RISK"),
  MEDIUM_RISK("MEDIUM RISK"),
  HIGH_RISK("HIGH RISK"),
  CRITICAL_RISK("CRITICAL RISK"),
}

enum class SpoofingRiskSignal(val description: String, val weight: Int) {
  MOCK_LOCATION_FLAG("Indikator lokasi tiruan perangkat aktif", 50),
  MOCK_PROVIDER_NAME("Nama provider lokasi merujuk ke aplikasi simulasi", 30),
  IMPOSSIBLE_MOVEMENT_SPEED("Perpindahan lokasi melebihi batas kecepatan wajar", 40),
  ABNORMAL_DISTANCE_JUMP("Lonjakan jarak signifikan antar absensi", 25),
  UNUSUAL_MOVEMENT_PATTERN("Pola pergerakan lokasi tidak lazim", 20),
  IDENTICAL_REPEATED_COORDINATES("Koordinat identik berulang pada selang waktu panjang", 15),
  REPEATED_SUSPICIOUS_SUBMISSIONS("Beberapa percobaan pengiriman mencurigakan berturut-turut", 25),
  ZERO_REPORTED_ACCURACY("Nilai akurasi GPS dilaporkan 0 meter (tidak lazim)", 15),
  ABNORMAL_HIGH_ACCURACY("Akurasi GPS terlalu sempurna secara tidak wajar", 10),
  TIMESTAMP_INCONSISTENCY("Timestamp lokasi tidak konsisten dengan waktu server", 25),
  DEVICE_INTEGRITY_FAILED("Pemeriksaan integritas perangkat melaporkan anomali", 35),
  INVALID_COORDINATE_RANGE("Koordinat berada di luar rentang geografis sah", 100),
}

enum class LocationReviewStatus {
  NOT_REQUIRED,
  PENDING_REVIEW,
  APPROVED,
  REJECTED,
}

enum class LocationEventType {
  CHECK_IN,
  CHECK_OUT,
  CORRECTION,
  EVALUATION,
}

enum class GeofenceBoundaryState(val label: String) {
  UNKNOWN("Belum Diketahui"),
  INSIDE("Di Dalam Area"),
  OUTSIDE("Di Luar Area"),
  BOUNDARY_UNCERTAIN("Zona Batas"),
}

enum class OfflineSubmissionStatus(val label: String) {
  PENDING_SYNC("Pending Sync"),
  PENDING_VERIFICATION("Pending Verification"),
  VERIFIED("Verified"),
  REJECTED("Rejected"),
  REQUIRES_HR_REVIEW("Requires HR Review"),
}

enum class PlayIntegritySignalStatus(val label: String) {
  NOT_CONFIGURED("Tidak Dikonfigurasi"),
  VERIFIED_STRONG("Integritas Kuat"),
  VERIFIED_BASIC("Integritas Dasar"),
  FAILED("Gagal Verifikasi"),
  UNAVAILABLE("Tidak Tersedia"),
}

@Immutable
data class GeoPoint(
  val latitude: Double,
  val longitude: Double,
)

@Immutable
data class LocationSample(
  val latitude: Double,
  val longitude: Double,
  val accuracyMeters: Float,
  val timestampMs: Long,
  val provider: String? = null,
  val speedMetersPerSecond: Float? = null,
  val isMockSuspected: Boolean = false,
  val elapsedRealtimeNanos: Long? = null,
)

@Immutable
data class WorkLocation(
  val id: String,
  val tenantId: String,
  val branchId: String? = null,
  val code: String? = null,
  val name: String,
  val type: WorkLocationType = WorkLocationType.BRANCH,
  val address: String = "",
  val description: String? = null,
  val latitude: Double,
  val longitude: Double,
  val geofenceRadiusMeters: Int = 100,
  val maxAccuracyMeters: Int = 50,
  val timezoneId: String = "Asia/Jakarta",
  val effectiveDateIso: String = "2026-01-01",
  val effectiveUntilIso: String? = null,
  val isActive: Boolean = true,
  // Enterprise Smart Geofencing extensions (all defaulted for backward compatibility)
  val geometryType: GeofenceGeometryType = GeofenceGeometryType.CIRCLE,
  val polygonPoints: List<GeoPoint> = emptyList(),
  val nestedParentLocationId: String? = null,
  val priority: Int = 0,
  val allowedDepartments: Set<String> = emptySet(),
  val allowedEmployeeGroups: Set<String> = emptySet(),
  val allowedShiftIds: Set<String> = emptySet(),
  val attendancePolicyId: String? = null,
  val version: Int = 1,
  val isTemporary: Boolean = false,
)

@Immutable
data class GeofencePolicy(
  val id: String,
  val tenantId: String,
  val branchId: String? = null,
  val policyName: String = "Kebijakan Geofence Standar",
  val requireGpsForCheckIn: Boolean = true,
  val requireGpsForCheckOut: Boolean = false,
  val requireSameLocationOnCheckOut: Boolean = false,
  val restrictToAssignedLocations: Boolean = true,
  val allowBranchFallback: Boolean = true,
  val maxAccuracyMeters: Int = 50,
  val maxLocationAgeSeconds: Int = 120,
  val outsideGeofenceAction: GeofencePolicyAction = GeofencePolicyAction.REJECT,
  val inaccurateGpsAction: GeofencePolicyAction = GeofencePolicyAction.REJECT,
  val unavailableGpsAction: GeofencePolicyAction = GeofencePolicyAction.REJECT,
  val spoofingReviewThreshold: Int = 40,
  val maxTravelSpeedKmh: Int = 180,
  val retentionDays: Int = 180,
  val privacyPurpose: String =
    "Verifikasi kehadiran kerja karyawan sesuai kebijakan perusahaan (UU PDP). Tidak dilakukan pelacakan lokasi di latar belakang.",
  val isActive: Boolean = true,
  // Enterprise policy extensions
  val highConfidenceAccuracyMeters: Int = 20,
  val boundaryToleranceMeters: Int = 10,
  val hysteresisMeters: Int = 8,
  val minSamplesForStability: Int = 3,
  val maxSampleSpreadMeters: Int = 35,
  val allowOfflineAttendance: Boolean = false,
  val offlineMaxQueueHours: Int = 24,
  val requirePlayIntegrityCheck: Boolean = false,
  val mediumRiskThreshold: Int = 25,
  val highRiskThreshold: Int = 55,
  val criticalRiskThreshold: Int = 80,
  val uncertainBoundaryAction: GeofencePolicyAction = GeofencePolicyAction.FLAG_FOR_REVIEW,
)

@Immutable
data class EmployeeWorkLocationAssignment(
  val tenantId: String,
  val employeeId: String,
  val workLocationId: String,
  val isPrimary: Boolean = false,
  val effectiveFromIso: String = "2026-01-01",
  val effectiveUntilIso: String? = null,
  val isActive: Boolean = true,
  val employeeGroup: String? = null,
  val departmentId: String? = null,
  val allowedShiftIds: Set<String> = emptySet(),
)

@Immutable
data class LocationSnapshot(
  val acquisitionState: LocationAcquisitionState,
  val latitude: Double? = null,
  val longitude: Double? = null,
  val accuracyMeters: Float? = null,
  val locationTimestampMs: Long? = null,
  val ageSeconds: Int? = null,
  val provider: String? = null,
  val isPrecisePermission: Boolean = false,
  val isGpsEnabled: Boolean = false,
  val isMockSuspected: Boolean = false,
  val isFromLastKnown: Boolean = false,
  val message: String = "",
  // High-accuracy GPS intelligence extensions
  val speedMetersPerSecond: Float? = null,
  val sampleCount: Int = 1,
  val sampleSpreadMeters: Float? = null,
  val outliersRejected: Int = 0,
  val confidenceLevel: GpsConfidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
  val playIntegrityStatus: PlayIntegritySignalStatus = PlayIntegritySignalStatus.NOT_CONFIGURED,
  val playIntegrityToken: String? = null,
  val deviceRefHash: String? = null,
  val elapsedRealtimeNanos: Long? = null,
)

@Immutable
data class SpoofingRiskEvaluation(
  val riskScore: Int,
  val signals: List<SpoofingRiskSignal>,
  val requiresReview: Boolean,
  val summary: String,
  val riskLevel: RiskLevel =
    when {
      riskScore >= 80 -> RiskLevel.CRITICAL_RISK
      riskScore >= 55 -> RiskLevel.HIGH_RISK
      riskScore >= 25 -> RiskLevel.MEDIUM_RISK
      else -> RiskLevel.LOW_RISK
    },
  val evidenceDetails: List<String> = emptyList(),
  val employeeId: String? = null,
  val deviceRefHash: String? = null,
  val evaluatedAtEpochMs: Long = 0L,
)

@Immutable
data class AttendanceLocationEvent(
  val id: String,
  val tenantId: String,
  val attendanceRecordId: String? = null,
  val employeeId: String,
  val workLocationId: String? = null,
  val workLocationName: String? = null,
  val eventType: LocationEventType,
  val latitude: Double? = null,
  val longitude: Double? = null,
  val accuracyMeters: Float? = null,
  val distanceMeters: Double? = null,
  val configuredRadiusMeters: Int? = null,
  val provider: String? = null,
  val clientMockIndicator: Boolean = false,
  val locationAgeSeconds: Int? = null,
  val decision: GeofenceDecision,
  val decisionReason: String,
  val spoofingRiskScore: Int = 0,
  val riskSignals: List<SpoofingRiskSignal> = emptyList(),
  val reviewStatus: LocationReviewStatus = LocationReviewStatus.NOT_REQUIRED,
  val reviewedByUserId: String? = null,
  val reviewedAtEpochMs: Long? = null,
  val reviewNote: String? = null,
  val timezoneId: String = "Asia/Jakarta",
  val serverRecordedAtEpochMs: Long,
  val actorUserId: String,
  // Enterprise intelligence metadata
  val smartResult: SmartGeofenceResult = SmartGeofenceResult.LOCATION_UNAVAILABLE,
  val confidenceLevel: GpsConfidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
  val riskLevel: RiskLevel = RiskLevel.LOW_RISK,
  val geofenceVersion: Int = 1,
  val geometryType: GeofenceGeometryType = GeofenceGeometryType.CIRCLE,
  val boundaryState: GeofenceBoundaryState = GeofenceBoundaryState.UNKNOWN,
  val sampleCount: Int = 1,
  val sampleSpreadMeters: Float? = null,
  val deviceRefHash: String? = null,
  val selfieEvidenceRef: String? = null,
)

@Immutable
data class GeofenceEvaluationResult(
  val decision: GeofenceDecision,
  val accepted: Boolean,
  val requiresReview: Boolean,
  val reason: String,
  val matchedLocation: WorkLocation? = null,
  val distanceMeters: Int? = null,
  val configuredRadiusMeters: Int? = null,
  val accuracyMeters: Float? = null,
  val timezoneId: String = "Asia/Jakarta",
  val riskEvaluation: SpoofingRiskEvaluation = SpoofingRiskEvaluation(0, emptyList(), false, "Tidak ada sinyal risiko."),
  val serverRecordedAtEpochMs: Long,
  // Smart Geofencing & Overlap Intelligence extensions
  val smartResult: SmartGeofenceResult =
    when (decision) {
      GeofenceDecision.INSIDE_GEOFENCE -> SmartGeofenceResult.VERIFIED_INSIDE
      GeofenceDecision.OUTSIDE_GEOFENCE -> SmartGeofenceResult.VERIFIED_OUTSIDE
      GeofenceDecision.LOCATION_INACCURATE -> SmartGeofenceResult.LOW_GPS_ACCURACY
      GeofenceDecision.LOCATION_UNAVAILABLE -> SmartGeofenceResult.LOCATION_UNAVAILABLE
      GeofenceDecision.LOCATION_NOT_ALLOWED -> SmartGeofenceResult.LOCATION_NOT_ASSIGNED
      GeofenceDecision.LOCATION_REQUIRES_REVIEW -> SmartGeofenceResult.REQUIRES_REVIEW
    },
  val confidenceLevel: GpsConfidenceLevel = GpsConfidenceLevel.LOCATION_UNAVAILABLE,
  val boundaryState: GeofenceBoundaryState = GeofenceBoundaryState.UNKNOWN,
  val geofenceVersion: Int = 1,
  val overlapCandidateIds: List<String> = emptyList(),
  val overlapResolutionReason: String? = null,
  val isBoundaryUncertain: Boolean = false,
)

@Immutable
data class GeofenceVersionRecord(
  val id: String,
  val tenantId: String,
  val workLocationId: String,
  val version: Int,
  val snapshotName: String,
  val geometryType: GeofenceGeometryType,
  val latitude: Double,
  val longitude: Double,
  val radiusMeters: Int,
  val polygonPoints: List<GeoPoint>,
  val priority: Int,
  val isActive: Boolean,
  val changedByUserId: String,
  val changeSummary: String,
  val createdAtEpochMs: Long,
)

@Immutable
data class GeofenceAuditLog(
  val id: String,
  val tenantId: String,
  val action: String,
  val entityType: String,
  val entityId: String,
  val actorUserId: String,
  val actorRole: String,
  val summary: String,
  val createdAtEpochMs: Long,
)

@Immutable
data class GeofenceFraudEvent(
  val id: String,
  val tenantId: String,
  val locationEventId: String,
  val employeeId: String,
  val workLocationId: String?,
  val riskScore: Int,
  val riskLevel: RiskLevel,
  val signals: List<SpoofingRiskSignal>,
  val evidenceDetails: List<String>,
  val deviceRefHash: String?,
  val reviewStatus: LocationReviewStatus = LocationReviewStatus.PENDING_REVIEW,
  val reviewedByUserId: String? = null,
  val reviewedAtEpochMs: Long? = null,
  val reviewNote: String? = null,
  val serverRecordedAtEpochMs: Long,
)

@Immutable
data class GeofenceOverlapPair(
  val firstLocationId: String,
  val firstLocationName: String,
  val secondLocationId: String,
  val secondLocationName: String,
  val centerDistanceMeters: Int,
  val isNested: Boolean,
)

@Immutable
data class GeofenceDirectoryState(
  val locations: Map<String, WorkLocation> = emptyMap(),
  val policies: Map<String, GeofencePolicy> = emptyMap(),
  val assignments: List<EmployeeWorkLocationAssignment> = emptyList(),
  val locationEvents: List<AttendanceLocationEvent> = emptyList(),
  val versions: List<GeofenceVersionRecord> = emptyList(),
  val auditLogs: List<GeofenceAuditLog> = emptyList(),
  val fraudEvents: List<GeofenceFraudEvent> = emptyList(),
  val boundaryStates: Map<String, GeofenceBoundaryState> = emptyMap(),
)

val ALLOWED_INDONESIA_TIMEZONES = setOf("Asia/Jakarta", "Asia/Makassar", "Asia/Jayapura")
