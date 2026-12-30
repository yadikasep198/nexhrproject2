package com.example.core.designsystem.color

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

/** Light theme scheme matching the 6 approved official NexHR screenshots. */
val NexLightColorScheme: ColorScheme =
  lightColorScheme(
    primary = NexColors.Primary,
    onPrimary = NexColors.OnPrimary,
    primaryContainer = NexColors.PrimaryPillContainer,
    onPrimaryContainer = NexColors.PrimaryDark,
    secondary = NexColors.Secondary,
    onSecondary = NexColors.OnSecondary,
    secondaryContainer = NexColors.SecondaryContainer,
    onSecondaryContainer = NexColors.Secondary,
    tertiary = NexColors.Purple,
    onTertiary = NexColors.OnPrimary,
    tertiaryContainer = NexColors.PurpleContainer,
    background = NexColors.Background,
    onBackground = NexColors.TextPrimary,
    surface = NexColors.Surface,
    onSurface = NexColors.TextPrimary,
    surfaceVariant = NexColors.SurfaceVariant,
    onSurfaceVariant = NexColors.TextSecondary,
    outline = NexColors.Border,
    outlineVariant = NexColors.BorderStrong,
    error = NexColors.Error,
    onError = NexColors.OnPrimary,
    errorContainer = NexColors.ErrorContainer,
    onErrorContainer = NexColors.Error,
  )

/**
 * Architectural dark color scheme prepared for future settings toggle.
 * Not enabled by default so initial rendering matches the approved light reference screenshots.
 */
val NexDarkColorScheme: ColorScheme =
  darkColorScheme(
    primary = NexColors.PrimaryHighlight,
    onPrimary = NexColors.PrimaryDark,
    primaryContainer = NexColors.DarkPrimaryContainer,
    onPrimaryContainer = NexColors.PrimaryContainer,
    secondary = NexColors.Secondary,
    onSecondary = NexColors.OnSecondary,
    secondaryContainer = NexColors.DarkSurfaceVariant,
    onSecondaryContainer = NexColors.SecondaryBorder,
    tertiary = NexColors.Purple,
    background = NexColors.DarkBackground,
    onBackground = NexColors.DarkTextPrimary,
    surface = NexColors.DarkSurface,
    onSurface = NexColors.DarkTextPrimary,
    surfaceVariant = NexColors.DarkSurfaceVariant,
    onSurfaceVariant = NexColors.DarkTextSecondary,
    outline = NexColors.DarkBorder,
    outlineVariant = NexColors.DarkBorder,
    error = NexColors.Error,
    onError = NexColors.OnPrimary,
    errorContainer = NexColors.ErrorContainer,
    onErrorContainer = NexColors.Error,
  )
