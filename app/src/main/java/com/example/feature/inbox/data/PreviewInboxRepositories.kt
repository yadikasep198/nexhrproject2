package com.example.feature.inbox.data

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.inbox.domain.Announcement
import com.example.feature.inbox.domain.AnnouncementAttachment
import com.example.feature.inbox.domain.AnnouncementAudience
import com.example.feature.inbox.domain.AnnouncementAudienceScope
import com.example.feature.inbox.domain.AnnouncementRepository
import com.example.feature.inbox.domain.DevicePushToken
import com.example.feature.inbox.domain.InboxSecurityRules
import com.example.feature.inbox.domain.NotificationCategory
import com.example.feature.inbox.domain.NotificationItem
import com.example.feature.inbox.domain.NotificationPreference
import com.example.feature.inbox.domain.NotificationPreferenceRepository
import com.example.feature.inbox.domain.NotificationRepository
import com.example.feature.inbox.domain.NotificationStatus
import com.example.feature.inbox.domain.NotificationTarget
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Supabase DTOs for PHASE UI-01F Inbox tables.
 * Never log raw push tokens, credentials, or private document payloads.
 */
data class NotificationDto(
  val id: String,
  val tenant_id: String,
  val recipient_employee_id: String,
  val title: String,
  val body: String,
  val category: String,
  val status: String,
  val timestamp_label: String,
  val target_type: String = "NONE",
  val target_ref_id: String? = null,
  val required_permission: String? = null,
)

data class AnnouncementDto(
  val id: String,
  val tenant_id: String,
  val title: String,
  val summary: String,
  val full_content: String,
  val author_name: String,
  val author_role: String,
  val published_at_label: String,
  val valid_period_label: String,
  val audience_scope: String,
  val audience_label: String,
  val target_branch_id: String? = null,
  val target_department_id: String? = null,
  val must_read: Boolean = false,
  val is_acknowledged: Boolean = false,
)

fun NotificationDto.toDomain(): NotificationItem {
  val cat = runCatching { NotificationCategory.valueOf(category.uppercase()) }.getOrDefault(NotificationCategory.HR_IMPORTANT)
  val st = runCatching { NotificationStatus.valueOf(status.uppercase()) }.getOrDefault(NotificationStatus.UNREAD)
  val target =
    when (target_type.uppercase()) {
      "PAYSLIP" -> NotificationTarget.Payslip
      "LEAVE_DETAIL" -> NotificationTarget.LeaveDetail(target_ref_id.orEmpty())
      "ATTENDANCE" -> NotificationTarget.AttendanceOverview
      "OVERTIME" -> NotificationTarget.OvertimeTab
      "CORRECTION" -> NotificationTarget.CorrectionTab
      "DOCUMENT" -> NotificationTarget.DocumentCenter(target_ref_id)
      "PROFILE" -> NotificationTarget.Profile
      "ANNOUNCEMENT" -> NotificationTarget.AnnouncementDetail(target_ref_id.orEmpty())
      "OKR" -> NotificationTarget.OkrModal
      "BENEFIT" -> NotificationTarget.Benefits
      else -> NotificationTarget.None
    }
  return NotificationItem(
    id = id,
    tenantId = tenant_id,
    recipientEmployeeId = recipient_employee_id,
    title = title,
    body = body,
    category = cat,
    status = st,
    timestampLabel = timestamp_label,
    target = target,
    requiredPermission = required_permission,
    isPreviewData = false,
  )
}

/**
 * Preview development repositories for PHASE UI-01F.
 * Explicitly marked `isPreviewData = true` — NOT production Supabase data.
 */
class PreviewNotificationRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
  private val employeeId: String = AttendancePreviewSeed.EMPLOYEE_ID,
) : NotificationRepository {
  private val mutex = Mutex()

  private val items =
    mutableListOf(
      NotificationItem(
        id = "msg-1",
        tenantId = tenantId,
        recipientEmployeeId = employeeId,
        title = "Slip Gaji Desember 2026 Terbit",
        body = "Rincian gaji dan potongan simulasi bulan Desember siap dilihat.",
        category = NotificationCategory.PAYSLIP,
        status = NotificationStatus.UNREAD,
        timestampLabel = "25 Des • 09:00",
        target = NotificationTarget.Payslip,
        requiredPermission = "PAYSLIP_READ",
      ),
      NotificationItem(
        id = "msg-2",
        tenantId = tenantId,
        recipientEmployeeId = employeeId,
        title = "Pengajuan Cuti Tahunan Menunggu",
        body = "Pengajuan cuti 29–31 Des 2026 menunggu tinjauan Siti Rahmawati.",
        category = NotificationCategory.LEAVE_REQUEST,
        status = NotificationStatus.UNREAD,
        timestampLabel = "26 Des • 14:22",
        target = NotificationTarget.LeaveDetail("lr-1"),
        requiredPermission = "LEAVE_READ",
      ),
      NotificationItem(
        id = "msg-3",
        tenantId = tenantId,
        recipientEmployeeId = employeeId,
        title = "Pengingat Kontrak PKWT",
        body = "2 karyawan memiliki kontrak berakhir dalam 30 hari ke depan.",
        category = NotificationCategory.CONTRACT_REMINDER,
        status = NotificationStatus.UNREAD,
        timestampLabel = "26 Des • 08:15",
        target = NotificationTarget.DocumentCenter(),
        requiredPermission = "DOCUMENT_READ",
      ),
      NotificationItem(
        id = "msg-4",
        tenantId = tenantId,
        recipientEmployeeId = employeeId,
        title = "Evaluasi OKR Q4 Dibuka",
        body = "Segera lengkapi capaian Key Results sebelum akhir Desember.",
        category = NotificationCategory.OKR_REMINDER,
        status = NotificationStatus.READ,
        timestampLabel = "20 Des • 10:00",
        target = NotificationTarget.OkrModal,
      ),
      NotificationItem(
        id = "msg-5",
        tenantId = tenantId,
        recipientEmployeeId = employeeId,
        title = "Perubahan Jadwal Shift",
        body = "Jadwal shift reguler Anda pada 18 Des disesuaikan menjadi Shift Malam.",
        category = NotificationCategory.SHIFT_CHANGE,
        status = NotificationStatus.READ,
        timestampLabel = "15 Des • 16:45",
        target = NotificationTarget.AttendanceOverview,
      ),
      NotificationItem(
        id = "msg-6",
        tenantId = tenantId,
        recipientEmployeeId = employeeId,
        title = "Pengajuan Lembur Disetujui",
        body = "Lembur 22 Des 2026 (2j 30m) telah disetujui oleh Siti Rahmawati.",
        category = NotificationCategory.OVERTIME_APPROVED,
        status = NotificationStatus.READ,
        timestampLabel = "23 Des • 09:18",
        target = NotificationTarget.OvertimeTab,
      ),
    )

  override suspend fun getNotifications(
    category: NotificationCategory?,
    page: Int,
    pageSize: Int,
  ): Result<List<NotificationItem>> =
    mutex.withLock {
      val filtered =
        items.filter {
          it.status != NotificationStatus.ARCHIVED && (category == null || it.category == category)
        }
      val from = (page * pageSize).coerceAtMost(filtered.size)
      val to = (from + pageSize).coerceAtMost(filtered.size)
      Result.success(filtered.subList(from, to))
    }

  override suspend fun getUnreadCount(): Result<Int> =
    mutex.withLock { Result.success(items.count { it.status == NotificationStatus.UNREAD }) }

  override suspend fun markAsRead(notificationId: String): Result<NotificationItem> =
    mutex.withLock {
      val idx = items.indexOfFirst { it.id == notificationId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Notifikasi tidak ditemukan."))
      val updated = items[idx].copy(status = NotificationStatus.READ)
      items[idx] = updated
      Result.success(updated)
    }

  override suspend fun markAllAsRead(): Result<Int> =
    mutex.withLock {
      var changed = 0
      items.indices.forEach { i ->
        if (items[i].status == NotificationStatus.UNREAD) {
          items[i] = items[i].copy(status = NotificationStatus.READ)
          changed++
        }
      }
      Result.success(changed)
    }

  override suspend fun archiveNotification(notificationId: String): Result<Unit> =
    mutex.withLock {
      val idx = items.indexOfFirst { it.id == notificationId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Notifikasi tidak ditemukan."))
      items[idx] = items[idx].copy(status = NotificationStatus.ARCHIVED)
      Result.success(Unit)
    }
}

class PreviewAnnouncementRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
) : AnnouncementRepository {
  private val mutex = Mutex()
  private val announcements =
    mutableListOf(
      Announcement(
        id = "ann-1",
        tenantId = tenantId,
        title = "Pengumuman Libur Akhir Tahun 2026",
        summary = "Operasional kantor libur pada 25 Des 2026 dan 1 Jan 2027. Tim piket mengikuti jadwal shift yang tercantum.",
        fullContent =
          "Sehubungan dengan libur nasional akhir tahun, operasional kantor PT Nusantara Digital Grup ditutup pada tanggal 25 Desember 2026 dan 1 Januari 2027.\n\nTim infrastruktur dan dukungan layanan yang terjadwal piket tetap mengikuti jadwal shift lintas hari yang telah ditetapkan pada menu Kalender & Shift.",
        authorName = "Dina Aulia",
        authorRole = "HR Manager",
        publishedAtLabel = "18 Des 2026 • 11:00",
        validPeriodLabel = "18 Des 2026 – 02 Jan 2027",
        audience = AnnouncementAudience(AnnouncementAudienceScope.COMPANY, "Seluruh Perusahaan"),
        mustRead = true,
        attachments = listOf(AnnouncementAttachment("aa-1", "Memo_Libur_Akhir_Tahun_2026.pdf", "420 KB")),
      ),
      Announcement(
        id = "ann-2",
        tenantId = tenantId,
        title = "Pembaruan Kebijakan Klaim Kesehatan",
        summary = "Mulai Januari 2027, unggahan kuitansi rawat jalan dilakukan maksimal 14 hari kalender sejak tanggal layanan.",
        fullContent =
          "Efektif 1 Januari 2027, seluruh pengajuan klaim rawat jalan wajib melampirkan kuitansi asli serta resume medis dalam waktu maksimal 14 hari kalender setelah tanggal kunjungan.",
        authorName = "People & Culture",
        authorRole = "HR Operations",
        publishedAtLabel = "12 Des 2026 • 15:30",
        validPeriodLabel = "Mulai 01 Jan 2027",
        audience = AnnouncementAudience(AnnouncementAudienceScope.BRANCH, "Jakarta HQ", targetBranchId = "wp-jakarta-hq"),
        mustRead = false,
      ),
      Announcement(
        id = "ann-3-other-dept",
        tenantId = tenantId,
        title = "Rapat Internal Keuangan Q1",
        summary = "Khusus divisi Finance & Payroll.",
        fullContent = "Agenda rekonsiliasi pajak tahunan.",
        authorName = "Reza Pratama",
        authorRole = "Payroll Specialist",
        publishedAtLabel = "21 Des 2026 • 09:00",
        validPeriodLabel = "Desember 2026",
        audience = AnnouncementAudience(AnnouncementAudienceScope.DEPARTMENT, "Finance", targetDepartmentId = "dept-finance"),
        mustRead = false,
      ),
    )

  override suspend fun getAnnouncementsForEmployee(
    tenantId: String,
    branchId: String,
    departmentId: String,
    groups: Set<String>,
  ): Result<List<Announcement>> =
    mutex.withLock {
      Result.success(
        announcements.filter {
          InboxSecurityRules.isAnnouncementVisibleToEmployee(
            announcement = it,
            employeeTenantId = tenantId,
            employeeBranchId = branchId,
            employeeDepartmentId = departmentId,
            employeeGroups = groups,
          )
        }
      )
    }

  override suspend fun acknowledgeAnnouncement(announcementId: String): Result<Announcement> =
    mutex.withLock {
      val idx = announcements.indexOfFirst { it.id == announcementId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Pengumuman tidak ditemukan."))
      val updated = announcements[idx].copy(isAcknowledged = true)
      announcements[idx] = updated
      Result.success(updated)
    }
}

class PreviewNotificationPreferenceRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
  private val employeeId: String = AttendancePreviewSeed.EMPLOYEE_ID,
) : NotificationPreferenceRepository {
  private var current = NotificationPreference(tenantId, employeeId)
  private var lastToken: DevicePushToken? = null

  override suspend fun getPreferences(): Result<NotificationPreference> = Result.success(current)

  override suspend fun updatePreferences(preference: NotificationPreference): Result<NotificationPreference> {
    current = preference
    return Result.success(current)
  }

  override suspend fun registerDeviceToken(token: DevicePushToken): Result<DevicePushToken> {
    // Intentionally marked false — never claim push delivery guaranteed in Preview mode.
    val stored = token.copy(isRegisteredOnServer = false)
    lastToken = stored
    return Result.success(stored)
  }
}
