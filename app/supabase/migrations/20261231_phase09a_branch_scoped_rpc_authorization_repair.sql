-- Phase 09A-R16: restore legitimate branch/employee-scoped operations after fail-closed IAM.
-- Only functions with explicit target identifiers are changed. Tenant-wide NULL checks remain fail-closed.

DO $migration$
DECLARE
  v_pair record;
  v_oid oid;
  v_def text;
  v_new text;
BEGIN
  FOR v_pair IN
    SELECT * FROM (VALUES
      ('rpc_upsert_work_location','attendance.location.manage'),
      ('rpc_upsert_work_location','tenant.manage'),
      ('rpc_upsert_work_location_v2','attendance.location.manage'),
      ('rpc_upsert_work_location_v2','tenant.manage'),
      ('rpc_upsert_work_schedule','attendance.schedule.manage'),
      ('rpc_upsert_work_schedule','tenant.manage'),
      ('rpc_upsert_geofence_policy','attendance.location.manage'),
      ('rpc_upsert_geofence_policy','tenant.manage'),
      ('rpc_upsert_selfie_policy','attendance.selfie.policy.manage'),
      ('rpc_upsert_selfie_policy','tenant.manage')
    ) AS x(function_name, permission_code)
  LOOP
    SELECT p.oid, pg_get_functiondef(p.oid)
      INTO v_oid, v_def
    FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
    WHERE n.nspname='public' AND p.proname=v_pair.function_name
    ORDER BY p.oid LIMIT 1;
    IF v_oid IS NULL THEN RAISE EXCEPTION 'Required RPC % not found', v_pair.function_name; END IF;
    v_new := replace(
      v_def,
      format('p_tenant_id, ''%s'', NULL, NULL, NULL)', v_pair.permission_code),
      format('p_tenant_id, ''%s'', p_branch_id, NULL, NULL)', v_pair.permission_code)
    );
    IF v_new = v_def THEN
      RAISE EXCEPTION 'Expected permission call not found: %.%', v_pair.function_name, v_pair.permission_code;
    END IF;
    EXECUTE v_new;
  END LOOP;
END
$migration$;

DO $migration$
DECLARE
  v_oid oid;
  v_def text;
  v_new text;
BEGIN
  SELECT p.oid, pg_get_functiondef(p.oid)
    INTO v_oid, v_def
  FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.proname='rpc_assign_work_schedule'
  ORDER BY p.oid LIMIT 1;
  IF v_oid IS NULL THEN RAISE EXCEPTION 'rpc_assign_work_schedule not found'; END IF;
  v_new := replace(v_def,
    'p_tenant_id, ''attendance.schedule.assign'', NULL, NULL, NULL)',
    'p_tenant_id, ''attendance.schedule.assign'', CASE WHEN p_scope_type = ''BRANCH'' THEN p_scope_target_id END, CASE WHEN p_scope_type = ''DEPARTMENT'' THEN p_scope_target_id END, CASE WHEN p_scope_type IN (''EMPLOYEE'', ''TEAM'') THEN p_scope_target_id END)');
  v_new := replace(v_new,
    'p_tenant_id, ''tenant.manage'', NULL, NULL, NULL)',
    'p_tenant_id, ''tenant.manage'', CASE WHEN p_scope_type = ''BRANCH'' THEN p_scope_target_id END, CASE WHEN p_scope_type = ''DEPARTMENT'' THEN p_scope_target_id END, CASE WHEN p_scope_type IN (''EMPLOYEE'', ''TEAM'') THEN p_scope_target_id END)');
  IF v_new = v_def THEN RAISE EXCEPTION 'Expected schedule authorization calls not found'; END IF;
  EXECUTE v_new;
END
$migration$;
