package com.example.feature.auth.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun AuthInput(
  label: String,
  value: String,
  onValueChange: (String) -> Unit,
  placeholder: String,
  leadingIcon: ImageVector,
  modifier: Modifier = Modifier,
  testTag: String = "",
  enabled: Boolean = true,
  isValid: Boolean = false,
  errorMessage: String? = null,
  keyboardType: KeyboardType = KeyboardType.Text,
  imeAction: ImeAction = ImeAction.Next,
  onImeAction: (() -> Unit)? = null,
  trailingContent: (@Composable () -> Unit)? = null,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()
  val reducedMotion = rememberPrefersReducedMotion()
  val shakeX = rememberShakeTranslationX(errorMessage)

  val borderColor by animateColorAsState(
    targetValue =
      when {
        !errorMessage.isNullOrBlank() -> AuthPalette.ErrorAccent
        isFocused -> AuthPalette.EmeraldPrimary
        else -> AuthPalette.Border
      },
    animationSpec = tween(if (reducedMotion) 0 else AuthMotionSpec.FOCUS_BORDER_MS),
    label = "auth_input_border",
  )
  val borderWidth by animateDpAsState(
    targetValue = if (isFocused || !errorMessage.isNullOrBlank()) 1.5.dp else 1.dp,
    animationSpec = tween(if (reducedMotion) 0 else AuthMotionSpec.FOCUS_BORDER_MS),
    label = "auth_input_border_w",
  )
  val iconTint by animateColorAsState(
    targetValue =
      when {
        !errorMessage.isNullOrBlank() -> AuthPalette.ErrorAccent
        isFocused -> AuthPalette.EmeraldPrimary
        else -> AuthPalette.TextMuted
      },
    animationSpec = tween(if (reducedMotion) 0 else AuthMotionSpec.FOCUS_BORDER_MS),
    label = "auth_input_icon",
  )

  Column(
    modifier = modifier.fillMaxWidth().graphicsLayer { translationX = shakeX },
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(
      text = label,
      style = AuthType.FieldLabel,
      color = AuthPalette.TextPrimary,
    )

    Surface(
      shape = RoundedCornerShape(14.dp),
      color = if (enabled) AuthPalette.InputBackground else Color(0xFFF1F5F9),
      border = BorderStroke(borderWidth, borderColor),
      modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = if (trailingContent != null) 4.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = leadingIcon,
          contentDescription = null,
          tint = iconTint,
          modifier = Modifier.size(19.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f).padding(vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
          if (value.isEmpty()) {
            Text(
              text = placeholder,
              style = AuthType.InputText,
              color = AuthPalette.TextMuted,
            )
          }
          BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = AuthType.InputText.copy(color = AuthPalette.TextPrimary),
            cursorBrush = SolidColor(AuthPalette.EmeraldPrimary),
            interactionSource = interactionSource,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            keyboardActions =
              KeyboardActions(
                onDone = { onImeAction?.invoke() },
                onNext = { onImeAction?.invoke() },
              ),
            modifier =
              Modifier
                .fillMaxWidth()
                .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier),
          )
        }
        if (trailingContent != null) {
          trailingContent()
        } else if (isValid && errorMessage.isNullOrBlank()) {
          Spacer(modifier = Modifier.width(6.dp))
          Icon(
            imageVector = Icons.Outlined.CheckCircle,
            contentDescription = "Valid",
            tint = AuthPalette.EmeraldPrimary,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }

    if (!errorMessage.isNullOrBlank()) {
      Text(
        text = errorMessage,
        style = AuthType.BodySmall,
        color = AuthPalette.ErrorText,
      )
    }
  }
}

@Composable
fun AuthPasswordInput(
  label: String,
  value: String,
  onValueChange: (String) -> Unit,
  placeholder: String,
  passwordVisible: Boolean,
  onTogglePasswordVisibility: () -> Unit,
  modifier: Modifier = Modifier,
  testTag: String = "",
  toggleTestTag: String = "auth_toggle_password",
  enabled: Boolean = true,
  isValid: Boolean = false,
  errorMessage: String? = null,
  imeAction: ImeAction = ImeAction.Done,
  onImeAction: (() -> Unit)? = null,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()
  val reducedMotion = rememberPrefersReducedMotion()
  val shakeX = rememberShakeTranslationX(errorMessage)

  val borderColor by animateColorAsState(
    targetValue =
      when {
        !errorMessage.isNullOrBlank() -> AuthPalette.ErrorAccent
        isFocused -> AuthPalette.EmeraldPrimary
        else -> AuthPalette.Border
      },
    animationSpec = tween(if (reducedMotion) 0 else AuthMotionSpec.FOCUS_BORDER_MS),
    label = "auth_pw_border",
  )
  val borderWidth by animateDpAsState(
    targetValue = if (isFocused || !errorMessage.isNullOrBlank()) 1.5.dp else 1.dp,
    animationSpec = tween(if (reducedMotion) 0 else AuthMotionSpec.FOCUS_BORDER_MS),
    label = "auth_pw_border_w",
  )
  val iconTint by animateColorAsState(
    targetValue =
      when {
        !errorMessage.isNullOrBlank() -> AuthPalette.ErrorAccent
        isFocused -> AuthPalette.EmeraldPrimary
        else -> AuthPalette.TextMuted
      },
    animationSpec = tween(if (reducedMotion) 0 else AuthMotionSpec.FOCUS_BORDER_MS),
    label = "auth_pw_icon",
  )

  Column(
    modifier = modifier.fillMaxWidth().graphicsLayer { translationX = shakeX },
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(
      text = label,
      style = AuthType.FieldLabel,
      color = AuthPalette.TextPrimary,
    )

    Surface(
      shape = RoundedCornerShape(14.dp),
      color = if (enabled) AuthPalette.InputBackground else Color(0xFFF1F5F9),
      border = BorderStroke(borderWidth, borderColor),
      modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.Outlined.Lock,
          contentDescription = null,
          tint = iconTint,
          modifier = Modifier.size(19.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f).padding(vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
          if (value.isEmpty()) {
            Text(
              text = placeholder,
              style = AuthType.InputText,
              color = AuthPalette.TextMuted,
            )
          }
          BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = AuthType.InputText.copy(color = AuthPalette.TextPrimary),
            cursorBrush = SolidColor(AuthPalette.EmeraldPrimary),
            interactionSource = interactionSource,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
            keyboardActions =
              KeyboardActions(
                onDone = { onImeAction?.invoke() },
                onNext = { onImeAction?.invoke() },
              ),
            modifier =
              Modifier
                .fillMaxWidth()
                .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier),
          )
        }
        if (isValid && errorMessage.isNullOrBlank()) {
          Icon(
            imageVector = Icons.Outlined.CheckCircle,
            contentDescription = "Kata sandi cocok",
            tint = AuthPalette.EmeraldPrimary,
            modifier = Modifier.size(17.dp),
          )
        }
        IconButton(
          onClick = onTogglePasswordVisibility,
          enabled = enabled,
          modifier = if (toggleTestTag.isNotBlank()) Modifier.testTag(toggleTestTag) else Modifier,
        ) {
          Icon(
            imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            contentDescription = if (passwordVisible) "Sembunyikan kata sandi" else "Tampilkan kata sandi",
            tint = if (isFocused) AuthPalette.EmeraldPrimary else AuthPalette.TextMuted,
            modifier = Modifier.size(19.dp),
          )
        }
      }
    }

    if (!errorMessage.isNullOrBlank()) {
      Text(
        text = errorMessage,
        style = AuthType.BodySmall,
        color = AuthPalette.ErrorText,
      )
    }
  }
}

@Composable
fun PrimaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  testTag: String = "",
  enabled: Boolean = true,
  isLoading: Boolean = false,
  trailingIcon: ImageVector? = Icons.AutoMirrored.Rounded.ArrowForward,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isPressed by interactionSource.collectIsPressedAsState()
  val isHovered by interactionSource.collectIsHoveredAsState()
  val reducedMotion = rememberPrefersReducedMotion()

  val pressScale by animateFloatAsState(
    targetValue = if (isPressed && enabled && !isLoading) 0.98f else 1f,
    animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
    label = "btn_scale",
  )
  val containerColor by animateColorAsState(
    targetValue =
      when {
        !enabled && !isLoading -> AuthPalette.DisabledEmerald
        isHovered -> AuthPalette.EmeraldDeep
        else -> AuthPalette.EmeraldPrimary
      },
    animationSpec = tween(if (reducedMotion) 0 else 160),
    label = "btn_bg",
  )

  Button(
    onClick = onClick,
    enabled = enabled && !isLoading,
    interactionSource = interactionSource,
    shape = RoundedCornerShape(999.dp),
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    colors =
      ButtonDefaults.buttonColors(
        containerColor = containerColor,
        contentColor = Color.White,
        disabledContainerColor = if (isLoading) AuthPalette.EmeraldPrimary else AuthPalette.DisabledEmerald,
        disabledContentColor = AuthPalette.DisabledButtonText,
      ),
    elevation =
      ButtonDefaults.buttonElevation(
        defaultElevation = if (enabled) 4.dp else 0.dp,
        pressedElevation = 1.dp,
        disabledElevation = 0.dp,
      ),
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 52.dp)
        .graphicsLayer {
          scaleX = pressScale
          scaleY = pressScale
        }
        .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier),
  ) {
    if (isLoading) {
      CircularProgressIndicator(
        color = Color.White,
        strokeWidth = 2.2.dp,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(10.dp))
    }
    Text(text = text, style = AuthType.ButtonText)
    if (!isLoading && trailingIcon != null) {
      Spacer(modifier = Modifier.width(8.dp))
      Icon(
        imageVector = trailingIcon,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

@Composable
fun SecondaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  testTag: String = "",
  enabled: Boolean = true,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isPressed by interactionSource.collectIsPressedAsState()
  val pressScale by animateFloatAsState(
    targetValue = if (isPressed && enabled) 0.98f else 1f,
    animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
    label = "sec_btn_scale",
  )

  OutlinedButton(
    onClick = onClick,
    enabled = enabled,
    interactionSource = interactionSource,
    shape = RoundedCornerShape(999.dp),
    border = BorderStroke(1.dp, if (enabled) AuthPalette.Border else Color(0xFFF1F5F9)),
    colors =
      ButtonDefaults.outlinedButtonColors(
        containerColor = Color.White,
        contentColor = AuthPalette.TextPrimary,
        disabledContainerColor = Color(0xFFFAFAFA),
        disabledContentColor = AuthPalette.TextMuted,
      ),
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 52.dp)
        .graphicsLayer {
          scaleX = pressScale
          scaleY = pressScale
        }
        .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier),
  ) {
    Text(text = text, style = AuthType.ButtonText.copy(fontWeight = FontWeight.SemiBold))
  }
}

@Composable
fun AuthInlineBanner(
  message: String,
  isError: Boolean,
  modifier: Modifier = Modifier,
  testTag: String = "",
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = if (isError) AuthPalette.ErrorBg else AuthPalette.LightEmerald,
    border = BorderStroke(1.dp, if (isError) AuthPalette.ErrorBorder else AuthPalette.LightEmeraldBorder),
    modifier =
      modifier
        .fillMaxWidth()
        .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.Top,
    ) {
      Icon(
        imageVector = if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.Info,
        contentDescription = null,
        tint = if (isError) AuthPalette.ErrorText else AuthPalette.EmeraldPrimary,
        modifier = Modifier.size(18.dp).padding(top = 1.dp),
      )
      Text(
        text = message,
        style = AuthType.BodySmall.copy(fontWeight = FontWeight.Medium),
        color = if (isError) AuthPalette.ErrorText else AuthPalette.EmeraldDark,
      )
    }
  }
}

/**
 * Animated white circular checkmark hero badge for Workspace Ready screen.
 */
@Composable
fun SuccessIndicator(
  modifier: Modifier = Modifier,
  size: Dp = 78.dp,
) {
  val reducedMotion = rememberPrefersReducedMotion()
  val scale = remember { Animatable(if (reducedMotion) 1f else 0.55f) }
  val checkProgress = remember { Animatable(if (reducedMotion) 1f else 0f) }

  LaunchedEffect(reducedMotion) {
    if (!reducedMotion) {
      scale.animateTo(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow),
      )
      checkProgress.animateTo(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 360, easing = AuthMotionSpec.NaturalEasing),
      )
    }
  }

  Box(
    modifier =
      modifier
        .size(size + 16.dp)
        .graphicsLayer {
          scaleX = scale.value
          scaleY = scale.value
        },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier =
        Modifier
          .size(size + 14.dp)
          .clip(CircleShape)
          .background(Color.White.copy(alpha = 0.14f)),
    )
    Surface(
      shape = CircleShape,
      color = Color.White,
      shadowElevation = 10.dp,
      modifier = Modifier.size(size),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size * 0.44f)) {
          val w = this.size.width
          val h = this.size.height
          val p1 = Offset(w * 0.16f, h * 0.52f)
          val p2 = Offset(w * 0.42f, h * 0.78f)
          val p3 = Offset(w * 0.86f, h * 0.24f)
          val prog = checkProgress.value
          val path = Path().apply {
            moveTo(p1.x, p1.y)
            if (prog <= 0.45f) {
              val t = prog / 0.45f
              lineTo(p1.x + (p2.x - p1.x) * t, p1.y + (p2.y - p1.y) * t)
            } else {
              lineTo(p2.x, p2.y)
              val t = ((prog - 0.45f) / 0.55f).coerceIn(0f, 1f)
              lineTo(p2.x + (p3.x - p2.x) * t, p2.y + (p3.y - p2.y) * t)
            }
          }
          drawPath(
            path = path,
            color = AuthPalette.EmeraldPrimary,
            style = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
          )
        }
      }
    }
  }
}
