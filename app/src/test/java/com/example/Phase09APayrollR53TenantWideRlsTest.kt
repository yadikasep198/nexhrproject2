package com.example

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollR53TenantWideRlsTest {
  private fun migration(): String =
    listOf(
      File("app/supabase/migrations/20261231_phase09a_payroll_tenant_wide_rls_least_privilege.sql"),
      File("supabase/migrations/20261231_phase09a_payroll_tenant_wide_rls_least_privilege.sql"),
    ).firstOrNull { it.exists() }?.readText() ?: error("R53 migration not found")

  @Test
  fun company_wide_payroll_policies_use_tenant_wide_permission_checks() {
    val sql = migration()
    listOf(
      "bpjs_profiles_select", "tax_profiles_select", "salary_profiles_select",
      "salary_structures_select_scoped", "payroll_audit_select",
      "payroll_calc_details_select_scoped", "payroll_corrections_select_scoped",
      "payroll_exceptions_select_scoped", "p_pis_select", "payroll_periods_select",
      "p_prr_select", "payroll_run_items_select", "payroll_runs_select",
      "payroll_settings_select_scoped", "p_psims_select", "p_psim_select", "p_pvr_select",
    ).forEach { policy ->
      assertTrue("Missing policy $policy", sql.contains("CREATE POLICY $policy"))
    }
    assertTrue(sql.contains("rpc_check_tenant_wide_permission"))
    assertFalse("Legacy unscoped helper must not authorize broad payroll reads", sql.contains("has_tenant_permission("))
  }

  @Test
  fun own_explainability_reads_use_employee_scoped_permission_helper() {
    val sql = migration()
    assertTrue(sql.contains("rpc_check_tenant_permission_v2(tenant_id,'payroll.explain.own',NULL,NULL,employee_id)"))
    assertTrue(sql.contains("e.auth_user_id=(SELECT auth.uid())"))
  }

  @Test
  fun client_grants_are_read_only_except_append_only_component_version_insert() {
    val sql = migration()
    assertTrue(sql.contains("FROM PUBLIC,anon"))
    assertTrue(sql.contains("FROM authenticated"))
    assertTrue(sql.contains("GRANT SELECT ON TABLE"))
    assertTrue(sql.contains("GRANT INSERT ON TABLE public.payroll_component_versions TO authenticated"))
    assertTrue(sql.contains("FORCE ROW LEVEL SECURITY"))
  }

  @Test
  fun migration_is_registered_in_bootstrap_runner() {
    val runner = listOf(File("app/supabase/stage1_run_migrations.sh"), File("supabase/stage1_run_migrations.sh"), File("../app/supabase/stage1_run_migrations.sh"))
      .firstOrNull { it.exists() }?.readText() ?: error("Migration runner not found")
    assertTrue(runner.contains("20261231_phase09a_payroll_tenant_wide_rls_least_privilege.sql"))
  }
}
