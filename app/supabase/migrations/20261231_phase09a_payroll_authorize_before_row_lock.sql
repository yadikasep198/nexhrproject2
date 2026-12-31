-- Phase 09A-R33: authorize payroll actors before acquiring row locks.
-- Prevent unauthorised callers from using SECURITY DEFINER RPCs to create lock contention.
DO $migration$
DECLARE
  v_oid oid;
  v_def text;
  v_new text;
  v_crlf text := chr(13)||chr(10);
  v_lf text := chr(10);
BEGIN
  SELECT p.oid, pg_get_functiondef(p.oid) INTO v_oid, v_def
  FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.proname='rpc_create_payroll_input_snapshot'
    AND pg_get_function_identity_arguments(p.oid) LIKE 'p_tenant_id uuid, p_run_id uuid, p_employee_id uuid, p_period_id uuid%';
  IF v_oid IS NULL THEN RAISE EXCEPTION 'rpc_create_payroll_input_snapshot not found'; END IF;

  IF position('Pre-lock authorization: payroll.calculate' IN v_def)=0 THEN
    v_new:=replace(v_def,
      'BEGIN'||v_lf||'  SELECT * INTO v_run',
      'BEGIN'||v_lf||
      '  -- Pre-lock authorization: payroll.calculate'||v_lf||
      '  IF NOT public.rpc_check_tenant_wide_permission(p_tenant_id, ''payroll.calculate'') THEN'||v_lf||
      '    RAISE EXCEPTION ''Unauthorized: payroll.calculate required'';'||v_lf||
      '  END IF;'||v_lf||
      '  SELECT * INTO v_run');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not move snapshot authorization before row lock'; END IF;
    EXECUTE v_new;
  END IF;

  SELECT p.oid, pg_get_functiondef(p.oid) INTO v_oid, v_def
  FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.proname='rpc_approve_payroll_run'
    AND pg_get_function_identity_arguments(p.oid) LIKE 'p_run_id uuid, p_approve boolean%';
  IF v_oid IS NULL THEN RAISE EXCEPTION 'rpc_approve_payroll_run not found'; END IF;

  IF position('Pre-lock authorization: payroll.approve' IN v_def)=0 THEN
    v_new:=replace(v_def,
      'DECLARE'||v_crlf||'  v_run public.payroll_runs%ROWTYPE;',
      'DECLARE'||v_crlf||'  v_run public.payroll_runs%ROWTYPE;'||v_crlf||'  v_tenant_id uuid;');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not add pre-lock tenant variable to approval'; END IF;
    v_def:=v_new;

    v_new:=replace(v_def,
      'BEGIN'||v_crlf||'  SELECT * INTO v_run',
      'BEGIN'||v_crlf||
      '  -- Pre-lock authorization: payroll.approve'||v_crlf||
      '  SELECT tenant_id INTO v_tenant_id FROM public.payroll_runs WHERE id=p_run_id;'||v_crlf||
      '  IF NOT FOUND THEN RAISE EXCEPTION ''Payroll run not found''; END IF;'||v_crlf||
      '  IF auth.uid() IS NULL OR (auth.jwt() ->> ''tenant_id'') IS DISTINCT FROM v_tenant_id::text'||v_crlf||
      '     OR NOT public.rpc_check_tenant_wide_permission(v_tenant_id, ''payroll.approve'') THEN'||v_crlf||
      '    RAISE EXCEPTION ''Unauthorized: payroll.approve required'';'||v_crlf||
      '  END IF;'||v_crlf||
      '  SELECT * INTO v_run');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not move approval authorization before row lock'; END IF;
    EXECUTE v_new;
  END IF;
END
$migration$;
