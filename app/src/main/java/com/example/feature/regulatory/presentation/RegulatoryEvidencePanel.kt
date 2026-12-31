package com.example.feature.regulatory.presentation

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.feature.regulatory.core.data.RegulatoryEvidenceFile
import com.example.feature.regulatory.core.data.RegulatoryEvidenceGateway
import com.example.feature.regulatory.core.data.RegulatoryEvidenceUploadException
import com.example.feature.regulatory.core.domain.RegulatoryContext
import com.example.feature.regulatory.core.domain.RegulatoryPermissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.security.MessageDigest
import org.json.JSONObject

@Composable
fun RegulatoryEvidencePanel(
  context: RegulatoryContext,
  gateway: RegulatoryEvidenceGateway,
  modifier: Modifier = Modifier,
) {
  val androidContext = LocalContext.current
  val scope = rememberCoroutineScope()
  var files by remember(context.tenantId) { mutableStateOf<List<RegulatoryEvidenceFile>>(emptyList()) }
  var assessments by remember(context.tenantId) { mutableStateOf(emptyList<com.example.feature.regulatory.core.data.RegulatoryAssessmentSummary>()) }
  var selectedEvidenceId by remember(context.tenantId) { mutableStateOf<String?>(null) }
  var loading by remember { mutableStateOf(false) }
  var busy by remember { mutableStateOf(false) }
  val retryPrefs = remember(androidContext) {
    androidContext.getSharedPreferences("nexhr_regulatory_evidence_retry_v1", android.content.Context.MODE_PRIVATE)
  }
  val retryKey = "tenant:${context.tenantId}:actor:${context.actorId}"
  val legacyRetryKey = "tenant:${context.tenantId}"
  val legacyRetryStatePresent = remember(context.tenantId) { retryPrefs.contains(legacyRetryKey) }
  val restoredRetryState = remember(context.tenantId, context.actorId) {
    runCatching {
      require(context.actorId.isNotBlank()) { "Identitas pengguna tidak tersedia." }
      retryPrefs.getString(retryKey, null)?.let { raw ->
        JSONObject(raw).let { json ->
          require(json.getString("actor_id") == context.actorId) { "Identitas pemilik retry tidak cocok." }
          val record = PendingEvidenceRetry(
            json.getString("evidence_id"),
            json.getString("checksum_sha256"),
            json.getLong("size_bytes"),
            json.getString("mime_type"),
          )
          require(record.evidenceId.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")))
          require(record.checksumSha256.matches(Regex("^[0-9a-f]{64}$")))
          require(record.sizeBytes in 1..(10L * 1024 * 1024))
          require(record.mimeType in setOf("application/pdf", "image/jpeg", "image/png", "image/webp"))
          record
        }
      }
    }
  }
  var pendingUpload by remember(context.tenantId, context.actorId) { mutableStateOf(restoredRetryState.getOrNull()) }
  // Legacy tenant-only retry records cannot be safely attributed to an authenticated user.
  // Block new uploads until support reconciles the previous ambiguous operation.
  val retryStateCorrupt = restoredRetryState.isFailure || legacyRetryStatePresent
  var message by remember(context.tenantId, context.actorId) {
    mutableStateOf(if (retryStateCorrupt) "Data retry upload lama tidak dapat dikaitkan secara aman dengan pengguna aktif. Upload diblokir untuk mencegah duplikasi; minta administrator/support melakukan rekonsiliasi." else null)
  }

  fun refresh() {
    scope.launch {
      loading = true
      val evidenceResult = runCatching { gateway.list(context.tenantId) }
      evidenceResult.onSuccess { files = it }
        .onFailure { message = it.message ?: "Gagal memuat bukti." }
      val assessmentResult = runCatching { gateway.listAssessments(context.tenantId) }
      assessmentResult.onSuccess { assessments = it }
        .onFailure { message = it.message ?: "Gagal memuat assessment." }
      if (evidenceResult.isSuccess && assessmentResult.isSuccess) message = null
      if (selectedEvidenceId != null && files.none { it.id == selectedEvidenceId }) selectedEvidenceId = null
      loading = false
    }
  }

  val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      busy = true
      runCatching {
        check(!retryStateCorrupt) { "Data retry lokal tidak valid. Upload diblokir demi mencegah duplikasi." }
        val mime = androidContext.contentResolver.getType(uri).orEmpty().lowercase()
        require(mime in setOf("application/pdf", "image/jpeg", "image/png", "image/webp")) {
          "Pilih file PDF, JPEG, PNG, atau WebP."
        }
        val (bytes, checksum) = withContext(Dispatchers.IO) {
          val content = androidContext.contentResolver.openInputStream(uri)?.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
              val count = input.read(buffer)
              if (count < 0) break
              total += count
              require(total <= 10 * 1024 * 1024) { "Ukuran file melebihi 10 MiB." }
              output.write(buffer, 0, count)
            }
            output.toByteArray()
          } ?: error("File tidak dapat dibaca.")
          val digest = MessageDigest.getInstance("SHA-256").digest(content)
            .joinToString("") { byte -> "%02x".format(byte) }
          content to digest
        }
        val safeName = (uri.lastPathSegment?.substringAfterLast('/') ?: "evidence")
          .replace(Regex("[^A-Za-z0-9._-]"), "_").take(100).ifBlank { "evidence" }
        val existingPending = pendingUpload
        if (existingPending != null) {
          require(existingPending.checksumSha256 == checksum &&
            existingPending.sizeBytes == bytes.size.toLong() && existingPending.mimeType == mime) {
            "File berbeda dari upload yang belum pasti. Pilih file yang sama untuk melanjutkan; ID bukti lama tetap diamankan."
          }
        }
        val stableEvidenceId = existingPending?.evidenceId ?: UUID.randomUUID().toString()
        val retryRecord = existingPending ?: PendingEvidenceRetry(stableEvidenceId, checksum, bytes.size.toLong(), mime)
        val persisted = retryPrefs.edit().putString(retryKey,
          JSONObject().put("actor_id", context.actorId)
            .put("evidence_id", retryRecord.evidenceId)
            .put("checksum_sha256", retryRecord.checksumSha256)
            .put("size_bytes", retryRecord.sizeBytes)
            .put("mime_type", retryRecord.mimeType).toString()).commit()
        check(persisted) { "Tidak dapat menyimpan identitas retry secara aman. Upload dibatalkan." }
        pendingUpload = retryRecord
        gateway.upload(context.tenantId, safeName, mime, bytes, stableEvidenceId)
      }.onSuccess {
        val cleared = retryPrefs.edit().remove(retryKey).commit()
        if (cleared) {
          pendingUpload = null
          message = "Bukti berhasil diunggah dan checksum dihitung oleh server."
        } else {
          message = "Bukti berhasil diunggah, tetapi penanda retry belum dapat dibersihkan. Gunakan file yang sama bila diminta mengulang."
        }
        refresh()
      }.onFailure { error ->
        if (error is RegulatoryEvidenceUploadException) {
          if (error.retryable) {
            if (pendingUpload?.evidenceId == error.evidenceId) {
              message = "Status upload belum pasti. Pilih ulang FILE YANG SAMA untuk mengulang dengan ID bukti yang sama."
            } else {
              message = "Server mengembalikan ID retry yang tidak cocok. Upload dihentikan untuk mencegah duplikasi."
            }
          } else {
            val cleared = retryPrefs.edit().remove(retryKey).commit()
            if (cleared) pendingUpload = null
            message = if (cleared) error.message ?: "Upload bukti ditolak."
              else "Server menolak upload, tetapi status retry lokal belum dapat dibersihkan. Jangan pilih file lain sebelum memuat ulang aplikasi."
          }
        } else {
          // Keep the preallocated id after transport/timeout failures for a safe retry.
          message = error.message ?: "Upload bukti belum dapat dipastikan. Pilih ulang file yang sama untuk mencoba kembali."
        }
      }
      busy = false
    }
  }

  LaunchedEffect(context.tenantId) { refresh() }

  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    NexCard(contentPadding = PaddingValues(14.dp)) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NexSectionHeader(title = "Bukti Kepatuhan Tenant")
        Text(
          "Dokumen disimpan privat. Upload memerlukan izin Regulatory yang sesuai. Tautan baca hanya berlaku 60 detik.",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        if (context.hasPermission(RegulatoryPermissions.IMPACT_MANAGE)) {
          NexPrimaryButton(
            if (busy) "Mengunggah..." else "Unggah Bukti",
            onClick = { if (!busy) picker.launch("*/*") },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
          )
        } else {
          Text("Mode baca saja — izin unggah tidak diberikan untuk peran ini.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
        if (pendingUpload != null) {
          NexSecondaryButton(
            "Ulangi Upload (Pilih File yang Sama)",
            onClick = { if (!busy) picker.launch("*/*") },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
          )
        }
        NexSecondaryButton(
          if (loading) "Memuat..." else "Muat Ulang",
          onClick = { if (!loading) refresh() },
          modifier = Modifier.fillMaxWidth(),
        )
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary) }
      }
    }

    if (files.isEmpty() && !loading) {
      NexCard(contentPadding = PaddingValues(14.dp)) {
        Text("Belum ada bukti yang terdaftar untuk tenant ini.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }

    files.forEach { file ->
      NexCard(contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
          Text(file.mimeType, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
          Text("${file.sizeBytes} byte • ${file.uploadedAt}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          Text("SHA-256: ${file.checksumSha256}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (context.hasPermission(RegulatoryPermissions.IMPACT_MANAGE)) {
              NexSecondaryButton(
                if (selectedEvidenceId == file.id) "Dipilih" else "Pilih untuk assessment",
                onClick = { selectedEvidenceId = if (selectedEvidenceId == file.id) null else file.id },
                modifier = Modifier.weight(1f),
              )
            }
            NexSecondaryButton("Buka Bukti", onClick = {
              scope.launch {
                runCatching { gateway.signedDownloadUrl(context.tenantId, file.id) }
                  .onSuccess { signedUrl ->
                    runCatching {
                      androidContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(signedUrl)))
                    }.onFailure { message = "Tidak ada aplikasi untuk membuka tautan bukti." }
                  }
                  .onFailure { message = it.message ?: "Tidak dapat membuat tautan bukti." }
              }
            })
          }
        }
      }
    }

    if (context.hasPermission(RegulatoryPermissions.IMPACT_MANAGE)) {
      NexCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          NexSectionHeader(title = "Lampirkan Bukti ke Assessment")
          val selectedFile = files.firstOrNull { it.id == selectedEvidenceId }
          Text(
            selectedFile?.let { "Bukti terpilih: ${it.mimeType} • ${it.id.take(8)}" }
              ?: "Pilih satu dokumen di atas sebelum melampirkannya.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
          if (assessments.isEmpty()) {
            Text(
              "Belum ada assessment tenant yang dapat dipilih. Buat assessment melalui alur assessment yang berwenang terlebih dahulu.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextMuted,
            )
          } else {
            assessments.forEach { assessment ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    "Assessment ${assessment.id.take(8)} • ${assessment.complianceStatus}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = NexColors.TextPrimary,
                  )
                  Text(
                    "${assessment.asOfDate} • Kewajiban ${assessment.obligationId.take(8)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexColors.TextMuted,
                  )
                }
                NexSecondaryButton(
                  "Lampirkan",
                  onClick = {
                    val evidence = selectedFile ?: return@NexSecondaryButton
                    if (!busy) {
                      scope.launch {
                        busy = true
                        runCatching {
                          gateway.attachEvidence(context.tenantId, assessment.id, evidence.id)
                        }.onSuccess {
                          message = "Bukti berhasil dilampirkan. Server memvalidasi tenant, checksum, dan objek Storage."
                          selectedEvidenceId = null
                          refresh()
                        }.onFailure {
                          message = it.message ?: "Gagal melampirkan bukti."
                        }
                        busy = false
                      }
                    }
                  },
                  enabled = selectedFile != null && !busy,
                )
              }
            }
          }
        }
      }
    }
  }
}


private data class PendingEvidenceRetry(
  val evidenceId: String,
  val checksumSha256: String,
  val sizeBytes: Long,
  val mimeType: String,
)
