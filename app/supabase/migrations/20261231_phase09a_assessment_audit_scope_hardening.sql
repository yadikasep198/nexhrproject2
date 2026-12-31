-- Phase 09A-R8: restrict detailed assessment snapshots to assessment-authorized roles.
-- regulatory.audit.view alone is intentionally insufficient because it is also
-- granted to payroll/finance roles that must not read full confidential assessments.
DROP POLICY IF EXISTS tenant_compliance_assessment_audit_select_scoped
ON public.tenant_compliance_assessment_audit;
CREATE POLICY tenant_compliance_assessment_audit_select_scoped
ON public.tenant_compliance_assessment_audit
FOR SELECT TO authenticated
USING (
  public.rpc_check_tenant_wide_permission(tenant_id, 'regulatory.impact.view_all')
  OR public.rpc_check_tenant_wide_permission(tenant_id, 'regulatory.impact.manage')
);