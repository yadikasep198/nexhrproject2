package com.example.feature.inbox.domain

import com.example.feature.attendance.domain.SyncStatus

/** All employee-facing notification categories defined in PHASE UI-01F. */
enum class NotificationCategory(val label: String) {
  PAYSLIP("Payroll"),
  LEAVE_REQUEST("Pengajuan Cuti"),
  LEAVE_APPROVED("Persetujuan Cuti"),
  LEAVE_REJECTED("Penolakan Cuti"),
  CONTRACT_REMINDER("Kontrak"),
  PROBATION_REMINDER("Probation"),
  COMPANY_ANNOUNCEMENT("Pengumuman"),
  SHIFT_CHANGE("Jadwal Shift"),
  OVERTIME_REQUEST("Lembur"),
  OVERTIME_APPROVED("Persetujuan Lembur"),
  ATTENDANCE_CORRECTION("Koreksi Absensi"),
  OKR_REMINDER("Performa"),
  NEW_DOCUMENT("Dokumen"),
  BENEFIT_INFO("Benefit"),
  HR_IMPORTANT("HR"),
}

enum class NotificationStatus(val label: String) {
  UNREAD("Belum Dibaca"),
  READ("Dibaca"),
  ARCHIVED("Diarsipkan"),
}

/**
 * Typed safe deep-link targets. Client MUST validate user permission & tenant ownership
 * before opening any destination — never blindly navigate from raw URLs.
 */
sealed interface NotificationTarget {
  data object Payslip : NotificationTarget
  data class LeaveDetail(val requestId: String) : NotificationTarget
  data object AttendanceOverview : NotificationTarget
  data object OvertimeTab : NotificationTarget
  data object CorrectionTab : NotificationTarget
  data class DocumentCenter(val documentId: String? = null) : NotificationTarget
  data object Profile : NotificationTarget
  data class AnnouncementDetail(val announcementId: String) : NotificationTarget
  data object OkrModal : NotificationTarget
  data object Benefits : NotificationTarget
  data object None : NotificationTarget
}

data class NotificationItem(
  val id: String,
  val tenantId: String,
  val recipientEmployeeId: String,
  val title: String,
  val body: String,
  val category: NotificationCategory,
  val status: NotificationStatus,
  val timestampLabel: String,
  val target: NotificationTarget = NotificationTarget.None,
  val requiredPermission: String? = null,
  val canDeleteFromView: Boolean = true,
  val syncStatus: SyncStatus = SyncStatus.SYNCED,
  val isPreviewData: Boolean = true,
) {
  val isUnread: Boolean get() = status == NotificationStatus.UNREAD
}

enum class AnnouncementAudienceScope(val label: String) {
  COMPANY("Seluruh Perusahaan"),
  BRANCH("Cabang"),
  DEPARTMENT("Departemen"),
  EMPLOYEE_GROUP("Kelompok Karyawan"),
}

data class AnnouncementAudience(
  val scope: AnnouncementAudienceScope,
  val targetLabel: String,
  val targetBranchId: String? = null,
  val targetDepartmentId: String? = null,
  val targetGroupCode: String? = null,
)

data class AnnouncementAttachment(
  val id: String,
  val fileName: String,
  val sizeLabel: String,
  val isPrivate: Boolean = true,
)

data class Announcement(
  val id: String,
  val tenantId: String,
  val title: String,
  val summary: String,
  val fullContent: String,
  val authorName: String,
  val authorRole: String,
  val publishedAtLabel: String,
  val validPeriodLabel: String,
  val audience: AnnouncementAudience,
  val mustRead: Boolean = false,
  val isAcknowledged: Boolean = false,
  val attachments: List<AnnouncementAttachment> = emptyList(),
  val isPreviewData: Boolean = true,
)

data class NotificationPreference(
  val tenantId: String,
  val employeeId: String,
  val pushEnabled: Boolean = true,
  val emailEnabled: Boolean = true,
  val payrollAlerts: Boolean = true,
  val leaveAndApprovalAlerts: Boolean = true,
  val shiftReminders: Boolean = true,
  val announcementAlerts: Boolean = true,
)

/**
 * Push token contract. Transport may optionally use FCM in production,
 * while primary authorization, storage, and audit remain in Supabase.
 */
data class DevicePushToken(
  val token: String,
  val platform: String = "android",
  val deviceLabel: String,
  val updatedAtLabel: String,
  val isRegisteredOnServer: Boolean = false,
)

/** Validates announcement audience & deep-link security before displaying or navigating. */
object InboxSecurityRules {

  fun isAnnouncementVisibleToEmployee(
    announcement: Announcement,
    employeeTenantId: String,
    employeeBranchId: String,
    employeeDepartmentId: String,
    employeeGroups: Set<String>,
  ): Boolean {
    if (announcement.tenantId != employeeTenantId) return false
    val audience = announcement.audience
    return when (audience.scope) {
      AnnouncementAudienceScope.COMPANY -> true
      AnnouncementAudienceScope.BRANCH -> audience.targetBranchId == employeeBranchId
      AnnouncementAudienceScope.DEPARTMENT -> audience.targetDepartmentId == employeeDepartmentId
      AnnouncementAudienceScope.EMPLOYEE_GROUP ->
        audience.targetGroupCode != null && audience.targetGroupCode in employeeGroups
    }
  }

  fun canOpenNotificationTarget(
    notification: NotificationItem,
    activeTenantId: String,
    activeEmployeeId: String,
    grantedPermissions: Set<String>,
  ): Boolean {
    if (notification.tenantId != activeTenantId) return false
    if (notification.recipientEmployeeId != activeEmployeeId) return false
    val req = notification.requiredPermission ?: return true
    return req in grantedPermissions
  }

  fun validateRawDeepLink(rawRoute: String?): Boolean {
    if (rawRoute.isNullOrBlank()) return false
    // Reject arbitrary external URLs / javascript / file schemes
    return rawRoute.startsWith("nexhr://app/") &&
      !rawRoute.contains("..") &&
      !rawRoute.contains("javascript:", ignoreCase = true)
  }
}
