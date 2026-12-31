package com.example.core.auth

import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * NEXHR PHASE 01B — REAL SUPABASE GOTRUE & AUTH GATEWAY HTTPS DATA SOURCE
 *
 * Security invariants:
 * - Strictly enforces HTTPS-only URLs.
 * - Uses ONLY `SUPABASE_ANON_KEY` (publishable key) + user Bearer JWT; NEVER `service_role`.
 * - Never logs access tokens, refresh tokens, passwords, or raw invite tokens.
 * - Rejects calls immediately with `BACKEND_NOT_CONFIGURED` when Supabase credentials are placeholders.
 */

data class AuthHttpResponse(
  val statusCode: Int,
  val body: String,
)

interface AuthHttpTransport {
  suspend fun request(
    method: String,
    url: String,
    headers: Map<String, String>,
    jsonBody: String? = null,
  ): AuthHttpResponse
}

class HttpUrlConnectionAuthTransport(
  private val connectTimeoutMs: Int = 15_000,
  private val readTimeoutMs: Int = 15_000,
) : AuthHttpTransport {

  override suspend fun request(
    method: String,
    url: String,
    headers: Map<String, String>,
    jsonBody: String?,
  ): AuthHttpResponse = withContext(Dispatchers.IO) {
    val parsedUrl = URL(url)
    if (!parsedUrl.protocol.equals("https", ignoreCase = true)) {
      throw AuthBackendException(
        category = AuthErrorCategory.VALIDATION_ERROR,
        message = "Koneksi autentikasi hanya diizinkan melalui HTTPS.",
      )
    }

    val conn = (parsedUrl.openConnection() as HttpURLConnection).apply {
      requestMethod = method
      connectTimeout = connectTimeoutMs
      readTimeout = readTimeoutMs
      useCaches = false
      doInput = true
      headers.forEach { (k, v) -> setRequestProperty(k, v) }
    }

    try {
      if (jsonBody != null) {
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.outputStream.use { os ->
          os.write(jsonBody.toByteArray(Charsets.UTF_8))
          os.flush()
        }
      }
      val status = conn.responseCode
      val stream = if (status in 200..299) conn.inputStream else conn.errorStream
      val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
      AuthHttpResponse(statusCode = status, body = body)
    } catch (io: IOException) {
      throw AuthBackendException(
        category = AuthErrorCategory.NETWORK_ERROR,
        message = "Tidak dapat menjangkau server autentikasi NexHR. Periksa koneksi jaringan Anda.",
        retryable = true,
        cause = io,
      )
    } finally {
      conn.disconnect()
    }
  }
}

class SupabaseAuthHttpDataSource(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val transport: AuthHttpTransport = HttpUrlConnectionAuthTransport(),
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) {

  private fun requireReadyConfig(): Pair<SupabaseConfig, GoTrueEndpointContract> {
    val cfg = configProvider()
    if (cfg.publishableAnonKey.isNotBlank() && !cfg.isSafePublishableKey) {
      throw AuthBackendException(
        category = AuthErrorCategory.PERMISSION_DENIED,
        message = "Konfigurasi kunci klien tidak aman (kunci server terdeteksi dan ditolak).",
      )
    }
    if (!cfg.isConfigured) {
      throw AuthBackendException(
        category = AuthErrorCategory.BACKEND_NOT_CONFIGURED,
        message = "BLOCKED: Proyek Supabase live belum dikonfigurasi (isi SUPABASE_URL & SUPABASE_ANON_KEY).",
      )
    }
    return cfg to SupabaseGoTrueContract.buildContract(cfg)
  }

  private fun baseHeaders(cfg: SupabaseConfig, bearerJwt: String? = null): Map<String, String> =
    buildMap {
      put("apikey", cfg.publishableAnonKey)
      put("Accept", "application/json")
      if (!bearerJwt.isNullOrBlank()) {
        put("Authorization", "Bearer $bearerJwt")
      }
    }

  suspend fun signInWithPassword(email: String, password: String): AuthTokensBundle {
    val (cfg, contract) = requireReadyConfig()
    val payload =
      JSONObject()
        .put("email", email.trim().lowercase())
        .put("password", password)
        .toString()
    val resp = transport.request("POST", contract.signInWithPasswordUrl, baseHeaders(cfg), payload)
    if (resp.statusCode !in 200..299) {
      throw mapHttpError(resp, defaultCategory = AuthErrorCategory.INVALID_CREDENTIALS)
    }
    return parseTokensBundle(resp.body, fallbackEmail = email.trim().lowercase())
  }

  suspend fun refreshSession(refreshToken: String, fallbackEmail: String): AuthTokensBundle {
    val (cfg, contract) = requireReadyConfig()
    val payload = JSONObject().put("refresh_token", refreshToken).toString()
    val resp = transport.request("POST", contract.refreshTokenUrl, baseHeaders(cfg), payload)
    if (resp.statusCode !in 200..299) {
      throw mapHttpError(resp, defaultCategory = AuthErrorCategory.SESSION_EXPIRED)
    }
    return parseTokensBundle(resp.body, fallbackEmail = fallbackEmail)
  }

  suspend fun requestPasswordRecovery(email: String): String {
    val (cfg, contract) = requireReadyConfig()
    val payload = JSONObject().put("email", email.trim().lowercase()).toString()
    val resp = transport.request("POST", contract.recoverPasswordUrl, baseHeaders(cfg), payload)
    if (resp.statusCode !in 200..299 && resp.statusCode != 404) {
      throw mapHttpError(resp, defaultCategory = AuthErrorCategory.NETWORK_ERROR)
    }
    return "Jika email terdaftar pada sistem NexHR, tautan pemulihan kata sandi akan dikirim melalui gateway email resmi."
  }

  suspend fun updateAuthenticatedPassword(accessToken: String, newPassword: String) {
    val (cfg, contract) = requireReadyConfig()
    val payload = JSONObject().put("password", newPassword).toString()
    val resp = transport.request("PUT", contract.updateUserUrl, baseHeaders(cfg, accessToken), payload)
    if (resp.statusCode !in 200..299) {
      throw mapHttpError(resp, defaultCategory = AuthErrorCategory.PERMISSION_DENIED)
    }
  }

  suspend fun logout(accessToken: String, scope: String = "local") {
    val (cfg, contract) = requireReadyConfig()
    val url = "${contract.logoutUrl}?scope=$scope"
    val resp = transport.request("POST", url, baseHeaders(cfg, accessToken), "{}")
    if (resp.statusCode !in 200..299 && resp.statusCode != 401) {
      throw mapHttpError(resp, defaultCategory = AuthErrorCategory.NETWORK_ERROR)
    }
  }

  suspend fun submitCompanyRegistration(req: CompanyRegistrationRequestDto): CompanyRegistrationResult {
    req.validate().onFailure {
      throw AuthBackendException(AuthErrorCategory.VALIDATION_ERROR, it.message ?: "Data pendaftaran tidak valid.")
    }
    requireReadyConfig()
    val json = callGateway(
      action = "submit_company_registration",
      bearerJwt = null,
      params =
        JSONObject()
          .put("legal_name", req.legalName.trim())
          .put("display_name", req.displayName.trim())
          .put("business_email", req.businessEmail.trim().lowercase())
          .put("phone", req.phone.trim())
          .put("industry", req.industry.trim())
          .put("address", req.address.trim())
          .put("contact_name", req.contactName.trim())
          .put("contact_title", req.contactTitle.trim())
          .put("registration_source", req.registrationSource),
    )
    val approvalRaw = json.optString("approval_status", "PENDING_APPROVAL")
    val status =
      runCatching { CompanyRegistrationApprovalStatus.valueOf(approvalRaw) }
        .getOrDefault(CompanyRegistrationApprovalStatus.PENDING_APPROVAL)
    return CompanyRegistrationResult(
      registrationId = json.optString("registration_id"),
      legalName = req.legalName.trim(),
      displayName = req.displayName.trim(),
      businessEmail = req.businessEmail.trim().lowercase(),
      approvalStatus = status,
      message = json.optString("message", "Pendaftaran diterima dan menunggu persetujuan Platform Super Admin."),
      autoProvisionAllowed = json.optBoolean("auto_provision_allowed", false),
      provisionedTenantId = json.optString("tenant_id").takeIf { it.isNotBlank() && it != "null" },
    )
  }

  suspend fun activateOwnerAccount(req: OwnerActivationRequest): OwnerActivationResult {
    val json = callGateway(
      action = "activate_owner",
      bearerJwt = null,
      params =
        JSONObject()
          .put("raw_token", req.rawToken.trim())
          .put("owner_email", req.ownerEmail.trim().lowercase())
          .put("full_name", req.fullName.trim())
          .put("phone", req.phone.trim())
          .put("new_password", req.newPassword),
    )
    return OwnerActivationResult(
      tenantId = json.getString("tenant_id"),
      tenantName = json.optString("tenant_name", ""),
      membershipId = json.optString("membership_id", ""),
      authUserId = json.optString("auth_user_id", ""),
      role = parseRole(json.optString("role", NexRole.TENANT_OWNER.name)),
      linkedEmployeeId = json.optString("employee_id").takeIf { it.isNotBlank() && it != "null" },
      tenantStatus = json.optString("tenant_status", "TRIAL"),
    )
  }

  suspend fun resolveContext(
    accessToken: String,
    preferredTenantId: String? = null,
    fallbackEmail: String = "",
  ): UnifiedAuthSession {
    val params =
      JSONObject()
        .put("clientSurface", AuthClientSurface.ANDROID.wireName)
        .apply {
          if (!preferredTenantId.isNullOrBlank()) put("requestedTenantId", preferredTenantId)
        }
    val json = callGateway(action = "resolve_context", bearerJwt = accessToken, params = params)
    return parseSessionFromGateway(json, fallbackEmail = fallbackEmail)
  }

  suspend fun switchTenant(
    accessToken: String,
    targetTenantId: String,
    fallbackEmail: String = "",
  ): UnifiedAuthSession {
    val json = callGateway(
      action = "switch_tenant",
      bearerJwt = accessToken,
      params =
        JSONObject()
          .put("clientSurface", AuthClientSurface.ANDROID.wireName)
          .put("requestedTenantId", targetTenantId),
    )
    return parseSessionFromGateway(json, fallbackEmail = fallbackEmail)
  }

  suspend fun createInvitation(
    accessToken: String,
    tenantId: String,
    recipientEmail: String,
    fullName: String,
    role: NexRole,
    employeeId: String?,
  ): JSONObject =
    callGateway(
      action = "create_invitation",
      bearerJwt = accessToken,
      params =
        JSONObject()
          .put("tenant_id", tenantId)
          .put("email", recipientEmail.trim().lowercase())
          .put("full_name", fullName.trim())
          .put("role_code", role.name)
          .put("employee_id", employeeId?.takeIf { it.isNotBlank() } ?: JSONObject.NULL),
    )

  suspend fun acceptInvitation(
    rawToken: String,
    email: String,
    newPassword: String?,
    accessToken: String? = null,
  ): JSONObject =
    callGateway(
      action = "accept_invitation",
      bearerJwt = accessToken,
      params =
        JSONObject()
          .put("raw_token", rawToken.trim())
          .put("email", email.trim().lowercase())
          .apply {
            if (!newPassword.isNullOrBlank()) put("new_password", newPassword)
          },
    )

  suspend fun revokeInvitation(
    accessToken: String,
    tenantId: String,
    invitationId: String,
    reason: String,
  ): JSONObject =
    callGateway(
      action = "revoke_invitation",
      bearerJwt = accessToken,
      params =
        JSONObject()
          .put("tenant_id", tenantId)
          .put("invitation_id", invitationId)
          .put("reason", reason),
    )

  suspend fun manageMembershipStatus(
    accessToken: String,
    tenantId: String,
    membershipId: String,
    newStatus: AccountLifecycleStatus,
    reason: String,
  ): MembershipStatusUpdateResult {
    val json = callGateway(
      action = "manage_membership_status",
      bearerJwt = accessToken,
      params =
        JSONObject()
          .put("tenant_id", tenantId)
          .put("membership_id", membershipId)
          .put("new_status", newStatus.wireName)
          .put("reason", reason),
    )
    return MembershipStatusUpdateResult(
      membershipId = membershipId,
      newStatus = newStatus,
      permissionEpoch = json.optInt("permission_epoch", 1),
      revokedSessionsCount = json.optInt("revoked_sessions_count", 0),
    )
  }

  suspend fun authorizePermission(
    accessToken: String,
    tenantId: String,
    permissionCode: String,
    targetBranchId: String? = null,
    targetDepartmentId: String? = null,
  ): ServerPermissionCheckResult {
    val json = callGateway(
      action = "authorize_permission",
      bearerJwt = accessToken,
      params =
        JSONObject()
          .put("tenant_id", tenantId)
          .put("permission_code", permissionCode)
          .apply {
            if (!targetBranchId.isNullOrBlank()) put("target_branch_id", targetBranchId)
            if (!targetDepartmentId.isNullOrBlank()) put("target_department_id", targetDepartmentId)
          },
    )
    return ServerPermissionCheckResult(
      allowed = json.optBoolean("allowed", false),
      permissionCode = permissionCode,
      tenantId = tenantId,
      scopeLevel = json.optString("scope_level").takeIf { it.isNotBlank() && it != "null" },
      reason = json.optString("reason", ""),
    )
  }

  suspend fun revokeSessions(accessToken: String, allDevices: Boolean): JSONObject =
    callGateway(
      action = "revoke_sessions",
      bearerJwt = accessToken,
      params = JSONObject().put("all_devices", allDevices),
    )

  suspend fun fetchReadinessStatus(accessToken: String? = null): AuthReadinessSnapshot {
    val cfg = configProvider()
    if (!cfg.isConfigured) {
      return AuthReadinessSnapshot(
        mode = AuthBackendMode.BLOCKED_NOT_CONFIGURED,
        supabaseConfigured = false,
        smtpConfigured = false,
        totpMfaConfigured = false,
        autoProvisionEnabled = false,
        detail = "BLOCKED: Proyek Supabase live belum dikonfigurasi.",
      )
    }
    val json = callGateway(action = "readiness_status", bearerJwt = accessToken, params = JSONObject())
    return AuthReadinessSnapshot(
      mode = AuthBackendMode.LIVE_SUPABASE,
      supabaseConfigured = true,
      smtpConfigured = json.optBoolean("smtp_configured", false),
      totpMfaConfigured = json.optBoolean("mfa_totp_enabled", false),
      autoProvisionEnabled = json.optBoolean("auto_provision_enabled", false),
      detail = json.optString("detail", "Terhubung ke nexhr-auth-gateway"),
    )
  }

  private suspend fun callGateway(
    action: String,
    bearerJwt: String?,
    params: JSONObject,
  ): JSONObject {
    val (cfg, contract) = requireReadyConfig()
    val body = params.put("action", action).toString()
    val resp = transport.request("POST", contract.authGatewayEdgeUrl, baseHeaders(cfg, bearerJwt), body)
    if (resp.statusCode !in 200..299) {
      throw mapHttpError(resp, defaultCategory = AuthErrorCategory.PERMISSION_DENIED)
    }
    return runCatching { JSONObject(resp.body) }
      .getOrElse {
        throw AuthBackendException(
          category = AuthErrorCategory.NETWORK_ERROR,
          message = "Respons server autentikasi tidak valid.",
          httpStatus = resp.statusCode,
        )
      }
  }

  private fun parseTokensBundle(body: String, fallbackEmail: String): AuthTokensBundle {
    val json =
      runCatching { JSONObject(body) }
        .getOrElse {
          throw AuthBackendException(AuthErrorCategory.NETWORK_ERROR, "Format token dari server tidak valid.")
        }
    val access = json.optString("access_token")
    val refresh = json.optString("refresh_token")
    val expiresInSec = json.optLong("expires_in", 3600L)
    val userObj = json.optJSONObject("user")
    val userId = userObj?.optString("id").orEmpty()
    val email = userObj?.optString("email").takeIf { !it.isNullOrBlank() } ?: fallbackEmail
    if (access.isBlank() || refresh.isBlank()) {
      throw AuthBackendException(AuthErrorCategory.INVALID_CREDENTIALS, "Server tidak mengembalikan sesi yang valid.")
    }
    return AuthTokensBundle(
      accessToken = access,
      refreshToken = refresh,
      tokenType = json.optString("token_type", "bearer"),
      expiresAtEpochMs = clockMs() + expiresInSec * 1000L,
      userId = userId,
      email = email,
    )
  }

  private fun parseSessionFromGateway(rawJson: JSONObject, fallbackEmail: String = ""): UnifiedAuthSession {
    val json = rawJson.optJSONObject("context") ?: rawJson
    val identityKind = json.optString("identity_kind", "").uppercase()
    if (identityKind == "PLATFORM_SUPER_ADMIN") {
      throw AuthBackendException(
        category = AuthErrorCategory.PLATFORM_ADMIN_BLOCKED,
        message = "Platform Super Admin hanya dapat diakses melalui portal web terpisah — diblokir di Android.",
      )
    }
    val accountStatus = json.optString("account_status", "").uppercase()
    if (accountStatus in setOf("SUSPENDED", "DISABLED", "DEACTIVATED")) {
      throw AuthBackendException(
        category = AuthErrorCategory.ACCOUNT_SUSPENDED,
        message = "Akun Anda sedang ditangguhkan atau dinonaktifkan oleh administrator.",
      )
    }

    val now = clockMs()
    val memArray = json.optJSONArray("memberships") ?: JSONArray()
    val userId = json.optString("user_id")
    val resolvedEmail = json.optString("email").ifBlank { fallbackEmail }
    val resolvedFullName = json.optString("full_name").ifBlank { resolvedEmail.ifBlank { "Pengguna NexHR" } }
    val memberships = buildList {
      for (i in 0 until memArray.length()) {
        val m = memArray.getJSONObject(i)
        val rawScope =
          m.optString("scope_type")
            .ifBlank { m.optString("scope_level", IamScopeLevel.OWN_RECORDS.name) }
        val rawLifecycle =
          m.optString("lifecycle_state")
            .ifBlank { m.optString("status", "ACTIVE") }
        val branchIds =
          buildSet {
            m.optString("branch_id").takeIf { it.isNotBlank() && it != "null" }?.let { add(it) }
            val arr = m.optJSONArray("scoped_branch_ids")
            if (arr != null) {
              for (j in 0 until arr.length()) add(arr.optString(j))
            }
          }.filter { it.isNotBlank() }.toSet()
        val deptIds =
          buildSet {
            m.optString("department_id").takeIf { it.isNotBlank() && it != "null" }?.let { add(it) }
            val arr = m.optJSONArray("scoped_department_ids")
            if (arr != null) {
              for (j in 0 until arr.length()) add(arr.optString(j))
            }
          }.filter { it.isNotBlank() }.toSet()
        // Missing permission_codes intentionally resolves to an empty set (fail closed).
        val permissionCodes = buildSet {
          val arr = m.optJSONArray("permission_codes") ?: JSONArray()
          for (j in 0 until arr.length()) {
            arr.optString(j).trim().takeIf { it.isNotEmpty() && it != "null" }?.let(::add)
          }
        }
        add(
          TenantMembershipRecord(
            membershipId = m.optString("membership_id"),
            tenantId = m.optString("tenant_id"),
            tenantName = m.optString("tenant_name"),
            tenantStatus = m.optString("tenant_status", "ACTIVE"),
            authUserId = userId,
            role = parseRole(m.optString("role_code", NexRole.EMPLOYEE.name)),
            scopeLevel = parseScope(rawScope),
            scopedBranchIds = branchIds,
            scopedDepartmentIds = deptIds,
            linkedEmployeeId = m.optString("employee_id").takeIf { it.isNotBlank() && it != "null" },
            lifecycleState = parseMembershipLifecycle(rawLifecycle),
            permissionEpoch = m.optInt("permission_epoch", 1),
            permissionCodes = permissionCodes,
          ),
        )
      }
    }
    val activeTenantId = json.optString("active_tenant_id").takeIf { it.isNotBlank() && it != "null" }
    // Never silently fall back to another tenant when the server explicitly selected one.
    // A stale/unknown active_tenant_id must resolve to no active membership (fail closed).
    // The server is authoritative: no active tenant means no active membership.
    // Never auto-select an arbitrary membership on the client.
    val activeMembership = activeTenantId?.let { selectedTenantId ->
      memberships.firstOrNull { it.tenantId == selectedTenantId }
    }
    val roleForPerms = activeMembership?.role ?: NexRole.EMPLOYEE
    return UnifiedAuthSession(
      sessionId = json.optString("session_id").ifBlank { "srv-$userId-$now" },
      authUserId = userId,
      email = resolvedEmail,
      fullName = resolvedFullName,
      surface = AuthClientSurface.ANDROID,
      deviceLabel = "Android Handheld",
      activeTenantId = activeMembership?.tenantId,
      activeMembership = activeMembership,
      availableMemberships = memberships,
      // Keep the typed Android IAM model, but only retain rules granted by the
      // server-resolved membership. Module-specific codes (including Regulatory)
      // remain available on TenantMembershipRecord.permissionCodes.
      permissions = IamPermissionCatalog.permissionsForRole(roleForPerms)
        .filter { it.code in activeMembership?.permissionCodes.orEmpty() },
      mfaStatus = if (json.optBoolean("mfa_totp_enabled", false)) MfaConfigStatus.ENROLLMENT_PENDING else MfaConfigStatus.NOT_CONFIGURED,
      mfaRequiredForActiveRole = IamPermissionCatalog.requiresMfaInProduction(roleForPerms),
      permissionEpoch = activeMembership?.permissionEpoch ?: 1,
      issuedAtEpochMs = now,
      expiresAtEpochMs = now + 3_600_000L,
      lastReauthEpochMs = now,
    )
  }

  private fun mapHttpError(resp: AuthHttpResponse, defaultCategory: AuthErrorCategory): AuthBackendException {
    val msg =
      runCatching {
        val obj = JSONObject(resp.body)
        obj.optString("error_description")
          .ifBlank { obj.optString("error") }
          .ifBlank { obj.optString("message") }
      }.getOrDefault("")
    val lower = msg.lowercase()
    val category =
      when {
        resp.statusCode == 429 || "rate limit" in lower -> AuthErrorCategory.RATE_LIMITED
        "platform_super_admin" in lower || "platform super admin" in lower || "web-only" in lower || "web portal" in lower ->
          AuthErrorCategory.PLATFORM_ADMIN_BLOCKED
        "email not confirmed" in lower || "email_not_confirmed" in lower -> AuthErrorCategory.EMAIL_NOT_VERIFIED
        "suspend" in lower || "banned" in lower || "disabled" in lower || "deactivated" in lower ->
          AuthErrorCategory.ACCOUNT_SUSPENDED
        "revoked" in lower || "membership" in lower -> AuthErrorCategory.MEMBERSHIP_REVOKED
        resp.statusCode == 400 && defaultCategory == AuthErrorCategory.INVALID_CREDENTIALS ->
          AuthErrorCategory.INVALID_CREDENTIALS
        resp.statusCode == 401 ->
          if (defaultCategory == AuthErrorCategory.INVALID_CREDENTIALS) AuthErrorCategory.INVALID_CREDENTIALS
          else AuthErrorCategory.SESSION_EXPIRED
        resp.statusCode == 403 -> AuthErrorCategory.PERMISSION_DENIED
        resp.statusCode == 409 -> AuthErrorCategory.CONFLICT
        resp.statusCode in 500..599 -> AuthErrorCategory.NETWORK_ERROR
        else -> defaultCategory
      }
    val safeMessage =
      when (category) {
        AuthErrorCategory.INVALID_CREDENTIALS -> "Email atau kata sandi tidak valid."
        AuthErrorCategory.EMAIL_NOT_VERIFIED -> "Email akun belum terverifikasi. Selesaikan verifikasi email terlebih dahulu."
        AuthErrorCategory.ACCOUNT_SUSPENDED -> "Akun Anda sedang ditangguhkan atau dinonaktifkan oleh administrator."
        AuthErrorCategory.MEMBERSHIP_REVOKED -> "Keanggotaan tenant Anda telah dicabut atau tidak aktif."
        AuthErrorCategory.PLATFORM_ADMIN_BLOCKED -> "Platform Super Admin hanya dapat diakses melalui portal web terpisah."
        AuthErrorCategory.RATE_LIMITED -> "Terlalu banyak percobaan. Silakan tunggu beberapa saat sebelum mencoba lagi."
        AuthErrorCategory.SESSION_EXPIRED -> "Sesi telah berakhir. Silakan masuk kembali."
        AuthErrorCategory.NETWORK_ERROR -> "Layanan autentikasi sedang tidak tersedia. Coba kembali beberapa saat lagi."
        else -> msg.ifBlank { "Permintaan autentikasi ditolak oleh server (HTTP ${resp.statusCode})." }
      }
    return AuthBackendException(
      category = category,
      message = safeMessage,
      httpStatus = resp.statusCode,
      retryable = category == AuthErrorCategory.NETWORK_ERROR || category == AuthErrorCategory.RATE_LIMITED,
    )
  }

  private fun parseRole(raw: String): NexRole =
    when (raw.trim().uppercase()) {
      "PLATFORM_SUPER_ADMIN" -> NexRole.PLATFORM_SUPER_ADMIN
      "TENANT_OWNER" -> NexRole.TENANT_OWNER
      "TENANT_ADMIN" -> NexRole.TENANT_ADMIN
      "HR_ADMIN" -> NexRole.HR_ADMIN
      "HR_MANAGER" -> NexRole.HR_MANAGER
      "PAYROLL_ADMIN" -> NexRole.PAYROLL_ADMIN
      "FINANCE" -> NexRole.FINANCE
      "BRANCH_MANAGER" -> NexRole.BRANCH_MANAGER
      "DEPARTMENT_MANAGER", "MANAGER" -> NexRole.DEPARTMENT_MANAGER
      "SUPERVISOR" -> NexRole.SUPERVISOR
      else -> NexRole.EMPLOYEE
    }

  private fun parseScope(raw: String): IamScopeLevel =
    runCatching { IamScopeLevel.valueOf(raw.trim().uppercase()) }.getOrDefault(IamScopeLevel.OWN_RECORDS)

  private fun parseMembershipLifecycle(raw: String): MembershipLifecycleState =
    when (raw.trim().uppercase()) {
      "INVITED", "PENDING_INVITATION" -> MembershipLifecycleState.INVITED
      "PENDING_ACCEPTANCE", "PENDING_VERIFICATION" -> MembershipLifecycleState.PENDING_ACCEPTANCE
      "SUSPENDED", "DISABLED", "DEACTIVATED" -> MembershipLifecycleState.SUSPENDED
      "REVOKED" -> MembershipLifecycleState.REVOKED
      else -> MembershipLifecycleState.ACTIVE
    }
}
