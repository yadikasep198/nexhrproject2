-- Phase 09A-R46: least-privilege grants and tenant-wide authorization for payroll rule configuration.
-- National statutory rule catalogues are readable by signed-in clients but never directly writable.
-- Tenant-specific component versions require tenant-wide payroll rule permissions.

REVOKE ALL PRIVILEGES ON TABLE public.bpjs_rule_versions FROM PUBLIC, anon, authenticated;
REVOKE ALL PRIVILEGES ON TABLE public.tax_rule_versions FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.bpjs_rule_versions TO authenticated;
GRANT SELECT ON TABLE public.tax_rule_versions TO authenticated;

REVOKE ALL PRIVILEGES ON TABLE public.salary_components FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.salary_components TO authenticated;

REVOKE ALL PRIVILEGES ON TABLE public.payroll_component_versions FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.payroll_component_versions TO authenticated;

DROP POLICY IF EXISTS bpjs_rules_select_auth ON public.bpjs_rule_versions;
CREATE POLICY bpjs_rules_select_auth ON public.bpjs_rule_versions
FOR SELECT TO authenticated USING (true);

DROP POLICY IF EXISTS tax_rules_select_auth ON public.tax_rule_versions;
CREATE POLICY tax_rules_select_auth ON public.tax_rule_versions
FOR SELECT TO authenticated USING (true);

DROP POLICY IF EXISTS salary_components_select ON public.salary_components;
CREATE POLICY salary_components_select ON public.salary_components
FOR SELECT TO authenticated
USING (
  tenant_id = (SELECT (auth.jwt() ->> 'tenant_id')::uuid)
  AND public.rpc_check_tenant_wide_permission(tenant_id, 'payroll.component.view')
);

DROP POLICY IF EXISTS p_pcv_select ON public.payroll_component_versions;
CREATE POLICY p_pcv_select ON public.payroll_component_versions
FOR SELECT TO authenticated
USING (
  tenant_id = (SELECT (auth.jwt() ->> 'tenant_id')::uuid)
  AND (
    public.rpc_check_tenant_wide_permission(tenant_id, 'payroll.rule_version.view')
    OR public.rpc_check_tenant_wide_permission(tenant_id, 'payroll.rule_version.manage')
  )
);

DROP POLICY IF EXISTS p_pcv_insert ON public.payroll_component_versions;
CREATE POLICY p_pcv_insert ON public.payroll_component_versions
FOR INSERT TO authenticated
WITH CHECK (
  tenant_id = (SELECT (auth.jwt() ->> 'tenant_id')::uuid)
  AND public.rpc_check_tenant_wide_permission(tenant_id, 'payroll.rule_version.manage')
);

DROP POLICY IF EXISTS p_pcv_update ON public.payroll_component_versions;
CREATE POLICY p_pcv_update ON public.payroll_component_versions
FOR UPDATE TO authenticated
USING (
  tenant_id = (SELECT (auth.jwt() ->> 'tenant_id')::uuid)
  AND public.rpc_check_tenant_wide_permission(tenant_id, 'payroll.rule_version.manage')
)
WITH CHECK (
  tenant_id = (SELECT (auth.jwt() ->> 'tenant_id')::uuid)
  AND public.rpc_check_tenant_wide_permission(tenant_id, 'payroll.rule_version.manage')
);

DROP POLICY IF EXISTS p_pcv_delete ON public.payroll_component_versions;
CREATE POLICY p_pcv_delete ON public.payroll_component_versions
FOR DELETE TO authenticated
USING (
  tenant_id = (SELECT (auth.jwt() ->> 'tenant_id')::uuid)
  AND public.rpc_check_tenant_wide_permission(tenant_id, 'payroll.rule_version.manage')
);

COMMENT ON POLICY p_pcv_select ON public.payroll_component_versions IS
'Only active tenant-wide memberships may view tenant payroll component versions.';
COMMENT ON POLICY p_pcv_insert ON public.payroll_component_versions IS
'Only active tenant-wide memberships with payroll.rule_version.manage may insert component versions.';
COMMENT ON POLICY p_pcv_update ON public.payroll_component_versions IS
'Only active tenant-wide memberships with payroll.rule_version.manage may update component versions.';
COMMENT ON POLICY p_pcv_delete ON public.payroll_component_versions IS
'Only active tenant-wide memberships with payroll.rule_version.manage may delete component versions.';
