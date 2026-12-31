package com.example.feature.leave.engine

import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeavePolicySourceTier
import com.example.feature.leave.domain.model.LeaveStatus
import com.example.feature.leave.domain.model.LeaveTransaction
import com.example.feature.leave.domain.model.LeaveUnit

/**
 * NEXHR PHASE 03A — LEAVE MANAGEMENT ENGINE MODELS
 * Strictly additive extension reusing UI-01E enums/models where compatible.
 */

enum class LeaveCategoryTier(val label: String) {
  STATUTORY("Hak Hukum (Statutori)"),
  COMPANY_BENEFIT("Benefit Perusahaan"),
  CUSTOM("Jenis Cuti Kustom"),
}

enum class LeaveLegalVerificationStatus(val label: String) {
  VERIFIED("Terverifikasi Hukum"),
  NEEDS_LEGAL_CONFIGURATION("NEEDS LEGAL CONFIGURATION"),
}

enum class LeaveLifecycleStatus(val label: String) {
  DRAFT("Draft"),
  SUBMITTED("Diajukan"),
  PENDING_APPROVAL("Menunggu Persetujuan"),
  AWAITING_DOCUMENT("Menunggu Dokumen"),
  NEEDS_REVISION("Perlu Revisi"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  CANCEL_REQUESTED("Menunggu Pembatalan"),
  CANCELLED("Dibatalkan"),
  WITHDRAWN("Ditarik"),
}

fun LeaveLifecycleStatus.toLegacyUi01EStatus(): LeaveStatus =
  when (this) {
    LeaveLifecycleStatus.DRAFT -> LeaveStatus.DRAFT
    LeaveLifecycleStatus.SUBMITTED,
    LeaveLifecycleStatus.PENDING_APPROVAL,
    LeaveLifecycleStatus.CANCEL_REQUESTED -> LeaveStatus.PENDING
    LeaveLifecycleStatus.AWAITING_DOCUMENT -> LeaveStatus.AWAITING_DOCUMENT
    LeaveLifecycleStatus.NEEDS_REVISION -> LeaveStatus.NEEDS_REVISION
    LeaveLifecycleStatus.APPROVED -> LeaveStatus.APPROVED
    LeaveLifecycleStatus.REJECTED -> LeaveStatus.REJECTED
    LeaveLifecycleStatus.CANCELLED,
    LeaveLifecycleStatus.WITHDRAWN -> LeaveStatus.CANCELLED
  }

enum class LeaveBalanceContractStatus(val label: String) {
  NOT_REQUIRED("Tidak Memotong Saldo"),
  RESERVED("Direservasi (Pending)"),
  CONSUMED("Terkonsumsi (Approved)"),
  RELEASED("Dilepas / Dikembalikan"),
  NEEDS_BALANCE_ENGINE("Menunggu Balance Engine (03B)"),
}

enum class LeaveCalendarViewMode(val label: String) {
  MONTHLY("Bulanan"),
  WEEKLY("Mingguan"),
}

enum class LeaveCalendarScope(val label: String) {
  EMPLOYEE("Pribadi"),
  DEPARTMENT("Departemen"),
  BRANCH("Cabang"),
  COMPANY("Perusahaan"),
}

enum class LeaveAttendanceSyncStatus(val label: String) {
  NOT_APPLICABLE("Belum Berlaku"),
  APPROVED_EXCUSED("Cuti Disetujui (Bukan Alpa)"),
  RECONCILED_CANCELLED("Direkonsiliasi (Dibatalkan)"),
}

data class LeaveTypeConfig(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val description: String,
  val categoryTier: LeaveCategoryTier,
  val isPaid: Boolean,
  val unit: LeaveUnit = LeaveUnit.DAY,
  val accentColorKey: String = "emerald",
  val isActive: Boolean = true,
  val usesBalance: Boolean = true,
  val allowHalfDay: Boolean = false,
  val requiresAttachment: Boolean = false,
  val attachmentRequiredAfterDays: Int? = null,
  val requiresApproval: Boolean = true,
  val eligibleEmploymentStatuses: Set<String> = setOf("PKWTT", "PKWT", "PROBATION"),
  val effectiveFrom: AttendanceDate,
  val effectiveTo: AttendanceDate? = null,
  val referencedByTransactionsCount: Int = 0,
)

data class LeavePolicyFoundation(
  val id: String,
  val tenantId: String,
  val leaveTypeId: String,
  val version: Int,
  val policyName: String,
  val sourceTier: LeavePolicySourceTier,
  val sourceReference: String,
  val effectiveFrom: AttendanceDate,
  val effectiveTo: AttendanceDate? = null,
  val minTenureMonths: Int = 0,
  val maxConsecutiveDays: Int? = null,
  val minNoticeDays: Int = 0,
  val includeWeekends: Boolean = false,
  val includePublicHolidays: Boolean = false,
  val allowHalfDay: Boolean = false,
  val allowNegativeBalance: Boolean = false,
  val reserveOnSubmit: Boolean = true,
  val requiresAttachment: Boolean = false,
  val requiresApproval: Boolean = true,
  val allowPastDateRequests: Boolean = false,
  val maxPastDays: Int = 0,
  val eligibleEmploymentStatuses: Set<String> = setOf("PKWTT", "PKWT", "PROBATION"),
  val entitlementReference: String? = null,
  val accrualReference: String? = null,
  val carryOverReference: String? = null,
  val expirationReference: String? = null,
  val legalVerificationStatus: LeaveLegalVerificationStatus = LeaveLegalVerificationStatus.NEEDS_LEGAL_CONFIGURATION,
  val maxAttachmentBytes: Long = 5L * 1024L * 1024L,
  val allowedAttachmentExtensions: Set<String> = setOf("pdf", "jpg", "jpeg", "png"),
)

data class LeaveDocumentRecord(
  val id: String,
  val tenantId: String,
  val leaveRequestId: String,
  val employeeId: String,
  val fileName: String,
  val extension: String,
  val mimeType: String,
  val sizeBytes: Long,
  val storagePath: String, // strictly private: leave-attachments/{tenantId}/{employeeId}/{requestId}/...
  val sha256Hash: String,
  val isPrivate: Boolean = true,
  val isActive: Boolean = true,
  val replacedByDocumentId: String? = null,
  val uploadedByUserId: String,
  val uploadedAtEpochMs: Long,
)

data class LeaveApprovalStepRecord(
  val levelNo: Int,
  val approverRole: String,
  val approverUserId: String? = null,
  val delegatedFromUserId: String? = null,
  val decision: String = "PENDING", // PENDING, APPROVED, REJECTED, NEEDS_REVISION, CANCEL_APPROVED, CANCEL_REJECTED
  val comment: String = "",
  val decidedAtEpochMs: Long? = null,
)

data class LeaveDelegationRule(
  val id: String,
  val tenantId: String,
  val delegatorUserId: String,
  val delegateUserId: String,
  val delegatorRoleCode: String,
  val startDate: AttendanceDate,
  val endDate: AttendanceDate,
  val applicableModules: Set<String> = setOf("LEAVE"),
  val isActive: Boolean = true,
)

data class LeaveStatusHistoryEntry(
  val id: String,
  val tenantId: String,
  val leaveRequestId: String,
  val previousStatus: LeaveLifecycleStatus?,
  val newStatus: LeaveLifecycleStatus,
  val actorUserId: String,
  val actorRole: String,
  val comment: String,
  val idempotencyKey: String? = null,
  val transitionedAtEpochMs: Long,
)

data class LeaveBalanceIntegrationRef(
  val id: String,
  val tenantId: String,
  val leaveRequestId: String,
  val employeeId: String,
  val leaveTypeId: String,
  val linkedTransactionId: String? = null,
  val reservedUnits: Double = 0.0,
  val consumedUnits: Double = 0.0,
  val releasedUnits: Double = 0.0,
  val contractStatus: LeaveBalanceContractStatus = LeaveBalanceContractStatus.NOT_REQUIRED,
  val idempotencyKey: String,
)

data class LeaveBalanceSummarySnapshot(
  val leaveTypeId: String,
  val leaveTypeCode: String,
  val leaveTypeName: String,
  val usesBalance: Boolean,
  val totalQuota: Double?,
  val permanentUsed: Double?,
  val pendingReserved: Double?,
  val availableBalance: Double?,
  val hasLedgerData: Boolean,
)

data class LeaveManagedRequest(
  val id: String,
  val requestNumber: String,
  val tenantId: String,
  val employeeId: String,
  val employeeName: String,
  val employmentStatus: String,
  val branchId: String?,
  val departmentId: String?,
  val departmentName: String,
  val leaveTypeId: String,
  val leaveTypeCode: String,
  val leaveTypeName: String,
  val startDate: AttendanceDate,
  val endDate: AttendanceDate,
  val halfDayPeriod: HalfDayPeriod = HalfDayPeriod.FULL_DAY,
  val durationUnits: Double,
  val workingDaysCount: Int,
  val reason: String,
  val additionalNote: String = "",
  val delegateName: String = "",
  val status: LeaveLifecycleStatus,
  val currentApprovalLevel: Int = 1,
  val requiredApprovalLevels: List<String> = listOf("MANAGER", "HR_ADMIN"),
  val approvalSteps: List<LeaveApprovalStepRecord> = emptyList(),
  val decisionNote: String = "",
  val rejectionReason: String = "",
  val cancellationReason: String = "",
  val documents: List<LeaveDocumentRecord> = emptyList(),
  val balanceRefId: String? = null,
  val attendanceSyncStatus: LeaveAttendanceSyncStatus = LeaveAttendanceSyncStatus.NOT_APPLICABLE,
  val attendanceSyncedAtEpochMs: Long? = null,
  val revisionNumber: Int = 1,
  val version: Int = 1,
  val idempotencyKey: String,
  val createdByUserId: String,
  val submittedAtEpochMs: Long,
  val updatedAtEpochMs: Long,
)

data class LeaveCalendarViewItem(
  val id: String,
  val date: AttendanceDate,
  val leaveRequestId: String?,
  val employeeId: String?,
  val leaveTypeId: String?,
  val branchId: String?,
  val departmentId: String?,
  val status: LeaveLifecycleStatus?,
  val displayLabel: String,
  val isHoliday: Boolean = false,
  val isPrivacyMasked: Boolean = true,
  val isOwn: Boolean = false,
)

data class LeaveAuditLogEntry(
  val id: String,
  val tenantId: String,
  val entityType: String,
  val entityId: String?,
  val action: String,
  val actorUserId: String,
  val actorRole: String,
  val summary: String,
  val createdAtEpochMs: Long,
)

data class LeaveNotificationEvent(
  val dedupKey: String,
  val tenantId: String,
  val recipientEmployeeId: String,
  val requestId: String,
  val eventType: String,
  val title: String,
  val body: String,
  val createdAtEpochMs: Long,
)

data class LeaveDashboardSummary(
  val totalRequests: Int = 0,
  val draftCount: Int = 0,
  val pendingCount: Int = 0,
  val needsRevisionCount: Int = 0,
  val approvedCount: Int = 0,
  val rejectedCount: Int = 0,
  val cancelledOrWithdrawnCount: Int = 0,
  val upcomingApprovedCount: Int = 0,
  val requestsByType: Map<String, Int> = emptyMap(),
  val requestsByDepartment: Map<String, Int> = emptyMap(),
  val needsLegalConfigCount: Int = 0,
)

data class LeaveEngineState(
  val leaveTypes: List<LeaveTypeConfig> = emptyList(),
  val policies: List<LeavePolicyFoundation> = emptyList(),
  val requests: List<LeaveManagedRequest> = emptyList(),
  val statusHistory: List<LeaveStatusHistoryEntry> = emptyList(),
  val balanceRefs: Map<String, LeaveBalanceIntegrationRef> = emptyMap(),
  val legacyTransactions: List<LeaveTransaction> = emptyList(),
  val holidays: Map<AttendanceDate, String> = emptyMap(),
  val auditLogs: List<LeaveAuditLogEntry> = emptyList(),
  val notifications: List<LeaveNotificationEvent> = emptyList(),
  val approvalLevelsByTenant: Map<String, List<String>> = emptyMap(),
  val delegations: List<LeaveDelegationRule> = emptyList(),
  val activeOvertimeConflictDates: Set<String> = emptySet(), // key: "tenantId|employeeId|YYYY-MM-DD"
  val attendanceExcusedDates: Set<String> = emptySet(), // key: "tenantId|employeeId|YYYY-MM-DD"
)
