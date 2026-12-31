package com.example

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollSnapshotManifestR52ReadinessTest {
  private fun migration(): String =
    listOf(
      File("app/supabase/migrations/20261231_phase09a_payroll_snapshot_manifest_seal.sql"),
      File("supabase/migrations/20261231_phase09a_payroll_snapshot_manifest_seal.sql"),
    ).firstOrNull { it.exists() }?.readText()
      ?: error("R52 migration not found")

  @Test
  fun submission_seals_manifest_from_all_employee_snapshots() {
    val sql = migration()
    assertTrue(sql.contains("trg_payroll_snapshot_manifest_seal"))
    assertTrue(sql.contains("NEW.input_snapshot_hash := v_manifest_hash"))
    assertTrue(sql.contains("v_snapshot_count <> v_item_count"))
    assertTrue(sql.contains("s.engine_version IS DISTINCT FROM NEW.engine_version"))
  }

  @Test
  fun approval_recomputes_and_compares_the_sealed_manifest() {
    val sql = migration()
    assertTrue(sql.contains("sealed snapshot manifest does not match"))
    assertTrue(sql.contains("string_agg(s.employee_id::text || ':' || lower(s.snapshot_sha256)"))
    assertTrue(sql.contains("v_run.input_snapshot_hash IS DISTINCT FROM v_manifest_hash"))
  }

  @Test
  fun trigger_helper_is_not_directly_executable_by_clients() {
    val sql = migration()
    assertTrue(sql.contains("REVOKE ALL ON FUNCTION public.guard_payroll_snapshot_manifest() FROM PUBLIC, anon, authenticated, service_role"))
  }

  @Test
  fun migration_is_registered_in_bootstrap_runner() {
    val runner = listOf(File("app/supabase/stage1_run_migrations.sh"), File("supabase/stage1_run_migrations.sh"), File("../app/supabase/stage1_run_migrations.sh"))
      .firstOrNull { it.exists() }?.readText()
      ?: error("Migration runner not found")
    assertTrue(runner.contains("20261231_phase09a_payroll_snapshot_manifest_seal.sql"))
  }
}
