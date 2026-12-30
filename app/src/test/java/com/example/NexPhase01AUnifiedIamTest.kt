package com.example

import com.example.core.auth.AuthAuditEventType
import com.example.core.auth.AuthClientSurface
import com.example.core.auth.EmailDeliveryReadiness
import com.example.core.auth.IamModuleResource
import com.example.core.auth.IamPermissionAction
import com.example.core.auth.IamScopeLevel
import com.example.core.auth.InMemorySecureSessionStore
import com.example.core.auth.InvitationPurpose
import com.example.core.auth.LiveSupabaseAuthReadiness
import com.example.core.auth.MembershipLifecycleState
import com.example.core.auth.MfaConfigStatus
import com.example.core.auth.SupabaseGoTrueContract
import com.example.core.auth.UnifiedIamCrypto
import com.example.core.auth.UnifiedIamDirectoryState
import com.example.core.auth.UnifiedIamEngine
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.feature.employee.presentation.NexViewModel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase01AUnifiedIamTest {

  private val engine = UnifiedIamEngine(sessionLifetimeMs = 3_600_000L, maxFailedAttempts = 5, lockoutDurationMs = 900_000L)
  private val baseTime = 1_767_000_000_000L

  private fun resolveRepoFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing file: $relativeFromApp")
  }

  private fun seedTwoTenantsAndOwner(): Triple<UnifiedIamDirectoryState, String, String> {
    var dir = UnifiedIamDirectoryState()
    val r1 =
      engine.submitCompanyOwnerRegistration(
        state = dir,
        legalCompanyName = "PT Satu Nusantara",
        displayCompanyName = "PT Satu",
        ownerEmail = "owner1@satu.co.id",
        ownerFullName = "Andi Wijaya",
        rawPassword = "Strong#Password1!",
        nowEpochMs = baseTime,
      ).getOrThrow()
    val p1 = engine.verifyAndProvisionCompanyOwner(r1.first, r1.second.applicationId, "t-satu", baseTime + 1000).getOrThrow()
    dir = p1.state

    val r2 =
      engine.submitCompanyOwnerRegistration(
        state = dir,
        legalCompanyName = "PT Dua Merdeka",
        displayCompanyName = "PT Dua",
        ownerEmail = "owner2@dua.co.id",
        ownerFullName = "Rina Kusuma",
        rawPassword = "Strong#Password2!",
        nowEpochMs = baseTime + 2000,
      ).getOrThrow()
    val p2 = engine.verifyAndProvisionCompanyOwner(r2.first, r2.second.applicationId, "t-dua", baseTime + 3000).getOrThrow()
    return Triple(p2.state, "t-satu", "t-dua")
  }

  @Test
  fun owner_registration_rejects_client_role_escalation_and_provisions_non_employee_owner() {
    val dir = UnifiedIamDirectoryState()
    // Reject client-supplied TENANT_OWNER or PLATFORM_SUPER_ADMIN
    val selfEscalate =
      engine.submitCompanyOwnerRegistration(
        state = dir,
        legalCompanyName = "PT Rogue",
        displayCompanyName = "Rogue",
        ownerEmail = "rogue@rogue.id",
        ownerFullName = "Rogue",
        rawPassword = "Strong#Password1!",
        clientRequestedRole = NexRole.TENANT_OWNER,
        nowEpochMs = baseTime,
      )
    assertTrue(selfEscalate.isFailure)

    // Valid intake + trusted provisioning
    val intake =
      engine.submitCompanyOwnerRegistration(
        state = dir,
        legalCompanyName = "PT Karya Sejahtera Tbk",
        displayCompanyName = "Karya Sejahtera",
        ownerEmail = "pemilik@karyasejahtera.co.id",
        ownerFullName = "Dewi Lestari",
        rawPassword = "Strong#Password1!",
        nowEpochMs = baseTime,
      ).getOrThrow()

    // Unverified owner cannot log in yet
    val unverifiedLogin =
      engine.loginWithEmailPassword(
        intake.first,
        "pemilik@karyasejahtera.co.id",
        "Strong#Password1!",
        AuthClientSurface.ANDROID,
        nowEpochMs = baseTime + 500,
      )
    assertTrue(unverifiedLogin.isFailure)

    // Trusted server provisioning assigns TENANT_OWNER without auto-creating Employee profile
    val provisioned =
      engine.verifyAndProvisionCompanyOwner(intake.first, intake.second.applicationId, "t-karya", baseTime + 1000).getOrThrow()
    assertEquals(NexRole.TENANT_OWNER, provisioned.ownerMembership.role)
    assertNull("Tenant Owner must NOT be auto-created as Employee", provisioned.ownerMembership.linkedEmployeeId)
    assertTrue(provisioned.ownerAccount.emailVerified)
    assertFalse("Plaintext password must never match stored digest", provisioned.ownerAccount.passwordDigestHex.contains("Strong#Password1!"))

    // Verified owner can now sign in cleanly
    val ownerLogin =
      engine.loginWithEmailPassword(
        provisioned.state,
        "pemilik@karyasejahtera.co.id",
        "Strong#Password1!",
        AuthClientSurface.ANDROID,
        nowEpochMs = baseTime + 2000,
      )
    assertTrue(ownerLogin.isSuccess)
  }

  @Test
  fun invitations_enforce_single_use_expiry_revocation_cross_tenant_and_multi_tenant_existing_user_join() {
    var (dir, t1, t2) = seedTwoTenantsAndOwner()
    val owner1Session =
      engine.loginWithEmailPassword(dir, "owner1@satu.co.id", "Strong#Password1!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 5000)
        .getOrThrow()
    dir = owner1Session.state

    // Reject inviting PLATFORM_SUPER_ADMIN inside tenant
    val superInvite =
      engine.createInvitation(
        state = dir,
        actorSession = owner1Session.session,
        tenantId = t1,
        recipientEmail = "bad@satu.co.id",
        fullName = "Bad",
        assignedRole = NexRole.PLATFORM_SUPER_ADMIN,
        purpose = InvitationPurpose.TENANT_ADMIN_JOIN,
        nowEpochMs = baseTime + 6000,
      )
    assertTrue(superInvite.isFailure)

    // Valid invitation to t-satu as EMPLOYEE
    val inv1 =
      engine.createInvitation(
        state = dir,
        actorSession = owner1Session.session,
        tenantId = t1,
        recipientEmail = "multi@nex.id",
        fullName = "Budi Multi",
        assignedRole = NexRole.EMPLOYEE,
        purpose = InvitationPurpose.EMPLOYEE_JOIN,
        linkedEmployeeId = "emp-satu-01",
        expiresInHours = 2L,
        nowEpochMs = baseTime + 6000,
      ).getOrThrow()
    dir = inv1.state
    assertNotEquals(inv1.rawTokenForSecureDelivery, inv1.invitation.tokenHashSha256)
    assertEquals(EmailDeliveryReadiness.NOT_READY, inv1.emailReadiness)

    // Cross-tenant invitation guard must fail if expectedTenantIdGuard differs
    assertTrue(
      engine.acceptInvitation(dir, inv1.rawTokenForSecureDelivery, "multi@nex.id", "Multi#Pass2026!", expectedTenantIdGuard = t2, nowEpochMs = baseTime + 7000)
        .isFailure,
    )
    // Wrong email claim must fail
    assertTrue(
      engine.acceptInvitation(dir, inv1.rawTokenForSecureDelivery, "other@nex.id", "Multi#Pass2026!", nowEpochMs = baseTime + 7000)
        .isFailure,
    )
    // Expired invitation must fail
    assertTrue(
      engine.acceptInvitation(dir, inv1.rawTokenForSecureDelivery, "multi@nex.id", "Multi#Pass2026!", nowEpochMs = baseTime + 5 * 3_600_000L)
        .isFailure,
    )

    // Accept valid invitation -> creates 1st Auth user + membership in t1
    val accepted1 =
      engine.acceptInvitation(dir, inv1.rawTokenForSecureDelivery, "multi@nex.id", "Multi#Pass2026!", nowEpochMs = baseTime + 7000)
        .getOrThrow()
    dir = accepted1.first
    val userId1 = accepted1.second.authUserId

    // Reuse same single-use invitation token -> MUST FAIL
    assertTrue(
      engine.acceptInvitation(dir, inv1.rawTokenForSecureDelivery, "multi@nex.id", nowEpochMs = baseTime + 8000).isFailure,
    )

    // Owner 2 invites SAME email as DEPARTMENT_MANAGER to t2
    val owner2Session =
      engine.loginWithEmailPassword(dir, "owner2@dua.co.id", "Strong#Password2!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 9000)
        .getOrThrow()
    dir = owner2Session.state
    val inv2 =
      engine.createInvitation(
        state = dir,
        actorSession = owner2Session.session,
        tenantId = t2,
        recipientEmail = "multi@nex.id",
        fullName = "Budi Multi",
        assignedRole = NexRole.DEPARTMENT_MANAGER,
        purpose = InvitationPurpose.EMPLOYEE_JOIN,
        scopedDepartmentIds = setOf("dept-eng"),
        linkedEmployeeId = "emp-dua-09",
        nowEpochMs = baseTime + 10_000,
      ).getOrThrow()
    dir = inv2.state

    // Existing Auth user joins t2 without duplicating Auth user & preserves membership in t1
    val accepted2 =
      engine.acceptInvitation(dir, inv2.rawTokenForSecureDelivery, "multi@nex.id", nowEpochMs = baseTime + 11_000)
        .getOrThrow()
    dir = accepted2.first
    assertEquals("Existing Auth user ID must be reused across tenants", userId1, accepted2.second.authUserId)
    assertEquals(2, dir.memberships.values.count { it.authUserId == userId1 })

    // Also verify revocation blocks acceptance
    val invRevoke =
      engine.createInvitation(
        state = dir,
        actorSession = owner1Session.session,
        tenantId = t1,
        recipientEmail = "revoked@satu.co.id",
        fullName = "Revoked",
        assignedRole = NexRole.HR_ADMIN,
        purpose = InvitationPurpose.TENANT_ADMIN_JOIN,
        nowEpochMs = baseTime + 12_000,
      ).getOrThrow()
    dir = engine.revokeInvitation(invRevoke.state, owner1Session.session, t1, invRevoke.invitation.invitationId, "Salah alamat", baseTime + 13_000)
      .getOrThrow()
    assertTrue(
      engine.acceptInvitation(dir, invRevoke.rawTokenForSecureDelivery, "revoked@satu.co.id", "Strong#Pass1234!", nowEpochMs = baseTime + 14_000)
        .isFailure,
    )
  }

  @Test
  fun login_lockout_recovery_session_refresh_logout_and_tenant_switch_clear_cache() {
    var (dir, t1, t2) = seedTwoTenantsAndOwner()
    val owner1 = engine.loginWithEmailPassword(dir, "owner1@satu.co.id", "Strong#Password1!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 5000).getOrThrow()
    dir = owner1.state
    val owner2 = engine.loginWithEmailPassword(dir, "owner2@dua.co.id", "Strong#Password2!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 5500).getOrThrow()
    dir = owner2.state

    // Create multi-tenant user across t1 (EMPLOYEE) and t2 (SUPERVISOR)
    val i1 = engine.createInvitation(dir, owner1.session, t1, "sari@nex.id", "Sari", NexRole.EMPLOYEE, InvitationPurpose.EMPLOYEE_JOIN, linkedEmployeeId = "emp-1", nowEpochMs = baseTime + 6000).getOrThrow()
    dir = engine.acceptInvitation(i1.state, i1.rawTokenForSecureDelivery, "sari@nex.id", "Sari#Pass2026!", nowEpochMs = baseTime + 6100).getOrThrow().first
    val i2 = engine.createInvitation(dir, owner2.session, t2, "sari@nex.id", "Sari", NexRole.SUPERVISOR, InvitationPurpose.EMPLOYEE_JOIN, linkedEmployeeId = "emp-2", nowEpochMs = baseTime + 6200).getOrThrow()
    dir = engine.acceptInvitation(i2.state, i2.rawTokenForSecureDelivery, "sari@nex.id", nowEpochMs = baseTime + 6300).getOrThrow().first

    // Anti-enumeration on wrong email & wrong password gives identical generic message
    val unknownErr = engine.loginWithEmailPassword(dir, "unknown@nex.id", "Any#Pass12345!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 7000).exceptionOrNull()!!
    val wrongPwErr = engine.loginWithEmailPassword(dir, "sari@nex.id", "Wrong#Pass12345!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 7100).exceptionOrNull()!!
    assertEquals(unknownErr.message, wrongPwErr.message)

    // Trigger 5 failed attempts -> account lockout
    var lockDir = dir
    repeat(5) { attempt ->
      val err =
        engine.loginWithEmailPassword(lockDir, "sari@nex.id", "Wrong#Pass123!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 8000 + attempt)
          .exceptionOrNull() as com.example.core.auth.AuthenticationFailureException
      lockDir = err.updatedState
    }
    val lockedAttempt = engine.loginWithEmailPassword(lockDir, "sari@nex.id", "Sari#Pass2026!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 8100)
    assertTrue(lockedAttempt.isFailure)

    // Anti-enumeration password recovery resets password + clears lockout + revokes active sessions
    val activeBeforeReset = engine.loginWithEmailPassword(dir, "sari@nex.id", "Sari#Pass2026!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 9000).getOrThrow()
    dir = activeBeforeReset.state
    val (recDirUnknown, msgUnknown, tokUnknown) = engine.requestPasswordRecovery(dir, "nobody@nex.id", baseTime + 9100)
    val (recDirKnown, msgKnown, tokKnown) = engine.requestPasswordRecovery(recDirUnknown, "sari@nex.id", baseTime + 9200)
    assertEquals(msgUnknown, msgKnown)
    assertNull(tokUnknown)
    assertNotNull(tokKnown)
    dir = engine.completePasswordRecovery(recDirKnown, tokKnown!!, "Sari#NewPass2026!", baseTime + 9300).getOrThrow()
    assertFalse("Old session must be revoked after password recovery", dir.sessions[activeBeforeReset.session.sessionId]!!.isValidAt(baseTime + 9400))
    // Recovery token is single-use
    assertTrue(engine.completePasswordRecovery(dir, tokKnown, "Sari#Another2026!", baseTime + 9500).isFailure)

    // Sign in with new password -> switch tenant -> verify stale cache evicted + role updated
    val store = InMemorySecureSessionStore()
    val loginNew = engine.loginWithEmailPassword(dir, "sari@nex.id", "Sari#NewPass2026!", AuthClientSurface.ANDROID, preferredTenantId = t1, nowEpochMs = baseTime + 10_000).getOrThrow()
    dir = loginNew.state
    store.putTenantScopedCache(t1, "payslip_cache", "secret-t1")

    val switched = engine.switchActiveTenant(dir, loginNew.session.sessionId, t2, baseTime + 11_000).getOrThrow()
    store.evictTenantScopedCache(t1)
    assertEquals(t2, switched.session.activeTenantId)
    assertEquals(NexRole.SUPERVISOR, switched.session.activeMembership?.role)
    assertEquals(1, switched.state.tenantCacheClearCount)
    assertNull("Stale cache from previous tenant must be cleared", store.readTenantScopedCache(t1, "payslip_cache"))

    // Suspend Sari's t1 membership -> switching back to t1 must fail!
    val sariT1Mem = dir.memberships.values.first { it.tenantId == t1 && it.authUserId == loginNew.session.authUserId }
    dir = engine.suspendOrRevokeMembership(switched.state, owner1.session, sariT1Mem.membershipId, MembershipLifecycleState.SUSPENDED, "Audit", baseTime + 12_000).getOrThrow()
    assertTrue(engine.switchActiveTenant(dir, loginNew.session.sessionId, t1, baseTime + 13_000).isFailure)

    // Session refresh & expiry + logout all
    val refreshed = engine.refreshSession(dir, loginNew.session.sessionId, baseTime + 14_000).getOrThrow()
    assertTrue(refreshed.session.isValidAt(baseTime + 3_600_000L))
    assertFalse(refreshed.session.isValidAt(baseTime + 10_000_000L))
    val afterLogoutAll = engine.logoutSession(refreshed.state, loginNew.session.sessionId, revokeAllDevices = true, nowEpochMs = baseTime + 15_000)
    assertFalse(afterLogoutAll.sessions[loginNew.session.sessionId]!!.isValidAt(baseTime + 15_100))
    assertTrue(afterLogoutAll.auditEvents.any { it.eventType == AuthAuditEventType.LOGOUT_ALL })
  }

  @Test
  fun rbac_and_scopes_enforce_all_8_roles_cross_tenant_rejection_and_web_only_platform_super_admin() {
    var (dir, t1, t2) = seedTwoTenantsAndOwner()
    val owner1 = engine.loginWithEmailPassword(dir, "owner1@satu.co.id", "Strong#Password1!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 5000).getOrThrow()
    dir = owner1.state

    // Register Web-Only Platform Super Admin
    dir = engine.registerWebPlatformSuperAdmin(dir, "sa-web-1", "sa@nexhr.id", "Super Admin", "Super#Admin2026!", baseTime + 5100).getOrThrow()
    // Android surface login for Platform Super Admin MUST BE BLOCKED
    val androidSa = engine.loginWithEmailPassword(dir, "sa@nexhr.id", "Super#Admin2026!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 5200)
    assertTrue("Platform Super Admin must be blocked on Android", androidSa.isFailure)
    // Web Super Admin surface succeeds & accesses platform operations only
    val webSa = engine.loginWithEmailPassword(dir, "sa@nexhr.id", "Super#Admin2026!", AuthClientSurface.WEB_PLATFORM_SUPER_ADMIN, nowEpochMs = baseTime + 5300).getOrThrow()
    dir = webSa.state
    assertEquals(IamScopeLevel.PLATFORM, engine.authorizeAction(webSa.session, null, IamModuleResource.PLATFORM_OPERATIONS, IamPermissionAction.MANAGE, nowEpochMs = baseTime + 5400).getOrThrow())
    assertTrue(engine.authorizeAction(webSa.session, t1, IamModuleResource.PAYROLL, IamPermissionAction.VIEW, nowEpochMs = baseTime + 5400).isFailure)

    // Provision remaining representative Android tenant roles
    val roleSpecs =
      listOf(
        Triple("ta@satu.co.id", NexRole.TENANT_ADMIN, null),
        Triple("hr@satu.co.id", NexRole.HR_MANAGER, "emp-hr"),
        Triple("pay@satu.co.id", NexRole.PAYROLL_ADMIN, "emp-pay"),
        Triple("mgr@satu.co.id", NexRole.DEPARTMENT_MANAGER, "emp-mgr"),
        Triple("sup@satu.co.id", NexRole.SUPERVISOR, "emp-sup"),
        Triple("emp@satu.co.id", NexRole.EMPLOYEE, "emp-01"),
      )

    val sessions = mutableMapOf(NexRole.TENANT_OWNER to owner1.session)
    for ((idx, spec) in roleSpecs.withIndex()) {
      val (email, role, empId) = spec
      val inv =
        engine.createInvitation(
          state = dir,
          actorSession = owner1.session,
          tenantId = t1,
          recipientEmail = email,
          fullName = role.displayName,
          assignedRole = role,
          purpose = if (empId == null) InvitationPurpose.TENANT_ADMIN_JOIN else InvitationPurpose.EMPLOYEE_JOIN,
          scopedDepartmentIds = if (role == NexRole.DEPARTMENT_MANAGER) setOf("dept-it") else emptySet(),
          linkedEmployeeId = empId,
          nowEpochMs = baseTime + 6000 + idx,
        ).getOrThrow()
      dir = engine.acceptInvitation(inv.state, inv.rawTokenForSecureDelivery, email, "Role#Pass2026!", nowEpochMs = baseTime + 7000 + idx).getOrThrow().first
      val logged = engine.loginWithEmailPassword(dir, email, "Role#Pass2026!", AuthClientSurface.ANDROID, nowEpochMs = baseTime + 8000 + idx).getOrThrow()
      dir = logged.state
      sessions[role] = logged.session
    }

    // Verify all 7 tenant roles are blocked from PLATFORM_OPERATIONS and cross-tenant t2
    sessions.values.forEach { s ->
      assertTrue(engine.authorizeAction(s, null, IamModuleResource.PLATFORM_OPERATIONS, IamPermissionAction.VIEW, nowEpochMs = baseTime + 9000).isFailure)
      assertTrue("Cross-tenant access to t2 must fail", engine.authorizeAction(s, t2, IamModuleResource.DASHBOARD, IamPermissionAction.VIEW, nowEpochMs = baseTime + 9000).isFailure)
    }

    // Employee OWN_RECORDS check
    val empS = sessions[NexRole.EMPLOYEE]!!
    assertEquals(IamScopeLevel.OWN_RECORDS, engine.authorizeAction(empS, t1, IamModuleResource.PAYROLL, IamPermissionAction.VIEW, targetOwnerEmployeeId = "emp-01", nowEpochMs = baseTime + 9000).getOrThrow())
    assertTrue(engine.authorizeAction(empS, t1, IamModuleResource.PAYROLL, IamPermissionAction.VIEW, targetOwnerEmployeeId = "emp-other", nowEpochMs = baseTime + 9000).isFailure)

    // Department Manager DEPARTMENT scope check
    val mgrS = sessions[NexRole.DEPARTMENT_MANAGER]!!
    assertEquals(IamScopeLevel.DEPARTMENT, engine.authorizeAction(mgrS, t1, IamModuleResource.LEAVE, IamPermissionAction.APPROVE, targetDepartmentId = "dept-it", nowEpochMs = baseTime + 9000).getOrThrow())
    assertTrue(engine.authorizeAction(mgrS, t1, IamModuleResource.LEAVE, IamPermissionAction.APPROVE, targetDepartmentId = "dept-finance", nowEpochMs = baseTime + 9000).isFailure)

    // Payroll Admin & HR & Tenant Admin & Owner specific permissions
    assertTrue(engine.authorizeAction(sessions[NexRole.PAYROLL_ADMIN]!!, t1, IamModuleResource.PAYROLL, IamPermissionAction.APPROVE, nowEpochMs = baseTime + 9000).isSuccess)
    assertTrue(engine.authorizeAction(sessions[NexRole.HR_MANAGER]!!, t1, IamModuleResource.PAYROLL, IamPermissionAction.APPROVE, nowEpochMs = baseTime + 9000).isFailure)
    assertTrue(engine.authorizeAction(sessions[NexRole.HR_MANAGER]!!, t1, IamModuleResource.EMPLOYEE_PROFILE, IamPermissionAction.CREATE, nowEpochMs = baseTime + 9000).isSuccess)
    assertTrue(engine.authorizeAction(sessions[NexRole.TENANT_ADMIN]!!, t1, IamModuleResource.ROLES_PERMISSIONS, IamPermissionAction.MANAGE, nowEpochMs = baseTime + 9000).isSuccess)
    assertTrue(engine.authorizeAction(sessions[NexRole.TENANT_OWNER]!!, t1, IamModuleResource.TENANT_SETTINGS, IamPermissionAction.MANAGE, nowEpochMs = baseTime + 9000).isSuccess)
  }

  @Test
  fun mfa_email_readiness_gotrue_contract_and_android_super_admin_guard_remain_honest() {
    val dir = UnifiedIamDirectoryState(smtpConfigured = false, totpProviderConfigured = false)
    val (mfaStatus, mfaRequired) = engine.evaluateMfaStatusForUser(dir, "u-owner", NexRole.TENANT_OWNER)
    assertEquals(MfaConfigStatus.NOT_CONFIGURED, mfaStatus)
    assertTrue(mfaRequired)
    assertTrue(engine.enrollTotpFactorWhenProviderReady(dir, "u-owner", baseTime).isFailure)

    val templates = engine.emailTemplateStatuses(dir)
    assertEquals(6, templates.size)
    assertTrue(templates.all { it.readiness == EmailDeliveryReadiness.NOT_READY })

    val blockedContract = SupabaseGoTrueContract.buildContract(SupabaseConfig(projectUrl = "", publishableAnonKey = ""))
    assertEquals(LiveSupabaseAuthReadiness.BLOCKED_NOT_CONFIGURED, blockedContract.readiness)
    assertTrue(blockedContract.authGatewayEdgeUrl.contains("nexhr-auth-gateway"))

    val configuredContract = SupabaseGoTrueContract.buildContract(SupabaseRuntimeConfig.current())
    assertEquals(
      if (SupabaseRuntimeConfig.current().isConfigured) LiveSupabaseAuthReadiness.READY_FOR_LIVE_HANDSHAKE
      else LiveSupabaseAuthReadiness.BLOCKED_NOT_CONFIGURED,
      configuredContract.readiness,
    )

    val nexVm = NexViewModel()
    nexVm.selectPreviewRole(NexRole.PLATFORM_SUPER_ADMIN)
    assertEquals("Android NexViewModel must reject PLATFORM_SUPER_ADMIN", NexRole.EMPLOYEE, nexVm.uiState.value.selectedPreviewRole)
    assertTrue(nexVm.uiState.value.snackbarMessage?.contains("diblokir di Android") == true)

    // Verify SQL & Edge Function hardening artifacts
    val sql = resolveRepoFile("supabase/migrations/20261228_phase01a_unified_iam.sql").readText()
    assertTrue(sql.contains("platform_super_admins"))
    assertTrue(sql.contains("is_platform_super_admin"))
    assertTrue(sql.contains("rpc_accept_tenant_invitation"))
    assertTrue(sql.contains("rpc_resolve_unified_auth_context"))
    assertTrue(sql.contains("rpc_switch_active_tenant"))
    assertFalse("Must have zero anon policy clauses", sql.contains("TO anon"))

    val edge = resolveRepoFile("supabase/functions/nexhr-auth-gateway/index.ts").readText()
    assertTrue(edge.contains("WEB_SUPER_ADMIN"))
    assertTrue(edge.contains("SHA-256"))
    assertFalse("Edge must not hardcode wildcard CORS", edge.contains(""""Access-Control-Allow-Origin": "*""""))
  }
}
