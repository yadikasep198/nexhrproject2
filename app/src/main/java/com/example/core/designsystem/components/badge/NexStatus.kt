package com.example.core.designsystem.components.badge

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.shape.NexRadius

enum class NexBadgeStyle {
  Success,
  Warning,
  Error,
  Info,
  Neutral,
  SolidSuccess,
}

/** Pill status badge pairing text label with semantic color (never color alone). */
@Composable
fun NexStatusBadge(
  text: String,
  style: NexBadgeStyle = NexBadgeStyle.Neutral,
  modifier: Modifier = Modifier,
  showDot: Boolean = false,
) {
  val (bg, fg, border) =
    when (style) {
      NexBadgeStyle.Success ->
        Triple(NexColors.SuccessContainer, NexColors.Success, NexColors.SuccessBorder)
      NexBadgeStyle.SolidSuccess ->
        Triple(NexColors.Success, NexColors.OnPrimary, NexColors.Success)
      NexBadgeStyle.Warning ->
        Triple(NexColors.WarningContainer, NexColors.Warning, NexColors.WarningBorder)
      NexBadgeStyle.Error ->
        Triple(NexColors.ErrorContainer, NexColors.Error, NexColors.ErrorBorder)
      NexBadgeStyle.Info ->
        Triple(NexColors.InfoContainer, NexColors.Info, NexColors.InfoBorder)
      NexBadgeStyle.Neutral ->
        Triple(NexColors.SurfaceVariant, NexColors.TextSecondary, NexColors.Border)
    }

  Surface(
    modifier = modifier.semantics { contentDescription = "Status: $text" },
    shape = RoundedCornerShape(NexRadius.Pill),
    color = bg,
    border = BorderStroke(1.dp, border),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      if (showDot) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(fg))
      }
      Text(
        text = text,
        color = fg,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        maxLines = 1,
      )
    }
  }
}

/** Compact inline indicator pairing a colored status dot with accessible text label. */
@Composable
fun NexStatusIndicator(
  label: String,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.semantics { contentDescription = "Indikator: $label" },
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = NexColors.TextSecondary,
      maxLines = 1,
    )
  }
}

/** Rounded linear progress indicator used in Leave balance & KPI cards. */
@Composable
fun NexProgressIndicator(
  progress: Float,
  modifier: Modifier = Modifier,
  color: Color = NexColors.Primary,
  trackColor: Color = NexColors.SurfaceVariant,
  height: Dp = 6.dp,
) {
  LinearProgressIndicator(
    progress = { progress.coerceIn(0f, 1f) },
    color = color,
    trackColor = trackColor,
    strokeCap = StrokeCap.Round,
    modifier = modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(NexRadius.Pill)),
  )
}
