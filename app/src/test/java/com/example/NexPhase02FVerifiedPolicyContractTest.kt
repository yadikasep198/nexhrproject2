package com.example

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase02FVerifiedPolicyContractTest {
  private fun source(path: String): String {
    val candidates = listOf(File(path), File("app/$path"))
    return candidates.firstOrNull { it.exists() }?.readText()
      ?: error("Missing required contract file: $path")
  }

  @Test
  fun verified_policy_rpc_and_budget_limits_are_enforced_server_side() {
    val migration = source("supabase/migrations/20261231_phase02f_verified_overtime_policy_enforcement.sql")
    assertTrue(migration.contains("rpc_get_overtime_policy"))
    assertTrue(migration.contains("legal_verification_status = 'VERIFIED'"))
    assertTrue(migration.contains("verified_at IS NOT NULL"))
    assertTrue(migration.contains("statutory_daily_max_minutes"))
    assertTrue(migration.contains("statutory_weekly_max_minutes"))
    assertTrue(migration.contains("company_monthly_max_minutes"))
    assertTrue(migration.contains("block_on_budget_exceeded = true"))
    assertTrue(migration.contains("max_hours_quota"))
    assertTrue(migration.contains("pg_advisory_xact_lock"))
    val scopeGuard = source("supabase/migrations/20261231_phase02f_overtime_policy_scope_guard.sql")
    assertTrue(scopeGuard.contains("NEW.work_system <> 'FIVE_DAY'"))
    assertTrue(scopeGuard.contains(":M:"))
    val quotaGuard = source("supabase/migrations/20261231_phase02f_overtime_quota_serialization.sql")
    assertTrue(quotaGuard.contains("v_daily_used + v_duration"))
    assertTrue(quotaGuard.contains("v_budget_scope_key"))
    assertTrue(quotaGuard.contains("CEIL(v_budget.max_hours_quota * 60)"))
    assertTrue(migration.contains("trg_enforce_verified_overtime_policy_before_insert"))
  }

  @Test
  fun client_policy_reads_supabase_and_blocks_submission_when_unconfigured() {
    val repository = source("src/main/java/com/example/feature/attendance/data/SupabaseOvertimeRepository.kt")
    val viewModel = source("src/main/java/com/example/feature/attendance/presentation/OvertimeViewModel.kt")
    val gateway = source("supabase/functions/nexhr-attendance-gateway/index.ts")
    assertTrue(repository.contains("action = \"get_overtime_policy\""))
    assertTrue(repository.contains("statutory_daily_max_minutes"))
    assertTrue(repository.contains("max_hours_quota"))
    assertTrue(gateway.contains("case \"get_overtime_policy\""))
    assertTrue(viewModel.contains("policyConfigured"))
    assertTrue(viewModel.contains("HR tenant harus mengonfigurasi"))
    assertFalse(repository.contains("OvertimePolicy()\n  }"))
  }
}
