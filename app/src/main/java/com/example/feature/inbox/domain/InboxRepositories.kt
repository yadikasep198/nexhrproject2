package com.example.feature.inbox.domain

interface NotificationRepository {
  suspend fun getNotifications(
    category: NotificationCategory? = null,
    page: Int = 0,
    pageSize: Int = 20,
  ): Result<List<NotificationItem>>

  suspend fun getUnreadCount(): Result<Int>
  suspend fun markAsRead(notificationId: String): Result<NotificationItem>
  suspend fun markAllAsRead(): Result<Int>
  suspend fun archiveNotification(notificationId: String): Result<Unit>
}

interface AnnouncementRepository {
  suspend fun getAnnouncementsForEmployee(
    tenantId: String,
    branchId: String,
    departmentId: String,
    groups: Set<String>,
  ): Result<List<Announcement>>

  suspend fun acknowledgeAnnouncement(announcementId: String): Result<Announcement>
}

interface NotificationPreferenceRepository {
  suspend fun getPreferences(): Result<NotificationPreference>
  suspend fun updatePreferences(preference: NotificationPreference): Result<NotificationPreference>
  suspend fun registerDeviceToken(token: DevicePushToken): Result<DevicePushToken>
}
