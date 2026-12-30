package com.example.feature.attendance.selfie

import com.example.core.camera.SelfieImageValidator
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreDirectoryState
import com.example.feature.attendance.core.AttendanceCoreOperationOutcome
import com.example.feature.attendance.core.AttendanceShiftSnapshot
import com.example.feature.attendance.geofence.GeofenceCoreEngine
import com.example.feature.attendance.geofence.GeofenceDirectoryState
import com.example.feature.attendance.geofence.GeofenceEvaluationResult
import com.example.feature.attendance.geofence.LocationSnapshot
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * NEXHR PHASE 02C — SELFIE EVIDENCE, PRIVATE STORAGE & IDENTITY VERIFICATION ENGINE
 *
 * Security & privacy invariants:
 * - Strictly tenant-scoped private storage paths (`<tenantId>/<employeeId>/<YYYY-MM>/<uuid>.<ext>`).
 * - Rejects placeholder paths, non-JPEG/WebP magic bytes, oversized payloads, path traversal, and invalid SHA-256.
 * - Detects cross-record / cross-employee duplicate image hash reuse (anti-tampering).
 * - Never claims automated face matching or liveness succeeded unless explicitly configured & audited.
 * - Enforces atomic check-in linking: missing/failed selfie upload blocks check-in when policy requires selfie.
 * - Enforces RBAC + scope privacy: self, HR/Admin sensitive/review, scoped Supervisor/Manager team, restricted Payroll, exempt Owner without employee record.
 * - Preserves immutable audit trail and supports UU PDP retention / deletion lifecycle.
 */
class SelfieEvidenceEngine(
  private val geofenceEngine: GeofenceCoreEngine = GeofenceCoreEngine(),
  private val serverClockMs: () -> Long = { System.currentTimeMillis() },
) {

  fun defaultPolicyForTenant(tenantId: String): SelfiePolicy =
    SelfiePolicy(id = "selfie-pol-default-$tenantId", tenantId = tenantId)

  fun resolvePolicy(
    state: SelfieDirectoryState,
    tenantId: String,
    branchId: String? = null,
  ): SelfiePolicy {
    val active = state.policies.values.filter { it.tenantId == tenantId && it.isActive }
    if (branchId != null) {
      active.firstOrNull { it.branchId == branchId }?.let { return it }
    }
    return active.firstOrNull { it.branchId == null } ?: defaultPolicyForTenant(tenantId)
  }

  fun upsertPolicy(
    state: SelfieDirectoryState,
    actor: AttendanceActorContext,
    policy: SelfiePolicy,
  ): Result<SelfieDirectoryState> {
    if (!actor.isSessionValid || actor.role !in setOf(NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN, NexRole.HR_ADMIN, NexRole.HR_MANAGER)) {
      return Result.failure(SecurityException("Akses ditolak: izin kebijakan selfie diperlukan."))
    }
    if (policy.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    if (policy.identityMode == IdentityVerificationMode.FACE_MATCHING && !policy.isFaceMatchingConfigured) {
      return Result.failure(IllegalStateException("Pencocokan wajah otomatis belum dikonfigurasi dan memerlukan persetujuan legal serta uji akurasi."))
    }
    if (policy.identityMode == IdentityVerificationMode.LIVENESS_DETECTION && !policy.isLivenessConfigured) {
      return Result.failure(IllegalStateException("Deteksi liveness otomatis belum dikonfigurasi dan memerlukan persetujuan legal serta uji akurasi."))
    }
    if (policy.maxFileSizeBytes !in 65_536L..2_097_152L) {
      return Result.failure(IllegalArgumentException("Batas ukuran file harus antara 64 KB dan 2 MB."))
    }
    if (policy.retentionDays !in 30..1825) {
      return Result.failure(IllegalArgumentException("Masa retensi foto selfie harus antara 30 dan 1825 hari."))
    }
    if (policy.signedUrlTtlSeconds !in 30..300) {
      return Result.failure(IllegalArgumentException("Masa berlaku signed URL harus antara 30 dan 300 detik."))
    }
    // Enforce zero unrequested biometric template storage
    val safePolicy = policy.copy(biometricStorageEnabled = false)
    return Result.success(state.copy(policies = state.policies + (safePolicy.id to safePolicy)))
  }

  fun isSafeObjectPathForEmployee(
    objectPath: String,
    tenantId: String,
    employeeId: String,
  ): Boolean {
    if (objectPath.contains("..") || objectPath.startsWith("/") || objectPath.contains("\\")) return false
    val lower = objectPath.lowercase(Locale.US)
    if (!lower.endsWith(".jpg") && !lower.endsWith(".jpeg") && !lower.endsWith(".webp")) return false
    return objectPath.startsWith("$tenantId/$employeeId/")
  }

  fun canAccessEvidence(
    actor: AttendanceActorContext,
    record: SelfieEvidenceRecord,
    targetEmployeeBranchId: String? = null,
    targetEmployeeDepartmentId: String? = null,
  ): Boolean {
    if (!actor.isSessionValid || actor.tenantId != record.tenantId) return false
    // Self always allowed
    if (!actor.employeeId.isNullOrBlank() && actor.employeeId == record.employeeId) return true
    // HR Admin / HR Manager / Tenant Owner / Tenant Admin with tenant-wide sensitive/review permission
    if (actor.role in setOf(NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN, NexRole.HR_ADMIN, NexRole.HR_MANAGER)) {
      return true
    }
    // Supervisor / Department Manager / Branch Manager scoped strictly to matching branch or department
    if (actor.role in setOf(NexRole.SUPERVISOR, NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER)) {
      val sameBranch = !actor.branchId.isNullOrBlank() && actor.branchId == targetEmployeeBranchId
      val sameDept = actor.role != NexRole.BRANCH_MANAGER &&
        !actor.departmentId.isNullOrBlank() && actor.departmentId == targetEmployeeDepartmentId
      return sameBranch || sameDept
    }
    // Payroll & Finance and regular Employees cannot browse other employees' selfie photos
    return false
  }

  fun canReviewEvidence(actor: AttendanceActorContext): Boolean =
    actor.isSessionValid && actor.role in setOf(NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN, NexRole.HR_ADMIN, NexRole.HR_MANAGER)

  fun canDeleteEvidence(actor: AttendanceActorContext): Boolean =
    actor.isSessionValid && actor.role in setOf(NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN, NexRole.HR_ADMIN)

  fun authorizeUpload(
    state: SelfieDirectoryState,
    actor: AttendanceActorContext,
    idempotencyKey: String,
    eventType: String,
    mimeType: String,
    fileSizeBytes: Long,
    sha256Hex: String,
    widthPx: Int,
    heightPx: Int,
    rotationDegrees: Int = 0,
    consentAccepted: Boolean,
    consentVersion: String = "uupdp-selfie-v1",
    clientCapturedAtEpochMs: Long? = null,
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<SelfieDirectoryState, SelfieUploadAuthorization>> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    val empId = actor.employeeId?.takeIf { it.isNotBlank() }
      ?: return Result.failure(IllegalStateException("Akun ini tidak memiliki identitas karyawan aktif untuk absensi selfie."))
    if (idempotencyKey.isBlank()) return Result.failure(IllegalArgumentException("idempotency_key wajib diisi."))
    if (eventType != "CHECK_IN" && eventType != "CHECK_OUT") {
      return Result.failure(IllegalArgumentException("Tipe peristiwa selfie tidak valid."))
    }

    // Scoped idempotent replay
    val existing = state.evidence.values.firstOrNull {
      it.tenantId == actor.tenantId && it.idempotencyKey == idempotencyKey && it.employeeId == empId
    }
    if (existing != null) {
      return Result.success(
        state to SelfieUploadAuthorization(
          evidenceId = existing.id,
          storageBucket = existing.storageBucket,
          storageObjectPath = existing.storageObjectPath,
          maxFileSizeBytes = resolvePolicy(state, actor.tenantId, actor.branchId).maxFileSizeBytes,
          expiresInSeconds = 120,
          requiresManualReview = existing.verificationStatus == SelfieVerificationStatus.PENDING_MANUAL_REVIEW,
        )
      )
    }

    val policy = resolvePolicy(state, actor.tenantId, actor.branchId)
    val normMime = mimeType.lowercase(Locale.US)
    if (normMime !in policy.allowedMimeTypes) {
      return Result.failure(IllegalArgumentException("Tipe file tidak diizinkan (hanya image/jpeg atau image/webp)."))
    }
    if (fileSizeBytes < SelfiePolicy.MIN_SELFIE_BYTES || fileSizeBytes > policy.maxFileSizeBytes) {
      return Result.failure(IllegalArgumentException("Ukuran file selfie harus antara ${SelfiePolicy.MIN_SELFIE_BYTES} dan ${policy.maxFileSizeBytes} byte."))
    }
    val normHash = sha256Hex.lowercase(Locale.US)
    if (!Regex("^[0-9a-f]{64}$").matches(normHash)) {
      return Result.failure(IllegalArgumentException("Digest SHA-256 tidak valid."))
    }
    if (policy.requireConsentNotice && !consentAccepted) {
      return Result.failure(IllegalStateException("Persetujuan pemberitahuan privasi pengambilan selfie wajib dikonfirmasi."))
    }

    // Anti-tampering: reject reusing an already uploaded/linked photo hash under a different transaction
    val duplicate = state.evidence.values.any {
      it.tenantId == actor.tenantId &&
        it.sha256Hex == normHash &&
        it.evidenceStatus in setOf(SelfieEvidenceStatus.UPLOADED, SelfieEvidenceStatus.LINKED) &&
        it.idempotencyKey != idempotencyKey
    }
    if (duplicate) {
      appendAudit(state, actor.tenantId, "", actor.authUserId, "AUTHORIZE_UPLOAD", "CONFLICT", "Duplikasi hash SHA-256 terdeteksi", serverNowEpochMs)
      return Result.failure(IllegalStateException("Foto selfie yang sama sudah pernah digunakan pada transaksi absensi lain."))
    }

    val ext = if (normMime == "image/webp") "webp" else "jpg"
    val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta")).apply { timeInMillis = serverNowEpochMs }
    val ym = String.format(Locale.US, "%04d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
    val objectPath = "${actor.tenantId}/$empId/$ym/${UUID.randomUUID()}.$ext"
    val evId = "selfie-${UUID.randomUUID()}"

    val verificationStatus =
      when (policy.identityMode) {
        IdentityVerificationMode.CAPTURE_ONLY -> SelfieVerificationStatus.CAPTURE_ONLY
        IdentityVerificationMode.MANUAL_VISUAL_REVIEW -> SelfieVerificationStatus.PENDING_MANUAL_REVIEW
        IdentityVerificationMode.FACE_MATCHING ->
          if (policy.isFaceMatchingConfigured) SelfieVerificationStatus.PENDING_MANUAL_REVIEW
          else SelfieVerificationStatus.FACE_MATCH_UNCONFIGURED
        IdentityVerificationMode.LIVENESS_DETECTION ->
          if (policy.isLivenessConfigured) SelfieVerificationStatus.PENDING_MANUAL_REVIEW
          else SelfieVerificationStatus.LIVENESS_UNCONFIGURED
      }

    val retentionUntil = serverNowEpochMs + policy.retentionDays.toLong() * 86_400_000L
    val record =
      SelfieEvidenceRecord(
        id = evId,
        tenantId = actor.tenantId,
        employeeId = empId,
        idempotencyKey = idempotencyKey,
        eventType = eventType,
        storageBucket = SelfiePolicy.SELFIE_BUCKET_NAME,
        storageObjectPath = objectPath,
        sha256Hex = normHash,
        mimeType = normMime,
        fileSizeBytes = fileSizeBytes,
        widthPx = widthPx.coerceAtLeast(0),
        heightPx = heightPx.coerceAtLeast(0),
        rotationDegrees = if (rotationDegrees in setOf(0, 90, 180, 270)) rotationDegrees else 0,
        clientCapturedAtEpochMs = clientCapturedAtEpochMs,
        evidenceStatus = SelfieEvidenceStatus.UPLOAD_AUTHORIZED,
        verificationStatus = verificationStatus,
        identityMode = policy.identityMode,
        consentVersion = consentVersion.ifBlank { policy.consentVersion },
        consentAcceptedAtEpochMs = if (consentAccepted) serverNowEpochMs else null,
        retentionUntilEpochMs = retentionUntil,
        actorUserId = actor.authUserId,
        createdAtEpochMs = serverNowEpochMs,
      )

    val nextState =
      appendAudit(
        state = state.copy(evidence = state.evidence + (evId to record)),
        tenantId = actor.tenantId,
        evidenceId = evId,
        actorUserId = actor.authUserId,
        action = "AUTHORIZE_UPLOAD",
        outcome = "SUCCESS",
        reason = "Path storage privat diterbitkan",
        nowMs = serverNowEpochMs,
      )
    return Result.success(
      nextState to SelfieUploadAuthorization(
        evidenceId = evId,
        storageBucket = SelfiePolicy.SELFIE_BUCKET_NAME,
        storageObjectPath = objectPath,
        maxFileSizeBytes = policy.maxFileSizeBytes,
        expiresInSeconds = 120,
        requiresManualReview = verificationStatus == SelfieVerificationStatus.PENDING_MANUAL_REVIEW,
      )
    )
  }

  /**
   * Simulates server-side private Storage object receipt + strict binary integrity verification.
   */
  fun uploadAndConfirmObject(
    state: SelfieDirectoryState,
    actor: AttendanceActorContext,
    evidenceId: String,
    idempotencyKey: String,
    storageObjectPath: String,
    rawBytes: ByteArray,
    attendanceRecordId: String? = null,
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<SelfieDirectoryState, SelfieEvidenceRecord>> {
    if (!actor.isSessionValid) return Result.failure(SecurityException("Sesi berakhir."))
    val ev = state.evidence[evidenceId]
      ?: return Result.failure(IllegalArgumentException("Metadata bukti selfie tidak ditemukan."))
    if (ev.tenantId != actor.tenantId || ev.employeeId != actor.employeeId || ev.idempotencyKey != idempotencyKey) {
      return Result.failure(SecurityException("Kepemilikan bukti selfie tidak valid atau akses lintas-tenant ditolak."))
    }
    if (!isSafeObjectPathForEmployee(storageObjectPath, actor.tenantId, ev.employeeId) ||
      storageObjectPath != ev.storageObjectPath
    ) {
      return Result.failure(SecurityException("Path objek storage tidak sesuai dengan otorisasi server."))
    }
    val policy = resolvePolicy(state, actor.tenantId, actor.branchId)
    if (!SelfieImageValidator.isValidImagePayload(rawBytes, ev.mimeType, policy.maxFileSizeBytes)) {
      return Result.failure(IllegalArgumentException("Isi file bukan gambar ${ev.mimeType} yang valid atau melebihi batas ukuran."))
    }
    val actualHash = SelfieImageValidator.sha256Hex(rawBytes)
    if (actualHash != ev.sha256Hex || rawBytes.size.toLong() != ev.fileSizeBytes) {
      return Result.failure(IllegalStateException("Integritas file tidak cocok: hash SHA-256 atau ukuran berubah."))
    }

    val nextStatus = if (attendanceRecordId != null) SelfieEvidenceStatus.LINKED else SelfieEvidenceStatus.UPLOADED
    val updated =
      ev.copy(
        attendanceRecordId = attendanceRecordId ?: ev.attendanceRecordId,
        uploadedAtEpochMs = ev.uploadedAtEpochMs ?: serverNowEpochMs,
        serverVerifiedAtEpochMs = serverNowEpochMs,
        evidenceStatus = nextStatus,
      )
    val nextState =
      appendAudit(
        state = state.copy(
          evidence = state.evidence + (ev.id to updated),
          storageObjects = state.storageObjects + (storageObjectPath to rawBytes.copyOf()),
        ),
        tenantId = actor.tenantId,
        evidenceId = ev.id,
        actorUserId = actor.authUserId,
        action = "CONFIRM_UPLOAD",
        outcome = "SUCCESS",
        reason = "Bukti selfie terverifikasi ($nextStatus)",
        nowMs = serverNowEpochMs,
      )
    return Result.success(nextState to updated)
  }

  /**
   * Atomic Phase 02A + 02B + 02C Check-In:
   * Blocks check-in whenever company policy requires a selfie and verified private-storage evidence is missing.
   */
  fun checkInWithSelfieAndLocation(
    selfieState: SelfieDirectoryState,
    geofenceState: GeofenceDirectoryState,
    attendanceState: AttendanceCoreDirectoryState,
    actor: AttendanceActorContext,
    assignedShift: AttendanceShiftSnapshot?,
    idempotencyKey: String,
    locationSnapshot: LocationSnapshot,
    selfieEvidenceId: String?,
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Triple<SelfieDirectoryState, Pair<GeofenceDirectoryState, AttendanceCoreOperationOutcome>, GeofenceEvaluationResult>> {
    val policy = resolvePolicy(selfieState, actor.tenantId, actor.branchId)
    val verifiedEvidence =
      if (policy.requireSelfieForCheckIn) {
        if (selfieEvidenceId.isNullOrBlank()) {
          return Result.failure(IllegalStateException("Kebijakan perusahaan mewajibkan bukti selfie yang telah terunggah."))
        }
        val ev = selfieState.evidence[selfieEvidenceId]
          ?: return Result.failure(IllegalStateException("Bukti selfie tidak ditemukan."))
        if (ev.tenantId != actor.tenantId || ev.employeeId != actor.employeeId) {
          return Result.failure(SecurityException("Bukti selfie milik karyawan atau tenant lain."))
        }
        if (ev.evidenceStatus !in setOf(SelfieEvidenceStatus.UPLOADED, SelfieEvidenceStatus.LINKED) ||
          !selfieState.storageObjects.containsKey(ev.storageObjectPath)
        ) {
          return Result.failure(IllegalStateException("Bukti selfie belum tersedia di private storage."))
        }
        ev
      } else {
        selfieEvidenceId?.let { id -> selfieState.evidence[id] }
      }

    val (nextGeo, attOutcome, geoEval) =
      geofenceEngine.checkInWithLocation(
        geofenceState = geofenceState,
        attendanceState = attendanceState,
        actor = actor,
        assignedShift = assignedShift,
        idempotencyKey = idempotencyKey,
        snapshot = locationSnapshot,
        serverNowEpochMs = serverNowEpochMs,
      ).getOrElse { return Result.failure(it) }

    val nextSelfie =
      if (verifiedEvidence != null) {
        val linked = verifiedEvidence.copy(
          attendanceRecordId = attOutcome.record.recordId,
          evidenceStatus = SelfieEvidenceStatus.LINKED,
          serverVerifiedAtEpochMs = verifiedEvidence.serverVerifiedAtEpochMs ?: serverNowEpochMs,
        )
        appendAudit(
          state = selfieState.copy(evidence = selfieState.evidence + (linked.id to linked)),
          tenantId = actor.tenantId,
          evidenceId = linked.id,
          actorUserId = actor.authUserId,
          action = "LINK_ATTENDANCE",
          outcome = "SUCCESS",
          reason = "Terkait transaksi absensi ${attOutcome.record.recordId}",
          nowMs = serverNowEpochMs,
        )
      } else {
        selfieState
      }

    return Result.success(Triple(nextSelfie, nextGeo to attOutcome, geoEval))
  }

  fun requestSignedUrlAccess(
    state: SelfieDirectoryState,
    actor: AttendanceActorContext,
    evidenceId: String,
    requestedTtlSeconds: Int = 120,
    targetEmployeeBranchId: String? = null,
    targetEmployeeDepartmentId: String? = null,
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<SelfieDirectoryState, SelfieSignedAccess>> {
    val ev = state.evidence[evidenceId]
      ?: return Result.failure(IllegalArgumentException("Bukti selfie tidak ditemukan."))
    if (ev.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    if (ev.evidenceStatus == SelfieEvidenceStatus.DELETED) {
      return Result.failure(IllegalStateException("Bukti selfie telah dihapus sesuai kebijakan retensi/privasi."))
    }
    if (!canAccessEvidence(actor, ev, targetEmployeeBranchId, targetEmployeeDepartmentId)) {
      return Result.failure(SecurityException("Akses ditolak: Anda tidak berwenang melihat bukti selfie ini."))
    }
    val ttl = requestedTtlSeconds.coerceIn(30, 300)
    val access = SelfieSignedAccess(
      evidenceId = ev.id,
      storageBucket = ev.storageBucket,
      storageObjectPath = ev.storageObjectPath,
      ttlSeconds = ttl,
      signedUrl = null, // Signed URL minted exclusively by Supabase Edge Function in live mode
      verificationStatus = ev.verificationStatus,
    )
    val nextState = appendAudit(
      state, actor.tenantId, ev.id, actor.authUserId, "REQUEST_SIGNED_URL", "SUCCESS", "Akses baca privat (${ttl}d)", serverNowEpochMs
    )
    return Result.success(nextState to access)
  }

  fun reviewEvidence(
    state: SelfieDirectoryState,
    actor: AttendanceActorContext,
    evidenceId: String,
    decision: SelfieVerificationStatus,
    note: String = "",
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<Pair<SelfieDirectoryState, SelfieEvidenceRecord>> {
    if (!canReviewEvidence(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin tinjauan visual selfie diperlukan."))
    }
    if (decision != SelfieVerificationStatus.VERIFIED_MANUAL && decision != SelfieVerificationStatus.REJECTED_MANUAL) {
      return Result.failure(IllegalArgumentException("Keputusan tinjauan harus VERIFIED_MANUAL atau REJECTED_MANUAL."))
    }
    val ev = state.evidence[evidenceId]
      ?: return Result.failure(IllegalArgumentException("Bukti selfie tidak ditemukan."))
    if (ev.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    if (ev.verificationStatus != SelfieVerificationStatus.PENDING_MANUAL_REVIEW) {
      return Result.failure(IllegalStateException("Hanya bukti berstatus PENDING_MANUAL_REVIEW yang dapat ditinjau."))
    }
    val updated = ev.copy(
      verificationStatus = decision,
      reviewedByUserId = actor.authUserId,
      reviewedAtEpochMs = serverNowEpochMs,
      reviewNote = note.trim().takeIf { it.isNotEmpty() },
    )
    val nextState = appendAudit(
      state.copy(evidence = state.evidence + (ev.id to updated)),
      actor.tenantId, ev.id, actor.authUserId, "MANUAL_REVIEW", "SUCCESS", "Keputusan: $decision", serverNowEpochMs
    )
    return Result.success(nextState to updated)
  }

  fun deleteEvidence(
    state: SelfieDirectoryState,
    actor: AttendanceActorContext,
    evidenceId: String,
    reason: String = "RETENTION_POLICY",
    serverNowEpochMs: Long = serverClockMs(),
  ): Result<SelfieDirectoryState> {
    if (!canDeleteEvidence(actor)) {
      return Result.failure(SecurityException("Akses ditolak: izin penghapusan bukti selfie diperlukan."))
    }
    val ev = state.evidence[evidenceId]
      ?: return Result.failure(IllegalArgumentException("Bukti selfie tidak ditemukan."))
    if (ev.tenantId != actor.tenantId) {
      return Result.failure(SecurityException("Akses lintas-tenant ditolak."))
    }
    val updated = ev.copy(
      evidenceStatus = SelfieEvidenceStatus.DELETED,
      deletedByUserId = actor.authUserId,
      deletedAtEpochMs = serverNowEpochMs,
      deletionReason = reason.trim().ifEmpty { "RETENTION_POLICY" },
    )
    return Result.success(
      appendAudit(
        state = state.copy(
          evidence = state.evidence + (ev.id to updated),
          storageObjects = state.storageObjects - ev.storageObjectPath,
        ),
        tenantId = actor.tenantId,
        evidenceId = ev.id,
        actorUserId = actor.authUserId,
        action = "DELETE_EVIDENCE",
        outcome = "SUCCESS",
        reason = updated.deletionReason ?: "RETENTION_POLICY",
        nowMs = serverNowEpochMs,
      )
    )
  }

  /**
   * Flags orphaned authorized/uploaded objects older than [maxOrphanAgeMs] that were never linked to an attendance record.
   */
  fun markOrphanedObjects(
    state: SelfieDirectoryState,
    maxOrphanAgeMs: Long = 30L * 60L * 1000L,
    serverNowEpochMs: Long = serverClockMs(),
  ): SelfieDirectoryState {
    val cutoff = serverNowEpochMs - maxOrphanAgeMs
    val updated = state.evidence.mapValues { (_, ev) ->
      if (ev.attendanceRecordId == null &&
        ev.evidenceStatus in setOf(SelfieEvidenceStatus.UPLOAD_AUTHORIZED, SelfieEvidenceStatus.UPLOADED) &&
        ev.createdAtEpochMs < cutoff
      ) {
        ev.copy(evidenceStatus = SelfieEvidenceStatus.ORPHANED_CLEANUP_PENDING)
      } else {
        ev
      }
    }
    return state.copy(evidence = updated)
  }

  private fun appendAudit(
    state: SelfieDirectoryState,
    tenantId: String,
    evidenceId: String,
    actorUserId: String,
    action: String,
    outcome: String,
    reason: String,
    nowMs: Long,
  ): SelfieDirectoryState =
    state.copy(
      auditLogs = listOf(
        SelfieAuditEntry(
          id = "saud-${UUID.randomUUID()}",
          tenantId = tenantId,
          evidenceId = evidenceId,
          actorUserId = actorUserId,
          action = action,
          outcome = outcome,
          reason = reason,
          serverRecordedAtEpochMs = nowMs,
        )
      ) + state.auditLogs
    )
}
