package com.example.feature.supervisor.schedule.presentation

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.supervisor.core.domain.ShiftAssignment
import com.example.feature.supervisor.core.domain.SupervisorPermissions
import com.example.feature.supervisor.core.domain.TeamSchedule
import com.example.feature.supervisor.presentation.SupervisorUiState

private val scheduleTabs =
  listOf(
    NexTabItem("hari_ini", "Hari Ini"),
    NexTabItem("mingguan", "Mingguan"),
    NexTabItem("kalender", "Kalender"),
    NexTabItem("roster", "Roster"),
  )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupervisorScheduleScreen(
  state: SupervisorUiState,
  onBranchFilter: (String?) -> Unit,
  onAssignShift: (ShiftAssignment, () -> Unit) -> Unit,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedTabId by remember { mutableStateOf("hari_ini") }
  var showAddSheet by remember { mutableStateOf(false) }

  val canManageRoster = state.context.hasPermission(SupervisorPermissions.SHIFT_MANAGE_ROSTER)
  val branches =
    remember(state.schedules, state.context.branchId, state.context.branchName) {
      val list = state.schedules.map { it.branchId to it.branchName }.distinct()
      if (list.isEmpty()) listOf(state.context.branchId to state.context.branchName) else list
    }
  val filteredSchedules =
    remember(state.schedules, selectedTabId) {
      when (selectedTabId) {
        "roster" -> state.schedules.sortedByDescending { it.isVacant }
        else -> state.schedules
      }
    }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Jadwal & Roster", onRefreshClick = onRefresh)

    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      NexTabRow(
        tabs = scheduleTabs,
        selectedTabId = selectedTabId,
        onSelectTab = { selectedTabId = it },
        modifier = Modifier.testTag("supervisor_schedule_tabs"),
      )

      // Branch filter chips
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        BranchChip(
          label = "Semua Cabang",
          selected = state.scheduleBranchFilter == null,
          onClick = { onBranchFilter(null) },
          testTag = "sched_branch_all",
        )
        branches.forEach { (id, name) ->
          BranchChip(
            label = name,
            selected = state.scheduleBranchFilter == id,
            onClick = { onBranchFilter(id) },
            testTag = "sched_branch_$id",
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(6.dp))

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("supervisor_schedule_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (!canManageRoster) {
        item {
          NexCard(
            modifier = Modifier.fillMaxWidth().testTag("schedule_readonly_banner"),
            backgroundColor = NexColors.InfoContainer,
            borderColor = NexColors.InfoBorder,
            contentPadding = PaddingValues(12.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.Info)
              Text(
                text = "Mode hanya-baca: pengelolaan roster memerlukan izin shift.manage_roster.",
                style = MaterialTheme.typography.bodySmall,
                color = NexColors.TextPrimary,
              )
            }
          }
        }
      } else if (selectedTabId == "roster") {
        item {
          NexPrimaryButton(
            text = "Tambah Penugasan Shift",
            leadingIcon = Icons.Outlined.Add,
            onClick = { showAddSheet = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "roster_add_shift_button",
          )
        }
      }

      if (selectedTabId == "mingguan" || selectedTabId == "kalender") {
        item {
          val overnightCount = state.schedules.count { it.isOvernight }
          val vacantCount = state.schedules.count { it.isVacant }
          val conflictCount = state.schedules.count { it.hasConflict }
          NexCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
          ) {
            Text(
              text =
                if (selectedTabId == "mingguan") "Ringkasan Mingguan (21–27 Des 2026)"
                else "Kalender Operasional Desember 2026",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              NexStatusBadge("${state.schedules.size} Shift", NexBadgeStyle.Info)
              if (overnightCount > 0) NexStatusBadge("$overnightCount Lintas Malam", NexBadgeStyle.Neutral)
              if (vacantCount > 0) NexStatusBadge("$vacantCount Kosong", NexBadgeStyle.Warning)
              if (conflictCount > 0) NexStatusBadge("$conflictCount Konflik", NexBadgeStyle.Error)
            }
          }
        }
      }

      if (filteredSchedules.isEmpty()) {
        item {
          NexEmptyState(
            title = "Belum Ada Jadwal",
            message = "Tidak ada penugasan shift untuk filter cabang saat ini.",
            icon = Icons.Outlined.CalendarMonth,
          )
        }
      } else {
        items(filteredSchedules, key = { it.id }) { sched ->
          ScheduleRowCard(schedule = sched)
        }
      }
    }
  }

  if (showAddSheet && canManageRoster) {
    NexBottomSheet(onDismissRequest = { showAddSheet = false }) {
      AssignShiftSheetContent(
        state = state,
        onCancel = { showAddSheet = false },
        onConfirm = { assignment ->
          onAssignShift(assignment) { showAddSheet = false }
        },
      )
    }
  }
}

@Composable
private fun BranchChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  testTag: String,
) {
  Surface(
    modifier =
      Modifier.minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(NexRadius.Pill))
        .clickable(role = Role.Button, onClick = onClick)
        .testTag(testTag),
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
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
      maxLines = 1,
    )
  }
}

@Composable
private fun ScheduleRowCard(schedule: TeamSchedule) {
  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("schedule_item_${schedule.id}"),
    backgroundColor =
      when {
        schedule.hasConflict -> NexColors.ErrorContainer
        schedule.isVacant -> NexColors.WarningContainer
        else -> NexColors.Surface
      },
    borderColor =
      when {
        schedule.hasConflict -> NexColors.ErrorBorder
        schedule.isVacant -> NexColors.WarningBorder
        else -> NexColors.Border
      },
    contentPadding = PaddingValues(14.dp),
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = schedule.memberName,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Text(
            text = "${schedule.shiftName} (${schedule.shiftCode}) • ${schedule.timeRangeLabel}",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
          Text(
            text = "${schedule.date.toIsoString()} • ${schedule.branchName} • Istirahat ${schedule.breakMinutes}m",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
        NexStatusBadge(
          text =
            when {
              schedule.hasConflict -> "Konflik"
              schedule.isVacant -> "Shift Kosong"
              else -> schedule.statusLabel
            },
          style =
            when {
              schedule.hasConflict -> NexBadgeStyle.Error
              schedule.isVacant -> NexBadgeStyle.Warning
              schedule.statusLabel == "Hadir" -> NexBadgeStyle.Success
              schedule.statusLabel == "Terlambat" -> NexBadgeStyle.Warning
              else -> NexBadgeStyle.Info
            },
        )
      }

      if (schedule.isOvernight || schedule.isVacant || schedule.hasConflict) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          if (schedule.isOvernight) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              Icon(Icons.Outlined.NightsStay, contentDescription = "Shift lintas malam", tint = NexColors.Purple)
              Text("Lintas malam (+1 hari)", style = MaterialTheme.typography.labelSmall, color = NexColors.Purple)
            }
          }
          if (schedule.isVacant) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              Icon(Icons.Outlined.WarningAmber, contentDescription = "Shift belum terisi", tint = NexColors.Warning)
              Text("Perlu petugas pengganti", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AssignShiftSheetContent(
  state: SupervisorUiState,
  onCancel: () -> Unit,
  onConfirm: (ShiftAssignment) -> Unit,
) {
  val member = state.teamMembers.firstOrNull()
  var selectedDateDay by remember { mutableStateOf(28) }
  var selectedShift by remember { mutableStateOf("REG") }

  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(
      text = "Tambah Penugasan Shift",
      style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
    )
    Text(
      text = "Pratinjau lokal: sistem memeriksa konflik tanggal & batas istirahat minimal 8 jam setelah shift malam.",
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextSecondary,
    )
    NexCard(contentPadding = PaddingValues(12.dp)) {
      Text("Anggota: ${member?.fullName ?: "Belum ada anggota"}", style = MaterialTheme.typography.titleSmall, color = NexColors.TextPrimary)
      Text("Cabang: ${state.context.branchName}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf(27, 28, 29).forEach { day ->
        BranchChip(
          label = "$day Des",
          selected = selectedDateDay == day,
          onClick = { selectedDateDay = day },
          testTag = "assign_day_$day",
        )
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      BranchChip("Reguler 09:00", selectedShift == "REG", { selectedShift = "REG" }, "assign_shift_reg")
      BranchChip("Malam 22:00 (+1)", selectedShift == "SFT-M", { selectedShift = "SFT-M" }, "assign_shift_night")
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      NexSecondaryButton(text = "Batal", onClick = onCancel, modifier = Modifier.weight(1f))
      NexPrimaryButton(
        text = "Simpan Roster",
        enabled = member != null,
        onClick = {
          if (member != null) {
            val isNight = selectedShift == "SFT-M"
            onConfirm(
              ShiftAssignment(
                id = "asg-local-${System.currentTimeMillis()}",
                tenantId = state.context.tenantId,
                teamId = member.teamId,
                memberId = member.id,
                memberName = member.fullName,
                date = AttendanceDate(2026, 12, selectedDateDay),
                shiftCode = selectedShift,
                shiftName = if (isNight) "Shift Malam (Ops)" else "Shift Reguler",
                startTime = if (isNight) AttendanceClockTime(22, 0) else AttendanceClockTime(9, 0),
                endTime = if (isNight) AttendanceClockTime(6, 0) else AttendanceClockTime(17, 30),
                isOvernight = isNight,
                branchId = state.context.branchId,
                branchName = state.context.branchName,
              )
            )
          }
        },
        modifier = Modifier.weight(1f),
        testTag = "assign_shift_confirm_button",
      )
    }
    Spacer(modifier = Modifier.height(8.dp))
  }
}
