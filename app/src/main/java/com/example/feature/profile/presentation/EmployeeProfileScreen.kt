package com.example.feature.profile.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.card.NexProfileMenuCard
import com.example.core.designsystem.components.employee.NexProfileHeader
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexErrorState
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.model.DataViewState
import com.example.core.model.NexRole
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.employee.presentation.ProfileSubDestination
import com.example.feature.profile.presentation.benefits.EmployeeBenefitsScreen
import com.example.feature.profile.presentation.directory.EmployeeDirectoryScreen
import com.example.feature.profile.presentation.documents.EmployeeDocumentCenterScreen
import com.example.feature.profile.presentation.organization.OrganizationStructureScreen
import com.example.feature.auth.presentation.UnifiedAuthPortalScreen
import com.example.feature.profile.presentation.settings.EmployeeAppSettingsScreen
import com.example.feature.profile.presentation.tabs.ActivityTabContent
import com.example.feature.profile.presentation.tabs.EmergencyTabContent
import com.example.feature.profile.presentation.tabs.EmploymentTabContent

/**
 * PHASE UI-01F Employee Profile screen replicating Screenshot 6 (`Profil Saya`).
 * Strictly preserves mint profile header, 4 tabs, 5 menu cards, and Demo card.
 */
@Composable
fun EmployeeProfileScreen(
  nexUiState: NexUiState,
  profileViewModel: ProfileViewModel,
  onSelectTab: (String) -> Unit,
  onOpenSub: (ProfileSubDestination) -> Unit,
  onCloseSub: () -> Unit,
  onSelectRole: (NexRole) -> Unit,
  onOpenUiStatePicker: () -> Unit,
  onRefresh: () -> Unit,
  onOpenServices: (HomeModalDestination) -> Unit,
  onShowMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
  onApplyAuthorizedContext: ((tenantId: String, companyName: String, role: NexRole) -> Unit)? = null,
  onLogout: ((allDevices: Boolean) -> Unit)? = null,
  authViewModel: com.example.feature.auth.presentation.UnifiedAuthViewModel? = null,
) {
  val state by profileViewModel.uiState.collectAsStateWithLifecycle()
  val authUiState = authViewModel?.uiState?.collectAsStateWithLifecycle()?.value
  val authorizedRole = authUiState?.activeSession?.activeMembership?.role

  LaunchedEffect(state.feedbackMessage) {
    val msg = state.feedbackMessage
    if (msg != null) {
      onShowMessage(msg)
      profileViewModel.clearFeedback()
    }
  }

  when (nexUiState.profileSubDestination) {
    ProfileSubDestination.DIRECTORY -> {
      BackHandler(onBack = onCloseSub)
      EmployeeDirectoryScreen(
        state = state,
        onBack = onCloseSub,
        onQueryChange = profileViewModel::onDirectoryQueryChange,
        onSelectDept = profileViewModel::onDirectoryDeptFilter,
        onSelectBranch = profileViewModel::onDirectoryBranchFilter,
        onLoadMore = profileViewModel::loadMoreDirectory,
        onSelectMember = profileViewModel::selectDirectoryMember,
        modifier = modifier,
      )
      return
    }

    ProfileSubDestination.ORG_STRUCTURE -> {
      BackHandler(onBack = onCloseSub)
      OrganizationStructureScreen(
        nodes = state.orgNodes,
        onBack = onCloseSub,
        modifier = modifier,
      )
      return
    }

    ProfileSubDestination.DOCUMENTS -> {
      BackHandler(onBack = onCloseSub)
      EmployeeDocumentCenterScreen(
        state = state,
        onBack = onCloseSub,
        onQueryChange = profileViewModel::onDocumentQueryChange,
        onSelectCategory = profileViewModel::onDocumentCategorySelected,
        onToggleExpiring = profileViewModel::onToggleExpiringDocuments,
        onSelectDocument = profileViewModel::selectDocument,
        onRequestDownload = profileViewModel::requestDocumentDownload,
        modifier = modifier,
      )
      return
    }

    ProfileSubDestination.BENEFITS -> {
      BackHandler(onBack = onCloseSub)
      EmployeeBenefitsScreen(
        state = state,
        onBack = onCloseSub,
        onSelectBenefit = profileViewModel::selectBenefit,
        modifier = modifier,
      )
      return
    }

    ProfileSubDestination.APP_SETTINGS -> {
      BackHandler(onBack = onCloseSub)
      EmployeeAppSettingsScreen(
        state = state,
        onBack = onCloseSub,
        onUpdateSettings = profileViewModel::updateSettings,
        onConfirmLogout = {
          onCloseSub()
          if (onLogout != null) {
            onLogout(false)
          } else if (authViewModel != null) {
            authViewModel.logout(allDevices = false)
          } else {
            onShowMessage("Sesi lokal direset.")
          }
        },
        modifier = modifier,
        onOpenUnifiedIam = { onOpenSub(ProfileSubDestination.UNIFIED_AUTH_IAM) },
      )
      return
    }

    ProfileSubDestination.ROLE_FOUNDATION -> {
      ProfileSubScreen(
        destination = ProfileSubDestination.ROLE_FOUNDATION,
        uiState = nexUiState,
        onBack = onCloseSub,
        onSelectRole = onSelectRole,
        modifier = modifier,
        authorizedRole = authorizedRole,
      )
      return
    }

    ProfileSubDestination.UNIFIED_AUTH_IAM -> {
      BackHandler(onBack = onCloseSub)
      UnifiedAuthPortalScreen(
        onBack = onCloseSub,
        onApplyAuthorizedRoleAndTenant = { tenantId, companyName, role ->
          if (onApplyAuthorizedContext != null) {
            onApplyAuthorizedContext(tenantId, companyName, role)
          } else {
            onSelectRole(role)
          }
          onCloseSub()
          onShowMessage("Konteks sesi IAM diterapkan: $companyName (${role.displayName}).")
        },
        modifier = modifier,
        authViewModel = authViewModel ?: androidx.lifecycle.viewmodel.compose.viewModel(),
        showSandboxHelpers = false,
      )
      return
    }

    ProfileSubDestination.NONE -> Unit
  }

  val tabs =
    listOf(
      NexTabItem("ringkasan", "Ringkasan"),
      NexTabItem("kepegawaian", "Kepegawaian"),
      NexTabItem("darurat", "Darurat"),
      NexTabItem("aktivitas", "Aktivitas"),
    )

  val displayInitials = state.profile?.initials ?: nexUiState.employee.initials
  val displayName = state.profile?.fullName ?: nexUiState.employee.fullName
  val displayStatus = state.profile?.employmentStatus ?: nexUiState.employee.employmentStatus
  val displayPosition = state.profile?.position ?: nexUiState.employee.position
  val displayNip = state.profile?.nip ?: nexUiState.employee.nip
  val displayBranch = state.profile?.branchName ?: nexUiState.employee.locationName

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(
      title = "Profil Saya",
      onRefreshClick = {
        profileViewModel.refreshAll()
        onRefresh()
      },
      onServicesClick = { onOpenServices(HomeModalDestination.ALL_SERVICES) },
    )

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("profile_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
    ) {
      item {
        NexProfileHeader(
          initials = displayInitials,
          fullName = displayName,
          employmentStatus = displayStatus,
          position = displayPosition,
          nipAndLocation = "NIP: $displayNip • $displayBranch",
          modifier = Modifier.testTag("profile_header_card"),
        )
      }

      item {
        NexTabRow(
          tabs = tabs,
          selectedTabId = nexUiState.profileTabId,
          onSelectTab = onSelectTab,
        )
      }

      when {
        nexUiState.dataViewState == DataViewState.LOADING || state.isLoading -> item {
          NexLoadingState(message = "Memuat profil karyawan...")
        }

        nexUiState.dataViewState == DataViewState.ERROR || state.errorMessage != null -> item {
          NexErrorState(
            title = "Gagal memuat profil",
            message = state.errorMessage ?: "Data profil tidak dapat dimuat saat ini.",
            onRetry = {
              profileViewModel.refreshAll()
              onRefresh()
            },
          )
        }

        nexUiState.profileTabId == "ringkasan" -> {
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
                    text = if (authorizedRole != null) "Kontrol Sesi & Pratinjau Peran" else "Mode Demo & Tampilan",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = NexColors.TextPrimary,
                  )
                  Text(
                    text =
                      if (authorizedRole != null) {
                        "Peran aktif: ${nexUiState.selectedPreviewRole.displayName} • Otorisasi resmi: ${authorizedRole.displayName}"
                      } else {
                        "Peran pratinjau: ${nexUiState.selectedPreviewRole.displayName} • Supabase belum terhubung"
                      },
                    style = MaterialTheme.typography.bodySmall,
                    color = NexColors.TextMuted,
                  )
                }
                NexStatusBadge(
                  text = if (authorizedRole != null) "Terautentikasi" else "Pratinjau",
                  style = if (authorizedRole != null) NexBadgeStyle.Success else NexBadgeStyle.Info,
                )
              }
              Spacer(modifier = Modifier.height(10.dp))
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NexCard(
                  backgroundColor = NexColors.SurfaceVariant,
                  borderColor = NexColors.Border,
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                  onClick = onOpenUiStatePicker,
                  modifier = Modifier.weight(1f).testTag("profile_test_ui_state"),
                ) {
                  Text("Uji UI State", style = MaterialTheme.typography.labelLarge, color = NexColors.Primary)
                }
                NexCard(
                  backgroundColor = NexColors.PrimaryContainer,
                  borderColor = NexColors.PrimaryBorder,
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                  onClick = { onOpenSub(ProfileSubDestination.ROLE_FOUNDATION) },
                  modifier = Modifier.weight(1f).testTag("profile_role_foundation"),
                ) {
                  Text("Fondasi Role", style = MaterialTheme.typography.labelLarge, color = NexColors.PrimaryDark)
                }
              }
            }
          }
        }

        nexUiState.profileTabId == "kepegawaian" -> item {
          EmploymentTabContent(
            employment = state.employment,
            history = state.employmentHistory,
            correctionRequests = state.coreHrCorrectionRequests,
            onSubmitCorrection = profileViewModel::submitSelfServiceCorrection,
          )
        }

        nexUiState.profileTabId == "darurat" -> item {
          EmergencyTabContent(
            contacts = state.emergencyContacts,
            pendingRequests = state.pendingEmergencyRequests,
            onSubmitChangeRequest = profileViewModel::submitEmergencyContactChange,
          )
        }

        nexUiState.profileTabId == "aktivitas" -> item {
          ActivityTabContent(logs = state.activityLogs)
        }
      }
    }
  }
}
