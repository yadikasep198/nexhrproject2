package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.core.auth.AuthBackendException
import com.example.core.auth.AuthErrorCategory
import com.example.core.auth.AuthTokensBundle
import com.example.core.auth.AuthenticationState
import com.example.core.auth.InMemoryEncryptedAuthSessionStore
import com.example.core.auth.InMemorySecureSessionStore
import com.example.core.auth.MembershipLifecycleState
import com.example.core.auth.NexAuthRouteGuard
import com.example.core.auth.NexDashboardTarget
import com.example.core.auth.NexProtectedRoute
import com.example.core.auth.RouteAuthorizationResult
import com.example.core.auth.SupabaseAuthHttpDataSource
import com.example.core.auth.SupabaseNexAuthRepository
import com.example.core.auth.UnifiedIamEngine
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.navigation.NexAppRoot
import com.example.core.network.SupabaseConfig
import com.example.feature.auth.presentation.UnifiedAuthViewModel
import com.example.feature.employee.presentation.NexViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class NexPhase01AuthEntryNavigationTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val configuredSupabase =
    SupabaseConfig(
      projectUrl = "https://demo-project.supabase.co",
      publishableAnonKey = "eyJ_demo_public_anon_key_for_unit_test",
    )

  // SCENARIO 1: Fresh install without session -> Splash (Initializing) -> Login Screen (no dashboard flash)
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario01_fresh_install_shows_splash_then_login_without_dashboard_flash() {
    val deferredRestore = CompletableDeferred<AuthenticationState>()
    val slowRepo =
      object : com.example.core.auth.NexAuthRepository by FakeConfigurableNexAuthRepository() {
        override suspend fun restoreSession(): AuthenticationState = deferredRestore.await()
      }
    val authVm =
      UnifiedAuthViewModel(
        authRepository = slowRepo,
        encryptedSessionStore = InMemoryEncryptedAuthSessionStore(),
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(authViewModel = authVm)
      }
    }

    // While Initializing, Splash is displayed and neither Login nor Dashboard is rendered
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auth_splash_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_login_screen").assertDoesNotExist()
    composeTestRule.onNodeWithTag("nav_beranda").assertDoesNotExist()

    // Complete restore -> Unauthenticated -> Login Screen renders
    deferredRestore.complete(AuthenticationState.Unauthenticated())
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("auth_login_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_login_email").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_login_password").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_beranda").assertDoesNotExist()
  }

  // SCENARIO 2: Unauthenticated user opening protected deep link -> blocked & redirected to Login Screen
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario02_unauthenticated_deep_link_redirects_to_login_and_blocks_dashboard() {
    val repo = FakeConfigurableNexAuthRepository(restoreResult = AuthenticationState.Unauthenticated())
    val authVm =
      UnifiedAuthViewModel(
        authRepository = repo,
        encryptedSessionStore = InMemoryEncryptedAuthSessionStore(),
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          authViewModel = authVm,
          initialDeepLinkUri = "nexhr://app/payroll",
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auth_login_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_pay_beranda").assertDoesNotExist()
    composeTestRule.onNodeWithTag("nav_beranda").assertDoesNotExist()
  }

  // SCENARIO 3: Valid credentials login -> resolves role & redirects to role dashboard
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario03_valid_login_resolves_server_role_and_opens_matching_dashboard() {
    val hrSession =
      buildTestAuthSession(
        role = NexRole.HR_ADMIN,
        fullName = "Sari Kusuma",
        email = "sari.hr@nexhr.id",
      )
    val repo =
      FakeConfigurableNexAuthRepository(
        restoreResult = AuthenticationState.Unauthenticated(),
        signInHandler = { email, password, _ ->
          if (email == "sari.hr@nexhr.id" && password == "ValidPass#2026!") {
            AuthenticationState.Authenticated(hrSession)
          } else {
            AuthenticationState.AuthorizationFailed("Kredensial email atau kata sandi tidak valid.", AuthErrorCategory.INVALID_CREDENTIALS)
          }
        },
      )
    val authVm =
      UnifiedAuthViewModel(
        authRepository = repo,
        encryptedSessionStore = InMemoryEncryptedAuthSessionStore(),
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(authViewModel = authVm)
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auth_login_email").performTextInput("sari.hr@nexhr.id")
    composeTestRule.onNodeWithTag("auth_login_password").performTextInput("ValidPass#2026!")
    composeTestRule.onNodeWithTag("auth_login_submit").performClick()
    composeTestRule.waitForIdle()

    // Interactive login presents State 07 Workspace Ready before entering HR dashboard
    composeTestRule.onNodeWithTag("auth_workspace_ready_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_workspace_ready_cta").performClick()
    composeTestRule.waitForIdle()

    // Routed directly to HR App Shell
    composeTestRule.onNodeWithTag("nav_hr_beranda").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_login_screen").assertDoesNotExist()
  }

  // SCENARIO 4: Wrong password login -> stays on Login, informative error, no password leak
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario04_wrong_password_stays_on_login_with_error_banner_without_leaking_secret() {
    val secretAttempt = "WrongSecret#9876"
    val repo =
      FakeConfigurableNexAuthRepository(
        restoreResult = AuthenticationState.Unauthenticated(),
        signInHandler = { _, _, _ ->
          AuthenticationState.AuthorizationFailed(
            "Kredensial email atau kata sandi tidak valid.",
            AuthErrorCategory.INVALID_CREDENTIALS,
          )
        },
      )
    val authVm =
      UnifiedAuthViewModel(
        authRepository = repo,
        encryptedSessionStore = InMemoryEncryptedAuthSessionStore(),
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(authViewModel = authVm)
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auth_login_email").performTextInput("budi@nexhr.id")
    composeTestRule.onNodeWithTag("auth_login_password").performTextInput(secretAttempt)
    composeTestRule.onNodeWithTag("auth_login_submit").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("auth_login_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_login_banner").assertIsDisplayed()
    composeTestRule.onNodeWithText("Kredensial email atau kata sandi tidak valid.").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_beranda").assertDoesNotExist()
    val bannerMsg = authVm.uiState.value.statusBannerMessage.orEmpty()
    assertFalse(bannerMsg.contains(secretAttempt))
  }

  // SCENARIO 5: Re-open app with persisted session vs rememberSession = false
  @Test
  fun scenario05_persisted_session_restores_while_unremembered_session_requires_relogin_on_restart() = runTest {
    val storeRemembered = InMemoryEncryptedAuthSessionStore()
    val validSession = buildTestAuthSession(role = NexRole.EMPLOYEE)
    storeRemembered.setRememberSession(true)
    storeRemembered.saveTokens(
      AuthTokensBundle("acc-1", "ref-1", expiresAtEpochMs = System.currentTimeMillis() + 3_600_000L, userId = validSession.authUserId, email = validSession.email),
    )
    storeRemembered.saveActiveSession(validSession)
    storeRemembered.simulateProcessRestart()

    assertNotNull(storeRemembered.loadTokens())
    assertNotNull(storeRemembered.loadActiveSession())

    // Now test rememberSession = false across process restart
    val storeEphemeral = InMemoryEncryptedAuthSessionStore()
    storeEphemeral.setRememberSession(false)
    storeEphemeral.saveTokens(
      AuthTokensBundle("acc-2", "ref-2", expiresAtEpochMs = System.currentTimeMillis() + 3_600_000L, userId = validSession.authUserId, email = validSession.email),
    )
    storeEphemeral.saveActiveSession(validSession)
    storeEphemeral.simulateProcessRestart()

    assertNull(storeEphemeral.loadTokens())
    assertNull(storeEphemeral.loadActiveSession())

    val repoAfterRestart =
      SupabaseNexAuthRepository(
        configProvider = { configuredSupabase },
        dataSource = SupabaseAuthHttpDataSource(configProvider = { configuredSupabase }),
        sessionStore = storeEphemeral,
      )
    val stateAfterRestart = repoAfterRestart.restoreSession()
    assertTrue(stateAfterRestart is AuthenticationState.Unauthenticated)
  }

  // SCENARIO 6: Expired session on startup & mid-session -> refresh tried, clears invalid & routes to Login
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario06_expired_session_attempts_refresh_then_clears_and_routes_to_login() {
    var nowMs = System.currentTimeMillis()
    val soonExpiringSession =
      buildTestAuthSession(
        role = NexRole.EMPLOYEE,
        expiresAtEpochMs = nowMs + 60_000L,
      )
    val store = InMemoryEncryptedAuthSessionStore()
    store.saveActiveSession(soonExpiringSession)
    store.saveTokens(AuthTokensBundle("acc", "ref", expiresAtEpochMs = nowMs + 60_000L, userId = soonExpiringSession.authUserId, email = soonExpiringSession.email))

    val repo =
      FakeConfigurableNexAuthRepository(
        restoreResult = AuthenticationState.Authenticated(soonExpiringSession),
        refreshHandler = {
          store.clearAll()
          AuthenticationState.SessionExpired("Sesi autentikasi telah berakhir. Silakan masuk kembali.")
        },
      )
    val authVm =
      UnifiedAuthViewModel(
        clockMs = { nowMs },
        authRepository = repo,
        encryptedSessionStore = store,
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(authViewModel = authVm)
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_beranda").assertIsDisplayed()

    // Simulate time advancing past token expiration and returning to foreground
    nowMs += 120_000L
    val stillValid = authVm.validateActiveSessionStillValid()
    assertFalse(stillValid)
    composeTestRule.waitForIdle()

    assertEquals(1, repo.refreshCalls)
    assertNull(store.loadActiveSession())
    assertNull(store.loadTokens())
    composeTestRule.onNodeWithTag("auth_login_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_beranda").assertDoesNotExist()
  }

  // SCENARIO 7: Logout via Profile -> Settings clears encrypted store & tenant state and locks back to Login
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario07_logout_from_settings_clears_session_and_returns_to_login() {
    val session = buildTestAuthSession(role = NexRole.EMPLOYEE, fullName = "Budi Santoso")
    val store = InMemoryEncryptedAuthSessionStore()
    store.saveActiveSession(session)
    store.saveTokens(AuthTokensBundle("acc", "ref", expiresAtEpochMs = System.currentTimeMillis() + 3_600_000L, userId = session.authUserId, email = session.email))
    val activeTenantId = checkNotNull(session.activeTenantId)
    store.putTenantScopedCache(activeTenantId, "k", "v")

    val repo =
      FakeConfigurableNexAuthRepository(
        restoreResult = AuthenticationState.Authenticated(session),
        onLogoutCalled = { store.clearAll() },
      )
    val authVm =
      UnifiedAuthViewModel(
        authRepository = repo,
        encryptedSessionStore = store,
        startInInitializingState = true,
      )
    val nexVm = NexViewModel()

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(viewModel = nexVm, authViewModel = authVm)
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Selamat Pagi, Budi").assertIsDisplayed()

    // Profile -> Pengaturan Aplikasi -> Keluar dari Akun -> Ya, Keluar
    composeTestRule.onNodeWithTag("nav_profil").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("profile_list").performScrollToNode(hasTestTag("profile_menu_settings"))
    composeTestRule.onNodeWithTag("profile_menu_settings").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("settings_logout_button"))
    composeTestRule.onNodeWithTag("settings_logout_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Ya, Keluar").performClick()
    composeTestRule.waitForIdle()

    assertEquals(1, repo.logoutCalls)
    assertNull(store.loadActiveSession())
    assertNull(store.loadTokens())
    assertNull(store.readTenantScopedCache(activeTenantId, "k"))
    composeTestRule.onNodeWithTag("auth_login_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_beranda").assertDoesNotExist()
  }

  // SCENARIO 8: Suspended/disabled account or revoked membership -> blocks dashboard + logout recovery
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario08_suspended_account_blocks_dashboard_and_allows_logout_recovery() {
    val repo =
      FakeConfigurableNexAuthRepository(
        restoreResult = AuthenticationState.AccountSuspended("Akun perusahaan PT Nusantara sedang ditangguhkan."),
      )
    val authVm =
      UnifiedAuthViewModel(
        authRepository = repo,
        encryptedSessionStore = InMemoryEncryptedAuthSessionStore(),
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(authViewModel = authVm)
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("auth_account_blocked_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_beranda").assertDoesNotExist()

    // Logout recovery returns cleanly to Login Screen
    composeTestRule.onNodeWithTag("auth_blocked_logout_btn").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auth_login_screen").assertIsDisplayed()
  }

  // SCENARIO 9: Authenticated user with no active tenant membership -> InvitationRequired gate
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario09_authenticated_user_without_tenant_membership_routes_to_onboarding_gate() {
    val repo =
      FakeConfigurableNexAuthRepository(
        restoreResult =
          AuthenticationState.InvitationRequired(
            email = "karyawan.baru@nexhr.id",
            message = "Akun belum terhubung dengan perusahaan aktif.",
          ),
      )
    val authVm =
      UnifiedAuthViewModel(
        authRepository = repo,
        encryptedSessionStore = InMemoryEncryptedAuthSessionStore(),
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(authViewModel = authVm)
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("auth_no_tenant_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_no_tenant_open_onboarding_btn").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_beranda").assertDoesNotExist()
  }

  // SCENARIO 10: Role routing across all NexHR roles (including BRANCH_MANAGER, PLATFORM_SUPER_ADMIN block, non-escalation)
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario10_role_routing_covers_all_roles_branch_manager_and_blocks_escalation() {
    assertEquals(NexDashboardTarget.TENANT_OWNER_DASHBOARD, NexAuthRouteGuard.dashboardTargetForRole(NexRole.TENANT_OWNER))
    assertEquals(NexDashboardTarget.TENANT_OWNER_DASHBOARD, NexAuthRouteGuard.dashboardTargetForRole(NexRole.TENANT_ADMIN))
    assertEquals(NexDashboardTarget.HR_DASHBOARD, NexAuthRouteGuard.dashboardTargetForRole(NexRole.HR_ADMIN))
    assertEquals(NexDashboardTarget.HR_DASHBOARD, NexAuthRouteGuard.dashboardTargetForRole(NexRole.HR_MANAGER))
    assertEquals(NexDashboardTarget.PAYROLL_DASHBOARD, NexAuthRouteGuard.dashboardTargetForRole(NexRole.PAYROLL_ADMIN))
    assertEquals(NexDashboardTarget.PAYROLL_DASHBOARD, NexAuthRouteGuard.dashboardTargetForRole(NexRole.FINANCE))
    assertEquals(NexDashboardTarget.MANAGER_DASHBOARD, NexAuthRouteGuard.dashboardTargetForRole(NexRole.BRANCH_MANAGER))
    assertEquals(NexDashboardTarget.MANAGER_DASHBOARD, NexAuthRouteGuard.dashboardTargetForRole(NexRole.DEPARTMENT_MANAGER))
    assertEquals(NexDashboardTarget.SUPERVISOR_DASHBOARD, NexAuthRouteGuard.dashboardTargetForRole(NexRole.SUPERVISOR))
    assertEquals(NexDashboardTarget.EMPLOYEE_DASHBOARD, NexAuthRouteGuard.dashboardTargetForRole(NexRole.EMPLOYEE))
    assertEquals(NexDashboardTarget.BLOCKED_WEB_ONLY, NexAuthRouteGuard.dashboardTargetForRole(NexRole.PLATFORM_SUPER_ADMIN))

    // Non-escalation guard
    assertFalse(NexAuthRouteGuard.canSwitchViewRole(NexRole.EMPLOYEE, NexRole.TENANT_OWNER))
    assertFalse(NexAuthRouteGuard.canSwitchViewRole(NexRole.EMPLOYEE, NexRole.HR_ADMIN))
    assertFalse(NexAuthRouteGuard.canSwitchViewRole(NexRole.SUPERVISOR, NexRole.DEPARTMENT_MANAGER))
    assertFalse(NexAuthRouteGuard.canSwitchViewRole(NexRole.TENANT_OWNER, NexRole.PLATFORM_SUPER_ADMIN))
    assertTrue(NexAuthRouteGuard.canSwitchViewRole(NexRole.BRANCH_MANAGER, NexRole.SUPERVISOR))
    assertTrue(NexAuthRouteGuard.canSwitchViewRole(NexRole.BRANCH_MANAGER, NexRole.EMPLOYEE))

    // Render BRANCH_MANAGER via NexAppRoot -> lands on ManagerAppShell with Branch Manager badge
    val branchMgrVm = createAuthenticatedTestAuthViewModel(role = NexRole.BRANCH_MANAGER)
    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(authViewModel = branchMgrVm)
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_mgr_beranda").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_mgr_profil").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodesWithText("Mode Branch Manager Aktif").onFirst().assertIsDisplayed()
  }

  // SCENARIO 11: Network error during session validation -> preserves tokens, blocks dashboard, retry recovers
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario11_network_error_preserves_tokens_blocks_dashboard_and_recovers_on_retry() {
    val validSession = buildTestAuthSession(role = NexRole.SUPERVISOR)
    val store = InMemoryEncryptedAuthSessionStore()
    val tokens = AuthTokensBundle("acc-net", "ref-net", expiresAtEpochMs = System.currentTimeMillis() + 3_600_000L, userId = validSession.authUserId, email = validSession.email)
    store.saveTokens(tokens)
    store.saveActiveSession(validSession)

    val repo =
      FakeConfigurableNexAuthRepository(
        restoreResult = AuthenticationState.NetworkError("Tidak dapat menghubungi server autentikasi.", retryable = true),
      )
    val authVm =
      UnifiedAuthViewModel(
        authRepository = repo,
        encryptedSessionStore = store,
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(authViewModel = authVm)
      }
    }
    composeTestRule.waitForIdle()

    // Shows network gate screen, never renders dashboard, preserves tokens
    composeTestRule.onNodeWithTag("auth_network_error_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_sup_beranda").assertDoesNotExist()
    composeTestRule.onNodeWithTag("nav_beranda").assertDoesNotExist()
    assertNotNull(store.loadTokens())

    // Simulate network recovery and click Retry
    repo.restoreResult = AuthenticationState.Authenticated(validSession)
    composeTestRule.onNodeWithTag("auth_network_retry_btn").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("nav_sup_beranda").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_network_error_screen").assertDoesNotExist()
  }

  // SCENARIO 12: Direct protected route access with unauthorized role & PLATFORM_SUPER_ADMIN block
  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun scenario12_unauthorized_protected_deep_link_shows_access_denied_and_returns_authorized_home() {
    val empAuthVm = createAuthenticatedTestAuthViewModel(role = NexRole.EMPLOYEE)

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(
          authViewModel = empAuthVm,
          initialDeepLinkUri = "nexhr://app/payroll",
        )
      }
    }
    composeTestRule.waitForIdle()

    // Employee must NOT reach Payroll workspace -> sees Access Denied Screen
    composeTestRule.onNodeWithTag("auth_access_denied_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_pay_beranda").assertDoesNotExist()

    // Clicking "Kembali ke Dashboard Saya" routes cleanly to Employee dashboard
    composeTestRule.onNodeWithTag("auth_denied_return_home_btn").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_beranda").assertIsDisplayed()

    // Guard unit check: PLATFORM_SUPER_ADMIN blocked even if valid session object exists
    val saSession = buildTestAuthSession(role = NexRole.PLATFORM_SUPER_ADMIN)
    val saAuthz = NexAuthRouteGuard.authorize(AuthenticationState.Authenticated(saSession), NexProtectedRoute.DASHBOARD_HOME)
    assertTrue(saAuthz is RouteAuthorizationResult.BlockedPlatformSurface)
  }
}
