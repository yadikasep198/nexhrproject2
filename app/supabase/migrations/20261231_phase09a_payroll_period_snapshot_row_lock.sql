-- Phase 09A-R34: lock the payroll period while creating input snapshots.
-- Lock order is payroll_run then payroll_period, matching approval, to serialize period closure.
DO $migration$
DECLARE
  v_oid oid;
  v_def text;
  v_new text;
  v_lf text := chr(10);
BEGIN
  SELECT p.oid, pg_get_functiondef(p.oid) INTO v_oid, v_def
  FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.proname='rpc_create_payroll_input_snapshot'
    AND pg_get_function_identity_arguments(p.oid) LIKE 'p_tenant_id uuid, p_run_id uuid, p_employee_id uuid, p_period_id uuid%';
  IF v_oid IS NULL THEN RAISE EXCEPTION 'rpc_create_payroll_input_snapshot not found'; END IF;

  IF position('FOR SHARE' IN v_def)=0 OR position('Payroll period cannot accept payroll snapshots' IN v_def)=0 THEN
    v_new:=replace(v_def,
      'SELECT * INTO v_run FROM public.payroll_runs r WHERE r.id=p_run_id AND r.tenant_id=p_tenant_id AND r.period_id=p_period_id FOR UPDATE;'||v_lf||
      '  IF NOT FOUND OR v_run.status IN (''LOCKED'', ''REJECTED'')'||v_lf||
      '     OR NOT EXISTS (SELECT 1 FROM public.payroll_periods p WHERE p.id=p_period_id AND p.tenant_id=p_tenant_id AND p.is_locked=false)'||v_lf||
      '     OR NOT EXISTS (SELECT 1 FROM public.employees e WHERE e.id=p_employee_id AND e.tenant_id=p_tenant_id) THEN'||v_lf||
      '    RAISE EXCEPTION ''Payroll run is finalized or its period is locked; snapshot creation is not allowed.'';'||v_lf||
      '  END IF;',
      'SELECT * INTO v_run FROM public.payroll_runs r WHERE r.id=p_run_id AND r.tenant_id=p_tenant_id AND r.period_id=p_period_id FOR UPDATE;'||v_lf||
      '  IF NOT FOUND THEN'||v_lf||
      '    RAISE EXCEPTION ''Payroll run not found for tenant and period.'';'||v_lf||
      '  END IF;'||v_lf||
      '  PERFORM 1 FROM public.payroll_periods p WHERE p.id=p_period_id AND p.tenant_id=p_tenant_id AND p.is_locked=false FOR SHARE;'||v_lf||
      '  IF NOT FOUND THEN'||v_lf||
      '    RAISE EXCEPTION ''Payroll period cannot accept payroll snapshots: missing, cross-tenant, or locked.'';'||v_lf||
      '  END IF;'||v_lf||
      '  IF v_run.status IN (''LOCKED'', ''REJECTED'')'||v_lf||
      '     OR NOT EXISTS (SELECT 1 FROM public.employees e WHERE e.id=p_employee_id AND e.tenant_id=p_tenant_id) THEN'||v_lf||
      '    RAISE EXCEPTION ''Payroll run is finalized or employee is outside the tenant; snapshot creation is not allowed.'';'||v_lf||
      '  END IF;');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not add payroll period row lock to snapshot creation'; END IF;
    EXECUTE v_new;
  END IF;
END
$migration$;
