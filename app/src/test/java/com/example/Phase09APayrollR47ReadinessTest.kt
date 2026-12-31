package com.example

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollR47ReadinessTest {
  private fun repoFile(path: String): File =
    listOf(File(path), File("app/$path")).firstOrNull { it.exists() }
      ?: error("Missing required NexHR file: $path")

  @Test
  fun tenant_payroll_component_versions_force_row_level_security() {
    val migration = repoFile("supabase/migrations/20261231_phase09a_payroll_component_versions_force_rls.sql").readText()
    assertTrue(migration.contains("ALTER TABLE public.payroll_component_versions ENABLE ROW LEVEL SECURITY"))
    assertTrue(migration.contains("ALTER TABLE public.payroll_component_versions FORCE ROW LEVEL SECURITY"))
    assertTrue(migration.contains("IF NOT coalesce(v_enabled, false) OR NOT coalesce(v_forced, false)"))
  }
}
