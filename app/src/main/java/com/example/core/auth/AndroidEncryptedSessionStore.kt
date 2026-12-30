package com.example.core.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.core.model.NexRole
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * NEXHR PHASE 01B — ANDROID KEYSTORE ENCRYPTED SESSION & TOKEN STORE
 *
 * Security invariants:
 * - Encrypts serialized auth session metadata & refresh/access tokens using AndroidKeyStore AES-256-GCM.
 * - Never persists plaintext passwords.
 * - Clears all tenant-scoped cache entries on tenant switch or logout.
 * - Uses API 24+ safe APIs (`android.util.Base64`, zero `java.time.*`).
 */
interface EncryptedAuthSessionStore : SecureSessionTokenStore {
  fun saveTokens(tokens: AuthTokensBundle)
  fun loadTokens(): AuthTokensBundle?
  fun clearAll()
  fun evictTenantScopedCache(tenantId: String?)
  fun putTenantScopedCache(tenantId: String, key: String, value: String)
  fun readTenantScopedCache(tenantId: String, key: String): String?
  fun setRememberSession(enabled: Boolean) {}
  fun isRememberSessionEnabled(): Boolean = true
}

class AndroidEncryptedSessionStore(
  context: Context,
  prefsName: String = PREFS_NAME,
) : EncryptedAuthSessionStore {

  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
  private val memoryTenantCache = mutableMapOf<String, String>()
  private var fallbackSession: UnifiedAuthSession? = null
  private var fallbackTokens: AuthTokensBundle? = null
  private var rememberSessionInMemory: Boolean = prefs.getBoolean(KEY_REMEMBER_SESSION, true)

  override fun setRememberSession(enabled: Boolean) {
    rememberSessionInMemory = enabled
    prefs.edit().putBoolean(KEY_REMEMBER_SESSION, enabled).apply()
    if (!enabled) {
      prefs.edit()
        .remove(KEY_ENCRYPTED_SESSION)
        .remove(KEY_ENCRYPTED_TOKENS)
        .apply()
    }
  }

  override fun isRememberSessionEnabled(): Boolean = rememberSessionInMemory

  override fun saveActiveSession(session: UnifiedAuthSession) {
    fallbackSession = session
    if (!rememberSessionInMemory) {
      prefs.edit().remove(KEY_ENCRYPTED_SESSION).apply()
      return
    }
    val json = serializeSession(session)
    val encrypted = encryptValue(json)
    if (encrypted != null) {
      prefs.edit().putString(KEY_ENCRYPTED_SESSION, encrypted).apply()
    }
  }

  override fun loadActiveSession(): UnifiedAuthSession? {
    if (!rememberSessionInMemory) return fallbackSession
    val raw = prefs.getString(KEY_ENCRYPTED_SESSION, null) ?: return fallbackSession
    val decrypted = decryptValue(raw) ?: return fallbackSession
    return runCatching { deserializeSession(decrypted) }.getOrNull() ?: fallbackSession
  }

  override fun clearActiveSession() {
    fallbackSession = null
    prefs.edit().remove(KEY_ENCRYPTED_SESSION).apply()
    memoryTenantCache.clear()
  }

  override fun saveTokens(tokens: AuthTokensBundle) {
    fallbackTokens = tokens
    if (!rememberSessionInMemory) {
      prefs.edit().remove(KEY_ENCRYPTED_TOKENS).apply()
      return
    }
    val json =
      JSONObject()
        .put("access_token", tokens.accessToken)
        .put("refresh_token", tokens.refreshToken)
        .put("token_type", tokens.tokenType)
        .put("expires_at_ms", tokens.expiresAtEpochMs)
        .put("user_id", tokens.userId)
        .put("email", tokens.email)
        .toString()
    val encrypted = encryptValue(json)
    if (encrypted != null) {
      prefs.edit().putString(KEY_ENCRYPTED_TOKENS, encrypted).apply()
    }
  }

  override fun loadTokens(): AuthTokensBundle? {
    if (!rememberSessionInMemory) return fallbackTokens
    val raw = prefs.getString(KEY_ENCRYPTED_TOKENS, null) ?: return fallbackTokens
    val decrypted = decryptValue(raw) ?: return fallbackTokens
    return runCatching {
      val obj = JSONObject(decrypted)
      AuthTokensBundle(
        accessToken = obj.getString("access_token"),
        refreshToken = obj.getString("refresh_token"),
        tokenType = obj.optString("token_type", "bearer"),
        expiresAtEpochMs = obj.getLong("expires_at_ms"),
        userId = obj.getString("user_id"),
        email = obj.getString("email"),
      )
    }.getOrNull() ?: fallbackTokens
  }

  override fun clearAll() {
    fallbackSession = null
    fallbackTokens = null
    memoryTenantCache.clear()
    prefs.edit().clear().apply()
  }

  override fun evictTenantScopedCache(tenantId: String?) {
    if (tenantId == null) {
      memoryTenantCache.clear()
    } else {
      memoryTenantCache.keys.removeAll { it.startsWith("$tenantId::") }
    }
  }

  override fun putTenantScopedCache(tenantId: String, key: String, value: String) {
    memoryTenantCache["$tenantId::$key"] = value
  }

  override fun readTenantScopedCache(tenantId: String, key: String): String? =
    memoryTenantCache["$tenantId::$key"]

  private fun getOrCreateAesKey(): SecretKey? {
    return runCatching {
      val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
      (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec =
          KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
          )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        generator.generateKey()
      }
    }.getOrNull()
  }

  private fun encryptValue(plaintext: String): String? {
    val key = getOrCreateAesKey() ?: return null
    return runCatching {
      val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
      cipher.init(Cipher.ENCRYPT_MODE, key)
      val iv = cipher.iv
      val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
      val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
      val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
      "$ivB64.$ctB64"
    }.getOrNull()
  }

  private fun decryptValue(packed: String): String? {
    val parts = packed.split('.')
    if (parts.size != 2) return null
    val key = getOrCreateAesKey() ?: return null
    return runCatching {
      val iv = Base64.decode(parts[0], Base64.NO_WRAP)
      val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
      val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
      String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }.getOrNull()
  }

  private fun serializeSession(session: UnifiedAuthSession): String {
    val memberships = JSONArray()
    session.availableMemberships.forEach { m ->
      memberships.put(serializeMembership(m))
    }
    val permissions = JSONArray()
    session.permissions.forEach { p ->
      permissions.put(
        JSONObject()
          .put("resource", p.resource.name)
          .put("action", p.action.name)
          .put("scope", p.maxScope.name),
      )
    }
    return JSONObject()
      .put("session_id", session.sessionId)
      .put("auth_user_id", session.authUserId)
      .put("email", session.email)
      .put("full_name", session.fullName)
      .put("surface", session.surface.name)
      .put("device_label", session.deviceLabel)
      .put("active_tenant_id", session.activeTenantId ?: JSONObject.NULL)
      .put("active_membership", session.activeMembership?.let { serializeMembership(it) } ?: JSONObject.NULL)
      .put("available_memberships", memberships)
      .put("permissions", permissions)
      .put("mfa_status", session.mfaStatus.name)
      .put("mfa_required", session.mfaRequiredForActiveRole)
      .put("permission_epoch", session.permissionEpoch)
      .put("issued_at_ms", session.issuedAtEpochMs)
      .put("expires_at_ms", session.expiresAtEpochMs)
      .put("last_reauth_ms", session.lastReauthEpochMs)
      .toString()
  }

  private fun serializeMembership(m: TenantMembershipRecord): JSONObject =
    JSONObject()
      .put("membership_id", m.membershipId)
      .put("tenant_id", m.tenantId)
      .put("tenant_name", m.tenantName)
      .put("tenant_status", m.tenantStatus)
      .put("auth_user_id", m.authUserId)
      .put("role", m.role.name)
      .put("custom_role_code", m.customRoleCode ?: JSONObject.NULL)
      .put("scope_level", m.scopeLevel.name)
      .put("linked_employee_id", m.linkedEmployeeId ?: JSONObject.NULL)
      .put("lifecycle_state", m.lifecycleState.name)
      .put("permission_epoch", m.permissionEpoch)

  private fun deserializeSession(raw: String): UnifiedAuthSession {
    val obj = JSONObject(raw)
    val availArr = obj.optJSONArray("available_memberships") ?: JSONArray()
    val memberships = buildList {
      for (i in 0 until availArr.length()) {
        add(deserializeMembership(availArr.getJSONObject(i)))
      }
    }
    val permArr = obj.optJSONArray("permissions") ?: JSONArray()
    val permissions = buildList {
      for (i in 0 until permArr.length()) {
        val p = permArr.getJSONObject(i)
        add(
          IamPermissionRule(
            resource = IamModuleResource.valueOf(p.getString("resource")),
            action = IamPermissionAction.valueOf(p.getString("action")),
            maxScope = IamScopeLevel.valueOf(p.getString("scope")),
          ),
        )
      }
    }
    val activeMemObj = obj.optJSONObject("active_membership")
    return UnifiedAuthSession(
      sessionId = obj.getString("session_id"),
      authUserId = obj.getString("auth_user_id"),
      email = obj.getString("email"),
      fullName = obj.getString("full_name"),
      surface = AuthClientSurface.valueOf(obj.getString("surface")),
      deviceLabel = obj.optString("device_label", "Android Handheld"),
      activeTenantId = obj.optString("active_tenant_id").takeIf { it.isNotBlank() && it != "null" },
      activeMembership = activeMemObj?.let { deserializeMembership(it) },
      availableMemberships = memberships,
      permissions = permissions,
      mfaStatus = MfaConfigStatus.valueOf(obj.optString("mfa_status", MfaConfigStatus.NOT_CONFIGURED.name)),
      mfaRequiredForActiveRole = obj.optBoolean("mfa_required", false),
      permissionEpoch = obj.optInt("permission_epoch", 1),
      issuedAtEpochMs = obj.getLong("issued_at_ms"),
      expiresAtEpochMs = obj.getLong("expires_at_ms"),
      lastReauthEpochMs = obj.optLong("last_reauth_ms", obj.getLong("issued_at_ms")),
    )
  }

  private fun deserializeMembership(obj: JSONObject): TenantMembershipRecord =
    TenantMembershipRecord(
      membershipId = obj.getString("membership_id"),
      tenantId = obj.getString("tenant_id"),
      tenantName = obj.getString("tenant_name"),
      tenantStatus = obj.optString("tenant_status", "ACTIVE"),
      authUserId = obj.getString("auth_user_id"),
      role = NexRole.valueOf(obj.getString("role")),
      customRoleCode = obj.optString("custom_role_code").takeIf { it.isNotBlank() && it != "null" },
      scopeLevel = IamScopeLevel.valueOf(obj.optString("scope_level", IamScopeLevel.OWN_RECORDS.name)),
      linkedEmployeeId = obj.optString("linked_employee_id").takeIf { it.isNotBlank() && it != "null" },
      lifecycleState = MembershipLifecycleState.valueOf(obj.optString("lifecycle_state", MembershipLifecycleState.ACTIVE.name)),
      permissionEpoch = obj.optInt("permission_epoch", 1),
    )

  companion object {
    private const val PREFS_NAME = "nexhr_encrypted_auth_store"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "nexhr_auth_aes_gcm_key_v1"
    private const val AES_GCM_TRANSFORM = "AES/GCM/NoPadding"
    private const val KEY_ENCRYPTED_SESSION = "enc_active_session_v1"
    private const val KEY_ENCRYPTED_TOKENS = "enc_tokens_bundle_v1"
    private const val KEY_REMEMBER_SESSION = "remember_session_enabled_v1"
  }
}

/**
 * In-memory encrypted-store test double usable in pure JVM unit tests.
 */
class InMemoryEncryptedAuthSessionStore : EncryptedAuthSessionStore {
  private var session: UnifiedAuthSession? = null
  private var tokens: AuthTokensBundle? = null
  private val tenantCache = mutableMapOf<String, String>()
  private var rememberSession: Boolean = true

  override fun setRememberSession(enabled: Boolean) {
    rememberSession = enabled
  }

  override fun isRememberSessionEnabled(): Boolean = rememberSession

  /** Simulates cold process restart: clears volatile in-memory state if rememberSession == false. */
  fun simulateProcessRestart() {
    tenantCache.clear()
    if (!rememberSession) {
      session = null
      tokens = null
    }
  }

  override fun saveActiveSession(session: UnifiedAuthSession) {
    this.session = session
  }

  override fun loadActiveSession(): UnifiedAuthSession? = session

  override fun clearActiveSession() {
    session = null
    tenantCache.clear()
  }

  override fun saveTokens(tokens: AuthTokensBundle) {
    this.tokens = tokens
  }

  override fun loadTokens(): AuthTokensBundle? = tokens

  override fun clearAll() {
    session = null
    tokens = null
    tenantCache.clear()
  }

  override fun evictTenantScopedCache(tenantId: String?) {
    if (tenantId == null) {
      tenantCache.clear()
    } else {
      tenantCache.keys.removeAll { it.startsWith("$tenantId::") }
    }
  }

  override fun putTenantScopedCache(tenantId: String, key: String, value: String) {
    tenantCache["$tenantId::$key"] = value
  }

  override fun readTenantScopedCache(tenantId: String, key: String): String? =
    tenantCache["$tenantId::$key"]
}
