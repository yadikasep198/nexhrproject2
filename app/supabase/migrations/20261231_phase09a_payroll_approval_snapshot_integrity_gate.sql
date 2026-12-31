-- Phase 09A-R51: verify every payroll snapshot at approval against its run engine and canonical payload hash.
DO $migration$
DECLARE
  v_oid oid;
  v_def text;
  v_new text;
  v_anchor text := $anchor$
    IF v_snapshot_count <> v_item_count THEN
      RAISE EXCEPTION 'Payroll approval blocked: payroll items and immutable input snapshots do not match.';
    END IF;
$anchor$;
  v_insert text := $insert$
    IF v_snapshot_count <> v_item_count THEN
      RAISE EXCEPTION 'Payroll approval blocked: payroll items and immutable input snapshots do not match.';
    END IF;

    SELECT count(*) INTO v_total_snapshot_count
    FROM public.payroll_input_snapshots s
    WHERE s.tenant_id = v_run.tenant_id
      AND s.run_id = v_run.id
      AND s.period_id = v_run.period_id;

    IF v_total_snapshot_count <> v_item_count THEN
      RAISE EXCEPTION 'Payroll approval blocked: extra or missing employee snapshots detected.';
    END IF;

    IF EXISTS (
      SELECT 1
      FROM public.payroll_input_snapshots s
      WHERE s.tenant_id = v_run.tenant_id
        AND s.run_id = v_run.id
        AND s.period_id = v_run.period_id
        AND (
          s.engine_version IS DISTINCT FROM v_run.engine_version
          OR lower(s.snapshot_sha256) IS DISTINCT FROM
             encode(extensions.digest(convert_to(s.input_payload::text, 'UTF8'), 'sha256'), 'hex')
        )
    ) THEN
      RAISE EXCEPTION 'Payroll approval blocked: snapshot engine version mismatch or payload hash integrity failure.';
    END IF;
$insert$;
BEGIN
  SELECT p.oid, pg_get_functiondef(p.oid)
    INTO v_oid, v_def
  FROM pg_proc p
  JOIN pg_namespace n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.proname = 'rpc_approve_payroll_run'
    AND pg_get_function_identity_arguments(p.oid) =
      'p_run_id uuid, p_approve boolean, p_rejection_reason text';

  IF v_oid IS NULL THEN
    RAISE EXCEPTION 'Exact rpc_approve_payroll_run signature not found.';
  END IF;

  IF position('v_total_snapshot_count' IN v_def) = 0 THEN
    v_new := replace(
      v_def,
      '  v_snapshot_count bigint;',
      '  v_snapshot_count bigint;' || chr(10) ||
      '  v_total_snapshot_count bigint;'
    );
    IF v_new = v_def THEN
      RAISE EXCEPTION 'Could not add snapshot count variable.';
    END IF;
    v_def := v_new;
  END IF;

  IF position('snapshot engine version mismatch or payload hash integrity failure' IN v_def) = 0 THEN
    v_new := replace(v_def, v_anchor, v_insert);
    IF v_new = v_def THEN
      RAISE EXCEPTION 'Could not inject snapshot integrity approval gate.';
    END IF;
    v_def := v_new;
    EXECUTE v_def;
  END IF;
END
$migration$;

DO $verify$
BEGIN
  IF position(
    'snapshot engine version mismatch or payload hash integrity failure'
    IN pg_get_functiondef('public.rpc_approve_payroll_run(uuid,boolean,text)'::regprocedure)
  ) = 0 THEN
    RAISE EXCEPTION 'R51 approval snapshot integrity gate verification failed.';
  END IF;
END
$verify$;
