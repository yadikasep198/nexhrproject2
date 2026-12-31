package com.example

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollR54FailClosedDefaultsTest {
  private fun read(path: String): String =
    listOf(File(path), File(path.removePrefix("app/"))).firstOrNull { it.exists() }?.readText()
      ?: error("Missing source: $path")

  @Test
  fun payroll_context_defaults_to_no_role_scope_or_permissions() {
    val source = read("app/src/main/java/com/example/feature/payroll/core/domain/PayrollPermissions.kt")
    assertTrue(source.contains("val activeRole: NexRole = NexRole.EMPLOYEE"))
    assertTrue(source.contains("val scopedBranchIds: Set<String> = emptySet()"))
    assertTrue(source.contains("val permissions: Set<String> = emptySet()"))
    assertTrue(source.contains("val isCompanyWideScope: Boolean = false"))
  }

  @Test
  fun default_payroll_ui_state_contains_no_synthetic_tenant_or_employee_identity() {
    val source = read("app/src/main/java/com/example/feature/payroll/presentation/PayrollViewModel.kt")
    assertTrue(source.contains("tenantId = \"\""))
    assertTrue(source.contains("companyId = \"\""))
    assertTrue(source.contains("actorEmployeeId = \"\""))
    assertTrue(source.contains("permissions = emptySet()"))
    val defaultState = source.substringBefore("class PayrollViewModel(")
    assertFalse(defaultState.contains("AttendancePreviewSeed.TENANT_ID"))
    assertFalse(defaultState.contains("emp-payroll-maya"))
  }

  @Test
  fun persona_simulation_is_opt_in_and_enabled_only_by_preview_composition() {
    val vm = read("app/src/main/java/com/example/feature/payroll/presentation/PayrollViewModel.kt")
    val root = read("app/src/main/java/com/example/core/navigation/NexAppRoot.kt")
    assertTrue(vm.contains("private val allowPersonaSimulation: Boolean = false"))
    assertTrue(vm.contains("if (!allowPersonaSimulation) return"))
    assertTrue(root.contains("allowPersonaSimulation = true"))
    assertTrue(root.contains("if (isLiveSupabase) null"))
  }
}
