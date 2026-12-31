package com.example

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollR56RefreshReliabilityTest {
  private fun source(path: String): String =
    listOf(File(path), File(path.removePrefix("app/"))).firstOrNull { it.exists() }?.readText()
      ?: error("Missing source: $path")

  @Test
  fun refresh_captures_repository_failures_instead_of_silently_discarding_them() {
    val vm = source("app/src/main/java/com/example/feature/payroll/presentation/PayrollViewModel.kt")
    assertTrue(vm.contains("private suspend fun <T> loadSafely"))
    assertTrue(vm.contains("result.exceptionOrNull()"))
    assertTrue(vm.contains("loadErrors = failures"))
    assertTrue(vm.contains("gagal dimuat. Periksa koneksi atau hak akses."))
    assertTrue(!vm.contains("error.message?.take(180)"))
    assertTrue(vm.contains("data class RefreshResults("))
    assertTrue(vm.contains("coroutineScope {"))
    assertTrue(vm.contains("async { loadSafely { repository.getDashboardSummary(ctx) } }"))
    assertTrue(vm.contains("loadErrors: List<String> = emptyList()"))
  }

  @Test
  fun refresh_cancels_previous_job_and_rejects_stale_context_results() {
    val vm = source("app/src/main/java/com/example/feature/payroll/presentation/PayrollViewModel.kt")
    assertTrue(vm.contains("private var refreshJob: Job? = null"))
    assertTrue(vm.contains("refreshJob?.cancel()"))
    assertTrue(vm.contains("if (_uiState.value.context != ctx) return@launch"))
    assertTrue(vm.contains("catch (cancelled: CancellationException)"))
  }

  @Test
  fun empty_tenant_fails_closed_and_clears_sensitive_previous_state() {
    val vm = source("app/src/main/java/com/example/feature/payroll/presentation/PayrollViewModel.kt")
    assertTrue(vm.contains("if (ctx.tenantId.isBlank())"))
    assertTrue(vm.contains("profiles = emptyList()"))
    assertTrue(vm.contains("runs = emptyList()"))
    assertTrue(vm.contains("selectedEmployeeBreakdown = null"))
    assertTrue(vm.contains("Tenant Payroll belum tersedia"))
  }


  @Test
  fun persona_or_context_change_clears_previous_tenant_bound_payroll_data_immediately() {
    val vm = source("app/src/main/java/com/example/feature/payroll/presentation/PayrollViewModel.kt")
    assertTrue(vm.contains("private fun PayrollUiState.clearTenantBoundData()"))
    assertTrue(vm.contains("it.copy(context = newCtx).clearTenantBoundData()"))
    assertTrue(vm.contains("it.clearTenantBoundData().copy("))
    assertTrue(vm.contains("auditEntries = emptyList()"))
    assertTrue(vm.contains("regulatoryEntries = emptyList()"))
  }

  @Test
  fun payroll_shell_surfaces_repository_load_failures() {
    val shell = source("app/src/main/java/com/example/feature/payroll/presentation/PayrollAppShell.kt")
    assertTrue(shell.contains("LaunchedEffect(state.loadErrors)"))
    assertTrue(shell.contains("state.loadErrors.take(3).joinToString"))
  }
}
