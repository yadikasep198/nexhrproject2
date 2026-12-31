-- Phase 09A-R26: restore the previously applied branchless work-location assignment guard to source control.
-- Scoped location managers may assign only branch-bound locations within their authorized branch.
-- Tenant-wide tenant.manage remains the explicit path for branchless/global locations.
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
    AND p.proname = 'rpc_assign_employee_work_location'
    AND pg_get_function_identity_arguments(p.oid) =
      'p_tenant_id uuid, p_employee_id uuid, p_work_location_id uuid, p_is_primary boolean, p_is_active boolean'
  LIMIT 1;

  IF v_oid IS NULL THEN
    RAISE EXCEPTION 'Expected rpc_assign_employee_work_location signature not found';
  END IF;

  IF position('v_location_branch IS NOT NULL' IN v_def) > 0 THEN
    RETURN;
  END IF;

  v_new := replace(
    v_def,
    '(v_location_branch IS NULL OR public.rpc_check_tenant_permission_v2(p_tenant_id,''attendance.location.manage'',v_location_branch,NULL,NULL))',
    '(v_location_branch IS NOT NULL AND public.rpc_check_tenant_permission_v2(p_tenant_id,''attendance.location.manage'',v_location_branch,NULL,NULL))'
  );

  IF v_new = v_def THEN
    RAISE EXCEPTION 'Could not safely apply branchless work-location assignment guard';
  END IF;

  EXECUTE v_new;
END
$migration$;
