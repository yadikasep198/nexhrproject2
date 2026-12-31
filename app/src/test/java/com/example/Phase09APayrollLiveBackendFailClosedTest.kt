package com.example

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollLiveBackendFailClosedTest {
  private fun source(): String =
    listOf(
      File("app/src/main/java/com/example/core/navigation/NexAppRoot.kt"),
      File("src/main/java/com/example/core/navigation/NexAppRoot.kt"),
      File("../app/src/main/java/com/example/core/navigation/NexAppRoot.kt"),
    ).firstOrNull { it.exists() }?.readText()
      ?: error("NexAppRoot.kt not found")

  @Test
  fun live_supabase_payroll_route_is_blocked_before_preview_shell() {
    val code = source()
    val branchStart = code.indexOf("NexDashboardTarget.PAYROLL_DASHBOARD -> {")
    assertTrue("Payroll dashboard branch must exist", branchStart >= 0)
    val branch = code.substring(branchStart, (branchStart + 5000).coerceAtMost(code.length))
    val liveGuard = branch.indexOf("if (isLiveSupabase)")
    val denial = branch.indexOf("NexAccessDeniedScreen")
    val previewShell = branch.indexOf("PayrollAppShell(")
    assertTrue("Live mode must be guarded", liveGuard >= 0)
    assertTrue("Live mode must render the fail-closed screen", denial > liveGuard)
    assertTrue("Preview shell must only be reached in the non-live branch", previewShell > denial)
    assertTrue(branch.contains("no authenticated Supabase repository"))
    assertTrue(branch.contains("Data pratinjau dan persona simulasi dinonaktifkan"))
  }

  @Test
  fun live_guard_explains_that_payroll_repository_is_not_integrated() {
    val code = source()
    assertTrue(code.contains("Payroll Live Belum Terintegrasi"))
    assertTrue(code.contains("belum memiliki repository Supabase end-to-end"))
  }
  @Test
  fun preview_repository_requires_explicit_non_live_injection() {
    val root = source()
    val viewModelFile = listOf(
      File("app/src/main/java/com/example/feature/payroll/presentation/PayrollViewModel.kt"),
      File("src/main/java/com/example/feature/payroll/presentation/PayrollViewModel.kt"),
      File("../app/src/main/java/com/example/feature/payroll/presentation/PayrollViewModel.kt"),
    ).firstOrNull { it.exists() } ?: error("PayrollViewModel.kt not found")
    val viewModel = viewModelFile.readText()
    assertTrue(root.contains("remember(isLiveSupabase)"))
    assertTrue(root.contains("if (isLiveSupabase) null"))
    assertTrue(root.contains("repository = PreviewPayrollRepository()"))
    assertTrue(viewModel.contains("private val repository: PayrollRepository,"))
    assertTrue(viewModel.contains("initialContext: PayrollContext,"))
    assertTrue(!viewModel.contains("PayrollRepository = PreviewPayrollRepository()"))
  }

}
