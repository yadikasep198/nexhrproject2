package com.example.feature.tenant.orgbuilder.data

import com.example.core.localization.IndonesianTimezone
import com.example.core.model.NexRole
import com.example.feature.tenant.orgbuilder.domain.ApplicationRoleAssignment
import com.example.feature.tenant.orgbuilder.domain.CompanyRegistrationProfile
import com.example.feature.tenant.orgbuilder.domain.CompanyStatus
import com.example.feature.tenant.orgbuilder.domain.DemoSyntheticTransactionSummary
import com.example.feature.tenant.orgbuilder.domain.EmployeeLifecycleState
import com.example.feature.tenant.orgbuilder.domain.OrgBranch
import com.example.feature.tenant.orgbuilder.domain.OrgBranchType
import com.example.feature.tenant.orgbuilder.domain.OrgDepartment
import com.example.feature.tenant.orgbuilder.domain.OrgDivision
import com.example.feature.tenant.orgbuilder.domain.OrgEmployeeRecord
import com.example.feature.tenant.orgbuilder.domain.OrgJobLevel
import com.example.feature.tenant.orgbuilder.domain.OrgPosition
import com.example.feature.tenant.orgbuilder.domain.OrgUnitLevel
import com.example.feature.tenant.orgbuilder.domain.ReportingLine
import com.example.feature.tenant.orgbuilder.domain.TenantOrganizationState
import com.example.feature.tenant.orgbuilder.domain.WorkSchedulePolicyFoundation
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe multi-tenant organization store for development, testing & preview.
 * Enforces caller-tenant isolation so Tenant A cannot read, mutate, or delete Tenant B.
 */
class MultiTenantOrganizationStore {
  private val mutex = Mutex()
  private val tenants = LinkedHashMap<String, TenantOrganizationState>()

  suspend fun upsertTenant(callerTenantId: String, org: TenantOrganizationState): Result<TenantOrganizationState> =
    mutex.withLock {
      if (callerTenantId != org.tenantId) {
        return@withLock Result.failure(SecurityException("Cross-tenant write rejected ($callerTenantId -> ${org.tenantId})."))
      }
      tenants[org.tenantId] = org
      Result.success(org)
    }

  suspend fun getTenant(callerTenantId: String, targetTenantId: String): Result<TenantOrganizationState> =
    mutex.withLock {
      if (callerTenantId != targetTenantId) {
        return@withLock Result.failure(SecurityException("Cross-tenant read rejected ($callerTenantId -> $targetTenantId)."))
      }
      val found = tenants[targetTenantId]
        ?: return@withLock Result.failure(NoSuchElementException("Tenant $targetTenantId not found."))
      Result.success(found)
    }

  suspend fun deleteTenant(callerTenantId: String, targetTenantId: String): Result<Unit> =
    mutex.withLock {
      if (callerTenantId != targetTenantId) {
        return@withLock Result.failure(SecurityException("Cross-tenant delete rejected ($callerTenantId -> $targetTenantId)."))
      }
      tenants.remove(targetTenantId)
      Result.success(Unit)
    }

  suspend fun tenantCount(): Int = mutex.withLock { tenants.size }

  suspend fun snapshotIds(): Set<String> = mutex.withLock { tenants.keys.toSet() }
}

/**
 * Deterministic, idempotent synthetic demo company builder:
 *   PT Nusa Manufaktur Indonesia
 *   - 1 Demo Company (`isDemoTenant = true`)
 *   - 2 Branches (Head Office, Factory Plant)
 *   - 10 Departments (exact Phase 00 specification)
 *   - 20 Synthetic Employees (exact 2 per department)
 *   - 6 Android Application Role examples (no PLATFORM_SUPER_ADMIN)
 *   - Zero real NIK / NPWP / bank details / personal data.
 */
object PtNusaManufakturDemoSeed {
  const val DEMO_TENANT_ID = "11111111-1111-4111-8111-000000000001"
  const val DEMO_COMPANY_ID = "22222222-2222-4222-8222-000000000001"
  const val DEMO_COMPANY_NAME = "PT Nusa Manufaktur Indonesia"

  private val branchHoId = "nmi-br-ho"
  private val branchFacId = "nmi-br-fac"

  fun buildDemoOrganization(): TenantOrganizationState {
    val company =
      CompanyRegistrationProfile(
        companyId = DEMO_COMPANY_ID,
        tenantId = DEMO_TENANT_ID,
        legalName = DEMO_COMPANY_NAME,
        commercialName = "Nusa Manufaktur",
        companyCode = "NMI-DEMO",
        industry = "Manufacturing",
        businessType = "PT (Demo Sintetis)",
        companyEmail = "demo-hr@nusa-manufaktur-demo.local",
        companyPhone = "+62-21-0000-0001",
        website = "https://demo.nusa-manufaktur.example.invalid",
        registeredAddress = "Gedung Perkantoran Demo Lt. 5, Jakarta Selatan",
        operationalAddress = "Kawasan Industri Demo Kav. 10, Bekasi",
        country = "Indonesia",
        province = "Jawa Barat",
        cityRegency = "Kabupaten Bekasi",
        postalCode = "17530",
        timezone = IndonesianTimezone.WIB,
        currency = "IDR",
        status = CompanyStatus.ACTIVE,
        registrationDateIso = "2026-01-01",
        isDemoTenant = true,
      )

    val branches =
      listOf(
        OrgBranch(branchHoId, DEMO_TENANT_ID, "NMI-HO", "Head Office", OrgBranchType.HEAD_OFFICE, city = "Jakarta Selatan", timezone = IndonesianTimezone.WIB),
        OrgBranch(branchFacId, DEMO_TENANT_ID, "NMI-FAC", "Factory Plant", OrgBranchType.FACTORY, city = "Kabupaten Bekasi", timezone = IndonesianTimezone.WIB),
      )

    val divisions =
      listOf(
        OrgDivision("nmi-div-ops", DEMO_TENANT_ID, null, OrgUnitLevel.DIVISION, "DIV-OPS", "Operasional Pabrik"),
        OrgDivision("nmi-div-corp", DEMO_TENANT_ID, null, OrgUnitLevel.DIVISION, "DIV-CORP", "Korporat & Komersial"),
      )

    val departments =
      listOf(
        OrgDepartment("nmi-dept-01", DEMO_TENANT_ID, "PRD", "Production", "nmi-div-ops", headEmployeeId = "nmi-emp-01"),
        OrgDepartment("nmi-dept-02", DEMO_TENANT_ID, "QC", "Quality Control", "nmi-div-ops", headEmployeeId = "nmi-emp-03"),
        OrgDepartment("nmi-dept-03", DEMO_TENANT_ID, "MNT", "Maintenance", "nmi-div-ops", headEmployeeId = "nmi-emp-05"),
        OrgDepartment("nmi-dept-04", DEMO_TENANT_ID, "PPIC", "PPIC", "nmi-div-ops", headEmployeeId = "nmi-emp-07"),
        OrgDepartment("nmi-dept-05", DEMO_TENANT_ID, "WHS", "Warehouse & Logistics", "nmi-div-ops", headEmployeeId = "nmi-emp-09"),
        OrgDepartment("nmi-dept-06", DEMO_TENANT_ID, "PRC", "Purchasing", "nmi-div-corp", headEmployeeId = "nmi-emp-11"),
        OrgDepartment("nmi-dept-07", DEMO_TENANT_ID, "HRGA", "Human Resources & General Affairs", "nmi-div-corp", headEmployeeId = "nmi-emp-13"),
        OrgDepartment("nmi-dept-08", DEMO_TENANT_ID, "FIN", "Finance & Accounting", "nmi-div-corp", headEmployeeId = "nmi-emp-15"),
        OrgDepartment("nmi-dept-09", DEMO_TENANT_ID, "SLS", "Sales & Marketing", "nmi-div-corp", headEmployeeId = "nmi-emp-17"),
        OrgDepartment("nmi-dept-10", DEMO_TENANT_ID, "HSE", "Health, Safety & Environment", "nmi-div-ops", headEmployeeId = "nmi-emp-19"),
      )

    val jobLevels =
      listOf(
        OrgJobLevel("nmi-lvl-staff", DEMO_TENANT_ID, "LVL-STAFF", "Staff / Operator", 3),
        OrgJobLevel("nmi-lvl-spv", DEMO_TENANT_ID, "LVL-SPV", "Supervisor", 5),
        OrgJobLevel("nmi-lvl-mgr", DEMO_TENANT_ID, "LVL-MGR", "Manager", 7),
        OrgJobLevel("nmi-lvl-dir", DEMO_TENANT_ID, "LVL-DIR", "Director", 9),
      )

    val positions =
      listOf(
        OrgPosition("nmi-pos-prd-spv", DEMO_TENANT_ID, "PRD-SPV", "Production Supervisor", "nmi-dept-01", "nmi-div-ops", "nmi-lvl-spv"),
        OrgPosition("nmi-pos-prd-op", DEMO_TENANT_ID, "PRD-OP", "Operator Produksi", "nmi-dept-01", "nmi-div-ops", "nmi-lvl-staff"),
        OrgPosition("nmi-pos-qc-spv", DEMO_TENANT_ID, "QC-SPV", "QC Supervisor", "nmi-dept-02", "nmi-div-ops", "nmi-lvl-spv"),
        OrgPosition("nmi-pos-qc-insp", DEMO_TENANT_ID, "QC-INSP", "Quality Control Inspector", "nmi-dept-02", "nmi-div-ops", "nmi-lvl-staff"),
        OrgPosition("nmi-pos-mnt-spv", DEMO_TENANT_ID, "MNT-SPV", "Maintenance Lead", "nmi-dept-03", "nmi-div-ops", "nmi-lvl-spv"),
        OrgPosition("nmi-pos-mnt-tech", DEMO_TENANT_ID, "MNT-TECH", "Maintenance Technician", "nmi-dept-03", "nmi-div-ops", "nmi-lvl-staff"),
        OrgPosition("nmi-pos-ppic-mgr", DEMO_TENANT_ID, "PPIC-MGR", "PPIC & Plant Manager", "nmi-dept-04", "nmi-div-ops", "nmi-lvl-mgr"),
        OrgPosition("nmi-pos-ppic-stf", DEMO_TENANT_ID, "PPIC-STF", "PPIC Planner", "nmi-dept-04", "nmi-div-ops", "nmi-lvl-staff"),
        OrgPosition("nmi-pos-whs-spv", DEMO_TENANT_ID, "WHS-SPV", "Warehouse Supervisor", "nmi-dept-05", "nmi-div-ops", "nmi-lvl-spv"),
        OrgPosition("nmi-pos-whs-stf", DEMO_TENANT_ID, "WHS-STF", "Logistics Staff", "nmi-dept-05", "nmi-div-ops", "nmi-lvl-staff"),
        OrgPosition("nmi-pos-prc-mgr", DEMO_TENANT_ID, "PRC-MGR", "Purchasing Manager", "nmi-dept-06", "nmi-div-corp", "nmi-lvl-mgr"),
        OrgPosition("nmi-pos-prc-stf", DEMO_TENANT_ID, "PRC-STF", "Procurement Staff", "nmi-dept-06", "nmi-div-corp", "nmi-lvl-staff"),
        OrgPosition("nmi-pos-hr-mgr", DEMO_TENANT_ID, "HR-MGR", "HR & GA Manager", "nmi-dept-07", "nmi-div-corp", "nmi-lvl-mgr"),
        OrgPosition("nmi-pos-hr-gen", DEMO_TENANT_ID, "HR-GEN", "HR Generalist", "nmi-dept-07", "nmi-div-corp", "nmi-lvl-staff"),
        OrgPosition("nmi-pos-fin-mgr", DEMO_TENANT_ID, "FIN-MGR", "Finance & Payroll Lead", "nmi-dept-08", "nmi-div-corp", "nmi-lvl-mgr"),
        OrgPosition("nmi-pos-fin-stf", DEMO_TENANT_ID, "FIN-STF", "Finance Staff", "nmi-dept-08", "nmi-div-corp", "nmi-lvl-staff"),
        OrgPosition("nmi-pos-sls-dir", DEMO_TENANT_ID, "SLS-DIR", "Commercial Director", "nmi-dept-09", "nmi-div-corp", "nmi-lvl-dir"),
        OrgPosition("nmi-pos-sls-exec", DEMO_TENANT_ID, "SLS-EXEC", "Sales Executive", "nmi-dept-09", "nmi-div-corp", "nmi-lvl-staff"),
        OrgPosition("nmi-pos-hse-spv", DEMO_TENANT_ID, "HSE-SPV", "HSE Coordinator", "nmi-dept-10", "nmi-div-ops", "nmi-lvl-spv"),
        OrgPosition("nmi-pos-hse-stf", DEMO_TENANT_ID, "HSE-STF", "Safety Officer", "nmi-dept-10", "nmi-div-ops", "nmi-lvl-staff"),
      )

    // 20 synthetic employees — exactly 2 per department, acyclic tree rooted at Commercial Director (nmi-emp-17)
    val employees =
      listOf(
        // 09 Sales & Marketing (root executive nmi-emp-17 -> reports to null)
        emp("nmi-emp-17", "NMI-017", "Kevin Gunawan", branchHoId, "nmi-dept-09", "nmi-div-corp", "nmi-pos-sls-dir", "nmi-lvl-dir", null, "REGULER-HO", "2022-11-21"),
        emp("nmi-emp-18", "NMI-018", "Nadia Putri", branchHoId, "nmi-dept-09", "nmi-div-corp", "nmi-pos-sls-exec", "nmi-lvl-staff", "nmi-emp-17", "REGULER-HO", "2024-06-10"),
        // 04 PPIC (Plant Manager nmi-emp-07 reports to Director nmi-emp-17)
        emp("nmi-emp-07", "NMI-007", "Siti Nurhaliza", branchFacId, "nmi-dept-04", "nmi-div-ops", "nmi-pos-ppic-mgr", "nmi-lvl-mgr", "nmi-emp-17", "REGULER-PABRIK", "2022-09-12"),
        emp("nmi-emp-08", "NMI-008", "Fajar Nugroho", branchFacId, "nmi-dept-04", "nmi-div-ops", "nmi-pos-ppic-stf", "nmi-lvl-staff", "nmi-emp-07", "REGULER-PABRIK", "2024-08-19"),
        // 01 Production
        emp("nmi-emp-01", "NMI-001", "Bambang Hartono", branchFacId, "nmi-dept-01", "nmi-div-ops", "nmi-pos-prd-spv", "nmi-lvl-spv", "nmi-emp-07", "SHIFT-3-PABRIK", "2022-03-01"),
        emp("nmi-emp-02", "NMI-002", "Agus Pratama", branchFacId, "nmi-dept-01", "nmi-div-ops", "nmi-pos-prd-op", "nmi-lvl-staff", "nmi-emp-01", "SHIFT-3-PABRIK", "2024-01-15"),
        // 02 Quality Control
        emp("nmi-emp-03", "NMI-003", "Ratna Sari Dewi", branchFacId, "nmi-dept-02", "nmi-div-ops", "nmi-pos-qc-spv", "nmi-lvl-spv", "nmi-emp-07", "SHIFT-3-PABRIK", "2022-06-10"),
        emp("nmi-emp-04", "NMI-004", "Dimas Prasetyo", branchFacId, "nmi-dept-02", "nmi-div-ops", "nmi-pos-qc-insp", "nmi-lvl-staff", "nmi-emp-03", "SHIFT-3-PABRIK", "2024-04-01"),
        // 03 Maintenance
        emp("nmi-emp-05", "NMI-005", "Hendra Wijaya", branchFacId, "nmi-dept-03", "nmi-div-ops", "nmi-pos-mnt-spv", "nmi-lvl-spv", "nmi-emp-07", "SHIFT-3-PABRIK", "2021-11-01"),
        emp("nmi-emp-06", "NMI-006", "Rizky Maulana", branchFacId, "nmi-dept-03", "nmi-div-ops", "nmi-pos-mnt-tech", "nmi-lvl-staff", "nmi-emp-05", "SHIFT-3-PABRIK", "2024-07-01"),
        // 05 Warehouse & Logistics
        emp("nmi-emp-09", "NMI-009", "Eko Susanto", branchFacId, "nmi-dept-05", "nmi-div-ops", "nmi-pos-whs-spv", "nmi-lvl-spv", "nmi-emp-07", "SHIFT-GUDANG", "2022-02-14"),
        emp("nmi-emp-10", "NMI-010", "Wahyu Hidayat", branchFacId, "nmi-dept-05", "nmi-div-ops", "nmi-pos-whs-stf", "nmi-lvl-staff", "nmi-emp-09", "SHIFT-GUDANG", "2024-05-06"),
        // 10 HSE
        emp("nmi-emp-19", "NMI-019", "Yusuf Ramadhan", branchFacId, "nmi-dept-10", "nmi-div-ops", "nmi-pos-hse-spv", "nmi-lvl-spv", "nmi-emp-07", "REGULER-PABRIK", "2022-04-04"),
        emp("nmi-emp-20", "NMI-020", "Intan Kusuma", branchFacId, "nmi-dept-10", "nmi-div-ops", "nmi-pos-hse-stf", "nmi-lvl-staff", "nmi-emp-19", "REGULER-PABRIK", "2024-10-14"),
        // 06 Purchasing
        emp("nmi-emp-11", "NMI-011", "Maya Puspita", branchHoId, "nmi-dept-06", "nmi-div-corp", "nmi-pos-prc-mgr", "nmi-lvl-mgr", "nmi-emp-17", "REGULER-HO", "2023-01-09"),
        emp("nmi-emp-12", "NMI-012", "Andi Saputra", branchHoId, "nmi-dept-06", "nmi-div-corp", "nmi-pos-prc-stf", "nmi-lvl-staff", "nmi-emp-11", "REGULER-HO", "2024-09-02"),
        // 07 HR & GA
        emp("nmi-emp-13", "NMI-013", "Dina Permatasari", branchHoId, "nmi-dept-07", "nmi-div-corp", "nmi-pos-hr-mgr", "nmi-lvl-mgr", "nmi-emp-17", "REGULER-HO", "2021-08-01"),
        emp("nmi-emp-14", "NMI-014", "Taufik Hidayat", branchFacId, "nmi-dept-07", "nmi-div-corp", "nmi-pos-hr-gen", "nmi-lvl-staff", "nmi-emp-13", "REGULER-PABRIK", "2023-10-01"),
        // 08 Finance & Accounting
        emp("nmi-emp-15", "NMI-015", "Lestari Wulandari", branchHoId, "nmi-dept-08", "nmi-div-corp", "nmi-pos-fin-mgr", "nmi-lvl-mgr", "nmi-emp-17", "REGULER-HO", "2022-05-16"),
        emp("nmi-emp-16", "NMI-016", "Bagus Santoso", branchHoId, "nmi-dept-08", "nmi-div-corp", "nmi-pos-fin-stf", "nmi-lvl-staff", "nmi-emp-15", "REGULER-HO", "2024-02-05"),
      ).sortedBy { it.employeeCode }

    val reportingLines =
      employees.mapNotNull { e ->
        val mgr = e.managerEmployeeId ?: return@mapNotNull null
        ReportingLine("nmi-rl-${e.employeeCode}", DEMO_TENANT_ID, e.id, mgr, e.hireDateIso, null, true)
      }

    // 6 Representative Android Roles (Tenant Owner is a separate company account; zero PLATFORM_SUPER_ADMIN)
    val roleAssignments =
      listOf(
        ApplicationRoleAssignment("nmi-acc-owner", DEMO_TENANT_ID, "Pemilik Perusahaan Demo", "owner@nusa-manufaktur-demo.local", NexRole.TENANT_OWNER, employeeId = null, scopeSummary = "Seluruh Perusahaan (Non-Employee Account)"),
        ApplicationRoleAssignment("nmi-acc-emp", DEMO_TENANT_ID, "Agus Pratama", "agus.pratama@nusa-manufaktur-demo.local", NexRole.EMPLOYEE, employeeId = "nmi-emp-02", scopeSummary = "Akses Pribadi"),
        ApplicationRoleAssignment("nmi-acc-spv", DEMO_TENANT_ID, "Bambang Hartono", "bambang.hartono@nusa-manufaktur-demo.local", NexRole.SUPERVISOR, employeeId = "nmi-emp-01", scopeSummary = "Departemen Production"),
        ApplicationRoleAssignment("nmi-acc-mgr", DEMO_TENANT_ID, "Siti Nurhaliza", "siti.nurhaliza@nusa-manufaktur-demo.local", NexRole.DEPARTMENT_MANAGER, employeeId = "nmi-emp-07", scopeSummary = "Divisi Operasional Pabrik"),
        ApplicationRoleAssignment("nmi-acc-hr", DEMO_TENANT_ID, "Dina Permatasari", "dina.permatasari@nusa-manufaktur-demo.local", NexRole.HR_MANAGER, employeeId = "nmi-emp-13", scopeSummary = "Seluruh Karyawan & Organisasi"),
        ApplicationRoleAssignment("nmi-acc-pay", DEMO_TENANT_ID, "Lestari Wulandari", "lestari.wulandari@nusa-manufaktur-demo.local", NexRole.PAYROLL_ADMIN, employeeId = "nmi-emp-15", scopeSummary = "Payroll & Komponen (Sintetis)"),
      )

    val schedules =
      listOf(
        WorkSchedulePolicyFoundation("REGULER-HO", DEMO_TENANT_ID, "Reguler Head Office", IndonesianTimezone.WIB, setOf(1, 2, 3, 4, 5), "08:30", "17:30", branchId = branchHoId),
        WorkSchedulePolicyFoundation("REGULER-PABRIK", DEMO_TENANT_ID, "Reguler Pabrik", IndonesianTimezone.WIB, setOf(1, 2, 3, 4, 5, 6), "08:00", "16:00", branchId = branchFacId),
        WorkSchedulePolicyFoundation("SHIFT-3-PABRIK", DEMO_TENANT_ID, "Shift 3 Produksi/QC/MNT", IndonesianTimezone.WIB, setOf(1, 2, 3, 4, 5, 6), "07:00", "15:00", branchId = branchFacId),
        WorkSchedulePolicyFoundation("SHIFT-GUDANG", DEMO_TENANT_ID, "Shift Gudang & Logistik", IndonesianTimezone.WIB, setOf(1, 2, 3, 4, 5, 6), "07:30", "15:30", branchId = branchFacId),
      )

    val syntheticTx =
      DemoSyntheticTransactionSummary(
        tenantId = DEMO_TENANT_ID,
        isSyntheticTestOnly = true,
        attendanceSamplesCount = 20,
        leaveSamplesCount = 4,
        approvalSamplesCount = 6,
        payrollTestPeriodLabel = "Desember 2026 (SYNTHETIC_TEST_ONLY)",
        payrollBasisNote = "Nominal sintetis untuk QA/Demo; bukan data gaji maupun pajak riil.",
      )

    return TenantOrganizationState(
      tenantId = DEMO_TENANT_ID,
      company = company,
      branches = branches,
      divisions = divisions,
      departments = departments,
      jobLevels = jobLevels,
      positions = positions,
      employees = employees,
      reportingLines = reportingLines,
      roleAssignments = roleAssignments,
      schedules = schedules,
      syntheticTransactionSummary = syntheticTx,
    )
  }

  suspend fun seedInto(
    store: MultiTenantOrganizationStore,
    isProductionEnvironment: Boolean,
  ): Result<TenantOrganizationState> {
    if (isProductionEnvironment) {
      return Result.failure(SecurityException("Demo seed PT Nusa Manufaktur Indonesia dilarang dijalankan di environment PRODUCTION."))
    }
    val demo = buildDemoOrganization()
    return store.upsertTenant(DEMO_TENANT_ID, demo)
  }

  suspend fun cleanupDemo(
    store: MultiTenantOrganizationStore,
    isProductionEnvironment: Boolean,
  ): Result<Unit> {
    if (isProductionEnvironment) {
      return Result.failure(SecurityException("Demo cleanup dilarang dijalankan di environment PRODUCTION."))
    }
    return store.deleteTenant(DEMO_TENANT_ID, DEMO_TENANT_ID)
  }

  private fun emp(
    id: String,
    code: String,
    name: String,
    branchId: String,
    deptId: String,
    divId: String,
    posId: String,
    lvlId: String,
    mgrId: String?,
    schedule: String,
    hireDate: String,
  ): OrgEmployeeRecord =
    OrgEmployeeRecord(
      id = id,
      tenantId = DEMO_TENANT_ID,
      employeeCode = code,
      fullName = name,
      workEmail = "${name.lowercase().replace(" ", ".")}@nusa-manufaktur-demo.local",
      employmentStatus = "PKWTT",
      employmentType = "FULL_TIME",
      hireDateIso = hireDate,
      branchId = branchId,
      departmentId = deptId,
      divisionId = divId,
      positionId = posId,
      jobLevelId = lvlId,
      managerEmployeeId = mgrId,
      workScheduleCode = schedule,
      lifecycleState = EmployeeLifecycleState.ACTIVE,
      isSyntheticDemo = true,
    )
}
