-- Phase 09A-R21: preserve row-scoped team calendar access and bind calendar RPC to the active JWT tenant.
-- has_tenant_permission is only a coarse entitlement gate; every non-self calendar row is still checked
-- by rpc_check_tenant_permission_v2 with that row's branch, department and employee identifiers.

DO $migration$
DECLARE
  v_oid oid;
  v_def text;
  v_new text;
BEGIN
  SELECT p.oid, pg_get_functiondef(p.oid)
    INTO v_oid, v_def
  FROM pg_proc p
  JOIN pg_namespace n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.proname = 'rpc_get_leave_calendar_v2'
    AND pg_get_function_identity_arguments(p.oid) =
      'p_tenant_id uuid, p_start_date date, p_end_date date, p_leave_type_id uuid, p_department_id uuid, p_branch_id uuid'
  LIMIT 1;

  IF v_oid IS NULL THEN
    RAISE EXCEPTION 'Expected rpc_get_leave_calendar_v2 signature not found';
  END IF;

  v_new := replace(
    v_def,
    'v_can_team := public.rpc_check_tenant_permission_v2(p_tenant_id, ''leave.view_team'', p_branch_id, p_department_id, NULL);',
    'v_can_team := public.has_tenant_permission(p_tenant_id, ''leave.view_team'');'
  );
  IF v_new = v_def THEN
    RAISE EXCEPTION 'Leave calendar team entitlement gate was not found';
  END IF;

  v_def := v_new;
  v_new := replace(
    v_def,
    'IF v_uid IS NULL THEN RAISE EXCEPTION ''Autentikasi diperlukan.''; END IF;',
    'IF v_uid IS NULL THEN RAISE EXCEPTION ''Autentikasi diperlukan.''; END IF;
  IF (auth.jwt() ->> ''tenant_id'') IS DISTINCT FROM p_tenant_id::text THEN
    RAISE EXCEPTION ''Tenant aktif tidak cocok dengan tenant permintaan.'';
  END IF;'
  );
  IF v_new = v_def THEN
    RAISE EXCEPTION 'Leave calendar tenant binding guard insertion point was not found';
  END IF;

  v_new := replace(
    v_new,
    'SET search_path TO ''public'', ''auth''',
    'SET search_path TO ''pg_catalog'', ''public'', ''auth'', ''pg_temp'''
  );

  EXECUTE v_new;
END
$migration$;
