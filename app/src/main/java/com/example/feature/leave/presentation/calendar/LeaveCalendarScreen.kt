package com.example.feature.leave.presentation.calendar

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
import androidx.compose.material.icons.outlined.Group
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
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.leave.domain.model.LeaveCalendarEntry
import com.example.feature.leave.domain.model.LeaveCalendarEntryKind
import com.example.feature.leave.domain.model.TeamAbsenceSummary

/**
 * Tab 4 — Kalender (Personal leave calendar + holidays + shifts).
 * Privacy rule: NEVER displays other employees' personal leave details;
 * shows only optional anonymized team absence count if tenant policy permits.
 */
@Composable
fun LeaveCalendarScreen(
  year: Int,
  month: Int,
  monthTitle: String,
  selectedDate: AttendanceDate,
  entries: List<LeaveCalendarEntry>,
  teamAbsenceSummary: List<TeamAbsenceSummary>,
  allowTeamSummary: Boolean,
  onPrevMonth: () -> Unit,
  onNextMonth: () -> Unit,
  onSelectDate: (AttendanceDate) -> Unit,
  modifier: Modifier = Modifier,
) {
  val firstOfMonth = AttendanceDate(year, month, 1)
  val leadingDays = AttendanceTimeCalculator.dayOfWeekIso(firstOfMonth) - 1
  val daysCount = AttendanceTimeCalculator.daysInMonth(year, month)
  val totalCells = if (leadingDays + daysCount > 35) 42 else 35
  val gridStart = AttendanceTimeCalculator.addDays(firstOfMonth, -leadingDays)
  val gridDates = (0 until totalCells).map { AttendanceTimeCalculator.addDays(gridStart, it) }
  val entriesByDate = entries.groupBy { it.date }
  val selectedEntries = entriesByDate[selectedDate].orEmpty()
  val teamOnSelected = teamAbsenceSummary.firstOrNull { it.date == selectedDate }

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
            testTag = "leave_calendar_prev",
          )
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
              text = monthTitle,
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
              modifier = Modifier.testTag("leave_calendar_month_title"),
            )
            Text(
              text = "Kalender Cuti Pribadi & Hari Libur",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextMuted,
            )
          }
          NexIconButton(
            icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = "Bulan berikutnya",
            onClick = onNextMonth,
            outlinedCircle = true,
            testTag = "leave_calendar_next",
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

        gridDates.chunked(7).forEach { week ->
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            week.forEach { date ->
              val inMonth = date.year == year && date.month == month
              val dayEntries = entriesByDate[date].orEmpty()
              val isSelected = date == selectedDate
              val dotColor = markerColorFor(dayEntries)
              Surface(
                modifier =
                  Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { onSelectDate(date) }
                    .semantics { contentDescription = date.toShortIndonesian() }
                    .testTag("leave_cal_day_${date.toIsoString()}"),
                shape = RoundedCornerShape(10.dp),
                color = if (isSelected) NexColors.PrimaryContainer else Color.Transparent,
                border = if (isSelected) BorderStroke(1.5.dp, NexColors.Primary) else null,
              ) {
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.Center,
                  modifier = Modifier.padding(vertical = 4.dp),
                ) {
                  Text(
                    text = date.day.toString(),
                    style =
                      MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 12.sp,
                      ),
                    color =
                      when {
                        !inMonth -> NexColors.TextDisabled
                        isSelected -> NexColors.PrimaryDark
                        dayEntries.any {
                          it.kind == LeaveCalendarEntryKind.NATIONAL_HOLIDAY ||
                            it.kind == LeaveCalendarEntryKind.COMPANY_HOLIDAY ||
                            it.kind == LeaveCalendarEntryKind.WEEKEND
                        } -> NexColors.TextMuted
                        else -> NexColors.TextPrimary
                      },
                  )
                  Spacer(modifier = Modifier.height(3.dp))
                  if (inMonth && dotColor != null) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                  } else {
                    Spacer(modifier = Modifier.size(6.dp))
                  }
                }
              }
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          NexStatusIndicator("Disetujui", NexColors.Success)
          NexStatusIndicator("Menunggu", NexColors.Warning)
          NexStatusIndicator("Libur Nas.", NexColors.Info)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          NexStatusIndicator("Libur Perus.", NexColors.Purple)
          NexStatusIndicator("Shift Kerja", NexColors.TextMuted)
        }
      }
    }

    item {
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("leave_calendar_selected_card"),
        contentPadding = PaddingValues(14.dp),
      ) {
        Text(
          text = selectedDate.toFullIndonesian(),
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (selectedEntries.isEmpty()) {
          Text(
            text = "Tidak ada catatan cuti atau hari libur pada tanggal ini.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextMuted,
          )
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            selectedEntries.forEach { entry ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = NexColors.TextPrimary,
                  )
                  entry.subtitle?.let { sub ->
                    Text(text = sub, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                  }
                }
                NexStatusBadge(
                  text = entry.kind.label,
                  style =
                    when (entry.kind) {
                      LeaveCalendarEntryKind.APPROVED_LEAVE -> NexBadgeStyle.Success
                      LeaveCalendarEntryKind.PENDING_LEAVE -> NexBadgeStyle.Warning
                      LeaveCalendarEntryKind.NATIONAL_HOLIDAY,
                      LeaveCalendarEntryKind.COMPANY_HOLIDAY -> NexBadgeStyle.Info
                      else -> NexBadgeStyle.Neutral
                    },
                )
              }
            }
          }
        }

        if (allowTeamSummary && teamOnSelected != null) {
          Spacer(modifier = Modifier.height(10.dp))
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = NexColors.SurfaceVariant,
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Outlined.Group, contentDescription = null, tint = NexColors.TextSecondary, modifier = Modifier.size(16.dp))
              Text(
                text = teamOnSelected.note,
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextSecondary,
              )
            }
          }
        }
      }
    }
  }
}

private fun markerColorFor(entries: List<LeaveCalendarEntry>): Color? =
  when {
    entries.any { it.kind == LeaveCalendarEntryKind.APPROVED_LEAVE } -> NexColors.Success
    entries.any { it.kind == LeaveCalendarEntryKind.PENDING_LEAVE } -> NexColors.Warning
    entries.any { it.kind == LeaveCalendarEntryKind.NATIONAL_HOLIDAY } -> NexColors.Info
    entries.any { it.kind == LeaveCalendarEntryKind.COMPANY_HOLIDAY } -> NexColors.Purple
    else -> null
  }
