package com.example.core.database

import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.domain.OfflineSyncQueueRepository
import com.example.feature.attendance.domain.PendingOperation
import com.example.feature.attendance.domain.SyncStatus
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline-first attendance sync contracts prepared for Room + WorkManager in PHASE UI-02.
 *
 * Guarantees:
 * - Idempotency key prevents duplicate submission of check-in/out, overtime, or corrections.
 * - Device timestamp is preserved separately from authoritative `serverReceivedAtMs`.
 * - Exponential backoff governs retries up to `maxRetries`.
 */
interface AttendanceSyncSchedulerContract {
  fun scheduleImmediateSync(tenantId: String)
  fun scheduleRetrySync(idempotencyKey: String, delayMs: Long)
}

/** Room-ready local persistence schema snapshot matching pending_attendance_operations table. */
data class PendingOperationCacheRecord(
  val idempotencyKey: String,
  val tenantId: String,
  val operationTypeName: String,
  val payloadSummary: String,
  val deviceTimestampMs: Long,
  val serverReceivedAtMs: Long?,
  val retryCount: Int,
  val maxRetries: Int,
  val syncStatusName: String,
  val lastError: String?,
)

/**
 * Thread-safe in-memory development queue used during Preview phase.
 * Swap with a Room-backed DAO implementation when connecting live Supabase + WorkManager.
 */
class InMemoryOfflineSyncQueue : OfflineSyncQueueRepository {
  private val entries = ConcurrentHashMap<String, PendingOperation>()

  override suspend fun enqueue(operation: PendingOperation): PendingOperation {
    val existing = entries[operation.idempotencyKey]
    if (existing != null) {
      return existing
    }
    val pending = operation.copy(status = SyncStatus.PENDING)
    entries[operation.idempotencyKey] = pending
    return pending
  }

  override suspend fun getPendingOperations(): List<PendingOperation> =
    entries.values
      .filter { it.status != SyncStatus.SYNCED }
      .sortedByDescending { it.deviceTimestampMs }

  override suspend fun markSynced(idempotencyKey: String, serverReceivedAtMs: Long): PendingOperation? {
    val existing = entries[idempotencyKey] ?: return null
    val updated =
      existing.copy(
        status = SyncStatus.SYNCED,
        serverReceivedAtMs = serverReceivedAtMs,
        lastError = null,
      )
    entries[idempotencyKey] = updated
    return updated
  }

  override suspend fun markFailed(idempotencyKey: String, errorMessage: String): PendingOperation? {
    val existing = entries[idempotencyKey] ?: return null
    val nextRetry = existing.retryCount + 1
    val updated =
      existing.copy(
        retryCount = nextRetry,
        status = SyncStatus.FAILED,
        lastError = errorMessage,
      )
    entries[idempotencyKey] = updated
    return updated
  }

  fun computeNextRetryDelayMs(operation: PendingOperation): Long? =
    if (AttendanceTimeCalculator.canRetryOperation(operation)) {
      AttendanceTimeCalculator.nextRetryBackoffMs(operation.retryCount)
    } else null

  fun snapshotAll(): List<PendingOperation> =
    entries.values.sortedByDescending { it.deviceTimestampMs }
}
