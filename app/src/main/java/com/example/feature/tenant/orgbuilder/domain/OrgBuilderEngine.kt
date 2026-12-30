package com.example.feature.tenant.orgbuilder.domain

import com.example.core.localization.IndonesianTimezone
import com.example.core.model.NexRole
import com.example.feature.tenant.support.domain.ImportColumnMapping
import com.example.feature.tenant.support.domain.ImportRowStatus
import com.example.feature.tenant.support.domain.OnboardingSupportRules

/**
 * Pure-Kotlin Dynamic Organization Builder Engine & Optional Industry Template Catalog.
 * Enforces:
 * - Zero hardcoded global company/department structures.
 * - Strict tenant_id isolation (cross-tenant references and accesses rejected).
 * - Cycle detection for reporting lines.
 * - Strict separation of Application Roles vs Job Titles.
 */
object OrgBuilderEngine {

  fun createBlankTenantOrganization(
    tenantId: String,
    companyId: String,
    legalName: String,
    commercialName: String = legalName,
    companyCode: String,
    industry: String,
    companyEmail: String,
    timezone: IndonesianTimezone = IndonesianTimezone.WIB,
    isDemoTenant: Boolean = false,
  ): Result<TenantOrganizationState> {
    if (tenantId.isBlank() || legalName.isBlank() || companyCode.isBlank() || companyEmail.isBlank()) {
      return Result.failure(IllegalArgumentException("tenantId, legalName, companyCode, dan companyEmail wajib diisi."))
    }
    return Result.success(
      TenantOrganizationState(
        tenantId = tenantId.trim(),
        company =
          CompanyRegistrationProfile(
            companyId = companyId.trim(),
            tenantId = tenantId.trim(),
            legalName = legalName.trim(),
            commercialName = commercialName.trim(),
            companyCode = companyCode.trim().uppercase(),
            industry = industry.trim(),
            companyEmail = companyEmail.trim().lowercase(),
            timezone = timezone,
            isDemoTenant = isDemoTenant,
          ),
      )
    )
  }

  fun createBranch(org: TenantOrganizationState, branch: OrgBranch): Result<TenantOrganizationState> {
    if (branch.tenantId != org.tenantId) {
      return Result.failure(SecurityException("Cross-tenant branch creation denied."))
    }
    val codeNorm = branch.code.trim().uppercase()
    if (codeNorm.isEmpty() || branch.name.isBlank()) {
      return Result.failure(IllegalArgumentException("Kode dan nama cabang wajib diisi."))
    }
    if (org.branches.any { it.code.equals(codeNorm, ignoreCase = true) }) {
      return Result.failure(IllegalStateException("Kode cabang $codeNorm sudah ada di tenant ini."))
    }
    return Result.success(org.copy(branches = org.branches + branch.copy(code = codeNorm, name = branch.name.trim())))
  }

  fun createDivision(org: TenantOrganizationState, division: OrgDivision): Result<TenantOrganizationState> {
    if (division.tenantId != org.tenantId) {
      return Result.failure(SecurityException("Cross-tenant division creation denied."))
    }
    if (division.parentDivisionId != null && org.divisions.none { it.id == division.parentDivisionId && it.tenantId == org.tenantId }) {
      return Result.failure(IllegalArgumentException("Parent divisi tidak ditemukan di tenant ini."))
    }
    val codeNorm = division.code.trim().uppercase()
    if (codeNorm.isEmpty() || division.name.isBlank()) {
      return Result.failure(IllegalArgumentException("Kode dan nama divisi/unit wajib diisi."))
    }
    if (org.divisions.any { it.code.equals(codeNorm, ignoreCase = true) }) {
      return Result.failure(IllegalStateException("Kode unit $codeNorm sudah terdaftar."))
    }
    return Result.success(org.copy(divisions = org.divisions + division.copy(code = codeNorm, name = division.name.trim())))
  }

  fun createDepartment(org: TenantOrganizationState, dept: OrgDepartment): Result<TenantOrganizationState> {
    if (dept.tenantId != org.tenantId) {
      return Result.failure(SecurityException("Cross-tenant department creation denied."))
    }
    if (dept.divisionId != null && org.divisions.none { it.id == dept.divisionId && it.tenantId == org.tenantId }) {
      return Result.failure(IllegalArgumentException("Divisi rujukan tidak valid pada tenant ini."))
    }
    if (dept.parentDepartmentId != null && org.departments.none { it.id == dept.parentDepartmentId && it.tenantId == org.tenantId }) {
      return Result.failure(IllegalArgumentException("Parent departemen tidak ditemukan di tenant ini."))
    }
    val codeNorm = dept.code.trim().uppercase()
    if (codeNorm.isEmpty() || dept.name.isBlank()) {
      return Result.failure(IllegalArgumentException("Kode dan nama departemen wajib diisi."))
    }
    if (org.departments.any { it.code.equals(codeNorm, ignoreCase = true) }) {
      return Result.failure(IllegalStateException("Kode departemen $codeNorm sudah terdaftar."))
    }
    return Result.success(org.copy(departments = org.departments + dept.copy(code = codeNorm, name = dept.name.trim())))
  }

  fun renameDepartment(org: TenantOrganizationState, departmentId: String, newName: String): Result<TenantOrganizationState> {
    val idx = org.departments.indexOfFirst { it.id == departmentId }
    if (idx < 0) return Result.failure(IllegalArgumentException("Departemen tidak ditemukan."))
    if (newName.isBlank()) return Result.failure(IllegalArgumentException("Nama baru departemen tidak boleh kosong."))
    val updated = org.departments.toMutableList()
    updated[idx] = updated[idx].copy(name = newName.trim())
    return Result.success(org.copy(departments = updated))
  }

  fun archiveDepartment(org: TenantOrganizationState, departmentId: String): Result<TenantOrganizationState> {
    val idx = org.departments.indexOfFirst { it.id == departmentId }
    if (idx < 0) return Result.failure(IllegalArgumentException("Departemen tidak ditemukan."))
    val activeEmployeesInDept = org.employees.count { it.departmentId == departmentId && it.lifecycleState == EmployeeLifecycleState.ACTIVE }
    if (activeEmployeesInDept > 0) {
      return Result.failure(IllegalStateException("Departemen masih memiliki $activeEmployeesInDept karyawan aktif. Pindahkan terlebih dahulu sebelum arsip."))
    }
    val updated = org.departments.toMutableList()
    updated[idx] = updated[idx].copy(isArchived = true)
    return Result.success(org.copy(departments = updated))
  }

  fun createJobLevel(org: TenantOrganizationState, level: OrgJobLevel): Result<TenantOrganizationState> {
    if (level.tenantId != org.tenantId) {
      return Result.failure(SecurityException("Cross-tenant job level denied."))
    }
    val codeNorm = level.code.trim().uppercase()
    if (codeNorm.isEmpty() || level.name.isBlank() || level.rankOrder < 1) {
      return Result.failure(IllegalArgumentException("Kode, nama, dan rank (>= 1) level jabatan wajib valid."))
    }
    if (org.jobLevels.any { it.code.equals(codeNorm, ignoreCase = true) }) {
      return Result.failure(IllegalStateException("Kode level $codeNorm sudah ada."))
    }
    return Result.success(org.copy(jobLevels = (org.jobLevels + level.copy(code = codeNorm, name = level.name.trim())).sortedBy { it.rankOrder }))
  }

  fun createPosition(org: TenantOrganizationState, position: OrgPosition): Result<TenantOrganizationState> {
    if (position.tenantId != org.tenantId) {
      return Result.failure(SecurityException("Cross-tenant position denied."))
    }
    if (position.departmentId != null && org.departments.none { it.id == position.departmentId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Departemen jabatan tidak valid atau diarsipkan."))
    }
    if (position.jobLevelId != null && org.jobLevels.none { it.id == position.jobLevelId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Level jabatan tidak valid."))
    }
    val codeNorm = position.code.trim().uppercase()
    if (codeNorm.isEmpty() || position.title.isBlank()) {
      return Result.failure(IllegalArgumentException("Kode dan judul jabatan wajib diisi."))
    }
    if (org.positions.any { it.code.equals(codeNorm, ignoreCase = true) }) {
      return Result.failure(IllegalStateException("Kode jabatan $codeNorm sudah ada."))
    }
    // Enforce invariant: job title never grants app permissions automatically
    val safePos = position.copy(code = codeNorm, title = position.title.trim(), grantsApplicationRoleAutomatically = false)
    return Result.success(org.copy(positions = org.positions + safePos))
  }

  fun addEmployee(org: TenantOrganizationState, emp: OrgEmployeeRecord): Result<TenantOrganizationState> {
    if (emp.tenantId != org.tenantId) {
      return Result.failure(SecurityException("Cross-tenant employee creation denied."))
    }
    if (org.branches.none { it.id == emp.branchId && it.tenantId == org.tenantId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Cabang tidak valid atau berasal dari tenant lain."))
    }
    if (org.departments.none { it.id == emp.departmentId && it.tenantId == org.tenantId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Departemen tidak valid atau berasal dari tenant lain."))
    }
    if (emp.divisionId != null && org.divisions.none { it.id == emp.divisionId && it.tenantId == org.tenantId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Divisi tidak valid atau berasal dari tenant lain."))
    }
    if (org.positions.none { it.id == emp.positionId && it.tenantId == org.tenantId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Jabatan tidak valid atau berasal dari tenant lain."))
    }
    if (org.jobLevels.none { it.id == emp.jobLevelId && it.tenantId == org.tenantId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Job level tidak valid atau berasal dari tenant lain."))
    }
    if (emp.managerEmployeeId != null) {
      if (emp.managerEmployeeId == emp.id) {
        return Result.failure(IllegalArgumentException("Karyawan tidak dapat melapor ke diri sendiri."))
      }
      if (org.employees.none { it.id == emp.managerEmployeeId && it.tenantId == org.tenantId }) {
        return Result.failure(IllegalArgumentException("Atasan tidak ditemukan di tenant yang sama."))
      }
    }
    if (org.employees.any { it.employeeCode.equals(emp.employeeCode.trim(), ignoreCase = true) }) {
      return Result.failure(IllegalStateException("Kode karyawan ${emp.employeeCode} sudah ada di tenant ini."))
    }

    val withEmp = org.copy(employees = org.employees + emp.copy(employeeCode = emp.employeeCode.trim().uppercase()))
    return if (emp.managerEmployeeId != null) {
      assignReportingLine(withEmp, emp.id, emp.managerEmployeeId, emp.hireDateIso)
    } else {
      Result.success(withEmp)
    }
  }

  /**
   * Assigns or updates an employee's reporting manager while preventing self-reporting,
   * cross-tenant references, and circular reporting graphs (A -> B -> C -> A).
   */
  fun assignReportingLine(
    org: TenantOrganizationState,
    employeeId: String,
    managerEmployeeId: String,
    effectiveFromIso: String = "2026-12-28",
  ): Result<TenantOrganizationState> {
    if (employeeId == managerEmployeeId) {
      return Result.failure(IllegalArgumentException("Self-reporting dilarang."))
    }
    val emp = org.employees.firstOrNull { it.id == employeeId && it.tenantId == org.tenantId }
      ?: return Result.failure(SecurityException("Karyawan tidak ditemukan pada tenant ${org.tenantId}."))
    val mgr = org.employees.firstOrNull { it.id == managerEmployeeId && it.tenantId == org.tenantId }
      ?: return Result.failure(SecurityException("Manajer tidak ditemukan pada tenant ${org.tenantId}."))

    // Cycle detection: walk active manager chain starting from `mgr`
    val activeManagerByEmp =
      org.reportingLines
        .filter { it.isActive }
        .associate { it.employeeId to it.managerEmployeeId }
        .toMutableMap()
    activeManagerByEmp[emp.id] = mgr.id

    val visited = mutableSetOf<String>()
    var cursor: String? = mgr.id
    while (cursor != null) {
      if (cursor == emp.id) {
        return Result.failure(IllegalStateException("Hubungan pelaporan melingkar (circular reporting) terdeteksi dan ditolak."))
      }
      if (!visited.add(cursor)) break
      cursor = activeManagerByEmp[cursor]
    }

    val updatedLines =
      org.reportingLines.map { line ->
        if (line.employeeId == emp.id && line.isActive) {
          line.copy(isActive = false, effectiveToIso = effectiveFromIso)
        } else {
          line
        }
      } + ReportingLine(
        id = "rl-${org.reportingLines.size + 1}-${emp.id}",
        tenantId = org.tenantId,
        employeeId = emp.id,
        managerEmployeeId = mgr.id,
        effectiveFromIso = effectiveFromIso,
        isActive = true,
      )

    val updatedEmployees =
      org.employees.map { item ->
        if (item.id == emp.id) item.copy(managerEmployeeId = mgr.id) else item
      }

    return Result.success(org.copy(reportingLines = updatedLines, employees = updatedEmployees))
  }

  fun assignApplicationRole(
    org: TenantOrganizationState,
    accountId: String,
    displayName: String,
    accountEmail: String,
    role: NexRole,
    employeeId: String? = null,
    scopeSummary: String = "Tenant",
  ): Result<TenantOrganizationState> {
    if (role == NexRole.PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("PLATFORM_SUPER_ADMIN dilarang diberikan di ruang lingkup tenant Android."))
    }
    if (employeeId != null && org.employees.none { it.id == employeeId && it.tenantId == org.tenantId }) {
      return Result.failure(SecurityException("Referensi karyawan lintas tenant ditolak untuk penetapan role."))
    }
    val next =
      org.roleAssignments.filterNot { it.accountId == accountId } +
        ApplicationRoleAssignment(
          accountId = accountId,
          tenantId = org.tenantId,
          displayName = displayName.trim(),
          accountEmail = accountEmail.trim().lowercase(),
          applicationRole = role,
          employeeId = employeeId,
          scopeSummary = scopeSummary,
        )
    return Result.success(org.copy(roleAssignments = next))
  }

  fun catalogIndustryTemplates(): List<IndustryOrgTemplate> =
    listOf(
      IndustryOrgTemplate(
        industry = OrgTemplateIndustry.MANUFACTURING,
        suggestedBranchTypes = listOf(OrgBranchType.HEAD_OFFICE to "Head Office", OrgBranchType.FACTORY to "Factory Plant"),
        suggestedDepartments = listOf("PRD" to "Production", "QC" to "Quality Control", "MNT" to "Maintenance", "HSE" to "HSE"),
        suggestedPositions = listOf("OP-PRD" to "Operator Produksi", "QC-INSP" to "Quality Control Inspector", "MNT-TECH" to "Maintenance Technician"),
        suggestedJobLevels = listOf("OP" to "Operator", "SPV" to "Supervisor", "MGR" to "Manager", "DIR" to "Director"),
        suggestedSchedules = listOf("Shift 3 Pabrik", "Reguler Kantor"),
      ),
      IndustryOrgTemplate(
        industry = OrgTemplateIndustry.RETAIL,
        suggestedBranchTypes = listOf(OrgBranchType.HEAD_OFFICE to "Kantor Pusat", OrgBranchType.RETAIL_OUTLET to "Gerai Ritel"),
        suggestedDepartments = listOf("STR" to "Store Operations", "MRCH" to "Merchandising", "HR" to "HR & GA"),
        suggestedPositions = listOf("STR-ASSOC" to "Store Associate", "STR-SUP" to "Store Supervisor"),
        suggestedJobLevels = listOf("ASSOC" to "Associate", "SUP" to "Supervisor", "MGR" to "Store Manager"),
        suggestedSchedules = listOf("Shift Toko Pagi/Sore"),
      ),
      IndustryOrgTemplate(
        industry = OrgTemplateIndustry.FNB,
        suggestedBranchTypes = listOf(OrgBranchType.HEAD_OFFICE to "Central Kitchen", OrgBranchType.RETAIL_OUTLET to "Outlet"),
        suggestedDepartments = listOf("KIT" to "Kitchen", "SRV" to "Service", "SC" to "Supply Chain"),
        suggestedPositions = listOf("CHEF" to "Chef / Cook", "OUT-MGR" to "Outlet Manager"),
        suggestedJobLevels = listOf("CREW" to "Crew", "CAPT" to "Captain", "OM" to "Outlet Manager"),
        suggestedSchedules = listOf("Split / Shift Outlet"),
      ),
      IndustryOrgTemplate(
        industry = OrgTemplateIndustry.CONSTRUCTION,
        suggestedBranchTypes = listOf(OrgBranchType.HEAD_OFFICE to "Kantor Pusat", OrgBranchType.REGIONAL_OFFICE to "Site Proyek"),
        suggestedDepartments = listOf("PRJ" to "Project Management", "ENG" to "Site Engineering", "HSE" to "K3 / HSE"),
        suggestedPositions = listOf("SITE-ENG" to "Site Engineer", "PRJ-MGR" to "Project Manager"),
        suggestedJobLevels = listOf("JR" to "Junior", "ENG" to "Engineer", "PM" to "Project Manager"),
        suggestedSchedules = listOf("Roster Proyek 6 Hari"),
      ),
      IndustryOrgTemplate(
        industry = OrgTemplateIndustry.HEALTHCARE,
        suggestedBranchTypes = listOf(OrgBranchType.REGIONAL_OFFICE to "Klinik / Rumah Sakit"),
        suggestedDepartments = listOf("MED" to "Pelayanan Medis", "NRS" to "Keperawatan", "ADM" to "Administrasi"),
        suggestedPositions = listOf("NURSE" to "Perawat", "MED-ADM" to "Admin Medis"),
        suggestedJobLevels = listOf("STF" to "Pelaksana", "KOOR" to "Koordinator", "KA" to "Kepala Instalasi"),
        suggestedSchedules = listOf("Shift Medis 24 Jam"),
      ),
      IndustryOrgTemplate(
        industry = OrgTemplateIndustry.TECHNOLOGY,
        suggestedBranchTypes = listOf(OrgBranchType.HEAD_OFFICE to "HQ / Hybrid Hub"),
        suggestedDepartments = listOf("ENG" to "Engineering", "PRD" to "Product", "OPS" to "People & Ops"),
        suggestedPositions = listOf("SWE" to "Software Engineer", "PM" to "Product Manager"),
        suggestedJobLevels = listOf("JR" to "Junior", "SR" to "Senior", "LEAD" to "Lead / Manager"),
        suggestedSchedules = listOf("Hybrid Fleksibel WIB"),
      ),
      IndustryOrgTemplate(
        industry = OrgTemplateIndustry.PROFESSIONAL_SERVICES,
        suggestedBranchTypes = listOf(OrgBranchType.HEAD_OFFICE to "Kantor Konsultan"),
        suggestedDepartments = listOf("ADV" to "Advisory", "AUD" to "Audit / Assurance", "OPS" to "Operasional"),
        suggestedPositions = listOf("CONS" to "Consultant", "MGR" to "Engagement Manager"),
        suggestedJobLevels = listOf("ASSOC" to "Associate", "SR" to "Senior", "PARTNER" to "Partner / Director"),
        suggestedSchedules = listOf("Senin–Jumat 09:00–18:00"),
      ),
    )

  /**
   * Optional & non-destructive: appends template items that do not collide with existing tenant codes.
   * Never overwrites existing tenant structures.
   */
  fun applyOptionalTemplate(org: TenantOrganizationState, industry: OrgTemplateIndustry): TenantOrganizationState {
    val tpl = catalogIndustryTemplates().first { it.industry == industry }
    var next = org

    tpl.suggestedBranchTypes.forEachIndexed { idx, (type, name) ->
      val code = "TPL-BR-${idx + 1}"
      if (next.branches.none { it.code.equals(code, true) || it.name.equals(name, true) }) {
        next = createBranch(next, OrgBranch("br-tpl-${next.branches.size + 1}", org.tenantId, code, name, type)).getOrDefault(next)
      }
    }
    tpl.suggestedDepartments.forEach { (code, name) ->
      if (next.departments.none { it.code.equals(code, true) }) {
        next = createDepartment(next, OrgDepartment("dept-tpl-${next.departments.size + 1}", org.tenantId, code, name)).getOrDefault(next)
      }
    }
    tpl.suggestedJobLevels.forEachIndexed { idx, (code, name) ->
      if (next.jobLevels.none { it.code.equals(code, true) }) {
        next = createJobLevel(next, OrgJobLevel("lvl-tpl-${next.jobLevels.size + 1}", org.tenantId, code, name, (idx + 1) * 2)).getOrDefault(next)
      }
    }
    val defaultDeptId = next.departments.firstOrNull()?.id
    val defaultLevelId = next.jobLevels.firstOrNull()?.id
    tpl.suggestedPositions.forEach { (code, title) ->
      if (next.positions.none { it.code.equals(code, true) }) {
        next = createPosition(next, OrgPosition("pos-tpl-${next.positions.size + 1}", org.tenantId, code, title, defaultDeptId, null, defaultLevelId)).getOrDefault(next)
      }
    }
    return next
  }

  /** Builds a filtered, searchable, collapsible Org Chart from actual tenant data. */
  fun buildOrgChart(
    org: TenantOrganizationState,
    branchFilterId: String? = null,
    departmentFilterId: String? = null,
    searchQuery: String = "",
    collapsedNodeIds: Set<String> = emptySet(),
  ): List<OrgChartNodeView> {
    if (org.employees.isEmpty()) return emptyList()
    val branchById = org.branches.associateBy { it.id }
    val deptById = org.departments.associateBy { it.id }
    val posById = org.positions.associateBy { it.id }
    val lvlById = org.jobLevels.associateBy { it.id }

    val activeLines = org.reportingLines.filter { it.isActive }.associate { it.employeeId to it.managerEmployeeId }
    val allById = org.employees.associateBy { it.id }
    val childrenMap = org.employees.groupBy { emp -> activeLines[emp.id] ?: emp.managerEmployeeId }

    val query = searchQuery.trim().lowercase()
    val matchingIds =
      org.employees
        .filter { emp ->
          val branchOk = branchFilterId == null || emp.branchId == branchFilterId
          val deptOk = departmentFilterId == null || emp.departmentId == departmentFilterId
          val posName = posById[emp.positionId]?.title.orEmpty()
          val queryOk =
            query.isEmpty() ||
              emp.fullName.lowercase().contains(query) ||
              emp.employeeCode.lowercase().contains(query) ||
              posName.lowercase().contains(query)
          branchOk && deptOk && queryOk
        }
        .map { it.id }
        .toSet()

    // Include ancestors of matching nodes so hierarchy remains intact
    val visibleSet = matchingIds.toMutableSet()
    for (id in matchingIds) {
      var cur = activeLines[id] ?: allById[id]?.managerEmployeeId
      val guard = mutableSetOf<String>()
      while (cur != null && cur in allById && guard.add(cur)) {
        visibleSet += cur
        cur = activeLines[cur] ?: allById[cur]?.managerEmployeeId
      }
    }

    val roots =
      org.employees.filter { emp ->
        val mgrId = activeLines[emp.id] ?: emp.managerEmployeeId
        emp.id in visibleSet && (mgrId == null || mgrId !in visibleSet)
      }

    val output = mutableListOf<OrgChartNodeView>()
    val visited = mutableSetOf<String>()

    fun dfs(emp: OrgEmployeeRecord, depth: Int) {
      if (!visited.add(emp.id) || depth > 25) return
      val childNodes = (childrenMap[emp.id] ?: emptyList()).filter { it.id in visibleSet }
      val isExpanded = emp.id !in collapsedNodeIds
      output +=
        OrgChartNodeView(
          employeeId = emp.id,
          fullName = emp.fullName,
          employeeCode = emp.employeeCode,
          positionTitle = posById[emp.positionId]?.title ?: "Jabatan",
          jobLevelName = lvlById[emp.jobLevelId]?.name ?: "Level",
          departmentName = deptById[emp.departmentId]?.name ?: "Departemen",
          branchName = branchById[emp.branchId]?.name ?: "Cabang",
          depth = depth,
          hasChildren = childNodes.isNotEmpty(),
          isExpanded = isExpanded,
        )
      if (isExpanded) {
        childNodes.sortedBy { it.employeeCode }.forEach { child -> dfs(child, depth + 1) }
      }
    }

    roots.sortedBy { it.employeeCode }.forEach { dfs(it, 0) }
    return output
  }

  data class CsvEmployeeImportOutcome(
    val updatedOrg: TenantOrganizationState,
    val totalRows: Int,
    val importedCount: Int,
    val rejectedRows: List<String>,
  )

  /** Imports employees from CSV against tenant branches, departments, positions & job levels safely. */
  fun importEmployeesFromCsv(
    org: TenantOrganizationState,
    csvContent: String,
    defaultBranchId: String,
    defaultPositionId: String,
    defaultJobLevelId: String,
  ): Result<CsvEmployeeImportOutcome> {
    val existingCodes = org.employees.map { it.employeeCode }.toSet()
    val parsed = OnboardingSupportRules.parseAndValidateEmployeeCsv(csvContent, ImportColumnMapping(), existingCodes)
    if (parsed.isFailure) return Result.failure(parsed.exceptionOrNull()!!)

    val rows = parsed.getOrThrow()
    val rejected = mutableListOf<String>()
    var currentOrg = org
    var imported = 0

    for (row in rows) {
      if (row.status != ImportRowStatus.VALID) {
        rejected += "Baris ${row.rowNumber} (${row.employeeCode}): ${row.errors.joinToString("; ")}"
        continue
      }
      val matchedDept =
        currentOrg.departments.firstOrNull {
          !it.isArchived && (it.name.equals(row.department, true) || it.code.equals(row.department, true))
        }
      if (matchedDept == null) {
        rejected += "Baris ${row.rowNumber} (${row.employeeCode}): Departemen '${row.department}' tidak ditemukan di tenant ini."
        continue
      }
      val newEmp =
        OrgEmployeeRecord(
          id = "emp-imp-${currentOrg.tenantId}-${row.employeeCode.lowercase()}",
          tenantId = currentOrg.tenantId,
          employeeCode = row.employeeCode,
          fullName = row.fullName,
          workEmail = row.email,
          branchId = defaultBranchId,
          departmentId = matchedDept.id,
          positionId = defaultPositionId,
          jobLevelId = defaultJobLevelId,
          hireDateIso = row.joinDate.ifBlank { "2026-12-28" },
        )
      val added = addEmployee(currentOrg, newEmp)
      if (added.isSuccess) {
        currentOrg = added.getOrThrow()
        imported++
      } else {
        rejected += "Baris ${row.rowNumber} (${row.employeeCode}): ${added.exceptionOrNull()?.message}"
      }
    }

    return Result.success(
      CsvEmployeeImportOutcome(
        updatedOrg = currentOrg,
        totalRows = rows.size,
        importedCount = imported,
        rejectedRows = rejected,
      )
    )
  }
}
