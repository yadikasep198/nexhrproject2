package com.example

import com.example.core.model.NexRole
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.tenant.lifecycle.data.PreviewTenantLifecycleRepository
import com.example.feature.tenant.lifecycle.domain.ClosureRequestStatus
import com.example.feature.tenant.lifecycle.domain.CompanyRegistrationRequest
import com.example.feature.tenant.lifecycle.domain.LifecycleActorClass
import com.example.feature.tenant.lifecycle.domain.LifecycleTransitionCommand
import com.example.feature.tenant.lifecycle.domain.OnboardingStepCode
import com.example.feature.tenant.lifecycle.domain.ProvisioningStatus
import com.example.feature.tenant.lifecycle.domain.RegistrationStatus
import com.example.feature.tenant.lifecycle.domain.SuspensionReason
import com.example.feature.tenant.lifecycle.domain.TenantCapability
import com.example.feature.tenant.lifecycle.domain.TenantExportCategory
import com.example.feature.tenant.lifecycle.domain.TenantExportJobStatus
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleState
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleStateMachine
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase10CTenantLifecycleTest {

  private fun ownerContext(tenantId: String = PreviewTenantLifecycleRepository.DEFAULT_PRIMARY_TENANT_ID) =
    TenantContext(
      tenantId = tenantId,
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

  private fun adminContext(tenantId: String = PreviewTenantLifecycleRepository.DEFAULT_PRIMARY_TENANT_ID) =
    TenantContext(
      tenantId = tenantId,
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

  private fun validRegistration(
    key: String = "reg-key-2026-0001",
    legalName: String = "PT Karya Digital Mandiri",
    email: String = "owner@karyadigital.co.id",
  ) = CompanyRegistrationRequest(
    idempotencyKey = key,
    legalName = legalName,
    displayName = "Karya Digital",
    businessEmail = email,
    businessPhone = "+6281234567890",
    companyAddress = "Jl. Sudirman Kav. 52, Jakarta Selatan",
    businessSector = "Teknologi Informasi",
    companySizeTier = "51-200",
    contactPersonName = "Budi Santoso",
    contactPersonTitle = "Direktur Utama",
  )

  @Test
  fun registration_creates_unverified_record_not_active_tenant() = runBlocking {
    val repo = PreviewTenantLifecycleRepository()
    val res = repo.registerCompany(validRegistration())
    assertTrue(res.isSuccess)
    val record = res.getOrThrow()
    assertEquals(RegistrationStatus.VERIFICATION_PENDING, record.status)
    assertNull(record.provisionedTenantId)

    val replay = repo.registerCompany(validRegistration())
    assertTrue(replay.isSuccess)
    assertEquals(record.id, replay.getOrThrow().id)
  }

  @Test
  fun duplicate_registration_rejected_by_email_or_normalized_legal_name() = runBlocking {
    val repo = PreviewTenantLifecycleRepository()
    assertTrue(repo.registerCompany(validRegistration(key = "reg-key-unique-01")).isSuccess)

    val dupEmail =
      repo.registerCompany(
        validRegistration(
          key = "reg-key-unique-02",
          legalName = "PT Berbeda Sekali",
          email = "OWNER@KARYADIGITAL.CO.ID",
        )
      )
    assertTrue(dupEmail.isFailure)

    val dupName =
      repo.registerCompany(
        validRegistration(
          key = "reg-key-unique-03",
          legalName = "  pt   karya   digital  mandiri ",
          email = "lain@berbeda.co.id",
        )
      )
    assertTrue(dupName.isFailure)
  }

  @Test
  fun unverified_registration_cannot_verify_with_false_token_or_provision() = runBlocking {
    val repo = PreviewTenantLifecycleRepository()
    val reg = repo.registerCompany(validRegistration()).getOrThrow()

    assertTrue(repo.verifyRegistrationEmail(reg.id, serverVerifiedToken = false).isFailure)

    val blockedProv =
      repo.provisionTenantIdempotent(
        idempotencyKey = "prov-key-blocked-01",
        registrationId = reg.id,
        slug = "karya-digital",
        legalName = reg.legalName,
        displayName = reg.displayName,
        ownerUserId = "usr-karya-owner",
      )
    assertTrue(blockedProv.isFailure)
  }

  @Test
  fun idempotent_provisioning_handles_partial_failure_retry_and_owner_separation() = runBlocking {
    val repo = PreviewTenantLifecycleRepository()
    val reg = repo.registerCompany(validRegistration()).getOrThrow()
    val verified = repo.verifyRegistrationEmail(reg.id, serverVerifiedToken = true).getOrThrow()
    assertEquals(RegistrationStatus.VERIFIED, verified.status)

    val firstAttempt =
      repo.provisionTenantIdempotent(
        idempotencyKey = "prov-key-retry-001",
        registrationId = reg.id,
        slug = "karya-digital",
        legalName = reg.legalName,
        displayName = reg.displayName,
        ownerUserId = "usr-karya-owner",
        templateCode = "tech_startup",
        simulatePartialFailureOnce = true,
      ).getOrThrow()
    assertEquals(ProvisioningStatus.PARTIAL_FAILURE, firstAttempt.status)
    assertEquals(1, firstAttempt.attemptCount)

    val retry =
      repo.provisionTenantIdempotent(
        idempotencyKey = "prov-key-retry-001",
        registrationId = reg.id,
        slug = "karya-digital",
        legalName = reg.legalName,
        displayName = reg.displayName,
        ownerUserId = "usr-karya-owner",
        templateCode = "tech_startup",
        simulatePartialFailureOnce = true,
      ).getOrThrow()
    assertEquals(ProvisioningStatus.COMPLETED, retry.status)
    assertEquals(firstAttempt.tenantId, retry.tenantId)
    assertEquals(2, retry.attemptCount)
    assertFalse(retry.isIdempotentReplay)

    val replay =
      repo.provisionTenantIdempotent(
        idempotencyKey = "prov-key-retry-001",
        registrationId = reg.id,
        slug = "karya-digital",
        legalName = reg.legalName,
        displayName = reg.displayName,
        ownerUserId = "usr-karya-owner",
      ).getOrThrow()
    assertTrue(replay.isIdempotentReplay)
    assertEquals(retry.tenantId, replay.tenantId)

    val newCtx = ownerContext(retry.tenantId!!).copy(actorUserId = "usr-karya-owner")
    val snap = repo.loadLifecycleSnapshot(newCtx).getOrThrow()
    assertEquals(TenantLifecycleState.ACTIVATION_PENDING, snap.currentState)
    assertFalse(snap.primaryOwner.isEmployeeProfileLinked)
    assertFalse(snap.primaryOwner.requiresAttendanceObligation)
    assertEquals(10, snap.onboarding.totalCount)
    assertEquals(0, snap.onboarding.completedCount)
  }

  @Test
  fun last_primary_owner_removal_is_blocked() {
    assertTrue(
      TenantLifecycleStateMachine.validateLastOwnerRemoval(
        activePrimaryOwnersCount = 1,
        targetIsPrimaryOwner = true,
      ).isFailure
    )
    assertTrue(
      TenantLifecycleStateMachine.validateLastOwnerRemoval(
        activePrimaryOwnersCount = 2,
        targetIsPrimaryOwner = true,
      ).isSuccess
    )
    assertTrue(
      TenantLifecycleStateMachine.validateLastOwnerRemoval(
        activePrimaryOwnersCount = 1,
        targetIsPrimaryOwner = false,
      ).isSuccess
    )
  }

  @Test
  fun onboarding_supports_save_resume_and_optional_editable_templates() = runBlocking {
    val repo = PreviewTenantLifecycleRepository()
    val ctx = adminContext()
    val initial = repo.loadLifecycleSnapshot(ctx).getOrThrow().onboarding
    assertEquals(6, initial.completedCount)
    assertEquals(10, initial.totalCount)
    assertEquals(60, initial.completionPercent)

    val afterTemplate = repo.applyIndustryTemplate(ctx, "manufacturing").getOrThrow()
    assertEquals("manufacturing", afterTemplate.appliedTemplateCode)
    assertEquals(6, afterTemplate.completedCount) // never wipes completed steps

    val updated =
      repo.updateOnboardingStep(ctx, OnboardingStepCode.POSITIONS_LEVELS, true, "Level L1-L5 siap")
        .getOrThrow()
    assertEquals(7, updated.completedCount)
    assertEquals(70, updated.completionPercent)
  }

  @Test
  fun full_11_state_lifecycle_transition_path_is_valid() {
    var state = TenantLifecycleState.REGISTRATION_PENDING
    var rev = 1
    val steps =
      listOf(
        LifecycleTransitionCommand("t1", TenantLifecycleState.VERIFICATION_PENDING, rev++, LifecycleActorClass.PUBLIC_APPLICANT, "app-1", "Registrasi lengkap masuk"),
        LifecycleTransitionCommand("t1", TenantLifecycleState.ACTIVATION_PENDING, rev++, LifecycleActorClass.SYSTEM_BILLING_SERVER, "sys-1", "Email diverifikasi server", emailVerified = true),
        LifecycleTransitionCommand("t1", TenantLifecycleState.TRIAL, rev++, LifecycleActorClass.SYSTEM_BILLING_SERVER, "sys-1", "Provisioning atomik selesai", provisioningCompleted = true),
        LifecycleTransitionCommand("t1", TenantLifecycleState.ACTIVE, rev++, LifecycleActorClass.SYSTEM_BILLING_SERVER, "sys-1", "Langganan aktif terverifikasi"),
        LifecycleTransitionCommand("t1", TenantLifecycleState.PAYMENT_RESTRICTED, rev++, LifecycleActorClass.SYSTEM_BILLING_SERVER, "sys-1", "Tagihan melewati grace period"),
        LifecycleTransitionCommand("t1", TenantLifecycleState.ACTIVE, rev++, LifecycleActorClass.SYSTEM_BILLING_SERVER, "sys-1", "Pembayaran dikonfirmasi webhook", paymentVerifiedByServer = true),
        LifecycleTransitionCommand("t1", TenantLifecycleState.SUSPENDED, rev++, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, "web-sa-1", "Penangguhan administratif sementara", suspensionReason = SuspensionReason.ADMINISTRATIVE_REQUEST),
        LifecycleTransitionCommand("t1", TenantLifecycleState.REACTIVATION_PENDING, rev++, LifecycleActorClass.TENANT_OWNER, "own-1", "Owner mengajukan reaktivasi tenant"),
        LifecycleTransitionCommand("t1", TenantLifecycleState.ACTIVE, rev++, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, "web-sa-1", "Audit reaktivasi disetujui"),
        LifecycleTransitionCommand("t1", TenantLifecycleState.CLOSURE_PENDING, rev++, LifecycleActorClass.TENANT_OWNER, "own-1", "Pengakhiran layanan oleh Owner", reAuthenticated = true),
        LifecycleTransitionCommand("t1", TenantLifecycleState.CLOSED, rev++, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, "web-sa-1", "Masa tenggang 30 hari selesai", legalHoldCleared = true),
        LifecycleTransitionCommand("t1", TenantLifecycleState.ARCHIVED, rev, LifecycleActorClass.SYSTEM_BILLING_SERVER, "sys-1", "Arsip retensi jangka panjang"),
      )

    var checkRev = 1
    steps.forEach { cmd ->
      val res = TenantLifecycleStateMachine.validateTransition(state, checkRev, cmd)
      assertTrue("Failed ${state} -> ${cmd.targetState}: ${res.exceptionOrNull()?.message}", res.isSuccess)
      state = cmd.targetState
      checkRev++
    }
    assertEquals(TenantLifecycleState.ARCHIVED, state)
  }

  @Test
  fun illegal_unauthorized_and_guard_violating_transitions_are_rejected() {
    // Skip states directly ACTIVE -> ARCHIVED
    assertTrue(
      TenantLifecycleStateMachine.validateTransition(
        TenantLifecycleState.ACTIVE,
        4,
        LifecycleTransitionCommand("t1", TenantLifecycleState.ARCHIVED, 4, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, "sa", "Langsung arsip tidak sah"),
      ).isFailure
    )
    // Owner cannot self-suspend
    assertTrue(
      TenantLifecycleStateMachine.validateTransition(
        TenantLifecycleState.ACTIVE,
        4,
        LifecycleTransitionCommand("t1", TenantLifecycleState.SUSPENDED, 4, LifecycleActorClass.TENANT_OWNER, "own", "Coba suspend mandiri", suspensionReason = SuspensionReason.ADMINISTRATIVE_REQUEST),
      ).isFailure
    )
    // Missing suspension reason
    assertTrue(
      TenantLifecycleStateMachine.validateTransition(
        TenantLifecycleState.ACTIVE,
        4,
        LifecycleTransitionCommand("t1", TenantLifecycleState.SUSPENDED, 4, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, "sa", "Suspend tanpa kode alasan"),
      ).isFailure
    )
    // Unverified payment reactivation
    assertTrue(
      TenantLifecycleStateMachine.validateTransition(
        TenantLifecycleState.PAYMENT_RESTRICTED,
        5,
        LifecycleTransitionCommand("t1", TenantLifecycleState.ACTIVE, 5, LifecycleActorClass.SYSTEM_BILLING_SERVER, "sys", "Aktivasi tanpa verifikasi bayar", paymentVerifiedByServer = false),
      ).isFailure
    )
    // Legal hold blocks CLOSED
    assertTrue(
      TenantLifecycleStateMachine.validateTransition(
        TenantLifecycleState.CLOSURE_PENDING,
        6,
        LifecycleTransitionCommand("t1", TenantLifecycleState.CLOSED, 6, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, "sa", "Tutup saat legal hold aktif", legalHoldCleared = false),
      ).isFailure
    )
  }

  @Test
  fun suspension_restricts_capabilities_without_deleting_data() {
    val paymentRestricted =
      TenantLifecycleStateMachine.restrictedCapabilities(
        TenantLifecycleState.SUSPENDED,
        SuspensionReason.PAYMENT_RESTRICTION,
      )
    assertTrue(TenantCapability.PAYROLL_PROCESSING in paymentRestricted)
    assertFalse(TenantCapability.READ_HISTORICAL_DATA in paymentRestricted)
    assertFalse(TenantCapability.DATA_EXPORT in paymentRestricted)

    val securitySuspended =
      TenantLifecycleStateMachine.restrictedCapabilities(
        TenantLifecycleState.SUSPENDED,
        SuspensionReason.SECURITY_INCIDENT,
      )
    assertTrue(TenantCapability.DATA_EXPORT in securitySuspended)
    assertFalse(TenantCapability.SECURITY_AUDIT_VIEW in securitySuspended)
  }

  @Test
  fun closure_enters_grace_period_without_hard_delete_and_supports_cancel() = runBlocking {
    val repo = PreviewTenantLifecycleRepository()
    val owner = ownerContext()
    val admin = adminContext()

    // Admin cannot close tenant
    assertTrue(repo.requestTenantClosure(admin, "Admin mencoba menutup tenant", reAuthenticated = true).isFailure)
    // Owner without re-auth cannot close
    assertTrue(repo.requestTenantClosure(owner, "Owner lupa re-autentikasi", reAuthenticated = false).isFailure)

    val closure =
      repo.requestTenantClosure(owner, "Konsolidasi entitas grup 2027", reAuthenticated = true, hasActiveLegalHold = false)
        .getOrThrow()
    assertEquals(ClosureRequestStatus.CONFIRMED_GRACE_PERIOD, closure.status)
    assertEquals(30, closure.gracePeriodDays)

    val duringGrace = repo.loadLifecycleSnapshot(owner).getOrThrow()
    assertEquals(TenantLifecycleState.CLOSURE_PENDING, duringGrace.currentState)
    assertTrue(duringGrace.events.isNotEmpty())
    assertTrue(duringGrace.exportJobs.isNotEmpty()) // historical data preserved

    val cancelled = repo.cancelClosureRequest(owner, closure.id, "Batal tutup atas keputusan direksi").getOrThrow()
    assertEquals(ClosureRequestStatus.CANCELLED, cancelled.status)
    assertEquals(TenantLifecycleState.ACTIVE, repo.loadLifecycleSnapshot(owner).getOrThrow().currentState)
  }

  @Test
  fun data_export_enforces_checksum_private_path_and_owner_only_payroll() = runBlocking {
    val repo = PreviewTenantLifecycleRepository()
    val owner = ownerContext()
    val admin = adminContext()

    // Admin blocked from PAYROLL export
    assertTrue(repo.createExportJob(admin, TenantExportCategory.PAYROLL).isFailure)

    // Owner allowed for PAYROLL export
    val payrollExport = repo.createExportJob(owner, TenantExportCategory.PAYROLL).getOrThrow()
    assertEquals(TenantExportJobStatus.READY, payrollExport.status)
    assertTrue(payrollExport.privateStoragePath!!.startsWith("tenants/${owner.tenantId}/exports/"))
    assertEquals(64, payrollExport.sha256Checksum!!.length)

    // Admin allowed for non-payroll category
    val empExport = repo.createExportJob(admin, TenantExportCategory.EMPLOYEES).getOrThrow()
    assertNotEquals(payrollExport.sha256Checksum, empExport.sha256Checksum)

    // All 9 categories defined
    assertEquals(9, TenantExportCategory.entries.size)
  }

  @Test
  fun cross_tenant_isolation_and_owner_recovery_scoping() = runBlocking {
    val repo = PreviewTenantLifecycleRepository()
    val owner = ownerContext()
    val foreignId = PreviewTenantLifecycleRepository.FOREIGN_TENANT_ID

    val ownSnap = repo.loadLifecycleSnapshot(owner).getOrThrow()
    assertTrue(ownSnap.events.none { it.tenantId == foreignId })
    assertTrue(ownSnap.recoveryRequests.none { it.tenantId == foreignId })
    assertTrue(ownSnap.closureRequests.none { it.tenantId == foreignId })
    assertTrue(ownSnap.exportJobs.none { it.tenantId == foreignId })

    // Transition targeting foreign tenant denied
    val crossCmd =
      LifecycleTransitionCommand(
        tenantId = foreignId,
        targetState = TenantLifecycleState.REACTIVATION_PENDING,
        expectedRevision = 2,
        actorClass = LifecycleActorClass.TENANT_OWNER,
        actorUserId = owner.actorUserId,
        reason = "Percobaan lintas tenant tidak sah",
      )
    assertTrue(repo.transitionLifecycle(owner, crossCmd).isFailure)

    // Recovery ticket scoped to caller tenant
    val rec = repo.requestOwnerRecovery(owner, "backup.owner@nexhr-demo.local", "Kehilangan perangkat MFA utama", "doc-akta-01").getOrThrow()
    assertEquals(owner.tenantId, rec.tenantId)
    assertEquals(1, repo.loadLifecycleSnapshot(owner).getOrThrow().recoveryRequests.size)
  }

  @Test
  fun concurrent_lifecycle_transitions_allow_only_one_winner() = runBlocking {
    val repo = PreviewTenantLifecycleRepository()
    val owner = ownerContext()
    val initialRev = repo.loadLifecycleSnapshot(owner).getOrThrow().revisionNumber

    val d1 =
      async {
        repo.transitionLifecycle(
          owner,
          LifecycleTransitionCommand(
            tenantId = owner.tenantId,
            targetState = TenantLifecycleState.CLOSURE_PENDING,
            expectedRevision = initialRev,
            actorClass = LifecycleActorClass.TENANT_OWNER,
            actorUserId = owner.actorUserId,
            reason = "Transisi konkuren pertama 1",
            reAuthenticated = true,
          ),
        )
      }
    val d2 =
      async {
        repo.transitionLifecycle(
          owner,
          LifecycleTransitionCommand(
            tenantId = owner.tenantId,
            targetState = TenantLifecycleState.CLOSURE_PENDING,
            expectedRevision = initialRev,
            actorClass = LifecycleActorClass.TENANT_OWNER,
            actorUserId = owner.actorUserId,
            reason = "Transisi konkuren kedua 2",
            reAuthenticated = true,
          ),
        )
      }

    val r1 = d1.await()
    val r2 = d2.await()
    val successes = listOf(r1, r2).count { it.isSuccess }
    val failures = listOf(r1, r2).count { it.isFailure }
    assertEquals(1, successes)
    assertEquals(1, failures)
  }

  @Test
  fun migration_sql_defines_all_11_states_8_tables_rls_and_hardened_rpcs() {
    val sqlFile = File("supabase/migrations/20261228_phase10c_tenant_lifecycle.sql")
    assertTrue("Migration file not found at ${sqlFile.absolutePath}", sqlFile.exists())
    val sql = sqlFile.readText()

    TenantLifecycleState.entries.forEach { st ->
      assertTrue("Missing state ${st.name}", sql.contains("'${st.name}'"))
    }
    listOf(
      "tenant_registrations",
      "tenant_provisioning_jobs",
      "tenant_lifecycle_events",
      "tenant_onboarding_steps",
      "tenant_owner_recovery_requests",
      "tenant_closure_requests",
      "tenant_export_jobs",
      "platform_support_access_grants",
    ).forEach { tbl ->
      assertTrue("Missing table $tbl", sql.contains("CREATE TABLE IF NOT EXISTS public.$tbl"))
    }

    assertTrue(sql.contains("ENABLE ROW LEVEL SECURITY"))
    assertTrue(sql.contains("WITH CHECK"))
    assertTrue(sql.contains("rpc_provision_tenant_idempotent"))
    assertTrue(sql.contains("rpc_transition_tenant_lifecycle"))
    assertTrue(sql.contains("rpc_transfer_tenant_ownership"))
    assertTrue(sql.contains("TO service_role"))
    assertTrue(sql.contains("is_employee_profile_linked"))
    assertTrue(sql.contains("requires_attendance_obligation"))
    assertTrue(sql.contains("has_active_legal_hold"))
    assertNotNull(sql)
  }
}
