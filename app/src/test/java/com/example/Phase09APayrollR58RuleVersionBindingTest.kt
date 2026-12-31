package com.example

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase09APayrollR58RuleVersionBindingTest {
  private fun migration(name: String): String =
    listOf(File("app/supabase/migrations/$name"), File("supabase/migrations/$name"))
      .firstOrNull { it.exists() }?.readText() ?: error("$name not found")

  @Test
  fun approval_binds_every_snapshot_to_the_run_statutory_versions() {
    val sql = migration("20261231_phase09a_payroll_snapshot_rule_version_binding.sql")
    assertTrue(sql.contains("input_payload ->> 'engine_version'"))
    assertTrue(sql.contains("input_payload ->> 'formula_version'"))
    assertTrue(sql.contains("input_payload ->> 'bpjs_rule_version'"))
    assertTrue(sql.contains("input_payload ->> 'tax_rule_version'"))
    assertTrue(sql.contains("component_version_ids"))
    assertTrue(sql.contains("cv.tenant_id = NEW.tenant_id"))
    assertTrue(sql.contains("cv.is_verified_for_production = true"))
    assertTrue(sql.contains("cv.effective_date <= v_period_start"))
    assertTrue(sql.contains("cv.end_date >= v_period_end"))
  }

  @Test
  fun malformed_or_duplicate_component_references_fail_closed() {
    val sql = migration("20261231_phase09a_payroll_snapshot_rule_binding_validation_hardening.sql")
    assertTrue(sql.contains("jsonb_typeof(v_snapshot.input_payload -> 'component_version_ids') IS DISTINCT FROM 'array'"))
    assertTrue(sql.contains("jsonb_array_length(v_snapshot.input_payload -> 'component_version_ids') = 0"))
    assertTrue(sql.contains("item.value !~*"))
    assertTrue(sql.contains("v_component_array_count <> v_component_count"))
    assertTrue(sql.contains("duplicate component version identifiers"))
  }

  @Test
  fun both_migrations_are_registered_in_bootstrap_runner() {
    val runner = listOf(File("app/supabase/stage1_run_migrations.sh"), File("supabase/stage1_run_migrations.sh"), File("../app/supabase/stage1_run_migrations.sh"))
      .firstOrNull { it.exists() }?.readText() ?: error("Migration runner not found")
    assertTrue(runner.contains("20261231_phase09a_payroll_snapshot_rule_version_binding.sql"))
    assertTrue(runner.contains("20261231_phase09a_payroll_snapshot_rule_binding_validation_hardening.sql"))
  }
}
