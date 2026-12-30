package com.example.feature.dashboard.data

import com.example.feature.dashboard.domain.AttendanceRepository
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.AttendanceSummary
import com.example.feature.dashboard.domain.AttendanceTransaction
import com.example.feature.dashboard.domain.AttendanceVerification
import com.example.feature.dashboard.domain.CameraRepository
import com.example.feature.dashboard.domain.EmployeeHomeData
import com.example.feature.dashboard.domain.EmployeeHomeRepository
import com.example.feature.dashboard.domain.EmployeeProfileSummary
import com.example.feature.dashboard.domain.SelfieEvidence
import com.example.feature.dashboard.domain.WorkShift
import com.example.feature.dashboard.domain.Workplace

/**
 * Development / Preview implementation ONLY.
 * Supabase production repository replaces this class in Phase UI-02 without altering UI layers.
 */
class PreviewEmployeeHomeRepository : EmployeeHomeRepository {
  override suspend fun loadEmployeeHome(): Result<EmployeeHomeData> {
    return Result.success(
      EmployeeHomeData(
        tenantId = "tenant-preview-001",
        companyName = "PT Nusantara Digital Grup",
        companyLogoUrl = null,
        employee =
          EmployeeProfileSummary(
            id = "emp-preview-0142",
            fullName = "Budi Santoso",
            firstName = "Budi",
            initials = "BS",
            nip = "NXR-2023-0142",
            department = "Produk & Desain",
            position = "Senior Product Designer",
          ),
        workplace =
          Workplace(
            id = "wp-jakarta-hq",
            name = "Jakarta HQ",
            address = "Menara Sudirman, Jakarta",
            latitude = -6.2246,
            longitude = 106.8098,
            geofenceRadiusMeters = 100,
            maxAccuracyMeters = 50,
            timezoneId = "Asia/Jakarta",
            timezoneLabel = "WIB",
            requireSelfie = true,
          ),
        shift =
          WorkShift(
            id = "shift-regular",
            name = "Shift Reguler",
            startTimeLabel = "09:00",
            endTimeLabel = "17:30",
            timezoneLabel = "WIB",
          ),
        attendanceSummary =
          AttendanceSummary(
            dateLabel = "Minggu, 27 Des 2026",
            status = AttendanceStatus.CHECKED_IN,
            checkInTimeLabel = "07:32",
            checkOutTimeLabel = null,
            totalDurationLabel = "0j 1m",
          ),
        unreadNotificationCount = 3,
        annualLeaveAvailable = 7,
        annualLeaveTotal = 12,
        latestPayslipAmountFormatted = "Rp 15.227.500",
        latestPayslipPeriod = "Des 2026",
        latestPayslipStatus = "Terbit",
        isPreviewData = true,
      )
    )
  }
}

/**
 * Preview-only AttendanceRepository.
 * Always marks submissions as pending server validation because Supabase backend is not yet connected.
 */
class PreviewAttendanceRepository : AttendanceRepository {
  private val seenKeys = mutableSetOf<String>()

  override suspend fun submitAttendance(transaction: AttendanceTransaction): Result<AttendanceVerification> {
    if (!seenKeys.add(transaction.idempotencyKey)) {
      return Result.failure(IllegalStateException("Transaksi absensi duplikat dicegah (idempotency key sudah digunakan)."))
    }
    return Result.success(
      AttendanceVerification(
        transaction = transaction,
        acceptedByServer = false,
        isPendingSync = true,
        serverMessage = "Menunggu validasi server (Supabase belum terhubung pada Phase UI-01C).",
      )
    )
  }
}

class PreviewCameraRepository(private val permissionCheck: () -> Boolean) : CameraRepository {
  override fun hasCameraPermission(): Boolean = permissionCheck()

  override fun createSelfieEvidence(localPath: String): SelfieEvidence {
    val clean = localPath.trim()
    val lower = clean.lowercase()
    val isPlaceholder =
      clean.isBlank() ||
        listOf("placeholder", "mock", "fake", "dummy", "sample", "stub").any { lower.contains(it) }
    return SelfieEvidence(
      localFilePath = if (isPlaceholder) null else clean,
      capturedAtMs = if (isPlaceholder) null else System.currentTimeMillis(),
      isCaptured = !isPlaceholder,
      faceDetectionImplemented = false,
      statusMessage =
        if (isPlaceholder) {
          "Bukti selfie tidak valid atau berupa placeholder • Tidak dapat diverifikasi"
        } else {
          "Selfie berhasil diambil • Deteksi wajah otomatis belum diaktifkan"
        },
    )
  }
}
