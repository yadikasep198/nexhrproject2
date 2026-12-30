package com.example.feature.tenant.governance.data

import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.governance.domain.AccessScopeDimension
import com.example.feature.tenant.governance.domain.AdminAccountGovernance
import com.example.feature.tenant.governance.domain.ApprovalMode
import com.example.feature.tenant.governance.domain.EnterpriseGovernanceSnapshot
import com.example.feature.tenant.governance.domain.EnterprisePolicyVersion
import com.example.feature.tenant.governance.domain.GovernancePolicyCategory
import com.example.feature.tenant.governance.domain.GovernancePolicyStatus
import com.example.feature.tenant.governance.domain.GovernanceRepository
import com.example.feature.tenant.governance.domain.GovernanceRules
import com.example.feature.tenant.governance.domain.GovernedRole
import com.example.feature.tenant.governance.domain.PrivilegedOperationRequest
import com.example.feature.tenant.governance.domain.PrivilegedOperationType
import com.example.feature.tenant.governance.domain.PrivilegedRequestStatus
import com.example.feature.tenant.governance.domain.RolePermissionHistoryEntry
import com.example.feature.tenant.governance.domain.SecurityPolicyConfig
import com.example.feature.tenant.governance.domain.SupportAccessGrantRecord
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe, tenant-isolated Enterprise Administration & Governance repository (Phase 10E).
 * Reuses existing Universal Workflow instance IDs, protects built-in system roles,
 * prevents self-approval & privilege escalation, preserves non-employee admin support
 * and historical employee/payroll records, and enforces instant permission epoch bumps.
 */
class PreviewGovernanceRepository(
  private val primaryTenantId: String = DEFAULT_PRIMARY_TENANT_ID,
) : GovernanceRepository {
  private val mutex = Mutex()
  private val idSeq = AtomicInteger(800)

  private val rolesByTenant = mutableMapOf<String, MutableList<GovernedRole>>()
  private val roleHistoryByTenant = mutableMapOf<String, MutableList<RolePermissionHistoryEntry>>()
  private val adminsByTenant = mutableMapOf<String, MutableList<AdminAccountGovernance>>()
  private val securityPolicyByTenant = mutableMapOf<String, SecurityPolicyConfig>()
  private val policiesByTenant = mutableMapOf<String, MutableList<EnterprisePolicyVersion>>()
  private val privOpsByTenant = mutableMapOf<String, MutableList<PrivilegedOperationRequest>>()
  private val supportGrantsByTenant = mutableMapOf<String, MutableList<SupportAccessGrantRecord>>()

  init {
    seedPrimaryTenant()
    seedForeignTenant()
  }

  private fun seedPrimaryTenant() {
    val now = System.currentTimeMillis() / 1000L
    rolesByTenant[primaryTenantId] =
      mutableListOf(
        GovernedRole(
          id = "role-owner-sys",
          tenantId = primaryTenantId,
          code = "TENANT_OWNER",
          name = "Tenant Owner",
          description = "Pemilik tunggal dengan otoritas penuh dalam satu tenant (non-Super Admin).",
          isSystem = true,
          scopeLevel = AccessScopeDimension.TENANT,
          permissions = TenantPermissions.defaultTenantOwnerPermissions,
          assignedUserCount = 1,
        ),
        GovernedRole(
          id = "role-admin-sys",
          tenantId = primaryTenantId,
          code = "TENANT_ADMIN",
          name = "Tenant Admin",
          description = "Administrator operasional terbatas tanpa akses billing & transfer kepemilikan.",
          isSystem = true,
          scopeLevel = AccessScopeDimension.TENANT,
          permissions = TenantPermissions.defaultTenantAdminPermissions,
          assignedUserCount = 2,
        ),
        GovernedRole(
          id = "role-branch-auditor",
          tenantId = primaryTenantId,
          code = "BRANCH_COMPLIANCE_VIEWER",
          name = "Auditor Kepatuhan Cabang",
          description = "Role kustom baca-saja untuk meninjau kebijakan & jejak audit tingkat cabang.",
          isSystem = false,
          parentRoleCode = "TENANT_ADMIN",
          scopeLevel = AccessScopeDimension.BRANCH,
          permissions = setOf(TenantPermissions.DASHBOARD_VIEW, TenantPermissions.POLICY_VIEW, TenantPermissions.AUDIT_VIEW),
          assignedUserCount = 1,
        ),
      )

    roleHistoryByTenant[primaryTenantId] =
      mutableListOf(
        RolePermissionHistoryEntry(
          id = "rph-001",
          tenantId = primaryTenantId,
          roleCode = "BRANCH_COMPLIANCE_VIEWER",
          action = "ROLE_CREATED",
          permissionCode = null,
          actorUserId = "usr-owner-01",
          reason = "Pembuatan role kustom auditor cabang (least-privilege)",
          correlationId = "corr-gov-001",
          timestampLabel = "2026-12-20 11:00 WIB",
        )
      )

    adminsByTenant[primaryTenantId] =
      mutableListOf(
        AdminAccountGovernance(
          membershipId = "mem-owner-01",
          userId = "usr-owner-01",
          tenantId = primaryTenantId,
          fullName = "Rendra Kusuma",
          email = "rendra.owner@nexhr-demo.local",
          roleCode = "TENANT_OWNER",
          scopeDimension = AccessScopeDimension.TENANT,
          scopeRefLabel = "Seluruh Perusahaan",
          isEmployeeLinked = true,
          isActive = true,
          statusLabel = "Aktif",
          permissionEpoch = 1,
        ),
        AdminAccountGovernance(
          membershipId = "mem-admin-01",
          userId = "usr-admin-01",
          tenantId = primaryTenantId,
          fullName = "Nadia Larasati",
          email = "nadia.admin@nexhr-demo.local",
          roleCode = "TENANT_ADMIN",
          scopeDimension = AccessScopeDimension.TENANT,
          scopeRefLabel = "Seluruh Perusahaan",
          isEmployeeLinked = true,
          isActive = true,
          statusLabel = "Aktif",
          permissionEpoch = 2,
        ),
        AdminAccountGovernance(
          membershipId = "mem-ext-auditor-01",
          userId = "usr-ext-auditor",
          tenantId = primaryTenantId,
          fullName = "Bagas Pratama (Eksternal)",
          email = "auditor@konsultan-demo.local",
          roleCode = "BRANCH_COMPLIANCE_VIEWER",
          scopeDimension = AccessScopeDimension.BRANCH,
          scopeRefLabel = "Cabang Jakarta HQ",
          isEmployeeLinked = false, // Non-employee administrator supported!
          isActive = true,
          statusLabel = "Aktif (Non-Karyawan)",
          permissionEpoch = 1,
        ),
      )

    securityPolicyByTenant[primaryTenantId] =
      SecurityPolicyConfig(
        tenantId = primaryTenantId,
        versionNumber = 1,
        passwordMinLength = 12,
        requirePasswordComplexity = true,
        mfaRequiredForAdmins = true,
        mfaRequiredForAllUsers = false,
        sessionTimeoutMinutes = 60,
        maxConcurrentSessions = 3,
        maxFailedLoginAttempts = 5,
        lockoutDurationMinutes = 30,
        requireReauthForSensitiveOps = true,
        isPublished = true,
        revisionNumber = 1,
        effectiveFrom = "2026-01-01",
      )

    policiesByTenant[primaryTenantId] =
      mutableListOf(
        EnterprisePolicyVersion(
          id = "pol-att-t1",
          tenantId = primaryTenantId,
          category = GovernancePolicyCategory.ATTENDANCE,
          policyKey = "grace_late_minutes",
          versionNumber = 1,
          scopeLevel = AccessScopeDimension.TENANT,
          scopeRefId = null,
          title = "Toleransi Keterlambatan Standar",
          summary = "Toleransi 10 menit berlaku di seluruh cabang kecuali override lokal.",
          status = GovernancePolicyStatus.PUBLISHED,
          revisionNumber = 1,
          effectiveFrom = "2026-01-01",
          authoredByUserId = "usr-owner-01",
          changeReason = "Baseline kebijakan perusahaan 2026",
        ),
        EnterprisePolicyVersion(
          id = "pol-att-b1",
          tenantId = primaryTenantId,
          category = GovernancePolicyCategory.ATTENDANCE,
          policyKey = "grace_late_minutes",
          versionNumber = 1,
          scopeLevel = AccessScopeDimension.BRANCH,
          scopeRefId = "wp-jakarta-hq",
          title = "Toleransi Keterlambatan Jakarta HQ",
          summary = "Override cabang Jakarta HQ: 15 menit karena kepadatan lalu lintas.",
          status = GovernancePolicyStatus.PUBLISHED,
          revisionNumber = 1,
          effectiveFrom = "2026-02-01",
          authoredByUserId = "usr-admin-01",
          changeReason = "Penyesuaian operasional cabang HQ",
        ),
        EnterprisePolicyVersion(
          id = "pol-pay-d1",
          tenantId = primaryTenantId,
          category = GovernancePolicyCategory.PAYROLL,
          policyKey = "cut_off_day",
          versionNumber = 2,
          scopeLevel = AccessScopeDimension.TENANT,
          scopeRefId = null,
          title = "Draft Perubahan Cut-Off Payroll 2027",
          summary = "Usulan perubahan tanggal cut-off dari 25 ke 20 (tidak mengubah payroll historis).",
          status = GovernancePolicyStatus.DRAFT,
          revisionNumber = 1,
          effectiveFrom = "2027-01-01",
          authoredByUserId = "usr-admin-01",
          changeReason = "Menyesuaikan jadwal audit keuangan bulanan",
        ),
      )

    privOpsByTenant[primaryTenantId] =
      mutableListOf(
        PrivilegedOperationRequest(
          id = "priv-001",
          tenantId = primaryTenantId,
          workflowInstanceId = "wf-inst-payroll-202612",
          operationType = PrivilegedOperationType.EMPLOYEE_BULK_EXPORT,
          targetResourceType = "employees",
          targetResourceId = "export-q4-2026",
          requestedByUserId = "usr-admin-01",
          requestedByName = "Nadia Larasati",
          justification = "Ekspor daftar karyawan non-gaji untuk audit tahunan eksternal",
          requiredApprovals = 2,
          approvalMode = ApprovalMode.SEQUENTIAL,
          approvalsReceived = listOf("usr-hr-lead-01"),
          status = PrivilegedRequestStatus.PENDING,
          revisionNumber = 2,
          correlationId = "corr-priv-001",
          expiresAtEpochSec = now + 86400L * 2,
          expiresAtLabel = "Berlaku 48 jam",
        ),
        PrivilegedOperationRequest(
          id = "priv-002",
          tenantId = primaryTenantId,
          workflowInstanceId = "wf-inst-sec-002",
          operationType = PrivilegedOperationType.SECURITY_POLICY_CHANGE,
          targetResourceType = "tenant_security_policies",
          targetResourceId = "v2",
          requestedByUserId = "usr-owner-01",
          requestedByName = "Rendra Kusuma",
          justification = "Uji anti self-approval: owner sendiri tidak dapat menyetujui permintaannya",
          requiredApprovals = 2,
          approvalMode = ApprovalMode.PARALLEL,
          approvalsReceived = emptyList(),
          status = PrivilegedRequestStatus.PENDING,
          revisionNumber = 1,
          correlationId = "corr-priv-002",
          expiresAtEpochSec = now + 86400L,
          expiresAtLabel = "Berlaku 24 jam",
        ),
      )

    supportGrantsByTenant[primaryTenantId] =
      mutableListOf(
        SupportAccessGrantRecord(
          id = "sup-grant-001",
          tenantId = primaryTenantId,
          platformAdminLabel = "NexHR L2 Support (Terbatas)",
          approvedByOwnerUserId = "usr-owner-01",
          ticketReference = "SUP-2026-114",
          scopeSummary = "Baca-saja log integrasi absensi (tanpa akses gaji)",
          reason = "Investigasi webhook perangkat absensi cabang Bandung",
          expiresAtEpochSec = now + 3600L * 4,
          expiresAtLabel = "Kedaluwarsa dalam 4 jam",
        )
      )
  }

  private fun seedForeignTenant() {
    rolesByTenant[FOREIGN_TENANT_ID] =
      mutableListOf(
        GovernedRole(
          id = "role-foreign-owner",
          tenantId = FOREIGN_TENANT_ID,
          code = "TENANT_OWNER",
          name = "Foreign Owner",
          description = "Terisolasi",
          isSystem = true,
          permissions = TenantPermissions.defaultTenantOwnerPermissions,
          assignedUserCount = 1,
        )
      )
  }

  private fun appendHistory(
    tenantId: String,
    roleCode: String,
    action: String,
    permissionCode: String?,
    actorId: String,
    reason: String,
  ) {
    roleHistoryByTenant.getOrPut(tenantId) { mutableListOf() }.add(
      0,
      RolePermissionHistoryEntry(
        id = "rph-${idSeq.incrementAndGet()}",
        tenantId = tenantId,
        roleCode = roleCode,
        action = action,
        permissionCode = permissionCode,
        actorUserId = actorId,
        reason = reason.trim(),
        correlationId = "corr-${idSeq.get()}",
        timestampLabel = "2026-12-28 10:00 WIB",
      ),
    )
  }

  override suspend fun loadSnapshot(context: TenantContext): Result<EnterpriseGovernanceSnapshot> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.ROLE_VIEW) &&
        !context.hasPermission(TenantPermissions.SECURITY_VIEW)
      ) {
        return@withLock Result.failure(SecurityException("Tidak memiliki izin melihat tata kelola tenant."))
      }
      Result.success(
        EnterpriseGovernanceSnapshot(
          tenantId = context.tenantId,
          roles = rolesByTenant[context.tenantId].orEmpty().toList(),
          roleHistory = roleHistoryByTenant[context.tenantId].orEmpty().toList(),
          adminAccounts = adminsByTenant[context.tenantId].orEmpty().toList(),
          securityPolicy = securityPolicyByTenant[context.tenantId]
            ?: return@withLock Result.failure(NoSuchElementException("Kebijakan keamanan tenant belum tersedia.")),
          policyVersions = policiesByTenant[context.tenantId].orEmpty().toList(),
          privilegedRequests = privOpsByTenant[context.tenantId].orEmpty().toList(),
          supportGrants = supportGrantsByTenant[context.tenantId].orEmpty().toList(),
        )
      )
    }

  override suspend fun createOrDuplicateCustomRole(
    context: TenantContext,
    code: String,
    name: String,
    description: String,
    permissions: Set<String>,
    duplicatedFromCode: String?,
    reason: String,
  ): Result<GovernedRole> =
    mutex.withLock {
      val normalized = code.trim().uppercase()
      if (normalized.length < 3) {
        return@withLock Result.failure(IllegalArgumentException("Kode role minimal 3 karakter."))
      }
      if (reason.trim().length < 8) {
        return@withLock Result.failure(IllegalArgumentException("Alasan perubahan minimal 8 karakter."))
      }
      GovernanceRules.validateRolePermissionAssignmentSafe(context, normalized, permissions)
        .onFailure { return@withLock Result.failure(it) }
      val list = rolesByTenant.getOrPut(context.tenantId) { mutableListOf() }
      if (list.any { it.code == normalized }) {
        return@withLock Result.failure(IllegalStateException("Kode role '$normalized' sudah ada di tenant ini."))
      }
      val role =
        GovernedRole(
          id = "role-custom-${idSeq.incrementAndGet()}",
          tenantId = context.tenantId,
          code = normalized,
          name = name.trim(),
          description = description.trim(),
          isSystem = false,
          parentRoleCode = duplicatedFromCode,
          scopeLevel = AccessScopeDimension.BRANCH,
          permissions = permissions,
        )
      list.add(role)
      appendHistory(
        context.tenantId,
        normalized,
        if (duplicatedFromCode != null) "ROLE_DUPLICATED" else "ROLE_CREATED",
        null,
        context.actorUserId,
        reason,
      )
      Result.success(role)
    }

  override suspend fun updateRolePermissions(
    context: TenantContext,
    roleId: String,
    newPermissions: Set<String>,
    reason: String,
  ): Result<GovernedRole> =
    mutex.withLock {
      val list = rolesByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Role tidak ditemukan."))
      val idx = list.indexOfFirst { it.id == roleId }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Role tidak ditemukan pada tenant ini."))
      val existing = list[idx]
      GovernanceRules.validateRoleModification(context, existing, existing.code, newPermissions)
        .onFailure { return@withLock Result.failure(it) }
      if (reason.trim().length < 8) {
        return@withLock Result.failure(IllegalArgumentException("Alasan perubahan permission minimal 8 karakter."))
      }
      val updated = existing.copy(permissions = newPermissions, revisionNumber = existing.revisionNumber + 1)
      list[idx] = updated
      // Bump permission_epoch for all affected memberships to invalidate stale client permissions!
      adminsByTenant[context.tenantId]?.replaceAll { acc ->
        if (acc.roleCode == existing.code) acc.copy(permissionEpoch = acc.permissionEpoch + 1) else acc
      }
      (newPermissions - existing.permissions).forEach {
        appendHistory(context.tenantId, existing.code, "PERMISSION_GRANTED", it, context.actorUserId, reason)
      }
      (existing.permissions - newPermissions).forEach {
        appendHistory(context.tenantId, existing.code, "PERMISSION_REVOKED", it, context.actorUserId, reason)
      }
      Result.success(updated)
    }

  override suspend fun setRoleActive(
    context: TenantContext,
    roleId: String,
    active: Boolean,
    reason: String,
  ): Result<GovernedRole> =
    mutex.withLock {
      val list = rolesByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Role tidak ditemukan."))
      val idx = list.indexOfFirst { it.id == roleId }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Role tidak ditemukan."))
      val existing = list[idx]
      GovernanceRules.validateRoleModification(context, existing, existing.code, existing.permissions, deactivate = !active)
        .onFailure { return@withLock Result.failure(it) }
      val updated = existing.copy(isActive = active, revisionNumber = existing.revisionNumber + 1)
      list[idx] = updated
      appendHistory(
        context.tenantId,
        existing.code,
        if (active) "ROLE_ACTIVATED" else "ROLE_DEACTIVATED",
        null,
        context.actorUserId,
        reason,
      )
      Result.success(updated)
    }

  override suspend fun setAdminMembershipStatus(
    context: TenantContext,
    membershipId: String,
    activate: Boolean,
    reason: String,
  ): Result<AdminAccountGovernance> =
    mutex.withLock {
      val list = adminsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Akun tidak ditemukan."))
      val idx = list.indexOfFirst { it.membershipId == membershipId }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Keanggotaan admin tidak ditemukan pada tenant ini."))
      val target = list[idx]
      if (!activate) {
        GovernanceRules.validateDeactivateOrSuspendAdmin(context, target, list, reason)
          .onFailure { return@withLock Result.failure(it) }
      } else if (!context.hasPermission(TenantPermissions.USER_MANAGE)) {
        return@withLock Result.failure(SecurityException("Izin tenant.user.manage diperlukan."))
      }
      val updated =
        target.copy(
          isActive = activate,
          statusLabel = if (activate) (if (target.isEmployeeLinked) "Aktif" else "Aktif (Non-Karyawan)") else "Dinonaktifkan",
          permissionEpoch = target.permissionEpoch + 1,
          historicalRecordsPreserved = true,
        )
      list[idx] = updated
      Result.success(updated)
    }

  override suspend fun updateSecurityPolicy(
    context: TenantContext,
    updated: SecurityPolicyConfig,
    reason: String,
  ): Result<SecurityPolicyConfig> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.SECURITY_MANAGE)) {
        return@withLock Result.failure(SecurityException("Izin tenant.security.manage diperlukan untuk mengubah kebijakan keamanan."))
      }
      if (updated.tenantId != context.tenantId) {
        return@withLock Result.failure(SecurityException("Pelanggaran isolasi lintas tenant."))
      }
      GovernanceRules.validateSecurityPolicy(updated).onFailure { return@withLock Result.failure(it) }
      if (reason.trim().length < 8) {
        return@withLock Result.failure(IllegalArgumentException("Alasan perubahan kebijakan keamanan minimal 8 karakter."))
      }
      val current = securityPolicyByTenant[context.tenantId]
      val stored =
        updated.copy(
          versionNumber = (current?.versionNumber ?: 0) + 1,
          revisionNumber = (current?.revisionNumber ?: 0) + 1,
          isPublished = true,
        )
      securityPolicyByTenant[context.tenantId] = stored
      Result.success(stored)
    }

  override suspend fun submitPolicyDraft(
    context: TenantContext,
    category: GovernancePolicyCategory,
    policyKey: String,
    scopeLevel: AccessScopeDimension,
    scopeRefId: String?,
    title: String,
    summary: String,
    effectiveFrom: String,
    changeReason: String,
  ): Result<EnterprisePolicyVersion> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.POLICY_MANAGE)) {
        return@withLock Result.failure(SecurityException("Izin tenant.policy.manage diperlukan."))
      }
      if (changeReason.trim().length < 8) {
        return@withLock Result.failure(IllegalArgumentException("Alasan perubahan kebijakan minimal 8 karakter."))
      }
      val list = policiesByTenant.getOrPut(context.tenantId) { mutableListOf() }
      val nextVer =
        (list.filter { it.category == category && it.policyKey == policyKey && it.scopeLevel == scopeLevel && it.scopeRefId == scopeRefId }
          .maxOfOrNull { it.versionNumber } ?: 0) + 1
      val draft =
        EnterprisePolicyVersion(
          id = "pol-${idSeq.incrementAndGet()}",
          tenantId = context.tenantId,
          category = category,
          policyKey = policyKey.trim().lowercase(),
          versionNumber = nextVer,
          scopeLevel = scopeLevel,
          scopeRefId = scopeRefId,
          title = title.trim(),
          summary = summary.trim(),
          status = GovernancePolicyStatus.DRAFT,
          revisionNumber = 1,
          effectiveFrom = effectiveFrom.trim(),
          authoredByUserId = context.actorUserId,
          changeReason = changeReason.trim(),
        )
      list.add(0, draft)
      Result.success(draft)
    }

  override suspend fun publishPolicyVersion(
    context: TenantContext,
    policyId: String,
    expectedRevision: Int,
  ): Result<EnterprisePolicyVersion> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.POLICY_MANAGE)) {
        return@withLock Result.failure(SecurityException("Izin tenant.policy.manage diperlukan untuk publikasi."))
      }
      val list = policiesByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Kebijakan tidak ditemukan."))
      val idx = list.indexOfFirst { it.id == policyId }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Kebijakan tidak ditemukan pada tenant ini."))
      val target = list[idx]
      if (target.revisionNumber != expectedRevision) {
        return@withLock Result.failure(IllegalStateException("Konflik revisi kebijakan (stale state)."))
      }
      if (target.status != GovernancePolicyStatus.DRAFT) {
        return@withLock Result.failure(IllegalStateException("Hanya kebijakan berstatus DRAFT yang dapat dipublikasikan."))
      }
      GovernanceRules.detectPolicyConflict(target, list)?.let {
        return@withLock Result.failure(IllegalStateException(it))
      }
      val published = target.copy(status = GovernancePolicyStatus.PUBLISHED, revisionNumber = target.revisionNumber + 1)
      list[idx] = published
      Result.success(published)
    }

  override suspend fun decidePrivilegedOperation(
    context: TenantContext,
    requestId: String,
    approve: Boolean,
    expectedRevision: Int,
    reason: String,
    nowEpochSec: Long,
  ): Result<PrivilegedOperationRequest> =
    mutex.withLock {
      val list = privOpsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Permintaan tidak ditemukan."))
      val idx = list.indexOfFirst { it.id == requestId }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Permintaan tidak ditemukan pada tenant ini."))
      val target = list[idx]
      val newStatus =
        GovernanceRules.validatePrivilegedDecision(context, target, approve, expectedRevision, reason, nowEpochSec)
          .getOrElse { return@withLock Result.failure(it) }
      val nextApprovals = if (approve) target.approvalsReceived + context.actorUserId else target.approvalsReceived
      val updated =
        target.copy(
          approvalsReceived = nextApprovals,
          status = newStatus,
          revisionNumber = target.revisionNumber + 1,
        )
      list[idx] = updated
      Result.success(updated)
    }

  override suspend fun revokeSupportAccessGrant(
    context: TenantContext,
    grantId: String,
    reason: String,
  ): Result<SupportAccessGrantRecord> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.SECURITY_MANAGE)) {
        return@withLock Result.failure(SecurityException("Izin tenant.security.manage diperlukan untuk mencabut akses dukungan."))
      }
      val list = supportGrantsByTenant[context.tenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Akses dukungan tidak ditemukan."))
      val idx = list.indexOfFirst { it.id == grantId }
      if (idx == -1) return@withLock Result.failure(NoSuchElementException("Akses dukungan tidak ditemukan pada tenant ini."))
      val existing = list[idx]
      val updated = existing.copy(revokedAtLabel = "Dicabut (${reason.ifBlank { "oleh Owner" }})")
      list[idx] = updated
      Result.success(updated)
    }

  private fun GovernanceRules.validateRolePermissionAssignmentSafe(
    context: TenantContext,
    requestedCode: String,
    permissions: Set<String>,
  ): Result<Unit> = validateRoleModification(context, null, requestedCode, permissions)

  companion object {
    const val DEFAULT_PRIMARY_TENANT_ID = "tenant-nex-demo"
    const val FOREIGN_TENANT_ID = "tenant-other-999"
  }
}
