package com.example.feature.tenant.users.presentation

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
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexSearchField
import com.example.core.designsystem.components.input.NexSwitch
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.tenant.core.domain.InvitationStatus
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantUserStatus
import com.example.feature.tenant.presentation.TenantUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TenantUsersScreen(
  state: TenantUiState,
  initialSubTab: String,
  onInviteUser: (String, String, String, String) -> Unit,
  onResendInvite: (String) -> Unit,
  onRevokeInvite: (String) -> Unit,
  onChangeUserStatus: (String, TenantUserStatus) -> Unit,
  onUpdateMfaPolicy: (Boolean, Boolean) -> Unit,
  onRevokeSession: (String) -> Unit,
  onRefresh: () -> Unit,
  onDuplicateGovernanceRole: (String, String, String, String) -> Unit = { _, _, _, _ -> },
  onToggleGovernanceAdminActive: (String, Boolean, String) -> Unit = { _, _, _ -> },
  onDecidePrivilegedOperation: (String, Boolean, Int, String) -> Unit = { _, _, _, _ -> },
  onPublishEnterprisePolicy: (String, Int) -> Unit = { _, _ -> },
  onRevokeSupportAccessGrant: (String, String) -> Unit = { _, _ -> },
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember { mutableStateOf(initialSubTab) }
  LaunchedEffect(initialSubTab) { selectedTab = initialSubTab }

  var searchQuery by remember { mutableStateOf("") }
  var showInviteSheet by remember { mutableStateOf(false) }

  val canInvite = state.context.hasPermission(TenantPermissions.USER_INVITE)
  val canManageUsers = state.context.hasPermission(TenantPermissions.USER_MANAGE)
  val canManageRoles = state.context.hasPermission(TenantPermissions.ROLE_MANAGE)
  val canManageSecurity = state.context.hasPermission(TenantPermissions.SECURITY_MANAGE)
  val canManagePolicies = state.context.hasPermission(TenantPermissions.POLICY_MANAGE)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Pengguna, Akses & Keamanan", onRefreshClick = onRefresh)
    NexTabRow(
      tabs =
        listOf(
          NexTabItem("pengguna", "Pengguna", state.users.size),
          NexTabItem("undangan", "Undangan", state.invitations.count { it.status != InvitationStatus.REVOKED }),
          NexTabItem("roles", "Role & Izin"),
          NexTabItem("keamanan", "Keamanan"),
          NexTabItem("governance", "Tata Kelola"),
        ),
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp),
    )

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("tenant_users_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      when (selectedTab) {
        "pengguna" -> {
          item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
              NexSearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "Cari nama, email, atau role...",
                modifier = Modifier.weight(1f),
              )
              if (canInvite) {
                NexPrimaryButton(
                  text = "Undang",
                  onClick = { showInviteSheet = true },
                  testTag = "tenant_invite_user_btn",
                )
              }
            }
          }
          val filtered =
            state.users.filter {
              searchQuery.isBlank() ||
                it.fullName.contains(searchQuery, ignoreCase = true) ||
                it.email.contains(searchQuery, ignoreCase = true) ||
                it.roleLabel.contains(searchQuery, ignoreCase = true)
            }
          items(filtered, key = { it.id }) { user ->
            val style =
              when (user.status) {
                TenantUserStatus.ACTIVE -> NexBadgeStyle.Success
                TenantUserStatus.SUSPENDED -> NexBadgeStyle.Warning
                TenantUserStatus.DEACTIVATED -> NexBadgeStyle.Error
                else -> NexBadgeStyle.Info
              }
            NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_user_${user.id}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text("${user.fullName} (${user.employeeCode})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge(user.status.label, style)
                }
                Text("${user.email} • ${user.roleLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text("${user.departmentName} • ${user.branchName} • MFA: ${if (user.mfaEnabled) "Aktif" else "Belum"}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                if (canManageUsers && !user.isPrimaryOwner) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (user.status == TenantUserStatus.ACTIVE) {
                      NexOutlinedButton("Tangguhkan", { onChangeUserStatus(user.id, TenantUserStatus.SUSPENDED) }, modifier = Modifier.weight(1f))
                    } else if (user.status == TenantUserStatus.SUSPENDED) {
                      NexPrimaryButton("Aktifkan", { onChangeUserStatus(user.id, TenantUserStatus.ACTIVE) }, modifier = Modifier.weight(1f))
                    }
                  }
                }
              }
            }
          }
        }

        "undangan" -> {
          item {
            NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
              Text("Token undangan disimpan sebagai hash di server backend, memiliki batas kedaluwarsa, dan tidak mengizinkan duplikasi email aktif.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
            }
          }
          items(state.invitations, key = { it.id }) { inv ->
            val style =
              when (inv.status) {
                InvitationStatus.PENDING -> NexBadgeStyle.Info
                InvitationStatus.ACCEPTED -> NexBadgeStyle.Success
                InvitationStatus.EXPIRED -> NexBadgeStyle.Warning
                InvitationStatus.REVOKED -> NexBadgeStyle.Error
              }
            NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_inv_${inv.id}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text(inv.fullName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge(inv.status.label, style)
                }
                Text("${inv.email} • ${inv.roleLabel} (${inv.branchName})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text("Batas: ${inv.expiresAtLabel} • Kirim ulang: ${inv.resendCount}x", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                if (canInvite && inv.status != InvitationStatus.REVOKED && inv.status != InvitationStatus.ACCEPTED) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexOutlinedButton("Kirim Ulang", { onResendInvite(inv.id) }, modifier = Modifier.weight(1f))
                    NexSecondaryButton("Cabut", { onRevokeInvite(inv.id) }, modifier = Modifier.weight(1f))
                  }
                }
              }
            }
          }
        }

        "roles" -> {
          item {
            NexCard(
              backgroundColor = if (canManageRoles) NexColors.InfoContainer else NexColors.WarningContainer,
              borderColor = if (canManageRoles) NexColors.InfoBorder else NexColors.WarningBorder,
              contentPadding = PaddingValues(12.dp),
            ) {
              Text(
                if (canManageRoles) {
                  "Mode Tenant Owner: Anti-eskalasi aktif — tidak dapat memberikan platform.super_admin atau izin melebihi milik aktor."
                } else {
                  "Mode Baca-Saja (Tenant Admin): Perubahan permission global memerlukan peran Tenant Owner (tenant.role.manage)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = NexColors.TextPrimary,
              )
            }
          }
          items(state.roles, key = { it.id }) { role ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_role_${role.code}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text(role.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge("${role.assignedUserCount} user", NexBadgeStyle.Neutral)
                }
                Text(role.description, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text("Scope: ${role.scopeSummary} • ${role.permissions.size} izin", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
              }
            }
          }
        }

        "keamanan" -> {
          val sec = state.securitySettings
          if (sec != null) {
            item {
              NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_security_policy_card"), contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  NexSectionHeader(title = "Kebijakan MFA & Sesi")
                  NexSwitch(
                    checked = sec.mfaRequiredForAdmins,
                    onCheckedChange = { onUpdateMfaPolicy(it, sec.mfaRequiredForAllUsers) },
                    label = "Wajib MFA untuk Admin & Owner",
                    subtitle = "Payroll, HR Manager, Finance, Tenant Admin/Owner",
                    enabled = canManageSecurity,
                  )
                  NexSwitch(
                    checked = sec.mfaRequiredForAllUsers,
                    onCheckedChange = { onUpdateMfaPolicy(sec.mfaRequiredForAdmins, it) },
                    label = "Wajib MFA untuk Semua Karyawan",
                    subtitle = "Disarankan untuk kepatuhan tingkat tinggi",
                    enabled = canManageSecurity,
                  )
                  Text("Timeout sesi: ${sec.sessionTimeoutMinutes} menit • Maks sesi: ${sec.maxConcurrentSessions} • Min password: ${sec.passwordMinLength} karakter", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                }
              }
            }
          }
          item { NexSectionHeader(title = "Sesi Aktif & Perangkat") }
          items(state.sessions, key = { it.id }) { sess ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_sess_${sess.id}"), contentPadding = PaddingValues(12.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text("${sess.userName} • ${sess.deviceLabel}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text("${sess.locationLabel} • ${sess.lastSeenLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
                when {
                  sess.isRevoked -> NexStatusBadge("Dicabut", NexBadgeStyle.Error)
                  sess.isCurrentSession -> NexStatusBadge("Saat ini", NexBadgeStyle.Success)
                  canManageSecurity -> NexOutlinedButton("Cabut", { onRevokeSession(sess.id) })
                  else -> NexStatusBadge("Aktif", NexBadgeStyle.Info)
                }
              }
            }
          }
          item { NexSectionHeader(title = "Peringatan Keamanan") }
          items(state.securityEvents, key = { it.id }) { ev ->
            NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(ev.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text(ev.detail, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text(ev.timestampLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
            }
          }
        }

        "governance" -> {
          item(key = "tenant_governance_panel") {
            TenantGovernancePanel(
              snapshot = state.governanceSnapshot,
              canManageRoles = canManageRoles,
              canManageUsers = canManageUsers,
              canManageSecurity = canManageSecurity,
              canManagePolicies = canManagePolicies,
              onDuplicateRole = onDuplicateGovernanceRole,
              onToggleAdminActive = onToggleGovernanceAdminActive,
              onDecidePrivileged = onDecidePrivilegedOperation,
              onPublishPolicy = onPublishEnterprisePolicy,
              onRevokeSupportGrant = onRevokeSupportAccessGrant,
            )
          }
        }
      }
    }
  }

  if (showInviteSheet) {
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var roleCode by remember { mutableStateOf("EMPLOYEE") }
    NexBottomSheet(onDismissRequest = { showInviteSheet = false }) {
      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Undang Pengguna Baru", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        NexTextField(fullName, { fullName = it }, "Nama Lengkap")
        NexTextField(email, { email = it }, "Email Kerja")
        NexTextField(roleCode, { roleCode = it }, "Kode Role (EMPLOYEE / SUPERVISOR / HR_ADMIN / FINANCE)")
        NexPrimaryButton(
          text = "Kirim Undangan (Preview)",
          onClick = {
            onInviteUser(fullName, email, roleCode.trim().uppercase(), state.branches.firstOrNull()?.id ?: "wp-jakarta-hq")
            showInviteSheet = false
          },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
  }
}
