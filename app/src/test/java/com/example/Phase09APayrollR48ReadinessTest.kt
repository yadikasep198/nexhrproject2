package com.example

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollR48ReadinessTest {
  private fun file(path: String): File =
    listOf(File(path), File("app/$path")).firstOrNull { it.exists() }
      ?: error("Missing required NexHR file: $path")

  @Test
  fun component_versions_are_append_only_and_immutable() {
    val migration = file("supabase/migrations/20261231_phase09a_payroll_component_versions_append_only_immutable.sql").readText()
    assertTrue(migration.contains("REVOKE UPDATE, DELETE ON TABLE public.payroll_component_versions"))
    assertTrue(migration.contains("BEFORE UPDATE OR DELETE ON public.payroll_component_versions"))
    assertTrue(migration.contains("publish a new version instead"))
    assertTrue(migration.contains("REVOKE ALL ON FUNCTION public.prevent_payroll_component_version_mutation()"))
    assertFalse(migration.contains("CREATE POLICY p_pcv_update"))
    assertFalse(migration.contains("CREATE POLICY p_pcv_delete"))
  }

  @Test
  fun migration_runner_registers_r48_once() {
    val runner = file("supabase/stage1_run_migrations.sh").readText()
    val name = "20261231_phase09a_payroll_component_versions_append_only_immutable.sql"
    assertTrue(runner.contains(name))
    assertTrue(Regex(Regex.escape(name)).findAll(runner).count() == 1)
  }
}
