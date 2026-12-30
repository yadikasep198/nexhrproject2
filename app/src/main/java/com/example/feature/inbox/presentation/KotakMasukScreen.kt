package com.example.feature.inbox.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.card.NexNotificationCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.model.DataViewState
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.employee.presentation.NexUiState

@Composable
fun KotakMasukScreen(
  uiState: NexUiState,
  onSelectTab: (String) -> Unit,
  onMarkAllRead: () -> Unit,
  onMarkRead: (String) -> Unit,
  onRefresh: () -> Unit,
  onOpenServices: (HomeModalDestination) -> Unit,
  modifier: Modifier = Modifier,
) {
  val tabs =
    listOf(
      NexTabItem("notifikasi", "Notifikasi", badgeCount = uiState.unreadInboxCount),
      NexTabItem("pengumuman", "Pengumuman"),
    )

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(
      title = "Kotak Masuk",
      onRefreshClick = onRefresh,
      onServicesClick = { onOpenServices(HomeModalDestination.ALL_SERVICES) },
    )
    Box(modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 16.dp, vertical = 10.dp)) {
      NexTabRow(
        tabs = tabs,
        selectedTabId = uiState.inboxTabId,
        onSelectTab = onSelectTab,
        trailingActionText = if (uiState.inboxTabId == "notifikasi") "Tandai Dibaca" else null,
        onTrailingActionClick = if (uiState.inboxTabId == "notifikasi") onMarkAllRead else null,
      )
    }

    when (uiState.dataViewState) {
      DataViewState.LOADING -> NexLoadingState(modifier = Modifier.padding(top = 64.dp))
      DataViewState.ERROR ->
        NexErrorState(message = "Gagal memuat kotak masuk.", onRetry = onRefresh, modifier = Modifier.padding(top = 48.dp))
      DataViewState.EMPTY ->
        NexEmptyState(
          title = "Kotak masuk kosong",
          message = "Semua pemberitahuan HR, payroll, dan cuti akan tampil di sini.",
          icon = Icons.Outlined.NotificationsNone,
          modifier = Modifier.padding(top = 48.dp),
        )
      DataViewState.SUCCESS -> {
        val displayed =
          if (uiState.inboxTabId == "notifikasi") {
            uiState.inboxMessages.filter { !it.isAnnouncement }
          } else {
            uiState.inboxMessages.filter { it.isAnnouncement }
          }

        if (displayed.isEmpty()) {
          NexEmptyState(
            title = if (uiState.inboxTabId == "notifikasi") "Tidak ada notifikasi" else "Belum ada pengumuman",
            message = "Pembaruan realtime akan diaktifkan bersama Supabase Realtime.",
            icon = if (uiState.inboxTabId == "notifikasi") Icons.Outlined.NotificationsNone else Icons.Outlined.Campaign,
            modifier = Modifier.padding(top = 48.dp),
          )
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            items(displayed, key = { it.id }) { msg ->
              NexNotificationCard(
                title = msg.title,
                body = msg.body,
                timestamp = msg.timestamp,
                isUnread = msg.isUnread,
                onClick = { onMarkRead(msg.id) },
              )
            }
          }
        }
      }
    }
  }
}
