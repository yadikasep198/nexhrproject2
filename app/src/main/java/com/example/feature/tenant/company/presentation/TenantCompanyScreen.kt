package com.example.feature.tenant.company.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.localization.CutiBersamaPolicy
import com.example.core.localization.IndonesianTimezone
import com.example.core.localization.SupportedLanguage
import com.example.feature.tenant.core.domain.CompanyPolicyItem
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.localization.presentation.TenantLocalizationPanel
import com.example.feature.tenant.orgbuilder.domain.OrgTemplateIndustry
import com.example.feature.tenant.orgbuilder.presentation.TenantOrgBuilderPanel
import com.example.feature.tenant.presentation.TenantUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TenantCompanyScreen(
  state: TenantUiState,
  initialSubTab: String,
  onUpdateCompany: (String, String, String, String) -> Unit,
  onSaveBranch: (String, String, String, String, Double, Double, Int, String) -> Unit,
  onUpdatePolicy: (String, String, String) -> Unit,
  onRefresh: () -> Unit,
  onSelectTimezone: (IndonesianTimezone) -> Unit = {},
  onSelectLanguage: (SupportedLanguage) -> Unit = {},
  onSelectCutiBersama: (CutiBersamaPolicy) -> Unit = {},
  onLoadDemoOrg: () -> Unit = {},
  onCreateBlankCustomOrg: (String, String, String) -> Unit = { _, _, _ -> },
  onApplyOptionalOrgTemplate: (OrgTemplateIndustry) -> Unit = {},
  onAddOrgDepartment: (String, String) -> Unit = { _, _ -> },
  onAddOrgDivision: (String, String) -> Unit = { _, _ -> },
  onAddOrgJobLevel: (String, String, Int) -> Unit = { _, _, _ -> },
  onAddOrgPosition: (String, String) -> Unit = { _, _ -> },
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember { mutableStateOf(initialSubTab) }
  LaunchedEffect(initialSubTab) { selectedTab = initialSubTab }

  var showAddBranchSheet by remember { mutableStateOf(false) }
  var editingPolicy by remember { mutableStateOf<CompanyPolicyItem?>(null) }

  val canManageCompany = state.context.hasPermission(TenantPermissions.COMPANY_MANAGE)
  val canManageBranch = state.context.hasPermission(TenantPermissions.BRANCH_MANAGE)
  val canManagePolicy = state.context.hasPermission(TenantPermissions.POLICY_MANAGE)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Perusahaan & Kebijakan", onRefreshClick = onRefresh)
    NexTabRow(
      tabs =
        listOf(
          NexTabItem("profil", "Profil"),
          NexTabItem("cabang", "Cabang", state.branches.size),
          NexTabItem("kebijakan", "Kebijakan"),
          NexTabItem("lokalisasi", "Lokalisasi ID"),
          NexTabItem("organisasi", "Org Builder"),
          NexTabItem("integrasi", "Integrasi"),
        ),
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp),
    )

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("tenant_company_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      when (selectedTab) {
        "profil" -> {
          val comp = state.company
          if (comp != null) {
            item {
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(comp.legalName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                    NexStatusBadge("v${comp.version}", NexBadgeStyle.Info)
                  }
                  Text("Nama Tampil: ${comp.displayName}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  Text("NPWP (Masked): ${comp.npwpMasked} • Industri: ${comp.industry}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  Text("Alamat Pusat: ${comp.headquartersAddress}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  Text("Zona Waktu: ${comp.timezone} • Mata Uang: ${comp.currency} • Locale: ${comp.locale}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  Text("Tanggal Efektif: ${comp.effectiveDate} (perubahan tidak menulis ulang riwayat lama)", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
                }
              }
            }
            if (canManageCompany) {
              item {
                var displayName by remember(comp.displayName) { mutableStateOf(comp.displayName) }
                var legalName by remember(comp.legalName) { mutableStateOf(comp.legalName) }
                var address by remember(comp.headquartersAddress) { mutableStateOf(comp.headquartersAddress) }
                var effectiveDate by remember(comp.effectiveDate) { mutableStateOf(comp.effectiveDate) }
                NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexSectionHeader(title = "Perbarui Profil Perusahaan")
                    NexTextField(displayName, { displayName = it }, "Nama Tampilan")
                    NexTextField(legalName, { legalName = it }, "Nama Legal")
                    NexTextField(address, { address = it }, "Alamat Kantor Pusat")
                    NexTextField(effectiveDate, { effectiveDate = it }, "Tanggal Efektif (YYYY-MM-DD)")
                    NexPrimaryButton(
                      text = "Simpan Versi Baru (Preview)",
                      onClick = { onUpdateCompany(displayName, legalName, address, effectiveDate) },
                      modifier = Modifier.fillMaxWidth(),
                      testTag = "tenant_save_company_btn",
                    )
                  }
                }
              }
            }
          }
        }

        "cabang" -> {
          item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("Cabang & Geofence Absensi", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              if (canManageBranch) {
                NexOutlinedButton(
                  text = "+ Cabang",
                  onClick = { showAddBranchSheet = true },
                  testTag = "tenant_add_branch_btn",
                )
              }
            }
          }
          items(state.branches, key = { it.id }) { branch ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_branch_${branch.code}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text("${branch.name} (${branch.code})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge(if (branch.isHeadquarters) "Pusat" else "Aktif", if (branch.isHeadquarters) NexBadgeStyle.Info else NexBadgeStyle.Success)
                }
                Text("${branch.address}, ${branch.city} (${branch.timezone})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text("Geofence: ${branch.latitude}, ${branch.longitude} • Radius ${branch.geofenceRadiusMeters}m", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
                Text("${branch.employeeCount} karyawan • Efektif ${branch.effectiveDate}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
            }
          }
        }

        "kebijakan" -> {
          item {
            NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
              Text("Setiap perubahan kebijakan menggunakan versi dan tanggal efektif agar histori absensi/cuti/payroll masa lalu tetap konsisten.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
            }
          }
          items(state.policies, key = { it.id }) { policy ->
            NexCard(
              modifier = Modifier.fillMaxWidth().testTag("tenant_policy_${policy.id}"),
              contentPadding = PaddingValues(12.dp),
              onClick = { if (canManagePolicy) editingPolicy = policy },
            ) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text("${policy.category} • ${policy.title}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge("v${policy.version}", NexBadgeStyle.Neutral)
                }
                Text(policy.summary, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text("Nilai aktif: ${policy.valueLabel} • Efektif ${policy.effectiveDate}", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
              }
            }
          }
        }

        "integrasi" -> {
          item {
            NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
              Text("Status Jujur: Belum ada integrasi eksternal yang terhubung live. Kredensial/secret API wajib disimpan di server backend Supabase, bukan di aplikasi Android.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
            }
          }
          items(state.integrations, key = { it.id }) { item ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_int_${item.code}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text(item.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge(item.status.label, NexBadgeStyle.Warning)
                }
                Text("Kategori: ${item.category} • Sinkronisasi: ${item.lastSyncLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                Text(item.detailNote, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
            }
          }
        }

        "lokalisasi" -> {
          item(key = "tenant_localization_panel") {
            TenantLocalizationPanel(
              config = state.localizationConfig,
              canManageCompany = canManageCompany,
              onSelectTimezone = onSelectTimezone,
              onSelectLanguage = onSelectLanguage,
              onSelectCutiBersama = onSelectCutiBersama,
            )
          }
        }

        "organisasi" -> {
          item(key = "tenant_org_builder_panel") {
            TenantOrgBuilderPanel(
              org = state.orgBuilderState,
              canManageOrg = canManageCompany,
              onSwitchToDemoSeed = onLoadDemoOrg,
              onCreateBlankCustomOrg = onCreateBlankCustomOrg,
              onApplyOptionalTemplate = onApplyOptionalOrgTemplate,
              onAddDepartment = onAddOrgDepartment,
              onAddDivision = onAddOrgDivision,
              onAddJobLevel = onAddOrgJobLevel,
              onAddPosition = onAddOrgPosition,
            )
          }
        }
      }
    }
  }

  if (showAddBranchSheet) {
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var radius by remember { mutableStateOf("150") }
    var effectiveDate by remember { mutableStateOf("2027-01-01") }
    NexBottomSheet(onDismissRequest = { showAddBranchSheet = false }) {
      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tambah Cabang & Geofence", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        NexTextField(code, { code = it }, "Kode Cabang", placeholder = "Contoh: SBY-01")
        NexTextField(name, { name = it }, "Nama Cabang", placeholder = "Surabaya Regional Office")
        NexTextField(city, { city = it }, "Kota", placeholder = "Surabaya")
        NexTextField(address, { address = it }, "Alamat", placeholder = "Jl. Basuki Rahmat")
        NexTextField(radius, { radius = it }, "Radius Geofence (20–5000m)")
        NexTextField(effectiveDate, { effectiveDate = it }, "Tanggal Efektif (YYYY-MM-DD)")
        NexPrimaryButton(
          text = "Simpan Cabang",
          onClick = {
            onSaveBranch(code, name, city, address, -7.2575, 112.7521, radius.toIntOrNull() ?: 150, effectiveDate)
            showAddBranchSheet = false
          },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
  }

  editingPolicy?.let { pol ->
    var newVal by remember(pol.id) { mutableStateOf(pol.valueLabel) }
    var effDate by remember(pol.id) { mutableStateOf("2027-01-01") }
    NexBottomSheet(onDismissRequest = { editingPolicy = null }) {
      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Edit ${pol.title}", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("Versi saat ini: v${pol.version}. Perubahan membuat versi baru tanpa mengubah riwayat sebelumnya.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        NexTextField(newVal, { newVal = it }, "Nilai Kebijakan Baru")
        NexTextField(effDate, { effDate = it }, "Tanggal Efektif (YYYY-MM-DD)")
        NexPrimaryButton(
          text = "Simpan Kebijakan Baru",
          onClick = {
            onUpdatePolicy(pol.id, newVal, effDate)
            editingPolicy = null
          },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
  }
}
