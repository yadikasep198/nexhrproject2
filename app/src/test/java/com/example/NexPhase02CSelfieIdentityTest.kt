package com.example

import android.media.ExifInterface
import com.example.core.auth.AuthBackendMode
import com.example.core.camera.SelfieImageValidator
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreDirectoryState
import com.example.feature.attendance.core.AttendanceShiftSnapshot
import com.example.feature.attendance.geofence.GeofenceCoreEngine
import com.example.feature.attendance.geofence.GeofenceDirectoryState
import com.example.feature.attendance.geofence.LocationAcquisitionState
import com.example.feature.attendance.geofence.LocationSnapshot
import com.example.feature.attendance.geofence.WorkLocation
import com.example.feature.attendance.selfie.CapturedSelfieResult
import com.example.feature.attendance.selfie.IdentityVerificationMode
import com.example.feature.attendance.selfie.NexSelfieEvidenceRepository
import com.example.feature.attendance.selfie.SelfieDirectoryState
import com.example.feature.attendance.selfie.SelfieEvidenceEngine
import com.example.feature.attendance.selfie.SelfieEvidenceStatus
import com.example.feature.attendance.selfie.SelfiePolicy
import com.example.feature.attendance.selfie.SelfieVerificationStatus
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexPhase02CSelfieIdentityTest {

  @get:Rule val tempDir = TemporaryFolder()

  private val tenantA = "tenant-nusa-001"
  private val tenantB = "tenant-other-002"
  private val baseTimeMs = 1_767_000_000_000L

  private fun makeJpegBytes(size: Int = 2048, seed: Byte = 0x11): ByteArray {
    val bytes = ByteArray(size) { ((it + seed.toInt()) and 0x7F).toByte() }
    bytes[0] = 0xFF.toByte()
    bytes[1] = 0xD8.toByte()
    bytes[2] = 0xFF.toByte()
    bytes[3] = 0xE0.toByte()
    bytes[size - 2] = 0xFF.toByte()
    bytes[size - 1] = 0xD9.toByte()
    return bytes
  }

  private fun makeWebpBytes(size: Int = 2048): ByteArray {
    val bytes = ByteArray(size) { (it and 0x3F).toByte() }
    bytes[0] = 'R'.code.toByte()
    bytes[1] = 'I'.code.toByte()
    bytes[2] = 'F'.code.toByte()
    bytes[3] = 'F'.code.toByte()
    bytes[8] = 'W'.code.toByte()
    bytes[9] = 'E'.code.toByte()
    bytes[10] = 'B'.code.toByte()
    bytes[11] = 'P'.code.toByte()
    return bytes
  }

  private fun employeeActor(
    id: String = "emp-001",
    tenantId: String = tenantA,
    branchId: String? = "br-jkt",
    deptId: String? = "dept-eng",
    role: NexRole = NexRole.EMPLOYEE,
  ) =
    AttendanceActorContext(
      authUserId = "auth-$id",
      tenantId = tenantId,
      companyName = if (tenantId == tenantA) "PT Nusa Manufaktur Indonesia" else "PT Lain",
      role = role,
      fullName = "Karyawan $id",
      employeeId = id,
      employeeNumber = "EMP-$id",
      branchId = branchId,
      departmentId = deptId,
      isSessionValid = true,
    )

  private fun ownerWithoutEmployee(tenantId: String = tenantA) =
    AttendanceActorContext(
      authUserId = "auth-owner-01",
      tenantId = tenantId,
      companyName = "PT Nusa Manufaktur Indonesia",
      role = NexRole.TENANT_OWNER,
      fullName = "Owner Tenant",
      employeeId = null,
      isSessionValid = true,
    )

  private fun resolveRepoFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing required file: $relativeFromApp")
  }

  // ==================== LOOP 1: IMAGE VALIDATION, EXIF & PATH SAFETY ====================

  @Test
  fun loop1_validator_accepts_real_jpeg_and_webp_and_rejects_corrupt_or_oversized_payloads() {
    val jpeg = makeJpegBytes(4096)
    val webp = makeWebpBytes(4096)
    assertTrue(SelfieImageValidator.isValidImagePayload(jpeg, "image/jpeg"))
    assertTrue(SelfieImageValidator.isValidImagePayload(webp, "image/webp"))

    assertFalse(SelfieImageValidator.isValidImagePayload(jpeg, "image/png"))
    assertFalse(SelfieImageValidator.isValidImagePayload(ByteArray(512) { 0xFF.toByte() }, "image/jpeg"))
    assertFalse(SelfieImageValidator.isValidImagePayload(makeJpegBytes(1_200_000), "image/jpeg"))
    assertFalse(SelfieImageValidator.isValidImagePayload(ByteArray(2048) { 0x41 }, "image/jpeg"))
    assertFalse(SelfieImageValidator.isValidImagePayload(jpeg, "image/webp"))

    val hash1 = SelfieImageValidator.sha256Hex(jpeg)
    val hash2 = SelfieImageValidator.sha256Hex(makeJpegBytes(4096, seed = 0x22))
    assertTrue(Regex("^[0-9a-f]{64}$").matches(hash1))
    assertNotEquals(hash1, hash2)
  }

  @Test
  fun loop1_validator_blocks_placeholder_paths_and_directory_traversal() {
    assertTrue(SelfieImageValidator.isPlaceholderPath(null))
    assertTrue(SelfieImageValidator.isPlaceholderPath(""))
    assertTrue(SelfieImageValidator.isPlaceholderPath("/tmp/mock_selfie.jpg"))
    assertTrue(SelfieImageValidator.isPlaceholderPath("/tmp/placeholder_avatar.jpg"))
    assertTrue(SelfieImageValidator.isPlaceholderPath("/tmp/dummy_photo.jpg"))
    assertFalse(SelfieImageValidator.isPlaceholderPath("/cache/nexhr_selfies/selfie_1767000.jpg"))

    val cacheDir = tempDir.newFolder("cache")
    val safeDir = File(cacheDir, SelfieImageValidator.SELFIE_CACHE_DIR).apply { mkdirs() }
    val safeFile = File(safeDir, "selfie_123.jpg")
    val outsideFile = File(cacheDir, "other.jpg")
    val traversal = "${safeDir.absolutePath}/../other.jpg"

    assertTrue(SelfieImageValidator.isSafeCacheSelfieFile(cacheDir, safeFile.absolutePath))
    assertFalse(SelfieImageValidator.isSafeCacheSelfieFile(cacheDir, outsideFile.absolutePath))
    assertFalse(SelfieImageValidator.isSafeCacheSelfieFile(cacheDir, traversal))
    assertFalse(SelfieImageValidator.isSafeCacheSelfieFile(cacheDir, null))
  }

  @Test
  fun loop1_exif_orientation_and_downscale_helpers_compute_expected_bounds() {
    assertEquals(0, SelfieImageValidator.exifOrientationToDegrees(ExifInterface.ORIENTATION_NORMAL))
    assertEquals(90, SelfieImageValidator.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_90))
    assertEquals(180, SelfieImageValidator.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_180))
    assertEquals(270, SelfieImageValidator.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_270))

    assertEquals(1, SelfieImageValidator.calculateInSampleSize(1080, 1920))
    assertEquals(2, SelfieImageValidator.calculateInSampleSize(2400, 3200))

    val (w, h) = SelfieImageValidator.calculateScaledSize(4000, 2000, 1080)
    assertEquals(1080, w)
    assertEquals(540, h)
    val (smallW, smallH) = SelfieImageValidator.calculateScaledSize(640, 480, 1080)
    assertEquals(640, smallW)
    assertEquals(480, smallH)
  }

  // ==================== LOOP 2: PRIVATE STORAGE, UPLOAD, CHECK-IN LINKING & RBAC ====================

  @Test
  fun loop2_authorize_and_confirm_upload_creates_tenant_scoped_path_and_blocks_tampering() {
    val engine = SelfieEvidenceEngine(serverClockMs = { baseTimeMs })
    val actor = employeeActor()
    val raw = makeJpegBytes(3072)
    val hash = SelfieImageValidator.sha256Hex(raw)

    // Missing consent must fail when policy requires consent
    val noConsent = engine.authorizeUpload(
      state = SelfieDirectoryState(),
      actor = actor,
      idempotencyKey = "idem-1",
      eventType = "CHECK_IN",
      mimeType = "image/jpeg",
      fileSizeBytes = raw.size.toLong(),
      sha256Hex = hash,
      widthPx = 720,
      heightPx = 960,
      consentAccepted = false,
      serverNowEpochMs = baseTimeMs,
    )
    assertTrue(noConsent.isFailure)

    // Happy path authorize
    val (s1, auth) = engine.authorizeUpload(
      state = SelfieDirectoryState(),
      actor = actor,
      idempotencyKey = "idem-1",
      eventType = "CHECK_IN",
      mimeType = "image/jpeg",
      fileSizeBytes = raw.size.toLong(),
      sha256Hex = hash,
      widthPx = 720,
      heightPx = 960,
      consentAccepted = true,
      serverNowEpochMs = baseTimeMs,
    ).getOrThrow()

    assertEquals(SelfiePolicy.SELFIE_BUCKET_NAME, auth.storageBucket)
    assertTrue(auth.storageObjectPath.startsWith("$tenantA/emp-001/"))
    assertTrue(auth.storageObjectPath.endsWith(".jpg"))
    assertTrue(auth.requiresManualReview)

    // Idempotent replay returns same evidenceId & path
    val (_, replayAuth) = engine.authorizeUpload(
      state = s1,
      actor = actor,
      idempotencyKey = "idem-1",
      eventType = "CHECK_IN",
      mimeType = "image/jpeg",
      fileSizeBytes = raw.size.toLong(),
      sha256Hex = hash,
      widthPx = 720,
      heightPx = 960,
      consentAccepted = true,
      serverNowEpochMs = baseTimeMs + 1000,
    ).getOrThrow()
    assertEquals(auth.evidenceId, replayAuth.evidenceId)
    assertEquals(auth.storageObjectPath, replayAuth.storageObjectPath)

    // Tampered bytes (different hash) rejected
    val tamperedBytes = makeJpegBytes(3072, seed = 0x55)
    val tampered = engine.uploadAndConfirmObject(
      state = s1,
      actor = actor,
      evidenceId = auth.evidenceId,
      idempotencyKey = "idem-1",
      storageObjectPath = auth.storageObjectPath,
      rawBytes = tamperedBytes,
      serverNowEpochMs = baseTimeMs + 2000,
    )
    assertTrue(tampered.isFailure)

    // Wrong tenant or wrong path rejected
    val crossTenant = engine.uploadAndConfirmObject(
      state = s1,
      actor = employeeActor(id = "emp-001", tenantId = tenantB),
      evidenceId = auth.evidenceId,
      idempotencyKey = "idem-1",
      storageObjectPath = auth.storageObjectPath,
      rawBytes = raw,
      serverNowEpochMs = baseTimeMs + 2000,
    )
    assertTrue(crossTenant.isFailure)

    val wrongPath = engine.uploadAndConfirmObject(
      state = s1,
      actor = actor,
      evidenceId = auth.evidenceId,
      idempotencyKey = "idem-1",
      storageObjectPath = "$tenantA/emp-999/2026-12/fake.jpg",
      rawBytes = raw,
      serverNowEpochMs = baseTimeMs + 2000,
    )
    assertTrue(wrongPath.isFailure)

    // Valid confirm succeeds
    val (s2, confirmed) = engine.uploadAndConfirmObject(
      state = s1,
      actor = actor,
      evidenceId = auth.evidenceId,
      idempotencyKey = "idem-1",
      storageObjectPath = auth.storageObjectPath,
      rawBytes = raw,
      serverNowEpochMs = baseTimeMs + 2000,
    ).getOrThrow()
    assertEquals(SelfieEvidenceStatus.UPLOADED, confirmed.evidenceStatus)
    assertEquals(SelfieVerificationStatus.PENDING_MANUAL_REVIEW, confirmed.verificationStatus)
    assertTrue(s2.storageObjects.containsKey(auth.storageObjectPath))
  }

  @Test
  fun loop2_check_in_blocks_when_selfie_missing_and_links_atomically_when_uploaded() {
    val engine = SelfieEvidenceEngine(serverClockMs = { baseTimeMs })
    val actor = employeeActor()
    val shift = AttendanceShiftSnapshot("shift-1", tenantA, "Reguler", 8 * 60, 17 * 60)
    val loc = WorkLocation(
      id = "loc-hq",
      tenantId = tenantA,
      branchId = "br-jkt",
      name = "Kantor Pusat",
      latitude = -6.200000,
      longitude = 106.816666,
      geofenceRadiusMeters = 150,
    )
    val geoState = GeofenceDirectoryState(locations = mapOf(loc.id to loc))
    val snapshot = LocationSnapshot(
      acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
      latitude = -6.200100,
      longitude = 106.816700,
      accuracyMeters = 12f,
      locationTimestampMs = baseTimeMs,
      ageSeconds = 2,
      provider = "fused",
      isPrecisePermission = true,
      isGpsEnabled = true,
      isMockSuspected = false,
    )

    // Missing selfie MUST block check-in (no false success)
    val blocked = engine.checkInWithSelfieAndLocation(
      selfieState = SelfieDirectoryState(),
      geofenceState = geoState,
      attendanceState = AttendanceCoreDirectoryState(),
      actor = actor,
      assignedShift = shift,
      idempotencyKey = "chk-1",
      locationSnapshot = snapshot,
      selfieEvidenceId = null,
      serverNowEpochMs = baseTimeMs,
    )
    assertTrue(blocked.isFailure)

    // Authorize + confirm upload first
    val raw = makeJpegBytes(4096)
    val hash = SelfieImageValidator.sha256Hex(raw)
    val (s1, auth) = engine.authorizeUpload(
      state = SelfieDirectoryState(),
      actor = actor,
      idempotencyKey = "chk-1",
      eventType = "CHECK_IN",
      mimeType = "image/jpeg",
      fileSizeBytes = raw.size.toLong(),
      sha256Hex = hash,
      widthPx = 800,
      heightPx = 1000,
      consentAccepted = true,
      serverNowEpochMs = baseTimeMs,
    ).getOrThrow()

    // Authorized-only (not yet uploaded) must still block check-in
    val notUploaded = engine.checkInWithSelfieAndLocation(
      selfieState = s1,
      geofenceState = geoState,
      attendanceState = AttendanceCoreDirectoryState(),
      actor = actor,
      assignedShift = shift,
      idempotencyKey = "chk-1",
      locationSnapshot = snapshot,
      selfieEvidenceId = auth.evidenceId,
      serverNowEpochMs = baseTimeMs,
    )
    assertTrue(notUploaded.isFailure)

    val (s2, _) = engine.uploadAndConfirmObject(
      state = s1,
      actor = actor,
      evidenceId = auth.evidenceId,
      idempotencyKey = "chk-1",
      storageObjectPath = auth.storageObjectPath,
      rawBytes = raw,
      serverNowEpochMs = baseTimeMs + 500,
    ).getOrThrow()

    // Atomic check-in + location + selfie link succeeds
    val (linkedSelfieState, geoAndAtt, _) = engine.checkInWithSelfieAndLocation(
      selfieState = s2,
      geofenceState = geoState,
      attendanceState = AttendanceCoreDirectoryState(),
      actor = actor,
      assignedShift = shift,
      idempotencyKey = "chk-1",
      locationSnapshot = snapshot,
      selfieEvidenceId = auth.evidenceId,
      serverNowEpochMs = baseTimeMs + 1000,
    ).getOrThrow()

    val linked = linkedSelfieState.evidence[auth.evidenceId]!!
    assertEquals(SelfieEvidenceStatus.LINKED, linked.evidenceStatus)
    assertEquals(geoAndAtt.second.record.recordId, linked.attendanceRecordId)
  }

  @Test
  fun loop2_signed_url_access_enforces_ttl_clamping_rbac_branch_scope_and_retention_deletion() {
    val engine = SelfieEvidenceEngine(serverClockMs = { baseTimeMs })
    val emp = employeeActor(id = "emp-001", branchId = "br-jkt", deptId = "dept-eng")
    val peer = employeeActor(id = "emp-002", branchId = "br-jkt", deptId = "dept-eng")
    val payroll = employeeActor(id = "pay-01", role = NexRole.PAYROLL_ADMIN, branchId = "br-jkt", deptId = "dept-fin")
    val bmSame = employeeActor(id = "bm-01", role = NexRole.BRANCH_MANAGER, branchId = "br-jkt", deptId = "dept-ops")
    val bmOther = employeeActor(id = "bm-02", role = NexRole.BRANCH_MANAGER, branchId = "br-sby", deptId = "dept-eng")
    val supSameBranch = employeeActor(id = "sup-01", role = NexRole.SUPERVISOR, branchId = "br-jkt", deptId = "dept-ops")
    val supOtherBranch = employeeActor(id = "sup-02", role = NexRole.SUPERVISOR, branchId = "br-sby", deptId = "dept-ops")
    val hrAdmin = employeeActor(id = "hr-01", role = NexRole.HR_ADMIN)
    val crossTenantAdmin = employeeActor(id = "adm-b", tenantId = tenantB, role = NexRole.TENANT_ADMIN)

    val raw = makeJpegBytes(3072)
    val (s1, auth) = engine.authorizeUpload(
      state = SelfieDirectoryState(),
      actor = emp,
      idempotencyKey = "idem-rbac",
      eventType = "CHECK_IN",
      mimeType = "image/jpeg",
      fileSizeBytes = raw.size.toLong(),
      sha256Hex = SelfieImageValidator.sha256Hex(raw),
      widthPx = 640,
      heightPx = 800,
      consentAccepted = true,
      serverNowEpochMs = baseTimeMs,
    ).getOrThrow()
    val (s2, _) = engine.uploadAndConfirmObject(
      s1, emp, auth.evidenceId, "idem-rbac", auth.storageObjectPath, raw, serverNowEpochMs = baseTimeMs + 100
    ).getOrThrow()

    // TTL clamped to 30..300s and live signedUrl remains null outside Edge Function
    val (_, selfAccess) = engine.requestSignedUrlAccess(s2, emp, auth.evidenceId, requestedTtlSeconds = 9999).getOrThrow()
    assertEquals(300, selfAccess.ttlSeconds)
    assertNull(selfAccess.signedUrl)

    // Allowed: HR Admin, same-branch Supervisor & same-branch Branch Manager
    assertTrue(engine.requestSignedUrlAccess(s2, hrAdmin, auth.evidenceId, 10).getOrThrow().second.ttlSeconds == 30)
    assertTrue(
      engine.requestSignedUrlAccess(
        s2, supSameBranch, auth.evidenceId, 120, targetEmployeeBranchId = "br-jkt", targetEmployeeDepartmentId = "dept-eng"
      ).isSuccess
    )
    assertTrue(
      engine.requestSignedUrlAccess(
        s2, bmSame, auth.evidenceId, 120, targetEmployeeBranchId = "br-jkt", targetEmployeeDepartmentId = "dept-eng"
      ).isSuccess
    )

    // Denied: peer employee, Payroll, other-branch Supervisor/Branch Manager, cross-tenant Admin
    assertTrue(engine.requestSignedUrlAccess(s2, peer, auth.evidenceId).isFailure)
    assertTrue(engine.requestSignedUrlAccess(s2, payroll, auth.evidenceId).isFailure)
    assertTrue(
      engine.requestSignedUrlAccess(
        s2, bmOther, auth.evidenceId, 120, targetEmployeeBranchId = "br-jkt", targetEmployeeDepartmentId = "dept-eng"
      ).isFailure
    )
    assertTrue(
      engine.requestSignedUrlAccess(
        s2, supOtherBranch, auth.evidenceId, 120, targetEmployeeBranchId = "br-jkt", targetEmployeeDepartmentId = "dept-eng"
      ).isFailure
    )
    assertTrue(engine.requestSignedUrlAccess(s2, crossTenantAdmin, auth.evidenceId).isFailure)

    // Unauthorized deletion rejected; HR Admin deletion removes object & blocks subsequent signed URL
    assertTrue(engine.deleteEvidence(s2, emp, auth.evidenceId).isFailure)
    val deletedState = engine.deleteEvidence(s2, hrAdmin, auth.evidenceId, "UU_PDP_RETENTION").getOrThrow()
    assertEquals(SelfieEvidenceStatus.DELETED, deletedState.evidence[auth.evidenceId]?.evidenceStatus)
    assertFalse(deletedState.storageObjects.containsKey(auth.storageObjectPath))
    assertTrue(engine.requestSignedUrlAccess(deletedState, hrAdmin, auth.evidenceId).isFailure)
  }

  @Test
  fun loop2_mark_orphaned_objects_flags_unlinked_stale_uploads_only() {
    val engine = SelfieEvidenceEngine(serverClockMs = { baseTimeMs })
    val emp = employeeActor()
    val raw = makeJpegBytes(2048)
    val (s1, auth) = engine.authorizeUpload(
      SelfieDirectoryState(), emp, "orphan-1", "CHECK_IN", "image/jpeg",
      raw.size.toLong(), SelfieImageValidator.sha256Hex(raw), 640, 800, consentAccepted = true,
      serverNowEpochMs = baseTimeMs,
    ).getOrThrow()
    val checkedEarly = engine.markOrphanedObjects(s1, maxOrphanAgeMs = 30 * 60_000L, serverNowEpochMs = baseTimeMs + 5 * 60_000L)
    assertEquals(SelfieEvidenceStatus.UPLOAD_AUTHORIZED, checkedEarly.evidence[auth.evidenceId]?.evidenceStatus)

    val checkedLate = engine.markOrphanedObjects(s1, maxOrphanAgeMs = 30 * 60_000L, serverNowEpochMs = baseTimeMs + 31 * 60_000L)
    assertEquals(SelfieEvidenceStatus.ORPHANED_CLEANUP_PENDING, checkedLate.evidence[auth.evidenceId]?.evidenceStatus)
  }

  // ==================== LOOP 3: ANTI-TAMPERING, HONEST IDENTITY MODES, REVIEW & SQL CONTRACT ====================

  @Test
  fun loop3_duplicate_sha256_hash_reuse_is_blocked_across_transactions() {
    val engine = SelfieEvidenceEngine(serverClockMs = { baseTimeMs })
    val emp1 = employeeActor(id = "emp-001")
    val emp2 = employeeActor(id = "emp-002")
    val raw = makeJpegBytes(3072, seed = 0x33)
    val hash = SelfieImageValidator.sha256Hex(raw)

    val (s1, auth1) = engine.authorizeUpload(
      SelfieDirectoryState(), emp1, "idem-a", "CHECK_IN", "image/jpeg",
      raw.size.toLong(), hash, 720, 960, consentAccepted = true, serverNowEpochMs = baseTimeMs,
    ).getOrThrow()
    val (s2, _) = engine.uploadAndConfirmObject(
      s1, emp1, auth1.evidenceId, "idem-a", auth1.storageObjectPath, raw, serverNowEpochMs = baseTimeMs + 50
    ).getOrThrow()

    // Reusing exact same image hash in another transaction/employee must fail
    val reused = engine.authorizeUpload(
      s2, emp2, "idem-b", "CHECK_IN", "image/jpeg",
      raw.size.toLong(), hash, 720, 960, consentAccepted = true, serverNowEpochMs = baseTimeMs + 100,
    )
    assertTrue(reused.isFailure)
  }

  @Test
  fun loop3_policy_rejects_unconfigured_biometrics_and_forces_no_biometric_template_storage() {
    val engine = SelfieEvidenceEngine()
    val hrAdmin = employeeActor(id = "hr-01", role = NexRole.HR_ADMIN)

    val faceMatchUnconfigured = SelfiePolicy(
      id = "p-fm",
      tenantId = tenantA,
      identityMode = IdentityVerificationMode.FACE_MATCHING,
      isFaceMatchingConfigured = false,
    )
    assertTrue(engine.upsertPolicy(SelfieDirectoryState(), hrAdmin, faceMatchUnconfigured).isFailure)

    val livenessUnconfigured = SelfiePolicy(
      id = "p-lv",
      tenantId = tenantA,
      identityMode = IdentityVerificationMode.LIVENESS_DETECTION,
      isLivenessConfigured = false,
    )
    assertTrue(engine.upsertPolicy(SelfieDirectoryState(), hrAdmin, livenessUnconfigured).isFailure)

    val validManual = SelfiePolicy(
      id = "p-ok",
      tenantId = tenantA,
      identityMode = IdentityVerificationMode.MANUAL_VISUAL_REVIEW,
      biometricStorageEnabled = true, // Engine must force false
    )
    val saved = engine.upsertPolicy(SelfieDirectoryState(), hrAdmin, validManual).getOrThrow()
    assertFalse(saved.policies["p-ok"]!!.biometricStorageEnabled)
  }

  @Test
  fun loop3_manual_review_workflow_and_owner_without_employee_guard() {
    val engine = SelfieEvidenceEngine(serverClockMs = { baseTimeMs })
    val emp = employeeActor()
    val hr = employeeActor(id = "hr-01", role = NexRole.HR_ADMIN)
    val raw = makeJpegBytes(2048)

    // Owner without employeeId cannot be forced to upload selfie attendance
    val ownerBlocked = engine.authorizeUpload(
      SelfieDirectoryState(), ownerWithoutEmployee(), "own-1", "CHECK_IN", "image/jpeg",
      raw.size.toLong(), SelfieImageValidator.sha256Hex(raw), 640, 800, consentAccepted = true,
    )
    assertTrue(ownerBlocked.isFailure)

    val (s1, auth) = engine.authorizeUpload(
      SelfieDirectoryState(), emp, "rev-1", "CHECK_IN", "image/jpeg",
      raw.size.toLong(), SelfieImageValidator.sha256Hex(raw), 640, 800, consentAccepted = true,
    ).getOrThrow()
    val (s2, _) = engine.uploadAndConfirmObject(
      s1, emp, auth.evidenceId, "rev-1", auth.storageObjectPath, raw
    ).getOrThrow()

    // Regular employee cannot review own selfie
    assertTrue(engine.reviewEvidence(s2, emp, auth.evidenceId, SelfieVerificationStatus.VERIFIED_MANUAL).isFailure)

    // HR approves manually -> second review rejected
    val (s3, approved) = engine.reviewEvidence(
      s2, hr, auth.evidenceId, SelfieVerificationStatus.VERIFIED_MANUAL, note = "Wajah sesuai foto profil"
    ).getOrThrow()
    assertEquals(SelfieVerificationStatus.VERIFIED_MANUAL, approved.verificationStatus)
    assertEquals(hr.authUserId, approved.reviewedByUserId)
    assertTrue(engine.reviewEvidence(s3, hr, auth.evidenceId, SelfieVerificationStatus.REJECTED_MANUAL).isFailure)
  }

  @Test
  fun loop3_repository_reports_blocked_mode_when_unconfigured_and_supports_local_flow() = runTest {
    val repo = NexSelfieEvidenceRepository(configProvider = { SupabaseConfig("", "") })
    assertEquals(AuthBackendMode.BLOCKED_NOT_CONFIGURED, repo.mode)

    val raw = makeJpegBytes(2048)
    val captured = CapturedSelfieResult(
      localFilePath = "/cache/nexhr_selfies/selfie_ok.jpg",
      mimeType = "image/jpeg",
      fileSizeBytes = raw.size.toLong(),
      sha256Hex = SelfieImageValidator.sha256Hex(raw),
      widthPx = 640,
      heightPx = 800,
      rotationDegrees = 0,
      capturedAtEpochMs = baseTimeMs,
    )
    val emp = employeeActor()
    val auth = repo.authorizeUpload(emp, "repo-1", "CHECK_IN", captured, consentAccepted = true).getOrThrow()
    val confirmed = repo.confirmUpload(emp, auth.evidenceId, "repo-1", auth.storageObjectPath, raw).getOrThrow()
    assertEquals(SelfieEvidenceStatus.UPLOADED, confirmed.evidenceStatus)
    val list = repo.listEvidence(emp, emp.employeeId!!).getOrThrow()
    assertEquals(1, list.size)

    // Verify repository source never transmits service_role or spoofed biometric flags
    val repoSrc = resolveRepoFile("src/main/java/com/example/feature/attendance/selfie/NexSelfieEvidenceRepository.kt").readText()
    assertFalse(repoSrc.contains(""""is_face_matched""""))
    assertFalse(repoSrc.contains(""""liveness_passed""""))
    assertFalse(repoSrc.contains("SUPABASE_SERVICE_ROLE_KEY"))
  }

  @Test
  fun loop3_sql_migration_29_and_edge_gateway_enforce_private_storage_rls_and_actions() {
    val sql = resolveRepoFile("supabase/migrations/20261229_phase02c_selfie_identity_verification.sql").readText()
    assertTrue(sql.contains("'attendance-selfies'"))
    assertTrue(sql.contains("public = false") || sql.contains("FALSE") || sql.contains("false"))
    assertTrue(sql.contains("storage.objects"))
    assertTrue(sql.contains("WITH CHECK (false)") || sql.contains("WITH CHECK (FALSE)"))
    assertTrue(sql.contains("FROM PUBLIC, anon"))

    // Ensure storage.objects policy referencing attendance_selfie_evidence comes AFTER CREATE TABLE
    val createTableIdx = sql.indexOf("CREATE TABLE IF NOT EXISTS public.attendance_selfie_evidence")
    val storagePolicyIdx = sql.indexOf("selfie_storage_select_authorized")
    assertTrue(createTableIdx > 0 && storagePolicyIdx > createTableIdx)

    listOf(
      "rpc_authorize_selfie_upload",
      "rpc_confirm_selfie_upload",
      "rpc_check_in_with_selfie_and_location",
      "rpc_get_selfie_evidence_access",
      "rpc_review_selfie_evidence",
      "rpc_mark_selfie_deleted",
      "rpc_list_selfie_evidence",
      "rpc_upsert_selfie_policy",
    ).forEach { rpc -> assertTrue("Missing RPC $rpc", sql.contains(rpc)) }

    // Ensure live-verified memberships columns & 5-arg permission RPC signature across Phase 02A/02B/02C
    listOf(
      "supabase/migrations/20261229_phase02a_attendance_core_engine.sql",
      "supabase/migrations/20261229_phase02b_gps_geofencing_engine.sql",
      "supabase/migrations/20261229_phase02c_selfie_identity_verification.sql",
    ).forEach { rel ->
      val content = resolveRepoFile(rel).readText()
      val codeOnly = content.lines().filterNot { it.trimStart().startsWith("--") }.joinToString("\n")
      assertFalse("$rel must never reference non-existent m.auth_user_id", codeOnly.contains("m.auth_user_id"))
      assertFalse("$rel must never reference non-existent scope_level", codeOnly.contains("scope_level"))
      assertFalse(
        "$rel must not pass leading auth.uid() to rpc_check_tenant_permission_v2",
        Regex("""rpc_check_tenant_permission_v2\s*\(\s*(?:auth\.uid\(\)|v_uid)\s*,""").containsMatchIn(codeOnly),
      )
    }

    val gateway = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "authorize_selfie_upload",
      "confirm_selfie_upload",
      "check_in_with_selfie",
      "get_selfie_signed_url",
      "review_selfie_evidence",
      "delete_selfie_evidence",
      "list_selfie_evidence",
      "upsert_selfie_policy",
    ).forEach { action -> assertTrue("Missing Edge action $action", gateway.contains(""""$action"""")) }
  }
}
