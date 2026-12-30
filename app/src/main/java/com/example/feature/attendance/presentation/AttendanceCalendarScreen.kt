package com.example.feature.attendance.presentation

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Nightlight
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.badge.NexStatusIndicator
import com.example.core.designsystem.components.button.NexIconButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.attendance.domain.AttendanceCalendarDay
import com.example.feature.attendance.domain.AttendanceDayBadgeStatus
import com.example.feature.attendance.domain.AttendanceTimeCalculator

/**
 * Tab 2 — Kalender & Shift (read-only schedule view with overnight shift indicator
 * and Shift Detail bottom sheet on date tap).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceCalendarScreen(
  state: AttendanceCalendarUiState,
  onPrevMonth: () -> Unit,
  onNextMonth: () -> Unit,
  onSelectDay: (AttendanceCalendarDay) -> Unit,
  onDismissSheet: () -> Unit,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  when {
    state.isLoading && state.days.isEmpty() ->
      NexLoadingState(modifier = modifier.padding(top = 64.dp))
    state.errorMessage != null ->
      NexErrorState(
        message = state.errorMessage,
        onRetry = onRetry,
        modifier = modifier.padding(top = 48.dp),
      )
    else -> {
      LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
      ) {
        item {
          NexCard(contentPadding = PaddingValues(12.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              NexIconButton(
                icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = "Bulan sebelumnya",
                onClick = onPrevMonth,
                outlinedCircle = true,
                testTag = "calendar_prev_month",
              )
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                  text = state.monthTitle,
                  style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                  color = NexColors.TextPrimary,
                  modifier = Modifier.testTag("calendar_month_title"),
                )
                Text(
                  text = if (state.isPreviewData) "Jadwal Pratinjau (Read-Only)" else "Jadwal Resmi",
                  style = MaterialTheme.typography.labelSmall,
                  color = NexColors.TextMuted,
                )
              }
              NexIconButton(
                icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "Bulan berikutnya",
                onClick = onNextMonth,
                outlinedCircle = true,
                testTag = "calendar_next_month",
              )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
              listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min").forEach { label ->
                Text(
                  text = label,
                  style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                  color = NexColors.TextMuted,
                  textAlign = TextAlign.Center,
                  modifier = Modifier.weight(1f),
                )
              }
            }

            Spacer(modifier = Modifier.height(6.dp))

            state.days.chunked(7).forEach { week ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                week.forEach { day ->
                  val isSelected = state.selectedDay?.date == day.date
                  CalendarDayCell(
                    day = day,
                    isSelected = isSelected,
                    onClick = { onSelectDay(day) },
                    modifier = Modifier.weight(1f),
                  )
                }
              }
            }
          }
        }

        item {
          NexCard(contentPadding = PaddingValues(12.dp)) {
            Text(
              text = "Keterangan Penanda",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              NexStatusIndicator(label = "Hadir", color = NexColors.Success)
              NexStatusIndicator(label = "Terlambat", color = NexColors.Warning)
              NexStatusIndicator(label = "Libur / Cuti", color = NexColors.Info)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              NexStatusIndicator(label = "Lintas Hari", color = NexColors.Purple)
              NexStatusIndicator(label = "Perlu Koreksi", color = NexColors.Error)
            }
          }
        }

        state.selectedDay?.let { selected ->
          item {
            SelectedDaySummaryCard(
              day = selected,
              onOpenDetail = { onSelectDay(selected) },
            )
          }
        }
      }

      if (state.showDetailSheet && state.selectedDay != null) {
        ShiftDetailBottomSheet(
          day = state.selectedDay,
          onDismiss = onDismissSheet,
        )
      }
    }
  }
}

@Composable
private fun CalendarDayCell(
  day: AttendanceCalendarDay,
  isSelected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val dotColor =
    when {
      day.isOvernightShift -> NexColors.Purple
      day.markerStatus == AttendanceDayBadgeStatus.PRESENT -> NexColors.Success
      day.markerStatus == AttendanceDayBadgeStatus.LATE -> NexColors.Warning
      day.markerStatus == AttendanceDayBadgeStatus.NEEDS_CORRECTION ||
        day.markerStatus == AttendanceDayBadgeStatus.ABSENT -> NexColors.Error
      day.isHoliday || !day.leaveLabel.isNullOrBlank() ||
        day.markerStatus == AttendanceDayBadgeStatus.PERMIT -> NexColors.Info
      else -> null
    }
  val bgColor =
    when {
      isSelected -> NexColors.PrimaryContainer
      day.isToday -> NexColors.SurfaceVariant
      else -> Color.Transparent
    }
  val borderStroke =
    when {
      isSelected -> BorderStroke(1.5.dp, NexColors.Primary)
      day.isToday -> BorderStroke(1.dp, NexColors.PrimaryBorder)
      else -> null
    }
  val textColor =
    when {
      !day.inCurrentMonth -> NexColors.TextDisabled
      isSelected || day.isToday -> NexColors.PrimaryDark
      day.isHoliday || day.isOffDay -> NexColors.TextMuted
      else -> NexColors.TextPrimary
    }

  Surface(
    modifier =
      modifier
        .heightIn(min = 48.dp)
        .padding(vertical = 2.dp)
        .clip(RoundedCornerShape(10.dp))
        .clickable(role = Role.Button, onClick = onClick)
        .semantics {
          contentDescription =
            "${day.date.toShortIndonesian()}${if (day.isOvernightShift) ", shift lintas hari" else ""}"
        }
        .testTag("calendar_day_${day.date.toIsoString()}"),
    shape = RoundedCornerShape(10.dp),
    color = bgColor,
    border = borderStroke,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      modifier = Modifier.padding(vertical = 4.dp),
    ) {
      Text(
        text = day.date.day.toString(),
        style =
          MaterialTheme.typography.bodySmall.copy(
            fontWeight = if (isSelected || day.isToday) FontWeight.Bold else FontWeight.Medium,
            fontSize = 12.sp,
          ),
        color = textColor,
      )
      Spacer(modifier = Modifier.height(3.dp))
      if (dotColor != null && day.inCurrentMonth) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
      } else {
        Spacer(modifier = Modifier.size(6.dp))
      }
    }
  }
}

@Composable
private fun SelectedDaySummaryCard(day: AttendanceCalendarDay, onOpenDetail: () -> Unit) {
  val assignment = day.shiftAssignment
  val shift = assignment?.shift
  NexCard(
    modifier = Modifier.fillMaxWidth().testTag("calendar_selected_day_card"),
    onClick = onOpenDetail,
    contentPadding = PaddingValues(14.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = day.date.toFullIndonesian(),
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text =
            when {
              day.isHoliday -> assignment?.holidayName ?: "Libur Nasional"
              !day.leaveLabel.isNullOrBlank() -> day.leaveLabel ?: "Cuti / Izin"
              shift != null -> "${shift.name} • ${shift.timeRangeLabel}"
              else -> "Hari libur akhir pekan"
            },
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
      }
      day.markerStatus?.let { status ->
        NexStatusBadge(text = status.label, style = badgeStyleFor(status))
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShiftDetailBottomSheet(day: AttendanceCalendarDay, onDismiss: () -> Unit) {
  val assignment = day.shiftAssignment
  val shift = assignment?.shift
  val record = day.attendanceRecord

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .padding(horizontal = NexSpacing.ScreenPadding)
          .padding(bottom = 26.dp)
          .testTag("shift_detail_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Detail Jadwal Shift",
          style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        NexStatusBadge(text = "Read-Only", style = NexBadgeStyle.Neutral)
      }

      Text(
        text = day.date.toFullIndonesian(),
        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
        color = NexColors.PrimaryDark,
      )

      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(NexRadius.Medium),
        color = NexColors.PrimaryContainer,
        border = BorderStroke(1.dp, NexColors.PrimaryBorder),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector =
                if (shift?.isOvernight == true) Icons.Outlined.Nightlight
                else Icons.Outlined.Schedule,
              contentDescription = null,
              tint = NexColors.Primary,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text =
                when {
                  day.isHoliday -> assignment?.holidayName ?: "Libur Nasional"
                  shift != null -> "${shift.name} (${shift.type.label})"
                  else -> "Libur Akhir Pekan"
                },
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
          }

          if (shift != null) {
            val gross = AttendanceTimeCalculator.calculateShiftGrossMinutes(shift)
            val net = AttendanceTimeCalculator.calculateShiftNetMinutes(shift)
            DetailLine("Jam Kerja", shift.timeRangeLabel)
            DetailLine("Istirahat", "${shift.breakMinutes} menit")
            DetailLine("Durasi Efektif", "${AttendanceTimeCalculator.formatDuration(net)} (kotor ${AttendanceTimeCalculator.formatDuration(gross)})")
            DetailLine("Toleransi Telat", "${shift.graceLateMinutes} menit")
            DetailLine("Lokasi Tugas", assignment.workplaceName)
            if (shift.isOvernight) {
              DetailLine("Lintas Hari", "Ya — Check-out pada hari kalender berikutnya")
            }
          }
          if (!day.leaveLabel.isNullOrBlank()) {
            DetailLine("Status Cuti/Izin", day.leaveLabel ?: "-")
          }
          if (!assignment?.note.isNullOrBlank()) {
            DetailLine("Catatan Jadwal", assignment?.note ?: "-")
          }
        }
      }

      if (record != null) {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Catatan Kehadiran",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            NexStatusBadge(text = record.status.label, style = badgeStyleFor(record.status))
          }
          Spacer(modifier = Modifier.height(6.dp))
          DetailLine("Waktu Tercatat", record.timeRangeLabel)
          DetailLine("Durasi", AttendanceTimeCalculator.formatDuration(record.durationMinutes))
          if (record.lateMinutes > 0) {
            DetailLine("Keterlambatan", "${record.lateMinutes} menit")
          }
        }
      }

      Text(
        text = "Perubahan jadwal shift hanya dapat dilakukan oleh HR atau Supervisor yang berwenang.",
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextMuted,
      )
    }
  }
}

@Composable
private fun DetailLine(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextMuted,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
      color = NexColors.TextPrimary,
      textAlign = TextAlign.End,
      modifier = Modifier.padding(start = 12.dp),
    )
  }
}
