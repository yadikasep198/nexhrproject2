package com.example.core.designsystem.components.card

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexProgressIndicator
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.dimension.NexDimensions
import com.example.core.designsystem.dimension.NexElevation
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing

/** Standard flat NexHR card with hairline border matching reference screenshots. */
@Composable
fun NexCard(
  modifier: Modifier = Modifier,
  backgroundColor: Color = NexColors.Card,
  borderColor: Color = NexColors.Border,
  shape: Shape = RoundedCornerShape(NexRadius.Medium),
  elevation: Dp = NexElevation.None,
  contentPadding: PaddingValues = PaddingValues(NexSpacing.CardPadding),
  onClick: (() -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  Surface(
    modifier =
      modifier.then(
        if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier
      ),
    shape = shape,
    color = backgroundColor,
    border = BorderStroke(1.dp, borderColor),
    shadowElevation = elevation,
  ) {
    Column(modifier = Modifier.padding(contentPadding), content = content)
  }
}

/** Elevated card variant for floating overlays or emphasized KPI highlights. */
@Composable
fun NexElevatedCard(
  modifier: Modifier = Modifier,
  backgroundColor: Color = NexColors.Card,
  shape: Shape = RoundedCornerShape(NexRadius.Medium),
  contentPadding: PaddingValues = PaddingValues(NexSpacing.CardPadding),
  onClick: (() -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  NexCard(
    modifier = modifier,
    backgroundColor = backgroundColor,
    borderColor = NexColors.Border.copy(alpha = 0.5f),
    shape = shape,
    elevation = NexElevation.Medium,
    contentPadding = contentPadding,
    onClick = onClick,
    content = content,
  )
}

/** Outlined card variant highlighting active or mint-tinted containers. */
@Composable
fun NexOutlinedCard(
  modifier: Modifier = Modifier,
  borderColor: Color = NexColors.PrimaryBorder,
  backgroundColor: Color = NexColors.PrimaryContainer,
  shape: Shape = RoundedCornerShape(NexRadius.Medium),
  contentPadding: PaddingValues = PaddingValues(NexSpacing.CardPadding),
  onClick: (() -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  NexCard(
    modifier = modifier,
    backgroundColor = backgroundColor,
    borderColor = borderColor,
    shape = shape,
    elevation = NexElevation.None,
    contentPadding = contentPadding,
    onClick = onClick,
    content = content,
  )
}

/** Metric/KPI summary card reusable for Leave, Payroll, Manager, HR, and Finance dashboards. */
@Composable
fun NexSummaryCard(
  title: String,
  primaryValue: String,
  modifier: Modifier = Modifier,
  valueSuffix: String? = null,
  subtitle: String? = null,
  icon: ImageVector? = null,
  accentColor: Color = NexColors.Primary,
  progress: Float? = null,
  badgeText: String? = null,
  onClick: (() -> Unit)? = null,
) {
  NexCard(
    modifier = modifier.heightIn(min = NexDimensions.CardMinimumHeight),
    contentPadding = PaddingValues(14.dp),
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = NexColors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = accentColor,
          modifier = Modifier.size(16.dp),
        )
      }
    }
    Spacer(modifier = Modifier.height(NexSpacing.Small))
    Row(
      verticalAlignment = Alignment.Bottom,
      horizontalArrangement = Arrangement.spacedBy(NexSpacing.ExtraSmall),
    ) {
      Text(
        text = primaryValue,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
        color = NexColors.TextPrimary,
        maxLines = 1,
      )
      if (valueSuffix != null) {
        Text(
          text = valueSuffix,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextMuted,
          modifier = Modifier.padding(bottom = 2.dp),
        )
      }
    }
    if (progress != null) {
      Spacer(modifier = Modifier.height(NexSpacing.Small))
      NexProgressIndicator(progress = progress, color = accentColor)
    }
    if (subtitle != null || badgeText != null) {
      Spacer(modifier = Modifier.height(6.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (subtitle != null) {
          Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
        }
        if (badgeText != null) {
          NexStatusBadge(text = badgeText, style = NexBadgeStyle.Success)
        }
      }
    }
  }
}

/** Interactive action card with leading accent icon box and trailing chevron. */
@Composable
fun NexActionCard(
  title: String,
  subtitle: String,
  icon: ImageVector,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  iconTint: Color = NexColors.Primary,
  iconContainerColor: Color = NexColors.PrimaryContainer,
  badgeText: String? = null,
  testTag: String? = null,
) {
  NexCard(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = NexDimensions.CardMinimumHeight)
        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
    ) {
      Box(
        modifier =
          Modifier.size(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(iconContainerColor),
        contentAlignment = Alignment.Center,
      ) {
        Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(21.dp))
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextMuted,
        )
      }
      if (badgeText != null) {
        NexStatusBadge(text = badgeText, style = NexBadgeStyle.Info)
      } else {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
          contentDescription = null,
          tint = NexColors.TextDisabled,
          modifier = Modifier.size(22.dp),
        )
      }
    }
  }
}

/** Semantic alias for Profile menu cards matching Screenshot 6. */
@Composable
fun NexProfileMenuCard(
  icon: ImageVector,
  title: String,
  subtitle: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  testTag: String? = null,
) {
  NexActionCard(
    title = title,
    subtitle = subtitle,
    icon = icon,
    onClick = onClick,
    modifier = modifier,
    testTag = testTag,
  )
}

/** Notification / Announcement card matching Screenshot 5 (mint highlight when unread). */
@Composable
fun NexNotificationCard(
  title: String,
  body: String,
  timestamp: String,
  isUnread: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val bg = if (isUnread) NexColors.PrimaryContainer else NexColors.Surface
  val border = if (isUnread) NexColors.PrimaryUnreadBorder else NexColors.Border
  NexCard(
    modifier = modifier.fillMaxWidth(),
    backgroundColor = bg,
    borderColor = border,
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
    onClick = onClick,
  ) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Box(modifier = Modifier.padding(top = 5.dp).size(10.dp), contentAlignment = Alignment.Center) {
        if (isUnread) {
          Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(NexColors.Primary))
        }
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NexSpacing.ExtraSmall)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text = body,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
          maxLines = 3,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = timestamp,
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }
    }
  }
}

/** Attendance / timeline history row card matching Screenshot 3. */
@Composable
fun NexHistoryCard(
  leadingTopLabel: String,
  leadingBottomLabel: String,
  title: String,
  subtitle: String,
  statusText: String,
  statusStyle: NexBadgeStyle,
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
) {
  NexCard(
    modifier = modifier.fillMaxWidth(),
    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp),
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
    ) {
      Column(
        modifier =
          Modifier.width(46.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(NexColors.SurfaceVariant),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        Text(
          text = leadingTopLabel,
          style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
          color = NexColors.TextMuted,
        )
        Text(
          text = leadingBottomLabel,
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextMuted,
        )
      }
      NexStatusBadge(text = statusText, style = statusStyle)
    }
  }
}
