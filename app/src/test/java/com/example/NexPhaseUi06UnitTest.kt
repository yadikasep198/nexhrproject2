package com.example

import com.example.core.model.NexRole
import com.example.feature.tenant.core.data.PreviewTenantRepository
import com.example.feature.tenant.core.data.TenantAuditLogDto
import com.example.feature.tenant.core.data.TenantInvitationDto
import com.example.feature.tenant.core.domain.InvitationStatus
import com.example.feature.tenant.core.domain.PrivacyRequestType
import com.example.feature.tenant.core.domain.TenantAuditLogEntry
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantDomainRules
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.tenant.core.domain.TenantUserStatus
import com.example.feature.tenant.core.domain.UserInvitation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhaseUi06UnitTest {

  private val ownerCtx =
    TenantContext(
      tenantId = "tenant-nex-demo",
      tenantSlug = "nexhr-nusantara",
      companyId = "comp-nex-001",
      companyName = "PT NexHR Nusantara",
      actorUserId = "usr-owner-01",
      actorName = "Rendra Kusuma",
      actorEmail = "rendra.owner@nexhr-demo.local",
      activeRole = NexRole.TENANT_OWNER,
      persona = TenantPersona.TENANT_OWNER,
      permissions = TenantPermissions.defaultTenantOwnerPermissions,
    )

  private val adminCtx =
    ownerCtx.copy(
      actorUserId = "usr-admin-01",
      actorName = "Nadia Larasati",
      activeRole = NexRole.TENANT_ADMIN,
      persona = TenantPersona.TENANT_ADMIN,
      permissions = TenantPermissions.defaultTenantAdminPermissions,
    )

  @Test
  fun pbac_separates_tenant_owner_and_admin_and_blocks_super_admin_and_payroll() {
    assertTrue(ownerCtx.hasPermission(TenantPermissions.OWNERSHIP_TRANSFER))
    assertTrue(ownerCtx.hasPermission(TenantPermissions.BILLING_VIEW))
    assertTrue(ownerCtx.hasPermission(TenantPermissions.MODULE_MANAGE))
    assertTrue(ownerCtx.hasPermission(TenantPermissions.SECURITY_MANAGE))

    assertFalse(adminCtx.hasPermission(TenantPermissions.OWNERSHIP_TRANSFER))
    assertFalse(adminCtx.hasPermission(TenantPermissions.BILLING_VIEW))
    assertFalse(adminCtx.hasPermission(TenantPermissions.MODULE_MANAGE))
    assertFalse(adminCtx.hasPermission(TenantPermissions.ROLE_MANAGE))

    TenantPermissions.forbiddenByDefault.forEach { forbidden ->
      assertFalse(ownerCtx.hasPermission(forbidden))
      assertFalse(adminCtx.hasPermission(forbidden))
    }
  }

  @Test
  fun cross_tenant_isolation_blocks_other_tenant_records() = runBlocking {
    val repo = PreviewTenantRepository()
    assertTrue(TenantDomainRules.validateTenantAccess(ownerCtx, "tenant-other-999").isFailure)

    val branches = repo.loadBranches(ownerCtx).getOrThrow()
    assertTrue(branches.none { it.tenantId == "tenant-other-999" })

    val users = repo.loadUsers(ownerCtx).getOrThrow()
    assertTrue(users.none { it.tenantId == "tenant-other-999" })

    val audits = repo.loadAuditLogs(ownerCtx).getOrThrow()
    assertTrue(audits.none { it.tenantId == "tenant-other-999" })
  }

  @Test
  fun invitation_guards_block_duplicate_expired_accept_and_super_admin_invite() = runBlocking {
    val repo = PreviewTenantRepository()
    val superAdminAttempt = repo.createInvitation(ownerCtx, "Rogue", "rogue@nex.local", "PLATFORM_SUPER_ADMIN", "wp-jakarta-hq")
    assertTrue(superAdminAttempt.isFailure)

    val dupAttempt = repo.createInvitation(ownerCtx, "Dimas Dup", "dimas.finance@nexhr-demo.local", "FINANCE", "wp-jakarta-hq")
    assertTrue(dupAttempt.isFailure)

    val expired = repo.loadInvitations(ownerCtx).getOrThrow().first { it.id == "inv-expired" }
    assertTrue(TenantDomainRules.canAcceptOrResendInvitation(expired, forAccept = true).isFailure)
    assertTrue(TenantDomainRules.canAcceptOrResendInvitation(expired, forAccept = false).isSuccess)

    val revoked = repo.revokeInvitation(ownerCtx, "inv-pending-01").getOrThrow()
    assertEquals(InvitationStatus.REVOKED, revoked.status)
    assertTrue(TenantDomainRules.canAcceptOrResendInvitation(revoked, forAccept = false).isFailure)
  }

  @Test
  fun role_anti_escalation_blocks_admin_and_forbidden_grants() {
    assertTrue(TenantDomainRules.validateRolePermissionAssignment(adminCtx, setOf(TenantPermissions.USER_VIEW)).isFailure)
    assertTrue(TenantDomainRules.validateRolePermissionAssignment(ownerCtx, setOf("platform.super_admin")).isFailure)
    assertTrue(TenantDomainRules.validateRolePermissionAssignment(ownerCtx, setOf(TenantPermissions.USER_VIEW)).isSuccess)
  }

  @Test
  fun geofence_bounds_validate_coordinates_and_radius() {
    assertTrue(TenantDomainRules.validateBranchGeofence(-6.2, 106.8, 150).isSuccess)
    assertTrue(TenantDomainRules.validateBranchGeofence(-95.0, 106.8, 150).isFailure)
    assertTrue(TenantDomainRules.validateBranchGeofence(-6.2, 190.0, 150).isFailure)
    assertTrue(TenantDomainRules.validateBranchGeofence(-6.2, 106.8, 5).isFailure)
    assertTrue(TenantDomainRules.validateBranchGeofence(-6.2, 106.8, 9000).isFailure)
  }

  @Test
  fun module_entitlement_blocks_unentitled_enable_and_admin_toggle() = runBlocking {
    val repo = PreviewTenantRepository()
    assertTrue(repo.toggleModule(ownerCtx, "mod-advanced-analytics", true).isFailure)
    assertTrue(repo.toggleModule(adminCtx, "mod-performance", false).isFailure)
    val toggled = repo.toggleModule(ownerCtx, "mod-performance", false).getOrThrow()
    assertFalse(toggled.isEnabled)
    assertTrue(toggled.preservesHistoryOnDisable)
  }

  @Test
  fun ownership_transfer_guards_require_owner_active_target_no_self_and_reauth() = runBlocking {
    val repo = PreviewTenantRepository()
    assertTrue(repo.requestOwnershipTransfer(adminCtx, "usr-hr-01", "Alasan valid panjang", true).isFailure)
    assertTrue(repo.requestOwnershipTransfer(ownerCtx, "usr-owner-01", "Alasan valid panjang", true).isFailure)
    assertTrue(repo.requestOwnershipTransfer(ownerCtx, "usr-susp-01", "Alasan valid panjang", true).isFailure)
    assertTrue(repo.requestOwnershipTransfer(ownerCtx, "usr-hr-01", "Alasan valid panjang", false).isFailure)
    val ok = repo.requestOwnershipTransfer(ownerCtx, "usr-hr-01", "Serah terima direksi resmi", true)
    assertTrue(ok.isSuccess)
  }

  @Test
  fun legal_hold_blocks_anonymization_and_deletion_requests() = runBlocking {
    val repo = PreviewTenantRepository()
    val heldAttempt = repo.submitPrivacyRequest(ownerCtx, "ret-01", PrivacyRequestType.ANONYMIZATION, "Hapus data pajak")
    assertTrue(heldAttempt.isFailure)
    val unheldAttempt = repo.submitPrivacyRequest(ownerCtx, "ret-04", PrivacyRequestType.ANONYMIZATION, "Masa retensi selesai")
    assertTrue(unheldAttempt.isSuccess)
  }

  @Test
  fun primary_owner_cannot_be_deactivated_before_transfer() = runBlocking {
    val repo = PreviewTenantRepository()
    assertTrue(repo.updateUserStatus(ownerCtx, "usr-owner-01", TenantUserStatus.DEACTIVATED).isFailure)
  }

  @Test
  fun audit_scrubber_and_dtos_never_leak_secrets_or_tokens() {
    val scrubbed =
      TenantDomainRules.scrubAuditMetadata(
        mapOf("api_secret" to "1234", "service_role_key" to "abc", "token" to "xyz", "branch_code" to "JKT-HQ")
      )
    assertEquals("[REDACTED]", scrubbed["api_secret"])
    assertEquals("[REDACTED]", scrubbed["service_role_key"])
    assertEquals("[REDACTED]", scrubbed["token"])
    assertEquals("JKT-HQ", scrubbed["branch_code"])

    val invKeys = TenantInvitationDto.fromDomain(
      UserInvitation("i1", "t1", "a@b.co", "A", "EMPLOYEE", "Emp", "b1", "HQ", InvitationStatus.PENDING, "exp", "Owner")
    ).exportedKeys()
    assertFalse("token_hash" in invKeys)
    assertFalse("invitation_token" in invKeys)

    val audDto = TenantAuditLogDto.fromDomain(
      TenantAuditLogEntry("a1", "t1", "Sec", "TEST", "Owner", "TENANT_OWNER", "Sum", mapOf("password" to "hunter2"), "now")
    )
    assertEquals("[REDACTED]", audDto.metadata["password"])
    assertEquals(80, TenantDomainRules.calculateUsagePercent(200, 250))
  }
}
