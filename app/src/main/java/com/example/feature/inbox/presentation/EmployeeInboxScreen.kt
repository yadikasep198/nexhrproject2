package com.example.feature.inbox.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.card.NexNotificationCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.model.DataViewState
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.inbox.domain.Announcement
import com.example.feature.inbox.domain.NotificationCategory
import com.example.feature.inbox.domain.NotificationTarget

/**
 * PHASE UI-01F Employee Inbox screen replicating Screenshot 5 (`Kotak Masuk`).
 * Uses UI-01B design tokens and components exclusively.
 */
@Composable
fun EmployeeInboxScreen(
  selectedTabId: String,
  dataViewState: DataViewState,
  onSelectTab: (String) -> Unit,
  onRefresh: () -> Unit,
  onOpenServices: (HomeModalDestination) -> Unit,
  onNavigateTarget: (NotificationTarget) -> Unit,
  onShowMessage: (String) -> Unit,
  inboxViewModel: InboxViewModel,
  modifier: Modifier = Modifier,
) {
  val inboxState by inboxViewModel.uiState.collectAsStateWithLifecycle()
  var showCategoryFilters by remember { mutableStateOf(false) }

  LaunchedEffect(inboxState.feedbackMessage) {
    val msg = inboxState.feedbackMessage
    if (msg != null) {
      onShowMessage(msg)
      inboxViewModel.clearFeedback()
    }
  }

  val isNotificationsTab = selectedTabId == "notifikasi"
  val tabs =
    listOf(
      NexTabItem(id = "notifikasi", label = "Notifikasi", badgeCount = inboxState.unreadCount),
      NexTabItem(id = "pengumuman", label = "Pengumuman"),
    )

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(
      title = "Kotak Masuk",
      onRefreshClick = {
        inboxViewModel.refresh()
        onRefresh()
      },
      onServicesClick = { onOpenServices(HomeModalDestination.ALL_SERVICES) },
    )

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("inbox_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      item {
        NexTabRow(
          tabs = tabs,
          selectedTabId = selectedTabId,
          onSelectTab = onSelectTab,
          trailingActionText = if (isNotificationsTab) "Tandai Dibaca" else null,
          onTrailingActionClick = if (isNotificationsTab) { { inboxViewModel.markAllAsRead() } } else null,
        )
      }

      if (isNotificationsTab) {
        item {
          AnimatedVisibility(visible = showCategoryFilters) {
            CategoryFilterChips(
              selectedCategory = inboxState.selectedCategory,
              onSelectCategory = { inboxViewModel.filterByCategory(it) },
            )
          }
        }
      }

      when {
        dataViewState == DataViewState.LOADING || inboxState.isLoading -> item {
          NexLoadingState(message = "Memuat kotak masuk...")
        }

        dataViewState == DataViewState.ERROR || inboxState.errorMessage != null -> item {
          NexErrorState(
            title = "Gagal memuat kotak masuk",
            message = inboxState.errorMessage ?: "Koneksi ke layanan belum tersedia.",
            onRetry = {
              inboxViewModel.refresh()
              onRefresh()
            },
          )
        }

        dataViewState == DataViewState.EMPTY -> item {
          NexEmptyState(
            title = if (isNotificationsTab) "Tidak Ada Notifikasi" else "Belum Ada Pengumuman",
            message =
              if (isNotificationsTab) "Notifikasi terbaru terkait gaji, cuti, dan kehadiran akan muncul di sini."
              else "Pengumuman perusahaan untuk cabang dan divisi Anda akan ditampilkan di sini.",
            icon = if (isNotificationsTab) Icons.Outlined.Inbox else Icons.Outlined.Campaign,
          )
        }

        isNotificationsTab -> {
          if (inboxState.notifications.isEmpty()) {
            item {
              NexEmptyState(
                title = "Tidak Ada Notifikasi",
                message =
                  if (inboxState.selectedCategory != null)
                    "Tidak ada notifikasi pada kategori ${inboxState.selectedCategory?.label}."
                  else "Semua kotak masuk notifikasi Anda bersih.",
                icon = Icons.Outlined.Inbox,
                actionText = if (inboxState.selectedCategory != null) "Tampilkan Semua" else null,
                onAction =
                  if (inboxState.selectedCategory != null) {
                    { inboxViewModel.filterByCategory(null) }
                  } else null,
              )
            }
          } else {
            items(inboxState.notifications, key = { it.id }) { item ->
              NexNotificationCard(
                title = item.title,
                body = item.body,
                timestamp = item.timestampLabel,
                isUnread = item.isUnread,
                onClick = { inboxViewModel.openNotification(item, onNavigateTarget) },
                modifier =
                  Modifier.testTag("inbox_notif_${item.id}").semantics {
                    contentDescription =
                      "${if (item.isUnread) "Belum dibaca, " else ""}${item.title}, ${item.timestampLabel}"
                  },
              )
            }
          }

          item {
            Spacer(modifier = Modifier.height(2.dp))
            Row(
              modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = inboxState.lastUpdatedLabel,
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextMuted,
              )
              Surface(
                modifier =
                  Modifier.minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(NexRadius.Pill))
                    .clickable(role = Role.Button) { showCategoryFilters = !showCategoryFilters }
                    .testTag("inbox_filter_toggle"),
                shape = RoundedCornerShape(NexRadius.Pill),
                color = if (inboxState.selectedCategory != null) NexColors.PrimaryContainer else NexColors.SurfaceVariant,
                border =
                  BorderStroke(
                    1.dp,
                    if (inboxState.selectedCategory != null) NexColors.PrimaryBorder else NexColors.Border,
                  ),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.FilterList,
                    contentDescription = "Filter kategori notifikasi",
                    tint = if (inboxState.selectedCategory != null) NexColors.Primary else NexColors.TextSecondary,
                    modifier = Modifier.size(14.dp),
                  )
                  Text(
                    text = inboxState.selectedCategory?.label ?: "Filter Kategori",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (inboxState.selectedCategory != null) NexColors.Primary else NexColors.TextSecondary,
                  )
                }
              }
            }
          }
        }

        else -> {
          if (inboxState.announcements.isEmpty()) {
            item {
              NexEmptyState(
                title = "Belum Ada Pengumuman",
                message = "Tidak ada pengumuman yang berlaku untuk cabang atau divisi Anda saat ini.",
                icon = Icons.Outlined.Campaign,
              )
            }
          } else {
            items(inboxState.announcements, key = { it.id }) { announcement ->
              AnnouncementCard(
                announcement = announcement,
                onClick = { inboxViewModel.openAnnouncement(announcement) },
              )
            }
            item {
              Text(
                text = "Hanya menampilkan pengumuman sesuai cakupan tenant, cabang, dan divisi Anda • ${inboxState.lastUpdatedLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextMuted,
                modifier = Modifier.padding(top = 4.dp),
              )
            }
          }
        }
      }
    }
  }

  val selectedNotification = inboxState.selectedNotification
  if (selectedNotification != null) {
    NotificationDetailBottomSheet(
      item = selectedNotification,
      onDismiss = inboxViewModel::dismissNotificationDetail,
      onOpenTarget = { inboxViewModel.navigateNotificationTarget(selectedNotification, onNavigateTarget) },
      onArchive = { inboxViewModel.archiveNotification(selectedNotification.id) },
    )
  }

  val selectedAnnouncement = inboxState.selectedAnnouncement
  if (selectedAnnouncement != null) {
    AnnouncementDetailBottomSheet(
      announcement = selectedAnnouncement,
      onDismiss = inboxViewModel::dismissAnnouncementDetail,
      onAcknowledge = { inboxViewModel.acknowledgeAnnouncement(selectedAnnouncement.id) },
    )
  }
}

@Composable
private fun CategoryFilterChips(
  selectedCategory: NotificationCategory?,
  onSelectCategory: (NotificationCategory?) -> Unit,
) {
  val quickCategories =
    listOf(
      null to "Semua",
      NotificationCategory.PAYSLIP to "Payroll",
      NotificationCategory.LEAVE_REQUEST to "Cuti",
      NotificationCategory.CONTRACT_REMINDER to "Kontrak",
      NotificationCategory.SHIFT_CHANGE to "Shift",
      NotificationCategory.OVERTIME_APPROVED to "Lembur",
      NotificationCategory.ATTENDANCE_CORRECTION to "Koreksi",
      NotificationCategory.OKR_REMINDER to "OKR",
      NotificationCategory.NEW_DOCUMENT to "Dokumen",
      NotificationCategory.BENEFIT_INFO to "Benefit",
      NotificationCategory.HR_IMPORTANT to "HR",
    )

  Row(
    modifier =
      Modifier.fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(top = 2.dp, bottom = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    quickCategories.forEach { (cat, label) ->
      val selected = selectedCategory == cat
      Surface(
        modifier =
          Modifier.minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(NexRadius.Pill))
            .clickable(role = Role.Button) { onSelectCategory(cat) }
            .testTag("inbox_cat_${cat?.name ?: "ALL"}"),
        shape = RoundedCornerShape(NexRadius.Pill),
        color = if (selected) NexColors.PrimaryContainer else NexColors.Surface,
        border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
      ) {
        Text(
          text = label,
          style =
            MaterialTheme.typography.labelMedium.copy(
              fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
          color = if (selected) NexColors.PrimaryDark else NexColors.TextSecondary,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
private fun AnnouncementCard(
  announcement: Announcement,
  onClick: () -> Unit,
) {
  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("inbox_ann_${announcement.id}"),
    backgroundColor =
      if (announcement.mustRead && !announcement.isAcknowledged) NexColors.PrimaryContainer
      else NexColors.Surface,
    borderColor =
      if (announcement.mustRead && !announcement.isAcknowledged) NexColors.PrimaryUnreadBorder
      else NexColors.Border,
    contentPadding = PaddingValues(14.dp),
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      NexStatusBadge(
        text = announcement.audience.targetLabel,
        style = NexBadgeStyle.Info,
      )
      when {
        announcement.mustRead && announcement.isAcknowledged ->
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.CheckCircle,
              contentDescription = "Sudah dibaca",
              tint = NexColors.Success,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = "Dikonfirmasi",
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
              color = NexColors.Success,
            )
          }

        announcement.mustRead ->
          NexStatusBadge(text = "Wajib Dibaca", style = NexBadgeStyle.Warning)
      }
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(
      text = announcement.title,
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
      text = announcement.summary,
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextSecondary,
      maxLines = 3,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(8.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "${announcement.authorName} • ${announcement.authorRole}",
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextMuted,
      )
      Text(
        text = announcement.publishedAtLabel,
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextMuted,
      )
    }
  }
}
