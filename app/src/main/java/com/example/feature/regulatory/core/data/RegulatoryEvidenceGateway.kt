package com.example.feature.regulatory.core.data

import com.example.core.network.SupabaseRuntimeConfig
import com.example.core.network.SupabaseConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class RegulatoryEvidenceFile(
  val id: String,
  val tenantId: String,
  val mimeType: String,
  val sizeBytes: Long,
  val checksumSha256: String,
  val uploadedAt: String,
)

data class RegulatoryAssessmentSummary(
  val id: String,
  val obligationId: String,
  val complianceStatus: String,
  val asOfDate: String,
)

class RegulatoryEvidenceGateway(
  private val accessTokenProvider: suspend () -> String?,
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
) {
  private val http = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(45, TimeUnit.SECONDS)
    .writeTimeout(45, TimeUnit.SECONDS)
    .callTimeout(60, TimeUnit.SECONDS)
    .build()

  suspend fun list(tenantId: String): List<RegulatoryEvidenceFile> = withContext(Dispatchers.IO) {
    val cfg = configProvider()
    require(cfg.isConfigured && cfg.isSafePublishableKey) { "Konfigurasi Supabase tidak tersedia." }
    val token = accessTokenProvider()?.trim().orEmpty()
    require(token.isNotEmpty()) { "Sesi berakhir. Silakan masuk kembali." }
    val query = "select=id,tenant_id,mime_type,size_bytes,checksum_sha256,uploaded_at&tenant_id=eq.${encode(tenantId)}&order=uploaded_at.desc&limit=100"
    val connection = (URL("${cfg.projectUrl.trimEnd('/')}/rest/v1/tenant_compliance_evidence?$query").openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      connectTimeout = 15_000
      readTimeout = 20_000
      setRequestProperty("apikey", cfg.publishableAnonKey)
      setRequestProperty("Authorization", "Bearer $token")
      setRequestProperty("Accept", "application/json")
      useCaches = false
    }
    try {
      val status = connection.responseCode
      val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
      check(status in 200..299) { "Server menolak daftar bukti (HTTP $status)." }
      val rows = JSONArray(body)
      (0 until rows.length()).mapNotNull { index ->
        rows.optJSONObject(index)?.let { row ->
          RegulatoryEvidenceFile(
            id = row.optString("id"),
            tenantId = row.optString("tenant_id"),
            mimeType = row.optString("mime_type"),
            sizeBytes = row.optLong("size_bytes"),
            checksumSha256 = row.optString("checksum_sha256"),
            uploadedAt = row.optString("uploaded_at"),
          )
        }
      }
    } finally {
      connection.disconnect()
    }
  }

  suspend fun upload(tenantId: String, fileName: String, mimeType: String, bytes: ByteArray): RegulatoryEvidenceFile =
    withContext(Dispatchers.IO) {
      require(bytes.isNotEmpty() && bytes.size <= 10 * 1024 * 1024) { "Ukuran bukti harus 1 byte–10 MiB." }
      require(mimeType in setOf("application/pdf", "image/jpeg", "image/png", "image/webp")) { "Format bukti tidak didukung." }
      val cfg = configProvider()
      require(cfg.isConfigured && cfg.isSafePublishableKey) { "Konfigurasi Supabase tidak tersedia." }
      val token = accessTokenProvider()?.trim().orEmpty()
      require(token.isNotEmpty()) { "Sesi berakhir. Silakan masuk kembali." }
      // One logical upload keeps the same UUID across retries so the Edge Function can reconcile
      // an ambiguous Storage/metadata commit without creating duplicate evidence.
      val evidenceId = UUID.randomUUID().toString()
      var lastFailure: Throwable? = null
      repeat(3) { attempt ->
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
          .addFormDataPart("tenant_id", tenantId)
          .addFormDataPart("evidence_id", evidenceId)
          .addFormDataPart("file", fileName, bytes.toRequestBody(mimeType.toMediaType()))
          .build()
        val request = Request.Builder()
          .url("${cfg.projectUrl.trimEnd('/')}/functions/v1/nexhr-compliance-evidence")
          .header("apikey", cfg.publishableAnonKey)
          .header("Authorization", "Bearer $token")
          .post(body)
          .build()
        try {
          http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (response.code == 503 && attempt < 2) {
              val returnedId = runCatching { JSONObject(raw).optString("evidence_id") }.getOrNull()
              check(returnedId == evidenceId) {
                "Server tidak mengonfirmasi ID upload yang sama; retry dihentikan demi keamanan."
              }
              lastFailure = IOException("Status upload masih direkonsiliasi.")
            } else {
              check(response.isSuccessful) {
                runCatching { JSONObject(raw).optString("error") }.getOrNull().orEmpty()
                  .ifBlank { "Upload bukti gagal (HTTP ${response.code})." }
              }
              val json = JSONObject(raw)
              val returnedId = json.getString("evidence_id")
              check(returnedId == evidenceId) { "Server mengembalikan ID bukti yang tidak sesuai." }
              return@withContext RegulatoryEvidenceFile(
                id = returnedId,
                tenantId = json.getString("tenant_id"),
                mimeType = json.getString("mime_type"),
                sizeBytes = json.getLong("size_bytes"),
                checksumSha256 = json.getString("checksum_sha256"),
                uploadedAt = json.getString("uploaded_at"),
              )
            }
          }
        } catch (error: IOException) {
          lastFailure = error
          if (attempt == 2) throw error
        }
        if (attempt < 2) delay(400L * (attempt + 1))
      }
      throw lastFailure ?: IOException("Upload bukti gagal setelah retry idempoten.")

    }

  suspend fun signedDownloadUrl(tenantId: String, evidenceId: String): String = withContext(Dispatchers.IO) {
    val cfg = configProvider()
    require(cfg.isConfigured && cfg.isSafePublishableKey) { "Konfigurasi Supabase tidak tersedia." }
    val token = accessTokenProvider()?.trim().orEmpty()
    require(token.isNotEmpty()) { "Sesi berakhir. Silakan masuk kembali." }
    val payload = JSONObject().put("tenant_id", tenantId).put("evidence_id", evidenceId)
      .toString().toRequestBody("application/json".toMediaType())
    val request = Request.Builder()
      .url("${cfg.projectUrl.trimEnd('/')}/functions/v1/nexhr-compliance-evidence-access")
      .header("apikey", cfg.publishableAnonKey)
      .header("Authorization", "Bearer $token")
      .post(payload)
      .build()
    http.newCall(request).execute().use { response ->
      val raw = response.body?.string().orEmpty()
      check(response.isSuccessful) {
        JSONObject(raw).optString("error").ifBlank { "Akses bukti ditolak (HTTP ${response.code})." }
      }
      JSONObject(raw).getString("signed_url")
    }
  }


  suspend fun listAssessments(tenantId: String): List<RegulatoryAssessmentSummary> = withContext(Dispatchers.IO) {
    val cfg = configProvider()
    require(cfg.isConfigured && cfg.isSafePublishableKey) { "Konfigurasi Supabase tidak tersedia." }
    val token = accessTokenProvider()?.trim().orEmpty()
    require(token.isNotEmpty()) { "Sesi berakhir. Silakan masuk kembali." }
    val query = "select=id,obligation_id,compliance_status,as_of_date&tenant_id=eq.${encode(tenantId)}&order=updated_at.desc&limit=100"
    val connection = (URL("${cfg.projectUrl.trimEnd('/')}/rest/v1/tenant_compliance_assessments?$query").openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      connectTimeout = 15_000
      readTimeout = 20_000
      setRequestProperty("apikey", cfg.publishableAnonKey)
      setRequestProperty("Authorization", "Bearer $token")
      setRequestProperty("Accept", "application/json")
      useCaches = false
    }
    try {
      val status = connection.responseCode
      val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
      check(status in 200..299) { "Server menolak daftar assessment (HTTP $status)." }
      val rows = JSONArray(body)
      (0 until rows.length()).mapNotNull { index ->
        rows.optJSONObject(index)?.let { row ->
          RegulatoryAssessmentSummary(
            id = row.optString("id"),
            obligationId = row.optString("obligation_id"),
            complianceStatus = row.optString("compliance_status"),
            asOfDate = row.optString("as_of_date"),
          )
        }
      }
    } finally {
      connection.disconnect()
    }
  }

  suspend fun attachEvidence(tenantId: String, assessmentId: String, evidenceId: String) = withContext(Dispatchers.IO) {
    val cfg = configProvider()
    require(cfg.isConfigured && cfg.isSafePublishableKey) { "Konfigurasi Supabase tidak tersedia." }
    val token = accessTokenProvider()?.trim().orEmpty()
    require(token.isNotEmpty()) { "Sesi berakhir. Silakan masuk kembali." }
    val payload = JSONObject()
      .put("p_tenant_id", tenantId)
      .put("p_assessment_id", assessmentId)
      .put("p_evidence_id", evidenceId)
      .toString().toRequestBody("application/json".toMediaType())
    val request = Request.Builder()
      .url("${cfg.projectUrl.trimEnd('/')}/rest/v1/rpc/rpc_attach_tenant_compliance_evidence")
      .header("apikey", cfg.publishableAnonKey)
      .header("Authorization", "Bearer $token")
      .post(payload)
      .build()
    http.newCall(request).execute().use { response ->
      val raw = response.body?.string().orEmpty()
      check(response.isSuccessful) {
        runCatching { JSONObject(raw).optString("message") }.getOrNull().orEmpty()
          .ifBlank { "Gagal melampirkan bukti ke assessment (HTTP ${response.code})." }
      }
      check(raw.trim() == "true" || raw.trim() == "\"true\"") {
        "Server tidak mengonfirmasi pemasangan bukti."
      }
    }
  }

  private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
