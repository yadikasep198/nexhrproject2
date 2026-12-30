package com.example.feature.attendance.selfie

import androidx.compose.runtime.Immutable

/**
 * NEXHR PHASE 02C — SELFIE ATTENDANCE & IDENTITY VERIFICATION DOMAIN MODELS
 *
 * Explicit capability separation:
 * - CAPTURE_ONLY: captures & securely stores attendance photo evidence. Does NOT claim face match or liveness.
 * - MANUAL_VISUAL_REVIEW: photo stored for authorized HR/Supervisor visual review.
 * - FACE_MATCHING: automated face comparison (REQUIRES configured provider, consent & accuracy audit).
 * - LIVENESS_DETECTION: active/passive spoof-resistance check (REQUIRES configured provider & audit).
 */
enum class IdentityVerificationMode(val label: String, val isAutomatedBiometric: Boolean) {
  CAPTURE_ONLY("Bukti Foto Saja", false),
  MANUAL_VISUAL_REVIEW("Tinjauan Visual HR", false),
  FACE_MATCHING("Pencocokan Wajah Otomatis", true),
  LIVENESS_DETECTION("Deteksi Liveness Otomatis", true),
}

enum class SelfieUploadStatus(val label: String) {
  NOT_CAPTURED("Belum Diambil"),
  CAPTURED_LOCAL("Tersimpan Lokal"),
  AUTHORIZING("Menyiapkan Unggahan..."),
  UPLOADING("Mengunggah ke Storage Privat..."),
  UPLOADED("Terunggah Privat"),
  LINKED("Terhubung ke Absensi"),
  UPLOAD_FAILED("Gagal Mengunggah"),
  BLOCKED_NOT_CONFIGURED("Storage Live Belum Dikonfigurasi"),
}

enum class SelfieEvidenceStatus {
  UPLOAD_AUTHORIZED,
  UPLOADED,
  LINKED,
  MISSING_EVIDENCE,
  ORPHANED_CLEANUP_PENDING,
  DELETED,
  REJECTED,
}

enum class SelfieVerificationStatus(val label: String) {
  NOT_REQUIRED("Tidak Diwajibkan"),
  CAPTURE_ONLY("Tersimpan (Tanpa Pengenalan Wajah)"),
  PENDING_MANUAL_REVIEW("Menunggu Tinjauan Visual HR"),
  VERIFIED_MANUAL("Disetujui Visual HR"),
  REJECTED_MANUAL("Ditolak Visual HR"),
  FACE_MATCH_UNCONFIGURED("Pencocokan Wajah Belum Dikonfigurasi"),
  LIVENESS_UNCONFIGURED("Deteksi Liveness Belum Dikonfigurasi"),
}

@Immutable
data class CapturedSelfieResult(
  val localFilePath: String,
  val mimeType: String,
  val fileSizeBytes: Long,
  val sha256Hex: String,
  val widthPx: Int,
  val heightPx: Int,
  val rotationDegrees: Int,
  val capturedAtEpochMs: Long,
  val isFrontCamera: Boolean = true,
)

@Immutable
data class SelfiePolicy(
  val id: String,
  val tenantId: String,
  val branchId: String? = null,
  val requireSelfieForCheckIn: Boolean = true,
  val requireSelfieForCheckOut: Boolean = false,
  val identityMode: IdentityVerificationMode = IdentityVerificationMode.MANUAL_VISUAL_REVIEW,
  val maxFileSizeBytes: Long = DEFAULT_MAX_SELFIE_BYTES,
  val allowedMimeTypes: Set<String> = DEFAULT_ALLOWED_MIME_TYPES,
  val retentionDays: Int = 90,
  val signedUrlTtlSeconds: Int = 120,
  val requireConsentNotice: Boolean = true,
  val consentVersion: String = "uupdp-selfie-v1",
  val privacyPurpose: String =
    "Verifikasi visual kehadiran kerja di penyimpanan privat perusahaan (UU PDP). Tidak menyimpan templat biometrik.",
  val biometricStorageEnabled: Boolean = false,
  val isFaceMatchingConfigured: Boolean = false,
  val isLivenessConfigured: Boolean = false,
  val isActive: Boolean = true,
) {
  companion object {
    const val DEFAULT_MAX_SELFIE_BYTES = 1_048_576L // 1 MB hard cap
    const val MIN_SELFIE_BYTES = 1_024L // 1 KB minimum real image
    const val SELFIE_BUCKET_NAME = "attendance-selfies"
    val DEFAULT_ALLOWED_MIME_TYPES = setOf("image/jpeg", "image/webp")
  }
}

@Immutable
data class SelfieEvidenceRecord(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val attendanceRecordId: String? = null,
  val idempotencyKey: String,
  val eventType: String,
  val storageBucket: String = SelfiePolicy.SELFIE_BUCKET_NAME,
  val storageObjectPath: String,
  val sha256Hex: String,
  val mimeType: String,
  val fileSizeBytes: Long,
  val widthPx: Int,
  val heightPx: Int,
  val rotationDegrees: Int = 0,
  val captureSurface: String = "ANDROID",
  val clientCapturedAtEpochMs: Long? = null,
  val uploadedAtEpochMs: Long? = null,
  val serverVerifiedAtEpochMs: Long? = null,
  val evidenceStatus: SelfieEvidenceStatus,
  val verificationStatus: SelfieVerificationStatus,
  val identityMode: IdentityVerificationMode,
  val consentVersion: String? = null,
  val consentAcceptedAtEpochMs: Long? = null,
  val retentionUntilEpochMs: Long? = null,
  val reviewedByUserId: String? = null,
  val reviewedAtEpochMs: Long? = null,
  val reviewNote: String? = null,
  val deletedByUserId: String? = null,
  val deletedAtEpochMs: Long? = null,
  val deletionReason: String? = null,
  val actorUserId: String,
  val createdAtEpochMs: Long,
)

@Immutable
data class SelfieUploadAuthorization(
  val evidenceId: String,
  val storageBucket: String,
  val storageObjectPath: String,
  val maxFileSizeBytes: Long,
  val expiresInSeconds: Int,
  val signedUploadUrl: String? = null,
  val requiresManualReview: Boolean = false,
)

@Immutable
data class SelfieSignedAccess(
  val evidenceId: String,
  val storageBucket: String,
  val storageObjectPath: String,
  val ttlSeconds: Int,
  val signedUrl: String? = null,
  val verificationStatus: SelfieVerificationStatus,
)

@Immutable
data class SelfieAuditEntry(
  val id: String,
  val tenantId: String,
  val evidenceId: String,
  val actorUserId: String,
  val action: String,
  val outcome: String,
  val reason: String,
  val serverRecordedAtEpochMs: Long,
)

@Immutable
data class SelfieDirectoryState(
  val policies: Map<String, SelfiePolicy> = emptyMap(),
  val evidence: Map<String, SelfieEvidenceRecord> = emptyMap(),
  val storageObjects: Map<String, ByteArray> = emptyMap(),
  val auditLogs: List<SelfieAuditEntry> = emptyList(),
)
