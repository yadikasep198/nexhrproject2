-- Phase 09A-R32: serialize payroll snapshot creation against approval/locking.
-- Snapshot creation and maker-checker approval acquire the same payroll_runs row lock.
DO $migration$
DECLARE
  v_oid oid;
  v_def text;
  v_new text;
  v_lf text := chr(10);
  v_crlf text := chr(13)||chr(10);
BEGIN
  SELECT p.oid, pg_get_functiondef(p.oid) INTO v_oid, v_def
  FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.proname='rpc_create_payroll_input_snapshot'
    AND pg_get_function_identity_arguments(p.oid) LIKE 'p_tenant_id uuid, p_run_id uuid, p_employee_id uuid, p_period_id uuid%';
  IF v_oid IS NULL THEN RAISE EXCEPTION 'rpc_create_payroll_input_snapshot not found'; END IF;

  IF position('FOR UPDATE' IN v_def)=0 OR position('Payroll run is finalized or its period is locked' IN v_def)=0 THEN
    v_new := replace(v_def,
      'DECLARE'||v_crlf||'  v_row public.payroll_input_snapshots%ROWTYPE;',
      'DECLARE'||v_crlf||'  v_row public.payroll_input_snapshots%ROWTYPE;'||v_crlf||'  v_run public.payroll_runs%ROWTYPE;');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not add payroll run row variable'; END IF;
    v_def:=v_new;

    v_new := replace(v_def,
      'IF NOT EXISTS (SELECT 1 FROM public.payroll_runs r WHERE r.id=p_run_id AND r.tenant_id=p_tenant_id AND r.period_id=p_period_id)'||v_lf||
      '     OR NOT EXISTS (SELECT 1 FROM public.payroll_periods p WHERE p.id=p_period_id AND p.tenant_id=p_tenant_id)'||v_lf||
      '     OR NOT EXISTS (SELECT 1 FROM public.employees e WHERE e.id=p_employee_id AND e.tenant_id=p_tenant_id) THEN'||v_lf||
      '    RAISE EXCEPTION ''Payroll snapshot references must belong to the same tenant and payroll period.'';'||v_lf||
      '  END IF;',
      'SELECT * INTO v_run FROM public.payroll_runs r WHERE r.id=p_run_id AND r.tenant_id=p_tenant_id AND r.period_id=p_period_id FOR UPDATE;'||v_lf||
      '  IF NOT FOUND OR v_run.status IN (''LOCKED'', ''REJECTED'')'||v_lf||
      '     OR NOT EXISTS (SELECT 1 FROM public.payroll_periods p WHERE p.id=p_period_id AND p.tenant_id=p_tenant_id AND p.is_locked=false)'||v_lf||
      '     OR NOT EXISTS (SELECT 1 FROM public.employees e WHERE e.id=p_employee_id AND e.tenant_id=p_tenant_id) THEN'||v_lf||
      '    RAISE EXCEPTION ''Payroll run is finalized or its period is locked; snapshot creation is not allowed.'';'||v_lf||
      '  END IF;');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not replace snapshot reference validation with locked run validation'; END IF;
    v_def:=v_new;
    EXECUTE v_def;
  END IF;

  SELECT p.oid, pg_get_functiondef(p.oid) INTO v_oid, v_def
  FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.proname='rpc_approve_payroll_run'
    AND pg_get_function_identity_arguments(p.oid) LIKE 'p_run_id uuid, p_approve boolean%';
  IF v_oid IS NULL THEN RAISE EXCEPTION 'rpc_approve_payroll_run not found'; END IF;

  IF position('Payroll period is missing, belongs to another tenant, or is already locked' IN v_def)=0 THEN
    v_new:=replace(v_def,
      'IF v_run.status <> ''PENDING_APPROVAL'' THEN'||v_crlf||
      '    RAISE EXCEPTION ''Duplicate or invalid transition from status %'', v_run.status;'||v_crlf||
      '  END IF;',
      'IF v_run.status <> ''PENDING_APPROVAL'' THEN'||v_crlf||
      '    RAISE EXCEPTION ''Duplicate or invalid transition from status %'', v_run.status;'||v_crlf||
      '  END IF;'||v_crlf||v_crlf||
      '  PERFORM 1 FROM public.payroll_periods p WHERE p.id=v_run.period_id AND p.tenant_id=v_run.tenant_id AND p.is_locked=false FOR UPDATE;'||v_crlf||
      '  IF NOT FOUND THEN'||v_crlf||
      '    RAISE EXCEPTION ''Payroll period is missing, belongs to another tenant, or is already locked.'';'||v_crlf||
      '  END IF;');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not add payroll period lock guard to approval'; END IF;
    EXECUTE v_new;
  END IF;
END
$migration$;
