package com.example.feature.leave.presentation.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.employee.NexLeaveBalance
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.leave.domain.model.LeaveBalance
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.presentation.components.LeaveRequestSummaryCard
import com.example.feature.leave.presentation.components.leaveAccentColor
import kotlin.math.roundToInt

/**
 * Tab 1 — Ringkasan (Exact visual replica of Screenshot 4 "Cuti & Izin").
 * 2x2 balance grid -> full-width emerald pill CTA -> "Pengajuan Terbaru" + "Semua >" -> cards.
 */
@Composable
fun LeaveOverviewScreen(
  balances: List<LeaveBalance>,
  recentRequests: List<LeaveRequest>,
  onCreateRequestClick: () -> Unit,
  onViewAllClick: () -> Unit,
  onRequestClick: (LeaveRequest) -> Unit,
  modifier: Modifier = Modifier,
) {
  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    if (balances.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum ada kuota cuti",
          message = "Hubungi HR Admin tenant untuk mengaktifkan jenis dan saldo cuti.",
          modifier = Modifier.padding(top = 24.dp),
        )
      }
    } else {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium)) {
          balances.chunked(2).forEach { pair ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
            ) {
              pair.forEach { balance ->
                NexLeaveBalance(
                  title = balance.leaveTypeName,
                  available = balance.availableBalance.roundToInt(),
                  total = balance.totalQuota.roundToInt(),
                  accentColor = leaveAccentColor(balance.accentColorKey),
                  modifier = Modifier.weight(1f).testTag("leave_balance_${balance.leaveTypeId}"),
                )
              }
              if (pair.size == 1) {
                Spacer(modifier = Modifier.weight(1f))
              }
            }
          }
        }
      }
    }

    item {
      Spacer(modifier = Modifier.height(2.dp))
      NexPrimaryButton(
        text = "Buat Pengajuan Cuti / Izin",
        onClick = onCreateRequestClick,
        leadingIcon = Icons.Rounded.Add,
        modifier = Modifier.fillMaxWidth(),
        testTag = "leave_create_button",
      )
    }

    item {
      Spacer(modifier = Modifier.height(4.dp))
      NexSectionHeader(
        title = "Pengajuan Terbaru",
        actionText = "Semua",
        onActionClick = onViewAllClick,
      )
    }

    if (recentRequests.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum ada pengajuan",
          message = "Riwayat pengajuan cuti dan izin terbaru akan tampil di sini.",
        )
      }
    } else {
      items(recentRequests, key = { it.id }) { req ->
        LeaveRequestSummaryCard(
          request = req,
          onClick = { onRequestClick(req) },
        )
      }
    }
  }
}
