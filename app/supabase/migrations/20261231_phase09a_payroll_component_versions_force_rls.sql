-- Phase 09A-R47: enforce RLS for table owners on tenant payroll component versions.
ALTER TABLE public.payroll_component_versions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_component_versions FORCE ROW LEVEL SECURITY;

DO $verify$
DECLARE
  v_enabled boolean;
  v_forced boolean;
BEGIN
  SELECT c.relrowsecurity, c.relforcerowsecurity
  INTO v_enabled, v_forced
  FROM pg_class c
  WHERE c.oid = 'public.payroll_component_versions'::regclass;
  IF NOT coalesce(v_enabled, false) OR NOT coalesce(v_forced, false) THEN
    RAISE EXCEPTION 'payroll_component_versions must have RLS enabled and forced.';
  END IF;
END
$verify$;
