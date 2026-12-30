package com.example.feature.attendance.exception

import androidx.compose.runtime.Immutable

/**
 * NEXHR PHASE 02E — LATE ARRIVAL, EARLY DEPARTURE & ABSENCE MANAGEMENT DOMAIN MODELS
 *
 * Principles:
 * - API 24 compatible (epoch millis, ISO date strings; zero java.time.*).
 * - Multi-tenant isolated (every entity carries tenantId & employeeId).
 * - Integrates with existing `leave_requests` (UI-01E) and `shifts` / `attendance_records` (Phase 02A–02D).
 * - Preserves full audit trail, approval ledger & notifications on every state change.
 */

enum class ExceptionDomain(val label: String, val wireName: String) {
  LATE_ARRIVAL("Keterlambatan", "LATE_ARRIVAL"),
  EARLY_DEPARTURE("Pulang Lebih Awal", "EARLY_DEPARTURE"),
  ABSENCE("Ketidakhadiran", "ABSENCE"),
}

enum class ExceptionWorkflowStatus(val label: String, val wireName: String) {
  DETECTED("Terdeteksi", "DETECTED"),
  PENDING("Menunggu", "PENDING"),
  PENDING_CLARIFICATION("Perlu Klarifikasi", "PENDING_CLARIFICATION"),
  SUBMITTED("Diajukan", "SUBMITTED"),
  APPROVED("Disetujui", "APPROVED"),
  REJECTED("Ditolak", "REJECTED"),
  RESOLVED("Selesai", "RESOLVED"),
}

enum class LateCategory(val label: String, val wireName: String) {
  NONE("Tepat Waktu", "NONE"),
  MINOR("Ringan (≤15m)", "MINOR"),
  MODERATE("Sedang (16–60m)", "MODERATE"),
  SEVERE("Berat (>60m)", "SEVERE"),
  EXCUSED("Toleransi / Izin", "EXCUSED"),
}

enum class AbsenceCategory(val label: String, val wireName: String) {
  SICK("Sakit", "SICK"),
  PERSONAL_LEAVE("Izin Pribadi", "PERSONAL_LEAVE"),
  EMERGENCY_LEAVE("Izin Darurat", "EMERGENCY_LEAVE"),
  APPROVED_LEAVE("Cuti Resmi Disetujui", "APPROVED_LEAVE"),
  UNEXCUSED_ABSENCE("Tanpa Keterangan (Mangkir)", "UNEXCUSED_ABSENCE"),
  OTHER("Lainnya", "OTHER"),
}

enum class ClarificationKind(val label: String, val wireName: String) {
  LATE_CLARIFICATION("Klarifikasi Keterlambatan", "LATE_CLARIFICATION"),
  EARLY_LEAVE_PERMIT("Izin Pulang Lebih Awal", "EARLY_LEAVE_PERMIT"),
  EARLY_POST_EVENT("Alasan Pulang Awal (Setelah Kejadian)", "EARLY_POST_EVENT"),
  ABSENCE_CLARIFICATION("Klarifikasi / Pengajuan Ketidakhadiran", "ABSENCE_CLARIFICATION"),
}

enum class ApprovalDecision(val label: String, val wireName: String) {
  CLARIFICATION_REQUESTED("Minta Klarifikasi", "CLARIFICATION_REQUESTED"),
  APPROVED("Setujui", "APPROVED"),
  REJECTED("Tolak", "REJECTED"),
  RESOLVED("Tandai Selesai", "RESOLVED"),
  HR_NOTE_ADDED("Tambah Catatan HR", "HR_NOTE_ADDED"),
}

enum class ExceptionDocumentStatus(val label: String) {
  AUTHORIZED("Terotorisasi"),
  UPLOADED("Terunggah"),
  VERIFIED("Terverifikasi"),
  REJECTED("Ditolak"),
}

@Immutable
data class AttendanceExceptionRecord(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val employeeName: String,
  val employeeNumber: String? = null,
  val branchId: String? = null,
  val branchName: String = "",
  val departmentId: String? = null,
  val departmentName: String = "",
  val attendanceRecordId: String? = null,
  val domain: ExceptionDomain,
  val workDateIso: String,
  val endDateIso: String = workDateIso,
  val timezoneId: String = "Asia/Jakarta",
  val status: ExceptionWorkflowStatus = ExceptionWorkflowStatus.DETECTED,
  val violationMinutes: Int = 0,
  val isViolation: Boolean = true,
  val shiftId: String? = null,
  val shiftLabel: String = "",
  val isOvernight: Boolean = false,
  val isFlexible: Boolean = false,
  val lateCategory: LateCategory? = null,
  val isPreApprovedPermit: Boolean = false,
  val allowPostEventReason: Boolean = true,
  val absenceCategory: AbsenceCategory? = null,
  val linkedLeaveRequestId: String? = null,
  val reasonCategory: String = "",
  val reasonDetail: String = "",
  val rejectionReason: String = "",
  val hrNote: String = "",
  val scheduledTimeLabel: String = "--:--",
  val actualTimeLabel: String = "--:--",
  val idempotencyKey: String,
  val resolvedByUserId: String? = null,
  val resolvedAtEpochMs: Long? = null,
  val createdAtEpochMs: Long,
  val updatedAtEpochMs: Long,
)

@Immutable
data class ClarificationRequestRecord(
  val id: String,
  val tenantId: String,
  val exceptionRecordId: String,
  val employeeId: String,
  val requestKind: ClarificationKind,
  val reasonCategory: String,
  val reasonDetail: String,
  val status: String = "SUBMITTED",
  val reviewerUserId: String? = null,
  val reviewerNote: String = "",
  val idempotencyKey: String,
  val createdAtEpochMs: Long,
)

@Immutable
data class ExceptionApprovalEntry(
  val id: String,
  val tenantId: String,
  val exceptionRecordId: String,
  val employeeId: String,
  val actorUserId: String,
  val actorRole: String,
  val decision: ApprovalDecision,
  val previousStatus: ExceptionWorkflowStatus,
  val newStatus: ExceptionWorkflowStatus,
  val reason: String,
  val decidedAtEpochMs: Long,
)

@Immutable
data class ExceptionDocumentRecord(
  val id: String,
  val tenantId: String,
  val exceptionRecordId: String,
  val employeeId: String,
  val bucketId: String = "attendance-exception-docs",
  val storageObjectPath: String,
  val fileName: String,
  val mimeType: String,
  val fileSizeBytes: Long,
  val sha256Hex: String,
  val status: ExceptionDocumentStatus = ExceptionDocumentStatus.AUTHORIZED,
  val uploadedByUserId: String,
  val idempotencyKey: String,
  val createdAtEpochMs: Long,
)

@Immutable
data class ExceptionAuditEntry(
  val id: String,
  val tenantId: String,
  val exceptionRecordId: String,
  val employeeId: String,
  val actorUserId: String,
  val action: String,
  val previousState: String,
  val newState: String,
  val reason: String,
  val recordedAtEpochMs: Long,
)

@Immutable
data class ExceptionNotificationEvent(
  val id: String,
  val tenantId: String,
  val recipientEmployeeId: String,
  val recipientRoleHint: String,
  val title: String,
  val body: String,
  val exceptionRecordId: String,
  val createdAtEpochMs: Long,
)

@Immutable
data class ExceptionFilter(
  val domain: ExceptionDomain? = null,
  val status: ExceptionWorkflowStatus? = null,
  val branchId: String? = null,
  val departmentId: String? = null,
  val employeeId: String? = null,
  val fromDateIso: String? = null,
  val toDateIso: String? = null,
  val searchQuery: String = "",
)

@Immutable
data class ExceptionPeriodSummary(
  val totalExceptions: Int = 0,
  val lateCount: Int = 0,
  val earlyDepartureCount: Int = 0,
  val absenceCount: Int = 0,
  val pendingReviewCount: Int = 0,
  val approvedOrResolvedCount: Int = 0,
  val rejectedCount: Int = 0,
  val totalLateMinutes: Int = 0,
  val totalEarlyDepartureMinutes: Int = 0,
  val sickCount: Int = 0,
  val personalLeaveCount: Int = 0,
  val emergencyLeaveCount: Int = 0,
  val approvedLeaveCount: Int = 0,
  val unexcusedAbsenceCount: Int = 0,
)

@Immutable
data class ExceptionDirectoryState(
  val exceptions: Map<String, AttendanceExceptionRecord> = emptyMap(),
  val clarifications: List<ClarificationRequestRecord> = emptyList(),
  val approvals: List<ExceptionApprovalEntry> = emptyList(),
  val documents: List<ExceptionDocumentRecord> = emptyList(),
  val auditLogs: List<ExceptionAuditEntry> = emptyList(),
  val notifications: List<ExceptionNotificationEvent> = emptyList(),
)
