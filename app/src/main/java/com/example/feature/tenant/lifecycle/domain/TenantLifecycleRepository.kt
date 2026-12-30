package com.example.feature.tenant.lifecycle.domain

import com.example.feature.tenant.core.domain.TenantContext

interface TenantLifecycleRepository {
  suspend fun registerCompany(request: CompanyRegistrationRequest): Result<CompanyRegistrationRecord>
  suspend fun verifyRegistrationEmail(registrationId: String, serverVerifiedToken: Boolean): Result<CompanyRegistrationRecord>

  suspend fun provisionTenantIdempotent(
    idempotencyKey: String,
    registrationId: String?,
    slug: String,
    legalName: String,
    displayName: String,
    ownerUserId: String,
    templateCode: String? = null,
    simulatePartialFailureOnce: Boolean = false,
  ): Result<TenantProvisioningJob>

  suspend fun loadLifecycleSnapshot(context: TenantContext): Result<TenantLifecycleSnapshot>

  suspend fun transitionLifecycle(
    context: TenantContext,
    command: LifecycleTransitionCommand,
  ): Result<TenantLifecycleSnapshot>

  suspend fun updateOnboardingStep(
    context: TenantContext,
    stepCode: OnboardingStepCode,
    completed: Boolean,
    note: String? = null,
  ): Result<OnboardingProgressSummary>

  suspend fun applyIndustryTemplate(
    context: TenantContext,
    templateCode: String,
  ): Result<OnboardingProgressSummary>

  suspend fun requestOwnerRecovery(
    context: TenantContext,
    requestedByEmail: String,
    reason: String,
    evidenceRef: String?,
  ): Result<OwnerRecoveryRequest>

  suspend fun requestTenantClosure(
    context: TenantContext,
    reason: String,
    reAuthenticated: Boolean,
    hasActiveLegalHold: Boolean = false,
  ): Result<TenantClosureRequest>

  suspend fun cancelClosureRequest(
    context: TenantContext,
    closureId: String,
    reason: String,
  ): Result<TenantClosureRequest>

  suspend fun createExportJob(
    context: TenantContext,
    category: TenantExportCategory,
  ): Result<TenantExportJob>
}
