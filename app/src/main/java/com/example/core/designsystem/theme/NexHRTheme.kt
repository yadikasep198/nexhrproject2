package com.example.core.designsystem.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexDarkColorScheme
import com.example.core.designsystem.color.NexLightColorScheme
import com.example.core.designsystem.shape.NexShapes
import com.example.core.designsystem.typography.NexTypography

/** Responsive layout tier used across phones, foldables, and tablets. */
enum class NexWindowTier {
  COMPACT,
  MEDIUM,
  EXPANDED,
}

@Immutable
data class NexLayoutSpec(
  val tier: NexWindowTier = NexWindowTier.COMPACT,
  val horizontalPadding: Dp = 16.dp,
  val maxContentWidth: Dp = Dp.Unspecified,
)

val LocalNexLayoutSpec = staticCompositionLocalOf { NexLayoutSpec() }

/**
 * Global NexHR theme used identically across Employee and all future management/admin roles.
 * Defaults to Light theme (`darkTheme = false`) to preserve the approved reference screenshots.
 */
@Composable
fun NexHRTheme(
  darkTheme: Boolean = false,
  layoutSpec: NexLayoutSpec = NexLayoutSpec(),
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) NexDarkColorScheme else NexLightColorScheme

  CompositionLocalProvider(LocalNexLayoutSpec provides layoutSpec) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = NexTypography,
      shapes = NexShapes,
      content = content,
    )
  }
}
