package com.example.feature.tenant.core.data

import com.example.feature.tenant.core.domain.TenantAuditLogEntry
import com.example.feature.tenant.core.domain.TenantDomainRules
import com.example.feature.tenant.core.domain.UserInvitation

/**
 * Safe Supabase DTO contracts for UI-06 Tenant Owner / Admin.
 * Never expose api_secret, private_key, service_role_key, invitation_token_hash, or card numbers to Android clients.
 */
data class TenantInvitationDto(
  val id: String,
  val tenant_id: String,
  val email: String,
  val full_name: String,
  val role_code: String,
  val branch_id: String,
  val status: String,
  val expires_at: String,
  val resend_count: Int,
) {
  fun exportedKeys(): Set<String> =
    setOf("id", "tenant_id", "email", "full_name", "role_code", "branch_id", "status", "expires_at", "resend_count")

  companion object {
    fun fromDomain(item: UserInvitation): TenantInvitationDto =
      TenantInvitationDto(
        id = item.id,
        tenant_id = item.tenantId,
        email = item.email,
        full_name = item.fullName,
        role_code = item.roleCode,
        branch_id = item.branchId,
        status = item.status.name,
        expires_at = item.expiresAtLabel,
        resend_count = item.resendCount,
      )
  }
}

data class TenantIntegrationSummaryDto(
  val id: String,
  val tenant_id: String,
  val code: String,
  val name: String,
  val category: String,
  val status: String,
  val last_sync_at: String,
) {
  fun exportedKeys(): Set<String> =
    setOf("id", "tenant_id", "code", "name", "category", "status", "last_sync_at")
}

data class TenantAuditLogDto(
  val id: String,
  val tenant_id: String,
  val category: String,
  val action: String,
  val actor_name: String,
  val actor_role: String,
  val target_summary: String,
  val metadata: Map<String, String>,
  val created_at: String,
) {
  fun exportedKeys(): Set<String> =
    setOf("id", "tenant_id", "category", "action", "actor_name", "actor_role", "target_summary", "metadata", "created_at")

  companion object {
    fun fromDomain(entry: TenantAuditLogEntry): TenantAuditLogDto =
      TenantAuditLogDto(
        id = entry.id,
        tenant_id = entry.tenantId,
        category = entry.category,
        action = entry.action,
        actor_name = entry.actorName,
        actor_role = entry.actorRole,
        target_summary = entry.targetSummary,
        metadata = TenantDomainRules.scrubAuditMetadata(entry.sanitizedMetadata),
        created_at = entry.timestampLabel,
      )
  }
}
