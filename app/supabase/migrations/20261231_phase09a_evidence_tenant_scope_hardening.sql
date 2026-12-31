-- Phase 09A-R11: evidence access is tenant-wide by design.
-- Evidence records do not carry branch/department attribution. Do not allow
-- a branch/dept/team-scoped permission to authorize tenant-wide evidence access.
DROP POLICY IF EXISTS tenant_compliance_evidence_select_scoped
ON public.tenant_compliance_evidence;

CREATE POLICY tenant_compliance_evidence_select_scoped
ON public.tenant_compliance_evidence
FOR SELECT TO authenticated
USING (
  public.rpc_check_tenant_wide_permission(
    tenant_id, 'regulatory.impact.view_all'
  )
  OR public.rpc_check_tenant_wide_permission(
    tenant_id, 'regulatory.impact.manage'
  )
);

COMMENT ON POLICY tenant_compliance_evidence_select_scoped
ON public.tenant_compliance_evidence IS
'Only active tenant-wide regulatory impact reviewers may read tenant-level evidence metadata; branch, department, team and own-record scopes are insufficient.';
