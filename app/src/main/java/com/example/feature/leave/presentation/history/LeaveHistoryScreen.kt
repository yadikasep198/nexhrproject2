package com.example.feature.leave.presentation.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.input.NexDropdownField
import com.example.core.designsystem.components.input.NexSearchField
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.domain.model.LeaveStatus
import com.example.feature.leave.domain.model.LeaveType
import com.example.feature.leave.presentation.LeaveHistoryFilterState
import com.example.feature.leave.presentation.components.LeaveRequestSummaryCard

/**
 * Tab 3 — Riwayat (Searchable, filterable by LeaveType & LeaveStatus, paginated history).
 */
@Composable
fun LeaveHistoryScreen(
  leaveTypes: List<LeaveType>,
  requests: List<LeaveRequest>,
  filter: LeaveHistoryFilterState,
  hasMore: Boolean,
  onQueryChange: (String) -> Unit,
  onFilterType: (String?) -> Unit,
  onFilterStatus: (LeaveStatus?) -> Unit,
  onLoadMore: () -> Unit,
  onRequestClick: (LeaveRequest) -> Unit,
  modifier: Modifier = Modifier,
) {
  val typeOptions = listOf("Semua Jenis") + leaveTypes.map { it.name }
  val selectedTypeLabel =
    leaveTypes.firstOrNull { it.id == filter.leaveTypeId }?.name ?: "Semua Jenis"

  val statusOptions = listOf("Semua Status") + LeaveStatus.entries.map { it.label }
  val selectedStatusLabel = filter.status?.label ?: "Semua Status"

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    item {
      NexSearchField(
        query = filter.query,
        onQueryChange = onQueryChange,
        placeholder = "Cari nomor, jenis, atau alasan...",
        modifier = Modifier.testTag("leave_history_search"),
      )
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        NexDropdownField(
          label = "Jenis Cuti",
          selectedOption = selectedTypeLabel,
          options = typeOptions,
          onSelectOption = { label ->
            val match = leaveTypes.firstOrNull { it.name == label }?.id
            onFilterType(match)
          },
          modifier = Modifier.weight(1f).testTag("leave_filter_type"),
        )
        NexDropdownField(
          label = "Status",
          selectedOption = selectedStatusLabel,
          options = statusOptions,
          onSelectOption = { label ->
            val match = LeaveStatus.entries.firstOrNull { it.label == label }
            onFilterStatus(match)
          },
          modifier = Modifier.weight(1f).testTag("leave_filter_status"),
        )
      }
    }

    item {
      Text(
        text = "Menampilkan ${requests.size} pengajuan",
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
        color = NexColors.TextMuted,
      )
    }

    if (requests.isEmpty()) {
      item {
        NexEmptyState(
          title = "Tidak ada hasil yang cocok",
          message = "Ubah filter jenis cuti, status, atau kata kunci pencarian.",
          icon = Icons.Outlined.History,
          modifier = Modifier.padding(top = 18.dp),
        )
      }
    } else {
      items(requests, key = { it.id }) { req ->
        LeaveRequestSummaryCard(
          request = req,
          showRequestNumber = true,
          onClick = { onRequestClick(req) },
        )
      }
      if (hasMore) {
        item {
          NexOutlinedButton(
            text = "Muat Lebih Banyak",
            onClick = onLoadMore,
            modifier = Modifier.fillMaxWidth(),
            testTag = "leave_history_load_more",
          )
        }
      }
    }
  }
}
