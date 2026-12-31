-- R55: correction requests are visible to their requester; approval queue remains tenant-wide.
DROP POLICY IF EXISTS payroll_corrections_select_scoped ON public.payroll_corrections;
CREATE POLICY payroll_corrections_select_scoped
ON public.payroll_corrections
FOR SELECT TO authenticated
USING (
  rpc_check_tenant_wide_permission(tenant_id, 'payroll.correction.approve')
  OR (
    requester_user_id = (SELECT auth.uid())
    AND rpc_check_tenant_permission_v2(
      tenant_id, 'payroll.correction.submit', NULL, NULL, employee_id
    )
  )
);
DO $verify$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_policy p
    JOIN pg_class c ON c.oid=p.polrelid
    JOIN pg_namespace n ON n.oid=c.relnamespace
    WHERE n.nspname='public'
      AND c.relname='payroll_corrections'
      AND p.polname='payroll_corrections_select_scoped'
      AND pg_get_expr(p.polqual,p.polrelid) LIKE '%requester_user_id%'
      AND pg_get_expr(p.polqual,p.polrelid) LIKE '%rpc_check_tenant_permission_v2%'
  ) THEN
    RAISE EXCEPTION 'R55 verification failed: correction requester scope is missing';
  END IF;
END;
$verify$;
