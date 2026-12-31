-- Phase 09A-R28: payroll privileged operations require tenant-wide authorization.
-- Scoped branch/department memberships must not approve payroll runs or create tenant payroll snapshots.
DO $migration$
DECLARE v_def text;
BEGIN
 SELECT pg_get_functiondef('public.rpc_create_payroll_input_snapshot(uuid,uuid,uuid,uuid,text,jsonb,text,text)'::regprocedure) INTO v_def;
 IF position('rpc_check_tenant_wide_permission' IN v_def)=0 THEN
  v_def:=replace(v_def,
   'public.has_tenant_permission(p_tenant_id, ''payroll.calculate'')',
   'public.rpc_check_tenant_wide_permission(p_tenant_id, ''payroll.calculate'')');
  IF position('rpc_check_tenant_wide_permission' IN v_def)=0 THEN RAISE EXCEPTION 'Could not harden payroll snapshot permission'; END IF;
  EXECUTE v_def;
 END IF;
 SELECT pg_get_functiondef('public.rpc_approve_payroll_run(uuid,boolean,text)'::regprocedure) INTO v_def;
 IF position('rpc_check_tenant_wide_permission' IN v_def)=0 THEN
  v_def:=replace(v_def,
   'public.has_tenant_permission(v_run.tenant_id, ''payroll.approve'')',
   '((auth.uid() IS NOT NULL) AND (auth.jwt() ->> ''tenant_id'') IS NOT DISTINCT FROM v_run.tenant_id::text AND public.rpc_check_tenant_wide_permission(v_run.tenant_id, ''payroll.approve''))');
  IF position('rpc_check_tenant_wide_permission' IN v_def)=0 THEN RAISE EXCEPTION 'Could not harden payroll approval permission'; END IF;
  EXECUTE v_def;
 END IF;
END
$migration$;
