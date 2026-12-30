package com.example.feature.tenant.lifecycle.domain

import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantPermissions
import java.security.MessageDigest

data class TransitionRule(
  val from: TenantLifecycleState,
  val to: TenantLifecycleState,
  val allowedActors: Set<LifecycleActorClass>,
  val requiresServerVerification: Boolean = false,
  val requiresSuspensionReason: Boolean = false,
)

data class LifecycleTransitionCommand(
  val tenantId: String,
  val targetState: TenantLifecycleState,
  val expectedRevision: Int,
  val actorClass: LifecycleActorClass,
  val actorUserId: String,
  val reason: String,
  val suspensionReason: SuspensionReason? = null,
  val idempotencyKey: String? = null,
  val emailVerified: Boolean = false,
  val provisioningCompleted: Boolean = false,
  val paymentVerifiedByServer: Boolean = false,
  val legalHoldCleared: Boolean = true,
  val reAuthenticated: Boolean = false,
)

/**
 * Pure, deterministic state machine & security invariants for Phase 10C
 * SaaS Tenant Lifecycle Management.
 */
object TenantLifecycleStateMachine {
  private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
  private val PHONE_REGEX = Regex("^[0-9+\\-\\s]{8,20}$")

  val rules: List<TransitionRule> =
    listOf(
      TransitionRule(
        TenantLifecycleState.REGISTRATION_PENDING,
        TenantLifecycleState.VERIFICATION_PENDING,
        setOf(LifecycleActorClass.PUBLIC_APPLICANT, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
      ),
      TransitionRule(
        TenantLifecycleState.REGISTRATION_PENDING,
        TenantLifecycleState.CLOSED,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, LifecycleActorClass.SYSTEM_BILLING_SERVER),
      ),
      TransitionRule(
        TenantLifecycleState.VERIFICATION_PENDING,
        TenantLifecycleState.ACTIVATION_PENDING,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, LifecycleActorClass.SYSTEM_BILLING_SERVER),
        requiresServerVerification = true,
      ),
      TransitionRule(
        TenantLifecycleState.VERIFICATION_PENDING,
        TenantLifecycleState.CLOSED,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
      ),
      TransitionRule(
        TenantLifecycleState.ACTIVATION_PENDING,
        TenantLifecycleState.TRIAL,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, LifecycleActorClass.SYSTEM_BILLING_SERVER),
        requiresServerVerification = true,
      ),
      TransitionRule(
        TenantLifecycleState.ACTIVATION_PENDING,
        TenantLifecycleState.ACTIVE,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, LifecycleActorClass.SYSTEM_BILLING_SERVER),
        requiresServerVerification = true,
      ),
      TransitionRule(
        TenantLifecycleState.ACTIVATION_PENDING,
        TenantLifecycleState.CLOSED,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
      ),
      TransitionRule(
        TenantLifecycleState.TRIAL,
        TenantLifecycleState.ACTIVE,
        setOf(LifecycleActorClass.SYSTEM_BILLING_SERVER, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
        requiresServerVerification = true,
      ),
      TransitionRule(
        TenantLifecycleState.TRIAL,
        TenantLifecycleState.PAYMENT_RESTRICTED,
        setOf(LifecycleActorClass.SYSTEM_BILLING_SERVER, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
        requiresServerVerification = true,
      ),
      TransitionRule(
        TenantLifecycleState.TRIAL,
        TenantLifecycleState.SUSPENDED,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, LifecycleActorClass.SYSTEM_BILLING_SERVER),
        requiresSuspensionReason = true,
      ),
      TransitionRule(
        TenantLifecycleState.TRIAL,
        TenantLifecycleState.CLOSURE_PENDING,
        setOf(LifecycleActorClass.TENANT_OWNER, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
      ),
      TransitionRule(
        TenantLifecycleState.ACTIVE,
        TenantLifecycleState.PAYMENT_RESTRICTED,
        setOf(LifecycleActorClass.SYSTEM_BILLING_SERVER, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
        requiresServerVerification = true,
      ),
      TransitionRule(
        TenantLifecycleState.ACTIVE,
        TenantLifecycleState.SUSPENDED,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
        requiresSuspensionReason = true,
      ),
      TransitionRule(
        TenantLifecycleState.ACTIVE,
        TenantLifecycleState.CLOSURE_PENDING,
        setOf(LifecycleActorClass.TENANT_OWNER, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
      ),
      TransitionRule(
        TenantLifecycleState.PAYMENT_RESTRICTED,
        TenantLifecycleState.ACTIVE,
        setOf(LifecycleActorClass.SYSTEM_BILLING_SERVER, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
        requiresServerVerification = true,
      ),
      TransitionRule(
        TenantLifecycleState.PAYMENT_RESTRICTED,
        TenantLifecycleState.SUSPENDED,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, LifecycleActorClass.SYSTEM_BILLING_SERVER),
        requiresSuspensionReason = true,
      ),
      TransitionRule(
        TenantLifecycleState.PAYMENT_RESTRICTED,
        TenantLifecycleState.CLOSURE_PENDING,
        setOf(LifecycleActorClass.TENANT_OWNER, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
      ),
      TransitionRule(
        TenantLifecycleState.SUSPENDED,
        TenantLifecycleState.REACTIVATION_PENDING,
        setOf(LifecycleActorClass.TENANT_OWNER, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
      ),
      TransitionRule(
        TenantLifecycleState.SUSPENDED,
        TenantLifecycleState.CLOSURE_PENDING,
        setOf(LifecycleActorClass.TENANT_OWNER, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
      ),
      TransitionRule(
        TenantLifecycleState.REACTIVATION_PENDING,
        TenantLifecycleState.ACTIVE,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, LifecycleActorClass.SYSTEM_BILLING_SERVER),
        requiresServerVerification = true,
      ),
      TransitionRule(
        TenantLifecycleState.REACTIVATION_PENDING,
        TenantLifecycleState.SUSPENDED,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
        requiresSuspensionReason = true,
      ),
      TransitionRule(
        TenantLifecycleState.REACTIVATION_PENDING,
        TenantLifecycleState.CLOSURE_PENDING,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
      ),
      TransitionRule(
        TenantLifecycleState.CLOSURE_PENDING,
        TenantLifecycleState.ACTIVE,
        setOf(LifecycleActorClass.TENANT_OWNER, LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB),
      ),
      TransitionRule(
        TenantLifecycleState.CLOSURE_PENDING,
        TenantLifecycleState.CLOSED,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, LifecycleActorClass.SYSTEM_BILLING_SERVER),
      ),
      TransitionRule(
        TenantLifecycleState.CLOSED,
        TenantLifecycleState.ARCHIVED,
        setOf(LifecycleActorClass.PLATFORM_SUPER_ADMIN_WEB, LifecycleActorClass.SYSTEM_BILLING_SERVER),
      ),
    )

  fun validateTransition(
    currentState: TenantLifecycleState,
    currentRevision: Int,
    command: LifecycleTransitionCommand,
  ): Result<TransitionRule> {
    if (command.reason.trim().length < 8) {
      return Result.failure(IllegalArgumentException("Alasan transisi siklus hidup minimal 8 karakter."))
    }
    if (command.expectedRevision != currentRevision) {
      return Result.failure(
        IllegalStateException("Konflik versi tenant (expected=$command.expectedRevision, actual=$currentRevision). Muat ulang status.")
      )
    }
    if (currentState == command.targetState) {
      return Result.failure(IllegalStateException("Tenant sudah berada pada status ${currentState.label}."))
    }
    val rule =
      rules.firstOrNull { it.from == currentState && it.to == command.targetState }
        ?: return Result.failure(
          IllegalStateException("Transisi tidak valid dari ${currentState.label} ke ${command.targetState.label}.")
        )
    if (command.actorClass !in rule.allowedActors) {
      return Result.failure(
        SecurityException("Aktor ${command.actorClass.label} tidak berwenang melakukan transisi ke ${command.targetState.label}.")
      )
    }
    if (rule.requiresSuspensionReason && command.suspensionReason == null) {
      return Result.failure(IllegalArgumentException("Alasan penangguhan wajib ditentukan."))
    }
    if (command.targetState == TenantLifecycleState.ACTIVATION_PENDING && !command.emailVerified) {
      return Result.failure(IllegalStateException("Email bisnis wajib diverifikasi sebelum masuk ke aktivasi tenant."))
    }
    if ((command.targetState == TenantLifecycleState.TRIAL || command.targetState == TenantLifecycleState.ACTIVE) &&
      currentState == TenantLifecycleState.ACTIVATION_PENDING &&
      !command.provisioningCompleted
    ) {
      return Result.failure(IllegalStateException("Provisioning tenant belum selesai; aktivasi ditolak."))
    }
    if (currentState == TenantLifecycleState.PAYMENT_RESTRICTED &&
      command.targetState == TenantLifecycleState.ACTIVE &&
      !command.paymentVerifiedByServer
    ) {
      return Result.failure(IllegalStateException("Reaktivasi dari pembatasan pembayaran memerlukan verifikasi billing server."))
    }
    if (command.targetState == TenantLifecycleState.CLOSURE_PENDING &&
      command.actorClass == LifecycleActorClass.TENANT_OWNER &&
      !command.reAuthenticated
    ) {
      return Result.failure(IllegalStateException("Pengajuan penutupan tenant oleh Owner memerlukan verifikasi ulang keamanan."))
    }
    if (command.targetState == TenantLifecycleState.CLOSED && !command.legalHoldCleared) {
      return Result.failure(IllegalStateException("Penutupan akhir tertahan oleh Legal Hold aktif."))
    }
    return Result.success(rule)
  }

  /**
   * Defines exact restricted capabilities for each lifecycle state & suspension reason.
   * Historical read/audit/export remain available whenever legally safe; data is NEVER deleted on suspension.
   */
  fun restrictedCapabilities(
    state: TenantLifecycleState,
    suspensionReason: SuspensionReason? = null,
  ): Set<TenantCapability> =
    when (state) {
      TenantLifecycleState.REGISTRATION_PENDING,
      TenantLifecycleState.VERIFICATION_PENDING,
      TenantLifecycleState.ACTIVATION_PENDING ->
        setOf(
          TenantCapability.EMPLOYEE_ATTENDANCE,
          TenantCapability.LEAVE_REQUESTS,
          TenantCapability.PAYROLL_PROCESSING,
          TenantCapability.USER_INVITATION,
        )
      TenantLifecycleState.ACTIVE,
      TenantLifecycleState.TRIAL -> emptySet()
      TenantLifecycleState.PAYMENT_RESTRICTED ->
        setOf(
          TenantCapability.PAYROLL_PROCESSING,
          TenantCapability.USER_INVITATION,
          TenantCapability.CONFIGURATION_EDIT,
        )
      TenantLifecycleState.SUSPENDED ->
        when (suspensionReason) {
          SuspensionReason.SECURITY_INCIDENT ->
            setOf(
              TenantCapability.EMPLOYEE_ATTENDANCE,
              TenantCapability.LEAVE_REQUESTS,
              TenantCapability.PAYROLL_PROCESSING,
              TenantCapability.USER_INVITATION,
              TenantCapability.CONFIGURATION_EDIT,
              TenantCapability.DATA_EXPORT,
            )
          SuspensionReason.PAYMENT_RESTRICTION ->
            setOf(
              TenantCapability.EMPLOYEE_ATTENDANCE,
              TenantCapability.LEAVE_REQUESTS,
              TenantCapability.PAYROLL_PROCESSING,
              TenantCapability.USER_INVITATION,
              TenantCapability.CONFIGURATION_EDIT,
            )
          else ->
            setOf(
              TenantCapability.EMPLOYEE_ATTENDANCE,
              TenantCapability.LEAVE_REQUESTS,
              TenantCapability.PAYROLL_PROCESSING,
              TenantCapability.USER_INVITATION,
              TenantCapability.CONFIGURATION_EDIT,
            )
        }
      TenantLifecycleState.REACTIVATION_PENDING ->
        setOf(
          TenantCapability.PAYROLL_PROCESSING,
          TenantCapability.USER_INVITATION,
          TenantCapability.CONFIGURATION_EDIT,
        )
      TenantLifecycleState.CLOSURE_PENDING ->
        setOf(
          TenantCapability.EMPLOYEE_ATTENDANCE,
          TenantCapability.LEAVE_REQUESTS,
          TenantCapability.PAYROLL_PROCESSING,
          TenantCapability.USER_INVITATION,
          TenantCapability.CONFIGURATION_EDIT,
        )
      TenantLifecycleState.CLOSED,
      TenantLifecycleState.ARCHIVED ->
        setOf(
          TenantCapability.EMPLOYEE_ATTENDANCE,
          TenantCapability.LEAVE_REQUESTS,
          TenantCapability.PAYROLL_PROCESSING,
          TenantCapability.USER_INVITATION,
          TenantCapability.CONFIGURATION_EDIT,
          TenantCapability.BILLING_MANAGEMENT,
        )
    }

  fun validateRegistration(
    request: CompanyRegistrationRequest,
    existingRegistrations: List<CompanyRegistrationRecord>,
  ): Result<Unit> {
    if (request.idempotencyKey.trim().length < 8) {
      return Result.failure(IllegalArgumentException("Idempotency key registrasi tidak valid."))
    }
    if (request.legalName.trim().length < 3) {
      return Result.failure(IllegalArgumentException("Nama legal perusahaan minimal 3 karakter."))
    }
    if (request.displayName.trim().length < 2) {
      return Result.failure(IllegalArgumentException("Nama tampilan perusahaan minimal 2 karakter."))
    }
    val normEmail = request.businessEmail.trim().lowercase()
    if (!EMAIL_REGEX.matches(normEmail)) {
      return Result.failure(IllegalArgumentException("Format email bisnis tidak valid."))
    }
    if (!PHONE_REGEX.matches(request.businessPhone.trim())) {
      return Result.failure(IllegalArgumentException("Format nomor telepon bisnis tidak valid."))
    }
    if (request.companyAddress.trim().length < 8) {
      return Result.failure(IllegalArgumentException("Alamat perusahaan minimal 8 karakter."))
    }
    if (request.businessSector.isBlank() || request.companySizeTier.isBlank()) {
      return Result.failure(IllegalArgumentException("Sektor bisnis dan skala perusahaan wajib diisi."))
    }
    if (request.contactPersonName.trim().length < 2) {
      return Result.failure(IllegalArgumentException("Nama penanggung jawab wajib diisi."))
    }

    // Duplicate registration guard (ignoring exact idempotent retry handled by repo)
    val normLegal = normalizeLegalName(request.legalName)
    val duplicate =
      existingRegistrations.any {
        it.idempotencyKey != request.idempotencyKey &&
          it.status !in setOf(RegistrationStatus.REJECTED, RegistrationStatus.EXPIRED) &&
          (it.normalizedEmail == normEmail || it.normalizedLegalName == normLegal)
      }
    if (duplicate) {
      return Result.failure(
        IllegalStateException("Perusahaan dengan email bisnis atau nama legal tersebut sudah terdaftar.")
      )
    }
    return Result.success(Unit)
  }

  fun validateExportRequest(
    context: TenantContext,
    category: TenantExportCategory,
    currentState: TenantLifecycleState,
    suspensionReason: SuspensionReason?,
  ): Result<Unit> {
    if (!context.hasPermission(TenantPermissions.PRIVACY_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin meminta ekspor data tenant."))
    }
    val restricted = restrictedCapabilities(currentState, suspensionReason)
    if (TenantCapability.DATA_EXPORT in restricted) {
      return Result.failure(
        SecurityException("Ekspor data sedang dibatasi karena status ${currentState.label} (${suspensionReason?.label ?: "keamanan"}).")
      )
    }
    if (category == TenantExportCategory.PAYROLL && !context.hasPermission(TenantPermissions.BILLING_VIEW)) {
      return Result.failure(
        SecurityException("Ekspor data payroll memerlukan otoritas Tenant Owner (tenant.billing.view).")
      )
    }
    return Result.success(Unit)
  }

  fun validateLastOwnerRemoval(activePrimaryOwnersCount: Int, targetIsPrimaryOwner: Boolean): Result<Unit> {
    if (targetIsPrimaryOwner && activePrimaryOwnersCount <= 1) {
      return Result.failure(
        IllegalStateException("Tidak dapat mencabut atau menonaktifkan satu-satunya Primary Tenant Owner aktif.")
      )
    }
    return Result.success(Unit)
  }

  fun normalizeLegalName(raw: String): String =
    raw.trim().lowercase().replace(Regex("\\s+"), " ")

  fun computeSha256(payload: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
  }
}
