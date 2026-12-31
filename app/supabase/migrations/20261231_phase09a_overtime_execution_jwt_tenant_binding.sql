-- Phase 09A-R29: bind overtime execution writes to the active JWT tenant.
-- Prevent an employee self-service branch from operating against a non-selected tenant.
DO $migration$
DECLARE
  v_oid oid;
  v_definition text;
  v_new text;
BEGIN
  SELECT p.oid, pg_get_functiondef(p.oid)
    INTO v_oid, v_definition
  FROM pg_proc p
  JOIN pg_namespace n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.proname = 'rpc_record_overtime_execution'
    AND pg_get_function_identity_arguments(p.oid) LIKE 'p_tenant_id uuid, p_request_id uuid%'
    AND p.prokind = 'f';

  IF v_oid IS NULL THEN
    RAISE EXCEPTION 'Expected rpc_record_overtime_execution(p_tenant_id, p_request_id, ...) was not found';
  END IF;

  IF position('auth.jwt() ->> ''tenant_id''' IN v_definition) > 0 THEN
    RETURN;
  END IF;

  v_new := regexp_replace(
    v_definition,
    'BEGIN[[:space:]]+',
    E'BEGIN\\n IF auth.uid() IS NULL OR (auth.jwt() ->> ''tenant_id'') IS DISTINCT FROM p_tenant_id::text THEN\\n  RAISE EXCEPTION ''Tenant aktif tidak cocok dengan tenant permintaan atau sesi tidak valid.'';\\n END IF;\\n ',
    ''
  );

  IF v_new = v_definition THEN
    RAISE EXCEPTION 'Could not inject active JWT tenant guard into rpc_record_overtime_execution';
  END IF;

  EXECUTE v_new;
  COMMENT ON FUNCTION public.rpc_record_overtime_execution(uuid, uuid, text, uuid, uuid, integer, integer)
    IS 'Records overtime execution only when p_tenant_id matches the authenticated active JWT tenant; employee self-service and scoped reviewer checks remain enforced.';
END
$migration$;
