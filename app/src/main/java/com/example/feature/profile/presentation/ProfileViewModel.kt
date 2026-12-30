package com.example.feature.profile.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.hr.corehr.domain.CoreHrDomainStoreState
import com.example.feature.hr.corehr.domain.CoreHrLifecycleEngine
import com.example.feature.hr.corehr.domain.CoreHrProfileCorrectionRequest
import com.example.feature.profile.data.PreviewBenefitRepository
import com.example.feature.tenant.orgbuilder.data.PtNusaManufakturDemoSeed
import com.example.feature.profile.data.PreviewDirectoryRepository
import com.example.feature.profile.data.PreviewDocumentRepository
import com.example.feature.profile.data.PreviewProfileRepository
import com.example.feature.profile.data.PreviewSettingsRepository
import com.example.feature.profile.domain.ActiveDeviceSession
import com.example.feature.profile.domain.BenefitRepository
import com.example.feature.profile.domain.DirectoryRepository
import com.example.feature.profile.domain.DocumentCategory
import com.example.feature.profile.domain.DocumentRepository
import com.example.feature.profile.domain.EmergencyContactChangeRequest
import com.example.feature.profile.domain.EmployeeActivity
import com.example.feature.profile.domain.EmployeeBenefit
import com.example.feature.profile.domain.EmployeeDirectoryItem
import com.example.feature.profile.domain.EmployeeDocument
import com.example.feature.profile.domain.EmployeeEmergencyContact
import com.example.feature.profile.domain.EmployeeEmployment
import com.example.feature.profile.domain.EmployeeProfileData
import com.example.feature.profile.domain.EmployeeSettings
import com.example.feature.profile.domain.EmploymentHistoryItem
import com.example.feature.profile.domain.OrganizationNode
import com.example.feature.profile.domain.ProfileRepository
import com.example.feature.profile.domain.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ProfileUiState(
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
  val profile: EmployeeProfileData? = null,
  val employment: EmployeeEmployment? = null,
  val employmentHistory: List<EmploymentHistoryItem> = emptyList(),
  val emergencyContacts: List<EmployeeEmergencyContact> = emptyList(),
  val pendingEmergencyRequests: List<EmergencyContactChangeRequest> = emptyList(),
  val activityLogs: List<EmployeeActivity> = emptyList(),
  // Directory
  val directoryItems: List<EmployeeDirectoryItem> = emptyList(),
  val directoryTotalCount: Int = 0,
  val directoryHasMore: Boolean = false,
  val directoryQuery: String = "",
  val directoryDeptFilter: String? = null,
  val directoryBranchFilter: String? = null,
  val directoryPage: Int = 0,
  val availableDepartments: List<Pair<String, String>> = emptyList(),
  val availableBranches: List<Pair<String, String>> = emptyList(),
  val selectedDirectoryMember: EmployeeDirectoryItem? = null,
  // Org Structure
  val orgNodes: List<OrganizationNode> = emptyList(),
  // Documents
  val documents: List<EmployeeDocument> = emptyList(),
  val documentQuery: String = "",
  val selectedDocumentCategory: DocumentCategory? = null,
  val onlyExpiringDocuments: Boolean = false,
  val selectedDocument: EmployeeDocument? = null,
  // Benefits
  val benefits: List<EmployeeBenefit> = emptyList(),
  val selectedBenefit: EmployeeBenefit? = null,
  // Settings
  val settings: EmployeeSettings = EmployeeSettings(),
  val activeSessions: List<ActiveDeviceSession> = emptyList(),
  val coreHrCorrectionRequests: List<CoreHrProfileCorrectionRequest> = emptyList(),
  val feedbackMessage: String? = null,
  val isPreviewData: Boolean = true,
)

class ProfileViewModel(
  private val profileRepository: ProfileRepository = PreviewProfileRepository(),
  private val directoryRepository: DirectoryRepository = PreviewDirectoryRepository(),
  private val documentRepository: DocumentRepository = PreviewDocumentRepository(),
  private val benefitRepository: BenefitRepository = PreviewBenefitRepository(),
  private val settingsRepository: SettingsRepository = PreviewSettingsRepository(),
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
  private val employeeId: String = AttendancePreviewSeed.EMPLOYEE_ID,
  private val debounceMillis: Long = 200L,
) : ViewModel() {

  private val _uiState = MutableStateFlow(ProfileUiState())
  val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

  private var directorySearchJob: Job? = null

  init {
    refreshAll()
  }

  fun refreshAll() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val profileResult = profileRepository.getProfile()
      if (profileResult.isFailure) {
        _uiState.update {
          it.copy(
            isLoading = false,
            errorMessage = profileResult.exceptionOrNull()?.localizedMessage ?: "Gagal memuat profil.",
          )
        }
        return@launch
      }
      val employment = profileRepository.getEmploymentDetails().getOrNull()
      val history = profileRepository.getEmploymentHistory().getOrDefault(emptyList())
      val emergency = profileRepository.getEmergencyContacts().getOrDefault(emptyList())
      val pendingEmergency = profileRepository.getPendingEmergencyChangeRequests().getOrDefault(emptyList())
      val activities = profileRepository.getActivityLogs().getOrDefault(emptyList())
      val dir = directoryRepository.searchDirectory(tenantId, query = _uiState.value.directoryQuery, departmentId = _uiState.value.directoryDeptFilter, branchId = _uiState.value.directoryBranchFilter, page = 0, pageSize = 6).getOrNull()
      val org = directoryRepository.getOrganizationStructure(tenantId).getOrDefault(emptyList())
      val docs = documentRepository.getDocumentsForEmployee(tenantId, employeeId, category = _uiState.value.selectedDocumentCategory, query = _uiState.value.documentQuery, onlyExpiring = _uiState.value.onlyExpiringDocuments).getOrDefault(emptyList())
      val benefits = benefitRepository.getBenefits(tenantId, employeeId).getOrDefault(emptyList())
      val settings = settingsRepository.getSettings().getOrDefault(EmployeeSettings())
      val sessions = settingsRepository.getActiveSessions().getOrDefault(emptyList())

      _uiState.update {
        it.copy(
          isLoading = false,
          profile = profileResult.getOrNull(),
          employment = employment,
          employmentHistory = history,
          emergencyContacts = emergency,
          pendingEmergencyRequests = pendingEmergency,
          activityLogs = activities,
          directoryItems = dir?.items.orEmpty(),
          directoryTotalCount = dir?.totalCount ?: 0,
          directoryHasMore = dir?.hasMore ?: false,
          directoryPage = 0,
          availableDepartments = dir?.availableDepartments.orEmpty(),
          availableBranches = dir?.availableBranches.orEmpty(),
          orgNodes = org,
          documents = docs,
          benefits = benefits,
          settings = settings,
          activeSessions = sessions,
        )
      }
    }
  }

  // Emergency contact change request (always goes to HR approval queue)
  fun submitEmergencyContactChange(
    fullName: String,
    relationship: String,
    phoneNumber: String,
    city: String,
    reason: String,
    onSuccess: () -> Unit,
  ) {
    viewModelScope.launch {
      profileRepository
        .submitEmergencyContactChange(fullName, relationship, phoneNumber, city, reason)
        .onSuccess { req ->
          _uiState.update {
            it.copy(
              pendingEmergencyRequests = listOf(req) + it.pendingEmergencyRequests,
              feedbackMessage = "Permintaan perubahan kontak darurat diajukan (menunggu persetujuan HR).",
            )
          }
          onSuccess()
        }
        .onFailure { err ->
          _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Data kontak darurat tidak valid.") }
        }
    }
  }

  // Directory search + filters + pagination
  fun onDirectoryQueryChange(query: String) {
    _uiState.update { it.copy(directoryQuery = query) }
    directorySearchJob?.cancel()
    directorySearchJob =
      viewModelScope.launch {
        if (debounceMillis > 0) delay(debounceMillis)
        loadDirectory(page = 0)
      }
  }

  fun onDirectoryDeptFilter(departmentId: String?) {
    _uiState.update { it.copy(directoryDeptFilter = departmentId) }
    viewModelScope.launch { loadDirectory(page = 0) }
  }

  fun onDirectoryBranchFilter(branchId: String?) {
    _uiState.update { it.copy(directoryBranchFilter = branchId) }
    viewModelScope.launch { loadDirectory(page = 0) }
  }

  fun loadMoreDirectory() {
    if (!_uiState.value.directoryHasMore) return
    viewModelScope.launch { loadDirectory(page = _uiState.value.directoryPage + 1) }
  }

  private suspend fun loadDirectory(page: Int) {
    val s = _uiState.value
    directoryRepository
      .searchDirectory(tenantId, s.directoryQuery, s.directoryDeptFilter, s.directoryBranchFilter, page, pageSize = 6)
      .onSuccess { res ->
        _uiState.update {
          it.copy(
            directoryItems = res.items,
            directoryTotalCount = res.totalCount,
            directoryHasMore = res.hasMore,
            directoryPage = page,
            availableDepartments = res.availableDepartments,
            availableBranches = res.availableBranches,
          )
        }
      }
  }

  fun selectDirectoryMember(member: EmployeeDirectoryItem?) {
    _uiState.update { it.copy(selectedDirectoryMember = member) }
  }

  // Documents
  fun onDocumentQueryChange(query: String) {
    _uiState.update { it.copy(documentQuery = query) }
    refreshDocuments()
  }

  fun onDocumentCategorySelected(category: DocumentCategory?) {
    _uiState.update { it.copy(selectedDocumentCategory = category) }
    refreshDocuments()
  }

  fun onToggleExpiringDocuments(onlyExpiring: Boolean) {
    _uiState.update { it.copy(onlyExpiringDocuments = onlyExpiring) }
    refreshDocuments()
  }

  private fun refreshDocuments() {
    val s = _uiState.value
    viewModelScope.launch {
      documentRepository
        .getDocumentsForEmployee(tenantId, employeeId, s.selectedDocumentCategory, s.documentQuery, s.onlyExpiringDocuments)
        .onSuccess { list -> _uiState.update { it.copy(documents = list) } }
    }
  }

  fun selectDocument(document: EmployeeDocument?) {
    _uiState.update { it.copy(selectedDocument = document) }
  }

  fun requestDocumentDownload(document: EmployeeDocument) {
    viewModelScope.launch {
      documentRepository
        .requestSignedDownloadUrl(document)
        .onSuccess { _uiState.update { it.copy(feedbackMessage = "Tautan unduhan sementara berhasil dibuat.") } }
        .onFailure { err -> _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Gagal meminta signed URL.") } }
    }
  }

  // Benefits
  fun selectBenefit(benefit: EmployeeBenefit?) {
    _uiState.update { it.copy(selectedBenefit = benefit) }
  }

  // Settings
  fun updateSettings(transform: (EmployeeSettings) -> EmployeeSettings) {
    val updated = transform(_uiState.value.settings)
    viewModelScope.launch {
      settingsRepository.updateSettings(updated).onSuccess { saved ->
        _uiState.update { it.copy(settings = saved, feedbackMessage = "Pengaturan disimpan di pratinjau lokal.") }
      }
    }
  }

  fun submitSelfServiceCorrection(
    fieldName: String,
    requestedValue: String,
    reason: String,
    onSuccess: () -> Unit,
  ) {
    val org = PtNusaManufakturDemoSeed.buildDemoOrganization()
    val seedStore: CoreHrDomainStoreState = CoreHrLifecycleEngine.seedFromPhase00Org(org)
    val actorEmpId = seedStore.employees.firstOrNull { it.employeeCode == "NMI-002" }?.id ?: "nmi-emp-02"
    CoreHrLifecycleEngine.submitSelfServiceCorrection(
      store = seedStore.copy(correctionRequests = _uiState.value.coreHrCorrectionRequests),
      actorEmployeeId = actorEmpId,
      fieldName = fieldName,
      requestedValue = requestedValue,
      reason = reason,
    ).onSuccess { next ->
      _uiState.update {
        it.copy(
          coreHrCorrectionRequests = next.correctionRequests,
          feedbackMessage = "Pengajuan koreksi '$fieldName' dikirim ke antrean review HR.",
        )
      }
      onSuccess()
    }.onFailure { err ->
      _uiState.update {
        it.copy(feedbackMessage = err.localizedMessage ?: "Field ini tidak dapat diubah langsung oleh karyawan.")
      }
    }
  }

  fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null) }
}
