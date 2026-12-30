package com.example.feature.tenant.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.NexRole
import com.example.feature.tenant.core.data.PreviewTenantRepository
import com.example.feature.tenant.core.domain.ActiveSessionItem
import com.example.feature.tenant.core.domain.BillingInvoice
import com.example.feature.tenant.core.domain.BranchConfig
import com.example.feature.tenant.core.domain.CompanyPolicyItem
import com.example.feature.tenant.core.domain.CompanyProfile
import com.example.feature.tenant.core.domain.IntegrationItem
import com.example.feature.tenant.core.domain.OwnershipTransferRequest
import com.example.feature.tenant.core.domain.PrivacyRequestItem
import com.example.feature.tenant.core.domain.PrivacyRequestType
import com.example.feature.tenant.core.domain.RetentionPolicyItem
import com.example.feature.tenant.core.domain.SecurityEventItem
import com.example.feature.tenant.core.domain.SecuritySettings
import com.example.feature.tenant.core.domain.SubscriptionPlan
import com.example.feature.tenant.core.domain.SubscriptionSummary
import com.example.feature.tenant.core.domain.TenantAuditLogEntry
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantDashboardData
import com.example.feature.tenant.core.domain.TenantModuleItem
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantPersona
import com.example.feature.tenant.core.domain.TenantRepository
import com.example.feature.tenant.core.domain.TenantRoleDefinition
import com.example.feature.tenant.core.domain.TenantUserRecord
import com.example.feature.tenant.core.domain.TenantUserStatus
import com.example.feature.tenant.billing.data.PreviewBillingRepository
import com.example.feature.tenant.billing.domain.BillingRepository
import com.example.feature.tenant.billing.domain.PlanChangeMode
import com.example.feature.tenant.billing.domain.TenantBillingSnapshot
import com.example.feature.tenant.core.domain.UserInvitation
import com.example.feature.tenant.lifecycle.data.PreviewTenantLifecycleRepository
import com.example.feature.tenant.lifecycle.domain.OnboardingStepCode
import com.example.feature.tenant.lifecycle.domain.TenantExportCategory
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleRepository
import com.example.feature.tenant.governance.data.PreviewGovernanceRepository
import com.example.feature.tenant.governance.domain.EnterpriseGovernanceSnapshot
import com.example.feature.tenant.governance.domain.GovernanceRepository
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleSnapshot
import com.example.feature.tenant.support.data.PreviewOnboardingSupportRepository
import com.example.feature.tenant.support.domain.CustomerOnboardingStage
import com.example.feature.tenant.support.domain.FeedbackCategory
import com.example.feature.tenant.support.domain.IndustryTemplateType
import com.example.feature.tenant.support.domain.OnboardingSupportRepository
import com.example.feature.tenant.support.domain.OnboardingSupportSnapshot
import com.example.feature.tenant.support.domain.OnboardingTaskStatus
import com.example.feature.tenant.support.domain.SupportTicketStatus
import com.example.core.localization.CutiBersamaPolicy
import com.example.core.localization.IndonesianLocalization
import com.example.core.localization.IndonesianTimezone
import com.example.core.localization.SupportedLanguage
import com.example.core.localization.TenantLocalizationConfig
import com.example.feature.tenant.orgbuilder.data.PtNusaManufakturDemoSeed
import com.example.feature.tenant.orgbuilder.domain.OrgBuilderEngine
import com.example.feature.tenant.orgbuilder.domain.OrgDepartment
import com.example.feature.tenant.orgbuilder.domain.OrgDivision
import com.example.feature.tenant.orgbuilder.domain.OrgJobLevel
import com.example.feature.tenant.orgbuilder.domain.OrgPosition
import com.example.feature.tenant.orgbuilder.domain.OrgTemplateIndustry
import com.example.feature.tenant.orgbuilder.domain.TenantOrganizationState
import com.example.feature.tenant.support.domain.TicketPriority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TenantUiState(
  val isLoading: Boolean = false,
  val context: TenantContext = defaultOwnerContext(),
  val dashboard: TenantDashboardData? = null,
  val company: CompanyProfile? = null,
  val branches: List<BranchConfig> = emptyList(),
  val users: List<TenantUserRecord> = emptyList(),
  val invitations: List<UserInvitation> = emptyList(),
  val roles: List<TenantRoleDefinition> = emptyList(),
  val subscription: SubscriptionSummary? = null,
  val plans: List<SubscriptionPlan> = emptyList(),
  val invoices: List<BillingInvoice> = emptyList(),
  val billingAccessDeniedNote: String? = null,
  val modules: List<TenantModuleItem> = emptyList(),
  val policies: List<CompanyPolicyItem> = emptyList(),
  val integrations: List<IntegrationItem> = emptyList(),
  val securitySettings: SecuritySettings? = null,
  val sessions: List<ActiveSessionItem> = emptyList(),
  val securityEvents: List<SecurityEventItem> = emptyList(),
  val auditLogs: List<TenantAuditLogEntry> = emptyList(),
  val auditCategoryFilter: String = "Semua",
  val retentionPolicies: List<RetentionPolicyItem> = emptyList(),
  val privacyRequests: List<PrivacyRequestItem> = emptyList(),
  val ownershipTransfers: List<OwnershipTransferRequest> = emptyList(),
  val lifecycleSnapshot: TenantLifecycleSnapshot? = null,
  val billingSnapshot: TenantBillingSnapshot? = null,
  val governanceSnapshot: EnterpriseGovernanceSnapshot? = null,
  val supportSnapshot: OnboardingSupportSnapshot? = null,
  val localizationConfig: TenantLocalizationConfig = IndonesianLocalization.defaultTenantLocalization("tenant-nex-demo"),
  val orgBuilderState: TenantOrganizationState = PtNusaManufakturDemoSeed.buildDemoOrganization(),
  val feedbackMessage: String? = null,
) {
  companion object {
    fun defaultOwnerContext(): TenantContext =
      TenantContext(
        tenantId = "tenant-nex-demo",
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

    fun defaultAdminContext(): TenantContext =
      TenantContext(
        tenantId = "tenant-nex-demo",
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
  }
}

class TenantViewModel(
  private val repository: TenantRepository = PreviewTenantRepository(),
  private val lifecycleRepository: TenantLifecycleRepository = PreviewTenantLifecycleRepository(),
  private val billingRepository: BillingRepository = PreviewBillingRepository(),
  private val governanceRepository: GovernanceRepository = PreviewGovernanceRepository(),
  private val supportRepository: OnboardingSupportRepository = PreviewOnboardingSupportRepository(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(TenantUiState())
  val uiState: StateFlow<TenantUiState> = _uiState.asStateFlow()
  private val localizationByTenant = mutableMapOf<String, TenantLocalizationConfig>()

  init {
    refreshAll()
  }

  fun applyRoleContext(role: NexRole) {
    val targetPersona =
      if (role == NexRole.TENANT_ADMIN) TenantPersona.TENANT_ADMIN else TenantPersona.TENANT_OWNER
    applyPersona(targetPersona)
  }

  fun applyPersona(persona: TenantPersona) {
    val ctx =
      when (persona) {
        TenantPersona.TENANT_OWNER -> TenantUiState.defaultOwnerContext()
        TenantPersona.TENANT_ADMIN -> TenantUiState.defaultAdminContext()
      }
    _uiState.update { it.copy(context = ctx, feedbackMessage = "Mode ${persona.label} aktif (${ctx.permissions.size} izin)") }
    refreshAll()
  }

  fun refreshAll() {
    val ctx = _uiState.value.context
    val filter = _uiState.value.auditCategoryFilter
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true) }
      val dashboard = repository.loadDashboard(ctx).getOrNull()
      val company = repository.loadCompanyProfile(ctx).getOrNull()
      val branches = repository.loadBranches(ctx).getOrDefault(emptyList())
      val users = repository.loadUsers(ctx).getOrDefault(emptyList())
      val invitations = repository.loadInvitations(ctx).getOrDefault(emptyList())
      val roles = repository.loadRoles(ctx).getOrDefault(emptyList())
      val subscription = repository.loadSubscription(ctx).getOrNull()
      val plans = repository.loadPlans(ctx).getOrDefault(emptyList())
      val invoicesResult = repository.loadInvoices(ctx)
      val modules = repository.loadModules(ctx).getOrDefault(emptyList())
      val policies = repository.loadPolicies(ctx).getOrDefault(emptyList())
      val integrations = repository.loadIntegrations(ctx).getOrDefault(emptyList())
      val securitySettings = repository.loadSecuritySettings(ctx).getOrNull()
      val sessions = repository.loadActiveSessions(ctx).getOrDefault(emptyList())
      val securityEvents = repository.loadSecurityEvents(ctx).getOrDefault(emptyList())
      val auditLogs = repository.loadAuditLogs(ctx, filter).getOrDefault(emptyList())
      val retention = repository.loadRetentionPolicies(ctx).getOrDefault(emptyList())
      val privacy = repository.loadPrivacyRequests(ctx).getOrDefault(emptyList())
      val transfers = repository.loadOwnershipTransfers(ctx).getOrDefault(emptyList())
      val lifecycle = lifecycleRepository.loadLifecycleSnapshot(ctx).getOrNull()
      val billing = billingRepository.loadBillingSnapshot(ctx).getOrNull()
      val governance = governanceRepository.loadSnapshot(ctx).getOrNull()
      val support = supportRepository.loadSnapshot(ctx).getOrNull()

      _uiState.update {
        it.copy(
          isLoading = false,
          dashboard = dashboard,
          company = company,
          branches = branches,
          users = users,
          invitations = invitations,
          roles = roles,
          subscription = subscription,
          plans = plans,
          invoices = invoicesResult.getOrDefault(emptyList()),
          billingAccessDeniedNote = invoicesResult.exceptionOrNull()?.message,
          modules = modules,
          policies = policies,
          integrations = integrations,
          securitySettings = securitySettings,
          sessions = sessions,
          securityEvents = securityEvents,
          auditLogs = auditLogs,
          retentionPolicies = retention,
          privacyRequests = privacy,
          ownershipTransfers = transfers,
          lifecycleSnapshot = lifecycle,
          billingSnapshot = billing,
          governanceSnapshot = governance,
          supportSnapshot = support,
          localizationConfig = localizationByTenant.getOrPut(ctx.tenantId) { IndonesianLocalization.defaultTenantLocalization(ctx.tenantId) },
        )
      }
    }
  }

  fun updateCompany(displayName: String, legalName: String, address: String, effectiveDate: String) {
    val current = _uiState.value.company ?: return
    val ctx = _uiState.value.context
    viewModelScope.launch {
      val updated = current.copy(displayName = displayName.trim(), legalName = legalName.trim(), headquartersAddress = address.trim(), effectiveDate = effectiveDate.trim())
      repository.updateCompanyProfile(ctx, updated)
        .onSuccess {
          showFeedback("Profil perusahaan diperbarui ke v${it.version} (efektif ${it.effectiveDate}).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal memperbarui profil perusahaan.") }
    }
  }

  fun saveBranch(code: String, name: String, city: String, address: String, lat: Double, lng: Double, radius: Int, effectiveDate: String) {
    val ctx = _uiState.value.context
    viewModelScope.launch {
      val branch =
        BranchConfig(
          id = "wp-${code.lowercase().replace(" ", "-")}-${_uiState.value.branches.size + 1}",
          tenantId = ctx.tenantId,
          companyId = ctx.companyId,
          code = code.trim().uppercase(),
          name = name.trim(),
          address = address.trim(),
          city = city.trim(),
          timezone = ctx.timezoneLabel,
          latitude = lat,
          longitude = lng,
          geofenceRadiusMeters = radius,
          employeeCount = 0,
          isHeadquarters = false,
          isActive = true,
          effectiveDate = effectiveDate.trim().ifBlank { "2027-01-01" },
        )
      repository.saveBranch(ctx, branch)
        .onSuccess {
          showFeedback("Cabang ${it.name} (${it.geofenceRadiusMeters}m) disimpan.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal menyimpan cabang.") }
    }
  }

  fun inviteUser(fullName: String, email: String, roleCode: String, branchId: String) {
    val ctx = _uiState.value.context
    viewModelScope.launch {
      repository.createInvitation(ctx, fullName, email, roleCode, branchId)
        .onSuccess {
          showFeedback("Undangan ke ${it.email} dibuat (preview • email gateway Not Configured).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal membuat undangan.") }
    }
  }

  fun resendInvitation(invitationId: String) {
    viewModelScope.launch {
      repository.resendInvitation(_uiState.value.context, invitationId)
        .onSuccess {
          showFeedback("Undangan ke ${it.email} diperpanjang (preview).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mengirim ulang undangan.") }
    }
  }

  fun revokeInvitation(invitationId: String) {
    viewModelScope.launch {
      repository.revokeInvitation(_uiState.value.context, invitationId)
        .onSuccess {
          showFeedback("Undangan ${it.email} dicabut.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mencabut undangan.") }
    }
  }

  fun changeUserStatus(userId: String, target: TenantUserStatus) {
    viewModelScope.launch {
      repository.updateUserStatus(_uiState.value.context, userId, target)
        .onSuccess {
          showFeedback("Status ${it.fullName} diubah ke ${it.status.label}.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mengubah status pengguna.") }
    }
  }

  fun toggleModule(moduleId: String, enable: Boolean) {
    viewModelScope.launch {
      repository.toggleModule(_uiState.value.context, moduleId, enable)
        .onSuccess {
          val msg = if (enable) "Modul ${it.name} diaktifkan." else "Modul ${it.name} dinonaktifkan. Riwayat data tetap utuh."
          showFeedback(msg)
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mengubah modul.") }
    }
  }

  fun updatePolicy(policyId: String, newValue: String, effectiveDate: String) {
    viewModelScope.launch {
      repository.updatePolicyValue(_uiState.value.context, policyId, newValue, effectiveDate)
        .onSuccess {
          showFeedback("Kebijakan ${it.title} diperbarui ke v${it.version}.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal memperbarui kebijakan.") }
    }
  }

  fun updateMfaPolicy(adminOnly: Boolean, allUsers: Boolean) {
    val current = _uiState.value.securitySettings ?: return
    viewModelScope.launch {
      repository.updateSecuritySettings(
        _uiState.value.context,
        current.copy(mfaRequiredForAdmins = adminOnly, mfaRequiredForAllUsers = allUsers),
      )
        .onSuccess {
          showFeedback("Kebijakan MFA diperbarui (preview).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Akses ditolak.") }
    }
  }

  fun revokeSession(sessionId: String) {
    viewModelScope.launch {
      repository.revokeSession(_uiState.value.context, sessionId)
        .onSuccess {
          showFeedback("Sesi ${it.userName} (${it.deviceLabel}) dicabut.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mencabut sesi.") }
    }
  }

  fun filterAuditCategory(category: String) {
    _uiState.update { it.copy(auditCategoryFilter = category) }
    viewModelScope.launch {
      val logs = repository.loadAuditLogs(_uiState.value.context, category).getOrDefault(emptyList())
      _uiState.update { it.copy(auditLogs = logs) }
    }
  }

  fun submitPrivacyRequest(policyId: String, type: PrivacyRequestType, reason: String) {
    viewModelScope.launch {
      repository.submitPrivacyRequest(_uiState.value.context, policyId, type, reason)
        .onSuccess {
          showFeedback("Permintaan ${it.requestType.label} dicatat (status: ${it.status.label}).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Permintaan tertahan aturan retensi.") }
    }
  }

  fun requestOwnershipTransfer(targetUserId: String, reason: String, reAuthenticated: Boolean) {
    viewModelScope.launch {
      repository.requestOwnershipTransfer(_uiState.value.context, targetUserId, reason, reAuthenticated)
        .onSuccess {
          showFeedback("Draf transfer ke ${it.targetUserName} dibuat (eksekusi atomik RPC Supabase: BLOCKED).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mengajukan transfer kepemilikan.") }
    }
  }

  fun updateOnboardingStep(stepCode: OnboardingStepCode, completed: Boolean) {
    viewModelScope.launch {
      lifecycleRepository.updateOnboardingStep(_uiState.value.context, stepCode, completed)
        .onSuccess {
          showFeedback("Onboarding '${stepCode.label}' diperbarui (${it.completionPercent}%).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal memperbarui langkah onboarding.") }
    }
  }

  fun applyIndustryTemplate(templateCode: String) {
    viewModelScope.launch {
      lifecycleRepository.applyIndustryTemplate(_uiState.value.context, templateCode)
        .onSuccess {
          showFeedback("Template industri diterapkan (opsional & bebas diubah).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal menerapkan template industri.") }
    }
  }

  fun requestOwnerRecovery(email: String, reason: String, evidenceRef: String? = null) {
    viewModelScope.launch {
      lifecycleRepository.requestOwnerRecovery(_uiState.value.context, email, reason, evidenceRef)
        .onSuccess {
          showFeedback("Tiket pemulihan owner dibuat (${it.status.label}).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mengajukan pemulihan owner.") }
    }
  }

  fun requestTenantClosure(reason: String, reAuthenticated: Boolean) {
    viewModelScope.launch {
      lifecycleRepository.requestTenantClosure(_uiState.value.context, reason, reAuthenticated)
        .onSuccess {
          showFeedback("Permintaan penutupan tenant diajukan (${it.status.label}). Data tidak dihapus langsung.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mengajukan penutupan tenant.") }
    }
  }

  fun cancelClosureRequest(closureId: String, reason: String) {
    viewModelScope.launch {
      lifecycleRepository.cancelClosureRequest(_uiState.value.context, closureId, reason)
        .onSuccess {
          showFeedback("Penutupan tenant dibatalkan. Status kembali Aktif.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal membatalkan penutupan tenant.") }
    }
  }

  fun createExportJob(category: TenantExportCategory) {
    viewModelScope.launch {
      lifecycleRepository.createExportJob(_uiState.value.context, category)
        .onSuccess {
          showFeedback("Job ekspor ${it.category.label} siap (SHA-256 tercatat; URL live Storage: BLOCKED).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal membuat job ekspor data.") }
    }
  }

  fun requestPlanChange(targetPlanCode: String, mode: PlanChangeMode) {
    viewModelScope.launch {
      billingRepository.changeSubscriptionPlan(_uiState.value.context, targetPlanCode, mode)
        .onSuccess {
          val warn = if (it.usageWarnings.isNotEmpty()) " (${it.usageWarnings.first()})" else ""
          showFeedback("Perubahan paket ke ${it.subscription.pendingPlanCode ?: it.subscription.snapshotPlanName} dicatat$warn.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mengubah paket langganan.") }
    }
  }

  fun requestCancelSubscriptionAtPeriodEnd(reason: String) {
    viewModelScope.launch {
      billingRepository.requestCancellationAtPeriodEnd(_uiState.value.context, reason)
        .onSuccess {
          showFeedback("Pembatalan dijadwalkan di akhir periode (${it.periodEndLabel}).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mengajukan pembatalan langganan.") }
    }
  }

  fun updateBillingProfile(legalEntityName: String, email: String, address: String, npwpRef: String?) {
    viewModelScope.launch {
      billingRepository.updateBillingProfile(_uiState.value.context, legalEntityName, email, address, npwpRef)
        .onSuccess {
          showFeedback("Profil penagihan ${it.legalEntityName} disimpan.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal memperbarui profil penagihan.") }
    }
  }

  fun duplicateGovernanceRole(code: String, name: String, duplicatedFromCode: String, reason: String) {
    val ctx = _uiState.value.context
    viewModelScope.launch {
      val basePermissions =
        _uiState.value.governanceSnapshot?.roles
          ?.firstOrNull { it.code == duplicatedFromCode }
          ?.permissions
          ?: setOf(TenantPermissions.DASHBOARD_VIEW, TenantPermissions.POLICY_VIEW, TenantPermissions.AUDIT_VIEW)
      governanceRepository.createOrDuplicateCustomRole(
        context = ctx,
        code = code,
        name = name,
        description = "Duplikasi least-privilege dari $duplicatedFromCode",
        permissions = basePermissions,
        duplicatedFromCode = duplicatedFromCode,
        reason = reason,
      )
        .onSuccess {
          showFeedback("Role kustom ${it.code} dibuat dan dicatat di riwayat izin.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal membuat role kustom.") }
    }
  }

  fun setGovernanceAdminActive(membershipId: String, active: Boolean, reason: String) {
    viewModelScope.launch {
      governanceRepository.setAdminMembershipStatus(_uiState.value.context, membershipId, active, reason)
        .onSuccess {
          showFeedback("Akses ${it.fullName} diperbarui (Epoch izin v${it.permissionEpoch}, riwayat tetap utuh).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mengubah status akses admin.") }
    }
  }

  fun decidePrivilegedOperation(requestId: String, approve: Boolean, expectedRevision: Int, reason: String) {
    viewModelScope.launch {
      governanceRepository.decidePrivilegedOperation(_uiState.value.context, requestId, approve, expectedRevision, reason)
        .onSuccess {
          showFeedback("Keputusan operasi berisiko tercatat: ${it.status.label} (${it.approvalsReceived.size}/${it.requiredApprovals}).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Keputusan ditolak oleh aturan tata kelola.") }
    }
  }

  fun publishEnterprisePolicy(policyId: String, expectedRevision: Int) {
    viewModelScope.launch {
      governanceRepository.publishPolicyVersion(_uiState.value.context, policyId, expectedRevision)
        .onSuccess {
          showFeedback("Kebijakan ${it.title} v${it.versionNumber} dipublikasikan.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mempublikasikan kebijakan.") }
    }
  }

  fun revokeSupportAccessGrant(grantId: String, reason: String) {
    viewModelScope.launch {
      governanceRepository.revokeSupportAccessGrant(_uiState.value.context, grantId, reason)
        .onSuccess {
          showFeedback("Akses dukungan ${it.ticketReference} langsung dicabut.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mencabut akses dukungan.") }
    }
  }

  fun toggleSupportOnboardingStage(stage: CustomerOnboardingStage, completed: Boolean) {
    viewModelScope.launch {
      supportRepository.toggleOnboardingStage(_uiState.value.context, stage, completed)
        .onSuccess { snap ->
          _uiState.update { it.copy(supportSnapshot = snap, feedbackMessage = "Tahap ${stage.label} diperbarui (${snap.completionPercent}%).") }
        }
        .onFailure { showFeedback(it.message ?: "Gagal memperbarui tahap onboarding.") }
    }
  }

  fun applySupportIndustryTemplate(template: IndustryTemplateType, selectedDepartments: List<String>) {
    viewModelScope.launch {
      supportRepository.applyIndustryTemplateSelective(_uiState.value.context, template, selectedDepartments)
        .onSuccess { added ->
          showFeedback("Template ${template.industryName} diterapkan (${added.size} departemen baru, tanpa menimpa data lama).")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal menerapkan template industri.") }
    }
  }

  fun completeOnboardingTask(taskId: String, status: OnboardingTaskStatus) {
    viewModelScope.launch {
      supportRepository.updateTaskStatus(_uiState.value.context, taskId, status)
        .onSuccess {
          showFeedback("Tugas '${it.title}' diperbarui ke ${it.status.label}.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal memperbarui tugas onboarding.") }
    }
  }

  fun runEmployeeCsvImport(filename: String, sourceLabel: String, csvContent: String) {
    viewModelScope.launch {
      val key = "csv-${System.currentTimeMillis()}"
      supportRepository.runEmployeeCsvImport(_uiState.value.context, filename, sourceLabel, csvContent, idempotencyKey = key)
        .onSuccess { job ->
          showFeedback("Impor CSV: ${job.importedRows} masuk, ${job.duplicateRows} duplikat, ${job.errorRows} gagal.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal memproses CSV karyawan.") }
    }
  }

  fun searchKnowledgeBase(query: String) {
    viewModelScope.launch {
      supportRepository.loadSnapshot(_uiState.value.context, kbQuery = query)
        .onSuccess { snap -> _uiState.update { it.copy(supportSnapshot = snap) } }
    }
  }

  fun submitKbHelpful(articleId: String, isHelpful: Boolean) {
    viewModelScope.launch {
      supportRepository.submitKbFeedback(_uiState.value.context, articleId, isHelpful)
        .onSuccess {
          showFeedback("Terima kasih atas penilaian artikel.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal menyimpan penilaian artikel.") }
    }
  }

  fun createSupportTicket(category: String, subject: String, description: String, priority: TicketPriority) {
    viewModelScope.launch {
      val key = "tkt-${System.currentTimeMillis()}"
      supportRepository.createSupportTicket(_uiState.value.context, category, subject, description, priority, key)
        .onSuccess {
          showFeedback("Tiket ${it.ticketNumber} berhasil dibuat.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal membuat tiket dukungan.") }
    }
  }

  fun replySupportTicket(ticketId: String, body: String) {
    viewModelScope.launch {
      supportRepository.replyToTicketAsCustomer(_uiState.value.context, ticketId, body)
        .onSuccess {
          showFeedback("Balasan terkirim ke tiket ${it.ticketNumber}.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal mengirim balasan tiket.") }
    }
  }

  fun closeSupportTicket(ticketId: String, expectedRevision: Int) {
    viewModelScope.launch {
      supportRepository.transitionTicketAsCustomer(_uiState.value.context, ticketId, SupportTicketStatus.CLOSED, expectedRevision, "Ditutup oleh perusahaan")
        .onSuccess {
          showFeedback("Tiket ${it.ticketNumber} ditutup.")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal menutup tiket.") }
    }
  }

  fun submitCustomerFeedback(category: FeedbackCategory, rating: Int?, text: String) {
    viewModelScope.launch {
      supportRepository.submitCustomerFeedback(_uiState.value.context, category, null, rating, text)
        .onSuccess {
          showFeedback("Masukan Anda telah dicatat. Terima kasih!")
          refreshAll()
        }
        .onFailure { showFeedback(it.message ?: "Gagal menyimpan masukan.") }
    }
  }

  fun updateTenantLocalization(
    timezone: IndonesianTimezone? = null,
    language: SupportedLanguage? = null,
    cutiBersamaPolicy: CutiBersamaPolicy? = null,
  ) {
    val ctx = _uiState.value.context
    if (!ctx.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
      showFeedback("Izin tenant.company.manage diperlukan untuk mengubah lokalisasi tenant.")
      return
    }
    val current = localizationByTenant.getOrPut(ctx.tenantId) { IndonesianLocalization.defaultTenantLocalization(ctx.tenantId) }
    val updated =
      current.copy(
        timezone = timezone ?: current.timezone,
        primaryLanguage = language ?: current.primaryLanguage,
        cutiBersamaPolicy = cutiBersamaPolicy ?: current.cutiBersamaPolicy,
        revisionNumber = current.revisionNumber + 1,
      )
    localizationByTenant[ctx.tenantId] = updated
    _uiState.update {
      it.copy(
        localizationConfig = updated,
        feedbackMessage = "Lokalisasi ${ctx.companyName} diperbarui: ${updated.timezone.name}, ${updated.primaryLanguage.displayLabel} (v${updated.revisionNumber}).",
      )
    }
  }

  fun loadPtNusaManufakturDemoOrg() {
    val ctx = _uiState.value.context
    if (!ctx.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
      showFeedback("Izin tenant.company.manage diperlukan.")
      return
    }
    _uiState.update {
      it.copy(
        orgBuilderState = PtNusaManufakturDemoSeed.buildDemoOrganization(),
        feedbackMessage = "Dataset demo sintetis PT Nusa Manufaktur Indonesia (2 cabang, 10 departemen, 20 karyawan) dimuat.",
      )
    }
  }

  fun createBlankCustomOrg(legalName: String, companyCode: String, industry: String) {
    val ctx = _uiState.value.context
    if (!ctx.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
      showFeedback("Izin tenant.company.manage diperlukan.")
      return
    }
    OrgBuilderEngine.createBlankTenantOrganization(
      tenantId = "tenant-${companyCode.trim().lowercase()}",
      companyId = "comp-${companyCode.trim().lowercase()}",
      legalName = legalName,
      companyCode = companyCode,
      industry = industry,
      companyEmail = "admin@${companyCode.trim().lowercase()}.example.local",
      isDemoTenant = false,
    ).onSuccess { blank ->
      _uiState.update {
        it.copy(
          orgBuilderState = blank,
          feedbackMessage = "Tenant baru '${blank.company.legalName}' dibuat kosong (0 warisan demo).",
        )
      }
    }.onFailure { showFeedback(it.message ?: "Gagal membuat tenant baru.") }
  }

  fun applyOptionalOrgTemplate(industry: OrgTemplateIndustry) {
    val ctx = _uiState.value.context
    if (!ctx.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
      showFeedback("Izin tenant.company.manage diperlukan.")
      return
    }
    val updated = OrgBuilderEngine.applyOptionalTemplate(_uiState.value.orgBuilderState, industry)
    _uiState.update {
      it.copy(
        orgBuilderState = updated,
        feedbackMessage = "Template opsional ${industry.label} ditambahkan tanpa menimpa struktur aktif.",
      )
    }
  }

  fun addOrgDepartment(code: String, name: String) {
    val ctx = _uiState.value.context
    if (!ctx.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
      showFeedback("Izin tenant.company.manage diperlukan.")
      return
    }
    val cur = _uiState.value.orgBuilderState
    OrgBuilderEngine.createDepartment(
      cur,
      OrgDepartment(id = "dept-${cur.departments.size + 1}-${code.trim().lowercase()}", tenantId = cur.tenantId, code = code, name = name),
    ).onSuccess { next ->
      _uiState.update { it.copy(orgBuilderState = next, feedbackMessage = "Departemen '${name.trim()}' ditambahkan.") }
    }.onFailure { showFeedback(it.message ?: "Gagal menambah departemen.") }
  }

  fun addOrgDivision(code: String, name: String) {
    val ctx = _uiState.value.context
    if (!ctx.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
      showFeedback("Izin tenant.company.manage diperlukan.")
      return
    }
    val cur = _uiState.value.orgBuilderState
    OrgBuilderEngine.createDivision(
      cur,
      OrgDivision(id = "div-${cur.divisions.size + 1}-${code.trim().lowercase()}", tenantId = cur.tenantId, code = code, name = name),
    ).onSuccess { next ->
      _uiState.update { it.copy(orgBuilderState = next, feedbackMessage = "Divisi '${name.trim()}' ditambahkan.") }
    }.onFailure { showFeedback(it.message ?: "Gagal menambah divisi.") }
  }

  fun addOrgJobLevel(code: String, name: String, rankOrder: Int) {
    val ctx = _uiState.value.context
    if (!ctx.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
      showFeedback("Izin tenant.company.manage diperlukan.")
      return
    }
    val cur = _uiState.value.orgBuilderState
    OrgBuilderEngine.createJobLevel(
      cur,
      OrgJobLevel(id = "lvl-${cur.jobLevels.size + 1}-${code.trim().lowercase()}", tenantId = cur.tenantId, code = code, name = name, rankOrder = rankOrder),
    ).onSuccess { next ->
      _uiState.update { it.copy(orgBuilderState = next, feedbackMessage = "Level jabatan '${name.trim()}' ditambahkan.") }
    }.onFailure { showFeedback(it.message ?: "Gagal menambah level jabatan.") }
  }

  fun addOrgPosition(code: String, title: String) {
    val ctx = _uiState.value.context
    if (!ctx.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
      showFeedback("Izin tenant.company.manage diperlukan.")
      return
    }
    val cur = _uiState.value.orgBuilderState
    OrgBuilderEngine.createPosition(
      cur,
      OrgPosition(
        id = "pos-${cur.positions.size + 1}-${code.trim().lowercase()}",
        tenantId = cur.tenantId,
        code = code,
        title = title,
        departmentId = cur.departments.firstOrNull { !it.isArchived }?.id,
        jobLevelId = cur.jobLevels.firstOrNull { !it.isArchived }?.id,
      ),
    ).onSuccess { next ->
      _uiState.update { it.copy(orgBuilderState = next, feedbackMessage = "Jabatan '${title.trim()}' ditambahkan (terpisah dari role aplikasi).") }
    }.onFailure { showFeedback(it.message ?: "Gagal menambah jabatan.") }
  }

  fun showFeedback(message: String) {
    _uiState.update { it.copy(feedbackMessage = message) }
  }

  fun clearFeedback() {
    _uiState.update { it.copy(feedbackMessage = null) }
  }
}
