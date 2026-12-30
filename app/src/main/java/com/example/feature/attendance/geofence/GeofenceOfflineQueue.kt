package com.example.feature.attendance.geofence

import android.util.Base64
import androidx.compose.runtime.Immutable
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * NEXHR ENTERPRISE OFFLINE GEOFENCE SUBMISSION QUEUE
 *
 * Security & policy guarantees:
 * - Encrypts queued location evidence using AES-256-GCM (Android Keystore when available;
 *   ephemeral in-memory AES key fallback for JVM tests without Keystore).
 * - Optional encrypted private-file persistence (`storageFile`) so queued entries survive app restarts.
 * - Enforces company `allowOfflineAttendance` policy BEFORE enqueueing.
 * - Never marks offline submissions as automatically valid; starts at `PENDING_SYNC`.
 * - Preserves `idempotencyKey`, `locationCapturedAtEpochMs`, and `deviceSubmittedAtEpochMs`
 *   while leaving `serverReceivedAtEpochMs` strictly server-assigned upon sync.
 */
@Immutable
data class EncryptedOfflineGeofenceSubmission(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val idempotencyKey: String,
  val eventType: LocationEventType,
  val encryptedPayloadBase64: String,
  val ivBase64: String,
  val status: OfflineSubmissionStatus,
  val locationCapturedAtEpochMs: Long,
  val deviceSubmittedAtEpochMs: Long,
  val serverReceivedAtEpochMs: Long? = null,
  val lastError: String? = null,
  val retryCount: Int = 0,
)

data class DecryptedOfflineGeofencePayload(
  val latitude: Double?,
  val longitude: Double?,
  val accuracyMeters: Float?,
  val provider: String?,
  val isMockSuspected: Boolean,
  val locationAgeSeconds: Int?,
  val sampleCount: Int,
  val sampleSpreadMeters: Float?,
  val deviceRefHash: String?,
  val selfieEvidenceRef: String?,
)

class EncryptedOfflineGeofenceQueue(
  private val keyAlias: String = "nexhr_geofence_offline_aes_v1",
  private val clockMs: () -> Long = { System.currentTimeMillis() },
  private val storageFile: File? = null,
) {
  private val mutex = Mutex()
  private val entries = mutableListOf<EncryptedOfflineGeofenceSubmission>()
  private var fallbackKey: SecretKey? = null
  private var loadedFromDisk = false

  private fun ensureLoaded() {
    if (loadedFromDisk) return
    loadedFromDisk = true
    val file = storageFile ?: return
    if (!file.exists()) return
    runCatching {
      val arr = JSONArray(file.readText(Charsets.UTF_8))
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        entries +=
          EncryptedOfflineGeofenceSubmission(
            id = obj.getString("id"),
            tenantId = obj.getString("tenant_id"),
            employeeId = obj.getString("employee_id"),
            idempotencyKey = obj.getString("idempotency_key"),
            eventType =
              runCatching { LocationEventType.valueOf(obj.getString("event_type")) }
                .getOrDefault(LocationEventType.CHECK_IN),
            encryptedPayloadBase64 = obj.getString("enc_payload"),
            ivBase64 = obj.getString("iv"),
            status =
              runCatching { OfflineSubmissionStatus.valueOf(obj.getString("status")) }
                .getOrDefault(OfflineSubmissionStatus.PENDING_SYNC),
            locationCapturedAtEpochMs = obj.getLong("location_captured_at"),
            deviceSubmittedAtEpochMs = obj.getLong("device_submitted_at"),
            serverReceivedAtEpochMs = if (obj.isNull("server_received_at")) null else obj.getLong("server_received_at"),
            lastError = obj.optString("last_error").takeIf { it.isNotBlank() && it != "null" },
            retryCount = obj.optInt("retry_count", 0),
          )
      }
    }
  }

  private fun persistIfConfigured() {
    val file = storageFile ?: return
    runCatching {
      file.parentFile?.mkdirs()
      val arr = JSONArray()
      entries.forEach { e ->
        arr.put(
          JSONObject()
            .put("id", e.id)
            .put("tenant_id", e.tenantId)
            .put("employee_id", e.employeeId)
            .put("idempotency_key", e.idempotencyKey)
            .put("event_type", e.eventType.name)
            .put("enc_payload", e.encryptedPayloadBase64)
            .put("iv", e.ivBase64)
            .put("status", e.status.name)
            .put("location_captured_at", e.locationCapturedAtEpochMs)
            .put("device_submitted_at", e.deviceSubmittedAtEpochMs)
            .put("server_received_at", e.serverReceivedAtEpochMs ?: JSONObject.NULL)
            .put("last_error", e.lastError ?: JSONObject.NULL)
            .put("retry_count", e.retryCount)
        )
      }
      val tmp = File(file.parentFile, "${file.name}.tmp")
      tmp.writeText(arr.toString(), Charsets.UTF_8)
      if (!tmp.renameTo(file)) {
        file.writeText(arr.toString(), Charsets.UTF_8)
        tmp.delete()
      }
    }
  }

  private fun getOrCreateKey(): SecretKey {
    return runCatching {
      val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
      val existing = ks.getKey(keyAlias, null) as? SecretKey
      if (existing != null) return@runCatching existing
      val gen = KeyGenerator.getInstance("AES", "AndroidKeyStore")
      val specClass = Class.forName("android.security.keystore.KeyGenParameterSpec\$Builder")
      val ctor = specClass.getConstructor(String::class.java, Int::class.javaPrimitiveType)
      val builder = ctor.newInstance(keyAlias, /* PURPOSE_ENCRYPT | PURPOSE_DECRYPT */ 3)
      specClass.getMethod("setBlockModes", Array<String>::class.java).invoke(builder, arrayOf("GCM"))
      specClass.getMethod("setEncryptionPaddings", Array<String>::class.java).invoke(builder, arrayOf("NoPadding"))
      specClass.getMethod("setKeySize", Int::class.javaPrimitiveType).invoke(builder, 256)
      val spec = specClass.getMethod("build").invoke(builder) as java.security.spec.AlgorithmParameterSpec
      gen.init(spec)
      gen.generateKey()
    }.getOrElse {
      fallbackKey ?: KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey().also {
        fallbackKey = it
      }
    }
  }

  private fun encrypt(plainJson: String): Pair<String, String> {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
    val cipherBytes = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))
    val ivBase64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
    val payloadBase64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
    return payloadBase64 to ivBase64
  }

  private fun decrypt(payloadBase64: String, ivBase64: String): String {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
    val cipherBytes = Base64.decode(payloadBase64, Base64.NO_WRAP)
    cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
    return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
  }

  fun isExpired(entry: EncryptedOfflineGeofenceSubmission, maxQueueHours: Int, nowMs: Long = clockMs()): Boolean {
    val maxMs = maxQueueHours.coerceAtLeast(1).toLong() * 3_600_000L
    return (nowMs - entry.deviceSubmittedAtEpochMs) > maxMs
  }

  suspend fun enqueue(
    tenantId: String,
    employeeId: String,
    eventType: LocationEventType,
    snapshot: LocationSnapshot,
    policy: GeofencePolicy,
    idempotencyKey: String = "geo-off-${UUID.randomUUID()}",
    selfieEvidenceRef: String? = null,
  ): Result<EncryptedOfflineGeofenceSubmission> = mutex.withLock {
    ensureLoaded()
    if (!policy.allowOfflineAttendance) {
      return@withLock Result.failure(
        SecurityException("Kebijakan perusahaan tidak mengizinkan absensi dalam mode offline. Hubungkan ke jaringan.")
      )
    }
    if (tenantId.isBlank() || employeeId.isBlank()) {
      return@withLock Result.failure(IllegalArgumentException("tenantId dan employeeId wajib diisi."))
    }
    // Idempotency guard against duplicate enqueue
    entries.firstOrNull { it.tenantId == tenantId && it.idempotencyKey == idempotencyKey }?.let {
      return@withLock Result.success(it)
    }

    val nowMs = clockMs()
    val json =
      JSONObject()
        .put("latitude", snapshot.latitude)
        .put("longitude", snapshot.longitude)
        .put("accuracy_meters", snapshot.accuracyMeters?.toDouble())
        .put("provider", snapshot.provider)
        .put("is_mock_suspected", snapshot.isMockSuspected)
        .put("location_age_seconds", snapshot.ageSeconds)
        .put("sample_count", snapshot.sampleCount)
        .put("sample_spread_meters", snapshot.sampleSpreadMeters?.toDouble())
        .put("device_ref_hash", snapshot.deviceRefHash)
        .put("selfie_evidence_ref", selfieEvidenceRef)
        .toString()

    val (encPayload, iv) = encrypt(json)
    val entry =
      EncryptedOfflineGeofenceSubmission(
        id = "off-${UUID.randomUUID()}",
        tenantId = tenantId,
        employeeId = employeeId,
        idempotencyKey = idempotencyKey,
        eventType = eventType,
        encryptedPayloadBase64 = encPayload,
        ivBase64 = iv,
        status = OfflineSubmissionStatus.PENDING_SYNC,
        locationCapturedAtEpochMs = snapshot.locationTimestampMs ?: nowMs,
        deviceSubmittedAtEpochMs = nowMs,
        serverReceivedAtEpochMs = null,
      )
    entries += entry
    persistIfConfigured()
    Result.success(entry)
  }

  suspend fun decryptPayload(entry: EncryptedOfflineGeofenceSubmission): Result<DecryptedOfflineGeofencePayload> =
    mutex.withLock {
      runCatching {
        val obj = JSONObject(decrypt(entry.encryptedPayloadBase64, entry.ivBase64))
        DecryptedOfflineGeofencePayload(
          latitude = if (obj.isNull("latitude")) null else obj.getDouble("latitude"),
          longitude = if (obj.isNull("longitude")) null else obj.getDouble("longitude"),
          accuracyMeters = if (obj.isNull("accuracy_meters")) null else obj.getDouble("accuracy_meters").toFloat(),
          provider = obj.optString("provider").takeIf { it.isNotBlank() && it != "null" },
          isMockSuspected = obj.optBoolean("is_mock_suspected", false),
          locationAgeSeconds = if (obj.isNull("location_age_seconds")) null else obj.getInt("location_age_seconds"),
          sampleCount = obj.optInt("sample_count", 1),
          sampleSpreadMeters = if (obj.isNull("sample_spread_meters")) null else obj.getDouble("sample_spread_meters").toFloat(),
          deviceRefHash = obj.optString("device_ref_hash").takeIf { it.isNotBlank() && it != "null" },
          selfieEvidenceRef = obj.optString("selfie_evidence_ref").takeIf { it.isNotBlank() && it != "null" },
        )
      }
    }

  suspend fun listForEmployee(tenantId: String, employeeId: String): List<EncryptedOfflineGeofenceSubmission> =
    mutex.withLock {
      ensureLoaded()
      entries
        .filter { it.tenantId == tenantId && it.employeeId == employeeId }
        .sortedByDescending { it.deviceSubmittedAtEpochMs }
    }

  suspend fun updateStatus(
    id: String,
    tenantId: String,
    status: OfflineSubmissionStatus,
    serverReceivedAtEpochMs: Long? = null,
    error: String? = null,
  ): EncryptedOfflineGeofenceSubmission? = mutex.withLock {
    ensureLoaded()
    val idx = entries.indexOfFirst { it.id == id && it.tenantId == tenantId }
    if (idx < 0) return@withLock null
    val updated =
      entries[idx].copy(
        status = status,
        serverReceivedAtEpochMs = serverReceivedAtEpochMs ?: entries[idx].serverReceivedAtEpochMs,
        lastError = error,
        retryCount = if (error != null) entries[idx].retryCount + 1 else entries[idx].retryCount,
      )
    entries[idx] = updated
    persistIfConfigured()
    updated
  }

  suspend fun pendingSyncEntries(tenantId: String): List<EncryptedOfflineGeofenceSubmission> =
    mutex.withLock {
      ensureLoaded()
      entries.filter {
        it.tenantId == tenantId &&
          (it.status == OfflineSubmissionStatus.PENDING_SYNC || it.status == OfflineSubmissionStatus.PENDING_VERIFICATION)
      }
    }
}
