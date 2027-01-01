package com.example.core.navigation

import androidx.compose.foundation.horizontalScroll

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.auth.AuthErrorCategory
import kotlinx.coroutines.launch
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.core.auth.AuthenticationState
import com.example.core.auth.NexAuthRouteGuard
import com.example.core.auth.NexDashboardTarget
import com.example.core.auth.NexProtectedRoute
import com.example.core.auth.RouteAuthorizationResult
import com.example.core.auth.UnifiedAuthSession
import com.example.core.database.InMemoryOfflineSyncQueue
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.navigation.NexBottomNavTab
import com.example.core.designsystem.components.navigation.NexBottomNavigation
import com.example.core.designsystem.components.overlay.NexSnackbar
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.data.PreviewAttendanceCorrectionRepository
import com.example.feature.attendance.data.PreviewAttendanceHistoryRepository
import com.example.feature.attendance.data.PreviewOvertimeRepository
import com.example.feature.attendance.data.PreviewShiftRepository
import com.example.feature.attendance.data.SupabaseAttendanceHistoryRepository
import com.example.feature.attendance.data.SupabaseShiftCalendarRepository
import com.example.feature.attendance.data.SupabaseOvertimeRepository
import com.example.feature.attendance.exception.AttendanceExceptionHubHost
import com.example.feature.attendance.geofence.EmployeeGeofenceVerificationHost
import com.example.feature.attendance.presentation.AbsensiScreen
import com.example.feature.attendance.presentation.AttendanceCalendarViewModel
import com.example.feature.attendance.presentation.AttendanceCorrectionViewModel
import com.example.feature.attendance.presentation.AttendanceVerificationBottomSheet
import com.example.feature.attendance.presentation.AttendanceViewModel
import com.example.feature.attendance.presentation.OvertimeViewModel
import com.example.feature.auth.presentation.AuthFlowRoute
import com.example.feature.auth.presentation.NexAccessDeniedScreen
import com.example.feature.auth.presentation.NexAccountActivationScreen
import com.example.feature.auth.presentation.NexAccountBlockedGateScreen
import com.example.feature.auth.presentation.NexAuthSplashScreen
import com.example.feature.auth.presentation.NexEmailVerificationGateScreen
import com.example.feature.auth.presentation.NexForgotPasswordScreen
import com.example.feature.auth.presentation.NexInvitationAcceptanceScreen
import com.example.feature.auth.presentation.NexLoginScreen
import com.example.feature.auth.presentation.NexNetworkErrorGateScreen
import com.example.feature.auth.presentation.NexOnboardingMembershipGateScreen
import com.example.feature.auth.presentation.NexResetPasswordScreen
import com.example.feature.auth.presentation.NexTenantSelectionGateScreen
import com.example.feature.auth.presentation.NexWorkspaceReadyScreen
import com.example.feature.auth.presentation.UnifiedAuthPortalScreen
import com.example.feature.auth.presentation.UnifiedAuthViewModel
import com.example.feature.auth.presentation.UnifiedAuthViewModelFactory
import com.example.feature.auth.presentation.components.AuthMotionSpec
import com.example.feature.auth.presentation.components.rememberPrefersReducedMotion
import com.example.feature.dashboard.presentation.EmployeeHomeScreen
import com.example.feature.dashboard.presentation.HomeModalHost
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.employee.presentation.NexViewModel
import com.example.feature.employee.presentation.ProfileSubDestination
import com.example.feature.experience.core.domain.ExperienceContext
import com.example.feature.experience.core.domain.ExperienceRouteTarget
import com.example.feature.experience.presentation.ExperienceHubScreen
import com.example.feature.hr.presentation.HrAppShell
import com.example.feature.hr.presentation.HrViewModel
import com.example.feature.inbox.data.PreviewAnnouncementRepository
import com.example.feature.inbox.data.PreviewNotificationRepository
import com.example.feature.inbox.domain.NotificationTarget
import com.example.feature.inbox.presentation.EmployeeInboxScreen
import com.example.feature.inbox.presentation.InboxViewModel
import com.example.feature.leave.data.repository.PreviewLeaveRepository
import com.example.feature.leave.presentation.LeaveScreen
import com.example.feature.leave.presentation.LeaveViewModel
import com.example.feature.manager.presentation.ManagerAppShell
import com.example.feature.manager.presentation.ManagerViewModel
import com.example.feature.payroll.core.data.PreviewPayrollRepository
import com.example.feature.payroll.presentation.PayrollAppShell
import com.example.feature.payroll.presentation.PayrollViewModel
import com.example.feature.profile.presentation.EmployeeProfileScreen
import com.example.feature.profile.presentation.ProfileViewModel
import com.example.feature.supervisor.presentation.SupervisorAppShell
import com.example.feature.supervisor.presentation.SupervisorViewModel
import com.example.feature.tenant.presentation.TenantAppShell
import com.example.feature.tenant.presentation.TenantViewModel
import com.example.feature.workflow.core.domain.WorkflowContext
import com.example.feature.workflow.presentation.WorkflowHubScreen

@Composable
fun NexAppRoot(
  viewModel: NexViewModel = viewModel(),
  authViewModel: UnifiedAuthViewModel? = null,
  initialDeepLinkUri: String? = null,
) {
  val appContext = LocalContext.current.applicationContext
  val resolvedAuthViewModel: UnifiedAuthViewModel =
    authViewModel
      ?: viewModel(factory = remember(appContext) { UnifiedAuthViewModelFactory(appContext) })
  val authUiState by resolvedAuthViewModel.uiState.collectAsStateWithLifecycle()
  val authState = authUiState.authState

  val initialAuthDeepLink = remember(initialDeepLinkUri) { NexAuthRouteGuard.parseAuthDeepLink(initialDeepLinkUri) }

  var pendingProtectedRoute by rememberSaveable(initialDeepLinkUri) {
    mutableStateOf(
      if (initialAuthDeepLink == null) NexAuthRouteGuard.parseProtectedRouteFromDeepLink(initialDeepLinkUri)
      else null,
    )
  }
  var authFlowRoute by remember(initialDeepLinkUri) {
    mutableStateOf<AuthFlowRoute>(
      when (initialAuthDeepLink) {
        NexAuthRouteGuard.AuthDeepLinkTarget.ForgotPassword -> AuthFlowRoute.ForgotPassword
        is NexAuthRouteGuard.AuthDeepLinkTarget.ResetPassword -> AuthFlowRoute.ResetPassword(initialAuthDeepLink.token)
        is NexAuthRouteGuard.AuthDeepLinkTarget.Invitation -> AuthFlowRoute.InvitationAcceptance(initialAuthDeepLink.token)
        is NexAuthRouteGuard.AuthDeepLinkTarget.Activation -> AuthFlowRoute.AccountActivation(initialAuthDeepLink.token)
        null -> AuthFlowRoute.Login
      },
    )
  }
  var forgotInitialEmail by rememberSaveable { mutableStateOf("") }

  LaunchedEffect(initialDeepLinkUri) {
    val authTarget = NexAuthRouteGuard.parseAuthDeepLink(initialDeepLinkUri)
    if (authTarget != null) {
      pendingProtectedRoute = null
      when (authTarget) {
        NexAuthRouteGuard.AuthDeepLinkTarget.ForgotPassword -> authFlowRoute = AuthFlowRoute.ForgotPassword
        is NexAuthRouteGuard.AuthDeepLinkTarget.ResetPassword -> authFlowRoute = AuthFlowRoute.ResetPassword(authTarget.token)
        is NexAuthRouteGuard.AuthDeepLinkTarget.Invitation -> {
          authFlowRoute = AuthFlowRoute.InvitationAcceptance(authTarget.token)
          if (!authTarget.token.isNullOrBlank()) {
            resolvedAuthViewModel.lookupInvitationToken(authTarget.token)
          }
        }
        is NexAuthRouteGuard.AuthDeepLinkTarget.Activation -> {
          authFlowRoute = AuthFlowRoute.AccountActivation(authTarget.token)
          if (!authTarget.token.isNullOrBlank()) {
            resolvedAuthViewModel.prepareActivationFromInvitation(authTarget.token)
          }
        }
      }
    } else {
      val parsed = NexAuthRouteGuard.parseProtectedRouteFromDeepLink(initialDeepLinkUri)
      if (parsed != null) {
        pendingProtectedRoute = parsed
      }
    }
  }

  var showOnboardingPortal by rememberSaveable { mutableStateOf(false) }
  var wasPreviouslyAuthenticated by remember { mutableStateOf(false) }

  LaunchedEffect(resolvedAuthViewModel) {
    resolvedAuthViewModel.restoreSessionOnStart()
  }

  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner, resolvedAuthViewModel) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        resolvedAuthViewModel.validateActiveSessionStillValid()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(authState) {
    when (authState) {
      is AuthenticationState.Authenticated -> {
        wasPreviouslyAuthenticated = true
        showOnboardingPortal = false
        authFlowRoute = AuthFlowRoute.Login
      }
      else -> {
        if (wasPreviouslyAuthenticated) {
          wasPreviouslyAuthenticated = false
          viewModel.clearSessionOnLogout()
        }
      }
    }
  }

  val performLogout: (Boolean) -> Unit = { allDevices ->
    showOnboardingPortal = false
    pendingProtectedRoute = null
    authFlowRoute = AuthFlowRoute.Login
    viewModel.clearSessionOnLogout()
    resolvedAuthViewModel.logout(allDevices = allDevices)
  }

  val reducedMotion = rememberPrefersReducedMotion()

  when (val authz = NexAuthRouteGuard.authorize(authState, pendingProtectedRoute)) {
    is RouteAuthorizationResult.Allowed -> {
      if (authUiState.pendingWorkspaceReady) {
        NexWorkspaceReadyScreen(
          session = authz.session,
          onEnterWorkspace = { resolvedAuthViewModel.dismissWorkspaceReady() },
        )
      } else {
        key(authz.session.sessionId, authz.session.activeTenantId, authz.session.permissionEpoch) {
          NexAuthorizedDashboardShell(
            viewModel = viewModel,
            authViewModel = resolvedAuthViewModel,
            authorizedSession = authz.session,
            authorizedRole = authz.membership.role,
            dashboardTarget = authz.dashboardTarget,
            requestedRoute = authz.route,
            isLiveSupabase = authUiState.isLiveSupabaseConfigured,
            onClearPendingRoute = { pendingProtectedRoute = NexProtectedRoute.DASHBOARD_HOME },
            onLogout = performLogout,
          )
        }
      }
    }

    is RouteAuthorizationResult.AccessDenied -> {
      BackHandler {
        pendingProtectedRoute = NexProtectedRoute.DASHBOARD_HOME
      }
      NexAccessDeniedScreen(
        title = "Akses Rute Ditolak",
        reason = authz.reason,
        canReturnToAuthorizedHome = true,
        onReturnAuthorizedHome = { pendingProtectedRoute = NexProtectedRoute.DASHBOARD_HOME },
        onLogout = { performLogout(false) },
      )
    }

    is RouteAuthorizationResult.BlockedPlatformSurface -> {
      NexAccountBlockedGateScreen(
        title = "Portal Web Only — Diblokir di Android",
        reason = authz.reason,
        onLogout = { performLogout(false) },
      )
    }

    is RouteAuthorizationResult.RedirectToAuth -> {
      if (showOnboardingPortal) {
        BackHandler { showOnboardingPortal = false }
        UnifiedAuthPortalScreen(
          onBack = { showOnboardingPortal = false },
          onApplyAuthorizedRoleAndTenant = { _, _, _ -> showOnboardingPortal = false },
          authViewModel = resolvedAuthViewModel,
          showSandboxHelpers = false,
        )
      } else {
        val gateState = authz.state
        val screenKey =
          when {
            gateState is AuthenticationState.Initializing -> "splash"
            gateState is AuthenticationState.NetworkError -> "network"
            gateState is AuthenticationState.AccountSuspended -> "suspended"
            gateState is AuthenticationState.MembershipRevoked -> "revoked"
            gateState is AuthenticationState.InvitationRequired -> "no_tenant"
            gateState is AuthenticationState.EmailVerificationRequired -> "verify_email"
            gateState is AuthenticationState.TenantSelectionRequired -> "tenant_select"
            gateState is AuthenticationState.AuthorizationFailed &&
              gateState.category == AuthErrorCategory.PLATFORM_ADMIN_BLOCKED -> "platform_blocked"
            authFlowRoute is AuthFlowRoute.ForgotPassword -> "forgot"
            authFlowRoute is AuthFlowRoute.ResetPassword -> "reset"
            authFlowRoute is AuthFlowRoute.InvitationAcceptance -> "invitation"
            authFlowRoute is AuthFlowRoute.AccountActivation -> "activation"
            else -> "login"
          }
        val renderSnapshot = AuthGateRenderSnapshot(screenKey, gateState, authFlowRoute)

        AnimatedContent(
          targetState = renderSnapshot,
          contentKey = { it.key },
          transitionSpec = {
            if (reducedMotion) {
              fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            } else {
              (
                fadeIn(tween(AuthMotionSpec.PAGE_TRANSITION_MS, easing = AuthMotionSpec.NaturalEasing)) +
                  slideInVertically(tween(AuthMotionSpec.PAGE_TRANSITION_MS, easing = AuthMotionSpec.NaturalEasing)) { it / 16 }
                ) togetherWith
                (
                  fadeOut(tween(220)) +
                    slideOutVertically(tween(220)) { -it / 20 }
                  )
            }
          },
          label = "nexhr_auth_flow_transition",
        ) { snapshot ->
          val snapGate = snapshot.gateState
          val snapFlow = snapshot.flowRoute
          when (snapshot.key) {
            "splash" -> NexAuthSplashScreen()

            "network" -> {
              val err = snapGate as? AuthenticationState.NetworkError ?: return@AnimatedContent
              NexNetworkErrorGateScreen(
                message = err.message,
                retryable = err.retryable,
                onRetry = { resolvedAuthViewModel.retryLastOperation() },
                onLogout = { performLogout(false) },
              )
            }

            "suspended" -> {
              val sus = snapGate as? AuthenticationState.AccountSuspended ?: return@AnimatedContent
              NexAccountBlockedGateScreen(
                title = "Akun Perusahaan Ditangguhkan",
                reason = sus.reason,
                onLogout = { performLogout(false) },
              )
            }

            "revoked" -> {
              val rev = snapGate as? AuthenticationState.MembershipRevoked ?: return@AnimatedContent
              NexAccountBlockedGateScreen(
                title = "Keanggotaan Dicabut",
                reason = rev.reason,
                onLogout = { performLogout(false) },
              )
            }

            "no_tenant" -> {
              val inv = snapGate as? AuthenticationState.InvitationRequired ?: return@AnimatedContent
              NexOnboardingMembershipGateScreen(
                email = inv.email,
                message = inv.message,
                onOpenOnboardingPortal = {
                  resolvedAuthViewModel.selectTab("daftar")
                  showOnboardingPortal = true
                },
                onLogout = { performLogout(false) },
              )
            }

            "verify_email" -> {
              val ver = snapGate as? AuthenticationState.EmailVerificationRequired ?: return@AnimatedContent
              NexEmailVerificationGateScreen(
                email = ver.email,
                readinessLabel = ver.smtpReadiness.label,
                message = ver.message,
                onLogout = { performLogout(false) },
              )
            }

            "tenant_select" -> {
              val sel = snapGate as? AuthenticationState.TenantSelectionRequired ?: return@AnimatedContent
              NexTenantSelectionGateScreen(
                memberships = sel.memberships,
                onSelectTenant = { tid -> resolvedAuthViewModel.switchTenant(tid) },
                onLogout = { performLogout(false) },
              )
            }

            "platform_blocked" -> {
              val blk = snapGate as? AuthenticationState.AuthorizationFailed ?: return@AnimatedContent
              NexAccountBlockedGateScreen(
                title = "Portal Web Only — Diblokir di Android",
                reason = blk.message,
                onLogout = { performLogout(false) },
              )
            }

            "forgot" ->
              NexForgotPasswordScreen(
                initialEmail = forgotInitialEmail,
                isLoading = authUiState.recoveryLoading,
                feedbackMessage = authUiState.recoveryFeedbackMessage,
                isErrorFeedback = authUiState.recoveryFeedbackIsError,
                onSubmitRecovery = { email -> resolvedAuthViewModel.requestRecovery(email) },
                onBackToLogin = {
                  resolvedAuthViewModel.clearRecoveryFeedback()
                  authFlowRoute = AuthFlowRoute.Login
                },
              )

            "reset" -> {
              val token = (snapFlow as? AuthFlowRoute.ResetPassword)?.token
              NexResetPasswordScreen(
                token = token,
                isLoading = authUiState.recoveryLoading,
                feedbackMessage = authUiState.recoveryFeedbackMessage,
                isErrorFeedback = authUiState.recoveryFeedbackIsError,
                onSavePassword = { rawToken, newPw ->
                  resolvedAuthViewModel.completeRecovery(rawToken, newPw)
                },
                onBackToLogin = {
                  resolvedAuthViewModel.clearRecoveryFeedback()
                  authFlowRoute = AuthFlowRoute.Login
                },
              )
            }

            "invitation" -> {
              val token = (snapFlow as? AuthFlowRoute.InvitationAcceptance)?.token
              NexInvitationAcceptanceScreen(
                initialToken = token,
                invitationPreview = authUiState.activeInvitationPreview,
                isLoading = authUiState.invitationLoading,
                feedbackMessage = authUiState.invitationFeedbackMessage,
                isErrorFeedback = authUiState.invitationFeedbackIsError,
                onLookupToken = { raw -> resolvedAuthViewModel.lookupInvitationToken(raw) },
                onAcceptInvitation = { preview ->
                  resolvedAuthViewModel.prepareActivationFromInvitation(preview.token)
                  authFlowRoute = AuthFlowRoute.AccountActivation(preview.token)
                },
                onDeclineInvitation = { preview ->
                  resolvedAuthViewModel.declineInvitation(preview)
                },
                onBackToLogin = {
                  resolvedAuthViewModel.clearInvitationFeedback()
                  authFlowRoute = AuthFlowRoute.Login
                },
              )
            }

            "activation" ->
              NexAccountActivationScreen(
                profilePreview = authUiState.activeActivationPreview,
                isLoading = authUiState.activationLoading,
                feedbackMessage = authUiState.activationFeedbackMessage,
                isErrorFeedback = authUiState.activationFeedbackIsError,
                onActivateAccount = { token, email, newPw ->
                  resolvedAuthViewModel.activateAccountFromInvitation(token, email, newPw) {
                    authFlowRoute = AuthFlowRoute.Login
                  }
                },
                onBack = {
                  resolvedAuthViewModel.clearActivationFeedback()
                  authFlowRoute = AuthFlowRoute.InvitationAcceptance(
                    (snapFlow as? AuthFlowRoute.AccountActivation)?.token,
                  )
                },
              )

            else ->
              NexLoginScreen(
                uiState = authUiState,
                onSignIn = { email, password -> resolvedAuthViewModel.signIn(email, password) },
                onRememberSessionChange = resolvedAuthViewModel::setRememberSession,
                onRequestRecovery = resolvedAuthViewModel::requestRecovery,
                onOpenOnboardingPortal = {
                  resolvedAuthViewModel.selectTab("daftar")
                  showOnboardingPortal = true
                },
                onOpenForgotPassword = { typedEmail ->
                  forgotInitialEmail = typedEmail
                  resolvedAuthViewModel.clearRecoveryFeedback()
                  authFlowRoute = AuthFlowRoute.ForgotPassword
                },
                onOpenInvitationAcceptance = {
                  resolvedAuthViewModel.clearInvitationFeedback()
                  authFlowRoute = AuthFlowRoute.InvitationAcceptance()
                },
              )
          }
        }
      }
    }
  }
}

private data class AuthGateRenderSnapshot(
  val key: String,
  val gateState: AuthenticationState,
  val flowRoute: AuthFlowRoute,
)

@Composable
private fun NexAuthorizedDashboardShell(
  viewModel: NexViewModel,
  authViewModel: UnifiedAuthViewModel,
  authorizedSession: UnifiedAuthSession,
  authorizedRole: NexRole,
  dashboardTarget: NexDashboardTarget,
  requestedRoute: NexProtectedRoute,
  isLiveSupabase: Boolean,
  onClearPendingRoute: () -> Unit,
  onLogout: (Boolean) -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  val sharedSyncQueue = remember { InMemoryOfflineSyncQueue() }
  val liveAttendanceHistoryRepository =
    remember(authViewModel, authorizedSession.activeTenantId) {
      SupabaseAttendanceHistoryRepository(
        tenantIdProvider = { authorizedSession.activeTenantId },
        accessTokenProvider = { authViewModel.currentAccessToken() },
      )
    }
  val attendanceViewModel =
    remember(sharedSyncQueue, liveAttendanceHistoryRepository) {
      AttendanceViewModel(
        historyRepository = liveAttendanceHistoryRepository,
        syncQueue = sharedSyncQueue,
      )
    }
  val liveShiftCalendarRepository =
    remember(authViewModel, authorizedSession.activeTenantId) {
      SupabaseShiftCalendarRepository(
        tenantIdProvider = { authorizedSession.activeTenantId },
        accessTokenProvider = { authViewModel.currentAccessToken() },
      )
    }
  val calendarViewModel =
    remember(liveShiftCalendarRepository, liveAttendanceHistoryRepository) {
      AttendanceCalendarViewModel(
        shiftRepository = liveShiftCalendarRepository,
        historyRepository = liveAttendanceHistoryRepository,
        isPreviewData = false,
      )
    }
  val liveRealtimeClient = remember { SupabaseRealtimeClient() }
  LaunchedEffect(liveRealtimeClient, isLiveSupabase, authorizedSession.activeTenantId) {
    val tenantId = authorizedSession.activeTenantId ?: return@LaunchedEffect
    if (!isLiveSupabase) return@LaunchedEffect
    val balanceRepo = com.example.feature.leave.engine.NexSharedLeaveBalanceRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val schedulingRepo = com.example.feature.scheduling.NexSharedSchedulingRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val calendarRepo = com.example.feature.calendar.NexSharedCalendarRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val planningRepo = com.example.feature.planning.NexSharedWorkforcePlanningRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val analyticsRepo = com.example.feature.analytics.NexSharedAnalyticsRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val perfRepo = com.example.feature.performance.NexSharedPerformanceRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val lndRepo = com.example.feature.lnd.NexSharedLndRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val careerRepo = com.example.feature.career.NexSharedCareerRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val engagementRepo = com.example.feature.engagement.NexSharedEngagementRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val relationsRepo = com.example.feature.relations.NexSharedRelationsRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val documentsRepo = com.example.feature.documents.NexSharedDocumentsRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val complianceRepo = com.example.feature.compliance.NexSharedComplianceRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    val intelligenceRepo = com.example.feature.intelligence.NexSharedIntelligenceRepositoryRegistry.forTenant(
      tenantId = tenantId,
      suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
    )
    launch {
      liveRealtimeClient.connectionState.collect { rtState ->
        balanceRepo.updateRealtimeState(rtState)
        schedulingRepo.updateRealtimeState(rtState)
        calendarRepo.updateRealtimeState(rtState)
        planningRepo.updateRealtimeState(rtState)
        analyticsRepo.updateRealtimeState(rtState)
        perfRepo.updateRealtimeState(rtState)
        lndRepo.updateRealtimeState(rtState)
        careerRepo.updateRealtimeState(rtState)
        engagementRepo.updateRealtimeState(rtState)
        relationsRepo.updateRealtimeState(rtState)
        documentsRepo.updateRealtimeState(rtState)
        complianceRepo.updateRealtimeState(rtState)
        intelligenceRepo.updateRealtimeState(rtState)
      }
    }
    liveRealtimeClient.observeTenantChanges(tenantId) { authViewModel.currentAccessToken() }.collect { change ->
      val actorForSync = com.example.feature.attendance.core.AttendanceActorContext(
        authUserId = authorizedSession.authUserId.ifBlank { uiState.employee.id },
        tenantId = tenantId,
        companyName = uiState.tenant.companyName,
        role = authorizedRole,
        fullName = uiState.employee.fullName,
        employeeId = uiState.employee.id,
        employeeNumber = uiState.employee.nip,
        departmentId = uiState.employee.department,
        branchId = uiState.tenant.branchName,
      )
      when {
        change.table == SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE -> {
          val tsKey = "RESYNC-${System.currentTimeMillis() / 1000L}"
          attendanceViewModel.refresh()
          calendarViewModel.refresh()
          val leaveRepo = com.example.feature.leave.engine.NexSharedLeaveRepositoryRegistry.forTenant(
            tenantId = tenantId,
            suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
          )
          leaveRepo.refreshFromServer(actorForSync)
          balanceRepo.onRealtimeEvent(
            table = change.table,
            eventKey = tsKey,
            actor = actorForSync,
          )
          schedulingRepo.onRealtimeEvent(
            table = change.table,
            eventKey = tsKey,
            actor = actorForSync,
          )
          calendarRepo.onRealtimeEvent(
            table = change.table,
            eventKey = tsKey,
            actor = actorForSync,
          )
          planningRepo.onRealtimeEvent(
            table = change.table,
            eventKey = tsKey,
            actor = actorForSync,
          )
          analyticsRepo.onRealtimeEvent(
            table = change.table,
            eventKey = tsKey,
            actor = actorForSync,
          )
          perfRepo.onRealtimeEvent(
            table = change.table,
            eventKey = tsKey,
            actor = actorForSync,
          )
          lndRepo.onRealtimeEvent(
            table = change.table,
            eventKey = tsKey,
            actor = actorForSync,
          )
          careerRepo.onRealtimeEvent(
            table = change.table,
            eventKey = tsKey,
            actor = actorForSync,
          )
          engagementRepo.onRealtimeEvent(
            table = change.table,
            eventKey = tsKey,
            actor = actorForSync,
          )
          relationsRepo.onRealtimeEvent(
            table = change.table,
            eventKey = tsKey,
            actor = actorForSync,
          )
          documentsRepo.onRealtimeEvent(
            actor = actorForSync,
            table = change.table,
            eventKey = tsKey,
          )
          complianceRepo.onRealtimeEvent(
            actor = actorForSync,
            table = change.table,
            eventKey = tsKey,
          )
          intelligenceRepo.onRealtimeEvent(
            actor = actorForSync,
            table = change.table,
            eventKey = tsKey,
          )
        }
        change.table in setOf(
          "attendance_records", "attendance_events", "attendance_daily_summaries",
          "attendance_corrections", "attendance_exception_records",
          "attendance_clarification_requests",
        ) -> attendanceViewModel.refresh()
        change.table in setOf(
          "shifts", "shift_assignments", "schedule_assignments",
          "schedule_assignment_history", "schedule_exceptions", "work_schedules",
          "holiday_calendars",
        ) -> {
          val evtKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}"
          calendarViewModel.refresh()
          schedulingRepo.onRealtimeEvent(
            table = change.table,
            eventKey = evtKey,
            actor = actorForSync,
          )
          if (change.table in SupabaseRealtimeClient.CALENDAR_TABLES) {
            calendarRepo.onRealtimeEvent(
              table = change.table,
              eventKey = evtKey,
              actor = actorForSync,
            )
          }
        }
        change.table in SupabaseRealtimeClient.SCHEDULING_TABLES -> {
          schedulingRepo.onRealtimeEvent(
            table = change.table,
            eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
            actor = actorForSync,
          )
        }
        change.table in SupabaseRealtimeClient.CALENDAR_TABLES -> {
          calendarRepo.onRealtimeEvent(
            table = change.table,
            eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
            actor = actorForSync,
          )
        }
        change.table in SupabaseRealtimeClient.PLANNING_TABLES -> {
          planningRepo.onRealtimeEvent(
            table = change.table,
            eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
            actor = actorForSync,
          )
        }
        change.table in setOf(
          "leave_requests", "leave_approval_steps", "leave_status_history",
          "leave_transactions", "leave_calendar_entries", "leave_types",
          "leave_policies", "leave_request_attachments",
          "leave_request_balance_references", "leave_accrual_rules",
          "leave_accrual_runs", "leave_policy_activation_history",
        ) -> {
          val leaveRepo = com.example.feature.leave.engine.NexSharedLeaveRepositoryRegistry.forTenant(
            tenantId = tenantId,
            suspendAccessTokenProvider = { authViewModel.currentAccessToken() },
          )
          leaveRepo.refreshFromServer(actorForSync)
          if (change.table in SupabaseRealtimeClient.LEAVE_BALANCE_TABLES) {
            balanceRepo.onRealtimeEvent(
              table = change.table,
              eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
              actor = actorForSync,
            )
          }
        }
      }
      if (change.table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE &&
        (change.table in SupabaseRealtimeClient.ANALYTICS_TABLES ||
          change.table in SupabaseRealtimeClient.ANALYTICS_SOURCE_TABLES)
      ) {
        analyticsRepo.onRealtimeEvent(
          table = change.table,
          eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
          actor = actorForSync,
        )
      }
      if (change.table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE &&
        change.table in SupabaseRealtimeClient.PERFORMANCE_TABLES
      ) {
        perfRepo.onRealtimeEvent(
          table = change.table,
          eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
          actor = actorForSync,
        )
      }
      if (change.table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE &&
        change.table in SupabaseRealtimeClient.LND_TABLES
      ) {
        lndRepo.onRealtimeEvent(
          table = change.table,
          eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
          actor = actorForSync,
        )
      }
      if (change.table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE &&
        change.table in SupabaseRealtimeClient.CAREER_TABLES
      ) {
        careerRepo.onRealtimeEvent(
          table = change.table,
          eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
          actor = actorForSync,
        )
      }
      if (change.table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE &&
        change.table in SupabaseRealtimeClient.ENGAGEMENT_TABLES
      ) {
        engagementRepo.onRealtimeEvent(
          table = change.table,
          eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
          actor = actorForSync,
        )
      }
      if (change.table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE &&
        change.table in SupabaseRealtimeClient.RELATIONS_TABLES
      ) {
        relationsRepo.onRealtimeEvent(
          table = change.table,
          eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
          actor = actorForSync,
        )
      }
      if (change.table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE &&
        change.table in SupabaseRealtimeClient.DOCUMENTS_TABLES
      ) {
        documentsRepo.onRealtimeEvent(
          actor = actorForSync,
          table = change.table,
          eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
        )
      }
      if (change.table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE &&
        change.table in SupabaseRealtimeClient.COMPLIANCE_TABLES
      ) {
        complianceRepo.onRealtimeEvent(
          actor = actorForSync,
          table = change.table,
          eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
        )
      }
      if (change.table != SupabaseRealtimeClient.RECONNECT_RESYNC_TABLE &&
        (change.table in SupabaseRealtimeClient.INTELLIGENCE_TABLES ||
          change.table in SupabaseRealtimeClient.ANALYTICS_SOURCE_TABLES)
      ) {
        intelligenceRepo.onRealtimeEvent(
          actor = actorForSync,
          table = change.table,
          eventKey = "${change.table}|${change.event}|${change.commitTimestamp.orEmpty()}",
        )
      }
    }
  }
  DisposableEffect(liveRealtimeClient) {
    onDispose { liveRealtimeClient.close() }
  }
  val liveOvertimeRepository =
    remember(authViewModel, authorizedSession.activeTenantId) {
      SupabaseOvertimeRepository(
        tenantIdProvider = { authorizedSession.activeTenantId },
        accessTokenProvider = { authViewModel.currentAccessToken() },
      )
    }
  val overtimeViewModel =
    remember(liveOvertimeRepository, liveShiftCalendarRepository) {
      OvertimeViewModel(
        overtimeRepository = liveOvertimeRepository,
        shiftRepository = liveShiftCalendarRepository,
      )
    }
  val correctionViewModel =
    remember(sharedSyncQueue) {
      AttendanceCorrectionViewModel(
        correctionRepository = PreviewAttendanceCorrectionRepository(sharedSyncQueue),
        historyRepository = PreviewAttendanceHistoryRepository(),
      )
    }
  val leaveViewModel =
    remember {
      LeaveViewModel(repository = PreviewLeaveRepository())
    }
  val inboxViewModel =
    remember {
      InboxViewModel(
        notificationRepository = PreviewNotificationRepository(),
        announcementRepository = PreviewAnnouncementRepository(),
      )
    }
  val profileViewModel = remember { ProfileViewModel() }
  val supervisorViewModel = remember { SupervisorViewModel() }
  val managerViewModel = remember { ManagerViewModel() }
  val hrViewModel = remember { HrViewModel() }
  // Preview repository is instantiated only in non-live development mode.
  val payrollViewModel =
    remember(isLiveSupabase) {
      if (isLiveSupabase) null
      else PayrollViewModel(
        repository = PreviewPayrollRepository(),
        initialContext = PreviewPayrollRepository.createPreviewContext(),
        allowPersonaSimulation = true,
      )
    }
  val tenantViewModel = remember { TenantViewModel() }

  val inboxUiState by inboxViewModel.uiState.collectAsStateWithLifecycle()
  val leaveUiState by leaveViewModel.uiState.collectAsStateWithLifecycle()
  var showExperienceHub by remember { mutableStateOf(false) }
  var experienceInitialTab by remember { mutableStateOf("hari_ini") }
  var showEmployeeWorkflowHub by remember { mutableStateOf(false) }
  var showEmployeeExceptionHub by remember { mutableStateOf(false) }
  var showEmployeeLeaveHub by remember { mutableStateOf(false) }
  var showEmployeeSchedulingHub by remember { mutableStateOf(false) }
  var showEmployeeCalendarHub by remember { mutableStateOf(false) }
  var showEmployeePerformanceHub by remember { mutableStateOf(false) }
  var showEmployeeLndHub by remember { mutableStateOf(false) }
  var showEmployeeCareerHub by remember { mutableStateOf(false) }
  var showEmployeeEngagementHub by remember { mutableStateOf(false) }
  var showEmployeeRelationsHub by remember { mutableStateOf(false) }
  var showEmployeeDocumentsHub by remember { mutableStateOf(false) }
  var showEmployeeComplianceHub by remember { mutableStateOf(false) }
  var showGeofenceVerificationScreen by remember { mutableStateOf(false) }

  LaunchedEffect(authorizedSession.sessionId, authorizedSession.activeTenantId, authorizedRole) {
    viewModel.applyAuthorizedSession(authorizedSession, isLiveSupabase)
  }

  LaunchedEffect(authorizedSession.sessionId, authorizedSession.expiresAtEpochMs) {
    val remainingMs = authorizedSession.expiresAtEpochMs - System.currentTimeMillis()
    if (remainingMs in 0L..604_800_000L) {
      kotlinx.coroutines.delay(remainingMs + 50L)
      authViewModel.validateActiveSessionStillValid()
    }
  }

  LaunchedEffect(requestedRoute, authorizedRole) {
    when (requestedRoute) {
      NexProtectedRoute.ATTENDANCE -> {
        viewModel.selectPreviewRole(NexRole.EMPLOYEE)
        viewModel.selectBottomTab(NexBottomNavTab.ABSENSI)
        onClearPendingRoute()
      }
      NexProtectedRoute.ATTENDANCE_EXCEPTIONS -> {
        viewModel.selectPreviewRole(NexRole.EMPLOYEE)
        showEmployeeExceptionHub = true
        onClearPendingRoute()
      }
      NexProtectedRoute.LEAVE -> {
        viewModel.selectPreviewRole(NexRole.EMPLOYEE)
        viewModel.selectBottomTab(NexBottomNavTab.CUTI)
        onClearPendingRoute()
      }
      NexProtectedRoute.INBOX -> {
        viewModel.selectPreviewRole(NexRole.EMPLOYEE)
        viewModel.selectBottomTab(NexBottomNavTab.MASUK)
        onClearPendingRoute()
      }
      NexProtectedRoute.PROFILE -> {
        viewModel.selectPreviewRole(NexRole.EMPLOYEE)
        viewModel.selectBottomTab(NexBottomNavTab.PROFIL)
        onClearPendingRoute()
      }
      NexProtectedRoute.SUPERVISOR_WORKSPACE -> {
        if (NexAuthRouteGuard.canSwitchViewRole(authorizedRole, NexRole.SUPERVISOR)) {
          viewModel.selectPreviewRole(NexRole.SUPERVISOR)
        }
        onClearPendingRoute()
      }
      NexProtectedRoute.MANAGER_WORKSPACE -> {
        val targetMgr =
          if (authorizedRole == NexRole.BRANCH_MANAGER) NexRole.BRANCH_MANAGER else NexRole.DEPARTMENT_MANAGER
        if (NexAuthRouteGuard.canSwitchViewRole(authorizedRole, targetMgr)) {
          viewModel.selectPreviewRole(targetMgr)
        }
        onClearPendingRoute()
      }
      NexProtectedRoute.HR_WORKSPACE -> {
        val targetHr = if (authorizedRole == NexRole.HR_MANAGER) NexRole.HR_MANAGER else NexRole.HR_ADMIN
        if (NexAuthRouteGuard.canSwitchViewRole(authorizedRole, targetHr)) {
          viewModel.selectPreviewRole(targetHr)
        }
        onClearPendingRoute()
      }
      NexProtectedRoute.PAYROLL_WORKSPACE -> {
        val targetPay = if (authorizedRole == NexRole.FINANCE) NexRole.FINANCE else NexRole.PAYROLL_ADMIN
        if (NexAuthRouteGuard.canSwitchViewRole(authorizedRole, targetPay)) {
          viewModel.selectPreviewRole(targetPay)
        }
        onClearPendingRoute()
      }
      NexProtectedRoute.TENANT_ADMIN_CONSOLE,
      NexProtectedRoute.DASHBOARD_HOME,
      NexProtectedRoute.PLATFORM_ADMIN_WEB_ONLY,
      -> Unit
    }
  }

  val guardedSelectRole: (NexRole) -> Unit = { targetRole ->
    if (NexAuthRouteGuard.canSwitchViewRole(authorizedRole, targetRole)) {
      viewModel.selectPreviewRole(targetRole)
    } else {
      viewModel.showMessage(
        "Akses ditolak: peran resmi Anda (${authorizedRole.displayName}) tidak mengizinkan eskalasi ke ${targetRole.displayName}.",
      )
    }
  }

  val guardedApplyAuthorizedContext: (String, String, NexRole) -> Unit = { tenantId, companyName, targetRole ->
    if (NexAuthRouteGuard.canSwitchViewRole(authorizedRole, targetRole)) {
      viewModel.applyAuthorizedTenantContext(tenantId, companyName, targetRole)
    } else {
      viewModel.showMessage(
        "Akses ditolak: peran ${targetRole.displayName} tidak diizinkan untuk sesi ini.",
      )
    }
  }

  val effectiveRole =
    if (NexAuthRouteGuard.canSwitchViewRole(authorizedRole, uiState.selectedPreviewRole)) {
      uiState.selectedPreviewRole
    } else {
      authorizedRole
    }

  val openPersonalAttendanceHistory: () -> Unit = {
    viewModel.selectPreviewRole(NexRole.EMPLOYEE)
    viewModel.setAttendanceTab("riwayat")
    viewModel.selectBottomTab(NexBottomNavTab.ABSENSI)
  }

  val effectiveTarget =
    if (effectiveRole == authorizedRole && requestedRoute == NexProtectedRoute.DASHBOARD_HOME) {
      dashboardTarget
    } else {
      NexAuthRouteGuard.dashboardTargetForRole(effectiveRole)
    }

  when (effectiveTarget) {
    NexDashboardTarget.BLOCKED_WEB_ONLY -> {
      NexAccountBlockedGateScreen(
        title = "Portal Web Only — Diblokir di Android",
        reason = "Platform Super Admin hanya tersedia pada portal web terpisah.",
        onLogout = { onLogout(false) },
      )
      return
    }

    NexDashboardTarget.TENANT_OWNER_DASHBOARD -> {
      LaunchedEffect(effectiveRole) {
        tenantViewModel.applyRoleContext(effectiveRole)
      }
      TenantAppShell(
        tenantViewModel = tenantViewModel,
        profileViewModel = profileViewModel,
        nexUiState = uiState,
        onSelectProfileTab = viewModel::setProfileTab,
        onOpenProfileSub = viewModel::openProfileSub,
        onCloseProfileSub = viewModel::closeProfileSub,
        onSelectRole = guardedSelectRole,
        onOpenUiStatePicker = { viewModel.openHomeModal(HomeModalDestination.UI_STATE_PICKER) },
        onOpenServices = viewModel::openHomeModal,
        onShowEmployeeMessage = viewModel::showMessage,
        onSwitchToRole = guardedSelectRole,
        onStartPersonalAttendance = viewModel::startAttendanceVerification,
        onOpenPersonalAttendanceHistory = openPersonalAttendanceHistory,
        onApplyAuthorizedContext = guardedApplyAuthorizedContext,
        onLogout = onLogout,
        authViewModel = authViewModel,
      )
      SharedShellOverlays(viewModel = viewModel, uiState = uiState)
      return
    }

    NexDashboardTarget.PAYROLL_DASHBOARD -> {
      if (isLiveSupabase) {
        // Fail closed: payroll currently has no authenticated Supabase repository.
        // Never expose PreviewPayrollRepository data in a live tenant session.
        NexAccessDeniedScreen(
          title = "Payroll Live Belum Terintegrasi",
          reason = "Modul Payroll Android belum memiliki repository Supabase end-to-end. Data pratinjau dan persona simulasi dinonaktifkan pada sesi tenant live untuk mencegah data sintetis tampil sebagai data perusahaan.",
          canReturnToAuthorizedHome = true,
          onReturnAuthorizedHome = onClearPendingRoute,
          onLogout = { onLogout(false) },
        )
      } else {
        // Keep preview persona context aligned with the authenticated test/development role.
        LaunchedEffect(effectiveRole) {
          requireNotNull(payrollViewModel).syncFromRole(effectiveRole)
        }
        PayrollAppShell(
          payrollViewModel = requireNotNull(payrollViewModel) { "Preview payroll VM must not be used in live mode." },
          profileViewModel = profileViewModel,
          nexUiState = uiState,
          onSelectProfileTab = viewModel::setProfileTab,
          onOpenProfileSub = viewModel::openProfileSub,
          onCloseProfileSub = viewModel::closeProfileSub,
          onSelectRole = guardedSelectRole,
          onOpenUiStatePicker = { viewModel.openHomeModal(HomeModalDestination.UI_STATE_PICKER) },
          onOpenServices = viewModel::openHomeModal,
          onShowEmployeeMessage = viewModel::showMessage,
          onSwitchToRole = guardedSelectRole,
          onStartPersonalAttendance = viewModel::startAttendanceVerification,
          onOpenPersonalAttendanceHistory = openPersonalAttendanceHistory,
          onApplyAuthorizedContext = guardedApplyAuthorizedContext,
          onLogout = onLogout,
          authViewModel = authViewModel,
        )
      }
      SharedShellOverlays(viewModel = viewModel, uiState = uiState)
      return
    }

    NexDashboardTarget.HR_DASHBOARD -> {
      LaunchedEffect(effectiveRole) {
        hrViewModel.applyRoleContext(effectiveRole)
      }
      HrAppShell(
        hrViewModel = hrViewModel,
        profileViewModel = profileViewModel,
        nexUiState = uiState,
        onSelectProfileTab = viewModel::setProfileTab,
        onOpenProfileSub = viewModel::openProfileSub,
        onCloseProfileSub = viewModel::closeProfileSub,
        onSelectRole = guardedSelectRole,
        onOpenUiStatePicker = { viewModel.openHomeModal(HomeModalDestination.UI_STATE_PICKER) },
        onOpenServices = viewModel::openHomeModal,
        onShowEmployeeMessage = viewModel::showMessage,
        onSwitchToRole = guardedSelectRole,
        onStartPersonalAttendance = viewModel::startAttendanceVerification,
        onOpenPersonalAttendanceHistory = openPersonalAttendanceHistory,
        onApplyAuthorizedContext = guardedApplyAuthorizedContext,
        onLogout = onLogout,
        authViewModel = authViewModel,
      )
      SharedShellOverlays(viewModel = viewModel, uiState = uiState)
      return
    }

    NexDashboardTarget.MANAGER_DASHBOARD -> {
      ManagerAppShell(
        managerViewModel = managerViewModel,
        profileViewModel = profileViewModel,
        nexUiState = uiState,
        onSelectProfileTab = viewModel::setProfileTab,
        onOpenProfileSub = viewModel::openProfileSub,
        onCloseProfileSub = viewModel::closeProfileSub,
        onSelectRole = guardedSelectRole,
        onOpenUiStatePicker = { viewModel.openHomeModal(HomeModalDestination.UI_STATE_PICKER) },
        onOpenServices = viewModel::openHomeModal,
        onShowEmployeeMessage = viewModel::showMessage,
        onSwitchToRole = guardedSelectRole,
        onStartPersonalAttendance = viewModel::startAttendanceVerification,
        onOpenPersonalAttendanceHistory = openPersonalAttendanceHistory,
        onApplyAuthorizedContext = guardedApplyAuthorizedContext,
        onLogout = onLogout,
        authViewModel = authViewModel,
      )
      SharedShellOverlays(viewModel = viewModel, uiState = uiState)
      return
    }

    NexDashboardTarget.SUPERVISOR_DASHBOARD -> {
      SupervisorAppShell(
        supervisorViewModel = supervisorViewModel,
        profileViewModel = profileViewModel,
        nexUiState = uiState,
        onSelectProfileTab = viewModel::setProfileTab,
        onOpenProfileSub = viewModel::openProfileSub,
        onCloseProfileSub = viewModel::closeProfileSub,
        onSelectRole = guardedSelectRole,
        onOpenUiStatePicker = { viewModel.openHomeModal(HomeModalDestination.UI_STATE_PICKER) },
        onOpenServices = viewModel::openHomeModal,
        onShowEmployeeMessage = viewModel::showMessage,
        onOpenAnnouncements = {
          viewModel.selectPreviewRole(NexRole.EMPLOYEE)
          viewModel.setInboxTab("pengumuman")
          viewModel.selectBottomTab(NexBottomNavTab.MASUK)
        },
        onSwitchToEmployeeMode = { viewModel.selectPreviewRole(NexRole.EMPLOYEE) },
        onStartPersonalAttendance = viewModel::startAttendanceVerification,
        onOpenPersonalAttendanceHistory = openPersonalAttendanceHistory,
        onApplyAuthorizedContext = guardedApplyAuthorizedContext,
        onLogout = onLogout,
        authViewModel = authViewModel,
      )
      SharedShellOverlays(viewModel = viewModel, uiState = uiState)
      return
    }

    NexDashboardTarget.EMPLOYEE_DASHBOARD -> Unit
  }

  LaunchedEffect(uiState.snackbarMessage) {
    val message = uiState.snackbarMessage
    if (message != null) {
      snackbarHostState.showSnackbar(message)
      viewModel.clearSnackbar()
    }
  }

  BackHandler(enabled = uiState.currentTab != NexBottomNavTab.BERANDA && uiState.profileSubDestination.name == "NONE") {
    viewModel.selectBottomTab(NexBottomNavTab.BERANDA)
  }

  Scaffold(
    modifier = Modifier.fillMaxSize().background(NexColors.Surface).statusBarsPadding(),
    containerColor = NexColors.Background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) { data -> NexSnackbar(data) } },
    bottomBar = {
      NexBottomNavigation(
        currentTab = uiState.currentTab,
        unreadInboxCount = inboxUiState.unreadCount,
        onSelectTab = viewModel::selectBottomTab,
      )
    },
  ) { innerPadding ->
    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      Crossfade(targetState = uiState.currentTab, label = "nexhr_tab_crossfade") { tab ->
        when (tab) {
          NexBottomNavTab.BERANDA -> {
            val annualLeave = leaveUiState.summaryBalances.firstOrNull()
            EmployeeHomeScreen(
              uiState = uiState,
              onNavigateTab = viewModel::selectBottomTab,
              onStartAttendanceAction = viewModel::startAttendanceVerification,
              onOpenHomeModal = viewModel::openHomeModal,
              onOpenProfileSub = viewModel::openProfileSub,
              onRetry = viewModel::refreshData,
              unreadInboxCount = inboxUiState.unreadCount,
              annualLeaveAvailable = annualLeave?.availableBalance?.toInt(),
              annualLeaveTotal = annualLeave?.totalQuota?.toInt(),
              onOpenExperienceHub = {
                experienceInitialTab = "hari_ini"
                showExperienceHub = true
              },
              onOpenSmartSearch = {
                experienceInitialTab = "cari"
                showExperienceHub = true
              },
            )
          }

          NexBottomNavTab.ABSENSI ->
            AbsensiScreen(
              uiState = uiState,
              onSelectTab = viewModel::setAttendanceTab,
              onOpenVerification = viewModel::openVerificationSheet,
              onRefresh = viewModel::refreshData,
              onOpenServices = viewModel::openHomeModal,
              onShowMessage = viewModel::showMessage,
              attendanceViewModel = attendanceViewModel,
              calendarViewModel = calendarViewModel,
              overtimeViewModel = overtimeViewModel,
              correctionViewModel = correctionViewModel,
              onOpenExceptionHub = { showEmployeeExceptionHub = true },
              onOpenGeofenceVerification = { showGeofenceVerificationScreen = true },
            )

          NexBottomNavTab.CUTI ->
            LeaveScreen(
              selectedTabId = uiState.leaveTabId,
              dataViewState = uiState.dataViewState,
              onSelectTab = viewModel::setLeaveTab,
              onRefresh = viewModel::refreshData,
              onOpenServices = viewModel::openHomeModal,
              onShowMessage = viewModel::showMessage,
              leaveViewModel = leaveViewModel,
              onOpenEnterpriseLeaveHub = { showEmployeeLeaveHub = true },
            )

          NexBottomNavTab.MASUK ->
            EmployeeInboxScreen(
              selectedTabId = uiState.inboxTabId,
              dataViewState = uiState.dataViewState,
              onSelectTab = viewModel::setInboxTab,
              onRefresh = viewModel::refreshData,
              onOpenServices = viewModel::openHomeModal,
              onShowMessage = viewModel::showMessage,
              inboxViewModel = inboxViewModel,
              onNavigateTarget = { target ->
                when (target) {
                  NotificationTarget.Payslip -> viewModel.openHomeModal(HomeModalDestination.PAYSLIP)
                  is NotificationTarget.LeaveDetail -> {
                    viewModel.setLeaveTab("riwayat")
                    viewModel.selectBottomTab(NexBottomNavTab.CUTI)
                  }
                  NotificationTarget.AttendanceOverview -> {
                    viewModel.setAttendanceTab("ringkasan")
                    viewModel.selectBottomTab(NexBottomNavTab.ABSENSI)
                  }
                  NotificationTarget.OvertimeTab -> {
                    viewModel.setAttendanceTab("lembur")
                    viewModel.selectBottomTab(NexBottomNavTab.ABSENSI)
                  }
                  NotificationTarget.CorrectionTab -> {
                    viewModel.setAttendanceTab("koreksi")
                    viewModel.selectBottomTab(NexBottomNavTab.ABSENSI)
                  }
                  is NotificationTarget.DocumentCenter -> {
                    viewModel.selectBottomTab(NexBottomNavTab.PROFIL)
                    viewModel.openProfileSub(ProfileSubDestination.DOCUMENTS)
                  }
                  NotificationTarget.Profile -> viewModel.selectBottomTab(NexBottomNavTab.PROFIL)
                  is NotificationTarget.AnnouncementDetail -> viewModel.setInboxTab("pengumuman")
                  NotificationTarget.OkrModal -> viewModel.openHomeModal(HomeModalDestination.OKR)
                  NotificationTarget.Benefits -> {
                    viewModel.selectBottomTab(NexBottomNavTab.PROFIL)
                    viewModel.openProfileSub(ProfileSubDestination.BENEFITS)
                  }
                  NotificationTarget.None -> Unit
                }
              },
            )

          NexBottomNavTab.PROFIL ->
            androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxSize()) {
              androidx.compose.material3.Surface(
                color = NexColors.Surface,
                tonalElevation = 0.dp,
              ) {
                androidx.compose.foundation.layout.Row(
                  modifier = Modifier
                    .horizontalScroll(androidx.compose.foundation.rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                  androidx.compose.material3.TextButton(
                    onClick = { showEmployeeSchedulingHub = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("emp_open_scheduling_hub_btn"),
                  ) {
                    androidx.compose.material3.Text(
                      "Penjadwalan & Tukar Shift",
                      color = NexColors.PrimaryDark,
                    )
                  }
                  androidx.compose.material3.TextButton(
                    onClick = { showEmployeeCalendarHub = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("emp_open_calendar_hub_btn"),
                  ) {
                    androidx.compose.material3.Text(
                      "Kalender & Libur",
                      color = NexColors.PrimaryDark,
                    )
                  }
                  androidx.compose.material3.TextButton(
                    onClick = { showEmployeePerformanceHub = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("emp_open_performance_hub_btn"),
                  ) {
                    androidx.compose.material3.Text(
                      "Kinerja & KPI",
                      color = NexColors.PrimaryDark,
                    )
                  }
                  androidx.compose.material3.TextButton(
                    onClick = { showEmployeeLndHub = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("emp_open_lnd_hub_btn"),
                  ) {
                    androidx.compose.material3.Text(
                      "Pelatihan & L&D",
                      color = NexColors.PrimaryDark,
                    )
                  }
                  androidx.compose.material3.TextButton(
                    onClick = { showEmployeeCareerHub = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("emp_open_career_hub_btn"),
                  ) {
                    androidx.compose.material3.Text(
                      "Karier & Suksesi",
                      color = NexColors.PrimaryDark,
                    )
                  }
                  androidx.compose.material3.TextButton(
                    onClick = { showEmployeeEngagementHub = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("emp_open_engagement_hub_btn"),
                  ) {
                    androidx.compose.material3.Text(
                      "Engagement",
                      color = NexColors.PrimaryDark,
                    )
                  }
                  androidx.compose.material3.TextButton(
                    onClick = { showEmployeeRelationsHub = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("emp_open_relations_hub_btn"),
                  ) {
                    androidx.compose.material3.Text(
                      "Relasi & Kasus",
                      color = NexColors.PrimaryDark,
                    )
                  }
                  androidx.compose.material3.TextButton(
                    onClick = { showEmployeeDocumentsHub = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("emp_open_documents_hub_btn"),
                  ) {
                    androidx.compose.material3.Text(
                      "Dokumen",
                      color = NexColors.PrimaryDark,
                    )
                  }
                  androidx.compose.material3.TextButton(
                    onClick = { showEmployeeComplianceHub = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("emp_open_compliance_hub_btn"),
                  ) {
                    androidx.compose.material3.Text(
                      "Kepatuhan",
                      color = NexColors.PrimaryDark,
                    )
                  }
                }
              }
              EmployeeProfileScreen(
                nexUiState = uiState,
                profileViewModel = profileViewModel,
                onSelectTab = viewModel::setProfileTab,
                onOpenSub = viewModel::openProfileSub,
                onCloseSub = viewModel::closeProfileSub,
                onSelectRole = guardedSelectRole,
                onOpenUiStatePicker = { viewModel.openHomeModal(HomeModalDestination.UI_STATE_PICKER) },
                onRefresh = viewModel::refreshData,
                onOpenServices = viewModel::openHomeModal,
                onShowMessage = viewModel::showMessage,
                onApplyAuthorizedContext = guardedApplyAuthorizedContext,
                onLogout = onLogout,
                authViewModel = authViewModel,
              )
            }
        }
      }
    }
  }

  SharedShellOverlays(
    viewModel = viewModel,
    uiState = uiState,
    onOpenExceptionHub = { showEmployeeExceptionHub = true },
  )

  if (showExperienceHub) {
    ExperienceHubScreen(
      context =
        ExperienceContext(
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          actorEmployeeId = uiState.employee.id,
          actorName = uiState.employee.fullName,
          role = NexRole.EMPLOYEE,
          branchName = uiState.tenant.branchName,
          departmentName = uiState.employee.department,
          position = uiState.employee.position,
          employmentStatus = uiState.employee.employmentStatus,
          workScheduleLabel = uiState.shift.displayLabel,
        ),
      initialTab = experienceInitialTab,
      onNavigateTarget = { target ->
        showExperienceHub = false
        when (target) {
          ExperienceRouteTarget.ATTENDANCE -> viewModel.selectBottomTab(NexBottomNavTab.ABSENSI)
          ExperienceRouteTarget.TEAM_OVERTIME -> {
            viewModel.setAttendanceTab("lembur")
            viewModel.selectBottomTab(NexBottomNavTab.ABSENSI)
          }
          ExperienceRouteTarget.LEAVE -> viewModel.selectBottomTab(NexBottomNavTab.CUTI)
          ExperienceRouteTarget.PAYSLIP -> viewModel.openHomeModal(HomeModalDestination.PAYSLIP)
          ExperienceRouteTarget.DOCUMENTS -> {
            viewModel.selectBottomTab(NexBottomNavTab.PROFIL)
            viewModel.openProfileSub(ProfileSubDestination.DOCUMENTS)
          }
          ExperienceRouteTarget.WORKFLOW_APPROVALS -> showEmployeeWorkflowHub = true
          ExperienceRouteTarget.HR_CONTRACTS ->
            viewModel.showMessage("Tinjauan kontrak HR tersedia pada mode peran HR Admin / HR Manager.")
          ExperienceRouteTarget.PAYROLL_RUN ->
            viewModel.showMessage("Jadwal & eksekusi payroll tersedia pada mode peran Payroll & Finance.")
          ExperienceRouteTarget.TENANT_SECURITY ->
            viewModel.showMessage("Keamanan & langganan tenant tersedia pada mode peran Tenant Owner / Admin.")
          ExperienceRouteTarget.SELF_SERVICE_FORM -> {
            experienceInitialTab = "layanan"
            showExperienceHub = true
          }
          ExperienceRouteTarget.HELP_CENTER -> {
            experienceInitialTab = "cari"
            showExperienceHub = true
          }
          ExperienceRouteTarget.JOURNEY -> {
            experienceInitialTab = "dokumen_journey"
            showExperienceHub = true
          }
        }
      },
      onBack = { showExperienceHub = false },
    )
  }

  if (showEmployeeWorkflowHub) {
    WorkflowHubScreen(
      context =
        WorkflowContext(
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          actorEmployeeId = uiState.employee.id,
          actorName = uiState.employee.fullName,
          role = NexRole.EMPLOYEE,
        ),
      onBack = { showEmployeeWorkflowHub = false },
    )
  }

  if (showEmployeeExceptionHub) {
    AttendanceExceptionHubHost(
      actor =
        AttendanceActorContext(
          authUserId = uiState.employee.id,
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      onBack = { showEmployeeExceptionHub = false },
    )
  }

  if (showEmployeeLeaveHub) {
    com.example.feature.leave.presentation.hub.LeaveManagementHubHost(
      actor =
        AttendanceActorContext(
          authUserId = uiState.employee.id,
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      accessTokenProvider = { authViewModel.currentAccessToken() },
      onBack = { showEmployeeLeaveHub = false },
    )
  }

  if (showEmployeeSchedulingHub) {
    com.example.feature.scheduling.ui.WorkforceSchedulingHubHost(
      actor =
        AttendanceActorContext(
          authUserId = authorizedSession.authUserId.ifBlank { uiState.employee.id },
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      accessTokenProvider = { authViewModel.currentAccessToken() },
      onBack = { showEmployeeSchedulingHub = false },
    )
  }

  if (showEmployeeCalendarHub) {
    com.example.feature.calendar.ui.HolidayAvailabilityHubHost(
      actor =
        AttendanceActorContext(
          authUserId = authorizedSession.authUserId.ifBlank { uiState.employee.id },
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      accessTokenProvider = { authViewModel.currentAccessToken() },
      onBack = { showEmployeeCalendarHub = false },
    )
  }

  if (showEmployeePerformanceHub) {
    com.example.feature.performance.ui.PerformanceHubHost(
      actor =
        AttendanceActorContext(
          authUserId = authorizedSession.authUserId.ifBlank { uiState.employee.id },
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      accessTokenProvider = { authViewModel.currentAccessToken() },
      onBack = { showEmployeePerformanceHub = false },
    )
  }

  if (showEmployeeLndHub) {
    com.example.feature.lnd.ui.LndHubHost(
      actor =
        AttendanceActorContext(
          authUserId = authorizedSession.authUserId.ifBlank { uiState.employee.id },
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      accessTokenProvider = { authViewModel.currentAccessToken() },
      onBack = { showEmployeeLndHub = false },
    )
  }

  if (showEmployeeCareerHub) {
    com.example.feature.career.ui.CareerHubHost(
      actor =
        AttendanceActorContext(
          authUserId = authorizedSession.authUserId.ifBlank { uiState.employee.id },
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      accessTokenProvider = { authViewModel.currentAccessToken() },
      onBack = { showEmployeeCareerHub = false },
    )
  }

  if (showEmployeeEngagementHub) {
    com.example.feature.engagement.ui.EngagementHubHost(
      actor =
        AttendanceActorContext(
          authUserId = authorizedSession.authUserId.ifBlank { uiState.employee.id },
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      accessTokenProvider = { authViewModel.currentAccessToken() },
      onBack = { showEmployeeEngagementHub = false },
    )
  }

  if (showEmployeeRelationsHub) {
    com.example.feature.relations.ui.RelationsHubHost(
      actor =
        AttendanceActorContext(
          authUserId = authorizedSession.authUserId.ifBlank { uiState.employee.id },
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      accessTokenProvider = { authViewModel.currentAccessToken() },
      onBack = { showEmployeeRelationsHub = false },
    )
  }

  if (showEmployeeDocumentsHub) {
    com.example.feature.documents.ui.DocumentsHubHost(
      actor =
        AttendanceActorContext(
          authUserId = authorizedSession.authUserId.ifBlank { uiState.employee.id },
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      accessTokenProvider = { authViewModel.currentAccessToken() },
      onBack = { showEmployeeDocumentsHub = false },
    )
  }

  if (showEmployeeComplianceHub) {
    com.example.feature.compliance.ui.ComplianceHubHost(
      actor =
        AttendanceActorContext(
          authUserId = authorizedSession.authUserId.ifBlank { uiState.employee.id },
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      accessTokenProvider = { authViewModel.currentAccessToken() },
      onBack = { showEmployeeComplianceHub = false },
    )
  }

  if (showGeofenceVerificationScreen) {
    val isCheckOut = uiState.attendanceStatus == com.example.feature.dashboard.domain.AttendanceStatus.CHECKED_IN
    val isAlreadyCompleted =
      uiState.attendanceStatus == com.example.feature.dashboard.domain.AttendanceStatus.CHECKED_OUT ||
        uiState.attendanceStatus == com.example.feature.dashboard.domain.AttendanceStatus.PENDING_VERIFICATION
    val completionReason =
      when (uiState.attendanceStatus) {
        com.example.feature.dashboard.domain.AttendanceStatus.CHECKED_OUT ->
          "Check-in (${uiState.checkInTimeLabel}) & check-out (${uiState.checkOutTimeLabel}) hari ini sudah selesai."
        com.example.feature.dashboard.domain.AttendanceStatus.PENDING_VERIFICATION ->
          "Transaksi absensi sebelumnya sedang menunggu tinjauan HR/validasi server."
        else -> null
      }
    val startMin = parseShiftMinutes(uiState.shift.startTimeLabel, defaultMinutes = 9 * 60)
    val endMin = parseShiftMinutes(uiState.shift.endTimeLabel, defaultMinutes = 17 * 60 + 30)
    EmployeeGeofenceVerificationHost(
      actor =
        AttendanceActorContext(
          authUserId = uiState.employee.id,
          tenantId = uiState.tenant.id,
          companyName = uiState.tenant.companyName,
          role = NexRole.EMPLOYEE,
          fullName = uiState.employee.fullName,
          employeeId = uiState.employee.id,
          employeeNumber = uiState.employee.nip,
          departmentId = uiState.employee.department,
          branchId = uiState.tenant.branchName,
        ),
      workplace = uiState.workplace,
      isCheckOut = isCheckOut,
      shift =
        com.example.feature.attendance.core.AttendanceShiftSnapshot(
          shiftId = uiState.shift.id,
          tenantId = uiState.tenant.id,
          shiftName = uiState.shift.name,
          startMinuteOfDay = startMin,
          endMinuteOfDay = endMin,
        ),
      isAttendanceAlreadyCompleted = isAlreadyCompleted,
      attendanceCompletedReason = completionReason,
      onAttendanceVerified = { evidence, evaluation ->
        viewModel.recordGeofenceAttendanceResult(
          isCheckOut = isCheckOut,
          evidence = evidence,
          evaluation = evaluation,
        )
      },
      onBack = { showGeofenceVerificationScreen = false },
    )
  }
}

private fun parseShiftMinutes(label: String, defaultMinutes: Int): Int {
  val parts = label.trim().split(":")
  if (parts.size != 2) return defaultMinutes
  val h = parts[0].toIntOrNull() ?: return defaultMinutes
  val m = parts[1].toIntOrNull() ?: return defaultMinutes
  return if (h in 0..23 && m in 0..59) h * 60 + m else defaultMinutes
}

@Composable
private fun SharedShellOverlays(
  viewModel: NexViewModel,
  uiState: com.example.feature.employee.presentation.NexUiState,
  onOpenExceptionHub: () -> Unit = {},
) {
  if (uiState.showVerificationSheet) {
    AttendanceVerificationBottomSheet(
      uiState = uiState,
      onDismiss = viewModel::dismissVerificationSheet,
      onLocationEvidenceUpdated = { evidence -> viewModel.updateLocationEvidence(evidence, isLiveGps = true) },
      onSelfieCaptured = viewModel::onSelfieCaptured,
      onConfirmSubmit = viewModel::submitVerifiedAttendance,
      onSelfieCapturedResult = viewModel::onSelfieCapturedResult,
      onRetakeSelfie = viewModel::retakeSelfie,
    )
  }
  HomeModalHost(
    uiState = uiState,
    onDismiss = viewModel::closeHomeModal,
    onSetDataState = viewModel::setDataViewState,
    onSetWorkStatus = viewModel::setWorkStatusForPreview,
    onNavigateTab = viewModel::selectBottomTab,
    onOpenProfileSub = viewModel::openProfileSub,
    onOpenExceptionHub = onOpenExceptionHub,
  )
}
