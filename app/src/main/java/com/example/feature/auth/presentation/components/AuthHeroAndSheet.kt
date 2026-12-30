package com.example.feature.auth.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class AuthHeroIllustrationKind {
  LOGIN_DASHBOARD,
  FORGOT_SHIELD,
  RESET_PADLOCK,
  INVITATION_COLLAB,
  ACTIVATION_PROFILE,
  ORG_WORKSPACE,
}

/**
 * Shared Emerald Gradient + Subtle Dot Pattern + Radial Soft Glow Background matching screenshots.
 */
@Composable
fun EmeraldHeroSurface(
  modifier: Modifier = Modifier,
  showFloatingOrbs: Boolean = true,
  content: @Composable () -> Unit = {},
) {
  val reducedMotion = rememberPrefersReducedMotion()
  val glowAlpha = rememberSubtlePulse(minAlpha = 0.12f, maxAlpha = 0.22f, reducedMotion = reducedMotion)
  val driftY = rememberFloatingOffsetY(amplitudeDp = 3f, durationMs = 4600, reducedMotion = reducedMotion)

  Box(
    modifier =
      modifier.background(
        brush =
          Brush.verticalGradient(
            colors = listOf(AuthPalette.HeroTop, AuthPalette.HeroMid, AuthPalette.HeroBottom),
          ),
      ),
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      // Subtle dot pattern matching screenshots
      val spacingPx = 18.dp.toPx()
      val dotRadiusPx = 1.05.dp.toPx()
      val cols = (size.width / spacingPx).toInt() + 1
      val rows = (size.height / spacingPx).toInt() + 1
      for (r in 0..rows) {
        for (c in 0..cols) {
          drawCircle(
            color = Color.White.copy(alpha = 0.085f),
            radius = dotRadiusPx,
            center = Offset(c * spacingPx + spacingPx * 0.5f, r * spacingPx + spacingPx * 0.5f),
          )
        }
      }

      // Soft ambient glow behind illustration center
      drawCircle(
        brush =
          Brush.radialGradient(
            colors = listOf(AuthPalette.Mint.copy(alpha = glowAlpha), Color.Transparent),
            center = Offset(size.width * 0.5f, size.height * 0.44f),
            radius = size.width * 0.56f,
          ),
        radius = size.width * 0.56f,
        center = Offset(size.width * 0.5f, size.height * 0.44f),
      )

      if (showFloatingOrbs) {
        drawCircle(
          color = Color.White.copy(alpha = 0.045f),
          radius = 68.dp.toPx(),
          center = Offset(size.width * 0.92f, size.height * 0.14f + driftY * density),
        )
        drawCircle(
          color = Color.White.copy(alpha = 0.035f),
          radius = 48.dp.toPx(),
          center = Offset(size.width * 0.08f, size.height * 0.72f - driftY * density),
        )
      }
    }
    content()
  }
}

/**
 * Branded NexHR Header with hexagonal shield badge + optional Back button or Right Pill Badge.
 */
@Composable
fun AuthHeader(
  modifier: Modifier = Modifier,
  showBackButton: Boolean = false,
  onBackClick: (() -> Unit)? = null,
  backTestTag: String = "auth_header_back",
  rightBadgeText: String? = null,
  centerLogoWhenNoBadge: Boolean = showBackButton,
) {
  Row(
    modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    if (showBackButton && onBackClick != null) {
      Surface(
        shape = CircleShape,
        color = Color.White.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
        modifier = Modifier.size(48.dp),
      ) {
        IconButton(
          onClick = onBackClick,
          modifier = Modifier.fillMaxSize().testTag(backTestTag),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "Kembali",
            tint = Color.White,
            modifier = Modifier.size(20.dp),
          )
        }
      }

      if (centerLogoWhenNoBadge) {
        NexHRBrandLogoMark()
        Spacer(modifier = Modifier.size(48.dp))
      } else {
        NexHRBrandLogoMark()
      }
    } else if (centerLogoWhenNoBadge) {
      Spacer(modifier = Modifier.width(8.dp))
      NexHRBrandLogoMark()
      Spacer(modifier = Modifier.width(8.dp))
    } else {
      NexHRBrandLogoMark()
    }

    if (!rightBadgeText.isNullOrBlank()) {
      Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.White.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
      ) {
        Text(
          text = rightBadgeText,
          style = AuthType.MicroUpper.copy(fontSize = 10.5.sp, letterSpacing = 0.4.sp),
          color = Color.White,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
      }
    }
  }
}

@Composable
fun NexHRBrandLogoMark(modifier: Modifier = Modifier) {
  Row(
    modifier = modifier,
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(9.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(10.dp),
      color = Color.White.copy(alpha = 0.16f),
      border = BorderStroke(1.dp, Color.White.copy(alpha = 0.26f)),
      modifier = Modifier.size(34.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(18.dp)) {
          val cx = size.width / 2f
          val cy = size.height / 2f
          val r = size.minDimension * 0.44f
          val hex = Path().apply {
            for (i in 0 until 6) {
              val angle = Math.toRadians((60 * i - 90).toDouble())
              val px = cx + (r * kotlin.math.cos(angle)).toFloat()
              val py = cy + (r * kotlin.math.sin(angle)).toFloat()
              if (i == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
          }
          drawPath(hex, color = Color.White, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))
          drawCircle(color = Color.White, radius = 2.1.dp.toPx(), center = Offset(cx, cy - 1.3.dp.toPx()))
          drawArc(
            color = Color.White,
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(cx - 3.8.dp.toPx(), cy + 0.6.dp.toPx()),
            size = androidx.compose.ui.geometry.Size(7.6.dp.toPx(), 5.dp.toPx()),
            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round),
          )
        }
      }
    }
    Text(
      text = "NexHR",
      style = AuthType.HeroHeadline.copy(fontSize = 18.5.sp, fontWeight = FontWeight.ExtraBold),
      color = Color.White,
    )
  }
}

/**
 * Full Auth Hero section tailored cleanly per screenshot state with floating illustrations.
 */
@Composable
fun AuthHero(
  illustration: AuthHeroIllustrationKind,
  modifier: Modifier = Modifier,
  minHeight: Dp = 210.dp,
  showBackButton: Boolean = false,
  onBackClick: (() -> Unit)? = null,
  backTestTag: String = "auth_hero_back",
  rightBadgeText: String? = null,
  centerLogoWhenNoBadge: Boolean = showBackButton && rightBadgeText == null,
  headline: String? = null,
  subtitle: String? = null,
  extraContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
  val reducedMotion = rememberPrefersReducedMotion()
  val floatY = rememberFloatingOffsetY(amplitudeDp = 4.5f, durationMs = 3400, reducedMotion = reducedMotion)

  EmeraldHeroSurface(
    modifier = modifier.fillMaxWidth().height(minHeight),
  ) {
    Column(
      modifier = Modifier.fillMaxSize().statusBarsPadding().padding(bottom = 14.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      AuthHeader(
        showBackButton = showBackButton,
        onBackClick = onBackClick,
        backTestTag = backTestTag,
        rightBadgeText = rightBadgeText,
        centerLogoWhenNoBadge = centerLogoWhenNoBadge,
      )

      Box(
        modifier = Modifier.softFloatingTranslation(floatY),
        contentAlignment = Alignment.Center,
      ) {
        when (illustration) {
          AuthHeroIllustrationKind.LOGIN_DASHBOARD -> LoginDashboardHeroIllustration()
          AuthHeroIllustrationKind.FORGOT_SHIELD -> ForgotShieldHeroIllustration()
          AuthHeroIllustrationKind.RESET_PADLOCK -> ResetPadlockHeroIllustration()
          AuthHeroIllustrationKind.INVITATION_COLLAB -> InvitationCollabHeroIllustration()
          AuthHeroIllustrationKind.ACTIVATION_PROFILE -> ActivationProfileHeroIllustration()
          AuthHeroIllustrationKind.ORG_WORKSPACE -> OrgWorkspaceHeroIllustration()
        }
      }

      if (!headline.isNullOrBlank() || !subtitle.isNullOrBlank()) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          if (!headline.isNullOrBlank()) {
            Text(
              text = headline,
              style = AuthType.HeroHeadline,
              color = Color.White,
              textAlign = TextAlign.Center,
            )
          }
          if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = subtitle,
              style = AuthType.HeroSubtitle,
              color = Color.White.copy(alpha = 0.88f),
              textAlign = TextAlign.Center,
            )
          }
        }
      } else if (extraContent != null) {
        extraContent()
      } else {
        Spacer(modifier = Modifier.height(4.dp))
      }
    }
  }
}

@Composable
private fun LoginDashboardHeroIllustration() {
  Box(
    modifier = Modifier.width(236.dp).height(106.dp),
    contentAlignment = Alignment.Center,
  ) {
    // Glass chart container with top accent bar + 4 growing vertical bars (exact WA0000 composition)
    Surface(
      shape = RoundedCornerShape(16.dp),
      color = Color.White.copy(alpha = 0.14f),
      border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
      modifier = Modifier.width(126.dp).height(94.dp),
    ) {
      Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Box(
          modifier =
            Modifier
              .fillMaxWidth(0.55f)
              .height(5.dp)
              .clip(CircleShape)
              .background(AuthPalette.Mint.copy(alpha = 0.65f)),
        )
        Row(
          modifier = Modifier.fillMaxWidth().height(52.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.Bottom,
        ) {
          val barHeights = listOf(22.dp, 36.dp, 28.dp, 48.dp)
          val barColors =
            listOf(
              AuthPalette.Mint.copy(alpha = 0.45f),
              Color(0xFF34D399).copy(alpha = 0.85f),
              AuthPalette.Mint.copy(alpha = 0.80f),
              Color.White.copy(alpha = 0.94f),
            )
          barHeights.forEachIndexed { idx, h ->
            Box(
              modifier =
                Modifier
                  .weight(1f)
                  .height(h)
                  .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                  .background(barColors[idx]),
            )
          }
        }
      }
    }

    // Left floating user badge card
    Surface(
      shape = RoundedCornerShape(11.dp),
      color = Color.White,
      shadowElevation = 6.dp,
      modifier = Modifier.align(Alignment.TopStart).offset(x = 6.dp, y = 14.dp).width(84.dp).height(36.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
      ) {
        Box(
          modifier = Modifier.size(20.dp).clip(CircleShape).background(AuthPalette.LightEmerald),
          contentAlignment = Alignment.Center,
        ) {
          Icon(Icons.Outlined.Person, contentDescription = null, tint = AuthPalette.EmeraldPrimary, modifier = Modifier.size(13.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Box(modifier = Modifier.width(34.dp).height(4.dp).clip(CircleShape).background(AuthPalette.EmeraldDark))
          Box(modifier = Modifier.width(24.dp).height(3.dp).clip(CircleShape).background(AuthPalette.Border))
        }
      }
    }

    // Right floating check badge card
    Surface(
      shape = RoundedCornerShape(11.dp),
      color = Color.White,
      shadowElevation = 6.dp,
      modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-6).dp, y = (-14).dp).width(84.dp).height(36.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
      ) {
        Box(
          modifier = Modifier.size(19.dp).clip(CircleShape).background(AuthPalette.LightEmerald),
          contentAlignment = Alignment.Center,
        ) {
          Icon(Icons.Rounded.Check, contentDescription = null, tint = AuthPalette.EmeraldPrimary, modifier = Modifier.size(13.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Box(modifier = Modifier.width(34.dp).height(4.dp).clip(CircleShape).background(AuthPalette.EmeraldDark))
          Box(modifier = Modifier.width(24.dp).height(3.dp).clip(CircleShape).background(AuthPalette.Border))
        }
      }
    }
  }
}

@Composable
private fun ForgotShieldHeroIllustration() {
  Box(
    modifier = Modifier.size(width = 112.dp, height = 100.dp),
    contentAlignment = Alignment.Center,
  ) {
    // Shield vector matching WA0001
    Canvas(modifier = Modifier.size(72.dp)) {
      val w = size.width
      val h = size.height
      val shieldPath = Path().apply {
        moveTo(w * 0.5f, h * 0.05f)
        lineTo(w * 0.90f, h * 0.21f)
        lineTo(w * 0.90f, h * 0.50f)
        cubicTo(w * 0.90f, h * 0.75f, w * 0.68f, h * 0.89f, w * 0.5f, h * 0.96f)
        cubicTo(w * 0.32f, h * 0.89f, w * 0.10f, h * 0.75f, w * 0.10f, h * 0.50f)
        lineTo(w * 0.10f, h * 0.21f)
        close()
      }
      drawPath(shieldPath, color = Color.White)
      drawCircle(color = AuthPalette.LightEmerald, radius = w * 0.27f, center = Offset(w * 0.5f, h * 0.48f))
      drawCircle(color = AuthPalette.EmeraldPrimary, radius = w * 0.11f, center = Offset(w * 0.5f, h * 0.45f))
      drawRoundRect(
        color = AuthPalette.EmeraldPrimary,
        topLeft = Offset(w * 0.46f, h * 0.49f),
        size = androidx.compose.ui.geometry.Size(w * 0.08f, h * 0.14f),
        cornerRadius = CornerRadius(6f, 6f),
      )
      drawCircle(color = AuthPalette.Mint, radius = w * 0.036f, center = Offset(w * 0.5f, h * 0.44f))
    }
    // Small top-right mint envelope badge with dark chevron (exact WA0001 detail)
    Surface(
      shape = RoundedCornerShape(7.dp),
      color = AuthPalette.Mint,
      border = BorderStroke(1.5.dp, AuthPalette.EmeraldPrimary.copy(alpha = 0.35f)),
      shadowElevation = 4.dp,
      modifier = Modifier.align(Alignment.TopEnd).offset(x = (-10).dp, y = 12.dp).size(width = 30.dp, height = 22.dp),
    ) {
      Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 6.dp)) {
        val chevron = Path().apply {
          moveTo(0f, size.height * 0.15f)
          lineTo(size.width * 0.5f, size.height * 0.85f)
          lineTo(size.width, size.height * 0.15f)
        }
        drawPath(
          path = chevron,
          color = AuthPalette.EmeraldDark,
          style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round),
        )
      }
    }
  }
}

@Composable
private fun ResetPadlockHeroIllustration() {
  Box(modifier = Modifier.size(width = 148.dp, height = 92.dp), contentAlignment = Alignment.Center) {
    Surface(
      shape = RoundedCornerShape(18.dp),
      color = Color.White.copy(alpha = 0.14f),
      border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
      modifier = Modifier.width(122.dp).height(76.dp),
    ) {
      Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
        // Solid white padlock sitting on a dot pill (exact WA0002)
        Canvas(modifier = Modifier.size(width = 58.dp, height = 56.dp)) {
          val cx = size.width * 0.5f
          // Shackle arch
          drawArc(
            color = AuthPalette.Mint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(cx - 12.dp.toPx(), 4.dp.toPx()),
            size = androidx.compose.ui.geometry.Size(24.dp.toPx(), 24.dp.toPx()),
            style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round),
          )
          // White padlock body
          drawRoundRect(
            color = Color.White,
            topLeft = Offset(cx - 16.dp.toPx(), 16.dp.toPx()),
            size = androidx.compose.ui.geometry.Size(32.dp.toPx(), 26.dp.toPx()),
            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
          )
          // Keyhole
          drawCircle(color = AuthPalette.EmeraldPrimary, radius = 3.2.dp.toPx(), center = Offset(cx, 26.5.dp.toPx()))
          drawRoundRect(
            color = AuthPalette.EmeraldPrimary,
            topLeft = Offset(cx - 1.6.dp.toPx(), 28.dp.toPx()),
            size = androidx.compose.ui.geometry.Size(3.2.dp.toPx(), 6.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
          )
        }
        // 5-dot white pill overlapping lower edge
        Surface(
          shape = RoundedCornerShape(999.dp),
          color = Color.White,
          shadowElevation = 2.dp,
          modifier = Modifier.align(Alignment.BottomCenter).offset(y = (-12).dp).width(84.dp).height(16.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            repeat(5) {
              Box(modifier = Modifier.size(4.5.dp).clip(CircleShape).background(AuthPalette.EmeraldPrimary))
            }
          }
        }
      }
    }
    Surface(
      shape = CircleShape,
      color = Color(0xFF10B981),
      border = BorderStroke(1.5.dp, Color.White),
      modifier = Modifier.align(Alignment.TopEnd).offset(x = (-6).dp, y = 2.dp).size(22.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
      }
    }
  }
}

@Composable
private fun InvitationCollabHeroIllustration() {
  Box(modifier = Modifier.width(172.dp).height(88.dp), contentAlignment = Alignment.Center) {
    Surface(
      shape = RoundedCornerShape(18.dp),
      color = Color.White.copy(alpha = 0.14f),
      border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
      modifier = Modifier.width(152.dp).height(74.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        // Left Mint silhouette
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Box(modifier = Modifier.size(18.dp).clip(CircleShape).background(AuthPalette.Mint))
          Spacer(modifier = Modifier.height(3.dp))
          Box(
            modifier =
              Modifier
                .width(30.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                .background(AuthPalette.Mint),
          )
        }
        // Right White silhouette
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Box(modifier = Modifier.size(18.dp).clip(CircleShape).background(Color.White))
          Spacer(modifier = Modifier.height(3.dp))
          Box(
            modifier =
              Modifier
                .width(30.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                .background(Color.White),
          )
        }
      }
    }
    // Center overlapping verified user badge
    Surface(
      shape = CircleShape,
      color = Color.White,
      shadowElevation = 4.dp,
      modifier = Modifier.align(Alignment.TopCenter).offset(y = (-2).dp).size(34.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Person, contentDescription = null, tint = AuthPalette.EmeraldDeep, modifier = Modifier.size(19.dp))
      }
    }
    Surface(
      shape = CircleShape,
      color = Color(0xFF10B981),
      border = BorderStroke(1.5.dp, Color.White),
      modifier = Modifier.align(Alignment.TopCenter).offset(x = 13.dp, y = (-3).dp).size(15.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(10.dp))
      }
    }
  }
}

@Composable
private fun ActivationProfileHeroIllustration() {
  Box(modifier = Modifier.width(134.dp).height(76.dp), contentAlignment = Alignment.Center) {
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = Color.White,
      shadowElevation = 6.dp,
      modifier = Modifier.width(108.dp).height(64.dp),
    ) {
      Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(
            modifier = Modifier.size(26.dp).clip(CircleShape).background(AuthPalette.LightEmerald),
            contentAlignment = Alignment.Center,
          ) {
            Icon(Icons.Outlined.Person, contentDescription = null, tint = AuthPalette.EmeraldPrimary, modifier = Modifier.size(16.dp))
          }
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(modifier = Modifier.width(42.dp).height(4.dp).clip(CircleShape).background(AuthPalette.EmeraldDark))
            Box(modifier = Modifier.width(28.dp).height(3.dp).clip(CircleShape).background(AuthPalette.Border))
          }
        }
        Box(modifier = Modifier.fillMaxWidth(0.7f).height(4.dp).clip(CircleShape).background(AuthPalette.EmeraldPrimary))
      }
    }
    Surface(
      shape = CircleShape,
      color = Color(0xFF34D399),
      border = BorderStroke(1.5.dp, AuthPalette.EmeraldDeep),
      modifier = Modifier.align(Alignment.TopEnd).offset(x = (-2).dp, y = (-2).dp).size(22.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Check, contentDescription = null, tint = AuthPalette.EmeraldDark, modifier = Modifier.size(13.dp))
      }
    }
  }
}

@Composable
private fun OrgWorkspaceHeroIllustration() {
  Box(modifier = Modifier.width(164.dp).height(86.dp), contentAlignment = Alignment.Center) {
    Surface(
      shape = RoundedCornerShape(18.dp),
      color = Color.White.copy(alpha = 0.14f),
      border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
      modifier = Modifier.width(142.dp).height(72.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = Color.White.copy(alpha = 0.92f),
          modifier = Modifier.size(36.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Apartment, contentDescription = null, tint = AuthPalette.EmeraldPrimary, modifier = Modifier.size(20.dp))
          }
        }
        Box(modifier = Modifier.width(16.dp).height(2.dp).background(AuthPalette.Mint))
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = AuthPalette.Mint,
          modifier = Modifier.size(36.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Apartment, contentDescription = null, tint = AuthPalette.EmeraldDark, modifier = Modifier.size(20.dp))
          }
        }
      }
    }
    Surface(
      shape = CircleShape,
      color = Color(0xFF10B981),
      border = BorderStroke(1.5.dp, Color.White),
      modifier = Modifier.align(Alignment.TopEnd).offset(x = (-4).dp, y = 2.dp).size(20.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
      }
    }
  }
}

/**
 * Flush White Bottom Sheet with large 38.dp top rounded corners and subtle centered drag handle.
 */
@Composable
fun AuthBottomSheet(
  modifier: Modifier = Modifier,
  showHandle: Boolean = true,
  content: @Composable ColumnScope.() -> Unit,
) {
  val shape = RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp)
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = shape,
    color = AuthPalette.White,
    shadowElevation = 0.dp,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
      if (showHandle) {
        Box(
          modifier =
            Modifier
              .align(Alignment.CenterHorizontally)
              .width(40.dp)
              .height(4.dp)
              .clip(CircleShape)
              .background(AuthPalette.SheetHandle),
        )
        Spacer(modifier = Modifier.height(18.dp))
      }
      content()
    }
  }
}
