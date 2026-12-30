package com.example.feature.hr.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.hr.core.data.PreviewHrRepository
import com.example.feature.hr.core.domain.ContractStatus
import com.example.feature.hr.core.domain.EmploymentContract
import com.example.feature.hr.core.domain.HrAnalyticsReportItem
import com.example.feature.hr.core.domain.HrCase
import com.example.feature.hr.core.domain.HrContext
import com.example.feature.hr.core.domain.HrDashboard
import com.example.feature.hr.core.domain.HrDocumentCategory
import com.example.feature.hr.core.domain.HrDocumentRecord
import com.example.feature.hr.core.domain.HrEmployeeDetail
import com.example.feature.hr.core.domain.HrEmployeeSummary
import com.example.feature.hr.core.domain.HrOrgNode
import com.example.feature.hr.core.domain.HrPermissions
import com.example.feature.hr.core.domain.HrProcessRequest
import com.example.feature.hr.core.domain.HrRepository
import com.example.feature.hr.core.domain.HrRequisitionItem
import com.example.feature.hr.core.domain.OffboardingProcess
import com.example.feature.hr.core.domain.OnboardingProcess
import com.example.feature.hr.core.domain.RegulatoryReference
import com.example.feature.hr.corehr.domain.CoreHrBulkImportResult
import com.example.feature.hr.corehr.domain.CoreHrDocumentItem
import com.example.feature.hr.corehr.domain.CoreHrDomainStoreState
import com.example.feature.hr.corehr.domain.CoreHrLifecycleEngine
import com.example.feature.hr.corehr.domain.CoreHrLifecycleState
import com.example.feature.hr.corehr.domain.CoreHrNotificationReminder
import com.example.feature.hr.corehr.domain.CoreHrOnboardingChecklist
import com.example.feature.hr.corehr.domain.CoreHrStagedImportRow
import com.example.feature.hr.corehr.domain.OffboardingExitType
import com.example.feature.hr.corehr.domain.OrgAssignmentChangeType
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.tenant.orgbuilder.data.PtNusaManufakturDemoSeed
import com.example.feature.tenant.orgbuilder.domain.TenantOrganizationState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class HrUiState(
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
  val context: HrContext =
    HrContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyId = "comp-nusantara-01",
      companyName = "PT Nusantara Digital Grup",
      actorEmployeeId = "emp-hr-mgr-dina",
      actorName = "Dina Aulia",
      activeRole = NexRole.HR_MANAGER,
      permissions = HrPermissions.defaultHrManagerPermissions,
    ),
  val dashboard: HrDashboard? = null,
  // Employees
  val employees: List<HrEmployeeSummary> = emptyList(),
  val employeeTotalCount: Int = 0,
  val employeeHasMore: Boolean = false,
  val employeeQuery: String = "",
  val empDeptFilter: String? = null,
  val empBranchFilter: String? = null,
  val empStatusFilter: String? = null,
  val empTypeFilter: String? = null,
  val empContractFilter: ContractStatus? = null,
  val sortByNameAsc: Boolean = true,
  val availableDepartments: List<String> = emptyList(),
  val availableBranches: List<String> = emptyList(),
  val selectedEmployeeDetail: HrEmployeeDetail? = null,
  // HR Processes & Lifecycle
  val contracts: List<EmploymentContract> = emptyList(),
  val documents: List<HrDocumentRecord> = emptyList(),
  val onboardings: List<OnboardingProcess> = emptyList(),
  val offboardings: List<OffboardingProcess> = emptyList(),
  val processRequests: List<HrProcessRequest> = emptyList(),
  val selectedProcess: HrProcessRequest? = null,
  val requisitions: List<HrRequisitionItem> = emptyList(),
  val hrCases: List<HrCase> = emptyList(),
  // Org, Analytics & Regulatory
  val orgNodes: List<HrOrgNode> = emptyList(),
  val analyticsReports: List<HrAnalyticsReportItem> = emptyList(),
  val regulatoryReferences: List<RegulatoryReference> = emptyList(),
  // Phase 01 Core HR & Lifecycle Store (connected to Phase 00 TenantOrganizationState)
  val coreHrOrg: TenantOrganizationState = PtNusaManufakturDemoSeed.buildDemoOrganization(),
  val coreHrStore: CoreHrDomainStoreState =
    CoreHrLifecycleEngine.seedFromPhase00Org(PtNusaManufakturDemoSeed.buildDemoOrganization()),
  val coreHrSelectedEmployeeId: String = "nmi-emp-02",
  val coreHrLastImportResult: CoreHrBulkImportResult? = null,
  val coreHrReminders: List<CoreHrNotificationReminder> = emptyList(),
  val feedbackMessage: String? = null,
) {
  val coreHrSelectedChecklist: CoreHrOnboardingChecklist?
    get() = CoreHrLifecycleEngine.buildOnboardingChecklist(coreHrStore, coreHrOrg, coreHrSelectedEmployeeId).getOrNull()
}

class HrViewModel(
  private val repository: HrRepository = PreviewHrRepository(),
  initialContext: HrContext = HrUiState().context,
  private val debounceMillis: Long = 200L,
) : ViewModel() {

  private val _uiState = MutableStateFlow(HrUiState(context = initialContext))
  val uiState: StateFlow<HrUiState> = _uiState.asStateFlow()

  private var searchJob: Job? = null

  init {
    refreshAll()
  }

  /** Switch context cleanly between HR_ADMIN and HR_MANAGER using real distinct PBAC sets. */
  fun applyRoleContext(role: NexRole) {
    if (role != NexRole.HR_ADMIN && role != NexRole.HR_MANAGER) return
    val newCtx =
      if (role == NexRole.HR_ADMIN) {
        _uiState.value.context.copy(
          activeRole = NexRole.HR_ADMIN,
          actorEmployeeId = "emp-hr-admin-rina",
          actorName = "Rina Kusuma",
          isCompanyWideScope = false,
          permissions = HrPermissions.defaultHrAdminPermissions,
        )
      } else {
        _uiState.value.context.copy(
          activeRole = NexRole.HR_MANAGER,
          actorEmployeeId = "emp-hr-mgr-dina",
          actorName = "Dina Aulia",
          isCompanyWideScope = true,
          permissions = HrPermissions.defaultHrManagerPermissions,
        )
      }
    _uiState.update { it.copy(context = newCtx, selectedEmployeeDetail = null, selectedProcess = null) }
    refreshAll()
  }

  fun refreshAll() {
    val ctx = _uiState.value.context
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val dash = repository.getDashboard(ctx).getOrNull()
      val empPage = repository.searchEmployees(ctx, _uiState.value.employeeQuery, _uiState.value.empDeptFilter, _uiState.value.empBranchFilter, _uiState.value.empStatusFilter, _uiState.value.empTypeFilter, _uiState.value.empContractFilter, _uiState.value.sortByNameAsc, 0, 20).getOrNull()
      val ctrs = repository.getContracts(ctx).getOrDefault(emptyList())
      val docs = repository.getDocuments(ctx).getOrDefault(emptyList())
      val onbs = repository.getOnboardings(ctx).getOrDefault(emptyList())
      val offs = repository.getOffboardings(ctx).getOrDefault(emptyList())
      val procs = repository.getProcessRequests(ctx).getOrDefault(emptyList())
      val reqs = repository.getRequisitions(ctx).getOrDefault(emptyList())
      val cases = repository.getHrCases(ctx).getOrDefault(emptyList())
      val nodes = repository.getOrgNodes(ctx).getOrDefault(emptyList())
      val analytics = repository.getAnalyticsReports(ctx).getOrDefault(emptyList())
      val regs = repository.getRegulatoryReferences(ctx).getOrDefault(emptyList())

      _uiState.update {
        it.copy(
          isLoading = false,
          dashboard = dash,
          employees = empPage?.items.orEmpty(),
          employeeTotalCount = empPage?.totalCount ?: 0,
          employeeHasMore = empPage?.hasMore ?: false,
          availableDepartments = empPage?.availableDepartments.orEmpty(),
          availableBranches = empPage?.availableBranches.orEmpty(),
          contracts = ctrs,
          documents = docs,
          onboardings = onbs,
          offboardings = offs,
          processRequests = procs,
          requisitions = reqs,
          hrCases = cases,
          orgNodes = nodes,
          analyticsReports = analytics,
          regulatoryReferences = regs,
        )
      }
    }
  }

  fun onEmployeeQueryChange(query: String) {
    _uiState.update { it.copy(employeeQuery = query) }
    searchJob?.cancel()
    searchJob = viewModelScope.launch {
      if (debounceMillis > 0) delay(debounceMillis)
      reloadEmployees()
    }
  }

  fun onFilterDepartment(dept: String?) {
    _uiState.update { it.copy(empDeptFilter = dept) }
    viewModelScope.launch { reloadEmployees() }
  }

  fun onFilterBranch(branch: String?) {
    _uiState.update { it.copy(empBranchFilter = branch) }
    viewModelScope.launch { reloadEmployees() }
  }

  fun onFilterStatus(status: String?) {
    _uiState.update { it.copy(empStatusFilter = status) }
    viewModelScope.launch { reloadEmployees() }
  }

  fun onToggleSort() {
    _uiState.update { it.copy(sortByNameAsc = !it.sortByNameAsc) }
    viewModelScope.launch { reloadEmployees() }
  }

  private suspend fun reloadEmployees() {
    val s = _uiState.value
    repository.searchEmployees(s.context, s.employeeQuery, s.empDeptFilter, s.empBranchFilter, s.empStatusFilter, s.empTypeFilter, s.empContractFilter, s.sortByNameAsc, 0, 20)
      .onSuccess { res ->
        _uiState.update { it.copy(employees = res.items, employeeTotalCount = res.totalCount, employeeHasMore = res.hasMore) }
      }
  }

  fun openEmployeeDetail(employeeId: String) {
    viewModelScope.launch {
      repository.getEmployeeDetail(_uiState.value.context, employeeId)
        .onSuccess { detail -> _uiState.update { it.copy(selectedEmployeeDetail = detail) } }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun closeEmployeeDetail() = _uiState.update { it.copy(selectedEmployeeDetail = null) }

  fun createEmployee(fullName: String, code: String, jobTitle: String, dept: String, branch: String, type: String, email: String, onSuccess: () -> Unit) {
    viewModelScope.launch {
      repository.createEmployee(_uiState.value.context, fullName, code, jobTitle, dept, branch, type, email)
        .onSuccess {
          refreshAll()
          _uiState.update { it.copy(feedbackMessage = "Karyawan ditambahkan di pratinjau lokal (wajib Supabase RPC saat live).") }
          onSuccess()
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun transitionContract(contractId: String, nextStatus: ContractStatus) {
    viewModelScope.launch {
      repository.transitionContractStatus(_uiState.value.context, contractId, nextStatus)
        .onSuccess { updated ->
          _uiState.update { s ->
            s.copy(
              contracts = s.contracts.map { if (it.id == updated.id) updated else it },
              feedbackMessage = "Status kontrak diperbarui ke ${updated.status.label} (pratinjau lokal).",
            )
          }
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun verifyDocument(documentId: String, approve: Boolean, reason: String? = null) {
    viewModelScope.launch {
      repository.verifyDocument(_uiState.value.context, documentId, approve, reason)
        .onSuccess { updated ->
          _uiState.update { s ->
            s.copy(
              documents = s.documents.map { if (it.id == updated.id) updated else it },
              feedbackMessage = "Dokumen ditandai ${updated.verificationStatus.label} (private storage pratinjau).",
            )
          }
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun toggleOnboardingTask(processId: String, taskId: String) {
    viewModelScope.launch {
      repository.toggleOnboardingTask(_uiState.value.context, processId, taskId)
        .onSuccess { updated -> _uiState.update { s -> s.copy(onboardings = s.onboardings.map { if (it.id == updated.id) updated else it }) } }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun completeOnboarding(processId: String) {
    viewModelScope.launch {
      repository.completeOnboarding(_uiState.value.context, processId)
        .onSuccess { updated ->
          _uiState.update { s -> s.copy(onboardings = s.onboardings.map { if (it.id == updated.id) updated else it }, feedbackMessage = "Onboarding diselesaikan (pratinjau lokal).") }
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun toggleOffboardingTask(processId: String, taskId: String) {
    viewModelScope.launch {
      repository.toggleOffboardingTask(_uiState.value.context, processId, taskId)
        .onSuccess { updated -> _uiState.update { s -> s.copy(offboardings = s.offboardings.map { if (it.id == updated.id) updated else it }) } }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun selectProcess(req: HrProcessRequest?) = _uiState.update { it.copy(selectedProcess = req) }

  fun decideProcess(requestId: String, action: ApprovalActionType, note: String) {
    viewModelScope.launch {
      repository.decideProcessRequest(_uiState.value.context, requestId, action, note)
        .onSuccess { updated ->
          _uiState.update { s ->
            s.copy(
              processRequests = s.processRequests.map { if (it.id == updated.id) updated else it },
              selectedProcess = updated,
              feedbackMessage = "Proses HR diubah ke ${updated.status.label} (pratinjau lokal — wajib RPC Supabase saat live).",
            )
          }
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  fun decideRequisition(requisitionId: String, approve: Boolean) {
    viewModelScope.launch {
      repository.decideRequisition(_uiState.value.context, requisitionId, approve)
        .onSuccess { updated ->
          _uiState.update { s ->
            s.copy(
              requisitions = s.requisitions.map { if (it.id == updated.id) updated else it },
              feedbackMessage = "Requisition ${updated.status.label} (pratinjau lokal).",
            )
          }
        }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage) } }
    }
  }

  // ---------------------------------------------------------------------------
  // Phase 01 Core HR & Lifecycle Management Actions (State-Engine Backed)
  // ---------------------------------------------------------------------------

  fun selectCoreHrEmployee(employeeId: String) {
    _uiState.update { it.copy(coreHrSelectedEmployeeId = employeeId) }
  }

  fun transitionCoreHrLifecycle(
    employeeId: String,
    nextState: CoreHrLifecycleState,
    effectiveDateIso: String = "2026-12-28",
    reason: String,
  ) {
    val s = _uiState.value
    CoreHrLifecycleEngine.transitionLifecycle(
      store = s.coreHrStore,
      actorId = s.context.actorEmployeeId,
      actorRole = s.context.activeRole,
      employeeId = employeeId,
      nextState = nextState,
      effectiveDateIso = effectiveDateIso,
      reason = reason,
    ).onSuccess { nextStore ->
      _uiState.update {
        it.copy(
          coreHrStore = nextStore,
          feedbackMessage = "Lifecycle diperbarui ke ${nextState.label} (audit trail tercatat).",
        )
      }
    }.onFailure { err ->
      _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Gagal mengubah status lifecycle.") }
    }
  }

  fun executeCoreHrTransfer(
    employeeId: String,
    changeType: OrgAssignmentChangeType,
    newBranchId: String?,
    newDepartmentId: String?,
    newPositionId: String?,
    newJobLevelId: String?,
    effectiveDateIso: String,
    reason: String,
  ) {
    val s = _uiState.value
    CoreHrLifecycleEngine.executeTransfer(
      store = s.coreHrStore,
      org = s.coreHrOrg,
      actorId = s.context.actorEmployeeId,
      actorRole = s.context.activeRole,
      employeeId = employeeId,
      changeType = changeType,
      newBranchId = newBranchId,
      newDepartmentId = newDepartmentId,
      newPositionId = newPositionId,
      newJobLevelId = newJobLevelId,
      effectiveDateIso = effectiveDateIso,
      reason = reason,
    ).onSuccess { nextStore ->
      _uiState.update {
        it.copy(
          coreHrStore = nextStore,
          feedbackMessage = "Mutasi ${changeType.label} berhasil dicatat (riwayat lama tetap terjaga).",
        )
      }
    }.onFailure { err ->
      _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Mutasi gagal divalidasi.") }
    }
  }

  fun linkCoreHrAuthAccount(
    employeeId: String,
    authUserId: String,
    role: NexRole,
  ) {
    val s = _uiState.value
    CoreHrLifecycleEngine.linkEmployeeAuthAccount(
      store = s.coreHrStore,
      actorId = s.context.actorEmployeeId,
      actorRole = s.context.activeRole,
      employeeId = employeeId,
      authUserId = authUserId,
      applicationRole = role,
    ).onSuccess { nextStore ->
      _uiState.update {
        it.copy(
          coreHrStore = nextStore,
          feedbackMessage = "Akun $authUserId ditautkan dengan peran ${role.displayName}.",
        )
      }
    }.onFailure { err ->
      _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Gagal menautkan akun.") }
    }
  }

  fun deactivateOrRevokeCoreHrAccount(
    employeeId: String,
    revokeCompletely: Boolean,
    reason: String,
  ) {
    val s = _uiState.value
    CoreHrLifecycleEngine.deactivateOrRevokeEmployeeAccount(
      store = s.coreHrStore,
      actorId = s.context.actorEmployeeId,
      actorRole = s.context.activeRole,
      employeeId = employeeId,
      revokeCompletely = revokeCompletely,
      reason = reason,
    ).onSuccess { nextStore ->
      _uiState.update {
        it.copy(
          coreHrStore = nextStore,
          feedbackMessage = if (revokeCompletely) "Akses akun dicabut; arsip karyawan tetap utuh." else "Akun dinonaktifkan sementara.",
        )
      }
    }.onFailure { err ->
      _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Gagal mencabut akses akun.") }
    }
  }

  fun uploadCoreHrPrivateDocument(
    employeeId: String,
    title: String,
    category: HrDocumentCategory,
    fileName: String,
    expiryIso: String? = null,
  ) {
    val s = _uiState.value
    val cleanFile = fileName.trim().ifBlank { "dokumen.pdf" }
    val doc =
      CoreHrDocumentItem(
        id = "cdoc-$employeeId-${s.coreHrStore.documents.size + 1}",
        tenantId = s.coreHrStore.tenantId,
        ownerEmployeeId = employeeId,
        category = category,
        title = title.trim().ifBlank { category.label },
        issueDateIso = "2026-12-28",
        expiryDateIso = expiryIso?.takeIf { it.isNotBlank() },
        isPrivate = true,
        privateBucket = "employee-docs-private",
        privateStoragePath = "${s.coreHrStore.tenantId}/employees/$employeeId/$cleanFile",
      )
    CoreHrLifecycleEngine.uploadEmployeeDocument(
      store = s.coreHrStore,
      actorId = s.context.actorEmployeeId,
      actorRole = s.context.activeRole,
      document = doc,
      fileSizeBytes = 256_000L,
    ).onSuccess { nextStore ->
      _uiState.update {
        it.copy(
          coreHrStore = nextStore,
          feedbackMessage = "Dokumen privat '$cleanFile' disimpan (bucket privat).",
        )
      }
    }.onFailure { err ->
      _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Gagal mengunggah dokumen.") }
    }
  }

  fun verifyCoreHrDocument(documentId: String, approve: Boolean) {
    val s = _uiState.value
    CoreHrLifecycleEngine.verifyEmployeeDocument(
      store = s.coreHrStore,
      actorId = s.context.actorEmployeeId,
      actorRole = s.context.activeRole,
      documentId = documentId,
      approve = approve,
    ).onSuccess { nextStore ->
      _uiState.update {
        it.copy(
          coreHrStore = nextStore,
          feedbackMessage = if (approve) "Dokumen terverifikasi HR." else "Dokumen ditolak HR.",
        )
      }
    }.onFailure { err ->
      _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Gagal memverifikasi dokumen.") }
    }
  }

  fun runCoreHrBulkImport(csvContent: String) {
    val s = _uiState.value
    CoreHrLifecycleEngine.stageAndImportBulkCsv(
      store = s.coreHrStore,
      org = s.coreHrOrg,
      actorId = s.context.actorEmployeeId,
      actorRole = s.context.activeRole,
      csvContent = csvContent,
    ).onSuccess { (nextStore, res) ->
      _uiState.update {
        it.copy(
          coreHrStore = nextStore,
          coreHrLastImportResult = res,
          feedbackMessage = "Impor selesai: ${res.importedCount} masuk, ${res.failedCount} gagal.",
        )
      }
    }.onFailure { err ->
      _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Impor CSV gagal.") }
    }
  }

  fun retryCoreHrFailedImport(correctedRows: List<CoreHrStagedImportRow>) {
    val s = _uiState.value
    CoreHrLifecycleEngine.retryFailedImportRows(
      store = s.coreHrStore,
      org = s.coreHrOrg,
      actorId = s.context.actorEmployeeId,
      actorRole = s.context.activeRole,
      correctedRows = correctedRows,
    ).onSuccess { (nextStore, res) ->
      _uiState.update {
        it.copy(
          coreHrStore = nextStore,
          coreHrLastImportResult = res,
          feedbackMessage = "Retry impor: ${res.importedCount} berhasil dipulihkan, ${res.failedCount} gagal.",
        )
      }
    }.onFailure { err ->
      _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Retry impor gagal.") }
    }
  }

  fun initiateCoreHrOffboarding(
    employeeId: String,
    exitType: OffboardingExitType,
    reason: String,
    finalDateIso: String = "2027-01-31",
  ) {
    val s = _uiState.value
    CoreHrLifecycleEngine.initiateOffboarding(
      store = s.coreHrStore,
      actorId = s.context.actorEmployeeId,
      actorRole = s.context.activeRole,
      employeeId = employeeId,
      exitType = exitType,
      reason = reason,
      submittedDateIso = "2026-12-28",
      finalEmploymentDateIso = finalDateIso,
      noticePeriodDays = if (exitType == OffboardingExitType.VOLUNTARY_RESIGNATION) 30 else 0,
    ).onSuccess { nextStore ->
      _uiState.update {
        it.copy(
          coreHrStore = nextStore,
          feedbackMessage = "Offboarding (${exitType.label}) dimulai & checklist serah terima dibuat.",
        )
      }
    }.onFailure { err ->
      _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Gagal memulai offboarding.") }
    }
  }

  fun completeCoreHrOffboardingAndRevoke(offboardingId: String) {
    val s = _uiState.value
    val existing = s.coreHrStore.offboardingRecords.firstOrNull { it.id == offboardingId } ?: return
    val cleared = existing.copy(clearanceItems = existing.clearanceItems.map { it.copy(isCompleted = true) })
    val preStore =
      s.coreHrStore.copy(
        offboardingRecords = s.coreHrStore.offboardingRecords.map { if (it.id == offboardingId) cleared else it },
      )
    CoreHrLifecycleEngine.completeOffboardingAndRevokeAccess(
      store = preStore,
      actorId = s.context.actorEmployeeId,
      actorRole = s.context.activeRole,
      offboardingId = offboardingId,
    ).onSuccess { nextStore ->
      _uiState.update {
        it.copy(
          coreHrStore = nextStore,
          feedbackMessage = "Clearance selesai, akses akun dicabut, & histori kepegawaian dipertahankan.",
        )
      }
    }.onFailure { err ->
      _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Gagal menyelesaikan offboarding.") }
    }
  }

  fun refreshCoreHrReminders() {
    val (nextStore, reminders) = CoreHrLifecycleEngine.generateDeduplicatedReminders(_uiState.value.coreHrStore)
    _uiState.update {
      it.copy(
        coreHrStore = nextStore,
        coreHrReminders = it.coreHrReminders + reminders,
        feedbackMessage =
          if (reminders.isEmpty()) "Tidak ada pengingat baru (deduplikasi aktif)."
          else "${reminders.size} pengingat baru dibuat tanpa duplikasi.",
      )
    }
  }

  fun showFeedback(msg: String) = _uiState.update { it.copy(feedbackMessage = msg) }
  fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null) }
}
