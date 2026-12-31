-- Phase 09A-R43: remove redundant single-column payroll FKs, index tenant-bound relations, and tighten policy evaluation.
CREATE INDEX IF NOT EXISTS idx_payroll_runs_tenant_period ON public.payroll_runs(tenant_id, period_id);
CREATE INDEX IF NOT EXISTS idx_payroll_run_items_tenant_employee ON public.payroll_run_items(tenant_id, employee_id);
CREATE INDEX IF NOT EXISTS idx_payroll_input_snapshots_tenant_run ON public.payroll_input_snapshots(tenant_id, run_id);
CREATE INDEX IF NOT EXISTS idx_payroll_input_snapshots_tenant_period ON public.payroll_input_snapshots(tenant_id, period_id);
CREATE INDEX IF NOT EXISTS idx_payroll_input_snapshots_tenant_employee ON public.payroll_input_snapshots(tenant_id, employee_id);
CREATE INDEX IF NOT EXISTS idx_payroll_calculation_details_tenant_item ON public.payroll_calculation_details(tenant_id, run_item_id);

ALTER TABLE public.salary_profiles DROP CONSTRAINT IF EXISTS salary_profiles_employee_id_fkey;
ALTER TABLE public.tax_profiles DROP CONSTRAINT IF EXISTS tax_profiles_employee_id_fkey;
ALTER TABLE public.bpjs_profiles DROP CONSTRAINT IF EXISTS bpjs_profiles_employee_id_fkey;
ALTER TABLE public.payroll_runs DROP CONSTRAINT IF EXISTS payroll_runs_period_id_fkey;
ALTER TABLE public.payroll_run_items DROP CONSTRAINT IF EXISTS payroll_run_items_run_id_fkey;
ALTER TABLE public.payroll_run_items DROP CONSTRAINT IF EXISTS payroll_run_items_employee_id_fkey;
ALTER TABLE public.payroll_input_snapshots DROP CONSTRAINT IF EXISTS payroll_input_snapshots_run_id_fkey;
ALTER TABLE public.payroll_input_snapshots DROP CONSTRAINT IF EXISTS payroll_input_snapshots_period_id_fkey;
ALTER TABLE public.payroll_input_snapshots DROP CONSTRAINT IF EXISTS payroll_input_snapshots_employee_id_fkey;
ALTER TABLE public.payroll_calculation_details DROP CONSTRAINT IF EXISTS payroll_calculation_details_run_item_id_fkey;

DROP POLICY IF EXISTS p_pcv_write ON public.payroll_component_versions;
DROP POLICY IF EXISTS p_pcv_insert ON public.payroll_component_versions;
DROP POLICY IF EXISTS p_pcv_update ON public.payroll_component_versions;
DROP POLICY IF EXISTS p_pcv_delete ON public.payroll_component_versions;
ALTER POLICY p_pcv_select ON public.payroll_component_versions USING (
  public.has_tenant_permission(tenant_id, 'payroll.rule_version.view')
  OR public.has_tenant_permission(tenant_id, 'payroll.rule_version.manage')
);
CREATE POLICY p_pcv_insert ON public.payroll_component_versions FOR INSERT TO authenticated
WITH CHECK (public.has_tenant_permission(tenant_id, 'payroll.rule_version.manage'));
CREATE POLICY p_pcv_update ON public.payroll_component_versions FOR UPDATE TO authenticated
USING (public.has_tenant_permission(tenant_id, 'payroll.rule_version.manage'))
WITH CHECK (public.has_tenant_permission(tenant_id, 'payroll.rule_version.manage'));
CREATE POLICY p_pcv_delete ON public.payroll_component_versions FOR DELETE TO authenticated
USING (public.has_tenant_permission(tenant_id, 'payroll.rule_version.manage'));

ALTER POLICY payroll_settings_select_scoped ON public.payroll_settings USING (
  tenant_id::text = ((SELECT auth.jwt()) ->> 'tenant_id')
  AND (public.has_permission(tenant_id, 'tenant.policy.view') OR public.has_permission(tenant_id, 'payroll.period.view'))
);
ALTER POLICY payroll_exceptions_select_scoped ON public.payroll_exceptions USING (
  tenant_id::text = ((SELECT auth.jwt()) ->> 'tenant_id')
  AND (public.has_permission(tenant_id, 'payroll.calculate') OR public.has_permission(tenant_id, 'payroll.approve'))
);
ALTER POLICY payroll_corrections_select_scoped ON public.payroll_corrections USING (
  tenant_id::text = ((SELECT auth.jwt()) ->> 'tenant_id')
  AND (public.has_permission(tenant_id, 'payroll.correction.submit') OR public.has_permission(tenant_id, 'payroll.correction.approve'))
);
ALTER POLICY payroll_calc_details_select_scoped ON public.payroll_calculation_details USING (
  tenant_id::text = ((SELECT auth.jwt()) ->> 'tenant_id')
  AND (public.has_permission(tenant_id, 'payroll.view_salary') OR public.has_permission(tenant_id, 'payroll.approve'))
);
ALTER POLICY ot_payroll_ref_select_scoped ON public.overtime_payroll_references USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = (SELECT auth.uid())
      AND m.tenant_id = overtime_payroll_references.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = overtime_payroll_references.employee_id
        OR public.rpc_check_tenant_permission_v2(
          overtime_payroll_references.tenant_id, 'overtime.payroll.export',
          (SELECT e.branch_id FROM public.employees e WHERE e.id = overtime_payroll_references.employee_id AND e.tenant_id = overtime_payroll_references.tenant_id),
          (SELECT e.department_id FROM public.employees e WHERE e.id = overtime_payroll_references.employee_id AND e.tenant_id = overtime_payroll_references.tenant_id),
          overtime_payroll_references.employee_id
        )
      )
  )
);
ALTER POLICY p_pct_select ON public.payroll_calculation_traces USING (
  public.has_tenant_permission(tenant_id, 'payroll.trace.view_all')
  OR (
    employee_id IN (SELECT e.id FROM public.employees e WHERE e.auth_user_id = (SELECT auth.uid()) AND e.tenant_id = payroll_calculation_traces.tenant_id)
    AND public.has_tenant_permission(tenant_id, 'payroll.explain.own')
  )
);
ALTER POLICY p_pec_select ON public.payroll_explanation_cache USING (
  public.has_tenant_permission(tenant_id, 'payroll.trace.view_all')
  OR (
    employee_id IN (SELECT e.id FROM public.employees e WHERE e.auth_user_id = (SELECT auth.uid()) AND e.tenant_id = payroll_explanation_cache.tenant_id)
    AND public.has_tenant_permission(tenant_id, 'payroll.explain.own')
  )
);
