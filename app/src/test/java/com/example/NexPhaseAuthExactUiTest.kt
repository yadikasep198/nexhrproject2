package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.core.auth.ActivationProfilePreviewModel
import com.example.core.auth.AuthenticationState
import com.example.core.auth.IamPermissionCatalog
import com.example.core.auth.IamScopeLevel
import com.example.core.auth.InMemoryEncryptedAuthSessionStore
import com.example.core.auth.InvitationLifecycleStatus
import com.example.core.auth.InvitationPreviewModel
import com.example.core.auth.MembershipLifecycleState
import com.example.core.auth.NexAuthRouteGuard
import com.example.core.auth.TenantMembershipRecord
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.navigation.NexAppRoot
import com.example.feature.auth.presentation.NexAccountActivationScreen
import com.example.feature.auth.presentation.NexForgotPasswordScreen
import com.example.feature.auth.presentation.NexInvitationAcceptanceScreen
import com.example.feature.auth.presentation.NexResetPasswordScreen
import com.example.feature.auth.presentation.NexTenantSelectionGateScreen
import com.example.feature.auth.presentation.NexWorkspaceReadyScreen
import com.example.feature.auth.presentation.UnifiedAuthViewModel
import com.example.feature.auth.presentation.components.PasswordStrengthTier
import com.example.feature.auth.presentation.components.evaluatePasswordPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class NexPhaseAuthExactUiTest {

  @get:Rule val composeTestRule = createComposeRule()

  // 1. Login Screen (WA0000): visual elements, validation, password toggle, help dialog, invite nav, NO social login
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun state01_login_matches_contract_no_social_login_and_validates_inputs() {
    val repo = FakeConfigurableNexAuthRepository(restoreResult = AuthenticationState.Unauthenticated())
    val authVm =
      UnifiedAuthViewModel(
        authRepository = repo,
        encryptedSessionStore = InMemoryEncryptedAuthSessionStore(),
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme { NexAppRoot(authViewModel = authVm) }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("auth_login_screen").assertIsDisplayed()
    composeTestRule.onNodeWithText("Manage People. Empower Growth.").assertIsDisplayed()
    composeTestRule.onNodeWithText("ENTERPRISE").assertIsDisplayed()
    composeTestRule.onNodeWithText("Selamat Datang").assertIsDisplayed()
    composeTestRule.onNodeWithText("Ingat saya").assertIsDisplayed()
    composeTestRule.onNodeWithText("Lupa password?").assertIsDisplayed()
    composeTestRule.onNodeWithText("Bantuan login").assertIsDisplayed()
    composeTestRule.onNodeWithText("Punya undangan?").assertIsDisplayed()

    // Ensure zero social login buttons exist
    composeTestRule.onNodeWithText("Masuk dengan Google").assertDoesNotExist()
    composeTestRule.onNodeWithText("Continue with Google").assertDoesNotExist()
    composeTestRule.onNodeWithText("Sign in with Apple").assertDoesNotExist()

    // Submit empty -> validation error
    composeTestRule.onNodeWithTag("auth_login_submit").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auth_login_banner").assertIsDisplayed()
    composeTestRule.onNodeWithText("Masukkan alamat email perusahaan yang valid.").assertIsDisplayed()

    // Toggle password visibility + open Help dialog
    composeTestRule.onNodeWithTag("auth_toggle_password").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("auth_login_help_btn").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Bantuan Login NexHR").assertIsDisplayed()
    composeTestRule.onNodeWithText("Tutup").performClick()
    composeTestRule.waitForIdle()

    // Navigate to Forgot Password screen and back
    composeTestRule.onNodeWithTag("auth_forgot_password").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auth_forgot_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_forgot_back").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auth_login_screen").assertIsDisplayed()

    // Navigate to Invitation Acceptance screen
    composeTestRule.onNodeWithTag("auth_login_invite_btn").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auth_invitation_screen").assertIsDisplayed()
  }

  // 2. Forgot Password (WA0001): invalid email, valid submit, success feedback
  @Test
  @Config(sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
  fun state02_forgot_password_validates_email_and_submits_recovery() {
    var submittedEmail: String? = null
    composeTestRule.setContent {
      NexHRTheme {
        NexForgotPasswordScreen(
          isLoading = false,
          feedbackMessage = null,
          isErrorFeedback = false,
          onSubmitRecovery = { submittedEmail = it },
          onBackToLogin = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Lupa Password?").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_forgot_email").performTextInput("invalid-email")
    composeTestRule.onNodeWithTag("auth_forgot_submit").performClick()
    composeTestRule.waitForIdle()
    assertNull(submittedEmail)
    composeTestRule.onNodeWithText("Masukkan alamat email perusahaan yang valid.").assertIsDisplayed()

    composeTestRule.onNodeWithTag("auth_forgot_email").performTextClearance()
    composeTestRule.onNodeWithTag("auth_forgot_email").performTextInput("budi@perusahaan.co.id")
    composeTestRule.onNodeWithTag("auth_forgot_submit").performClick()
    composeTestRule.waitForIdle()
    assertEquals("budi@perusahaan.co.id", submittedEmail)
  }

  // 3. Reset Password (WA0002): real-time strength progression, mismatch, enabled only when valid & matched
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun state03_reset_password_strength_progression_and_submit_gating() {
    assertEquals(PasswordStrengthTier.EMPTY, evaluatePasswordPolicy("").strengthTier)
    assertEquals(PasswordStrengthTier.WEAK, evaluatePasswordPolicy("abc").strengthTier)
    assertEquals(PasswordStrengthTier.FAIR, evaluatePasswordPolicy("Abcdefgh").strengthTier)
    assertEquals(PasswordStrengthTier.GOOD, evaluatePasswordPolicy("Abcdefgh1").strengthTier)
    assertEquals(PasswordStrengthTier.STRONG, evaluatePasswordPolicy("Abcdef1!").strengthTier)
    assertTrue(evaluatePasswordPolicy("Abcdef1!").allCriteriaMet)
    assertFalse(evaluatePasswordPolicy("Abcdef1").allCriteriaMet)

    var savedPw: String? = null
    composeTestRule.setContent {
      NexHRTheme {
        NexResetPasswordScreen(
          token = "reset-token-xyz",
          isLoading = false,
          feedbackMessage = null,
          isErrorFeedback = false,
          onSavePassword = { _, pw -> savedPw = pw },
          onBackToLogin = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Buat Password Baru").assertIsDisplayed()
    composeTestRule.onNodeWithText("Belum diisi").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_reset_submit").assertIsNotEnabled()

    // Enter strong password but mismatched confirmation
    composeTestRule.onNodeWithTag("auth_reset_new_pw").performTextInput("NexHR#2026!")
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Strong").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_reset_confirm_pw").performTextInput("Wrong#2026!")
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Konfirmasi password tidak cocok.").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_reset_submit").assertIsNotEnabled()

    // Fix confirmation -> button enabled & submits
    composeTestRule.onNodeWithTag("auth_reset_confirm_pw").performTextClearance()
    composeTestRule.onNodeWithTag("auth_reset_confirm_pw").performTextInput("NexHR#2026!")
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auth_reset_submit").performScrollTo().assertIsEnabled().performClick()
    assertEquals("NexHR#2026!", savedPw)
  }

  // 4A. Invitation Acceptance (WA0003 Pending)
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun state04a_invitation_pending_enables_accept_and_decline() {
    var accepted = false
    var declined = false
    val pendingInvite = sampleInvitation(InvitationLifecycleStatus.PENDING)
    composeTestRule.setContent {
      NexHRTheme {
        NexInvitationAcceptanceScreen(
          initialToken = "tok-pending",
          invitationPreview = pendingInvite,
          isLoading = false,
          feedbackMessage = null,
          isErrorFeedback = false,
          onLookupToken = {},
          onAcceptInvitation = { accepted = true },
          onDeclineInvitation = { declined = true },
          onBackToLogin = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Anda Diundang Bergabung!").assertIsDisplayed()
    composeTestRule.onNodeWithText("Undangan Resmi").assertIsDisplayed()
    composeTestRule.onNodeWithText("Menunggu").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_invitation_accept_btn").performScrollTo().assertIsEnabled().performClick()
    composeTestRule.onNodeWithTag("auth_invitation_decline_btn").performScrollTo().assertIsEnabled().performClick()
    assertTrue(accepted)
    assertTrue(declined)
  }

  // 4B. Invitation Acceptance (WA0004 Expired + Accepted + Revoked + Declined)
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun state04b_invitation_expired_displays_exact_banner_and_disables_actions() {
    val expiredInvite = sampleInvitation(InvitationLifecycleStatus.EXPIRED)
    composeTestRule.setContent {
      NexHRTheme {
        NexInvitationAcceptanceScreen(
          initialToken = "tok-expired",
          invitationPreview = expiredInvite,
          isLoading = false,
          feedbackMessage = null,
          isErrorFeedback = true,
          onLookupToken = {},
          onAcceptInvitation = {},
          onDeclineInvitation = {},
          onBackToLogin = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Kedaluwarsa").assertIsDisplayed()
    composeTestRule.onNodeWithText("Token undangan telah kedaluwarsa. Hubungi HR Admin untuk kirim ulang.").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_invitation_accept_btn").performScrollTo().assertIsNotEnabled()
    composeTestRule.onNodeWithTag("auth_invitation_decline_btn").performScrollTo().assertIsNotEnabled()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun state04c_invitation_revoked_accepted_declined_disable_actions() {
    val activeStatus = androidx.compose.runtime.mutableStateOf(InvitationLifecycleStatus.ACCEPTED)
    composeTestRule.setContent {
      NexHRTheme {
        NexInvitationAcceptanceScreen(
          initialToken = "tok-${activeStatus.value.name}",
          invitationPreview = sampleInvitation(activeStatus.value),
          isLoading = false,
          feedbackMessage = null,
          isErrorFeedback = false,
          onLookupToken = {},
          onAcceptInvitation = {},
          onDeclineInvitation = {},
          onBackToLogin = {},
        )
      }
    }
    listOf(
      InvitationLifecycleStatus.ACCEPTED to "Sudah Diterima",
      InvitationLifecycleStatus.REVOKED to "Dibatalkan",
      InvitationLifecycleStatus.DECLINED to "Ditolak",
    ).forEach { (status, badgeLabel) ->
      composeTestRule.runOnIdle { activeStatus.value = status }
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithText(badgeLabel).assertIsDisplayed()
      composeTestRule.onNodeWithTag("auth_invitation_accept_btn").performScrollTo().assertIsNotEnabled()
      composeTestRule.onNodeWithTag("auth_invitation_decline_btn").performScrollTo().assertIsNotEnabled()
    }
  }

  // 5. Account Activation (WA0006): Employee card + strong password + BOTH checkboxes required
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun state05_account_activation_requires_strong_password_and_both_consents() {
    var activated = false
    val profile =
      ActivationProfilePreviewModel(
        token = "tok-act-1",
        fullName = "Budi Santoso",
        initials = "BS",
        email = "budi@perusahaan.co.id",
        companyName = "PT Maju Bersama Nusantara",
        positionOrRole = "Employee",
        isTokenValid = true,
      )
    composeTestRule.setContent {
      NexHRTheme {
        NexAccountActivationScreen(
          profilePreview = profile,
          isLoading = false,
          feedbackMessage = null,
          isErrorFeedback = false,
          onActivateAccount = { _, _, _ -> activated = true },
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Aktifkan Akun Anda").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_activation_emp_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Budi Santoso").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_activation_submit").performScrollTo().assertIsNotEnabled()

    composeTestRule.onNodeWithTag("auth_activation_new_pw").performScrollTo().performTextInput("NexHR#2026!")
    composeTestRule.onNodeWithTag("auth_activation_confirm_pw").performScrollTo().performTextInput("NexHR#2026!")
    composeTestRule.waitForIdle()
    // Still disabled until BOTH Terms & Privacy checkboxes are checked
    composeTestRule.onNodeWithTag("auth_activation_submit").performScrollTo().assertIsNotEnabled()

    composeTestRule.onNodeWithTag("auth_activation_terms_cb").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("auth_activation_submit").performScrollTo().assertIsNotEnabled()

    composeTestRule.onNodeWithTag("auth_activation_privacy_cb").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("auth_activation_submit").performScrollTo().assertIsEnabled().performClick()
    assertTrue(activated)
  }

  // 6. Organization Selection: filters unusable memberships, allows animated select & continue
  @Test
  @Config(sdk = [36], qualifiers = "w430dp-h932dp-xxhdpi")
  fun state06_organization_selection_filters_inactive_and_switches_active() {
    var selectedTenant: String? = null
    val m1 =
      TenantMembershipRecord(
        membershipId = "m1",
        tenantId = "t-alpha",
        tenantName = "PT Alpha Nusantara",
        tenantStatus = "ACTIVE",
        authUserId = "u1",
        role = NexRole.HR_ADMIN,
        scopeLevel = IamScopeLevel.TENANT,
        lifecycleState = MembershipLifecycleState.ACTIVE,
      )
    val m2 =
      TenantMembershipRecord(
        membershipId = "m2",
        tenantId = "t-beta",
        tenantName = "PT Beta Teknologi",
        tenantStatus = "ACTIVE",
        authUserId = "u1",
        role = NexRole.EMPLOYEE,
        scopeLevel = IamScopeLevel.OWN_RECORDS,
        lifecycleState = MembershipLifecycleState.ACTIVE,
      )
    val revoked =
      TenantMembershipRecord(
        membershipId = "m3",
        tenantId = "t-revoked",
        tenantName = "PT Revoked Corp",
        tenantStatus = "ACTIVE",
        authUserId = "u1",
        role = NexRole.EMPLOYEE,
        scopeLevel = IamScopeLevel.OWN_RECORDS,
        lifecycleState = MembershipLifecycleState.REVOKED,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexTenantSelectionGateScreen(
          memberships = listOf(m1, m2, revoked),
          onSelectTenant = { selectedTenant = it },
          onLogout = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Pilih Perusahaan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_select_tenant_t-alpha").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_select_tenant_t-beta").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_select_tenant_t-revoked").assertDoesNotExist()

    composeTestRule.onNodeWithTag("auth_select_tenant_t-beta").performClick()
    composeTestRule.onNodeWithTag("auth_tenant_continue_btn").performScrollTo().performClick()
    assertEquals("t-beta", selectedTenant)
  }

  // 7. Workspace Ready (WA0005): badge, org summary, 3 checkmarks, CTA
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun state07_workspace_ready_renders_exact_checklist_and_triggers_cta() {
    var entered = false
    val session = buildTestAuthSession(role = NexRole.HR_ADMIN, fullName = "Rendra Pratama")
    composeTestRule.setContent {
      NexHRTheme {
        NexWorkspaceReadyScreen(
          session = session,
          onEnterWorkspace = { entered = true },
        )
      }
    }

    composeTestRule.onNodeWithTag("auth_workspace_ready_screen").assertIsDisplayed()
    composeTestRule.onNodeWithText("AKSES SIAP").assertIsDisplayed()
    composeTestRule.onNodeWithText("Workspace Ready!").assertIsDisplayed()
    composeTestRule.onNodeWithText("Authentication berhasil").assertIsDisplayed()
    composeTestRule.onNodeWithText("Organization terverifikasi").assertIsDisplayed()
    composeTestRule.onNodeWithText("Workspace berhasil disiapkan").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_workspace_ready_cta").performScrollTo().performClick()
    assertTrue(entered)
  }

  // Deep link parser test for all auth paths
  @Test
  fun auth_deep_link_parser_handles_all_routes_without_bypassing_guards() {
    assertEquals(
      NexAuthRouteGuard.AuthDeepLinkTarget.ForgotPassword,
      NexAuthRouteGuard.parseAuthDeepLink("nexhr://app/auth/forgot-password"),
    )
    assertEquals(
      NexAuthRouteGuard.AuthDeepLinkTarget.ResetPassword("abc123"),
      NexAuthRouteGuard.parseAuthDeepLink("nexhr://app/auth/reset-password?token=abc123"),
    )
    assertEquals(
      NexAuthRouteGuard.AuthDeepLinkTarget.Invitation("inv999"),
      NexAuthRouteGuard.parseAuthDeepLink("https://app.nexhr.id/auth/invite?token=inv999"),
    )
    assertEquals(
      NexAuthRouteGuard.AuthDeepLinkTarget.Activation("act777"),
      NexAuthRouteGuard.parseAuthDeepLink("nexhr://auth/activate?token=act777"),
    )
    assertNull(NexAuthRouteGuard.parseAuthDeepLink("nexhr://app/payroll"))
  }

  private fun sampleInvitation(status: InvitationLifecycleStatus): InvitationPreviewModel =
    InvitationPreviewModel(
      token = "tok-${status.name.lowercase()}",
      tenantId = "tenant-mbn-01",
      companyName = "PT Maju Bersama Nusantara",
      companyInitials = "PM",
      recipientEmail = "karyawan@perusahaan.co.id",
      recipientName = "Budi Santoso",
      roleDisplayName = "Employee",
      invitedDateLabel = "15 Mei 2025",
      invitedByName = "Sari Kusuma",
      invitedByDepartment = "People & HR Operations",
      status = status,
      errorMessage =
        if (status == InvitationLifecycleStatus.EXPIRED) {
          "Token undangan telah kedaluwarsa. Hubungi HR Admin untuk kirim ulang."
        } else null,
    )
}
