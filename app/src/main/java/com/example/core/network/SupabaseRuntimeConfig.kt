package com.example.core.network

import com.example.BuildConfig

/**
 * Runtime loader reading Supabase public project URL and anon/publishable key
 * from BuildConfig (injected by the Secrets Gradle Plugin from AI Studio Secrets / `.env`).
 *
 * SECURITY:
 * - Never place `service_role` keys in `.env` or Android BuildConfig.
 * - Unset placeholder defaults are treated as unconfigured (preview/local mode stays active).
 */
object SupabaseRuntimeConfig {
  private const val PLACEHOLDER_URL = "https://YOUR_PROJECT_REF.supabase.co"
  private const val PLACEHOLDER_KEY = "YOUR_SUPABASE_ANON_KEY"

  fun current(): SupabaseConfig {
    val rawUrl = BuildConfig.SUPABASE_URL.trim()
    val rawKey = BuildConfig.SUPABASE_ANON_KEY.trim()
    val cleanUrl = if (rawUrl == PLACEHOLDER_URL) "" else rawUrl
    val cleanKey = if (rawKey == PLACEHOLDER_KEY) "" else rawKey
    return SupabaseConfig(projectUrl = cleanUrl, publishableAnonKey = cleanKey)
  }

  val isConfigured: Boolean
    get() = current().isConfigured

  fun statusLabel(): String {
    val cfg = current()
    return when {
      cfg.publishableAnonKey.isNotBlank() && !cfg.isSafePublishableKey ->
        "DITOLAK (Terdeteksi kunci tidak aman / service_role)"
      cfg.isConfigured -> "Siap Terhubung (HTTPS + Publishable Key)"
      else -> "Belum Dikonfigurasi (Isi SUPABASE_URL & SUPABASE_ANON_KEY di panel Secrets)"
    }
  }
}
