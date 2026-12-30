package com.example.feature.dashboard.domain

/** Repository interfaces separating Presentation/UI from future Supabase Data layer. */
interface EmployeeHomeRepository {
  suspend fun loadEmployeeHome(): Result<EmployeeHomeData>
}

interface AttendanceRepository {
  suspend fun submitAttendance(transaction: AttendanceTransaction): Result<AttendanceVerification>
}

interface LocationRepository {
  suspend fun getCurrentLocationEvidence(workplace: Workplace): LocationEvidence
  fun hasLocationPermission(): Boolean
}

interface CameraRepository {
  fun hasCameraPermission(): Boolean
  fun createSelfieEvidence(localPath: String): SelfieEvidence
}
