package com.example.feature.profile.domain

interface ProfileRepository {
  suspend fun getProfile(): Result<EmployeeProfileData>
  suspend fun getEmploymentDetails(): Result<EmployeeEmployment>
  suspend fun getEmploymentHistory(): Result<List<EmploymentHistoryItem>>
  suspend fun getEmergencyContacts(): Result<List<EmployeeEmergencyContact>>
  suspend fun getPendingEmergencyChangeRequests(): Result<List<EmergencyContactChangeRequest>>
  suspend fun submitEmergencyContactChange(
    fullName: String,
    relationship: String,
    phoneNumber: String,
    city: String,
    reason: String,
  ): Result<EmergencyContactChangeRequest>
  suspend fun getActivityLogs(): Result<List<EmployeeActivity>>
}

interface DirectoryRepository {
  suspend fun searchDirectory(
    tenantId: String,
    query: String,
    departmentId: String? = null,
    branchId: String? = null,
    page: Int = 0,
    pageSize: Int = 10,
  ): Result<DirectoryPageResult>
  suspend fun getOrganizationStructure(tenantId: String): Result<List<OrganizationNode>>
}

data class DirectoryPageResult(
  val items: List<EmployeeDirectoryItem>,
  val totalCount: Int,
  val hasMore: Boolean,
  val availableDepartments: List<Pair<String, String>>,
  val availableBranches: List<Pair<String, String>>,
)

interface DocumentRepository {
  suspend fun getDocumentsForEmployee(
    tenantId: String,
    employeeId: String,
    category: DocumentCategory? = null,
    query: String = "",
    onlyExpiring: Boolean = false,
  ): Result<List<EmployeeDocument>>

  /**
   * Requests a short-lived signed URL from Supabase Storage private bucket.
   * Returns failure honestly when backend is not configured.
   */
  suspend fun requestSignedDownloadUrl(document: EmployeeDocument): Result<String>
}

interface BenefitRepository {
  suspend fun getBenefits(tenantId: String, employeeId: String): Result<List<EmployeeBenefit>>
}

interface SettingsRepository {
  suspend fun getSettings(): Result<EmployeeSettings>
  suspend fun updateSettings(settings: EmployeeSettings): Result<EmployeeSettings>
  suspend fun getActiveSessions(): Result<List<ActiveDeviceSession>>
}
