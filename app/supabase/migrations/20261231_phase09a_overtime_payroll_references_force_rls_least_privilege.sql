-- Phase 09A-R60: overtime-to-payroll reference least privilege.
-- Preserve the scoped SELECT policy while removing unused direct client DML grants.
-- The audited SECURITY DEFINER export RPC remains the only client entry point for writes.

ALTER TABLE public.overtime_payroll_references ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.overtime_payroll_references FORCE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.overtime_payroll_references FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.overtime_payroll_references TO authenticated;

COMMENT ON TABLE public.overtime_payroll_references IS
'Tenant-scoped overtime payroll export references. Authenticated clients are read-only; writes are performed by the audited rpc_export_overtime_to_payroll SECURITY DEFINER RPC.';
