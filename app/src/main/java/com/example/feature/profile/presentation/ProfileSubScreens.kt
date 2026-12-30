package com.example.feature.profile.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.model.NexRole
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.employee.presentation.ProfileSubDestination

@Composable
fun ProfileSubScreen(
  destination: ProfileSubDestination,
  uiState: NexUiState,
  onBack: () -> Unit,
  onSelectRole: (NexRole) -> Unit,
  modifier: Modifier = Modifier,
  authorizedRole: NexRole? = null,
) {
  BackHandler(onBack = onBack)

  val title =
    when (destination) {
      ProfileSubDestination.DIRECTORY -> "Direktori Karyawan"
      ProfileSubDestination.ORG_STRUCTURE -> "Struktur Organisasi"
      ProfileSubDestination.DOCUMENTS -> "Pusat Dokumen"
      ProfileSubDestination.BENEFITS -> "Tunjangan & Benefit"
      ProfileSubDestination.APP_SETTINGS -> "Pengaturan Aplikasi"
      ProfileSubDestination.ROLE_FOUNDATION -> "Fondasi Multi-Role"
      ProfileSubDestination.UNIFIED_AUTH_IAM -> "Autentikasi & Akses Terpadu"
      ProfileSubDestination.NONE -> ""
    }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack) {
        Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Text(title, style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(NexSpacing.ScreenPadding, 14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      when (destination) {
        ProfileSubDestination.DIRECTORY ->
          items(uiState.directoryMembers, key = { it.id }) { member ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                  modifier = Modifier.size(42.dp).clip(CircleShape).background(NexColors.PrimaryContainer),
                  contentAlignment = Alignment.Center,
                ) {
                  Text(member.initials, color = NexColors.Primary, fontWeight = FontWeight.Bold)
                }
                Column(modifier = Modifier.weight(1f)) {
                  Text(member.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text("${member.position} • ${member.department}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  Text("${member.location} • ${member.email}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                }
              }
            }
          }

        ProfileSubDestination.ORG_STRUCTURE -> {
          item { OrgNodeCard("Head of Product Design", "Siti Rahmawati", "Jakarta HQ", highlighted = false) }
          item { OrgNodeCard("Senior Product Designer (Anda)", "Budi Santoso", "Jakarta HQ", highlighted = true) }
          item { OrgNodeCard("Product Designer", "Nadya Putri", "Jakarta HQ", highlighted = false) }
          item { OrgNodeCard("UX Researcher", "Fajar Nugroho", "Bandung Hub", highlighted = false) }
        }

        ProfileSubDestination.DOCUMENTS -> {
          item {
            Text(
              "Dokumen sensitif akan dilindungi oleh Supabase Storage & RLS per pemilik akun.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextMuted,
            )
          }
          items(uiState.documents, key = { it.id }) { doc ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                  modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(NexColors.PrimaryContainer),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(
                    if (doc.isRestricted) Icons.Outlined.Lock else Icons.Outlined.Description,
                    contentDescription = null,
                    tint = NexColors.Primary,
                    modifier = Modifier.size(20.dp),
                  )
                }
                Column(modifier = Modifier.weight(1f)) {
                  Text(doc.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text("${doc.category} • Diperbarui ${doc.updatedAt}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                }
                NexStatusBadge(
                  text = if (doc.isRestricted) "Terbatas" else "Umum",
                  style = if (doc.isRestricted) NexBadgeStyle.Warning else NexBadgeStyle.Success,
                )
              }
            }
          }
        }

        ProfileSubDestination.BENEFITS -> {
          item { BenefitCard("BPJS Kesehatan", "Kelas 1 • Aktif", "Nomor kepesertaan disembunyikan sampai autentikasi Supabase.") }
          item { BenefitCard("BPJS Ketenagakerjaan", "JHT, JP, JKK, JKM • Aktif", "Dilindungi kebijakan privasi UU PDP.") }
          item { BenefitCard("Asuransi Rawat Jalan", "Plafon Rp 8.000.000 / tahun", "Sisa pratinjau: Rp 6.250.000") }
          item { BenefitCard("Tunjangan Kacamata", "Plafon Rp 1.500.000 / 2 tahun", "Dapat diajukan melalui modul Klaim.") }
        }

        ProfileSubDestination.APP_SETTINGS -> {
          item { BenefitCard("Status Backend", "Supabase Belum Terkonfigurasi", "PHASE UI-01B memfokuskan Global Design System & reusable components.") }
          item { BenefitCard("Keamanan & Privasi", "TLS • Least Privilege • Tanpa service_role", "Akses data biometrik/lokasi hanya aktif setelah izin pengguna diberikan.") }
          item { BenefitCard("Bahasa & Zona Waktu", "Bahasa Indonesia • ${uiState.tenant.timezoneLabel}", "Mengikuti zona waktu tenant.") }
        }

        ProfileSubDestination.ROLE_FOUNDATION -> {
          item {
            Text(
              "Seluruh 11 peran NexHR menggunakan design system yang sama. Validasi akses wajib dijalankan di backend (Supabase RLS).",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
          }
          items(NexRole.entries) { role ->
            val isWebOnlyPlatform = role == NexRole.PLATFORM_SUPER_ADMIN
            val isPermitted =
              !isWebOnlyPlatform &&
                (authorizedRole == null || com.example.core.auth.NexAuthRouteGuard.canSwitchViewRole(authorizedRole, role))
            val selected = role == uiState.selectedPreviewRole && !isWebOnlyPlatform
            Surface(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(14.dp))
                  .clickable { onSelectRole(role) },
              shape = RoundedCornerShape(14.dp),
              color =
                when {
                  isWebOnlyPlatform || !isPermitted -> NexColors.SurfaceVariant
                  selected -> NexColors.PrimaryContainer
                  else -> NexColors.Surface
                },
              border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(role.displayName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text(
                    when {
                      isWebOnlyPlatform -> "Portal Web Terpisah • Diblokir di Android"
                      !isPermitted -> "Dibatasi • Memerlukan peran ${role.displayName}"
                      else -> "Cakupan data: ${role.scopeLabel}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isWebOnlyPlatform || !isPermitted) NexColors.Error else NexColors.TextMuted,
                  )
                }
                NexStatusBadge(
                  text =
                    when {
                      isWebOnlyPlatform -> "Web Only"
                      !isPermitted -> "Dibatasi"
                      selected -> "Aktif"
                      else -> "Pratinjau"
                    },
                  style =
                    when {
                      isWebOnlyPlatform || !isPermitted -> NexBadgeStyle.Error
                      selected -> NexBadgeStyle.SolidSuccess
                      else -> NexBadgeStyle.Neutral
                    },
                )
              }
            }
          }
        }

        ProfileSubDestination.UNIFIED_AUTH_IAM -> Unit

        ProfileSubDestination.NONE -> Unit
      }
    }
  }
}

@Composable
private fun OrgNodeCard(role: String, name: String, location: String, highlighted: Boolean) {
  NexCard(
    modifier = Modifier.fillMaxWidth(),
    backgroundColor = if (highlighted) NexColors.PrimaryContainer else NexColors.Surface,
    borderColor = if (highlighted) NexColors.Primary else NexColors.Border,
  ) {
    Text(role, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = if (highlighted) NexColors.Primary else NexColors.TextMuted)
    Spacer(modifier = Modifier.height(2.dp))
    Text(name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    Text(location, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
  }
}

@Composable
private fun BenefitCard(title: String, status: String, note: String) {
  NexCard(modifier = Modifier.fillMaxWidth()) {
    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    Spacer(modifier = Modifier.height(4.dp))
    Text(status, style = MaterialTheme.typography.labelLarge, color = NexColors.Primary)
    Spacer(modifier = Modifier.height(4.dp))
    Text(note, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
  }
}
