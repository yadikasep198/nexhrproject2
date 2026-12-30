package com.example.feature.attendance.selfie

import com.example.core.auth.AuthBackendMode
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * NEXHR PHASE 02C — SELFIE EVIDENCE & PRIVATE STORAGE REPOSITORY
 *
 * Security invariants:
 * - Never sends `service_role`, `is_face_matched`, `liveness_passed`, or arbitrary storage paths.
 * - Uses short-lived signed URLs issued exclusively by `nexhr-attendance-gateway`.
 * - Reports `BLOCKED_NOT_CONFIGURED` honestly when live Supabase credentials are absent.
 */
class NexSelfieEvidenceRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val engine: SelfieEvidenceEngine = SelfieEvidenceEngine(),
  private val remoteDataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(configProvider),
) {
  private val txMutex = Mutex()
  private var state = SelfieDirectoryState()

  val mode: AuthBackendMode
    get() =
      if (configProvider().isConfigured) AuthBackendMode.LIVE_SUPABASE
      else AuthBackendMode.BLOCKED_NOT_CONFIGURED

  fun snapshotState(): SelfieDirectoryState = state

  suspend fun authorizeUpload(
    actor: AttendanceActorContext,
    idempotencyKey: String,
    eventType: String,
    captured: CapturedSelfieResult,
    consentAccepted: Boolean,
    consentVersion: String = "uupdp-selfie-v1",
    bearerJwt: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<SelfieUploadAuthorization> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "authorize_selfie_upload",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("idempotency_key", idempotencyKey)
                .put("event_type", eventType)
                .put("mime_type", captured.mimeType)
                .put("file_size_bytes", captured.fileSizeBytes)
                .put("sha256_hex", captured.sha256Hex)
                .put("width_px", captured.widthPx)
                .put("height_px", captured.heightPx)
                .put("rotation_degrees", captured.rotationDegrees)
                .put("consent_accepted", consentAccepted)
                .put("consent_version", consentVersion),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
      val json = remote.getOrThrow()
      val auth = SelfieUploadAuthorization(
        evidenceId = json.optString("evidence_id"),
        storageBucket = json.optString("storage_bucket", SelfiePolicy.SELFIE_BUCKET_NAME),
        storageObjectPath = json.optString("storage_object_path"),
        maxFileSizeBytes = json.optLong("max_file_size_bytes", SelfiePolicy.DEFAULT_MAX_SELFIE_BYTES),
        expiresInSeconds = json.optInt("expires_in_seconds", 120),
        signedUploadUrl = json.optString("signed_upload_url").takeIf { it.isNotBlank() },
        requiresManualReview = json.optString("verification_status") == "PENDING_MANUAL_REVIEW",
      )
      return@withLock Result.success(auth)
    }

    engine.authorizeUpload(
      state = state,
      actor = actor,
      idempotencyKey = idempotencyKey,
      eventType = eventType,
      mimeType = captured.mimeType,
      fileSizeBytes = captured.fileSizeBytes,
      sha256Hex = captured.sha256Hex,
      widthPx = captured.widthPx,
      heightPx = captured.heightPx,
      rotationDegrees = captured.rotationDegrees,
      consentAccepted = consentAccepted,
      consentVersion = consentVersion,
      clientCapturedAtEpochMs = captured.capturedAtEpochMs,
      serverNowEpochMs = serverNowEpochMs,
    ).map { (next, auth) ->
      state = next
      auth
    }
  }

  suspend fun confirmUpload(
    actor: AttendanceActorContext,
    evidenceId: String,
    idempotencyKey: String,
    storageObjectPath: String,
    rawBytes: ByteArray,
    attendanceRecordId: String? = null,
    bearerJwt: String? = null,
    serverNowEpochMs: Long = System.currentTimeMillis(),
  ): Result<SelfieEvidenceRecord> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "confirm_selfie_upload",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("evidence_id", evidenceId)
                .put("idempotency_key", idempotencyKey)
                .put("attendance_record_id", attendanceRecordId)
                .put("storage_object_path", storageObjectPath)
                .put("file_size_bytes", rawBytes.size),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.uploadAndConfirmObject(
      state = state,
      actor = actor,
      evidenceId = evidenceId,
      idempotencyKey = idempotencyKey,
      storageObjectPath = storageObjectPath,
      rawBytes = rawBytes,
      attendanceRecordId = attendanceRecordId,
      serverNowEpochMs = serverNowEpochMs,
    ).map { (next, rec) ->
      state = next
      rec
    }
  }

  suspend fun requestSignedReadUrl(
    actor: AttendanceActorContext,
    evidenceId: String,
    ttlSeconds: Int = 120,
    bearerJwt: String? = null,
  ): Result<SelfieSignedAccess> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "get_selfie_signed_url",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("evidence_id", evidenceId)
                .put("ttl_seconds", ttlSeconds.coerceIn(30, 300)),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
      val json = remote.getOrThrow()
      return@withLock Result.success(
        SelfieSignedAccess(
          evidenceId = json.optString("evidence_id", evidenceId),
          storageBucket = json.optString("storage_bucket", SelfiePolicy.SELFIE_BUCKET_NAME),
          storageObjectPath = json.optString("storage_object_path"),
          ttlSeconds = json.optInt("ttl_seconds", 120),
          signedUrl = json.optString("signed_url").takeIf { it.isNotBlank() },
          verificationStatus = runCatching {
            SelfieVerificationStatus.valueOf(json.optString("verification_status"))
          }.getOrDefault(SelfieVerificationStatus.PENDING_MANUAL_REVIEW),
        )
      )
    }
    engine.requestSignedUrlAccess(state, actor, evidenceId, ttlSeconds).map { (next, access) ->
      state = next
      access
    }
  }

  suspend fun reviewEvidence(
    actor: AttendanceActorContext,
    evidenceId: String,
    decision: SelfieVerificationStatus,
    note: String = "",
    bearerJwt: String? = null,
  ): Result<SelfieEvidenceRecord> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "review_selfie_evidence",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("evidence_id", evidenceId)
                .put("decision", decision.name)
                .put("note", note),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.reviewEvidence(state, actor, evidenceId, decision, note).map { (next, updated) ->
      state = next
      updated
    }
  }

  suspend fun deleteEvidence(
    actor: AttendanceActorContext,
    evidenceId: String,
    reason: String = "RETENTION_POLICY",
    bearerJwt: String? = null,
  ): Result<Unit> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "delete_selfie_evidence",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("evidence_id", evidenceId)
                .put("reason", reason),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.deleteEvidence(state, actor, evidenceId, reason).map { next ->
      state = next
    }
  }

  suspend fun upsertPolicy(
    actor: AttendanceActorContext,
    policy: SelfiePolicy,
    bearerJwt: String? = null,
  ): Result<Unit> = txMutex.withLock {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "upsert_selfie_policy",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("policy_id", policy.id.takeIf { it.isNotBlank() })
                .put("branch_id", policy.branchId)
                .put("require_selfie_for_check_in", policy.requireSelfieForCheckIn)
                .put("require_selfie_for_check_out", policy.requireSelfieForCheckOut)
                .put("identity_mode", policy.identityMode.name)
                .put("max_file_size_bytes", policy.maxFileSizeBytes)
                .put("retention_days", policy.retentionDays)
                .put("signed_url_ttl_seconds", policy.signedUrlTtlSeconds)
                .put("require_consent_notice", policy.requireConsentNotice)
                .put("consent_version", policy.consentVersion)
                .put("is_active", policy.isActive),
          )
        }
      if (remote.isFailure) return@withLock Result.failure(remote.exceptionOrNull()!!)
    }
    engine.upsertPolicy(state, actor, policy).map { next ->
      state = next
    }
  }

  suspend fun listEvidence(
    actor: AttendanceActorContext,
    targetEmployeeId: String,
    limit: Int = 30,
    bearerJwt: String? = null,
  ): Result<List<SelfieEvidenceRecord>> {
    if (configProvider().isConfigured && !bearerJwt.isNullOrBlank()) {
      val remote =
        runCatching {
          remoteDataSource.callAction(
            bearerJwt = bearerJwt,
            action = "list_selfie_evidence",
            tenantId = actor.tenantId,
            extra =
              JSONObject()
                .put("employee_id", targetEmployeeId)
                .put("limit", limit),
          )
        }
      if (remote.isFailure) return Result.failure(remote.exceptionOrNull()!!)
    }
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    return Result.success(
      state.evidence.values
        .filter { it.tenantId == actor.tenantId && it.employeeId == targetEmployeeId }
        .filter { engine.canAccessEvidence(actor, it) }
        .sortedByDescending { it.createdAtEpochMs }
        .take(limit.coerceIn(1, 100))
    )
  }
}
