-- Phase 09A-R31: bind payroll idempotency keys to immutable transaction identity.
DO $migration$
DECLARE
  v_oid oid;
  v_def text;
  v_new text;
BEGIN
  SELECT p.oid, pg_get_functiondef(p.oid) INTO v_oid, v_def
  FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.proname='rpc_create_payroll_input_snapshot'
    AND pg_get_function_identity_arguments(p.oid) LIKE 'p_tenant_id uuid, p_run_id uuid, p_employee_id uuid, p_period_id uuid%';
  IF v_oid IS NULL THEN RAISE EXCEPTION 'rpc_create_payroll_input_snapshot not found'; END IF;

  IF position('Payroll snapshot references must belong to the same tenant' IN v_def)=0 THEN
    v_new := replace(v_def, 'BEGIN', 'BEGIN' || E'
  IF NOT EXISTS (SELECT 1 FROM public.payroll_runs r WHERE r.id=p_run_id AND r.tenant_id=p_tenant_id AND r.period_id=p_period_id)
     OR NOT EXISTS (SELECT 1 FROM public.payroll_periods p WHERE p.id=p_period_id AND p.tenant_id=p_tenant_id)
     OR NOT EXISTS (SELECT 1 FROM public.employees e WHERE e.id=p_employee_id AND e.tenant_id=p_tenant_id) THEN
    RAISE EXCEPTION ''Payroll snapshot references must belong to the same tenant and payroll period.'';
  END IF;
');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not add payroll snapshot tenant consistency guard'; END IF;
    v_def:=v_new;
  END IF;

  IF position('Idempotency replay payload mismatch' IN v_def)=0 THEN
    v_new:=replace(v_def, 'RETURN v_row;', E'IF v_row.run_id IS DISTINCT FROM p_run_id
     OR v_row.employee_id IS DISTINCT FROM p_employee_id
     OR v_row.period_id IS DISTINCT FROM p_period_id
     OR v_row.engine_version IS DISTINCT FROM p_engine_version
     OR v_row.snapshot_sha256 IS DISTINCT FROM p_snapshot_sha256
     OR v_row.input_payload IS DISTINCT FROM p_input_payload THEN
    RAISE EXCEPTION ''Idempotency replay payload mismatch: payroll snapshot key is already bound to another transaction.'';
  END IF;
  RETURN v_row;');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not add payroll snapshot replay identity check'; END IF;
    v_def:=v_new;
  END IF;
  EXECUTE v_def;

  SELECT p.oid, pg_get_functiondef(p.oid) INTO v_oid, v_def
  FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.proname='rpc_export_overtime_to_payroll'
    AND pg_get_function_identity_arguments(p.oid) LIKE 'p_tenant_id uuid, p_request_id uuid, p_payroll_period_id uuid%';
  IF v_oid IS NULL THEN RAISE EXCEPTION 'rpc_export_overtime_to_payroll not found'; END IF;

  IF position('Idempotency replay key is bound to another overtime export' IN v_def)=0 THEN
    v_new:=replace(v_def, 'IF FOUND THEN', E'IF FOUND THEN
    IF v_existing.overtime_request_id IS DISTINCT FROM p_request_id
       OR v_existing.payroll_period_id IS DISTINCT FROM p_payroll_period_id THEN
      RAISE EXCEPTION ''Idempotency replay key is bound to another overtime export.'';
    END IF;');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not add overtime export replay identity check'; END IF;
    EXECUTE v_new;
  END IF;
END
$migration$;
