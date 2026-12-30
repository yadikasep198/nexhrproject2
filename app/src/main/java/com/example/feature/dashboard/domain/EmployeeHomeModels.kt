package com.example.feature.dashboard.domain

import androidx.compose.runtime.Immutable

/** Honest GPS validation statuses displayed on Home and Verification sheet. */
enum class GpsValidationStatus(val label: String) {
  CHECKING("Mencari GPS"),
  GPS_OK("GPS OK"),
  LOW_ACCURACY("Akurasi Rendah"),
  OUTSIDE_GEOFENCE("Di Luar Area"),
  UNAVAILABLE("Lokasi Tidak Tersedia"),
  PERMISSION_DENIED("Izin Lokasi Ditolak"),
}

/** High-level employee attendance day status. */
enum class AttendanceStatus(val label: String) {
  NOT_CHECKED_IN("Belum Check-in"),
  CHECKED_IN("Sedang Bekerja"),
  PENDING_VERIFICATION("Menunggu Validasi"),
  CHECKED_OUT("Selesai Kerja"),
}

@Immutable
data class EmployeeProfileSummary(
  val id: String,
  val fullName: String,
  val firstName: String,
  val initials: String,
  val nip: String,
  val department: String,
  val position: String,
  val avatarUrl: String? = null,
)

@Immutable
data class Workplace(
  val id: String,
  val name: String,
  val address: String,
  val latitude: Double,
  val longitude: Double,
  val geofenceRadiusMeters: Int,
  val maxAccuracyMeters: Int = 50,
  val timezoneId: String = "Asia/Jakarta",
  val timezoneLabel: String = "WIB",
  val requireSelfie: Boolean = true,
)

@Immutable
data class WorkShift(
  val id: String,
  val name: String,
  val startTimeLabel: String,
  val endTimeLabel: String,
  val timezoneLabel: String = "WIB",
) {
  val displayLabel: String get() = "$startTimeLabel–$endTimeLabel $timezoneLabel"
}

@Immutable
data class LocationEvidence(
  val latitude: Double?,
  val longitude: Double?,
  val accuracyMeters: Float?,
  val deviceTimestampMs: Long,
  val provider: String?,
  val distanceMeters: Int?,
  val geofenceRadiusMeters: Int,
  val isMockLocationSuspected: Boolean = false,
  val validationStatus: GpsValidationStatus,
  val message: String,
)

@Immutable
data class SelfieEvidence(
  val localFilePath: String?,
  val capturedAtMs: Long?,
  val isCaptured: Boolean,
  val faceDetectionImplemented: Boolean = false,
  val statusMessage: String,
  val sha256Hex: String? = null,
  val mimeType: String? = null,
  val fileSizeBytes: Long? = null,
  val widthPx: Int = 0,
  val heightPx: Int = 0,
  val rotationDegrees: Int = 0,
  val storageObjectPath: String? = null,
  val uploadStatusLabel: String = "Tersimpan Lokal",
  val identityModeLabel: String = "Bukti Foto Saja • Pengenalan wajah & liveness otomatis belum dikonfigurasi",
  val consentAccepted: Boolean = false,
)

@Immutable
data class AttendanceSummary(
  val dateLabel: String,
  val status: AttendanceStatus,
  val checkInTimeLabel: String?,
  val checkOutTimeLabel: String?,
  val totalDurationLabel: String,
)

@Immutable
data class AttendanceTransaction(
  val idempotencyKey: String,
  val isCheckOut: Boolean,
  val workplaceId: String,
  val deviceTimestampMs: Long,
  val locationEvidence: LocationEvidence,
  val selfieEvidence: SelfieEvidence?,
)

@Immutable
data class AttendanceVerification(
  val transaction: AttendanceTransaction,
  val acceptedByServer: Boolean,
  val isPendingSync: Boolean,
  val serverMessage: String,
)

@Immutable
data class EmployeeHomeData(
  val tenantId: String,
  val companyName: String,
  val companyLogoUrl: String? = null,
  val employee: EmployeeProfileSummary,
  val workplace: Workplace,
  val shift: WorkShift,
  val attendanceSummary: AttendanceSummary,
  val unreadNotificationCount: Int,
  val annualLeaveAvailable: Int,
  val annualLeaveTotal: Int,
  val latestPayslipAmountFormatted: String,
  val latestPayslipPeriod: String,
  val latestPayslipStatus: String,
  val isPreviewData: Boolean = true,
)
