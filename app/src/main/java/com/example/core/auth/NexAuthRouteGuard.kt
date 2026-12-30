package com.example.core.auth

import com.example.core.model.NexRole
import kotlinx.serialization.Serializable

/**
 * NEXHR — AUTHENTICATION, SESSION, TENANT, ROLE & PERMISSION ROUTE GUARDS
 *
 * Enforces fail-closed protection for all dashboards, deep links, and direct routes:
 * - AuthenticationGuard: rejects unauthenticated / initializing / errored states.
 * - SessionGuard: validates session non-revoked and non-expired.
 * - TenantGuard: requires valid active tenantId, active usable membership, and active tenant status.
 * - RoleGuard: maps every NexRole to its canonical Android dashboard and blocks PLATFORM_SUPER_ADMIN.
 * - PermissionGuard: verifies canonical Phase 01B permissions before allowing protected sub-routes.
 */

@Serializable
enum class NexProtectedRoute(
  val routePath: String,
  val displayName: String,
  val allowedRoles: Set<NexRole>,
  val requiredPermissionCode: String? = null,
) {
  DASHBOARD_HOME(
    routePath = "dashboard",
    displayName = "Beranda Utama",
    allowedRoles = NexAuthRouteGuard.ALL_ANDROID_ROLES,
  ),
  ATTENDANCE(
    routePath = "attendance",
    displayName = "Absensi & Kehadiran",
    allowedRoles = NexAuthRouteGuard.ALL_ANDROID_ROLES,
    requiredPermissionCode = Phase01BPermissionCodes.ATTENDANCE_READ_SELF,
  ),
  ATTENDANCE_EXCEPTIONS(
    routePath = "exceptions",
    displayName = "Keterlambatan & Izin",
    allowedRoles = NexAuthRouteGuard.ALL_ANDROID_ROLES,
    requiredPermissionCode = Phase01BPermissionCodes.ATTENDANCE_READ_SELF,
  ),
  LEAVE(
    routePath = "leave",
    displayName = "Cuti & Izin",
    allowedRoles = NexAuthRouteGuard.ALL_ANDROID_ROLES,
  ),
  INBOX(
    routePath = "inbox",
    displayName = "Kotak Masuk",
    allowedRoles = NexAuthRouteGuard.ALL_ANDROID_ROLES,
  ),
  PROFILE(
    routePath = "profile",
    displayName = "Profil & Pengaturan",
    allowedRoles = NexAuthRouteGuard.ALL_ANDROID_ROLES,
  ),
  SUPERVISOR_WORKSPACE(
    routePath = "supervisor",
    displayName = "Konsol Supervisor",
    allowedRoles = setOf(
      NexRole.SUPERVISOR,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
      NexRole.HR_MANAGER,
      NexRole.TENANT_ADMIN,
      NexRole.TENANT_OWNER,
    ),
    requiredPermissionCode = Phase01BPermissionCodes.ATTENDANCE_READ_TEAM,
  ),
  MANAGER_WORKSPACE(
    routePath = "manager",
    displayName = "Konsol Manager",
    allowedRoles = setOf(
      NexRole.BRANCH_MANAGER,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.TENANT_ADMIN,
      NexRole.TENANT_OWNER,
    ),
    requiredPermissionCode = Phase01BPermissionCodes.EMPLOYEE_READ_TEAM,
  ),
  HR_WORKSPACE(
    routePath = "hr",
    displayName = "Konsol HR Administration",
    allowedRoles = setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
    ),
    requiredPermissionCode = Phase01BPermissionCodes.EMPLOYEE_CREATE,
  ),
  PAYROLL_WORKSPACE(
    routePath = "payroll",
    displayName = "Konsol Payroll & Finance",
    allowedRoles = setOf(
      NexRole.PAYROLL_ADMIN,
      NexRole.FINANCE,
      NexRole.TENANT_OWNER,
    ),
    requiredPermissionCode = Phase01BPermissionCodes.PAYROLL_READ,
  ),
  TENANT_ADMIN_CONSOLE(
    routePath = "tenant-admin",
    displayName = "Konsol Pemilik & Admin Tenant",
    allowedRoles = setOf(
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    ),
    requiredPermissionCode = Phase01BPermissionCodes.TENANT_MANAGE,
  ),
  PLATFORM_ADMIN_WEB_ONLY(
    routePath = "platform-admin",
    displayName = "Platform Super Admin (Web Only)",
    allowedRoles = emptySet(),
  ),
}

enum class NexDashboardTarget {
  BLOCKED_WEB_ONLY,
  EMPLOYEE_DASHBOARD,
  SUPERVISOR_DASHBOARD,
  MANAGER_DASHBOARD,
  HR_DASHBOARD,
  PAYROLL_DASHBOARD,
  TENANT_OWNER_DASHBOARD,
}

sealed interface RouteAuthorizationResult {
  data class Allowed(
    val session: UnifiedAuthSession,
    val membership: TenantMembershipRecord,
    val dashboardTarget: NexDashboardTarget,
    val route: NexProtectedRoute,
  ) : RouteAuthorizationResult

  data class RedirectToAuth(
    val state: AuthenticationState,
    val reason: String,
    val preservedPendingRoute: NexProtectedRoute? = null,
  ) : RouteAuthorizationResult

  data class AccessDenied(
    val session: UnifiedAuthSession,
    val requestedRoute: NexProtectedRoute,
    val reason: String,
  ) : RouteAuthorizationResult

  data class BlockedPlatformSurface(
    val reason: String,
  ) : RouteAuthorizationResult
}

object NexAuthRouteGuard {

  val ALL_ANDROID_ROLES: Set<NexRole> =
    setOf(
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.PAYROLL_ADMIN,
      NexRole.FINANCE,
      NexRole.BRANCH_MANAGER,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.SUPERVISOR,
      NexRole.EMPLOYEE,
    )

  fun dashboardTargetForRole(role: NexRole): NexDashboardTarget =
    when (role) {
      NexRole.PLATFORM_SUPER_ADMIN -> NexDashboardTarget.BLOCKED_WEB_ONLY
      NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN -> NexDashboardTarget.TENANT_OWNER_DASHBOARD
      NexRole.HR_ADMIN, NexRole.HR_MANAGER -> NexDashboardTarget.HR_DASHBOARD
      NexRole.PAYROLL_ADMIN, NexRole.FINANCE -> NexDashboardTarget.PAYROLL_DASHBOARD
      NexRole.BRANCH_MANAGER, NexRole.DEPARTMENT_MANAGER -> NexDashboardTarget.MANAGER_DASHBOARD
      NexRole.SUPERVISOR -> NexDashboardTarget.SUPERVISOR_DASHBOARD
      NexRole.EMPLOYEE -> NexDashboardTarget.EMPLOYEE_DASHBOARD
    }

  fun parseProtectedRouteFromDeepLink(rawUri: String?): NexProtectedRoute? {
    if (rawUri.isNullOrBlank()) return null
    val normalized = rawUri.trim().lowercase()
    val path =
      normalized
        .substringAfter("://", normalized)
        .substringAfter("/", "")
        .substringBefore("?")
        .substringBefore("#")
        .trim('/')
    val segment = path.removePrefix("app/").trim('/')
    return when {
      segment.isBlank() || segment == "home" || segment == "dashboard" -> NexProtectedRoute.DASHBOARD_HOME
      segment == "attendance" || segment == "absensi" -> NexProtectedRoute.ATTENDANCE
      segment == "exceptions" || segment == "terlambat" -> NexProtectedRoute.ATTENDANCE_EXCEPTIONS
      segment == "leave" || segment == "cuti" -> NexProtectedRoute.LEAVE
      segment == "inbox" || segment == "masuk" -> NexProtectedRoute.INBOX
      segment == "profile" || segment == "profil" || segment == "settings" -> NexProtectedRoute.PROFILE
      segment == "supervisor" -> NexProtectedRoute.SUPERVISOR_WORKSPACE
      segment == "manager" || segment == "branch-manager" -> NexProtectedRoute.MANAGER_WORKSPACE
      segment == "hr" || segment == "hr-admin" -> NexProtectedRoute.HR_WORKSPACE
      segment == "payroll" || segment == "finance" -> NexProtectedRoute.PAYROLL_WORKSPACE
      segment == "tenant-admin" || segment == "tenant" || segment == "owner" -> NexProtectedRoute.TENANT_ADMIN_CONSOLE
      segment == "platform-admin" || segment == "super-admin" -> NexProtectedRoute.PLATFORM_ADMIN_WEB_ONLY
      else -> NexProtectedRoute.DASHBOARD_HOME
    }
  }

  sealed interface AuthDeepLinkTarget {
    data object ForgotPassword : AuthDeepLinkTarget
    data class ResetPassword(val token: String?) : AuthDeepLinkTarget
    data class Invitation(val token: String?) : AuthDeepLinkTarget
    data class Activation(val token: String?) : AuthDeepLinkTarget
  }

  fun parseAuthDeepLink(rawUri: String?): AuthDeepLinkTarget? {
    if (rawUri.isNullOrBlank()) return null
    val trimmed = rawUri.trim()
    val withoutFragment = trimmed.substringBefore("#")
    val pathPart =
      withoutFragment
        .substringAfter("://", withoutFragment)
        .substringAfter("/", "")
        .substringBefore("?")
        .lowercase()
        .trim('/')
        .removePrefix("app/")
        .trim('/')
    val queryPart = withoutFragment.substringAfter("?", "")
    val tokenParam =
      queryPart
        .split("&")
        .mapNotNull { kv ->
          val k = kv.substringBefore("=").lowercase()
          val v = kv.substringAfter("=", "")
          if (k == "token" && v.isNotBlank()) v else null
        }
        .firstOrNull()
    return when (pathPart) {
      "auth/forgot-password", "forgot-password" -> AuthDeepLinkTarget.ForgotPassword
      "auth/reset-password", "reset-password" -> AuthDeepLinkTarget.ResetPassword(tokenParam)
      "auth/invite", "invite", "invitation" -> AuthDeepLinkTarget.Invitation(tokenParam)
      "auth/activate", "activate", "activation" -> AuthDeepLinkTarget.Activation(tokenParam)
      else -> null
    }
  }

  /**
   * Executes AuthenticationGuard -> SessionGuard -> TenantGuard -> RoleGuard -> PermissionGuard in strict order.
   */
  fun authorize(
    authState: AuthenticationState,
    requestedRoute: NexProtectedRoute? = null,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): RouteAuthorizationResult {
    // 1. AuthenticationGuard
    if (authState !is AuthenticationState.Authenticated) {
      if (authState is AuthenticationState.AuthorizationFailed &&
        authState.category == AuthErrorCategory.PLATFORM_ADMIN_BLOCKED
      ) {
        return RouteAuthorizationResult.BlockedPlatformSurface(authState.message)
      }
      return RouteAuthorizationResult.RedirectToAuth(
        state = authState,
        reason = authState.statusTitle,
        preservedPendingRoute = requestedRoute,
      )
    }

    val session = authState.session

    // Surface / Platform Super Admin block
    if (session.surface == AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN ||
      session.activeMembership?.role == NexRole.PLATFORM_SUPER_ADMIN
    ) {
      return RouteAuthorizationResult.BlockedPlatformSurface(
        "Platform Super Admin hanya dapat diakses melalui portal web terpisah — diblokir pada aplikasi Android.",
      )
    }

    // 2. SessionGuard
    if (!session.isValidAt(nowEpochMs)) {
      return RouteAuthorizationResult.RedirectToAuth(
        state = AuthenticationState.SessionExpired("Sesi autentikasi telah berakhir atau dicabut. Silakan masuk kembali."),
        reason = "Sesi kedaluwarsa atau dicabut",
        preservedPendingRoute = requestedRoute,
      )
    }

    // 3. TenantGuard
    val membership = session.activeMembership
    val activeTenantId = session.activeTenantId
    if (activeTenantId.isNullOrBlank() || membership == null || membership.tenantId != activeTenantId) {
      return RouteAuthorizationResult.RedirectToAuth(
        state =
          AuthenticationState.InvitationRequired(
            email = session.email,
            message = "Akun belum terhubung dengan keanggotaan tenant aktif.",
          ),
        reason = "Keanggotaan tenant aktif tidak ditemukan",
        preservedPendingRoute = requestedRoute,
      )
    }

    if (membership.tenantStatus.uppercase() in setOf("SUSPENDED", "CLOSED", "ARCHIVED") ||
      membership.lifecycleState == MembershipLifecycleState.SUSPENDED
    ) {
      return RouteAuthorizationResult.RedirectToAuth(
        state =
          AuthenticationState.AccountSuspended(
            "Akses pada perusahaan ${membership.tenantName} sedang ditangguhkan atau tidak aktif.",
          ),
        reason = "Akun atau tenant ditangguhkan",
      )
    }

    if (membership.lifecycleState == MembershipLifecycleState.REVOKED) {
      return RouteAuthorizationResult.RedirectToAuth(
        state =
          AuthenticationState.MembershipRevoked(
            tenantName = membership.tenantName,
            reason = "Keanggotaan Anda pada ${membership.tenantName} telah dicabut.",
          ),
        reason = "Keanggotaan dicabut",
      )
    }

    if (!membership.isUsableAt(nowEpochMs)) {
      return RouteAuthorizationResult.RedirectToAuth(
        state =
          AuthenticationState.InvitationRequired(
            email = session.email,
            message = "Keanggotaan tenant belum aktif atau telah berakhir.",
          ),
        reason = "Keanggotaan tidak aktif",
      )
    }

    // 4. RoleGuard
    val role = membership.role
    val dashboardTarget = dashboardTargetForRole(role)
    if (dashboardTarget == NexDashboardTarget.BLOCKED_WEB_ONLY) {
      return RouteAuthorizationResult.BlockedPlatformSurface(
        "Peran Platform Super Admin hanya dapat diakses melalui portal web.",
      )
    }

    val route = requestedRoute ?: NexProtectedRoute.DASHBOARD_HOME
    if (route == NexProtectedRoute.PLATFORM_ADMIN_WEB_ONLY) {
      return RouteAuthorizationResult.BlockedPlatformSurface(
        "Rute Platform Super Admin diblokir pada aplikasi Android.",
      )
    }

    if (role !in route.allowedRoles) {
      return RouteAuthorizationResult.AccessDenied(
        session = session,
        requestedRoute = route,
        reason = "Peran ${role.displayName} tidak memiliki otorisasi untuk membuka ${route.displayName}.",
      )
    }

    // 5. PermissionGuard
    val requiredCode = route.requiredPermissionCode
    if (requiredCode != null && !verifyPermission(session, requiredCode, nowEpochMs)) {
      return RouteAuthorizationResult.AccessDenied(
        session = session,
        requestedRoute = route,
        reason = "Izin '$requiredCode' diperlukan untuk mengakses ${route.displayName}.",
      )
    }

    return RouteAuthorizationResult.Allowed(
      session = session,
      membership = membership,
      dashboardTarget = dashboardTarget,
      route = route,
    )
  }

  /**
   * Strict non-escalation guard for in-app view switching:
   * - Never allows PLATFORM_SUPER_ADMIN.
   * - Allows viewing own verified role or descending into personal EMPLOYEE self-service view
   *   (and subordinate views strictly within the verified role's domain).
   * - Strictly rejects upward privilege escalation or cross-domain jumps.
   */
  fun canSwitchViewRole(authorizedRole: NexRole, targetViewRole: NexRole): Boolean {
    if (authorizedRole == NexRole.PLATFORM_SUPER_ADMIN || targetViewRole == NexRole.PLATFORM_SUPER_ADMIN) {
      return false
    }
    if (targetViewRole == authorizedRole) return true
    if (targetViewRole == NexRole.EMPLOYEE) return true
    return when (authorizedRole) {
      NexRole.TENANT_OWNER ->
        targetViewRole in setOf(NexRole.TENANT_ADMIN)
      NexRole.HR_MANAGER ->
        targetViewRole in setOf(NexRole.HR_ADMIN)
      NexRole.FINANCE ->
        targetViewRole in setOf(NexRole.PAYROLL_ADMIN)
      NexRole.BRANCH_MANAGER, NexRole.DEPARTMENT_MANAGER ->
        targetViewRole in setOf(NexRole.SUPERVISOR)
      else -> false
    }
  }

  fun verifyPermission(
    session: UnifiedAuthSession,
    permissionCode: String,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Boolean {
    if (!session.isValidAt(nowEpochMs)) return false
    val membership = session.activeMembership ?: return false
    if (!membership.isUsableAt(nowEpochMs)) return false
    if (membership.role == NexRole.PLATFORM_SUPER_ADMIN) return false
    if (permissionCode !in Phase01BPermissionCodes.codesForRole(membership.role)) return false
    val mapped = Phase01BPermissionCodes.toResourceActionScope(permissionCode) ?: return false
    return session.permissions.any { it.resource == mapped.first && it.action == mapped.second }
  }
}
