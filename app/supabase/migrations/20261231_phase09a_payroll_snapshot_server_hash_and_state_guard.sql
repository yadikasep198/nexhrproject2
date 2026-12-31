-- Phase 09A-R35: server-verified payroll snapshot integrity and state gating.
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
    AND pg_get_function_identity_arguments(p.oid) = 'p_tenant_id uuid, p_run_id uuid, p_employee_id uuid, p_period_id uuid, p_engine_version text, p_input_payload jsonb, p_snapshot_sha256 text, p_idempotency_key text';
  IF v_oid IS NULL THEN RAISE EXCEPTION 'rpc_create_payroll_input_snapshot exact signature not found'; END IF;

  IF position('Server-side SHA-256 verification' IN v_def)=0 THEN
    v_new:=replace(v_def,
      'BEGIN'||v_lf||'  -- Pre-lock authorization: payroll.calculate',
      'BEGIN'||v_lf||
      '  -- Server-side SHA-256 verification'||v_lf||
      '  IF p_input_payload IS NULL OR jsonb_typeof(p_input_payload) <> ''object'' THEN'||v_lf||
      '    RAISE EXCEPTION ''Payroll snapshot payload must be a JSON object.'';'||v_lf||
      '  END IF;'||v_lf||
      '  IF p_engine_version IS NULL OR length(trim(p_engine_version)) = 0 OR length(p_engine_version) > 128 THEN'||v_lf||
      '    RAISE EXCEPTION ''Invalid payroll calculation engine version.'';'||v_lf||
      '  END IF;'||v_lf||
      '  IF p_idempotency_key IS NULL OR length(trim(p_idempotency_key)) < 8 OR length(p_idempotency_key) > 200 THEN'||v_lf||
      '    RAISE EXCEPTION ''Invalid payroll snapshot idempotency key.'';'||v_lf||
      '  END IF;'||v_lf||
      '  IF p_snapshot_sha256 IS NULL OR p_snapshot_sha256 !~ ''^[0-9a-fA-F]{64}$'''||v_lf||
      '     OR lower(p_snapshot_sha256) <> encode(extensions.digest(convert_to(p_input_payload::text, ''UTF8''), ''sha256''), ''hex'') THEN'||v_lf||
      '    RAISE EXCEPTION ''Payroll snapshot SHA-256 does not match canonical JSONB payload.'';'||v_lf||
      '  END IF;'||v_lf||
      '  -- Pre-lock authorization: payroll.calculate');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not inject server-side snapshot hash verification'; END IF;
    v_def:=v_new;
  END IF;

  IF position('v_run.status NOT IN (''DRAFT'', ''CALCULATING'', ''VALIDATION_REQUIRED'')' IN v_def)=0 THEN
    v_new:=replace(v_def,
      'IF v_run.status IN (''LOCKED'', ''REJECTED'')',
      'IF v_run.status NOT IN (''DRAFT'', ''CALCULATING'', ''VALIDATION_REQUIRED'')');
    IF v_new=v_def THEN RAISE EXCEPTION 'Could not tighten payroll run status gate'; END IF;
    v_def:=v_new;
  END IF;

  EXECUTE v_def;
END
$migration$;
