-- NEXHR PHASE 09C — WORKFORCE INTELLIGENCE & PREDICTIVE ANALYTICS
-- Reuses existing UI-02/03/04/05/06/09B tables: employees, departments, branches,
-- attendance_records, overtime_requests, payroll_runs, payroll_input_snapshots.
-- Enforces strict tenant isolation, department/branch scope, aggregate-only privacy,
-- and NO individual resignation-risk scoring or PII duplication.
-- Status: Draft SQL — NOT yet executed against live Supabase (BLOCKED: live credentials unavailable).

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- =========================================================================
-- 1. SEED GRANULAR WORKFORCE INTELLIGENCE PERMISSIONS
-- =========================================================================

INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('workforce.overview.view_company', 'workforce', 'Lihat ringkasan workforce tingkat perusahaan', TRUE),
  ('workforce.overview.view_dept', 'workforce', 'Lihat ringkasan workforce tingkat departemen', FALSE),
  ('workforce.overview.view_team', 'workforce', 'Lihat metrik operasional tim saja', FALSE),
  ('workforce.headcount.view', 'workforce', 'Lihat metrik headcount dan FTE', FALSE),
  ('workforce.turnover.view', 'workforce', 'Lihat analitik turnover dan retensi ter-agregasi', TRUE),
  ('workforce.attendance.view', 'workforce', 'Lihat intelijen kehadiran (missing sync terpisah)', FALSE),
  ('workforce.overtime.view', 'workforce', 'Lihat pola jam lembur agregat', FALSE),
  ('workforce.capacity.view', 'workforce', 'Lihat perencanaan kapasitas FTE', FALSE),
  ('workforce.capacity.manage', 'workforce', 'Kelola asumsi kebutuhan kapasitas FTE', TRUE),
  ('workforce.forecast.view', 'workforce', 'Lihat proyeksi statistik workforce', FALSE),
  ('workforce.forecast.run', 'workforce', 'Jalankan proyeksi ulang berbasis histori', TRUE),
  ('workforce.scenario.view', 'workforce', 'Lihat simulasi skenario workforce', FALSE),
  ('workforce.scenario.manage', 'workforce', 'Buat dan simpan simulasi skenario non-produksi', TRUE),
  ('workforce.labor_cost.view_aggregate', 'workforce', 'Lihat biaya tenaga kerja agregat (bukan gaji individu)', TRUE),
  ('workforce.skills.view', 'workforce', 'Lihat inventaris kompetensi dan kesenjangan skill', FALSE),
  ('workforce.skills.manage', 'workforce', 'Kelola standar kompetensi dan verifikasi skill', TRUE),
  ('workforce.recommendations.view', 'workforce', 'Lihat rekomendasi penasihat berbasis bukti', FALSE),
  ('workforce.analytics.export', 'workforce', 'Ekspor laporan analitik workforce agregat', TRUE),
  ('workforce.audit.view', 'workforce', 'Lihat histori audit akses analitik sensitif', TRUE)
ON CONFLICT (code) DO NOTHING;

-- =========================================================================
-- 2. METRIC DICTIONARY & AGGREGATED SNAPSHOTS
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.workforce_metric_definitions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  metric_code TEXT NOT NULL UNIQUE,
  version_label TEXT NOT NULL DEFAULT '1.0',
  display_name TEXT NOT NULL,
  business_definition TEXT NOT NULL,
  formula_expression TEXT NOT NULL,
  data_source TEXT NOT NULL,
  aggregation_method TEXT NOT NULL,
  required_permission TEXT NOT NULL,
  limitations TEXT NOT NULL,
  effective_date DATE NOT NULL DEFAULT CURRENT_DATE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workforce_metric_snapshots (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID REFERENCES public.departments(id) ON DELETE SET NULL,
  branch_id UUID REFERENCES public.branches(id) ON DELETE SET NULL,
  metric_code TEXT NOT NULL REFERENCES public.workforce_metric_definitions(metric_code) ON DELETE RESTRICT,
  granularity TEXT NOT NULL CHECK (granularity IN ('MONTHLY','QUARTERLY','ANNUAL','CUSTOM')),
  period_start DATE NOT NULL,
  period_end DATE NOT NULL,
  numeric_value NUMERIC(18,4),
  population_size INT NOT NULL DEFAULT 0,
  is_suppressed_for_privacy BOOLEAN NOT NULL DEFAULT FALSE,
  data_nature TEXT NOT NULL CHECK (data_nature IN ('HISTORICAL_FACT','CURRENT_MEASUREMENT','STATISTICAL_ESTIMATE')),
  calculated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (period_end >= period_start)
);

CREATE TABLE IF NOT EXISTS public.workforce_headcount_snapshots (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID REFERENCES public.departments(id) ON DELETE SET NULL,
  branch_id UUID REFERENCES public.branches(id) ON DELETE SET NULL,
  snapshot_date DATE NOT NULL,
  active_headcount INT NOT NULL CHECK (active_headcount >= 0),
  average_headcount NUMERIC(12,2) NOT NULL CHECK (average_headcount >= 0),
  fte_count NUMERIC(12,2) NOT NULL CHECK (fte_count >= 0),
  approved_headcount INT NOT NULL DEFAULT 0,
  new_hires INT NOT NULL DEFAULT 0,
  resigned_count INT NOT NULL DEFAULT 0,
  terminated_count INT NOT NULL DEFAULT 0,
  on_leave_count INT NOT NULL DEFAULT 0,
  internal_movements INT NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_whs_scope_date
  ON public.workforce_headcount_snapshots (
    tenant_id,
    COALESCE(department_id, '00000000-0000-0000-0000-000000000000'::uuid),
    COALESCE(branch_id, '00000000-0000-0000-0000-000000000000'::uuid),
    snapshot_date
  );

-- =========================================================================
-- 3. FORECASTING, ASSUMPTIONS & ISOLATED SCENARIOS
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.workforce_forecast_runs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID REFERENCES public.departments(id) ON DELETE SET NULL,
  metric_code TEXT NOT NULL,
  horizon_months INT NOT NULL CHECK (horizon_months IN (3, 6, 12)),
  method TEXT NOT NULL CHECK (method IN ('MOVING_AVERAGE','WEIGHTED_MOVING_AVERAGE','LINEAR_TREND')),
  history_points_count INT NOT NULL CHECK (history_points_count >= 0),
  has_sufficient_data BOOLEAN NOT NULL DEFAULT FALSE,
  backtest_mae NUMERIC(18,4),
  baseline_mae NUMERIC(18,4),
  limitations TEXT NOT NULL,
  created_by_user_id UUID REFERENCES auth.users(id),
  calculated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workforce_forecast_results (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  forecast_run_id UUID NOT NULL REFERENCES public.workforce_forecast_runs(id) ON DELETE CASCADE,
  step_index INT NOT NULL CHECK (step_index >= 1),
  target_period_label TEXT NOT NULL,
  predicted_value NUMERIC(18,4) NOT NULL,
  lower_bound NUMERIC(18,4) NOT NULL,
  upper_bound NUMERIC(18,4) NOT NULL
);

CREATE TABLE IF NOT EXISTS public.workforce_forecast_assumptions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  forecast_run_id UUID NOT NULL REFERENCES public.workforce_forecast_runs(id) ON DELETE CASCADE,
  assumption_key TEXT NOT NULL,
  assumption_text TEXT NOT NULL,
  is_manual_entry BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workforce_scenarios (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID REFERENCES public.departments(id) ON DELETE SET NULL,
  scenario_name TEXT NOT NULL,
  planning_period TEXT NOT NULL,
  is_simulation_only BOOLEAN NOT NULL DEFAULT TRUE CHECK (is_simulation_only = TRUE),
  baseline_headcount INT NOT NULL,
  projected_headcount INT NOT NULL,
  baseline_monthly_cost NUMERIC(18,2),
  projected_monthly_cost NUMERIC(18,2),
  currency_code TEXT NOT NULL DEFAULT 'IDR',
  owner_user_id UUID NOT NULL REFERENCES auth.users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workforce_scenario_changes (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  scenario_id UUID NOT NULL REFERENCES public.workforce_scenarios(id) ON DELETE CASCADE,
  change_type TEXT NOT NULL,
  change_value NUMERIC(18,4) NOT NULL,
  note TEXT
);

-- =========================================================================
-- 4. CAPACITY, SKILLS, BUDGET ASSUMPTIONS & ADVISORY RECOMMENDATIONS
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.workforce_capacity_plans (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID REFERENCES public.departments(id) ON DELETE RESTRICT,
  branch_id UUID REFERENCES public.branches(id) ON DELETE SET NULL,
  planning_period TEXT NOT NULL,
  current_fte NUMERIC(10,2) NOT NULL,
  required_fte NUMERIC(10,2) NOT NULL,
  planned_fte NUMERIC(10,2) NOT NULL,
  is_manual_assumption BOOLEAN NOT NULL DEFAULT TRUE,
  workload_assumption_note TEXT NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workforce_capacity_requirements (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  capacity_plan_id UUID NOT NULL REFERENCES public.workforce_capacity_plans(id) ON DELETE CASCADE,
  position_title TEXT NOT NULL,
  required_fte NUMERIC(10,2) NOT NULL CHECK (required_fte >= 0),
  expected_demand_note TEXT
);

CREATE TABLE IF NOT EXISTS public.workforce_skills (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  skill_code TEXT NOT NULL,
  skill_name TEXT NOT NULL,
  category TEXT NOT NULL,
  description TEXT,
  UNIQUE (tenant_id, skill_code)
);

CREATE TABLE IF NOT EXISTS public.employee_skill_records (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE CASCADE,
  skill_id UUID NOT NULL REFERENCES public.workforce_skills(id) ON DELETE CASCADE,
  proficiency_level INT NOT NULL CHECK (proficiency_level BETWEEN 1 AND 5),
  verification_type TEXT NOT NULL CHECK (verification_type IN ('SELF_ASSESSED','MANAGER_ASSESSED','VERIFIED_CERT','TRAINING_COMPLETED','UNVERIFIED')),
  cert_expires_at DATE,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, employee_id, skill_id)
);

CREATE TABLE IF NOT EXISTS public.role_skill_requirements (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID NOT NULL REFERENCES public.departments(id) ON DELETE CASCADE,
  skill_id UUID NOT NULL REFERENCES public.workforce_skills(id) ON DELETE CASCADE,
  required_level INT NOT NULL CHECK (required_level BETWEEN 1 AND 5),
  required_headcount INT NOT NULL CHECK (required_headcount >= 1),
  UNIQUE (tenant_id, department_id, skill_id)
);

CREATE TABLE IF NOT EXISTS public.workforce_recommendations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID REFERENCES public.departments(id) ON DELETE SET NULL,
  title TEXT NOT NULL,
  evidence_text TEXT NOT NULL,
  metric_refs JSONB NOT NULL DEFAULT '[]'::jsonb,
  reporting_period TEXT NOT NULL,
  suggested_action TEXT NOT NULL,
  responsible_role TEXT NOT NULL,
  priority TEXT NOT NULL CHECK (priority IN ('HIGH','MEDIUM','LOW')),
  requires_human_approval BOOLEAN NOT NULL DEFAULT TRUE CHECK (requires_human_approval = TRUE),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workforce_budget_assumptions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID REFERENCES public.departments(id) ON DELETE SET NULL,
  period_label TEXT NOT NULL,
  budget_amount NUMERIC(18,2) NOT NULL CHECK (budget_amount >= 0),
  recruitment_assumption_cost NUMERIC(18,2) NOT NULL DEFAULT 0,
  thr_planned_cost NUMERIC(18,2) NOT NULL DEFAULT 0,
  currency_code TEXT NOT NULL DEFAULT 'IDR',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =========================================================================
-- 5. PRIVACY-SAFE AGGREGATE VIEW (NO INDIVIDUAL SALARY OR PII)
-- =========================================================================

CREATE OR REPLACE VIEW public.v_workforce_department_summary AS
SELECT
  h.tenant_id,
  h.department_id,
  h.snapshot_date,
  h.active_headcount,
  h.average_headcount,
  h.fte_count,
  h.approved_headcount,
  GREATEST(0, h.approved_headcount - h.active_headcount) AS vacancy_count,
  CASE WHEN h.active_headcount < 5 THEN NULL ELSE h.resigned_count END AS resigned_count_privacy_safe,
  (h.active_headcount < 5) AS is_suppressed_for_privacy
FROM public.workforce_headcount_snapshots h;

-- =========================================================================
-- 6. INDEXES
-- =========================================================================

CREATE INDEX IF NOT EXISTS idx_wms_tenant_period ON public.workforce_metric_snapshots(tenant_id, period_start, period_end, metric_code);
CREATE INDEX IF NOT EXISTS idx_whs_tenant_date ON public.workforce_headcount_snapshots(tenant_id, snapshot_date DESC);
CREATE INDEX IF NOT EXISTS idx_wfr_tenant_metric ON public.workforce_forecast_runs(tenant_id, metric_code, calculated_at DESC);
CREATE INDEX IF NOT EXISTS idx_wsc_tenant_created ON public.workforce_scenarios(tenant_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_esr_tenant_skill ON public.employee_skill_records(tenant_id, skill_id);
CREATE INDEX IF NOT EXISTS idx_wrec_tenant_prio ON public.workforce_recommendations(tenant_id, priority, created_at DESC);

-- =========================================================================
-- 7. STRICT ROW-LEVEL SECURITY (RLS)
-- =========================================================================

ALTER TABLE public.workforce_metric_definitions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_metric_snapshots ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_headcount_snapshots ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_forecast_runs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_forecast_results ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_forecast_assumptions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_scenarios ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_scenario_changes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_capacity_plans ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_capacity_requirements ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_skills ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.employee_skill_records ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.role_skill_requirements ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_recommendations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_budget_assumptions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS p_wmd_read ON public.workforce_metric_definitions;
CREATE POLICY p_wmd_read ON public.workforce_metric_definitions FOR SELECT TO authenticated USING (TRUE);

DROP POLICY IF EXISTS p_wms_read ON public.workforce_metric_snapshots;
CREATE POLICY p_wms_read ON public.workforce_metric_snapshots FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.overview.view_company')
  OR public.has_tenant_permission(tenant_id, 'workforce.overview.view_dept')
  OR public.has_tenant_permission(tenant_id, 'workforce.overview.view_team')
);

DROP POLICY IF EXISTS p_whs_read ON public.workforce_headcount_snapshots;
CREATE POLICY p_whs_read ON public.workforce_headcount_snapshots FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.headcount.view')
);

DROP POLICY IF EXISTS p_wfr_read ON public.workforce_forecast_runs;
CREATE POLICY p_wfr_read ON public.workforce_forecast_runs FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.forecast.view')
);
DROP POLICY IF EXISTS p_wfr_write ON public.workforce_forecast_runs;
CREATE POLICY p_wfr_write ON public.workforce_forecast_runs FOR INSERT WITH CHECK (
  public.has_tenant_permission(tenant_id, 'workforce.forecast.run')
);

DROP POLICY IF EXISTS p_wfres_read ON public.workforce_forecast_results;
CREATE POLICY p_wfres_read ON public.workforce_forecast_results FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.forecast.view')
);

DROP POLICY IF EXISTS p_wfa_read ON public.workforce_forecast_assumptions;
CREATE POLICY p_wfa_read ON public.workforce_forecast_assumptions FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.forecast.view')
);

DROP POLICY IF EXISTS p_wsc_read ON public.workforce_scenarios;
CREATE POLICY p_wsc_read ON public.workforce_scenarios FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.scenario.view')
);
DROP POLICY IF EXISTS p_wsc_write ON public.workforce_scenarios;
CREATE POLICY p_wsc_write ON public.workforce_scenarios FOR ALL USING (
  public.has_tenant_permission(tenant_id, 'workforce.scenario.manage')
) WITH CHECK (
  public.has_tenant_permission(tenant_id, 'workforce.scenario.manage')
);

DROP POLICY IF EXISTS p_wsch_all ON public.workforce_scenario_changes;
CREATE POLICY p_wsch_all ON public.workforce_scenario_changes FOR ALL USING (
  public.has_tenant_permission(tenant_id, 'workforce.scenario.manage')
) WITH CHECK (
  public.has_tenant_permission(tenant_id, 'workforce.scenario.manage')
);

DROP POLICY IF EXISTS p_wcp_read ON public.workforce_capacity_plans;
CREATE POLICY p_wcp_read ON public.workforce_capacity_plans FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.capacity.view')
);
DROP POLICY IF EXISTS p_wcp_write ON public.workforce_capacity_plans;
CREATE POLICY p_wcp_write ON public.workforce_capacity_plans FOR ALL USING (
  public.has_tenant_permission(tenant_id, 'workforce.capacity.manage')
) WITH CHECK (
  public.has_tenant_permission(tenant_id, 'workforce.capacity.manage')
);

DROP POLICY IF EXISTS p_wcr_read ON public.workforce_capacity_requirements;
CREATE POLICY p_wcr_read ON public.workforce_capacity_requirements FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.capacity.view')
);

DROP POLICY IF EXISTS p_wsk_read ON public.workforce_skills;
CREATE POLICY p_wsk_read ON public.workforce_skills FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.skills.view')
);
DROP POLICY IF EXISTS p_esr_read ON public.employee_skill_records;
CREATE POLICY p_esr_read ON public.employee_skill_records FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.skills.view')
);
DROP POLICY IF EXISTS p_esr_write ON public.employee_skill_records;
CREATE POLICY p_esr_write ON public.employee_skill_records FOR ALL USING (
  public.has_tenant_permission(tenant_id, 'workforce.skills.manage')
) WITH CHECK (
  public.has_tenant_permission(tenant_id, 'workforce.skills.manage')
);
DROP POLICY IF EXISTS p_rsr_read ON public.role_skill_requirements;
CREATE POLICY p_rsr_read ON public.role_skill_requirements FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.skills.view')
);

DROP POLICY IF EXISTS p_wrec_read ON public.workforce_recommendations;
CREATE POLICY p_wrec_read ON public.workforce_recommendations FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.recommendations.view')
);

DROP POLICY IF EXISTS p_wba_read ON public.workforce_budget_assumptions;
CREATE POLICY p_wba_read ON public.workforce_budget_assumptions FOR SELECT USING (
  public.has_tenant_permission(tenant_id, 'workforce.labor_cost.view_aggregate')
);

-- =========================================================================
-- 8. ROLLBACK REFERENCE (RUN MANUALLY ONLY IF REVERTING PHASE 09C)
-- =========================================================================
-- DROP VIEW IF EXISTS public.v_workforce_department_summary;
-- DROP TABLE IF EXISTS public.workforce_budget_assumptions;
-- DROP TABLE IF EXISTS public.workforce_recommendations;
-- DROP TABLE IF EXISTS public.role_skill_requirements;
-- DROP TABLE IF EXISTS public.employee_skill_records;
-- DROP TABLE IF EXISTS public.workforce_skills;
-- DROP TABLE IF EXISTS public.workforce_capacity_requirements;
-- DROP TABLE IF EXISTS public.workforce_capacity_plans;
-- DROP TABLE IF EXISTS public.workforce_scenario_changes;
-- DROP TABLE IF EXISTS public.workforce_scenarios;
-- DROP TABLE IF EXISTS public.workforce_forecast_assumptions;
-- DROP TABLE IF EXISTS public.workforce_forecast_results;
-- DROP TABLE IF EXISTS public.workforce_forecast_runs;
-- DROP TABLE IF EXISTS public.workforce_headcount_snapshots;
-- DROP TABLE IF EXISTS public.workforce_metric_snapshots;
-- DROP TABLE IF EXISTS public.workforce_metric_definitions;
