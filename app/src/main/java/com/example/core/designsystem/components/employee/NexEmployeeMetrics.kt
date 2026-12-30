package com.example.core.designsystem.components.employee

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexProgressIndicator
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.card.NexHistoryCard
import com.example.core.designsystem.components.card.NexSummaryCard
import com.example.core.designsystem.dimension.NexDimensions
import com.example.core.designsystem.shape.NexRadius

/** Reusable Leave balance card used on both Beranda and Cuti screens. */
@Composable
fun NexLeaveBalance(
  title: String,
  available: Int,
  total: Int,
  accentColor: Color,
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
) {
  val progress = if (total > 0) available.toFloat() / total.toFloat() else 0f
  NexCard(
    modifier = modifier,
    contentPadding = PaddingValues(14.dp),
    onClick = onClick,
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.labelMedium,
      color = NexColors.TextSecondary,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(
        text = available.toString(),
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
        color = NexColors.TextPrimary,
      )
      Text(
        text = "/ $total hr",
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextMuted,
        modifier = Modifier.padding(bottom = 3.dp),
      )
    }
    Spacer(modifier = Modifier.height(10.dp))
    NexProgressIndicator(progress = progress, color = accentColor)
  }
}

/** Reusable compact Leave summary card for Beranda bottom row. */
@Composable
fun NexLeaveSummaryCard(
  availableDays: Int,
  totalDays: Int,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  NexSummaryCard(
    title = "Sisa Cuti Tahunan",
    primaryValue = availableDays.toString(),
    valueSuffix = "hari",
    subtitle = "dari $totalDays hari kuota",
    icon = Icons.Outlined.CalendarMonth,
    accentColor = NexColors.Primary,
    progress = if (totalDays > 0) availableDays.toFloat() / totalDays.toFloat() else 0f,
    onClick = onClick,
    modifier = modifier,
  )
}

/** Reusable Payroll summary card matching Screenshot 1 right bottom card. */
@Composable
fun NexPayrollSummary(
  netAmountFormatted: String,
  periodLabel: String,
  statusLabel: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  NexSummaryCard(
    title = "Slip Gaji Terakhir",
    primaryValue = netAmountFormatted,
    subtitle = periodLabel,
    badgeText = statusLabel,
    icon = Icons.Outlined.AccountBalanceWallet,
    accentColor = NexColors.Warning,
    onClick = onClick,
    modifier = modifier,
  )
}

/** Semantic wrapper around NexHistoryCard for Attendance 7-day rows. */
@Composable
fun NexAttendanceHistory(
  dayShort: String,
  dateNumber: String,
  timeRange: String,
  subtitle: String,
  statusText: String,
  statusStyle: NexBadgeStyle,
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
) {
  NexHistoryCard(
    leadingTopLabel = dayShort,
    leadingBottomLabel = dateNumber,
    title = timeRange,
    subtitle = subtitle,
    statusText = statusText,
    statusStyle = statusStyle,
    modifier = modifier,
    onClick = onClick,
  )
}

/** Reusable dark-navy verification camera/placeholder panel matching Screenshot 2. */
@Composable
fun NexVerificationPanel(
  gpsPillText: String,
  isGpsValid: Boolean,
  statusHeadline: String,
  statusCaption: String,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .height(NexDimensions.VerificationPreviewHeight)
        .clip(RoundedCornerShape(18.dp))
        .background(NexColors.NavyPreview)
  ) {
    Column(
      modifier = Modifier.align(Alignment.Center),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(
        modifier =
          Modifier.size(88.dp)
            .clip(CircleShape)
            .background(NexColors.TealAccent.copy(alpha = 0.08f))
            .border(2.dp, NexColors.TealGlow, CircleShape),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Outlined.PersonOutline,
          contentDescription = "Pratinjau area wajah",
          tint = NexColors.TealGlow,
          modifier = Modifier.size(44.dp),
        )
      }
      Text(
        text = statusHeadline,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TealGlow,
      )
      Text(
        text = statusCaption,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White.copy(alpha = 0.72f),
      )
    }

    Surface(
      modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
      shape = RoundedCornerShape(NexRadius.Pill),
      color = if (isGpsValid) NexColors.Primary else NexColors.Error,
    ) {
      Text(
        text = gpsPillText,
        color = Color.White,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
      )
    }
  }
}

/** Mint-tinted Profile Hero header card matching Screenshot 6. */
@Composable
fun NexProfileHeader(
  initials: String,
  fullName: String,
  employmentStatus: String,
  position: String,
  nipAndLocation: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(20.dp),
    color = NexColors.PrimaryContainer,
    border = BorderStroke(1.dp, NexColors.PrimaryBorder),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Box(
        modifier =
          Modifier.size(NexDimensions.AvatarLarge)
            .clip(CircleShape)
            .background(NexColors.Primary)
            .border(2.dp, Color.White.copy(alpha = 0.6f), CircleShape),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = initials,
          color = Color.White,
          style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        )
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = fullName,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          Surface(
            shape = RoundedCornerShape(NexRadius.Pill),
            color = NexColors.Surface,
            border = BorderStroke(1.dp, NexColors.SecondaryBorder),
          ) {
            Text(
              text = employmentStatus,
              color = NexColors.Secondary,
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
          }
        }
        Text(
          text = position,
          style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
          color = NexColors.TextSecondary,
        )
        Text(
          text = nipAndLocation,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextMuted,
        )
      }
    }
  }
}
