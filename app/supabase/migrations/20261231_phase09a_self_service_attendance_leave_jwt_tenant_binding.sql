-- Phase 09A-R27: bind self-service attendance, selfie, leave and overtime RPCs to active JWT tenant.
-- Membership in a tenant is not sufficient when the caller's active JWT selects another tenant.
DO $migration$
DECLARE
  r record;
  v_new text;
BEGIN
  FOR r IN
    SELECT p.oid, p.proname, pg_get_functiondef(p.oid) AS definition
    FROM pg_proc p
    JOIN pg_namespace n ON n.oid = p.pronamespace
    WHERE n.nspname = 'public'
      AND p.prokind = 'f'
      AND p.proname IN (
        'rpc_check_in',
        'rpc_check_in_with_location',
        'rpc_check_in_with_selfie_and_location',
        'rpc_check_out',
        'rpc_check_out_with_location',
        'rpc_authorize_selfie_upload',
        'rpc_confirm_selfie_upload',
        'rpc_submit_leave_request_v2',
        'rpc_submit_overtime_request_v2'
      )
  LOOP
    IF position('auth.jwt() ->> ''tenant_id''' IN r.definition) > 0 THEN
      CONTINUE;
    END IF;

    v_new := regexp_replace(
      r.definition,
      'BEGIN[[:space:]]+',
      E'BEGIN\n IF auth.uid() IS NULL OR (auth.jwt() ->> ''tenant_id'') IS DISTINCT FROM p_tenant_id::text THEN\n  RAISE EXCEPTION ''Tenant aktif tidak cocok dengan tenant permintaan atau sesi tidak valid.'';\n END IF;\n ',
      ''
    );

    IF v_new = r.definition THEN
      RAISE EXCEPTION 'Could not add active JWT tenant guard to %', r.proname;
    END IF;

    v_new := replace(
      v_new,
      'SET search_path TO ''public'', ''auth''',
      'SET search_path TO ''pg_catalog'', ''public'', ''auth'', ''extensions'', ''pg_temp'''
    );

    EXECUTE v_new;
  END LOOP;
END
$migration$;
