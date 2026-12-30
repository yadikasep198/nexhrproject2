package com.example.feature.auth.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.auth.ActivationProfilePreviewModel
import com.example.core.auth.InvitationLifecycleStatus
import com.example.core.auth.InvitationPreviewModel
import com.example.core.auth.UnifiedAuthSession
import com.example.feature.auth.presentation.components.AuthBottomSheet
import com.example.feature.auth.presentation.components.AuthHero
import com.example.feature.auth.presentation.components.AuthHeroIllustrationKind
import com.example.feature.auth.presentation.components.AuthInlineBanner
import com.example.feature.auth.presentation.components.AuthInput
import com.example.feature.auth.presentation.components.AuthPalette
import com.example.feature.auth.presentation.components.AuthPasswordInput
import com.example.feature.auth.presentation.components.AuthStaggeredReveal
import com.example.feature.auth.presentation.components.AuthType
import com.example.feature.auth.presentation.components.EmeraldHeroSurface
import com.example.feature.auth.presentation.components.InvitationCard
import com.example.feature.auth.presentation.components.NexHRBrandLogoMark
import com.example.feature.auth.presentation.components.PasswordRequirements
import com.example.feature.auth.presentation.components.PasswordStrength
import com.example.feature.auth.presentation.components.PrimaryButton
import com.example.feature.auth.presentation.components.SecondaryButton
import com.example.feature.auth.presentation.components.SuccessIndicator
import com.example.feature.auth.presentation.components.evaluatePasswordPolicy

/**
 * Type-safe state model representing the 7 exact NexHR Authentication Experience states.
 */
sealed interface AuthFlowRoute {
  data object Login : AuthFlowRoute
  data object ForgotPassword : AuthFlowRoute
  data class ResetPassword(val token: String? = null) : AuthFlowRoute
  data class InvitationAcceptance(val token: String? = null) : AuthFlowRoute
  data class AccountActivation(val token: String? = null) : AuthFlowRoute
  data object OrganizationSelection : AuthFlowRoute
  data object WorkspaceReady : AuthFlowRoute
}

/**
 * State 02 — Forgot Password (exact WA0001 layout).
 */
@Composable
fun NexForgotPasswordScreen(
  isLoading: Boolean,
  feedbackMessage: String?,
  isErrorFeedback: Boolean,
  onSubmitRecovery: (email: String) -> Unit,
  onBackToLogin: () -> Unit,
  modifier: Modifier = Modifier,
  initialEmail: String = "",
) {
  BackHandler(enabled = !isLoading, onBack = onBackToLogin)

  var email by rememberSaveable { mutableStateOf(initialEmail) }
  var localEmailError by rememberSaveable { mutableStateOf<String?>(null) }

  val isValidEmail = remember(email) {
    val clean = email.trim()
    clean.contains("@") && clean.substringAfter("@").contains(".")
  }

  val submit = {
    val clean = email.trim()
    if (!clean.contains("@") || !clean.substringAfter("@").contains(".")) {
      localEmailError = "Masukkan alamat email perusahaan yang valid."
    } else {
      localEmailError = null
      onSubmitRecovery(clean)
    }
  }

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(AuthPalette.White)
        .navigationBarsPadding()
        .imePadding()
        .testTag("auth_forgot_screen"),
  ) {
    val heroHeight = (maxHeight * 0.36f).coerceIn(220.dp, 310.dp)
    Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(modifier = Modifier.fillMaxWidth().background(AuthPalette.HeroBottom)) {
        Column(modifier = Modifier.fillMaxWidth()) {
          AuthHero(
            illustration = AuthHeroIllustrationKind.FORGOT_SHIELD,
            minHeight = heroHeight,
            showBackButton = true,
            onBackClick = onBackToLogin,
            backTestTag = "auth_forgot_header_back",
            centerLogoWhenNoBadge = true,
          )
          AuthBottomSheet(
            modifier = Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally),
          ) {
            AuthStaggeredReveal(delayMillis = 30) {
              Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                  text = "Lupa Password?",
                  style = AuthType.SheetHeading,
                  color = AuthPalette.TextPrimary,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                  text = "Jangan khawatir, kami akan membantu Anda mendapatkan kembali akses akun.",
                  style = AuthType.SheetSubtitle,
                  color = AuthPalette.TextSecondary,
                )
              }
            }

            if (!feedbackMessage.isNullOrBlank()) {
              Spacer(modifier = Modifier.height(16.dp))
              AuthInlineBanner(
                message = feedbackMessage,
                isError = isErrorFeedback,
                testTag = "auth_forgot_banner",
              )
            }

            Spacer(modifier = Modifier.height(20.dp))

            AuthInput(
              label = "Email Perusahaan",
              value = email,
              onValueChange = {
                email = it
                localEmailError = null
              },
              placeholder = "nama@perusahaan.co.id",
              leadingIcon = Icons.Outlined.Email,
              testTag = "auth_forgot_email",
              enabled = !isLoading,
              isValid = isValidEmail,
              errorMessage = localEmailError,
              keyboardType = KeyboardType.Email,
              imeAction = ImeAction.Done,
              onImeAction = submit,
            )

            Spacer(modifier = Modifier.height(22.dp))

            PrimaryButton(
              text = if (isLoading) "Mengirim Instruksi..." else "Kirim Instruksi",
              onClick = submit,
              testTag = "auth_forgot_submit",
              enabled = !isLoading,
              isLoading = isLoading,
            )

            Spacer(modifier = Modifier.height(24.dp))

            Box(
              modifier = Modifier.fillMaxWidth(),
              contentAlignment = Alignment.Center,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier =
                  Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = !isLoading, role = Role.Button, onClick = onBackToLogin)
                    .padding(horizontal = 16.dp)
                    .testTag("auth_forgot_back"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                  contentDescription = null,
                  tint = AuthPalette.TextSecondary,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = "Kembali ke Login",
                  style = AuthType.FieldLabel.copy(fontSize = 13.5.sp),
                  color = AuthPalette.TextSecondary,
                )
              }
            }
            Spacer(modifier = Modifier.height(8.dp))
          }
        }
      }
    }
  }
}

/**
 * State 03 — Reset Password (exact WA0002 layout).
 */
@Composable
fun NexResetPasswordScreen(
  token: String?,
  isLoading: Boolean,
  feedbackMessage: String?,
  isErrorFeedback: Boolean,
  onSavePassword: (rawToken: String, newPassword: String) -> Unit,
  onBackToLogin: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = !isLoading, onBack = onBackToLogin)

  var tokenInput by rememberSaveable(token) { mutableStateOf(token.orEmpty()) }
  var newPassword by rememberSaveable { mutableStateOf("") }
  var confirmPassword by rememberSaveable { mutableStateOf("") }
  var showNewPw by rememberSaveable { mutableStateOf(false) }
  var showConfirmPw by rememberSaveable { mutableStateOf(false) }

  val evaluation = remember(newPassword) { evaluatePasswordPolicy(newPassword) }
  val passwordsMatch = confirmPassword.isNotEmpty() && confirmPassword == newPassword
  val mismatchError =
    if (confirmPassword.isNotEmpty() && !passwordsMatch) "Konfirmasi password tidak cocok." else null
  val canSubmit = evaluation.allCriteriaMet && passwordsMatch && !isLoading

  val handleSubmit = {
    if (canSubmit) {
      onSavePassword(tokenInput.trim(), newPassword)
    }
  }

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(AuthPalette.White)
        .navigationBarsPadding()
        .imePadding()
        .testTag("auth_reset_screen"),
  ) {
    val heroHeight = (maxHeight * 0.25f).coerceIn(170.dp, 220.dp)
    Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(modifier = Modifier.fillMaxWidth().background(AuthPalette.HeroBottom)) {
        Column(modifier = Modifier.fillMaxWidth()) {
          AuthHero(
            illustration = AuthHeroIllustrationKind.RESET_PADLOCK,
            minHeight = heroHeight,
            showBackButton = true,
            onBackClick = onBackToLogin,
            backTestTag = "auth_reset_back",
            centerLogoWhenNoBadge = true,
          )
          AuthBottomSheet(
            modifier = Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally),
          ) {
            Text(
              text = "Buat Password Baru",
              style = AuthType.SheetHeading.copy(fontSize = 23.sp),
              color = AuthPalette.TextPrimary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              text = "Buat password yang kuat untuk melindungi akun NexHR Anda.",
              style = AuthType.SheetSubtitle,
              color = AuthPalette.TextSecondary,
            )

            if (!feedbackMessage.isNullOrBlank()) {
              Spacer(modifier = Modifier.height(12.dp))
              AuthInlineBanner(
                message = feedbackMessage,
                isError = isErrorFeedback,
                testTag = "auth_reset_banner",
              )
            }

            if (token.isNullOrBlank()) {
              Spacer(modifier = Modifier.height(14.dp))
              AuthInput(
                label = "Token Pemulihan",
                value = tokenInput,
                onValueChange = { tokenInput = it },
                placeholder = "Tempel token pemulihan dari email",
                leadingIcon = Icons.Outlined.Key,
                testTag = "auth_reset_token_input",
                enabled = !isLoading,
              )
            }

            Spacer(modifier = Modifier.height(16.dp))

            AuthPasswordInput(
              label = "Password Baru",
              value = newPassword,
              onValueChange = { newPassword = it },
              placeholder = "Minimal 8 karakter kuat",
              passwordVisible = showNewPw,
              onTogglePasswordVisibility = { showNewPw = !showNewPw },
              testTag = "auth_reset_new_pw",
              toggleTestTag = "auth_reset_toggle_new_pw",
              enabled = !isLoading,
              isValid = evaluation.allCriteriaMet,
              imeAction = ImeAction.Next,
            )

            Spacer(modifier = Modifier.height(12.dp))

            PasswordStrength(evaluation = evaluation)

            Spacer(modifier = Modifier.height(14.dp))

            AuthPasswordInput(
              label = "Konfirmasi Password",
              value = confirmPassword,
              onValueChange = { confirmPassword = it },
              placeholder = "Ulangi password baru",
              passwordVisible = showConfirmPw,
              onTogglePasswordVisibility = { showConfirmPw = !showConfirmPw },
              testTag = "auth_reset_confirm_pw",
              toggleTestTag = "auth_reset_toggle_confirm_pw",
              enabled = !isLoading,
              isValid = passwordsMatch && evaluation.allCriteriaMet,
              errorMessage = mismatchError,
              imeAction = ImeAction.Done,
              onImeAction = handleSubmit,
            )

            Spacer(modifier = Modifier.height(14.dp))

            PasswordRequirements(evaluation = evaluation)

            Spacer(modifier = Modifier.height(20.dp))

            PrimaryButton(
              text = if (isLoading) "Menyimpan..." else "Simpan Password",
              onClick = handleSubmit,
              testTag = "auth_reset_submit",
              enabled = canSubmit,
              isLoading = isLoading,
              trailingIcon = Icons.Outlined.Shield,
            )

            Spacer(modifier = Modifier.height(16.dp))
          }
        }
      }
    }
  }
}

/**
 * State 04A & 04B — Invitation Acceptance (exact WA0003 Pending + WA0004 Expired + Accepted/Revoked/Declined).
 */
@Composable
fun NexInvitationAcceptanceScreen(
  initialToken: String?,
  invitationPreview: InvitationPreviewModel?,
  isLoading: Boolean,
  feedbackMessage: String?,
  isErrorFeedback: Boolean,
  onLookupToken: (rawToken: String) -> Unit,
  onAcceptInvitation: (invitation: InvitationPreviewModel) -> Unit,
  onDeclineInvitation: (invitation: InvitationPreviewModel) -> Unit,
  onBackToLogin: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = !isLoading, onBack = onBackToLogin)

  var tokenDraft by rememberSaveable(initialToken) { mutableStateOf(initialToken.orEmpty()) }
  val isPending = invitationPreview?.status == InvitationLifecycleStatus.PENDING
  val isExpired = invitationPreview?.status == InvitationLifecycleStatus.EXPIRED

  val resolvedBanner =
    when {
      isExpired ->
        invitationPreview.errorMessage
          ?: "Token undangan telah kedaluwarsa. Hubungi HR Admin untuk kirim ulang."
      invitationPreview?.status == InvitationLifecycleStatus.REVOKED ->
        invitationPreview.errorMessage
          ?: "Undangan ini telah dibatalkan oleh administrator perusahaan."
      invitationPreview?.status == InvitationLifecycleStatus.ACCEPTED ->
        "Undangan sudah pernah diterima. Silakan masuk atau lanjutkan aktivasi akun."
      invitationPreview?.status == InvitationLifecycleStatus.DECLINED ->
        "Anda telah menolak undangan ini."
      !feedbackMessage.isNullOrBlank() -> feedbackMessage
      else -> null
    }
  val bannerIsError =
    isExpired ||
      invitationPreview?.status == InvitationLifecycleStatus.REVOKED ||
      (isErrorFeedback && invitationPreview?.status != InvitationLifecycleStatus.ACCEPTED)

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(AuthPalette.White)
        .navigationBarsPadding()
        .imePadding()
        .testTag("auth_invitation_screen"),
  ) {
    val heroHeight = (maxHeight * 0.30f).coerceIn(200.dp, 260.dp)
    Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(modifier = Modifier.fillMaxWidth().background(AuthPalette.HeroBottom)) {
        Column(modifier = Modifier.fillMaxWidth()) {
          AuthHero(
            illustration = AuthHeroIllustrationKind.INVITATION_COLLAB,
            minHeight = heroHeight,
            showBackButton = false,
            rightBadgeText = "Undangan Resmi",
            centerLogoWhenNoBadge = false,
          )
          AuthBottomSheet(
            modifier = Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally),
          ) {
            Text(
              text = "Anda Diundang Bergabung!",
              style = AuthType.SheetHeading.copy(fontSize = 23.sp),
              color = AuthPalette.TextPrimary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              text = "Mulai perjalanan kerja Anda bersama perusahaan.",
              style = AuthType.SheetSubtitle,
              color = AuthPalette.TextSecondary,
            )

            Spacer(modifier = Modifier.height(18.dp))

            if (invitationPreview != null) {
              InvitationCard(invitation = invitationPreview)
            } else {
              AuthInput(
                label = "Token Undangan",
                value = tokenDraft,
                onValueChange = { tokenDraft = it },
                placeholder = "Tempel token undangan resmi dari email HR",
                leadingIcon = Icons.Outlined.Key,
                testTag = "auth_invitation_token_input",
                enabled = !isLoading,
                imeAction = ImeAction.Done,
                onImeAction = { if (tokenDraft.isNotBlank()) onLookupToken(tokenDraft.trim()) },
              )
              Spacer(modifier = Modifier.height(12.dp))
              SecondaryButton(
                text = "Periksa Token Undangan",
                onClick = { onLookupToken(tokenDraft.trim()) },
                enabled = !isLoading && tokenDraft.isNotBlank(),
                testTag = "auth_invitation_lookup_btn",
              )
            }

            if (!resolvedBanner.isNullOrBlank()) {
              Spacer(modifier = Modifier.height(14.dp))
              AuthInlineBanner(
                message = resolvedBanner,
                isError = bannerIsError,
                testTag = "auth_invitation_banner",
              )
            }

            Spacer(modifier = Modifier.height(20.dp))

            PrimaryButton(
              text = if (isLoading) "Memproses..." else "Terima Undangan",
              onClick = { invitationPreview?.let(onAcceptInvitation) },
              testTag = "auth_invitation_accept_btn",
              enabled = isPending && !isLoading,
              isLoading = isLoading,
            )

            Spacer(modifier = Modifier.height(10.dp))

            SecondaryButton(
              text = "Tolak Undangan",
              onClick = { invitationPreview?.let(onDeclineInvitation) },
              testTag = "auth_invitation_decline_btn",
              enabled = isPending && !isLoading,
            )

            Spacer(modifier = Modifier.height(14.dp))

            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier =
                  Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = !isLoading, role = Role.Button, onClick = onBackToLogin)
                    .padding(horizontal = 16.dp)
                    .testTag("auth_invitation_back_login"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                  contentDescription = null,
                  tint = AuthPalette.TextSecondary,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = "Kembali ke Login",
                  style = AuthType.FieldLabel.copy(fontSize = 13.sp),
                  color = AuthPalette.TextSecondary,
                )
              }
            }
            Spacer(modifier = Modifier.height(8.dp))
          }
        }
      }
    }
  }
}

/**
 * State 05 — Account Activation (exact WA0006 layout).
 */
@Composable
fun NexAccountActivationScreen(
  profilePreview: ActivationProfilePreviewModel?,
  isLoading: Boolean,
  feedbackMessage: String?,
  isErrorFeedback: Boolean,
  onActivateAccount: (token: String, email: String, newPassword: String) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = !isLoading, onBack = onBack)

  var newPassword by rememberSaveable { mutableStateOf("") }
  var confirmPassword by rememberSaveable { mutableStateOf("") }
  var showNewPw by rememberSaveable { mutableStateOf(false) }
  var showConfirmPw by rememberSaveable { mutableStateOf(false) }
  var acceptTerms by rememberSaveable { mutableStateOf(false) }
  var acceptPrivacy by rememberSaveable { mutableStateOf(false) }
  var activePolicyDialog by rememberSaveable { mutableStateOf<String?>(null) }

  val evaluation = remember(newPassword) { evaluatePasswordPolicy(newPassword) }
  val passwordsMatch = confirmPassword.isNotEmpty() && confirmPassword == newPassword
  val mismatchError =
    if (confirmPassword.isNotEmpty() && !passwordsMatch) "Konfirmasi password tidak cocok." else null
  val tokenValid = profilePreview?.isTokenValid == true
  val canActivate =
    tokenValid &&
      evaluation.allCriteriaMet &&
      passwordsMatch &&
      acceptTerms &&
      acceptPrivacy &&
      !isLoading

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(AuthPalette.White)
        .navigationBarsPadding()
        .imePadding()
        .testTag("auth_activation_screen"),
  ) {
    val heroHeight = (maxHeight * 0.21f).coerceIn(150.dp, 190.dp)
    Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(modifier = Modifier.fillMaxWidth().background(AuthPalette.HeroBottom)) {
        Column(modifier = Modifier.fillMaxWidth()) {
          AuthHero(
            illustration = AuthHeroIllustrationKind.ACTIVATION_PROFILE,
            minHeight = heroHeight,
            showBackButton = true,
            onBackClick = onBack,
            backTestTag = "auth_activation_back",
            centerLogoWhenNoBadge = true,
          )
          AuthBottomSheet(
            modifier = Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally),
          ) {
            Text(
              text = "Aktifkan Akun Anda",
              style = AuthType.SheetHeading.copy(fontSize = 23.sp),
              color = AuthPalette.TextPrimary,
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
              text = "Lengkapi pengaturan akun untuk mulai menggunakan NexHR.",
              style = AuthType.SheetSubtitle,
              color = AuthPalette.TextSecondary,
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (profilePreview != null) {
              Surface(
                shape = RoundedCornerShape(16.dp),
                color = AuthPalette.LightEmerald,
                border = BorderStroke(1.dp, AuthPalette.LightEmeraldBorder),
                modifier = Modifier.fillMaxWidth().testTag("auth_activation_emp_card"),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Box(
                    modifier = Modifier.size(44.dp).clip(CircleShape).background(AuthPalette.EmeraldDeep),
                    contentAlignment = Alignment.Center,
                  ) {
                    Text(
                      text = profilePreview.initials,
                      style = AuthType.FieldLabel.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                      color = Color.White,
                    )
                  }
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                      text = profilePreview.fullName,
                      style = AuthType.FieldLabel.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                      color = AuthPalette.TextPrimary,
                    )
                    Text(
                      text = profilePreview.email,
                      style = AuthType.BodySmall,
                      color = AuthPalette.TextSecondary,
                    )
                    Text(
                      text = "${profilePreview.companyName} • ${profilePreview.positionOrRole}",
                      style = AuthType.BodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                      color = AuthPalette.EmeraldPrimary,
                    )
                  }
                }
              }
            } else {
              AuthInlineBanner(
                message = "Data aktivasi tidak ditemukan. Buka tautan aktivasi resmi dari email undangan Anda.",
                isError = true,
                testTag = "auth_activation_missing_banner",
              )
            }

            if (!feedbackMessage.isNullOrBlank()) {
              Spacer(modifier = Modifier.height(12.dp))
              AuthInlineBanner(
                message = feedbackMessage,
                isError = isErrorFeedback,
                testTag = "auth_activation_banner",
              )
            }

            Spacer(modifier = Modifier.height(14.dp))

            AuthPasswordInput(
              label = "Password Baru",
              value = newPassword,
              onValueChange = { newPassword = it },
              placeholder = "Buat password yang kuat",
              passwordVisible = showNewPw,
              onTogglePasswordVisibility = { showNewPw = !showNewPw },
              testTag = "auth_activation_new_pw",
              toggleTestTag = "auth_activation_toggle_new_pw",
              enabled = !isLoading,
              isValid = evaluation.allCriteriaMet,
              imeAction = ImeAction.Next,
            )

            Spacer(modifier = Modifier.height(10.dp))

            PasswordStrength(evaluation = evaluation)

            Spacer(modifier = Modifier.height(12.dp))

            AuthPasswordInput(
              label = "Konfirmasi Password",
              value = confirmPassword,
              onValueChange = { confirmPassword = it },
              placeholder = "Ulangi password baru",
              passwordVisible = showConfirmPw,
              onTogglePasswordVisibility = { showConfirmPw = !showConfirmPw },
              testTag = "auth_activation_confirm_pw",
              toggleTestTag = "auth_activation_toggle_confirm_pw",
              enabled = !isLoading,
              isValid = passwordsMatch && evaluation.allCriteriaMet,
              errorMessage = mismatchError,
              imeAction = ImeAction.Done,
            )

            Spacer(modifier = Modifier.height(12.dp))

            PasswordRequirements(evaluation = evaluation)

            Spacer(modifier = Modifier.height(14.dp))

            ActivationConsentCheckboxRow(
              checked = acceptTerms,
              onCheckedChange = { acceptTerms = it },
              prefix = "Saya menyetujui ",
              linkText = "Syarat & Ketentuan (Terms & Conditions)",
              suffix = " penggunaan platform NexHR.",
              onLinkClick = { activePolicyDialog = "terms" },
              testTag = "auth_activation_terms_cb",
              enabled = !isLoading,
            )

            Spacer(modifier = Modifier.height(6.dp))

            ActivationConsentCheckboxRow(
              checked = acceptPrivacy,
              onCheckedChange = { acceptPrivacy = it },
              prefix = "Saya menyetujui ",
              linkText = "Kebijakan Privasi (Privacy Policy)",
              suffix = " terkait pemrosesan data karyawan.",
              onLinkClick = { activePolicyDialog = "privacy" },
              testTag = "auth_activation_privacy_cb",
              enabled = !isLoading,
            )

            Spacer(modifier = Modifier.height(18.dp))

            PrimaryButton(
              text = if (isLoading) "Mengaktifkan..." else "Aktifkan Akun",
              onClick = {
                profilePreview?.let { onActivateAccount(it.token, it.email, newPassword) }
              },
              testTag = "auth_activation_submit",
              enabled = canActivate,
              isLoading = isLoading,
              trailingIcon = Icons.Outlined.Shield,
            )

            Spacer(modifier = Modifier.height(16.dp))
          }
        }
      }
    }
  }

  if (activePolicyDialog != null) {
    val isTerms = activePolicyDialog == "terms"
    AlertDialog(
      onDismissRequest = { activePolicyDialog = null },
      title = {
        Text(
          text = if (isTerms) "Syarat & Ketentuan" else "Kebijakan Privasi",
          style = AuthType.FieldLabel.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
        )
      },
      text = {
        Text(
          text =
            if (isTerms) {
              "Dengan mengaktifkan akun NexHR, Anda setuju menjaga kerahasiaan kredensial, mematuhi kebijakan keamanan perusahaan, dan menggunakan akses tenant sesuai peran yang diberikan."
            } else {
              "NexHR memproses data identitas, keanggotaan perusahaan, dan kehadiran secara terisolasi per tenant sesuai otorisasi organisasi dan kebijakan perlindungan data."
            },
          style = AuthType.BodySmall.copy(fontSize = 13.sp),
          color = AuthPalette.TextSecondary,
        )
      },
      confirmButton = {
        TextButton(onClick = { activePolicyDialog = null }) {
          Text("Mengerti", color = AuthPalette.EmeraldPrimary, fontWeight = FontWeight.Bold)
        }
      },
    )
  }
}

@Composable
private fun ActivationConsentCheckboxRow(
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  prefix: String,
  linkText: String,
  suffix: String,
  onLinkClick: () -> Unit,
  testTag: String,
  enabled: Boolean,
) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .clip(RoundedCornerShape(10.dp))
        .clickable(enabled = enabled, role = Role.Checkbox, onClick = { onCheckedChange(!checked) })
        .padding(end = 4.dp)
        .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Checkbox(
      checked = checked,
      onCheckedChange = if (enabled) onCheckedChange else null,
      colors =
        CheckboxDefaults.colors(
          checkedColor = AuthPalette.EmeraldPrimary,
          uncheckedColor = AuthPalette.Border,
          checkmarkColor = Color.White,
        ),
    )
    Text(
      text =
        buildAnnotatedString {
          withStyle(SpanStyle(color = AuthPalette.TextSecondary)) { append(prefix) }
          withLink(
            LinkAnnotation.Clickable(
              tag = "policy_link",
              styles = TextLinkStyles(style = SpanStyle(color = AuthPalette.EmeraldPrimary, fontWeight = FontWeight.SemiBold)),
              linkInteractionListener = { if (enabled) onLinkClick() },
            ),
          ) {
            append(linkText)
          }
          withStyle(SpanStyle(color = AuthPalette.TextSecondary)) { append(suffix) }
        },
      style = AuthType.BodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
      modifier = Modifier.weight(1f),
    )
  }
}

/**
 * State 07 — Workspace Ready (exact WA0005 layout: full-screen emerald dotted surface + floating white card).
 */
@Composable
fun NexWorkspaceReadyScreen(
  session: UnifiedAuthSession,
  onEnterWorkspace: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val membership = session.activeMembership
  val companyName = membership?.tenantName ?: "Workspace NexHR"
  val roleName = membership?.role?.displayName ?: "Pengguna Terverifikasi"
  val initials =
    companyName
      .trim()
      .split(Regex("\\s+"))
      .filter { it.isNotBlank() }
      .take(2)
      .joinToString("") { it.first().uppercaseChar().toString() }
      .ifBlank { "NX" }

  EmeraldHeroSurface(
    modifier = modifier.fillMaxSize().testTag("auth_workspace_ready_screen"),
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 24.dp, vertical = 22.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      NexHRBrandLogoMark()

      Spacer(modifier = Modifier.height(26.dp))

      SuccessIndicator(size = 76.dp)

      Spacer(modifier = Modifier.height(24.dp))

      Surface(
        shape = RoundedCornerShape(28.dp),
        color = AuthPalette.White,
        shadowElevation = 14.dp,
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 26.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = AuthPalette.LightEmerald,
            border = BorderStroke(1.dp, AuthPalette.LightEmeraldBorder),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = AuthPalette.EmeraldPrimary,
                modifier = Modifier.size(13.dp),
              )
              Text(
                text = "AKSES SIAP",
                style = AuthType.MicroUpper.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                color = AuthPalette.EmeraldPrimary,
              )
            }
          }

          Spacer(modifier = Modifier.height(14.dp))

          Text(
            text = "Workspace Ready!",
            style = AuthType.SheetHeading.copy(fontSize = 26.sp),
            color = AuthPalette.TextPrimary,
            textAlign = TextAlign.Center,
          )
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = "Selamat datang di lingkungan kerja Anda. Semua sudah siap untuk memulai.",
            style = AuthType.SheetSubtitle.copy(fontSize = 13.5.sp),
            color = AuthPalette.TextSecondary,
            textAlign = TextAlign.Center,
          )

          Spacer(modifier = Modifier.height(20.dp))

          // Verified Organization Summary Card
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = AuthPalette.InputBackground,
            border = BorderStroke(1.dp, AuthPalette.Border),
            modifier = Modifier.fillMaxWidth().testTag("auth_workspace_org_card"),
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
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                  text = companyName,
                  style = AuthType.FieldLabel.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                  color = AuthPalette.TextPrimary,
                )
                Text(
                  text = session.fullName,
                  style = AuthType.BodySmall,
                  color = AuthPalette.TextSecondary,
                )
                Surface(
                  shape = RoundedCornerShape(999.dp),
                  color = AuthPalette.LightEmerald,
                  border = BorderStroke(1.dp, AuthPalette.LightEmeraldBorder),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Check,
                      contentDescription = null,
                      tint = AuthPalette.EmeraldPrimary,
                      modifier = Modifier.size(11.dp),
                    )
                    Text(
                      text = roleName,
                      style = AuthType.BodySmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                      color = AuthPalette.EmeraldPrimary,
                    )
                  }
                }
              }
            }
          }

          Spacer(modifier = Modifier.height(18.dp))

          Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            WorkspaceReadyCheckItem(text = "Authentication berhasil", delayMs = 80, testTag = "auth_ready_check_0")
            WorkspaceReadyCheckItem(text = "Organization terverifikasi", delayMs = 170, testTag = "auth_ready_check_1")
            WorkspaceReadyCheckItem(text = "Workspace berhasil disiapkan", delayMs = 260, testTag = "auth_ready_check_2")
          }

          Spacer(modifier = Modifier.height(22.dp))

          PrimaryButton(
            text = "Masuk ke Workspace",
            onClick = onEnterWorkspace,
            testTag = "auth_workspace_ready_cta",
          )
        }
      }
    }
  }
}

@Composable
private fun WorkspaceReadyCheckItem(
  text: String,
  delayMs: Int,
  testTag: String,
) {
  AuthStaggeredReveal(delayMillis = delayMs) {
    Row(
      modifier = Modifier.fillMaxWidth().testTag(testTag),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Box(
        modifier = Modifier.size(18.dp).clip(CircleShape).background(AuthPalette.LightEmerald),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Rounded.Check,
          contentDescription = "Selesai",
          tint = AuthPalette.EmeraldPrimary,
          modifier = Modifier.size(12.dp),
        )
      }
      Text(
        text = text,
        style = AuthType.BodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
        color = AuthPalette.TextPrimary,
      )
    }
  }
}
