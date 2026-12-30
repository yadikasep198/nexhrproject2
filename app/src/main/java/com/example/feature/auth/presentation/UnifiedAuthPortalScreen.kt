package com.example.feature.auth.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.auth.AuthenticationState
import com.example.core.auth.EmailDeliveryReadiness
import com.example.core.auth.MfaConfigStatus
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.model.NexRole

@Composable
fun UnifiedAuthPortalScreen(
  onBack: () -> Unit,
  onApplyAuthorizedRoleAndTenant: (tenantId: String, companyName: String, role: NexRole) -> Unit,
  modifier: Modifier = Modifier,
  authViewModel: UnifiedAuthViewModel = viewModel(),
  showSandboxHelpers: Boolean = true,
) {
  BackHandler(onBack = onBack)
  val uiState by authViewModel.uiState.collectAsStateWithLifecycle()

  var loginEmail by remember { mutableStateOf("budi.santoso@nexhr.id") }
  var loginPassword by remember { mutableStateOf("") }

  var regLegalName by remember { mutableStateOf("") }
  var regDisplayName by remember { mutableStateOf("") }
  var regEmail by remember { mutableStateOf("") }
  var regOwnerName by remember { mutableStateOf("") }
  var regPassword by remember { mutableStateOf("") }

  var inviteRecipientEmail by remember { mutableStateOf("") }
  var inviteFullName by remember { mutableStateOf("") }
  var inviteEmployeeId by remember { mutableStateOf("") }

  var acceptTokenInput by remember { mutableStateOf("") }
  var acceptEmailInput by remember { mutableStateOf("") }
  var acceptPasswordInput by remember { mutableStateOf("") }

  var recoveryEmail by remember { mutableStateOf("") }
  var recoveryToken by remember { mutableStateOf("") }
  var recoveryNewPassword by remember { mutableStateOf("") }

  var ownerActToken by remember { mutableStateOf("") }
  var ownerActEmail by remember { mutableStateOf("") }
  var ownerActName by remember { mutableStateOf("") }
  var ownerActPhone by remember { mutableStateOf("") }
  var ownerActPassword by remember { mutableStateOf("") }

  val tabs =
    listOf(
      NexTabItem("masuk", "Masuk & Sesi"),
      NexTabItem("daftar", "Daftar & Undangan"),
      NexTabItem("keamanan", "Keamanan & Audit"),
    )

  Column(
    modifier = modifier.fillMaxSize().background(NexColors.Background).testTag("unified_iam_portal"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("iam_portal_back")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column(modifier = Modifier.weight(1f)) {
        Text("Autentikasi & Akses Terpadu", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text(
          "Supabase Auth • Isolasi Multi-Tenant • Kontrol Akses Berbasis Peran",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }
    }

    NexTabRow(
      tabs = tabs,
      selectedTabId = uiState.selectedTab,
      onSelectTab = authViewModel::selectTab,
    )

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("iam_portal_list"),
      contentPadding = PaddingValues(start = NexSpacing.ScreenPadding, end = NexSpacing.ScreenPadding, top = 12.dp, bottom = 72.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        NexCard(
          modifier = Modifier.fillMaxWidth(),
          backgroundColor = if (uiState.isLiveSupabaseConfigured) NexColors.SuccessContainer else NexColors.WarningContainer,
          borderColor = if (uiState.isLiveSupabaseConfigured) NexColors.Success else NexColors.Warning,
        ) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Status Infrastruktur Auth Live", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(
              text = if (uiState.isLiveSupabaseConfigured) "Siap Live" else "Sandbox Lokal",
              style = if (uiState.isLiveSupabaseConfigured) NexBadgeStyle.Success else NexBadgeStyle.Warning,
            )
          }
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            uiState.goTrueContract.readiness.label,
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }

      item {
        val currentAuthState = uiState.authState
        val stateBadgeStyle =
          when (currentAuthState) {
            is AuthenticationState.Authenticated -> NexBadgeStyle.Success
            is AuthenticationState.Authenticating, AuthenticationState.Initializing -> NexBadgeStyle.Info
            is AuthenticationState.EmailVerificationRequired,
            is AuthenticationState.InvitationRequired,
            is AuthenticationState.TenantSelectionRequired,
            is AuthenticationState.SessionExpired,
            -> NexBadgeStyle.Warning
            is AuthenticationState.AccountSuspended,
            is AuthenticationState.MembershipRevoked,
            is AuthenticationState.AuthorizationFailed,
            is AuthenticationState.NetworkError,
            -> NexBadgeStyle.Error
            is AuthenticationState.Unauthenticated -> NexBadgeStyle.Neutral
          }
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("iam_auth_state_card"),
          backgroundColor = NexColors.Surface,
          borderColor = NexColors.Border,
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                "Status Sesi Autentikasi",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextMuted,
              )
              Text(
                currentAuthState.statusTitle,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = NexColors.TextPrimary,
              )
            }
            NexStatusBadge(
              text = currentAuthState::class.simpleName ?: "State",
              style = stateBadgeStyle,
            )
          }
          if (currentAuthState is AuthenticationState.NetworkError && currentAuthState.retryable) {
            Spacer(modifier = Modifier.height(8.dp))
            NexOutlinedButton(
              text = "Coba Lagi",
              onClick = { authViewModel.retryLastOperation() },
              modifier = Modifier.fillMaxWidth(),
              testTag = "iam_retry_network",
            )
          }
        }
      }

      if (uiState.statusBannerMessage != null) {
        item {
          NexCard(
            modifier = Modifier.fillMaxWidth().testTag("iam_status_banner"),
            backgroundColor = if (uiState.isErrorBanner) NexColors.ErrorContainer else NexColors.PrimaryContainer,
            borderColor = if (uiState.isErrorBanner) NexColors.Error else NexColors.Primary,
          ) {
            Text(
              uiState.statusBannerMessage.orEmpty(),
              style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
              color = if (uiState.isErrorBanner) NexColors.Error else NexColors.PrimaryDark,
            )
          }
        }
      }

      when (uiState.selectedTab) {
        "masuk" -> {
          val activeSession = uiState.activeSession
          if (activeSession == null) {
            item {
              NexCard(modifier = Modifier.fillMaxWidth()) {
                Text("Masuk dengan Email & Kata Sandi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                  value = loginEmail,
                  onValueChange = { loginEmail = it },
                  label = { Text("Email Terdaftar") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth().testTag("iam_login_email"),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                  value = loginPassword,
                  onValueChange = { loginPassword = it },
                  label = { Text("Kata Sandi") },
                  visualTransformation = PasswordVisualTransformation(),
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth().testTag("iam_login_password"),
                )
                Spacer(modifier = Modifier.height(10.dp))
                NexPrimaryButton(
                  text = "Masuk ke NexHR",
                  onClick = { authViewModel.signIn(loginEmail, loginPassword) },
                  modifier = Modifier.fillMaxWidth().testTag("iam_login_submit"),
                )
                if (showSandboxHelpers) {
                  Spacer(modifier = Modifier.height(8.dp))
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    NexOutlinedButton(
                      text = "Uji Multi-Tenant (Budi)",
                      onClick = {
                        loginEmail = "budi.santoso@nexhr.id"
                        loginPassword = UnifiedAuthViewModel.SANDBOX_TEST_PASSCODE_ALPHA
                      },
                      modifier = Modifier.weight(1f),
                      testTag = "iam_fill_multitenant_user",
                    )
                    NexOutlinedButton(
                      text = "Uji Web Super Admin",
                      onClick = {
                        loginEmail = "superadmin@nexhr-platform.id"
                        loginPassword = UnifiedAuthViewModel.SANDBOX_TEST_PASSCODE_ALPHA
                      },
                      modifier = Modifier.weight(1f),
                      testTag = "iam_fill_super_admin",
                    )
                  }
                }
              }
            }
          } else {
            item {
              NexCard(modifier = Modifier.fillMaxWidth().testTag("iam_active_session_card")) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(activeSession.fullName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                    Text("${activeSession.email} • ID: ${activeSession.authUserId}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                  }
                  NexStatusBadge(text = "Sesi Aktif", style = NexBadgeStyle.SolidSuccess)
                }
                Spacer(modifier = Modifier.height(8.dp))
                val m = activeSession.activeMembership
                Text(
                  "Perusahaan Aktif: ${m?.tenantName ?: "-"}",
                  style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                  color = NexColors.TextPrimary,
                )
                Text(
                  "Peran: ${m?.role?.displayName ?: "-"} • Cakupan: ${m?.scopeLevel?.label ?: "-"} • ${activeSession.permissions.size} izin aktif",
                  style = MaterialTheme.typography.bodySmall,
                  color = NexColors.TextSecondary,
                )
                Text(
                  "Employee Link: ${m?.linkedEmployeeId ?: "Non-Karyawan (Owner/Admin)"}",
                  style = MaterialTheme.typography.labelSmall,
                  color = NexColors.TextMuted,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                  NexOutlinedButton(
                    text = "Perbarui Sesi",
                    onClick = { authViewModel.refreshCurrentSession() },
                    modifier = Modifier.weight(1f),
                    testTag = "iam_refresh_session",
                  )
                  NexPrimaryButton(
                    text = "Terapkan ke Shell",
                    onClick = {
                      if (m != null && m.role != NexRole.PLATFORM_SUPER_ADMIN) {
                        onApplyAuthorizedRoleAndTenant(m.tenantId, m.tenantName, m.role)
                      }
                    },
                    modifier = Modifier.weight(1f).testTag("iam_apply_shell"),
                  )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                  NexOutlinedButton(
                    text = "Keluar Sesi Ini",
                    borderColor = NexColors.Error,
                    contentColor = NexColors.Error,
                    onClick = { authViewModel.logout(allDevices = false) },
                    modifier = Modifier.weight(1f),
                    testTag = "iam_logout_one",
                  )
                  NexOutlinedButton(
                    text = "Keluar Semua Perangkat",
                    borderColor = NexColors.Error,
                    contentColor = NexColors.Error,
                    onClick = { authViewModel.logout(allDevices = true) },
                    modifier = Modifier.weight(1f),
                    testTag = "iam_logout_all",
                  )
                }
              }
            }

            item {
              NexCard(modifier = Modifier.fillMaxWidth().testTag("iam_tenant_switcher_card")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  Icon(Icons.Outlined.SwapHoriz, contentDescription = null, tint = NexColors.Primary)
                  Column {
                    Text("Pemilih Tenant Multi-Perusahaan", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                    Text(
                      "Cache tenant lama dibersihkan otomatis saat beralih (${uiState.directory.tenantCacheClearCount}x dibersihkan).",
                      style = MaterialTheme.typography.labelSmall,
                      color = NexColors.TextMuted,
                    )
                  }
                }
                Spacer(modifier = Modifier.height(10.dp))
                activeSession.availableMemberships.forEach { membership ->
                  val isCurrent = membership.tenantId == activeSession.activeTenantId
                  Surface(
                    onClick = {
                      if (!isCurrent) {
                        authViewModel.switchTenant(membership.tenantId)
                      }
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isCurrent) NexColors.PrimaryContainer else NexColors.Surface,
                    border = BorderStroke(1.dp, if (isCurrent) NexColors.Primary else NexColors.Border),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("iam_switch_tenant_${membership.tenantId}"),
                  ) {
                    Row(
                      modifier = Modifier.fillMaxWidth().padding(12.dp),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Column(modifier = Modifier.weight(1f)) {
                        Text(membership.tenantName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                        Text("${membership.role.displayName} • ${membership.scopeLevel.label}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                      }
                      NexStatusBadge(
                        text = if (isCurrent) "Aktif" else "Pilih",
                        style = if (isCurrent) NexBadgeStyle.SolidSuccess else NexBadgeStyle.Neutral,
                      )
                    }
                  }
                }
              }
            }
          }
        }

        "daftar" -> {
          item {
            NexCard(modifier = Modifier.fillMaxWidth()) {
              Text("Registrasi Pemilik Perusahaan Baru", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              Text(
                "Peran TENANT_OWNER tidak dapat dipilih dari klien — diberikan hanya setelah provisioning server tepercaya (tanpa auto-profil karyawan).",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextMuted,
              )
              Spacer(modifier = Modifier.height(8.dp))
              OutlinedTextField(value = regLegalName, onValueChange = { regLegalName = it }, label = { Text("Nama Badan Hukum (PT/CV)") }, modifier = Modifier.fillMaxWidth().testTag("iam_reg_legal"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(value = regDisplayName, onValueChange = { regDisplayName = it }, label = { Text("Nama Tampilan Perusahaan") }, modifier = Modifier.fillMaxWidth().testTag("iam_reg_display"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(value = regOwnerName, onValueChange = { regOwnerName = it }, label = { Text("Nama Lengkap Pemilik") }, modifier = Modifier.fillMaxWidth().testTag("iam_reg_owner"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(value = regEmail, onValueChange = { regEmail = it }, label = { Text("Email Bisnis") }, modifier = Modifier.fillMaxWidth().testTag("iam_reg_email"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(
                value = regPassword,
                onValueChange = { regPassword = it },
                label = { Text("Kata Sandi (>=12 karakter, kompleks)") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().testTag("iam_reg_password"),
              )
              Spacer(modifier = Modifier.height(10.dp))
              NexPrimaryButton(
                text = "Daftarkan Perusahaan",
                onClick = { authViewModel.registerCompanyOwner(regLegalName, regDisplayName, regEmail, regOwnerName, regPassword) },
                modifier = Modifier.fillMaxWidth().testTag("iam_reg_submit"),
              )
              val pendingApp = uiState.lastPendingApplication
              if (pendingApp != null && pendingApp.provisionedTenantId == null) {
                Spacer(modifier = Modifier.height(8.dp))
                NexOutlinedButton(
                  text = "Verifikasi & Provisioning Tenant (${pendingApp.displayCompanyName})",
                  onClick = {
                    authViewModel.verifyAndProvisionPendingOwner(
                      pendingApp.applicationId,
                      "tenant-${pendingApp.applicationId.takeLast(6)}",
                    )
                  },
                  modifier = Modifier.fillMaxWidth(),
                  testTag = "iam_reg_provision",
                )
              }
            }
          }

          if (uiState.activeSession != null) {
            item {
              NexCard(modifier = Modifier.fillMaxWidth()) {
                Text("Buat Undangan Kriptografis (Admin/HR/Owner)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(value = inviteEmailInputOrEmpty(inviteRecipientEmail), onValueChange = { inviteRecipientEmail = it }, label = { Text("Email Karyawan / Admin") }, modifier = Modifier.fillMaxWidth().testTag("iam_invite_email"))
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(value = inviteFullName, onValueChange = { inviteFullName = it }, label = { Text("Nama Penerima") }, modifier = Modifier.fillMaxWidth().testTag("iam_invite_name"))
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(value = inviteEmployeeId, onValueChange = { inviteEmployeeId = it }, label = { Text("ID Karyawan (wajib untuk EMPLOYEE)") }, modifier = Modifier.fillMaxWidth().testTag("iam_invite_emp_id"))
                Spacer(modifier = Modifier.height(8.dp))
                NexPrimaryButton(
                  text = "Terbitkan Token Undangan Satu Kali Pakai",
                  onClick = {
                    authViewModel.issueSampleInvitationForActiveTenant(
                      email = inviteRecipientEmail,
                      fullName = inviteFullName,
                      role = NexRole.EMPLOYEE,
                      employeeId = inviteEmployeeId,
                    )
                  },
                  modifier = Modifier.fillMaxWidth().testTag("iam_invite_submit"),
                )
                uiState.latestInviteRawTokenForDemoPreview?.let { token ->
                  Spacer(modifier = Modifier.height(6.dp))
                  Text("Token uji sandbox siap ditempel ke form aktivasi.", style = MaterialTheme.typography.labelSmall, color = NexColors.Primary)
                  NexOutlinedButton(
                    text = "Salin ke Form Aktivasi",
                    onClick = {
                      acceptTokenInput = token
                      acceptEmailInput = inviteRecipientEmail
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "iam_copy_invite_token",
                  )
                }
              }
            }
          }

          item {
            NexCard(modifier = Modifier.fillMaxWidth()) {
              Text("Terima Undangan Perusahaan", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              Text("Mendukung akun baru maupun pengguna eksisting (multi-tenant tanpa duplikasi akun).", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              Spacer(modifier = Modifier.height(8.dp))
              OutlinedTextField(value = acceptTokenInput, onValueChange = { acceptTokenInput = it }, label = { Text("Token Undangan") }, modifier = Modifier.fillMaxWidth().testTag("iam_accept_token"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(value = acceptEmailInput, onValueChange = { acceptEmailInput = it }, label = { Text("Email Penerima Undangan") }, modifier = Modifier.fillMaxWidth().testTag("iam_accept_email"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(
                value = acceptPasswordInput,
                onValueChange = { acceptPasswordInput = it },
                label = { Text("Kata Sandi Baru (kosongkan jika sudah punya akun)") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().testTag("iam_accept_password"),
              )
              Spacer(modifier = Modifier.height(8.dp))
              NexPrimaryButton(
                text = "Aktivasi & Gabung Tenant",
                onClick = { authViewModel.acceptInvitationToken(acceptTokenInput, acceptEmailInput, acceptPasswordInput) },
                modifier = Modifier.fillMaxWidth().testTag("iam_accept_submit"),
              )
            }
          }

          item {
            NexCard(modifier = Modifier.fillMaxWidth().testTag("iam_owner_activate_card")) {
              Text("Aktivasi Akun Pemilik Perusahaan", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              Text(
                "Gunakan token satu kali pakai setelah perusahaan disetujui & diprovisioning oleh Platform Super Admin. Pemilik tidak dibuat sebagai karyawan otomatis.",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextMuted,
              )
              Spacer(modifier = Modifier.height(8.dp))
              OutlinedTextField(value = ownerActToken, onValueChange = { ownerActToken = it }, label = { Text("Token Aktivasi Pemilik") }, modifier = Modifier.fillMaxWidth().testTag("iam_owner_act_token"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(value = ownerActEmail, onValueChange = { ownerActEmail = it }, label = { Text("Email Pemilik Perusahaan") }, modifier = Modifier.fillMaxWidth().testTag("iam_owner_act_email"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(value = ownerActName, onValueChange = { ownerActName = it }, label = { Text("Nama Lengkap") }, modifier = Modifier.fillMaxWidth().testTag("iam_owner_act_name"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(value = ownerActPhone, onValueChange = { ownerActPhone = it }, label = { Text("Nomor Telepon") }, modifier = Modifier.fillMaxWidth().testTag("iam_owner_act_phone"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(
                value = ownerActPassword,
                onValueChange = { ownerActPassword = it },
                label = { Text("Kata Sandi Baru (>=12 karakter)") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().testTag("iam_owner_act_password"),
              )
              Spacer(modifier = Modifier.height(8.dp))
              NexPrimaryButton(
                text = "Aktifkan Pemilik Perusahaan",
                onClick = {
                  authViewModel.activateOwnerToken(ownerActToken, ownerActEmail, ownerActName, ownerActPhone, ownerActPassword)
                },
                modifier = Modifier.fillMaxWidth().testTag("iam_owner_act_submit"),
              )
            }
          }
        }

        "keamanan" -> {
          item {
            NexCard(
              modifier = Modifier.fillMaxWidth().testTag("iam_web_only_notice"),
              backgroundColor = NexColors.SurfaceVariant,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.Error)
                Text("Batas Keamanan Web-Only: Platform Super Admin", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              }
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                "Aplikasi Android ini hanya melayani pengguna perusahaan (Tenant Owner, Admin, HR, Payroll, Manager, Supervisor, Employee). Login Platform Super Admin ditolak otomatis pada surface Android.",
                style = MaterialTheme.typography.bodySmall,
                color = NexColors.TextSecondary,
              )
            }
          }

          item {
            NexCard(modifier = Modifier.fillMaxWidth()) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Security, contentDescription = null, tint = NexColors.Primary)
                Text("Lupa & Pemulihan Kata Sandi (Anti-Enumerasi)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              }
              Spacer(modifier = Modifier.height(8.dp))
              OutlinedTextField(value = recoveryEmail, onValueChange = { recoveryEmail = it }, label = { Text("Email Akun") }, modifier = Modifier.fillMaxWidth().testTag("iam_recovery_email"))
              Spacer(modifier = Modifier.height(6.dp))
              NexOutlinedButton(
                text = "Minta Tautan Pemulihan",
                onClick = { authViewModel.requestRecovery(recoveryEmail) },
                modifier = Modifier.fillMaxWidth().testTag("iam_recovery_request"),
              )
              Spacer(modifier = Modifier.height(8.dp))
              OutlinedTextField(value = recoveryToken, onValueChange = { recoveryToken = it }, label = { Text("Token Pemulihan Satu Kali Pakai") }, modifier = Modifier.fillMaxWidth().testTag("iam_recovery_token"))
              Spacer(modifier = Modifier.height(6.dp))
              OutlinedTextField(
                value = recoveryNewPassword,
                onValueChange = { recoveryNewPassword = it },
                label = { Text("Kata Sandi Baru (>=12 karakter)") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().testTag("iam_recovery_new_password"),
              )
              Spacer(modifier = Modifier.height(8.dp))
              NexPrimaryButton(
                text = "Atur Ulang & Cabut Semua Sesi",
                onClick = { authViewModel.completeRecovery(recoveryToken, recoveryNewPassword) },
                modifier = Modifier.fillMaxWidth().testTag("iam_recovery_complete"),
              )
            }
          }

          item {
            NexCard(modifier = Modifier.fillMaxWidth()) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = NexColors.Primary)
                Text("Status MFA & Kesiapan Email Autentikasi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              }
              Spacer(modifier = Modifier.height(6.dp))
              Text(
                "Status TOTP MFA: ${MfaConfigStatus.NOT_CONFIGURED.label}",
                style = MaterialTheme.typography.bodySmall,
                color = NexColors.TextSecondary,
              )
              Spacer(modifier = Modifier.height(6.dp))
              NexOutlinedButton(
                text = "Cek Kesiapan Aktivasi TOTP",
                onClick = { authViewModel.attemptTotpEnrollment() },
                modifier = Modifier.fillMaxWidth().testTag("iam_mfa_check"),
              )
              Spacer(modifier = Modifier.height(10.dp))
              uiState.emailTemplates.forEach { tpl ->
                Row(
                  modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(tpl.template.title, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge(
                    text = if (tpl.readiness == EmailDeliveryReadiness.NOT_READY) "NOT READY" else "Ready",
                    style = if (tpl.readiness == EmailDeliveryReadiness.NOT_READY) NexBadgeStyle.Warning else NexBadgeStyle.Success,
                  )
                }
              }
            }
          }

          item {
            Text("Log Audit Keamanan Autentikasi (${uiState.directory.auditEvents.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          }

          items(uiState.directory.auditEvents.take(12), key = { it.id }) { event ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(event.eventType.name, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                NexStatusBadge(
                  text = event.outcome,
                  style = if (event.outcome == "SUCCESS") NexBadgeStyle.Success else NexBadgeStyle.Error,
                )
              }
              Spacer(modifier = Modifier.height(3.dp))
              Text(event.summary, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            }
          }
        }
      }
    }
  }
}

private fun inviteEmailInputOrEmpty(value: String): String = value
