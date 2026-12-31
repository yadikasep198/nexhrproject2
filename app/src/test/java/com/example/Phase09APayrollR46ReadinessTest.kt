package com.example

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollR46ReadinessTest {
  private fun repoFile(path: String): File {
    val candidates = listOf(File(path), File("app/$path"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing required NexHR file: $path")
  }

  @Test
  fun r46_migration_revokes_public_direct_writes_and_uses_tenant_wide_scope() {
    val migration = repoFile("supabase/migrations/20261231_phase09a_payroll_rule_table_least_privilege_scope_fix.sql").readText()
    listOf("bpjs_rule_versions", "tax_rule_versions", "salary_components", "payroll_component_versions")
      .forEach { table ->
        assertTrue(migration.contains("REVOKE ALL PRIVILEGES ON TABLE public.$table FROM PUBLIC, anon, authenticated"))
      }
    assertTrue(migration.contains("GRANT SELECT ON TABLE public.bpjs_rule_versions TO authenticated"))
    assertTrue(migration.contains("GRANT SELECT ON TABLE public.tax_rule_versions TO authenticated"))
    assertTrue(migration.contains("GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.payroll_component_versions TO authenticated"))
    assertTrue(migration.contains("rpc_check_tenant_wide_permission"))
    assertFalse(migration.contains("has_tenant_permission("))
    assertTrue(migration.contains("WITH CHECK"))
  }

  @Test
  fun r46_migration_is_registered_once_in_deterministic_bootstrap() {
    val runner = repoFile("supabase/stage1_run_migrations.sh").readText()
    val migration = "20261231_phase09a_payroll_rule_table_least_privilege_scope_fix.sql"
    assertTrue(runner.contains(migration))
    assertEquals(1, Regex(Regex.escape(migration)).findAll(runner).count())
    val listed = Regex(""""(2026\d+_[^"]+\.sql)"""")
      .findAll(runner).map { it.groupValues[1] }.toList()
    assertEquals(120, listed.size)
    assertEquals(120, listed.toSet().size)
    assertEquals("20261231_phase09a_overtime_payroll_references_force_rls_least_privilege.sql", listed.last())
  }
  @Test
  fun r60_overtime_payroll_reference_table_is_force_rls_and_read_only_for_clients() {
    val migration = repoFile("supabase/migrations/20261231_phase09a_overtime_payroll_references_force_rls_least_privilege.sql").readText()
    assertTrue(migration.contains("ENABLE ROW LEVEL SECURITY"))
    assertTrue(migration.contains("FORCE ROW LEVEL SECURITY"))
    assertTrue(migration.contains("REVOKE ALL ON TABLE public.overtime_payroll_references FROM PUBLIC, anon, authenticated"))
    assertTrue(migration.contains("GRANT SELECT ON TABLE public.overtime_payroll_references TO authenticated"))
    assertTrue(migration.contains("rpc_export_overtime_to_payroll"))
    assertFalse(migration.contains("GRANT INSERT ON TABLE public.overtime_payroll_references TO authenticated"))
  }

}
