package com.example.feature.attendance.overtime

import com.example.core.auth.AuthBackendMode
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.PayrollPeriod
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * NEXHR PHASE 02F — OVERTIME REPOSITORY
 * Connects directly to `nexhr-attendance-gateway` Edge Function (live Supabase RPCs)
 * and maintains honest `BLOCKED_NOT_CONFIGURED` status when live credentials are absent.
 */
class NexOvertimeRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val coreEngine: OvertimeCoreEngine = OvertimeCoreEngine(),
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
) {
  private val txMutex = Mutex()
  private var directoryState = OvertimeDirectoryState()

  val mode: AuthBackendMode
    get() =
      if (configProvider().isConfigured) AuthBackendMode.LIVE_SUPABASE
      else AuthBackendMode.BLOCKED_NOT_CONFIGURED

  fun snapshotState(): OvertimeDirectoryState = directoryState

  fun seedRulesIfEmpty(tenantId: String) {
    if (directoryState.rules.none { it.tenantId == tenantId }) {
      directoryState = directoryState.copy(rules = directoryState.rules + OvertimeCalculationEngine.defaultVerifiedRules(tenantId))
    }
  }

  private fun isoUtc(epochMs: Long): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    fmt.timeZone = TimeZone.getTimeZone("UTC")
    return fmt.format(Date(epochMs))
  }

  suspend fun submitOvertimeRequest(
    actor: AttendanceActorContext,
    workDateIso: String,
    plannedStartEpochMs: Long,
    plannedEndEpochMs: Long,
    overtimeType: OvertimeType,
    workdayType: OvertimeDayCategory,
    workSystem: WorkSystemType,
    reason: String,
    projectCode: String? = null,
    shiftId: String? = null,
    requiresGeofence: Boolean = false,
    idempotencyKey: String,
    baseWageEstimate: BigDecimal? = null,
    bearerJwt: String? = null,
  ): Result<OvertimeRequest> = txMutex.withLock {
    seedRulesIfEmpty(actor.tenantId)
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "submit_overtime_request",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("work_date", workDateIso)
                .put("planned_start_at", isoUtc(plannedStartEpochMs))
                .put("planned_end_at", isoUtc(plannedEndEpochMs))
                .put("overtime_type", overtimeType.name)
                .put("workday_type", workdayType.name)
                .put("work_system", workSystem.name)
                .put("reason", reason)
                .put("project_code", projectCode)
                .put("shift_id", shiftId)
                .put("idempotency_key", idempotencyKey),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    coreEngine
      .submitRequest(
        state = directoryState,
        actor = actor,
        workDateIso = workDateIso,
        plannedStartEpochMs = plannedStartEpochMs,
        plannedEndEpochMs = plannedEndEpochMs,
        overtimeType = overtimeType,
        workdayType = workdayType,
        workSystem = workSystem,
        reason = reason,
        projectCode = projectCode,
        shiftId = shiftId,
        requiresGeofence = requiresGeofence,
        idempotencyKey = idempotencyKey,
        baseWageEstimate = baseWageEstimate,
      )
      .map { (next, req) ->
        directoryState = next
        req
      }
  }

  suspend fun decideOvertimeRequest(
    actor: AttendanceActorContext,
    requestId: String,
    approve: Boolean,
    expectedVersion: Int,
    comment: String,
    approvedMinutes: Int? = null,
    bearerJwt: String? = null,
  ): Result<OvertimeRequest> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "decide_overtime_request",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("request_id", requestId)
                .put("decision", if (approve) "APPROVED" else "REJECTED")
                .put("expected_version", expectedVersion)
                .put("comment", comment)
                .put("approved_minutes", approvedMinutes),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    coreEngine
      .decideRequest(
        state = directoryState,
        actor = actor,
        requestId = requestId,
        approve = approve,
        expectedVersion = expectedVersion,
        comment = comment,
        approvedMinutes = approvedMinutes,
      )
      .map { (next, updated) ->
        directoryState = next
        updated
      }
  }

  suspend fun cancelOvertimeRequest(
    actor: AttendanceActorContext,
    requestId: String,
    expectedVersion: Int,
    reason: String,
    bearerJwt: String? = null,
  ): Result<Unit> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "cancel_overtime_request",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("request_id", requestId)
                .put("expected_version", expectedVersion)
                .put("reason", reason),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    coreEngine.cancelRequest(directoryState, actor, requestId, reason).map { directoryState = it }
  }

  suspend fun exportOvertimeToPayroll(
    actor: AttendanceActorContext,
    requestId: String,
    period: PayrollPeriod,
    idempotencyKey: String,
    bearerJwt: String? = null,
  ): Result<OvertimePayrollReference> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "export_overtime_payroll",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("request_id", requestId)
                .put("payroll_period_id", period.id)
                .put("idempotency_key", idempotencyKey),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    coreEngine.exportToPayroll(directoryState, actor, requestId, period, idempotencyKey).map { (next, ref) ->
      directoryState = next
      ref
    }
  }

  suspend fun recordExecutionAndVerify(
    actor: AttendanceActorContext,
    requestId: String,
    actualStartEpochMs: Long,
    actualEndEpochMs: Long,
    breakMinutes: Int = 0,
    normalShiftStartEpochMs: Long? = null,
    normalShiftEndEpochMs: Long? = null,
    attendanceRecordId: String? = null,
    geofenceResult: com.example.feature.attendance.geofence.GeofenceEvaluationResult? = null,
    baseWageReference: BigDecimal? = null,
    bearerJwt: String? = null,
  ): Result<Pair<OvertimeExecutionRecord, OvertimeCalculationResult>> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val execRemote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "record_overtime_execution",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("request_id", requestId)
                .put("phase", "END")
                .put("attendance_record_id", attendanceRecordId)
                .put("break_minutes", breakMinutes),
          )
        }
      if (execRemote.isFailure) return@withLock Result.failure(execRemote.exceptionOrNull()!!)
      val calcRemote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "verify_calculate_overtime",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("request_id", requestId)
                .put("base_wage_reference", baseWageReference?.toPlainString()),
          )
        }
      if (calcRemote.isFailure) return@withLock Result.failure(calcRemote.exceptionOrNull()!!)
    }
    coreEngine
      .recordExecutionAndVerify(
        state = directoryState,
        actor = actor,
        requestId = requestId,
        actualStartEpochMs = actualStartEpochMs,
        actualEndEpochMs = actualEndEpochMs,
        breakMinutes = breakMinutes,
        normalShiftStartEpochMs = normalShiftStartEpochMs,
        normalShiftEndEpochMs = normalShiftEndEpochMs,
        attendanceRecordId = attendanceRecordId,
        geofenceResult = geofenceResult,
        baseWageReference = baseWageReference,
      )
      .map { (next, exec, calc) ->
        directoryState = next
        exec to calc
      }
  }
}
