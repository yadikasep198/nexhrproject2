package com.example.feature.auth.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.core.auth.AuthBackendMode
import com.example.core.auth.AuthenticationState
import com.example.core.auth.DevDummyAuthCatalog
import com.example.core.auth.TenantMembershipRecord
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
import com.example.feature.auth.presentation.components.NexHRBrandLogoMark
import com.example.feature.auth.presentation.components.OrganizationCard
import com.example.feature.auth.presentation.components.PrimaryButton
import com.example.feature.auth.presentation.components.SecondaryButton

/**
 * Branded Emerald Splash / Session Restoration Gate shown while `AuthenticationState.Initializing`.
 */
@Composable
fun NexAuthSplashScreen(modifier: Modifier = Modifier) {
  EmeraldHeroSurface(
    modifier = modifier.fillMaxSize().testTag("auth_splash_screen"),
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      modifier =
        Modifier
          .fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .padding(24.dp),
    ) {
      NexHRBrandLogoMark()
      Spacer(modifier = Modifier.height(14.dp))
      Text(
        text = "Manage People. Empower Growth.",
        style = AuthType.HeroSubtitle,
        color = Color.White.copy(alpha = 0.88f),
        textAlign = TextAlign.Center,
      )
      Spacer(modifier = Modifier.height(26.dp))
      CircularProgressIndicator(
        color = Color.White,
        strokeWidth = 2.6.dp,
        modifier = Modifier.size(30.dp),
      )
      Spacer(modifier = Modifier.height(12.dp))
      Text(
        text = "Memeriksa sesi autentikasi Anda...",
        style = AuthType.BodySmall,
        color = Color.White.copy(alpha = 0.80f),
        textAlign = TextAlign.Center,
      )
    }
  }
}

/**
 * State 01 — Exact Production Login Screen (WA0000 reference fidelity).
 * - Zero social login buttons, zero hardcoded credentials, zero bypass toggles.
 * - Clean emerald hero (~42%) + white rounded bottom sheet (`38.dp` top corners).
 */
@Composable
fun NexLoginScreen(
  uiState: UnifiedAuthUiState,
  onSignIn: (email: String, password: String) -> Unit,
  onRememberSessionChange: (Boolean) -> Unit,
  onRequestRecovery: (email: String) -> Unit,
  onOpenOnboardingPortal: () -> Unit,
  onOpenForgotPassword: ((email: String) -> Unit)? = null,
  onOpenInvitationAcceptance: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  var email by rememberSaveable { mutableStateOf("") }
  var password by rememberSaveable { mutableStateOf("") }
  var showPassword by rememberSaveable { mutableStateOf(false) }
  var localValidationError by rememberSaveable { mutableStateOf<String?>(null) }
  var showHelpDialog by rememberSaveable { mutableStateOf(false) }
  var showDevDummyAccounts by rememberSaveable { mutableStateOf(false) }

  val isDevDummyMode = BuildConfig.DEBUG && uiState.backendMode == AuthBackendMode.TEST_HARNESS
  val authState = uiState.authState
  val isAuthenticating = authState is AuthenticationState.Authenticating || uiState.isLoading

  val bannerMessage =
    localValidationError
      ?: when (authState) {
        is AuthenticationState.SessionExpired -> authState.reason
        is AuthenticationState.AuthorizationFailed -> authState.message
        is AuthenticationState.Unauthenticated -> authState.message
        else -> uiState.statusBannerMessage
      }

  val isErrorState =
    localValidationError != null ||
      authState is AuthenticationState.SessionExpired ||
      authState is AuthenticationState.AuthorizationFailed ||
      (uiState.isErrorBanner && uiState.statusBannerMessage != null)

  val triggerLogin = {
    val cleanEmail = email.trim()
    when {
      cleanEmail.isBlank() || !cleanEmail.contains("@") ->
        localValidationError = "Masukkan alamat email perusahaan yang valid."
      password.isBlank() ->
        localValidationError = "Kata sandi wajib diisi."
      else -> {
        localValidationError = null
        onSignIn(cleanEmail, password)
      }
    }
  }

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(AuthPalette.White)
        .navigationBarsPadding()
        .imePadding()
        .testTag("auth_login_screen"),
  ) {
    val heroHeight = (maxHeight * 0.42f).coerceIn(260.dp, 360.dp)
    Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(modifier = Modifier.fillMaxWidth().background(AuthPalette.HeroBottom)) {
        Column(modifier = Modifier.fillMaxWidth()) {
          AuthHero(
            illustration = AuthHeroIllustrationKind.LOGIN_DASHBOARD,
            minHeight = heroHeight,
            showBackButton = false,
            rightBadgeText = "ENTERPRISE",
            centerLogoWhenNoBadge = false,
            headline = "Manage People. Empower Growth.",
            subtitle = "Satu platform untuk mengelola dan mengembangkan\nSDM perusahaan Anda.",
          )

          AuthBottomSheet(
            modifier = Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally),
          ) {
            AuthStaggeredReveal(delayMillis = 20) {
              Column {
                Text(
                  text = "Selamat Datang",
                  style = AuthType.SheetHeading,
                  color = AuthPalette.TextPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                  text = "Masuk ke akun NexHR Anda.",
                  style = AuthType.SheetSubtitle,
                  color = AuthPalette.TextSecondary,
                )
              }
            }

            if (!bannerMessage.isNullOrBlank()) {
              Spacer(modifier = Modifier.height(14.dp))
              AuthInlineBanner(
                message = bannerMessage,
                isError = isErrorState,
                testTag = "auth_login_banner",
              )
            }

            Spacer(modifier = Modifier.height(18.dp))

            AuthInput(
              label = "Email atau Username",
              value = email,
              onValueChange = {
                email = it
                localValidationError = null
              },
              placeholder = "nama@perusahaan.co.id",
              leadingIcon = Icons.Outlined.Email,
              testTag = "auth_login_email",
              enabled = !isAuthenticating,
              keyboardType = KeyboardType.Email,
              imeAction = ImeAction.Next,
            )

            Spacer(modifier = Modifier.height(14.dp))

            AuthPasswordInput(
              label = "Password",
              value = password,
              onValueChange = {
                password = it
                localValidationError = null
              },
              placeholder = "Masukkan password Anda",
              passwordVisible = showPassword,
              onTogglePasswordVisibility = { showPassword = !showPassword },
              testTag = "auth_login_password",
              toggleTestTag = "auth_toggle_password",
              enabled = !isAuthenticating,
              imeAction = ImeAction.Done,
              onImeAction = triggerLogin,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                  Modifier
                    .heightIn(min = 48.dp)
                    .clickable(
                      enabled = !isAuthenticating,
                      role = Role.Checkbox,
                      onClick = { onRememberSessionChange(!uiState.rememberSession) },
                    )
                    .padding(end = 8.dp)
                    .testTag("auth_remember_session"),
              ) {
                Checkbox(
                  checked = uiState.rememberSession,
                  onCheckedChange = if (isAuthenticating) null else onRememberSessionChange,
                  colors =
                    CheckboxDefaults.colors(
                      checkedColor = AuthPalette.EmeraldPrimary,
                      uncheckedColor = AuthPalette.Border,
                      checkmarkColor = Color.White,
                    ),
                )
                Text(
                  text = "Ingat saya",
                  style = AuthType.BodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                  color = AuthPalette.TextPrimary,
                )
              }

              Box(
                modifier =
                  Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(
                      enabled = !isAuthenticating,
                      role = Role.Button,
                      onClick = {
                        if (onOpenForgotPassword != null) {
                          onOpenForgotPassword(email.trim())
                        } else {
                          onRequestRecovery(email.trim())
                        }
                      },
                    )
                    .padding(horizontal = 8.dp)
                    .testTag("auth_forgot_password"),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = "Lupa password?",
                  style = AuthType.FieldLabel.copy(fontSize = 13.sp),
                  color = AuthPalette.EmeraldPrimary,
                )
              }
            }

            Spacer(modifier = Modifier.height(14.dp))

            PrimaryButton(
              text = if (isAuthenticating) "Memverifikasi..." else "Masuk",
              onClick = triggerLogin,
              testTag = "auth_login_submit",
              enabled = !isAuthenticating,
              isLoading = isAuthenticating,
            )

            Spacer(modifier = Modifier.height(20.dp))

            Box(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .height(1.dp)
                  .background(AuthPalette.Border.copy(alpha = 0.7f)),
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier =
                  Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button, onClick = { showHelpDialog = true })
                    .padding(horizontal = 6.dp)
                    .testTag("auth_login_help_btn"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.HelpOutline,
                  contentDescription = null,
                  tint = AuthPalette.TextSecondary,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = "Bantuan login",
                  style = AuthType.BodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                  color = AuthPalette.TextSecondary,
                )
              }

              Box(
                modifier =
                  Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(
                      enabled = !isAuthenticating,
                      role = Role.Button,
                      onClick = {
                        if (onOpenInvitationAcceptance != null) {
                          onOpenInvitationAcceptance()
                        } else {
                          onOpenOnboardingPortal()
                        }
                      },
                    )
                    .padding(horizontal = 8.dp)
                    .testTag("auth_login_invite_btn"),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = "Punya undangan?",
                  style = AuthType.FieldLabel.copy(fontSize = 13.sp),
                  color = AuthPalette.EmeraldPrimary,
                )
              }
            }
            Spacer(modifier = Modifier.height(6.dp))
            if (isDevDummyMode) {
              Spacer(modifier = Modifier.height(10.dp))
              DevDummyAuthHelperCard(
                expanded = showDevDummyAccounts,
                onToggleExpanded = { showDevDummyAccounts = !showDevDummyAccounts },
                onSelectAccount = { selectedEmail, selectedPassword ->
                  email = selectedEmail
                  password = selectedPassword
                  localValidationError = null
                },
              )
            }
          }
        }
      }
    }
  }

  if (showHelpDialog) {
    AlertDialog(
      onDismissRequest = { showHelpDialog = false },
      title = {
        Text(
          text = "Bantuan Login NexHR",
          style = AuthType.FieldLabel.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
        )
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "Gunakan email perusahaan yang telah didaftarkan atau diundang oleh HR Admin. Jika Anda belum memiliki akses, buka menu Punya undangan? atau daftarkan perusahaan baru.",
            style = AuthType.BodySmall.copy(fontSize = 13.sp),
            color = AuthPalette.TextSecondary,
          )
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = AuthPalette.InputBackground,
            border = BorderStroke(1.dp, AuthPalette.Border),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
              Text(
                text = "Status Gateway Autentikasi",
                style = AuthType.MicroUpper,
                color = AuthPalette.TextMuted,
              )
              Text(
                text =
                  when {
                    uiState.isLiveSupabaseConfigured -> "Supabase Auth Live"
                    isDevDummyMode -> "Dummy Supabase Auth (Mode Development)"
                    else -> "Belum Konfigurasi (Live Credentials Kosong)"
                  },
                style = AuthType.BodySmall.copy(fontWeight = FontWeight.Bold),
                color =
                  if (uiState.isLiveSupabaseConfigured || isDevDummyMode) AuthPalette.EmeraldPrimary
                  else AuthPalette.PendingText,
              )
              Text(
                text =
                  if (isDevDummyMode) "Mode Development Aktif • Gunakan akun uji per role"
                  else uiState.goTrueContract.readiness.label,
                style = AuthType.BodySmall.copy(fontSize = 11.5.sp),
                color = AuthPalette.TextSecondary,
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(
          onClick = {
            showHelpDialog = false
            onOpenOnboardingPortal()
          },
          modifier = Modifier.testTag("auth_open_onboarding"),
        ) {
          Text("Daftar Perusahaan", color = AuthPalette.EmeraldPrimary, fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(onClick = { showHelpDialog = false }) {
          Text("Tutup", color = AuthPalette.TextSecondary)
        }
      },
    )
  }
}

/**
 * State 06 — Organization Selection (Multi-Tenant Workspace Picker).
 * Consistent emerald hero + white rounded sheet + selectable OrganizationCards.
 */
@Composable
fun NexTenantSelectionGateScreen(
  memberships: List<TenantMembershipRecord>,
  onSelectTenant: (String) -> Unit,
  onLogout: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val usableMemberships = memberships.filter { it.isUsable }
  var selectedTenantId by rememberSaveable(usableMemberships) {
    mutableStateOf(usableMemberships.firstOrNull()?.tenantId.orEmpty())
  }

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(AuthPalette.White)
        .navigationBarsPadding()
        .testTag("auth_tenant_select_screen"),
  ) {
    val heroHeight = (maxHeight * 0.27f).coerceIn(180.dp, 235.dp)
    Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(modifier = Modifier.fillMaxWidth().background(AuthPalette.HeroBottom)) {
        Column(modifier = Modifier.fillMaxWidth()) {
          AuthHero(
            illustration = AuthHeroIllustrationKind.ORG_WORKSPACE,
            minHeight = heroHeight,
            showBackButton = false,
            rightBadgeText = "MULTI-TENANT",
            centerLogoWhenNoBadge = false,
          )
          AuthBottomSheet(
            modifier = Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally),
          ) {
            Text(
              text = "Pilih Perusahaan",
              style = AuthType.SheetHeading.copy(fontSize = 23.sp),
              color = AuthPalette.TextPrimary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              text = "Pilih workspace perusahaan aktif yang ingin Anda akses.",
              style = AuthType.SheetSubtitle,
              color = AuthPalette.TextSecondary,
            )

            Spacer(modifier = Modifier.height(18.dp))

            if (usableMemberships.isEmpty()) {
              AuthInlineBanner(
                message = "Tidak ada keanggotaan perusahaan aktif yang tersedia untuk akun ini.",
                isError = true,
              )
            } else {
              Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                usableMemberships.forEach { membership ->
                  OrganizationCard(
                    membership = membership,
                    selected = selectedTenantId == membership.tenantId,
                    lastUsedLabel = "Terakhir diakses • Sesi terverifikasi",
                    onClick = { selectedTenantId = membership.tenantId },
                  )
                }
              }
            }

            Spacer(modifier = Modifier.height(22.dp))

            PrimaryButton(
              text = "Lanjutkan ke Workspace",
              onClick = {
                if (selectedTenantId.isNotBlank()) {
                  onSelectTenant(selectedTenantId)
                }
              },
              testTag = "auth_tenant_continue_btn",
              enabled = selectedTenantId.isNotBlank(),
            )

            Spacer(modifier = Modifier.height(10.dp))

            SecondaryButton(
              text = "Keluar dari Akun",
              onClick = onLogout,
              testTag = "auth_tenant_select_logout_btn",
            )
            Spacer(modifier = Modifier.height(12.dp))
          }
        }
      }
    }
  }
}

@Composable
fun NexNetworkErrorGateScreen(
  message: String,
  retryable: Boolean,
  onRetry: () -> Unit,
  onLogout: () -> Unit,
  modifier: Modifier = Modifier,
) {
  AuthGateSheetLayout(
    modifier = modifier,
    testTag = "auth_network_error_screen",
    icon = Icons.Outlined.WifiOff,
    iconTint = AuthPalette.PendingText,
    iconBg = AuthPalette.PendingBg,
    title = "Gangguan Koneksi Jaringan",
    subtitle = "Sesi lokal Anda tetap dijaga dan tidak dihapus.",
    detail = message,
  ) {
    if (retryable) {
      PrimaryButton(
        text = "Coba Hubungkan Ulang",
        onClick = onRetry,
        trailingIcon = Icons.Outlined.Refresh,
        testTag = "auth_network_retry_btn",
      )
      Spacer(modifier = Modifier.height(10.dp))
    }
    SecondaryButton(
      text = "Keluar & Ganti Akun",
      onClick = onLogout,
      testTag = "auth_network_logout_btn",
    )
  }
}

@Composable
fun NexAccountBlockedGateScreen(
  title: String,
  reason: String,
  onLogout: () -> Unit,
  modifier: Modifier = Modifier,
) {
  AuthGateSheetLayout(
    modifier = modifier,
    testTag = "auth_account_blocked_screen",
    icon = Icons.Outlined.Block,
    iconTint = AuthPalette.ErrorText,
    iconBg = AuthPalette.ErrorBg,
    title = title,
    subtitle = "Akses ke workspace perusahaan diblokir oleh kebijakan keamanan server.",
    detail = reason,
  ) {
    Text(
      text = "Hubungi administrator HR atau pemilik perusahaan Anda untuk memulihkan status akun.",
      style = AuthType.BodySmall,
      color = AuthPalette.TextMuted,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth(),
    )
    Spacer(modifier = Modifier.height(14.dp))
    PrimaryButton(
      text = "Keluar ke Layar Masuk",
      onClick = onLogout,
      trailingIcon = Icons.AutoMirrored.Rounded.Logout,
      testTag = "auth_blocked_logout_btn",
    )
  }
}

@Composable
fun NexOnboardingMembershipGateScreen(
  email: String,
  message: String,
  onOpenOnboardingPortal: () -> Unit,
  onLogout: () -> Unit,
  modifier: Modifier = Modifier,
) {
  AuthGateSheetLayout(
    modifier = modifier,
    testTag = "auth_no_tenant_screen",
    icon = Icons.Outlined.Business,
    iconTint = AuthPalette.EmeraldPrimary,
    iconBg = AuthPalette.LightEmerald,
    title = "Belum Terhubung ke Perusahaan",
    subtitle = email.ifBlank { "Akun Terautentikasi" },
    detail = message,
  ) {
    PrimaryButton(
      text = "Terima Undangan / Daftarkan Perusahaan",
      onClick = onOpenOnboardingPortal,
      testTag = "auth_no_tenant_open_onboarding_btn",
    )
    Spacer(modifier = Modifier.height(10.dp))
    SecondaryButton(
      text = "Keluar dari Akun",
      onClick = onLogout,
      testTag = "auth_no_tenant_logout_btn",
    )
  }
}

@Composable
fun NexEmailVerificationGateScreen(
  email: String,
  readinessLabel: String,
  message: String,
  onLogout: () -> Unit,
  modifier: Modifier = Modifier,
) {
  AuthGateSheetLayout(
    modifier = modifier,
    testTag = "auth_email_verify_screen",
    icon = Icons.Outlined.MarkEmailUnread,
    iconTint = AuthPalette.PendingText,
    iconBg = AuthPalette.PendingBg,
    title = "Verifikasi Email Diperlukan",
    subtitle = email,
    detail = "$message\n\nStatus Gateway Email: $readinessLabel",
  ) {
    PrimaryButton(
      text = "Kembali ke Layar Masuk",
      onClick = onLogout,
      trailingIcon = Icons.AutoMirrored.Rounded.Logout,
      testTag = "auth_verify_logout_btn",
    )
  }
}

@Composable
fun NexAccessDeniedScreen(
  title: String,
  reason: String,
  canReturnToAuthorizedHome: Boolean,
  onReturnAuthorizedHome: () -> Unit,
  onLogout: () -> Unit,
  modifier: Modifier = Modifier,
) {
  AuthGateSheetLayout(
    modifier = modifier,
    testTag = "auth_access_denied_screen",
    icon = Icons.Outlined.Block,
    iconTint = AuthPalette.ErrorText,
    iconBg = AuthPalette.ErrorBg,
    title = title,
    subtitle = "Akses rute dilindungi ditolak oleh Guard Keamanan NexHR.",
    detail = reason,
  ) {
    if (canReturnToAuthorizedHome) {
      PrimaryButton(
        text = "Kembali ke Dashboard Saya",
        onClick = onReturnAuthorizedHome,
        testTag = "auth_denied_return_home_btn",
      )
      Spacer(modifier = Modifier.height(10.dp))
    }
    SecondaryButton(
      text = "Keluar dari Akun",
      onClick = onLogout,
      testTag = "auth_denied_logout_btn",
    )
  }
}

@Composable
private fun AuthGateSheetLayout(
  testTag: String,
  icon: ImageVector,
  iconTint: Color,
  iconBg: Color,
  title: String,
  subtitle: String,
  detail: String,
  modifier: Modifier = Modifier,
  actions: @Composable () -> Unit,
) {
  EmeraldHeroSurface(
    modifier = modifier.fillMaxSize().testTag(testTag),
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 24.dp, vertical = 28.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      NexHRBrandLogoMark()
      Spacer(modifier = Modifier.height(26.dp))
      Surface(
        shape = RoundedCornerShape(28.dp),
        color = AuthPalette.White,
        shadowElevation = 12.dp,
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Box(
            modifier = Modifier.size(60.dp).clip(CircleShape).background(iconBg),
            contentAlignment = Alignment.Center,
          ) {
            Icon(imageVector = icon, contentDescription = title, tint = iconTint, modifier = Modifier.size(30.dp))
          }
          Spacer(modifier = Modifier.height(14.dp))
          Text(
            text = title,
            style = AuthType.SheetHeading.copy(fontSize = 21.sp),
            color = AuthPalette.TextPrimary,
            textAlign = TextAlign.Center,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = subtitle,
            style = AuthType.BodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
            color = AuthPalette.TextSecondary,
            textAlign = TextAlign.Center,
          )
          Spacer(modifier = Modifier.height(12.dp))
          AuthInlineBanner(
            message = detail,
            isError = iconTint == AuthPalette.ErrorText,
          )
          Spacer(modifier = Modifier.height(20.dp))
          actions()
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DevDummyAuthHelperCard(
  expanded: Boolean,
  onToggleExpanded: () -> Unit,
  onSelectAccount: (email: String, password: String) -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = AuthPalette.LightEmerald.copy(alpha = 0.55f),
    border = BorderStroke(1.dp, AuthPalette.EmeraldPrimary.copy(alpha = 0.25f)),
    modifier = Modifier.fillMaxWidth().testTag("dev_dummy_auth_card"),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier =
          Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onToggleExpanded)
            .padding(horizontal = 4.dp)
            .testTag("dev_dummy_auth_toggle"),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = Icons.Outlined.Key,
            contentDescription = null,
            tint = AuthPalette.EmeraldPrimary,
            modifier = Modifier.size(16.dp),
          )
          Column {
            Text(
              text = "Mode Dev • Akun Dummy Supabase",
              style = AuthType.FieldLabel.copy(fontSize = 12.5.sp),
              color = AuthPalette.TextPrimary,
            )
            Text(
              text = "Ketuk untuk isi otomatis email & password uji per role",
              style = AuthType.BodySmall.copy(fontSize = 11.sp),
              color = AuthPalette.TextSecondary,
            )
          }
        }
        Icon(
          imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
          contentDescription = if (expanded) "Tutup daftar akun dummy" else "Buka daftar akun dummy",
          tint = AuthPalette.EmeraldPrimary,
          modifier = Modifier.size(20.dp),
        )
      }

      if (expanded) {
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        ) {
          DevDummyAuthCatalog.accounts.forEach { acc ->
            val shortLabel =
              when {
                acc.isPlatformSuperAdmin -> "Super Admin (Blocked)"
                acc.memberships.size > 1 -> "Multi-Tenant"
                else -> acc.memberships.firstOrNull()?.role?.displayName ?: acc.roleSummary
              }
            AssistChip(
              onClick = { onSelectAccount(acc.email, acc.password) },
              label = {
                Text(
                  text = shortLabel,
                  style = AuthType.BodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                )
              },
              colors =
                AssistChipDefaults.assistChipColors(
                  containerColor = AuthPalette.White,
                  labelColor = AuthPalette.TextPrimary,
                ),
              border = BorderStroke(1.dp, AuthPalette.EmeraldPrimary.copy(alpha = 0.35f)),
              modifier = Modifier.heightIn(min = 48.dp).testTag("dev_dummy_chip_${acc.authUserId}"),
            )
          }
        }
      }
    }
  }
}

