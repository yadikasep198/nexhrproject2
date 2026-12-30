package com.example.feature.auth.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.auth.InvitationLifecycleStatus
import com.example.core.auth.InvitationPreviewModel
import com.example.core.auth.TenantMembershipRecord

enum class PasswordStrengthTier(
  val label: String,
  val progress: Float,
  val color: Color,
) {
  EMPTY("Belum diisi", 0f, AuthPalette.Border),
  WEAK("Weak", 0.25f, AuthPalette.ErrorAccent),
  FAIR("Fair", 0.50f, AuthPalette.Amber),
  GOOD("Good", 0.75f, AuthPalette.Teal),
  STRONG("Strong", 1.0f, AuthPalette.EmeraldPrimary),
}

@Immutable
data class PasswordPolicyEvaluation(
  val hasMinLength: Boolean,
  val hasUppercase: Boolean,
  val hasLowercase: Boolean,
  val hasDigit: Boolean,
  val hasSpecialChar: Boolean,
  val strengthTier: PasswordStrengthTier,
) {
  val allCriteriaMet: Boolean
    get() = hasMinLength && hasUppercase && hasLowercase && hasDigit && hasSpecialChar
}

fun evaluatePasswordPolicy(password: String): PasswordPolicyEvaluation {
  if (password.isEmpty()) {
    return PasswordPolicyEvaluation(
      hasMinLength = false,
      hasUppercase = false,
      hasLowercase = false,
      hasDigit = false,
      hasSpecialChar = false,
      strengthTier = PasswordStrengthTier.EMPTY,
    )
  }
  val minLen = password.length >= 8
  val upper = password.any { it.isUpperCase() }
  val lower = password.any { it.isLowerCase() }
  val digit = password.any { it.isDigit() }
  val special = password.any { !it.isLetterOrDigit() }
  val score = listOf(minLen, upper, lower, digit, special).count { it }
  val tier =
    when {
      score <= 2 || password.length < 6 -> PasswordStrengthTier.WEAK
      score == 3 -> PasswordStrengthTier.FAIR
      score == 4 -> PasswordStrengthTier.GOOD
      else -> PasswordStrengthTier.STRONG
    }
  return PasswordPolicyEvaluation(
    hasMinLength = minLen,
    hasUppercase = upper,
    hasLowercase = lower,
    hasDigit = digit,
    hasSpecialChar = special,
    strengthTier = tier,
  )
}

@Composable
fun PasswordStrength(
  evaluation: PasswordPolicyEvaluation,
  modifier: Modifier = Modifier,
) {
  val reducedMotion = rememberPrefersReducedMotion()
  val animatedProgress by animateFloatAsState(
    targetValue = evaluation.strengthTier.progress,
    animationSpec = tween(if (reducedMotion) 0 else 260, easing = AuthMotionSpec.NaturalEasing),
    label = "pw_strength_prog",
  )
  val barColor by animateColorAsState(
    targetValue = evaluation.strengthTier.color,
    animationSpec = tween(if (reducedMotion) 0 else 240),
    label = "pw_strength_color",
  )
  val labelColor by animateColorAsState(
    targetValue =
      if (evaluation.strengthTier == PasswordStrengthTier.EMPTY) AuthPalette.TextMuted
      else evaluation.strengthTier.color,
    animationSpec = tween(if (reducedMotion) 0 else 240),
    label = "pw_strength_label_color",
  )

  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "Kekuatan Password",
        style = AuthType.BodySmall.copy(fontWeight = FontWeight.Medium),
        color = AuthPalette.TextSecondary,
      )
      Text(
        text = evaluation.strengthTier.label,
        style = AuthType.BodySmall.copy(fontWeight = FontWeight.SemiBold),
        color = labelColor,
        modifier = Modifier.testTag("auth_pw_strength_label"),
      )
    }

    Box(
      modifier =
        Modifier
          .fillMaxWidth()
          .height(4.dp)
          .clip(CircleShape)
          .background(AuthPalette.Border.copy(alpha = 0.7f)),
    ) {
      if (animatedProgress > 0f) {
        Box(
          modifier =
            Modifier
              .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
              .height(4.dp)
              .clip(CircleShape)
              .background(barColor),
        )
      }
    }
  }
}

@Composable
fun PasswordRequirements(
  evaluation: PasswordPolicyEvaluation,
  modifier: Modifier = Modifier,
) {
  val rules =
    listOf(
      "Minimal 8 karakter" to evaluation.hasMinLength,
      "Mengandung huruf besar (A-Z)" to evaluation.hasUppercase,
      "Mengandung huruf kecil (a-z)" to evaluation.hasLowercase,
      "Mengandung angka (0-9)" to evaluation.hasDigit,
      "Mengandung karakter khusus (!@#\$%^&* dll.)" to evaluation.hasSpecialChar,
    )

  Surface(
    shape = RoundedCornerShape(16.dp),
    color = AuthPalette.InputBackground,
    border = BorderStroke(1.dp, AuthPalette.Border.copy(alpha = 0.8f)),
    modifier = modifier.fillMaxWidth().testTag("auth_pw_requirements_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
      Text(
        text = "Persyaratan Keamanan Password:",
        style = AuthType.FieldLabel.copy(fontSize = 12.5.sp),
        color = AuthPalette.TextPrimary,
      )
      rules.forEachIndexed { idx, (label, met) ->
        PasswordRequirementRow(
          label = label,
          met = met,
          testTag = "auth_pw_req_$idx",
        )
      }
    }
  }
}

@Composable
private fun PasswordRequirementRow(
  label: String,
  met: Boolean,
  testTag: String,
) {
  val reducedMotion = rememberPrefersReducedMotion()
  val circleColor by animateColorAsState(
    targetValue = if (met) AuthPalette.EmeraldPrimary else AuthPalette.Border,
    animationSpec = tween(if (reducedMotion) 0 else 200),
    label = "req_circle",
  )
  val textColor by animateColorAsState(
    targetValue = if (met) AuthPalette.EmeraldDeep else AuthPalette.TextSecondary,
    animationSpec = tween(if (reducedMotion) 0 else 200),
    label = "req_text",
  )
  val checkScale by animateFloatAsState(
    targetValue = if (met) 1f else 0f,
    animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
    label = "req_scale",
  )

  Row(
    modifier = Modifier.fillMaxWidth().testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Box(
      modifier = Modifier.size(16.dp).clip(CircleShape).background(circleColor),
      contentAlignment = Alignment.Center,
    ) {
      if (met) {
        Icon(
          imageVector = Icons.Rounded.Check,
          contentDescription = "Terpenuhi",
          tint = Color.White,
          modifier =
            Modifier
              .size(11.dp)
              .graphicsLayer {
                scaleX = checkScale
                scaleY = checkScale
              },
        )
      }
    }
    Text(
      text = label,
      style = AuthType.BodySmall.copy(fontWeight = if (met) FontWeight.SemiBold else FontWeight.Normal),
      color = textColor,
    )
  }
}

@Composable
fun InvitationCard(
  invitation: InvitationPreviewModel,
  modifier: Modifier = Modifier,
) {
  val (badgeText, badgeBg, badgeBorder, badgeTextColor, badgeIcon) =
    when (invitation.status) {
      InvitationLifecycleStatus.PENDING ->
        InvitationBadgeSpec("Menunggu", AuthPalette.PendingBg, AuthPalette.PendingBorder, AuthPalette.PendingText, Icons.Outlined.AccessTime)
      InvitationLifecycleStatus.EXPIRED ->
        InvitationBadgeSpec("Kedaluwarsa", AuthPalette.ErrorBg, AuthPalette.ErrorBorder, AuthPalette.ErrorText, null)
      InvitationLifecycleStatus.ACCEPTED ->
        InvitationBadgeSpec("Sudah Diterima", AuthPalette.LightEmerald, AuthPalette.LightEmeraldBorder, AuthPalette.EmeraldPrimary, Icons.Outlined.CheckCircle)
      InvitationLifecycleStatus.REVOKED ->
        InvitationBadgeSpec("Dibatalkan", AuthPalette.ErrorBg, AuthPalette.ErrorBorder, AuthPalette.ErrorText, Icons.Outlined.Cancel)
      InvitationLifecycleStatus.DECLINED ->
        InvitationBadgeSpec("Ditolak", Color(0xFFF1F5F9), AuthPalette.Border, AuthPalette.TextSecondary, Icons.Outlined.Cancel)
    }

  Surface(
    shape = RoundedCornerShape(18.dp),
    color = AuthPalette.InputBackground,
    border = BorderStroke(1.dp, AuthPalette.Border),
    modifier = modifier.fillMaxWidth().testTag("auth_invitation_card"),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = AuthPalette.EmeraldDeep,
          modifier = Modifier.size(44.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text(
              text = invitation.companyInitials,
              style = AuthType.FieldLabel.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
              color = Color.White,
            )
          }
        }

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = invitation.companyName,
            style = AuthType.FieldLabel.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
            color = AuthPalette.TextPrimary,
          )
          Text(
            text = invitation.recipientEmail,
            style = AuthType.BodySmall,
            color = AuthPalette.TextSecondary,
          )
        }

        Surface(
          shape = RoundedCornerShape(999.dp),
          color = badgeBg,
          border = BorderStroke(1.dp, badgeBorder),
          modifier = Modifier.testTag("auth_invitation_status_badge"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            if (badgeIcon != null) {
              Icon(badgeIcon, contentDescription = null, tint = badgeTextColor, modifier = Modifier.size(13.dp))
            }
            Text(
              text = badgeText,
              style = AuthType.BodySmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
              color = badgeTextColor,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(14.dp))
      Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(AuthPalette.Border.copy(alpha = 0.7f)))
      Spacer(modifier = Modifier.height(14.dp))

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("ROLE / POSISI", style = AuthType.MicroUpper, color = AuthPalette.TextMuted)
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.WorkOutline, contentDescription = null, tint = AuthPalette.EmeraldPrimary, modifier = Modifier.size(15.dp))
            Text(
              text = invitation.roleDisplayName,
              style = AuthType.BodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
              color = AuthPalette.EmeraldPrimary,
            )
          }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("TANGGAL UNDANGAN", style = AuthType.MicroUpper, color = AuthPalette.TextMuted)
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.CalendarToday, contentDescription = null, tint = AuthPalette.TextSecondary, modifier = Modifier.size(14.dp))
            Text(
              text = invitation.invitedDateLabel,
              style = AuthType.BodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
              color = AuthPalette.TextPrimary,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(12.dp))
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("DIUNDANG OLEH", style = AuthType.MicroUpper, color = AuthPalette.TextMuted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Icon(Icons.Outlined.PeopleOutline, contentDescription = null, tint = AuthPalette.TextSecondary, modifier = Modifier.size(15.dp))
          Text(
            text = "${invitation.invitedByName} · ${invitation.invitedByDepartment}",
            style = AuthType.BodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
            color = AuthPalette.TextPrimary,
          )
        }
      }
    }
  }
}

private data class InvitationBadgeSpec(
  val text: String,
  val bg: Color,
  val border: Color,
  val textColor: Color,
  val icon: androidx.compose.ui.graphics.vector.ImageVector?,
)

@Composable
fun OrganizationCard(
  membership: TenantMembershipRecord,
  selected: Boolean,
  lastUsedLabel: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
) {
  val reducedMotion = rememberPrefersReducedMotion()
  val borderColor by animateColorAsState(
    targetValue = if (selected) AuthPalette.EmeraldPrimary else AuthPalette.Border,
    animationSpec = tween(if (reducedMotion) 0 else 200),
    label = "org_border",
  )
  val cardBg by animateColorAsState(
    targetValue = if (selected) AuthPalette.LightEmerald else AuthPalette.White,
    animationSpec = tween(if (reducedMotion) 0 else 200),
    label = "org_bg",
  )
  val cardScale by animateFloatAsState(
    targetValue = if (selected) 1.01f else 1f,
    animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
    label = "org_scale",
  )
  val initials =
    membership.tenantName
      .trim()
      .split(Regex("\\s+"))
      .filter { it.isNotBlank() }
      .take(2)
      .joinToString("") { it.first().uppercaseChar().toString() }
      .ifBlank { "NX" }

  Surface(
    onClick = onClick,
    enabled = enabled,
    shape = RoundedCornerShape(18.dp),
    color = cardBg,
    border = BorderStroke(if (selected) 1.6.dp else 1.dp, borderColor),
    modifier =
      modifier
        .fillMaxWidth()
        .graphicsLayer {
          scaleX = cardScale
          scaleY = cardScale
        }
        .testTag("auth_select_tenant_${membership.tenantId}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = AuthPalette.EmeraldDeep,
        modifier = Modifier.size(44.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Text(
            text = initials,
            style = AuthType.FieldLabel.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
            color = Color.White,
          )
        }
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = membership.tenantName,
          style = AuthType.FieldLabel.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
          color = AuthPalette.TextPrimary,
        )
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = AuthPalette.LightEmerald,
            border = BorderStroke(1.dp, AuthPalette.LightEmeraldBorder),
          ) {
            Text(
              text = membership.role.displayName,
              style = AuthType.BodySmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
              color = AuthPalette.EmeraldDeep,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
          }
          Text(
            text = "• ${membership.lifecycleState.label}",
            style = AuthType.BodySmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
            color = AuthPalette.EmeraldPrimary,
          )
        }
        Text(
          text = lastUsedLabel,
          style = AuthType.BodySmall.copy(fontSize = 11.5.sp),
          color = AuthPalette.TextMuted,
        )
      }

      Box(
        modifier =
          Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(if (selected) AuthPalette.EmeraldPrimary else Color(0xFFF1F5F9)),
        contentAlignment = Alignment.Center,
      ) {
        if (selected) {
          Icon(Icons.Rounded.Check, contentDescription = "Dipilih", tint = Color.White, modifier = Modifier.size(14.dp))
        }
      }
    }
  }
}
