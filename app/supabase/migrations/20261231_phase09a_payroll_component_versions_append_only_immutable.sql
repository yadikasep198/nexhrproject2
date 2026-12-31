-- Phase 09A-R48: payroll component versions are append-only immutable records.
REVOKE UPDATE, DELETE ON TABLE public.payroll_component_versions FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT ON TABLE public.payroll_component_versions TO authenticated;
DROP POLICY IF EXISTS p_pcv_update ON public.payroll_component_versions;
DROP POLICY IF EXISTS p_pcv_delete ON public.payroll_component_versions;
CREATE OR REPLACE FUNCTION public.prevent_payroll_component_version_mutation()
RETURNS trigger LANGUAGE plpgsql SECURITY INVOKER
SET search_path = pg_catalog, public, pg_temp
AS $function$
BEGIN
  RAISE EXCEPTION 'Payroll component versions are immutable; publish a new version instead.'
    USING ERRCODE = '55000';
END;
$function$;
REVOKE ALL ON FUNCTION public.prevent_payroll_component_version_mutation()
FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_payroll_component_version_immutable ON public.payroll_component_versions;
CREATE TRIGGER trg_payroll_component_version_immutable
BEFORE UPDATE OR DELETE ON public.payroll_component_versions
FOR EACH ROW EXECUTE FUNCTION public.prevent_payroll_component_version_mutation();
COMMENT ON TABLE public.payroll_component_versions IS
'Append-only tenant payroll component rule versions. Changes require a new version row; updates and deletes are prohibited.';
DO $verify$
BEGIN
  IF has_table_privilege('authenticated','public.payroll_component_versions','UPDATE')
     OR has_table_privilege('authenticated','public.payroll_component_versions','DELETE') THEN
    RAISE EXCEPTION 'Authenticated must not update or delete payroll component versions.';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgrelid='public.payroll_component_versions'::regclass
    AND tgname='trg_payroll_component_version_immutable' AND NOT tgisinternal AND tgenabled='O') THEN
    RAISE EXCEPTION 'Payroll component immutability trigger is missing or disabled.';
  END IF;
END
$verify$;
