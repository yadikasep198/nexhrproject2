package com.example.feature.inbox.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.inbox.data.PreviewAnnouncementRepository
import com.example.feature.inbox.data.PreviewNotificationRepository
import com.example.feature.inbox.domain.Announcement
import com.example.feature.inbox.domain.AnnouncementRepository
import com.example.feature.inbox.domain.InboxSecurityRules
import com.example.feature.inbox.domain.NotificationCategory
import com.example.feature.inbox.domain.NotificationItem
import com.example.feature.inbox.domain.NotificationRepository
import com.example.feature.inbox.domain.NotificationStatus
import com.example.feature.inbox.domain.NotificationTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class InboxUiState(
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
  val notifications: List<NotificationItem> = emptyList(),
  val announcements: List<Announcement> = emptyList(),
  val selectedCategory: NotificationCategory? = null,
  val unreadCount: Int = 0,
  val selectedNotification: NotificationItem? = null,
  val selectedAnnouncement: Announcement? = null,
  val lastUpdatedLabel: String = "Baru saja • Pratinjau",
  val feedbackMessage: String? = null,
  val isPreviewData: Boolean = true,
)

class InboxViewModel(
  private val notificationRepository: NotificationRepository = PreviewNotificationRepository(),
  private val announcementRepository: AnnouncementRepository = PreviewAnnouncementRepository(),
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
  private val employeeId: String = AttendancePreviewSeed.EMPLOYEE_ID,
  private val branchId: String = "wp-jakarta-hq",
  private val departmentId: String = "dept-product-design",
  private val grantedPermissions: Set<String> =
    setOf("PAYSLIP_READ", "LEAVE_READ", "DOCUMENT_READ", "BENEFIT_READ"),
) : ViewModel() {

  private val _uiState = MutableStateFlow(InboxUiState())
  val uiState: StateFlow<InboxUiState> = _uiState.asStateFlow()

  init {
    refresh()
  }

  fun refresh() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val notifResult = notificationRepository.getNotifications(category = _uiState.value.selectedCategory)
      val unreadResult = notificationRepository.getUnreadCount()
      val annResult =
        announcementRepository.getAnnouncementsForEmployee(
          tenantId = tenantId,
          branchId = branchId,
          departmentId = departmentId,
          groups = setOf("PRODUCT"),
        )
      notifResult
        .onSuccess { list ->
          _uiState.update {
            it.copy(
              isLoading = false,
              errorMessage = null,
              notifications = list,
              unreadCount = unreadResult.getOrDefault(list.count { n -> n.isUnread }),
              announcements = annResult.getOrDefault(emptyList()),
              lastUpdatedLabel = "Baru saja • Pratinjau",
            )
          }
        }
        .onFailure { error ->
          _uiState.update {
            it.copy(
              isLoading = false,
              errorMessage = error.localizedMessage ?: "Gagal memuat kotak masuk.",
            )
          }
        }
    }
  }

  fun filterByCategory(category: NotificationCategory?) {
    _uiState.update { it.copy(selectedCategory = category) }
    refresh()
  }

  /**
   * Marks notification as read ONLY after repository confirms success.
   * Never drops unread badge optimistically without rollback on server failure.
   */
  fun openNotification(
    item: NotificationItem,
    onNavigateTarget: (NotificationTarget) -> Unit = {},
  ) {
    viewModelScope.launch {
      if (item.isUnread) {
        notificationRepository
          .markAsRead(item.id)
          .onSuccess { updated ->
            val refreshedUnread = notificationRepository.getUnreadCount().getOrDefault(_uiState.value.unreadCount)
            _uiState.update { state ->
              state.copy(
                notifications = state.notifications.map { if (it.id == updated.id) updated else it },
                unreadCount = refreshedUnread,
                selectedNotification = updated,
              )
            }
          }
          .onFailure { error ->
            _uiState.update {
              it.copy(
                feedbackMessage = error.localizedMessage ?: "Gagal memperbarui status baca.",
                selectedNotification = item,
              )
            }
          }
      } else {
        _uiState.update { it.copy(selectedNotification = item) }
      }
    }
  }

  fun navigateNotificationTarget(
    item: NotificationItem,
    onNavigateTarget: (NotificationTarget) -> Unit,
  ) {
    if (!InboxSecurityRules.canOpenNotificationTarget(item, tenantId, employeeId, grantedPermissions)) {
      _uiState.update {
        it.copy(feedbackMessage = "Anda tidak memiliki izin akses untuk membuka tautan ini.")
      }
      return
    }
    _uiState.update { it.copy(selectedNotification = null) }
    onNavigateTarget(item.target)
  }

  fun dismissNotificationDetail() = _uiState.update { it.copy(selectedNotification = null) }

  fun markAllAsRead() {
    viewModelScope.launch {
      notificationRepository
        .markAllAsRead()
        .onSuccess { count ->
          val unread = notificationRepository.getUnreadCount().getOrDefault(0)
          _uiState.update { state ->
            state.copy(
              notifications = state.notifications.map { it.copy(status = NotificationStatus.READ) },
              unreadCount = unread,
              feedbackMessage =
                if (count > 0) "$count notifikasi ditandai dibaca (pratinjau lokal)."
                else "Semua notifikasi sudah dibaca.",
            )
          }
        }
        .onFailure { error ->
          _uiState.update {
            it.copy(feedbackMessage = error.localizedMessage ?: "Gagal menandai semua notifikasi.")
          }
        }
    }
  }

  fun archiveNotification(notificationId: String) {
    viewModelScope.launch {
      notificationRepository
        .archiveNotification(notificationId)
        .onSuccess {
          val unread = notificationRepository.getUnreadCount().getOrDefault(_uiState.value.unreadCount)
          _uiState.update { state ->
            state.copy(
              notifications = state.notifications.filterNot { it.id == notificationId },
              unreadCount = unread,
              selectedNotification = null,
              feedbackMessage = "Notifikasi disembunyikan dari kotak masuk (pratinjau lokal).",
            )
          }
        }
        .onFailure { error ->
          _uiState.update {
            it.copy(feedbackMessage = error.localizedMessage ?: "Tidak dapat mengarsipkan notifikasi.")
          }
        }
    }
  }

  fun openAnnouncement(announcement: Announcement) {
    _uiState.update { it.copy(selectedAnnouncement = announcement) }
  }

  fun acknowledgeAnnouncement(announcementId: String) {
    viewModelScope.launch {
      announcementRepository
        .acknowledgeAnnouncement(announcementId)
        .onSuccess { updated ->
          _uiState.update { state ->
            state.copy(
              announcements = state.announcements.map { if (it.id == updated.id) updated else it },
              selectedAnnouncement = updated,
              feedbackMessage = "Pengumuman ditandai sudah dibaca (pratinjau lokal).",
            )
          }
        }
    }
  }

  fun dismissAnnouncementDetail() = _uiState.update { it.copy(selectedAnnouncement = null) }
  fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null) }
}
