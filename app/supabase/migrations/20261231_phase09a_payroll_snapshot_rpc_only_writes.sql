-- Phase 09A-R36: force payroll snapshots through the validated SECURITY DEFINER RPC.
REVOKE INSERT ON TABLE public.payroll_input_snapshots FROM PUBLIC, anon, authenticated;
DROP POLICY IF EXISTS p_pis_insert ON public.payroll_input_snapshots;
