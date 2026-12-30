package com.example

import com.example.core.model.NexRole
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.tenant.governance.data.PreviewGovernanceRepository
import com.example.feature.tenant.governance.domain.AccessScopeDimension
import com.example.feature.tenant.governance.domain.GovernancePolicyCategory
import com.example.feature.tenant.governance.domain.GovernancePolicyStatus
import com.example.feature.tenant.governance.domain.GovernanceRules
import com.example.feature.tenant.governance.domain.PrivilegedRequestStatus
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase10EGovernanceTest {

  private fun ownerContext(
    tenantId: String = PreviewGovernanceRepository.DEFAULT_PRIMARY_TENANT_ID,
    userId: String = "usr-owner-01",
  ): TenantContext =
    TenantContext(
      tenantId = tenantId,
      tenantSlug = "nexhr-nusantara",
      companyId = "comp-nex-001",
      companyName = "PT NexHR Nusantara",
      actorUserId = userId,
      actorName = "Rendra Kusuma",
      actorEmail = "rendra.owner@nexhr-demo.local",
      activeRole = NexRole.TENANT_OWNER,
      persona = TenantPersona.TENANT_OWNER,
      permissions = TenantPermissions.defaultTenantOwnerPermissions,
    )

  private fun secondOwnerContext(): TenantContext =
    ownerContext(userId = "usr-owner-02").copy(
      actorName = "Dewi Anggraini",
      actorEmail = "dewi.owner@nexhr-demo.local",
    )

  private fun adminContext(): TenantContext =
    TenantContext(
      tenantId = PreviewGovernanceRepository.DEFAULT_PRIMARY_TENANT_ID,
      tenantSlug = "nexhr-nusantara",
      companyId = "comp-nex-001",
      companyName = "PT NexHR Nusantara",
      actorUserId = "usr-admin-01",
      actorName = "Nadia Larasati",
      actorEmail = "nadia.admin@nexhr-demo.local",
      activeRole = NexRole.TENANT_ADMIN,
      persona = TenantPersona.TENANT_ADMIN,
      permissions = TenantPermissions.defaultTenantAdminPermissions,
    )

  @Test
  fun system_roles_are_protected_from_deactivation_and_code_change() = runBlocking {
    val repo = PreviewGovernanceRepository()
    val owner = ownerContext()

    val deactivateRes = repo.setRoleActive(owner, "role-owner-sys", false, "Mencoba menonaktifkan role owner sistem")
    assertTrue(deactivateRes.isFailure)

    val existingAdminRole = repo.loadSnapshot(owner).getOrThrow().roles.first { it.id == "role-admin-sys" }
    val renameCheck =
      GovernanceRules.validateRoleModification(
        context = owner,
        existingRole = existingAdminRole,
        requestedCode = "CUSTOM_RENAMED",
        requestedPermissions = existingAdminRole.permissions,
      )
    assertTrue(renameCheck.isFailure)
  }

  @Test
  fun custom_role_duplication_and_anti_escalation_rules_are_enforced() = runBlocking {
    val repo = PreviewGovernanceRepository()
    val owner = ownerContext()
    val admin = adminContext()

    // Admin without ROLE_MANAGE cannot create custom role
    val adminDenied =
      repo.createOrDuplicateCustomRole(
        context = admin,
        code = "OPS_AUDITOR",
        name = "Ops Auditor",
        description = "Tidak boleh dibuat tanpa izin",
        permissions = setOf(TenantPermissions.DASHBOARD_VIEW),
        duplicatedFromCode = "BRANCH_COMPLIANCE_VIEWER",
        reason = "Percobaan pembuatan role oleh admin terbatas",
      )
    assertTrue(adminDenied.isFailure)

    // Owner cannot escalate to forbidden platform permission or create PLATFORM_SUPER_ADMIN
    val superAdminPermDenied =
      repo.createOrDuplicateCustomRole(
        context = owner,
        code = "BAD_ROLE",
        name = "Bad Role",
        description = "Eskalasi",
        permissions = setOf("platform.super_admin"),
        duplicatedFromCode = null,
        reason = "Percobaan eskalasi platform permission",
      )
    assertTrue(superAdminPermDenied.isFailure)

    val superAdminCodeDenied =
      repo.createOrDuplicateCustomRole(
        context = owner,
        code = "PLATFORM_SUPER_ADMIN",
        name = "Super Admin",
        description = "Dilarang dalam tenant",
        permissions = setOf(TenantPermissions.DASHBOARD_VIEW),
        duplicatedFromCode = null,
        reason = "Percobaan membuat role super admin di tenant",
      )
    assertTrue(superAdminCodeDenied.isFailure)

    // Valid least-privilege duplication records history
    val created =
      repo.createOrDuplicateCustomRole(
        context = owner,
        code = "OPS_AUDITOR",
        name = "Auditor Operasional",
        description = "Duplikasi terbatas",
        permissions = setOf(TenantPermissions.DASHBOARD_VIEW, TenantPermissions.AUDIT_VIEW),
        duplicatedFromCode = "BRANCH_COMPLIANCE_VIEWER",
        reason = "Kebutuhan audit kepatuhan operasional Q1",
      ).getOrThrow()
    assertEquals("OPS_AUDITOR", created.code)
    assertFalse(created.isSystem)

    val history = repo.loadSnapshot(owner).getOrThrow().roleHistory
    assertTrue(history.any { it.roleCode == "OPS_AUDITOR" && it.action == "ROLE_DUPLICATED" })
  }

  @Test
  fun role_permission_update_bumps_epoch_and_rejects_stale_client_epoch() = runBlocking {
    val repo = PreviewGovernanceRepository()
    val owner = ownerContext()
    val beforeEpoch =
      repo.loadSnapshot(owner).getOrThrow().adminAccounts.first { it.membershipId == "mem-ext-auditor-01" }.permissionEpoch

    repo.updateRolePermissions(
      context = owner,
      roleId = "role-branch-auditor",
      newPermissions = setOf(TenantPermissions.DASHBOARD_VIEW, TenantPermissions.AUDIT_VIEW),
      reason = "Pencabutan akses baca kebijakan cabang",
    ).getOrThrow()

    val afterEpoch =
      repo.loadSnapshot(owner).getOrThrow().adminAccounts.first { it.membershipId == "mem-ext-auditor-01" }.permissionEpoch
    assertEquals(beforeEpoch + 1, afterEpoch)
    assertFalse(GovernanceRules.isPermissionEpochValid(beforeEpoch, afterEpoch))
    assertTrue(GovernanceRules.isPermissionEpochValid(afterEpoch, afterEpoch))
  }

  @Test
  fun last_owner_safeguard_non_employee_admin_and_history_preservation() = runBlocking {
    val repo = PreviewGovernanceRepository()
    val owner = ownerContext()

    // Last active TENANT_OWNER cannot be deactivated
    val lastOwnerRes =
      repo.setAdminMembershipStatus(owner, "mem-owner-01", false, "Percobaan menonaktifkan owner terakhir")
    assertTrue(lastOwnerRes.isFailure)

    // Non-employee external admin is supported & deactivated without deleting historical records
    val snapshotBefore = repo.loadSnapshot(owner).getOrThrow()
    val external = snapshotBefore.adminAccounts.first { it.membershipId == "mem-ext-auditor-01" }
    assertFalse(external.isEmployeeLinked)

    val deactivated =
      repo.setAdminMembershipStatus(owner, external.membershipId, false, "Kontrak konsultan audit telah berakhir")
        .getOrThrow()
    assertFalse(deactivated.isActive)
    assertTrue(deactivated.historicalRecordsPreserved)
    assertEquals(external.permissionEpoch + 1, deactivated.permissionEpoch)
  }

  @Test
  fun privileged_operation_enforces_dual_approval_anti_self_approval_expiry_and_revision() = runBlocking {
    val repo = PreviewGovernanceRepository()
    val owner = ownerContext()
    val secondOwner = secondOwnerContext()
    val admin = adminContext()
    val now = System.currentTimeMillis() / 1000L

    // Admin without SECURITY_MANAGE cannot decide
    assertTrue(
      repo.decidePrivilegedOperation(admin, "priv-001", true, 2, "Percobaan persetujuan tanpa izin", now).isFailure
    )

    // Self-approval prohibited (priv-002 requested by usr-owner-01)
    assertTrue(
      repo.decidePrivilegedOperation(owner, "priv-002", true, 1, "Mencoba menyetujui permintaan sendiri", now).isFailure
    )

    // Stale revision rejected on priv-001 (current revision = 2)
    assertTrue(
      repo.decidePrivilegedOperation(owner, "priv-001", true, 1, "Revisi lama harus ditolak server", now).isFailure
    )

    // Expired request rejected
    assertTrue(
      repo.decidePrivilegedOperation(owner, "priv-001", true, 2, "Sudah melewati batas kedaluwarsa", now + 86400L * 10).isFailure
    )

    // Valid sequential second approval reaches APPROVED on priv-001 (already has usr-hr-lead-01)
    val approved =
      repo.decidePrivilegedOperation(owner, "priv-001", true, 2, "Audit tahunan tervalidasi dua mata", now).getOrThrow()
    assertEquals(PrivilegedRequestStatus.APPROVED, approved.status)
    assertEquals(2, approved.approvalsReceived.size)
    assertEquals(3, approved.revisionNumber)

    // Duplicate approval by same actor rejected on priv-002
    val firstStep =
      repo.decidePrivilegedOperation(secondOwner, "priv-002", true, 1, "Persetujuan tahap pertama oleh co-owner", now).getOrThrow()
    assertEquals(PrivilegedRequestStatus.PENDING, firstStep.status)
    assertTrue(
      repo.decidePrivilegedOperation(secondOwner, "priv-002", true, firstStep.revisionNumber, "Percobaan persetujuan ganda aktor sama", now).isFailure
    )
  }

  @Test
  fun security_policy_validation_rejects_unsafe_bounds_and_versions_updates() = runBlocking {
    val repo = PreviewGovernanceRepository()
    val owner = ownerContext()
    val current = repo.loadSnapshot(owner).getOrThrow().securityPolicy

    assertTrue(
      repo.updateSecurityPolicy(owner, current.copy(passwordMinLength = 4), "Menguji password terlalu pendek").isFailure
    )
    assertTrue(
      repo.updateSecurityPolicy(owner, current.copy(sessionTimeoutMinutes = 5), "Menguji timeout terlalu singkat").isFailure
    )
    assertTrue(
      repo.updateSecurityPolicy(owner, current.copy(maxConcurrentSessions = 99), "Menguji batas sesi berlebih").isFailure
    )
    assertTrue(
      repo.updateSecurityPolicy(owner, current.copy(maxFailedLoginAttempts = 1), "Menguji lockout terlalu agresif").isFailure
    )

    val updated =
      repo.updateSecurityPolicy(
        owner,
        current.copy(passwordMinLength = 14, mfaRequiredForAllUsers = true),
        "Peningkatan standar keamanan tahunan",
      ).getOrThrow()
    assertEquals(current.versionNumber + 1, updated.versionNumber)
    assertEquals(14, updated.passwordMinLength)
  }

  @Test
  fun policy_versioning_scope_precedence_conflict_detection_and_optimistic_lock() = runBlocking {
    val repo = PreviewGovernanceRepository()
    val owner = ownerContext()
    val policies = repo.loadSnapshot(owner).getOrThrow().policyVersions

    // BRANCH override wins over TENANT default
    val effectiveHq =
      GovernanceRules.resolveEffectivePolicy(
        policies = policies,
        category = GovernancePolicyCategory.ATTENDANCE,
        policyKey = "grace_late_minutes",
        branchId = "wp-jakarta-hq",
      )
    assertNotNull(effectiveHq)
    assertEquals(AccessScopeDimension.BRANCH, effectiveHq?.scopeLevel)

    // Unknown branch falls back to TENANT default
    val effectiveOther =
      GovernanceRules.resolveEffectivePolicy(
        policies = policies,
        category = GovernancePolicyCategory.ATTENDANCE,
        policyKey = "grace_late_minutes",
        branchId = "wp-bandung",
      )
    assertEquals(AccessScopeDimension.TENANT, effectiveOther?.scopeLevel)

    // Duplicate published scope + effectiveFrom detected as conflict
    val conflictingDraft =
      repo.submitPolicyDraft(
        context = owner,
        category = GovernancePolicyCategory.ATTENDANCE,
        policyKey = "grace_late_minutes",
        scopeLevel = AccessScopeDimension.TENANT,
        scopeRefId = null,
        title = "Konflik Toleransi 2026",
        summary = "Tanggal efektif bentrok dengan baseline",
        effectiveFrom = "2026-01-01",
        changeReason = "Uji deteksi konflik tanggal efektif",
      ).getOrThrow()
    assertTrue(repo.publishPolicyVersion(owner, conflictingDraft.id, conflictingDraft.revisionNumber).isFailure)

    // Stale revision on valid draft fails; matching revision succeeds
    assertTrue(repo.publishPolicyVersion(owner, "pol-pay-d1", 99).isFailure)
    val published = repo.publishPolicyVersion(owner, "pol-pay-d1", 1).getOrThrow()
    assertEquals(GovernancePolicyStatus.PUBLISHED, published.status)
  }

  @Test
  fun support_access_grant_revocation_and_cross_tenant_isolation() = runBlocking {
    val repo = PreviewGovernanceRepository()
    val owner = ownerContext()
    val foreignOwner = ownerContext(tenantId = PreviewGovernanceRepository.FOREIGN_TENANT_ID, userId = "usr-foreign-01")
    val now = System.currentTimeMillis() / 1000L

    val grant = repo.loadSnapshot(owner).getOrThrow().supportGrants.first()
    assertTrue(grant.isCurrentlyActive(now))
    assertFalse(grant.isCurrentlyActive(grant.expiresAtEpochSec + 10))

    // Cross-tenant caller cannot revoke primary tenant's support grant or decide primary privileged request
    assertTrue(repo.revokeSupportAccessGrant(foreignOwner, grant.id, "Percobaan lintas tenant").isFailure)
    assertTrue(repo.decidePrivilegedOperation(foreignOwner, "priv-001", true, 2, "Percobaan lintas tenant", now).isFailure)

    val revoked = repo.revokeSupportAccessGrant(owner, grant.id, "Investigasi webhook selesai").getOrThrow()
    assertFalse(revoked.isCurrentlyActive(now))
  }

  @Test
  fun phase10e_sql_migration_has_required_tables_triggers_rls_and_hardened_rpcs() {
    val candidates =
      listOf(
        File("supabase/migrations/20261228_phase10e_enterprise_governance.sql"),
        File("app/supabase/migrations/20261228_phase10e_enterprise_governance.sql"),
      )
    val sqlFile = candidates.firstOrNull { it.exists() }
    assertNotNull("Phase 10E SQL migration file must exist", sqlFile)
    val sql = sqlFile!!.readText()

    val requiredTables =
      listOf(
        "role_permission_history",
        "tenant_security_policies",
        "user_session_revocations",
        "enterprise_policy_versions",
        "privileged_operation_requests",
      )
    requiredTables.forEach { tbl ->
      assertTrue("Missing table $tbl", sql.contains("CREATE TABLE IF NOT EXISTS public.$tbl"))
    }
    assertTrue(sql.contains("ALTER COLUMN employee_id DROP NOT NULL"))
    assertTrue(sql.contains("CREATE TRIGGER trg_protect_system_roles"))
    assertTrue(sql.contains("CREATE TRIGGER trg_protect_published_policies"))
    assertTrue(sql.contains("CREATE TRIGGER trg_role_perm_history_immutable"))
    assertTrue(sql.contains("ENABLE ROW LEVEL SECURITY"))
    assertTrue(sql.contains("PLATFORM_SUPER_ADMIN"))
    assertTrue(sql.contains("uq_enterprise_policy_version"))
    assertTrue(sql.contains("uq_enterprise_policy_active_effective"))
    assertTrue(sql.contains("rpc_revoke_membership_access"))
    assertTrue(sql.contains("rpc_decide_privileged_operation"))
    assertTrue(sql.contains("rpc_revoke_support_access_grant"))
    assertTrue(sql.contains("TO authenticated, service_role"))
    assertFalse("Must not use anon grant", sql.contains("TO anon"))

    // Every CREATE POLICY must be immediately preceded by DROP POLICY IF EXISTS
    val lines = sql.lines()
    lines.forEachIndexed { idx, line ->
      if (line.trimStart().startsWith("CREATE POLICY ")) {
        val prevLine = if (idx > 0) lines[idx - 1].trim() else ""
        assertTrue("Policy at line ${idx + 1} missing DROP POLICY IF EXISTS guard", prevLine.startsWith("DROP POLICY IF EXISTS "))
      }
    }
  }
}
