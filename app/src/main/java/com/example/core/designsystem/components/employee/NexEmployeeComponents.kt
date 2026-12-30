package com.example.core.designsystem.components.employee

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.button.NexIconButton
import com.example.core.designsystem.dimension.NexDimensions
import com.example.core.designsystem.dimension.NexIconSize
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing

/** Company identity + avatar + notification bell header matching Screenshot 1. */
@Composable
fun NexEmployeeHeader(
  initials: String,
  companyName: String,
  subtitle: String,
  hasUnreadNotifications: Boolean,
  onAvatarClick: () -> Unit,
  onNotificationClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .background(NexColors.Surface)
        .padding(start = NexSpacing.ScreenPadding, end = 10.dp, top = 10.dp, bottom = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    NexEmployeeIdentity(
      initials = initials,
      title = companyName,
      subtitle = subtitle,
      onClick = onAvatarClick,
      modifier = Modifier.weight(1f),
    )
    NexIconButton(
      icon = Icons.Outlined.Notifications,
      contentDescription = "Kotak Masuk dan Notifikasi",
      onClick = onNotificationClick,
      showBadgeDot = hasUnreadNotifications,
      outlinedCircle = true,
      testTag = "home_notification_button",
    )
  }
}

/** Reusable avatar initials + 2-line identity row. */
@Composable
fun NexEmployeeIdentity(
  initials: String,
  title: String,
  subtitle: String,
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
) {
  Row(
    modifier =
      modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    Box(
      modifier =
        Modifier.size(NexDimensions.AvatarSmall)
          .clip(CircleShape)
          .background(NexColors.Primary),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = initials,
        color = Color.White,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      )
    }
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/** Work status pill badge displayed inside hero attendance card. */
@Composable
fun NexWorkStatusCard(
  label: String,
  dotColor: Color,
  modifier: Modifier = Modifier,
) {
  Surface(modifier = modifier, shape = RoundedCornerShape(NexRadius.Pill), color = Color.White) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dotColor))
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = NexColors.PrimaryDark,
        maxLines = 1,
      )
    }
  }
}

/** Reusable shift date/schedule info line. */
@Composable
fun NexShiftInfo(
  shiftText: String,
  modifier: Modifier = Modifier,
  textColor: Color = Color.White.copy(alpha = 0.9f),
  showIcon: Boolean = false,
) {
  Row(
    modifier = modifier,
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    if (showIcon) {
      Icon(
        imageVector = Icons.Outlined.Schedule,
        contentDescription = null,
        tint = textColor,
        modifier = Modifier.size(14.dp),
      )
    }
    Text(
      text = shiftText,
      style = MaterialTheme.typography.labelSmall,
      color = textColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/** Geofence GPS status pill bar rendered inside the Beranda hero card. */
@Composable
fun NexGpsStatus(
  branchName: String,
  distanceMeters: Int,
  isValid: Boolean,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(14.dp))
        .background(Color.White.copy(alpha = 0.14f))
        .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
        .padding(horizontal = 12.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.LocationOn,
        contentDescription = null,
        tint = Color.White,
        modifier = Modifier.size(NexIconSize.Small),
      )
      Text(
        text = "$branchName • ${if (isValid) "Radius Valid" else "Di Luar Radius"} (${distanceMeters}m)",
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    Spacer(modifier = Modifier.width(6.dp))
    Row(
      modifier =
        Modifier.clip(RoundedCornerShape(NexRadius.Pill))
          .background(Color.White.copy(alpha = 0.22f))
          .padding(horizontal = 8.dp, vertical = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.CheckCircle,
        contentDescription = null,
        tint = Color.White,
        modifier = Modifier.size(12.dp),
      )
      Text(
        text = if (isValid) "GPS OK" else "CEK GPS",
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
        color = Color.White,
      )
    }
  }
}

/** Primary white hero attendance button (Check In / Check Out). */
@Composable
fun NexAttendanceAction(
  label: String,
  icon: ImageVector,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  testTag: String = "home_primary_attendance_button",
) {
  Button(
    onClick = onClick,
    shape = RoundedCornerShape(NexRadius.Medium),
    colors =
      ButtonDefaults.buttonColors(
        containerColor = Color.White,
        contentColor = NexColors.Primary,
      ),
    modifier = modifier.fillMaxWidth().heightIn(min = NexDimensions.ButtonHeight).testTag(testTag),
  ) {
    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(19.dp))
    Spacer(modifier = Modifier.width(NexSpacing.Small))
    Text(
      text = label,
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
    )
  }
}

/** Data model for data-driven Quick Access grid reusable across all roles. */
data class NexQuickAccessItem(
  val id: String,
  val label: String,
  val icon: ImageVector,
  val tint: Color,
  val onClick: () -> Unit,
)

/** Reusable 4-column Quick Access grid matching Screenshot 1. */
@Composable
fun NexQuickAccessGrid(
  items: List<NexQuickAccessItem>,
  modifier: Modifier = Modifier,
  columns: Int = 4,
) {
  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    items.chunked(columns).forEach { rowItems ->
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        rowItems.forEach { item ->
          Column(
            modifier =
              Modifier.weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = item.onClick)
                .padding(vertical = 4.dp)
                .testTag("quick_menu_${item.id}"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp),
          ) {
            Box(
              modifier =
                Modifier.size(NexDimensions.QuickAccessTileSize)
                  .clip(RoundedCornerShape(NexRadius.Medium))
                  .background(NexColors.Surface)
                  .border(1.dp, NexColors.Border, RoundedCornerShape(NexRadius.Medium)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = item.icon,
                contentDescription = item.label,
                tint = item.tint,
                modifier = Modifier.size(NexIconSize.Large),
              )
            }
            Text(
              text = item.label,
              style = MaterialTheme.typography.labelMedium,
              color = NexColors.TextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        repeat((columns - rowItems.size).coerceAtLeast(0)) {
          Spacer(modifier = Modifier.weight(1f))
        }
      }
    }
  }
}
