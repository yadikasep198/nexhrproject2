package com.example.core.designsystem.typography

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val PlusJakartaSansFamily = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))
val InterFamily = FontFamily(Font(R.font.inter, FontWeight.Normal))

/**
 * Semantic typography tokens for NexHR.
 * Sizes in sp are [Estimated] from PHASE UI-01A against a 360-390dp Android reference viewport.
 */
object NexTypographyTokens {
  val Display =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.Bold,
      fontSize = 28.sp,
      lineHeight = 34.sp,
      letterSpacing = (-0.5).sp,
    )
  val Headline =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.Bold,
      fontSize = 22.sp,
      lineHeight = 28.sp,
      letterSpacing = (-0.3).sp,
    )
  val Title =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.Bold,
      fontSize = 20.sp,
      lineHeight = 26.sp,
      letterSpacing = (-0.2).sp,
    )
  val TitleMedium =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 15.sp,
      lineHeight = 22.sp,
    )
  val TitleSmall =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 14.sp,
      lineHeight = 20.sp,
    )
  val Body =
    TextStyle(
      fontFamily = InterFamily,
      fontWeight = FontWeight.Normal,
      fontSize = 14.sp,
      lineHeight = 20.sp,
    )
  val BodyMedium =
    TextStyle(
      fontFamily = InterFamily,
      fontWeight = FontWeight.Normal,
      fontSize = 13.sp,
      lineHeight = 18.sp,
    )
  val Label =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 13.sp,
      lineHeight = 18.sp,
    )
  val Caption =
    TextStyle(
      fontFamily = InterFamily,
      fontWeight = FontWeight.Medium,
      fontSize = 11.sp,
      lineHeight = 14.sp,
    )
}

val NexTypography: Typography =
  Typography(
    displaySmall = NexTypographyTokens.Display,
    headlineSmall = NexTypographyTokens.Headline,
    titleLarge = NexTypographyTokens.Title,
    titleMedium = NexTypographyTokens.TitleMedium,
    titleSmall = NexTypographyTokens.TitleSmall,
    bodyLarge = NexTypographyTokens.Body,
    bodyMedium = NexTypographyTokens.BodyMedium,
    bodySmall =
      TextStyle(
        fontFamily = InterFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
      ),
    labelLarge = NexTypographyTokens.Label,
    labelMedium =
      TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
      ),
    labelSmall = NexTypographyTokens.Caption,
  )
