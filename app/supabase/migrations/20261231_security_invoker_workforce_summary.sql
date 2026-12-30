-- NexHR security remediation: prevent workforce summary view from bypassing RLS.
-- Additive and non-destructive; the view remains readable by authenticated users,
-- but evaluates permissions and RLS as the invoking role.
ALTER VIEW public.v_workforce_department_summary
  SET (security_invoker = true);

REVOKE ALL PRIVILEGES
  ON TABLE public.v_workforce_department_summary
  FROM anon;

GRANT SELECT
  ON TABLE public.v_workforce_department_summary
  TO authenticated;

-- Anonymous clients must not read the underlying tenant-scoped snapshot table.
REVOKE ALL PRIVILEGES
  ON TABLE public.workforce_headcount_snapshots
  FROM anon;
