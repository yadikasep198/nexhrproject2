package com.example

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollSnapshotR50ReadinessTest {
  private fun migration(): String =
    listOf(
      File("app/supabase/migrations/20261231_phase09a_payroll_input_snapshots_append_only_immutable.sql"),
      File("supabase/migrations/20261231_phase09a_payroll_input_snapshots_append_only_immutable.sql"),
    ).firstOrNull { it.exists() }?.readText()
      ?: error("R50 migration not found")

  private fun runner(): String =
    listOf(File("app/supabase/stage1_run_migrations.sh"), File("supabase/stage1_run_migrations.sh"), File("../app/supabase/stage1_run_migrations.sh"))
      .firstOrNull { it.exists() }?.readText()
      ?: error("Migration runner not found")

  @Test
  fun snapshots_revoke_all_direct_client_mutation_and_anon_access() {
    val sql = migration()
    assertTrue(sql.contains("REVOKE ALL ON TABLE public.payroll_input_snapshots FROM PUBLIC, anon"))
    assertTrue(sql.contains("REVOKE INSERT, UPDATE, DELETE ON TABLE public.payroll_input_snapshots FROM authenticated"))
    assertTrue(sql.contains("GRANT SELECT ON TABLE public.payroll_input_snapshots TO authenticated"))
    assertTrue(sql.contains("DROP POLICY IF EXISTS p_pis_insert"))
  }

  @Test
  fun snapshot_mutation_trigger_is_unconditionally_immutable() {
    val sql = migration()
    assertTrue(sql.contains("Payroll input snapshots are append-only and immutable"))
    assertTrue(sql.contains("USING ERRCODE = '55000'"))
    assertTrue(sql.contains("trg_pis_immutable"))
  }

  @Test
  fun migration_is_registered_in_bootstrap_runner() {
    assertTrue(runner().contains("20261231_phase09a_payroll_input_snapshots_append_only_immutable.sql"))
  }
}
