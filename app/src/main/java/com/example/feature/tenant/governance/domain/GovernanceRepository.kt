package com.example.feature.tenant.governance.domain

import com.example.feature.tenant.core.domain.TenantContext

interface GovernanceRepository {
  suspend fun loadSnapshot(context: TenantContext): Result<EnterpriseGovernanceSnapshot>

  suspend fun createOrDuplicateCustomRole(
    context: TenantContext,
    code: String,
    name: String,
    description: String,
    permissions: Set<String>,
    duplicatedFromCode: String? = null,
    reason: String,
  ): Result<GovernedRole>

  suspend fun updateRolePermissions(
    context: TenantContext,
    roleId: String,
    newPermissions: Set<String>,
    reason: String,
  ): Result<GovernedRole>

  suspend fun setRoleActive(
    context: TenantContext,
    roleId: String,
    active: Boolean,
    reason: String,
  ): Result<GovernedRole>

  suspend fun setAdminMembershipStatus(
    context: TenantContext,
    membershipId: String,
    activate: Boolean,
    reason: String,
  ): Result<AdminAccountGovernance>

  suspend fun updateSecurityPolicy(
    context: TenantContext,
    updated: SecurityPolicyConfig,
    reason: String,
  ): Result<SecurityPolicyConfig>

  suspend fun publishPolicyVersion(
    context: TenantContext,
    policyId: String,
    expectedRevision: Int,
  ): Result<EnterprisePolicyVersion>

  suspend fun submitPolicyDraft(
    context: TenantContext,
    category: GovernancePolicyCategory,
    policyKey: String,
    scopeLevel: AccessScopeDimension,
    scopeRefId: String?,
    title: String,
    summary: String,
    effectiveFrom: String,
    changeReason: String,
  ): Result<EnterprisePolicyVersion>

  suspend fun decidePrivilegedOperation(
    context: TenantContext,
    requestId: String,
    approve: Boolean,
    expectedRevision: Int,
    reason: String,
    nowEpochSec: Long = System.currentTimeMillis() / 1000L,
  ): Result<PrivilegedOperationRequest>

  suspend fun revokeSupportAccessGrant(
    context: TenantContext,
    grantId: String,
    reason: String,
  ): Result<SupportAccessGrantRecord>
}
