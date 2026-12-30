package com.example.feature.tenant.orgbuilder.domain

import com.example.core.localization.IndonesianTimezone
import com.example.core.model.NexRole

enum class CompanyStatus(val label: String) {
  DRAFT("Draf"),
  ACTIVE("Aktif"),
  SUSPENDED("Ditangguhkan"),
  ARCHIVED("Diarsipkan"),
}

data class CompanyRegistrationProfile(
  val companyId: String,
  val tenantId: String,
  val legalName: String,
  val commercialName: String,
  val companyCode: String,
  val industry: String,
  val businessType: String = "PT",
  val companyEmail: String,
  val companyPhone: String = "",
  val website: String = "",
  val registeredAddress: String = "",
  val operationalAddress: String = "",
  val country: String = "Indonesia",
  val province: String = "",
  val cityRegency: String = "",
  val postalCode: String = "",
  val timezone: IndonesianTimezone = IndonesianTimezone.WIB,
  val currency: String = "IDR",
  val logoRef: String? = null,
  val status: CompanyStatus = CompanyStatus.ACTIVE,
  val registrationDateIso: String = "2026-12-28",
  val subscriptionId: String? = null,
  val isDemoTenant: Boolean = false,
)

enum class OrgBranchType(val label: String) {
  HEAD_OFFICE("Head Office"),
  FACTORY("Factory"),
  WAREHOUSE("Warehouse"),
  RETAIL_OUTLET("Retail Outlet"),
  REGIONAL_OFFICE("Regional Office"),
  CUSTOM("Custom"),
}

data class OrgBranch(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val branchType: OrgBranchType,
  val customTypeLabel: String? = null,
  val city: String = "",
  val timezone: IndonesianTimezone = IndonesianTimezone.WIB,
  val isArchived: Boolean = false,
)

enum class OrgUnitLevel(val label: String) {
  DIVISION("Divisi"),
  SUBDEPARTMENT("Subdepartemen"),
  TEAM("Tim"),
  UNIT("Unit"),
}

data class OrgDivision(
  val id: String,
  val tenantId: String,
  val parentDivisionId: String? = null,
  val unitLevel: OrgUnitLevel = OrgUnitLevel.DIVISION,
  val code: String,
  val name: String,
  val headEmployeeId: String? = null,
  val isArchived: Boolean = false,
)

data class OrgDepartment(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val divisionId: String? = null,
  val parentDepartmentId: String? = null,
  val headEmployeeId: String? = null,
  val isArchived: Boolean = false,
)

data class OrgJobLevel(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val rankOrder: Int,
  val isActive: Boolean = true,
  val isArchived: Boolean = false,
)

data class OrgPosition(
  val id: String,
  val tenantId: String,
  val code: String,
  val title: String,
  val departmentId: String? = null,
  val divisionId: String? = null,
  val jobLevelId: String? = null,
  val isArchived: Boolean = false,
  val grantsApplicationRoleAutomatically: Boolean = false, // Always false by architecture
)

data class ReportingLine(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val managerEmployeeId: String,
  val effectiveFromIso: String,
  val effectiveToIso: String? = null,
  val isActive: Boolean = true,
)

enum class EmployeeLifecycleState(val label: String) {
  DRAFT("Draf"),
  ACTIVE("Aktif"),
  ON_LEAVE("Cuti"),
  SUSPENDED("Ditangguhkan"),
  RESIGNED("Mengundurkan Diri"),
  TERMINATED("Berakhir"),
  ARCHIVED("Diarsipkan"),
}

data class OrgEmployeeRecord(
  val id: String,
  val tenantId: String,
  val employeeCode: String,
  val fullName: String,
  val workEmail: String,
  val phone: String = "",
  val employmentStatus: String = "PKWTT",
  val employmentType: String = "FULL_TIME",
  val hireDateIso: String = "2026-01-15",
  val branchId: String,
  val departmentId: String,
  val divisionId: String? = null,
  val positionId: String,
  val jobLevelId: String,
  val managerEmployeeId: String? = null,
  val workScheduleCode: String = "REGULER-WIB",
  val lifecycleState: EmployeeLifecycleState = EmployeeLifecycleState.ACTIVE,
  val isSyntheticDemo: Boolean = false,
)

/**
 * Strictly separates Application Access Role (`NexRole`) from Organizational Job Title (`OrgPosition`).
 * A Tenant Owner may be a non-employee company account (`employeeId == null`).
 */
data class ApplicationRoleAssignment(
  val accountId: String,
  val tenantId: String,
  val displayName: String,
  val accountEmail: String,
  val applicationRole: NexRole,
  val employeeId: String? = null,
  val scopeSummary: String = "Tenant",
)

data class WorkSchedulePolicyFoundation(
  val code: String,
  val tenantId: String,
  val name: String,
  val timezone: IndonesianTimezone,
  val workdaysIso: Set<Int>, // 1=Mon..7=Sun
  val startTimeLabel: String,
  val endTimeLabel: String,
  val branchId: String? = null,
  val departmentId: String? = null,
)

enum class OrgTemplateIndustry(val label: String) {
  MANUFACTURING("Manufacturing"),
  RETAIL("Retail"),
  FNB("Food & Beverage"),
  CONSTRUCTION("Construction"),
  HEALTHCARE("Healthcare"),
  TECHNOLOGY("Technology"),
  PROFESSIONAL_SERVICES("Professional Services"),
}

data class IndustryOrgTemplate(
  val industry: OrgTemplateIndustry,
  val suggestedBranchTypes: List<Pair<OrgBranchType, String>>,
  val suggestedDepartments: List<Pair<String, String>>,
  val suggestedPositions: List<Pair<String, String>>,
  val suggestedJobLevels: List<Pair<String, String>>,
  val suggestedSchedules: List<String>,
  val legalDisclaimer: String = "Template opsional sebagai titik awal dan dapat diubah bebas; bukan ketentuan hukum.",
)

data class DemoSyntheticTransactionSummary(
  val tenantId: String,
  val isSyntheticTestOnly: Boolean = true,
  val attendanceSamplesCount: Int,
  val leaveSamplesCount: Int,
  val approvalSamplesCount: Int,
  val payrollTestPeriodLabel: String,
  val payrollBasisNote: String,
)

data class TenantOrganizationState(
  val tenantId: String,
  val company: CompanyRegistrationProfile,
  val branches: List<OrgBranch> = emptyList(),
  val divisions: List<OrgDivision> = emptyList(),
  val departments: List<OrgDepartment> = emptyList(),
  val jobLevels: List<OrgJobLevel> = emptyList(),
  val positions: List<OrgPosition> = emptyList(),
  val employees: List<OrgEmployeeRecord> = emptyList(),
  val reportingLines: List<ReportingLine> = emptyList(),
  val roleAssignments: List<ApplicationRoleAssignment> = emptyList(),
  val schedules: List<WorkSchedulePolicyFoundation> = emptyList(),
  val syntheticTransactionSummary: DemoSyntheticTransactionSummary? = null,
)

data class OrgChartNodeView(
  val employeeId: String,
  val fullName: String,
  val employeeCode: String,
  val positionTitle: String,
  val jobLevelName: String,
  val departmentName: String,
  val branchName: String,
  val depth: Int,
  val hasChildren: Boolean,
  val isExpanded: Boolean,
)
