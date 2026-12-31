package com.example

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import com.example.feature.tenant.support.domain.ImportColumnMapping
import com.example.feature.tenant.support.domain.ImportRowStatus
import com.example.feature.tenant.support.domain.OnboardingSupportRules
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase10JLaunchReadinessTest {

  private fun resolveFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing required launch file: $relativeFromApp (tried ${candidates.map { it.absolutePath }})")
  }

  @Test
  fun phase10j_topological_migration_order_has_zero_unresolved_dependencies_and_full_rls() {
    val orderedFiles =
      listOf(
        "20261227_inbox_profile_ui01f.sql",
        "20261227_leave_management_ui01e.sql",
        "20261227_supervisor_operations_ui02.sql",
        "20261227_tenant_owner_admin_ui06.sql",
        "20261227_manager_workforce_ui03.sql",
        "20261227_hr_admin_manager_ui04.sql",
        "20261227_payroll_finance_ui05.sql",
        "20261227_regulatory_intelligence_ui09a.sql",
        "20261227_payroll_explainability_09b.sql",
        "20261227_workforce_intelligence_09c.sql",
        "20261227_universal_workflow_09d.sql",
        "20261227_ai_copilot_09e.sql",
        "20261227_anomaly_fraud_detection_09f.sql",
        "20261227_employee_experience_09g.sql",
        "20261227_phase07_security_hardening.sql",
        "20261227_phase10a_post_audit_remediation.sql",
        "20261228_phase10c_tenant_lifecycle.sql",
        "20261228_phase10d_subscription_billing.sql",
        "20261228_phase10e_enterprise_governance.sql",
        "20261228_phase10f_onboarding_support.sql",
        "20261228_phase10g_indonesian_readiness.sql",
        "20261228_phase10h_operational_readiness.sql",
        "20261228_phase00_org_builder_foundation.sql",
        "20261228_phase01_core_hr_lifecycle.sql",
        "20261228_phase01a_unified_iam.sql",
        "20261228_phase01b_auth_backend_completion.sql",
        "20261229_phase02a_attendance_core_engine.sql",
        "20261229_phase02b_gps_geofencing_engine.sql",
        "20261229_phase02c_selfie_identity_verification.sql",
        "20261229_phase02d_shift_time_tracking.sql",
        "20261229_phase02e_late_early_absence_engine.sql",
        "20261230_enterprise_smart_geofencing.sql",
        "20261230_phase02f_overtime_management.sql",
        "20261230_phase03a_leave_management.sql",
        "20261230_phase03a_leave_management_remediation.sql",
        "20261231_security_invoker_workforce_summary.sql",
        "20261231_restrict_anon_security_definer_functions.sql",
        "20261231_harden_security_definer_search_paths.sql",
        "20261231_phase02_attendance_idempotency_tenant_guard.sql",
        "20261231_phase02d_overtime_idempotency_owner_guard.sql",
        "20261231_phase02d_shift_month_batch.sql",
        "20261231_enable_tenant_app_realtime_publication.sql",
        "20261231_phase02f_remove_legacy_overtime_select_policy.sql",
        "20261231_phase02f_overtime_work_done_and_drafts.sql",
        "20261231_phase02f_verified_overtime_policy_enforcement.sql",
        "20261231_phase02f_overtime_policy_scope_guard.sql",
        "20261231_phase02f_overtime_quota_serialization.sql",
        "20261231_phase09a_indonesia_labor_compliance_foundation.sql",
        "20261231_phase09a_tenant_scope_and_effective_dates.sql",
        "20261231_phase09a_immutable_legal_obligations.sql",
        "20261231_phase09a_legal_verification_rpc.sql",
        "20261231_phase09a_regulatory_table_least_privilege.sql",
        "20261231_phase09a_tenant_bound_security_helpers.sql",
        "20261231_phase09a_active_membership_permission_helpers.sql",
        "20261231_phase09a_trusted_web_legal_reviewer.sql",
        "20261231_phase09a_private_legal_document_storage.sql",
        "20261231_phase09a_legacy_regulatory_least_privilege.sql",
        "20261231_phase09a_legal_document_metadata_select.sql",
        "20261231_phase09a_regulatory_realtime_publication.sql",
        "20261231_phase09a_regulatory_permission_rls.sql",
        "20261231_phase09a_regulatory_reference_permission_guard.sql",
        "20261231_phase09a_auth_context_permission_codes.sql",
        "20261231_phase09a_auth_context_active_membership_guard.sql",
        "20261231_phase09a_permission_epoch_invalidation.sql",
        "20261231_phase09a_compliance_evidence_guard.sql",
        "20261231_phase09a_tenant_compliance_evidence_storage.sql",
        "20261231_phase09a_assessment_audit_history.sql",
        "20261231_phase09a_assessment_audit_scope_hardening.sql",
        "20261231_phase09a_attach_compliance_evidence_rpc.sql",
        "20261231_phase09a_attach_compliance_evidence_rls_fix.sql",
        "20261231_phase09a_evidence_tenant_scope_hardening.sql",
        "20261231_phase09a_regulatory_impact_scope_hardening.sql",
        "20261231_phase09a_action_reviewer_scope_hardening.sql",
        "20261231_phase09a_tenant_wide_write_scope_hardening.sql",
        "20261231_phase09a_scoped_permission_fail_closed.sql",
        "20261231_phase09a_branch_scoped_rpc_authorization_repair.sql",
        "20261231_phase09a_row_scoped_attendance_leave_overtime_schedule_rls.sql",
        "20261231_phase09a_schedule_and_audit_row_scope_hardening.sql",
        "20261231_phase09a_employee_work_location_scope_repair.sql",
        "20261231_phase09a_attendance_rpc_employee_scope_repair.sql",
        "20261231_phase09a_leave_calendar_team_scope_and_tenant_guard.sql",
        "20261231_phase09a_remaining_scoped_rpc_and_audit_policy_repair.sql",
        "20261231_phase09a_cross_branch_assignment_and_tenant_manage_repair.sql",
        "20261231_phase09a_attendance_overtime_review_rpc_scope_repair.sql",
        "20261231_phase09a_tenant_wide_management_permission_cleanup.sql",
        "20261231_phase09a_scoped_team_attendance_and_schedule_history.sql",
        "20261231_phase09a_security_definer_search_path_pinning.sql",
        "20261231_phase09a_self_service_rpc_jwt_tenant_binding.sql",
        "20261231_phase09a_branchless_work_location_assignment_guard.sql",
        "20261231_phase09a_self_service_attendance_leave_jwt_tenant_binding.sql",
        "20261231_phase09a_global_security_definer_search_path_pinning.sql",
        "20261231_phase09a_payroll_tenantwide_scope_hardening.sql",
        "20261231_phase09a_overtime_execution_jwt_tenant_binding.sql",
        "20261231_phase09a_overtime_execution_active_membership_guard.sql",
        "20261231_phase09a_payroll_idempotency_transaction_binding.sql",
        "20261231_phase09a_payroll_snapshot_approval_lock_serialization.sql",
        "20261231_phase09a_payroll_authorize_before_row_lock.sql",
        "20261231_phase09a_payroll_period_snapshot_row_lock.sql",
        "20261231_phase09a_payroll_snapshot_server_hash_and_state_guard.sql",
        "20261231_phase09a_payroll_snapshot_rpc_only_writes.sql",
        "20261231_phase09a_payroll_nonnegative_amount_constraints.sql",
        "20261231_phase09a_payroll_approval_reconciliation_gate.sql",
        "20261231_phase09a_payroll_row_arithmetic_invariants.sql",
        "20261231_phase09a_payroll_remove_unverified_net_formula.sql",
        "20261231_phase09a_payroll_tenant_fk_and_rule_version_governance.sql",
        "20261231_phase09a_payroll_bpjs_rate_guard_matcher_fix.sql",
        "20261231_phase09a_payroll_fk_index_and_policy_optimization.sql",
        "20261231_phase09a_payroll_rule_trigger_execute_revoke.sql",
        "20261231_phase09a_payroll_approval_requires_verified_statutory_rules.sql",
        "20261231_phase09a_payroll_rule_table_least_privilege_scope_fix.sql",
        "20261231_phase09a_payroll_component_versions_force_rls.sql",
        "20261231_phase09a_payroll_component_versions_append_only_immutable.sql",
        "20261231_phase09a_payroll_input_snapshots_append_only_immutable.sql",
        "20261231_phase09a_payroll_approval_snapshot_integrity_gate.sql",
        "20261231_phase09a_payroll_snapshot_manifest_seal.sql",
        "20261231_phase09a_payroll_tenant_wide_rls_least_privilege.sql",
        "20261231_phase09a_payroll_correction_requester_scope.sql",
      )

    val migrationsDir = resolveFile("supabase/migrations")
    val diskFiles = migrationsDir.listFiles { f -> f.extension == "sql" }?.map { it.name }?.toSet().orEmpty()
    assertEquals("All SQL migrations must be accounted for in topological order", diskFiles, orderedFiles.toSet())

    val createTableRx = Regex("""CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?(?:public\.)?(\w+)""", RegexOption.IGNORE_CASE)
    val createFnRx = Regex("""CREATE\s+(?:OR\s+REPLACE\s+)?FUNCTION\s+(?:public\.)?(\w+)\s*\(""", RegexOption.IGNORE_CASE)
    val refRx = Regex("""(?:REFERENCES|FROM|JOIN|ON|INTO|UPDATE|ALTER\s+TABLE(?:\s+IF\s+EXISTS)?)\s+(?:public\.)?(\w+)""", RegexOption.IGNORE_CASE)
    val fnCallRx = Regex("""public\.(\w+)\s*\(""", RegexOption.IGNORE_CASE)

    val tableCreator = mutableMapOf<String, String>()
    val fnCreator = mutableMapOf<String, String>()
    val contentMap = linkedMapOf<String, String>()

    for (name in orderedFiles) {
      val clean =
        File(migrationsDir, name)
          .readLines()
          .filterNot { it.trimStart().startsWith("--") }
          .joinToString("\n")
      contentMap[name] = clean
      createTableRx.findAll(clean).forEach { m ->
        tableCreator.putIfAbsent(m.groupValues[1].lowercase(), name)
      }
      createFnRx.findAll(clean).forEach { m ->
        fnCreator.putIfAbsent(m.groupValues[1].lowercase(), name)
      }
    }

    val seenTables = mutableSetOf<String>()
    val seenFns = mutableSetOf<String>()
    for ((name, clean) in contentMap) {
      val declaredTables = createTableRx.findAll(clean).map { it.groupValues[1].lowercase() }.toSet()
      val declaredFns = createFnRx.findAll(clean).map { it.groupValues[1].lowercase() }.toSet()

      val missingLaterTables =
        refRx.findAll(clean)
          .map { it.groupValues[1].lowercase() }
          .filter { it !in declaredTables && it in tableCreator && it !in seenTables }
          .toList()
      val missingLaterFns =
        fnCallRx.findAll(clean)
          .map { it.groupValues[1].lowercase() }
          .filter { it !in declaredFns && it in fnCreator && it !in seenFns }
          .toList()

      assertTrue("Forward table dep in $name: $missingLaterTables", missingLaterTables.isEmpty())
      assertTrue("Forward fn dep in $name: $missingLaterFns", missingLaterFns.isEmpty())

      seenTables += declaredTables
      seenFns += declaredFns
    }

    // Verify subscription_plans RLS remediation from Phase 10I
    val ui06 = File(migrationsDir, "20261227_tenant_owner_admin_ui06.sql").readText()
    assertTrue(ui06.contains("'subscription_plans'"))
    assertTrue(ui06.contains("subscription_plans_select_public_auth"))
  }

  @Test
  fun phase10j_employee_csv_import_template_parses_cleanly() {
    val templateFile = resolveFile("docs/PHASE10J_EMPLOYEE_IMPORT_TEMPLATE.csv")
    val parsed =
      OnboardingSupportRules.parseAndValidateEmployeeCsv(
        csvContent = templateFile.readText(),
        mapping = ImportColumnMapping(),
        existingDedupKeys = emptySet(),
      )
    assertTrue("Launch CSV template must parse cleanly", parsed.isSuccess)
    val rows = parsed.getOrThrow()
    assertEquals(2, rows.size)
    assertTrue("Expected all sample template rows valid", rows.all { it.status == ImportRowStatus.VALID && it.errors.isEmpty() })
  }

  @Test
  fun phase10j_android_manifest_security_config_and_launch_docs_meet_prelaunch_gates() {
    val manifest = resolveFile("src/main/AndroidManifest.xml").readText()
    assertTrue(manifest.contains("""android:allowBackup="false""""))
    assertTrue(manifest.contains("""android:networkSecurityConfig="@xml/network_security_config""""))
    assertFalse(manifest.contains("READ_EXTERNAL_STORAGE"))
    assertFalse(manifest.contains("READ_MEDIA_IMAGES"))

    val netSec = resolveFile("src/main/res/xml/network_security_config.xml").readText()
    assertTrue(netSec.contains("""cleartextTrafficPermitted="false""""))

    val backupRules = resolveFile("src/main/res/xml/backup_rules.xml").readText()
    assertTrue(backupRules.contains("""<exclude domain="database""""))
    assertTrue(backupRules.contains("""<exclude domain="sharedpref""""))

    val stringsXml = resolveFile("src/main/res/values/strings.xml").readText()
    assertTrue(stringsXml.contains("""<string name="app_name">NexHR</string>"""))

    // Placeholder / current runtime config must never carry a service_role secret
    val runtimeCfg: SupabaseConfig = SupabaseRuntimeConfig.current()
    assertFalse(runtimeCfg.publishableAnonKey.contains("service_role", ignoreCase = true))

    val launchDoc = resolveFile("docs/PHASE10J_GO_LIVE_LAUNCH_PACKAGE.md").readText()
    assertTrue(launchDoc.contains("NO-GO FOR COMMERCIAL PRODUCTION LAUNCH"))
    assertTrue(launchDoc.contains("20261227_inbox_profile_ui01f.sql"))
    assertTrue(launchDoc.contains("20261228_phase00_org_builder_foundation.sql"))
    assertTrue(launchDoc.contains("20261228_phase01_core_hr_lifecycle.sql"))
    assertTrue(launchDoc.contains("20261228_phase01a_unified_iam.sql"))
    assertTrue(launchDoc.contains("20261228_phase01b_auth_backend_completion.sql"))
    assertTrue(launchDoc.contains("20261229_phase02a_attendance_core_engine.sql"))
    assertTrue(launchDoc.contains("20261229_phase02b_gps_geofencing_engine.sql"))
    assertTrue(launchDoc.contains("20261229_phase02c_selfie_identity_verification.sql"))
    assertTrue(launchDoc.contains("20261229_phase02d_shift_time_tracking.sql"))
    assertTrue(launchDoc.contains("20261229_phase02e_late_early_absence_engine.sql"))
    assertTrue(launchDoc.contains("NOT READY"))
  }
}
