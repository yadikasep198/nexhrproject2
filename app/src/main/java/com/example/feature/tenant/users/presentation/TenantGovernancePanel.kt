package com.example.feature.tenant.users.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.overlay.NexConfirmationDialog
import com.example.feature.tenant.governance.domain.EnterpriseGovernanceSnapshot
import com.example.feature.tenant.governance.domain.GovernancePolicyStatus
import com.example.feature.tenant.governance.domain.PrivilegedRequestStatus

/**
 * Tenant Owner / Admin Enterprise Governance Panel (Phase 10E).
 * Scoped strictly to a single tenant. Zero Platform Super Admin controls exposed on Android.
 * Integrates maker-checker privileged operation approvals with Universal Workflow Engine IDs,
 * role/permission history, versioned policies, security policy baseline, and revocable support grants.
 */
@Composable
fun TenantGovernancePanel(
  snapshot: EnterpriseGovernanceSnapshot?,
  canManageRoles: Boolean,
  canManageUsers: Boolean,
  canManageSecurity: Boolean,
  canManagePolicies: Boolean,
  onDuplicateRole: (String, String, String, String) -> Unit,
  onToggleAdminActive: (String, Boolean, String) -> Unit,
  onDecidePrivileged: (String, Boolean, Int, String) -> Unit,
  onPublishPolicy: (String, Int) -> Unit,
  onRevokeSupportGrant: (String, String) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (snapshot == null) {
    NexCard(
      backgroundColor = NexColors.InfoContainer,
      borderColor = NexColors.InfoBorder,
      contentPadding = PaddingValues(14.dp),
      modifier = modifier.fillMaxWidth().testTag("gov_empty_card"),
    ) {
      Text(
        "Data tata kelola enterprise belum dimuat atau peran ini tidak memiliki izin akses (tenant.role.view / tenant.security.view).",
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextPrimary,
      )
    }
    return
  }

  var confirmRevokeGrantId by remember { mutableStateOf<String?>(null) }
  var confirmDeactivateMemId by remember { mutableStateOf<String?>(null) }
  var pendingPrivApprove by remember { mutableStateOf<Pair<String, Int>?>(null) }
  var newRoleCode by remember { mutableStateOf("") }
  var newRoleName by remember { mutableStateOf("") }
  var actionReason by remember { mutableStateOf("Tinjauan tata kelola rutin") }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // 1. Privileged Operations (Dual Approval linked to Universal Workflow Engine 09D)
    NexSectionHeader(title = "Persetujuan Operasi Berisiko Tinggi")
    NexCard(
      backgroundColor = NexColors.InfoContainer,
      borderColor = NexColors.InfoBorder,
      contentPadding = PaddingValues(12.dp),
      modifier = Modifier.fillMaxWidth().testTag("gov_workflow_note_card"),
    ) {
      Text(
        "${snapshot.workflowIntegrationNote} Self-approval ditolak server-side.",
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextPrimary,
      )
    }
    snapshot.privilegedRequests.forEach { req ->
      val badgeStyle =
        when (req.status) {
          PrivilegedRequestStatus.APPROVED -> NexBadgeStyle.Success
          PrivilegedRequestStatus.PENDING -> NexBadgeStyle.Warning
          PrivilegedRequestStatus.REJECTED,
          PrivilegedRequestStatus.EXPIRED -> NexBadgeStyle.Error
          PrivilegedRequestStatus.CANCELED -> NexBadgeStyle.Neutral
        }
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("gov_priv_${req.id}"),
        contentPadding = PaddingValues(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              req.operationType.label,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
              modifier = Modifier.weight(1f),
            )
            NexStatusBadge(req.status.label, badgeStyle)
          }
          Text(
            "Pemohon: ${req.requestedByName} • Workflow: ${req.workflowInstanceId} • Persetujuan ${req.approvalsReceived.size}/${req.requiredApprovals} (${req.approvalMode.label})",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextSecondary,
          )
          Text(req.justification, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          if (canManageSecurity && req.status == PrivilegedRequestStatus.PENDING) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              NexPrimaryButton(
                text = "Setujui",
                onClick = { pendingPrivApprove = req.id to req.revisionNumber },
                modifier = Modifier.weight(1f),
                testTag = "gov_approve_${req.id}",
              )
              NexOutlinedButton(
                text = "Tolak",
                onClick = { onDecidePrivileged(req.id, false, req.revisionNumber, "Ditolak melalui tinjauan tata kelola") },
                modifier = Modifier.weight(1f),
                testTag = "gov_reject_${req.id}",
              )
            }
          }
        }
      }
    }

    // 2. Role Lifecycle & Custom Role Duplication
    NexSectionHeader(title = "Governance Role & Delegasi")
    snapshot.roles.forEach { role ->
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("gov_role_${role.code}"),
        contentPadding = PaddingValues(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              role.name,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
              modifier = Modifier.weight(1f),
            )
            NexStatusBadge(
              if (role.isSystem) "Sistem (Dilindungi)" else "Kustom",
              if (role.isSystem) NexBadgeStyle.Info else NexBadgeStyle.Neutral,
            )
          }
          Text(
            "${role.code} • Scope: ${role.scopeLevel.label} • ${role.permissions.size} izin • v${role.revisionNumber}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }
    if (canManageRoles) {
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("gov_create_role_card"),
        contentPadding = PaddingValues(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "Duplikasi Role Kustom (Least-Privilege)",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          NexTextField(newRoleCode, { newRoleCode = it }, "Kode Role (mis. OPS_AUDITOR)")
          NexTextField(newRoleName, { newRoleName = it }, "Nama Role")
          NexTextField(actionReason, { actionReason = it }, "Alasan (min 8 karakter)")
          NexSecondaryButton(
            text = "Buat dari Auditor Cabang",
            onClick = {
              if (newRoleCode.isNotBlank() && newRoleName.isNotBlank()) {
                onDuplicateRole(newRoleCode, newRoleName, "BRANCH_COMPLIANCE_VIEWER", actionReason)
                newRoleCode = ""
                newRoleName = ""
              }
            },
            modifier = Modifier.fillMaxWidth(),
            testTag = "gov_duplicate_role_btn",
          )
        }
      }
    }

    // 3. Admin Accounts (including Non-Employee Admins & Last-Owner Guard)
    NexSectionHeader(title = "Akun Admin & Epoch Izin")
    snapshot.adminAccounts.forEach { acc ->
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("gov_admin_${acc.membershipId}"),
        contentPadding = PaddingValues(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              acc.fullName,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
              modifier = Modifier.weight(1f),
            )
            NexStatusBadge(
              acc.statusLabel,
              if (acc.isActive) NexBadgeStyle.Success else NexBadgeStyle.Error,
            )
          }
          Text(
            "${acc.email} • ${acc.roleCode} • ${acc.scopeRefLabel} • Epoch v${acc.permissionEpoch}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextSecondary,
          )
          if (canManageUsers && acc.roleCode != "TENANT_OWNER" && acc.isActive) {
            NexOutlinedButton(
              text = "Nonaktifkan Akses (Riwayat Utuh)",
              onClick = { confirmDeactivateMemId = acc.membershipId },
              modifier = Modifier.fillMaxWidth(),
              testTag = "gov_deactivate_${acc.membershipId}",
            )
          }
        }
      }
    }

    // 4. Security Policy Snapshot
    val sec = snapshot.securityPolicy
    NexSectionHeader(title = "Kebijakan Keamanan Tenant (v${sec.versionNumber})")
    NexCard(
      modifier = Modifier.fillMaxWidth().testTag("gov_security_policy_card"),
      contentPadding = PaddingValues(12.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          "Password min ${sec.passwordMinLength} karakter • MFA Admin: ${if (sec.mfaRequiredForAdmins) "Wajib" else "Opsional"} • Timeout: ${sec.sessionTimeoutMinutes} mnt",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextPrimary,
        )
        Text(
          "Maks sesi: ${sec.maxConcurrentSessions} • Lockout setelah ${sec.maxFailedLoginAttempts}x gagal (${sec.lockoutDurationMinutes} mnt)",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        Text(sec.authBackendStatusNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    // 5. Organization-Wide Versioned Policies
    NexSectionHeader(title = "Tata Kelola Kebijakan Berversi")
    snapshot.policyVersions.forEach { pol ->
      val pStyle =
        when (pol.status) {
          GovernancePolicyStatus.PUBLISHED -> NexBadgeStyle.Success
          GovernancePolicyStatus.DRAFT -> NexBadgeStyle.Warning
          else -> NexBadgeStyle.Neutral
        }
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("gov_policy_${pol.id}"),
        contentPadding = PaddingValues(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              "${pol.title} (v${pol.versionNumber})",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
              modifier = Modifier.weight(1f),
            )
            NexStatusBadge(pol.status.label, pStyle)
          }
          Text(
            "${pol.category.label} • Scope: ${pol.scopeLevel.label} • Efektif ${pol.effectiveFrom}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextSecondary,
          )
          Text(pol.summary, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          if (canManagePolicies && pol.status == GovernancePolicyStatus.DRAFT) {
            NexPrimaryButton(
              text = "Publikasikan Versi",
              onClick = { onPublishPolicy(pol.id, pol.revisionNumber) },
              modifier = Modifier.fillMaxWidth(),
              testTag = "gov_publish_${pol.id}",
            )
          }
        }
      }
    }

    // 6. Controlled Support Access Grants (Time-Limited & Immediately Revocable)
    NexSectionHeader(title = "Akses Dukungan Terkendali (Time-Limited)")
    snapshot.supportGrants.forEach { grant ->
      val active = grant.isCurrentlyActive()
      NexCard(
        backgroundColor = if (active) NexColors.WarningContainer else NexColors.Surface,
        borderColor = if (active) NexColors.WarningBorder else NexColors.Border,
        modifier = Modifier.fillMaxWidth().testTag("gov_support_${grant.id}"),
        contentPadding = PaddingValues(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              "${grant.ticketReference} • ${grant.platformAdminLabel}",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
              modifier = Modifier.weight(1f),
            )
            NexStatusBadge(if (active) "Aktif Sementara" else "Dicabut", if (active) NexBadgeStyle.Warning else NexBadgeStyle.Neutral)
          }
          Text(grant.scopeSummary, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          Text(
            "${grant.reason} • ${grant.revokedAtLabel ?: grant.expiresAtLabel}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextSecondary,
          )
          if (canManageSecurity && active) {
            NexOutlinedButton(
              text = "Cabut Akses Dukungan Segera",
              onClick = { confirmRevokeGrantId = grant.id },
              modifier = Modifier.fillMaxWidth(),
              testTag = "gov_revoke_support_${grant.id}",
            )
          }
        }
      }
    }
  }

  pendingPrivApprove?.let { (reqId, rev) ->
    NexConfirmationDialog(
      title = "Konfirmasi Persetujuan Operasi Berisiko",
      message = "Keputusan akan dicatat di audit trail immutable dan diperiksa aturan maker-checker (anti self-approval).",
      confirmText = "Setujui",
      isDestructive = false,
      onConfirm = {
        onDecidePrivileged(reqId, true, rev, "Disetujui melalui verifikasi dua mata")
        pendingPrivApprove = null
      },
      onDismiss = { pendingPrivApprove = null },
    )
  }

  confirmDeactivateMemId?.let { memId ->
    NexConfirmationDialog(
      title = "Nonaktifkan Keanggotaan Admin?",
      message = "Akses langsung dicabut (permission epoch dinaikkan). Riwayat karyawan dan payroll TIDAK akan dihapus.",
      confirmText = "Nonaktifkan",
      isDestructive = true,
      onConfirm = {
        onToggleAdminActive(memId, false, "Penonaktifan administratif terkontrol oleh Tenant Owner")
        confirmDeactivateMemId = null
      },
      onDismiss = { confirmDeactivateMemId = null },
    )
  }

  confirmRevokeGrantId?.let { grantId ->
    NexConfirmationDialog(
      title = "Cabut Akses Dukungan?",
      message = "Izin dukungan sementara untuk tiket ini akan langsung berakhir dan dicatat pada audit log.",
      confirmText = "Cabut Sekarang",
      isDestructive = true,
      onConfirm = {
        onRevokeSupportGrant(grantId, "Pencabutan segera oleh Tenant Owner")
        confirmRevokeGrantId = null
      },
      onDismiss = { confirmRevokeGrantId = null },
    )
  }
}
