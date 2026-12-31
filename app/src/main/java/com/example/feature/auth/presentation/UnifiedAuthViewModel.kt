package com.example.feature.auth.presentation

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.core.auth.AndroidEncryptedSessionStore
import com.example.core.auth.AuthBackendMode
import com.example.core.auth.AuthClientSurface
import com.example.core.auth.AuthEmailTemplateStatus
import com.example.core.auth.AuthLoginOutcome
import com.example.core.auth.AuthenticationFailureException
import com.example.core.auth.AuthenticationState
import com.example.core.auth.ActivationProfilePreviewModel
import com.example.core.auth.CompanyOwnerRegistrationApplication
import com.example.core.auth.CompanyRegistrationRequestDto
import com.example.core.auth.DevDummySupabaseAuthRepository
import com.example.core.auth.EncryptedAuthSessionStore
import com.example.core.auth.GoTrueEndpointContract
import com.example.core.auth.InMemorySecureSessionStore
import com.example.core.auth.InvitationPreviewModel
import com.example.core.auth.InvitationPurpose
import com.example.core.auth.LiveSupabaseAuthReadiness
import com.example.core.auth.MfaConfigStatus
import com.example.core.auth.NexAuthRepository
import com.example.core.auth.OwnerActivationRequest
import com.example.core.auth.ServerPermissionCheckResult
import com.example.core.auth.SupabaseGoTrueContract
import com.example.core.auth.SupabaseNexAuthRepository
import com.example.core.auth.TenantMembershipRecord
import com.example.core.auth.UnifiedAuthSession
import com.example.core.auth.UnifiedIamDirectoryState
import com.example.core.auth.UnifiedIamEngine
import com.example.core.model.NexRole
import com.example.core.network.SupabaseRuntimeConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * NEXHR PHASE 01B — UNIFIED AUTHENTICATION, INVITATION, TENANT SWITCHER & SECURITY VIEWMODEL
 *
 * Dual-mode architecture:
 * 1. Live Supabase Mode: when `authRepository` is supplied (or live Supabase config is ready),
 *    all authentication, registration, activation, tenant switching, recovery, and logout calls
 *    execute over HTTPS through `SupabaseNexAuthRepository` with mutex-protected token refresh.
 * 2. Local Sandbox Domain Harness Mode: when live Supabase credentials are still placeholders
 *    (`BLOCKED_NOT_CONFIGURED`), preserves deterministic local `UnifiedIamEngine` validation while
 *    displaying honest `BLOCKED` / `NOT_READY` / `NOT_CONFIGURED` statuses (never fake live success).
 */

@Immutable
data class UnifiedAuthUiState(
  val selectedTab: String = "masuk",
  val backendMode: AuthBackendMode = AuthBackendMode.BLOCKED_NOT_CONFIGURED,
  val authState: AuthenticationState = AuthenticationState.Unauthenticated(),
  val directory: UnifiedIamDirectoryState = UnifiedIamDirectoryState(),
  val activeSession: UnifiedAuthSession? = null,
  val goTrueContract: GoTrueEndpointContract = SupabaseGoTrueContract.buildContract(),
  val emailTemplates: List<AuthEmailTemplateStatus> = emptyList(),
  val latestInviteRawTokenForDemoPreview: String? = null,
  val latestRecoveryRawTokenForDemoPreview: String? = null,
  val statusBannerMessage: String? = null,
  val isErrorBanner: Boolean = false,
  val isLoading: Boolean = false,
  val rememberSession: Boolean = true,
  val lastPendingApplication: CompanyOwnerRegistrationApplication? = null,
  val lastPermissionCheck: ServerPermissionCheckResult? = null,
  val pendingWorkspaceReady: Boolean = false,
  val activeInvitationPreview: InvitationPreviewModel? = null,
  val activeActivationPreview: ActivationProfilePreviewModel? = null,
  val recoveryLoading: Boolean = false,
  val recoveryFeedbackMessage: String? = null,
  val recoveryFeedbackIsError: Boolean = false,
  val invitationLoading: Boolean = false,
  val invitationFeedbackMessage: String? = null,
  val invitationFeedbackIsError: Boolean = false,
  val activationLoading: Boolean = false,
  val activationFeedbackMessage: String? = null,
  val activationFeedbackIsError: Boolean = false,
) {
  val isLiveSupabaseConfigured: Boolean
    get() = backendMode == AuthBackendMode.LIVE_SUPABASE ||
      goTrueContract.readiness == LiveSupabaseAuthReadiness.READY_FOR_LIVE_HANDSHAKE
}

class UnifiedAuthViewModel(
  private val engine: UnifiedIamEngine = UnifiedIamEngine(),
  private val sessionStore: InMemorySecureSessionStore = InMemorySecureSessionStore(),
  private val clockMs: () -> Long = { System.currentTimeMillis() },
  private val authRepository: NexAuthRepository? = null,
  private val encryptedSessionStore: EncryptedAuthSessionStore? = null,
  private val startInInitializingState: Boolean = false,
  private val goTrueContract: GoTrueEndpointContract = SupabaseGoTrueContract.buildContract(),
) : ViewModel() {

  private val useRemoteRepo: Boolean
    get() = authRepository != null

  private var lastRetryAction: (() -> Unit)? = null

  private val _uiState = MutableStateFlow(buildInitialState())
  val uiState: StateFlow<UnifiedAuthUiState> = _uiState.asStateFlow()

  private val _authState = MutableStateFlow(_uiState.value.authState)
  val authState: StateFlow<AuthenticationState> = _authState.asStateFlow()

  private fun buildInitialState(): UnifiedAuthUiState {
    val now = clockMs()
    val resolvedMode = authRepository?.mode ?: SupabaseGoTrueContract.buildContract().let {
      if (it.readiness == LiveSupabaseAuthReadiness.READY_FOR_LIVE_HANDSHAKE) {
        AuthBackendMode.LIVE_SUPABASE
      } else {
        AuthBackendMode.BLOCKED_NOT_CONFIGURED
      }
    }
    var dir =
      UnifiedIamDirectoryState(
        smtpConfigured = false,
        totpProviderConfigured = false,
        autoProvisionEnabled = false,
      )
    if (authRepository == null) {
      // Seed representative synthetic sandbox tenants & identities ONLY when running standalone domain harness (no repository)
      val reg1 =
        engine.submitCompanyOwnerRegistration(
          state = dir,
          legalCompanyName = "PT Nusa Manufaktur Indonesia",
          displayCompanyName = "PT Nusa Manufaktur",
          ownerEmail = "owner@nusamanufaktur.co.id",
          ownerFullName = "Rendra Pratama",
          rawPassword = SANDBOX_TEST_PASSCODE_ALPHA,
          nowEpochMs = now - 100_000L,
        ).getOrThrow()
      dir =
        engine.verifyAndProvisionCompanyOwner(
          state = reg1.first,
          applicationId = reg1.second.applicationId,
          tenantId = "tenant-nmi-001",
          nowEpochMs = now - 95_000L,
        ).getOrThrow().state

      val reg2 =
        engine.submitCompanyOwnerRegistration(
          state = dir,
          legalCompanyName = "PT Nusantara Digital Grup",
          displayCompanyName = "PT Nusantara Digital",
          ownerEmail = "admin@nusantaradigital.id",
          ownerFullName = "Siti Rahmawati",
          rawPassword = SANDBOX_TEST_PASSCODE_BETA,
          nowEpochMs = now - 90_000L,
        ).getOrThrow()
      dir =
        engine.verifyAndProvisionCompanyOwner(
          state = reg2.first,
          applicationId = reg2.second.applicationId,
          tenantId = "tenant-ndg-002",
          nowEpochMs = now - 85_000L,
        ).getOrThrow().state

      val ownerSession1 =
        engine.loginWithEmailPassword(
          state = dir,
          email = "owner@nusamanufaktur.co.id",
          rawPassword = SANDBOX_TEST_PASSCODE_ALPHA,
          surface = AuthClientSurface.ANDROID,
          preferredTenantId = "tenant-nmi-001",
          nowEpochMs = now - 80_000L,
        ).getOrThrow()
      dir = ownerSession1.state

      val invite1 =
        engine.createInvitation(
          state = dir,
          actorSession = ownerSession1.session,
          tenantId = "tenant-nmi-001",
          recipientEmail = "budi.santoso@nexhr.id",
          fullName = "Budi Santoso",
          assignedRole = NexRole.EMPLOYEE,
          purpose = InvitationPurpose.EMPLOYEE_JOIN,
          linkedEmployeeId = "emp-budi-001",
          nowEpochMs = now - 75_000L,
        ).getOrThrow()
      dir =
        engine.acceptInvitation(
          state = invite1.state,
          rawToken = invite1.rawTokenForSecureDelivery,
          claimingEmail = "budi.santoso@nexhr.id",
          newPasswordIfFirstAccount = SANDBOX_TEST_PASSCODE_ALPHA,
          nowEpochMs = now - 70_000L,
        ).getOrThrow().first

      val ownerSession2 =
        engine.loginWithEmailPassword(
          state = dir,
          email = "admin@nusantaradigital.id",
          rawPassword = SANDBOX_TEST_PASSCODE_BETA,
          surface = AuthClientSurface.ANDROID,
          preferredTenantId = "tenant-ndg-002",
          nowEpochMs = now - 65_000L,
        ).getOrThrow()
      dir = ownerSession2.state

      val invite2 =
        engine.createInvitation(
          state = dir,
          actorSession = ownerSession2.session,
          tenantId = "tenant-ndg-002",
          recipientEmail = "budi.santoso@nexhr.id",
          fullName = "Budi Santoso",
          assignedRole = NexRole.SUPERVISOR,
          purpose = InvitationPurpose.EMPLOYEE_JOIN,
          linkedEmployeeId = "emp-budi-002",
          nowEpochMs = now - 60_000L,
        ).getOrThrow()
      dir =
        engine.acceptInvitation(
          state = invite2.state,
          rawToken = invite2.rawTokenForSecureDelivery,
          claimingEmail = "budi.santoso@nexhr.id",
          nowEpochMs = now - 55_000L,
        ).getOrThrow().first

      dir =
        engine.registerWebPlatformSuperAdmin(
          state = dir,
          userId = "auth-platform-sa-01",
          email = "superadmin@nexhr-platform.id",
          fullName = "Platform Super Admin (Web Only)",
          rawPassword = SANDBOX_TEST_PASSCODE_ALPHA,
          nowEpochMs = now - 50_000L,
        ).getOrThrow()

      dir = dir.copy(sessions = emptyMap())
    }

    val initialAuth =
      if (startInInitializingState) AuthenticationState.Initializing
      else AuthenticationState.Unauthenticated()

    return UnifiedAuthUiState(
      backendMode = resolvedMode,
      authState = initialAuth,
      directory = dir,
      goTrueContract = goTrueContract,
      emailTemplates = engine.emailTemplateStatuses(dir),
      isLoading = startInInitializingState,
      rememberSession = encryptedSessionStore?.isRememberSessionEnabled() ?: true,
    )
  }

  private fun setAuthState(newState: AuthenticationState, banner: String? = null, isError: Boolean = false) {
    _authState.value = newState
    val session =
      when (newState) {
        is AuthenticationState.Authenticated -> newState.session
        is AuthenticationState.TenantSelectionRequired -> newState.session
        else -> null
      }
    _uiState.update {
      it.copy(
        authState = newState,
        activeSession = session ?: if (newState is AuthenticationState.NetworkError) it.activeSession else null,
        isLoading = newState is AuthenticationState.Initializing || newState is AuthenticationState.Authenticating,
        statusBannerMessage = if (banner != null) banner else if (newState is AuthenticationState.Unauthenticated) newState.message else it.statusBannerMessage,
        isErrorBanner = if (banner != null) isError else it.isErrorBanner,
      )
    }
  }

  fun selectTab(tab: String) = _uiState.update { it.copy(selectedTab = tab, statusBannerMessage = null) }

  fun clearBanner() = _uiState.update { it.copy(statusBannerMessage = null) }

  fun dismissWorkspaceReady() = _uiState.update { it.copy(pendingWorkspaceReady = false) }

  fun clearRecoveryFeedback() =
    _uiState.update {
      it.copy(recoveryLoading = false, recoveryFeedbackMessage = null, recoveryFeedbackIsError = false)
    }

  fun clearInvitationFeedback() =
    _uiState.update {
      it.copy(invitationLoading = false, invitationFeedbackMessage = null, invitationFeedbackIsError = false)
    }

  fun clearActivationFeedback() =
    _uiState.update {
      it.copy(activationLoading = false, activationFeedbackMessage = null, activationFeedbackIsError = false)
    }

  fun setRememberSession(enabled: Boolean) {
    encryptedSessionStore?.setRememberSession(enabled)
    _uiState.update { it.copy(rememberSession = enabled) }
  }

  fun retryLastOperation() {
    lastRetryAction?.invoke()
  }

  fun restoreSessionOnStart(force: Boolean = false) {
    if (!force &&
      _authState.value !is AuthenticationState.Initializing &&
      _authState.value !is AuthenticationState.NetworkError
    ) {
      return
    }
    val repo = authRepository
    if (repo != null) {
      lastRetryAction = { restoreSessionOnStart(force = true) }
      setAuthState(AuthenticationState.Initializing)
      viewModelScope.launch {
        try {
          val restored = repo.restoreSession()
          setAuthState(
            restored,
            banner =
              when (restored) {
                is AuthenticationState.Unauthenticated -> restored.message
                is AuthenticationState.SessionExpired -> restored.reason
                is AuthenticationState.NetworkError -> restored.message
                is AuthenticationState.AuthorizationFailed -> restored.message
                else -> null
              },
            isError = restored is AuthenticationState.SessionExpired ||
              restored is AuthenticationState.NetworkError ||
              restored is AuthenticationState.AuthorizationFailed ||
              restored is AuthenticationState.AccountSuspended ||
              restored is AuthenticationState.MembershipRevoked,
          )
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
          throw cancelled
        } catch (_: Exception) {
          setAuthState(
            AuthenticationState.NetworkError(
              "Sesi belum dapat dipulihkan karena terjadi gangguan internal. Periksa koneksi lalu coba kembali."
            ),
            banner = "Sesi belum dapat dipulihkan. Coba lagi.",
            isError = true,
          )
        }
      }
      return
    }

    val stored = encryptedSessionStore?.loadActiveSession() ?: sessionStore.loadActiveSession()
    if (stored != null && (encryptedSessionStore?.isRememberSessionEnabled() != false)) {
      val resolved = engine.resolveAuthenticationState(_uiState.value.directory, stored, clockMs())
      setAuthState(resolved)
    } else {
      setAuthState(AuthenticationState.Unauthenticated())
    }
  }

  /** Feature repositories request tokens through Auth; tokens are never copied into Compose state. */
  suspend fun currentAccessToken(): String? = authRepository?.currentAccessToken()

  fun validateActiveSessionStillValid(): Boolean {
    val current = _authState.value as? AuthenticationState.Authenticated ?: return false
    val now = clockMs()
    if (!current.session.isValidAt(now)) {
      if (authRepository != null) {
        refreshCurrentSession()
      } else {
        encryptedSessionStore?.clearActiveSession()
        sessionStore.clearActiveSession()
        setAuthState(
          AuthenticationState.SessionExpired("Sesi autentikasi Anda telah berakhir. Silakan masuk kembali."),
          banner = "Sesi autentikasi telah berakhir. Silakan masuk kembali.",
          isError = true,
        )
      }
      return false
    }
    return true
  }

  fun signIn(email: String, password: String): Result<AuthLoginOutcome> {
    val remember = _uiState.value.rememberSession
    lastRetryAction = { signIn(email, password) }
    val repo = authRepository
    if (useRemoteRepo && repo != null) {
      setAuthState(AuthenticationState.Authenticating("Memverifikasi ke Supabase Auth..."))
      viewModelScope.launch {
        try {
          val next = repo.signIn(email, password, rememberSession = remember)
          val banner =
            when (next) {
              is AuthenticationState.Authenticated ->
                "Login terautentikasi sebagai ${next.session.fullName} (${next.session.activeMembership?.role?.displayName})."
              is AuthenticationState.EmailVerificationRequired -> next.message
              is AuthenticationState.AccountSuspended -> next.reason
              is AuthenticationState.MembershipRevoked -> next.reason
              is AuthenticationState.InvitationRequired -> next.message
              is AuthenticationState.SessionExpired -> next.reason
              is AuthenticationState.NetworkError -> next.message
              is AuthenticationState.AuthorizationFailed -> next.message
              else -> null
            }
          setAuthState(
            next,
            banner = banner,
            isError = next !is AuthenticationState.Authenticated && next !is AuthenticationState.TenantSelectionRequired,
          )
          if (next is AuthenticationState.Authenticated) {
            _uiState.update { it.copy(pendingWorkspaceReady = true) }
          }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
          throw cancelled
        } catch (_: Exception) {
          setAuthState(
            AuthenticationState.NetworkError(
              "Login belum dapat diselesaikan karena terjadi gangguan internal. Silakan coba kembali."
            ),
            banner = "Login belum dapat diselesaikan. Silakan coba kembali.",
            isError = true,
          )
        }
      }
      return Result.failure(IllegalStateException("Menghubungi server Supabase Auth secara asinkron."))
    }

    val now = clockMs()
    val result =
      engine.loginWithEmailPassword(
        state = _uiState.value.directory,
        email = email,
        rawPassword = password,
        surface = AuthClientSurface.ANDROID,
        deviceLabel = "Android Device (Sandbox)",
        nowEpochMs = now,
      )
    return result
      .onSuccess { outcome ->
        sessionStore.saveActiveSession(outcome.session)
        encryptedSessionStore?.setRememberSession(remember)
        encryptedSessionStore?.saveActiveSession(outcome.session)
        outcome.session.activeTenantId?.let { tid ->
          sessionStore.putTenantScopedCache(tid, "session_marker", outcome.session.sessionId)
          encryptedSessionStore?.putTenantScopedCache(tid, "session_marker", outcome.session.sessionId)
        }
        val state = AuthenticationState.Authenticated(outcome.session)
        _authState.value = state
        _uiState.update {
          it.copy(
            authState = state,
            directory = outcome.state,
            activeSession = outcome.session,
            pendingWorkspaceReady = true,
            statusBannerMessage =
              "Login terautentikasi sebagai ${outcome.session.fullName} (${outcome.session.activeMembership?.role?.displayName}).",
            isErrorBanner = false,
          )
        }
      }
      .onFailure { err ->
        val updatedDir =
          if (err is AuthenticationFailureException) err.updatedState
          else _uiState.value.directory
        val msg = err.message ?: "Autentikasi gagal."
        val nextAuthState =
          when {
            "belum terverifikasi" in msg.lowercase() ->
              AuthenticationState.EmailVerificationRequired(
                email = email.trim().lowercase(),
                smtpReadiness = com.example.core.auth.EmailDeliveryReadiness.NOT_READY,
                message = msg,
              )
            "ditangguhkan" in msg.lowercase() || "dinonaktifkan" in msg.lowercase() ->
              AuthenticationState.AccountSuspended(msg)
            "dicabut" in msg.lowercase() ->
              AuthenticationState.MembershipRevoked(null, msg)
            else -> AuthenticationState.AuthorizationFailed(msg)
          }
        _authState.value = nextAuthState
        _uiState.update {
          it.copy(
            authState = nextAuthState,
            directory = updatedDir,
            statusBannerMessage = msg,
            isErrorBanner = true,
          )
        }
      }
  }

  fun submitCompanyRegistrationFull(
    legalName: String,
    displayName: String,
    businessEmail: String,
    phone: String,
    industry: String,
    address: String,
    contactName: String,
    contactTitle: String,
  ) {
    val req =
      CompanyRegistrationRequestDto(
        legalName = legalName,
        displayName = displayName,
        businessEmail = businessEmail,
        phone = phone,
        industry = industry,
        address = address,
        contactName = contactName,
        contactTitle = contactTitle,
      )
    val repo = authRepository
    if (useRemoteRepo && repo != null) {
      setAuthState(AuthenticationState.Authenticating("Mengirim pendaftaran perusahaan..."))
      viewModelScope.launch {
        repo.submitCompanyRegistration(req)
          .onSuccess { result ->
            setAuthState(
              AuthenticationState.Unauthenticated(),
              banner = "Pendaftaran ${result.displayName} diterima (${result.approvalStatus.label}). Menunggu persetujuan & provisioning server.",
              isError = false,
            )
          }
          .onFailure { err ->
            setAuthState(
              AuthenticationState.AuthorizationFailed(err.message ?: "Pendaftaran gagal."),
              banner = err.message ?: "Pendaftaran gagal.",
              isError = true,
            )
          }
      }
      return
    }
    engine.submitCompanyRegistrationRequest(
      state = _uiState.value.directory,
      request = req,
      nowEpochMs = clockMs(),
    ).onSuccess { (nextDir, app) ->
      _uiState.update {
        it.copy(
          directory = nextDir,
          lastPendingApplication = app,
          statusBannerMessage =
            "Pendaftaran ${app.displayCompanyName} diterima dengan status ${app.approvalStatus.wireName}. Tenant belum aktif sampai disetujui server.",
          isErrorBanner = false,
        )
      }
    }.onFailure { err ->
      _uiState.update {
        it.copy(statusBannerMessage = err.message ?: "Pendaftaran gagal.", isErrorBanner = true)
      }
    }
  }

  fun registerCompanyOwner(
    legalName: String,
    displayName: String,
    email: String,
    ownerName: String,
    password: String,
  ): Result<CompanyOwnerRegistrationApplication> {
    val now = clockMs()
    val res =
      engine.submitCompanyOwnerRegistration(
        state = _uiState.value.directory,
        legalCompanyName = legalName,
        displayCompanyName = displayName,
        ownerEmail = email,
        ownerFullName = ownerName,
        rawPassword = password,
        clientRequestedRole = null,
        nowEpochMs = now,
      )
    res
      .onSuccess { (nextDir, app) ->
        _uiState.update {
          it.copy(
            directory = nextDir,
            lastPendingApplication = app,
            statusBannerMessage =
              "Pendaftaran ${app.displayCompanyName} diterima. Selesaikan verifikasi & provisioning tepercaya di bawah.",
            isErrorBanner = false,
          )
        }
      }
      .onFailure { err ->
        _uiState.update {
          it.copy(
            statusBannerMessage = err.message ?: "Pendaftaran gagal.",
            isErrorBanner = true,
          )
        }
      }
    return res.map { it.second }
  }

  fun verifyAndProvisionPendingOwner(applicationId: String, generatedTenantId: String) {
    val now = clockMs()
    engine.verifyAndProvisionCompanyOwner(
      state = _uiState.value.directory,
      applicationId = applicationId,
      tenantId = generatedTenantId,
      nowEpochMs = now,
    ).onSuccess { outcome ->
      _uiState.update {
        it.copy(
          directory = outcome.state,
          lastPendingApplication = outcome.application,
          statusBannerMessage =
            "Tenant ${outcome.tenant.companyName} diprovisioning dengan TENANT_OWNER aktif (non-karyawan default).",
          isErrorBanner = false,
        )
      }
    }.onFailure { err ->
      _uiState.update {
        it.copy(
          statusBannerMessage = err.message ?: "Provisioning gagal.",
          isErrorBanner = true,
        )
      }
    }
  }

  fun activateOwnerToken(rawToken: String, email: String, fullName: String, phone: String, newPassword: String) {
    val req =
      OwnerActivationRequest(
        rawToken = rawToken,
        ownerEmail = email,
        fullName = fullName,
        phone = phone,
        newPassword = newPassword,
      )
    val repo = authRepository
    if (useRemoteRepo && repo != null) {
      setAuthState(AuthenticationState.Authenticating("Mengaktifkan akun pemilik..."))
      viewModelScope.launch {
        repo.activateOwnerAccount(req)
          .onSuccess { res ->
            setAuthState(
              AuthenticationState.Unauthenticated(),
              banner = "Pemilik perusahaan aktif pada ${res.tenantName} (status ${res.tenantStatus}, non-karyawan). Silakan masuk.",
              isError = false,
            )
          }
          .onFailure { err ->
            setAuthState(
              AuthenticationState.AuthorizationFailed(err.message ?: "Aktivasi pemilik gagal."),
              banner = err.message ?: "Aktivasi pemilik gagal.",
              isError = true,
            )
          }
      }
      return
    }
    engine.activateOwnerAccount(_uiState.value.directory, req, clockMs())
      .onSuccess { (nextDir, res) ->
        _uiState.update {
          it.copy(
            directory = nextDir,
            statusBannerMessage =
              "Pemilik perusahaan aktif pada ${res.tenantName} (status ${res.tenantStatus}, non-karyawan). Silakan masuk.",
            isErrorBanner = false,
          )
        }
      }
      .onFailure { err ->
        _uiState.update {
          it.copy(statusBannerMessage = err.message ?: "Aktivasi pemilik gagal.", isErrorBanner = true)
        }
      }
  }

  fun issueSampleInvitationForActiveTenant(email: String, fullName: String, role: NexRole, employeeId: String?) {
    val session = _uiState.value.activeSession
    val tenantId = session?.activeTenantId
    if (session == null || tenantId == null) {
      _uiState.update {
        it.copy(statusBannerMessage = "Masuk terlebih dahulu untuk membuat undangan.", isErrorBanner = true)
      }
      return
    }
    engine.createInvitation(
      state = _uiState.value.directory,
      actorSession = session,
      tenantId = tenantId,
      recipientEmail = email,
      fullName = fullName,
      assignedRole = role,
      purpose = if (employeeId.isNullOrBlank()) InvitationPurpose.TENANT_ADMIN_JOIN else InvitationPurpose.EMPLOYEE_JOIN,
      linkedEmployeeId = employeeId?.takeIf { it.isNotBlank() },
      nowEpochMs = clockMs(),
    ).onSuccess { issued ->
      _uiState.update {
        it.copy(
          directory = issued.state,
          latestInviteRawTokenForDemoPreview = issued.rawTokenForSecureDelivery,
          statusBannerMessage =
            "Undangan dibuat (${issued.emailReadiness.label}). Token hash SHA-256 tersimpan; token satu kali pakai siap diuji.",
          isErrorBanner = false,
        )
      }
    }.onFailure { err ->
      _uiState.update {
        it.copy(statusBannerMessage = err.message ?: "Gagal membuat undangan.", isErrorBanner = true)
      }
    }
  }

  fun acceptInvitationToken(rawToken: String, email: String, newPassword: String?) {
    val repo = authRepository
    if (useRemoteRepo && repo != null) {
      setAuthState(AuthenticationState.Authenticating("Memvalidasi undangan..."))
      viewModelScope.launch {
        repo.acceptInvitation(rawToken, email, newPassword)
          .onSuccess { msg ->
            setAuthState(AuthenticationState.Unauthenticated(), banner = msg, isError = false)
          }
          .onFailure { err ->
            setAuthState(
              AuthenticationState.AuthorizationFailed(err.message ?: "Gagal menerima undangan."),
              banner = err.message ?: "Gagal menerima undangan.",
              isError = true,
            )
          }
      }
      return
    }
    val now = clockMs()
    engine.acceptInvitation(
      state = _uiState.value.directory,
      rawToken = rawToken,
      claimingEmail = email,
      newPasswordIfFirstAccount = newPassword?.takeIf { it.isNotBlank() },
      nowEpochMs = now,
    ).onSuccess { (nextDir, membership) ->
      _uiState.update {
        it.copy(
          directory = nextDir,
          latestInviteRawTokenForDemoPreview = null,
          statusBannerMessage =
            "Undangan diterima! Keanggotaan ${membership.role.displayName} pada ${membership.tenantName} aktif.",
          isErrorBanner = false,
        )
      }
    }.onFailure { err ->
      _uiState.update {
        it.copy(statusBannerMessage = err.message ?: "Gagal menerima undangan.", isErrorBanner = true)
      }
    }
  }

  fun switchTenant(targetTenantId: String): Result<TenantMembershipRecord?> {
    val wasSelectingTenant = _authState.value is AuthenticationState.TenantSelectionRequired
    val repo = authRepository
    if (useRemoteRepo && repo != null) {
      setAuthState(AuthenticationState.Authenticating("Beralih tenant..."))
      viewModelScope.launch {
        val switched = repo.switchTenant(targetTenantId)
        val banner =
          if (switched is AuthenticationState.Authenticated) {
            "Beralih ke ${switched.session.activeMembership?.tenantName} (${switched.session.activeMembership?.role?.displayName}). Cache tenant lama dibersihkan."
          } else {
            switched.statusTitle
          }
        setAuthState(switched, banner = banner, isError = switched !is AuthenticationState.Authenticated)
        if (switched is AuthenticationState.Authenticated && wasSelectingTenant) {
          _uiState.update { it.copy(pendingWorkspaceReady = true) }
        }
      }
      return Result.success(null)
    }

    val session = _uiState.value.activeSession
      ?: return Result.failure(SecurityException("Tidak ada sesi aktif."))
    val oldTenantId = session.activeTenantId
    val res =
      engine.switchActiveTenant(
        state = _uiState.value.directory,
        sessionId = session.sessionId,
        targetTenantId = targetTenantId,
        nowEpochMs = clockMs(),
      )
    return res
      .onSuccess { outcome ->
        sessionStore.evictTenantScopedCache(oldTenantId)
        sessionStore.saveActiveSession(outcome.session)
        val state = AuthenticationState.Authenticated(outcome.session)
        _authState.value = state
        _uiState.update {
          it.copy(
            authState = state,
            directory = outcome.state,
            activeSession = outcome.session,
            pendingWorkspaceReady = wasSelectingTenant || it.pendingWorkspaceReady,
            statusBannerMessage =
              "Beralih ke ${outcome.session.activeMembership?.tenantName} (${outcome.session.activeMembership?.role?.displayName}). Cache tenant lama dibersihkan.",
            isErrorBanner = false,
          )
        }
      }
      .onFailure { err ->
        _uiState.update {
          it.copy(statusBannerMessage = err.message ?: "Gagal beralih tenant.", isErrorBanner = true)
        }
      }
      .map { it.session.activeMembership }
  }

  fun checkCanonicalPermission(permissionCode: String) {
    val session = _uiState.value.activeSession
    val tenantId = session?.activeTenantId ?: return
    val result = engine.evaluatePermissionCode(session, tenantId, permissionCode, clockMs())
    _uiState.update {
      it.copy(
        lastPermissionCheck = result,
        statusBannerMessage = "Izin $permissionCode: ${if (result.allowed) "DIIZINKAN" else "DITOLAK"} — ${result.reason}",
        isErrorBanner = !result.allowed,
      )
    }
  }

  fun refreshCurrentSession() {
    val repo = authRepository
    if (useRemoteRepo && repo != null) {
      setAuthState(AuthenticationState.Authenticating("Memperbarui token sesi..."))
      viewModelScope.launch {
        val next = repo.refreshSession()
        setAuthState(
          next,
          banner = if (next is AuthenticationState.Authenticated) "Token sesi berhasil diperbarui." else next.statusTitle,
          isError = next !is AuthenticationState.Authenticated,
        )
      }
      return
    }
    val session = _uiState.value.activeSession ?: return
    engine.refreshSession(_uiState.value.directory, session.sessionId, clockMs())
      .onSuccess { outcome ->
        sessionStore.saveActiveSession(outcome.session)
        val state = AuthenticationState.Authenticated(outcome.session)
        _authState.value = state
        _uiState.update {
          it.copy(
            authState = state,
            directory = outcome.state,
            activeSession = outcome.session,
            statusBannerMessage = "Token sesi berhasil diperbarui dengan validasi keanggotaan server.",
            isErrorBanner = false,
          )
        }
      }
      .onFailure { err ->
        val nextDir =
          if (err is AuthenticationFailureException) err.updatedState
          else _uiState.value.directory
        sessionStore.clearActiveSession()
        val expiredState = AuthenticationState.SessionExpired(err.message ?: "Sesi berakhir.")
        _authState.value = expiredState
        _uiState.update {
          it.copy(
            authState = expiredState,
            directory = nextDir,
            activeSession = null,
            statusBannerMessage = err.message ?: "Sesi berakhir.",
            isErrorBanner = true,
          )
        }
      }
  }

  fun logout(allDevices: Boolean) {
    lastRetryAction = null
    val repo = authRepository
    if (useRemoteRepo && repo != null) {
      viewModelScope.launch {
        val next = repo.logout(allDevices)
        sessionStore.clearActiveSession()
        encryptedSessionStore?.clearAll()
        setAuthState(
          next,
          banner = if (allDevices) "Seluruh sesi di semua perangkat telah dicabut." else "Berhasil keluar dari sesi ini.",
          isError = false,
        )
        _uiState.update {
          it.copy(
            pendingWorkspaceReady = false,
            activeInvitationPreview = null,
            activeActivationPreview = null,
          )
        }
      }
      return
    }
    val session = _uiState.value.activeSession
    val nextDir =
      if (session != null) {
        engine.logoutSession(
          state = _uiState.value.directory,
          sessionId = session.sessionId,
          revokeAllDevices = allDevices,
          nowEpochMs = clockMs(),
        )
      } else {
        _uiState.value.directory
      }
    sessionStore.clearActiveSession()
    encryptedSessionStore?.clearAll()
    val msg =
      if (allDevices) "Seluruh sesi di semua perangkat telah dicabut." else "Berhasil keluar dari sesi ini."
    val state = AuthenticationState.Unauthenticated(msg)
    _authState.value = state
    _uiState.update {
      it.copy(
        authState = state,
        directory = nextDir,
        activeSession = null,
        selectedTab = "masuk",
        pendingWorkspaceReady = false,
        activeInvitationPreview = null,
        activeActivationPreview = null,
        statusBannerMessage = msg,
        isErrorBanner = false,
      )
    }
  }

  fun requestRecovery(email: String) {
    val cleanEmail = email.trim()
    val repo = authRepository
    if (useRemoteRepo && repo != null) {
      _uiState.update { it.copy(recoveryLoading = true, recoveryFeedbackMessage = null, recoveryFeedbackIsError = false) }
      viewModelScope.launch {
        repo.requestPasswordRecovery(cleanEmail)
          .onSuccess { msg ->
            _uiState.update {
              it.copy(
                recoveryLoading = false,
                recoveryFeedbackMessage = msg,
                recoveryFeedbackIsError = false,
                statusBannerMessage = msg,
                isErrorBanner = false,
              )
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Pemulihan gagal."
            _uiState.update {
              it.copy(
                recoveryLoading = false,
                recoveryFeedbackMessage = msg,
                recoveryFeedbackIsError = true,
                statusBannerMessage = msg,
                isErrorBanner = true,
              )
            }
          }
      }
      return
    }
    val (nextDir, genericMessage, rawToken) =
      engine.requestPasswordRecovery(_uiState.value.directory, cleanEmail, clockMs())
    _uiState.update {
      it.copy(
        directory = nextDir,
        latestRecoveryRawTokenForDemoPreview = rawToken,
        recoveryLoading = false,
        recoveryFeedbackMessage = genericMessage,
        recoveryFeedbackIsError = false,
        statusBannerMessage = genericMessage,
        isErrorBanner = false,
      )
    }
  }

  fun completeRecovery(rawToken: String, newPassword: String) {
    val repo = authRepository
    if (useRemoteRepo && repo != null) {
      _uiState.update { it.copy(recoveryLoading = true, recoveryFeedbackMessage = null, recoveryFeedbackIsError = false) }
      viewModelScope.launch {
        repo.updatePasswordAuthenticated(newPassword)
          .onSuccess {
            val msg = "Password baru berhasil disimpan. Silakan masuk dengan password baru Anda."
            _uiState.update {
              it.copy(
                recoveryLoading = false,
                recoveryFeedbackMessage = msg,
                recoveryFeedbackIsError = false,
                statusBannerMessage = msg,
                isErrorBanner = false,
              )
            }
          }
          .onFailure { err ->
            val msg =
              err.message
                ?: "Reset password membutuhkan sesi recovery aktif dari tautan email Supabase Auth."
            _uiState.update {
              it.copy(
                recoveryLoading = false,
                recoveryFeedbackMessage = msg,
                recoveryFeedbackIsError = true,
                statusBannerMessage = msg,
                isErrorBanner = true,
              )
            }
          }
      }
      return
    }
    engine.completePasswordRecovery(_uiState.value.directory, rawToken, newPassword, clockMs())
      .onSuccess { nextDir ->
        sessionStore.clearActiveSession()
        val state = AuthenticationState.Unauthenticated("Kata sandi diperbarui.")
        _authState.value = state
        val msg = "Kata sandi baru diterapkan dan seluruh sesi sebelumnya dicabut."
        _uiState.update {
          it.copy(
            authState = state,
            directory = nextDir,
            activeSession = null,
            latestRecoveryRawTokenForDemoPreview = null,
            recoveryLoading = false,
            recoveryFeedbackMessage = msg,
            recoveryFeedbackIsError = false,
            statusBannerMessage = msg,
            isErrorBanner = false,
          )
        }
      }
      .onFailure { err ->
        val msg = err.message ?: "Reset kata sandi gagal."
        _uiState.update {
          it.copy(
            recoveryLoading = false,
            recoveryFeedbackMessage = msg,
            recoveryFeedbackIsError = true,
            statusBannerMessage = msg,
            isErrorBanner = true,
          )
        }
      }
  }

  fun lookupInvitationToken(rawToken: String) {
    if (useRemoteRepo) {
      _uiState.update {
        it.copy(
          invitationLoading = false,
          invitationFeedbackMessage =
            if (!it.isLiveSupabaseConfigured) {
              "BLOCKED: Proyek Supabase live belum dikonfigurasi. Isi SUPABASE_URL & SUPABASE_ANON_KEY di Secrets."
            } else {
              "Endpoint inspeksi pratinjau token undangan belum tersedia pada Edge Function nexhr-auth-gateway."
            },
          invitationFeedbackIsError = true,
        )
      }
      return
    }
    engine.inspectInvitationByToken(_uiState.value.directory, rawToken, clockMs())
      .onSuccess { preview ->
        _uiState.update {
          it.copy(
            activeInvitationPreview = preview,
            invitationLoading = false,
            invitationFeedbackMessage = preview.errorMessage,
            invitationFeedbackIsError = preview.errorMessage != null,
          )
        }
      }
      .onFailure { err ->
        _uiState.update {
          it.copy(
            activeInvitationPreview = null,
            invitationLoading = false,
            invitationFeedbackMessage = err.message ?: "Token undangan tidak valid.",
            invitationFeedbackIsError = true,
          )
        }
      }
  }

  fun declineInvitation(invitation: InvitationPreviewModel) {
    if (useRemoteRepo) {
      _uiState.update {
        it.copy(
          invitationLoading = false,
          invitationFeedbackMessage =
            "Aksi tolak undangan belum tersedia di Edge Function nexhr-auth-gateway.",
          invitationFeedbackIsError = true,
        )
      }
      return
    }
    engine.declineInvitationByToken(_uiState.value.directory, invitation.token, clockMs())
      .onSuccess { (nextDir, updatedPreview) ->
        _uiState.update {
          it.copy(
            directory = nextDir,
            activeInvitationPreview = updatedPreview,
            invitationLoading = false,
            invitationFeedbackMessage = "Anda telah menolak undangan ini.",
            invitationFeedbackIsError = false,
          )
        }
      }
      .onFailure { err ->
        _uiState.update {
          it.copy(
            invitationLoading = false,
            invitationFeedbackMessage = err.message ?: "Gagal menolak undangan.",
            invitationFeedbackIsError = true,
          )
        }
      }
  }

  fun prepareActivationFromInvitation(rawToken: String) {
    if (useRemoteRepo) {
      _uiState.update {
        it.copy(
          activeActivationPreview = null,
          activationFeedbackMessage =
            if (!it.isLiveSupabaseConfigured) {
              "BLOCKED: Supabase live belum dikonfigurasi untuk memuat data aktivasi."
            } else {
              "Endpoint inspeksi token aktivasi belum tersedia pada Edge Function nexhr-auth-gateway."
            },
          activationFeedbackIsError = true,
        )
      }
      return
    }
    engine.buildActivationPreviewFromToken(_uiState.value.directory, rawToken, clockMs())
      .onSuccess { preview ->
        _uiState.update {
          it.copy(
            activeActivationPreview = preview,
            activationFeedbackMessage = preview.errorMessage,
            activationFeedbackIsError = !preview.isTokenValid,
          )
        }
      }
      .onFailure { err ->
        _uiState.update {
          it.copy(
            activeActivationPreview = null,
            activationFeedbackMessage = err.message ?: "Token aktivasi tidak valid.",
            activationFeedbackIsError = true,
          )
        }
      }
  }

  fun activateAccountFromInvitation(rawToken: String, email: String, newPassword: String, onActivated: () -> Unit = {}) {
    val repo = authRepository
    if (useRemoteRepo && repo != null) {
      _uiState.update { it.copy(activationLoading = true, activationFeedbackMessage = null, activationFeedbackIsError = false) }
      viewModelScope.launch {
        repo.acceptInvitation(rawToken, email, newPassword)
          .onSuccess { msg ->
            _uiState.update {
              it.copy(
                activationLoading = false,
                activationFeedbackMessage = msg,
                activationFeedbackIsError = false,
                statusBannerMessage = msg,
                isErrorBanner = false,
              )
            }
            onActivated()
          }
          .onFailure { err ->
            val msg = err.message ?: "Aktivasi akun gagal."
            _uiState.update {
              it.copy(
                activationLoading = false,
                activationFeedbackMessage = msg,
                activationFeedbackIsError = true,
              )
            }
          }
      }
      return
    }
    val now = clockMs()
    engine.acceptInvitation(
      state = _uiState.value.directory,
      rawToken = rawToken,
      claimingEmail = email,
      newPasswordIfFirstAccount = newPassword,
      nowEpochMs = now,
    ).onSuccess { (nextDir, membership) ->
      _uiState.update {
        it.copy(
          directory = nextDir,
          activeActivationPreview = it.activeActivationPreview?.copy(isTokenValid = false),
          activeInvitationPreview =
            it.activeInvitationPreview?.copy(status = com.example.core.auth.InvitationLifecycleStatus.ACCEPTED),
          activationLoading = false,
          activationFeedbackMessage = "Akun berhasil diaktifkan pada ${membership.tenantName} (${membership.role.displayName}). Silakan masuk.",
          activationFeedbackIsError = false,
          statusBannerMessage = "Akun aktif! Silakan masuk dengan password baru Anda.",
          isErrorBanner = false,
        )
      }
      onActivated()
    }.onFailure { err ->
      _uiState.update {
        it.copy(
          activationLoading = false,
          activationFeedbackMessage = err.message ?: "Aktivasi akun gagal.",
          activationFeedbackIsError = true,
        )
      }
    }
  }

  fun attemptTotpEnrollment() {
    val userId = _uiState.value.activeSession?.authUserId ?: "guest"
    engine.enrollTotpFactorWhenProviderReady(_uiState.value.directory, userId, clockMs())
      .onFailure { err ->
        _uiState.update {
          it.copy(
            statusBannerMessage = err.message ?: MfaConfigStatus.NOT_CONFIGURED.label,
            isErrorBanner = true,
          )
        }
      }
  }

  companion object {
    // Non-production synthetic test passcodes (never production secrets)
    const val SANDBOX_TEST_PASSCODE_ALPHA = "NexHR#Sandbox2026!"
    const val SANDBOX_TEST_PASSCODE_BETA = "Nusantara#Admin99!"
  }
}

class UnifiedAuthViewModelFactory(
  appContext: Context,
) : ViewModelProvider.Factory {
  private val context = appContext.applicationContext

  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    val store = AndroidEncryptedSessionStore(context)
    val repo: NexAuthRepository =
      if (BuildConfig.DEBUG && !SupabaseRuntimeConfig.isConfigured) {
        DevDummySupabaseAuthRepository(sessionStore = store)
      } else {
        SupabaseNexAuthRepository(sessionStore = store)
      }
    return UnifiedAuthViewModel(
      authRepository = repo,
      encryptedSessionStore = store,
      startInInitializingState = true,
    ) as T
  }
}
