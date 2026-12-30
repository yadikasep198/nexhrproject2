package com.example.feature.profile.presentation.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexDropdownField
import com.example.core.designsystem.components.input.NexSwitch
import com.example.core.designsystem.components.overlay.NexConfirmationDialog
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.profile.domain.EmployeeSettings
import com.example.feature.profile.presentation.ProfileUiState

@Composable
fun EmployeeAppSettingsScreen(
  state: ProfileUiState,
  onBack: () -> Unit,
  onUpdateSettings: ((EmployeeSettings) -> EmployeeSettings) -> Unit,
  onConfirmLogout: () -> Unit,
  modifier: Modifier = Modifier,
  onOpenUnifiedIam: () -> Unit = {},
) {
  val settings = state.settings
  var showLogoutDialog by remember { mutableStateOf(false) }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column(modifier = Modifier.weight(1f)) {
        Text("Pengaturan Aplikasi", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text("Preferensi, keamanan, dan perangkat aktif", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("settings_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Text("Tampilan & Bahasa", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(10.dp))
          NexDropdownField(
            label = "Bahasa Aplikasi",
            selectedOption = settings.languageLabel,
            options = listOf("Bahasa Indonesia", "English (Rencana)"),
            onSelectOption = { lang -> onUpdateSettings { it.copy(languageLabel = lang) } },
          )
          Spacer(modifier = Modifier.height(10.dp))
          NexDropdownField(
            label = "Tema",
            selectedOption = settings.themeModeLabel,
            options = listOf("Terang (Standar NexHR)", "Ikuti Sistem (Rencana)"),
            onSelectOption = { theme -> onUpdateSettings { it.copy(themeModeLabel = theme) } },
          )
        }
      }

      item {
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Text("Preferensi Notifikasi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(4.dp))
          NexSwitch(
            checked = settings.pushNotificationsEnabled,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(pushNotificationsEnabled = enabled) } },
            label = "Notifikasi Push",
            subtitle = "Pengiriman push FCM/server belum aktif di pratinjau",
            modifier = Modifier.testTag("settings_push_switch"),
          )
          HorizontalDivider(color = NexColors.Border.copy(alpha = 0.6f))
          NexSwitch(
            checked = settings.emailNotificationsEnabled,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(emailNotificationsEnabled = enabled) } },
            label = "Notifikasi Email",
            subtitle = "Ringkasan persetujuan dan dokumen resmi",
          )
          HorizontalDivider(color = NexColors.Border.copy(alpha = 0.6f))
          NexSwitch(
            checked = settings.payrollAlertsEnabled,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(payrollAlertsEnabled = enabled) } },
            label = "Peringatan Slip Gaji",
          )
          HorizontalDivider(color = NexColors.Border.copy(alpha = 0.6f))
          NexSwitch(
            checked = settings.leaveAlertsEnabled,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(leaveAlertsEnabled = enabled) } },
            label = "Pembaruan Cuti & Persetujuan",
          )
          HorizontalDivider(color = NexColors.Border.copy(alpha = 0.6f))
          NexSwitch(
            checked = settings.shiftRemindersEnabled,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(shiftRemindersEnabled = enabled) } },
            label = "Pengingat Jadwal Shift",
          )
        }
      }

      item {
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Text("Keamanan & Biometrik", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(4.dp))
          NexSwitch(
            checked = settings.biometricLockEnabled,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(biometricLockEnabled = enabled) } },
            label = "Kunci Biometrik (Opt-in)",
            subtitle = "Akan aktif saat modul BiometricPrompt dihubungkan ke sesi Supabase Auth",
            modifier = Modifier.testTag("settings_biometric_switch"),
          )
        }
      }

      item {
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Text("Perangkat & Sesi Aktif", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(8.dp))
          state.activeSessions.forEachIndexed { idx, session ->
            Row(
              modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(session.deviceName, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
                Text("${session.platformLabel} • ${session.locationLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text(session.lastActiveLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
              NexStatusBadge(
                text = if (session.isCurrentDevice) "Perangkat Ini" else "Aktif",
                style = if (session.isCurrentDevice) NexBadgeStyle.Success else NexBadgeStyle.Neutral,
              )
            }
            if (idx < state.activeSessions.lastIndex) {
              HorizontalDivider(color = NexColors.Border.copy(alpha = 0.6f))
            }
          }
        }
      }

      item {
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Text("Autentikasi & Akses Multi-Tenant (IAM)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            "Kelola login Supabase Auth, registrasi pemilik perusahaan, undangan satu kali pakai, pemilih tenant, pemulihan kata sandi, MFA & log audit.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextMuted,
          )
          Spacer(modifier = Modifier.height(8.dp))
          NexOutlinedButton(
            text = "Buka Pusat Autentikasi (IAM)",
            onClick = onOpenUnifiedIam,
            modifier = Modifier.fillMaxWidth(),
            testTag = "settings_open_iam_portal",
          )
        }
      }

      item {
        NexCard(modifier = Modifier.fillMaxWidth()) {
          Text("Bantuan & Legal", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(8.dp))
          InfoLine("Pusat Bantuan HR", "helpdesk@nusantaradigital.id (Pratinjau)")
          InfoLine("Kebijakan Privasi", "Mengacu pada UU PDP Indonesia")
          InfoLine("Syarat & Ketentuan", "Versi Dokumen 2026.1")
          InfoLine("Versi Aplikasi", settings.appVersionLabel)
          InfoLine("Status Sesi", "Dilindungi AndroidKeyStore & Supabase Auth")
        }
      }

      item {
        NexOutlinedButton(
          text = "Keluar dari Akun",
          leadingIcon = Icons.AutoMirrored.Rounded.Logout,
          borderColor = NexColors.Error,
          contentColor = NexColors.Error,
          onClick = { showLogoutDialog = true },
          modifier = Modifier.fillMaxWidth(),
          testTag = "settings_logout_button",
        )
      }
    }
  }

  if (showLogoutDialog) {
    NexConfirmationDialog(
      title = "Keluar dari NexHR?",
      message = "Sesi autentikasi terenkripsi di perangkat ini dan cache workspace tenant akan dihapus.",
      confirmText = "Ya, Keluar",
      isDestructive = true,
      onConfirm = {
        showLogoutDialog = false
        onConfirmLogout()
      },
      onDismiss = { showLogoutDialog = false },
    )
  }
}

@Composable
private fun InfoLine(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = NexColors.TextPrimary)
  }
}
