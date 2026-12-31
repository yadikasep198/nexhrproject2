package com.example

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollR55CorrectionRequesterScopeTest {
  @Test
  fun correction_select_policy_limits_rows_to_requester_or_tenant_approver() {
    val sql = listOf(
      File("app/supabase/migrations/20261231_phase09a_payroll_correction_requester_scope.sql"),
      File("supabase/migrations/20261231_phase09a_payroll_correction_requester_scope.sql"),
    ).firstOrNull { it.exists() }?.readText() ?: error("R55 migration not found")
    assertTrue(sql.contains("requester_user_id = (SELECT auth.uid())"))
    assertTrue(sql.contains("rpc_check_tenant_permission_v2("))
    assertTrue(sql.contains("'payroll.correction.submit'"))
    assertTrue(sql.contains("rpc_check_tenant_wide_permission(tenant_id, 'payroll.correction.approve')"))
    assertTrue(sql.contains("FOR SELECT TO authenticated"))
  }

  @Test
  fun migration_is_registered_in_bootstrap_runner() {
    val runner = listOf(File("app/supabase/stage1_run_migrations.sh"), File("supabase/stage1_run_migrations.sh"), File("../app/supabase/stage1_run_migrations.sh"))
      .firstOrNull { it.exists() }?.readText() ?: error("Migration runner not found")
    assertTrue(runner.contains("20261231_phase09a_payroll_correction_requester_scope.sql"))
  }
}
