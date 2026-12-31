package com.example.core.auth

import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * NEXHR PHASE 01B — REPOSITORY CONTRACT & LIVE SUPABASE IMPLEMENTATION
 *
 * Uses a coroutine `Mutex` to guarantee single-flight safety across session restore,
 * token refresh, tenant switching, and logout operations (zero race conditions).
 */
interface NexAuthRepository {
  val mode: AuthBackendMode
  suspend fun restoreSession(): AuthenticationState
  suspend fun signIn(email: String, password: String): AuthenticationState = signIn(email, password, rememberSession = true)
  suspend fun signIn(email: String, password: String, rememberSession: Boolean): AuthenticationState
  suspend fun refreshSession(): AuthenticationState
  /** Returns the current authenticated user's access token without exposing it to UI state. */
  suspend fun currentAccessToken(): String? = null
  suspend fun switchTenant(targetTenantId: String): AuthenticationState
  suspend fun submitCompanyRegistration(request: CompanyRegistrationRequestDto): Result<CompanyRegistrationResult>
  suspend fun activateOwnerAccount(request: OwnerActivationRequest): Result<OwnerActivationResult>
  suspend fun requestPasswordRecovery(email: String): Result<String>
  suspend fun updatePasswordAuthenticated(newPassword: String): Result<Unit>
  suspend fun acceptInvitation(rawToken: String, email: String, newPassword: String?): Result<String>
  suspend fun checkPermission(tenantId: String, permissionCode: String): Result<ServerPermissionCheckResult>
  suspend fun logout(allDevices: Boolean): AuthenticationState
  suspend fun fetchReadiness(): AuthReadinessSnapshot
}

class SupabaseNexAuthRepository(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val dataSource: SupabaseAuthHttpDataSource = SupabaseAuthHttpDataSource(configProvider),
  private val sessionStore: EncryptedAuthSessionStore = InMemoryEncryptedAuthSessionStore(),
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) : NexAuthRepository {

  private val mutex = Mutex()

  override val mode: AuthBackendMode
    get() =
      if (configProvider().isConfigured) AuthBackendMode.LIVE_SUPABASE
      else AuthBackendMode.BLOCKED_NOT_CONFIGURED

  override suspend fun restoreSession(): AuthenticationState = mutex.withLock {
    if (!configProvider().isConfigured) {
      return@withLock AuthenticationState.Unauthenticated(
        "BLOCKED: Proyek Supabase live belum dikonfigurasi. Isi SUPABASE_URL & SUPABASE_ANON_KEY di Secrets.",
      )
    }
    val tokens = sessionStore.loadTokens()
      ?: return@withLock AuthenticationState.Unauthenticated()

    val validTokens =
      if (tokens.isExpiredAt(clockMs())) {
        try {
          val refreshed = dataSource.refreshSession(tokens.refreshToken, tokens.email)
          sessionStore.saveTokens(refreshed)
          refreshed
        } catch (err: AuthBackendException) {
          if (err.category != AuthErrorCategory.NETWORK_ERROR && err.category != AuthErrorCategory.RATE_LIMITED) {
            sessionStore.clearAll()
          }
          return@withLock err.toAuthenticationState(tokens.email)
        }
      } else {
        tokens
      }

    return@withLock try {
      val previousTenant = sessionStore.loadActiveSession()?.activeTenantId
      val session = dataSource.resolveContext(validTokens.accessToken, previousTenant, fallbackEmail = validTokens.email)
      resolveStateFromSession(session)
    } catch (err: AuthBackendException) {
      if (err.category == AuthErrorCategory.SESSION_EXPIRED ||
        err.category == AuthErrorCategory.INVALID_CREDENTIALS ||
        err.category == AuthErrorCategory.MEMBERSHIP_REVOKED ||
        err.category == AuthErrorCategory.ACCOUNT_SUSPENDED ||
        err.category == AuthErrorCategory.PLATFORM_ADMIN_BLOCKED
      ) {
        sessionStore.clearAll()
      }
      err.toAuthenticationState(validTokens.email)
    }
  }

  override suspend fun signIn(email: String, password: String): AuthenticationState =
    signIn(email, password, rememberSession = true)

  override suspend fun signIn(email: String, password: String, rememberSession: Boolean): AuthenticationState = mutex.withLock {
    if (email.isBlank() || password.isBlank()) {
      return@withLock AuthenticationState.AuthorizationFailed(
        message = "Email dan kata sandi wajib diisi.",
        category = AuthErrorCategory.VALIDATION_ERROR,
      )
    }
    val normalizedEmail = email.trim().lowercase()
    return@withLock try {
      val tokens = dataSource.signInWithPassword(normalizedEmail, password)
      sessionStore.setRememberSession(rememberSession)
      sessionStore.saveTokens(tokens)
      val session = dataSource.resolveContext(tokens.accessToken, fallbackEmail = tokens.email)
      resolveStateFromSession(session)
    } catch (err: AuthBackendException) {
      if (err.category == AuthErrorCategory.PLATFORM_ADMIN_BLOCKED ||
        err.category == AuthErrorCategory.ACCOUNT_SUSPENDED ||
        err.category == AuthErrorCategory.MEMBERSHIP_REVOKED
      ) {
        sessionStore.clearAll()
      }
      err.toAuthenticationState(normalizedEmail)
    }
  }

  override suspend fun currentAccessToken(): String? = mutex.withLock {
    val tokens = sessionStore.loadTokens() ?: return@withLock null
    if (!configProvider().isConfigured) return@withLock null
    val valid = if (tokens.isExpiredAt(clockMs())) {
      try {
        dataSource.refreshSession(tokens.refreshToken, tokens.email).also(sessionStore::saveTokens)
      } catch (_: AuthBackendException) {
        return@withLock null
      }
    } else tokens
    valid.accessToken.takeIf { it.isNotBlank() }
  }

  override suspend fun refreshSession(): AuthenticationState = mutex.withLock {
    val tokens = sessionStore.loadTokens()
      ?: return@withLock AuthenticationState.SessionExpired("Tidak ada sesi tersimpan untuk diperbarui.")
    return@withLock try {
      val refreshed = dataSource.refreshSession(tokens.refreshToken, tokens.email)
      sessionStore.saveTokens(refreshed)
      val session =
        dataSource.resolveContext(
          refreshed.accessToken,
          sessionStore.loadActiveSession()?.activeTenantId,
          fallbackEmail = refreshed.email,
        )
      resolveStateFromSession(session)
    } catch (err: AuthBackendException) {
      if (err.category != AuthErrorCategory.NETWORK_ERROR && err.category != AuthErrorCategory.RATE_LIMITED) {
        sessionStore.clearAll()
      }
      err.toAuthenticationState(tokens.email)
    }
  }

  override suspend fun switchTenant(targetTenantId: String): AuthenticationState = mutex.withLock {
    val tokens = sessionStore.loadTokens()
      ?: return@withLock AuthenticationState.SessionExpired("Sesi berakhir. Silakan masuk kembali.")
    val oldTenantId = sessionStore.loadActiveSession()?.activeTenantId
    return@withLock try {
      val switched = dataSource.switchTenant(tokens.accessToken, targetTenantId, fallbackEmail = tokens.email)
      sessionStore.evictTenantScopedCache(oldTenantId)
      resolveStateFromSession(switched)
    } catch (err: AuthBackendException) {
      err.toAuthenticationState(tokens.email)
    }
  }

  override suspend fun submitCompanyRegistration(
    request: CompanyRegistrationRequestDto,
  ): Result<CompanyRegistrationResult> =
    runCatching { dataSource.submitCompanyRegistration(request) }

  override suspend fun activateOwnerAccount(
    request: OwnerActivationRequest,
  ): Result<OwnerActivationResult> =
    runCatching { dataSource.activateOwnerAccount(request) }

  override suspend fun requestPasswordRecovery(email: String): Result<String> =
    runCatching { dataSource.requestPasswordRecovery(email) }

  override suspend fun updatePasswordAuthenticated(newPassword: String): Result<Unit> = mutex.withLock {
    val tokens = sessionStore.loadTokens()
      ?: return@withLock Result.failure(AuthBackendException(AuthErrorCategory.SESSION_EXPIRED, "Sesi tidak aktif."))
    return@withLock runCatching { dataSource.updateAuthenticatedPassword(tokens.accessToken, newPassword) }
  }

  override suspend fun acceptInvitation(
    rawToken: String,
    email: String,
    newPassword: String?,
  ): Result<String> =
    runCatching {
      val accessToken = sessionStore.loadTokens()?.accessToken
      val resp = dataSource.acceptInvitation(rawToken, email, newPassword, accessToken)
      resp.optString("message", "Undangan diterima dan keanggotaan tenant diaktifkan.")
    }

  override suspend fun checkPermission(
    tenantId: String,
    permissionCode: String,
  ): Result<ServerPermissionCheckResult> = mutex.withLock {
    val tokens = sessionStore.loadTokens()
      ?: return@withLock Result.failure(AuthBackendException(AuthErrorCategory.SESSION_EXPIRED, "Sesi tidak aktif."))
    return@withLock runCatching { dataSource.authorizePermission(tokens.accessToken, tenantId, permissionCode) }
  }

  override suspend fun logout(allDevices: Boolean): AuthenticationState = mutex.withLock {
    val tokens = sessionStore.loadTokens()
    if (tokens != null && configProvider().isConfigured) {
      runCatching {
        if (allDevices) {
          dataSource.revokeSessions(tokens.accessToken, allDevices = true)
          dataSource.logout(tokens.accessToken, scope = "global")
        } else {
          dataSource.logout(tokens.accessToken, scope = "local")
        }
      }
    }
    sessionStore.clearAll()
    return@withLock AuthenticationState.Unauthenticated(
      if (allDevices) "Seluruh sesi di semua perangkat telah dicabut."
      else "Berhasil keluar dari sesi ini.",
    )
  }

  override suspend fun fetchReadiness(): AuthReadinessSnapshot =
    runCatching { dataSource.fetchReadinessStatus(sessionStore.loadTokens()?.accessToken) }
      .getOrElse {
        AuthReadinessSnapshot(
          mode = mode,
          supabaseConfigured = configProvider().isConfigured,
          smtpConfigured = false,
          totpMfaConfigured = false,
          autoProvisionEnabled = false,
          detail = it.message ?: "Gagal memeriksa status kesiapan server.",
        )
      }

  private fun resolveStateFromSession(session: UnifiedAuthSession): AuthenticationState {
    if (session.activeMembership?.role == NexRole.PLATFORM_SUPER_ADMIN ||
      session.surface == AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN
    ) {
      sessionStore.clearAll()
      return AuthenticationState.AuthorizationFailed(
        message = "Platform Super Admin hanya dapat diakses melalui portal web terpisah — diblokir di Android.",
        category = AuthErrorCategory.PLATFORM_ADMIN_BLOCKED,
      )
    }
    val now = clockMs()
    val usable = session.availableMemberships.filter { it.isUsableAt(now) }
    if (usable.isEmpty()) {
      val revoked = session.availableMemberships.firstOrNull {
        it.lifecycleState == MembershipLifecycleState.REVOKED
      }
      val suspendedMembership = session.availableMemberships.firstOrNull {
        it.lifecycleState == MembershipLifecycleState.SUSPENDED
      }
      val suspendedTenant = session.availableMemberships.firstOrNull {
        it.tenantStatus.uppercase() in setOf("SUSPENDED", "CLOSED", "ARCHIVED")
      }
      sessionStore.clearActiveSession()
      return when {
        revoked != null ->
          AuthenticationState.MembershipRevoked(revoked.tenantName, "Keanggotaan tenant pada ${revoked.tenantName} telah dicabut.")
        suspendedMembership != null ->
          AuthenticationState.AccountSuspended("Keanggotaan Anda pada ${suspendedMembership.tenantName} sedang ditangguhkan.")
        suspendedTenant != null ->
          AuthenticationState.AccountSuspended("Perusahaan ${suspendedTenant.tenantName} sedang ditangguhkan atau tidak aktif (${suspendedTenant.tenantStatus}).")
        else -> AuthenticationState.InvitationRequired(
          email = session.email,
          message = "Akun belum terhubung dengan tenant aktif. Terima undangan perusahaan terlebih dahulu.",
        )
      }
    }

    val verifiedActive =
      session.activeMembership?.let { cur ->
        usable.firstOrNull { it.membershipId == cur.membershipId || it.tenantId == cur.tenantId }
      }

    if (verifiedActive == null && usable.size > 1) {
      val selectionSession =
        session.copy(
          activeTenantId = null,
          activeMembership = null,
          availableMemberships = usable,
        )
      sessionStore.saveActiveSession(selectionSession)
      return AuthenticationState.TenantSelectionRequired(selectionSession, usable)
    }

    val chosen = verifiedActive ?: usable.first()
    val normalizedSession =
      session.copy(
        activeTenantId = chosen.tenantId,
        activeMembership = chosen,
        availableMemberships = usable,
        permissions = IamPermissionCatalog.permissionsForRole(chosen.role)
          .filter { it.code in chosen.permissionCodes },
        permissionEpoch = chosen.permissionEpoch,
        mfaRequiredForActiveRole = IamPermissionCatalog.requiresMfaInProduction(chosen.role),
      )
    sessionStore.saveActiveSession(normalizedSession)
    sessionStore.putTenantScopedCache(chosen.tenantId, "session_marker", normalizedSession.sessionId)
    return AuthenticationState.Authenticated(normalizedSession)
  }

  private fun AuthBackendException.toAuthenticationState(email: String): AuthenticationState =
    when (category) {
      AuthErrorCategory.EMAIL_NOT_VERIFIED ->
        AuthenticationState.EmailVerificationRequired(
          email = email,
          smtpReadiness = EmailDeliveryReadiness.NOT_READY,
          message = message,
        )
      AuthErrorCategory.ACCOUNT_SUSPENDED -> AuthenticationState.AccountSuspended(message)
      AuthErrorCategory.MEMBERSHIP_REVOKED -> AuthenticationState.MembershipRevoked(null, message)
      AuthErrorCategory.SESSION_EXPIRED -> AuthenticationState.SessionExpired(message)
      AuthErrorCategory.NETWORK_ERROR, AuthErrorCategory.RATE_LIMITED ->
        AuthenticationState.NetworkError(message, retryable = true)
      else -> AuthenticationState.AuthorizationFailed(message, category)
    }
}
