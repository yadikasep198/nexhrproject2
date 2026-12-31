-- Phase 09A-R26: pin search_path on every SECURITY DEFINER function in public.
-- pg_catalog is first, trusted application schemas are explicit, and pg_temp is last.
DO $migration$
DECLARE r record;
BEGIN
 FOR r IN
  SELECT p.oid::regprocedure AS signature
  FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.prosecdef=true
 LOOP
  EXECUTE format('ALTER FUNCTION %s SET search_path TO pg_catalog, public, auth, extensions, pg_temp',r.signature);
 END LOOP;
END$migration$;

DO $verify$
DECLARE v_total integer; v_unpinned integer; v_anon integer; v_public integer;
BEGIN
 SELECT count(*),
  count(*) FILTER(WHERE NOT (p.proconfig @> ARRAY['search_path=pg_catalog, public, auth, extensions, pg_temp'])),
  count(*) FILTER(WHERE has_function_privilege('anon',p.oid,'EXECUTE')),
  count(*) FILTER(WHERE has_function_privilege('public',p.oid,'EXECUTE'))
 INTO v_total,v_unpinned,v_anon,v_public
 FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.prosecdef=true;
 IF v_unpinned<>0 OR v_anon<>0 OR v_public<>0 THEN
  RAISE EXCEPTION 'SECURITY DEFINER audit failed: total %, unpinned %, anon %, public %',v_total,v_unpinned,v_anon,v_public;
 END IF;
END$verify$;
