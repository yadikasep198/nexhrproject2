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
import com.example.feature.regulatory.core.domain.RegulatoryContext
import com.example.feature.regulatory.core.domain.RegulatoryPermissions
import kotlinx.coroutines.launch

@Composable
fun RegulatoryEvidencePanel(
  context: RegulatoryContext,
  gateway: RegulatoryEvidenceGateway,
  modifier: Modifier = Modifier,
) {
  val androidContext = LocalContext.current
  val scope = rememberCoroutineScope()
  var files by remember(context.tenantId) { mutableStateOf<List<RegulatoryEvidenceFile>>(emptyList()) }
  var loading by remember { mutableStateOf(false) }
  var busy by remember { mutableStateOf(false) }
  var message by remember { mutableStateOf<String?>(null) }

  fun refresh() {
    scope.launch {
      loading = true
      runCatching { gateway.list(context.tenantId) }
        .onSuccess { files = it; message = null }
        .onFailure { message = it.message ?: "Gagal memuat bukti." }
      loading = false
    }
  }

  val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      busy = true
      runCatching {
        val mime = androidContext.contentResolver.getType(uri).orEmpty().lowercase()
        require(mime in setOf("application/pdf", "image/jpeg", "image/png", "image/webp")) {
          "Pilih file PDF, JPEG, PNG, atau WebP."
        }
        val bytes = androidContext.contentResolver.openInputStream(uri)?.use { input ->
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
        val safeName = (uri.lastPathSegment?.substringAfterLast('/') ?: "evidence")
          .replace(Regex("[^A-Za-z0-9._-]"), "_").take(100).ifBlank { "evidence" }
        gateway.upload(context.tenantId, safeName, mime, bytes)
      }.onSuccess {
        message = "Bukti berhasil diunggah dan checksum dihitung oleh server."
        refresh()
      }.onFailure {
        message = it.message ?: "Upload bukti gagal."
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
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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
  }
}
