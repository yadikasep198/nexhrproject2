package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.AuthBackendMode
import com.example.core.auth.AuthErrorCategory
import com.example.core.auth.AuthenticationState
import com.example.core.auth.DevDummyAuthCatalog
import com.example.core.auth.DevDummySupabaseAuthRepository
import com.example.core.auth.InMemoryEncryptedAuthSessionStore
import com.example.core.auth.NexAuthRouteGuard
import com.example.core.auth.NexDashboardTarget
import com.example.core.auth.RouteAuthorizationResult
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.navigation.NexAppRoot
import com.example.feature.auth.presentation.UnifiedAuthViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexDevDummyAuthTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun all_dummy_accounts_authenticate_route_and_reject_invalid_credentials() = runBlocking {
    val store = InMemoryEncryptedAuthSessionStore()
    val repo = DevDummySupabaseAuthRepository(sessionStore = store)
    assertEquals(AuthBackendMode.TEST_HARNESS, repo.mode)

    val expectedTargets = mapOf(
      "employee@nexhr.dev" to NexDashboardTarget.EMPLOYEE_DASHBOARD,
      "supervisor@nexhr.dev" to NexDashboardTarget.SUPERVISOR_DASHBOARD,
      "manager@nexhr.dev" to NexDashboardTarget.MANAGER_DASHBOARD,
      "branch.manager@nexhr.dev" to NexDashboardTarget.MANAGER_DASHBOARD,
      "hr.admin@nexhr.dev" to NexDashboardTarget.HR_DASHBOARD,
      "payroll@nexhr.dev" to NexDashboardTarget.PAYROLL_DASHBOARD,
      "finance@nexhr.dev" to NexDashboardTarget.PAYROLL_DASHBOARD,
      "owner@nexhr.dev" to NexDashboardTarget.TENANT_OWNER_DASHBOARD,
    )

    for (account in DevDummyAuthCatalog.accounts) {
      // Wrong password must always fail
      val wrongState = repo.signIn(account.email, "WrongPassword!999")
      assertTrue(wrongState is AuthenticationState.AuthorizationFailed)
      assertEquals(
        AuthErrorCategory.INVALID_CREDENTIALS,
        (wrongState as AuthenticationState.AuthorizationFailed).category,
      )

      val state = repo.signIn(account.email, account.password)
      when {
        account.isPlatformSuperAdmin -> {
          assertTrue(state is AuthenticationState.AuthorizationFailed)
          assertEquals(
            AuthErrorCategory.PLATFORM_ADMIN_BLOCKED,
            (state as AuthenticationState.AuthorizationFailed).category,
          )
        }
        account.memberships.size > 1 -> {
          assertTrue(state is AuthenticationState.TenantSelectionRequired)
          val switchedPrimary = repo.switchTenant(DevDummyAuthCatalog.DEV_TENANT_PRIMARY_ID)
          assertTrue(switchedPrimary is AuthenticationState.Authenticated)
          assertEquals(
            NexRole.HR_MANAGER,
            (switchedPrimary as AuthenticationState.Authenticated).session.activeMembership?.role,
          )

          val switchedSecondary = repo.switchTenant(DevDummyAuthCatalog.DEV_TENANT_SECONDARY_ID)
          assertTrue(switchedSecondary is AuthenticationState.Authenticated)
          assertEquals(
            NexRole.TENANT_ADMIN,
            (switchedSecondary as AuthenticationState.Authenticated).session.activeMembership?.role,
          )
        }
        else -> {
          assertTrue("Expected Authenticated for ${account.email}, got $state", state is AuthenticationState.Authenticated)
          val authz = NexAuthRouteGuard.authorize(state)
          assertTrue(authz is RouteAuthorizationResult.Allowed)
          assertEquals(
            expectedTargets[account.email],
            (authz as RouteAuthorizationResult.Allowed).dashboardTarget,
          )
        }
      }
      repo.logout(allDevices = false)
    }
  }

  @Test
  fun remember_session_persists_and_logout_clears_dummy_session() = runBlocking {
    val store = InMemoryEncryptedAuthSessionStore()
    val repo = DevDummySupabaseAuthRepository(sessionStore = store)

    val signedIn = repo.signIn("hr.admin@nexhr.dev", "Dev!HrAdmin2026", rememberSession = true)
    assertTrue(signedIn is AuthenticationState.Authenticated)
    assertNotNull(store.loadTokens())
    assertNotNull(store.loadActiveSession())

    val restored = repo.restoreSession()
    assertTrue(restored is AuthenticationState.Authenticated)
    assertEquals("hr.admin@nexhr.dev", (restored as AuthenticationState.Authenticated).session.email)

    val loggedOut = repo.logout(allDevices = false)
    assertTrue(loggedOut is AuthenticationState.Unauthenticated)
    assertNull(store.loadTokens())
    assertNull(store.loadActiveSession())
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun factory_uses_dev_dummy_auth_and_logs_into_hr_dashboard_via_login_ui() {
    ApplicationProvider.getApplicationContext<Application>()
    val store = InMemoryEncryptedAuthSessionStore()
    val vm =
      UnifiedAuthViewModel(
        authRepository = DevDummySupabaseAuthRepository(sessionStore = store),
        encryptedSessionStore = store,
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(authViewModel = vm)
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("auth_login_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("dev_dummy_auth_card").performScrollTo().assertIsDisplayed()

    // Type credentials directly to verify manual email + password login flow
    composeTestRule.onNodeWithTag("auth_login_email").performScrollTo().performTextInput("hr.admin@nexhr.dev")
    composeTestRule.onNodeWithTag("auth_login_password").performScrollTo().performTextInput("Dev!HrAdmin2026")
    composeTestRule.onNodeWithTag("auth_login_submit").performScrollTo().performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("auth_workspace_ready_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_workspace_ready_cta").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("nav_hr_beranda").assertIsDisplayed()
  }

  @Test
  @Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
  fun dev_dummy_quick_fill_chip_populates_credentials_and_signs_in_employee() {
    val store = InMemoryEncryptedAuthSessionStore()
    val vm =
      UnifiedAuthViewModel(
        authRepository = DevDummySupabaseAuthRepository(sessionStore = store),
        encryptedSessionStore = store,
        startInInitializingState = true,
      )

    composeTestRule.setContent {
      NexHRTheme {
        NexAppRoot(authViewModel = vm)
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("dev_dummy_auth_toggle").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("dev_dummy_chip_dev-auth-emp-002").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("auth_login_submit").performScrollTo().performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("auth_workspace_ready_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auth_workspace_ready_cta").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("nav_beranda").assertIsDisplayed()
  }
}
