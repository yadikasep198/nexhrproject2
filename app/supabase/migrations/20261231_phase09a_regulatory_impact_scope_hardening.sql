-- Phase 09A-R12: remove branch/department/operational permissions from
-- tenant-level impact rows. The table has no branch_id, department_id, or
-- employee_id columns, so those scopes cannot be safely enforced here.
DROP POLICY IF EXISTS reg_impacts_select_scoped
ON public.regulatory_impact_assessments;

CREATE POLICY reg_impacts_select_scoped
ON public.regulatory_impact_assessments
FOR SELECT TO authenticated
USING (
  tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
  AND (
    public.rpc_check_tenant_wide_permission(
      tenant_id, 'regulatory.impact.view_all'
    )
    OR public.rpc_check_tenant_wide_permission(
      tenant_id, 'regulatory.impact.view_payroll'
    )
  )
);

COMMENT ON POLICY reg_impacts_select_scoped
ON public.regulatory_impact_assessments IS
'Tenant-level impact rows are visible only to active tenant-wide impact reviewers or payroll reviewers. Branch, department and operational scopes are excluded because this table has no matching scope columns.';
