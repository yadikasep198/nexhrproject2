-- Phase 09A-R38: reconcile payroll totals and immutable employee snapshots before approval.
CREATE OR REPLACE FUNCTION public.rpc_approve_payroll_run(
  p_run_id uuid,
  p_approve boolean,
  p_rejection_reason text DEFAULT ''::text
)
RETURNS public.payroll_runs
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
DECLARE
  v_run public.payroll_runs%ROWTYPE;
  v_tenant_id uuid;
  v_item_count bigint;
  v_snapshot_count bigint;
  v_invalid_net_count bigint;
  v_totals record;
BEGIN
  SELECT tenant_id INTO v_tenant_id FROM public.payroll_runs WHERE id = p_run_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Payroll run not found'; END IF;

  IF auth.uid() IS NULL
     OR (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM v_tenant_id::text
     OR NOT public.rpc_check_tenant_wide_permission(v_tenant_id, 'payroll.approve') THEN
    RAISE EXCEPTION 'Unauthorized: payroll.approve required';
  END IF;

  SELECT * INTO v_run FROM public.payroll_runs WHERE id = p_run_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Payroll run not found'; END IF;

  IF auth.uid() IS NULL
     OR (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM v_run.tenant_id::text
     OR NOT public.rpc_check_tenant_wide_permission(v_run.tenant_id, 'payroll.approve') THEN
    RAISE EXCEPTION 'Unauthorized: payroll.approve required';
  END IF;

  IF v_run.maker_user_id = auth.uid() THEN
    RAISE EXCEPTION 'Self-approval forbidden (maker-checker enforced)';
  END IF;

  IF v_run.status <> 'PENDING_APPROVAL' THEN
    RAISE EXCEPTION 'Duplicate or invalid transition from status %', v_run.status;
  END IF;

  PERFORM 1 FROM public.payroll_periods p
  WHERE p.id = v_run.period_id AND p.tenant_id = v_run.tenant_id AND p.is_locked = false
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Payroll period is missing, belongs to another tenant, or is already locked.';
  END IF;

  IF p_approve THEN
    SELECT count(*) INTO v_item_count FROM public.payroll_run_items i
    WHERE i.tenant_id = v_run.tenant_id AND i.run_id = v_run.id;
    IF v_item_count = 0 THEN
      RAISE EXCEPTION 'Payroll approval blocked: run has no payroll items.';
    END IF;

    SELECT count(*) INTO v_snapshot_count
    FROM public.payroll_input_snapshots s
    JOIN public.payroll_run_items i
      ON i.tenant_id = s.tenant_id AND i.run_id = s.run_id AND i.employee_id = s.employee_id
    WHERE s.tenant_id = v_run.tenant_id AND s.run_id = v_run.id AND s.period_id = v_run.period_id;
    IF v_snapshot_count <> v_item_count THEN
      RAISE EXCEPTION 'Payroll approval blocked: payroll items and immutable input snapshots do not match.';
    END IF;

    SELECT
      COALESCE(sum(i.gross_earnings), 0) AS total_gross,
      COALESCE(sum(i.total_deductions), 0) AS total_deductions,
      COALESCE(sum(i.net_salary), 0) AS total_net,
      COALESCE(sum(i.bpjs_employer), 0) AS total_bpjs_employer,
      COALESCE(sum(i.bpjs_employee), 0) AS total_bpjs_employee,
      COALESCE(sum(i.pph21_amount), 0) AS total_pph21
    INTO v_totals
    FROM public.payroll_run_items i
    WHERE i.tenant_id = v_run.tenant_id AND i.run_id = v_run.id;

    IF v_run.total_gross IS DISTINCT FROM v_totals.total_gross
       OR v_run.total_deductions IS DISTINCT FROM v_totals.total_deductions
       OR v_run.total_net IS DISTINCT FROM v_totals.total_net
       OR v_run.total_bpjs_employer IS DISTINCT FROM v_totals.total_bpjs_employer
       OR v_run.total_bpjs_employee IS DISTINCT FROM v_totals.total_bpjs_employee
       OR v_run.total_pph21 IS DISTINCT FROM v_totals.total_pph21 THEN
      RAISE EXCEPTION 'Payroll approval blocked: run totals do not reconcile with payroll items.';
    END IF;

    SELECT count(*) INTO v_invalid_net_count
    FROM public.payroll_run_items i
    WHERE i.tenant_id = v_run.tenant_id AND i.run_id = v_run.id
      AND i.net_salary <> i.gross_earnings - i.total_deductions;
    IF v_invalid_net_count > 0 THEN
      RAISE EXCEPTION 'Payroll approval blocked: one or more net salary amounts do not equal gross earnings minus deductions.';
    END IF;
  ELSE
    IF length(trim(COALESCE(p_rejection_reason, ''))) < 5 THEN
      RAISE EXCEPTION 'Rejection reason must be at least 5 characters';
    END IF;
  END IF;

  UPDATE public.payroll_runs
  SET status = CASE WHEN p_approve THEN 'LOCKED' ELSE 'REJECTED' END,
      checker_user_id = auth.uid(),
      approved_at = now(),
      rejection_reason = CASE WHEN p_approve THEN NULL ELSE trim(p_rejection_reason) END
  WHERE id = v_run.id
  RETURNING * INTO v_run;

  INSERT INTO public.payroll_audit_logs (tenant_id, actor_user_id, action, target_type, target_id, detail)
  VALUES (
    v_run.tenant_id, auth.uid(),
    CASE WHEN p_approve THEN 'RUN_APPROVED_LOCKED' ELSE 'RUN_REJECTED' END,
    'payroll_runs', v_run.id::text,
    jsonb_build_object(
      'reason', p_rejection_reason,
      'item_count', v_item_count,
      'snapshot_count', v_snapshot_count,
      'reconciled_totals', CASE WHEN p_approve THEN to_jsonb(v_totals) ELSE NULL END
    )
  );
  RETURN v_run;
END;
$function$;
