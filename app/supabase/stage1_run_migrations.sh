#!/usr/bin/env bash
set -euo pipefail

# NexHR Stage 1 — Deterministic Supabase Staging Migration Bootstrap
# Runs all 139 SQL migrations in verified topological dependency order (Phase 10J + Phase 00 + Phase 01 + Phase 01A + Phase 01B + Phase 02A–02F + Smart Geofencing + Phase 03A–03H + Phase 09A),
# records SHA-256 checksums in public.schema_migration_checks, and runs live SQL checks.
#
# Usage:
#   DATABASE_URL="postgresql://..." APP_ENVIRONMENT="STAGING" bash app/supabase/stage1_run_migrations.sh

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MIGRATIONS_DIR="${SCRIPT_DIR}/migrations"
VERIFY_SQL="${SCRIPT_DIR}/stage1_verify_staging.sql"
APP_ENV="${APP_ENVIRONMENT:-STAGING}"
OPERATOR="${MIGRATION_OPERATOR:-staging-bootstrap-cli}"

if [[ -z "${DATABASE_URL:-}" ]]; then
  echo "ERROR: DATABASE_URL environment variable is required (pointing to isolated STAGING DB)." >&2
  exit 2
fi

if [[ "${APP_ENV}" == "PRODUCTION" && "${CONFIRM_PRODUCTION_MIGRATION:-}" != "YES" ]]; then
  echo "ERROR: Refusing PRODUCTION execution without CONFIRM_PRODUCTION_MIGRATION=YES and verified backup." >&2
  exit 3
fi

ORDERED_MIGRATIONS=(
  "20261227_inbox_profile_ui01f.sql"
  "20261227_leave_management_ui01e.sql"
  "20261227_supervisor_operations_ui02.sql"
  "20261227_tenant_owner_admin_ui06.sql"
  "20261227_manager_workforce_ui03.sql"
  "20261227_hr_admin_manager_ui04.sql"
  "20261227_payroll_finance_ui05.sql"
  "20261227_regulatory_intelligence_ui09a.sql"
  "20261227_payroll_explainability_09b.sql"
  "20261227_workforce_intelligence_09c.sql"
  "20261227_universal_workflow_09d.sql"
  "20261227_ai_copilot_09e.sql"
  "20261227_anomaly_fraud_detection_09f.sql"
  "20261227_employee_experience_09g.sql"
  "20261227_phase07_security_hardening.sql"
  "20261227_phase10a_post_audit_remediation.sql"
  "20261228_phase10c_tenant_lifecycle.sql"
  "20261228_phase10d_subscription_billing.sql"
  "20261228_phase10e_enterprise_governance.sql"
  "20261228_phase10f_onboarding_support.sql"
  "20261228_phase10g_indonesian_readiness.sql"
  "20261228_phase10h_operational_readiness.sql"
  "20261228_phase00_org_builder_foundation.sql"
  "20261228_phase01_core_hr_lifecycle.sql"
  "20261228_phase01a_unified_iam.sql"
  "20261228_phase01b_auth_backend_completion.sql"
  "20261229_phase02a_attendance_core_engine.sql"
  "20261229_phase02b_gps_geofencing_engine.sql"
  "20261229_phase02c_selfie_identity_verification.sql"
  "20261229_phase02d_shift_time_tracking.sql"
  "20261229_phase02e_late_early_absence_engine.sql"
  "20261230_enterprise_smart_geofencing.sql"
  "20261230_phase02f_overtime_management.sql"
  "20261230_phase03a_leave_management.sql"
  "20261230_phase03a_leave_management_remediation.sql"
  "20261231_security_invoker_workforce_summary.sql"
  "20261231_restrict_anon_security_definer_functions.sql"
  "20261231_harden_security_definer_search_paths.sql"
  "20261231_phase02_attendance_idempotency_tenant_guard.sql"
  "20261231_phase02d_overtime_idempotency_owner_guard.sql"
  "20261231_phase02d_shift_month_batch.sql"
  "20261231_enable_tenant_app_realtime_publication.sql"
  "20261231_phase02f_remove_legacy_overtime_select_policy.sql"
  "20261231_phase02f_overtime_work_done_and_drafts.sql"
  "20261231_phase02f_verified_overtime_policy_enforcement.sql"
  "20261231_phase02f_overtime_policy_scope_guard.sql"
  "20261231_phase02f_overtime_quota_serialization.sql"
  "20261231_phase03a_leave_production_hardening.sql"
  "20261231_phase03b_leave_balance_policy_engine.sql"
  "20261231_phase03b_realtime_and_modify_sync.sql"
  "20261231_phase03b_revoke_direct_leave_balance_mutations.sql"
  "20261231_phase03b_leave_balance_view_read_only_hardening.sql"
  "20261231_phase03c_existing_schedule_schema_compatibility.sql"
  "20261231_phase03c_workforce_scheduling_engine.sql"
  "20261231_phase03c_scheduling_legacy_constraint_hardening.sql"
  "20261231_phase03d_holiday_availability_engine.sql"
  "20261231_phase03e_workforce_planning_engine.sql"
  "20261231_phase03f_workforce_analytics_engine.sql"
  "20261231_phase03g_verified_manager_helper_prerequisite.sql"
  "20261231_phase03g_performance_kpi_engine.sql"
  "20261231_phase03h_learning_development_engine.sql"
  "20261231_phase09a_indonesia_labor_compliance_foundation.sql"
  "20261231_phase09a_tenant_scope_and_effective_dates.sql"
  "20261231_phase09a_immutable_legal_obligations.sql"
  "20261231_phase09a_legal_verification_rpc.sql"
  "20261231_phase09a_regulatory_table_least_privilege.sql"
  "20261231_phase09a_tenant_bound_security_helpers.sql"
  "20261231_phase09a_active_membership_permission_helpers.sql"
  "20261231_phase09a_trusted_web_legal_reviewer.sql"
  "20261231_phase09a_private_legal_document_storage.sql"
  "20261231_phase09a_legacy_regulatory_least_privilege.sql"
  "20261231_phase09a_legal_document_metadata_select.sql"
  "20261231_phase09a_regulatory_realtime_publication.sql"
  "20261231_phase09a_regulatory_permission_rls.sql"
  "20261231_phase09a_regulatory_reference_permission_guard.sql"
  "20261231_phase09a_auth_context_permission_codes.sql"
  "20261231_phase09a_auth_context_active_membership_guard.sql"
  "20261231_phase09a_permission_epoch_invalidation.sql"
  "20261231_phase09a_compliance_evidence_guard.sql"
  "20261231_phase09a_tenant_compliance_evidence_storage.sql"
  "20261231_phase09a_assessment_audit_history.sql"
  "20261231_phase09a_assessment_audit_scope_hardening.sql"
  "20261231_phase09a_attach_compliance_evidence_rpc.sql"
  "20261231_phase09a_attach_compliance_evidence_rls_fix.sql"
  "20261231_phase09a_evidence_tenant_scope_hardening.sql"
  "20261231_phase09a_regulatory_impact_scope_hardening.sql"
  "20261231_phase09a_action_reviewer_scope_hardening.sql"
  "20261231_phase09a_tenant_wide_write_scope_hardening.sql"
  "20261231_phase09a_scoped_permission_fail_closed.sql"
  "20261231_phase09a_branch_scoped_rpc_authorization_repair.sql"
  "20261231_phase09a_row_scoped_attendance_leave_overtime_schedule_rls.sql"
  "20261231_phase09a_schedule_and_audit_row_scope_hardening.sql"
  "20261231_phase09a_employee_work_location_scope_repair.sql"
  "20261231_phase09a_attendance_rpc_employee_scope_repair.sql"
  "20261231_phase09a_leave_calendar_team_scope_and_tenant_guard.sql"
  "20261231_phase09a_remaining_scoped_rpc_and_audit_policy_repair.sql"
  "20261231_phase09a_cross_branch_assignment_and_tenant_manage_repair.sql"
  "20261231_phase09a_attendance_overtime_review_rpc_scope_repair.sql"
  "20261231_phase09a_tenant_wide_management_permission_cleanup.sql"
  "20261231_phase09a_scoped_team_attendance_and_schedule_history.sql"
  "20261231_phase09a_security_definer_search_path_pinning.sql"
  "20261231_phase09a_self_service_rpc_jwt_tenant_binding.sql"
  "20261231_phase09a_branchless_work_location_assignment_guard.sql"
  "20261231_phase09a_self_service_attendance_leave_jwt_tenant_binding.sql"
  "20261231_phase09a_global_security_definer_search_path_pinning.sql"
  "20261231_phase09a_payroll_tenantwide_scope_hardening.sql"
  "20261231_phase09a_overtime_execution_jwt_tenant_binding.sql"
  "20261231_phase09a_overtime_execution_active_membership_guard.sql"
  "20261231_phase09a_payroll_idempotency_transaction_binding.sql"
  "20261231_phase09a_payroll_snapshot_approval_lock_serialization.sql"
  "20261231_phase09a_payroll_authorize_before_row_lock.sql"
  "20261231_phase09a_payroll_period_snapshot_row_lock.sql"
  "20261231_phase09a_payroll_snapshot_server_hash_and_state_guard.sql"
  "20261231_phase09a_payroll_snapshot_rpc_only_writes.sql"
  "20261231_phase09a_payroll_nonnegative_amount_constraints.sql"
  "20261231_phase09a_payroll_approval_reconciliation_gate.sql"
  "20261231_phase09a_payroll_row_arithmetic_invariants.sql"
  "20261231_phase09a_payroll_remove_unverified_net_formula.sql"
  "20261231_phase09a_payroll_tenant_fk_and_rule_version_governance.sql"
  "20261231_phase09a_payroll_bpjs_rate_guard_matcher_fix.sql"
  "20261231_phase09a_payroll_fk_index_and_policy_optimization.sql"
  "20261231_phase09a_payroll_rule_trigger_execute_revoke.sql"
  "20261231_phase09a_payroll_approval_requires_verified_statutory_rules.sql"
  "20261231_phase09a_payroll_rule_table_least_privilege_scope_fix.sql"
  "20261231_phase09a_payroll_component_versions_force_rls.sql"
  "20261231_phase09a_payroll_component_versions_append_only_immutable.sql"
  "20261231_phase09a_payroll_input_snapshots_append_only_immutable.sql"
  "20261231_phase09a_payroll_approval_snapshot_integrity_gate.sql"
  "20261231_phase09a_payroll_snapshot_manifest_seal.sql"
  "20261231_phase09a_payroll_tenant_wide_rls_least_privilege.sql"
  "20261231_phase09a_payroll_correction_requester_scope.sql"
  "20261231_phase09a_payroll_snapshot_rule_version_binding.sql"
  "20261231_phase09a_payroll_snapshot_rule_binding_validation_hardening.sql"
  "20261231_phase09a_overtime_payroll_references_force_rls_least_privilege.sql"
  "20261231_phase09a_revoke_unused_direct_api_table_grants.sql"
  "20261231_phase09a_remove_permissive_tenant_read_bypasses.sql"
  "20261231_phase09a_remove_duplicate_indexes.sql"
  "20261231_phase09a_tenant_wide_admin_rpc_scope_hardening.sql"
  "20261231_phase09a_employee_rpc_membership_scope_hardening.sql"
  "20261231_phase09a_assessment_force_rls.sql"
)

echo "Starting NexHR Stage 1 migration bootstrap for APP_ENVIRONMENT=${APP_ENV}..."
for file in "${ORDERED_MIGRATIONS[@]}"; do
  full_path="${MIGRATIONS_DIR}/${file}"
  if [[ ! -f "${full_path}" ]]; then
    echo "ERROR: Missing migration file: ${full_path}" >&2
    exit 4
  fi
  echo "--> Applying ${file}"
  psql "${DATABASE_URL}" -v ON_ERROR_STOP=1 --single-transaction -f "${full_path}"
done

echo "Recording SHA-256 migration checksums into public.schema_migration_checks..."
for file in "${ORDERED_MIGRATIONS[@]}"; do
  full_path="${MIGRATIONS_DIR}/${file}"
  checksum="$(sha256sum "${full_path}" | awk '{print $1}')"
  psql "${DATABASE_URL}" -v ON_ERROR_STOP=1 \
    -v mig_name="${file}" \
    -v mig_sha="${checksum}" \
    -v mig_env="${APP_ENV}" \
    -v mig_op="${OPERATOR}" <<'SQL'
INSERT INTO public.schema_migration_checks (
  migration_name,
  checksum_sha256,
  environment,
  applied_by,
  rollback_note,
  verification_status
)
VALUES (
  :'mig_name',
  :'mig_sha',
  :'mig_env',
  :'mig_op',
  'Forward-fix preferred; verify pre-migration snapshot before any rollback.',
  'APPLIED'
)
ON CONFLICT (migration_name) DO UPDATE
SET
  checksum_sha256 = EXCLUDED.checksum_sha256,
  environment = EXCLUDED.environment,
  applied_by = EXCLUDED.applied_by,
  verified_at = now();
SQL
done

echo "Running Stage 1 live PostgreSQL security & RLS verification..."
psql "${DATABASE_URL}" -v ON_ERROR_STOP=1 -f "${VERIFY_SQL}"
echo "Stage 1 migration bootstrap & verification completed cleanly."
