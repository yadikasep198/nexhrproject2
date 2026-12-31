-- Phase 09A-R20: bind attendance exception reconciliation and time reconciliation to employee organization scope.
-- Optional employee_id remains tenant-wide-only when NULL; when present, branch and department are resolved server-side.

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
    AND p.proname = 'rpc_detect_and_sync_attendance_exceptions'
    AND pg_get_function_identity_arguments(p.oid) =
      'p_tenant_id uuid, p_work_date date, p_employee_id uuid, p_idempotency_key text'
  LIMIT 1;

  IF v_oid IS NULL THEN
    RAISE EXCEPTION 'Expected rpc_detect_and_sync_attendance_exceptions signature not found';
  END IF;

  v_new := replace(
    v_def,
    'NULL, NULL, p_employee_id',
    '(SELECT e.branch_id FROM public.employees e WHERE e.id = p_employee_id AND e.tenant_id = p_tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id = p_employee_id AND e.tenant_id = p_tenant_id), p_employee_id'
  );

  IF v_new = v_def THEN
    RAISE EXCEPTION 'Attendance exception RPC did not contain the expected NULL employee-scope targets';
  END IF;

  v_new := replace(v_new, 'SET search_path TO ''public'', ''auth''',
    'SET search_path TO ''pg_catalog'', ''public'', ''auth'', ''pg_temp''');
  EXECUTE v_new;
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
  FROM pg_proc p
  JOIN pg_namespace n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.proname = 'rpc_reconcile_attendance_time'
    AND pg_get_function_identity_arguments(p.oid) =
      'p_tenant_id uuid, p_attendance_record_id uuid'
  LIMIT 1;

  IF v_oid IS NULL THEN
    RAISE EXCEPTION 'Expected rpc_reconcile_attendance_time signature not found';
  END IF;

  v_new := replace(
    v_def,
    'NULL, NULL, v_rec.employee_id',
    '(SELECT e.branch_id FROM public.employees e WHERE e.id = v_rec.employee_id AND e.tenant_id = p_tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id = v_rec.employee_id AND e.tenant_id = p_tenant_id), v_rec.employee_id'
  );

  IF v_new = v_def THEN
    RAISE EXCEPTION 'Attendance time reconciliation did not contain the expected NULL employee-scope targets';
  END IF;

  v_new := replace(v_new, 'SET search_path TO ''public'', ''auth''',
    'SET search_path TO ''pg_catalog'', ''public'', ''auth'', ''pg_temp''');
  EXECUTE v_new;
END
$migration$;
