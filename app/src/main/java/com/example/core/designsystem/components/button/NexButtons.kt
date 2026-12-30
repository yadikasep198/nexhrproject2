package com.example.core.designsystem.components.button

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.dimension.NexDimensions
import com.example.core.designsystem.dimension.NexIconSize
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing

/** Primary emerald pill button used across main actions in NexHR. */
@Composable
fun NexPrimaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  isLoading: Boolean = false,
  leadingIcon: ImageVector? = null,
  containerColor: Color = NexColors.Primary,
  contentColor: Color = NexColors.OnPrimary,
  shape: Shape = RoundedCornerShape(NexRadius.Pill),
  testTag: String? = null,
) {
  Button(
    onClick = onClick,
    enabled = enabled && !isLoading,
    shape = shape,
    colors =
      ButtonDefaults.buttonColors(
        containerColor = containerColor,
        contentColor = contentColor,
        disabledContainerColor = NexColors.SurfaceVariant,
        disabledContentColor = NexColors.TextDisabled,
      ),
    contentPadding = PaddingValues(horizontal = NexSpacing.Large + 4.dp, vertical = 14.dp),
    modifier =
      modifier
        .heightIn(min = NexDimensions.ButtonHeight)
        .semantics {
          if (isLoading) stateDescription = "Sedang memproses"
          else if (!enabled) stateDescription = "Nonaktif"
        }
        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
  ) {
    if (isLoading) {
      CircularProgressIndicator(
        color = contentColor,
        strokeWidth = 2.dp,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(NexSpacing.Small))
    } else if (leadingIcon != null) {
      Icon(
        imageVector = leadingIcon,
        contentDescription = null,
        modifier = Modifier.size(19.dp),
      )
      Spacer(modifier = Modifier.width(NexSpacing.Small))
    }
    Text(
      text = text,
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/** Secondary subtle-surface action button (e.g., `Batal` inside Verification Sheet). */
@Composable
fun NexSecondaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  leadingIcon: ImageVector? = null,
  containerColor: Color = NexColors.SurfaceVariant,
  contentColor: Color = NexColors.TextPrimary,
  borderColor: Color = Color.Transparent,
  shape: Shape = RoundedCornerShape(14.dp),
  testTag: String? = null,
) {
  OutlinedButton(
    onClick = onClick,
    enabled = enabled,
    shape = shape,
    border =
      if (borderColor == Color.Transparent) null else BorderStroke(1.dp, borderColor),
    colors =
      ButtonDefaults.outlinedButtonColors(
        containerColor = containerColor,
        contentColor = contentColor,
        disabledContentColor = NexColors.TextDisabled,
      ),
    contentPadding = PaddingValues(horizontal = NexSpacing.Large, vertical = 13.dp),
    modifier =
      modifier
        .heightIn(min = NexDimensions.MinTouchTarget)
        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
  ) {
    if (leadingIcon != null) {
      Icon(imageVector = leadingIcon, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(modifier = Modifier.width(6.dp))
    }
    Text(
      text = text,
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/** Outlined emerald button for secondary high-visibility actions. */
@Composable
fun NexOutlinedButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  leadingIcon: ImageVector? = null,
  borderColor: Color = NexColors.Primary,
  contentColor: Color = NexColors.Primary,
  shape: Shape = RoundedCornerShape(14.dp),
  testTag: String? = null,
) {
  NexSecondaryButton(
    text = text,
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    leadingIcon = leadingIcon,
    containerColor = NexColors.Surface,
    contentColor = if (enabled) contentColor else NexColors.TextDisabled,
    borderColor = if (enabled) borderColor else NexColors.Border,
    shape = shape,
    testTag = testTag,
  )
}

/** Inline emerald text button with minimum 48dp touch height. */
@Composable
fun NexTextButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  contentColor: Color = NexColors.Primary,
  testTag: String? = null,
) {
  TextButton(
    onClick = onClick,
    enabled = enabled,
    colors =
      ButtonDefaults.textButtonColors(
        contentColor = contentColor,
        disabledContentColor = NexColors.TextDisabled,
      ),
    modifier =
      modifier
        .heightIn(min = NexDimensions.MinTouchTarget)
        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/** Dedicated loading button wrapper for async submit actions. */
@Composable
fun NexLoadingButton(
  text: String,
  loadingText: String,
  isLoading: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  testTag: String? = null,
) {
  NexPrimaryButton(
    text = if (isLoading) loadingText else text,
    onClick = onClick,
    enabled = enabled,
    isLoading = isLoading,
    modifier = modifier,
    testTag = testTag,
  )
}

/** Accessible 48dp icon button with optional circular border and notification badge dot. */
@Composable
fun NexIconButton(
  icon: ImageVector,
  contentDescription: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  tint: Color = NexColors.TextPrimary,
  showBadgeDot: Boolean = false,
  outlinedCircle: Boolean = false,
  testTag: String? = null,
) {
  Box(
    modifier =
      modifier
        .semantics { this.contentDescription = contentDescription }
        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    contentAlignment = Alignment.Center,
  ) {
    IconButton(onClick = onClick, enabled = enabled) {
      Box(
        modifier =
          if (outlinedCircle) {
            Modifier.size(NexDimensions.AvatarSmall)
              .clip(CircleShape)
              .background(NexColors.Surface)
              .border(1.dp, NexColors.Border, CircleShape)
          } else {
            Modifier.size(NexDimensions.AvatarSmall)
          },
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = icon,
          contentDescription = contentDescription,
          tint = if (enabled) tint else NexColors.TextDisabled,
          modifier = Modifier.size(NexIconSize.Medium),
        )
        if (showBadgeDot) {
          Box(
            modifier =
              Modifier.align(Alignment.TopEnd)
                .offset(x = (-9).dp, y = 9.dp)
                .size(8.dp)
                .clip(CircleShape)
                .background(NexColors.NotificationBadge)
                .border(1.5.dp, NexColors.Surface, CircleShape)
          )
        }
      }
    }
  }
}
