package com.example.feature.tenant.core.domain

import kotlin.math.roundToInt

/**
 * Pure domain validation & security invariants for NexHR UI-06 Tenant Owner / Admin.
 * Covers tenant isolation, anti-escalation, invitation expiry, geofence bounds,
 * module entitlements, legal hold protection, ownership transfer safety, and secret scrubbing.
 */
object TenantDomainRules {
  private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
  private val SENSITIVE_KEY_TOKENS =
    listOf("secret", "token", "password", "private_key", "service_role", "api_key", "card_number", "cvv")

  fun validateTenantAccess(context: TenantContext, targetTenantId: String): Result<Unit> {
    if (targetTenantId.isBlank()) {
      return Result.failure(IllegalArgumentException("Tenant ID target tidak valid."))
    }
    if (!context.canAccessTenant(targetTenantId)) {
      return Result.failure(SecurityException("Akses lintas tenant ditolak (tenant mismatch)."))
    }
    return Result.success(Unit)
  }

  fun validateBranchGeofence(latitude: Double, longitude: Double, radiusMeters: Int): Result<Unit> {
    if (latitude !in -90.0..90.0) {
      return Result.failure(IllegalArgumentException("Latitude harus di antara -90 dan 90 derajat."))
    }
    if (longitude !in -180.0..180.0) {
      return Result.failure(IllegalArgumentException("Longitude harus di antara -180 dan 180 derajat."))
    }
    if (radiusMeters !in 20..5000) {
      return Result.failure(IllegalArgumentException("Radius geofence harus di antara 20m sampai 5000m."))
    }
    return Result.success(Unit)
  }

  fun validateInvitation(
    context: TenantContext,
    email: String,
    fullName: String,
    roleCode: String,
    existingInvitations: List<UserInvitation>,
    existingUsers: List<TenantUserRecord>,
  ): Result<Unit> {
    if (!context.hasPermission(TenantPermissions.USER_INVITE)) {
      return Result.failure(SecurityException("Peran ini tidak memiliki izin mengundang pengguna."))
    }
    val normalizedEmail = email.trim().lowercase()
    if (fullName.trim().length < 2) {
      return Result.failure(IllegalArgumentException("Nama lengkap minimal 2 karakter."))
    }
    if (!EMAIL_REGEX.matches(normalizedEmail)) {
      return Result.failure(IllegalArgumentException("Format email tidak valid."))
    }
    if (roleCode == "platform.super_admin" || roleCode.equals("PLATFORM_SUPER_ADMIN", ignoreCase = true)) {
      return Result.failure(SecurityException("Tidak dapat mengundang Platform Super Admin dari aplikasi tenant."))
    }
    if (roleCode.equals("TENANT_OWNER", ignoreCase = true) && !context.hasPermission(TenantPermissions.OWNERSHIP_TRANSFER)) {
      return Result.failure(SecurityException("Hanya Tenant Owner yang dapat menetapkan kepemilikan tenant."))
    }
    val duplicatePending =
      existingInvitations.any {
        it.tenantId == context.tenantId &&
          it.email.equals(normalizedEmail, ignoreCase = true) &&
          it.status == InvitationStatus.PENDING &&
          !it.isExpiredByClock
      }
    if (duplicatePending) {
      return Result.failure(IllegalStateException("Undangan aktif untuk email tersebut sudah ada."))
    }
    val alreadyActive =
      existingUsers.any {
        it.tenantId == context.tenantId &&
          it.email.equals(normalizedEmail, ignoreCase = true) &&
          it.status == TenantUserStatus.ACTIVE
      }
    if (alreadyActive) {
      return Result.failure(IllegalStateException("Pengguna dengan email tersebut sudah aktif di tenant ini."))
    }
    return Result.success(Unit)
  }

  fun canAcceptOrResendInvitation(invitation: UserInvitation, forAccept: Boolean): Result<Unit> {
    if (invitation.status == InvitationStatus.REVOKED) {
      return Result.failure(IllegalStateException("Undangan sudah dicabut dan tidak dapat digunakan."))
    }
    if (invitation.status == InvitationStatus.ACCEPTED) {
      return Result.failure(IllegalStateException("Undangan sudah diterima sebelumnya."))
    }
    if (forAccept && (invitation.status == InvitationStatus.EXPIRED || invitation.isExpiredByClock)) {
      return Result.failure(IllegalStateException("Token undangan telah kedaluwarsa. Minta admin mengirim ulang."))
    }
    return Result.success(Unit)
  }

  fun validateRolePermissionAssignment(
    context: TenantContext,
    targetPermissions: Set<String>,
  ): Result<Unit> {
    if (!context.hasPermission(TenantPermissions.ROLE_MANAGE)) {
      return Result.failure(SecurityException("Anda tidak memiliki izin mengelola role dan permission."))
    }
    val forbiddenRequested = targetPermissions.intersect(TenantPermissions.forbiddenByDefault)
    if (forbiddenRequested.isNotEmpty()) {
      return Result.failure(
        SecurityException("Permission terlarang tidak boleh diberikan: ${forbiddenRequested.joinToString()}")
      )
    }
    val escalations = targetPermissions - context.permissions
    if (escalations.isNotEmpty()) {
      return Result.failure(
        SecurityException("Anti-eskalasi: tidak boleh memberikan izin melebihi izin aktor (${escalations.joinToString()}).")
      )
    }
    return Result.success(Unit)
  }

  fun validateModuleToggle(
    context: TenantContext,
    module: TenantModuleItem,
    enable: Boolean,
  ): Result<Unit> {
    if (!context.hasPermission(TenantPermissions.MODULE_MANAGE)) {
      return Result.failure(SecurityException("Hanya Tenant Owner yang berwenang mengubah modul tenant."))
    }
    validateTenantAccess(context, module.tenantId).getOrElse { return Result.failure(it) }
    if (enable && !module.isEntitled) {
      return Result.failure(
        IllegalStateException("Modul ${module.name} belum termasuk entitlement paket langganan aktif.")
      )
    }
    return Result.success(Unit)
  }

  fun validateOwnershipTransfer(
    context: TenantContext,
    currentOwnerId: String,
    targetUser: TenantUserRecord?,
    reAuthenticated: Boolean,
    reason: String,
  ): Result<Unit> {
    if (!context.hasPermission(TenantPermissions.OWNERSHIP_TRANSFER)) {
      return Result.failure(SecurityException("Hanya Tenant Owner utama yang dapat mentransfer kepemilikan."))
    }
    if (!reAuthenticated) {
      return Result.failure(IllegalStateException("Konfirmasi keamanan / verifikasi ulang wajib dilakukan."))
    }
    if (reason.trim().length < 8) {
      return Result.failure(IllegalArgumentException("Alasan transfer kepemilikan minimal 8 karakter."))
    }
    if (targetUser == null) {
      return Result.failure(IllegalArgumentException("Kandidat pemilik baru tidak ditemukan."))
    }
    validateTenantAccess(context, targetUser.tenantId).getOrElse { return Result.failure(it) }
    if (targetUser.id == currentOwnerId) {
      return Result.failure(IllegalArgumentException("Tidak dapat mentransfer kepemilikan ke diri sendiri."))
    }
    if (targetUser.status != TenantUserStatus.ACTIVE) {
      return Result.failure(IllegalStateException("Penerima kepemilikan harus pengguna berstatus Aktif."))
    }
    return Result.success(Unit)
  }

  fun validatePrivacyAction(
    policy: RetentionPolicyItem,
    requestType: PrivacyRequestType,
  ): Result<Unit> {
    if (policy.hasLegalHold && (requestType == PrivacyRequestType.DELETION_REVIEW || requestType == PrivacyRequestType.ANONYMIZATION)) {
      return Result.failure(
        IllegalStateException("Data '${policy.dataCategory}' sedang dalam Legal Hold dan tidak dapat dihapus atau dianonimkan.")
      )
    }
    return Result.success(Unit)
  }

  fun validateSubscriptionOperational(status: SubscriptionStatus): Result<Unit> {
    if (status == SubscriptionStatus.SUSPENDED ||
      status == SubscriptionStatus.CANCELLED ||
      status == SubscriptionStatus.EXPIRED
    ) {
      return Result.failure(
        IllegalStateException("Langganan berstatus ${status.label}. Operasi ini diblokir sampai langganan aktif kembali.")
      )
    }
    return Result.success(Unit)
  }

  fun validateSeatLimit(activeSeats: Int, pendingInvitations: Int, maxSeats: Int): Result<Unit> {
    if (maxSeats <= 0) {
      return Result.failure(IllegalStateException("Kuota kursi langganan tidak valid."))
    }
    if (activeSeats + pendingInvitations >= maxSeats) {
      return Result.failure(
        IllegalStateException("Kuota kursi langganan penuh ($activeSeats aktif + $pendingInvitations undangan / maks $maxSeats). Upgrade paket terlebih dahulu.")
      )
    }
    return Result.success(Unit)
  }

  fun validateSubscriptionPlanChange(
    currentPlan: SubscriptionPlan,
    targetPlan: SubscriptionPlan,
    activeSeats: Int,
    activeBranches: Int,
    paymentGatewayConfirmed: Boolean = false,
  ): Result<Unit> {
    if (currentPlan.code == targetPlan.code) {
      return Result.failure(IllegalArgumentException("Tenant sudah berada pada paket ${targetPlan.name}."))
    }
    if (activeSeats > targetPlan.maxEmployees) {
      return Result.failure(
        IllegalStateException("Downgrade ditolak: kursi aktif ($activeSeats) melebihi batas paket ${targetPlan.name} (${targetPlan.maxEmployees}).")
      )
    }
    if (activeBranches > targetPlan.maxBranches) {
      return Result.failure(
        IllegalStateException("Downgrade ditolak: cabang aktif ($activeBranches) melebihi batas paket ${targetPlan.name} (${targetPlan.maxBranches}).")
      )
    }
    val isUpgrade = targetPlan.maxEmployees > currentPlan.maxEmployees
    if (isUpgrade && !paymentGatewayConfirmed) {
      return Result.failure(
        IllegalStateException("Perubahan ke paket ${targetPlan.name} menunggu konfirmasi billing backend (payment gateway belum aktif).")
      )
    }
    return Result.success(Unit)
  }

  fun calculateUsagePercent(used: Int, limit: Int): Int {
    if (limit <= 0) return 0
    return ((used.toDouble() / limit.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
  }

  fun scrubAuditMetadata(raw: Map<String, String>): Map<String, String> =
    raw.mapValues { (key, value) ->
      val lowerKey = key.lowercase()
      if (SENSITIVE_KEY_TOKENS.any { lowerKey.contains(it) }) {
        "[REDACTED]"
      } else {
        value.take(160)
      }
    }
}
