package com.example.feature.tenant.core.domain

interface TenantRepository {
  suspend fun loadDashboard(context: TenantContext): Result<TenantDashboardData>
  suspend fun loadCompanyProfile(context: TenantContext): Result<CompanyProfile>
  suspend fun updateCompanyProfile(context: TenantContext, updated: CompanyProfile): Result<CompanyProfile>

  suspend fun loadBranches(context: TenantContext): Result<List<BranchConfig>>
  suspend fun saveBranch(context: TenantContext, branch: BranchConfig): Result<BranchConfig>

  suspend fun loadUsers(context: TenantContext): Result<List<TenantUserRecord>>
  suspend fun updateUserStatus(context: TenantContext, userId: String, status: TenantUserStatus): Result<TenantUserRecord>

  suspend fun loadInvitations(context: TenantContext): Result<List<UserInvitation>>
  suspend fun createInvitation(
    context: TenantContext,
    fullName: String,
    email: String,
    roleCode: String,
    branchId: String,
  ): Result<UserInvitation>
  suspend fun resendInvitation(context: TenantContext, invitationId: String): Result<UserInvitation>
  suspend fun revokeInvitation(context: TenantContext, invitationId: String): Result<UserInvitation>

  suspend fun loadRoles(context: TenantContext): Result<List<TenantRoleDefinition>>
  suspend fun updateRolePermissions(context: TenantContext, roleId: String, permissions: Set<String>): Result<TenantRoleDefinition>

  suspend fun loadSubscription(context: TenantContext): Result<SubscriptionSummary>
  suspend fun loadPlans(context: TenantContext): Result<List<SubscriptionPlan>>
  suspend fun loadInvoices(context: TenantContext): Result<List<BillingInvoice>>

  suspend fun loadModules(context: TenantContext): Result<List<TenantModuleItem>>
  suspend fun toggleModule(context: TenantContext, moduleId: String, enable: Boolean): Result<TenantModuleItem>

  suspend fun loadPolicies(context: TenantContext): Result<List<CompanyPolicyItem>>
  suspend fun updatePolicyValue(context: TenantContext, policyId: String, newValue: String, effectiveDate: String): Result<CompanyPolicyItem>

  suspend fun loadIntegrations(context: TenantContext): Result<List<IntegrationItem>>

  suspend fun loadSecuritySettings(context: TenantContext): Result<SecuritySettings>
  suspend fun updateSecuritySettings(context: TenantContext, updated: SecuritySettings): Result<SecuritySettings>
  suspend fun loadActiveSessions(context: TenantContext): Result<List<ActiveSessionItem>>
  suspend fun revokeSession(context: TenantContext, sessionId: String): Result<ActiveSessionItem>
  suspend fun loadSecurityEvents(context: TenantContext): Result<List<SecurityEventItem>>

  suspend fun loadAuditLogs(context: TenantContext, categoryFilter: String? = null): Result<List<TenantAuditLogEntry>>

  suspend fun loadRetentionPolicies(context: TenantContext): Result<List<RetentionPolicyItem>>
  suspend fun loadPrivacyRequests(context: TenantContext): Result<List<PrivacyRequestItem>>
  suspend fun submitPrivacyRequest(
    context: TenantContext,
    policyId: String,
    type: PrivacyRequestType,
    reason: String,
  ): Result<PrivacyRequestItem>

  suspend fun loadOwnershipTransfers(context: TenantContext): Result<List<OwnershipTransferRequest>>
  suspend fun requestOwnershipTransfer(
    context: TenantContext,
    targetUserId: String,
    reason: String,
    reAuthenticated: Boolean,
  ): Result<OwnershipTransferRequest>
}
