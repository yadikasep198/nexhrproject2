package com.example

import com.example.core.network.SupabaseConfig
import com.example.core.reliability.AppEnvironment
import com.example.core.reliability.IncidentRehearsalChecklist
import com.example.core.reliability.IncidentSeverity
import com.example.core.reliability.RehearsalScenario
import com.example.core.reliability.Stage1GateStatus
import com.example.core.reliability.Stage1IncidentRehearsalRunner
import com.example.core.reliability.Stage1ReadinessChecker
import com.example.core.reliability.StructuredRedactedLogger
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexStage1ReadinessTest {

  private fun resolveRepoFile(relativeFromApp: String): File {
    val candidates = listOf(File(relativeFromApp), File("app/$relativeFromApp"))
    return candidates.firstOrNull { it.exists() }
      ?: error("Missing required Stage 1 file: $relativeFromApp")
  }

  private fun base64UrlEncode(raw: String): String {
    val bytes = raw.toByteArray(Charsets.UTF_8)
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    val out = StringBuilder()
    var i = 0
    while (i < bytes.size) {
      val b0 = bytes[i].toInt() and 0xFF
      val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else -1
      val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else -1
      out.append(alphabet[b0 ushr 2])
      out.append(alphabet[((b0 and 0x03) shl 4) or (if (b1 >= 0) b1 ushr 4 else 0)])
      if (b1 >= 0) out.append(alphabet[((b1 and 0x0F) shl 2) or (if (b2 >= 0) b2 ushr 6 else 0)])
      if (b2 >= 0) out.append(alphabet[b2 and 0x3F])
      i += 3
    }
    return out.toString()
  }

  @Test
  fun stage1_migration_bootstrap_script_covers_all_registered_migrations_in_exact_order_and_guards_prod() {
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    val migrationsDir = resolveRepoFile("supabase/migrations")
    val diskSql = migrationsDir.listFiles { f -> f.extension == "sql" }?.map { it.name }?.toSet().orEmpty()

    val listedSql =
      Regex(""""(2026\d+_[^"]+\.sql)"""")
        .findAll(runner)
        .map { it.groupValues[1] }
        .toList()

    assertEquals(140, listedSql.size)
    assertEquals(diskSql, listedSql.toSet())
    assertEquals("20261227_inbox_profile_ui01f.sql", listedSql.first())
    assertEquals("20261231_phase09a_assessment_force_rls.sql", listedSql.last())
    assertTrue(listedSql.indexOf("20261231_phase03b_revoke_direct_leave_balance_mutations.sql") > listedSql.indexOf("20261231_phase03b_realtime_and_modify_sync.sql"))
    assertTrue(listedSql.indexOf("20261231_phase03b_leave_balance_view_read_only_hardening.sql") > listedSql.indexOf("20261231_phase03b_revoke_direct_leave_balance_mutations.sql"))
    assertTrue(listedSql.indexOf("20261231_phase03c_existing_schedule_schema_compatibility.sql") < listedSql.indexOf("20261231_phase03c_workforce_scheduling_engine.sql"))
    assertTrue(listedSql.indexOf("20261231_phase03c_scheduling_legacy_constraint_hardening.sql") > listedSql.indexOf("20261231_phase03c_workforce_scheduling_engine.sql"))
    assertTrue(listedSql.indexOf("20261231_phase03g_verified_manager_helper_prerequisite.sql") < listedSql.indexOf("20261231_phase03g_performance_kpi_engine.sql"))
    assertTrue(runner.contains("ON_ERROR_STOP=1"))
    assertTrue(runner.contains("--single-transaction"))
    assertTrue(runner.contains("CONFIRM_PRODUCTION_MIGRATION"))
    assertTrue(runner.contains("stage1_verify_staging.sql"))
  }

  @Test
  fun stage1_verify_sql_enforces_rls_zero_anon_search_path_and_internal_lockdown() {
    val verifySql = resolveRepoFile("supabase/stage1_verify_staging.sql").readText()
    assertTrue(verifySql.contains("c.relrowsecurity = FALSE"))
    assertTrue(verifySql.contains("'anon' = ANY(roles)"))
    assertTrue(verifySql.contains("search_path=%"))
    assertTrue(verifySql.contains("operational_background_jobs"))
    assertTrue(verifySql.contains("schema_migration_checks"))
  }

  @Test
  fun stage1_edge_function_cors_is_hardened_and_env_template_never_targets_android() {
    val edgeFn = resolveRepoFile("supabase/functions/nexhr-ai-gateway/index.ts").readText()
    assertFalse("Must not use static wildcard CORS header", edgeFn.contains(""""Access-Control-Allow-Origin": "*""""))
    assertTrue(edgeFn.contains("ALLOWED_CORS_ORIGINS"))
    assertTrue(edgeFn.contains("buildCorsHeaders"))
    assertTrue(edgeFn.contains("""Vary": "Origin""""))

    val edgeEnv = resolveRepoFile("supabase/.env.edge-functions.example").readText()
    assertTrue(edgeEnv.contains("SUPABASE_SERVICE_ROLE_KEY="))
    assertTrue(edgeEnv.contains("ALLOWED_CORS_ORIGINS="))
  }

  @Test
  fun stage1_client_readiness_checker_honestly_blocks_preview_mode_and_passes_only_when_live() {
    val anonJwt =
      "${base64UrlEncode("""{"alg":"HS256"}""")}.${base64UrlEncode("""{"role":"anon"}""")}.sig"
    val stagingCfg = SupabaseConfig("https://stg-nexhr.supabase.co", anonJwt)

    val currentPreviewState =
      Stage1ReadinessChecker.evaluateClientLaunchGate(
        environment = AppEnvironment.STAGING,
        supabaseConfig = stagingCfg,
        isDebugBuild = false,
        isPreviewModeActive = false,
        isLiveHttpLayerWired = false,
        isRoomOfflineSyncWired = false,
        isReleaseMinifyEnabled = false,
        knownProductionProjectHost = "prod-nexhr.supabase.co",
      )
    assertEquals(Stage1GateStatus.BLOCKED, currentPreviewState.overallStatus)
    assertTrue(currentPreviewState.blockingReasons.size >= 3)

    val liveWithoutMinify =
      Stage1ReadinessChecker.evaluateClientLaunchGate(
        environment = AppEnvironment.PRODUCTION,
        supabaseConfig = stagingCfg,
        isDebugBuild = false,
        isPreviewModeActive = false,
        isLiveHttpLayerWired = true,
        isRoomOfflineSyncWired = true,
        isReleaseMinifyEnabled = false,
        knownProductionProjectHost = "prod-nexhr.supabase.co",
      )
    assertEquals(Stage1GateStatus.READY_WITH_CONDITIONS, liveWithoutMinify.overallStatus)

    val fullyReady =
      Stage1ReadinessChecker.evaluateClientLaunchGate(
        environment = AppEnvironment.PRODUCTION,
        supabaseConfig = stagingCfg,
        isDebugBuild = false,
        isPreviewModeActive = false,
        isLiveHttpLayerWired = true,
        isRoomOfflineSyncWired = true,
        isReleaseMinifyEnabled = true,
        knownProductionProjectHost = "prod-nexhr.supabase.co",
      )
    assertEquals(Stage1GateStatus.READY, fullyReady.overallStatus)
    assertTrue(fullyReady.blockingReasons.isEmpty())
  }

  @Test
  fun stage1_incident_rehearsal_validates_all_required_drills_and_fails_incomplete_drill() {
    val logger = StructuredRedactedLogger()
    val drills =
      listOf(
        IncidentRehearsalChecklist(RehearsalScenario.TENANT_DATA_EXPOSURE_SEV1, IncidentSeverity.SEV_1, "RB-12", true, true, true, true, logger),
        IncidentRehearsalChecklist(RehearsalScenario.FAILED_DB_MIGRATION_SEV2, IncidentSeverity.SEV_2, "RB-03", true, true, true, true, logger),
        IncidentRehearsalChecklist(RehearsalScenario.PAYROLL_CALCULATION_HOLD_SEV2, IncidentSeverity.SEV_2, "RB-08", true, true, true, true, logger),
        IncidentRehearsalChecklist(RehearsalScenario.PAYMENT_WEBHOOK_FAILURE_SEV2, IncidentSeverity.SEV_2, "RB-09", true, true, true, true, logger),
      )

    val outcomes = drills.map { Stage1IncidentRehearsalRunner.evaluateDrill(it) }
    assertTrue(outcomes.all { it.passed })
    assertEquals(4, logger.recentEntries().size)

    val incomplete =
      Stage1IncidentRehearsalRunner.evaluateDrill(
        IncidentRehearsalChecklist(RehearsalScenario.FAILED_DB_MIGRATION_SEV2, IncidentSeverity.SEV_2, "RB-03", true, true, false, false),
      )
    assertFalse(incomplete.passed)
    assertEquals(2, incomplete.missingControls.size)
  }
  @Test
  fun phase09a_scope_and_entitlement_helpers_are_tenant_bound_and_fail_closed() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_tenant_bound_security_helpers.sql").readText()
    listOf("has_department_scope", "has_hr_scope", "has_module_entitlement").forEach { helper ->
      assertTrue(migration.contains("FUNCTION public.$helper"))
    }
    assertTrue(migration.contains("auth.jwt() ->> 'tenant_id'"))
    assertTrue(migration.contains("m.lifecycle_state = 'ACTIVE'"))
    assertTrue(migration.contains("m.status = 'ACTIVE'"))
    assertTrue(migration.contains("m.expires_at IS NULL OR m.expires_at > now()"))
    assertTrue(migration.contains("t.status NOT IN ('SUSPENDED','CLOSED','ARCHIVED')"))
    assertTrue(migration.contains("SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'"))
  }

  @Test
  fun phase09a_permission_helpers_require_active_membership_and_tenant_binding() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_active_membership_permission_helpers.sql").readText()
    listOf("has_tenant_permission", "has_permission", "has_team_scope").forEach { helper ->
      assertTrue(migration.contains("FUNCTION public.$helper"))
    }
    assertTrue(migration.contains("auth.jwt() ->> 'tenant_id'"))
    assertTrue(migration.contains("m.lifecycle_state = 'ACTIVE'"))
    assertTrue(migration.contains("m.status = 'ACTIVE'"))
    assertTrue(migration.contains("m.expires_at IS NULL OR m.expires_at > now()"))
    assertTrue(migration.contains("t.status NOT IN ('SUSPENDED','CLOSED','ARCHIVED')"))
    assertTrue(migration.contains("SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'"))
  }

  @Test
  fun phase09a_platform_legal_reviewer_requires_server_trusted_web_metadata_and_mfa() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_trusted_web_legal_reviewer.sql").readText()
    assertTrue(migration.contains("auth.jwt() -> 'app_metadata' ->> 'client_surface'"))
    assertTrue(migration.contains("auth.jwt() ->> 'aal'"))
    assertTrue(migration.contains("= 'aal2'"))
    assertTrue(migration.contains("p.mfa_required = true"))
    assertTrue(migration.contains("p.mfa_enrolled = true"))
    assertTrue(migration.contains("p.allowed_surfaces @> ARRAY['WEB_SUPER_ADMIN']::text[]"))
    assertFalse(migration.contains("auth.jwt() ->> 'client_surface'"))
  }

  @Test
  fun phase09a_legal_document_storage_is_private_and_reviewer_only() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_private_legal_document_storage.sql").readText()
    assertTrue(migration.contains("'regulatory-docs-private'"))
    assertTrue(migration.contains("public = false"))
    assertTrue(migration.contains("26214400"))
    assertTrue(migration.contains("ARRAY['application/pdf']::text[]"))
    listOf("SELECT", "INSERT", "UPDATE", "DELETE").forEach { operation ->
      assertTrue(migration.contains("FOR $operation"))
    }
    assertTrue(migration.contains("public.is_platform_super_admin()"))
  }

  @Test
  fun phase09a_legacy_regulatory_tables_have_no_anonymous_or_direct_client_write_grants() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_legacy_regulatory_least_privilege.sql").readText()
    assertTrue(migration.contains("REVOKE ALL PRIVILEGES ON TABLE public.%I FROM anon"))
    assertTrue(migration.contains("REVOKE ALL PRIVILEGES ON TABLE public.%I FROM authenticated"))
    assertTrue(migration.contains("GRANT SELECT ON TABLE"))
    assertTrue(migration.contains("reg_docs_select_platform_reviewer"))
    assertTrue(migration.contains("public.is_platform_super_admin()"))
    assertTrue(migration.contains("regulatory_obligation_verification_events FROM anon, authenticated"))
  }
  @Test
  fun phase09a_document_metadata_read_is_granted_only_behind_reviewer_rls() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_legal_document_metadata_select.sql").readText()
    assertTrue(migration.contains("GRANT SELECT ON TABLE public.regulatory_documents TO authenticated"))
  }
  @Test
  fun phase09a_android_regulatory_uses_live_jwt_backed_repository_without_preview_fallback() {
    val repository = resolveRepoFile("src/main/java/com/example/feature/regulatory/core/data/SupabaseRegulatoryRepository.kt").readText()
    val viewModel = resolveRepoFile("src/main/java/com/example/feature/regulatory/presentation/RegulatoryViewModel.kt").readText()
    val host = resolveRepoFile("src/main/java/com/example/feature/regulatory/presentation/RegulatoryLiveHost.kt").readText()
    val shell = resolveRepoFile("src/main/java/com/example/feature/hr/presentation/HrAppShell.kt").readText()
    assertTrue(repository.contains("Authorization", ignoreCase = true))
    assertTrue(repository.contains("Bearer \$token"))
    assertTrue(repository.contains("apikey"))
    assertTrue(repository.contains("tenant_id"))
    assertTrue(repository.contains("UnsupportedOperationException"))
    assertFalse(repository.contains("service_role"))
    assertFalse(viewModel.contains("PreviewRegulatoryRepository"))
    assertFalse(viewModel.contains("tenant-nex-demo"))
    assertTrue(host.contains("membership.tenantId"))
    assertTrue(host.contains("membership.linkedEmployeeId ?: session.authUserId"))
    assertTrue(host.contains("SupabaseRegulatoryRepository"))
    assertTrue(shell.contains("RegulatoryLiveHost"))
  }

  @Test
  fun phase09a_android_regulatory_mutations_fail_closed_without_server_rpc() {
    val repository = resolveRepoFile("src/main/java/com/example/feature/regulatory/core/data/SupabaseRegulatoryRepository.kt").readText()
    listOf(
      "registerManualSource",
      "verifySource",
      "recordManualChangeEvent",
      "updateImpactStatus",
      "addActionComment",
      "toggleActionChecklist",
      "approveAction",
    ).forEach { method ->
      val start = repository.indexOf("override suspend fun $method")
      assertTrue("Missing implementation: $method", start >= 0)
      val end = repository.indexOf("\n  override suspend fun", start + 1).let { if (it < 0) repository.length else it }
      assertTrue("$method must fail closed until server RPC exists", repository.substring(start, end).contains("blocked("))
    }
  }

  @Test
  fun phase09a_regulatory_realtime_publication_requires_rls_on_every_published_table() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_regulatory_realtime_publication.sql").readText()
    assertTrue(migration.contains("IF NOT coalesce(v_rls, false)"))
    assertTrue(migration.contains("ALTER PUBLICATION supabase_realtime ADD TABLE"))
    listOf("regulatory_sources", "regulatory_versions", "regulatory_impact_assessments", "regulatory_action_items", "regulatory_review_comments").forEach {
      assertTrue(migration.contains("'$it'"))
    }
  }

  @Test
  fun phase09a_global_regulatory_reads_require_tenant_permission_and_platform_audit_isolated() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_regulatory_permission_rls.sql").readText()
    listOf("regulatory.registry.view", "regulatory.analysis.view", "regulatory.action.view", "regulatory.impact.view_all").forEach {
      assertTrue(migration.contains(it))
    }
    assertTrue(migration.contains("has_current_tenant_regulatory_permission"))
    assertTrue(migration.contains("USING (public.is_platform_super_admin())"))
    assertTrue(migration.contains("AFTER INSERT OR UPDATE OF tenant_id, code, is_system"))
    assertTrue(migration.contains("ON CONFLICT (tenant_id, role_id, permission_code) DO NOTHING"))
  }

  @Test
  fun phase09a_regulatory_reference_rows_require_registry_permission_even_when_global() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_regulatory_reference_permission_guard.sql").readText()
    assertTrue(migration.contains("has_current_tenant_regulatory_permission('regulatory.registry.view')"))
    assertTrue(migration.contains("tenant_id IS NULL"))
  }

  @Test
  fun phase09a_realtime_client_subscribes_to_regulatory_global_and_tenant_tables() {
    val client = resolveRepoFile("src/main/java/com/example/core/realtime/SupabaseRealtimeClient.kt").readText()
    val host = resolveRepoFile("src/main/java/com/example/feature/regulatory/presentation/RegulatoryLiveHost.kt").readText()
    assertTrue(client.contains("private val globalTables"))
    assertTrue(client.contains("regulatory_impact_assessments"))
    assertTrue(client.contains("regulatory_sources"))
    assertTrue(host.contains("change.table.startsWith(\"regulatory_\")"))
    assertTrue(host.contains("regulatoryViewModel.refreshAll()"))
    assertTrue(host.contains("observeTenantChanges(membership.tenantId)"))
  }

  @Test
  fun phase09a_auth_context_excludes_inactive_expired_memberships_and_inactive_roles() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_auth_context_active_membership_guard.sql").readText()
    assertTrue(migration.contains("m.status = 'ACTIVE'"))
    assertTrue(migration.contains("m.lifecycle_state = 'ACTIVE'"))
    assertTrue(migration.contains("m.expires_at IS NULL OR m.expires_at > now()"))
    assertTrue(migration.contains("r.is_active = true"))
    assertTrue(migration.contains("t.status NOT IN ('SUSPENDED', 'CLOSED', 'ARCHIVED')"))
    assertTrue(migration.contains("REVOKE ALL ON FUNCTION public.rpc_resolve_unified_auth_context(uuid, text) FROM PUBLIC, anon"))
    assertTrue(migration.contains("GRANT EXECUTE ON FUNCTION public.rpc_resolve_unified_auth_context(uuid, text) TO authenticated"))
  }


  @Test
  fun phase09a_evidence_attachment_uses_atomic_tenant_scoped_rpc_and_existing_rls() {
    val rpcMigration = resolveRepoFile("supabase/migrations/20261231_phase09a_attach_compliance_evidence_rpc.sql").readText()
    val rlsFix = resolveRepoFile("supabase/migrations/20261231_phase09a_attach_compliance_evidence_rls_fix.sql").readText()
    val evidenceGuard = resolveRepoFile("supabase/migrations/20261231_phase09a_tenant_compliance_evidence_storage.sql").readText()
    val gateway = resolveRepoFile("src/main/java/com/example/feature/regulatory/core/data/RegulatoryEvidenceGateway.kt").readText()
    val panel = resolveRepoFile("src/main/java/com/example/feature/regulatory/presentation/RegulatoryEvidencePanel.kt").readText()

    assertTrue(rpcMigration.contains("rpc_attach_tenant_compliance_evidence"))
    assertTrue(rpcMigration.contains("SECURITY INVOKER"))
    assertTrue(rpcMigration.contains("rpc_check_tenant_wide_permission"))
    assertTrue(rpcMigration.contains("GRANT EXECUTE"))
    assertTrue(rpcMigration.contains("FROM PUBLIC, anon;"))
    assertTrue(rpcMigration.contains("TO authenticated;"))
    assertTrue(rlsFix.contains("SECURITY INVOKER"))
    assertTrue(rlsFix.contains("assessment trigger validates the live private Storage object"))
    assertTrue(evidenceGuard.contains("trg_guard_tenant_compliance_evidence_references"))
    assertTrue(gateway.contains("rpc_attach_tenant_compliance_evidence"))
    assertTrue(gateway.contains("listAssessments"))
    assertTrue(panel.contains("gateway.attachEvidence"))
    assertTrue(panel.contains("selectedEvidenceId"))
  }


  @Test
  fun phase09a_regulatory_tenant_level_reads_and_writes_require_tenant_wide_membership() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_tenant_wide_write_scope_hardening.sql").readText()
    listOf(
      "reg_actions_write_managed",
      "reg_impacts_update_managed",
      "reg_impacts_write_managed",
      "reg_analysis_select_authorized",
    ).forEach { assertTrue("Missing hardened policy: $it", migration.contains(it)) }
    assertTrue(migration.contains("rpc_check_tenant_wide_permission"))
    assertFalse(migration.contains("has_permission("))
    assertFalse(migration.contains("has_current_tenant_regulatory_permission("))
  }

  @Test
  fun phase09a_scoped_regulatory_reviewers_are_limited_to_assigned_action_items() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_action_reviewer_scope_hardening.sql").readText()
    assertTrue(migration.contains("assigned_reviewer_user_id = auth.uid()"))
    assertTrue(migration.contains("rpc_check_tenant_wide_permission"))
    assertTrue(migration.contains("reg_comments_select_scoped"))
  }

  @Test
  fun scoped_permission_helper_fails_closed_without_explicit_target_and_checks_active_membership() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_scoped_permission_fail_closed.sql").readText()
    assertTrue(migration.contains("p_target_branch_id IS NOT NULL"))
    assertTrue(migration.contains("p_target_department_id IS NOT NULL"))
    assertTrue(migration.contains("p_target_employee_id IS NOT NULL"))
    assertTrue(migration.contains("m.status = 'ACTIVE'"))
    assertTrue(migration.contains("t.status NOT IN ('SUSPENDED', 'CLOSED', 'ARCHIVED')"))
    assertTrue(migration.contains("SET search_path TO 'pg_catalog', 'public', 'auth', 'pg_temp'"))
    assertTrue(migration.contains("NULL targets never grant scoped access"))
  }

  @Test
  fun branch_scoped_work_location_and_schedule_rpcs_pass_explicit_organization_targets() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_branch_scoped_rpc_authorization_repair.sql").readText()
    assertTrue(migration.contains("p_branch_id, NULL, NULL"))
    assertTrue(migration.contains("p_scope_type = ''BRANCH''"))
    assertTrue(migration.contains("p_scope_type = ''DEPARTMENT''"))
    assertTrue(migration.contains("p_scope_type IN (''EMPLOYEE'', ''TEAM'')"))
  }

  @Test
  fun scoped_row_policies_bind_employee_branch_and_department_targets() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_row_scoped_attendance_leave_overtime_schedule_rls.sql").readText()
    assertTrue(migration.contains("public.employees e"))
    assertTrue(migration.contains("schedule_assignments.scope_target_id"))
    assertFalse(migration.contains("scope_type = ANY (ARRAY['BRANCH'"))
  }

  @Test
  fun schedule_exception_and_audit_policies_do_not_grant_blanket_scope_visibility() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_schedule_and_audit_row_scope_hardening.sql").readText()
    assertTrue(migration.contains("schedule_exceptions.employee_id IS NOT NULL"))
    assertTrue(migration.contains("geofence_versions.work_location_id"))
    assertTrue(migration.contains("overtime_audit_logs.overtime_request_id"))
  }

  @Test
  fun phase09a_r19_r24_scoped_authorization_repairs_are_registered() {
    val expected = listOf(
      "20261231_phase09a_remaining_scoped_rpc_and_audit_policy_repair.sql",
      "20261231_phase09a_cross_branch_assignment_and_tenant_manage_repair.sql",
      "20261231_phase09a_attendance_overtime_review_rpc_scope_repair.sql",
      "20261231_phase09a_tenant_wide_management_permission_cleanup.sql",
      "20261231_phase09a_scoped_team_attendance_and_schedule_history.sql",
      "20261231_phase09a_security_definer_search_path_pinning.sql"
    )
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    expected.forEach { assertTrue(runner.contains(it)) }
    val r19 = resolveRepoFile("supabase/migrations/20261231_phase09a_remaining_scoped_rpc_and_audit_policy_repair.sql").readText()
    assertTrue(r19.contains("rpc_check_tenant_wide_permission"))
    assertTrue(r19.contains("schedule_exceptions"))
    val r20 = resolveRepoFile("supabase/migrations/20261231_phase09a_cross_branch_assignment_and_tenant_manage_repair.sql").readText()
    assertTrue(r20.contains("v_location_branch"))
    assertTrue(r20.contains("p_branch_id IS DISTINCT FROM v_emp.branch_id"))
    val r21 = resolveRepoFile("supabase/migrations/20261231_phase09a_attendance_overtime_review_rpc_scope_repair.sql").readText()
    assertTrue(r21.contains("v_rec.employee_id"))
    assertTrue(r21.contains("v_ev.employee_id"))
    val r23 = resolveRepoFile("supabase/migrations/20261231_phase09a_scoped_team_attendance_and_schedule_history.sql").readText()
    assertTrue(r23.contains("attendance.read.team"))
    assertTrue(r23.contains("schedule_assignment_history"))
    val r24 = resolveRepoFile("supabase/migrations/20261231_phase09a_security_definer_search_path_pinning.sql").readText()
    assertTrue(r24.contains("pg_catalog, public, auth, pg_temp"))
  }

  @Test
  fun branch_scoped_work_location_assignment_rejects_branchless_targets() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_branchless_work_location_assignment_guard.sql").readText()
    assertTrue(migration.contains("v_location_branch IS NOT NULL"))
    assertTrue(migration.contains("rpc_check_tenant_permission_v2"))
    assertTrue(migration.contains("attendance.location.manage"))
  }

  @Test
  fun phase09a_r27_self_service_rpc_tenant_binding_covers_attendance_leave_overtime_and_selfie() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_self_service_attendance_leave_jwt_tenant_binding.sql").readText()
    listOf(
      "rpc_check_in",
      "rpc_check_in_with_location",
      "rpc_check_in_with_selfie_and_location",
      "rpc_check_out",
      "rpc_check_out_with_location",
      "rpc_authorize_selfie_upload",
      "rpc_confirm_selfie_upload",
      "rpc_submit_leave_request_v2",
      "rpc_submit_overtime_request_v2",
    ).forEach { assertTrue(migration.contains(it)) }
    assertTrue(migration.contains("auth.jwt() ->> ''tenant_id''"))
    assertTrue(migration.contains("IS DISTINCT FROM p_tenant_id::text"))
    assertTrue(migration.contains("auth.uid() IS NULL"))
  }

  @Test
  fun self_service_jwt_tenant_binding_and_global_definer_search_path_are_registered() {
    val selfService = resolveRepoFile("supabase/migrations/20261231_phase09a_self_service_attendance_leave_jwt_tenant_binding.sql").readText()
    assertTrue(selfService.contains("auth.jwt() ->> ''tenant_id''"))
    assertTrue(selfService.contains("rpc_check_in_with_selfie_and_location"))
    val globalSearchPath = resolveRepoFile("supabase/migrations/20261231_phase09a_global_security_definer_search_path_pinning.sql").readText()
    assertTrue(globalSearchPath.contains("ALTER FUNCTION"))
    assertTrue(globalSearchPath.contains("pg_catalog, public, auth, extensions, pg_temp"))
    assertTrue(globalSearchPath.contains("v_unpinned<>0"))
  }

  @Test
  fun phase09a_r28_payroll_snapshot_and_approval_require_tenant_wide_permission() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_tenantwide_scope_hardening.sql").readText()
    assertTrue(migration.contains("rpc_create_payroll_input_snapshot"))
    assertTrue(migration.contains("rpc_approve_payroll_run"))
    assertTrue(migration.contains("rpc_check_tenant_wide_permission"))
    assertTrue(migration.contains("payroll.calculate"))
    assertTrue(migration.contains("payroll.approve"))
    assertTrue(migration.contains("auth.jwt() ->> ''tenant_id''"))
  }


  @Test
  fun phase09a_r29_overtime_execution_requires_active_jwt_tenant_binding() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_overtime_execution_jwt_tenant_binding.sql").readText()
    assertTrue(migration.contains("rpc_record_overtime_execution"))
    assertTrue(migration.contains("auth.jwt() ->> ''tenant_id''"))
    assertTrue(migration.contains("IS DISTINCT FROM p_tenant_id::text"))
    assertTrue(migration.contains("auth.uid() IS NULL"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_overtime_execution_jwt_tenant_binding.sql"))
  }


  @Test
  fun phase09a_r30_overtime_self_service_requires_active_non_revoked_membership() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_overtime_execution_active_membership_guard.sql").readText()
    val normalizedMigration = migration.replace("''", "'")
    listOf(
      "m.employee_id = v_req.employee_id",
      "m.is_active = true",
      "m.lifecycle_state = 'ACTIVE'",
      "m.status = 'ACTIVE'",
      "m.revoked_at IS NULL",
      "m.expires_at IS NULL OR m.expires_at > now()",
      "t.status NOT IN",
      "r.is_active = true",
      "rpc_check_tenant_permission_v2",
    ).forEach { assertTrue("Missing active membership guard: $it", normalizedMigration.contains(it)) }
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_overtime_execution_active_membership_guard.sql"))
  }


  @Test
  fun phase09a_r31_payroll_idempotency_keys_are_bound_to_exact_tenant_transaction() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_idempotency_transaction_binding.sql").readText()
    listOf(
      "payroll_runs r WHERE r.id=p_run_id AND r.tenant_id=p_tenant_id AND r.period_id=p_period_id",
      "payroll_periods p WHERE p.id=p_period_id AND p.tenant_id=p_tenant_id",
      "employees e WHERE e.id=p_employee_id AND e.tenant_id=p_tenant_id",
      "Idempotency replay payload mismatch",
      "v_row.snapshot_sha256 IS DISTINCT FROM p_snapshot_sha256",
      "v_row.input_payload IS DISTINCT FROM p_input_payload",
      "Idempotency replay key is bound to another overtime export",
      "v_existing.overtime_request_id IS DISTINCT FROM p_request_id",
      "v_existing.payroll_period_id IS DISTINCT FROM p_payroll_period_id",
    ).forEach { assertTrue("Missing R31 safeguard: $it", migration.contains(it)) }
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_idempotency_transaction_binding.sql"))
  }


  @Test
  fun phase09a_r32_payroll_snapshot_creation_serializes_with_approval_and_rejects_locked_periods() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_snapshot_approval_lock_serialization.sql").readText()
    assertTrue(migration.contains("payroll_runs r WHERE r.id=p_run_id"))
    assertTrue(migration.contains("FOR UPDATE"))
    assertTrue(migration.contains("v_run.status IN (''LOCKED'', ''REJECTED'')"))
    assertTrue(migration.contains("p.is_locked=false"))
    assertTrue(migration.contains("Payroll run is finalized or its period is locked"))
    assertTrue(migration.contains("Payroll period is missing, belongs to another tenant, or is already locked"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_snapshot_approval_lock_serialization.sql"))
  }


  @Test
  fun phase09a_r33_payroll_authorization_precedes_row_lock_acquisition() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_authorize_before_row_lock.sql").readText()
    assertTrue(migration.contains("Pre-lock authorization: payroll.calculate"))
    assertTrue(migration.contains("Pre-lock authorization: payroll.approve"))
    assertTrue(migration.contains("rpc_check_tenant_wide_permission"))
    assertTrue(migration.contains("SELECT tenant_id INTO v_tenant_id"))
    assertTrue(migration.contains("auth.jwt() ->> ''tenant_id''"))
    assertTrue(migration.contains("SELECT * INTO v_run"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_authorize_before_row_lock.sql"))
  }


  @Test
  fun phase09a_r34_snapshot_creation_locks_period_before_writing() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_period_snapshot_row_lock.sql").readText()
    assertTrue(migration.contains("FOR UPDATE"))
    assertTrue(migration.contains("FOR SHARE"))
    assertTrue(migration.contains("Payroll period cannot accept payroll snapshots"))
    assertTrue(migration.contains("p.is_locked=false"))
    assertTrue(migration.contains("payroll_run then payroll_period"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_period_snapshot_row_lock.sql"))
  }


  @Test
  fun phase09a_r35_payroll_snapshot_hash_is_verified_server_side_and_state_is_gated() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_snapshot_server_hash_and_state_guard.sql").readText()
    assertTrue(migration.contains("extensions.digest(convert_to(p_input_payload::text, ''UTF8''), ''sha256'')"))
    assertTrue(migration.contains("canonical JSONB payload"))
    assertTrue(migration.contains("jsonb_typeof(p_input_payload)"))
    assertTrue(migration.contains("v_run.status NOT IN (''DRAFT'', ''CALCULATING'', ''VALIDATION_REQUIRED'')"))
    assertTrue(migration.contains("length(p_idempotency_key) > 200"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_snapshot_server_hash_and_state_guard.sql"))
  }


  @Test
  fun phase09a_r36_payroll_snapshot_insert_is_rpc_only() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_snapshot_rpc_only_writes.sql").readText()
    assertTrue(migration.contains("REVOKE INSERT ON TABLE public.payroll_input_snapshots FROM PUBLIC, anon, authenticated"))
    assertTrue(migration.contains("DROP POLICY IF EXISTS p_pis_insert"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_snapshot_rpc_only_writes.sql"))
  }


  @Test
  fun phase09a_r37_payroll_aggregate_amounts_cannot_be_negative() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_nonnegative_amount_constraints.sql").readText()
    assertTrue(migration.contains("payroll_runs_amounts_nonnegative"))
    assertTrue(migration.contains("payroll_run_items_amounts_nonnegative"))
    assertTrue(migration.contains("total_gross >= 0"))
    assertTrue(migration.contains("total_deductions >= 0"))
    assertTrue(migration.contains("net_salary >= 0"))
    assertTrue(migration.contains("VALIDATE CONSTRAINT"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_nonnegative_amount_constraints.sql"))
  }


  @Test
  fun phase09a_r38_payroll_approval_requires_snapshot_and_total_reconciliation() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_approval_reconciliation_gate.sql").readText()
    assertTrue(migration.contains("payroll_input_snapshots"))
    assertTrue(migration.contains("immutable input snapshots do not match"))
    assertTrue(migration.contains("run totals do not reconcile with payroll items"))
    assertTrue(migration.contains("Self-approval forbidden"))
    assertTrue(migration.contains("FOR UPDATE"))
    assertTrue(migration.contains("payroll.approve"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_approval_reconciliation_gate.sql"))
  }

  @Test
  fun phase09a_r39_payroll_arithmetic_is_enforced_by_database_constraints() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_row_arithmetic_invariants.sql").readText()
    assertTrue(migration.contains("payroll_calculation_details_amount_nonnegative"))
    assertTrue(migration.contains("payroll_run_items_net_reconciles"))
    assertTrue(migration.contains("payroll_runs_net_reconciles"))
    assertTrue(migration.contains("net_salary = gross_earnings - total_deductions"))
    assertTrue(migration.contains("VALIDATE CONSTRAINT"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_row_arithmetic_invariants.sql"))
  }


  @Test
  fun phase09a_r40_does_not_assume_net_formula_without_component_policy() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_remove_unverified_net_formula.sql").readText()
    assertTrue(migration.contains("DROP CONSTRAINT IF EXISTS payroll_run_items_net_reconciles"))
    assertTrue(migration.contains("DROP CONSTRAINT IF EXISTS payroll_runs_net_reconciles"))
    assertTrue(migration.contains("run totals do not reconcile with payroll items"))
    assertTrue(migration.contains("immutable input snapshots do not match"))
    assertTrue(migration.contains("reimbursement", ignoreCase = true))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_remove_unverified_net_formula.sql"))
  }


  @Test
  fun phase09a_r41_payroll_relations_are_tenant_bound_and_rules_are_governed() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_tenant_fk_and_rule_version_governance.sql").readText()
    assertTrue(migration.contains("salary_profiles_employee_tenant_fk"))
    assertTrue(migration.contains("payroll_runs_period_tenant_fk"))
    assertTrue(migration.contains("payroll_run_items_employee_tenant_fk"))
    assertTrue(migration.contains("payroll_input_snapshots_employee_tenant_fk"))
    assertTrue(migration.contains("payroll_calculation_details_item_tenant_fk"))
    assertTrue(migration.contains("guard_payroll_rule_version"))
    assertTrue(migration.contains("Verified payroll rule versions are immutable"))
    assertTrue(migration.contains("effective dates overlap"))
    assertTrue(migration.contains("FORCE ROW LEVEL SECURITY"))
    assertTrue(migration.contains("SECURITY INVOKER"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_tenant_fk_and_rule_version_governance.sql"))
  }


  @Test
  fun phase09a_r42_bpjs_percentage_guard_matches_rate_columns_without_escape_patterns() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_bpjs_rate_guard_matcher_fix.sql").readText()
    assertTrue(migration.contains("right(key, 4) = '_pct'"))
    assertTrue(migration.contains("between 0 and 100"))
    assertTrue(migration.contains("SECURITY INVOKER"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_bpjs_rate_guard_matcher_fix.sql"))
  }


  @Test
  fun phase09a_r43_payroll_fk_indexes_and_rls_policies_are_optimized() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_fk_index_and_policy_optimization.sql").readText()
    assertTrue(migration.contains("idx_payroll_runs_tenant_period"))
    assertTrue(migration.contains("idx_payroll_input_snapshots_tenant_employee"))
    assertTrue(migration.contains("DROP CONSTRAINT IF EXISTS payroll_run_items_employee_id_fkey"))
    assertTrue(migration.contains("CREATE POLICY p_pcv_insert"))
    assertTrue(migration.contains("CREATE POLICY p_pcv_update"))
    assertTrue(migration.contains("(SELECT auth.jwt())"))
    assertTrue(migration.contains("(SELECT auth.uid())"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_fk_index_and_policy_optimization.sql"))
  }


  @Test
  fun phase09a_r44_internal_payroll_trigger_cannot_be_called_as_rpc() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_rule_trigger_execute_revoke.sql").readText()
    assertTrue(migration.contains("REVOKE ALL ON FUNCTION public.guard_payroll_rule_version()"))
    assertTrue(migration.contains("FROM PUBLIC, anon, authenticated"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_rule_trigger_execute_revoke.sql"))
  }


  @Test
  fun phase09a_r45_payroll_approval_requires_verified_effective_statutory_rules() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_payroll_approval_requires_verified_statutory_rules.sql").readText()
    assertTrue(migration.contains("guard_payroll_run_production_rules"))
    assertTrue(migration.contains("is_verified_for_production = true"))
    assertTrue(migration.contains("verified_date <= CURRENT_DATE"))
    assertTrue(migration.contains("BPJS rule version is missing, unverified"))
    assertTrue(migration.contains("PPh 21 rule version is missing, unverified"))
    assertTrue(migration.contains("BEFORE UPDATE OF status ON public.payroll_runs"))
    assertTrue(migration.contains("REVOKE ALL ON FUNCTION"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_payroll_approval_requires_verified_statutory_rules.sql"))
  }

  @Test
  fun phase09a_security_advisor_remediations_revoke_direct_grants_remove_scope_bypasses_and_duplicate_indexes() {
    val grants = resolveRepoFile("supabase/migrations/20261231_phase09a_revoke_unused_direct_api_table_grants.sql").readText()
    assertTrue(grants.contains("REVOKE ALL PRIVILEGES ON TABLE"))
    listOf(
      "ai_model_configs", "ai_provider_configs", "billing_discounts", "billing_quotations",
      "billing_renewal_jobs", "billing_tax_configs", "payment_events", "role_permissions",
      "roles", "subscription_plans", "tenant_provisioning_jobs", "tenant_registrations", "workflows",
    ).forEach { assertTrue("Missing direct-grant lockdown for $it", grants.contains("public.$it")) }
    assertTrue(grants.contains("FROM anon, authenticated"))

    val policyFix = resolveRepoFile("supabase/migrations/20261231_phase09a_remove_permissive_tenant_read_bypasses.sql").readText()
    listOf(
      "ai_safety_tenant_select", "ai_tool_logs_tenant_select", "ai_usage_tenant_select",
      "tenant_read_departments", "tenant_read_positions",
    ).forEach { assertTrue("Missing removal of bypass policy $it", policyFix.contains(it)) }
    assertTrue(policyFix.contains("rpc_check_tenant_wide_permission"))
    assertTrue(policyFix.contains("departments_select_scoped"))
    assertTrue(policyFix.contains("positions_select_scoped"))

    val indexFix = resolveRepoFile("supabase/migrations/20261231_phase09a_remove_duplicate_indexes.sql").readText()
    listOf(
      "idx_att_location_events_emp_time",
      "idx_attendance_records_emp_date_desc",
      "idx_notifications_recipient",
    ).forEach { assertTrue("Missing duplicate index cleanup for $it", indexFix.contains(it)) }

    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_revoke_unused_direct_api_table_grants.sql"))
    assertTrue(runner.contains("20261231_phase09a_remove_permissive_tenant_read_bypasses.sql"))
    assertTrue(runner.contains("20261231_phase09a_remove_duplicate_indexes.sql"))
  }

  @Test
  fun phase09a_r61_tenant_admin_rpcs_require_tenant_wide_membership_scope() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_tenant_wide_admin_rpc_scope_hardening.sql").readText()
    listOf(
      "rpc_assign_reporting_line",
      "rpc_create_tenant_invitation",
      "rpc_manage_employee_account_link",
      "rpc_manage_tenant_membership_status",
      "rpc_revoke_membership_access",
      "rpc_decide_privileged_operation",
      "rpc_upsert_tenant_localization",
    ).forEach { assertTrue("Missing tenant-wide RPC hardening for $it", migration.contains("'$it'")) }
    assertTrue(migration.contains("public.rpc_check_tenant_wide_permission("))
    assertTrue(migration.contains("v_count <> cardinality(v_targets)"))
    assertTrue(migration.contains("v_new := replace("))
    assertEquals(1, Regex(Regex.escape("public.has_tenant_permission(")).findAll(migration).count())
  }

  @Test
  fun phase09a_r62_employee_transfer_lifecycle_and_document_access_require_target_membership_scope() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_employee_rpc_membership_scope_hardening.sql").readText()
    listOf(
      "rpc_transfer_employee_assignment",
      "rpc_transition_employee_lifecycle",
      "rpc_request_employee_document_access",
      "rpc_check_tenant_permission_v2",
      "v_employee.branch_id",
      "v_employee.department_id",
      "p_branch_id, p_department_id, p_employee_id",
      "v_emp.branch_id",
      "v_emp.department_id",
      "v_owner.branch_id",
      "v_owner.department_id",
      "auth.jwt() ->> 'tenant_id'",
    ).forEach { assertTrue("Missing R62 scope safeguard: $it", migration.contains(it)) }
    assertTrue(migration.contains("membership scope covering both the current and destination"))
    assertFalse(migration.contains("public.has_tenant_permission("))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_employee_rpc_membership_scope_hardening.sql"))
  }

  @Test
  fun phase09a_assessments_force_rls_and_preserve_privileged_service_bypass() {
    val migration = resolveRepoFile("supabase/migrations/20261231_phase09a_assessment_force_rls.sql").readText()
    assertTrue(migration.contains("ALTER TABLE public.tenant_compliance_assessments FORCE ROW LEVEL SECURITY"))
    assertTrue(migration.contains("rolname = 'postgres' AND rolbypassrls"))
    assertTrue(migration.contains("rolname = 'service_role' AND rolbypassrls"))
    val runner = resolveRepoFile("supabase/stage1_run_migrations.sh").readText()
    assertTrue(runner.contains("20261231_phase09a_assessment_force_rls.sql"))
  }

}
