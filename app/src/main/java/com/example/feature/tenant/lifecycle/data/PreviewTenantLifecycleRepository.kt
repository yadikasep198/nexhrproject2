package com.example.feature.tenant.lifecycle.data

import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.lifecycle.domain.ClosureRequestStatus
import com.example.feature.tenant.lifecycle.domain.CompanyRegistrationRecord
import com.example.feature.tenant.lifecycle.domain.CompanyRegistrationRequest
import com.example.feature.tenant.lifecycle.domain.IndustryTemplate
import com.example.feature.tenant.lifecycle.domain.LifecycleActorClass
import com.example.feature.tenant.lifecycle.domain.LifecycleTransitionCommand
import com.example.feature.tenant.lifecycle.domain.OnboardingProgressSummary
import com.example.feature.tenant.lifecycle.domain.OnboardingStepCode
import com.example.feature.tenant.lifecycle.domain.OnboardingStepItem
import com.example.feature.tenant.lifecycle.domain.OwnerRecoveryRequest
import com.example.feature.tenant.lifecycle.domain.ProvisioningStatus
import com.example.feature.tenant.lifecycle.domain.RecoveryRequestStatus
import com.example.feature.tenant.lifecycle.domain.RegistrationStatus
import com.example.feature.tenant.lifecycle.domain.SuspensionReason
import com.example.feature.tenant.lifecycle.domain.TenantClosureRequest
import com.example.feature.tenant.lifecycle.domain.TenantExportCategory
import com.example.feature.tenant.lifecycle.domain.TenantExportJob
import com.example.feature.tenant.lifecycle.domain.TenantExportJobStatus
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleEvent
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleRepository
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleSnapshot
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleState
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleStateMachine
import com.example.feature.tenant.lifecycle.domain.TenantOwnerLink
import com.example.feature.tenant.lifecycle.domain.TenantProvisioningJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/**
 * In-memory tenant-isolated repository for Phase 10C SaaS Tenant Lifecycle Management.
 * Mirrors the exact invariants, optimistic locking, idempotency, and RBAC rules of
 * `20261228_phase10c_tenant_lifecycle.sql`.
 *
 * Live Supabase execution (Auth verification emails, service-role RPC provisioning,
 * signed private Storage export URLs, billing gateway webhooks) remains BLOCKED pending
 * backend provisioning and credentials.
 */
class PreviewTenantLifecycleRepository(
  private val primaryTenantId: String = DEFAULT_PRIMARY_TENANT_ID,
) : TenantLifecycleRepository {

  private val mutex = Mutex()
  private val idCounter = AtomicInteger(100)

  private data class TenantRecord(
    val tenantId: String,
    val slug: String,
    val legalName: String,
    val displayName: String,
    val state: TenantLifecycleState,
    val revisionNumber: Int,
    val activeSuspensionReason: SuspensionReason? = null,
    val primaryOwner: TenantOwnerLink,
    val appliedTemplateCode: String? = null,
    val onboardingSteps: MutableMap<OnboardingStepCode, OnboardingStepItem>,
  )

  private val registrations = mutableListOf<CompanyRegistrationRecord>()
  private val provisioningJobs = mutableMapOf<String, TenantProvisioningJob>()
  private val simulatedFailureConsumedKeys = mutableSetOf<String>()
  private val tenants = mutableMapOf<String, TenantRecord>()
  private val eventsByTenant = mutableMapOf<String, MutableList<TenantLifecycleEvent>>()
  private val processedTransitionKeys = mutableSetOf<String>()
  private val recoveryRequestsByTenant = mutableMapOf<String, MutableList<OwnerRecoveryRequest>>()
  private val closureRequestsByTenant = mutableMapOf<String, MutableList<TenantClosureRequest>>()
  private val exportJobsByTenant = mutableMapOf<String, MutableList<TenantExportJob>>()

  private val availableTemplates: List<IndustryTemplate> =
    listOf(
      IndustryTemplate(
        code = "tech_startup",
        name = "Startup Teknologi / SaaS",
        sector = "Teknologi Informasi",
        suggestedDepartments = listOf("Engineering", "Product", "Growth", "People & Finance"),
      ),
      IndustryTemplate(
        code = "retail_multi_branch",
        name = "Ritel Multi-Cabang",
        sector = "Perdagangan Ritel",
        suggestedDepartments = listOf("Operasional Toko", "Supply Chain", "Merchandising", "HR & Payroll"),
      ),
      IndustryTemplate(
        code = "manufacturing",
        name = "Manufaktur & Shift",
        sector = "Industri Manufaktur",
        suggestedDepartments = listOf("Produksi", "QA/QC", "K3 & Maintenance", "HRGA"),
      ),
    )

  init {
    seedPrimaryTenant()
    seedIsolatedForeignTenant()
  }

  private fun seedPrimaryTenant() {
    val completedSteps =
      setOf(
        OnboardingStepCode.COMPANY_PROFILE,
        OnboardingStepCode.BRANCHES_LOCATIONS,
        OnboardingStepCode.ORG_STRUCTURE,
        OnboardingStepCode.DEPARTMENTS_DIVISIONS,
        OnboardingStepCode.WORK_SCHEDULES,
        OnboardingStepCode.COMPANY_POLICIES,
      )
    val stepsMap =
      OnboardingStepCode.entries.associateWith { code ->
        OnboardingStepItem(
          code = code,
          isCompleted = code in completedSteps,
          templateCode = "tech_startup",
          note = if (code in completedSteps) "Data awal tersimpan" else null,
          updatedAtLabel = "2026-12-27 10:00 WIB",
        )
      }.toMutableMap()

    tenants[primaryTenantId] =
      TenantRecord(
        tenantId = primaryTenantId,
        slug = "nexhr-nusantara",
        legalName = "PT NexHR Nusantara",
        displayName = "NexHR Nusantara",
        state = TenantLifecycleState.ACTIVE,
        revisionNumber = 4,
        primaryOwner =
          TenantOwnerLink(
            userId = "usr-owner-01",
            isPrimary = true,
            isEmployeeProfileLinked = false,
            requiresAttendanceObligation = false,
          ),
        appliedTemplateCode = "tech_startup",
        onboardingSteps = stepsMap,
      )

    eventsByTenant[primaryTenantId] =
      mutableListOf(
        TenantLifecycleEvent(
          id = "evt-seed-1",
          tenantId = primaryTenantId,
          fromState = TenantLifecycleState.REGISTRATION_PENDING,
          toState = TenantLifecycleState.VERIFICATION_PENDING,
          actorUserId = "applicant-seed",
          actorClass = LifecycleActorClass.PUBLIC_APPLICANT,
          reason = "Registrasi awal perusahaan diterima",
          revisionNumber = 1,
          createdAtLabel = "2026-12-10 09:00 WIB",
        ),
        TenantLifecycleEvent(
          id = "evt-seed-2",
          tenantId = primaryTenantId,
          fromState = TenantLifecycleState.VERIFICATION_PENDING,
          toState = TenantLifecycleState.ACTIVATION_PENDING,
          actorUserId = "sys-auth-verify",
          actorClass = LifecycleActorClass.SYSTEM_BILLING_SERVER,
          reason = "Verifikasi email bisnis selesai",
          revisionNumber = 2,
          createdAtLabel = "2026-12-10 09:15 WIB",
        ),
        TenantLifecycleEvent(
          id = "evt-seed-3",
          tenantId = primaryTenantId,
          fromState = TenantLifecycleState.ACTIVATION_PENDING,
          toState = TenantLifecycleState.TRIAL,
          actorUserId = "sys-provisioner",
          actorClass = LifecycleActorClass.SYSTEM_BILLING_SERVER,
          reason = "Provisioning awal selesai, masa trial dimulai",
          revisionNumber = 3,
          createdAtLabel = "2026-12-10 09:16 WIB",
        ),
        TenantLifecycleEvent(
          id = "evt-seed-4",
          tenantId = primaryTenantId,
          fromState = TenantLifecycleState.TRIAL,
          toState = TenantLifecycleState.ACTIVE,
          actorUserId = "sys-billing",
          actorClass = LifecycleActorClass.SYSTEM_BILLING_SERVER,
          reason = "Aktivasi paket komersial terverifikasi (preview)",
          revisionNumber = 4,
          createdAtLabel = "2026-12-15 14:30 WIB",
        ),
      )

    exportJobsByTenant[primaryTenantId] =
      mutableListOf(
        TenantExportJob(
          id = "exp-seed-01",
          tenantId = primaryTenantId,
          requestedByUserId = "usr-owner-01",
          category = TenantExportCategory.COMPANY_PROFILE,
          status = TenantExportJobStatus.READY,
          privateStoragePath = "tenants/$primaryTenantId/exports/company_profile_exp-seed-01.json",
          sha256Checksum =
            TenantLifecycleStateMachine.computeSha256("$primaryTenantId|COMPANY_PROFILE|exp-seed-01"),
          rowCount = 1,
          expiresAtLabel = "2027-01-04 23:59 WIB",
          createdAtLabel = "2026-12-27 11:20 WIB",
        )
      )
  }

  private fun seedIsolatedForeignTenant() {
    val foreignId = FOREIGN_TENANT_ID
    tenants[foreignId] =
      TenantRecord(
        tenantId = foreignId,
        slug = "pt-kompetitor-lain",
        legalName = "PT Kompetitor Terisolasi",
        displayName = "Kompetitor Lain",
        state = TenantLifecycleState.SUSPENDED,
        revisionNumber = 2,
        activeSuspensionReason = SuspensionReason.SECURITY_INCIDENT,
        primaryOwner =
          TenantOwnerLink(
            userId = "usr-foreign-owner",
            isPrimary = true,
            isEmployeeProfileLinked = false,
            requiresAttendanceObligation = false,
          ),
        onboardingSteps =
          OnboardingStepCode.entries.associateWith { code ->
            OnboardingStepItem(code = code, isCompleted = false, updatedAtLabel = "2026-12-01 08:00 WIB")
          }.toMutableMap(),
      )
    eventsByTenant[foreignId] =
      mutableListOf(
        TenantLifecycleEvent(
          id = "evt-foreign-1",
          tenantId = foreignId,
          fromState = TenantLifecycleState.ACTIVE,
          toState = TenantLifecycleState.SUSPENDED,
          actorUserId = "web-super-admin",
          actorClass = LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB,
          suspensionReason = SuspensionReason.SECURITY_INCIDENT,
          reason = "Data terisolasi milik tenant lain",
          revisionNumber = 2,
          createdAtLabel = "2026-12-20 12:00 WIB",
        )
      )
    recoveryRequestsByTenant[foreignId] =
      mutableListOf(
        OwnerRecoveryRequest(
          id = "rec-foreign-1",
          tenantId = foreignId,
          requestedByEmail = "owner@kompetitor.local",
          reason = "Pemulihan rahasia tenant lain",
          evidenceRef = "ticket-ext-99",
          status = RecoveryRequestStatus.UNDER_REVIEW,
          createdAtLabel = "2026-12-21 09:00 WIB",
        )
      )
    closureRequestsByTenant[foreignId] =
      mutableListOf(
        TenantClosureRequest(
          id = "cls-foreign-1",
          tenantId = foreignId,
          requestedByUserId = "usr-foreign-owner",
          reason = "Penutupan rahasia tenant lain",
          status = ClosureRequestStatus.REQUESTED,
          hasActiveLegalHold = true,
          gracePeriodDays = 30,
          graceEndsAtLabel = "2027-01-20",
          retentionNote = "Data rahasia tenant lain tidak boleh bocor.",
          createdAtLabel = "2026-12-21 10:00 WIB",
        )
      )
    exportJobsByTenant[foreignId] =
      mutableListOf(
        TenantExportJob(
          id = "exp-foreign-1",
          tenantId = foreignId,
          requestedByUserId = "usr-foreign-owner",
          category = TenantExportCategory.AUDIT_HISTORY,
          status = TenantExportJobStatus.READY,
          privateStoragePath = "tenants/$foreignId/exports/audit_history_exp-foreign-1.json",
          sha256Checksum =
            TenantLifecycleStateMachine.computeSha256("$foreignId|AUDIT_HISTORY|exp-foreign-1"),
          rowCount = 99,
          expiresAtLabel = "2027-01-10 23:59 WIB",
          createdAtLabel = "2026-12-22 10:00 WIB",
        )
      )
  }

  override suspend fun registerCompany(
    request: CompanyRegistrationRequest,
  ): Result<CompanyRegistrationRecord> =
    mutex.withLock {
      registrations.firstOrNull { it.idempotencyKey == request.idempotencyKey }?.let {
        return@withLock Result.success(it)
      }

      val validation = TenantLifecycleStateMachine.validateRegistration(request, registrations)
      if (validation.isFailure) {
        return@withLock Result.failure(validation.exceptionOrNull()!!)
      }

      val record =
        CompanyRegistrationRecord(
          id = "reg-${idCounter.incrementAndGet()}",
          idempotencyKey = request.idempotencyKey.trim(),
          legalName = request.legalName.trim(),
          displayName = request.displayName.trim(),
          normalizedLegalName = TenantLifecycleStateMachine.normalizeLegalName(request.legalName),
          businessEmail = request.businessEmail.trim(),
          normalizedEmail = request.businessEmail.trim().lowercase(),
          businessPhone = request.businessPhone.trim(),
          companyAddress = request.companyAddress.trim(),
          businessSector = request.businessSector.trim(),
          companySizeTier = request.companySizeTier.trim(),
          contactPersonName = request.contactPersonName.trim(),
          contactPersonTitle = request.contactPersonTitle.trim(),
          status = RegistrationStatus.VERIFICATION_PENDING,
          provisionedTenantId = null,
          nextStepNote =
            "Menunggu verifikasi email bisnis di server Supabase Auth (belum menjadi tenant aktif).",
          createdAtLabel = "2026-12-28 08:00 WIB",
        )
      registrations.add(record)
      Result.success(record)
    }

  override suspend fun verifyRegistrationEmail(
    registrationId: String,
    serverVerifiedToken: Boolean,
  ): Result<CompanyRegistrationRecord> =
    mutex.withLock {
      val idx = registrations.indexOfFirst { it.id == registrationId }
      if (idx == -1) {
        return@withLock Result.failure(NoSuchElementException("Registrasi tidak ditemukan."))
      }
      if (!serverVerifiedToken) {
        return@withLock Result.failure(
          SecurityException("Token verifikasi email server belum valid. Registrasi tidak boleh menjadi tenant aktif.")
        )
      }
      val current = registrations[idx]
      if (current.status == RegistrationStatus.PROVISIONED) {
        return@withLock Result.success(current)
      }
      val updated =
        current.copy(
          status = RegistrationStatus.VERIFIED,
          nextStepNote = "Email bisnis terverifikasi. Siap menjalankan provisioning tenant idempoten.",
        )
      registrations[idx] = updated
      Result.success(updated)
    }

  override suspend fun provisionTenantIdempotent(
    idempotencyKey: String,
    registrationId: String?,
    slug: String,
    legalName: String,
    displayName: String,
    ownerUserId: String,
    templateCode: String?,
    simulatePartialFailureOnce: Boolean,
  ): Result<TenantProvisioningJob> =
    mutex.withLock {
      if (idempotencyKey.trim().length < 8) {
        return@withLock Result.failure(IllegalArgumentException("Idempotency key provisioning tidak valid."))
      }

      val existingJob = provisioningJobs[idempotencyKey]
      if (existingJob != null && existingJob.status == ProvisioningStatus.COMPLETED) {
        return@withLock Result.success(existingJob.copy(isIdempotentReplay = true))
      }

      if (registrationId != null) {
        val reg = registrations.firstOrNull { it.id == registrationId }
        if (reg == null) {
          return@withLock Result.failure(NoSuchElementException("Data registrasi tidak ditemukan."))
        }
        if (reg.status !in setOf(RegistrationStatus.VERIFIED, RegistrationStatus.PROVISIONED)) {
          return@withLock Result.failure(
            IllegalStateException("Email registrasi belum diverifikasi. Provisioning ditolak.")
          )
        }
      }

      val completedSteps = existingJob?.completedSteps?.toMutableSet() ?: mutableSetOf()
      val attemptCount = (existingJob?.attemptCount ?: 0) + 1
      val jobId = existingJob?.jobId ?: "prov-${idCounter.incrementAndGet()}"
      val tenantId = existingJob?.tenantId ?: "tenant-${idCounter.incrementAndGet()}"

      completedSteps.add("tenant_record")
      completedSteps.add("company_profile")

      if (simulatePartialFailureOnce && idempotencyKey !in simulatedFailureConsumedKeys) {
        simulatedFailureConsumedKeys.add(idempotencyKey)
        val partialJob =
          TenantProvisioningJob(
            jobId = jobId,
            idempotencyKey = idempotencyKey,
            registrationId = registrationId,
            tenantId = tenantId,
            ownerUserId = ownerUserId,
            status = ProvisioningStatus.PARTIAL_FAILURE,
            completedSteps = completedSteps.toSet(),
            attemptCount = attemptCount,
            lastError = "Simulasi kegagalan parsial pada langkah owner_role_assignment. Aman untuk retry.",
            isIdempotentReplay = false,
          )
        provisioningJobs[idempotencyKey] = partialJob
        return@withLock Result.success(partialJob)
      }

      completedSteps.add("owner_role_assignment")
      completedSteps.add("onboarding_checklist")
      completedSteps.add("initial_lifecycle_event")

      // Never duplicate tenant record on retry
      if (tenantId !in tenants) {
        val safeTemplate =
          templateCode?.takeIf { code -> availableTemplates.any { it.code == code } }
        tenants[tenantId] =
          TenantRecord(
            tenantId = tenantId,
            slug = slug.trim().lowercase(),
            legalName = legalName.trim(),
            displayName = displayName.trim(),
            state = TenantLifecycleState.ACTIVATION_PENDING,
            revisionNumber = 1,
            primaryOwner =
              TenantOwnerLink(
                userId = ownerUserId.trim(),
                isPrimary = true,
                isEmployeeProfileLinked = false,
                requiresAttendanceObligation = false,
              ),
            appliedTemplateCode = safeTemplate,
            onboardingSteps =
              OnboardingStepCode.entries.associateWith { code ->
                OnboardingStepItem(
                  code = code,
                  isCompleted = false,
                  templateCode = safeTemplate,
                  updatedAtLabel = "2026-12-28 08:05 WIB",
                )
              }.toMutableMap(),
          )
        eventsByTenant[tenantId] =
          mutableListOf(
            TenantLifecycleEvent(
              id = "evt-${idCounter.incrementAndGet()}",
              tenantId = tenantId,
              fromState = TenantLifecycleState.VERIFICATION_PENDING,
              toState = TenantLifecycleState.ACTIVATION_PENDING,
              actorUserId = "sys-provisioner",
              actorClass = LifecycleActorClass.SYSTEM_BILLING_SERVER,
              reason = "Provisioning idempoten selesai (Owner terpisah dari karyawan)",
              revisionNumber = 1,
              idempotencyKey = idempotencyKey,
              createdAtLabel = "2026-12-28 08:05 WIB",
            )
          )
      }

      if (registrationId != null) {
        val idx = registrations.indexOfFirst { it.id == registrationId }
        if (idx >= 0) {
          registrations[idx] =
            registrations[idx].copy(
              status = RegistrationStatus.PROVISIONED,
              provisionedTenantId = tenantId,
              nextStepNote = "Tenant berhasil diprovisikan dan siap diaktifkan.",
            )
        }
      }

      val completedJob =
        TenantProvisioningJob(
          jobId = jobId,
          idempotencyKey = idempotencyKey,
          registrationId = registrationId,
          tenantId = tenantId,
          ownerUserId = ownerUserId,
          status = ProvisioningStatus.COMPLETED,
          completedSteps = completedSteps.toSet(),
          attemptCount = attemptCount,
          lastError = null,
          isIdempotentReplay = false,
        )
      provisioningJobs[idempotencyKey] = completedJob
      Result.success(completedJob)
    }

  override suspend fun loadLifecycleSnapshot(
    context: TenantContext,
  ): Result<TenantLifecycleSnapshot> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.DASHBOARD_VIEW)) {
        return@withLock Result.failure(
          SecurityException("Tidak memiliki izin melihat status siklus hidup tenant.")
        )
      }
      val record =
        tenants[context.tenantId]
          ?: return@withLock Result.failure(
            NoSuchElementException("Tenant ${context.tenantId} tidak ditemukan atau tidak dapat diakses.")
          )
      Result.success(buildSnapshotLocked(record))
    }

  override suspend fun transitionLifecycle(
    context: TenantContext,
    command: LifecycleTransitionCommand,
  ): Result<TenantLifecycleSnapshot> =
    mutex.withLock {
      if (command.tenantId != context.tenantId) {
        return@withLock Result.failure(
          SecurityException("Pelanggaran isolasi lintas tenant: target tenant tidak cocok dengan konteks aktif.")
        )
      }
      val record =
        tenants[context.tenantId]
          ?: return@withLock Result.failure(NoSuchElementException("Tenant tidak ditemukan."))

      if (command.idempotencyKey != null && command.idempotencyKey in processedTransitionKeys) {
        return@withLock Result.success(buildSnapshotLocked(record))
      }

      val validation =
        TenantLifecycleStateMachine.validateTransition(
          currentState = record.state,
          currentRevision = record.revisionNumber,
          command = command,
        )
      if (validation.isFailure) {
        return@withLock Result.failure(validation.exceptionOrNull()!!)
      }

      val nextRevision = record.revisionNumber + 1
      val nextSuspensionReason =
        when (command.targetState) {
          TenantLifecycleState.SUSPENDED -> command.suspensionReason
          TenantLifecycleState.ACTIVE,
          TenantLifecycleState.TRIAL -> null
          else -> record.activeSuspensionReason
        }

      val updated =
        record.copy(
          state = command.targetState,
          revisionNumber = nextRevision,
          activeSuspensionReason = nextSuspensionReason,
        )
      tenants[context.tenantId] = updated
      if (command.idempotencyKey != null) {
        processedTransitionKeys.add(command.idempotencyKey)
      }

      eventsByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(
        0,
        TenantLifecycleEvent(
          id = "evt-${idCounter.incrementAndGet()}",
          tenantId = context.tenantId,
          fromState = record.state,
          toState = command.targetState,
          actorUserId = command.actorUserId,
          actorClass = command.actorClass,
          suspensionReason = command.suspensionReason,
          reason = command.reason.trim(),
          revisionNumber = nextRevision,
          idempotencyKey = command.idempotencyKey,
          createdAtLabel = "2026-12-28 08:15 WIB",
        ),
      )

      Result.success(buildSnapshotLocked(updated))
    }

  override suspend fun updateOnboardingStep(
    context: TenantContext,
    stepCode: OnboardingStepCode,
    completed: Boolean,
    note: String?,
  ): Result<OnboardingProgressSummary> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
        return@withLock Result.failure(
          SecurityException("Tidak memiliki izin memperbarui langkah onboarding perusahaan.")
        )
      }
      val record =
        tenants[context.tenantId]
          ?: return@withLock Result.failure(NoSuchElementException("Tenant tidak ditemukan."))

      val restricted =
        TenantLifecycleStateMachine.restrictedCapabilities(record.state, record.activeSuspensionReason)
      if (com.example.feature.tenant.lifecycle.domain.TenantCapability.CONFIGURATION_EDIT in restricted) {
        return@withLock Result.failure(
          SecurityException("Perubahan konfigurasi onboarding dibatasi pada status ${record.state.label}.")
        )
      }

      val current = record.onboardingSteps[stepCode]
      record.onboardingSteps[stepCode] =
        OnboardingStepItem(
          code = stepCode,
          isCompleted = completed,
          templateCode = current?.templateCode ?: record.appliedTemplateCode,
          note = note?.trim()?.takeIf { it.isNotEmpty() } ?: current?.note,
          updatedAtLabel = "2026-12-28 08:20 WIB",
        )
      Result.success(buildOnboardingSummary(record))
    }

  override suspend fun applyIndustryTemplate(
    context: TenantContext,
    templateCode: String,
  ): Result<OnboardingProgressSummary> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
        return@withLock Result.failure(
          SecurityException("Tidak memiliki izin menerapkan template industri.")
        )
      }
      val record =
        tenants[context.tenantId]
          ?: return@withLock Result.failure(NoSuchElementException("Tenant tidak ditemukan."))
      val template =
        availableTemplates.firstOrNull { it.code == templateCode }
          ?: return@withLock Result.failure(IllegalArgumentException("Template industri tidak dikenal."))

      // Optional & editable: never overwrites completed steps or forces locked org structure
      record.onboardingSteps.keys.forEach { code ->
        val existing = record.onboardingSteps[code]!!
        if (!existing.isCompleted) {
          record.onboardingSteps[code] =
            existing.copy(
              templateCode = template.code,
              note = "Saran template: ${template.name} (bebas diubah)",
              updatedAtLabel = "2026-12-28 08:22 WIB",
            )
        }
      }
      val updated = record.copy(appliedTemplateCode = template.code)
      tenants[context.tenantId] = updated
      Result.success(buildOnboardingSummary(updated))
    }

  override suspend fun requestOwnerRecovery(
    context: TenantContext,
    requestedByEmail: String,
    reason: String,
    evidenceRef: String?,
  ): Result<OwnerRecoveryRequest> =
    mutex.withLock {
      if (context.tenantId !in tenants) {
        return@withLock Result.failure(NoSuchElementException("Tenant tidak ditemukan."))
      }
      if (!requestedByEmail.contains("@") || reason.trim().length < 8) {
        return@withLock Result.failure(
          IllegalArgumentException("Email dan alasan pemulihan (minimal 8 karakter) wajib diisi.")
        )
      }
      val req =
        OwnerRecoveryRequest(
          id = "rec-${idCounter.incrementAndGet()}",
          tenantId = context.tenantId,
          requestedByEmail = requestedByEmail.trim().lowercase(),
          reason = reason.trim(),
          evidenceRef = evidenceRef?.trim()?.takeIf { it.isNotEmpty() },
          status = RecoveryRequestStatus.PENDING_VERIFICATION,
          createdAtLabel = "2026-12-28 08:25 WIB",
        )
      recoveryRequestsByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(0, req)
      Result.success(req)
    }

  override suspend fun requestTenantClosure(
    context: TenantContext,
    reason: String,
    reAuthenticated: Boolean,
    hasActiveLegalHold: Boolean,
  ): Result<TenantClosureRequest> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.OWNERSHIP_TRANSFER)) {
        return@withLock Result.failure(
          SecurityException("Hanya Primary Tenant Owner (tenant.ownership.transfer) yang dapat mengajukan penutupan tenant.")
        )
      }
      val record =
        tenants[context.tenantId]
          ?: return@withLock Result.failure(NoSuchElementException("Tenant tidak ditemukan."))

      val cmd =
        LifecycleTransitionCommand(
          tenantId = context.tenantId,
          targetState = TenantLifecycleState.CLOSURE_PENDING,
          expectedRevision = record.revisionNumber,
          actorClass = LifecycleActorClass.TENANT_OWNER,
          actorUserId = context.actorUserId,
          reason = reason,
          reAuthenticated = reAuthenticated,
        )
      val validation =
        TenantLifecycleStateMachine.validateTransition(record.state, record.revisionNumber, cmd)
      if (validation.isFailure) {
        return@withLock Result.failure(validation.exceptionOrNull()!!)
      }

      val nextRevision = record.revisionNumber + 1
      tenants[context.tenantId] = record.copy(
        state = TenantLifecycleState.CLOSURE_PENDING,
        revisionNumber = nextRevision,
      )
      eventsByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(
        0,
        TenantLifecycleEvent(
          id = "evt-${idCounter.incrementAndGet()}",
          tenantId = context.tenantId,
          fromState = record.state,
          toState = TenantLifecycleState.CLOSURE_PENDING,
          actorUserId = context.actorUserId,
          actorClass = LifecycleActorClass.TENANT_OWNER,
          reason = reason.trim(),
          revisionNumber = nextRevision,
          createdAtLabel = "2026-12-28 08:30 WIB",
        ),
      )

      val req =
        TenantClosureRequest(
          id = "cls-${idCounter.incrementAndGet()}",
          tenantId = context.tenantId,
          requestedByUserId = context.actorUserId,
          reason = reason.trim(),
          status = ClosureRequestStatus.CONFIRMED_GRACE_PERIOD,
          hasActiveLegalHold = hasActiveLegalHold,
          gracePeriodDays = 30,
          graceEndsAtLabel = "2027-01-27",
          retentionNote =
            if (hasActiveLegalHold) {
              "Data dipertahankan dan TIDAK dihapus permanen karena Legal Hold aktif."
            } else {
              "Masa tenggang 30 hari sebelum arsip/penutupan final. Tidak ada hard delete langsung."
            },
          createdAtLabel = "2026-12-28 08:30 WIB",
        )
      closureRequestsByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(0, req)
      Result.success(req)
    }

  override suspend fun cancelClosureRequest(
    context: TenantContext,
    closureId: String,
    reason: String,
  ): Result<TenantClosureRequest> =
    mutex.withLock {
      if (!context.hasPermission(TenantPermissions.OWNERSHIP_TRANSFER)) {
        return@withLock Result.failure(
          SecurityException("Hanya Primary Tenant Owner yang dapat membatalkan penutupan tenant.")
        )
      }
      val record =
        tenants[context.tenantId]
          ?: return@withLock Result.failure(NoSuchElementException("Tenant tidak ditemukan."))
      val list = closureRequestsByTenant[context.tenantId].orEmpty().toMutableList()
      val idx = list.indexOfFirst { it.id == closureId }
      if (idx == -1) {
        return@withLock Result.failure(NoSuchElementException("Permintaan penutupan tidak ditemukan pada tenant ini."))
      }

      val cmd =
        LifecycleTransitionCommand(
          tenantId = context.tenantId,
          targetState = TenantLifecycleState.ACTIVE,
          expectedRevision = record.revisionNumber,
          actorClass = LifecycleActorClass.TENANT_OWNER,
          actorUserId = context.actorUserId,
          reason = reason,
        )
      val validation =
        TenantLifecycleStateMachine.validateTransition(record.state, record.revisionNumber, cmd)
      if (validation.isFailure) {
        return@withLock Result.failure(validation.exceptionOrNull()!!)
      }

      val nextRevision = record.revisionNumber + 1
      tenants[context.tenantId] = record.copy(
        state = TenantLifecycleState.ACTIVE,
        revisionNumber = nextRevision,
      )
      val cancelled = list[idx].copy(status = ClosureRequestStatus.CANCELLED)
      list[idx] = cancelled
      closureRequestsByTenant[context.tenantId] = list

      eventsByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(
        0,
        TenantLifecycleEvent(
          id = "evt-${idCounter.incrementAndGet()}",
          tenantId = context.tenantId,
          fromState = record.state,
          toState = TenantLifecycleState.ACTIVE,
          actorUserId = context.actorUserId,
          actorClass = LifecycleActorClass.TENANT_OWNER,
          reason = reason.trim(),
          revisionNumber = nextRevision,
          createdAtLabel = "2026-12-28 08:35 WIB",
        ),
      )

      Result.success(cancelled)
    }

  override suspend fun createExportJob(
    context: TenantContext,
    category: TenantExportCategory,
  ): Result<TenantExportJob> =
    mutex.withLock {
      val record =
        tenants[context.tenantId]
          ?: return@withLock Result.failure(NoSuchElementException("Tenant tidak ditemukan."))

      val validation =
        TenantLifecycleStateMachine.validateExportRequest(
          context = context,
          category = category,
          currentState = record.state,
          suspensionReason = record.activeSuspensionReason,
        )
      if (validation.isFailure) {
        return@withLock Result.failure(validation.exceptionOrNull()!!)
      }

      val jobId = "exp-${idCounter.incrementAndGet()}"
      val rowCount =
        when (category) {
          TenantExportCategory.COMPANY_PROFILE -> 1
          TenantExportCategory.EMPLOYEES -> 42
          TenantExportCategory.ORG_STRUCTURE -> 6
          TenantExportCategory.ATTENDANCE -> 1240
          TenantExportCategory.LEAVE -> 88
          TenantExportCategory.PAYROLL -> 12
          TenantExportCategory.DOCUMENTS -> 35
          TenantExportCategory.WORKFLOW_HISTORY -> 64
          TenantExportCategory.AUDIT_HISTORY -> eventsByTenant[context.tenantId]?.size ?: 0
        }
      val payloadFingerprint = "${context.tenantId}|${category.name}|$jobId|$rowCount|rev=${record.revisionNumber}"
      val job =
        TenantExportJob(
          id = jobId,
          tenantId = context.tenantId,
          requestedByUserId = context.actorUserId,
          category = category,
          status = TenantExportJobStatus.READY,
          privateStoragePath =
            "tenants/${context.tenantId}/exports/${category.name.lowercase()}_$jobId.json",
          sha256Checksum = TenantLifecycleStateMachine.computeSha256(payloadFingerprint),
          rowCount = rowCount,
          expiresAtLabel = "2027-01-04 23:59 WIB",
          createdAtLabel = "2026-12-28 08:40 WIB",
        )
      exportJobsByTenant.getOrPut(context.tenantId) { mutableListOf() }.add(0, job)
      Result.success(job)
    }

  private fun buildSnapshotLocked(record: TenantRecord): TenantLifecycleSnapshot =
    TenantLifecycleSnapshot(
      tenantId = record.tenantId,
      currentState = record.state,
      revisionNumber = record.revisionNumber,
      activeSuspensionReason = record.activeSuspensionReason,
      restrictedCapabilities =
        TenantLifecycleStateMachine.restrictedCapabilities(
          record.state,
          record.activeSuspensionReason,
        ),
      primaryOwner = record.primaryOwner,
      onboarding = buildOnboardingSummary(record),
      events = eventsByTenant[record.tenantId].orEmpty().toList(),
      closureRequests = closureRequestsByTenant[record.tenantId].orEmpty().toList(),
      recoveryRequests = recoveryRequestsByTenant[record.tenantId].orEmpty().toList(),
      exportJobs = exportJobsByTenant[record.tenantId].orEmpty().toList(),
      templates = availableTemplates,
    )

  private fun buildOnboardingSummary(record: TenantRecord): OnboardingProgressSummary {
    val ordered = OnboardingStepCode.entries.map { record.onboardingSteps[it]!! }
    val completedCount = ordered.count { it.isCompleted }
    val totalCount = ordered.size
    val percent = if (totalCount == 0) 0 else (completedCount * 100) / totalCount
    return OnboardingProgressSummary(
      tenantId = record.tenantId,
      steps = ordered,
      appliedTemplateCode = record.appliedTemplateCode,
      completedCount = completedCount,
      totalCount = totalCount,
      completionPercent = percent,
      nextIncompleteStep = ordered.firstOrNull { !it.isCompleted }?.code,
    )
  }

  companion object {
    const val DEFAULT_PRIMARY_TENANT_ID = "tenant-nex-demo"
    const val FOREIGN_TENANT_ID = "tenant-other-999"
  }
}
