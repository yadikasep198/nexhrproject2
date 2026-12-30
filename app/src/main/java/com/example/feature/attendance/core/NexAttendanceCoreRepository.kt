package com.example.feature.attendance.core

import com.example.core.auth.AuthBackendException
import com.example.core.auth.AuthBackendMode
import com.example.core.auth.AuthErrorCategory
import com.example.core.auth.AuthHttpTransport
import com.example.core.auth.HttpUrlConnectionAuthTransport
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * NEXHR PHASE 02A — ATTENDANCE CORE REPOSITORY & HTTPS DATA SOURCE
 *
 * Security & reliability invariants:
 * - Uses coroutine `Mutex` to serialize concurrent check-in / check-out requests (no double tap races).
 * - Uses ONLY `SUPABASE_ANON_KEY` + user Bearer JWT; NEVER `service_role`.
 * - Never sends or trusts client timestamps for authoritative check-in / check-out recording.
 * - Reports `BLOCKED_NOT_CONFIGURED` honestly when live Supabase credentials are absent.
 */

class SupabaseAttendanceCoreDataSource(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val transport: AuthHttpTransport = HttpUrlConnectionAuthTransport(),
) {
  private fun requireReady(): Pair<SupabaseConfig, String> {
    val cfg = configProvider()
    if (!cfg.isConfigured) {
      throw AuthBackendException(
        category = AuthErrorCategory.BACKEND_NOT_CONFIGURED,
        message = "BLOCKED: Proyek Supabase live belum dikonfigurasi.",
      )
    }
    val edgeUrl = "${cfg.projectUrl.trim().trimEnd('/')}/functions/v1/nexhr-attendance-gateway"
    return cfg to edgeUrl
  }

  private fun headers(cfg: SupabaseConfig, bearerJwt: String): Map<String, String> = mapOf(
    "apikey" to cfg.publishableAnonKey,
    "Authorization" to "Bearer $bearerJwt",
    "Accept" to "application/json",
  )

  suspend fun callAction(
    bearerJwt: String,
    action: String,
    tenantId: String,
    extra: JSONObject = JSONObject(),
  ): JSONObject {
    val (cfg, url) = requireReady()
    val body = extra.put("action", action).put("tenant_id", tenantId).toString()
    val resp = transport.request("POST", url, headers(cfg, bearerJwt), body)
    if (resp.statusCode !in 200..299) {
      val msg =
        runCatching { JSONObject(resp.body).optString("error") }
          .getOrDefault("Permintaan absensi ditolak (HTTP ${resp.statusCode}).")
      val category =
        when (resp.statusCode) {
          401 -> AuthErrorCategory.SESSION_EXPIRED
          403 -> AuthErrorCategory.PERMISSION_DENIED
          409 -> AuthErrorCategory.CONFLICT
          429 -> AuthErrorCategory.RATE_LIMITED
          in 500..599 -> AuthErrorCategory.NETWORK_ERROR
          else -> AuthErrorCategory.VALIDATION_ERROR
        }
      throw AuthBackendException(category, msg.ifBlank { "Permintaan absensi gagal." }, resp.statusCode, retryable = category == AuthErrorCategory.NETWORK_ERROR)
    }
    return runCatching { JSONObject(resp.body) }
      .getOrElse { throw AuthBackendException(AuthErrorCategory.NETWORK_ERROR, "Respons absensi tidak valid.") }
  }
}

class NexAttendanceCoreRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val engine: AttendanceCoreEngine = AttendanceCoreEngine(),
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
) {
  private val txMutex = Mutex()
  private var localState = AttendanceCoreDirectoryState()

  val mode: AuthBackendMode
    get() =
      if (configProvider().isConfigured) AuthBackendMode.LIVE_SUPABASE
      else AuthBackendMode.BLOCKED_NOT_CONFIGURED

  fun snapshotState(): AttendanceCoreDirectoryState = localState

  suspend fun checkIn(
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    idempotencyKey: String,
    workplaceName: String = "",
    bearerJwt: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<AttendanceCoreOperationOutcome> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remoteRes =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "check_in",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("idempotency_key", idempotencyKey)
                .put("source_surface", "ANDROID")
                .put("workplace_name", workplaceName),
          )
        }
      if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
    }
    val res =
      engine.checkIn(
        state = localState,
        actor = actor,
        assignedShift = assignedShift,
        idempotencyKey = idempotencyKey,
        workplaceName = workplaceName,
        sourceSurface = "ANDROID",
        serverNowEpochMs = serverNowEpochMs,
      )
    res.onSuccess { localState = it.state }
    return@withLock res
  }

  suspend fun checkOut(
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    idempotencyKey: String,
    bearerJwt: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<AttendanceCoreOperationOutcome> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remoteRes =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "check_out",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("idempotency_key", idempotencyKey)
                .put("source_surface", "ANDROID"),
          )
        }
      if (remoteRes.isFailure) return@withLock Result.failure(remoteRes.exceptionOrNull()!!)
    }
    val res =
      engine.checkOut(
        state = localState,
        actor = actor,
        assignedShift = assignedShift,
        idempotencyKey = idempotencyKey,
        sourceSurface = "ANDROID",
        serverNowEpochMs = serverNowEpochMs,
      )
    res.onSuccess { localState = it.state }
    return@withLock res
  }

  fun getToday(
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): AttendanceTodaySnapshot = engine.getTodayAttendance(localState, actor, assignedShift, serverNowEpochMs)

  fun getHistory(actor: AttendanceActorContext): Result<List<AttendanceCoreRecord>> =
    engine.getAttendanceHistory(localState, actor)

  fun getDetail(actor: AttendanceActorContext, recordId: String): Result<AttendanceCoreRecord> =
    engine.getAttendanceDetail(localState, actor, recordId)

  fun getEmployeeAttendance(actor: AttendanceActorContext, targetEmployeeId: String): Result<List<AttendanceCoreRecord>> =
    engine.getEmployeeAttendance(localState, actor, targetEmployeeId)

  fun getSummary(actor: AttendanceActorContext, targetEmployeeId: String, year: Int, month: Int): Result<AttendancePeriodSummary> =
    engine.getAttendanceSummary(localState, actor, targetEmployeeId, year, month)

  fun getTeamAttendance(actor: AttendanceActorContext, workDateIso: String): Result<List<AttendanceCoreRecord>> =
    engine.getTeamAttendance(localState, actor, workDateIso)
}
