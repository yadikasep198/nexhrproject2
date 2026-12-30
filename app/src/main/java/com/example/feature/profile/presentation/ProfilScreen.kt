package com.example.feature.profile.presentation

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.card.NexProfileMenuCard
import com.example.core.designsystem.components.employee.NexProfileHeader
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.model.NexRole
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.employee.presentation.ProfileSubDestination

@Composable
fun ProfilScreen(
  uiState: NexUiState,
  onSelectTab: (String) -> Unit,
  onOpenSub: (ProfileSubDestination) -> Unit,
  onCloseSub: () -> Unit,
  onSelectRole: (NexRole) -> Unit,
  onOpenUiStatePicker: () -> Unit,
  onRefresh: () -> Unit,
  onOpenServices: (HomeModalDestination) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (uiState.profileSubDestination != ProfileSubDestination.NONE) {
    ProfileSubScreen(
      destination = uiState.profileSubDestination,
      uiState = uiState,
      onBack = onCloseSub,
      onSelectRole = onSelectRole,
      modifier = modifier,
    )
    return
  }

  val tabs =
    listOf(
      NexTabItem("ringkasan", "Ringkasan"),
      NexTabItem("kepegawaian", "Kepegawaian"),
      NexTabItem("darurat", "Darurat"),
      NexTabItem("aktivitas", "Aktivitas"),
    )

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(
      title = "Profil Saya",
      onRefreshClick = onRefresh,
      onServicesClick = { onOpenServices(HomeModalDestination.ALL_SERVICES) },
    )

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
    ) {
      item {
        NexProfileHeader(
          initials = uiState.employee.initials,
          fullName = uiState.employee.fullName,
          employmentStatus = uiState.employee.employmentStatus,
          position = uiState.employee.position,
          nipAndLocation = "NIP: ${uiState.employee.nip} • ${uiState.employee.locationName}",
        )
      }

      item {
        NexTabRow(tabs = tabs, selectedTabId = uiState.profileTabId, onSelectTab = onSelectTab)
      }

      when (uiState.profileTabId) {
        "ringkasan" -> {
          item {
            NexProfileMenuCard(
              icon = Icons.Outlined.Group,
              title = "Direktori Karyawan",
              subtitle = "Cari kontak & divisi",
              onClick = { onOpenSub(ProfileSubDestination.DIRECTORY) },
              testTag = "profile_menu_directory",
            )
          }
          item {
            NexProfileMenuCard(
              icon = Icons.Outlined.Layers,
              title = "Struktur Organisasi",
              subtitle = "Bagan hierarki tim",
              onClick = { onOpenSub(ProfileSubDestination.ORG_STRUCTURE) },
              testTag = "profile_menu_org",
            )
          }
          item {
            NexProfileMenuCard(
              icon = Icons.Outlined.FolderOpen,
              title = "Pusat Dokumen",
              subtitle = "Kontrak PKWTT, NPWP, BPJS",
              onClick = { onOpenSub(ProfileSubDestination.DOCUMENTS) },
              testTag = "profile_menu_docs",
            )
          }
          item {
            NexProfileMenuCard(
              icon = Icons.Outlined.FavoriteBorder,
              title = "Tunjangan & Benefit",
              subtitle = "Asuransi, BPJS, Kacamata",
              onClick = { onOpenSub(ProfileSubDestination.BENEFITS) },
              testTag = "profile_menu_benefits",
            )
          }
          item {
            NexProfileMenuCard(
              icon = Icons.Outlined.Settings,
              title = "Pengaturan Aplikasi",
              subtitle = "Keamanan, Bahasa, Bantuan",
              onClick = { onOpenSub(ProfileSubDestination.APP_SETTINGS) },
              testTag = "profile_menu_settings",
            )
          }

          item {
            Spacer(modifier = Modifier.height(2.dp))
            NexCard(
              modifier = Modifier.fillMaxWidth().testTag("profile_demo_card"),
              onClick = { onOpenSub(ProfileSubDestination.ROLE_FOUNDATION) },
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                  Text(
                    text = "Mode Demo & Tampilan",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = NexColors.TextPrimary,
                  )
                  Text(
                    text = "Peran pratinjau: ${uiState.selectedPreviewRole.displayName} • Supabase belum terhubung",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexColors.TextMuted,
                  )
                }
                NexStatusBadge("Pratinjau", NexBadgeStyle.Info)
              }
              Spacer(modifier = Modifier.height(10.dp))
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NexCard(
                  backgroundColor = NexColors.SurfaceVariant,
                  borderColor = NexColors.Border,
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                  onClick = onOpenUiStatePicker,
                  modifier = Modifier.weight(1f),
                ) {
                  Text("Uji UI State", style = MaterialTheme.typography.labelLarge, color = NexColors.Primary)
                }
                NexCard(
                  backgroundColor = NexColors.PrimaryContainer,
                  borderColor = NexColors.PrimaryBorder,
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                  onClick = { onOpenSub(ProfileSubDestination.ROLE_FOUNDATION) },
                  modifier = Modifier.weight(1f),
                ) {
                  Text("Fondasi Role", style = MaterialTheme.typography.labelLarge, color = NexColors.PrimaryDark)
                }
              }
            }
          }
        }

        "kepegawaian" -> item {
          InfoSectionCard(
            title = "Data Kepegawaian",
            rows =
              listOf(
                "Perusahaan" to uiState.tenant.companyName,
                "Departemen" to uiState.employee.department,
                "Jabatan" to uiState.employee.position,
                "Status Kontrak" to uiState.employee.contractEnd,
                "Tanggal Bergabung" to uiState.employee.joinDate,
                "Lokasi Kerja" to uiState.employee.locationName,
              ),
          )
        }

        "darurat" -> item {
          InfoSectionCard(
            title = "Kontak Darurat",
            rows =
              listOf(
                "Nama Kontak" to uiState.employee.emergencyContactName,
                "Hubungan" to uiState.employee.emergencyContactRelation,
                "Nomor Telepon" to uiState.employee.emergencyContactPhone,
                "Email Pribadi" to uiState.employee.email,
              ),
          )
        }

        "aktivitas" -> item {
          InfoSectionCard(
            title = "Aktivitas Terakhir",
            rows =
              listOf(
                "Sesi Saat Ini" to "Pratinjau Lokal (tanpa token Supabase)",
                "Absensi Hari Ini" to "${uiState.checkInTimeLabel} – ${uiState.checkOutTimeLabel}",
                "Notifikasi Belum Dibaca" to "${uiState.unreadInboxCount} pesan",
                "Peran Aktif" to "${uiState.selectedPreviewRole.displayName} (${uiState.selectedPreviewRole.scopeLabel})",
              ),
          )
        }
      }
    }
  }
}

@Composable
private fun InfoSectionCard(title: String, rows: List<Pair<String, String>>) {
  NexCard(modifier = Modifier.fillMaxWidth()) {
    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    Spacer(modifier = Modifier.height(10.dp))
    rows.forEachIndexed { index, (label, value) ->
      Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
      }
      if (index < rows.lastIndex) {
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(NexColors.Border.copy(alpha = 0.6f)))
      }
    }
  }
}
