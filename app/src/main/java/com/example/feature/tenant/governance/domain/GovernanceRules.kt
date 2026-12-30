package com.example.feature.tenant.governance.domain

import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions

/**
 * Pure domain governance rules (Phase 10E).
 * Separates application roles, permissions, organizational positions, and entitlements.
 * Enforces anti-escalation, system role protection, last-owner safeguard, maker-checker
 * dual approval, policy scope precedence/conflict detection, and revoked-epoch checks.
 */
object GovernanceRules {
  val scopePrecedenceOrder: List<AccessScopeDimension> =
    listOf(
      AccessScopeDimension.PLATFORM_DEFAULT,
      AccessScopeDimension.PLAN_DEFAULT,
      AccessScopeDimension.TENANT,
      AccessScopeDimension.BRANCH,
      AccessScopeDimension.DEPARTMENT,
      AccessScopeDimension.USER_PREF,
    )

  fun validateRoleModification(
    context: TenantContext,
    existingRole: GovernedRole?,
    requestedCode: String,
    requestedPermissions: Set<String>,
    deactivate: Boolean = false,
  ): Result<Unit> {
    if (!context.hasPermission(TenantPermissions.ROLE_MANAGE)) {
      return Result.failure(SecurityException("Izin tenant.role.manage diperlukan untuk mengubah role."))
    }
    if (existingRole != null && existingRole.isSystem) {
      if (deactivate) {
        return Result.failure(IllegalStateException("Role sistem '${existingRole.code}' dilindungi dan tidak dapat dinonaktifkan."))
      }
      if (requestedCode != existingRole.code) {
        return Result.failure(IllegalStateException("Kode role sistem '${existingRole.code}' tidak dapat diubah."))
      }
    }
    val forbidden = requestedPermissions.intersect(TenantPermissions.forbiddenByDefault)
    if (forbidden.isNotEmpty()) {
      return Result.failure(SecurityException("Permission terlarang tidak dapat diberikan: ${forbidden.joinToString()}"))
    }
    val escalations = requestedPermissions - context.permissions
    if (escalations.isNotEmpty()) {
      return Result.failure(
        SecurityException("Anti-eskalasi: tidak boleh memberikan izin melebihi delegasi aktor (${escalations.joinToString()}).")
      )
    }
    if (requestedCode.equals("PLATFORM_SUPER_ADMIN", ignoreCase = true)) {
      return Result.failure(SecurityException("Role Platform Super Admin tidak dapat dibuat di dalam tenant."))
    }
    return Result.success(Unit)
  }

  fun validateDeactivateOrSuspendAdmin(
    context: TenantContext,
    target: AdminAccountGovernance,
    allAccounts: List<AdminAccountGovernance>,
    reason: String,
  ): Result<Unit> {
    if (!context.hasPermission(TenantPermissions.USER_MANAGE)) {
      return Result.failure(SecurityException("Izin tenant.user.manage diperlukan."))
    }
    if (target.tenantId != context.tenantId) {
      return Result.failure(SecurityException("Akses lintas tenant ditolak."))
    }
    if (reason.trim().length < 8) {
      return Result.failure(IllegalArgumentException("Alasan penonaktifan/penangguhan minimal 8 karakter."))
    }
    if (target.roleCode == "TENANT_OWNER" && target.isActive) {
      val otherActiveOwners =
        allAccounts.count {
          it.tenantId == target.tenantId &&
            it.roleCode == "TENANT_OWNER" &&
            it.isActive &&
            it.membershipId != target.membershipId
        }
      if (otherActiveOwners == 0) {
        return Result.failure(IllegalStateException("Tidak dapat menonaktifkan Tenant Owner aktif terakhir."))
      }
    }
    return Result.success(Unit)
  }

  fun validatePrivilegedDecision(
    context: TenantContext,
    request: PrivilegedOperationRequest,
    approve: Boolean,
    expectedRevision: Int,
    reason: String,
    nowEpochSec: Long,
  ): Result<PrivilegedRequestStatus> {
    if (!context.hasPermission(TenantPermissions.SECURITY_MANAGE)) {
      return Result.failure(SecurityException("Izin tenant.security.manage diperlukan untuk persetujuan operasi berisiko tinggi."))
    }
    if (request.tenantId != context.tenantId) {
      return Result.failure(SecurityException("Pelanggaran isolasi lintas tenant pada permintaan persetujuan."))
    }
    if (request.revisionNumber != expectedRevision) {
      return Result.failure(IllegalStateException("Konflik revisi permintaan persetujuan (stale state)."))
    }
    if (request.status != PrivilegedRequestStatus.PENDING) {
      return Result.failure(IllegalStateException("Permintaan sudah selesai dengan status ${request.status.label}."))
    }
    if (nowEpochSec >= request.expiresAtEpochSec) {
      return Result.failure(IllegalStateException("Permintaan persetujuan telah kedaluwarsa."))
    }
    if (reason.trim().length < 8) {
      return Result.failure(IllegalArgumentException("Alasan keputusan minimal 8 karakter."))
    }
    if (request.requestedByUserId == context.actorUserId) {
      return Result.failure(SecurityException("Self-approval dilarang pada operasi berhak istimewa (maker-checker wajib)."))
    }
    if (context.actorUserId in request.approvalsReceived) {
      return Result.failure(IllegalStateException("Aktor ini sudah memberikan persetujuan sebelumnya (duplikat ditolak)."))
    }
    if (!approve) return Result.success(PrivilegedRequestStatus.REJECTED)
    val nextCount = request.approvalsReceived.size + 1
    return Result.success(
      if (nextCount >= request.requiredApprovals) PrivilegedRequestStatus.APPROVED
      else PrivilegedRequestStatus.PENDING
    )
  }

  fun validateSecurityPolicy(policy: SecurityPolicyConfig): Result<Unit> {
    if (policy.passwordMinLength !in 8..64) {
      return Result.failure(IllegalArgumentException("Panjang minimum kata sandi harus antara 8 dan 64 karakter."))
    }
    if (policy.sessionTimeoutMinutes !in 15..1440) {
      return Result.failure(IllegalArgumentException("Durasi sesi harus antara 15 dan 1440 menit."))
    }
    if (policy.maxConcurrentSessions !in 1..10) {
      return Result.failure(IllegalArgumentException("Batas sesi bersamaan harus antara 1 dan 10."))
    }
    if (policy.maxFailedLoginAttempts !in 3..15) {
      return Result.failure(IllegalArgumentException("Batas gagal login harus antara 3 dan 15."))
    }
    if (policy.lockoutDurationMinutes !in 5..1440) {
      return Result.failure(IllegalArgumentException("Durasi penguncian akun harus antara 5 dan 1440 menit."))
    }
    return Result.success(Unit)
  }

  fun detectPolicyConflict(
    candidate: EnterprisePolicyVersion,
    existingPolicies: List<EnterprisePolicyVersion>,
  ): String? {
    val conflict =
      existingPolicies.firstOrNull {
        it.id != candidate.id &&
          it.tenantId == candidate.tenantId &&
          it.status == GovernancePolicyStatus.PUBLISHED &&
          it.category == candidate.category &&
          it.policyKey == candidate.policyKey &&
          it.scopeLevel == candidate.scopeLevel &&
          it.scopeRefId == candidate.scopeRefId &&
          it.effectiveFrom == candidate.effectiveFrom
      }
    return conflict?.let {
      "Konflik kebijakan: versi ${it.versionNumber} (${it.title}) sudah dipublikasikan pada cakupan dan tanggal efektif yang sama."
    }
  }

  fun resolveEffectivePolicy(
    policies: List<EnterprisePolicyVersion>,
    category: GovernancePolicyCategory,
    policyKey: String,
    branchId: String? = null,
    departmentId: String? = null,
    userId: String? = null,
  ): EnterprisePolicyVersion? {
    val published =
      policies.filter {
        it.status == GovernancePolicyStatus.PUBLISHED &&
          it.category == category &&
          it.policyKey == policyKey &&
          when (it.scopeLevel) {
            AccessScopeDimension.BRANCH -> it.scopeRefId == null || it.scopeRefId == branchId
            AccessScopeDimension.DEPARTMENT -> it.scopeRefId == null || it.scopeRefId == departmentId
            AccessScopeDimension.USER_PREF -> it.scopeRefId == null || it.scopeRefId == userId
            else -> true
          }
      }
    return published.maxWithOrNull(
      compareBy<EnterprisePolicyVersion> { scopePrecedenceOrder.indexOf(it.scopeLevel) }
        .thenBy { it.versionNumber }
    )
  }

  fun isPermissionEpochValid(clientEpoch: Int, serverEpoch: Int): Boolean =
    clientEpoch >= serverEpoch
}
