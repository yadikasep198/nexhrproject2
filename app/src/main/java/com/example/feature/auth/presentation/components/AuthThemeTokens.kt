package com.example.feature.auth.presentation.components

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.core.designsystem.typography.PlusJakartaSansFamily

/**
 * Exact Emerald visual identity tokens for NexHR Authentication UI
 * anchored strictly to the 7 reference screenshots.
 */
object AuthPalette {
  val EmeraldPrimary = Color(0xFF059669)
  val EmeraldDeep = Color(0xFF047857)
  val EmeraldDark = Color(0xFF064E3B)
  val HeroTop = Color(0xFF047F60)
  val HeroMid = Color(0xFF059669)
  val HeroBottom = Color(0xFF047857)
  val LightEmerald = Color(0xFFECFDF5)
  val LightEmeraldBorder = Color(0xFFD1FAE5)
  val Mint = Color(0xFFA7F3D0)
  val DisabledEmerald = Color(0xFF7ECEB5)
  val DisabledButtonText = Color(0xFFFFFFFF)
  val White = Color(0xFFFFFFFF)

  val TextPrimary = Color(0xFF0F172A)
  val TextSecondary = Color(0xFF64748B)
  val TextMuted = Color(0xFF94A3B8)
  val InputBackground = Color(0xFFF8FAFC)
  val Border = Color(0xFFE2E8F0)
  val SheetHandle = Color(0xFFE2E8F0)

  val PendingBg = Color(0xFFFFFBEB)
  val PendingBorder = Color(0xFFFDE68A)
  val PendingText = Color(0xFFB45309)

  val ErrorBg = Color(0xFFFFF1F2)
  val ErrorBorder = Color(0xFFFECDD3)
  val ErrorText = Color(0xFFBE123C)
  val ErrorAccent = Color(0xFFE11D48)

  val Amber = Color(0xFFD97706)
  val Teal = Color(0xFF0D9488)
}

object AuthType {
  val HeroHeadline =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.ExtraBold,
      fontSize = 21.sp,
      lineHeight = 27.sp,
      letterSpacing = (-0.3).sp,
    )
  val HeroSubtitle =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.Normal,
      fontSize = 13.sp,
      lineHeight = 19.sp,
    )
  val SheetHeading =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.ExtraBold,
      fontSize = 25.sp,
      lineHeight = 31.sp,
      letterSpacing = (-0.4).sp,
    )
  val SheetSubtitle =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.Normal,
      fontSize = 14.sp,
      lineHeight = 20.sp,
    )
  val FieldLabel =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 13.sp,
      lineHeight = 18.sp,
    )
  val InputText =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.Normal,
      fontSize = 14.5.sp,
      lineHeight = 20.sp,
    )
  val ButtonText =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.Bold,
      fontSize = 15.sp,
      lineHeight = 20.sp,
    )
  val BodySmall =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.Normal,
      fontSize = 12.5.sp,
      lineHeight = 18.sp,
    )
  val MicroUpper =
    TextStyle(
      fontFamily = PlusJakartaSansFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 10.5.sp,
      lineHeight = 14.sp,
      letterSpacing = 0.5.sp,
    )
}

object AuthMotionSpec {
  val NaturalEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
  const val PAGE_TRANSITION_MS = 320
  const val SHEET_ENTRANCE_MS = 360
  const val FOCUS_BORDER_MS = 180
}

@Composable
fun rememberPrefersReducedMotion(): Boolean {
  val context = LocalContext.current
  return remember(context) {
    runCatching {
      val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
      scale == 0f
    }.getOrDefault(false)
  }
}

@Composable
fun rememberFloatingOffsetY(
  amplitudeDp: Float = 5f,
  durationMs: Int = 3400,
  reducedMotion: Boolean = rememberPrefersReducedMotion(),
): Float {
  if (reducedMotion) return 0f
  val transition = rememberInfiniteTransition(label = "auth_float")
  val value by transition.animateFloat(
    initialValue = -amplitudeDp,
    targetValue = amplitudeDp,
    animationSpec =
      infiniteRepeatable(
        animation = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
        repeatMode = RepeatMode.Reverse,
      ),
    label = "float_y",
  )
  return value
}

@Composable
fun rememberSubtlePulse(
  minAlpha: Float = 0.12f,
  maxAlpha: Float = 0.24f,
  durationMs: Int = 4200,
  reducedMotion: Boolean = rememberPrefersReducedMotion(),
): Float {
  if (reducedMotion) return (minAlpha + maxAlpha) * 0.5f
  val transition = rememberInfiniteTransition(label = "auth_glow_pulse")
  val value by transition.animateFloat(
    initialValue = minAlpha,
    targetValue = maxAlpha,
    animationSpec =
      infiniteRepeatable(
        animation = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
        repeatMode = RepeatMode.Reverse,
      ),
    label = "glow_alpha",
  )
  return value
}

@Composable
fun rememberShakeTranslationX(errorTrigger: String?): Float {
  val reducedMotion = rememberPrefersReducedMotion()
  val offsetX = remember { Animatable(0f) }
  LaunchedEffect(errorTrigger) {
    if (!errorTrigger.isNullOrBlank() && !reducedMotion) {
      val pattern = listOf(-10f, 10f, -7f, 7f, -4f, 0f)
      for (target in pattern) {
        offsetX.animateTo(target, animationSpec = tween(durationMillis = 42))
      }
    } else {
      offsetX.snapTo(0f)
    }
  }
  return offsetX.value
}

@Composable
fun AuthStaggeredReveal(
  visible: Boolean = true,
  delayMillis: Int = 0,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  val reducedMotion = rememberPrefersReducedMotion()
  if (reducedMotion) {
    if (visible) content()
    return
  }
  AnimatedVisibility(
    visible = visible,
    modifier = modifier,
    enter =
      fadeIn(
        animationSpec = tween(durationMillis = 280, delayMillis = delayMillis, easing = AuthMotionSpec.NaturalEasing),
      ) +
        slideInVertically(
          animationSpec =
            spring(
              dampingRatio = 0.88f,
              stiffness = Spring.StiffnessMediumLow,
            ),
          initialOffsetY = { it / 5 },
        ),
    exit = fadeOut(animationSpec = tween(180)) + slideOutVertically(targetOffsetY = { it / 8 }),
  ) {
    content()
  }
}

fun Modifier.softFloatingTranslation(offsetYDp: Float): Modifier =
  this.graphicsLayer {
    translationY = offsetYDp * density
  }
