package com.example

import com.example.core.localization.IndonesianTimezone
import com.example.core.model.NexRole
import com.example.feature.tenant.orgbuilder.data.MultiTenantOrganizationStore
import com.example.feature.tenant.orgbuilder.data.PtNusaManufakturDemoSeed
import com.example.feature.tenant.orgbuilder.domain.EmployeeLifecycleState
import com.example.feature.tenant.orgbuilder.domain.OrgBranch
import com.example.feature.tenant.orgbuilder.domain.OrgBranchType
import com.example.feature.tenant.orgbuilder.domain.OrgBuilderEngine
import com.example.feature.tenant.orgbuilder.domain.OrgDepartment
import com.example.feature.tenant.orgbuilder.domain.OrgDivision
import com.example.feature.tenant.orgbuilder.domain.OrgEmployeeRecord
import com.example.feature.tenant.orgbuilder.domain.OrgJobLevel
import com.example.feature.tenant.orgbuilder.domain.OrgPosition
import com.example.feature.tenant.orgbuilder.domain.OrgTemplateIndustry
import com.example.feature.tenant.orgbuilder.domain.OrgUnitLevel
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase00OrgBuilderTest {

  private fun locateRepoFile(relativePath: String): File {
    val candidates = listOf(File(relativePath), File("app/$relativePath"), File("..").resolve(relativePath))
    return candidates.firstOrNull { it.exists() }
      ?: error("File tidak ditemukan: $relativePath (cwd=${File(".").absolutePath})")
  }

  @Test
  fun tenant_isolation_enforced_across_store_and_org_builder_engine() = runBlocking {
    val store = MultiTenantOrganizationStore()
    val tenantA =
      OrgBuilderEngine.createBlankTenantOrganization(
        tenantId = "tenant-a",
        companyId = "comp-a",
        legalName = "PT Alpha Karya",
        companyCode = "ALPHA",
        industry = "Retail",
        companyEmail = "hr@alpha.local",
      ).getOrThrow()
    val tenantB =
      OrgBuilderEngine.createBlankTenantOrganization(
        tenantId = "tenant-b",
        companyId = "comp-b",
        legalName = "PT Beta Solusi",
        companyCode = "BETA",
        industry = "Technology",
        companyEmail = "hr@beta.local",
      ).getOrThrow()

    assertTrue(store.upsertTenant("tenant-a", tenantA).isSuccess)
    assertTrue(store.upsertTenant("tenant-b", tenantB).isSuccess)

    // Cross-tenant store operations must fail with SecurityException
    val readCross = store.getTenant("tenant-a", "tenant-b")
    assertTrue(readCross.isFailure)
    assertTrue(readCross.exceptionOrNull() is SecurityException)

    val writeCross = store.upsertTenant("tenant-a", tenantB)
    assertTrue(writeCross.isFailure)
    assertTrue(writeCross.exceptionOrNull() is SecurityException)

    val deleteCross = store.deleteTenant("tenant-a", "tenant-b")
    assertTrue(deleteCross.isFailure)
    assertTrue(deleteCross.exceptionOrNull() is SecurityException)

    // Cross-tenant OrgBuilderEngine mutations must fail with SecurityException
    assertTrue(
      OrgBuilderEngine.createBranch(
        tenantA,
        OrgBranch("br-x", tenantId = "tenant-b", code = "X", name = "Foreign Branch", branchType = OrgBranchType.CUSTOM),
      ).exceptionOrNull() is SecurityException
    )
    assertTrue(
      OrgBuilderEngine.createDepartment(
        tenantA,
        OrgDepartment("dept-x", tenantId = "tenant-b", code = "FIN", name = "Finance"),
      ).exceptionOrNull() is SecurityException
    )
    assertTrue(
      OrgBuilderEngine.assignApplicationRole(
        tenantA,
        accountId = "acc-super",
        displayName = "Super Admin",
        accountEmail = "super@nexhr.local",
        role = NexRole.PLATFORM_SUPER_ADMIN,
      ).exceptionOrNull() is SecurityException
    )
  }

  @Test
  fun dynamic_org_builder_crud_archive_guard_and_anti_cycle_reporting_lines() {
    var org =
      OrgBuilderEngine.createBlankTenantOrganization(
        tenantId = "tenant-custom",
        companyId = "comp-custom",
        legalName = "PT Custom Dinamis",
        companyCode = "CUST",
        industry = "Logistics",
        companyEmail = "ops@custom.local",
      ).getOrThrow()

    org = OrgBuilderEngine.createBranch(org, OrgBranch("br-1", org.tenantId, "HUB-01", "Gudang Utama", OrgBranchType.WAREHOUSE)).getOrThrow()
    org = OrgBuilderEngine.createDivision(org, OrgDivision("div-1", org.tenantId, null, OrgUnitLevel.DIVISION, "DIV-LOG", "Divisi Logistik")).getOrThrow()
    org = OrgBuilderEngine.createDepartment(org, OrgDepartment("dept-1", org.tenantId, "OPS", "Operasional", "div-1")).getOrThrow()
    org = OrgBuilderEngine.createDepartment(org, OrgDepartment("dept-2", org.tenantId, "ADM", "Administrasi", "div-1")).getOrThrow()
    org = OrgBuilderEngine.renameDepartment(org, "dept-1", "Operasional Gudang").getOrThrow()
    assertEquals("Operasional Gudang", org.departments.first { it.id == "dept-1" }.name)

    org = OrgBuilderEngine.createJobLevel(org, OrgJobLevel("lvl-1", org.tenantId, "MGR", "Manager", 5)).getOrThrow()
    org = OrgBuilderEngine.createJobLevel(org, OrgJobLevel("lvl-2", org.tenantId, "STF", "Staff", 2)).getOrThrow()
    // Sorted by rankOrder ascending
    assertEquals(listOf("lvl-2", "lvl-1"), org.jobLevels.map { it.id })

    // Even if grantsApplicationRoleAutomatically = true is passed, engine forces false
    org = OrgBuilderEngine.createPosition(
      org,
      OrgPosition("pos-1", org.tenantId, "OPS-MGR", "Operations Manager", "dept-1", "div-1", "lvl-1", grantsApplicationRoleAutomatically = true),
    ).getOrThrow()
    assertFalse(org.positions.first().grantsApplicationRoleAutomatically)

    val empA = OrgEmployeeRecord("e-a", org.tenantId, "EMP-01", "Karyawan A", "a@custom.local", branchId = "br-1", departmentId = "dept-1", positionId = "pos-1", jobLevelId = "lvl-1")
    val empB = OrgEmployeeRecord("e-b", org.tenantId, "EMP-02", "Karyawan B", "b@custom.local", branchId = "br-1", departmentId = "dept-1", positionId = "pos-1", jobLevelId = "lvl-2", managerEmployeeId = "e-a")
    val empC = OrgEmployeeRecord("e-c", org.tenantId, "EMP-03", "Karyawan C", "c@custom.local", branchId = "br-1", departmentId = "dept-1", positionId = "pos-1", jobLevelId = "lvl-2", managerEmployeeId = "e-b")
    org = OrgBuilderEngine.addEmployee(org, empA).getOrThrow()
    org = OrgBuilderEngine.addEmployee(org, empB).getOrThrow()
    org = OrgBuilderEngine.addEmployee(org, empC).getOrThrow()

    // Cannot archive department with active employees
    assertTrue(OrgBuilderEngine.archiveDepartment(org, "dept-1").isFailure)
    // Empty department can be archived safely
    val archivedEmpty = OrgBuilderEngine.archiveDepartment(org, "dept-2").getOrThrow()
    assertTrue(archivedEmpty.departments.first { it.id == "dept-2" }.isArchived)

    // Self-reporting rejected
    assertTrue(OrgBuilderEngine.assignReportingLine(org, "e-a", "e-a").isFailure)

    // Circular reporting A -> B -> C -> A (setting e-a's manager to e-c) must be rejected
    val cyclic = OrgBuilderEngine.assignReportingLine(org, "e-a", "e-c")
    assertTrue(cyclic.isFailure)
    assertTrue(cyclic.exceptionOrNull()?.message.orEmpty().contains("melingkar", ignoreCase = true))

    // Valid reassignment e-c -> e-a deactivates previous active line e-c -> e-b and creates new active line
    val reassigned = OrgBuilderEngine.assignReportingLine(org, "e-c", "e-a", "2026-12-29").getOrThrow()
    val cLines = reassigned.reportingLines.filter { it.employeeId == "e-c" }
    assertEquals(2, cLines.size)
    assertEquals(1, cLines.count { it.isActive })
    assertEquals("e-a", cLines.first { it.isActive }.managerEmployeeId)
    assertEquals("2026-12-29", cLines.first { !it.isActive }.effectiveToIso)
  }

  @Test
  fun pt_nusa_manufaktur_demo_dataset_exact_counts_idempotency_and_prod_guard() = runBlocking {
    val store = MultiTenantOrganizationStore()

    // Production environment must reject demo seeding and demo cleanup
    val blockedProdSeed = PtNusaManufakturDemoSeed.seedInto(store, isProductionEnvironment = true)
    assertTrue(blockedProdSeed.isFailure)
    assertTrue(blockedProdSeed.exceptionOrNull() is SecurityException)

    val blockedProdCleanup = PtNusaManufakturDemoSeed.cleanupDemo(store, isProductionEnvironment = true)
    assertTrue(blockedProdCleanup.isFailure)
    assertTrue(blockedProdCleanup.exceptionOrNull() is SecurityException)

    // Seed idempotently twice in non-production
    val first = PtNusaManufakturDemoSeed.seedInto(store, isProductionEnvironment = false).getOrThrow()
    val second = PtNusaManufakturDemoSeed.seedInto(store, isProductionEnvironment = false).getOrThrow()
    assertEquals(1, store.tenantCount())
    assertEquals(first, second)

    // Verify exact PT Nusa Manufaktur Indonesia structure
    assertTrue(first.company.isDemoTenant)
    assertEquals("PT Nusa Manufaktur Indonesia", first.company.legalName)
    assertEquals(IndonesianTimezone.WIB, first.company.timezone)

    // 2 branches: Head Office & Factory Plant
    assertEquals(2, first.branches.size)
    assertEquals(setOf("Head Office", "Factory Plant"), first.branches.map { it.name }.toSet())

    // 10 exact departments
    assertEquals(10, first.departments.size)
    val expectedDepartments = setOf(
      "Production",
      "Quality Control",
      "Maintenance",
      "PPIC",
      "Warehouse & Logistics",
      "Purchasing",
      "Human Resources & General Affairs",
      "Finance & Accounting",
      "Sales & Marketing",
      "Health, Safety & Environment",
    )
    assertEquals(expectedDepartments, first.departments.map { it.name }.toSet())

    // 20 synthetic employees, exact 2 per department
    assertEquals(20, first.employees.size)
    assertTrue(first.employees.all { it.isSyntheticDemo && it.workEmail.endsWith("@nusa-manufaktur-demo.local") && it.lifecycleState == EmployeeLifecycleState.ACTIVE })
    val countPerDept = first.employees.groupingBy { it.departmentId }.eachCount()
    assertEquals(10, countPerDept.size)
    assertTrue(countPerDept.values.all { it == 2 })

    // 6 Android representative roles, TENANT_OWNER is non-employee company account, zero PLATFORM_SUPER_ADMIN
    assertEquals(6, first.roleAssignments.size)
    assertFalse(first.roleAssignments.any { it.applicationRole == NexRole.PLATFORM_SUPER_ADMIN })
    val ownerAssignment = first.roleAssignments.first { it.applicationRole == NexRole.TENANT_OWNER }
    assertNull(ownerAssignment.employeeId)

    // Synthetic transaction summary flagged test-only
    assertNotNull(first.syntheticTransactionSummary)
    assertTrue(first.syntheticTransactionSummary!!.isSyntheticTestOnly)

    // Org chart builds all 20 employees cleanly (acyclic) and supports filtering & collapse
    val fullChart = OrgBuilderEngine.buildOrgChart(first)
    assertEquals(20, fullChart.size)

    val hoBranchId = first.branches.first { it.name == "Head Office" }.id
    val hoChart = OrgBuilderEngine.buildOrgChart(first, branchFilterId = hoBranchId)
    assertTrue(hoChart.isNotEmpty() && hoChart.size < 20)

    val searchBambang = OrgBuilderEngine.buildOrgChart(first, searchQuery = "Bambang")
    assertTrue(searchBambang.any { it.fullName == "Bambang Hartono" })

    val rootId = fullChart.first { it.depth == 0 }.employeeId
    val collapsedChart = OrgBuilderEngine.buildOrgChart(first, collapsedNodeIds = setOf(rootId))
    assertEquals(1, collapsedChart.size)

    // Cleanup removes demo safely
    assertTrue(PtNusaManufakturDemoSeed.cleanupDemo(store, isProductionEnvironment = false).isSuccess)
    assertEquals(0, store.tenantCount())
  }

  @Test
  fun blank_onboarding_has_zero_demo_inheritance_and_templates_and_csv_work_non_destructively() {
    val blank =
      OrgBuilderEngine.createBlankTenantOrganization(
        tenantId = "tenant-new-prod",
        companyId = "comp-new-prod",
        legalName = "PT Pelanggan Mandiri",
        companyCode = "MANDIRI",
        industry = "Healthcare",
        companyEmail = "owner@mandiri.local",
        isDemoTenant = false,
      ).getOrThrow()

    // New tenant starts completely blank without inheriting PT Nusa Manufaktur Indonesia
    assertFalse(blank.company.isDemoTenant)
    assertEquals(0, blank.branches.size)
    assertEquals(0, blank.departments.size)
    assertEquals(0, blank.positions.size)
    assertEquals(0, blank.jobLevels.size)
    assertEquals(0, blank.employees.size)

    // Custom dept added first must NEVER be overwritten by optional templates
    val withCustomDept =
      OrgBuilderEngine.createDepartment(
        blank,
        OrgDepartment("dept-kustom", blank.tenantId, "MED", "Klinik Khusus Custom"),
      ).getOrThrow()

    assertEquals(7, OrgBuilderEngine.catalogIndustryTemplates().size)
    val afterTemplate = OrgBuilderEngine.applyOptionalTemplate(withCustomDept, OrgTemplateIndustry.HEALTHCARE)
    assertEquals("Klinik Khusus Custom", afterTemplate.departments.first { it.code == "MED" }.name)
    assertTrue(afterTemplate.departments.any { it.code == "NRS" })
    assertTrue(afterTemplate.branches.isNotEmpty())
    assertTrue(afterTemplate.jobLevels.isNotEmpty())
    assertTrue(afterTemplate.positions.isNotEmpty())

    // CSV import maps valid employees into tenant departments and reports unmatched departments
    val csv = """
      employee_code,full_name,email,department,join_date
      MND-001,Dr. Ratna Wijaya,ratna@mandiri.local,MED,2026-12-01
      MND-002,Suster Dewi,dewi@mandiri.local,NRS,2026-12-02
      MND-003,Invalid Dept,x@mandiri.local,UNKNOWN_DEPT,2026-12-03
    """.trimIndent()
    val importResult =
      OrgBuilderEngine.importEmployeesFromCsv(
        org = afterTemplate,
        csvContent = csv,
        defaultBranchId = afterTemplate.branches.first().id,
        defaultPositionId = afterTemplate.positions.first().id,
        defaultJobLevelId = afterTemplate.jobLevels.first().id,
      ).getOrThrow()

    assertEquals(3, importResult.totalRows)
    assertEquals(2, importResult.importedCount)
    assertEquals(1, importResult.rejectedRows.size)
    assertEquals(2, importResult.updatedOrg.employees.size)
    assertTrue(importResult.rejectedRows.first().contains("UNKNOWN_DEPT"))
  }

  @Test
  fun phase00_sql_migration_and_seed_meet_security_and_dataset_invariants() {
    val migrationSql = locateRepoFile("supabase/migrations/20261228_phase00_org_builder_foundation.sql").readText()
    val migrationCodeOnly = migrationSql.lines().filterNot { it.trimStart().startsWith("--") }.joinToString("\n")
    assertTrue(migrationSql.contains("ALTER TABLE public.divisions ENABLE ROW LEVEL SECURITY"))
    assertTrue(migrationSql.contains("ALTER TABLE public.job_levels ENABLE ROW LEVEL SECURITY"))
    assertTrue(migrationSql.contains("ALTER TABLE public.reporting_lines ENABLE ROW LEVEL SECURITY"))
    assertFalse(migrationCodeOnly.contains("TO anon", ignoreCase = true))
    assertTrue(migrationSql.contains("trg_validate_reporting_line"))
    assertTrue(migrationSql.contains("rpc_assign_reporting_line"))
    assertTrue(migrationSql.contains("SET search_path = public, auth"))

    val dropCount = Regex("DROP POLICY IF EXISTS", RegexOption.IGNORE_CASE).findAll(migrationSql).count()
    val createCount = Regex("CREATE POLICY", RegexOption.IGNORE_CASE).findAll(migrationSql).count()
    assertEquals("Every CREATE POLICY must have DROP POLICY IF EXISTS", createCount, dropCount)
    assertTrue(createCount >= 6)

    val seedSql = locateRepoFile("supabase/seeds/seed_pt_nusa_manufaktur_indonesia.sql").readText()
    assertTrue(seedSql.contains("DEMO_SEED_BLOCKED"))
    assertTrue(seedSql.contains("'Head Office'"))
    assertTrue(seedSql.contains("'Factory Plant'"))
    assertTrue(seedSql.contains("NMI-020"))
    assertTrue(seedSql.contains("CONFIRM_CLEANUP_DEMO_NMI"))
  }
}
