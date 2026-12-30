package com.example.core.auth

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig

/**
 * NEXHR PHASE 01A — SUPABASE GOTRUE / AUTH GATEWAY CLIENT CONTRACT
 *
 * Defines the secure endpoint contracts against Supabase Auth GoTrue REST API and
 * `nexhr-auth-gateway` Edge Function.
 *
 * Security invariants:
 * - Uses ONLY `SUPABASE_URL` + `SUPABASE_ANON_KEY` (publishable key), never `service_role`.
 * - Rejects client calls when live Supabase project credentials are placeholders (`NOT_CONFIGURED`).
 * - Stores session references in memory/Android Keystore wrapper without persisting plaintext passwords.
 */

enum class LiveSupabaseAuthReadiness(val label: String) {
  BLOCKED_NOT_CONFIGURED("BLOCKED — Proyek Supabase Live Belum Dikonfigurasi"),
  READY_FOR_LIVE_HANDSHAKE("Siap Terhubung ke Supabase Auth GoTrue"),
}

data class GoTrueEndpointContract(
  val signInWithPasswordUrl: String,
  val refreshTokenUrl: String,
  val signUpUrl: String,
  val recoverPasswordUrl: String,
  val updateUserUrl: String,
  val logoutUrl: String,
  val authGatewayEdgeUrl: String,
  val readiness: LiveSupabaseAuthReadiness,
)

interface SecureSessionTokenStore {
  fun saveActiveSession(session: UnifiedAuthSession)
  fun loadActiveSession(): UnifiedAuthSession?
  fun clearActiveSession()
}

class InMemorySecureSessionStore : SecureSessionTokenStore {
  private var current: UnifiedAuthSession? = null
  private val cachedTenantData = mutableMapOf<String, String>()

  override fun saveActiveSession(session: UnifiedAuthSession) {
    current = session
  }

  override fun loadActiveSession(): UnifiedAuthSession? = current

  override fun clearActiveSession() {
    current = null
    cachedTenantData.clear()
  }

  fun putTenantScopedCache(tenantId: String, key: String, value: String) {
    cachedTenantData["$tenantId::$key"] = value
  }

  fun readTenantScopedCache(tenantId: String, key: String): String? =
    cachedTenantData["$tenantId::$key"]

  fun evictTenantScopedCache(tenantId: String?) {
    if (tenantId == null) {
      cachedTenantData.clear()
    } else {
      cachedTenantData.keys.removeAll { it.startsWith("$tenantId::") }
    }
  }
}

object SupabaseGoTrueContract {

  fun buildContract(config: SupabaseConfig = SupabaseRuntimeConfig.current()): GoTrueEndpointContract {
    val base = config.projectUrl.trim().trimEnd('/')
    val ready = config.isConfigured
    return GoTrueEndpointContract(
      signInWithPasswordUrl = "$base/auth/v1/token?grant_type=password",
      refreshTokenUrl = "$base/auth/v1/token?grant_type=refresh_token",
      signUpUrl = "$base/auth/v1/signup",
      recoverPasswordUrl = "$base/auth/v1/recover",
      updateUserUrl = "$base/auth/v1/user",
      logoutUrl = "$base/auth/v1/logout",
      authGatewayEdgeUrl = "$base/functions/v1/nexhr-auth-gateway",
      readiness =
        if (ready) {
          LiveSupabaseAuthReadiness.READY_FOR_LIVE_HANDSHAKE
        } else {
          LiveSupabaseAuthReadiness.BLOCKED_NOT_CONFIGURED
        },
    )
  }
}
