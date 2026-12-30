package com.example.core.designsystem.components.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.button.NexIconButton
import com.example.core.designsystem.dimension.NexDimensions
import com.example.core.designsystem.dimension.NexIconSize
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing

/** Generic destination model allowing other roles to configure NexBottomNavigation without duplicating UI. */
data class NexNavDestination(
  val id: String,
  val label: String,
  val activeIcon: ImageVector,
  val inactiveIcon: ImageVector,
  val badgeCount: Int = 0,
)

/** Fixed 5-item Employee Bottom Navigation order matching official NexHR reference screenshots. */
enum class NexBottomNavTab(
  val route: String,
  val label: String,
  val activeIcon: ImageVector,
  val inactiveIcon: ImageVector,
) {
  BERANDA("beranda", "Beranda", Icons.Rounded.Home, Icons.Outlined.Home),
  ABSENSI("absensi", "Absensi", Icons.Rounded.Schedule, Icons.Outlined.Schedule),
  CUTI("cuti", "Cuti", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth),
  MASUK("masuk", "Masuk", Icons.Rounded.Inbox, Icons.Outlined.Inbox),
  PROFIL("profil", "Profil", Icons.Rounded.Person, Icons.Outlined.Person),
}

@Composable
fun NexTopBar(
  title: String,
  modifier: Modifier = Modifier,
  onRefreshClick: (() -> Unit)? = null,
  onServicesClick: (() -> Unit)? = null,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = NexDimensions.TopBarHeight)
        .background(NexColors.Surface)
        .padding(start = NexSpacing.ScreenPadding, end = 6.dp, top = 8.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
      if (onRefreshClick != null) {
        NexIconButton(
          icon = Icons.Rounded.Refresh,
          contentDescription = "Muat ulang data",
          onClick = onRefreshClick,
          tint = NexColors.TextSecondary,
          testTag = "topbar_refresh_button",
        )
      }
      if (onServicesClick != null) {
        NexIconButton(
          icon = Icons.Rounded.GridView,
          contentDescription = "Semua layanan",
          onClick = onServicesClick,
          tint = NexColors.TextPrimary,
          testTag = "topbar_services_button",
        )
      }
    }
  }
}

@Composable
fun NexSectionHeader(
  title: String,
  modifier: Modifier = Modifier,
  actionText: String? = null,
  onActionClick: (() -> Unit)? = null,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
    )
    if (actionText != null && onActionClick != null) {
      Row(
        modifier =
          Modifier.minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onActionClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = actionText,
          style = MaterialTheme.typography.labelLarge,
          color = NexColors.Primary,
        )
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
          contentDescription = null,
          tint = NexColors.Primary,
          modifier = Modifier.size(NexIconSize.Small),
        )
      }
    }
  }
}

data class NexTabItem(val id: String, val label: String, val badgeCount: Int = 0)

@Composable
fun NexTabRow(
  tabs: List<NexTabItem>,
  selectedTabId: String,
  onSelectTab: (String) -> Unit,
  modifier: Modifier = Modifier,
  trailingActionText: String? = null,
  onTrailingActionClick: (() -> Unit)? = null,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      tabs.forEach { tab ->
        val isSelected = tab.id == selectedTabId
        Surface(
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(NexRadius.Pill))
              .clickable(role = Role.Tab) { onSelectTab(tab.id) }
              .semantics { selected = isSelected }
              .testTag("tab_${tab.id}"),
          shape = RoundedCornerShape(NexRadius.Pill),
          color = if (isSelected) NexColors.Surface else NexColors.SurfaceVariant,
          border = BorderStroke(1.dp, if (isSelected) NexColors.Primary else Color.Transparent),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = tab.label,
              style =
                MaterialTheme.typography.labelLarge.copy(
                  fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                ),
              color = if (isSelected) NexColors.Primary else NexColors.TextSecondary,
              maxLines = 1,
            )
            if (tab.badgeCount > 0) {
              Box(
                modifier =
                  Modifier.clip(RoundedCornerShape(NexRadius.Pill))
                    .background(NexColors.Primary)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = tab.badgeCount.toString(),
                  color = NexColors.OnPrimary,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                )
              }
            }
          }
        }
      }
    }
    if (trailingActionText != null && onTrailingActionClick != null) {
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = trailingActionText,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = NexColors.Primary,
        modifier =
          Modifier.minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onTrailingActionClick)
            .padding(horizontal = 6.dp, vertical = 8.dp)
            .testTag("tab_trailing_action"),
      )
    }
  }
}

/** Single reusable bottom navigation item with animated pill capsule and optional count badge. */
@Composable
fun RowScope.NexNavigationItem(
  destination: NexNavDestination,
  isSelected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val pillColor by
    animateColorAsState(
      targetValue = if (isSelected) NexColors.PrimaryPillContainer else Color.Transparent,
      label = "nav_pill_color",
    )
  val iconTint by
    animateColorAsState(
      targetValue = if (isSelected) NexColors.PrimaryDark else NexColors.TextMuted,
      label = "nav_icon_tint",
    )
  val semanticsDesc =
    if (destination.badgeCount > 0) "${destination.label}, ${destination.badgeCount} belum dibaca"
    else destination.label

  Column(
    modifier =
      modifier
        .weight(1f)
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Tab, onClick = onClick)
        .semantics {
          selected = isSelected
          contentDescription = semanticsDesc
        }
        .padding(vertical = 4.dp)
        .testTag("nav_${destination.id}"),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Box(contentAlignment = Alignment.Center) {
      Box(
        modifier =
          Modifier.width(56.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(NexRadius.Pill))
            .background(pillColor),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = if (isSelected) destination.activeIcon else destination.inactiveIcon,
          contentDescription = null,
          tint = iconTint,
          modifier = Modifier.size(NexIconSize.Medium),
        )
      }
      if (destination.badgeCount > 0) {
        Box(
          modifier =
            Modifier.align(Alignment.TopEnd)
              .offset(x = (-8).dp, y = (-2).dp)
              .height(17.dp)
              .clip(RoundedCornerShape(NexRadius.Pill))
              .background(NexColors.NotificationBadge)
              .border(1.5.dp, NexColors.Surface, RoundedCornerShape(NexRadius.Pill))
              .padding(horizontal = 4.5.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = if (destination.badgeCount > 99) "99+" else destination.badgeCount.toString(),
            color = Color.White,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 10.sp,
          )
        }
      }
    }
    Spacer(modifier = Modifier.height(2.dp))
    Text(
      text = destination.label,
      style =
        MaterialTheme.typography.labelSmall.copy(
          fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
        ),
      color = iconTint,
      maxLines = 1,
    )
  }
}

/** Role-configurable NexHR Bottom Navigation wrapper. */
@Composable
fun NexBottomNavigationBar(
  destinations: List<NexNavDestination>,
  selectedId: String,
  onSelect: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier =
      modifier
        .fillMaxWidth()
        .background(NexColors.Surface)
        .windowInsetsPadding(WindowInsets.navigationBars)
  ) {
    HorizontalDivider(thickness = 1.dp, color = NexColors.Border)
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(min = NexDimensions.BottomNavigationHeight)
          .padding(horizontal = 4.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.SpaceAround,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      destinations.forEach { dest ->
        NexNavigationItem(
          destination = dest,
          isSelected = dest.id == selectedId,
          onClick = { onSelect(dest.id) },
        )
      }
    }
  }
}

/** Canonical 5-item Employee Bottom Navigation preserving Screenshot 1-6 order and visuals. */
@Composable
fun NexBottomNavigation(
  currentTab: NexBottomNavTab,
  unreadInboxCount: Int,
  onSelectTab: (NexBottomNavTab) -> Unit,
  modifier: Modifier = Modifier,
) {
  val destinations =
    NexBottomNavTab.entries.map { tab ->
      NexNavDestination(
        id = tab.route,
        label = tab.label,
        activeIcon = tab.activeIcon,
        inactiveIcon = tab.inactiveIcon,
        badgeCount = if (tab == NexBottomNavTab.MASUK) unreadInboxCount else 0,
      )
    }
  NexBottomNavigationBar(
    destinations = destinations,
    selectedId = currentTab.route,
    onSelect = { id ->
      NexBottomNavTab.entries.firstOrNull { it.route == id }?.let(onSelectTab)
    },
    modifier = modifier,
  )
}
