-- Phase 09A-R25: bind SECURITY DEFINER self-service location and schedule-history RPCs to active JWT tenant.
-- Membership in another tenant must never be sufficient to read data by supplying its tenant UUID.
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
      AND p.proname IN ('rpc_list_location_events', 'rpc_list_schedule_history')
      AND p.prokind = 'f'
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
      RAISE EXCEPTION 'Could not insert JWT tenant guard into %', r.proname;
    END IF;

    EXECUTE v_new;
  END LOOP;
END
$migration$;

COMMENT ON FUNCTION public.rpc_list_location_events(uuid, uuid, integer) IS
'Lists location events only within the active JWT tenant; self-service access cannot select another tenant by UUID.';
COMMENT ON FUNCTION public.rpc_list_schedule_history(uuid, uuid, integer) IS
'Lists schedule history only within the active JWT tenant; self-service access cannot select another tenant by UUID.';
