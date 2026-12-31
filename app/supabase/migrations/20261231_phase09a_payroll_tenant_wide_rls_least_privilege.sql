-- R53: require tenant-wide scope for company-wide payroll records and minimize client grants.
DROP POLICY IF EXISTS bpjs_profiles_select ON public.bpjs_profiles;
CREATE POLICY bpjs_profiles_select ON public.bpjs_profiles FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.profile.view'));
DROP POLICY IF EXISTS tax_profiles_select ON public.tax_profiles;
CREATE POLICY tax_profiles_select ON public.tax_profiles FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.tax.view'));
DROP POLICY IF EXISTS salary_profiles_select ON public.salary_profiles;
CREATE POLICY salary_profiles_select ON public.salary_profiles FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.view_salary'));
DROP POLICY IF EXISTS salary_structures_select_scoped ON public.salary_structures;
CREATE POLICY salary_structures_select_scoped ON public.salary_structures FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.component.view'));
DROP POLICY IF EXISTS payroll_audit_select ON public.payroll_audit_logs;
CREATE POLICY payroll_audit_select ON public.payroll_audit_logs FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.audit.view'));
DROP POLICY IF EXISTS payroll_calc_details_select_scoped ON public.payroll_calculation_details;
CREATE POLICY payroll_calc_details_select_scoped ON public.payroll_calculation_details FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.view_salary') OR rpc_check_tenant_wide_permission(tenant_id,'payroll.approve'));
DROP POLICY IF EXISTS p_pct_insert ON public.payroll_calculation_traces;
CREATE POLICY p_pct_insert ON public.payroll_calculation_traces FOR INSERT TO authenticated WITH CHECK (rpc_check_tenant_wide_permission(tenant_id,'payroll.calculate'));
DROP POLICY IF EXISTS p_pct_select ON public.payroll_calculation_traces;
CREATE POLICY p_pct_select ON public.payroll_calculation_traces FOR SELECT TO authenticated USING (
 rpc_check_tenant_wide_permission(tenant_id,'payroll.trace.view_all')
 OR (employee_id IN (SELECT e.id FROM public.employees e WHERE e.auth_user_id=(SELECT auth.uid()) AND e.tenant_id=payroll_calculation_traces.tenant_id)
 AND rpc_check_tenant_permission_v2(tenant_id,'payroll.explain.own',NULL,NULL,employee_id))
);
DROP POLICY IF EXISTS payroll_corrections_select_scoped ON public.payroll_corrections;
CREATE POLICY payroll_corrections_select_scoped ON public.payroll_corrections FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.correction.submit') OR rpc_check_tenant_wide_permission(tenant_id,'payroll.correction.approve'));
DROP POLICY IF EXISTS payroll_exceptions_select_scoped ON public.payroll_exceptions;
CREATE POLICY payroll_exceptions_select_scoped ON public.payroll_exceptions FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.calculate') OR rpc_check_tenant_wide_permission(tenant_id,'payroll.approve'));
DROP POLICY IF EXISTS p_pec_select ON public.payroll_explanation_cache;
CREATE POLICY p_pec_select ON public.payroll_explanation_cache FOR SELECT TO authenticated USING (
 rpc_check_tenant_wide_permission(tenant_id,'payroll.trace.view_all')
 OR (employee_id IN (SELECT e.id FROM public.employees e WHERE e.auth_user_id=(SELECT auth.uid()) AND e.tenant_id=payroll_explanation_cache.tenant_id)
 AND rpc_check_tenant_permission_v2(tenant_id,'payroll.explain.own',NULL,NULL,employee_id))
);
DROP POLICY IF EXISTS p_pis_select ON public.payroll_input_snapshots;
CREATE POLICY p_pis_select ON public.payroll_input_snapshots FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.trace.view_all'));
DROP POLICY IF EXISTS payroll_periods_select ON public.payroll_periods;
CREATE POLICY payroll_periods_select ON public.payroll_periods FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.period.view'));
DROP POLICY IF EXISTS p_prr_select ON public.payroll_rule_references;
CREATE POLICY p_prr_select ON public.payroll_rule_references FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.rule_version.view') OR rpc_check_tenant_wide_permission(tenant_id,'payroll.trace.view_all'));
DROP POLICY IF EXISTS payroll_run_items_select ON public.payroll_run_items;
CREATE POLICY payroll_run_items_select ON public.payroll_run_items FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.view_salary'));
DROP POLICY IF EXISTS payroll_runs_select ON public.payroll_runs;
CREATE POLICY payroll_runs_select ON public.payroll_runs FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.view_salary'));
DROP POLICY IF EXISTS payroll_settings_select_scoped ON public.payroll_settings;
CREATE POLICY payroll_settings_select_scoped ON public.payroll_settings FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'tenant.policy.view') OR rpc_check_tenant_wide_permission(tenant_id,'payroll.period.view'));
DROP POLICY IF EXISTS p_psims_all ON public.payroll_simulation_scenarios;
CREATE POLICY p_psims_select ON public.payroll_simulation_scenarios FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.simulation.run'));
DROP POLICY IF EXISTS p_psim_all ON public.payroll_simulations;
CREATE POLICY p_psim_select ON public.payroll_simulations FOR SELECT TO authenticated USING (rpc_check_tenant_wide_permission(tenant_id,'payroll.simulation.run'));
DROP POLICY IF EXISTS p_pvr_select ON public.payroll_variance_records;
CREATE POLICY p_pvr_select ON public.payroll_variance_records FOR SELECT TO authenticated USING (
 rpc_check_tenant_wide_permission(tenant_id,'payroll.variance.view')
 OR (employee_id IS NULL AND rpc_check_tenant_wide_permission(tenant_id,'payroll.variance.view_aggregate'))
);

REVOKE ALL PRIVILEGES ON TABLE
 public.bpjs_profiles,public.tax_profiles,public.salary_profiles,public.salary_structures,public.salary_components,
 public.bpjs_rule_versions,public.tax_rule_versions,public.payroll_audit_logs,public.payroll_calculation_details,
 public.payroll_calculation_traces,public.payroll_corrections,public.payroll_exceptions,public.payroll_explanation_cache,
 public.payroll_input_snapshots,public.payroll_periods,public.payroll_rule_references,public.payroll_run_items,
 public.payroll_runs,public.payroll_settings,public.payroll_simulation_scenarios,public.payroll_simulations,
 public.payroll_variance_records,public.payroll_component_versions FROM PUBLIC,anon;
REVOKE INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER ON TABLE
 public.bpjs_profiles,public.tax_profiles,public.salary_profiles,public.salary_structures,public.salary_components,
 public.bpjs_rule_versions,public.tax_rule_versions,public.payroll_audit_logs,public.payroll_calculation_details,
 public.payroll_calculation_traces,public.payroll_corrections,public.payroll_exceptions,public.payroll_explanation_cache,
 public.payroll_input_snapshots,public.payroll_periods,public.payroll_rule_references,public.payroll_run_items,
 public.payroll_runs,public.payroll_settings,public.payroll_simulation_scenarios,public.payroll_simulations,
 public.payroll_variance_records,public.payroll_component_versions FROM authenticated;
GRANT SELECT ON TABLE
 public.bpjs_profiles,public.tax_profiles,public.salary_profiles,public.salary_structures,public.salary_components,
 public.bpjs_rule_versions,public.tax_rule_versions,public.payroll_audit_logs,public.payroll_calculation_details,
 public.payroll_calculation_traces,public.payroll_corrections,public.payroll_exceptions,public.payroll_explanation_cache,
 public.payroll_input_snapshots,public.payroll_periods,public.payroll_rule_references,public.payroll_run_items,
 public.payroll_runs,public.payroll_settings,public.payroll_simulation_scenarios,public.payroll_simulations,
 public.payroll_variance_records,public.payroll_component_versions TO authenticated;
GRANT INSERT ON TABLE public.payroll_component_versions TO authenticated;

ALTER TABLE public.bpjs_profiles FORCE ROW LEVEL SECURITY;
ALTER TABLE public.tax_profiles FORCE ROW LEVEL SECURITY;
ALTER TABLE public.salary_profiles FORCE ROW LEVEL SECURITY;
ALTER TABLE public.salary_structures FORCE ROW LEVEL SECURITY;
ALTER TABLE public.salary_components FORCE ROW LEVEL SECURITY;
ALTER TABLE public.bpjs_rule_versions FORCE ROW LEVEL SECURITY;
ALTER TABLE public.tax_rule_versions FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_audit_logs FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_calculation_details FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_calculation_traces FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_corrections FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_exceptions FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_explanation_cache FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_input_snapshots FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_periods FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_rule_references FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_run_items FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_runs FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_settings FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_simulation_scenarios FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_simulations FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_variance_records FORCE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_component_versions FORCE ROW LEVEL SECURITY;

DO $verify$
DECLARE bad integer;
BEGIN
 SELECT count(*) INTO bad FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
 WHERE n.nspname='public' AND c.relname=ANY(ARRAY[
 'bpjs_profiles','tax_profiles','salary_profiles','salary_structures','salary_components','bpjs_rule_versions','tax_rule_versions',
 'payroll_audit_logs','payroll_calculation_details','payroll_calculation_traces','payroll_corrections','payroll_exceptions',
 'payroll_explanation_cache','payroll_input_snapshots','payroll_periods','payroll_rule_references','payroll_run_items',
 'payroll_runs','payroll_settings','payroll_simulation_scenarios','payroll_simulations','payroll_variance_records','payroll_component_versions'])
 AND (NOT c.relrowsecurity OR NOT c.relforcerowsecurity);
 IF bad<>0 THEN RAISE EXCEPTION 'R53: % tables missing forced RLS',bad; END IF;
 IF has_table_privilege('anon','public.payroll_runs','SELECT') OR has_table_privilege('anon','public.salary_profiles','SELECT')
 OR has_table_privilege('authenticated','public.payroll_runs','UPDATE') OR has_table_privilege('authenticated','public.payroll_run_items','INSERT')
 OR has_table_privilege('authenticated','public.payroll_input_snapshots','DELETE')
 THEN RAISE EXCEPTION 'R53: unexpected direct client privileges remain'; END IF;
 IF NOT has_table_privilege('authenticated','public.payroll_component_versions','INSERT')
 THEN RAISE EXCEPTION 'R53: append-only component version INSERT missing'; END IF;
END;
$verify$;
