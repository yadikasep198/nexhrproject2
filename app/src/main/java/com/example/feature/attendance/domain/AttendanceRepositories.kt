package com.example.feature.attendance.domain

/**
 * Clean repository boundaries for PHASE UI-01D.
 * UI & ViewModels never talk to Supabase SDK, Room DAOs, or mock seeds directly.
 * (Reuses existing AttendanceRepository in feature.dashboard.domain for Check-in/Check-out submit.)
 */
interface AttendanceHistoryRepository {
  suspend fun getRecentHistory(limit: Int = 7): Result<List<AttendanceHistoryItem>>
  suspend fun getHistoryForMonth(year: Int, month: Int): Result<List<AttendanceHistoryItem>>
}

interface ShiftRepository {
  suspend fun getShiftAssignmentsForMonth(year: Int, month: Int): Result<List<ShiftAssignment>>
  suspend fun getShiftAssignmentForDate(date: AttendanceDate): Result<ShiftAssignment?>
}

interface OvertimeRepository {
  suspend fun getPolicy(): Result<OvertimePolicy>
  suspend fun getRequests(): Result<List<OvertimeRequest>>
  suspend fun submitRequest(request: OvertimeRequest, saveAsDraft: Boolean = false): Result<OvertimeRequest>
  suspend fun cancelRequest(requestId: String): Result<OvertimeRequest>
}

interface AttendanceCorrectionRepository {
  suspend fun getCorrections(): Result<List<AttendanceCorrection>>
  suspend fun submitCorrection(
    correction: AttendanceCorrection,
    saveAsDraft: Boolean = false,
  ): Result<AttendanceCorrection>
  suspend fun cancelCorrection(correctionId: String): Result<AttendanceCorrection>
}

interface OfflineSyncQueueRepository {
  suspend fun enqueue(operation: PendingOperation): PendingOperation
  suspend fun getPendingOperations(): List<PendingOperation>
  suspend fun markSynced(idempotencyKey: String, serverReceivedAtMs: Long): PendingOperation?
  suspend fun markFailed(idempotencyKey: String, errorMessage: String): PendingOperation?
}
