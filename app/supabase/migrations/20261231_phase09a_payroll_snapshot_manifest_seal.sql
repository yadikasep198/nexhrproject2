-- Phase 09A-R52: seal a deterministic manifest hash for the complete employee snapshot set before approval.
CREATE OR REPLACE FUNCTION public.guard_payroll_snapshot_manifest()
RETURNS trigger
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path TO 'pg_catalog', 'public', 'extensions', 'pg_temp'
AS $function$
DECLARE
  v_item_count bigint;
  v_snapshot_count bigint;
  v_manifest_hash text;
BEGIN
  IF NEW.status = 'PENDING_APPROVAL'
     AND OLD.status IS DISTINCT FROM 'PENDING_APPROVAL' THEN
    SELECT count(*) INTO v_item_count
    FROM public.payroll_run_items i
    WHERE i.tenant_id = NEW.tenant_id AND i.run_id = NEW.id;

    SELECT count(*) INTO v_snapshot_count
    FROM public.payroll_input_snapshots s
    WHERE s.tenant_id = NEW.tenant_id
      AND s.run_id = NEW.id
      AND s.period_id = NEW.period_id;

    IF v_item_count = 0 OR v_snapshot_count <> v_item_count THEN
      RAISE EXCEPTION 'Payroll submission blocked: every payroll item must have exactly one input snapshot.';
    END IF;

    IF EXISTS (
      SELECT 1
      FROM public.payroll_input_snapshots s
      WHERE s.tenant_id = NEW.tenant_id
        AND s.run_id = NEW.id
        AND s.period_id = NEW.period_id
        AND (
          s.engine_version IS DISTINCT FROM NEW.engine_version
          OR lower(s.snapshot_sha256) IS DISTINCT FROM
             encode(extensions.digest(convert_to(s.input_payload::text, 'UTF8'), 'sha256'), 'hex')
        )
    ) THEN
      RAISE EXCEPTION 'Payroll submission blocked: snapshot engine version or payload hash is invalid.';
    END IF;

    SELECT encode(
      extensions.digest(
        convert_to(
          COALESCE(
            string_agg(s.employee_id::text || ':' || lower(s.snapshot_sha256), E'\n' ORDER BY s.employee_id::text),
            ''
          ),
          'UTF8'
        ),
        'sha256'
      ),
      'hex'
    )
    INTO v_manifest_hash
    FROM public.payroll_input_snapshots s
    WHERE s.tenant_id = NEW.tenant_id
      AND s.run_id = NEW.id
      AND s.period_id = NEW.period_id;

    IF v_manifest_hash IS NULL OR v_manifest_hash !~ '^[0-9a-f]{64}$' THEN
      RAISE EXCEPTION 'Payroll submission blocked: snapshot manifest could not be sealed.';
    END IF;

    NEW.input_snapshot_hash := v_manifest_hash;
  END IF;
  RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS trg_payroll_snapshot_manifest_seal ON public.payroll_runs;
CREATE TRIGGER trg_payroll_snapshot_manifest_seal
BEFORE UPDATE OF status ON public.payroll_runs
FOR EACH ROW
EXECUTE FUNCTION public.guard_payroll_snapshot_manifest();

REVOKE ALL ON FUNCTION public.guard_payroll_snapshot_manifest() FROM PUBLIC, anon, authenticated, service_role;

DO $patch$
DECLARE
  v_def text;
  v_new text;
  v_decl text := '  v_total_snapshot_count bigint;';
  v_decl_new text := v_decl || chr(10) || '  v_manifest_hash text;';
  v_anchor text := $anchor$    IF EXISTS (
      SELECT 1
      FROM public.payroll_input_snapshots s$anchor$;
  v_insert text := $insert$    SELECT encode(
      extensions.digest(
        convert_to(
          COALESCE(
            string_agg(s.employee_id::text || ':' || lower(s.snapshot_sha256), E'\n' ORDER BY s.employee_id::text),
            ''
          ),
          'UTF8'
        ),
        'sha256'
      ),
      'hex'
    )
    INTO v_manifest_hash
    FROM public.payroll_input_snapshots s
    WHERE s.tenant_id = v_run.tenant_id
      AND s.run_id = v_run.id
      AND s.period_id = v_run.period_id;

    IF v_run.input_snapshot_hash IS DISTINCT FROM v_manifest_hash THEN
      RAISE EXCEPTION 'Payroll approval blocked: sealed snapshot manifest does not match the current employee snapshot set.';
    END IF;

    IF EXISTS (
      SELECT 1
      FROM public.payroll_input_snapshots s$insert$;
BEGIN
  SELECT pg_get_functiondef('public.rpc_approve_payroll_run(uuid,boolean,text)'::regprocedure)
  INTO v_def;

  IF position('v_manifest_hash text' IN v_def) = 0 THEN
    v_new := replace(v_def, v_decl, v_decl_new);
    IF v_new = v_def THEN
      RAISE EXCEPTION 'R52 could not add manifest hash variable to approval RPC.';
    END IF;
    v_def := v_new;
  END IF;

  IF position('sealed snapshot manifest does not match' IN v_def) = 0 THEN
    v_new := replace(v_def, v_anchor, v_insert);
    IF v_new = v_def THEN
      RAISE EXCEPTION 'R52 could not add manifest comparison to approval RPC.';
    END IF;
    v_def := v_new;
  END IF;

  EXECUTE v_def;
END
$patch$;

DO $verify$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_trigger
    WHERE tgrelid = 'public.payroll_runs'::regclass
      AND tgname = 'trg_payroll_snapshot_manifest_seal'
      AND NOT tgisinternal
      AND tgenabled <> 'D'
  ) THEN
    RAISE EXCEPTION 'R52 manifest seal trigger is missing or disabled.';
  END IF;

  IF position('sealed snapshot manifest does not match' IN
      pg_get_functiondef('public.rpc_approve_payroll_run(uuid,boolean,text)'::regprocedure)) = 0 THEN
    RAISE EXCEPTION 'R52 approval manifest comparison is missing.';
  END IF;
END
$verify$;
