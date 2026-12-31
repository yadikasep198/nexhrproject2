-- Phase 09A-R14: enforce tenant-wide scope for tenant-level Regulatory writes and analysis.
-- These tables have no branch/department ownership columns; scoped memberships must not mutate/read them tenant-wide.

DROP POLICY IF EXISTS reg_actions_write_managed ON public.regulatory_action_items;
CREATE POLICY reg_actions_write_managed
ON public.regulatory_action_items
FOR INSERT
TO authenticated
WITH CHECK (
  tenant_id = ((auth.jwt() ->> 'tenant_id')::uuid)
  AND public.rpc_check_tenant_wide_permission(tenant_id, 'regulatory.action.manage')
);

DROP POLICY IF EXISTS reg_impacts_update_managed ON public.regulatory_impact_assessments;
CREATE POLICY reg_impacts_update_managed
ON public.regulatory_impact_assessments
FOR UPDATE
TO authenticated
USING (
  tenant_id = ((auth.jwt() ->> 'tenant_id')::uuid)
  AND public.rpc_check_tenant_wide_permission(tenant_id, 'regulatory.impact.manage')
)
WITH CHECK (
  tenant_id = ((auth.jwt() ->> 'tenant_id')::uuid)
  AND public.rpc_check_tenant_wide_permission(tenant_id, 'regulatory.impact.manage')
);

DROP POLICY IF EXISTS reg_impacts_write_managed ON public.regulatory_impact_assessments;
CREATE POLICY reg_impacts_write_managed
ON public.regulatory_impact_assessments
FOR INSERT
TO authenticated
WITH CHECK (
  tenant_id = ((auth.jwt() ->> 'tenant_id')::uuid)
  AND public.rpc_check_tenant_wide_permission(tenant_id, 'regulatory.impact.manage')
);

DROP POLICY IF EXISTS reg_analysis_select_authorized ON public.regulatory_analysis;
CREATE POLICY reg_analysis_select_authorized
ON public.regulatory_analysis
FOR SELECT
TO authenticated
USING (
  public.rpc_check_tenant_wide_permission(
    (auth.jwt() ->> 'tenant_id')::uuid,
    'regulatory.analysis.view'
  )
);

COMMENT ON POLICY reg_actions_write_managed ON public.regulatory_action_items IS
'Only active tenant-wide members with regulatory.action.manage may create tenant action items.';
COMMENT ON POLICY reg_impacts_update_managed ON public.regulatory_impact_assessments IS
'Only active tenant-wide members with regulatory.impact.manage may update tenant impact assessments.';
COMMENT ON POLICY reg_impacts_write_managed ON public.regulatory_impact_assessments IS
'Only active tenant-wide members with regulatory.impact.manage may create tenant impact assessments.';
COMMENT ON POLICY reg_analysis_select_authorized ON public.regulatory_analysis IS
'Regulatory analysis is visible only to active tenant-wide members with regulatory.analysis.view.';
