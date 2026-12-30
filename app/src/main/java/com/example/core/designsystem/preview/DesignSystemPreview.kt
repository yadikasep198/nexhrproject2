package com.example.core.designsystem.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.badge.NexStatusIndicator
import com.example.core.designsystem.components.button.NexLoadingButton
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.button.NexTextButton
import com.example.core.designsystem.components.card.NexActionCard
import com.example.core.designsystem.components.card.NexElevatedCard
import com.example.core.designsystem.components.card.NexNotificationCard
import com.example.core.designsystem.components.card.NexOutlinedCard
import com.example.core.designsystem.components.card.NexProfileMenuCard
import com.example.core.designsystem.components.employee.NexAttendanceHistory
import com.example.core.designsystem.components.employee.NexEmployeeHeader
import com.example.core.designsystem.components.employee.NexLeaveBalance
import com.example.core.designsystem.components.employee.NexLeaveSummaryCard
import com.example.core.designsystem.components.employee.NexPayrollSummary
import com.example.core.designsystem.components.employee.NexProfileHeader
import com.example.core.designsystem.components.employee.NexQuickAccessGrid
import com.example.core.designsystem.components.employee.NexQuickAccessItem
import com.example.core.designsystem.components.employee.NexVerificationPanel
import com.example.core.designsystem.components.input.NexCheckbox
import com.example.core.designsystem.components.input.NexDropdownField
import com.example.core.designsystem.components.input.NexRadioButton
import com.example.core.designsystem.components.input.NexSearchField
import com.example.core.designsystem.components.input.NexSwitch
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexBottomNavTab
import com.example.core.designsystem.components.navigation.NexBottomNavigation
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.components.state.NexSuccessState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.designsystem.theme.NexHRTheme

/** Comprehensive visual catalog for inspecting all NexHR Design System tokens and components. */
@Preview(showBackground = true, heightDp = 2400)
@Composable
fun DesignSystemPreview() {
  NexHRTheme {
    var selectedTab by remember { mutableStateOf("ringkasan") }
    var searchQuery by remember { mutableStateOf("") }
    var textValue by remember { mutableStateOf("Budi Santoso") }
    var dropdownValue by remember { mutableStateOf("Cuti Tahunan") }
    var checked by remember { mutableStateOf(true) }
    var switchOn by remember { mutableStateOf(true) }
    var currentNav by remember { mutableStateOf(NexBottomNavTab.BERANDA) }

    Column(
      modifier =
        Modifier.fillMaxSize()
          .background(NexColors.Background)
          .verticalScroll(rememberScrollState())
          .padding(NexSpacing.ScreenPadding),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      NexTopBar(title = "NexHR Design System", onRefreshClick = {}, onServicesClick = {})

      // Colors
      NexSectionHeader(title = "Color Tokens")
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Swatch("Primary", NexColors.Primary)
        Swatch("Variant", NexColors.PrimaryVariant)
        Swatch("Mint", NexColors.PrimaryContainer)
        Swatch("Secondary", NexColors.Secondary)
        Swatch("Warning", NexColors.Warning)
        Swatch("Error", NexColors.Error)
      }

      // Typography
      NexSectionHeader(title = "Typography Tokens")
      Text("Display — 07:26:14", style = MaterialTheme.typography.displaySmall)
      Text("Headline — Selamat Pagi", style = MaterialTheme.typography.headlineSmall)
      Text("Title — Absensi & Waktu", style = MaterialTheme.typography.titleLarge)
      Text("Body — Informasi ringkas dan mudah dibaca.", style = MaterialTheme.typography.bodyLarge)
      Text("Caption — 26 Des • 14:22 WIB", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)

      // Buttons
      NexSectionHeader(title = "Buttons")
      NexPrimaryButton(text = "Primary Button", onClick = {}, modifier = Modifier.fillMaxWidth())
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NexSecondaryButton(text = "Secondary", onClick = {}, modifier = Modifier.weight(1f))
        NexOutlinedButton(text = "Outlined", onClick = {}, modifier = Modifier.weight(1f))
      }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NexLoadingButton(text = "Submit", loadingText = "Menyimpan...", isLoading = true, onClick = {}, modifier = Modifier.weight(1f))
        NexTextButton(text = "Text Button", onClick = {})
      }

      // Badges & Tabs
      NexSectionHeader(title = "Badges & Tabs")
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        NexStatusBadge("Hadir", NexBadgeStyle.Success, showDot = true)
        NexStatusBadge("Menunggu", NexBadgeStyle.Warning)
        NexStatusBadge("Tidak Valid", NexBadgeStyle.Error)
        NexStatusBadge("Libur", NexBadgeStyle.Info)
      }
      NexStatusIndicator("GPS Verified • 38m", NexColors.Success)
      NexTabRow(
        tabs = listOf(NexTabItem("ringkasan", "Ringkasan"), NexTabItem("notif", "Notifikasi", 3)),
        selectedTabId = selectedTab,
        onSelectTab = { selectedTab = it },
      )

      // Employee Components
      NexSectionHeader(title = "Employee Components")
      NexEmployeeHeader(
        initials = "BS",
        companyName = "PT Nusantara Digital Grup",
        subtitle = "Produk & Desain • NIP NXR-2023-0142",
        hasUnreadNotifications = true,
        onAvatarClick = {},
        onNotificationClick = {},
      )
      NexProfileHeader("BS", "Budi Santoso", "PKWTT", "Senior Product Designer", "NIP: NXR-2023-0142 • Jakarta HQ")
      NexQuickAccessGrid(
        items =
          listOf(
            NexQuickAccessItem("abs", "Absensi", Icons.Outlined.Schedule, NexColors.Primary) {},
            NexQuickAccessItem("cuti", "Cuti", Icons.Outlined.CalendarMonth, NexColors.Secondary) {},
            NexQuickAccessItem("dir", "Direktori", Icons.Outlined.Group, NexColors.TextSecondary) {},
            NexQuickAccessItem("doc", "Dokumen", Icons.Outlined.FolderOpen, NexColors.Warning) {},
          )
      )
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NexLeaveBalance("Cuti Tahunan", 7, 12, NexColors.Primary, Modifier.weight(1f))
        NexLeaveBalance("Cuti Sakit", 11, 12, NexColors.Secondary, Modifier.weight(1f))
      }
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NexLeaveSummaryCard(7, 12, {}, Modifier.weight(1f))
        NexPayrollSummary("Rp 15.227.500", "Des 2026", "Terbit", {}, Modifier.weight(1f))
      }
      NexAttendanceHistory("Kam", "24", "08:52 – 17:34", "Jakarta HQ • 8j 42m", "Hadir", NexBadgeStyle.Success)
      NexVerificationPanel("GPS Verified • 38m", true, "Wajah Terdeteksi • Siap Absen", "Pratinjau Komponen")

      // Cards
      NexSectionHeader(title = "Cards")
      NexElevatedCard { Text("Elevated Card", style = MaterialTheme.typography.titleSmall) }
      NexOutlinedCard { Text("Outlined Mint Card", style = MaterialTheme.typography.titleSmall) }
      NexActionCard("Aksi Cepat", "Contoh action card", Icons.Outlined.Schedule, {})
      NexProfileMenuCard(Icons.Outlined.FolderOpen, "Pusat Dokumen", "Kontrak PKWTT, NPWP, BPJS", {})
      NexNotificationCard("Slip Gaji Terbit", "Rincian gaji siap dilihat.", "25 Des • 09:00", true, {})

      // Inputs
      NexSectionHeader(title = "Inputs")
      NexTextField(textValue, { textValue = it }, "Nama Lengkap")
      NexSearchField(searchQuery, { searchQuery = it }, placeholder = "Cari karyawan...")
      NexDropdownField("Jenis Cuti", dropdownValue, listOf("Cuti Tahunan", "Cuti Sakit"), { dropdownValue = it })
      NexCheckbox(checked, { checked = it }, "Setujui kebijakan privasi")
      NexRadioButton(checked, { checked = !checked }, "Mode WFO")
      NexSwitch(switchOn, { switchOn = it }, "Notifikasi Realtime", subtitle = "Aktifkan pembaruan otomatis")

      // States
      NexSectionHeader(title = "States")
      NexLoadingState("Memuat...")
      NexEmptyState("Kosong", "Belum ada data.")
      NexErrorState("Error", "Koneksi gagal.", {})
      NexSuccessState("Berhasil", "Tersimpan di pratinjau.")

      // Bottom Navigation
      NexSectionHeader(title = "Employee Bottom Navigation")
      NexBottomNavigation(currentTab = currentNav, unreadInboxCount = 3, onSelectTab = { currentNav = it })
      Spacer(Modifier.height(16.dp))
    }
  }
}

@Composable
private fun Swatch(label: String, color: Color) {
  Column {
    Box(modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(color))
    Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
  }
}
