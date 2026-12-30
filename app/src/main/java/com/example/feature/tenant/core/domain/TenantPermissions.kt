package com.example.feature.tenant.core.domain

import com.example.core.model.NexRole

enum class TenantPersona(val label: String, val roleBadge: String) {
  TENANT_OWNER("Tenant Owner", "Pemilik Perusahaan"),
  TENANT_ADMIN("Tenant Admin", "Administrator Operasional"),
}

/**
 * Granular PBAC permissions for NexHR UI-06 Tenant Owner / Administrator.
 * Strictly separates Tenant Owner (billing, subscription, security policy, ownership transfer,
 * module entitlement governance) from Tenant Admin (operational users, branches, policies, org).
 * Neither role receives Platform Super Admin or automatic Payroll salary access.
 */
object TenantPermissions {
  const val DASHBOARD_VIEW = "tenant.dashboard.view"

  const val COMPANY_VIEW = "tenant.company.view"
  const val COMPANY_MANAGE = "tenant.company.manage"

  const val BRANCH_VIEW = "tenant.branch.view"
  const val BRANCH_MANAGE = "tenant.branch.manage"

  const val USER_VIEW = "tenant.user.view"
  const val USER_INVITE = "tenant.user.invite"
  const val USER_MANAGE = "tenant.user.manage"

  const val ROLE_VIEW = "tenant.role.view"
  const val ROLE_MANAGE = "tenant.role.manage"

  const val SUBSCRIPTION_VIEW = "tenant.subscription.view"
  const val SUBSCRIPTION_MANAGE = "tenant.subscription.manage"

  const val BILLING_VIEW = "tenant.billing.view"
  const val BILLING_MANAGE = "tenant.billing.manage"

  const val MODULE_VIEW = "tenant.module.view"
  const val MODULE_MANAGE = "tenant.module.manage"

  const val POLICY_VIEW = "tenant.policy.view"
  const val POLICY_MANAGE = "tenant.policy.manage"

  const val INTEGRATION_VIEW = "tenant.integration.view"
  const val INTEGRATION_MANAGE = "tenant.integration.manage"

  const val SECURITY_VIEW = "tenant.security.view"
  const val SECURITY_MANAGE = "tenant.security.manage"

  const val AUDIT_VIEW = "tenant.audit.view"

  const val PRIVACY_VIEW = "tenant.privacy.view"
  const val PRIVACY_MANAGE = "tenant.privacy.manage"

  const val OWNERSHIP_TRANSFER = "tenant.ownership.transfer"
  const val SUPPORT_VIEW = "tenant.support.view"

  /** Explicitly forbidden by default for ALL Android UI-06 roles. */
  val forbiddenByDefault: Set<String> =
    setOf(
      "platform.super_admin",
      "tenant.cross_tenant_access",
      "tenant.delete_hard",
      "payroll.view_salary",
      "subscription.bypass_entitlement",
      "audit.modify_or_delete",
      "integration.secret_view_client",
    )

  /**
   * Highest authority inside a single tenant customer.
   * Never includes platform.super_admin or cross-tenant access.
   */
  val defaultTenantOwnerPermissions: Set<String> =
    setOf(
      DASHBOARD_VIEW,
      COMPANY_VIEW,
      COMPANY_MANAGE,
      BRANCH_VIEW,
      BRANCH_MANAGE,
      USER_VIEW,
      USER_INVITE,
      USER_MANAGE,
      ROLE_VIEW,
      ROLE_MANAGE,
      SUBSCRIPTION_VIEW,
      SUBSCRIPTION_MANAGE,
      BILLING_VIEW,
      BILLING_MANAGE,
      MODULE_VIEW,
      MODULE_MANAGE,
      POLICY_VIEW,
      POLICY_MANAGE,
      INTEGRATION_VIEW,
      INTEGRATION_MANAGE,
      SECURITY_VIEW,
      SECURITY_MANAGE,
      AUDIT_VIEW,
      PRIVACY_VIEW,
      PRIVACY_MANAGE,
      OWNERSHIP_TRANSFER,
      SUPPORT_VIEW,
    )

  /**
   * Configurable operational administrator inside a single tenant.
   * Excluded by default from ownership transfer, subscription/billing changes,
   * module entitlement governance, global security policy edits, and free-form role creation.
   */
  val defaultTenantAdminPermissions: Set<String> =
    setOf(
      DASHBOARD_VIEW,
      COMPANY_VIEW,
      COMPANY_MANAGE,
      BRANCH_VIEW,
      BRANCH_MANAGE,
      USER_VIEW,
      USER_INVITE,
      USER_MANAGE,
      ROLE_VIEW,
      SUBSCRIPTION_VIEW,
      MODULE_VIEW,
      POLICY_VIEW,
      POLICY_MANAGE,
      INTEGRATION_VIEW,
      SECURITY_VIEW,
      AUDIT_VIEW,
      PRIVACY_VIEW,
      SUPPORT_VIEW,
    )

  val allGrantableTenantPermissions: Set<String> = defaultTenantOwnerPermissions
}

data class TenantContext(
  val tenantId: String,
  val tenantSlug: String,
  val companyId: String,
  val companyName: String,
  val actorUserId: String,
  val actorName: String,
  val actorEmail: String,
  val activeRole: NexRole = NexRole.TENANT_OWNER,
  val persona: TenantPersona = TenantPersona.TENANT_OWNER,
  val scopedBranchIds: Set<String> = setOf("wp-jakarta-hq", "wp-bandung-hub"),
  val permissions: Set<String> = TenantPermissions.defaultTenantOwnerPermissions,
  val isAllBranchesScope: Boolean = true,
  val timezoneLabel: String = "WIB",
) {
  fun hasPermission(permission: String): Boolean = permission in permissions

  fun isForbidden(permission: String): Boolean =
    permission in TenantPermissions.forbiddenByDefault && permission !in permissions

  fun canAccessTenant(targetTenantId: String): Boolean = targetTenantId == this.tenantId

  fun canAccessBranch(targetTenantId: String, branchId: String): Boolean {
    if (targetTenantId != this.tenantId) return false
    return isAllBranchesScope || branchId in scopedBranchIds
  }
}
