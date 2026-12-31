-- Phase 09A-R50: payroll input snapshots are immutable audit evidence from creation.
REVOKE ALL ON TABLE public.payroll_input_snapshots FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE ON TABLE public.payroll_input_snapshots FROM authenticated;
GRANT SELECT ON TABLE public.payroll_input_snapshots TO authenticated;

CREATE OR REPLACE FUNCTION public.prevent_finalized_snapshot_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path TO 'pg_catalog', 'public', 'auth', 'pg_temp'
AS $function$
BEGIN
  RAISE EXCEPTION 'Payroll input snapshots are append-only and immutable; create a new snapshot with a new idempotency key.'
    USING ERRCODE = '55000';
END;
$function$;

REVOKE ALL ON FUNCTION public.prevent_finalized_snapshot_mutation() FROM PUBLIC, anon, authenticated, service_role;

DROP POLICY IF EXISTS p_pis_update ON public.payroll_input_snapshots;
DROP POLICY IF EXISTS p_pis_delete ON public.payroll_input_snapshots;
DROP POLICY IF EXISTS p_pis_insert ON public.payroll_input_snapshots;

DO $verify$
BEGIN
  IF has_table_privilege('anon','public.payroll_input_snapshots','SELECT')
     OR has_table_privilege('anon','public.payroll_input_snapshots','INSERT')
     OR has_table_privilege('authenticated','public.payroll_input_snapshots','INSERT')
     OR has_table_privilege('authenticated','public.payroll_input_snapshots','UPDATE')
     OR has_table_privilege('authenticated','public.payroll_input_snapshots','DELETE') THEN
    RAISE EXCEPTION 'Payroll snapshot direct client privileges are not least-privilege.';
  END IF;
  IF NOT has_table_privilege('authenticated','public.payroll_input_snapshots','SELECT') THEN
    RAISE EXCEPTION 'Authenticated payroll snapshot SELECT is required.';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM pg_trigger t
    WHERE t.tgrelid='public.payroll_input_snapshots'::regclass
      AND t.tgname='trg_pis_immutable' AND t.tgenabled='O'
  ) THEN
    RAISE EXCEPTION 'Payroll snapshot immutable trigger is missing or disabled.';
  END IF;
END
$verify$;

COMMENT ON TABLE public.payroll_input_snapshots IS
'Append-only payroll calculation evidence. Created exclusively through the validated SECURITY DEFINER snapshot RPC; client direct writes are prohibited.';
