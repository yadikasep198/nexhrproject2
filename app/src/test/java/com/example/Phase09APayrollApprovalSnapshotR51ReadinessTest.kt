package com.example

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollApprovalSnapshotR51ReadinessTest {
  private fun migration(): String =
    listOf(
      File("app/supabase/migrations/20261231_phase09a_payroll_approval_snapshot_integrity_gate.sql"),
      File("supabase/migrations/20261231_phase09a_payroll_approval_snapshot_integrity_gate.sql"),
    ).firstOrNull { it.exists() }?.readText()
      ?: error("R51 migration not found")

  @Test
  fun approval_rechecks_snapshot_hash_and_engine_version() {
    val sql = migration()
    assertTrue(sql.contains("s.engine_version IS DISTINCT FROM v_run.engine_version"))
    assertTrue(sql.contains("extensions.digest(convert_to(s.input_payload::text, 'UTF8'), 'sha256')"))
    assertTrue(sql.contains("snapshot engine version mismatch or payload hash integrity failure"))
  }

  @Test
  fun approval_requires_exact_snapshot_to_item_cardinality() {
    val sql = migration()
    assertTrue(sql.contains("v_total_snapshot_count <> v_item_count"))
    assertTrue(sql.contains("extra or missing employee snapshots detected"))
  }

  @Test
  fun migration_is_registered_in_bootstrap_runner() {
    val runner = listOf(File("app/supabase/stage1_run_migrations.sh"), File("supabase/stage1_run_migrations.sh"), File("../app/supabase/stage1_run_migrations.sh"))
      .firstOrNull { it.exists() }?.readText()
      ?: error("Migration runner not found")
    assertTrue(runner.contains("20261231_phase09a_payroll_approval_snapshot_integrity_gate.sql"))
  }
}
