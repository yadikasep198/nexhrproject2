package com.example.feature.leave.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.employee.NexLeaveBalance
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.model.DataViewState
import com.example.core.model.LeaveApprovalStatus
import com.example.core.model.LeaveRequest
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.employee.presentation.NexUiState

@Composable
fun CutiScreen(
  uiState: NexUiState,
  onSelectTab: (String) -> Unit,
  onSubmitLeave: (typeName: String, dateRange: String, durationDays: Int, reason: String) -> Unit,
  onOpenLeaveDetail: (LeaveRequest) -> Unit,
  onRefresh: () -> Unit,
  onOpenServices: (HomeModalDestination) -> Unit,
  modifier: Modifier = Modifier,
) {
  val tabs =
    listOf(
      NexTabItem("ringkasan", "Ringkasan"),
      NexTabItem("ajukan", "Ajukan Cuti"),
      NexTabItem("riwayat", "Riwayat"),
      NexTabItem("kalender", "Kalender"),
    )

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(
      title = "Cuti & Izin",
      onRefreshClick = onRefresh,
      onServicesClick = { onOpenServices(HomeModalDestination.ALL_SERVICES) },
    )
    Box(modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 16.dp, vertical = 10.dp)) {
      NexTabRow(tabs = tabs, selectedTabId = uiState.leaveTabId, onSelectTab = onSelectTab)
    }

    when (uiState.dataViewState) {
      DataViewState.LOADING -> NexLoadingState(modifier = Modifier.padding(top = 64.dp))
      DataViewState.ERROR ->
        NexErrorState(message = "Gagal memuat saldo cuti.", onRetry = onRefresh, modifier = Modifier.padding(top = 48.dp))
      DataViewState.EMPTY ->
        NexEmptyState(
          title = "Belum ada kuota cuti",
          message = "Hubungi HR Admin tenant untuk mengaktifkan jenis dan kuota cuti.",
          modifier = Modifier.padding(top = 48.dp),
        )
      DataViewState.SUCCESS -> {
        when (uiState.leaveTabId) {
          "ringkasan" -> {
            LazyColumn(
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
              verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
            ) {
              item {
                Column(verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium)) {
                  uiState.leaveBalances.chunked(2).forEach { pair ->
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
                    ) {
                      pair.forEach { balance ->
                        val accentColor: Color =
                          when (balance.colorKey) {
                            "blue" -> NexColors.Secondary
                            "purple" -> NexColors.Purple
                            "amber" -> NexColors.Warning
                            else -> NexColors.Primary
                          }
                        NexLeaveBalance(
                          title = balance.name,
                          available = balance.available,
                          total = balance.total,
                          accentColor = accentColor,
                          modifier = Modifier.weight(1f),
                        )
                      }
                    }
                  }
                }
              }

              item {
                Spacer(modifier = Modifier.height(2.dp))
                NexPrimaryButton(
                  text = "Buat Pengajuan Cuti / Izin",
                  onClick = { onSelectTab("ajukan") },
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
                  onActionClick = { onSelectTab("riwayat") },
                )
              }

              items(uiState.leaveRequests.take(3), key = { it.id }) { req ->
                LeaveRequestCard(request = req, onClick = { onOpenLeaveDetail(req) })
              }
            }
          }

          "ajukan" -> LeaveRequestForm(onSubmit = onSubmitLeave)

          "riwayat" -> {
            LazyColumn(
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
              verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
            ) {
              items(uiState.leaveRequests, key = { it.id }) { req ->
                LeaveRequestCard(request = req, onClick = { onOpenLeaveDetail(req) })
              }
            }
          }

          "kalender" ->
            NexEmptyState(
              title = "Kalender Cuti Tim",
              message = "Integrasi kalender libur nasional dan jadwal cuti departemen menunggu koneksi Supabase.",
              icon = Icons.Outlined.CalendarMonth,
              modifier = Modifier.padding(top = 36.dp),
            )
        }
      }
    }
  }
}

@Composable
private fun LeaveRequestCard(request: LeaveRequest, onClick: () -> Unit) {
  val badgeStyle =
    when (request.status) {
      LeaveApprovalStatus.PENDING -> NexBadgeStyle.Warning
      LeaveApprovalStatus.APPROVED -> NexBadgeStyle.Success
      LeaveApprovalStatus.REJECTED -> NexBadgeStyle.Error
    }

  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("leave_request_card_${request.id}"),
    contentPadding = PaddingValues(14.dp),
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = request.typeName,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      NexStatusBadge(text = request.status.label, style = badgeStyle)
    }
    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = "${request.dateRange} • ${request.durationDays} hari kerja",
      style = MaterialTheme.typography.bodyMedium,
      color = NexColors.TextSecondary,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
      text = "Penyetuju: ${request.approverName} • Pengganti: ${request.delegateName}",
      style = MaterialTheme.typography.labelSmall,
      color = NexColors.TextMuted,
    )
  }
}

@Composable
private fun LeaveRequestForm(
  onSubmit: (typeName: String, dateRange: String, durationDays: Int, reason: String) -> Unit,
) {
  val types = listOf("Cuti Tahunan", "Cuti Sakit", "Cuti Khusus", "Izin Pribadi")
  var selectedType by remember { mutableStateOf(types.first()) }
  var dateRange by remember { mutableStateOf("") }
  var daysText by remember { mutableStateOf("1") }
  var reason by remember { mutableStateOf("") }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding, 16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Text("Jenis Cuti / Izin", style = MaterialTheme.typography.labelLarge, color = NexColors.TextPrimary)
      Spacer(modifier = Modifier.height(8.dp))
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        types.take(2).forEach { type ->
          TypeChip(type, selectedType == type, Modifier.weight(1f)) { selectedType = type }
        }
      }
      Spacer(modifier = Modifier.height(8.dp))
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        types.drop(2).forEach { type ->
          TypeChip(type, selectedType == type, Modifier.weight(1f)) { selectedType = type }
        }
      }
    }

    item {
      NexTextField(value = dateRange, onValueChange = { dateRange = it }, label = "Tanggal Pelaksanaan", placeholder = "Contoh: 12–13 Jan 2027")
    }
    item {
      NexTextField(value = daysText, onValueChange = { daysText = it.filter { ch -> ch.isDigit() } }, label = "Durasi (hari kerja)", placeholder = "1")
    }
    item {
      NexTextField(value = reason, onValueChange = { reason = it }, label = "Alasan Pengajuan", placeholder = "Tuliskan keterangan singkat...", singleLine = false, maxLines = 3)
    }
    item {
      Text(
        "Pengajuan saat ini disimpan sebagai pratinjau lokal sampai alur approval Supabase aktif (Phase UI-02/03).",
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextMuted,
      )
    }
    item {
      NexPrimaryButton(
        text = "Kirim Pengajuan",
        onClick = { onSubmit(selectedType, dateRange, daysText.toIntOrNull() ?: 1, reason) },
        modifier = Modifier.fillMaxWidth(),
        testTag = "leave_submit_button",
      )
    }
  }
}

@Composable
private fun TypeChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
  Surface(
    modifier = modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
    shape = RoundedCornerShape(12.dp),
    color = if (selected) NexColors.PrimaryContainer else NexColors.Surface,
    border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelLarge,
      color = if (selected) NexColors.Primary else NexColors.TextSecondary,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
    )
  }
}
