package com.example.core.designsystem.color

import androidx.compose.ui.graphics.Color

/**
 * Centralized color tokens for NexHR derived from PHASE UI-01A pixel sampling and histogram
 * analysis of the 6 official Employee reference screenshots.
 *
 * Values marked [Measured] come directly from PNG histogram/probe sampling.
 * Values marked [Estimated] are standardized Material/Tailwind-aligned neutrals for accessibility.
 */
object NexColors {
  // Brand Emerald / Teal ([Measured] histogram: #0A946A - #11996F, #0E7A5B, #33AD88, #A6EBD8)
  val Primary = Color(0xFF0C936A)
  val PrimaryVariant = Color(0xFF0E7A5B)
  val PrimaryHighlight = Color(0xFF33AD88)
  val PrimaryDark = Color(0xFF065F46) // [Estimated] high-contrast text on mint
  val PrimaryContainer = Color(0xFFECFDF5) // [Measured] #EAFDF7 / #ECFDF5
  val PrimaryPillContainer = Color(0xFFD9F5EA) // [Estimated] aligned with #A6EBD8 tint
  val PrimaryBorder = Color(0xFFA7F3D0) // [Estimated] mint outline border
  val PrimaryUnreadBorder = Color(0xFF86EFAC) // [Estimated] unread notification outline
  val OnPrimary = Color(0xFFFFFFFF)

  // Secondary (Blue accents for Sakit leave & National Holiday badges)
  val Secondary = Color(0xFF0284C7) // [Estimated] aligned with #287899 / #0284C7
  val SecondaryContainer = Color(0xFFE0F2FE)
  val SecondaryBorder = Color(0xFFBAE6FD)
  val OnSecondary = Color(0xFFFFFFFF)

  // Neutrals — Light Theme Default ([Measured] background #F9FCFC, surface #FFFFFF)
  val Background = Color(0xFFF9FCFC)
  val Surface = Color(0xFFFFFFFF)
  val SurfaceVariant = Color(0xFFF1F5F9) // [Estimated] inactive tabs & subtle chips
  val Card = Color(0xFFFFFFFF)
  val Border = Color(0xFFE2E8F0) // [Estimated] hairline 1.dp card border
  val BorderStrong = Color(0xFFCBD5E1) // [Estimated] drag handle & focus-idle border

  // Typography Neutrals ([Measured] #1E232A probe, [Estimated] crisp slate scale)
  val TextPrimary = Color(0xFF0F172A)
  val TextSecondary = Color(0xFF475569)
  val TextMuted = Color(0xFF64748B)
  val TextDisabled = Color(0xFF94A3B8)

  // Semantic Status Tokens (Success, Warning, Error, Info)
  val Success = Color(0xFF0C936A)
  val SuccessBright = Color(0xFF10B981)
  val SuccessContainer = Color(0xFFECFDF5)
  val SuccessBorder = Color(0xFFA7F3D0)

  val Warning = Color(0xFFD07A17) // [Measured] Izin Pribadi progress bar probe
  val WarningContainer = Color(0xFFFEF3C7)
  val WarningBorder = Color(0xFFFDE68A)

  val Error = Color(0xFFDC2626) // [Estimated] aligned with notification badge & invalid GPS
  val ErrorContainer = Color(0xFFFFE4E6)
  val ErrorBorder = Color(0xFFFECDD3)
  val NotificationBadge = Color(0xFFEF4444)

  val Info = Color(0xFF0284C7)
  val InfoContainer = Color(0xFFE0F2FE)
  val InfoBorder = Color(0xFFBAE6FD)

  // Extended Category Accents ([Measured] Cuti Khusus purple #7840D9)
  val Purple = Color(0xFF7840D9)
  val PurpleContainer = Color(0xFFF3E8FF)
  val Rose = Color(0xFFE11D48)
  val RoseContainer = Color(0xFFFFE4E6)

  // Verification Dark Camera Panel ([Measured] histogram #0F182A, teal probe #8ECAC0)
  val NavyPreview = Color(0xFF0F182A)
  val NavyPreviewSurface = Color(0xFF162238)
  val TealAccent = Color(0xFF14B8A6)
  val TealGlow = Color(0xFF34D399)

  // Map Canvas Surface ([Estimated] clean off-white mint-gray street canvas)
  val MapCanvasBg = Color(0xFFEEF4F1)

  // Architectural Dark Theme Neutrals (prepared, NOT active by default)
  val DarkBackground = Color(0xFF0B1218)
  val DarkSurface = Color(0xFF131D27)
  val DarkSurfaceVariant = Color(0xFF1E293B)
  val DarkBorder = Color(0xFF283546)
  val DarkTextPrimary = Color(0xFFF1F5F9)
  val DarkTextSecondary = Color(0xFFCBD5E1)
  val DarkPrimaryContainer = Color(0xFF0B3B2D)
}
