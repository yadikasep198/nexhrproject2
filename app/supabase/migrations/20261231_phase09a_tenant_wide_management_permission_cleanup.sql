-- Phase 09A-R22 cleanup: tenant.manage fallback must be tenant-wide; preserve explicit branch permission checks.
DO $migration$
DECLARE r record; v_new text; v_def text;
BEGIN
 FOR r IN
  SELECT p.oid,pg_get_functiondef(p.oid) def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.proname IN
   ('rpc_upsert_work_location','rpc_upsert_work_location_v2','rpc_upsert_geofence_policy','rpc_upsert_selfie_policy','rpc_upsert_work_schedule','rpc_assign_work_schedule')
 LOOP
  v_def:=r.def;
  v_new:=replace(v_def,
   'public.rpc_check_tenant_permission_v2(p_tenant_id, ''tenant.manage'', p_branch_id, NULL, NULL)',
   'public.rpc_check_tenant_wide_permission(p_tenant_id, ''tenant.manage'')');
  v_new:=replace(v_new,
   'public.rpc_check_tenant_permission_v2(p_tenant_id, ''tenant.manage'', CASE WHEN p_scope_type = ''BRANCH'' THEN p_scope_target_id END, CASE WHEN p_scope_type = ''DEPARTMENT'' THEN p_scope_target_id END, CASE WHEN p_scope_type IN (''EMPLOYEE'', ''TEAM'') THEN p_scope_target_id END)',
   'public.rpc_check_tenant_wide_permission(p_tenant_id, ''tenant.manage'')');
  IF v_new IS DISTINCT FROM v_def THEN EXECUTE v_new; END IF;
 END LOOP;
 SELECT pg_get_functiondef(p.oid) INTO v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
 WHERE n.nspname='public' AND p.proname='rpc_upsert_shift_definition' ORDER BY p.oid LIMIT 1;
 v_new:=replace(v_def,
  'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.shift.manage'', NULL, NULL, NULL)',
  'public.rpc_check_tenant_wide_permission(p_tenant_id, ''attendance.shift.manage'')');
 IF v_new=v_def THEN RAISE EXCEPTION 'shift definition tenant scope repair failed'; END IF; EXECUTE v_new;
END$migration$;
